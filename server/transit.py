"""Operator-selected departures. Germany-wide from Transitous, Hamburg optionally from hvv."""
import json
import math
import os
import re
import secrets
import sqlite3
import time
from collections import Counter
from concurrent.futures import ThreadPoolExecutor
from contextlib import closing
from datetime import datetime, timedelta, timezone
from html import escape
from statistics import median
from threading import Lock
from urllib.parse import parse_qs, urlencode
from urllib.request import Request as Upstream, build_opener

from fastapi import APIRouter, Request, Response
from fastapi.responses import RedirectResponse
from starlette.concurrency import run_in_threadpool

from planner.google import BERLIN
from . import cells, hvv, linestyle
from .layout import confirm, page
from .weather import NoRedirect

VERSION = "0.32.0"
API = "https://api.transitous.org/api/"
MODES = {"BUS": "Bus", "TRAM": "Tram", "SUBWAY": "U-Bahn", "SUBURBAN": "S-Bahn", "FERRY": "Fähre"}
MODE_ORDER = ("Bus", "Tram", "U-Bahn", "S-Bahn", "AKN", "Fähre")
HVV = '<p>Daten: <a href="https://www.hvv.de/">www.hvv.de</a></p>'
MAX_STOPS, MAX_LINES, MAX_ROWS = 6, 40, 8
RADIUS, NEAREST, REACH = (50, 1000), 20, 1100
csrf = secrets.token_hex(24)
lock = Lock()
favorites_lock = Lock()
drafts = {}
cache = {}
nexts = {}  # Stop id to {(line, destination): (time, (next stop, larger stop))}
HUB = .0005  # Least size of a larger stop. Hamburg: 0.09 main station, 0.01 suburban station, 0.0001 quiet bus stop.
COURSES, KNOWN = 15, 43200  # New hvv trips to look up at once, seconds to remember.
looks = {}
unknown = {}  # Stops without a position, not asked again before this moment.
pool = ThreadPoolExecutor(max_workers=3, thread_name_prefix="retrohub-transit")


def contact():
    # Transitous requires a contact in every request. It is only sent if the operator sets one.
    value = os.getenv("RH_CONTACT", "").strip()
    return value if re.fullmatch(r"[!-'*-~]{5,100}", value) else ""


def fetch(path, **params):
    if not contact():
        raise ValueError("RH_CONTACT")
    request = Upstream(API+path+"?"+urlencode(params),
                       headers={"User-Agent": f"RetroHub/{VERSION} ({contact()})"})
    with build_opener(NoRedirect).open(request, timeout=8) as r:
        body = r.read(4_000_001)
    if len(body) > 4_000_000:
        raise ValueError("size")
    return json.loads(body)


def database():
    db = sqlite3.connect(os.getenv("RH_DB", "retrohub.sqlite"))
    db.execute("CREATE TABLE IF NOT EXISTS transit(id INTEGER PRIMARY KEY CHECK(id=1), payload TEXT)")
    return db


def stops(new=None):
    with closing(database()) as db, db:
        if new is not None:
            db.execute("INSERT OR REPLACE INTO transit VALUES(1,?)", (json.dumps(new),))
            return new
        row = db.execute("SELECT payload FROM transit").fetchone()
        return json.loads(row[0]) if row else []


def radius(new=None):
    """Search radius in metres for stops near the phone."""
    with closing(database()) as db, db:
        db.execute("CREATE TABLE IF NOT EXISTS nearby(id INTEGER PRIMARY KEY CHECK(id=1), radius INTEGER)")
        if new is not None:
            db.execute("INSERT OR REPLACE INTO nearby VALUES(1,?)", (new,))
            return new
        row = db.execute("SELECT radius FROM nearby").fetchone()
        return row[0] if row else 100


def clean(text, size=80):
    return " ".join(str(text or "").split())[:size]


def search(text):
    """hvv results first. One failing source must not hide the other."""
    jobs = []
    if hvv.account():
        jobs.append((" · hvv", pool.submit(hvv.search, text)))
    if contact():
        jobs.append((" · Transitous" if jobs else "", pool.submit(transitous, text)))
    found, failure = [], None
    for label, job in jobs:
        try:
            found += [dict(s, name=clean(s["name"]), area=clean(s["area"]), modes=s["modes"]+label) for s in job.result()]
        except Exception as e:
            failure = failure or e
    if failure and (not found or isinstance(failure, hvv.Denied)):
        raise failure
    return found


def transitous(text):
    found = []
    for m in fetch("v1/geocode", text=text, type="STOP", language="de"):
        modes = [MODES[x] for x in MODES if x in m.get("modes", [])]
        if m.get("type") == "STOP" and modes:
            area = next((a["name"] for a in m.get("areas", []) if a.get("default")), "")
            found.append(dict(id=m["id"], name=m["name"], area=area, modes=", ".join(modes)))
    return found[:8]


def around(lat, lon):
    """Platforms as (lat, lon, stop). One platform id returns the departures of the whole stop."""
    high = REACH/111320
    wide = high/math.cos(math.radians(lat))
    return [(x["lat"], x["lon"], dict(id=x["stopId"], name=x["name"], modes=", ".join(MODES[m] for m in MODES if m in x["modes"])))
            for x in fetch("v1/map/stops", min=f"{lat-high:.4f},{lon-wide:.4f}", max=f"{lat+high:.4f},{lon+wide:.4f}")
            if set(MODES) & set(x.get("modes") or [])]


def platforms(lat, lon):
    found = []
    if hvv.account():
        try:
            found = hvv.around(round(lat, 3), round(lon, 3), REACH)
        except Exception:
            if not contact():
                raise
    if not found and (contact() or not hvv.account()):
        found = around(round(lat, 3), round(lon, 3))
    return found


def nearby(lat, lon):
    """Stops as (metres, stop), nearest first. Position and result are not stored.

    Providers only see a position rounded to about 100 m. Distances are computed here.
    """
    found = platforms(lat, lon)
    best = {}
    for y, x, stop in found:
        metres = round(111320*math.hypot(y-lat, (x-lon)*math.cos(math.radians(lat))))
        stop = dict(stop, name=clean(stop["name"], 40))
        old = best.get(stop["name"])
        modes = {m for s in (stop, old and old[1]) if s for m in s["modes"].split(", ") if m}
        near = (metres, stop) if old is None or metres < old[0] else old
        best[stop["name"]] = (near[0], dict(near[1], modes=", ".join(m for m in MODE_ORDER if m in modes)))
    return sorted(best.values(), key=lambda r: (r[0], r[1]["name"]))


def nearby_list(lat, lon, accuracy):
    """Phone text and the stops it refers to."""
    try:
        found = nearby(lat, lon)
    except Exception:
        return "E\tFahrplandaten gerade nicht erreichbar.", []
    limit = radius()
    # A mobile network cell is often wider than the chosen radius. The phone is anywhere inside.
    rough = accuracy > limit
    limit = max(limit, min(accuracy, RADIUS[1]))
    inside = [r for r in found if r[0] <= limit][:NEAREST*2 if rough else NEAREST]
    error = f"±{accuracy} m" if accuracy else ""
    if not inside:
        text = f"E\tKeine Haltestelle im Umkreis von {limit} m."
        if found:
            text += f" Die nächste ist {found[0][1]['name']}, {found[0][0]} m."
        return text+(f" Der Standort ist auf {error} genau." if error else "")+" Der Umkreis lässt sich im Dashboard unter Abfahrten ändern.", []
    title = f"Umkreis {limit} m"+(f" ({error})" if error else "")
    rows = [f"{i}\t{f'ca. {max(100, round(metres, -2))}' if rough else metres} m · {stop['modes']}\t{stop['name']}" for i, (metres, stop) in enumerate(inside)]
    return "\n".join([f"N\t0\t{len(rows)}\t{title}", *rows]), [stop for _, stop in inside]


def events(stop, **params):
    # n is a minimum, so quiet stops look further ahead than the window.
    data = fetch("v6/stoptimes", stopId=stop, mode=",".join(MODES), withAlerts="false", language="de", **params)
    return [x for x in data["stopTimes"] if x["place"].get("departure")
            and x["place"].get("pickupType") != "NOT_ALLOWED"]


def direction(x):
    """Destinations vary per trip, line number and direction do not."""
    line = clean(x.get("routeShortName") or x.get("displayName") or x.get("routeLongName"), 12)
    return [clean(x.get("agencyName")), line, str(x.get("directionId", ""))]


def natural(line):
    return [(0, int(p), "") if p.isdecimal() else (1, 0, p.lower()) for p in re.findall(r"\d+|\D+", line)]


def directions(stop):
    """Lines now and on the next working day, so currently resting lines are found too."""
    day = datetime.now(BERLIN)+timedelta(days=1)
    while day.weekday() > 4:
        day += timedelta(days=1)
    times = [day.replace(hour=h, minute=0, second=0, microsecond=0) for h in (7, 16)]
    if "station" in stop:
        jobs = [pool.submit(hvv.departures, stop["station"], start, minutes, 300) for start, minutes in hvv.samples(times)]
    else:
        jobs = [pool.submit(events, stop["id"], n=60, window=7200)]
        jobs += [pool.submit(events, stop["id"], n=60, window=5400,
                             time=t.astimezone(timezone.utc).strftime("%Y-%m-%dT%H:%M:%SZ")) for t in times]
    found = {}
    for job in jobs:
        for x in job.result():
            key = direction(x)
            if key[1]:
                entry = found.setdefault(tuple(key), (x, Counter()))
                entry[1][clean(x.get("headsign") or x.get("tripTo", {}).get("name"))] += 1
    lines = {key[1]: x for key, (x, _) in found.items()}
    styles = linestyle.styles(lines)
    rows = [dict(key=list(key), mode=MODES.get(x.get("mode"), ""), style=styles[key[1]],
                 to=[name for name, _ in heads.most_common(3)]) for key, (x, heads) in found.items()]
    return sorted(rows, key=lambda r: (natural(r["key"][1]), r["key"]))


class Group(str):
    """Name of several destinations that lead to the same larger stop or leave by the same next stop."""
    pairs = frozenset()


def wanted(stop, row):
    """Does a departure match the direction chosen on the phone?"""
    target = stop.get("target")
    return target is None or ((row[3], row[4]) in target.pairs if isinstance(target, Group) else row[4] == target)


def pair(x):
    return direction(x)[1], clean(x.get("headsign") or x.get("tripTo", {}).get("name"), 40)


def hub(place, ahead):
    """First clearly larger stop on the way, or else a similar one that stands out. Empty if there is none.

    Transitous rates every stop by how much runs there.
    """
    size = {}
    for x in ahead:
        if x.get("name") and x["name"] != place.get("name"):
            size[x["name"]] = max(size.get(x["name"], 0), x.get("importance") or 0)
    here = place.get("importance") or 0
    first = next((name for name, much in size.items() if much >= max(3*here, HUB)), "")
    if first or not size:
        return first
    usual = median(size.values())
    # Next to a large station its other stops are no direction.
    for x in ahead:
        if all(k in y for y in (place, x) for k in ("lat", "lon")) and 600 > 111320*math.hypot(
                x["lat"]-place["lat"], (x["lon"]-place["lon"])*math.cos(math.radians(place["lat"]))):
            size.pop(x.get("name"), None)
    most = max(size, key=size.get, default="")
    return most if most and size[most] >= max(here/3, HUB, 10*usual) else ""


def following(stop, pairs):
    """(next stop, larger stop or "") per line and destination. Whatever the provider does not tell is missing."""
    with lock:
        trips = {}
        for x in cache.get(stop["id"], (0, []))[1]:
            if pair(x) in pairs:
                trips.setdefault(pair(x), x)
        known = {k: v for k, v in nexts.get(stop["id"], {}).items() if time.monotonic()-v[0] < KNOWN}
    missing = [k for k in trips if k not in known]
    found = {}
    if missing and "station" in stop:
        jobs = [(k, pool.submit(hvv.following, stop["station"], trips[k])) for k in missing[:COURSES]]
        for k, job in jobs:
            try:
                found[k] = tuple(clean(name, 40) for name in job.result())
            except Exception as error:
                print("Fahrtverlauf:", type(error).__name__, flush=True)
    elif missing:
        # Complete trips are large. Busy stations only fit with a shorter time span.
        for window in (7200, 1200):
            try:
                rows = events(stop["id"], n=60 if window == 7200 else 20, window=window, fetchStops="true")
            except ValueError:
                continue
            except Exception as error:
                print("Fahrtverlauf:", type(error).__name__, flush=True)
                break
            for x in rows:
                after = x.get("nextStops") or [{}]
                found.setdefault(pair(x), (clean(after[0].get("name"), 40), clean(hub(x["place"], after), 40)))
            break
    known.update({k: (time.monotonic(), names) for k, names in found.items()})
    with lock:
        nexts.pop(stop["id"], None)
        while len(nexts) >= 32:
            del nexts[next(iter(nexts))]
        nexts[stop["id"]] = known
    ways = {k: names for k, (_, names) in known.items() if names[0]}
    # Trips of one line and direction leave the same way, so the others tell about a missing one.
    same = {}
    for k, x in trips.items():
        if k in ways:
            same.setdefault(tuple(direction(x)), set()).add(ways[k][0])
    for k, x in trips.items():
        if k not in ways and len(same.get(tuple(direction(x)), ())) == 1:
            # A short trip may end before the larger stop.
            ways[k] = min(same[tuple(direction(x))]), ""
    return ways


def departures(stop):
    """Next departures, only of the chosen directions if there are any, as (time, delay or None, cancelled, line, destination, style)."""
    with lock:
        old = cache.get(stop["id"])
    if old and time.monotonic()-old[0] < 30:
        found = old[1]
    else:
        found = hvv.upcoming(stop["station"]) if "station" in stop else events(stop["id"], n=60, window=7200)
        with lock:
            if len(cache) >= 2*MAX_STOPS:
                cache.clear()
            cache[stop["id"]] = (time.monotonic(), found)
    if "lines" in stop:
        chosen = {tuple(line["key"]) for line in stop["lines"]}
        found = [x for x in found if tuple(direction(x)) in chosen]
    rows, styles = {}, linestyle.styles({direction(x)[1]: x for x in found})
    if "lines" in stop:
        looks.update({(stop["id"], line): style for line, style in styles.items()})
    for x in found:
        key = direction(x)
        place = x["place"]
        when = datetime.fromisoformat(place["departure"])
        plan = datetime.fromisoformat(place.get("scheduledDeparture") or place["departure"])
        delay = round((when-plan).total_seconds()/60) if x.get("realTime") else None
        off = bool(x.get("cancelled") or x.get("tripCancelled") or place.get("cancelled"))
        to = clean(x.get("headsign") or x.get("tripTo", {}).get("name"), 40)
        rows[(key[1], to, plan)] = (when, delay, off, key[1], to, styles[key[1]])
    return sorted(rows.values(), key=lambda r: (r[0], r[3], r[4]))


def spot(stop):
    """(lat, lon) of a saved stop, asked once and kept. None if the provider does not tell."""
    with closing(database()) as db, db:
        db.execute("CREATE TABLE IF NOT EXISTS stop_spot(id TEXT PRIMARY KEY, lat REAL, lon REAL)")
        row = db.execute("SELECT lat,lon FROM stop_spot WHERE id=?", (stop["id"],)).fetchone()
    if row or time.monotonic() < unknown.get(stop["id"], 0):
        return row
    try:
        if "station" in stop:
            row = hvv.spot(stop["station"])
        else:
            place = fetch("v6/stoptimes", stopId=stop["id"], n=1)["place"]
            row = float(place["lat"]), float(place["lon"])
    except Exception as error:
        print("Haltestellenlage:", type(error).__name__, flush=True)
        unknown[stop["id"]] = time.monotonic()+600
        return None
    with closing(database()) as db, db:
        db.execute("INSERT OR REPLACE INTO stop_spot VALUES(?,?,?)", (stop["id"], *row))
    return row


def nearest(saved):
    """(position in the list, metres) of the saved stop closest to the home address, or None. The address stays here."""
    from . import home
    place = home.address()
    if not place or not saved:
        return None
    found = []
    for i, at in enumerate(pool.map(spot, saved)):
        if at:
            metres = 111320*math.hypot(at[0]-place["lat"], (at[1]-place["lon"])*math.cos(math.radians(place["lat"])))
            found.append((round(metres), i))
    return min(found)[::-1] if found else None


def preview():
    """For the phone's main menu: only the stop closest to home, or all without an address."""
    saved = stops()
    near = nearest(saved)
    return board(True, [saved[near[0]]] if near else None)


def board(colours=False, saved=None):
    """Phone view. B, clock, then per stop H, name, state followed by its departures.

    Apps before 0.3.2 reject rows with a sixth field, so colours are opt-in.
    """
    saved = saved or stops()
    if not saved:
        return "E\tIm Dashboard unter Abfahrten eine Haltestelle einrichten."
    if not contact() and not hvv.account():
        return "E\tAuf dem Server fehlt der Zugang zu Fahrplandaten."
    return compose(saved, colours, MAX_ROWS)


def compose(saved, colours, most):
    jobs = [pool.submit(departures, stop) for stop in saved]
    now = datetime.now(timezone.utc)
    blocks = []
    for stop, job in zip(saved, jobs):
        try:
            found = [r for r in job.result() if timedelta(seconds=-30) <= r[0]-now < timedelta(hours=24)]
            if "target" in stop:
                found = [r for r in found if wanted(stop, r)]
            state = "ok"
        except Exception:
            found, state = [], "error"
        blocks.append(format_stop(stop, found[:most], now, state, colours))
    for limit in range(most, -1, -1):
        text = "\n".join([f"B\t{now.astimezone(BERLIN):%H:%M}",
                          *(line for head, rows in blocks for line in (head, *rows[:limit]))])
        if len(text.encode()) <= 4500:
            return text


def format_stop(stop, found, now, state, colours):
    rows = []
    for when, delay, off, line, to, style in found:
        mark = "X" if off else "P" if delay is None else f"L{delay}"
        minutes = max(0, int((when-now).total_seconds()//60))
        rows.append(f"{line}\t{when.astimezone(BERLIN):%H:%M}\t{minutes}\t{mark}\t{to}"+("\t"+",".join(style or ()) if colours else ""))
    source = "hvv.de" if "station" in stop else "transitous.org"
    suffix = "\t"+stop["target"] if "target" in stop else ""
    return f"H\t{clean(stop['name'], 40)}\t{state}\t{source}"+suffix, rows


def draft(**data):
    token = secrets.token_hex(12)
    with lock:
        while len(drafts) >= 16:
            drafts.pop(next(iter(drafts)))
        drafts[token] = data
    return token


def form(action, body, **fields):
    hidden = "".join(f'<input type="hidden" name="{k}" value="{escape(str(v))}">'
                     for k, v in dict(csrf=csrf, action=action, **fields).items())
    return f'<form method="post" action="/transit">{hidden}{body}</form>'


def badge(line, style):
    look = f' {style[2]}" style="background:#{style[0]};color:#{style[1]}' if style else ""
    return f'<b class="badge{look}">{escape(line)}</b>'


def choices(stop, saved):
    options = directions(stop)
    known = [o["key"] for o in options]
    return [line for line in saved if line["key"] not in known]+options


def choose(stop):
    """Checkbox form. Saved directions stay selected even if they do not run at the moment."""
    saved = next((s["lines"] for s in stops() if s["id"] == stop["id"]), [])
    options = choices(stop, saved)
    if not options:
        return "<p role='alert'>Keine Linien gefunden. Bitte einen anderen Treffer wählen.</p>"
    picked = [line["key"] for line in saved]
    several = Counter((o["key"][1], o["key"][2]) for o in options)
    body = f'<h2>{escape(stop["name"])}</h2><p>Welche Linien und Richtungen sollen aufs Handy?</p>'
    for i, o in enumerate(options):
        agency, line, _ = o["key"]
        note = o["mode"]+(" · "+agency if several[(line, o["key"][2])] > 1 else "")
        body += (f'<label class="line"><input type="checkbox" name="line" value="{i}"{" checked" if o["key"] in picked else ""}>'
                 f'{badge(line, o.get("style"))}<span>→ {escape(" / ".join(o["to"]))}<small>{escape(note)}</small></span></label>')
    body += '<button>Speichern</button> <a href="/transit">Abbrechen</a>'
    return form("save", body, token=draft(stop=stop, options=options))


def act(fields):
    """Returns page content, or None after a change."""
    action = fields.get("action", [""])[0]
    if action in ("home-search", "home-pick", "home-drop"):
        from . import home
        return home.act(fields)
    if action == "search":
        text = clean(fields.get("q", [""])[0])
        if len(text) < 3:
            return "<p role='alert'>Bitte mindestens drei Zeichen eingeben.</p>"
        found = search(text)
        if not found:
            return "<p role='alert'>Kein Treffer. Am besten mit Ort suchen, z. B. „Erfurt Anger“.</p>"
        token = draft(stops=found)
        return "<h2>Haltestelle auswählen</h2>"+"".join(form("pick",
            f'<button class="place"><span>{escape(s["name"])}<small>{escape(" · ".join(filter(None, (s["area"], s["modes"]))))}</small></span><b>Linien →</b></button>',
            token=token, i=i) for i, s in enumerate(found))
    if action == "radius":
        metres = fields.get("metres", [""])[0]
        if not re.fullmatch("[0-9]{2,4}", metres) or not RADIUS[0] <= int(metres) <= RADIUS[1]:
            return f"<p role='alert'>Der Umkreis muss zwischen {RADIUS[0]} und {RADIUS[1]} m liegen.</p>"
        radius(int(metres))
        return None
    if action in ("pick", "save"):
        with lock:
            data = drafts.get(fields["token"][0])
        if not data:
            return "<p role='alert'>Auswahl abgelaufen. Bitte neu suchen.</p>"
        if action == "pick":
            found = data["stops"][int(fields["i"][0])]
            return choose({k: found[k] for k in ("id", "name", "station") if k in found})
        lines = [data["options"][int(i)] for i in dict.fromkeys(fields.get("line", []))]
        if not 1 <= len(lines) <= MAX_LINES:
            return f"<p role='alert'>Bitte 1 bis {MAX_LINES} Richtungen auswählen.</p>"+choose(data["stop"])
        with favorites_lock:
            if not replace_stop(stops(), data["stop"], lines):
                return f"<p role='alert'>Höchstens {MAX_STOPS} Haltestellen. Bitte zuerst eine entfernen.</p>"
        return None
    with favorites_lock:
        saved = stops()
        at = next((i for i, s in enumerate(saved) if s["id"] == fields["stop"][0]), None)
        if at is None:
            return "<p role='alert'>Auswahl nicht mehr gültig.</p>"
        if action == "up" and at:
            saved[at-1:at+1] = saved[at], saved[at-1]
        elif action == "remove":
            del saved[at]
        if action != "edit":
            stops(saved)
            return None
    return choose({k: v for k, v in saved[at].items() if k != "lines"})


def replace_stop(saved, stop, lines):
    """Caller holds favorites_lock across read, validation and write."""
    new = dict(stop, lines=lines)
    for i, old in enumerate(saved):
        if old["id"] == new["id"]:
            saved[i] = new
            break
    else:
        if len(saved) >= MAX_STOPS:
            return False
        saved.append(new)
    stops(saved)
    return True


def render(content=""):
    from . import home
    blocks = ""
    for i, stop in enumerate(stops()):
        lines = "".join(f'<li>{badge(o["key"][1], o.get("style") or looks.get((stop["id"], o["key"][1])))} → {escape(" / ".join(o["to"]))}</li>' for o in stop["lines"])
        buttons = form("edit", '<button class="secondary">Linien ändern</button>', stop=stop["id"])
        if i:
            buttons += form("up", '<button class="secondary">Nach oben</button>', stop=stop["id"])
        buttons += confirm("Entfernen", "Haltestelle und ausgewählte Linien entfernen?",
                       form("remove", '<button class="danger">Jetzt entfernen</button>', stop=stop["id"]))
        blocks += f'<article><h2>{escape(stop["name"])}</h2>{HVV if "station" in stop else ""}<ul>{lines}</ul><div class="row">{buttons}</div></article>'
    find = form("search", '<label for="q">Haltestelle mit Ort</label><div class="row"><input id="q" type="text" name="q" '
                'required minlength="3" maxlength="80" placeholder="z. B. Erfurt Anger"><button>Suchen</button></div>')
    if not contact() and not hvv.account():
        find = ("<p role='alert'>Einmalig einrichten: Der Fahrplandienst Transitous verlangt eine Kontaktangabe. Trage in der .env "
                "<b>RH_CONTACT</b> mit einer E-Mail-Adresse oder Webseite ein und starte die App neu. "
                "Die Angabe wird bei jeder Abfrage an Transitous übertragen.</p>")
    around = form("radius", f'<label for="metres">Umkreis in Metern</label><div class="row"><input id="metres" type="number" name="metres" '
                  f'required min="{RADIUS[0]}" max="{RADIUS[1]}" value="{radius()}"><button class="secondary">Speichern</button></div>')
    return page("/transit", "Abfahrten", "Diese Haltestellen stehen am gekoppelten W995 unter „Abfahrten“.",
        (f"<main>{content}</main>" if content else "")+(blocks or "<p>Noch keine Haltestelle eingerichtet.</p>")
        +f"<article><h2>Haltestelle hinzufügen</h2>{find}</article><article><h2>In der Nähe</h2>"
        "<p>Am W995 findet „In der Nähe“ in den Optionen der Abfahrten Haltestellen um dich herum, und zwar über die Mobilfunkzelle. Ist die Ortung ungenauer als dein Umkreis, "
        f"sucht RetroHub entsprechend weiter, höchstens {RADIUS[1]} m. Der Server speichert weder Standort noch gefundene Haltestellen auf Dauer.</p>"
        '<p>Zellstandorte: <a href="https://beacondb.net/">beaconDB</a>'
        +(', <a href="https://opencellid.org/">OpenCellID</a> (<a href="https://creativecommons.org/licenses/by-sa/4.0/">CC BY-SA 4.0</a>)' if cells.key() else "")+'</p>'
        f"{around}</article>{home.card()}",
        "Gesucht wird bei den aktuellen Fahrten und am nächsten Werktag. Fehlt eine Linie, zum Beispiel ein Schulbus in den Ferien, später über „Linien ändern“ ergänzen. "
        'Fahrplan- und Echtzeitdaten: <a href="https://transitous.org/sources/">Transitous und Quellen</a> · <a href="https://www.openstreetmap.org/copyright">© OpenStreetMap-Mitwirkende</a>. '
        'Für Haltestellen mit hvv-Kennzeichnung: Hamburger Verkehrsverbund, <a href="https://www.hvv.de/">www.hvv.de</a>. Alle Angaben ohne Gewähr.')


def handle(fields):
    if fields is None:
        return render()
    if fields.get("csrf") != [csrf]:
        return Response(status_code=403)
    try:
        content = act(fields)
    except (KeyError, IndexError, StopIteration):
        content = "<p role='alert'>Auswahl nicht mehr gültig. Bitte neu suchen.</p>"
    except hvv.Denied:
        content = "<p role='alert'>Der hvv hat den Zugang abgelehnt. RH_HVV_USER und RH_HVV_PASSWORD in der .env prüfen.</p>"
    except (OSError, ValueError, TypeError):
        content = "<p role='alert'>Fahrplandaten gerade nicht erreichbar. Bitte gleich noch einmal versuchen.</p>"
    return RedirectResponse("/transit", status_code=303) if content is None else render(content)


def routes(authorized):
    router = APIRouter()

    @router.api_route("/transit", methods=["GET", "POST"])
    async def transit(request: Request):
        if not authorized(request):
            return Response(status_code=403)
        fields = None
        if request.method == "POST":
            if request.headers.get("content-type") != "application/x-www-form-urlencoded":
                return Response(status_code=415)
            fields = parse_qs((await request.body()).decode("ascii", "replace"))
        return await run_in_threadpool(handle, fields)

    return router
