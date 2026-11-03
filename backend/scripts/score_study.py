"""Turn the user-study sheets into the numbers the report needs.

    python scripts/score_study.py

Reads data/study/ratings.csv and data/study/sus.csv, both filled in by
hand during the study (docs/user-study.md), plus notification_log, which
the backend fills on its own.

Computes the two metrics that cannot come from code alone:

  Precision@10                of the top 10 tracks, how many a person
                              judged appropriate for that activity
  Notification acceptance     accepted / (accepted + dismissed + ignored)

plus the SUS score and the extraction correction rate.

Missing sheets are reported, not fatal: a half-finished study should
still give you the half it has.
"""

import csv
import statistics
import sys
from collections import defaultdict
from pathlib import Path

sys.path.insert(0, str(Path(__file__).resolve().parent.parent))

from app import config, db  # noqa: E402

STUDY_DIR = config.DATA_DIR / "study"
SUS_BENCHMARK = 68.0        # the published average
TRUTHY = {"1", "yes", "y", "true"}


def read_csv(path: Path) -> list[dict]:
    if not path.exists():
        return []
    with path.open(newline="", encoding="utf-8-sig") as handle:
        return list(csv.DictReader(handle))


def precision_at_k(rows: list[dict]) -> None:
    if not rows:
        print("  ratings.csv is empty or missing - see docs/user-study.md\n")
        return

    by_hobby: dict[str, list[int]] = defaultdict(list)
    participants: set[str] = set()
    for row in rows:
        suitable = 1 if str(row.get("suitable", "")).strip().lower() in TRUTHY \
            else 0
        by_hobby[row.get("hobby", "?")].append(suitable)
        participants.add(row.get("participant", "?"))

    overall = [v for values in by_hobby.values() for v in values]
    print(f"  judgements          {len(overall)} "
          f"from {len(participants)} participants")
    print(f"  Precision@10        {statistics.fmean(overall):.1%}  overall")
    print()
    print(f"  {'hobby':<22}{'n':>5}{'precision':>12}")
    for hobby, values in sorted(by_hobby.items(),
                                key=lambda kv: -statistics.fmean(kv[1])):
        print(f"  {hobby[:21]:<22}{len(values):>5}"
              f"{statistics.fmean(values):>11.1%}")
    print()


def sus_score(rows: list[dict]) -> None:
    """Standard SUS: odd items score x-1, even items 5-x, summed then x2.5."""
    if not rows:
        print("  sus.csv is empty or missing - see docs/user-study.md\n")
        return

    scores = []
    for row in rows:
        try:
            answers = [int(row[f"q{i}"]) for i in range(1, 11)]
        except (KeyError, ValueError):
            print(f"  skipping malformed row for "
                  f"{row.get('participant', '?')}")
            continue
        total = sum((a - 1) if i % 2 == 0 else (5 - a)
                    for i, a in enumerate(answers))
        scores.append(total * 2.5)

    if not scores:
        return
    mean = statistics.fmean(scores)
    verdict = ("above average" if mean > SUS_BENCHMARK
               else "below average" if mean >= 50 else "poor")
    print(f"  participants        {len(scores)}")
    print(f"  SUS score           {mean:.1f}  ({verdict}; "
          f"benchmark {SUS_BENCHMARK:.0f})")
    if len(scores) > 1:
        print(f"  spread              {min(scores):.1f} to {max(scores):.1f}, "
              f"sd {statistics.stdev(scores):.1f}")
    print()


def notification_acceptance() -> None:
    rows = db.query("SELECT status, response FROM notification_log")
    sent = [r for r in rows if r["status"] == "sent"]
    if not sent:
        print("  no notifications sent yet - run the study week first\n")
        return

    accepted = sum(1 for r in sent if r["response"] == "accepted")
    dismissed = sum(1 for r in sent if r["response"] == "dismissed")
    ignored = sum(1 for r in sent if not r["response"])

    denominator = accepted + dismissed + ignored
    print(f"  sent                {len(sent)}")
    print(f"  accepted            {accepted}")
    print(f"  dismissed           {dismissed}")
    print(f"  ignored             {ignored}   (no response recorded)")
    if denominator:
        # Ignored counts. Leaving it out inflates the headline number.
        print(f"  acceptance rate     {accepted / denominator:.1%}"
              f"   ({accepted}/{denominator})")
    print()


def correction_rate() -> None:
    """How many saved hobbies the user edited on the review screen.

    Low is good: it means the extraction was right first time.
    """
    rows = db.query("SELECT activity, source_sentence FROM hobbies "
                    "WHERE user_confirmed = 1")
    if not rows:
        print("  no confirmed hobbies yet\n")
        return
    corrected = sum(
        1 for r in rows
        if r["source_sentence"]
        and r["activity"].lower() not in (r["source_sentence"] or "").lower())
    print(f"  confirmed hobbies   {len(rows)}")
    print(f"  edited by the user  {corrected}  "
          f"({corrected / len(rows):.1%})   lower is better")
    print()


def main() -> int:
    sys.stdout.reconfigure(encoding="utf-8", errors="replace")
    print(f"\n  User study — reading {STUDY_DIR}")
    print("  " + "=" * 56)

    print("\n  PRECISION@10")
    precision_at_k(read_csv(STUDY_DIR / "ratings.csv"))

    print("  NOTIFICATION ACCEPTANCE RATE")
    notification_acceptance()

    print("  SYSTEM USABILITY SCALE")
    sus_score(read_csv(STUDY_DIR / "sus.csv"))

    print("  EXTRACTION CORRECTION RATE")
    correction_rate()

    print("  Report every figure with its sample size. At n = 10 these are "
          "indicative,\n  not significant, and saying so is worth more than "
          "a confident-looking number.\n")
    return 0


if __name__ == "__main__":
    raise SystemExit(main())
