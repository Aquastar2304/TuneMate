"""TuneMate 2.0, Phases 4 and 5: Made Just For You, daily playlists, insights.

What must hold:
- ranking: a language match outranks a mismatch; skipped tracks sink;
  part of Daily Mix comes from outside the home state and languages;
- cold start: a listener with answers but no plays gets mixes built only
  from those answers (no "you played" reasons);
- every reason is the largest factor of that track's score;
- personalisation off or under 18: nothing personal used, nothing stored;
- the same day returns the same lists; "Not for me" removes a song at once
  and for good; Reset and Clear history forget the stored lists;
- daily playlists are stable within a day, carry over at most half to the
  next day (enjoyed songs first), never reuse an excluded song, and Weekend
  Vibes exists only at weekends;
- insights and the monthly recap match hand-computed numbers, use the
  listener's timezone, and a month without enough plays has no recap;
- every endpoint needs a session and only ever shows the caller's data.
"""

import datetime as dt

import pytest
from fastapi.testclient import TestClient

from app import daily, db, personalise as P
from app.main import app

API = "/api/v1"
_N = iter(range(100_000))


@pytest.fixture(scope="module")
def client():
    db.init_db()
    with TestClient(app) as test_client:
        yield test_client


def _account(client, prefs=None, tz="Asia/Kolkata"):
    n = next(_N)
    r = client.post(f"{API}/auth/register", json={
        "email": f"reco{n}@personalise.tunemate.dev", "password": "a-good-password",
        "display_name": "Meera", "timezone": tz})
    assert r.status_code == 201, r.text
    auth = {"Authorization": f"Bearer {r.json()['access_token']}"}
    uid = client.get(f"{API}/auth/me", headers=auth).json()["id"]
    if prefs:
        assert client.patch(f"{API}/me/preferences", headers=auth, json=prefs).status_code == 200
    return auth, uid


def _tracks(n, prefix, features=(0.5, 0.5, 0.5, 0.5, 0.5, 0.5), genre="folk", artist=None, days_old=60):
    tag = next(_N)
    rows = [{"source": "jamendo", "source_id": f"{prefix}-{tag}-{i}", "title": f"{prefix} {tag} {i}",
             "artist": artist or f"{prefix} Artist {tag} {i}", "genre": genre, "duration_ms": 200_000,
             **dict(zip(db.FEATURE_COLUMNS, features)),
             "audio_url": f"https://audio.invalid/{prefix}/{tag}/{i}.mp3"} for i in range(n)]
    db.insert_tracks(rows)
    ids = [r["id"] for r in db.query("SELECT id FROM tracks WHERE source_id LIKE ? ORDER BY id",
                                     (f"{prefix}-{tag}-%",))]
    added = (P.utc_now() - dt.timedelta(days=days_old)).strftime("%Y-%m-%d %H:%M:%S")
    db.execute(f"UPDATE tracks SET created_at = ? WHERE id IN ({', '.join('?' * len(ids))})", [added, *ids])
    return ids


def _tag(ids, kind, value):
    for t in ids:
        db.execute("INSERT OR IGNORE INTO track_tags (track_id, kind, value, evidence) VALUES (?, ?, ?, 'test')",
                   (t, kind, value))


def _play(uid, track_id, outcome="complete", seconds=180, hour=9, when=None):
    when = when or P.utc_now().strftime("%Y-%m-%d %H:%M:%S")
    db.execute("INSERT INTO listening_events (user_id, track_id, client_id, started_at, seconds, outcome, "
               "local_hour) VALUES (?, ?, ?, ?, ?, ?, ?)",
               (uid, track_id, f"t{next(_N)}", when, seconds, outcome, hour))


# ================================================================ ranking
def test_language_match_outranks_mismatch(client):
    _, uid = _account(client, {"age_group": "25_34", "languages": ["kn"]})
    kannada, other = _tracks(1, "Lang"), _tracks(1, "Lang")
    _tag(kannada, "language", "kn")
    _tag(other, "language", "ta")
    cat = P.catalogue()
    s = P.score(cat, P.build_profile(uid, cat))
    assert s.total[cat.pos[kannada[0]]] > s.total[cat.pos[other[0]]]


def test_skipped_tracks_sink(client):
    _, uid = _account(client, {"age_group": "25_34", "genres": ["folk"]})
    a, b = _tracks(2, "Skip")
    _play(uid, a, "skip")
    _play(uid, a, "skip")
    cat = P.catalogue()
    s = P.score(cat, P.build_profile(uid, cat))
    assert s.total[cat.pos[a]] < s.total[cat.pos[b]]


def test_daily_mix_keeps_a_share_from_outside_home_and_languages(client):
    _, uid = _account(client, {"age_group": "25_34", "region_code": "IN-GA", "country": "IN",
                               "languages": ["kok"], "genres": ["folk"]})
    home = _tracks(40, "Home")
    _tag(home, "region", "IN-GA")
    _tag(home, "language", "kok")
    result = P.recommendations(uid)
    mix = next(c for c in result["collections"] if c["key"] == "daily_mix")
    inside = sum(1 for t in mix["track_ids"] if t in set(home))
    assert len(mix["track_ids"]) == P.COLLECTION_SIZE
    assert inside > 0
    assert len(mix["track_ids"]) - inside >= P.COLLECTION_SIZE * P.DISCOVERY_QUOTA   # never all home


# ============================================================ cold start
def test_cold_start_uses_only_the_answers(client):
    _, uid = _account(client, {"age_group": "25_34", "languages": ["mr"], "genres": ["folk"],
                               "listening_contexts": ["study"]})
    _tag(_tracks(12, "Cold"), "language", "mr")
    result = P.recommendations(uid)
    assert result["collections"], result
    codes = {r["code"] for c in result["collections"] for r in c["reasons"].values()}
    assert not codes & {"played", "liked", "artist_played", "genre_played", "played_region"}
    keys = {c["key"] for c in result["collections"]}
    assert "all_time_favourites" not in keys and "throwback" not in keys      # no history: hidden


def test_nothing_to_go_on_means_no_mixes_and_says_why(client):
    _, uid = _account(client)
    result = P.recommendations(uid)
    assert result["collections"] == [] and result["needs"]


def test_every_reason_is_the_biggest_factor(client):
    _, uid = _account(client, {"age_group": "25_34", "languages": ["te"], "genres": ["folk", "pop"]})
    _tag(_tracks(10, "Why"), "language", "te")
    for c in P.recommendations(uid)["collections"]:
        for tid in c["track_ids"]:
            reason, factors = c["reasons"][str(tid)], c["factors"][str(tid)]
            if factors and c["key"] not in ("all_time_favourites", "throwback", "activity_mix"):
                assert reason["code"] == factors[0]["code"]
                shares = [f["share"] for f in factors]
                assert shares == sorted(shares, reverse=True)


# ================================================================ privacy
@pytest.mark.parametrize("prefs", [{"age_group": "25_34", "personalisation_on": False, "languages": ["kn"]},
                                   {"age_group": "under_18", "languages": ["kn"]}])
def test_no_personal_data_used_or_stored_when_off(client, prefs):
    auth, uid = _account(client, prefs)
    track = _tracks(1, "Off")[0]
    db.execute("INSERT INTO liked_songs (user_id, track_id, created_at) VALUES (?, ?, datetime('now'))",
               (uid, track))
    body = client.get(f"{API}/me/recommendations", headers=auth).json()
    assert body["personalised"] is False
    assert body["locked_reason"] in ("off", "minor")
    assert {c["key"] for c in body["collections"]} <= {"new_on_tunemate"}
    for c in body["collections"]:
        assert all(t["reason"]["code"] == "newest" for t in c["tracks"])
    assert db.query("SELECT COUNT(*) AS n FROM recommendation_runs WHERE user_id = ?", (uid,))[0]["n"] == 0


# =========================================================== stored runs
def test_same_day_same_lists_and_not_for_me_sticks(client):
    auth, uid = _account(client, {"age_group": "25_34", "genres": ["folk"], "languages": ["bn"]})
    _tag(_tracks(15, "Stable"), "language", "bn")
    first = client.get(f"{API}/me/recommendations", headers=auth).json()
    second = client.get(f"{API}/me/recommendations", headers=auth).json()
    ids = lambda body: {c["key"]: [t["id"] for t in c["tracks"]] for c in body["collections"]}
    assert ids(first) == ids(second)

    victim = first["collections"][0]["tracks"][0]
    assert victim["reason"]["text"]
    r = client.post(f"{API}/me/recommendations/feedback", headers=auth,
                    json={"track_id": victim["id"], "signal": "not_interested"})
    assert r.status_code == 204
    after = client.get(f"{API}/me/recommendations", headers=auth).json()
    assert all(victim["id"] not in [t["id"] for t in c["tracks"]] for c in after["collections"])
    # Rebuilt from scratch (as tomorrow), it is still left out.
    db.execute("DELETE FROM recommendation_runs WHERE user_id = ?", (uid,))
    rebuilt = client.get(f"{API}/me/recommendations", headers=auth).json()
    assert all(victim["id"] not in [t["id"] for t in c["tracks"]] for c in rebuilt["collections"])


def test_reset_and_clear_history_forget_the_lists(client):
    auth, _ = _account(client, {"age_group": "25_34", "genres": ["folk"]})
    client.get(f"{API}/me/recommendations", headers=auth)
    client.get(f"{API}/me/daily", headers=auth)
    some = _tracks(1, "Reset")[0]
    assert client.post(f"{API}/me/recommendations/feedback", headers=auth,
                       json={"track_id": some, "signal": "more_like_this"}).status_code == 204
    body = client.delete(f"{API}/me/recommendations", headers=auth).json()
    assert body["recommendation_runs"] > 0 and body["recommendation_feedback"] == 1
    assert body["daily_playlists"] > 0
    client.get(f"{API}/me/recommendations", headers=auth)
    cleared = client.delete(f"{API}/me/listening-history", headers=auth).json()
    assert cleared["recommendation_runs"] > 0


def test_feedback_is_checked(client):
    auth, _ = _account(client)
    assert client.post(f"{API}/me/recommendations/feedback", headers=auth,
                       json={"track_id": 99_999_999, "signal": "not_interested"}).status_code == 404
    assert client.post(f"{API}/me/recommendations/feedback", headers=auth,
                       json={"track_id": 1, "signal": "love"}).status_code == 422


def test_endpoints_need_a_session(client):
    for path in ("/me/recommendations", "/me/daily", "/me/insights", "/me/insights/recap/2026-11"):
        assert client.get(f"{API}{path}").status_code == 401
    assert client.delete(f"{API}/me/recommendations").status_code == 401


# ======================================================== daily playlists
def test_daily_playlists_are_stable_and_carry_over_at_most_half(client):
    _, uid = _account(client, {"age_group": "25_34", "genres": ["electronic"]})
    day1 = dt.datetime(2026, 12, 2, 4, 0, tzinfo=dt.timezone.utc)          # a Wednesday in India
    first = daily.daily(uid, now=day1)
    again = daily.daily(uid, now=day1)
    assert [p["track_ids"] for p in first["playlists"]] == [p["track_ids"] for p in again["playlists"]]
    focus = next(p for p in first["playlists"] if p["key"] == "deep_focus")
    loved, banned = focus["track_ids"][3], focus["track_ids"][4]
    db.execute("INSERT INTO liked_songs (user_id, track_id, created_at) VALUES (?, ?, datetime('now'))",
               (uid, loved))
    P.give_feedback(uid, banned, "not_interested")

    second = daily.daily(uid, now=day1 + dt.timedelta(days=1))
    focus2 = next(p for p in second["playlists"] if p["key"] == "deep_focus")
    overlap = set(focus["track_ids"]) & set(focus2["track_ids"])
    assert loved in focus2["track_ids"]                                     # enjoyed: kept
    assert banned not in focus2["track_ids"]                                 # excluded: never back
    assert len(overlap) <= daily.SIZE * daily.KEEP_LIKED
    assert set(focus2["track_ids"]) - set(focus["track_ids"])               # and something new


def test_weekend_vibes_only_at_weekends(client):
    _, uid = _account(client, {"age_group": "25_34", "genres": ["pop"]})
    weekday = daily.daily(uid, now=dt.datetime(2026, 12, 2, 6, tzinfo=dt.timezone.utc))
    saturday = daily.daily(uid, now=dt.datetime(2026, 12, 5, 6, tzinfo=dt.timezone.utc))
    assert "weekend_vibes" not in {p["key"] for p in weekday["playlists"]}
    assert "weekend_vibes" in {p["key"] for p in saturday["playlists"]}


def test_daily_endpoint_puts_this_time_of_day_first(client):
    auth, _ = _account(client, {"age_group": "25_34"})
    body = client.get(f"{API}/me/daily", headers=auth).json()
    assert body["playlists"]
    nows = [p["now"] for p in body["playlists"]]
    assert nows == sorted(nows, reverse=True)
    assert all(len(p["tracks"]) >= daily.MIN_TRACKS for p in body["playlists"])


# ================================================================ insights
def test_insights_match_hand_counts(client):
    auth, uid = _account(client, tz="Asia/Kolkata")
    a = _tracks(1, "Ins", artist="Asha", genre="folk")[0]
    b = _tracks(1, "Ins", artist="Bala", genre="jazz")[0]
    _tag([a], "language", "kn")
    _tag([a], "region", "IN-KA")
    # 2026-11-02 is a Monday. 03:30 UTC is 09:00 in India.
    _play(uid, a, "complete", seconds=200, hour=9, when="2026-11-02 03:30:00")
    _play(uid, a, "complete", seconds=200, hour=9, when="2026-11-03 03:30:00")
    _play(uid, b, "skip", seconds=10, hour=21, when="2026-11-03 15:30:00")
    body = client.get(f"{API}/me/insights", headers=auth).json()
    assert body["totals"] == {"seconds": 410, "plays": 3, "tracks": 2, "artists": 2,
                              "completes": 2, "skips": 1, "days_active": 2}
    assert body["top_artists"][0] == {"name": "Asha", "plays": 2, "seconds": 400}
    assert body["top_tracks"][0]["track"]["id"] == a
    assert body["hours"][9] == 400 and body["hours"][21] == 10
    assert body["weekdays"][0] == 200 and body["weekdays"][1] == 210          # Mon, Tue
    assert body["languages"][0]["key"] == "kn" and body["languages"][0]["seconds"] == 400
    assert body["untagged_language_seconds"] == 10
    assert body["regions"][0]["label"] == "Karnataka"
    assert body["months"] == [{"month": "2026-11", "seconds": 410, "plays": 3}]
    assert body["since"].startswith("2026-11-02")
    assert body["recap_months"] == []                                        # 3 plays: too few


def test_monthly_recap_only_with_enough_listening(client):
    auth, uid = _account(client)
    old = _tracks(1, "Rec", artist="Old Friend")[0]
    new = _tracks(1, "Rec", artist="New Voice")[0]
    _play(uid, old, when="2026-10-10 10:00:00")
    for day in range(1, 6):
        _play(uid, new if day % 2 else old, when=f"2026-11-0{day} 10:00:00")
    assert client.get(f"{API}/me/insights/recap/2026-10", headers=auth).status_code == 404
    recap = client.get(f"{API}/me/insights/recap/2026-11", headers=auth).json()
    assert recap["title"] == "Your November in Music"
    assert recap["totals"]["plays"] == 5
    assert recap["new_artists"] == ["New Voice"]                             # Old Friend came before
    assert recap["top_artist"] == "New Voice"
    assert client.get(f"{API}/me/insights", headers=auth).json()["recap_months"] == ["2026-11"]
    assert client.get(f"{API}/me/insights/recap/2026-13", headers=auth).status_code == 422


def test_insights_are_only_your_own(client):
    auth_a, uid_a = _account(client)
    auth_b, _ = _account(client)
    _play(uid_a, _tracks(1, "Mine")[0])
    assert client.get(f"{API}/me/insights", headers=auth_a).json()["totals"]["plays"] == 1
    assert client.get(f"{API}/me/insights", headers=auth_b).json()["totals"]["plays"] == 0


@pytest.mark.parametrize("prefs", [{"age_group": "under_18", "region_code": "IN-KA", "country": "IN"},
                                   {"age_group": "25_34", "region_code": "IN-KA", "country": "IN",
                                    "personalisation_on": False}])
def test_regional_for_you_is_off_with_personalisation(client, prefs):
    auth, _ = _account(client, prefs)
    assert client.get(f"{API}/regional/for-you", headers=auth).json() == []


def test_one_artist_never_plays_twice_in_a_row_when_avoidable(client):
    _, uid = _account(client, {"age_group": "25_34", "languages": ["gu"]})
    same = _tracks(4, "Twin", artist="One Voice")
    _tag(same, "language", "gu")
    for c in P.recommendations(uid)["collections"]:
        cat = P.catalogue()
        artists = [cat.artist_key[cat.pos[t]] for t in c["track_ids"]]
        repeats = sum(1 for a, b in zip(artists, artists[1:]) if a == b)
        assert repeats == 0, (c["key"], artists)


def test_general_mixes_keep_international_songs_regional_ones_do_not_force_them(client):
    _, uid = _account(client, {"age_group": "25_34", "languages": ["ml"], "region_code": "IN-KL",
                               "country": "IN", "genres": ["folk"]})
    _tag(_tracks(40, "Mal"), "language", "ml")
    cat = P.catalogue()
    result = P.recommendations(uid)
    by_key = {c["key"]: c["track_ids"] for c in result["collections"]}
    untagged = lambda ids: sum(1 for t in ids if not cat.tagged[cat.pos[t]])
    assert untagged(by_key["daily_mix"]) >= P.COLLECTION_SIZE * P.INTERNATIONAL_SHARE
    if "language_mix" in by_key:
        assert untagged(by_key["language_mix"]) == 0              # a Malayalam mix stays Malayalam
    day = daily.daily(uid)
    focus = next((p for p in day["playlists"] if p["key"] == "deep_focus"), None)
    if focus:
        assert untagged(focus["track_ids"]) >= 1
