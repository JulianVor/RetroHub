import re

import pytest
from fastapi.testclient import TestClient

from server import app as s, connections as c, transit as t, weather as w

HEAD = {"x-retrohub-key": "a"*32}


@pytest.fixture
def ui(tmp_path, monkeypatch):
    monkeypatch.setenv("RH_DB", str(tmp_path/"t.db"))
    monkeypatch.setenv("RH_KEY", "a"*32)
    monkeypatch.setattr(s, "count", -1000)
    monkeypatch.setattr(c, "_phone", None)
    monkeypatch.setattr(w, "retry", {})
    return TestClient(s.app, headers=HEAD)


def test_empty(ui):
    page = ui.get("/").text
    for text in ("Noch kein Ort gewählt", "Nicht gekoppelt", "0 Haltestellen", "0 von 4 aktiv", "Noch kein Test"):
        assert text in page


def test_filled_and_escaped(ui, monkeypatch):
    links = {k: dict(active=k != "tasks", uid=k, email="m@example.org") for k in ("calendar", "tasks", "photos")}
    monkeypatch.setattr(c, "grants", lambda *_: links)
    c.phone()["device"] = dict(verified=True, expires=float("inf"), allowed=dict(calendar="calendar"))
    t.stops([dict(id="1", name="Platz <1>", lines=[])])
    w.select("10115", 0)
    lines = b"W1 Berlin\n25.12.2026 14:15\n-2 \xc2\xb0C \xc2\xb7 Schnee\n9 km/h \xc2\xb7 0,1 mm\n"+b"Fr -4/-1\xc2\xb0 Schnee 60%\n"*5
    monkeypatch.setattr(w, "refresh", lambda rows, _: [(r, lines) for r in rows])
    page = ui.get("/").text
    for text in ("10115 Berlin", "-2 °C · Schnee", "-4 bis -1°", "noch nicht freigegeben: Fotos", "Platz &lt;1&gt;", "1 Haltestelle<", "2 von 4 aktiv"):
        assert text in page
    monkeypatch.setattr(w, "refresh", lambda rows, _: [(r, None) for r in rows])
    assert "gerade nicht erreichbar" in ui.get("/").text


def test_same_menu_everywhere(ui, monkeypatch):
    monkeypatch.setattr(c, "settings", lambda *_: None)
    for path in ("/", "/transit", "/maps", "/podcasts", "/chatgpt", "/integrations"):
        page = ui.get(path).text
        menu = re.search("<nav.*?</nav>", page)[0]
        assert re.findall('href="([^"]+)"', menu) == ["/", "/transit", "/maps", "/podcasts", "/chatgpt", "/integrations"]
        assert re.search('href="([^"]+)" aria-current', menu)[1] == path and "<script" not in page
        assert TestClient(s.app).get(path).status_code == 403
