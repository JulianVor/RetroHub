"""Private subscriptions. Neither the browser nor the phone supplies a URL."""
import hashlib
import os
import re
import secrets
import sqlite3
import time
from contextlib import contextmanager, closing
from html import escape
from threading import Lock
from urllib.parse import parse_qs

from fastapi import APIRouter, Request, Response
from fastapi.responses import RedirectResponse
from starlette.concurrency import run_in_threadpool

from . import podcast_audio as audio, podcast_source as feeds
from .layout import page, pill, confirm, more

csrf=secrets.token_hex(24)
choices={}
lock=Lock()


@contextmanager
def database():
    with closing(sqlite3.connect(os.getenv("RH_DB","retrohub.sqlite"))) as db, db:
        db.execute("CREATE TABLE IF NOT EXISTS podcasts(id TEXT PRIMARY KEY,title TEXT,url TEXT,updated INTEGER)")
        db.execute("CREATE TABLE IF NOT EXISTS episodes(id TEXT PRIMARY KEY,show TEXT,title TEXT,day TEXT,url TEXT,rank INTEGER)")
        db.execute("CREATE TABLE IF NOT EXISTS listened(id TEXT PRIMARY KEY,seconds INTEGER)")
        yield db


def ident(value):
    return hashlib.sha256(value.encode()).hexdigest()[:20]


def shows():
    with database() as db:
        return db.execute("""SELECT p.id,p.title,count(e.id),sum(CASE WHEN l.seconds=-1 THEN 1 ELSE 0 END)
            FROM podcasts p LEFT JOIN episodes e ON e.show=p.id LEFT JOIN listened l ON l.id=e.id
            GROUP BY p.id ORDER BY p.rowid""").fetchall()


def listing(key):
    with database() as db:
        return db.execute("""SELECT e.id,e.title,e.day,coalesce(l.seconds,0) FROM episodes e
            LEFT JOIN listened l ON l.id=e.id WHERE e.show=? ORDER BY rank""",(key,)).fetchall()


def refresh(url,add=False):
    key=ident(url)
    title,items=feeds.episodes(url)
    with database() as db:
        db.execute("BEGIN IMMEDIATE")
        if add:
            if db.execute("SELECT count(*) FROM podcasts").fetchone()[0]>=12:
                raise ValueError()
            db.execute("INSERT OR IGNORE INTO podcasts VALUES(?,?,?,0)",(key,title,url))
        if not db.execute("UPDATE podcasts SET title=?,updated=? WHERE id=?",(title,int(time.time()),key)).rowcount:
            return
        db.execute("DELETE FROM episodes WHERE show=?",(key,))
        db.executemany("INSERT INTO episodes VALUES(?,?,?,?,?,?)",
            [(ident(key+guid),key,name,day,mp3,i) for i,(guid,name,day,mp3) in enumerate(items)])


def episode(key):
    with database() as db:
        return db.execute("SELECT url FROM episodes WHERE id=?",(key,)).fetchone()


def progress(key,seconds):
    with database() as db:
        if not db.execute("SELECT 1 FROM episodes WHERE id=? UNION SELECT 1 FROM listened WHERE id=?",(key,key)).fetchone():
            return "OLD"
        db.execute("INSERT OR REPLACE INTO listened VALUES(?,?)",(key,seconds))
    return "OK"


def command(dev,cmd):
    if cmd=="pod":
        return "P"+"".join(f"\n{k}\t{title}\t{n-heard}" for k,title,n,heard in shows())
    match=re.fullmatch(r"pod (list|refresh|audio|pos|part) ([0-9a-f]{20,24})(?: (-1|[0-9]{1,9}))?",cmd)
    if not match:
        raise ValueError()
    action,key,arg=match.groups()
    if action=="part" and key==dev.get("pod_token"):
        return audio.part(key,int(arg))
    if action=="pos":
        return progress(key,int(arg))
    if action=="audio":
        row=episode(key)
        if row:
            dev["pod_token"]=audio.start(row[0])
            return "A"+dev["pod_token"]
    if action in ("list","refresh"):
        with database() as db:
            row=db.execute("SELECT url,updated FROM podcasts WHERE id=?",(key,)).fetchone()
        if row:
            out="L"
            if action=="refresh" or time.time()-row[1]>3600:
                try:
                    refresh(row[0])
                except Exception:
                    out="C"
            for uid,title,day,seconds in listing(key):
                line=f"\n{uid}\t{title}\t{day}\t{seconds}"
                if len((out+line).encode())>4900:
                    break
                out+=line
            return out
    return "E\tBitte neu laden"


def form(action,key,label,style="secondary"):
    return ('<form method="post"><input type="hidden" name="csrf" value="'+csrf+'">'
            f'<input type="hidden" name="id" value="{key}"><button class="{style}" name="action" value="{action}">{label}</button></form>')


def render(message="",results=()):
    current=shows()
    ids={s[0] for s in current}
    body='<main role="status">'+escape(message)+'</main>'
    body+='<article><h2>Podcast finden</h2><form method="post"><div class="row">'+(
        f'<input type="hidden" name="csrf" value="{csrf}"><input type="text" name="term" aria-label="Podcastname" placeholder="Titel oder Gastgeber" maxlength="80" required>'
        '<button name="action" value="search">Suchen</button></div></form><small>Die Suche sendet den Namen an Apple Podcasts.</small>')
    for key,(title,author,url) in results:
        body+='<div class="row list"><b>'+escape(title)+'<small>'+escape(author)+'</small></b>'+(
            pill("Abonniert","good") if ident(url) in ids else form("add",key,"Abonnieren",""))+'</div>'
    body+='</article><h2>Meine Podcasts</h2><div class="grid">'
    for key,title,n,heard in current:
        body+='<article><h2>'+escape(title)+'</h2><div class="row">'+pill(f"{heard} von {n} gehört","good")+form("refresh",key,"Aktualisieren")+'</div>'
        entries=listing(key)
        # Keep unfinished episodes visible even when the rest is collapsed.
        preview={uid for uid,_,_,seconds in entries if seconds>0}
        preview.update(uid for uid,_,_,_ in entries[:2])
        remaining=""
        for uid,name,day,seconds in entries:
            state="Gehört" if seconds<0 else f"Weiter bei {seconds//60}:{seconds%60:02}" if seconds else "Offen"
            row='<div class="row list"><b>'+escape(name)+f'<small>{day} · {state}</small></b>'+form(
                "reset" if seconds<0 else "heard",uid,"Als offen" if seconds<0 else "Als gehört")+'</div>'
            if uid in preview:
                body+=row
            else:
                remaining+=row
        if remaining:
            body+=more(f"{len(entries)-len(preview)} weitere Folgen",remaining)
        body+=confirm("Abo beenden","Downloads auf dem Handy und Hörstand bleiben erhalten.",form("remove",key,"Entfernen","danger"))+"</article>"
    if not current:
        body+="<p>Abonniere einen Podcast, um die Folgen auf dem W995 zu sehen.</p>"
    return page("/podcasts","Podcasts","Am W995 unter Podcasts → Abos eine Folge fürs Offline-Hören laden.",body+"</div>",
                "Bis zu 12 Abos mit je 30 MP3-Folgen. Der Hörstand wird beim nächsten Abgleich vom W995 übernommen.")


def handle(fields):
    action=fields.get("action")
    key=fields.get("id","")
    try:
        if action=="search":
            term=feeds.text(fields.get("term"),80)
            results=feeds.search(term) if term else []
            with lock:
                while len(choices)>100:
                    choices.pop(next(iter(choices)))
                found=[]
                for item in results:
                    token=secrets.token_hex(12)
                    choices[token]=(time.monotonic()+900,item)
                    found.append((token,item))
            return render("" if found else "Kein Podcast mit HTTPS-Feed gefunden.",found)
        if action=="add":
            if key in feeds.PICKS:
                item=feeds.PICKS[key]
            else:
                with lock:
                    expiry,item=choices[key]
                if expiry<time.monotonic():
                    raise ValueError()
            refresh(item[2],True)
        elif action=="refresh":
            with database() as db:
                url=db.execute("SELECT url FROM podcasts WHERE id=?",(key,)).fetchone()[0]
            refresh(url)
        elif action=="remove":
            with database() as db:
                db.execute("DELETE FROM podcasts WHERE id=?",(key,))
                db.execute("DELETE FROM episodes WHERE show=?",(key,))
        elif action in ("heard","reset"):
            progress(key,-1 if action=="heard" else 0)
        else:
            return Response(status_code=400)
    except Exception:
        return render("Suche oder Feed nicht verfügbar. Bitte erneut versuchen. Maximal 12 Abos mit öffentlichen MP3-Folgen.",feeds.PICKS.items())
    return RedirectResponse("/podcasts",status_code=303)


def routes(authorized):
    router=APIRouter()
    @router.api_route("/podcasts",methods=["GET","POST"])
    async def podcasts(request:Request):
        if not authorized(request):
            return Response(status_code=403)
        if request.method=="GET":
            return await run_in_threadpool(render,"",feeds.PICKS.items())
        if request.headers.get("content-type")!="application/x-www-form-urlencoded":
            return Response(status_code=415)
        fields={k:v[0] for k,v in parse_qs((await request.body()).decode("ascii","replace")).items()}
        if fields.get("csrf")!=csrf:
            return Response(status_code=403)
        return await run_in_threadpool(handle,fields)
    return router
