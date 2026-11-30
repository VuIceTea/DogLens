"""Refresh the FCI snapshot from downloaded English nomenclature HTML pages."""

import argparse
import json
import re
from html import unescape
from pathlib import Path
from urllib.parse import urljoin


INDEX = "https://www.fci.be/en/nomenclature/"


def read_breeds(path, status, group=None):
    html = path.read_text(encoding="utf-8")
    pattern = r'<a [^>]*class="nom"[^>]*href="([^"]+)"[^>]*>([^<]+)</a>(.*?</td>)'
    breeds = {}
    countries = list(re.finditer(r'<span id="[^"]+PaysLabel_\d+">(?:\d+\.)?\s*([^<]+)</span>', html))
    position = 0
    country = None
    for match in re.finditer(pattern, html, re.DOTALL):
        href, text, cell = match.groups()
        while position < len(countries) and countries[position].end() < match.start():
            country = " ".join(unescape(countries[position][1]).split()).title()
            position += 1
        name = " ".join(unescape(text).split())
        parts = re.fullmatch(r"(.+?)\s*\((\d+)\)(?:\s*\((.+)\))?", name)
        if not parts:
            raise ValueError(f"Unexpected FCI label: {name}")
        official_name, number, english_name = parts.groups()
        if int(number) in breeds or not href.endswith(f"-{number}.html"):
            raise ValueError(f"Unexpected FCI record: {number} {href}")
        standard = re.search(r'href="([^"]+/Standards/[^"]+\.pdf)"', cell, re.IGNORECASE)
        breeds[int(number)] = {
            "number": int(number),
            "name": (english_name or official_name).title(),
            **({"aliases": [official_name.title()]} if english_name else {}),
            "status": status,
            **({"group": group} if group else {}),
            **({"country": country} if country else {}),
            "url": urljoin(INDEX, href),
            **({"standardUrl": urljoin(INDEX, standard[1])} if standard else {}),
        }
    return breeds


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("nomenclature", type=Path)
    parser.add_argument("groups", nargs=10, type=Path, help="FCI group HTML in order 1 to 10")
    args = parser.parse_args()
    definitive = {}
    for group, path in enumerate(args.groups, start=1):
        breeds = read_breeds(path, "definitive", group)
        if not breeds or definitive.keys() & breeds.keys():
            raise ValueError(f"Incomplete or overlapping FCI group {group}")
        definitive.update(breeds)
    provisional = read_breeds(args.nomenclature, "provisional")
    if len(definitive) < 300 or not provisional:
        raise ValueError("Incomplete FCI lists")
    breeds = definitive.copy()
    for number, breed in provisional.items():
        breeds[number] = breeds.get(number, {}) | breed
    target = Path(__file__).with_name("fci-breeds.json")
    target.write_text(json.dumps([breeds[n] for n in sorted(breeds)], indent=2, ensure_ascii=False) + "\n",
                      encoding="utf-8")
    print(f"{len(breeds) - len(provisional)} definitive, {len(provisional)} provisional")


if __name__ == "__main__":
    main()
