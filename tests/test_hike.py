import json
import sqlite3

import pytest

from server import map_build as build, map_draw as draw, map_live as live, map_places, map_trails, maps
from tests.map_tiles import tile
from tests.test_live import ask, net, split  # noqa: F401


def answer(**more):
    way = lambda key, *points: dict(type="way", id=key, geometry=[dict(lat=a, lon=b) for a, b in points])  # noqa: E731
    return json.dumps(dict(elements=[
        way(1, (50.94, 6.95), (50.941, 6.96), (50.942, 6.97)), way(2, (50.95, 6.96), (50.95, 6.98)), way(3, (50.95, 6.96)),
        dict(type="relation", id=9, tags=dict(network="lwn", name="Rundweg\tNord", **{"osmc:symbol": "red:white:red_dot"})), dict(type="way", id=1),
        dict(type="relation", id=8, tags=dict(network="iwn", ref="E1", name="Fernweg")), dict(type="way", id=1), dict(type="way", id=3),
        dict(type="relation", id=7, tags={}), dict(type="way", id=2)], **more))


@pytest.fixture
def service(monkeypatch):
    state = {"fail": False, "asked": []}

    def request(query, opener, agent, waits=None):
        state["asked"].append(query)
        if state["fail"]:
            raise OSError()
        return answer()
    monkeypatch.setattr(map_places, "request", request)
    monkeypatch.setattr(map_places, "fetch", lambda *a: (b"H\t\tS0:1\nx", 1))
    return state


@pytest.fixture
def area(tmp_path, monkeypatch, service):
    monkeypatch.setenv("RH_DB", str(tmp_path/"h.sqlite"))
    monkeypatch.setattr(maps, "start", lambda: None)
    monkeypatch.setattr(build, "http", lambda url, limit: b'{"tiles":["https://tiles.openfreemap.org/planet/1_pt/{z}/{x}/{y}.pbf"]}'
                        if url == build.SOURCE else tile(*map(int, url[:-4].split("/")[-3:])))
    assert maps.add(dict(place="50.94,6.96,Köln", radius="3", type="hike")) == ""
    key = maps.rows()[0]["id"]
    build.run(key)
    return key


def lines(key):
    row = maps.get(key)
    size = next(build.ENTRY.iter_unpack(row["listing"]))[4]
    return maps.path(key, row["version"]).read_bytes()[:size].decode().splitlines()


def test_routes(service):
    found = map_trails.collect([(50, 6, 51, 7)], None, "x")
    assert len(found) == 2  # A way with a single point cannot be drawn.
    assert found[0][0] == 0 and found[0][1] == [(0, "E1", "Fernweg", ""), (2, "", "RundwegNord", "red:white:red_dot")] and len(found[0][2]) == 6
    assert found[1][0] == 2
    assert "50.00000,6.00000,51.00000,7.00000" in service["asked"][0]
    with pytest.raises(ValueError):
        map_trails.read(answer(remark="runtime error: timed out"), {}, {})


@pytest.mark.parametrize("symbol,sign", [("red:white:red_dot", "white red dot"), ("blue:white:blue_bar:E3:black", "white blue bar"),
                                         ("red:white::EB:red", ""), ("blue:blue:shell_modern", ""), ("", ""), ("x", ""), ("a:white:red_bar;x", "white red ")])
def test_waymarks(symbol, sign):
    assert draw.waymark(symbol) == (sign if len(sign.split()) == 3 else "")


def test_every_sign_and_symbol_draws():
    labels = [(1, 60*i+30, 40, f"white red {s}", 9, True, 0, 0, "sign") for i, s in enumerate(draw.SIGNS)]
    labels += [(1, 60*i+30, 120, "", 9, True, (1, 2, 3), 0, (1, 2, 3, s)) for i, s in enumerate(("peak", "house", "star", "drop", "square", "post", "dot"))]
    kept = draw.place(labels)
    assert len({id(v) for c in kept.values() for v in c}) == len(labels)
    picture = draw.picture(14, 0, 0, 1024, [], kept, (1, []))
    assert all(len(picture.crop((60*i+20, 30, 60*i+40, 50)).getcolors()) > 1 for i in range(len(draw.SIGNS)))


def test_hiking_map(area):
    row = maps.get(area)
    assert row["state"] == "ready" and row["source"].startswith("W1 ") and maps.command("map").endswith("\tW")
    names = [line.split("\t")[0] for line in lines(area)]
    assert "Hoher Berg" in names and "Kante" not in names and names.count("Fernweg") == 1 and "RundwegNord" in names
    page = maps.render().body.decode()
    assert "Wandern · 3 km" in page and "Zu Standard wechseln" in page


def test_change_type(area):
    hiking = maps.get(area)["version"]
    assert maps.handle(dict(csrf=maps.csrf, action="type", type="", id=area)).status_code == 303
    # Until the new one is drawn, the phone still gets the hiking map.
    assert maps.get(area)["state"] == "wait" and maps.command("map").endswith("\tW")
    build.run(area)
    assert maps.get(area)["version"] != hiking and not maps.command("map").endswith("\tW")
    assert "Hoher Berg" not in [line.split("\t")[0] for line in lines(area)]


def test_service_down(area, service):
    version = maps.get(area)["version"]
    service["fail"] = True
    build.run(area)  # Same map data: routes stay as they are.
    assert maps.get(area)["state"] == "ready"
    maps.change(area, source="W0 old")
    build.run(area)
    row = maps.get(area)
    assert row["state"] == "error" and "bisherige Karte" in row["note"] and row["version"] == version


def test_live(net, service, monkeypatch):  # noqa: F811
    live.cells.clear()
    live.brief.clear()
    x, y = (int(v//512)*2 for v in draw.position(50.94, 6.96, 15))
    standard = split(ask(f"map live 15 {x} {y}"))[0]
    assert not service["asked"]
    service["fail"] = True
    first = ask(f"map live W 15 {x} {y}")
    assert first[:3] == b"LIT" and split(b"LIV"+first[3:])[0] != standard
    service["fail"] = False
    monkeypatch.setattr(live, "BRIEF", -1)
    live.cells.clear()
    full = ask(f"map live W 15 {x} {y}")
    assert full[:3] == b"LIV" and full[3:] != first[3:] and len(service["asked"]) == 2
    # Neighbours use the same routes, wide views do not ask at all.
    ask(f"map live W 15 {x+2 if x % 8 < 6 else x-2} {y}")
    ask("map live W 11 1063 685")
    assert len(service["asked"]) == 2
    assert split(ask(f"map live 15 {x} {y}"))[0] == standard


def test_former_database(tmp_path, monkeypatch):
    monkeypatch.setenv("RH_DB", str(tmp_path/"o.sqlite"))
    with sqlite3.connect(tmp_path/"o.sqlite") as db:
        db.execute("CREATE TABLE maps(id TEXT PRIMARY KEY, name TEXT, lat REAL, lon REAL, radius INTEGER, fine INTEGER, state TEXT, note TEXT DEFAULT '', percent INTEGER DEFAULT 0,"
                   "source TEXT DEFAULT '', version TEXT DEFAULT '', bytes INTEGER DEFAULT 0, built TEXT DEFAULT '', listing BLOB, preview BLOB)")
        db.execute("INSERT INTO maps(id,name,lat,lon,radius,fine,state) VALUES('a','Alt',50,7,3,0,'wait')")
    assert maps.rows()[0]["hike"] == 0 and maps.get("a")["shops"] is None
