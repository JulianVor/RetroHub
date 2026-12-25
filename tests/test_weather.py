import pytest
from fastapi.testclient import TestClient
from server import weather as w, app as s
from lan_test import create
from local_weather import desktop


@pytest.fixture
def ui(tmp_path, monkeypatch):
    monkeypatch.setenv("RH_DB", str(tmp_path / "weather.sqlite"))
    monkeypatch.setenv("RH_KEY", "x"*32)
    monkeypatch.setattr(s, "count", 0)
    monkeypatch.setattr(w, "retry", {})
    return TestClient(desktop, base_url="http://127.0.0.1:18767")


def sample(lat, lon):
    return {"current":dict(time="2026-12-24T12:15", temperature_2m=8, precipitation=0,
                           wind_speed_10m=13, weather_code=3),
            "daily":dict(time=[f"2026-12-{n}" for n in range(24,29)],
                         **{key:[1]*5 for key in w.DAILY})}


def test_select(ui, monkeypatch):
    calls = []
    def fetch(points):
        calls.append(points)
        return [sample(*p) for p in points]
    monkeypatch.setattr(w, "fetch", fetch)
    phone = TestClient(create("192.168.1.23"), client=("192.168.1.23", 80))
    assert phone.get("/v1/weather").status_code == 404
    assert ui.get("/", headers={"host":"example.org"}).status_code == 403
    assert ui.post("/", data={"code":"10115"}).status_code == 403
    assert TestClient(s.app).get("/v1/weather").status_code == 403
    assert TestClient(create("192.168.1.23")).get("/v1/weather").status_code == 403
    data = {"csrf":s.csrf, "code":"01945"}
    assert ui.post("/", data=data).text.count('class="place"') > 1
    assert not w.spots()
    for code, name in [("10115","Berlin"), ("01067","Dresden")]:
        data["code"]=code
        assert name in ui.post("/",data=data).text
        for old in w.spots():
            w.remove(old["id"])
        assert name in ui.post("/",data=dict(data,place="0")).text
        assert [r["code"] for r in w.spots()] == [code]
        r = phone.get("/v1/weather")
        assert r.content.startswith(("W1 "+name).encode())
        assert len(r.content)<=512 and len(r.content.splitlines())==9
        assert phone.get("/v1/weather").content == r.content
    assert len(calls)==2 and calls[0]!=calls[1]
    assert "Kein Treffer" in ui.post("/",data=dict(data,code="00000")).text
    assert w.spots()[0]["code"]=="01067"


def test_temperature_curve(ui, monkeypatch):
    from datetime import datetime, timedelta
    data=sample(0,0)
    data["daily"]["time"].append("2026-12-29")
    for key in w.DAILY:
        data["daily"][key].append(2)
    start=datetime(2026,12,24)
    data["hourly"]=dict(time=[(start+timedelta(hours=i)).isoformat() for i in range(48)],
                        temperature_2m=[i-22 for i in range(48)])
    calls=[]
    def fetch(*args):
        calls.append(True)
        return [data]
    monkeypatch.setattr(w,"fetch",fetch)
    w.select("10115",0)
    phone=TestClient(create("192.168.1.23"),client=("192.168.1.23",80))
    old=phone.get("/v1/weather").content
    assert old.startswith(b"W1 ") and old.splitlines()[4].startswith(b"Do ")
    body=phone.get("/v1/weather",headers={"X-RetroHub-Weather":"2"}).content
    lines=body.splitlines()
    assert len(body)<=512 and len(lines)==10 and body.startswith(b"W2 ")
    assert lines[4].startswith(b"Fr ") and lines[8].startswith(b"Di ")
    points=lines[9].split()
    assert len(points)==24 and points[0]==b"13:-9" and points[11]==b"00:2" and points[-1]==b"12:14"
    assert len(calls)==1


def test_outage(ui, monkeypatch):
    w.select("10115",0)
    monkeypatch.setattr(w,"fetch",lambda *a: [{}])
    assert w.forecast().status_code==503
    assert w.spots()[0]["body"] is None


def test_several_places(ui, monkeypatch):
    calls = []
    broken = set()
    def fetch(points):
        calls.append(len(points))
        return [{} if p[0] in broken else sample(*p) for p in points]
    monkeypatch.setattr(w, "fetch", fetch)
    phone = TestClient(create("192.168.1.23"), client=("192.168.1.23", 80))
    def names():
        body = phone.get("/v1/weather", headers={"X-RetroHub-Weather":"3"}).text
        return [x for x in body.split("\n") if x.startswith("W")]
    data = dict(csrf=s.csrf, place="0")
    for code in ("10115", "01067", "20095", "10115"):
        ui.post("/", data=dict(data, code=code))
    assert names() == ["W1 Berlin", "W1 Dresden", "W1 Hamburg"]
    assert calls[-1] == 3
    page = ui.get("/").text
    assert page.count('class="sky"') == 3 and page.count("Nach oben") == 2

    # Order, removal and manipulated numbers.
    ids = [r["id"] for r in w.spots()]
    ui.post("/", data=dict(csrf=s.csrf, spot=ids[2], action="up"))
    ui.post("/", data=dict(csrf=s.csrf, spot=ids[0], action="remove"))
    assert names() == ["W1 Hamburg", "W1 Dresden"]
    assert phone.get("/v1/weather").text.startswith("W1 Hamburg")
    ui.post("/", data=dict(csrf=s.csrf, spot=ids[2], action="up"))
    ui.post("/", data=dict(csrf=s.csrf, spot=999, action="remove"))
    assert ui.post("/", data=dict(csrf=s.csrf, spot="x", action="remove")).status_code == 400
    assert ui.post("/", data=dict(csrf="x", spot=ids[1], action="remove")).status_code == 403
    assert names() == ["W1 Hamburg", "W1 Dresden"]

    # One place without data does not hide the others.
    broken.add(w.places("80331")[0][2])
    w.select("80331", 0)
    assert names() == ["W1 Hamburg", "W1 Dresden", "W0 München"]
    assert "gerade nicht erreichbar" in ui.get("/").text
    for code in ("10115", "50667", "60311"):
        assert w.select(code, 0)
    assert "Höchstens 6" in ui.post("/", data=dict(data, code="70173")).text and len(w.spots()) == 6
    body = phone.get("/v1/weather", headers={"X-RetroHub-Weather":"3"}).content
    assert len(body) < 4096


def test_old_place_is_kept(ui):
    import os
    import sqlite3
    db = sqlite3.connect(os.environ["RH_DB"])
    db.execute("CREATE TABLE weather (id INTEGER PRIMARY KEY CHECK(id=1), code TEXT, name TEXT, lat REAL, lon REAL, stamp REAL DEFAULT 0, body BLOB)")
    db.execute("INSERT INTO weather(id,code,name,lat,lon) VALUES(1,'21073','Hamburg',53.46,9.97)")
    db.commit()
    db.close()
    assert [(r["code"], r["name"], r["lat"]) for r in w.spots()] == [("21073", "Hamburg", 53.46)]
    w.remove(w.spots()[0]["id"])
    assert w.spots() == []


def test_one_request_for_all_places(monkeypatch):
    import io
    import json
    from urllib.parse import parse_qs, urlsplit
    asked = []
    class Opener:
        def open(self, url, timeout):
            asked.append(parse_qs(urlsplit(url).query))
            answer = io.BytesIO(json.dumps([dict(a=1), dict(a=2)] if "," in asked[-1]["latitude"][0] else dict(a=1)).encode())
            answer.headers = {}
            return answer
    monkeypatch.setattr(w, "build_opener", lambda *_: Opener())
    assert w.fetch([(52.5, 13.4), (53.46, 9.97)]) == [dict(a=1), dict(a=2)]
    assert asked[0]["latitude"] == ["52.5,53.46"] and asked[0]["longitude"] == ["13.4,9.97"]
    assert w.fetch([(52.5, 13.4)]) == [dict(a=1)]
