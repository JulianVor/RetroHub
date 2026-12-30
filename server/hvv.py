"""Hamburg departures from the official hvv interface (Geofox GTI, API version 63).

Results use the same shape as Transitous stop times, so transit.py treats both alike.
"""
import base64
import hashlib
import hmac
import json
import os
from datetime import datetime, timedelta, timezone
from urllib.error import HTTPError
from urllib.request import Request, build_opener

from planner.google import BERLIN
from .weather import NoRedirect

API = "https://gti.geofox.de/gti/public/"
PREFIX = "hvv:"
SERVICES = ["BUS", "UBAHN", "SBAHN", "AKN", "FAEHRE"]
LABELS = {"bus": "Bus", "u": "U-Bahn", "s": "S-Bahn", "a": "AKN", "f": "Fähre"}


class Denied(ValueError):
    pass


def account():
    user = os.getenv("RH_HVV_USER", "").strip()
    password = os.getenv("RH_HVV_PASSWORD", "")
    return (user, password) if user and password and user.isascii() and user.isprintable() else None


def call(method, **payload):
    if not account():
        raise Denied("RH_HVV_USER")
    user, password = account()
    # The signature covers exactly the bytes that are sent.
    body = json.dumps(dict(version=63, language="de", **payload), ensure_ascii=False).encode()
    signature = base64.b64encode(hmac.new(password.encode(), body, hashlib.sha1).digest()).decode()
    request = Request(API+method, data=body, headers={
        "Content-Type": "application/json;charset=UTF-8", "Accept": "application/json", "User-Agent": "RetroHub",
        "geofox-auth-type": "HmacSHA1", "geofox-auth-user": user, "geofox-auth-signature": signature})
    try:
        with build_opener(NoRedirect).open(request, timeout=8) as r:
            raw = r.read(4_000_001)
    except HTTPError as e:
        if e.code in (401, 403):
            raise Denied(str(e.code)) from None
        raise
    if len(raw) > 4_000_000:
        raise ValueError("size")
    data = json.loads(raw)
    if data.get("returnCode") != "OK":
        raise ValueError(str(data.get("returnCode"))[:40])
    return data


def lookup(limit=8, options=None, **name):
    data = call("checkName", theName=dict(type="STATION", **name), maxList=limit, allowTypeSwitch=False, **(options or {}))
    return [x for x in data.get("results", []) if x.get("type") == "STATION" and x.get("id") and x.get("name")]


def place(x):
    return dict(id=PREFIX+x["id"], name=x.get("combinedName") or x["name"], area=x.get("city") or "",
                modes=", ".join(LABELS[s] for s in LABELS if s in x.get("serviceTypes", [])),
                station={k: x[k] for k in ("id", "name", "city", "combinedName", "type") if x.get(k)})


def around(lat, lon, metres):
    """Stops as (lat, lon, stop)."""
    found = lookup(50, dict(maxDistance=metres, coordinateType="EPSG_4326"), coordinate=dict(x=lon, y=lat))
    return [(x["coordinate"]["y"], x["coordinate"]["x"], place(x)) for x in found if x.get("coordinate")]


def spot(station):
    found = lookup(1, dict(coordinateType="EPSG_4326"), **{k: v for k, v in station.items() if k != "type"})
    return found[0]["coordinate"]["y"], found[0]["coordinate"]["x"]


def search(text):
    found = lookup(name=text)
    city, _, rest = text.partition(" ")
    if not found and rest:
        found = lookup(name=rest, city=city.rstrip(","))
    return [place(x) for x in found[:8]]


def addresses(text):
    data = call("checkName", theName=dict(type="ADDRESS", name=text), maxList=8, allowTypeSwitch=False, coordinateType="EPSG_4326")
    return [dict(name=x.get("combinedName") or x["name"], lat=x["coordinate"]["y"], lon=x["coordinate"]["x"],
                 hvv={k: x[k] for k in ("id", "name", "city", "combinedName", "type", "coordinate") if x.get(k)})
            for x in data.get("results", []) if x.get("type") == "ADDRESS" and x.get("name") and x.get("coordinate")]


def mode(line):
    kind = line.get("type", {}).get("simpleType")
    if kind == "TRAIN":
        return "SUBWAY" if line["name"].startswith("U") else "SUBURBAN"
    return {"BUS": "BUS", "SHIP": "FERRY"}.get(kind)


def departures(station, start, minutes, limit):
    start = start.astimezone(BERLIN).replace(second=0, microsecond=0)
    data = call("departureList", station=station, maxList=limit, maxTimeOffset=minutes, useRealtime=True,
                time=dict(date=f"{start:%d.%m.%Y}", time=f"{start:%H:%M}"), serviceTypes=SERVICES)
    found = []
    for x in data.get("departures", []):
        line = x["line"]
        way = next((v for v in (x.get("directionId"), line.get("directionId"), x.get("direction")) if v is not None), "")
        if mode(line) is None or "timeOffset" not in x:
            continue
        # Offsets are real minutes, so add them in UTC. Delay is in seconds.
        plan = start.astimezone(timezone.utc)+timedelta(minutes=x["timeOffset"])
        found.append(dict(agencyName="hvv", routeShortName=line["name"], directionId=way, mode=mode(line),
                          course=dict(lineKey=line.get("id"), serviceId=x.get("serviceId")), headsign=line.get("direction"), realTime=x.get("delay") is not None, cancelled=x.get("cancelled", False),
                          place=dict(departure=(plan+timedelta(seconds=x.get("delay") or 0)).isoformat(),
                                     scheduledDeparture=plan.isoformat())))
    return found


def following(station, trip):
    """Name of the stop after this one and of the first larger one on the way. Empty if there is none.

    The course tells no traffic volume, but which services call. More kinds of trains than here make a stop larger.
    """
    if not trip["course"]["lineKey"] or trip["course"]["serviceId"] is None:
        return "", ""
    when = datetime.fromisoformat(trip["place"]["scheduledDeparture"]).astimezone(BERLIN)
    data = call("departureCourse", station=station, time=f"{when:%Y-%m-%dT%H:%M:%S}.000{when:%z}", segments="AFTER", **trip["course"])
    parts = data.get("courseElements") or []
    at = next((i for i, p in enumerate(parts) if p.get("fromStation", {}).get("id") == station["id"]), 0)
    ahead = [p.get("toStation", {}) for p in parts[at:]]
    here = trains(parts[at].get("fromStation", {})) if parts else 0
    hub = next((s for s in ahead if trains(s) > here and s.get("id") != station["id"]), {})
    return tuple(s.get("combinedName") or s.get("name") or "" for s in (ahead[0] if ahead else {}, hub))


def trains(stop):
    return len({"u", "s", "a", "r"} & {str(s).lower() for s in stop.get("serviceTypes") or []})


def moment(stop, key):
    """Real time and delay in minutes, None without real-time data."""
    when = datetime.strptime(stop[key+"Time"]["date"]+" "+stop[key+"Time"]["time"], "%d.%m.%Y %H:%M").replace(tzinfo=BERLIN)
    late = stop.get(key+"Delay")
    return when.astimezone(timezone.utc)+timedelta(seconds=late or 0), None if late is None else round(late/60)


def route(station, home):
    """Connections as lists of legs, see home.transitous."""
    now = datetime.now(BERLIN)
    goal = home.get("hvv") or dict(type="COORDINATE", name="Ziel", coordinate=dict(x=home["lon"], y=home["lat"], type="EPSG_4326"))
    data = call("getRoute", start=station, dest=goal, time=dict(date=f"{now:%d.%m.%Y}", time=f"{now:%H:%M}"), timeIsDeparture=True,
                schedulesAfter=5, realtime="REALTIME", coordinateType="EPSG_4326")
    trips = []
    for schedule in data.get("realtimeSchedules") or data.get("schedules") or []:
        legs = []
        for x in schedule.get("scheduleElements", []):
            here, there, line = x["from"], x["to"], x["line"]
            (start, late), (end, _) = moment(here, "dep"), moment(there, "arr")
            leg = dict(start=start, end=end, **{k: s.get("combinedName") or s.get("name") or "" for k, s in (("here", here), ("to", there))})
            kind = line["type"]["simpleType"]
            if kind not in ("FOOTPATH", "CHANGE", "CHANGE_SAME_PLATFORM"):
                leg.update(line=line["name"], head=line.get("direction") or leg["to"], track=here.get("realtimePlatform") or here.get("platform"),
                           late=late, off=any(s.get("cancelled") for s in (x, here, there)), look=dict(agencyName="hvv", place={}))
            legs.append(leg)
        trips.append(legs)
    walk = data.get("individualTrack") or {}
    if walk.get("type") == "FOOTPATH" and 0 < walk.get("time", 0) <= 30:
        start = datetime.now(timezone.utc)
        trips.append([dict(start=start, end=start+timedelta(minutes=walk["time"]), here="", to="")])
    return trips


def upcoming(station):
    now = datetime.now(timezone.utc)
    found = departures(station, now, 120, 500)
    # Quiet stops and nights: look for the next day's first departures too.
    return found if len(found) >= 40 else departures(station, now, 1440, 60)


def samples(times):
    """One request each: now, two daytime samples and the night bus hour."""
    return [(datetime.now(timezone.utc), 120)]+[(t, 90) for t in times]+[(times[0]-timedelta(hours=5, minutes=30), 90)]
