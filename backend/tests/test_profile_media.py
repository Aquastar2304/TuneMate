"""Profile pictures and custom playlist covers: set, replace, remove, persist."""

import pytest
from fastapi.testclient import TestClient

from app import db
from app.main import app

API = "/api/v1"
# A real (1x1) JPEG, as a data URL, the shape the client uploads.
JPEG = ("data:image/jpeg;base64,/9j/4AAQSkZJRgABAQAAAQABAAD/2wBDAAgGBgcGBQgHBwcJCQgKDBQNDAsLDBkS"
        "Ew8UHRofHh0aHBwgJC4nICIsIxwcKDcpLDAxNDQ0Hyc5PTgyPC4zNDL/wAALCAABAAEBAREA/8QAFAABAAAAAAAA"
        "AAAAAAAAAAAACf/EABQQAQAAAAAAAAAAAAAAAAAAAAD/2gAIAQEAAD8AVN//2Q==")


@pytest.fixture(scope="module")
def client():
    db.init_db()
    with TestClient(app) as test_client:
        yield test_client


def _account(client, email):
    r = client.post(f"{API}/auth/register", json={
        "email": email, "password": "a-good-password",
        "display_name": "Mira", "timezone": "Asia/Kolkata"})
    assert r.status_code == 201, r.text
    return {"Authorization": f"Bearer {r.json()['access_token']}"}


# ------------------------------------------------------- profile picture
def test_a_picture_is_saved_and_survives_signing_in_again(client):
    auth = _account(client, "pic@tunemate.dev")
    assert client.get(f"{API}/auth/me", headers=auth).json()["avatar"] is None
    saved = client.put(f"{API}/auth/me/avatar", headers=auth, json={"image": JPEG})
    assert saved.status_code == 200, saved.text
    assert saved.json()["avatar"] == JPEG
    # A fresh session sees it too.
    again = client.post(f"{API}/auth/login", json={
        "email": "pic@tunemate.dev", "password": "a-good-password"})
    assert again.json()["user"]["avatar"] == JPEG


def test_a_picture_can_be_replaced_and_removed(client):
    auth = _account(client, "pic2@tunemate.dev")
    client.put(f"{API}/auth/me/avatar", headers=auth, json={"image": JPEG})
    other = JPEG.replace("/9j/", "/9j/AA", 1)
    assert client.put(f"{API}/auth/me/avatar", headers=auth,
                      json={"image": other}).json()["avatar"] == other
    gone = client.delete(f"{API}/auth/me/avatar", headers=auth)
    assert gone.status_code == 200 and gone.json()["avatar"] is None


@pytest.mark.parametrize("bad", [
    "https://example.com/me.jpg",                      # not a data URL
    "data:text/html;base64,PHNjcmlwdD4=",              # not an image
    "data:image/svg+xml;base64,PHN2Zz4=",              # SVG can carry script
])
def test_only_raster_images_are_accepted(client, bad):
    auth = _account(client, f"bad{abs(hash(bad)) % 10000}@tunemate.dev")
    r = client.put(f"{API}/auth/me/avatar", headers=auth, json={"image": bad})
    assert r.status_code == 422


def test_one_persons_picture_is_not_anothers(client):
    first = _account(client, "pic3@tunemate.dev")
    second = _account(client, "pic4@tunemate.dev")
    client.put(f"{API}/auth/me/avatar", headers=first, json={"image": JPEG})
    assert client.get(f"{API}/auth/me", headers=second).json()["avatar"] is None


# ------------------------------------------------- custom playlist cover
def test_a_playlist_cover_can_be_set_and_cleared(client):
    auth = _account(client, "cover@tunemate.dev")
    made = client.post(f"{API}/library/playlists", headers=auth,
                       json={"name": "Road trip"}).json()
    set_ = client.patch(f"{API}/library/playlists/{made['id']}", headers=auth,
                        json={"cover_image": JPEG})
    assert set_.status_code == 200, set_.text
    assert set_.json()["cover_url"] == JPEG
    listed = client.get(f"{API}/library/playlists", headers=auth).json()
    assert any(p["cover_url"] == JPEG for p in listed)
    cleared = client.patch(f"{API}/library/playlists/{made['id']}", headers=auth,
                           json={"cover_image": ""})
    assert cleared.json()["cover_url"] != JPEG


def test_renaming_does_not_touch_the_cover_or_other_playlists(client):
    auth = _account(client, "cover2@tunemate.dev")
    a = client.post(f"{API}/library/playlists", headers=auth, json={"name": "A"}).json()
    b = client.post(f"{API}/library/playlists", headers=auth, json={"name": "B"}).json()
    client.patch(f"{API}/library/playlists/{a['id']}", headers=auth, json={"cover_image": JPEG})
    renamed = client.patch(f"{API}/library/playlists/{a['id']}", headers=auth,
                           json={"name": "A2"}).json()
    assert renamed["name"] == "A2" and renamed["cover_url"] == JPEG
    other = client.get(f"{API}/library/playlists/{b['id']}", headers=auth).json()
    assert other["name"] == "B" and other["cover_url"] != JPEG
