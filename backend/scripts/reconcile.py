"""Merge two annotated sheets plus the reconciled disagreements into one gold set.

    python scripts/reconcile.py

Rows the two annotators agreed on are taken as-is. Rows they disagreed on are
taken from the reconciled_* columns of disagreements.csv, which you fill in
together. The result is data/eval/annotations_final.csv - the gold standard
every metric in phase 10 is measured against.
"""

import argparse
import csv
import sys
from pathlib import Path

sys.path.insert(0, str(Path(__file__).resolve().parent.parent))

from app import evalset  # noqa: E402
from app.evalset import Row  # noqa: E402
from scripts.agreement import windows_agree  # noqa: E402


def load_reconciled(path: Path) -> tuple[dict[str, dict], list[str]]:
    """Return ({id: reconciled fields}, [ids still blank])."""
    if not path.exists():
        return {}, []
    resolved: dict[str, dict] = {}
    blank: list[str] = []
    with path.open(newline="", encoding="utf-8-sig") as handle:
        for rec in csv.DictReader(handle):
            row_id = (rec.get("id") or "").strip()
            span = (rec.get("reconciled_span") or "").strip()
            if not span:
                blank.append(row_id)
                continue
            resolved[row_id] = {
                "activity_span": span,
                "mood": (rec.get("reconciled_mood") or "").strip(),
                "days": (rec.get("reconciled_days") or "DAILY").strip() or "DAILY",
                "start_time": (rec.get("reconciled_start") or "").strip(),
                "end_time": (rec.get("reconciled_end") or "").strip(),
                "sentence": (rec.get("sentence") or "").strip(),
            }
    return resolved, blank


def agree(a: Row, b: Row) -> bool:
    if a.has_activity != b.has_activity:
        return False
    if not a.has_activity:
        return True
    return (
        a.activity_span.lower().strip() == b.activity_span.lower().strip()
        and a.mood == b.mood
        and a.day_set() == b.day_set()
        and windows_agree(a, b)
    )


def main() -> int:
    parser = argparse.ArgumentParser(
        description=__doc__,
        formatter_class=argparse.RawDescriptionHelpFormatter,
    )
    parser.add_argument("--a", default=str(evalset.EVAL_DIR / "annotations_A.csv"))
    parser.add_argument("--b", default=str(evalset.EVAL_DIR / "annotations_B.csv"))
    parser.add_argument("--disagreements",
                        default=str(evalset.EVAL_DIR / "disagreements.csv"))
    parser.add_argument("--out", default=str(evalset.EVAL_DIR / "annotations_final.csv"))
    args = parser.parse_args()

    rows_a = {r.id: r for r in evalset.read(Path(args.a))}
    rows_b = {r.id: r for r in evalset.read(Path(args.b))}
    resolved, blank = load_reconciled(Path(args.disagreements))

    gold: list[Row] = []
    taken_agreed = taken_resolved = 0
    unresolved: list[str] = []

    for row_id in sorted(set(rows_a) & set(rows_b)):
        a, b = rows_a[row_id], rows_b[row_id]
        if not (a.activity_span and b.activity_span):
            continue
        if agree(a, b):
            # Keep A's wording; the spans are equal up to case by definition here.
            gold.append(a)
            taken_agreed += 1
        elif row_id in resolved:
            fields = resolved[row_id]
            # When the reconciled verdict is NONE, every other column has to
            # be cleared - including a time expression one annotator found.
            # Carrying it over leaves a NONE row with a time on it, which the
            # validator rejects and which would pollute the precision count.
            is_none = fields["activity_span"].strip().upper() == evalset.NO_ACTIVITY
            gold.append(Row(
                id=row_id,
                sentence=a.sentence,
                activity_span=fields["activity_span"],
                time_expression="" if is_none
                else (a.time_expression or b.time_expression),
                days=fields["days"],
                start_time="" if is_none else fields["start_time"],
                end_time="" if is_none else fields["end_time"],
                mood="" if is_none else fields["mood"],
                notes="reconciled",
            ))
            taken_resolved += 1
        else:
            unresolved.append(row_id)

    print(f"  agreed rows      {taken_agreed}")
    print(f"  reconciled rows  {taken_resolved}")
    if unresolved:
        print(f"  UNRESOLVED       {len(unresolved)}: {', '.join(unresolved[:12])}"
              + (" ..." if len(unresolved) > 12 else ""))
        print(f"  Fill reconciled_span (and the other reconciled_* columns) for "
              f"those rows in {Path(args.disagreements).name}.")
        return 1
    if blank:
        print(f"  note: {len(blank)} disagreement row(s) left blank and skipped")

    result = evalset.validate(gold)
    if not result.ok:
        print(f"\n  {len(result.problems)} problem(s) in the merged set:")
        for problem in result.problems[:20]:
            print(f"    {problem}")
        return 1

    out = Path(args.out)
    evalset.write(out, gold)
    print(f"  wrote {out.name}: {len(gold)} gold rows")
    print("\nNext: python scripts/split_eval.py")
    return 0


if __name__ == "__main__":
    raise SystemExit(main())
