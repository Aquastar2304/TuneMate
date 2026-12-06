# TuneMate rebuild: Architecture (Stage 2 proposal)

**Status:** Stage 2 proposal. The user approved this stage in advance ("decide yourself, do everything, don't ask"), so the decisions below are final unless a later stage finds a hard blocker. Any such change is recorded in `IMPLEMENTATION_LOG.md`.

**Inputs:** `FEATURE_INVENTORY.md` (§2 architecture, §3 structural problems, §4 screens, §6 data) and `research/01`-`08`. Feature ids (F-0xx) refer to the inventory.

**One-line summary:** replace the Capacitor WebView shell with a new native Android app (Kotlin, Jetpack Compose, Media3) in `tunemate-android/`. It talks to the **unchanged** FastAPI backend. The web app stays online for browser users and shared links.

---

## 1. Options considered

The user's priorities, in order, come from the Stage 1 findings and the brief:
1. Back that always does exactly one predictable thing and never closes the app from an inner screen.
2. A fast cold start that opens on Home, not on a stale last route.
3. Notifications (reminders, "Play now", in-app updates) that open the right screen, even when the app was killed.
4. Background playback that keeps going with the screen off, with real lock-screen and notification controls.
5. Smooth gestures and motion (mini player to full player, predictive back, swipe to collapse).

| Option | What it means | Strengths | Weaknesses for these priorities | Verdict |
|---|---|---|---|---|
| **A. Native Kotlin + Jetpack Compose + Media3** | New Android app. UI in Compose, playback in a Media3 `MediaSessionService` | <ul><li>The player runs *in* the service: no mirroring, real seek bar, lock screen, Bluetooth and Android Auto-style controls for free.</li><li>One Activity, one back dispatcher, predictive back supported by androidx.</li><li>AlarmManager, WorkManager, BootReceiver, `onNewIntent` are first-class.</li><li>No WebView boot, no remote site to download: cold start is a few hundred ms.</li><li>Opens fully offline.</li></ul> | <ul><li>Every screen must be rewritten (about 30 screens).</li><li>Android only; iOS would be a separate project.</li><li>The web app and Android app no longer share UI code.</li></ul> | **Chosen** |
| B. Flutter | Dart UI with `just_audio` + `audio_service` | <ul><li>One codebase could later cover iOS.</li><li>Good animation engine.</li></ul> | <ul><li>Playback, notifications and back are plugins that wrap the same Android APIs. When they misbehave you debug two layers.</li><li>`audio_service` adds its own isolate/service model on top of Media3.</li><li>Back handling (`PopScope`) and predictive back lag behind the platform.</li><li>A new language and toolchain for this project.</li></ul> | Rejected |
| C. React Native | JS UI with `react-native-track-player` | <ul><li>Could reuse some React knowledge from `frontend/`.</li></ul> | <ul><li>The screens are not reusable anyway (DOM and CSS versus native views).</li><li>Track player and notifications are community modules; the same "JS controls a native mirror" split that caused bugs today.</li><li>Heavier cold start (JS bundle).</li></ul> | Rejected |
| D. Keep Capacitor, bundle assets locally | Ship `frontend/dist` inside the APK instead of loading the live site | <ul><li>Smallest change. Opens offline.</li></ul> | <ul><li>The web `<audio>` element stays the real engine; the native service still only mirrors it (problem 2).</li><li>Back is still hash history plus heuristics (problem 3).</li><li>The origin changes to `https://localhost`, so the token, downloads and drafts are lost anyway (problem 8).</li><li>Fixes cold start and offline only.</li></ul> | Rejected |
| E. Trusted Web Activity (TWA) | The site in a Chrome custom tab | <ul><li>No app code at all.</li></ul> | <ul><li>No native playback service, no alarms, no native back control, no offline audio beyond the browser's.</li><li>Needs Digital Asset Links (the old TWA file is stale, F-119).</li><li>Worse than today on every priority.</li></ul> | Rejected |

**Why A wins.** Each of the five priorities is a platform feature on Android: `OnBackPressedDispatcher` and predictive back, Activity launch and saved state, `NotificationManager` and `AlarmManager`, `MediaSessionService`, and Compose gestures and shared-element transitions. Option A uses each one directly with no bridge in between. The cost is rewriting the UI, which Stage 1 showed is needed anyway: the inventory lists every screen, overlay and behaviour, so the rewrite has a complete spec.

---

## 2. Chosen stack (exact versions)

All versions were released before mid-2025 and are pinned in `gradle/libs.versions.toml`.

| Area | Choice | Version |
|---|---|---|
| Language | Kotlin, with `org.jetbrains.kotlin.plugin.compose` and `plugin.serialization` | 2.2.10 |
| Build | Android Gradle Plugin | 8.13.0 |
| Build | Gradle wrapper (copied from `mobile/android/gradle/wrapper/*`, `gradlew`, `gradlew.bat`) | 8.14.3 |
| JDK | Toolchain JDK 21, bytecode target 17 | 21 / 17 |
| SDK | compileSdk / targetSdk / minSdk | 36 / 36 / 26 (Android 8.0) |
| UI | Compose BOM: ui, foundation, animation, material3, material-icons-extended, ui-text-google-fonts, ui-tooling-preview | 2025.08.00 |
| Activity | androidx.activity:activity-compose | 1.10.1 |
| Core | androidx.core:core-ktx / core-splashscreen | 1.16.0 / 1.0.1 |
| Lifecycle | lifecycle runtime-ktx, runtime-compose, viewmodel-compose, process | 2.9.2 |
| Playback | androidx.media3: exoplayer, session | 1.8.0 |
| Storage | androidx.datastore:datastore-preferences | 1.1.7 |
| Background work | androidx.work:work-runtime-ktx | 2.10.3 |
| Colour | androidx.palette:palette-ktx | 1.0.0 |
| Images | io.coil-kt.coil3: coil-compose, coil-network-okhttp | 3.3.0 |
| HTTP | com.squareup.okhttp3:okhttp | 4.12.0 |
| JSON | org.jetbrains.kotlinx:kotlinx-serialization-json | 1.9.0 |
| Coroutines | org.jetbrains.kotlinx:kotlinx-coroutines-android | 1.10.2 |
| Tests | junit 4.13.2, kotlinx-coroutines-test 1.10.2, okhttp3 mockwebserver 4.12.0, org.json:json 20240303 | — |

**Deliberately not used:** no DI framework (a hand-written `AppContainer`), no Room (the server is the database; local data is small JSON files and DataStore), no Firebase, no Retrofit (a thin typed `Api` over OkHttp is about 400 lines and has no reflection), no Navigation-Compose (see §5: one hand-written `Navigator` whose back policy is a pure, testable function).

**App identity:** `applicationId = "com.tunemate.app"` (the same as the Capacitor app, so it installs over it), `versionCode = 8`, `versionName = "8.0"`.

**Note on minSdk:** the old app had minSdk 24. Phones on Android 7.x cannot install 8.0 and stay on version 7. Android 8+ covers almost all active devices, and it lets us drop several compatibility paths (notification channels always exist, adaptive icons, `AudioFocusRequest`).

---

## 3. Layers and package layout

```mermaid
flowchart TB
    subgraph UI["UI layer (Compose, one Activity)"]
        Screens["ui/screens/&lt;feature&gt;<br/>Screen + ViewModel"]
        Player["ui/player<br/>mini + full player, queue"]
        Comps["ui/components + ui/theme"]
        Host["MainActivity → AppRoot<br/>ONE back handler, OverlayHost"]
    end
    subgraph APP["App services (process-wide singletons in AppContainer)"]
        Nav["navigation<br/>Navigator + BackPolicy + DeepLinks"]
        Conn["playback<br/>PlayerConnection (MediaController)"]
        Notif["notifications<br/>ReminderScheduler, UnreadWorker"]
        Rec["record<br/>Recorder, Dsp, Encoder, Drafts"]
        Off["offline<br/>DownloadManager, OfflineIndex"]
    end
    subgraph DATA["Data layer"]
        Repos["core/data<br/>repositories per area"]
        Auth["core/auth<br/>SessionStore (DataStore), AuthRepository"]
        Prefs["core/prefs<br/>AppPrefs (DataStore)"]
        Net["core/net<br/>ApiClient (OkHttp) + Api + ServerWaker"]
        Cfg["core/config<br/>BuildConfig.API_BASE"]
    end
    Svc["PlaybackService (MediaSessionService)<br/>ExoPlayer, ListeningTracker, SleepTimer"]
    Backend[("FastAPI backend (unchanged)<br/>https://tunemate-oeko.onrender.com/api/v1")]

    Screens --> Nav
    Screens --> Repos
    Player --> Conn
    Host --> Nav
    Conn <-->|SessionToken / MediaController| Svc
    Svc --> Repos
    Notif --> Repos
    Rec --> Repos
    Off --> Net
    Repos --> Net
    Repos --> Auth
    Net --> Auth
    Net --> Cfg
    Net --> Backend
```

**Dependency rule:** arrows point one way. UI may use app services and repositories. App services use repositories. Repositories use `core/net` and `core/auth`. Nothing in `core` knows about Compose. The service never touches UI classes.

**Package layout** (`tunemate-android/app/src/main/java/com/tunemate/app/`):

```
TuneMateApp.kt              Application: builds AppContainer, channels, Coil loader
AppContainer.kt             manual DI: creates every singleton once
MainActivity.kt             single Activity; splash; intent → Navigator; setContent { AppRoot }
core/
  config/   AppConfig.kt (BuildConfig.API_BASE, timeouts, limits)
  net/      ApiClient.kt (OkHttp, auth header, error envelope), Api.kt (typed calls),
            Models.kt (@Serializable DTOs mirroring backend/app/schemas.py),
            ApiError.kt, ServerWaker.kt, ResponseCache.kt, ProgressBody.kt
  auth/     SessionStore.kt (DataStore: token, user id, cached user), AuthRepository.kt
  data/     CatalogueRepo, LibraryRepo, PlaylistRepo, HobbyRepo, MeRepo (prefs, recs, daily,
            insights, notifications, recent items), RegionalRepo, RecordingsRepo, ReferenceRepo
  prefs/    AppPrefs.kt (artwork mode, record countdown, reminders-off, prompt answered,
            hide-reminders card, notification dedupe ids, last-seen unread ids)
offline/    DownloadManager.kt, OfflineIndex.kt (JSON per owner), OfflineFiles.kt
navigation/ Route.kt (@Serializable sealed interface), Navigator.kt, BackPolicy.kt (pure),
            DeepLinks.kt (pure), HashLinks.kt (pure: server "#/..." links → Route), Overlay.kt
playback/   PlaybackService.kt, PlayerConnection.kt, PlayerUiState.kt, MediaItems.kt,
            QueueStore.kt (persist queue), ListeningTracker.kt, ListenQueue.kt, SleepTimer.kt
notifications/ Channels.kt, ReminderScheduler.kt, ReminderReceiver.kt, BootReceiver.kt,
            ReminderMath.kt (pure), UnreadWorker.kt, NotificationPermission.kt, LegacyCleanup.kt
record/     Recorder.kt (AudioRecord), Dsp.kt (port of dsp.js), Cleaner.kt, AacEncoder.kt
            (MediaCodec + MediaMuxer), DraftStore.kt, Uploader.kt
ui/
  theme/    Color.kt, Type.kt (Manrope), Shape.kt, Spacing.kt, Motion.kt, TuneMateTheme.kt,
            PlayerTheme.kt (dark immersive, Palette)
  components/ PillNavBar, TrackRow, Cards, SectionHeader, Chips, Buttons, Sheet, Dialog,
            Skeleton, EmptyState, ErrorState, Toast, ArtworkImage, DownloadButton, LikeButton
  player/   MiniPlayer, FullPlayer, TurntableArt, BlobDiscArt, SeekBar, QueueOverlay,
            SleepTimerSheet, WhyThisSongSheet
  screens/  auth, onboarding, home, search, genre, mood, artist, regional, foryou, hobby,
            mix, library, liked, downloads, playlist, shared, recent, insights,
            notifications, record, recordings, profile, settings, system (waking, down, offline)
```

`app/src/test/java/com/tunemate/app/` holds the JVM unit tests (§15).

---

## 4. Single sources of truth

| Concern | The one owner | Everyone else |
|---|---|---|
| Which screen is showing, what overlays are open | `Navigator` (one instance in `AppContainer`) | Screens call `navigator.push/replaceTab/openOverlay/closeOverlay`. No screen keeps its own "current screen" state |
| What is playing, queue, position | The `ExoPlayer` inside `PlaybackService` | UI reads `PlayerConnection.state: StateFlow<PlayerUiState>` and sends commands through it. No second player, no copy of the queue in UI state |
| Who is signed in | `SessionStore` (DataStore) | `ApiClient` reads the token from it; sign-out clears it, and everything else reacts to `session.flow` |
| Which songs are on the device | `OfflineIndex` (per-owner JSON + files) | Download buttons and the player ask it |
| Unsaved recording | `DraftStore` (files in `filesDir/record/`) | Record screen reads and writes only through it |
| Back behaviour | `BackPolicy.decide(...)`, a pure function | The single root back handler (a `PredictiveBackHandler`) calls it and executes the one returned action |

---

## 5. Navigation design

### 5.1 Model

```kotlin
@Serializable sealed interface Route {
  @Serializable data object Home : Route
  @Serializable data class Search(val query: String = "") : Route
  @Serializable data class Genre(val name: String) : Route
  @Serializable data class Mood(val mood: String, val label: String) : Route
  @Serializable data class Artist(val name: String) : Route
  @Serializable data class Regional(val state: String = "", val language: String = "") : Route
  @Serializable data object ForYou : Route
  @Serializable data class HobbyPlaylist(val playlistId: Long, val autoplay: Boolean = false) : Route
  @Serializable data object HobbyInput : Route
  @Serializable data object HobbyReview : Route
  @Serializable data class Mix(val key: String) : Route          // "reco:<k>" or "daily:<kind>"
  @Serializable data object Library : Route
  @Serializable data object Liked : Route
  @Serializable data object Downloads : Route
  @Serializable data class UserPlaylist(val id: Long, val openAddSongs: Boolean = false) : Route
  @Serializable data class Shared(val token: String) : Route
  @Serializable data object Recent : Route
  @Serializable data object Insights : Route
  @Serializable data class Recap(val month: String) : Route      // YYYY-MM
  @Serializable data object Notifications : Route
  @Serializable data object Record : Route
  @Serializable data object RecordedSongs : Route
  @Serializable data object Profile : Route
  @Serializable data object Settings : Route
}
data class Entry(val id: Long, val route: Route)               // id keys saved UI state
```

`Navigator` holds:
- **(a) the screen back stack**: `List<Entry>`, always starting with `Home`. It is saved (see 5.4).
- **(b) the overlay stack**: `List<Overlay>` for the full player, queue, sheets (add to playlist, add songs, why this song, sleep timer, share, recording details), dialogs (confirm, name, image crop) and the in-app "toast" is *not* an overlay (it never takes Back). Overlays are transient and are not saved.
- **(c) back guards**: a small stack of named guards that screens register through the Navigator (never through their own back handler). Used by Record (Back while recording = stop and keep, F-090), Onboarding steps, the Auth code step and the Hobby Review "discard edits?" confirm.

Top-level app gates are outside the stack: `Splash → (OfflineOnly | Waking | Down | SignedOut(Auth) | Onboarding | Ready)`. `AppRoot` draws the gate; only `Ready` draws the stack. Shared playlists (`Route.Shared`) also work signed out: in the `SignedOut` gate a shared deep link shows the read-only Shared screen above Auth, with Back returning to Auth.

### 5.2 One back handler, one action

`AppRoot` contains the **only** back handler in the app: one `PredictiveBackHandler` (it replaced the earlier plain `BackHandler`; the test allows exactly one of the two). There is no other `BackHandler`, `PredictiveBackHandler`, `OnBackPressedCallback` or `OnBackInvokedCallback` anywhere (a unit test greps the source tree for these names, §15). Sheets and dialogs are drawn by the app's own `OverlayHost` inside the same window, never as `android.app.Dialog` or `ModalBottomSheet` windows (those have their own back dispatchers).

`AndroidManifest.xml` sets `android:enableOnBackInvokedCallback="true"` on the application, so Android 13+ shows the predictive back animation. androidx `PredictiveBackHandler` registers through `OnBackPressedDispatcher`, which bridges to `OnBackAnimationCallback` on API 34+ (gesture progress), `OnBackInvokedCallback` on API 33 and `onBackPressed` on API 26-32. Gesture navigation and 3-button navigation both arrive as the same back event; a 3-button press or a key is a gesture with no progress that commits at once.

`BackPolicy.decide(state, nowMs): BackAction` is a pure function:

| # | Condition (checked in this order) | Action | Example |
|---|---|---|---|
| 1 | An overlay is open | `CloseTopOverlay` (only the top one) | Queue open over full player → closes queue, player stays |
| 2 | A back guard is registered | `RunGuard(top)` (the guard decides: e.g. stop recording and keep it, previous onboarding step) | Recording → stops and keeps the take |
| 3 | Stack size > 1 | `Pop` | Home → Library → Playlist: Back → Library |
| 4 | Stack is `[Home]`, no exit armed or the armed time is more than 2000 ms ago | `ArmExit` (toast "Press back again to exit", remember `nowMs`) | First Back on Home |
| 5 | Stack is `[Home]` and the exit was armed less than 2000 ms ago | `MoveTaskToBack` (`activity.moveTaskToBack(true)`; music keeps playing) | Second Back within 2 s |

Gates use the same function: `SignedOut` with the code step open → guard (back to the email step); `SignedOut` at the first step, `Waking`, `Down`, `OfflineOnly`, and Onboarding step 1 behave like `[Home]` (rules 4-5). Exactly one action per back event. Nothing ever calls `finish()`, so the app is never destroyed by Back.

**Predictive back animation (in-app preview):** the root handler is one always-enabled `PredictiveBackHandler`, so the system never handles Back itself and the system back-to-home animation does not play, not even for rule 5 (handing that press to the system would make it finish the task's root activity instead of moving it to the back). When a gesture starts, the handler asks `Navigator.peekBack(nowMs)` (the same `BackPolicy` decision, without side effects) what Back would do, and only previews a real removal: for rule 3 the top screen follows the finger (scales toward 90 %, shifts with the swipe edge, rounds its corners); for rule 1 the top overlay does (a sheet slides down a little and narrows from the bottom, a dialog shrinks and fades, the full player drops and rounds its top). Guards (they may ask "Discard?"), the exit hint and the exit get no preview, so Home never animates a fake pop. Releasing commits: `Navigator.back(nowMs)` decides again and performs exactly one action, and the previewed layer keeps its transform while its normal exit transition (§5.6) plays; cancelling springs it back. `BackPolicy` stays the only place that decides what Back does; `BackPreviewState` (ui/BackPreview.kt) only animates, and screens read it in the graphics-layer phase, so a gesture never recomposes them. The exit window uses the monotonic `SystemClock.uptimeMillis()`. An overlay can register its own guard (`BackGuard` inside sheet or player content): while that overlay is on top, Back runs the guard instead of closing it. Back on a dialog runs the dialog's `onDismiss`, like Cancel and the scrim.

### 5.3 Tabs, pushes and duplicates

| Operation | Result |
|---|---|
| Tap the **Home** tab | Stack becomes `[Home]`; overlays close |
| Tap **Search / Record / For You / Library** tab | Stack becomes `[Home, Tab]`; overlays close |
| Tap the tab you are already on | If deeper than the tab root: pop to `[Home, Tab]` (or `[Home]`). If already at the root: scroll the screen to top |
| Open an inner screen | `push(route)` |
| `push(route)` where `route == top.route` | Nothing happens (no duplicate screens) |
| Open a route from a notification or deep link while the app runs | `navigateSingleTop(route)`: if the top is equal, nothing; otherwise stack becomes `[Home, route]` with overlays closed |
| A reminder's "Play now" while the app runs (trusted autoplay link) | `pushOrReturnTo(playlist)`: keeps the user's place. Already on top: only overlays close. Deeper in the stack: pops back to that entry (no duplicate). Otherwise pushed on top of the current stack. Back then returns to where the user was |
| Search typing | Updates `Search.query` of the top entry in place (`replaceTop`), so typing adds no entries (same as today, F-042) |

The tab bar highlights the tab whose root is `stack[1]` (or Home when the stack is `[Home]`). Inner screens reached from Home keep the Home tab highlighted.

### 5.4 Cold start versus warm resume

| Situation | What happens |
|---|---|
| **Warm resume** (app in background, Activity alive) | Nothing to restore; the same screen and player are there |
| **Activity recreated** (rotation, dark-mode change, process death while in background with `savedInstanceState != null`) | The back stack (list of `Entry` encoded with kotlinx.serialization into the `SavedStateRegistry` via `rememberSaveable` with a custom `Saver`) is restored, so the user sees the same screen. Overlays are not restored. Per-entry scroll positions are saved under the entry id |
| **Genuine launch** (`savedInstanceState == null`: launcher icon, after swipe-away, after reboot) | `MainActivity.onCreate` builds the initial stack **before** the first composition: `[Home]` normally. If the launching intent carries a deep link or a notification extra: `[Home, destination]`. If it is "Play now": `[Home, HobbyPlaylist(id, autoplay = true)]` and playback starts as soon as the playlist loads |
| **`onNewIntent`** (activity is `launchMode="singleTop"` and already running) | `navigator.navigateSingleTop(destination)`. "Play now" instead pushes the playlist on top of the current stack (or pops back to it when it is already in the stack) and autoplays, so the user's place is kept (§5.3). No second activity, no duplicate screen |

Auth survives every cold start (token in DataStore). Only navigation resets. The last route is **not** restored on cold start (fixes problem 4 and the "first Back swaps the screen for Home" bug). The player queue **is** restored (paused) so the mini player shows what was playing (§6.6).

The splash screen (`core-splashscreen`) stays up only until `SessionStore` has emitted once (DataStore read, usually under 50 ms), so the first frame is already the correct gate.

### 5.5 Deep links

Parsed by `DeepLinks.parse(uri: String): DeepLink?`, a pure function with unit tests. `HashLinks.toRoute(link: String)` maps the server's in-app links (F-097, F-040) to routes.

| Link | Route | Extra |
|---|---|---|
| `tunemate://hobby/{playlistId}` | `HobbyPlaylist(id)` | — |
| `tunemate://hobby/{playlistId}?play=1` | `HobbyPlaylist(id, autoplay = true)` | Starts playback with context `hobby:<hobbyId>` once loaded. Honoured only from the app's own reminder notification (its intent carries a per-install launch token); from a web page, another app or `adb`, the playlist opens without playing |
| `tunemate://mix/{key}` | `Mix(key)` | — |
| `tunemate://playlist/{id}` | `UserPlaylist(id)` | — |
| `tunemate://shared/{token}` | `Shared(token)` | Works signed out |
| `tunemate://notifications` | `Notifications` | — |
| `https://tunemate-web.pages.dev/#/shared/{token}` | `Shared(token)` | Intent filter `autoVerify="false"` |
| `https://tunemate-web.pages.dev/?playlist={id}` | `HobbyPlaylist(id)` | The old web-push cold-start link (problem 5) |
| Server link `#/` | `Home` | |
| `#/mix/reco:<k>`, `#/mix/daily:<kind>` | `Mix(...)` | |
| `#/hobby/<id>` | `HobbyPlaylist(id)` | numeric id required, else Home |
| `#/ai` | `ForYou` | sent by reminders when a hobby has no playlist |
| `#/insights`, `#/insights/<YYYY-MM>` | `Insights`, `Recap(month)` | |
| `#/profile` | `Profile` | |
| `#/playlist/<id>`, `#/playlist/<id>/add` | `UserPlaylist(id, openAddSongs)` | |
| `#/regional`, `#/regional/<IN-XX>`, `#/regional/<state or empty>/<lang>` | `Regional(state, language)` | empty state stays `""` |
| `#/search`, `#/search/<q>`, `#/browse`, `#/genre/<g>`, `#/mood/<m>/<label>`, `#/library`, `#/liked`, `#/downloads`, `#/notifications`, `#/record`, `#/recordings`, `#/input`, `#/review`, `#/shared/<t>` | matching route (`#/browse` → `Search("")`, `#/review` → `HobbyReview` only if a saved analysis exists, else `HobbyInput`) | |
| Anything unknown or malformed | `Home` | never crashes |

Notification taps use explicit `PendingIntent`s (`FLAG_IMMUTABLE | FLAG_UPDATE_CURRENT`) to `MainActivity` with `ACTION_VIEW` and one of the `tunemate://` URIs, so the same parser handles all of them.

**Honest limit on https links:** with `autoVerify="false"`, Android 12+ opens `tunemate-web.pages.dev` links in the browser by default. The user can turn on "Open supported links" for TuneMate in system settings. Verified App Links would need a new `assetlinks.json` with the release key fingerprint served from `frontend/public/.well-known/`, which is out of scope (the frontend is read-only in this rebuild; F-119).

### 5.6 Transitions

Forward push: new screen slides in from the end 1/6 of the width plus fade (300 ms); Back: the reverse. Tab switches: crossfade (200 ms), no slide. The direction comes from comparing the old and new stack sizes, so it is always right for Back. Details in `DESIGN_SYSTEM.md` §9.

---

## 6. Playback design

### 6.1 Service

- `PlaybackService : MediaSessionService`, declared with `android:foregroundServiceType="mediaPlayback"`, `exported="true"` with the `androidx.media3.session.MediaSessionService` intent filter. Permissions: `FOREGROUND_SERVICE`, `FOREGROUND_SERVICE_MEDIA_PLAYBACK`, `WAKE_LOCK`.
- It owns the only `ExoPlayer`:
  - `setAudioAttributes(AudioAttributes(USAGE_MEDIA, AUDIO_CONTENT_TYPE_MUSIC), handleAudioFocus = true)`: Media3 requests focus, pauses on a phone call or another app, ducks for navigation prompts and resumes after transient loss.
  - `setHandleAudioBecomingNoisy(true)`: unplugging headphones or a Bluetooth disconnect pauses.
  - `setWakeMode(C.WAKE_MODE_NETWORK)`: keeps CPU and Wi-Fi awake while streaming with the screen off.
  - OkHttp-backed `DataSource` (`OkHttpDataSource` is not in our dependency list, so `DefaultHttpDataSource` with a TuneMate User-Agent), plus `DefaultDataSource` for `file://` downloads.
- The `MediaSession` gets a session activity `PendingIntent` that opens `MainActivity` with `tunemate://player` handled as "open full player overlay". This link has no route: a warm tap keeps the back stack and only shows the player (closing overlays above an already open player); a cold start is `[Home]` plus the player.
- The service is exported (system UI, Bluetooth and Auto must connect), so only this app's own controller (package check in `onConnect`) gets the custom commands `tm.sleep`, `tm.clear`, `tm.restore`.
- The engine is created once in `onCreate` and released only in `onDestroy`. Screens never create or recreate it.
- `onTaskRemoved`: if not playing, stop the service; if playing, keep playing (the user swiped the app away but music should continue, like other music apps).
- Media3 handles the foreground transitions itself: it starts the foreground notification when playback begins from a controller in the foreground, and keeps it while playing. This removes the uncaught `ForegroundServiceStartNotAllowedException` path of today (problem 2).
- **Playback resumption:** `MediaSession.Callback.onPlaybackResumption` returns the persisted queue, so a Bluetooth "play" or the system media controls can resume after the process died. The manifest declares `androidx.media3.session.MediaButtonReceiver` (`MEDIA_BUTTON`), which routes those to the service. In a cold process the session is still loading, so the callback answers with a future completed after `session.awaitLoaded()`, `downloads.setOwner(user)` (saved songs play from their files) and the queue read on IO; `restoreQueue()` in `onCreate` does the same.

### 6.2 Notification and lock screen

The default Media3 media notification (`DefaultMediaNotificationProvider`) with its own channel ("Now playing", low importance, created by Media3). It shows artwork, title, artist, a real seek bar with position, previous / play-pause / next. Lock screen and Quick Settings media controls come from the same session. Separate play and pause commands (no "toggle" inversion bug).

### 6.3 UI connection

`PlayerConnection` (singleton) builds a `MediaController` from `SessionToken(context, ComponentName(context, PlaybackService::class.java))` once, at app start, and exposes:

```kotlin
data class PlayerUiState(
  val item: NowPlaying?,          // trackId, kind (track|recording), title, artist, coverUrl,
                                  // contextKey ("hobby:12", "mix:reco:x", "playlist:5"...),
                                  // downloadable, downloadReason, credit
  val isPlaying: Boolean, val isBuffering: Boolean,
  val positionMs: Long,           // ticks every 250 ms only while playing
  val durationMs: Long, val bufferedMs: Long,
  val shuffle: Boolean, val repeat: RepeatMode,   // OFF, ALL, ONE
  val queue: List<NowPlaying>, val index: Int,
  val sleep: SleepState?,         // minutes left or END_OF_TRACK
)
```

Commands: `playTracks(list, startIndex, context)`, `toggle()`, `play()`, `pause()`, `next()`, `previous()` (restart if > 3 s in, as today), `seekTo(ms)`, `setShuffle(on)`, `cycleRepeat()`, `moveQueueItem(from, to)`, `removeQueueItem(i)`, `addToQueue(track)`, `playNext(track)`, `setSleepTimer(minutes | EndOfTrack | Off)`, `clear()`.

Track metadata travels inside `MediaItem.mediaMetadata` and `MediaMetadata.extras` (track id, kind, context key, licence fields), so the service and every controller (including system UI) agree.

### 6.4 Queue, shuffle, repeat

The queue is ExoPlayer's playlist. Shuffle uses ExoPlayer's shuffle order; repeat maps to `REPEAT_MODE_OFF/ALL/ONE`. Reorder and remove use `moveMediaItem` and `removeMediaItem`, which never restart the current song. "Add to queue" appends; "Play next" inserts after the current index (F-077, now wired). A failed song is skipped (`ErrorSkipPolicy`); when the failure is a network error and the phone is offline, only downloaded items are tried and it stops at once when none is left ("You're offline. Only downloaded songs play."), instead of failing every streamed item for about 3 s each. Notification / lock-screen artwork loads through a `CacheBitmapLoader` with 4 s connect / 6 s read timeouts.

### 6.5 Sleep timer

Lives in the service (`SleepTimer`) and is driven by a custom `SessionCommand("tm.sleep")`. Minutes mode: a coroutine timer; the last 10 seconds fade the volume out, then pause and restore volume. End-of-track mode: pause at the next `onMediaItemTransition` (or `STATE_ENDED`). The remaining time is published in session extras so the UI and notification agree. Choices: 5, 15, 30, 45, 60 minutes, end of track, off (F-080).

### 6.6 Persistence across process death

`QueueStore` writes the queue (track JSON + index + position + shuffle + repeat + context) to `filesDir/player/queue-<owner>.json` on every track change, pause, and every 15 s while playing. On a cold start the queue is loaded into the player **paused**, so the mini player shows the last song and Play resumes where it stopped. Signed-out or other-owner queues are ignored. Fixes "a process kill loses playback" (problem 4). Recordings are never saved in (or restored from) this file: their audio links are signed for 12 hours, so a restored recording only produced a run of 403s; when the current item was a recording the next song takes its place at position 0 (`SavedQueue.withoutRecordings`, QA fix pass).

### 6.7 Listening events

`ListeningTracker` runs in the service scope (it lives as long as playback, not as long as a screen).
- It counts **real** listening seconds: it accumulates elapsed real time only while `isPlaying` is true, and a seek (`onPositionDiscontinuity` with reason `SEEK`) does not add the jumped span.
- One play ends on track change, end, stop, sign-out or sleep timer. Outcome rules as today (F-075): `complete` (reached the end), `skip` (< 30 s), `partial`, `stopped`. Plays under 1 s are dropped unless complete. Repeat-one loops count as separate plays.
- Event: `{client_id (UUID), track_id, started_at (ISO-8601 with offset), seconds, outcome, context (e.g. "hobby:12"), offline}` matching `POST /api/v1/me/listening-events` (research/01 "Listening events ingestion").
- `ListenQueue` persists pending events to `filesDir/listen/queue-<owner>.json` (max 500), uploads in batches of 100, one upload in flight, retries a failed batch unchanged. Flush triggers: every 60 s while playing, when the app goes to background (`ProcessLifecycleOwner` ON_STOP), on network regained (`ConnectivityManager` callback) and at app start.
- A reply with `reason: "personalisation_off"` pauses the tracker and drops this owner's queue (as today).
- Recordings (`kind == recording`) are never tracked and never sent to `/library/recent`.
- `POST /library/recent/{id}` is sent once per play, the first time that play reaches 1 s of real listening ("really started").

### 6.8 Offline files

`DownloadManager` saves allowed songs (`downloadable && audio_url`) to `filesDir/offline/<owner>/<trackId>.audio` plus `<trackId>.jpg` (cover) and an index file `index.json` (track fields from the F-083 whitelist, bytes, savedAt). Streaming download with OkHttp, progress in 2% steps, cancel, write to `.part` then rename (atomic), same content-type rule as today (`audio/*`, `application/octet-stream`, missing header = audio). "Download all" runs one at a time and stops on a disk-full error. App-private storage: no storage permission needed, removed on uninstall.

When `playTracks` builds `MediaItem`s, each track whose file exists gets a `file://` URI; others get `audio_url`. The decision is made when the item is built, so downloading or removing the current song never restarts it (F-086).

---

## 7. Notification design

### 7.1 Channels

| Channel id | Name | Importance | Used for |
|---|---|---|---|
| `hobby-reminders` | Hobby reminders | HIGH | Reminder alarms. The id is the same as the old app's channel, so a user's existing channel setting carries over the in-place upgrade |
| `updates` | Updates from TuneMate | DEFAULT | New in-app notifications (mixes ready, daily playlists, recap, playlist refreshed, account) |
| (Media3 default) | Now playing | LOW | The playback notification, created and managed by Media3 |

Small icon `ic_stat_tunemate` (monochrome), accent colour navy `#2F4463`.

### 7.2 Permission flow

- `POST_NOTIFICATIONS` (Android 13+) is **never requested at launch**. It is requested in context: when the user turns on reminders (For You "Turn on reminders" card, the first-run reminder prompt after confirming hobbies, or Settings > Reminders), or taps "Notify me" on the Notifications screen.
- A short in-app explainer sheet comes first ("Get a nudge when it's time for your hobby"), then the system dialog. If permanently denied, the toggle shows "Turned off in system settings" with an "Open settings" button (`ACTION_APP_NOTIFICATION_SETTINGS`).
- Below Android 13, `NotificationManagerCompat.areNotificationsEnabled()` is the status.
- One code path for the permission (fixes the "requested two ways" issue in problem 2).

### 7.3 Hobby reminders (exact alarms)

- **Source of truth:** `GET /api/v1/hobbies` (days, start time, `notifications_on`) plus `GET /api/v1/playlists` (playlist id and cover per hobby). `ReminderScheduler.sync()` runs after sign-in, after confirming or editing hobbies, after a reminders toggle, on app start, and from the boot receiver.
- **Times** are computed by the pure `ReminderMath` in the account's IANA timezone (`users.timezone` from `/auth/me`), not the device zone (fixes problem 10). Day codes are expanded like today: `DAILY`, `WEEKDAYS` (MON-FRI), `WEEKENDS`, single days.
- **Alarm ids** keep the old scheme `700000 + hobby.id * 10 + weekday` so ids are stable and easy to cancel.
- **Exactness:** declare `SCHEDULE_EXACT_ALARM` (not the Play-restricted `USE_EXACT_ALARM`). If `alarmManager.canScheduleExactAlarms()` → `setExactAndAllowWhileIdle(RTC_WAKEUP, …)`; else `setWindow(RTC_WAKEUP, at, 10 min, …)`. Settings shows "Exact reminder times" with a button to `ACTION_REQUEST_SCHEDULE_EXACT_ALARM` on Android 12+. Each alarm re-arms the next occurrence when it fires.
- **Server-like rules applied on the device** (best effort, because the server's tick only sends web push): quiet hours 23:30-06:00 in the account zone (the server default; it has no API to change it), a daily cap of 6 reminders, and a 2-hour cooldown after the user dismisses a reminder for the same hobby. These match F-028.
- **Re-scheduling:** `BootReceiver` handles `BOOT_COMPLETED`, `MY_PACKAGE_REPLACED`, `TIME_SET`, `TIMEZONE_CHANGED` (permission `RECEIVE_BOOT_COMPLETED`) and `SCHEDULE_EXACT_ALARM_PERMISSION_STATE_CHANGED` (API 31+, the grant upgrades windows to exact). A force-stop or a revoked exact-alarm grant cancels all alarms without any broadcast, so `AppContainer.start()` re-arms from the cache on every process start while signed in, then syncs hobbies from the server once per process. A force-stopped app cannot post a reminder in time (platform limit). To soften it, the scheduler records the time each hobby's alarm was armed for and the receiver records each firing; on the first start of a process, a reminder that was armed for a time in the last 60 minutes and never fired (outside quiet hours, reminders on) is offered on Home as a "Missed reminder" card with "Play now" (opens the hobby playlist and autoplays) and Close. It disappears an hour after its time. `ReminderReceiver` is `exported="false"`. Only a reminder that was actually posted counts toward the daily cap.
- **The notification:** title = hobby activity, body "Your mix is ready", large icon / BigPicture = cached cover (`filesDir/covers/<playlistId>.jpg`, downloaded at sync time so it works offline). Tap → `tunemate://hobby/{playlistId}`. Action "Play now" → `tunemate://hobby/{playlistId}?play=1`. A hobby with no playlist opens `ForYou`. `PendingIntent`s are `FLAG_IMMUTABLE`, request codes `id*2` and `id*2+1` (as today). The activity is `singleTop`, so a running app receives `onNewIntent`.
- **Feedback:** opening or "Play now" sends `POST /feedback/notification {hobby_id, response: "accepted"}` (only for the app's own notification intents, never for a relaunch from Recents); swiping the notification away (`setDeleteIntent`) starts the 2-hour local cooldown in the receiver and queues `dismissed` as a one-time WorkManager job (`FeedbackWorker`, network constraint), because a broadcast must not wait on a sleeping server. These go to the absolute API base, not a relative URL (compare problem 11).
- **Sign-out clears everything:** all alarms cancelled, reminder notifications removed, cached covers deleted (fixes problem 10).
- **Legacy cleanup (first run of 8.0):** the old app's alarms survive a package update. `LegacyCleanup` reads the old `SharedPreferences("tunemate")` key `reminders`, rebuilds each old `PendingIntent` (explicit component `com.tunemate.app.ReminderReceiver`, action `com.tunemate.app.REMINDER`, same request code) and cancels it, then deletes those preferences and the old `filesDir/covers/` files. Native SharedPreferences and `filesDir` survive the upgrade because the package and signing key are the same.

### 7.4 In-app notifications on the phone

- `UnreadWorker` is a WorkManager `PeriodicWorkRequest` every 15 minutes (the WorkManager minimum), constraint `NetworkType.CONNECTED`, enqueued with `KEEP` after sign-in, cancelled on sign-out.
- It calls `GET /me/notifications/unread`; when the count is above zero it fetches `GET /me/notifications`, and for each unread item whose id is not in the "already shown" set (stored in DataStore, capped at the last 200 ids) it posts a system notification on `updates`. Title and body come from the item. Tap → the item's `link` through `HashLinks.toRoute` → a `tunemate://` deep link. More than 3 new at once → one summary notification "N new from TuneMate" that opens Notifications.
- Items of kind `reminder` are skipped here because the alarm already showed them on this phone.
- Workers do not wake the Render server unnecessarily: the worker runs only if the app was used in the last 14 days, and a timeout or 5xx counts as "try next time" (no retries with backoff storms).
- In the app, the bell's unread badge refreshes on app foreground, every 60 s while in foreground, and after visiting Notifications (as today, F-098).

### 7.5 Limitation: no server push on Android

The backend's web push (VAPID, `pywebpush`) reaches browsers only. A native Android app needs Firebase Cloud Messaging to receive server push, and there is no Firebase project (inventory F-118). So on Android:
- reminders are scheduled **on the phone** (§7.3), and
- other updates arrive within about 15 minutes through the worker (§7.4), and Android may delay it further in Doze or on aggressive OEM battery savers.
This is stated in Settings ("Updates are checked about every 15 minutes").

---

## 8. Auth and persistence

### 8.1 Session

- `SessionStore` (DataStore Preferences, file `session.preferences_pb`): `token`, `userId` (JWT `sub`), cached `UserOut` JSON. Exposes `Flow<Session?>`.
- `ApiClient` adds `Authorization: Bearer <token>`. A 401 with `NOT_AUTHENTICATED`, `INVALID_TOKEN`, `TOKEN_EXPIRED` or `USER_NOT_FOUND` signs the user out with the message "Your session ended. Please sign in again." (JWTs last 7 days with no refresh, research/01 §3.)
- QA fix pass: the token is always read from DataStore (never from the session StateFlow, which lags a save by a dispatch). The 401 callback carries the token that request sent; `AuthRepository.endSession` ends the session only if that token is still the stored one, and a request that sent no token never ends a session. A late 401 for the previous account (or for a request sent before sign-in finished) used to wipe a fresh sign-in. The callback is launched in `appScope`, not awaited, because a sign-out hook's own request (the listening-events flush) can get the same 401 and awaiting `endSession` there re-entered its Mutex and hung sign-out. Body reads that fail after the headers arrived map to `ApiException` like any other network failure.
- Sign-in methods: password (`/auth/login`), sign-up with email code (`/auth/register/start` → `/verify`, resend after 30 s), passwordless code by email / SMS / call (`/auth/code/start` → `/code/verify`), shown according to `GET /auth/methods`.
- `android:allowBackup="false"` and `android:fullBackupContent="false"`: the token and downloads never go into Android backups (fixes the backup part of problem 8).

### 8.2 What survives, what resets

| Data | Where | Cold start | Sign-out | Uninstall |
|---|---|---|---|---|
| Session token, user | DataStore `session` | Kept | Cleared | Gone |
| App preferences (artwork mode, countdown, prompt flags) | DataStore `prefs` | Kept | Account-scoped flags cleared | Gone |
| Back stack | SavedStateRegistry | **Reset to Home** | Reset | Gone |
| Player queue | `filesDir/player/queue-<owner>.json` | Restored paused | Playback stopped, notification removed, file deleted | Gone |
| Pending listening events | `filesDir/listen/queue-<owner>.json` | Kept, flushed | One last flush attempt, then kept per owner (hidden from others) | Gone |
| Downloads | `filesDir/offline/<owner>/` | Kept | Kept but hidden (per owner, as today) | Gone |
| Recording draft | `filesDir/record/<owner>/draft/` | Kept | Kept but hidden (per owner) | Gone |
| Notification dedupe ids | DataStore `prefs` | Kept | Cleared | Gone |
| Reminder alarms | AlarmManager | Re-armed | Cancelled | Gone |
| Hobby analysis being reviewed | `filesDir/hobby/review.json` | Kept (fixes the `#/review` spinner) | Deleted | Gone |
| API read cache | memory | Gone | Gone | Gone |
| Last Home payloads (for instant first paint) | `cacheDir/home/*.json` | Kept | Deleted | Gone |

### 8.3 Migration from the Capacitor app (version 7)

- **Users sign in again once.** The old token lives in WebView localStorage under `https://tunemate-web.pages.dev`; it is not read. All server data (account, hobbies, playlists, likes, history, recordings, preferences) is intact in Neon Postgres, so after signing in everything is back.
- **Old offline downloads and unsaved recording drafts are not migrated.** They sit in the WebView's IndexedDB (LevelDB files inside `app_webview/`), which has no stable format to read from Kotlin. After signing in, a one-time card says: "Downloads from the previous version need to be downloaded again." Settings > Storage shows "Space used by the previous version: N MB" with a "Free up" button that deletes `app_webview/` (only when the user taps it, with a confirm).
- Old native alarms are cancelled by `LegacyCleanup` (§7.3).
- Pending old listening events in WebView storage are lost (at most a few minutes of plays).

---

## 9. Record pipeline

| Step | Implementation |
|---|---|
| Permission | `RECORD_AUDIO` requested when the user taps Record for the first time, with a rationale. Denied → `MIC_HELP` style messages (denied, no mic, busy, failed) |
| Capture | `AudioRecord`, PCM 16-bit, 48 kHz, mono. Source preference: `UNPROCESSED` (if `AudioManager.PROPERTY_SUPPORT_AUDIO_SOURCE_UNPROCESSED`), else `VOICE_RECOGNITION`, else `MIC`. Echo cancellation, noise suppression and AGC effects are not attached (and disabled if the device attaches them) |
| Phases | loading, idle, countdown (optional 3 s, remembered), recording ⇄ paused, processing, review, saving, saved, error (F-090) |
| Guards | Pauses TuneMate playback on start. Auto-pauses on app background (`ProcessLifecycleOwner` ON_STOP) and on audio focus loss / phone call (`AudioFocusRequest` with `AUDIOFOCUS_GAIN_TRANSIENT_EXCLUSIVE` listener). Max 10 minutes, then auto-stop. Back while recording = stop and keep (Navigator guard). Under 1 s is refused |
| Live view | Level meter and a scrolling waveform from RMS per 50 ms frame |
| Raw draft | PCM is streamed to `filesDir/record/<owner>/draft/raw.pcm` while recording, so a crash or kill keeps the take (F-093) |
| Clean | `Dsp.kt` is a line-by-line Kotlin port of `frontend/src/record/dsp.js` with the same algorithm and numbers: high-pass 50 Hz → spectral denoise (up to 12 dB) → EQ (≤ 3 dB) → silence trim (`musicBounds`) → 2:1 compression → −14 LUFS → −1.5 dBFS limiter, plus `maybeMono` (correlation ≥ 0.97) and `peaks` (160 / ≤400 values). Runs on `Dispatchers.Default` with a progress callback and a step list |
| Encode | Both the original and the cleaned audio are encoded as AAC-LC, 128 kbps, 48 kHz mono, in an MP4 container (`MediaCodec` + `MediaMuxer`), MIME `audio/mp4`. The backend accepts `audio/mp4` and checks the `ftyp` magic bytes (research/01 recordings table) |
| Review | Title field; compare player switching Cleaned / Original at the same moment (offset by the trim); clickable waveform; Re-record and Delete with confirm. Uses its own small `ExoPlayer` instance for preview (not the main service), and pauses main playback while previewing |
| Save | `POST /me/recordings` (metadata, preferred version, processing report, peaks) → `PUT /me/recordings/{id}/files/original` and `/cleaned` with a progress `RequestBody`. On failure the draft is kept and the user sees "Your last recording wasn't saved yet". On success the draft is deleted |
| Play saved | Recorded Songs plays the signed URL from `versions.*.url` through the main player as `kind = recording` (not tracked) |

---

## 10. API layer

- **Base URL:** `BuildConfig.API_BASE`, from the Gradle property `tunemate.apiBase` with the default `https://tunemate-oeko.onrender.com`. Paths add `/api/v1`. No URL is hard-coded in Kotlin source.
- **Backend unchanged.** Every endpoint in research/01 §1 is used as is; DTOs mirror `backend/app/schemas.py` with `@Serializable` classes, `ignoreUnknownKeys = true`, `explicitNulls = false`, so new server fields never break the app.
- **Typed calls** return `ApiResult<T>`: `Ok(value)` or `Err(error: ApiError)`.

| What happened | `ApiError` | User sees |
|---|---|---|
| JSON envelope `{"error":{"code","message","status"}}` | `Server(code, message, status)` | The server `message` (they are written for users), or a mapped friendly text for known codes |
| 401 session codes | `SessionEnded` | Signed out, Auth shows "Your session ended. Please sign in again." |
| 422 `VALIDATION_ERROR` | `Server` | Message next to the field when the field is known |
| 429 `TOO_SOON` | `Server` | "Please wait a few seconds and try again" with the resend countdown |
| No network (`UnknownHostException`, `ConnectException` with no active network) | `Offline` | Offline banner; offline mode if the session exists and downloads exist |
| Timeout, or 502/503/504 without the JSON envelope (Render waking) | `ServerWaking` | Goes through `ServerWaker` (below), then retries once if repeating is safe: reads (GET/HEAD), or a mutation the server provably never processed (never sent, or a bare 502-504 from the gateway). A mutation that timed out after being sent is not repeated (it may have been applied); `ServerWaking` goes to the caller. Any answer from the server itself marks it `Ready` (clears `Waking`/`Down`); a cancelled wake goes back to `Unknown` |
| Other non-JSON response | `Unexpected(status)` | "Something went wrong. Try again." |

- **Server wake handling (Render free tier sleeps, problem 9):** `ServerWaker` keeps a state `Unknown → Checking → Waking → Ready | Down`. Before the first API call after start (or after any `ServerWaking` error), it polls `GET /health`: `Checking`, switching to `Waking` after 1.5 s; per-poll timeout 70 s; 2.5 s between polls; give up after 150 s (`Down`). The same numbers as F-109. Every repository call awaits `waker.ready()`. While waking:
  - Signed out: the full "Waking up the server" screen (needed before auth).
  - Signed in: the app opens straight to Home, painted from the last cached payloads (§8.2) with skeletons for anything missing, and a slim banner "Waking up the server… this can take up to a minute". Downloads play immediately.
  - Down: a card "The server is not answering" with Try again and "Play your downloads".
- **Timeouts:** connect 15 s, read 30 s for normal calls; 70 s for `/health` polls; uploads use a write timeout of 120 s.
- **Read cache:** an in-memory cache for GETs (60 s), invalidated by mutations in the same area (like F-113), so Back to a list is instant.
- **Images:** Coil 3 with the same OkHttp client, a 64 MB disk cache, and the generated-artwork fallback for missing covers (F-041).

---

## 11. How this fixes each structural problem (inventory §3)

| # | Problem today | Fix in 8.0 |
|---|---|---|
| 1 | The app is a remote website in a WebView; offline shows `offline.html`; the native bridge is exposed to any page; no version handshake | The whole UI is compiled into the APK. It opens fully offline (Downloads + player). There is no WebView and no JS bridge, so nothing is exposed. The app and its own code are one version; only the HTTP API is shared, and it is tolerant of extra fields |
| 2 | Web `<audio>` is the real engine and native only mirrors it; no seek bar; toggle inversion; uncaught foreground-service exception; process killed when paused; notification left after sign-out; no audio focus; two media sessions; permission asked two ways | One `ExoPlayer` inside `MediaSessionService` is the engine. The Media3 notification has a real seek bar and separate play/pause. Media3 manages foreground state. Audio focus and noisy handling are on. One `MediaSession`. Sign-out calls `clear()` and stops the service. One permission code path |
| 3 | Back is hash history + dismiss stack + scrim/button-text heuristics; not mounted on Auth/Waking; some popups ignore Back | One root `BackHandler` calling the pure `BackPolicy` (§5.2). Every overlay is in the Navigator's overlay stack, so every popup closes on Back. Gates (Auth, Waking, Down, Offline) use the same policy. Unit tested |
| 4 | Last-route restore instead of state restore; first Back goes Home; queue lost on kill; `#/review` spinner after reload | Real saved state for recreation; genuine launches open Home (§5.4). The queue is persisted and restored paused (§6.6). The hobby analysis under review is saved to a file (§8.2) |
| 5 | `?playlist=` cold-start link is never read; "Play" never autoplays | `DeepLinks` parses `?playlist=` and `tunemate://hobby/{id}?play=1`; the initial stack is built before first composition and "Play now" autoplays (§5.4-5.5) |
| 6 | Native reminder taps are handled only after `api.me()` and the Workspace mount | The intent is turned into a route in `onCreate`/`onNewIntent` before any network call. The screen shows at once with a skeleton while its data loads |
| 7 | Navigation state in sessionStorage and memory; dead `tm-last-idx`; SW token only in memory | Navigation state is in the Activity's saved state; nothing in sessionStorage-like stores; no service worker in the app |
| 8 | All data bound to the WebView origin; `allowBackup=true` | Native app-private storage that does not depend on any origin. `allowBackup=false`. One-time sign-in and re-download, documented (§8.3) |
| 9 | Cold start waits on a sleeping server for up to 150 s | The app opens instantly from local data; signed-in users see Home from cache and can play downloads while `ServerWaker` waits in the background (§10). The keepalive Worker still pings `/health` every minute, so most opens find the server awake |
| 10 | Native reminders skip quiet hours, cap and cooldown; use device timezone; not cleared on sign-out; only re-scheduled while the app is open; `USE_EXACT_ALARM` policy risk | Account timezone, quiet hours, daily cap 6 and 2-hour dismissal cooldown applied on the device; acceptance and dismissal feedback sent; cleared on sign-out; re-armed on boot, update, time and timezone change, and after each firing; `SCHEDULE_EXACT_ALARM` with a windowed fallback instead of `USE_EXACT_ALARM` (§7.3) |
| 11 | Service-worker feedback posts to a relative URL (probably the wrong host); push handler has no null guard | The Android app has no service worker and sends notification feedback to the absolute `API_BASE`. The web bug itself is in `frontend/public/sw.js`, which this rebuild does not modify; it is listed as a follow-up for the web app |
| 12 | Stale leftovers (TWA `assetlinks.json`, `_headers` comment, unused FileProvider, `custom_url_scheme` without filter, keepalive comments, two theme colours, outdated architecture doc) | The new app starts clean: no FileProvider, a real `tunemate://` intent filter, one theme colour set (`DESIGN_SYSTEM.md`). The `mobile/` shell is retired. The web and keepalive leftovers are outside the Android app and are listed as follow-ups (frontend and keepalive are read-only here) |

---

## 12. Web version policy

- `frontend/` stays deployed on Cloudflare Pages for browser users, PWA installs and shared-playlist links. It keeps web push (VAPID), its service worker and its hash routes. No changes are made to it in this rebuild.
- The Android app is the only supported way to use TuneMate on Android from 8.0. `mobile/` (Capacitor) is retired: left in the repository as legacy, not deleted, not built.
- **Share links:** the app shares `https://tunemate-web.pages.dev/#/shared/{token}` so anyone can open them in a browser. The app also declares an intent filter for that URL (unverified, §5.5).
- New features land in the Android app first. The web app gets bug fixes only, unless the user asks otherwise.
- Follow-ups for the web app (not done here): fix the relative feedback URL and the push null guard in `sw.js` (problem 11), remove or rewrite the stale `assetlinks.json` (F-119), unify `theme-color`.

---

## 13. Screens and decisions from inventory §4.3 and §9

| Question | Decision |
|---|---|
| Theme | Light cream/navy app theme from the main colour reference; dark immersive full player (`DESIGN_SYSTEM.md`) |
| Explore | Not brought back. Browse stays inside Search (empty query) |
| Albums | **Not built.** The catalogue has no album data and search returns no album group |
| Artists | New Artist screen: songs whose artist matches, from `GET /catalogue/tracks?q=<artist>` filtered client-side to exact artist matches (case-insensitive) |
| Recently Played | New screen backed by `GET /library/recent?limit=50` |
| Queue | An overlay over the full player (not a route) |
| Settings | New screen split out of Profile: timezone, phone, reminders, privacy/personalisation, clear history, reset recommendations, player artwork mode, storage, sign out |
| Onboarding steps | 3 client steps (About you, Your music, When you listen), as `Onboarding.jsx`; `onboarding_step` is saved as 0-3 and the last step sends `complete: true` (the server accepts 0-4) |
| Unwired features | "Play next"/"Add to queue" wired (§6.4). Hobby-track feedback (F-027): like/dislike/skip/complete on hobby playlists send `POST /feedback/track` with `hobby_id`. Regional search wired into the Regional screen search field. Legacy `/search` and `/tracks/{id}/stream` stay unused |
| Attribution | Licence credit line under the title in the full player ("info" button opens credit, licence and attribution links) |
| Cold start | Always Home (plus deep-link destination); queue restored paused |

---

## 14. Permissions (manifest)

`INTERNET`, `ACCESS_NETWORK_STATE`, `WAKE_LOCK`, `FOREGROUND_SERVICE`, `FOREGROUND_SERVICE_MEDIA_PLAYBACK`, `POST_NOTIFICATIONS`, `SCHEDULE_EXACT_ALARM`, `RECEIVE_BOOT_COMPLETED`, `RECORD_AUDIO`. Not declared: `USE_EXACT_ALARM`, `MODIFY_AUDIO_SETTINGS` (not needed for `AudioRecord`), storage permissions.

Activity: `MainActivity`, `exported="true"`, `launchMode="singleTop"`, `windowSoftInputMode="adjustResize"`, edge-to-edge, portrait and landscape allowed (Compose handles both), intent filters: LAUNCHER, `tunemate://` (hosts hobby, mix, playlist, shared, notifications, player), and `https://tunemate-web.pages.dev` (`autoVerify="false"`).

---

## 15. Testing strategy

### 15.1 JVM unit tests (`./gradlew testDebugUnitTest`, no emulator)

| Target | What is checked |
|---|---|
| `BackPolicy` | Every row of §5.2: overlay first, guards, pop, arm exit, exit within 2000 ms, re-arm after 2000 ms, exactly one action, gates |
| `Navigator` | Tab rules (§5.3), no duplicate push, `navigateSingleTop`, search `replaceTop`, saved-state round-trip of the stack |
| `DeepLinks` and `HashLinks` | Every row of §5.5, malformed input → Home, `#/regional//hi`, numeric hobby id |
| Single back handler | A test scans `src/main` for `BackHandler(`, `PredictiveBackHandler(`, `OnBackPressedCallback`, `OnBackInvokedCallback`, `addCallback(`, `android.app.Dialog`, `ModalBottomSheet`; it fails if any appear outside `AppScaffold.kt`, or if `AppScaffold.kt` has anything other than exactly one `BackHandler` or `PredictiveBackHandler` |
| `ApiClient` | With MockWebServer: error envelope parsing, 401 → session ended, non-JSON 503 → `ServerWaking`, auth header, unknown fields ignored |
| `ServerWaker` | With `kotlinx-coroutines-test` virtual time: 1.5 s waking switch, 2.5 s gaps, 150 s give-up, recovery |
| `ListeningTracker` / `ListenQueue` | Outcomes (complete, skip < 30 s, partial, stopped), < 1 s dropped, seeks not counted, repeat-one, batching 100, cap 500, retry unchanged, `personalisation_off`, recordings skipped |
| `ReminderMath` | Day expansion, next trigger in the account zone across DST and midnight, id scheme, quiet hours, cap, cooldown |
| `Dsp` | Port parity: the same inputs and expected values as `frontend/src/record/dsp.test.js` (15 cases: biquad coefficients, loudness, limiter ceiling, trim bounds, mono fold, peaks) |
| Notification dedupe, offline index, queue store | JSON round-trips, owner isolation |
| Formatting | Durations, relative times ("Just now", "N min ago"), greeting by hour |

### 15.2 Emulator scripts (`tunemate-android/tools/*.ps1`, run against an API 26, 30, 34 and 36 emulator)

| Script | Steps | Pass condition |
|---|---|---|
| `back-matrix.ps1` | Open Library → playlist → full player → queue; send `adb shell input keyevent KEYCODE_BACK` repeatedly; repeat with gesture nav enabled (`cmd overlay enable com.android.internal.systemui.navbar.gestural`) and edge swipes (`input swipe 0 1200 400 1200`) | Each Back closes exactly one layer; on Home the first Back shows the toast, the second sends the task to back (`dumpsys activity` shows it stopped, not destroyed) |
| `cold-start.ps1` | `am force-stop`, `am start -W -n com.tunemate.app/.MainActivity` ×5 | Home is shown; `TotalTime` reported; target under 800 ms on the emulator. Measure on the `benchmark` build type (`com.tunemate.app.bench`: R8 + resource shrinking, not debuggable, profileable from the shell, debug-signed, cleartext only to 10.0.2.2 through its own network security config, never shipped), not on the debuggable debug build. `src/main/baseline-prof.txt` (startup, Home, lists, player) is installed by `androidx.profileinstaller`. A release build refuses a non-https API base |
| `process-death.ps1` | Navigate deep, press Home, `am kill com.tunemate.app`, relaunch from recents | The same screen comes back (saved state) |
| `deep-links.ps1` | `am start -a android.intent.action.VIEW -d "tunemate://hobby/<id>?play=1"` cold and warm; the https share URL; `?playlist=` | Correct screen, stack `[Home, X]`, no duplicate on a second identical intent. `play=1` from `adb` opens the playlist without autoplay (untrusted); autoplay is checked through the reminder's "Play now" |
| `notifications.ps1` | Grant permission (`pm grant … POST_NOTIFICATIONS`), schedule a reminder 1 minute ahead through a debug-only broadcast, `dumpsys deviceidle force-idle`, wait | Notification posted (`dumpsys notification --noredact`), tap and "Play now" route correctly; after `adb reboot` the alarm is re-armed (`dumpsys alarm`) |
| `background-playback.ps1` | Start playback, `input keyevent KEYCODE_HOME`, lock (`KEYCODE_POWER`), wait 2 minutes; `cmd media_session dispatch pause/play/next` | `dumpsys media_session` shows state PLAYING and an advancing position; media-key commands work |
| `signout.ps1` | Play, schedule reminders, sign out | No media notification, no alarms in `dumpsys alarm` for the package |

### 15.3 Needs a physical device

Bluetooth headset controls and disconnect (noisy), wired headphones unplug, real microphone quality and the `UNPROCESSED` source, phone-call audio focus, exact alarms over many hours in real Doze, OEM battery savers (Xiaomi, Samsung, Oppo) killing the worker or service, predictive back animation feel on Android 14-16, real cold-start timing on a mid-range phone, installing 8.0 over the signed version 7.

---

## 16. Build and release

- Project: `tunemate-android/` (Gradle Kotlin DSL: `settings.gradle.kts`, `build.gradle.kts`, `app/build.gradle.kts`, `gradle/libs.versions.toml`). Wrapper files copied from `mobile/android`.
- `versionCode = 8`, `versionName = "8.0"`, `applicationId = "com.tunemate.app"`.
- **Signing** reuses the existing mechanism (mobile/android/app/build.gradle lines 1-49), written in Kotlin DSL: at build time, read the properties file named by the environment variable `TUNEMATE_SIGNING`, or `~/TuneMate-signing/keystore.properties`, **only if it exists**, and use `storeFile`, `storePassword`, `keyAlias`, `keyPassword` from it. Without it, the release build is unsigned. No secret is in the repository, and nobody reads the file except Gradle at build time.
- Release build: R8 minify and resource shrinking on (all libraries ship their consumer rules; kotlinx.serialization needs none for `@Serializable` classes). The Gradle property `tunemate.minify=false` turns it off if a release-only problem appears.
- **Output:** a final step copies the APK to `%USERPROFILE%\Downloads\TuneMate.apk`, overwriting it (one file, no versioned names). If signing is configured it copies the signed release APK, which installs over version 7 and keeps the user's app slot. If not, it copies the debug APK and prints a warning: a debug-signed APK cannot install over the release-signed version 7 without uninstalling it first.
- Commands: `gradlew.bat testDebugUnitTest assembleRelease` then the copy task (`gradlew.bat copyApkToDownloads`).
