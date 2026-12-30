#!/usr/bin/env python3
"""Prepara gli elenchi degli autovelox fissi di OpenStreetMap che l'app scarica (data/speedcams/).

    python tools/speedcams.py IT          un paese
    python tools/speedcams.py --all       tutti quelli di COUNTRIES, uno alla volta con una pausa
    --force                               accetta anche un elenco crollato rispetto a quello di prima

Una volta al mese lo lancia GitHub (.github/workflows/speedcams.yml), che pubblica gli elenchi su main.
I telefoni non interrogano Overpass: le sue regole sconsigliano di usare le istanze pubbliche come
sorgente di un'app distribuita (https://dev.overpass-api.de/overpass-doc/en/preface/commons.html).
Lo interroga questo script, una richiesta per paese, e l'app scarica il file gia' pronto da GitHub.
Solo libreria standard. Dati (c) OpenStreetMap contributors, licenza ODbL 1.0.

Una riga per postazione, separata da tabulazioni:
    lat  lon  limite  sensi  tipo
limite   "50", "30 mph" o vuoto se OSM non lo dice
sensi    sensi di MARCIA controllati, in gradi, separati da virgola: "120" solo quello, "120a" la
         strada nei due sensi (non si sa quale), vuoto = non si sa niente
tipo     vuoto = velocita' istantanea, "s" = controllo della velocita' media

Il senso di marcia, nell'ordine:
1. relazione type=enforcement: da «from» a «to» (o al dispositivo), allineato alla strada vicina;
2. strada a senso unico accanto alla postazione, se quella opposta non e' altrettanto vicina;
3. strada (o strade) accanto alla postazione, nei due sensi.
Il tag direction del nodo sceglie solo QUALE strada: per il wiki e' dove guarda la telecamera, ma
nelle relazioni italiane coincide col senso di marcia in 84 casi ed e' opposto in 45 (23/12/2026).
"""
import argparse
import http.client
import json
import math
import re
import sys
import time
import urllib.error
import urllib.parse
import urllib.request
from pathlib import Path

OVERPASS = "https://overpass-api.de/api/interpreter"
OUT = Path(__file__).resolve().parent.parent / "data" / "speedcams"
# Gli stessi di SpeedCamCountries.kt: solo paesi in cui gli avvisi delle postazioni fisse
# risultano permessi (elenco OeAMTC, visto il 23/12/2026).
COUNTRIES = "IT AT BE DK ES FI GB HR HU LU NL NO PT RS SE SI".split()

ROADS = "motorway|trunk|primary|secondary|tertiary|unclassified|residential|living_street|" \
        "motorway_link|trunk_link|primary_link|secondary_link|tertiary_link"

QUERY = """[out:json][timeout:300];
area["ISO3166-1"="%s"]["admin_level"="2"]->.a;
node["highway"="speed_camera"](area.a)->.cams;
relation["type"="enforcement"]["enforcement"~"maxspeed|average_speed"](area.a)->.rels;
node(r.rels)->.members;
.cams out body qt;
.rels out body qt;
.members out body qt;
(way(around.cams:30)["highway"~"^(%s)$"];
 way(around.members:30)["highway"~"^(%s)$"];);
out tags geom qt;
"""

M = 111_320.0


def bearing(a, b):
    y = (b[1] - a[1]) * math.cos(math.radians(a[0]))
    return math.degrees(math.atan2(y, b[0] - a[0])) % 360


def dist(a, b):
    return math.hypot((b[0] - a[0]) * M, (b[1] - a[1]) * M * math.cos(math.radians(a[0])))


def off(a, b):
    """Angolo fra due direzioni, 0..180."""
    return abs((a - b + 180) % 360 - 180)


def off_axis(a, b):
    """Angolo fra due strade, senza verso: 0..90."""
    d = off(a, b)
    return min(d, 180 - d)


def limit(tags):
    """'50', '30 mph' o ''. Tutto il resto (testi, piu' valori) e' un limite che non si sa."""
    v = tags.get("maxspeed", "").strip()
    m = re.fullmatch(r"(\d{2,3})(?:\s*(km/h|mph))?", v)
    if not m or not 10 <= int(m[1]) <= 150:
        return ""
    return m[1] + (" mph" if m[2] == "mph" else "")


class Roads:
    """Tratti di strada in una griglia di circa 100 m."""

    CELL = 0.001

    def __init__(self, ways):
        self.grid = {}
        for w in ways:
            pts = [(p["lat"], p["lon"]) for p in w.get("geometry", []) if p]
            t = w.get("tags", {})
            one = t.get("oneway")
            way = 1 if one in ("yes", "1", "true") or t.get("junction") == "roundabout" or (
                t.get("highway") == "motorway" and one != "no") else -1 if one == "-1" else 0
            for a, b in zip(pts, pts[1:]):
                if a == b:
                    continue
                seg = (a, b, way, w["id"], limit(t))
                n = max(1, int(max(abs(a[0] - b[0]), abs(a[1] - b[1])) / self.CELL * 2) + 1)
                cells = {self.cell(a[0] + (b[0] - a[0]) * i / n, a[1] + (b[1] - a[1]) * i / n) for i in range(n + 1)}
                for c in cells:
                    self.grid.setdefault(c, []).append(seg)

    def cell(self, lat, lon):
        return int(lat // self.CELL), int(lon // self.CELL)

    def near(self, p, radius=30.0):
        """Per ogni strada entro [radius] m il tratto piu' vicino: (metri, direzione, verso, limite)."""
        cy, cx = self.cell(*p)
        k = math.cos(math.radians(p[0]))
        best = {}
        for y in range(cy - 1, cy + 2):
            for x in range(cx - 1, cx + 2):
                for a, b, way, wid, lim in self.grid.get((y, x), ()):
                    ax, ay = (a[1] - p[1]) * M * k, (a[0] - p[0]) * M
                    bx, by = (b[1] - p[1]) * M * k, (b[0] - p[0]) * M
                    dx, dy = bx - ax, by - ay
                    t = max(0.0, min(1.0, -(ax * dx + ay * dy) / (dx * dx + dy * dy)))
                    d = math.hypot(ax + t * dx, ay + t * dy)
                    if d <= radius and (wid not in best or d < best[wid][0]):
                        h = bearing(a, b)
                        best[wid] = (d, (h + 180) % 360 if way < 0 else h, way != 0, lim)
        return sorted(best.values())


def travel_from_relation(p, start, end, roads):
    """Senso di marcia da «from» alla fine del controllo, raddrizzato sulla strada vicina."""
    ref = None
    for a, b in ((start, end), (start, p)):
        if a and b and dist(a, b) >= 15:
            ref = bearing(a, b)
            break
    if ref is None:
        return None
    for d, h, one, _ in roads:
        if off(h, ref) <= 45:
            return h
        if not one and off(h, ref) >= 135:
            return (h + 180) % 360
    return ref


def travel_from_roads(tags, roads):
    """Sensi dalla strada accanto: [(gradi, due_sensi)]."""
    try:
        faces = float(tags.get("direction", ""))
    except ValueError:
        faces = None
    if not roads:
        return [] if faces is None else [(faces % 360, True)]
    if faces is not None:
        along = [r for r in roads if off_axis(r[1], faces) <= 35]
        roads = along or roads
    nearest = roads[0][0]
    close = [r for r in roads if r[0] <= max(12.0, nearest + 8.0)]
    if len(close) > 1 and nearest < 1.0:  # il nodo sta proprio su una strada: vale quella
        close = [r for r in close if r[0] < 1.0]
    out = []
    for d, h, one, _ in close:
        opposite = any(o and off(h, x) >= 150 for _, x, o, _ in close)
        add(out, h, not one or opposite)
    return out


def add(out, h, both):
    """Aggiunge un senso, se non c'e' gia' uno che lo comprende."""
    for i, (x, b) in enumerate(out):
        if b and off_axis(x, h) <= 20:
            return
        if not b and not both and off(x, h) <= 20:
            return
    if both:
        out[:] = [(x, b) for x, b in out if off_axis(x, h) > 20]
    elif any(not b and off(x, h) >= 160 for x, b in out):
        out[:] = [(x, b) for x, b in out if off(x, h) < 160]
        both = True
    out.append((h, both))


def build(elements):
    nodes = {}
    for e in elements:
        if e["type"] == "node":
            nodes.setdefault(e["id"], e)
    rels = [e for e in elements if e["type"] == "relation" and "disused" not in e.get("tags", {})]
    roads = Roads(e for e in elements if e["type"] == "way")
    pos = lambda i: (nodes[i]["lat"], nodes[i]["lon"]) if i in nodes else None

    # Postazioni: i nodi speed_camera e i dispositivi delle relazioni che non lo sono.
    cams = {i: {"dirs": [], "limit": "", "avg": False, "rel": False}
            for i, n in nodes.items() if n.get("tags", {}).get("highway") == "speed_camera"}
    for r in rels:
        by = {}
        for m in r.get("members", []):
            if m["type"] == "node" and m["ref"] in nodes:
                by.setdefault(m["role"], []).append(m["ref"])
        devices = by.get("device") or by.get("to", [])[:1]
        avg = "average_speed" in r["tags"]["enforcement"]
        for dev in devices:
            c = cams.setdefault(dev, {"dirs": [], "limit": "", "avg": False, "rel": False})
            c["rel"] = True
            c["avg"] |= avg
            c["limit"] = c["limit"] or limit(r["tags"])
            p = pos(dev)
            near = roads.near(p)
            ends = by.get("to", [None])
            for a in by.get("from", []):
                # Due «from» e due «to»: a ognuno il suo, quello piu' in linea col dispositivo.
                end = min(ends, key=lambda t: off(bearing(pos(a), p), bearing(p, pos(t)))
                          if t and t != dev and dist(p, pos(t)) > 1 else 0) if a != dev else None
                # Il controllo della media dura chilometri: conta solo come si arriva al dispositivo.
                h = travel_from_relation(p, pos(a), None if avg else pos(end) if end else None, near)
                if h is not None:
                    add(c["dirs"], h, False)

    out = set()
    for i, c in cams.items():
        t = nodes[i].get("tags", {})
        if "disused" in t or t.get("disused:highway"):
            continue
        lim = c["limit"] or limit(t)
        kinds = t.get("enforcement", "")
        # Telecamere dei soli semafori o degli accessi segnate come autovelox.
        if kinds and "speed" not in kinds and not c["rel"] and not lim:
            continue
        p = (nodes[i]["lat"], nodes[i]["lon"])
        near = roads.near(p)
        if not lim:
            # Il limite della strada solo se il nodo ci sta sopra e non ce ne sono due diversi.
            on = {r[3] for r in near if r[0] < 1.0}
            lim = on.pop() if len(on) == 1 else ""
        dirs = c["dirs"] or travel_from_roads(t, near)
        text = ",".join(sorted("%d%s" % (round(h) % (180 if both else 360), "a" if both else "") for h, both in dirs))
        out.add("%.5f\t%.5f\t%s\t%s\t%s" % (p[0], p[1], lim, text, "s" if c["avg"] or "average" in kinds else ""))
    return sorted(out)


def fetch(country, query=None):
    data = urllib.parse.urlencode({"data": query or QUERY % (country, ROADS, ROADS)}).encode()
    req = urllib.request.Request(OVERPASS, data, {"User-Agent": "OpenBoxAuto-speedcams/1 (github.com/jeko1975/OpenBoxAuto)"})
    for wait in (60, 180, None):
        try:
            with urllib.request.urlopen(req, timeout=400) as r:
                return json.load(r)
        except (OSError, http.client.HTTPException, ValueError) as e:  # rete, server o risposta tagliata
            code = getattr(e, "code", None)
            if wait is None or code is not None and code not in (429, 502, 503, 504):
                raise
            print(f"{country}: Overpass non risponde ({e}), riprovo fra {wait} s", file=sys.stderr)
            time.sleep(wait)


ROW = re.compile(r"-?\d+\.\d{5}\t-?\d+\.\d{5}\t(\d{2,3}( mph)?)?\t(\d{1,3}a?(,\d{1,3}a?)*)?\ts?")


class Rejected(Exception):
    """Elenco da non pubblicare: riprovare non serve."""


def check(old, stamp, rows, force=False, form=ROW):
    """Ferma un elenco che non deve sostituire [old] (testo del file pubblicato, o None)."""
    bad = next((r for r in rows if not form.fullmatch(r)), None)
    if bad is not None:
        raise Rejected(f"riga rovinata: {bad!r}")
    if not rows:
        raise Rejected("elenco vuoto")
    if not old:
        return
    head, *before = old.splitlines()
    if stamp < head.split("\t")[3]:  # date ISO: l'ordine del testo e' quello del tempo
        raise Rejected(f"dati del {stamp}, piu' vecchi di quelli pubblicati")
    lost = len(before) - len(rows)
    if not force and lost > max(10, len(before) * 0.3):
        raise Rejected(f"da {len(before)} a {len(rows)} postazioni: controllare, poi --force se e' giusto")


def main():
    ap = argparse.ArgumentParser()
    ap.add_argument("countries", nargs="*")
    ap.add_argument("--all", action="store_true")
    ap.add_argument("--force", action="store_true")
    a = ap.parse_args()
    todo = COUNTRIES if a.all else [c.upper() for c in a.countries]
    if not todo:
        ap.error("manca il paese")
    OUT.mkdir(parents=True, exist_ok=True)
    failed, again = [], []
    queue = [(c, 20 if n else 0) for n, c in enumerate(todo)]
    while queue:
        c, wait = queue.pop(0)
        time.sleep(wait)
        try:
            d = fetch(c)
            if d.get("remark"):  # interrogazione interrotta: dati a meta'
                raise RuntimeError(d["remark"])
            rows = build(d["elements"])
            file, stamp = OUT / f"{c}.tsv", d["osm3s"]["timestamp_osm_base"]
            check(file.read_text(encoding="utf-8") if file.exists() else None, stamp, rows, a.force)
        except Exception as e:
            # Overpass sovraccarico: un secondo giro alla fine, dopo un quarto d'ora.
            retry = c not in again and not isinstance(e, Rejected)
            (again if retry else failed).append(c)
            if retry:
                queue.append((c, 20 if len(again) > 1 else 900))
            print(f"{c}: {'rimandato alla fine' if retry else 'NON aggiornato'}: {e}", file=sys.stderr)
            continue
        head = f"#speedcams\t1\t{c}\t{stamp}\t(c) OpenStreetMap contributors, ODbL 1.0"
        file.write_text("\n".join([head, *rows]) + "\n", encoding="utf-8", newline="\n")
        f = [r.split("\t") for r in rows]
        print(f"{c}: {len(rows)} postazioni, {sum(1 for r in f if r[2])} col limite, "
              f"{sum(1 for r in f if r[3] and 'a' not in r[3])} col senso di marcia, "
              f"{sum(1 for r in f if 'a' in r[3])} nei due sensi, {sum(1 for r in f if not r[3])} senza strada, "
              f"{sum(1 for r in f if r[4])} velocita' media")
    return 1 if failed else 0


if __name__ == "__main__":
    sys.exit(main())
