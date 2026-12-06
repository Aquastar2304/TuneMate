# TuneMate rebuild: Design System (Stage 2 proposal)

**Status:** Stage 2 proposal, pre-approved by the user. This is the visual spec for the native Android app described in `ARCHITECTURE.md`. Values here become Kotlin constants in `ui/theme/` (`Color.kt`, `Type.kt`, `Shape.kt`, `Spacing.kt`, `Motion.kt`).

**Sources:** `research/07-colour-and-video-references.md` (the main colour reference `UI/Main Colour Platete/Design grafis.jpg`, sampled hex values, and the 4 "video" stills), `research/05-ui-references-a.md` and `research/06-ui-references-b.md` (26 image references, including the user's own two WhatsApp player screenshots). Where the references disagree, the main colour reference decides the palette and the user's two WhatsApp images decide the full player.

**Honest note on motion references.** The `UI/Video References/` folder holds **four JPG still images, not videos** (research/07 Task 2). Their file names are meaningless download-site titles. One is very likely a frame from a screen-recorded demo of a mini player growing into a sheet; two others probably come from animation reels; one is a static presentation shot. No real timing, easing or choreography can be read from a still. **Every duration, easing curve and spring in §9 is therefore inferred** from those frames, from the "implied motion" notes in research/05-06, and from Material 3 motion guidance. They should be tuned on a device.

---

## 1. Design principles

Each principle comes from something visible in the references.

1. **Cream paper, navy ink.** The app is a warm light design: cream and paper fields, slate-navy text and controls, navy used as a strong contrasting block (the curved panel in the main colour reference). No pure black, no pure white backgrounds.
2. **The player is the showpiece, and it is dark.** The full player switches to an immersive dark world tinted by the artwork (both of the user's WhatsApp images). Going from the cream app into the dark player should feel like stepping into a listening room.
3. **Expressive artwork.** Artwork moves: a spinning vinyl on a turntable with a tonearm, or a disc with a soft breathing blob ring. Everything else stays calm so the artwork carries the motion.
4. **Floating, rounded chrome.** Navigation and the mini player float above content as rounded shapes with soft shadows (research/05 images 4, 9, 11). Pills everywhere for actions.
5. **One accent at a time.** Navy is the action colour on light screens; sage is the highlight colour (now playing, progress) on dark ones. Ocean and teal are supporting colours for charts and fills, never competing for attention.
6. **Big type, few words.** Two-tone headlines, a time-based greeting, large numerals in Insights and Record (research/05 synthesis, research/06 §3).
7. **Every state has a design.** Loading is a skeleton with the real layout, empty states say what to do next, errors say how to retry. Offline is a normal state, not an error.
8. **Motion explains, never decorates lists.** Things that change place animate (screens, player expand, nav pill, sheets, like). Things that just update (numbers, list contents, progress) do not.

---

## 2. Colour tokens

### 2.1 Light app theme (every screen except the full player)

| Token | Hex | Usage | Contrast notes |
|---|---|---|---|
| `paper` | `#F4F1EA` | Default screen background | Navy text 8.7:1 |
| `cream` | `#DFD9CB` | Hero fields (Home header area), selected chip fill, active nav pill, onboarding top | Navy text 7.0:1 (the reference's own pairing) |
| `surface` | `#FFFBF8` | Cards, list groups, sheets, dialogs | Navy text 9.6:1 |
| `surfaceDim` | `#EBE6DC` | Text field fill, pressed card, skeleton base | Navy text 7.9:1 |
| `taupe` | `#C5BFB3` | Search pill fill, hairlines and outlines, skeleton shimmer highlight is lighter (`#F4F1EA`) | Navy text 5.4:1 (AA) |
| `navy` (primary) | `#2F4463` | Primary text, icons, primary buttons, nav bar, curved panel, focus ring | — |
| `navyPressed` | `#253752` | Pressed state of navy fills | — |
| `onNavy` | `#FFFBF8` | Text and icons on navy | 9.6:1 on navy |
| `onNavyMuted` | `#FFFBF8` at 72% (≈ `#C5C8CE`) | Inactive nav icons, secondary text on navy | 5.9:1 on navy |
| `textSecondary` | `#4A5B75` | Meta lines, artist names, captions | 6.1:1 on paper, 4.9:1 on cream, 6.7:1 on surface |
| `textPlaceholder` | `#3D4F6B` | Placeholder in the taupe search pill | 4.5:1 on taupe |
| `textDisabled` | `#8A93A0` | Disabled labels only | 2.8:1 on paper: allowed only for disabled controls (WCAG exempt) |
| `ocean` (secondary) | `#4F779B` | Secondary filled buttons, chart bars, info icons, links on surface only at 16 sp+ | `onNavy` text on ocean 4.6:1 (AA). Ocean as text on paper 4.2:1: large text or icons only |
| `sage` (accent) | `#B2C7B6` | "Now playing" row highlight, success chip fill, progress fill on dark, toggles on | Navy text on sage 5.5:1 |
| `teal` | `#54848E` | Charts (second series), waveform on light, decorative | As text on paper 3.7:1: large text or graphics only |
| `success` | `#3A7254` | Success text and icons ("Saved", "Downloaded") | 5.0:1 on paper |
| `warning` | `#8A6420` | Warning text (storage nearly full) | 4.8:1 on paper |
| `danger` | `#B3473F` | Destructive buttons and text (Delete, Sign out) | 4.8:1 on paper; `onNavy` on danger 5.2:1 |
| `record` | `#C8372D` | Record button, REC dot, recording timer accent only | 4.6:1 on paper; `onNavy` on record 5.1:1 |
| `divider` | `#2F4463` at 10% | Row separators | Decorative |
| `scrim` | `#0B1220` at 48% | Behind sheets and dialogs | — |

### 2.2 Dark immersive player theme (full player, queue overlay, player sheets)

| Token | Hex | Usage | Contrast notes |
|---|---|---|---|
| `abyss` | `#0B1220` | Player base and bottom gradient stop | — |
| `deep` | `#121B2C` | Queue overlay background | — |
| `playerSurface` | `#1A2639` | Player sheets (sleep timer, why this song) | — |
| `playerRaised` | `#22314A` | Selected queue row, chips on the player | — |
| `playerNavy` | `#2F4463` | Turntable plinth tint, raised controls | — |
| `pText` | `#EFEBE2` | Title, primary icons, transport glyphs | 15.7:1 on abyss; ≥ 8:1 on any clamped gradient (see 2.3) |
| `pTextSecondary` | `#C5BFB3` | Artist, times, action icons | 10:1 on abyss; 5.3:1 on playerNavy |
| `pTextDim` | `#8E9792` | Tertiary text (credits, "Playing from") | 6.2:1 on abyss; never on playerNavy (3.3:1) |
| `pAccent` | `#B2C7B6` | Seek bar played part, active shuffle/repeat, now-playing queue marker | 10.7:1 on abyss |
| `pTrack` | `#EFEBE2` at 24% | Seek bar unplayed part | Decorative |
| `glass` | `#FFFFFF` at 12% + 1 dp `#FFFFFF` at 10% hairline | Frosted transport circles (no real blur, see §6) | Glyphs `pText` on top |
| `pDanger` | `#D9776F` | "Not for me", remove from queue | 5.9:1 on abyss |
| `vinyl` | `#121214` with groove rings `#FFFFFF` at 6% | Record disc | — |
| `tonearm` | `#C9CDD3` → `#8C939C` metallic gradient | Tonearm and headshell | — |

### 2.3 Artwork-derived colour (Palette)

- When a track starts, `palette-ktx` reads the cover bitmap (Coil, 128 px) on a background thread. Swatch preference: `darkVibrant`, then `vibrant`, then `dominant`, then `muted`; fallback `#2F4463`.
- **Clamp for contrast:** convert to HSL, cap saturation at 0.55, then darken until relative luminance ≤ 0.06. This guarantees `pText` (#EFEBE2) on the colour is at least 8:1, and `pTextSecondary` at least 5:1.
- **Player background:** vertical gradient, top = clamped colour, 45% = clamped colour mixed 50% with `abyss`, bottom = `abyss`. Plus one soft radial glow (clamped colour at 35% alpha, radius 70% of width) behind the artwork.
- **Mini player tint:** `navy` mixed 30% with the clamped colour.
- **Home hero card tint:** same clamp, used only as the card background with `onNavy` text.
- Colour changes crossfade over 500 ms (§9). Results are cached per track id in memory.

### 2.4 System bars

Edge-to-edge. Light screens: transparent status and navigation bars with dark icons. Full player: light icons. The Activity's `windowBackground` and splash background are `paper` `#F4F1EA`, so there is one theme colour (fixes the two theme colours noted in inventory §3 #12).

The app does not follow system dark mode in 8.0. The light theme is the reference design; the dark player is already the "night" surface. A full dark theme can be added later from the §2.2 tokens.

---

## 3. Typography

**Font:** Manrope, loaded through the Google Fonts downloadable-font provider (`ui-text-google-fonts`, provider `com.google.android.gms.fonts`, with the standard certificate array resource). Weights 300, 400, 500, 600, 700, 800. If the provider is not available (no Google Play services) or not yet downloaded, Compose falls back to the system sans (`FontFamily.SansSerif`); the layout must still work because sizes and line heights are fixed. Numerals use `fontFeatureSettings = "tnum"` where they change in place (timers, durations, counts).

| Role | Compose slot | Size / line height | Weight | Tracking | Used for |
|---|---|---|---|---|---|
| Display | `displaySmall` | 40 / 44 sp | 800 | −2% | Screen titles on Library, Search, Insights; Recap numbers |
| Headline | `headlineMedium` | 28 / 34 sp | 700 | −1% | Greeting (line 2 in `textSecondary`), playlist titles |
| Player title | `headlineSmall` | 24 / 30 sp | 700 | −1% | Full-player song title |
| Section | `titleLarge` | 20 / 26 sp | 700 | 0 | Section headers |
| Title | `titleMedium` | 16 / 22 sp | 600 | 0 | Track titles, card titles, dialog titles |
| Body | `bodyMedium` | 14 / 20 sp | 400 | 0 | Body text, descriptions |
| Body strong | `bodyLarge` | 15 / 22 sp | 500 | 0 | Settings rows, form values |
| Label | `labelLarge` | 14 / 20 sp | 700 | +1% | Buttons, active nav label |
| Meta | `labelMedium` | 12 / 16 sp | 500 | +1% | Artist · duration lines, timestamps, "See all" (13 sp / 600) |
| Micro | `labelSmall` | 11 / 14 sp | 700 | +6%, UPPERCASE | Vertical tab labels, chips like "DOWNLOADED", "REC" |
| Numeral | custom | 48 / 52 sp | 300 | −2%, tnum | Record timer, Insights big numbers |

Text never goes below 11 sp. All text scales with the system font size; containers grow vertically instead of clipping (titles get `maxLines` with ellipsis only in rows and cards).

---

## 4. Shape (radii)

| Token | dp | Used for |
|---|---|---|
| `xs` | 6 | Small chips inside rows, badges, tooltips |
| `sm` | 10 | Track thumbnails in rows (48 dp), small cover squares |
| `md` | 16 | Content cards, text fields, settings groups, search pill on Search screen |
| `lg` | 24 | Hero cards, mix cards, mini player, sheets' inner cards |
| `xl` | 32 | Bottom sheet top corners, the curved navy panel on Home, full-player artwork card in square mode |
| `pill` | 50% | Buttons, chips, the floating nav bar, the active nav pill, the search pill on Home |
| `circle` | 50% | Artist avatars, profile avatar, transport buttons, disc artwork |

---

## 5. Spacing and layout

- 4 dp base grid. Scale: **4, 8, 12, 16, 20, 24, 32, 40, 48**.
- Screen gutter: **20 dp** left and right.
- Section to section: 28 dp. Section header to content: 12 dp.
- Gap between cards in a horizontal row: 12 dp. Grid gap (Browse tiles): 10 dp.
- Track row: 64 dp tall, 48 dp thumbnail, 12 dp between thumbnail and text.
- Card inner padding: 16 dp (hero cards 20 dp).
- Minimum touch target: 48 × 48 dp, even when the visible icon is 24 dp.
- Bottom safe area: content gets bottom padding = nav bar height (64) + its bottom margin (12) + mini player (64 + 8 gap when visible) + system navigation inset, so the last row is never hidden.
- Tablets and landscape: content column max width 720 dp, centred; the nav bar stays a centred pill of max 420 dp.

---

## 6. Elevation and surfaces

The references are mostly flat: elevation comes from tone, and shadows appear only on floating things.

| Level | What | Look |
|---|---|---|
| 0 Canvas | Screen background | `paper` (or `cream` hero field) |
| 1 Card | Cards, list groups | `surface`, no shadow, optional 1 dp `taupe` at 60% outline on `paper` |
| 2 Floating chrome | Nav bar, mini player, floating action buttons, toasts | Shadow 12 dp with navy-tinted spot colour (`#0B1220` at 22%), ambient 8% |
| 3 Modal | Sheets, dialogs | `scrim` behind, `surface` panel, shadow 16 dp |
| Player | Full player | Gradient background, no cards; glass circles for transport |

**No real backdrop blur.** Compose cannot blur what is behind a view on Android 8-11, and `RenderEffect` blur (Android 12+) blurs a view's own content, not the backdrop. So "glass" is a translucent fill plus a hairline (§2.2 `glass`). This looks right on the dark gradient player. On light screens floating chrome is solid navy (the reference's variant: research/05 image 9 uses a solid pill bar on light).

---

## 7. Iconography

- **Set:** Material Icons in the **Rounded** style from `material-icons-extended` (`Icons.Rounded.*`, `Icons.AutoMirrored.Rounded.*`). This library ships the Material Icons family (fixed weight), not the variable Material Symbols font; the Rounded style is the closest match to "Material Symbols Rounded" and needs no font download.
- Size 24 dp in 48 dp touch targets; 20 dp inside chips; 28-32 dp for the player's secondary actions; transport glyphs 32 dp (prev/next) and 40 dp (play/pause).
- Outlined variants for inactive, filled for active/selected where both exist (heart: `FavoriteBorder` → `Favorite`).
- Every icon-only button has a content description.

| Meaning | Icon |
|---|---|
| Home, Search, Record, For You, Library | `Home`, `Search`, `Mic`, `AutoAwesome`, `LibraryMusic` |
| Play, pause, next, previous | `PlayArrow`, `Pause`, `SkipNext`, `SkipPrevious` |
| Shuffle, repeat, repeat one | `Shuffle`, `Repeat`, `RepeatOne` |
| Queue, sleep timer, collapse | `AutoMirrored.QueueMusic`, `Bedtime`, `KeyboardArrowDown` |
| Like, download, downloaded | `FavoriteBorder`/`Favorite`, `Download`, `DownloadDone` |
| More, share, add, close, back | `MoreVert`, `Share`, `Add`, `Close`, `AutoMirrored.ArrowBack` |
| Notifications, settings, profile | `Notifications`, `Settings`, `Person` |
| Insights, recently played, offline | `Insights`, `History`, `CloudOff` |
| Edit, delete, drag | `Edit`, `Delete`, `DragHandle` |
| Why this song, not for me | `Lightbulb`, `ThumbDown` |
| Turntable / disc mode | `Album`, `Adjust` |

---

## 8. Components catalogue

### 8.1 Floating pill nav bar
- Navy pill, height 64 dp, horizontal margin 20 dp, bottom margin 12 dp above the system inset, shape `pill`, level 2 shadow.
- Five tabs: Home, Search, Record, For You, Library. Inactive: 24 dp icon in `onNavyMuted`, no label.
- Active: a `cream` pill (height 44 dp, padding 16 dp horizontal) containing the navy icon and the label (`labelLarge`, navy). The pill **slides** to the selected tab and its width animates to fit the label (spring, §9). Labels of inactive tabs fade out.
- Record tab icon turns `record` red while a recording is running anywhere.
- Hidden on: full player, Auth, Onboarding, Waking/Down screens, and while the keyboard is open.

### 8.2 Mini player
- Floating card 64 dp tall, 8 dp above the nav bar, gutter 20 dp, shape `lg` (24 dp), level 2 shadow, background = navy tinted with the artwork colour (§2.3).
- Contents: 44 dp artwork (`sm`, or a small circle that spins slowly in Turntable mode), title (`titleMedium`, `onNavy`, 1 line marquee-free ellipsis) and artist (`labelMedium`, `onNavyMuted`), play/pause (40 dp), next (40 dp).
- A 2 dp progress line along the bottom inside edge, `sage` on `onNavy` 20%.
- Tap or swipe up → full player (shared-element artwork). Swipe left/right → next/previous with a short slide of the text.
- Shows "Loading…" shimmer on the text while buffering. Hidden when the queue is empty.

### 8.3 Full player (dark)
- Header: collapse chevron (left), "Playing from <context>" in `labelSmall` uppercase `pTextDim` with the context name below in `pTextSecondary` (centre), sleep-timer and more buttons (right).
- Artwork area (square, 82% of width), three modes switched from the more menu and in Settings:
  1. **Turntable** (default): a rounded-square plinth (`xl`, `playerNavy` with a subtle top highlight), a black vinyl with grooves, the cover as the round centre label (45% of the record), a centre spindle, and a tonearm pivot at the top right. The record spins at 33⅓ rpm while playing; the tonearm swings onto the record when playing and lifts off when paused.
  2. **Disc**: a circular cover (78% of width) with two or three translucent blob rings in the artwork colour and `pAccent` that slowly morph and breathe; they breathe faster and larger while playing and settle when paused. Not audio-reactive (that would need the `Visualizer` API and the microphone permission); it is driven by the play state only.
  3. **Cover**: plain square cover, `xl` corners.
- Below the art: title (`headlineSmall`, `pText`) with the like button aligned right; artist (`bodyLarge`, `pTextSecondary`; tap → Artist screen); licence credit line (`labelMedium`, `pTextDim`) with an info icon.
- Action row (centred, 28 dp icons, 48 dp targets): download (with progress ring, or disabled with a reason bubble), add to playlist, share, queue.
- Seek bar: 3 dp track, played part `pAccent`, 14 dp `pText` thumb that grows to 20 dp while dragging; times inline at both ends (`labelMedium`, tnum).
- Transport row: shuffle (24 dp), previous in a 56 dp glass circle, play/pause in an 80 dp glass circle, next in a 56 dp glass circle, repeat (24 dp; `RepeatOne` when repeat-one). Active shuffle/repeat in `pAccent` with a 4 dp dot below.
- Gestures: drag down anywhere above the seek bar to collapse; horizontal swipe on the artwork for next/previous.

### 8.4 Cards
- **Mix / hero card:** 280 × 180 dp, `lg`, artwork-tinted background, cover collage (3 overlapping covers fanned at −6°, 0°, +6°) at the right, title (`titleLarge`, `onNavy`) and subtitle at bottom left, a 44 dp `cream` play circle at bottom right.
- **Square card:** 148 dp cover (`md`), title (`titleMedium`, 2 lines) and meta below. Used for playlists, hobby playlists, daily mixes in rows.
- **Artist card:** 112 dp circle photo or generated artwork, name centred below.
- **Browse tile:** 2-column grid, 96 dp tall, `md`, solid fill from a fixed set (navy, ocean, teal, sage with navy text, cream with navy text, `#6B5B7A` plum with `onNavy` text) and a cover rotated 20° breaking out of the bottom-right corner.
- **Hobby card (For You):** full-width, 120 dp, `lg`, `surface`, activity name (`titleLarge`), mood chip, days and time (`labelMedium`), cover strip on the right. Long-press lifts it (scale 1.03, level 2 shadow) for drag-to-delete.
- **Stat tile (Insights / Profile):** `surface`, `md`, big numeral (48 sp/300) and a label.

### 8.5 Track row
64 dp: 48 dp thumbnail (`sm`) or index number, title (`titleMedium`) + artist · duration (`labelMedium`, `textSecondary`), trailing: download state icon (only when downloadable or downloaded), like (optional), more (`MoreVert` → row sheet: play next, add to queue, add to playlist, go to artist, download, share, credit). The playing row gets a `sage` background at 40% with an animated 3-bar equaliser replacing the thumbnail overlay. Unplayable rows are at 50% opacity with the reason in the meta line. Optional reason chip ("Because you like …") on Mix rows opens "Why this song".

### 8.6 Section header
`titleLarge` title, optional 1-line subtitle in `textSecondary`, "See all" text button (13 sp/600, navy) aligned right. 12 dp below to content.

### 8.7 Chips
Height 36 dp, `pill`, horizontal padding 14 dp. Unselected: `surface` with 1 dp `taupe` outline, navy text. Selected: `navy` fill with `onNavy` text and a check icon. Filter chips scroll horizontally with 8 dp gaps. Count chips show "Downloads 24".

### 8.8 Buttons
| Type | Look | Use |
|---|---|---|
| Primary | `navy` fill, `onNavy` label, height 52 dp, `pill` | One per screen: Sign in, Save, Play |
| Secondary | `cream` fill, navy label | Shuffle, Cancel next to a primary |
| Tonal ocean | `ocean` fill, `onNavy` label | Accent actions (Generate playlists) |
| Outline | 1.5 dp navy outline, navy label | Less important actions |
| Text | navy label, no fill | "See all", "Resend code" |
| Danger | `danger` fill or text | Delete, Sign out |
| Icon button | 48 dp target, 24 dp icon; filled variant 44 dp navy circle | Toolbars |
| Play FAB | 56 dp navy circle with play icon (on light), 80 dp glass circle (player) | Playlist headers |
Pressed: scale to 0.96 plus `navyPressed`. Disabled: 38% opacity. Loading: label replaced by a 20 dp progress indicator, width kept.

### 8.9 Sheets (in-window)
Drawn by the app's `OverlayHost`, not as separate windows. `surface` (or `playerSurface` over the player), top corners `xl`, a 36 × 4 dp drag handle, max height 90% of the screen, scrim behind. Drag down or tap the scrim to dismiss; Back closes it (Navigator overlay). Used for: row actions, add to playlist, add songs, why this song, sleep timer, share, recording details, notification-permission explainer.

### 8.10 Dialogs (in-window)
Centred card, max width 360 dp, `lg`, padding 24 dp, title (`titleLarge`), body, buttons right-aligned (text + primary or danger). Types: Confirm (delete, clear, reset, discard), Name (create playlist, rename recording/playlist), Image crop (square 400 px for covers, round 256 px for avatars).

### 8.11 Skeletons
Shapes that match the real layout (rows, cards, headers) in `surfaceDim`, with a shimmer: a diagonal gradient band (`surfaceDim` → `paper` → `surfaceDim`) moving left to right over 1200 ms, repeating. On the dark player: `playerRaised` → `#2A3B57`. Shown after 150 ms of loading to avoid flicker; replaced with a 200 ms fade.

### 8.12 Empty and error states
- **Empty:** 64 dp rounded icon in a 96 dp `cream` circle, a title (`titleMedium`) and one line of guidance, plus one action button. Examples: Liked "Songs you like show up here" + "Browse music"; Downloads offline "No songs saved on this phone yet".
- **Error:** same layout with `CloudOff` or `ErrorOutline`, the mapped message, and "Try again". Never a blank screen.
- **Offline banner:** a slim `navy` bar under the top bar: "You're offline. Downloaded songs still play." with a "Downloads" text button.
- **Waking banner:** same slim bar style, `ocean` fill: "Waking up the server… this can take up to a minute."

### 8.13 Toasts (snackbar-style)
A navy pill (level 2) above the mini player, `onNavy` text, optional action ("Undo", "View"). 4 s (4.5 s if it has an action), tap to dismiss, slides up 8 dp and fades in. Kinds: info (navy), ok (navy with a `sage` check), warn (`danger` icon). The "Press back again to exit" message uses this toast with 2 s duration. A new toast replaces the current one.

### 8.14 Top bar
Not a Material TopAppBar. Screen-specific header row: back arrow (inner screens only) or the greeting (Home); actions on the right: Insights, bell with unread badge (navy circle, `onNavy` "9+" cap), avatar (32 dp circle) → Profile. Collapses to a 56 dp compact bar with the title when scrolled past the header (pinned, `paper` background, divider fades in).

---

## 9. Motion spec

**Durations:** micro 100 ms (press), short 160-200 ms (fades, chips, toggles), medium 300 ms (screen transitions, sheets), long 400 ms (player expand/collapse), extra long 500 ms (colour crossfades).

**Easing:**
| Name | Curve | Use |
|---|---|---|
| Emphasized decelerate | `CubicBezierEasing(0.05f, 0.7f, 0.1f, 1f)` | Things entering (screen in, sheet up, player expand) |
| Emphasized accelerate | `CubicBezierEasing(0.3f, 0f, 0.8f, 0.15f)` | Things leaving (screen out, sheet down) |
| Standard | `CubicBezierEasing(0.2f, 0f, 0f, 1f)` | Everything else |
| Linear | `LinearEasing` | Continuous rotation, shimmer |

**Springs:**
| Name | `spring(dampingRatio, stiffness)` | Use |
|---|---|---|
| Nav pill | 0.8, 500 | Active pill position and width |
| Drag settle | 0.85, 380 | Player and sheet snapping after a drag |
| Like pop | 0.45, 600 | Heart scale 1 → 1.25 → 1 |
| Lift | 0.7, 700 | Long-press lift of hobby cards and reorder rows |

### 9.1 What animates

| Interaction | Animation |
|---|---|
| Push a screen | New screen: slide in from 1/6 width at the end side + fade in, 300 ms emphasized decelerate. Old screen: fade to 0 and slide 1/12 width the other way, 300 ms emphasized accelerate |
| Back (pop) | The exact reverse of push |
| Switch tab | Crossfade 200 ms, no slide |
| Nav active pill | Slides and resizes with the nav-pill spring; label fades in 160 ms after the pill starts moving |
| Mini → full player | `SharedTransitionLayout` + `sharedElement` on the artwork (thumbnail grows into the player artwork); the player background expands from the mini-player bounds and crossfades from tinted navy to the gradient; 400 ms emphasized decelerate. Text and controls fade in during the last 60% |
| Full → mini player | Reverse, 350 ms emphasized accelerate. Dragging down follows the finger (scale 1 → 0.92, corner radius grows to 24 dp, translation), and release past 25% height or a fast fling collapses; otherwise the drag-settle spring returns it |
| Turntable | Record rotation: linear, 1800 ms per turn (33⅓ rpm) while playing; on pause it decelerates to a stop over 600 ms, and resumes from the same angle. Tonearm: rotates from 0° (rest) to 22° (on record) over 450 ms standard easing when play starts, and back on pause |
| Disc blobs | Three blob paths morph on independent 6 s / 7.5 s / 9 s loops; scale amplitude 1.04 while playing, 1.01 while paused, cross-faded over 600 ms; the disc itself rotates once per 20 s while playing |
| Track change | Artwork crossfade 300 ms; gradient colours crossfade 500 ms; title slides up 8 dp and fades in |
| Like | Like pop spring on the heart, plus 6 small particles in `sage` fading out over 400 ms |
| Sheets | Slide up 300 ms emphasized decelerate, scrim fades to 48% in 200 ms; dismiss 250 ms emphasized accelerate |
| Dialogs | Fade + scale 0.94 → 1, 200 ms |
| Toast | Slide up 8 dp + fade, 200 ms; out 150 ms |
| Buttons and cards | Press scale 0.96, 100 ms; release back with the standard curve |
| Skeleton | Shimmer band 1200 ms linear loop; content fades in 200 ms |
| Download progress | Ring sweep follows progress (animated with 150 ms tween between 2% steps); completion morphs to a check, 200 ms |
| Record | REC dot pulses (opacity 1 → 0.4, 900 ms loop); level meter follows input with no easing; record button morphs circle → rounded square, 200 ms |
| Drag reorder / drag-to-delete | Lift spring; the bin target grows 1 → 1.2 when hovered |
| Home vertical tab labels | The selected label's indicator bar slides (standard, 250 ms) and the hero carousel crossfades |

### 9.2 What does not animate
- Position and time labels (they update every 250 ms; no tweening of numbers).
- The seek bar's played part during normal playback (it jumps 250 ms steps; at 3 dp this looks continuous).
- List contents appearing after load (one fade for the whole block, no per-item stagger).
- Search results while typing (replaced in place).
- Unread badge count changes.
- Anything when the system "Remove animations" setting is on (`ANIMATOR_DURATION_SCALE == 0`): the record and disc stop spinning, the tonearm stays in place, and transitions become instant crossfades.

---

## 10. Screen-by-screen layout notes

Every screen uses the `paper` background and 20 dp gutters unless stated.

**Splash.** System splash (core-splashscreen) on `paper` with the TuneMate logo in navy; disappears as soon as the session is read.

**Auth.** Top 40% is a `cream` field with the logo and a two-tone headline ("Music for / your day"). Below, a `surface` card (`xl` top corners) with tabs (Sign in / Create account) as a two-segment pill. Sign in: email + password fields, primary "Sign in", text button "Use a code instead" → method chips (Email, SMS, Call, shown per `/auth/methods`), phone or email field, "Send code". Code step: 6 boxes (auto-advance, paste support, SMS autofill hint), "Resend code" with a 30 s countdown, "Change email". Create account: name, email, password (show/hide, 8+ hint), timezone defaulting to the device zone, primary "Create account" → code verify step. Errors under the field or as a card above the button. A shared-playlist link opened while signed out shows the Shared screen first, with a "Sign in to save a copy" button.

**Onboarding (3 steps).** Progress bar (3 segments) and "Step 1 of 3 · About you". Step 1: name, age group chips, state (dropdown sheet), city. Step 2: languages (order of taps shown as numbers), genres, regional styles (chips), artists (text field with add, up to 20, chips with remove). Step 3: listening times and contexts as chips. Bottom bar: "Skip" (text) and "Next"/"Finish" (primary). Under-18 note under age group. Final "You're all set" screen on `cream` with a large check and "Start listening".

**Home.** Header on a `cream` field: two-tone greeting ("Good evening," + name or a rotating line in `textSecondary`), bell and avatar on the right, then the taupe search pill (tap → Search tab). Below: the **vertical tab labels** motif from the colour reference: a 32 dp rail on the left with rotated labels (`labelSmall` uppercase) "Jump back in / For you / Daily", the selected one in navy with a bar, switching the hero carousel on the right (mix cards, snap with next card peeking). Then optional cards: "Turn on reminders" (dismissible), offline banner. Then a **curved navy panel** (`xl` top corners, full width) titled "Up next for you" holding 4 track rows with `onNavy` text (from today's daily mix), "Play all" in `cream`. Then rows: Jump back in (square cards, up to 8), Regional for you (sections from `/regional/for-you`), Your hobby playlists, Recently played (link to Recent). Each section only shows with content (F-037). Skeleton: header + 1 hero + 2 rows.

**Search (+ Browse).** Display title "Search", pill search field (`surfaceDim`, `md`) with clear button; focus opens the keyboard. Empty query = **Browse**: recent searches chips; "Regional languages" horizontal chip row (→ Regional with language); Moods grid; Activities grid; Genres grid (Browse tiles); "India" tile → Regional. Typing (debounced 250 ms, min 1 char) = live results grouped: Songs (5 rows + "See all songs"), Artists (circles → Artist), Genres (chips → Genre), Playlists (square cards → User playlist or shared). Empty result: "No matches for "…"".

**Genre.** Header with the genre name (Display) on a tile-colour band, genre chips row to hop between genres, Play / Shuffle buttons, track list (paged 50, load more on scroll).

**Mood (and activity).** Title = label, a mood-coloured band with an icon, Play / Shuffle, track list (`/catalogue/mood/{mood}`).

**Artist (new).** Large circle artwork (generated if no photo) centred, name (Display), "N songs", Play / Shuffle, then the songs list. Note in empty state if no exact matches: "We couldn't find songs by this artist".

**Regional.** Title "Music of India". Search field (regional search: states and songs). Language chips row. States grid (2 columns, tile with state name and track count; 0-count tiles dimmed). Styles chips. State page: state name header, "All of India" link, language and style filter chips, track list with Download all. Back pops through state → overview normally.

**For You.** Title "For You". Primary card: "Describe your routine" → Hobby input. "Turn on reminders" card when off. List of hobby cards (§8.4) → Hobby playlist; long-press to drag to a bin that appears at the bottom (confirm dialog before delete). Empty: explanation + "Describe your routine".

**Hobby playlist.** Header: cover (60% width, `md`) over a gradient from its colour into `paper`, title = activity, mood chip, days/time, "N songs". Actions: Play (FAB), Shuffle, Refresh (rebuilds), Download all, reminder toggle, more (edit hobby, delete). Track list; like/dislike/skip/complete send hobby feedback. Autoplay when opened from "Play now".

**Hobby input.** Display title "Your routine", a large multiline field (`md`, `surfaceDim`, up to 5000 chars, counter), example chips that insert sample sentences, primary "Find my hobbies" (shows progress while `/hobbies/analyze` runs).

**Hobby review.** List of extracted hobbies as editable cards: activity text, mood chips (7), day chips, start/end time pickers, notifications toggle, remove. "Unresolved" sentences shown as a note. "Add a hobby" outline button. Primary "Create playlists". Back asks "Discard your changes?" (guard). The analysis is saved to a file, so it survives restarts.

**Mix (reco: / daily:).** Header card with collage and gradient, title, subtitle ("Made for you today"), Play / Shuffle. Track rows with a reason chip ("Because you like …") → **Why this song** sheet (reason text, factors as small bars, "More like this", "Not for me"). "Not for me" removes the row with an undo toast. Locked state (personalisation off / under 18): explanation card with a link to Settings.

**Library.** Display title "Library" with a "+" (create playlist → name dialog → User playlist with Add songs open). Quick-access 2×2 grid: Liked Songs (count), Downloads (count), Recorded Songs, Recently Played. Filter chips: Playlists / Hobby playlists. List of playlists (64 dp rows with 48 dp covers) and a dashed-outline "Create playlist" tile.

**Liked Songs.** Header band in navy with a large heart, "N songs", Play / Shuffle / Download all; list newest first; unlike from the row with undo toast.

**Downloads.** Header: "Downloads", "N songs · 1.2 GB · 8 GB free". "Downloading N songs…" progress card when active. List with a remove "−" per row; "Remove all downloads" (danger, confirm). Offline: likes and add-to-playlist hidden. Empty state differs online/offline. One-time card about re-downloading after the upgrade.

**User playlist.** Header: cover (tap to change → image crop, or generated collage), name, description (tap to edit inline or via dialog), "N songs · 42 min". Actions: Play FAB, Shuffle, Add songs (sheet with search + catalogue list, checkmarks), Download all, Share (sheet: create/copy link, system share, revoke), more (rename, edit description, remove cover, delete with confirm). Track list with drag handles in "Edit order" mode (lift spring) and swipe/menu remove.

**Shared playlist (read-only).** Same header layout without edit actions, "by <owner>", Play / Shuffle, track list (no likes), "Save a copy" primary (signed in) or "Sign in to save a copy" (signed out).

**Recently Played (new).** Title "Recently played", list from `/library/recent?limit=50` with relative time ("2 h ago") in the meta line; Play from any row continues through the list. Empty state when personalisation is off explains why.

**Queue (overlay over the full player).** Dark `deep` panel sliding up to 85% height: "Now playing" row highlighted with `pAccent`, then "Up next" list with drag handles (reorder) and swipe-to-remove, shuffle/repeat toggles in the header, "Clear queue" text button. Back or swipe down closes it and returns to the player.

**Full player.** §8.3. Tabs above the artwork are not used (no lyrics data); the "more" menu holds: artwork mode, go to artist, add to playlist, share, credit and licence, sleep timer.

**Mini player.** §8.2.

**Insights.** Display title "Insights", period chips (7 days / 30 days / Year / All). Masonry of stat tiles: minutes listened (big numeral), plays, top artist (circle), top song (square), top genres (capsule bar chart in navy/ocean/teal), listening by hour (24 capsule bars), mood mix. "Monthly recaps" row of month cards → Recap. Share button exports nothing in 8.0 (hidden).

**Monthly recap.** Full-bleed navy page with large numerals in `onNavy`, sections: minutes, top song, top artist, top genre, new discoveries; "All insights" text button. 404 `NO_RECAP` → empty state "Listen a bit more this month to get a recap".

**Notifications.** Title "Notifications", "Mark all read" text button. Rows: kind icon in a cream circle, title, body (2 lines), relative time; unread rows have a navy dot and `surface` background, read rows plain. Tap → marks read and opens the link. Empty: "Nothing yet". A "Turn on notifications" card if the system permission is off.

**Record.** Device metaphor on a navy panel occupying the top 55%: input level meter (thin bars), live scrolling waveform with a fixed `record` red playhead, big numeral timer (mm:ss, tnum), "● REC" pulsing label. Below on `paper`: 88 dp `record` red round button (morphs to a rounded square while recording), Pause/Resume and Stop as 56 dp rounded-square secondary keys, Discard as a text button; countdown toggle (3 s). A note "Recording pauses if you leave the app". Permission rationale card when needed. A draft banner "Your last recording wasn't saved yet" → Review.

**Record review / compare.** Title field. Segmented pill "Cleaned | Original" switching at the same moment. Waveform (peaks) you can tap to seek, play/pause, time. Summary chips (e.g. "Noise −9 dB", "Loudness −14 LUFS", "Trimmed 1.2 s"). Primary "Save to Recorded Songs" with upload progress; "Re-record" and "Delete" (confirm). Processing state: progress ring and a step list (High-pass, Denoise, EQ, Trim, Compress, Loudness, Limit, Encode).

**Recorded Songs.** Title "Recorded Songs", storage line "120 MB of 500 MB used". List of recordings as cards: title, date and duration, small peaks waveform, play button, more (rename, choose Cleaned/Original, details sheet, delete). Empty: "Record songs playing near you" + "Record".

**Profile.** Large avatar (96 dp circle, tap → change/remove, round crop), name with edit pencil, email and phone lines. Stats row: liked songs, playlists, recordings, recently played (→ Recent). Music preferences card ("Edit" → onboarding editor). "Settings" row and "Insights" row. 

**Settings (new).** Grouped `surface` cards (`md`): Account (timezone picker, phone link/unlink with code), Reminders (toggle, exact times permission status, notification permission status, "Open system settings"), Privacy & personalisation (personalisation switch with under-18 lock note, Clear listening history (confirm), Reset recommendations (confirm), Remove profile details (confirm)), Player (artwork mode: Turntable / Disc / Cover with small previews), Storage (downloads size, "Space used by the previous version" with Free up), About (version 3.0.0, licences and credits note, "Updates are checked about every 15 minutes"), and a danger "Sign out" row.

**Add-to-playlist sheet.** Sheet with "New playlist" row at top (name dialog), then the user's playlists with covers; tapping one adds the song and shows a toast "Added to <name>" with "View". Songs already in a playlist show a check.

**Dialogs.** §8.10.

**Server waking screen** (signed out, or nothing cached). `paper` background, animated logo (slow 1.5 s pulse), "Waking up the server", "This can take up to a minute", and "Play your downloads" (signed in with downloads). Signed-in users normally see the waking banner on Home instead (`ARCHITECTURE.md` §10).

**Server down screen.** Card with `CloudOff`, "The server is not answering", "Try again" (primary) and "Play your downloads".

**Offline mode.** When the phone has no connection at launch and a session exists: Downloads screen as the only screen with the offline banner, the mini and full player, and "Try again". The nav bar is hidden. When the connection returns, the app switches to the normal Home without a restart.

**Albums.** Not built: the catalogue has no album data (`ARCHITECTURE.md` §13).
