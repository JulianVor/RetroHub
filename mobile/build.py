import hashlib
import os
import tempfile
from pathlib import Path
import subprocess
import urllib.request
import zipfile
import bc

root = Path(__file__).resolve().parents[1]
os.chdir(root)
Path("build").mkdir(exist_ok=True)
Path("dist").mkdir(exist_ok=True)
for line in Path("mobile/tools.lock").read_text().splitlines():
    digest, artifact = line.split()
    dest = Path("build", artifact.split("/")[-1])
    if not dest.exists():
        dest.write_bytes(urllib.request.urlopen("https://repo.maven.apache.org/maven2/"+artifact,timeout=60).read())
    if hashlib.sha256(dest.read_bytes()).hexdigest() != digest:
        raise ValueError(dest)

apis = ["build/cldcapi11-2.0.4.jar", "build/midpapi20-2.0.4.jar"]
def run(*args):
    subprocess.run(["java", "-jar", *args], check=True)

classes = tempfile.TemporaryDirectory(dir="build")
sources = tempfile.TemporaryDirectory(dir="build")
library,license_text=bc.prepare(sources.name)
run("build/ecj-4.6.1.jar","-1.3","-target","1.1","-encoding","UTF-8","-bootclasspath",
    os.pathsep.join(apis),"-d",classes.name,"mobile/RetroHub.java","mobile/WeatherCanvas.java","mobile/PhonePlanner.java","mobile/DeviceLink.java",*library)
run("build/proguard-base-6.2.2.jar","-injars",classes.name,"-outjars","build/pre.jar",
    "-libraryjars",os.pathsep.join(apis),"-microedition","-dontshrink","-dontoptimize",
    "-dontobfuscate","-keep","class RetroHub { *; }")

attrs = """MIDlet-Name: RetroHub
MIDlet-Version: 0.2.3
MIDlet-Vendor: RetroHub
MIDlet-1: RetroHub,,RetroHub
MicroEdition-Configuration: CLDC-1.1
MicroEdition-Profile: MIDP-2.0
MIDlet-Permissions-Opt: javax.microedition.io.Connector.http,
 javax.microedition.io.Connector.https
"""
jar = Path("dist/RetroHub.jar")
with zipfile.ZipFile("build/pre.jar") as src, zipfile.ZipFile(jar,"w") as out:
    out.writestr(zipfile.ZipInfo("META-INF/MANIFEST.MF"),(attrs+"\n").replace("\n","\r\n"))
    out.writestr(zipfile.ZipInfo("BC-LICENSE.txt"),license_text,zipfile.ZIP_DEFLATED)
    for name in sorted(src.namelist()):
        if name.endswith(".class"):
            data = src.read(name)
            assert data[6:8] == b"\x00-" and (name != "RetroHub.class" or b"StackMap" in data)
            out.writestr(zipfile.ZipInfo(name),data,zipfile.ZIP_DEFLATED)
jad = attrs.replace("\n ","") + f"MIDlet-Jar-URL: RetroHub.jar\nMIDlet-Jar-Size: {jar.stat().st_size}\n"
Path("dist/RetroHub.jad").write_bytes(jad.replace("\n","\r\n").encode())
print(jad)
