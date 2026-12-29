"""Map stop references, bounded per paired device. No coordinates saved to disk."""
import re
import secrets
from datetime import datetime, timedelta, timezone

from planner.google import BERLIN
from . import map_draw, map_live, transit


def search(dev, x, y, width, height, cached=False):
    if max(x, y) >= 2**24 or not 1 <= min(width, height) <= max(width, height) <= 65536:
        return "E\tKartenausschnitt ungültig."
    lat, lon = map_live.coordinates(x, y)
    try:
        found = transit.platforms(lat, lon)
    except Exception:
        return "E\tFahrplandaten gerade nicht erreichbar."
    points = {}
    for a, b, stop in found:
        px, py = map_draw.position(a, b, 16)
        u, v = int(px), int(py)
        if abs(u-x) >= width or abs(v-y) >= height:
            continue
        name = transit.clean(stop["name"], 40)
        # Keep distinct stops with the same name. Collapse repeated platform IDs only.
        distance = (u-x)**2 + (v-y)**2
        if name and (stop["id"] not in points or points[stop["id"]][0] > distance):
            points[stop["id"]] = distance, u, v, dict(stop, name=name)
    token = secrets.token_hex(4)
    lines, stops = [], []
    size = 64
    for _, u, v, stop in sorted(points.values(), key=lambda p: p[0]):
        line = f"{u}\t{v}\t{stop['name']}"
        size += len(line.encode())+1
        if size > 4500 or len(stops) == 50:
            break
        lines.append(line)
        stops.append(stop)
    if not stops and not cached:
        return "E\tKeine Haltestellen im Ausschnitt gefunden. Karte verschieben oder Zoom ändern."
    source = ("hvv.de" if "station" in stops[0] else "transitous.org") if stops else "-"
    if cached:
        # Keep older references valid for cached screens and in-flight requests.
        windows = dev.setdefault("stop_windows", {})
        windows[token] = stops
        while len(windows) > 10:
            del windows[next(iter(windows))]
    else:
        dev["map_stops"] = token, stops
        dev.pop("map_times", None)
    return "\n".join([f"S\t{token}\t{source}", *lines])


def rides(dev, token, index, page, fresh, target=None):
    current, stops = dev.get("map_stops", (None, []))
    if token != current:
        stops = dev.get("stop_windows", {}).get(token, [])
    if index >= len(stops):
        return "E\tBitte Haltestellen neu laden."
    stop = stops[index]
    if target and target[0] == stop["id"]:
        stop = dict(stop, target=target[1])
    if fresh:
        try:
            # No saved lines, direction filters or dashboard radius apply here.
            times = transit.departures(stop)
        except Exception:
            return "E\tAbfahrten gerade nicht erreichbar."
        now = datetime.now(timezone.utc)
        times = [r for r in times if timedelta(seconds=-30) <= r[0]-now < timedelta(hours=24)]
        dev["map_times"] = (token, index), times
    else:
        selected, times = dev.get("map_times", (None, []))
        if (token, index) != selected:
            return "E\tBitte Abfahrten neu laden."
        now = datetime.now(timezone.utc)
    if "target" in stop:
        times = [r for r in times if transit.wanted(stop, r)]
    # Keep the snapshot stable when advancing through busy stations.
    start = page * 16
    if start and start >= len(times):
        return "E\tBitte Abfahrten neu laden."
    batch = [r for r in times[start:start+16] if r[0]-now >= timedelta(seconds=-30)]
    header, rows = transit.format_stop(stop, batch, now, "ok", True)
    pages = max(1, (len(times)+15)//16)
    return "\n".join([f"B\t{now.astimezone(BERLIN):%H:%M}\t{pages}", header, *rows])


def command(dev, text, target=None):
    area = re.fullmatch(r"stops2? ([0-9]{1,8}) ([0-9]{1,8}) ([0-9]{1,5}) ([0-9]{1,5})", text)
    if area:
        return search(dev, *map(int, area.groups()), cached=text.startswith("stops2 "))
    board = re.fullmatch(r"(?:rides|ridepage) ([a-f0-9]{8}) ([0-9]{1,2}) ([0-9]{1,4})", text)
    if board:
        fresh = text.startswith("rides ")
        if not fresh or board[3] == "0":
            return rides(dev, board[1], int(board[2]), int(board[3]), fresh, target)
    return "E\tKartenanfrage ungültig."
