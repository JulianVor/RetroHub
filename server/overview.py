"""Start page: what the phone gets and what still needs attention."""
from datetime import datetime, timezone
from html import escape

from planner.google import BERLIN
from . import chatgpt, connections, photos, transit, weather
from .device import LABELS
from .layout import more, page, pill


def tile(title, state, look, text, link, label):
    return (f'<article><div class="top"><h2>{title}</h2>{pill(state, look)}</div><p>{text}</p>'
            f'<div class="end"><a href="{link}">{label} →</a></div></article>')


def sky(csrf, choices, code):
    row = weather.current()
    body = weather.forecast().body.decode() if row else ""
    head = "<h2>Noch kein Ort gewählt</h2>"
    if row:
        head = f'<h2>{escape(row["code"]+" "+row["name"])}</h2>'
        lines = body.split("\n")
        if len(lines) >= 9:
            # The phone gets exactly these lines.
            days = ""
            for line in lines[4:9]:
                day, span, sort, chance = line.split(" ")
                days += f"<div><b>{day}</b><br>{span.replace("/", " bis ")}<small>{sort} · {chance}</small></div>"
            head += (f'<p class="now">{escape(lines[2])}</p><small>{escape(lines[3])} · Stand {escape(lines[1][-5:])} Uhr</small>'
                     f'<div class="days">{days}</div>')
        else:
            head += "<p>Das Wetter ist gerade nicht erreichbar. In einer halben Minute neu laden.</p>"
    form = (f'<form method="post"><input type="hidden" name="csrf" value="{csrf}">'
            '<label for="plz">Postleitzahl in Deutschland</label><div class="row">'
            f'<input id="plz" type="text" name="code" value="{code}" required inputmode="numeric" pattern="[0-9]{{5}}" maxlength="5" placeholder="z. B. 10115">'
            "<button>Ort suchen</button></div></form>")
    form = more("Ort ändern", form) if row and not choices else form
    return f'<article class="sky">{head}{form}</article>'+(f"<main>{choices}</main>" if choices else "")


def render(request, csrf, stats, choices="", code=""):
    dev, links = connections.state(request)
    missing = [LABELS[k][0] for k, v in links.items() if v["active"] and dev and dev["verified"] and k not in dev["allowed"]]
    if not dev or not dev["verified"]:
        phone = "Nicht gekoppelt", "warn", "Erst nach dem Koppeln bekommt das Handy Abfahrten, ChatGPT und Google-Dienste.", "Koppeln"
    elif missing:
        phone = "Freigabe fehlt", "warn", "Verbunden, aber noch nicht freigegeben: "+", ".join(missing), "Freigeben"
    else:
        names = ", ".join(LABELS[k][0] for k in LABELS if k in dev["allowed"])
        phone = "Gekoppelt", "good", "Freigegeben: "+names if names else "Wetter und Abfahrten ohne Google.", "Verwalten"
    tiles = tile("W995", *phone[:3], "/integrations", phone[3])
    stops = transit.stops()
    tiles += tile("Abfahrten", f"{len(stops)} Haltestelle"+("" if len(stops) == 1 else "n"), "good" if stops else "",
                  escape(", ".join(s["name"] for s in stops)) or "Haltestellen und Linien für das Handy auswählen.",
                  "/transit", "Bearbeiten" if stops else "Einrichten")
    saved = chatgpt.store()
    model = next((m["name"] for m in saved.get("models", []) if m["slug"] == saved.get("model")), "") if saved.get("refresh") else ""
    tiles += tile("ChatGPT", *(("Verbunden", "good", "Modell: "+escape(model or "automatisch"), "/chatgpt", "Öffnen") if saved.get("refresh")
                  else ("Nicht verbunden", "", "Mit deinem ChatGPT-Tarif am W995 fragen.", "/chatgpt", "Verbinden")))
    using = [LABELS[k][0] for k in LABELS if links.get(k, {}).get("active")]
    text = ", ".join(using) or "Kalender, Tasks, Kontakte und Fotos verbinden."
    if links.get("photos"):
        number, last = photos.summary(links["photos"])
        if number:
            text += f"<br>{number} Foto{'' if number == 1 else 's'} hochgeladen, zuletzt {escape(last)}"
    tiles += tile("Google", f"{len(using)} von {len(LABELS)} aktiv", "good" if using else "", text, "/integrations", "Verwalten")
    hits, total, last = stats
    try:
        stamp = datetime.strptime(last, "%d.%m.%Y · %H:%M:%S").replace(tzinfo=timezone.utc)
        last = stamp.astimezone(BERLIN).strftime("%d.%m.%Y, %H:%M Uhr")
    except ValueError:
        pass  # No request yet.
    facts = more("Technik und Datenschutz",
        f"<p>RetroHub {transit.VERSION}<br>Antworten auf Verbindungstest und Wetter: {hits} ({total} B)<br>Letzter Abruf: {last}</p>"
        "<p>Der Wetterort gilt für alle Geräte dieses Servers. Die Ortssuche läuft lokal, Open-Meteo erhält gerundete Koordinaten. "
        "Im WLAN-Test wird der Ortsname unverschlüsselt ans Handy übertragen.</p>")
    return page("/", "Übersicht", "", sky(csrf, choices, code)+f'<div class="grid">{tiles}</div>'+facts,
        'Ortsdaten <a href="https://www.geonames.org/">GeoNames</a> · Wetter <a href="https://open-meteo.com/">Open-Meteo</a> · '
        '<a href="https://creativecommons.org/licenses/by/4.0/">CC BY 4.0</a>')
