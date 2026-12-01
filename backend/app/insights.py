"""Listening insights and the monthly recap (TuneMate 2.0, Phase 5).

Everything is counted from listening_events, the plays TuneMate actually
recorded, so the numbers start on the day recording started; the response
says from when ("since"). Times are shown in the listener's own timezone.

Languages and states only exist for tagged tracks (the regional catalogue),
so those breakdowns report how much listening was untagged instead of
guessing. A month gets a recap only when it has at least RECAP_MIN_PLAYS
plays; there is never an empty "Your November in Music".
"""

from __future__ import annotations

import calendar
import datetime as dt
from collections import Counter, defaultdict

from . import db
from . import personalise as P
from . import preferences as ref
from .regional import language_label, region_label

RECAP_MIN_PLAYS = 5
TOP = 5
PERIODS = {"7d": 7, "30d": 30, "365d": 365, "all": None}


def _genre_label(key: str) -> str:
    return next((g["label"] for g in ref.GENRES if g["key"] == key), key.replace("-", " ").capitalize())


def _events(user_id: int, since: dt.datetime | None = None, until: dt.datetime | None = None) -> list[dict]:
    sql = ("SELECT e.track_id, e.started_at, e.seconds, e.outcome, e.local_hour, "
           "t.title, t.artist, t.genre FROM listening_events e JOIN tracks t ON t.id = e.track_id "
           "WHERE e.user_id = ?")
    params: list = [user_id]
    if since is not None:
        sql += " AND e.started_at >= ?"
        params.append(since.strftime("%Y-%m-%d %H:%M:%S"))
    if until is not None:
        sql += " AND e.started_at < ?"
        params.append(until.strftime("%Y-%m-%d %H:%M:%S"))
    return [dict(r) for r in db.query(sql + " ORDER BY e.started_at", params)]


def _tags(track_ids: set) -> dict:
    out: dict = defaultdict(lambda: {"language": [], "region": []})
    ids = sorted(track_ids)
    for start in range(0, len(ids), 500):
        chunk = ids[start:start + 500]
        marks = ", ".join("?" * len(chunk))
        for r in db.query(f"SELECT track_id, kind, value FROM track_tags WHERE kind IN ('language', 'region') "
                          f"AND track_id IN ({marks})", chunk):
            out[r["track_id"]][r["kind"]].append(r["value"])
    return out


def _share(counter: Counter, label, total: int, top: int = 8) -> list[dict]:
    return [{"key": k, "label": label(k), "seconds": v, "share": round(v / total, 3) if total else 0}
            for k, v in counter.most_common(top)]


def _summarise(events: list[dict], tz) -> dict:
    seconds = sum(e["seconds"] for e in events)
    by_track: dict = defaultdict(lambda: {"plays": 0, "seconds": 0})
    by_artist: dict = defaultdict(lambda: {"plays": 0, "seconds": 0})
    genres: Counter = Counter()
    hours = [0] * 24
    weekdays = [0] * 7
    days = set()
    months: dict = defaultdict(lambda: {"seconds": 0, "plays": 0})
    completes = skips = 0
    for e in events:
        by_track[e["track_id"]]["plays"] += 1
        by_track[e["track_id"]]["seconds"] += e["seconds"]
        by_artist[e["artist"]]["plays"] += 1
        by_artist[e["artist"]]["seconds"] += e["seconds"]
        if e["genre"]:
            genres[e["genre"].lower()] += e["seconds"]
        when = P.parse_utc(e["started_at"])
        local = when.astimezone(tz) if when else None
        hour = e["local_hour"] if e["local_hour"] is not None else (local.hour if local else None)
        if hour is not None:
            hours[int(hour) % 24] += e["seconds"]
        if local:
            weekdays[local.weekday()] += e["seconds"]
            days.add(local.date())
            m = months[local.strftime("%Y-%m")]
            m["seconds"] += e["seconds"]
            m["plays"] += 1
        completes += e["outcome"] == "complete"
        skips += e["outcome"] == "skip"

    tags = _tags(set(by_track))
    languages: Counter = Counter()
    regions: Counter = Counter()
    untagged_lang = untagged_region = 0
    for e in events:
        t = tags.get(e["track_id"], {"language": [], "region": []})
        if t["language"]:
            for code in t["language"]:
                languages[code] += e["seconds"]
        else:
            untagged_lang += e["seconds"]
        if t["region"]:
            for code in t["region"]:
                regions[code] += e["seconds"]
        else:
            untagged_region += e["seconds"]

    titles = {e["track_id"]: e for e in events}
    top_tracks = sorted(by_track.items(), key=lambda kv: (-kv[1]["plays"], -kv[1]["seconds"]))[:TOP]
    top_artists = sorted(by_artist.items(), key=lambda kv: (-kv[1]["plays"], -kv[1]["seconds"]))[:TOP]
    return {
        "totals": {"seconds": seconds, "plays": len(events), "tracks": len(by_track),
                   "artists": len(by_artist), "completes": completes, "skips": skips,
                   "days_active": len(days)},
        "top_track_ids": [{"track_id": tid, **v} for tid, v in top_tracks],
        "top_artists": [{"name": name, **v} for name, v in top_artists],
        "genres": _share(genres, _genre_label, seconds),
        "languages": _share(languages, lambda c: language_label(c) or c, seconds),
        "untagged_language_seconds": untagged_lang,
        "regions": _share(regions, lambda c: region_label(c) or c, seconds, top=10),
        "untagged_region_seconds": untagged_region,
        "hours": hours,
        "weekdays": weekdays,
        "months": [{"month": k, **months[k]} for k in sorted(months)],
        "_titles": titles,
    }


def insights(user_id: int, period: str = "all", now: dt.datetime | None = None) -> dict:
    tz, _ = P.local_now(user_id, now)
    days = PERIODS[period]
    since = (now or P.utc_now()) - dt.timedelta(days=days) if days else None
    events = _events(user_id, since)
    first = db.query("SELECT MIN(started_at) AS s FROM listening_events WHERE user_id = ?",
                     (user_id,))[0]["s"]
    out = _summarise(events, tz)
    out.pop("_titles")
    out.update(period=period, since=first, timezone=str(tz),
               recap_months=recap_months(user_id, tz))
    return out


def recap_months(user_id: int, tz) -> list[str]:
    counts: Counter = Counter()
    for r in db.query("SELECT started_at FROM listening_events WHERE user_id = ?", (user_id,)):
        when = P.parse_utc(r["started_at"])
        if when:
            counts[when.astimezone(tz).strftime("%Y-%m")] += 1
    return sorted((m for m, n in counts.items() if n >= RECAP_MIN_PLAYS), reverse=True)


def recap(user_id: int, month: str, now: dt.datetime | None = None) -> dict | None:
    """'Your November in Music', or None when that month has too little."""
    tz, _ = P.local_now(user_id, now)
    try:
        year, mon = (int(x) for x in month.split("-"))
        start_local = dt.datetime(year, mon, 1, tzinfo=tz)
    except (ValueError, TypeError):
        return None
    end_local = (start_local + dt.timedelta(days=32)).replace(day=1)
    to_utc = lambda d: d.astimezone(dt.timezone.utc)
    events = _events(user_id, to_utc(start_local), to_utc(end_local))
    if len(events) < RECAP_MIN_PLAYS:
        return None
    s = _summarise(events, tz)
    titles = s.pop("_titles")
    # Artists heard this month and never before it.
    before = {r["artist"] for r in db.query(
        "SELECT DISTINCT t.artist FROM listening_events e JOIN tracks t ON t.id = e.track_id "
        "WHERE e.user_id = ? AND e.started_at < ?",
        (user_id, to_utc(start_local).strftime("%Y-%m-%d %H:%M:%S")))}
    new_artists = sorted({e["artist"] for e in events} - before)
    busiest = max(range(7), key=lambda d: s["weekdays"][d])
    peak = max(range(24), key=lambda h: s["hours"][h])
    return {
        "month": month,
        "label": f"{calendar.month_name[mon]} {year}",
        "title": f"Your {calendar.month_name[mon]} in Music",
        **s,
        "new_artists": new_artists[:10],
        "new_artist_count": len(new_artists),
        "busiest_weekday": calendar.day_name[busiest] if s["weekdays"][busiest] else None,
        "peak_hour": peak if s["hours"][peak] else None,
        "top_genre": s["genres"][0]["label"] if s["genres"] else None,
        "top_language": s["languages"][0]["label"] if s["languages"] else None,
        "top_artist": s["top_artists"][0]["name"] if s["top_artists"] else None,
        "top_track_title": titles[s["top_track_ids"][0]["track_id"]]["title"] if s["top_track_ids"] else None,
    }
