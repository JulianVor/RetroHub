"""Single operator HTTPS dashboard. Loopback preview keeps grants in browser-bound RAM."""
import json
import os
import re
import secrets
import sqlite3
import time
from contextlib import closing
from datetime import date
from html import escape
from pathlib import Path
from threading import RLock
from urllib.parse import parse_qs

from cryptography.fernet import Fernet
from fastapi import APIRouter, Request, Response
from fastapi.responses import RedirectResponse
from google.oauth2.credentials import Credentials
from google.auth.transport.requests import AuthorizedSession
from google_auth_oauthlib.flow import Flow
from starlette.concurrency import run_in_threadpool

from planner.google import CONTACTS, OWN_PHOTOS, PHOTOS, Planner, SCOPES
from . import contacts, device, photos, remember
from .layout import page, pill

LOCAL = "http://127.0.0.1:18767"
CALLBACK = "/google/callback"
SERVICES = {"calendar": ("Kalender", SCOPES[:2]), "tasks": ("Tasks", SCOPES[2:]),
            "contacts": ("Kontakte", [CONTACTS]), "photos": ("Fotos", [PHOTOS, OWN_PHOTOS])}
BACK = ' <a href="/integrations">Abbrechen</a>'
CARDS = {"calendar": ("Termine für sieben Tage lesen. Deine Kalender bleiben unverändert.", "Kalender öffnen"),
         "tasks": ("Listen und offene Aufgaben ansehen. Abhaken erst nach Bestätigung. Google erteilt dafür Schreibzugriff auf Tasks.", "Listen öffnen"),
         "contacts": ("Kontakte lesen und auf Wunsch einzeln im Telefonbuch des W995 anlegen. Bei Google bleibt alles unverändert.", "Kontakte öffnen"),
         "photos": ("Fotos vom W995 zu Google Fotos hochladen, ins Album „Sony Ericsson W995“. Am W995 lassen sich genau diese hochgeladenen Fotos wieder ansehen. Andere Fotos bei Google sieht RetroHub nicht, löschen kann es keine.", "Stand ansehen")}
sessions = {}
lock = RLock()


def settings(local):
    origin = LOCAL if local else os.getenv("RH_ORIGIN", "").rstrip("/")
    if not local and not re.fullmatch(r"https://[a-zA-Z0-9.-]+(:[0-9]+)?", origin):
        return None
    path = Path.home()/".retrohub"/"google.json" if local else Path("/run/secrets/google_client")
    try:
        if path.stat().st_size > 32768:
            return None
        web = json.loads(path.read_bytes())["web"]
        if origin+CALLBACK not in web["redirect_uris"]:
            return None
        if not local:
            cipher()
        return dict(client_id=web["client_id"], client_secret=web["client_secret"],
                    auth_uri="https://accounts.google.com/o/oauth2/auth",
                    token_uri="https://oauth2.googleapis.com/token", redirect_uris=[origin+CALLBACK])
    except (OSError, KeyError, TypeError, ValueError):
        return None


def cipher():
    return Fernet(Path("/run/secrets/google_key").read_bytes().strip())


def grants(session, new=None):
    if session["local"]:
        if new is not None:
            session["links"] = new
        return session.get("links", {})
    with closing(sqlite3.connect(os.getenv("RH_DB", "retrohub.sqlite"))) as db, db:
        db.execute("CREATE TABLE IF NOT EXISTS google_links(id INTEGER PRIMARY KEY, payload BLOB)")
        if new is not None:
            token = cipher().encrypt(json.dumps(new).encode())
            db.execute("INSERT OR REPLACE INTO google_links VALUES(1,?)", (token,))
            return new
        row = db.execute("SELECT payload FROM google_links WHERE id=1").fetchone()
        return json.loads(cipher().decrypt(row[0])) if row else {}


_phone = None


def phone():
    """The one server pairing, independent of browser sessions. Call under lock."""
    global _phone
    if _phone is None:
        _phone = remember.restore_server()
    try:
        _phone["links"] = grants(_phone)
    except Exception:
        _phone["links"] = {}  # Without the Google key weather still works.
    return _phone


def holder(session):
    if session["local"]:
        return session
    shared = phone()
    shared["csrf"] = session["csrf"]
    return shared


def state(request):
    """Phone and Google links for the start page, without starting a session."""
    local=request.scope.get("retrohub_local",False)
    with lock:
        if local:
            session=sessions.get(request.cookies.get("rh-preview",""),dict(local=True))
            links=grants(session)
        else:
            session=phone()
            links=session["links"]
        dev=device.active(session)
        return dev and dict(dev), dict(links)


def begin(config, key, session):
    scopes = ["openid", "https://www.googleapis.com/auth/userinfo.email", *SERVICES[key][1]]
    flow = Flow.from_client_config({"web":config}, scopes, autogenerate_code_verifier=True)
    flow.redirect_uri = config["redirect_uris"][0]
    url, state = flow.authorization_url(access_type="offline", prompt="select_account consent",
                                         include_granted_scopes="false")
    session["pending"] = (state, time.monotonic()+300, key, flow)
    return RedirectResponse(url, status_code=303)


def exchange(flow, code):
    flow.fetch_token(code=code, timeout=12)
    credentials = flow.credentials
    if not set(flow.oauth2session.scope).issubset(credentials.granted_scopes or []):
        raise PermissionError()
    if not credentials.refresh_token:
        raise PermissionError()
    with AuthorizedSession(credentials) as client:
        user = Planner(client).request("https://openidconnect.googleapis.com/v1/userinfo")
    if not user.get("email_verified") or not user.get("email"):
        raise PermissionError()
    return dict(email=user["email"], linked=date.today().strftime("%d.%m.%Y"),
                active=True, refresh=credentials.refresh_token, uid=secrets.token_hex(16))


def callback(session, params):
    pending = session.pop("pending", None)
    if not pending or pending[1]<time.monotonic() or not secrets.compare_digest(
            pending[0].encode(), params.get("state","").encode()):
        return Response(status_code=403)
    _, _, key, flow = pending
    if params.get("code") and not params.get("error"):
        link = exchange(flow, params["code"])
        links = grants(session)
        if key in links:
            return Response(status_code=409)
        links[key] = link
        grants(session, links)
    else:
        session["notice"] = "Google-Anmeldung abgebrochen. Es wurde kein Konto verbunden."
    return RedirectResponse("/integrations", status_code=303)


def form(session, key, action, label, value="", style=""):
    return (f'<form method="post" action="/integrations"><input type="hidden" name="csrf" value="{session["csrf"]}">'
            f'<input type="hidden" name="service" value="{key}"><input type="hidden" name="value" value="{value}">'
            f'<button class="{style}" name="action" value="{action}">{label}</button></form>')


def render(session, config, content=""):
    links = grants(session)
    blocks = []
    for key, (kind, _) in SERVICES.items():
        link = links.get(key)
        state = pill(*(("Aktiv","good") if link["active"] else ("Pausiert","warn")) if link else ("Nicht verbunden",))
        description, opening = CARDS[key]
        account = ""
        if link:
            account = f'<p><b>{escape(link["email"])}</b><small>Verknüpft am {link["linked"]}</small></p>'
            buttons = form(session,key,"toggle","Deaktivieren" if link["active"] else "Aktivieren",link["uid"],"secondary")
            buttons += form(session,key,"unlink","Trennen",link["uid"],"danger")
            if link["active"]:
                buttons = form(session,key,"open",opening,link["uid"])+buttons
        elif config:
            buttons = form(session,key,"connect","Mit Google verbinden")
        else:
            buttons = '<a href="#setup">Einrichtung anzeigen ↓</a>'
        blocks.append(f'<article><div class="top"><h2>Google {kind}</h2>{state}</div>'
                      f'<p>{description}</p>{account}<div class="row end">{buttons}</div></article>')
    setup = ""
    if not config:
        target = LOCAL+CALLBACK if session["local"] else escape(os.getenv("RH_ORIGIN","https://deine-domain.example"))+CALLBACK
        dest = "im Benutzerordner unter .retrohub/google.json" if session["local"] else "als Docker-Secret google_client"
        setup = f"""<article id="setup"><h2>Google einmalig einrichten</h2>
        <p>Aktiviere Calendar API, Tasks API, People API und Photos Library API für die gewünschten Dienste im eigenen Google-Projekt. Hinterlege dein Konto als Testnutzer.
        Erstelle einen OAuth-Client vom Typ <b>Webanwendung</b> mit dieser Weiterleitungsadresse.</p>
        <code>{target}</code><p>Speichere die heruntergeladene JSON-Datei {dest}. Lade diese Seite anschließend neu.</p>
        <a href="https://console.cloud.google.com/auth/clients">Google Cloud Console öffnen ↗</a></article>"""
    note = escape(session.pop("notice",""))
    return page("/integrations","W995 &amp; Konten","Handy koppeln, Google-Dienste verbinden und für das Handy freigeben.",
        '<a class="button secondary" href="/menu">Hauptmenü anpassen →</a>'
        f"<output>{note}</output><main>{content}</main>{device.panel(holder(session))}"
        f'<h2>Google-Dienste</h2><div class="grid">{"".join(blocks)}</div>{setup}',
        'Deaktivieren pausiert einen Dienst. Trennen löscht die Verbindung in RetroHub. Die Freigabe bei Google kannst du unter '
        '<a href="https://myaccount.google.com/connections">Kontozugriff</a> widerrufen. Das kann alle Dienste betreffen.')


def read_view(session, config, key, action, value, link):
    uid = link["uid"]
    def button(action,label,value):
        return form(session,key,action,label,value)
    if key=="photos":
        if uid!=value or action not in ("open","forget","forgotten"):
            raise ValueError()
        if action=="forget":
            return ("<h2>Merkliste löschen?</h2><p>Bei Google bleibt alles erhalten. Beim nächsten Abgleich überträgt das W995 alle Fotos erneut.</p>"
                    +button("forgotten","Merkliste löschen",value)+BACK)
        if action=="forgotten":
            photos.forget(link)
        count,last=photos.summary(link)
        return (f"<h2>{count} Fotos hochgeladen</h2>"+(f"<p>Zuletzt am {last}</p>" if last else "<p>Am W995 „Fotos“ öffnen, um den Abgleich zu starten.</p>")
                +(button("forget","Merkliste löschen …",value) if count else ""))
    if action=="open":
        if uid!=value:
            raise ValueError()
        creds=Credentials(None,refresh_token=link["refresh"], token_uri=config["token_uri"],
                          client_id=config["client_id"], client_secret=config["client_secret"])
        api=Planner(AuthorizedSession(creds,max_refresh_attempts=0))
        if key=="contacts":
            try:
                rows=contacts.load(api)
            except Exception as error:
                return f"<p>{escape(contacts.trouble(error))}</p>"
            return f"<h2>{len(rows)} Kontakte</h2>"+"".join(
                f'<div class="row list"><b>{escape(p["name"])}</b><small>{escape(next((v[2] for v in p["lines"] if v[0] in "TE"),""))}</small></div>' for p in rows)
        sources=api.sources(SERVICES[key][0])
        view=dict(uid=uid,api=api,sources=sources,choices={})
        session["view"]=view
        html="<h2>Kalender auswählen</h2>" if key=="calendar" else "<h2>Aufgabenliste auswählen</h2>"
        for source in sources:
            ref=secrets.token_hex(12)
            view["choices"][ref]=source
            html+=form(session,key,"load",escape(source.name),ref,"place")
        return html if sources else "<p>Keine Einträge gefunden.</p>"
    view=session["view"]
    if view["uid"]!=uid:
        raise ValueError()
    api=view["api"]
    if action=="confirm":
        task=view["tasks"][value]
        view["confirm"]=value
        return (f'<h2>Aufgabe wirklich abhaken?</h2><p>{escape(view["source"].name)} · {escape(task.title)}</p>'
                +button("complete","Bei Google abhaken",value)+BACK)
    if action=="complete":
        if view.pop("confirm",None)!=value:
            raise ValueError()
        api.complete(view["source"],view["tasks"].pop(value))
        session.pop("view")
        session["notice"]="Aufgabe bei Google abgehakt."
        return ""
    if action!="load":
        raise ValueError()
    source=view["choices"][value]
    entries=api.load(source)
    view.update(source=source,tasks={},confirm=None)
    html=f"<h2>{escape(source.name)}</h2>"
    if key=="calendar":
        html+="<p>Nächste sieben Tage · Berliner Zeit</p>"
    for item in entries:
        html+=f'<div class="row list"><small>{escape(item.when)}</small><b>{escape(item.title)}</b>'
        if item.task_id and item.etag:
            ref=secrets.token_hex(12)
            view["tasks"][ref]=item
            html+=button("confirm","Abhaken …",ref)
        html+="</div>"
    return html if entries else html+"<p>Keine Einträge.</p>"


def handle(session, path, params, fields):
    config=settings(session["local"])
    if path==CALLBACK:
        return callback(session,params)
    if fields is None:
        return render(session,config)
    if fields.get("csrf")!=session["csrf"]:
        return Response(status_code=403)
    key,action,value=fields["service"],fields["action"],fields.get("value","")
    if key=="device":
        target=holder(session)
        device.change(target,action,fields)
        if target is not session and "notice" in target:
            session["notice"]=target.pop("notice")
        return RedirectResponse("/integrations",status_code=303)
    links=grants(session)
    if key not in SERVICES:
        return Response(status_code=400)
    if action=="connect" and config and key not in links:
        return begin(config,key,session)
    link=links[key]
    if action in ("toggle","unlink","remove") and value==link["uid"]:
        if action=="unlink":
            return render(session,config,"<h2>Verbindung lokal löschen?</h2><p>Google-Daten bleiben erhalten.</p>"
                          +form(session,key,"remove","Verbindung löschen",value,"danger")+BACK)
        if session["local"]:
            remember.revoke(session)
        else:
            device.drop(phone(),key)
        if action=="toggle":
            link["active"]=not link["active"]
        else:
            del links[key]
        grants(session,links)
        for other in sessions.values():
            other.pop("view",None)
        return RedirectResponse("/integrations",status_code=303)
    if not config or not link["active"]:
        return Response(status_code=403)
    content=read_view(session,config,key,action,value,link)
    if action=="complete":
        return RedirectResponse("/integrations",status_code=303)
    return render(session,config,content)


def dispatch(request, fields):
    local=request.scope.get("retrohub_local",False)
    name="rh-preview" if local else "__Host-rh"
    sid=request.cookies.get(name,"")
    with lock:
        now=time.monotonic()
        for k in list(sessions):
            if sessions[k]["until"]<now:
                del sessions[k]
        if sid not in sessions or sessions[sid]["local"]!=local:
            if fields is not None or request.url.path==CALLBACK:
                return Response(status_code=403)
            if len(sessions)>=24:
                sessions.pop(next(k for k,v in sessions.items() if not v.get("device",{}).get("remembered")))
            sid=secrets.token_hex(32)
            sessions[sid]=dict(local=local,csrf=secrets.token_hex(24))
        session=sessions[sid]
        if local:
            session["owner"]=sid
        if not session.get("device",{}).get("remembered"):
            session["until"]=now+1800
        try:
            response=handle(session,request.url.path,request.query_params,fields)
        except Exception:
            session.pop("view",None)
            session["notice"]="Google-Anfrage fehlgeschlagen. Berechtigungen prüfen und Daten vor weiteren Änderungen neu laden."
            if fields is None and request.url.path!=CALLBACK:
                return Response("Verbindungsspeicher prüfen.",status_code=503)
            response=RedirectResponse("/integrations",status_code=303)
        response.set_cookie(name,sid,max_age=31536000 if session.get("device",{}).get("remembered") else None,httponly=True,secure=not local,samesite="lax",path="/")
        return response


def routes(authorized):
    router=APIRouter()

    @router.api_route("/integrations",methods=["GET","POST"])
    @router.get(CALLBACK)
    async def connections(request: Request):
        if not authorized(request):
            return Response(status_code=403)
        fields=None
        if request.method=="POST":
            if request.headers.get("content-type")!="application/x-www-form-urlencoded":
                return Response(status_code=415)
            fields={k:v[0] for k,v in parse_qs((await request.body()).decode("ascii","replace")).items()}
        return await run_in_threadpool(dispatch,request,fields)

    return router
