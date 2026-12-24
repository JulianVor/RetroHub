"""Run from repo root with the local container listening on 18765."""
import os
import socket
import subprocess
import threading
import time

cp = os.pathsep.join(["build/microemulator-2.0.4.jar", "dist/RetroHub.jar", "build"])
subprocess.run(["javac","--release","8","-cp",cp,"-d","build","tests/Smoke.java"],check=True)


def relay():
    for truncate in (False, True):
        conn, _ = listener.accept()
        with conn, socket.create_connection(("127.0.0.1",18765),5) as upstream:
            conn.settimeout(5)
            request = b""
            while b"\r\n\r\n" not in request:
                part = conn.recv(4096)
                assert part
                request += part
            upstream.sendall(request)
            response = b""
            while b"\r\n\r\n" not in response or len(response.split(b"\r\n\r\n",1)[1])<22:
                part = upstream.recv(4096)
                assert part
                response += part
            print("HTTP request / response", len(request), len(response), "truncate", truncate)
            if truncate:
                response = response[:-6]
            time.sleep(.4)
            for i in range(0,len(response),40):
                time.sleep(.01)
                conn.sendall(response[i:i+40])


with socket.create_server(("127.0.0.1",18766)) as listener:
    threading.Thread(target=relay,daemon=True).start()
    with subprocess.Popen(["java","-Djava.awt.headless=true","-cp",cp,
                           "org.microemu.app.Headless","Smoke"],
                          stdout=subprocess.PIPE,stderr=subprocess.STDOUT) as proc:
        try:
            out = proc.communicate(timeout=4)[0]
        except subprocess.TimeoutExpired:
            proc.kill()
            out = proc.communicate()[0]
        print(out.decode(errors="replace")[-1700:])
        assert b"RH_SMOKE_OK" in out
