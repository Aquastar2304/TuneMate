"""Export the tracks table to the committed catalogue seed.

    python scripts/export_seed.py

Writes data/seed/tracks.csv.gz, which app/seed.py loads on startup when the
tracks table is empty. Run this after re-ingesting the catalogue, then
commit the result, so a host with no shell still gets a playable catalogue.

Only the catalogue is exported. Users, hobbies, playlists and feedback are
never written to the seed.
"""

import csv
import gzip
import io
import sys
from pathlib import Path

sys.path.insert(0, str(Path(__file__).resolve().parent.parent))

from app import config, db  # noqa: E402

# The column list db.insert_tracks expects, in its order.
COLUMNS = (
    "source", "source_id", "title", "artist", "genre", "duration_ms",
    *db.FEATURE_COLUMNS, "audio_url", "cover_url",
)

OUT_FILE = config.DATA_DIR / "seed" / "tracks.csv.gz"


def main() -> int:
    sys.stdout.reconfigure(encoding="utf-8", errors="replace")

    rows = db.query(f"SELECT {', '.join(COLUMNS)} FROM tracks ORDER BY id")
    if not rows:
        print("  the tracks table is empty - nothing to export")
        return 1

    buffer = io.StringIO()
    writer = csv.writer(buffer, lineterminator="\n")
    writer.writerow(COLUMNS)
    for row in rows:
        writer.writerow(
            ["" if row[c] is None else row[c] for c in COLUMNS])

    payload = buffer.getvalue().encode("utf-8")
    OUT_FILE.parent.mkdir(parents=True, exist_ok=True)
    # mtime=0 keeps the bytes identical between runs on unchanged data, so
    # re-exporting does not churn the repository.
    with gzip.GzipFile(OUT_FILE, "wb", compresslevel=9, mtime=0) as handle:
        handle.write(payload)

    playable = sum(1 for r in rows if r["audio_url"])
    print(f"\n  wrote {OUT_FILE.relative_to(config.BACKEND_DIR)}")
    print(f"  tracks     {len(rows)}")
    print(f"  playable   {playable}")
    print(f"  size       {OUT_FILE.stat().st_size / 1024:.0f} KB gzipped\n")
    return 0


if __name__ == "__main__":
    raise SystemExit(main())
