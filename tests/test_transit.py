import re
from datetime import datetime, timedelta, timezone

import pytest
from fastapi.testclient import TestClient

from server import app as s, device as d, linestyle, transit as t

STOP = "de-X_1::2"


def trip(line, way, to, minutes, late=None, **more):
    plan = datetime.now(timezone.utc)+timedelta(minutes=minutes, seconds=20)
    stamp = lambda x: x.isoformat().replace("+00:00", "Z")
    return dict(dict(agencyName="VB", routeShortName=line, directionId=way, headsign=to, mode="BUS",
                     realTime=late is not None, routeColor="0A0B0C" if line == "9" else None, cancelled=False, tripCancelled=False,
                     place=dict(departure=stamp(plan+timedelta(minutes=late or 0)), scheduledDeparture=stamp(plan))), **more)


@pytest.fixture
def ui(monkeypatch, tmp_path):
    monkeypatch.setenv("RH_KEY", "a"*32)
    monkeypatch.setenv("RH_CONTACT", "https://example.org")
    monkeypatch.setenv("RH_DB", str(tmp_path/"t.sqlite"))
    monkeypatch.setattr(s, "count", 0)
    monkeypatch.setattr(t, "cache", {})
    monkeypatch.setattr(t, "drafts", {})
    monkeypatch.setattr(t, "looks", {})
    monkeypatch.setattr(linestyle, "missing", {})
    monkeypatch.setattr(linestyle, "fetch", lambda _: ["e2001a", "ffffff", "h"])
    trips = [trip("10", "0", "Nord", 9, 3), trip("9", "1", "Süd <B>", 4), trip("9", "1", "Depot", 50, 0),
             trip("9", "0", "Nord", 5), trip("10", "0", "Nord", 20, 0, cancelled=True), trip("9", "1", "Süd <B>", -8)]

    def fetch(path, **q):
        if path == "v1/geocode":
            return [dict(type="STOP", id=STOP, name="Platz <1>", modes=["BUS"], areas=[dict(name="Ort", default=True)]),
                    dict(type="STOP", id="train", name="Fernbahnhof", modes=["HIGHSPEED_RAIL"], areas=[])]
        assert q["stopId"].startswith("de-X_")
        return dict(stopTimes=trips)

    monkeypatch.setattr(t, "fetch", fetch)
    return TestClient(s.app, headers={"X-RetroHub-Key": "a"*32})


def act(ui, action, **fields):
    return ui.post("/transit", data=dict(csrf=t.csrf, action=action, **fields))


def token(r):
    return re.search('name="token" value="([^"]+)"', r.text)[1]


def add(ui, lines=("1", "2")):
    r = act(ui, "search", q="Ort Platz")
    assert "Platz &lt;1&gt;" in r.text and "Fernbahnhof" not in r.text
    r = act(ui, "pick", token=token(r), i="0")
    assert re.findall('class="badge[^>]*>([^<]+)', r.text)[:3] == ["9", "9", "10"]
    return act(ui, "save", token=token(r), line=list(lines))


def test_configure_and_board(ui, monkeypatch):
    assert t.board().startswith("E\t")
    assert "Süd &lt;B&gt; / Depot" in add(ui).text
    lines = t.board().split("\n")
    assert re.fullmatch(r"B\t\d\d:\d\d", lines[0])
    assert lines[1] == "H\tPlatz <1>\tok\ttransitous.org"
    rows = [x.split("\t") for x in lines[2:]]
    assert [(r[0], r[2], r[3], r[4]) for r in rows] == [
        ("9", "4", "P", "Süd <B>"), ("10", "12", "L3", "Nord"), ("10", "20", "X", "Nord"), ("9", "50", "L0", "Depot")]
    # Same text through the paired device.
    assert d.operate({}, dict(verified=True), "bus", None).startswith("B\t")
    colours = {x.split("\t")[0]: x.split("\t")[5] for x in d.operate({}, dict(verified=True), "bus 2", None).split("\n")[2:]}
    assert colours == {"9": "0a0b0c,ffffff,o", "10": ""}
    assert d.operate({}, dict(verified=False), "bus", None).startswith("E\t")

    r = act(ui, "edit", stop=STOP)
    assert r.text.count(" checked>") == 2
    act(ui, "save", token=token(r), line="0")
    assert len(t.stops()) == 1 and t.stops()[0]["lines"][0]["key"] == ["VB", "9", "0"]

    # Saved lines survive an edit while they do not run.
    monkeypatch.setattr(t, "directions", lambda _: [])
    assert ' checked><b class="badge o" style="background:#0a0b0c;color:#ffffff">9' in act(ui, "edit", stop=STOP).text

    def broken(*_, **__):
        raise OSError()
    monkeypatch.setattr(t, "fetch", broken)
    t.cache.clear()
    assert t.board().split("\n")[1:] == ["H\tPlatz <1>\terror\ttransitous.org"]
    assert "nicht erreichbar" in act(ui, "search", q="Ort Platz").text
    act(ui, "remove", stop=STOP)
    assert t.stops() == []


def test_order_and_size(ui):
    line = [dict(key=["VB", x, y], mode="Bus", to=["Ä"*80]) for x in ("9", "10") for y in "01"]
    t.stops([dict(id=f"de-X_{i}", name="Ü"*80, lines=line) for i in range(t.MAX_STOPS)])
    act(ui, "up", stop="de-X_2")
    act(ui, "up", stop="de-X_0")
    assert [x["id"][-1] for x in t.stops()] == list("021345")
    text = t.board()
    assert len(text.encode()) <= 4500 and text.count("\nH\t") == t.MAX_STOPS
    assert "Höchstens" in add(ui).text


def test_boundaries(ui, monkeypatch):
    assert TestClient(s.app).get("/transit").status_code == 403
    assert ui.post("/transit", data=dict(action="search", q="abc")).status_code == 403
    assert ui.post("/transit", content="x"*2049).status_code == 413
    assert "nicht mehr gültig" in act(ui, "remove", stop="unknown").text
    assert "abgelaufen" in act(ui, "pick", token="x", i="0").text
    assert "1 bis" in add(ui, ()).text
    add(ui)
    for bad in ("", "a b@example.org", "x@example.org\r\nX: 1", "(x@example.org)"):
        monkeypatch.setenv("RH_CONTACT", bad)
        assert "RH_CONTACT" in ui.get("/transit").text
        assert t.board().startswith("E\t")


def test_map_stops_and_unfiltered_pages(ui, monkeypatch):
    from server.map_draw import position
    calls = []
    x, y = map(int, position(53.45878, 9.95654, 16))
    def around(lat, lon, radius):
        calls.append((lat, lon, radius))
        return [(53.45878, 9.95654, dict(id=STOP, name="Test\tNord")),
                (53.45888, 9.95654, dict(id=STOP, name="Test Nord")),
                (53.48878, 9.95654, dict(id="far", name="Süd"))]
    monkeypatch.setattr(t.hvv, "account", lambda: True)
    monkeypatch.setattr(t.hvv, "around", around)
    monkeypatch.setattr(t, "radius", lambda: 1)
    t.stops([dict(id=STOP, name="Test", lines=[dict(key=["VB", "9", "0"])])])
    dev = {"verified": False}
    run = lambda text: d.operate({}, dev, text, None)
    query = f"stops {x} {y} 120 110"
    assert run(query).startswith("E") and not calls
    dev["verified"] = True
    assert run("stops 99999999 0 0 0").startswith("E") and not calls
    header, row = run(query).splitlines()
    assert row == f"{x}\t{y}\tTest Nord"
    assert calls == [(53.459, 9.957, t.REACH)]
    token = header.split("\t")[1]
    command = f"rides {token} 0 "
    block = run(command+"0")
    assert all(s in block for s in ("Nord", "Süd", "Depot", "10\t", "\tX\t"))
    assert run(command+"1").startswith("E")
    assert run(f"rides {token} 1 0").startswith("E")
    monkeypatch.setattr(t, "departures", lambda stop: [
        (datetime.now(timezone.utc)+timedelta(minutes=i), None, False, str(i), "Bus", None)
        for i in range(1, 53)])
    pages = [run(command+"0")]+[run(f"ridepage {token} 0 {i}") for i in range(1, 4)]
    assert run(f"ridepage {token} 0 0").splitlines()[2].startswith("1\t")
    assert all(len(p.encode()) < 4500 for p in pages)
    assert [int(r.split("\t")[0]) for p in pages for r in p.splitlines()[2:]] == list(range(1, 53))
    run(query)
    assert run(command+"0").startswith("E")


def test_automatic_stop_windows(ui, monkeypatch):
    from server.map_draw import position
    x, y = map(int, position(53.45878, 9.95654, 16))
    dev = {"verified": True}
    run = lambda text: d.operate({}, dev, text, None)
    query = f"stops2 {x} {y} 240 226"
    monkeypatch.setattr(t, "platforms", lambda *_: [])
    assert run(query).startswith("S\t")  # Empty areas must keep automatic updates enabled.
    monkeypatch.setattr(t, "platforms", lambda *_: [(53.45878, 9.95654, dict(id=STOP, name="Nord"))])
    tokens = [run(query).split("\t")[1] for _ in range(11)]
    assert len(dev["stop_windows"]) == 10
    assert run(f"rides {tokens[0]} 0 0").startswith("E")
    assert run(f"rides {tokens[1]} 0 0").startswith("B\t")
    assert run(f"ridepage {tokens[2]} 0 0").startswith("E")
    assert run(f"ridepage {tokens[1]} 0 0").startswith("B\t")
    assert d.operate({}, {"verified": True}, f"rides {tokens[1]} 0 0", None).startswith("E")


def test_phone_favorites(ui):
    stop = dict(id=STOP, name="Platz", modes="Bus")
    dev = dict(verified=False, near=[stop], stop_windows={"abcdef01": [stop]})

    def send(text):
        return d.operate({}, dev, text, None)

    assert "freigeben" in send("fav near 0")
    dev["verified"] = True
    assert "Keine Favoriten" in send("bus 3")
    assert send("fav map abcdef01 1").startswith("E\t")
    data = send("fav map abcdef01 0").splitlines()
    token = data[0].split("\t")[1]
    assert data[1:] == ["0\t9 > Nord", "0\t9 > Süd <B> / Depot", "0\t10 > Nord"]
    for cmd in (f"fav del {token}", f"fav save {token} 0", f"fav save {token} 8", "fav save random 1"):
        assert send(cmd).startswith("E\t")
    assert send(f"fav save {token} 2") == "OK"
    assert send(f"fav save {token} 2").startswith("E\t")
    assert "Süd &lt;B&gt;" in t.render().body.decode()
    board = send("bus 3")
    ref = board.splitlines()[0].split("\t")[2]
    assert "Süd" in board and "Nord" not in board and "Nord" in send("stop 0")
    data = send("fav saved "+ref+" 0").splitlines()
    assert data[2].startswith("1\t")
    token = data[0].split("\t")[1]
    assert send(f"fav save {token} 5") == "OK"
    assert len(t.stops()[0]["lines"]) == 2
    token = send("fav near 0").split("\t")[1]
    t.stops([dict(t.stops()[0], name="Neu")])
    assert "geändert" in send(f"fav del {token}")
    assert t.stops()[0]["name"] == "Neu"
    token = send("fav near 0").split("\t")[1]
    assert send(f"fav del {token}") == "OK"
    assert t.stops() == []


def test_phone_favorite_limits(ui, monkeypatch):
    dev = dict(verified=True, near=[dict(id=STOP, name="Platz")])
    def send(text):
        return d.operate({}, dev, text, None)
    options = [dict(key=["VB", str(i), "0"], to=["Ä"*80]) for i in range(256)]
    monkeypatch.setattr(t, "directions", lambda stop: options)
    first = send("fav near 0")
    token = first.split("\t")[1]
    assert len(first.encode()) < 4500
    count = len(first.splitlines())-1
    assert 0 < count < 256
    assert send(f"fav page {token} {count}").splitlines()[1].startswith(f"0\t{count} >")
    assert send(f"fav save {token} fffffffffff").startswith("E\t")
    cmd = f"fav save {token} 8"+"0"*63
    assert len(cmd)<100 and send(cmd)=="OK"
    assert t.stops()[0]["lines"] == [options[-1]]
    monkeypatch.setattr(t, "directions", lambda stop: 1/0)
    text = send("fav near 0")
    assert "Nur gespeicherte Linien" in text
    dev["fav_edit"]["expires"] = 0
    assert send("fav del "+text.split("\t")[1]).startswith("E\t")
    assert send("fav del "+send("fav near 0").split("\t")[1])=="OK"


def test_destination_filter(ui):
    stop = dict(id=STOP, name="Platz")
    dev = dict(verified=False, near=[stop], stop_windows={"12345678": [stop]})
    def send(text):
        return d.operate({}, dev, text, None)
    assert "freigeben" in send("dest near 0")
    dev["verified"] = True
    assert send("dest near 1").startswith("E\t")
    assert send("to 0123456789ab 0 bus 3").startswith("E\t")
    for source, cmd in (("near 0", "stop 0"), ("map 12345678 0", "rides 12345678 0 0")):
        menu = send("dest "+source).splitlines()
        assert menu[1:] == ["Depot\t9", "Nord\t9, 10", "Süd <B>\t9"]
        prefix = "to "+menu[0].split("\t")[1]+" 1 "
        assert send(prefix+"close").startswith("E\t")
        assert send(prefix+cmd).splitlines()[1].endswith("\tNord")
        rows = send(prefix+cmd).splitlines()[2:]
        assert {r.split("\t")[0] for r in rows} == {"9", "10"}
        assert all(r.split("\t")[4] == "Nord" for r in rows)
        assert "Süd" in send(cmd)
    saved = [dict(stop, lines=[dict(key=["VB", "9", "1"])]),
             dict(stop, id=STOP+"B", lines=[dict(key=["VB", "10", "0"])])]
    t.stops(saved)
    ref = send("bus 3").splitlines()[0].split("\t")[2]
    choices = send("dest saved "+ref+" 0").splitlines()
    assert choices[1:] == ["Depot\t9", "Süd <B>\t9"]
    selected = send("to "+choices[0].split("\t")[1]+" 1 bus 3")
    assert "Depot" not in selected and "Süd" in selected and "Nord" in selected
    assert "Depot" in send("bus 3") and t.stops() == saved


def test_destination_pages(ui, monkeypatch):
    dev = dict(verified=True, stop_windows={"abcdef01": [dict(id=STOP, name="Platz")]})
    now = datetime.now(timezone.utc)
    trips = [(now+timedelta(minutes=i), None, False, "12", f"{i:03d}"+"Ä"*35, None) for i in range(120)]
    trips.extend([(now+timedelta(minutes=130+i), None, False, "13", "Ziel", None) for i in range(21)])
    monkeypatch.setattr(t, "departures", lambda stop: trips)
    def send(text):
        return d.operate({}, dev, text, None)
    page = send("dest map abcdef01 0")
    token = page.splitlines()[0].split("\t")[1]
    count = len(page.splitlines())-1
    assert 0 < count < 120 and len(page.encode()) < 4500
    while count<121:
        page = send(f"dest page {token} {count}")
        assert page.startswith("D\t") and len(page.encode()) < 4500 and len(page.splitlines())>1
        count += len(page.splitlines())-1
    assert page.endswith("Ziel\t13") and count==121
    prefix = f"to {token} 120 "
    assert len(send(prefix+"rides abcdef01 0 0").splitlines()) == 18
    assert len(send(prefix+"ridepage abcdef01 0 1").splitlines()) == 7
    assert len(send("ridepage abcdef01 0 1").splitlines()) == 18


# Real answer for Eißendorfer Pferdeweg (Nord), shortened: line, direction, destination, next stop.
REAL = [("146", "0", "AIRBUS", "Krankenhaus Mariahilf"), ("241", "1", "Heykenaubrook", "Krankenhaus Mariahilf"), ("146", "1", "Freizeitbad MidSommerland", "Am Fuchsberg"),
        ("141", "1", "S Neugraben", "Krankenhaus Mariahilf"), ("141", "1", "Bostelbek", "Krankenhaus Mariahilf"), ("141", "0", "An der Eiche", "Berkefeldweg"),
        ("141", "0", "Meckelfeld, Schulzentrum", "Berkefeldweg"), ("241", "0", "Vorderkamp", "Berkefeldweg")]


@pytest.fixture
def real(ui, monkeypatch):
    monkeypatch.setattr(t, "nexts", {})
    asked = []

    def events(stop, **q):
        asked.append(q)
        if q.get("fetchStops") and events.fail:
            raise events.fail.pop(0)
        return [trip(line, way, to, i+3, **(dict(nextStops=[dict(name=after)]) if q.get("fetchStops") else {}))
                for i, (line, way, to, after) in enumerate(REAL)]
    events.fail = []
    monkeypatch.setattr(t, "events", events)
    dev = dict(verified=True, near=[dict(id=STOP, name="Pferdeweg")], stop_windows={"12345678": [dict(id=STOP, name="Pferdeweg")]})
    return lambda text: d.operate({}, dev, text, None), asked, events


def test_directions_are_grouped(real):
    send, asked, _ = real
    menu = send("dest near 0").splitlines()
    # Each direction once, without the destinations it consists of.
    assert menu[1:] == ["über Berkefeldweg\t141, 241", "über Krankenhaus Mariahilf\t141, 146, 241", "Freizeitbad MidSommerland\t146"]
    prefix = "to "+menu[0].split("\t")[1]
    for command in ("stop 0", "rides 12345678 0 0", "ridepage 12345678 0 0"):
        board = send(f"{prefix} 1 {command}").splitlines()
        assert board[1].endswith("\tüber Krankenhaus Mariahilf")
        assert {r.split("\t")[4] for r in board[2:]} == {"AIRBUS", "Heykenaubrook", "S Neugraben", "Bostelbek"}
    assert len(send(f"{prefix} 2 stop 0").splitlines()) == 3  # A single destination works as before.
    # Known next stops are not asked for again.
    send("dest near 0")
    assert sum("fetchStops" in q for q in asked) == 1


def test_favorites_group_only_chosen_lines(real):
    send, _, _ = real
    t.stops([dict(id=STOP, name="Pferdeweg", lines=[dict(key=["VB", "141", w], to=[]) for w in "01"])])
    ref = send("bus 3").splitlines()[0].split("\t")[2]
    menu = send(f"dest saved {ref} 0").splitlines()
    assert menu[1:3] == ["über Berkefeldweg\t141", "über Krankenhaus Mariahilf\t141"] and len(menu) == 3
    assert "S Neugraben" not in send("to "+menu[0].split("\t")[1]+" 0 bus 3")


def test_grouping_never_blocks_the_choice(real):
    send, asked, events = real
    events.fail = [ValueError("size")]
    assert "über" in send("dest near 0") and [q["window"] for q in asked if "fetchStops" in q] == [7200, 1200]
    t.nexts.clear()
    events.fail = [OSError()]
    menu = send("dest near 0")
    assert "über" not in menu and len(menu.splitlines()) == 9


def test_missing_stop_follows_its_line(real, monkeypatch):
    send, _, events = real
    monkeypatch.setitem(globals(), "REAL", [r[:3]+("",) if r[2] == "Bostelbek" else r for r in REAL])
    assert len(send("dest near 0").splitlines()) == 4
    # Unknown lines stay on their own, below the directions.
    monkeypatch.setitem(globals(), "REAL", [r[:3]+("",) if r[2] == "Vorderkamp" else r for r in REAL])
    t.nexts.clear()
    assert send("dest near 0").splitlines()[1:] == ["über Berkefeldweg\t141", "über Krankenhaus Mariahilf\t141, 146, 241",
                                                  "Freizeitbad MidSommerland\t146", "Vorderkamp\t241"]


def test_same_destination_two_ways(real, monkeypatch):
    send, _, _ = real
    monkeypatch.setitem(globals(), "REAL", [("1", "0", "Markt", "Nord"), ("2", "0", "Markt", "Süd"), ("3", "0", "Hafen", "West")])
    menu = send("dest near 0").splitlines()
    assert menu[1:] == ["über Nord\t1", "über Süd\t2", "Hafen\t3"]
    board = send("to "+menu[0].split("\t")[1]+" 1 stop 0").splitlines()
    assert [r.split("\t")[0] for r in board[2:]] == ["2"]


def test_one_common_direction_is_no_group(real, monkeypatch):
    send, _, _ = real
    monkeypatch.setattr(t, "following", lambda stop, pairs: dict.fromkeys(pairs, ("Markt", "")))
    assert "über" not in send("dest near 0")
    monkeypatch.setattr(t, "following", lambda stop, pairs: dict.fromkeys(pairs, ("Markt", "Bahnhof")))
    assert "Bahnhof" not in send("dest near 0") and len(send("dest near 0").splitlines()) == 9


def test_larger_stops_come_first(real, monkeypatch):
    send, _, events = real
    # Sizes as Transitous gives them for these lines.
    small, station, end = dict(name="Berkefeldweg", importance=.00013), dict(name="S Harburg Rathaus", importance=.0097), dict(name="S Neugraben", importance=.0088)
    clinic, ring = dict(name="Krankenhaus Mariahilf", importance=.00012), dict(name="Harburger Ring", importance=.00054)
    courses = {"Vorderkamp": [small, station, ring], "An der Eiche": [small, station, ring], "Freizeitbad MidSommerland": [dict(name="Am Fuchsberg", importance=.00003), station],
               "S Neugraben": [clinic, end], "Bostelbek": [clinic], "AIRBUS": [clinic], "Heykenaubrook": [clinic]}

    def with_courses(stop, **q):
        rows = events(stop, **q)
        for x in rows:
            x["place"].update(name="Pferdeweg", importance=.00016)
            if q.get("fetchStops"):
                x["nextStops"] = courses.get(x["headsign"], [])
        return rows
    monkeypatch.setattr(t, "events", with_courses)
    menu = send("dest near 0").splitlines()
    # Meckelfeld has no course of its own, but leaves like An der Eiche.
    assert menu[1:] == ["S Harburg Rathaus\t141, 146, 241", "S Neugraben\t141", "über Krankenhaus Mariahilf\t141, 146, 241", "Meckelfeld, Schulzentrum\t141"]
    board = send("to "+menu[0].split("\t")[1]+" 0 stop 0").splitlines()
    assert board[1].endswith("\tS Harburg Rathaus")
    assert {r.split("\t")[4] for r in board[2:]} == {"Vorderkamp", "An der Eiche", "Freizeitbad MidSommerland"}


def test_what_counts_as_larger():
    def ahead(*sizes):
        return [dict(name=f"H{i}", importance=s) for i, s in enumerate(sizes)]
    here = dict(name="Hier", importance=.0002)
    assert t.hub(here, ahead(.0003, .0007, .05)) == "H1"
    assert t.hub(here, ahead(.0003, .0005)) == "" and t.hub(dict(name="Hier"), ahead(.0002, .0003)) == ""
    assert t.hub(here, []) == "" and t.hub(here, [dict(name="Ohne Wert")]) == ""
    # From a station: another station stands out, a slightly busier stop does not. Never back to the start.
    station = dict(name="Bahnhof", importance=.009)
    assert t.hub(station, ahead(.0001, .0002, .0001, .0088)) == "H3"
    assert t.hub(station, ahead(.0001, .0002, .0001, .002)) == ""
    at, far = dict(station, lat=53.55, lon=10.0), ahead(.0001, .0002, .0001, .0001)
    for lat, name in ((53.553, ""), (53.56, "ZOB")):
        assert t.hub(at, [dict(name="ZOB", importance=.0088, lat=lat, lon=10.001)]+far) == name
    assert t.hub(station, ahead(.0001, .0001, .0001)+[dict(name="Bahnhof", importance=.05)]) == ""
