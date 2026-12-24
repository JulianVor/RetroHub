"""Official line colours. A style is background, text colour and sign shape.

Shapes: h hexagon (bus), r rectangle (U-Bahn), p pill (S-Bahn), f ferry, o neutral.
Transitous carries colours for most cities. Hamburg uses the public hvv icon service,
which needs no account. Each line is requested about once a month.
"""
import json
import os
import re
import sqlite3
import time
from concurrent.futures import ThreadPoolExecutor
from contextlib import closing
from urllib.parse import urlencode
from urllib.request import Request, build_opener

from .weather import NoRedirect

ICONS = "https://cloud.geofox.de/icon/linename?"
FRESH = 30*86400
missing = {}
pool = ThreadPoolExecutor(max_workers=6, thread_name_prefix="retrohub-style")


def parse(svg):
    """The first group is the sign, the second one the line number. Without fill it is black."""
    groups = re.findall(r"<g\s+([^>]*text-rendering[^>]*)>\s*<(path|rect)\s([^>]*)", svg)
    if len(groups) < 2 or 'fill-opacity="0"' in groups[0][0]:
        return None

    def colour(attributes):
        fill = re.search(r'\bfill="([^"]*)"', attributes)
        if not fill:
            return "000000"
        rgb = re.fullmatch(r"rgb\((\d{1,3}),(\d{1,3}),(\d{1,3})\)", fill[1])
        if rgb:
            return "".join(f"{min(255, int(n)):02x}" for n in rgb.groups())
        return {"white": "ffffff", "black": "000000"}[fill[1]]

    _, tag, form = groups[0]
    shape = ("p" if " rx=" in " "+form else "r") if tag == "rect" else "h" if 'd="M0 10 ' in form else "f"
    return [colour(groups[0][0]), colour(groups[1][0]), shape]


def fetch(name):
    request = Request(ICONS+urlencode(dict(name=name, height=20, fileFormat="SVG")), headers={"User-Agent": "RetroHub"})
    with build_opener(NoRedirect).open(request, timeout=4) as r:
        return parse(r.read(100_000).decode())


def hamburg(name):
    with closing(sqlite3.connect(os.getenv("RH_DB", "retrohub.sqlite"), timeout=10)) as db, db:
        db.execute("CREATE TABLE IF NOT EXISTS line_style(name TEXT PRIMARY KEY, style TEXT, stamp REAL)")
        row = db.execute("SELECT style,stamp FROM line_style WHERE name=?", (name,)).fetchone()
    if row and time.time()-row[1] < FRESH:
        return json.loads(row[0])
    if time.monotonic() < missing.get(name, 0):
        return json.loads(row[0]) if row else None
    try:
        style = fetch(name)
    except (OSError, ValueError, KeyError):
        style = None
    if style is None:
        if len(missing) > 500:
            missing.clear()
        missing[name] = time.monotonic()+600
        return json.loads(row[0]) if row else None
    with closing(sqlite3.connect(os.getenv("RH_DB", "retrohub.sqlite"), timeout=10)) as db, db:
        db.execute("INSERT OR REPLACE INTO line_style VALUES(?,?,?)", (name, json.dumps(style), time.time()))
    return style


def style(x, name):
    """Style of one departure or None. Same line numbers elsewhere must not get Hamburg colours."""
    place = x["place"]
    inside = 53.39 < place.get("lat", 0) < 53.75 and 9.7 < place.get("lon", 0) < 10.35
    if x.get("agencyName") == "hvv" or inside:
        found = hamburg(name)
        if found:
            return found
    back, text = (str(x.get(k) or "").lower() for k in ("routeColor", "routeTextColor"))
    if not re.fullmatch("[0-9a-f]{6}", back):
        return None
    if not re.fullmatch("[0-9a-f]{6}", text) or text == back:
        r, g, b = (int(back[i:i+2], 16) for i in (0, 2, 4))
        text = "000000" if 299*r+587*g+114*b > 150000 else "ffffff"
    return [back, text, "o"]


def styles(lines):
    """Styles for {name: departure}. New lines are looked up side by side."""
    return dict(zip(lines, pool.map(style, lines.values(), lines)))
