import base64
import hashlib
import json
import re
import sqlite3
import threading
import time
from http.server import BaseHTTPRequestHandler, ThreadingHTTPServer
from urllib.parse import parse_qs, urlencode, urlsplit

import pytest
from cryptography.hazmat.primitives.asymmetric.padding import PKCS1v15
from cryptography.hazmat.primitives.asymmetric.rsa import generate_private_key
from cryptography.hazmat.primitives.hashes import SHA256

from server import chatgpt as g, connections as c
from tests.test_phone_server import pair, ui  # noqa: F401

KEY = generate_private_key(65537, 2048)


def b64(data):
    return base64.urlsafe_b64encode(data).rstrip(b"=").decode()


def number(n):
    return b64(n.to_bytes((n.bit_length()+7)//8, "big"))


class OpenAI:
    """A small copy of the documented endpoints."""

    def __init__(self):
        self.seen, self.claims, self.scope, self.serial = [], {}, g.SCOPE, 0
        self.refresh_error = self.failure = self.no_search = None
        self.valid, self.gate = "", threading.Event()
        self.gate.set()
        self.events = [dict(type="response.output_text.delta", delta="**Hallo** "),
                       dict(type="response.output_text.delta", delta="Wört\nzwei"), dict(type="response.completed")]
        outer = self

        class Handler(BaseHTTPRequestHandler):
            protocol_version = "HTTP/1.1"

            def log_message(self, *_):
                pass

            def reply(self, status, data):
                raw = json.dumps(data).encode()
                self.send_response(status)
                self.send_header("Content-Length", str(len(raw)))
                self.end_headers()
                self.wfile.write(raw)

            def do_GET(self):
                if self.path.endswith("jwks.json"):
                    n = KEY.public_key().public_numbers()
                    return self.reply(200, dict(keys=[dict(kid="k", kty="RSA", n=number(n.n), e=number(n.e))]))
                assert self.path == "/v1/models" and self.headers["Authorization"] == "Bearer "+outer.valid
                self.reply(200, dict(models=[dict(slug="hidden", visibility="hide"), dict(slug="m-1", display_name="Eins", visibility="list"),
                                             dict(slug="m-2", display_name="Zwei <b>", visibility="list")]))

            def do_POST(self):
                body = self.rfile.read(int(self.headers["Content-Length"]))
                if self.path == "/v1/responses":
                    return self.stream(json.loads(body))
                fields = {k: v[0] for k, v in parse_qs(body.decode()).items()}
                outer.seen.append((self.path.rsplit("/", 1)[1], fields))
                if self.path.endswith("revoke"):
                    return self.reply(200, {})
                if fields["grant_type"] == "refresh_token" and outer.refresh_error:
                    return self.reply(*outer.refresh_error)
                outer.serial += 1
                outer.valid = f"access-{outer.serial}"
                head = b64(json.dumps(dict(alg="RS256", kid="k")).encode())+"."+b64(json.dumps(outer.claims).encode())
                token = head+"."+b64(KEY.sign(head.encode(), PKCS1v15(), SHA256()))
                self.reply(200, dict(access_token=outer.valid, refresh_token=f"refresh-{outer.serial}", id_token=token,
                                     expires_in=3600, scope=outer.scope))

            def stream(self, body):
                outer.seen.append(("responses", body))
                if self.headers["Authorization"] != "Bearer "+outer.valid:
                    return self.reply(401, dict(detail="no"))
                if outer.failure:
                    return self.reply(*outer.failure)
                if outer.no_search and "tools" in body:
                    return self.reply(400, dict(error=dict(code="subscription_sharing_unsupported_capability", param="tools")))
                self.send_response(200)
                self.send_header("Transfer-Encoding", "chunked")
                self.end_headers()
                for i, event in enumerate(outer.events):
                    data = f"event: x\ndata: {json.dumps(event)}\n\n".encode()
                    self.wfile.write(b"%x\r\n%s\r\n" % (len(data), data))
                    self.wfile.flush()
                    if not i:
                        outer.gate.wait(5)
                self.wfile.write(b"0\r\n\r\n")

        self.server = ThreadingHTTPServer(("127.0.0.1", 0), Handler)
        self.url = f"http://127.0.0.1:{self.server.server_port}"
        threading.Thread(target=self.server.serve_forever, daemon=True).start()


@pytest.fixture
def web(ui, monkeypatch):  # noqa: F811
    ai = OpenAI()
    monkeypatch.setattr(g, "ISSUER", ai.url)
    monkeypatch.setattr(g, "ACCOUNTS", ai.url+"/api/accounts/")
    monkeypatch.setattr(g, "API", ai.url+"/v1")
    g.pending.clear()
    yield ui, ai
    ai.gate.set()
    ai.server.shutdown()
    ai.server.server_close()


def post(ui, action, **fields):  # noqa: F811
    return ui.post("/chatgpt", data=dict(csrf=g.csrf, action=action, **fields))


def begin(ui, action="connect"):  # noqa: F811
    page = post(ui, action).text
    link = re.search('href="([^"]+authorize[^"]+)"', page)[1].replace("&amp;", "&")
    return {k: v[0] for k, v in parse_qs(urlsplit(link).query).items()}


def back(query, **more):
    return g.CALLBACK+"?"+urlencode(dict(dict(code="c", state=query["state"], client_id="oaiapp_1"), **more))


def claims(ai, query, **more):
    ai.claims = dict(dict(iss=ai.url, aud="oaiapp_1", exp=time.time()+60, nonce=query["nonce"], sub="s", email="a@example.org"), **more)


def connect(ui, ai):  # noqa: F811
    query = begin(ui)
    claims(ai, query)
    return query, post(ui, "finish", address=back(query)).text


def test_sign_in(web):
    ui, ai = web  # noqa: F811
    assert "Mit ChatGPT fortfahren" in ui.get("/chatgpt").text
    query, page = connect(ui, ai)
    assert query["client_id"] == "dynamic_agent_client" and query["agent_name_hint"] == "RetroHub"
    assert query["ext_agent_host_id"].startswith("urn:uuid:") and query["redirect_uri"].startswith("http://127.0.0.1:1455/")
    sent = ai.seen[0][1]
    assert sent["client_id"] == "oaiapp_1" and sent["resource"] == g.API
    assert b64(hashlib.sha256(sent["code_verifier"].encode()).digest()) == query["code_challenge"]
    assert "Du nutzt jetzt deinen ChatGPT-Tarif" in page and "a@example.org" in page
    assert '<option value="m-1" selected>Eins' in page and "Zwei &lt;b&gt;" in page and "value=\"hidden\"" not in page
    post(ui, "model", slug="m-2")
    post(ui, "model", slug="other")
    assert g.store()["model"] == "m-2"
    page = post(ui, "test", q="Hallo <i>").text
    assert "Hallo &lt;i&gt;" in page and "Hallo Wört\nzwei" in page
    body = ai.seen[-1][1]
    assert body["model"] == "m-2" and body["store"] is False and body["stream"] is True
    assert set(body) == {"model", "instructions", "input", "store", "stream", "tools"}
    # Tokens are encrypted at rest and never shown.
    with sqlite3.connect(g.os.environ["RH_DB"]) as db:
        blob = db.execute("SELECT payload FROM chatgpt").fetchone()[0]
    assert b"refresh-1" not in blob and "refresh-1" not in page and "access-1" not in page
    host = g.store()["host"]
    post(ui, "leave")
    assert ai.seen[-1] == ("revoke", dict(token="refresh-1", token_type_hint="refresh_token", client_id="oaiapp_1"))
    assert g.store() == dict(host=host, client="oaiapp_1", subject="s", email="a@example.org")
    # The registration is reused, another account gets its own.
    again = begin(ui)
    assert again["client_id"] == "oaiapp_1" and "agent_name_hint" not in again and again["login_hint"] == "a@example.org"
    claims(ai, again, sub="other")
    assert "anderes ChatGPT-Konto" in post(ui, "finish", address=back(again)).text
    assert begin(ui, "other")["client_id"] == "dynamic_agent_client"


def test_rejected_sign_in(web):
    ui, ai = web  # noqa: F811
    assert "abgelaufen" in post(ui, "finish", address="x").text
    query = begin(ui)
    assert "gehört nicht" in post(ui, "finish", address=back(query, state="x")).text
    assert "abgebrochen" in post(ui, "finish", address=back(query, error="access_denied")).text
    for wrong in (dict(nonce="x"), dict(aud="y"), dict(iss="https://example.org"), dict(exp=1), dict(sub="")):
        query = begin(ui)
        claims(ai, query, **wrong)
        assert "nicht prüfen" in post(ui, "finish", address=back(query)).text, wrong
        assert "abgelaufen" in post(ui, "finish", address=back(query)).text
    ai.scope = "openid email"
    assert "Erlaubnis" in connect(ui, ai)[1]
    assert "refresh" not in g.store()
    assert ui.post("/chatgpt", data=dict(action="connect")).status_code == 403


def test_refresh(web):
    ui, ai = web  # noqa: F811
    connect(ui, ai)
    assert g.access() == "access-1"
    # Several requests replace a rotating token only once.
    g.store(dict(g.store(), expires=0))
    jobs = [threading.Thread(target=g.access) for _ in range(4)]
    [j.start() for j in jobs]
    [j.join() for j in jobs]
    assert g.store()["refresh"] == "refresh-2" and ai.serial == 2
    # Rejected before its time: renewed once, then the question is repeated.
    ai.valid = "changed"
    assert "Hallo" in post(ui, "test", q="x").text and ai.serial == 3
    g.store(dict(g.store(), renewed=0))
    g.keep()
    for _ in range(100):
        # The mock counts the request before the background worker saves its response.
        if ai.serial == 4 and g.store()["refresh"] == "refresh-4":
            break
        time.sleep(.02)
    assert ai.serial == 4 and g.store()["refresh"] == "refresh-4"
    g.store(dict(g.store(), expires=0))
    ai.refresh_error = (503, {})
    assert "nicht erreichbar" in post(ui, "test", q="x").text and g.store()["refresh"] == "refresh-4"
    ai.refresh_error = (400, dict(error="invalid_grant"))
    page = post(ui, "test", q="x").text
    assert "neu anmelden" in page and "refresh" not in g.store()
    assert g.command({}, "chat") == "E\t"+g.AGAIN


@pytest.mark.parametrize("status,data,text", [
    (429, dict(error=dict(code="subscription_sharing_usage_limit_exceeded")), "Limit ist erreicht"),
    (403, dict(detail="region"), "Region"), (400, dict(error=dict(code="subscription_sharing_unsupported_capability")), "Modell"),
    (503, "x", "antwortet gerade nicht (503)")])
def test_failures(web, status, data, text):
    ui, ai = web  # noqa: F811
    connect(ui, ai)
    ai.failure = (status, data)
    assert text in post(ui, "test", q="x").text


@pytest.mark.parametrize("last,text", [
    (dict(type="response.failed", response=dict(error=dict(code="subscription_sharing_usage_limit_exceeded"))), "Limit ist erreicht"),
    (dict(type="response.incomplete"), "unvollständig"), (None, "abgebrochen")])
def test_broken_stream(web, last, text):
    ui, ai = web  # noqa: F811
    connect(ui, ai)
    ai.events = ai.events[:1]+([last] if last else [])
    page = post(ui, "test", q="x").text
    assert text in page and "Hallo" in page


def wait(phone):
    for _ in range(200):
        reply = phone.send("chat")
        if reply.startswith("G\t0"):
            return reply
        time.sleep(.02)
    raise AssertionError(reply)


def test_phone(web):
    ui, ai = web  # noqa: F811
    phone = pair(ui, remember="yes")
    assert "Dashboard" in phone.send("chat")
    connect(ui, ai)
    assert phone.send("chat") == "G\t0\t0\t0"
    assert phone.send("ask 0").startswith("E\t") and phone.send("say 1 x").startswith("E\t")
    assert phone.send("say 0 alt") == "OK" and phone.send("say 0 Wie groß ") == "OK" and phone.send("say 1 ist Köln?") == "OK"
    ai.gate.clear()
    assert phone.send("ask 2").startswith("G\t1\t0\t1\nQWie groß ist Köln?")
    # The answer grows while everything else keeps working.
    for _ in range(100):
        if "Hallo" in phone.send("chat 0"):
            break
        time.sleep(.02)
    assert phone.send("chat 0") == "G\t1\t0\t1\nQWie groß ist Köln?\nAHallo"
    assert phone.send("status") == "REMEMBER"
    phone.send("say 0 x")
    assert "läuft noch" in phone.send("ask 1")
    ai.gate.set()
    assert wait(phone) == "G\t0\t0\t1\nQWie groß ist Köln?\nAHallo Wört\nAzwei"
    phone.send("say 0 Und Bonn?")
    phone.send("ask 1")
    assert wait(phone).startswith("G\t0\t1\t2\nQUnd Bonn?")
    assert [(m["role"], m["content"]) for m in ai.seen[-1][1]["input"]] == [
        ("user", "Wie groß ist Köln?"), ("assistant", "**Hallo** Wört\nzwei"), ("user", "Und Bonn?")]
    assert phone.send("chat 0").startswith("G\t0\t0\t2\nQWie")
    assert phone.send("chat new") == "G\t0\t0\t0" == phone.send("chat")
    # A sign-out ends the conversation.
    phone.send("say 0 x")
    phone.send("ask 1")
    wait(phone)
    post(ui, "leave")
    assert phone.send("chat").startswith("E\t") and "chat" not in c._phone["device"]


def test_search(web):
    ui, ai = web  # noqa: F811
    connect(ui, ai)
    phone = pair(ui, remember="yes")
    ai.events.insert(0, dict(type="response.web_search_call.in_progress"))
    ai.gate.clear()
    phone.send("say 0 Wann spielt der HSV?")
    phone.send("ask 1")
    for _ in range(100):
        if "Suche" in phone.send("chat"):
            break
        time.sleep(.02)
    assert phone.send("chat").endswith("\nASuche im Internet …")
    ai.gate.set()
    assert "Suche" not in wait(phone)
    assert ai.seen[-1][1]["tools"] == [dict(type="web_search")] and "Suche im Internet" in ai.seen[-1][1]["instructions"]
    # Refused at once or within the stream: answered without search.
    ai.no_search = True
    page = post(ui, "test", q="x").text
    assert "Hallo Wört" in page and "keine Websuche" in page
    assert "tools" not in ai.seen[-1][1] and "keinen Internetzugriff" in ai.seen[-1][1]["instructions"]
    ai.no_search = None
    ai.events = [dict(type="response.failed", response=dict(error=dict(code="subscription_sharing_unsupported_capability")))]
    count = len(ai.seen)
    assert "Modell geht hier nicht" in post(ui, "test", q="x").text and len(ai.seen) == count+2


def test_pages():
    text = "Ärger mit langen Wörtern "*700
    turn = dict(q="ß"*400, a="", error="")
    seen = []
    for size in range(0, len(text), 900):
        turn["a"] = text[:size]
        found = g.pages(turn)
        assert found[:len(seen)-1] == seen[:-1] and all(len(p.encode()) <= g.BYTES for p in found)
        seen = found
    turn["a"] = text
    joined = "\n".join(g.pages(turn))
    assert re.sub(r"\s", "", joined.replace("\nA", "")) == re.sub(r"\s", "", "Q"+turn["q"]+text)
    solid = g.pages(dict(q="x", a="ü"*6000, error="Ende"))
    assert "".join(solid).count("ü") == 6000 and solid[-1].endswith("\nEEnde")
    assert g.tidy("a\tb😀\u2028**c**") == "a bc"
    assert g.tidy("Am 3.1. ([hsv.de](https://hsv.de/a?b=1)).\ue200cite\ue202turn0\ue201") == "Am 3.1. (hsv.de)."
    assert g.tidy("Siehe [hsv.de](https://hs") == "Siehe hsv.de"
