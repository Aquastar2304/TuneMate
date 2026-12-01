"""TuneMate 2.0: regional music.

What must hold:
- the reviewed file is applied once, re-applied only when it changes, and
  entries that break the rules (no https audio, unknown source, no tags,
  unknown tag values) never get in;
- a withdrawn recording disappears everywhere;
- counts are real: every state is listed, a state with no songs says 0;
- filters by state, language and style combine; a language never puts a
  song in a state;
- every regional track carries its licence and credit, wherever it is
  listed (browse, likes, shared playlists);
- "Regional for you" uses only the listener's own answers, never repeats
  a song across sections, and leaves out empty sections.

The suite shares one database with other modules, and the real regional
file may also be loaded there, so counts are compared before and after.
"""

import json

import pytest
from fastapi.testclient import TestClient

from app import db, regional
from app.main import app

API = "/api/v1"


def _entry(n, **extra):
    base = {
        "source": "wikimedia", "source_id": f"TEST-{n}",
        "title": f"Regional Test Song {n}", "artist": f"Test Singer {n}",
        "duration_ms": 180_000, "audio_url": f"https://audio.invalid/regional/{n}.mp3",
        "license": "CC BY-SA 4.0",
        "license_url": "https://creativecommons.org/licenses/by-sa/4.0/",
        "attribution_url": f"https://commons.wikimedia.org/wiki/File:Test_{n}.ogg",
        "credit": f"Test Singer {n}, CC BY-SA 4.0, via Wikimedia Commons",
        "language": [], "region": [], "style": [], "evidence": "test fixture",
    }
    return {**base, **extra}


SAMPLE = {
    "version": 1,
    "tracks": [
        _entry(1, language=["kn"], region=["IN-KA"], style=["folk"]),
        _entry(2, language=["kn"], region=["IN-KA"], style=["devotional"]),
        _entry(3, language=["ta"], style=["classical"]),               # Tamil, no state
        _entry(4, language=["bn"], region=["IN-WB"], style=["folk"]),
        _entry(5, source="archive", language=["zxx"], style=["instrumental"]),
        # Must be refused:
        _entry(6, audio_url="http://insecure.invalid/6.mp3", language=["kn"]),
        _entry(7, source="youtube", language=["kn"]),
        _entry(8),                                                       # no tags at all
        _entry(9, language=["klingon"], region=["IN-XX"], style=["opera"]),
    ],
    "withdrawn": [],
}


@pytest.fixture(scope="module")
def client():
    db.init_db()
    with TestClient(app) as test_client:
        yield test_client


@pytest.fixture(scope="module")
def baseline(client):
    """Counts before the sample goes in (the real file may be loaded too)."""
    return {"regions": regional.tag_counts("region"),
            "languages": regional.tag_counts("language"),
            "total": regional.count_tracks()}


@pytest.fixture(scope="module")
def loaded(client, baseline, tmp_path_factory):
    path = tmp_path_factory.mktemp("regional") / "tracks.json"
    path.write_text(json.dumps(SAMPLE), encoding="utf-8")
    applied = regional.load_regional_catalogue(path, force=True)
    return {"path": path, "applied": applied}


_N = iter(range(10_000))


def _account(client, prefs=None) -> dict:
    r = client.post(f"{API}/auth/register", json={
        "email": f"reg{next(_N)}@regional.tunemate.dev", "password": "a-good-password",
        "display_name": "Ravi", "timezone": "Asia/Kolkata"})
    assert r.status_code == 201, r.text
    auth = {"Authorization": f"Bearer {r.json()['access_token']}"}
    if prefs:
        assert client.patch(f"{API}/me/preferences", headers=auth, json=prefs).status_code == 200
    return auth


def _id(n):
    return db.query("SELECT id FROM tracks WHERE source_id = ?", (f"TEST-{n}",))[0]["id"]


def _titles(page):
    return {t["title"] for t in page["tracks"] if t["title"].startswith("Regional Test")}


# ------------------------------------------------------------- loading
def test_only_valid_entries_are_applied(loaded):
    assert loaded["applied"] == 5
    for bad in (6, 7, 8, 9):
        assert db.query("SELECT 1 FROM tracks WHERE source_id = ?", (f"TEST-{bad}",)) == []


def test_tags_and_licence_are_stored(loaded):
    tags = regional.tags_for([_id(1)])[_id(1)]
    assert tags == {"language": ["kn"], "region": ["IN-KA"], "style": ["folk"]}
    lic = regional.licences_for([_id(1)])[_id(1)]
    assert lic["license"] == "CC BY-SA 4.0" and "Wikimedia" in lic["credit"]


def test_unchanged_file_is_skipped_and_changed_file_is_applied(loaded):
    path = loaded["path"]
    assert regional.load_regional_catalogue(path) == 0          # same hash
    changed = json.loads(path.read_text(encoding="utf-8"))
    changed["tracks"][0]["title"] = "Regional Test Song 1 (corrected)"
    path.write_text(json.dumps(changed), encoding="utf-8")
    assert regional.load_regional_catalogue(path) == 5
    assert db.query("SELECT title FROM tracks WHERE id = ?",
                    (_id(1),))[0]["title"] == "Regional Test Song 1 (corrected)"


# ----------------------------------------------------------- overview
def test_overview_lists_every_state_with_real_counts(client, loaded, baseline):
    auth = _account(client)
    body = client.get(f"{API}/regional/IN/overview", headers=auth).json()
    regions = {r["code"]: r["tracks"] for r in body["regions"]}
    assert len(regions) == 36                                     # zeros included
    assert regions["IN-KA"] == baseline["regions"].get("IN-KA", 0) + 2
    assert regions["IN-WB"] == baseline["regions"].get("IN-WB", 0) + 1
    assert regions["IN-TN"] == baseline["regions"].get("IN-TN", 0)   # Tamil ≠ Tamil Nadu
    assert body["total"] == baseline["total"] + 5
    langs = {l["key"]: l["tracks"] for l in body["languages"]}
    assert langs["kn"] == baseline["languages"].get("kn", 0) + 2


def test_overview_for_one_state_counts_only_its_songs(client, loaded):
    auth = _account(client)
    body = client.get(f"{API}/regional/IN/overview", headers=auth,
                      params={"region": "IN-WB"}).json()
    langs = {l["key"]: l["tracks"] for l in body["languages"]}
    assert langs.get("bn", 0) >= 1 and "kn" not in langs         # Kannada songs are in Karnataka
    # Every chip finds exactly the songs it says it has.
    for kind, items in (("language", body["languages"]), ("style", body["styles"])):
        for item in items:
            page = client.get(f"{API}/regional/IN/tracks", headers=auth,
                              params={"region": "IN-WB", kind: item["key"], "limit": 1}).json()
            assert page["total"] == item["tracks"], (kind, item)
    assert len(body["regions"]) == 36                              # the map stays national
    assert client.get(f"{API}/regional/IN/overview", headers=auth,
                      params={"region": "US-CA"}).status_code == 422


def test_unknown_country_is_404(client, loaded):
    auth = _account(client)
    assert client.get(f"{API}/regional/US/overview", headers=auth).status_code == 404


def test_regional_needs_a_session(client):
    assert client.get(f"{API}/regional/IN/overview").status_code == 401
    assert client.get(f"{API}/regional/for-you").status_code == 401


# ------------------------------------------------------------ filters
def test_filters_combine(client, loaded):
    auth = _account(client)
    get = lambda **p: client.get(f"{API}/regional/IN/tracks", headers=auth,
                                 params={"q": "Regional Test", **p}).json()
    assert _titles(get(region="IN-KA")) == {"Regional Test Song 1 (corrected)",
                                            "Regional Test Song 2"}
    assert _titles(get(region="IN-KA", style="devotional")) == {"Regional Test Song 2"}
    assert _titles(get(language="ta")) == {"Regional Test Song 3"}
    assert _titles(get(region="IN-TN")) == set()                  # no evidence of state
    assert _titles(get(style="folk")) == {"Regional Test Song 1 (corrected)",
                                          "Regional Test Song 4"}


def test_pages_and_totals(client, loaded):
    auth = _account(client)
    first = client.get(f"{API}/regional/IN/tracks", headers=auth,
                       params={"q": "Regional Test", "limit": 2}).json()
    second = client.get(f"{API}/regional/IN/tracks", headers=auth,
                        params={"q": "Regional Test", "limit": 2, "offset": 2}).json()
    assert first["total"] == 5 and len(first["tracks"]) == 2
    assert not ({t["id"] for t in first["tracks"]} & {t["id"] for t in second["tracks"]})


@pytest.mark.parametrize("bad", [{"region": "IN-XX"}, {"region": "US-CA"},
                                 {"language": "xx"}, {"style": "opera"}])
def test_unknown_filters_are_refused(client, loaded, bad):
    auth = _account(client)
    r = client.get(f"{API}/regional/IN/tracks", headers=auth, params=bad)
    assert r.status_code == 422, (bad, r.text)


def test_every_regional_track_carries_its_credit_and_tags(client, loaded):
    auth = _account(client)
    page = client.get(f"{API}/regional/IN/tracks", headers=auth,
                      params={"q": "Regional Test Song 4"}).json()
    track = page["tracks"][0]
    assert track["regions"] == ["IN-WB"] and track["languages"] == ["bn"]
    assert track["credit"].endswith("via Wikimedia Commons")
    assert track["attribution_url"].startswith("https://commons.wikimedia.org/")
    assert track["playable"] is True


# ------------------------------------------------------------- search
def test_search_finds_states_and_songs(client, loaded):
    auth = _account(client)
    body = client.get(f"{API}/regional/IN/search", headers=auth, params={"q": "karna"}).json()
    assert [r["code"] for r in body["regions"]] == ["IN-KA"]
    body = client.get(f"{API}/regional/IN/search", headers=auth,
                      params={"q": "Test Singer 3"}).json()
    assert [t["title"] for t in body["tracks"]] == ["Regional Test Song 3"]


# ------------------------------------------------------- credits elsewhere
def test_credit_follows_the_track_into_likes_and_shared_playlists(client, loaded):
    auth = _account(client)
    track_id = _id(4)
    client.put(f"{API}/library/likes/{track_id}", headers=auth)
    liked = client.get(f"{API}/library/likes", headers=auth).json()
    assert liked[0]["credit"] and liked[0]["liked"] is True
    made = client.post(f"{API}/library/playlists", headers=auth, json={"name": "Bengal"}).json()
    client.post(f"{API}/library/playlists/{made['id']}/tracks", headers=auth,
                json={"track_ids": [track_id]})
    token = client.post(f"{API}/library/playlists/{made['id']}/share",
                        headers=auth).json()["token"]
    shared = client.get(f"{API}/shared/{token}").json()
    assert shared["tracks"][0]["credit"].startswith("Test Singer 4")


# -------------------------------------------------------- for you
def test_for_you_uses_only_the_listeners_answers(client, loaded):
    auth = _account(client, {"region_code": "IN-KA", "languages": ["kn", "ta"],
                             "regional_styles": ["folk"]})
    sections = client.get(f"{API}/regional/for-you", headers=auth).json()
    keys = [s["key"] for s in sections]
    assert keys[0] == "region:IN-KA"                          # home state first
    assert "language:ta" in keys and "style:folk" in keys
    seen = [t["id"] for s in sections for t in s["tracks"]]
    assert len(seen) == len(set(seen))                        # no repeats across sections
    assert all(s["reason"] for s in sections)


def test_for_you_is_empty_without_answers(client, loaded):
    auth = _account(client)
    assert client.get(f"{API}/regional/for-you", headers=auth).json() == []


def test_for_you_leaves_out_empty_sections(client, loaded):
    auth = _account(client, {"region_code": "IN-LD", "languages": ["sat"]})
    keys = [s["key"] for s in client.get(f"{API}/regional/for-you", headers=auth).json()]
    if not regional.count_tracks(region="IN-LD"):
        assert "region:IN-LD" not in keys
    if not regional.count_tracks(language="sat"):
        assert "language:sat" not in keys


# ----------------------------------------------------------- withdrawn
def test_a_withdrawn_recording_disappears(client, loaded):
    path = loaded["path"]
    data = json.loads(path.read_text(encoding="utf-8"))
    data["tracks"] = [t for t in data["tracks"] if t["source_id"] != "TEST-5"]
    data["withdrawn"] = [{"source": "archive", "source_id": "TEST-5"}]
    path.write_text(json.dumps(data), encoding="utf-8")
    regional.load_regional_catalogue(path)
    row = db.query("SELECT audio_url FROM tracks WHERE source_id = 'TEST-5'")[0]
    assert row["audio_url"] is None
    assert regional.tags_for([_id(5)]) == {}
    auth = _account(client)
    page = client.get(f"{API}/regional/IN/tracks", headers=auth,
                      params={"language": "zxx", "q": "Regional Test"}).json()
    assert _titles(page) == set()
