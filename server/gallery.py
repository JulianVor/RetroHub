"""One overview of the photos on the phone and those RetroHub itself has uploaded. The server shrinks them, so mobile data is enough.

Google shows an app only its own uploads. Nothing is written to disk.
"""
import hashlib
import re
import time
from collections import OrderedDict
from concurrent.futures import ThreadPoolExecutor
from datetime import datetime
from io import BytesIO
from urllib.error import HTTPError
from urllib.parse import urlsplit
from urllib.request import build_opener

from google.auth.exceptions import RefreshError, TransportError
from PIL import Image, ImageOps

from planner.google import BERLIN
from . import photos
from .weather import NoRedirect

STALE = "E\tBitte Fotos neu laden."
FRESH, URLS = 600, 3000  # Seconds until the list is read again. Google's picture addresses work for an hour.
PAGES, COLUMNS, LARGEST, KEPT = 50, 3, 26000, 8
MOST, REPLY = 5000, 30000  # Photos on the phone, bytes per part of the merged list.
BACK, EMPTY = (13, 21, 40), (40, 52, 80)
lister = ThreadPoolExecutor(max_workers=1, thread_name_prefix="retrohub-gallery")
pool = ThreadPoolExecutor(max_workers=6, thread_name_prefix="retrohub-picture")


def date(seconds):
    return f"{datetime.fromtimestamp(seconds, BERLIN):%d.%m.%Y}" if seconds else ""


def entry(x):
    data = x.get("mediaMetadata", {})
    try:
        when = datetime.fromisoformat(str(data.get("creationTime") or "")).timestamp()
    except ValueError:
        when = 0
    return dict(id=x["id"], url=x["baseUrl"], stamp=time.monotonic(), taken=when, day=date(when), name=str(x.get("filename") or ""),
                width=int(data.get("width") or 0), height=int(data.get("height") or 0))


def read(session):
    """All own uploads, newest first."""
    found, params = [], dict(pageSize=100)
    for _ in range(PAGES):
        with session.get(photos.API+"mediaItems", params=params, timeout=(5, 20)) as reply:
            photos.check(reply, "Ansehen")
            data = reply.json()
        found += [entry(x) for x in data.get("mediaItems", []) if x.get("baseUrl") and x.get("mimeType", "").startswith("image/")]
        if not data.get("nextPageToken"):
            break
        params["pageToken"] = data["nextPageToken"]
    return sorted(found, key=lambda x: x["taken"], reverse=True)


def trouble(error):
    if isinstance(error, photos.Trouble):
        return "E\t"+str(error)
    if isinstance(error, RefreshError):
        return "E\tGoogle-Anmeldung abgelaufen. Fotos im Dashboard trennen und neu verbinden."
    if isinstance(error, HTTPError) and error.code in (403, 404, 410):
        return "E\tFoto ist bei Google nicht mehr vorhanden."
    if isinstance(error, (OSError, TransportError)):
        return "E\tGoogle Fotos ist gerade nicht erreichbar."
    return "E\tFoto konnte nicht geladen werden."


def fill(view, connect):
    """Runs beside the phone requests, because a long list takes a while."""
    try:
        items = read(connect())
        # The same photos keep their token, so the phone can go on with a list it has stored.
        name = hashlib.sha256("\n".join([view["who"], *(x["id"] for x in items)]).encode()).hexdigest()[:8]
        view.update(items=items, token=name)
        view.pop("mixed", None)
    except Exception as error:
        view["error"] = trouble(error)
    view["stamp"] = time.monotonic()


def renew(items, session):
    """New addresses for items whose old ones run out."""
    old = {x["id"]: x for x in items if time.monotonic()-x["stamp"] > URLS}
    if old:
        with session.get(photos.API+"mediaItems:batchGet", params=dict(mediaItemIds=list(old)), timeout=(5, 20)) as reply:
            photos.check(reply, "Ansehen")
            for row in reply.json().get("mediaItemResults", []):
                item = row.get("mediaItem", {})
                if item.get("id") in old and item.get("baseUrl"):
                    old[item["id"]].update(url=item["baseUrl"], stamp=time.monotonic())


def download(url):
    parts = urlsplit(url)
    if parts.scheme != "https" or not (parts.hostname or "").endswith(".googleusercontent.com"):
        raise ValueError()
    with build_opener(NoRedirect).open(url, timeout=8) as r:
        data = r.read(4_000_001)
    if len(data) > 4_000_000:
        raise ValueError()
    return data


def decode(data):
    with Image.open(BytesIO(data), formats=("JPEG", "PNG", "WEBP")) as im:
        if im.width*im.height > 2_500_000:
            raise ValueError()
        return ImageOps.exif_transpose(im).convert("RGB")


def pack(im):
    """Plain JPEG without metadata, small enough for one reply."""
    for quality in (72, 60, 45, 30, 15):
        out = BytesIO()
        im.save(out, "JPEG", quality=quality, optimize=True)
        if out.tell() <= LARGEST:
            break
    return out.getvalue()


def sheet(part, session, tile):
    """One picture with several previews. In front of it date and size of each photo."""
    renew(part, session)
    side = tile-2
    jobs = [pool.submit(download, f'{x["url"]}=w{side}-h{side}-c') for x in part]
    canvas = Image.new("RGB", (COLUMNS*tile, tile*((len(part)+COLUMNS-1)//COLUMNS)), BACK)
    errors = []
    for i, job in enumerate(jobs):
        try:
            im = ImageOps.fit(decode(job.result()), (side, side))
        except Exception as error:
            errors.append(error)
            im = Image.new("RGB", (side, side), EMPTY)
        canvas.paste(im, (i % COLUMNS*tile+1, i//COLUMNS*tile+1))
    if errors and len(errors) == len(part):
        raise errors[0]
    head = "\t".join(["S", *(f'{x["day"]},{x["width"]},{x["height"]}' for x in part)])
    return head.encode()+b"\n"+pack(canvas)


def single(view, session, index, width, height, turn, zoom, left, top):
    """The part of one photo that fits the screen. Turned clockwise, so that wide photos fill it."""
    item = view["items"][index]
    box = (width*zoom, height*zoom)
    ask = box[::-1] if turn else box
    key = item["id"], ask
    data = view["kept"].get(key)
    if data is None:
        renew([item], session)
        data = download(f'{item["url"]}=w{ask[0]}-h{ask[1]}')
        view["kept"][key] = data
        while len(view["kept"]) > KEPT:
            view["kept"].popitem(last=False)
    im = decode(data)
    if turn:
        im = im.transpose(Image.Transpose.ROTATE_270)
    if zoom > 1 and im.width < box[0] and im.height < box[1]:
        im = ImageOps.contain(im, box)  # Small originals. Google never enlarges.
    left, top = max(0, min(left, im.width-width)), max(0, min(top, im.height-height))
    return f'I\t{item["width"]}\t{item["height"]}\n'.encode()+pack(im.crop((left, top, min(im.width, left+width), min(im.height, top+height))))


def local(dev, text):
    """Photos on the phone, in parts: position of the first line, then the lines. Repeated parts are harmless."""
    start, *lines = text.split("\n")
    start = int(start)
    known = dev.get("local", []) if start else []
    if start > len(known) or start+len(lines) > MOST:
        return "E\tZu viele Fotos."
    for line in lines:
        name, size, seconds = line.split("\t")
        int(size), int(seconds)
    dev["local"] = known[:start]+lines
    return "OK"


def near(taken, seconds):
    """Cameras know no time zone, so whole quarters may differ, but never more than half a day or so."""
    gap = abs(taken-seconds)
    return gap <= 14*3600 and min(gap % 900, 900-gap % 900) <= 5


def prove(items, lines, known):
    """Google's id for uploads of versions before 0.25: sent according to the list, same name, same time, no doubt."""
    names, out = {}, {}
    for x in items:
        names.setdefault(x["name"].lower(), []).append(x)
    for line in lines:
        name, _, seconds = line.split("\t")
        key = photos.fingerprint(line)
        if key in known and known[key] is None:
            found = [x for x in names.get(name.rsplit("/", 1)[-1].lower()[:200], []) if near(x["taken"], int(seconds))]
            if len({x["taken"] for x in found}) == 1:
                out[key] = found[0]["id"]
    return out


def merge(items, lines, known):
    """Pairs of cloud and phone positions, newest first, None where a photo is missing. No photo appears twice.

    known: fingerprint to Google's id, or None for uploads of versions before 0.25.
    """
    # Sent twice, for example after the list of uploads was deleted.
    same, first, names = {}, {}, {}
    for c, x in enumerate(items):
        look = (x["name"].lower(), x["taken"], x["width"], x["height"]) if x["name"] and x["taken"] else c
        same[x["id"]] = first.setdefault(look, c)
        if same[x["id"]] == c:
            names.setdefault(x["name"].lower(), []).append(c)
    files = []
    for line in lines:
        name, size, seconds = line.split("\t")
        files.append((name.rsplit("/", 1)[-1].lower()[:200], int(size), int(seconds), photos.fingerprint(line)))
    mates, done, guesses = {}, set(), []
    for n, (name, size, seconds, key) in enumerate(files):
        c = same.get(known.get(key))
        if c is not None:
            mates.setdefault(c, n)  # A second file is a copy of the same photo.
            done.add(n)
            continue
        found = names.get(name, [])
        for c in found:
            gap = abs(items[c]["taken"]-seconds)
            fits = near(items[c]["taken"], seconds)
            if fits or key in known and known[key] is None and len(found) == 1:
                guesses.append((not fits, gap, n, c))
    for _, _, n, c in sorted(guesses):
        if n not in done and (c not in mates or files[mates[c]][1] == files[n][1]):
            mates.setdefault(c, n)
            done.add(n)
    rows = [(items[c]["taken"], c, mates.get(c)) for c in first.values()]
    copies = set()
    for n, (name, size, seconds, _) in enumerate(files):
        if n not in done and (name, size) not in copies:
            copies.add((name, size))
            rows.append((seconds, None, n))
    return sorted(rows, key=lambda r: -r[0])


def mixed(view, who, lines, count, offset):
    if len(lines) != count:
        return STALE
    if not offset:
        with photos.closing(photos.database()) as db:
            known = dict(db.execute("SELECT key,item FROM photos WHERE account=?", (who,)))
            with db:
                for key, item in prove(view["items"], lines, known).items():
                    # Copies with the same content are the same photo.
                    db.execute("UPDATE photos SET item=? WHERE item IS NULL AND account=? AND content=(SELECT content FROM photos WHERE account=? AND key=?)",
                               (item, who, who, key))
                    known[key] = item
        view["mixed"] = merge(view["items"], lines, known)
    rows = view.get("mixed", [])
    out = [f"M\t{len(rows)}"]
    size = 20
    for seconds, c, n in rows[offset:]:
        row = f'{"-" if c is None else c} {"-" if n is None else n} {date(seconds)}'
        size += len(row)+1
        if size > REPLY:
            break
        out.append(row)
    return "\n".join(out)


def command(dev, text, link, connect):
    who = photos.account(link)
    view = dev.get("gallery")
    if text in ("gallery", "gallery new"):
        mark = photos.uploads.get(who, 0)
        old = view and (view["who"] != who or view["mark"] != mark or
                        "stamp" in view and (text == "gallery new" or time.monotonic()-view["stamp"] > FRESH))
        if not view or old:
            # The old list answers until the new one is complete.
            before = {k: view[k] for k in ("items", "token", "kept") if k in view} if view and view["who"] == who else {}
            view = dev["gallery"] = dict(dict(token="", kept=OrderedDict()) | before, who=who, mark=mark)
            lister.submit(fill, view, connect)
        if "stamp" not in view:
            return "WAIT"
        if "error" in view:
            view["stamp"] = float("-inf")  # Failures are not kept.
            if "items" not in view:
                dev.pop("gallery")
            return view.pop("error")
        return f'G\t{view["token"]}\t{len(view["items"])}'
    match = re.fullmatch(r"gallery (sheet|view|tiles|mix) ([0-9a-f]{8})((?: [0-9]{1,5}){2,16})", text)
    if not match or not view or view["who"] != who or view["token"] != match[2] or "items" not in view:
        return STALE
    numbers = [int(n) for n in match[3].split()]
    try:
        if match[1] == "mix" and len(numbers) == 2:
            return mixed(view, who, dev.get("local", []), *numbers)
        if match[1] == "tiles" and len(numbers) > 1:
            tile, *wanted = numbers
            if len(wanted) <= 5*COLUMNS and max(wanted) < len(view["items"]) and 40 <= tile <= 160:
                return sheet([view["items"][i] for i in wanted], connect(), tile)
        elif match[1] == "sheet" and len(numbers) == 3:
            offset, tile, rows = numbers
            if offset < len(view["items"]) and 40 <= tile <= 160 and 1 <= rows <= 5:
                return sheet(view["items"][offset:offset+COLUMNS*rows], connect(), tile)
        elif match[1] == "view" and len(numbers) == 7:
            index, width, height, turn, zoom, left, top = numbers
            if (index < len(view["items"]) and 100 <= width <= 480 and 100 <= height <= 480
                    and turn < 2 and zoom in (1, 2, 4)):
                return single(view, connect(), index, width, height, turn, zoom, left, top)
    except Exception as error:
        print("Galerie:", type(error).__name__, flush=True)
        return trouble(error)
    return STALE
