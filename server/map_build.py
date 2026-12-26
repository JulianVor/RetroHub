"""Fetches one area and draws its map pack. Runs as a process of its own: python -m server.map_build ID

A pack is a plain file. Its index lists blocks of 4 x 4 tiles, so the phone only fetches blocks that changed.
Block: 16 big-endian tile lengths of 4 bytes, then the PNG files. Index entry: zoom, column, row, hash, size."""
import hashlib
import json
import math
import os
import re
import struct
import sys
import tempfile
import time
import zlib
from collections import OrderedDict
from concurrent.futures import ThreadPoolExecutor
from urllib.request import HTTPRedirectHandler, Request, build_opener

from . import map_draw as draw, map_places, map_trails

SOURCE = "https://tiles.openfreemap.org/planet"
AGENT = "RetroHub/0.16 (self-hosted offline maps)"
# Terms of OpenFreeMap for offline areas: at most 3000 tiles, 50 MB and 4 parallel requests per download.
MAX_TILES, MAX_BYTES, PARALLEL = 3000, 50_000_000, 3
LOW, BLOCK = 10, 4
ENTRY = struct.Struct(">BHH4sI")


class Trouble(Exception):
    """Text for the dashboard."""


class NoRedirect(HTTPRedirectHandler):
    def redirect_request(self, *args):
        return None


def http(url, limit):
    with build_opener(NoRedirect).open(Request(url, headers={"User-Agent": AGENT, "Accept-Encoding": "gzip"}), timeout=20) as r:
        if r.status == 204:
            return b""
        data = r.read(limit+1)
        if len(data) > limit:
            raise ValueError("size")
        return data


def inflate(data):
    if data[:2] != b"\x1f\x8b":
        return data
    machine = zlib.decompressobj(31)
    out = machine.decompress(data, 16_000_000)
    if machine.unconsumed_tail:
        raise ValueError("size")
    return out


def release():
    """Address pattern of the current weekly data."""
    pattern = json.loads(inflate(http(SOURCE, 300_000)))["tiles"][0]
    if not re.fullmatch(r"https://tiles\.openfreemap\.org/planet/[\w-]+/\{z\}/\{x\}/\{y\}\.pbf", pattern):
        raise ValueError("source")
    return pattern


def area(lat, lon, radius, zoom):
    """First and last tile column and row around a point, radius in km."""
    x, y = draw.position(lat, lon, zoom)
    reach = radius*1000/(40075016.686*math.cos(math.radians(lat))/(draw.TILE*2**zoom))
    last = 2**zoom-1
    return tuple(max(0, min(last, int(v//draw.TILE))) for v in (x-reach, y-reach, x+reach, y+reach))


def needed(lat, lon, radius):
    out = []
    for zoom in range(LOW, draw.SOURCE_ZOOM+1):
        x0, y0, x1, y1 = area(lat, lon, radius, zoom)
        out += [(zoom, x, y) for y in range(y0, y1+1) for x in range(x0, x1+1)]
    return out


def fetch_all(pattern, tiles, folder, progress, kept=draw.KEPT):
    """Compressed tiles in one temporary file. Returns a reader."""
    store = tempfile.TemporaryFile(dir=folder)
    where, total = {}, 0

    def one(key):
        url = pattern.format(z=key[0], x=key[1], y=key[2])
        for wait in (1, 4, 0):
            try:
                return http(url, 3_000_000)
            except (OSError, ValueError) as error:
                if getattr(error, "code", 0) == 404:
                    return b""
                if not wait:
                    raise
                time.sleep(wait)
    with ThreadPoolExecutor(PARALLEL) as pool:
        # Small groups, so that a stop takes effect quickly.
        for at in range(0, len(tiles), 60):
            group = tiles[at:at+60]
            for key, data in zip(group, pool.map(one, group)):
                total += len(data)
                if total > MAX_BYTES:
                    raise Trouble("Die Kartendaten sind zu groß. Bitte einen kleineren Umkreis wählen.")
                where[key] = store.tell(), len(data)
                store.write(data)
            progress((at+len(group))/len(tiles))
    recent = OrderedDict()

    def read(key):
        if key in recent:
            recent.move_to_end(key)
            return recent[key]
        if key not in where:
            return {}
        store.seek(where[key][0])
        data = store.read(where[key][1])
        recent[key] = layers = draw.decode(inflate(data), kept) if data else {}
        while len(recent) > 16:
            recent.popitem(last=False)
        return layers
    return read, store


def names(found):
    """Search list, one line per street or place and neighbourhood."""
    seen, out = {}, []
    for text, x, y in sorted(set(found)):
        near = seen.setdefault(text, [])
        # About one kilometre: long streets appear once, streets of the same name in other towns stay.
        if any(abs(x-a) < 700 and abs(y-b) < 700 for a, b in near):
            continue
        near.append((x, y))
        out.append(f"{text}\t{x}\t{y}\n")
    out.sort(key=lambda line: line.casefold())
    return "".join(out).encode()


def searchable(layers, ox, oy):
    f = 2**(16-draw.SOURCE_ZOOM)
    # Only hiking maps have this layer.
    for _, p, parts in layers.get("mountain_peak", ()):
        text = draw.title(p)
        if text and len(text) <= 60 and text.isprintable() and parts and p.get("class") in ("peak", "volcano", "saddle"):
            x, y = parts[0][:2]
            if 0 <= x < draw.TILE and 0 <= y < draw.TILE:
                yield text, int((ox+x)*f), int((oy+y)*f)
    for name in ("place", "transportation_name", "poi"):
        for _, p, parts in layers.get(name, ()):
            text = draw.title(p)
            if not text or len(text) > 60 or not parts or not text.isprintable():
                continue
            if name == "poi" and p.get("class") not in ("railway", "hospital") and int(p.get("rank") or 99) > 8:
                continue
            if name == "transportation_name" and p.get("class") in ("motorway", "ferry", "rail"):
                continue
            x, y = draw.middle(parts)
            if 0 <= x < draw.TILE and 0 <= y < draw.TILE:
                yield text, int((ox+x)*f), int((oy+y)*f)


def routes_found(marked, x, y):
    """Every marked route once, at its point closest to the middle of the map."""
    best, f = {}, 2**(16-draw.SOURCE_ZOOM)
    for _, names, points in marked:
        a, b = min(zip(points[::2], points[1::2]), key=lambda q: (q[0]-x)**2+(q[1]-y)**2)
        far = (a-x)**2+(b-y)**2
        for _, ref, name, _ in names:
            text = name or ref
            if 1 < len(text) <= 60 and text.isprintable() and (text not in best or far < best[text][0]):
                best[text] = far, int(a*f), int(b*f)
    return [(text, a, b) for text, (_, a, b) in best.items()]


def places(place, old, progress):
    """Shops as (data, count, note). Without an answer the former ones stay."""
    try:
        data, count = map_places.fetch(place["lat"], place["lon"], place["radius"], build_opener(NoRedirect), AGENT, progress)
        return data, count, ""
    except (OSError, ValueError) as error:
        print("Läden:", type(error).__name__, getattr(error, "code", ""), flush=True)
        kept = old.get((0, 1, 0), b"")
        return kept, place["shops"] if kept else None, ("Läden sind vom letzten Stand" if kept else "Noch ohne Läden")+", der Dienst war überlastet. Bitte später noch einmal „Kartendaten erneuern“."


def former(place):
    """Blocks of the present pack by zoom, column and row."""
    from . import maps
    out, file = {}, maps.path(place["id"], place["version"])
    if place["version"] and file.exists():
        with open(file, "rb") as pack:
            for zoom, x, y, _, size in ENTRY.iter_unpack(place["listing"]):
                out[zoom, x, y] = pack.read(size)
    return out


def around(read, zoom, left, top, side):
    """Source tiles that touch a square."""
    source = min(zoom, draw.SOURCE_ZOOM)
    scale = 2**(zoom-source)
    size = draw.TILE*scale
    out = []
    for y in range(int((top-16)//size), int((top+side+16)//size)+1):
        for x in range(int((left-16)//size), int((left+side+16)//size)+1):
            layers = read((source, x, y))
            if layers:
                out.append((layers, scale, x*size, y*size))
    return out


def entry(zoom, x, y, data):
    return ENTRY.pack(zoom, x, y, hashlib.sha256(data).digest()[:4], len(data))


def build(place, pack, progress, read, keys, shops, marked=()):
    """Writes the pack and returns index, preview picture."""
    lat, lon, radius, high = place["lat"], place["lon"], place["radius"], 16 if place["fine"] else 15
    zooms = range(LOW, high+1)
    wishes, found = {z: [] for z in zooms}, []
    hike = bool(place["hike"])
    for key in keys:
        layers = read(key)
        for zoom in zooms:
            if min(zoom, draw.SOURCE_ZOOM) == key[0]:
                scale = 2**(zoom-key[0])
                size = draw.TILE*scale
                wishes[zoom] += draw.wishes(layers, zoom, scale, key[1]*size, key[2]*size, hike)
        if key[0] == draw.SOURCE_ZOOM:
            found += searchable(layers, key[1]*draw.TILE, key[2]*draw.TILE)
    if hike:
        found += routes_found(marked, *draw.position(lat, lon, draw.SOURCE_ZOOM))
        for zoom in zooms:
            wishes[zoom] += draw.trail_wishes(marked, zoom, 2.0**(zoom-draw.SOURCE_ZOOM))
    index = []

    def add(zoom, x, y, data):
        pack.write(data)
        index.append(entry(zoom, x, y, data))
    add(0, 0, 0, names(found) or b"\n")
    if shops:
        add(0, 1, 0, shops)
    ranges = {z: area(lat, lon, radius, z) for z in zooms}
    whole = sum((r[2]-r[0]+1)*(r[3]-r[1]+1) for r in ranges.values())
    done = 0
    # The preview shows as much as possible without leaving the area.
    show = min([z for z in range(LOW, 15) if 2*radius*1000/(40075016.686*math.cos(math.radians(lat))/(draw.TILE*2**z)) >= 512] or [14])
    preview = b""
    for zoom in zooms:
        style = (2.0**(zoom-draw.SOURCE_ZOOM), marked) if hike else None
        labels = draw.place(wishes.pop(zoom))
        if zoom == show:
            x, y = (int(v)-256 for v in draw.position(lat, lon, zoom))
            preview = draw.png(draw.picture(zoom, x, y, 512, around(read, zoom, x, y, 512), labels, style).crop((0, 86, 512, 426)), 64)
        x0, y0, x1, y1 = ranges[zoom]
        for by in range(y0//BLOCK, y1//BLOCK+1):
            for bx in range(x0//BLOCK, x1//BLOCK+1):
                tiles = [b""]*BLOCK**2
                for ty in range(by*BLOCK, (by+1)*BLOCK, 2):
                    for tx in range(bx*BLOCK, (bx+1)*BLOCK, 2):
                        inside = [(i, j) for j in (0, 1) for i in (0, 1) if x0 <= tx+i <= x1 and y0 <= ty+j <= y1]
                        if not inside:
                            continue
                        left, top = tx*draw.TILE, ty*draw.TILE
                        image = draw.picture(zoom, left, top, 512, around(read, zoom, left, top, 512), labels, style)
                        for i, j in inside:
                            tiles[(ty+j-by*BLOCK)*BLOCK+tx+i-bx*BLOCK] = draw.png(image.crop((i*256, j*256, i*256+256, j*256+256)))
                        done += len(inside)
                        progress(done/whole)
                add(zoom, bx, by, struct.pack(f">{BLOCK**2}I", *map(len, tiles))+b"".join(tiles))
    return b"".join(index), preview


def run(key):
    from . import maps
    place = maps.get(key)
    if not place:
        return
    folder = maps.folder()
    last = [-1]

    def report(value):
        if int(value) != last[0]:
            last[0] = int(value)
            if not maps.change(key, percent=last[0]):
                raise SystemExit  # Removed in the dashboard.
    path = folder/f"{key}.new"

    def finish(index, size, **more):
        version = hashlib.sha256(index).hexdigest()[:8]
        os.replace(path, maps.path(key, version))
        if maps.change(key, state="ready", version=version, bytes=size, listing=index, built=time.strftime("%d.%m.%Y"), percent=100, **more):
            maps.tidy()
    try:
        pattern = release()
        source = f"W{draw.HIKE_VERSION} {pattern}" if place["hike"] else f"{draw.STYLE_VERSION} {pattern}"
        old = former(place)
        if source == place["source"] and old:
            # Same map data. Only the shops are new.
            shops, count, note = places(place, old, lambda part: report(part*95))
            old = {k: v for k, v in old.items() if k != (0, 1, 0)}
            order = [(0, 0, 0), *([(0, 1, 0)] if shops else []), *(k for k in old if k[0])]
            old[0, 1, 0] = shops
            with open(path, "wb") as pack:
                for k in order:
                    pack.write(old[k])
            index = b"".join(entry(*k, old[k]) for k in order)
            finish(index, path.stat().st_size, note=note, shops=count)
            return
        shops, count, note = places(place, old, lambda part: report(part*10))
        old = None
        keys = needed(place["lat"], place["lon"], place["radius"])
        if len(keys) > MAX_TILES:
            raise Trouble("Das Gebiet ist zu groß. Bitte einen kleineren Umkreis wählen.")
        marked = ()
        if place["hike"]:
            try:
                marked = map_trails.collect(map_places.boxes(place["lat"], place["lon"], place["radius"]), build_opener(NoRedirect), AGENT)
            except (OSError, ValueError) as error:
                print("Wanderrouten:", type(error).__name__, getattr(error, "code", ""), flush=True)
                raise Trouble("Der Dienst für Wanderrouten ist gerade überlastet. Bitte später „Kartendaten erneuern“."+(" Die bisherige Karte bleibt nutzbar." if place["version"] else ""))
        read, store = fetch_all(pattern, keys, folder, lambda part: report(10+part*25), draw.HIKE if place["hike"] else draw.KEPT)
        with store, open(path, "wb") as pack:
            index, preview = build(place, pack, lambda part: report(35+part*64), read, keys, shops, marked)
            size = pack.tell()
        finish(index, size, note=note, shops=count, source=source, preview=preview)
    except Trouble as error:
        maps.change(key, state="error", note=str(error))
    except Exception as error:
        print("Karten:", type(error).__name__, getattr(error, "code", ""), flush=True)
        maps.change(key, state="error", note="Die Karte konnte nicht erstellt werden. Bitte später erneut versuchen.")
    finally:
        path.unlink(missing_ok=True)


if __name__ == "__main__":
    if hasattr(os, "nice"):
        os.nice(10)
    run(sys.argv[1])
