"""The Jamendo bridge: Creative Commons audio, catalogue audio features.

Section 7 states the problem plainly - the dataset with good audio
features is not the dataset you can legally stream - and the fix:

    for each Jamendo track you ingest, find its nearest catalogue track by
    genre and duration, and copy that track's feature vector.

Cruder than computing features with librosa, but it takes an afternoon
rather than a week, and the recommendation logic being marked is identical
either way. The report should say which route was taken and why.

Everything here is a pure function over rows, so the matching is testable
without touching the network. scripts/ingest_jamendo.py does the I/O.
"""

from __future__ import annotations

import html
from dataclasses import dataclass

from . import db

# Jamendo's tags against the catalogue's genre names. Only the ones that
# actually differ; an exact match needs no entry.
GENRE_ALIASES: dict[str, str] = {
    "hiphop": "hip-hop",
    "rap": "hip-hop",
    "songwriter": "singer-songwriter",
    "world": "world-music",
    "soundtrack": "pop-film",
    "electro": "electronic",
    "electronica": "electronic",
    "dance": "dance",
    "lounge": "chill",
    "easylistening": "chill",
    "relaxation": "ambient",
    "newage": "new-age",
    "hardrock": "hard-rock",
    "poprock": "power-pop",
    "rocknroll": "rock-n-roll",
    "drumnbass": "drum-and-bass",
    "dnb": "drum-and-bass",
    "trip-hop": "trip-hop",
    "triphop": "trip-hop",
    "rnb": "r-n-b",
    "classicrock": "rock",
    "orchestral": "classical",
    "piano": "piano",
    "experimental": "idm",
    "chillout": "chill",
    "metalcore": "metalcore",
}


def normalise_genres(tags: list[str] | None) -> list[str]:
    """Jamendo tags mapped onto catalogue genre names, in tag order."""
    out: list[str] = []
    for tag in tags or []:
        key = tag.strip().lower().replace(" ", "").replace("_", "")
        name = GENRE_ALIASES.get(key, tag.strip().lower())
        if name not in out:
            out.append(name)
    return out


@dataclass
class FeatureIndex:
    """Catalogue features grouped by genre, for nearest-duration lookup."""

    by_genre: dict[str, list[tuple[int, list[float]]]]
    everything: list[tuple[int, list[float]]]

    @property
    def genres(self) -> set[str]:
        return set(self.by_genre)

    def nearest(self, genres: list[str],
                duration_ms: int | None) -> tuple[list[float], str]:
        """Features of the closest track, and which genre matched.

        The first Jamendo tag that the catalogue also knows picks the pool;
        duration then picks the row. With no shared genre the whole
        catalogue is the pool, and the match is reported as `any`.
        """
        pool, matched = self.everything, "any"
        for genre in genres:
            if genre in self.by_genre:
                pool, matched = self.by_genre[genre], genre
                break
        if not pool:
            pool, matched = self.everything, "any"

        if duration_ms is None:
            return list(pool[len(pool) // 2][1]), matched
        closest = min(pool, key=lambda entry: abs(entry[0] - duration_ms))
        return list(closest[1]), matched


def build_index(rows=None) -> FeatureIndex:
    """Index the feature-bearing catalogue rows. Jamendo rows are skipped:
    bridging from a bridged row would copy a copy."""
    rows = db.catalogue() if rows is None else rows
    by_genre: dict[str, list[tuple[int, list[float]]]] = {}
    everything: list[tuple[int, list[float]]] = []

    for row in rows:
        if (row["source"] if "source" in row.keys() else "kaggle") == "jamendo":
            continue
        features = [row[c] for c in db.FEATURE_COLUMNS]
        entry = (row["duration_ms"] or 0, features)
        everything.append(entry)
        genre = (row["genre"] or "").lower()
        if genre:
            by_genre.setdefault(genre, []).append(entry)

    if not everything:
        raise SystemExit(
            "no feature-bearing tracks to bridge from - "
            "run scripts/ingest_tracks.py first")
    return FeatureIndex(by_genre=by_genre, everything=everything)


def to_track_row(track: dict, index: FeatureIndex) -> dict | None:
    """One Jamendo API result as a `tracks` row, or None if unusable."""
    audio = (track.get("audio") or "").strip()
    # Jamendo HTML-escapes its text, so a band called "Axl & Arth" arrives
    # as "Axl &amp; Arth" and would render with the entity showing.
    title = html.unescape((track.get("name") or "").strip())
    artist = html.unescape((track.get("artist_name") or "").strip())
    if not (audio and title and artist):
        return None

    seconds = track.get("duration")
    duration_ms = int(seconds) * 1000 if seconds else None

    genres = normalise_genres(
        ((track.get("musicinfo") or {}).get("tags") or {}).get("genres"))
    features, matched = index.nearest(genres, duration_ms)

    return {
        "source": "jamendo",
        "source_id": str(track.get("id")),
        "title": title,
        "artist": artist,
        # The genre stored is the catalogue's name, not Jamendo's tag, so
        # the recommender's per-mood genre filters keep working.
        "genre": matched if matched != "any" else (genres[0] if genres else None),
        "duration_ms": duration_ms,
        **dict(zip(db.FEATURE_COLUMNS, features)),
        "audio_url": audio,
        "cover_url": (track.get("image") or track.get("album_image") or "").strip()
        or None,
    }
