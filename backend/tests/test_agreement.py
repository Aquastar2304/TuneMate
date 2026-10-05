"""Cohen's kappa, span overlap, window tolerance and the stratified split."""

import pytest

from app.evalset import Row
from scripts.agreement import cohens_kappa, span_overlap, windows_agree
from scripts.split_eval import stratified_split


def row(**kwargs) -> Row:
    base = dict(id="s001", sentence="x", activity_span="jogging",
                days="DAILY", start_time="06:00", end_time="07:00",
                mood="energetic")
    base.update(kwargs)
    return Row(**base)


# ---------------------------------------------------------------- kappa
def test_perfect_agreement_is_one():
    kappa, observed, n = cohens_kappa([("a", "a"), ("b", "b"), ("a", "a"), ("b", "b")])
    assert kappa == pytest.approx(1.0)
    assert observed == 1.0
    assert n == 4


def test_chance_level_agreement_is_about_zero():
    pairs = [("a", "a"), ("a", "b"), ("b", "a"), ("b", "b")]
    kappa, _, _ = cohens_kappa(pairs)
    assert kappa == pytest.approx(0.0)


def test_kappa_punishes_agreement_that_a_dominant_label_explains():
    # 9/10 raw agreement, but both annotators said "a" almost always.
    pairs = [("a", "a")] * 9 + [("a", "b")]
    kappa, observed, _ = cohens_kappa(pairs)
    assert observed == pytest.approx(0.9)
    assert kappa < 0.2          # this is exactly why we report kappa, not raw


def test_kappa_is_undefined_when_one_label_is_used_throughout():
    kappa, observed, _ = cohens_kappa([("a", "a")] * 5)
    assert kappa != kappa       # NaN
    assert observed == 1.0


def test_empty_input_does_not_divide_by_zero():
    kappa, observed, n = cohens_kappa([])
    assert n == 0
    assert kappa != kappa and observed != observed


# ----------------------------------------------------------- span overlap
def test_span_overlap_is_jaccard_over_tokens():
    assert span_overlap("jogging", "jogging") == 1.0
    assert span_overlap("go jogging", "jogging") == pytest.approx(0.5)
    assert span_overlap("jogging", "painting") == 0.0


def test_span_overlap_ignores_case():
    assert span_overlap("Gym", "gym") == 1.0


# --------------------------------------------------------------- windows
def test_windows_within_tolerance_agree():
    assert windows_agree(row(), row(start_time="06:20", end_time="07:25"))


def test_windows_outside_tolerance_disagree():
    assert not windows_agree(row(), row(start_time="08:00", end_time="09:00"))


def test_a_window_against_no_window_disagrees():
    assert not windows_agree(row(), row(start_time="", end_time=""))


def test_two_missing_windows_agree():
    blank = row(start_time="", end_time="")
    assert windows_agree(blank, blank)


# ----------------------------------------------------------------- split
def _gold(n_per_mood: int) -> list[Row]:
    moods = ["energetic", "focus", "calm", "calm-creative", "uplifting"]
    return [
        row(id=f"s{i:03d}", mood=mood)
        for i, mood in enumerate(
            [m for m in moods for _ in range(n_per_mood)], start=1
        )
    ]


def test_split_is_roughly_seventy_thirty():
    tune, holdout = stratified_split(_gold(20), 0.70, seed=1)
    assert len(tune) + len(holdout) == 100
    assert 68 <= len(tune) <= 72


def test_split_keeps_every_mood_on_both_sides():
    tune, holdout = stratified_split(_gold(20), 0.70, seed=1)
    assert {r.mood for r in tune} == {r.mood for r in holdout}


def test_split_is_a_partition_with_no_leakage():
    gold = _gold(20)
    tune, holdout = stratified_split(gold, 0.70, seed=1)
    tune_ids, holdout_ids = {r.id for r in tune}, {r.id for r in holdout}
    assert not (tune_ids & holdout_ids)
    assert tune_ids | holdout_ids == {r.id for r in gold}


def test_split_is_deterministic_for_a_given_seed():
    first = stratified_split(_gold(20), 0.70, seed=7)[0]
    second = stratified_split(_gold(20), 0.70, seed=7)[0]
    assert [r.id for r in first] == [r.id for r in second]


def test_a_rare_mood_still_reaches_the_holdout():
    gold = _gold(20) + [row(id="s101", mood="melancholic"),
                        row(id="s102", mood="melancholic")]
    tune, holdout = stratified_split(gold, 0.70, seed=1)
    assert any(r.mood == "melancholic" for r in holdout)
    assert any(r.mood == "melancholic" for r in tune)
