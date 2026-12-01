"""TuneMate 2.0, Phase 1b: which tracks may be kept for offline listening.

What must hold:
- Jamendo (Creative Commons) and the reviewed regional catalogue
  (Wikimedia Commons, Internet Archive) may be saved;
- Audius may not: its artists keep their rights and its API covers
  streaming only;
- a track with no audio is never downloadable;
- a regional recording marked downloadable: false in the reviewed file
  is not offered, even though its source normally is;
- the flag reaches every listing, not only the regional pages.
"""

import json

import pytest
from fastapi.testclient import TestClient

from app import db, regional
from app.main import app

API = "/api/v1"


def test_rule_by_source():
    assert regional.download_allowed("jamendo", True)
    assert regional.download_allowed("wikimedia", True)
    assert regional.download_allowed("archive", True)
    assert not regional.download_allowed("audius", True)
    assert not regional.download_allowed("kaggle", True)
    assert not regional.download_allowed(None, True)
    assert not regional.download_allowed("jamendo", False)          # nothing to save
    assert not regional.download_allowed("archive", True, {"downloadable": 0})
    assert regional.download_allowed("archive", True, {"downloadable": 1})


@pytest.fixture(scope="module")
def client():
    db.init_db()
    with TestClient(app) as test_client:
        yield test_client


def _track(source, n, audio=True):
    return {"source": source, "source_id": f"DL-{source}-{n}", "title": f"Offline Test {source} {n}",
            "artist": "Test Artist", "genre": "pop", "duration_ms": 200_000,
            **{c: 0.5 for c in db.FEATURE_COLUMNS},
            "audio_url": f"https://audio.invalid/{source}/{n}.mp3" if audio else None}


@pytest.fixture(scope="module")
def tracks(client, tmp_path_factory):
    db.insert_tracks([_track("jamendo", 1), _track("audius", 1), _track("jamendo", 2, audio=False)])
    # Two regional recordings, one of which the reviewers marked as not for saving.
    entry = lambda n, **x: {
        "source": "archive", "source_id": f"DL-ARCHIVE-{n}", "title": f"Offline Test archive {n}",
        "artist": "Field Recordist", "duration_ms": 180_000,
        "audio_url": f"https://archive.invalid/{n}.mp3", "license": "CC BY-NC-ND 4.0",
        "license_url": "https://creativecommons.org/licenses/by-nc-nd/4.0/",
        "attribution_url": f"https://archive.org/details/dl-{n}", "credit": "Field Recordist, CC BY-NC-ND 4.0",
        "language": ["hi"], "region": [], "style": ["folk"], "evidence": "test", **x}
    path = tmp_path_factory.mktemp("dl") / "tracks.json"
    path.write_text(json.dumps({"version": 1, "tracks": [entry(1), entry(2, downloadable=False)],
                                "withdrawn": []}), encoding="utf-8")
    regional.load_regional_catalogue(path, force=True)
    return {r["source_id"]: r["id"] for r in db.query(
        "SELECT id, source_id FROM tracks WHERE source_id LIKE ?", ("DL-%",))}


_N = iter(range(10_000))


def _auth(client):
    r = client.post(f"{API}/auth/register", json={
        "email": f"offline{next(_N)}@downloads.tunemate.dev",
        "password": "a-good-password", "display_name": "Asha", "timezone": "Asia/Kolkata"})
    assert r.status_code == 201, r.text
    return {"Authorization": f"Bearer {r.json()['access_token']}"}


def test_flag_reaches_liked_songs(client, tracks):
    auth = _auth(client)
    for key, track_id in tracks.items():
        if key != "DL-jamendo-2":                 # no audio: not likeable
            assert client.put(f"{API}/library/likes/{track_id}", headers=auth).status_code == 204
    liked = {t["title"]: t for t in client.get(f"{API}/library/likes", headers=auth).json()}
    assert liked["Offline Test jamendo 1"]["downloadable"] is True
    assert liked["Offline Test audius 1"]["downloadable"] is False
    assert liked["Offline Test archive 1"]["downloadable"] is True
    assert liked["Offline Test archive 2"]["downloadable"] is False       # reviewers said no


def test_flag_reaches_search(client, tracks):
    auth = _auth(client)
    found = {t["title"]: t for t in client.get(f"{API}/search", headers=auth,
                                                 params={"q": "Offline Test"}).json()}
    assert found["Offline Test jamendo 1"]["downloadable"] is True
    assert found["Offline Test audius 1"]["downloadable"] is False
    if "Offline Test jamendo 2" in found:
        assert found["Offline Test jamendo 2"]["downloadable"] is False


def test_a_new_loader_version_reapplies_the_same_file(client, tracks, tmp_path, monkeypatch):
    """Production loaded the catalogue before downloads existed; the same
    file must be applied again once, by the new rules."""
    path = tmp_path / "tracks.json"
    path.write_text(json.dumps({"version": 1, "tracks": [{
        "source": "archive", "source_id": "DL-ARCHIVE-1", "title": "Offline Test archive 1",
        "artist": "Field Recordist", "duration_ms": 180_000, "audio_url": "https://archive.invalid/1.mp3",
        "license": "CC BY 4.0", "attribution_url": "https://archive.org/details/dl-1",
        "credit": "Field Recordist, CC BY 4.0", "style": ["folk"]}], "withdrawn": []}), encoding="utf-8")
    assert regional.load_regional_catalogue(path) == 1
    assert regional.load_regional_catalogue(path) == 0                # unchanged: skipped
    monkeypatch.setattr(regional, "LOADER_VERSION", "test-next")
    assert regional.load_regional_catalogue(path) == 1                # new rules: applied again
