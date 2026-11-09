"""The committed catalogue seed, and the empty-catalogue failure mode.

Both of these are regression tests for the bug that made the deployed
"Create My Playlist" button report "Cannot reach the server":

1. The tracks table arrived empty on the host, because *.db is excluded
   from git and the image and the free tier has no shell to seed from.
2. An empty table raised SystemExit, which inherits from BaseException, so
   Starlette's ServerErrorMiddleware never caught it. uvicorn emitted a
   bare plain-text 500 from outside the ASGI app, CORSMiddleware never saw
   the response, and the browser blamed a missing CORS header.
"""

import gzip

import pytest

from app import db, seed
from app.recommend import EmptyCatalogue, Recommender


# ------------------------------------------------------------ the seed file
def test_seed_file_ships_with_the_code():
    """It must be committed: the host cannot build the catalogue itself."""
    assert seed.SEED_FILE.exists(), (
        f"{seed.SEED_FILE} is missing - run scripts/export_seed.py")


def test_seed_header_matches_what_insert_tracks_expects():
    with gzip.open(seed.SEED_FILE, "rb") as handle:
        header = handle.readline().decode("utf-8").strip().split(",")

    expected = [
        "source", "source_id", "title", "artist", "genre", "duration_ms",
        *db.FEATURE_COLUMNS, "audio_url", "cover_url",
    ]
    assert header == expected


def test_seed_rows_are_typed_and_playable():
    rows = seed.read_seed()
    assert len(rows) > 1000, "the seed should carry the real catalogue"

    for row in rows[:50]:
        assert isinstance(row["title"], str) and row["title"]
        assert isinstance(row["duration_ms"], (int, type(None)))
        for column in db.FEATURE_COLUMNS:
            value = row[column]
            assert isinstance(value, float), f"{column} is {type(value)}"
            assert 0.0 <= value <= 1.0, f"{column} out of range: {value}"

    playable = [r for r in rows if r["audio_url"]]
    assert playable, "no streamable tracks in the seed"
    assert all(r["audio_url"].startswith("http") for r in playable)


# --------------------------------------------------- seeding into a database
def test_seeding_fills_an_empty_table_and_is_idempotent():
    db.init_db()
    before = db.query("SELECT COUNT(*) AS n FROM tracks")[0]["n"]

    added = seed.seed_tracks_if_empty()
    after = db.query("SELECT COUNT(*) AS n FROM tracks")[0]["n"]

    if before:
        # Another module seeded first; the guard must then do nothing.
        assert added == 0
        assert after == before
    else:
        assert added > 0
        assert after == added

    # Re-running never duplicates, whatever the starting state.
    assert seed.seed_tracks_if_empty() == 0
    assert db.query("SELECT COUNT(*) AS n FROM tracks")[0]["n"] == after


def test_a_missing_seed_is_logged_not_raised(tmp_path, monkeypatch):
    """The API must still boot when the seed is absent."""
    monkeypatch.setattr(seed, "SEED_FILE", tmp_path / "absent.csv.gz")
    monkeypatch.setattr(db, "query", lambda *a, **k: [{"n": 0}])
    assert seed.seed_tracks_if_empty() == 0


# -------------------------------------------------- the empty-catalogue error
def test_empty_catalogue_raises_a_catchable_exception():
    """Not SystemExit: that bypasses the error handlers and the CORS layer."""
    with pytest.raises(EmptyCatalogue) as caught:
        Recommender(rows=[])

    error = caught.value
    assert isinstance(error, Exception)
    assert not isinstance(error, (SystemExit, KeyboardInterrupt))
    assert error.status == 503
    assert error.code == "CATALOGUE_EMPTY"


def test_empty_catalogue_is_caught_by_except_exception():
    """`except Exception` must catch it, the way Starlette does."""
    try:
        Recommender(rows=[])
    except Exception as exc:                      # noqa: BLE001 - the point
        assert isinstance(exc, EmptyCatalogue)
    else:
        pytest.fail("Recommender(rows=[]) did not raise")


# ------------------------------------------- the response the browser sees
def test_confirm_on_an_empty_catalogue_answers_503_with_cors_headers(
        monkeypatch):
    """The exact bug: the client must get JSON and a CORS header, not a
    bodiless 500 that the browser misreports as a CORS failure."""
    from fastapi.testclient import TestClient

    from app import config, routers
    from app.main import app

    origin = config.ALLOWED_ORIGINS.split(",")[0].strip()

    def no_catalogue():
        raise EmptyCatalogue()

    monkeypatch.setattr(routers, "get_recommender", no_catalogue)

    with TestClient(app) as client:
        registered = client.post("/api/v1/auth/register", json={
            "email": "seedcheck@tunemate.dev",
            "password": "a-good-password",
            "display_name": "Seed Check",
            "timezone": "Asia/Kolkata",
        })
        assert registered.status_code == 201, registered.text
        headers = {
            "Authorization": f"Bearer {registered.json()['access_token']}",
            "Origin": origin,
        }

        response = client.post("/api/v1/hobbies/confirm", headers=headers, json={
            "hobbies": [{
                "activity": "running", "mood": "energetic", "confidence": 1.0,
                "days": ["DAILY"], "start_time": "06:00", "end_time": "07:00",
                "source_sentence": "I run at six.", "notifications_on": True,
            }],
            "raw_text": "I run at six.",
        })

    assert response.status_code == 503
    assert response.json()["error"]["code"] == "CATALOGUE_EMPTY"
    # The header that was missing in production.
    assert response.headers["access-control-allow-origin"] == origin
