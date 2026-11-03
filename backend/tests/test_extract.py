"""Activity extraction: the gazetteer, the fallback and the SBERT filter.

The extractor loads spaCy and SBERT once per module, which costs a few
seconds; every test shares that one instance.
"""

import pytest

from app import gazetteer
from app.extract import ActivityExtractor


@pytest.fixture(scope="module")
def extractor() -> ActivityExtractor:
    return ActivityExtractor()


def span(extractor: ActivityExtractor, text: str) -> str:
    results = extractor.extract(text)
    return results[0].span if results else ""


# ------------------------------------------------------------- gazetteer
def test_gazetteer_is_the_documented_size():
    # Section 11 asks for a 300-term gazetteer.
    assert gazetteer.size() >= 300


def test_every_term_maps_to_a_real_mood():
    from app import evalset
    assert set(gazetteer.TERM_MOOD.values()) <= set(evalset.MOOD_LABELS)


def test_terms_are_stored_lowercased_and_unique():
    assert all(t == t.lower() for t in gazetteer.TERM_MOOD)
    flat = [t.lower() for terms in gazetteer.TERMS.values() for t in terms]
    assert len(flat) == len(set(flat)), "a term is listed under two moods"


def test_routine_self_care_is_not_in_the_gazetteer():
    # These produce false positives on the NONE rows, which are what keep
    # precision measurable.
    for term in ("tea", "class", "breakfast", "phone", "shower", "music"):
        assert gazetteer.mood_for(term) is None


def test_mood_lookup():
    assert gazetteer.mood_for("jogging") == "energetic"
    assert gazetteer.mood_for("JOGGING") == "energetic"
    assert gazetteer.mood_for("tightrope walking") is None


# ------------------------------------------------------ layer 1: ruler
def test_listed_hobbies_are_found(extractor):
    assert span(extractor, "I go jogging every day") == "jogging"
    assert span(extractor, "I play cricket with my friends") == "cricket"


def test_the_longest_listed_phrase_wins(extractor):
    # `cook dinner` beats `cook`, because the gold spans keep an object
    # that changes which music suits the activity.
    assert span(extractor, "I typically cook dinner with my family") == "cook dinner"


def test_determiners_are_not_swallowed(extractor):
    assert span(extractor, "I go to the gym in the evening") == "gym"


def test_the_main_clause_beats_a_subordinate_one(extractor):
    # Without the clause test this returns "traveling".
    assert span(extractor, "While traveling I often play mobile games") \
        == "mobile games"


# -------------------------------------------------- layer 2: fallback
def test_an_unlisted_hobby_still_comes_through(extractor):
    assert gazetteer.mood_for("woodcarving") is None
    got = span(extractor, "I enjoy woodcarving on quiet evenings")
    assert got, "the dependency fallback returned nothing"


def test_a_fallback_hit_is_labelled_as_such(extractor):
    results = extractor.extract("I enjoy woodcarving on quiet evenings")
    assert results[0].source == "dependency"


def test_a_gazetteer_hit_scores_one(extractor):
    results = extractor.extract("I go jogging every day")
    assert results[0].source == "gazetteer"
    assert results[0].score == 1.0


# ---------------------------------------------- layer 3: SBERT filter
def test_routine_self_care_yields_nothing(extractor):
    assert span(extractor, "I tend to get up around six") == ""
    assert span(extractor, "Typically I will look at my phone when I wake up") == ""


def test_listening_to_music_is_not_itself_a_hobby(extractor):
    # The music is the output, not the activity to soundtrack.
    assert span(extractor, "I usually listen to something peaceful before bed") == ""
    assert span(extractor, "I love exploring new music and new artists") == ""


def test_a_word_that_only_modifies_a_noun_is_rejected(extractor):
    # "relaxing" is in the gazetteer but here it describes the music.
    assert span(extractor, "I listen to relaxing music at night") == ""


def test_similarity_scoring_ranks_hobbies_above_chores(extractor):
    assert extractor.hobby_likeness("kayaking") > \
        extractor.hobby_likeness("renewing my passport")


def test_raising_the_threshold_rejects_more():
    strict = ActivityExtractor(threshold=0.99)
    assert strict.extract("I enjoy woodcarving on quiet evenings") == []


# -------------------------------------------------------------- output
def test_several_sentences_give_several_extractions(extractor):
    results = extractor.extract(
        "I go jogging early in the morning. I study at night."
    )
    assert [r.span for r in results] == ["jogging", "study"]


def test_the_span_is_a_verbatim_quote_from_the_sentence(extractor):
    text = "I typically cook dinner with my family"
    result = extractor.extract(text)[0]
    assert text[result.start_char:result.end_char] == result.span


def test_mood_comes_back_with_a_listed_hobby(extractor):
    assert extractor.extract("I go jogging")[0].mood == "energetic"
    assert extractor.extract("I study at night")[0].mood == "focus"
