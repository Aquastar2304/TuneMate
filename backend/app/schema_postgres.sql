-- TuneMate schema, Postgres dialect.
--
-- The same tables as schema.sql, for hosts whose disk does not survive a
-- restart. The free Render tier is one: its filesystem is wiped every time
-- the service redeploys or wakes from sleep, so a SQLite file there loses
-- every account. Pointing DATABASE_URL at a hosted Postgres keeps them.
--
-- Deliberate choices, so app/db.py needs no per-dialect queries:
--   * timestamps stay TEXT in "YYYY-MM-DD HH:MM:SS" UTC, exactly the
--     string that datetime('now') produces in SQLite, so every parser and
--     every ORDER BY behaves the same on both;
--   * REAL becomes DOUBLE PRECISION, because REAL is 8 bytes in SQLite
--     but only 4 in Postgres;
--   * flags stay INTEGER 0/1, as the code already reads them.

-- ---------------------------------------------------------------- users
CREATE TABLE IF NOT EXISTS users (
    id                SERIAL PRIMARY KEY,
    email             TEXT    NOT NULL UNIQUE,
    password_hash     TEXT    NOT NULL,
    display_name      TEXT,
    timezone          TEXT    NOT NULL DEFAULT 'Asia/Kolkata',
    push_subscription TEXT,
    quiet_hours       TEXT    DEFAULT '{"start":"23:30","end":"06:00"}',
    raw_hobby_text    TEXT,
    created_at        TEXT    NOT NULL
        DEFAULT to_char(now() AT TIME ZONE 'UTC', 'YYYY-MM-DD HH24:MI:SS')
);

-- -------------------------------------------------------------- hobbies
CREATE TABLE IF NOT EXISTS hobbies (
    id               SERIAL PRIMARY KEY,
    user_id          INTEGER NOT NULL REFERENCES users(id) ON DELETE CASCADE,
    activity         TEXT    NOT NULL,
    mood             TEXT    NOT NULL,
    confidence       DOUBLE PRECISION,
    days             TEXT    NOT NULL DEFAULT '["DAILY"]',
    start_time       TEXT,
    end_time         TEXT,
    target_vector    TEXT    NOT NULL,
    notifications_on INTEGER NOT NULL DEFAULT 1,
    user_confirmed   INTEGER NOT NULL DEFAULT 0,
    source_sentence  TEXT,
    created_at       TEXT    NOT NULL
        DEFAULT to_char(now() AT TIME ZONE 'UTC', 'YYYY-MM-DD HH24:MI:SS')
);
CREATE INDEX IF NOT EXISTS idx_hobbies_user ON hobbies(user_id);

-- --------------------------------------------------------------- tracks
CREATE TABLE IF NOT EXISTS tracks (
    id               SERIAL PRIMARY KEY,
    source           TEXT    NOT NULL DEFAULT 'kaggle',
    source_id        TEXT,
    title            TEXT    NOT NULL,
    artist           TEXT    NOT NULL,
    genre            TEXT,
    duration_ms      INTEGER,
    tempo_n          DOUBLE PRECISION NOT NULL,
    energy           DOUBLE PRECISION NOT NULL,
    valence          DOUBLE PRECISION NOT NULL,
    danceability     DOUBLE PRECISION NOT NULL,
    acousticness     DOUBLE PRECISION NOT NULL,
    instrumentalness DOUBLE PRECISION NOT NULL,
    audio_url        TEXT,
    cover_url        TEXT,
    created_at       TEXT    NOT NULL
        DEFAULT to_char(now() AT TIME ZONE 'UTC', 'YYYY-MM-DD HH24:MI:SS'),
    UNIQUE (source, source_id)
);
CREATE INDEX IF NOT EXISTS idx_tracks_artist ON tracks(artist);
CREATE INDEX IF NOT EXISTS idx_tracks_genre  ON tracks(genre);

-- ------------------------------------------------------------ playlists
CREATE TABLE IF NOT EXISTS playlists (
    id           SERIAL PRIMARY KEY,
    user_id      INTEGER NOT NULL REFERENCES users(id)   ON DELETE CASCADE,
    hobby_id     INTEGER NOT NULL REFERENCES hobbies(id) ON DELETE CASCADE,
    name         TEXT    NOT NULL,
    track_ids    TEXT    NOT NULL DEFAULT '[]',
    generated_at TEXT    NOT NULL
        DEFAULT to_char(now() AT TIME ZONE 'UTC', 'YYYY-MM-DD HH24:MI:SS')
);
CREATE INDEX IF NOT EXISTS idx_playlists_user  ON playlists(user_id);
CREATE INDEX IF NOT EXISTS idx_playlists_hobby ON playlists(hobby_id);

-- ------------------------------------------------------------- feedback
CREATE TABLE IF NOT EXISTS feedback (
    id          SERIAL PRIMARY KEY,
    user_id     INTEGER NOT NULL REFERENCES users(id) ON DELETE CASCADE,
    hobby_id    INTEGER REFERENCES hobbies(id) ON DELETE SET NULL,
    track_id    INTEGER REFERENCES tracks(id)  ON DELETE SET NULL,
    event       TEXT    NOT NULL
                CHECK (event IN ('like','dislike','skip','complete')),
    position_ms INTEGER,
    created_at  TEXT    NOT NULL
        DEFAULT to_char(now() AT TIME ZONE 'UTC', 'YYYY-MM-DD HH24:MI:SS')
);
CREATE INDEX IF NOT EXISTS idx_feedback_user_time
    ON feedback(user_id, created_at);

-- ----------------------------------------------------- notification_log
CREATE TABLE IF NOT EXISTS notification_log (
    id                 SERIAL PRIMARY KEY,
    user_id            INTEGER NOT NULL REFERENCES users(id) ON DELETE CASCADE,
    hobby_id           INTEGER REFERENCES hobbies(id) ON DELETE SET NULL,
    sent_at            TEXT    NOT NULL
        DEFAULT to_char(now() AT TIME ZONE 'UTC', 'YYYY-MM-DD HH24:MI:SS'),
    status             TEXT    NOT NULL
                       CHECK (status IN ('sent','suppressed','failed')),
    suppression_reason TEXT,
    response           TEXT
                       CHECK (response IN ('accepted','dismissed','ignored'))
);
CREATE INDEX IF NOT EXISTS idx_notiflog_user ON notification_log(user_id);

-- -------------------------------------------------------- mood_profiles
CREATE TABLE IF NOT EXISTS mood_profiles (
    mood             TEXT PRIMARY KEY,
    tempo_n          DOUBLE PRECISION NOT NULL,
    energy           DOUBLE PRECISION NOT NULL,
    valence          DOUBLE PRECISION NOT NULL,
    danceability     DOUBLE PRECISION NOT NULL,
    acousticness     DOUBLE PRECISION NOT NULL,
    instrumentalness DOUBLE PRECISION NOT NULL
);

INSERT INTO mood_profiles VALUES
    ('energetic',     0.60, 0.85, 0.70, 0.75, 0.10, 0.10),
    ('focus',         0.35, 0.30, 0.45, 0.30, 0.50, 0.85),
    ('calm',          0.30, 0.25, 0.45, 0.30, 0.70, 0.40),
    ('calm-creative', 0.38, 0.35, 0.55, 0.35, 0.60, 0.60),
    ('uplifting',     0.50, 0.70, 0.85, 0.70, 0.20, 0.10),
    ('melancholic',   0.32, 0.30, 0.18, 0.30, 0.55, 0.25),
    ('neutral',       0.45, 0.50, 0.50, 0.50, 0.40, 0.30)
ON CONFLICT (mood) DO UPDATE SET
    tempo_n = EXCLUDED.tempo_n, energy = EXCLUDED.energy,
    valence = EXCLUDED.valence, danceability = EXCLUDED.danceability,
    acousticness = EXCLUDED.acousticness,
    instrumentalness = EXCLUDED.instrumentalness;

-- ---------------------------------------------------------- liked songs
CREATE TABLE IF NOT EXISTS liked_songs (
    user_id    INTEGER NOT NULL REFERENCES users(id)  ON DELETE CASCADE,
    track_id   INTEGER NOT NULL REFERENCES tracks(id) ON DELETE CASCADE,
    created_at TEXT    NOT NULL
        DEFAULT to_char(now() AT TIME ZONE 'UTC', 'YYYY-MM-DD HH24:MI:SS'),
    PRIMARY KEY (user_id, track_id)
);
CREATE INDEX IF NOT EXISTS idx_liked_user_time
    ON liked_songs(user_id, created_at DESC);

-- ------------------------------------------------------- user playlists
CREATE TABLE IF NOT EXISTS user_playlists (
    id          SERIAL PRIMARY KEY,
    user_id     INTEGER NOT NULL REFERENCES users(id) ON DELETE CASCADE,
    name        TEXT    NOT NULL,
    description TEXT,
    cover_url   TEXT,
    created_at  TEXT    NOT NULL
        DEFAULT to_char(now() AT TIME ZONE 'UTC', 'YYYY-MM-DD HH24:MI:SS'),
    updated_at  TEXT    NOT NULL
        DEFAULT to_char(now() AT TIME ZONE 'UTC', 'YYYY-MM-DD HH24:MI:SS')
);
CREATE INDEX IF NOT EXISTS idx_user_playlists_user
    ON user_playlists(user_id, updated_at DESC);

CREATE TABLE IF NOT EXISTS user_playlist_tracks (
    playlist_id INTEGER NOT NULL
                REFERENCES user_playlists(id) ON DELETE CASCADE,
    track_id    INTEGER NOT NULL REFERENCES tracks(id) ON DELETE CASCADE,
    position    INTEGER NOT NULL,
    added_at    TEXT    NOT NULL
        DEFAULT to_char(now() AT TIME ZONE 'UTC', 'YYYY-MM-DD HH24:MI:SS'),
    PRIMARY KEY (playlist_id, track_id)
);
CREATE INDEX IF NOT EXISTS idx_uptracks_order
    ON user_playlist_tracks(playlist_id, position);

-- ------------------------------------------------------ recently played
CREATE TABLE IF NOT EXISTS recently_played (
    id        SERIAL PRIMARY KEY,
    user_id   INTEGER NOT NULL REFERENCES users(id)  ON DELETE CASCADE,
    track_id  INTEGER NOT NULL REFERENCES tracks(id) ON DELETE CASCADE,
    played_at TEXT    NOT NULL
        DEFAULT to_char(now() AT TIME ZONE 'UTC', 'YYYY-MM-DD HH24:MI:SS')
);
CREATE INDEX IF NOT EXISTS idx_recent_user_time
    ON recently_played(user_id, played_at DESC);

-- ------------------------------------------------------ shared playlists
CREATE TABLE IF NOT EXISTS playlist_shares (
    token       TEXT    PRIMARY KEY,
    playlist_id INTEGER NOT NULL UNIQUE
                REFERENCES user_playlists(id) ON DELETE CASCADE,
    created_at  TEXT    NOT NULL
        DEFAULT to_char(now() AT TIME ZONE 'UTC', 'YYYY-MM-DD HH24:MI:SS')
);

-- ------------------------------------------------------ pending sign-ups
-- An account waiting for its email to be confirmed. Holds the bcrypt
-- password hash and an HMAC of the 6-digit code, never the code itself.
-- Times are Unix seconds. The row becomes a users row once the code is
-- right, and is deleted after too many wrong tries.
CREATE TABLE IF NOT EXISTS pending_signups (
    email         TEXT             PRIMARY KEY,
    display_name  TEXT             NOT NULL,
    timezone      TEXT             NOT NULL,
    password_hash TEXT             NOT NULL,
    code_hash     TEXT             NOT NULL,
    expires_at    DOUBLE PRECISION NOT NULL,
    sent_at       DOUBLE PRECISION NOT NULL,
    attempts      INTEGER          NOT NULL DEFAULT 0
);

-- ------------------------------------------------------ phones and codes
-- A verified phone number per account (E.164, e.g. +919876543210), which
-- lets the listener sign in with a code by text or call. Its own table so
-- CREATE TABLE IF NOT EXISTS reaches databases that already exist.
CREATE TABLE IF NOT EXISTS user_phones (
    user_id     INTEGER PRIMARY KEY REFERENCES users(id) ON DELETE CASCADE,
    phone       TEXT    NOT NULL UNIQUE,
    verified_at TEXT    NOT NULL
        DEFAULT to_char(now() AT TIME ZONE 'UTC', 'YYYY-MM-DD HH24:MI:SS')
);

-- Sign-in codes in flight, one row per purpose and destination, e.g.
-- "login:email:a@b.com", "login:phone:+91...", "link:7:+91...". Email codes
-- are ours (HMAC-hashed); phone codes live at Twilio, so code_hash is NULL
-- and the row only binds the code to an account and paces resends.
-- Times are Unix seconds.
CREATE TABLE IF NOT EXISTS login_codes (
    key        TEXT             PRIMARY KEY,
    user_id    INTEGER          NOT NULL REFERENCES users(id) ON DELETE CASCADE,
    code_hash  TEXT,
    expires_at DOUBLE PRECISION NOT NULL,
    sent_at    DOUBLE PRECISION NOT NULL,
    attempts   INTEGER          NOT NULL DEFAULT 0
);

-- ------------------------------------------------------ profile pictures
-- One picture per account, stored as a small square JPEG data URL (the
-- client crops and shrinks it to 256 px before upload). In the database,
-- not on disk, because the host's disk is wiped on every restart.
CREATE TABLE IF NOT EXISTS user_avatars (
    user_id    INTEGER PRIMARY KEY REFERENCES users(id) ON DELETE CASCADE,
    image      TEXT    NOT NULL,
    updated_at TEXT    NOT NULL
        DEFAULT to_char(now() AT TIME ZONE 'UTC', 'YYYY-MM-DD HH24:MI:SS')
);

-- ==================================================================
-- TuneMate 2.0, phase 1: preferences and listening history
-- (same shape as schema.sql; see the comments there)
-- ==================================================================
CREATE TABLE IF NOT EXISTS user_preferences (
    user_id                 INTEGER PRIMARY KEY REFERENCES users(id) ON DELETE CASCADE,
    age_group               TEXT,
    country                 TEXT,
    region_code             TEXT,
    city                    TEXT,
    languages               TEXT    NOT NULL DEFAULT '[]',
    genres                  TEXT    NOT NULL DEFAULT '[]',
    artists                 TEXT    NOT NULL DEFAULT '[]',
    regional_styles         TEXT    NOT NULL DEFAULT '[]',
    listening_times         TEXT    NOT NULL DEFAULT '[]',
    listening_contexts      TEXT    NOT NULL DEFAULT '[]',
    personalisation_on      INTEGER NOT NULL DEFAULT 1,
    onboarding_step         INTEGER NOT NULL DEFAULT 0,
    onboarding_completed_at TEXT,
    updated_at              TEXT    NOT NULL
        DEFAULT to_char(now() AT TIME ZONE 'UTC', 'YYYY-MM-DD HH24:MI:SS')
);

CREATE TABLE IF NOT EXISTS listening_events (
    id         SERIAL PRIMARY KEY,
    user_id    INTEGER NOT NULL REFERENCES users(id)  ON DELETE CASCADE,
    track_id   INTEGER NOT NULL REFERENCES tracks(id) ON DELETE CASCADE,
    client_id  TEXT    NOT NULL,
    started_at TEXT    NOT NULL,
    seconds    INTEGER NOT NULL DEFAULT 0,
    outcome    TEXT    NOT NULL CHECK (outcome IN ('complete','skip','partial','stopped')),
    context    TEXT,
    local_hour INTEGER,
    offline    INTEGER NOT NULL DEFAULT 0,
    UNIQUE (user_id, client_id)
);
CREATE INDEX IF NOT EXISTS idx_listen_user_time
    ON listening_events(user_id, started_at DESC);
CREATE INDEX IF NOT EXISTS idx_listen_user_track
    ON listening_events(user_id, track_id);

-- TuneMate 2.0, regional music (same shape as schema.sql)
CREATE TABLE IF NOT EXISTS track_tags (
    track_id INTEGER NOT NULL REFERENCES tracks(id) ON DELETE CASCADE,
    kind     TEXT    NOT NULL CHECK (kind IN ('language','region','style')),
    value    TEXT    NOT NULL,
    evidence TEXT,
    PRIMARY KEY (track_id, kind, value)
);
CREATE INDEX IF NOT EXISTS idx_track_tags_lookup ON track_tags(kind, value);

CREATE TABLE IF NOT EXISTS track_licenses (
    track_id        INTEGER PRIMARY KEY REFERENCES tracks(id) ON DELETE CASCADE,
    license         TEXT,
    license_url     TEXT,
    attribution_url TEXT    NOT NULL,
    credit          TEXT,
    downloadable    INTEGER NOT NULL DEFAULT 0
);

-- ==================================================================
-- TuneMate 2.0, Phases 4 and 5: recommendations and daily playlists
-- ==================================================================

-- What "Made Just For You" showed, per collection: for "don't repeat
-- yesterday", for "Why this song?", and for evaluation. Trimmed to the
-- last 14 days per listener. Reset and Clear history delete these rows.
CREATE TABLE IF NOT EXISTS recommendation_runs (
    id          SERIAL PRIMARY KEY,
    user_id     INTEGER NOT NULL REFERENCES users(id) ON DELETE CASCADE,
    collection  TEXT    NOT NULL,              -- 'daily_mix', 'discovery_mix', ...
    for_date    TEXT    NOT NULL,              -- listener-local 'YYYY-MM-DD'
    track_ids   TEXT    NOT NULL,              -- JSON array, ranked
    reasons     TEXT    NOT NULL DEFAULT '{}', -- JSON {track_id: {code, params}}
    weights     TEXT    NOT NULL DEFAULT '{}', -- JSON snapshot of the weights used
    created_at  TEXT    NOT NULL DEFAULT (to_char(now() AT TIME ZONE 'UTC', 'YYYY-MM-DD HH24:MI:SS'))
);
CREATE INDEX IF NOT EXISTS idx_recruns_user
    ON recommendation_runs(user_id, collection, for_date);

-- "Not for me" (never recommend this again) and "More like this".
CREATE TABLE IF NOT EXISTS recommendation_feedback (
    user_id    INTEGER NOT NULL REFERENCES users(id)  ON DELETE CASCADE,
    track_id   INTEGER NOT NULL REFERENCES tracks(id) ON DELETE CASCADE,
    signal     TEXT    NOT NULL CHECK (signal IN ('not_interested','more_like_this')),
    created_at TEXT    NOT NULL DEFAULT (to_char(now() AT TIME ZONE 'UTC', 'YYYY-MM-DD HH24:MI:SS')),
    PRIMARY KEY (user_id, track_id, signal)
);

-- Daily playlists: made once per listener-local day, on first open, and
-- kept for that day so they don't change under the listener.
CREATE TABLE IF NOT EXISTS daily_playlists (
    user_id    INTEGER NOT NULL REFERENCES users(id) ON DELETE CASCADE,
    kind       TEXT    NOT NULL,               -- 'morning_energy', 'deep_focus', ...
    for_date   TEXT    NOT NULL,               -- listener-local 'YYYY-MM-DD'
    track_ids  TEXT    NOT NULL,
    reasons    TEXT    NOT NULL DEFAULT '{}',
    PRIMARY KEY (user_id, kind, for_date)
);

-- ------------------------------------------------------ notifications
-- The in-app notification list: one row per thing worth telling the
-- listener (mixes ready, a reminder sent, a monthly recap, account changes).
-- dedupe_key stops the same event being listed twice. read_at is NULL
-- until the listener has seen it.
CREATE TABLE IF NOT EXISTS notifications (
    id          SERIAL PRIMARY KEY,
    user_id     INTEGER NOT NULL REFERENCES users(id) ON DELETE CASCADE,
    kind        TEXT    NOT NULL,              -- 'mixes', 'daily', 'reminder', 'recap', 'account', 'playlist'
    title       TEXT    NOT NULL,
    body        TEXT,
    link        TEXT,                          -- an app route, '#/mix/reco:daily_mix'
    dedupe_key  TEXT    NOT NULL,
    created_at  TEXT    NOT NULL DEFAULT (to_char(now() AT TIME ZONE 'UTC', 'YYYY-MM-DD HH24:MI:SS')),
    read_at     TEXT,
    UNIQUE (user_id, dedupe_key)
);
CREATE INDEX IF NOT EXISTS idx_notifications_user ON notifications(user_id, created_at DESC);

-- ------------------------------------------------------- recordings
-- Songs the listener recorded with the microphone (the Record tab). Private
-- to their owner; played through short-lived signed links. The audio is
-- kept apart from the metadata, split into chunks of at most 256 KB, so no
-- single row is large and a seek only reads the chunks it needs.
CREATE TABLE IF NOT EXISTS recordings (
    id           SERIAL PRIMARY KEY,
    user_id      INTEGER NOT NULL REFERENCES users(id) ON DELETE CASCADE,
    title        TEXT    NOT NULL,
    duration_ms  INTEGER NOT NULL,
    recorded_at  TEXT    NOT NULL,
    preferred    TEXT    NOT NULL DEFAULT 'cleaned',
    processing   TEXT    NOT NULL DEFAULT '{}',
    peaks        TEXT    NOT NULL DEFAULT '[]',
    created_at   TEXT    NOT NULL DEFAULT (to_char(now() AT TIME ZONE 'UTC', 'YYYY-MM-DD HH24:MI:SS'))
);
CREATE INDEX IF NOT EXISTS idx_recordings_user ON recordings(user_id, created_at DESC);

CREATE TABLE IF NOT EXISTS recording_files (
    id            SERIAL PRIMARY KEY,
    recording_id  INTEGER NOT NULL REFERENCES recordings(id) ON DELETE CASCADE,
    version       TEXT    NOT NULL,
    mime          TEXT    NOT NULL,
    size          INTEGER NOT NULL,
    chunk_size    INTEGER NOT NULL,
    created_at    TEXT    NOT NULL DEFAULT (to_char(now() AT TIME ZONE 'UTC', 'YYYY-MM-DD HH24:MI:SS')),
    UNIQUE (recording_id, version)
);

CREATE TABLE IF NOT EXISTS recording_chunks (
    file_id  INTEGER NOT NULL REFERENCES recording_files(id) ON DELETE CASCADE,
    seq      INTEGER NOT NULL,
    data     BYTEA   NOT NULL,
    PRIMARY KEY (file_id, seq)
);
