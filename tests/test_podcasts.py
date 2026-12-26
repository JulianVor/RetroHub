import re
import socket
import time
from contextlib import contextmanager

import pytest
from fastapi.testclient import TestClient

from server import app, podcasts as pod, podcast_source as feeds


@pytest.fixture
def ui(tmp_path,monkeypatch):
    monkeypatch.setenv("RH_DB",str(tmp_path/"test.sqlite"))
    monkeypatch.setenv("RH_KEY","k"*32)
    monkeypatch.setattr(app,"count",0)
    monkeypatch.setattr(feeds,"read",lambda url,n:b"""<rss><channel><title>A &amp; B</title>
        <item><guid>1</guid><title>&lt;test&gt;</title><pubDate>Sat, 03 Jan 2026 10:00:00 GMT</pubDate>
        <enclosure url="https://test.example/show.mp3" type="audio/mpeg"/></item>
        <item><enclosure url="http://test.example/2.mp3"/></item></channel></rss>""")
    return TestClient(app.app,headers={"X-RetroHub-Key":"k"*32})


def test_subscribe_and_resume(ui,monkeypatch):
    assert TestClient(app.app).get("/podcasts").status_code==403
    assert ui.post("/podcasts",data=dict(action="add",id="hack")).status_code==403
    def send(action,key):
        return ui.post("/podcasts",data=dict(action=action,id=key,csrf=pod.csrf)).text
    start=ui.get("/podcasts").text
    assert "Brainpain" in start and "Gemischtes Hack" in start
    page=send("add","hack")
    assert "&lt;test&gt;" in page and "A &amp; B" in page and "03.01.26" in page
    assert len(pod.shows())==1
    dev={}
    key=pod.command(dev,"pod").splitlines()[1].split("\t")[0]
    reply=pod.command(dev,"pod list "+key)
    assert "https://" not in reply and len(reply.splitlines())==2
    uid=reply.splitlines()[1].split("\t")[0]
    assert pod.command(dev,"pod pos "+uid+" 813")=="OK"
    assert "Weiter bei 13:33" in send("refresh",key)
    assert "1 von 1 gehört" in send("heard",uid)
    assert pod.command(dev,"pod list "+key).endswith("\t-1")
    send("remove",key)
    assert pod.shows()==[]
    assert "1 von 1 gehört" in send("add","hack")
    assert "0 von 1 gehört" in send("reset",uid)
    monkeypatch.setattr(feeds,"read",lambda *a: b"bad xml")
    assert pod.command(dev,"pod refresh "+key).startswith("C\n")


def test_quick_status(ui):
    import base64
    import hashlib
    pod.refresh("https://example.org/rss",True)
    key=pod.shows()[0][0]
    uid=pod.listing(key)[0][0]
    for path in ("/podcasts",f"/podcasts/show/{key}/0"):
        page=ui.get(path)
        script=re.search(r"<script>(.*?)</script>",page.text,re.S)[1]
        digest=base64.b64encode(hashlib.sha256(script.encode()).digest()).decode()
        assert f"script-src 'sha256-{digest}'; connect-src 'self'" in page.headers["content-security-policy"]
        assert 'data-heard="0" data-total="1"' in page.text
    assert "script-src" not in ui.get("/").headers["content-security-policy"]
    headers={"Accept":"application/json"}
    def send(action,token=pod.csrf,target=uid):
        return ui.post("/podcasts",headers=headers,data=dict(action=action,id=target,csrf=token))
    assert send("heard","bad").status_code==403
    assert send("remove",target=key).status_code==400
    assert send("heard",target="missing").status_code==404
    assert send("heard").status_code==204
    assert pod.listing(key)[0][-1]==-1
    assert send("reset").status_code==204
    assert pod.listing(key)[0][-1]==0
    assert ui.post(path,data=dict(action="heard",id=uid,csrf=pod.csrf),follow_redirects=False).status_code==303


def test_archive_and_art(ui,monkeypatch):
    from io import BytesIO
    from PIL import Image
    url="https://example.org/rss"
    pod.refresh(url,True)
    with pod.database() as db:
        db.execute("DELETE FROM artwork")  # existing 0.10 subscription
    items="".join(f'<item><guid>{i}</guid><title>Folge {i}</title>'
                  f'<itunes:image href="https://example.org/{i}.jpg"/>'
                  f'<enclosure url="https://example.org/{i}.mp3"/></item>' for i in range(1,38))
    rss=('<rss xmlns:itunes="urn:itunes"><channel><image><url>https://example.org/show.png</url></image>'
         +items+items+'</channel></rss>').encode()
    calls=[]
    def read(src,n):
        if src==url:
            return rss
        calls.append(src)
        if src.endswith("37.jpg"):
            return b"broken"
        buf=BytesIO()
        Image.new("RGB",(160,120),"green").save(buf,"PNG")
        return buf.getvalue()
    monkeypatch.setattr(feeds,"read",read)
    key=pod.ident(url)
    assert len(pod.command({},f"pod page {key} 0").splitlines())==11
    last=pod.command({},f"pod page {key} 36").splitlines()
    assert last[0]=="L\t30\t37\t10" and len(last)==8
    uid=last[-1].split("\t")[0]
    assert pod.command({},"pod pos "+uid+" -1")=="OK"
    assert pod.command({},f"pod reload {key} 99").endswith("\t-1")
    path=f"/podcasts/show/{key}/30"
    assert path in ui.get(f"/podcasts/show/{key}/0").text
    page=ui.get(path).text
    assert "Folge 37" in page and "example.org" not in page
    art="/podcasts/art/"+uid
    assert TestClient(app.app).get(art).status_code==403
    png=ui.get(art).content
    assert Image.open(BytesIO(png)).size==(44,44)
    assert pod.command({},"pod cover "+uid)==png
    assert calls==["https://example.org/37.jpg","https://example.org/show.png"]
    assert ui.get("/podcasts/art/"+last[1][:20]).content==png
    assert calls[-1]=="https://example.org/31.jpg"


def test_heard_through(ui,monkeypatch):
    monkeypatch.setattr(feeds,"episodes",lambda url:("Test",[
        (str(i),f"Folge {400-i}","","https://example.org/a.mp3","","") for i in range(400)]))
    for url in ("https://example.org/a","https://example.org/b"):
        pod.refresh(url,True)
    key,other=[show[0] for show in pod.shows()]
    rows=pod.listing(key)
    anchor=rows[19][0]
    pod.progress(rows[18][0],813)
    pod.progress(rows[220][0],123)
    pod.progress(rows[399][0],-1)

    def send(action="preview-through",version="",uid=anchor,token=pod.csrf):
        return ui.post("/podcasts",headers={"Accept":"application/json"},
                       data=dict(action=action,id=uid,version=version,csrf=token))
    preview=send().json()
    assert preview["changed"]==380 and preview["started"]==1
    assert send(uid="missing").status_code==404
    assert send("heard-through",preview["version"],token="bad").status_code==403
    assert send("heard-through").status_code==409
    pod.progress(rows[220][0],124)
    assert send("heard-through",preview["version"]).status_code==409
    assert pod.listing(key)[19][-1]==0
    result=send("heard-through",send().json()["version"]).json()
    assert result["total"]==400 and result["heard"]==381
    assert result["ids"]==[row[0] for row in rows[19:]]
    assert [row[-1] for row in pod.listing(key)]==[0]*18+[813]+[-1]*381
    assert all(row[-1]==0 for row in pod.listing(other))
    assert send().json()["changed"]==0


def test_subscription_cover(ui,monkeypatch):
    from io import BytesIO
    from PIL import Image
    url="https://example.org/rss"
    pod.refresh(url,True)
    key=pod.ident(url)
    assert pod.command({},"pod showart "+key)==b"NONE"
    channel="https://example.org/channel.jpg"
    monkeypatch.setattr(feeds,"episodes",lambda _:("Test",[("one","Title","","https://example.org/a.mp3",
                                                "https://example.org/episode.jpg",channel)]))
    pod.refresh(url)
    calls=[]
    def read(src,n):
        calls.append(src)
        buf=BytesIO()
        Image.new("RGB",(96,96),"blue").save(buf,"PNG")
        return buf.getvalue()
    monkeypatch.setattr(feeds,"read",read)
    listing=pod.command({},"pod")
    assert "https://" not in listing and len(listing.split("\t")[-1])==20
    for _ in range(100):
        png=pod.command({},"pod showart "+key)
        if png!=b"WAIT":
            break
    assert Image.open(BytesIO(png)).size==(44,44)
    assert calls==[channel]
    channel="https://example.org/changed.jpg"
    pod.refresh(url)
    assert pod.command({},"pod")!=listing


def test_catalog(ui,monkeypatch):
    monkeypatch.setattr(feeds,"search",lambda q:[("My show","Name","https://example.org/feed")])
    page=ui.post("/podcasts",data=dict(action="search",term="show",csrf=pod.csrf)).text
    assert "My show" in page and "example.org" not in page
    token=re.search('name="id" value="([a-f0-9]{24})"',page)[1]
    ui.post("/podcasts",data=dict(action="add",id=token,csrf=pod.csrf))
    assert pod.shows()[0][0]==pod.ident("https://example.org/feed")


def test_network_guards(monkeypatch):
    for url in ("http://example.org","https://example.org:8080","file:///tmp/x","https://x@y/"):
        with pytest.raises(ValueError):
            feeds.endpoint(url)
    for ip in ("127.0.0.1","169.254.169.254","10.0.0.1","192.168.1.1","224.0.0.1"):
        monkeypatch.setattr(socket,"getaddrinfo",lambda *a:[(0,0,0,0,(ip,443))])
        with pytest.raises(ValueError):
            feeds.public_ip("example.org")
    monkeypatch.setattr(feeds,"read",lambda *a:b'<!DOCTYPE rss [<!ENTITY x "test">]><rss>&x;</rss>')
    with pytest.raises(ValueError,match="DTD"):
        feeds.episodes("https://example.org")


def test_audio_bound_to_device(ui,monkeypatch):
    @contextmanager
    def mock(*args):
        yield iter([b"ID3"+b"x"*50000]),0
    monkeypatch.setattr(feeds,"source",mock)
    pod.refresh("https://example.org",True)
    uid=pod.listing(pod.shows()[0][0])[0][0]
    dev={}
    token=pod.command(dev,"pod audio "+uid)[1:]
    cmd="pod part "+token+" "
    assert pod.command({},cmd+"0").startswith("E")
    for i in range(100):
        part=pod.command(dev,cmd+"0")
        if part!="WAIT":
            break
        time.sleep(.01)
    assert part[:3]==b"MP3" and int.from_bytes(part[3:7],"big")==50003
    assert part[7:]+pod.command(dev,cmd+"32768")[7:]==b"ID3"+b"x"*50000
