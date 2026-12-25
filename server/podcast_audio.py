"""One temporary MP3 per installation. The app only reads authenticated slices."""
import os
import secrets
import tempfile
import threading
import time
from pathlib import Path

from . import podcast_source

MAX_AUDIO = 200*1024*1024
BLOCK = 32768
_lock = threading.Lock()
_job = None


def start(url):
    global _job
    with _lock:
        if _job is not None:
            _job["file"].close()
        folder=Path(os.environ.get("RH_DB","retrohub.sqlite")).parent
        _job=dict(token=secrets.token_hex(12),file=tempfile.TemporaryFile(dir=folder),
                  ready=0,total=0,state="wait",last=time.monotonic())
        threading.Thread(target=download,args=(_job,url),daemon=True).start()
        return _job["token"]


def download(job,url):
    global _job
    try:
        with podcast_source.source(url,MAX_AUDIO,600) as (blocks,size):
            for chunk in blocks:
                with _lock:
                    if job is not _job:
                        return
                    if time.monotonic()-job["last"]>180:
                        raise TimeoutError()
                    if not job["ready"] and not (chunk.startswith(b"ID3") or
                            len(chunk)>1 and chunk[0]==255 and chunk[1]&224==224):
                        raise ValueError()
                    f=job["file"]
                    f.seek(job["ready"])
                    f.write(chunk)
                    job["ready"]+=len(chunk)
                    job["total"]=size
        with _lock:
            job.update(state="done",total=job["ready"])
    except Exception:
        with _lock:
            job["state"]="error"
            job["file"].close()
    while True:
        time.sleep(60)
        with _lock:
            if job is not _job:
                return
            if time.monotonic()-job["last"]>180:
                job["file"].close()
                _job=None
                return


def part(token,offset):
    with _lock:
        job=_job
        if not job or job["token"]!=token or job["state"]=="error":
            return "E\tMP3 nicht verfügbar"
        job["last"]=time.monotonic()
        total=job["total"]
        # Never finish a transfer until the upstream response is complete.
        if not total or (job["state"]!="done" and offset+BLOCK>=min(total,job["ready"])):
            return "WAIT"
        if not 0<=offset<total:
            raise ValueError()
        job["file"].seek(offset)
        return b"MP3"+total.to_bytes(4,"big")+job["file"].read(min(total-offset,BLOCK))
