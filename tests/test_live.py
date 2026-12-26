import io
import time

import pytest
from PIL import Image

from server import map_build as build, map_draw as draw, map_live as live, map_places, maps, weather
from tests.map_tiles import tile
from tests.test_places import row


@pytest.fixture
def net(tmp_path, monkeypatch):
    monkeypatch.setenv("RH_DB", str(tmp_path/"l.sqlite"))
    state = {"calls": [], "fail": False, "slow": 0}

    def http(url, limit):
        state["calls"].append(url)
        time.sleep(state["slow"])
        if state["fail"]:
            raise OSError()
        if url == build.SOURCE:
            return b'{"tiles":["https://tiles.openfreemap.org/planet/1_pt/{z}/{x}/{y}.pbf"]}'
        return tile(*map(int, url[:-4].split("/")[-3:]))
    monkeypatch.setattr(build, "http", http)
    monkeypatch.setattr(maps, "start", lambda: None)
    for store in (live.layers, live.pictures, live.jobs, live.pending):
        store.clear()
    live.source.update(until=0)
    return state


def ask(command):
    for _ in range(100):
        answer = maps.command(command)
        if answer != "WAIT":
            return answer
        time.sleep(.02)
    raise AssertionError("waiting")


def split(data):
    assert data[:3] == b"LIV" and len(data) <= live.LIMIT
    out, at = {}, 3
    while at < len(data):
        size = int.from_bytes(data[at+1:at+5], "big")
        out[data[at]] = data[at+5:at+5+size]
        at += 5+size
    assert at == len(data)
    return out


@pytest.mark.parametrize("zoom,sources", [(10, 4), (13, 4), (14, 4), (15, 1), (16, 1), (17, 1)])
def test_tiles(net, zoom, sources):
    x, y = (int(v//512)*2 for v in draw.position(53.5, 10, zoom))
    got = split(ask(f"map live {zoom} {x} {y} {x+1} {y} {x} {y+1} {x+1} {y+1}"))
    assert sorted(got) == [0, 1, 2, 3] and all(Image.open(io.BytesIO(d)).size == (256, 256) for d in got.values())
    assert len(net["calls"]) == 1+sources
    ask(f"map live {zoom} {x+1} {y+1}")
    assert len(net["calls"]) == 1+sources


def test_size_and_limits(net, monkeypatch):
    x, y = (int(v//512)*2 for v in draw.position(53.5, 10, 14))
    one = len(split(ask(f"map live 14 {x} {y}"))[0])
    monkeypatch.setattr(live, "LIMIT", one*2+20)
    assert 1 <= len(split(ask(f"map live 14 {x} {y} {x+1} {y} {x} {y+1} {x+1} {y+1}"))) < 4
    for bad in ("map live 09 1 1", "map live 18 1 1", "map live 10 1024 1", "map live 10 1 1 1", "map live 10", "map live 10"+" 1 1"*7):
        assert maps.command(bad).startswith("E\t")
    assert isinstance(ask("map live 10 1023 1023"), bytes)


def test_slow_and_broken(net, monkeypatch):
    net["fail"] = True
    assert "antwortet gerade nicht" in ask("map live 14 8646 5295")
    net["fail"] = False
    assert split(ask("map live 14 8646 5295"))


def test_labels_stay_inside():
    names = [(1, 101, 300, "Langer Name", 12, True, 0, 0, None), (1, 300, 611, "Ort", 12, True, 0, 0, (1, 2, 3)),
             (1, 105, 300, "Straße am Rand", 10, False, 0, 30, "street"), (1, 350, 350, "Straße", 10, False, 0, 30, "street")]
    found = list(live.fit(names, 100, 100, 512))
    assert [f[3] for f in found] == ["Langer Name", "Ort", "Straße"]
    half = draw.width("Langer Name", 12, True)/2
    assert found[0][1]-half >= 100 and found[1][2] < 600


def test_shops(net, monkeypatch):
    rows = [row(shop="supermarket", name="Nah & Gut", hours="24/7"), row(lat="53.51", shop="supermarket", name="Fern"),
            row(lat="53.501", shop="bakery", name="Bäcker Groß-Mann")]
    asked = []

    def collect(*args):
        asked.append(args)
        if len(asked) == 1:
            raise OSError()
        return rows, "HH"
    monkeypatch.setattr(map_places, "collect", collect)
    x, y = (int(v) for v in draw.position(53.5, 10, 16))
    assert live.coordinates(x, y) == pytest.approx((53.5, 10), abs=1e-4)
    assert "überlastet" in ask(f"map shops S {x} {y}")
    answer = ask(f"map shops S {x} {y}").decode()
    assert answer.startswith("H\t2026") or answer.startswith("H\t20")
    assert answer.index("Nah & Gut") < answer.index("Fern") or "Bäcker" not in answer
    assert "Bäcker" in ask(f"map shops 0 {x} {y} gross mann").decode() and "Fern" not in ask(f"map shops 0 {x} {y} gross mann").decode()
    assert ask(f"map shops W {x} {y}").decode().count("\n") == 1
    assert len(asked) == 2 and asked[0][2] == live.REACH
    assert maps.command("map shops S 99999999 1").startswith("E\t")


def test_home_and_find(net):
    x, y = maps.command("map home").split("\t")
    assert abs(int(x)-8875000) < 9000
    weather.select("21073", 0)
    x, y = map(int, maps.command("map home").split("\t"))
    lat, lon = live.coordinates(x, y)
    assert abs(lat-53.46) < .1 and abs(lon-9.97) < .1
    first = maps.command("map find Lüneburg").splitlines()
    assert first[0] == "F" and first[1].startswith("Lüneburg") and first[1].count("\t") == 2
    assert maps.command("map find Gibtsnicht") == "F\n"
