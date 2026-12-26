"""Draws small raster maps from OpenMapTiles vector tiles. No network, no database.

Coordinates inside one zoom level are world pixels, 256 per tile."""
import io
import math
import struct
from array import array
from functools import lru_cache
from pathlib import Path

from PIL import Image, ImageDraw, ImageFont

STYLE_VERSION = 1  # Raise after visible changes, so that existing maps can be redrawn.
TILE = 256
SOURCE_ZOOM = 14
FONTS = Path(__file__).with_name("fonts")
LAND = (246, 243, 236)
WATER = (150, 200, 235)
GREEN = {"wood": (178, 214, 163), "grass": (209, 231, 188), "farmland": (240, 234, 210), "sand": (243, 228, 178),
         "wetland": (196, 222, 208), "rock": (222, 218, 212), "ice": (236, 246, 250)}
USE = {"residential": (233, 229, 223), "industrial": (228, 222, 232), "commercial": (242, 225, 222), "retail": (246, 222, 214),
       "school": (246, 238, 205), "university": (246, 238, 205), "college": (246, 238, 205), "kindergarten": (246, 238, 205),
       "hospital": (248, 216, 216), "cemetery": (196, 219, 190), "railway": (224, 220, 226), "stadium": (190, 224, 178),
       "pitch": (184, 222, 170), "playground": (214, 236, 190), "zoo": (209, 231, 188), "military": (236, 216, 210)}
PARK = (190, 225, 172)
BUILDING = (208, 196, 184)
# Class: outline, fill, width in metres-like steps per zoom 10 to 17, first zoom.
ROADS = {"motorway": ((190, 82, 60), (240, 140, 100), (2, 3, 3, 4, 6, 8, 12, 20), 10),
         "trunk": ((196, 110, 50), (248, 176, 110), (2, 2, 3, 4, 5, 7, 11, 19), 10),
         "primary": ((190, 150, 40), (253, 214, 110), (1, 2, 2, 3, 5, 7, 11, 19), 10),
         "secondary": ((180, 165, 90), (252, 240, 150), (1, 1, 2, 3, 4, 6, 10, 17), 10),
         "tertiary": ((165, 160, 150), (255, 255, 255), (1, 1, 1, 2, 3, 5, 9, 16), 12),
         "minor": ((175, 170, 162), (255, 255, 255), (1, 1, 1, 1, 2, 4, 8, 14), 13),
         "service": ((190, 186, 178), (255, 255, 255), (1, 1, 1, 1, 1, 2, 4, 8), 15),
         "busway": ((165, 160, 150), (255, 255, 255), (1, 1, 1, 1, 2, 4, 7, 12), 14)}
ORDER = ("service", "busway", "minor", "tertiary", "secondary", "primary", "trunk", "motorway")
PLACES = {"city": (9, 15, 1), "town": (10, 13, 2), "village": (12, 12, 4), "suburb": (12, 12, 5),
          "quarter": (13, 11, 7), "neighbourhood": (14, 11, 9), "hamlet": (14, 11, 9), "island": (12, 11, 6)}
KEPT = {"water": ("class", "brunnel"), "waterway": ("class", "brunnel"), "landcover": ("class",), "landuse": ("class",),
        "park": ("class",), "building": (), "aeroway": ("class",), "transportation": ("class", "brunnel", "subclass"),
        "transportation_name": ("class", "name:de", "name", "ref"), "place": ("class", "name:de", "name", "rank"),
        "poi": ("class", "subclass", "name:de", "name", "rank"), "water_name": ("class", "name:de", "name"), "boundary": ("admin_level", "maritime")}
LIVE = {**KEPT, "housenumber": ("housenumber",)}  # Only for zoom 17, which offline maps do not have.


def position(lat, lon, zoom):
    """World pixels of a coordinate."""
    size = TILE*2**zoom
    s = math.sin(math.radians(max(-85, min(85, lat))))
    return (lon+180)/360*size, (.5-math.log((1+s)/(1-s))/4/math.pi)*size


# ---- Mapbox Vector Tile 2.1, only what maps need

def fields(data):
    at, end = 0, len(data)
    while at < end:
        key = shift = 0
        while True:
            b = data[at]
            at += 1
            key |= (b & 127) << shift
            if b < 128:
                break
            shift += 7
        kind = key & 7
        if kind == 1:
            value, at = data[at:at+8], at+8
        elif kind == 5:
            value, at = data[at:at+4], at+4
        else:
            value = shift = 0
            while True:
                b = data[at]
                at += 1
                value |= (b & 127) << shift
                if b < 128:
                    break
                shift += 7
            if kind == 2:
                value, at = data[at:at+value], at+value
                if at > end:
                    raise ValueError("tile")
            elif kind:
                raise ValueError("tile")
        yield key >> 3, value


def numbers(data):
    out, value, shift = [], 0, 0
    for b in data:
        value |= (b & 127) << shift
        if b < 128:
            out.append(value)
            value = shift = 0
        else:
            shift += 7
    return out


def scalar(data):
    for number, value in fields(data):
        if number == 1:
            return bytes(value).decode("utf8", "replace")
        if number == 2:
            return struct.unpack("<f", value)[0]
        if number == 3:
            return struct.unpack("<d", value)[0]
        if number == 6:
            return (value >> 1) ^ -(value & 1)
        return value
    return None


def shape(codes, factor):
    """Flat lists x, y, x, y in pixels of a 256 tile."""
    parts, now, x, y, i = [], [], 0, 0, 0
    while i < len(codes):
        command, count = codes[i] & 7, codes[i] >> 3
        i += 1
        if command == 7:
            continue
        for _ in range(count):
            a, b = codes[i], codes[i+1]
            i += 2
            x += (a >> 1) ^ -(a & 1)
            y += (b >> 1) ^ -(b & 1)
            if command == 1:
                now = array("f")  # A tenth of the memory of a list.
                parts.append(now)
            now.append(x*factor)
            now.append(y*factor)
    return parts


def decode(data, kept=KEPT):
    """Layer name to [(type, properties, parts)]."""
    out = {}
    for number, layer in fields(memoryview(data)):
        if number != 3:
            continue
        name, keys, values, features, extent = "", [], [], [], 4096
        for n, value in fields(layer):
            if n == 1:
                name = bytes(value).decode()
                if name not in kept:
                    break
            elif n == 2:
                features.append(value)
            elif n == 3:
                keys.append(bytes(value).decode("utf8", "replace"))
            elif n == 4:
                values.append(value)
            elif n == 5:
                extent = value
        # The name may come after the features, so check again.
        if name not in kept:
            continue
        wanted = {i for i, k in enumerate(keys) if k in kept[name]}
        known, found = {}, []
        for feature in features:
            tags, kind, codes = b"", 0, b""
            for n, value in fields(feature):
                if n == 2:
                    tags = value
                elif n == 3:
                    kind = value
                elif n == 4:
                    codes = value
            pairs, properties = numbers(tags), {}
            for k, v in zip(pairs[::2], pairs[1::2]):
                if k in wanted:
                    if v not in known:
                        known[v] = scalar(values[v])
                    properties[keys[k]] = known[v]
            found.append((kind, properties, shape(numbers(codes), TILE/extent)))
        out[name] = found
    return out


def title(p):
    return str(p.get("name:de") or p.get("name") or "").strip()


def middle(parts):
    """Middle of the longest part. Street ends often lie just outside their tile."""
    part = max(parts, key=len)
    at = len(part)//4*2
    if at < 2:
        return part[0], part[1]
    return (part[at-2]+part[at])/2, (part[at-1]+part[at+1])/2


# ---- labels

@lru_cache(maxsize=16)
def font(size, bold=False):
    return ImageFont.truetype(str(FONTS/("DejaVuSans-Bold.ttf" if bold else "DejaVuSans.ttf")), size)


@lru_cache(maxsize=20000)
def width(text, size, bold):
    return font(size, bold).getlength(text)


def straight(part, need):
    """Middle and angle of the straightest piece that holds the text."""
    points = list(zip(part[::2], part[1::2]))
    best = None
    start = 0
    for end in range(1, len(points)):
        while start < end-1:
            # Every corner in between must stay close to the direct line.
            (ax, ay), (bx, by) = points[start], points[end]
            length = math.hypot(bx-ax, by-ay) or 1
            if all(abs((bx-ax)*(ay-y)-(ax-x)*(by-ay))/length < 2.5 for x, y in points[start+1:end]):
                break
            start += 1
        (ax, ay), (bx, by) = points[start], points[end]
        length = math.hypot(bx-ax, by-ay)
        if length >= need and (best is None or length > best[0]):
            best = length, (ax+bx)/2, (ay+by)/2, math.degrees(math.atan2(by-ay, bx-ax))
    return best and best[1:]


def wishes(layers, zoom, scale, ox, oy):
    """Label candidates of one source tile: priority, x, y, text, size, bold, colour, angle, dot."""
    out = []
    side = TILE*scale

    def inside(x, y):
        return 0 <= x < side and 0 <= y < side
    for _, p, parts in layers.get("place", ()):
        kind, text = PLACES.get(p.get("class")), title(p)
        if not kind or zoom < kind[0] or not text or not parts:
            continue
        x, y = parts[0][0]*scale, parts[0][1]*scale
        if inside(x, y):
            out.append((kind[2]*1000+int(p.get("rank") or 99), ox+x, oy+y, text, kind[1], kind[2] < 3, (45, 45, 60), 0, None))
    for _, p, parts in layers.get("poi", ()):
        kind, text = (p.get("class"), p.get("subclass")), title(p)
        if not parts or not text:
            continue
        rank = int(p.get("rank") or 99)
        if kind[0] == "railway" and zoom >= (13 if kind[1] in ("station", "halt") else 16):
            look = 3000, 10, True, (30, 70, 160), (30, 80, 190)
        elif kind[0] == "hospital" and zoom >= 14:
            look = 8000, 10, False, (190, 40, 40), (210, 40, 40)
        elif kind[0] == "bus" and zoom >= 16:
            look = 21000, 10, False, (30, 90, 170), (60, 120, 200)
        elif zoom >= 17 or zoom == 16 and rank <= 25 or zoom == 15 and rank <= 4:
            look = 20000, 10, False, (110, 70, 40), (170, 100, 50)
        else:
            continue
        x, y = parts[0][0]*scale, parts[0][1]*scale
        if inside(x, y):
            out.append((look[0]+rank, ox+x, oy+y, text, look[1], look[2], look[3], 0, look[4]))
    if zoom >= 17:
        for _, p, parts in layers.get("housenumber", ()):
            text = str(p.get("housenumber") or "")
            if parts and 0 < len(text) <= 9 and inside(parts[0][0]*scale, parts[0][1]*scale):
                out.append((30000, ox+parts[0][0]*scale, oy+parts[0][1]*scale, text, 9, False, (120, 90, 70), 0, None))
    if zoom >= 12:
        for kind, p, parts in layers.get("water_name", ()):
            text = title(p)
            if text and kind == 1 and parts and inside(parts[0][0]*scale, parts[0][1]*scale):
                out.append((9000, ox+parts[0][0]*scale, oy+parts[0][1]*scale, text, 11, False, (30, 90, 160), 0, None))
    for sort, p, parts in layers.get("transportation_name", ()):
        if sort != 2:
            continue  # Numbers of motorway exits
        kind, text, ref = p.get("class"), title(p), str(p.get("ref") or "")
        major = kind in ("motorway", "trunk", "primary", "secondary")
        if major and ref and zoom >= (10 if kind == "motorway" else 12) and len(ref) <= 8:
            x, y = (v*scale for v in middle(parts))
            if inside(x, y):
                out.append((6000 if kind == "motorway" else 7000, ox+x, oy+y, ref, 9, True, (255, 255, 255), 0,
                            "motorway" if kind == "motorway" else "road"))
        if text and zoom >= (14 if major or kind == "tertiary" else 15) and kind not in ("motorway", "ferry", "rail"):
            size = 10 if zoom < 16 else 11
            need = width(text, size, False)+4
            for part in parts:
                found = straight([v*scale for v in part], need)
                if found and inside(found[0], found[1]):
                    angle = found[2]
                    angle -= 180 if angle > 90 else -180 if angle <= -90 else 0
                    order = 10000 if major else 12000 if kind == "tertiary" else 14000 if kind == "minor" else 18000
                    out.append((order, ox+found[0], oy+found[1], text, size, False, (50, 45, 40), angle, "street"))
    return out


def place(candidates):
    """Keeps labels that do not touch a more important one. Same input, same result."""
    kept, cells, last = {}, {}, {}
    for label in sorted(candidates, key=lambda c: (c[0], c[3], c[1], c[2])):
        _, x, y, text, size, bold, _, angle, mark = label
        half, high = width(text, size, bold)/2+3, size*.7+1
        if mark is not None and not isinstance(mark, str):
            y += high+4
        # A chain of squares follows a slanted text.
        n = max(1, int(half/high))
        dx, dy = math.cos(math.radians(angle)), math.sin(math.radians(angle))
        dots = [(x+dx*half*k/n, y+dy*half*k/n) for k in range(-n, n+1)]
        gap = 260 if mark == "street" else 180 if isinstance(mark, str) else 90
        if any(abs(x-a) < gap and abs(y-b) < gap for a, b in last.get(text, ())):
            continue
        near = {(int(a//64)+i, int(b//64)+j) for a, b in dots for i in (-1, 0, 1) for j in (-1, 0, 1)}
        if any(abs(a-c) < high+r and abs(b-d) < high+r for cell in near for c, d, r in cells.get(cell, ()) for a, b in dots):
            continue
        for a, b in dots:
            cells.setdefault((int(a//64), int(b//64)), []).append((a, b, high))
        last.setdefault(text, []).append((x, y))
        reach = half+12
        for i in range(int((x-reach)//512), int((x+reach)//512)+1):
            for j in range(int((y-reach)//512), int((y+reach)//512)+1):
                kept.setdefault((i, j), []).append(label)
    return kept


def write(image, label, left, top):
    _, x, y, text, size, bold, colour, angle, mark = label
    draw = ImageDraw.Draw(image)
    x, y = x-left, y-top
    f = font(size, bold)
    if mark in ("motorway", "road"):
        half = width(text, size, bold)/2+3
        draw.rounded_rectangle((x-half, y-7, x+half, y+6), 3, fill=(40, 90, 180) if mark == "motorway" else (90, 90, 100))
        draw.text((x, y), text, font=f, fill=colour, anchor="mm")
    elif angle:
        half = int(width(text, size, bold)/2)+4
        layer = Image.new("L", (2*half, size*2+4))
        ImageDraw.Draw(layer).text((half, size+2), text, font=f, fill=255, anchor="mm", stroke_width=2)
        ink = Image.new("L", layer.size)
        ImageDraw.Draw(ink).text((half, size+2), text, font=f, fill=255, anchor="mm")
        for mask, fill in ((layer, (255, 255, 255)), (ink, colour)):
            mask = mask.rotate(-angle, Image.Resampling.BICUBIC, expand=True)
            image.paste(fill, (round(x-mask.width/2), round(y-mask.height/2)), mask)
    else:
        if mark is not None and not isinstance(mark, str):
            draw.ellipse((x-3, y-3, x+3, y+3), fill=mark, outline=(255, 255, 255))
            y += size*.7+5
        draw.text((x, y), text, font=f, fill=colour, anchor="mm", stroke_width=2, stroke_fill=(255, 255, 255))


# ---- areas and lines

def draw_area(image, draw, parts, colour, move):
    rings = [move(p) for p in parts if len(p) >= 6]
    if not rings:
        return
    if len(rings) == 1:
        draw.polygon(rings[0], fill=colour)
        return
    # Rings that turn the other way are holes. Outer rings are clockwise on screen.
    size = [sum(a[0]*b[1]-b[0]*a[1] for a, b in zip(r, r[1:]+r[:1])) for r in rings]
    if all(s >= 0 for s in size):
        for ring in rings:
            draw.polygon(ring, fill=colour)
        return
    mask = Image.new("1", image.size)
    pen = ImageDraw.Draw(mask)
    for ring, s in zip(rings, size):
        pen.polygon(ring, fill=1 if s >= 0 else 0)
    image.paste(colour, (0, 0), mask)


def picture(zoom, left, top, side, sources, labels):
    """One square. sources: [(layers, scale, x, y)] with the position of each source tile in world pixels."""
    k = 2  # Drawn twice as large for smooth edges.
    image = Image.new("RGB", (side*k, side*k), LAND)
    draw = ImageDraw.Draw(image)

    def each(name):
        for layers, scale, x, y in sources:
            found = layers.get(name)
            if found:
                f, dx, dy = scale*k, (x-left)*k, (y-top)*k

                def move(part, f=f, dx=dx, dy=dy):
                    return [(a*f+dx, b*f+dy) for a, b in zip(part[::2], part[1::2])]
                limit = side*k+40
                for kind, p, parts in found:
                    xs, ys = [v for q in parts for v in q[::2]], [v for q in parts for v in q[1::2]]
                    if xs and max(xs)*f+dx > -40 and min(xs)*f+dx < limit and max(ys)*f+dy > -40 and min(ys)*f+dy < limit:
                        yield kind, p, parts, move

    def line(points, colour, size):
        draw.line(points, fill=colour, width=max(1, round(size)), joint="curve")
        if size >= 5:
            r = size/2-.5
            for x, y in (points[0], points[-1]):
                draw.ellipse((x-r, y-r, x+r, y+r), fill=colour)

    def dashes(points, colour, size, on, off):
        run = 0
        for (ax, ay), (bx, by) in zip(points, points[1:]):
            length = math.hypot(bx-ax, by-ay)
            at = 0
            while at < length:
                step = on-run if run < on else on+off-run
                end = min(length, at+step)
                if run < on:
                    draw.line((ax+(bx-ax)*at/length, ay+(by-ay)*at/length, ax+(bx-ax)*end/length, ay+(by-ay)*end/length), fill=colour, width=size)
                run = (run+end-at) % (on+off)
                at = end if end > at else length

    for name, colours in (("landuse", USE), ("landcover", GREEN), ("park", None)):
        for kind, p, parts, move in each(name):
            colour = colours.get(p.get("class")) if colours else PARK if zoom >= 12 and p.get("class") not in ("national_park", "protected_area", "nature_reserve") else None
            if kind == 3 and colour:
                draw_area(image, draw, parts, colour, move)
    for kind, p, parts, move in each("water"):
        if kind == 3 and p.get("brunnel") != "tunnel":
            draw_area(image, draw, parts, WATER, move)
    for kind, p, parts, move in each("waterway"):
        big = p.get("class") in ("river", "canal")
        if kind == 2 and p.get("brunnel") != "tunnel" and (big or zoom >= 14):
            for part in parts:
                line(move(part), WATER, (3 if big else 2)*k*(1 if zoom < 15 else 1.5)/1.5)
    for kind, p, parts, move in each("aeroway"):
        if kind == 3:
            draw_area(image, draw, parts, (222, 222, 232), move)
        elif kind == 2:
            for part in parts:
                line(move(part), (200, 200, 214), k*(12 if p.get("class") == "runway" else 4)*2**(zoom-15))
    if zoom >= 15:
        for kind, _, parts, move in each("building"):
            if kind == 3:
                draw_area(image, draw, parts, BUILDING, move)
    roads, tunnels, rails, paths = {}, [], [], []
    for kind, p, parts, move in each("transportation"):
        if kind != 2:
            continue
        name = p.get("class")
        lines = [move(q) for q in parts if len(q) >= 4]
        if name in ROADS:
            if zoom >= ROADS[name][3]:
                (tunnels if p.get("brunnel") == "tunnel" else roads.setdefault(name, [])).extend(
                    (name, q) if p.get("brunnel") == "tunnel" else q for q in lines)
        elif name in ("rail", "transit") and zoom >= (11 if name == "rail" else 14):
            if p.get("brunnel") != "tunnel":
                rails += [(name, q) for q in lines]
        elif name in ("path", "track") and zoom >= 15:
            paths += [(name, p.get("subclass"), q) for q in lines]
        elif name == "ferry" and zoom >= 12:
            for q in lines:
                dashes(q, (90, 140, 200), k, 8, 8)
    for name, q in tunnels:
        dashes(q, (205, 200, 195), max(1, ROADS[name][2][zoom-10]*k//2), 8, 6)
    for name, sort, q in paths:
        if sort in ("pedestrian",):
            line(q, (226, 218, 226), k*(3 if zoom == 15 else 5 if zoom == 16 else 9))
        else:
            dashes(q, (165, 130, 95) if name == "track" or sort != "cycleway" else (90, 110, 200), k, 6, 5)
    for name in ORDER:
        size = ROADS[name][2][zoom-10] if name in roads else 0
        if size >= 2:
            for q in roads[name]:
                line(q, ROADS[name][0], (size+1.5)*k)
    for name in ORDER:
        for q in roads.get(name, ()):
            size = ROADS[name][2][zoom-10]
            line(q, ROADS[name][1] if size >= 2 else ROADS[name][0], size*k)
    for name, q in rails:
        line(q, (120, 120, 128), k*(1 if zoom < 14 else 2))
        if zoom >= 14:
            dashes(q, (250, 250, 250), k, 10, 10)
    if zoom <= 13:
        for kind, p, parts, move in each("boundary"):
            if kind == 2 and (p.get("admin_level") or 9) <= 4 and not p.get("maritime"):
                for q in parts:
                    dashes(move(q), (150, 110, 160), k, 10, 8)
    image = image.reduce(k)
    seen = set()
    for i in range(int(left//512), int((left+side-1)//512)+1):
        for j in range(int(top//512), int((top+side-1)//512)+1):
            for label in labels.get((i, j), ()):
                if id(label) not in seen:
                    seen.add(id(label))
                    write(image, label, left, top)
    return image


def png(image, colours=40):
    out = io.BytesIO()
    image.quantize(colours, Image.Quantize.MEDIANCUT, dither=Image.Dither.NONE).save(out, "PNG", optimize=True)
    return out.getvalue()

