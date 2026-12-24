import json

import pytest
from google.auth.exceptions import RefreshError

from planner.google import CONTACTS, Planner
from server import connections as c, contacts, device as d
from tests.test_connections import send, start, ui as desktop_ui  # noqa: F401
from tests.test_phone_server import act, link, pair, ui  # noqa: F401


def raw(name, *numbers, **more):
    first, _, last = name.partition(" ")
    return dict(names=[dict(displayName=name, givenName=first, familyName=last)],
                phoneNumbers=[dict(value=n, type="mobile") for n in numbers], **more)


JANA = raw("Jana Öztürk", "+49 (0)170 123", emailAddresses=[dict(value="j@example.org", type="work")],
           organizations=[dict(name="Firma\tX", title="Chefin")], birthdays=[dict(date=dict(day=3, month=4))],
           addresses=[dict(type="home", formattedValue="Weg 1\n12345 Ort", streetAddress="Weg 1", postalCode="12345", city="Ort")])


class Api:
    def __init__(self, rows):
        self.rows, self.calls, self.error = rows, 0, None

    def contacts(self):
        self.calls += 1
        if self.error:
            raise self.error
        return self.rows


def test_paging():
    seen = []

    class Reply:
        status_code = 200

        def __init__(self, data):
            self.data = data

        def __enter__(self):
            return self

        def __exit__(self, *_):
            pass

        def iter_content(self, _):
            yield json.dumps(self.data).encode()

    class Session:
        def request(self, method, url, params, **_):
            assert method == "GET" and url.startswith("https://people.googleapis.com/v1/people/me/connections")
            seen.append(dict(params))
            return Reply(dict(connections=[JANA]) if "pageToken" in params else dict(connections=[JANA], nextPageToken="n"))
    assert len(Planner(Session()).contacts()) == 2
    assert seen[1]["pageToken"] == "n" and "phoneNumbers" in seen[0]["personFields"]


def test_formats():
    rows = contacts.load(Api([raw("Zoe"), raw("ändern"), raw("Bert", "1"), raw("007"), {}, JANA,
                              dict(phoneNumbers=[dict(value="555", type="eigener Typ")])]))
    assert [p["name"] for p in rows] == ["ändern", "Bert", "Jana Öztürk", "Zoe", "007", "555"]
    assert contacts.letters(rows) == "A0B1J2Z3#4"
    lines = contacts.card(rows[2]).split("\n")
    assert lines == ["V\tJana Öztürk\tJana\tÖztürk", "T\tMobil\t+49 (0)170 123\tM", "E\tArbeit\tj@example.org\tW",
                     "O\tFirma\tFirma X", "P\tPosition\tChefin", "A\tPrivat\tWeg 1 12345 Ort\tH\tWeg 1\t12345\tOrt\t",
                     "B\tGeburtstag\t03.04."]
    assert contacts.card(rows[5]).split("\n")[1] == "T\teigener Typ\t555\tO"
    big = contacts.load(Api([raw("ß"*90, *["ü"*90]*90)]))
    assert len(contacts.card(big[0]).encode()) <= 4500
    full = contacts.load(Api([raw("ß"*90+str(i), "ü"*90) for i in range(30)]))
    assert len(contacts.window(full, 0).encode()) < 4900
    assert contacts.window([], 0) == "K\t0\t0\tKontakte\t"


def test_phone(ui, monkeypatch):  # noqa: F811
    api = Api([raw(f"Person {i:03d}", str(i)) for i in range(60)]+[JANA])
    monkeypatch.setattr(d, "api_for", lambda *_: api)
    link("tasks")
    phone = pair(ui, remember="yes")
    assert phone.send("contacts").startswith("E\t")
    link("tasks", "contacts")
    assert "Kontakte für W995 freigeben" in ui.get("/integrations").text
    assert phone.send("contacts").startswith("E\t") and not api.calls
    act(ui, "grant", target="contacts", uid="contacts", device_id=c._phone["device"]["grant_id"])
    first = phone.send("contacts").split("\n")
    assert first[0] == "K\t0\t61\tKontakte\tJ0P1" and len(first) == 25
    assert phone.send("people 48").split("\n")[1] == "48\t47\tPerson 047"
    assert phone.send("person 0").startswith("V\tJana Öztürk\t")
    assert phone.send("people 61").startswith("E\t") and phone.send("person 61").startswith("E\t")
    phone.send("contacts")
    assert api.calls == 1
    phone.send("contacts new")
    assert api.calls == 2
    # Tasks and contacts do not disturb each other.
    act(ui, "toggle", "contacts", value="contacts")
    assert "people" not in c._phone["device"]
    assert phone.send("person 0").startswith("E\t")
    act(ui, "toggle", "contacts", value="contacts")
    assert phone.send("contacts").startswith("E\t")  # Needs a new grant.


@pytest.mark.parametrize("error,text", [(RuntimeError(403), "People API"), (RefreshError("x"), "neu verbinden"), (OSError(), "nicht erreichbar")])
def test_trouble(error, text):
    api = Api([JANA])
    dev = {}
    assert contacts.command(dev, "contacts", "u", lambda: api).startswith("K\t")
    # Another account or a failed reload never shows old data.
    api.error = error
    assert text in contacts.command(dev, "contacts", "other", lambda: api)
    assert contacts.command(dev, "person 0", "u", lambda: api).startswith("E\t")


def test_dashboard(desktop_ui, monkeypatch):  # noqa: F811
    ui = desktop_ui
    monkeypatch.setattr(c, "exchange", lambda *a: dict(uid="abc", refresh="dummy", active=True, email="a@example.org", linked="01.01.2026"))
    r = send(ui, "connect", service="contacts", follow_redirects=False)
    assert "contacts.readonly" in r.headers["location"] and "tasks" not in r.headers["location"]
    api = Api([raw("Anna <b>", "123")])
    monkeypatch.setattr(c, "Planner", lambda _: api)
    ui.get(c.CALLBACK, params=dict(state=start(ui, "contacts"), code="fake"))
    text = send(ui, "open", "abc", service="contacts").text
    assert "1 Kontakte" in text and "Anna &lt;b&gt;" in text and "123" in text
    api.error = RuntimeError(403)
    assert "People API aktivieren" in send(ui, "open", "abc", service="contacts").text
    assert CONTACTS.endswith("contacts.readonly")
