"""Made Just For You (TuneMate 2.0, Phase 4).

An explainable hybrid score for every playable track, for one listener:

    score = w_lang*lang + w_region*region + w_genre*genre + w_mood*mood
          + w_activity*activity + w_artist*artist + w_engage*engage
          + w_pop*pop + w_novelty*novelty - w_skip*skip - w_recent*recent

Every term is 0-1 and comes from something real: the onboarding answers,
likes, plays (complete / skip) from listening_events, the listener's hobby
target vectors, "Not for me" / "More like this", and how many TuneMate
listeners have liked or finished a track. Weights live in DEFAULT_WEIGHTS
and can be overridden with the RECO_WEIGHTS environment variable (JSON).

Then, per collection:
- MMR re-ranking (relevance against similarity to what is already picked)
  with an artist cap, so a list is not ten songs by one artist;
- a discovery quota: part of Daily Mix comes from outside the listener's
  home state and languages, so the home state can never take over;
- a small jitter seeded by listener, day and collection, so lists change
  from day to day but not from one visit to the next.

Each track carries a reason: the largest explainable term of its score,
rendered as text ("Because you enjoy Kannada music"). It is true by
construction, because it is the term that put the track there.

A collection without enough real data is left out, never padded. With
personalisation off (or for under-18s) nothing personal is used at all:
only "New on TuneMate" is offered, and nothing is stored.

What was shown is stored in recommendation_runs, one row per collection per
listener-local day. The same day returns the same list (minus anything
marked "Not for me"); the next day avoids repeating yesterday.
"""

from __future__ import annotations

import datetime as dt
import json
import logging
import math
import random
from collections import Counter, defaultdict
from dataclasses import dataclass, field
from zoneinfo import ZoneInfo

import numpy as np

from . import config, db
from . import preferences as ref
from .regional import language_label, region_label, style_label

log = logging.getLogger("tunemate.personalise")

FEATURES = db.FEATURE_COLUMNS
DIM = len(FEATURES)
MAX_DIST = math.sqrt(DIM)

DEFAULT_WEIGHTS = {
    "lang": 0.9, "region": 0.6, "genre": 0.7, "mood": 0.8, "activity": 0.4,
    "artist": 0.8, "engage": 0.5, "pop": 0.1, "novelty": 0.3,
    "skip": 1.2, "recent": 0.8,
}
EXPLAINABLE = ("lang", "region", "genre", "mood", "activity", "artist", "engage", "novelty")

COLLECTION_SIZE = 20
INTERNATIONAL_SHARE = 0.3   # general mixes: at least this share of untagged, international songs
MIN_TRACKS = 5
DISCOVERY_QUOTA = 0.3
MMR_LAMBDA = 0.78
PER_ARTIST = 2
POOL = 300
KEEP_RUN_DAYS = 14
HISTORY_DAYS = 365
RECENT_DAYS = 3
NEW_DAYS = 30
THROWBACK_DAYS = 30

# Listener-local hours of each part of the day.
BANDS = {"morning": range(5, 12), "afternoon": range(12, 17),
         "evening": range(17, 22), "late_night": (22, 23, 0, 1, 2, 3, 4)}
BAND_LABEL = {"morning": "morning", "afternoon": "afternoon",
              "evening": "evening", "late_night": "late night"}
# Cold start: what a stated habit suggests, as a mood profile.
CONTEXT_MOOD = {"study": "focus", "workout": "energetic", "relax": "calm", "travel": "uplifting"}
BAND_MOOD = {"morning": "uplifting", "afternoon": "neutral",
             "evening": "calm-creative", "late_night": "calm"}


def weights() -> dict[str, float]:
    out = dict(DEFAULT_WEIGHTS)
    raw = getattr(config, "RECO_WEIGHTS", "") or ""
    if raw:
        try:
            for k, v in json.loads(raw).items():
                if k in out:
                    out[k] = float(v)
        except (ValueError, TypeError, AttributeError):
            log.warning("RECO_WEIGHTS is not valid JSON; using the defaults")
    return out


def band_of(hour: int) -> str:
    for name, hours in BANDS.items():
        if hour in hours:
            return name
    return "afternoon"


def utc_now() -> dt.datetime:
    return dt.datetime.now(dt.timezone.utc)


def parse_utc(text) -> dt.datetime | None:
    if not text:
        return None
    try:
        return dt.datetime.strptime(str(text)[:19], "%Y-%m-%d %H:%M:%S").replace(tzinfo=dt.timezone.utc)
    except ValueError:
        return None


# ================================================================ catalogue
@dataclass
class Catalogue:
    """Every playable track, as arrays, with its tags. Rebuilt only when the
    tracks or tags change."""
    ids: np.ndarray
    pos: dict
    artists: list
    artist_key: np.ndarray
    genres: np.ndarray
    matrix: np.ndarray
    languages: list
    regions: list
    styles: list
    created: np.ndarray            # days since added
    tagged: np.ndarray             # carries any regional tag

    def __len__(self) -> int:
        return len(self.ids)


_cache: dict = {"sig": None, "cat": None}


def _signature() -> tuple:
    a = db.query("SELECT COUNT(*) AS n, COALESCE(MAX(id), 0) AS m FROM tracks "
                 "WHERE audio_url IS NOT NULL")[0]
    b = db.query("SELECT COUNT(*) AS n FROM track_tags")[0]
    return (int(a["n"]), int(a["m"]), int(b["n"]))


def catalogue() -> Catalogue:
    sig = _signature()
    if _cache["sig"] == sig and _cache["cat"] is not None:
        return _cache["cat"]
    rows = db.query("SELECT id, artist, genre, created_at, " + ", ".join(FEATURES)
                    + " FROM tracks WHERE audio_url IS NOT NULL ORDER BY id")
    tags: dict = defaultdict(lambda: {"language": set(), "region": set(), "style": set()})
    for r in db.query("SELECT track_id, kind, value FROM track_tags"):
        tags[r["track_id"]][r["kind"]].add(r["value"])
    now = utc_now()
    created = []
    for r in rows:
        when = parse_utc(r["created_at"])
        created.append((now - when).total_seconds() / 86400 if when else 9999.0)
    ids = np.array([r["id"] for r in rows], dtype=np.int64)
    cat = Catalogue(
        ids=ids,
        pos={int(i): n for n, i in enumerate(ids)},
        artists=[r["artist"] for r in rows],
        artist_key=np.array([(r["artist"] or "").strip().lower() for r in rows], dtype=object),
        genres=np.array([(r["genre"] or "").lower() for r in rows], dtype=object),
        matrix=np.array([[float(r[c] or 0) for c in FEATURES] for r in rows],
                        dtype=np.float32).reshape(-1, DIM),
        languages=[frozenset(tags[r["id"]]["language"]) for r in rows],
        regions=[frozenset(tags[r["id"]]["region"]) for r in rows],
        styles=[frozenset(tags[r["id"]]["style"]) for r in rows],
        created=np.array(created, dtype=np.float32),
        tagged=np.array([any(tags[r["id"]].values()) for r in rows], dtype=bool),
    )
    _cache.update(sig=sig, cat=cat)
    return cat


def similarity(matrix: np.ndarray, target) -> np.ndarray:
    """0-1 closeness to a feature vector, stretched so that the usual range
    (most tracks sit between 0.5 and 1 by raw distance) spreads over 0-1."""
    raw = 1.0 - np.linalg.norm(matrix - np.asarray(target, dtype=np.float32), axis=1) / MAX_DIST
    return np.clip((raw - 0.5) / 0.5, 0.0, 1.0).astype(np.float32)


# ================================================================== profile
@dataclass
class Profile:
    user_id: int
    tz: ZoneInfo
    today: dt.date
    hour: int
    personalised: bool
    locked: str | None = None
    languages: set = field(default_factory=set)
    region: str | None = None
    genres: set = field(default_factory=set)
    styles: set = field(default_factory=set)
    artists_named: dict = field(default_factory=dict)   # lower -> as typed
    times: set = field(default_factory=set)
    contexts: set = field(default_factory=set)
    hobbies: list = field(default_factory=list)          # [{activity, mood, target, start}]
    liked: dict = field(default_factory=dict)            # id -> liked_at (UTC)
    plays: dict = field(default_factory=dict)            # id -> {plays, completes, skips, seconds, last}
    excluded: set = field(default_factory=set)
    more_like: set = field(default_factory=set)
    artist_aff: dict = field(default_factory=dict)
    genre_aff: dict = field(default_factory=dict)
    region_share: dict = field(default_factory=dict)
    taste: np.ndarray | None = None
    band_taste: dict = field(default_factory=dict)       # band -> (vector, count)
    popularity: dict = field(default_factory=dict)
    base: dict | None = None                             # per-request cache of the fixed terms

    @property
    def has_signal(self) -> bool:
        return bool(self.languages or self.region or self.genres or self.styles
                    or self.artists_named or self.contexts or self.times or self.hobbies
                    or self.liked or self.plays or self.more_like)

    @property
    def heard(self) -> set:
        return set(self.plays) | set(self.liked)


def user_tz(user_id: int) -> ZoneInfo:
    rows = db.query("SELECT timezone FROM users WHERE id = ?", (user_id,))
    try:
        return ZoneInfo(rows[0]["timezone"]) if rows and rows[0]["timezone"] else ZoneInfo("Asia/Kolkata")
    except Exception:                                   # noqa: BLE001 - an unknown zone name
        return ZoneInfo("Asia/Kolkata")


def local_now(user_id: int, now: dt.datetime | None = None) -> tuple[ZoneInfo, dt.datetime]:
    tz = user_tz(user_id)
    return tz, (now or utc_now()).astimezone(tz)


def lock_state(user_id: int) -> tuple[bool, str | None]:
    """(personalised, why not)."""
    prefs = db.preferences_for(user_id)
    if ref.personalisation_effective(prefs):
        return True, None
    return False, ("minor" if ref.locked_reason(prefs) else "off")


def build_profile(user_id: int, cat: Catalogue, now: dt.datetime | None = None) -> Profile:
    tz, here = local_now(user_id, now)
    prefs = db.preferences_for(user_id) or {}
    on, locked = lock_state(user_id)
    p = Profile(user_id=user_id, tz=tz, today=here.date(), hour=here.hour,
                personalised=on, locked=locked)
    if not on:
        return p

    p.languages = set(prefs.get("languages") or [])
    p.region = prefs.get("region_code") or None
    p.genres = set(prefs.get("genres") or [])
    p.styles = set(prefs.get("regional_styles") or [])
    p.artists_named = {a.strip().lower(): a.strip() for a in prefs.get("artists") or [] if a.strip()}
    p.times = set(prefs.get("listening_times") or [])
    p.contexts = set(prefs.get("listening_contexts") or [])

    for h in db.query("SELECT activity, mood, target_vector, start_time FROM hobbies WHERE user_id = ?",
                      (user_id,)):
        try:
            target = np.asarray(json.loads(h["target_vector"]), dtype=np.float32)
        except (ValueError, TypeError):
            continue
        if target.shape == (DIM,):
            p.hobbies.append({"activity": h["activity"], "mood": h["mood"], "target": target,
                              "start": h["start_time"]})

    for r in db.query("SELECT track_id, created_at FROM liked_songs WHERE user_id = ?", (user_id,)):
        p.liked[int(r["track_id"])] = parse_utc(r["created_at"])

    since = (utc_now() - dt.timedelta(days=HISTORY_DAYS)).strftime("%Y-%m-%d %H:%M:%S")
    band_vectors: dict = defaultdict(list)
    for r in db.query("SELECT track_id, outcome, seconds, started_at, local_hour FROM listening_events "
                      "WHERE user_id = ? AND started_at >= ?", (user_id, since)):
        tid = int(r["track_id"])
        s = p.plays.setdefault(tid, {"plays": 0, "completes": 0, "skips": 0, "seconds": 0, "last": None})
        s["plays"] += 1
        s["seconds"] += int(r["seconds"] or 0)
        if r["outcome"] == "complete":
            s["completes"] += 1
        elif r["outcome"] == "skip":
            s["skips"] += 1
        when = parse_utc(r["started_at"])
        if when and (s["last"] is None or when > s["last"]):
            s["last"] = when
        if r["outcome"] == "complete" and r["local_hour"] is not None and tid in cat.pos:
            band_vectors[band_of(int(r["local_hour"]))].append(cat.matrix[cat.pos[tid]])

    for r in db.query("SELECT track_id, signal FROM recommendation_feedback WHERE user_id = ?", (user_id,)):
        (p.excluded if r["signal"] == "not_interested" else p.more_like).add(int(r["track_id"]))

    # Affinities from behaviour: a finished play counts for, a skip against.
    artist_raw: Counter = Counter()
    genre_raw: Counter = Counter()
    region_raw: Counter = Counter()
    positive = []
    for tid, s in p.plays.items():
        i = cat.pos.get(tid)
        if i is None:
            continue
        value = s["completes"] * 1.0 + (s["plays"] - s["completes"] - s["skips"]) * 0.3 - s["skips"] * 0.7
        artist_raw[cat.artist_key[i]] += value
        if cat.genres[i]:
            genre_raw[cat.genres[i]] += value
        for reg in cat.regions[i]:
            region_raw[reg] += max(0.0, value)
        if s["completes"] > 0 and s["skips"] <= s["completes"]:
            positive.append(cat.matrix[i])
    for tid in set(p.liked) | p.more_like:
        i = cat.pos.get(tid)
        if i is None:
            continue
        artist_raw[cat.artist_key[i]] += 1.5
        if cat.genres[i]:
            genre_raw[cat.genres[i]] += 1.5
        for reg in cat.regions[i]:
            region_raw[reg] += 1.5
        positive.append(cat.matrix[i])
    for tid in p.excluded:
        i = cat.pos.get(tid)
        if i is not None:
            artist_raw[cat.artist_key[i]] -= 1.0
    scale = lambda c: {k: max(-1.0, min(1.0, v / 4.0)) for k, v in c.items()}   # 4 good plays = full
    p.artist_aff = scale(artist_raw)
    p.genre_aff = scale(genre_raw)
    total_region = sum(region_raw.values())
    p.region_share = {k: v / total_region for k, v in region_raw.items()} if total_region else {}
    if len(positive) >= 3:
        p.taste = np.mean(np.array(positive), axis=0)
    for band, vectors in band_vectors.items():
        p.band_taste[band] = (np.mean(np.array(vectors), axis=0), len(vectors))

    # How many listeners have liked or finished each track (log-scaled later).
    for r in db.query("SELECT track_id, COUNT(DISTINCT user_id) AS n FROM liked_songs GROUP BY track_id"):
        p.popularity[int(r["track_id"])] = int(r["n"])
    for r in db.query("SELECT track_id, COUNT(DISTINCT user_id) AS n FROM listening_events "
                      "WHERE outcome = 'complete' GROUP BY track_id"):
        p.popularity[int(r["track_id"])] = p.popularity.get(int(r["track_id"]), 0) + int(r["n"])
    return p


# ================================================================== scoring
@dataclass
class Scored:
    total: np.ndarray
    terms: dict
    detail: dict


def _base_terms(cat: Catalogue, p: Profile) -> tuple[dict, dict]:
    """The terms that do not depend on the collection, worked out once."""
    if p.base is not None:
        return p.base["terms"], p.base["detail"]
    n = len(cat)
    terms = {k: np.zeros(n, dtype=np.float32) for k in DEFAULT_WEIGHTS}
    detail: dict = {"lang": {}, "genre_src": {}, "artist_src": {}, "activity": {}}
    langs = p.languages
    for i in range(n):
        if langs:
            hit = cat.languages[i] & langs
            if hit:
                terms["lang"][i] = 1.0
                detail["lang"][i] = sorted(hit, key=lambda c: (c in ("en", "zxx"), c))[0]
        regs = cat.regions[i]
        if regs:
            if p.region and p.region in regs:
                terms["region"][i] = 1.0
            elif p.region_share:
                terms["region"][i] = min(1.0, max(p.region_share.get(r, 0.0) for r in regs) * 1.5)
        g = cat.genres[i]
        if g and g in p.genres:
            terms["genre"][i] = 1.0
            detail["genre_src"][i] = ("pref", g)
        elif cat.styles[i] & p.styles:
            terms["genre"][i] = 1.0
            detail["genre_src"][i] = ("style", sorted(cat.styles[i] & p.styles)[0])
        elif g and p.genre_aff.get(g, 0) > 0:
            terms["genre"][i] = p.genre_aff[g]
            detail["genre_src"][i] = ("plays", g)
        a = cat.artist_key[i]
        if a in p.artists_named:
            terms["artist"][i] = 1.0
            detail["artist_src"][i] = "named"
        elif p.artist_aff.get(a, 0) > 0:
            terms["artist"][i] = p.artist_aff[a]
            detail["artist_src"][i] = "plays"
        if p.artist_aff.get(a, 0) < 0:
            terms["skip"][i] = -p.artist_aff[a] * 0.5

    if p.taste is not None:
        terms["mood"] = similarity(cat.matrix, p.taste)
    if p.hobbies:
        sims = np.stack([similarity(cat.matrix, h["target"]) for h in p.hobbies])
        terms["activity"] = sims.max(axis=0).astype(np.float32)
        detail["activity"] = {"best": sims.argmax(axis=0)}

    novelty = np.ones(n, dtype=np.float32)
    recent_cut = utc_now() - dt.timedelta(days=RECENT_DAYS)
    for tid, s in p.plays.items():
        i = cat.pos.get(tid)
        if i is None:
            continue
        novelty[i] = 0.0
        terms["engage"][i] = min(1.0, max(0.0, (s["completes"] + 0.3 * (s["plays"] - s["completes"]
                                                                          - s["skips"])) / 3.0))
        if s["skips"]:
            terms["skip"][i] = max(terms["skip"][i], min(1.0, s["skips"] / 2.0))
        if s["last"] and s["last"] >= recent_cut:
            terms["recent"][i] = 1.0
    for tid in p.liked:
        i = cat.pos.get(tid)
        if i is not None:
            novelty[i] = 0.0
            terms["engage"][i] = 1.0
    if p.heard:
        terms["novelty"] = novelty
    if p.popularity:
        top = math.log1p(max(p.popularity.values()))
        for tid, c in p.popularity.items():
            i = cat.pos.get(tid)
            if i is not None and top:
                terms["pop"][i] = math.log1p(c) / top
    p.base = {"terms": terms, "detail": detail}
    return terms, detail


def score(cat: Catalogue, p: Profile, w: dict | None = None, mood_target=None,
          mood_weight: float | None = None, yesterday: set | None = None) -> Scored:
    w = dict(w or weights())
    base, base_detail = _base_terms(cat, p)
    terms = {k: v for k, v in base.items()}
    detail = dict(base_detail)
    detail["mood_src"] = "taste" if p.taste is not None else None
    if mood_target is not None:
        terms["mood"] = similarity(cat.matrix, mood_target)
        detail["mood_src"] = "target"
    if mood_weight is not None:
        w["mood"] = mood_weight
    if yesterday:
        recent = terms["recent"].copy()
        for tid in yesterday:
            i = cat.pos.get(tid)
            if i is not None:
                recent[i] = max(recent[i], 0.5)
        terms["recent"] = recent
    total = np.zeros(len(cat), dtype=np.float32)
    for k, arr in terms.items():
        total += (-w[k] if k in ("skip", "recent") else w[k]) * arr
    detail["weights"] = w
    return Scored(total=total, terms=terms, detail=detail)


def explain(cat: Catalogue, p: Profile, s: Scored, i: int, band: str | None = None,
            mood_reason: dict | None = None) -> tuple[dict, list]:
    """The reason (largest explainable term) and the top three factors."""
    w = s.detail["weights"]
    parts = []
    for k in EXPLAINABLE:
        value = float(w[k] * s.terms[k][i])
        if value > 0.05:
            parts.append((value, k))
    parts.sort(reverse=True)
    total = sum(v for v, _ in parts) or 1.0
    factors = []
    for value, k in parts[:3]:
        code, params = _reason_for(cat, p, s, i, k, band, mood_reason)
        factors.append({"code": code, "params": params, "share": round(value / total, 2)})
    if not factors:
        return {"code": "fits", "params": {}}, []
    return {"code": factors[0]["code"], "params": factors[0]["params"]}, factors


def _reason_for(cat, p, s, i, k, band, mood_reason=None):
    if k == "lang":
        code = s.detail["lang"].get(i)
        return "language", {"language": code, "label": language_label(code) or code}
    if k == "region":
        if p.region and p.region in cat.regions[i]:
            return "home_region", {"region": p.region, "label": region_label(p.region) or p.region}
        best = max(cat.regions[i], key=lambda r: p.region_share.get(r, 0.0))
        return "played_region", {"region": best, "label": region_label(best) or best}
    if k == "genre":
        src, value = s.detail["genre_src"].get(i, ("plays", cat.genres[i]))
        if src == "style":
            return "style", {"style": value, "label": style_label(value) or value}
        label = next((g["label"] for g in ref.GENRES if g["key"] == value), value.replace("-", " "))
        return ("genre" if src == "pref" else "genre_played"), {"genre": value, "label": label}
    if k == "artist":
        src = s.detail["artist_src"].get(i, "plays")
        name = p.artists_named.get(cat.artist_key[i], cat.artists[i])
        return ("artist" if src == "named" else "artist_played"), {"artist": name}
    if k == "mood":
        if s.detail.get("mood_src") == "target":
            if mood_reason:
                return mood_reason["code"], dict(mood_reason.get("params") or {})
            return ("time_of_day", {"band": band, "label": BAND_LABEL.get(band, band)}) if band else ("mood", {})
        return "taste", {}
    if k == "activity":
        best = s.detail["activity"].get("best")
        h = p.hobbies[int(best[i])] if best is not None else p.hobbies[0]
        return "activity", {"activity": h["activity"]}
    if k == "engage":
        tid = int(cat.ids[i])
        if tid in p.liked:
            return "liked", {}
        return "played", {"plays": p.plays.get(tid, {}).get("plays", 0)}
    return "new", {}


REASON_TEXT = {
    "language": "Because you enjoy {label} music",
    "home_region": "From {label}, your home state",
    "played_region": "From {label}, which you've been playing",
    "style": "Because you like {label} music",
    "genre": "Because you like {label}",
    "genre_played": "You've been playing a lot of {label}",
    "artist": "Because you like {artist}",
    "artist_played": "You often play {artist}",
    "time_of_day": "Fits what you play in the {label}",
    "mood": "Fits this mood",
    "taste": "Sounds like songs you like",
    "activity": "Good for {activity}",
    "liked": "From your Liked Songs",
    "played": "You've played this {plays} times",
    "new": "Something new for you",
    "fits": "Picked for you",
    "newest": "Recently added to TuneMate",
    "kind": "Fits {label}",
    "time_mood": "Suits the {label}",
}


def reason_text(reason: dict | None) -> str:
    reason = reason or {}
    params = dict(reason.get("params") or {})
    if reason.get("code") == "played" and params.get("plays") == 1:
        return "You've played this once"
    template = REASON_TEXT.get(reason.get("code"), REASON_TEXT["fits"])
    try:
        return template.format(**params)
    except (KeyError, IndexError):
        return REASON_TEXT["fits"]


# ================================================================ selection
def select(cat: Catalogue, total: np.ndarray, candidates: np.ndarray, k: int = COLLECTION_SIZE,
           per_artist: int = PER_ARTIST, outside: np.ndarray | None = None,
           quota: float = 0.0, seed: str = "", jitter: float = 0.04,
           lam: float = MMR_LAMBDA, quotas: list | None = None) -> list[int]:
    """MMR over the best POOL candidates, with an artist cap and quotas:
    `outside` with `quota`, plus any (mask, share) pairs in `quotas` (e.g.
    a share of international songs with album art). Returns positions."""
    idx = np.flatnonzero(candidates)
    if idx.size == 0:
        return []
    rng = random.Random(seed)
    noisy = total[idx] + np.array([rng.random() * jitter for _ in range(idx.size)], dtype=np.float32)
    order = np.argsort(-noisy, kind="stable")[:min(POOL, idx.size)]
    pool, rel = idx[order], noisy[order]
    lo, hi = float(rel.min()), float(rel.max())
    rel = (rel - lo) / (hi - lo) if hi > lo else np.ones_like(rel)
    vecs = cat.matrix[pool]
    max_sim = np.zeros(len(pool), dtype=np.float32)
    taken = np.zeros(len(pool), dtype=bool)
    per: Counter = Counter()
    rules = []                                   # [mask over pool, needed, have]
    if outside is not None and quota > 0:
        rules.append([outside[pool], math.ceil(quota * k), 0])
    for mask_all, share in quotas or ():
        rules.append([mask_all[pool], math.ceil(share * min(k, len(pool))), 0])
    # A quota can't ask for more than the pool holds.
    for r in rules:
        r[1] = min(r[1], int(r[0].sum()))
    picked: list[int] = []
    keys = [cat.artist_key[j] for j in pool]
    while len(picked) < k:
        allowed = ~taken & np.array([per[a] < per_artist for a in keys], dtype=bool)
        short = [r for r in rules if r[1] - r[2] > 0]
        if short and (k - len(picked)) <= sum(r[1] - r[2] for r in short):
            needed = np.zeros(len(pool), dtype=bool)
            for r in short:
                needed |= r[0]
            if (allowed & needed).any():
                allowed &= needed
        if not allowed.any():
            break
        mmr = lam * rel - (1 - lam) * max_sim
        mmr[~allowed] = -np.inf
        j = int(np.argmax(mmr))
        taken[j] = True
        per[keys[j]] += 1
        picked.append(int(pool[j]))
        for r in rules:
            if r[0][j]:
                r[2] += 1
        sim = 1.0 - np.linalg.norm(vecs - vecs[j], axis=1) / MAX_DIST
        max_sim = np.maximum(max_sim, sim)
    return spread(cat, picked)


def spread(cat: Catalogue, picked: list[int]) -> list[int]:
    """Keep the order, but never two songs by one artist back to back
    when another order allows it."""
    rest = list(picked)
    out: list[int] = []
    while rest:
        last = cat.artist_key[out[-1]] if out else None
        counts = Counter(cat.artist_key[i] for i in rest)
        top, n_top = counts.most_common(1)[0]
        if top != last and n_top * 2 > len(rest) - 1:
            # This artist fills half of what is left: place one now, or the
            # end of the list would have to put two together.
            j = next(n for n, i in enumerate(rest) if cat.artist_key[i] == top)
        else:
            j = next((n for n, i in enumerate(rest) if cat.artist_key[i] != last), 0)
        out.append(rest.pop(j))
    return out


# ============================================================== collections
@dataclass
class Collection:
    key: str
    title: str
    subtitle: str
    positions: list
    reasons: dict          # track_id -> reason
    factors: dict          # track_id -> factors


def mask(cat: Catalogue, fn) -> np.ndarray:
    return np.fromiter((bool(fn(i)) for i in range(len(cat))), dtype=bool, count=len(cat))


def shown_on(user_id: int, collection: str, day: dt.date) -> set:
    rows = db.query("SELECT track_ids FROM recommendation_runs WHERE user_id = ? AND collection = ? "
                    "AND for_date = ?", (user_id, collection, day.isoformat()))
    out: set = set()
    for r in rows:
        out.update(json.loads(r["track_ids"] or "[]"))
    return out


def finish(cat, p, s, key, title, subtitle, picked, band=None, reason_for=None,
           mood_reason=None) -> Collection:
    reasons, factors = {}, {}
    for i in picked:
        tid = int(cat.ids[i])
        if reason_for is not None:
            reasons[tid] = reason_for(i)
            factors[tid] = explain(cat, p, s, i, band, mood_reason)[1] if s is not None else []
        else:
            reasons[tid], factors[tid] = explain(cat, p, s, i, band, mood_reason)
    return Collection(key, title, subtitle, picked, reasons, factors)


def lang_names(codes) -> str:
    names = sorted(language_label(c) or c for c in codes if c not in ("en", "zxx"))[:2]
    return " & ".join(names)


def build_collections(user_id: int, now: dt.datetime | None = None,
                      only: set | None = None) -> tuple[Profile, list[Collection]]:
    cat = catalogue()
    p = build_profile(user_id, cat, now)
    if len(cat) == 0:
        return p, []
    w = weights()
    day = p.today.isoformat()
    seed = lambda key: f"{user_id}:{day}:{key}"
    usable = np.ones(len(cat), dtype=bool)
    for tid in p.excluded:
        if tid in cat.pos:
            usable[cat.pos[tid]] = False
    out: list[Collection] = []
    want = lambda key: only is None or key in only

    if not p.personalised:
        if want("new_on_tunemate"):
            fresh = usable & (cat.created <= NEW_DAYS)
            picked = select(cat, (NEW_DAYS - cat.created).astype(np.float32), fresh, seed=seed("new"))
            if len(picked) >= MIN_TRACKS:
                out.append(finish(cat, p, None, "new_on_tunemate", "New on TuneMate",
                                  "Recently added, for everyone", picked,
                                  reason_for=lambda i: {"code": "newest", "params": {}}))
        return p, out
    if not p.has_signal:
        return p, []

    heard = p.heard
    unheard = usable & mask(cat, lambda i: int(cat.ids[i]) not in heard)
    langs = p.languages - {"en", "zxx"}
    home_or_lang = mask(cat, lambda i: bool((p.region and p.region in cat.regions[i])
                                            or (cat.languages[i] & langs)))
    outside = ~home_or_lang
    band = band_of(p.hour)
    yesterday = p.today - dt.timedelta(days=1)
    played_artists = {cat.artist_key[cat.pos[t]] for t in heard if t in cat.pos}

    def scored(key, **kw):
        return score(cat, p, w, yesterday=shown_on(user_id, key, yesterday), **kw)

    # 1. Daily Mix: everything about the listener, a share from outside.
    if want("daily_mix"):
        s = scored("daily_mix")
        cand = usable & (s.terms["recent"] < 1.0)
        picked = select(cat, s.total, cand, outside=outside if (p.region or langs) else None,
                        quota=DISCOVERY_QUOTA, seed=seed("daily_mix"),
                        quotas=[(~cat.tagged, INTERNATIONAL_SHARE)])
        if len(picked) >= MIN_TRACKS:
            out.append(finish(cat, p, s, "daily_mix", "Daily Mix", "Made from everything you like", picked))

    # 2. Regional Favourites: the home state, or the regional styles chosen.
    if want("regional_favourites") and (p.region or p.styles):
        s = scored("regional_favourites")
        cand = usable & mask(cat, lambda i: bool((p.region and p.region in cat.regions[i])
                                                 or (cat.tagged[i] and cat.styles[i] & p.styles)))
        picked = select(cat, s.total + s.terms["region"], cand, seed=seed("regional_favourites"))
        if len(picked) >= MIN_TRACKS:
            where = region_label(p.region) if p.region else None
            sub = f"From {where} and the styles you like" if where else "The regional styles you like"
            out.append(finish(cat, p, s, "regional_favourites", "Regional Favourites", sub, picked))

    # 3. Language Mix: the listener's Indian languages.
    if want("language_mix") and langs:
        s = scored("language_mix")
        cand = usable & mask(cat, lambda i: bool(cat.languages[i] & langs))
        picked = select(cat, s.total, cand, seed=seed("language_mix"))
        if len(picked) >= MIN_TRACKS:
            out.append(finish(cat, p, s, "language_mix", f"{lang_names(langs)} Mix",
                              "Songs in your languages", picked))

    # 4. Mood Today: what this listener plays at this time of day, or, until
    #    there is enough of that, what their stated habits suggest.
    if want("mood_today"):
        target, said = None, None
        learnt = p.band_taste.get(band)
        if learnt and learnt[1] >= 5:
            target = learnt[0]
        elif band in p.times or p.contexts:
            mood = BAND_MOOD[band]
            if p.contexts and band in ("morning", "afternoon"):
                mood = CONTEXT_MOOD[sorted(p.contexts)[0]]
            target = db.mood_vector(mood)
            # Not learnt from plays, so the reason must not say "what you play".
            said = {"code": "time_mood", "params": {"band": band, "label": BAND_LABEL[band]}}
        if target is not None:
            s = scored("mood_today", mood_target=target, mood_weight=2.0)
            cand = usable & (s.terms["recent"] < 1.0)
            picked = select(cat, s.total, cand, seed=seed("mood_today"),
                            quotas=[(~cat.tagged, INTERNATIONAL_SHARE)])
            if len(picked) >= MIN_TRACKS:
                out.append(finish(cat, p, s, "mood_today", "Mood Today",
                                  f"For your {BAND_LABEL[band]}", picked, band=band, mood_reason=said))

    # 5. Discovery Mix: outside the usual, never heard, artists not played.
    if want("discovery_mix"):
        s = scored("discovery_mix")
        cand = unheard & mask(cat, lambda i: cat.artist_key[i] not in played_artists)
        if p.region or langs:
            cand = cand & outside
        picked = select(cat, s.total - w["lang"] * s.terms["lang"] - w["region"] * s.terms["region"],
                        cand, per_artist=1, seed=seed("discovery_mix"), jitter=0.08)
        if len(picked) >= MIN_TRACKS:
            out.append(finish(cat, p, s, "discovery_mix", "Discovery Mix",
                              "New to you, outside your usual", picked))

    # 6. All-Time Favourites: the listener's own most played and liked.
    if want("all_time_favourites"):
        s = scored("all_time_favourites")
        mine = usable & mask(cat, lambda i: int(cat.ids[i]) in p.liked
                             or p.plays.get(int(cat.ids[i]), {}).get("completes", 0) > 0)
        rank = np.zeros(len(cat), dtype=np.float32)
        for tid, st in p.plays.items():
            if tid in cat.pos:
                rank[cat.pos[tid]] += st["completes"] * 2 + st["plays"] - st["skips"] * 2
        for tid in p.liked:
            if tid in cat.pos:
                rank[cat.pos[tid]] += 3
        picked = select(cat, rank, mine, per_artist=3, seed=seed("fav"), jitter=0.0, lam=0.95)
        if len(picked) >= MIN_TRACKS:
            out.append(finish(cat, p, s, "all_time_favourites", "All-Time Favourites",
                              "What you come back to", picked, reason_for=lambda i: _own_reason(cat, p, i)))

    # 7. Activity Mix: for the listener's next hobby.
    if want("activity_mix") and p.hobbies:
        hobby = next_hobby(p)
        s = scored("activity_mix", mood_target=hobby["target"], mood_weight=1.6)
        cand = usable & (s.terms["recent"] < 1.0)
        picked = select(cat, s.total, cand, seed=seed("activity_mix"))
        if len(picked) >= MIN_TRACKS:
            out.append(finish(cat, p, s, "activity_mix", f"For {hobby['activity']}",
                              "Your hobby, with the music you like", picked,
                              reason_for=lambda i: {"code": "activity",
                                                    "params": {"activity": hobby["activity"]}}))

    # 8. Throwback: liked or finished, and untouched for a month.
    if want("throwback"):
        cut = utc_now() - dt.timedelta(days=THROWBACK_DAYS)

        def old(i):
            tid = int(cat.ids[i])
            st = p.plays.get(tid)
            if st is not None:
                return st["last"] is not None and st["last"] < cut and (st["completes"] > 0 or tid in p.liked)
            liked_at = p.liked.get(tid)
            return liked_at is not None and liked_at < cut
        cand = usable & mask(cat, old)
        s = scored("throwback")
        picked = select(cat, s.total + s.terms["engage"], cand, per_artist=3, seed=seed("throwback"))
        if len(picked) >= MIN_TRACKS:
            out.append(finish(cat, p, s, "throwback", "Throwback", "Songs you loved a while ago", picked,
                              reason_for=lambda i: _own_reason(cat, p, i)))

    # 9. Hidden Gems: a close match that no TuneMate listener has found yet.
    if want("hidden_gems") and (p.taste is not None or p.genres or p.styles or langs):
        s = scored("hidden_gems")
        cand = unheard & mask(cat, lambda i: p.popularity.get(int(cat.ids[i]), 0) == 0
                              and cat.artist_key[i] not in played_artists)
        picked = select(cat, s.total, cand, per_artist=1, seed=seed("hidden_gems"),
                        quotas=[(~cat.tagged, INTERNATIONAL_SHARE)])
        if len(picked) >= MIN_TRACKS:
            out.append(finish(cat, p, s, "hidden_gems", "Hidden Gems",
                              "A close match no one here has found yet", picked))

    # 10. New Music For You: added in the last month, ranked for the listener.
    if want("new_for_you"):
        s = scored("new_for_you")
        cand = unheard & (cat.created <= NEW_DAYS)
        picked = select(cat, s.total, cand, seed=seed("new_for_you"))
        if len(picked) >= MIN_TRACKS:
            out.append(finish(cat, p, s, "new_for_you", "New Music For You",
                              "Added to TuneMate this month", picked))
    return p, out


def _own_reason(cat, p, i) -> dict:
    tid = int(cat.ids[i])
    if tid in p.liked:
        return {"code": "liked", "params": {}}
    return {"code": "played", "params": {"plays": p.plays.get(tid, {}).get("plays", 0)}}


def next_hobby(p: Profile) -> dict:
    """The hobby whose start time comes next today, else the first."""
    now = p.hour * 60

    def minutes(h):
        try:
            hh, mm = (h["start"] or "").split(":")
            m = int(hh) * 60 + int(mm)
        except ValueError:
            return 10 ** 6
        return m - now if m >= now else m - now + 24 * 60
    return sorted(p.hobbies, key=minutes)[0]


# ============================================================ stored runs
ORDER = ["daily_mix", "mood_today", "regional_favourites", "language_mix", "activity_mix",
         "discovery_mix", "new_for_you", "hidden_gems", "all_time_favourites", "throwback",
         "new_on_tunemate"]


def excluded_ids(user_id: int) -> set:
    return {int(r["track_id"]) for r in db.query(
        "SELECT track_id FROM recommendation_feedback WHERE user_id = ? AND signal = 'not_interested'",
        (user_id,))}


def recommendations(user_id: int, now: dt.datetime | None = None) -> dict:
    """Today's collections: the ones stored today, plus any not built yet.
    Returns ids and reasons; the router turns ids into tracks."""
    cat = catalogue()
    _, here = local_now(user_id, now)
    today = here.date().isoformat()
    personalised, locked = lock_state(user_id)
    excluded = excluded_ids(user_id)

    stored = {}
    if personalised:
        for r in db.query("SELECT collection, track_ids, reasons, weights FROM recommendation_runs "
                          "WHERE user_id = ? AND for_date = ?", (user_id, today)):
            stored[r["collection"]] = r

    built: dict = {}
    missing = set(ORDER) - set(stored)
    if not stored or missing:
        _, cols = build_collections(user_id, now, only=None if not stored else missing)
        for c in cols:
            ids = [int(cat.ids[i]) for i in c.positions]
            entry = {"title": c.title, "subtitle": c.subtitle, "track_ids": ids,
                     "reasons": {str(t): c.reasons[t] for t in ids},
                     "factors": {str(t): c.factors.get(t, []) for t in ids}}
            built[c.key] = entry
            if personalised:
                _store_run(user_id, c.key, today, entry)
        if personalised and built:
            _trim_runs(user_id, here.date())
            if not stored:                       # the first mixes of this day
                from .notify import create as notify
                first = next(k for k in ORDER if k in built)
                notify(user_id, "mixes", "New mixes made for you",
                       f"{len(built)} mixes for today, starting with {built[first]['title']}.",
                       f"#/mix/reco:{first}", f"mixes:{today}")

    out = []
    for key in ORDER:
        if key in built:
            entry = built[key]
        elif key in stored:
            r = stored[key]
            meta = json.loads(r["weights"] or "{}")
            saved = json.loads(r["reasons"] or "{}")
            entry = {"title": meta.get("title", key), "subtitle": meta.get("subtitle", ""),
                     "track_ids": json.loads(r["track_ids"] or "[]"),
                     "reasons": {k: v.get("reason", {}) for k, v in saved.items()},
                     "factors": {k: v.get("factors", []) for k, v in saved.items()}}
        else:
            continue
        ids = [t for t in entry["track_ids"] if t not in excluded and t in cat.pos]
        if len(ids) < MIN_TRACKS:
            continue
        out.append({"key": key, "title": entry["title"], "subtitle": entry["subtitle"],
                    "track_ids": ids, "reasons": entry["reasons"], "factors": entry["factors"]})
    needs = None
    if personalised and not out:
        needs = ("Answer a few questions about your music, or play and like some songs, "
                 "to get mixes made for you.")
    return {"for_date": today, "personalised": personalised, "locked_reason": locked,
            "needs": needs, "collections": out}


def _store_run(user_id: int, key: str, day: str, entry: dict) -> None:
    reasons = {t: {"reason": entry["reasons"][t], "factors": entry["factors"].get(t, [])}
               for t in entry["reasons"]}
    meta = {"title": entry["title"], "subtitle": entry["subtitle"], "weights": weights()}
    db.execute("DELETE FROM recommendation_runs WHERE user_id = ? AND collection = ? AND for_date = ?",
               (user_id, key, day))
    db.execute("INSERT INTO recommendation_runs (user_id, collection, for_date, track_ids, reasons, "
               "weights, created_at) VALUES (?, ?, ?, ?, ?, ?, datetime('now'))",
               (user_id, key, day, json.dumps(entry["track_ids"]), json.dumps(reasons), json.dumps(meta)))


def _trim_runs(user_id: int, today: dt.date) -> None:
    cut = (today - dt.timedelta(days=KEEP_RUN_DAYS)).isoformat()
    db.execute("DELETE FROM recommendation_runs WHERE user_id = ? AND for_date < ?", (user_id, cut))


# ============================================================== feedback
def give_feedback(user_id: int, track_id: int, signal: str, undo: bool = False) -> None:
    if undo:
        db.execute("DELETE FROM recommendation_feedback WHERE user_id = ? AND track_id = ? AND signal = ?",
                   (user_id, track_id, signal))
        return
    other = "more_like_this" if signal == "not_interested" else "not_interested"
    db.execute("DELETE FROM recommendation_feedback WHERE user_id = ? AND track_id = ? AND signal = ?",
               (user_id, track_id, other))
    db.execute("INSERT OR IGNORE INTO recommendation_feedback (user_id, track_id, signal, created_at) "
               "VALUES (?, ?, ?, datetime('now'))", (user_id, track_id, signal))


def reset(user_id: int) -> dict:
    """Forget what was recommended and every "Not for me" / "More like this".
    Preferences, likes and listening history stay."""
    return {table: db.execute(f"DELETE FROM {table} WHERE user_id = ?", (user_id,))
            for table in ("recommendation_runs", "recommendation_feedback", "daily_playlists")}
