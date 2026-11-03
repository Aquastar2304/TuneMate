"""Phase 3 gate: span precision / recall / F1 against the tuning split.

    python scripts/score_extraction.py
    python scripts/score_extraction.py --threshold 0.5 --errors

Section 13 targets: F1 > 0.80 exact match, > 0.90 partial overlap.

Both are reported because exact match punishes `go jogging` against
`jogging`, which is not a real failure. Scoring runs on tune_split.csv
only - the held-out split stays sealed until phase 10.
"""

import argparse
import sys
from pathlib import Path

sys.path.insert(0, str(Path(__file__).resolve().parent.parent))

from app import evalset  # noqa: E402
from app.extract import SIMILARITY_THRESHOLD, ActivityExtractor  # noqa: E402


def tokens(span: str) -> set[str]:
    return {t.strip(".,;:!?") for t in span.lower().split() if t.strip(".,;:!?")}


def prf(true_positive: int, predicted: int, gold: int) -> tuple[float, float, float]:
    precision = true_positive / predicted if predicted else 0.0
    recall = true_positive / gold if gold else 0.0
    f1 = (2 * precision * recall / (precision + recall)
          if precision + recall else 0.0)
    return precision, recall, f1


def main() -> int:
    parser = argparse.ArgumentParser(
        description=__doc__,
        formatter_class=argparse.RawDescriptionHelpFormatter,
    )
    parser.add_argument("--threshold", type=float, default=SIMILARITY_THRESHOLD,
                        help="SBERT similarity floor for fallback candidates")
    parser.add_argument("--errors", action="store_true",
                        help="list every mismatched row")
    parser.add_argument("--holdout", action="store_true",
                        help="phase 10 only; requires TUNEMATE_UNSEAL_HOLDOUT=1")
    args = parser.parse_args()

    rows = evalset.load_holdout() if args.holdout else evalset.load_tune()
    extractor = ActivityExtractor(threshold=args.threshold)

    exact = partial = predicted = gold_count = 0
    none_total = none_correct = 0
    misses: list[tuple[str, str, str]] = []

    for row in rows:
        results = extractor.extract(row.sentence)
        got = results[0].span if results else ""

        if not row.has_activity:
            none_total += 1
            if not got:
                none_correct += 1
            else:
                predicted += 1
                if args.errors:
                    misses.append((row.id, "(none)", got))
            continue

        gold_count += 1
        if got:
            predicted += 1
            if got.lower().strip() == row.activity_span.lower().strip():
                exact += 1
                partial += 1
                continue
            if tokens(got) & tokens(row.activity_span):
                partial += 1
        if args.errors:
            misses.append((row.id, row.activity_span, got or "(nothing)"))

    ep, er, ef = prf(exact, predicted, gold_count)
    pp, pr, pf = prf(partial, predicted, gold_count)

    split = "holdout" if args.holdout else "tuning"
    print(f"\n  Activity extraction - {split} split, threshold {args.threshold}")
    print("  " + "-" * 58)
    print(f"  sentences            {len(rows)}")
    print(f"  with a gold hobby    {gold_count}")
    print(f"  predicted a span     {predicted}")
    print()
    print(f"  exact   P {ep:.3f}  R {er:.3f}  F1 {ef:.3f}   target > 0.80"
          f"  {'PASS' if ef > 0.80 else 'fail'}")
    print(f"  partial P {pp:.3f}  R {pr:.3f}  F1 {pf:.3f}   target > 0.90"
          f"  {'PASS' if pf > 0.90 else 'fail'}")
    if none_total:
        print()
        print(f"  NONE rows correct    {none_correct}/{none_total}"
              f"  ({none_correct / none_total:.1%})")

    if args.errors and misses:
        print(f"\n  {len(misses)} mismatches:")
        for row_id, want, got in misses:
            print(f"    {row_id}  gold {want!r:38} got {got!r}")

    print()
    return 0 if (ef > 0.80 and pf > 0.90) else 1


if __name__ == "__main__":
    raise SystemExit(main())
