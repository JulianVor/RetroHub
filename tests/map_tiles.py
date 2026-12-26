"""Tiny vector tile writer. Every tile holds a wood, a lake with an island, a road, a station and a place."""
import gzip
import struct


def varint(n):
    out = bytearray()
    while n > 127:
        out.append(n & 127 | 128)
        n >>= 7
    out.append(n)
    return bytes(out)


def block(number, data):
    return varint(number << 3 | 2)+varint(len(data))+data


def number(field, n):
    return varint(field << 3)+varint(n)


def path(parts, close=False):
    out, x, y = [], 0, 0
    for part in parts:
        for i, (a, b) in enumerate(part):
            if i < 2:
                out.append(1 | 1 << 3 if i == 0 else 2 | len(part)-1 << 3)
            out += [(v << 1) ^ (v >> 31) for v in (a-x, b-y)]
            x, y = a, b
        if close:
            out.append(15)
    return b"".join(map(varint, out))


def layer(name, features):
    keys, values, body = [], [], b""
    for kind, tags, shape in features:
        pairs = []
        for k, v in tags.items():
            if k not in keys:
                keys.append(k)
            if v not in values:
                values.append(v)
            pairs += [keys.index(k), values.index(v)]
        body += block(2, block(2, b"".join(map(varint, pairs)))+number(3, kind)+block(4, shape))
    for k in keys:
        body += block(3, k.encode())
    for v in values:
        body += block(4, block(1, v.encode()) if isinstance(v, str) else number(4, v) if isinstance(v, int) else varint(3 << 3 | 1)+struct.pack("<d", v))
    return block(3, block(1, name.encode())+body+number(5, 4096)+number(15, 2))


def tile(z, x, y, wood="wood"):
    square = [(200, 200), (1800, 200), (1800, 1800), (200, 1800)]
    lake = [(2200, 2200), (3900, 2200), (3900, 3900), (2200, 3900)]
    island = [(2800, 2800), (2800, 3300), (3300, 3300), (3300, 2800)]
    road = path([[(-80, 2048), (4176, 2048)]])
    return gzip.compress(b"".join((
        layer("landcover", [(3, {"class": wood}, path([square], True))]),
        layer("water", [(3, {"class": "lake"}, path([lake, island], True))]),
        layer("transportation", [(2, {"class": "primary"}, road), (2, {"class": "rail"}, path([[(1000, 0), (1000, 4096)]]))]),
        layer("transportation_name", [(2, {"class": "primary", "name": f"Große Straße {x % 3}", "ref": "B 7", "route_1_network": "lwn", "route_1_ref": "7", "route_2_network": "road", "route_2_ref": "Z"}, road)]),
        layer("mountain_peak", [(1, {"class": "peak", "name": "Hoher Berg", "ele": 512}, path([[(600, 3000)]])), (1, {"class": "cliff", "name": "Kante"}, path([[(700, 3300)]]))]),
        layer("poi", [(1, {"class": "railway", "subclass": "station", "name": f"Köln {x}-{y}", "rank": 1}, path([[(1000, 1000)]]))]),
        layer("place", [(1, {"class": "city", "name": "Cologne", "name:de": f"Köln {y % 2}", "rank": 3, "extra": 1.5}, path([[(3000, 700)]]))]),
        layer("unknown", [(1, {"class": "x"}, path([[(1, 1)]]))]))), mtime=0)
