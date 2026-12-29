import time

import pytest
from fastapi.testclient import TestClient
from google.auth.exceptions import RefreshError

from server import app as s, connections as c, device as d, photos as p
from tests.test_phone_server import act, link, pair, post, ui  # noqa: F401

JPEG = b"\xff\xd8"+bytes(range(256))*400


class Reply:
    def __init__(self, data, status=200):
        self.data, self.status_code, self.text = data, status, data

    def json(self):
        return self.data

    def __enter__(self):
        return self

    def __exit__(self, *_):
        pass


class Google:
    session = property(lambda self: self)

    def __init__(self):
        self.uploads, self.items, self.albums, self.gone, self.error, self.result = [], [], 0, set(), None, None
        self.away = set()  # Deleted at Google.
        self.body, self.refusal = {}, Reply({}, 404)

    def get(self, url, params, timeout):
        if self.error:
            return Reply(self.body, self.error)
        return Reply(dict(mediaItemResults=[dict(status=dict(code=5)) if i in self.away else dict(mediaItem=dict(id=i)) for i in params["mediaItemIds"]]))

    def post(self, url, timeout, data=None, json=None, headers=None):
        if isinstance(self.error, Exception):
            raise self.error
        if self.error:
            return Reply(self.body, self.error)
        if url.endswith("/uploads"):
            assert headers["X-Goog-Upload-Protocol"] == "raw"
            self.uploads.append(data)
            return Reply(f"token{len(self.uploads)}")
        if url.endswith("/albums"):
            self.albums += 1
            return Reply(dict(id=f"album{self.albums}"))
        assert url.endswith("/mediaItems:batchCreate")
        if json["albumId"] in self.gone:
            return self.refusal
        self.items.append((json["albumId"], json["newMediaItems"][0]["simpleMediaItem"]))
        return Reply(dict(newMediaItemResults=[self.result or dict(mediaItem=dict(id="x"))]))


@pytest.fixture
def phone(ui, monkeypatch):  # noqa: F811
    google = Google()
    monkeypatch.setattr(d, "api_for", lambda *_: google)
    monkeypatch.setattr(c, "settings", lambda _: dict(ready=True))
    link("photos")
    phone = pair(ui, remember="yes")

    def bulk(body):
        phone.counter += 1
        nonce = b"RHP1"+phone.counter.to_bytes(8, "big")
        r = post(nonce+phone.cipher.encrypt(nonce, body, d.AAD))
        assert r.status_code == 200
        return phone.cipher.decrypt(r.content[:12], r.content[12:], d.AAD).decode()
    phone.bulk, phone.google, phone.ui = bulk, google, ui
    return phone


def transfer(phone, line, data=JPEG):
    assert phone.bulk(b"S"+line.encode()) == "OK"
    for at in range(0, len(data), p.CHUNK):
        assert phone.bulk(b"D"+at.to_bytes(4, "big")+data[at:at+p.CHUNK]) == "OK"
    phone.bulk(b"E")
    return finished(phone)


def finished(phone):
    for _ in range(200):
        reply = phone.send("photo")
        if reply != "WAIT":
            return reply
        time.sleep(.02)
    raise AssertionError()


def test_upload_once(phone):
    line = f"100MSDCF/DSC0ö1.JPG\t{len(JPEG)}\t1000"
    assert phone.send("photos") == "F\t0" and phone.bulk(b"L"+line.encode()) == "L\t0"
    assert transfer(phone, line) == "DONE"
    google = phone.google
    assert google.uploads == [JPEG] and google.items == [("album1", dict(fileName="DSC0ö1.JPG", uploadToken="token1"))]
    # Another clock zone is the same photo. Another size or time is not.
    others = [line, line.replace("\t1000", "\t4600"), line.replace("\t1000", "\t1002"), line.replace(str(len(JPEG)), "9")]
    assert phone.bulk(b"L"+"\n".join(others).encode()) == "L\t1100"
    # The same content under another name is recognised after the transfer.
    assert transfer(phone, f"101MSDCF/COPY.JPG\t{len(JPEG)}\t7") == "KNOWN"
    assert len(google.uploads) == 1 and phone.send("photos") == "F\t1"
    # A deleted album is replaced, a new sign-in keeps the list.
    google.gone.add("album1")
    assert transfer(phone, f"a/B.JPG\t{len(JPEG)+1}\t7", JPEG+b"x") == "DONE"
    assert google.items[-1][0] == "album2" and google.albums == 2
    assert "2 Fotos hochgeladen" in act(phone.ui, "open", "photos", value="photos")
    assert "erneut" in act(phone.ui, "forget", "photos", value="photos") and phone.send("photos") == "F\t2"
    assert "0 Fotos" in act(phone.ui, "forgotten", "photos", value="photos") and phone.bulk(b"L"+line.encode()) == "L\t0"


def test_interrupted_and_invalid(phone):
    line = f"a/A.JPG\t{len(JPEG)}\t0"
    lost = "E\tÜbertragung unterbrochen. Bitte neu starten."
    assert phone.send("photo") == lost == phone.bulk(b"D\0\0\0\0x") == phone.bulk(b"E")
    phone.bulk(b"S"+line.encode())
    part = b"D"+bytes(4)+JPEG[:p.CHUNK]
    assert phone.bulk(part) == "OK" == phone.bulk(part)  # Repeated after a lost answer.
    assert phone.bulk(b"D"+(9).to_bytes(4, "big")+b"wrong") == lost and phone.send("photo") == lost
    assert phone.bulk(b"D"+p.CHUNK.to_bytes(4, "big")+b"x"*p.CHUNK) == "OK"
    assert phone.bulk(b"D"+(2*p.CHUNK).to_bytes(4, "big")+b"x"*p.CHUNK) == lost  # Longer than announced.
    assert phone.bulk(b"E").startswith("E\tKein vollständiges")
    assert phone.bulk(b"Sa\t3\t0").startswith("E\t") and phone.bulk(f"Sa\t{p.SIZE+1}\t0".encode()).startswith("E\t")
    assert phone.bulk(b"?").startswith("E\t") and phone.bulk(b"Lbroken").startswith("E\t")
    assert not phone.google.uploads
    # Text commands stay small.
    phone.counter += 1
    nonce = b"RHQ1"+phone.counter.to_bytes(8, "big")
    assert post(nonce+phone.cipher.encrypt(nonce, b"x"*200, d.AAD)).status_code == 403
    assert post(b"RHP1"+bytes(d.BULK)).status_code == 413


@pytest.mark.parametrize("error,text", [(429, "später fortsetzen"), (500, "(500)"),
                                        (OSError(), "nicht erreichbar"), (RefreshError("x"), "neu verbinden")])
def test_google_trouble(phone, error, text):
    line = f"a/A.JPG\t{len(JPEG)}\t0"
    phone.google.error = error
    assert text in transfer(phone, line)
    phone.google.error, phone.google.result = None, dict(status=dict(message="No\nspace"))
    assert transfer(phone, line) == "E\tGoogle hat das Foto nicht angenommen: No space"
    phone.google.result = None
    assert phone.bulk(b"L"+line.encode()) == "L\t0" and transfer(phone, line) == "DONE"


@pytest.mark.parametrize("status,error,text", [
    (403, dict(message="x", details=[dict(reason="SERVICE_DISABLED")]), "Photos Library API aktivieren"),
    (403, dict(message="Request had insufficient authentication scopes.", status="PERMISSION_DENIED"), "neu verbinden"),
    (401, dict(message="x", status="UNAUTHENTICATED"), "neu verbinden"),
    (403, dict(message="Some\nother reason", status="PERMISSION_DENIED"), "(Upload, 403 PERMISSION_DENIED): Some other reason")])
def test_refusal_names_reason(phone, capsys, status, error, text):
    phone.google.error, phone.google.body = status, dict(error=error)
    assert text in transfer(phone, f"a/A.JPG\t{len(JPEG)}\t0")
    assert f"Upload {status}" in capsys.readouterr().out


def test_album_refused(phone):
    google = phone.google
    google.gone.add("album1")
    google.refusal = Reply(dict(error=dict(message="No permission to add media items to this album.", status="PERMISSION_DENIED")), 403)
    assert transfer(phone, f"a/A.JPG\t{len(JPEG)}\t0") == "DONE" and google.items[0][0] == "album2"
    google.gone.add("album2")
    google.refusal = Reply(dict(error=dict(message="Other", status="PERMISSION_DENIED")), 403)
    assert "Speichern, 403" in transfer(phone, f"a/B.JPG\t{len(JPEG)+1}\t0", JPEG+b"x") and google.albums == 2


def test_chunked_request(phone, monkeypatch):
    # Sony Ericsson phones send larger bodies in pieces, without a length.
    def pieces(data, **_):
        return TestClient(s.app).post("/v1/sync", content=iter([data[:3000], data[3000:]]),
                                      headers={"content-type": "application/octet-stream"})
    line = f"a/A.JPG\t{len(JPEG)}\t0"
    monkeypatch.setitem(phone.bulk.__globals__, "post", pieces)
    assert transfer(phone, line) == "DONE" and phone.google.uploads == [JPEG]
    assert pieces(b"x"*(d.BULK+1)).status_code == 413 and pieces(b"x").status_code == 413
    assert TestClient(s.app).post("/v1/ping", content=iter([b"x"])).status_code == 413


def test_needs_grant(phone):
    act(phone.ui, "toggle", "photos", value="photos")
    assert phone.send("photos").startswith("E\tAm PC") and phone.bulk(b"Sa\t9\t0").startswith("E\tAm PC")
    act(phone.ui, "toggle", "photos", value="photos")
    assert phone.send("photos").startswith("E\t")
    act(phone.ui, "grant", target="photos", uid="photos", device_id=c._phone["device"]["grant_id"])
    assert phone.send("photos") == "F\t0"
    assert s.BULK > p.CHUNK
