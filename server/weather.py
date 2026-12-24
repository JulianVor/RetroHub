"""One operator-selected forecast per installation."""
import json
import math
import os
import re
import sqlite3
import time
import zipfile
from contextlib import closing
from datetime import datetime
from functools import lru_cache
from pathlib import Path
from threading import Lock
from urllib.parse import urlencode
from urllib.request import build_opener, HTTPRedirectHandler

from fastapi import Response

lock = Lock()
retry = {}
DAILY = ("temperature_2m_min", "temperature_2m_max", "weather_code", "precipitation_probability_max")


@lru_cache(maxsize=32)
def places(code):
    if not re.fullmatch(r"[0-9]{5}", code):
        return []
    with zipfile.ZipFile(Path(__file__).with_name("DE.zip")) as archive:
        with archive.open("DE.txt") as stream:
            prefix = ("DE\t" + code + "\t").encode()
            rows = [line.decode().split("\t") for line in stream if line.startswith(prefix)]
    return sorted(set((r[2], r[3], round(float(r[9]), 2), round(float(r[10]), 2)) for r in rows))


def database():
    db = sqlite3.connect(os.getenv("RH_DB", "retrohub.sqlite"))
    db.row_factory = sqlite3.Row
    db.execute("""CREATE TABLE IF NOT EXISTS weather (
        id INTEGER PRIMARY KEY CHECK(id=1), code TEXT, name TEXT, lat REAL, lon REAL,
        stamp REAL DEFAULT 0, body BLOB)""")
    return db


def current():
    with closing(database()) as db:
        return db.execute("SELECT * FROM weather").fetchone()


def select(code, index):
    name, _, lat, lon = places(code)[index]
    with closing(database()) as db, db:
        db.execute("INSERT OR REPLACE INTO weather(id,code,name,lat,lon) VALUES(1,?,?,?,?)",
                   (code, name, lat, lon))


class NoRedirect(HTTPRedirectHandler):
    def redirect_request(self, *args):
        return None


def fetch(lat, lon):
    params = urlencode(dict(latitude=lat, longitude=lon, timezone="Europe/Berlin",
        forecast_days=6, hourly="temperature_2m", current="temperature_2m,weather_code,wind_speed_10m,precipitation",
        daily=",".join(DAILY)))
    with build_opener(NoRedirect).open("https://api.open-meteo.com/v1/forecast?" + params, timeout=6) as r:
        return json.loads(r.read(32769) if int(r.headers.get("Content-Length", 0)) <= 32768 else b"")


def condition(code):
    if code == 0:
        return "Klar"
    if code in (1, 2):
        return "Heiter"
    if code == 3:
        return "Bedeckt"
    if code in (45, 48):
        return "Nebel"
    if code in (56, 57, 66, 67):
        return "Eisregen"
    if code in (71, 73, 75, 77, 85, 86):
        return "Schnee"
    if code in (95, 96, 99):
        return "Gewitter"
    if code in (51, 53, 55, 61, 63, 65, 80, 81, 82):
        return "Regen"
    return "Unbekannt"


def encode(name, data):
    c, d = data["current"], data["daily"]
    when = datetime.fromisoformat(c["time"])
    rain = c["precipitation"]
    if not math.isfinite(rain):
        raise ValueError()
    lines = ["W1 " + name, when.strftime("%d.%m.%Y %H:%M"),
             f'{round(c["temperature_2m"])} °C · {condition(c["weather_code"])}',
             f'{round(c["wind_speed_10m"])} km/h · {rain:.1f} mm'.replace(".", ",")]
    hourly = data.get("hourly", {})
    points = []
    for stamp, value in zip(hourly.get("time", []), hourly.get("temperature_2m", [])):
        hour = datetime.fromisoformat(stamp)
        if hour <= when:
            continue
        if value is None or not math.isfinite(value):
            break
        points.append(f"{hour.hour:02d}:{round(value)}")
        if len(points)==24:
            break
    chart = len(points)==24 and len(d["time"])>=6
    for i in range(6 if chart else 5):
        day = datetime.fromisoformat(d["time"][i])
        weekday = ("Mo", "Di", "Mi", "Do", "Fr", "Sa", "So")[day.weekday()]
        lo, hi, code, prob = (d[k][i] for k in DAILY)
        chance = "–" if prob is None else str(round(prob))+"%"
        lines.append(f"{weekday} {round(lo)}/{round(hi)}° {condition(code)} {chance}")
    if chart:
        lines[0]="W2 "+name
        lines.append(" ".join(points))
    return ("\n".join(lines)+"\n").encode()


def payload(body, curve):
    if not body.startswith(b"W2 "):
        return body
    lines=body.splitlines(keepends=True)
    if curve:
        return b"".join(lines[:4]+lines[5:])
    return b"W1 "+b"".join(lines[:9])[3:]


def forecast(curve=False):
    # Keep one upstream request in flight. Never reuse data across a place change.
    with lock:
        row = current()
        if not row:
            return Response(status_code=404)
        key = (row["code"], row["lat"], row["lon"])
        body = row["body"]
        if not body or time.time()-row["stamp"] >= 900 or (curve and body.startswith(b"W1 ")):
            if time.monotonic() < retry.get(key, 0):
                return Response(status_code=503)
            try:
                body = encode(row["name"], fetch(*key[1:]))
                if len(body) > 512:
                    raise ValueError()
            except (OSError, ValueError, TypeError, KeyError, IndexError, OverflowError):
                retry.clear()
                retry[key] = time.monotonic()+30
                return Response(status_code=503)
            with closing(database()) as db, db:
                updated = db.execute("""UPDATE weather SET body=?,stamp=?
                    WHERE code=? AND lat=? AND lon=? AND name=?""",
                    (body, time.time(), *key, row["name"]))
                if not updated.rowcount:
                    return Response(status_code=409)
        return Response(payload(body,curve), media_type="text/plain", headers={"Cache-Control":"no-store"})
