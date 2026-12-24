import os
import secrets
import sqlite3
import time
from contextlib import closing
from datetime import datetime, timezone
from pathlib import Path
from threading import Lock

from fastapi import FastAPI, Request
from fastapi.responses import HTMLResponse, Response

app = FastAPI(openapi_url=None)
PAGE = Path(__file__).with_name("index.html").read_text(encoding="utf8")
lock = Lock()
window = count = 0


def allowed():
    # One worker, fixed memory even for arbitrary source addresses.
    global window, count
    with lock:
        now = int(time.monotonic() / 10)
        if now != window:
            window, count = now, 0
        count += 1
        return count <= 60


@app.middleware("http")
async def guard(request: Request, call_next):
    h = request.headers
    if not allowed():
        return Response(status_code=429, headers={"Retry-After": "10"})
    if "transfer-encoding" in h or h.get("content-length", "0") != "0":
        return Response(status_code=413)
    if request.url.query:
        return Response(status_code=400)
    response = await call_next(request)
    response.headers["Cache-Control"] = "no-store"
    if request.url.path == "/v1/ping":
        return response
    response.headers.update({
        "X-Content-Type-Options": "nosniff",
        "Content-Security-Policy": "default-src 'none'; style-src 'unsafe-inline'; frame-ancestors 'none'",
    })
    return response


def stats(size=0):
    with closing(sqlite3.connect(os.getenv("RH_DB", "retrohub.sqlite"))) as db, db:
        db.execute("""CREATE TABLE IF NOT EXISTS totals (
            id INTEGER PRIMARY KEY CHECK(id=1), hits INTEGER, bytes INTEGER, last TEXT)""")
        if size:
            stamp = datetime.now(timezone.utc).strftime("%d.%m.%Y · %H:%M:%S")
            db.execute("""INSERT INTO totals VALUES(1,1,?,?)
                ON CONFLICT(id) DO UPDATE SET hits=hits+1,
                bytes=bytes+excluded.bytes, last=excluded.last""", (size, stamp))
        return db.execute("SELECT hits,bytes,last FROM totals").fetchone() or (0, 0, "Noch kein Test")


@app.get("/v1/ping")
def ping():
    body = f"RH1 OK {int(time.time()):010d} 21C\n".encode("ascii")
    stats(len(body))
    return Response(body, media_type="text/plain")


@app.get("/")
def dashboard(request: Request):
    key = os.getenv("RH_KEY", "")
    if len(key) < 32 or not secrets.compare_digest(
        request.headers.get("x-retrohub-key", "").encode(), key.encode()
    ):
        return Response(status_code=403)
    hits, total, last = stats()
    return HTMLResponse(PAGE.replace("@hits", str(hits)).replace("@total", str(total)).replace("@last", last))
