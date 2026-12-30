"""Per-phone destination menus, independent of the visible departure page."""
import re
import secrets
from datetime import datetime, timedelta, timezone

from . import favorites, transit

EXPIRED = "E\tBitte Richtung neu wählen."


def lines_of(pairs):
    return transit.clean(", ".join(sorted({line for line, _ in pairs}, key=transit.natural)), 64)


def directions(stop, routes):
    """One entry per larger stop ahead. The other trips are grouped by their next stop, unknown ones stay single."""
    pairs = {(line, name) for name, lines in routes.items() for line in lines}
    try:
        ways = transit.following(stop, pairs)
    except Exception:
        ways = {}
    hubs, found, rest = {}, {}, {}
    for line, name in pairs:
        after, hub = ways.get((line, name), ("", ""))
        group, key = (hubs, hub) if hub else (found, after) if after else (rest, name)
        group.setdefault(key, set()).add((line, name))
    if len(hubs)+len(found) == 1 and not rest:
        # Everything leaves the same way. Only the destinations tell trips apart.
        hubs, found, rest = {}, {}, {name: {(line, name) for line in lines} for name, lines in routes.items()}
    out = []
    for way, members in found.items():
        names = {name for _, name in members}
        only = min(names)
        # A direction with one destination carries its name, unless that place is reached another way too.
        alone = len(names) == 1 and len(members) == len(routes[only])
        out.append((only if alone else "über "+way, members))
    # Trips that end at a larger stop belong to it, even if their course is unknown.
    for name, members in out+list(rest.items()):
        if name in hubs:
            hubs[name] |= members
    out = [item for item in out if item[0] not in hubs]
    rest = {name: members for name, members in rest.items() if name not in hubs}
    out.sort(key=lambda item: (not item[0].startswith("über "), item[0].casefold()))
    first = sorted(hubs.items(), key=lambda item: (-len({line for line, _ in item[1]}), item[0].casefold()))
    labels = []
    for name, members in first+out+sorted(rest.items(), key=lambda item: item[0].casefold()):
        label = transit.Group(name)
        label.pairs = frozenset(members)
        labels.append((label, lines_of(members)))
    return labels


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
        labels = directions(stop, routes)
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
