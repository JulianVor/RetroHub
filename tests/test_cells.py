import io
from urllib.error import HTTPError
from urllib.parse import parse_qs, urlsplit

import pytest

from server import cells as c, device as d, transit as t
from tests.test_nearby import LAT, LON, near, ui  # noqa: F401


@pytest.fixture
def net(monkeypatch):
    monkeypatch.delenv("RH_OPENCELLID_KEY", raising=False)
    c.known.clear()
    calls, answers = [], {}

    def fetch(url, body=None):
        radio = body["cellTowers"][0]["radioType"] if body else "open"
        calls.append((radio, url, body))
        answer = answers.get(radio)
        if isinstance(answer, Exception):
            raise answer
        return answer
    monkeypatch.setattr(c, "fetch", fetch)
    return calls, answers, lambda command: d.operate({}, dict(verified=True), command, None)


def test_beacon(net):
    calls, answers, send = net
    answers["gsm"] = dict(location=dict(lat=LAT, lng=LON), accuracy=870.4)
    assert send("cell 262 01 1A2B 3f4c") == "C\t5345877\t995655\t870"
    radio, url, body = next(x for x in calls if x[0] == "gsm")
    # Never the position of the server, and nothing but the cell.
    assert url == c.BEACON and body == dict(considerIp=False, fallbacks=dict(ipf=False, lacf=False), cellTowers=[dict(
        radioType="gsm", mobileCountryCode=262, mobileNetworkCode=1, locationAreaCode=0x1a2b, cellId=0x3f4c)])
    count = len(calls)
    assert send("cell 262 01 1A2B 3f4c").startswith("C\t") and len(calls) == count
    # Decimal area, and a long UMTS number.
    calls.clear()
    send("cell 262 1 41234 12345")
    assert calls[0][2]["cellTowers"][0]["locationAreaCode"] == 41234 and calls[0][2]["cellTowers"][0]["cellId"] == 12345
    calls.clear()
    send("cell 262 1 1a2b 1f3f4c")
    assert [x[0] for x in calls] == ["wcdma"]


def test_unknown_and_outage(net):
    calls, answers, send = net
    assert send("cell 262 1 10 20") == "E\tDiese Funkzelle ist nicht verzeichnet (262-1-16-32)."
    answers["gsm"] = dict(location=dict(lat=50, lng=8), accuracy=5000, fallback="ipf")
    assert "nicht verzeichnet" in send("cell 262 1 10 20")
    answers["gsm"] = OSError()
    assert "nicht erreichbar" in send("cell 262 1 10 20")
    # One service is enough.
    answers["wcdma"] = dict(location=dict(lat=50, lng=8))
    assert send("cell 262 1 10 20") == "C\t5000000\t800000\t2000"
    for bad in ("0 20", "ffff 20", "10 0", "10 ffffffff"):
        assert "keine gültige" in send("cell 262 1 "+bad)
    assert d.operate({}, dict(verified=False), "cell 262 1 10 20", None).startswith("E\tAm PC")


def test_opencellid(net, monkeypatch):
    calls, answers, send = net
    monkeypatch.setenv("RH_OPENCELLID_KEY", "k")
    answers["open"] = dict(error="Cell not found", code=1)
    assert "nicht verzeichnet" in send("cell 262 1 10 20")
    answers["open"] = dict(lat=LAT, lon=LON, range=1200)
    assert send("cell 262 1 10 20") == "C\t5345877\t995655\t1200"
    asked = parse_qs(urlsplit(next(x[1] for x in calls if x[0] == "open")).query)
    assert asked == dict(key=["k"], mcc=["262"], mnc=["1"], lac=["16"], cellid=["32"], format=["json"])
    answers["open"] = dict(error="Daily limit exceeded", code=7)
    assert "nicht erreichbar" in send("cell 262 1 10 21")


def test_missing_is_no_outage(monkeypatch):
    class Opener:
        code = 404

        def open(self, request, timeout):
            assert request.get_header("User-agent") == "RetroHub"
            raise HTTPError(request.full_url, self.code, "", {}, io.BytesIO())
    monkeypatch.setattr(c, "build_opener", lambda *_: Opener())
    assert c.fetch(c.BEACON, {}) is None
    Opener.code = 429
    with pytest.raises(HTTPError):
        c.fetch(c.BEACON, {})


def test_rough_position_widens(near, monkeypatch):  # noqa: F811
    page, _, send = near
    assert send("near 5345877 995655 400").split("\n") == [
        "N\t0\t3\tUmkreis 400 m (±400 m)", "0\tca. 100 m · Bus, S-Bahn\tWeg", "1\tca. 100 m · Bus\tPlatz A", "2\tca. 200 m · Bus\tWeit"]
    assert send("near 5345877 995655 9000").startswith(f"N\t0\t3\tUmkreis {t.RADIUS[1]} m (±9000 m)")
    monkeypatch.delenv("RH_OPENCELLID_KEY", raising=False)
    assert "beacondb.net" in page.get("/transit").text and "OpenCellID" not in page.get("/transit").text
    monkeypatch.setenv("RH_OPENCELLID_KEY", "k")
    assert "OpenCellID" in page.get("/transit").text
