"""Run via python -m tests.weather_live from the project root."""
import os
import subprocess
import tempfile
import threading
import time

import uvicorn
from fastapi.testclient import TestClient
from local_weather import desktop
from lan_test import create
from server.app import csrf

cp = os.pathsep.join(["build/microemulator-2.0.4.jar", "dist/RetroHub.jar", "build"])
subprocess.run(["javac","--release","8","-cp",cp,"-d","build","tests/WeatherSmoke.java"],check=True)
with tempfile.TemporaryDirectory() as tmp:
    os.environ["RH_DB"] = tmp+"/test.sqlite"
    os.environ["RH_KEY"] = "x"*32
    ui = TestClient(desktop, base_url="http://127.0.0.1:18767")
    assert "Berlin" in ui.post("/",data=dict(csrf=csrf,code="10115",place="0")).text
    server = uvicorn.Server(uvicorn.Config(create("127.0.0.1"),host="127.0.0.1",port=18769))
    thread = threading.Thread(target=server.run,daemon=True)
    thread.start()
    time.sleep(.5)
    with subprocess.Popen(["java","-Djava.awt.headless=true","-cp",cp,
                           "org.microemu.app.Headless","WeatherSmoke"],
                          stdout=subprocess.PIPE,stderr=subprocess.STDOUT) as proc:
        try:
            out = proc.communicate(timeout=10)[0]
        except subprocess.TimeoutExpired:
            proc.kill()
            out = proc.communicate()[0]
        print(out.decode(errors="replace")[-1200:])
        assert b"WEATHER_OK" in out
    server.should_exit = True
    thread.join()
