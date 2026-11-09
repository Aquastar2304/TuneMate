"""Content-based recommendation over the six audio features.

Section 5. Each mood is a point in 6-dimensional feature space, each song
is a point, and recommendation is a nearest-neighbour query:

    score(s) = 1 - ||t - v|| / sqrt(6)

Dividing by sqrt(6) - the longest possible distance inside a unit cube in
six dimensions - bounds the score to 0-1.

The pipeline, in order:

1. Drop genres that do not suit the mood. Jogging excludes ambient and
   sleep; focus excludes metal and hardcore.
2. Score every remaining track, vectorised. One broadcast subtraction and
   a norm along axis 1 handles the whole catalogue in milliseconds; a
   Python loop over 100k tracks would not.
3. Take the top `pool`, shuffle within it, and return `limit`, so the same
   playlist does not come back in the same order every session.
4. Cap each artist at `per_artist`. This matters more than it looks -
   nearest-neighbour ranking on a feature vector returns the same artist
   over and over, because one artist's catalogue clusters tightly.
"""

from __future__ import annotations

import functools
import random
from dataclasses import dataclass

import numpy as np

from . import db

MESSAGE = (
    "The music catalogue is empty, so no playlist can be built yet. "
    "Seed it with scripts/ingest_tracks.py."
)


class EmptyCatalogue(RuntimeError):
    """Raised when the tracks table has no rows.

    This must stay an ordinary Exception. It used to be a SystemExit, which
    inherits from BaseException, so Starlette's ServerErrorMiddleware never
    caught it: uvicorn returned a bare plain-text 500 from outside the ASGI
    app, CORSMiddleware never saw that response, and the browser reported a
    missing Access-Control-Allow-Origin header instead of the real fault.

    It deliberately does not subclass ApiError: that lives in security.py,
    which imports bcrypt, and the offline evaluation scripts import this
    module without needing it. app.main maps it to the same error shape.
    """

    code = "CATALOGUE_EMPTY"
    message = MESSAGE
    status = 503

    def __init__(self) -> None:
        super().__init__(MESSAGE)


FEATURE_DIMENSIONS = len(db.FEATURE_COLUMNS)
MAX_DISTANCE = float(np.sqrt(FEATURE_DIMENSIONS))

DEFAULT_LIMIT = 30
DEFAULT_POOL = 200
DEFAULT_PER_ARTIST = 3

# Feedback rule, section 5.
LEARNING_RATE = 0.05
SKIP_SECONDS = 15
EVENT_WEIGHT = {"like": 1.0, "complete": 1.0, "dislike": -1.0, "skip": -0.5}

# Spoken word and novelty: never background music for anything.
ALWAYS_EXCLUDE = {"comedy", "kids", "children", "disney", "show-tunes"}

GENRE_EXCLUSIONS: dict[str, set[str]] = {
    "energetic": ALWAYS_EXCLUDE | {
        "ambient", "sleep", "new-age", "chill", "study", "classical",
        "piano", "opera", "sad", "romance",
    },
    "focus": ALWAYS_EXCLUDE | {
        "metal", "hardcore", "heavy-metal", "death-metal", "black-metal",
        "metalcore", "grindcore", "hardstyle", "punk", "punk-rock", "emo",
        "party", "club", "dancehall", "opera",
    },
    "calm": ALWAYS_EXCLUDE | {
        "metal", "hardcore", "heavy-metal", "death-metal", "black-metal",
        "metalcore", "grindcore", "hardstyle", "punk", "punk-rock",
        "dubstep", "drum-and-bass", "techno", "trance", "club", "party",
        "edm", "industrial",
    },
    "calm-creative": ALWAYS_EXCLUDE | {
        "metal", "hardcore", "heavy-metal", "death-metal", "black-metal",
        "metalcore", "grindcore", "hardstyle", "dubstep", "club", "party",
    },
    "uplifting": ALWAYS_EXCLUDE | {
        "sleep", "ambient", "sad", "goth", "death-metal", "black-metal",
        "grindcore", "industrial",
    },
    "melancholic": ALWAYS_EXCLUDE | {
        "party", "club", "happy", "edm", "hardstyle", "dance", "reggaeton",
    },
    "neutral": set(ALWAYS_EXCLUDE),
}


@dataclass
class Track:
    id: int
    title: str
    artist: str
    genre: str | None
    duration_ms: int | None
    audio_url: str | None
    cover_url: str | None
    score: float = 0.0

    def as_dict(self) -> dict:
        return {
            "id": self.id,
            "title": self.title,
            "artist": self.artist,
            "genre": self.genre,
            "duration_ms": self.duration_ms,
            "audio_url": self.audio_url,
            "cover_url": self.cover_url,
            "score": round(self.score, 4),
        }


def update_target_vector(target: list[float], track: list[float],
                         event: str, position_ms: int | None = None,
                         alpha: float = LEARNING_RATE) -> list[float]:
    """Shift a hobby's target vector toward or away from a track.

        t_new = t_old + alpha * w * (v_track - t_old)

    `w` is +1 for a like or a full play and -0.5 for a skip inside 15
    seconds; a skip later than that says little and is ignored. Every
    dimension is clamped to 0-1 afterwards, or the vector drifts out of
    range after enough feedback.
    """
    weight = EVENT_WEIGHT.get(event)
    if weight is None:
        raise ValueError(f"unknown feedback event: {event!r}")

    if event == "skip":
        if position_ms is None or position_ms > SKIP_SECONDS * 1000:
            return list(target)     # a late skip is not a judgement

    current = np.asarray(target, dtype=float)
    vector = np.asarray(track, dtype=float)
    moved = current + alpha * weight * (vector - current)
    return [float(x) for x in np.clip(moved, 0.0, 1.0)]


class Recommender:
    def __init__(self, rows=None) -> None:
        rows = db.catalogue() if rows is None else rows
        if not rows:
            raise EmptyCatalogue()

        self.ids = np.array([r["id"] for r in rows], dtype=np.int64)
        self.artists = np.array([r["artist"] for r in rows], dtype=object)
        self.playable = np.array([bool(r["audio_url"]) for r in rows], dtype=bool)
        self.genres = np.array(
            [(r["genre"] or "").lower() for r in rows], dtype=object)
        self.matrix = np.array(
            [[r[c] for c in db.FEATURE_COLUMNS] for r in rows], dtype=np.float32)
        self._meta = {r["id"]: r for r in rows}

    def __len__(self) -> int:
        return len(self.ids)

    # ------------------------------------------------------------ scoring
    def scores_for(self, target) -> np.ndarray:
        """Score every track at once. Bounded to 0-1 by sqrt(6)."""
        vector = np.asarray(target, dtype=np.float32)
        if vector.shape != (FEATURE_DIMENSIONS,):
            raise ValueError(
                f"target must have {FEATURE_DIMENSIONS} features, "
                f"got {vector.shape}")
        distances = np.linalg.norm(self.matrix - vector, axis=1)
        return 1.0 - distances / MAX_DISTANCE

    def _allowed(self, mood: str | None) -> np.ndarray:
        excluded = GENRE_EXCLUSIONS.get(mood or "", ALWAYS_EXCLUDE)
        if not excluded:
            return np.ones(len(self.ids), dtype=bool)
        return np.array([g not in excluded for g in self.genres], dtype=bool)

    # ---------------------------------------------------------- the query
    def recommend(self, mood: str | None = None, target=None,
                  limit: int = DEFAULT_LIMIT, pool: int = DEFAULT_POOL,
                  per_artist: int = DEFAULT_PER_ARTIST,
                  seed: int | None = None,
                  apply_genre_filter: bool = True,
                  require_audio: bool = True) -> list[Track]:
        """`limit` tracks for a mood, diverse by artist.

        `require_audio` keeps only tracks that can actually be streamed.
        The feature catalogue carries no audio of its own - the Jamendo
        bridge supplies that - so without this a playlist scores well and
        plays nothing.
        """
        if target is None:
            if mood is None:
                raise ValueError("pass a mood or an explicit target vector")
            target = db.mood_vector(mood)
            if target is None:
                raise ValueError(f"no mood profile named {mood!r}")

        scores = self.scores_for(target)

        mask = (self._allowed(mood) if apply_genre_filter
                else np.ones(len(self.ids), dtype=bool))
        if require_audio and (mask & self.playable).any():
            mask = mask & self.playable
        elif require_audio and self.playable.any():
            # The genre filter and the audio filter disagree. Audio wins:
            # a slightly off-genre track that plays beats a perfect one
            # that is silent.
            mask = self.playable
        if not mask.any():                 # nothing survived either filter
            mask = np.ones(len(self.ids), dtype=bool)

        candidates = np.flatnonzero(mask)
        # argpartition beats a full sort: only the top `pool` need ordering.
        take = min(pool, candidates.size)
        best = candidates[np.argpartition(-scores[candidates], take - 1)[:take]]
        best = best[np.argsort(-scores[best])]

        order = list(best)
        random.Random(seed).shuffle(order)

        chosen: list[Track] = []
        seen: dict[str, int] = {}
        for index in order:
            artist = self.artists[index]
            if seen.get(artist, 0) >= per_artist:
                continue
            seen[artist] = seen.get(artist, 0) + 1
            chosen.append(self._track(index, float(scores[index])))
            if len(chosen) == limit:
                break

        # A tiny catalogue can run out before `limit` once the cap bites;
        # returning fewer is better than repeating an artist.
        return chosen

    def _track(self, index: int, score: float) -> Track:
        row = self._meta[int(self.ids[index])]
        return Track(
            id=row["id"], title=row["title"], artist=row["artist"],
            genre=row["genre"], duration_ms=row["duration_ms"],
            audio_url=row["audio_url"], cover_url=row["cover_url"],
            score=score,
        )

    # ---------------------------------------------------------- reporting
    def features_of(self, track_id: int) -> list[float]:
        row = self._meta[track_id]
        return [row[c] for c in db.FEATURE_COLUMNS]

    def intra_list_diversity(self, tracks: list[Track]) -> float:
        """Mean pairwise distance inside a playlist (section 13).

        Guards against thirty near-identical songs.
        """
        if len(tracks) < 2:
            return 0.0
        vectors = np.array([self.features_of(t.id) for t in tracks])
        differences = vectors[:, None, :] - vectors[None, :, :]
        distances = np.linalg.norm(differences, axis=2)
        upper = np.triu_indices(len(tracks), k=1)
        return float(distances[upper].mean())


@functools.lru_cache(maxsize=1)
def get_recommender() -> Recommender:
    """Cached: phase 7 builds this once at FastAPI startup."""
    return Recommender()
