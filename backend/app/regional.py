"""Regional music: the reviewed catalogue of Indian regional recordings.

Where the songs come from
-------------------------
Only free, openly licensed recordings: Wikimedia Commons (CC0 / public
domain / CC BY / CC BY-SA) and the Internet Archive (items whose uploader
states a Creative Commons or public-domain licence). Every one was reviewed
before it went into `data/regional/tracks.json`; commercial film songs and
label uploads were rejected. Each keeps its source page and the credit its
licence asks for, which the app shows wherever the track plays.

What a tag means
----------------
`language`, `region` (ISO 3166-2:IN, e.g. IN-KA) and `style` come from
evidence in the source itself (a category, the description, the script of
the title). A language never implies a state: a Tamil song is only tagged
Tamil Nadu when the source says where it is from. Songs with no region
still show up by language and style.

How it reaches the database
---------------------------
The file ships with the code (like the main seed) and is applied on
startup. A hash of the file is kept in `app_meta`, so a boot with an
unchanged file costs one query; a hosted Postgres would otherwise pay a
network round trip per row on every cold start. Re-applying is harmless:
tracks are keyed by (source, source_id), tags and licences are replaced.
A recording later found to be a problem goes in `withdrawn`: its audio is
removed and its tags dropped, so it disappears everywhere.
"""

from __future__ import annotations

import hashlib
import json
import logging
from pathlib import Path

from . import config, db
from . import preferences as ref

REGIONAL_FILE = config.DATA_DIR / "regional" / "tracks.json"
META_KEY = "regional_catalogue_sha256"
# Part of the stored hash: raise it whenever the loader reads the file
# differently, so databases loaded by the old rules are re-applied once.
#   2: downloadable defaults to true (offline downloads, Phase 1b).
LOADER_VERSION = "2"
SOURCES = ("wikimedia", "archive")

# The catalogue genre a regional style borrows, so the hobby recommender's
# per-mood genre rules and the audio-feature bridge treat it sensibly.
STYLE_GENRE = {
    "classical": "classical", "folk": "folk", "indie": "indie",
    "regional_pop": "pop", "devotional": "world-music", "traditional": "world-music",
    "instrumental": "world-music", "modern_regional": "world-music",
}

log = logging.getLogger("tunemate")

_META_SQL = ("CREATE TABLE IF NOT EXISTS app_meta "
             "(key TEXT PRIMARY KEY, value TEXT NOT NULL)")


# ------------------------------------------------------------------ load
def _clean(entry: dict) -> dict | None:
    """One file entry, checked. None if it must not go in."""
    required = ("source", "source_id", "title", "artist", "audio_url", "attribution_url")
    if any(not str(entry.get(k) or "").strip() for k in required):
        return None
    if entry["source"] not in SOURCES:
        return None
    if not str(entry["audio_url"]).startswith("https://"):
        return None
    languages = [v for v in entry.get("language") or [] if v in ref.LANGUAGE_CODES]
    regions = [v for v in entry.get("region") or [] if v in ref.REGION_CODES]
    styles = [v for v in entry.get("style") or [] if v in ref.STYLE_KEYS]
    if not (languages or regions or styles):
        return None                      # nothing to find it by
    return {**entry, "language": languages, "region": regions, "style": styles}


def _features(entries: list[dict]) -> dict:
    """Audio features for each entry, borrowed like the Jamendo bridge does:
    the nearest feature-bearing track of the same genre and length."""
    from .jamendo import build_index
    try:
        index = build_index()
    except SystemExit:                    # no feature catalogue (fresh test DB)
        index = None
    out = {}
    for e in entries:
        genre = e.get("genre") or STYLE_GENRE.get((e["style"] or ["traditional"])[0], "world-music")
        if index is None:
            features = [0.4, 0.4, 0.5, 0.4, 0.6, 0.5]
        else:
            features, _ = index.nearest([genre], e.get("duration_ms"))
        out[(e["source"], e["source_id"])] = (genre, features)
    return out


def load_regional_catalogue(path: Path | None = None, force: bool = False) -> int:
    """Apply the reviewed file to the database. Returns tracks applied."""
    path = path or REGIONAL_FILE
    if not path.exists():
        return 0
    raw = path.read_bytes()
    digest = hashlib.sha256(LOADER_VERSION.encode() + b"|" + raw).hexdigest()
    db.execute(_META_SQL)
    if not force:
        rows = db.query("SELECT value FROM app_meta WHERE key = ?", (META_KEY,))
        if rows and rows[0]["value"] == digest:
            return 0

    data = json.loads(raw.decode("utf-8"))
    entries = [e for e in (_clean(x) for x in data.get("tracks", [])) if e]
    features = _features(entries)

    rows = []
    for e in entries:
        genre, vector = features[(e["source"], e["source_id"])]
        rows.append({
            "source": e["source"], "source_id": e["source_id"],
            "title": e["title"].strip(), "artist": e["artist"].strip(),
            "genre": genre, "duration_ms": e.get("duration_ms"),
            **dict(zip(db.FEATURE_COLUMNS, vector)),
            "audio_url": e["audio_url"], "cover_url": e.get("cover_url"),
        })
    db.insert_tracks(rows)

    conn = db.connect()
    try:
        ids = {}
        for e in entries:
            found = conn.execute("SELECT id FROM tracks WHERE source = ? AND source_id = ?",
                                 (e["source"], e["source_id"])).fetchone()
            if found:
                ids[(e["source"], e["source_id"])] = found["id"]
        for e in entries:
            track_id = ids.get((e["source"], e["source_id"]))
            if track_id is None:
                continue
            # A corrected title, link or credit in the file reaches rows
            # that were inserted by an earlier version of it.
            cover = e.get("cover_url")
            cover = cover if isinstance(cover, str) and cover.startswith("https://") else None
            conn.execute("UPDATE tracks SET title = ?, artist = ?, audio_url = ?, "
                         "duration_ms = ?, cover_url = ? WHERE id = ?",
                         (e["title"].strip(), e["artist"].strip(), e["audio_url"],
                          e.get("duration_ms"), cover, track_id))
            conn.execute("DELETE FROM track_tags WHERE track_id = ?", (track_id,))
            for kind in ("language", "region", "style"):
                for value in e[kind]:
                    conn.execute("INSERT INTO track_tags (track_id, kind, value, evidence) "
                                 "VALUES (?, ?, ?, ?)",
                                 (track_id, kind, value, (e.get("evidence") or "")[:300]))
            conn.execute("DELETE FROM track_licenses WHERE track_id = ?", (track_id,))
            conn.execute("INSERT INTO track_licenses (track_id, license, license_url, "
                         "attribution_url, credit, downloadable) VALUES (?, ?, ?, ?, ?, ?)",
                         (track_id, e.get("license"), e.get("license_url"),
                          e["attribution_url"], e.get("credit"),
                          1 if e.get("downloadable", True) else 0))
        for gone in data.get("withdrawn", []):
            row = conn.execute("SELECT id FROM tracks WHERE source = ? AND source_id = ?",
                               (gone.get("source"), gone.get("source_id"))).fetchone()
            if row:
                conn.execute("UPDATE tracks SET audio_url = NULL WHERE id = ?", (row["id"],))
                conn.execute("DELETE FROM track_tags WHERE track_id = ?", (row["id"],))
                conn.execute("DELETE FROM track_licenses WHERE track_id = ?", (row["id"],))
        conn.execute("DELETE FROM app_meta WHERE key = ?", (META_KEY,))
        conn.execute("INSERT INTO app_meta (key, value) VALUES (?, ?)", (META_KEY, digest))
        conn.commit()
    finally:
        conn.close()
    log.info("regional catalogue applied: %d tracks", len(ids))
    return len(ids)


# --------------------------------------------------------------- queries
PLAYABLE = "t.audio_url IS NOT NULL AND t.audio_url <> ''"
_KINDS = ("language", "region", "style")


def _filters(region: str | None, language: str | None, style: str | None,
             search: str | None) -> tuple[str, list]:
    """WHERE clause for regional tracks: tagged, playable, and matching."""
    clauses = [PLAYABLE, "EXISTS (SELECT 1 FROM track_tags g WHERE g.track_id = t.id)"]
    params: list = []
    for kind, value in (("region", region), ("language", language), ("style", style)):
        if value:
            clauses.append("EXISTS (SELECT 1 FROM track_tags g WHERE g.track_id = t.id "
                           "AND g.kind = ? AND g.value = ?)")
            params += [kind, value]
    if search:
        like = f"%{search.strip()}%"
        clauses.append("(t.title LIKE ? OR t.artist LIKE ?)")
        params += [like, like]
    return " AND ".join(clauses), params


def count_tracks(region=None, language=None, style=None, search=None) -> int:
    where, params = _filters(region, language, style, search)
    return int(db.query(f"SELECT COUNT(*) AS n FROM tracks t WHERE {where}", params)[0]["n"])


def find_tracks(region=None, language=None, style=None, search=None,
                limit: int = 40, offset: int = 0, order: str = "title") -> list:
    where, params = _filters(region, language, style, search)
    # LOWER(), not COLLATE NOCASE: the Postgres translator only rewrites
    # the unqualified form, and these columns carry the t. alias.
    order_sql = {"title": "LOWER(t.title) ASC, t.id",
                 "recent": "t.id DESC"}.get(order, "LOWER(t.title) ASC, t.id")
    return db.query(f"SELECT t.* FROM tracks t WHERE {where} "
                    f"ORDER BY {order_sql} LIMIT ? OFFSET ?", [*params, limit, offset])


def tag_counts(kind: str, region: str | None = None) -> dict[str, int]:
    """How many playable tracks carry each value of one tag kind, optionally
    only among the tracks of one state."""
    if kind not in _KINDS:
        raise ValueError(kind)
    within, params = "", [kind]
    if region:
        within = (" AND EXISTS (SELECT 1 FROM track_tags r WHERE r.track_id = t.id "
                  "AND r.kind = 'region' AND r.value = ?)")
        params.append(region)
    rows = db.query(
        "SELECT g.value AS value, COUNT(DISTINCT t.id) AS n FROM track_tags g "
        f"JOIN tracks t ON t.id = g.track_id WHERE g.kind = ? AND {PLAYABLE}{within} "
        "GROUP BY g.value", params)
    return {r["value"]: int(r["n"]) for r in rows}


def tags_for(track_ids: list[int]) -> dict[int, dict[str, list[str]]]:
    """Every tag of every given track, grouped by kind."""
    out: dict[int, dict[str, list[str]]] = {}
    ids = sorted(set(track_ids))
    if not ids:
        return out
    marks = ", ".join("?" * len(ids))
    for r in db.query(f"SELECT track_id, kind, value FROM track_tags "
                      f"WHERE track_id IN ({marks}) ORDER BY kind, value", ids):
        out.setdefault(r["track_id"], {}).setdefault(r["kind"], []).append(r["value"])
    return out


# Offline downloads. A saved copy stays inside the app and is played only
# there, for the listener's own non-commercial use.
#   jamendo:   every track is under a Creative Commons licence, and every CC
#              licence allows a private non-commercial copy.
#   wikimedia, archive: the reviewed regional catalogue, CC or public domain;
#              a single recording can still be marked downloadable: false.
#   audius:    only where the artist turned downloads on (Audius API
#              is_downloadable, no download conditions), read per track into
#              data/audius_rights.json and stored in track_licenses.
DOWNLOADABLE_SOURCES = frozenset({"jamendo", "wikimedia", "archive"})
AUDIUS_RIGHTS_FILE = config.DATA_DIR / "audius_rights.json"
AUDIUS_META_KEY = "audius_rights_sha256"


def download_allowed(source: str | None, has_audio: bool, licence: dict | None = None) -> bool:
    if not has_audio:
        return False
    if source == "audius":
        return bool(licence and licence.get("downloadable"))
    if source not in DOWNLOADABLE_SOURCES:
        return False
    return bool((licence or {}).get("downloadable", 1))


def download_reason(source: str | None, has_audio: bool, licence: dict | None = None) -> str | None:
    """Why a song can't be downloaded, in plain words; None when it can."""
    if download_allowed(source, has_audio, licence):
        return None
    if not has_audio:
        return "This song isn't available to play"
    if source == "audius":
        return "The artist hasn't allowed downloads of this song"
    return "This song's licence doesn't allow downloads"


def load_audius_rights(path=None, force: bool = False) -> int:
    """Store each Audius track's download permission and licence (from the
    checked file). Re-applied only when the file changes. Returns rows set."""
    path = path or AUDIUS_RIGHTS_FILE
    if not path.exists():
        return 0
    raw = path.read_bytes()
    digest = hashlib.sha256(raw).hexdigest()
    db.execute(_META_SQL)
    if not force:
        rows = db.query("SELECT value FROM app_meta WHERE key = ?", (AUDIUS_META_KEY,))
        if rows and rows[0]["value"] == digest:
            return 0
    rights = json.loads(raw.decode("utf-8")).get("tracks", {})
    ids = {r["source_id"]: r["id"] for r in db.query("SELECT id, source_id FROM tracks WHERE source = 'audius'")}
    applied = 0
    conn = db.connect()
    try:
        for source_id, r in rights.items():
            track_id = ids.get(source_id)
            if track_id is None:
                continue
            licence = r.get("license") or "All rights reserved"
            link = f"https://audius.co{r['permalink']}" if r.get("permalink") else "https://audius.co"
            conn.execute("DELETE FROM track_licenses WHERE track_id = ?", (track_id,))
            conn.execute("INSERT INTO track_licenses (track_id, license, license_url, attribution_url, credit, "
                         "downloadable) VALUES (?, ?, ?, ?, ?, ?)",
                         (track_id, licence, None, link, None, 1 if r.get("downloadable") else 0))
            applied += 1
        conn.execute("DELETE FROM app_meta WHERE key = ?", (AUDIUS_META_KEY,))
        conn.execute("INSERT INTO app_meta (key, value) VALUES (?, ?)", (AUDIUS_META_KEY, digest))
        conn.commit()
    finally:
        conn.close()
    return applied


def licences_for(track_ids: list[int]) -> dict[int, dict]:
    ids = sorted(set(track_ids))
    if not ids:
        return {}
    marks = ", ".join("?" * len(ids))
    rows = db.query(f"SELECT * FROM track_licenses WHERE track_id IN ({marks})", ids)
    return {r["track_id"]: dict(r) for r in rows}


def region_label(code: str) -> str | None:
    for rows in ref.REGIONS.values():
        for r in rows:
            if r["code"] == code:
                return r["label"]
    return None


def language_label(code: str) -> str | None:
    return next((l["label"] for l in ref.LANGUAGES if l["code"] == code), None)


def style_label(key: str) -> str | None:
    return next((s["label"] for s in ref.REGIONAL_STYLES if s["key"] == key), None)


def matching_regions(term: str, country: str = "IN") -> list[dict]:
    """States whose name contains the search term."""
    q = term.strip().lower()
    if not q:
        return []
    return [r for r in ref.REGIONS.get(country, []) if q in r["label"].lower()
            or q == r["code"].lower()]


def sections_for(prefs: dict | None, per_section: int = 12) -> list[dict]:
    """"Regional for you": built only from what the listener told us.

    Home state first, then their languages (in their order), then their
    regional styles. A song appears in one section only, and a section
    with nothing real in it is left out rather than padded.
    """
    prefs = prefs or {}
    plan: list[tuple[str, str, str, dict]] = []
    if prefs.get("region_code"):
        name = region_label(prefs["region_code"]) or prefs["region_code"]
        plan.append((f"region:{prefs['region_code']}", f"From {name}",
                     "Recorded in your home state", {"region": prefs["region_code"]}))
    for code in (prefs.get("languages") or [])[:3]:
        if code in ("en", "zxx"):
            continue
        name = language_label(code) or code
        plan.append((f"language:{code}", f"In {name}", f"Because you listen in {name}",
                     {"language": code}))
    for key in (prefs.get("regional_styles") or [])[:3]:
        name = style_label(key) or key
        plan.append((f"style:{key}", f"{name} from across India",
                     f"Because you like {name.lower()} music", {"style": key}))

    used: set[int] = set()
    sections = []
    for key, title, why, filt in plan:
        rows = [r for r in find_tracks(**filt, limit=per_section + len(used), order="recent")
                if r["id"] not in used][:per_section]
        if not rows:
            continue
        used.update(r["id"] for r in rows)
        sections.append({"key": key, "title": title, "reason": why, "rows": rows})
    return sections
