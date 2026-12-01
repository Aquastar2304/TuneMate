# Proposed database changes (not applied; Phase 0)

## Migration approach (backward-compatible, matches the project's convention)
- **Only additions.** No existing table, column or row is dropped or rewritten.
- **New tables use `CREATE TABLE IF NOT EXISTS`** in `schema.sql` and `schema_postgres.sql`. This is the existing mechanism, and it reaches already-deployed databases on boot.
- **The one existing table that needs new data is `tracks`:**
  - It needs downloadability and licence information.
  - That goes in a **side table** (`track_licenses`), not new columns. This follows the precedent set in `schema.sql` for `playlist_shares` and `user_avatars`, because `ALTER TABLE` doesn't reach existing databases under the current mechanism.
- **Every user-owned table:**
  - `user_id … REFERENCES users(id) ON DELETE CASCADE`;
  - an index leading with `user_id`;
  - every query filters on the JWT user. Isolation tests are added for each table.
- **Tested on both engines:** each phase runs the suite on SQLite and once against throwaway Postgres (`TUNEMATE_TEST_POSTGRES_URL`, as documented in `deployment.md`).

## New tables

```sql
-- Phase 1: preferences (one row per user; lists as JSON text, like hobbies.days)
CREATE TABLE IF NOT EXISTS user_preferences (
    user_id              INTEGER PRIMARY KEY REFERENCES users(id) ON DELETE CASCADE,
    age_group            TEXT CHECK (age_group IN ('under_18','18_24','25_34','35_44','45_54','55_plus')),
    country              TEXT,               -- ISO 3166-1 alpha-2, e.g. 'IN'
    region_code          TEXT,               -- ISO 3166-2, e.g. 'IN-KA'
    city                 TEXT,
    languages            TEXT NOT NULL DEFAULT '[]',   -- ISO 639 codes, ordered by preference
    genres               TEXT NOT NULL DEFAULT '[]',
    artists              TEXT NOT NULL DEFAULT '[]',   -- free text names (optional)
    regional_styles      TEXT NOT NULL DEFAULT '[]',   -- folk, classical, devotional, ...
    preferred_regions    TEXT NOT NULL DEFAULT '[]',   -- ISO 3166-2 codes beyond home
    listening_times      TEXT NOT NULL DEFAULT '[]',   -- morning|afternoon|evening|late_night
    listening_contexts   TEXT NOT NULL DEFAULT '[]',   -- study|workout|relax|travel
    personalisation_on   INTEGER NOT NULL DEFAULT 1,
    onboarding_step      INTEGER NOT NULL DEFAULT 0,   -- resume point
    onboarding_completed_at TEXT,
    updated_at           TEXT NOT NULL DEFAULT (datetime('now'))
);
-- One row per user, so JSON lists avoid four join tables with no query benefit.
-- Matching happens in Python against the in-memory catalogue, not in SQL.

-- Phase 1: what was actually listened to (fixes fault F2)
CREATE TABLE IF NOT EXISTS listening_events (
    id            INTEGER PRIMARY KEY AUTOINCREMENT,
    user_id       INTEGER NOT NULL REFERENCES users(id)  ON DELETE CASCADE,
    track_id      INTEGER NOT NULL REFERENCES tracks(id) ON DELETE CASCADE,
    started_at    TEXT    NOT NULL,          -- UTC ISO 8601, client start time (server-clamped)
    seconds       INTEGER NOT NULL DEFAULT 0, -- seconds actually heard
    outcome       TEXT    NOT NULL CHECK (outcome IN ('complete','skip','stopped','partial')),
    context       TEXT,                      -- 'hobby:12' | 'daily:morning' | 'regional:IN-KA' | 'search' ...
    local_hour    INTEGER,                   -- 0-23 in the user's timezone, for "most active time"
    offline       INTEGER NOT NULL DEFAULT 0
);
CREATE INDEX IF NOT EXISTS idx_listen_user_time  ON listening_events(user_id, started_at DESC);
CREATE INDEX IF NOT EXISTS idx_listen_user_track ON listening_events(user_id, track_id);
-- recently_played stays (Home "Continue listening" uses it); events are the analytics source.

-- Phase 2: regional / language / style metadata, many-to-many with evidence
CREATE TABLE IF NOT EXISTS track_tags (
    track_id   INTEGER NOT NULL REFERENCES tracks(id) ON DELETE CASCADE,
    kind       TEXT    NOT NULL CHECK (kind IN ('language','country','region','style','culture','subgenre')),
    value      TEXT    NOT NULL,             -- 'kn', 'IN', 'IN-KA', 'folk', 'janapada', ...
    evidence   TEXT    NOT NULL CHECK (evidence IN ('artist_profile','track_text','manual')),
    confidence REAL    NOT NULL DEFAULT 1.0,
    reviewed_by TEXT,                        -- who approved it (curation)
    PRIMARY KEY (track_id, kind, value)
);
CREATE INDEX IF NOT EXISTS idx_tags_lookup ON track_tags(kind, value);

-- Phase 2 (+ offline phase): source attribution, licence, downloadability
CREATE TABLE IF NOT EXISTS track_licenses (
    track_id        INTEGER PRIMARY KEY REFERENCES tracks(id) ON DELETE CASCADE,
    license         TEXT,                    -- e.g. 'CC BY-NC-SA 3.0', 'Audius (artist terms)'
    license_url     TEXT,
    attribution_url TEXT NOT NULL,           -- the track page on Jamendo/Audius
    downloadable    INTEGER NOT NULL DEFAULT 0,
    checked_at      TEXT NOT NULL DEFAULT (datetime('now'))
);

-- Phase 4: what was recommended, and why (explanations, no-repeat, evaluation)
CREATE TABLE IF NOT EXISTS recommendation_runs (
    id          INTEGER PRIMARY KEY AUTOINCREMENT,
    user_id     INTEGER NOT NULL REFERENCES users(id) ON DELETE CASCADE,
    collection  TEXT    NOT NULL,            -- 'daily_mix', 'regional_favourites', ...
    track_ids   TEXT    NOT NULL,            -- JSON array, ranked
    reasons     TEXT    NOT NULL,            -- JSON {track_id: {code, params}}
    weights     TEXT    NOT NULL,            -- JSON snapshot of the weights used
    created_at  TEXT    NOT NULL DEFAULT (datetime('now'))
);
CREATE INDEX IF NOT EXISTS idx_recruns_user ON recommendation_runs(user_id, collection, created_at DESC);

-- Phase 4: explicit "not for me" / hide (feeds exclusions)
CREATE TABLE IF NOT EXISTS recommendation_feedback (
    user_id    INTEGER NOT NULL REFERENCES users(id)  ON DELETE CASCADE,
    track_id   INTEGER NOT NULL REFERENCES tracks(id) ON DELETE CASCADE,
    signal     TEXT    NOT NULL CHECK (signal IN ('hide','not_interested','more_like_this')),
    created_at TEXT    NOT NULL DEFAULT (datetime('now')),
    PRIMARY KEY (user_id, track_id, signal)
);

-- Phase 5: daily playlists (stable per day, refreshed lazily)
CREATE TABLE IF NOT EXISTS daily_playlists (
    user_id    INTEGER NOT NULL REFERENCES users(id) ON DELETE CASCADE,
    kind       TEXT    NOT NULL,             -- 'morning_energy', 'deep_focus', ...
    for_date   TEXT    NOT NULL,             -- user-local date 'YYYY-MM-DD'
    track_ids  TEXT    NOT NULL,
    reasons    TEXT    NOT NULL DEFAULT '{}',
    PRIMARY KEY (user_id, kind, for_date)
);
```

## Deliberately not added
- **Separate "user language" and "user region" tables:** the preference lists fit in `user_preferences` (one row per user). Normalising them adds joins for no query that needs them.
- **A per-user insights table:** insights are computed from `listening_events` with indexed range queries. A cache is added only if it measures slow.
- **Changes to `feedback`:** it stays for the hobby target-vector rule. New skip and complete signals go to `listening_events`, and a skip within 15 s also calls the existing feedback rule, so hobby playlists improve too.

## Privacy operations
| Action | Effect |
|---|---|
| Clear listening history | `DELETE FROM listening_events, recently_played, recommendation_runs WHERE user_id = ?` |
| Reset recommendations | Deletes `recommendation_runs`, `recommendation_feedback`, `daily_playlists`; preferences kept |
| Personalisation off | `personalisation_on = 0`: recommendations use only catalogue-wide signals, and no new events are recorded |
| Account deletion | Already cascades through every table above |

## Production data safety
- No backfill rewrites existing rows.
- The regional curation inserts **new** tracks and tags only, through a reviewed CSV, run once against production after you approve it.
