# TuneMate: project explanation

*Living document. Phase 0 audit, 2026-12-01. Update at the end of every phase.*

## What TuneMate is today
TuneMate is a hobby-aware music app. You describe your week in plain English ("I go running every morning at 6:30"). An NLP pipeline finds each hobby, its time window, its days and a mood, and you review them. The app then builds a 30-track playlist per hobby and reminds you with that music when each hobby starts.

Around that core it is a complete streaming-style app:
- **Browsing:** Home, Explore, Browse (mood, activity and genre), For you.
- **Your music:** Library, Liked Songs, your own playlists (add songs, reorder, custom cover, share link).
- **Player:** full player, queue, sleep timer.
- **Account:** Profile, and sign-in by password or one-time code.
- **Platforms:** a web app / PWA, plus an Android app with background playback and on-time reminders.

## Where things run
| Piece | Technology | Hosted at |
|---|---|---|
| Backend API | Python 3.11, FastAPI, Pydantic v2, NumPy, spaCy, sentence-transformers | Render (free plan), `tunemate-oeko.onrender.com` |
| Database | SQLite locally and in tests; Postgres when `DATABASE_URL` is a Postgres URL (Neon) | see fault F3 |
| Web app | React 18 + Vite 5 (only runtime deps: react, react-dom, lucide-react, @fontsource/fredoka) | Cloudflare Pages, `tunemate-web.pages.dev` |
| Android app | Capacitor 8 shell loading the live site, plus custom Java plugins (NativePlayer, Reminders) | APK `Downloads\TuneMate.apk` (v7) |
| Keep-awake + reminder tick | Cloudflare Worker, cron every minute | `keepalive/` |
| Music | Jamendo (Creative Commons) and Audius (independent artists) | their CDNs; the app streams directly |

## The honest state of the catalogue (important for 2.0)
- **6,264 rows in `tracks`, but only 3,267 are playable:** 1,767 Jamendo and 1,500 Audius. The other 2,997 are Kaggle feature-only rows with no audio. The UI filters them out with "Playable only". "About 6,000 songs" overstates what users can hear; **"about 3,300 playable songs"** is accurate.
- **Tracks have no language, country, region or licence fields.** Genre is a single string.
- **Indian regional music in the playable catalogue is almost absent.** Title, artist or genre matches: "india" 7, "hindi" 2, "punjabi" 1, "bollywood" 1, "odia" 1. Kannada, Telugu, Tamil, Malayalam, Bengali, Marathi, Carnatic, devotional, bhajan, sufi, sitar and tabla are all 0.
- **What the sources can add (live probe, Phase 0):**
  - **Jamendo:** unfiltered listing works with our key, but every search, tag, language and order query returns 0 results. That includes "rock" (fault F1). It is also historically a mostly European catalogue.
  - **Audius:** returns matches for every Indian term tried, but most results are **re-uploads of commercial film songs** (e.g. tracks from *Hridayam*, *Pushpa*, T-Series devotionals) or ringtones. TuneMate must not ingest these (licensing). Genuine independent regional artists exist but must be curated by hand.

**Consequence:** "about 20 verified songs per state" is not reachable today for most states. The Regional feature must show the real count (as the brief already requires), and a curation pipeline is a prerequisite. See `proposed_features.md` §3.

## How the main pieces work
- **NLP pipeline** (`extract.py`, `temporal.py`, `mood.py`, `gazetteer.py`, `pipeline.py`):
  - spaCy EntityRuler plus a dependency fallback finds the activities;
  - a temporal normaliser turns phrases into windows and days;
  - a sentence-embedding (SBERT) mood mapper assigns one of 7 moods.
- **Recommender** (`recommend.py`): content-based. Each mood is a point in 6-D audio-feature space (tempo, energy, valence, danceability, acousticness, instrumentalness). The steps:
  1. Score by distance.
  2. Exclude genres per mood.
  3. Keep the top 200 that can play.
  4. Shuffle.
  5. Cap at 3 per artist.

  Feedback nudges a hobby's target vector by α = 0.05.
- **Listening signals actually recorded today:** likes (`liked_songs`) and one row per play (`recently_played`).
  - The `feedback` table and `POST /feedback/track` (like, dislike, skip, complete, with position) exist, but **the web app never calls that endpoint** (fault F2).
  - So no skips, no completion data and no listening time are captured yet.
- **Reminders:**
  - Web: VAPID push via `scheduler.py`, ticked by the Worker.
  - Android: exact alarms scheduled on the phone (`ReminderPlugin`).
- **Playback:**
  - The audio plays in the page's `<audio>` element, in the browser and in the Android WebView.
  - Android's `PlaybackService` keeps the process alive and draws the media notification. It does not decode audio.
  - `/tracks/{id}/stream` redirects (302) to the source CDN.

## Since Phase 1 (2026-12-01)
- **Onboarding:** a 3-step setup after sign-up (or the first sign-in after 2.0) collects the age group, state/city, languages, genres, regional styles, artists, listening times and activities. It is saved per step, resumable, skippable, and shown once.
- **Profile:** "Music preferences" (editable) and "Privacy":
  - personalisation switch;
  - clear listening history;
  - remove profile details.
- **Listening history (fixes F2):** the player now records each play (seconds heard; complete / skip / partial / stopped) and uploads in batches to `listening_events`.
- **When nothing is recorded:** if personalisation is off or the listener is under 18 (DPDP Act), including the recently-played list.
- **Frontend tests:** now exist: `npm test` in `frontend/` (Vitest).

## Since Phases 2 and 3 (2026-12-01)
- **Regional:** 708 openly licensed Indian recordings from Wikimedia Commons and the Internet Archive, each with a licence, a credit and a source link.
- **Tags:** each recording is tagged by language, state and style only where its source says so.
- **Screens:** the Regional screen (India overview with real counts for all 36 states and UTs, language and style filters, search, and state pages); "Regional for you" on Home, built from the listener's answers.
- **Coverage:** uneven, with Rajasthan 121 and 18 states and UTs at 0. The app shows the real number, never padding.

## Since Phases 4–6 (2026-12-01)
- **Made Just For You:**
  - up to ten mixes a day, built from your answers, likes, plays and skips, hobbies, and what other TuneMate listeners finish;
  - every song says why it was picked, and "Not for me" removes it for good.
- **Daily playlists:** stable for the day; about a third to a half carries over to the next day.
- **Listening insights and monthly recap:** from your real plays only.
- **Offline downloads:** Jamendo and the regional catalogue, never Audius. The app opens with no connection and plays them.
- **Privacy:** personalisation off or under 18 means nothing is recorded and nothing is personalised, including "Regional for you".

## Tests
- **Baseline:** **329 passed, 3 warnings, 84.9 s** (2026-12-01). The command must use the project venv: `~/.venvs/tunemate/Scripts/python.exe -m pytest -q` in `backend/`. The system Python lacks FastAPI and fails 5 test modules at import.
- **No frontend or Android automated tests exist.** UI checks so far were manual, on the emulator and browser.

## Faults found during the audit (not fixed; Phase 0 changes no code)
| ID | Fault | Effect |
|---|---|---|
| F1 | Jamendo: any filtered `/tracks` query returns 0 results with our client id; unfiltered listing works. A public demo id reports "application suspended" | New Jamendo ingestion and search-based curation are blocked until resolved (contact Jamendo / check the developer dashboard) |
| F2 | ~~`api.feedback` exists, but the player never sends skip or complete events~~ **Fixed in Phase 1** (`listening_events`) | Was: the recommender learned only from likes |
| F3 | Production database persistence unconfirmed: on Render's free disk without `DATABASE_URL` → Neon, all accounts and history are wiped on every redeploy or wake | Listening history, insights and recaps would be meaningless |
