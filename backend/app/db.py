"""Data access layer.

Everything that touches storage goes through these functions, so swapping
SQLite for MongoDB or Postgres at deployment stays a one-file change
(section 8 of the documentation).
"""

import json
import sqlite3
from pathlib import Path
from typing import Any, Iterable, Sequence

from . import config

SCHEMA_FILE = Path(__file__).resolve().parent / "schema.sql"

FEATURE_COLUMNS = (
    "tempo_n",
    "energy",
    "valence",
    "danceability",
    "acousticness",
    "instrumentalness",
)


def connect() -> sqlite3.Connection:
    """Open a connection with row access by name and foreign keys enforced."""
    conn = sqlite3.connect(config.sqlite_path())
    conn.row_factory = sqlite3.Row
    conn.execute("PRAGMA foreign_keys = ON")
    return conn


def init_db(conn: sqlite3.Connection | None = None) -> None:
    """Create every table and seed the mood profiles. Safe to re-run."""
    own = conn is None
    conn = conn or connect()
    try:
        conn.executescript(SCHEMA_FILE.read_text(encoding="utf-8"))
        conn.commit()
    finally:
        if own:
            conn.close()


def query(sql: str, params: Sequence[Any] = ()) -> list[sqlite3.Row]:
    conn = connect()
    try:
        return conn.execute(sql, params).fetchall()
    finally:
        conn.close()


def insert_tracks(rows: Iterable[dict]) -> int:
    """Bulk-insert track dicts. Ignores rows already present (source, source_id)."""
    cols = (
        "source", "source_id", "title", "artist", "genre", "duration_ms",
        *FEATURE_COLUMNS, "audio_url", "cover_url",
    )
    sql = (
        f"INSERT OR IGNORE INTO tracks ({', '.join(cols)}) "
        f"VALUES ({', '.join('?' * len(cols))})"
    )
    payload = [tuple(r.get(c) for c in cols) for r in rows]
    conn = connect()
    try:
        cur = conn.executemany(sql, payload)
        conn.commit()
        return cur.rowcount
    finally:
        conn.close()


def feature_matrix() -> tuple[list[int], list[list[float]]]:
    """Return (track_ids, N x 6 feature matrix) for the recommender (phase 6)."""
    rows = query(f"SELECT id, {', '.join(FEATURE_COLUMNS)} FROM tracks ORDER BY id")
    ids = [r["id"] for r in rows]
    matrix = [[r[c] for c in FEATURE_COLUMNS] for r in rows]
    return ids, matrix


def catalogue() -> list[sqlite3.Row]:
    """Every track with its metadata and the six features, ordered by id.

    The recommender loads this once and keeps the features as a single
    (N, 6) NumPy array; scoring per request against the database would be
    far slower than one broadcast subtraction (section 5).
    """
    return query(
        "SELECT id, title, artist, genre, duration_ms, audio_url, cover_url, "
        + ", ".join(FEATURE_COLUMNS)
        + " FROM tracks ORDER BY id"
    )


def mood_vector(mood: str) -> list[float] | None:
    rows = query(
        f"SELECT {', '.join(FEATURE_COLUMNS)} FROM mood_profiles WHERE mood = ?",
        (mood,),
    )
    return [rows[0][c] for c in FEATURE_COLUMNS] if rows else None


def loads(value: str | None, default: Any = None) -> Any:
    """Read a JSON-encoded array/object column."""
    return json.loads(value) if value else default


def dumps(value: Any) -> str:
    """Write a JSON-encoded array/object column."""
    return json.dumps(value)
