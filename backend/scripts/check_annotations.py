"""Validate a filled annotation sheet before it is used for anything.

    python scripts/check_annotations.py                  # checks every sheet
    python scripts/check_annotations.py --file data/eval/annotations_A.csv

Catches the mistakes that silently corrupt the phase-10 numbers: a mood label
that is not one of the seven, a span that cannot be found in its own sentence,
a time expression with no normalised window, a window typed as 6:00 instead
of 06:00.
"""

import argparse
import sys
from collections import Counter
from pathlib import Path

sys.path.insert(0, str(Path(__file__).resolve().parent.parent))

from app import evalset  # noqa: E402


def report(path: Path, require_complete: bool) -> int:
    rows = evalset.read(path)
    result = evalset.validate(rows, require_complete=require_complete)

    annotated = [r for r in rows if r.activity_span]
    with_activity = [r for r in annotated if r.has_activity]
    with_window = [r for r in with_activity if r.has_window]
    moods = Counter(r.mood for r in with_activity if r.mood)

    print(f"\n{path.name}")
    print("-" * 60)
    print(f"  rows            {len(rows)}")
    print(f"  annotated       {len(annotated)}  ({len(rows) - len(annotated)} blank)")
    print(f"  with a hobby    {len(with_activity)}  "
          f"({len(annotated) - len(with_activity)} marked {evalset.NO_ACTIVITY})")
    print(f"  with a window   {len(with_window)}")
    if moods:
        spread = "  ".join(f"{m}={n}" for m, n in moods.most_common())
        print(f"  moods           {spread}")
        missing = [m for m in evalset.MOOD_LABELS if m not in moods]
        if missing:
            print(f"  unused labels   {', '.join(missing)}")

    if result.ok:
        remaining = len(rows) - len(annotated)
        print("  no problems" if not remaining
              else f"  no problems so far - {remaining} row(s) still to annotate")
        return 0

    print(f"  {len(result.problems)} problem(s):")
    for problem in result.problems[:40]:
        print(f"    {problem}")
    if len(result.problems) > 40:
        print(f"    ... and {len(result.problems) - 40} more")
    return 1


def main() -> int:
    parser = argparse.ArgumentParser(
        description=__doc__,
        formatter_class=argparse.RawDescriptionHelpFormatter,
    )
    parser.add_argument("--file", action="append",
                        help="sheet to check (repeatable; default: every sheet found)")
    parser.add_argument("--complete", action="store_true",
                        help="also fail on rows nobody has annotated yet")
    args = parser.parse_args()

    if args.file:
        paths = [Path(f) for f in args.file]
    else:
        paths = sorted(evalset.EVAL_DIR.glob("annotations_*.csv"))
        tune = evalset.EVAL_DIR / "tune_split.csv"
        if tune.exists():
            paths.append(tune)
        # The holdout is deliberately not checked here - see evalset.load_holdout.

    if not paths:
        raise SystemExit(
            f"No annotation sheets in {evalset.EVAL_DIR}.\n"
            "Run scripts/make_annotation_sheet.py first."
        )

    failed = sum(report(path, args.complete) for path in paths)
    print()
    return 1 if failed else 0


if __name__ == "__main__":
    raise SystemExit(main())
