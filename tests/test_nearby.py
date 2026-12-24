import re

import pytest

from server import device as d, hvv, transit as t
from tests.test_transit import act, trip, ui  # noqa: F401

LAT, LON = 53.45877, 9.95655


def platform(name, north, ident, modes=("BUS",)):
    return dict(name=name, stopId=ident, lat=LAT+north/111320, lon=LON, modes=list(modes))


@pytest.fixture
def near(ui, monkeypatch):  # noqa: F811
    asked = []

    def fetch(path, **q):
        asked.append((path, q))
        if path == "v1/map/stops":
            return [platform("Weg", 60, "w1"), platform("Weg", -20, "w2", ["BUS", "SUBURBAN"]), platform("Platz\tA", 95, "p"),
                    platform("Fern", 5, "ice", ["HIGHSPEED_RAIL"]), platform("Weit", 180, "far")]
        assert q["stopId"] == "w2"
        return dict(stopTimes=[trip(str(n), "0", "Nord", n+1) for n in range(12)])
    monkeypatch.setattr(t, "fetch", fetch)
    dev = dict(verified=True)
    return ui, asked, lambda command: d.operate({}, dev, command, None)


def test_find_and_open(near):
    ui, asked, send = near
    assert send("stop 0").startswith("E\t")
    assert send("near 5345877 995655 12").split("\n") == [
        "N\t0\t2\tUmkreis 100 m (±12 m)", "0\t20 m · Bus, S-Bahn\tWeg", "1\t95 m · Bus\tPlatz A"]
    # The provider gets a rounded position.
    low, high = (tuple(map(float, asked[0][1][k].split(","))) for k in ("min", "max"))
    assert abs((low[0]+high[0])/2-53.459) < 1e-4 and abs((low[1]+high[1])/2-9.957) < 1e-4
    lines = send("stop 0").split("\n")
    assert lines[1] == "H\tWeg\tok\ttransitous.org" and len(lines) == 14
    assert send("stop 2").startswith("E\t")
    # Nothing is stored.
    assert t.stops() == [] and "Noch keine Haltestelle" in ui.get("/transit").text


def test_radius(near):
    ui, _, send = near
    assert 'value="100"' in ui.get("/transit").text
    for bad in ("", "49", "1001", "1e3", "٥٥"):
        assert "zwischen 50 und 1000" in act(ui, "radius", metres=bad).text
    assert 'value="200"' in act(ui, "radius", metres="200").text
    assert send("near 5345877 995655 0").split("\n")[0] == "N\t0\t3\tUmkreis 200 m"
    act(ui, "radius", metres="50")
    reply = send("near 5345777 995655 30")
    assert reply.startswith("E\tKeine Haltestelle im Umkreis von 50 m. Die nächste ist Weg, 91 m.") and "±30 m" in reply
    assert send("stop 0").startswith("E\t")


def test_bad_input_and_outage(near, monkeypatch):
    _, _, send = near
    assert send("near 9900000 0 5") == "E\tStandort ungültig."

    def down(*_, **__):
        raise OSError()
    monkeypatch.setattr(t, "fetch", down)
    assert "nicht erreichbar" in send("near 5345877 995655 12")
    assert d.operate({}, dict(verified=False), "near 1 1 1", None).startswith("E\tAm PC")


def test_hvv_first_with_fallback(near, monkeypatch):
    _, asked, send = near
    monkeypatch.setenv("RH_HVV_USER", "demo")
    monkeypatch.setenv("RH_HVV_PASSWORD", "x")
    calls = []

    def call(method, **q):
        calls.append((method, q))
        return dict(results=[dict(id="Master:1", type="STATION", name="Weg", city="Hamburg", combinedName="Weg", serviceTypes=["bus", "a"],
                                  coordinate=dict(x=LON, y=LAT+30/111320))])
    monkeypatch.setattr(hvv, "call", call)
    assert send("near 5345877 995655 12").split("\n")[1:] == ["0\t30 m · Bus, AKN\tWeg"]
    assert calls[0][1]["theName"] == dict(type="STATION", coordinate=dict(x=9.957, y=53.459))
    assert calls[0][1]["maxDistance"] == t.REACH and not asked

    def down(*_, **__):
        raise OSError()
    monkeypatch.setattr(hvv, "call", down)
    assert re.search("Weg$", send("near 5345877 995655 12").split("\n")[1]) and asked
