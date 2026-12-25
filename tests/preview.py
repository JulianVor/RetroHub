"""Render the built MIDlet's actual drawing code at two canvas heights."""
import os
import subprocess
from pathlib import Path

cp = os.pathsep.join(["build/microemulator-2.0.4.jar", "dist/RetroHub.jar", "build"])
subprocess.run(["javac", "--release", "8", "-encoding", "UTF-8", "-cp", cp, "-d", "build",
                "tests/WeatherPreview.java", "tests/PreviewFonts.java"], check=True)
with subprocess.Popen(["java", "-Djava.awt.headless=true", "-cp", cp,
                       "org.microemu.app.Headless", "WeatherPreview"],
                      stdout=subprocess.PIPE, stderr=subprocess.STDOUT) as proc:
    try:
        log = proc.communicate(timeout=4)[0]
    except subprocess.TimeoutExpired:
        proc.kill()
        log = proc.communicate()[0]
    assert b"PREVIEW_OK" in log, log
for name in ("weather", "winter", "compact", "scrolled", "places", "missing"):
    path = Path("build", name+".png")
    assert path.is_file()
    print(path)
