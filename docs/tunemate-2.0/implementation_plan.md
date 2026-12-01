# Implementation plan

**Rule for every phase:** I stop after each phase and wait for your explicit approval. Each phase ends with:
- what was built and the files changed;
- DB and API changes;
- **actual** test output, plus screenshots (browser and emulator);
- limitations and how to verify;
- an update to `DEVLOG.md` and `project_explanation.md`.

**Baseline:** backend **329 passed** (2026-12-01, `~/.venvs/tunemate`).

## Before Phase 1: decisions and actions from you
| # | Item | Who |
|---|---|---|
| A1 | Set Neon `DATABASE_URL` on Render (otherwise all new user data is wiped on every wake) | You |
| A2 | Check the Jamendo developer dashboard: filtered queries return 0 for our client id (F1) | You |
| D1 | Under-18s: (a) allowed, with behaviour-based personalisation off, or (b) minimum age 18 | You |
| D2 | Map boundaries: OK to use datameet India states (official boundary, CC BY 4.0, credited)? | You |
| D3 | Where offline downloads go: proposed **Phase 1b**, right after Phase 1 | You |
| D4 | Approve dev-only test tooling: Vitest + @testing-library/react + jsdom (+ Playwright already used ad hoc) | You |

## Phases

### Phase 1: onboarding, preferences, listening events
- **Backend:**
  - `user_preferences` and `listening_events` tables;
  - `GET/PUT /me/preferences` (partial saves), `POST /me/listening-events` (batched, clamped, idempotent per client event id);
  - `DELETE /me/listening-history`, `POST /me/recommendations/reset`;
  - static reference data `GET /reference/regions/IN`, `/reference/languages`.
- **Frontend:**
  - the 4-step onboarding (progress, cards, searchable pickers, skip, resume);
  - Profile "Music preferences" and "Privacy" sections;
  - the player sends start, end, skip and seconds (with `navigator.sendBeacon` on page hide) and queues offline events.
- **Tests:** preferences CRUD and validation, partial save and resume, onboarding shows once, event validation, isolation (user B can't read or write A's), clear history, and the Vitest UI flow for onboarding.
- **APK:** none.

### Phase 1b: offline downloads (proposed placement)
- **Spike S1 first** (emulator and browser): CORS on Jamendo and Audius audio, and whether the WebView can open offline.
- **Backend:** `track_licenses` (downloadable, licence, attribution), filled by re-reading the sources for existing tracks.
- **Frontend:**
  - a download manager (Cache Storage for audio, IndexedDB for metadata and art);
  - Download buttons only on allowed tracks;
  - a Downloads screen with storage use and remove;
  - the player prefers the local copy.
- **APK:** only if S1(b) fails. Then a native offline screen, v8, overwriting `Downloads\TuneMate.apk`.

> **Status (2026-12-01):** all phases are done: 1, 1b (offline downloads), 2 and 3 (with a state grid in place of the map), 4, 5 and 6. See DEVLOG.

### Phase 2: the India map and regional metadata
- **Data:**
  - `track_tags` and `track_licenses`;
  - `scripts/curate_regional.py` (query, auto-reject, review CSV);
  - first curated batch ingested **only after you approve the CSV**.
- **Map:**
  - offline conversion of the boundary data to compact SVG JSON;
  - `RegionalMap` component (zoom to state, highlight, back, markers, preview card with real Play and Like; touch and mouse);
  - a new **Regional** nav item.
- **API:** `GET /regional/IN/states`, `GET /regional/IN/{region}/tracks`.
- **Tests:** tag rules (a language alone never sets a region), real per-state counts, only playable tracks returned, Vitest map tests (select state → zoom target and highlight, marker → preview → player called with the track), emulator touch run.

### Phase 3: regional discovery
- Language and style filters, combined search for songs, artists and states, a state page with carousels, paging, and "Explore India" on Home.
- **Tests:** filter combinations, search ranking, pagination, empty states.

### Phase 4: the recommender and Made Just For You
- `personalise.py` (hybrid scorer, config weights, MMR, discovery quota, reasons), `recommendation_runs`, `recommendation_feedback`.
- Home "Made Just For You" collections, "Why this song?" sheet, "Not for me".
- **Tests:** ranking unit tests on a synthetic catalogue (language match outranks mismatch; skipped tracks sink; region share capped; discovery quota met; cold start uses preferences only; reason equals the top contributing term), plus isolation.
- **Offline evaluation script:** coverage, diversity, novelty, against the current recommender.

### Phase 5: daily playlists and insights
- `daily_playlists` (stable per local date, keeps 30–50%, honours exclusions).
- `#/insights` with SVG charts, and the monthly recap (only months with data).
- **Tests:** deterministic per day, refresh rules, every statistic checked against hand-computed fixtures, recap hidden without data.

### Phase 6: integration and hardening
- Home reorder, a performance pass (lazy loading the map and regional data, query plans on Postgres), accessibility (keyboard map navigation, labels, contrast), and responsive checks at 360 / 768 / 1280 px.
- Emulator regression: background playback, lock screen, reminders, back and swipe, offline.
- A security review of all new endpoints, the full suite on SQLite and Postgres, and a final report.

## Risks and dependencies
| Risk | Likelihood | Impact | Mitigation |
|---|---|---|---|
| Too little legal Indian regional music on Jamendo or Audius | **High** | Regional map sparse | Show real counts; curation over time; highlight the states that have music; consider other CC sources later (needs your OK) |
| Audius search full of pirated film-song uploads | **High** | Legal exposure if ingested | Auto-reject rules plus human review; ingest only approved rows |
| Jamendo filtered API broken (F1) | Confirmed | No new Jamendo tracks | A2; the app still plays existing tracks |
| No persistent DB in production (F3) | Unknown | All 2.0 data lost on wake | A1 before Phase 1 ships |
| Wrong map boundary | Medium | Legal and reputational | D2: official-boundary dataset only |
| Under-18 data under the DPDP Act | Medium | Compliance | D1 |
| Offline launch impossible in the Capacitor remote-URL WebView | Medium | Needs APK v8 | Spike S1; a small native offline screen |
| CORS blocks storing audio | Medium | Needs a proxy (Render bandwidth) | Spike S1; proxy only for downloadable tracks |
| Render free tier CPU/RAM for per-user scoring | Low–Med | Slow Home | Vectorised NumPy over about 3.5k tracks (ms); cache per user per day |
| Feature creep on Home | Medium | Clutter | Hide data-less sections; carousels; keep the existing design tokens |

## Effort (rough)
| Phase | Size |
|---|---|
| 1 | M |
| 1b | M (+ APK if needed) |
| 2 | L (curation is the long pole) |
| 3 | M |
| 4 | L |
| 5 | M |
| 6 | M |
