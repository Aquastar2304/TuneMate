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
