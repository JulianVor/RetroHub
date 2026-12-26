import os
import secrets
import sqlite3
import time
import re
from html import escape
from urllib.parse import parse_qs
from . import weather
from contextlib import closing
from datetime import datetime, timezone
from threading import Lock

from fastapi import FastAPI, Request
from fastapi.concurrency import run_in_threadpool
from fastapi.responses import Response, RedirectResponse

app = FastAPI(openapi_url=None)
lock = Lock()
window = count = 0
phone_window = phone_count = 0
csrf = secrets.token_hex(24)


def allowed():
    # One worker, fixed memory even for arbitrary source addresses.
    global window, count
    with lock:
        now = int(time.monotonic() / 10)
        if now != window:
            window, count = now, 0
        count += 1
        return count <= 60


def phone_allowed():
    # Separate budget: public phone traffic must not lock the dashboard.
    global phone_window, phone_count
    with lock:
        now = int(time.monotonic() / 10)
        if now != phone_window:
            phone_window, phone_count = now, 0
        phone_count += 1
        return phone_count <= 120


@app.middleware("http")
async def guard(request: Request, call_next):
    h = request.headers
    public = request.url.path in ("/v1/ping", "/v1/sync")
    if not (phone_allowed() if public else allowed()):
        return Response(status_code=429, headers={"Retry-After": "10"})
    limit = {"/": 512, "/integrations": 512, "/menu": 512, "/podcasts": 1024, "/maps": 1024, "/transit": 2048, "/chatgpt": 9999, "/v1/sync": BULK}.get(request.url.path, 1024 if request.url.path.startswith("/podcasts/show/") else 0) if request.method == "POST" else 0
    length = h.get("content-length", "0")
    # The phone sends larger bodies in pieces. exchange() limits those while reading.
    pieces = request.method == "POST" and request.url.path == "/v1/sync" and h.get("transfer-encoding") == "chunked"
    if pieces:
        length = "0"
    if "transfer-encoding" in h and not pieces or not re.fullmatch("[0-9]{1,5}", length) or int(length) > limit:
        return Response(status_code=413)
    if request.url.query and (request.url.path != "/google/callback" or len(request.url.query)>4096):
        return Response(status_code=400)
    response = await call_next(request)
    response.headers["Cache-Control"] = "no-store"
    if public:
        return response
    policy = "default-src 'none'; img-src 'self'; style-src 'unsafe-inline'; frame-ancestors 'none'"
    if request.url.path == "/podcasts" or request.url.path.startswith("/podcasts/show/"):
        policy += f"; script-src 'sha256-{podcasts.SCRIPT_HASH}'; connect-src 'self'"
    if request.url.path == "/menu":
        policy += f"; script-src 'sha256-{launcher.SCRIPT_HASH}'"
    response.headers.update({
        "Referrer-Policy": "no-referrer",
        "X-Content-Type-Options": "nosniff",
        "Content-Security-Policy": policy,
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


def authorized(request):
    key = os.getenv("RH_KEY", "")
    return len(key) >= 32 and secrets.compare_digest(
        request.headers.get("x-retrohub-key", "").encode(), key.encode()
    )


def weather_response(kind=None):
    """2 adds the temperature curve, 3 sends all places."""
    result = weather.forecasts() if kind == "3" else weather.forecast(kind == "2")
    if result.status_code == 200:
        stats(len(result.body))
    return result


from .connections import routes
from .device import BULK, exchange, receive
app.include_router(routes(authorized))
from . import transit
app.include_router(transit.routes(authorized))
from . import chatgpt, launcher, maps, overview, podcasts
app.include_router(maps.routes(authorized))
app.include_router(podcasts.routes(authorized))
app.include_router(launcher.routes(authorized))
app.include_router(chatgpt.routes(authorized))


def receive_server(packet):
    return receive(packet, server=True)


@app.post("/v1/sync")
async def sync(request: Request):
    # Public by design: only packets sealed with the paired device key get an answer.
    return await exchange(request, receive_server)


@app.get("/v1/weather")
def protected_weather(request: Request):
    return weather_response(request.headers.get("x-retrohub-weather")) if authorized(request) else Response(status_code=403)


@app.api_route("/", methods=["GET", "POST"])
async def dashboard(request: Request):
    if not authorized(request):
        return Response(status_code=403)
    choices = ""
    code = ""
    if request.method == "POST":
        if request.headers.get("content-type") != "application/x-www-form-urlencoded":
            return Response(status_code=415)
        fields = parse_qs((await request.body()).decode("ascii", "replace"))
        if fields.get("csrf") != [csrf]:
            return Response(status_code=403)
        if "spot" in fields:
            spot = fields["spot"][0]
            if not re.fullmatch("[0-9]{1,9}", spot):
                return Response(status_code=400)
            (weather.move_up if fields.get("action") == ["up"] else weather.remove)(int(spot))
            return RedirectResponse("/", status_code=303)
        code = fields.get("code", [""])[0].strip()
        options = weather.places(code)
        if not options:
            choices = "<p role='alert'>Kein Treffer. Bitte prüfe die deutsche Postleitzahl.</p>"
            code = ""
        elif "place" in fields:
            index = fields["place"][0]
            if not index.isascii() or not index.isdigit() or int(index) >= len(options):
                return Response(status_code=400)
            if weather.select(code, int(index)):
                return RedirectResponse("/", status_code=303)
            choices = f"<p role='alert'>Höchstens {weather.MAX_SPOTS} Orte. Bitte zuerst einen entfernen.</p>"
        else:
            choices = f'<form method="post"><h2>Ort für {code} hinzufügen</h2>' + (
                f'<input type="hidden" name="csrf" value="{csrf}"><input type="hidden" name="code" value="{code}">')
            for i, (name, state, lat, lon) in enumerate(options):
                choices += f'<button class="place" name="place" value="{i}">{escape(name)} · {escape(state)} <b>Hinzufügen →</b></button>'
            choices += "</form>"
    return await run_in_threadpool(overview.render, request, csrf, stats(), choices, code)
