import pytest
from fastapi.testclient import TestClient
from lan_test import create, private


def test_private():
    for ip in ("0.0.0.0", "127.0.0.1", "8.8.8.8"):
        with pytest.raises(ValueError):
            private(ip)


def test_lan(tmp_path, monkeypatch):
    monkeypatch.setenv("RH_DB", str(tmp_path / "lan.sqlite"))
    ip = private("192.168.1.23")
    app = create(ip)
    assert TestClient(app).get("/v1/ping", headers={"X-Forwarded-For":ip}).status_code == 403
    client = TestClient(app, client=(ip, 12345))
    assert client.get("/").status_code == 404
    assert len(client.get("/v1/ping").content) == 22
