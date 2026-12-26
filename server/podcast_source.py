"""Bounded public HTTPS reads for podcast metadata and MP3 enclosures."""
import ipaddress
import json
import re
import socket
import time
from contextlib import contextmanager
from email.utils import parsedate_to_datetime
from urllib.parse import urljoin, urlsplit, urlencode
from xml.etree import ElementTree as ET

import urllib3

PICKS = {
    "brainpain": ("Brainpain", "Florian Heider & Klengan", "https://cdn.audiorella.com/podcasts/1598-brainpain/feed.rss"),
    "hack": ("Gemischtes Hack", "Felix Lobrecht & Tommi Schmitt", "https://feeds.megaphone.fm/GLT8390938385"),
}


def endpoint(url):
    p = urlsplit(url)
    if (len(url)>4096 or p.scheme!="https" or not p.hostname or p.port not in (443,None)
            or p.username is not None or not re.fullmatch(r"[a-z0-9.-]+",p.hostname)
            or "\\" in url or any(ord(c)<33 for c in url)):
        raise ValueError("Adresse")
    return p


def public_ip(host):
    # Pin the checked IPv4 address, retaining SNI and certificate verification.
    addresses = socket.getaddrinfo(host,443,socket.AF_INET,socket.SOCK_STREAM)
    for entry in addresses:
        ip = ipaddress.ip_address(entry[4][0])
        if not ip.is_global or ip.is_multicast or ip.is_reserved:
            raise ValueError("Adresse")
    return addresses[0][4][0]


@contextmanager
def source(url, limit, seconds):
    deadline = time.monotonic()+seconds
    for _ in range(7):
        p = endpoint(url)
        pool = urllib3.HTTPSConnectionPool(public_ip(p.hostname),443,server_hostname=p.hostname,
            assert_hostname=p.hostname,cert_reqs="CERT_REQUIRED")
        response = None
        try:
            path = (p.path or "/")+("?"+p.query if p.query else "")
            if path.startswith("//") or time.monotonic()>=deadline:
                raise ValueError()
            response = pool.urlopen("GET",path,headers={"Host":p.hostname,"User-Agent":"RetroHub/0.10 Podcast",
                "Accept-Encoding":"identity"},preload_content=False,redirect=False,retries=False,
                timeout=urllib3.Timeout(connect=5,read=12))
            if response.status in (301,302,303,307,308):
                url = urljoin(url,response.headers["location"])
                continue
            size = int(response.headers.get("content-length",0))
            if response.status!=200 or not 0<=size<=limit or response.headers.get("content-encoding","identity")!="identity":
                raise ValueError()
            def blocks():
                total = 0
                for chunk in response.stream(32768,decode_content=False):
                    total += len(chunk)
                    if total>limit or time.monotonic()>deadline:
                        raise ValueError()
                    yield chunk
                if not total or (size and total!=size):
                    raise ValueError()
            yield blocks(), size
            return
        finally:
            if response is not None:
                response.close()
            pool.close()
    raise ValueError("Weiterleitungen")


def read(url, limit):
    with source(url,limit,25) as (blocks,_):
        return b"".join(blocks)


def text(value,n=90):
    return " ".join((value or "").split())[:n]


def search(term):
    url="https://itunes.apple.com/search?"+urlencode(dict(term=term,media="podcast",entity="podcast",country="DE",limit=12))
    result=[]
    for item in json.loads(read(url,512000))["results"]:
        feed=item.get("feedUrl","")
        try:
            endpoint(feed)
        except ValueError:
            continue
        result.append((text(item.get("collectionName")),text(item.get("artistName")),feed))
    return result


class RSS(ET.TreeBuilder):
    def doctype(self,*args):
        raise ValueError("DTD")


def artwork(node):
    for image in node.findall("{*}image"):
        url=image.get("href") or image.findtext("url")
        if url:
            try:
                endpoint(url)
                return url
            except ValueError:
                continue
    return ""


def episodes(url):
    channel=ET.fromstring(read(url,6*1024*1024),parser=ET.XMLParser(target=RSS())).find("channel")
    items=[]
    seen=set()
    default=artwork(channel)
    for entry in channel.iterfind("item"):
        enclosure=entry.find("enclosure")
        if enclosure is None:
            continue
        audio=enclosure.get("url","")
        try:
            path=endpoint(audio).path
        except ValueError:
            continue
        if not (enclosure.get("type","").lower() in ("audio/mpeg","audio/mp3") or path.lower().endswith(".mp3")):
            continue
        try:
            date=parsedate_to_datetime(entry.findtext("pubDate","")).strftime("%d.%m.%y")
        except (ValueError,TypeError,OverflowError):
            date=""
        guid=text(entry.findtext("guid"),1024) or audio.split("?")[0]
        if guid not in seen:
            seen.add(guid)
            items.append((guid,text(entry.findtext("title"),100) or "Folge",date,audio,artwork(entry),default))
    if not items:
        raise ValueError("Keine MP3-Folgen")
    return text(channel.findtext("title"),50) or "Podcast",items
