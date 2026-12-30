"""W995 local sessions. All operations run under the dashboard session lock."""
import asyncio
import secrets
from concurrent.futures import ThreadPoolExecutor
import struct
import re
from datetime import datetime
from planner.google import BERLIN
import segno
from . import cells, chatgpt, contacts, launcher, maps, photos, podcasts, remember, transit, weather
from .layout import confirm, pill
import time

from cryptography.exceptions import InvalidTag
from cryptography.hazmat.primitives.ciphers.aead import AESGCMSIV
from google.auth.transport.requests import AuthorizedSession
from google.oauth2.credentials import Credentials
from fastapi import Response
from starlette.concurrency import run_in_threadpool

from planner.google import Planner

LABELS = {"calendar": ("Kalender", "Termine lesen"), "tasks": ("Tasks", "Aufgaben lesen und abhaken"),
          "contacts": ("Kontakte", "Kontakte lesen"), "photos": ("Fotos", "Fotos hochladen und wieder ansehen")}
AAD = b"RetroHub W995 /v1/sync 1"
PAGE = 6
BULK = photos.CHUNK+64  # Photo parts. Everything else fits into 128 bytes.


def active(session):
    dev = session.get("device")
    if dev and time.monotonic() >= dev["expires"]:
        session.pop("device")
        return None
    return dev


def change(session, action, fields):
    dev = active(session)
    if action == "pair" and not dev:
        session["device"] = dict(key=AESGCMSIV.generate_key(bit_length=128),
            expires=time.monotonic()+300, counter=0, verified=False, attempts=0,
            allowed={k:v["uid"] for k,v in session.get("links",{}).items() if v["active"]})
    elif action == "revoke":
        remember.revoke(session)
    elif action == "grant" and dev and dev["verified"]:
        key = fields.get("target")
        link = session.get("links", {}).get(key)
        if (key not in LABELS or not link or not link["active"]
                or key in dev["allowed"] or fields.get("uid") != link["uid"]
                or not dev.get("grant_id") or fields.get("device_id") != dev["grant_id"]):
            session["notice"] = "Freigabe nicht mehr gültig. Bitte neu laden."
            return
        allowed = dict(dev["allowed"], **{key: link["uid"]})
        if dev.get("remembered"):
            try:
                remember.save(session, dict(dev, allowed=allowed))
            except Exception:
                session["notice"] = "Freigabe nicht gespeichert. Speicher prüfen."
                return
        dev["allowed"] = allowed
        session["notice"] = "Dienst auf dem W995 freigegeben."
    elif action == "verify" and dev and dev.get("proof") and not dev["verified"]:
        dev["attempts"] += 1
        if secrets.compare_digest(dev["proof"].encode(), fields.get("proof","").encode()):
            if fields.get("remember")=="yes":
                try:
                    remember.save(session,dev,first=True)
                except Exception:
                    session["notice"]="Speichern fehlgeschlagen. Bestehende Kopplung im ursprünglichen Browser widerrufen oder Speicher prüfen."
                    return
                dev["remembered"]=True
            dev["verified"] = True
            dev.pop("proof")
            dev["expires"] = float("inf") if dev.get("remembered") else time.monotonic()+1800
            session["until"] = dev["expires"]
        else:
            session["notice"]="Prüfzahl falsch. Nach drei Fehlversuchen ist eine neue Kopplung nötig."
            if dev["attempts"] >= 3:
                session.pop("device")


def drop(session, service):
    """Withdraw one service on the server. Weather and the pairing itself stay."""
    dev = active(session)
    if not dev or service not in dev["allowed"]:
        return
    allowed = {k: v for k, v in dev["allowed"].items() if k != service}
    if dev.get("remembered"):
        remember.save(session, dict(dev, allowed=allowed))
    dev["allowed"] = allowed
    dev.get("previews", {}).pop(service, None)
    if service=="contacts":
        dev.pop("people", None)
    if service=="photos":
        dev.pop("photo", None)
        dev.pop("gallery", None)
        dev.pop("local", None)


def panel(session):
    def button(action,label,more="",look=""):
        return (f'<form method="post" action="/integrations"><input type="hidden" name="csrf" value="{session["csrf"]}">'
                f'<input type="hidden" name="service" value="device">{more}<button class="{look}" name="action" value="{action}">{label}</button></form>')
    dev=active(session)
    state=pill("Nicht gekoppelt","warn") if not dev else pill("Verbunden","good") if dev["verified"] else pill("Kopplung läuft","warn")
    html=f'<article><div class="top"><h2>W995 · Gerätefreigabe</h2>{state}</div>'
    if not dev:
        html+='<p>Die Kopplung gibt dem Handy wahlweise dauerhaft oder für 30 Minuten Zugriff auf Wetter, Abfahrten, ein verbundenes ChatGPT und die jetzt aktiven Google-Dienste, einschließlich Abhaken bei Tasks. Google-Dienste lassen sich auch später freigeben.</p>'
        html+=button("pair","W995 koppeln")
    else:
        if dev.get("remembered"):
            html+='<p>Die Verbindung bleibt auch nach einem Neustart bestehen. Wetter, Abfahrten und ein verbundenes ChatGPT sind immer dabei.</p>'
        elif dev["verified"]:
            html+=f'<p>Noch {(int(dev["expires"]-time.monotonic())+59)//60} Minuten. Wetter, Abfahrten und ein verbundenes ChatGPT sind immer dabei.</p>'
        else:
            digits=" ".join("%05d"%n for n in struct.unpack(">8H",dev["key"]))
            if not dev.get("proof"):
                qr=segno.make_qr(digits.replace(" ",""),error="m").svg_inline(scale=8,light="white")
                html+='<p>Am W995 „W995 koppeln“ und „QR scannen“ wählen. Fünf Minuten gültig. Code geheim halten.</p>'+qr
                html+='<details><summary>40 Ziffern manuell eingeben</summary><code>'+digits+'</code></details>'
            guard=("Windows schützt Schlüssel und Google-Zugänge. Dieser Browser bleibt angemeldet." if session["local"]
                   else "Der Server speichert den Schlüssel verschlüsselt.")
            html+=button("verify","Freigeben",'<label>Prüfzahl vom Handy<input type="text" name="proof" inputmode="numeric" pattern="[0-9]{6}" maxlength="6" required autocomplete="off"></label><label class="line"><input type="checkbox" name="remember" value="yes"><span><b>Dauerhaft verbinden</b><small>Jeder mit entsperrtem Handy kann auf die freigegebenen Dienste zugreifen und Aufgaben abhaken. Das Handy speichert den Schlüssel. '+guard+'</small></span></label>')
        if dev["verified"]:
            if "grant_id" not in dev:
                dev["grant_id"] = secrets.token_hex(16)
            for key, (label, access) in LABELS.items():
                link = session.get("links", {}).get(key)
                if key in dev["allowed"]:
                    end = pill("Freigegeben", "good")
                elif not link or not link["active"]:
                    end = pill("Pausiert" if link else "Unten verbinden")
                else:
                    end = button("grant", label+" für W995 freigeben",
                        f'<input type="hidden" name="target" value="{key}">'
                        f'<input type="hidden" name="uid" value="{link["uid"]}">'
                        f'<input type="hidden" name="device_id" value="{dev["grant_id"]}">')
                html += f'<div class="row list"><b>{label}<small>{access}</small></b>{end}</div>'
            html += '<div class="list">'+confirm("Kopplung aufheben", "Das Handy verliert sofort jeden Zugriff und muss neu gekoppelt werden.",
                                            button("revoke", "Jetzt aufheben", look="danger"))+"</div>"
        else:
            html+='<p></p>'+button("revoke","Abbrechen",look="secondary")
    return html+"</article>"


def api_for(config, link):
    creds=Credentials(None,refresh_token=link["refresh"], token_uri=config["token_uri"],
                      client_id=config["client_id"], client_secret=config["client_secret"])
    return Planner(AuthorizedSession(creds,max_refresh_attempts=0))


def clean(text):
    return " ".join(text.split())[:150]


def load_source(dev, source):
    rows = dev["api"].load(source)
    dev.setdefault("last", {})[dev["service"]] = source.id
    dev.update(source=source, rows=rows, name=source.name,
               mode="T" if dev["service"]=="tasks" else "C")


def window(dev, start):
    rows = dev["rows"]
    if start < 0 or (start and start >= len(rows)):
        raise ValueError()
    lines = [f'{dev["mode"]}\t{start}\t{len(rows)}\t{clean(dev["name"])}']
    size = len(lines[0].encode())
    refs = {}
    for item in rows[start:start+24]:
        ref = secrets.token_hex(12)
        if dev["mode"]=="S":
            line = ref+"\t"+clean(item.name)
        else:
            when = "" if dev["mode"]=="T" and item.when=="Ohne Datum" else clean(item.when)
            line = ref+"\t"+when+"\t"+clean(item.title)
            if dev["mode"]=="D":
                line += "\t"+dev["day_colors"][start+len(refs)]
        size += len(line.encode())+1
        if size > 4550:
            break
        refs[ref] = item
        lines.append(line)
    dev.update(refs=refs, issued=time.monotonic(), offset=start)
    return "\n".join(lines)


def page(dev, number):
    rows=dev["rows"]
    start=number*PAGE
    if number<0 or (number and start>=len(rows)):
        raise ValueError()
    dev["refs"]={}
    lines=[f'{dev["mode"]}\t{number}\t{int(start+PAGE<len(rows))}\t{clean(dev["name"])}']
    for item in rows[start:start+PAGE]:
        ref=secrets.token_hex(12)
        dev["refs"][ref]=item
        if dev["mode"]=="S":
            lines.append(ref+"\t"+clean(item.name))
        else:
            lines.append(ref+"\t"+clean(item.when)+"\t"+clean(item.title))
    dev["issued"]=time.monotonic()
    return "\n".join(lines)


def month_view(dev, api, value):
    today = datetime.now(BERLIN)
    first = (today.replace(day=1,hour=0,minute=0,second=0,microsecond=0) if value=="0"
             else datetime.strptime(value,"%Y%m").replace(tzinfo=BERLIN))
    if not 1900<=first.year<=2100:
        raise ValueError()
    stop = first.replace(year=first.year+first.month//12,month=first.month%12+1)
    sources = api.sources("Kalender")
    days = api.month(sources,first,stop)
    now = today.day if first.date()==today.date().replace(day=1) else 0
    lines=[f"M\t{first:%Y%m}\t{first.weekday()}\t{now}"]
    for day in days:
        colors={}
        for _,_,src,_,_ in day:
            colors[src.id]=src.color[1:] if re.fullmatch("#[0-9a-fA-F]{6}",src.color) else "4285f4"
        fields=[str(len(day)),",".join(list(colors.values())[:4])]
        for _,_,src,stamp,item in day[:2]:
            label=clean(stamp+" "+item.title)
            if len(label.encode())>44:
                label=label.encode()[:41].decode("utf8","ignore")+"..."
            fields.extend([colors[src.id],label])
        lines.append("\t".join(fields))
    dev.update(service="calendar",api=api,modern=True,sources=sources,mode="M",refs={},
               month_days=days,month_number=first.month,issued=time.monotonic())
    return "\n".join(lines)


_readers = ThreadPoolExecutor(max_workers=2, thread_name_prefix="retrohub-start")
WARM_SECONDS = 90


def _prepare(config, service, link, last):
    # A worker has its own Google session and view. It never mutates the live device.
    view = dict(verified=True, allowed={service: link["uid"]}, last=last)
    command = "month 0" if service=="calendar" else "open tasks"
    reply = operate({"links": {service: link}}, view, command, config)
    view.pop("allowed")
    view.pop("verified")
    view.pop("last")
    return view, reply


def warm(session, dev, config):
    now = time.monotonic()
    jobs = dev.setdefault("previews", {})
    for service in ("calendar", "tasks"):
        link = session.get("links", {}).get(service)
        if not link or not link["active"] or dev["allowed"].get(service)!=link["uid"]:
            continue
        old = jobs.get(service)
        if old and (not old[2].done() or now-old[0]<10):
            continue
        future = _readers.submit(_prepare, config, service, dict(link), dict(dev.get("last",{})))
        jobs[service] = (now,link["uid"],future)
    return "OK"


def locked(session, dev, service):
    link=session.get("links",{}).get(service)
    if not link or not link["active"]:
        return "E\tAm PC Google-Dienst verbinden und für W995 freigeben."
    if dev["allowed"].get(service)!=link["uid"]:
        return "E\tAm PC unter Gerätefreigabe für W995 freigeben."
    return None


def operate(session,dev,command,config):
    if command=="pair" and not dev["verified"]:
        dev["proof"]="%06d"%secrets.randbelow(1000000)
        return "P\t"+dev["proof"]
    if not dev["verified"]:
        return "E\tAm PC freigeben."
    if command=="status":
        return "REMEMBER" if dev.get("remembered") else "TEMP"
    if command=="close":
        remember.revoke(session)
        return "OK"
    if command=="menu":
        return "MENU "+launcher.settings()[1]
    if command=="warm":
        chatgpt.keep()
        return warm(session,dev,config) if dev.get("remembered") else "E\tNur dauerhaft gekoppelt."
    if command in ("weather","weather all"):
        result=weather.forecasts() if command=="weather all" else weather.forecast(True)
        if result.status_code==404:
            return "NOPLACE"
        return result.body.decode("utf8") if result.status_code==200 else "E\tWetter nicht verfügbar."
    if command=="pod" or command.startswith("pod "):
        return podcasts.command(dev,command)
    if command=="map" or command.startswith("map "):
        return maps.command(command)
    if command.startswith("home "):
        from . import home
        return home.command(dev, command)
    target = None
    if command.startswith(("dest ", "to ")):
        from . import targets
        if command.startswith("dest "):
            return targets.menu(dev, command)
        picked = re.fullmatch(r"to ([0-9a-f]{12}) ([0-9]{1,4}) (bus 3|stop [0-9]{1,2}|(?:rides|ridepage) .+)", command)
        if not picked:
            return targets.EXPIRED
        target = targets.selected(dev, picked[1], int(picked[2]))
        if not target:
            return targets.EXPIRED
        command = picked[3]
    if command.startswith(("stops ", "stops2 ", "rides ", "ridepage ")):
        from . import map_stops
        return map_stops.command(dev, command, target)
    if command=="bus 3" or command.startswith("fav "):
        from . import favorites
        return favorites.command(dev, command, target)
    if command=="bus":
        return transit.board()
    if command=="bus 2":
        return transit.preview()
    cell=re.fullmatch(r"cell ([0-9]{3}) ([0-9]{1,3}) ([0-9A-Fa-f]{1,8}) ([0-9A-Fa-f]{1,8})",command)
    if cell:
        return cells.command(*cell.groups())
    near=re.fullmatch(r"near (-?[0-9]{1,8}) (-?[0-9]{1,8}) ([0-9]{1,5})",command)
    if near:
        lat,lon,accuracy=(int(n) for n in near.groups())
        if abs(lat)>8500000 or abs(lon)>18000000:
            return "E\tStandort ungültig."
        # Only in memory, so that the phone can open one of these stops.
        text,dev["near"]=transit.nearby_list(lat/100000,lon/100000,accuracy)
        return text
    if re.fullmatch("stop [0-9]{1,2}",command):
        found=dev.get("near",[])
        i=int(command[5:])
        if i>=len(found):
            return "E\tBitte Haltestellen neu suchen."
        stop=found[i]
        if target and target[0]==stop["id"]:
            stop=dict(stop,target=target[1])
        return transit.compose([stop],True,30)
    if re.fullmatch("contacts( new)?|(people|person) [0-9]{1,5}",command):
        link=session.get("links",{}).get("contacts")
        return locked(session,dev,"contacts") or contacts.command(dev,command,link["uid"],lambda:api_for(config,link))
    if re.fullmatch(r"chat( new| [0-9]{1,3})?|ask [0-9]{1,3}|say [0-9]{1,3} [^\n]+",command):
        return chatgpt.command(dev,command)
    if command in ("photos","photo"):
        return locked(session,dev,"photos") or photos.command(dev,command,session["links"]["photos"])
    if command=="gallery" or command.startswith("gallery "):
        from . import gallery
        link=session.get("links",{}).get("photos")
        return locked(session,dev,"photos") or gallery.command(dev,command,link,lambda:api_for(config,link).session)
    quick=command in ("quick month 0","quick open tasks")
    if quick:
        command=command[6:]
    direct=command in ("open calendar","open tasks")
    if direct:
        command=command[5:]
    service="calendar" if command.startswith("month ") else (
        command if command in ("calendar","tasks") else dev.get("service"))
    link=session.get("links",{}).get(service)
    error=locked(session,dev,service)
    if error:
        return error
    # Only the first opening may consume a preview. Explicit refreshes and edits bypass it.
    if command==service or command.startswith(("month ","done ","list ")):
        job=dev.get("previews",{}).pop(service,None)
        if quick and job and job[1]==link["uid"] and time.monotonic()-job[0]<WARM_SECONDS:
            try:
                view,reply=job[2].result()
            except Exception:
                pass  # Failed speculative read. Try a normal foreground read.
            else:
                if service=="tasks":
                    dev.pop("month_days",None)
                dev.update(view,issued=time.monotonic())
                return reply
    if command.startswith("month "):
        return month_view(dev,api_for(config,link),command.split(" ",1)[1])
    if command==service:
        dev.pop("month_days",None)
        kind="Tasks" if service=="tasks" else "Kalender"
        dev.pop("mode",None)
        api=api_for(config,link)
        dev.update(service=service,api=api,rows=api.sources(kind),name=kind,mode="S")
        dev["modern"]=direct
        if direct:
            sources=dev["rows"]
            last=dev.get("last",{}).get(service)
            choice=next((x for x in sources if x.id==last),None)
            if choice is None and not last and service=="calendar":
                choice=next((x for x in sources if x.primary),None)
            if choice is None and len(sources)==1:
                choice=sources[0]
            dev["sources"]=sources
            dev["name"]="Listen" if service=="tasks" else "Kalender"
            if choice:
                load_source(dev,choice)
            return window(dev,0)
        return page(dev,0)
    if command=="sources" and dev.get("modern"):
        dev.update(rows=dev["sources"],mode="S",name="Listen" if service=="tasks" else "Kalender")
        return window(dev,0)
    action,arg=command.split(" ",1)
    if time.monotonic()-dev["issued"]>180:
        return "E\tAnsicht abgelaufen. Bitte neu öffnen."
    if action=="day" and service=="calendar" and dev.get("month_days"):
        day=int(arg)
        if not 1<=day<=len(dev["month_days"]):
            raise ValueError()
        entries=dev["month_days"][day-1]
        colors=[x[2].color[1:] if re.fullmatch("#[0-9a-fA-F]{6}",x[2].color) else "4285f4"
                for x in entries]
        dev.update(mode="D",rows=[x[-1] for x in entries],day_colors=colors,
                   name=f'{day:02d}.{dev["month_number"]:02d}.')
        return window(dev,0)
    if dev.get("modern") and action=="window" and dev.get("mode")!="M":
        return window(dev,int(arg))
    if action=="page" and not dev.get("modern"):
        return page(dev,int(arg))
    item=dev["refs"][arg]
    if action=="list" and dev["mode"]=="S":
        load_source(dev,item)
        if dev.get("modern"):
            return window(dev,0)
        return page(dev,0)
    if action=="done" and service=="tasks" and dev["mode"]=="T":
        dev["refs"].clear()
        dev.pop("mode")
        dev["api"].complete(dev["source"],item)
        if dev.get("modern"):
            dev["rows"].remove(item)
            dev["mode"]="T"
            return window(dev,min(dev["offset"],max(0,len(dev["rows"])-1)))
        return "OK"
    raise ValueError()


def bulk(session,dev,raw,config):
    if not dev["verified"]:
        return "E\tAm PC freigeben."
    link=session.get("links",{}).get("photos")
    return locked(session,dev,"photos") or photos.packet(dev,raw,link,lambda:api_for(config,link).session)


def receive(packet, server=False):
    from .connections import sessions, lock, settings, phone
    if not 29<=len(packet)<={b"RHQ1":128,b"RHP1":BULK}.get(packet[:4],0):
        return None
    counter=int.from_bytes(packet[4:12],"big")
    with lock:
        now=time.monotonic()
        candidates=[phone()] if server else [s for s in sessions.values() if s["local"] and s["until"]>now]
        for session in candidates:
            dev=active(session)
            if not dev or counter<=dev["counter"]:
                continue
            cipher=AESGCMSIV(dev["key"])
            try:
                raw=cipher.decrypt(packet[:12],packet[12:],AAD)
            except InvalidTag:
                continue
            dev["counter"]=counter
            try:
                if dev.get("remembered"):
                    remember.save(session,dev)
                result=(bulk(session,dev,raw,settings(not server)) if packet[:4]==b"RHP1"
                        else operate(session,dev,raw.decode("utf8"),settings(not server)))
            except Exception:
                result="E\tNicht bestätigt. Liste neu laden und prüfen."
            nonce=b"RHA1"+packet[4:12]
            return nonce+cipher.encrypt(nonce,result if isinstance(result,bytes) else result.encode("utf8"),AAD)
    return None


async def body(request):
    data=bytearray()
    async for part in request.stream():
        data+=part
        if len(data)>BULK:
            return None
    return bytes(data)


async def exchange(request, handler):
    """Shared HTTP contract of POST /v1/sync. The packet itself is the authentication."""
    h=request.headers
    n=h.get("content-length","")
    pieces=h.get("transfer-encoding")=="chunked"
    if not pieces and ("transfer-encoding" in h or not re.fullmatch("[0-9]{1,5}",n) or not 29<=int(n)<=BULK):
        return Response(status_code=413)
    if h.get("content-type")!="application/octet-stream":
        return Response(status_code=415)
    try:
        packet=await asyncio.wait_for(body(request),30 if pieces or int(n)>128 else 10)
    except TimeoutError:
        return Response(status_code=408)
    if packet is None or len(packet)<29:
        return Response(status_code=413)
    result=await run_in_threadpool(handler,packet)
    if result is None:
        return Response(status_code=403)
    return Response(result,media_type="application/octet-stream",headers={"Cache-Control":"no-store"})
