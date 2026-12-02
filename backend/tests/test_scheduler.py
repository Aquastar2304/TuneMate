"""The temporal trigger: timezones, suppression, payload, the tick.

Section 13: the timezone tests matter most. Explicit cases for a user in
Asia/Kolkata (UTC+5:30, no DST), one in America/New_York (which does shift),
and a window crossing midnight - those three cover nearly every scheduler
bug there is.
"""

import datetime as dt
from zoneinfo import ZoneInfo

import pytest

from app import db, scheduler
from app.scheduler import (
    DAILY_CAP,
    build_payload,
    day_matches,
    in_quiet_hours,
    suppression_reason,
    tick,
    window_just_opened,
)

KOLKATA = ZoneInfo("Asia/Kolkata")
NEW_YORK = ZoneInfo("America/New_York")
UTC = dt.timezone.utc


def local(zone, *args):
    return dt.datetime(*args, tzinfo=zone)


# -------------------------------------------------------- window match
def test_a_window_opening_now_is_caught():
    assert window_just_opened(local(UTC, 2026, 3, 2, 6, 0), "06:00")


def test_a_window_inside_the_last_five_minutes_is_caught():
    # The tick runs every 5 minutes, so 06:00 must still fire at 06:04.
    assert window_just_opened(local(UTC, 2026, 3, 2, 6, 4), "06:00")


def test_a_window_outside_the_tick_is_not():
    assert not window_just_opened(local(UTC, 2026, 3, 2, 6, 5), "06:00")
    assert not window_just_opened(local(UTC, 2026, 3, 2, 5, 59), "06:00")


def test_a_window_just_after_midnight_is_not_missed():
    # Naive subtraction makes this negative and the hobby never fires.
    assert window_just_opened(local(UTC, 2026, 3, 2, 0, 4), "00:02")
    assert window_just_opened(local(UTC, 2026, 3, 2, 0, 1), "23:58")


# ------------------------------------------------------------ timezone
def test_kolkata_is_five_and_a_half_hours_ahead():
    # 00:30 UTC is 06:00 in Kolkata, so a 06:00 jog fires then.
    moment = dt.datetime(2026, 3, 2, 0, 30, tzinfo=UTC)
    assert window_just_opened(moment.astimezone(KOLKATA), "06:00")
    assert not window_just_opened(moment.astimezone(UTC), "06:00")


def test_new_york_before_and_after_the_dst_shift():
    """The same wall-clock hobby maps to different UTC instants in March.

    This is the bug the documentation calls classic: store a UTC timestamp
    at write time and the reminder silently moves by an hour.
    """
    # US DST began 2026-03-08. Before it, 07:00 local is 12:00 UTC.
    winter = dt.datetime(2026, 3, 2, 12, 0, tzinfo=UTC)
    assert window_just_opened(winter.astimezone(NEW_YORK), "07:00")

    # After it, 07:00 local is 11:00 UTC - and 12:00 UTC is now 08:00.
    summer = dt.datetime(2026, 3, 9, 11, 0, tzinfo=UTC)
    assert window_just_opened(summer.astimezone(NEW_YORK), "07:00")
    assert not window_just_opened(
        dt.datetime(2026, 3, 9, 12, 0, tzinfo=UTC).astimezone(NEW_YORK), "07:00")


def test_an_unknown_timezone_falls_back_to_utc_rather_than_crashing():
    assert scheduler._zone("Mars/Olympus").key == "UTC"
    assert scheduler._zone(None).key == "UTC"


# ---------------------------------------------------------------- days
def test_daily_matches_every_day():
    assert day_matches(local(UTC, 2026, 3, 2, 6, 0), ["DAILY"])
    assert day_matches(local(UTC, 2026, 3, 7, 6, 0), [])


def test_a_named_day_only_matches_itself():
    monday = local(UTC, 2026, 3, 2, 6, 0)
    assert day_matches(monday, ["MON"])
    assert not day_matches(monday, ["SUN"])


def test_a_weekend_hobby_does_not_fire_on_a_tuesday():
    assert not day_matches(local(UTC, 2026, 3, 3, 9, 0), ["SAT", "SUN"])
    assert day_matches(local(UTC, 2026, 3, 7, 9, 0), ["SAT", "SUN"])


# --------------------------------------------------------- quiet hours
def test_quiet_hours_wrap_around_midnight():
    quiet = {"start": "23:30", "end": "06:00"}
    assert in_quiet_hours(local(UTC, 2026, 3, 2, 23, 45), quiet)
    assert in_quiet_hours(local(UTC, 2026, 3, 2, 2, 0), quiet)
    assert not in_quiet_hours(local(UTC, 2026, 3, 2, 12, 0), quiet)


def test_quiet_hours_within_one_day():
    quiet = {"start": "09:00", "end": "17:00"}
    assert in_quiet_hours(local(UTC, 2026, 3, 2, 12, 0), quiet)
    assert not in_quiet_hours(local(UTC, 2026, 3, 2, 20, 0), quiet)


def test_no_quiet_hours_never_suppresses():
    for quiet in (None, {}, {"start": "", "end": ""},
                  {"start": "08:00", "end": "08:00"}):
        assert not in_quiet_hours(local(UTC, 2026, 3, 2, 8, 0), quiet)


# ------------------------------------------------------------- payload
def test_the_payload_carries_what_the_service_worker_needs():
    payload = build_payload(
        {"id": 7, "activity": "jogging"},
        {"id": 3, "name": "High Energy Jogging", "track_ids": "[]"})
    # Short on purpose: the hobby name, one line, the cover if there is one.
    assert payload["title"] == "Jogging"
    assert payload["body"] == "Your mix is ready"
    assert "image" in payload
    assert payload["data"] == {"hobby_id": 7, "playlist_id": 3,
                               "action": "OPEN_PLAYLIST"}


def test_a_hobby_with_no_playlist_still_notifies():
    payload = build_payload({"id": 7, "activity": "yoga"}, None)
    assert payload["data"]["playlist_id"] is None
    assert payload["title"] == "Yoga"
    assert payload["image"] is None


# ------------------------------------------------------- the full tick
@pytest.fixture
def seeded():
    """One user in Kolkata with a 06:00 daily jog."""
    db.init_db()
    email = f"tick-{dt.datetime.now().timestamp()}@tunemate.dev"
    user_id = db.create_user(email, "x", "Tick", "Asia/Kolkata")
    hobby_id = db.create_hobby(
        user_id, activity="jogging", mood="energetic", confidence=1.0,
        days=db.dumps(["DAILY"]), start_time="06:00", end_time="07:00",
        target_vector=db.dumps([0.5] * 6), notifications_on=1,
        user_confirmed=1, source_sentence="I jog at six")
    return user_id, hobby_id


# 00:30 UTC is 06:00 in Kolkata.
AT_SIX_IN_KOLKATA = dt.datetime(2026, 3, 2, 0, 30, tzinfo=UTC)


def test_the_tick_finds_a_hobby_whose_window_just_opened(seeded):
    _, hobby_id = seeded
    due = [d for d in tick(AT_SIX_IN_KOLKATA, deliver=False)
           if d.hobby_id == hobby_id]
    assert len(due) == 1
    assert due[0].local_time == "06:00"
    assert due[0].status == "sent"


def test_the_tick_is_quiet_at_other_times(seeded):
    _, hobby_id = seeded
    quiet_moment = dt.datetime(2026, 3, 2, 9, 0, tzinfo=UTC)   # 14:30 local
    assert [d for d in tick(quiet_moment, deliver=False)
            if d.hobby_id == hobby_id] == []


def test_every_decision_is_logged(seeded):
    _, hobby_id = seeded
    before = db.query(
        "SELECT COUNT(*) n FROM notification_log WHERE hobby_id = ?",
        (hobby_id,))[0]["n"]
    tick(AT_SIX_IN_KOLKATA, deliver=False)
    after = db.query(
        "SELECT COUNT(*) n FROM notification_log WHERE hobby_id = ?",
        (hobby_id,))[0]["n"]
    assert after == before + 1


def test_a_disabled_hobby_is_suppressed(seeded):
    user_id, hobby_id = seeded
    db.execute("UPDATE hobbies SET notifications_on = 0 WHERE id = ?",
               (hobby_id,))
    due = [d for d in tick(AT_SIX_IN_KOLKATA, deliver=False)
           if d.hobby_id == hobby_id]
    assert due[0].status == "suppressed"
    assert due[0].reason == "disabled"


def test_an_active_playback_session_suppresses(seeded):
    user_id, hobby_id = seeded
    due = [d for d in tick(AT_SIX_IN_KOLKATA, deliver=False,
                           playing_user_ids={user_id})
           if d.hobby_id == hobby_id]
    assert due[0].reason == "already_playing"


def test_quiet_hours_suppress_the_tick(seeded):
    user_id, hobby_id = seeded
    db.execute("UPDATE users SET quiet_hours = ? WHERE id = ?",
               (db.dumps({"start": "05:00", "end": "08:00"}), user_id))
    due = [d for d in tick(AT_SIX_IN_KOLKATA, deliver=False)
           if d.hobby_id == hobby_id]
    assert due[0].reason == "quiet_hours"


def test_a_recent_dismissal_suppresses(seeded):
    user_id, hobby_id = seeded
    recent = (AT_SIX_IN_KOLKATA - dt.timedelta(minutes=30)).strftime(
        "%Y-%m-%d %H:%M:%S")
    db.execute(
        "INSERT INTO notification_log (user_id, hobby_id, sent_at, status, "
        "response) VALUES (?, ?, ?, 'sent', 'dismissed')",
        (user_id, hobby_id, recent))
    due = [d for d in tick(AT_SIX_IN_KOLKATA, deliver=False)
           if d.hobby_id == hobby_id]
    assert due[0].reason == "recently_dismissed"


def test_an_old_dismissal_does_not_suppress(seeded):
    user_id, hobby_id = seeded
    old = (AT_SIX_IN_KOLKATA - dt.timedelta(hours=5)).strftime(
        "%Y-%m-%d %H:%M:%S")
    db.execute(
        "INSERT INTO notification_log (user_id, hobby_id, sent_at, status, "
        "response) VALUES (?, ?, ?, 'sent', 'dismissed')",
        (user_id, hobby_id, old))
    due = [d for d in tick(AT_SIX_IN_KOLKATA, deliver=False)
           if d.hobby_id == hobby_id]
    assert due[0].status == "sent"


def test_the_daily_cap_stops_the_seventh_notification(seeded):
    """A user with eight hobbies would otherwise be pinged all day."""
    user_id, hobby_id = seeded
    # Earlier the same day: six sent already. (Not at this very minute, which
    # would read as this window already handled, a different rule.)
    stamp = (AT_SIX_IN_KOLKATA - dt.timedelta(hours=3)).strftime("%Y-%m-%d %H:%M:%S")
    for _ in range(DAILY_CAP):
        db.execute(
            "INSERT INTO notification_log (user_id, hobby_id, sent_at, status) "
            "VALUES (?, ?, ?, 'sent')", (user_id, hobby_id, stamp))
    due = [d for d in tick(AT_SIX_IN_KOLKATA, deliver=False)
           if d.hobby_id == hobby_id]
    assert due[0].reason == "daily_cap"


def test_suppression_checks_run_in_the_documented_order(seeded):
    # Disabled beats everything: the cheapest check, and the one the user
    # asked for most explicitly.
    user_id, hobby_id = seeded
    local_now = AT_SIX_IN_KOLKATA.astimezone(KOLKATA)
    reason = suppression_reason(
        {"id": user_id},
        {"id": hobby_id, "notifications_on": 0,
         "quiet_hours": {"start": "05:00", "end": "08:00"}},
        local_now, AT_SIX_IN_KOLKATA, playing_user_ids={user_id})
    assert reason == "disabled"


def test_delivery_without_a_subscription_is_recorded_not_crashed(seeded):
    _, hobby_id = seeded
    due = [d for d in tick(AT_SIX_IN_KOLKATA, deliver=True)
           if d.hobby_id == hobby_id]
    assert due[0].status == "suppressed"
    assert due[0].reason == "no_subscription"
    # Still in the app's own list, once, pointing at the hobby's playlist.
    user_id, _ = seeded
    tick(AT_SIX_IN_KOLKATA, deliver=True)
    rows = db.query("SELECT * FROM notifications WHERE user_id = ? AND kind = 'reminder'", (user_id,))
    assert len(rows) == 1 and rows[0]["title"].startswith("Time for")


def test_a_hobby_with_no_window_is_never_due(seeded):
    user_id, _ = seeded
    quiet_id = db.create_hobby(
        user_id, activity="reading", mood="calm", confidence=1.0,
        days=db.dumps(["DAILY"]), start_time=None, end_time=None,
        target_vector=db.dumps([0.5] * 6), notifications_on=1,
        user_confirmed=1, source_sentence="I read")
    for moment_hour in range(0, 24, 3):
        moment = dt.datetime(2026, 3, 2, moment_hour, 0, tzinfo=UTC)
        assert [d for d in tick(moment, deliver=False)
                if d.hobby_id == quiet_id] == []


def test_a_window_is_handled_once_even_with_a_tick_every_minute(seeded):
    """The tick runs every minute but looks back several, so a missed tick
    is caught up; the minutes after must not send it again."""
    _, hobby_id = seeded
    first = [d for d in tick(AT_SIX_IN_KOLKATA, deliver=False) if d.hobby_id == hobby_id]
    assert first and first[0].status == "sent"
    for minute in (1, 2, 3, 4):
        later = AT_SIX_IN_KOLKATA + dt.timedelta(minutes=minute)
        again = [d for d in tick(later, deliver=False) if d.hobby_id == hobby_id]
        assert again == []
