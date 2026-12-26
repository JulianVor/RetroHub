"""Fetch only HTTPS artwork selected by an episode ID. One image decoder at a time."""
from concurrent.futures import ThreadPoolExecutor
from threading import Lock
from io import BytesIO
import time
from PIL import Image, ImageOps

from . import podcast_source

worker=ThreadPoolExecutor(max_workers=1,thread_name_prefix="covers")
pending={}
lock=Lock()


def resize(url):
    data=podcast_source.read(url,14*1024*1024)
    with Image.open(BytesIO(data),formats=("JPEG","PNG","WEBP")) as im:
        if im.width*im.height>12500000:
            raise ValueError()
        im.draft("RGB",(96,96))
        im.thumbnail((96,96))
        pic=ImageOps.fit(im.convert("RGB"),(44,44),method=Image.Resampling.LANCZOS)
        pic.info.clear()
        buf=BytesIO()
        pic.quantize(colors=128).save(buf,format="PNG")
        return buf.getvalue()


def fetch(urls,database):
    for url in dict.fromkeys(urls):
        if not url:
            continue
        with database() as db:
            row=db.execute("SELECT stamp,png FROM thumbnails WHERE src=?",(url,)).fetchone()
        if row and time.time()-row[0]<(604800 if row[1] else 900):
            if row[1]:
                return row[1]
            continue
        try:
            png=resize(url)
        except Exception:
            png=b""
        with database() as db:
            db.execute("INSERT OR REPLACE INTO thumbnails VALUES(?,?,?)",(url,int(time.time()),png))
            db.execute("DELETE FROM thumbnails WHERE rowid IN (SELECT rowid FROM thumbnails ORDER BY rowid DESC LIMIT -1 OFFSET 512)")
        if png:
            return png
    return b"NONE"


def show_image(db,key):
    row=db.execute("""SELECT a.fallback FROM episodes e JOIN artwork a ON e.id=a.id
                      WHERE e.show=? ORDER BY e.rank LIMIT 1""",(key,)).fetchone()
    return row[0] if row else ""


def cover(uid,database,wait=False,show=False):
    with database() as db:
        if show:
            urls=(show_image(db,uid),"")
        else:
            urls=db.execute("SELECT src,fallback FROM artwork WHERE id=?",(uid,)).fetchone()
    if not urls or not any(urls):
        return b"NONE"
    with lock:
        future=pending.get(urls)
        if future is None:
            for k in list(pending):
                if pending[k].done() and len(pending)>=24:
                    del pending[k]
            if len(pending)>=24:
                return b"NONE"
            future=pending[urls]=worker.submit(fetch,urls,database)
    # Never wait for the public image source under the phone session lock.
    try:
        return future.result(timeout=12 if wait else .025)
    except TimeoutError:
        return b"NONE" if wait else b"WAIT"
    except Exception:
        return b"NONE"
    finally:
        with lock:
            if pending.get(urls) is future and future.done():
                del pending[urls]
