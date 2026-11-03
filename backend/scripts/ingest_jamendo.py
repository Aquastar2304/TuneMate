"""Pull Creative Commons tracks from Jamendo and bridge their features.

    python scripts/ingest_jamendo.py --limit 600

Needs JAMENDO_CLIENT_ID in .env (free, from https://devportal.jamendo.com).

Section 7: the catalogue gives features, Jamendo gives audio you can
legally stream. Each Jamendo track copies the feature vector of its
nearest catalogue track by genre and duration, so the recommender scores
it exactly as it scores everything else.

Re-running is safe. (source, source_id) is unique, so already-ingested
tracks are ignored rather than duplicated.
"""

import argparse
import json
import sys
import time
import urllib.error
import urllib.parse
import urllib.request
from pathlib import Path

sys.path.insert(0, str(Path(__file__).resolve().parent.parent))

from app import config, db, jamendo  # noqa: E402

ENDPOINT = "https://api.jamendo.com/v3.0/tracks/"
PAGE_SIZE = 200          # Jamendo's maximum per request
RETRIES = 3


def fetch_page(client_id: str, offset: int, limit: int,
               order: str) -> list[dict]:
    params = {
        "client_id": client_id,
        "format": "json",
        "limit": limit,
        "offset": offset,
        "order": order,
        "include": "musicinfo",
        "audioformat": "mp32",
        # Without this a track may come back with no playable stream,
        # which is the one thing this whole script exists to provide.
        "audiodlallowed": "true",
    }
    url = ENDPOINT + "?" + urllib.parse.urlencode(params)

    for attempt in range(1, RETRIES + 1):
        try:
            with urllib.request.urlopen(url, timeout=45) as response:
                payload = json.loads(response.read())
            break
        except (urllib.error.URLError, TimeoutError, json.JSONDecodeError) as exc:
            if attempt == RETRIES:
                raise SystemExit(f"Jamendo request failed: {exc}")
            time.sleep(2 * attempt)

    status = payload.get("headers", {})
    if status.get("status") != "success":
        raise SystemExit(
            f"Jamendo returned {status.get('status')}: "
            f"{status.get('error_message') or 'no detail'}")
    return payload.get("results", [])


def main() -> int:
    parser = argparse.ArgumentParser(
        description=__doc__,
        formatter_class=argparse.RawDescriptionHelpFormatter,
    )
    parser.add_argument("--limit", type=int, default=600,
                        help="tracks to pull (default: 600)")
    parser.add_argument("--order", default="popularity_total",
                        help="Jamendo sort order (default: popularity_total)")
    args = parser.parse_args()

    if not config.JAMENDO_CLIENT_ID:
        raise SystemExit(
            "JAMENDO_CLIENT_ID is not set.\n"
            "Register a free app at https://devportal.jamendo.com and put the "
            "client id in backend/.env")

    db.init_db()
    index = jamendo.build_index()
    print(f"bridging from {len(index.everything)} feature-bearing tracks "
          f"across {len(index.genres)} genres")

    rows: list[dict] = []
    skipped = 0
    offset = 0
    while len(rows) < args.limit:
        page = fetch_page(config.JAMENDO_CLIENT_ID, offset,
                          min(PAGE_SIZE, args.limit - len(rows)), args.order)
        if not page:
            print(f"Jamendo ran out of results at offset {offset}")
            break
        for track in page:
            built = jamendo.to_track_row(track, index)
            if built is None:
                skipped += 1
            else:
                rows.append(built)
        offset += len(page)
        print(f"  fetched {offset}, usable {len(rows)}")

    if not rows:
        raise SystemExit("Jamendo returned nothing usable")

    inserted = db.insert_tracks(rows)

    exact = sum(1 for r in rows if r["genre"] and r["genre"] in index.genres)
    total = db.query("SELECT COUNT(*) AS n FROM tracks")[0]["n"]
    playable = db.query(
        "SELECT COUNT(*) AS n FROM tracks WHERE audio_url IS NOT NULL")[0]["n"]

    print(f"\n  fetched        {offset}")
    print(f"  unusable       {skipped}  (no stream, title or artist)")
    print(f"  inserted       {inserted} new")
    print(f"  genre matched  {exact}/{len(rows)}"
          f"  ({exact / len(rows):.0%} bridged within their own genre)")
    print(f"  catalogue      {total} tracks, {playable} playable"
          f"  ({playable / total:.0%})")
    print()
    return 0


if __name__ == "__main__":
    raise SystemExit(main())
