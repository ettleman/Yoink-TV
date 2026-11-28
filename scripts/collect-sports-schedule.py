#!/usr/bin/env python3
"""Collect every scoreboard for a dated, seven-day, all-league coverage audit.
Pass the saved JSON as sportsAuditUrl to GlobalSportsAuditTest via a local fixture server.
An empty league is an empty API response, not proof that no fixtures exist elsewhere.
"""
import argparse
import concurrent.futures
import datetime
import json
import urllib.request
from pathlib import Path

parser = argparse.ArgumentParser()
parser.add_argument("--date", required=True, type=datetime.date.fromisoformat)
parser.add_argument("--output", required=True, type=Path)
args = parser.parse_args()
leagues = ["eng.1", "eng.2", "eng.3", "eng.4", "eng.5", "sco.1", "sco.2", "sco.3", "sco.4", "wal.1", "nir.1", "eng.w.1", "esp.1", "ger.1", "ita.1", "fra.1"]
paths = [(league, args.date + datetime.timedelta(days=day)) for league in leagues for day in range(7)]
def fetch(item):
    league, date = item
    url = f"https://site.api.espn.com/apis/site/v2/sports/soccer/{league}/scoreboard?dates={date:%Y%m%d}&limit=200"
    try:
        with urllib.request.urlopen(url, timeout=20) as response:
            return json.load(response), None
    except Exception as error:
        return None, {"league": league, "date": date.isoformat(), "error": str(error)}
with concurrent.futures.ThreadPoolExecutor(max_workers=6) as pool:
    rows = list(pool.map(fetch, paths))
result = {"date": args.date.isoformat(), "days": 7, "leagues": leagues,
          "scoreboards": [row for row, _ in rows if row is not None],
          "errors": [error for _, error in rows if error is not None]}
args.output.write_text(json.dumps(result, ensure_ascii=False, separators=(",", ":")))
ids = {e["id"] for row in result["scoreboards"] for e in row.get("events", [])}
print(f"Saved {len(ids)} unique fixtures; {len(result['errors'])} unavailable scoreboards")
