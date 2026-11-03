"""The cleaning rules in scripts/ingest_tracks.py behave as documented."""

import pandas as pd
import pytest

from app import db
from conftest import FIXTURES
from scripts import ingest_tracks as ingest

CSV = FIXTURES / "sample_tracks.csv"


@pytest.fixture(scope="module")
def cleaned() -> pd.DataFrame:
    frame = pd.read_csv(CSV)
    cols = ingest.resolve_columns(frame)
    return ingest.clean(frame, cols, limit=0, seed=42)


def test_kaggle_column_names_resolve():
    cols = ingest.resolve_columns(pd.read_csv(CSV))
    assert cols["title"] == "track_name"
    assert cols["artist"] == "artists"
    assert cols["genre"] == "track_genre"


def test_missing_required_column_is_a_clear_error():
    frame = pd.read_csv(CSV).drop(columns=["energy"])
    with pytest.raises(SystemExit, match="energy"):
        ingest.resolve_columns(frame)


def test_bad_rows_are_dropped(cleaned):
    titles = set(cleaned["title"])
    assert "Zero Tempo" not in titles          # tempo == 0
    assert "Missing Energy" not in titles      # NaN feature
    assert "Two Second Sting" not in titles    # 2 s, below the 30 s floor
    assert len(cleaned) == 10                  # 14 rows in, 4 dropped


def test_duplicate_title_artist_pairs_are_collapsed(cleaned):
    pairs = list(zip(cleaned["title"], cleaned["artist"]))
    assert len(pairs) == len(set(pairs))


def test_tempo_is_normalised_to_the_unit_range(cleaned):
    row = cleaned[cleaned["title"] == "Morning Sprint"].iloc[0]
    assert row["tempo_n"] == pytest.approx(168.0 / 250.0)
    assert cleaned["tempo_n"].between(0, 1).all()


def test_limit_samples_down(cleaned):
    frame = pd.read_csv(CSV)
    cols = ingest.resolve_columns(frame)
    assert len(ingest.clean(frame, cols, limit=5, seed=42)) <= 5


def count_tracks() -> int:
    return db.query("SELECT COUNT(*) AS n FROM tracks")[0]["n"]


def test_rows_load_into_the_tracks_table(cleaned):
    # Counted as deltas, not absolutes: the whole suite shares one
    # throwaway database, and other modules seed tracks of their own.
    db.init_db()
    before = count_tracks()

    inserted = db.insert_tracks(ingest.to_rows(cleaned))
    assert inserted == 10
    assert count_tracks() == before + 10

    # Re-running must not duplicate: (source, source_id) is unique.
    db.insert_tracks(ingest.to_rows(cleaned))
    assert count_tracks() == before + 10

    null_clause = " OR ".join(f"{c} IS NULL" for c in db.FEATURE_COLUMNS)
    assert db.query(
        f"SELECT COUNT(*) AS n FROM tracks WHERE {null_clause}")[0]["n"] == 0

    ids, matrix = db.feature_matrix()
    assert len(ids) == count_tracks()
    assert all(len(v) == 6 for v in matrix)
    assert all(0.0 <= x <= 1.0 for v in matrix for x in v)
