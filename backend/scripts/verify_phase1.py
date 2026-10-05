"""Phase 1 exit gate.

Checks the two "done when" conditions from section 11 of the documentation:

  1. slice.py prints correct output for the three demo sentences.
  2. A tracks table exists in SQLite with all six features populated.

    python scripts/verify_phase1.py
"""

import sys
from pathlib import Path

sys.path.insert(0, str(Path(__file__).resolve().parent.parent))

from app import config, db  # noqa: E402

MIN_TRACKS = 2000  # section 7: start with 2,000-5,000 tracks

EXPECTED_SLICE = [
    {"activity": "jogging",  "mood": "energetic", "start": "05:30", "end": "08:00"},
    {"activity": "study",    "mood": "focus",     "start": "21:00", "end": "23:30"},
    {"activity": "painting", "mood": "creative",  "start": "13:00", "end": "17:00"},
]

PASS, FAIL, WARN = "PASS", "FAIL", "WARN"
results: list[tuple[str, str, str]] = []


def record(status: str, name: str, detail: str = "") -> None:
    results.append((status, name, detail))


def check_slice() -> None:
    try:
        import slice as slice_mod  # noqa: PLC0415
    except Exception as exc:  # pragma: no cover - import diagnostics
        record(FAIL, "slice.py imports", f"{type(exc).__name__}: {exc}")
        return

    demo = ("I go jogging early in the morning. "
            "I study at night. "
            "I love painting in the afternoon.")
    got = slice_mod.analyze(demo)

    if len(got) != len(EXPECTED_SLICE):
        record(FAIL, "slice.py extracts 3 hobbies", f"got {len(got)}")
        return

    for want, have in zip(EXPECTED_SLICE, got):
        label = f"slice.py: {want['activity']}"
        diffs = [
            f"{k}={have.get(k)!r} (want {want[k]!r})"
            for k in ("activity", "mood", "start", "end")
            if have.get(k) != want[k]
        ]
        if diffs:
            record(FAIL, label, "; ".join(diffs))
        else:
            record(PASS, label, f"{have['mood']} {have['start']}-{have['end']}")


def check_database() -> None:
    path = config.sqlite_path()
    if not path.exists():
        record(FAIL, "database file exists",
               f"{path} not found - run: python scripts/init_db.py")
        return
    record(PASS, "database file exists", str(path))

    want_tables = {"users", "hobbies", "tracks", "playlists", "feedback",
                   "notification_log", "mood_profiles"}
    have_tables = {r["name"] for r in db.query(
        "SELECT name FROM sqlite_master WHERE type='table'"
    )}
    missing = want_tables - have_tables
    if missing:
        record(FAIL, "all tables present", "missing: " + ", ".join(sorted(missing)))
    else:
        record(PASS, "all tables present", f"{len(want_tables)} tables")

    moods = db.query("SELECT COUNT(*) AS n FROM mood_profiles")[0]["n"]
    record(PASS if moods == 7 else FAIL, "mood profiles seeded", f"{moods}/7")

    if "tracks" not in have_tables:
        return

    total = db.query("SELECT COUNT(*) AS n FROM tracks")[0]["n"]
    if total == 0:
        record(WARN, "tracks loaded",
               "0 rows - drop the Kaggle CSV in data/raw and run "
               "scripts/ingest_tracks.py")
        return

    null_clause = " OR ".join(f"{c} IS NULL" for c in db.FEATURE_COLUMNS)
    incomplete = db.query(
        f"SELECT COUNT(*) AS n FROM tracks WHERE {null_clause}"
    )[0]["n"]
    record(PASS if incomplete == 0 else FAIL, "six features populated",
           f"{total - incomplete}/{total} complete")

    out_of_range = db.query(
        "SELECT COUNT(*) AS n FROM tracks WHERE "
        + " OR ".join(f"{c} < 0 OR {c} > 1" for c in db.FEATURE_COLUMNS)
    )[0]["n"]
    record(PASS if out_of_range == 0 else FAIL, "features within 0-1",
           f"{out_of_range} out of range")

    record(PASS if total >= MIN_TRACKS else WARN, "catalogue size",
           f"{total} tracks (target {MIN_TRACKS}-5000)")


def check_jamendo() -> None:
    if config.JAMENDO_CLIENT_ID:
        record(PASS, "JAMENDO_CLIENT_ID set", "configured")
    else:
        record(WARN, "JAMENDO_CLIENT_ID set",
               "empty - register at https://devportal.jamendo.com (needed in phase 6)")


def main() -> int:
    check_slice()
    check_database()
    check_jamendo()

    print("\n  PHASE 1 - Setup and data\n  " + "-" * 56)
    for status, name, detail in results:
        mark = {PASS: "[ok]  ", FAIL: "[FAIL]", WARN: "[warn]"}[status]
        print(f"  {mark} {name:<28} {detail}")

    failures = sum(1 for s, _, _ in results if s == FAIL)
    warnings = sum(1 for s, _, _ in results if s == WARN)
    print("  " + "-" * 56)
    if failures:
        print(f"  {failures} check(s) failed - phase 1 is not done yet.\n")
        return 1
    if warnings:
        print(f"  Core checks pass, {warnings} item(s) still need you "
              "(see [warn] above).\n")
        return 0
    print("  Phase 1 complete.\n")
    return 0


if __name__ == "__main__":
    raise SystemExit(main())
