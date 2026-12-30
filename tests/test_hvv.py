"""Responses follow the public GTI manual 63.4. No account or network needed."""
import base64
import hashlib
import hmac
import io
import json
import re
from datetime import datetime, timedelta, timezone
from urllib.error import HTTPError

import pytest

from server import device as d, hvv, transit as t
from tests.test_transit import act, token, ui  # noqa: F401

STATION = dict(name="Pferdeweg (Nord)", city="Hamburg", combinedName="Pferdeweg (Nord)", id="Master:1", type="STATION",
               serviceTypes=["bus"])


def bus(line, way, to, offset, **more):
    return dict(line=dict(name=line, direction=to, type=dict(simpleType="BUS"), id=f"HHA-B:{line}_HHA-B"),
                directionId=way, timeOffset=offset, serviceId=way, **more)


@pytest.fixture
def geofox(ui, monkeypatch):  # noqa: F811
    monkeypatch.setenv("RH_HVV_USER", "demo")
    monkeypatch.setenv("RH_HVV_PASSWORD", "geheim-ü")
    calls = []
    state = dict(code="OK", http=None)

    class Opener:
        def open(self, request, timeout):
            if state["http"]:
                raise HTTPError(request.full_url, state["http"], "", {}, None)
            h = {k.lower(): v for k, v in request.header_items()}
            assert h["geofox-auth-user"] == "demo"
            assert h["geofox-auth-signature"] == base64.b64encode(
                hmac.new("geheim-ü".encode(), request.data, hashlib.sha1).digest()).decode()
            body = json.loads(request.data)
            calls.append((request.full_url.rsplit("/", 1)[1], body))
            if calls[-1][0] == "checkName":
                assert body["theName"]["type"] == "STATION"
                hit = body["theName"]["name"].startswith("Pferdeweg")
                reply = dict(results=[STATION, dict(STATION, type="ADDRESS", id="x")] if hit else [])
            elif calls[-1][0] == "departureCourse":
                here, after = dict(STATION), dict(id="Master:2", name="Mariahilf", combinedName="Krankenhaus Mariahilf")
                if body["lineKey"] == "HHA-B:141_HHA-B" and body["serviceId"] == 6:
                    after = dict(id="Master:3", name="Berkefeldweg")
                reply = dict(courseElements=[dict(fromStation=dict(id="Master:0"), toStation=here), dict(fromStation=here, toStation=after)])
            else:
                assert body["station"] == {k: v for k, v in STATION.items() if k != "serviceTypes"}
                reply = dict(departures=[bus("141", 1, "Neugraben", 5, delay=120), bus("141", 6, "Meckelfeld", 9),
                    bus("146", 1, "AIRBUS", 7, delay=0, cancelled=True),
                    dict(line=dict(name="RE3", type=dict(simpleType="AIRPLANE")), timeOffset=1)])
            return io.BytesIO(json.dumps(dict(returnCode=state["code"], **reply)).encode())

    monkeypatch.setattr(hvv, "build_opener", lambda *_: Opener())
    return ui, calls, state


def test_select_and_board(geofox):
    ui, calls, state = geofox
    # The city in front of the name is retried as a separate field.
    r = act(ui, "search", q="Hamburg Pferdeweg")
    assert calls[1][1]["theName"] == dict(type="STATION", name="Pferdeweg", city="Hamburg")
    names = re.findall(r'<span>([^<]+)<small>([^<]+)', r.text)
    assert names == [("Pferdeweg (Nord)", "Hamburg · Bus · hvv"), ("Platz &lt;1&gt;", "Ort · Bus · Transitous")]
    r = act(ui, "pick", token=token(r), i="0")
    assert re.findall('class="badge h"[^>]*>([^<]+)</b><span>→ ([^<]+)', r.text) == [
        ("141", "Neugraben"), ("141", "Meckelfeld"), ("146", "AIRBUS")]
    r = act(ui, "save", token=token(r), line=["0", "2"])
    assert "www.hvv.de" in r.text.split("<footer>")[0]
    lines = t.board().split("\n")
    assert lines[1] == "H\tPferdeweg (Nord)\tok\thvv.de"
    rows = [x.split("\t") for x in lines[2:]]
    assert [(r[0], r[3], r[4]) for r in rows] == [("141", "L2", "Neugraben"), ("146", "X", "AIRBUS")]
    assert int(rows[0][2]) in (6, 7)
    assert t.board(True).split("\n")[2].endswith("\te2001a,ffffff,h")
    # Still editable, with the stored station.
    assert act(ui, "edit", stop="hvv:Master:1").text.count(" checked>") == 2
    t.cache.clear()
    assert t.board().split("\n")[1].endswith("ok\thvv.de")
    state["code"] = "ERROR_TEXT"
    t.cache.clear()
    assert t.board().split("\n")[1:] == ["H\tPferdeweg (Nord)\terror\thvv.de"]


def test_failures(geofox, monkeypatch):
    ui, _, state = geofox
    state["code"] = "ERROR_CN_TOO_MANY"
    r = act(ui, "search", q="Pferdeweg")
    assert "Transitous" in r.text and "Platz" in r.text
    state["http"] = 401
    assert "abgelehnt" in act(ui, "search", q="Pferdeweg").text
    state.update(code="OK", http=None)
    monkeypatch.setenv("RH_CONTACT", "")
    r = act(ui, "search", q="Pferdeweg")
    assert "Pferdeweg (Nord)" in r.text and "Platz" not in r.text
    monkeypatch.setenv("RH_HVV_PASSWORD", "")
    assert not hvv.account()
    assert "RH_CONTACT" in ui.get("/transit").text


def test_offsets_are_real_minutes(geofox):
    # 01:30 before the spring change: 120 minutes later is 04:30 local time.
    start = datetime(2027, 3, 28, 0, 30, tzinfo=timezone.utc)
    station = {k: v for k, v in STATION.items() if k != "serviceTypes"}
    found = hvv.departures(station, start, 200, 10)
    assert geofox[1][-1][1]["time"] == dict(date="28.03.2027", time="01:30")
    assert datetime.fromisoformat(found[0]["place"]["scheduledDeparture"]) == start+timedelta(minutes=5)
    assert datetime.fromisoformat(found[0]["place"]["departure"]) == start+timedelta(minutes=7)


def test_directions_from_the_course(geofox, monkeypatch):
    ui, calls, state = geofox
    monkeypatch.setattr(t, "nexts", {})
    station = {k: v for k, v in STATION.items() if k != "serviceTypes"}
    dev = dict(verified=True, near=[dict(id="hvv:Master:1", name="Pferdeweg (Nord)", station=station)])
    menu = d.operate({}, dev, "dest near 0", None).splitlines()
    assert menu[1:] == ["über Krankenhaus Mariahilf\t141, 146", "Meckelfeld\t141"]
    asked = [body for name, body in calls if name == "departureCourse"]
    assert len(asked) == 3 and all(b["segments"] == "AFTER" and b["station"] == station for b in asked)
    assert all(re.fullmatch(r"\d{4}-\d\d-\d\dT\d\d:\d\d:00\.000\+0[12]00", b["time"]) for b in asked)
    d.operate({}, dev, "dest near 0", None)
    assert sum(name == "departureCourse" for name, _ in calls) == 3
    # Without courses every destination is still there.
    t.nexts.clear()
    state["code"] = "ERROR_ROUTE"
    assert d.operate({}, dev, "dest near 0", None).splitlines()[1:] == ["AIRBUS\t146", "Meckelfeld\t141", "Neugraben\t141"]


def test_larger_stops_on_the_course(monkeypatch):
    stops = [dict(id=f"Master:{i}", name=f"H{i}", serviceTypes=kinds) for i, kinds in enumerate((["bus"], ["bus"], ["bus", "s"], ["bus", "u", "s"], []))]
    monkeypatch.setattr(hvv, "call", lambda method, **q: dict(courseElements=[dict(fromStation=a, toStation=b) for a, b in zip(stops, stops[1:])]))
    trip = dict(course=dict(lineKey="x", serviceId=1), place=dict(scheduledDeparture="2027-01-04T08:00:00+00:00"))
    assert hvv.following(stops[0], trip) == ("H1", "H2")
    assert hvv.following(stops[2], trip) == ("H3", "H3")
    assert hvv.following(stops[3], trip) == ("H4", "")
    monkeypatch.setattr(hvv, "call", lambda method, **q: {})
    assert hvv.following(stops[0], trip) == ("", "")
