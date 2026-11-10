"""Audius: a second source of full-length, freely streamable tracks.

Audius is an open music platform whose public API lets any app stream
its tracks, with an app_name for attribution. It complements Jamendo with
more current independent music. Like Jamendo it publishes no audio
features, so each track borrows the six-number feature vector of its
nearest catalogue track by genre and duration (the bridge in jamendo.py),
except tempo: Audius reports a real BPM, so that one is measured.

Only tracks anyone may stream are taken: not gated behind a purchase or a
follow, not podcasts or spoken word, and between one and fifteen minutes,
which keeps out hour-long DJ mixes.
"""

from __future__ import annotations

import html

from .jamendo import FeatureIndex

API = "https://api.audius.co/v1"
APP_NAME = "TuneMate"

MIN_SECONDS = 60
MAX_SECONDS = 15 * 60

# Audius genre -> catalogue genre. Keys are lower-cased with spaces and
# slashes removed. Anything unlisted keeps its own (lower-cased) name.
GENRE_MAP: dict[str, str] = {
    "electronic": "electronic", "hip-hoprap": "hip-hop", "r&bsoul": "r-n-b",
    "lo-fi": "chill", "deephouse": "house", "drum&bass": "drum-and-bass",
    "trap": "hip-hop", "dubstep": "dubstep", "techno": "techno", "house": "house",
    "trance": "trance", "ambient": "ambient", "classical": "classical",
    "jazz": "jazz", "folk": "folk", "acoustic": "folk", "country": "country",
    "world": "world-music", "reggae": "reggae", "latin": "latin", "metal": "metal",
    "punk": "rock", "rock": "rock", "alternative": "indie", "pop": "pop",
    "funk": "funk", "blues": "blues", "soundtrack": "filmscore",
    "experimental": "electronic", "downtempo": "chill", "vaporwave": "chill",
    "hyperpop": "electropop", "moombahton": "dance", "jerseyclub": "dance",
    "dancehall": "dancehall", "devotional": "gospel", "kids": "pop",
}

# Not music, or not what a hobby playlist is for.
EXCLUDED = {"podcasts", "audiobooks", "spokenword", "comedy"}

# The Audius genres asked for when building the catalogue.
FETCH_GENRES = [
    "Electronic", "Hip-Hop/Rap", "Pop", "Rock", "Alternative", "Lo-Fi",
    "R&B/Soul", "Ambient", "Classical", "Jazz", "Folk", "Acoustic", "House",
    "Deep House", "Techno", "Trance", "Drum & Bass", "Dubstep", "Trap",
    "Latin", "Reggae", "Funk", "Soundtrack", "World", "Country", "Metal",
    "Experimental", "Downtempo", "Blues", "Devotional",
]


def _key(genre: str | None) -> str:
    return (genre or "").strip().lower().replace(" ", "").replace("/", "")


def catalogue_genre(genre: str | None) -> str | None:
    key = _key(genre)
    if not key:
        return None
    return GENRE_MAP.get(key, (genre or "").strip().lower())


def stream_url(track_id: str) -> str:
    """The API gateway resolves this to a working node at play time, so the
    stored address does not depend on any single Audius server."""
    return f"{API}/tracks/{track_id}/stream?app_name={APP_NAME}"


def usable(track: dict) -> bool:
    """Free to stream, real music, and a sensible length."""
    if not track.get("id") or not track.get("title"):
        return False
    if track.get("is_streamable") is False or track.get("is_stream_gated"):
        return False
    if track.get("is_available") is False or track.get("is_delete"):
        return False
    if _key(track.get("genre")) in EXCLUDED:
        return False
    seconds = track.get("duration") or 0
    return MIN_SECONDS <= seconds <= MAX_SECONDS


def to_track_row(track: dict, index: FeatureIndex) -> dict | None:
    """One Audius API track as a `tracks` row, or None if unusable."""
    if not usable(track):
        return None
    artist = ((track.get("user") or {}).get("name") or "").strip()
    if not artist:
        return None

    duration_ms = int(track["duration"]) * 1000
    genre = catalogue_genre(track.get("genre"))
    features, matched = index.nearest([genre] if genre else [], duration_ms)
    features = list(features)

    bpm = track.get("bpm")
    if isinstance(bpm, (int, float)) and 40 <= bpm <= 250:
        features[0] = round(min(bpm / 250.0, 1.0), 4)     # tempo_n, measured

    artwork = track.get("artwork") or {}
    return {
        "source": "audius",
        "source_id": str(track["id"]),
        "title": html.unescape(track["title"].strip()),
        "artist": html.unescape(artist),
        "genre": matched if matched != "any" else genre,
        "duration_ms": duration_ms,
        "tempo_n": features[0], "energy": features[1], "valence": features[2],
        "danceability": features[3], "acousticness": features[4],
        "instrumentalness": features[5],
        "audio_url": stream_url(str(track["id"])),
        "cover_url": artwork.get("480x480") or artwork.get("1000x1000")
                     or artwork.get("150x150"),
    }
