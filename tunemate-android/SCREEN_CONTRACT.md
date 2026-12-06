# TuneMate Android: screen contract (for feature agents)

Stage 3 built the foundation. Stage 4 feature agents filled every screen; the integration pass applied their shared changes (marked **(stage 4)** below). Feature agents **replace only the body of their own stub file(s)** listed below. Do not edit shared files (navigation, playback, core, theme, components, `AppScaffold.kt`, `ScreenRegistry.kt`, `MainActivity.kt`, `AppContainer.kt`). If a shared change is really needed, write it down in your report instead of making it.

Build and test: `./gradlew.bat --no-daemon assembleDebug testDebugUnitTest` (from `tunemate-android/`). `SingleBackHandlerTest` fails the build if a screen adds a back handler or a window dialog (AppScaffold has exactly one, a `PredictiveBackHandler`).

---

## 1. Stub files and final signatures

All screens live in `app/src/main/java/com/tunemate/app/ui/screens/<feature>/`. `ScreenRegistry.kt` already calls each one.

| Route | File | Signature |
|---|---|---|
| `Route.Auth` | `auth/AuthScreen.kt` | `@Composable fun AuthScreen()` (stub has a minimal password sign-in) |
| `Route.Onboarding` | `onboarding/OnboardingScreen.kt` | `@Composable fun OnboardingScreen()` (4 pages, matching the server's `onboarding_steps = 4`) |
| `Route.Home` | `home/HomeScreen.kt` | `@Composable fun HomeScreen()` (stub has quick links) |
| `Route.Search(query)` | `search/SearchScreen.kt` | `@Composable fun SearchScreen(route: Route.Search)` |
| `Route.Genre(name)` | `genre/GenreScreen.kt` | `@Composable fun GenreScreen(route: Route.Genre)` |
| `Route.Mood(mood, label)` | `mood/MoodScreen.kt` | `@Composable fun MoodScreen(route: Route.Mood)` |
| `Route.Artist(name)` | `artist/ArtistScreen.kt` | `@Composable fun ArtistScreen(route: Route.Artist)` |
| `Route.Regional(state, language)` | `regional/RegionalScreen.kt` | `@Composable fun RegionalScreen(route: Route.Regional)` |
| `Route.ForYou` | `foryou/ForYouScreen.kt` | `@Composable fun ForYouScreen()` |
| `Route.HobbyPlaylist(playlistId)` | `hobby/HobbyPlaylistScreen.kt` | `@Composable fun HobbyPlaylistScreen(route: Route.HobbyPlaylist)` |
| `Route.HobbyInput` | `hobby/HobbyInputScreen.kt` | `@Composable fun HobbyInputScreen()` |
| `Route.HobbyReview` | `hobby/HobbyReviewScreen.kt` | `@Composable fun HobbyReviewScreen()` |
| `Route.Mix(key)` | `mix/MixScreen.kt` | `@Composable fun MixScreen(route: Route.Mix)` |
| `Route.Library` | `library/LibraryScreen.kt` | `@Composable fun LibraryScreen()` |
| `Route.Liked` | `liked/LikedScreen.kt` | `@Composable fun LikedScreen()` |
| `Route.Downloads` | `downloads/DownloadsScreen.kt` | `@Composable fun DownloadsScreen()` |
| `Route.UserPlaylist(id, openAddSongs)` | `playlist/UserPlaylistScreen.kt` | `@Composable fun UserPlaylistScreen(route: Route.UserPlaylist)` |
| `Route.Shared(token)` | `shared/SharedPlaylistScreen.kt` | `@Composable fun SharedPlaylistScreen(route: Route.Shared)` (works signed out, above Auth) |
| `Route.Recent` | `recent/RecentScreen.kt` | `@Composable fun RecentScreen()` |
| `Route.Insights` | `insights/InsightsScreen.kt` | `@Composable fun InsightsScreen()` |
| `Route.Recap(month)` | `insights/RecapScreen.kt` | `@Composable fun RecapScreen(route: Route.Recap)` |
| `Route.Notifications` | `notifications/NotificationsScreen.kt` | `@Composable fun NotificationsScreen()` |
| `Route.Record` | `record/RecordScreen.kt` | `@Composable fun RecordScreen()` |
| `Route.RecordReview` | `record/RecordReviewScreen.kt` | `@Composable fun RecordReviewScreen()` |
| `Route.RecordedSongs` | `recordings/RecordedSongsScreen.kt` | `@Composable fun RecordedSongsScreen()` |
| `Route.Profile` | `profile/ProfileScreen.kt` | `@Composable fun ProfileScreen()` |
| `Route.Settings` | `settings/SettingsScreen.kt` | `@Composable fun SettingsScreen()` |
| (gate states) | `system/SystemScreens.kt` | `WakingScreen(onPlayDownloads: (() -> Unit)? = null)`, `ServerDownScreen(onRetry: () -> Unit, onPlayDownloads: (() -> Unit)? = null)` (working; AppScaffold shows them) |

Player and sheets (`app/src/main/java/com/tunemate/app/ui/player/`, `ui/sheets/`):

| Overlay | File | Signature | State |
|---|---|---|---|
| `Overlay.FullPlayer` | `player/FullPlayer.kt` | `@Composable fun FullPlayer(onCollapse: () -> Unit)` | working minimal stub; player agent replaces it |
| `Overlay.Queue` | `player/QueueSheet.kt` | `@Composable fun QueueSheet(dismiss: () -> Unit)` | working basic stub (dark sheet) |
| `Overlay.SleepTimer` | `player/SleepTimerSheet.kt` | `@Composable fun SleepTimerSheet(dismiss: () -> Unit)` | done |
| `Overlay.TrackActions(track, context)` | `sheets/TrackActionsSheet.kt` | `@Composable fun TrackActionsSheet(track: TrackOut, context: String?, dismiss: () -> Unit)` | done |
| `Overlay.AddToPlaylist(trackIds)` | `sheets/AddToPlaylistSheet.kt` | `@Composable fun AddToPlaylistSheet(trackIds: List<Long>, dismiss: () -> Unit)` | stub (library/playlist agent) |
| `Overlay.WhySong(track, mixKey)` | `sheets/WhySongSheet.kt` | `@Composable fun WhySongSheet(track: TrackOut, mixKey: String, dismiss: () -> Unit)` | stub (mix agent) |

New screen-local files are fine inside your own package (e.g. `screens/home/HomeViewModel.kt`, `screens/record/Recorder.kt`). Record pipeline code (Dsp port, AAC encoder, drafts) belongs in a new `com.tunemate.app.record` package owned by the record agent.

---

## 2. What exists (use it, do not re-create it)

Get singletons from `LocalAppContainer.current` (type `AppContainer`):

| Property | What it is |
|---|---|
| `api: Api` | Typed suspend functions for **all 77 backend routes** (`core/net/Api.kt`, list in `Api.ENDPOINTS`). DTOs in `core/net/Models.kt` mirror `backend/app/schemas.py` (Kotlin camelCase, `@SerialName` snake_case). All throw `ApiException(code, message, status)`; `message` is safe to show. Helpers: `isOffline`, `isWaking`, `isSessionEnded`, `isNotFound`; `apiResult { }` gives `ApiResult.Ok/Err`. GET lists marked cached are served from a 60 s memory cache, cleared by any mutation in the same area. `userPlaylists`, `userPlaylist`, `hobbyPlaylists`, `hobbyPlaylist` take `fresh = true` to skip the cache for pull-to-refresh (stage 4) |
| `auth: AuthRepository` | `login`, `registerStart/registerVerify/registerResend`, `codeStart/codeVerify` (email/sms/call), `methods`, `me`, `updateProfile`, `setAvatar/removeAvatar`, `phoneStart/phoneVerify/removePhone`, `signOut()` (cancels reminders, stops playback, cancels the updates worker; downloads are kept per user) |
| `session: SessionStore` | `state: StateFlow<SessionState>` (`Loading`, `SignedOut`, `SignedIn(session)`), `current`, `userId`, `consumeSignOutReason()` |
| `settings: SettingsStore` | `artworkMode` (`Turntable/Disc/Square`), `volume` (re-applied to the player at every start, stage 4), `countdown`, `hideRemindersCard`, `remindersOff`, `notifyLaterAt` (per account, "Not now" on the notification permission card, cleared on sign-out; stage 4) flows and setters |
| `likes: LikesRepository` | `liked: StateFlow<Set<Long>>`, `seed(tracks)`, `refresh()`, `toggle(trackId, hobbyId?)` |
| `hobbies: HobbyRepository` | `hobbies()`, `playlists()`, `analyze(text)` (saves the review to a file), `savedReview()`, `hasSavedReview()`, `confirm(...)`, `patch`, `delete`, `syncReminders()`. `changes: StateFlow<Long>` bumps after every confirm / patch / delete (which also drop the read cache, since `/playlists` changes too); For You reloads on it (QA fix pass) |
| `notifications: NotificationsRepository` | `unread: StateFlow<Int>`, `refresh()`, `set(count)` |
| `reference: ReferenceRepository` | `get(): ReferenceOut` (onboarding lists, cached per process) |
| `downloads: DownloadStore` | `items`, `progress` (trackId → 0..1), `download(track)` (honours `track.downloadable`), `cancel(trackId)` (stage 4: stops that fetch only, deletes the `.part`; `download` then returns `DownloadResult.Cancelled`, and "Download all" loops stop on it), `remove`, `removeAll`, `isDownloaded`, `isDownloading(id)`, `localFile` (checks the disk: IO only), `indexedFile` (index only, safe on the main thread), `totalBytes()`. A second `download` of a track already downloading waits for the first instead of fetching it again (QA fix pass). Launch downloads in `container.appScope`, never a composition scope |
| `reminders: ReminderScheduler` | `sync(...)`, `cancelAll()`, `canScheduleExact()` |
| `serverWake: ServerWake` | `state` (`Unknown/Checking/Waking/Ready/Down`), `retry()`. Any successful API answer sets `Ready`, so the banners clear by themselves |
| `player: PlayerConnection` | same object as `LocalPlayer.current` |
| `network: NetworkMonitor` | `online: StateFlow<Boolean>` (validated internet on the default network). Use it instead of registering connectivity callbacks in screens |
| `recoHidden: RecoHidden` | `ids: StateFlow<Set<Long>>`: "Not for me" songs, filtered out of every mix surface at once (F-057); `ui/sheets/markNotForMe(...)` hides, tells the server and offers Undo |

Formatting helpers: `core/data/Format` (`duration`, `totalMinutes`, `relative`, `parseServerTime`); the greeting is `Messages.greeting` (`ui/screens/home/DisplayOrder.kt`). Display order (F-039): `core/data/DisplayOrder` (`order(tracks, key, nowMs, usedLeads)`, `arrange(mixes, prefix, nowMs, used)`), the one port of the web's `displayOrder.js`. Notification permission: `notifications/NotificationPermission.kt` (`rememberNotificationPermission()`, `openNotificationSettings`, `openExactAlarmSettings`).

---

## 3. How to navigate (`LocalNavigator.current`)

- Open a screen: `navigator.navigate(Route.Genre("rock"))` (pushing the route already on top does nothing).
- Back from a header arrow: `navigator.pop()` (`ScreenHeader` already does this).
- Search typing: `navigator.replaceTop(Route.Search(query))` (no new entries; keeps scroll state).
- Tabs are handled by the nav bar; listen for "tap the current tab again" with `navigator.reselect` (a `SharedFlow<Tab>`) to scroll to top. Every tab root does this, Record included (QA fix pass).
- "Play now" from a reminder (warm): the playlist goes on top of the current stack, or the stack pops back to it if it is already there (`Navigator.pushOrReturnTo`); the user's place is kept. In `HobbyPlaylistScreen`, **collect** `navigator.pendingAutoplay` as a flow (do not check it once on entry) and, whenever tracks are loaded and it equals `route.playlistId`, call `if (navigator.consumeAutoplay(route.playlistId)) player.playTracks(tracks, 0, "hobby:$hobbyId")`. A warm "Play now" while that playlist is already open does not navigate (the screen is already on top); only `pendingAutoplay` changes, so a one-time check would do nothing. Sketch:
  ```kotlin
  val pending by navigator.pendingAutoplay.collectAsState()
  LaunchedEffect(pending, tracks) {
      if (tracks.isNotEmpty() && navigator.consumeAutoplay(route.playlistId)) player.playTracks(tracks, 0, "hobby:$hobbyId")
  }
  ```
  Only the app's own reminder notification can request autoplay; a `?play=1` link from a web page or another app just opens the playlist.
- Taking over Back (Record stop-and-keep, Onboarding previous step, Hobby review discard): `BackGuard(enabled = …) { … }` from `com.tunemate.app.navigation`. **Never** `BackHandler`. Inside a sheet's content or the full player, `BackGuard` belongs to that overlay: while it is the top overlay, Back runs the guard instead of closing it (e.g. a sheet with unsaved input asks "Discard?").
- Signed out on a screen above Auth (Shared playlist): call `navigator.returnAfterSignIn(route)` before going to Auth, so signing in (through onboarding too) comes back to it instead of Home (stage 4).
- Per-entry ViewModels: `LocalEntryViewModelStoreOwner.current` (from `com.tunemate.app.navigation`) is a `ViewModelStoreOwner` that lives exactly as long as the back-stack entry and is cleared when it leaves the stack (stage 4). Pass it as `viewModel(viewModelStoreOwner = …)` for state of ONE entry (two Genre screens). The default `LocalViewModelStoreOwner` stays the activity: use it (keyed by user id) for state shared across entries (Record flow, per-account caches like Home).
- Leaving a gate: Auth and Onboarding never navigate to Home themselves. Sign in (`auth.login…`) or finish onboarding (`api.updatePreferences(…, complete = true)` then `auth.me()`); the session gate moves the stack.

## 4. How to play (`LocalPlayer.current`)

`state: StateFlow<PlayerUiState>` (item: `NowPlaying` with trackId/kind/title/artist/coverUrl/context/hobbyId, `isPlaying`, `isBuffering`, `playWhenReady` (stage 4: true while buffering after Play), `positionMs` every 250 ms, `durationMs`, `shuffle`, `repeat`, `queue` (list order), `upNext` (stage 4: queue indices after the current one in real play order, shuffle-aware), `index`, `sleep`, `progress`). `hasQueue: StateFlow<Boolean>` for chrome that must not recompose on position ticks.

Commands: `playTracks(tracks, startIndex, context, shuffle = null, hobbyId = null)` (`shuffle = null` keeps the current shuffle state, F-078: row taps and Play pass nothing, Shuffle buttons pass `true`; pass `hobbyId` for hobby playlists: it is no longer derived from the context), `playRecordings(recordings, startIndex)`, `toggle()`, `play()`, `pause()`, `next()`, `previous()`, `seekTo(ms)`, `setShuffle(on)`, `cycleRepeat()`, `skipToQueueItem(i)`, `moveQueueItem(from, to)`, `followReorder(context, orderedTrackIds)` (stage 4: reorders the queue to follow a reordered list when every item has that context and shuffle is off), `removeQueueItem(i)`, `addToQueue(track, context)`, `playNext(track, context)`, `setSleepTimer(SleepRequest.Minutes(n) | EndOfTrack | Off)`, `setVolume(v)`, `clear()`.

Context keys (also sent with listening events, must match `^[a-z_]{1,20}(:[A-Za-z0-9_-]{1,40})?$`): `hobby:<playlistId>`, `mix:<bare mix key>` (e.g. `mix:daily_mix`, `mix:deep_focus`: drop the `reco:`/`daily:` route prefix), `playlist:<id>`, `shared`, `liked`, `downloads`, `recent`, `genre:<name>`, `mood:<mood>`, `artist`, `regional` or `regional:<region code>`, `search`, `insights`. Stage 4 fix: the server's Jump back in (`backend/app/recent.py`) resolves `hobby:` by PLAYLIST id and `mix:` by the bare key, as the web app sends them; other forms are dropped from Jump back in. Downloads play from the local file automatically; recordings and plays from a shared link (context `shared`, F-065) are never tracked. A song that fails to play is skipped (F-067); `state.error` then reads "Playback unavailable - skipping", or "This song can't be played right now." when nothing is left. Offline, a network failure skips straight to the next downloaded item, or stops at once with "You're offline. Only downloaded songs play." (QA fix pass). Hobby skip/complete feedback (F-027) is sent by `PlaybackService` for every play with a `hobbyId` (complete on a natural end or within 5 s of it, skip when left within 15 s); screens must not send it again.

## 5. Sheets, dialogs, toasts

- Sheet: `navigator.openOverlay(Overlay.Sheet(tag = "share") { dismiss -> MySheetContent(dismiss) })` (set `dark = true` over the player). Predefined: `Overlay.TrackActions(track, context)`, `Overlay.AddToPlaylist(ids)`, `Overlay.WhySong(track, mixKey)`, `Overlay.SleepTimer`, `Overlay.Queue`, `Overlay.FullPlayer`.
- Dialog: `navigator.showDialog(DialogSpec(title, message, confirmLabel = "Delete", destructive = true, onConfirm = { … }))`; name input: `DialogSpec(title = "New playlist", input = InputSpec("Name"), confirmLabel = "Create", onConfirm = { name -> … })`.
- Toast: `LocalToast.current.show("Added to Liked", ToastKind.Ok)` or `.showAction("Removed", "Undo") { … }`.
- All of these are drawn in-window by `OverlayHost` and close with Back, scrim tap or drag down. Back on a dialog counts as Cancel: it runs `DialogSpec.onDismiss`, exactly like the Cancel button and the scrim, so put cancel logic there.

## 6. Theme tokens and components

- Colours: `TuneColors.*` (light: Paper, Cream, Surface, SurfaceDim, Taupe, Navy, OnNavy, OnNavyMuted, TextSecondary, Ocean, Sage, Teal, Danger, Record…) and `PlayerColors.*` (dark player: Abyss, Deep, Surface, Raised, Text, TextSecondary, TextDim, Accent, Glass…). `BrowseTileColors`. Wrap dark content in `PlayerTheme { }`.
- Type: `MaterialTheme.typography.*` (display/headline/title/body/label as DESIGN_SYSTEM.md §3) and `NumeralStyle`.
- Shapes: `TuneShapes.xs/sm/md/lg/xl/sheet/pill/circle`. Spacing: `Spacing.*` (gutter 20, trackRowHeight 64, thumb 48…). Motion: `Motion.*` (durations, easings, springs).
- Components (`ui/components`): `PrimaryButton`, `SecondaryButton`, `TonalButton`, `OutlineButton`, `DangerButton`, `TuneTextButton`, `TuneIconButton`, `PlayFab`, `TuneChip`, `Artwork` (Coil + generated art fallback, same as web `art.js`), `TrackRow`, `EqualizerBars`, `LikeButton`, `SectionHeader`, `HorizontalRail`, `SurfaceCard`, `SquareCard`, `MixCard`, `ArtistCard`, `BrowseTile`, `StatTile`, `SkeletonBox/SkeletonTrackRow/SkeletonList/SkeletonCard`, `Modifier.shimmer()`, `EmptyState`, `ErrorState`, `Banner`, `ScreenHeader`, `SheetRow`, `Modifier.pressScale()`.
- Padding: add `LocalChromePadding.current` as bottom content padding of every scrolling list so the last row clears the mini player and nav bar. Handle the status bar with `WindowInsets.statusBars` (the activity is edge-to-edge).
- System bars (QA fix pass, `ui/SystemBars.kt`): `AppScaffold` draws a paper fade behind the bottom chrome (mini player, pill bar, system navigation bar, 3-button mode included) and a paper scrim under the status bar on paper-topped routes (`SystemBars.paperTop`; Home's scrim is cream). A screen with a navy band under the status bar calls `LightStatusBarIcons(enabled)` while the band is on screen (`IconHeroHeader`, Mix, Record already do); the icons turn light and the scrim is skipped. The offline / waking / down banner pushes the screen down and consumes the status-bar inset, so `windowInsetsPadding(WindowInsets.statusBars)` in a screen yields 0 while it shows: always use that modifier (not a raw `getTop`) for the top inset.
- Pull to refresh: use `TunePullToRefreshBox` (`ui/components`), never material's `PullToRefreshBox` directly: a refresh that fails at once (offline) left material's indicator parked over the screen (QA N4); the wrapper keeps it spinning at least 500 ms so it always hides.
- Lists that load asynchronously: use `rememberRestoringLazyListState(ready, itemCount, canLoadMore)` (`ui/components`) instead of `rememberLazyListState()` so the scroll position survives process death (Genre, Mood, Artist use it).
- Marking the playing row: use `rememberPlayingNow()` (`ui/components`, item + isPlaying, no position ticks) or `rememberPlayingTrack()`; never collect the whole `player.state` in a list screen (it ticks every 250 ms).
- Accessibility: `TuneIconButton` never measures below 48 dp. A `TuneSwitch` in a `SettingRow`'s trailing slot is named by the row title (or pass `label`). Toasts are polite live regions and use the system's recommended timeout. While any overlay is open, the screen and bottom chrome below it are hidden from TalkBack (the full player too, under a sheet or dialog).
- Shared player artwork: use `Modifier.sharedArtwork()` on the full player's artwork only.

## 7. Rules

1. No `BackHandler`, `PredictiveBackHandler`, `OnBackPressedCallback`, or `finish()` anywhere. Use `BackGuard`. (AppScaffold's one `PredictiveBackHandler` also drives the in-app back preview: the top screen, sheet, dialog or full player follows a back gesture. Screens need nothing for it.)
2. No window dialogs or sheets: no `AlertDialog`, `Dialog`, `ModalBottomSheet`, `Popup`, `android.app.Dialog`. Use `Overlay.Sheet` / `DialogSpec`. (Dropdown menus: build them as a sheet.)
3. No hard-coded colours, sizes or fonts in screens: use the tokens above.
4. No new singletons, HTTP clients, players or DataStores in screens: use `AppContainer`.
5. Every loading state is a skeleton, every empty state an `EmptyState`, every error an `ErrorState` with retry; offline is a normal state.
6. Keep UI state in a screen ViewModel or `rememberSaveable` so it survives going back (the entry's state is kept by `SaveableStateHolder` while it is on the stack).
7. Never block on `/health`; just call the API. Timeouts wake the server automatically (`ApiClient` + `ServerWake`). Reads are retried once after the wake; a create/add/toggle that timed out after it was sent is **not** repeated (it may already have been applied) and fails with `isWaking`: show the error with a retry button, and refresh the list before letting the user repeat it.
8. Do not store secrets; the API base comes from `BuildConfig.API_BASE` via `AppConfig`.

## 8. Known limits

- Server web push is browser-only; Android gets reminders from local alarms and other updates from `UpdatesWorker` about every 15 minutes.
- Player link (`tunemate://player`, the media notification) keeps the back stack and only shows the full player. A relaunch from Recents (for example after a force-stop) always starts at Home, never replaying the last link.
- Signing out on purpose forgets the current screen; an expired session brings the same user back to it after signing in again, never a different account.
- Albums are not built: the catalogue has no album data.
- Signed out, a shared-link play shows the mini player on the Shared screen and its Play button becomes Pause; leaving the Shared screen (back to Auth, or "Sign in to save a copy") stops and clears that play, so it never continues on Auth or appears in the next account's player.
- Recordings are not restored into the queue after a restart (their links expire after 12 hours).
- In-app predictive back previews only real removals (a pop or an overlay close). A screen's `BackGuard`, the exit hint on Home and the exit itself get no preview; the system back-to-home animation never plays (Back on Home moves the task to the back, it never finishes it).
- A reminder cannot be posted while the app is force-stopped (Android cancels its alarms). On the next start a reminder due within the last hour that never fired shows as a "Missed reminder" card on Home.
- `https://tunemate-web.pages.dev` links are unverified (`autoVerify="false"`): Android 12+ opens them in the browser unless the user enables "Open supported links".
