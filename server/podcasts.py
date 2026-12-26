"""Private subscriptions. Neither the browser nor the phone supplies a URL."""
import base64
import hashlib
from pathlib import Path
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
from fastapi.responses import JSONResponse, RedirectResponse
from starlette.concurrency import run_in_threadpool

from . import podcast_audio as audio, podcast_source as feeds
from .layout import page, pill, confirm
from .podcast_art import cover, show_image

PHONE_PAGE=10
SCRIPT=Path(__file__).with_name("podcast-status.js").read_text(encoding="utf8")
SCRIPT_HASH=base64.b64encode(hashlib.sha256(SCRIPT.encode()).digest()).decode("ascii")


def status_script():
    return "<script>"+SCRIPT+"</script>"


def counter(heard,total,compact=False):
    style=' class="pill good"' if compact else ""
    text=f"{heard} von {total} gehört" if compact else f"{heard} gehört · {total-heard} offen"
    return f'<span{style} data-heard="{heard}" data-total="{total}">{text}</span>'



csrf=secrets.token_hex(24)
choices={}
lock=Lock()


@contextmanager
def database():
    with closing(sqlite3.connect(os.getenv("RH_DB","retrohub.sqlite"))) as db, db:
        db.execute("CREATE TABLE IF NOT EXISTS podcasts(id TEXT PRIMARY KEY,title TEXT,url TEXT,updated INTEGER)")
        db.execute("CREATE TABLE IF NOT EXISTS episodes(id TEXT PRIMARY KEY,show TEXT,title TEXT,day TEXT,url TEXT,rank INTEGER)")
        db.execute("CREATE TABLE IF NOT EXISTS listened(id TEXT PRIMARY KEY,seconds INTEGER)")
        db.execute("CREATE TABLE IF NOT EXISTS artwork(id TEXT PRIMARY KEY,src TEXT,fallback TEXT)")
        db.execute("CREATE TABLE IF NOT EXISTS thumbnails(src TEXT PRIMARY KEY,stamp INTEGER,png BLOB)")
        db.execute("CREATE INDEX IF NOT EXISTS episode_order ON episodes(show,rank)")
        yield db


def ident(value):
    return hashlib.sha256(value.encode()).hexdigest()[:20]


def shows():
    with database() as db:
        return db.execute("""SELECT p.id,p.title,count(e.id),sum(CASE WHEN l.seconds=-1 THEN 1 ELSE 0 END)
            FROM podcasts p LEFT JOIN episodes e ON e.show=p.id LEFT JOIN listened l ON l.id=e.id
            GROUP BY p.id ORDER BY p.rowid""").fetchall()


def listing(key,offset=0,limit=-1):
    with database() as db:
        return db.execute("""SELECT e.id,e.title,e.day,coalesce(l.seconds,0) FROM episodes e
            LEFT JOIN listened l ON l.id=e.id WHERE e.show=? ORDER BY rank LIMIT ? OFFSET ?""",(key,limit,offset)).fetchall()


def remove_entries(db,key):
    db.execute("DELETE FROM artwork WHERE id IN (SELECT id FROM episodes WHERE show=?)",(key,))
    db.execute("DELETE FROM episodes WHERE show=?",(key,))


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
        remove_entries(db,key)
        db.executemany("INSERT INTO episodes VALUES(?,?,?,?,?,?)",
            [(ident(key+guid),key,name,day,mp3,i) for i,(guid,name,day,mp3,*_) in enumerate(items)])
        db.executemany("INSERT INTO artwork VALUES(?,?,?)",
            [(ident(key+item[0]),item[4],item[5]) for item in items])


def episode(key):
    with database() as db:
        return db.execute("SELECT url FROM episodes WHERE id=?",(key,)).fetchone()


def progress(key,seconds):
    with database() as db:
        if not db.execute("SELECT 1 FROM episodes WHERE id=? UNION SELECT 1 FROM listened WHERE id=?",(key,key)).fetchone():
            return "OLD"
        db.execute("INSERT OR REPLACE INTO listened VALUES(?,?)",(key,seconds))
    return "OK"


def heard_through(uid,confirmation=None):
    """Use the archive order, including older pages of this subscription only."""
    with database() as db:
        db.execute("BEGIN" if confirmation is None else "BEGIN IMMEDIATE")
        anchor=db.execute("SELECT show,rank,title FROM episodes WHERE id=?",(uid,)).fetchone()
        if not anchor:
            return Response(status_code=404)
        key,rank,title=anchor
        rows=db.execute("""SELECT e.id,coalesce(l.seconds,0) FROM episodes e
            LEFT JOIN listened l ON l.id=e.id WHERE e.show=? AND e.rank>=?
            ORDER BY e.rank""",(key,rank)).fetchall()
        # A feed refresh or new playback position invalidates the previous preview.
        version=hashlib.sha256(repr((uid,title,rows)).encode()).hexdigest()
        pending=[(eid,) for eid,seconds in rows if seconds>=0]
        if confirmation is None:
            return JSONResponse(dict(version=version,title=title,changed=len(pending),
                                     started=sum(seconds>0 for _,seconds in rows)))
        if confirmation!=version:
            return Response(status_code=409)
        db.executemany("INSERT OR REPLACE INTO listened VALUES(?,-1)",pending)
        total,heard=db.execute("""SELECT count(*),count(l.id) FROM episodes e
            LEFT JOIN listened l ON l.id=e.id AND l.seconds=-1 WHERE e.show=?""",(key,)).fetchone()
        return JSONResponse(dict(ids=[eid for eid,_ in rows],heard=heard,total=total))


def command(dev,cmd):
    if cmd=="pod":
        lines=["P"]
        with database() as db:
            for key,title,n,heard in shows():
                url=show_image(db,key)
                # Opaque cache tag changes with the channel image or after a week.
                tag=ident(key+url+str(int(time.time())//604800)) if url else "-"
                lines.append(f"{key}\t{title}\t{n-heard}\t{tag}")
        return "\n".join(lines)
    match=re.fullmatch(r"pod (list|refresh|audio|pos|part|page|reload|cover|showart) ([0-9a-f]{20,24})(?: (-1|[0-9]{1,9}))?",cmd)
    if not match:
        raise ValueError()
    action,key,arg=match.groups()
    if action in ("cover","showart"):
        return cover(key,database,show=action=="showart")
    if action=="part" and key==dev.get("pod_token"):
        return audio.part(key,int(arg))
    if action=="pos":
        return progress(key,int(arg))
    if action=="audio":
        row=episode(key)
        if row:
            dev["pod_token"]=audio.start(row[0])
            return "A"+dev["pod_token"]
    if action in ("list","refresh","page","reload"):
        with database() as db:
            row=db.execute("""SELECT url,updated,EXISTS(SELECT 1 FROM episodes e JOIN artwork a
                ON e.id=a.id WHERE e.show=podcasts.id) FROM podcasts WHERE id=?""",(key,)).fetchone()
        if row:
            out="L"
            paged=action in ("page","reload")
            offset=max(0,int(arg or 0)) if paged else 0
            if action in ("refresh","reload") or not row[2] or (not offset and time.time()-row[1]>3600):
                try:
                    refresh(row[0])
                except Exception:
                    out="C"
            if paged:
                with database() as db:
                    total=db.execute("SELECT count(*) FROM episodes WHERE show=?",(key,)).fetchone()[0]
                offset=min(offset,max(0,total-1))//PHONE_PAGE*PHONE_PAGE
                out+=f"\t{offset}\t{total}\t{PHONE_PAGE}"
            for uid,title,day,seconds in listing(key,offset,PHONE_PAGE if paged else 30):
                line=f"\n{uid}\t{title}\t{day}\t{seconds}"
                if len((out+line).encode())>4900:
                    break
                out+=line
            return out
    return "E\tBitte neu laden"


def form(action,key,label,style="secondary"):
    return ('<form method="post"><input type="hidden" name="csrf" value="'+csrf+'">'
            f'<input type="hidden" name="id" value="{key}"><button class="{style}" name="action" value="{action}">{label}</button></form>')


def episode_row(entry):
    uid,name,day,seconds=entry
    status="done" if seconds<0 else "resume" if seconds else "new"
    label="✓ Gehört" if seconds<0 else f"▶ Weiter bei {seconds//60}:{seconds%60:02}" if seconds else "● Offen"
    return (f'<div class="episode {status}"><img width="44" height="44" loading="lazy" alt="" src="/podcasts/art/{uid}">'
            f'<div><b>{escape(name)}</b><small><strong>{label}</strong> · {day}</small><span role="status"></span></div>'+
            form("reset" if seconds<0 else "heard",uid,"Als offen" if seconds<0 else "Als gehört")+'</div>')


def archive(key,offset):
    show=next((x for x in shows() if x[0]==key),None)
    if not show or not 0<=offset<show[2]:
        return Response(status_code=404)
    _,title,total,heard=show
    size=15
    end=min(total,offset+size)
    def jump(start,label):
        return f'<a href="/podcasts/show/{key}/{start}">{label}</a>'
    pager='<div class="podnav">'
    if offset:
        pager+=jump(0,"Neueste")+jump(max(0,offset-size),"← Neuer")
    pager+=f'<b>{offset+1}–{end} / {total}</b>'
    if end<total:
        pager+=jump(end,"Älter →")+jump((total-1)//size*size,"Älteste")
    pager+='</div>'
    body='<a href="/podcasts">← Meine Podcasts</a><article>'+pager
    body+="".join(episode_row(e) for e in listing(key,offset,size))
    return page("/podcasts",escape(title),counter(heard,total),body+pager+"</article>"+status_script())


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
        body+='<article><h2>'+escape(title)+'</h2><div class="row">'+counter(heard,n,True)+form("refresh",key,"Aktualisieren")+'</div>'
        for entry in listing(key,0,3):
            body+=episode_row(entry)
        body+=f'<a class="archive" href="/podcasts/show/{key}/0">Alle {n} Folgen ansehen →</a>'
        body+=confirm("Abo beenden","Downloads auf dem Handy und Hörstand bleiben erhalten.",form("remove",key,"Entfernen","danger"))+"</article>"
    if not current:
        body+="<p>Abonniere einen Podcast, um die Folgen auf dem W995 zu sehen.</p>"
    return page("/podcasts","Podcasts","Am W995 unter Podcasts → Abos eine Folge fürs Offline-Hören laden.",body+"</div>"+(status_script() if current else ""),
                "Bis zu 12 Abos mit allen verfügbaren MP3-Folgen. Der Hörstand wird beim nächsten Abgleich vom W995 übernommen.")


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
                remove_entries(db,key)
        elif action in ("heard","reset"):
            progress(key,-1 if action=="heard" else 0)
        else:
            return Response(status_code=400)
    except Exception:
        return render("Suche oder Feed nicht verfügbar. Bitte erneut versuchen. Maximal 12 Abos mit öffentlichen MP3-Folgen.",feeds.PICKS.items())
    return RedirectResponse("/podcasts",status_code=303)


def routes(authorized):
    router=APIRouter()
    @router.get("/podcasts/art/{uid}")
    def image(request:Request,uid:str):
        if not authorized(request):
            return Response(status_code=403)
        png=cover(uid,database,True)
        if png==b"NONE":
            return Response(status_code=204)
        return Response(png,media_type="image/png")

    @router.api_route("/podcasts/show/{key}/{offset:int}",methods=["GET","POST"])
    async def show(request:Request,key:str,offset:int):
        if not authorized(request):
            return Response(status_code=403)
        if request.method=="POST":
            result=await podcasts(request)
            if result.status_code==303 and re.fullmatch("[0-9a-f]{20}",key):
                return RedirectResponse(f"/podcasts/show/{key}/{offset}",status_code=303)
            return result
        return await run_in_threadpool(archive,key,offset)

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
        if request.headers.get("accept")=="application/json":
            action=fields.get("action")
            if action in ("preview-through","heard-through"):
                confirmation=fields.get("version","") if action=="heard-through" else None
                return await run_in_threadpool(heard_through,fields.get("id",""),confirmation)
            if action not in ("heard","reset"):
                return Response(status_code=400)
            result=await run_in_threadpool(progress,fields.get("id",""),-1 if action=="heard" else 0)
            return Response(status_code=204 if result=="OK" else 404)
        return await run_in_threadpool(handle,fields)
    return router
