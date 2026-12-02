"""The temporal trigger: notice when a hobby's window opens and push.

Section 6. The part that makes the app feel alive, and the part most
likely to break in deployment.

Two decisions carry the whole design:

**Wall clock plus IANA zone, never a UTC timestamp.** A user who says
"I jog at 6 AM" means 6 AM wherever they are. Converting to UTC at write
time breaks the moment they travel or their country shifts DST. At tick
time the current instant is converted into each user's local time and
compared against the stored wall clock.

**Five-minute granularity.** Nobody notices a jog reminder at 06:03
instead of 06:00, and it cuts scheduler load by 300x.
"""

from __future__ import annotations

import datetime as dt
import json
import logging
from dataclasses import dataclass, field
from zoneinfo import ZoneInfo, ZoneInfoNotFoundError

from . import config, db

log = logging.getLogger("tunemate.scheduler")

TICK_MINUTES = 5
DAILY_CAP = 6               # section 6: configurable, default 6
DISMISSAL_COOLDOWN_HOURS = 2
WEEKDAY_CODES = ["MON", "TUE", "WED", "THU", "FRI", "SAT", "SUN"]


@dataclass
class Due:
    """One notification the tick decided to send, or decided not to."""

    user_id: int
    hobby_id: int
    activity: str
    local_time: str
    status: str                       # "sent" | "suppressed" | "failed"
    reason: str | None = None         # why it was suppressed
    payload: dict = field(default_factory=dict)


def _zone(name: str | None):
    try:
        return ZoneInfo(name or "UTC")
    except (ZoneInfoNotFoundError, ValueError):
        # A bad zone string must not stop every other user's notification.
        log.warning("unknown timezone %r, falling back to UTC", name)
        return ZoneInfo("UTC")


def minutes_of(clock: str) -> int:
    hours, mins = clock.split(":")
    return int(hours) * 60 + int(mins)


def window_just_opened(local_now: dt.datetime, start: str,
                       span_minutes: int = TICK_MINUTES) -> bool:
    """True when `start` falls in the `span_minutes` ending at local_now.

    The comparison is circular, so a window at 00:02 is still caught by a
    tick at 00:04 rather than being missed every night.
    """
    now_minutes = local_now.hour * 60 + local_now.minute
    delta = (now_minutes - minutes_of(start)) % (24 * 60)
    return delta < span_minutes


def in_quiet_hours(local_now: dt.datetime, quiet: dict | None) -> bool:
    """Quiet hours usually cross midnight, so the range wraps."""
    if not quiet or not quiet.get("start") or not quiet.get("end"):
        return False
    now_minutes = local_now.hour * 60 + local_now.minute
    start, end = minutes_of(quiet["start"]), minutes_of(quiet["end"])
    if start == end:
        return False
    if start < end:
        return start <= now_minutes < end
    return now_minutes >= start or now_minutes < end      # wraps midnight


def day_matches(local_now: dt.datetime, days: list[str]) -> bool:
    if not days or "DAILY" in days:
        return True
    return WEEKDAY_CODES[local_now.weekday()] in days


# --------------------------------------------------------- suppression
def _parse(stamp: str | None) -> dt.datetime | None:
    if not stamp:
        return None
    try:
        parsed = dt.datetime.fromisoformat(stamp)
    except ValueError:
        return None
    # SQLite's datetime('now') is UTC but carries no offset.
    if parsed.tzinfo is None:
        return parsed.replace(tzinfo=dt.timezone.utc)
    return parsed


def _sent_today(user_id: int, local_now: dt.datetime) -> int:
    """Notifications already sent to this user on their local date."""
    rows = db.query(
        "SELECT sent_at FROM notification_log "
        "WHERE user_id = ? AND status = 'sent'", (user_id,))
    today = local_now.date()
    total = 0
    for row in rows:
        stamp = _parse(row["sent_at"])
        if stamp and stamp.astimezone(local_now.tzinfo).date() == today:
            total += 1
    return total


def _handled_recently(hobby_id: int, now_utc: dt.datetime) -> bool:
    """Whether this hobby's window was already dealt with by an earlier tick.

    The tick runs every minute but looks back TICK_MINUTES, so a missed tick
    is caught up; this stops the following ticks sending it again.
    """
    rows = db.query(
        "SELECT sent_at FROM notification_log WHERE hobby_id = ? "
        "ORDER BY sent_at DESC LIMIT 1", (hobby_id,))
    if not rows:
        return False
    stamp = _parse(rows[0]["sent_at"])
    return stamp is not None and (now_utc - stamp) < dt.timedelta(minutes=TICK_MINUTES * 2)


def _recently_dismissed(user_id: int, hobby_id: int,
                        now_utc: dt.datetime) -> bool:
    rows = db.query(
        "SELECT sent_at FROM notification_log WHERE user_id = ? AND "
        "hobby_id = ? AND response = 'dismissed' "
        "ORDER BY sent_at DESC LIMIT 1", (user_id, hobby_id))
    if not rows:
        return False
    stamp = _parse(rows[0]["sent_at"])
    if stamp is None:
        return False
    return (now_utc - stamp) < dt.timedelta(hours=DISMISSAL_COOLDOWN_HOURS)


def suppression_reason(user: dict, hobby: dict, local_now: dt.datetime,
                       now_utc: dt.datetime,
                       playing_user_ids: set[int] | None = None) -> str | None:
    """The first rule that says no, or None to send (section 6)."""
    if not hobby.get("notifications_on", 1):
        return "disabled"
    if in_quiet_hours(local_now, hobby.get("quiet_hours")):
        return "quiet_hours"
    if playing_user_ids and user["id"] in playing_user_ids:
        return "already_playing"
    if _recently_dismissed(user["id"], hobby["id"], now_utc):
        return "recently_dismissed"
    if _sent_today(user["id"], local_now) >= DAILY_CAP:
        return "daily_cap"
    return None


# -------------------------------------------------------------- payload
def build_payload(hobby: dict, playlist: dict | None) -> dict:
    """Short on purpose: the hobby, one line, and the playlist's cover."""
    image = None
    if playlist:
        image = db.first_cover(db.loads(playlist.get("track_ids"), []))
    return {
        "title": hobby["activity"].capitalize(),
        "body": "Your mix is ready",
        "image": image,
        "data": {
            "hobby_id": hobby["id"],
            "playlist_id": playlist["id"] if playlist else None,
            "action": "OPEN_PLAYLIST",
        },
    }


def send_push(subscription: dict, payload: dict) -> None:
    """Deliver one Web Push message. Raises on failure."""
    from pywebpush import webpush

    if not config.VAPID_PRIVATE_KEY:
        raise RuntimeError("VAPID_PRIVATE_KEY is not set")

    webpush(
        subscription_info=subscription,
        data=json.dumps(payload),
        vapid_private_key=config.VAPID_PRIVATE_KEY,
        vapid_claims={"sub": f"mailto:{config.VAPID_CONTACT}"},
        timeout=10,
    )


# ----------------------------------------------------------------- tick
def tick(now_utc: dt.datetime | None = None, deliver: bool = True,
         playing_user_ids: set[int] | None = None) -> list[Due]:
    """One scheduler pass. Returns what it decided, for logging and tests.

    `deliver=False` runs every rule and logs the outcome without sending,
    which is how the tests and a dry run exercise the logic.
    """
    moment = now_utc or dt.datetime.now(dt.timezone.utc)
    moment = moment.astimezone(dt.timezone.utc)
    results: list[Due] = []

    rows = db.query(
        "SELECT h.*, u.timezone, u.push_subscription, u.quiet_hours "
        "FROM hobbies h JOIN users u ON u.id = h.user_id "
        "WHERE h.start_time IS NOT NULL AND h.start_time <> ''")

    for row in rows:
        hobby = dict(row)
        local_now = moment.astimezone(_zone(hobby["timezone"]))

        if not day_matches(local_now, db.loads(hobby["days"], ["DAILY"])):
            continue
        if not window_just_opened(local_now, hobby["start_time"]):
            continue
        if _handled_recently(hobby["id"], moment):
            continue

        hobby["quiet_hours"] = db.loads(hobby["quiet_hours"], None)
        user = {"id": hobby["user_id"]}
        local_label = local_now.strftime("%H:%M")

        reason = suppression_reason(user, hobby, local_now, moment,
                                    playing_user_ids)
        if reason:
            db.execute(
                "INSERT INTO notification_log (user_id, hobby_id, status, "
                "suppression_reason) VALUES (?, ?, 'suppressed', ?)",
                (hobby["user_id"], hobby["id"], reason))
            results.append(Due(hobby["user_id"], hobby["id"],
                               hobby["activity"], local_label,
                               "suppressed", reason))
            continue

        playlists = db.query(
            "SELECT * FROM playlists WHERE hobby_id = ? LIMIT 1", (hobby["id"],))
        payload = build_payload(hobby, dict(playlists[0]) if playlists else None)

        status, failure = "sent", None
        if deliver:
            subscription = db.loads(hobby["push_subscription"], None)
            if not subscription:
                status, failure = "suppressed", "no_subscription"
            else:
                try:
                    send_push(subscription, payload)
                except Exception as exc:          # noqa: BLE001
                    log.warning("push failed for user %s: %s",
                                hobby["user_id"], exc)
                    status, failure = "failed", str(exc)[:120]
                    # 404/410: the browser dropped this subscription. Forget
                    # it, so the app shows reminders as off and offers them.
                    gone = getattr(getattr(exc, "response", None), "status_code", None)
                    if gone in (404, 410):
                        db.set_push_subscription(hobby["user_id"], None)

        db.execute(
            "INSERT INTO notification_log (user_id, hobby_id, status, "
            "suppression_reason) VALUES (?, ?, ?, ?)",
            (hobby["user_id"], hobby["id"], status, failure))
        if deliver:   # in the app's list too, even when no push could go out
            from .notify import create as notify
            pl = playlists[0]["id"] if playlists else None
            notify(hobby["user_id"], "reminder", f"Time for {hobby['activity']}",
                   payload.get("body") or "Your playlist is ready.",
                   f"#/hobby/{pl}" if pl else "#/ai",
                   f"reminder:{hobby['id']}:{local_now.strftime('%Y-%m-%d %H:%M')}")
        results.append(Due(hobby["user_id"], hobby["id"], hobby["activity"],
                           local_label, status, failure, payload))

    return results
