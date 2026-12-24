"""Google contacts for the phone. Read only, kept in memory."""
import time
import unicodedata

from google.auth.exceptions import RefreshError

WINDOW, KEEP = 24, 1800
KINDS = {"mobile": ("Mobil", "M"), "workmobile": ("Mobil Arbeit", "M"), "home": ("Privat", "H"), "work": ("Arbeit", "W"),
         "main": ("Haupt", "O"), "other": ("Sonstige", "O"), "homefax": ("Fax privat", "F"), "workfax": ("Fax Arbeit", "F"),
         "otherfax": ("Fax", "F"), "pager": ("Pager", "O"), "workpager": ("Pager", "O"), "googlevoice": ("Google Voice", "O")}


def clean(text, size=80):
    return " ".join(str(text or "").split())[:size]


def short(text, size):
    return text.encode()[:size].decode("utf8", "ignore").strip()


def kind(x, default):
    raw = clean(x.get("type"), 24)
    return KINDS.get(raw.lower(), (raw or default, "O"))


def birthday(x):
    date = x.get("date") or {}
    if not date.get("day") or not date.get("month"):
        return ""
    return f'{date["day"]:02d}.{date["month"]:02d}.'+(str(date["year"]) if date.get("year") else "")


def person(x):
    """Name parts and lines of kind, label, value and extras. None without any content."""
    name = (x.get("names") or [{}])[0]
    lines = []
    for key, sign, label in (("phoneNumbers", "T", "Telefon"), ("emailAddresses", "E", "E-Mail")):
        for item in x.get(key, []):
            if clean(item.get("value")):
                title, code = kind(item, label)
                lines.append((sign, title, clean(item["value"]), code))
    for item in x.get("organizations", []):
        for key, sign, label in (("name", "O", "Firma"), ("title", "P", "Position")):
            if clean(item.get(key)):
                lines.append((sign, label, clean(item[key])))
    for item in x.get("addresses", []):
        if clean(item.get("formattedValue")):
            title, code = kind(item, "Adresse")
            lines.append(("A", title, clean(item["formattedValue"], 160), code,
                          *(clean(item.get(k)) for k in ("streetAddress", "postalCode", "city", "country"))))
    lines += [("B", "Geburtstag", birthday(b)) for b in x.get("birthdays", [])[:1] if birthday(b)]
    given = clean(" ".join(filter(None, (name.get("givenName"), name.get("middleName")))))
    shown = clean(name.get("displayName")) or next((v[2] for sign in "OTEA" for v in lines if v[0] == sign), "")
    return dict(name=shown, given=given, family=clean(name.get("familyName")), lines=lines) if shown else None


def order(p):
    plain = "".join(c for c in unicodedata.normalize("NFD", p["name"].casefold()) if not unicodedata.combining(c))
    return not "a" <= plain[:1] <= "z", plain


def load(api):
    return sorted(filter(None, map(person, api.contacts())), key=order)


def letters(rows):
    """First position of each letter, such as A0B12. The rest follows as #."""
    first = {}
    for i, p in enumerate(rows):
        other, plain = order(p)
        first.setdefault("#" if other else plain[0].upper(), i)
    return "".join(f"{letter}{i}" for letter, i in first.items())


def window(rows, start):
    if start and start >= len(rows):
        raise ValueError()
    lines = [f"K\t{start}\t{len(rows)}\tKontakte\t{letters(rows)}"]
    for i, p in enumerate(rows[start:start+WINDOW], start):
        sub = next((v[2] for sign in "TEOA" for v in p["lines"] if v[0] == sign and v[2] != p["name"]), "")
        lines.append(f'{i}\t{short(sub, 50)}\t{short(p["name"], 80)}')
    return "\n".join(lines)


def card(p):
    text = "\t".join(("V", p["name"], p["given"], p["family"]))
    for line in p["lines"]:
        more = "\n"+"\t".join(line)
        if len((text+more).encode()) > 4500:
            break
        text += more
    return text


def trouble(error):
    if isinstance(error, RefreshError):
        return "Google-Anmeldung abgelaufen. Kontakte im Dashboard trennen und neu verbinden."
    if isinstance(error, RuntimeError) and error.args[:1] == (403,):
        return "Google verweigert den Zugriff. In der Google Cloud Console die People API aktivieren."
    return "Google-Kontakte gerade nicht erreichbar."


def command(dev, text, uid, connect):
    """contacts, contacts new, people START or person NUMBER. Access was checked by the caller."""
    held = dev.get("people")
    if held and (held["uid"] != uid or time.monotonic()-held["stamp"] > KEEP):
        held = dev.pop("people") and None
    if text.startswith("contacts"):
        if not held or text == "contacts new":
            dev.pop("people", None)
            try:
                rows = load(connect())
            except Exception as error:
                return "E\t"+trouble(error)
            held = dev["people"] = dict(uid=uid, rows=rows, stamp=time.monotonic())
        return window(held["rows"], 0)
    if not held:
        return "E\tAnsicht abgelaufen. Bitte Kontakte neu öffnen."
    name, number = text.split()
    return window(held["rows"], int(number)) if name == "people" else card(held["rows"][int(number)])
