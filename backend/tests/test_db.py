"""The schema creates cleanly and the seed data is present."""

from app import db


def test_init_creates_every_table():
    db.init_db()
    names = {r["name"] for r in db.query(
        "SELECT name FROM sqlite_master WHERE type='table'"
    )}
    assert {"users", "hobbies", "tracks", "playlists", "feedback",
            "notification_log", "mood_profiles"} <= names


def test_init_is_idempotent():
    db.init_db()
    db.init_db()
    assert db.query("SELECT COUNT(*) AS n FROM mood_profiles")[0]["n"] == 7


def test_seven_mood_profiles_match_the_documentation():
    db.init_db()
    assert db.mood_vector("energetic") == [0.60, 0.85, 0.70, 0.75, 0.10, 0.10]
    assert db.mood_vector("focus") == [0.35, 0.30, 0.45, 0.30, 0.50, 0.85]
    assert db.mood_vector("nonexistent") is None


def test_feature_vector_order_is_the_documented_one():
    assert db.FEATURE_COLUMNS == (
        "tempo_n", "energy", "valence",
        "danceability", "acousticness", "instrumentalness",
    )
