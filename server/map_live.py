"""Single map tiles, places and shops on demand, for the parts a phone has no offline map of."""
import io
import math
import re
import threading
import time
from collections import OrderedDict
from concurrent.futures import ThreadPoolExecutor

from PIL import Image

from . import map_build as build, map_draw as draw, map_places, map_trails

LIMIT = 32775
REACH, FRESH = 4, 43200  # Shops: kilometres around the point, seconds in memory.
WAITS = (3, 10, 10, 15)
TRAIL_WAITS = (2, 5, 8)
BRIEF = 60  # Seconds until pictures without complete routes are drawn again.
drawing, pending = ThreadPoolExecutor(1), {}
guard = threading.Lock()
source = {"pattern": "", "until": 0}
layers, pictures, jobs, cells = OrderedDict(), OrderedDict(), OrderedDict(), OrderedDict()
brief = {}  # Pictures without complete routes and when they were drawn.


def palette(*more):
    """The same few colours for every tile: smaller, and neighbours match."""
    colours = [draw.LAND, draw.WATER, draw.PARK, draw.BUILDING, (255, 255, 255), *(draw.GREEN[k] for k in ("wood", "grass", "farmland", "sand")),
               *(draw.USE[k] for k in ("residential", "industrial", "retail", "school")), *(c for k in ("motorway", "trunk", "primary", "secondary") for c in draw.ROADS[k][:2]),
               (175, 170, 162), (205, 200, 195), (120, 120, 128), (85, 85, 92), (45, 45, 60), (30, 70, 160), (110, 70, 40), (40, 90, 180), (190, 40, 40), (90, 140, 200), (165, 130, 95), *more]
    image = Image.new("P", (1, 1))
    image.putpalette([v for c in colours for v in c])
    return image


PALETTES = palette(), palette(*draw.TRAILS, *(c for pair in draw.QUIET.values() for c in pair), draw.PATH, draw.SIGHT, draw.SHELTER, draw.TRACK, *draw.INKS.values())


def png(image, hike):
    out = io.BytesIO()
    image.quantize(palette=PALETTES[hike], dither=Image.Dither.NONE).save(out, "PNG", optimize=True)
    return out.getvalue()


def keep(store, key, value, most):
    store[key] = value
    store.move_to_end(key)
    while len(store) > most:
        store.popitem(last=False)


def load(keys):
    """Missing source tiles, a few at the same time."""
    if source["until"] < time.monotonic():
        source.update(pattern=build.release(), until=time.monotonic()+86400)
        layers.clear()
    missing = [k for k in keys if k not in layers]

    def one(key):
        try:
            return build.http(source["pattern"].format(z=key[0], x=key[1], y=key[2]), 3_000_000)
        except OSError as error:
            if getattr(error, "code", 0) == 404:
                return b""
            raise
    with ThreadPoolExecutor(build.PARALLEL) as pool:
        for key, data in zip(missing, pool.map(one, missing)):
            keep(layers, key, draw.decode(build.inflate(data), draw.LIVE) if data else {}, 12)


def fit(labels, left, top, side):
    """Neighbours are drawn on their own, so every text has to end inside this square."""
    for order, x, y, text, size, bold, colour, angle, mark in labels:
        half, high = draw.width(text, size, bold)/2+4, size+3
        dot = mark is not None and not isinstance(mark, str)
        if mark == "street":
            a = math.radians(angle)
            wide, tall = abs(math.cos(a))*half+abs(math.sin(a))*high, abs(math.sin(a))*half+abs(math.cos(a))*high
            if not (left+wide <= x <= left+side-wide and top+tall <= y <= top+side-tall):
                continue
        elif 2*half < side:
            x = min(max(x, left+half), left+side-half)
            y = min(max(y, top+(4 if dot else high)), top+side-(2*high+6 if dot else high))
        yield order, x, y, text, size, bold, colour, angle, mark


def routes(zoom, column, row):
    """Complete routes around a square of 2 x 2 tiles, or None. Always asks for a whole tile of zoom 12."""
    shift = zoom-13
    cell = column >> shift, row >> shift
    known = cells.get(cell)
    if known and time.monotonic() < known[0]:
        return known[1]
    size = 2**24//2**12
    (north, west), (south, east) = coordinates(cell[0]*size, cell[1]*size), coordinates((cell[0]+1)*size, (cell[1]+1)*size)
    try:
        found = map_trails.collect([(south, west, north, east)], build.build_opener(build.NoRedirect), build.AGENT, waits=TRAIL_WAITS)
    except (OSError, ValueError) as error:
        print("Wanderrouten online:", type(error).__name__, getattr(error, "code", ""), flush=True)
        found = None
    keep(cells, cell, (time.monotonic()+(BRIEF if found is None else FRESH), found), 12)
    return found


def square(hike, zoom, column, row):
    """Draws 2 x 2 tiles at once and keeps them."""
    side = 2*draw.TILE
    left, top = column*side, row*side
    first = min(zoom, draw.SOURCE_ZOOM)
    scale = 2**(zoom-first)
    size = draw.TILE*scale
    last = 2**first
    keys = [(first, x, y) for y in range(top//size, (top+side-1)//size+1) for x in range(left//size, (left+side-1)//size+1) if x < last and y < last]
    load(keys)
    parts = [(layers[k], scale, k[1]*size, k[2]*size) for k in keys]
    labels = [w for found, s, x, y in parts for w in draw.wishes(found, zoom, s, x, y, hike) if left <= w[1] < left+side and top <= w[2] < top+side]
    style, partial = None, False
    if hike:
        marked = routes(zoom, column, row) if zoom >= 13 else None
        partial = zoom >= 13 and marked is None
        style = (scale, [t for (found, *_), k in zip(parts, keys) for t in draw.trails(found, k[1]*draw.TILE, k[2]*draw.TILE)]) if marked is None else (2.0**(zoom-draw.SOURCE_ZOOM), marked)
        labels += [w for w in draw.trail_wishes(style[1], zoom, style[0]) if left <= w[1] < left+side and top <= w[2] < top+side]
    image = draw.picture(zoom, left, top, side, parts, draw.place(fit(labels, left, top, side)), style)
    for j in (0, 1):
        for i in (0, 1):
            data = png(image.crop((i*256, j*256, i*256+256, j*256+256)), hike)
            key = hike, zoom, 2*column+i, 2*row+j
            keep(pictures, key, data, 240)
            if partial:
                brief[key] = time.monotonic()
            else:
                brief.pop(key, None)


def begin(key):
    """Drawing goes on in the background, so nothing else has to wait for it."""
    with guard:
        if key not in pending:
            pending[key] = drawing.submit(square, *key)
        return pending[key]


def tiles(zoom, wanted, hike=False):
    """The ready ones of the wanted tiles, as many as fit: position in the list, length, picture. WAIT if none is ready."""
    if not build.LOW <= zoom <= 17 or not all(0 <= v < 2**zoom for key in wanted for v in key):
        return "E\tKartenteil nicht vorhanden"
    for key in [k for k, drawn in list(brief.items()) if time.monotonic()-drawn > BRIEF]:
        brief.pop(key, None)
        pictures.pop(key, None)
    # LIT: some routes may be missing. The phone shows these, but does not keep them.
    out = bytearray(b"LIV")
    missing = {(hike, zoom, x//2, y//2): None for x, y in wanted if (hike, zoom, x, y) not in pictures}
    work = [(key, begin(key)) for key in missing]
    if work and len(missing) == len({(x//2, y//2) for x, y in wanted}):
        try:
            work[0][1].result(2.5)
        except Exception:
            pass  # Not ready yet, or reported below.
    for key, job in work:
        if job.done():
            with guard:
                pending.pop(key, None)
            error = job.exception()
            if error:
                print("Karte online:", type(error).__name__, getattr(error, "code", ""), flush=True)
                return "E\tDer Kartendienst antwortet gerade nicht"
    for i, (x, y) in enumerate(wanted):
        data = pictures.get((hike, zoom, x, y))
        if data and len(out)+len(data)+5 <= LIMIT:
            out += bytes([i])+len(data).to_bytes(4, "big")+data
            if (hike, zoom, x, y) in brief:
                out[:3] = b"LIT"
    return bytes(out) if len(out) > 3 else "WAIT"


# ---- shops

def coordinates(x, y):
    n = 2**24
    return math.degrees(math.atan(math.sinh(math.pi*(1-2*y/n)))), x/n*360-180


def gather(key, job):
    try:
        rows, region = map_places.collect(key[0]*.02, key[1]*.03, REACH, build.build_opener(build.NoRedirect), build.AGENT, lambda part: None, WAITS)
        job.update(lines=map_places.sort(rows), region=region, state="ready")
    except (OSError, ValueError) as error:
        print("Läden online:", type(error).__name__, getattr(error, "code", ""), flush=True)
        job["state"] = "error"


def shops(group, x, y, text):
    lat, lon = coordinates(x, y)
    if abs(lat) > 80:
        return "E\tHier gibt es keine Läden"
    key = round(lat/.02), round(lon/.03)
    with guard:
        job = jobs.get(key)
        if not job or job["state"] == "ready" and time.monotonic()-job["time"] > FRESH:
            job = dict(state="wait", time=time.monotonic())
            keep(jobs, key, job, 6)
            threading.Thread(target=gather, args=(key, job), daemon=True).start()
        elif job["state"] == "error":
            del jobs[key]
            return "E\tDer Ladendienst ist gerade überlastet. Bitte gleich noch einmal versuchen."
    if job["state"] != "ready":
        return "WAIT"
    wish, near = fold(text), []
    for name, lines in job["lines"].items():
        if group not in ("0", name):
            continue
        for line in lines:
            f = line.rstrip("\n").split("\t")
            if not wish or wish in fold(f[3]) or wish in fold(f[7]):
                near.append(((int(f[1])-x)**2+(int(f[2])-y)**2, line))
    chosen, size = {}, 0
    for _, line in sorted(near)[:100]:
        size += len(line.encode())
        if size > 24000:
            break
        chosen.setdefault(line[0], []).append(line)
    return map_places.pack(chosen, job["region"])


def fold(text):
    return " ".join(text.casefold().replace(".", "").replace("-", " ").split())


# ---- phone

def command(text):
    """Answer to one request, or None if it is not one of these."""
    part = re.fullmatch(r"map live (W )?([0-9]{2})((?: [0-9]{1,6} [0-9]{1,6}){1,6})", text)
    if part:
        n = list(map(int, part[3].split()))
        return tiles(int(part[2]), list(zip(n[::2], n[1::2])), bool(part[1]))
    part = re.fullmatch(r"map shops ([0A-Z]) ([0-9]{1,8}) ([0-9]{1,8})(?: (.{1,60}))?", text)
    if part and max(int(part[2]), int(part[3])) < 2**24:
        return shops(part[1], int(part[2]), int(part[3]), part[4] or "")
    if text == "map home":
        from . import maps, weather
        rows = weather.spots() or maps.rows()
        lat, lon = (rows[0]["lat"], rows[0]["lon"]) if rows else (51.16, 10.45)
        return "{}\t{}".format(*(int(v) for v in draw.position(lat, lon, 16)))
    part = re.fullmatch(r"map find (.{2,60})", text)
    if part:
        from . import maps
        lines = []
        for name, more, lat, lon in maps.find(part[1]):
            x, y = (int(v) for v in draw.position(lat, lon, 16))
            lines.append(f"{name}{', '+more if more and len(name)+len(more) < 40 else ''}\t{x}\t{y}\n")
        return "F\n"+"".join(lines)
    return None
