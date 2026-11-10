"""Pull freely streamable tracks from Audius into the catalogue.

    python scripts/ingest_audius.py              # about 1,500 tracks
    python scripts/ingest_audius.py --limit 500

Asks Audius for its trending tracks in each genre, keeps the ones anyone
may stream, gives each the audio features of its nearest catalogue track
(app/audius.py), and inserts them. No key is needed; requests carry an
app_name for attribution, as the Audius API asks.

Re-running is safe: (source, source_id) is unique, so tracks already in
the catalogue are skipped. Afterwards, run scripts/export_seed.py and
commit the seed so the deployed app gets the new tracks too.
"""

import argparse
import json
import sys
import time
import urllib.parse
import urllib.request
from pathlib import Path

sys.path.insert(0, str(Path(__file__).resolve().parent.parent))

from app import audius, db                   # noqa: E402
from app.jamendo import build_index           # noqa: E402


def fetch(path: str, **params) -> list[dict]:
    params["app_name"] = audius.APP_NAME
    url = f"{audius.API}{path}?{urllib.parse.urlencode(params)}"
    request = urllib.request.Request(url, headers={"User-Agent": "TuneMate"})
    with urllib.request.urlopen(request, timeout=30) as response:
        return json.load(response).get("data") or []


def main() -> int:
    sys.stdout.reconfigure(encoding="utf-8", errors="replace")
    parser = argparse.ArgumentParser()
    parser.add_argument("--limit", type=int, default=1500,
                        help="stop after this many usable tracks")
    args = parser.parse_args()

    db.init_db()
    # Built from the existing catalogue only, never from earlier bridged
    # rows, so borrowed features always come from measured ones.
    index = build_index([r for r in db.catalogue()
                         if r["source"] not in ("jamendo", "audius")])

    # An even share per genre, so the limit spreads across all of them
    # instead of filling up on the first few in the list.
    per_genre = max(20, args.limit // len(audius.FETCH_GENRES))
    rows, seen = [], set()
    for genre in audius.FETCH_GENRES:
        kept_genre = 0
        for window in ("allTime", "month"):
            if kept_genre >= per_genre:
                break
            try:
                found = fetch("/tracks/trending", genre=genre, time=window,
                              limit=100)
            except Exception as exc:          # one bad genre must not stop the rest
                print(f"  {genre:<14} {window:<8} skipped: {exc}")
                continue
            kept = 0
            for track in found:
                if track.get("id") in seen:
                    continue
                if kept_genre >= per_genre:
                    break
                row = audius.to_track_row(track, index)
                if row:
                    seen.add(track["id"])
                    rows.append(row)
                    kept += 1
                    kept_genre += 1
            print(f"  {genre:<14} {window:<8} {kept:>3} usable of {len(found)}")
            time.sleep(0.3)                   # be polite to a free API
            if len(rows) >= args.limit:
                break
        if len(rows) >= args.limit:
            break

    rows = rows[: args.limit]
    added = db.insert_tracks(rows)
    total = db.count_tracks(playable_only=True)
    print(f"\n  fetched {len(rows)} usable Audius tracks, {added} new")
    print(f"  playable tracks in the catalogue now: {total}\n")
    return 0


if __name__ == "__main__":
    raise SystemExit(main())
