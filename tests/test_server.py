import pytest
from fastapi.testclient import TestClient
from server import app as s


@pytest.fixture
def client(tmp_path, monkeypatch):
    monkeypatch.setenv("RH_DB", str(tmp_path / "test.sqlite"))
    monkeypatch.setenv("RH_KEY", "a"*32)
    monkeypatch.setattr(s, "count", 0)
    monkeypatch.setattr(s.time, "time", lambda: 1700000000)
    return TestClient(s.app)


def test_wire(client):
    for _ in range(2):
        r = client.get("/v1/ping")
        assert r.content == b"RH1 OK 1700000000 21C\n"
        assert r.headers["cache-control"] == "no-store"
    assert s.stats()[:2] == (2, 44)
    assert client.get("/").status_code == 403
    assert "44 B" in client.get("/", headers={"x-retrohub-key":"a"*32}).text


def test_limits(client, monkeypatch):
    assert client.get("/docs").status_code == 404
    assert client.post("/v1/ping", content="x").status_code == 413
    assert client.get("/v1/ping?url=x").status_code == 400
    monkeypatch.setattr(s, "window", int(s.time.monotonic()/10))
    monkeypatch.setattr(s, "count", 60)
    assert client.get("/").status_code == 429
    assert client.get("/v1/ping").status_code == 200
    monkeypatch.setattr(s, "phone_window", int(s.time.monotonic()/10))
    monkeypatch.setattr(s, "phone_count", 120)
    assert client.get("/v1/ping").status_code == 429
