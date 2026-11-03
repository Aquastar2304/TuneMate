"""Tier 1, end to end: a paragraph in, structured hobbies out.

This is what section 2 means by "T1 complete". Stages 2, 3 and 4 wired
together:

    text -> activity spans      (app/extract.py)
         -> time windows        (app/temporal.py)
         -> mood labels         (app/mood.py)

Phase 7 wraps exactly this behind `POST /hobbies/analyze`. Nothing here
touches the database: section 3 keeps analysis and persistence apart so a
wrong extraction never reaches storage, and every correction the user
makes on the review screen becomes labelled data.
"""

from __future__ import annotations

import functools
from dataclasses import dataclass

from .extract import SIMILARITY_THRESHOLD, ActivityExtractor
from .mood import MOOD_THRESHOLD, MoodMapper
from .temporal import TemporalNormaliser


@dataclass
class Hobby:
    """One structured hobby, ready for the review screen."""

    activity: str
    mood: str
    confidence: float
    days: str = "DAILY"
    start_time: str = ""
    end_time: str = ""
    time_expression: str = ""
    source: str = "gazetteer"
    sentence: str = ""

    @property
    def has_window(self) -> bool:
        return bool(self.start_time and self.end_time)

    def as_dict(self) -> dict:
        return {
            "activity": self.activity,
            "mood": self.mood,
            "confidence": round(self.confidence, 3),
            "days": self.days,
            "start_time": self.start_time,
            "end_time": self.end_time,
            "time_expression": self.time_expression,
            "source": self.source,
            "sentence": self.sentence,
        }


class Pipeline:
    def __init__(self, extraction_threshold: float = SIMILARITY_THRESHOLD,
                 mood_threshold: float = MOOD_THRESHOLD) -> None:
        self.extractor = ActivityExtractor(threshold=extraction_threshold)
        self.temporal = TemporalNormaliser(nlp=self.extractor.nlp)
        # Share the loaded SBERT: two copies cost 80 MB and 3 seconds for
        # no benefit.
        self.mood = MoodMapper(threshold=mood_threshold,
                               sbert=self.extractor._sbert)

    def analyze(self, text: str) -> list[Hobby]:
        hobbies: list[Hobby] = []

        for found in self.extractor.extract(text):
            verdict = self.mood.classify(found.span)
            window = self.temporal.find(found.sentence, anchor=found.span)

            hobbies.append(Hobby(
                activity=found.span,
                mood=verdict.mood,
                confidence=verdict.confidence,
                days=window.days_label if window else "DAILY",
                start_time=window.start if window else "",
                end_time=window.end if window else "",
                time_expression=window.expression if window else "",
                source=found.source,
                sentence=found.sentence,
            ))

        return hobbies


@functools.lru_cache(maxsize=2)
def get_pipeline(extraction_threshold: float = SIMILARITY_THRESHOLD,
                 mood_threshold: float = MOOD_THRESHOLD) -> Pipeline:
    """Cached: phase 7 builds this once in the FastAPI lifespan handler."""
    return Pipeline(extraction_threshold=extraction_threshold,
                    mood_threshold=mood_threshold)
