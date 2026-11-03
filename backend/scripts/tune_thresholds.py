"""Tune the phase 3-5 thresholds together, on the tuning split only.

    python scripts/tune_thresholds.py

Section 11, phase 5: "tune every threshold in phases 3 to 5 together,
against the tuning split only". They interact - raising the extraction
threshold drops marginal spans, which changes which activities the mood
mapper ever sees - so sweeping them one at a time finds the wrong pair.

Read-only. It prints the grid and names the best pair; editing
SIMILARITY_THRESHOLD and MOOD_THRESHOLD is a deliberate human step, so a
tuning run can never silently change the pipeline.

The held-out split is never loaded here. Tuning against the set you report
accuracy on invalidates the number.
"""

import argparse
import sys
from pathlib import Path

sys.path.insert(0, str(Path(__file__).resolve().parent.parent))

from app import evalset  # noqa: E402
from app.extract import SIMILARITY_THRESHOLD  # noqa: E402
from app.mood import MOOD_THRESHOLD  # noqa: E402
from app.pipeline import Pipeline  # noqa: E402


def evaluate(pipeline: Pipeline, rows: list) -> dict:
    """Extraction F1, NONE accuracy and mood accuracy in one pass."""
    exact = predicted = gold_count = 0
    none_total = none_right = 0
    mood_total = mood_right = 0

    for row in rows:
        hobbies = pipeline.analyze(row.sentence)
        got = hobbies[0] if hobbies else None

        if not row.has_activity:
            none_total += 1
            none_right += got is None
            if got is not None:
                predicted += 1
            continue

        gold_count += 1
        if got is not None:
            predicted += 1
            if got.activity.lower().strip() == row.activity_span.lower().strip():
                exact += 1
            if row.mood:
                mood_total += 1
                mood_right += got.mood == row.mood

    precision = exact / predicted if predicted else 0.0
    recall = exact / gold_count if gold_count else 0.0
    f1 = (2 * precision * recall / (precision + recall)
          if precision + recall else 0.0)

    return {
        "f1": f1,
        "none": none_right / none_total if none_total else 0.0,
        "mood": mood_right / mood_total if mood_total else 0.0,
    }


def main() -> int:
    parser = argparse.ArgumentParser(
        description=__doc__,
        formatter_class=argparse.RawDescriptionHelpFormatter,
    )
    parser.add_argument("--extraction", default="0.30,0.38,0.42,0.46,0.55",
                        help="comma-separated SBERT floors for stage 2")
    parser.add_argument("--mood", default="0.20,0.25,0.30,0.35,0.40",
                        help="comma-separated cosine floors for stage 4")
    args = parser.parse_args()

    extraction_grid = [float(v) for v in args.extraction.split(",")]
    mood_grid = [float(v) for v in args.mood.split(",")]

    rows = evalset.load_tune()
    # One pipeline, thresholds swapped in place: rebuilding it per cell
    # would reload spaCy and SBERT for every combination.
    pipeline = Pipeline()

    print(f"\n  Joint threshold sweep - tuning split, {len(rows)} sentences")
    print(f"  {len(extraction_grid)} x {len(mood_grid)} combinations")
    print("  " + "-" * 62)
    print(f"  {'extract':>8} {'mood':>6} {'span F1':>9} {'NONE':>8}"
          f" {'mood acc':>9} {'combined':>9}")

    best = None
    for extraction_threshold in extraction_grid:
        pipeline.extractor.threshold = extraction_threshold
        for mood_threshold in mood_grid:
            pipeline.mood.threshold = mood_threshold
            result = evaluate(pipeline, rows)
            # Equal weight: a pipeline that extracts well but moods badly is
            # no more useful than the reverse.
            combined = (result["f1"] + result["none"] + result["mood"]) / 3
            marker = ""
            if best is None or combined > best[0]:
                best = (combined, extraction_threshold, mood_threshold, result)
                marker = "  <-"
            print(f"  {extraction_threshold:>8.2f} {mood_threshold:>6.2f}"
                  f" {result['f1']:>9.3f} {result['none']:>8.3f}"
                  f" {result['mood']:>9.3f} {combined:>9.3f}{marker}")

    combined, extraction_threshold, mood_threshold, result = best
    print("  " + "-" * 62)
    print(f"  best: extraction {extraction_threshold:.2f}, "
          f"mood {mood_threshold:.2f}  (combined {combined:.3f})")
    print(f"        span F1 {result['f1']:.3f}   NONE {result['none']:.3f}"
          f"   mood {result['mood']:.3f}")
    print(f"  in use now: extraction {SIMILARITY_THRESHOLD:.2f}, "
          f"mood {MOOD_THRESHOLD:.2f}")
    if (extraction_threshold, mood_threshold) != (SIMILARITY_THRESHOLD,
                                                  MOOD_THRESHOLD):
        print("\n  To adopt these, edit SIMILARITY_THRESHOLD in app/extract.py")
        print("  and MOOD_THRESHOLD in app/mood.py, then re-run the gates.")
    else:
        print("  The values in use are already the best on this grid.")
    print()
    return 0


if __name__ == "__main__":
    raise SystemExit(main())
