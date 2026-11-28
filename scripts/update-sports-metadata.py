#!/usr/bin/env python3
"""Build compact channel identities and listed audio languages from the public iptv-org API.
No media URLs, accounts or provider credentials are included in this asset.
"""
import argparse
import json
import re
import urllib.request
from pathlib import Path

parser = argparse.ArgumentParser()
parser.add_argument("--cache", type=Path, help="Read an existing API snapshot instead of downloading")
args = parser.parse_args()
def read(name):
    if args.cache:
        return json.loads((args.cache / (name + ".json")).read_text())
    with urllib.request.urlopen("https://iptv-org.github.io/api/" + name + ".json", timeout=30) as response:
        return json.load(response)
channels, feeds, languages = read("channels"), read("feeds"), read("languages")
country_names = {c["name"]: c["code"] for c in read("countries")}
selected = {c["id"]: c for c in channels if "sports" in c.get("categories", []) or
            re.search(r"^(BBC(One|Two)|ITV[1-4]|USANetwork|Universo|NBC|TV2Sport|Viaplay)", c["id"], re.I)}
feed_rows = {}
used_languages = set()
for feed in feeds:
    if feed["channel"] not in selected:
        continue
    codes = feed.get("languages", [])
    used_languages.update(codes)
    feed_rows.setdefault(feed["channel"], []).append({"id": feed["id"], "main": feed["is_main"], "languages": codes, "country": country_names.get(feed["id"]) or (lambda a: a[0] if len(a) == 1 else "")([v[2:] for v in feed.get("broadcast_area", []) if v.startswith("c/")])})
rows = []
for key, channel in sorted(selected.items()):
    rows.append({"id": key, "name": channel["name"], "aliases": channel.get("alt_names", []),
                 "country": "GB" if channel["country"] == "UK" else channel["country"],
                 "feeds": feed_rows.get(key, [])})
result = {"source": "https://github.com/iptv-org/api", "channels": rows,
          "languages": {l["code"]: l["name"] for l in languages if l["code"] in used_languages}}
target = Path(__file__).resolve().parents[1] / "app/src/main/assets/sports-metadata.json"
target.write_text(json.dumps(result, ensure_ascii=False, separators=(",", ":")) + "\n")
print(f"Saved {len(rows)} channel identities ({target.stat().st_size:,} bytes); no stream URLs")
