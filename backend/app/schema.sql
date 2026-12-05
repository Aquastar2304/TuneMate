-- TuneMate SQLite schema (tiers 1-2).
-- Mirrors the MongoDB collections in section 7 of the documentation.
-- Array fields are stored as JSON text; see app/db.py for the helpers.

PRAGMA foreign_keys = ON;

-- ---------------------------------------------------------------- users
CREATE TABLE IF NOT EXISTS users (
    id                INTEGER PRIMARY KEY AUTOINCREMENT,
    email             TEXT    NOT NULL UNIQUE,
    password_hash     TEXT    NOT NULL,              -- bcrypt, cost 12
    display_name      TEXT,
    timezone          TEXT    NOT NULL DEFAULT 'Asia/Kolkata',  -- IANA name
    push_subscription TEXT,                          -- JSON object
    quiet_hours       TEXT    DEFAULT '{"start":"23:30","end":"06:00"}',  -- JSON
    raw_hobby_text    TEXT,                          -- original paragraph
    created_at        TEXT    NOT NULL DEFAULT (datetime('now'))
);

-- -------------------------------------------------------------- hobbies
CREATE TABLE IF NOT EXISTS hobbies (
    id               INTEGER PRIMARY KEY AUTOINCREMENT,
    user_id          INTEGER NOT NULL REFERENCES users(id) ON DELETE CASCADE,
    activity         TEXT    NOT NULL,               -- extracted span
    mood             TEXT    NOT NULL,               -- one of the 7 mood labels
    confidence       REAL,                           -- cosine score from stage 4
    days             TEXT    NOT NULL DEFAULT '["DAILY"]',  -- JSON array
    start_time       TEXT,                           -- "06:00" local wall clock
    end_time         TEXT,                           -- "07:00"
    target_vector    TEXT    NOT NULL,               -- JSON array of 6 floats
    notifications_on INTEGER NOT NULL DEFAULT 1,
    user_confirmed   INTEGER NOT NULL DEFAULT 0,
    source_sentence  TEXT,                           -- for error analysis
    created_at       TEXT    NOT NULL DEFAULT (datetime('now'))
);
CREATE INDEX IF NOT EXISTS idx_hobbies_user ON hobbies(user_id);

-- --------------------------------------------------------------- tracks
-- The six features are stored as individual REAL columns (0-1 scale) so the
-- recommender can read them straight into a NumPy (N, 6) matrix.
-- Vector order: [tempo_n, energy, valence, danceability, acousticness,
--                instrumentalness]
CREATE TABLE IF NOT EXISTS tracks (
    id               INTEGER PRIMARY KEY AUTOINCREMENT,
    source           TEXT    NOT NULL DEFAULT 'kaggle',  -- kaggle | jamendo | fma
    source_id        TEXT,                               -- id in the source catalogue
    title            TEXT    NOT NULL,
    artist           TEXT    NOT NULL,
    genre            TEXT,
    duration_ms      INTEGER,
    tempo_n          REAL    NOT NULL,   -- bpm / 250, clamped to 0-1
    energy           REAL    NOT NULL,
    valence          REAL    NOT NULL,
    danceability     REAL    NOT NULL,
    acousticness     REAL    NOT NULL,
    instrumentalness REAL    NOT NULL,
    audio_url        TEXT,                               -- filled in phase 6/7
    cover_url        TEXT,
    created_at       TEXT    NOT NULL DEFAULT (datetime('now')),
    UNIQUE (source, source_id)
);
CREATE INDEX IF NOT EXISTS idx_tracks_artist ON tracks(artist);
CREATE INDEX IF NOT EXISTS idx_tracks_genre  ON tracks(genre);

-- ------------------------------------------------------------ playlists
CREATE TABLE IF NOT EXISTS playlists (
    id           INTEGER PRIMARY KEY AUTOINCREMENT,
    user_id      INTEGER NOT NULL REFERENCES users(id) ON DELETE CASCADE,
    hobby_id     INTEGER NOT NULL REFERENCES hobbies(id) ON DELETE CASCADE,
    name         TEXT    NOT NULL,                   -- e.g. "High Energy Run"
    track_ids    TEXT    NOT NULL DEFAULT '[]',      -- JSON array of track ids
    generated_at TEXT    NOT NULL DEFAULT (datetime('now'))
);
CREATE INDEX IF NOT EXISTS idx_playlists_user  ON playlists(user_id);
CREATE INDEX IF NOT EXISTS idx_playlists_hobby ON playlists(hobby_id);

-- ------------------------------------------------------------- feedback
CREATE TABLE IF NOT EXISTS feedback (
    id          INTEGER PRIMARY KEY AUTOINCREMENT,
    user_id     INTEGER NOT NULL REFERENCES users(id) ON DELETE CASCADE,
    hobby_id    INTEGER REFERENCES hobbies(id) ON DELETE SET NULL,
    track_id    INTEGER REFERENCES tracks(id)  ON DELETE SET NULL,
    event       TEXT    NOT NULL CHECK (event IN ('like','dislike','skip','complete')),
    position_ms INTEGER,
    created_at  TEXT    NOT NULL DEFAULT (datetime('now'))
);
CREATE INDEX IF NOT EXISTS idx_feedback_user_time ON feedback(user_id, created_at);

-- ----------------------------------------------------- notification_log
-- Built from day one: the `response` column is the notification acceptance
-- rate, the headline metric of the evaluation chapter (section 13).
CREATE TABLE IF NOT EXISTS notification_log (
    id                INTEGER PRIMARY KEY AUTOINCREMENT,
    user_id           INTEGER NOT NULL REFERENCES users(id) ON DELETE CASCADE,
    hobby_id          INTEGER REFERENCES hobbies(id) ON DELETE SET NULL,
    sent_at           TEXT    NOT NULL DEFAULT (datetime('now')),
    status            TEXT    NOT NULL CHECK (status IN ('sent','suppressed','failed')),
    suppression_reason TEXT,                         -- NULL unless suppressed
    response          TEXT    CHECK (response IN ('accepted','dismissed','ignored'))
);
CREATE INDEX IF NOT EXISTS idx_notiflog_user ON notification_log(user_id);

-- -------------------------------------------------------- mood_profiles
-- Seed target vectors from section 5. Feedback shifts per-hobby copies of
-- these, never these rows themselves.
CREATE TABLE IF NOT EXISTS mood_profiles (
    mood             TEXT PRIMARY KEY,
    tempo_n          REAL NOT NULL,
    energy           REAL NOT NULL,
    valence          REAL NOT NULL,
    danceability     REAL NOT NULL,
    acousticness     REAL NOT NULL,
    instrumentalness REAL NOT NULL
);

INSERT OR REPLACE INTO mood_profiles VALUES
    ('energetic',     0.60, 0.85, 0.70, 0.75, 0.10, 0.10),
    ('focus',         0.35, 0.30, 0.45, 0.30, 0.50, 0.85),
    ('calm',          0.30, 0.25, 0.45, 0.30, 0.70, 0.40),
    ('calm-creative', 0.38, 0.35, 0.55, 0.35, 0.60, 0.60),
    ('uplifting',     0.50, 0.70, 0.85, 0.70, 0.20, 0.10),
    ('melancholic',   0.32, 0.30, 0.18, 0.30, 0.55, 0.25),
    ('neutral',       0.45, 0.50, 0.50, 0.50, 0.40, 0.30);

-- ====================================================================
-- Library: what the listener keeps, as opposed to what the system
-- generates for them.
--
-- The `playlists` table above belongs to the hobby pipeline: every row
-- there has a hobby_id and is rebuilt whenever recommendations are
-- regenerated. Hand-made playlists must survive that, and must exist
-- without a hobby at all, so they live in their own tables rather than
-- relaxing the NOT NULL on playlists.hobby_id.
-- ====================================================================

-- ---------------------------------------------------------- liked songs
CREATE TABLE IF NOT EXISTS liked_songs (
    user_id    INTEGER NOT NULL REFERENCES users(id)  ON DELETE CASCADE,
    track_id   INTEGER NOT NULL REFERENCES tracks(id) ON DELETE CASCADE,
    created_at TEXT    NOT NULL DEFAULT (datetime('now')),
    -- One row per (listener, track): liking twice is not an error, it is
    -- the same fact stated again.
    PRIMARY KEY (user_id, track_id)
);
CREATE INDEX IF NOT EXISTS idx_liked_user_time
    ON liked_songs(user_id, created_at DESC);

-- ------------------------------------------------------- user playlists
CREATE TABLE IF NOT EXISTS user_playlists (
    id          INTEGER PRIMARY KEY AUTOINCREMENT,
    user_id     INTEGER NOT NULL REFERENCES users(id) ON DELETE CASCADE,
    name        TEXT    NOT NULL,
    description TEXT,
    cover_url   TEXT,                     -- borrowed from the first track
    created_at  TEXT    NOT NULL DEFAULT (datetime('now')),
    updated_at  TEXT    NOT NULL DEFAULT (datetime('now'))
);
CREATE INDEX IF NOT EXISTS idx_user_playlists_user
    ON user_playlists(user_id, updated_at DESC);

CREATE TABLE IF NOT EXISTS user_playlist_tracks (
    playlist_id INTEGER NOT NULL
                REFERENCES user_playlists(id) ON DELETE CASCADE,
    track_id    INTEGER NOT NULL REFERENCES tracks(id) ON DELETE CASCADE,
    position    INTEGER NOT NULL,         -- 0-based, for reordering
    added_at    TEXT    NOT NULL DEFAULT (datetime('now')),
    -- A track appears at most once in a given playlist, but the same
    -- track may sit in any number of different playlists.
    PRIMARY KEY (playlist_id, track_id)
);
CREATE INDEX IF NOT EXISTS idx_uptracks_order
    ON user_playlist_tracks(playlist_id, position);

-- ------------------------------------------------------ recently played
-- Append-only: one row per play, so "recently played" can be ordered and
-- de-duplicated at read time without losing the history.
CREATE TABLE IF NOT EXISTS recently_played (
    id        INTEGER PRIMARY KEY AUTOINCREMENT,
    user_id   INTEGER NOT NULL REFERENCES users(id)  ON DELETE CASCADE,
    track_id  INTEGER NOT NULL REFERENCES tracks(id) ON DELETE CASCADE,
    played_at TEXT    NOT NULL DEFAULT (datetime('now'))
);
CREATE INDEX IF NOT EXISTS idx_recent_user_time
    ON recently_played(user_id, played_at DESC);

-- ------------------------------------------------------ shared playlists
-- One public, read-only link per hand-made playlist. A separate table
-- rather than a new column on user_playlists, because CREATE TABLE IF NOT
-- EXISTS reaches databases that already exist and ALTER TABLE does not.
-- Deleting the playlist deletes its link; the token is random, so a link
-- cannot be guessed from a playlist id.
CREATE TABLE IF NOT EXISTS playlist_shares (
    token       TEXT    PRIMARY KEY,
    playlist_id INTEGER NOT NULL UNIQUE
                REFERENCES user_playlists(id) ON DELETE CASCADE,
    created_at  TEXT    NOT NULL DEFAULT (datetime('now'))
);

-- ------------------------------------------------------ pending sign-ups
-- An account waiting for its email to be confirmed. Holds the bcrypt
-- password hash and an HMAC of the 6-digit code, never the code itself.
-- Times are Unix seconds. The row becomes a users row once the code is
-- right, and is deleted after too many wrong tries.
CREATE TABLE IF NOT EXISTS pending_signups (
    email         TEXT    PRIMARY KEY,
    display_name  TEXT    NOT NULL,
    timezone      TEXT    NOT NULL,
    password_hash TEXT    NOT NULL,
    code_hash     TEXT    NOT NULL,
    expires_at    REAL    NOT NULL,
    sent_at       REAL    NOT NULL,
    attempts      INTEGER NOT NULL DEFAULT 0
);

-- ------------------------------------------------------ phones and codes
-- A verified phone number per account (E.164, e.g. +919876543210), which
-- lets the listener sign in with a code by text or call. Its own table so
-- CREATE TABLE IF NOT EXISTS reaches databases that already exist.
CREATE TABLE IF NOT EXISTS user_phones (
    user_id     INTEGER PRIMARY KEY REFERENCES users(id) ON DELETE CASCADE,
    phone       TEXT    NOT NULL UNIQUE,
    verified_at TEXT    NOT NULL DEFAULT (datetime('now'))
);

-- Sign-in codes in flight, one row per purpose and destination, e.g.
-- "login:email:a@b.com", "login:phone:+91...", "link:7:+91...". Email codes
-- are ours (HMAC-hashed); phone codes live at Twilio, so code_hash is NULL
-- and the row only binds the code to an account and paces resends.
-- Times are Unix seconds.
CREATE TABLE IF NOT EXISTS login_codes (
    key        TEXT    PRIMARY KEY,
    user_id    INTEGER NOT NULL REFERENCES users(id) ON DELETE CASCADE,
    code_hash  TEXT,
    expires_at REAL    NOT NULL,
    sent_at    REAL    NOT NULL,
    attempts   INTEGER NOT NULL DEFAULT 0
);

-- ------------------------------------------------------ profile pictures
-- One picture per account, stored as a small square JPEG data URL (the
-- client crops and shrinks it to 256 px before upload). In the database,
-- not on disk, because the host's disk is wiped on every restart.
CREATE TABLE IF NOT EXISTS user_avatars (
    user_id    INTEGER PRIMARY KEY REFERENCES users(id) ON DELETE CASCADE,
    image      TEXT    NOT NULL,
    updated_at TEXT    NOT NULL DEFAULT (datetime('now'))
);

-- ==================================================================
-- TuneMate 2.0, phase 1: preferences and listening history
-- ==================================================================

-- ------------------------------------------------------ preferences
-- One row per listener, written step by step during onboarding and from
-- the profile page. List answers are JSON arrays of keys from
-- app/preferences.py (the same lists GET /reference serves). Only an age
-- group, never a date of birth. Missing row = nothing answered yet.
CREATE TABLE IF NOT EXISTS user_preferences (
    user_id                 INTEGER PRIMARY KEY REFERENCES users(id) ON DELETE CASCADE,
    age_group               TEXT,
    country                 TEXT,                  -- ISO 3166-1 alpha-2, 'IN'
    region_code             TEXT,                  -- ISO 3166-2, 'IN-KA'
    city                    TEXT,
    languages               TEXT    NOT NULL DEFAULT '[]',
    genres                  TEXT    NOT NULL DEFAULT '[]',
    artists                 TEXT    NOT NULL DEFAULT '[]',
    regional_styles         TEXT    NOT NULL DEFAULT '[]',
    listening_times         TEXT    NOT NULL DEFAULT '[]',
    listening_contexts      TEXT    NOT NULL DEFAULT '[]',
    personalisation_on      INTEGER NOT NULL DEFAULT 1,
    onboarding_step         INTEGER NOT NULL DEFAULT 0,  -- where to resume
    onboarding_completed_at TEXT,                  -- NULL until finished or skipped
    updated_at              TEXT    NOT NULL DEFAULT (datetime('now'))
);

-- ------------------------------------------------------ listening events
-- What was actually heard: one row per play of a track, written when the
-- play ends (finished, skipped, stopped). `client_id` makes a retried
-- upload harmless. `local_hour` is in the listener's own timezone, for
-- "when do you listen". Not written when personalisation is off.
CREATE TABLE IF NOT EXISTS listening_events (
    id         INTEGER PRIMARY KEY AUTOINCREMENT,
    user_id    INTEGER NOT NULL REFERENCES users(id)  ON DELETE CASCADE,
    track_id   INTEGER NOT NULL REFERENCES tracks(id) ON DELETE CASCADE,
    client_id  TEXT    NOT NULL,
    started_at TEXT    NOT NULL,                   -- UTC 'YYYY-MM-DD HH:MM:SS'
    seconds    INTEGER NOT NULL DEFAULT 0,
    outcome    TEXT    NOT NULL CHECK (outcome IN ('complete','skip','partial','stopped')),
    context    TEXT,                               -- 'hobby:12', 'playlist:3', ...
    local_hour INTEGER,
    offline    INTEGER NOT NULL DEFAULT 0,
    UNIQUE (user_id, client_id)
);
CREATE INDEX IF NOT EXISTS idx_listen_user_time
    ON listening_events(user_id, started_at DESC);
CREATE INDEX IF NOT EXISTS idx_listen_user_track
    ON listening_events(user_id, track_id);

-- ==================================================================
-- TuneMate 2.0, regional music
-- ==================================================================

-- ------------------------------------------------------ track tags
-- Language, state and style of a track, many per track (a song can be
-- Kannada AND folk AND from Karnataka). Written only from the reviewed
-- regional catalogue (data/regional/tracks.json); `evidence` says what in
-- the source justified the tag. A language never implies a state.
CREATE TABLE IF NOT EXISTS track_tags (
    track_id INTEGER NOT NULL REFERENCES tracks(id) ON DELETE CASCADE,
    kind     TEXT    NOT NULL CHECK (kind IN ('language','region','style')),
    value    TEXT    NOT NULL,          -- 'kn', 'IN-KA', 'folk'
    evidence TEXT,
    PRIMARY KEY (track_id, kind, value)
);
CREATE INDEX IF NOT EXISTS idx_track_tags_lookup ON track_tags(kind, value);

-- ------------------------------------------------------ licences
-- What the source says we may do with a track, and the credit its
-- licence requires us to show. One row per track that has one.
CREATE TABLE IF NOT EXISTS track_licenses (
    track_id        INTEGER PRIMARY KEY REFERENCES tracks(id) ON DELETE CASCADE,
    license         TEXT,                -- 'CC BY-SA 4.0', 'Public domain'
    license_url     TEXT,
    attribution_url TEXT    NOT NULL,    -- the file or item page at the source
    credit          TEXT,                -- the line shown to listeners
    downloadable    INTEGER NOT NULL DEFAULT 0
);

-- ==================================================================
-- TuneMate 2.0, Phases 4 and 5: recommendations and daily playlists
-- ==================================================================

-- What "Made Just For You" showed, per collection: for "don't repeat
-- yesterday", for "Why this song?", and for evaluation. Trimmed to the
-- last 14 days per listener. Reset and Clear history delete these rows.
CREATE TABLE IF NOT EXISTS recommendation_runs (
    id          INTEGER PRIMARY KEY AUTOINCREMENT,
    user_id     INTEGER NOT NULL REFERENCES users(id) ON DELETE CASCADE,
    collection  TEXT    NOT NULL,              -- 'daily_mix', 'discovery_mix', ...
    for_date    TEXT    NOT NULL,              -- listener-local 'YYYY-MM-DD'
    track_ids   TEXT    NOT NULL,              -- JSON array, ranked
    reasons     TEXT    NOT NULL DEFAULT '{}', -- JSON {track_id: {code, params}}
    weights     TEXT    NOT NULL DEFAULT '{}', -- JSON snapshot of the weights used
    created_at  TEXT    NOT NULL DEFAULT (datetime('now'))
);
CREATE INDEX IF NOT EXISTS idx_recruns_user
    ON recommendation_runs(user_id, collection, for_date);

-- "Not for me" (never recommend this again) and "More like this".
CREATE TABLE IF NOT EXISTS recommendation_feedback (
    user_id    INTEGER NOT NULL REFERENCES users(id)  ON DELETE CASCADE,
    track_id   INTEGER NOT NULL REFERENCES tracks(id) ON DELETE CASCADE,
    signal     TEXT    NOT NULL CHECK (signal IN ('not_interested','more_like_this')),
    created_at TEXT    NOT NULL DEFAULT (datetime('now')),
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
    id          INTEGER PRIMARY KEY AUTOINCREMENT,
    user_id     INTEGER NOT NULL REFERENCES users(id) ON DELETE CASCADE,
    kind        TEXT    NOT NULL,              -- 'mixes', 'daily', 'reminder', 'recap', 'account', 'playlist'
    title       TEXT    NOT NULL,
    body        TEXT,
    link        TEXT,                          -- an app route, '#/mix/reco:daily_mix'
    dedupe_key  TEXT    NOT NULL,
    created_at  TEXT    NOT NULL DEFAULT (datetime('now')),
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
    id           INTEGER PRIMARY KEY AUTOINCREMENT,
    user_id      INTEGER NOT NULL REFERENCES users(id) ON DELETE CASCADE,
    title        TEXT    NOT NULL,
    duration_ms  INTEGER NOT NULL,
    recorded_at  TEXT    NOT NULL,
    preferred    TEXT    NOT NULL DEFAULT 'cleaned',   -- 'cleaned' | 'original'
    processing   TEXT    NOT NULL DEFAULT '{}',        -- what cleaning did (JSON)
    peaks        TEXT    NOT NULL DEFAULT '[]',        -- waveform outline (JSON)
    created_at   TEXT    NOT NULL DEFAULT (datetime('now'))
);
CREATE INDEX IF NOT EXISTS idx_recordings_user ON recordings(user_id, created_at DESC);

CREATE TABLE IF NOT EXISTS recording_files (
    id            INTEGER PRIMARY KEY AUTOINCREMENT,
    recording_id  INTEGER NOT NULL REFERENCES recordings(id) ON DELETE CASCADE,
    version       TEXT    NOT NULL,                     -- 'original' | 'cleaned'
    mime          TEXT    NOT NULL,
    size          INTEGER NOT NULL,
    chunk_size    INTEGER NOT NULL,
    created_at    TEXT    NOT NULL DEFAULT (datetime('now')),
    UNIQUE (recording_id, version)
);

CREATE TABLE IF NOT EXISTS recording_chunks (
    file_id  INTEGER NOT NULL REFERENCES recording_files(id) ON DELETE CASCADE,
    seq      INTEGER NOT NULL,
    data     BLOB    NOT NULL,
    PRIMARY KEY (file_id, seq)
);
