"""Prepare the CLDC source subset. No JCE, providers, key generation or Java SE runtime."""
import hashlib
from pathlib import Path
import re
import urllib.request
from zipfile import ZipFile


def artifact(name, digest, url):
    dest = Path("build", name)
    if not dest.exists():
        dest.write_bytes(urllib.request.urlopen(url,timeout=60).read())
    if hashlib.sha256(dest.read_bytes()).hexdigest() != digest:
        raise ValueError(name)
    return dest


def prepare(folder):
    url = "https://repo.maven.apache.org/maven2/org/bouncycastle/bcprov-jdk14/{0}/bcprov-jdk14-{0}-sources.jar"
    src = ZipFile(artifact("bc-src.jar","919394e8238516b85e9007ec1226378ad46749ddf70195013425c1574867f833",url.format("1.83")))
    legacy = ZipFile(artifact("bc170.jar","e97e7fe64550046962e785092a3cf51ca98d0f81236c0d114e5354da7e504994",url.format("1.70")))
    arrays = artifact("Arrays.java","66dd9e984e5deab1aceb7d1a75106e7ed4a78d726b5cbcda2afdaaac5b6cfec9",
        "https://raw.githubusercontent.com/bcgit/bc-java/r1rv83/core/src/main/j2me/org/bouncycastle/util/Arrays.java")
    classes = """crypto/BlockCipher crypto/CipherParameters crypto/CryptoException
        crypto/DataLengthException crypto/InvalidCipherTextException crypto/OutputLengthException
        crypto/RuntimeCryptoException crypto/modes/AEADCipher crypto/modes/AEADBlockCipher
        crypto/modes/GCMSIVBlockCipher crypto/modes/gcm/GCMMultiplier crypto/modes/gcm/GCMUtil
        crypto/modes/gcm/Tables4kGCMMultiplier crypto/engines/AESEngine crypto/params/AEADParameters
        crypto/params/KeyParameter crypto/params/ParametersWithIV math/raw/Bits math/raw/Interleave
        util/Pack util/Bytes util/Longs util/Integers util/Arrays"""
    files=[]
    for name in classes.split():
        path="org/bouncycastle/"+name+".java"
        # Earlier standalone AES block engine does not require the Java SE provider registry.
        z=legacy if name=="crypto/engines/AESEngine" else src
        text=z.read(path).decode().replace("\r","")
        if name=="crypto/modes/GCMSIVBlockCipher":
            text=text.replace("AESEngine.newInstance()", "new AESEngine()")
        if name=="crypto/params/KeyParameter":
            text=text.split("    public KeyParameter reverse()")[0]+"}\n"
            text=text.replace("import org.bouncycastle.util.Arrays;","")
        if name=="util/Arrays":
            text=arrays.read_text()
            methods=re.findall(r"^    (?:public|private) static [^{;]+\{.*?^    }",text,re.M|re.S)
            chosen=[m for m in methods if any(sig in " ".join(m.split()) for sig in (
                "boolean constantTimeAreEqual( byte[]", "byte[] clone(byte[] data)",
                "byte[] copyOfRange(", "int getLength(", "void fill( byte[] array, byte "))]
            text="package org.bouncycastle.util;\npublic class Arrays {\n"+"\n".join(chosen)+"\n}"
        dest=Path(folder,Path(path).name)
        dest.write_text(text,encoding="utf8")
        files.append(str(dest))
    license_text=""
    for z in (src,legacy):
        license_text+=z.read("org/bouncycastle/LICENSE.java").decode().split("/**")[1].split("*/")[0]+"\n"
    return files,license_text.encode()
