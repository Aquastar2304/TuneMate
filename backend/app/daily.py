"""Daily playlists (TuneMate 2.0, Phase 5).

Made once per listener-local day, the first time they are asked for, and
stored in daily_playlists, so they stay the same all day.

From one day to the next about a third to a half carries over: first the
songs the listener liked or finished from yesterday's list (at most half),
then the best of the rest of yesterday's, up to 40%. Anything marked "Not
for me", or skipped since, never comes back. The rest is new.

Each kind is a mood target (the six-feature space the rest of TuneMate
uses) plus, when personalisation is on, everything personalise.score knows
about the listener. With personalisation off, only the mood target and the
catalogue are used. A kind with fewer than MIN_TRACKS candidates is left
out rather than padded; "New Independent Music" is named so because
TuneMate has no trend data and will not claim it.
"""

from __future__ import annotations

import datetime as dt
import json

import numpy as np

from . import db
from . import personalise as P

SIZE = 20
MIN_TRACKS = 8
KEEP_LIKED = 0.5          # at most half carried over because it was enjoyed
KEEP_TOTAL = 0.4          # carried over in all, when there is enough

F = {name: n for n, name in enumerate(P.FEATURES)}   # feature column positions

KINDS = {
    "morning_energy": {"title": "Morning Energy", "subtitle": "A bright start to the day",
                       "moods": ["uplifting", "energetic"], "band": "morning"},
    "deep_focus": {"title": "Deep Focus", "subtitle": "Mostly instrumental, steady pace",
                   "moods": ["focus"], "where": lambda m: m[:, F["instrumentalness"]] >= 0.5},
    "workout_energy": {"title": "Workout Energy", "subtitle": "Fast and loud",
                       "moods": ["energetic"],
                       "where": lambda m: (m[:, F["energy"]] >= 0.6) & (m[:, F["tempo_n"]] >= 0.45)},
    "evening_unwind": {"title": "Evening Unwind", "subtitle": "Slow down after the day",
                       "moods": ["calm", "calm-creative"], "band": "evening"},
    "late_night": {"title": "Late Night Thoughts", "subtitle": "Quiet songs for late hours",
                   "moods": ["melancholic", "calm"], "band": "late_night",
                   "where": lambda m: m[:, F["energy"]] <= 0.5},
    "weekend_vibes": {"title": "Weekend Vibes", "subtitle": "Saturday and Sunday only",
                      "moods": ["uplifting"], "weekend": True,
                      "where": lambda m: m[:, F["danceability"]] >= 0.55},
    "regional_discoveries": {"title": "Regional Discoveries",
                             "subtitle": "Songs from across India you haven't heard",
                             "moods": ["neutral"], "regional": True},
    "language_favourites": {"title": "Language Favourites", "subtitle": "In the languages you chose",
                            "moods": ["neutral"], "languages": True},
    "missed": {"title": "Songs You Might Have Missed",
               "subtitle": "By artists you like, not heard yet", "moods": ["neutral"], "missed": True},
    "new_independent": {"title": "New Independent Music",
                        "subtitle": "Added this month from independent artists",
                        "moods": ["neutral"], "new": True},
}


def _target(moods: list[str]):
    vectors = [v for v in (db.mood_vector(m) for m in moods) if v is not None]
    return np.mean(np.array(vectors, dtype=np.float32), axis=0) if vectors else None


def _stored(user_id: int, day: str) -> dict:
    return {r["kind"]: r for r in db.query(
        "SELECT kind, track_ids, reasons FROM daily_playlists WHERE user_id = ? AND for_date = ?",
        (user_id, day))}


def _make(kind: str, spec: dict, cat, p, prev: list[int]) -> tuple[list[int], dict]:
    """Track ids and reasons for one kind, or ([], {}) when there is too little."""
    target = _target(spec["moods"])
    s = P.score(cat, p, mood_target=target, mood_weight=2.2 if p.personalised else 1.0)
    n = len(cat)
    usable = np.ones(n, dtype=bool)
    for tid in p.excluded:
        if tid in cat.pos:
            usable[cat.pos[tid]] = False
    recent_skip = P.utc_now() - dt.timedelta(days=2)
    for tid, st in p.plays.items():
        if st["skips"] and st["last"] and st["last"] >= recent_skip and tid in cat.pos:
            usable[cat.pos[tid]] = False
    cand = usable.copy()
    if "where" in spec:
        cand &= spec["where"](cat.matrix)
    heard = p.heard
    if spec.get("regional"):
        cand &= cat.tagged & P.mask(cat, lambda i: int(cat.ids[i]) not in heard)
        if p.region:                          # not the home state: that's Regional Favourites
            cand &= P.mask(cat, lambda i: p.region not in cat.regions[i])
    if spec.get("languages"):
        langs = p.languages - {"en", "zxx"}
        if not langs:
            return [], {}
        cand &= P.mask(cat, lambda i: bool(cat.languages[i] & langs))
    if spec.get("missed"):
        liked_artists = {cat.artist_key[cat.pos[t]] for t in (set(p.liked) | {
            t for t, st in p.plays.items() if st["completes"]}) if t in cat.pos}
        if not liked_artists:
            return [], {}
        cand &= P.mask(cat, lambda i: cat.artist_key[i] in liked_artists and int(cat.ids[i]) not in heard)
    if spec.get("new"):
        cand &= cat.created <= P.NEW_DAYS
    if int(cand.sum()) < MIN_TRACKS:
        return [], {}

    # Carry over part of yesterday's list.
    keep: list[int] = []
    prev_pos = [cat.pos[t] for t in prev if t in cat.pos and cand[cat.pos[t]]]
    enjoyed = [i for i in prev_pos if int(cat.ids[i]) in p.liked
               or p.plays.get(int(cat.ids[i]), {}).get("completes", 0) > 0]
    keep.extend(enjoyed[:int(SIZE * KEEP_LIKED)])
    rest = sorted((i for i in prev_pos if i not in keep), key=lambda i: -s.total[i])
    keep.extend(rest[:max(0, int(SIZE * KEEP_TOTAL) - len(keep))])
    fresh = cand.copy()
    for i in prev_pos:
        fresh[i] = False                       # yesterday's other songs rest a day
    # Mood playlists keep a share of international songs (with album art);
    # the regional and language ones are about Indian music and don't.
    general = not (spec.get("regional") or spec.get("languages") or spec.get("new") or spec.get("missed"))
    picked = P.select(cat, s.total, fresh, k=SIZE - len(keep),
                      seed=f"{p.user_id}:{p.today.isoformat()}:{kind}",
                      quotas=[(~cat.tagged, P.INTERNATIONAL_SHARE)] if general else None)
    chosen = sorted(keep + picked, key=lambda i: -s.total[i])
    if len(chosen) < MIN_TRACKS:
        return [], {}
    reasons = {}
    for i in chosen:
        if p.personalised:
            reason, _ = P.explain(cat, p, s, i, mood_reason={"code": "kind",
                                                             "params": {"label": spec["title"]}})
        else:
            reason = {"code": "kind", "params": {"label": spec["title"]}}
        reasons[str(int(cat.ids[i]))] = reason
    return [int(cat.ids[i]) for i in chosen], reasons


def daily(user_id: int, now: dt.datetime | None = None) -> dict:
    """Today's daily playlists, making any not made yet."""
    cat = P.catalogue()
    _, here = P.local_now(user_id, now)
    today = here.date()
    day = today.isoformat()
    stored = _stored(user_id, day)
    weekend = today.weekday() >= 5
    wanted = [k for k, spec in KINDS.items() if weekend or not spec.get("weekend")]
    missing = [k for k in wanted if k not in stored]
    if missing and len(cat):
        p = P.build_profile(user_id, cat, now)
        yesterday = _stored(user_id, (today - dt.timedelta(days=1)).isoformat())
        for kind in missing:
            prev = json.loads(yesterday[kind]["track_ids"]) if kind in yesterday else []
            ids, reasons = _make(kind, KINDS[kind], cat, p, prev)
            # An empty row too, so a kind that can't be made isn't retried all day.
            db.execute("INSERT OR IGNORE INTO daily_playlists (user_id, kind, for_date, track_ids, reasons) "
                       "VALUES (?, ?, ?, ?, ?)", (user_id, kind, day, json.dumps(ids), json.dumps(reasons)))
        db.execute("DELETE FROM daily_playlists WHERE user_id = ? AND for_date < ?",
                   (user_id, (today - dt.timedelta(days=7)).isoformat()))
        first_of_day = not stored
        stored = _stored(user_id, day)
        made = [k for k in wanted if k in stored and len(json.loads(stored[k]["track_ids"] or "[]")) >= MIN_TRACKS]
        if first_of_day and made:
            from .notify import create as notify
            notify(user_id, "daily", "Your daily mixes are ready",
                   f"{len(made)} playlists for today, like {KINDS[made[0]]['title']}.",
                   f"#/mix/daily:{made[0]}", f"daily:{day}")

    excluded = P.excluded_ids(user_id)
    band = P.band_of(here.hour)
    order = sorted(wanted, key=lambda k: (KINDS[k].get("band") != band, list(KINDS).index(k)))
    out = []
    for kind in order:
        row = stored.get(kind)
        if not row:
            continue
        ids = [t for t in json.loads(row["track_ids"] or "[]") if t not in excluded and t in cat.pos]
        if len(ids) < MIN_TRACKS:
            continue
        out.append({"key": kind, "title": KINDS[kind]["title"], "subtitle": KINDS[kind]["subtitle"],
                    "track_ids": ids, "reasons": json.loads(row["reasons"] or "{}"),
                    "now": KINDS[kind].get("band") == band})
    return {"for_date": day, "playlists": out}
