"""Recorded Songs.

What must hold:
- a recording is saved with its details and its audio, and comes back after
  signing in again, newest first;
- it is private: no other listener can list, play, rename or delete it, and
  playing needs a signed link for that recording and version;
- playing supports byte ranges (seeking), across the stored chunks;
- files that are too big, not audio, or past the listener's storage are
  refused with a clear reason;
- rename, choosing the version to play, and delete (with every stored chunk).
"""

import datetime as dt

import pytest
from fastapi.testclient import TestClient

from app import config, db, recordings
from app.main import app

API = "/api/v1"
_N = iter(range(100_000))


@pytest.fixture(scope="module")
def client():
    db.init_db()
    with TestClient(app) as test_client:
        yield test_client


def _account(client):
    email = f"rec-{next(_N)}-{dt.datetime.now().timestamp()}@record.tunemate.dev"
    r = client.post(f"{API}/auth/register", json={
        "email": email, "password": "a-good-password", "display_name": "Asha", "timezone": "Asia/Kolkata"})
    assert r.status_code == 201, r.text
    return {"Authorization": f"Bearer {r.json()['access_token']}"}, email


def _ogg(size=600_000):
    """Bytes that start like an Ogg file, with a recognisable pattern."""
    body = bytes((i * 7) % 251 for i in range(size - 4))
    return b"OggS" + body


def _new(client, auth, title="Street band", **extra):
    body = {"title": title, "duration_ms": 61_000, "recorded_at": "2026-12-02T10:15:00+05:30",
            "processing": {"noise_reduction_db": 8}, "peaks": [0.1, 0.5, 1.4], **extra}
    r = client.post(f"{API}/me/recordings", headers=auth, json=body)
    assert r.status_code == 201, r.text
    return r.json()


def _put(client, auth, rid, version, data, mime="audio/ogg"):
    return client.put(f"{API}/me/recordings/{rid}/files/{version}", content=data,
                      headers={**auth, "Content-Type": mime})


def test_save_list_play_and_come_back_after_signing_in(client):
    auth, email = _account(client)
    made = _new(client, auth)
    assert made["ready"] is False and made["peaks"] == [0.1, 0.5, 1.0]
    assert made["recorded_at"] == "2026-12-02 04:45:00"                # stored in UTC
    # Not listed until it has audio.
    assert client.get(f"{API}/me/recordings", headers=auth).json()["items"] == []

    original, cleaned = _ogg(700_000), _ogg(300_000)
    assert _put(client, auth, made["id"], "original", original).status_code == 200
    saved = _put(client, auth, made["id"], "cleaned", cleaned).json()
    assert set(saved["versions"]) == {"original", "cleaned"} and saved["preferred"] == "cleaned"

    # Sign in again: still there.
    again = client.post(f"{API}/auth/login", json={"email": email, "password": "a-good-password"})
    auth2 = {"Authorization": f"Bearer {again.json()['access_token']}"}
    body = client.get(f"{API}/me/recordings", headers=auth2).json()
    assert [i["title"] for i in body["items"]] == ["Street band"]
    assert body["used_bytes"] == 1_000_000
    item = body["items"][0]

    # Whole file, no Authorization header: the signed link is enough.
    whole = client.get(item["versions"]["original"]["url"])
    assert whole.status_code == 200 and whole.content == original
    assert whole.headers["content-type"] == "audio/ogg" and whole.headers["accept-ranges"] == "bytes"
    # A range across a chunk boundary (chunks are 256 KB).
    start, end = recordings.CHUNK - 10, recordings.CHUNK + 20
    part = client.get(item["versions"]["original"]["url"], headers={"Range": f"bytes={start}-{end}"})
    assert part.status_code == 206 and part.content == original[start:end + 1]
    assert part.headers["content-range"] == f"bytes {start}-{end}/{len(original)}"
    tail = client.get(item["versions"]["cleaned"]["url"], headers={"Range": "bytes=-100"})
    assert tail.content == cleaned[-100:]
    assert client.get(item["versions"]["cleaned"]["url"], headers={"Range": "bytes=999999999-"}).status_code == 416


def test_private_to_its_owner(client):
    auth, _ = _account(client)
    other, _ = _account(client)
    made = _new(client, auth)
    _put(client, auth, made["id"], "original", _ogg())
    url = client.get(f"{API}/me/recordings", headers=auth).json()["items"][0]["versions"]["original"]["url"]

    assert client.get(f"{API}/me/recordings", headers=other).json()["items"] == []
    assert _put(client, other, made["id"], "cleaned", _ogg()).status_code == 404
    assert client.patch(f"{API}/me/recordings/{made['id']}", headers=other, json={"title": "Mine"}).status_code == 404
    assert client.delete(f"{API}/me/recordings/{made['id']}", headers=other).status_code == 404
    assert client.get(f"{API}/me/recordings").status_code == 401
    # No link, a forged link, or a link for the other version: refused.
    path = url.split("?")[0]
    assert client.get(path).status_code == 422
    assert client.get(path + "?t=not-a-real-signature").status_code == 403
    assert client.get(path.replace("/original", "/cleaned") + "?" + url.split("?")[1]).status_code == 403
    expired = recordings.sign_link(made["id"], 1, "original", hours=-1)
    assert client.get(expired).status_code == 403


def test_refuses_what_it_should(client):
    auth, _ = _account(client)
    made = _new(client, auth)
    assert _put(client, auth, made["id"], "original", b"not audio at all" * 10).status_code == 422
    assert _put(client, auth, made["id"], "original", _ogg(), mime="text/plain").status_code == 415
    too_big = int(config.RECORDING_MAX_FILE_MB * 1024 * 1024) + 10
    r = _put(client, auth, made["id"], "original", _ogg(too_big))
    assert r.status_code == 413 and r.json()["error"]["code"] == "FILE_TOO_LARGE"
    long = client.post(f"{API}/me/recordings", headers=auth, json={
        "title": "Too long", "duration_ms": (config.RECORDING_MAX_MINUTES + 1) * 60_000,
        "recorded_at": "2026-12-02T10:00:00Z"})
    assert long.status_code == 413
    assert client.post(f"{API}/me/recordings", headers=auth, json={
        "title": "   ", "duration_ms": 5000, "recorded_at": "2026-12-02T10:00:00Z"}).status_code == 422


def test_storage_quota(client, monkeypatch):
    auth, _ = _account(client)
    monkeypatch.setattr(config, "RECORDING_QUOTA_MB", 1.0)
    made = _new(client, auth)
    assert _put(client, auth, made["id"], "original", _ogg(700_000)).status_code == 200
    r = _put(client, auth, made["id"], "cleaned", _ogg(500_000))
    assert r.status_code == 413 and r.json()["error"]["code"] == "STORAGE_FULL"
    # Replacing a file counts only the difference.
    assert _put(client, auth, made["id"], "original", _ogg(800_000)).status_code == 200


def test_rename_choose_version_and_delete_everything(client):
    auth, _ = _account(client)
    made = _new(client, auth)
    _put(client, auth, made["id"], "original", _ogg())
    renamed = client.patch(f"{API}/me/recordings/{made['id']}", headers=auth,
                           json={"title": "  Temple   bells "}).json()
    assert renamed["title"] == "Temple bells"
    # Only the original was saved: it is what plays, and "cleaned" can't be picked.
    assert renamed["preferred"] == "original"
    assert client.patch(f"{API}/me/recordings/{made['id']}", headers=auth,
                        json={"preferred": "cleaned"}).status_code == 409
    _put(client, auth, made["id"], "cleaned", _ogg())
    assert client.patch(f"{API}/me/recordings/{made['id']}", headers=auth,
                        json={"preferred": "original"}).json()["preferred"] == "original"

    file_ids = [r["id"] for r in db.query("SELECT id FROM recording_files WHERE recording_id = ?", (made["id"],))]
    assert client.delete(f"{API}/me/recordings/{made['id']}", headers=auth).status_code == 204
    assert client.get(f"{API}/me/recordings", headers=auth).json()["items"] == []
    marks = ",".join("?" * len(file_ids))
    assert db.query(f"SELECT COUNT(*) AS n FROM recording_chunks WHERE file_id IN ({marks})",
                    tuple(file_ids))[0]["n"] == 0


def test_a_save_that_never_finished_is_cleared(client):
    auth, _ = _account(client)
    made = _new(client, auth)
    db.execute("UPDATE recordings SET created_at = '2020-01-01 00:00:00' WHERE id = ?", (made["id"],))
    client.get(f"{API}/me/recordings", headers=auth)
    assert db.query("SELECT COUNT(*) AS n FROM recordings WHERE id = ?", (made["id"],))[0]["n"] == 0


def test_postgres_translation_of_the_new_sql():
    sql, reports = db.to_postgres("INSERT INTO recordings (user_id, title) VALUES (?, ?)")
    assert reports and sql.endswith("RETURNING id") and "%s" in sql
    sql, reports = db.to_postgres("INSERT INTO recording_chunks (file_id, seq, data) VALUES (?, ?, ?)")
    assert not reports and "%" not in sql.replace("%s", "")
