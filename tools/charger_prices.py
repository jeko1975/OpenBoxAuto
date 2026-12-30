#!/usr/bin/env python3
"""Prepara il listino della ricarica pubblica in Italia che le app scaricano (data/chargers/prices_IT.tsv).

    python tools/charger_prices.py          legge i listini e riscrive il file
    --force                                 accetta anche un prezzo cambiato piu' di MAX_CHANGE

Una volta al giorno lo lancia GitHub (.github/workflows/charger-prices.yml). Sono i prezzi al kWh, IVA compresa e senza
abbonamento, che i gestori pubblicano sul loro sito: indicativi, perche' alcuni cambiano da una stazione all'altra. Il prezzo
della singola colonnina lo ha la Piattaforma Unica Nazionale del GSE, che per ora non lo mostra (SHOW_TARIFFS nel suo config.json).
Solo libreria standard, piu' `curl` e `pdftotext` (poppler).

Una riga per tariffa, separata da tabulazioni; per una colonnina vale la prima che le somiglia:
    chiavi  nome  zona  ac  dc  giorno  chi  pagina
chiavi   come puo' cominciare il nome della colonnina, minuscolo, separate da "|"
zona     vuoto = dappertutto; se no riquadri "sud,ovest,nord,est" separati da ";"
ac, dc   euro al kWh, a scaglioni di potenza: "0.79;100:0.83" = 0.79, da 100 kW 0.83. Vuoto = non detto
giorno   quello scritto sul listino, se no quando e' stato letto
chi      vuoto = tariffa del gestore; se no l'app con cui si paga quel prezzo
"""
import argparse
import datetime
import html
import re
import subprocess
import sys
import tempfile
from pathlib import Path

OUT = Path(__file__).resolve().parent.parent / "data" / "chargers" / "prices_IT.tsv"
MAX_CHANGE = 0.5
# Un listino che non si legge da tanto non si mostra piu'.
KEEP_DAYS = 45

ENEL_APP = "Enel On Your Way"
ENEL = "https://www.enel.it/content/dam/asset/documenti/enel-x-way/tariffe-abbonamenti/enelx-piani-di-ricarica.pdf"
PLENITUDE = "https://eniplenitude.com/mobilita-elettrica/tariffe-ricarica-auto-elettrica"
NEOGY = "https://www.neogy.it/rete-di-ricarica/direct-payment.html"
ELECTRIP = "https://electripglobal.com/colonnine-ricarica/milano"
POWY = "https://powy.energy/en/charge-your-ev/costi-di-ricarica/"

# Nel listino Enel -> come si chiamano su OpenStreetMap. Gli altri nomi del listino non hanno colonnine riconoscibili.
ENEL_NAMES = {
    "A2A": "a2a", "ACEA": "acea", "Magis": "magis|agsm", "Allego": "allego", "Atlante": "atlante", "Charge Point": "chargepoint|charge point", "Duferco": "duferco",
    "E.ON": "e.on|eon", "Electra": "electra", "EMOBITALY": "emobitaly", "Free2X": "free to x|free2x|freeto", "Go Electric Stations": "go electric|goelectric",
    "Hera": "hera", "Ionity": "ionity", "Iplanet": "iplanet|ip planet", "On Charge": "on charge|oncharge", "REPOWER": "repower", "R-ev": "r-ev",
    "Route220": "route220|route 220|evway", "Uattzy": "uattzy", "Viafast": "viafast",
}
# L'Alto Adige, dove Neogy ha un altro prezzo: tre riquadri che lasciano fuori la val di Non, Fiemme e Fassa.
SOUTH_TYROL = "46.22,11.14,46.4,11.4;46.4,11.1,46.53,11.6;46.53,10.38,47.1,12"

EUR = r"(\d[.,]\d\d)\s*€"


def fetch(url):
    return subprocess.run(["curl", "-sSfL", "--max-time", "40", "--retry", "2", "-A", "OpenBoxAuto (+https://github.com/jeko1975/OpenBoxAuto)", url],
                          check=True, capture_output=True).stdout


def page(url):
    text = re.sub(r"(?s)<(script|style)\b.*?</\1>|<[^>]+>", " ", fetch(url).decode("utf-8", "replace"))
    return re.sub(r"\s+", " ", html.unescape(text))


def find(pattern, text):
    m = re.search(pattern, text)
    if not m:
        raise ValueError(f"la pagina e' cambiata, manca: {pattern}")
    return [float(g.replace(",", ".")) for g in m.groups()]


def enel(text):
    """Dal testo del PDF: la rete Enel, poi la tabella degli altri gestori con l'app di Enel."""
    months = "gennaio febbraio marzo aprile maggio giugno luglio agosto settembre ottobre novembre dicembre".split()
    d = re.search(r"dati aggiornati al (\d{1,2})\D{0,2} (%s) (20\d\d)" % "|".join(months), text)
    if not d:
        raise ValueError("manca la data del listino")
    day = datetime.date(int(d[3]), months.index(d[2]) + 1, int(d[1]))
    # La tariffa intera di Enel e' prima della tabella; le righe non aiutano, ogni versione di pdftotext le spezza a modo suo.
    own = [float(v.replace(",", ".")) for v in re.findall(r"(\d,\d\d)[^\d\n]{1,4}kWh", text.partition("Operatore")[0])[:3]]
    rows = {}
    for m in re.finditer(r"(?m)^[ \t\f]*(\S[^\n]*?)[ \t]{2,}(\d,\d\d)[^\d\n]+(\d,\d\d)[^\d\n]+(\d,\d\d)[^\d\n]*$", text):
        rows[m[1].strip()] = [float(m[i].replace(",", ".")) for i in (2, 3, 4)]
    missing = ENEL_NAMES.keys() - rows.keys()
    if len(own) != 3 or own != sorted(own) or len(missing) > 5:
        raise ValueError(f"tabella non riconosciuta, mancano {sorted(missing)}; comincia con {text[:900]!r}")
    row = lambda keys, name, p, who: (keys, name, "", {0: p[0]}, {0: p[1], 100: p[2]}, day, who, ENEL)
    return [row("enel|enelx|ewiva", "Enel", own, "")] + [row(k, n, rows[n], ENEL_APP) for n, k in ENEL_NAMES.items() if n in rows]


def read_enel():
    with tempfile.TemporaryDirectory() as d:
        pdf = Path(d) / "listino.pdf"
        pdf.write_bytes(fetch(ENEL))
        return enel(subprocess.run(["pdftotext", "-layout", "-enc", "UTF-8", str(pdf), "-"], check=True, capture_output=True).stdout.decode("utf-8", "replace"))


def read_plenitude():
    t = page(PLENITUDE)
    (ac,), (dc,), (top,) = (find(rf"PAY PER USE {k} {EUR}", t) for k in ("Quick", "Fast", r"Fast\+ / Ultra Fast"))
    return [("plenitude|eni|be charge|becharge", "Plenitude", "", {0: ac}, {0: dc, 75: top}, None, "", PLENITUDE)]


def read_neogy():
    t = page(NEOGY)
    ac, dc, top = find(rf"escluso l.Alto Adige .{{0,90}}?alternata {EUR}/kWh .{{0,20}}?Fast corrente continua {EUR}/kWh .{{0,20}}?Hyper corrente continua {EUR}", t)
    ac2, dc2 = find(rf"stazioni Neogy in Alto Adige .{{0,90}}?alternata {EUR}/kWh .{{0,30}}?corrente continua {EUR}", t)
    keys = "neogy|alperia|dolomiti energia"
    return [(keys, "Neogy (Alto Adige)", SOUTH_TYROL, {0: ac2}, {0: dc2}, None, "", NEOGY), (keys, "Neogy", "", {0: ac}, {0: dc, 100: top}, None, "", NEOGY)]


def read_electrip():
    ac, dc, top = find(rf"Utenti Registrati AC: {EUR}/kWh DC: {EUR}/kWh HPC: {EUR}", page(ELECTRIP))
    return [("electrip", "Electrip", "", {0: ac}, {0: dc, 100: top}, None, "", ELECTRIP)]


def read_powy():
    t = page(POWY)
    p = find(rf"in Italy, VAT included .{{0,60}}?AC up to 22kW {EUR}.{{0,80}}?up to 60kW {EUR}.{{0,80}}?up to 149kW {EUR}.{{0,30}}?from 150kW {EUR}", t)
    return [("powy", "Powy", "", {0: p[0]}, {0: p[1], 61: p[2], 150: p[3]}, None, "", POWY)]


SOURCES = {ENEL: read_enel, PLENITUDE: read_plenitude, NEOGY: read_neogy, ELECTRIP: read_electrip, POWY: read_powy}


def tiers(p):
    return ";".join(f"{kw}:{v:g}" if kw else f"{v:g}" for kw, v in p.items())


def lines(rows, today):
    for keys, name, area, ac, dc, day, who, url in rows:
        if not all(0.2 <= v <= 1.5 for v in [*ac.values(), *dc.values()]):
            raise ValueError(f"{name}: prezzi impossibili {ac} {dc}")
        if day and day > today:
            raise ValueError(f"{name}: listino del futuro")
        yield "\t".join([keys, name, area, tiers(ac), tiers(dc), str(day or today), who, url])


def changed(old, new):
    """Prezzi cambiati piu' di MAX_CHANGE: di solito e' la pagina letta male."""
    first = lambda f: [float(x.split(":")[-1]) for x in f[3].split(";") + f[4].split(";") if x]
    before = {tuple(f[:3]): first(f) for f in old}
    return [f[1] for f in new if (b := before.get(tuple(f[:3]))) and any(abs(x / y - 1) > MAX_CHANGE for x, y in zip(first(f), b))]


def main():
    ap = argparse.ArgumentParser()
    ap.add_argument("--force", action="store_true")
    a = ap.parse_args()
    today = datetime.datetime.now(datetime.timezone.utc).date()
    old, read = {}, {}
    if OUT.exists():
        for l in OUT.read_text(encoding="utf-8").splitlines():
            f = l.split("\t")
            if l.startswith("#read"):
                read[f[1]] = f[2]
            elif l[0] != "#":
                old.setdefault(f[7], []).append(l)
    failed, out = 0, {}
    for url, source in SOURCES.items():
        before = old.get(url, [])
        try:
            now = list(lines(source(), today))
            if (bad := changed([l.split("\t") for l in before], [l.split("\t") for l in now])) and not a.force:
                raise ValueError(f"prezzi cambiati troppo: {bad}; se e' vero, --force")
            out[url], read[url] = now, str(today)
            print(f"{url}: {len(now)} tariffe")
        except Exception as e:  # gli altri si pubblicano lo stesso; questo resta com'era, per un po'
            failed += 1
            age = (today - datetime.date.fromisoformat(read.get(url, "2000-01-01"))).days
            out[url] = before if age <= KEEP_DAYS else []
            print(f"{url}: NON letto, restano {len(out[url])} tariffe: {e}", file=sys.stderr)
    # Prima la tariffa del gestore stesso, poi quelle viste dall'app di un altro.
    rows = [l for url in [*list(SOURCES)[1:], ENEL] for l in out[url]]
    if not rows:
        return 1
    head = [f"#chargerprices\t1\tIT\t{today}"] + [f"#read\t{u}\t{read[u]}" for u in SOURCES if out[u]]
    OUT.write_text("\n".join(head + rows) + "\n", encoding="utf-8", newline="\n")
    return 1 if failed else 0


if __name__ == "__main__":
    sys.exit(main())
