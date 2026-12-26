"""Marked hiking routes of an area, from OpenStreetMap by way of the same Overpass server as the shops.

Vector tiles know routes only on ways that have a name, which is about a third of them."""
import json
import time
from array import array

from . import map_places
from .map_draw import NETWORKS, SOURCE_ZOOM, position


def query(box):
    area = ",".join(f"{v:.5f}" for v in box)
    # Every way once with its shape, then per route its tags and the numbers of its ways.
    return (f'[out:json][timeout:60];relation[type=route][route~"^(hiking|foot)$"]({area})->.r;way(r.r)({area});out ids geom;'
            f'foreach.r->.x(.x out tags;way(r.x)({area});out ids;);')


def read(text, shapes, routes):
    """Adds one answer. shapes: way to points, routes: way to {route: (rank, number, name, symbol)}."""
    answer = json.loads(text)
    if "remark" in answer:
        raise ValueError("incomplete")
    current = None
    for e in answer["elements"]:
        if e["type"] == "relation":
            tags = e.get("tags", {})
            clean = ["".join(c for c in str(tags.get(k) or "") if c.isprintable()).strip() for k in ("ref", "name", "osmc:symbol")]
            current = e["id"], (NETWORKS.get(tags.get("network"), 2), *clean)
        elif e["type"] == "way" and "geometry" in e:
            points = [v for p in e["geometry"] if p for v in position(p["lat"], p["lon"], SOURCE_ZOOM)]
            if len(points) >= 4:
                shapes[e["id"]] = array("d", points)
        elif e["type"] == "way" and current:
            routes.setdefault(e["id"], {})[current[0]] = current[1]


def collect(boxes, opener, agent, progress=lambda part: None, waits=None):
    """Like map_draw.trails(): best network, all routes, points at the source zoom."""
    shapes, routes = {}, {}
    for i, box in enumerate(boxes):
        read(map_places.request(query(box), opener, agent, waits), shapes, routes)
        progress((i+1)/len(boxes))
        if i+1 < len(boxes):
            time.sleep(.5)
    out = []
    for way, points in shapes.items():
        found = sorted(set(routes.get(way, {}).values()))
        if found:
            out.append((found[0][0], found, points))
    return out
