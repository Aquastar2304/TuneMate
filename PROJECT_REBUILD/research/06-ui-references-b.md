# TuneMate UI reference analysis (13 listed images)

All files are in `UI/Image References/`. I opened every listed image with Read. `Music player app UI.jpg` and `Music player app UI (1).jpg` are byte-identical (same MD5, 645b0927…), so they get one analysis. The folder also holds about 15 more images that were not on the list (for example `Kept_ A private archive for your record collection.jpg`, `Aivo _ AI Meditation Mobile App.jpg`, `download (1-4).jpg`, `i've been overly obsessed w_ music…jpg`). I did not analyse them. `UI/Main Colour Platete` and `UI/Video References` also exist and were outside scope. The images have no line numbers, so I cite file paths only. The px values below are estimates scaled to a 390pt-wide phone.

---

## 1. The user's own images (highest priority)

### 1a. `WhatsApp Image 2026-12-02 at 01.44.54.jpeg`: turntable full player, light theme with a green wash

- **What it is:** a Pinterest screenshot ("Music App Ui De…") of one full-screen now-playing screen from a Chinese music app (tabs read 推荐 / 歌曲 / 歌词, i.e. Recommended / Song / Lyrics).
- **Layout, top to bottom:**
  - Back chevron at top left.
  - A centred 3-tab text switcher (Recommended / Song / Lyrics). The active tab is darker, and thin vertical dividers separate the tabs.
  - At top right, a cast/antenna icon and a share-out icon.
- **Artwork, the main idea:** a photoreal skeuomorphic turntable deck, roughly 85% of screen width and almost square.
  - The plinth is brushed aluminium with about 24px corner radius and a soft drop shadow.
  - A black vinyl record is in the centre. The album art is the round centre label, about 45% of the record diameter.
  - A tonearm with a headshell rests on the record at top right.
  - There is a small power/speed slider at bottom left, a pitch slider at bottom right, and a logo mark at top left.
  - Implied motion: the record spins while playing and the tonearm lifts on pause.
- **Metadata:**
  - Title "Winter Bear" in large bold sans, about 26px, left-aligned.
  - Artist "V", then a small grey quality chip ("标准" = Standard).
  - A grey sub-line "Winter Bear - V".
  - An outline heart, about 28px, aligned right on the title row.
- **Action row (5 icons spread evenly):** karaoke mic, audio effect / "off" toggle (a waveform icon with superscript "off"), download, comments with a count bubble, and a vertical more menu.
- **Seek bar:**
  - Thin, about 2px. The played part is black and the rest is light grey.
  - Small solid black thumb, about 10px.
  - A second, smaller dot marks a point further along. It could be a buffer or chorus marker; exact meaning unclear.
  - Times 00:28 / 03:31 in small grey text at the ends, under the bar.
- **Transport row:**
  - Repeat at far left, playlist/queue at far right.
  - Prev and next are solid black glyphs.
  - Play/pause is an outline circle, about 64px, with a 2px black stroke and solid pause bars. It is not filled.
- **Background:**
  - White at the top, turning into a soft mint/green gradient below the metadata.
  - The green looks like it is taken from the artwork (the grass in the cover photo).
  - The whole card has large rounded corners.
- **Typography and density:** neutral grotesk; generous gaps between the four zones (header, deck, metadata, controls).
- **Adopt for TuneMate:**
  - An optional "turntable" or "vinyl" artwork mode in the full player: a record that spins with album art as the label, plus a tonearm that responds to play/pause.
  - Tabs above the artwork for switching to Lyrics and Recommended/Related.
  - A row of secondary actions above the seek bar (heart, download, queue, more), including the download action.
  - An outline-ring play button, and a background tinted from the artwork's colours.
- **Ignore:** the karaoke and comments icons (unclear whether TuneMate has these features), the Chinese quality badge, and the Pinterest chrome.

### 1b. `WhatsApp Image 2026-12-02 at 01.45.46.jpeg`: immersive blob-art full player, dark gradient

- **What it is:** a Pinterest screenshot ("Julia") of an Android music app's now-playing screen.
- **Header:**
  - Collapse chevron (partly hidden by Pinterest's back button).
  - Centred title "julia (Explicit)" in white, about 20px.
  - Under it, a grey marquee/ellipsis line: artist, title and album.
  - At top right, a "dts" audio-effect badge and a play-queue/cast circle icon.
  - Two page dots below the header show a horizontally swipeable pager. The second page is probably lyrics; unclear.
- **Artwork:**
  - A circular crop, about 75% of screen width.
  - Two or three translucent, offset, organic "blob" rings surround it in lavender and pink.
  - Tiny glowing particles float around it.
  - Implied motion: the blobs morph or pulse with the audio (an audio-reactive visualiser) and the art may rotate slowly.
- **Background:** full-bleed gradient taken from the artwork, deep indigo/purple at the top to magenta/red at bottom right, with soft bokeh. There are no card surfaces at all.
- **Action row:** heart, download, share (node icon), vertical more. These are thin-line icons in white at about 70% opacity, centred together rather than spread edge to edge.
- **Seek bar:**
  - Thin, about 2px, in white. The rest of the track is white at about 30%.
  - Large white circular thumb, about 16px.
  - The times 02:26 and 04:20 sit inline on the left and right of the bar, not below it.
- **Transport:**
  - Shuffle at far left, queue/lyrics at far right.
  - Prev and next sit in translucent frosted circles, about 52px.
  - Play/pause sits in a larger translucent frosted circle, about 88px.
  - All three are glass discs with white glyphs: glassmorphism without borders.
- **Adopt for TuneMate (combined with 1a, these show the strongest stated wish):**
  - An immersive full player whose gradient background is taken from the artwork.
  - Circular artwork with an audio-reactive glow or blob ring.
  - Frosted-glass circular transport buttons.
  - Inline times beside the seek bar.
  - A swipeable pager (art, then lyrics).
- **Read across both images:**
  - The user wants the **full player to be the showpiece**, with expressive animated artwork (a spinning vinyl or a pulsing blob) and colour taken from the cover.
  - Both have the same action row: heart, download, share/more.
  - Both put repeat or shuffle and queue at the ends of the transport row.
- **Ignore:** the dts badge, unless an audio-effects feature exists.

---

## 2. The other listed references

### 2. `Make Your Music App Look as Good as It Sounds with Free UI Kits.jpg`: bold poster-style players
- **Screens:** four now-playing screens side by side ("Two Week" in sky blue, "Higher" in red, "2S Shuffle" in black, and a cropped blue one).
- **Surface and colour:** each screen is one flat, saturated colour that matches its artwork. Corner radius is about 28px.
- **Artwork:** a cut-out illustration that bleeds off the top and sides. There is no square cover frame.
- **Header:** a small back chevron, a centred tiny label "Recent added", and a hamburger icon.
- **Type:** huge heavy display title (about 44px, weight 800) cropped at the screen edge. Below it, an artist name at about 22px semibold and a micro meta line (album · year, with a tiny avatar).
- **Controls:**
  - Thin seek line with a small white thumb, about 10px.
  - The time as "1:48 / 4:08" in bold small text below the bar.
  - The play button is a solid white circle, about 56px, with a coloured glyph, sitting at the right end of the seek row.
  - Below that, two small translucent circle buttons (heart, shuffle), about 32px.
- **Density:** sparse and editorial.
- **Interaction implied:** swipe horizontally between tracks or cards.
- **Adopt:** a background colour per track taken from the art, oversized title type, and a compact play button on the seek row (good for a "Now playing" hero card on Home).
- **Ignore:** cut-out art, since real covers are square.

### 3. `Music App Layout.jpg`: dark theme with acid-lime accent, home and player
- **Left screen (player):**
  - Large circular artwork, about 75% of width.
  - Centred title "Spooky Playlist" and a subtitle.
  - A **sparse vertical-tick waveform** used as the scrub or visualiser.
  - A thin white progress bar, then minimal prev/pause/next glyphs with no circles.
- **Right screen (home):**
  - Greeting "Good Morning! @DESIGNSBYKARŪN".
  - An avatar square and a lime hamburger button (about 12px radius) at top right.
  - A large script headline "What Will You Listen Today?" next to a lime music-note glyph.
  - Search field (about 12px radius, 1px grey border) with a mic button and a filter button.
  - "Discover your favorite artist" as a horizontal row of portrait cards (about 8px radius) with names below.
  - "Recently Listened" as a table (#, Title, Artist, Album, Duration) with header actions: play, download, share, more. The current row is filled lime with black text; other rows are dark grey bars.
  - A **docked mini player** at the bottom: thumbnail, title / "by artist", repeat, prev, a lime play circle, next and shuffle, plus a small chevron handle above it to expand.
- **Colour:** near-black #111 surfaces with lime #C6F000 as the single accent and white text.
- **Background:** a faint grid texture.
- **Adopt:**
  - A personalised greeting header.
  - Search with mic (voice search) and filter.
  - An artist carousel.
  - Highlighting the currently playing row with the accent colour.
  - A mini player with a visible expand handle.
  - One loud accent colour on a dark base.
- **Ignore:** the script font and the desktop-style table columns, which are too dense for mobile.

### 4. `Music App UI Design _ Music Streaming Mobile App Concept.jpg`: soft light neumorphic/glass
- **Onboarding screen:**
  - Translucent frosted vinyl discs and a clear cassette as hero objects.
  - A large stacked headline "New / Age Of / Music" with the middle line grey.
  - A full-width pill "Get Started" button, about 28px radius, with a soft inner and outer shadow.
- **Explore screen:**
  - A **curved, arc-shaped list**. Circular artwork, about 64px, follows a vertical arc, and the text is rotated and fades with distance.
  - The focused item, "Day light", is horizontal and full contrast inside a white pill row with a "Play" pill.
  - Items above and below rotate away, like a wheel or picker.
  - Bottom nav: three thin-line icons (home, planet/explore, bookmarks) with no labels.
- **Colour:** off-white to lavender (#EEF0F8) with frosted cards and corner radius about 24px.
- **Adopt:**
  - A wheel or arc carousel as a playful browse or "spin for a song" mode.
  - Frosted translucent surfaces.
  - A light mode palette.
- **Ignore:** an arc list for long lists, because it hurts usability.

### 5. `Music player app UI.jpg` = `Music player app UI (1).jpg` (identical): editorial recorder/player
- **What it is:** an iPhone mock of a "Now playing" screen for a scent journal (Zielinski & Rozen).
- **Top half (light card, bottom radius about 32px):**
  - Square ghost back button (about 10px radius, 1px border) and a thumbnail button.
  - A large **serif** title, about 34px, condensed didone style.
  - A grey sub-line.
  - A huge serif timer "00:13:45".
  - A **scrolling waveform**: black vertical bars to the left of a red playhead line with a red dot on top. The recent segment is highlighted in a red gradient block, and the future part is a dotted baseline.
- **Bottom half (dark):**
  - A dark card (about 16px radius), "Top notes", with a close X, helper text and white pill chips (Bergamot, Pink Pepper, Berries).
  - Three large, square-ish **soft 3D keys** (about 14px radius): record (red dot), stop (grey square), pause. They look like hardware buttons.
- **Adopt for the Record screen:**
  - A big timer.
  - A live waveform with a red playhead.
  - Hardware-like record, stop and pause keys.
  - Tag chips for labelling a recording, which could map to song or mood tags.
- **Ignore:** the serif for core UI, though it could serve as an accent.

### 6. `Music Podcasts Mobile App UI Design.jpg`: "Mtouch" dark purple app (full flow)
- **Screens:**
  - **Splash:** dark, with a logo.
  - **Onboarding:** a serif headline and an album card with an arrow ring button.
  - **Home:**
    - "Good Evening" with avatar and name.
    - A row of circular artist avatars.
    - "Recently Played" with square cards (about 10px radius) and "See all".
    - "Top Daily Playlist" list rows.
  - **Player:**
    - Full-bleed photo artwork in the top 55%, fading into black.
    - Centred title/album.
    - A **waveform seek bar** in purple and white with times.
    - Shuffle, prev, a purple filled play circle (about 56px), next, repeat.
    - Below that, a "Trending songs" carousel.
    - A mini player above the tab bar, even on this screen.
  - **Profile:**
    - Avatar, name and date, plus an "Edit" pencil.
    - Rows: Customer ID, Change Password, Change Email, Email preferences.
    - "Connect with Facebook" toggle.
    - Playback, Audio Quality, Video Quality.
    - Red "Delete Account".
  - **Playback settings:** toggles for Offline, Gapless Playback, Automix, Hide unplayable songs and Auto Normalization, plus a Volume Level slider (Loud / Normal / Quiet).
- **Navigation:** a 4-tab bottom bar (home, search, music/library, profile). Icons only; the active one is tinted purple or orange.
- **Colour:** black/charcoal with violet #7B4DFF and an amber/orange secondary.
- **Type:** serif headings with a sans body.
- **Adopt:**
  - The structure of the Profile and Playback-settings screens.
  - A waveform-style seek bar.
  - A "related/trending" carousel under the player.
  - Circular artist chips on Home.

### 7. `Quiz - Mobile App designed by Bayu Aji Sadewa for Korsa_.jpg`: playful light UI (not music)
- **Screens:** onboarding, home and leaderboard.
- **Style:**
  - Off-white #F4F1EC background.
  - Condensed heavy display type ("Quiz").
  - Black pill CTAs.
  - A large colour card (about 24px radius) with a halftone collage, a "Tech" chip and a heart button, in a peeking horizontal carousel.
  - "Recent Played" rows with a coral "Play again" pill.
  - **A floating pill tab bar**: a white capsule with a shadow; the active tab expands into a black pill with icon and label ("Home", "Ranking").
  - The leaderboard has circular avatars with medal badges and coloured score circles.
- **Adopt:**
  - The floating, expanding-pill bottom nav.
  - A peeking card carousel.
  - A "Play again" pill on recent items, mapping to "Jump back in".
  - A diamonds/points chip, if any gamification exists (unclear; none known).

### 8. `Slava Kornilov.jpg`: bento widget grid
- **What it is:** a moodboard of bento tiles around a phone.
- **Tiles:** a views bar chart, weather, a big clock "22:34" with a pause button, a quick-action 2x2 (Receive, Transfer, History, Menu), an analog clock, a "Hi Slava! Check Your Working Tasks" green card, an orange "New Followers +5" tile, an app-icon tile, avatar clusters, and timers.
- **Style:**
  - Tiles have about 24-28px radius, flat pastel fills (mint #C9F5C0, lilac #E4D4FF, lemon #F2F55A, orange #FF5A1F) and no shadows.
  - Huge numeric type, about 64px bold, with grey secondary lines in the same size ("Check Your / Working Tasks").
  - Tiles sit about 8px apart.
- **Adopt:**
  - A **bento Home**: a greeting tile, a now-playing tile, a listening-stats tile (minutes or plays this week as a bar chart), a quick-actions 2x2 (Record, Recorded Songs, Liked, Downloads), and a notifications-count tile.
  - The two-tone headline technique: line 1 black, line 2 grey.

### 9. `Sleep tracking.jpg`: yellow single-colour dashboard
- **Elements:**
  - A dashed-circle back button.
  - A horizontal date strip; the selected day is a black pill and some days have red dots.
  - A large metric "76%" over a soft moon shape.
  - A three-column stat row.
  - A black "Add data" pill plus circle icon buttons.
  - A "Summary" with a "Today" dropdown pill and a segmented bar chart (solid, outlined and dashed bars).
  - **A dark tab bar with a raised pink circular "+" FAB in a notch** in the centre.
- **Colour:** mustard #F2D46A with black.
- **Adopt:**
  - A centre FAB in the tab bar for **Record**, raised in a notch, which suits a "capture a song nearby" action.
  - A stats view for listening history.
  - A date strip for history.

### 10. `theprocess.jpg`: line-art hardware recorder (a Teenage Engineering-style device)
- **Device:**
  - A speaker grille along the top.
  - A display with a dB badge ("78 dB"), an L/R level meter, Bluetooth and battery icons.
  - A centred waveform with a dotted baseline.
  - H / M / S labels over a big thin "00:04:34".
  - "● REC" indicator.
- **Controls:**
  - A 2x2 grid of square keys: stop, play, a wave/effect key and a record dot.
  - A **large central jog knob** (a dark circle with a white dot) overlapping the grid.
- **Style:** monochrome, 1.5px outlines, about 12px radius.
- **Adopt for Record:**
  - The device metaphor.
  - A live input-level meter (dB).
  - H/M/S timer labels.
  - A REC indicator.
  - A big rotary/jog control for scrubbing.

### 11. `Voice note design app icon _ Landline design, Recording app design, Player ui.jpg`: voice memos (Nina Skrbic)
- **Layout:**
  - A giant condensed bold "VOICE MEMOS" headline that the content overlaps.
  - The memo list is a **stack of large circular dials** (each about 80% of width) with tick marks around the edge, like a jog wheel.
  - The top dial holds the title "Terms Discussion", a black play circle (about 64px), -10 / +10 skip ring buttons and a duration.
  - Lower dials ("Invoice Reviews", "Meeting…") recede and fade.
- **Record button:** a red record button (about 56px) inside a black bottom bar with a notch-shaped bulge, ringed by dotted progress ticks, captioned "Hold to record a new memo".
- **Colour:** light grey #E9ECEC, black and signal red #FF3B1F.
- **Interactions implied:** hold to record, rotate a dial to scrub, scroll the stack.
- **Adopt:**
  - Hold-to-record with a dotted ring that fills.
  - Dial-style scrubbing.
  - Red used only for recording.
  - A stacked card list for Recorded Songs.

---

## 3. Synthesis: shared design language

**Overall direction.** Pair a dark, immersive player whose colour comes from the artwork (WhatsApp 2, Music Podcasts, Music App Layout) with bold, playful, poster-like surfaces elsewhere (UI Kits, Slava bento, Quiz). Recording should feel like a physical device (theprocess, Music player app UI, Voice memos). The user's own picks emphasise animated, tactile artwork (vinyl and blob) and frosted glass controls.

**Corner radii (px)**
| Token | px | Used for |
|---|---|---|
| xs | 6 | chips inside rows, quality badges |
| sm | 10 | list thumbnails, album squares in rows |
| md | 16 | content cards, search field, settings groups |
| lg | 24 | hero cards, bento tiles, sheets |
| xl | 32 | full-player panel, bottom sheet top corners |
| pill | 999 | buttons, chips, floating tab bar, mini player |
| circle | 50% | artist avatars, transport buttons, player artwork in "disc" mode |

**Spacing.** 4pt base, steps 4 / 8 / 12 / 16 / 20 / 24 / 32 / 48.
- Screen gutter: 20px.
- Gap between sections: 28-32px.
- Gap between cards in a row: 12px.
- Gap between bento tiles: 8-10px.
- List row height: 64px with a 48px thumbnail.
- Density: airy on Home and the player, medium in lists.

**Type scale.** One geometric or grotesk sans: Inter, Manrope or Satoshi-like. Optionally a condensed heavy display face for big headlines (Quiz, Voice memos).

| Role | Size / weight |
|---|---|
| Display | 40 / 800, tight -2% tracking (screen titles, oversized player title) |
| H1 | 28 / 700 (greeting, two-tone: line 2 at 45% opacity) |
| H2 / section | 20 / 700, with "See all" at 13 / 600 on the right |
| Title | 16 / 600 |
| Body | 14 / 400 |
| Meta | 12 / 500 at 60% opacity |
| Timer / mono numerals | 48-56 / 300, tabular figures (Record) |

**Surfaces and colour**
- Dark base #0B0B0F, elevated #16161C, card #1E1E26. A 1px hairline at rgba(255,255,255,0.06) instead of shadows.
- Glass: rgba(255,255,255,0.10-0.16) with backdrop blur 20-30px, used for player transport buttons, the mini player and the floating nav.
- Dynamic colour: take a dominant and a vibrant colour from the artwork. Use them for the player gradient (top to bottom, 2-3 stops plus bokeh) and for tinting the hero card on Home.
- A single brand accent for selection and active states. Lime (Music App Layout) or violet (Music Podcasts) are both supported by the references; `UI/Main Colour Platete` probably decides this and was not opened.
- Red #FF3B30 is reserved only for recording and destructive actions.
- Light mode optional: off-white #F3F2EF with lavender-tinted frosted cards (Streaming Concept, Quiz).

**Iconography.** Line icons at 1.75-2px stroke with rounded caps, 24px size (Lucide/Phosphor style), switching to filled when active. Transport glyphs are solid. There is no icon clutter: at most 4-5 actions per row.

**Elevation.** Mostly flat. Shadows only on floating elements (nav, mini player, FAB): about 0 8px 24px rgba(0,0,0,0.35).

**Motion implied**
- A vinyl that spins at 33 rpm while playing and eases to a stop on pause, with the tonearm swinging in and out.
- A blob or glow ring around the artwork that reacts to the audio.
- The mini player expands into the full player as a shared-element transition (art grows; background crossfades to the gradient).
- The active pill in the floating nav slides and expands.
- Carousels show the next card peeking and snap into place.
- The arc/wheel list rotates (optional).
- On Record: hold-to-record fills a dotted ring, the live waveform scrolls left past a fixed red playhead, and the timer counts with tabular figures.
- Gradients crossfade over 400-600ms when the track changes.

---

## 4. Screen-by-screen recommendation

**Home**
- Header: a time-based two-tone greeting ("Good evening," then "Naveen" or a rotating message line in grey). This matches the existing greeting feature in commit 4767cfe. Avatar on the right, a bell for notifications.
- Hero: a "Now playing / Jump back in" card (24px radius) tinted with the artwork colour, with an oversized title and an inline play button (UI Kits).
- Then a bento block (Slava): Recorded Songs, Liked, Downloads, and a weekly listening stat.
- Then horizontal rows: circular artists, square "Recently played" (10px radius) with "See all", and Regional or moods.
- Mini player and floating nav at the bottom.

**Search / Browse**
- A large "Search" title.
- A 16px-radius search field with **mic (voice) and filter** buttons (Music App Layout).
- Recent searches as chips.
- A Browse grid of colourful 2-column genre or regional tiles (16px radius, label at top left, tilted art at bottom right).
- Results grouped into Songs, Artists and Albums, with the current song's row highlighted in the accent colour.

**For You**
- A peeking carousel of large mixes (24px radius, Quiz-style) with the gradient taken from the art.
- An optional "spin" wheel or arc picker for discovery (Streaming Concept), used for a short list only.
- Then "Because you played X" rows.

**Library**
- Segmented pills: Playlists / Liked / Downloads / Recorded / Artists.
- A grid or list toggle.
- List rows 64px with a 48px thumbnail at 10px radius, a downloaded indicator, and a more menu.
- A "Create playlist" tile with a dashed border.

**Playlist**
- Large cover (about 60% of width, 16px radius) centred over a gradient taken from the art, which collapses into the app bar on scroll.
- Title in display weight, then a meta line (owner · n songs · duration).
- An action row: download, shuffle, more, and a large accent play circle (56px) on the right.
- Track list with the active row highlighted in the accent colour.

**Full player (showpiece: follow the two WhatsApp images)**
- Background: full-bleed artwork gradient with bokeh (WA2).
- Header: collapse chevron, a centred tab switch (Song / Lyrics / Related) or a page-dot pager, and cast/share on the right (WA1 and WA2).
- Artwork, with a user setting for the mode:
  - (a) **Vinyl/turntable**: spinning record with the cover as label and a tonearm (WA1).
  - (b) **Disc + glow blob**: circular cover with an audio-reactive translucent blob ring (WA2).
  - (c) Plain square cover at 24px radius.
- Title at 24-26 / 700, left-aligned with the heart on the right (WA1). Artist below at 60% opacity.
- Action row: download, share, queue/lyrics, more.
- Seek bar: 3px, round 14px thumb, times inline at the ends (WA2). Optional waveform variant (Music Podcasts).
- Transport: shuffle / prev / play / next / repeat. Play is an 80px frosted-glass circle (WA2) or an outline ring in light mode (WA1); prev and next are 52px glass circles.
- Swipe down to collapse. Swipe left/right on the art to skip.

**Mini player**
- A floating pill (radius about 20px, 64px tall) of frosted glass sitting 8px above the floating nav.
- Contents: a 44px art thumbnail (10px radius, or circular and spinning in vinyl mode), title and artist, play/pause, next.
- A 2px progress line along the bottom edge, plus a small chevron grab handle (Music App Layout).
- Background tinted with the artwork's dominant colour. Tap or swipe up to expand with a shared-element transition.

**Record (capture songs nearby, matching commit 2883313)**
- A device metaphor (theprocess, Music player app UI).
- Top panel: an input-level meter (dB, L/R bars), a live scrolling waveform with a fixed red playhead, a large thin tabular timer with H/M/S labels, and a "● REC" indicator.
- Bottom: a large red record button in a notched dock with a dotted ring that fills while held ("Hold to record"), supported by tap-to-toggle.
- Secondary stop and pause keys styled as soft 3D squares (14px radius).
- After capture, a result sheet: the matched or cleaned song, tag chips (Music player app UI's "Top notes" chips), and Save to Recorded Songs.
- Recorded Songs list as stacked cards or dial cards with -10/+10 skip (Voice memos).
- Expose Record as a **raised centre FAB in the tab bar** (Sleep tracking).

**Profile**
- Avatar, name and an edit pencil.
- Optional listening-stats bento.
- Grouped settings cards (16px radius): Account (email, password), Playback (Offline, Gapless, Crossfade/Automix, Normalisation, Hide unplayable, Audio quality), Notifications, Downloads/storage, About.
- Toggles in the accent colour. A red "Sign out / Delete account" row at the bottom (Music Podcasts).

**Navigation (all screens)**
- A floating pill bottom bar of frosted glass, 16px from the bottom. The active tab expands into an accent pill with a label (Quiz).
- Tabs: Home, Search, [Record FAB], Library, Profile. For You sits as a section on Home or a top tab, or it can replace Profile, with Profile moved to the avatar.

---

## 5. Unclear or left out
- Which accent colour wins (lime or violet) is unclear. `UI/Main Colour Platete` was not opened because it was outside the listed files.
- The meaning of the second dot on the seek bar in WA1 is unclear (buffer or highlight marker).
- Whether TuneMate has lyrics, karaoke, comments, cast or audio-effects features was not checked in code. This was image-only analysis. Include those icons only if the features exist.
- The dial and arc list patterns look good but get harder to use for long lists. Keep them to short, showcase lists.