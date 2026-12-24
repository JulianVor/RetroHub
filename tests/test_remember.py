import time
import pytest
from server import connections as c, device as d, remember
from tests.test_device import setup
from cryptography.hazmat.primitives.ciphers.aead import AESGCMSIV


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
