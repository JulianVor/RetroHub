"""One device per installation. Calls serialized by connections.lock.

The PC keeps it in a DPAPI file, the server encrypted in SQLite.
"""
import base64
import json
import os
import sqlite3
from contextlib import closing
from pathlib import Path
import secrets
import tempfile
import time

from cryptography.fernet import Fernet, InvalidToken
from cryptography.hazmat.primitives.hashes import SHA256
from cryptography.hazmat.primitives.kdf.hkdf import HKDF

FILE = Path.home()/".retrohub"/"w995.dpapi"


def cipher():
    # Separate from the Google key, so weather works without a Google setup.
    key = os.getenv("RH_KEY", "")
    if len(key) < 32:
        raise ValueError("RH_KEY")
    return Fernet(base64.urlsafe_b64encode(
        HKDF(SHA256(), 32, None, b"RetroHub W995 device").derive(key.encode())))


def database():
    db = sqlite3.connect(os.getenv("RH_DB", "retrohub.sqlite"))
    db.execute("CREATE TABLE IF NOT EXISTS device(id INTEGER PRIMARY KEY CHECK(id=1), payload BLOB)")
    return db


def restore_server():
    """The server pairing belongs to the installation, not to a browser session."""
    session = dict(local=False)
    with closing(database()) as db:
        row = db.execute("SELECT payload FROM device WHERE id=1").fetchone()
    if row:
        try:
            data = json.loads(cipher().decrypt(row[0]))
        except InvalidToken:
            return session  # RH_KEY was replaced. Pair again.
        session["device"] = dict(key=bytes.fromhex(data["key"]), counter=data["counter"], verified=True,
                                 allowed=data["allowed"], remembered=True, expires=float("inf"))
    return session


def save(session, dev, first=False):
    if not session["local"]:
        # Google grants stay in google_links and are looked up on every request.
        data = dict(key=dev["key"].hex(), counter=dev["counter"], allowed=dev["allowed"])
        with closing(database()) as db, db:
            db.execute("INSERT OR REPLACE INTO device VALUES(1,?)", (cipher().encrypt(json.dumps(data).encode()),))
        return
    import win32crypt
    data = dict(sid=session["owner"], key=dev["key"].hex(), counter=dev["counter"],
                allowed=dev["allowed"], links={k: session["links"][k] for k in dev["allowed"]})
    blob = win32crypt.CryptProtectData(json.dumps(data).encode(), "RetroHub W995", None, None, None, 1)
    FILE.parent.mkdir(exist_ok=True)
    with tempfile.NamedTemporaryFile(dir=FILE.parent, delete=False) as out:
        temp = Path(out.name)
        try:
            out.write(blob)
            out.flush()
            os.fsync(out.fileno())
        except Exception:
            out.close()
            temp.unlink(missing_ok=True)
            raise
    try:
        if first:
            # On Windows rename refuses to replace an existing device.
            temp.rename(FILE)
        else:
            temp.replace(FILE)
    finally:
        temp.unlink(missing_ok=True)


def restore(sessions):
    if not FILE.exists():
        return
    import win32crypt
    data = json.loads(win32crypt.CryptUnprotectData(FILE.read_bytes(), None, None, None, 1)[1])
    dev = dict(key=bytes.fromhex(data["key"]), counter=data["counter"], verified=True,
               allowed=data["allowed"], remembered=True, expires=float("inf"))
    sessions[data["sid"]] = dict(local=True, owner=data["sid"], csrf=secrets.token_hex(24),
                                 until=float("inf"), links=data["links"], device=dev)


def revoke(session):
    if not session["local"]:
        with closing(database()) as db, db:
            db.execute("DELETE FROM device")
    elif session.get("device", {}).get("remembered"):
        FILE.unlink(missing_ok=True)
        session["until"] = time.monotonic()+1800
    session.pop("device", None)
