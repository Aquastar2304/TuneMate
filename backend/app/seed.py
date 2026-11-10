"""Load the committed catalogue seed when the tracks table is empty.

Why this exists
---------------
`scripts/ingest_tracks.py` needs the Kaggle CSV in `data/raw/`, and
`scripts/ingest_jamendo.py` needs network access and a client id. Neither
can run on a free-tier host: there is no shell, and `*.db` plus `data/raw/`
are excluded from both git and the Docker image. The deployed API therefore
booted with an empty `tracks` table, and every `POST /hobbies/confirm`
failed when the recommender found nothing to score.

So the catalogue ships with the code, as a gzipped CSV, and is loaded once
on startup, topping up any rows the database lacks. Re-running is harmless:
`insert_tracks` ignores rows whose (source, source_id) is already present.

The seed is regenerated from a populated database with
`scripts/export_seed.py`.

Called from app/main.py, in the lifespan handler.
"""

from __future__ import annotations

import csv
import gzip
import io
import logging

from . import config, db

SEED_FILE = config.DATA_DIR / "seed" / "tracks.csv.gz"

log = logging.getLogger("tunemate")


def _coerce(column: str, value: str):
    """Empty strings become NULL; numeric columns become numbers."""
    if value == "":
        return None
    if column == "duration_ms":
        try:
            return int(float(value))
        except ValueError:
            return None
    if column in db.FEATURE_COLUMNS:
        try:
            return float(value)
        except ValueError:
            return None
    return value


def read_seed(path=None) -> list[dict]:
    """Parse the gzipped seed CSV into rows ready for db.insert_tracks."""
    path = SEED_FILE if path is None else path
    with gzip.open(path, "rb") as handle:
        text = handle.read().decode("utf-8")

    reader = csv.DictReader(io.StringIO(text))
    return [
        {column: _coerce(column, value or "")
         for column, value in row.items() if column}
        for row in reader
    ]


def seed_tracks_if_empty() -> int:
    """Populate `tracks` from the seed when it is empty. Returns rows added.

    Never raises: a missing or unreadable seed is logged and the API still
    boots, because the language-processing endpoints do not need the
    catalogue and /health reports the gap.
    """
    try:
        existing = db.query("SELECT COUNT(*) AS n FROM tracks")[0]["n"]
    except Exception:                                   # table not created yet
        log.warning("could not count tracks; skipping seed")
        return 0

    if not SEED_FILE.exists():
        log.warning("no catalogue seed at %s", SEED_FILE)
        return 0

    try:
        rows = read_seed()
    except Exception as exc:                            # malformed seed
        log.warning("could not read the track seed: %s", exc)
        return 0

    # Top up, not only fill: a database that already has the older
    # catalogue still receives tracks added to the seed later (Audius, for
    # one). insert_tracks skips (source, source_id) pairs already present,
    # so this never duplicates, and it is skipped outright when nothing
    # can be missing.
    if existing >= len(rows):
        return 0
    try:
        added = db.insert_tracks(rows)
    except Exception as exc:
        log.warning("could not load the track seed: %s", exc)
        return 0

    playable = sum(1 for r in rows if r.get("audio_url"))
    log.info("seeded %d tracks from %s (%d playable)",
             added, SEED_FILE.name, playable)
    return added
