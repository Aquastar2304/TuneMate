"""Phase 5 gate: mood accuracy, with the confusion matrix.

    python scripts/score_mood.py
    python scripts/score_mood.py --errors

Section 13 target: accuracy above 0.70 against the human label.

Two numbers are reported. `gold spans` feeds the annotated activity
straight to the mood mapper, isolating stage 4. `pipeline` runs the whole
of tier 1 on the raw sentence, so an extraction error costs a mood too -
that is the number a user would actually experience.

The confusion matrix is worth reading, not just the accuracy: section 13
predicts calm and calm-creative will be mixed up, and that is a genuine
finding for the discussion chapter rather than a bug to paper over.
"""

import argparse
import sys
from collections import Counter, defaultdict
from pathlib import Path

sys.path.insert(0, str(Path(__file__).resolve().parent.parent))

from app import evalset  # noqa: E402
from app.mood import MOOD_THRESHOLD  # noqa: E402
from app.pipeline import Pipeline  # noqa: E402


def confusion(pairs: list[tuple[str, str]]) -> None:
    """Print gold (rows) against predicted (columns)."""
    labels = [m for m in evalset.MOOD_LABELS
              if any(m in pair for pair in pairs)]
    table: dict[str, Counter] = defaultdict(Counter)
    for gold, predicted in pairs:
        table[gold][predicted] += 1

    width = max(len(m) for m in labels) + 1
    header = " " * (width + 2) + "".join(f"{m[:6]:>8}" for m in labels)
    print("\n  gold \\ predicted")
    print("  " + header)
    for gold in labels:
        row = "".join(f"{table[gold][p] or '.':>8}" for p in labels)
        print(f"  {gold:<{width}} {row}")


def main() -> int:
    parser = argparse.ArgumentParser(
        description=__doc__,
        formatter_class=argparse.RawDescriptionHelpFormatter,
    )
    parser.add_argument("--threshold", type=float, default=MOOD_THRESHOLD)
    parser.add_argument("--errors", action="store_true")
    parser.add_argument("--holdout", action="store_true",
                        help="phase 10 only; requires TUNEMATE_UNSEAL_HOLDOUT=1")
    args = parser.parse_args()

    rows = evalset.load_holdout() if args.holdout else evalset.load_tune()
    scored = [r for r in rows if r.has_activity and r.mood]

    pipeline = Pipeline(mood_threshold=args.threshold)

    gold_right = 0
    pipe_right = 0
    pipe_total = 0
    pairs: list[tuple[str, str]] = []
    misses: list[str] = []

    for row in scored:
        # Stage 4 in isolation, on the annotated span.
        verdict = pipeline.mood.classify(row.activity_span)
        gold_right += verdict.mood == row.mood
        pairs.append((row.mood, verdict.mood))

        # The whole of tier 1 on the raw sentence.
        hobbies = pipeline.analyze(row.sentence)
        if hobbies:
            pipe_total += 1
            pipe_right += hobbies[0].mood == row.mood

        if args.errors and verdict.mood != row.mood:
            misses.append(
                f"    {row.id}  {row.activity_span!r:34} "
                f"gold {row.mood:<14} got {verdict.mood:<14} "
                f"[{verdict.source} {verdict.confidence:.2f}]")

    total = len(scored)
    accuracy = gold_right / total
    split = "holdout" if args.holdout else "tuning"

    print(f"\n  Mood assignment - {split} split, threshold {args.threshold}")
    print("  " + "-" * 58)
    print(f"  rows with a gold mood    {total}")
    print(f"  gold spans   {gold_right}/{total}  ({accuracy:.1%})"
          f"   target > 70%  {'PASS' if accuracy > 0.70 else 'fail'}")
    if pipe_total:
        print(f"  full pipeline {pipe_right}/{pipe_total}"
              f"  ({pipe_right / pipe_total:.1%})"
              "   end to end on the raw sentence")

    confusion(pairs)

    if args.errors and misses:
        print(f"\n  {len(misses)} mismatches:")
        print("\n".join(misses))

    print()
    return 0 if accuracy > 0.70 else 1


if __name__ == "__main__":
    raise SystemExit(main())
