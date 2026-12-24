from planner.google import Planner
from server import device
from tests.test_device import setup
from tests.test_planner import Fake


def test_month(monkeypatch):
    http=Fake({"items":[dict(id="a",summary="A",backgroundColor="#aabbcc",selected=True),
                        dict(id="b",summary="B",backgroundColor="#112233",selected=True),
                        dict(id="c",summary="C",selected=False)]},
              {"items":[dict(summary="Reise",start={"date":"2026-12-30"},end={"date":"2027-01-02"}),
                        dict(summary="Abgesagt",status="cancelled")]},
              {"items":[dict(summary="Nacht",start={"dateTime":"2026-12-30T22:00:00Z"},
                              end={"dateTime":"2026-12-30T23:00:00Z"})]})
    monkeypatch.setattr(device,"api_for",lambda *_:Planner(http))
    s=setup()
    dev=s["device"]
    dev["verified"]=True
    result=device.operate(s,dev,"month 202612",None)
    lines=result.splitlines()
    assert lines[0].startswith("M\t202612\t1\t") and len(lines)==32
    assert lines[30].startswith("2\taabbcc,112233") and "23:00 Nacht" in lines[30]
    assert lines[31].startswith("1\taabbcc") and "Nacht" not in lines[31]
    assert http.calls[-1][2]["params"]["timeMax"]=="2027-01-01T00:00:00+01:00"
    day=device.operate(s,dev,"day 30",None)
    assert day.startswith("D\t0\t2\t30.12.") and "Reise" in day and "Nacht" in day and "112233" in day
    assert device.operate(s,dev,"day 31",None).startswith("D\t0\t1")
    assert len(http.calls)==3
