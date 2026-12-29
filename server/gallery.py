"""Look at the photos RetroHub itself has uploaded. The server shrinks them, so mobile data is enough.

Google shows an app only its own uploads. Nothing is written to disk.
"""
import re
import secrets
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
BACK, EMPTY = (13, 21, 40), (40, 52, 80)
lister = ThreadPoolExecutor(max_workers=1, thread_name_prefix="retrohub-gallery")
pool = ThreadPoolExecutor(max_workers=6, thread_name_prefix="retrohub-picture")


def entry(x):
    data = x.get("mediaMetadata", {})
    taken = str(data.get("creationTime") or "")
    try:
        day = f"{datetime.fromisoformat(taken).astimezone(BERLIN):%d.%m.%Y}"
    except ValueError:
        day = ""
    return dict(id=x["id"], url=x["baseUrl"], stamp=time.monotonic(), taken=taken, day=day,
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
        view["items"] = read(connect())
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


def sheet(view, session, offset, tile, rows):
    """One picture with a page of previews. In front of it date and size of each photo."""
    part = view["items"][offset:offset+COLUMNS*rows]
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
    return b"I\n"+pack(im.crop((left, top, min(im.width, left+width), min(im.height, top+height))))


def command(dev, text, link, connect):
    who = photos.account(link)
    view = dev.get("gallery")
    if text in ("gallery", "gallery new"):
        mark = photos.uploads.get(who, 0)
        old = view and (view["who"] != who or view["mark"] != mark or
                        "stamp" in view and (text == "gallery new" or time.monotonic()-view["stamp"] > FRESH))
        if not view or old:
            view = dev["gallery"] = dict(token=secrets.token_hex(4), who=who, mark=mark, kept=OrderedDict())
            lister.submit(fill, view, connect)
        if "stamp" not in view:
            return "WAIT"
        if "error" in view:
            dev.pop("gallery")
            return view["error"]
        return f'G\t{view["token"]}\t{len(view["items"])}'
    match = re.fullmatch(r"gallery (sheet|view) ([0-9a-f]{8})((?: [0-9]{1,5}){3,8})", text)
    if not match or not view or view["who"] != who or view["token"] != match[2] or "items" not in view:
        return STALE
    numbers = [int(n) for n in match[3].split()]
    try:
        if match[1] == "sheet" and len(numbers) == 3:
            offset, tile, rows = numbers
            if offset < len(view["items"]) and 40 <= tile <= 160 and 1 <= rows <= 5:
                return sheet(view, connect(), offset, tile, rows)
        elif match[1] == "view" and len(numbers) == 7:
            index, width, height, turn, zoom, left, top = numbers
            if (index < len(view["items"]) and 100 <= width <= 480 and 100 <= height <= 480
                    and turn < 2 and zoom in (1, 2, 4)):
                return single(view, connect(), index, width, height, turn, zoom, left, top)
    except Exception as error:
        print("Galerie:", type(error).__name__, flush=True)
        return trouble(error)
    return STALE
