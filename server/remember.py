"""One local device per Windows user. Calls serialized by connections.lock."""
import json
import os
from pathlib import Path
import secrets
import tempfile
import time

FILE = Path.home()/".retrohub"/"w995.dpapi"


def save(session, dev, first=False):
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
    if session.get("device", {}).get("remembered"):
        FILE.unlink(missing_ok=True)
        session["until"] = time.monotonic()+1800
    session.pop("device", None)
