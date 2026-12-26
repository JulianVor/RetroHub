"""Shops, food and services of one map area, from OpenStreetMap by way of a public Overpass server.

Text block for the phone. First line: H, holidays as YYYYMMDD, start and length in bytes per category.
Then one line per place: category, x, y, name, hours, address, phone, kind.
Hours: eight days Monday to Sunday and holiday, comma separated, each with ranges in minutes such as 540-1080+1140-1320.
Empty means closed, = like the day before, ? unknown. A leading ! marks text the phone only shows."""
import csv
import io
import math
import re
import time
import zipfile
from datetime import date, timedelta
from pathlib import Path
from urllib.parse import urlencode
from urllib.request import Request

from .map_draw import position

# This operator allows use in any project. Requests are small, one after the other and only after a click.
SERVER = "https://overpass.private.coffee/api/interpreter"
WAITS = (10, 10, 10, 15, 20, 30, 45, 60)
STEP, MAX_BYTES = 10, 12_000_000
AMENITIES = {"restaurant": ("R", ""), "food_court": ("R", "Food-Court"), "fast_food": ("I", ""), "cafe": ("C", ""), "ice_cream": ("C", "Eis"),
             "bar": ("P", "Bar"), "pub": ("P", "Kneipe"), "biergarten": ("P", "Biergarten"), "pharmacy": ("A", ""), "atm": ("G", "Geldautomat"),
             "bank": ("G", "Bank"), "fuel": ("T", ""), "toilets": ("W", ""), "post_office": ("O", "Post"), "parcel_locker": ("O", "Paketstation")}
SHOPS = {"supermarket": ("S", ""), "kiosk": ("K", ""), "convenience": ("K", "Kleiner Supermarkt"), "newsagent": ("K", "Zeitschriften"),
         "tobacco": ("K", "Tabak"), "bakery": ("B", ""), "pastry": ("B", "Konditorei"), "chemist": ("D", "")}
OTHER = {"clothes": "Kleidung", "hairdresser": "Friseur", "beauty": "Kosmetikstudio", "car_repair": "Autowerkstatt", "jewelry": "Schmuck",
         "florist": "Blumen", "car": "Autohaus", "bicycle": "Fahrräder", "optician": "Optiker", "tailor": "Schneiderei",
         "travel_agency": "Reisebüro", "furniture": "Möbel", "interior_decoration": "Einrichtung", "mobile_phone": "Handys", "shoes": "Schuhe",
         "books": "Bücher", "tattoo": "Tattoo", "massage": "Massage", "gift": "Geschenke", "art": "Kunst", "hearing_aids": "Hörgeräte",
         "dry_cleaning": "Reinigung", "wine": "Wein", "cosmetics": "Kosmetik", "laundry": "Waschsalon", "deli": "Feinkost", "sports": "Sport",
         "telecommunication": "Handys", "medical_supply": "Sanitätshaus", "beverages": "Getränke", "coffee": "Kaffee", "pet": "Tierbedarf",
         "greengrocer": "Obst und Gemüse", "variety_store": "Haushaltswaren", "toys": "Spielzeug", "copyshop": "Copyshop",
         "electronics": "Elektronik", "perfumery": "Parfümerie", "mall": "Einkaufszentrum", "butcher": "Metzger",
         "musical_instrument": "Musikinstrumente", "stationery": "Schreibwaren", "hardware": "Eisenwaren", "locksmith": "Schlüsseldienst",
         "ticket": "Fahrkarten", "tea": "Tee", "antiques": "Antiquitäten", "music": "Musik", "bed": "Betten", "second_hand": "Secondhand",
         "computer": "Computer", "seafood": "Fisch", "doityourself": "Baumarkt", "alcohol": "Spirituosen", "department_store": "Kaufhaus",
         "motorcycle": "Motorräder", "bag": "Taschen", "kitchen": "Küchen", "confectionery": "Süßwaren", "houseware": "Haushaltswaren",
         "charity": "Sozialkaufhaus", "watches": "Uhren", "car_parts": "Autoteile", "tyres": "Reifen", "fabric": "Stoffe",
         "health_food": "Reformhaus", "garden_centre": "Gartencenter", "photo": "Foto", "outdoor": "Outdoor", "farm": "Hofladen",
         "cheese": "Käse", "chocolate": "Schokolade", "baby_goods": "Babybedarf", "games": "Spiele", "video_games": "Videospiele",
         "curtain": "Gardinen", "general": "Gemischtwaren", "electrical": "Elektro", "hifi": "Hi-Fi", "frame": "Bilderrahmen", "craft": "Bastelbedarf"}
CUISINES = {"italian": "Italienisch", "pizza": "Pizza", "burger": "Burger", "coffee_shop": "Kaffee", "kebab": "Döner", "asian": "Asiatisch",
            "german": "Deutsch", "sushi": "Sushi", "greek": "Griechisch", "turkish": "Türkisch", "vietnamese": "Vietnamesisch",
            "regional": "Regional", "indian": "Indisch", "sandwich": "Sandwiches", "cake": "Kuchen", "ice_cream": "Eis", "chinese": "Chinesisch",
            "japanese": "Japanisch", "breakfast": "Frühstück", "portuguese": "Portugiesisch", "french": "Französisch", "fish": "Fisch",
            "international": "International", "pasta": "Pasta", "spanish": "Spanisch", "salad": "Salate", "korean": "Koreanisch",
            "steak_house": "Steaks", "seafood": "Meeresfrüchte", "thai": "Thailändisch", "mexican": "Mexikanisch", "arab": "Arabisch",
            "tapas": "Tapas", "mediterranean": "Mediterran", "american": "Amerikanisch", "chicken": "Hähnchen", "oriental": "Orientalisch",
            "bistro": "Bistro", "barbecue": "Grill", "persian": "Persisch", "ramen": "Ramen", "noodle": "Nudeln", "bagel": "Bagels",
            "fries": "Pommes", "sausage": "Würstchen", "bubble_tea": "Bubble Tea", "falafel": "Falafel", "african": "Afrikanisch",
            "lebanese": "Libanesisch", "syrian": "Syrisch", "balkan": "Balkan", "croatian": "Kroatisch", "vegan": "Vegan", "crepe": "Crêpes",
            "schnitzel": "Schnitzel", "escalope": "Schnitzel", "tex-mex": "Tex-Mex", "ethiopian": "Äthiopisch", "afghan": "Afghanisch"}
UNNAMED = dict(G="Geldautomat", W="Toilette", O="Post", K="Kiosk", T="Tankstelle", B="Bäckerei", I="Imbiss", C="Café", S="Supermarkt", R="Restaurant",
               A="Apotheke", D="Drogerie")
COLUMNS = ("::type", "::lat", "::lon", "amenity", "shop", "name", "brand", "operator", "opening_hours", "phone", '"contact:phone"',
           '"addr:street"', '"addr:housenumber"', '"addr:city"', "cuisine")

# ---- opening hours

DAYS = ("Mo", "Tu", "We", "Th", "Fr", "Sa", "Su", "PH")
CLOCK = r"[0-9]{1,2}:[0-9]{2}"
SPANS = re.compile(rf"{CLOCK}\s*-\s*{CLOCK}(?:\s*,\s*{CLOCK}\s*-\s*{CLOCK})*")
DAY = r"(?:Mo|Tu|We|Th|Fr|Sa|Su|PH|SH)"
DAY_LIST = re.compile(rf"{DAY}(?:\s*-\s*{DAY})?(?:\s*,\s*{DAY}(?:\s*-\s*{DAY})?)*")


def days(text):
    out = set()
    for part in re.split(r"\s*,\s*", text):
        ends = [d.strip() for d in part.split("-")]
        if "SH" in ends:
            if len(ends) > 1:
                raise ValueError()
            continue
        a, b = DAYS.index(ends[0]), DAYS.index(ends[-1])
        if len(ends) > 1 and 7 in (a, b):
            raise ValueError()
        while True:
            out.add(a)
            if a == b:
                break
            a = (a+1) % 7
    return out


def spans(text):
    out = []
    for part in text.split(","):
        a, b = (int(h)*60+int(m) for h, m in (t.strip().split(":") for t in part.split("-")))
        if a > 1440 or b > 2880:
            raise ValueError()
        if b <= a:
            b += 1440
        out.append((a, b))
    return out


def schedule(text):
    """Eight lists of ranges, None for unknown. ValueError for anything beyond plain weekly hours."""
    text = re.sub(r"\s+", " ", text.replace("–", "-").replace("—", "-")).strip().rstrip(";, ")
    text = re.sub(rf"(-\s*{CLOCK})\+", r"\1", text)  # Open end
    if text in ("24/7", "24 hours"):
        return [[(0, 1440)]]*8
    week = [None]*8
    for rule in filter(None, (r.strip() for r in text.split(";"))):
        fresh = True
        while rule:
            found = DAY_LIST.match(rule)
            which = days(found[0]) if found else set(range(8))
            only_school = found and not which
            rest = rule[found.end():].lstrip(" :") if found else rule
            times = SPANS.match(rest)
            off = re.match(r"(?:off|closed)\b", rest)
            if times:
                value, rest = spans(times[0]), rest[times.end():].strip()
            elif off:
                value, rest = [], rest[off.end():].strip()
            elif rest.startswith("24/7") or not rest and found:
                value, rest = [(0, 1440)], rest[4:].strip()
            else:
                raise ValueError()
            if rest and not re.match(rf",\s*{DAY}", rest):
                raise ValueError()
            if only_school:
                raise ValueError()
            for d in which:
                week[d] = value if fresh or not week[d] else sorted(week[d]+value)
            # After a comma, times are added and do not replace earlier ones.
            fresh, rule = False, rest.lstrip(", ")
    if all(w is None for w in week[:7]):
        raise ValueError()
    # Days that are never mentioned are closed. Only the holiday stays open to doubt.
    return [[] if w is None else w for w in week[:7]]+week[7:]


def hours(text):
    text = " ".join((text or "").split())
    if not text:
        return ""
    try:
        week = schedule(text)
    except (ValueError, IndexError):
        for english, german in zip(DAYS, ("Mo", "Di", "Mi", "Do", "Fr", "Sa", "So", "Feiertag")):
            text = re.sub(rf"\b{english}\b", german, text)
        return "!"+re.sub(r"\b(off|closed)\b", "geschlossen", text)[:160]
    out, last = [], None
    for value in week:
        now = "?" if value is None else "+".join(f"{a}-{b}" for a, b in value)
        out.append("=" if now == last else now)
        last = now
    return ",".join(out)


# ---- holidays

def easter(year):
    a, b, c = year % 19, year//100, year % 100
    d = (19*a+b-b//4-(b-(b+8)//25+1)//3+15) % 30
    e = (32+2*(b % 4)+2*(c//4)-d-c % 4) % 7
    f = d+e-7*((a+11*d+22*e)//451)+114
    return date(year, f//31, f % 31+1)


def holidays(state, year):
    if not state:
        return []
    start = easter(year)
    out = [date(year, m, d) for m, d in ((1, 1), (5, 1), (10, 3), (12, 25), (12, 26))]+[start+timedelta(n) for n in (-2, 0, 1, 39, 49, 50)]
    for states, m, d in (("BW BY ST", 1, 6), ("BE MV", 3, 8), ("BY SL", 8, 15), ("TH", 9, 20), ("BB HB HH MV NI SN ST SH TH", 10, 31), ("BW BY NW RP SL", 11, 1)):
        if state in states.split():
            out.append(date(year, m, d))
    if state in ("BW", "BY", "HE", "NW", "RP", "SL"):
        out.append(start+timedelta(60))
    if state == "SN":
        last = date(year, 11, 22)
        out.append(last-timedelta((last.weekday()-2) % 7))
    return sorted(set(out))


def state(lat, lon):
    """Federal state of the closest German place, empty abroad."""
    best = .12**2, ""
    with zipfile.ZipFile(Path(__file__).with_name("DE.zip")) as archive, archive.open("DE.txt") as stream:
        for line in stream:
            r = line.decode().split("\t")
            far = (float(r[9])-lat)**2+((float(r[10])-lon)*math.cos(math.radians(lat)))**2
            if far < best[0]:
                best = far, r[4]
    return best[1]


# ---- places

def boxes(lat, lon, radius):
    dy = radius/111.2
    dx, n = dy/math.cos(math.radians(lat)), math.ceil(2*radius/STEP)
    return [(lat-dy+2*dy*j/n, lon-dx+2*dx*i/n, lat-dy+2*dy*(j+1)/n, lon-dx+2*dx*(i+1)/n) for j in range(n) for i in range(n)]


def ask(box, opener, agent, waits=None):
    """All places of one box as lines."""
    kinds = "|".join(AMENITIES)
    query = (f'[out:csv({",".join(COLUMNS)};false;"\\t")][timeout:60][bbox:{",".join(f"{v:.5f}" for v in box)}];'
             f'(nwr[amenity~"^({kinds})$"];nwr[shop];);out center;')
    return request(query, opener, agent, waits)


def request(query, opener, agent, waits=None):
    # Busy servers refuse at once with 429 or 504. Later attempts usually succeed.
    for wait in (*(waits or WAITS), 0):
        try:
            with opener.open(Request(SERVER, data=urlencode({"data": query}).encode(), headers={"User-Agent": agent}), timeout=75) as r:
                data = r.read(MAX_BYTES+1)
            if len(data) > MAX_BYTES or data.lstrip()[:1] == b"<":
                raise ValueError("answer")
            return data.decode("utf8", "replace")
        except (OSError, ValueError):
            if not wait:
                raise
            time.sleep(wait)


def tidy(text, most):
    return "".join(c for c in " ".join((text or "").split()) if c.isprintable())[:most]


def entry(row):
    """Category, latitude, longitude, name, hours, address, phone, kind."""
    _, lat, lon, amenity, shop, name, brand, operator, opening, phone, other, street, number, city, cuisine = row
    group = AMENITIES.get(amenity) or SHOPS.get(shop) or (OTHER.get(shop) and ("X", OTHER[shop]))
    if not group:
        return None
    group, kind = group
    foods = [CUISINES[c.strip()] for c in cuisine.split(";") if c.strip() in CUISINES]
    kind = ", ".join(dict.fromkeys(filter(None, [kind, *foods[:3]])))
    name = tidy(name or brand or operator, 60) or kind.split(",")[0] or UNNAMED.get(group, "")
    if not name or group == "X" and name == kind:
        return None
    address = ", ".join(filter(None, (tidy(f"{street} {number}", 60), tidy(city, 30)))) if street else ""
    return group, float(lat), float(lon), name, hours(opening), address, re.split("[;,/]", tidy(phone or other, 60))[0].strip()[:30], kind


def sort(rows):
    """Lines per category, without doubles."""
    seen, lines = {}, {}
    for row in rows:
        try:
            place = len(row) == len(COLUMNS) and entry(row)
        except ValueError:
            continue
        if not place:
            continue
        group, lat, lon, *texts = place
        x, y = (int(v) for v in position(lat, lon, 16))
        # Often both the building and a point inside carry the same name.
        near = seen.setdefault((group, texts[0].casefold()), [])
        if any(abs(x-a) < 25 and abs(y-b) < 25 for a, b in near):
            continue
        near.append((x, y))
        lines.setdefault(group, []).append("\t".join((group, str(x), str(y), *texts))+"\n")
    return lines


def pack(lines, region, today=None):
    year = (today or date.today()).year
    free = " ".join(d.strftime("%Y%m%d") for y in range(year, year+3) for d in holidays(region, y))
    body, places = [], []
    at = 0
    for group in sorted(lines):
        data = "".join(sorted(lines[group])).encode()
        places.append(f"{group}{at}:{len(data)}")
        body.append(data)
        at += len(data)
    return f"H\t{free}\t{' '.join(places)}\n".encode()+b"".join(body)


def block(rows, region, today=None):
    lines = sort(rows)
    return pack(lines, region, today), sum(map(len, lines.values()))


def collect(lat, lon, radius, opener, agent, progress, waits=None):
    rows, all_boxes = [], boxes(lat, lon, radius)
    for i, box in enumerate(all_boxes):
        # Quotes in the answer are doubled like in any CSV file.
        rows += csv.reader(io.StringIO(ask(box, opener, agent, waits), newline=""), delimiter="\t")
        progress((i+1)/len(all_boxes))
        time.sleep(.5)
    return rows, state(lat, lon)


def fetch(lat, lon, radius, opener, agent, progress):
    return block(*collect(lat, lon, radius, opener, agent, progress))
