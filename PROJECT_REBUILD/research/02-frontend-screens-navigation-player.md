# TuneMate frontend: screens, navigation and player (read-only investigation)

All paths are relative to `frontend/src/` unless they start with `frontend/`. Line numbers are 1-based in each file.

---

## 0. App shell and top-level states (outside the router)

`App` (App.jsx:670-823) decides what to show, checking in this order:

1. **Offline mode.** Applies when signed in, there is no share token, and `offlineMode` is on. `offlineMode` starts on when there is a token and `navigator.onLine === false` (App.jsx:678-679). It renders `OfflineApp`: Downloads plus the mini player and full player only. There is no router, sidebar or tab bar (App.jsx:630-645, 765-771). "Try again" calls `window.location.reload()`.
2. **Server check.** `waitForServer()` polls `/health` before any API call (App.jsx:695-700; api.js:44-67).
   - State goes `checking` → `waking` (after 1.5 s) → `ready` or `down`.
   - The loop runs for up to 150 s, with a 70 s abort per poll and 2.5 s between polls.
   - `Waking` shows the live logo, "Connecting" or "Waking up the server", and "This can take up to a minute". While waking, it also offers "Play your downloads" if the user is signed in and has saved songs (App.jsx:648-667, 774-779).
3. **Server down.** A card reading "The server is not answering" with "Try again" (reload) and "Play your downloads" (App.jsx:781-800).
4. **Share link.** `#/shared/<token>` renders `SharedPlaylist` inside its own `PlayerProvider`, whether signed in or not (App.jsx:607-612, 802-809). The `hashchange` listener re-reads the token (App.jsx:687-691).
5. **Not signed in.** `Auth` (App.jsx:811-816).
6. **Signed in.** `PlayerProvider(onAuthError=signOut)` wrapping `Workspace` (App.jsx:818-822).

**Sign-out** (App.jsx:702-713):
- `token.clear()`, which also clears the API cache.
- Removes `tm-last-route` and every `tm-notify-later:*` key.
- Sets `hash = ""`.
- Accepts an optional reason string, which Auth then shows as its error.

**Auth calls** go through `authCall` (App.jsx:717-732). It runs `waitForServer({maxMs: 90000})` before the request, and turns a `TIMEOUT` into "The server is still starting…".

**Downloads per account:** `downloads.ready(tokenOwner(token))` runs whenever `signedIn` changes (App.jsx:683-685).

**Workspace layout** (App.jsx:504-604):
- `Sidebar` (desktop) and `TabBar` (phone).
- Top bar: `SearchBar`, Insights icon, Notifications bell with an unread badge ("9+" cap), `ProfileMenu`.
- `main > .main-inner`, containing the offline banner, a global `problem` notice, and a keyed `.page`.
- `NowPlayingPanel`, `Player`, `FullPlayer`, toast, and `AddToPlaylist`.

**Workspace boot** (App.jsx:147-169):
- Calls `api.me()`, then `reloadHobbies()` (`api.hobbies` + `api.playlists`), then `reloadLibrary()` (`api.myPlaylists`) and `refreshLikes()` (`api.likes`).
- A 401 or a `SESSION_ENDED` code (api.js:13-15) signs out with "Your session ended. Please sign in again."
- Any other error goes into the global string `problem`.
- Until this finishes, the screen shows `Loading "Loading TuneMate"`.

**Unread notifications:** `api.unreadNotifications()` runs on mount, every 60 s, and when the tab becomes visible. Because the effect depends on `route.name`, it also re-runs on every route change (App.jsx:91-101).

**Toast** (App.jsx:121-128, 592-597): shown for 4.5 s, tap to dismiss, kinds `info`, `ok` and `warn`. It is keyed by id, so each new toast replays the entrance animation.

**Global `problem`** (App.jsx:115, 573-577): one string shown above every page. Only `analyze` resets it (App.jsx:242). Edge case: a failed playlist load leaves the warning visible on every screen until the next analyze.

---

## 1. Route table (`useHashRoute`, navigation.js:35-45)

**How hashes are parsed:**
- Format is `#/name/id/extra`. Each part goes through `decodeURIComponent`.
- `id` becomes a Number when numeric, otherwise stays a string. An empty `id` stays `""`.
- An empty `extra` becomes `undefined`.
- Any unknown name falls through to Home (App.jsx:480).

**How `go()` builds hashes** (navigation.js:179-186): it percent-encodes the parts and does nothing if the hash would be unchanged, so no duplicate entries.

**What "back fallback" means:** the `back(fallback)` argument is used only when the history position is 0 (see §5). Android Back and the edge swipe always pass `"home"` (App.jsx:65, 81).

| Hash | id / extra | Screen (App.jsx line) | How it is reached | Back fallback (in-screen Back button) |
|---|---|---|---|---|
| `#/` or empty (default) | – | `Home` (480-497) | Tab/sidebar Home, root, `back()` fallback | root (Android minimises) |
| `#/search` | – | `SearchResults` → `Browse` because the query is empty (388-396) | Focusing the top `SearchBar` calls `go("search")` (549); Home "All categories" (488) | – (gesture → home) |
| `#/search/<words>` | id = query (String()) | `SearchResults` → `Results` | Typing in `SearchBar` → `replace("search", words)`, no new history entry (550); `SearchBar` stays active | – |
| `#/browse` | – | Same component as search; shows Browse | Home "Show all" on Fresh and "Add more" on Your library; empty-state "Browse music" buttons (Library, Liked, Downloads, UserPlaylist) | – |
| `#/genre/<genre>` | id = genre | `SearchResults initialGenre` (397-400), keyed `"g"+id` | Browse genre tiles; search "also" genre chips | – |
| `#/mood/<mood>/<label>` | id = mood key, extra = label | `MoodView` (408-410) | Browse Moods and Activities; Home "Browse by activity" | `back("browse")` via "Categories" button |
| `#/record` | – | `Record` (401-402) | Sidebar, TabBar "Record", Recorded Songs "Record" buttons | – |
| `#/recordings` | – | `RecordedSongs` (403-404) | Sidebar, Library card, Record screen link, after save | `back("library")` |
| `#/notifications` | – | `Notifications` (405-407) | Top-bar bell | – |
| `#/ai` | – | `Recommendations` (411-417) | Sidebar "AI Recommendations", TabBar "For you", after Review confirm (`go("ai")`, 275), Profile stat "Hobbies" | – |
| `#/hobby/<playlistId>` | id = number | `HobbyPlaylist`, or `Loading` until resolved (418-427) | Home hobby cards and "Up next → Open playlist"; Recommendations cards; service-worker `OPEN_PLAYLIST` message (175-183); native reminder tap (222-237). On reload, the effect at 369-379 fetches it | `back("ai")` |
| `#/library` | – | `Library` (428-435) | Sidebar, TabBar, profile menu, Profile stat, after a playlist is deleted (`go("library")`, 453) | – |
| `#/mix/<reco:key>` or `#/mix/<daily:key>` | id = string | `Mix`, keyed by id (436-438) | Home MixCard (Made just for you / Daily mixes) | `back("home")` |
| `#/insights` | – | `Insights` → `Overview` (439-442) | Top-bar icon, sidebar | – |
| `#/insights/<YYYY-MM>` | id must match `^\d{4}-\d{2}$`, else Overview | `Insights` → `Recap` | Home recap card, Overview recap cards, notification links | "All insights" button → `onGo("insights")`, which is forward, not back |
| `#/downloads` | – | `Downloads` (443-444), `offline={!online}` | Sidebar, Library card, offline banner "Downloads" button | – |
| `#/liked` | – | `LikedSongs` (445-447) | Sidebar (with count), Home library card, profile menu, Profile stat | – |
| `#/playlist/<id>` | id = number | `UserPlaylist`, keyed by id (448-455) | Sidebar playlist list, Library, Home, search "also" playlist chips, SharedPlaylist "Save a copy" (`hash=#/playlist/<id>`) | `back("library")` |
| `#/playlist/<id>/add` | extra `"add"` | Same; opens AddSongs once (UserPlaylist.jsx:145-147) | After "Create Playlist" → NameDialog → `go("playlist", id, "add")` (334) | `back("library")` |
| `#/regional` | – | `Regional`, keyed `id:extra` (456-460) | Sidebar, TabBar, Home "Explore India" (289), Home regional section "Show all" for a non-region key | – |
| `#/regional/<STATE>` | id = state code, e.g. `IN-KA` | Regional state page | State tiles; Home regional section "Show all" when `key = region:<code>` | "All of India" → `onGo("regional")` (forward) |
| `#/regional/<STATE or empty>/<lang>` | extra = language code | Regional filtered by language | Language chips (`pickLanguage`, Regional.jsx:107-108); Browse "See all" → `go("regional","",code)` gives `#/regional//<code>` | Deselecting the chip goes forward to the state or India |
| `#/profile` | – | `Profile` (461-468) | Profile menu, Home "Tell us what you like" | – |
| `#/input` | – | `HobbyInput` (469-473) | Home "Add hobbies" and "Describe my routine", Recommendations "Add more hobbies", Review "Edit text" (`go("input")`, forward), Profile Reminders "Add a hobby" | – |
| `#/review` | – | `Review`, or `Loading` if there is no analysis (474-479) | `analyze()` success → `go("review")` (257) | Edit text → `go("input")` |
| `#/shared/<token>` | – | `SharedPlaylist`, outside Workspace | External share link | Not remembered as the last route (navigation.js:48) |

**Notes:**
- Reloading on `#/review` shows a spinner forever, because `analysis` lives only in memory (App.jsx:475-479).
- `notifications.onGo` and Home "Jump back in" items set `window.location.hash` straight from server-provided `link` strings (App.jsx:406; Home.jsx:196).
- The service-worker cold-start target `/?playlist=<id>` (frontend/public/sw.js:134-141) is not read anywhere in App.jsx. Opening from a closed browser lands on the last route or Home, not the playlist. This looks like a gap.

---

## 2. Screens

### Auth (screens/Auth.jsx)

**Purpose:** sign in, sign up with an emailed code, or sign in with a code (email, SMS or call).

**Views** (one card, Auth.jsx:71-185):
- Sign in / Create account segmented tabs (128-134).
- Code step (`CodeStep`, 232-349).
- Code chooser (352-421).

**Actions:**
- Show/hide password (153-158).
- Submit: `onSubmit(mode, form)`. Register calls `api.registerStart`, login calls `api.login` (App.jsx:741-747).
- If the result has `verification_required`, the code step opens with `resend_after` (Auth.jsx:51-53).
- "Sign in with a code instead" appears only if `api.authMethods()` reports `email_code` or `phone_code` (29-32, 173-178).
- Chooser: Email/Phone tabs when both are offered; "Email me a code"; "Text me" and "Call me" (`api.codeStart`).
- Code step:
  - 6 boxes with auto-advance, paste and autofill handling, Backspace goes back, arrow keys move.
  - Submits by itself once all 6 digits are in, with a guard against resending the same code (258-268).
  - Resend countdown defaults to 30 s.
  - A wrong code clears the boxes (252-256).
  - "Back" or "Password instead" returns.
- Verify calls `api.registerVerify` or `api.codeVerify`. Resend calls `api.registerResend` or `codeStart` again.
- The register form sends `display_name`, `email`, `password` (min 8) and `timezone: browserTimezone()`.

**States:**
- Busy spinner on the button.
- `auth-error`, re-keyed on each new error so the shake animation replays.
- "A new code is on its way." after a resend.

**Decor:** `Backdrop` (drifting orbs and a 36-bar equaliser), `Rotating` word every 2.4 s (MOMENTS list, 17-20), live logo.

### Home (screens/Home.jsx)

**Purpose:** a personal landing page. Sections appear only when they have real content.

**API calls:**
- `useMixes()`: `api.recommendations` + `api.daily` (mixes.js:36-61).
- `api.insights("7d")` → the latest `recap_months[0]` (Home.jsx:41-43).
- `api.regionalForYou()` (49-54).
- `api.recentItems()`, falling back to `api.recent()` (68-70).
- `api.browse({playableOnly, sort:"recent", limit:12})` (74-76).

**Sections, in order:**
1. Greeting by part of day plus `display_name` (116; messages.js:13-24).
2. "Turn on reminders" card. Shown if `pushState === "default"` and `tunemate.hideReminders` is not set. It has a close X (persisted) and "Enable notifications" (119-131).
3. "Up next": the nearest timed hobby with a countdown (`minutesUntil` / `formatGap`), plus "Open playlist" (93-96, 133-161).
4. "Made just for you": MixCards in a `.mix-row`. Subtitle comes from `messageFor("madeForYou")`, or reads "personalisation is off" (163-172).
5. If `mixes.reco.needs` is set: a notice with "Tell us what you like" → Profile (173-180).
6. "Jump back in": up to 8 tiles. Track tiles play the recent songs with context `{kind:"recent"}`. Item tiles navigate to `item.link`, with an icon by `item.icon` (182-201). While loading it shows "Loading your recent plays".
7. "Daily mixes" (203-211).
8. Recap button "Your <Month> in Music" → insights/<month> (213-224).
9. "Based on your hobbies": a grid of hobby Cards. Long-press and drag to the bin deletes the hobby (`useDragToBin`). "Add hobbies" link (226-253). Empty state: "Describe my routine" (255-269).
10. Regional sections from for-you: tiles that play the section, plus "Show all" → regional or regional/<code> (271-286).
11. "Explore India" banner (288-297).
12. "Fresh in the catalogue": 6 Cards, each with a hover play button (299-321).
13. "Browse by activity": the first 6 ACTIVITIES as gradient tiles → mood (323-345).
14. "Your library": a Liked Songs card plus 5 playlists (347-371).

**Display order:** regional and fresh rows use `orderForDisplay`, with `usedLeads` seeded from `mixLeads` and recomputed every 4.5-hour slot (82-92). `useNow()` ticks every 15 s.

### Search / Browse / Genre (screens/Search.jsx, screens/Browse.jsx)

**Routing:** with an empty query and no genre, `SearchResults` renders `Browse` (Search.jsx:31-41).

**Results** (Search.jsx:43-156):
- `useEntryState`, kept per history entry: `genre`, `sort` (recent / title / artist), `playable` (default true).
- `api.searchAll(q, 6)` runs for 2+ characters and gives the "also" chips: your playlists, then genres (62-69, 104-115).
- `api.browse` loads pages of 50 and resets on any change; "Load more" appends (71-90, 147-153).
- On a genre page, `api.genres(12)` gives the genre chips row (`.chips.swipe`).
- Uses PlayBar and TrackList with `onAddTo`.
- States: `Loading "Searching"`, Empty "Nothing matched", warn notice.

**Browse** (Browse.jsx:141-201):
- "Regional" section via `RegionalByLanguage`:
  - Calls `api.regionalOverview()`. Languages with tracks are listed, with `zxx` sorted last.
  - The selected language is entry state (`lang`).
  - Calls `api.regionalTracks({language, limit:20})`, keeps playable tracks and orders them for display.
  - Both rows are `HScroll`. Tapping a song plays the row. "See all" → regional//<lang>.
  - The section is hidden if there are no languages (63-139).
- Moods: 7 tiles (28-36). Activities: 9 tiles, each showing its mood (40-50).
- Genres: `api.genres(5)`, with hue `(index*37)%360`.

### MoodView (screens/MoodView.jsx)

- Calls `api.moodTracks(mood, 50)` and applies `orderForDisplay` (19-25).
- The eyebrow says "Mood" when `mood === label`, otherwise "Activity".
- Has a "Categories" back button, PlayBar and TrackList.
- States: loading "Scoring the catalogue", empty, error.

### Mix (screens/Mix.jsx)

- `findMix(useMixes(), "reco:key" | "daily:key")`.
- Missing mix: shows Loading while the mixes load, otherwise Empty "This mix isn't here today" with "Back to Home" (19-27).
- Hero uses a `MixCover` mosaic. Then PlayBar and TrackList with:
  - `noteFor`: a reason chip that opens `WhySheet`.
  - `onNotForMe`: a thumbs-down per row that calls `notForMe`, which removes the song from every mix at once (mixes.js:80-87).

### Recommendations / AI (screens/Recommendations.jsx)

- Empty: "Tell TuneMate about your week" with "Describe my routine" (31-49).
- Buttons: "Add more hobbies" (→ input) and "Regenerate all", which calls `api.refreshPlaylist` for every hobby playlist and then reloads (App.jsx:283-295).
- Grid of hobby Cards: mood, start time and countdown. Long-press and drag to the bin deletes the hobby (20-29, 77-88).

### HobbyPlaylist (screens/HobbyPlaylist.jsx)

- Tracks are shuffled for display per 4.5-hour window (23-24).
- Hero cover: the first real artwork, otherwise the playlist cover (25-26).
- Notice "From your own words: <source_sentence>" (60-67).
- PlayBar extras:
  - "Refresh picks": `api.refreshPlaylist(id)` (App.jsx:312-322).
  - "Delete": opens Confirm, then `deleteHobby`, which calls `api.deleteHobby`, goes back to ai, reloads and shows a toast (App.jsx:341-351).
- Empty: "This playlist came back empty".

### Library (screens/Library.jsx)

- Cards: Liked Songs (count), Downloads (count on this device), Recorded Songs, then your playlists.
- Empty state: "Create playlist" and "Browse music".
- No API calls. Data comes from props.

### LikedSongs (screens/LikedSongs.jsx)

- Calls `api.likes()` and re-fetches whenever `likedCount` changes (18-22).
- Gradient heart hero. TrackList with the `liked_at` column.
- Empty: "Songs you like will live here" with "Browse music".

### UserPlaylist (screens/UserPlaylist.jsx)

**Loads with** `api.myPlaylist(id)`.

**Actions:**
- **Cover:** tap the hero cover to pick a file. It opens ImageCrop (400 px), then `api.updatePlaylist(id, {cover_image})` (149-160, 266-273).
- **Edit:** inline name (max 120) and description (max 500), saved with `updatePlaylist` (162-177, 276-301). "Use song artwork" sends `cover_image: ""` and appears only when the cover is a `data:` URL (225, 290-295).
- **Add songs:** opens the AddSongs sheet (229-235).
- **Share:** opens ShareDialog.
  - Make a link: `api.sharePlaylist`.
  - Copy: clipboard, falling back to selecting the text.
  - Stop sharing: `api.unsharePlaylist` (21-115).
  - The button shows a link icon and "Shared" once a share token exists.
- **Delete:** Confirm "This can't be undone." → `api.deletePlaylist`, then `onChanged`, then `go("library")` (207-216, 248-256).
- **Remove a row:** `api.removeFromPlaylist` (179-189).
- **Reorder by drag or keyboard arrows:** optimistic. It calls `followReorder` so the play queue follows, then `api.reorderPlaylist`, and rolls back on error (191-205).

**States:**
- Load error with no playlist: only a notice.
- Loading.
- Empty: a big "+" button and "Add songs".

### SharedPlaylist (screens/SharedPlaylist.jsx)

- Public shell with a brand link and "Open my library" or "Sign in or create an account" (`href="#/"`).
- Calls `api.sharedPlaylist(token)`. A 404 shows "This playlist is no longer shared…" (22-31).
- Read-only TrackList: no hearts, add, reorder or download buttons.
- Signed-in visitors get "+ Save a copy": `api.createPlaylist({name, description:"Saved from <owner>", track_ids})`, then navigates to the copy (33-48).
- Signed-out visitors get a "Try TuneMate" pitch.
- `<Player />` is rendered with no `onExpand`, so the full-player buttons do nothing and the panel toggle is hidden (132).

### Regional (screens/Regional.jsx)

**API calls:**
- `api.regionalOverview()`. On a state page, also `regionalOverview("IN", code)` for facet chips that count only that state (114-127).
- `api.regionalTracks({region, language, style, q, limit:40, offset})`, guarded against stale responses with a request counter (73-96).

**Behaviour:**
- When browsing (no search), the list is shuffled for display per window and per offset. Search results keep the server's order.
- Search box: `useEntryState("search")`, debounced 250 ms. On the India page it also matches state names, shown as a "States" HScroll (110-111, 135-140, 196-219).
- Language chips change the route (history steps). Style chips are entry state (106-109, 207-208).
- "States and union territories" row: only states with tracks, sorted by count then name. Shown only on the India page with no filters (148-153, 221-232).
- Songs header: Play all, Shuffle (random start index), DownloadAllButton (for the loaded songs only), TrackList, Load more (234-271).
- A stale state code with no tracks redirects to `regional` via `setTimeout` inside render (171-174).
- States: overview error (full notice), Loading, Empty "Nothing matches".

### Downloads (screens/Downloads.jsx)

- Lists `downloads.list()`, newest first (16).
- `navigator.storage.estimate()` gives a free-space hint (21-29).
- Offline banner with "Try again" when `onRetry` is given (48-58). Shows "Downloading N songs…" while saves run.
- TrackList is read-only when offline, with a remove-download "−" on every row (`removeAlways`).
- "Remove all downloads" opens Confirm, then `downloads.removeAll()` (91-106).
- Empty-state text differs online and offline.

### Notifications (screens/Notifications.jsx)

- Calls `api.notifications()` and reports the unread count to the shell (32-36).
- Tapping a row marks it read optimistically (`api.readNotification`) and navigates to `n.link` (38-45).
- "Mark all read" calls `api.readAllNotifications` (47-51).
- Icons by kind: mixes, daily, reminder, recap, playlist, account (14-15).
- Relative times: "Just now", "N min ago", "N h ago", then a date.
- Empty: "Nothing yet".

### Insights (screens/Insights.jsx)

**Overview** (134-265):
- Period chips 7d / 30d / Year / All, kept as entry state.
- Calls `api.insights(period)` and `api.preferences()`. If personalisation is off, a notice explains why: minor, or turned off.
- Recap cards: up to 6, only for "all".
- Stats: listened time, plays, distinct songs, active days.
- Top songs: tap to play, disabled if not playable. Top artists.
- Charts (SVG bars with an `aria-label` summary): by hour (labels every 6), by weekday, month by month (only if more than one month).
- Shares for Genres, Languages and States, with a note about untagged time.

**Recap** (267-333): calls `api.recap(month)`. A 404 shows "There isn't enough listening that month…". Shows a facts grid, "New to you" artists, top songs, and an hour chart.

### HobbyInput (screens/HobbyInput.jsx)

- Textarea with a 5000-character limit and counter. Analyse is enabled from 5 characters.
- 6 example chips append sentences (17-24, 87-94). Tips list.
- The error shown is the object form of the shell's `problem` (title + message).
- The text is never cleared on failure.
- Analyse calls `api.analyze(text)`:
  - No hobbies → "We could not find any hobbies in that."
  - `TIMEOUT` → "That took longer than usual."
  - `OFFLINE` → offline kind (App.jsx:240-268).

### Review (screens/Review.jsx)

- One editable card per hobby: activity text, mood select (MOODS), start and end time inputs, day chips. Choosing all 7 days collapses to `DAILY`; an empty selection becomes `DAILY` (36-41).
- Shows the source sentence and an "Edited: fields" tag. "Remove" per card.
- Lists unresolved sentences and `processing_ms`.
- Counts corrections. Edge case: it compares by index, so removing a card shifts the comparison (148-151).
- Confirm calls `api.confirm(hobbies, rawText)`, then `reloadHobbies`, then `go("ai")` (App.jsx:270-281).
- If every hobby is removed, Confirm is disabled and an empty message appears.

### Profile (screens/Profile.jsx, screens/ProfilePreferences.jsx)

**ProfileMenu** (top bar, Profile.jsx:36-80):
- Avatar button opens a menu with Profile, Your library, Liked songs and Sign out.
- Closes on a click outside or Escape. It is not part of history and Back does not close it.

**Profile page:**
- **Avatar:** camera badge or "Add/Change photo" opens ImageCrop (round, 256 px), then `api.setAvatar`. "Remove photo" calls `api.removeAvatar` (107-122, 151-195).
- **Name:** inline edit with a 80-character limit, saved with `api.updateMe({display_name})` (127-139, 166-181).
- **Stats grid:** Liked, Playlists, Hobbies, Recently played (from `api.recent().length`). Each one navigates (124, 142-147, 199-207).

**ProfilePreferences:**
- Loads `api.reference()` and `api.preferences()`.
- Rows (age group, location, languages, genres, regional styles, artists, listening times and contexts), each with "Edit" that opens Onboarding in edit mode at a given step (ProfilePreferences.jsx:58-76, 130-134).
- Listening time summary.
- **Privacy:**
  - Personalisation switch: `savePreferences({personalisation_on})`, which also pauses or resumes the listening tracker. Disabled for minors (78-81, 196-201).
  - Clear history: Confirm → `api.clearListening` + `forgetMixes()`.
  - Reset recommendations: Confirm (not styled as dangerous) → `api.resetRecommendations` + `forgetMixes()`.
  - Remove profile details: Confirm → PATCH with the `CLEARED` payload (38-41, 95-153).

**Reminders section** (Profile.jsx:267-342):
- A device row whose text depends on `pushState` (granted / default / denied / update-app / unsupported), with "Turn on" or "Turn off".
- Each timed hobby has a switch: `api.patchHobby(id, {notifications_on})`, then a reload and a toast.
- Empty: "Add a hobby".

**Settings:**
- Timezone select from 11 zones, plus the user's own if missing. Saved with `api.updateMe({timezone})`.
- `PhoneSetting`, shown only if `authMethods.phone_code`: enter number → Text me / Call me (`api.phoneStart`) → 6-digit code (`api.phoneVerify`) → Remove (`api.phoneRemove`) (347-436).
- Sign out.

### Onboarding (screens/Onboarding.jsx)

**When it shows:** as an overlay over the Workspace while `!user.onboarding_completed` (App.jsx:519-525).

**Steps** (STEPS, 25):
1. About you: name, age group cards, state (SearchPick), city.
2. Your music: languages (multi SearchPick, order matters), genre chips, regional style chips, artists (free text, max 20, de-duplicated ignoring case).
3. When you listen: time cards with icons and hints, context cards.

**Behaviour:**
- Loads `api.reference()` and `api.preferences()`, and resumes at `onboarding_step` (184-197).
- **Next:** step 0 saves the name first (`api.updateMe`). Every step sends `savePreferences({...fields, onboarding_step, complete on last})` (242-252).
- **Skip:** saves only the step position. **Skip for now:** `complete:true`, finish (255-268).
- The final "You're all set" screen has a live logo and "Start listening" (358-380).
- Under-18 note (289-295).
- `onDone` with `personalisation_effective === false` pauses the tracker (App.jsx:523).
- **Edit mode:** single step, Save or Close, never touches `onboarding_step`.

### Record (screens/Record.jsx) and RecordedSongs (screens/RecordedSongs.jsx)

**Record phases** (Record.jsx:15-23): `loading`, `idle`, `starting`, `countdown`, `recording` ⇄ `paused`, `processing`, `review`, `saving`, `saved`, `error`.

**On mount:**
- Calls `api.recordings()` for limits and the saved count (fallback limits at 25-26).
- Restores an IndexedDB draft (`tunemate-record` / `drafts` / key `current`, per owner; record/library.js:10-51). A finished draft goes straight to review. A raw draft is re-processed (328-341).

**Start** (416-441):
- Checks `micSupported()` and pauses TuneMate playback.
- `openMic()` with echo cancellation, noise suppression and AGC off (recorder.js:32-54).
- Optional 3-second countdown, stored as `tunemate.record.countdown` (27, 567-574).
- Mic errors map to `MIC_HELP` (denied, no-mic, busy, unsupported, failed).

**Recording:**
- MediaRecorder at 128 kbps, with a live level fed to a canvas waveform.
- Auto-stops at `max_minutes`.
- Pauses when the tab is hidden or the mic is muted. Finishes when the track ends (recorder.js:61-168; Record.jsx:388-414).
- Page title becomes "● Recording · TuneMate".
- Controls: Discard (Confirm), Stop, Pause/Resume.
- `BackGuard` (`useDismiss`) makes Back stop and keep the recording, or cancel the countdown (50-55, 528-530).
- Leaving the screen mid-recording stops it and saves a raw draft (342-356).
- Recordings shorter than 1 s are refused.

**Processing** (process.js:58-97):
- Decode → original re-wrapped as Ogg Opus when possible → clean in a Web Worker (denoise, EQ, compress, trim, loudness to -14 LUFS) → encode.
- Progress ring and step list. "Silent" and "too-big" errors. "Try cleaning again".

**Review:**
- Title field. Compare player switching Cleaned/Original at the same moment, offset by the trim.
- Clickable waveform with arrow-key seek. Pauses the main player when previewing (140-216).
- Summary chips (218-246).
- Save:
  - Checks the quota. If both versions don't fit, saves only the preferred one; if that doesn't fit either, shows an error.
  - `api.createRecording` → `api.uploadRecording` per version via XHR with progress (api.js:283, 290-309).
  - On failure, deletes the half-created recording and keeps the draft (464-520).
- Re-record and Delete each go through a Confirm.

**Saved:** "Open Recorded Songs" and "Record another".

**RecordedSongs:**
- Calls `api.recordings()`. Hero shows count, total duration and used/quota.
- PlayBar (no download) with a "Record" button. Custom rows with an equaliser on the current one; tapping a row plays it.
- `toTrack()` turns a recording into a playable track with `id:"rec:<id>"`, `kind:"recording"` and a signed `audio_url` (record/library.js:107-125).
- "More" sheet menu: Play, Rename (NameDialog → `api.editRecording({title})`), "Play the other version" (`editRecording({preferred})`), Details dialog (sizes, mimes, Summary), Delete (Confirm → `api.deleteRecording`) (22-71, 205-223).
- States: error notice with "Try again", loading, Empty "No recordings yet" with "Record a song".

---

## 3. Overlays, dialogs, sheets and popups

`Overlay` (components/Bits.jsx:121-130) portals to `document.body`, adds `body.modal-open` (which stops `.main` scrolling, styles.css:1169, and blocks the edge swipe), and registers `useDismiss(onDismiss)`.

| Overlay | File:lines | Opened by | Back / dismiss behaviour |
|---|---|---|---|
| `Confirm` | Bits.jsx:96-116 | HobbyPlaylist delete, UserPlaylist delete, Downloads remove all, Preferences (history / reset / details), Record (discard / delete / rerecord), RecordedSongs delete | Overlay `onDismiss=onCancel`; backdrop click cancels |
| `NameDialog` | Bits.jsx:134-166 | "Create Playlist" (sidebar, Library), Rename recording | `onCancel`; "Give it a name" validation; shows the server error; busy "Saving…" |
| `AddToPlaylist` | components/AddToPlaylist.jsx:10-140 | Row "add to playlist" button (wide screens only, `only-wide`) → shell `adding` (App.jsx:599-602) | Not wrapped in `Overlay`. Back reaches it through the `.scrim` fallback `closeScrim`, which clicks the backdrop (navigation.js:100-109, 218-222). The edge swipe is not blocked while it is open, because `modal-open` is not set |
| `AddSongs` sheet | components/AddSongs.jsx:10-122 | UserPlaylist "Add songs", or `/add` after create | Overlay; bottom sheet on phones (`.sheet-scrim`). Multi-select, songs already in the playlist are disabled, debounced `api.browse({playableOnly})`, Load more, "Add N songs" |
| `ImageCrop` | components/ImageCrop.jsx:13-117 | Playlist cover (square, 400 px), profile photo (round, 256 px) | Overlay. Drag to pan (blocks the edge swipe through `.crop-frame`), zoom slider 1-3×. JPEG output; quality drops from 0.86 while the result is over 380 KB |
| `WhySheet` ("Why this song?") | components/MixParts.jsx:65-125 | Reason chip in Mix rows | Overlay. Factor bars, "Not for me" (closes), "More like this" (`api.recommendationFeedback(id, "more_like_this")`) |
| `ShareDialog` | screens/UserPlaylist.jsx:21-115 | "Share" | Overlay |
| Onboarding (first run) | screens/Onboarding.jsx:384-434 | Workspace when not complete | Overlay with `onDismiss` = previous step, or `null` on step 0. A null dismiss means Back is swallowed and never leaves the app (navigation.js:79-83) |
| Onboarding (edit) | same | Profile "Edit" | `onDismiss=onClose` |
| "All set" screen | Onboarding.jsx:358-380 | Finishing onboarding | Overlay `onDismiss=onDone` |
| Notify prompt "Get hobby reminders?" | App.jsx:527-542 | 900 ms after load, if onboarding is done, `pushState==="default"` and `tm-notify-later:<uid>` is not set (186-200) | Overlay. "Not now" sets the key (cleared on sign-out, so the prompt comes back at the next sign-in). "Enable notifications" runs `enableReminders` |
| Recording menu (sheet) / Details | screens/RecordedSongs.jsx:22-71 | "More" | Overlay |
| Record `BackGuard` | Record.jsx:50-55 | While recording or counting down | `useDismiss` only, no visual |
| Queue popup (mini player) | components/Player.jsx:126-135 | Queue button (desktop) | Not an Overlay or scrim, so Back does not close it. X to close |
| Sleep timer menu | Player.jsx:27-48 (SleepMenu), used at 136 and FullPlayer.jsx:107 | Moon button | Not in history. Choices: 15/30/45/60 min or end of track (Player.jsx:14-20), plus "Turn off timer" |
| Profile menu | Profile.jsx:36-80 | Avatar | Closes on a click outside or Escape; not in history |
| Full-screen player | components/FullPlayer.jsx | Mini player left half or Maximize button | A history entry (`useHistoryOverlay("player")`, App.jsx:89-90); Escape and the chevron close it |
| Drag-to-bin layer | components/DragToBin.jsx:95-106 | Long press (420 ms) on a hobby card on Home or AI | Blocks the edge swipe (`.bin-layer`) |
| DownloadButton "why" bubble | components/DownloadButton.jsx:31-44 | Tapping a disabled download in the players | Disappears after 3.2 s |
| Toast | App.jsx:592-597 | `showToast` | 4.5 s, tap to dismiss |

---

## 4. The player

**Engine:** player/PlayerProvider.jsx. One `<audio>` element at the root, never unmounted (515-547).

### Queue model
- `queue` holds the tracks. `order` is a permutation of indices. `cursor` is a position in `order`. `context` is `{kind, id, name, hobbyId}` (43-46).
- `track = queue[order[cursor]]` (64-66).

**`playTracks(tracks, start, meta)`** (166-182):
- Drops tracks without `audio_url`. If nothing is left, shows "Nothing here can be played yet".
- Starts at the same track id as the request, even after filtering.
- Respects the current shuffle state.

**Other queue operations:**
- `playNow` (197-199).
- `addToQueue`: de-duplicated, appended (201-211). Not wired to any UI (no caller found).
- `jumpTo(queueIndex)` (303-306).
- `moveInQueue(from, to)` for drag reorder in "Up next"; the cursor follows the playing song (292-301).
- `clear()` (308-312). No UI caller found.
- `followReorder(meta, tracks)`: when the playlist being played is reordered (and shuffle is off), the queue adopts the new order and the cursor stays on the current song (186-195).

### Transport
- `next` moves by +1. At the end it wraps only with repeat-all, otherwise it stays (214-223).
- `previous` restarts the track if more than 3 s in, otherwise steps back (225-234).
- `toggle`: play errors other than `AbortError` show "Playback unavailable" (236-252).
- `seek` (254-259).
- `setVolume` persists to `tunemate.volume` (default 0.9; 51-54, 261-265). Muted is a separate flag.

### Shuffle and repeat
- `shuffled(count, first)` keeps the current track first and Fisher-Yates the rest (29-38).
- Turning shuffle off restores catalogue order and keeps the current track (267-283).
- `PlayBar` "Shuffle" turns shuffle on and also pre-shuffles the list before `playTracks` (Bits.jsx:182-196).
- Repeat cycles off → all → one (285-288).
- Repeat-one uses `audio.loop`, unless the sleep timer is set to end of track (414-418).
- `onEnded` calls `next()` unless repeat-one (531-540).

### Sleep timer
- `{mode:"minutes", endsAt, minutes}` or `{mode:"track"}` (60-62, 341-346).
- Ticks every second to update `sleepLeft`. At 0 it fades out over 4 s (20 steps × 200 ms), pauses, and restores the volume (322-362).
- End-of-track mode: `onEnded` clears the timer and stops (533-537).
- The mini player shows an `m:ss` countdown or "end"; the full player shows "end of track" (Player.jsx:117-122; FullPlayer.jsx:99-106).

### Likes
- `likedIds` Set, loaded with `api.likes()` (134-141).
- `toggleLike` is optimistic, calls `api.like` or `api.unlike`, rolls back on error, and signs out on 401 (143-161).
- `LikeButton` (components/Motion.jsx:12-45):
  - Shown only for numeric ids, so recordings are excluded.
  - `stopPropagation` so a tap does not also play the row.
  - Heart-pop animation, re-keyed on each like.
- Sidebar Liked count uses `likedCount`.

### Media Session
- Sets `MediaMetadata`: title, artist, album = genre or "TuneMate", 300×300 artwork.
- Action handlers: play, pause, nexttrack, previoustrack (453-474).

### Android native player (player/native.js)
- `nativePlayer()` uses `window.Capacitor.nativePromise("NativePlayer","update",{playing,title,artist,cover})` (476-485).
- Remote actions (toggle, next, previous, pause) from `addListener("NativePlayer","remote")` (487-497).

### Keyboard shortcuts (364-403)
- Ignored when Ctrl, Meta or Alt is held, or focus is in an input, textarea, select or contenteditable.
- Space: play/pause. Shift+→ / Shift+←: next / previous. → / ←: seek ±5 s. M: mute.
- FullPlayer adds Escape to close (FullPlayer.jsx:32-36).

### Track start effect (420-450)
- Runs on `[track.id, source]`: reset position, then `listening.begin()` + `flush()`, unless the track is a recording, which calls `listening.stop()`.
- `audio.load()` then `play()`. On success it calls `api.logPlay(id)` (not for recordings).
- `NotAllowedError` shows "Press play to start". `onError` shows "Playback unavailable - skipping" and calls `next()` (541-545).

### Listening events (player/listening.js; wiring at PlayerProvider.jsx:101-131)
- A play runs from `begin` until the next track, the end, or `stop`. Only real playing time is counted: timeupdate steps of 3 s or less, so seeks don't count (156-173).
- Outcome:
  - `complete` when the track ends.
  - `skip` if under 30 s.
  - `partial` otherwise.
  - `stopped` on page hide, sign-out or unmount.
  - Plays under 1 s are dropped unless complete (113-133).
- Repeat-one loops are detected when time jumps from the end back to near 0 (164-172).
- Event shape: `client_id` (UUID), owner (JWT `sub`), `track_id`, `started_at`, `seconds`, `outcome`, `context` (`contextKey` such as `hobby:12`), `offline` (76-84, 121-130).
- Queue in localStorage `tm-listen-queue`, max 500, batches of 100, one upload in flight at a time. Each account only sends its own events. Owner is stripped before sending (178-205).
- `api.sendListening(events, {keepalive})`. If the server answers `reason:"personalisation_off"`, the tracker pauses and drops this owner's queue (190-193).
- Flush happens on mount, every 60 s, on `visibilitychange` to hidden (keepalive), on `pagehide` (stop + keepalive flush), and on `online` (PlayerProvider.jsx:108-131).
- `pause()` / `resume()` are driven by Preferences and Onboarding.

### Offline playback (PlayerProvider.jsx:67-96)
- When a track starts, the provider decides once whether it is saved locally (the `plan` ref). If it is, `downloads.audioUrl(id)` gives a blob URL. If that fails, it falls back to streaming. Downloading or removing a song mid-play does not restart it.
- Downloads store (offline/downloads.js):
  - IndexedDB `tunemate-offline`, stores `meta` (indexed by owner) and `audio`. Key `<owner>:<trackId>`.
  - Streaming fetch with progress, content-type check, cover saved as a blob or `data:` URL, `navigator.storage.persist()` asked once.
  - `saveAll` runs one at a time and stops on a quota error. `cancel`, `remove`, `removeAll`. `list()` is newest first with `playable:true` and `offline:true`.
  - Only `downloadable` tracks with an `audio_url` are allowed (151-156).

### Mini player (components/Player.jsx:110-219)
- The left half (cover, title, artist, or the problem text) opens the full player. Like button.
- Middle: shuffle (dot when on), previous, play/pause (icon swap animation), next, repeat (Repeat1 icon when repeat-one). Seek slider with times.
- Right: sleep, queue popup, mute, volume slider, now-playing panel toggle, maximise.
- Phones (≤700 px): only the cover/title, like, and the transport row. Seek and the right group are hidden (styles.css:1027-1030).
- Hidden entirely when there is no track; the shell gets class `no-player`.

### Full player (components/FullPlayer.jsx)
- Blurred cover backdrop, "Playing from <context.name>".
- Art view or queue view toggle (QueueList, drag reorder).
- Download button that shows why when unavailable. Like.
- Seek, controls, sleep timer.
- Slides up on open. Close plays a 260 ms slide-down, then unmounts (27-30).
- Closes itself if the track disappears (38).

### Now-playing panel (components/NowPlayingPanel.jsx)
- Desktop only (hidden ≤1180 px). Shown when there is a track and `panelOpen`, which starts true (App.jsx:116, 501).
- Big art, title, artist. Like or "Your recording · version". Download.
- Facts: Artist, Genre, Length, Credit (licence attribution), Playing from.
- "Next up": the next 3 in order (21-22).

### Drag reorder (useDragReorder.js)
- Pointer events, not HTML5 drag and drop.
- Handle: grabs immediately. Row: long press of 380 ms on touch only, cancelled by an 8 px move. 14 ms vibration.
- Drop slot = the number of rows whose midpoint is above the pointer.
- Auto-scrolls within 70 px of the scroll container's edges.
- `body.is-dragging` is set while dragging (blocks the edge swipe).
- The release click is suppressed for 120 ms. The context menu is prevented.
- Used by TrackList (`onReorder`; plus keyboard ↑/↓ on the grip, TrackList.jsx:85-92) and QueueList.

### Other track-list behaviour (components/TrackList.jsx)
- Tapping anywhere on a row plays the list from that row. Taps on buttons, links or inputs inside the row are ignored, and so is the release after a drag.
- Enter or Space plays the row.
- Rows without audio are dimmed, labelled "No audio" on wide screens, and have no play control.
- Row cascade delay comes from `--i`.
- Shows a "downloaded" badge.
- Actions column width is computed from the number of buttons.

---

## 5. Navigation behaviour (navigation.js)

**History position** (120-177):
- Every entry gets `history.state.idx`. The first entry is stamped `{idx:0}`.
- On `hashchange`:
  - An unstamped entry is new: `idx = previous + 1`, `replaceState`, direction `forward`.
  - A stamped entry is a return: `idx = state.idx`, direction `back` if the index went down, otherwise `again`.
- `LAST_IDX` is mirrored to sessionStorage.
- `replace()` changes the hash with no new entry and direction `replace`. It is used by search typing (190-201).

**Overlays in history** (`useHistoryOverlay`, 250-281):
- `open()` pushes `{idx+1, overlay:"player"}` on the same URL.
- `close()` calls `history.back()` if the current entry is the overlay.
- `popstate` opens or closes registered overlays to match `state.overlay`. Moving forward onto a player entry with no track steps back past it (159-169, 254-265).

**Dismiss stack** (79-97, 212-217):
- A module-level `dismissers` array. The top entry closes first.
- An Overlay with `onDismiss=null` registers a no-op, so Back is used up.
- Fallback: the last `.scrim` gets a synthetic backdrop click. If it is still there one tick later, a button whose text or aria-label matches `close|cancel|not now|skip|done|no` is clicked (100-109, 218-222).

**`back(fallback="home")`** (207-240):
- A debounce (`BACK_GAP` = 300 ms) ignores a second report of the same gesture.
- Then, in order:
  1. Close the top popup.
  2. If `idx > 0`, `history.back()`.
  3. If not on the fallback screen, `replaceState({idx:0}, "#/<fallback>")` with direction `back`.
  4. Otherwise return `false` (root with nothing behind).

**Android Back** (App.jsx:74-84):
- `Capacitor.addListener("App","backButton")` → `back("home")`.
- If that returns false (Home at idx 0), calls `nativePromise("App","minimizeApp")`. The app goes to the background and music keeps playing.

**Edge swipe** (useEdgeSwipe.js):
- A touch must start within 28 px of the left edge.
- It cancels on mostly vertical movement (more than 12 px and dy > dx). It activates when dx > 10 and dx > 1.3·|dy|.
- A round arrow follows the finger and gets the class `ready` at 76 px. Releasing when ready calls `back("home")`.
- `preventDefault` stops scrolling while active.
- Blocked when:
  - `body.modal-open` or `body.is-dragging` is set, or `.bin-layer` exists.
  - The touch starts on `input[type=range]`, `.crop-frame`, `.grip`, `select` or `textarea`.
  - The touch is on a row (`.no-swipe`, `.chips`, `.swipe`, `.hs-track`, `.mix-row`, `.tiles`) that can still scroll left (`scrollLeft > 2`).

**Scroll memory** (`useScrollMemory`, 288-337; used at App.jsx:68):
- Records `.main` scrollTop per `entryKey` (`idx|hash`) during capture-phase scroll events. Saves to sessionStorage `tm-scroll` after 250 ms, keeping the 60 most recent entries.
- On a route-key change: direction `back` or `again` restores the saved position, retrying every 60 ms for up to 2.5 s while content loads. A touch or wheel by the user stops it. Any other direction scrolls to the top.

**Entry state** (`useEntryState`, 343-349):
- sessionStorage `tm-entry:<idx|hash>:<name>`.
- Used for Search (genre, sort, playable), Browse (lang), Regional (style, search) and Insights (period).

**Last-route restore** (29-57, 111-117):
- Each hash change writes `tm-last-route` to localStorage, except `#/`, empty, and `#/shared/*`.
- On startup with an empty hash, `replaceState({idx:0}, saved)` restores it. Back from there falls back to Home, because of step 3 in `back()`.
- Cleared on sign-out.

**What happens at root:** Home at idx 0 makes `back()` return false. Android minimises; on the web nothing happens. Opening the app straight onto an inner screen means the first Back swaps it for Home in place, and the second Back reports root.

**Page keying** (App.jsx:578-581): `.page` is keyed per route, so each screen remounts and replays its entrance animation. Search is keyed `"search"` so typing does not remount it. `data-dir` drives the phone slide direction.

---

## 6. Animations and micro-interactions

**Launch intro** (intro.css; frontend/index.html:22-39):
- Equaliser bounce on the logo, a grin, a zoom, then fade out after 1 s.
- Plays once per session (sessionStorage `tm-intro`). The element is removed at 1.5 s.

**Live logo:** looping bars on the Waking screen, Auth and onboarding done screen (styles.css:144-147).

**Auth** (screens/auth.css): drifting orbs, equaliser backdrop, rotating word slide-up, card-in, view-in, segmented pill slide, button sheen, error shake, code badge pop, digit pop, a "checking" bounce on the boxes while verifying.

**Page and list motion** (motion.css):
- `.page` rise animation (28). On phones, forward slides in from the right and back from the left (246-257).
- Track rows cascade at 22 ms per row (37).
- Grid, cats, tiles, stats and review cards stagger (38-47).

**Press feedback** (motion.css:49-70): scale on press for buttons, chips, cards, tiles, tabs and queue items. Category tiles lift on hover. Cards deepen their shadow and raise the play button on hover (motion.css:62-67; styles.css:314-323).

**Player and buttons:**
- Tab icon bounce (73).
- Dialogs: scrim fades in, modal pops in. Queue and sleep popups pop in (75-78).
- Equaliser beside the playing row, frozen when paused (80-88).
- Dot under active toggles (90-95).
- Heart pop (15-21, 34).
- Art-in and text-in on track change (mini and full player). Play/pause icon swap rotates in.

**Full player:** sheet up and down, backdrop zoom-in, blurred art backdrop (175-183).

**Phone sheets:** AddSongs and the recording menu slide up from the bottom on phones (styles.css:1153-1162).

**Toast:** slides in, no fade-out (styles.css:897-918).

**Drag to bin** (styles.css:1216-1252; DragToBin.jsx):
- Lifted card dims. The ghost tilts and follows the finger and shrinks over the bin.
- Bin grows and turns red. Drop animation shrinks and spins.
- Vibration: 18 ms on lift, `[12,40,24]` on drop.

**Edge-swipe arrow:** scales with the pull and turns to the accent colour when ready (styles.css:1254-1263).

**Download ring:** progress ring with an X to cancel (DownloadButton.jsx:13-24; styles.css:1273).

**Onboarding:** fade in, step slide, progress bar width transition, card tick pop.

**Record** (record/record.css):
- Breathing orb ring, countdown number pop, blinking REC dot, live canvas waveform.
- Spinning step pip, progress ring, upload bar, done check pop. Background tint changes while live.

**HScroll:** hover arrows appear only on the side that has more content; mouse drag-scroll suppresses the click.

**Reduced motion:** a global near-zero duration (styles.css:1051-1056; motion.css:240-243, 255-257), with per-file overrides.

**Covers:** a broken `<img>` is swapped for `FALLBACK_COVER` through a capture-phase listener (cover.js:17-24). Generated SVG art fills in missing covers (art.js).

---

## 7. Feature list

### Hash router with real history
- **What it does:** turns `#/name/id/extra` into a route. `go()` avoids duplicate entries; `replace()` changes the address without a new entry; unknown names fall back to Home.
- **Where:** navigation.js:35-45, 120-243; App.jsx:62-68, 386-499.
- **Depends on:** `window.history.state.idx`, sessionStorage `tm-last-idx`.
- **User-visible entry point:** every navigation.
- **Existing tests:** navigation.test.jsx "going back through screens" (5 tests).
- **Rebuild notes:** keep numeric conversion of ids (hobby route checks `typeof route.id === "number"`). `#/regional//<lang>` relies on an empty id staying `""`. Popstate fires before hashchange; the index is only updated in popstate for same-address entries.

### Unified Back (Android, edge swipe, browser, in-app)
- **What it does:** closes the top popup first, then steps back, then replaces with the fallback; returns false at root. A 300 ms debounce stops one gesture going back twice.
- **Where:** navigation.js:77-117, 207-240; App.jsx:65-84.
- **Depends on:** Capacitor `App.backButton` and `App.minimizeApp`.
- **User-visible entry point:** Android Back, browser Back, in-screen Back buttons.
- **Existing tests:** navigation.test.jsx ("one gesture reported twice…", "opened straight onto an inner screen…", "Back closes an open popup first"); round3.test.jsx "Back with a popup open" (2).
- **Rebuild notes:** an undismissable popup must swallow Back. The `.scrim` fallback relies on button text matching close/cancel/not now/skip/done/no. Root on Android minimises; it must never close the app.

### Edge swipe back
- **What it does:** a swipe from the left edge with a following arrow that triggers back.
- **Where:** useEdgeSwipe.js:1-103; styles.css:1254-1263.
- **Depends on:** body classes `modal-open` and `is-dragging`, `.bin-layer`, row class names.
- **User-visible entry point:** touch gesture.
- **Existing tests:** navigation.test.jsx "the edge swipe" (4).
- **Rebuild notes:** keep the thresholds (28 / 76 / 10 / 12 px, ratio 1.3), the blocker list, and the rule that a row at scrollLeft 0 does not block the swipe.

### Full player as a history entry
- **What it does:** opening the full player pushes a same-URL entry; Back closes it and leaves the music untouched.
- **Where:** navigation.js:250-281; App.jsx:89-90, 587-589.
- **Depends on:** `history.state.overlay`.
- **User-visible entry point:** mini player left half, Maximise button.
- **Existing tests:** navigation.test.jsx "the full-screen player" (2).
- **Rebuild notes:** moving forward onto a player entry with no track must step back past it. Closing with the button must not leave an extra entry.

### Scroll memory and per-entry page state
- **What it does:** restores scroll position on return; restores filters and tabs chosen on a page.
- **Where:** navigation.js:283-349; used in App.jsx:68, Search.jsx:45-47, Browse.jsx:67, Regional.jsx:109-110, Insights.jsx:135.
- **Depends on:** sessionStorage `tm-scroll` (max 60 entries), `tm-entry:<idx|hash>:<name>`.
- **User-visible entry point:** going back to a page.
- **Existing tests:** navigation.test.jsx "page state per history entry" (2). Scroll restore is untested.
- **Rebuild notes:** retry for up to 2.5 s while content loads; the user's own touch or wheel stops the restore.

### Last-route restore
- **What it does:** reopens the last screen after Android kills the app.
- **Where:** navigation.js:29-57, 111-117; App.jsx:707-708.
- **Depends on:** localStorage `tm-last-route`.
- **User-visible entry point:** app relaunch.
- **Existing tests:** none found that target it directly.
- **Rebuild notes:** never remember `#/shared/*` or root. Clear on sign-out.

### Server wake / cold-start screen
- **What it does:** polls `/health` before any API call; shows "Waking up the server" after 1.5 s; offers downloads while waiting.
- **Where:** api.js:44-67; App.jsx:648-667, 693-700, 774-800.
- **Depends on:** `GET /health`, env `VITE_API_BASE`.
- **User-visible entry point:** app start.
- **Existing tests:** none.
- **Rebuild notes:** 150 s maximum; 90 s before auth calls.

### Offline-only app mode
- **What it does:** with no connection (or if chosen from the waking or down screen), the app shows only Downloads with the player.
- **Where:** App.jsx:614-645, 677-679, 765-775.
- **Depends on:** `navigator.onLine`, downloads IndexedDB.
- **User-visible entry point:** launch while offline; "Play your downloads".
- **Existing tests:** none for the shell (downloads module is tested).
- **Rebuild notes:** `onAuthError` is a no-op here. There is no router in this mode.

### Online/offline banner
- **What it does:** shows "You're offline. Downloaded songs still play." with a Downloads button.
- **Where:** App.jsx:566-572, 615-625.
- **Depends on:** `online`/`offline` window events.
- **User-visible entry point:** any screen except Downloads.
- **Existing tests:** none.

### Authentication (password, email-verified sign-up, code sign-in)
- **What it does:** see §2 Auth.
- **Where:** screens/Auth.jsx; App.jsx:715-763; api.js:130-158.
- **Depends on:** `/auth/register/start`, `/auth/register/verify`, `/auth/register/resend`, `/auth/login`, `/auth/methods`, `/auth/code/start`, `/auth/code/verify`; localStorage `tunemate.token`.
- **User-visible entry point:** signed-out root.
- **Existing tests:** none in the frontend.
- **Rebuild notes:** code boxes submit automatically with a guard against resubmitting the same code; a wrong code clears them; resend countdown comes from `resend_after`; the timezone is sent at sign-up.

### Session handling and sign-out
- **What it does:** a 401 or `SESSION_ENDED` code signs out with a reason; the token is cleared together with the API cache.
- **Where:** App.jsx:147-169, 702-713; api.js:13-30, 113-126.
- **Depends on:** localStorage `tunemate.token`, `tm-last-route`, `tm-notify-later:*`.
- **User-visible entry point:** profile menu, Profile, automatic.
- **Existing tests:** none.

### Home dashboard
- **What it does:** see §2 Home.
- **Where:** screens/Home.jsx:28-375.
- **Depends on:** `/me/recommendations`, `/me/daily`, `/me/insights?period=7d`, `/regional/for-you`, `/me/recent-items` (fallback `/library/recent`), `/catalogue/tracks`; localStorage `tunemate.hideReminders`.
- **User-visible entry point:** `#/`.
- **Existing tests:** none directly (pieces in displayOrder.test.js).
- **Rebuild notes:** sections render only when they have data. "Jump back in" item links are server-provided hashes.

### Time-based greeting and rotating section lines
- **What it does:** part-of-day greeting; one line per section that changes every 4.5 hours.
- **Where:** messages.js:13-72.
- **Depends on:** device local time.
- **User-visible entry point:** Home, Browse, Regional.
- **Existing tests:** displayOrder.test.js "greeting", "section messages".
- **Rebuild notes:** the boundaries are 5 / 12 / 17 / 21 h. The pick is seeded by `window:part:section`.

### 4.5-hour display shuffle
- **What it does:** each discovery section gets a seeded order per window. Up to 4 English songs with real covers lead; regional songs are spread through the rest; `usedLeads` stops the same song leading two sections.
- **Where:** displayOrder.js:1-118; used in Home.jsx:82-92, HobbyPlaylist.jsx:23, MoodView.jsx:23, Browse.jsx:87, Regional.jsx:83-85, mixes.js:27-31.
- **Depends on:** nothing stored.
- **User-visible entry point:** discovery lists.
- **Existing tests:** displayOrder.test.js (7 tests).
- **Rebuild notes:** never apply it to Liked, user playlists, shared playlists, search results, recent or downloads. Return a new array of the same objects.

### Generated song artwork and cover fallback
- **What it does:** every API track without a cover gets a seeded SVG (vinyl, waveform, equaliser, rings, hills); broken images are swapped for a note icon.
- **Where:** art.js:96-135; api.js:110; cover.js:1-24; main.jsx:7.
- **Depends on:** nothing.
- **User-visible entry point:** every cover.
- **Existing tests:** art.test.js (7).
- **Rebuild notes:** `isRealArt` treats `data:` URLs as not real. Mix covers use a 4-image mosaic, or 1 image, or the drawn art.

### Search with live results and Browse
- **What it does:** see §2 Search / Browse / Genre.
- **Where:** components/SearchBar.jsx; screens/Search.jsx; screens/Browse.jsx.
- **Depends on:** `/catalogue/tracks`, `/catalogue/search/all`, `/catalogue/genres`, `/regional/IN/overview`, `/regional/IN/tracks`, `/reference`.
- **User-visible entry point:** the top search box, `#/search`, `#/browse`, `#/genre/*`.
- **Existing tests:** round3.test.jsx "Search" (2); Browse.test.jsx (5).
- **Rebuild notes:** 260 ms debounce; typing uses `replace` so Back leaves Search in one step; Enter blurs to hide the keyboard; clearing returns to Browse; the browse API cache is 3 minutes except for queries.

### Moods and activities
- **What it does:** 7 moods; 9 activities mapped onto moods; nearest-neighbour tracks.
- **Where:** Browse.jsx:28-50; MoodView.jsx.
- **Depends on:** `/catalogue/mood/{mood}?limit=50`.
- **User-visible entry point:** Browse tiles, Home "Browse by activity".
- **Existing tests:** none.

### Regional music (India)
- **What it does:** see §2 Regional.
- **Where:** screens/Regional.jsx; regionalArt.js.
- **Depends on:** `/regional/IN/overview[?region]`, `/regional/IN/tracks`, `/reference`.
- **User-visible entry point:** `#/regional…`, Home, Browse.
- **Existing tests:** Regional.test.jsx (11).
- **Rebuild notes:** the language is part of the route while style and search are entry state; a state with no tracks redirects to India; the `zxx` language sorts last.

### Made Just For You, Daily mixes and "Why this song"
- **What it does:** mix cards and a mix screen; a reason chip per song opens WhySheet with factor shares; "Not for me" removes the song at once and tells the server; "More like this".
- **Where:** mixes.js; components/MixParts.jsx; screens/Mix.jsx; Home.jsx:163-211.
- **Depends on:** `/me/recommendations`, `/me/daily` (60 s timeout), `/me/recommendations/feedback`.
- **User-visible entry point:** Home, `#/mix/*`.
- **Existing tests:** Mix.test.jsx (5); art.test.js "mix covers".
- **Rebuild notes:** fetched once per visit through a shared store, with a forced refresh when the 4.5-hour window changes. `forgetMixes()` runs after a reset or clear.

### Hobby pipeline (describe → review → playlists)
- **What it does:** see §2 HobbyInput, Review, Recommendations, HobbyPlaylist.
- **Where:** screens/HobbyInput.jsx, Review.jsx, Recommendations.jsx, HobbyPlaylist.jsx; App.jsx:240-322.
- **Depends on:** `/hobbies/analyze`, `/hobbies/confirm`, `/hobbies`, `/playlists`, `/playlists/{id}`, `/playlists/{id}/refresh`, `DELETE /hobbies/{id}`.
- **User-visible entry point:** `#/input`, `#/review`, `#/ai`, `#/hobby/*`.
- **Existing tests:** none in the frontend.
- **Rebuild notes:** the text is kept on failure; reloading on `#/review` loses the analysis (spinner forever); the corrections count compares by index.

### Delete hobby by drag-to-bin
- **What it does:** long-press a hobby card for 420 ms, drag it onto the bin, release to delete.
- **Where:** components/DragToBin.jsx; Home.jsx:100-109, 237-238; Recommendations.jsx:20-29.
- **Depends on:** `DELETE /hobbies/{id}`.
- **User-visible entry point:** hobby cards on Home and AI.
- **Existing tests:** none.
- **Rebuild notes:** no confirmation (unlike the HobbyPlaylist Delete button); the hit area is padded by 28 px; the click after a drag is suppressed; touchmove is blocked while held.

### Hobby reminders (web push and Android native)
- **What it does:** `reminderStatus` (granted / default / denied / update-app / unsupported); enable and disable; the first-run prompt; the Home card; per-hobby switches in Profile; native scheduling of exact alarms per weekday; a tapped reminder (or "Play now") opens and plays the hobby playlist.
- **Where:** push.js; reminders.js; App.jsx:171-237, 353-365, 527-542; Profile.jsx:267-342.
- **Depends on:** `/push/vapid-public-key`, `PATCH /auth/push-subscription`, `PATCH /hobbies/{id}`; frontend/public/sw.js; Capacitor plugin `Reminders`; localStorage `tm-reminders-off` and `tm-notify-later:<uid>`.
- **User-visible entry point:** Home card, prompt, Profile, the notification itself.
- **Existing tests:** round3.test.jsx "Profile > Reminders" (2).
- **Rebuild notes:** never report "granted" unless reminders would actually work; reminder ids are `700000 + hobbyId*10 + weekday`; the service-worker `?playlist=` cold-start parameter is not read.

### In-app notifications
- **What it does:** a bell with an unread badge (polled every 60 s); a list; mark one or all read; tapping a row navigates to its link.
- **Where:** screens/Notifications.jsx; App.jsx:91-101, 556-561.
- **Depends on:** `/me/notifications`, `/me/notifications/unread`, `/me/notifications/{id}/read`, `/me/notifications/read-all`.
- **User-visible entry point:** `#/notifications`.
- **Existing tests:** round3.test.jsx "Notifications" (2).

### Listening insights and monthly recap
- **What it does:** see §2 Insights.
- **Where:** screens/Insights.jsx; Home.jsx:40-43, 213-224.
- **Depends on:** `/me/insights?period=`, `/me/insights/recap/{month}`, `/me/preferences`.
- **User-visible entry point:** `#/insights[/YYYY-MM]`.
- **Existing tests:** Insights.test.jsx (8).

### Library, user playlists and sharing
- **What it does:** see §2 Library, UserPlaylist, SharedPlaylist.
- **Where:** screens/Library.jsx, UserPlaylist.jsx, SharedPlaylist.jsx; components/AddSongs.jsx, AddToPlaylist.jsx, ImageCrop.jsx; Bits.jsx NameDialog; App.jsx:324-338.
- **Depends on:** `/library/playlists[...]` (CRUD, tracks, order, share), `/shared/{token}`.
- **User-visible entry point:** sidebar, Library, `#/playlist/*`, `#/shared/*`.
- **Existing tests:** none.
- **Rebuild notes:** reorder is optimistic with rollback and updates the play queue through `followReorder`; the share URL is `origin + pathname + #/shared/<token>`; the playlist cover is a data URL kept under about 380 KB.

### Liked songs
- **What it does:** optimistic heart everywhere; the Liked screen re-fetches when the count changes; sidebar count.
- **Where:** PlayerProvider.jsx:133-163; components/Motion.jsx:12-45; screens/LikedSongs.jsx.
- **Depends on:** `/library/likes`, `PUT` / `DELETE /library/likes/{id}`.
- **User-visible entry point:** heart buttons, `#/liked`.
- **Existing tests:** none directly.
- **Rebuild notes:** recordings (string ids) can't be liked; the click must not bubble to the row.

### Offline downloads
- **What it does:** see §4 Offline playback and §2 Downloads.
- **Where:** offline/downloads.js; components/DownloadButton.jsx; screens/Downloads.jsx; PlayerProvider.jsx:67-96.
- **Depends on:** IndexedDB `tunemate-offline`; `navigator.storage.persist` and `estimate`; track fields `downloadable` and `download_reason`.
- **User-visible entry point:** download buttons, `#/downloads`.
- **Existing tests:** offline/downloads.test.js (13); components/DownloadButton.test.jsx (5); round3.test.jsx "downloads that are not allowed" (2).
- **Rebuild notes:** a song that can't be downloaded shows a disabled button with the reason only in the players; list rows show nothing. Never restart the playing track when its download state changes.

### Playback engine
- **What it does:** see §4 Queue, Transport, Shuffle and repeat, Track start.
- **Where:** player/PlayerProvider.jsx.
- **Depends on:** `track.audio_url` (never `/tracks/{id}/stream`), `POST /library/recent/{id}`; localStorage `tunemate.volume`.
- **User-visible entry point:** mini player, full player.
- **Existing tests:** none for the provider itself.
- **Rebuild notes:** unplayable tracks never enter the queue; previous restarts the track after 3 s; an error auto-skips; autoplay blocking shows "Press play to start".

### Sleep timer
- **What it does:** 15 / 30 / 45 / 60 minutes or end of track; 4-second fade then pause.
- **Where:** PlayerProvider.jsx:314-362, 414-418, 531-537; Player.jsx:14-48.
- **Depends on:** nothing.
- **User-visible entry point:** moon button.
- **Existing tests:** none.
- **Rebuild notes:** end-of-track mode overrides the repeat-one loop.

### Keyboard shortcuts
- **What it does:** Space, Shift+arrows, arrows (±5 s), M, and Escape for the full player.
- **Where:** PlayerProvider.jsx:364-403; FullPlayer.jsx:32-36.
- **Depends on:** nothing.
- **User-visible entry point:** keyboard.
- **Existing tests:** none.
- **Rebuild notes:** never fire while typing in a field.

### Media Session and Android notification controls
- **What it does:** lock-screen and headset controls.
- **Where:** PlayerProvider.jsx:452-497; player/native.js.
- **Depends on:** `navigator.mediaSession`; Capacitor `NativePlayer` plugin (update, remote).
- **User-visible entry point:** lock screen, notification shade.
- **Existing tests:** none.

### Listening-event tracking
- **What it does:** see §4 Listening events.
- **Where:** player/listening.js; PlayerProvider.jsx:98-131, 420-433, 524-527.
- **Depends on:** `POST /me/listening-events`; localStorage `tm-listen-queue`; JWT `sub`.
- **User-visible entry point:** none.
- **Existing tests:** player/listening.test.js (15).
- **Rebuild notes:** idempotent through `client_id`; owner isolation; recordings and signed-out (shared link) plays are never recorded.

### Queue view and drag reorder
- **What it does:** "Up next" list in the mini player popup and the full player; tap to jump; drag the grip to reorder.
- **Where:** Player.jsx:50-99; useDragReorder.js; PlayerProvider.jsx:290-306.
- **Depends on:** nothing.
- **User-visible entry point:** queue buttons.
- **Existing tests:** none.

### Now-playing panel
- **What it does:** see §4 Now-playing panel.
- **Where:** components/NowPlayingPanel.jsx; App.jsx:116, 501, 585.
- **Depends on:** track `credit` field.
- **User-visible entry point:** desktop right column, panel toggle.
- **Existing tests:** Regional.test.jsx "shows no credits section and no source links" is related.

### Onboarding and music preferences
- **What it does:** see §2 Onboarding and Profile.
- **Where:** screens/Onboarding.jsx; ProfilePreferences.jsx; App.jsx:516-525.
- **Depends on:** `/reference`, `/me/preferences` (GET, PATCH); `/auth/me` (PATCH name).
- **User-visible entry point:** first run, Profile "Edit".
- **Existing tests:** Onboarding.test.jsx (10).
- **Rebuild notes:** each step is saved; onboarding resumes at `onboarding_step`; under-18 locks personalisation; saving preferences clears the API cache.

### Privacy controls
- **What it does:** personalisation switch (pauses or resumes the tracker), clear history, reset recommendations, remove profile details.
- **Where:** ProfilePreferences.jsx:78-153, 182-233.
- **Depends on:** `PATCH /me/preferences`, `DELETE /me/listening-history`, `DELETE /me/recommendations`.
- **User-visible entry point:** Profile.
- **Existing tests:** none.

### Profile (avatar, name, stats, timezone, phone)
- **What it does:** see §2 Profile.
- **Where:** screens/Profile.jsx.
- **Depends on:** `/auth/me` (PATCH), `/auth/me/avatar`, `/auth/me/phone*`, `/auth/methods`, `/library/recent`.
- **User-visible entry point:** `#/profile`, avatar menu.
- **Existing tests:** round3.test.jsx Reminders section only.

### Record a song and Recorded Songs
- **What it does:** see §2 Record and RecordedSongs.
- **Where:** screens/Record.jsx; screens/RecordedSongs.jsx; record/*.
- **Depends on:** `/me/recordings` (GET, POST, PATCH, DELETE), `PUT /me/recordings/{id}/files/{version}`; IndexedDB `tunemate-record`; localStorage `tunemate.record.countdown`; MediaRecorder, OfflineAudioContext, Web Worker.
- **User-visible entry point:** `#/record`, `#/recordings`.
- **Existing tests:** record/record.test.jsx (16); record/dsp.test.js (14).
- **Rebuild notes:** nothing is uploaded until Save; a half-saved recording is deleted; Back while recording stops and keeps it; recordings stay out of listening history, likes and downloads.

### Toasts
- **What it does:** short messages that remove themselves.
- **Where:** App.jsx:119-128, 592-597; styles.css:895-918.
- **Depends on:** nothing.
- **User-visible entry point:** after actions.
- **Existing tests:** none.
- **Rebuild notes:** animate the arrival only, so nothing is left invisible when animations are off.

### Responsive shell
- **What it does:** sidebar collapses to icons at ≤920 px; the panel hides at ≤1180 px; at ≤700 px the tab bar appears (Home, Record, Regional, For you, Library) and the mini player is trimmed.
- **Where:** components/Sidebar.jsx; styles.css:925-1040.
- **Depends on:** nothing.
- **User-visible entry point:** layout.
- **Existing tests:** Browse.test.jsx "navigation" (2).
- **Rebuild notes:** the Library tab stays active on Downloads and Recordings; "For you" stays active on Hobby.

### API client conventions
- **What it does:** one error shape (`ApiError` with code, message, status); 30 s timeout (70 s for auth); `TIMEOUT` / `OFFLINE` codes; 3-minute cache for read-only lists; `withArt` on every response; XHR uploads with progress.
- **Where:** api.js:17-126, 286-309.
- **Depends on:** env `VITE_API_BASE`.
- **User-visible entry point:** none.
- **Existing tests:** none directly.

### API helpers with no UI caller (exist in code)
- **What it does:**
  - `api.feedback` (`/feedback/track`, thumbs up and down): HobbyPlaylist comments mention thumbs, but no UI calls it.
  - `api.register`, `api.removeHobby`, `api.regionalSearch`, `api.streamUrl` (documented as unusable for `<audio>`).
  - Player `addToQueue` and `clear`, and `isRecording`.
- **Where:** api.js:130-131, 170, 177, 249-250, 275; PlayerProvider.jsx:201-211, 308-312; record/library.js:127.
- **Depends on:** –
- **User-visible entry point:** none.
- **Existing tests:** none.
- **Rebuild notes:** decide whether to drop these or wire them up. Hobby-playlist thumbs feedback is not reachable from the current UI.

---

**Gaps and edge cases spotted:**
- `#/review` after a reload shows a spinner forever.
- The global `problem` notice sticks across screens.
- `AddToPlaylist` is not an `Overlay`, so the edge swipe is not blocked while it is open and Back relies on the scrim fallback.
- The queue popup, sleep menu and profile menu are not closed by Back.
- The service-worker `/?playlist=` cold-start parameter is ignored.
- The Review corrections count is index-based.
- Regional redirects through a `setTimeout` inside render.
- SharedPlaylist's `<Player/>` has no expand handler.
- Hobby drag-to-bin deletes without a confirmation.
