"""Only offer stops already returned to this paired phone."""
import re
import secrets
import time

from . import transit as t

STALE = "E\tAuswahl abgelaufen. Abfahrten neu laden."
CHANGED = "E\tFavoriten geändert. Bitte neu laden."


def open_stop(dev, source):
    before = next((s for s in t.stops() if s["id"] == source["id"]), None)
    stop = {k: (before or source)[k] for k in ("id", "name", "station") if k in (before or source)}
    saved = before["lines"] if before else []
    try:
        options = t.choices(stop, saved)
        offline = False
    except Exception:
        if not saved:
            return "E\tLinien gerade nicht erreichbar."
        options, offline = saved, True
    if not options:
        return "E\tKeine Linien gefunden."
    picked = [o["key"] for o in saved]
    if len(options) > 256:
        options.sort(key=lambda o: o["key"] not in picked)
    edit = dict(token=secrets.token_hex(8), expires=time.monotonic()+600, stop=stop,
                before=before, options=options[:256], picked=picked,
                hint="Nur gespeicherte Linien" if offline else "Erste 256 Richtungen" if len(options)>256 else "")
    dev["fav_edit"] = edit
    return page(edit, 0)


def page(edit, start):
    rows = edit["options"]
    if start >= len(rows):
        return STALE
    head = ["F", edit["token"], str(int(bool(edit["before"]))), t.clean(edit["stop"]["name"]),
            str(len(rows)), edit["hint"]]
    result = ["\t".join(head)]
    size = len(result[0].encode())
    for item in rows[start:]:
        agency, line, way = item["key"]
        label = line+" > "+(" / ".join(item["to"]) or str(way))
        if sum(o["key"][1:] == [line, way] for o in rows) > 1:
            label += " ("+agency+")"
        row = str(int(item["key"] in edit["picked"]))+"\t"+t.clean(label, 96)
        size += len(row.encode())+1
        if size > 4400:
            break
        result.append(row)
    return "\n".join(result)


def resolve(dev, text):
    match = re.fullmatch(r"(map|saved) ([0-9a-f]{8,12}) ([0-9]{1,2})", text)
    if match:
        token, saved = dev.get("fav_board", (None, []))
        rows = (dev.get("stop_windows", {}).get(match[2], []) if match[1] == "map"
                else saved if token == match[2] else [])
        i = int(match[3])
        return rows[i] if i < len(rows) else None
    if re.fullmatch(r"near [0-9]{1,2}", text):
        rows, i = dev.get("near", []), int(text[5:])
        return rows[i] if i < len(rows) else None

    return None


def command(dev, text, target=None):
    if text == "bus 3":
        saved = t.stops()
        if not saved:
            return "E\tKeine Favoriten. Unter „In der Nähe“ oder auf der Karte hinzufügen."
        token = secrets.token_hex(6)
        dev["fav_board"] = token, saved
        if target:
            saved = [dict(s, target=target[1]) if s["id"] == target[0] else s for s in saved]
        near = t.nearest(saved)
        # Fourth field: which stop the main menu shows.
        return t.compose(saved, True, t.MAX_ROWS).replace("\n", "\t"+token+(f"\t{near[0]}" if near else "")+"\n", 1)
    source = resolve(dev, text[4:])
    if source:
        return open_stop(dev, source)
    edit = dev.get("fav_edit")
    parts = text.split()
    if not edit or time.monotonic() >= edit["expires"] or len(parts)<3 or parts[2]!=edit["token"]:
        return STALE
    if re.fullmatch(r"fav page [0-9a-f]{16} [0-9]{1,3}", text):
        return page(edit, int(parts[3]))
    remove = text == "fav del "+edit["token"]
    if remove:
        if not edit["before"]:
            return STALE
    else:
        if not re.fullmatch(r"fav save [0-9a-f]{16} [0-9a-f]{1,64}", text):
            return STALE
        # Least significant bit = first direction. Fits the 100-byte command limit.
        mask = int(parts[3], 16)
        options = edit["options"]
        if mask >> len(options):
            return STALE
        lines = [o for i, o in enumerate(options) if mask & (1 << i)]
        if not 1 <= len(lines) <= t.MAX_LINES:
            return f"E\tBitte 1 bis {t.MAX_LINES} Richtungen wählen."
    with t.favorites_lock:
        saved, stop = t.stops(), edit["stop"]
        old = next((s for s in saved if s["id"] == stop["id"]), None)
        if old != edit["before"] or dev.get("fav_edit") is not edit:
            return CHANGED
        if remove:
            saved.remove(old)
            t.stops(saved)
        elif not t.replace_stop(saved, stop, lines):
            return f"E\tMaximal {t.MAX_STOPS} Favoriten. Bitte zuerst einen entfernen."
        dev.pop("fav_edit", None)
    return "OK"
