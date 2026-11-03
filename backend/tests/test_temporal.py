"""Temporal normalisation: clock override, fuzzy windows, days, association."""

import pytest

from app.temporal import WEEKDAYS, TemporalNormaliser


@pytest.fixture(scope="module")
def norm() -> TemporalNormaliser:
    return TemporalNormaliser()


def window(norm: TemporalNormaliser, text: str, anchor: str | None = None):
    result = norm.find(text, anchor=anchor)
    return None if result is None else (result.start, result.end)


# ------------------------------------------------- the documented cases
def test_six_every_evening_is_eighteen_hundred(norm):
    # Appendix B calls this out by name: the part of day disambiguates the
    # bare numeral, so this must not come back as 06:00.
    start, end = window(norm, "Gym at 6 every evening")
    assert start == "17:30" and end == "18:30"


def test_six_in_the_morning_stays_morning(norm):
    start, _ = window(norm, "I go running at 6 in the morning")
    assert start == "05:30"


def test_an_explicit_clock_overrides_the_fuzzy_phrase(norm):
    # "evening" alone would be 17:00-20:00; the clock narrows it.
    result = norm.find("I go to the gym in the evening after six")
    assert result.source == "clock"
    assert (result.start, result.end) == ("18:00", "19:00")


def test_before_a_clock_time_runs_up_to_it(norm):
    assert window(norm, "I finish before 9pm") == ("20:00", "21:00")


def test_a_duration_is_not_a_clock_time(norm):
    # "about two hours" must not become 14:00.
    result = norm.find("I spend about two hours on textbooks after college")
    assert result.source == "phrase"
    assert (result.start, result.end) == ("16:00", "18:00")


def test_decimal_clock_times_parse(norm):
    assert window(norm, "If I have an early class I wake up around 5.30") \
        == ("05:00", "06:00")


# ------------------------------------------------------ fuzzy windows
@pytest.mark.parametrize("text,expected", [
    ("I go jogging early in the morning", ("05:30", "08:00")),
    ("I study at night", ("21:00", "23:30")),
    ("I love painting in the afternoon", ("13:00", "17:00")),
    ("I read novels before sleeping", ("22:00", "23:30")),
    ("I code after dinner most days", ("20:00", "22:00")),
    ("I revise in the evening", ("17:00", "20:00")),
    ("I usually read online articles during lunch", ("12:00", "14:00")),
    ("I often edit my photos in the later evening", ("19:00", "21:00")),
])
def test_phrase_windows(norm, text, expected):
    assert window(norm, text) == expected


def test_the_longest_phrase_wins(norm):
    # "morning" sits inside "early in the morning" and must not win.
    assert window(norm, "I jog early in the morning") == ("05:30", "08:00")
    assert window(norm, "I jog in the morning") == ("07:00", "11:00")


def test_a_window_may_cross_midnight(norm):
    start, end = window(norm, "I plan a trip late at night")
    assert start == "22:30" and end == "00:30"


def test_a_sentence_with_no_time_yields_nothing(norm):
    assert norm.find("I enjoy playing basketball when the opportunity arises") \
        is None
    assert norm.find("I often pick up a novel when I have free time") is None


# --------------------------------------------------------------- days
def test_a_named_day_restricts_the_days(norm):
    result = norm.find("On a Sunday morning I play football")
    assert result.days_label == "SUN"
    assert (result.start, result.end) == ("07:00", "11:00")


def test_weekends_and_weekdays(norm):
    assert norm.find("I cycle on weekends in the morning").days_label == "SAT;SUN"
    assert norm.find("I study on weekdays in the evening").days_label \
        == "MON;TUE;WED;THU;FRI"


def test_a_plural_day_name_is_caught(norm):
    assert norm.find("I visit my grandparents on Sunday afternoons").days_label \
        == "SUN"


def test_no_day_named_means_daily(norm):
    result = norm.find("I read before bed")
    assert result.days_label == "DAILY"
    assert set(result.days) == set(WEEKDAYS)


def test_a_day_without_a_time_of_day_gives_no_window(norm):
    # "Every Friday" is a day, not a time - the gold rows keep the window
    # empty and put FRI in `days`.
    assert norm.find("Every Friday there is a gaming session") is None


# ------------------------------------------------- association by tree
def test_the_time_nearest_the_activity_wins(norm):
    text = "I study in the morning and go jogging in the evening"
    assert window(norm, text, anchor="jogging") == ("17:00", "20:00")
    assert window(norm, text, anchor="study") == ("07:00", "11:00")


def test_association_falls_back_safely_when_the_anchor_is_absent(norm):
    assert window(norm, "I jog in the evening", anchor="knitting") \
        == ("17:00", "20:00")


# ------------------------------------------------------------- output
def test_the_expression_is_quoted_from_the_sentence(norm):
    text = "I love painting in the afternoon"
    assert norm.find(text).expression in text


def test_as_dict_shape(norm):
    payload = norm.find("I go jogging early in the morning").as_dict()
    assert payload == {
        "time_expression": "early in the morning",
        "start_time": "05:30",
        "end_time": "08:00",
        "days": "DAILY",
        "source": "phrase",
    }
