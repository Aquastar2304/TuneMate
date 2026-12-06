# TuneMate: persistence, offline, push and reminders, and the Android app

All paths are relative to the repo root. Line numbers come from the current working tree. Nothing was modified. I did not open the signing package folder, any `.env` file or any keystore.

---

## 1. Client-side storage inventory

### localStorage (origin = whichever host serves the SPA; in the Android app that is `https://tunemate-web.pages.dev`)

| Key | Written by | Read by | Cleared | Class |
|---|---|---|---|---|
| `tunemate.token` (JWT) | `frontend/src/api.js:28` (`token.set`, also clears the API cache) | `api.js:26,85,296`; `player/listening.js:67` (owner = JWT `sub`); `App.jsx:671,684` | `api.js:29` on sign-out or ended session (`App.jsx:701`) | **User data. Must survive** (otherwise the user is signed out) |
| `tm-listen-queue` | `player/listening.js:108` (max 500 events, JSON, each event carries `owner`) | `listening.js:100`, flushed every 60 s (`PlayerProvider.jsx` ~108) | removed when empty; dropped on `personalisation_off` | **User data, pending upload. Must survive** (events not yet sent to `/me/listening-events`) |
| `tunemate.volume` | `player/PlayerProvider.jsx:264` | `PlayerProvider.jsx:52` (default 0.9) | never | Preference, should survive |
| `tm-reminders-off` ("1") | `push.js:37` (`setOff`) on enable/disable | `push.js:40`, inside `reminderStatus` | removed by `enableNotifications` | Device preference, **must survive** (it decides whether app reminders count as "on"). Not cleared on sign-out |
| `tm-notify-later:<userId>` | `App.jsx:198` (first-run reminder prompt answered) | `App.jsx:191` | all removed on sign-out (`App.jsx:709-710`) | Per-account UI flag. Survive (otherwise the prompt shows again) |
| `tunemate.hideReminders` ("1") | `screens/Home.jsx:62` | `Home.jsx:57` | never | UI preference |
| `tunemate.record.countdown` ("1"/"0") | `screens/Record.jsx:571` | `Record.jsx:268` | never | Preference |
| `tm-last-route` (hash) | `navigation.js:114` (`remember()` on each hashchange or replace; not for `#/` or `#/shared/*`) | `navigation.js:52` (`restoreLastRoute`, cold start) | `navigation.js:115`; sign-out `App.jsx:708`; `test-setup.js:9` | Navigation state. Needed for "resume where I was" after Android kills the process |
| `__tm_probe` | `listening.js:45-46` (probe, removed at once) | — | — | transient |

### sessionStorage (one per tab or WebView session)

| Key | Where | Purpose |
|---|---|---|
| `tm-intro` | `frontend/index.html:58-59` | Plays the launch equaliser intro once per session |
| `tm-last-idx` | `navigation.js:30,133,147,163,271` | Written only. **No reader anywhere.** Dead state |
| `tm-scroll` | `navigation.js:31,284-302` | Scroll position per history entry (`idx|hash`), capped at 60 entries |
| `tm-entry:<idx>|<hash>:<name>` | `navigation.js:345` (`useEntryState`) | Per-entry page state (chosen filter or tab) |

All of these are navigation-only and fine to lose.

### IndexedDB

| DB / version | Stores | Code | Contents | Class |
|---|---|---|---|---|
| `tunemate-offline` v1 | `meta` (keyPath `key`, index `owner`), `audio` (keyPath `key`) | `offline/downloads.js:286-334` | key `"<owner>:<trackId>"`. `meta` = `{key, owner, id, track (whitelisted fields, :25-27), cover (Blob or data: URL or null), bytes, savedAt}`. `audio` = `{key, audio: Blob}`. Both are written in one transaction (`:323-326`) | **User data. Must survive** (offline songs, which can run to hundreds of MB) |
| `tunemate-record` v1 | `drafts` (out-of-line keys, single key `"current"`) | `record/library.js:10-49` | `{owner, id, recordedAt, raw:{blob,mime}, durationMs}` (raw, before processing) or `{..., title, original:{blob,mime}, cleaned:{blob,mime}|null, report, peaks, durationMs, cleanedDurationMs, preferred}` | **User data. Must survive** (the unsaved recording). Only one draft per device; another account's draft is hidden but not deleted (`library.js:40`), and a new owner's `put` overwrites it |

`navigator.storage.persist()` is requested once, on the first download (`downloads.js:48,165`). `navigator.storage.estimate()` is shown on the Downloads screen (`screens/Downloads.jsx:23`).

### Cache Storage (service worker)
- `tunemate-v2`: the shell (`/`, `/index.html`, `/manifest.webmanifest`, `/icon-192.png`, `/favicon.png`) plus the last navigated page saved as `/` (`public/sw.js:8,10,81`).
- `tunemate-assets`: hashed `/assets/*` files, trimmed to 80 entries (`sw.js:9,11,31-35`).
- Every other cache name is deleted on activate (`sw.js:41-50`).
- Service-worker memory: `cachedToken` (`sw.js:149-158`). The comment says it is "kept in a cache entry", but it is only a JS variable and is lost whenever the worker is restarted.

### Cookies
None. No `document.cookie` anywhere in `frontend/src`. Auth is a bearer token in localStorage.

### Native Android storage
- SharedPreferences file `tunemate`:
  - `reminders` (JSON array of reminder objects): `Reminders.java:45-60`.
  - `asked_notifications` (boolean): `NativePlayerPlugin.java:84-86`.
- Files: `filesDir/covers/<reminderId>.jpg` (`Reminders.java:177-216`).
- WebView storage (localStorage, IndexedDB, Cache Storage) belongs to origin `https://tunemate-web.pages.dev`.
- `android:allowBackup="true"` (`AndroidManifest.xml:4`), so WebView data, including the token, can be part of Android backups.

### Must survive a rebuild
- `tunemate.token`, `tm-listen-queue`, IndexedDB `tunemate-offline` and `tunemate-record`, `tm-reminders-off`, `tm-notify-later:*`, the preferences (`tunemate.volume`, `tunemate.hideReminders`, `tunemate.record.countdown`), and native SharedPreferences `reminders`.
- **Critical:** this storage is bound to the origin `https://tunemate-web.pages.dev` inside the WebView. A rebuild that bundles assets locally (Capacitor default `https://localhost`) or changes the domain gives a fresh, empty origin. Users would be signed out and lose every download and unsaved draft unless a migration is written.

---

## 2. The Android app's architecture today

- **Shell:** Capacitor 8.6.0 (`mobile/package.json:13-17`), with only one npm plugin, `@capacitor/app` 8.1.2 (`android/app/src/main/assets/capacitor.plugins.json`).
- **Remote WebView:** `server.url = "https://tunemate-web.pages.dev"`, `androidScheme: https`, `errorPath: "offline.html"` (`mobile/capacitor.config.json:5-9`). The same values are copied into `android/app/src/main/assets/capacitor.config.json`.
  - `allowMixedContent:false` and `webContentsDebuggingEnabled:false` (`capacitor.config.json:12-13`).
  - `mobile/www/index.html` is just a meta-refresh to the live site.
  - `mobile/www/offline.html` (identical copy in `assets/public/offline.html`) says "You're offline" with a Try again button that navigates to the live URL.
  - So every UI change ships through Cloudflare Pages with no new APK.
- **MainActivity** (`java/com/tunemate/app/MainActivity.java:14-23`): a `BridgeActivity` that registers `NativePlayerPlugin` and `ReminderPlugin` by hand before `super.onCreate`, then calls `setMediaPlaybackRequiresUserGesture(false)` so "Play now" from a reminder can autoplay.
- **The page uses no Capacitor JS.** It talks to the injected `window.Capacitor` bridge through `nativePromise` and `addListener` (`frontend/src/player/native.js`, `reminders.js:22-30`, `App.jsx:75-81`).

### Native plugins

**`NativePlayer`** (`NativePlayerPlugin.java`)
- `update({playing,title,artist,cover})` (`:37-61`): if `PlaybackService.instance` exists, it calls `show()` on the UI thread. Otherwise it starts the service only when `playing` is true, through `startForegroundService` with `ACTION_UPDATE`, then requests `POST_NOTIFICATIONS` once (Android 13+, request code 7001, flag `asked_notifications`; `:79-90`).
- `stop()` (`:63-67`) stops the service. **The web side never calls it** (`native.js` only exposes `update` and `onRemote`).
- Static `remote(action)` (`:70-77`) sends a `"remote"` event with `{action}` to the page. If there is no bridge it returns false, and the service then stops itself.
- Page side: `PlayerProvider.jsx:476-497` sends `update` on track or playing changes and maps the actions `toggle`, `next`, `previous` and `pause`.

**`PlaybackService`** (`PlaybackService.java`)
- Foreground service with `foregroundServiceType="mediaPlayback"` (`AndroidManifest.xml:41-44`). It **does not play audio**; the audio is the WebView's `<audio>` element.
- Notification channel `playback`, "Now playing", IMPORTANCE_LOW, no badge (`:57-63`). Notification id 1.
- `MediaSessionCompat "TuneMate"` callbacks (`:65-73`):
  - play and pause both send `toggle`;
  - next and previous send `next` and `previous`;
  - stop sends `pause`.
- `render()` (`:112-138`):
  - metadata is title, artist and album art;
  - state is PLAYING or PAUSED with `PLAYBACK_POSITION_UNKNOWN`, so there is no seek bar or position;
  - while playing it calls `startForeground` (type MEDIA_PLAYBACK on API 29+);
  - while paused it calls `stopForeground(DETACH)` and re-posts the notification so it can be swiped away.
- The notification (`:140-167`) has MediaStyle with prev, play/pause and next actions (PendingIntents to the service, request codes 11-13). The delete intent is `ACTION_DISMISS` (code 10), which stops the service. Tapping it opens the launch intent.
- The cover is fetched with HttpURLConnection on a thread (`:177-200`).
- `onTaskRemoved` calls `stopSelf` (`:203-206`). `onStartCommand` returns START_NOT_STICKY.

**`Reminders`** (`ReminderPlugin.java` and `Reminders.java`)
- Methods:
  - `permission()` returns `"granted"`, `"denied"` or `"default"`. Below API 33 it is based on `areNotificationsEnabled` alone (`ReminderPlugin.java:63-77`).
  - `requestPermission()` uses the Capacitor permission alias `notifications`, which maps to POST_NOTIFICATIONS (`:79-92`).
  - `schedule({reminders:[{id,title,body,cover,playlistId,weekday,hour,minute}]})` (`:94-114`) validates `id`, `hour` and `minute`, saves the list to prefs, cancels the previous alarms, schedules all of them, and downloads the covers.
- Event `reminderOpened` with `{playlistId, action}` is sent with `retainUntilConsumed=true`, so a cold-start tap is not lost. It is reported from `load()` (launch intent) and `handleOnNewIntent` (`:40-61`). The extra is removed after the first report.
- Channel `hobby-reminders`, "Hobby reminders", IMPORTANCE_HIGH (`Reminders.java:128-134`).
- **Exact alarms** (`Reminders.java:108-118`):
  - `setExactAndAllowWhileIdle(RTC_WAKEUP)` if API < 31 or `canScheduleExactAlarms()`;
  - otherwise `setAndAllowWhileIdle` (inexact);
  - one alarm per reminder, re-armed for the next occurrence when it fires (`ReminderReceiver.java:20-25`);
  - `nextTrigger` (`Reminders.java:90-106`): weekday 0 means daily, 1-7 means Sun-Sat, in device local time.
- Notification (`Reminders.java:136-164`):
  - small icon `ic_stat_tunemate`, colour #A78BFA;
  - title is the hobby name, body "Your mix is ready";
  - BigPicture from the cached cover;
  - tap = action `"open"` (request code id*2), plus a "Play now" action `"play"` (id*2+1);
  - the intent goes to MainActivity with NEW_TASK|SINGLE_TOP.
- IDs (`frontend/src/reminders.js:16,84,87`): `700000 + hobby.id*10 (+ weekday 1-7)`.
- Covers are scheduled only when they are `http(s)` URLs (`reminders.js:78`). For a playlist without a cover it calls `api.playlist` to take the first track's cover (`reminders.js:68-74`).

### Manifest
- **Boot receiver:** `ReminderReceiver`, `exported=false`, filters BOOT_COMPLETED, MY_PACKAGE_REPLACED, TIME_SET and TIMEZONE_CHANGED, and calls `rescheduleAll(context, null)` (`AndroidManifest.xml:29-38`; `ReminderReceiver.java:26-28`). The alarm broadcast action is `com.tunemate.app.REMINDER`, an explicit intent.
- **Permissions** (`AndroidManifest.xml:59-70`): INTERNET, RECORD_AUDIO, MODIFY_AUDIO_SETTINGS, FOREGROUND_SERVICE, FOREGROUND_SERVICE_MEDIA_PLAYBACK, POST_NOTIFICATIONS, USE_EXACT_ALARM, RECEIVE_BOOT_COMPLETED.
- **FileProvider:** `${applicationId}.fileprovider` with `file_paths.xml` (external-path "." and cache-path "."). This is the Capacitor template default and no app code uses it.
- **Deep links and intent filters:** only MAIN/LAUNCHER (`:20-23`). `launchMode="singleTask"`.
  - There is no VIEW, https or custom-scheme filter, even though `strings.xml` defines `custom_url_scheme`.
  - `res/xml/config.xml` has `<access origin="*"/>` (Cordova default).
- **assetlinks / App Links:** `frontend/public/.well-known/assetlinks.json` grants `handle_all_urls` to package **`dev.pages.tunemate_web.twa`**, which is a leftover from an earlier TWA build. It does not match `com.tunemate.app`, and there is no `autoVerify` filter.
  - `frontend/public/_headers:5-7` serves it as JSON with CORS. The comment there ("without the proof, the app shows a browser address bar") describes TWA behaviour and is stale for Capacitor.
  - A copy also exists in the Google Play package folder, which I did not open.

### Back button
- `App.jsx:73-83` listens to `App.backButton` and calls `back("home")`. If that returns false (Home, with nothing behind it), it calls `App.minimizeApp`, so the app goes to the background and never exits from an inner screen.
- The logic is in `navigation.js:206-242`:
  1. close the top `useDismiss` popup, or else click the `.scrim` Cancel button;
  2. if `history.state.idx > 0`, go `history.back()`;
  3. if the app opened on an inner screen, replace it with home;
  4. otherwise return false.
- A 300 ms de-duplication guards against the system gesture and the edge swipe both firing (`:32,207-209`).

### Splash and icons
- Theme `AppTheme.NoActionBarLaunch` uses `Theme.SplashScreen` (androidx core-splashscreen 1.2.0), with background #09090b, animated icon `@drawable/splash_logo`, then `AppTheme.NoActionBar` (`res/values/styles.xml`). The legacy `splash.png` drawables are used as `android:background`.
- The adaptive icon has a monochrome layer (`mipmap-anydpi-v26/ic_launcher.xml`). The launcher background colour is #FFFFFF.
- All icons are generated by `mobile/scripts/make_icons.py` (Pillow), which also writes the web icons into `frontend/public`.
- The web intro (`index.html:45-62`, `intro.css`) continues the splash.

### Versions
- `versionCode 7`, `versionName "7.0"` (`android/app/build.gradle:21-22`).
- `minSdk 24`, `compileSdk 36`, `targetSdk 36` (`variables.gradle:2-4`). Java 21 (`capacitor.build.gradle`).
- Dependencies add `androidx.media:media:1.7.0`.
- Release signing comes from `~/TuneMate-signing/keystore.properties` or `$TUNEMATE_SIGNING`; without it the release build is unsigned. `minifyEnabled false`.
- `google-services.json` is applied only if present (there is no FCM).

---

## 3. Web push

- **Registration:** `registerServiceWorker(token)` (`push.js:23-30`) registers `/sw.js` and posts `{type:"TOKEN", token}` to the active worker. It is called as soon as a session exists (`App.jsx:172-183`).
- **Enable flow** (`push.js:101-161`, browser only):
  1. require a secure context and support for SW, PushManager and Notification (with an iPhone hint about adding to the Home Screen);
  2. `Notification.requestPermission()`;
  3. `GET /api/v1/push/vapid-public-key` (`backend/app/routers.py:1044-1047`);
  4. `pushManager.subscribe({userVisibleOnly:true, applicationServerKey})`;
  5. `PATCH /api/v1/auth/push-subscription {subscription}` (`routers.py:470-474`, `db.set_push_subscription` `db.py:433`);
  6. clear `tm-reminders-off`.
- The server keeps **one subscription per user** (`users.push_subscription`), so a second device replaces the first.
- **Status:** `reminderStatus` (`push.js:50-79`) returns `granted`, `default`, `denied`, `update-app` or `unsupported`. If the browser still has a subscription but the server has lost it (`!user.push_enabled`), it re-PATCHes it.
- **Disable:** `push.js:82-99` unsubscribes and PATCHes `{subscription:null}`. In the app it schedules an empty list instead.
- **Sending:** the Cloudflare cron calls `POST /api/v1/internal/tick` (`routers.py:1050-1072`, header `X-Tick-Secret`) and `scheduler.tick` (`backend/app/scheduler.py:203`).
  - Suppression rules (`:151-166`): disabled, quiet hours, already playing, dismissed in the last 2 h, daily cap 6.
  - Payload `{title, body:"Your mix is ready", image, data:{hobby_id, playlist_id, action:"OPEN_PLAYLIST"}}` (`:169-183`), sent with pywebpush and VAPID (`:186-200`).
  - A 404 or 410 response clears the subscription.
  - Each reminder also creates an in-app notification of type `"reminder"`.
- **Display:** the `push` handler (`sw.js:91-108`) shows a notification with tag `hobby-<id>`, the cover as icon and image, and actions Play / "Not now".
- **What a click opens** (`sw.js:110-145`):
  1. It POSTs `/api/v1/feedback/notification {hobby_id, response}` (accepted, or dismissed for "skip"; `routers.py:1036`).
  2. On accept with a playlist, it focuses an existing window and posts `OPEN_PLAYLIST`, which leads to `go("hobby", playlistId)` (`App.jsx:175-178`).
  3. With no window open, it opens `/?playlist=<id>`. **No code reads `?playlist=`** (no `location.search` use in `src`), so a cold-open notification lands on the restored or home screen, not the playlist.
  4. The "Play" action only opens the playlist; it does not start playback.

---

## 4. Offline downloads and recording drafts

### Which songs
- Only songs where `track.downloadable && track.audio_url` (`downloads.js:153`). The server decides: Jamendo and the reviewed regional catalogue yes, Audius never (DEVLOG Phase 1b; backend `tests/test_downloads.py`).
- Recordings are `downloadable:false` (`record/library.js:122`).
- Audio is fetched straight from the music host's `audio_url`, with streaming progress. A `content-type` other than `audio/*` or `octet-stream` is refused (`downloads.js:112-136`).
- The cover is fetched as a Blob; `data:` covers are kept as they are; a failed cover does not block the save.

### Storage and API
- IndexedDB, described in section 1.
- Downloads are per account: `downloads.ready(tokenOwner(token))` runs on sign-in or sign-out (`App.jsx:683-685`), and switching owner aborts active downloads.
- API: `save`, `saveAll` (sequential, stops on quota or cancel), `cancel`, `remove`, `removeAll`, `list` (newest first, `offline:true`, `playable:true`), `audioUrl` (a `blob:` URL).
- Hooks: `useDownloads`, `useSavedIds`, `useDownloadCount`.
- Friendly errors cover quota, cancel and network (`downloads.js:37-44`).

### Playback
- `PlayerProvider.jsx:66-96` decides once per track whether to play a saved file, so saving or removing the current song does not restart it.
- It loads a `blob:` URL through `downloads.audioUrl` and revokes it on change. If the file cannot be read, it falls back to streaming.

### Offline app shell
- The service worker serves `/assets/*` cache-first and pages network-first with a cache fallback (`sw.js:53-89`). The API and music hosts are never intercepted.
- `App.jsx:676-679`: when there is a token and `navigator.onLine===false`, the app goes straight to `OfflineApp`, which shows only Downloads (`App.jsx:627-645,765-771`).
- `Waking` and "server down" screens offer "Play your downloads" (`App.jsx:647-667,773-799`).
- An offline banner while online (`App.jsx:566-571`).
- Downloads screen: `screens/Downloads.jsx`.
- Entry points:
  - per-song `DownloadButton` (`components/TrackList.jsx:194`, `FullPlayer.jsx:84`, `NowPlayingPanel.jsx:54`);
  - `DownloadAllButton` (`components/Bits.jsx:197`, `screens/Regional.jsx:248`);
  - Library card and route `#/downloads` (`App.jsx:433,443-444`).
- In the Android app, offline cold start loads the remote URL. Whether the WebView's service-worker cache serves the shell before Capacitor's `errorPath` fires is **unclear**: DEVLOG line 119 says the Android flight-mode case was "Not checked".

### Recording drafts
- `record/library.js:10-51` holds a single `"current"` draft per device, with an in-memory fallback when IndexedDB is unavailable.
- Written by `screens/Record.jsx`:
  - on leaving mid-recording, the raw blob is kept if it is at least 1 s (`:340-354`);
  - after processing (`:307`);
  - before processing (`:384`).
- On opening Record, a processed draft goes straight to review, and a raw draft is processed again (`:329-339`).
- Cleared by Save success (`:506`), delete/discard (`:458`) and a silent recording (`:316`).

### Processing and saving
- `record/process.js:58-97`: decode at 48 kHz, fold to mono if correlation ≥ 0.97 (`dsp.js:551-561`), wrap the original as Ogg Opus with WebCodecs if possible (`encode.js:136-189`), clean in a Worker (`clean.worker.js`; chain in `dsp.js:478-548`: HPF 50 Hz, spectral denoise up to 12 dB, EQ of at most 3 dB, silence trim, 2:1 compression, -14 LUFS, -1.5 dBFS limiter), then encode as Opus, or WAV if it fits.
- Limits come from `GET /me/recordings`, with fallbacks of 10 min, 16 MB per file and a 100 MB quota (`Record.jsx:25-26`).
- Save (`Record.jsx:463-517`):
  1. a quota check that falls back to the preferred version only;
  2. `POST /me/recordings`;
  3. an XHR PUT per version with progress (`api.js:283,290-309`);
  4. on failure, the created recording is deleted and the draft kept.

---

## 5. The keepalive worker

- `keepalive/src/index.js` is a Cloudflare Worker with `API = "https://tunemate-oeko.onrender.com"` (`:14`). Each run:
  1. `GET /health` (user-agent `TuneMate-keepalive`, `cacheTtl 0`);
  2. if `env.TICK_SECRET` is set, `POST /api/v1/internal/tick` with header `X-Tick-Secret` (`:30-40`).
- When it runs:
  - `scheduled()` on the cron `"* * * * *"` (every minute; `keepalive/wrangler.toml` `[triggers] crons`). The file header comment and the backend docstring (`routers.py:1052`) still say "every 5 minutes", which is stale.
  - `fetch()`: **any HTTP request to the worker URL runs a full pass**, including the tick with the secret attached server-side, and returns the results as plain text (`:46-50`). It is unauthenticated and triggerable by anyone, although the server de-duplicates windows (`scheduler._handled_recently`).
- The Android app does not depend on the tick for reminders, but it does depend on the worker keeping Render awake (cold start 60 s or more, handled by `waitForServer` in `api.js:44-67`).

---

## 6. Weaknesses of the current Android approach (visible in code or comments)

1. **Remote WebView.**
   - The app is the live website; offline shows `offline.html` unless the SW cache works (untested, DEVLOG:119).
   - The native bridge (NativePlayer, Reminders, App) is exposed to any page loaded at that origin.
   - `config.xml` has `access origin="*"`.
   - There is no version handshake: the web checks only for plugin availability (`push.js:32-34` "update-app"; `reminders.js:22-28`).
2. **Origin-bound data.** The token, downloads and drafts live under the `tunemate-web.pages.dev` origin (section 1). `allowBackup=true`.
3. **Cold start and route restore.**
   - Only the hash is restored (`navigation.js:47-57`), with `idx` reset to 0, so Back goes to Home (`:225-233`).
   - The player queue, position and track are not persisted (only volume), so a process kill loses playback.
   - There is a 60 s+ wait if Render is asleep (`Waking`).
   - A notification cold-open with `/?playlist=` is ignored (section 3).
   - Native reminder taps are retained (`notifyListeners(..., true)`), but they are handled only after `api.me()` loads and the Workspace mounts.
4. **Back handling** is entirely in JS (popup stack, `.scrim` click heuristics that match "close|cancel|not now|skip|done|no" button text, `navigation.js:100-109`).
   - If the page is still loading (Waking, Auth, OfflineApp), the `backButton` listener in Workspace is not mounted. Capacitor's default then applies, which is unclear and may navigate WebView history or exit.
   - Duplicate gestures are de-duplicated by a 300 ms timer.
5. **Media session mirroring.**
   - The audio is in the WebView; the native service only mirrors title, artist, cover and playing.
   - There is no position, duration or seek (`PLAYBACK_POSITION_UNKNOWN`), and play/pause both map to `toggle`, which can invert state if out of sync.
   - The service is started only on `playing=true` through `startForegroundService`. A start from the background (for example autoplay of the next track after the notification was dismissed) can throw `ForegroundServiceStartNotAllowedException` on Android 12+. It is uncaught (`NativePlayerPlugin.java:47-57`).
   - When paused, the service leaves the foreground, so the process can be killed.
   - `onTaskRemoved` stops everything.
   - `NativePlayer.stop` is never called (sign-out or empty queue leaves the notification).
   - There is no explicit audio-focus handling natively.
   - Both web `navigator.mediaSession` (`PlayerProvider.jsx:453-473`) and the native session are set; whether that causes duplication in the WebView is unclear.
   - The notification permission is requested two ways: raw `ActivityCompat` 7001 and the Capacitor alias.
6. **Reminders.**
   - `USE_EXACT_ALARM` is a Play-policy-restricted permission (for alarm or calendar apps). On Android 12-12L (API 31-32), `USE_EXACT_ALARM` does not exist, so `canScheduleExactAlarms()` is false and alarms fall back to inexact.
   - Native reminders skip the server rules (quiet hours, daily cap, dismissal cooldown, already-playing) and send no `/feedback/notification` acceptance signal.
   - They use the device's timezone, not `users.timezone`.
   - **Sign-out does not clear native reminders** (`App.jsx:701-712`): the previous account's alarms keep firing.
   - They are rescheduled only while the app is open and hobbies change (`App.jsx:216-219`).
7. **Push in the app:** the WebView has no web push, so the app relies on native alarms.
8. **Service-worker feedback.**
   - `sw.js:121` POSTs to a **relative** `/api/v1/feedback/notification`. Production builds set `VITE_API_BASE` to Render (`docs/deployment.md:141`), and there is no Pages proxy (`_redirects` and functions are absent), so this probably hits Pages, not the API. This is plausible but unconfirmed, because the deployed build's `VITE_API_BASE` cannot be verified (local `dist` was built with "").
   - The SW token is memory-only, so it may be null after a worker restart.
   - `push` does `event.data.json()` with no null guard.
9. **Stale artifacts:**
   - TWA `assetlinks.json` for `dev.pages.tunemate_web.twa`;
   - the comment in `_headers`;
   - the FileProvider template;
   - `custom_url_scheme` with no intent filter;
   - the `tm-last-idx` write-only key;
   - the keepalive "5 minutes" comments;
   - the `current_architecture.md` claims ("Frontend tests: none", "No audio caching"), which are outdated.

---

## 7. Feature list

### Session token persistence
- What it does: stores the JWT and attaches it to every API call and upload. Changing it clears the 3-minute read cache.
- Where: frontend/src/api.js:9,25-30,83-86,296; App.jsx:670,701-712,731-734
- Depends on: localStorage `tunemate.token`; backend `/auth/*`; error codes in `SESSION_ENDED` (api.js:13-15)
- User-visible entry point: sign in, sign up and sign out (Auth screen, ProfileMenu)
- Existing tests: none specific (the frontend tests mock the API)
- Rebuild notes: the token is origin-bound in the WebView, so keep the origin or migrate it. A 401 or `SESSION_ENDED` signs out with "Your session ended" (App.jsx:149-153). `tokenOwner` (listening.js:54-64) decodes `sub` without verifying it, and both downloads and the listening queue are keyed on it.

### Read-through API cache
- What it does: keeps GET responses for catalogue, genres, reference and regional data for 3 minutes. Searches bypass it; `savePreferences` and token changes clear it.
- Where: frontend/src/api.js:117-126,188,193,230-232,239-251
- Depends on: in-memory Map only
- User-visible entry point: none (faster back-navigation)
- Existing tests: none
- Rebuild notes: `var cache`, because `token.clear()` can run before the module line (api.js:118).

### Cold-start server wait
- What it does: polls `/health` every 2.5 s, for up to 150 s. After 1.5 s it shows "Waking up the server", then "The server is not answering" with a retry. Auth calls wait up to 90 s first.
- Where: frontend/src/api.js:44-67; App.jsx:647-667,692-699,716-731,777-799; backend/app/main.py:174
- Depends on: `/health`; the keepalive worker
- User-visible entry point: Waking screen
- Existing tests: none found
- Rebuild notes: long timeouts on auth calls (70 s). "Play your downloads" is offered while waking.

### Service worker app-shell caching (open offline)
- What it does: precaches the shell plus the hashed assets parsed from the HTML. Assets are cache-first and pages network-first, with `/` as the offline fallback. Old caches are deleted and assets capped at 80.
- Where: frontend/public/sw.js:8-89
- Depends on: Cache Storage `tunemate-v2`, `tunemate-assets`; same-origin only
- User-visible entry point: none (the app opens offline)
- Existing tests: none (DEVLOG notes a manual browser check)
- Rebuild notes: `skipWaiting` plus `clients.claim`. The cache name `tunemate-v2` must change, or the cleanup logic must be kept. The API and music hosts are never intercepted.

### Offline mode (downloads-only app)
- What it does: with no connection and a token, it opens straight to Downloads. Waking or "down" screens offer "Play your downloads". A banner appears when the connection drops while online.
- Where: frontend/src/App.jsx:615-645,676-680,765-776,566-571
- Depends on: `navigator.onLine` and online/offline events; IndexedDB `tunemate-offline`
- User-visible entry point: automatic; buttons "Play your downloads" and "Downloads"
- Existing tests: none for the shell; download logic in offline/downloads.test.js
- Rebuild notes: likes and add-to-playlist are hidden offline (Downloads.jsx:11). "Try again" reloads the page.

### Offline song downloads
- What it does:
  - saves allowed songs (audio Blob plus cover) to IndexedDB, per account;
  - shows progress at about 2% steps, with cancel;
  - Download all runs one at a time and stops on a full disk;
  - asks for persistent storage once.
- Where: frontend/src/offline/downloads.js:46-363; components/DownloadButton.jsx:26,84-110; TrackList.jsx:194; FullPlayer.jsx:84; NowPlayingPanel.jsx:54; Bits.jsx:197; screens/Regional.jsx:248
- Depends on: IndexedDB `tunemate-offline` (meta, audio); `track.downloadable` from the backend (`regional.download_allowed`, `TrackOut.downloadable`); CORS-readable music hosts
- User-visible entry point: download icon on rows and players; "Download all" on Play-all bars and Regional
- Existing tests: frontend/src/offline/downloads.test.js (15 cases: save, refuse, non-audio, cover failure, cancel, per-account, restart, sign-out, download all, ordering, listeners, formatBytes); round3.test.jsx "downloads that are not allowed"; backend tests/test_downloads.py
- Rebuild notes:
  - the key format is `"<owner>:<trackId>"`;
  - the audio and meta rows must be written atomically;
  - the KEEP field whitelist (downloads.js:25-27);
  - Audius must never be downloadable.

### Downloads screen and offline playback
- What it does: lists saved songs newest first, with count, size and free space. It can remove one or all (with a confirm). The player plays the saved `blob:` file and falls back to streaming.
- Where: frontend/src/screens/Downloads.jsx:13-110; player/PlayerProvider.jsx:66-96; App.jsx:443-444
- Depends on: `downloads.list` and `audioUrl`; `navigator.storage.estimate`
- User-visible entry point: `#/downloads`, Library card, sidebar
- Existing tests: downloads.test.js (list and remove); none for the player's local source
- Rebuild notes: the local-vs-stream decision is made once per track id (`plan` ref), and blob URLs are revoked.

### Web push reminders (browser/PWA)
- What it does: subscribes to push with VAPID and saves the subscription on the server. The server cron sends hobby-time notifications, which the service worker displays with Play / "Not now".
- Where: frontend/src/push.js:20-161; public/sw.js:91-108; backend/app/routers.py:470-474,1044-1072; backend/app/scheduler.py:151-200,203+; db.py:433
- Depends on: VAPID keys (server env `VAPID_PUBLIC_KEY`, `VAPID_PRIVATE_KEY`, `VAPID_CONTACT`); `INTERNAL_TICK_SECRET`; `users.push_subscription`; `notification_log`; keepalive worker; localStorage `tm-reminders-off`
- User-visible entry point: Profile > Reminders switch; Home reminders card; first-run prompt; OS notification
- Existing tests: backend test_api.py:307,340,348,356,377; test_profile_media.py:104,115; test_scheduler.py (window, quiet hours, daily cap, once per window); round3.test.jsx "Profile > Reminders"
- Rebuild notes:
  - status must never say "granted" unless it would really work (push.js:42-49);
  - re-save the subscription when the server lost it;
  - one subscription per user;
  - 404 or 410 clears it;
  - iOS needs a Home Screen install.

### Notification click handling and acceptance feedback
- What it does: logs accepted or dismissed to the server and opens or focuses the app on the hobby playlist.
- Where: frontend/public/sw.js:110-158; App.jsx:175-180; backend routers.py:1036-1039
- Depends on: in-memory SW token (sent with the `TOKEN` message); `/api/v1/feedback/notification`
- User-visible entry point: tapping a web-push notification
- Existing tests: backend test_api.py:307 (logging); none for the SW
- Rebuild notes:
  - the relative API URL is probably broken in production (section 6.8);
  - `/?playlist=` is never read on cold open;
  - the "Play" action does not autoplay;
  - acceptance-rate metrics depend on this.

### First-run reminder prompt
- What it does: after onboarding, if reminders are "default", it asks once (900 ms delay). "Not now" holds until the next sign-in.
- Where: frontend/src/App.jsx:185-200
- Depends on: localStorage `tm-notify-later:<userId>` (cleared on sign-out)
- User-visible entry point: dialog after sign-in
- Existing tests: none found
- Rebuild notes: must not appear on top of onboarding.

### Home reminders card (dismissible)
- What it does: a reminders card on Home that stays closed once closed.
- Where: frontend/src/screens/Home.jsx:55-63
- Depends on: localStorage `tunemate.hideReminders`
- User-visible entry point: Home
- Existing tests: none found
- Rebuild notes: the flag is device-wide, not per account.

### Native hobby reminders (Android)
- What it does:
  - schedules exact alarms on the phone for each hobby time and weekday;
  - shows a high-priority notification with the hobby name, "Your mix is ready", a BigPicture cover cached for offline use and a "Play now" button;
  - re-arms after each fire and after a reboot, package update, time change or timezone change.
- Where: frontend/src/reminders.js:15-101; push.js:34-40,51-57,84-87,104-114; App.jsx:202-219; mobile/.../ReminderPlugin.java:28-115; Reminders.java:40-217; ReminderReceiver.java:16-30; AndroidManifest.xml:29-38,66-70
- Depends on: `Reminders` plugin; POST_NOTIFICATIONS, USE_EXACT_ALARM, RECEIVE_BOOT_COMPLETED; SharedPreferences `tunemate/reminders`; `filesDir/covers`; `/hobbies` and `/playlists` (`hobby.notifications_on`, `start_time`, `days`)
- User-visible entry point: Profile > Reminders; OS notification
- Existing tests: round3.test.jsx "Profile > Reminders" (web side); no native tests (only the template ExampleUnitTest)
- Rebuild notes:
  - keep the ID scheme `700000 + hobby.id*10 + weekday(1=Sun..7)` so old alarms can be cancelled;
  - `schedule` replaces the whole list;
  - `days` expansion (DAILY, WEEKDAYS, WEEKENDS, day codes) is in reminders.js:46-55;
  - not cleared on sign-out;
  - no server suppression rules;
  - device timezone;
  - inexact on API 31-32.

### Reminder open / "Play now"
- What it does: a tap opens `#/hobby/<playlistId>`. "Play now" also starts playing the playable tracks with context kind `hobby`. Cold-start taps are retained until the page listens.
- Where: ReminderPlugin.java:40-61; Reminders.java:149-174; reminders.js:95-101; App.jsx:221-237; MainActivity.java:21 (autoplay without a gesture)
- Depends on: Capacitor event retention; `api.playlist`
- User-visible entry point: native reminder notification
- Existing tests: none
- Rebuild notes: autoplay requires `setMediaPlaybackRequiresUserGesture(false)` or a native player.

### Background playback with native media notification (Android)
- What it does: keeps the app alive while music plays through a mediaPlayback foreground service. It shows prev, play/pause and next on the shade, lock screen and headset, and relays them to the web player.
- Where: frontend/src/player/native.js:12-22; PlayerProvider.jsx:476-497; NativePlayerPlugin.java:28-91; PlaybackService.java:35-221; AndroidManifest.xml:41-44
- Depends on: `NativePlayer` plugin; FOREGROUND_SERVICE_MEDIA_PLAYBACK; POST_NOTIFICATIONS; channel `playback`; androidx.media 1.7.0
- User-visible entry point: media notification and lock screen
- Existing tests: none
- Rebuild notes:
  - no position or seek;
  - play and pause both map to `toggle`;
  - swiping the notification while paused stops the service;
  - swiping the task away stops it;
  - the FGS start-from-background risk;
  - `stop()` is unused;
  - the cover loads over HTTP on a thread.

### Web Media Session
- What it does: sets lock-screen metadata and play, pause, next and previous handlers in browsers.
- Where: frontend/src/player/PlayerProvider.jsx:453-473
- Depends on: `navigator.mediaSession`
- User-visible entry point: browser and OS media controls
- Existing tests: none
- Rebuild notes: artwork is declared as 300x300 image/jpeg regardless of the real type.

### Android hardware Back
- What it does: closes a popup, then the full player, then goes back a screen, then replaces an inner screen with Home. Only on Home with nothing behind does it minimize the app (never exit).
- Where: frontend/src/App.jsx:69-83; navigation.js:79-109,206-242
- Depends on: `@capacitor/app` (`backButton`, `minimizeApp`)
- User-visible entry point: system Back and back gesture
- Existing tests: navigation.test.jsx (back sequences, double-report de-dup, inner-screen fallback, popups); round3.test.jsx "Back with a popup open"
- Rebuild notes: the listener exists only inside the signed-in Workspace; undismissable popups swallow Back; 300 ms de-dup.

### Hash-route history, edge swipe, full-player overlay entry
- What it does: hash routes stamped with `history.state.idx`. The full player is its own history entry, and a left-edge swipe goes back.
- Where: frontend/src/navigation.js:35-45,118-276; useEdgeSwipe.js; App.jsx:62-64,89
- Depends on: History API
- User-visible entry point: every screen
- Existing tests: navigation.test.jsx (full-screen player, edge swipe)
- Rebuild notes: `replace()` for search typing, so Back leaves search in one step.

### Last-route restore on cold start
- What it does: reopens the last screen after Android kills the process. It skips `#/` and `#/shared/*`.
- Where: frontend/src/navigation.js:29,47-57,111-117; App.jsx:708
- Depends on: localStorage `tm-last-route`
- User-visible entry point: app launch
- Existing tests: test-setup.js clears it; navigation.test.jsx "opened straight onto an inner screen"
- Rebuild notes: the player queue is not restored; idx resets to 0.

### Scroll memory and per-entry page state
- What it does: restores the scroll position and small page choices when returning to a history entry.
- Where: frontend/src/navigation.js:278-347
- Depends on: sessionStorage `tm-scroll`, `tm-entry:*`
- User-visible entry point: none (behaviour)
- Existing tests: navigation.test.jsx "page state per history entry"
- Rebuild notes: retries for 2.5 s while content loads; stops on touch or wheel.

### Launch splash and web intro
- What it does: the Android 12 splash shows the logo on #09090b. The web then plays an equaliser intro once per session.
- Where: mobile/android/app/src/main/res/values/styles.xml (NoActionBarLaunch); frontend/index.html:45-62; src/intro.css
- Depends on: core-splashscreen; sessionStorage `tm-intro`
- User-visible entry point: app launch
- Existing tests: none
- Rebuild notes: the visual hand-off from splash to intro must match.

### Listening-event queue
- What it does: records real listening time per play (complete, skip, partial, stopped) and queues it in localStorage, keyed to the owner. It sends batches of 100 every 60 s, with `keepalive` on page close and idempotent `client_id`. It stops on `personalisation_off`.
- Where: frontend/src/player/listening.js; PlayerProvider.jsx (~98-110); api.js:233-234
- Depends on: localStorage `tm-listen-queue`; `POST /me/listening-events`
- User-visible entry point: none
- Existing tests: frontend/src/player/listening.test.js (15 cases)
- Rebuild notes: the queue must survive restarts. Never upload another owner's events.

### Volume persistence
- What it does: remembers the player volume (default 0.9).
- Where: PlayerProvider.jsx:51-54,264
- Depends on: localStorage `tunemate.volume`
- User-visible entry point: volume slider
- Existing tests: none
- Rebuild notes: —

### Record (microphone capture)
- What it does:
  - asks for the microphone only on Record, with echo cancellation, noise suppression and AGC off;
  - MediaRecorder at 128 kbps;
  - a live level meter;
  - pause and resume;
  - auto-pause when the app is hidden, the mic is muted or the track ends;
  - a max-length limit;
  - an optional countdown.
- Where: frontend/src/record/recorder.js:13-168; screens/Record.jsx; App.jsx:401-402
- Depends on: getUserMedia, MediaRecorder, AudioContext; Android RECORD_AUDIO and MODIFY_AUDIO_SETTINGS (AndroidManifest.xml:62-63); localStorage `tunemate.record.countdown`
- User-visible entry point: `#/record`
- Existing tests: record/record.test.jsx "Record" (11 cases, including the mic refusal, the background pause and Back while recording)
- Rebuild notes: never record in the background; the mic error codes map to the help text (Record.jsx:31-40).

### Recording clean-up and encoding
- What it does: decode, optional mono fold, keep the original (Ogg Opus re-wrap), clean in a Worker (HPF, denoise, EQ, trim, compression, -14 LUFS, limiter), and encode as Opus or WAV within the size limit.
- Where: frontend/src/record/process.js:58-97; clean.worker.js; dsp.js:478-561; encode.js:110-199
- Depends on: OfflineAudioContext, Worker, WebCodecs `AudioEncoder`
- User-visible entry point: Record processing stages
- Existing tests: record/dsp.test.js (FFT, loudness, denoise, clean-up, helpers); record.test.jsx "the Ogg Opus wrapper"
- Rebuild notes: a "silent" error code; "too-big"; one full audio copy alive at a time (transferred buffers).

### Recording drafts (unsaved recording kept on device)
- What it does: keeps the raw or processed recording in IndexedDB until Save or Delete. It is restored or reprocessed when Record is opened again.
- Where: frontend/src/record/library.js:10-51; screens/Record.jsx:307,316,329-354,384,458,506,563
- Depends on: IndexedDB `tunemate-record`/`drafts` key `current`; memory fallback
- User-visible entry point: Record ("Your last recording wasn't saved yet")
- Existing tests: record.test.jsx "brings back an unsaved recording after the app was closed", "asks before deleting an unsaved recording", "keeps the recording when saving fails"
- Rebuild notes: one slot per device; owner check on read.

### Save recording to account and Recorded Songs
- What it does:
  - checks the quota and falls back to saving one version;
  - creates the recording, then uploads each version with progress;
  - rolls back on failure;
  - Recorded Songs plays recordings through the normal player from signed links; they cannot be liked or downloaded.
- Where: screens/Record.jsx:463-517; screens/RecordedSongs.jsx; record/library.js:106-127; api.js:279-309; backend app/recordings.py (`me_router`, `audio_router`, main.py:170)
- Depends on: `/me/recordings` endpoints; server storage quota
- User-visible entry point: Save on Record; `#/recordings`; Library card
- Existing tests: record.test.jsx (save with progress, nearly-full storage, Recorded Songs cases, "a recording as a track"); backend tests/test_recordings.py
- Rebuild notes: track id `rec:<id>`, `kind:"recording"`; deterministic waveform cover (library.js:56-81).

### PWA manifest and icons
- What it does: makes the site installable (standalone, portrait, #121016) with 192 and 512 maskable icons.
- Where: frontend/public/manifest.webmanifest; index.html:6-15; mobile/scripts/make_icons.py
- Depends on: —
- User-visible entry point: browser install / Add to Home Screen
- Existing tests: none
- Rebuild notes: `theme-color` differs between index.html (#09090b) and the manifest (#121016).

### Digital Asset Links file
- What it does: serves `/.well-known/assetlinks.json` as JSON with CORS.
- Where: frontend/public/.well-known/assetlinks.json; frontend/public/_headers:5-7
- Depends on: Cloudflare Pages `_headers`
- User-visible entry point: none
- Existing tests: none
- Rebuild notes: it targets the stale package `dev.pages.tunemate_web.twa`, not `com.tunemate.app`, and no app intent filter uses it. Update it if App Links are added.

### Android offline error page
- What it does: when the remote site fails to load, Capacitor shows the bundled "You're offline" page with Try again.
- Where: mobile/capacitor.config.json:8; mobile/www/offline.html; android/app/src/main/assets/public/offline.html
- Depends on: Capacitor `errorPath`
- User-visible entry point: app launch with no network (when the SW cache does not serve the page; unclear which wins)
- Existing tests: none
- Rebuild notes: it says "needs the internet to stream music", which conflicts with offline downloads.

### Keepalive and reminder tick (Cloudflare Worker)
- What it does: every minute it pings `/health` and, if the secret is set, POSTs `/api/v1/internal/tick`. Any HTTP request to the worker also runs a pass.
- Where: keepalive/src/index.js:14-51; keepalive/wrangler.toml (crons `* * * * *`)
- Depends on: worker secret `TICK_SECRET` (equal to the backend `INTERNAL_TICK_SECRET`); the Render URL is hard-coded
- User-visible entry point: none
- Existing tests: backend test_api.py:340-356 (tick auth); test_scheduler.py:296 (once per window with a tick every minute)
- Rebuild notes: the public `fetch` handler is triggerable by anyone; comments say 5 minutes; the API host is hard-coded.

### Android release build and signing
- What it does: versionCode 7 / versionName 7.0. Signing comes from an external properties file, and the release build is unsigned without it.
- Where: mobile/android/app/build.gradle:3-48; variables.gradle
- Depends on: `TUNEMATE_SIGNING` env var or `~/TuneMate-signing/keystore.properties` (not read)
- User-visible entry point: none
- Existing tests: template ExampleUnitTest and ExampleInstrumentedTest only
- Rebuild notes: per user memory, builds overwrite `Downloads\TuneMate.apk`. `minifyEnabled false`.
