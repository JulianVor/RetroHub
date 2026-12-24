import time

from cryptography.hazmat.primitives.ciphers.aead import AESGCMSIV
from fastapi.testclient import TestClient
from planner.google import Source, Entry
from server import connections as c, device as d
from lan_test import create


class Demo:
    def __init__(self):
        self.writes=[]

    def sources(self,kind):
        return [Source(kind,"a","A"),Source(kind,"b","B")]

    def load(self,src):
        if src.kind=="Kalender":
            return [Entry("Termin","Heute")]
        return [Entry("Brötchen","Heute",str(i),"etag") for i in range(8)]

    def complete(self,source,item):
        self.writes.append((source.id,item.task_id))


def setup():
    s=dict(local=True,until=time.monotonic()+1800,links={
        "tasks":dict(active=True,uid="t"),"calendar":dict(active=True,uid="c")})
    d.change(s,"pair",{})
    return s


def test_private_sync(monkeypatch):
    s=setup()
    demo=Demo()
    monkeypatch.setattr(c,"sessions",{"a":s})
    monkeypatch.setattr(d,"api_for",lambda *_:demo)
    monkeypatch.setattr(c,"settings",lambda *_:None)
    cipher=AESGCMSIV(s["device"]["key"])
    app=create("192.168.1.23")
    client=TestClient(app,client=("192.168.1.23",80))
    counter=0

    def post(data):
        return client.post("/v1/sync",content=data,headers={"content-type":"application/octet-stream"})

    def call(command):
        nonlocal counter
        counter+=1
        nonce=b"RHQ1"+counter.to_bytes(8,"big")
        packet=nonce+cipher.encrypt(nonce,command.encode(),d.AAD)
        assert post(packet[:-1]+bytes([packet[-1]^1])).status_code==403
        result=post(packet)
        assert result.status_code==200
        assert post(packet).status_code==403
        assert b"Br\xc3\xb6tchen" not in result.content
        assert result.content[:12]==b"RHA1"+nonce[4:]
        return cipher.decrypt(result.content[:12],result.content[12:],d.AAD).decode()

    assert call("tasks").startswith("E")
    proof=call("pair").split("\t")[1]
    d.change(s,"verify",{"proof":proof})
    groups=call("tasks")
    entries=call("list "+groups.splitlines()[2].split("\t")[0])
    assert len(entries.splitlines())==7
    more=call("page 1")
    ref=more.splitlines()[1].split("\t")[0]
    assert call("done "+ref)=="OK"
    assert call("done "+ref).startswith("E")
    assert demo.writes==[("b","6")]
    assert call("close")=="OK"
    assert "device" not in s


def test_agenda(monkeypatch):
    class AgendaDemo(Demo):
        def sources(self,kind):
            return [Source(kind,"a","A",kind=="Kalender"),Source(kind,"b","B")]

        def load(self,src):
            if src.kind=="Kalender":
                return [Entry("Termin","Heute")]
            return [Entry("Aufgabe "+str(i),"Ohne Datum",str(i),"etag") for i in range(32)]

    s=setup()
    dev=s["device"]
    dev["verified"]=True
    demo=AgendaDemo()
    monkeypatch.setattr(d,"api_for",lambda *_:demo)
    def call(command):
        return d.operate(s,dev,command,None)
    assert call("open calendar").startswith("C\t0\t1\tA")
    assert call("sources").startswith("S")
    lists=call("open tasks")
    first=call("list "+lists.splitlines()[2].split("\t")[0])
    assert len(first.splitlines())==25 and "Ohne Datum" not in first
    second=call("window 21")
    ref=second.splitlines()[4].split("\t")[0]
    updated=call("done "+ref)
    assert updated.startswith("T\t21\t31\tB") and "Aufgabe 24" not in updated
    assert demo.writes==[("b","24")]
    assert call("open tasks").startswith("T\t0\t32\tB")


def test_pair_limits():
    s=setup()
    s["device"]["proof"]="123456"
    for _ in range(3):
        d.change(s,"verify",{"proof":"000000"})
    assert not d.active(s)
    s=setup()
    s["device"]["expires"]=time.monotonic()-1
    assert not d.active(s)


def test_device_panel(monkeypatch):
    from local_weather import desktop
    monkeypatch.setenv("RH_KEY","a"*32)
    monkeypatch.setattr(c,"sessions",{})
    monkeypatch.setattr(c,"settings",lambda *_:None)
    client=TestClient(desktop,base_url=c.LOCAL)
    client.get("/integrations")
    s=next(iter(c.sessions.values()))
    data=dict(csrf=s["csrf"],service="device",action="pair")
    assert "40 Ziffern" in client.post("/integrations",data=data).text
    s["device"]["proof"]="123456"
    data.update(action="verify",proof="123456")
    assert "Verbunden" in client.post("/integrations",data=data).text
    data.update(action="revoke")
    client.post("/integrations",data=data)
    assert not d.active(s)
