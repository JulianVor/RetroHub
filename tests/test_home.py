import re
from datetime import datetime, timedelta, timezone

import pytest

from server import device as d, home, hvv, transit as t
from tests.test_transit import STOP, act, token, ui  # noqa: F401

HERE = "Platz"


def stamp(minutes):
    return (datetime.now(timezone.utc)+timedelta(minutes=minutes, seconds=20)).isoformat().replace("+00:00", "Z")


def ride(line, start, end, here, to, late=None, **more):
    return dict(dict(mode="BUS", routeShortName=line, agencyName="VB", directionId="0", headsign="Endstation", startTime=stamp(start),
                     endTime=stamp(end), scheduledStartTime=stamp(start-(late or 0)), realTime=late is not None, cancelled=False,
                     **{"from": dict(name=here, track="2"), "to": dict(name=to)}), **more)


def walk(start, end, here, to):
    return dict(mode="WALK", startTime=stamp(start), endTime=stamp(end), **{"from": dict(name=here), "to": dict(name=to)})


@pytest.fixture
def plan(ui, monkeypatch):  # noqa: F811
    asked = []
    data = dict(direct=[], itineraries=[
        dict(legs=[ride("9", 30, 40, HERE, "Dorf"), walk(40, 45, "Dorf", "END")]),
        dict(legs=[ride("9", 5, 10, HERE, "Markt", 3), walk(10, 13, "Markt", "Markt"), ride("10", 15, 30, "Markt", "Dorf"), walk(30, 35, "Dorf", "END")]),
        dict(legs=[ride("9", 2, 9, HERE, "Dorf", cancelled=True)]),
        dict(legs=[walk(6, 9, "START", HERE), ride("9", 9, 20, HERE, "Dorf")]),
        dict(legs=[walk(6, 14, HERE, "Kirche"), ride("8", 14, 20, "Kirche", "Dorf")])])

    def fetch(path, **q):
        asked.append((path, q))
        if isinstance(data.get("fail"), Exception):
            raise data["fail"]
        if path == "v1/geocode":
            house = dict(type="ADDRESS", name="Weg <1>", zip="12345", lat=50.123456, lon=10.5, areas=[dict(name="Ort", default=True)])
            return [house, dict(house, lat=50.2), dict(type="STOP", name="Weg")]
        return data
    monkeypatch.setattr(t, "fetch", fetch)
    dev = dict(verified=True, near=[dict(id=STOP, name=HERE)], stop_windows={"abcdef01": [dict(id=STOP, name=HERE)]})
    return ui, data, asked, lambda text: d.operate({}, dev, text, None)


def enter(ui):  # noqa: F811
    r = act(ui, "home-search", q="Weg 1 Ort")
    assert r.text.count("Übernehmen") == 1 and "Weg &lt;1&gt;, 12345 Ort" in r.text
    return act(ui, "home-pick", token=token(r), i="0")


def test_address(plan):
    ui, data, asked, send = plan  # noqa: F811
    assert send("home near 0") == home.MISSING and not asked
    assert "Weg &lt;1&gt;, 12345 Ort" in enter(ui).text
    with t.closing(home.database()) as db:
        assert b"Weg" not in db.execute("SELECT payload FROM home").fetchone()[0]
    assert "Straße, Hausnummer" in act(ui, "home-search", q="Weg").text
    assert "abgelaufen" in act(ui, "home-pick", token="x", i="0").text
    data["fail"] = OSError()
    assert "nicht erreichbar" in act(ui, "home-search", q="Weg 1 Ort").text
    assert "Weg &lt;1&gt;" not in act(ui, "home-drop").text and home.address() is None


def test_new_key_forgets_the_address(plan, monkeypatch):
    enter(plan[0])
    monkeypatch.setenv("RH_KEY", "b"*32)
    assert home.address() is None


def test_connections(plan):
    ui, data, asked, send = plan  # noqa: F811
    enter(ui)
    for source in ("near 0", "map abcdef01 0"):
        rows = [x.split("\t") for x in send("home "+source).split("\n")]
        assert rows[0][0] == "R" and rows[0][2:] == [HERE, "transitous.org"]
        assert [(x[2], x[4]) for x in rows if x[0] == "C"] == [("5", "30"), ("6", "14"), ("9", "11"), ("30", "15")]
    path, q = asked[-1]
    assert path == "v6/plan" and q["fromPlace"] == STOP and q["toPlace"] == "50.12346,10.50000"
    assert "HIGHSPEED" not in q["transitModes"] and "REGIONAL_RAIL" in q["transitModes"]
    assert [x[:2] for x in rows[1:7]] == [["C", rows[1][1]], ["V", "9"], ["W", "3"], ["V", "10"], ["W", "5"], ["C", rows[6][1]]]
    assert rows[2][4:8] == ["L3", HERE, "2", "Endstation"] and rows[2][9] == "Markt" and rows[4][4] == "P"
    assert rows[3][2] == "Umsteigen" and rows[5][2] == "Fußweg nach Hause"
    text = [x[2] for x in rows if x[0] == "W"]
    assert "Zum Steig an dieser Haltestelle" in text and "Fußweg bis Kirche" in text
    assert all(len(x) == 10 for x in rows if x[0] == "V")


def test_only_a_walk_or_nothing(plan):
    ui, data, _, send = plan  # noqa: F811
    enter(ui)
    data["itineraries"] = []
    assert send("home near 0") == "E\tKeine Verbindung nach Hause gefunden."
    data["direct"] = [dict(legs=[walk(0, 8, "START", "END")])]
    assert re.fullmatch(r"R\t.*\nC\t[\d:]+\t0\t[\d:]+\t8\nW\t8\tFußweg nach Hause", send("home near 0"))
    data["fail"] = OSError()
    assert "nicht erreichbar" in send("home near 0")
    assert send("home near 7") == send("home x") == home.favorites.STALE


def test_reply_fits(plan):
    ui, data, _, send = plan  # noqa: F811
    enter(ui)
    data["itineraries"] = [dict(legs=[ride(f"{i}{k}", 5+i+k, 6+i+k, "Ä"*60, "Ü"*60) for k in range(6)]) for i in range(8)]
    text = send("home near 0")
    assert 1 <= text.count("\nC\t") < 6 and len(text.encode()) <= 4500


def test_hvv(plan, monkeypatch):
    calls = []
    now = datetime.now(home.BERLIN)
    at = lambda minutes: dict(date=f"{now+timedelta(minutes=minutes):%d.%m.%Y}", time=f"{now+timedelta(minutes=minutes):%H:%M}")
    line = lambda kind, **x: dict(type=dict(simpleType=kind), **x)
    schedule = dict(scheduleElements=[
        {"from": dict(name="Pferdeweg", depTime=at(5), depDelay=120, platform="1"), "to": dict(name="Rathaus", arrTime=at(15)), "line": line("BUS", name="141", direction="Neugraben")},
        {"from": dict(name="Rathaus", depTime=at(15)), "to": dict(name="Rathaus S", arrTime=at(18)), "line": line("CHANGE", name="Umstiegsfußweg")},
        {"from": dict(name="Rathaus S", depTime=at(20)), "to": dict(name="Weg 1", arrTime=at(30)), "line": line("TRAIN", name="S3")}])

    def call(method, **q):
        calls.append((method, q))
        return dict(realtimeSchedules=[schedule, schedule], individualTrack=dict(type="FOOTPATH", time=25)) if method == "getRoute" else dict(
            results=[dict(type="ADDRESS", id="A", name="Weg 1", city="Ort", combinedName="Ort, Weg 1", coordinate=dict(x=10.5, y=50.1))])
    monkeypatch.setattr(hvv, "call", call)
    monkeypatch.setattr(hvv, "account", lambda: True)
    station = dict(id="Master:1", name="Pferdeweg", type="STATION")
    dev = dict(verified=True, near=[dict(id="hvv:Master:1", name="Pferdeweg", station=station)])
    enter(plan[0])
    rows = [x.split("\t") for x in d.operate({}, dev, "home near 0", None).split("\n")]
    assert rows[0][3] == "hvv.de" and [x[0] for x in rows] == list("RCWCVWV")
    assert rows[4][1] == "141" and rows[4][4:7] == ["L2", "Pferdeweg", "1"] and rows[6][4] == "P" and rows[5][2] == "Fußweg bis Rathaus S"
    assert calls[-1][1]["start"] == station and calls[-1][1]["dest"]["type"] == "COORDINATE"
    # Without Transitous the address comes from hvv and is used as it is.
    monkeypatch.setattr(t, "contact", lambda: "")
    found = home.search("Weg 1 Ort")
    assert found[0]["name"] == "Ort, Weg 1"
    home.address(found[0])
    d.operate({}, dev, "home near 0", None)
    assert calls[-1][1]["dest"]["id"] == "A"
