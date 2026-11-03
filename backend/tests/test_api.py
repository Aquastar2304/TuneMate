"""The API end to end, against the throwaway test database.

The phase 7 gate is the last test here: analyze -> confirm -> playlist,
with no client at all.
"""

import pytest
from fastapi.testclient import TestClient

from app import db
from app.main import app

API = "/api/v1"


def seed_tracks(count: int = 60) -> None:
    """A small catalogue so /confirm has something to build a playlist from."""
    rows = []
    for i in range(count):
        features = [(i % 10) / 10] * 6
        rows.append({
            "source": "test", "source_id": f"t{i}",
            "title": f"Song {i}", "artist": f"Artist {i % 20}",
            "genre": "pop", "duration_ms": 200_000,
            **dict(zip(db.FEATURE_COLUMNS, features)),
            "audio_url": "https://example.test/audio/0.mp3" if i == 0 else None,
            "cover_url": None,
        })
    db.insert_tracks(rows)


@pytest.fixture(scope="module")
def client():
    db.init_db()
    seed_tracks()
    with TestClient(app) as test_client:
        yield test_client


@pytest.fixture(scope="module")
def auth(client) -> dict:
    response = client.post(f"{API}/auth/register", json={
        "email": "runner@tunemate.dev", "password": "a-good-password",
        "display_name": "Runner", "timezone": "Asia/Kolkata",
    })
    assert response.status_code == 201, response.text
    return {"Authorization": f"Bearer {response.json()['access_token']}"}


# ------------------------------------------------------------- health
def test_health_needs_no_auth(client):
    body = client.get("/health").json()
    assert body["status"] == "ok"
    assert body["models_loaded"] is True


def test_openapi_documents_every_group(client):
    paths = client.get("/openapi.json").json()["paths"]
    for path in (f"{API}/hobbies/analyze", f"{API}/hobbies/confirm",
                 f"{API}/playlists", f"{API}/search", f"{API}/feedback/track"):
        assert path in paths


# --------------------------------------------------------------- auth
def test_register_returns_a_token_and_the_user(client):
    response = client.post(f"{API}/auth/register", json={
        "email": "new@tunemate.dev", "password": "another-password",
        "display_name": "New", "timezone": "Europe/London",
    })
    assert response.status_code == 201
    body = response.json()
    assert body["token_type"] == "bearer"
    assert body["user"]["email"] == "new@tunemate.dev"


def test_a_duplicate_email_is_rejected(client):
    payload = {"email": "dupe@tunemate.dev", "password": "a-good-password",
               "display_name": "Dupe", "timezone": "UTC"}
    assert client.post(f"{API}/auth/register", json=payload).status_code == 201
    second = client.post(f"{API}/auth/register", json=payload)
    assert second.status_code == 409
    assert second.json()["error"]["code"] == "EMAIL_TAKEN"


def test_a_short_password_is_rejected(client):
    response = client.post(f"{API}/auth/register", json={
        "email": "short@tunemate.dev", "password": "abc",
        "display_name": "Short", "timezone": "UTC"})
    assert response.status_code == 422
    assert response.json()["error"]["code"] == "VALIDATION_ERROR"


def test_login_works_and_wrong_passwords_do_not(client):
    client.post(f"{API}/auth/register", json={
        "email": "login@tunemate.dev", "password": "correct-password",
        "display_name": "Login", "timezone": "UTC"})

    good = client.post(f"{API}/auth/login", json={
        "email": "login@tunemate.dev", "password": "correct-password"})
    assert good.status_code == 200

    bad = client.post(f"{API}/auth/login", json={
        "email": "login@tunemate.dev", "password": "wrong-password"})
    assert bad.status_code == 401
    assert bad.json()["error"]["code"] == "INVALID_CREDENTIALS"


def test_an_unknown_email_gives_the_same_error_as_a_wrong_password(client):
    # Distinguishing them tells an attacker which emails are registered.
    missing = client.post(f"{API}/auth/login", json={
        "email": "ghost@tunemate.dev", "password": "whatever-password"})
    assert missing.json()["error"]["code"] == "INVALID_CREDENTIALS"


def test_me_returns_the_caller(client, auth):
    body = client.get(f"{API}/auth/me", headers=auth).json()
    assert body["email"] == "runner@tunemate.dev"


def test_protected_routes_need_a_token(client):
    response = client.get(f"{API}/hobbies")
    assert response.status_code == 401
    assert response.json()["error"]["code"] == "NOT_AUTHENTICATED"


def test_a_garbage_token_is_rejected(client):
    response = client.get(f"{API}/hobbies",
                          headers={"Authorization": "Bearer not-a-jwt"})
    assert response.status_code == 401
    assert response.json()["error"]["code"] == "INVALID_TOKEN"


# ------------------------------------------------------------ analyze
def test_analyze_returns_structured_hobbies(client, auth):
    response = client.post(f"{API}/hobbies/analyze", headers=auth, json={
        "text": "I go jogging early in the morning. I study at night."})
    assert response.status_code == 200

    body = response.json()
    assert [h["activity"] for h in body["hobbies"]] == ["jogging", "study"]
    assert body["hobbies"][0]["mood"] == "energetic"
    assert body["hobbies"][0]["days"] == ["DAILY"]
    assert body["hobbies"][0]["start_time"] == "05:30"
    assert isinstance(body["processing_ms"], int)


def test_analyze_saves_nothing(client, auth):
    before = len(client.get(f"{API}/hobbies", headers=auth).json())
    client.post(f"{API}/hobbies/analyze", headers=auth,
                json={"text": "I love painting in the afternoon."})
    after = len(client.get(f"{API}/hobbies", headers=auth).json())
    assert before == after


def test_analyze_reports_sentences_it_could_not_place(client, auth):
    body = client.post(f"{API}/hobbies/analyze", headers=auth, json={
        "text": "I tend to get up around six."}).json()
    assert body["hobbies"] == []
    assert body["unresolved"] == ["I tend to get up around six."]


def test_empty_text_is_rejected(client, auth):
    response = client.post(f"{API}/hobbies/analyze", headers=auth,
                           json={"text": ""})
    assert response.status_code == 422


# ------------------------------------------------- hobbies, lifecycle
def test_confirm_saves_and_builds_playlists(client, auth):
    response = client.post(f"{API}/hobbies/confirm", headers=auth, json={
        "hobbies": [{"activity": "cycling", "mood": "energetic",
                     "days": ["MON", "WED"], "start_time": "06:00",
                     "end_time": "07:00", "source_sentence": "I cycle"}],
        "raw_text": "I cycle on Mondays and Wednesdays",
    })
    assert response.status_code == 201

    body = response.json()
    assert body["hobbies"][0]["activity"] == "cycling"
    assert body["hobbies"][0]["days"] == ["MON", "WED"]
    assert body["hobbies"][0]["user_confirmed"] is True
    assert body["playlists"][0]["track_count"] > 0


def test_confirm_rejects_an_unknown_mood(client, auth):
    response = client.post(f"{API}/hobbies/confirm", headers=auth, json={
        "hobbies": [{"activity": "x", "mood": "euphoric"}]})
    assert response.status_code == 422


def test_confirm_rejects_a_bad_clock_format(client, auth):
    response = client.post(f"{API}/hobbies/confirm", headers=auth, json={
        "hobbies": [{"activity": "x", "mood": "calm", "start_time": "6:00"}]})
    assert response.status_code == 422


def test_patch_updates_a_hobby(client, auth):
    hobby_id = client.get(f"{API}/hobbies", headers=auth).json()[0]["id"]
    response = client.patch(f"{API}/hobbies/{hobby_id}", headers=auth,
                            json={"mood": "calm", "start_time": "21:00"})
    assert response.status_code == 200
    assert response.json()["mood"] == "calm"
    assert response.json()["start_time"] == "21:00"


def test_patching_a_missing_hobby_is_a_clean_404(client, auth):
    response = client.patch(f"{API}/hobbies/99999", headers=auth,
                            json={"mood": "calm"})
    assert response.status_code == 404
    assert response.json()["error"]["code"] == "HOBBY_NOT_FOUND"


def test_one_user_cannot_see_anothers_hobbies(client, auth):
    other = client.post(f"{API}/auth/register", json={
        "email": "stranger@tunemate.dev", "password": "a-good-password",
        "display_name": "Stranger", "timezone": "UTC"}).json()
    headers = {"Authorization": f"Bearer {other['access_token']}"}
    assert client.get(f"{API}/hobbies", headers=headers).json() == []


def test_delete_removes_a_hobby(client, auth):
    created = client.post(f"{API}/hobbies/confirm", headers=auth, json={
        "hobbies": [{"activity": "temporary", "mood": "neutral"}]}).json()
    hobby_id = created["hobbies"][0]["id"]

    assert client.delete(f"{API}/hobbies/{hobby_id}",
                         headers=auth).status_code == 204
    assert client.delete(f"{API}/hobbies/{hobby_id}",
                         headers=auth).status_code == 404


# ---------------------------------------------------------- playlists
def test_playlist_detail_carries_full_tracks(client, auth):
    playlist_id = client.get(f"{API}/playlists", headers=auth).json()[0]["id"]
    body = client.get(f"{API}/playlists/{playlist_id}", headers=auth).json()
    assert body["tracks"]
    assert set(body["tracks"][0]) >= {"id", "title", "artist", "genre"}


def test_refresh_regenerates_the_track_list(client, auth):
    playlist_id = client.get(f"{API}/playlists", headers=auth).json()[0]["id"]
    response = client.post(f"{API}/playlists/{playlist_id}/refresh",
                           headers=auth)
    assert response.status_code == 200
    assert response.json()["tracks"]


def test_a_missing_playlist_is_a_clean_404(client, auth):
    response = client.get(f"{API}/playlists/99999", headers=auth)
    assert response.json()["error"]["code"] == "PLAYLIST_NOT_FOUND"


# ------------------------------------------------------------- tracks
def test_search_matches_title_or_artist(client, auth):
    assert client.get(f"{API}/search?q=Song", headers=auth).json()
    assert client.get(f"{API}/search?q=Artist", headers=auth).json()


def test_search_needs_a_query(client, auth):
    assert client.get(f"{API}/search?q=", headers=auth).status_code == 422


def test_stream_redirects_when_audio_exists(client, auth):
    track_id = db.query(
        "SELECT id FROM tracks WHERE audio_url IS NOT NULL LIMIT 1")[0]["id"]
    response = client.get(f"{API}/tracks/{track_id}/stream", headers=auth,
                          follow_redirects=False)
    assert response.status_code == 302
    assert response.headers["location"].startswith("https://")


def test_stream_is_explicit_when_there_is_no_audio_yet(client, auth):
    track_id = db.query(
        "SELECT id FROM tracks WHERE audio_url IS NULL LIMIT 1")[0]["id"]
    response = client.get(f"{API}/tracks/{track_id}/stream", headers=auth)
    assert response.status_code == 409
    assert response.json()["error"]["code"] == "NO_AUDIO"


# ----------------------------------------------------------- feedback
def test_a_like_drifts_the_target_vector(client, auth):
    created = client.post(f"{API}/hobbies/confirm", headers=auth, json={
        "hobbies": [{"activity": "rowing", "mood": "energetic"}]}).json()
    hobby_id = created["hobbies"][0]["id"]
    playlist_id = created["playlists"][0]["id"]

    track_id = client.get(f"{API}/playlists/{playlist_id}",
                          headers=auth).json()["tracks"][0]["id"]
    user_id = db.user_by_email("runner@tunemate.dev")["id"]
    before = db.loads(db.hobby_by_id(hobby_id, user_id)["target_vector"])

    response = client.post(f"{API}/feedback/track", headers=auth, json={
        "track_id": track_id, "hobby_id": hobby_id, "event": "like"})
    assert response.status_code == 204

    after = db.loads(db.hobby_by_id(hobby_id, user_id)["target_vector"])
    assert after != before
    assert all(0.0 <= v <= 1.0 for v in after)


def test_an_unknown_feedback_event_is_rejected(client, auth):
    response = client.post(f"{API}/feedback/track", headers=auth, json={
        "track_id": 1, "event": "shrug"})
    assert response.status_code == 422


def test_notification_responses_are_logged_from_day_one(client, auth):
    before = db.query("SELECT COUNT(*) n FROM notification_log")[0]["n"]
    response = client.post(f"{API}/feedback/notification", headers=auth,
                           json={"response": "accepted"})
    assert response.status_code == 204
    after = db.query("SELECT COUNT(*) n FROM notification_log")[0]["n"]
    assert after == before + 1


# -------------------------------------------------------- phase 7 gate
def test_analyze_confirm_playlist_end_to_end(client):
    """The phase gate: the whole flow with no client at all."""
    token = client.post(f"{API}/auth/register", json={
        "email": "gate@tunemate.dev", "password": "a-good-password",
        "display_name": "Gate", "timezone": "Asia/Kolkata",
    }).json()["access_token"]
    headers = {"Authorization": f"Bearer {token}"}

    analyzed = client.post(f"{API}/hobbies/analyze", headers=headers, json={
        "text": "I go jogging early in the morning. "
                "I love painting in the afternoon."}).json()
    assert len(analyzed["hobbies"]) == 2

    confirmed = client.post(f"{API}/hobbies/confirm", headers=headers, json={
        "hobbies": analyzed["hobbies"], "raw_text": "..."}).json()
    assert len(confirmed["playlists"]) == 2

    detail = client.get(f"{API}/playlists/{confirmed['playlists'][0]['id']}",
                        headers=headers).json()
    assert detail["tracks"], "the flow ended without any music"


# --------------------------------------------------- internal / phase 9
def test_the_tick_refuses_without_the_secret(client, monkeypatch):
    from app import config
    monkeypatch.setattr(config, "INTERNAL_TICK_SECRET", "a-shared-secret")
    response = client.post(f"{API}/internal/tick")
    assert response.status_code == 403
    assert response.json()["error"]["code"] == "FORBIDDEN"


def test_the_tick_refuses_a_wrong_secret(client, monkeypatch):
    from app import config
    monkeypatch.setattr(config, "INTERNAL_TICK_SECRET", "a-shared-secret")
    response = client.post(f"{API}/internal/tick",
                           headers={"X-Tick-Secret": "guessing"})
    assert response.status_code == 403


def test_the_tick_runs_with_the_right_secret(client, monkeypatch):
    from app import config
    monkeypatch.setattr(config, "INTERNAL_TICK_SECRET", "a-shared-secret")
    response = client.post(f"{API}/internal/tick",
                           headers={"X-Tick-Secret": "a-shared-secret"})
    assert response.status_code == 200
    assert set(response.json()) == {"checked", "sent", "suppressed",
                                    "failed", "reasons"}


def test_an_unconfigured_server_refuses_rather_than_running_open(client,
                                                                monkeypatch):
    # An open endpoint that sends push notifications is an abuse vector.
    from app import config
    monkeypatch.setattr(config, "INTERNAL_TICK_SECRET", "")
    response = client.post(f"{API}/internal/tick",
                           headers={"X-Tick-Secret": "anything"})
    assert response.status_code == 503
    assert response.json()["error"]["code"] == "TICK_NOT_CONFIGURED"


def test_the_vapid_public_key_is_served_for_subscribe(client):
    response = client.get(f"{API}/push/vapid-public-key")
    assert response.status_code == 200
    assert "public_key" in response.json()
