# TuneMate 2.0: development log

## 2026-12-01: Phase 0 (audit only; no application code changed)
- **Read:** the repo layout, schema (17 tables), 52 API routes, the recommender, the source clients, the player, the native bridge, the service worker, and the Capacitor config.
- **Baseline tests:** `~/.venvs/tunemate/Scripts/python.exe -m pytest -q` → **329 passed, 3 warnings, 84.9 s**. The system Python fails 5 modules at import (no FastAPI), so always use the venv.
- **Catalogue check (local DB):**
  - 6,264 tracks, of which 3,267 are playable (Jamendo 1,767, Audius 1,500); the 2,997 Kaggle rows have no audio.
  - Almost no Indian regional tracks.
- **Live probe:**
  - Jamendo returns 0 for every filtered query, but unfiltered listing works (F1).
  - Audius has regional matches, but mostly re-uploads of commercial songs.
- **Found:** the player never sends skip or complete feedback (F2). Production DB persistence is unconfirmed (F3).
- **Wrote:** `project_explanation.md`, `current_architecture.md`, `proposed_features.md`, `database_changes.md`, `implementation_plan.md`.
- **Waiting on:** your approval for Phase 1 and decisions A1, A2, D1–D4.

## 2026-12-01: decisions received
- A1: Neon `DATABASE_URL` confirmed set on Render (postgresql://, .neon.tech, sslmode=require).
- A2: Jamendo app is "live" and the key is valid. Filtered queries still return 0, so it was reported to Jamendo.
- D1: under-18s allowed, with behaviour tracking off. D2: datameet map. D3: offline downloads are Phase 1b. D4: Vitest approved.

## 2026-12-01: Phase 1 (onboarding, preferences, listening history)
- **Backend:**
  - `app/preferences.py` (reference lists, privacy rules);
  - 2 tables (`user_preferences`, `listening_events`) in both schema files;
  - `/reference`, `/me/preferences` (GET/PATCH), `/me/listening-events`, `/me/listening-history`;
  - `/auth/me` adds `onboarding_completed`, `/health` adds `database`;
  - `/library/recent` honours personalisation.
- **Frontend:**
  - `Onboarding.jsx` + `onboarding.css`, `ProfilePreferences.jsx`;
  - `player/listening.js` wired into `PlayerProvider`;
  - `App.jsx` gating; `api.js` calls.
- **Tooling:** Vitest 2.1.9 + Testing Library 16.1 + jsdom 25 (dev only); `npm test`.
- **Bug found by a test and fixed:** `onUserChange?.(await api.updateMe(...))` skipped the request whenever no handler was passed.
- **Tests:** backend 366 passed (329 + 37 new); frontend 25 passed; build OK.
- **Browser check** (local, phone size):
  - onboarding walked through, resume after reload, finish, no re-show;
  - one real play stored as skip / 24 s / local hour 15;
  - personalisation off and on;
  - clear history.
- **Not done in Phase 1:**
  - "Reset recommendations" waits for Phase 4, when there are recommendations to reset;
  - emulator (APK) run not repeated: no native code changed.

## 2026-12-01: Phases 2 and 3 (regional music), done without the map
- **Change of plan (your call, "what u think is the best way"):**
  - no interactive map and no boundary data;
  - a state grid with real counts instead: it is faster on phones, needs no map licence review, and works for keyboard and screen readers.
- **Sources checked:**
  - **Wikimedia Commons:** 25,617 search hits, 10,006 files inspected.
  - **Internet Archive:** 10,837 hits, 4,714 items inspected.
  - **Audius:** excluded, because its regional results are mostly re-uploaded film songs.
  - **Jamendo:** filtered search is broken on their side, so it adds nothing yet.
- **Catalogue:**
  - The collector proposed 790 recordings.
  - My review then removed 82:
    - 29 with no usable tags;
    - 28 "public domain by age" recordings with no proof they predate 1926 (they may not be PD in the US);
    - 16 still awaiting Commons licence review;
    - 5 where the credit named the composer, not the performer;
    - 3 that were not an Indian performance or not music;
    - 1 AI-generated.
  - It also removed two region tags that had no evidence.
  - **Result:** 708 tracks in `backend/data/regional/tracks.json`, all with HTTPS audio checked as playable, a licence, a credit and a source page.
- **Coverage is uneven, and the app shows it as it is:**
  - Rajasthan 121, Goa 18, Kerala 16, Odisha 10, Assam 7, Chhattisgarh 5, West Bengal 5, Karnataka 4, Tamil Nadu 4, Uttarakhand 2, Delhi 2;
  - 1 each for UP, MP, Arunachal, Maharashtra, Nagaland, Bihar and Gujarat;
  - 18 of 36 states and UTs have none.
  - Most tracks (classical, instrumental) carry a language or style but no state, because the sources don't name one and a language never implies a state.
- **Backend:**
  - tables `track_tags` and `track_licenses`;
  - `app/regional.py` (a loader that re-applies only when the file's hash changes, supports withdrawals, and serves the queries);
  - endpoints `/regional/IN/overview[?region=]`, `/regional/IN/tracks`, `/regional/IN/search`, `/regional/for-you`;
  - every track response now carries its tags and credit.
- **Frontend:**
  - the `Regional` screen: India overview, search, language and style filters, state pages whose filters count only that state's songs, Play all, Shuffle, paging, and Credits and licences;
  - "Regional for you" rows and an "Explore India" card on Home;
  - credit and source link in the full player and the Now Playing panel;
  - a Regional tab.
- **Tests:** backend 386 passed (20 regional); frontend 35 passed; build OK.
- **Browser check** (local, phone size):
  - Home shows "From Rajasthan";
  - the Regional overview counts;
  - Kerala page filters (Instrumental 4, Malayalam 2, Folk 9);
  - a Commons recording played, with its credit shown in the full player;
  - two Internet Archive recordings and a CC0 recording load.
- **Notes:**
  - Many Archive items are NC or ND licences (non-commercial, unchanged streaming), so TuneMate must stay non-commercial.
  - Commons rate-limits rapid requests.
  - The candidate file and the review script are kept outside the repo.

## 2026-12-01: Phase 1b (offline downloads)
- **Spike S1, answered:**
  - All four music hosts (Jamendo, Audius, Wikimedia, Internet Archive) allow the page to fetch their audio, so no server proxy is needed.
  - A service worker can make the site open with no connection.
- **Which songs may be saved:**
  - **Jamendo:** yes. Every track is Creative Commons, and every CC licence allows a private non-commercial copy. Jamendo's per-track `audiodownload_allowed` flag can't be read, because filtered API queries still return 0. When that is fixed, honour the flag.
  - **The reviewed regional catalogue:** yes. A single recording can still be marked `downloadable: false`.
  - **Audius:** never. Its artists keep their rights and its API covers streaming only.
  - The server decides (`TrackOut.downloadable`); the app refuses anything else.
- **Backend:**
  - `regional.download_allowed()`; `downloadable` on every track.
  - The regional loader's hash now includes a loader version, so production (loaded before this rule existed) re-applies the catalogue once.
- **Frontend:**
  - `offline/downloads.js`: IndexedDB per account; audio and its record written in one transaction; progress, cancel, Download all one at a time; asks the browser to keep the files.
  - The player plays a saved song from its file (`blob:`), decided once per track.
  - Download buttons: one per song (wide screens, both players), and Download all on every Play all bar and on Regional.
  - A Downloads screen: count, size, free space, remove one or all.
  - A Library card and sidebar item.
- **Offline:**
  - The service worker keeps the page and its built files.
  - With no connection, the app opens straight to Downloads.
  - If the server doesn't answer, the waiting screen offers "Play your downloads".
  - While online, losing the connection shows a banner pointing to Downloads.
- **Tests:** backend 390 passed (4 new); frontend 53 passed (18 new); build OK.
- **Browser check** (built app, phone size):
  - Kerala "Download" saved 16 songs (113 MB);
  - with the web server and backend both stopped, the app opened, "Play your downloads" showed the 16 songs, and a song played from its saved file;
  - seeking worked.
- **Not checked:** the Android app (loads the live site) in flight mode. It needs the deployed site and an emulator run.

## 2026-12-01: Phases 4, 5 and 6 (recommendations, daily playlists, insights, hardening)

### Phase 4: Made Just For You (`app/personalise.py`)
- **Scoring:** an explainable hybrid score for every playable track. It uses:
  - language, home state and played states, genre and regional style, mood/taste (six audio features);
  - the hobby fit, artists named or often played, engagement, how many listeners liked or finished a track, and novelty;
  - minus skips and anything heard recently or shown yesterday.
  - The weights are in `DEFAULT_WEIGHTS` and can be overridden with the `RECO_WEIGHTS` environment variable (JSON).
- **Selection:** MMR re-ranking with an artist cap; a 30% discovery quota outside the home state and languages; a jitter seeded by day; and no artist twice in a row when avoidable (checked against every arrangement of up to 8 songs).
- **Collections:** Daily Mix, Mood Today, Regional Favourites, Language Mix, For <hobby>, Discovery Mix, New Music For You, Hidden Gems, All-Time Favourites, Throwback.
  - A collection with fewer than 5 real candidates is hidden, never padded.
  - Throwback needs plays or likes over 30 days old.
- **Reasons:**
  - Every song carries the largest term of its score as its reason, so it is true by construction.
  - "Why this song?" shows the top three terms and their shares.
  - Mood Today only says "what you play in the …" when it was learnt from plays; otherwise it says "Suits the …".
- **Stored:** `recommendation_runs`, one row per collection per listener-local day, kept 14 days. The same day gives the same lists.
- **Feedback:**
  - "Not for me" removes a song at once and for good.
  - "More like this" feeds the taste profile.
  - Reset recommendations forgets all of it; Clear history also clears runs and daily playlists.
- **Privacy:**
  - With personalisation off or under 18, nothing personal is used and nothing is stored; only "New on TuneMate" is shown.
  - **Fixed on the way:** "Regional for you" ignored the personalisation switch and the under-18 rule. It now returns nothing in those cases, and Profile's wording says so.

### Phase 5: daily playlists and insights
- **Daily playlists (`app/daily.py`):**
  - Morning Energy, Deep Focus, Workout Energy, Evening Unwind, Late Night Thoughts, Weekend Vibes (weekends only), Regional Discoveries, Language Favourites, Songs You Might Have Missed, New Independent Music.
  - Made on the first visit of the listener's day and stored in `daily_playlists`.
  - Next day: songs the listener enjoyed carry over (at most half), up to 40% in all. "Not for me" and recent skips never return.
  - The ones that suit the current time of day come first, marked "Now".
- **Insights (`app/insights.py`, `#/insights`):**
  - Totals, top songs and artists, genres, languages and states (with untagged time reported, not guessed), hours, weekdays and months.
  - All in the listener's timezone, counted from the first recorded play, with the period switchable (7 days, 30 days, year, all).
  - Charts are hand-made SVG with screen-reader summaries.
- **Monthly recap (`#/insights/YYYY-MM`):** only for months with 5 or more plays. Total time, top song, artist, genre and language, new artists, busiest day, peak hour.
- **Home order:** Made just for you → Jump back in → Daily mixes → recap card → Based on your hobbies (renamed from "Made for you") → Regional for you → Explore India → Fresh → Browse → Library.

### Phase 6: hardening
- **Postgres:** the full backend suite ran against a throwaway local Postgres 16 (Docker) as well as SQLite. 411 passed on each. One test-only SQLite date expression and one literal `%` were made database-neutral.
- **Security review of the new endpoints:**
  - all six need a session and touch only the caller's rows;
  - track ids are checked;
  - signal and period are enums and the month is a pattern;
  - SQL is never built from input;
  - shared playlists expose nothing new.
- **Layout:** the phone track row's action column now fits two buttons (it overlapped the duration). Checked at 375, 768 and 1280 px.
- **Performance:** first build of all collections took 0.19 s on the local catalogue (3,975 playable tracks); a stored day is reused in 0.03 s.
- **Tests:**
  - backend 411 passed (SQLite and Postgres);
  - frontend 66 passed;
  - build OK.
- **Browser check** (local, phone/tablet/desktop):
  - Home mixes, a mix with reasons, "Why this song?", "Not for me";
  - Insights (54 plays, hours in IST) and the November recap.
- **Not done:** the Android emulator run. Signing in to the app needs an account on the live site, which was not created without asking. Test on the phone: open Home, a mix, Insights, and flight mode with downloads.
- **Still open:** F1 (Jamendo's filtered API returns 0) is on Jamendo's side.
