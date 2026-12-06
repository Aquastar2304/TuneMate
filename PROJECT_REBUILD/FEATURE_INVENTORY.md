# TuneMate rebuild: Feature Inventory

- **Date:** 2026-12-06
- **Status:** Stage 1 — investigation, no code changed
- **Purpose:** a complete list of everything TuneMate does today, so that nothing is lost in the rebuild.

## How to read this document

- Section 2 is a short picture of how the app is built today. Section 3 lists the structural problems that make the current Android app fragile.
- Section 4 lists every screen and overlay that exists today. It also lists the screens the rebuild brief names that do **not** exist yet. Those are decisions for Stage 2.
- Section 5 is the main inventory. Each feature has an id (F-001 ...) and six fixed fields. Features F-133 to F-137 were added after a completeness review; they sit in the group they belong to, so the numbers are not in order inside those groups. Existing ids were not renumbered, so references to them elsewhere stay valid.
  - **What it does**
  - **Where it is now** (file:line, endpoints)
  - **Depends on**
  - **Must preserve** (rules, numbers and wording a rebuild must keep)
  - **New implementation** (architecture-neutral). It names the owning layer: UI, Navigation, Playback, Notification, Auth, API, Persistence or Android native. It also says whether the backend is *reused as is*, *needs a change*, or is *not involved*.
  - **How it will be tested** (automated tests that carry over or need writing, plus a device check)
- Sections 6-9 cover data that must survive, the API contract, the existing tests and the open questions.

**Path conventions**
- `backend/app/...`, `frontend/src/...`, `frontend/public/...`, `mobile/...`, `keepalive/...` are relative to the repo root (`C:/Users/sohan/OneDrive/Documents/Projects/Project Tune`).
- When a path is given without a top folder, the area makes it clear. For example, `App.jsx` means `frontend/src/App.jsx` and `routers.py` means `backend/app/routers.py`.
- Line numbers come from the research reports in `PROJECT_REBUILD/research/` (01-04). Where those disagree, the completeness critic (08) wins.

**Sources:** research/01-backend.md, 02-frontend-screens-navigation-player.md, 03-persistence-android-push.md, 04-docs-tests-history.md and 08-completeness-critic.md. I also spot-checked `mobile/capacitor.config.json`, the `App.jsx` route switch (lines 388-480) and `Onboarding.jsx:25`.

---

## 2. Current architecture at a glance

| Part | What it is | Key facts | Where |
|---|---|---|---|
| **Backend** | FastAPI (Python 3.11) in a Docker image on Render's free tier (`tunemate-oeko.onrender.com`) | <ul><li>**77 routes**: 76 under `/api/v1` plus `/health`. FastAPI's automatic OpenAPI docs routes are also outside the prefix (F-137).</li><li>The Render disk is wiped on every redeploy **and on every wake**, so nothing may be stored on disk.</li><li>spaCy `en_core_web_sm` and SBERT `all-MiniLM-L6-v2` are baked into the image and loaded once at boot.</li><li>About 512 MB of memory.</li><li>There is no in-process scheduler.</li></ul> | backend/app/main.py:32-85 (boot), :163-171 (router loop), :174-190 (`/health`); backend/Dockerfile |
| **Database** | Neon Postgres in production, SQLite locally and in tests | <ul><li>Written once in the SQLite dialect and translated for Postgres on the fly.</li><li>27 tables in the schema files, plus `app_meta`, which is created at runtime.</li><li>Only additive `CREATE TABLE IF NOT EXISTS` changes are allowed.</li><li>Neon needs `sslmode=require` in DATABASE_URL.</li></ul> | backend/app/db.py:33-216; backend/app/schema.sql, schema_postgres.sql; backend/app/regional.py:59-60 |
| **Web frontend** | React 18 + Vite static build on Cloudflare Pages (`https://tunemate-web.pages.dev`) | <ul><li>Hash router (`#/name/id/extra`).</li><li>One `<audio>` element is the playback engine.</li><li>Runtime dependencies are only react, react-dom, lucide-react and @fontsource/fredoka.</li><li>Built with `VITE_API_BASE`.</li><li>A service worker handles the app-shell cache and web push; it needs HTTPS.</li><li>Hash routing means the host needs no SPA rewrite rules.</li><li>No state-management, map or chart library is used (charts are hand-drawn SVG).</li></ul> | frontend/src/App.jsx:388-480 (route switch), navigation.js, player/PlayerProvider.jsx, public/sw.js |
| **Android app** | Capacitor 8.6.0 shell, `com.tunemate.app`, versionCode 7 | <ul><li>The WebView loads the **remote** site `https://tunemate-web.pages.dev` (`server.url`), with `errorPath: offline.html`.</li><li>UI changes therefore ship without a new APK.</li><li>Native parts: the `NativePlayer` plugin plus `PlaybackService` (a media notification that only *mirrors* the web player), the `Reminders` plugin (exact alarms, boot receiver) and `@capacitor/app` (back button, minimise).</li><li>The page uses no Capacitor JS package. It calls the injected `window.Capacitor` bridge. `@capacitor/app` 8.1.2 is the only npm plugin in the shell.</li><li>`androidScheme: "https"` (capacitor.config.json:7) decides the WebView origin scheme, which matters for the §6 data migration.</li><li>`mobile/www/index.html` is only a meta-refresh to the live site.</li></ul> | mobile/capacitor.config.json:5-9; mobile/android/app/src/main/java/com/tunemate/app/MainActivity.java:14-23, NativePlayerPlugin.java, PlaybackService.java, ReminderPlugin.java, Reminders.java, ReminderReceiver.java; AndroidManifest.xml |
| **Keepalive Worker** | Cloudflare Worker with cron `* * * * *` | <ul><li>Every minute it calls `GET /health` (keeps Render awake) and `POST /api/v1/internal/tick` with `X-Tick-Secret` (the web-push reminder pass).</li><li>Any HTTP request to the Worker also runs a pass.</li></ul> | keepalive/src/index.js:14-51; keepalive/wrangler.toml:8 |
| **Music sources** | No Spotify | <ul><li>Kaggle/HF Spotify Tracks dataset: audio features only, no audio.</li><li>Jamendo (Creative Commons): stream and download.</li><li>Audius: stream; download only when the artist allows it.</li><li>Reviewed regional catalogue: 708 Indian recordings from Wikimedia Commons and the Internet Archive, downloadable unless flagged.</li><li>The app must stay non-commercial because some items are NC or ND.</li></ul> | backend/data/seed/tracks.csv.gz, backend/data/regional/tracks.json, backend/data/audius_rights.json; research/04 §3 |
| **Email / SMS** | Brevo HTTPS API, or SMTP as a fallback; Twilio Verify for SMS and voice | Used only for sign-up and sign-in codes and for phone linking | backend/app/mailer.py, backend/app/twilio_verify.py |

**JS → native calls (complete list, from research/08)**
- `App.backButton` (listener) and `App.minimizeApp`
- `NativePlayer.update` and the `NativePlayer` `remote` listener. `NativePlayer.stop` exists but is never called.
- `Reminders.permission`, `Reminders.requestPermission`, `Reminders.schedule`
- the `Reminders` `reminderOpened` listener

---

## 3. Known structural problems of the current app

This section is evidence only, taken from research/03 §6 and research/02 §5.

1. **The app is a remote website inside a WebView.**
   - The Android app is the live Pages site (`capacitor.config.json:5-9`). With no network it shows `offline.html` ("needs the internet to stream music"), unless the service-worker cache serves the shell first.
   - Which of the two wins has never been checked: DEVLOG line 119 says the flight-mode case was "Not checked".
   - The native bridge is exposed to any page at that origin, and `res/xml/config.xml` has `<access origin="*"/>`.
   - There is no version handshake between web and APK. The web only probes whether a plugin exists ("update-app" state, `push.js:32-34`; `reminders.js:22-28`).
2. **Web `<audio>` is the real engine; native only mirrors it.**
   - `PlaybackService` plays nothing. It shows title, artist, cover and a playing flag (`PlaybackService.java:112-138`), with `PLAYBACK_POSITION_UNKNOWN`, so there is no seek bar or position.
   - Play and pause both send `toggle` (`:65-73`), which can invert the state when the two sides are out of sync.
   - The service is started through `startForegroundService` only when `playing=true`. A start from the background can throw `ForegroundServiceStartNotAllowedException` on Android 12+, and nothing catches it (`NativePlayerPlugin.java:47-57`).
   - When paused, the service leaves the foreground, so the process can be killed. `onTaskRemoved` stops everything.
   - `NativePlayer.stop` is never called, so sign-out leaves the notification behind. There is no native audio-focus handling.
   - Both the web `navigator.mediaSession` and the native `MediaSessionCompat` are set.
   - The notification permission is requested two ways: raw request code 7001 and the Capacitor alias.
3. **Back is built from hash history, a dismiss stack and a scrim heuristic.**
   - `back()` (`navigation.js:207-240`) works in this order: close the top `useDismiss` popup; otherwise click the last `.scrim`; then click a button whose text matches `close|cancel|not now|skip|done|no` (`:100-109`); then `history.back()` if `idx>0`; otherwise replace the entry with the fallback.
   - A 300 ms de-duplication (`BACK_GAP`) guards against the system gesture and the edge swipe both firing.
   - The `backButton` listener is mounted only inside the signed-in Workspace (`App.jsx:74-84`). On the Waking, Auth and OfflineApp screens, Capacitor's default Back applies, and what it does is unclear.
   - The queue popup, sleep menu and profile menu are not closed by Back. `AddToPlaylist` is not an `Overlay`, so it depends on the scrim fallback and does not block the edge swipe.
4. **Last-route restore instead of real state restore.**
   - Only the hash is saved (`tm-last-route`, `navigation.js:47-57`). On restore, `idx` resets to 0, so the first Back swaps the screen for Home.
   - The player queue, track and position are not persisted; only the volume is. A process kill loses playback.
   - Reloading on `#/review` shows a spinner forever, because the analysis is held only in memory (`App.jsx:475-479`).
5. **The `?playlist=` cold-start gap.** A web-push tap with no open window opens `/?playlist=<id>` (`sw.js:134-141`). Nothing in `frontend/src` reads `location.search` (confirmed by research/08), so the user lands on the last route or Home. The "Play" action never autoplays.
6. **Native reminder taps are delayed.** They are retained (`notifyListeners(..., true)`), but they are handled only after `api.me()` resolves and the Workspace mounts.
7. **Navigation state lives in sessionStorage and in memory.**
   - `tm-scroll` and `tm-entry:*` are per WebView session.
   - `tm-last-idx` is written but never read (`navigation.js:133,147,163,271`).
   - The service-worker token lives only in memory (`sw.js:149-158`), so it is null after the worker restarts.
8. **All data is bound to the origin.** The token, the downloads IndexedDB and the recording drafts live under the `https://tunemate-web.pages.dev` origin inside the WebView. Any change of origin starts from empty storage: bundling the assets locally (Capacitor default `https://localhost`) or changing the domain. `android:allowBackup="true"` means this data can also end up in Android backups.
9. **Cold start depends on a server that sleeps.** Render's free tier sleeps. `waitForServer` polls `/health` for up to 150 s (`api.js:44-67`), so the first open can take 60 s or more.
10. **Native reminders sit outside the server rules.**
    - They skip quiet hours, the daily cap and the dismissal cooldown, and they send no acceptance feedback.
    - They use the device timezone, not `users.timezone`.
    - **They are not cleared on sign-out** (`App.jsx:701-712`).
    - They are re-scheduled only while the app is open.
    - `USE_EXACT_ALARM` is a Play-restricted permission. On API 31-32 the alarms fall back to inexact.
11. **Service-worker feedback probably hits the wrong host.**
    - `sw.js:121` posts to the **relative** URL `/api/v1/feedback/notification`. Production uses a Render `VITE_API_BASE` and has no Pages proxy, so this call likely reaches Pages, not the API. This is unconfirmed.
    - The `push` handler calls `event.data.json()` with no null guard.
12. **Stale leftovers:**
    - the TWA `assetlinks.json` for `dev.pages.tunemate_web.twa`;
    - the `_headers` comment about TWA;
    - the unused FileProvider;
    - `custom_url_scheme` with no intent filter;
    - the "every 5 minutes" comments in the keepalive Worker (it runs every minute);
    - the different `theme-color` values: `index.html` #09090b vs manifest #121016;
    - `current_architecture.md` still says "Frontend tests: none" and "No audio caching"; both are out of date (there are 144 frontend tests and offline downloads exist).

---

## 4. Screen inventory

### 4.1 Routes that exist today

The route switch is `App.jsx:388-480`. Unknown names fall through to Home.

| Hash | Component (file) | Purpose | Back fallback / notes |
|---|---|---|---|
| `#/` (default) | `Home` (screens/Home.jsx) | Personal landing page; each section shows only when it has content | Root. On Android, Back here minimises the app |
| `#/search` | `SearchResults` → `Browse` (screens/Search.jsx, Browse.jsx) | Empty query shows Browse | Reached by focusing the top SearchBar |
| `#/search/<words>` | `SearchResults` → `Results` | Live results while typing | Typing uses `replace()`, so no history entries are added |
| `#/browse` | Same component; shows Browse | Regional by language, moods, activities, genres | — |
| `#/genre/<genre>` | `SearchResults initialGenre` | Songs in one genre, with genre chips | — |
| `#/mood/<mood>/<label>` | `MoodView` (screens/MoodView.jsx) | Mood or activity track list | `back("browse")` |
| `#/record` | `Record` (screens/Record.jsx) | Microphone recording | `BackGuard` while recording |
| `#/recordings` | `RecordedSongs` (screens/RecordedSongs.jsx) | Your saved recordings | `back("library")` |
| `#/notifications` | `Notifications` (screens/Notifications.jsx) | In-app notification list | — |
| `#/ai` | `Recommendations` (screens/Recommendations.jsx) | Hobby cards ("For you" tab) | — |
| `#/hobby/<playlistId>` | `HobbyPlaylist` (screens/HobbyPlaylist.jsx) | One hobby's generated playlist | `back("ai")` |
| `#/library` | `Library` (screens/Library.jsx) | Liked, Downloads, Recorded Songs, playlists | — |
| `#/mix/reco:<key>` / `#/mix/daily:<kind>` | `Mix` (screens/Mix.jsx) | One personal mix or daily playlist | `back("home")` |
| `#/insights` | `Insights` → Overview (screens/Insights.jsx) | Listening stats | — |
| `#/insights/<YYYY-MM>` | `Insights` → Recap | Monthly recap | "All insights" goes forward |
| `#/downloads` | `Downloads` (screens/Downloads.jsx) | Songs saved on this device | — |
| `#/liked` | `LikedSongs` (screens/LikedSongs.jsx) | Liked songs | — |
| `#/playlist/<id>` | `UserPlaylist` (screens/UserPlaylist.jsx) | Hand-made playlist | `back("library")` |
| `#/playlist/<id>/add` | `UserPlaylist` + opens AddSongs once | Right after creating a playlist | `back("library")` |
| `#/regional` | `Regional` (screens/Regional.jsx) | India: states, languages, styles | — |
| `#/regional/<IN-XX>` | `Regional` state page | One state | "All of India" goes forward |
| `#/regional/<state or empty>/<lang>` | `Regional` with a language filter | e.g. `#/regional//hi` | The empty id must stay `""` |
| `#/profile` | `Profile` + `ProfilePreferences` | Avatar, name, stats, preferences, privacy, reminders, settings | — |
| `#/input` | `HobbyInput` (screens/HobbyInput.jsx) | Describe your routine | — |
| `#/review` | `Review` (screens/Review.jsx) | Correct the extracted hobbies | Spinner forever after a reload |
| `#/shared/<token>` | `SharedPlaylist` (screens/SharedPlaylist.jsx) | Public read-only playlist, outside the Workspace | Never stored as the last route |

**States outside the router** (`App.jsx:670-823`):
- `OfflineApp`: Downloads plus the player only.
- `Waking` / server check.
- Server down.
- `Auth` when signed out.
- The `Loading "Loading TuneMate"` boot state.

### 4.2 Overlays, dialogs, sheets and popups

| Overlay | File | Opened by | Back / dismiss |
|---|---|---|---|
| Confirm | components/Bits.jsx:96-116 | Deletes, clears, resets, discards | Overlay, `onCancel` |
| NameDialog | Bits.jsx:134-166 | Create Playlist, Rename recording | Overlay |
| AddToPlaylist | components/AddToPlaylist.jsx:10-140 | Row "add to playlist" button (wide screens) | **Not an Overlay**; Back reaches it through the scrim fallback |
| AddSongs sheet | components/AddSongs.jsx:10-122 | UserPlaylist "Add songs", `/add` | Overlay; bottom sheet on phones |
| ImageCrop | components/ImageCrop.jsx:13-117 | Playlist cover (400 px square), avatar (256 px round) | Overlay |
| WhySheet ("Why this song?") | components/MixParts.jsx:65-125 | Reason chip on Mix rows | Overlay |
| ShareDialog | screens/UserPlaylist.jsx:21-115 | Share | Overlay |
| Onboarding (first run / edit) and the "All set" screen | screens/Onboarding.jsx:358-434 | Not complete / Profile "Edit" | First run: Back goes to the previous step; on step 0 Back is swallowed |
| Notify prompt "Get hobby reminders?" | App.jsx:527-542 | 900 ms after load | Overlay |
| Recording "More" sheet / Details | screens/RecordedSongs.jsx:22-71 | More | Overlay |
| Record BackGuard | Record.jsx:50-55 | While recording or counting down | `useDismiss`, no visual |
| Queue popup (mini player) | components/Player.jsx:126-135 | Queue button (desktop) | Not closed by Back |
| Sleep timer menu | Player.jsx:27-48; FullPlayer.jsx:107 | Moon button | Not in history |
| Profile menu | Profile.jsx:36-80 | Avatar | Click outside or Escape; not closed by Back |
| Full-screen player | components/FullPlayer.jsx | Mini player, Maximise | Its own history entry |
| Now-playing panel | components/NowPlayingPanel.jsx | Desktop right column (hidden at ≤1180 px) | Toggle |
| Drag-to-bin layer | components/DragToBin.jsx:95-106 | Long press on a hobby card | Blocks the edge swipe |
| DownloadButton "why" bubble | components/DownloadButton.jsx:31-44 | Tap a disabled download in the players | Disappears after 3.2 s |
| Toast | App.jsx:592-597 | `showToast` | 4.5 s, tap to dismiss |

### 4.3 Screens named in the rebuild brief that do NOT exist today

These are **decisions for Stage 2**. None of them exists as a screen today.

| Brief screen | What exists today instead | Decision needed |
|---|---|---|
| Explore | Removed in an earlier round (commits d1b76e2, 4cb73ac). Browse now lives inside Search (`#/search` with an empty query, `#/browse`), and Regional has its own tab | Bring back a separate Explore, or keep Browse inside Search? |
| Albums | None. There is no album data in the catalogue, and search has no album section (`/catalogue/search/all` returns tracks, artists, genres and playlists; test_library.py "no album group") | Needs a data source first. Albums cannot be invented without one |
| Artists | No artist screen. Search returns up to 8 artist *names* (`routers.py:794-815`); Insights shows top artists | Add an artist page built from catalogue data? |
| Recently Played (dedicated screen) | Only the Profile "Recently played" stat tile (`Profile.jsx:124,146`), which counts `api.recent()` and **navigates to Home**, plus Home "Jump back in" (up to 8 items) | Add a screen backed by `GET /library/recent` (limit up to 50)? |
| Queue (standalone screen) | The queue lives inside the full player (art/queue toggle), the desktop mini-player popup and the now-playing panel "Next up" (3 items) | Make it a full screen or route? |
| Settings | Lives inside Profile: timezone, phone, reminders, privacy, sign out (`Profile.jsx:267-436`, `ProfilePreferences.jsx`) | Split it out into a Settings screen? |

---

## 5. Feature inventory

### 5.1 Accounts & auth

#### F-001 Email + password sign-up with email-code verification
- **What it does:**
  - When mail is configured: a two-step sign-up. `register/start` stores a pending sign-up and emails a 6-digit code; `register/verify` creates the account; `register/resend` sends a new code.
  - When mail is off: `register/start` creates the account at once.
  - The one-step `POST /auth/register` also exists. It has no UI caller (`api.register`) and returns 403 while mail is on.
- **Where it is now:** backend/app/routers.py:87-238; db.py:278-339; mailer.py:39-65; frontend/src/api.js:130-140; screens/Auth.jsx; App.jsx:741-747.
- **Depends on:** tables `users`, `pending_signups`; env BREVO_API_KEY/MAIL_FROM or SMTP_*; JWT_SECRET (the code HMAC key).
- **Must preserve:**
  - Status 202 when a code is sent, 201 with a token when mail is off.
  - The code is valid 10 minutes, allows 5 attempts, and can be resent after 30 s. The error message says "N tries left".
  - The code is stored only as an HMAC. A mail failure deletes the pending row.
  - Password 8-128 chars; display name 1-80.
  - Default timezone `Asia/Kolkata`; the client sends `browserTimezone()`.
  - Error codes `EMAIL_TAKEN`, `TOO_SOON`, `EMAIL_NOT_SENT`, `CODE_EXPIRED`, `CODE_INVALID`, `TOO_MANY_ATTEMPTS`, `VERIFICATION_REQUIRED`.
  - Email subject `"<code> is your TuneMate code"` for sign-up (sign-in emails use a different subject; see F-127).
  - Known inconsistency: one-step `/register` does not lower-case the email (`routers.py:227-235`).
- **New implementation:** Auth + UI. Backend reused as is.
- **How it will be tested:** backend tests/test_otp.py (10) and test_api.py register tests carry over. New client test: the sign-up form leads to the code step, then a token. Device: sign up on a phone with a real emailed code.

#### F-002 Sign-in methods discovery
- **What it does:** tells the client which sign-in options exist. `password` is always true; `email_code` and `phone_code` depend on configuration.
- **Where it is now:** routers.py:283-286; api.js:142; Auth.jsx:29-32, 173-178; Profile.jsx PhoneSetting.
- **Depends on:** mailer and Twilio env vars.
- **Must preserve:** "Sign in with a code instead" shows only if `email_code` or `phone_code` is true. Phone settings show only if `phone_code` is true.
- **New implementation:** Auth + UI. Backend reused as is.
- **How it will be tested:** tests/test_code_login.py::test_methods_report_what_is_configured. New UI test: the option is hidden when the server reports false.

#### F-003 Password login
- **What it does:** checks the bcrypt hash and returns a JWT plus the user.
- **Where it is now:** routers.py:441-452; security.py:17-18 (`ALGORITHM = "HS256"`, `BCRYPT_ROUNDS = 12`), 60-97; api.js `login`; App.jsx:717-747 (`authCall` waits up to 90 s for the server).
- **Depends on:** `users`; JWT_SECRET, JWT_EXPIRY_HOURS (168).
- **Must preserve:**
  - An unknown email and a wrong password give the same error: 401 `INVALID_CREDENTIALS`.
  - bcrypt cost 12. HS256 with `sub` as a string.
  - A `TIMEOUT` shows "The server is still starting…".
- **New implementation:** Auth. Backend reused as is.
- **How it will be tested:** test_api.py::test_login_works_and_wrong_passwords_do_not, test_an_unknown_email_gives_the_same_error_as_a_wrong_password. Device: log in on a cold server.

#### F-004 Passwordless code sign-in (email / SMS / voice call)
- **What it does:** sends a one-time code and signs in with it. Email codes are generated and checked locally; phone codes go through Twilio Verify.
- **Where it is now:** routers.py:241-370; twilio_verify.py:40-93; db.py:388-414; api.js:144-146; Auth.jsx:232-421 (CodeStep and chooser).
- **Depends on:** `login_codes`, `user_phones`; Brevo/SMTP; TWILIO_ACCOUNT_SID / AUTH_TOKEN / VERIFY_SID.
- **Must preserve:**
  - The answer is the same whether or not the account exists, and nothing is sent to unknown addresses.
  - The destination is masked (`a**@domain`, `+91 ***** 43210`).
  - `resend_after` 30 s; `expires_in` 600 s; lockout after 5 wrong tries.
  - Phone sign-in works only for a verified linked phone.
  - Phone normalisation: 10 digits → +91, `00` → `+`, a leading 0 is dropped, the result must match E.164 `^\+[1-9]\d{7,14}$`.
  - Error codes `CODES_OFF` 503, `CODE_NOT_SENT` 502, `EMAIL_NOT_SENT` 502, `EMAIL_REQUIRED` 422 ("Enter your email." / "Enter your email or phone."), `PHONE_INVALID` 422, `TOO_SOON` 429.
  - Request limits: `code` 4-10 digits; `phone` ≤24 chars; channel `email|sms|call`.
  - `login_codes` housekeeping: rows more than a day past expiry are purged on each save; resends are paced per key (`TOO_SOON` with the seconds left).
- **New implementation:** Auth + UI. Backend reused as is.
- **How it will be tested:** tests/test_code_login.py (12). Device: SMS code sign-in on a real phone, where Twilio is configured.

#### F-005 Auth screen interactions
- **What it does:**
  - Sign in / Create account tabs and a show/hide password toggle.
  - Code chooser: Email / Phone tabs when both are offered; buttons "Email me a code", "Text me" and "Call me"; "Back" and "Password instead" links.
  - The code step has 6 boxes: auto-advance, paste and autofill handling, Backspace and arrow keys.
  - It submits by itself once all 6 digits are in, with a guard against resubmitting the same code. A wrong code clears the boxes.
  - Resend countdown; "A new code is on its way."
  - Error shake; drifting orbs and equaliser backdrop; a rotating word every 2.4 s. The other Auth animations are listed in F-112.
- **Where it is now:** screens/Auth.jsx:17-20, 51-53, 71-421; screens/auth.css.
- **Depends on:** F-001 to F-004 endpoints.
- **Must preserve:** auto-submit with the duplicate guard; the countdown comes from `resend_after` (default 30); the error is re-keyed so the animation replays.
- **New implementation:** UI. Backend not involved.
- **How it will be tested:** new UI tests (there are no frontend Auth tests today): paste a 6-digit code → one verify call; a wrong code clears the boxes. Device: SMS autofill on Android.

#### F-006 Session token and current user
- **What it does:**
  - The Bearer JWT dependency plus `GET /auth/me`.
  - The client stores the token and attaches it to every call and upload.
  - Workspace boot loads `me`, hobbies, playlists, user playlists and likes.
- **Where it is now:** routers.py:63-83, 455-457; security.py:44-57, 73-97; api.js:9, 25-30, 83-86, 296; App.jsx:147-169.
- **Depends on:** localStorage `tunemate.token`; JWT_SECRET (if unset, a random per-process key signs everyone out at each restart; `/health.jwt_secret_set` reports it).
- **Must preserve:**
  - `UserOut` = {id, email, display_name, timezone, created_at, phone, avatar, push_enabled, onboarding_completed}.
  - Error codes `NOT_AUTHENTICATED`, `INVALID_TOKEN`, `TOKEN_EXPIRED`, `USER_NOT_FOUND`.
  - 7-day expiry. No refresh tokens, no revocation, no logout endpoint.
  - `tokenOwner` decodes `sub` without verifying it; the downloads and the listening queue are keyed on it.
  - Rotating JWT_SECRET invalidates tokens, email-code HMACs and recording links together.
- **New implementation:** Auth + Persistence. Backend reused as is. The token must be carried over from the old origin (see §6).
- **How it will be tested:** test_api.py::test_me_returns_the_caller, test_protected_routes_need_a_token, test_a_garbage_token_is_rejected. Device: kill the app, reopen it, and check you are still signed in. Upgrade test from the old APK.

#### F-007 Session-ended handling and sign-out
- **What it does:**
  - A 401 or a `SESSION_ENDED` code signs out with "Your session ended. Please sign in again."
  - Sign-out clears the token and the API cache, removes `tm-last-route` and every `tm-notify-later:*`, and sets the hash to "".
  - An optional reason is shown on the Auth screen.
- **Where it is now:** App.jsx:147-169, 702-713; api.js:13-30.
- **Depends on:** localStorage keys listed above.
- **Must preserve:** the reason text. Downloads switch owner on sign-out (F-094).
- **Known gaps:** sign-out does **not** clear native reminders and does **not** call `NativePlayer.stop`. The rebuild should fix both.
- **New implementation:** Auth + Persistence + Android native. Backend not involved.
- **How it will be tested:** new unit test: a 401 on boot → signed out with the reason. Device: sign out, then confirm the previous account's reminders and media notification are gone.

#### F-008 Phone number on the account
- **What it does:** link, verify and unlink one E.164 phone per account.
- **Where it is now:** routers.py:374-418, 435-438; api.js:148-151; Profile.jsx:347-436 (PhoneSetting).
- **Depends on:** `user_phones`, `login_codes` (key `link:<uid>:<phone>`), Twilio.
- **Must preserve:**
  - One phone per account and one account per phone (409 `PHONE_TAKEN`).
  - Ownership is re-checked at verify time.
  - Known leniency: a wrong code keeps decrementing to 0 instead of deleting the row.
- **New implementation:** Auth + UI (inside Profile/Settings). Backend reused as is.
- **How it will be tested:** test_code_login.py phone tests. Device: link and remove a number.

#### F-009 Profile edit (name, timezone)
- **What it does:** changes the display name and the IANA timezone. Email and password cannot be changed.
- **Where it is now:** routers.py:460-467; schemas.py:77-107; db.py:422-430; Profile.jsx:127-139, 166-181 (name, max 80); timezone select from 11 zones plus the user's own if it is missing.
- **Depends on:** `users`.
- **Must preserve:** the name is trimmed and must not be blank; the timezone must be valid. The timezone drives reminders, mixes, the daily-playlist day, insights and `local_hour`.
- **New implementation:** UI + API. Backend reused as is.
- **How it will be tested:** test_preferences.py rename and timezone tests; test_library.py profile tests.

#### F-010 Profile picture (avatar)
- **What it does:** pick a photo, crop it to a 256 px circle (ImageCrop, F-135), upload it as a data URL, or remove it.
- **Where it is now:** routers.py:421-432; db.py:342-359; Profile.jsx:107-122, 151-195; components/ImageCrop.jsx.
- **Depends on:** `user_avatars`.
- **Must preserve:**
  - jpeg/png/webp only, no SVG; at most 400 000 chars.
  - Stored in the database, because the host disk is ephemeral.
  - Returned inline in `UserOut.avatar`.
- **New implementation:** UI. Backend reused as is.
- **How it will be tested:** tests/test_profile_media.py avatar tests. Device: pick a gallery image on Android.

### 5.2 Onboarding, preferences & privacy

#### F-011 Reference lists
- **What it does:** a public, static list of answers:
  - 6 age groups, including `under_18`;
  - country `IN` only;
  - 36 states and union territories;
  - 24 languages;
  - genres;
  - 8 regional styles;
  - 4 listening times and 4 listening contexts;
  - `onboarding_steps: 4`.
- **Where it is now:** routers.py:1078-1085; preferences.py:21-188; api.js:230.
- **Depends on:** nothing.
- **Must preserve:** public route. The keys must match the server validators and the catalogue genre names.
- **New implementation:** API. Backend reused as is.
- **How it will be tested:** test_preferences.py::test_reference_lists_are_public_and_complete.

#### F-012 First-run onboarding
- **What it does:** an overlay over the Workspace while `!user.onboarding_completed`. It has three client steps:
  1. **About you:** name, age group, state, city.
  2. **Your music:** languages (order matters), genres, regional styles, artists (max 20, de-duplicated ignoring case).
  3. **When you listen:** times and contexts.
  
  Each step is saved and onboarding resumes at the saved step. "Skip" saves only the position; "Skip for now" completes it. A final "You're all set" screen has "Start listening". There is an under-18 note.
- **Where it is now:** screens/Onboarding.jsx:25 (`STEPS` has 3 entries), 184-268, 289-295, 358-434; App.jsx:516-525.
- **Depends on:** `/reference`, `GET/PATCH /me/preferences`, `PATCH /auth/me`.
- **Must preserve:**
  - **The server constant is `ONBOARDING_STEPS = 4`** (preferences.py:164), and PATCH accepts `onboarding_step` 0-4. The client uses 3.
  - Step 0 saves the name first.
  - On the first run, Back goes to the previous step; on step 0 Back is swallowed.
  - `personalisation_effective === false` at the end pauses the listening tracker.
- **New implementation:** UI + Navigation. Backend reused as is. Stage 2 should decide whether to align on 3 or 4 steps.
- **How it will be tested:** Onboarding.test.jsx (10) behaviours carry over. Device: finish onboarding, kill the app mid-way, and check it resumes at the right step.

#### F-013 Music preferences editing (Profile)
- **What it does:** rows for age group, location, languages, genres, regional styles, artists, listening times and contexts. Each row's "Edit" opens Onboarding in edit mode at that step. Also shows a listening-time summary.
- **Where it is now:** screens/ProfilePreferences.jsx:58-76, 130-134; routers.py:1088-1143; db.py:951-999.
- **Depends on:** `user_preferences`, `listening_events` (totals).
- **Must preserve:**
  - Only the fields that are sent change; null clears a field.
  - A state with no country sets the country; clearing the country clears the state (422 `REGION_COUNTRY_MISMATCH`).
  - Limits: languages ≤40, genres ≤40, artists ≤20 (each ≤80 chars), styles ≤20, times ≤10, contexts ≤10.
  - Edit mode never touches `onboarding_step`.
  - Saving clears the API cache.
- **New implementation:** UI. Backend reused as is.
- **How it will be tested:** test_preferences.py (23). Onboarding.test.jsx "editing from Profile saves only that section".

#### F-014 Personalisation switch and under-18 lock
- **What it does:** personalisation is *effective* only if it is on **and** the age group is not `under_18`. When it is not effective:
  - no plays or recently-played rows are recorded;
  - the only mix is "New on TuneMate";
  - Regional for-you is empty;
  - the client tracker pauses and drops its queue.
- **Where it is now:** preferences.py:199-216; routers.py:1004, 1172, 1459; personalise.py:247-262; ProfilePreferences.jsx:78-81, 196-201.
- **Depends on:** `user_preferences`.
- **Must preserve:**
  - No preferences row means personalisation is on.
  - The switch is disabled for minors, and the UI explains why.
  - Sending `personalisation_on: null` is ignored.
  - This is a DPDP Act decision; keep it exactly.
- **New implementation:** UI + Playback (tracker). Backend reused as is.
- **How it will be tested:** test_preferences.py::test_under_18_has_nothing_recorded, test_personalisation_off_stops_recording_and_on_resumes; test_personalise.py::test_no_personal_data_used_or_stored_when_off; listening.test.js "personalisation off".

#### F-015 Clear listening history
- **What it does:** deletes listening events, recently played, track feedback, recommendation runs and daily playlists. Likes, playlists, hobbies and preferences are kept.
- **Where it is now:** routers.py:1356-1366; db.py:1039-1065; ProfilePreferences.jsx:95-153 (Confirm → `api.clearListening` + `forgetMixes()`).
- **Depends on:** the tables above; `notifications`.
- **Must preserve:** returns per-table counts; writes an `account` notification linking to `#/profile`; does **not** clear `recommendation_feedback`.
- **New implementation:** UI + API. Backend reused as is.
- **How it will be tested:** test_preferences.py::test_clearing_history_keeps_likes_and_preferences; test_personalise.py::test_reset_and_clear_history_forget_the_lists.

#### F-016 Reset recommendations
- **What it does:** deletes recommendation runs, recommendation feedback and daily playlists.
- **Where it is now:** routers.py:1252-1260; ProfilePreferences.jsx (the Confirm is not styled as dangerous).
- **Depends on:** `recommendation_runs`, `recommendation_feedback`, `daily_playlists`.
- **Must preserve:** writes an `account` notification (dedupe key `reset:<unix>`); the client calls `forgetMixes()`.
- **New implementation:** UI + API. Backend reused as is.
- **How it will be tested:** test_personalise.py reset test; test_round3.py reset-notification test.

#### F-017 Remove profile details
- **What it does:** after a Confirm, PATCHes `/me/preferences` with a `CLEARED` payload that wipes the answers.
- **Where it is now:** ProfilePreferences.jsx:38-41.
- **Depends on:** `PATCH /me/preferences`.
- **Must preserve:** this clears answers only; it does not delete the account.
- **New implementation:** UI. Backend reused as is.
- **How it will be tested:** new UI test checking the payload; test_preferences.py null-clears.

### 5.3 Hobby pipeline & reminders

#### F-018 Describe your routine (HobbyInput)
- **What it does:** a textarea (5000-char limit with a counter) and an Analyse button, enabled from 5 characters. Six example chips append sentences. There is a tips list.
- **Where it is now:** screens/HobbyInput.jsx:17-24, 87-94; App.jsx:240-268.
- **Depends on:** `POST /hobbies/analyze`.
- **Must preserve:**
  - The text is never cleared on failure.
  - Messages: "We could not find any hobbies in that." (no hobbies), "That took longer than usual." (`TIMEOUT`), and the offline kind (`OFFLINE`).
  - Only `analyze` resets the global `problem`.
- **New implementation:** UI. Backend reused as is.
- **How it will be tested:** new UI tests (none exist today). Device: type and analyse on a phone keyboard.

#### F-019 Hobby analysis (NLP pipeline)
- **What it does:** turns free text into hobbies (activity, mood, confidence, days, start/end time, source sentence) plus the sentences it could not place. It **saves nothing**.
  - **Activity extraction:** spaCy EntityRuler over a gazetteer of about 350 terms; then a dependency fallback; then an SBERT similarity filter.
  - **Mood:** gazetteer term, then head word, then SBERT descriptors.
  - **Time:** a temporal window table, a clock regex and day patterns.
- **Where it is now:** routers.py:493-525; pipeline.py; extract.py:34 (`SIMILARITY_THRESHOLD = 0.60`); mood.py:37 (`MOOD_THRESHOLD = 0.30`; below it the mood is `neutral`); temporal.py; gazetteer.py; backend/slice.py (week-1 demo, outside `backend/app`).
- **Depends on:** spaCy `en_core_web_sm`, SBERT `all-MiniLM-L6-v2` (loaded once at boot, because loading them per request costs 3-8 s; see F-136).
- **Must preserve:**
  - The thresholds in code (0.60 / 0.30). The docs' 0.45 / 0.35 are stale.
  - **Preprocessing:** stop words are removed only on the mood branch, never before temporal extraction; lemmas are used only for matcher patterns.
  - **Activity rules:** the longest phrase wins; determiners are not swallowed into the span; the main clause beats a subordinate one; one extraction per sentence; the span is quoted verbatim from the text; adjective-only modifiers are rejected.
  - **Temporal rules:** an explicit clock time overrides a phrase window and gets a 60-minute window centred on it; a bare numeral takes its half of the day from context ("6 every evening" → 18:00); "before 7" runs up to 7; durations are not clock times; decimal times ("6.30") work; named, plural, weekend and weekday days are recognised; each time is tied to the nearest activity by dependency distance; windows may cross midnight; no day means DAILY; a day with no time gives no window.
  - **Mood rules:** the similarity floor never overrides a hobby listed in the gazetteer; a confidence value is reported.
  - The 7 moods.
  - Days are `["DAILY"]` or weekday codes; an empty time becomes null.
  - Self-care and "listening to music" are rejected.
  - The WINDOWS table stays in sync with docs/annotation-guidelines.md.
  - A hobby with no time gets a playlist but no reminder.
  - Text limit 1-5000.
- **New implementation:** API. Backend reused as is.
- **How it will be tested:** test_pipeline.py (9), test_extract.py (20), test_mood.py (12), test_temporal.py (19), test_api.py analyze tests.

#### F-020 Review extracted hobbies
- **What it does:** one editable card per hobby: activity, mood select, start/end time, day chips. Choosing all 7 days collapses to `DAILY`, and an empty selection becomes `DAILY`. Shows the source sentence, an "Edited: fields" tag and Remove. Lists the unresolved sentences and `processing_ms`. Counts corrections. Confirm is disabled when no cards are left.
- **Where it is now:** screens/Review.jsx:36-41, 148-151; App.jsx:270-281, 474-479.
- **Depends on:** in-memory `analysis`; `POST /hobbies/confirm`.
- **Must preserve:** the review step is the core academic design choice (each correction is labelled data).
- **Known bugs:** the corrections count compares by index; a reload shows a spinner forever. Fix both in the rebuild.
- **New implementation:** UI + Navigation (the analysis must survive process death or route away safely). Backend reused as is.
- **How it will be tested:** new UI tests (edit, remove, DAILY collapse). Device: rotate or kill the app on Review.

#### F-021 Confirm hobbies and generate playlists
- **What it does:** saves the reviewed hobbies (`user_confirmed=1`) and the raw text, and builds one 30-track playlist per hobby. The client then reloads hobbies and goes to `#/ai`.
- **Where it is now:** routers.py:528-577; recommend.py; db.py:516-537.
- **Depends on:** `hobbies`, `playlists`, `mood_profiles`, `tracks`.
- **Must preserve:**
  - Playlist name `<"High Energy"|"Deep Focus"|"Wind Down"|"Creative Flow"|"Good Mood"|"Slow Burn"|"Everyday"> <Activity Title>`.
  - The target vector is a copy of the mood profile (falling back to neutral).
  - 400 `NO_HOBBIES`; 503 `CATALOGUE_EMPTY` with CORS headers.
  - Confirming again adds hobbies; it never replaces existing ones.
  - `HobbyIn` limits: activity 1-120, mood in the 7 labels, times HH:MM.
- **New implementation:** API + UI. Backend reused as is.
- **How it will be tested:** test_api.py confirm and end-to-end tests; test_seed.py 503 test.

#### F-022 Hobby recommender (6-D content-based)
- **What it does:** nearest neighbour over `[tempo_n, energy, valence, danceability, acousticness, instrumentalness]`, with tempo_n = bpm/250. Also used for mood browse.
- **Where it is now:** recommend.py; schema.sql:106-123 (mood_profiles, re-seeded on every boot).
- **Depends on:** `tracks` features, `mood_profiles`.
- **Must preserve:**
  - score = 1 − ‖t−v‖/√6.
  - Genre exclusions per mood: energetic excludes ambient/sleep, focus excludes metal/hardcore, every mood drops spoken word.
  - Top-200 pool, shuffled; max 3 tracks per artist; playable only; 30 tracks.
  - The 7 mood vectors.
  - The recommender is cached at boot (`lru_cache`), so catalogue changes need a restart.
  - If every track is excluded, it falls back to the unexcluded list. A short catalogue returns fewer tracks rather than repeating any.
  - The pool shuffle is seeded. `require_audio` is on by default. The artist cap and the exclusions are configurable parameters.
- **New implementation:** API. Backend reused as is.
- **How it will be tested:** test_recommend.py (31), test_db.py.

#### F-023 Hobby management (list, edit, delete)
- **What it does:** list, PATCH and DELETE hobbies. Deleting a hobby cascades to its playlist. `api.removeHobby` duplicates `deleteHobby` (api.js:154 vs 170).
- **Where it is now:** routers.py:580-605; db.py:481-512; api.js:154, 168-170.
- **Depends on:** `hobbies`.
- **Must preserve:**
  - 404 `HOBBY_NOT_FOUND`; users can only see their own hobbies.
  - Known quirks: PATCH has no days validator; a null time cannot clear `start_time`/`end_time` (db.py:495); a PATCHed mood does not reset `target_vector`.
- **New implementation:** API. Backend reused as is, or fix the quirks (needs a change if fixed).
- **How it will be tested:** test_api.py patch/delete/isolation tests.

#### F-024 AI Recommendations screen (`#/ai`)
- **What it does:**
  - Empty state: "Tell TuneMate about your week" with "Describe my routine".
  - A grid of hobby cards showing mood, start time and a countdown.
  - "Add more hobbies".
  - "Regenerate all" refreshes every hobby playlist.
- **Where it is now:** screens/Recommendations.jsx:20-88; App.jsx:283-295.
- **Depends on:** `/hobbies`, `/playlists`, `POST /playlists/{id}/refresh`.
- **Must preserve:** the tab label is "For you" on the phone tab bar, and it stays active on `#/hobby/*`.
- **New implementation:** UI. Backend reused as is.
- **How it will be tested:** new UI test. Device: Regenerate all.

#### F-025 Hobby playlist screen (view, refresh, delete)
- **What it does:**
  - Shows the generated playlist. Tracks are shuffled for display per 4.5-hour window.
  - The hero shows the first real artwork.
  - A notice reads "From your own words: <source_sentence>".
  - "Refresh picks" rebuilds the playlist from the drifted target and writes a `playlist` notification.
  - "Delete" asks for confirmation, deletes the hobby, goes back to `#/ai` and shows a toast.
  - Empty state: "This playlist came back empty".
- **Where it is now:** screens/HobbyPlaylist.jsx:23-67; routers.py:669-713; App.jsx:312-351, 369-379, 418-427.
- **Depends on:** `GET /playlists`, `GET /playlists/{id}`, `POST /playlists/{id}/refresh`; `notifications`.
- **Must preserve:** `cover_url` is the first track with a cover; the refresh dedupe key is `refresh:<id>:<unix>`; 404 `PLAYLIST_NOT_FOUND`; the route id is numeric.
- **New implementation:** UI. Backend reused as is.
- **How it will be tested:** test_api.py playlist detail and refresh tests. New UI test for the delete flow.

#### F-026 Delete a hobby by drag-to-bin
- **What it does:** long-press a hobby card for 420 ms, drag it onto the bin and release to delete it, with **no confirmation**.
- **Where it is now:** components/DragToBin.jsx; Home.jsx:100-109, 237-238; Recommendations.jsx:20-29; styles.css:1216-1252.
- **Depends on:** `DELETE /hobbies/{id}`.
- **Must preserve:**
  - Hit area padded by 28 px; the click after a drag is suppressed.
  - Vibration 18 ms on lift and `[12,40,24]` on drop.
  - Blocks the edge swipe while active, and blocks `touchmove` (page scrolling) while a card is held.
- **New implementation:** UI. Backend reused as is. Stage 2 should decide whether to add a confirmation or undo.
- **How it will be tested:** new gesture test. Device: long-press and drag on a touch screen.

#### F-027 Track feedback and target-vector drift (no UI caller)
- **What it does:** logs like / dislike / skip / complete. When a `hobby_id` is sent, it drifts the hobby target: `t += 0.05·w·(v−t)`, where w is like=1, complete=1, dislike=−1, skip=−0.5 (only if the skip is ≤15 s), clamped to 0-1. `api.feedback` exists, but **no UI calls it**.
- **Where it is now:** routers.py:1010-1033; recommend.py:70-73, 133-156; api.js:177.
- **Depends on:** `feedback`, `hobbies`.
- **Must preserve:**
  - α = 0.05.
  - A late skip, or a skip with no position, is ignored.
  - Known bug: a track added after boot raises KeyError, which becomes a 500.
- **New implementation:** Playback + API. Backend reused as is. Stage 2 should decide whether to wire it to the player.
- **How it will be tested:** test_api.py::test_a_like_drifts_the_target_vector; test_recommend.py drift tests.

#### F-028 Reminder scheduler tick and suppression (web push sender)
- **What it does:** `POST /internal/tick` runs one pass. When a hobby's local start time has just arrived, it sends a Web Push, subject to suppression rules. Every decision is logged. Every reminder that gets past the suppression rules also creates an in-app `reminder` notification, including the ones logged as `suppressed/no_subscription` or `failed` (scheduler.py:272: "in the app's list too, even when no push could go out").
- **Where it is now:** backend/app/scheduler.py:30-32, 151-165, 169-200, 203-282; routers.py:1050-1072.
- **Depends on:** `hobbies`, `users` (timezone, push_subscription, quiet_hours), `notification_log`, `notifications`; pywebpush; VAPID_*; INTERNAL_TICK_SECRET; the keepalive Worker.
- **Must preserve:**
  - Wall clock plus IANA zone, never UTC. An unknown zone falls back to UTC.
  - `TICK_MINUTES = 5`, with a circular window so midnight works.
  - 10-minute "handled recently" de-dupe (a notification-response row, F-030, also counts as handled).
  - Suppression order: disabled → quiet_hours → already_playing (never fires in production) → recently_dismissed (2 h) → daily_cap (6).
  - Payload `{title: hobby["activity"].capitalize(), body: "Your mix is ready", image, data:{hobby_id, playlist_id, action:"OPEN_PLAYLIST"}}` (scheduler.py:175).
  - Sent with pywebpush, VAPID claim `sub = mailto:<VAPID_CONTACT>`, 10 s timeout.
  - A 404/410 from the push service clears the subscription. A missing subscription is logged as `suppressed/no_subscription`; an exception as `failed` (first 120 chars).
  - In-app reminder title `Time for <activity>`, link `#/hobby/<playlist_id>`, **or `#/ai` when the hobby has no playlist** (scheduler.py:276); dedupe key `reminder:<hobby>:<local YYYY-MM-DD HH:MM>`. A rebuilt router must accept `#/ai` from server data.
  - Response shape `{checked, sent, suppressed, failed, reasons[]}` (routers.py:1067-1071).
  - 503 `TICK_NOT_CONFIGURED` when the secret is unset; 403 when it is wrong; constant-time compare.
  - `quiet_hours` has no API; it is always the default 23:30-06:00.
- **New implementation:** Notification + API. Backend reused as is.
- **How it will be tested:** tests/test_scheduler.py (28); test_api.py tick tests.

#### F-029 Web Push subscription and VAPID key
- **What it does:**
  - Enable: secure-context and support checks (with an iPhone "add to Home Screen" hint) → `Notification.requestPermission` → get the VAPID key → `pushManager.subscribe` → PATCH the subscription to the server → clear `tm-reminders-off`.
  - Disable: unsubscribe and PATCH null.
- **Where it is now:** frontend/src/push.js:20-161; routers.py:470-474, 1044-1047; db.py:433-455.
- **Depends on:** `users.push_subscription`; VAPID_PUBLIC_KEY / PRIVATE / CONTACT; service worker `/sw.js`.
- **Must preserve:**
  - One endpoint belongs to one account (saving it clears the same endpoint from other users).
  - One subscription per user, so a second device replaces the first.
  - `null` clears it. `push_enabled = bool(subscription)`.
  - Re-save the subscription when the browser still has one but the server lost it.
- **New implementation:** Notification (web). Backend reused as is. Depends on whether Web stays supported (§9).
- **How it will be tested:** test_profile_media.py push tests; test_api.py VAPID test. Device: enable push in desktop Chrome.

#### F-030 Service-worker push display, click handling and acceptance feedback
- **What it does:**
  - Shows the push with tag `hobby-<id>`, the cover as icon and image, and the actions Play / "Not now".
  - On click, it POSTs `/feedback/notification` with `accepted` or `dismissed`.
  - It then focuses an open window and posts `OPEN_PLAYLIST` (→ `go("hobby", id)`), or opens `/?playlist=<id>`.
  - The SW receives the token through a `TOKEN` message.
- **Where it is now:** frontend/public/sw.js:91-158 (feedback at :121); App.jsx:172-183; routers.py:1036-1040; db.py:603-616.
- **Depends on:** `notification_log`; the in-memory SW token.
- **Must preserve:**
  - Allowed response values are `accepted`, `dismissed` and `ignored` (`notification_log.response` CHECK, schema.sql:99). The SW sends only the first two.
  - The response row is inserted with `status='sent'`. It counts toward the daily cap of 6, starts the 2 h cooldown (when dismissed), and also counts toward the 10-minute "handled recently" check of F-028 (any `notification_log` row for the hobby does).
  - The SW handles only `install`, `activate`, `fetch`, `push`, `notificationclick` and `message` (`TOKEN`), and sends only `OPEN_PLAYLIST`.
  - **Bugs to fix:** the relative feedback URL; `?playlist=` is never read; Play does not autoplay; no null guard on `event.data`.
- **New implementation:** Notification + Navigation (deep link). Backend reused as is.
- **How it will be tested:** test_api.py::test_notification_responses_are_logged_from_day_one. New test: a cold-start deep link opens the playlist. Device: tap a push with the browser closed.

#### F-031 Native hobby reminders (Android alarms)
- **What it does:**
  - Schedules alarms on the phone for each timed hobby and weekday. The notification shows the hobby name, "Your mix is ready", a BigPicture cover cached offline and a "Play now" action.
  - Each alarm re-arms after it fires, and all alarms are re-armed after reboot, package update, time change or timezone change.
- **Where it is now:**
  - frontend/src/reminders.js:15-101 (ids at :16, :84, :87; days expansion :46-55; covers :68-78)
  - push.js:34-40, 51-57, 84-87, 104-114; App.jsx:202-219
  - ReminderPlugin.java:28-115; Reminders.java:40-217 (channel :128-134, alarms :90-118, notification :136-164); ReminderReceiver.java:16-30
  - AndroidManifest.xml:29-38, 66-70
- **Depends on:** the `Reminders` plugin; POST_NOTIFICATIONS, USE_EXACT_ALARM, RECEIVE_BOOT_COMPLETED; SharedPreferences `tunemate/reminders`; `filesDir/covers/<id>.jpg`; `/hobbies`, `/playlists`.
- **Must preserve:**
  - Id scheme `700000 + hobby.id*10 + weekday` (1=Sun..7=Sat; 0 = daily), so old alarms can be cancelled.
  - Day expansion (reminders.js:46-55): `DAILY`, `WEEKDAYS` (MON-FRI), `WEEKENDS` and single day codes.
  - Plugin contract: `schedule({reminders:[{id, title, body, cover, playlistId, weekday, hour, minute}]})` checks id, hour and minute, and replaces the whole list. `permission()` below API 33 is based on `areNotificationsEnabled` alone.
  - Channel `hobby-reminders` (display name "Hobby reminders"), IMPORTANCE_HIGH; small icon `ic_stat_tunemate`, colour #A78BFA.
  - The alarm is an explicit broadcast with action `com.tunemate.app.REMINDER`. `ReminderReceiver` is `exported="false"` and also listens for BOOT_COMPLETED, MY_PACKAGE_REPLACED, TIME_SET and TIMEZONE_CHANGED, which call `rescheduleAll`.
  - Exact alarms (`setExactAndAllowWhileIdle`) when allowed, otherwise inexact.
  - Covers only for http(s) URLs; for a playlist without a cover, take the first track's cover.
  - **Gaps to fix:** not cleared on sign-out; skips the server suppression rules; uses the device timezone; inexact on API 31-32.
- **New implementation:** Notification + Android native. Backend reused as is (or needs a change if Stage 2 wants server-side rules for native reminders).
- **How it will be tested:** new instrumented tests: scheduling, re-arm after reboot, id scheme. Device: set a hobby 2 minutes ahead; check it fires in Doze, after a reboot, and with flight mode on.

#### F-032 Reminder open / "Play now"
- **What it does:** tapping the native reminder opens `#/hobby/<playlistId>`. "Play now" also starts the playable tracks with context kind `hobby`. Cold-start taps are retained until the page listens.
- **Where it is now:** ReminderPlugin.java:40-61; Reminders.java:149-174; reminders.js:95-101 (`onReminderOpened`); App.jsx:221-237; MainActivity.java:22 (`setMediaPlaybackRequiresUserGesture(false)`).
- **Depends on:** the `reminderOpened` event (`retainUntilConsumed=true`); `api.playlist`.
- **Must preserve:** request codes id*2 (open) and id*2+1 (play); intent flags NEW_TASK|SINGLE_TOP; autoplay without a gesture; the extra is removed after the first report.
- **New implementation:** Notification + Navigation + Playback + Android native. Backend reused as is.
- **How it will be tested:** device: tap "Play now" with the app killed → the playlist opens and plays, and Back goes to Home.

#### F-033 Reminder status, enable and disable
- **What it does:** `reminderStatus` returns `granted`, `default`, `denied`, `update-app` or `unsupported`. Enable and disable work for both web push and native (native disable schedules an empty list).
- **Where it is now:** push.js:37-99 (`setOff` :37, status :50-79); reminders.js:22-30.
- **Depends on:** localStorage `tm-reminders-off`; the `Reminders` plugin; push APIs.
- **Must preserve:** never report "granted" unless reminders would actually work (push.js:42-49). `tm-reminders-off` is device-wide and not cleared on sign-out.
- **New implementation:** Notification. Backend reused as is.
- **How it will be tested:** round3.test.jsx "Profile > Reminders" (2). Device: deny the permission → status shows denied.

#### F-034 First-run reminder prompt
- **What it does:** 900 ms after load, if onboarding is done, the status is `default` and `tm-notify-later:<uid>` is not set, it shows "Get hobby reminders?" with "Not now" and "Enable notifications".
- **Where it is now:** App.jsx:185-200, 527-542.
- **Depends on:** localStorage `tm-notify-later:<uid>` (cleared on sign-out, so the prompt comes back at the next sign-in).
- **Must preserve:** never show it on top of onboarding.
- **New implementation:** UI + Notification. Backend not involved.
- **How it will be tested:** new UI test. Device: fresh install → prompt after onboarding.

#### F-035 Home "Turn on reminders" card
- **What it does:** a card on Home shown when the status is `default` and `tunemate.hideReminders` is not set. It has a close X (persisted) and "Enable notifications".
- **Where it is now:** screens/Home.jsx:55-63, 119-131.
- **Depends on:** localStorage `tunemate.hideReminders` (device-wide).
- **Must preserve:** once closed, it stays closed.
- **New implementation:** UI. Backend not involved.
- **How it will be tested:** new UI test.

#### F-036 Profile > Reminders section
- **What it does:** a device row whose text depends on the status (granted / default / denied / update-app / unsupported), with "Turn on" or "Turn off". Each timed hobby has a switch that calls `PATCH /hobbies/{id} {notifications_on}`, then reloads and shows a toast. Empty state: "Add a hobby".
- **Where it is now:** Profile.jsx:267-342.
- **Depends on:** F-033; `PATCH /hobbies/{id}`.
- **Must preserve:** it lists real reminders only.
- **New implementation:** UI (Profile or Settings). Backend reused as is.
- **How it will be tested:** round3.test.jsx "Profile > Reminders" (2).

### 5.4 Home & discovery

#### F-037 Home dashboard
- **What it does:** a landing page whose sections render only when they have real content, in this order:
  1. Greeting.
  2. Reminders card.
  3. "Up next": the nearest timed hobby with a countdown (`minutesUntil` / `formatGap`) and "Open playlist".
  4. "Made just for you" mix cards.
  5. A "Tell us what you like" notice when `reco.needs` is set.
  6. "Jump back in".
  7. "Daily mixes".
  8. Recap button "Your <Month> in Music".
  9. "Based on your hobbies" cards plus "Add hobbies" (empty state: "Describe my routine").
  10. Regional for-you sections.
  11. "Explore India" banner.
  12. "Fresh in the catalogue": 6 cards with hover play.
  13. "Browse by activity": 6 tiles.
  14. "Your library": Liked card plus 5 playlists.
- **Where it is now:** screens/Home.jsx:28-375 (sections 116-371; data 40-96).
- **Depends on:** `/me/recommendations`, `/me/daily`, `/me/insights?period=7d`, `/regional/for-you`, `/me/recent-items` (fallback `/library/recent`), `/catalogue/tracks?sort=recent&limit=12`; `useNow()` ticks every 15 s.
- **Must preserve:**
  - No empty sections. Playing from a row queues the whole row.
  - The "Made just for you" subtitle reads "personalisation is off" when it is off.
  - Jump back in loading text: "Loading your recent plays".
  - Links: "All categories" → `#/search`; "Show all" on Fresh and "Add more" on Your library → `#/browse`; a regional section's "Show all" → `#/regional/<code>` only when its `key` is `region:<code>`, otherwise `#/regional`.
- **New implementation:** UI. Backend reused as is.
- **How it will be tested:** new screen test with mocked API (only sections with data render; the links above). Device: visual check.

#### F-038 Time-based greeting and rotating section lines
- **What it does:** a part-of-day greeting plus `display_name`, and one line per section that changes every 4.5 hours. The rotating section lines appear on Home, Browse and Regional.
- **Where it is now:** frontend/src/messages.js:13-72.
- **Depends on:** device local time.
- **Must preserve:** boundaries 5 / 12 / 17 / 21 h; the pick is seeded by `window:part:section`; lines are short, unique and steady within a window.
- **New implementation:** UI. Backend not involved.
- **How it will be tested:** displayOrder.test.js "greeting" and "section messages" carry over.

#### F-039 4.5-hour display shuffle
- **What it does:** each discovery section gets a seeded order per 4.5-hour window. Up to 4 English songs with real covers lead, regional songs are spread through the rest, and `usedLeads` stops one song from leading two sections.
- **Where it is now:** frontend/src/displayOrder.js:1-118; used in Home.jsx:82-92, HobbyPlaylist.jsx:23, MoodView.jsx:23, Browse.jsx:87, Regional.jsx:83-85, mixes.js:27-31.
- **Depends on:** nothing stored.
- **Must preserve:** never apply it to Liked, user playlists, shared playlists, search results, recent or downloads. It returns a new array of the same objects and never mutates the input.
- **New implementation:** UI. Backend not involved.
- **How it will be tested:** displayOrder.test.js (10).

#### F-040 Jump back in (recent items)
- **What it does:** merges recent songs with recently used collections, resolved from `listening_events.context`, up to 8 items. Track tiles play with context `{kind:"recent"}`; item tiles navigate to the server-provided `link`.
- **Where it is now:** backend/app/recent.py; routers.py:1340-1353; Home.jsx:68-70, 182-201.
- **Depends on:** `recently_played`, `listening_events`, `user_playlists`, `playlists`, `recommendation_runs`, `daily_playlists`.
- **Must preserve:**
  - Response item shape `RecentItem {type, track, key, title, subtitle, cover_url, link, icon}`.
  - Contexts: `playlist:<id>`, `hobby:<id>`, `liked`, `downloads`, `mix:<key>`, `regional:<code>`, `mood:<m>`.
  - Mixes count only if they exist today; deleted playlists are dropped.
  - The `link` values are hash routes the client must keep supporting, or the server must change them (needs a change if routes change).
- **New implementation:** UI + Navigation. Backend reused as is, unless the route format changes.
- **How it will be tested:** test_round3.py::test_jump_back_in_mixes_songs_and_playlists. New test: every link the server can produce resolves to a screen.

#### F-041 Generated song artwork and cover fallback
- **What it does:**
  - Every API track without a cover gets a seeded SVG (vinyl, waveform, equaliser, rings, hills).
  - A broken image is swapped for `FALLBACK_COVER`.
  - Mix covers are a 4-cover mosaic, a single cover, or the drawn art.
  - Recordings get a deterministic waveform cover.
- **Where it is now:** frontend/src/art.js:96-135; api.js:110 (`withArt`); cover.js:1-24; main.jsx:8 (`installCoverFallback()`, imported at :6); regionalArt.js; record/library.js:56-81.
- **Depends on:** nothing.
- **Must preserve:** never letters; stable per song; `isRealArt` treats `data:` URLs as not real.
- **New implementation:** UI. Backend not involved.
- **How it will be tested:** art.test.js (7).

### 5.5 Search & browse

#### F-042 Top search bar with live results
- **What it does:** focusing the bar goes to `#/search`. Typing calls `replace("search", words)` with a 260 ms debounce. Enter blurs to hide the keyboard. Clearing returns to Browse.
- **Where it is now:** components/SearchBar.jsx; App.jsx:549-550.
- **Depends on:** F-043.
- **Must preserve:** typing adds no history entries, so Back leaves Search in one step. The page is keyed `"search"` so typing never remounts it.
- **New implementation:** UI + Navigation. Backend not involved.
- **How it will be tested:** round3.test.jsx "Search" (2). New Back test.

#### F-043 Search results
- **What it does:**
  - For 2+ characters, `searchAll(q, 6)` gives the "also" chips: your playlists, then genres.
  - The catalogue is loaded in pages of 50, with Load more.
  - Sort (recent / title / artist) and a playable filter (default on) are kept as entry state.
  - States: "Searching", "Nothing matched", warning.
- **Where it is now:** screens/Search.jsx:43-156.
- **Depends on:** `/catalogue/search/all`, `/catalogue/tracks`.
- **Must preserve:** the browse cache is 3 minutes, except for queries.
- **New implementation:** UI. Backend reused as is.
- **How it will be tested:** round3.test.jsx Search; test_library.py search tests.

#### F-044 Browse page
- **What it does:**
  - **Regional by language:** languages with tracks (`zxx` last); 20 playable songs per language, ordered for display; tap plays the row; "See all" → `#/regional//<lang>`. The section is hidden if there are no languages.
  - **Moods:** 7 tiles.
  - **Activities:** 9 tiles, each showing its mood.
  - **Genres:** `genres(5)`, with hue `(i*37)%360`.
- **Where it is now:** screens/Browse.jsx:28-50, 63-201.
- **Depends on:** `/regional/IN/overview`, `/regional/IN/tracks`, `/catalogue/genres`.
- **Must preserve:** the selected language is entry state; rows scroll sideways (`HScroll`, F-134).
- **New implementation:** UI. Backend reused as is. Stage 2 decides whether this becomes "Explore" (§4.3).
- **How it will be tested:** Browse.test.jsx (5).

#### F-045 Genre page
- **What it does:** search results filtered to one genre, with a genre chips row (`genres(12)`).
- **Where it is now:** App.jsx:397-400; Search.jsx.
- **Depends on:** `/catalogue/tracks?genre=`, `/catalogue/genres`.
- **Must preserve:** genres come from the real data (`minimum=3`, playable only).
- **New implementation:** UI. Backend reused as is.
- **How it will be tested:** test_library.py genre tests. New UI test.

#### F-046 Mood and activity view
- **What it does:** `moodTracks(mood, 50)` ordered for display. The eyebrow reads "Mood" when the mood equals the label, otherwise "Activity". It has a "Categories" back button.
- **Where it is now:** screens/MoodView.jsx:19-25; routers.py:775-791.
- **Depends on:** `/catalogue/mood/{mood}`, the recommender.
- **Must preserve:** the order is random on each call; max 3 per artist; 404 `MOOD_NOT_FOUND`; the loading text "Scoring the catalogue".
- **New implementation:** UI. Backend reused as is.
- **How it will be tested:** there is no backend test for this route today, so a new one is needed (gap).

#### F-047 Catalogue browse and genres API
- **What it does:** paged, filtered and sorted catalogue, plus genres derived from the data.
- **Where it is now:** routers.py:740-772; db.py:635-700.
- **Depends on:** `tracks`.
- **Must preserve:**
  - Sort whitelist recent / title / artist / genre (422 `BAD_SORT`).
  - Rows with no audio are listed with `playable=false` and shown dimmed.
  - Case-insensitive LIKE (ILIKE on Postgres).
  - `limit` 1-100.
- **New implementation:** API. Backend reused as is.
- **How it will be tested:** test_library.py (catalogue tests).

#### F-048 Grouped search API
- **What it does:** returns tracks, artists (≤8), genres (≤8) and your playlists (≤8). There is no album section.
- **Where it is now:** routers.py:794-815.
- **Depends on:** `tracks`, `user_playlists`.
- **Must preserve:** `q` 1-80; limit 1-50.
- **New implementation:** API. Backend reused as is, or needs a change if Artists/Albums screens are added.
- **How it will be tested:** test_library.py "no album group" and search tests.

#### F-049 Legacy simple search and stream redirect (no UI caller)
- **What it does:** `GET /search` does a title/artist LIKE. `GET /tracks/{id}/stream` sends a 302 to `audio_url`. `api.streamUrl` exists, but `<audio>` cannot send the auth header.
- **Where it is now:** routers.py:717-733; api.js:275; PlayerProvider.jsx:17.
- **Depends on:** `tracks`.
- **Must preserve:** 409 `NO_AUDIO`; 404 `TRACK_NOT_FOUND`. The player plays `audio_url` directly and never this endpoint.
- **New implementation:** API. Backend reused as is. Stage 2 decides whether a native player might use the stream redirect.
- **How it will be tested:** test_api.py search and stream tests.

### 5.6 Regional

#### F-050 Regional catalogue loader
- **What it does:** on boot, loads `data/regional/tracks.json` (708 reviewed recordings) into `tracks`, `track_tags` and `track_licenses`. It runs only when the SHA-256 of `LOADER_VERSION + file` changes. Withdrawn entries lose their audio and tags.
- **Where it is now:** backend/app/regional.py (app_meta :59-60, 107, 288); main.py boot.
- **Depends on:** `app_meta` (created at runtime), `track_tags`, `track_licenses`.
- **Must preserve:**
  - Sources are wikimedia and archive only, with https audio only.
  - Every track needs a licence, a credit and a source page.
  - Review rules for adding items (research/04 §3): reject anything with no proof of pre-1926 public domain, a pending licence review, a composer-not-performer credit, or AI generation.
  - Tags only from evidence; a language never implies a state.
  - Boot is wrapped in try/except (boot order: F-136).
- **New implementation:** API / Persistence. Backend reused as is.
- **How it will be tested:** test_regional.py (17).

#### F-051 Regional overview, tracks and search API
- **What it does:**
  - **Overview:** state counts (0 included), plus languages and styles; with `region`, counted within that state.
  - **Tracks:** filtered by region, language, style and q.
  - **Search:** state names plus songs. `api.regionalSearch` has **no UI caller**; the India-page state matching is done in the client.
- **Where it is now:** routers.py:1397-1449; api.js:239-251.
- **Depends on:** `track_tags`, `tracks`.
- **Must preserve:**
  - Only `IN` (404 `UNKNOWN_COUNTRY`); 422 `UNKNOWN_REGION` and the other `UNKNOWN_*` codes.
  - Tracks limit 1-100 (default 40); search returns ≤30 tracks.
- **New implementation:** API. Backend reused as is.
- **How it will be tested:** test_regional.py.

#### F-052 Regional for-you sections (Home)
- **What it does:** sections built from the user's answers: home state, up to 3 languages and up to 3 styles. Shown on Home as tiles that play the section, with "Show all" → regional or regional/<code>.
- **Where it is now:** routers.py:1452-1464; regional.py; Home.jsx:49-54, 271-286.
- **Depends on:** `user_preferences`, `track_tags`.
- **Must preserve:** `[]` when personalisation is off or the listener is under 18; a song appears in only one section; empty sections are omitted.
- **New implementation:** UI. Backend reused as is.
- **How it will be tested:** test_regional.py::test_for_you_*; test_personalise.py Regional-for-you-off test.

#### F-053 Regional screen
- **What it does:**
  - India page: a "States and union territories" row showing only states with tracks, sorted by count then name, with **no counts**.
  - State page: facet chips counting only that state.
  - Language chips change the route; style chips and search are entry state.
  - Search is debounced 250 ms and also matches state names.
  - Play all, Shuffle (random start), Download all (loaded songs only), Load more.
  - A state with no tracks redirects to India.
  - "Explore India" banner on Home.
- **Where it is now:** screens/Regional.jsx:73-271 (redirect :171-174); regional.css; regionalArt.js; Home.jsx:288-297.
- **Depends on:** `/regional/IN/overview[?region]`, `/regional/IN/tracks`, `/reference`.
- **Must preserve:**
  - No credits section and no source links (commit d1b76e2).
  - A request counter guards against stale responses.
  - Browsing is shuffled per window and offset; search keeps the server order.
  - `zxx` sorts last.
- **New implementation:** UI + Navigation. Backend reused as is. Fix the redirect-inside-render.
- **How it will be tested:** Regional.test.jsx (11). Device: language chip → Back returns to the previous filter.

### 5.7 Recommendations, Made for You & daily mixes

#### F-054 "Made Just For You" engine
- **What it does:** up to 11 collections per local day; each track has a reason and its top factors.
  - **Collections:** Daily Mix, Mood Today, Regional Favourites, `<Lang>` Mix, For `<activity>`, Discovery Mix, New Music For You, Hidden Gems, All-Time Favourites, Throwback; "New on TuneMate" when personalisation is off.
  - Keys at personalise.py:676-848 include `new_on_tunemate`, `daily_mix`, `regional_favourites`, `language_mix`, `mood_today`, `discovery_mix`, `all_time_favourites`, `activity_mix`, `throwback`, `hidden_gems`.
- **Where it is now:** backend/app/personalise.py (scoring 364-464, selection 560-632, collections 676-848, storage 872-980; `MMR_LAMBDA = 0.78` :70); routers.py:1203-1239.
- **Depends on:** `recommendation_runs`, `recommendation_feedback`, `user_preferences`, `liked_songs`, `listening_events`, `hobbies`, `track_tags`, `tracks`; env RECO_WEIGHTS.
- **Must preserve:**
  - Weights: lang 0.9, region 0.6, genre 0.7, mood 0.8, activity 0.4, artist 0.8, engage 0.5, pop 0.1, novelty 0.3, minus skip 1.2, minus recent 0.8.
  - MMR λ=0.78; max 2 per artist; 30% discovery quota; 30% international share; seeded jitter (`"<uid>:<date>:<key>"`); no artist twice in a row.
  - Collections with fewer than 5 tracks are dropped, never padded.
  - The same day returns the same lists; yesterday's tracks are penalised.
  - The reason is the largest explainable term.
  - Runs are kept 14 days; playable tracks only.
  - A `mixes` notification on the first build of the day.
  - `locked_reason` is `off` or `minor`; `needs` is set when there is nothing to go on.
  - The catalogue cache is keyed on the track and tag counts, so it rebuilds when either changes. Likes feed the popularity term.
  - Daily Mix keeps a share of songs from outside the home state. Cold start (no listening yet) uses the onboarding answers only. Regional mixes do not force international songs in.
  - No "trending" claims anywhere; collaborative filtering was deliberately not built (research/04 §3).
- **New implementation:** API. Backend reused as is.
- **How it will be tested:** test_personalise.py (20).

#### F-055 Daily playlists engine
- **What it does:** up to 10 kinds made once per local day, 20 tracks each (minimum 8): Morning Energy, Deep Focus, Workout Energy, Evening Unwind, Late Night Thoughts, Weekend Vibes (weekends only), Regional Discoveries, Language Favourites, Songs You Might Have Missed, New Independent Music.
- **Where it is now:** backend/app/daily.py:29-61, 168-172; routers.py:1263-1269.
- **Depends on:** `daily_playlists` plus everything personalise uses.
- **Must preserve:**
  - Carry-over from yesterday: at most half because the listener enjoyed it (0.5), 40% in total (0.4).
  - Tracks skipped in the last 2 days are excluded.
  - Kinds that match the current time band come first, with `now=true`.
  - An empty row is stored for a kind that cannot be made.
  - 7-day retention. With personalisation off they still work, using the mood targets only (no personal signals).
  - A `daily` notification.
- **New implementation:** API. Backend reused as is.
- **How it will be tested:** test_personalise.py daily tests (3).

#### F-056 Mix cards and Mix screen
- **What it does:**
  - Home "Made just for you" and "Daily mixes" rows of MixCards.
  - `#/mix/<reco:key|daily:key>` shows a mosaic hero, PlayBar and TrackList.
  - A missing mix shows "This mix isn't here today" with "Back to Home".
  - A shared store fetches once per visit and forces a refresh when the 4.5-hour window changes.
  - `forgetMixes()` runs after a reset or clear.
- **Where it is now:** frontend/src/mixes.js:27-87; screens/Mix.jsx:19-27; components/MixParts.jsx; Home.jsx:163-211.
- **Depends on:** `/me/recommendations`, `/me/daily` (60 s timeout).
- **Must preserve:** Play all uses the mix name as the context.
- **New implementation:** UI. Backend reused as is.
- **How it will be tested:** Mix.test.jsx (5); art.test.js mix covers.

#### F-057 "Why this song?", "Not for me" and "More like this"
- **What it does:**
  - A reason chip per row opens WhySheet with factor bars.
  - "Not for me" (row thumbs-down or in the sheet) removes the song from every mix at once and tells the server.
  - "More like this" sends the opposite signal.
- **Where it is now:** components/MixParts.jsx:65-125; mixes.js:80-87; routers.py:1242-1249.
- **Depends on:** `POST /me/recommendations/feedback`; `recommendation_feedback`.
- **Must preserve:** "Not for me" is immediate and permanent, and the opposite signal is deleted; `undo` flag; 404 `TRACK_NOT_FOUND`.
- **New implementation:** UI. Backend reused as is.
- **How it will be tested:** Mix.test.jsx; test_personalise.py "Not for me sticks", feedback validated.

### 5.8 Library, playlists, sharing & likes

#### F-058 Library screen
- **What it does:** cards for Liked Songs (count), Downloads (count on this device), Recorded Songs, then your playlists. Empty state: "Create playlist" and "Browse music". It makes no API calls.
- **Where it is now:** screens/Library.jsx; App.jsx:428-435.
- **Depends on:** shell props (likes, playlists), `useDownloadCount`.
- **Must preserve:** the Library tab stays active on Downloads and Recorded Songs.
- **New implementation:** UI. Backend not involved.
- **How it will be tested:** Browse.test.jsx "Library marked while Recorded Songs is open".

#### F-059 Liked songs
- **What it does:**
  - An idempotent like/unlike; every track list carries the heart flag.
  - `LikeButton` is optimistic with rollback, has a heart-pop animation and stops the tap from reaching the row.
  - `#/liked` re-fetches whenever the count changes and shows the `liked_at` column.
  - The sidebar shows the count.
  - Empty state: "Songs you like will live here".
- **Where it is now:** routers.py:819-839; db.py:706-742; PlayerProvider.jsx:133-163; components/Motion.jsx:12-45; screens/LikedSongs.jsx:18-22.
- **Depends on:** `liked_songs`; `GET /library/likes` (default limit 500, up to 1000).
- **Must preserve:** PUT, not POST; newest first; recordings (string ids) cannot be liked; a 401 signs out.
- **New implementation:** UI + Playback (state). Backend reused as is.
- **How it will be tested:** test_library.py like tests. New UI test for the optimistic rollback.

#### F-060 Hand-made playlists (create, list, delete)
- **What it does:**
  - "Create Playlist" (sidebar, Library) opens NameDialog (F-133), then `#/playlist/<id>/add`.
  - Delete asks "This can't be undone." and then goes to Library.
  - The list is ordered by `updated_at` DESC.
  - On the playlist screen, a load error shows only a notice; the empty state is a big "+" with "Add songs".
- **Where it is now:** routers.py:843-904; db.py:748-883; App.jsx:324-338, 453; UserPlaylist.jsx:207-216, 248-256; Bits.jsx:134-166.
- **Depends on:** `user_playlists`, `user_playlist_tracks`.
- **Must preserve:**
  - Name 1-120; description ≤500.
  - Kept separate from hobby playlists.
  - Delete cascades to the tracks and the share link.
  - Every change bumps `updated_at`.
- **New implementation:** UI + API. Backend reused as is.
- **How it will be tested:** test_library.py playlist tests.

#### F-061 Playlist editing (name, description, cover)
- **What it does:**
  - Inline name (max 120) and description (max 500).
  - Tap the cover to crop it to a 400 px square (ImageCrop, F-135).
  - "Use song artwork" (`cover_image:""`) appears only when the cover is a `data:` URL.
- **Where it is now:** screens/UserPlaylist.jsx:149-177, 225, 266-301; routers.py:882-895; ImageCrop.jsx.
- **Depends on:** `PATCH /library/playlists/{id}`.
- **Must preserve:** cover data URL ≤400k chars (server limit); the client re-encodes as JPEG starting at quality 0.86 and steps down by 0.12 while the data URL is longer than 380 000 **characters** and the quality is above 0.4 (so the lowest quality used is 0.38; ImageCrop.jsx:77-81); the cover falls back to the first track's art.
- **New implementation:** UI. Backend reused as is.
- **How it will be tested:** test_profile_media.py cover tests.

#### F-062 Add songs to a playlist (sheet and wide-screen popup)
- **What it does:**
  - **AddSongs sheet:** multi-select; songs already in the playlist are disabled; debounced browse (playable only); Load more; "Add N songs".
  - **AddToPlaylist popup:** a row button on wide screens that adds the song to a chosen playlist.
- **Where it is now:** components/AddSongs.jsx:10-122 (`addToPlaylist` :57); components/AddToPlaylist.jsx:10-140 (:27); App.jsx:599-602; routers.py:907-921.
- **Depends on:** `POST /library/playlists/{id}/tracks`, `/catalogue/tracks`.
- **Must preserve:** adding appends after the current max position, skips duplicates and validates every id (404 on any unknown id).
- **Known gap:** AddToPlaylist is not an Overlay, so Back and the edge swipe treat it badly.
- **New implementation:** UI + Navigation (dismissable by Back). Backend reused as is.
- **How it will be tested:** test_library.py. New UI test for Back closing the popup.

#### F-063 Remove and reorder playlist tracks
- **What it does:** remove a row; reorder by drag or keyboard arrows. The reorder is optimistic and calls `followReorder` so the play queue follows, then `reorderPlaylist`, and rolls back on error.
- **Where it is now:** UserPlaylist.jsx:179-205; routers.py:924-941; PlayerProvider.jsx:186-195.
- **Depends on:** `DELETE .../tracks/{id}`, `PUT .../order`.
- **Must preserve:** a partial order is safe (listed ids first, the rest keep their relative order); the queue follows only when shuffle is off.
- **New implementation:** UI + Playback. Backend reused as is.
- **How it will be tested:** test_library.py reorder tests. New queue-follow unit test.

#### F-064 Playlist sharing (public link)
- **What it does:** ShareDialog has "Make a link" (`POST .../share`), Copy (clipboard, falling back to selecting the text) and "Stop sharing" (`DELETE .../share`). The button shows "Shared" once a token exists.
- **Where it is now:** UserPlaylist.jsx:21-115; routers.py:945-961; db.py:889-924.
- **Depends on:** `playlist_shares` (token from `secrets.token_urlsafe(16)`).
- **Must preserve:** sharing twice gives the same link; revoke or delete kills it; the URL is `origin + pathname + #/shared/<token>`.
- **New implementation:** UI. Backend reused as is. The share URL format must still open on the web and in the app (deep link: Stage 2).
- **How it will be tested:** test_library.py share tests. Device: share via Android share sheet / clipboard.

#### F-065 Shared playlist page and "Save a copy"
- **What it does:**
  - A public shell rendered whether signed in or not, with its own player.
  - The track list is read-only: no hearts, add, reorder or download.
  - Signed-in visitors get "+ Save a copy", which creates a playlist with description "Saved from <owner>" and navigates to it.
  - Signed-out visitors get a "Try TuneMate" pitch.
  - The header has a brand link plus "Open my library" (signed in) or "Sign in or create an account" (signed out), both `href="#/"`.
  - Its `<Player/>` has no `onExpand`, so the full-player buttons do nothing and the now-playing panel toggle is hidden.
  - A 404 (`SHARE_NOT_FOUND`) shows "This playlist is no longer shared…".
- **Where it is now:** screens/SharedPlaylist.jsx:22-48, 132; App.jsx:607-612, 687-691, 802-809; routers.py:964-983.
- **Depends on:** `GET /shared/{token}` (public, token 8-64 chars).
- **Must preserve:**
  - Only `owner_name` is exposed (no email, no ids); `liked` is always false; credits are included.
  - No write routes on the shared router.
  - Never stored as the last route.
  - Plays from shared links are not recorded.
- **New implementation:** UI + Navigation. Backend reused as is.
- **How it will be tested:** test_library.py sharing; test_preferences.py::test_shared_playlists_expose_no_preferences. Device: open a share link signed out.

#### F-066 Recently played
- **What it does:** logs play starts and lists distinct tracks by their latest play. Shown as the Profile "Recently played" stat tile (count of `api.recent()`; tapping it goes to **Home**) and used as the fallback for Jump back in.
- **Where it is now:** routers.py:987-1006; db.py:930-945; api.js:268-270; Profile.jsx:124, 146.
- **Depends on:** `recently_played`, `user_preferences`.
- **Must preserve:** not recorded when personalisation is not in effect (still returns 204); limit 1-50 (default 20).
- **New implementation:** UI + API. Backend reused as is. A dedicated screen is a Stage 2 decision.
- **How it will be tested:** test_library.py recently-played tests.

### 5.9 Playback engine & player UI

#### F-067 Playback engine
- **What it does:**
  - One `<audio>` element at the root that is never unmounted.
  - `playTracks(tracks, start, meta)` drops tracks without `audio_url` ("Nothing here can be played yet") and starts at the requested track id. It keeps the context `{kind, id, name, hobbyId}`, which shows as "Playing from".
  - Track start: reset the position, `load()` then `play()`, then `api.logPlay(id)` on success (not for recordings).
- **Where it is now:** player/PlayerProvider.jsx:43-66, 166-199, 420-450, 515-547.
- **Depends on:** `track.audio_url`; `POST /library/recent/{id}`.
- **Must preserve:**
  - Unplayable tracks never enter the queue.
  - `NotAllowedError` shows "Press play to start"; an error shows "Playback unavailable - skipping" and skips to the next track.
  - Never use `/tracks/{id}/stream`.
- **New implementation:** Playback (this layer must own playback natively on Android so background play is reliable). Backend reused as is.
- **How it will be tested:** new engine unit tests (there are none today). Device: play, screen off 30 min, autoplay of the next track in the background.

#### F-068 Transport controls
- **What it does:**
  - `next` (+1; wraps only with repeat-all).
  - `previous` (restarts the track if more than 3 s in, otherwise steps back).
  - `toggle`, `seek`.
  - Volume (persisted) and a separate mute flag.
- **Where it is now:** PlayerProvider.jsx:51-54, 214-265.
- **Depends on:** localStorage `tunemate.volume` (default 0.9).
- **Must preserve:** the 3-second previous rule; play errors other than `AbortError` show "Playback unavailable".
- **New implementation:** Playback. Backend not involved.
- **How it will be tested:** new unit tests. Device: headset buttons.

#### F-069 Mini player
- **What it does:**
  - Left half (cover, title, artist or the problem text) opens the full player. Like button.
  - Middle: shuffle (dot when on), previous, play/pause, next, repeat (Repeat1 icon). Seek slider with times.
  - Right: sleep, queue popup, mute, volume, now-playing panel toggle, maximise.
  - Phones (≤700 px) show only the cover/title, like and transport.
  - Hidden when there is no track (class `no-player`).
- **Where it is now:** components/Player.jsx:110-219; styles.css:1027-1030.
- **Depends on:** the player context.
- **Must preserve:** the sleep countdown shows as `m:ss` or "end".
- **New implementation:** UI. Backend not involved.
- **How it will be tested:** new UI test. Device visual check.

#### F-070 Full-screen player
- **What it does:**
  - Blurred cover backdrop and "Playing from <context.name>".
  - Toggle between art view and queue view (QueueList with drag reorder).
  - Download button (explains why when unavailable), Like, seek, controls, sleep timer.
  - Slides up; closing plays a 260 ms slide-down. It closes itself if the track disappears. Escape closes it.
- **Where it is now:** components/FullPlayer.jsx:27-38, 84, 99-107.
- **Depends on:** the player context; F-077.
- **Must preserve:** it is a history entry (F-104), and Back closes it without touching the music.
- **New implementation:** UI + Navigation. Backend not involved.
- **How it will be tested:** navigation.test.jsx "the full-screen player" (2). Device: Back closes the full player.

#### F-071 Now-playing panel (desktop)
- **What it does:** a right column, hidden at ≤1180 px, open by default. Shows big art, title, artist, Like or "Your recording · version", and Download. Facts: Artist, Genre, Length, **Credit** (licence attribution), Playing from. "Next up" shows the next 3.
- **Where it is now:** components/NowPlayingPanel.jsx:21-22, 54; App.jsx:116, 501, 585.
- **Depends on:** track `credit`.
- **Must preserve:** it is the only place the licence credit is shown today. CC BY attribution is a concern (§9).
- **New implementation:** UI. Backend not involved.
- **How it will be tested:** Regional.test.jsx "no credits section" (related). New test: the credit is visible somewhere.

#### F-072 Track list behaviour
- **What it does:**
  - Tapping a row plays the list from that row. Taps on buttons, links or inputs are ignored, and so is the release after a drag. Enter or Space plays the row.
  - Rows without audio are dimmed ("No audio" on wide screens).
  - Shows a downloaded badge.
  - Row cascade animation from `--i`.
- **Where it is now:** components/TrackList.jsx:85-92, 194.
- **Depends on:** the player context.
- **Must preserve:** no play control on unplayable rows.
- **New implementation:** UI. Backend not involved.
- **How it will be tested:** new UI tests.

#### F-073 Keyboard shortcuts
- **What it does:** Space play/pause; Shift+→/← next/previous; →/← seek ±5 s; M mute; Escape closes the full player.
- **Where it is now:** PlayerProvider.jsx:364-403; FullPlayer.jsx:32-36.
- **Depends on:** nothing.
- **Must preserve:** ignored when Ctrl, Meta or Alt is held, and in input, textarea, select or contenteditable.
- **New implementation:** UI (web; mostly irrelevant on phone). Backend not involved.
- **How it will be tested:** new unit test (web only).

#### F-074 Web Media Session
- **What it does:** sets `MediaMetadata` (title, artist, album = genre or "TuneMate", 300×300 artwork) and the play, pause, nexttrack and previoustrack handlers.
- **Where it is now:** PlayerProvider.jsx:452-474.
- **Depends on:** `navigator.mediaSession`.
- **Must preserve:** artwork is declared as image/jpeg whatever the real type.
- **New implementation:** Playback (web). On Android it is replaced by the native session (F-114).
- **How it will be tested:** device: browser lock-screen controls.

#### F-075 Listening-event tracking (client)
- **What it does:** counts real playing time per play from `begin` to the next track, the end or `stop`. Timeupdate steps over 3 s are ignored, so seeks don't count.
  - **Outcome:** `complete` (ended), `skip` (<30 s), `partial`, `stopped` (page hide, sign-out, unmount). Plays under 1 s are dropped unless complete. Repeat-one loops are counted.
  - **Event shape:** `{client_id, track_id, started_at (timezone-aware ISO), seconds, outcome, context, offline}`; `offline` is true when the play happened without a connection.
  - **Queue:** `tm-listen-queue`, max 500, batches of 100, one upload in flight. Flushed on mount, every 60 s, on hidden (keepalive), on pagehide and on online.
- **Where it is now:** player/listening.js:45-205; PlayerProvider.jsx:98-131, 420-433, 524-527; api.js:70-82, 233-234 (`fetch` with `keepalive`; there is no `sendBeacon`).
- **Depends on:** localStorage `tm-listen-queue`; JWT `sub` (owner); `POST /me/listening-events`.
- **Must preserve:**
  - `client_id` UUID for idempotency.
  - Owner isolation; the owner is stripped before upload.
  - A failed batch is retried unchanged.
  - `personalisation_off` pauses the tracker and drops the owner's queue.
  - Recordings and signed-out plays are never recorded.
  - Context keys like `hobby:12`.
- **New implementation:** Playback + Persistence. Backend reused as is. The queue must survive process death.
- **How it will be tested:** listening.test.js (15) behaviours carry over. Device: listen offline, reconnect, and check the upload.

#### F-076 Listening events ingestion (server)
- **What it does:** a batch upload of finished plays.
- **Where it is now:** routers.py:1146-1200; db.py:1005-1036.
- **Depends on:** `listening_events`, `tracks`, `users.timezone`.
- **Must preserve:**
  - 1-100 events per batch.
  - `client_id` `^[A-Za-z0-9_-]{8,64}$`; `track_id` > 0; `seconds` 0-14400.
  - `started_at` must be timezone-aware (a naive time is rejected); `outcome` is one of `complete|skip|partial|stopped`; `offline` is a boolean, default false.
  - Context regex `^[a-z_]{1,20}(:[A-Za-z0-9_-]{1,40})?$`.
  - Idempotent by `(user_id, client_id)`.
  - Drops plays older than 30 days or more than 5 minutes in the future, and unknown tracks.
  - Caps seconds at track length + 30 s.
  - `local_hour` is computed on the server.
  - The reply has `reason:"personalisation_off"` when personalisation is off.
- **New implementation:** API. Backend reused as is.
- **How it will be tested:** test_preferences.py listening tests.

### 5.10 Queue, shuffle, repeat & sleep timer

#### F-077 Queue model and "Up next"
- **What it does:**
  - `queue`, `order` (a permutation of indices) and `cursor`.
  - `jumpTo` (tap to jump) and `moveInQueue` (drag; the cursor follows the playing song).
  - Shown in the mini-player popup (desktop), the full player's queue view and the panel's "Next up".
  - `addToQueue` and `clear` exist with **no UI caller**.
- **Where it is now:** PlayerProvider.jsx:29-46, 201-211, 290-312; Player.jsx:50-99, 126-135.
- **Depends on:** nothing.
- **Must preserve:** de-duplicated append in `addToQueue`; the queue is not persisted today (a gap).
- **New implementation:** Playback + UI. Backend not involved. A standalone Queue screen and "Play next / Add to queue" are Stage 2 decisions.
- **How it will be tested:** new unit tests for the queue maths. Device: drag-reorder the queue on a phone.

#### F-078 Shuffle
- **What it does:** `shuffled(count, first)` keeps the current track first and Fisher-Yates shuffles the rest. Turning it off restores the original order and keeps the current track. The PlayBar "Shuffle" turns shuffle on and pre-shuffles the list.
- **Where it is now:** PlayerProvider.jsx:29-38, 267-283; Bits.jsx:182-196.
- **Depends on:** nothing.
- **Must preserve:** `playTracks` respects the current shuffle state.
- **New implementation:** Playback. Backend not involved.
- **How it will be tested:** new unit tests.

#### F-079 Repeat
- **What it does:** cycles off → all → one. Repeat-one uses `audio.loop`, unless the sleep timer is set to end of track. `onEnded` calls `next()` unless repeat-one.
- **Where it is now:** PlayerProvider.jsx:285-288, 414-418, 531-540.
- **Depends on:** nothing.
- **Must preserve:** next wraps only with repeat-all.
- **New implementation:** Playback. Backend not involved.
- **How it will be tested:** new unit tests.

#### F-080 Sleep timer
- **What it does:** 15 / 30 / 45 / 60 minutes or end of track, plus "Turn off timer". At 0 it fades out over 4 s (20 steps × 200 ms), pauses and restores the volume.
- **Where it is now:** PlayerProvider.jsx:60-62, 314-362, 414-418, 531-537; Player.jsx:14-48; FullPlayer.jsx:99-107.
- **Depends on:** nothing.
- **Must preserve:** end-of-track mode overrides the repeat-one loop; "end of track" wording in the full player.
- **New implementation:** Playback (it must work with the screen off). Backend not involved.
- **How it will be tested:** new unit test with fake timers. Device: 15-minute timer with the screen locked.

#### F-081 Drag reorder primitive
- **What it does:** pointer-event drag (not HTML5 drag and drop).
  - The grip grabs immediately; a row needs a 380 ms long press on touch, cancelled by an 8 px move; 14 ms vibration.
  - The drop slot is the number of rows whose midpoint is above the pointer.
  - Auto-scrolls within 70 px of the edges.
  - The release click is suppressed for 120 ms.
  - Keyboard ↑/↓ on the grip.
  - Prevents the context menu (long-press menu) on the rows.
  - Used by TrackList (playlist rows) and by QueueList (the full player's queue).
- **Where it is now:** frontend/src/useDragReorder.js (context menu :140); TrackList.jsx:85-92; components/Player.jsx:50 (`QueueList`, also used by the full player).
- **Depends on:** the `body.is-dragging` class.
- **Must preserve:** it blocks the edge swipe while dragging.
- **New implementation:** UI. Backend not involved.
- **How it will be tested:** new gesture test. Device check.

### 5.11 Offline downloads

#### F-082 Download rights and licence credits (server)
- **What it does:** every `TrackOut` carries `downloadable` and `download_reason`, plus licence, licence URL, attribution URL and credit.
- **Where it is now:** backend/app/regional.py:245-323; routers.py:622-657; data/audius_rights.json.
- **Depends on:** `track_licenses`, `app_meta`.
- **Must preserve:**
  - jamendo / wikimedia / archive are downloadable unless flagged.
  - audius only when the artist allowed it.
  - kaggle and anything else never.
  - Keep the reason strings exactly, e.g. "The artist hasn't allowed downloads of this song".
  - Audius rows are re-applied only when the file hash changes (loaded at boot, F-136).
  - Jamendo's per-track `audiodownload_allowed` flag should be honoured (research/04 §3); today all Jamendo rows count as downloadable unless flagged.
  - There is no takedown process, only withdrawal of an entry from the regional file (research/04 §4).
- **New implementation:** API. Backend reused as is.
- **How it will be tested:** test_downloads.py (4); test_round3.py Audius test; test_regional.py credit test.

#### F-083 Offline song store
- **What it does:** saves allowed songs (audio Blob plus cover) to IndexedDB `tunemate-offline`, per account.
  - Streaming fetch with progress at about 2% steps, and cancel.
  - The content-type check accepts `audio/*` or `application/octet-stream` (a missing header counts as `audio/mpeg`) and refuses anything else (downloads.js:115-116).
  - A failed cover does not block the save.
  - `saveAll` runs one at a time and stops on a quota error.
  - `remove`, `removeAll`; `list()` newest first.
  - `navigator.storage.persist()` is requested once.
- **Where it is now:** frontend/src/offline/downloads.js:25-27 (KEEP whitelist), 37-44, 46-363 (DB :286-334); App.jsx:683-685.
- **Depends on:** IndexedDB `meta` (index `owner`) and `audio`; key `"<owner>:<trackId>"`; CORS-readable music hosts.
- **Must preserve:**
  - Audio and meta are written in one transaction; switching owner aborts active downloads; only `downloadable && audio_url`; friendly errors for quota, cancel and network.
  - `meta` record shape: `{key, owner, id, track (only the KEEP whitelist fields), cover (Blob | data URL | null), bytes, savedAt}`. `list()` adds `offline:true` and `playable:true` to each track.
  - React hooks over the store: `useDownloads`, `useSavedIds`, `useDownloadCount`.
- **New implementation:** Persistence (on Android, likely native file storage). Backend reused as is. **The existing downloads must be migrated or deliberately re-downloaded** (§6).
- **How it will be tested:** offline/downloads.test.js (13) behaviours carry over. Device: download 20 songs, kill the app, go to flight mode, play.

#### F-084 Download button and Download all
- **What it does:** a per-song button with a progress ring and an X to cancel, then a remove option. "Download all" on PlayBars and Regional counts what can't be downloaded and ends as "Downloaded". A disabled button in the players shows the reason in a bubble for 3.2 s. List rows show nothing for disallowed songs.
- **Where it is now:** components/DownloadButton.jsx:13-110; TrackList.jsx:194; FullPlayer.jsx:84; NowPlayingPanel.jsx:54; Bits.jsx:197; Regional.jsx:248.
- **Depends on:** F-083.
- **Must preserve:** hidden when nothing in the list is downloadable.
- **New implementation:** UI. Backend not involved.
- **How it will be tested:** DownloadButton.test.jsx (5); round3.test.jsx "downloads that are not allowed" (2).

#### F-085 Downloads screen
- **What it does:** lists saved songs newest first, with count, size and a free-space hint. Shows "Downloading N songs…". Rows are read-only offline, with a remove "−" on each. "Remove all downloads" asks for confirmation. The empty-state text differs online and offline. Likes and add-to-playlist are hidden offline.
- **Where it is now:** screens/Downloads.jsx:11-110.
- **Depends on:** `downloads.list`, `navigator.storage.estimate`.
- **Must preserve:** the offline banner with "Try again" when `onRetry` is given.
- **New implementation:** UI. Backend not involved.
- **How it will be tested:** downloads.test.js list/remove. New screen test.

#### F-086 Offline playback from the saved file
- **What it does:** when a track starts, decide once (the `plan` ref) whether it is saved. If it is, play a `blob:` URL; otherwise, or on failure, stream it. Blob URLs are revoked.
- **Where it is now:** PlayerProvider.jsx:66-96.
- **Depends on:** `downloads.audioUrl`.
- **Must preserve:** downloading or removing the current song never restarts it.
- **New implementation:** Playback + Persistence. Backend not involved.
- **How it will be tested:** new unit test. Device: flight mode playback.

#### F-087 Offline-only app mode and offline banner
- **What it does:**
  - With a token and `navigator.onLine === false`, the app opens straight to `OfflineApp` (Downloads plus the player, no router). "Try again" reloads.
  - The Waking and Down screens offer "Play your downloads", but only when the user is signed in **and** has saved songs on the device (and not on a shared-playlist link); on Waking it appears only once the state is `waking` (App.jsx:774-778).
  - While online, a banner reads "You're offline. Downloaded songs still play." with a Downloads button.
- **Where it is now:** App.jsx:566-572, 614-645, 676-680, 765-776.
- **Depends on:** online/offline events; the downloads IndexedDB.
- **Must preserve:** `onAuthError` is a no-op offline.
- **New implementation:** UI + Navigation. Backend not involved. The rebuild should open fully offline on Android (not `offline.html`).
- **How it will be tested:** new shell test. Device: cold start in flight mode.

#### F-088 Service-worker app-shell cache
- **What it does:** precaches the shell (`/`, `/index.html`, manifest, icons, `/favicon.png`) in `tunemate-v2` and the hashed assets in `tunemate-assets` (trimmed to 80); the hashed asset URLs are parsed out of the HTML. Assets are cache-first; pages are network-first, the last navigated page is stored as `/`, and `/` is the fallback. Other caches are deleted on activate; `skipWaiting` plus `clients.claim`.
- **Where it is now:** frontend/public/sw.js:8-89.
- **Depends on:** Cache Storage.
- **Must preserve:** never intercept the API or music hosts; change the cache name (or keep the cleanup) when the shell changes.
- **New implementation:** web-only Persistence. Needed only if Web stays supported (§9).
- **How it will be tested:** manual browser offline check (no automated test today).

#### F-089 Android offline error page
- **What it does:** when the remote site fails to load, Capacitor shows the bundled "You're offline" page with Try again.
- **Where it is now:** mobile/capacitor.config.json:8; mobile/www/offline.html; android/app/src/main/assets/public/offline.html.
- **Depends on:** Capacitor `errorPath`.
- **Must preserve:** only that a failed load must never leave a blank screen: there must always be a way to retry. The page itself need not be kept. Its wording ("needs the internet to stream music") conflicts with offline downloads.
- **New implementation:** Android native. It is likely replaced by a locally bundled or native UI that works offline.
- **How it will be tested:** device: flight-mode cold start.

### 5.12 Record & Recorded Songs

#### F-090 Microphone capture (Record screen)
- **What it does:**
  - Phases: loading, idle, starting, countdown, recording ⇄ paused, processing, review, saving, saved, error.
  - Opens the mic only on Record, with echo cancellation, noise suppression and AGC off. Pauses TuneMate playback.
  - Optional 3-second countdown. MediaRecorder at 128 kbps with a live canvas waveform.
  - Auto-stops at `max_minutes`. Auto-pauses when the app is hidden or the mic is muted, and finishes when the track ends.
  - The page title becomes "● Recording · TuneMate".
  - Controls: Discard (with Confirm), Stop, Pause/Resume.
  - `BackGuard` makes Back stop and keep the recording (or cancel the countdown). Leaving the screen mid-recording saves a raw draft.
  - Recordings shorter than 1 s are refused.
- **Where it is now:** screens/Record.jsx:15-55, 268, 342-356, 388-441, 528-530, 567-574; record/recorder.js:13-168; record/record.css.
- **Depends on:** getUserMedia, MediaRecorder, AudioContext; Android RECORD_AUDIO, MODIFY_AUDIO_SETTINGS; localStorage `tunemate.record.countdown`.
- **Must preserve:** never record in the background; mic errors map to `MIC_HELP` (denied, no-mic, busy, unsupported, failed); fallback limits are 10 min, 16 MB and 100 MB.
- **New implementation:** UI + Android native (mic permission) + Navigation (BackGuard). Backend not involved.
- **How it will be tested:** record.test.jsx "Record" cases carry over. Device: record 1 minute, lock the screen (it should pause), press Back (it should stop and keep).

#### F-091 Recording clean-up and encoding
- **What it does:**
  - Decode at 48 kHz; fold to mono if the correlation is ≥0.97.
  - Keep the original, re-wrapped as Ogg Opus via WebCodecs when possible.
  - Clean in a Worker: HPF 50 Hz → spectral denoise up to 12 dB → EQ ≤3 dB → silence trim → 2:1 compression → −14 LUFS → −1.5 dBFS limiter.
  - Encode as Opus, or WAV if it fits.
  - Shows a progress ring and a step list. Errors "silent" and "too-big"; "Try cleaning again".
- **Where it is now:** record/process.js:58-97; clean.worker.js; dsp.js:478-561; encode.js:110-199.
- **Depends on:** OfflineAudioContext, Worker, WebCodecs `AudioEncoder`.
- **Must preserve:** the DSP numbers above; only one full audio copy alive at a time (transferred buffers).
- **New implementation:** UI / client DSP. Stage 2 must decide whether to port the DSP or reuse the JS. Backend not involved.
- **How it will be tested:** record/dsp.test.js (15); record.test.jsx Ogg Opus writer.

#### F-092 Recording review and compare
- **What it does:**
  - A title field.
  - A compare player that switches between Cleaned and Original at the same moment, offset by the trim.
  - A clickable waveform with arrow-key seek.
  - Pauses the main player while previewing.
  - Summary chips. Re-record and Delete each go through a Confirm.
- **Where it is now:** Record.jsx:140-246.
- **Depends on:** the processed draft.
- **Must preserve:** the switch keeps the same moment in the song.
- **New implementation:** UI + Playback. Backend not involved.
- **How it will be tested:** record.test.jsx "review of both versions".

#### F-093 Recording drafts (unsaved recording kept on device)
- **What it does:** keeps one raw or processed draft in IndexedDB `tunemate-record` / `drafts` / key `current` until Save or Delete. On opening Record, a processed draft goes straight to review and a raw draft is processed again.
- **Where it is now:** record/library.js:10-51; Record.jsx:307, 316, 328-354, 384, 458, 506.
- **Depends on:** IndexedDB, with a memory fallback.
- **Must preserve:**
  - One slot per device. The owner is checked on read, so another account's draft is hidden. It is not deleted on read, **but a new owner's `put` overwrites it**, because there is only one slot.
  - Raw draft shape `{owner, id, recordedAt, raw:{blob, mime}, durationMs}`. A processed draft adds `title, original, cleaned|null, report, peaks, cleanedDurationMs, preferred`.
  - A raw draft is kept only if the recording is at least 1 s long; a silent recording clears it.
  - The draft is kept when saving fails. The UI message on return is "Your last recording wasn't saved yet".
- **New implementation:** Persistence. Backend not involved. **Migrate the existing draft** (§6).
- **How it will be tested:** record.test.jsx "brings back an unsaved recording…", "keeps the recording when saving fails". Device: kill the app mid-recording, then reopen.

#### F-094 Save recording to account
- **What it does:**
  1. Checks the quota. If both versions don't fit, saves only the preferred one; if that doesn't fit either, shows an error.
  2. `POST /me/recordings`.
  3. Uploads each version with an XHR PUT and shows progress.
  4. On failure, deletes the half-created recording and keeps the draft.
  
  The Saved screen shows "Open Recorded Songs" and "Record another".
- **Where it is now:** Record.jsx:463-520; api.js:279-309.
- **Depends on:** F-095 endpoints.
- **Must preserve:** nothing uploads before Save; rollback on failure.
- **New implementation:** UI + API client. Backend reused as is.
- **How it will be tested:** record.test.jsx save tests; test_recordings.py.

#### F-095 Recordings storage and signed audio (server)
- **What it does:**
  - Metadata first, then up to two versions (original, cleaned).
  - Audio is stored as 256 KB chunks in the database.
  - It is played through 12-hour signed links with Range support.
- **Where it is now:** backend/app/recordings.py:127-144, 172-313; schema.sql:388-422.
- **Depends on:** `recordings`, `recording_files`, `recording_chunks`; RECORDING_MAX_FILE_MB (16), RECORDING_QUOTA_MB (100), RECORDING_MAX_MINUTES (10); JWT_SECRET.
- **Must preserve:**
  - Title 1-120; duration 500 ms-4 h; peaks ≤400 values (clamped 0-1, 3 decimals); processing JSON ≤8000 chars.
  - MIME whitelist `audio/webm`, `audio/ogg`, `audio/mp4`, `audio/wav`, plus the aliases `video/webm`, `audio/x-wav`, `audio/wave`, `audio/x-m4a`, `audio/m4a`; then a magic-byte check.
  - Errors: 415 `UNSUPPORTED_AUDIO`; 413 `FILE_TOO_LARGE` / `STORAGE_FULL` / `RECORDING_TOO_LONG` (max minutes + 5 s); 422 `BAD_AUDIO` (also when the body is under 64 bytes, recordings.py:237); 409 `VERSION_MISSING`.
  - The upload `PUT` reads the Bearer token from the request by hand (it takes a raw body, not JSON).
  - `PATCH /me/recordings/{id}` accepts `title` and `preferred` (which version plays). The preferred version falls back to `cleaned`, then `original`, when the chosen one is missing.
  - Content-Length is checked first. Replacing a version subtracts its old size from the quota.
  - Only `ready` recordings are listed; unfinished saves older than 1 h are purged on list.
  - Signed link: `typ=rec`, rid, uid, v, exp 12 h. Responses 200/206/416 with `Cache-Control: private, max-age=3600` and `nosniff`. 403 `LINK_EXPIRED` / `FORBIDDEN`.
  - Delete is explicit.
- **New implementation:** API. Backend reused as is.
- **How it will be tested:** tests/test_recordings.py (7, including the Postgres translation).

#### F-096 Recorded Songs screen
- **What it does:**
  - The hero shows count, total duration and used/quota.
  - PlayBar (no download) plus a "Record" button. Custom rows with an equaliser on the current one; tapping a row plays it.
  - `toTrack()` turns a recording into a track: id `rec:<id>`, `kind:"recording"`, signed `audio_url`.
  - "More" sheet: Play, Rename (NameDialog, `PATCH {title}`), "Play the other version" (`PATCH {preferred}`), Details (sizes, MIME types, summary), Delete (Confirm).
  - Empty state: "No recordings yet" with "Record a song".
- **Where it is now:** screens/RecordedSongs.jsx:22-71, 205-223; record/library.js:106-127 (`isRecording` :127 has no caller).
- **Depends on:** `GET/PATCH/DELETE /me/recordings`.
- **Must preserve:** recordings stay out of listening history, likes and downloads (`downloadable:false`).
- **New implementation:** UI + Playback. Backend reused as is.
- **How it will be tested:** record.test.jsx Recorded Songs cases. Device: play a recording after 12 h (the signed link must be refreshed).

### 5.13 Notifications

#### F-097 In-app notifications (server)
- **What it does:** event notifications with an unread count.

  | Kind | Written by | Link |
  |---|---|---|
  | `mixes` | first build of the day | `#/mix/reco:<key>` |
  | `daily` | first daily-playlist build of the day | `#/mix/daily:<kind>` |
  | `reminder` | the tick (every reminder past suppression, even when no push went out) | `#/hobby/<playlist_id>`, or `#/ai` when the hobby has no playlist |
  | `recap` | lazily, from day 28 of the month | `#/insights/<YYYY-MM>` |
  | `playlist` | hobby playlist refresh | `#/hobby/<id>` |
  | `account` | welcome, history cleared, recommendations reset | `#/` or `#/profile` |

- **Where it is now:** backend/app/notify.py:35, 62-72; routers.py:1302-1337.
- **Depends on:** `notifications`, `listening_events`.
- **Must preserve:**
  - Welcome and recap rows are written lazily on every list or unread call, before counting, so the bell and the list always agree.
  - Dedupe keys: `welcome`, `recap:<YYYY-MM>`, `mixes:<date>`, `daily:<date>`, `reminder:…`, `refresh:…`, `reset:<unix>`, `cleared:<unix>`.
  - Caps: title 140, body 300, key 120.
  - 90-day retention; the list returns at most 50.
  - The links are hash routes (see F-040 on route format).
- **New implementation:** API. Backend reused as is.
- **How it will be tested:** test_round3.py notification tests.

#### F-098 Notifications screen and bell
- **What it does:**
  - The top-bar bell shows an unread badge capped at "9+". It polls every 60 s, on mount, when the tab becomes visible and on every route change.
  - The list: tapping a row marks it read (optimistic) and navigates to its link. "Mark all read".
  - Icons by kind. Relative times: "Just now", "N min ago", "N h ago", then a date.
  - Empty state: "Nothing yet".
- **Where it is now:** screens/Notifications.jsx:14-51; App.jsx:91-101, 405-407, 556-561.
- **Depends on:** `/me/notifications`, `/unread`, `/{id}/read`, `/read-all`.
- **Must preserve:** the bell count matches the list from the start.
- **New implementation:** UI + Navigation. Backend reused as is.
- **How it will be tested:** round3.test.jsx Notifications (2).

### 5.14 Insights & recap

#### F-099 Listening insights overview
- **What it does:**
  - Period chips "7 days" / "30 days" / "Year" / "All time" (entry state). The API values are `7d|30d|365d|all` ("Year" sends `365d`; the server default is `all`). Insights.jsx:16.
  - Stats: listened time (shown in a human-readable format, e.g. hours and minutes), plays, distinct songs, active days.
  - Top 5 songs (tap to play; a song that is not playable is disabled) and top artists.
  - SVG charts: by hour (labels every 6), by weekday, month by month (only when there is more than one month). Each chart carries an `aria-label` summary for screen readers.
  - Shares for genres, languages and states, with a note about untagged time.
  - Up to 6 recap cards (only for "All").
  - A notice when personalisation is off (minor or turned off).
- **Where it is now:** screens/Insights.jsx:134-265; insights.css; backend/app/insights.py; routers.py:1272-1285.
- **Depends on:** `/me/insights?period=`, `/me/preferences`; `listening_events`, `track_tags`.
- **Must preserve:** language and region shares report untagged seconds rather than guessing; weekdays start on Monday; everything is in local time; `since` is the first recorded play.
- **New implementation:** UI. Backend reused as is.
- **How it will be tested:** Insights.test.jsx (8); test_personalise.py insights tests.

#### F-100 Monthly recap
- **What it does:**
  - `#/insights/<YYYY-MM>` shows a facts grid (new artists, busiest weekday, peak hour…), "New to you" artists, top songs and an hour chart.
  - A month with fewer than 5 plays gives 404 `NO_RECAP` and "There isn't enough listening that month…".
  - Home shows a recap button "Your <Month> in Music".
- **Where it is now:** Insights.jsx:267-333; routers.py:1288-1299; Home.jsx:40-43, 213-224.
- **Depends on:** `/me/insights/recap/{month}`.
- **Must preserve:** the month must match `^\d{4}-\d{2}$`, otherwise the Overview shows; the threshold is 5 plays.
- **New implementation:** UI. Backend reused as is.
- **How it will be tested:** Insights.test.jsx recap tests; test_personalise.py recap test.

### 5.15 Profile

#### F-101 Profile page
- **What it does:**
  - Avatar (F-010) and name (F-009).
  - Stats grid: Liked, Playlists, Hobbies (→ `#/ai`), Recently played (→ Home).
  - Music preferences (F-013), Privacy (F-014-F-017), Reminders (F-036).
  - Settings: timezone, phone (F-008), Sign out.
- **Where it is now:** screens/Profile.jsx:107-436; ProfilePreferences.jsx.
- **Depends on:** `/auth/me`, `/auth/me/avatar`, `/auth/me/phone*`, `/auth/methods`, `/library/recent`, `/me/preferences`, `/reference`.
- **Must preserve:** all the sub-features listed above.
- **New implementation:** UI. Backend reused as is. Splitting out a Settings screen is a Stage 2 decision.
- **How it will be tested:** round3.test.jsx Reminders. New Profile screen tests.

#### F-102 Profile menu (top bar)
- **What it does:** the avatar button opens a menu with Profile, Your library, Liked songs and Sign out. It closes on a click outside or Escape.
- **Where it is now:** Profile.jsx:36-80.
- **Depends on:** nothing.
- **Must preserve:** the four items (Profile, Your library, Liked songs, Sign out); closing on a click outside or Escape. The current gap: it is not closed by Back.
- **New implementation:** UI + Navigation. Backend not involved.
- **How it will be tested:** new test: Back closes the menu.

### 5.16 Navigation & app shell

#### F-103 Hash router with real history
- **What it does:**
  - Parses `#/name/id/extra` (each part decoded). A numeric `id` becomes a Number; an empty `id` stays `""`; an empty `extra` becomes undefined.
  - `go()` percent-encodes and is a no-op when the hash is unchanged (no duplicate entries). `replace()` adds no entry.
  - Unknown names fall back to Home.
  - Every entry is stamped `history.state.idx`.
  - Each `.page` is keyed per route, and `data-dir` drives the slide direction.
- **Where it is now:** frontend/src/navigation.js:35-45, 120-201; App.jsx:62-68, 386-499, 578-581.
- **Depends on:** the History API; sessionStorage `tm-last-idx` (written only, dead).
- **Must preserve:**
  - Direction values (navigation.js:122-198): `forward` (new entry), `back` (to a lower index), `again` (browser Forward onto an existing entry), `replace`. They drive the slide animation and scroll restore.
  - `popstate` fires before `hashchange`. The index is updated in `popstate` only for same-address entries (the full-player entry, F-106); for an address change it is left for `hashchange`, which needs the old index to tell Back from Forward.
  - Every link format the server emits (F-040, F-097, including `#/ai` from reminders) and the share URL (F-064) must keep resolving; the hobby route needs a numeric id; `#/regional//<lang>`.
- **New implementation:** Navigation (rebuilt on the chosen stack's navigator, with a route/deep-link table). The backend needs no change if the link formats are kept.
- **How it will be tested:** navigation.test.jsx "going back through screens" (5) as behaviour specs. Device: the deep-link matrix.

#### F-104 Unified Back
- **What it does:** closes the top popup first, then steps back in history, then replaces the screen with the fallback, and returns false at root. Android Back and the edge swipe pass `"home"`.
- **Where it is now:** navigation.js:77-117, 207-240; App.jsx:65-84.
- **Depends on:** the `dismissers` stack (filled by `Overlay` and `useDismiss`, F-133), the `.scrim` fallback and `BACK_GAP` 300 ms.
- **Must preserve:**
  - An undismissable popup swallows Back.
  - One gesture reported twice goes back once.
  - Opening on an inner screen: the first Back goes to Home, the second reports root.
  - **The app never closes from an inner screen.**
- **New implementation:** Navigation + Android native. Back must work on every state, including Waking, Auth and Offline (a gap today). Backend not involved.
- **How it will be tested:** navigation.test.jsx and round3.test.jsx "Back with a popup open" as specs. Device: a Back matrix across every screen and overlay, plus predictive back on Android 14+.

#### F-105 Edge swipe back
- **What it does:** a swipe from the left edge, with an arrow that follows the finger, triggers back.
- **Where it is now:** frontend/src/useEdgeSwipe.js:1-103; styles.css:1254-1263.
- **Depends on:** the body classes `modal-open` and `is-dragging`; `.bin-layer`.
- **Must preserve:**
  - Thresholds: start within 28 px of the edge; activate when dx > 10 and dx > 1.3·|dy|; before activation, cancel (treat as a scroll) only when `|dy| > 12 && |dy| > dx` (useEdgeSwipe.js:63); ready at 76 px.
  - Blockers: `input[type=range]`, `.crop-frame`, `.grip`, `select`, `textarea` (:21), and sideways rows matching `.no-swipe, .chips, .swipe, .hs-track, .mix-row, .tiles` (:22) that are scrolled (`scrollLeft > 2`, :28). A row at scrollLeft 0 does not block.
- **New implementation:** Navigation. On Android, Stage 2 decides whether to rely on the system back gesture instead. Backend not involved.
- **How it will be tested:** navigation.test.jsx "the edge swipe" (4). Device check.

#### F-106 Full player as a history entry
- **What it does:** opening the full player pushes a same-URL entry (`overlay:"player"`). Back closes it and the music keeps playing.
- **Where it is now:** navigation.js:159-169, 250-281; App.jsx:89-90, 587-589.
- **Depends on:** `history.state.overlay`.
- **Must preserve:** moving forward onto a player entry with no track steps back past it; closing with the button leaves no extra entry.
- **New implementation:** Navigation. Backend not involved.
- **How it will be tested:** navigation.test.jsx (2).

#### F-107 Scroll memory and per-entry page state
- **What it does:** restores the scroll position on return and keeps filters and tabs per history entry (Search genre/sort/playable, Browse lang, Regional style/search, Insights period).
- **Where it is now:** navigation.js:283-349; App.jsx:68; Search.jsx:45-47; Browse.jsx:67; Regional.jsx:109-110; Insights.jsx:135.
- **Depends on:** sessionStorage `tm-scroll` (max 60), `tm-entry:<idx|hash>:<name>`.
- **Must preserve:** retry the restore for up to 2.5 s while content loads (every 60 ms); the user's own touch or wheel stops it; forward navigation scrolls to the top.
- **New implementation:** Navigation (saved per back-stack entry). Backend not involved.
- **How it will be tested:** navigation.test.jsx "page state per history entry" (2). New scroll-restore test (scroll restore is untested today).

#### F-108 Last-route restore
- **What it does:** writes `tm-last-route` on each hash change and restores it on a cold start with an empty hash, so the app reopens on the last screen after Android kills it.
- **Where it is now:** navigation.js:29-57, 111-117; App.jsx:707-708.
- **Depends on:** localStorage `tm-last-route`.
- **Must preserve:** never remember `#/`, empty or `#/shared/*`; clear on sign-out.
- **New implementation:** Navigation + Persistence. Stage 2 must decide whether to keep this or reset to Home on a true cold start; §6 lists it as navigation state. Backend not involved.
- **How it will be tested:** navigation.test.jsx "opened straight onto an inner screen". Device: process kill via `adb shell am kill`.

#### F-109 Server wake / cold-start screen
- **What it does:** `waitForServer()` polls `/health` before any API call: `checking` → `waking` (after 1.5 s) → `ready` or `down`. The Waking screen says "Connecting" / "Waking up the server" and "This can take up to a minute". The Down screen says "The server is not answering", with Try again and "Play your downloads".
- **Where it is now:** api.js:44-67; App.jsx:648-667, 693-700, 774-800.
- **Depends on:** `GET /health`; the keepalive Worker.
- **Must preserve:** 150 s maximum, a 70 s abort per poll, 2.5 s between polls; 90 s before auth calls.
- **New implementation:** UI + API client. Backend reused as is.
- **How it will be tested:** new unit test with fake timers. Device: first open after the server has slept.

#### F-110 Workspace layout and responsive shell
- **What it does:**
  - Sidebar on desktop (collapses to icons at ≤920 px; it has a playlist list and a Liked count).
  - At ≤700 px, a tab bar: Home, Record, Regional, For you, Library.
  - Top bar: SearchBar, Insights icon, bell, profile menu.
  - The now-playing panel hides at ≤1180 px.
  - Safe areas for the status bar and gesture bar.
- **Where it is now:** App.jsx:504-604; components/Sidebar.jsx; styles.css:925-1040.
- **Depends on:** nothing.
- **Must preserve:** the Library tab is active on Downloads and Recorded Songs; "For you" is active on Hobby; Record replaced Search in the nav.
- **New implementation:** UI + Navigation. The tab set is a Stage 2 decision (brief screens §4.3). Backend not involved.
- **How it will be tested:** Browse.test.jsx navigation (2).

#### F-111 Toasts and the global problem notice
- **What it does:** a toast shows for 4.5 s, tap to dismiss, kinds `info`, `ok` and `warn`, and is re-keyed so the animation replays. A single global `problem` string shows above every page.
- **Where it is now:** App.jsx:115, 119-128, 573-577, 592-597; styles.css:895-918.
- **Depends on:** nothing.
- **Must preserve:** animate the arrival only (nothing invisible when motion is off).
- **Known bug:** `problem` sticks across screens until the next analyze.
- **New implementation:** UI. Backend not involved.
- **How it will be tested:** new UI test.

#### F-112 Launch intro, live logo and motion
- **What it does:**
  - **Launch intro:** a logo equaliser bounce, a grin, a zoom and a fade, once per session (`tm-intro`).
  - **Live logo:** on Waking, Auth and the onboarding done screen.
  - **Motion:** page rise and phone slide directions, row cascade at 22 ms per row, press feedback, heart pop, art-in and text-in on track change, sheet slide-ups.
  - **Auth:** card-in, the segmented-control pill slide, a button sheen, the code badge and per-digit pop, a "checking" bounce while the code is verified (plus the shake, orbs and rotating word of F-005).
  - **Onboarding:** fade, step slide, progress bar, card tick pop.
  - **Record:** breathing orb, countdown pop, blinking REC dot, a background tint while live.
  - **Player and lists:** an equaliser beside the playing row (frozen when paused); play/pause icon swap; full-player backdrop zoom.
  - **Navigation chrome:** a dot under active toggles (e.g. shuffle), tab-icon bounce, card hover lift.
  - Reduced motion is respected.
- **Where it is now:** frontend/index.html:22-62; intro.css; motion.css; styles.css:144-147, 1051-1056.
- **Depends on:** sessionStorage `tm-intro`.
- **Must preserve:** the visual hand-off from the Android splash (#09090b) to the intro; the reduced-motion override. The logo is two equaliser bars over a smile.
- **New implementation:** UI. Backend not involved. Restyled per the Stage 2 theme decision.
- **How it will be tested:** manual visual check; reduced-motion device setting.

#### F-113 API client conventions and read cache
- **What it does:**
  - `ApiError` carries code, message and status.
  - 30 s timeout (70 s for auth); `TIMEOUT` and `OFFLINE` codes.
  - A 3-minute in-memory cache for read-only lists (catalogue, genres, reference, regional), bypassed by searches and cleared on token change and `savePreferences`.
  - `withArt` on every response; XHR uploads with progress.
- **Where it is now:** api.js:13-126, 286-309.
- **Depends on:** env `VITE_API_BASE`.
- **Must preserve:** the client reads `error.code`; `SESSION_ENDED` handling.
- **New implementation:** API client. Backend reused as is.
- **How it will be tested:** new client unit tests.

#### F-133 Overlay primitive and standard dialogs (Confirm, NameDialog)
- **What it does:**
  - `Overlay` is the contract every dialog and sheet depends on. It portals its children to `document.body`, adds `body.modal-open` (which stops `.main` scrolling and blocks the edge swipe, F-105) and registers `useDismiss(onDismiss)` so Back closes it (F-104). Without an `onDismiss`, Back is swallowed instead of leaving the screen.
  - Each dialog's `.scrim` backdrop cancels on a click outside the dialog box.
  - **Confirm:** title, body, a confirm button (default "Delete", styled as danger unless `danger=false`) and Cancel.
  - **NameDialog** (create playlist, rename recording): a name field (max 120, autofocus). An empty name shows "Give it a name" after the first try; a server error is shown as a warning notice; while busy the button reads "Saving…".
- **Where it is now:** components/Bits.jsx:96-116 (Confirm), :121-130 (Overlay), :134-166 (NameDialog); navigation.js:86 (`useDismiss`); styles.css:1169 (`body.modal-open .main { overflow: hidden; }`).
- **Depends on:** the dismiss stack (F-104); the `modal-open` body class.
- **Must preserve:** every popup is closable by Back; the backdrop click cancels; the scroll lock and edge-swipe block while open; the wording above. AddToPlaylist, the queue popup, the sleep menu and the profile menu do **not** use Overlay today (the gaps in §3 item 3) and should in the rebuild.
- **New implementation:** UI + Navigation (one dialog primitive that registers with the back stack). Backend not involved.
- **How it will be tested:** round3.test.jsx "Back with a popup open" carries over. New tests: backdrop click cancels; NameDialog refuses an empty name and shows the server error. Device: Back closes every dialog.

#### F-134 Sideways scrolling rows (HScroll)
- **What it does:** a row that scrolls sideways: swipe on a phone; mouse drag, arrows, shift+wheel or a trackpad on desktop. The page itself never scrolls sideways.
- **Where it is now:** components/HScroll.jsx:1-72; used by screens/Browse.jsx and screens/Regional.jsx.
- **Depends on:** `ResizeObserver` (optional); the `no-swipe` / `hs-track` classes that the edge swipe checks (F-105).
- **Must preserve:**
  - The arrows appear only on the side that has more content (4 px tolerance), only on devices with a hovering pointer, and page by 80% of the width (at least 160 px).
  - A mouse drag of more than 5 px scrolls the row and suppresses the click that follows, so a drag never plays a tile.
  - A row that is scrolled away from its start blocks the edge swipe.
- **New implementation:** UI. Backend not involved.
- **How it will be tested:** new UI test (arrows by edge; drag suppresses click). Device: swipe a row without triggering Back.

#### F-135 Image crop dialog (ImageCrop)
- **What it does:** an Overlay dialog used for the avatar (F-010, 256 px round) and the playlist cover (F-061, 400 px square). The picture is shown in a 260 px crop frame; drag to pan and use a 1-3× zoom slider. Saving draws the framed area to a canvas and returns a JPEG data URL.
- **Where it is now:** components/ImageCrop.jsx:13-117 (frame size :11, pointer pan :59, encode loop :77-81, `.crop-frame` :94, zoom slider :102).
- **Depends on:** Canvas 2D, pointer events with pointer capture; F-133 (Overlay).
- **Must preserve:**
  - Dragging inside `.crop-frame` never triggers the edge swipe (it is a swipe blocker, F-105).
  - Zoom range 1-3 (step 0.01); output sizes 256 px (round avatar) and 400 px (square cover).
  - JPEG quality starts at 0.86 and steps down by 0.12 while the data URL is longer than 380 000 characters and the quality is above 0.4, so the result stays under the server's 400 000-character limit.
- **New implementation:** UI (on Android, Stage 2 may use a native cropper instead). Backend reused as is.
- **How it will be tested:** test_profile_media.py (size and type limits) carries over. New UI test: zoom and pan change the output; a large photo is reduced under the limit. Device: crop a large gallery photo.

### 5.17 Android native integration

#### F-114 Background playback with a native media notification
- **What it does:**
  - A `mediaPlayback` foreground service keeps the app alive while music plays.
  - A MediaStyle notification shows prev, play/pause and next on the shade, lock screen and headset, and relays them to the web player as `toggle`/`next`/`previous`/`pause`.
- **Where it is now:** frontend/src/player/native.js:12-22; PlayerProvider.jsx:476-497; NativePlayerPlugin.java:28-91; PlaybackService.java:35-221; AndroidManifest.xml:41-44.
- **Depends on:**
  - FOREGROUND_SERVICE_MEDIA_PLAYBACK, POST_NOTIFICATIONS.
  - Channel `playback` ("Now playing", IMPORTANCE_LOW, no badge, notification id 1).
  - androidx.media 1.7.0.
  - SharedPreferences `asked_notifications`.
- **Must preserve (behaviour users rely on):**
  - Controls on the lock screen, shade and headset.
  - Tapping the notification opens the app.
  - It can be swiped away when paused.
  - Current mechanics, kept as reference for the rebuild: MediaSession `onStop` sends `pause` (PlaybackService.java:71), while `onPlay` and `onPause` both send `toggle`; the delete intent `ACTION_DISMISS` (`com.tunemate.app.DISMISS`, request code 10) stops the service; the transport buttons use request codes 11-13 (:158-162); `onStartCommand` returns `START_NOT_STICKY`; the cover is fetched with `HttpURLConnection` on a background thread (:178); the static `NativePlayerPlugin.remote()` returns false when there is no bridge (the page is gone), and the service then stops itself (:109).
  - **The rebuild should fix:** no position/seek, the play/pause `toggle` ambiguity, the FGS start-from-background crash risk, the unused `stop()`, and `onTaskRemoved` stopping playback.
- **New implementation:** Playback + Android native. The native layer should own the audio engine. Backend not involved.
- **How it will be tested:** new instrumented tests (media session state). Device: 1 hour screen-off playback, headset buttons, Bluetooth car controls, Doze, swipe the task away.

#### F-115 Android hardware Back
- **What it does:** see F-104. If `back("home")` returns false, it calls `App.minimizeApp`, so the app goes to the background and music keeps playing.
- **Where it is now:** App.jsx:69-84.
- **Depends on:** `@capacitor/app` `backButton`, `minimizeApp`.
- **Must preserve:** minimise, never exit, at root.
- **New implementation:** Navigation + Android native. Backend not involved.
- **How it will be tested:** device Back matrix (F-104).

#### F-116 Capacitor shell, MainActivity and WebView settings
- **What it does:**
  - `BridgeActivity` registers NativePlayer and Reminders and sets `setMediaPlaybackRequiresUserGesture(false)`.
  - `launchMode="singleTask"`; MAIN/LAUNCHER only; no deep-link filters.
  - `allowMixedContent:false`, `webContentsDebuggingEnabled:false`; `androidScheme: "https"`.
  - `@capacitor/app` 8.1.2 is the only npm plugin. `mobile/www/index.html` is only a meta-refresh to the live site.
- **Where it is now:** MainActivity.java:14-23 (`setMediaPlaybackRequiresUserGesture(false)` at :22); mobile/capacitor.config.json:5-9; AndroidManifest.xml:5 (`allowBackup="true"`), :17 (`launchMode`), :20-23 (MAIN/LAUNCHER filter).
- **Depends on:** the remote origin; the `androidScheme` and `server.url` settings, which together decide the WebView origin.
- **Must preserve:** the package id `com.tunemate.app` (so an update installs over the existing app); the data migration from the WebView origin (§6).
- **New implementation:** Android native. Replaced by the Stage 2 stack. Backend not involved.
- **How it will be tested:** device: install the new APK over v7 and check sign-in, downloads and drafts survive (or migrate).

#### F-117 Splash, icons, PWA manifest
- **What it does:**
  - Android 12 splash on #09090b with an animated logo.
  - Adaptive icon with a monochrome layer; the launcher icon background is #FFFFFF.
  - The legacy `splash.png` drawables are still used as `android:background` in the theme.
  - Web manifest: standalone, portrait, #121016, 192/512 maskable icons, favicon.
  - `apple-touch-icon.png` for iOS "Add to Home Screen".
  - All generated by `mobile/scripts/make_icons.py`.
- **Where it is now:** res/values/styles.xml; mipmap-anydpi-v26/ic_launcher.xml; frontend/public/manifest.webmanifest; frontend/public/apple-touch-icon.png (referenced from frontend/index.html); index.html:6-15.
- **Depends on:** core-splashscreen 1.2.0.
- **Must preserve:** the logo identity. The theme-color mismatch (#09090b vs #121016) should be resolved.
- **New implementation:** Android native + UI. Backend not involved.
- **How it will be tested:** visual device check.

#### F-118 Android permissions, build and signing
- **What it does:**
  - Permissions: INTERNET, RECORD_AUDIO, MODIFY_AUDIO_SETTINGS, FOREGROUND_SERVICE, FOREGROUND_SERVICE_MEDIA_PLAYBACK, POST_NOTIFICATIONS, USE_EXACT_ALARM, RECEIVE_BOOT_COMPLETED.
  - versionCode 7 / 7.0; minSdk 24, target/compile 36; Java 21; `minifyEnabled false`.
  - Release signing from an external properties file (`TUNEMATE_SIGNING` or `~/TuneMate-signing/keystore.properties`).
  - Builds overwrite `Downloads\TuneMate.apk`.
  - The Google Services plugin is applied only if `google-services.json` is present; it is not, so there is no FCM (build.gradle:73-78).
- **Where it is now:** AndroidManifest.xml:59-70; mobile/android/app/build.gradle:21-22 (versionCode 7 / "7.0"), :45 (`minifyEnabled false`); Java 21 (`JavaVersion.VERSION_21`) is set in the generated mobile/android/app/capacitor.build.gradle:5-6, not in build.gradle; variables.gradle:2-4.
- **Depends on:** the signing key outside the repo (never opened).
- **Must preserve:** the same signing key and a versionCode greater than 7, so the update installs over the current app; a single APK file name.
- **Known issues:** `USE_EXACT_ALARM` Play-policy risk; `allowBackup=true`.
- **New implementation:** Android native. Backend not involved.
- **How it will be tested:** build check; device install-over-update.

#### F-119 Digital Asset Links file (stale)
- **What it does:** serves `/.well-known/assetlinks.json` with CORS, for the old TWA package `dev.pages.tunemate_web.twa`.
- **Where it is now:** frontend/public/.well-known/assetlinks.json; frontend/public/_headers:5-7.
- **Depends on:** Cloudflare Pages `_headers`.
- **Must preserve:** the file itself need not be kept: it points at a package that no longer exists. If App Links are added for share links, it must be rewritten for `com.tunemate.app` with the release key's fingerprint, and keep being served with CORS.
- **New implementation:** Android native / web hosting. Backend not involved.
- **How it will be tested:** `adb shell pm get-app-links` if App Links are added.

### 5.18 Persistence (cross-cutting)

#### F-120 Per-account isolation of on-device data
- **What it does:** downloads, the listening queue and recording drafts are keyed to the JWT `sub` (`tokenOwner`). Switching account hides the other account's downloads and queued events without deleting them. The recording draft is also hidden, but because there is a single draft slot, the new account's next draft overwrites it (F-093).
- **Where it is now:** player/listening.js:54-67; offline/downloads.js (key `<owner>:<trackId>`); record/library.js:40; App.jsx:683-685.
- **Depends on:** the token.
- **Must preserve:** never upload or show another owner's events, downloads or drafts.
- **New implementation:** Persistence. Backend not involved.
- **How it will be tested:** downloads.test.js per-account; listening.test.js "never mixes accounts". Device: two accounts on one phone.

#### F-121 Small device preferences
- **What it does:** remembers the volume (`tunemate.volume`), the dismissed Home reminder card (`tunemate.hideReminders`), the record countdown (`tunemate.record.countdown`), the reminders-off flag (`tm-reminders-off`) and the per-account prompt answer (`tm-notify-later:<uid>`). A transient `__tm_probe` key is written and removed immediately to test that localStorage is available (listening.js:44-46); it holds no data.
- **Where it is now:** PlayerProvider.jsx:52, 264; Home.jsx:57, 62; Record.jsx:268, 571; push.js:37, 40; App.jsx:191, 198.
- **Depends on:** localStorage.
- **Must preserve:** the scope of each key (device-wide vs per account, cleared on sign-out or not; see §6).
- **New implementation:** Persistence. Backend not involved.
- **How it will be tested:** new unit tests. Device: values survive a restart.

### 5.19 Backend platform

#### F-122 Health / deploy check
- **What it does:** returns `{status, tracks, models_loaded, jwt_secret_set, email_verification, database}`.
- **Where it is now:** backend/app/main.py:174-190; api.js:53; keepalive/src/index.js:31.
- **Depends on:** `app.state`, mailer config, DATABASE_URL.
- **Must preserve:** no auth; never expose secrets or the database URL; the path stays outside `/api/v1` (the Worker relies on it).
- **New implementation:** API. Backend reused as is.
- **How it will be tested:** test_api.py::test_health_needs_no_auth; test_preferences.py::test_health_names_the_database_engine.

#### F-123 Uniform error shape and CORS
- **What it does:** every error is `{"error":{"code","message","status"}}`. Validation errors are 422 `VALIDATION_ERROR` with `"<field>: <msg>"`. CORS comes from ALLOWED_ORIGINS (credentials allowed). `EmptyCatalogue` maps to 503 so the CORS headers survive.
- **Where it is now:** main.py:103-159; security.py:23-37.
- **Depends on:** ALLOWED_ORIGINS (default `http://localhost:5173`).
- **Must preserve:** all the code strings in research/01 §1. Any new app origin (e.g. a bundled `https://localhost` or a custom scheme) must be added to ALLOWED_ORIGINS. **That is a backend config change.**
- **New implementation:** API. Backend reused as is (config change only).
- **How it will be tested:** test_seed.py 503-with-CORS test. Device: API calls from the new app origin.

#### F-124 Dual database engine
- **What it does:** SQLite-dialect SQL is translated for Postgres: `datetime('now')`, `COLLATE NOCASE`→`LOWER()`, `LIKE`→`ILIKE`, `?`→`%s`, `INSERT OR IGNORE`→`ON CONFLICT DO NOTHING`, `RETURNING id`. The Postgres pool is min 1, max 8.
- **Where it is now:** backend/app/db.py:33-216.
- **Depends on:** DATABASE_URL; psycopg, psycopg_pool.
- **Must preserve:** timestamps are TEXT `YYYY-MM-DD HH:MM:SS` UTC on both engines; the global `?` replacement (no literal `?` in SQL); the full suite passes on both engines.
- **New implementation:** Persistence (server). Backend reused as is.
- **How it will be tested:** test_db.py; test_recordings.py Postgres translation; the suite against Postgres with `TUNEMATE_TEST_POSTGRES_URL` (localhost only).

#### F-125 Schema and additive migrations
- **What it does:** `init_db()` runs the schema script on every boot (`CREATE TABLE IF NOT EXISTS`). `app_meta` is created at runtime. Every child table cascades on user delete. There is no account-deletion endpoint.
- **Where it is now:** schema.sql, schema_postgres.sql; db.py; regional.py:59-60.
- **Depends on:** `schema.sql` (SQLite) and `schema_postgres.sql` (Postgres), run by `db.init_db()` at boot (F-136); DATABASE_URL picks which one.
- **Must preserve:** additive changes only (`ALTER TABLE` does not reach deployed databases); new per-track data goes in side tables.
- **New implementation:** Persistence (server). Backend reused as is.
- **How it will be tested:** test_db.py; test_preferences.py account-deletion cascade.

#### F-126 Catalogue seeding and ingestion
- **What it does:**
  - On boot, tops up `tracks` from `data/seed/tracks.csv.gz` when the row count is below the seed's.
  - Offline scripts ingest Kaggle features, Jamendo and Audius, borrowing feature vectors from the nearest same-genre track by duration (Audius uses its real BPM).
- **Where it is now:** backend/app/seed.py, jamendo.py, audius.py; scripts/ingest_tracks.py, ingest_jamendo.py, ingest_audius.py, export_seed.py, init_db.py.
- **Depends on:** JAMENDO_CLIENT_ID (script only); the Audius public API.
- **Must preserve:**
  - Seeding never raises.
  - `(source, source_id)` is unique.
  - Audius stream URL `?app_name=TuneMate`.
  - Reject commercial re-uploads (label names, "full song", "lyrical", "ringtone", AI).
  - **Jamendo:** a tag → genre alias table; feature vectors come from the nearest-duration track within the genre, falling back to the whole catalogue; rows that were themselves bridged are never used as feature sources; the album image is the cover fallback. Per-track `audiodownload_allowed` is not read today (see F-082).
  - **Audius:** refuses gated or unstreamable tracks, podcasts and tracks of odd length; decodes HTML entities in titles.
  - **Kaggle:** collapses duplicate (title, artist) rows, drops malformed rows, supports `--limit`.
  - **Open fault F1:** filtered Jamendo queries return 0 results (DEVLOG:96, 177).
  - The committed seed and regional files must ship with the code.
- **New implementation:** API / tooling. Backend reused as is.
- **How it will be tested:** test_seed.py, test_ingest.py, test_jamendo.py, test_audius.py.

#### F-127 Email delivery
- **What it does:** sends code emails through the Brevo HTTPS API (Render blocks SMTP), or through SMTP as a fallback (SSL on 465, otherwise STARTTLS). The default host is smtp.gmail.com.
- **Where it is now:** backend/app/mailer.py:39-65 (`send_code`: template and subject), :73-129 (`_send`, `_send_brevo`, `_send_smtp`; `timeout=15` at :96, :118, :123; the 465 check at :117); the default host `smtp.gmail.com` is at config.py:50.
- **Depends on:** BREVO_API_KEY, MAIL_FROM, MAIL_FROM_NAME (TuneMate), SMTP_HOST / PORT / USER / PASSWORD.
- **Must preserve:** the 15 s timeout; the dark-theme HTML template; the two subject lines: `"<code> is your TuneMate code"` (sign-up) and `"<code> is your TuneMate sign-in code"` (sign-in), mailer.py:43.
- **New implementation:** API. Backend reused as is.
- **How it will be tested:** test_otp.py (mail mocked).

#### F-128 Twilio Verify (SMS / voice)
- **What it does:** sends and checks phone codes over HTTPS with Basic auth. A 404 on VerificationCheck is treated as expired.
- **Where it is now:** backend/app/twilio_verify.py:40-93.
- **Depends on:** TWILIO_ACCOUNT_SID, TWILIO_AUTH_TOKEN, TWILIO_VERIFY_SID.
- **Must preserve:** all three variables are required, otherwise `phone_code` is false.
- **New implementation:** API. Backend reused as is.
- **How it will be tested:** test_code_login.py (Twilio mocked).

#### F-129 Keepalive and tick Worker
- **What it does:** every minute it calls `GET /health` (user-agent `TuneMate-keepalive`, fetched with `cacheTtl: 0`) and, if `TICK_SECRET` is set, `POST /api/v1/internal/tick`. Any HTTP request to the Worker runs a pass and returns the results as plain text. It relies on the server's per-window de-dupe (F-028) so that extra public triggers cannot send duplicate reminders.
- **Where it is now:** keepalive/src/index.js:14-51; keepalive/wrangler.toml:8.
- **Depends on:** Worker secret `TICK_SECRET` (= INTERNAL_TICK_SECRET); the hard-coded Render URL.
- **Must preserve:** without it, Render sleeps and web reminders never fire.
- **Known issues:** the public `fetch` trigger; the stale "5 minutes" comments.
- **New implementation:** API (infrastructure). Reused as is.
- **How it will be tested:** test_scheduler.py once-per-window test. Manual: Worker logs.

#### F-130 CI
- **What it does:** `.github/workflows/ci.yml` runs `pytest -q` in `backend/` (Python 3.11, CPU torch, spaCy model) and `npm ci && npm run build` in `frontend/`.
- **Where it is now:** .github/workflows/ci.yml.
- **Depends on:** GitHub Actions.
- **Must preserve:** the backend suite gate. Note: CI runs the frontend **build**, not the Vitest tests.
- **New implementation:** tooling. It needs extending for the new client (unit tests, Android build).
- **How it will be tested:** the CI run itself.

#### F-131 Configuration and secrets handling
- **What it does:** `.env` is loaded with `os.environ.setdefault`, so real environment variables win.
- **Where it is now:** backend/app/config.py:15-27; research/01 §5.
- **Depends on:** these variables (names only):
  - DATABASE_URL, JWT_SECRET, JWT_EXPIRY_HOURS
  - INTERNAL_TICK_SECRET, VAPID_*, ALLOWED_ORIGINS
  - BREVO_*, MAIL_*, SMTP_*, TWILIO_*
  - RECORDING_*, RECO_WEIGHTS, JAMENDO_CLIENT_ID
  - TUNEMATE_UNSEAL_HOLDOUT; TUNEMATE_TEST_POSTGRES_URL (tests only, localhost only; F-124); frontend VITE_API_BASE
- **Must preserve:**
  - JWT_SECRET must be set in production; `.env` is gitignored; the signing key stays outside the repo.
  - Deployment constraints: Neon needs `sslmode=require`; the Render disk is wiped on redeploy and on wake, so nothing is kept on disk (avatars, covers and recordings live in the database); hash routing means the static host needs no SPA rewrites; the service worker needs HTTPS.
- **New implementation:** API + build config. Backend reused as is.
- **How it will be tested:** `/health.jwt_secret_set` check after deploy.

#### F-136 Server boot sequence
- **What it does:** the FastAPI lifespan runs once per process start, in this order:
  1. `db.init_db()` (schema script, F-125; mood profiles re-seeded).
  2. `seed_tracks_if_empty()` (catalogue top-up, F-126).
  3. `load_regional_catalogue()` (F-050) and `load_audius_rights()` (F-082), each in its own try/except so a failure only logs.
  4. `get_pipeline()` (spaCy + SBERT) and `get_recommender()` (F-019, F-022); an empty catalogue logs a warning and counts as 0.
  5. A warning if JWT_SECRET is unset; then `app.state.catalogue_size`, `jwt_secret_set` and `models_loaded` are set for `/health` (F-122).
- **Where it is now:** backend/app/main.py:32-85.
- **Depends on:** the database, the committed seed and regional files, the baked-in models.
- **Must preserve:** the models load once at boot, never per request (a per-request load costs 3-8 s); a failing regional or Audius load never stops the server; `/health` reports `models_loaded` only after the models are ready.
- **New implementation:** API. Backend reused as is.
- **How it will be tested:** test_preferences.py::test_health_names_the_database_engine and test_api.py::test_health_needs_no_auth (boot runs in the test client). Device: first request after a cold Render start.

#### F-137 Automatic OpenAPI docs routes
- **What it does:** FastAPI's default `/docs` (Swagger UI), `/redoc` and `/openapi.json` are enabled (no `docs_url` override in `FastAPI(...)`, main.py:88). With `/health`, they are the only routes outside `/api/v1`. They are not counted in the 77 routes.
- **Where it is now:** backend/app/main.py:88 onward (`FastAPI(title="TuneMate API", version="1.0.0", ...)`).
- **Depends on:** FastAPI defaults.
- **Must preserve:** every route group stays documented in the schema (`test_api.py::test_openapi_documents_every_group`). Stage 2 may decide to turn the public docs off in production.
- **New implementation:** API. Backend reused as is.
- **How it will be tested:** test_api.py::test_openapi_documents_every_group carries over.

### 5.20 Evaluation tooling

#### F-132 NLP evaluation and user-study tooling
- **What it does:**
  - Annotation workflow: make sheet → check → Cohen's kappa → reconcile → 70/30 split.
  - The held-out split is sealed in code (`HoldoutSealed` unless `TUNEMATE_UNSEAL_HOLDOUT=1`; a SHA-256 seal).
  - `evaluate.py` writes the report (span F1, ±30 min windows, mood accuracy, confusion matrix, recommender metrics, a notification-log section and an error analysis). The report flags the 100% mood figure as inflated.
  - `score_study.py` computes Precision@10, SUS, acceptance rate and correction rate.
  - The week-1 `slice.py` demo is kept working.
- **Where it is now:** backend/app/evalset.py:204-234; scripts/agreement.py, check_annotations.py, reconcile.py, split_eval.py, tune_thresholds.py, score_*.py, evaluate.py, make_annotation_sheet.py, verify_phase1.py; backend/slice.py; data/eval/.
- **Depends on:** TUNEMATE_UNSEAL_HOLDOUT.
- **Must preserve:**
  - The holdout stays sealed.
  - 200 sentences (141 tuning / 59 held out).
  - Reported results: span F1 0.939 exact / 0.980 partial; 94.4% of windows within ±30 min.
  - Privacy commitments (research/04 §3): raw study replies (`responses.txt`) stay local and are never committed; the annotation sheets hold no names; the consent form records no audio and no location.
  - Not needed by the running app.
- **New implementation:** tooling, unchanged. Backend reused as is.
- **How it will be tested:** test_evalset.py (17), test_agreement.py (16), test_phase2_pipeline.py (3), test_pipeline.py week-1 demo test.

**Total: 137 features (F-001 to F-137).** F-133 (Overlay and dialogs), F-134 (HScroll) and F-135 (ImageCrop) are in §5.16; F-136 (boot sequence) and F-137 (OpenAPI docs routes) are in §5.19.

---

## 6. Data that must survive the rebuild

### 6.1 Server-side (Neon Postgres; the backend is reused, so this survives as long as the database is kept)

| Data | Tables |
|---|---|
| Accounts | `users` (incl. timezone, push_subscription, quiet_hours, raw_hobby_text), `user_phones`, `user_avatars` |
| Hobbies and hobby playlists | `hobbies` (incl. the drifted `target_vector`), `playlists`, `feedback` |
| Library | `liked_songs`, `user_playlists`, `user_playlist_tracks`, `playlist_shares` (existing share links must keep working) |
| History | `recently_played`, `listening_events` |
| Preferences and privacy | `user_preferences` |
| Recommendations | `recommendation_runs` (14 days), `recommendation_feedback` (permanent "Not for me"), `daily_playlists` (7 days) |
| Notifications | `notifications` (90 days), `notification_log` (the evaluation metric) |
| Recordings | `recordings`, `recording_files`, `recording_chunks` |
| Catalogue | `tracks`, `track_tags`, `track_licenses`, `mood_profiles` (re-seeded), `app_meta` |
| Transient | `pending_signups`, `login_codes` (fine to lose) |

The deployed JWT_SECRET and VAPID keys must stay the same. Otherwise every user is signed out, recording links break and push subscriptions stop working.

### 6.2 Client-side data that must survive (currently under the origin `https://tunemate-web.pages.dev` in the WebView)

| Item | Store | Notes |
|---|---|---|
| Session token | localStorage `tunemate.token` | Losing it signs the user out. Re-login is acceptable only if Stage 2 says so |
| Pending listening events | localStorage `tm-listen-queue` (≤500) | Plays not yet uploaded; flush before migrating |
| Offline downloads | IndexedDB `tunemate-offline` (`meta`, `audio`) | Can be hundreds of MB; migrate or tell the user clearly. Record shapes in F-083 |
| Unsaved recording draft | IndexedDB `tunemate-record` / `drafts` / `current` | One per device; shape in F-093 |
| Volume | `tunemate.volume` | Default 0.9 |
| Reminders off flag | `tm-reminders-off` | Device-wide |
| Reminder prompt answered | `tm-notify-later:<uid>` | Cleared on sign-out |
| Home reminder card hidden | `tunemate.hideReminders` | Device-wide |
| Record countdown choice | `tunemate.record.countdown` | — |
| Native reminder schedule | SharedPreferences `tunemate` / `reminders`, `filesDir/covers/` | Old alarm ids must stay cancellable (700000 scheme) |
| Notification permission asked | SharedPreferences `asked_notifications` | — |

Not data: the transient `__tm_probe` localStorage key (a write/remove availability test) need not be migrated.

**Critical:** a new origin or a new app storage starts empty. Today the origin is set by `server.url` plus `androidScheme: "https"` in capacitor.config.json. A migration step, or an explicit "sign in again / re-download" decision, is needed in Stage 2.

### 6.3 Navigation-only state (should reset on a true cold start)

| Item | Store | Notes |
|---|---|---|
| Last route | `tm-last-route` | Today it is restored on cold start. Stage 2 decides whether to keep this or always open Home |
| Scroll positions | sessionStorage `tm-scroll` | — |
| Per-entry page state | sessionStorage `tm-entry:*` | — |
| History index | sessionStorage `tm-last-idx` | Write-only, dead; drop it |
| Intro played | sessionStorage `tm-intro` | — |
| Service-worker caches | `tunemate-v2`, `tunemate-assets` | Web only |
| SW token | SW memory | — |
| In-memory analysis, API cache, toast, problem | memory | The analysis being in memory is the cause of the `#/review` bug |

Not persisted today, but worth deciding in Stage 2: the player queue, current track and position (lost on process kill).

---

## 7. API contract summary

**77 routes** (research/08 correction; research/01's "69" total is wrong). Routers are mounted only through the loop at `backend/app/main.py:163-171`. The full table, with request/response shapes and error codes, is in `PROJECT_REBUILD/research/01-backend.md` §1.

| Router | Prefix | Routes |
|---|---|---|
| health | `/health` (no prefix) | 1 (FastAPI's automatic `/docs`, `/redoc` and `/openapi.json` are also outside the prefix and are not counted; F-137) |
| auth | `/api/v1/auth` | 16 |
| hobbies | `/api/v1/hobbies` | 5 |
| playlists (hobby) | `/api/v1/playlists` | 3 |
| tracks (stream, search) | `/api/v1` | 2 |
| feedback | `/api/v1/feedback` | 2 |
| catalogue | `/api/v1/catalogue` | 4 |
| library | `/api/v1/library` | 15 |
| shared | `/api/v1/shared` | 1 |
| me | `/api/v1/me` | 15 |
| reference | `/api/v1/reference` | 1 |
| regional | `/api/v1/regional` | 4 |
| internal (VAPID key, tick) | `/api/v1` | 2 |
| recordings | `/api/v1/me/recordings`, `/api/v1/recordings` | 6 |
| **Total** | | **77** |

**Public routes (no Bearer token):**
- `GET /health`; the automatic `/docs`, `/redoc`, `/openapi.json`
- `POST /auth/register/start`, `/register/verify`, `/register/resend`, `/register`, `/login`, `/code/start`, `/code/verify`; `GET /auth/methods`
- `GET /shared/{token}`
- `GET /reference`
- `GET /push/vapid-public-key`

**Secret-header route:** `POST /internal/tick` (`X-Tick-Secret`, constant-time compare). Returns `{checked, sent, suppressed, failed, reasons[]}`.

**Signed-link route:** `GET /api/v1/recordings/{id}/audio/{version}?t=<signed jwt>`.
- No auth header; the JWT claims are `typ=rec`, rid, uid, v and exp 12 h.
- Supports `Range` (200/206/416).
- This is what lets a plain audio element play a private recording.

**Routes with no UI caller today:** `POST /auth/register`, `GET /search`, `GET /tracks/{id}/stream`, `POST /feedback/track`, `GET /regional/{country}/search`.

**Contract rules:**
- One error envelope.
- The client reads `error.code`.
- Hash-route strings are embedded in server data: notification `link` (including `#/ai` for a reminder whose hobby has no playlist) and recent-item `link`. If the rebuild changes route formats, either keep a translation table in the client or change `notify.py` / `recent.py` / `scheduler.py`.

---

## 8. Existing automated tests

### 8.1 Backend: 425 tests at the last run (pytest; use the `~/.venvs/tunemate` Python)

Per-file test function counts from research/04 add up to 385. The 425 collected includes parametrised cases.

| File | Tests | Locks in |
|---|---|---|
| test_api.py | 37 | Auth basics, hobbies analyze/confirm/patch/delete, playlists, stream/search, feedback drift, notification logging, tick auth, VAPID, OpenAPI groups (F-001, F-003, F-019-F-028, F-049, F-137) |
| test_library.py | 43 | Catalogue, likes, user playlists, recently played, sharing, profile (F-047, F-048, F-059-F-066, F-009) |
| test_recommend.py | 31 | 6-D recommender, exclusions, artist cap, drift (F-022, F-027) |
| test_scheduler.py | 28 | Window maths, timezones, suppression order, once per window (F-028) |
| test_preferences.py | 23 | Reference, onboarding saves, listening ingestion, privacy, cascades, /health DB (F-011-F-015, F-076, F-122, F-125) |
| test_extract.py | 20 | Activity NER (F-019) |
| test_personalise.py | 20 | Made for You, daily playlists, insights, recap, privacy (F-054-F-057, F-099, F-100) |
| test_temporal.py | 19 | Time extraction (F-019) |
| test_jamendo.py | 18 | Jamendo ingest (F-126) |
| test_evalset.py | 17 | Eval sheets, sealed holdout (F-132) |
| test_regional.py | 17 | Regional loader, API, for-you, credits (F-050-F-053, F-082) |
| test_agreement.py | 16 | Kappa, split (F-132) |
| test_code_login.py | 12 | Code sign-in, phone (F-002, F-004, F-008) |
| test_mood.py | 12 | Mood mapping (F-019) |
| test_otp.py | 10 | Email-verified sign-up (F-001) |
| test_pipeline.py | 9 | Pipeline shape, week-1 slice (F-019, F-132) |
| test_profile_media.py | 9 | Avatar, playlist cover, push subscription (F-010, F-029, F-061) |
| test_seed.py | 8 | Seeding, 503 with CORS (F-123, F-126) |
| test_ingest.py | 7 | Kaggle ingest (F-126) |
| test_recordings.py | 7 | Recordings storage, signed links, quota, Postgres SQL (F-095, F-124) |
| test_round3.py | 6 | Notifications, Jump back in, Audius rights (F-040, F-082, F-097) |
| test_audius.py | 5 | Audius ingest (F-126) |
| test_db.py | 4 | Schema, mood profiles (F-022, F-125) |
| test_downloads.py | 4 | Download rights (F-082) |
| test_phase2_pipeline.py | 3 | Reconcile and split (F-132) |

### 8.2 Frontend: 144 tests at the last run (Vitest + Testing Library + jsdom)

Counts are from research/08.

| File | Tests | Locks in |
|---|---|---|
| record/record.test.jsx | 16 | Record, drafts, save, Recorded Songs, Ogg writer (F-090-F-096) |
| player/listening.test.js | 15 | Listening tracker (F-075, F-120) |
| record/dsp.test.js | 15 | DSP chain (F-091) |
| navigation.test.jsx | 14 | Back, dedupe, deep link, full player entry, popups, entry state, edge swipe (F-103-F-107) |
| offline/downloads.test.js | 13 | Download store (F-083, F-120) |
| screens/Regional.test.jsx | 11 | Regional screen (F-053) |
| displayOrder.test.js | 10 | Greeting, messages, display shuffle (F-038, F-039) |
| round3.test.jsx | 10 | Back with popup, Search, Notifications, disallowed downloads, Profile Reminders (F-042, F-084, F-098, F-104, F-036) |
| screens/Onboarding.test.jsx | 10 | Onboarding (F-012, F-013) |
| screens/Insights.test.jsx | 8 | Insights and recap (F-099, F-100) |
| art.test.js | 7 | Generated art, mix covers (F-041) |
| screens/Browse.test.jsx | 5 | Browse regional, nav (F-044, F-110) |
| screens/Mix.test.jsx | 5 | Mix, Why, Not for me (F-056, F-057) |
| components/DownloadButton.test.jsx | 5 | Download button (F-084) |

**Not covered by any automated test today:**
- Auth UI
- the playback engine, queue, shuffle, repeat and sleep timer
- the Home screen
- user playlists and sharing UI
- the hobby pipeline UI
- the native Android code (only template tests exist)
- the service worker
- the server wake screen
- scroll restore
- the mood endpoint

The frontend tests describe *behaviour* and can be rewritten as specs for the new stack, even if the code does not carry over.

---

## 9. Open questions for Stage 2

1. **Theme:** light or dark? The current app is dark (#09090b / #121016). The UI reference folder includes a cream/navy palette (`UI/Main Colour Platete`, `UI/Image References`).
2. **New screens:** add Albums (needs a data source), Artists, a dedicated Recently Played, a standalone Queue and a separate Settings screen? Bring back Explore, or keep Browse inside Search? (§4.3)
3. **Android stack:** native Kotlin (Media3 / ExoPlayer for real background playback, WorkManager or AlarmManager for reminders), or another cross-platform stack? Should the WebView shell be kept at all?
4. **Web:** does the web app stay supported (web push, service worker, shared-link page for people without the app)? Share links currently open a web page.
5. **Data migration:** migrate the token, downloads and recording draft out of the `tunemate-web.pages.dev` WebView origin, or accept a re-login and re-download?
6. **Native reminders vs server rules:** should Android reminders follow quiet hours, the daily cap, the cooldown and `users.timezone`, and send acceptance feedback? Clear them on sign-out (yes, almost certainly).
7. **Cold start:** restore the last screen and the player queue/position, or always open Home?
8. **Onboarding steps:** 3 (client) vs 4 (server constant).
9. **Unwired features:** wire up or drop hobby-track feedback/drift (F-027), `addToQueue`/"Play next" (F-077), regional search (F-051), and the legacy stream/search routes (F-049)?
10. **Attribution:** licence credits are visible only in the desktop panel. Is that enough for CC BY tracks on a phone?
11. **Device testing:** is a physical Android device available (Doze, exact alarms, Bluetooth, process-kill tests), and which Android versions?
12. **References:** the `UI/Video References` folder is cited, but are real motion/video references available for the rebuild's interactions? Research/08 also names an `Ads/` folder in the repo; is it in scope for the rebuild?
13. **Play Store:** `USE_EXACT_ALARM` policy risk, `allowBackup`, signing-key continuity, versionCode > 7.
14. **Recorded product decisions to confirm or revisit** (research/04 §3-§4):
    - No "trending" claims anywhere, and collaborative filtering was deliberately not built. Keep both?
    - There is no takedown process for catalogue items, only withdrawal from the regional file. Is that enough?
    - The interactive India map (approved as decision D2) was never built; a state grid is used instead. Build the map, or record the grid as the decision?
    - Jamendo's per-track `audiodownload_allowed` flag is not honoured (F-082), and filtered Jamendo queries return 0 (open fault F1, F-126). Fix before relying on Jamendo downloads?
