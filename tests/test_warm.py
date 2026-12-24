from server import device as d
from tests.test_device import setup, Demo


def test_previews(monkeypatch):
    s=setup()
    dev=s["device"]
    dev.update(verified=True, remembered=True, mode="S", refs={"current":"row"})
    calls=[]

    class Reads(Demo):
        def sources(self,kind):
            calls.append(kind)
            return super().sources(kind)

        def month(self,sources,first,stop):
            return [[] for _ in range((stop-first).days)]

    monkeypatch.setattr(d,"api_for",lambda *_:Reads())
    def call(cmd):
        return d.operate(s,dev,cmd,None)
    assert call("warm")=="OK"
    assert call("warm")=="OK"
    for job in dev["previews"].values():
        job[2].result(timeout=3)
    assert dev["refs"]=={"current":"row"}
    assert call("quick month 0").startswith("M")
    assert call("quick open tasks").startswith("S")
    assert sorted(calls)==["Kalender","Tasks"]
    call("warm")
    s["links"]["calendar"]["active"]=False
    assert call("quick month 0").startswith("E")
    dev["previews"]["tasks"][2].result(timeout=3)
    assert call("open tasks").startswith("S")
    assert calls.count("Tasks")==3
    assert "tasks" not in dev["previews"]


def test_expired_preview(monkeypatch):
    s=setup()
    dev=s["device"]
    dev.update(verified=True, remembered=True)
    s["links"]["calendar"]["active"]=False
    calls=[]
    def api(*args):
        calls.append(True)
        return Demo()
    monkeypatch.setattr(d,"api_for",api)
    d.operate(s,dev,"warm",None)
    assert set(dev["previews"])=={"tasks"}
    stamp,uid,future=dev["previews"]["tasks"]
    future.result(timeout=3)
    dev["previews"]["tasks"]=(stamp-100,uid,future)
    assert d.operate(s,dev,"quick open tasks",None).startswith("S")
    assert len(calls)==2
