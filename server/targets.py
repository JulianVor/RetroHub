"""Per-phone destination menus, independent of the visible departure page."""
import re
import secrets
from datetime import datetime, timedelta, timezone

from . import favorites, transit

EXPIRED = "E\tBitte Richtung neu wählen."


def groups(stop, routes):
    """Destinations with the same next stop lie in the same direction. Only where that shortens the choice."""
    try:
        ways = transit.following(stop, {(line, name) for name, lines in routes.items() for line in lines})
    except Exception:
        return []
    found = {}
    for name, lines in routes.items():
        for line in lines:
            if (line, name) in ways:
                found.setdefault(ways[line, name], set()).add((line, name))
    out = []
    for way, pairs in sorted(found.items(), key=lambda item: item[0].casefold()):
        if 1 < len({name for _, name in pairs}) and len(pairs) < sum(map(len, routes.values())):
            label = transit.Group("über "+way)
            label.pairs = frozenset(pairs)
            out.append((label, transit.clean(", ".join(sorted({line for line, _ in pairs}, key=transit.natural)), 64)))
    return out


def menu(dev, text):
    menus = dev.setdefault("target_menus", {})
    more = re.fullmatch(r"dest page ([0-9a-f]{12}) ([0-9]{1,4})", text)
    if more:
        token, offset = more[1], int(more[2])
        if token not in menus or offset >= len(menus[token][1]):
            return EXPIRED
        _, labels = menus[token]
    else:
        stop = favorites.resolve(dev, text[5:])
        if not stop:
            return favorites.STALE
        try:
            rows = transit.departures(stop)
        except Exception:
            return "E\tFahrplandaten nicht erreichbar."
        now = datetime.now(timezone.utc)
        routes = {}
        for when, _, _, line, name, _ in rows:
            if name and timedelta(seconds=-30) <= when-now < timedelta(hours=24):
                routes.setdefault(name, set()).add(line)
        labels = [(name, transit.clean(", ".join(sorted(lines, key=transit.natural)), 64))
                  for name, lines in sorted(routes.items(), key=lambda pair: pair[0].casefold())]
        labels = groups(stop, routes)+labels
        token, offset = secrets.token_hex(6), 0
        menus[token] = stop["id"], labels
        while len(menus) > 8:
            del menus[next(iter(menus))]
    parts = [f"D\t{token}\t{len(labels)}"]
    size = 40
    for name, lines in labels[offset:]:
        row = name+"\t"+lines
        size += len(row.encode())+1
        if size > 4400:
            break
        parts.append(row)
    return "\n".join(parts)


def selected(dev, token, index):
    stop, labels = dev.get("target_menus", {}).get(token, (None, []))
    if index < len(labels):
        return stop, labels[index][0]
