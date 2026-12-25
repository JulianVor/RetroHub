"""ChatGPT on the operator's own plan through Sign in with ChatGPT. No API key.

Flow and limits: https://developers.openai.com/siwc/token-sharing-open-source
"""
import base64
import hashlib
import json
import os
import re
import secrets
import sqlite3
import threading
import time
import uuid
from concurrent.futures import ThreadPoolExecutor
from contextlib import closing
from datetime import datetime
from html import escape
from urllib.parse import parse_qs, urlencode, urlsplit

import requests
from cryptography.exceptions import InvalidSignature
from cryptography.fernet import Fernet, InvalidToken
from cryptography.hazmat.primitives.asymmetric.padding import PKCS1v15
from cryptography.hazmat.primitives.asymmetric.rsa import RSAPublicNumbers
from cryptography.hazmat.primitives.hashes import SHA256
from cryptography.hazmat.primitives.kdf.hkdf import HKDF
from fastapi import APIRouter, Request, Response
from fastapi.responses import RedirectResponse
from starlette.concurrency import run_in_threadpool

from planner.google import BERLIN

from .layout import confirm, page, pill

ISSUER = "https://auth.openai.com"
ACCOUNTS = ISSUER+"/api/accounts/"
API = "https://api.openai.com/v1"
CALLBACK = "http://127.0.0.1:1455/auth/callback"
PLAN = "chatgpt.tokens.use.direct"
SCOPE = "openid profile email offline_access resource.invoke "+PLAN
QUESTION, ANSWER, SECONDS = 400, 20000, 180
TURNS, KEEP, BYTES = 20, 6*3600, 4300
LOST = {"invalid_grant", "invalid_refresh_token", "token_expired", "refresh_token_expired", "refresh_token_invalidated",
        "refresh_token_reused"}
AGAIN = "ChatGPT-Anmeldung abgelaufen. Im Dashboard unter ChatGPT neu anmelden."

csrf = secrets.token_hex(24)
pending = {}
lock = threading.Lock()  # Serializes changes of the stored registration, including token refreshes.
workers = ThreadPoolExecutor(max_workers=2, thread_name_prefix="retrohub-chat")


class Trouble(Exception):
    """Carries a text for the user."""


def cipher():
    key = os.getenv("RH_KEY", "")
    if len(key) < 32:
        raise ValueError("RH_KEY")
    return Fernet(base64.urlsafe_b64encode(HKDF(SHA256(), 32, None, b"RetroHub ChatGPT").derive(key.encode())))


def store(new=None):
    """Host ID, client ID, tokens and model. Encrypted at rest."""
    with closing(sqlite3.connect(os.getenv("RH_DB", "retrohub.sqlite"))) as db, db:
        db.execute("CREATE TABLE IF NOT EXISTS chatgpt(id INTEGER PRIMARY KEY CHECK(id=1), payload BLOB)")
        if new is not None:
            db.execute("INSERT OR REPLACE INTO chatgpt VALUES(1,?)", (cipher().encrypt(json.dumps(new).encode()),))
            return new
        row = db.execute("SELECT payload FROM chatgpt WHERE id=1").fetchone()
    try:
        return json.loads(cipher().decrypt(row[0])) if row else {}
    except InvalidToken:
        return {}  # RH_KEY was replaced. Sign in again.


def http(method, url, **more):
    headers = {"User-Agent": "RetroHub", **more.pop("headers", {})}
    return requests.request(method, url, headers=headers, allow_redirects=False, timeout=more.pop("timeout", 15), **more)


def tokens(fields):
    with http("POST", ACCOUNTS+"oauth/token", data=dict(fields, resource=API)) as reply:
        try:
            data = reply.json()
        except ValueError:
            data = {}
        if reply.status_code == 200 and data.get("access_token"):
            return data
        error = data.get("error")
        code = error.get("code") if isinstance(error, dict) else error
        if str(code) in LOST:
            raise PermissionError()
        raise OSError(reply.status_code)


# Sign-in

def begin(fresh=False):
    """Link for the browser. The answer goes to 127.0.0.1 and is pasted by the operator."""
    with lock:
        saved = store()
        if "host" not in saved:
            saved = store(dict(saved, host="urn:uuid:"+str(uuid.uuid4())))
    known = None if fresh else saved.get("client")
    verifier, state, nonce = (secrets.token_urlsafe(48) for _ in range(3))
    query = dict(client_id=known or "dynamic_agent_client", ext_agent_host_id=saved["host"], response_type="code",
                 redirect_uri=CALLBACK, scope=SCOPE, resource=API, state=state, nonce=nonce, code_challenge_method="S256",
                 code_challenge=base64.urlsafe_b64encode(hashlib.sha256(verifier.encode()).digest()).rstrip(b"=").decode())
    if not known:
        query["agent_name_hint"] = "RetroHub"
    elif saved.get("email"):
        query["login_hint"] = saved["email"]
    pending.clear()
    pending.update(state=state, nonce=nonce, verifier=verifier, client=known, until=time.monotonic()+900)
    return ACCOUNTS+"authorize?"+urlencode(query)


def raw(part):
    return base64.urlsafe_b64decode(part+"="*(-len(part) % 4))


def identity(token, client, nonce):
    """Claims of a verified RS256 ID token."""
    head, body, signature = token.split(".")
    header, claims = json.loads(raw(head)), json.loads(raw(body))
    with http("GET", ISSUER+"/.well-known/jwks.json") as reply:
        keys = reply.json()["keys"]
    key = next(k for k in keys if k.get("kid") == header.get("kid") and k.get("kty") == "RSA")
    if header.get("alg") != "RS256":
        raise ValueError("alg")
    n, e = (int.from_bytes(raw(key[x]), "big") for x in "ne")
    RSAPublicNumbers(e, n).public_key().verify(raw(signature), f"{head}.{body}".encode(), PKCS1v15(), SHA256())
    audience = claims["aud"] if isinstance(claims["aud"], list) else [claims["aud"]]
    if (claims["iss"].rstrip("/") != ISSUER or client not in audience or claims["exp"] < time.time()-60
            or not secrets.compare_digest(str(claims.get("nonce")), nonce) or not claims.get("sub")):
        raise ValueError("claims")
    return claims


def finish(address):
    """Takes the address the browser ended on."""
    query = {k: v[0] for k, v in parse_qs(urlsplit(address.strip()).query).items()}
    attempt = dict(pending)
    if not attempt or attempt["until"] < time.monotonic():
        raise Trouble("Anmeldung abgelaufen. Bitte neu starten.")
    if not secrets.compare_digest(query.get("state", "").encode(), attempt["state"].encode()):
        raise Trouble("Diese Adresse gehört nicht zu dieser Anmeldung. Bitte die vollständige Adresse kopieren, die mit "
                      "http://127.0.0.1:1455 beginnt.")
    if query.get("error") or not query.get("code"):
        pending.clear()
        raise Trouble("Die Anmeldung wurde bei OpenAI abgebrochen oder abgelehnt ("+query.get("error", "ohne Code")[:60]+").")
    client = query.get("client_id") or attempt["client"]
    if not client or client == "dynamic_agent_client" or attempt["client"] and client != attempt["client"]:
        raise Trouble("OpenAI hat keine passende Registrierung geliefert. Bitte neu anmelden.")
    pending.clear()
    try:
        reply = tokens(dict(grant_type="authorization_code", client_id=client, code=query["code"],
                            code_verifier=attempt["verifier"], redirect_uri=CALLBACK))
        claims = identity(reply["id_token"], client, attempt["nonce"])
    except PermissionError:
        raise Trouble("Der Anmeldecode ist nicht mehr gültig. Bitte neu anmelden.") from None
    except (KeyError, ValueError, StopIteration, InvalidSignature):
        raise Trouble("Die Antwort von OpenAI ließ sich nicht prüfen. Bitte neu anmelden.") from None
    with lock:
        saved = store()
        if attempt["client"] and saved.get("subject") not in (None, claims["sub"]):
            raise Trouble("Das ist ein anderes ChatGPT-Konto. Bitte „Mit anderem Konto anmelden“ wählen.")
        if PLAN not in reply.get("scope", "").split():
            raise Trouble("Die Erlaubnis, deinen ChatGPT-Tarif zu nutzen, fehlt. Bitte neu anmelden und zustimmen.")
        if not reply.get("refresh_token"):
            raise Trouble("OpenAI hat keine dauerhafte Anmeldung erlaubt. Bitte neu anmelden.")
        store(dict(host=saved["host"], client=client, subject=claims["sub"], email=claims.get("email", ""),
                   uid=secrets.token_hex(8), models=[], model=None, **lifetime(reply)))


def lifetime(reply):
    now = time.time()
    return dict(access=reply["access_token"], refresh=reply["refresh_token"], renewed=now,
                expires=now+int(reply.get("expires_in", 3600)))


def access(stale=None):
    """A valid access token. Pass a rejected one as stale to replace it."""
    with lock:
        saved = store()
        if not saved.get("refresh"):
            raise Trouble("ChatGPT zuerst im Dashboard verbinden.")
        if saved["expires"]-time.time() > 120 and saved["access"] != stale:
            return saved["access"]
        try:
            reply = tokens(dict(grant_type="refresh_token", client_id=saved["client"], refresh_token=saved["refresh"]))
        except PermissionError:
            store({k: v for k, v in saved.items() if k not in ("access", "refresh", "expires", "renewed")})
            raise Trouble(AGAIN) from None
        reply.setdefault("refresh_token", saved["refresh"])
        return store(dict(saved, **lifetime(reply)))["access"]


def keep():
    """A sign-in ends after 30 unused days. Starting the phone app renews it weekly."""
    saved = store()
    if saved.get("refresh") and time.time()-saved["renewed"] > 7*86400:
        workers.submit(access, saved["access"])


def leave():
    """Returns whether OpenAI confirmed the end of the session."""
    with lock:
        saved = store()
        done = True
        if saved.get("refresh"):
            try:
                with http("POST", ACCOUNTS+"oauth/revoke", data=dict(
                        token=saved["refresh"], token_type_hint="refresh_token", client_id=saved["client"])) as reply:
                    done = reply.status_code == 200
            except OSError:
                done = False
        # The registration stays, so that the next sign-in does not create another one.
        store({k: saved[k] for k in ("host", "client", "subject", "email") if k in saved})
        return done


# Models and answers

def models():
    with http("GET", API+"/models", headers={"Authorization": "Bearer "+access()}) as reply:
        if reply.status_code != 200:
            raise Trouble(explain(reply.status_code, code(reply.text)))
        found = [dict(slug=str(m["slug"]), name=str(m.get("display_name") or m["slug"])[:40])
                 for m in reply.json().get("models", []) if m.get("visibility") == "list" and m.get("slug")][:30]
    with lock:
        saved = store()
        if saved.get("refresh") and found:
            current = saved.get("model")
            store(dict(saved, models=found, model=current if current in [m["slug"] for m in found] else found[0]["slug"]))
    if not found:
        raise Trouble("OpenAI bietet für dieses Konto gerade kein Modell an.")


def code(text):
    try:
        error = json.loads(text).get("error")
        return str(error.get("code") or "") if isinstance(error, dict) else str(error or "")
    except (ValueError, AttributeError):
        return ""


def explain(status, reason=""):
    reason = re.sub("[^a-zA-Z0-9_.-]", "", reason)[:60]
    known = {
        "subscription_sharing_usage_limit_exceeded": "Dein ChatGPT-Limit ist erreicht. Stand und Grenzen: chatgpt.com, Einstellungen, Nutzung.",
        "subscription_sharing_user_not_eligible": "OpenAI erlaubt die Tarifnutzung für dieses Konto nicht.",
        "subscription_sharing_unsupported_capability": "Dieses Modell geht hier nicht. Im Dashboard ein anderes wählen.",
        "subscription_sharing_invalid_user": AGAIN,
    }
    if reason in known:
        return known[reason]
    if status == 401:
        return AGAIN
    if status == 403:
        return "OpenAI lehnt den Zugriff ab, möglicherweise wegen Konto oder Region."+(f" ({reason})" if reason else "")
    if status == 429:
        return "Zu viele Anfragen. Bitte etwas später erneut versuchen."
    return f"ChatGPT antwortet gerade nicht ({reason or status})."


def guide(search):
    return ("Du antwortest auf einem alten Tastenhandy mit 240 Pixel breitem Display. Antworte in der Sprache der Frage, knapp und "
            "vollständig, möglichst unter 800 Zeichen, außer es wird ausdrücklich mehr verlangt. Nur reiner Text: kein Markdown, "
            "keine Tabellen, keine Emojis. "+("Suche im Internet, sobald die Antwort von aktuellen "
            "Daten abhängt, etwa Termine, Spielpläne, Preise oder Nachrichten. Nenne die Quelle nur kurz beim Namen, ohne Link. " if search else
            "Du hast gerade keinen Internetzugriff. Sage es, wenn aktuelle Daten nötig wären. ")
            +f"In Deutschland ist es jetzt {datetime.now(BERLIN):%d.%m.%Y, %H:%M} Uhr.")


def context(turns):
    """Everything the model needs, because OpenAI stores nothing here."""
    messages = []
    for turn in turns[-10:]:
        if turn["state"] == "done" or turn is turns[-1]:
            messages.append(dict(role="user", content=turn["q"]))
            if turn is not turns[-1]:
                messages.append(dict(role="assistant", content=turn["a"]))
    return messages


def stream(turn, messages, stale=None, search=True):
    token = access(stale)
    body = dict(model=store().get("model"), instructions=guide(search), input=messages, store=False, stream=True)
    if search:
        body["tools"] = [dict(type="web_search")]
    if not body["model"]:
        raise Trouble("Im Dashboard zuerst ein Modell wählen.")
    end = time.monotonic()+SECONDS
    with http("POST", API+"/responses", json=body, stream=True, timeout=(10, 90), headers={
            "Authorization": "Bearer "+token, "Accept": "text/event-stream"}) as reply:
        if reply.status_code == 401 and stale is None:
            return stream(turn, messages, token, search)
        if reply.status_code == 400 and search:
            # Not every model and account may search. Answer without it then.
            turn["offline"] = True
            return stream(turn, messages, stale, False)
        if reply.status_code != 200:
            raise Trouble(explain(reply.status_code, code(reply.raw.read(20000, decode_content=True))))
        for line in reply.iter_lines(chunk_size=None):
            if turn["stop"]:
                raise Trouble("Abgebrochen.")
            if time.monotonic() > end:
                raise Trouble("Die Antwort dauert zu lange.")
            if not line.startswith(b"data:") or line[5:].strip() == b"[DONE]":
                continue
            event = json.loads(line[5:])
            kind = event.get("type")
            if kind == "response.output_text.delta":
                turn["a"] += event["delta"]
                if len(turn["a"]) > ANSWER:
                    turn["a"] = turn["a"][:ANSWER]
                    raise Trouble("Antwort gekürzt.")
            elif kind == "response.web_search_call.in_progress":
                turn["note"] = "Suche im Internet …"
            elif kind == "response.completed":
                return None
            elif kind == "response.incomplete":
                raise Trouble("Die Antwort ist unvollständig.")
            elif kind in ("response.failed", "error"):
                error = (event.get("response") or {}).get("error") or event.get("error") or event
                reason = str(error.get("code") or "Fehler")
                if search and not turn["a"] and reason == "subscription_sharing_unsupported_capability":
                    turn["offline"] = True
                    return stream(turn, messages, stale, False)
                raise Trouble(explain(0, reason))
    raise Trouble("Die Verbindung zu ChatGPT ist abgebrochen.")


def answer(turn, messages):
    try:
        stream(turn, messages)
        if not turn["a"].strip():
            raise Trouble("ChatGPT hat keine Antwort geliefert.")
    except Trouble as error:
        turn.update(error=str(error), state="error")
    except Exception:  # Never leave the phone waiting.
        turn.update(error="ChatGPT ist gerade nicht erreichbar.", state="error")
    else:
        turn["state"] = "done"


def ask(turns, question):
    turn = dict(q=question, a="", error="", state="busy", stop=False)
    turns.append(turn)
    del turns[:-TURNS]
    return turn, context(turns)


# Phone

def tidy(text):
    """Plain characters an old phone can draw."""
    text = re.sub("\ue200.*?(\ue201|$)", "", text)  # Citation marks
    text = re.sub(r"\[([^\]\n]+)\]\([^)\s]*(\)|$)", r"\1", text)
    text = text.replace("**", "").replace("\r", "").replace("\t", " ")
    return "".join(c for c in text if c == "\n" or c.isprintable() and c <= "\uffff" and not "\ufe00" <= c <= "\ufe0f")


def lines(turn):
    found = [("Q", x) for x in tidy(turn["q"]).split("\n")]+[("A", x) for x in tidy(turn["a"]).strip().split("\n") if turn["a"]]
    if turn.get("note") and not turn["a"] and turn["state"] == "busy":
        found.append(("A", turn["note"]))
    return found+([("E", turn["error"])] if turn["error"] else [])


def pages(turn):
    """Pages of a growing answer keep their borders, so that nobody loses the place."""
    done, page, size = [], [], 0
    for kind, text in lines(turn):
        while True:
            room = BYTES-size-2
            part = text
            if len(text.encode()) > room:
                part = text.encode()[:max(0, room)].decode("utf8", "ignore")
                cut = part.rfind(" ")
                part = part[:cut+1] if cut > 0 else part if not page else ""
            if part or not text:
                page.append(kind+part)
                size += len(part.encode())+2
            text = text[len(part):]
            if not text:
                break
            done.append("\n".join(page))
            page, size = [], 0
    return done+["\n".join(page)]


def show(turns, wanted=None):
    """Header G, busy, page, pages. Then lines led by Q, A or E. Without a wanted page the last question."""
    sheets, first = [], 0
    for turn in turns:
        first = len(sheets)
        sheets += pages(turn)
    page = first if wanted is None else min(wanted, max(0, len(sheets)-1))
    busy = bool(turns) and turns[-1]["state"] == "busy"
    return f"G\t{int(busy)}\t{page}\t{len(sheets)}"+("\n"+sheets[page] if sheets else "")


def command(dev, text):
    """chat, chat PAGE, chat new, say PART TEXT, ask PARTS. Quick, because every other request waits meanwhile."""
    saved = store()
    if not saved.get("refresh"):
        dev.pop("chat", None)
        return "E\t"+(AGAIN if saved.get("model") else "ChatGPT zuerst im Dashboard unter „ChatGPT“ verbinden.")
    chat = dev.get("chat")
    if not chat or chat["uid"] != saved["uid"] or time.monotonic()-chat["used"] > KEEP:
        chat = dev["chat"] = dict(uid=saved["uid"], turns=[], parts=[], used=0)
    chat["used"] = time.monotonic()
    turns = chat["turns"]
    if text == "chat":
        return show(turns)
    if text == "chat new":
        forget(dev)
        return show([])
    if text.startswith("chat "):
        return show(turns, int(text[5:]))
    name, number, *rest = text.split(" ", 2)
    number = int(number)
    if name == "say":
        if number > len(chat["parts"]) or number >= QUESTION:
            raise ValueError()
        chat["parts"][number:] = rest
        return "OK"
    question = "".join(chat["parts"]).strip()[:QUESTION]
    if number != len(chat["parts"]) or not question:
        raise ValueError()
    if turns and turns[-1]["state"] == "busy":
        return "E\tDie letzte Antwort läuft noch."
    chat["parts"] = []
    workers.submit(answer, *ask(turns, question))
    return show(turns)


def forget(dev):
    for turn in (dev.pop("chat", None) or {}).get("turns", []):
        turn["stop"] = True


# Dashboard

def form(action, inner, **hidden):
    fields = "".join(f'<input type="hidden" name="{k}" value="{escape(str(v))}">' for k, v in dict(hidden, csrf=csrf, action=action).items())
    return f'<form method="post">{fields}{inner}</form>'


def alert(text):
    return f"<p role='alert'>{escape(text)}</p>"


def render(content=""):
    saved = store()
    if not saved.get("refresh"):
        buttons = form("connect", '<button class="gpt">Mit ChatGPT fortfahren</button>')
        if saved.get("client"):
            buttons += form("other", '<button class="secondary">Mit anderem Konto anmelden</button>')
        card = ("<h2>Deinen ChatGPT-Tarif nutzen</h2><p>Fragen vom W995 laufen über das Kontingent deines ChatGPT-Tarifs. "
                "RetroHub braucht keinen API-Schlüssel und sieht deine bisherigen Chats nicht.</p>"
                +(alert(AGAIN) if saved.get("model") else "")+f'<div class="row">{buttons}</div>')
    else:
        options = "".join(f'<option value="{escape(m["slug"])}"{" selected" if m["slug"] == saved["model"] else ""}>{escape(m["name"])}</option>'
                          for m in saved["models"])
        card = (f'<div class="top"><h2>Dein Tarif</h2>{pill("Verbunden", "good")}</div><p><b>{escape(saved["email"])}</b><br>Nutzt deinen ChatGPT-Tarif · '
                '<a href="https://chatgpt.com/settings/usage" target="_blank" rel="noreferrer">Nutzung verwalten ↗</a></p>')
        if options:
            card += form("model", f'<label for="m">Modell</label><div class="row"><select id="m" name="slug">{options}</select>'
                         '<button class="secondary">Speichern</button></div>')
            card += form("test", '<label for="q">Testfrage</label><div class="row"><input id="q" type="text" name="q" required '
                         f'maxlength="{QUESTION}" value="Antworte nur mit: Hallo W995!"><button>Fragen</button></div>'
                         "<small>Die Antwort kann eine Minute dauern.</small>")
        card += ('<div class="row list">'+form("models", '<button class="secondary">Modelle neu laden</button>')
                 +confirm("Abmelden", "ChatGPT am W995 geht danach erst nach neuer Anmeldung wieder.",
                      form("leave", '<button class="danger">Jetzt abmelden</button>'))+"</div>")
    return page("/chatgpt", "ChatGPT", "Am gekoppelten W995 fragen und die Antwort dort lesen.",
        (f"<main>{content}</main>" if content else "")+f"<article>{card}</article>",
        "Fragen und der laufende Chat gehen zur Beantwortung an OpenAI. Für aktuelle Themen sucht ChatGPT im Internet. RetroHub hält den Chat nur im Arbeitsspeicher: "
        "Er verschwindet nach sechs Stunden ohne Nutzung, beim Neustart oder mit „Neuer Chat“. Antworten können falsch sein. Tarifnutzung über „Sign in with ChatGPT“ ist bei OpenAI eine Vorschau.")


def act(action, fields):
    """Returns page content, or None after a change."""
    if action in ("connect", "other"):
        return ('<h2>Anmelden</h2><ol><li>'
                f'<a class="gpt" href="{escape(begin(action == "other"))}" target="_blank" rel="noreferrer">Bei OpenAI anmelden ↗</a>'
                "<br>In einem neuen Tab anmelden und die Nutzung deines Tarifs erlauben.</li>"
                "<li>Danach meldet der Browser, dass die Seite <b>nicht erreichbar</b> ist. Das ist richtig so.</li>"
                "<li>Die vollständige Adresse aus der Adresszeile dieses Tabs kopieren. Sie beginnt mit <b>http://127.0.0.1:1455</b>. "
                "Hier einfügen:"
                +form("finish", '<div class="row"><input type="text" name="address" required maxlength="6000" autocomplete="off" '
                      'aria-label="Adresse aus dem Browser"><button>Verbinden</button></div>')
                +"</li></ol><p>15 Minuten gültig. Die Adresse niemandem schicken.</p>")
    if action == "finish":
        finish(fields.get("address", ""))
        models()
        return ("<h2>Du nutzt jetzt deinen ChatGPT-Tarif</h2><p>Stelle unten eine Testfrage. Am gekoppelten W995 steht ChatGPT im Menü. "
                "Jeder mit entsperrtem Handy kann dort fragen und den laufenden Chat lesen.</p>")
    if action == "models":
        models()
        return None
    if action == "model":
        with lock:
            saved = store()
            if saved.get("refresh") and fields.get("slug") in [m["slug"] for m in saved["models"]]:
                store(dict(saved, model=fields["slug"]))
        return None
    if action == "test":
        question = " ".join(fields.get("q", "").split())[:QUESTION]
        if not question:
            return alert("Bitte eine Frage eingeben.")
        turn, messages = ask([], question)
        answer(turn, messages)
        text = f'<h2>{escape(question)}</h2><p class="answer">{escape(tidy(turn["a"]))}</p>' if turn["a"] else ""
        if turn.get("offline"):
            text += alert("Ohne Internet beantwortet: OpenAI erlaubt mit diesem Modell oder Konto keine Websuche. Probiere ein anderes Modell.")
        return text+(alert(turn["error"]) if turn["error"] else "")
    if action == "leave":
        return None if leave() else alert("In RetroHub abgemeldet. OpenAI hat das nicht bestätigt. Entferne RetroHub in den ChatGPT-Einstellungen.")
    return alert("Unbekannte Aktion.")


def handle(fields):
    if fields is None:
        return render()
    if not secrets.compare_digest(fields.get("csrf", "").encode(), csrf.encode()):
        return Response(status_code=403)
    try:
        content = act(fields.get("action"), fields)
    except Trouble as error:
        content = alert(str(error))
    except (OSError, ValueError, KeyError, TypeError):
        content = alert("OpenAI ist gerade nicht erreichbar oder hat unerwartet geantwortet. Bitte gleich noch einmal versuchen.")
    return RedirectResponse("/chatgpt", status_code=303) if content is None else render(content)


def routes(authorized):
    router = APIRouter()

    @router.api_route("/chatgpt", methods=["GET", "POST"])
    async def chatgpt(request: Request):
        if not authorized(request):
            return Response(status_code=403)
        fields = None
        if request.method == "POST":
            if request.headers.get("content-type") != "application/x-www-form-urlencoded":
                return Response(status_code=415)
            fields = {k: v[0] for k, v in parse_qs((await request.body()).decode("ascii", "replace")).items()}
        return await run_in_threadpool(handle, fields)

    return router
