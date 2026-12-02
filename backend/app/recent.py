"""Jump back in: recent songs and recent playlists together, newest first.

Songs come from recently_played. Playlists, mixes and other collections come
from the play contexts the player records with each play (listening_events.
context, e.g. "playlist:3", "hobby:12", "mix:daily_mix", "liked"): the last
time something was played from a collection is when it was last used. Each
collection is resolved to its current name, cover and screen; one that no
longer exists (a deleted playlist, yesterday's mix) is left out.

Nothing here is recorded when personalisation is off, so then only what
little is stored shows, as before.
"""

from __future__ import annotations

from . import daily, db, personalise
from .regional import region_label

LIMIT = 8


def _first_cover(rows) -> str | None:
    return next((r["cover_url"] for r in rows if r["cover_url"]), None)


def _cover_of(track_ids_json: str) -> str | None:
    """A mix's tile shows the first real artwork among its songs."""
    return _first_cover(db.tracks_by_ids(db.loads(track_ids_json, [])[:60]))


def _collection(user_id: int, context: str, today: str) -> dict | None:
    kind, _, ident = context.partition(":")
    if kind == "playlist" and ident.isdigit():
        p = db.user_playlist_by_id(int(ident), user_id)
        if p is None:
            return None
        cover = (dict(p).get("cover_url") or _first_cover(db.user_playlist_tracks(int(ident))))
        return {"key": context, "title": p["name"], "subtitle": "Playlist", "cover_url": cover,
                "link": f"#/playlist/{ident}"}
    if kind == "hobby" and ident.isdigit():
        p = db.playlist_by_id(int(ident), user_id)
        if p is None:
            return None
        ids = db.loads(p["track_ids"], [])[:6]
        cover = _first_cover(db.tracks_by_ids(ids))
        return {"key": context, "title": p["name"], "subtitle": "Hobby playlist", "cover_url": cover,
                "link": f"#/hobby/{ident}"}
    if kind == "liked":
        return {"key": context, "title": "Liked Songs", "subtitle": "Playlist", "cover_url": None,
                "link": "#/liked", "icon": "liked"}
    if kind == "downloads":
        return {"key": context, "title": "Downloads", "subtitle": "On this device", "cover_url": None,
                "link": "#/downloads", "icon": "downloads"}
    if kind == "mix" and ident:
        # Only today's mixes exist; an older one is not shown.
        if ident in personalise.ORDER:
            rows = db.query("SELECT weights, track_ids FROM recommendation_runs WHERE user_id = ? AND collection = ? "
                            "AND for_date = ?", (user_id, ident, today))
            if not rows:
                return None
            title = (db.loads(rows[0]["weights"], {}) or {}).get("title") or "Mix"
            return {"key": context, "title": title, "subtitle": "Made for you",
                    "cover_url": _cover_of(rows[0]["track_ids"]),
                    "link": f"#/mix/reco:{ident}", "icon": "mix"}
        if ident in daily.KINDS:
            rows = db.query("SELECT track_ids FROM daily_playlists WHERE user_id = ? AND kind = ? AND for_date = ?",
                            (user_id, ident, today))
            if not rows:
                return None
            return {"key": context, "title": daily.KINDS[ident]["title"], "subtitle": "Daily mix",
                    "cover_url": _cover_of(rows[0]["track_ids"]), "link": f"#/mix/daily:{ident}", "icon": "mix"}
        return None
    if kind == "regional":
        label = "India" if ident in ("", "IN") else (region_label(ident) or None)
        if label is None:
            return None
        link = "#/regional" if ident in ("", "IN") else f"#/regional/{ident}"
        return {"key": context, "title": f"Regional · {label}", "subtitle": "Regional", "cover_url": None,
                "link": link, "icon": "regional"}
    if kind == "mood" and ident:
        return {"key": context, "title": ident.replace("-", " ").capitalize(), "subtitle": "Mood",
                "cover_url": None, "link": f"#/mood/{ident}", "icon": "mood"}
    return None


def recent_items(user_id: int, limit: int = LIMIT) -> list[dict]:
    """Songs and collections, newest first, at most `limit`."""
    _, here = personalise.local_now(user_id)
    today = here.date().isoformat()
    items: list[tuple[str, dict]] = []
    for row in db.recently_played_tracks(user_id, limit):
        items.append((str(row["played_at"] or ""), {"type": "track", "row": row}))
    contexts = db.query(
        "SELECT context, MAX(started_at) AS last FROM listening_events "
        "WHERE user_id = ? AND context IS NOT NULL AND context <> '' "
        "GROUP BY context ORDER BY last DESC LIMIT 20", (user_id,))
    for c in contexts:
        found = _collection(user_id, c["context"], today)
        if found:
            items.append((str(c["last"] or ""), {"type": "collection", **found}))
    items.sort(key=lambda pair: pair[0], reverse=True)
    return [item for _, item in items[:limit]]
