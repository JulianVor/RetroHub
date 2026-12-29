"""Photos from the phone to Google Photos. One at a time, only in memory.

Google shows an app nothing but its own uploads, so RetroHub remembers what it has sent.
"""
import hashlib
import os
import sqlite3
from concurrent.futures import ThreadPoolExecutor
from contextlib import closing
from datetime import datetime

from google.auth.exceptions import RefreshError, TransportError

from planner.google import BERLIN

API = "https://photoslibrary.googleapis.com/v1/"
ALBUM = "Sony Ericsson W995"
SIZE, CHUNK, BATCH = 15_000_000, 49152, 4000
uploads = {}  # New photos per account since the start, so that an open gallery notices them.
workers = ThreadPoolExecutor(max_workers=1, thread_name_prefix="retrohub-photo")


class Trouble(Exception):
    """Carries a text for the user."""


def database():
    db = sqlite3.connect(os.getenv("RH_DB", "retrohub.sqlite"))
    db.execute("CREATE TABLE IF NOT EXISTS photos(account TEXT, key TEXT, content TEXT, stamp TEXT, PRIMARY KEY(account, key))")
    if "item" not in [c[1] for c in db.execute("PRAGMA table_info(photos)")]:  # Until 0.24 without Google's id.
        try:
            db.execute("ALTER TABLE photos ADD COLUMN item TEXT")
        except sqlite3.OperationalError:
            pass  # Another request was quicker.
    db.execute("CREATE TABLE IF NOT EXISTS photo_album(account TEXT PRIMARY KEY, id TEXT)")
    return db


def account(link):
    # Survives a new sign-in, which test projects need every week.
    return hashlib.sha256(link["email"].lower().encode()).hexdigest()


def fingerprint(line):
    """Name, size and time from the phone. The phone's clock zone moves times by whole quarters, so only the rest counts."""
    name, size, seconds = line.split("\t")
    return hashlib.sha256(f"{name}\t{int(size)}\t{int(seconds) % 900}".encode()).hexdigest()


def remember(who, key, content, item=None):
    with closing(database()) as db, db:
        db.execute("INSERT OR REPLACE INTO photos VALUES(?,?,?,?,?)", (who, key, content, f"{datetime.now(BERLIN):%d.%m.%Y %H:%M}", item))


def summary(link):
    with closing(database()) as db:
        return db.execute("SELECT count(DISTINCT content), (SELECT stamp FROM photos WHERE account=?1 ORDER BY rowid DESC LIMIT 1) "
                          "FROM photos WHERE account=?1", (account(link),)).fetchone()


def forget(link):
    with closing(database()) as db, db:
        db.execute("DELETE FROM photos WHERE account=?", (account(link),))


def album(who, session, fresh=False):
    with closing(database()) as db, db:
        row = db.execute("SELECT id FROM photo_album WHERE account=?", (who,)).fetchone()
        if row and not fresh:
            return row[0]
    with session.post(API+"albums", json=dict(album=dict(title=ALBUM)), timeout=(5, 30)) as reply:
        check(reply, "Album")
        ident = reply.json()["id"]
    with closing(database()) as db, db:
        db.execute("INSERT OR REPLACE INTO photo_album VALUES(?,?)", (who, ident))
    return ident


def details(reply):
    """Reason code and message of a refusal."""
    try:
        error = reply.json()["error"]
        reasons = [x["reason"] for x in error.get("details", []) if x.get("reason")]
        return (reasons or [error.get("status", "")])[0], " ".join(str(error.get("message", "")).split())[:160]
    except (ValueError, KeyError, TypeError, AttributeError):
        return "", " ".join(str(reply.text).split())[:160]


def check(reply, step):
    if reply.status_code in (200, 207):
        return
    reason, text = details(reply)
    # Without it, only the phone would ever know. Holds no token and no photo name.
    print("Google Fotos:", step, reply.status_code, reason, text, flush=True)
    if reason == "SERVICE_DISABLED":
        raise Trouble("In der Google Cloud Console die Photos Library API aktivieren.")
    if reply.status_code == 401 or "SCOPE" in reason or "authentication scopes" in text:
        if step == "Ansehen":
            raise Trouble("Die Erlaubnis zum Ansehen fehlt noch. Fotos im Dashboard trennen, neu verbinden, dabei alle Häkchen setzen und das W995 wieder freigeben.")
        raise Trouble("Die Erlaubnis zum Hochladen fehlt oder ist abgelaufen. Fotos im Dashboard trennen, neu verbinden und dabei alle Häkchen setzen.")
    if reply.status_code == 403:
        raise Trouble(f"Google lehnt ab ({step}, 403 {reason}): {text}")
    if reply.status_code == 429:
        raise Trouble("Google nimmt gerade keine weiteren Fotos an. Bitte später fortsetzen.")
    raise Trouble(f"Google Fotos meldet einen Fehler ({reply.status_code}).")


def upload(session, who, name, data):
    with session.post(API+"uploads", data=data, timeout=(5, 90), headers={
            "Content-Type": "application/octet-stream", "X-Goog-Upload-Content-Type": "image/jpeg",
            "X-Goog-Upload-Protocol": "raw"}) as reply:
        check(reply, "Upload")
        token = reply.text
    item = dict(simpleMediaItem=dict(fileName=name, uploadToken=token))
    for fresh in (False, True):
        with session.post(API+"mediaItems:batchCreate", timeout=(5, 60),
                          json=dict(albumId=album(who, session, fresh), newMediaItems=[item])) as reply:
            if not fresh and (reply.status_code in (400, 404) or reply.status_code == 403 and "album" in details(reply)[1].lower()):
                continue  # The album was deleted or is no longer ours. Make a new one.
            check(reply, "Speichern")
            result = reply.json()["newMediaItemResults"][0]
        if not result.get("mediaItem", {}).get("id"):
            text = " ".join(str(result.get("status", {}).get("message", "")).split())[:80]
            raise Trouble("Google hat das Foto nicht angenommen"+(f": {text}" if text else "."))
        return result["mediaItem"]["id"]


def present(session, items):
    """Which of these are at Google right now? Asked before the phone offers to delete anything."""
    found = set()
    for at in range(0, len(items), 50):
        with session.get(API+"mediaItems:batchGet", params=dict(mediaItemIds=items[at:at+50]), timeout=(5, 20)) as reply:
            check(reply, "Ansehen")
            for row in reply.json().get("mediaItemResults", []):
                if row.get("mediaItem", {}).get("id") and not row.get("status", {}).get("code"):
                    found.add(row["mediaItem"]["id"])
    return found


def confirm(who, keys, connect):
    with closing(database()) as db:
        items = dict(db.execute("SELECT key,item FROM photos WHERE account=? AND item IS NOT NULL", (who,)))
    try:
        ids = list(dict.fromkeys(items[k] for k in keys if k in items))
        there = present(connect(), ids) if ids else set()
    except Trouble as error:
        return "E\t"+str(error)
    except RefreshError:
        return "E\tGoogle-Anmeldung abgelaufen."
    except (OSError, TransportError):
        return "E\tGoogle Fotos ist gerade nicht erreichbar."
    return "V\t"+"".join("1" if items.get(k) in there else "0" for k in keys)


def listed(who, keys, connect):
    """Uploaded and still at Google. Anything without that proof counts as new, else it could neither be sent nor deleted.

    Sending it once more is harmless: Google answers identical files with the photo it already has.
    """
    with closing(database()) as db:
        items = dict(db.execute("SELECT key,item FROM photos WHERE account=?", (who,)))
    ids = list(dict.fromkeys(items[k] for k in keys if items.get(k)))
    try:
        there = present(connect(), ids) if ids else set()
    except (Trouble, RefreshError, OSError, TransportError):
        there = set(ids)  # Without permission to look, the list has to do.
    return "L\t"+"".join("1" if items.get(k) in there else "0" for k in keys)


def work(job, connect, who):
    """Runs beside the phone requests."""
    try:
        data = bytes(job.pop("data"))
        content = hashlib.sha256(data).hexdigest()
        with closing(database()) as db:
            known = db.execute("SELECT item FROM photos WHERE account=? AND content=? ORDER BY item IS NULL", (who, content)).fetchone()
        item = known[0] if known else None
        if item:
            try:
                item = item if item in present(connect(), [item]) else None
            except Trouble:
                pass  # Without permission to look, the list has to do.
        known = bool(item)
        if not known:
            item = upload(connect(), who, job["name"], data)
            uploads[who] = uploads.get(who, 0)+1
            with closing(database()) as db, db:
                db.execute("UPDATE photos SET item=? WHERE account=? AND content=?", (item, who, content))
        remember(who, job["key"], content, item)
        job["result"] = "KNOWN" if known else "DONE"
    except Trouble as error:
        job["result"] = "E\t"+str(error)
    except RefreshError:
        job["result"] = "E\tGoogle-Anmeldung abgelaufen. Fotos im Dashboard trennen und neu verbinden."
    except (OSError, TransportError):
        job["result"] = "E\tGoogle Fotos ist gerade nicht erreichbar."
    except Exception:  # Never leave the phone waiting.
        job["result"] = "E\tFoto konnte nicht verarbeitet werden."


def command(dev, text, link):
    if text == "photos":
        return f"F\t{summary(link)[0]}"
    job = dev.get("photo")
    if not job or not job.get("sent"):
        return "E\tÜbertragung unterbrochen. Bitte neu starten."
    return job.get("result", "WAIT")


def packet(dev, raw, link, connect):
    """L lists photos, G does so for the gallery, V verifies them at Google, S starts one, D adds bytes, E ends it. Repeated parts are harmless."""
    kind, body = raw[:1], raw[1:]
    who = account(link)
    if kind in (b"L", b"V"):
        keys = [fingerprint(line) for line in body.decode("utf8").split("\n")]
        if len(keys) > BATCH:
            raise ValueError()
        if kind == b"V":
            return confirm(who, keys, connect)
        return listed(who, keys, connect)
    if kind == b"G":
        from . import gallery
        return gallery.local(dev, body.decode("utf8"))
    if kind == b"S":
        line = body.decode("utf8")
        name, size, _ = line.split("\t")
        if not 4 <= int(size) <= SIZE:
            return "E\tFoto ist zu groß."
        dev["photo"] = dict(key=fingerprint(line), name=name.rsplit("/", 1)[-1][:200], size=int(size), data=bytearray())
        return "OK"
    job = dev.get("photo")
    if not job:
        return "E\tÜbertragung unterbrochen. Bitte neu starten."
    if kind == b"D" and not job.get("sent"):
        at, part = int.from_bytes(body[:4], "big"), body[4:]
        have = len(job["data"])
        if part and at+len(part) <= have and job["data"][at:at+len(part)] == part:
            return "OK"
        if not part or at != have or have+len(part) > job["size"]:
            return "E\tÜbertragung unterbrochen. Bitte neu starten."
        job["data"] += part
        return "OK"
    if kind == b"E":
        if job.get("sent"):
            return "WAIT"
        if len(job["data"]) != job["size"] or job["data"][:2] != b"\xff\xd8":
            dev.pop("photo")
            return "E\tKein vollständiges JPEG-Foto."
        job["sent"] = True
        workers.submit(work, job, connect, who)
        return "WAIT"
    raise ValueError()
