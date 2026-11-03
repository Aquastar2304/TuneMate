"""The Jamendo bridge: genre normalisation and nearest-feature matching.

No network: the matching is pure functions over rows, which is why it
lives in app/jamendo.py rather than in the ingestion script.
"""

import pytest

from app import db
from app.jamendo import (
    GENRE_ALIASES,
    build_index,
    normalise_genres,
    to_track_row,
)


def catalogue_row(track_id, genre, duration_ms, features, source="kaggle"):
    row = {"id": track_id, "source": source, "title": f"T{track_id}",
           "artist": "A", "genre": genre, "duration_ms": duration_ms,
           "audio_url": None, "cover_url": None}
    row.update(dict(zip(db.FEATURE_COLUMNS, features)))
    return row


ROCK_SHORT = [0.1] * 6
ROCK_LONG = [0.9] * 6
JAZZ = [0.5] * 6


@pytest.fixture
def index():
    return build_index(rows=[
        catalogue_row(1, "rock", 120_000, ROCK_SHORT),
        catalogue_row(2, "rock", 400_000, ROCK_LONG),
        catalogue_row(3, "jazz", 200_000, JAZZ),
    ])


def jamendo_track(**overrides):
    track = {"id": "999", "name": "A Song", "artist_name": "Someone",
             "duration": 130, "audio": "https://example.org/a.mp3",
             "image": "https://example.org/a.jpg",
             "musicinfo": {"tags": {"genres": ["rock"]}}}
    track.update(overrides)
    return track


# ------------------------------------------------------ genre mapping
def test_jamendo_tags_map_onto_catalogue_genre_names():
    assert normalise_genres(["hiphop"]) == ["hip-hop"]
    assert normalise_genres(["songwriter"]) == ["singer-songwriter"]
    assert normalise_genres(["world"]) == ["world-music"]


def test_an_exact_name_needs_no_alias():
    assert normalise_genres(["rock", "jazz"]) == ["rock", "jazz"]


def test_normalisation_is_case_and_spacing_insensitive():
    assert normalise_genres([" Hip Hop "]) == ["hip-hop"]
    assert normalise_genres(["DRUM_N_BASS"]) == ["drum-and-bass"]


def test_duplicates_collapse_and_order_is_kept():
    assert normalise_genres(["rock", "classicrock", "jazz"]) == ["rock", "jazz"]


def test_no_tags_is_not_an_error():
    assert normalise_genres(None) == []
    assert normalise_genres([]) == []


def test_every_alias_target_is_lowercase():
    assert all(v == v.lower() for v in GENRE_ALIASES.values())


# ---------------------------------------------------- nearest matching
def test_the_closest_duration_within_the_genre_wins(index):
    features, matched = index.nearest(["rock"], 130_000)
    assert matched == "rock"
    assert features == ROCK_SHORT          # 120s is nearer than 400s


def test_a_long_track_matches_the_long_one(index):
    features, _ = index.nearest(["rock"], 390_000)
    assert features == ROCK_LONG


def test_the_first_known_genre_picks_the_pool(index):
    # "metalcore" is not in this catalogue, so jazz decides.
    _, matched = index.nearest(["metalcore", "jazz"], 200_000)
    assert matched == "jazz"


def test_an_unknown_genre_falls_back_to_the_whole_catalogue(index):
    features, matched = index.nearest(["polka"], 125_000)
    assert matched == "any"
    assert features == ROCK_SHORT          # nearest by duration overall


def test_a_missing_duration_still_returns_features(index):
    features, _ = index.nearest(["rock"], None)
    assert len(features) == 6


def test_bridged_rows_are_never_bridged_from():
    # Bridging from a bridged row copies a copy. db.catalogue() must
    # select `source` for this guard to fire at all.
    built = build_index(rows=[
        catalogue_row(1, "rock", 120_000, ROCK_SHORT),
        catalogue_row(2, "rock", 121_000, ROCK_LONG, source="jamendo"),
    ])
    assert len(built.everything) == 1


def test_an_empty_catalogue_fails_loudly():
    with pytest.raises(SystemExit, match="ingest_tracks"):
        build_index(rows=[])


# ------------------------------------------------------------ row build
def test_a_track_becomes_a_row_with_borrowed_features(index):
    row = to_track_row(jamendo_track(), index)
    assert row["source"] == "jamendo"
    assert row["source_id"] == "999"
    assert row["audio_url"] == "https://example.org/a.mp3"
    assert row["duration_ms"] == 130_000
    assert [row[c] for c in db.FEATURE_COLUMNS] == ROCK_SHORT


def test_the_stored_genre_is_the_catalogue_name(index):
    # The recommender's per-mood genre filters match on catalogue names,
    # so storing Jamendo's own tag would quietly break them.
    row = to_track_row(jamendo_track(
        musicinfo={"tags": {"genres": ["hiphop"]}}), index)
    assert row["genre"] in (None, "any") or row["genre"] == "hip-hop"


def test_a_track_with_no_stream_is_refused(index):
    assert to_track_row(jamendo_track(audio=""), index) is None


def test_a_track_with_no_title_or_artist_is_refused(index):
    assert to_track_row(jamendo_track(name=""), index) is None
    assert to_track_row(jamendo_track(artist_name="  "), index) is None


def test_the_cover_falls_back_to_the_album_image(index):
    row = to_track_row(jamendo_track(image="", album_image="https://x.test/c.jpg"),
                       index)
    assert row["cover_url"] == "https://x.test/c.jpg"
