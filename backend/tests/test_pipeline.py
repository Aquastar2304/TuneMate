"""Tier 1 end to end: a paragraph in, structured hobbies out.

The acceptance test for T1. If these pass, text goes in and hobbies with
moods and time windows come out, which is the whole of the NLP
contribution; phases 6 onward only build around it.
"""

import pytest

from app.pipeline import Pipeline

DEMO = ("I go jogging early in the morning. "
        "I study at night. "
        "I love painting in the afternoon.")


@pytest.fixture(scope="module")
def pipeline() -> Pipeline:
    return Pipeline()


def test_the_week_one_demo_still_works(pipeline):
    # The same three sentences slice.py prints, now through the full
    # pipeline. Section 2's expected output, unchanged.
    hobbies = pipeline.analyze(DEMO)
    assert [(h.activity, h.mood, h.start_time, h.end_time) for h in hobbies] == [
        ("jogging", "energetic", "05:30", "08:00"),
        ("study", "focus", "21:00", "23:30"),
        ("painting", "calm-creative", "13:00", "17:00"),
    ]


def test_a_paragraph_yields_one_hobby_per_sentence(pipeline):
    assert len(pipeline.analyze(DEMO)) == 3


def test_sentences_with_no_hobby_are_dropped(pipeline):
    hobbies = pipeline.analyze(
        "I tend to get up around six. I go jogging early in the morning."
    )
    assert [h.activity for h in hobbies] == ["jogging"]


def test_a_hobby_with_no_stated_time_has_no_window(pipeline):
    hobby = pipeline.analyze("I enjoy playing basketball")[0]
    assert hobby.activity == "basketball"
    assert not hobby.has_window
    assert hobby.days == "DAILY"


def test_days_survive_to_the_output(pipeline):
    hobby = pipeline.analyze("On a Sunday morning I play football")[0]
    assert hobby.days == "SUN"
    assert (hobby.start_time, hobby.end_time) == ("07:00", "11:00")


def test_the_clock_override_survives_the_whole_pipeline(pipeline):
    # The Appendix B case, end to end.
    hobby = pipeline.analyze("Gym at 6 every evening")[0]
    assert hobby.activity == "Gym"
    assert hobby.mood == "energetic"
    assert (hobby.start_time, hobby.end_time) == ("17:30", "18:30")


def test_each_time_attaches_to_its_own_activity(pipeline):
    hobbies = pipeline.analyze(
        "I study in the morning and go jogging in the evening"
    )
    windows = {h.activity: (h.start_time, h.end_time) for h in hobbies}
    assert windows.get("study") == ("07:00", "11:00")


def test_the_output_shape_matches_the_hobbies_table(pipeline):
    payload = pipeline.analyze("I go jogging early in the morning")[0].as_dict()
    assert set(payload) == {
        "activity", "mood", "confidence", "days", "start_time",
        "end_time", "time_expression", "source", "sentence",
    }


def test_empty_input_is_handled(pipeline):
    assert pipeline.analyze("") == []
    assert pipeline.analyze("   ") == []
