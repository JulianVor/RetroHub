import time
import pytest
from server import connections as c, device as d, remember
from tests.test_device import setup
from cryptography.hazmat.primitives.ciphers.aead import AESGCMSIV


def test_grant_after_pairing(tmp_path, monkeypatch):
    pytest.importorskip("win32crypt")
    monkeypatch.setattr(remember,"FILE",tmp_path/"device.dpapi")
    from tests.test_device import Demo
    monkeypatch.setattr(d,"api_for",lambda *_:Demo())
    s=dict(local=True,owner="browser",csrf="test")
    d.change(s,"pair",{})
    dev=s["device"]
    proof=d.operate(s,dev,"pair",None).split("\t")[1]
    d.change(s,"verify",dict(proof=proof,remember="yes"))
    assert "verbinden" in d.operate(s,dev,"calendar",None)
    s["links"]={k:dict(active=True,email="demo@example.org",uid=k) for k in ("calendar","tasks")}
    assert "Kalender für W995 freigeben" in d.panel(s)
    assert "freigeben" in d.operate(s,dev,"calendar",None)
    fields=dict(target="calendar",uid="calendar",device_id=dev["grant_id"])
    for bad in (dict(uid="old"),dict(device_id="old"),dict(target="tasks")):
        d.change(s,"grant",dict(fields,**bad))
        assert not dev["allowed"]
    d.change(s,"grant",fields)
    assert d.operate(s,dev,"tasks",None).startswith("E")
    d.change(s,"grant",dict(fields,target="tasks",uid="tasks"))
    sessions={}
    remember.restore(sessions)
    restored=sessions["browser"]
    assert restored["device"]["key"]==dev["key"]
    for service in ("calendar","tasks"):
        assert d.operate(restored,restored["device"],service,None).startswith("S")


def test_remember(tmp_path, monkeypatch):
    pytest.importorskip("win32crypt")
    path=tmp_path/"device.dpapi"
    monkeypatch.setattr(remember,"FILE",path)
    monkeypatch.setattr(c,"settings",lambda *_:None)
    monkeypatch.setattr(c,"sessions",{})
    s=setup()
    s.update(owner="browser")
    s["device"]["proof"]="123456"
    s["links"]["calendar"]["refresh"]="secret-refresh"
    d.change(s,"verify",dict(proof="123456",remember="yes"))
    assert b"secret-refresh" not in path.read_bytes()
    remember.restore(c.sessions)
    dev=c.sessions["browser"]["device"]
    assert d.active(c.sessions["browser"]) and dev["expires"]>time.monotonic()+3600
    cipher=AESGCMSIV(dev["key"])
    nonce=b"RHQ1"+(1).to_bytes(8,"big")
    packet=nonce+cipher.encrypt(nonce,b"status",d.AAD)
    answer=d.receive(packet)
    assert cipher.decrypt(answer[:12],answer[12:],d.AAD)==b"REMEMBER"
    c.sessions.clear()
    remember.restore(c.sessions)
    assert d.receive(packet) is None
    d.change(c.sessions["browser"],"revoke",{})
    assert not path.exists()
    assert not d.active(c.sessions["browser"])
