from fastapi.testclient import TestClient
from server import app, device, launcher


def test_launcher(tmp_path, monkeypatch):
    monkeypatch.setenv("RH_DB", str(tmp_path / "hub.db"))
    monkeypatch.setenv("RH_KEY", "a" * 32)
    monkeypatch.setattr(app, "count", 0)
    ui = TestClient(app.app, headers={"X-RetroHub-Key": "a" * 32})
    assert TestClient(app.app).get("/menu").status_code == 403
    response = ui.get("/menu")
    assert launcher.SCRIPT_HASH in response.headers["content-security-policy"]
    assert "connect-src" not in response.headers["content-security-policy"]
    assert "script-src" not in ui.get("/integrations").headers["content-security-policy"]
    assert 'href="/menu"' in ui.get("/integrations").text
    dev = dict(verified=False)
    assert device.operate({}, dev, "menu", None).startswith("E")
    dev["verified"] = True
    assert device.operate({}, dev, "menu", None) == "MENU 012345678"

    def send(**fields):
        form = dict(app=list("701234568"), visible=list("017"), csrf=launcher.TOKEN, save="yes")
        return ui.post("/menu", data={**form, **fields})

    assert send(csrf="wrong").status_code == 403
    assert send(app=list("701234558")).status_code == 400
    assert send(visible=["9"]).status_code == 400
    assert "mindestens" in send(visible=[]).text
    assert launcher.settings() == (launcher.DEFAULT, launcher.DEFAULT)
    assert "Gespeichert" in send().text
    assert launcher.settings() == ("701234568", "701")
    assert device.operate({}, dev, "menu", None) == "MENU 701"
    assert "Noch nicht gespeichert" in send(move="down7").text
    assert "Noch nicht gespeichert" in send(reset="yes").text
    assert launcher.settings()[1] == "701"
    assert send(visible=["8"]).status_code == 200
    assert launcher.settings()[1] == "8"
