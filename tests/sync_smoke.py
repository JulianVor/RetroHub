"""Run with python -m tests.sync_smoke. No Google credentials or external network."""
import os
import re
import segno
segno.make_qr("0000100002000030000400005000060000700008",error="m").save("build/sample.png",scale=6)
import struct
import subprocess
import threading
import time
from pathlib import Path

import uvicorn
from tests.test_device import setup, Demo
from server import connections as c, device as d
from lan_test import create

cp=os.pathsep.join(["build/microemulator-2.0.4.jar","dist/RetroHub.jar","build","build/gps"])
os.makedirs("build/gps",exist_ok=True)
stubs=[*Path("mobile/jsr179").rglob("*.java"),*Path("mobile/jsr75").rglob("*.java"),*Path("mobile/jsr256").rglob("*.java"),*Path("mobile/jsr82").rglob("*.java"),*Path("mobile/nokia").rglob("*.java")]
fakes=[*Path("tests/location").rglob("*.java"),*Path("tests/pim").rglob("*.java"),*Path("tests/files").rglob("*.java"),*Path("tests/sensor").rglob("*.java"),*Path("tests/bluetooth").rglob("*.java"),*Path("tests/nokia").rglob("*.java")]
subprocess.run(["javac","--release","8","-encoding","UTF-8","-cp",cp,"-d","build/gps",*map(str,fakes),
                *(str(p) for p in stubs if p.name not in [f.name for f in fakes])],check=True)
subprocess.run(["javac","--release","8","-encoding","UTF-8","-cp",cp,"-d","build","tests/SyncSmoke.java"],check=True)
s=setup()
s["device"]["key"]=struct.pack(">8H",*range(1,9))
c.sessions={"test":s}
demo=Demo()
# Allowed after the pairing in setup, like a later grant.
s["links"]["contacts"]=dict(active=True,uid="k")
s["device"]["allowed"]["contacts"]="k"


def person(name,number,**more):
    return dict(names=[dict(displayName=name,givenName=name)],phoneNumbers=[dict(value=number,type="mobile")],**more)


demo.contacts=lambda:[person("%s %02d"%(c,i),"0%d"%i) for c in ("Anna","Bert","Carl","Olga") for i in range(20)]+[dict(
    names=[dict(displayName="Zoë Groß",givenName="Zoë",familyName="Groß")],
    phoneNumbers=[dict(value=v,type=t) for v,t in (("+49 (0)170 1","mobile"),("040/22","work"),("33","homeFax"))],
    emailAddresses=[dict(value="z@example.org",type="work")],organizations=[dict(name="Firma",title="Chefin")],
    addresses=[dict(type="home",formattedValue="Weg 1, Ort",streetAddress="Weg 1",city="Ort",country="DE")])]
d.api_for=lambda *_:demo
c.settings=lambda *_:None
original=d.operate
d.transit.board=lambda colours=False,saved=None:"B\t16:27\nH\tKöln\tok\n9\t16:31\t4\tL1\tDüsseldorf\te2001a,ffffff,h"
from datetime import datetime, timezone, timedelta
map_queries=[]
def map_platforms(lat, lon):
    map_queries.append((lat,lon))
    return [(lat+i*.0007,lon,dict(id=str(i),name="Bus "+str(i))) for i in range(2)]
d.transit.platforms=map_platforms
def choices_for_test(stop):
    return [dict(key=["VB", str(i), "0"], to=["Nord"], mode="Bus") for i in range(12)]
fav_rows = [dict(id="k", name="Köln", lines=choices_for_test(None)[:1])]
def favorites_for_test(new=None):
    if new is not None:
        fav_rows[:] = new
    return fav_rows[:]
d.transit.stops=favorites_for_test
d.transit.directions=choices_for_test
d.transit.departures=lambda stop: [(datetime.now(timezone.utc)+timedelta(minutes=i+2), 0, False, "142", "Nord" if i<17 else "Süd", None) for i in range(20)]
from server import home
home.address=lambda:dict(name="Weg 1",lat=50.1,lon=10.1)
def plan_for_test(stop,_):
    now=datetime.now(timezone.utc)
    leg=lambda i:dict(start=now+timedelta(minutes=i+1),end=now+timedelta(minutes=i+9),here=stop["name"],to="Dorf",line=str(9+i),head="Süd",track=None,late=0,off=False,look=dict(place={}))
    return [[leg(i),dict(start=now+timedelta(minutes=i+9),end=now+timedelta(minutes=i+12),here="Dorf",to="END")] for i in range(3)]
home.transitous=plan_for_test
asked=[]


def nearby_list(*args):
    asked.append(args)
    return "N\t0\t2\tUmkreis 100 m\n0\t12 m · Bus\tAnger\n1\t80 m · Bus\tKöln",[dict(id="a",name="Anger"),dict(id="k",name="Köln")]


d.transit.nearby_list=nearby_list


def cell_for_test(mcc,mnc,lac,cid):
    if cid==5:
        time.sleep(.4)
    return None if cid==0xffee else (53.45877,-9.95655,900)


d.cells.locate=cell_for_test
d.transit.compose=lambda stops,colours,most:"B\t16:27\nH\t%s\tok\tx\n9\t16:31\t4\tL1\tNord\t"%stops[0]["name"]
gpt=d.chatgpt
gpt.store=lambda new=None:dict(refresh="r",uid="u",renewed=time.time())
questions=[]


def slow(turn,messages):
    questions.append(messages[-1]["content"])
    turn["a"]="Erster Teil"
    time.sleep(1)
    turn["a"]+=", zweiter "+"Wort "*1100
    turn["state"]="done"


gpt.answer=slow
# Photos: a memory card with four camera photos, one of them known, one of them a copy.
import http.server
import shutil
ph=d.photos
os.environ["RH_DB"]="build/photos.sqlite"
Path("build/photos.sqlite").unlink(missing_ok=True)
d.launcher.settings(("701234568","701"))
shutil.rmtree("build/card",ignore_errors=True)
one=b"\xff\xd8"+os.urandom(100_000)
two=b"\xff\xd8"+os.urandom(3*ph.CHUNK//4)
files={"e/DCIM/100MSDCF/DSC00001.JPG":one,"e/DCIM/100MSDCF/ö 2.jpg":two,"e/DCIM/101MSDCF/COPY.JPG":one,
       "c/pictures/camera_semc/OLD.JPG":b"\xff\xd8old","c/pictures/Wallpaper.jpg":b"\xff\xd8w","e/DCIM/100MSDCF/MOV1.MP4":b"m"}
for name,data in files.items():
    path=Path("build/card",name)
    path.parent.mkdir(parents=True,exist_ok=True)
    path.write_bytes(data)
s["links"]["photos"]=dict(active=True,uid="f",email="a@example.org")
s["device"]["allowed"]["photos"]="f"
old=Path("build/card/c/pictures/camera_semc/OLD.JPG").stat()
ph.remember(ph.account(s["links"]["photos"]),ph.fingerprint("camera_semc/OLD.JPG\t%d\t%d"%(old.st_size,old.st_mtime)),"x","old")
from contextlib import contextmanager
pod=d.podcasts
pod.feeds.episodes=lambda url: ("Testshow",[("123","Offline","01.01.26","https://example.org/a.mp3","","https://example.org/show.png")])
pod.refresh("https://example.org/test",True)
@contextmanager
def mock_audio(url,limit,seconds):
    data=b"ID3"+b"x"*73000
    yield iter([data]),len(data)
pod.feeds.source=mock_audio
pod.feeds.read=lambda url,limit: Path("build/sample.png").read_bytes()
# Maps: one area from invented tiles.
from server import map_build
from tests.map_tiles import tile
kart=d.maps
kart.start=lambda:None
map_build.http=lambda url,limit: (b'{"tiles":["https://tiles.openfreemap.org/planet/20261220_1_pt/{z}/{x}/{y}.pbf"]}' if url==map_build.SOURCE
    else tile(*map(int,url[:-4].split("/")[-3:])))
from server import map_places
shop_row=lambda lat,shop,name,hours="",phone="",amenity="",cuisine="":["node",str(lat),"-9.9566",amenity,shop,name,"","",hours,phone,"","Weg","1","Ort",cuisine]
shop_rows=[shop_row(53.4600,"supermarket","Großmarkt Süd","24/7","040 1234"),shop_row(53.4592,"supermarket","Immer Zu","off"),
    shop_row(53.4630,"supermarket","Ohne Zeit"),shop_row(53.4610,"","Trattoria","Mo-Su,PH 00:00-24:00",amenity="restaurant",cuisine="pizza"),
    shop_row(53.4590,"bakery","Bäcker Größe","Mo-Fr 06:00-18:00")]
map_places.fetch=lambda *_:map_places.block(shop_rows,"HH")
map_places.collect=lambda *_:(shop_rows,"HH")
kart.add(dict(place="53.4588,-9.9566,Testgebiet",radius="3",fine="1"))
kart.add(dict(place="50,8,Wartet",radius="3",type="hike"))
from server import map_trails
map_trails.collect=lambda *_,**k:[]
map_build.run(kart.rows()[0]["id"])
demo.session=None
uploaded=[]
def upload_for_test(session,who,name,data):
    uploaded.append((name,data))
    return name
ph.upload=upload_for_test
ph.present=lambda session,items:set(items)-{"ö 2.jpg"}
from server import gallery
from PIL import Image as Pic
newest=int(time.time())-100000
gallery.read=lambda session:[dict(id=str(i),url="https://x.googleusercontent.com/%d"%i,stamp=time.monotonic(),taken=newest-i*86400,day="",name="C%d.JPG"%i,width=3264,height=2448) for i in range(11)]
# Copied to the card before the gallery opens: one new photo held upright, one that Google has too.
shutil.rmtree("build/gallery",ignore_errors=True)
Path("build/gallery").mkdir()
for name,stamp in (("NEW.JPG",int(time.time())+1000),("C3.JPG",newest-3*86400+3602)):
    from io import BytesIO
    shot=Pic.effect_noise((1600,1200),60).convert("RGB")
    little=BytesIO(); shot.resize((160,120)).save(little,"JPEG")
    little=little.getvalue()
    # Orientation, then a second directory with the preview.
    exif=b"Exif\0\0MM\0*\0\0\0\x08"+struct.pack(">HHHIHHI",1,0x112,3,1,6,0,26)+struct.pack(">HHHIIHHIII",2,0x201,4,1,56,0x202,4,1,len(little),0)+little
    shot.save("build/gallery/"+name,"JPEG",quality=85,exif=exif)
    os.utime("build/gallery/"+name,(stamp,stamp))
    if name=="C3.JPG":  # Sent by an old version: known, but without Google's id. The gallery finds it by name and time.
        ph.remember(ph.account(s["links"]["photos"]),ph.fingerprint("100MSDCF/C3.JPG\t%d\t%d"%(os.path.getsize("build/gallery/C3.JPG"),stamp)),"c3")
def picture_for_test(url):
    from io import BytesIO
    w,h=map(int,re.search("=w([0-9]+)-h([0-9]+)",url).groups())
    im=Pic.new("RGB",(w,h if url.endswith("-c") else w*3//4),(200,60,30))
    out=BytesIO(); im.save(out,"JPEG"); return out.getvalue()
gallery.download=picture_for_test


class Router(http.server.BaseHTTPRequestHandler):
    def do_GET(self):
        self.send_response(200)
        self.send_header("Content-Length","0")
        self.end_headers()

    def log_message(self,*_):
        pass


threading.Thread(target=http.server.HTTPServer(("127.0.0.1",18771),Router).serve_forever,daemon=True).start()
from fastapi import Response
def sky(name,temp):
    return ("W2 %s\n24.12.2026 12:00\n%d °C · Klar\n9 km/h · 0,0 mm\n"%(name,temp)
        +"Fr 1/4° Regen 40%\n"*5+" ".join("%02d:3"%h for h in range(24))+"\n")
d.weather.forecasts=lambda:Response((sky("Köln",3)+"W0 Bonn\n"+sky("Wien",4)).encode())
# Exercise the encrypted start command without writing a real pairing file.
d.remember.save=lambda *_:None
d.remember.revoke=lambda session:session.pop("device",None)



dropped=[]
lose=False


def operate(session,dev,command,config):
    global lose
    if command.startswith("map next") and len(command)%2==0 and len(dropped)<3:
        dropped.append(command)
        lose=True
    if command=="warm":
        dev["remembered"]=True
        dev["allowed"].pop("calendar",None)
    answer=original(session,dev,command,config)
    if command=="warm":
        dev["allowed"]["calendar"]="c"
    if command=="pair":
        d.change(s,"verify",{"proof":answer.split("\t")[1]})
    return answer


d.operate=operate
import lan_test
original_receive=lan_test.receive
lan_test.phone_allowed=lambda:True
received=[]
big=[]
def corrupt_second(packet):
    # Large packets never arrive, so the phone has to shrink them.
    if len(packet)>1100:
        big.append(len(packet))
        return None
    global lose
    answer=original_receive(packet)
    if lose:
        lose=False
        return None
    received.append(len(answer))
    if len(received)==2:
        return answer[:-1]+bytes([answer[-1]^1])
    return answer

lan_test.receive=corrupt_second
server=uvicorn.Server(uvicorn.Config(create("127.0.0.1"),host="127.0.0.1",port=18770,access_log=False))
thread=threading.Thread(target=server.run,daemon=True)
thread.start()
time.sleep(.4)
assert server.started
with subprocess.Popen(["java","-Djava.awt.headless=true","-cp",cp,
                       "org.microemu.app.Headless","SyncSmoke"],
                      stdout=subprocess.PIPE,stderr=subprocess.STDOUT) as proc:
    try:
        log=proc.communicate(timeout=45)[0]
    except subprocess.TimeoutExpired:
        proc.kill()
        log=proc.communicate()[0]
    Path("build/sync.log").write_bytes(log)
    print(log.decode(errors="replace")[-1400:],"SYNC_OK" if b"SYNC_OK" in log else "SYNC_FAILED")
    assert b"SYNC_OK" in log and demo.writes==[("b","0")]
    assert len(map_queries)==6,map_queries  # Two of them: switched off and on again, other map type.
    assert asked==[(53.45877,-9.95655,900)]
    assert sorted(uploaded)==sorted([("COPY.JPG",one),("ö 2.jpg",two)]),[(n,len(x)) for n,x in uploaded]
    assert len(dropped)==3,dropped
    assert big==[16384+33,4096+33],big
    pack=kart.path(kart.rows()[0]["id"],kart.rows()[0]["version"]).read_bytes()
    assert sorted(x for x in Path("build/card/e/Music/RetroHub/maps").rglob("*") if x.name!="online")==[]
    print("Map pack",len(pack))
    music=list(Path("build/card/e/Music/RetroHub").glob("*.mp3"))
    assert len(music)==1 and music[0].read_bytes()==b"ID3"+b"x"*73000
    assert pod.listing(pod.shows()[0][0])[0][-1]==813
    assert questions==["Größe? "+"ä€"*75]
    print("Encrypted response sizes",received)
server.should_exit=True
thread.join()
