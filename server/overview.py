"""Start page: what the phone gets and what still needs attention."""
from datetime import datetime, timezone
from html import escape

from planner.google import BERLIN
from . import chatgpt, connections, maps, photos, podcasts, transit, weather
from .device import LABELS
from .layout import confirm, more, page, pill


def tile(title, state, look, text, link, label):
    return (f'<article><div class="top"><h2>{title}</h2>{pill(state, look)}</div><p>{text}</p>'
            f'<div class="end"><a href="{link}">{label} →</a></div></article>')


def card(row, body):
    head = f'<h2>{escape(row["code"]+" "+row["name"])}</h2>'
    if not body:
        return f'<article class="sky">{head}<p>Das Wetter ist gerade nicht erreichbar. In einer halben Minute neu laden.</p></article>'
    # The phone gets the same values.
    lines = weather.payload(body, False).decode().split("\n")
    days = ""
    for line in lines[4:9]:
        day, span, sort, chance = line.split(" ")
        days += f'<div><b>{day}</b> <span>{span.replace("/", " bis ")}</span><small>{sort} · {chance}</small></div>'
    return (f'<article class="sky">{head}<p class="now">{escape(lines[2])}</p><small>{escape(lines[3])} · Stand {escape(lines[1][-5:])} Uhr</small>'
            f'<div class="days">{days}</div></article>')


def sky(csrf, choices, code):
    rows = weather.refresh(weather.spots(), False)
    secret = f'<input type="hidden" name="csrf" value="{csrf}">'
    cards = "".join(card(*r) for r in rows) or '<article class="sky"><h2>Noch kein Ort gewählt</h2><p>Füge unten den ersten Wetterort hinzu.</p></article>'
    listed = ""
    for i, (row, _) in enumerate(rows):
        hidden = secret+f'<input type="hidden" name="spot" value="{row["id"]}">'
        up = f'<form method="post">{hidden}<button class="secondary" name="action" value="up">Nach oben</button></form>' if i else ""
        listed += (f'<div class="row list"><b>{escape(row["name"])}<small>{escape(row["code"])}</small></b>{up}'
                   +confirm("Entfernen", f'{escape(row["name"])} aus der Liste entfernen?',
                            f'<form method="post">{hidden}<button class="danger" name="action" value="remove">Jetzt entfernen</button></form>')+"</div>")
    form = (f'<form method="post">{secret}'
            '<label for="plz">Postleitzahl in Deutschland</label><div class="row">'
            f'<input id="plz" type="text" name="code" value="{code}" required inputmode="numeric" pattern="[0-9]{{5}}" maxlength="5" placeholder="z. B. 10115">'
            "<button>Ort suchen</button></div></form>")
    if len(rows) >= weather.MAX_SPOTS:
        form = f"<p>Alle {weather.MAX_SPOTS} Plätze sind belegt.</p>"
    edit = f"<p>Am W995 wechselst du im Wetter mit links und rechts zwischen den Orten.</p>{listed}{form}"
    edit = more("Wetterorte verwalten", edit) if rows and not choices else "<h2>Wetterorte</h2>"+edit
    return (f"<main>{choices}</main>" if choices else "")+f'<div class="skies" tabindex="0" role="group" aria-label="Wetter">{cards}</div><article class="spots">{edit}</article>'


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
    areas = maps.rows()
    tiles += tile("Karten", f"{len(areas)} Karte"+("" if len(areas)==1 else "n"), "good" if areas else "",
                  escape(", ".join(row["name"] for row in areas)) or "Ort und Umkreis wählen, am W995 offline nutzen.",
                  "/maps", "Meine Karten" if areas else "Anlegen")
    subs = podcasts.shows()
    tiles += tile("Podcasts", f"{len(subs)} Abo"+("" if len(subs)==1 else "s"), "good" if subs else "",
                  escape(", ".join(row[1] for row in subs)) or "Brainpain, Gemischtes Hack oder einen anderen Podcast wählen.",
                  "/podcasts", "Meine Folgen" if subs else "Entdecken")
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
        "<p>Die Wetterorte gelten für alle Geräte dieses Servers. Die Ortssuche läuft lokal, Open-Meteo erhält gerundete Koordinaten. "
        "Im WLAN-Test wird der Ortsname unverschlüsselt ans Handy übertragen.</p>")
    return page("/", "Übersicht", "", sky(csrf, choices, code)+f'<div class="grid">{tiles}</div>'+facts,
        'Ortsdaten <a href="https://www.geonames.org/">GeoNames</a> · Wetter <a href="https://open-meteo.com/">Open-Meteo</a> · '
        '<a href="https://creativecommons.org/licenses/by/4.0/">CC BY 4.0</a>')
