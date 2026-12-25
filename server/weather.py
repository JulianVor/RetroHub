"""Forecasts for the operator-selected places of this installation."""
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
MAX_SPOTS = 6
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
    if not db.execute("SELECT 1 FROM sqlite_master WHERE name='spots'").fetchone():
        with db:
            db.execute("BEGIN IMMEDIATE")
            db.execute("""CREATE TABLE IF NOT EXISTS spots (
                id INTEGER PRIMARY KEY AUTOINCREMENT, rank INTEGER, code TEXT, name TEXT, lat REAL, lon REAL,
                stamp REAL DEFAULT 0, body BLOB)""")
            # Until 0.8.0 there was exactly one place.
            if (db.execute("SELECT 1 FROM sqlite_master WHERE name='weather'").fetchone()
                    and not db.execute("SELECT 1 FROM spots").fetchone()):
                db.execute("INSERT INTO spots(rank,code,name,lat,lon) SELECT 0,code,name,lat,lon FROM weather")
    return db


def spots():
    with closing(database()) as db:
        return db.execute("SELECT * FROM spots ORDER BY rank,id").fetchall()


def select(code, index):
    """Add a place at the end. False if the list is full."""
    name, _, lat, lon = places(code)[index]
    with closing(database()) as db, db:
        db.execute("BEGIN IMMEDIATE")
        if db.execute("SELECT 1 FROM spots WHERE code=? AND name=?", (code, name)).fetchone():
            return True
        count, last = db.execute("SELECT count(*), coalesce(max(rank),0) FROM spots").fetchone()
        if count >= MAX_SPOTS:
            return False
        db.execute("INSERT INTO spots(rank,code,name,lat,lon) VALUES(?,?,?,?,?)", (last+1, code, name, lat, lon))
        return True


def remove(spot):
    with closing(database()) as db, db:
        db.execute("DELETE FROM spots WHERE id=?", (spot,))


def move_up(spot):
    with closing(database()) as db, db:
        db.execute("BEGIN IMMEDIATE")
        order = [r[0] for r in db.execute("SELECT id FROM spots ORDER BY rank,id")]
        if spot in order[1:]:
            at = order.index(spot)
            order[at-1:at+1] = order[at], order[at-1]
            db.executemany("UPDATE spots SET rank=? WHERE id=?", list(enumerate(order)))


class NoRedirect(HTTPRedirectHandler):
    def redirect_request(self, *args):
        return None


def fetch(points):
    """One request for all places, answers in the same order."""
    params = urlencode(dict(latitude=",".join(str(p[0]) for p in points), longitude=",".join(str(p[1]) for p in points), timezone="Europe/Berlin",
        forecast_days=6, hourly="temperature_2m", current="temperature_2m,weather_code,wind_speed_10m,precipitation",
        daily=",".join(DAILY)))
    with build_opener(NoRedirect).open("https://api.open-meteo.com/v1/forecast?" + params, timeout=6) as r:
        data = json.loads(r.read(131073) if int(r.headers.get("Content-Length", 0)) <= 131072 else b"")
        return data if isinstance(data, list) else [data]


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


def refresh(rows, curve):
    """Pairs of place and current text, or None while the source does not answer."""
    # Keep one upstream request in flight.
    with lock:
        now = time.monotonic()
        for key in [k for k, until in retry.items() if until <= now]:
            del retry[key]
        known = {r["id"]: r["body"] for r in rows if r["body"] and time.time()-r["stamp"] < 900
                 and not (curve and r["body"].startswith(b"W1 "))}
        due = [r for r in rows if r["id"] not in known and r["id"] not in retry]
        if due:
            try:
                answers = fetch([(r["lat"], r["lon"]) for r in due])
                if len(answers) != len(due):
                    raise ValueError()
            except (OSError, ValueError, TypeError):
                answers = [None]*len(due)
            with closing(database()) as db, db:
                for row, data in zip(due, answers):
                    try:
                        body = encode(row["name"], data)
                        if len(body) > 512:
                            raise ValueError()
                    except (ValueError, TypeError, KeyError, IndexError, OverflowError):
                        retry[row["id"]] = now+30
                        continue
                    known[row["id"]] = body
                    db.execute("UPDATE spots SET body=?,stamp=? WHERE id=?", (body, time.time(), row["id"]))
    return [(r, known.get(r["id"])) for r in rows]


def reply(body):
    return Response(body, media_type="text/plain", headers={"Cache-Control":"no-store"})


def forecast(curve=False):
    """First place only, for apps before 0.9.0."""
    rows = spots()[:1]
    if not rows:
        return Response(status_code=404)
    body = refresh(rows, curve)[0][1]
    return reply(payload(body, curve)) if body else Response(status_code=503)


def forecasts():
    """All places in order. W0 marks one without data."""
    found = refresh(spots(), True)
    if not found:
        return Response(status_code=404)
    if not any(body for _, body in found):
        return Response(status_code=503)
    return reply(b"".join(payload(body, True) if body else f'W0 {row["name"]}\n'.encode() for row, body in found))
