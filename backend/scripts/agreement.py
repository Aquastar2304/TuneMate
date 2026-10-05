"""Inter-annotator agreement between two independently annotated sheets.

    python scripts/agreement.py
    python scripts/agreement.py --a data/eval/annotations_A.csv --b ...

Reports Cohen's kappa for the two categorical judgements and plain agreement
rates for the span and the window, then writes every disagreeing row to
data/eval/disagreements.csv for the reconciliation pass.

Kappa, not raw agreement, is the number to put in the report: raw agreement
looks impressive when one label dominates, and 'energetic' will dominate.

Reading of kappa (Landis & Koch): <0.20 poor, 0.21-0.40 fair,
0.41-0.60 moderate, 0.61-0.80 substantial, >0.80 almost perfect.
"""

import argparse
import csv
import sys
from collections import Counter
from pathlib import Path

sys.path.insert(0, str(Path(__file__).resolve().parent.parent))

from app import evalset  # noqa: E402
from app.evalset import Row  # noqa: E402

WINDOW_TOLERANCE_MIN = 30  # section 13: normalised window within +/- 30 minutes


def cohens_kappa(pairs: list[tuple[str, str]]) -> tuple[float, float, int]:
    """Return (kappa, observed agreement, n) for paired categorical labels."""
    n = len(pairs)
    if n == 0:
        return float("nan"), float("nan"), 0

    observed = sum(1 for a, b in pairs if a == b) / n
    count_a = Counter(a for a, _ in pairs)
    count_b = Counter(b for _, b in pairs)
    expected = sum(
        (count_a[label] / n) * (count_b[label] / n)
        for label in set(count_a) | set(count_b)
    )
    if expected == 1.0:
        # Both annotators used a single label throughout; kappa is undefined.
        return float("nan"), observed, n
    return (observed - expected) / (1 - expected), observed, n


def tokens(span: str) -> set[str]:
    return {t for t in span.lower().replace(",", " ").split() if t}


def span_overlap(a: str, b: str) -> float:
    """Jaccard over tokens: 1.0 exact, 0.0 disjoint."""
    ta, tb = tokens(a), tokens(b)
    if not ta and not tb:
        return 1.0
    if not ta or not tb:
        return 0.0
    return len(ta & tb) / len(ta | tb)


def windows_agree(a: Row, b: Row) -> bool:
    if not a.has_window and not b.has_window:
        return True
    if a.has_window != b.has_window:
        return False
    return all(
        abs(evalset.minutes(getattr(a, c)) - evalset.minutes(getattr(b, c)))
        <= WINDOW_TOLERANCE_MIN
        for c in ("start_time", "end_time")
    )


def pct(numerator: int, denominator: int) -> str:
    return f"{numerator}/{denominator} = {numerator / denominator:.1%}" if denominator \
        else "n/a"


def fmt_kappa(kappa: float) -> str:
    if kappa != kappa:  # NaN
        return "undefined (one label used throughout)"
    bands = [(0.20, "poor"), (0.40, "fair"), (0.60, "moderate"),
             (0.80, "substantial"), (1.01, "almost perfect")]
    label = next(name for edge, name in bands if kappa < edge)
    return f"{kappa:.3f}  ({label})"


def main() -> int:
    parser = argparse.ArgumentParser(
        description=__doc__,
        formatter_class=argparse.RawDescriptionHelpFormatter,
    )
    parser.add_argument("--a", default=str(evalset.EVAL_DIR / "annotations_A.csv"))
    parser.add_argument("--b", default=str(evalset.EVAL_DIR / "annotations_B.csv"))
    parser.add_argument("--out", default=str(evalset.EVAL_DIR / "disagreements.csv"))
    args = parser.parse_args()

    path_a, path_b = Path(args.a), Path(args.b)
    for path in (path_a, path_b):
        if not path.exists():
            raise SystemExit(f"{path} not found - run scripts/make_annotation_sheet.py")

    rows_a = {r.id: r for r in evalset.read(path_a)}
    rows_b = {r.id: r for r in evalset.read(path_b)}

    only_a, only_b = set(rows_a) - set(rows_b), set(rows_b) - set(rows_a)
    if only_a or only_b:
        print(f"warning: ids not in both sheets - A only: {len(only_a)}, "
              f"B only: {len(only_b)}. Comparing the overlap.")

    shared = sorted(set(rows_a) & set(rows_b))
    pairs = [(rows_a[i], rows_b[i]) for i in shared]
    pairs = [(a, b) for a, b in pairs if a.activity_span and b.activity_span]

    if not pairs:
        raise SystemExit("Neither sheet has any annotated rows yet.")

    # 1. Did a hobby occur at all?
    presence = [("HOBBY" if a.has_activity else "NONE",
                 "HOBBY" if b.has_activity else "NONE") for a, b in pairs]
    k_presence, obs_presence, n_presence = cohens_kappa(presence)

    # 2-4. Judged only where both annotators found a hobby.
    both = [(a, b) for a, b in pairs if a.has_activity and b.has_activity]
    k_mood, obs_mood, n_mood = cohens_kappa([(a.mood, b.mood) for a, b in both])

    exact = sum(1 for a, b in both
                if a.activity_span.lower().strip() == b.activity_span.lower().strip())
    partial = sum(1 for a, b in both if span_overlap(a.activity_span, b.activity_span) > 0)
    jaccard = sum(span_overlap(a.activity_span, b.activity_span) for a, b in both)
    window_ok = sum(1 for a, b in both if windows_agree(a, b))
    days_ok = sum(1 for a, b in both if a.day_set() == b.day_set())

    print(f"\n  Inter-annotator agreement: {path_a.name} vs {path_b.name}")
    print("  " + "-" * 62)
    print(f"  rows compared           {len(pairs)}")
    print(f"  both found a hobby      {len(both)}")
    print()
    print(f"  hobby present, kappa    {fmt_kappa(k_presence)}")
    print(f"    raw agreement         {obs_presence:.1%} over {n_presence}")
    print(f"  mood label, kappa       {fmt_kappa(k_mood)}")
    print(f"    raw agreement         {obs_mood:.1%} over {n_mood}")
    print()
    print(f"  span exact match        {pct(exact, len(both))}")
    print(f"  span partial overlap    {pct(partial, len(both))}")
    print(f"  mean span Jaccard       {jaccard / len(both):.3f}" if both else "")
    print(f"  window within +/-{WINDOW_TOLERANCE_MIN}min  {pct(window_ok, len(both))}")
    print(f"  days match              {pct(days_ok, len(both))}")

    disagreements = [
        (a, b) for a, b in pairs
        if a.has_activity != b.has_activity
        or (a.has_activity and (
            a.mood != b.mood
            or a.activity_span.lower().strip() != b.activity_span.lower().strip()
            or not windows_agree(a, b)
            or a.day_set() != b.day_set()))
    ]

    out = Path(args.out)
    out.parent.mkdir(parents=True, exist_ok=True)
    with out.open("w", newline="", encoding="utf-8") as handle:
        writer = csv.writer(handle)
        writer.writerow([
            "id", "sentence",
            "A_span", "B_span", "A_mood", "B_mood",
            "A_days", "B_days", "A_start", "B_start", "A_end", "B_end",
            "reconciled_span", "reconciled_mood", "reconciled_days",
            "reconciled_start", "reconciled_end",
        ])
        for a, b in disagreements:
            writer.writerow([
                a.id, a.sentence,
                a.activity_span, b.activity_span, a.mood, b.mood,
                a.days, b.days, a.start_time, b.start_time, a.end_time, b.end_time,
                "", "", "", "", "",
            ])

    print()
    print(f"  {len(disagreements)} row(s) disagree -> {out.name}")
    if disagreements:
        print("  Fill the reconciled_* columns together, then run")
        print("    python scripts/reconcile.py")
    print()

    # Report the kappa whatever it is; a low figure is a finding, not a failure.
    return 0


if __name__ == "__main__":
    raise SystemExit(main())
