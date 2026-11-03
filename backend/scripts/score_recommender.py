"""Phase 6 gate: latency and the recommendation metrics from section 13.

    python scripts/score_recommender.py
    python scripts/score_recommender.py --show energetic

Phase gate: given a mood string, 30 plausible tracks in under 200 ms.

Reported per mood:
  mean cosine score      how close the returned tracks sit to the target
  intra-list diversity   mean pairwise distance inside the playlist,
                         which guards against 30 near-identical songs
  distinct artists       the per-artist cap doing its job
  coverage               share of the catalogue reachable across all moods

Precision@10 is not here: section 13 is explicit that it needs human
judgement, so it belongs to the phase 10 user study.
"""

import argparse
import sys
import time
from pathlib import Path

sys.path.insert(0, str(Path(__file__).resolve().parent.parent))

from app import db  # noqa: E402
from app.recommend import DEFAULT_LIMIT, Recommender  # noqa: E402

LATENCY_BUDGET_MS = 200


def main() -> int:
    # The catalogue holds accented and non-Latin titles. The Windows console
    # defaults to cp1252 and raises on them, so print replacements rather
    # than losing the whole report to one song title.
    if hasattr(sys.stdout, "reconfigure"):
        sys.stdout.reconfigure(encoding="utf-8", errors="replace")

    parser = argparse.ArgumentParser(
        description=__doc__,
        formatter_class=argparse.RawDescriptionHelpFormatter,
    )
    parser.add_argument("--limit", type=int, default=DEFAULT_LIMIT)
    parser.add_argument("--show", help="print the playlist for one mood")
    parser.add_argument("--seed", type=int, default=7)
    args = parser.parse_args()

    start = time.perf_counter()
    recommender = Recommender()
    load_ms = (time.perf_counter() - start) * 1000

    moods = [r["mood"] for r in db.query(
        "SELECT mood FROM mood_profiles ORDER BY mood")]

    print(f"\n  Recommender - {len(recommender)} tracks, "
          f"loaded in {load_ms:.0f} ms")
    print("  " + "-" * 66)
    print(f"  {'mood':<15}{'n':>4}{'mean score':>12}{'diversity':>11}"
          f"{'artists':>9}{'ms':>8}")

    reachable: set[int] = set()
    worst_ms = 0.0
    for mood in moods:
        began = time.perf_counter()
        tracks = recommender.recommend(mood=mood, limit=args.limit,
                                       seed=args.seed)
        elapsed = (time.perf_counter() - began) * 1000
        worst_ms = max(worst_ms, elapsed)

        reachable.update(t.id for t in tracks)
        mean_score = sum(t.score for t in tracks) / len(tracks) if tracks else 0
        diversity = recommender.intra_list_diversity(tracks)
        artists = len({t.artist for t in tracks})

        print(f"  {mood:<15}{len(tracks):>4}{mean_score:>12.3f}"
              f"{diversity:>11.3f}{artists:>9}{elapsed:>8.1f}")

    # Coverage over a wider pool, since 30 per mood can only ever reach a
    # few hundred tracks.
    wide: set[int] = set()
    for mood in moods:
        wide.update(t.id for t in recommender.recommend(
            mood=mood, limit=200, pool=400, per_artist=200, seed=args.seed))

    print("  " + "-" * 66)
    print(f"  slowest query        {worst_ms:.1f} ms"
          f"   budget {LATENCY_BUDGET_MS} ms"
          f"   {'PASS' if worst_ms < LATENCY_BUDGET_MS else 'fail'}")
    print(f"  coverage, 30/mood    {len(reachable)}/{len(recommender)}"
          f"  ({len(reachable) / len(recommender):.1%})")
    print(f"  coverage, 200/mood   {len(wide)}/{len(recommender)}"
          f"  ({len(wide) / len(recommender):.1%})")

    if args.show:
        tracks = recommender.recommend(mood=args.show, limit=args.limit,
                                       seed=args.seed)
        print(f"\n  {args.show} - {len(tracks)} tracks")
        print("  " + "-" * 66)
        for track in tracks:
            print(f"  {track.score:.3f}  {track.title[:34]:<35}"
                  f"{track.artist[:20]:<21}{track.genre}")

    print()
    return 0 if worst_ms < LATENCY_BUDGET_MS else 1


if __name__ == "__main__":
    raise SystemExit(main())
