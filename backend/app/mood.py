"""Stage 4: decide which mood an activity calls for.

Two routes, cheapest first:

1. **The gazetteer.** A listed hobby already carries its mood, so no
   embedding is needed. This is most of the traffic and it is exact.
2. **SBERT cosine against descriptor sentences.** For anything unlisted,
   embed the activity and compare it with one descriptor per mood. Below
   `threshold` the answer is `neutral` rather than a confident guess -
   a wrong confident mood is worse than an honest shrug, because the
   recommender will happily build a whole playlist on it.

The descriptors are the tuning knob. Section 2 is explicit: if a hobby
gets the wrong mood, rewrite its descriptor sentence before touching any
other parameter - the wording moves accuracy more than any threshold.
"""

from __future__ import annotations

import functools
from dataclasses import dataclass

from . import gazetteer

SBERT_MODEL = "all-MiniLM-L6-v2"

# Tuned jointly with the extraction threshold on the tuning split only
# (scripts/tune_thresholds.py).
#
# This knob is inert on the current evaluation set: from 0.20 to 0.80 the
# accuracy does not move at all, because the gazetteer answers almost every
# span and the SBERT route - the only path this threshold gates - fires on
# a handful of rows. It will start to matter as users type hobbies the
# gazetteer has never seen, which is exactly what it is there for. Kept at
# a deliberately low value so an unlisted hobby gets a real mood rather
# than being written off as neutral.
MOOD_THRESHOLD = 0.30

# One sentence per mood. Written to describe the *activity*, not the music,
# because what gets embedded on the other side is an activity span.
DESCRIPTORS: dict[str, str] = {
    "energetic": (
        "intense physical effort and sport, such as running, the gym, "
        "cycling, swimming, football or competitive gaming"
    ),
    "focus": (
        "concentrated mental work that needs quiet attention, such as "
        "studying, revision, coursework, programming or debugging"
    ),
    "calm": (
        "restful low-effort activity done to unwind, such as reading, "
        "meditation, yoga, journaling, walking or watching a film"
    ),
    "calm-creative": (
        "unhurried creative work where something is made by hand, such as "
        "painting, drawing, photography, writing or crafts"
    ),
    "uplifting": (
        "cheerful everyday activity done with or for other people, such as "
        "cooking, chores, commuting, visiting family or meeting friends"
    ),
    "melancholic": (
        "quiet sad reflection, looking back on things with a heavy mood"
    ),
    "neutral": (
        "an ordinary activity with no particular energy or feeling to it"
    ),
}

# `neutral` is the fallback, never a positive prediction - leaving it in the
# comparison lets it win by being vague.
RANKED_MOODS = [m for m in DESCRIPTORS if m != "neutral"]


@dataclass
class MoodResult:
    mood: str
    confidence: float
    source: str               # "gazetteer" | "sbert" | "low-confidence"

    def as_dict(self) -> dict:
        return {
            "mood": self.mood,
            "confidence": round(self.confidence, 3),
            "mood_source": self.source,
        }


class MoodMapper:
    def __init__(self, threshold: float = MOOD_THRESHOLD, sbert=None) -> None:
        self.threshold = threshold
        self._sbert = sbert
        self._embeddings = None

    # --------------------------------------------------------- embeddings
    @property
    def sbert(self):
        if self._sbert is None:
            from sentence_transformers import SentenceTransformer
            self._sbert = SentenceTransformer(SBERT_MODEL)
        return self._sbert

    @property
    def embeddings(self):
        """Descriptor embeddings, computed once and kept in memory."""
        if self._embeddings is None:
            self._embeddings = self.sbert.encode(
                [DESCRIPTORS[m] for m in RANKED_MOODS],
                convert_to_tensor=True, show_progress_bar=False,
            )
        return self._embeddings

    # ------------------------------------------------------------- lookup
    def scores(self, activity: str) -> dict[str, float]:
        """Cosine similarity against every ranked mood descriptor."""
        from sentence_transformers import util

        embedding = self.sbert.encode(activity, convert_to_tensor=True,
                                      show_progress_bar=False)
        similarities = util.cos_sim(embedding, self.embeddings)[0]
        return {mood: float(similarities[i])
                for i, mood in enumerate(RANKED_MOODS)}

    def classify(self, activity: str) -> MoodResult:
        """Mood for one activity span."""
        listed = gazetteer.mood_for(activity)
        if listed is not None:
            return MoodResult(listed, 1.0, "gazetteer")

        # The head word often is listed even when the whole span is not:
        # "cook spicy noodles" -> "cook".
        for word in activity.lower().split():
            listed = gazetteer.mood_for(word)
            if listed is not None:
                return MoodResult(listed, 0.9, "gazetteer")

        ranked = self.scores(activity)
        best = max(ranked, key=ranked.get)
        confidence = ranked[best]
        if confidence < self.threshold:
            # Honest shrug. The recommender falls back to the neutral
            # profile instead of committing to a wrong vector.
            return MoodResult("neutral", confidence, "low-confidence")
        return MoodResult(best, confidence, "sbert")


@functools.lru_cache(maxsize=4)
def get_mapper(threshold: float = MOOD_THRESHOLD) -> MoodMapper:
    return MoodMapper(threshold=threshold)
