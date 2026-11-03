"""Mood assignment: gazetteer route, SBERT route, confidence floor."""

import pytest

from app import evalset
from app.mood import DESCRIPTORS, RANKED_MOODS, MoodMapper


@pytest.fixture(scope="module")
def mapper() -> MoodMapper:
    return MoodMapper()


# --------------------------------------------------------- descriptors
def test_there_is_one_descriptor_per_mood():
    assert set(DESCRIPTORS) == set(evalset.MOOD_LABELS)


def test_neutral_is_a_fallback_not_a_candidate():
    # Leaving neutral in the ranking lets it win by being vague.
    assert "neutral" not in RANKED_MOODS
    assert len(RANKED_MOODS) == 6


def test_descriptors_describe_activities_not_music():
    # What gets embedded on the other side is an activity span, so the
    # descriptors have to live in the same space.
    for mood, text in DESCRIPTORS.items():
        assert "music" not in text.lower(), mood
        assert len(text.split()) >= 8, f"{mood} descriptor is too thin"


# ----------------------------------------------------- gazetteer route
@pytest.mark.parametrize("activity,mood", [
    ("jogging", "energetic"),
    ("cricket", "energetic"),
    ("studying", "focus"),
    ("debugging code", "focus"),
    ("reading", "calm"),
    ("painting", "calm-creative"),
    ("cooking dinner", "uplifting"),
])
def test_listed_hobbies_resolve_exactly(mapper, activity, mood):
    result = mapper.classify(activity)
    assert result.mood == mood
    assert result.source == "gazetteer"
    assert result.confidence == 1.0


def test_an_unlisted_span_falls_back_to_its_head_word(mapper):
    # "cook spicy noodles" is not listed, but "cook" is.
    result = mapper.classify("cook spicy noodles")
    assert result.mood == "uplifting"
    assert result.source == "gazetteer"


def test_the_lookup_is_case_insensitive(mapper):
    assert mapper.classify("Jogging").mood == "energetic"


# --------------------------------------------------------- SBERT route
def test_an_unlisted_hobby_gets_a_mood_from_the_descriptors(mapper):
    from app import gazetteer
    assert gazetteer.mood_for("kitesurfing") is None
    result = mapper.classify("kitesurfing")
    assert result.mood in RANKED_MOODS + ["neutral"]
    assert result.source in ("sbert", "low-confidence")


def test_scores_cover_every_ranked_mood(mapper):
    scores = mapper.scores("swimming")
    assert set(scores) == set(RANKED_MOODS)
    assert all(-1.0 <= v <= 1.0 for v in scores.values())


# ----------------------------------------------------- confidence floor
def test_a_low_score_returns_neutral_rather_than_a_guess():
    # A wrong confident mood is worse than an honest shrug: the
    # recommender would build a whole playlist on it.
    strict = MoodMapper(threshold=0.99)
    result = strict.classify("kitesurfing")
    assert result.mood == "neutral"
    assert result.source == "low-confidence"


def test_the_floor_never_overrides_a_listed_hobby():
    strict = MoodMapper(threshold=0.99)
    assert strict.classify("jogging").mood == "energetic"


def test_confidence_is_reported(mapper):
    assert mapper.classify("jogging").confidence == 1.0
    assert 0.0 <= mapper.classify("kitesurfing").confidence <= 1.0


def test_as_dict_shape(mapper):
    payload = mapper.classify("jogging").as_dict()
    assert payload == {"mood": "energetic", "confidence": 1.0,
                       "mood_source": "gazetteer"}
