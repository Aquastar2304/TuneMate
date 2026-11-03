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
        "SELECT id, source, title, artist, genre, duration_ms, audio_url, "
        "cover_url, " + ", ".join(FEATURE_COLUMNS)
        + " FROM tracks ORDER BY id"
    )


def mood_vector(mood: str) -> list[float] | None:
    rows = query(
        f"SELECT {', '.join(FEATURE_COLUMNS)} FROM mood_profiles WHERE mood = ?",
        (mood,),
    )
    return [rows[0][c] for c in FEATURE_COLUMNS] if rows else None


# ------------------------------------------------------------------ users
def create_user(email: str, password_hash: str, display_name: str,
                timezone: str) -> int:
    conn = connect()
    try:
        cursor = conn.execute(
            "INSERT INTO users (email, password_hash, display_name, timezone) "
            "VALUES (?, ?, ?, ?)",
            (email.lower().strip(), password_hash, display_name, timezone),
        )
        conn.commit()
        return cursor.lastrowid
    finally:
        conn.close()


def user_by_email(email: str) -> sqlite3.Row | None:
    rows = query("SELECT * FROM users WHERE email = ?", (email.lower().strip(),))
    return rows[0] if rows else None


def user_by_id(user_id: int) -> sqlite3.Row | None:
    rows = query("SELECT * FROM users WHERE id = ?", (user_id,))
    return rows[0] if rows else None


def set_push_subscription(user_id: int, subscription: Any) -> None:
    execute("UPDATE users SET push_subscription = ? WHERE id = ?",
            (dumps(subscription), user_id))


def set_raw_hobby_text(user_id: int, text: str) -> None:
    execute("UPDATE users SET raw_hobby_text = ? WHERE id = ?", (text, user_id))


# ---------------------------------------------------------------- hobbies
def create_hobby(user_id: int, **fields: Any) -> int:
    columns = ("activity", "mood", "confidence", "days", "start_time",
               "end_time", "target_vector", "notifications_on",
               "user_confirmed", "source_sentence")
    values = [user_id] + [fields.get(c) for c in columns]
    conn = connect()
    try:
        cursor = conn.execute(
            f"INSERT INTO hobbies (user_id, {', '.join(columns)}) "
            f"VALUES ({', '.join('?' * (len(columns) + 1))})",
            values,
        )
        conn.commit()
        return cursor.lastrowid
    finally:
        conn.close()


def hobbies_for(user_id: int) -> list[sqlite3.Row]:
    return query("SELECT * FROM hobbies WHERE user_id = ? ORDER BY id",
                 (user_id,))


def hobby_by_id(hobby_id: int, user_id: int) -> sqlite3.Row | None:
    rows = query("SELECT * FROM hobbies WHERE id = ? AND user_id = ?",
                 (hobby_id, user_id))
    return rows[0] if rows else None


def update_hobby(hobby_id: int, user_id: int, **fields: Any) -> None:
    allowed = {"activity", "mood", "days", "start_time", "end_time",
               "target_vector", "notifications_on", "user_confirmed"}
    changes = {k: v for k, v in fields.items() if k in allowed and v is not None}
    if not changes:
        return
    assignments = ", ".join(f"{k} = ?" for k in changes)
    execute(f"UPDATE hobbies SET {assignments} WHERE id = ? AND user_id = ?",
            (*changes.values(), hobby_id, user_id))


def remove_hobby(hobby_id: int, user_id: int) -> int:
    conn = connect()
    try:
        cursor = conn.execute(
            "DELETE FROM hobbies WHERE id = ? AND user_id = ?",
            (hobby_id, user_id))
        conn.commit()
        return cursor.rowcount
    finally:
        conn.close()


# -------------------------------------------------------------- playlists
def upsert_playlist(user_id: int, hobby_id: int, name: str,
                    track_ids: list[int]) -> int:
    """One playlist per hobby; regenerating replaces the track list."""
    existing = query(
        "SELECT id FROM playlists WHERE user_id = ? AND hobby_id = ?",
        (user_id, hobby_id))
    if existing:
        execute("UPDATE playlists SET name = ?, track_ids = ?, "
                "generated_at = datetime('now') WHERE id = ?",
                (name, dumps(track_ids), existing[0]["id"]))
        return existing[0]["id"]

    conn = connect()
    try:
        cursor = conn.execute(
            "INSERT INTO playlists (user_id, hobby_id, name, track_ids) "
            "VALUES (?, ?, ?, ?)",
            (user_id, hobby_id, name, dumps(track_ids)))
        conn.commit()
        return cursor.lastrowid
    finally:
        conn.close()


def playlists_for(user_id: int) -> list[sqlite3.Row]:
    return query("SELECT * FROM playlists WHERE user_id = ? ORDER BY id",
                 (user_id,))


def playlist_by_id(playlist_id: int, user_id: int) -> sqlite3.Row | None:
    rows = query("SELECT * FROM playlists WHERE id = ? AND user_id = ?",
                 (playlist_id, user_id))
    return rows[0] if rows else None


# ----------------------------------------------------------------- tracks
def track_by_id(track_id: int) -> sqlite3.Row | None:
    rows = query("SELECT * FROM tracks WHERE id = ?", (track_id,))
    return rows[0] if rows else None


def tracks_by_ids(track_ids: Sequence[int]) -> list[sqlite3.Row]:
    if not track_ids:
        return []
    placeholders = ", ".join("?" * len(track_ids))
    rows = query(f"SELECT * FROM tracks WHERE id IN ({placeholders})",
                 tuple(track_ids))
    # Preserve the playlist's own order, which the query does not.
    by_id = {r["id"]: r for r in rows}
    return [by_id[i] for i in track_ids if i in by_id]


def search_tracks(term: str, limit: int = 30) -> list[sqlite3.Row]:
    pattern = f"%{term.strip()}%"
    return query(
        "SELECT * FROM tracks WHERE title LIKE ? OR artist LIKE ? "
        "ORDER BY artist, title LIMIT ?",
        (pattern, pattern, limit))


# --------------------------------------------------------------- feedback
def log_feedback(user_id: int, hobby_id: int | None, track_id: int | None,
                 event: str, position_ms: int | None) -> int:
    conn = connect()
    try:
        cursor = conn.execute(
            "INSERT INTO feedback (user_id, hobby_id, track_id, event, "
            "position_ms) VALUES (?, ?, ?, ?, ?)",
            (user_id, hobby_id, track_id, event, position_ms))
        conn.commit()
        return cursor.lastrowid
    finally:
        conn.close()


def log_notification_response(user_id: int, hobby_id: int | None,
                              response: str) -> int:
    """The notification acceptance rate is the headline metric of the
    evaluation chapter, so this is logged from day one (section 7)."""
    conn = connect()
    try:
        cursor = conn.execute(
            "INSERT INTO notification_log (user_id, hobby_id, status, "
            "response) VALUES (?, ?, 'sent', ?)",
            (user_id, hobby_id, response))
        conn.commit()
        return cursor.lastrowid
    finally:
        conn.close()


def execute(sql: str, params: Sequence[Any] = ()) -> int:
    """Run a write and return the affected row count."""
    conn = connect()
    try:
        cursor = conn.execute(sql, params)
        conn.commit()
        return cursor.rowcount
    finally:
        conn.close()


def loads(value: str | None, default: Any = None) -> Any:
    """Read a JSON-encoded array/object column."""
    return json.loads(value) if value else default


def dumps(value: Any) -> str:
    """Write a JSON-encoded array/object column."""
    return json.dumps(value)
