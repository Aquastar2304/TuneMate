# TuneMate 2.0: proposed features and design decisions

Scope: the "TuneMate 2.0" brief (onboarding, Regional, Made Just For You, smart playlists, insights, Home, Profile) **plus offline downloads**, which you asked for in the same message.

Every decision below keeps the current stack: FastAPI, SQLite/Postgres, React/Vite, Capacitor. Each one also ships through the website wherever possible, so most of it needs no new APK.

---

## 0. Prerequisites (must be settled first; they decide what is possible)

| # | Prerequisite | Why it blocks | Proposed handling |
|---|---|---|---|
| P1 | **Persistent production database** (Neon `DATABASE_URL` on Render) | History, insights, recaps and preferences are wiped on every Render wake without it | You set it (5 min, steps in `docs/deployment.md`). I verify it after deploy |
| P2 | **Send real listening events** (fault F2) | Recommendations, skips and listening time need data the app does not collect yet | Phase 1 adds a `listening_events` stream from the player: start, progress, end, skip, with seconds listened |
| P3 | **Regional catalogue curation** | The playable catalogue has about 0 Indian regional tracks. Jamendo search is broken for our key (F1). Audius search is dominated by unlicensed film-song re-uploads | A curation tool plus a reviewed allow-list (see §3). The map shows the **real** count per state, 0 included |
| P4 | **Jamendo API fault F1** | Blocks new Jamendo ingestion (search and filter) | You check the Jamendo developer dashboard / contact Jamendo. Until then, Regional relies on Audius curation |
| P5 | **Frontend test runner** | The brief asks for tests of map zoom, marker selection, onboarding UI; there is no JS test setup | Add **Vitest + @testing-library/react + jsdom** as *dev* dependencies only (nothing shipped to users) |

---

## 1. Onboarding and preferences (Phase 1)
- **Flow:** a 4-step full-screen flow (About you → Music you love → When you listen → Done), after first sign-in or registration.
  - A progress bar, selection cards, searchable state and language pickers, and **Skip** on optional steps.
  - Each step is saved on Next (`PUT /me/preferences`, partial), so leaving and coming back resumes where you left off.
  - `onboarding_completed_at` stops it from showing again. Profile → "Music preferences" reopens the same steps for editing.
- **Fields:**
  - age group (6 bands, **no date of birth**);
  - country (default India), state/UT, city (optional);
  - languages (multi), genres (multi), favourite artists (optional; free text and catalogue suggestions);
  - regional styles (folk, classical, devotional, traditional, regional pop, indie, instrumental, modern regional);
  - listening times (morning, afternoon, evening, late night) and contexts (study, workout, relax, travel).
- **Reference data:**
  - States and UTs: a static list of 36 (28 states + 8 UTs) with ISO 3166-2:IN codes.
  - Languages: the 22 Eighth-Schedule languages plus English, plus "Instrumental / no lyrics".
  - Both are checked into the repo as JSON. No external service.
- **Privacy decision needed (D1), the under-18 group:** India's DPDP Act 2023 treats under-18s as children. Processing their data needs verifiable parental consent, and behavioural monitoring of children is barred.
  - **Proposal:** if "Under 18" is chosen, turn off behaviour-based personalisation by default (recommendations use only the preferences they entered) and say so plainly.
  - The alternative is a minimum age of 18. **Your call.**

## 2. Regional India map (Phase 2)
- **Boundaries:** accurate state boundaries from **datameet "maps" (India states, CC BY 4.0)**, which follow the official Survey of India external boundary.
  - **Decision D2:** India restricts publishing maps with an incorrect external boundary (J&K/Ladakh, Arunachal Pradesh). I'll use only a dataset that shows India's official boundary and credit it.
  - **Processing:** simplify it offline once (a Python script in `scripts/`) into a small JSON of SVG paths (target ≤ 150 KB gzip), lazy-loaded only when Regional opens.
  - **No runtime map library** (no d3, no Leaflet): plain SVG plus `viewBox` animation. This keeps the "no unnecessary dependencies" rule.
- **Interaction:**
  - Tap or click a state: it highlights, the view animates (zooms) to its bounding box, and its name appears.
  - A Back chip returns to India. Tap a marker to open a preview card: art, title, artist, language, category, Play (the real player) and Like (the real like API).
  - Pinch, drag and double-tap zoom on touch; wheel and drag on desktop.
  - Markers are placed with a deterministic jitter inside the state polygon (point-in-polygon), so they don't move between visits.
  - The map region is marked `.no-swipe` so the edge-swipe back gesture doesn't fight panning.
- **Data:** markers come from `track_regions` (only reviewed, playable tracks). A state with fewer than 20 shows its actual number: "6 songs from Kerala so far".
- **Beyond India:** `country` + `region_code` (ISO 3166-2) in every table and API, and the map module is keyed by country, so another country is new data, not new code.

## 3. Regional discovery and the catalogue (Phases 2 and 3)
- **Metadata model** (`track_tags`, see `database_changes.md`): many-to-many tags of type `language | region | style | culture`, each with `source` (`artist_profile`, `title`, `manual`) and `confidence`.
  - **A language never implies a state** (per the brief). A region tag only comes from explicit evidence: the artist's stated location, the track or album text naming a place or tradition, or a manual review.
- **Curation pipeline** (`scripts/curate_regional.py`):
  1. Query Audius (and Jamendo once F1 is fixed) with regional terms.
  2. **Auto-reject** likely re-uploads: film or soundtrack names, label names (T-Series, Saregama, Sony, Zee, Lahari, Aditya…), "full song", "lyrical", "ringtone", "remix of", "AI", and similar.
  3. Write candidates to a **review CSV** with source links.
  4. Ingest only rows marked `approved`.

  I'll do a first review pass and you can veto rows. Nothing is invented; every row keeps `source`, `source_id`, `attribution_url`.
- **Honest expectation:** after curation, many states will have a handful of tracks or none. The UI shows that truthfully and highlights the states that do have music.
- **Filters:** language, style chips (folk, classical, devotional, traditional, regional pop, indie, instrumental, modern regional). **Search** across songs, artists and states (state names match from the static list).
- **API:**
  - `GET /regional/{country}/states` (counts);
  - `GET /regional/{country}/{region}/tracks?lang=&style=&limit=&offset=`;
  - `GET /regional/search?q=`.

## 4. Made Just For You: the recommender (Phase 4)
An explainable hybrid score. Weights live in `config` (env-overridable), not hard-coded:

```
score = w_lang·lang_match + w_region·region_affinity + w_genre·genre_sim + w_mood·mood_sim(6-D)
      + w_activity·activity_fit + w_artist·artist_affinity + w_engage·engagement
      + w_pop·popularity + w_new·novelty  −  w_skip·skip_penalty  −  w_recent·recently_heard
```

- **Signals:**
  - preferences (from onboarding);
  - likes, plays, completions and skips from `listening_events`;
  - hobby target vectors (the existing recommender's 6-D space is reused for mood and activity);
  - time of day.
- **Balance:**
  - MMR re-ranking for diversity, with the existing artist cap kept;
  - a **discovery quota** (default 30%) from outside the user's home region and languages;
  - region affinity is capped so the home state never dominates.
- **Cold start:** onboarding preferences only; behaviour weights ramp up as events accumulate.
- **Explanations:** each recommended track carries a `reason` code plus its parameters, rendered as text such as "Because you enjoy Kannada music" or "Because you often play energetic music in the morning". Reasons come from the largest contributing term, so they are true by construction.
- **Collections on Home:** Daily Mix, Regional Favourites, Language Mix, Mood Today (time of day plus recent moods), Discovery Mix, All-Time Favourites (from your own plays and likes), Activity Mix (from hobbies), Throwback (liked or played more than 30 days ago), Hidden Gems (low popularity, high match), New Music For You (recently ingested).
  - A collection without enough real data is **hidden**, not padded. For example, Throwback needs a month of history.
- **Persistence:** `recommendation_runs` stores what was shown (for "don't repeat yesterday", for evaluation, and for "why").

## 5. Smart daily playlists and Listening insights (Phase 5)
- **Daily playlists:**
  - Morning Energy, Evening Unwind, Deep Focus, Regional Discoveries, Language Favourites, Workout Energy, Late Night Thoughts, Weekend Vibes, Songs You Might Have Missed, and **New Independent Music** (renamed from "Recently Trending", because TuneMate has no trend data and won't claim it).
  - Generated **once per day per user, lazily** on first open, and stored in `daily_playlists`.
  - About 30–50% stays the same day to day (liked or completed tracks), and excluded tracks are never reused.
- **Insights page** (new route `#/insights`): total time, plays, top songs, top artists, genres, languages, regional distribution, active hours, weekly activity and monthly trend.
  - All of it is computed from `listening_events`. Counting starts the day events go live, and the page says so ("since 5 Dec 2026").
  - Charts are hand-rolled SVG (no chart library).
- **Monthly recap:** "Your November in Music" appears only for months with real data.

## 6. Offline downloads (your request; proposed as its own phase, after Phase 1)
- **Licensing gate:** download only tracks whose source allows it.
  - **Jamendo:** `audiodownload_allowed` (CC licence).
  - **Audius:** the artist's `is_downloadable` / `download` flag. Streaming-only Audius tracks stay streaming-only.
  - This needs a new `downloadable` and `license` field per track, filled by re-reading the sources.
- **How it works (no new APK, if spike S1 passes):**
  1. A Download button on tracks and playlists.
  2. The audio is fetched and stored in **Cache Storage** inside the app, along with the cover art and metadata in IndexedDB.
  3. The player plays the local copy when there is one, so it works offline, with lock-screen controls unchanged.
- **Downloads screen:** shows storage used, lets you remove items, and offers "download this playlist".
- **Spike S1 (must verify first, on the emulator):**
  - (a) CORS on Jamendo and Audius audio URLs, so the bytes can be read for storing. The fallback is a backend download proxy, which uses Render bandwidth.
  - (b) Whether the Capacitor WebView can **open the app with no internet**. With `server.url` remote, Android currently shows the bundled `offline.html`.

  If (b) fails, the fix is one native update: make `offline.html` a small "Downloads" player. **That needs one new APK** (v8). It's the only APK change in this whole plan.
- **Honest limits:**
  - Offline needs you to have opened the app online once after the update.
  - iOS Safari evicts storage more aggressively (iOS is web-only here).
  - The number of downloadable tracks depends on what artists allow. Expect a large share of Audius to be streaming-only.

## 7. Home and Profile (spread across phases)
- **Home order:**
  1. Greeting
  2. Up Next
  3. **Made Just For You**
  4. Continue Listening
  5. Daily Mixes
  6. Regional For You
  7. Explore India (map teaser card)
  8. Based on Your Hobbies
  9. New Independent Artists
  10. Recently Added
- **Clutter control:** sections without real data are hidden, and every row is a horizontal carousel in the existing card style.
- **Profile adds:**
  - age group, location, languages, genres, artists, regional and listening preferences, total listening time;
  - privacy controls: **Reset recommendations**, **Clear listening history** (with confirmation, deleting events), **Personalisation on/off**, and edit or remove each profile field.
- **Sharing stays as it is today:** shared playlists expose only the playlist name, tracks and cover. No age, location or history. This will be tested.

## Not proposed (and why)
- **"Trending" charts:** there is no real popularity or trend data across users, beyond Audius play counts for Audius tracks.
- **Collaborative filtering:** too few users for it to beat content-based scoring. The schema keeps events so it can be added later.
- **Automatic language detection from audio:** no reliable lightweight model, and it risks wrong labels. Tags come from evidence and review instead.
