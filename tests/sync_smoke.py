"""Run with python -m tests.sync_smoke. No Google credentials or external network."""
import os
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
stubs=Path("mobile/jsr179")
fake=Path("tests/location")
subprocess.run(["javac","--release","8","-d","build/gps",*map(str,fake.rglob("*.java")),
                *(str(p) for p in stubs.rglob("*.java") if p.name!="LocationProvider.java")],check=True)
subprocess.run(["javac","--release","8","-encoding","UTF-8","-cp",cp,"-d","build","tests/SyncSmoke.java"],check=True)
s=setup()
s["device"]["key"]=struct.pack(">8H",*range(1,9))
c.sessions={"test":s}
demo=Demo()
d.api_for=lambda *_:demo
c.settings=lambda *_:None
original=d.operate
d.transit.board=lambda colours=False:"B\t16:27\nH\tKöln\tok\n9\t16:31\t4\tL1\tDüsseldorf\te2001a,ffffff,h"
asked=[]


def nearby_list(*args):
    asked.append(args)
    return "N\t0\t2\tUmkreis 100 m\n0\t12 m · Bus\tAnger\n1\t80 m · Bus\tKöln",[dict(name="Anger"),dict(name="Köln")]


d.transit.nearby_list=nearby_list
d.transit.compose=lambda stops,colours,most:"B\t16:27\nH\t%s\tok\tx\n9\t16:31\t4\tL1\tNord\t"%stops[0]["name"]
from fastapi import Response
d.weather.forecast=lambda curve:Response(("W2 Köln\n24.12.2026 12:00\n3 °C · Klar\n9 km/h · 0,0 mm\n"
    +"Fr 1/4° Regen 40%\n"*5+" ".join("%02d:3"%h for h in range(24))+"\n").encode())
# Exercise the encrypted start command without writing a real pairing file.
d.remember.save=lambda *_:None
d.remember.revoke=lambda session:session.pop("device",None)



def operate(session,dev,command,config):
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
received=[]
def corrupt_second(packet):
    answer=original_receive(packet)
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
        log=proc.communicate(timeout=5)[0]
    except subprocess.TimeoutExpired:
        proc.kill()
        log=proc.communicate()[0]
    print(log.decode(errors="replace")[-1400:])
    assert b"SYNC_OK" in log and demo.writes==[("b","0")]
    assert asked==[(53.45877,-9.95655,12)]
    print("Encrypted response sizes",received)
server.should_exit=True
thread.join()
