"""Split the gold set 70 / 30 and seal the held-out part until phase 10.

    python scripts/split_eval.py

The split is stratified by mood so the held-out 30 is not accidentally all
'energetic', and seeded so everyone on the team gets the same split from the
same gold file.

The held-out rows are written and then sealed: app.evalset.load_holdout
refuses to return them unless TUNEMATE_UNSEAL_HOLDOUT=1 is set. Section 13 is
blunt about why - tuning thresholds on the set you report accuracy for
invalidates the number, and examiners do ask.
"""

import argparse
import hashlib
import random
import sys
from collections import defaultdict
from datetime import date
from pathlib import Path

sys.path.insert(0, str(Path(__file__).resolve().parent.parent))

from app import evalset  # noqa: E402
from app.evalset import Row  # noqa: E402


def stratified_split(rows: list[Row], tune_share: float,
                     seed: int) -> tuple[list[Row], list[Row]]:
    buckets: dict[str, list[Row]] = defaultdict(list)
    for row in rows:
        buckets[row.mood or "_none"].append(row)

    rng = random.Random(seed)
    tune: list[Row] = []
    holdout: list[Row] = []
    for _, bucket in sorted(buckets.items()):
        shuffled = bucket[:]
        rng.shuffle(shuffled)
        cut = round(len(shuffled) * tune_share)
        # Never let a mood vanish from either side when the bucket allows both.
        if len(shuffled) >= 2:
            cut = min(max(cut, 1), len(shuffled) - 1)
        tune.extend(shuffled[:cut])
        holdout.extend(shuffled[cut:])

    tune.sort(key=lambda r: r.id)
    holdout.sort(key=lambda r: r.id)
    return tune, holdout


def main() -> int:
    parser = argparse.ArgumentParser(
        description=__doc__,
        formatter_class=argparse.RawDescriptionHelpFormatter,
    )
    parser.add_argument("--gold",
                        default=str(evalset.EVAL_DIR / "annotations_final.csv"))
    parser.add_argument("--tune-share", type=float, default=0.70)
    parser.add_argument("--seed", type=int, default=20260204)
    parser.add_argument("--reseal", action="store_true",
                        help="re-split even though a seal already exists")
    args = parser.parse_args()

    gold_path = Path(args.gold)
    if not gold_path.exists():
        raise SystemExit(f"{gold_path} not found - run scripts/reconcile.py first")

    if evalset.SEAL_FILE.exists() and not args.reseal:
        print(f"  A seal already exists: {evalset.SEAL_FILE.name}")
        print("  Re-splitting after tuning has begun leaks the held-out rows into")
        print("  the tuning set. Pass --reseal only if you are certain.")
        print(evalset.SEAL_FILE.read_text(encoding="utf-8"))
        return 1

    rows = evalset.read(gold_path)
    result = evalset.validate(rows)
    if not result.ok:
        print(f"  {len(result.problems)} problem(s) in the gold set - fix them first:")
        for problem in result.problems[:20]:
            print(f"    {problem}")
        return 1

    tune, holdout = stratified_split(rows, args.tune_share, args.seed)
    evalset.write(evalset.TUNE_FILE, tune)
    evalset.write(evalset.HOLDOUT_FILE, holdout)

    digest = hashlib.sha256(
        evalset.HOLDOUT_FILE.read_bytes()
    ).hexdigest()
    evalset.SEAL_FILE.write_text(
        f"sealed   : {date.today().isoformat()}\n"
        f"gold     : {gold_path.name} ({len(rows)} rows)\n"
        f"tune     : {evalset.TUNE_FILE.name} ({len(tune)} rows)\n"
        f"holdout  : {evalset.HOLDOUT_FILE.name} ({len(holdout)} rows)\n"
        f"seed     : {args.seed}\n"
        f"sha256   : {digest}\n"
        "\n"
        "Do not open the holdout file until phase 10. Tune every threshold in\n"
        "phases 3-5 against the tuning split only. To read it in phase 10 set\n"
        f"{evalset.UNSEAL_ENV}=1.\n",
        encoding="utf-8",
    )

    moods_tune = sorted({r.mood for r in tune if r.mood})
    print(f"  gold      {len(rows)} rows")
    print(f"  tune      {len(tune)} rows -> {evalset.TUNE_FILE.name}")
    print(f"  holdout   {len(holdout)} rows -> {evalset.HOLDOUT_FILE.name}  SEALED")
    print(f"  moods     {', '.join(moods_tune)}")
    print(f"  sha256    {digest[:16]}...")
    print(f"\n  Seal written to {evalset.SEAL_FILE.name}. Phase 2 is done.")
    return 0


if __name__ == "__main__":
    raise SystemExit(main())
