import io
import struct

import pytest
from fastapi.testclient import TestClient
from PIL import Image

from server import app as main, map_build as build, map_draw as draw, map_places, maps
from tests.map_tiles import tile

PATTERN = "https://tiles.openfreemap.org/planet/%s_pt/{z}/{x}/{y}.pbf"


@pytest.fixture
def area(tmp_path, monkeypatch):
    monkeypatch.setenv("RH_DB", str(tmp_path/"m.sqlite"))
    source = {"release": "20261220_1", "wood": "wood", "calls": []}

    def http(url, limit):
        source["calls"].append(url)
        if url == build.SOURCE:
            return b'{"tiles":["%s"]}' % (PATTERN % source["release"]).encode()
        z, x, y = map(int, url[:-4].split("/")[-3:])
        # Only one tile changes with the next release.
        return tile(z, x, y, source["wood"] if (z, x, y) == source.get("changed") else "wood")
    monkeypatch.setattr(build, "http", http)
    monkeypatch.setattr(maps, "start", lambda: None)
    source["shops"] = b"H\t\tS0:1\nx"

    def fetch(lat, lon, radius, opener, agent, progress):
        if not source["shops"]:
            raise OSError()
        return source["shops"], 1234, ""
    monkeypatch.setattr(map_places, "fetch", lambda *a: fetch(*a)[:2])
    assert maps.add(dict(place="50.94,6.96,Köln", name="", radius="3", fine="0")) == ""
    source["id"] = maps.rows()[0]["id"]
    build.run(source["id"])
    return source


def entries(key):
    return list(build.ENTRY.iter_unpack(maps.get(key)["listing"]))


def fetch(key):
    """Like the phone: all blocks from the answers."""
    row, sizes = maps.get(key), [e[4] for e in entries(key)]
    blocks, asked = [b""]*len(sizes), 0
    while any(len(b) < n for b, n in zip(blocks, sizes)):
        n = next(i for i, b in enumerate(blocks) if len(b) < sizes[i])
        answer = maps.command(f'map next {key} {row["version"]} {n} {len(blocks[n])}')
        assert answer[:3] == b"MAP" and len(answer) <= maps.PART
        at, asked = 3, asked+1
        while at < len(answer):
            i, offset, count = struct.unpack_from(">HIH", answer, at)
            assert offset == len(blocks[i]) and count
            blocks[i] += answer[at+8:at+8+count]
            at += 8+count
        assert at == len(answer)
    return blocks, asked


def test_build_and_fetch(area):
    key = area["id"]
    row = maps.get(key)
    assert row["state"] == "ready" and row["percent"] == 100 and row["note"] == ""
    assert maps.command("map") == f'K\n{key}\tKöln\tready\t{row["version"]}\t{row["bytes"]}'
    blocks, asked = fetch(key)
    assert sum(map(len, blocks)) == row["bytes"] == maps.path(key, row["version"]).stat().st_size and asked < len(blocks)+row["bytes"]//20000
    head = maps.command("map list "+key)
    x, y, radius, micro, length = struct.unpack_from(">IIHIH", head, 11)
    assert head[:11] == b"KAR"+row["version"].encode() and radius == 3 and head[27:27+length].decode() == "Köln"
    assert head[27+length:] == row["listing"]
    assert abs(micro-1505000) < 3000 and (x, y) == tuple(int(v) for v in draw.position(50.94, 6.96, 16))
    # Every tile inside the area is a picture.
    count = 0
    for (zoom, bx, by, _, _), data in zip(entries(key), blocks):
        if zoom == 0 and bx:
            assert data == area["shops"]
            continue
        if zoom == 0:
            lines = data.decode().splitlines()
            assert any(line.startswith("Große Straße 1\t") for line in lines) and all(line.count("\t") == 2 for line in lines)
            continue
        x0, y0, x1, y1 = build.area(50.94, 6.96, 3, zoom)
        at = 64
        for i, n in enumerate(struct.unpack_from(">16I", data)):
            inside = x0 <= bx*4+i % 4 <= x1 and y0 <= by*4+i//4 <= y1
            assert bool(n) == inside
            if n:
                assert Image.open(io.BytesIO(data[at:at+n])).size == (256, 256)
                count += 1
            at += n
        assert at == len(data)
    assert count > 30 and max(e[0] for e in entries(key)) == 15
    assert max(int(u.split("/")[-3]) for u in area["calls"][1:]) == 14
    assert Image.open(io.BytesIO(row["preview"])).size == (512, 340)


def test_only_changed_blocks(area):
    key, first = area["id"], entries(area["id"])
    old = maps.get(key)["version"]
    calls = len(area["calls"])
    # Same map data: only the shops change.
    build.run(key)
    assert len(area["calls"]) == calls+1 and maps.get(key)["version"] == old
    area["shops"] = b"H\t\tS0:2\nxy"
    build.run(key)
    row = maps.get(key)
    assert row["version"] != old and [a[:3] for a, b in zip(first, entries(key)) if a != b] == [(0, 1, 0)] and row["state"] == "ready"
    assert fetch(key)[0][1] == area["shops"]
    # The service is overloaded: the former shops stay.
    area["shops"] = None
    build.run(key)
    assert maps.get(key)["version"] == row["version"] and "überlastet" in maps.get(key)["note"] and maps.get(key)["shops"] == 1234
    first, old = entries(key), row["version"]
    x, y = (int(v//256) for v in draw.position(50.94, 6.96, 14))
    area.update(release="20261227_1", wood="ice", changed=(14, x, y))
    build.run(key)
    second = entries(key)
    different = [a for a, b in zip(first, second) if a != b]
    assert len(first) == len(second) and 1 <= len(different) <= 5 and {e[0] for e in different} == {14, 15}
    assert maps.get(key)["version"] != old and len(list(maps.folder().iterdir())) == 1
    assert "erneuert" in maps.command(f"map next {key} {old} 0 0")


def test_trouble(area, monkeypatch):
    key, version = area["id"], maps.get(area["id"])["version"]
    for bad in ("map list ffffffffffff", f"map next {key} {version} 9999 0", f"map next {key} {version} 0 99999999", "map x", "map list ../../etc"):
        assert maps.command(bad).startswith("E\t")
    area["release"] = "20261227_1"
    monkeypatch.setattr(build, "MAX_BYTES", 2000)
    build.run(key)
    row = maps.get(key)
    # The former map stays available.
    assert row["state"] == "error" and "kleineren Umkreis" in row["note"] and row["version"] == version and fetch(key)
    area["release"] = "../../evil"
    build.run(key)
    assert maps.get(key)["state"] == "error" and not list(maps.folder().glob("*.new"))
    with pytest.raises(ValueError):
        draw.decode(b"\x1a\xff\x01abc")


def test_removed_while_drawing(area):
    key = area["id"]
    area["release"] = "20261227_1"
    with maps.closing(maps.database()) as db, db:
        db.execute("DELETE FROM maps")
    build.run(key)
    maps.tidy()
    assert maps.rows() == [] and list(maps.folder().iterdir()) == []


def test_limits():
    assert len(build.needed(53.55, 10, maps.RADIUS[-1])) < 700 < build.MAX_TILES
    assert len(build.needed(70, 10, maps.RADIUS[-1])) < build.MAX_TILES
    assert build.PARALLEL <= 4 and build.MAX_BYTES <= 50_000_000
    assert "@" not in build.AGENT


def test_find():
    assert maps.find("20095")[0][0] == "Hamburg"
    assert maps.find("köln")[0][0] == "Köln"
    assert maps.find("48.8584, 2.2945")[0][2:] == (48.8584, 2.2945)
    assert maps.find("99.1, 2") == [] and maps.find("K") == [] and maps.find("Gibtsnicht") == []


def test_dashboard(area, monkeypatch):
    monkeypatch.setenv("RH_KEY", "k"*32)
    monkeypatch.setattr(main, "allowed", lambda: True)
    assert TestClient(main.app).get("/maps").status_code == 403
    assert TestClient(main.app).get(f'/maps/preview/{area["id"]}/x').status_code == 403
    client = TestClient(main.app, headers={"X-RetroHub-Key": "k"*32})
    kind = {"content-type": "application/x-www-form-urlencoded"}

    def send(token=maps.csrf, **fields):
        return client.post("/maps", data=dict(fields, csrf=token), headers=kind, follow_redirects=False)
    key = area["id"]
    text = client.get("/maps").text
    assert "Köln" in text and "Bereit" in text and "OpenStreetMap" in text and 'http-equiv' not in text
    assert client.get(f'/maps/preview/{key}/x').headers["content-type"] == "image/png"
    assert client.get("/maps/preview/ffffffffffff/x").status_code == 404
    assert send(token="x", action="search", term="Köln").status_code == 403
    assert "Karte erstellen" in send(action="search", term="Bremen").text
    assert "Kein Ort" in send(action="search", term="Gibtsnicht").text
    assert "bis 10 km" in send(action="add", place="53,8.8,Bremen", radius="15", fine="1").text
    for bad in (dict(place="x"), dict(place="99,8,a", radius="5"), dict(place="nan,8,a", radius="5"), dict(place="53,8,a", radius="500")):
        assert "nicht verständlich" in send(action="add", **bad).text
    assert send(action="add", place="53,8.8,<b>Bremen", radius="15", fine="0").status_code == 303
    waiting = client.get("/maps")
    assert waiting.headers["refresh"] == "10" and "&lt;b&gt;Bremen" in waiting.text and "<b>Bremen" not in waiting.text
    assert send(action="refresh", id=key).status_code == 303 and maps.get(key)["state"] == "wait"
    assert send(action="remove", id=key).status_code == 303
    assert maps.get(key) is None and not list(maps.folder().iterdir())
    for i in range(maps.MAX_MAPS-1):
        maps.add(dict(place="53,8.8,B", radius="3"))
    assert "Höchstens" in send(action="add", place="53,8.8,B", radius="3").text


def test_worker(tmp_path, monkeypatch):
    monkeypatch.setenv("RH_DB", str(tmp_path/"m.sqlite"))
    seen = []

    def process(command, **more):
        seen.append(command[-1])
        if len(seen) == 1:
            maps.change(command[-1], state="ready")
    monkeypatch.setattr(maps.subprocess, "run", process)
    for name in "AB":
        maps.add(dict(place="53,8.8,"+name, radius="3"))
    maps.draw_all()
    assert seen == [r["id"] for r in maps.rows()] and maps.worker is None
    assert [r["state"] for r in maps.rows()] == ["ready", "error"]


def test_map_without_shops(area, monkeypatch):
    """A map from 0.13.0 or one whose first request failed gets its shops later, without drawing again."""
    key = area["id"]
    area.update(shops=None, release="20261227_1")
    monkeypatch.setattr(build, "former", lambda place: {})
    build.run(key)
    assert maps.get(key)["shops"] is None and (0, 1, 0) not in [e[:3] for e in entries(key)] and "Noch ohne Läden" in maps.render().body.decode()


def test_old_table(tmp_path, monkeypatch):
    monkeypatch.setenv("RH_DB", str(tmp_path/"m.sqlite"))
    with maps.closing(maps.sqlite3.connect(tmp_path/"m.sqlite")) as db, db:
        db.execute("CREATE TABLE maps(id TEXT PRIMARY KEY, name TEXT, lat REAL, lon REAL, radius INTEGER, fine INTEGER, state TEXT, note TEXT, "
                   "percent INTEGER, source TEXT, version TEXT, bytes INTEGER, built TEXT, listing BLOB, preview BLOB)")
        db.execute("INSERT INTO maps(id, name) VALUES('a', 'b')")
    assert maps.rows()[0]["shops"] is None and maps.change("a", shops=3) and maps.rows()[0]["shops"] == 3
