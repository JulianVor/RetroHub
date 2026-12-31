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
maven="https://repo.maven.apache.org/maven2/"
mm=bc.artifact("mmapi.jar","9de8726d16d559da98bd36b30e83c992ced946200e80d93a9f4c61f71ceda6af",
               maven+"org/microemu/microemu-jsr-135/2.0.4/microemu-jsr-135-2.0.4.jar")
with zipfile.ZipFile(mm) as src,zipfile.ZipFile("build/video.jar","w") as out:
    for control in ("VideoControl","GUIControl"):
        name="javax/microedition/media/control/"+control+".class"
        out.writestr(name,src.read(name))
apis.append("build/video.jar")
# Signatures of the location, contact and sensor APIs. The phone brings the real classes, the JAR does not contain these.
location=tempfile.TemporaryDirectory(dir="build")
run("build/ecj-4.6.1.jar","-1.3","-target","1.1","-bootclasspath",os.pathsep.join(apis),"-d",location.name,"mobile/jsr179","mobile/jsr75","mobile/jsr256","mobile/jsr82","mobile/nokia")
apis.append(location.name)
zx=bc.artifact("zxing-src.jar","922f2c8a57490000a0497c1d7434c828d04f0f3fd79663ccb99b46260c350f1f",
               maven+"com/google/zxing/core/1.7/core-1.7-sources.jar")
apache=bc.artifact("apache-2.txt","cfc7749b96f63bd31c3c42b5c471bf756814053e847c10f3eb003417bc523d30",
                   "https://www.apache.org/licenses/LICENSE-2.0.txt")
with zipfile.ZipFile(zx) as src:
    for name in src.namelist():
        if name.startswith("com/google/zxing/") and name.endswith(".java") and ".." not in name:
            src.extract(name,sources.name)
library,license_text=bc.prepare(sources.name)
run("build/ecj-4.6.1.jar","-1.3","-target","1.1","-encoding","UTF-8","-bootclasspath",
    os.pathsep.join(apis),"-sourcepath",sources.name,"-d",classes.name,"mobile/RetroHub.java","mobile/HomeScreen.java","mobile/Podcasts.java","mobile/PodcastPanel.java","mobile/PlayerExtras.java","mobile/Headset.java","mobile/Presence.java","mobile/Lights.java","mobile/Probe.java","mobile/PodcastView.java","mobile/PodcastFiles.java","mobile/Downloads.java","mobile/Maps.java","mobile/MapStore.java","mobile/MapView.java","mobile/MapTrack.java","mobile/Tilt.java","mobile/PlaceList.java","mobile/ShopIcon.java","mobile/Hours.java","mobile/WeatherCanvas.java","mobile/PhonePlanner.java","mobile/Agenda.java","mobile/MonthView.java","mobile/Departures.java","mobile/DirectionPicker.java","mobile/HomeRoute.java","mobile/StopFavorite.java","mobile/Position.java","mobile/Cell.java","mobile/AddressBook.java","mobile/Chat.java","mobile/PhotoSync.java","mobile/Gallery.java","mobile/Jpeg.java","mobile/Camera.java","mobile/DeviceLink.java","mobile/Scan.java","mobile/Snapshot.java","mobile/Qr.java",*library)
run("build/proguard-base-6.2.2.jar","-injars",classes.name,"-outjars","build/pre.jar",
    "-libraryjars",os.pathsep.join(apis),"-microedition","-dontshrink","-dontoptimize",
    "-dontobfuscate","-keep","class RetroHub { *; }")

attrs = """MIDlet-Name: RetroHub
MIDlet-Version: 0.34.1
MIDlet-Vendor: RetroHub
MIDlet-1: RetroHub,,RetroHub
MicroEdition-Configuration: CLDC-1.1
MicroEdition-Profile: MIDP-2.0
MIDlet-Permissions-Opt: javax.microedition.io.Connector.http,
 javax.microedition.io.Connector.https,\n javax.microedition.media.control.VideoControl.getSnapshot,\n javax.microedition.location.Location,\n javax.microedition.pim.ContactList.write,\n javax.microedition.io.Connector.file.read,\n javax.microedition.io.Connector.file.write,\n javax.microedition.io.Connector.serversocket,\n javax.microedition.io.Connector.datagramreceiver,\n javax.microedition.io.Connector.sensor
"""
jar = Path("dist/RetroHub.jar")
with zipfile.ZipFile("build/pre.jar") as src, zipfile.ZipFile(jar,"w") as out:
    out.writestr(zipfile.ZipInfo("META-INF/MANIFEST.MF"),(attrs+"\n").replace("\n","\r\n"))
    out.writestr(zipfile.ZipInfo("BC-LICENSE.txt"),license_text,zipfile.ZIP_DEFLATED)
    out.writestr(zipfile.ZipInfo("ZXING-LICENSE.txt"),b"ZXing 1.7 - Copyright ZXing authors\n"+apache.read_bytes(),zipfile.ZIP_DEFLATED)
    for icon in ("calendar.png","tasks.png","near.png","contacts.png","chatgpt.png","photos.png"):
        out.writestr(zipfile.ZipInfo("icons/"+icon),Path("mobile",icon).read_bytes())
    for name in sorted(src.namelist()):
        if name.endswith(".class"):
            data = src.read(name)
            assert data[6:8] == b"\x00-" and (name != "RetroHub.class" or b"StackMap" in data)
            out.writestr(zipfile.ZipInfo(name),data,zipfile.ZIP_DEFLATED)
jad = attrs.replace("\n ","") + f"MIDlet-Jar-URL: RetroHub.jar\nMIDlet-Jar-Size: {jar.stat().st_size}\n"
Path("dist/RetroHub.jad").write_bytes(jad.replace("\n","\r\n").encode())
print(jad)
