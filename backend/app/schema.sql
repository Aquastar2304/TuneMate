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
