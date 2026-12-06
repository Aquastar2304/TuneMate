## Missed features

The four reports cover almost everything. I checked the code directly and found only these small gaps.

### Profile "Recently played" stat tile
- What it does: shows how many tracks `api.recent()` returns. Tapping it goes to Home. There is no dedicated "Recently played" screen or route.
- Where: frontend/src/screens/Profile.jsx:124, 146 (`go: "home"`)
- Depends on: `GET /api/v1/library/recent`
- Note: frontend_screens says "each one navigates" but does not say this tile simply lands on Home.

### iOS home-screen icon
- What it does: `apple-touch-icon.png` is the icon iOS uses for "Add to Home Screen". It works alongside the iPhone hint in push.js.
- Where: frontend/public/apple-touch-icon.png (referenced from frontend/index.html)
- Depends on: nothing
- Note: the PWA manifest/icons feature lists only the 192 and 512 icons and favicon.

### Non-code design and marketing folders
- What it is: `UI/` (untracked in git, 31 files: "Image References", "Main Colour Platete", "Video References") and `Ads/` at the repo root. No report mentions them.
- Where: UI/, Ads/
- Depends on: nothing. They are reference material, not runtime features. Worth noting for a rebuild's visual direction.

### Native reminder "opened" listener (wiring detail)
- What it does: `onReminderOpened(handler)` subscribes to the `Reminders` plugin's `reminderOpened` event. It is a separate Capacitor `addListener` call, alongside `App.backButton` and `NativePlayer.remote`.
- Where: frontend/src/reminders.js:95-101 (consumed at App.jsx ~221-237)
- Depends on: ReminderPlugin.java `notifyListeners(..., true)`
- Note: this is covered as a feature, but the native-call inventory should list it. The full list of JS-to-native calls is:
  - `App.backButton` (listener) and `App.minimizeApp`
  - `NativePlayer.update` and the `NativePlayer` `remote` listener
  - `Reminders.permission`, `Reminders.requestPermission`, `Reminders.schedule`
  - the `Reminders` `reminderOpened` listener

## Corrections

1. **Backend route total is 77, not 69.** The decorators give 77, including `/health`. The backend report's own per-group counts also add up to 77: 1 health + 16 auth + 5 hobbies + 3 playlists + 2 tracks + 2 feedback + 4 catalogue + 15 library + 1 shared + 15 me + 1 reference + 4 regional + 2 internal + 6 recordings. Every route in backend/app is listed in the table; none is missing. Routers are mounted only through the loop at backend/app/main.py:163-171, and nothing uses `add_api_route`.
2. **`tm-last-idx` is write-only.** It is written at frontend/src/navigation.js:133, 147, 163 and 271, but `store.get` is called only for `tm-scroll` (:289) and entry state (:346). The native_persistence report has this right. frontend_screens lists it as a dependency of the hash router, which suggests it is read.
3. **No `sendBeacon` anywhere.** docs_tests (from database_changes / implementation_plan) says "sendBeacon on page hide". The code uses `fetch(..., {keepalive})` instead (frontend/src/api.js:70-82, 233-234). grep finds no `sendBeacon` in frontend/src.
4. **NLP thresholds: the docs are stale, the code is right.** docs_tests quotes 0.45 for the SBERT similarity filter and 0.35 for the mood floor. The code has `SIMILARITY_THRESHOLD = 0.60` (backend/app/extract.py:34) and `MOOD_THRESHOLD = 0.30` (backend/app/mood.py:37), which matches the backend report.
5. **Frontend test counts (counted `it(`/`test(` calls):**

   | File | Reported | Actual |
   |---|---|---|
   | offline/downloads.test.js | 15 (native_persistence); frontend_screens' 13 is correct | 13 |
   | record/dsp.test.js | 14 | 15 |
   | displayOrder.test.js | 7 | 10 |
   | navigation.test.jsx | – | 14 |
   | round3.test.jsx | – | 10 |

   The others match: listening 15, record 16, Browse 5, Insights 8, Mix 5, Onboarding 10, Regional 11, DownloadButton 5, art 7.
6. **Onboarding step count is inconsistent between server and client.** The server has `ONBOARDING_STEPS = 4` (backend/app/preferences.py:164). `/reference` returns `onboarding_steps: 4` and PATCH accepts `onboarding_step` 0-4 (schemas.py:477-478). The client `STEPS` has only 3 entries (frontend/src/screens/Onboarding.jsx:25). docs_tests notes "proposed 4, implemented 3", but a rebuild should know the backend constant is still 4.
7. **Small clarification on the sw.js feedback URL.** It is the only relative API call: `fetch("/api/v1/feedback/notification")` at frontend/public/sw.js:121. sw.js handles only `install`, `activate`, `fetch`, `push`, `notificationclick` and `message` (`TOKEN` only). It sends only `OPEN_PLAYLIST` to pages. No other message types exist.

## Confirmed complete areas

- **Backend routes:** all 77 are covered, with correct paths and methods (backend/app/routers.py, backend/app/recordings.py:172-173 prefixes `/me/recordings` and `/recordings`, backend/app/main.py:174).
- **App.jsx route switch:** every case is covered: search, browse, genre, record, recordings, notifications, mood, ai, hobby, library, mix, insights, downloads, liked, playlist, regional, profile, input, review, and the default Home (App.jsx:388-480). `shared` is handled outside the switch.
- **`go()` targets:** every one has a matching case: ai, browse, downloads, genre, hobby, input, insights, library, liked, mix, mood, notifications, playlist, profile, recordings, regional, review, search. `back("home")` relies on the default branch.
- **localStorage keys:** all covered: `tunemate.token`, `tunemate.volume`, `tunemate.hideReminders`, `tunemate.record.countdown`, `tm-last-route`, `tm-listen-queue`, `tm-reminders-off`, `tm-notify-later:<uid>`, and the `__tm_probe` probe.
- **sessionStorage keys:** all covered: `tm-intro`, `tm-last-idx`, `tm-scroll`, `tm-entry:*`. The only `sessionStorage.clear` is in test setup.
- **IndexedDB:** both databases are covered: `tunemate-offline` (offline/downloads.js:286-292) and `tunemate-record` (record/library.js:10-16).
- **Java `@PluginMethod`s:** all 5 are covered: `NativePlayer.update`, `NativePlayer.stop` (unused by the web), `Reminders.permission`, `requestPermission`, `schedule`.
- **api.js methods:** every one maps to a feature in the findings. The ones with no UI caller are correctly listed: `register`, `removeHobby` (duplicates `deleteHobby`, api.js:154 vs 170), `feedback`, `regionalSearch`, `streamUrl`. `addToPlaylist` is used by AddSongs.jsx:57 and AddToPlaylist.jsx:27.
- **Cold-start `?playlist=` gap:** confirmed. Nothing in frontend/src reads `location.search`; the only `URLSearchParams` use builds API queries at api.js:184 and 241.
- **Scheduler constants:** confirmed `TICK_MINUTES = 5`, `DAILY_CAP = 6`, `DISMISSAL_COOLDOWN_HOURS = 2` (backend/app/scheduler.py:30-32). Keepalive cron is `* * * * *` (keepalive/wrangler.toml:8).
- **Notifications:** the "recap waits until day 28" rule is confirmed (backend/app/notify.py:67). Title, body and key caps are 140/300/120 (notify.py:35).
- **Daily playlists:** the 10 kinds, `SIZE = 20`, `MIN_TRACKS = 8`, 0.5/0.4 carry-over, and Weekend Vibes weekends-only are confirmed (backend/app/daily.py:29-61).
- **Made Just For You:** the collection keys are new_on_tunemate, daily_mix, regional_favourites, language_mix, mood_today, discovery_mix, all_time_favourites, activity_mix, throwback, hidden_gems, and the rest (backend/app/personalise.py:676-848). `MMR_LAMBDA = 0.78` (:70). The weights match.
- **Covered and consistent with the code:**
  - feature flags: personalisation on/effective/locked, under-18 lock, email verification flag on `/health`
  - onboarding steps and preference fields, insights metrics, regional data (IN only)
  - share links (token 8-64 chars, routers.py:965), avatar and phone, sleep timer, downloads, recordings, keepalive
  - the dual DB engine and `app_meta`