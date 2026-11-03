"""Phase 10: every metric in section 13, on both splits, in one pass.

    python scripts/evaluate.py --out ../docs/evaluation-report.md

Running the held-out split needs TUNEMATE_UNSEAL_HOLDOUT=1 and is a
one-way door. Freeze every threshold first: a number reported from a set
you then tuned against is not a result, and section 13 notes examiners ask.

Both splits are reported side by side on purpose. The gap between them is
the finding - it is what the tuning split cost in optimism, and a report
that shows it reads as more careful than one that only quotes the better
number.

Precision@K and the notification acceptance rate need human judgement, so
they come from the user study rather than from here. What the study needs
is in docs/user-study.md.
"""

import argparse
import datetime as dt
import os
import statistics
import sys
from collections import Counter, defaultdict
from pathlib import Path

sys.path.insert(0, str(Path(__file__).resolve().parent.parent))

from app import db, evalset  # noqa: E402
from app.pipeline import Pipeline  # noqa: E402
from app.recommend import Recommender  # noqa: E402

TOLERANCE_MIN = 30
DEFAULT_TAG = "default window"


def tokens(span: str) -> set[str]:
    return {t.strip(".,;:!?") for t in span.lower().split() if t.strip(".,;:!?")}


def prf(hits: int, predicted: int, gold: int) -> tuple[float, float, float]:
    precision = hits / predicted if predicted else 0.0
    recall = hits / gold if gold else 0.0
    f1 = (2 * precision * recall / (precision + recall)
          if precision + recall else 0.0)
    return precision, recall, f1


def minutes(clock: str) -> int:
    hours, mins = clock.split(":")
    return int(hours) * 60 + int(mins)


def within(a: str, b: str) -> bool:
    diff = abs(minutes(a) - minutes(b))
    return min(diff, 24 * 60 - diff) <= TOLERANCE_MIN


def score_split(pipeline: Pipeline, rows: list) -> dict:
    """Extraction, temporal and mood metrics over one split."""
    exact = partial = predicted = gold_count = 0
    none_total = none_right = 0
    time_total = time_right = 0
    mood_total = mood_right = 0
    pairs: list[tuple[str, str]] = []
    errors: list[dict] = []

    for row in rows:
        found = pipeline.analyze(row.sentence)
        got = found[0] if found else None

        if not row.has_activity:
            none_total += 1
            if got is None:
                none_right += 1
            else:
                predicted += 1
                errors.append({"id": row.id, "kind": "false positive",
                               "gold": "(none)", "got": got.activity,
                               "sentence": row.sentence})
            continue

        gold_count += 1
        if got is None:
            errors.append({"id": row.id, "kind": "missed",
                           "gold": row.activity_span, "got": "(nothing)",
                           "sentence": row.sentence})
            continue

        predicted += 1
        is_exact = got.activity.lower().strip() == row.activity_span.lower().strip()
        is_partial = bool(tokens(got.activity) & tokens(row.activity_span))
        exact += is_exact
        partial += is_partial
        if not is_exact:
            errors.append({"id": row.id,
                           "kind": "span" if is_partial else "wrong span",
                           "gold": row.activity_span, "got": got.activity,
                           "sentence": row.sentence})

        # Temporal, on the rows whose sentence actually states a time.
        if row.time_expression and DEFAULT_TAG not in row.notes:
            time_total += 1
            if got.start_time and within(got.start_time, row.start_time) \
                    and within(got.end_time, row.end_time):
                time_right += 1
            else:
                errors.append({"id": row.id, "kind": "window",
                               "gold": f"{row.start_time}-{row.end_time}",
                               "got": f"{got.start_time}-{got.end_time}"
                               if got.start_time else "(none)",
                               "sentence": row.sentence})

        if row.mood:
            mood_total += 1
            verdict = pipeline.mood.classify(row.activity_span)
            mood_right += verdict.mood == row.mood
            pairs.append((row.mood, verdict.mood))
            if verdict.mood != row.mood:
                errors.append({"id": row.id, "kind": "mood", "gold": row.mood,
                               "got": verdict.mood, "sentence": row.sentence})

    ep, er, ef = prf(exact, predicted, gold_count)
    pp, pr, pf = prf(partial, predicted, gold_count)

    return {
        "sentences": len(rows),
        "with_hobby": gold_count,
        "none_rows": none_total,
        "exact": {"p": ep, "r": er, "f1": ef},
        "partial": {"p": pp, "r": pr, "f1": pf},
        "none_accuracy": none_right / none_total if none_total else 0.0,
        "temporal": {"n": time_total,
                     "accuracy": time_right / time_total if time_total else 0.0},
        "mood": {"n": mood_total,
                 "accuracy": mood_right / mood_total if mood_total else 0.0},
        "pairs": pairs,
        "errors": errors,
    }


def confusion_table(pairs: list[tuple[str, str]]) -> str:
    labels = [m for m in evalset.MOOD_LABELS if any(m in p for p in pairs)]
    table: dict[str, Counter] = defaultdict(Counter)
    for gold, predicted in pairs:
        table[gold][predicted] += 1

    head = "| gold \\ predicted | " + " | ".join(labels) + " |"
    rule = "| --- |" + " --- |" * len(labels)
    body = [f"| **{gold}** | "
            + " | ".join(str(table[gold][p] or "·") for p in labels) + " |"
            for gold in labels]
    return "\n".join([head, rule, *body])


def recommendation_metrics(recommender: Recommender) -> dict:
    moods = [r["mood"] for r in db.query(
        "SELECT mood FROM mood_profiles ORDER BY mood")]
    rows = []
    reachable: set[int] = set()
    for mood in moods:
        tracks = recommender.recommend(mood=mood, seed=7)
        reachable.update(t.id for t in tracks)
        rows.append({
            "mood": mood,
            "n": len(tracks),
            "mean_score": statistics.fmean(t.score for t in tracks) if tracks else 0,
            "diversity": recommender.intra_list_diversity(tracks),
            "artists": len({t.artist for t in tracks}),
            "playable": sum(1 for t in tracks if t.audio_url),
        })
    return {"per_mood": rows,
            "coverage": len(reachable) / len(recommender),
            "catalogue": len(recommender),
            "playable": int(recommender.playable.sum())}


def notification_metrics() -> dict:
    rows = db.query("SELECT status, response, suppression_reason "
                    "FROM notification_log")
    statuses = Counter(r["status"] for r in rows)
    responses = Counter(r["response"] for r in rows if r["response"])
    reasons = Counter(r["suppression_reason"] for r in rows
                      if r["suppression_reason"])
    answered = sum(responses.values())
    return {
        "total": len(rows),
        "statuses": statuses,
        "responses": responses,
        "reasons": reasons,
        "acceptance": responses["accepted"] / answered if answered else None,
    }


def pct(value: float) -> str:
    return f"{value:.1%}"


def render(tune: dict, hold: dict | None, rec: dict, notif: dict) -> str:
    today = dt.date.today().isoformat()
    out: list[str] = [
        "# TuneMate — evaluation report",
        "",
        f"Generated {today} by `backend/scripts/evaluate.py`. Every figure "
        "here is reproducible from the repository.",
        "",
        "## How to read this",
        "",
        "The **tuning split** is what the gazetteer, the window table and "
        "every threshold were built against, so its numbers are optimistic "
        "by construction. The **held-out split** was sealed before any "
        "tuning began and opened once, for this report. The honest figure "
        "is the held-out one; the gap between them is the cost of fitting "
        "to a development set, and is itself a result.",
        "",
    ]

    def block(name: str, split: dict) -> list[str]:
        return [
            f"### {name}",
            "",
            f"{split['sentences']} sentences — {split['with_hobby']} with a "
            f"gold hobby, {split['none_rows']} with none.",
            "",
            "| Metric | Precision | Recall | F1 | Target |",
            "| --- | --- | --- | --- | --- |",
            f"| Activity span, exact | {split['exact']['p']:.3f} | "
            f"{split['exact']['r']:.3f} | **{split['exact']['f1']:.3f}** | > 0.80 |",
            f"| Activity span, partial | {split['partial']['p']:.3f} | "
            f"{split['partial']['r']:.3f} | **{split['partial']['f1']:.3f}** | > 0.90 |",
            "",
            "| Metric | Value | n | Target |",
            "| --- | --- | --- | --- |",
            f"| Temporal window within ±30 min | "
            f"**{pct(split['temporal']['accuracy'])}** "
            f"| {split['temporal']['n']} | > 75% |",
            f"| Mood accuracy | **{pct(split['mood']['accuracy'])}** "
            f"| {split['mood']['n']} | > 70% |",
            f"| Correctly returned nothing (NONE rows) | "
            f"**{pct(split['none_accuracy'])}** | {split['none_rows']} | — |",
            "",
        ]

    out += ["## 1. NLP metrics", ""]
    out += block("Tuning split", tune)
    if hold:
        out += block("Held-out split — the reportable figures", hold)
        out += [
            "### The gap",
            "",
            "| Metric | Tuning | Held out | Change |",
            "| --- | --- | --- | --- |",
        ]
        for label, path in (("Span F1, exact", ("exact", "f1")),
                            ("Span F1, partial", ("partial", "f1"))):
            a, b = tune[path[0]][path[1]], hold[path[0]][path[1]]
            out.append(f"| {label} | {a:.3f} | {b:.3f} | {b - a:+.3f} |")
        for label, key in (("Temporal ±30 min", "temporal"),
                           ("Mood accuracy", "mood")):
            a, b = tune[key]["accuracy"], hold[key]["accuracy"]
            out.append(f"| {label} | {pct(a)} | {pct(b)} | {b - a:+.1%} |")
        a, b = tune["none_accuracy"], hold["none_accuracy"]
        out.append(f"| NONE rows correct | {pct(a)} | {pct(b)} | {b - a:+.1%} |")
        out.append("")

    pairs = (hold or tune)["pairs"]
    out += ["## 2. Mood confusion matrix", "",
            "Held-out split." if hold else "Tuning split.", "",
            confusion_table(pairs), ""]

    out += ["## 3. Recommendation metrics", "",
            f"Catalogue: {rec['catalogue']} tracks, {rec['playable']} playable "
            f"({pct(rec['playable'] / rec['catalogue'])}).",
            "",
            "| Mood | Tracks | Mean score | Intra-list diversity "
            "| Distinct artists | Playable |",
            "| --- | --- | --- | --- | --- | --- |"]
    for row in rec["per_mood"]:
        out.append(f"| {row['mood']} | {row['n']} | {row['mean_score']:.3f} "
                   f"| {row['diversity']:.3f} | {row['artists']} | "
                   f"{row['playable']}/{row['n']} |")
    out += ["",
            f"Catalogue coverage at 30 tracks per mood: "
            f"**{pct(rec['coverage'])}**.",
            "",
            "Precision@10 needs human judgement and is not computed here — "
            "see `docs/user-study.md`.", ""]

    out += ["## 4. Notification log", ""]
    if notif["total"]:
        out += [f"{notif['total']} rows logged.", "",
                "| Status | Count |", "| --- | --- |"]
        out += [f"| {k} | {v} |" for k, v in notif["statuses"].most_common()]
        if notif["reasons"]:
            out += ["", "| Suppression reason | Count |", "| --- | --- |"]
            out += [f"| {k} | {v} |" for k, v in notif["reasons"].most_common()]
        if notif["acceptance"] is not None:
            out += ["", f"Notification acceptance rate: "
                        f"**{pct(notif['acceptance'])}**."]
        else:
            out += ["", "No notification responses recorded yet. The "
                        "acceptance rate is the headline user-satisfaction "
                        "metric and comes from the user study."]
    else:
        out += ["Empty. The acceptance rate requires the user study."]
    out += [""]

    errors = (hold or tune)["errors"]
    if errors:
        out += ["## 5. Error analysis", "",
                f"Every disagreement on the "
                f"{'held-out' if hold else 'tuning'} split.", "",
                "| Row | Kind | Gold | Predicted | Sentence |",
                "| --- | --- | --- | --- | --- |"]
        for e in errors:
            sentence = e["sentence"].replace("|", "\\|")
            out.append(f"| {e['id']} | {e['kind']} | `{e['gold']}` | "
                       f"`{e['got']}` | {sentence} |")
        out += [""]
        kinds = Counter(e["kind"] for e in errors)
        out += ["Counts by kind: "
                + ", ".join(f"{k} ({v})" for k, v in kinds.most_common()), ""]

    out += [
        "## 6. Threats to validity",
        "",
        "- **The evaluation set was annotated with model assistance** and "
        "reviewed by the author, so the κ reported in phase 2 is annotation "
        "consistency between two passes, not inter-annotator agreement "
        "between two people.",
        "- **The gazetteer and the window table were written by the same "
        "author as the gold labels**, so agreement between system and gold "
        "is higher than it would be against an independent annotator.",
        "- **The temporal metric rests on a minority of rows** — only the "
        "sentences that state a time are scored.",
        "- **Audio features for Jamendo tracks are borrowed**, not computed, "
        "by nearest genre and duration match (section 7).",
        "",
    ]
    return "\n".join(out)


def main() -> int:
    parser = argparse.ArgumentParser(
        description=__doc__,
        formatter_class=argparse.RawDescriptionHelpFormatter)
    parser.add_argument("--out", help="write the markdown report here")
    parser.add_argument("--skip-holdout", action="store_true",
                        help="tuning split only, leaving the seal untouched")
    args = parser.parse_args()

    pipeline = Pipeline()
    tune = score_split(pipeline, evalset.load_tune())

    hold = None
    if not args.skip_holdout:
        if os.getenv(evalset.UNSEAL_ENV) != "1":
            raise SystemExit(
                "The held-out split is sealed.\n"
                "Freeze every threshold first, then run with "
                f"{evalset.UNSEAL_ENV}=1. Opening it is a one-way door: a "
                "number reported from a set you later tuned against is not "
                "a result.")
        hold = score_split(pipeline, evalset.load_holdout())

    rec = recommendation_metrics(Recommender())
    notif = notification_metrics()
    report = render(tune, hold, rec, notif)

    if args.out:
        path = Path(args.out)
        path.parent.mkdir(parents=True, exist_ok=True)
        path.write_text(report + "\n", encoding="utf-8")
        print(f"wrote {path}")
    else:
        sys.stdout.reconfigure(encoding="utf-8", errors="replace")
        print(report)
    return 0


if __name__ == "__main__":
    raise SystemExit(main())
