"""Notifications, "Jump back in", and Audius download rights.

What must hold:
- notifications are written when the event happens (today's mixes and daily
  playlists made, a welcome, a reset), never twice for one event, are marked
  read one by one or all at once, and only ever show the caller's own;
- "Jump back in" mixes recent songs with the playlists and mixes they were
  played from, newest first, and leaves out a playlist that no longer exists;
- an Audius song is downloadable only when its artist allows it; any song
  that can't be downloaded says why.
"""

import datetime as dt
import json

import pytest
from fastapi.testclient import TestClient

from app import db, regional
from app.main import app

API = "/api/v1"
_N = iter(range(100_000))


@pytest.fixture(scope="module")
def client():
    db.init_db()
    with TestClient(app) as test_client:
        yield test_client


def _account(client, prefs=None):
    r = client.post(f"{API}/auth/register", json={
        "email": f"r3-{next(_N)}-{dt.datetime.now().timestamp()}@round3.tunemate.dev",
        "password": "a-good-password", "display_name": "Kavya", "timezone": "Asia/Kolkata"})
    assert r.status_code == 201, r.text
    auth = {"Authorization": f"Bearer {r.json()['access_token']}"}
    uid = client.get(f"{API}/auth/me", headers=auth).json()["id"]
    if prefs:
        client.patch(f"{API}/me/preferences", headers=auth, json=prefs)
    return auth, uid


def _ts(minutes_ago=0):
    return (dt.datetime.now(dt.timezone.utc) - dt.timedelta(minutes=minutes_ago)).strftime("%Y-%m-%d %H:%M:%S")


# ============================================================ notifications
def test_notifications_come_from_real_events_once_each(client):
    auth, _ = _account(client, {"age_group": "25_34", "genres": ["folk", "pop"]})
    first = client.get(f"{API}/me/notifications", headers=auth).json()
    assert [n["title"] for n in first["items"]] == ["Welcome to TuneMate"]
    client.get(f"{API}/me/recommendations", headers=auth)
    client.get(f"{API}/me/daily", headers=auth)
    # Made again the same day: no second notification.
    client.get(f"{API}/me/recommendations", headers=auth)
    client.get(f"{API}/me/daily", headers=auth)
    body = client.get(f"{API}/me/notifications", headers=auth).json()
    kinds = [n["kind"] for n in body["items"]]
    assert kinds.count("mixes") == 1 and kinds.count("daily") == 1 and kinds.count("account") == 1, kinds
    assert body["unread"] == 3
    mixes = next(n for n in body["items"] if n["kind"] == "mixes")
    assert mixes["link"].startswith("#/mix/reco:")


def test_marking_read(client):
    auth, _ = _account(client)
    body = client.get(f"{API}/me/notifications", headers=auth).json()
    one = body["items"][0]["id"]
    assert client.post(f"{API}/me/notifications/{one}/read", headers=auth).json() == {"unread": 0}
    client.delete(f"{API}/me/recommendations", headers=auth)            # writes "Recommendations reset"
    assert client.get(f"{API}/me/notifications/unread", headers=auth).json()["unread"] == 1
    assert client.post(f"{API}/me/notifications/read-all", headers=auth).json() == {"unread": 0}
    assert all(n["read_at"] for n in client.get(f"{API}/me/notifications", headers=auth).json()["items"])


def test_notifications_are_private(client):
    auth_a, _ = _account(client)
    auth_b, _ = _account(client)
    a_items = client.get(f"{API}/me/notifications", headers=auth_a).json()["items"]
    # B cannot mark A's notification read.
    client.post(f"{API}/me/notifications/{a_items[0]['id']}/read", headers=auth_b)
    assert client.get(f"{API}/me/notifications/unread", headers=auth_a).json()["unread"] == 1
    assert client.get(f"{API}/me/notifications").status_code == 401


# ============================================================ jump back in
def test_jump_back_in_mixes_songs_and_playlists(client):
    auth, uid = _account(client)
    tracks = [r["id"] for r in db.query("SELECT id FROM tracks WHERE audio_url IS NOT NULL LIMIT 3")]
    pl = client.post(f"{API}/library/playlists", headers=auth, json={"name": "Road trip"}).json()
    db.execute("INSERT INTO recently_played (user_id, track_id, played_at) VALUES (?, ?, ?)", (uid, tracks[0], _ts(30)))
    for n, (context, ago) in enumerate([(f"playlist:{pl['id']}", 10), ("liked", 20), ("playlist:999999", 5)]):
        db.execute("INSERT INTO listening_events (user_id, track_id, client_id, started_at, seconds, outcome, context) "
                   "VALUES (?, ?, ?, ?, 60, 'complete', ?)", (uid, tracks[1], f"jb{uid}-{n}", _ts(ago), context))
    items = client.get(f"{API}/me/recent-items", headers=auth).json()
    described = [(i["type"], i.get("title") if i["type"] == "collection" else i["track"]["id"]) for i in items]
    assert described == [("collection", "Road trip"), ("collection", "Liked Songs"), ("track", tracks[0])]
    assert items[0]["link"] == f"#/playlist/{pl['id']}"
    assert client.get(f"{API}/me/recent-items").status_code == 401


# ========================================================= download rights
def test_audius_songs_follow_the_artists_choice(client, tmp_path):
    auth, _ = _account(client)
    tag = f"{next(_N)}{int(dt.datetime.now().timestamp())}"
    rows = [{"source": "audius", "source_id": f"AUD-{tag}-{i}", "title": f"Zqx {tag} {i}", "artist": "Artist",
             "genre": "pop", "duration_ms": 1000, **{c: 0.5 for c in db.FEATURE_COLUMNS},
             "audio_url": f"https://audio.invalid/a/{tag}/{i}"} for i in range(2)]
    db.insert_tracks(rows)
    path = tmp_path / "rights.json"
    path.write_text(json.dumps({"tracks": {
        f"AUD-{tag}-0": {"downloadable": True, "license": "Attribution CC BY", "permalink": "/a/x"},
        f"AUD-{tag}-1": {"downloadable": False, "license": "All rights reserved", "permalink": "/a/y"}}}))
    assert regional.load_audius_rights(path, force=True) == 2
    found = {t["title"]: t for t in client.get(f"{API}/search", headers=auth,
                                               params={"q": f"Zqx {tag}"}).json()}
    allowed, refused = found[f"Zqx {tag} 0"], found[f"Zqx {tag} 1"]
    assert allowed["downloadable"] is True and allowed["download_reason"] is None
    assert refused["downloadable"] is False
    assert refused["download_reason"] == "The artist hasn't allowed downloads of this song"


def test_bell_count_matches_the_list_from_the_start(client):
    auth, _ = _account(client)
    assert client.get(f"{API}/me/notifications/unread", headers=auth).json()["unread"] == 1
    assert client.get(f"{API}/me/notifications", headers=auth).json()["unread"] == 1
