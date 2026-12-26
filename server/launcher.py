"""Launcher preferences for this RetroHub installation. Visibility does not grant access."""
import base64
import hashlib
import os
import secrets
import sqlite3
from contextlib import closing
from pathlib import Path
from urllib.parse import parse_qs

from fastapi import APIRouter, Request, Response

from .layout import page

NAMES = ("Wetter", "Kalender", "Aufgaben", "Abfahrten", "Kontakte", "ChatGPT", "Fotos", "Podcasts", "Karten")
DEFAULT = "012345678"
TOKEN = secrets.token_hex(24)
SCRIPT = Path(__file__).with_name("launcher.js").read_text(encoding="utf8")
SCRIPT_HASH = base64.b64encode(hashlib.sha256(SCRIPT.encode()).digest()).decode("ascii")


def settings(save=None):
    with closing(sqlite3.connect(os.getenv("RH_DB", "retrohub.sqlite"))) as db, db:
        db.execute("CREATE TABLE IF NOT EXISTS launcher(id INTEGER PRIMARY KEY, positions TEXT, visible TEXT)")
        if save is not None:
            db.execute("INSERT OR REPLACE INTO launcher VALUES(1,?,?)", save)
        return db.execute("SELECT positions,visible FROM launcher WHERE id=1").fetchone() or (DEFAULT, DEFAULT)


def render(order, visible, message=""):
    rows = []
    for key in order:
        title = NAMES[int(key)]
        checked = " checked" if key in visible else ""
        slot = str(visible.index(key)+1) if checked else "–"
        rows.append(f"""<li data-app="{key}">
            <input type="hidden" name="app" value="{key}">
            <span class="grip" aria-hidden="true">⠿</span><b>{slot}</b>
            <label><input type="checkbox" name="visible" value="{key}"{checked}>{title}</label>
            <button type="submit" class="secondary" name="move" value="up{key}" aria-label="{title} nach oben">↑</button>
            <button type="submit" class="secondary" name="move" value="down{key}" aria-label="{title} nach unten">↓</button>
        </li>""")
    body = f"""<a href="/integrations">← W995 &amp; Konten</a>
        <article class="launcher"><h2>Apps auf dem W995</h2>
        <p>Ziehe eine App am Griff oder nutze die Pfeile. Entferne den Haken zum Ausblenden.
        Die Zahlen zeigen die neue Direktwahl.</p>
        <form method="post">
        <input type="hidden" name="csrf" value="{TOKEN}">
        <ol>{''.join(rows)}</ol>
        <output role="status">{message}</output>
        <div class="row"><button name="save" value="yes">Speichern</button>
        <button class="secondary" name="reset" value="yes">Standard wiederherstellen</button></div>
        </form></article>
        <p>Das W995 übernimmt die Auswahl beim nächsten Start mit Startabruf oder über
        <b>Optionen → App-Menü laden</b>. Ausblenden ändert keine Freigaben und löscht keine Daten.</p>
        <script>{SCRIPT}</script>"""
    return page("/integrations", "Hauptmenü", "Eine Reihenfolge für alle fünf Ansichten.", body)


def routes(authorized):
    router = APIRouter()

    @router.api_route("/menu", methods=["GET", "POST"])
    async def menu(request: Request):
        if not authorized(request):
            return Response(status_code=403)
        if request.method == "GET":
            return render(*settings())
        if request.headers.get("content-type") != "application/x-www-form-urlencoded":
            return Response(status_code=415)
        form = parse_qs((await request.body()).decode("ascii", "replace"), keep_blank_values=True)
        if form.get("csrf") != [TOKEN]:
            return Response(status_code=403)
        order, active = form.get("app", []), form.get("visible", [])
        if sorted(order) != list(DEFAULT) or len(active) != len(set(active)) or not set(active).issubset(order):
            return Response(status_code=400)
        if "reset" in form:
            order = active = list(DEFAULT)
        elif "move" in form:
            move = form["move"][0]
            if move[:-1] not in ("up", "down") or move[-1] not in order:
                return Response(status_code=400)
            i = order.index(move[-1])
            j = i + (-1 if move.startswith("up") else 1)
            if 0 <= j < len(order):
                order[i], order[j] = order[j], order[i]
        visible = "".join(k for k in order if k in active)
        positions = "".join(order)
        if not visible:
            return render(positions, visible, "Wähle mindestens eine App aus.")
        if form.get("save") != ["yes"] or "reset" in form or "move" in form:
            return render(positions, visible, "Noch nicht gespeichert.")
        settings((positions, visible))
        return render(positions, visible, "Gespeichert. Auf dem W995 das App-Menü laden oder die App neu starten.")

    return router
