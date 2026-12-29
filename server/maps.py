"""Offline maps for the phone: areas chosen in the dashboard, drawn here, fetched in sealed parts."""
import math
import os
import re
import secrets
import sqlite3
import struct
import subprocess
import sys
import threading
import zipfile
from contextlib import closing
from html import escape
from pathlib import Path
from urllib.parse import parse_qs

from fastapi import APIRouter, Request, Response
from fastapi.responses import RedirectResponse
from starlette.concurrency import run_in_threadpool

from .layout import confirm, page, pill
from .map_build import ENTRY

MAX_MAPS = 8
RADIUS = (3, 5, 10, 15)
FINE = 10  # Largest radius with the closest zoom step.
PART = 32775
csrf = secrets.token_hex(24)
lock = threading.Lock()
worker = None
COLUMNS = ("name", "lat", "lon", "radius", "fine", "state", "note", "percent", "source", "version", "bytes", "built", "listing", "preview", "shops", "hike")


def database():
    db = sqlite3.connect(os.getenv("RH_DB", "retrohub.sqlite"), timeout=20)
    db.row_factory = sqlite3.Row
    db.execute("""CREATE TABLE IF NOT EXISTS maps(id TEXT PRIMARY KEY, name TEXT, lat REAL, lon REAL, radius INTEGER, fine INTEGER,
        state TEXT, note TEXT DEFAULT '', percent INTEGER DEFAULT 0, source TEXT DEFAULT '', version TEXT DEFAULT '',
        bytes INTEGER DEFAULT 0, built TEXT DEFAULT '', listing BLOB, preview BLOB, shops INTEGER, hike INTEGER NOT NULL DEFAULT 0)""")
    there = {r[1] for r in db.execute("PRAGMA table_info(maps)")}
    for name, kind in (("shops", "INTEGER"), ("hike", "INTEGER NOT NULL DEFAULT 0")):  # Added in 0.14.0 and 0.16.0
        if name not in there:
            db.execute(f"ALTER TABLE maps ADD COLUMN {name} {kind}")
    return db


def folder():
    place = Path(os.getenv("RH_DB", "retrohub.sqlite")).resolve().parent/"maps"
    place.mkdir(exist_ok=True)
    return place


def path(key, version):
    return folder()/f"{key}-{version}.pack"


def rows():
    with closing(database()) as db:
        return db.execute("SELECT id,name,lat,lon,radius,fine,state,note,percent,version,bytes,built,shops,hike,source FROM maps ORDER BY rowid").fetchall()


def get(key):
    with closing(database()) as db:
        return db.execute("SELECT * FROM maps WHERE id=?", (key,)).fetchone()


def change(key, **values):
    if not set(values) <= set(COLUMNS):
        raise ValueError()
    with closing(database()) as db, db:
        return db.execute(f"UPDATE maps SET {','.join(k+'=?' for k in values)} WHERE id=?", (*values.values(), key)).rowcount == 1


def tidy():
    """Removes packs that no map uses. Only files with our own name pattern."""
    used = {f'{r["id"]}-{r["version"]}.pack' for r in rows()}
    for file in folder().iterdir():
        if re.fullmatch("[0-9a-f]{12}-[0-9a-f]{8}\\.pack", file.name) and file.name not in used:
            file.unlink(missing_ok=True)


def waiting():
    return next((r["id"] for r in rows() if r["state"] in ("wait", "build")), None)


def draw_all():
    """One map after the other, each in its own process, so the server stays quick."""
    global worker
    while True:
        with lock:
            key = waiting()
            if not key:
                worker = None
                return
        change(key, state="build", percent=0, note="")
        try:
            subprocess.run([sys.executable, "-m", "server.map_build", key], cwd=Path(__file__).parent.parent, timeout=5400)
        except (OSError, subprocess.SubprocessError):
            pass
        row = get(key)
        if row and row["state"] == "build":
            change(key, state="error", note="Das Zeichnen wurde abgebrochen, vielleicht fehlte Speicher. Bitte einen kleineren Umkreis versuchen.")


def start():
    """Also picks up work that a restart interrupted."""
    global worker
    with lock:
        if worker is None and waiting():
            worker = threading.Thread(target=draw_all, daemon=True)
            worker.start()


def drawn(row):
    """Hiking style? The finished pack counts, not a type that is still being drawn."""
    return row["source"].startswith("W") if row["version"] else bool(row["hike"])


# ---- phone

def command(text):
    start()
    if text == "map":
        lines = [f'{r["id"]}\t{r["name"]}\t{"ready" if r["version"] else r["state"]}\t{r["version"]}\t{r["bytes"]}'+("\tW" if drawn(r) else "") for r in rows()]
        return "\n".join(["K", *lines])
    from . import map_live
    live = map_live.command(text)
    if live is not None:
        return live
    listed = re.fullmatch("map list ([0-9a-f]{12})", text)
    if listed:
        row = get(listed[1])
        if not row or not row["version"]:
            return "E\tKarte nicht verfügbar"
        x, y = position(row)
        name = row["name"].encode()
        return b"KAR"+row["version"].encode()+struct.pack(">IIHIH", x, y, row["radius"], micrometres(row["lat"]), len(name))+name+row["listing"]
    part = re.fullmatch("map next ([0-9a-f]{12}) ([0-9a-f]{8}) ([0-9]{1,5}) ([0-9]{1,8})", text)
    if not part:
        return "E\tUnbekannte Kartenanfrage"
    return parts(part[1], part[2], int(part[3]), int(part[4]))


def micrometres(lat):
    """Ground size of one pixel at zoom 16."""
    return int(40075016.686*math.cos(math.radians(lat))/2**24*1_000_000)


def position(row):
    from .map_draw import position as pixels
    return (int(v) for v in pixels(row["lat"], row["lon"], 16))


def parts(key, version, number, offset):
    """Rest of one block and as many following ones as fit. Record: number, offset, length, bytes."""
    row = get(key)
    if not row or row["version"] != version:
        return "E\tDie Karte wurde gerade erneuert. Bitte noch einmal laden."
    sizes = [entry[4] for entry in ENTRY.iter_unpack(row["listing"])]
    if number >= len(sizes) or offset >= sizes[number]:
        return "E\tKartenteil nicht vorhanden"
    out = bytearray(b"MAP")
    try:
        with open(path(key, version), "rb") as pack:
            pack.seek(sum(sizes[:number])+offset)
            while number < len(sizes):
                rest = sizes[number]-offset
                count = min(rest, PART-len(out)-8)
                # A following block only comes along when it fits completely.
                if count <= 0 or len(out) > 3 and count < rest:
                    break
                out += struct.pack(">HIH", number, offset, count)+pack.read(count)
                number, offset = number+1, 0
                if count < rest:
                    break
    except OSError:
        return "E\tKarte bitte im Dashboard neu erstellen"
    return bytes(out)


# ---- dashboard

def find(term):
    """Postal code, start of a place name or coordinates."""
    term = " ".join(term.split())[:60]
    point = re.fullmatch(r"(-?[0-9]{1,2}(?:\.[0-9]{1,12})?)[°NS]?[,; ]+(-?[0-9]{1,3}(?:\.[0-9]{1,12})?)[°EO]?", term)
    if point:
        lat, lon = float(point[1]), float(point[2])
        return [(f"{lat:.3f}, {lon:.3f}", "Koordinaten", lat, lon)] if abs(lat) <= 80 and abs(lon) <= 180 else []
    if len(term) < 3:
        return []
    out, start = {}, term.casefold()
    with zipfile.ZipFile(Path(__file__).with_name("DE.zip")) as archive, archive.open("DE.txt") as stream:
        for line in stream:
            r = line.decode().split("\t")
            if r[1] == term or r[2].casefold().startswith(start):
                out.setdefault((r[2], r[3], r[5]), (r[2], ", ".join(filter(None, (r[5], "PLZ "+r[1]))), float(r[9]), float(r[10])))
    return sorted(out.values(), key=lambda r: (r[0].casefold() != start, r[0], r[1]))[:12]


def add(fields):
    lat, lon, name = fields["place"].split(",", 2)
    lat, lon, radius = float(lat), float(lon), int(fields["radius"])
    name = "".join(c for c in fields.get("name", "").strip() or name if c.isprintable())[:40]
    fine, hike = fields.get("fine") == "1", fields.get("type") == "hike"
    if not (abs(lat) <= 80 and abs(lon) <= 180 and name) or radius not in RADIUS:
        raise ValueError()
    if fine and radius > FINE:
        return f"Die höchste Detailstufe gibt es bis {FINE} km Umkreis."
    with closing(database()) as db, db:
        db.execute("BEGIN IMMEDIATE")
        if db.execute("SELECT count(*) FROM maps").fetchone()[0] >= MAX_MAPS:
            return f"Höchstens {MAX_MAPS} Karten. Bitte zuerst eine entfernen."
        db.execute("INSERT INTO maps(id,name,lat,lon,radius,fine,hike,state) VALUES(?,?,?,?,?,?,?,'wait')",
                   (secrets.token_hex(6), name, lat, lon, radius, int(fine), int(hike)))
    return ""


def form(inner, **hidden):
    return '<form method="post" action="/maps">'+"".join(
        f'<input type="hidden" name="{k}" value="{escape(str(v))}">' for k, v in dict(hidden, csrf=csrf).items())+inner+"</form>"


def size(count):
    return f"{count/1_000_000:.1f} MB".replace(".", ",")


def render(message="", matches=None):
    start()
    current, body = rows(), ""
    if message:
        body += f'<p role="alert">{escape(message)}</p>'
    if matches:
        options = "".join(
            f'<label class="line"><input type="radio" name="place" required value="{escape(f"{lat},{lon},{name}")}"{" checked" if i == 0 else ""}>'
            f"<span>{escape(name)}<small>{escape(more)}</small></span></label>" for i, (name, more, lat, lon) in enumerate(matches))
        radius = "".join(f'<option value="{r}"{" selected" if r == 5 else ""}>{r} km Umkreis</option>' for r in RADIUS)
        body += "<main><h2>Neue Karte</h2>"+form(
            options+'<label for="name">Name auf dem Handy</label><input id="name" type="text" name="name" maxlength="40" placeholder="wie der Ort">'
            '<div class="row choose"><select name="type" aria-label="Kartentyp"><option value="">Kartentyp: Standard</option>'
            '<option value="hike">Kartentyp: Wandern</option></select>'
            f'<select name="radius" aria-label="Umkreis">{radius}</select>'
            '<select name="fine" aria-label="Detailstufe"><option value="0">Normal, kleinere Datei</option>'
            f'<option value="1">Sehr nah, bis {FINE} km</option></select></div>'
            '<button name="action" value="add">Karte erstellen</button> <a href="/maps">Abbrechen</a>')+"</main>"
    body += '<div class="grid">'
    busy = False
    for r in current:
        working = r["state"] in ("wait", "build")
        busy |= working
        state = (pill(f'Wird erstellt · {r["percent"]} %', "warn") if r["state"] == "build" else pill("Wartet", "warn") if working
                 else pill("Fehler", "warn") if r["state"] == "error" else pill("Bereit", "good"))
        facts = f'{"Wandern" if r["hike"] else "Standard"} · {r["radius"]} km Umkreis · {"sehr nah" if r["fine"] else "normal"}'
        if r["version"]:
            facts += f'<br>{size(r["bytes"])} · Stand {escape(r["built"])}<br>'
            facts += "Noch ohne Läden und Öffnungszeiten" if r["shops"] is None else f'{r["shops"]:,} Läden und Orte'.replace(",", ".")
        body += (f'<article><div class="top"><h2>{escape(r["name"])}</h2>{state}</div>'
                 +(f'<img class="map" src="/maps/preview/{r["id"]}/{r["version"]}" alt="Vorschau {escape(r["name"])}" width="512" height="340">' if r["version"] else "")
                 +f"<p>{facts}</p>"+(f'<p role="alert">{escape(r["note"])}</p>' if r["state"] == "error" else f'<p>{escape(r["note"])}</p>' if r["note"] else "")
                 +'<div class="row end">'+("" if working else form('<button class="secondary" name="action" value="refresh">Kartendaten erneuern</button>', id=r["id"])
                     +form(f'<button class="secondary" name="action" value="type">{"Zu Standard" if r["hike"] else "Zu Wandern"} wechseln</button>', id=r["id"], type="" if r["hike"] else "hike"))
                 +confirm("Entfernen", "Die Karte auf dem Server löschen? Auf dem Handy bleibt sie, bis du sie dort löschst.",
                          form('<button class="danger" name="action" value="remove">Jetzt entfernen</button>', id=r["id"]))+"</div></article>")
    body += "</div>"
    if not current and not matches:
        body += "<p>Noch keine Karte. Suche unten einen Ort, zum Beispiel deinen Wohnort oder ein Reiseziel.</p>"
    if len(current) < MAX_MAPS:
        body += "<article><h2>Karte hinzufügen</h2>"+form(
            '<label for="term">Postleitzahl, Ort oder Koordinaten</label><div class="row"><input id="term" type="text" name="term" required minlength="3" maxlength="60" '
            'placeholder="z. B. 20095 oder 48.8584, 2.2945"><button name="action" value="search">Suchen</button></div>'
            "<small>Orte in Deutschland per Name, die ganze Welt per Koordinaten.</small>")+"</article>"
    reply = page("/maps", "Karten", "Offline-Karten fürs W995. Am Handy „Karten“ öffnen und über WLAN oder Mobilfunk laden. Dabei können Datenkosten entstehen.", body,
        'Kartendaten: <a href="https://openfreemap.org/">OpenFreeMap</a> <a href="https://www.openmaptiles.org/">© OpenMapTiles</a> '
        'Data from <a href="https://www.openstreetmap.org/copyright">OpenStreetMap</a>. Läden und Wanderrouten über den <a href="https://overpass.private.coffee/">Overpass-Server von private.coffee</a>. Schrift DejaVu. Der Server ruft das gewählte Gebiet dort ab.')
    if busy and not matches:
        reply.headers["Refresh"] = "10"
    return reply


def handle(fields):
    if fields.get("csrf") != csrf:
        return Response(status_code=403)
    action, key = fields.get("action"), fields.get("id", "")
    try:
        if action == "search":
            found = find(fields.get("term", ""))
            return render("" if found else "Kein Ort gefunden. Bitte Schreibweise prüfen oder Koordinaten eingeben.", found)
        if action == "add":
            problem = add(fields)
            if problem:
                return render(problem)
        elif action == "refresh":
            if not change(key, state="wait", note=""):
                return render("Diese Karte gibt es nicht mehr.")
        elif action == "type":
            if not change(key, hike=int(fields.get("type") == "hike"), state="wait", note=""):
                return render("Diese Karte gibt es nicht mehr.")
        elif action == "remove":
            with closing(database()) as db, db:
                db.execute("DELETE FROM maps WHERE id=?", (key,))
            tidy()
        else:
            return Response(status_code=400)
    except (KeyError, ValueError):
        return render("Eingabe nicht verständlich. Bitte erneut suchen.")
    return RedirectResponse("/maps", status_code=303)


def routes(authorized):
    router = APIRouter()

    @router.get("/maps/preview/{key}/{version}")
    def preview(request: Request, key: str, version: str):
        if not authorized(request):
            return Response(status_code=403)
        row = get(key)
        return Response(row["preview"], media_type="image/png") if row and row["preview"] else Response(status_code=404)

    @router.api_route("/maps", methods=["GET", "POST"])
    async def maps(request: Request):
        if not authorized(request):
            return Response(status_code=403)
        if request.method == "GET":
            return await run_in_threadpool(render)
        if request.headers.get("content-type") != "application/x-www-form-urlencoded":
            return Response(status_code=415)
        fields = {k: v[0] for k, v in parse_qs((await request.body()).decode("ascii", "replace")).items()}
        return await run_in_threadpool(handle, fields)
    return router
