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
    def fetch(lat, lon):
        calls.append((lat,lon))
        return sample(lat,lon)
    monkeypatch.setattr(w, "fetch", fetch)
    phone = TestClient(create("192.168.1.23"), client=("192.168.1.23", 80))
    assert phone.get("/v1/weather").status_code == 404
    assert ui.get("/", headers={"host":"example.org"}).status_code == 403
    assert ui.post("/", data={"code":"10115"}).status_code == 403
    assert TestClient(s.app).get("/v1/weather").status_code == 403
    assert TestClient(create("192.168.1.23")).get("/v1/weather").status_code == 403
    data = {"csrf":s.csrf, "code":"01945"}
    assert ui.post("/", data=data).text.count('class="place"') > 1
    assert not w.current()
    for code, name in [("10115","Berlin"), ("01067","Dresden")]:
        data["code"]=code
        assert name in ui.post("/",data=data).text
        assert name in ui.post("/",data=dict(data,place="0")).text
        assert w.current()["code"] == code
        r = phone.get("/v1/weather")
        assert r.content.startswith(("W1 "+name).encode())
        assert len(r.content)<=512 and len(r.content.splitlines())==9
        assert phone.get("/v1/weather").content == r.content
    assert len(calls)==2 and calls[0]!=calls[1]
    assert "Kein Treffer" in ui.post("/",data=dict(data,code="00000")).text
    assert w.current()["code"]=="01067"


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
        return data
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
    monkeypatch.setattr(w,"fetch",lambda *a: {})
    assert w.forecast().status_code==503
    assert w.current()["body"] is None
