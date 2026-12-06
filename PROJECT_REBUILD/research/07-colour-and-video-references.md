# UI reference analysis: main colour reference and "video references"

## TASK 1: Main colour reference
File: `UI/Main Colour Platete/Design grafis.jpg` (736x1308). It is a light music-app mockup: a "Music" header with a search pill, vertical tab labels (Recent / Album / Top), a large album card ("Nobody Gets Me", SZA, ocean photo), a navy curved panel holding a list ("Rzadytra Collection", 3 tracks), and a white bottom nav with three black icons.

### Extracted palette
I sampled pixels with System.Drawing, which is read-only. Hex values are exact samples; "≈" means a visual estimate.

| # | Hex | Where it appears | Role in the reference |
|---|-----|------------------|-----------------------|
| 1 | `#DFD9CB` | Top background behind header, tabs and card | Warm cream / "paper": the main light field |
| 2 | `#C5BFB3` | Search bar pill | Darker taupe-greige for inputs |
| 3 | `#FFFBF8` / `#FFFEF5` | "Music" title, "Search…" text, Album/Top labels, play icon | Off-white text on cream and photo |
| 4 | `#2F4463` (also `#2D4463`, `#2D415C`) | Large curved lower panel behind the track list | Deep slate navy: the main dark field |
| 5 | `#FFFFFF` / `#F7F7F7` | Bottom nav bar, track titles on navy | Pure white |
| 6 | `#050505` / `#000000` | Bottom nav icons (profile, home, share) | Near-black |
| 7 | `≈#3A4A66` (reads as navy) | Active vertical tab "Recent" | Navy text on cream |
| 8 | `#DDDDD5` / `#CED5CE` | "Rzadytra Collection" label and its indicator bar | Light grey-sage text on navy |
| 9 | `#356083`, `#275579`, `#4F779B` | Ocean photo, mid tones | Steel / ocean blue |
| 10 | `#093657`, `#061830` | Ocean photo, deep shadows near card bottom | Abyss navy |
| 11 | `#AFC5B8`, `#B2C7B6`, `#CBD7BF` | Second (peeking) card on the right, top | Misty sage / mint |
| 12 | `#92AFAB`, `#54848E` | Peeking card, lower part | Muted teal |
| 13 | `#8E9792` | Anti-aliased edges of vertical labels | Grey-sage mid-tone |
| 14 | ≈pink `#E8C8CF`, ≈amber `#B08A5A` | Thumbnails (Katy Perry cloud, Bieber diner) | Photo content only, not part of the system |

The core system is cream `#DFD9CB` + taupe `#C5BFB3` + slate navy `#2F4463` + white/black. Ocean blue and sage/teal come from the artwork.

### Proposed dark-mode-first tokens (derived only from the reference)
| Token | Hex | Derivation |
|-------|-----|------------|
| `bg-0` (app base) | `#0B1220` | Navy #4 pushed toward the photo's abyss `#061830` |
| `bg-1` | `#121B2C` | Step up |
| `bg-2` | `#1A2639` | Step up (sheets, nav bar) |
| `surface` | `#22314A` | Between bg-2 and navy |
| `surface-raised` | `#2F4463` | The reference navy, exact |
| `card` | `#263753` | Navy, slightly darker than raised |
| `card-hover` | `#31476A` | Card +~6% lightness |
| `border` / `divider` | `#3A4D6B` (subtle) / `rgba(223,217,203,0.10)` | Navy lifted, or cream at low alpha |
| `primary` | `#DFD9CB` | Reference cream: buttons, active tab, play button |
| `primary-strong` | `#F2EEE6` | Cream lifted (pressed/emphasis on dark) |
| `secondary` | `#4F779B` (fills) / `#7FA2C2` (text/links) | Ocean steel blue; the lighter tint is for text |
| `accent` | `#B2C7B6` | Sage from the peeking card (progress, highlights, "now playing") |
| `accent-alt` (teal) | `#54848E` | Teal (charts, waveform) |
| `text-primary` | `#EFEBE2` | Cream, near-white |
| `text-secondary` | `#C5BFB3` | Search-bar taupe |
| `text-dim` | `#8E9792` | Grey-sage edge tone |
| `on-primary` | `#2F4463` | Navy text on cream buttons (the reference's own pairing) |
| `success` | `#7FB89A` | Sage pushed greener |
| `warning` | `#D9B26F` | Warm sand, a more saturated relative of the cream |
| `danger` | `#D9776F` | Muted terracotta, same chroma family |

### Gradients
1. **Abyss** (screen/hero background): `linear-gradient(180deg, #2F4463 0%, #121B2C 55%, #0B1220 100%)`.
2. **Ocean card** (now-playing / featured card scrim): `linear-gradient(160deg, #4F779B 0%, #275579 45%, #061830 100%)`. Use it as a text-protection scrim at `linear-gradient(180deg, transparent 40%, rgba(6,24,48,0.85) 100%)`.
3. **Sea mist** (accent chips, progress fill, peeking card): `linear-gradient(135deg, #CBD7BF 0%, #B2C7B6 40%, #54848E 100%)`.
4. **Paper to navy** (onboarding / light-to-dark hero, which echoes the reference's curved split): `linear-gradient(200deg, #DFD9CB 0%, #C5BFB3 35%, #2F4463 70%, #0B1220 100%)`.

### Contrast estimates (WCAG 2.x, relative luminance calculated by hand)
| Text | On `bg-0 #0B1220` | On `surface-raised #2F4463` |
|------|-------------------|-----------------------------|
| text-primary `#EFEBE2` | ~15.7:1, AA/AAA pass | ~8.3:1, AA/AAA pass |
| text-secondary `#C5BFB3` | ~10:1, pass | ~5.3:1, AA pass |
| text-dim `#8E9792` | ~6.2:1, AA pass | ~3.3:1, **fails body text**, passes large text/UI only |
| accent `#B2C7B6` | ~10.7:1, pass | ~5.6:1, pass |
| secondary text `#7FA2C2` | ~7:1, pass | ~3.7:1, large text only |
| secondary fill `#4F779B` as text | ~3.9:1, large/UI only | ~1.6:1, fail (use only as a fill) |
| on-primary `#2F4463` on primary `#DFD9CB` | ~7.0:1, AA/AAA pass | — |
| success / warning / danger | ~8 / ~9.3 / ~5.9:1, all pass | ~4.2 / ~4.9 / ~3.1:1: warning passes; success and danger are large text/icons only on raised surfaces |

Rule of thumb: keep `text-dim` and `danger` text on `bg-0` to `surface`, never on `surface-raised`.

### Light theme
Yes. The reference is mainly a light design: a cream top field with a white bottom bar, and navy used as a contrasting block. A light theme falls out naturally:
- bg `#F7F5EF` / `#DFD9CB`
- input `#C5BFB3`
- text `#2F4463` (~7:1 on cream, ~10:1 on `#F7F5EF`)
- muted text `#5A6B85`
- navy `#2F4463` as the primary fill, with cream `#FFFBF8` on it

The dark theme above is an extrapolation toward the reference's navy. The reference itself is not dark mode.

---

## TASK 2: "Video References"
Folder: `UI/Video References/`. It holds 4 `.jpg` stills. **Every file name is a generic Klickpin/Pinterest SEO title (blessings, car habits, dinner recipes, wedding hair) that has nothing to do with the image content.** All four images are mobile UI design shots, not recipe, hair or car content. The names are evidently auto-generated by the download site, so treat them as meaningless.

### 1. `From Klickpin.com- Blessed daily blessings … pin-id-1090293391091538012.jpg`
**Shows:** two iPhone mockups on an olive-grey background (3200x2400 original).
- **Left phone:** a coral-red (≈`#EC6A64`) onboarding screen. A stack of big darker-red words fills it ("Goal-setting, Dedication, Workflow, Efficiency, Concentration, Discipline, Balance, Productivity, Task-manager, …ance"). Over them sit a large pale-yellow four-point star shape, the black word "Focus.", and an outlined pill button "Get Started >".
- **Right phone:** a "Welcome back, Celeste" dashboard. It has an avatar, a filter icon, and a white "SCREEN TIME" card (a "Thu, June 20" date pill, a calendar button, stats 2:41 Today / 0:12 Last hour / 23 Phone pickups). Below that is a green smoothed line chart with a vertical scrubber line and dot at 8 PM, a pale-yellow "FOCUS SCORE 8.5 Good" card with a red star and a "Most used" stack of app icons, a "7% less than last week" message, and a coral "Start Focus Session / Last session: 2 hours ago" button.

**Video frame or not:** it looks like a **static presentation shot** (Dribbble-style two-phone composition). I see no recording indicator, motion blur or step frames.

**Evidence of motion:** none visible.

**Inference (unverified):** the chart's scrubber line and dot suggest an interactive drag-to-scrub. The star overlapping the word list suggests an animated onboarding (words scrolling or the star scaling in), but nothing in the image proves it.

### 2. `From Klickpin.com- Bold clean car habits today … pin-id-963488914052895942.jpg`
**Shows:** one iPhone on a white background with a light "Library" music screen.
- A black "✦ Plus" pill at top right and a "Recently played" white rounded list card with 8 rows: gradient abstract artwork, title, artist and duration (Low Orbit 3:42, Saltwater Radio, Neon Orchard, Afterlight, Copper Sky, Slow Tide, Glasshouse, Velvet Static).
- Below that, a card labelled "One line" containing the code `.growSheet(isPresented: $showPaywall,` (cut off).
- Overlapping it, a floating mini-player for "Low Orbit / Paper Harbour" with play and heart buttons, with a second card edge visible underneath (a stacked look).

**Video frame or not:** **yes, very likely a frame from a screen-recorded UI demo video.**
- Evidence: a red pill with a record dot in the status bar (the iOS screen-recording indicator).
- Evidence: a code snippet card that explains a component.
- Evidence: a battery badge reading "64".

**Inference:** this demos a SwiftUI component called `growSheet`. Most likely the mini-player grows or morphs into a sheet (here a paywall, given `$showPaywall` and the "Plus" button). The stacked shadow under the mini-player hints at the sheet's collapsed state. The exact animation (spring, scale, corner-radius morph) cannot be seen in one frame.

### 3. `From Klickpin.com- Discover these 20 Luxury easy dinner recipe ideas … .jpg`
**Shows:** one iPhone on a near-black background with a faint grid. It is a dark movie-showtimes app.
- A top segmented control with an organic curved, notched shape: "Coming Soon", "Now Playing" (active) and "Tomorrow >" in an outlined pill.
- A large metallic-gradient date "12 JUN".
- A movie poster card ("Nobody 2", Bob Odenkirk) with "1h 30m" and "Action" chips. Several thin card edges are stacked behind and above the poster.
- A floating dark pill bottom nav: home, an active ticket/reel icon with a "Moves" label, a bell, and a profile icon.

**Video frame or not:** **likely a frame from a UI animation video.**
- Evidence: the vertical 720x1280 format, typical of a reel/short.
- Evidence: the faded, slightly blurred layered card edges above the poster, which look like a card-stack or deck mid-transition.
- Evidence: the soft dark glow around the card.
- No recording indicator or arrows.

**Inference:**
- A vertical card-stack/deck carousel: swiping changes the poster, and the cards behind fan or compress.
- The date header likely animates (counter roll) when switching between Now Playing and Tomorrow.
- The curved tab background likely slides between tabs (a "gooey" morphing indicator).
- The bottom nav shows an expanding pill, where the active icon reveals its label.

### 4. `From Klickpin.com- Save these 9 Dreamy wedding hair ideas … .jpg`
**Shows:** one iPhone on a beige background with a light habit-tracker app.
- A horizontal row of round avatars at the top: the centre one is large and in focus, the side ones are cut off at the screen edges. A "+" button sits next to them, with the caption "Press & hold to log a habit".
- Rounded hexagon tiles in a honeycomb layout, each with a gradient fill:
  - yellow-orange "24 do skin care daily, 3 comments"
  - grey "0 walk 45 min every 3 days"
  - salmon "12 do push ups daily, 2 comments"
  - cyan-to-lime "2 read 10 pages daily"
- More hexagons are partly visible off the left and right edges.
- A black speech bubble ("You're on 🔥 man!", 20m ago) with an avatar.
- A black bottom bar with a pencil icon and the serif text "How are you today?".

**Video frame or not:** **likely a frame from a UI interaction video.**
- Evidence: the explicit gesture instruction "Press & hold to log a habit".
- Evidence: tiles and avatars cut off at the edges, implying a pannable canvas or carousel.
- Evidence: one tile is faded at the right edge.
- No recording indicator, motion blur or arrows.

**Inference:**
- A press-and-hold gesture on a hexagon fills or completes it, and the count increments (the check-drop icon appears on completed habits; the plain dot means not done yet).
- The honeycomb is a 2D free-pan canvas.
- The avatar row is a snap carousel that switches between friends' boards.
- Comment bubbles pop in as social reactions.

### Summary
| File | Real content | Animation evidence |
|------|--------------|--------------------|
| Blessed… | Focus / screen-time app, 2 phones | None (static shot) |
| Bold clean car… | Music Library + `.growSheet` mini-player→sheet | Strong (iOS recording indicator, code card) |
| Luxury dinner… | Dark movie app, stacked poster cards | Moderate (stacked/blurred card layers, reel format) |
| Wedding hair… | Hexagon habit tracker | Moderate (press-and-hold instruction, cut-off pannable layout) |

No files were created or changed. Hex values for Task 1 come from read-only pixel sampling of `UI/Main Colour Platete/Design grafis.jpg`. The images have no line numbers, so evidence is cited as positions within each image.