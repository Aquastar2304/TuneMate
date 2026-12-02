"""The in-app notification list (TuneMate 2.0).

Each row is something real that happened for this listener, written when it
happens:
  - mixes:     today's "Made just for you" mixes were made
  - daily:     today's daily playlists were made
  - reminder:  a hobby reminder was sent (web push) for a hobby's start time
  - recap:     a month with enough listening now has its recap
  - playlist:  a hobby playlist was refreshed with new songs
  - account:   welcome, history cleared, recommendations reset

`dedupe_key` is unique per listener, so the same event is never listed
twice (a mix made again the same day, a reminder retried). Only the owner
ever reads their rows: every query is filtered by user_id from the session.
Rows older than KEEP_DAYS are dropped.
"""

from __future__ import annotations

import datetime as dt

from . import db

KEEP_DAYS = 90
LIST_LIMIT = 50


def create(user_id: int, kind: str, title: str, body: str | None = None,
           link: str | None = None, dedupe_key: str | None = None) -> bool:
    """Add a notification unless this event is already listed. True if added."""
    key = dedupe_key or f"{kind}:{title}"
    added = db.execute(
        "INSERT OR IGNORE INTO notifications (user_id, kind, title, body, link, dedupe_key, created_at) "
        "VALUES (?, ?, ?, ?, ?, ?, datetime('now'))",
        (user_id, kind, title[:140], (body or "")[:300] or None, link, key[:120]))
    return added > 0


def unread_count(user_id: int) -> int:
    return int(db.query("SELECT COUNT(*) AS n FROM notifications WHERE user_id = ? AND read_at IS NULL",
                        (user_id,))[0]["n"])


def list_for(user_id: int, limit: int = LIST_LIMIT) -> list[dict]:
    cut = (dt.datetime.now(dt.timezone.utc) - dt.timedelta(days=KEEP_DAYS)).strftime("%Y-%m-%d %H:%M:%S")
    db.execute("DELETE FROM notifications WHERE user_id = ? AND created_at < ?", (user_id, cut))
    return [dict(r) for r in db.query(
        "SELECT id, kind, title, body, link, created_at, read_at FROM notifications "
        "WHERE user_id = ? ORDER BY created_at DESC, id DESC LIMIT ?", (user_id, limit))]


def mark_read(user_id: int, notification_id: int) -> bool:
    return db.execute("UPDATE notifications SET read_at = datetime('now') "
                      "WHERE id = ? AND user_id = ? AND read_at IS NULL", (notification_id, user_id)) > 0


def mark_all_read(user_id: int) -> int:
    return db.execute("UPDATE notifications SET read_at = datetime('now') "
                      "WHERE user_id = ? AND read_at IS NULL", (user_id,))


def check_recap(user_id: int) -> None:
    """A month that now has a recap (5+ plays) gets one notification."""
    from . import insights, personalise
    tz, here = personalise.local_now(user_id)
    for month in insights.recap_months(user_id, tz)[:2]:
        if month == here.strftime("%Y-%m") and here.day < 28:
            continue                      # this month is still going: wait for its end
        year, mon = (int(x) for x in month.split("-"))
        name = dt.date(year, mon, 1).strftime("%B")
        create(user_id, "recap", f"Your {name} in Music is ready",
               "See what you listened to most that month.", f"#/insights/{month}", f"recap:{month}")
