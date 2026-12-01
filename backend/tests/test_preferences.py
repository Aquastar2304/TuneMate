"""TuneMate 2.0, phase 1: onboarding answers and listening history.

What must hold:
- answers are saved step by step, only the fields sent change, and a
  half-finished onboarding resumes where it stopped;
- onboarding is marked finished once, and /auth/me reports it;
- only known keys are accepted; a state must be in the chosen country;
- plays are stored once (retries are harmless), capped at the track's
  length, and impossible ones are dropped;
- the under-18 group and anyone with personalisation off have nothing
  recorded, including the recently-played list;
- clearing history removes plays but keeps likes and preferences;
- one listener can never read or change another's answers or history.
"""

from datetime import datetime, timedelta, timezone

import pytest
from fastapi.testclient import TestClient

from app import db, preferences
from app.main import app

API = "/api/v1"


def _seed() -> list[int]:
    rows = []
    for i in range(6):
        rows.append({
            "source": "preftest", "source_id": f"P{i}",
            "title": f"Pref Song {i}", "artist": f"Pref Artist {i}",
            "genre": "folk", "duration_ms": 200_000,
            **dict(zip(db.FEATURE_COLUMNS, [0.5] * 6)),
            "audio_url": f"https://audio.invalid/pref/{i}.mp3",
            "cover_url": None,
        })
    db.insert_tracks(rows)
    return [r["id"] for r in db.query(
        "SELECT id FROM tracks WHERE source = 'preftest' ORDER BY id")]


@pytest.fixture(scope="module")
def client():
    db.init_db()
    with TestClient(app) as test_client:
        yield test_client


@pytest.fixture(scope="module")
def tracks(client) -> list[int]:
    return _seed()


_COUNTER = iter(range(10_000))


def _account(client) -> dict:
    email = f"user{next(_COUNTER)}@pref.tunemate.dev"
    r = client.post(f"{API}/auth/register", json={
        "email": email, "password": "a-good-password",
        "display_name": "Asha", "timezone": "Asia/Kolkata"})
    assert r.status_code == 201, r.text
    return {"Authorization": f"Bearer {r.json()['access_token']}"}


def _iso(delta_seconds: int = -60) -> str:
    moment = datetime.now(timezone.utc) + timedelta(seconds=delta_seconds)
    return moment.isoformat().replace("+00:00", "Z")


def _event(track_id: int, client_id: str, **extra) -> dict:
    return {"client_id": client_id, "track_id": track_id, "started_at": _iso(),
            "seconds": 120, "outcome": "complete", **extra}


# ----------------------------------------------------------- reference
def test_reference_lists_are_public_and_complete(client):
    r = client.get(f"{API}/reference")
    assert r.status_code == 200
    body = r.json()
    assert [a["key"] for a in body["age_groups"]] == [
        "under_18", "18_24", "25_34", "35_44", "45_54", "55_plus"]
    states = body["regions"]["IN"]
    assert len(states) == 36                      # 28 states + 8 union territories
    assert sum(1 for s in states if s["type"] == "state") == 28
    assert {"IN-KA", "IN-TG", "IN-KL", "IN-WB"} <= {s["code"] for s in states}
    assert {"kn", "te", "ta", "ml", "hi", "en"} <= {l["code"] for l in body["languages"]}


# ------------------------------------------------- onboarding answers
def test_new_account_has_no_answers_and_onboarding_not_done(client):
    auth = _account(client)
    assert client.get(f"{API}/auth/me", headers=auth).json()["onboarding_completed"] is False
    prefs = client.get(f"{API}/me/preferences", headers=auth).json()
    assert prefs["onboarding_completed"] is False
    assert prefs["languages"] == [] and prefs["age_group"] is None
    assert prefs["personalisation_effective"] is True


def test_steps_save_partially_and_resume(client):
    auth = _account(client)
    step1 = client.patch(f"{API}/me/preferences", headers=auth, json={
        "age_group": "25_34", "region_code": "IN-KA", "city": "  Mysuru  ",
        "languages": ["kn", "en", "kn"], "onboarding_step": 1})
    assert step1.status_code == 200, step1.text
    body = step1.json()
    assert body["country"] == "IN"                 # set from the state
    assert body["city"] == "Mysuru"                # trimmed
    assert body["languages"] == ["kn", "en"]       # de-duplicated, order kept
    assert body["onboarding_step"] == 1 and body["onboarding_completed"] is False

    # Step 2 sends only its own fields; step 1's answers stay.
    step2 = client.patch(f"{API}/me/preferences", headers=auth, json={
        "genres": ["folk", "indie"], "regional_styles": ["folk", "devotional"],
        "artists": ["  Some Band ", "some band", ""], "onboarding_step": 2}).json()
    assert step2["languages"] == ["kn", "en"] and step2["region_code"] == "IN-KA"
    assert step2["artists"] == ["Some Band"]
    assert step2["onboarding_step"] == 2

    # Coming back later: GET shows exactly where they were.
    again = client.get(f"{API}/me/preferences", headers=auth).json()
    assert again["onboarding_step"] == 2 and again["genres"] == ["folk", "indie"]


def test_finishing_marks_onboarding_done_once(client):
    auth = _account(client)
    client.patch(f"{API}/me/preferences", headers=auth, json={
        "listening_times": ["morning", "late_night"],
        "listening_contexts": ["study"], "complete": True})
    assert client.get(f"{API}/auth/me", headers=auth).json()["onboarding_completed"] is True
    # Editing later (from Profile) keeps it done and keeps the answers.
    edited = client.patch(f"{API}/me/preferences", headers=auth,
                          json={"listening_times": ["evening"]}).json()
    assert edited["onboarding_completed"] is True
    assert edited["listening_contexts"] == ["study"]


def test_skipping_everything_still_completes(client):
    auth = _account(client)
    r = client.patch(f"{API}/me/preferences", headers=auth, json={"complete": True})
    assert r.status_code == 200 and r.json()["onboarding_completed"] is True
    assert r.json()["languages"] == []


def test_null_clears_one_answer_only(client):
    auth = _account(client)
    client.patch(f"{API}/me/preferences", headers=auth,
                 json={"city": "Kochi", "region_code": "IN-KL", "languages": ["ml"]})
    cleared = client.patch(f"{API}/me/preferences", headers=auth, json={"city": None}).json()
    assert cleared["city"] is None and cleared["region_code"] == "IN-KL"
    assert cleared["languages"] == ["ml"]


def test_clearing_the_country_clears_the_state(client):
    auth = _account(client)
    client.patch(f"{API}/me/preferences", headers=auth, json={"region_code": "IN-TN"})
    body = client.patch(f"{API}/me/preferences", headers=auth, json={"country": None}).json()
    assert body["country"] is None and body["region_code"] is None


@pytest.mark.parametrize("bad", [
    {"age_group": "child"},
    {"region_code": "IN-XX"},
    {"country": "ZZ"},
    {"languages": ["klingon"]},
    {"genres": ["polka-metal"]},
    {"listening_times": ["noon"]},
    {"listening_contexts": ["sleep"]},
    {"regional_styles": ["opera"]},
    {"onboarding_step": 9},
    {"artists": ["x" * 81]},
    {"city": "y" * 81},
])
def test_unknown_or_oversized_answers_are_refused(client, bad):
    auth = _account(client)
    r = client.patch(f"{API}/me/preferences", headers=auth, json=bad)
    assert r.status_code == 422, (bad, r.text)


def test_preferences_need_a_session(client):
    assert client.get(f"{API}/me/preferences").status_code == 401
    assert client.patch(f"{API}/me/preferences", json={"complete": True}).status_code == 401
    assert client.delete(f"{API}/me/listening-history").status_code == 401


def test_too_many_artists_are_refused(client):
    auth = _account(client)
    many = [f"Artist {i}" for i in range(preferences.MAX_ARTISTS + 1)]
    assert client.patch(f"{API}/me/preferences", headers=auth,
                        json={"artists": many}).status_code == 422


# ------------------------------------------------------ listening events
def test_plays_are_stored_once_and_summed(client, tracks):
    auth = _account(client)
    batch = {"events": [_event(tracks[0], "evt-aaaa-0001"),
                        _event(tracks[1], "evt-aaaa-0002", outcome="skip", seconds=8)]}
    first = client.post(f"{API}/me/listening-events", headers=auth, json=batch).json()
    assert first == {"received": 2, "stored": 2, "reason": None}
    # The same upload again (a retry after a lost reply) stores nothing new.
    again = client.post(f"{API}/me/listening-events", headers=auth, json=batch).json()
    assert again["stored"] == 0
    totals = client.get(f"{API}/me/preferences", headers=auth).json()["listening"]
    assert totals["plays"] == 2 and totals["seconds"] == 128


def test_seconds_are_capped_at_the_track_length(client, tracks):
    auth = _account(client)
    client.post(f"{API}/me/listening-events", headers=auth, json={"events": [
        _event(tracks[2], "evt-cap-00001", seconds=4 * 60 * 60)]})
    totals = client.get(f"{API}/me/preferences", headers=auth).json()["listening"]
    assert totals["seconds"] == 200 + 30           # 200 s track + slack


def test_impossible_plays_are_dropped(client, tracks):
    auth = _account(client)
    result = client.post(f"{API}/me/listening-events", headers=auth, json={"events": [
        _event(999_999, "evt-drop-0001"),                                   # no such track
        {**_event(tracks[0], "evt-drop-0002"), "started_at": _iso(3600)},   # future
        {**_event(tracks[0], "evt-drop-0003"),
         "started_at": _iso(-40 * 24 * 3600)},                             # too old
        _event(tracks[0], "evt-drop-0004"),                                 # fine
    ]}).json()
    assert result["received"] == 4 and result["stored"] == 1


@pytest.mark.parametrize("bad", [
    {"outcome": "loved"},
    {"seconds": -1},
    {"client_id": "x"},
    {"started_at": "2026-12-01T10:00:00"},          # no timezone
    {"context": "drop table;"},
])
def test_malformed_plays_are_refused(client, tracks, bad):
    auth = _account(client)
    r = client.post(f"{API}/me/listening-events", headers=auth,
                    json={"events": [{**_event(tracks[0], "evt-bad-00001"), **bad}]})
    assert r.status_code == 422, (bad, r.text)


def test_an_empty_or_huge_batch_is_refused(client, tracks):
    auth = _account(client)
    assert client.post(f"{API}/me/listening-events", headers=auth,
                       json={"events": []}).status_code == 422
    huge = [_event(tracks[0], f"evt-huge-{i:05d}") for i in range(101)]
    assert client.post(f"{API}/me/listening-events", headers=auth,
                       json={"events": huge}).status_code == 422


def test_local_hour_uses_the_listeners_timezone(client, tracks):
    auth = _account(client)                         # Asia/Kolkata, UTC+5:30
    start = datetime.now(timezone.utc).replace(hour=20, minute=0, second=0, microsecond=0)
    if start > datetime.now(timezone.utc):
        start -= timedelta(days=1)
    client.post(f"{API}/me/listening-events", headers=auth, json={"events": [
        {**_event(tracks[3], "evt-hour-0001"),
         "started_at": start.isoformat().replace("+00:00", "Z")}]})
    me = client.get(f"{API}/auth/me", headers=auth).json()
    row = db.query("SELECT local_hour FROM listening_events WHERE user_id = ?", (me["id"],))
    assert row[0]["local_hour"] == 1                # 20:00 UTC = 01:30 IST


# -------------------------------------------------- privacy and minors
def test_under_18_has_nothing_recorded(client, tracks):
    auth = _account(client)
    body = client.patch(f"{API}/me/preferences", headers=auth,
                        json={"age_group": "under_18", "personalisation_on": True}).json()
    assert body["personalisation_effective"] is False
    assert body["personalisation_locked"] == "minor"
    result = client.post(f"{API}/me/listening-events", headers=auth,
                         json={"events": [_event(tracks[0], "evt-minor-001")]}).json()
    assert result == {"received": 1, "stored": 0, "reason": "personalisation_off"}
    # The recently-played list is history too.
    assert client.post(f"{API}/library/recent/{tracks[0]}", headers=auth).status_code == 204
    assert client.get(f"{API}/library/recent", headers=auth).json() == []


def test_personalisation_off_stops_recording_and_on_resumes(client, tracks):
    auth = _account(client)
    client.patch(f"{API}/me/preferences", headers=auth,
                 json={"age_group": "35_44", "personalisation_on": False})
    off = client.post(f"{API}/me/listening-events", headers=auth,
                      json={"events": [_event(tracks[0], "evt-off-00001")]}).json()
    assert off["stored"] == 0 and off["reason"] == "personalisation_off"
    client.patch(f"{API}/me/preferences", headers=auth, json={"personalisation_on": True})
    on = client.post(f"{API}/me/listening-events", headers=auth,
                     json={"events": [_event(tracks[0], "evt-on-000001")]}).json()
    assert on["stored"] == 1


def test_clearing_history_keeps_likes_and_preferences(client, tracks):
    auth = _account(client)
    client.patch(f"{API}/me/preferences", headers=auth, json={"languages": ["te"]})
    client.put(f"{API}/library/likes/{tracks[4]}", headers=auth)
    client.post(f"{API}/library/recent/{tracks[4]}", headers=auth)
    client.post(f"{API}/me/listening-events", headers=auth,
                json={"events": [_event(tracks[4], "evt-clear-001")]})

    cleared = client.delete(f"{API}/me/listening-history", headers=auth)
    assert cleared.status_code == 200
    assert cleared.json()["listening_events"] == 1
    assert cleared.json()["recently_played"] == 1

    assert client.get(f"{API}/library/recent", headers=auth).json() == []
    prefs = client.get(f"{API}/me/preferences", headers=auth).json()
    assert prefs["listening"]["plays"] == 0 and prefs["languages"] == ["te"]
    liked = client.get(f"{API}/library/likes", headers=auth).json()
    assert [t["id"] for t in liked] == [tracks[4]]


def test_one_listener_cannot_see_or_touch_anothers(client, tracks):
    first = _account(client)
    second = _account(client)
    client.patch(f"{API}/me/preferences", headers=first,
                 json={"region_code": "IN-WB", "languages": ["bn"], "complete": True})
    client.post(f"{API}/me/listening-events", headers=first,
                json={"events": [_event(tracks[5], "evt-iso-00001")]})

    theirs = client.get(f"{API}/me/preferences", headers=second).json()
    assert theirs["languages"] == [] and theirs["region_code"] is None
    assert theirs["listening"]["plays"] == 0
    assert client.get(f"{API}/auth/me", headers=second).json()["onboarding_completed"] is False

    # The same client_id from another account is a different play, not a clash.
    stored = client.post(f"{API}/me/listening-events", headers=second,
                         json={"events": [_event(tracks[5], "evt-iso-00001")]}).json()
    assert stored["stored"] == 1

    # Clearing the second account's history leaves the first one's alone.
    client.delete(f"{API}/me/listening-history", headers=second)
    mine = client.get(f"{API}/me/preferences", headers=first).json()
    assert mine["listening"]["plays"] == 1 and mine["languages"] == ["bn"]


def test_deleting_an_account_removes_its_preferences_and_plays(client, tracks):
    auth = _account(client)
    client.patch(f"{API}/me/preferences", headers=auth, json={"languages": ["pa"]})
    client.post(f"{API}/me/listening-events", headers=auth,
                json={"events": [_event(tracks[0], "evt-gone-0001")]})
    user_id = client.get(f"{API}/auth/me", headers=auth).json()["id"]
    db.execute("DELETE FROM users WHERE id = ?", (user_id,))
    assert db.query("SELECT 1 FROM user_preferences WHERE user_id = ?", (user_id,)) == []
    assert db.query("SELECT 1 FROM listening_events WHERE user_id = ?", (user_id,)) == []


def test_shared_playlists_expose_no_preferences(client):
    auth = _account(client)
    client.patch(f"{API}/me/preferences", headers=auth, json={
        "age_group": "18_24", "region_code": "IN-PB", "city": "Amritsar",
        "languages": ["pa"]})
    made = client.post(f"{API}/library/playlists", headers=auth, json={"name": "Mine"}).json()
    token = client.post(f"{API}/library/playlists/{made['id']}/share",
                        headers=auth).json()["token"]
    text = client.get(f"{API}/shared/{token}").text
    for private in ("18_24", "IN-PB", "Amritsar", "age_group", "region_code"):
        assert private not in text


def test_health_names_the_database_engine(client):
    body = client.get("/health").json()
    assert body["database"] in ("sqlite", "postgres")
