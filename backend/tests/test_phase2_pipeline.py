"""agreement -> reconcile -> split, driven end to end over a temp directory."""

import csv

import pytest

from app import evalset
from app.evalset import Row
from scripts import agreement, reconcile, split_eval

SENTENCES = {
    "s001": ("I go jogging early in the morning", "jogging", "energetic"),
    "s002": ("I study at night", "study", "focus"),
    "s003": ("I love painting in the afternoon", "painting", "calm-creative"),
    "s004": ("I read novels before sleeping", "read novels", "calm"),
    "s005": ("I cook dinner in the evening", "cook", "uplifting"),
    "s006": ("Gym at 6 every evening", "Gym", "energetic"),
}
WINDOWS = {
    "s001": ("05:30", "08:00"), "s002": ("21:00", "23:30"),
    "s003": ("13:00", "17:00"), "s004": ("22:00", "23:30"),
    "s005": ("17:00", "20:00"), "s006": ("17:30", "18:30"),
}


def sheet(overrides: dict[str, dict] | None = None) -> list[Row]:
    overrides = overrides or {}
    rows = []
    for row_id, (sentence, span, mood) in SENTENCES.items():
        start, end = WINDOWS[row_id]
        row = Row(id=row_id, sentence=sentence, activity_span=span,
                  time_expression="", days="DAILY",
                  start_time=start, end_time=end, mood=mood)
        for key, value in overrides.get(row_id, {}).items():
            setattr(row, key, value)
        rows.append(row)
    return rows


@pytest.fixture
def eval_dir(tmp_path, monkeypatch):
    monkeypatch.setattr(evalset, "EVAL_DIR", tmp_path)
    monkeypatch.setattr(evalset, "TUNE_FILE", tmp_path / "tune_split.csv")
    monkeypatch.setattr(evalset, "HOLDOUT_FILE", tmp_path / "holdout_split.csv")
    monkeypatch.setattr(evalset, "SEAL_FILE", tmp_path / "holdout.SEALED")
    return tmp_path


def run(module, **flags) -> int:
    argv = ["prog"]
    for key, value in flags.items():
        argv += [f"--{key.replace('_', '-')}", str(value)]
    import sys
    sys.argv = argv
    return module.main()


def test_identical_sheets_agree_perfectly_and_leave_nothing_to_reconcile(
        eval_dir, capsys):
    a, b = eval_dir / "a.csv", eval_dir / "b.csv"
    evalset.write(a, sheet())
    evalset.write(b, sheet())
    out = eval_dir / "disagreements.csv"

    assert run(agreement, a=a, b=b, out=out) == 0
    printed = capsys.readouterr().out
    assert "0 row(s) disagree" in printed

    with out.open(newline="", encoding="utf-8") as handle:
        assert list(csv.DictReader(handle)) == []


def test_a_disagreement_is_written_out_then_reconciled_and_split(eval_dir, capsys):
    a, b = eval_dir / "a.csv", eval_dir / "b.csv"
    evalset.write(a, sheet())
    # B calls the reading row calm-creative and clips one span.
    evalset.write(b, sheet({
        "s004": {"mood": "calm-creative"},
        "s003": {"activity_span": "painting in the afternoon"},
    }))
    disagreements = eval_dir / "disagreements.csv"

    assert run(agreement, a=a, b=b, out=disagreements) == 0
    assert "2 row(s) disagree" in capsys.readouterr().out

    # Unreconciled: the merge must refuse rather than guess.
    gold = eval_dir / "annotations_final.csv"
    assert run(reconcile, a=a, b=b, disagreements=disagreements, out=gold) == 1
    assert "UNRESOLVED" in capsys.readouterr().out

    _fill_reconciled(disagreements, {
        "s003": ("painting", "calm-creative", "DAILY", "13:00", "17:00"),
        "s004": ("read novels", "calm", "DAILY", "22:00", "23:30"),
    })

    assert run(reconcile, a=a, b=b, disagreements=disagreements, out=gold) == 0
    merged = {r.id: r for r in evalset.read(gold)}
    assert len(merged) == 6
    assert merged["s003"].activity_span == "painting"
    assert merged["s004"].mood == "calm"
    assert merged["s004"].notes == "reconciled"

    assert run(split_eval, gold=gold, tune_share=0.70, seed=1) == 0
    tune = evalset.read(evalset.TUNE_FILE)
    holdout = evalset.read(evalset.HOLDOUT_FILE)
    assert len(tune) + len(holdout) == 6
    assert not ({r.id for r in tune} & {r.id for r in holdout})

    seal = evalset.SEAL_FILE.read_text(encoding="utf-8")
    assert "sha256" in seal and "phase 10" in seal

    # A second split must not silently reshuffle an already-sealed set.
    assert run(split_eval, gold=gold, tune_share=0.70, seed=2) == 1


def test_split_refuses_a_gold_set_that_fails_validation(eval_dir, capsys):
    gold = eval_dir / "annotations_final.csv"
    evalset.write(gold, sheet({"s001": {"mood": "happy"}}))
    assert run(split_eval, gold=gold, tune_share=0.70, seed=1) == 1
    assert "problem(s) in the gold set" in capsys.readouterr().out


def _fill_reconciled(path, values: dict[str, tuple]) -> None:
    with path.open(newline="", encoding="utf-8-sig") as handle:
        reader = csv.DictReader(handle)
        fields = reader.fieldnames
        records = list(reader)
    for record in records:
        if record["id"] in values:
            span, mood, days, start, end = values[record["id"]]
            record.update(reconciled_span=span, reconciled_mood=mood,
                          reconciled_days=days, reconciled_start=start,
                          reconciled_end=end)
    with path.open("w", newline="", encoding="utf-8") as handle:
        writer = csv.DictWriter(handle, fieldnames=fields)
        writer.writeheader()
        writer.writerows(records)
