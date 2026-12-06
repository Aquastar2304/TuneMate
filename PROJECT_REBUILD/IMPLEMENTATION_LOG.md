# TuneMate rebuild: Implementation Log

One entry per stage. Each entry says what was done, what evidence exists, and what is waiting on a decision.

## Stage 1: Investigation (2026-12-06)

**Status:** complete. No application code was changed. Nothing was committed.

**What was done**
- Read the whole project: the backend (77 routes, 27 tables plus `app_meta`), the web frontend (27 routes, every overlay, the player), the Android shell (Capacitor 8, 5 native plugin methods, the manifest), the keepalive Worker, the docs, the test suites and the git history.
- Seven investigators each covered one area. A completeness critic then checked their findings against the code. It found 4 small gaps and 7 corrections, and confirmed that every route, screen, storage key and native call was covered.
- Opened and analysed every file in `UI/`: 26 image references, the main colour reference, and the 4 files in "Video References".
- Wrote `FEATURE_INVENTORY.md` with 137 features. Two independent reviewers checked it:
  - Completeness against the research: 50 gaps found and filled; 5 features added.
  - Accuracy against the code: about 110 claims checked; 11 wrong line citations or imprecise statements corrected. No large factual errors.

**Outputs**
- `PROJECT_REBUILD/FEATURE_INVENTORY.md`: the inventory. Sections:
  - current architecture
  - structural problems of the current app
  - screens
  - 137 features, each with six fields
  - data that must survive
  - API summary
  - tests
  - open questions
- `PROJECT_REBUILD/research/01-08`: the full investigator reports. The inventory cites these.
  - 01 backend
  - 02 screens, navigation and player
  - 03 persistence, Android and push
  - 04 docs, tests and history
  - 05-06 image references
  - 07 colour and "video" references
  - 08 completeness critic

**Findings that affect Stage 2**
- The Android app is a remote website in a WebView. The web `<audio>` element is the real player, and the native service only mirrors it. Back is built from hash history plus a dismiss stack plus a scrim heuristic. Cold start restores the last hash. This is the root of the recurring back, cold-start, notification and background-playback bugs (inventory §3).
- The **"Video References" folder holds four JPG stills, not videos.** Their file names are meaningless download-site titles. One is clearly a frame from a screen-recorded mini-player-to-sheet demo; two others probably come from animation videos. Motion can only be inferred from them.
- The **main colour reference is a light, cream (#DFD9CB) and navy (#2F4463) design.** The other image references are mostly dark, with orange, lime or violet accents. The brief says the colour reference decides the palette.
- Screens the brief names that do not exist today: Explore (removed earlier), Albums (there is no album data), Artists, a dedicated Recently Played screen, a standalone Queue screen, and Settings (it lives in Profile).
- Origin-bound client data (login token, offline downloads, unsaved recording drafts) will not carry over automatically if the app stops loading `https://tunemate-web.pages.dev`.

**Not done (out of scope for Stage 1)**
- No architecture decision (Stage 2).
- No physical-device checks.

## Stage 2: Architecture proposal (2026-12-06)

**Status:** complete. The user told me to skip the approval wait ("go to Stage 2 just guess it off do all stages dont ask me anything"), so every decision below was made without waiting for approval.

**Decisions** (full reasoning in `ARCHITECTURE.md`, visual spec in `DESIGN_SYSTEM.md`)
- **Native Kotlin + Jetpack Compose + Media3.** Rejected: Flutter, React Native, Capacitor with bundled assets, TWA. Native gives real back handling, a real media session, and alarms that do not depend on a WebView.
- **Backend reused unchanged.** No API contract changes. The web app stays deployed.
- **Same package and signing mechanism** (`com.tunemate.app`, versionCode 8, versionName 3.0.0), so the new app updates the old one in place.
  - After upgrading, users sign in once with their existing account; no new account is needed.
  - Old WebView-only data (offline downloads, unsent recording drafts) cannot be read by a native app and is not migrated. This is documented as a limitation.
- **Palette:** the cream and navy light theme from the main colour reference. The full player is a dark immersive screen with Turntable and Disc modes, following the image references.
- **New screens:** Artist, Recently Played, Queue (sheet), Settings.
  - Albums are not built because the catalogue has no album data.
  - Explore is not brought back.
- **Server push on Android:** there is none (no FCM). Reminders come from local exact alarms; other updates come from a WorkManager check about every 15 minutes.

## Stage 3: Foundation (2026-12-06)

**Status:** complete. It builds, and the unit tests pass (`./gradlew.bat --no-daemon assembleDebug testDebugUnitTest`: BUILD SUCCESSFUL, re-run by me).

**What was built** (`tunemate-android/`)
- Gradle project (AGP 8.13, Kotlin 2.2.10, compile/target SDK 36, min SDK 26).
- Typed client for all 77 backend routes; a coverage test enforces this.
- Session store, settings store, and a server wake-up handler.
- Navigation: one stack, one overlay stack, one BackHandler, back rules written as a pure function, deep-link parser.
- Media3 PlaybackService with a MediaController-based connection, listening tracker, listen queue, and saved queue.
- Download store.
- Reminders: exact alarms, boot receiver, and a check for unread notifications.
- Theme, components, and stub screens. `SCREEN_CONTRACT.md` is the contract for the screen agents.

**Review**
- An adversarial reviewer read every file.
- A fix pass resolved 24 findings. Examples:
  - a per-install launch token, so only TuneMate's own reminder can start playback;
  - mutations that may already have been applied are not replayed;
  - disk and JSON work moved off the main thread;
  - Back timing uses the uptime clock;
  - a "back online" listener flushes the listen queue.
- Tests grew from 126 to about 151.

**Emulator smoke test** (Pixel 7 emulator, API 37, no account)
- Cold start opens Auth.
- Back once shows the exit hint; a second Back backgrounds the app.
- A shared deep link cold-starts with Shared above Auth, and a repeated intent does not add a duplicate screen.

**Not verified yet:** signed-in flows on a device, lint, and the release (R8) build.

## Stages 4 and 5: Screens and functionality (2026-12-06)

**Status:** complete. Build, unit tests and lint pass: `assembleDebug testDebugUnitTest lintDebug` gave BUILD SUCCESSFUL, with 195 unit tests, 0 failures and 0 skipped.

**What was done**
- Seven agents built every screen in parallel, each owning its own files:
  - account: Auth, Onboarding, Profile, Settings
  - home: Home, For You, Recently Played, Notifications
  - browse: Search, Genre, Mood, Artist, Regional
  - hobby: hobby input, review and playlist; Mix; Shared playlist
  - library: Library, Liked, Downloads, user playlist, Insights, Recap, and the add-to-playlist sheet
  - record: capture, a Kotlin port of the DSP code, AAC encoding, drafts and upload
  - player: the full player (Turntable, Disc and Square modes) and the queue
- An integration agent:
  - applied the shared changes the screen agents had asked for;
  - got `assembleDebug`, the unit tests, `lintDebug` and `assembleRelease` (R8) passing.
- A verifier checked every feature, F-001 to F-137, against the code (`research/09-feature-verification.md`):
  - 102 implemented and 15 partial;
  - none missing;
  - 20 not applicable on Android, because they are web-only (service worker, PWA, VAPID push) or run only on the server.
  - It found no mock data and no hard-coded development URLs.
- A gap pass completed all 15 partial features. Among them:
  - skipping songs that fail to play;
  - keeping the shuffle state;
  - offline detection and the offline banner;
  - a cover picture on reminder notifications;
  - "Not for me" applied across every mix;
  - saving each download's cover;
  - the one-time reminder permission prompt;
  - the launch intro;
  - an Android CI job in `.github/workflows/ci.yml`.

**Not available because the server has no support:** forgot password, delete account.

## Stages 6 and 7: Emulator testing and fixes (2026-12-06)

**Status:** complete, on the emulator only. No physical device was used. Full results are in `TESTING_REPORT.md`.

- **Environment**
  - Local backend: the unchanged code running on a scratch copy of the database, with a local test account. There was no production account and no production database access.
  - Debug-only network config: plain HTTP is allowed only to 10.0.2.2. Release stays HTTPS-only, and a build guard refuses a non-https release.
- **Round 1:** navigation, playback and notifications, screens, and performance suites, plus correctness and security/UX code reviews. Every defect found was fixed:
  - session state after switching accounts;
  - the offline banner;
  - scroll restore after process death;
  - offline queue skipping;
  - accessibility labels;
  - Compose performance.
- **Round 2**
  - Fixed:
    - a fatal crash: a response was closed on the main thread during cancellation (N1);
    - the stray pull-to-refresh spinner;
    - equaliser bars that kept animating.
  - Changed behaviour:
    - warm "Play now" now pushes the playlist on top;
    - a missed-reminder card appears after a force-stop.
  - Added:
    - an in-app predictive-back preview, still with a single handler;
    - a benchmark build type, profileinstaller and a baseline profile;
    - startup work moved off the main thread.
  - Cold start, R8 build: median 853 ms.
- **Round 3 (focused):** all cases passed. Afterwards I fixed:
  - the reminder notification staying after "Play now";
  - the collection header Play button not showing Pause.
- **Unit tests:** 233 (they were 126 at the end of Stage 3).

## Stage 8: Release (2026-12-06)

- `versionName` changed from the planned 3.0.0 to **8.0**, so it does not look like a downgrade from the old 7.0. versionCode is 8.
- `./gradlew.bat --no-daemon clean testDebugUnitTest lintDebug copyApkToDownloads` succeeded and wrote the signed release to `Downloads\TuneMate.apk` (3.7 MB).
- The APK was verified:
  - package `com.tunemate.app`, versionCode 8;
  - min SDK 26, target SDK 36;
  - the signing certificate SHA-256 matches the old v7 APK;
  - the API base is the production `https://tunemate-oeko.onrender.com`;
  - no `10.0.2.2` in the code.
- Installed on the emulator: it launched to the production sign-in screen in 2.6 s, Back twice backgrounded the app, and there were no crashes.
- Also changed: `.github/workflows/ci.yml` has a new Android job.
- **Not committed or pushed.** That waits for the user's go-ahead.
