import threading
from io import BytesIO
from urllib.error import HTTPError

import pytest
from PIL import Image

from server import connections as c, device as d, gallery as g, photos as p
from tests.test_photos import JPEG, Reply, phone, transfer, ui  # noqa: F401
from tests.test_phone_server import act


def picture(w, h, wide=True):
    im = Image.new("RGB", (w, h), (0, 0, 255))
    im.paste((255, 0, 0), (0, 0, w//2, h) if wide else (0, 0, w, h//2))  # Left half red.
    out = BytesIO()
    im.save(out, "JPEG", quality=95)
    return out.getvalue()


@pytest.fixture
def cloud(phone, monkeypatch):  # noqa: F811
    media = {f"m{i}": dict(id=f"m{i}", baseUrl=f"https://lh3.googleusercontent.com/m{i}", mimeType="image/jpeg", filename=f"DSC{i}.JPG",
             mediaMetadata=dict(creationTime=f"2026-12-{i+1:02d}T23:30:00Z", width="3200", height="2400")) for i in range(11)}
    media["v"] = dict(media["m1"], id="v", mimeType="video/mp4")
    calls, urls = [], []

    def get(url, params, timeout):
        calls.append((url.rsplit("/", 1)[1], dict(params)))
        google = phone.google
        if google.error:
            return Reply(google.body, google.error)
        if url.endswith(":batchGet"):
            assert len(params["mediaItemIds"]) <= 50
            return Reply(dict(mediaItemResults=[dict(mediaItem=media[i]) if i in media else dict(status=dict(code=5)) for i in params["mediaItemIds"]]))
        rows = list(media.values())
        at = int(params.get("pageToken", 0))
        return Reply(dict(mediaItems=rows[at:at+8], **(dict(nextPageToken=str(at+8)) if at+8 < len(rows) else {})))

    def download(url):
        urls.append(url)
        name, _, size = url.rsplit("/", 1)[1].partition("=")
        if name not in media:
            raise HTTPError(url, 404, "", {}, None)
        w, h = (int(n) for n in size.removesuffix("-c").replace("w", "").replace("h", "").split("-"))
        if size.endswith("-c"):
            return picture(w, h)
        scale = min(w/3200, h/2400, 1)
        return picture(round(3200*scale), round(2400*scale))
    monkeypatch.setattr(type(phone.google), "get", staticmethod(get), raising=False)
    monkeypatch.setattr(g, "download", download)
    phone.media, phone.calls, phone.urls = media, calls, urls

    def ask(text):
        """Binary answers too."""
        phone.counter += 1
        nonce = b"RHQ1"+phone.counter.to_bytes(8, "big")
        r = phone.bulk.__globals__["post"](nonce+phone.cipher.encrypt(nonce, text.encode(), d.AAD))
        assert len(r.content) <= 32803
        return phone.cipher.decrypt(r.content[:12], r.content[12:], d.AAD)
    phone.ask = ask
    return phone


def opened(cloud, text="gallery"):
    import time
    for _ in range(200):
        reply = cloud.send(text)
        if reply != "WAIT":
            return reply
        text = "gallery"
        time.sleep(.01)
    raise AssertionError()


def test_sheet(cloud):
    head = opened(cloud).split("\t")
    assert head[0] == "G" and head[2] == "11"  # Without the video.
    assert opened(cloud).split("\t") == head and len(cloud.calls) == 2
    text, _, data = cloud.ask(f"gallery sheet {head[1]} 0 72 3").partition(b"\n")
    rows = text.decode().split("\t")
    # Newest first, in local time: 23:30 UTC is the next day.
    assert rows[:2] == ["S", "12.12.2026,3200,2400"] and len(rows) == 10
    im = Image.open(BytesIO(data))
    assert im.size == (216, 216) and not im.info.get("progressive") and cloud.urls[0].endswith("m10=w70-h70-c")
    # A photo deleted at Google leaves a gap.
    del cloud.media["m1"]
    text, _, data = cloud.ask(f"gallery sheet {head[1]} 9 72 3").partition(b"\n")
    im = Image.open(BytesIO(data))
    assert text.count(b"\t") == 2 and im.size == (216, 72) and im.getpixel((20, 30))[2] < 120


def test_view(cloud):
    token = opened(cloud).split("\t")[1]

    def view(*numbers):
        kind, _, data = cloud.ask(f"gallery view {token} "+" ".join(map(str, numbers))).partition(b"\n")
        assert kind == b"I\t3200\t2400", kind
        return Image.open(BytesIO(data))
    red = lambda im, x, y: im.getpixel((x, y))[0] > 180
    im = view(0, 240, 320, 0, 1, 0, 0)
    assert im.size == (240, 180) and red(im, 10, 90) and not red(im, 230, 90)
    im = view(0, 240, 320, 1, 1, 0, 0)  # Clockwise: left becomes top.
    assert im.size == (240, 320) and red(im, 120, 10) and not red(im, 120, 310)
    im = view(0, 240, 320, 0, 2, 0, 20)
    assert im.size == (240, 320) and red(im, 230, 100)
    before = len(cloud.urls)
    im = view(0, 240, 320, 0, 2, 9999, 9999)  # Clamped, and without asking Google again.
    assert im.size == (240, 320) and not red(im, 10, 100) and len(cloud.urls) == before
    for bad in ("11 240 320 0 1 0 0", "0 24 320 0 1 0 0", "0 240 320 2 1 0 0", "0 240 320 0 3 0 0", "0 240 320", "x"):
        assert cloud.send(f"gallery view {token} {bad}") == g.STALE
    assert cloud.send("gallery view 00000000 0 240 320 0 1 0 0") == g.STALE
    del cloud.media["m9"]
    assert "nicht mehr vorhanden" in cloud.send(f"gallery view {token} 1 240 320 0 1 0 0")


def test_addresses_are_renewed(cloud, monkeypatch):
    token = opened(cloud).split("\t")[1]
    monkeypatch.setattr(g, "URLS", -1)
    cloud.media["m10"]["baseUrl"] += "0"
    cloud.media["m100"] = {}
    cloud.ask(f"gallery view {token} 0 240 320 0 1 0 0")
    assert cloud.calls[-1] == ("mediaItems:batchGet", dict(mediaItemIds=["m10"])) and "m100=" in cloud.urls[-1]


def test_list_is_read_again(cloud):
    first = opened(cloud)
    token = first.split("\t")[1]
    asked = len(cloud.calls)
    # Nothing has changed: read again, but the phone may keep its stored list. The same after a restart of the server.
    assert opened(cloud, "gallery new") == first and len(cloud.calls) > asked
    c._phone["device"].pop("gallery")
    assert cloud.send(f"gallery tiles {token} 72 0") == g.STALE
    assert opened(cloud) == first and cloud.ask(f"gallery tiles {token} 72 0")[:1] == b"S"
    cloud.media["m99"] = dict(cloud.media["m1"], id="m99")
    assert opened(cloud) == first
    transfer(cloud, f"a/A.JPG\t{len(JPEG)}\t0")
    # The old list answers while the new one is on its way.
    hold = threading.Event()
    g.lister.submit(hold.wait, 5)
    assert cloud.send("gallery") == "WAIT" and cloud.ask(f"gallery tiles {token} 72 0")[:1] == b"S"
    hold.set()
    second = opened(cloud)
    assert second != first and second.endswith("\t12") and cloud.send(f"gallery tiles {token} 72 0") == g.STALE
    # A failure keeps the list and is not remembered.
    cloud.google.error, cloud.google.body = 500, {}
    assert opened(cloud, "gallery new").startswith("E\t")
    cloud.google.error = None
    assert cloud.ask(f"gallery tiles {second.split(chr(9))[1]} 72 0")[:1] == b"S" and opened(cloud) == second
    act(cloud.ui, "toggle", "photos", value="photos")
    assert cloud.send("gallery").startswith("E\tAm PC") and "gallery" not in c._phone["device"]


def test_old_grant_needs_a_new_sign_in(cloud):
    cloud.google.error, cloud.google.body = 403, dict(error=dict(message="Request had insufficient authentication scopes.", status="PERMISSION_DENIED"))
    assert "Erlaubnis zum Ansehen fehlt" in opened(cloud)
    cloud.google.error = None
    assert opened(cloud).startswith("G\t")  # Failures are not kept.


def test_only_google_addresses():
    for url in ("http://lh3.googleusercontent.com/x", "https://example.org/x", "https://googleusercontent.com.example.org/x"):
        with pytest.raises(ValueError):
            g.download(url)


def test_deleting_needs_proof(cloud):
    line = f"a/A.JPG\t{len(JPEG)}\t0"
    copy = line.replace("A.JPG", "B.JPG")
    cloud.google.result = dict(mediaItem=dict(id="m3"))
    assert transfer(cloud, line) == "DONE" and transfer(cloud, copy) == "KNOWN"
    ask = b"V"+"\n".join([line, copy, line.replace("A.JPG", "C.JPG")]).encode()
    assert cloud.bulk(ask) == "V\t110"
    del cloud.media["m3"]
    assert cloud.bulk(ask) == "V\t000"
    cloud.google.error, cloud.google.body = 500, {}
    assert cloud.bulk(ask).startswith("E\t")


def test_photos_from_before(cloud):
    """Entries of older versions have no id, so nothing proves them."""
    who = p.account(dict(email="demo@example.org"))
    with p.closing(p.database()) as db, db:
        db.execute("DROP TABLE photos")
        db.execute("CREATE TABLE photos(account TEXT, key TEXT, content TEXT, stamp TEXT, PRIMARY KEY(account, key))")
        db.execute("INSERT INTO photos VALUES(?,?,'x','')", (who, p.fingerprint("a/A.JPG\t9\t0")))
    assert cloud.bulk(b"La/A.JPG\t9\t0") == "L\t0" and cloud.bulk(b"Va/A.JPG\t9\t0") == "V\t0"


NOW = 1_800_000_000


def cloud_photo(name, seconds, ident=None, size=(3200, 2400)):
    return dict(id=ident or name, name=name, taken=seconds, width=size[0], height=size[1])


def merged(items, lines, known=None):
    return [(items[c]["id"] if c is not None else None, lines[n].split("\t")[0] if n is not None else None)
            for _, c, n in g.merge(items, lines, known or {})]


def test_every_photo_once():
    a, b, new = f"1/A.JPG\t10\t{NOW}", f"1/B.JPG\t20\t{NOW+100}", f"1/N.JPG\t30\t{NOW+200}"
    items = [cloud_photo("X.JPG", NOW+150), cloud_photo("B.JPG", NOW+99, "b"), cloud_photo("A.JPG", NOW, "a")]
    known = {p.fingerprint(a): "a", p.fingerprint(b): "b"}
    # Newest first, both sides mixed, uploaded ones only once.
    assert merged(items, [a, b, new], known) == [(None, "1/N.JPG"), ("X.JPG", None), ("b", "1/B.JPG"), ("a", "1/A.JPG")]
    # A renamed copy with the same content belongs to the same photo.
    copy = f"2/COPY.JPG\t10\t{NOW+5000}"
    assert merged(items, [a, copy], dict(known, **{p.fingerprint(copy): "a"}))[-1] == ("a", "1/A.JPG")
    assert len(merged(items, [a, copy], dict(known, **{p.fingerprint(copy): "a"}))) == 3
    # The same file in two folders, sent by neither.
    assert merged([], [new, new.replace("1/", "9/")]) == [(None, "1/N.JPG")]
    # Deleted at Google: only on the phone again.
    assert merged([], [a], known) == [(None, "1/A.JPG")]


def test_uploads_from_before_have_no_id():
    one, two = f"100/DSC1.JPG\t10\t{NOW}", f"101/DSC1.JPG\t11\t{NOW+90000}"
    known = {p.fingerprint(one): None, p.fingerprint(two): None}
    # The camera clock is one hour off, writing took two seconds.
    items = [cloud_photo("DSC1.JPG", NOW+90000+3598, "2"), cloud_photo("DSC1.JPG", NOW+3598, "1")]
    assert merged(items, [one, two], known) == [("2", "101/DSC1.JPG"), ("1", "100/DSC1.JPG")]
    # One of them was deleted at Google. It must not hide behind the other.
    assert merged(items[:1], [one, two], known) == [("2", "101/DSC1.JPG"), (None, "100/DSC1.JPG")]
    # A changed clock is no obstacle if the name is unique.
    assert merged([cloud_photo("dsc1.jpg", 5, "1")], [one], known) == [("1", "100/DSC1.JPG")]
    # Without any record the time has to fit.
    assert merged([cloud_photo("DSC1.JPG", NOW+3600, "1")], [one]) == [("1", "100/DSC1.JPG")]
    assert len(merged([cloud_photo("DSC1.JPG", NOW+400, "1")], [one])) == 2
    assert len(merged([cloud_photo("DSC1.JPG", NOW+90000, "1")], [one])) == 2


def test_sent_twice():
    items = [cloud_photo("A.JPG", NOW, "1"), cloud_photo("A.JPG", NOW, "2"), cloud_photo("", 0, "3"), cloud_photo("", 0, "4")]
    line = f"1/A.JPG\t10\t{NOW}"
    assert merged(items, [line], {p.fingerprint(line): "2"}) == [("1", "1/A.JPG"), ("3", None), ("4", None)]


def test_mixed_list(cloud, monkeypatch):
    token = opened(cloud).split("\t")[1]
    assert cloud.bulk(b"G0\n"+f"1/A.JPG\t9\t{NOW}\n1/B.JPG\t9\t{NOW-1}".encode()) == "OK"
    part = b"G2\n"+f"1/C.JPG\t9\t{NOW-2}".encode()
    assert cloud.bulk(part) == "OK" == cloud.bulk(part)
    assert cloud.bulk(b"G9\nx\t1\t1").startswith("E\t") and cloud.bulk(b"G0\nbroken").startswith("E\t")
    rows = cloud.send(f"gallery mix {token} 3 0").split("\n")
    assert rows[:4] == ["M\t14", "- 0 15.01.2027", "- 1 15.01.2027", "- 2 15.01.2027"] and rows[4] == "0 - 12.12.2026" and len(rows) == 15
    assert cloud.send(f"gallery mix {token} 4 0") == g.STALE
    monkeypatch.setattr(g, "REPLY", 60)
    text, at = [], 0
    while at < 14:
        part = cloud.send(f"gallery mix {token} 3 {at}").split("\n")[1:]
        text += part
        at += len(part)
    assert text == rows[1:]
    head, _, data = cloud.ask(f"gallery tiles {token} 72 3 0 10 5").partition(b"\n")
    assert head.count(b"\t") == 4 and Image.open(BytesIO(data)).size == (216, 144)
    assert cloud.send(f"gallery tiles {token} 72 11") == g.STALE == cloud.send(f"gallery tiles {token} 7 1")
    assert len(f"gallery tiles {token} 160"+" 12345"*9) < 99


def test_many_photos(cloud):
    """Full parts pass both ways."""
    token = opened(cloud).split("\t")[1]
    lines = [f"100MSDCF/DSC{i:05d}.JPG\t{3000000+i}\t{NOW+i*60}" for i in range(2000)]
    for at in range(0, 2000, 400):
        assert cloud.bulk(f"G{at}\n".encode()+"\n".join(lines[at:at+400]).encode()) == "OK"
    at = 0
    while at < 2011:
        head, *rows = cloud.ask(f"gallery mix {token} 2000 {at}").decode().split("\n")
        assert head == "M\t2011" and rows
        at += len(rows)
    assert at == 2011


def test_old_uploads_get_their_id(cloud):
    """Deleting needs an id that Google confirms. Name and time of a recorded upload lead to it, a guess does not."""
    from datetime import datetime
    who = p.account(dict(email="demo@example.org"))
    seconds = int(datetime.fromisoformat("2026-12-04T23:30:00+00:00").timestamp())
    good, copy, other, never = (f"1/{n}\t9\t{t}" for n, t in (("DSC3.JPG", seconds+3600), ("COPY.JPG", 5), ("DSC4.JPG", seconds), ("DSC5.JPG", seconds+2*86400)))
    p.remember(who, p.fingerprint(good), "same")
    p.remember(who, p.fingerprint(copy), "same")
    p.remember(who, p.fingerprint(other), "other")  # Same name, but another day.
    lines = "\n".join((good, copy, other, never))
    assert cloud.bulk(b"V"+lines.encode()) == "V\t0000"
    token = opened(cloud).split("\t")[1]
    assert cloud.bulk(b"G0\n"+lines.encode()) == "OK"
    assert cloud.send(f"gallery mix {token} 4 0").startswith("M\t")
    assert cloud.bulk(b"V"+lines.encode()) == "V\t1100"
    del cloud.media["m3"]
    assert cloud.bulk(b"V"+lines.encode()) == "V\t0000"


def test_never_stuck(cloud):
    """What cannot be deleted for lack of proof can be sent, and is proven afterwards."""
    line = f"a/A.JPG\t{len(JPEG)}\t0"
    copy = line.replace("A.JPG", "B.JPG")
    who = p.account(dict(email="demo@example.org"))
    content = p.hashlib.sha256(JPEG).hexdigest()
    for x in (line, copy):  # From a version before 0.25, and nothing at Google fits by name.
        p.remember(who, p.fingerprint(x), content)
    both = f"{line}\n{copy}".encode()
    cloud.google.result = dict(mediaItem=dict(id="m3"))
    assert cloud.bulk(b"V"+both) == "V\t00" and cloud.bulk(b"L"+both) == "L\t00"
    assert transfer(cloud, line) == "DONE" and len(cloud.google.uploads) == 1
    assert cloud.bulk(b"V"+both) == "V\t11" and cloud.bulk(b"L"+both) == "L\t11"  # The copy is proven, too.
    # Deleted at Google: new again on both sides.
    gone = cloud.media.pop("m3")
    assert cloud.bulk(b"V"+both) == "V\t00" and cloud.bulk(b"L"+both) == "L\t00"
    cloud.google.result = dict(mediaItem=dict(id="m4"))
    assert transfer(cloud, copy) == "DONE" and cloud.bulk(b"V"+both) == "V\t11"
    assert gone and transfer(cloud, line) == "KNOWN" and len(cloud.google.uploads) == 2
    # Without permission to look nothing is sent again and again, but nothing is deleted either.
    cloud.google.error, cloud.google.body = 403, dict(error=dict(message="insufficient authentication scopes"))
    assert cloud.bulk(b"L"+both) == "L\t11" and cloud.bulk(b"V"+both).startswith("E\t")
