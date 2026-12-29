"""Connections from a stop shown on the phone to the operator's home address."""
import json
from contextlib import closing
from datetime import datetime, timedelta, timezone
from html import escape

from cryptography.fernet import InvalidToken

from planner.google import BERLIN
from . import favorites, hvv, linestyle, remember, transit as t
from .layout import confirm

MODES = (*t.MODES, "REGIONAL_RAIL")  # Local transport only, no long-distance trains or coaches.
MOST, WALK = 6, 1800  # Connections on the phone, longest walk in seconds.
MISSING = "E\tIm Dashboard unter Abfahrten zuerst die Heimatadresse eintragen."


def database():
    db = t.database()
    db.execute("CREATE TABLE IF NOT EXISTS home(id INTEGER PRIMARY KEY CHECK(id=1), payload BLOB)")
    return db


def address(new=None, forget=False):
    """dict(name, lat, lon) and, if hvv found it, its own place. Encrypted like the pairing."""
    with closing(database()) as db, db:
        if forget:
            db.execute("DELETE FROM home")
        elif new:
            db.execute("INSERT OR REPLACE INTO home VALUES(1,?)", (remember.cipher().encrypt(json.dumps(new).encode()),))
        row = db.execute("SELECT payload FROM home").fetchone()
    try:
        return json.loads(remember.cipher().decrypt(row[0])) if row else None
    except (InvalidToken, ValueError):
        return None  # RH_KEY was replaced. Enter it again.


def search(text):
    found = []
    failure = None
    if t.contact():
        try:
            for x in t.fetch("v1/geocode", text=text, type="ADDRESS", language="de"):
                if x.get("type") != "ADDRESS":
                    continue
                town = next((a["name"] for a in x.get("areas", []) if a.get("default")), "")
                # "Weg 1, 20095 Ort", as on a letter.
                found.append(dict(name=t.clean(x["name"]+", "+" ".join(filter(None, (x.get("zip"), town)))),
                                  lat=x["lat"], lon=x["lon"]))
        except Exception as error:
            failure = error
    if not found and hvv.account():
        found = [dict(p, name=t.clean(p["name"])) for p in hvv.addresses(text)]
    elif failure and not found:
        raise failure
    return list({p["name"]: p for p in reversed(found)}.values())[::-1][:8]


def act(fields):
    """Page content, or None after a change."""
    action = fields["action"][0]
    if action == "home-drop":
        address(forget=True)
        return None
    if action == "home-pick":
        with t.lock:
            data = t.drafts.get(fields["token"][0])
        if not data:
            return "<p role='alert'>Auswahl abgelaufen. Bitte neu suchen.</p>"
        address(data["homes"][int(fields["i"][0])])
        return None
    text = t.clean(fields.get("q", [""])[0])
    if len(text) < 5:
        return "<p role='alert'>Bitte Straße, Hausnummer und Ort eingeben.</p>"
    found = search(text)
    if not found:
        return "<p role='alert'>Adresse nicht gefunden. Bitte Straße, Hausnummer und Ort eingeben.</p>"
    token = t.draft(homes=found)
    return "<h2>Heimatadresse auswählen</h2>"+"".join(t.form("home-pick",
        f'<button class="place"><span>{escape(p["name"])}</span><b>Übernehmen →</b></button>', token=token, i=i)
        for i, p in enumerate(found))


def card():
    now = address()
    body = "<p>Am W995 zeigt „Nach Hause“ auf jeder Abfahrtstafel die nächsten Verbindungen von dieser Haltestelle zu dir.</p>"
    if now:
        body += f'<p><b>{escape(now["name"])}</b></p>'
        saved = t.stops()
        near = t.nearest(saved)
        if near:
            far = f"{near[1]} m" if near[1] < 1000 else f"{near[1]/1000:.1f} km".replace(".", ",")
            body += f'<p>Die Kurzinfo im Hauptmenü zeigt <b>{escape(saved[near[0]]["name"])}</b>, {far} Luftlinie von zuhause.</p>'
    body += t.form("home-search", f'<label for="home">{"Andere Adresse" if now else "Heimatadresse"}</label><div class="row">'
                   '<input id="home" type="text" name="q" required minlength="5" maxlength="80" autocomplete="off" '
                   'placeholder="Straße, Hausnummer und Ort"><button class="secondary">Suchen</button></div>')
    if now:
        body += '<div class="row end">'+confirm("Entfernen", "Heimatadresse vom Server löschen?",
                                            t.form("home-drop", '<button class="danger">Jetzt entfernen</button>'))+"</div>"
    return ("<article><h2>Nach Hause</h2>"+body+"<p><small>Die Adresse liegt verschlüsselt auf deinem Server. Der Fahrplandienst "
            "(Transitous oder hvv) erhält sie bei der Suche und ihren Standort bei jeder Verbindungsabfrage.</small></p></article>")


def transitous(stop, home):
    data = t.fetch("v6/plan", fromPlace=stop["id"], toPlace=f'{home["lat"]:.5f},{home["lon"]:.5f}', transitModes=",".join(MODES),
                   numItineraries=5, maxItineraries=MOST+2, maxPostTransitTime=WALK, maxDirectTime=WALK,
                   detailedLegs="false", detailedTransfers="false", language="de")
    trips = []
    for x in data.get("itineraries", [])+data.get("direct", [])[:1]:
        legs = []
        for leg in x["legs"]:
            start, end = (datetime.fromisoformat(leg[k]) for k in ("startTime", "endTime"))
            here, there = leg["from"], leg["to"]
            if leg["mode"] == "WALK":
                legs.append(dict(start=start, end=end, here=here["name"], to=there["name"]))
                continue
            late = start-datetime.fromisoformat(leg["scheduledStartTime"])
            legs.append(dict(start=start, end=end, here=here["name"], to=there["name"], line=t.direction(leg)[1],
                             head=leg.get("headsign") or there["name"], track=here.get("track"),
                             late=round(late.total_seconds()/60) if leg.get("realTime") else None,
                             off=bool(leg.get("cancelled") or here.get("cancelled") or there.get("cancelled")),
                             look=dict(leg, place=here)))
        trips.append(legs)
    return trips


def tidy(trips, name, now):
    """Usable connections as (departure, arrival, legs). Pure walks come first."""
    out = {}
    for legs in trips:
        rides = [x for x in legs if "line" in x]
        if not legs or any(x["off"] for x in rides):
            continue
        # Someone standing at the stop only has to leave early if the ride starts elsewhere.
        first = legs[0] if not rides or t.clean(legs[0]["to"], 40) != name else rides[0]
        if first["start"]-now < timedelta(seconds=-30) and rides:
            continue
        key = (first["start"], tuple(x["line"] for x in rides)) if rides else ()
        out.setdefault(key, (first["start"], legs[-1]["end"], legs))
    return sorted(out.values(), key=lambda r: (any("line" in x for x in r[2]), r[0], r[1]))[:MOST]


def steps(legs, name, styles):
    rows = []
    for i, x in enumerate(legs):
        here, to = t.clean(x["here"], 40), t.clean(x["to"], 40)
        if "line" in x:
            state = "P" if x["late"] is None else f'L{x["late"]}'
            rows.append("\t".join(("V", x["line"], ",".join(styles.get(x["line"]) or ()), clock(x["start"]), state, here,
                                   t.clean(x["track"], 12), t.clean(x["head"], 40), clock(x["end"]), to)))
            continue
        minutes = round((x["end"]-x["start"]).total_seconds()/60)
        if i == len(legs)-1:
            text = "Fußweg nach Hause"
        elif to in (here, name) and i == 0:
            text = "Zum Steig an dieser Haltestelle"
        else:
            text = "Umsteigen" if to == here else "Fußweg bis "+to
        if minutes > 0:
            rows.append(f"W\t{minutes}\t{text}")
    return rows


def clock(when):
    return f"{when.astimezone(BERLIN):%H:%M}"


def command(dev, text):
    """Phone view. R, clock, stop, source, then per connection C, departure, minutes, arrival, duration and its steps."""
    stop = favorites.resolve(dev, text[5:])
    if not stop:
        return favorites.STALE
    home = address()
    if not home:
        return MISSING
    name = t.clean(stop["name"], 40)
    try:
        trips = hvv.route(stop["station"], home) if "station" in stop else transitous(stop, home)
    except Exception as error:
        print("Nach Hause:", type(error).__name__, flush=True)
        return "E\tVerbindungen gerade nicht erreichbar."
    now = datetime.now(timezone.utc)
    trips = tidy(trips, name, now)
    if not trips:
        return "E\tKeine Verbindung nach Hause gefunden."
    styles = linestyle.styles({x["line"]: x["look"] for _, _, legs in trips for x in legs if "line" in x})
    out = [f'R\t{clock(now)}\t{name}\t{"hvv.de" if "station" in stop else "transitous.org"}']
    size = len(out[0].encode())
    for start, end, legs in trips:
        wait = max(0, int((start-now).total_seconds()//60))
        block = "\n".join([f"C\t{clock(start)}\t{wait}\t{clock(end)}\t{round((end-start).total_seconds()/60)}", *steps(legs, name, styles)])
        size += len(block.encode())+1
        if size > 4500:
            break
        out.append(block)
    return "\n".join(out)
