"""Recommender: scoring maths, genre filter, diversity cap, feedback rule.

Every test builds its own small catalogue rather than reading the real
2,997 tracks, so the assertions stay exact and the suite stays fast.
"""

import math

import pytest

from app import db
from app.recommend import (
    GENRE_EXCLUSIONS,
    MAX_DISTANCE,
    EmptyCatalogue,
    Recommender,
    update_target_vector,
)


def track(track_id: int, artist: str, features: list[float],
          genre: str = "pop", title: str | None = None) -> dict:
    row = {
        "id": track_id,
        "title": title or f"Track {track_id}",
        "artist": artist,
        "genre": genre,
        "duration_ms": 200_000,
        "audio_url": None,
        "cover_url": None,
    }
    row.update(dict(zip(db.FEATURE_COLUMNS, features)))
    return row


ZERO = [0.0] * 6
ONE = [1.0] * 6
MID = [0.5] * 6


# ------------------------------------------------------------- scoring
def test_an_exact_match_scores_one():
    rec = Recommender(rows=[track(1, "A", MID)])
    assert rec.scores_for(MID)[0] == pytest.approx(1.0)


def test_the_opposite_corner_scores_zero():
    # sqrt(6) is the longest distance in a 6-dimensional unit cube.
    rec = Recommender(rows=[track(1, "A", ONE)])
    assert rec.scores_for(ZERO)[0] == pytest.approx(0.0, abs=1e-6)
    assert MAX_DISTANCE == pytest.approx(math.sqrt(6))


def test_scores_stay_inside_zero_to_one():
    rec = Recommender(rows=[track(1, "A", ZERO), track(2, "B", ONE),
                            track(3, "C", MID)])
    assert all(0.0 <= s <= 1.0 for s in rec.scores_for(MID))


def test_closer_tracks_score_higher():
    rec = Recommender(rows=[track(1, "A", [0.5] * 6), track(2, "B", [0.9] * 6)])
    scores = rec.scores_for([0.5] * 6)
    assert scores[0] > scores[1]


def test_a_wrong_sized_target_is_rejected():
    rec = Recommender(rows=[track(1, "A", MID)])
    with pytest.raises(ValueError, match="6 features"):
        rec.scores_for([0.5, 0.5])


def test_an_empty_catalogue_fails_loudly():
    """Loudly, but as an ordinary Exception.

    It used to raise SystemExit. That inherits from BaseException, so the
    API's error handlers and Starlette's ServerErrorMiddleware both missed
    it: the browser got a bodiless 500 with no CORS header and reported a
    CORS fault instead of an empty catalogue. See tests/test_seed.py.
    """
    with pytest.raises(EmptyCatalogue, match="ingest_tracks"):
        Recommender(rows=[])


# ------------------------------------------------------- genre filter
def test_energetic_excludes_ambient_and_sleep():
    # Section 5 names these two.
    assert "ambient" in GENRE_EXCLUSIONS["energetic"]
    assert "sleep" in GENRE_EXCLUSIONS["energetic"]


def test_focus_excludes_metal_and_hardcore():
    assert "metal" in GENRE_EXCLUSIONS["focus"]
    assert "hardcore" in GENRE_EXCLUSIONS["focus"]


def test_every_mood_drops_spoken_word():
    for mood, excluded in GENRE_EXCLUSIONS.items():
        assert "comedy" in excluded, mood
        assert "kids" in excluded, mood


def test_excluded_genres_do_not_come_back():
    rows = [track(1, "A", MID, genre="ambient"),
            track(2, "B", MID, genre="sleep"),
            track(3, "C", MID, genre="rock")]
    rec = Recommender(rows=rows)
    got = rec.recommend(target=MID, mood="energetic", limit=10)
    assert [t.genre for t in got] == ["rock"]


def test_the_filter_can_be_switched_off():
    rows = [track(1, "A", MID, genre="ambient")]
    rec = Recommender(rows=rows)
    assert rec.recommend(target=MID, mood="energetic", limit=10,
                         apply_genre_filter=False)


def test_filtering_everything_out_falls_back_to_the_catalogue():
    # Better to return something slightly off than an empty playlist.
    rows = [track(1, "A", MID, genre="ambient")]
    rec = Recommender(rows=rows)
    assert len(rec.recommend(target=MID, mood="energetic", limit=10)) == 1


# ----------------------------------------------------- diversity cap
def test_no_more_than_three_tracks_per_artist():
    rows = [track(i, "Same Artist", MID) for i in range(1, 11)]
    rec = Recommender(rows=rows)
    got = rec.recommend(target=MID, limit=10, seed=1)
    assert len(got) == 3


def test_the_cap_is_configurable():
    rows = [track(i, "Same Artist", MID) for i in range(1, 11)]
    rec = Recommender(rows=rows)
    assert len(rec.recommend(target=MID, limit=10, per_artist=5, seed=1)) == 5


def test_the_cap_does_not_block_different_artists():
    rows = [track(i, f"Artist {i}", MID) for i in range(1, 11)]
    rec = Recommender(rows=rows)
    assert len(rec.recommend(target=MID, limit=10, seed=1)) == 10


def test_a_short_catalogue_returns_fewer_rather_than_repeating():
    rows = [track(i, "Same Artist", MID) for i in range(1, 6)]
    rec = Recommender(rows=rows)
    got = rec.recommend(target=MID, limit=30, seed=1)
    assert len(got) == 3
    assert len({t.id for t in got}) == 3


# -------------------------------------------------------- the playlist
def test_the_same_seed_gives_the_same_order():
    rows = [track(i, f"Artist {i}", [i / 20] * 6) for i in range(1, 16)]
    rec = Recommender(rows=rows)
    first = [t.id for t in rec.recommend(target=MID, limit=10, seed=3)]
    second = [t.id for t in rec.recommend(target=MID, limit=10, seed=3)]
    assert first == second


def test_different_seeds_shuffle_within_the_pool():
    rows = [track(i, f"Artist {i}", [0.5] * 6) for i in range(1, 40)]
    rec = Recommender(rows=rows)
    a = [t.id for t in rec.recommend(target=MID, limit=10, seed=1)]
    b = [t.id for t in rec.recommend(target=MID, limit=10, seed=2)]
    assert a != b


def test_a_mood_name_resolves_through_the_profile_table():
    db.init_db()
    rows = [track(i, f"Artist {i}", [0.5] * 6) for i in range(1, 10)]
    rec = Recommender(rows=rows)
    assert rec.recommend(mood="energetic", limit=5, seed=1)


def test_an_unknown_mood_is_rejected():
    db.init_db()
    rec = Recommender(rows=[track(1, "A", MID)])
    with pytest.raises(ValueError, match="no mood profile"):
        rec.recommend(mood="euphoric")


def test_a_mood_or_a_target_is_required():
    rec = Recommender(rows=[track(1, "A", MID)])
    with pytest.raises(ValueError, match="mood or an explicit target"):
        rec.recommend()


def test_intra_list_diversity_is_zero_for_identical_tracks():
    rows = [track(i, f"Artist {i}", MID) for i in range(1, 5)]
    rec = Recommender(rows=rows)
    got = rec.recommend(target=MID, limit=4, seed=1)
    assert rec.intra_list_diversity(got) == pytest.approx(0.0)


def test_intra_list_diversity_rises_with_spread():
    rows = [track(1, "A", ZERO), track(2, "B", ONE)]
    rec = Recommender(rows=rows)
    got = rec.recommend(target=MID, limit=2, seed=1)
    assert rec.intra_list_diversity(got) == pytest.approx(math.sqrt(6))


def test_track_payload_shape():
    rec = Recommender(rows=[track(1, "A", MID)])
    payload = rec.recommend(target=MID, limit=1)[0].as_dict()
    assert set(payload) == {"id", "title", "artist", "genre", "duration_ms",
                            "audio_url", "cover_url", "score"}


# ------------------------------------------------------ feedback rule
def test_a_like_moves_the_vector_toward_the_track():
    moved = update_target_vector([0.0] * 6, [1.0] * 6, "like")
    assert moved == pytest.approx([0.05] * 6)


def test_a_full_play_counts_like_a_like():
    assert update_target_vector([0.0] * 6, ONE, "complete") == \
        pytest.approx(update_target_vector([0.0] * 6, ONE, "like"))


def test_an_early_skip_moves_away_by_half():
    moved = update_target_vector([0.5] * 6, [1.0] * 6, "skip", position_ms=5_000)
    # 0.5 + 0.05 * -0.5 * 0.5 = 0.4875
    assert moved == pytest.approx([0.4875] * 6)


def test_a_late_skip_is_ignored():
    before = [0.5] * 6
    assert update_target_vector(before, ONE, "skip", position_ms=90_000) == before


def test_a_skip_with_no_position_is_ignored():
    before = [0.5] * 6
    assert update_target_vector(before, ONE, "skip") == before


def test_the_vector_is_clamped_to_zero_one():
    moved = update_target_vector([1.0] * 6, [1.0] * 6, "like")
    assert all(0.0 <= v <= 1.0 for v in moved)
    moved = update_target_vector([0.0] * 6, [1.0] * 6, "dislike")
    assert all(v == 0.0 for v in moved)


def test_an_unknown_event_is_rejected():
    with pytest.raises(ValueError, match="unknown feedback event"):
        update_target_vector(MID, ONE, "shrug")
