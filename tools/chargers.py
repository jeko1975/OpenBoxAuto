#!/usr/bin/env python3
"""Prepara gli elenchi delle colonnine di ricarica per auto di OpenStreetMap che l'app scarica (data/chargers/).

    python tools/chargers.py IT           un paese
    python tools/chargers.py --all        tutti quelli di COUNTRIES, uno alla volta con una pausa
    --force                               accetta anche un elenco crollato rispetto a quello di prima

Una volta al mese lo lancia GitHub (.github/workflows/chargers.yml). Come per gli autovelox (speedcams.py) i telefoni non
interrogano Overpass: scaricano il file del paese intero e calcolano le distanze da soli.
Solo libreria standard. Dati (c) OpenStreetMap contributors, licenza ODbL 1.0.

Una riga per posto, separata da tabulazioni:
    lat  lon  nome  ac  dc  prezzo  giorno  punti  note
nome     marchio, se no gestore, rete o nome
ac, dc   vuoto = OSM non dice che c'e'; "+" = c'e', potenza non detta; se no i kW massimi
prezzo   euro al kWh, "0" = gratis, vuoto = non detto (quasi sempre)
giorno   quando la scheda e' stata controllata o modificata: il prezzo puo' essere di allora o di prima. Solo col prezzo
punti    quante auto insieme, vuoto = non detto
note     "c" = solo per i clienti
Le colonnine dello stesso gestore a meno di 60 m sono un posto solo.
"""
import argparse
import math
import re
import sys
import time
from pathlib import Path

import speedcams

OUT = Path(__file__).resolve().parent.parent / "data" / "chargers"
# I paesi della scheda Distributori (FuelCountry in FuelCountries.kt).
COUNTRIES = ["IT", "FR", "ES"]

QUERY = """[out:json][timeout:300];
area["ISO3166-1"="%s"]["admin_level"="2"]->.a;
nwr["amenity"="charging_station"](area.a);
out center meta qt;
"""

AC = ("type2", "type2_cable", "type1", "schuko", "type3", "type3c", "typee", "cee_blue", "cee_red_16a", "cee_red_32a")
DC = ("type2_combo", "chademo", "type1_combo", "tesla_supercharger", "tesla_supercharger_ccs", "nacs")
OTHERS = ("bicycle", "scooter", "motorcycle", "mofa", "moped", "bus", "boat", "cargo_bike", "kick_scooter")
YES = ("yes", "designated")
SAME_M = 60


def power(text):
    """kW piu' alti fra quelli scritti ("22 kW", "50;22", "22000 W"), None se non si capisce."""
    best = None
    for part in re.split(r"[;/|]", text or ""):
        m = re.fullmatch(r"\s*(?:\d+\s*x\s*)?(\d+(?:[.,]\d+)?)\s*(kw|kva|w|)\s*", part.lower())
        if not m:
            continue
        v = float(m[1].replace(",", "."))
        if m[2] == "w" or not m[2] and v >= 1000:
            v /= 1000
        if 1 <= v <= 1000:
            best = max(best or 0, v)
    return best


def price(tags):
    """Euro al kWh, solo se e' scritto cosi': un prezzo a ora o a ricarica non si confronta."""
    m = re.fullmatch(r"(?:€|eur|euro)?\s*(\d(?:[.,]\d{1,3})?)\s*(?:€|eur|euro)?\s*(?:/|per|al|a|le)\s*(?:1\s*)?kwh", tags.get("charge", "").strip().lower())
    if m:
        v = float(m[1].replace(",", "."))
        return v if 0.05 <= v <= 1.5 else None
    return 0.0 if tags.get("fee") == "no" and not tags.get("charge") else None


def for_cars(t):
    if t.get("access") in ("private", "no", "permit", "residents", "employees", "delivery") or "disused" in t or t.get("operational_status") in ("closed", "broken"):
        return False
    car = t.get("motorcar") or t.get("motor_vehicle") or t.get("car")
    if car:
        return car not in ("no", "private")
    if t.get("hgv") == "designated":
        return False
    return not any(t.get(k) in YES for k in OTHERS)


def one(e):
    t = e.get("tags", {})
    p = e.get("center", e)
    if "lat" not in p or not for_cars(t):
        return None
    name = next((t[k] for k in ("brand", "operator", "network", "name") if t.get(k)), "")
    has = lambda kinds: [k for k in kinds if t.get("socket:" + k, "no") not in ("no", "0")]
    kw = lambda kinds: max((v for k in kinds if (v := power(t.get(f"socket:{k}:output")))), default=None)
    ac, dc = has(AC), has(DC)
    out = {"ac": (kw(ac) or 0) if ac else None, "dc": (kw(dc) or 0) if dc else None}
    if not dc and "supercharger" in (name + t.get("name", "") + t.get("network", "")).lower():
        out["dc"] = 0
    total = power(t.get("charging_station:output")) or power(t.get("maxpower"))
    if total and out["ac"] is None and out["dc"] is None:  # presa non detta: fino a 22 kW e' alternata, da 50 continua
        if total <= 22:
            out["ac"] = total
        elif total >= 50:
            out["dc"] = total
    n = t.get("capacity:motorcar") or t.get("capacity", "")
    day = next((t[k] for k in ("check_date:charge", "check_date") if re.fullmatch(r"20\d\d-\d\d-\d\d", t.get(k, ""))), e.get("timestamp", "")[:10])
    return out | {"lat": p["lat"], "lon": p["lon"], "name": re.sub(r"\s+", " ", name.split(";")[0]).strip()[:60], "price": price(t), "day": day,
                  "n": int(n) if re.fullmatch(r"\d{1,3}", n) else 0, "c": t.get("access") == "customers"}


def merge(a, b):
    """[b] nello stesso posto di [a]. Prezzi diversi: vale quello scritto per ultimo."""
    for k in ("ac", "dc"):
        a[k] = max((v for v in (a[k], b[k]) if v is not None), default=None)
    if b["price"] is not None and (a["price"] is None or b["day"] > a["day"]):
        a["price"], a["day"] = b["price"], b["day"]
    a["n"] = a["n"] + b["n"] if a["n"] and b["n"] else 0
    a["c"] = a["c"] and b["c"]


def build(elements):
    grid, out = {}, []
    for s in sorted((s for e in elements if (s := one(e))), key=lambda s: (s["lat"], s["lon"])):
        k = math.cos(math.radians(s["lat"]))
        y, x = int(s["lat"] / 0.001), int(s["lon"] / 0.001)
        near = (o for i in (-1, 0, 1) for j in (-1, 0, 1) for o in grid.get((y + i, x + j), ()))
        same = next((o for o in near if o["name"].lower() == s["name"].lower()
                     and math.hypot(o["lat"] - s["lat"], (o["lon"] - s["lon"]) * k) * speedcams.M <= SAME_M), None)
        if same:
            merge(same, s)
            continue
        grid.setdefault((y, x), []).append(s)
        out.append(s)
    kw = lambda v: "" if v is None else "%g" % round(v, 1) if v else "+"
    return ["%.5f\t%.5f\t%s\t%s\t%s\t%s\t%s\t%s\t%s" % (s["lat"], s["lon"], s["name"], kw(s["ac"]), kw(s["dc"]), "" if s["price"] is None else "%g" % s["price"],
            "" if s["price"] is None else s["day"], s["n"] or "", "c" if s["c"] else "") for s in out]


ROW = re.compile(r"-?\d+\.\d{5}\t-?\d+\.\d{5}\t[^\t\n]*\t(\+|[\d.]+)?\t(\+|[\d.]+)?\t([\d.]+\t20\d\d-\d\d-\d\d|\t)\t\d*\tc?")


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
    failed = 0
    for n, c in enumerate(todo):
        time.sleep(20 if n else 0)
        try:
            d = speedcams.fetch(c, QUERY % c)
            if d.get("remark"):  # interrogazione interrotta: dati a meta'
                raise RuntimeError(d["remark"])
            rows = build(d["elements"])
            file, stamp = OUT / f"{c}.tsv", d["osm3s"]["timestamp_osm_base"]
            speedcams.check(file.read_text(encoding="utf-8") if file.exists() else None, stamp, rows, a.force, ROW)
        except Exception as e:  # gli altri paesi si pubblicano lo stesso
            failed += 1
            print(f"{c}: NON aggiornato: {e}", file=sys.stderr)
            continue
        head = f"#chargers\t1\t{c}\t{stamp}\t(c) OpenStreetMap contributors, ODbL 1.0"
        file.write_text("\n".join([head, *rows]) + "\n", encoding="utf-8", newline="\n")
        f = [r.split("\t") for r in rows]
        print(f"{c}: {len(rows)} posti, {sum(1 for r in f if r[3] or r[4])} col tipo, {sum(1 for r in f if r[2])} col gestore, "
              f"{sum(1 for r in f if r[5] and r[5] != '0')} col prezzo, {sum(1 for r in f if r[5] == '0')} gratis")
    return 1 if failed else 0


if __name__ == "__main__":
    sys.exit(main())
