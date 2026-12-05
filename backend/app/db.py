"""Data access layer.

Everything that touches storage goes through these functions, so swapping
SQLite for MongoDB or Postgres at deployment stays a one-file change
(section 8 of the documentation).
"""

import atexit
import functools
import json
import re
import secrets
import sqlite3
import threading
from pathlib import Path
from typing import Any, Iterable, Sequence

from . import config

SCHEMA_FILE = Path(__file__).resolve().parent / "schema.sql"
POSTGRES_SCHEMA_FILE = Path(__file__).resolve().parent / "schema_postgres.sql"

FEATURE_COLUMNS = (
    "tempo_n",
    "energy",
    "valence",
    "danceability",
    "acousticness",
    "instrumentalness",
)


# ====================================================================
# Two storage engines, one dialect of SQL
# ====================================================================
# Every statement in this module is written once, in SQLite. That is what
# runs locally and in the tests. On a host whose disk is wiped on restart
# - the free Render tier wipes it on every redeploy and every wake from
# sleep, which is what made accounts disappear - DATABASE_URL points at a
# hosted Postgres instead, and each statement is translated here, at the
# one place every query passes through, on its way to the server.
#
# The translation is small because the schema was chosen to need little:
# timestamps are the same TEXT format on both engines, and nothing in this
# module uses a SQLite feature without a direct Postgres equivalent.

def is_postgres() -> bool:
    return config.DATABASE_URL.startswith(("postgres://", "postgresql://"))


_NOW_SQLITE = "datetime('now')"
_NOW_POSTGRES = "to_char(now() AT TIME ZONE 'UTC', 'YYYY-MM-DD HH24:MI:SS')"

# Tables with an integer id that an INSERT can hand back as lastrowid.
_TABLES_WITH_ID = frozenset({
    "users", "hobbies", "tracks", "playlists", "feedback",
    "notification_log", "user_playlists", "recently_played",
    "recordings", "recording_files",
})

_INSERT = re.compile(r"^\s*INSERT\s+(OR\s+IGNORE\s+)?INTO\s+(\w+)", re.I)
_NOCASE = re.compile(r"(\w+)\s+COLLATE\s+NOCASE", re.I)
_LIKE = re.compile(r"\bLIKE\b")


@functools.lru_cache(maxsize=512)
def to_postgres(sql: str) -> tuple[str, bool]:
    """Translate one SQLite statement. Returns (sql, reports_new_id).

    Cached, because the same few dozen statements run over and over.
    """
    out = sql.replace(_NOW_SQLITE, _NOW_POSTGRES)
    out = _NOCASE.sub(r"LOWER(\1)", out)
    # LIKE ignores ASCII case in SQLite and respects it in Postgres.
    out = _LIKE.sub("ILIKE", out)
    out = out.replace("?", "%s")

    reports_id = False
    match = _INSERT.match(out)
    if match:
        or_ignore, table = match.group(1), match.group(2)
        body = out.rstrip().rstrip(";")
        if or_ignore:
            body = _INSERT.sub(f"INSERT INTO {table}", body, count=1)
            body += " ON CONFLICT DO NOTHING"
        if table.lower() in _TABLES_WITH_ID:
            body += " RETURNING id"
            reports_id = True
        out = body
    return out, reports_id


class _PostgresCursor:
    """The few cursor attributes this module reads, sqlite3-shaped."""

    def __init__(self, cursor, lastrowid=None):
        self._cursor = cursor
        self.lastrowid = lastrowid
        self.rowcount = cursor.rowcount

    def fetchall(self):
        return self._cursor.fetchall() if self._cursor.description else []

    def fetchone(self):
        return self._cursor.fetchone() if self._cursor.description else None


class _PostgresConnection:
    """A pooled psycopg connection that accepts SQLite-dialect SQL."""

    def __init__(self, raw, pool):
        self._raw = raw
        self._pool = pool

    def execute(self, sql: str, params: Sequence[Any] = ()):
        translated, reports_id = to_postgres(sql)
        cursor = self._raw.cursor()
        cursor.execute(translated, tuple(params))
        new_id = None
        if reports_id:
            row = cursor.fetchone()          # absent when ON CONFLICT skipped
            new_id = row["id"] if row else None
        return _PostgresCursor(cursor, new_id)

    def executemany(self, sql: str, rows: Iterable[Sequence[Any]]):
        translated, reports_id = to_postgres(sql)
        if reports_id:                       # no per-row ids from a batch
            translated = translated[: -len(" RETURNING id")]
        cursor = self._raw.cursor()
        cursor.executemany(translated, [tuple(r) for r in rows])
        return _PostgresCursor(cursor)

    def executescript(self, script: str) -> None:
        self._raw.execute(script)

    def commit(self) -> None:
        self._raw.commit()

    def rollback(self) -> None:
        self._raw.rollback()

    def close(self) -> None:
        """Hand the connection back to the pool, never actually close it."""
        if self._raw is None:
            return
        try:
            # A read leaves a transaction open; end it so the pool gets a
            # clean connection back.
            self._raw.rollback()
        finally:
            self._pool.putconn(self._raw)
            self._raw = None


_POOL = None
_POOL_LOCK = threading.Lock()


def _postgres_pool():
    """One pool per process, opened on first use.

    A hosted Postgres is a network hop away, so a fresh TLS connection per
    query would cost more than the query. `check` revalidates a pooled
    connection before handing it out, because a serverless Postgres drops
    idle ones while it sleeps.
    """
    global _POOL
    with _POOL_LOCK:
        if _POOL is None:
            from psycopg.rows import dict_row
            from psycopg_pool import ConnectionPool

            _POOL = ConnectionPool(
                config.DATABASE_URL,
                min_size=1, max_size=8,
                kwargs={"row_factory": dict_row},
                check=ConnectionPool.check_connection,
                open=True,
            )
            # Without this the pool worker threads outlive the process.
            atexit.register(close_pool)
        return _POOL


def close_pool() -> None:
    """Close the Postgres pool, if one was opened. Safe to call twice."""
    global _POOL
    with _POOL_LOCK:
        if _POOL is not None:
            _POOL.close()
            _POOL = None


def connect():
    """Open a connection with row access by name and foreign keys enforced."""
    if is_postgres():
        pool = _postgres_pool()
        return _PostgresConnection(pool.getconn(), pool)

    conn = sqlite3.connect(config.sqlite_path())
    conn.row_factory = sqlite3.Row
    conn.execute("PRAGMA foreign_keys = ON")
    return conn


def init_db(conn=None) -> None:
    """Create every table and seed the mood profiles. Safe to re-run."""
    own = conn is None
    conn = conn or connect()
    schema = POSTGRES_SCHEMA_FILE if is_postgres() else SCHEMA_FILE
    try:
        conn.executescript(schema.read_text(encoding="utf-8"))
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


def save_pending_signup(email: str, display_name: str, timezone: str,
                        password_hash: str, code_hash: str,
                        expires_at: float, sent_at: float) -> None:
    """Start (or restart) a sign-up waiting on its email code. Also clears
    out sign-ups abandoned more than a day ago."""
    email = email.lower().strip()
    conn = connect()
    try:
        conn.execute("DELETE FROM pending_signups WHERE email = ? "
                     "OR expires_at < ?", (email, sent_at - 86400))
        conn.execute(
            "INSERT INTO pending_signups (email, display_name, timezone, "
            "password_hash, code_hash, expires_at, sent_at, attempts) "
            "VALUES (?, ?, ?, ?, ?, ?, ?, 0)",
            (email, display_name, timezone, password_hash, code_hash,
             expires_at, sent_at))
        conn.commit()
    finally:
        conn.close()


def pending_signup(email: str):
    rows = query("SELECT * FROM pending_signups WHERE email = ?",
                 (email.lower().strip(),))
    return rows[0] if rows else None


def renew_pending_code(email: str, code_hash: str, expires_at: float,
                       sent_at: float) -> None:
    execute("UPDATE pending_signups SET code_hash = ?, expires_at = ?, "
            "sent_at = ?, attempts = 0 WHERE email = ?",
            (code_hash, expires_at, sent_at, email.lower().strip()))


def count_failed_code(email: str) -> None:
    execute("UPDATE pending_signups SET attempts = attempts + 1 "
            "WHERE email = ?", (email.lower().strip(),))


def delete_pending_signup(email: str) -> None:
    execute("DELETE FROM pending_signups WHERE email = ?",
            (email.lower().strip(),))


def avatar_for(user_id: int) -> str | None:
    rows = query("SELECT image FROM user_avatars WHERE user_id = ?", (user_id,))
    return rows[0]["image"] if rows else None


def set_avatar(user_id: int, image: str) -> None:
    conn = connect()
    try:
        conn.execute("DELETE FROM user_avatars WHERE user_id = ?", (user_id,))
        conn.execute("INSERT INTO user_avatars (user_id, image) VALUES (?, ?)",
                     (user_id, image))
        conn.commit()
    finally:
        conn.close()


def remove_avatar(user_id: int) -> None:
    execute("DELETE FROM user_avatars WHERE user_id = ?", (user_id,))


def phone_for(user_id: int) -> str | None:
    rows = query("SELECT phone FROM user_phones WHERE user_id = ?", (user_id,))
    return rows[0]["phone"] if rows else None


def user_by_phone(phone: str):
    rows = query("SELECT u.* FROM users u JOIN user_phones p ON p.user_id = u.id "
                 "WHERE p.phone = ?", (phone,))
    return rows[0] if rows else None


def set_phone(user_id: int, phone: str) -> None:
    conn = connect()
    try:
        conn.execute("DELETE FROM user_phones WHERE user_id = ?", (user_id,))
        conn.execute("INSERT INTO user_phones (user_id, phone) VALUES (?, ?)",
                     (user_id, phone))
        conn.commit()
    finally:
        conn.close()


def remove_phone(user_id: int) -> None:
    execute("DELETE FROM user_phones WHERE user_id = ?", (user_id,))


def save_login_code(key: str, user_id: int, code_hash: str | None,
                    expires_at: float, sent_at: float) -> None:
    """Start (or restart) a code for `key`; clears day-old leftovers."""
    conn = connect()
    try:
        conn.execute("DELETE FROM login_codes WHERE key = ? OR expires_at < ?",
                     (key, sent_at - 86400))
        conn.execute(
            "INSERT INTO login_codes (key, user_id, code_hash, expires_at, "
            "sent_at, attempts) VALUES (?, ?, ?, ?, ?, 0)",
            (key, user_id, code_hash, expires_at, sent_at))
        conn.commit()
    finally:
        conn.close()


def login_code(key: str):
    rows = query("SELECT * FROM login_codes WHERE key = ?", (key,))
    return rows[0] if rows else None


def count_failed_login_code(key: str) -> None:
    execute("UPDATE login_codes SET attempts = attempts + 1 WHERE key = ?", (key,))


def delete_login_code(key: str) -> None:
    execute("DELETE FROM login_codes WHERE key = ?", (key,))


def user_by_id(user_id: int) -> sqlite3.Row | None:
    rows = query("SELECT * FROM users WHERE id = ?", (user_id,))
    return rows[0] if rows else None


def update_user(user_id: int, **fields: Any) -> None:
    """Whitelisted columns only, so a field name can never reach the SQL."""
    allowed = {"display_name", "timezone"}
    sets = {k: v for k, v in fields.items() if k in allowed}
    if not sets:
        return
    assignments = ", ".join(f"{k} = ?" for k in sets)
    execute(f"UPDATE users SET {assignments} WHERE id = ?",
            (*sets.values(), user_id))


def set_push_subscription(user_id: int, subscription: Any) -> None:
    """Save (or with None, clear) this account's web push subscription.

    One browser has one subscription; if another account signed in on the
    same browser held it, that account lets go of it, so reminders never
    reach the wrong person and nobody gets the same reminder twice.
    """
    endpoint = (subscription or {}).get("endpoint")
    conn = connect()
    try:
        if endpoint:
            rows = conn.execute(
                "SELECT id, push_subscription FROM users WHERE id <> ? "
                "AND push_subscription IS NOT NULL", (user_id,)).fetchall()
            for row in rows:
                if loads(row["push_subscription"], {}).get("endpoint") == endpoint:
                    conn.execute("UPDATE users SET push_subscription = NULL "
                                 "WHERE id = ?", (row["id"],))
        conn.execute("UPDATE users SET push_subscription = ? WHERE id = ?",
                     (dumps(subscription) if subscription else None, user_id))
        conn.commit()
    finally:
        conn.close()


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


def first_cover(track_ids: list[int]) -> str | None:
    """The cover of the first track, in playlist order, that has one."""
    ids = [int(i) for i in (track_ids or [])[:25]]
    if not ids:
        return None
    marks = ",".join("?" * len(ids))
    rows = query(f"SELECT id, cover_url FROM tracks WHERE id IN ({marks}) "
                 "AND cover_url IS NOT NULL AND cover_url <> ''", ids)
    covers = {r["id"]: r["cover_url"] for r in rows}
    return next((covers[i] for i in ids if i in covers), None)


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


# ==================================================================
# Browsing the catalogue
# ==================================================================
# Sort keys the client may ask for, mapped to SQL. Whitelisted rather
# than interpolated, so a sort parameter can never reach the query.
BROWSE_SORTS = {
    "recent": "id DESC",
    "title": "title COLLATE NOCASE ASC",
    "artist": "artist COLLATE NOCASE ASC, title COLLATE NOCASE ASC",
    "genre": "genre COLLATE NOCASE ASC, artist COLLATE NOCASE ASC",
}

PLAYABLE_SQL = "audio_url IS NOT NULL AND audio_url <> ''"


def _browse_where(search: str | None, genre: str | None,
                  playable_only: bool) -> tuple[str, list[Any]]:
    clauses: list[str] = []
    params: list[Any] = []

    if playable_only:
        clauses.append(PLAYABLE_SQL)
    if genre:
        clauses.append("LOWER(genre) = LOWER(?)")
        params.append(genre)
    if search and search.strip():
        pattern = f"%{search.strip()}%"
        clauses.append("(title LIKE ? OR artist LIKE ? OR genre LIKE ?)")
        params += [pattern, pattern, pattern]

    return (" WHERE " + " AND ".join(clauses) if clauses else ""), params


def browse_tracks(search: str | None = None, genre: str | None = None,
                  sort: str = "recent", limit: int = 50, offset: int = 0,
                  playable_only: bool = False) -> list[sqlite3.Row]:
    """One page of the catalogue, filtered and sorted.

    `sort` is looked up in BROWSE_SORTS, never interpolated raw.
    """
    where, params = _browse_where(search, genre, playable_only)
    order = BROWSE_SORTS.get(sort, BROWSE_SORTS["recent"])
    return query(
        f"SELECT * FROM tracks{where} ORDER BY {order} LIMIT ? OFFSET ?",
        (*params, limit, offset))


def count_tracks(search: str | None = None, genre: str | None = None,
                 playable_only: bool = False) -> int:
    """Total matching rows, so the client can page without guessing."""
    where, params = _browse_where(search, genre, playable_only)
    return query(f"SELECT COUNT(*) AS n FROM tracks{where}",
                 tuple(params))[0]["n"]


def genres_with_counts(playable_only: bool = True,
                       minimum: int = 1) -> list[sqlite3.Row]:
    """Genres the catalogue actually contains, with how many tracks each.

    Derived from the data, never from a hard-coded list: a genre nobody
    has a track for must not appear as a browsable category.
    """
    where = f" WHERE {PLAYABLE_SQL}" if playable_only else ""
    joiner = " AND" if where else " WHERE"
    # MIN(genre) and HAVING COUNT(*) rather than a bare genre and HAVING n:
    # Postgres rejects both of those, and this form is valid on either.
    return query(
        f"SELECT MIN(genre) AS genre, COUNT(*) AS n FROM tracks{where}"
        f"{joiner} genre IS NOT NULL AND genre <> '' "
        "GROUP BY LOWER(genre) HAVING COUNT(*) >= ? ORDER BY n DESC, genre",
        (minimum,))


# ==================================================================
# Liked songs
# ==================================================================
def like_track(user_id: int, track_id: int) -> None:
    """Idempotent: liking an already-liked track changes nothing."""
    execute("INSERT OR IGNORE INTO liked_songs (user_id, track_id) "
            "VALUES (?, ?)", (user_id, track_id))


def unlike_track(user_id: int, track_id: int) -> int:
    return execute("DELETE FROM liked_songs WHERE user_id = ? "
                   "AND track_id = ?", (user_id, track_id))


def is_liked(user_id: int, track_id: int) -> bool:
    return bool(query("SELECT 1 FROM liked_songs WHERE user_id = ? "
                      "AND track_id = ?", (user_id, track_id)))


def liked_track_ids(user_id: int) -> set[int]:
    """Every liked id in one query, so a track list can mark hearts
    without a round trip per row."""
    return {r["track_id"] for r in
            query("SELECT track_id FROM liked_songs WHERE user_id = ?",
                  (user_id,))}


def liked_tracks(user_id: int, limit: int = 500,
                 offset: int = 0) -> list[sqlite3.Row]:
    """Newest first, carrying the date the listener added each one."""
    return query(
        "SELECT t.*, l.created_at AS liked_at FROM liked_songs l "
        "JOIN tracks t ON t.id = l.track_id WHERE l.user_id = ? "
        "ORDER BY l.created_at DESC, l.track_id DESC LIMIT ? OFFSET ?",
        (user_id, limit, offset))


def count_liked(user_id: int) -> int:
    return query("SELECT COUNT(*) AS n FROM liked_songs WHERE user_id = ?",
                 (user_id,))[0]["n"]


# ==================================================================
# Hand-made playlists
# ==================================================================
def create_user_playlist(user_id: int, name: str,
                         description: str | None = None) -> int:
    conn = connect()
    try:
        cursor = conn.execute(
            "INSERT INTO user_playlists (user_id, name, description) "
            "VALUES (?, ?, ?)", (user_id, name, description))
        conn.commit()
        return cursor.lastrowid
    finally:
        conn.close()


def user_playlists_for(user_id: int) -> list[sqlite3.Row]:
    """Each playlist with its track count and a cover taken from the
    first track that has one."""
    return query(
        "SELECT p.*, "
        "  (SELECT COUNT(*) FROM user_playlist_tracks pt "
        "   WHERE pt.playlist_id = p.id) AS track_count, "
        "  (SELECT t.cover_url FROM user_playlist_tracks pt "
        "   JOIN tracks t ON t.id = pt.track_id "
        "   WHERE pt.playlist_id = p.id AND t.cover_url IS NOT NULL "
        "     AND t.cover_url <> '' ORDER BY pt.position LIMIT 1"
        "  ) AS derived_cover "
        "FROM user_playlists p WHERE p.user_id = ? "
        "ORDER BY p.updated_at DESC, p.id DESC", (user_id,))


def user_playlist_by_id(playlist_id: int,
                        user_id: int) -> sqlite3.Row | None:
    """Scoped by user_id: one listener can never read another's playlist."""
    rows = query("SELECT * FROM user_playlists WHERE id = ? AND user_id = ?",
                 (playlist_id, user_id))
    return rows[0] if rows else None


def user_playlist_tracks(playlist_id: int) -> list[sqlite3.Row]:
    return query(
        "SELECT t.*, pt.position, pt.added_at FROM user_playlist_tracks pt "
        "JOIN tracks t ON t.id = pt.track_id WHERE pt.playlist_id = ? "
        "ORDER BY pt.position, pt.added_at", (playlist_id,))


def update_user_playlist(playlist_id: int, user_id: int,
                         **fields: Any) -> None:
    allowed = {"name", "description", "cover_url"}
    sets = {k: v for k, v in fields.items() if k in allowed}
    if not sets:
        return
    assignments = ", ".join(f"{k} = ?" for k in sets)
    execute(f"UPDATE user_playlists SET {assignments}, "
            "updated_at = datetime('now') WHERE id = ? AND user_id = ?",
            (*sets.values(), playlist_id, user_id))


def delete_user_playlist(playlist_id: int, user_id: int) -> int:
    # user_playlist_tracks goes with it via ON DELETE CASCADE.
    return execute("DELETE FROM user_playlists WHERE id = ? AND user_id = ?",
                   (playlist_id, user_id))


def _touch_user_playlist(conn: sqlite3.Connection, playlist_id: int) -> None:
    conn.execute("UPDATE user_playlists SET updated_at = datetime('now') "
                 "WHERE id = ?", (playlist_id,))


def add_tracks_to_playlist(playlist_id: int,
                           track_ids: Sequence[int]) -> int:
    """Append tracks, skipping any already present. Returns rows added.

    Positions continue from the current end, so adding never reshuffles
    what is already there.
    """
    if not track_ids:
        return 0
    conn = connect()
    try:
        row = conn.execute(
            "SELECT COALESCE(MAX(position), -1) AS last "
            "FROM user_playlist_tracks WHERE playlist_id = ?",
            (playlist_id,)).fetchone()
        position = row["last"] + 1

        added = 0
        for track_id in track_ids:
            cursor = conn.execute(
                "INSERT OR IGNORE INTO user_playlist_tracks "
                "(playlist_id, track_id, position) VALUES (?, ?, ?)",
                (playlist_id, track_id, position))
            if cursor.rowcount:
                position += 1
                added += 1
        _touch_user_playlist(conn, playlist_id)
        conn.commit()
        return added
    finally:
        conn.close()


def remove_track_from_playlist(playlist_id: int, track_id: int) -> int:
    conn = connect()
    try:
        cursor = conn.execute(
            "DELETE FROM user_playlist_tracks WHERE playlist_id = ? "
            "AND track_id = ?", (playlist_id, track_id))
        _touch_user_playlist(conn, playlist_id)
        conn.commit()
        return cursor.rowcount
    finally:
        conn.close()


def reorder_playlist_tracks(playlist_id: int,
                            track_ids: Sequence[int]) -> None:
    """Rewrite positions to match the given order.

    Ids not in the playlist are ignored; ids left out keep their relative
    order after the ones listed, so a partial order is safe.
    """
    conn = connect()
    try:
        present = [r["track_id"] for r in conn.execute(
            "SELECT track_id FROM user_playlist_tracks WHERE playlist_id = ? "
            "ORDER BY position", (playlist_id,)).fetchall()]
        wanted = [t for t in track_ids if t in present]
        order = wanted + [t for t in present if t not in wanted]
        for position, track_id in enumerate(order):
            conn.execute(
                "UPDATE user_playlist_tracks SET position = ? "
                "WHERE playlist_id = ? AND track_id = ?",
                (position, playlist_id, track_id))
        _touch_user_playlist(conn, playlist_id)
        conn.commit()
    finally:
        conn.close()


# ==================================================================
# Sharing a playlist
# ==================================================================
def share_token_for(playlist_id: int) -> str | None:
    rows = query("SELECT token FROM playlist_shares WHERE playlist_id = ?",
                 (playlist_id,))
    return rows[0]["token"] if rows else None


def create_share(playlist_id: int) -> str:
    """The playlist link, made on first request and reused after.

    Sharing twice hands back the same link rather than a second one, so a
    link already sent to someone keeps working.
    """
    existing = share_token_for(playlist_id)
    if existing:
        return existing
    execute("INSERT OR IGNORE INTO playlist_shares (token, playlist_id) "
            "VALUES (?, ?)", (secrets.token_urlsafe(16), playlist_id))
    # Read back rather than trust our own token: if two requests raced,
    # the UNIQUE on playlist_id kept only one, and that is the real link.
    return share_token_for(playlist_id)


def revoke_share(playlist_id: int) -> int:
    return execute("DELETE FROM playlist_shares WHERE playlist_id = ?",
                   (playlist_id,))


def shared_playlist(token: str):
    """A shared playlist with the owner display name, and nothing else of
    theirs: no email, no user id leaves through a public link."""
    rows = query(
        "SELECT p.id, p.name, p.description, p.cover_url, "
        "u.display_name AS owner_name FROM playlist_shares s "
        "JOIN user_playlists p ON p.id = s.playlist_id "
        "JOIN users u ON u.id = p.user_id WHERE s.token = ?", (token,))
    return rows[0] if rows else None


# ==================================================================
# Recently played
# ==================================================================
def log_play(user_id: int, track_id: int) -> None:
    execute("INSERT INTO recently_played (user_id, track_id) VALUES (?, ?)",
            (user_id, track_id))


def recently_played_tracks(user_id: int,
                           limit: int = 20) -> list[sqlite3.Row]:
    """Distinct tracks, most recent play first.

    Grouping by track keeps one card per song: replaying the same track
    moves it up the row rather than filling the row with itself.
    """
    return query(
        "SELECT t.*, MAX(r.played_at) AS played_at FROM recently_played r "
        "JOIN tracks t ON t.id = r.track_id WHERE r.user_id = ? "
        "GROUP BY t.id ORDER BY played_at DESC LIMIT ?", (user_id, limit))


# ==================================================================
# Preferences (TuneMate 2.0, phase 1)
# ==================================================================
PREF_LIST_FIELDS = ("languages", "genres", "artists", "regional_styles",
                    "listening_times", "listening_contexts")
PREF_SCALAR_FIELDS = ("age_group", "country", "region_code", "city",
                      "personalisation_on", "onboarding_step")


def preferences_for(user_id: int) -> dict | None:
    """This listener's answers with lists decoded, or None if none yet."""
    rows = query("SELECT * FROM user_preferences WHERE user_id = ?", (user_id,))
    if not rows:
        return None
    out = dict(rows[0])
    for field in PREF_LIST_FIELDS:
        out[field] = loads(out.get(field), [])
    return out


def save_preferences(user_id: int, fields: dict, complete: bool = False) -> None:
    """Write the given answers, leaving every other answer as it was.

    Column names come from the two whitelists above, never from the
    request, so a field name can never reach the SQL. `complete` stamps
    onboarding as finished (once; finishing again keeps the first time).
    """
    sets: dict[str, Any] = {}
    for key, value in fields.items():
        if key in PREF_LIST_FIELDS:
            sets[key] = dumps(list(value or []))
        elif key in PREF_SCALAR_FIELDS:
            sets[key] = int(value) if key == "personalisation_on" else value
    conn = connect()
    try:
        conn.execute("INSERT OR IGNORE INTO user_preferences (user_id) VALUES (?)",
                     (user_id,))
        assignments = [f"{k} = ?" for k in sets] + ["updated_at = datetime('now')"]
        if complete:
            assignments.append(
                "onboarding_completed_at = COALESCE(onboarding_completed_at, datetime('now'))")
        conn.execute(f"UPDATE user_preferences SET {', '.join(assignments)} "
                     "WHERE user_id = ?", (*sets.values(), user_id))
        conn.commit()
    finally:
        conn.close()


def onboarding_completed(user_id: int) -> bool:
    rows = query("SELECT onboarding_completed_at FROM user_preferences "
                 "WHERE user_id = ?", (user_id,))
    return bool(rows and rows[0]["onboarding_completed_at"])


# ==================================================================
# Listening history (TuneMate 2.0, phase 1)
# ==================================================================
def insert_listening_events(user_id: int, events: Iterable[dict]) -> int:
    """Store finished plays. Returns how many were new.

    A play already stored (same client_id) is skipped, so the client can
    retry an upload that may or may not have arrived.
    """
    sql = ("INSERT OR IGNORE INTO listening_events (user_id, track_id, client_id, "
           "started_at, seconds, outcome, context, local_hour, offline) "
           "VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?)")
    stored = 0
    conn = connect()
    try:
        for e in events:
            cursor = conn.execute(sql, (
                user_id, e["track_id"], e["client_id"], e["started_at"],
                e["seconds"], e["outcome"], e.get("context"),
                e.get("local_hour"), int(bool(e.get("offline")))))
            stored += max(cursor.rowcount, 0)
        conn.commit()
    finally:
        conn.close()
    return stored


def listening_summary(user_id: int) -> dict:
    """Totals for the profile page, straight from the stored plays."""
    rows = query("SELECT COUNT(*) AS plays, COALESCE(SUM(seconds), 0) AS seconds, "
                 "MIN(started_at) AS since FROM listening_events WHERE user_id = ?",
                 (user_id,))
    row = rows[0]
    return {"plays": int(row["plays"] or 0), "seconds": int(row["seconds"] or 0),
            "since": row["since"]}


def clear_listening_history(user_id: int) -> dict:
    """Delete everything recorded about what this listener played.

    Plays, the recently-played list, per-track feedback and the mixes made
    from them go. Likes,
    playlists, hobbies and preferences stay: those are things the listener
    chose, not things that were recorded about them.
    """
    conn = connect()
    try:
        counts = {
            "listening_events": conn.execute(
                "DELETE FROM listening_events WHERE user_id = ?", (user_id,)).rowcount,
            "recently_played": conn.execute(
                "DELETE FROM recently_played WHERE user_id = ?", (user_id,)).rowcount,
            "feedback": conn.execute(
                "DELETE FROM feedback WHERE user_id = ?", (user_id,)).rowcount,
            # Mixes and daily playlists were made from those plays (2.0).
            "recommendation_runs": conn.execute(
                "DELETE FROM recommendation_runs WHERE user_id = ?", (user_id,)).rowcount,
            "daily_playlists": conn.execute(
                "DELETE FROM daily_playlists WHERE user_id = ?", (user_id,)).rowcount,
        }
        conn.commit()
        return {k: max(v, 0) for k, v in counts.items()}
    finally:
        conn.close()


def loads(value: str | None, default: Any = None) -> Any:
    """Read a JSON-encoded array/object column."""
    return json.loads(value) if value else default


def dumps(value: Any) -> str:
    """Write a JSON-encoded array/object column."""
    return json.dumps(value)
