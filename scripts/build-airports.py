#!/usr/bin/env python3
"""Builds app/src/main/assets/airports.tsv for the `atc` app from OurAirports
(public domain, https://ourairports.com/data/).

    curl -LO https://raw.githubusercontent.com/davidmegginson/ourairports-data/main/airports.csv
    curl -LO https://raw.githubusercontent.com/davidmegginson/ourairports-data/main/airport-frequencies.csv
    python3 scripts/build-airports.py airports.csv airport-frequencies.csv > app/src/main/assets/airports.tsv

One airport per line, tab separated:
ident, name, lat, lon, elevation ft, size (L/M/S), IATA, frequencies
where frequencies are TYPE=MHz joined by spaces, e.g. "TWR=118.7 GND=121.9".
Only airports (no heliports, seaplane bases or closed fields) with a 3 or 4
character identifier that list at least one radio frequency are kept.
"""
import csv
import sys

SIZES = {"large_airport": "L", "medium_airport": "M", "small_airport": "S"}

# Spelled-out or combined types folded into the usual short ones.
KINDS = {
    "TOWER": "TWR", "TWR/A": "TWR", "GROUN": "GND", "APPRO": "APP", "APP/D": "APP",
    "RADIO": "RDO", "UNICO": "UNIC", "RADAR": "RDR", "INFO": "INFO",
}


def clean(text):
    return " ".join(text.replace("\t", " ").split())


def main(airports_path, freqs_path):
    freqs = {}
    with open(freqs_path, newline="", encoding="utf-8") as f:
        for row in csv.DictReader(f):
            kind = clean(row["type"]).upper().replace(" ", "")[:5] or "MISC"
            kind = KINDS.get(kind, kind)[:4]
            try:
                mhz = float(row["frequency_mhz"])
            except ValueError:
                continue
            # Airband only: VHF 108-137 MHz and military UHF 225-400 MHz.
            if not (108 <= mhz <= 137 or 225 <= mhz <= 400):
                continue
            entry = f"{kind}={mhz:.3f}".rstrip("0").rstrip(".")
            lst = freqs.setdefault(row["airport_ref"], [])
            if entry not in lst:
                lst.append(entry)
    out = []
    with open(airports_path, newline="", encoding="utf-8") as f:
        for row in csv.DictReader(f):
            size = SIZES.get(row["type"])
            fl = freqs.get(row["id"])
            ident = clean(row["ident"])
            # Local codes such as US-1234 are not ICAO identifiers and no feed uses them.
            if not size or not fl or not 3 <= len(ident) <= 4:
                continue
            try:
                lat = float(row["latitude_deg"])
                lon = float(row["longitude_deg"])
            except ValueError:
                continue
            elev = row["elevation_ft"].split(".")[0] or ""
            out.append("\t".join([
                ident, clean(row["name"]), f"{lat:.4f}", f"{lon:.4f}",
                elev, size, clean(row["iata_code"]), " ".join(fl),
            ]))
    out.sort()
    sys.stdout.write("# OurAirports, public domain. Built by scripts/build-airports.py\n")
    sys.stdout.write("\n".join(out) + "\n")


if __name__ == "__main__":
    main(sys.argv[1], sys.argv[2])
