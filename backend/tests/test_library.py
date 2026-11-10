"""The music library: browsing, liking, hand-made playlists, history.

These are the parts a listener owns, as opposed to the hobby pipeline
that generates playlists for them. The two must not interfere: a
regenerated recommendation may never disturb a kept playlist, and one
listener may never see or change another's library.
"""

import pytest
from fastapi.testclient import TestClient

from app import db
from app.main import app

API = "/api/v1"


def _seed(count: int = 40) -> None:
    """A catalogue with a deliberate mix of playable and silent rows."""
    rows = []
    for i in range(count):
        features = [((i % 10) + 1) / 11] * 6
        rows.append({
            "source": "libtest", "source_id": f"L{i}",
            "title": f"Library Song {i}",
            "artist": f"Library Artist {i % 7}",
            "genre": ["pop", "jazz", "ambient", "rock"][i % 4],
            "duration_ms": 180_000 + i * 1000,
            **dict(zip(db.FEATURE_COLUMNS, features)),
            # Every third row has no audio, so "playable" is a real
            # distinction in these tests rather than always true.
            "audio_url": None if i % 3 == 0
                         else f"https://audio.invalid/lib/{i}.mp3",
            "cover_url": f"https://art.invalid/lib/{i}.jpg",
        })
    db.insert_tracks(rows)


@pytest.fixture(scope="module")
def client():
    db.init_db()
    _seed()
    with TestClient(app) as test_client:
        yield test_client


def _register(client, email: str) -> dict:
    response = client.post(f"{API}/auth/register", json={
        "email": email, "password": "a-good-password",
        "display_name": email.split("@")[0], "timezone": "Asia/Kolkata",
    })
    assert response.status_code == 201, response.text
    return {"Authorization": f"Bearer {response.json()['access_token']}"}


@pytest.fixture(scope="module")
def auth(client) -> dict:
    return _register(client, "library@tunemate.dev")


@pytest.fixture(scope="module")
def other(client) -> dict:
    """A second listener, for the isolation tests."""
    return _register(client, "intruder@tunemate.dev")


def _a_playable_track(client, auth) -> dict:
    page = client.get(f"{API}/catalogue/tracks",
                      params={"playable_only": True, "limit": 1},
                      headers=auth).json()
    return page["tracks"][0]


# ================================================ browsing the catalogue
def test_browsing_needs_authentication(client):
    assert client.get(f"{API}/catalogue/tracks").status_code == 401


def test_browse_returns_a_page_with_a_total(client, auth):
    body = client.get(f"{API}/catalogue/tracks",
                      params={"limit": 10}, headers=auth).json()
    assert len(body["tracks"]) == 10
    assert body["total"] >= 40
    assert body["limit"] == 10 and body["offset"] == 0


def test_paging_does_not_repeat_tracks(client, auth):
    first = client.get(f"{API}/catalogue/tracks",
                       params={"limit": 10, "offset": 0, "sort": "title"},
                       headers=auth).json()["tracks"]
    second = client.get(f"{API}/catalogue/tracks",
                        params={"limit": 10, "offset": 10, "sort": "title"},
                        headers=auth).json()["tracks"]
    assert not ({t["id"] for t in first} & {t["id"] for t in second})


def test_every_track_states_whether_it_can_play(client, auth):
    tracks = client.get(f"{API}/catalogue/tracks", params={"limit": 60},
                        headers=auth).json()["tracks"]
    assert any(t["playable"] for t in tracks)
    assert any(not t["playable"] for t in tracks), (
        "the fixture seeds silent rows on purpose")
    for track in tracks:
        # The flag must agree with the data, always.
        assert track["playable"] == bool(track["audio_url"])


def test_metadata_only_tracks_are_still_discoverable(client, auth):
    """Section 3: make all catalogue records discoverable."""
    everything = client.get(f"{API}/catalogue/tracks", params={"limit": 100},
                            headers=auth).json()["total"]
    playable = client.get(f"{API}/catalogue/tracks",
                          params={"limit": 100, "playable_only": True},
                          headers=auth).json()["total"]
    assert everything > playable


def test_playable_only_filter_hides_silent_rows(client, auth):
    tracks = client.get(f"{API}/catalogue/tracks",
                        params={"playable_only": True, "limit": 50},
                        headers=auth).json()["tracks"]
    assert tracks and all(t["playable"] for t in tracks)


def test_search_matches_title_artist_and_genre(client, auth):
    for term in ("Library Song 1", "Library Artist 2", "jazz"):
        body = client.get(f"{API}/catalogue/tracks",
                          params={"q": term, "limit": 20},
                          headers=auth).json()
        assert body["tracks"], f"no match for {term!r}"


def test_genre_filter_returns_only_that_genre(client, auth):
    tracks = client.get(f"{API}/catalogue/tracks",
                        params={"genre": "jazz", "limit": 50},
                        headers=auth).json()["tracks"]
    assert tracks
    assert {t["genre"].lower() for t in tracks} == {"jazz"}


def test_sorting_by_title_is_ordered(client, auth):
    titles = [t["title"] for t in client.get(
        f"{API}/catalogue/tracks", params={"sort": "title", "limit": 30},
        headers=auth).json()["tracks"]]
    assert titles == sorted(titles, key=str.lower)


def test_an_unknown_sort_is_rejected_not_interpolated(client, auth):
    response = client.get(f"{API}/catalogue/tracks",
                          params={"sort": "id; DROP TABLE tracks"},
                          headers=auth)
    assert response.status_code == 422
    assert response.json()["error"]["code"] == "BAD_SORT"
    # And the table is of course still there.
    assert client.get(f"{API}/catalogue/tracks",
                      headers=auth).status_code == 200


def test_genres_come_from_the_catalogue(client, auth):
    genres = client.get(f"{API}/catalogue/genres",
                        params={"minimum": 1}, headers=auth).json()
    names = {g["genre"].lower() for g in genres}
    assert {"pop", "jazz", "ambient", "rock"} <= names
    assert all(g["track_count"] >= 1 for g in genres)


def test_grouped_search_has_no_album_section(client, auth):
    body = client.get(f"{API}/catalogue/search/all",
                      params={"q": "Library"}, headers=auth).json()
    assert set(body) == {"tracks", "artists", "genres", "playlists"}
    assert body["tracks"] and body["artists"]


# ========================================================== liked songs
def test_liking_is_idempotent_and_shows_up(client, auth):
    track = _a_playable_track(client, auth)

    assert client.put(f"{API}/library/likes/{track['id']}",
                      headers=auth).status_code == 204
    assert client.put(f"{API}/library/likes/{track['id']}",
                      headers=auth).status_code == 204   # again, no error

    liked = client.get(f"{API}/library/likes", headers=auth).json()
    assert len([t for t in liked if t["id"] == track["id"]]) == 1


def test_liked_tracks_carry_the_date_they_were_added(client, auth):
    liked = client.get(f"{API}/library/likes", headers=auth).json()
    assert liked and all(t["liked_at"] for t in liked)


def test_the_heart_shows_everywhere_the_track_does(client, auth):
    """Section 6: the like button must be consistent across views."""
    track = _a_playable_track(client, auth)
    client.put(f"{API}/library/likes/{track['id']}", headers=auth)

    page = client.get(f"{API}/catalogue/tracks",
                      params={"playable_only": True, "limit": 1},
                      headers=auth).json()["tracks"][0]
    assert page["id"] == track["id"] and page["liked"] is True

    found = client.get(f"{API}/catalogue/search/all",
                       params={"q": track["title"]}, headers=auth).json()
    assert [t for t in found["tracks"] if t["id"] == track["id"]
            and t["liked"]]


def test_unliking_removes_it(client, auth):
    track = _a_playable_track(client, auth)
    client.put(f"{API}/library/likes/{track['id']}", headers=auth)
    assert client.delete(f"{API}/library/likes/{track['id']}",
                         headers=auth).status_code == 204

    liked = client.get(f"{API}/library/likes", headers=auth).json()
    assert not [t for t in liked if t["id"] == track["id"]]


def test_liking_a_track_that_does_not_exist_is_404(client, auth):
    assert client.put(f"{API}/library/likes/987654",
                      headers=auth).status_code == 404


def test_one_listeners_likes_are_invisible_to_another(client, auth, other):
    track = _a_playable_track(client, auth)
    client.put(f"{API}/library/likes/{track['id']}", headers=auth)

    theirs = client.get(f"{API}/library/likes", headers=other).json()
    assert not [t for t in theirs if t["id"] == track["id"]]


# ====================================================== user playlists
def test_create_a_playlist_and_read_it_back(client, auth):
    created = client.post(f"{API}/library/playlists", headers=auth, json={
        "name": "Late Night", "description": "for the small hours"})
    assert created.status_code == 201, created.text
    body = created.json()
    assert body["name"] == "Late Night"
    assert body["track_count"] == 0 and body["tracks"] == []

    listed = client.get(f"{API}/library/playlists", headers=auth).json()
    assert [p for p in listed if p["id"] == body["id"]]


def test_add_remove_and_reorder_tracks(client, auth):
    playlist = client.post(f"{API}/library/playlists", headers=auth,
                           json={"name": "Ordering"}).json()
    tracks = client.get(f"{API}/catalogue/tracks",
                        params={"playable_only": True, "limit": 3},
                        headers=auth).json()["tracks"]
    ids = [t["id"] for t in tracks]

    added = client.post(f"{API}/library/playlists/{playlist['id']}/tracks",
                        headers=auth, json={"track_ids": ids}).json()
    assert [t["id"] for t in added["tracks"]] == ids
    assert added["track_count"] == 3

    # Adding the same track again must not duplicate it.
    again = client.post(f"{API}/library/playlists/{playlist['id']}/tracks",
                        headers=auth, json={"track_ids": [ids[0]]}).json()
    assert again["track_count"] == 3

    reversed_ids = list(reversed(ids))
    ordered = client.put(f"{API}/library/playlists/{playlist['id']}/order",
                         headers=auth,
                         json={"track_ids": reversed_ids}).json()
    assert [t["id"] for t in ordered["tracks"]] == reversed_ids

    removed = client.delete(
        f"{API}/library/playlists/{playlist['id']}/tracks/{ids[0]}",
        headers=auth).json()
    assert ids[0] not in [t["id"] for t in removed["tracks"]]
    assert removed["track_count"] == 2


def test_the_same_track_can_sit_in_several_playlists(client, auth):
    """Section 5 asks for this explicitly."""
    track = _a_playable_track(client, auth)
    ids = []
    for name in ("Shared A", "Shared B"):
        playlist = client.post(f"{API}/library/playlists", headers=auth,
                               json={"name": name}).json()
        client.post(f"{API}/library/playlists/{playlist['id']}/tracks",
                    headers=auth, json={"track_ids": [track["id"]]})
        ids.append(playlist["id"])

    for playlist_id in ids:
        body = client.get(f"{API}/library/playlists/{playlist_id}",
                          headers=auth).json()
        assert [t for t in body["tracks"] if t["id"] == track["id"]]


def test_rename_and_describe(client, auth):
    playlist = client.post(f"{API}/library/playlists", headers=auth,
                           json={"name": "Before"}).json()
    body = client.patch(
        f"{API}/library/playlists/{playlist['id']}", headers=auth,
        json={"name": "After", "description": "renamed"}).json()
    assert body["name"] == "After" and body["description"] == "renamed"


def test_delete_removes_the_playlist_and_its_rows(client, auth):
    playlist = client.post(f"{API}/library/playlists", headers=auth,
                           json={"name": "Doomed"}).json()
    track = _a_playable_track(client, auth)
    client.post(f"{API}/library/playlists/{playlist['id']}/tracks",
                headers=auth, json={"track_ids": [track["id"]]})

    assert client.delete(f"{API}/library/playlists/{playlist['id']}",
                         headers=auth).status_code == 204
    assert client.get(f"{API}/library/playlists/{playlist['id']}",
                      headers=auth).status_code == 404
    # The cascade cleared the join rows, but never the track itself.
    assert db.track_by_id(track["id"]) is not None


def test_a_playlist_cover_is_borrowed_from_its_first_track(client, auth):
    playlist = client.post(f"{API}/library/playlists", headers=auth,
                           json={"name": "Covered"}).json()
    assert playlist["cover_url"] is None

    track = _a_playable_track(client, auth)
    body = client.post(f"{API}/library/playlists/{playlist['id']}/tracks",
                       headers=auth,
                       json={"track_ids": [track["id"]]}).json()
    assert body["cover_url"] == track["cover_url"]


def test_adding_an_unknown_track_is_rejected(client, auth):
    playlist = client.post(f"{API}/library/playlists", headers=auth,
                           json={"name": "Strict"}).json()
    response = client.post(f"{API}/library/playlists/{playlist['id']}/tracks",
                           headers=auth, json={"track_ids": [987654]})
    assert response.status_code == 404


def test_one_listener_cannot_touch_anothers_playlist(client, auth, other):
    mine = client.post(f"{API}/library/playlists", headers=auth,
                       json={"name": "Private"}).json()

    assert client.get(f"{API}/library/playlists/{mine['id']}",
                      headers=other).status_code == 404
    assert client.patch(f"{API}/library/playlists/{mine['id']}",
                        headers=other,
                        json={"name": "Stolen"}).status_code == 404
    assert client.delete(f"{API}/library/playlists/{mine['id']}",
                         headers=other).status_code == 404

    # Still mine, still called what I called it.
    assert client.get(f"{API}/library/playlists/{mine['id']}",
                      headers=auth).json()["name"] == "Private"


def test_hand_made_playlists_are_separate_from_hobby_playlists(client, auth):
    """A kept playlist must not appear in the hobby pipeline's list."""
    mine = client.post(f"{API}/library/playlists", headers=auth,
                       json={"name": "Not A Hobby"}).json()
    hobby_playlists = client.get(f"{API}/playlists", headers=auth).json()

    # The decisive check: the hobby list carries hobby_id, mine does not.
    assert all("hobby_id" in p for p in hobby_playlists)
    assert "hobby_id" not in mine


# ===================================================== recently played
def test_recently_played_records_and_dedupes(client, auth):
    tracks = client.get(f"{API}/catalogue/tracks",
                        params={"playable_only": True, "limit": 2},
                        headers=auth).json()["tracks"]
    first, second = tracks[0]["id"], tracks[1]["id"]

    for track_id in (first, second, first):
        assert client.post(f"{API}/library/recent/{track_id}",
                           headers=auth).status_code == 204

    recent = client.get(f"{API}/library/recent", headers=auth).json()
    ids = [t["id"] for t in recent]
    assert first in ids and second in ids
    assert ids.count(first) == 1, "one card per song, not one per play"
    assert all(t["played_at"] for t in recent)


def test_recent_history_is_per_listener(client, auth, other):
    track = _a_playable_track(client, auth)
    client.post(f"{API}/library/recent/{track['id']}", headers=auth)

    theirs = client.get(f"{API}/library/recent", headers=other).json()
    assert not [t for t in theirs if t["id"] == track["id"]]


def test_library_endpoints_all_require_a_token(client):
    for method, path in (
            ("get", "/library/likes"),
            ("put", "/library/likes/1"),
            ("delete", "/library/likes/1"),
            ("get", "/library/playlists"),
            ("post", "/library/playlists"),
            ("get", "/library/recent"),
            ("get", "/catalogue/genres"),
            ("get", "/catalogue/search/all?q=x"),
    ):
        response = getattr(client, method)(f"{API}{path}")
        assert response.status_code == 401, f"{method} {path} was not guarded"


# ============================================================= sharing
def _playlist_with_a_track(client, auth, name="Shared List") -> dict:
    track = _a_playable_track(client, auth)
    return client.post(f"{API}/library/playlists", headers=auth, json={
        "name": name, "description": "for friends",
        "track_ids": [track["id"]]}).json()


def test_share_makes_a_link_and_reuses_it(client, auth):
    playlist = _playlist_with_a_track(client, auth)
    first = client.post(f"{API}/library/playlists/{playlist['id']}/share",
                        headers=auth)
    assert first.status_code == 200, first.text
    token = first.json()["token"]
    assert len(token) >= 16

    again = client.post(f"{API}/library/playlists/{playlist['id']}/share",
                        headers=auth).json()["token"]
    assert again == token, "sharing twice must not break a link already sent"

    detail = client.get(f"{API}/library/playlists/{playlist['id']}",
                        headers=auth).json()
    assert detail["share_token"] == token


def test_a_shared_link_opens_without_any_account(client, auth):
    playlist = _playlist_with_a_track(client, auth, "Public One")
    token = client.post(f"{API}/library/playlists/{playlist['id']}/share",
                        headers=auth).json()["token"]

    public = client.get(f"{API}/shared/{token}")      # no Authorization
    assert public.status_code == 200, public.text
    body = public.json()
    assert body["name"] == "Public One"
    assert body["track_count"] == 1
    assert body["tracks"][0]["playable"] is True
    assert body["owner_name"] == "library"


def test_a_shared_link_reveals_nothing_private(client, auth):
    playlist = _playlist_with_a_track(client, auth, "Private Bits")
    track_id = playlist["tracks"][0]["id"]
    client.put(f"{API}/library/likes/{track_id}", headers=auth)
    token = client.post(f"{API}/library/playlists/{playlist['id']}/share",
                        headers=auth).json()["token"]

    raw = client.get(f"{API}/shared/{token}").text
    assert "@tunemate.dev" not in raw, "the owner email must never leak"
    body = client.get(f"{API}/shared/{token}").json()
    assert "user_id" not in body and "email" not in body
    assert all(t["liked"] is False for t in body["tracks"]), (
        "the owner likes are not public")


def test_revoking_kills_the_link(client, auth):
    playlist = _playlist_with_a_track(client, auth, "Short Lived")
    token = client.post(f"{API}/library/playlists/{playlist['id']}/share",
                        headers=auth).json()["token"]
    assert client.delete(f"{API}/library/playlists/{playlist['id']}/share",
                         headers=auth).status_code == 204

    gone = client.get(f"{API}/shared/{token}")
    assert gone.status_code == 404
    assert gone.json()["error"]["code"] == "SHARE_NOT_FOUND"


def test_deleting_a_playlist_kills_its_link(client, auth):
    playlist = _playlist_with_a_track(client, auth, "Doomed Share")
    token = client.post(f"{API}/library/playlists/{playlist['id']}/share",
                        headers=auth).json()["token"]
    client.delete(f"{API}/library/playlists/{playlist['id']}", headers=auth)
    assert client.get(f"{API}/shared/{token}").status_code == 404


def test_only_the_owner_can_share_or_unshare(client, auth, other):
    playlist = _playlist_with_a_track(client, auth, "Mine To Share")
    assert client.post(f"{API}/library/playlists/{playlist['id']}/share",
                       headers=other).status_code == 404
    token = client.post(f"{API}/library/playlists/{playlist['id']}/share",
                        headers=auth).json()["token"]
    assert client.delete(f"{API}/library/playlists/{playlist['id']}/share",
                         headers=other).status_code == 404
    assert client.get(f"{API}/shared/{token}").status_code == 200


def test_a_made_up_token_is_a_plain_404(client):
    assert client.get(f"{API}/shared/notarealtokenatall").status_code == 404
    assert client.get(f"{API}/shared/x").status_code == 422     # too short


def test_the_shared_router_has_no_write_routes():
    """Read-only by construction, not by convention."""
    from app.routers import shared_router
    methods = {m for route in shared_router.routes for m in route.methods}
    assert methods <= {"GET", "HEAD"}


# ============================================================= profile
def test_me_reports_when_the_account_was_made(client, auth):
    body = client.get(f"{API}/auth/me", headers=auth).json()
    assert body["created_at"] and len(body["created_at"]) >= 10


def test_a_listener_can_rename_themselves(client, auth):
    body = client.patch(f"{API}/auth/me", headers=auth,
                        json={"display_name": "  New Name  "}).json()
    assert body["display_name"] == "New Name"
    assert client.get(f"{API}/auth/me", headers=auth).json()["display_name"] == "New Name"


def test_a_blank_name_or_unknown_timezone_is_refused(client, auth):
    assert client.patch(f"{API}/auth/me", headers=auth,
                        json={"display_name": "   "}).status_code == 422
    assert client.patch(f"{API}/auth/me", headers=auth,
                        json={"timezone": "Mars/Olympus"}).status_code == 422
    good = client.patch(f"{API}/auth/me", headers=auth,
                        json={"timezone": "Europe/London"})
    assert good.status_code == 200 and good.json()["timezone"] == "Europe/London"


def test_email_cannot_be_changed_through_the_profile(client, auth):
    before = client.get(f"{API}/auth/me", headers=auth).json()["email"]
    client.patch(f"{API}/auth/me", headers=auth,
                 json={"email": "hijack@tunemate.dev"})
    assert client.get(f"{API}/auth/me", headers=auth).json()["email"] == before


def test_renaming_needs_a_token(client):
    assert client.patch(f"{API}/auth/me",
                        json={"display_name": "x"}).status_code == 401

