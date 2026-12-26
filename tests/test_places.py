from datetime import date

import pytest

from server import map_places as p


@pytest.mark.parametrize("text,out", [
    ("24/7", "0-1440,=,=,=,=,=,=,="),
    ("Mo-Sa 07:00-22:00; PH off", "420-1320,=,=,=,=,=,,="),
    ("Mo-Fr 08:00-12:00,14:00-18:00; Sa 9:00-13:00", "480-720+840-1080,=,=,=,=,540-780,,?"),
    ("Su-Th 18:00-01:00, Fr,Sa 18:00-02:00", "1080-1500,=,=,=,1080-1560,=,1080-1500,?"),
    ("Mo-Su 10:00-20:00; Tu off", "600-1200,,600-1200,=,=,=,=,?"),
    ("08:00-20:00", "480-1200,=,=,=,=,=,=,="),
    ("Sa,Su,PH 07:00-16:00", ",=,=,=,=,420-960,=,="),
    ("Mo-Fr 10:00-12:00, Mo 15:00-18:00", "600-720+900-1080,600-720,=,=,=,,=,?"),
    ("Mo-Fr 17:00-24:00+", "1020-1440,=,=,=,=,,=,?"),
    ("Sa 22:00-26:00", ",=,=,=,=,1320-1560,,?"),
    ("off", ",=,=,=,=,=,=,="),
    ("", ""), (None, ""),
    ("Tu-Su 17:00+", "!Di-So 17:00+"),
    ("PH off", "!Feiertag geschlossen"),
    ("May-Sep 12:00-22:00", "!May-Sep 12:00-22:00"),
    ('"nach Vereinbarung"', '!"nach Vereinbarung"'),
    ("Mo[1] 10:00-12:00", "!Mo[1] 10:00-12:00"),
    ("Mo-Fr 10:00-19:00; Sa 99:00-12:00", "!Mo-Fr 10:00-19:00; Sa 99:00-12:00"),
])
def test_hours(text, out):
    assert p.hours(text) == out


def test_holidays():
    assert p.easter(2026) == date(2026, 4, 5) and p.easter(2027) == date(2027, 3, 28)
    hamburg, bavaria = p.holidays("HH", 2026), p.holidays("BY", 2026)
    assert date(2026, 10, 31) in hamburg and date(2026, 11, 1) not in hamburg
    assert date(2026, 6, 4) in bavaria and date(2026, 1, 6) in bavaria and date(2026, 5, 14) in bavaria
    assert date(2026, 11, 18) in p.holidays("SN", 2026) and p.holidays("", 2026) == []
    assert (p.state(53.55, 10), p.state(48.137, 11.575), p.state(48.8566, 2.3522)) == ("HH", "BY", "")


def row(**more):
    base = dict(type="node", lat="53.5", lon="10", amenity="", shop="", name="", brand="", operator="", hours="", phone="", other="",
                street="", number="", city="", cuisine="")
    return list(dict(base, **more).values())


def test_block():
    data, count = p.block([
        row(shop="supermarket", name="Müller\tMarkt", hours="24/7", phone="+49 40 1; +49 40 2", street="Weg", number="1", city="Ort"),
        row(type="way", lat="53.50001", shop="supermarket", name="müller markt"),
        row(lat="53.6", shop="supermarket", name="Müller Markt"),
        row(amenity="atm"), row(amenity="restaurant", name="Da Ugo", cuisine="italian;pizza;x"), row(shop="vacant", name="Leer"),
        row(shop="books"), row(shop="books", name="Buch & Co"), row(lat="x", shop="kiosk"), ["kaputt"]], "HH", date(2026, 12, 26))
    head, body = data.split(b"\n", 1)
    mark, free, parts = head.decode().split("\t")
    assert mark == "H" and "20261226" in free and "20281225" in free and count == 5
    found = {}
    for part in parts.split():
        start, size = map(int, part[1:].split(":"))
        found[part[0]] = [line.split("\t") for line in body[start:start+size].decode().splitlines()]
    assert sorted(found) == ["G", "R", "S", "X"] and len(found["S"]) == 2 and all(len(r) == 8 for g in found.values() for r in g)
    near = next(r for r in found["S"] if r[5])
    assert near[3:] == ["Müller Markt", "0-1440,=,=,=,=,=,=,=", "Weg 1, Ort", "+49 40 1", ""]
    assert found["G"][0][3] == "Geldautomat" and found["R"][0][7] == "Italienisch, Pizza" and found["X"][0][7] == "Bücher"


def test_requests(monkeypatch):
    waits, answers = [], [OSError(), b"<html>busy", b'node\t53.5\t10\t\tkiosk\t"A ""B"""'+b"\t"*9+b"\n"]
    monkeypatch.setattr(p.time, "sleep", waits.append)
    asked = []

    class Opener:
        def open(self, request, timeout):
            asked.append(request)
            answer = answers.pop(0) if len(answers) > 1 else answers[0]
            if isinstance(answer, Exception):
                raise answer
            return p.io.BytesIO(answer)
    data, count = p.fetch(53.5, 10, 3, Opener(), "RetroHub/1", lambda part: None)
    assert count == 1 and 'A "B"' in data.decode() and waits[:2] == [10, 10] and len(asked) == 3
    assert asked[0].get_header("User-agent") == "RetroHub/1"
    assert len(p.boxes(53.5, 10, 15)) == 9 and len(p.boxes(53.5, 10, 5)) == 1
    answers[:] = [OSError()]
    with pytest.raises(OSError):
        p.fetch(53.5, 10, 3, Opener(), "RetroHub/1", lambda part: None)
