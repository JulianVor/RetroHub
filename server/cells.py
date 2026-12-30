"""Turns the phone's current mobile network cell into a rough position.

beaconDB needs no key. OpenCellID is asked as well if RH_OPENCELLID_KEY is set.
Only the cell itself is sent. Nothing is written to disk.
"""
import json
import math
import os
from concurrent.futures import ThreadPoolExecutor
from urllib.parse import urlencode
from urllib.request import Request, build_opener

from .weather import NoRedirect

BEACON = "https://api.beacondb.net/v1/geolocate"
OPEN = "https://opencellid.org/cell/get?"
AGENT = "RetroHub"
pool = ThreadPoolExecutor(4)
known = {}


def key():
    return os.getenv("RH_OPENCELLID_KEY", "").strip()


def fetch(url, body=None):
    """JSON answer. None if the service does not know the cell."""
    data = None if body is None else json.dumps(body).encode()
    request = Request(url, data=data, headers={"User-Agent": AGENT, "Content-Type": "application/json", "Accept": "application/json"})
    try:
        with build_opener(NoRedirect).open(request, timeout=6) as r:
            return json.loads(r.read(100_000))
    except OSError as error:
        if getattr(error, "code", 0) == 404:
            return None
        raise


def place(lat, lon, metres):
    lat, lon, metres = float(lat), float(lon), float(metres or 0)
    if not all(map(math.isfinite, (lat, lon, metres))) or abs(lat) > 85 or abs(lon) > 180 or (lat, lon) == (0, 0):
        return None
    # Without a stated range assume a usual one instead of an exact position.
    return lat, lon, round(min(max(metres, 100), 50_000)) if metres > 0 else 2000


def beacon(radio, mcc, mnc, lac, cid):
    # Without these two switches the answer could be the position of the server or of a whole region.
    found = fetch(BEACON, dict(considerIp=False, fallbacks=dict(ipf=False, lacf=False), cellTowers=[dict(
        radioType=radio, mobileCountryCode=mcc, mobileNetworkCode=mnc, locationAreaCode=lac, cellId=cid)]))
    if not found or found.get("fallback") or "location" not in found:
        return None
    return place(found["location"]["lat"], found["location"]["lng"], found.get("accuracy"))


def opencellid(_, mcc, mnc, lac, cid):
    found = fetch(OPEN+urlencode(dict(key=key(), mcc=mcc, mnc=mnc, lac=lac, cellid=cid, format="json")))
    if found and found.get("code") == 1:
        return None
    return place(found["lat"], found["lon"], found.get("range")) if found else None


def locate(mcc, mnc, lac, cid):
    """(lat, lon, metres) or None. Raises if the cell is unknown only because a service did not answer."""
    cell = mcc, mnc, lac, cid
    if cell in known:
        return known[cell]
    # Long numbers only exist in UMTS.
    jobs = [pool.submit(beacon, radio, *cell) for radio in (("wcdma",) if cid > 0xffff else ("gsm", "wcdma"))]
    if key():
        jobs.append(pool.submit(opencellid, "", *cell))
    found, failure = [], None
    for job in jobs:
        try:
            if spot := job.result():
                found.append(spot)
        except Exception as error:
            failure = error
    if not found:
        if failure:
            raise failure
        return None
    if len(known) >= 500:
        known.clear()
    known[cell] = min(found, key=lambda s: s[2])
    return known[cell]


def command(mcc, mnc, lac, cid):
    """Phone text. Sony Ericsson writes area and cell in hexadecimal. Five digits for the area can only be decimal."""
    base = 10 if len(lac) == 5 and (lac+cid).isdecimal() else 16
    try:
        cell = int(mcc), int(mnc), int(lac, base), int(cid, base)
        if not (0 < cell[2] < 0xffff and 0 < cell[3] < 0xfffffff):
            raise ValueError
    except ValueError:
        return "E\tDas Handy nennt keine gültige Funkzelle."
    try:
        spot = locate(*cell)
    except Exception:
        return "E\tOrtungsdienst gerade nicht erreichbar."
    if not spot:
        return f"E\tDiese Funkzelle ist nicht verzeichnet ({'-'.join(map(str, cell))})."
    return f"C\t{round(spot[0]*100000)}\t{round(spot[1]*100000)}\t{spot[2]}"
