"""Phase 4 gate: normalised window accuracy against the tuning split.

    python scripts/score_temporal.py
    python scripts/score_temporal.py --errors

Section 13 target: the normalised window is within +/- 30 minutes of the
annotation on more than 75% of the split.

Only rows whose sentence actually states a time are scored. The rows
carrying a mood-default window are tagged in `notes` and skipped - they
were never read out of the text, so scoring against them would measure
nothing.
"""

import argparse
import sys
from pathlib import Path

sys.path.insert(0, str(Path(__file__).resolve().parent.parent))

from app import evalset  # noqa: E402
from app.temporal import TemporalNormaliser  # noqa: E402

TOLERANCE_MIN = 30
DEFAULT_TAG = "default window"


def minutes(clock: str) -> int:
    hours, mins = clock.split(":")
    return int(hours) * 60 + int(mins)


def within(a: str, b: str) -> bool:
    """Circular difference, so 23:45 and 00:05 are 20 minutes apart."""
    diff = abs(minutes(a) - minutes(b))
    return min(diff, 24 * 60 - diff) <= TOLERANCE_MIN


def main() -> int:
    parser = argparse.ArgumentParser(
        description=__doc__,
        formatter_class=argparse.RawDescriptionHelpFormatter,
    )
    parser.add_argument("--errors", action="store_true",
                        help="list every mismatched row")
    parser.add_argument("--holdout", action="store_true",
                        help="phase 10 only; requires TUNEMATE_UNSEAL_HOLDOUT=1")
    args = parser.parse_args()

    rows = evalset.load_holdout() if args.holdout else evalset.load_tune()
    scored = [r for r in rows
              if r.has_activity and r.time_expression
              and DEFAULT_TAG not in r.notes]

    normaliser = TemporalNormaliser()
    detected = both_ends = start_ok = end_ok = days_ok = 0
    misses: list[str] = []

    for row in scored:
        result = normaliser.find(row.sentence, anchor=row.activity_span)
        if result is None:
            if args.errors:
                misses.append(
                    f"    {row.id}  {row.time_expression!r:30} "
                    f"gold {row.start_time}-{row.end_time}  got (nothing)")
            continue

        detected += 1
        good_start = within(result.start, row.start_time)
        good_end = within(result.end, row.end_time)
        start_ok += good_start
        end_ok += good_end
        days_ok += result.days_label == row.days

        if good_start and good_end:
            both_ends += 1
        elif args.errors:
            misses.append(
                f"    {row.id}  {row.time_expression!r:30} "
                f"gold {row.start_time}-{row.end_time}  "
                f"got {result.start}-{result.end}  [{result.source}]")

    total = len(scored)
    if not total:
        raise SystemExit("no rows with a stated time - run scripts/split_eval.py")

    accuracy = both_ends / total
    split = "holdout" if args.holdout else "tuning"
    print(f"\n  Temporal normalisation - {split} split")
    print("  " + "-" * 58)
    print(f"  rows with a stated time  {total}")
    print(f"  time expression found    {detected}/{total}"
          f"  ({detected / total:.1%})")
    print()
    print(f"  start within +/-{TOLERANCE_MIN}min     {start_ok}/{total}"
          f"  ({start_ok / total:.1%})")
    print(f"  end within +/-{TOLERANCE_MIN}min       {end_ok}/{total}"
          f"  ({end_ok / total:.1%})")
    print(f"  both ends                {both_ends}/{total}"
          f"  ({accuracy:.1%})   target > 75%"
          f"  {'PASS' if accuracy > 0.75 else 'fail'}")
    print(f"  days correct             {days_ok}/{total}"
          f"  ({days_ok / total:.1%})")

    if args.errors and misses:
        print(f"\n  {len(misses)} mismatches:")
        print("\n".join(misses))

    print()
    return 0 if accuracy > 0.75 else 1


if __name__ == "__main__":
    raise SystemExit(main())
