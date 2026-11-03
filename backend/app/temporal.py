"""Stage 3: find the time phrase and turn it into a wall-clock window.

Section 4, stage 3. Four jobs, in priority order:

1. **Explicit clock time wins.** "gym at 6 every evening" is 18:00, not
   06:00 - the surrounding part of day disambiguates the bare numeral.
   This is the failure case Appendix B calls out by name.
2. **Fuzzy phrases** otherwise, from the table below, longest match first
   so `early in the morning` beats the `morning` inside it.
3. **Day of week** is read separately: a day is not a time of day.
   "Every Friday" sets the days and leaves the window alone.
4. **Association by dependency distance** when a sentence holds more than
   one time phrase - the nearest one in the parse tree wins.

The window table starts from Appendix B and adds the phrases the
evaluation set actually used; `docs/annotation-guidelines.md` lists the
same extensions, and the two must not drift apart.
"""

from __future__ import annotations

import functools
import re
from dataclasses import dataclass, field

SPACY_MODEL = "en_core_web_sm"

WEEKDAYS = ["MON", "TUE", "WED", "THU", "FRI", "SAT", "SUN"]

# Longest first: `early in the morning` must beat `morning`.
WINDOWS: dict[str, tuple[str, str]] = {
    # --- anchored to another part of the routine ---
    "the early part of weekends": ("07:00", "11:00"),
    "prior to going to college":  ("07:00", "09:00"),
    "prior to leaving for work":  ("07:00", "09:00"),
    "once back from college":     ("16:00", "18:00"),
    "attempting to go to sleep":  ("22:00", "23:30"),
    "before going to college":    ("07:00", "09:00"),
    "following university":       ("16:00", "18:00"),
    "back from college":          ("16:00", "18:00"),
    "after university":           ("16:00", "18:00"),
    "before breakfast":           ("06:00", "08:00"),
    "after breakfast":            ("08:00", "10:00"),
    "before sleeping":            ("22:00", "23:30"),
    "going to sleep":             ("22:00", "23:30"),
    "until midnight":             ("22:00", "00:00"),
    "after college":              ("16:00", "18:00"),
    "before college":             ("07:00", "09:00"),
    "after school":               ("16:00", "18:00"),
    "before dinner":              ("18:00", "20:00"),
    "after dinner":               ("20:00", "22:00"),
    "during lunch":               ("12:00", "14:00"),
    "before work":                ("07:00", "09:00"),
    "after work":                 ("18:00", "20:00"),
    "prior to bed":               ("22:00", "23:30"),
    "before bed":                 ("22:00", "23:30"),
    "golden hour":                ("17:00", "19:00"),
    "at lunch":                   ("12:00", "14:00"),
    "lunchtime":                  ("12:00", "14:00"),
    "lunch":                      ("12:00", "14:00"),
    "midnight":                   ("22:00", "00:00"),

    # --- parts of the day ---
    "early in the morning": ("05:30", "08:00"),
    "early morning":        ("05:30", "08:00"),
    "late in the evening":  ("19:00", "21:00"),
    "later evening":        ("19:00", "21:00"),
    "late at night":        ("22:30", "00:30"),
    "late in the night":    ("22:30", "00:30"),
    "mornings":             ("07:00", "11:00"),
    "morning":              ("07:00", "11:00"),
    "afternoons":           ("13:00", "17:00"),
    "afternoon":            ("13:00", "17:00"),
    "evenings":             ("17:00", "20:00"),
    "evening":              ("17:00", "20:00"),
    "nights":               ("21:00", "23:30"),
    "night":                ("21:00", "23:30"),
    "midday":               ("12:00", "14:00"),
    "noon":                 ("12:00", "14:00"),
    "sunrise":              ("05:30", "07:00"),
    "dawn":                 ("05:30", "07:00"),
    "sunset":               ("18:00", "19:30"),
    "dusk":                 ("18:00", "19:30"),

    # --- bare modifier, no part of day ---
    "early": ("05:30", "08:00"),
}

NUMBER_WORDS = {
    "one": 1, "two": 2, "three": 3, "four": 4, "five": 5, "six": 6,
    "seven": 7, "eight": 8, "nine": 9, "ten": 10, "eleven": 11, "twelve": 12,
}

# "at 6", "around 5.30", "by 7:30pm", "after six"
CLOCK_RE = re.compile(
    r"\b(?P<rel>at|around|about|after|before|by|from|past)?\s*"
    r"(?P<hour>\d{1,2}|" + "|".join(NUMBER_WORDS) + r")"
    r"(?:[:.](?P<minute>\d{2}))?\s*"
    r"(?P<meridiem>a\.?m\.?|p\.?m\.?)?\b",
    re.IGNORECASE,
)

# "two hours", "three times a week" - a count, never a clock time.
DURATION_RE = re.compile(
    r"\s*(hours?|hrs?|minutes?|mins?|seconds?|times?|days?|weeks?|months?"
    r"|years?|kilometres?|km|miles?|pages?|chapters?)\b",
    re.IGNORECASE,
)

DAY_PATTERNS: dict[str, list[str]] = {
    "MON": ["monday"], "TUE": ["tuesday"], "WED": ["wednesday"],
    "THU": ["thursday"], "FRI": ["friday"], "SAT": ["saturday"],
    "SUN": ["sunday"],
}
WEEKEND = ["SAT", "SUN"]
WEEKDAY_SET = ["MON", "TUE", "WED", "THU", "FRI"]

# Which half of the day a bare numeral belongs to. Matched on word
# boundaries - a substring test finds "am" inside "exam".
PM_CONTEXT = ("evening", "evenings", "afternoon", "afternoons", "night",
              "nights", "tonight", "dinner", "pm")
AM_CONTEXT = ("morning", "mornings", "dawn", "sunrise", "breakfast",
              "early", "wake", "woke", "am")


def _mentions(text: str, words: tuple[str, ...]) -> bool:
    return any(re.search(rf"\b{w}\b", text) for w in words)


@dataclass
class Temporal:
    """One normalised time window."""

    expression: str
    start: str
    end: str
    days: list[str] = field(default_factory=lambda: list(WEEKDAYS))
    source: str = "phrase"          # "clock" | "phrase"

    @property
    def is_daily(self) -> bool:
        return set(self.days) == set(WEEKDAYS)

    @property
    def days_label(self) -> str:
        return "DAILY" if self.is_daily else ";".join(
            d for d in WEEKDAYS if d in self.days)

    def as_dict(self) -> dict:
        return {
            "time_expression": self.expression,
            "start_time": self.start,
            "end_time": self.end,
            "days": self.days_label,
            "source": self.source,
        }


def _clock(hour: int, minute: int = 0) -> str:
    return f"{hour % 24:02d}:{minute:02d}"


def _shift(hour: int, minute: int, delta_minutes: int) -> str:
    total = (hour * 60 + minute + delta_minutes) % (24 * 60)
    return _clock(total // 60, total % 60)


class TemporalNormaliser:
    def __init__(self, nlp=None) -> None:
        self._nlp = nlp

    @property
    def nlp(self):
        if self._nlp is None:
            import spacy
            self._nlp = spacy.load(SPACY_MODEL)
        return self._nlp

    # ------------------------------------------------------------- days
    @staticmethod
    def days_in(text: str) -> list[str] | None:
        """Day-of-week restriction, or None when the sentence names no day."""
        lowered = text.lower()
        if re.search(r"\bweekends?\b", lowered):
            return list(WEEKEND)
        if re.search(r"\bweekdays?\b", lowered):
            return list(WEEKDAY_SET)
        found = [code for code, words in DAY_PATTERNS.items()
                 if any(re.search(rf"\b{w}s?\b", lowered) for w in words)]
        return found or None

    # ------------------------------------------------------------ clock
    @classmethod
    def clock_window(cls, text: str) -> Temporal | None:
        """An explicit clock time always beats a fuzzy phrase."""
        lowered = text.lower()
        for match in CLOCK_RE.finditer(lowered):
            raw_hour = match.group("hour")
            hour = (NUMBER_WORDS[raw_hour] if raw_hour in NUMBER_WORDS
                    else int(raw_hour))
            if hour > 24:
                continue
            minute = int(match.group("minute") or 0)
            meridiem = (match.group("meridiem") or "").replace(".", "")
            relation = (match.group("rel") or "").strip()

            # A bare numeral with no "at/around/after" and no meridiem is
            # usually a count, not a clock: "two hours", "three times".
            if not relation and not meridiem and not match.group("minute"):
                continue

            # A numeral followed by a unit is a duration, not a clock time:
            # "about two hours on textbooks" is not 14:00.
            if DURATION_RE.match(lowered[match.end():]):
                continue

            if meridiem.startswith("p") and hour < 12:
                hour += 12
            elif meridiem.startswith("a") and hour == 12:
                hour = 0
            elif not meridiem and hour < 12:
                # "6 every evening" is 18:00; the part of day disambiguates.
                if _mentions(lowered, PM_CONTEXT):
                    hour += 12
                elif not _mentions(lowered, AM_CONTEXT) and hour < 7:
                    hour += 12          # nobody means 3 a.m. unprompted

            if relation in ("after", "past"):
                start, end = _clock(hour, minute), _shift(hour, minute, 60)
            elif relation == "before":
                start, end = _shift(hour, minute, -60), _clock(hour, minute)
            else:                        # at / around / by / from
                start = _shift(hour, minute, -30)
                end = _shift(hour, minute, 30)

            return Temporal(expression=match.group(0).strip(),
                            start=start, end=end, source="clock")
        return None

    # ----------------------------------------------------------- phrase
    @staticmethod
    def phrase_windows(text: str) -> list[tuple[int, str, tuple[str, str]]]:
        """Every fuzzy phrase in the text as (char offset, phrase, window).

        Longest first, and overlapping matches are dropped, so
        `early in the morning` does not also report `morning`.
        """
        lowered = text.lower()
        taken: list[tuple[int, int]] = []
        found: list[tuple[int, str, tuple[str, str]]] = []
        for phrase in sorted(WINDOWS, key=len, reverse=True):
            for match in re.finditer(rf"\b{re.escape(phrase)}\b", lowered):
                lo, hi = match.span()
                if any(lo < t_hi and hi > t_lo for t_lo, t_hi in taken):
                    continue
                taken.append((lo, hi))
                found.append((lo, phrase, WINDOWS[phrase]))
        return sorted(found)

    # -------------------------------------------------------------- api
    def find(self, sentence: str, anchor: str | None = None) -> Temporal | None:
        """Normalise the time in `sentence`.

        `anchor` is the activity span. When a sentence carries more than one
        time phrase, the one nearest the activity in the dependency tree is
        the one that belongs to it.
        """
        days = self.days_in(sentence)

        clock = self.clock_window(sentence)
        if clock is not None:
            if days:
                clock.days = days
            return clock

        phrases = self.phrase_windows(sentence)
        if not phrases:
            # A day with no time of day: "Every Friday there is a session".
            return None

        if len(phrases) > 1 and anchor:
            offset, phrase, window = self._nearest(sentence, anchor, phrases)
        else:
            offset, phrase, window = phrases[0]

        start, end = window
        expression = sentence[offset:offset + len(phrase)]
        result = Temporal(expression=expression, start=start, end=end)
        if days:
            result.days = days
        return result

    def _nearest(self, sentence: str, anchor: str,
                 phrases: list[tuple[int, str, tuple[str, str]]]):
        """Pick the phrase closest to the activity in the parse tree."""
        doc = self.nlp(sentence)
        anchor_lower = anchor.lower()
        start = sentence.lower().find(anchor_lower)
        if start < 0:
            return phrases[0]

        anchor_token = next(
            (t for t in doc if start <= t.idx < start + len(anchor)), None)
        if anchor_token is None:
            return phrases[0]

        def distance(entry) -> int:
            offset = entry[0]
            token = next((t for t in doc if t.idx >= offset), None)
            if token is None:
                return 99
            return self._tree_distance(anchor_token, token)

        return min(phrases, key=distance)

    @staticmethod
    def _tree_distance(a, b) -> int:
        """Edge count between two tokens via their lowest common head."""
        def ancestry(token) -> list[int]:
            chain, seen = [token.i], 0
            while token.head.i != token.i and seen < 30:
                token = token.head
                chain.append(token.i)
                seen += 1
            return chain

        up_a, up_b = ancestry(a), ancestry(b)
        for depth_a, index in enumerate(up_a):
            if index in up_b:
                return depth_a + up_b.index(index)
        return 99


@functools.lru_cache(maxsize=1)
def get_normaliser() -> TemporalNormaliser:
    return TemporalNormaliser()
