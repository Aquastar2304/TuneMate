"""Validation rules and the holdout seal."""

import pytest

from app import evalset
from app.evalset import Row


def row(**kwargs) -> Row:
    base = dict(id="s001", sentence="I go jogging early in the morning",
                activity_span="jogging", time_expression="early in the morning",
                days="DAILY", start_time="05:30", end_time="08:00",
                mood="energetic")
    base.update(kwargs)
    return Row(**base)


def problems(*rows) -> list[str]:
    return [p.column for p in evalset.validate(list(rows)).problems]


def test_a_well_formed_row_passes():
    assert evalset.validate([row()]).ok


def test_mood_must_be_one_of_the_seven():
    assert "mood" in problems(row(mood="happy"))
    assert evalset.validate([row(mood="calm-creative")]).ok


def test_span_must_appear_in_its_own_sentence():
    # Gold spans that cannot be located make span F1 meaningless.
    assert "activity_span" in problems(row(activity_span="swimming"))


def test_time_expression_must_appear_in_its_own_sentence():
    assert "time_expression" in problems(row(time_expression="at dawn"))


def test_clock_times_must_be_zero_padded_24_hour():
    assert "start_time" in problems(row(start_time="5:30"))
    assert "end_time" in problems(row(end_time="25:00"))


def test_a_window_needs_both_ends():
    assert "start_time" in problems(row(end_time=""))


def test_a_time_expression_without_a_window_is_flagged():
    assert "start_time" in problems(row(start_time="", end_time=""))


def test_a_hobby_with_no_stated_time_is_legal():
    assert evalset.validate([row(
        sentence="I paint whenever I get time",
        activity_span="paint", time_expression="",
        start_time="", end_time="", mood="calm-creative",
    )]).ok


def test_none_rows_must_be_empty_everywhere_else():
    none_row = row(sentence="I wake up at 7 and check my phone",
                   activity_span="NONE", time_expression="",
                   start_time="", end_time="", mood="")
    assert evalset.validate([none_row]).ok
    assert "mood" in problems(row(activity_span="NONE", time_expression="",
                                  start_time="", end_time="", mood="calm"))


def test_duplicate_and_empty_ids_are_caught():
    assert "id" in problems(row(), row())
    assert "id" in problems(row(id=""))


def test_days_accept_daily_and_explicit_weekdays():
    assert evalset.validate([row(days="SAT;SUN")]).ok
    assert "days" in problems(row(days="SUNDAY"))


def test_day_set_expands_daily():
    assert row().day_set() == set(evalset.WEEKDAYS)
    assert row(days="MON;WED").day_set() == {"MON", "WED"}


def test_minutes_conversion():
    assert evalset.minutes("06:30") == 390
    assert evalset.minutes("00:00") == 0


def test_round_trip_through_csv(tmp_path):
    path = tmp_path / "sheet.csv"
    evalset.write(path, [row(), row(id="s002", activity_span="jogging")])
    assert [r.id for r in evalset.read(path)] == ["s001", "s002"]


def test_reading_a_sheet_with_missing_columns_fails_loudly(tmp_path):
    path = tmp_path / "bad.csv"
    path.write_text("id,sentence\ns001,I go jogging\n", encoding="utf-8")
    with pytest.raises(SystemExit, match="missing columns"):
        evalset.read(path)


def test_holdout_is_sealed(tmp_path, monkeypatch):
    path = tmp_path / "holdout_split.csv"
    evalset.write(path, [row()])
    monkeypatch.setattr(evalset, "HOLDOUT_FILE", path)
    monkeypatch.delenv(evalset.UNSEAL_ENV, raising=False)

    with pytest.raises(evalset.HoldoutSealed):
        evalset.load_holdout()

    assert len(evalset.load_holdout(unseal=True)) == 1
    monkeypatch.setenv(evalset.UNSEAL_ENV, "1")
    assert len(evalset.load_holdout()) == 1


def test_blank_rows_are_work_in_progress_not_errors():
    blank = Row(id="s009", sentence="I go jogging", activity_span="")
    assert evalset.validate([blank], require_complete=False).ok
    assert not evalset.validate([blank]).ok
