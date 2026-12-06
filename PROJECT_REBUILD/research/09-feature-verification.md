# TuneMate Android: verification against FEATURE_INVENTORY.md (F-001 to F-137)

I checked every feature by reading the Kotlin code, not the reports. No code was changed.

Unless a path says otherwise, it is relative to `C:/Users/sohan/OneDrive/Documents/Projects/Project Tune/tunemate-android/app/src/main/java/com/tunemate/app/`.

**Result:** 102 IMPLEMENTED, 15 PARTIAL, 0 MISSING, 20 N/A-ON-ANDROID (web-only, or server-only with the backend reused unchanged).

## Cross-cutting checks

- **Mock or fake data: none in the app code.**
  - I searched for mock, fake, lorem, sample, dummy, placeholder, TODO, FIXME and stub. The only hits are DSP "sample rate" variables, a code comment, and an unused `PlaceholderScreen` in `ui/components/States.kt:199`.
  - MockWebServer appears only in `app/src/test` (ApiClientTest, DownloadStoreTest).
  - No track list is written into the code. The static lists are the browse moods and activities (`ui/screens/search/BrowseCommon.kt:91,104`, the same as web Browse.jsx), the example sentences in HobbyInput, and the timezone choices. None of them is track data.
- **Dev URLs: none hard-coded.**
  - The API base comes from `BuildConfig.API_BASE` (`app/build.gradle.kts:24,38`, `gradle.properties` = `https://tunemate-oeko.onrender.com`).
  - `WEB_BASE` is `https://tunemate-web.pages.dev`.
  - There is no localhost, 10.0.2.2 or LAN address anywhere. `res/xml/network_security_config.xml` allows HTTPS only.
- **Every screen in SCREEN_CONTRACT can be reached.**
  - All 27 routes in `ui/ScreenRegistry.kt:41-70` have a caller.
  - `Shared` opens only from a deep link (`navigation/DeepLinks.kt:74,164`), which is correct for a public link.
  - Auth and Onboarding are gates. Settings opens from Profile and other screens; Artist from Search, Insights and the full player; RecordReview from Record; Recent from Home, Profile and Library.
  - Every overlay opens from somewhere, except `Overlay.WhySong`, which nothing opens. MixScreen shows the same content through `Overlay.Sheet` + `WhySongContent` (`ui/screens/mix/MixScreen.kt:193`), so the feature works, but `WhySongSheet` is a dead path.
- **Api.kt usage:** every function a feature needs is called somewhere. These have no caller, each for a reason:
  - `health()`: ServerWake calls /health with its own client (`AppContainer.kt:60`).
  - `register()`: one-step sign-up, no UI caller on the web either.
  - `setPushSubscription()` and `vapidPublicKey()`: web push only.
  - `internalTick()`: server secret, not for the app.
  - `trackStreamLocation()` and `legacySearch()`: legacy, and F-067 says never stream through `/tracks/{id}/stream`.
  - `downloadRecordingAudio()`: not needed.

## Feature table

| ID | Feature | Status | Evidence (file:line) / note |
|---|---|---|---|
| F-001 | Sign-up with email code | IMPLEMENTED | core/auth/AuthRepository.kt:53-69; ui/screens/auth/AuthScreen.kt:205-301 (start/verify/resend, "A new code is on its way.") |
| F-002 | Sign-in methods discovery | IMPLEMENTED | AuthScreen.kt:152-159,624-626 (code option only if emailCode/phoneCode); ui/screens/profile/ProfileScreen.kt:274 (phone row only if phoneCode) |
| F-003 | Password login | IMPLEMENTED | AuthRepository.kt:46; AuthScreen.kt:260 (waking note while the server starts) |
| F-004 | Passwordless code sign-in (email/sms/call) | IMPLEMENTED | AuthRepository.kt:72-76; AuthScreen.kt:219-345, 700-713 ("Email me a code", "Text me", "Call me") |
| F-005 | Auth screen interactions | IMPLEMENTED | AuthScreen.kt:552 (segmented pill), 601 (show/hide password), 745-777 (6 boxes, auto-submit with `tried` guard, wrong code clears, countdown); AuthVisuals.kt:28,37 (digits only, SmsOtpCode autofill), 108-180 (orbs, rotating word); AuthScreen.kt:455-471 (shake) |
| F-006 | Session token and current user | IMPLEMENTED | core/auth/SessionStore.kt:65-105 (DataStore token); AppContainer.kt:65-71 (Bearer via tokenProvider); MainViewModel.kt:86 (refreshMeOnce) |
| F-007 | Session-ended handling and sign-out | IMPLEMENTED | AuthRepository.kt:116-121; AppContainer.kt:152-166 (flushes listens, clears player, reminders, workers, notifications, account prefs); AuthScreen.kt:148,263 (reason shown). Fixes both web gaps |
| F-008 | Phone number on the account | IMPLEMENTED | ui/screens/profile/ProfileParts.kt:224,235,264; AuthRepository.kt:97-102 |
| F-009 | Profile edit (name, timezone) | IMPLEMENTED | ProfileScreen.kt:356,429 (name); ui/screens/settings/SettingsScreen.kt:249-279 (timezone sheet, then reminders re-synced) |
| F-010 | Profile picture | IMPLEMENTED | ProfileScreen.kt:181-222 (PickVisualMedia, crop, set/remove); ui/screens/profile/AvatarCrop.kt:76,128-169 (256 px, pinch/slider zoom) |
| F-011 | Reference lists | IMPLEMENTED | core/data/Repositories.kt:191 (`api.reference()`, cached) |
| F-012 | First-run onboarding | IMPLEMENTED | ui/screens/onboarding/OnboardingScreen.kt:76-200 (4 pages matching server steps, resume at saved step, Skip / "Skip for now", BackGuard to previous page :120, name saved first :160-164), :441-486 ("You're all set", under-18 note) |
| F-013 | Music preferences editing (Profile) | IMPLEMENTED | ProfileScreen.kt:285,503-531 (Edit per row); ProfileParts.kt:163 (`updatePreferencesRaw`) |
| F-014 | Personalisation switch and under-18 lock | IMPLEMENTED | SettingsScreen.kt:410-440 (locked for minors, with explanation); playback/ListenQueue.kt:58-62 (`personalisation_off` pauses and drops the queue) |
| F-015 | Clear listening history | IMPLEMENTED | SettingsScreen.kt:446-462 (Confirm, then `clearListeningHistory` and cache clear) |
| F-016 | Reset recommendations | IMPLEMENTED | SettingsScreen.kt:465-482 (not styled as dangerous, as on the web) |
| F-017 | Remove profile details | IMPLEMENTED | SettingsScreen.kt:485-498 (`PrefsDraft.clearedPatch()`) |
| F-018 | Describe your routine | IMPLEMENTED | ui/screens/hobby/HobbyInputScreen.kt:78 (5000 limit), 84 (EXAMPLES), 152-165 (no-hobby / timeout / offline messages, text kept) |
| F-019 | NLP pipeline | N/A-ON-ANDROID | Server only. The client calls `api.analyzeHobbies` (core/data/Repositories.kt:95) |
| F-020 | Review extracted hobbies | IMPLEMENTED | ui/screens/hobby/HobbyReviewScreen.kt:98-113 (changed fields compared per card; empty days become DAILY), 140-143 (survives process death via the saved review file), 175 (BackGuard), 237-355 (corrections, unresolved sentences, processing time). Both web bugs fixed |
| F-021 | Confirm hobbies and generate playlists | IMPLEMENTED | HobbyReviewScreen.kt:177-205; Repositories.kt:98 |
| F-022 | Hobby recommender | N/A-ON-ANDROID | Server only |
| F-023 | Hobby management | IMPLEMENTED | Repositories.kt:92-108 (list, patch, delete, then reminder sync); ui/screens/hobby/HobbyEditSheet.kt |
| F-024 | AI Recommendations (For You) | IMPLEMENTED | ui/screens/foryou/ForYouScreen.kt:245-279 (empty state, "Regenerate all", "Add more"); ForYouViewModel.kt:104 |
| F-025 | Hobby playlist screen | IMPLEMENTED | ui/screens/hobby/HobbyPlaylistScreen.kt:165 (4.5 h display order), 193-205 (refresh picks), 287-304 (delete with confirm), 428 ("From your own words"), 438 (empty state), 519 (first real cover) |
| F-026 | Delete hobby by drag-to-bin | IMPLEMENTED | ForYouScreen.kt:153-345 (long press, drag to bin, haptics, scrolling locked while dragging). Adds a confirmation, which the inventory leaves to Stage 2 |
| F-027 | Track feedback and target drift | IMPLEMENTED | playback/PlaybackService.kt:214-225 (skip within 15 s, complete); Repositories.kt:61-63 (like). Web had no caller; Android wires it |
| F-028 | Reminder scheduler tick (web push sender) | N/A-ON-ANDROID | Server cron. The in-app `reminder` notifications it writes are read by the Notifications screen. Android fires its own local alarms (F-031) |
| F-029 | Web Push subscription and VAPID key | N/A-ON-ANDROID | Browser Push API and service worker. Replaced by local alarms (notifications/ReminderScheduler.kt) plus UpdatesWorker polling (notifications/UpdatesWorker.kt:33-52). No FCM project exists |
| F-030 | Service-worker push click and feedback | N/A-ON-ANDROID | Replacement: MainActivity.kt:77-84 ("accepted" on open); notifications/ReminderReceiver.kt:91-96 plus FeedbackWorker ("dismissed"); deep links in DeepLinks.kt |
| F-031 | Native hobby reminders (Android alarms) | PARTIAL | ReminderScheduler.kt:31-100 (account timezone, exact when allowed :90-91); ReminderMath.kt:19-25,63 (id scheme), 73-83 (local suppression); AndroidManifest.xml:88-98 (boot, package update, time and timezone changes); cleared on sign-out (AppContainer.kt:158). **Gap:** no BigPicture cover. `EXTRA_COVER` is put on the intent (ReminderScheduler.kt:84) but `ReminderReceiver.post` (:77-108) never reads it, and no cover is cached offline |
| F-032 | Reminder open / "Play now" | IMPLEMENTED | ReminderReceiver.kt:80-100 (request codes id*2 and id*2+1, trusted launch token); HobbyPlaylistScreen.kt:168-171 (pendingAutoplay, then playTracks) |
| F-033 | Reminder status, enable, disable | IMPLEMENTED | SettingsScreen.kt:214-228, 337-380 (device switch, permission states, exact-alarm row) |
| F-034 | First-run reminder prompt | PARTIAL | No prompt at load. The permission is asked in context instead (HobbyReviewScreen.kt:212; HomeParts.kt:266) plus a card on the Notifications screen (NotificationsScreen.kt:327, using `notifyLaterAt`). The one-time "Get hobby reminders?" prompt after onboarding is missing |
| F-035 | Home "Turn on reminders" card | IMPLEMENTED | ui/screens/home/HomeParts.kt:195-266 (stays hidden once closed; also asks for exact alarms) |
| F-036 | Reminders section with per-hobby switches | IMPLEMENTED | SettingsScreen.kt:232-241, 392, 680-702 |
| F-037 | Home dashboard | IMPLEMENTED | ui/screens/home/HomeScreen.kt:218-470 (all 14 sections, each only when it has content); HomeViewModel.kt (recommendations, daily, insights 7d, regional for-you, recent-items with fallback, fresh catalogue) |
| F-038 | Greeting and rotating lines | IMPLEMENTED | ui/screens/home/DisplayOrder.kt:125-182 (5/12/17/21 boundaries, seeded per window). Nit: `core/data/Format.kt:58-63` is a dead duplicate with a wrong boundary (21 = evening) |
| F-039 | 4.5-hour display shuffle | IMPLEMENTED | DisplayOrder.kt:14-31, used in HomeScreen.kt:163-167, MixScreen.kt:135, MoodScreen.kt:73, RegionalScreen.kt:237, SearchScreen.kt:215, HobbyPlaylistScreen.kt:165 (not applied to liked, playlists, search, recent or downloads). Ported three times (see SCREEN_CONTRACT §8) |
| F-040 | Jump back in | IMPLEMENTED | HomeScreen.kt:299-316 (songs play with "recent"; collections open the server link through HashLinks) |
| F-041 | Generated artwork and fallback | IMPLEMENTED | ui/components/Artwork.kt:32-48 |
| F-042 | Search bar with live results | IMPLEMENTED | ui/screens/search/SearchScreen.kt:115 (260 ms), 249-288 (`replaceTop`, adds no history) |
| F-043 | Search results | IMPLEMENTED | SearchScreen.kt:120-176 (sort, playable filter, paged catalogue, artists/genres/playlists for 2+ characters), 570 (load more), 588-663 |
| F-044 | Browse | IMPLEMENTED | SearchScreen.kt:188-221, 370-502 (languages with zxx last, 20 per language, "See all" to Regional("",lang), genres); BrowseCommon.kt:91,104 (moods, activities) |
| F-045 | Genre page | IMPLEMENTED | ui/screens/genre/GenreScreen.kt:82,102,162 |
| F-046 | Mood and activity view | IMPLEMENTED | ui/screens/mood/MoodScreen.kt:71-73 |
| F-047 | Catalogue browse and genres API | IMPLEMENTED | core/net/Api.kt:131-149, called from Search, Genre, Artist and Home |
| F-048 | Grouped search API | IMPLEMENTED | Api.kt:156; SearchScreen.kt:176 |
| F-049 | Legacy search and stream redirect | N/A-ON-ANDROID | Wrappers exist (Api.kt:110-114). No UI caller by design, as on the web; the player streams `audio_url` directly |
| F-050 | Regional catalogue loader | N/A-ON-ANDROID | Server boot only |
| F-051 | Regional overview, tracks, search API | IMPLEMENTED | Api.kt:288-312; RegionalScreen.kt:158-233 (also uses `regionalSearch` :212) |
| F-052 | Regional for-you on Home | IMPLEMENTED | HomeScreen.kt:385-398 ("Show all" goes to the region only for `region:` keys) |
| F-053 | Regional screen | IMPLEMENTED | ui/screens/regional/RegionalScreen.kt:116-121 (250 ms debounce, no credits section), 286 (zxx last), 317 (empty state redirects to India via `replaceTop`), 328 (load more), 508-519 (Play, Shuffle, Download all) |
| F-054 | "Made Just For You" engine | IMPLEMENTED | Server engine; client consumes `api.recommendations` (HomeViewModel.kt:81, ForYouViewModel.kt:68, MixScreen.kt:128) |
| F-055 | Daily playlists engine | IMPLEMENTED | Server engine; client consumes `api.daily` (same places) |
| F-056 | Mix cards and Mix screen | IMPLEMENTED | HomeParts.kt:317; MixScreen.kt:112-222 ("This mix isn't here today" / "Back to Home"; context `mix:<bare key>`) |
| F-057 | Why this song / Not for me / More like this | PARTIAL | MixScreen.kt:172-193; ui/sheets/WhySongSheet.kt:59-106 (factor bars, undo). **Gap:** "Not for me" hides the song only on the open Mix screen (`hidden` list, MixScreen.kt:123). Home and For You rails keep showing it until they reload. The web removes it from every mix at once |
| F-058 | Library screen | IMPLEMENTED | ui/screens/library/LibraryScreen.kt:104-334 |
| F-059 | Liked songs | IMPLEMENTED | Repositories.kt:55-73 (optimistic with rollback); ui/screens/liked/LikedScreen.kt:74,137,156 |
| F-060 | Hand-made playlists | IMPLEMENTED | LibraryScreen.kt:160 (create, then openAddSongs), 206; ui/screens/playlist/UserPlaylistScreen.kt:217-223 |
| F-061 | Playlist editing | PARTIAL | UserPlaylistScreen.kt:182, 207-210, 340-346 (name, description, "Use song artwork"); ui/screens/playlist/CoverImage.kt:18-31 (same JPEG quality rule). **Gap:** the cover is centre-cropped automatically. There is no pan/zoom crop step |
| F-062 | Add songs (sheet and add-to-playlist) | IMPLEMENTED | ui/screens/playlist/AddSongsSheet.kt:71-225; ui/sheets/AddToPlaylistSheet.kt:73-174 (Back closes it, since it is an overlay) |
| F-063 | Remove and reorder tracks | IMPLEMENTED | UserPlaylistScreen.kt:265-303 (optimistic with rollback, `followReorder`), 324, 366-380 |
| F-064 | Playlist sharing | IMPLEMENTED | ui/screens/playlist/PlaylistShareSheet.kt:89-167 (make link, copy, stop sharing); core/config/AppConfig.kt:49 |
| F-065 | Shared playlist and "Save a copy" | PARTIAL | ui/screens/shared/SharedPlaylistScreen.kt:86-255 (works signed out, read-only, "Saved from", 404 text, "Try TuneMate", `returnAfterSignIn`). **Gap:** plays from a shared link ARE recorded for signed-in visitors. Context "shared" goes through TrackerSink and `logRecentPlay` (PlaybackService.kt:198-207); the inventory says these must not be recorded |
| F-066 | Recently played | IMPLEMENTED | ui/screens/recent/RecentScreen.kt:86 (dedicated screen); ProfileScreen.kt:472 |
| F-067 | Playback engine | PARTIAL | playback/PlayerConnection.kt:153-165 (unplayable tracks dropped, local file preferred); PlaybackService.kt:206 (`logRecentPlay`). **Gap:** no skip on error. PlayerConnection.kt:306-308 only sets a message, and PlaybackService has no `onPlayerError`, so ExoPlayer stops on the failed track |
| F-068 | Transport controls | IMPLEMENTED | PlayerConnection.kt:180-210 (3 s previous rule :197), 282 (volume, persisted in SettingsScreen VolumeRow). No mute toggle: the phone's volume keys cover it |
| F-069 | Mini player | PARTIAL | ui/components/MiniPlayer.kt:54-94 (tap or swipe up to open, swipe for next/previous, transport, progress). **Gap:** no Like button (the web phone mini player has one) |
| F-070 | Full-screen player | IMPLEMENTED | ui/player/FullPlayer.kt:111-464 (PLAYING FROM :282, queue, sleep, like, download, credits, drag down to close; it is an overlay, so Back closes it) |
| F-071 | Now-playing panel (desktop) | N/A-ON-ANDROID | Desktop column. Replacement: credits sheet in the full player (FullPlayer.kt:213-214,418-430; ui/player/PlayerSheets.kt:114-145) |
| F-072 | Track list behaviour | IMPLEMENTED | ui/components/TrackRow.kt:79 (unplayable dimmed, downloaded rows still play), 97 (equaliser), 112 (downloaded badge) |
| F-073 | Keyboard shortcuts | N/A-ON-ANDROID | Web keyboard. Headset and media keys go through the Media3 session |
| F-074 | Web Media Session | N/A-ON-ANDROID | Replaced by the Media3 MediaSession in PlaybackService (F-114) |
| F-075 | Listening-event tracking | PARTIAL | playback/ListeningTracker.kt:15-109 (complete / skip / partial / stopped, 1 s minimum); ListenQueue.kt (file-backed per owner, cap 500, batches of 100); AppContainer.kt:136-149 (flush when the network returns). **Gap:** `offline` means "played from a downloaded file" (PlaybackService.kt:264), not "no connection" |
| F-076 | Listening events ingestion | IMPLEMENTED | Server route; client `api.postListeningEvents` (AppContainer.kt:83) |
| F-077 | Queue and "Up next" | IMPLEMENTED | PlayerConnection.kt:212-270; ui/player/QueueSheet.kt:104-155; TrackActionsSheet.kt:65-66 (Play next, Add to queue). Queue is saved to disk (playback/QueueStore.kt), which fixes the web gap |
| F-078 | Shuffle | PARTIAL | PlayerConnection.kt:160 sets `shuffleModeEnabled = shuffle`, and `shuffle` defaults to false. **Gap:** tapping any row or Play turns shuffle off. The inventory requires that `playTracks` keeps the current shuffle state |
| F-079 | Repeat | IMPLEMENTED | PlayerConnection.kt:204-210 (off, all, one); PlaybackService.kt:265 (end-of-track timer overrides repeat-one) |
| F-080 | Sleep timer | IMPLEMENTED | ui/player/SleepTimerSheet.kt:19-35; PlaybackService.kt:299-335 (runs in the service; fade, pause, volume restored). The fade is 10 s instead of 4 s |
| F-081 | Drag reorder | IMPLEMENTED | QueueSheet.kt:118-128; UserPlaylistScreen.kt:366-380 |
| F-082 | Download rights and credits | IMPLEMENTED | Server sends the fields; client honours `downloadable` and `downloadReason` (offline/DownloadStore.kt:113; ui/player/PlayerControls.kt:445-457) |
| F-083 | Offline song store | PARTIAL | DownloadStore.kt:91-238 (per owner, progress, cancel, content-type check, out-of-space message, remove / remove all). **Gap:** the cover is not saved. Offline artwork depends on Coil's cache or falls back to generated art |
| F-084 | Download button and Download all | IMPLEMENTED | PlayerControls.kt:406-457 (shows the reason when downloads aren't allowed); TrackActionsSheet.kt:78; "Download all" in HobbyPlaylistScreen.kt:388, UserPlaylistScreen, RegionalScreen.kt:519, LibraryShared |
| F-085 | Downloads screen | IMPLEMENTED | ui/screens/downloads/DownloadsScreen.kt:76-250 (count, size, free space, "Downloading N songs…", offline banner with "Try again", remove one or all) |
| F-086 | Offline playback from file | IMPLEMENTED | playback/TrackMediaItem.kt:62-65,95; PlayerConnection.kt:158 |
| F-087 | Offline-only mode and offline banner | PARTIAL | A cold start offline opens the app normally from the cached session, and Downloads plays. **Gaps:** (1) no app-wide "You're offline. Downloaded songs still play." banner with a Downloads action; (2) offline, Home shows only an ErrorState with "Try again" (HomeScreen.kt:236-241); (3) the signed-in "server is not answering" banner (ui/AppScaffold.kt:175) has no "Play your downloads" |
| F-088 | Service-worker app-shell cache | N/A-ON-ANDROID | Web only. The native app's code is bundled, so nothing needs caching |
| F-089 | Android offline error page | N/A-ON-ANDROID | No remote page loads any more. Native screens always render, and every error state has retry (ui/components/States.kt:147-160) |
| F-090 | Microphone capture | IMPLEMENTED | record/MicRecorder.kt; record/RecordViewModel.kt:111-112 (pauses when the app is hidden), 203 (pauses music), 207 (max minutes), 220 (countdown), 299-321 (stop and keep when leaving), 143 (1 s minimum) |
| F-091 | Clean-up and encoding | IMPLEMENTED | record/Dsp.kt (port of dsp.js); record/RecordProcessor.kt; record/AacEncoder.kt. Encodes AAC/M4A, which the server accepts as audio/mp4, instead of Opus/WAV |
| F-092 | Review and compare | IMPLEMENTED | ui/screens/record/RecordReviewScreen.kt:104-271; record/PreviewPlayer.kt |
| F-093 | Recording drafts | IMPLEMENTED | record/RecordDrafts.kt:16-101 (one draft per user, not per device); RecordViewModel.kt:129-150 ("Your last recording wasn't saved yet") |
| F-094 | Save recording | IMPLEMENTED | RecordViewModel.kt:501-548 (create, upload with progress, delete the half-made recording on failure, keep the draft) |
| F-095 | Recordings storage (server) | IMPLEMENTED | Server; client Api.kt:335-361 |
| F-096 | Recorded Songs screen | IMPLEMENTED | ui/screens/recordings/RecordedSongsScreen.kt:95-311; RecordedSongsViewModel.kt:105-132 |
| F-097 | In-app notifications (server) | IMPLEMENTED | Server; client Api.kt:263-272 |
| F-098 | Notifications screen and bell | PARTIAL | ui/screens/notifications/NotificationsScreen.kt:146-267 (optimistic mark read, mark all, relative times, opens links); HomeParts.kt:168-188 ("9+"). **Gap:** the bell refreshes only when Home or Profile is entered (HomeScreen.kt:144-147; ProfileScreen.kt:176). No 60 s poll and no refresh on app resume |
| F-099 | Insights overview | IMPLEMENTED | ui/screens/insights/InsightsScreen.kt:87-181, 323; InsightCharts.kt |
| F-100 | Monthly recap | IMPLEMENTED | ui/screens/insights/RecapScreen.kt:127-271; HomeScreen.kt:328-332 |
| F-101 | Profile page | IMPLEMENTED | ProfileScreen.kt:181-531 (settings split into SettingsScreen.kt) |
| F-102 | Profile menu (top bar) | N/A-ON-ANDROID | Desktop dropdown. Replacement: the avatar in the Home header opens Profile (HomeScreen.kt navigate(Route.Profile)), which links to Library, Downloads, Recorded Songs and Settings (sign out at SettingsScreen.kt:602-613) |
| F-103 | Router with real history | IMPLEMENTED | navigation/Route.kt; navigation/Navigator.kt; DeepLinks.kt:123-203 (HashLinks covers every server link, including `#/ai` and `#/regional//<lang>`) |
| F-104 | Unified Back | IMPLEMENTED | navigation/BackPolicy.kt:31-45; AppScaffold.kt:262-271 (one BackHandler, works on every state); MainActivity.kt:54 (moveTaskToBack, never finish) |
| F-105 | Edge swipe back | N/A-ON-ANDROID | Replaced by the system back gesture through the same single BackHandler |
| F-106 | Full player as a history entry | IMPLEMENTED | `Overlay.FullPlayer` (AppScaffold.kt:217-229); Back closes the top overlay (BackPolicy.kt:41) |
| F-107 | Scroll memory and per-entry state | IMPLEMENTED | AppScaffold.kt:115-165 (SaveableStateHolder plus a ViewModelStore per entry) |
| F-108 | Last-route restore | IMPLEMENTED | MainViewModel.kt:47-51 (stack restored after a recreation or process kill). A true cold launch goes to Home by design (SCREEN_CONTRACT §8) |
| F-109 | Server wake screen | IMPLEMENTED | core/net/ServerWake.kt:23-80 (1.5 s, 2.5 s, 150 s, as on the web); AppScaffold.kt:169-176, 246-250; ui/screens/system/SystemScreens.kt:44 |
| F-110 | Layout and responsive shell | IMPLEMENTED | ui/components/PillNavBar.kt:52-80 (Home, Search, Record, For You, Library); `LocalChromePadding` and insets in AppScaffold.kt:104-112 |
| F-111 | Toasts and problem notice | IMPLEMENTED | ui/components/Toast.kt:46-60. The web's sticky global `problem` bug is not carried over |
| F-112 | Launch intro, live logo, motion | PARTIAL | Splash (res/values/themes.xml:13-16); live logo (AuthScreen.kt:429; AuthVisuals.kt:75); motion throughout; reduced motion only in ui/player/PlayerVisuals.kt:81. **Gap:** no once-per-session launch intro |
| F-113 | API client conventions and read cache | IMPLEMENTED | core/net/ApiClient.kt:44-135, 360-393 (ApiException codes, wake retry, 60 s cache cleared by area); AppConfig.kt:19-33 |
| F-114 | Background playback and media notification | IMPLEMENTED | playback/PlaybackService.kt (Media3 MediaSessionService); :110-112 (swiping the app away keeps music playing); AndroidManifest.xml:7-8,75-82 |
| F-115 | Hardware Back | IMPLEMENTED | AppScaffold.kt:262-271 (second Back on Home within 2 s sends the app to the background, music keeps playing) |
| F-116 | Capacitor shell / WebView | N/A-ON-ANDROID | Replaced by native Compose MainActivity.kt (package com.tunemate.app kept, build.gradle.kts:34) |
| F-117 | Splash, icons, PWA manifest | IMPLEMENTED | Splash and adaptive icon (themes.xml:13; mipmap). The PWA manifest and apple-touch-icon are web only |
| F-118 | Permissions, build, signing | IMPLEMENTED | AndroidManifest.xml:5-15 (SCHEDULE_EXACT_ALARM instead of USE_EXACT_ALARM), :25 (allowBackup=false); app/build.gradle.kts:15-22 (external signing), 36 (versionCode 8 > 7), 54-72 (copies to Downloads\TuneMate.apk) |
| F-119 | Digital Asset Links | N/A-ON-ANDROID | Web hosting. The app uses autoVerify=false (AndroidManifest.xml:66). It only needs rewriting if App Links are wanted |
| F-120 | Per-account isolation on device | IMPLEMENTED | DownloadStore.kt:91-105,203; ListenQueue.kt:80 (`queue-<owner>`); RecordDrafts per user (RecordViewModel.kt:86); QueueStore per owner |
| F-121 | Small device preferences | IMPLEMENTED | core/prefs/SettingsStore.kt (volume, hideRemindersCard, countdown, remindersOff, notifyLaterAt per account, cleared on sign-out) |
| F-122 | Health check | N/A-ON-ANDROID | Server. Used by AppContainer.kt:58-62 |
| F-123 | Error shape and CORS | N/A-ON-ANDROID | Server. ApiClient parses `error.code`. Native HTTP sends no Origin, so no ALLOWED_ORIGINS change is needed |
| F-124 | Dual database engine | N/A-ON-ANDROID | Server only |
| F-125 | Schema and migrations | N/A-ON-ANDROID | Server only |
| F-126 | Catalogue seeding | N/A-ON-ANDROID | Server and tooling only |
| F-127 | Email delivery | N/A-ON-ANDROID | Server only |
| F-128 | Twilio Verify | N/A-ON-ANDROID | Server only |
| F-129 | Keepalive Worker | N/A-ON-ANDROID | Infrastructure only |
| F-130 | CI | PARTIAL | `.github/workflows/ci.yml` builds the backend and web only. **Gap:** no Android build or unit-test job, which the inventory asks for ("needs extending for the new client") |
| F-131 | Configuration and secrets | IMPLEMENTED | API base from the Gradle property, signing outside the repo (build.gradle.kts:15-24); no secrets in the app |
| F-132 | NLP evaluation tooling | N/A-ON-ANDROID | Offline research tooling |
| F-133 | Overlay and standard dialogs | IMPLEMENTED | navigation/Navigator.kt:193,229; ui/components/OverlayHost.kt (in-window, closed by Back, scrim and drag) |
| F-134 | Sideways rows | IMPLEMENTED | ui/components/Cards.kt:69 (HorizontalRail, a LazyRow; no edge-swipe conflict with system back) |
| F-135 | Image crop dialog | PARTIAL | Avatar only (AvatarCrop.kt:128-169). **Gap:** the playlist cover has no crop dialog (see F-061) |
| F-136 | Server boot sequence | N/A-ON-ANDROID | Server only |
| F-137 | OpenAPI docs routes | N/A-ON-ANDROID | Server only |

## Gaps to fix, most important first

1. **F-067: skip to the next song when a track fails.**
   - In `playback/PlaybackService.kt`, add `onPlayerError(error: PlaybackException)` to the player listener there.
   - Keep a counter of errors in a row, reset in `onMediaItemTransition` when the reason is not an error.
   - If `player.hasNextMediaItem()` and the counter is below `player.mediaItemCount`: call `seekToNextMediaItem()`, then `prepare()`, then `play()`, and publish a session extra such as `error = "Playback unavailable - skipping"`.
   - Otherwise: `pause()` and publish "This song can't be played right now."
   - In `PlayerConnection.kt:306`, read that extra (or keep the current message) and clear `error` on the next successful item transition.
   - Add a unit test: a 404 stream advances to item 2.

2. **F-078: keep the current shuffle state.**
   - Change `PlayerConnection.playTracks(..., shuffle: Boolean? = null, ...)`. In the command, set `if (shuffle != null) c.shuffleModeEnabled = shuffle`.
   - Keep `shuffle = true` from the Shuffle buttons (PlayShuffleBar, LikedScreen.kt:150, RecentScreen.kt:175, HobbyPlaylistScreen.kt:381, SharedPlaylistScreen `play(…, shuffle)`).
   - Review every caller that passes `shuffle = false` on purpose. Plain row taps and Play must pass null.
   - The start-index logic at `:161` stays the same.

3. **F-087: offline mode and banner.**
   - Move `rememberOnline()` (`ui/screens/library/LibraryShared.kt:255-285`) into a container-level `NetworkMonitor` (`AppContainer`, `StateFlow<Boolean>`, `registerDefaultNetworkCallback`).
   - In `AppScaffold.kt:169-177`, when signed in and offline (and the full player is closed), show `Banner("You're offline. Downloaded songs still play.", actionLabel = "Downloads") { navigator.navigate(Route.Downloads) }`.
   - In `HomeScreen.kt:238`, when `error.isOffline && downloads.items.isNotEmpty()`, add a second button "Play your downloads" that navigates to `Route.Downloads`. The ErrorState needs an optional secondary action, or use EmptyState plus buttons.
   - Add "Play your downloads" to the Down banner at `AppScaffold.kt:175` when downloads exist.

4. **F-065: do not record plays from shared links.**
   - In `PlaybackService.TrackerSink.onEvent` and `onReallyStarted` (`:198-207`), return early when the current `NowPlaying.context == "shared"`. Expose the current item to the sink, or pass the context in `ListeningEventIn` and check `event.context == "shared"`.
   - Also skip `hobbyFeedback`.
   - Add a ListeningTrackerTest case.

5. **F-031: reminder cover picture.**
   - In `ReminderScheduler.sync` (IO), for each timed hobby's playlist with an http(s) `coverUrl` (else the first track's cover from `api.hobbyPlaylist(id)`), download it once with `okHttp` to `filesDir/covers/<hobbyId>.jpg` (≤ 512 px) and put that file path in `EXTRA_COVER`.
   - In `ReminderReceiver.post` (`:77-108`), decode the file with `BitmapFactory` when it exists, then call `setLargeIcon(bitmap)` and `setStyle(NotificationCompat.BigPictureStyle().bigPicture(bitmap).bigLargeIcon(null as Bitmap?))`.
   - Delete the covers in `cancelAll()`.

6. **F-061 / F-135: crop step for the playlist cover.**
   - Turn `AvatarCropSheet` (`ui/screens/profile/AvatarCrop.kt`) into a shared `ImageCropSheet(uri, shape = Circle|Square, outPx = 256|400, onCropped: (dataUrl) -> Unit)`. Use the same JPEG loop as `CoverImage.kt:27-31`; zoom 1-3.
   - In `UserPlaylistScreen.kt:173-191`, open `Overlay.Sheet { ImageCropSheet(uri, Square, 400) { patchPlaylist(coverImage = it) } }` instead of calling `encodeCover` directly.

7. **F-057: "Not for me" across every mix.**
   - Add a process-wide `RecoHidden` holder in `AppContainer` (`MutableStateFlow<Set<Long>>`, cleared on sign-out, reset recommendations and clear history).
   - In `MixScreen.notForMe` and `WhySongContent`, add the id; Undo removes it.
   - Filter it in `HomeScreen.kt:163-164` and `ForYouScreen.kt:144-145`, where the collections are arranged, and in `MixScreen.kt:156`, which replaces the local `hidden` list.

8. **F-098: keep the bell count fresh.**
   - In `AppScaffold`, while signed in, add `LaunchedEffect(session)` with `lifecycleOwner.repeatOnLifecycle(RESUMED) { while (true) { container.notifications.refresh(); delay(60_000) } }`.
   - Also refresh on `nav.top` changes, debounced by about 2 s.

9. **F-069: Like button in the mini player.** In `ui/components/MiniPlayer.kt`, add `LikeButton(state.item.trackId, hobbyId = state.item.hobbyId)` before the transport buttons when `!item.isRecording && item.trackId > 0`.

10. **F-083: save the cover with each download.**
    - In `DownloadStore.download`, after the audio, fetch `track.coverUrl` (http(s) only; a failure does not block the save) to `dir(userId)/<id>.jpg` and add `coverFile` to `DownloadEntry` / the index.
    - In `Artwork` (or at the Downloads and player call sites), prefer that local file when present.
    - `remove` and `removeAll` delete it.

11. **F-075: real `offline` flag.** At `PlaybackService.kt:264`, compute `offline` from `ConnectivityManager.activeNetwork` capabilities (`NET_CAPABILITY_VALIDATED` missing means offline), not from `uri.scheme == "file"`.

12. **F-034: one-time reminder prompt after onboarding.**
    - In `HomeScreen`, add `LaunchedEffect(Unit)`. When the user has finished onboarding, `!permission.granted && !permission.permanentlyDenied && notifyLaterAt == 0L` and the user has at least one timed hobby (or always, as on the web), wait 900 ms, then call `navigator.showDialog(DialogSpec("Get hobby reminders?", …, confirmLabel = "Enable notifications", onConfirm = { permission.request {} }, onDismiss = { settings.setNotifyLaterAt(now) }))`.
    - Never show it while a gate is the root.

13. **F-112: launch intro.** Optional, once per process. In `AppScaffold`, after the splash, overlay `TuneLogo(live = true)` for about 900 ms with a scale and fade-out. Skip it when ANIMATOR_DURATION_SCALE == 0 (reuse `PlayerVisuals.kt:81`).

14. **F-130: Android job in CI.** In `.github/workflows/ci.yml`, add a job with `actions/setup-java@v4` (temurin 17) and `working-directory: tunemate-android`, running `./gradlew --no-daemon assembleDebug testDebugUnitTest`. No signing secrets are needed for debug.

15. **Clean-ups (nits):**
    - Delete the dead `Format.greeting` (`core/data/Format.kt:58-63`, wrong 21 h boundary).
    - Either open `Overlay.WhySong` from MixScreen or remove `Overlay.WhySong` and `WhySongSheet`.
    - Remove the unused `PlaceholderScreen` (`ui/components/States.kt:196-199`).
    - Merge the three DisplayOrder ports into `core/data/DisplayOrder.kt` (SCREEN_CONTRACT §8).
