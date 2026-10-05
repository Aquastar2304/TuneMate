"""The evaluation set: schema, validation and IO.

One row per sentence, in the Appendix B format. Every script in phase 2 and
every metric in phase 10 reads through this module, so the column names are
defined in exactly one place.

    id, sentence, activity_span, time_expression, days, start_time, end_time,
    mood, notes
"""

from __future__ import annotations

import csv
import re
from dataclasses import dataclass, field
from pathlib import Path

from . import config

EVAL_DIR = config.DATA_DIR / "eval"

COLUMNS = [
    "id",
    "sentence",
    "activity_span",
    "time_expression",
    "days",
    "start_time",
    "end_time",
    "mood",
    "notes",
]

# The seven labels seeded into mood_profiles (section 5).
MOOD_LABELS = [
    "energetic", "focus", "calm", "calm-creative",
    "uplifting", "melancholic", "neutral",
]

WEEKDAYS = ["MON", "TUE", "WED", "THU", "FRI", "SAT", "SUN"]

TIME_RE = re.compile(r"^([01]\d|2[0-3]):([0-5]\d)$")

# A sentence with no hobby in it is a legitimate annotation - the pipeline must
# learn to return nothing. Mark those with NONE in activity_span.
NO_ACTIVITY = "NONE"
# A hobby with no stated time is also legitimate ("I paint whenever I can").
NO_TIME = ""


@dataclass
class Row:
    id: str
    sentence: str
    activity_span: str
    time_expression: str = ""
    days: str = "DAILY"
    start_time: str = ""
    end_time: str = ""
    mood: str = ""
    notes: str = ""

    @property
    def has_activity(self) -> bool:
        return self.activity_span.strip().upper() != NO_ACTIVITY and bool(
            self.activity_span.strip()
        )

    @property
    def has_window(self) -> bool:
        return bool(self.start_time and self.end_time)

    def day_set(self) -> set[str]:
        value = self.days.strip().upper()
        if value in ("", "DAILY"):
            return set(WEEKDAYS)
        return {d.strip() for d in value.split(";") if d.strip()}


@dataclass
class Problem:
    row_id: str
    column: str
    message: str

    def __str__(self) -> str:
        return f"row {self.row_id}: {self.column}: {self.message}"


@dataclass
class ValidationResult:
    rows: list[Row] = field(default_factory=list)
    problems: list[Problem] = field(default_factory=list)

    @property
    def ok(self) -> bool:
        return not self.problems


def minutes(clock: str) -> int:
    """'06:30' -> 390. Caller must have validated the format."""
    hours, mins = clock.split(":")
    return int(hours) * 60 + int(mins)


def read(path: Path) -> list[Row]:
    with path.open(newline="", encoding="utf-8-sig") as handle:
        reader = csv.DictReader(handle)
        missing = [c for c in COLUMNS if c not in (reader.fieldnames or [])]
        if missing:
            raise SystemExit(
                f"{path.name} is missing columns: {', '.join(missing)}\n"
                "Regenerate the sheet with scripts/make_annotation_sheet.py"
            )
        return [
            Row(**{c: (rec.get(c) or "").strip() for c in COLUMNS})
            for rec in reader
            if (rec.get("sentence") or "").strip()
        ]


def write(path: Path, rows: list[Row]) -> None:
    path.parent.mkdir(parents=True, exist_ok=True)
    with path.open("w", newline="", encoding="utf-8") as handle:
        writer = csv.DictWriter(handle, fieldnames=COLUMNS)
        writer.writeheader()
        for row in rows:
            writer.writerow({c: getattr(row, c) for c in COLUMNS})


def validate(rows: list[Row], require_complete: bool = True) -> ValidationResult:
    """Catch the annotation mistakes that silently corrupt phase-10 metrics.

    require_complete=False treats a row nobody has touched yet as work in
    progress rather than an error, so the checker is usable mid-annotation.
    """
    result = ValidationResult(rows=rows)
    seen: set[str] = set()

    for row in rows:
        def flag(column: str, message: str) -> None:
            result.problems.append(Problem(row.id, column, message))

        if not row.id:
            flag("id", "empty")
        elif row.id in seen:
            flag("id", "duplicate")
        seen.add(row.id)

        if not row.activity_span:
            if require_complete:
                flag("activity_span",
                     f"empty - use {NO_ACTIVITY} if the sentence has no hobby")
            continue

        if not row.has_activity:
            # A NONE row must stay empty everywhere else, or it pollutes the
            # precision denominator.
            for column in ("time_expression", "start_time", "end_time", "mood"):
                if getattr(row, column):
                    flag(column, f"must be empty when activity_span is {NO_ACTIVITY}")
            continue

        # The span has to be quotable from the sentence, or span F1 is meaningless.
        if row.activity_span.lower() not in row.sentence.lower():
            flag("activity_span",
                 f"{row.activity_span!r} does not appear in the sentence verbatim")

        if row.time_expression and row.time_expression.lower() not in row.sentence.lower():
            flag("time_expression",
                 f"{row.time_expression!r} does not appear in the sentence verbatim")

        if row.mood not in MOOD_LABELS:
            flag("mood", f"{row.mood!r} is not one of: {', '.join(MOOD_LABELS)}")

        for column in ("start_time", "end_time"):
            value = getattr(row, column)
            if value and not TIME_RE.match(value):
                flag(column, f"{value!r} is not HH:MM in 24-hour clock")

        if bool(row.start_time) != bool(row.end_time):
            flag("start_time", "start_time and end_time must both be set or both empty")

        if row.time_expression and not row.has_window:
            flag("start_time",
                 f"time_expression {row.time_expression!r} given but no window normalised")

        unknown_days = row.day_set() - set(WEEKDAYS)
        if unknown_days:
            flag("days", f"unknown: {', '.join(sorted(unknown_days))} "
                         f"(use DAILY or MON;WED;FRI)")

    return result


# --------------------------------------------------------------- the splits
# Section 13: tune thresholds on 70, report on 30 that were never looked at.
# Tuning on the set you report invalidates the number, and examiners do ask.

TUNE_FILE = EVAL_DIR / "tune_split.csv"
HOLDOUT_FILE = EVAL_DIR / "holdout_split.csv"
SEAL_FILE = EVAL_DIR / "holdout.SEALED"

UNSEAL_ENV = "TUNEMATE_UNSEAL_HOLDOUT"


class HoldoutSealed(RuntimeError):
    """Raised when something tries to read the held-out split before phase 10."""


def load_tune() -> list[Row]:
    if not TUNE_FILE.exists():
        raise SystemExit(f"{TUNE_FILE} not found - run scripts/split_eval.py")
    return read(TUNE_FILE)


def load_holdout(unseal: bool = False) -> list[Row]:
    """Read the held-out split. Refuses unless phase 10 is explicitly declared.

    Pass unseal=True, or set TUNEMATE_UNSEAL_HOLDOUT=1, only when you are
    running the final evaluation. Every threshold must already be frozen.
    """
    import os

    if not HOLDOUT_FILE.exists():
        raise SystemExit(f"{HOLDOUT_FILE} not found - run scripts/split_eval.py")
    if not (unseal or os.getenv(UNSEAL_ENV) == "1"):
        raise HoldoutSealed(
            "The held-out split is sealed until phase 10.\n"
            "Tuning anything against it invalidates every number in the "
            "evaluation chapter.\n"
            f"When you genuinely are at phase 10, set {UNSEAL_ENV}=1."
        )
    return read(HOLDOUT_FILE)
