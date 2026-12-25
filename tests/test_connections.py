import json
import re
from urllib.parse import parse_qs, urlsplit

import pytest
from cryptography.fernet import Fernet
from fastapi.testclient import TestClient

from local_weather import desktop
from lan_test import create
from server import connections as c, app as s
from planner.google import Source, Entry


@pytest.fixture
def ui(monkeypatch, tmp_path):
    monkeypatch.setenv("RH_KEY", "a"*32)
    monkeypatch.setenv("RH_DB",str(tmp_path/"test.sqlite"))
    monkeypatch.setattr(c.Path,"home",lambda:tmp_path)
    monkeypatch.setattr(c,"sessions",{})
    monkeypatch.setattr(s,"count",0)
    folder=tmp_path/".retrohub"
    folder.mkdir()
    (folder/"google.json").write_text(json.dumps({"web":{
        "client_id":"test","client_secret":"example-only","redirect_uris":[c.LOCAL+c.CALLBACK]}}))
    return TestClient(desktop, base_url=c.LOCAL)


def send(ui, action, value="", service="tasks", **kwargs):
    csrf=re.search('name="csrf" value="([^"]+)"',ui.get("/integrations").text)[1]
    return ui.post("/integrations",data=dict(csrf=csrf,service=service,action=action,value=value),**kwargs)


def start(ui, service="tasks"):
    r=send(ui,"connect",service=service,follow_redirects=False)
    assert r.status_code==303
    url=urlsplit(r.headers["location"])
    assert url.hostname=="accounts.google.com"
    params=parse_qs(url.query)
    assert params["redirect_uri"]==[c.LOCAL+c.CALLBACK]
    assert params["code_challenge_method"]==["S256"]
    assert params["include_granted_scopes"]==["false"]
    assert ("calendar.events.readonly" in params["scope"][0])==(service=="calendar")
    assert ("/auth/tasks" in params["scope"][0])==(service=="tasks")
    return params["state"][0]


def test_denial_and_boundaries(ui):
    assert TestClient(s.app).get("/integrations").status_code==403
    assert TestClient(create("192.168.1.23")).get("/integrations").status_code==404
    assert ui.post("/integrations",data={"action":"connect"}).status_code==403
    state=start(ui,"calendar")
    other=TestClient(desktop,base_url=c.LOCAL)
    assert other.get(c.CALLBACK,params=dict(state=state,code="fake")).status_code==403
    assert "abgebrochen" in ui.get(c.CALLBACK,params=dict(state=state,error="access_denied")).text
    assert ui.get(c.CALLBACK,params=dict(state=state,code="fake")).status_code==403
    start(ui)
    assert ui.get(c.CALLBACK,params=dict(state="wrong",code="fake")).status_code==403


def test_lifecycle(ui,monkeypatch):
    completed=[]
    class MockPlanner:
        def __init__(self,session):
            pass

        def sources(self,kind):
            assert kind=="Tasks"
            return [Source(kind,"b","Liste <B>")]

        def load(self,source):
            return [Entry("Brot","Heute","abc","etag")]

        def complete(self,source,item):
            completed.append((source.id,item.task_id))

    monkeypatch.setattr(c,"Planner",MockPlanner)
    monkeypatch.setattr(c,"exchange",lambda *a:dict(uid="abc",refresh="dummy-token",active=True,
                                                   email="sample@example.org",linked="01.01.2026"))
    r=ui.get(c.CALLBACK,params=dict(state=start(ui),code="fake"))
    assert "sample@example.org" in r.text and "dummy-token" not in r.text
    assert "sample@example.org" not in TestClient(desktop,base_url=c.LOCAL).get("/integrations").text
    assert "Pausiert" in send(ui,"toggle","abc").text
    assert send(ui,"open","abc").status_code==403
    send(ui,"toggle","abc")
    r=send(ui,"open","abc")
    assert "Liste &lt;B&gt;" in r.text
    def ref(r,action):
        return re.search('name="value" value="([^"]+)"><button class="[^"]*" name="action" value="'+action+'"',r.text)[1]
    r=send(ui,"load",ref(r,"load"))
    task=ref(r,"confirm")
    r=send(ui,"confirm",task)
    assert "wirklich" in r.text and not completed
    send(ui,"complete",task)
    send(ui,"complete",task)
    assert completed==[("b","abc")]
    assert "Verbindung löschen" in send(ui,"unlink","abc").text
    assert "sample@example.org" not in send(ui,"remove","abc").text


def test_encrypted_persistence(ui,monkeypatch,tmp_path):
    key=Fernet.generate_key()
    monkeypatch.setattr(c,"cipher",lambda:Fernet(key))
    doc={"tasks":{"refresh":"example-credential"}}
    c.grants(dict(local=False),doc)
    assert b"example-credential" not in (tmp_path/"test.sqlite").read_bytes()
    assert c.grants(dict(local=False))==doc
