"""The Audius bridge, tested offline with tracks shaped like the API."""

from app import audius
from app.jamendo import FeatureIndex

FEATURES = [0.4, 0.6, 0.5, 0.55, 0.3, 0.2]
INDEX = FeatureIndex(by_genre={"hip-hop": [(200_000, FEATURES)]},
                     everything=[(200_000, FEATURES)])


def track(**over):
    base = {"id": "AbC12", "title": "Night &amp; Day", "duration": 214,
            "genre": "Hip-Hop/Rap", "bpm": 125.0, "is_streamable": True,
            "is_stream_gated": False, "user": {"name": "Some Artist"},
            "artwork": {"480x480": "https://img.invalid/a.jpg"}}
    base.update(over)
    return base


def test_a_normal_track_becomes_a_playable_row():
    row = audius.to_track_row(track(), INDEX)
    assert row["source"] == "audius" and row["source_id"] == "AbC12"
    assert row["title"] == "Night & Day"               # entities decoded
    assert row["genre"] == "hip-hop"                   # mapped to the catalogue
    assert row["duration_ms"] == 214_000
    assert row["audio_url"] == ("https://api.audius.co/v1/tracks/AbC12/stream"
                                "?app_name=TuneMate")
    assert row["cover_url"].endswith("a.jpg")


def test_tempo_is_measured_and_the_rest_borrowed():
    row = audius.to_track_row(track(bpm=125.0), INDEX)
    assert row["tempo_n"] == 0.5                       # 125 / 250
    assert [row[k] for k in ("energy", "valence", "danceability",
                             "acousticness", "instrumentalness")] == FEATURES[1:]


def test_gated_or_unstreamable_tracks_are_refused():
    assert audius.to_track_row(track(is_stream_gated=True), INDEX) is None
    assert audius.to_track_row(track(is_streamable=False), INDEX) is None


def test_podcasts_and_odd_lengths_are_refused():
    assert audius.to_track_row(track(genre="Podcasts"), INDEX) is None
    assert audius.to_track_row(track(duration=30), INDEX) is None       # too short
    assert audius.to_track_row(track(duration=3600), INDEX) is None     # a DJ mix


def test_an_unknown_genre_still_gets_features():
    row = audius.to_track_row(track(genre="Moombahcore"), INDEX)
    assert row is not None and row["genre"] == "moombahcore"
