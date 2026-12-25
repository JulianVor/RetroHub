"""Public phone endpoint of the self-hosted server."""
import re

import pytest
from cryptography.fernet import Fernet
from cryptography.hazmat.primitives.ciphers.aead import AESGCMSIV
from fastapi import Response
from fastapi.testclient import TestClient

from server import app as s, connections as c, device as d
from tests.test_device import Demo

KEY = "k"*64


class Phone:
    def __init__(self, key):
        self.cipher, self.counter = AESGCMSIV(key), 0

    def packet(self, command):
        self.counter += 1
        nonce = b"RHQ1"+self.counter.to_bytes(8, "big")
        return nonce+self.cipher.encrypt(nonce, command.encode(), d.AAD)

    def send(self, command):
        r = post(self.packet(command))
        assert r.status_code == 200
        return self.cipher.decrypt(r.content[:12], r.content[12:], d.AAD).decode()


def post(data, **headers):
    # No dashboard key: this is what Caddy forwards for the phone.
    return TestClient(s.app).post("/v1/sync", content=data,
                                  headers={"content-type": "application/octet-stream", **headers})


@pytest.fixture
def ui(monkeypatch, tmp_path):
    fernet = Fernet(Fernet.generate_key())
    monkeypatch.setenv("RH_KEY", KEY)
    monkeypatch.setenv("RH_DB", str(tmp_path/"server.sqlite"))
    monkeypatch.setattr(c, "sessions", {})
    monkeypatch.setattr(c, "_phone", None)
    monkeypatch.setattr(c, "cipher", lambda: fernet)
    monkeypatch.setattr(c, "settings", lambda local: {} if not local else pytest.fail("local config"))
    monkeypatch.setattr(d, "api_for", lambda *_: Demo())
    monkeypatch.setattr(d.weather, "forecast", lambda curve: Response("W2 Köln\n"))
    monkeypatch.setattr(s, "count", 0)
    monkeypatch.setattr(s, "phone_count", 0)
    return browser()


def browser():
    return TestClient(s.app, base_url="https://testserver", headers={"X-RetroHub-Key": KEY})


def act(ui, action, service="device", **fields):
    csrf = re.search('name="csrf" value="([^"]+)"', ui.get("/integrations").text)[1]
    r = ui.post("/integrations", data=dict(csrf=csrf, service=service, action=action, **fields))
    assert r.status_code == 200
    return r.text


def link(*keys):
    c.grants(dict(local=False), {k: dict(active=True, uid=k, email="demo@example.org",
                                         linked="01.01.2026", refresh="secret-refresh") for k in keys})


def pair(ui, **extra):
    act(ui, "pair")
    phone = Phone(c._phone["device"]["key"])
    assert phone.send("weather").startswith("E")
    proof = phone.send("pair").split("\t")[1]
    act(ui, "verify", proof=proof, **extra)
    return phone


def test_weather_without_google_survives_restart(ui, monkeypatch, tmp_path):
    phone = pair(ui, remember="yes")
    assert phone.send("status") == "REMEMBER"
    assert phone.send("weather") == "W2 Köln\n"
    assert phone.send("tasks").startswith("E")
    old = phone.packet("weather")
    assert post(old).status_code == 200
    raw = (tmp_path/"server.sqlite").read_bytes()
    assert c._phone["device"]["key"].hex().encode() not in raw

    # Restart. Replays stay rejected and browser sessions are irrelevant.
    monkeypatch.setattr(c, "_phone", None)
    c.sessions.clear()
    assert post(old).status_code == 403
    assert phone.send("warm") == "OK"
    monkeypatch.setattr(d.weather, "forecast", lambda curve: Response(status_code=404))
    assert phone.send("weather") == "NOPLACE"
    monkeypatch.setattr(d.weather, "forecast", lambda curve: Response(status_code=503))
    assert phone.send("weather").startswith("E")

    # Any authenticated browser can revoke, permanently.
    act(browser(), "revoke")
    assert post(phone.packet("weather")).status_code == 403
    monkeypatch.setattr(c, "_phone", None)
    assert post(phone.packet("weather")).status_code == 403


def test_temporary_pairing_is_not_stored(ui, monkeypatch):
    phone = pair(ui)
    assert phone.send("status") == "TEMP"
    monkeypatch.setattr(c, "_phone", None)
    assert post(phone.packet("status")).status_code == 403


def test_replaced_key_requires_new_pairing(ui, monkeypatch):
    phone = pair(ui, remember="yes")
    monkeypatch.setattr(c, "_phone", None)
    monkeypatch.setenv("RH_KEY", "n"*64)
    assert post(phone.packet("status")).status_code == 403


def test_google_grants(ui, monkeypatch):
    link("tasks")
    phone = pair(ui, remember="yes")
    assert phone.send("tasks").startswith("S")
    assert phone.send("calendar").startswith("E")
    link("tasks", "calendar")
    page = ui.get("/integrations").text
    assert "secret-refresh" not in page
    device_id = re.search('name="device_id" value="([^"]+)"', page)[1]
    act(ui, "grant", target="calendar", uid="calendar", device_id=device_id)
    assert phone.send("calendar").startswith("S")

    # Pausing withdraws only this service, also after a restart and reactivation.
    act(ui, "toggle", "tasks", value="tasks")
    act(ui, "toggle", "tasks", value="tasks")
    monkeypatch.setattr(c, "_phone", None)
    assert phone.send("tasks").startswith("E")
    assert phone.send("calendar").startswith("S")
    assert phone.send("weather").startswith("W2")

    def broken():
        raise OSError()
    monkeypatch.setattr(c, "cipher", broken)
    assert phone.send("weather").startswith("W2")
    assert phone.send("calendar").startswith("E")
    assert phone.send("close") == "OK"
    assert post(phone.packet("status")).status_code == 403


def test_public_boundary(ui):
    assert TestClient(s.app).get("/integrations").status_code == 403
    assert TestClient(s.app).get("/v1/weather").status_code == 403
    assert TestClient(s.app).get("/v1/sync").status_code == 405
    assert post(b"x"*28).status_code == 413
    assert post(b"x"*(d.BULK+1)).status_code == 413
    assert post(b"x"*40, **{"content-type": "text/plain"}).status_code == 415
    assert post(b"RHQ1"+b"x"*40).status_code == 403
    # More than two full windows, so a change of the 10 second window does not matter.
    assert 429 in [post(b"x"*40).status_code for _ in range(245)]
    assert ui.get("/integrations").status_code == 200
