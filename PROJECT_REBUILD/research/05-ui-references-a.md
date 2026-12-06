# TuneMate UI Reference Analysis: Image Batch A (13 images)

Source folder: `UI/Image References/`. I opened all 13 images with Read. Pixel sizes come from System.Drawing. These are images, not code, so the evidence is the file path plus what is visible in it. Pixel values below are estimates scaled to a roughly 390pt phone width.

Note: the folder also holds 13 more images that this batch does not cover (for example "Music App Layout.jpg", "Music player app UI.jpg", "Sleep tracking.jpg", "theprocess.jpg", two WhatsApp screenshots), plus `UI/Main Colour Platete/Design grafis.jpg` and `UI/Video References/`. I did not analyse them.

---

## 1. `4594023562989439360.jpg` (236x177, very low resolution)
- **What it shows:** Three dark phones for a finance or storytelling app. From left: a splash screen with a huge headline ("Tell your financial story") and a yellow giraffe illustration; an "Overview" screen with a black-and-white bar chart; a dashboard of coloured tiles (orange, purple, red, lime) with numbers ("$20.03", "342%").
- **Layout:** Full-bleed editorial headline on screen 1. Screens 2 and 3 use a 2-column grid of tiles in mixed sizes (bento).
- **Navigation:** You can make out a small round button cluster at the bottom. The exact style is unclear at this resolution.
- **Cards:** Saturated solid fills, large radius (about 20-24px), flat with no visible shadow.
- **Typography:** Very large display text (about 56-64px) with mixed weights in one headline: bold sans plus a light outlined or italic "story". Looks like a geometric grotesk. The tiles use big numerals.
- **Colour:** Near-black base with neon accents: lime-yellow, violet, orange, coral red.
- **Background:** Solid black, no gradient that I can see.
- **Media:** No album art. Only the illustration and charts.
- **Interactions implied:** Unclear.
- **Adopt:** Mixed-weight hero headline for onboarding or empty states ("Tell your *music* story"). Coloured bento tiles on black for stats such as listening minutes and top genre.
- **Ignore:** Finance charts and the mascot. The detail is too small to read reliably.

## 2. `AI-Powered Mobile App for Restaurant Operations.jpg` (736x552)
- **What it shows:** Seven screens: Reports (illustration plus search plus list), Home ("Hi, Hanna", venue selector, alert card, venue capacity chart), AI chat ("AI Operations Lead"), Integrations (QuickBooks, Xero, Homebase as tilted coloured pills), Categories (stacked overlapping cards: High-volume, Local spot, Small eatery), Revenue (coral screen, big numbers, bar chart with a highlighted day), Operational Timing (clock dial).
- **Layout:** Black screens holding big coloured blocks. Each screen title is uppercase with a round back arrow on the left.
- **Navigation:** A floating dark rounded-rectangle bottom bar (radius about 16px) inset inside a coloured card, with 4 line icons. The active icon sits on a light square chip. A floating "+" FAB, red or yellow and circular, appears on the Reports and Chat screens.
- **Cards:** Solid flat colour (coral #F26B5B-ish, periwinkle #7B7BF0, butter yellow #F5C451, mint, pale blue), radius about 20-24px, no shadow. Categories shows stacked "file-folder" cards with offset tops. Integrations shows rotated pill cards.
- **Typography:** Condensed grotesk in UPPERCASE for titles ("REVENUE", "SMALL EATERY"), heavy, about 22-28px. Body is a small regular sans at 11-13px. Large numerals ("$156,900.67") at about 28px. Feels like Druk, Anton or Barlow Condensed for display plus Inter or Manrope for body.
- **Colour:** Charcoal #1E1E1E base, 4-5 pastel-saturated accents, cream text. Each screen takes one dominant accent.
- **Background:** Flat. Illustrations are hand-drawn and retro (two-tone ink).
- **Buttons and icons:** Round 32-36px icon buttons with a white or black fill and a diagonal "↗" arrow (used as an "open" affordance on cards). Dropdown pills with chevrons. Chat suggestion chips in pale teal.
- **Density:** Medium. About 16px card padding and about 8-12px gaps.
- **Interactions implied:** A stacked card deck that expands (Categories), horizontal day chips on the chart, an AI chat with quick-reply chips.
- **Adopt:** The stacked overlapping category cards (genres or moods as a deck you tap to expand). Uppercase condensed section titles. The "↗" open button on cards. A per-screen accent colour (for example, each genre or mood gets its own hue). Quick-reply chips for an AI DJ or Mood search.
- **Ignore:** Restaurant KPIs, the clock dial and the integration branding.

## 3. `Aivo _ AI Meditation Mobile App.jpg` (736x1022)
- **What it shows:** Three dark screens. Home: a horizontal date picker at the top, a glowing figure, "Reset Your Mind", a "Play Now" pill, an Energy Forecast card at 78% with a mini bar chart, and stats. Now Playing: a translucent body figure with labelled hotspots, a title, a dot-matrix progress or waveform, and two buttons ("Hold to finish", "Take a break"). AI Insights: a large orange arc gauge at 82/100, a mindfulness activity pill-grid heatmap, and a BPM slider.
- **Layout:** Single column, hero-first. The top 55% of Home is an ambient hero.
- **Navigation:** A bottom bar of 5 line icons. The centre item is an elevated orange pill (about 56x36, radius 18) holding the brand glyph, a "primary action in the centre" pattern. On Now Playing the bar becomes contextual player controls (10s back, centre orange, 10s forward).
- **Cards:** Dark grey #1A1A1A cards with radius about 20px on a near-black #0E0E0E background. No border, very subtle elevation through tone only.
- **Typography:** Clean neo-grotesk (Manrope, Inter or SF Pro). Hero title is light or regular at about 26px, not bold. Stats are large thin numerals ("78%" at about 36px light). Micro labels are 10-11px in grey. Sentence case throughout.
- **Colour:** Monochrome warm black plus one accent, a orange-to-amber gradient (#FF6A1A to #FFB070). The accent appears only on the active nav item, the gauge, the slider thumb and the hero glow.
- **Background:** A radial orange glow behind the hero fading to black, a soft blurred figure, grain likely. The mockup backdrop has vertical stripes (presentation only).
- **Player:** Full-screen and immersive. The art (figure) fills the background, with title and meta centred, a dot-grid waveform scrubber with a triangle playhead marker, a ghost "Hold to finish" button and a solid white "Take a break" pill.
- **Buttons:** White pill with a play icon ("Play Now"), height about 36px. Ghost pills with a 1px grey border. Tiny 2px-stroke line icons.
- **Density:** Airy. About 20px side margins.
- **Interactions implied:** Horizontal snapping date carousel, press-and-hold action, arc gauge drag, heatmap.
- **Adopt (high priority):** Album-colour ambient glow behind the Now Playing art. A single-accent dark theme. A dot-matrix waveform scrubber. A centre-accent pill in the bottom nav (could be Play or Record). Light-weight big numerals for stats. A pill heatmap for listening activity.
- **Ignore:** Body hotspots and the wellness score.

## 4. `Dashboard Design Inspirations in 2024 _ Muzli Blog.jpg` (700x525)
- **What it shows:** Three screens of an "AI Assistant" analytics app. Dark home: connect-data logos, ROI calculation cards stacked with overlap. AI chat: "How can I help you?", a list of metric rows, chips, a prompt input. Light chart screen: a pill bar chart with a tooltip and a vertical floating tool palette.
- **Navigation:** A bottom bar of round dark icon buttons (about 44px circles) plus a wide lime pill labelled "Chat ⚡". The active item expands into a labelled pill.
- **Cards:** Very large radius (about 28-32px). The stacked ROI cards overlap like a fanned deck (lime, white, dark-glass). Metric rows are dark pills at radius about 24px. One frosted gradient card.
- **Typography:** Geometric sans (likely Inter Display or General Sans), regular weight for headings at about 24px, big numbers ("86h", "$196k") at about 32px medium. Sentence case.
- **Colour:** Black #0B0B0B, white, and a single electric lime #D7F23A. Small coloured delta badges.
- **Buttons:** Circular icon buttons everywhere (back, archive, edit, delete). Lime circle with a send arrow. Pill input with a mic icon on the left.
- **Bars:** Capsule-shaped bars. The selected bar is lime with a dashed line and a dark tooltip bubble.
- **Interactions implied:** Expanding nav pill, fanned card stack, a vertical tool palette that pops out, horizontally scrolling dismissible chips.
- **Adopt:** Nav where the active tab expands into icon plus label pill. Circular icon buttons. Capsule bar charts for listening stats. The prompt bar with mic and send for search or an AI DJ. A fanned card stack for "Jump back in".
- **Ignore:** Data connectors and ROI content.

## 5. `download (1).jpg` (735x549), "Air OS" music concept
- **What it shows:** A light, neumorphic or soft-industrial (Teenage Engineering / Nothing-style) music UI. A phone with a "Music" title, a large blurred colourful disc (album art abstracted) with a tick-mark ring and a knob, the track "Heroes & Villains / Metro Boomin", an iPod-style click wheel (prev/next/pause), an "x1" speed dial and a headphones tile. Floating widgets around it: an "Off" toggle, a "Speed x1.4" black dial, a Claude VonStroke "Urban Animal" turntable widget with 00:01:30, a Miley Cyrus "Flowers" ring widget, a dot-matrix pattern, a volume slider, a big "4" numeral tile.
- **Navigation:** None. It is a single player surface.
- **Cards:** Off-white #F2F2F2 tiles on a #EDEDED background, radius about 24px, very soft drop shadow or inner highlight (neumorphic). Black circular dials as contrast objects.
- **Typography:** Bold grotesk title ("Music" at about 22px bold), artist name in light grey below. Monospace or dot-matrix numerals ("00:01:30", "4"). "Air OS" wordmark mixes bold and light.
- **Colour:** Greyscale plus a single signal orange dot (#FF4D1A) used as a status or LED indicator.
- **Media:** Album art abstracted into a blurred colour orb inside a circular dial. A rotating platter metaphor.
- **Player:** A skeuomorphic hardware look: rotary knob scrubber with tick marks, click wheel, speed dial.
- **Interactions implied:** Rotating dial or scrub, playback speed knob, toggles, drag slider.
- **Adopt:** A circular tick-ring scrubber around the art as an alternate Now Playing style. An orange LED dot for "live / recording / new". Dot-matrix numerals for timers (good fit for the Record feature). A playback speed control. Home-screen widget ideas.
- **Ignore:** Full neumorphism on a dark app (low contrast and accessibility issues). The click wheel as primary control.

## 6. `download (2).jpg` (736x920), "Adverse" (watermark says Casino App)
- **What it shows:** A dark feed: "Your Casino's" story-avatar row (squircle avatars with green online dots), "Casino's on Live" with large portrait media cards (photo, follower pill, "WINDS OF DESTINY" headline, LIVE badge, viewer count), "Popular Casino's" with date badges. A light profile screen: a huge name "Oliver Bennet", a glass card over a blurred B/W portrait, stats, tag chips, an image carousel with arrow buttons, a comment.
- **Navigation:** A floating frosted-glass bottom bar (radius about 24px, translucent warm grey, backdrop blur) with hamburger, a gradient star logo (active), search, bell and avatar.
- **Cards:** Portrait media cards (about 3:4, radius about 20px) with a dark gradient scrim at the bottom. An overlay glass pill at the top (artist plus Follow). Glass profile panel with a drag handle at the top (a sheet).
- **Typography:** Condensed heavy UPPERCASE for media headlines ("WINDS OF DESTINY" at about 22px). A serif wordmark "Adverse". Huge thin-medium display name (about 44px). Section labels use a grey-plus-white mix ("Casino's on **Live**").
- **Colour:** Black and white with photo colour. Orange LIVE badge, blue date badge, green presence dot.
- **Background:** Imagery-driven. The profile uses a full-bleed blurred portrait behind a glass card.
- **Media:** Squircle avatars (radius about 30%) in a horizontal row. Large portrait cards peeking off-screen on the right (carousel).
- **Interactions implied:** Horizontal carousel with peek, story row, bottom sheet with handle, image carousel with arrows.
- **Adopt:** The frosted floating nav bar. Portrait cards for artists, live or radio, with a scrim and uppercase title. Squircle artist avatars in a story row (for "Recently played artists"). The profile as a glass sheet over the blurred artist photo (artist page). Two-tone section headers.
- **Ignore:** Casino and social content, the comment and the food carousel.

## 7. `download (3).jpg` (736x552), smart home
- **What it shows:** Profile with device battery list (AirPods 84%, iMac, Android), a swipe-row with a "×" action, a "Full list >>>" slide button. Bedroom: room toggle pills, stat chips (24°, Off, 20°, 45%), tall capsule device cards with toggles. Air conditioner: an arc dial at 24 °C, mode tiles (Cool, Heat, Dry).
- **Navigation:** A floating pill bottom bar with 3 items. The active item is a black circle with a dashed outer ring (home), and the others are bare icons.
- **Cards:** Lime #DFF23A plus white plus black. Pills with very large radius (fully rounded capsules). Tall stadium-shaped device cards (radius about 40px). One glass-blur card overlapping the nav.
- **Typography:** Rounded or geometric sans (Poppins or Satoshi-like), semi-bold at about 14-18px, percentages bold. Small sizes overall.
- **Colour:** Lime, cream #F1F1E9, black.
- **Interactions implied:** Swipe-to-reveal row action, slide-to-unlock "Full list >>>" control, toggles, arc dial.
- **Adopt:** Swipe-to-reveal actions on song rows (remove or queue). A slide-to-confirm control (for example to start or stop a recording). Output-device chips (AirPods or Bluetooth), relevant to playback output. Capsule chips for filters.
- **Ignore:** Room and climate controls.

## 8. `download (4).jpg` (736x736), design-schools guide
- **What it shows:** Poster-like screens: a mint "GRAPHIC 6" kinetic-type splash with a "Get started ↗" bar, a plum "TOP 10 DESIGN® SCHOOLS" list with a "BEST OF THE DAY" mint card and a horizontal row of logo tiles, and a pink details screen with a big "BG" circle in a stadium shape, a map card and "Visit website ↗".
- **Navigation:** None visible. Only a back chevron and bookmark at the top.
- **Cards:** Rounded rectangles at radius about 20-24px, flat duotone fills. The CTA is a full-width dark bar (radius about 20px, height about 56px) with a square arrow segment on the right.
- **Typography:** Swiss-poster style: heavy condensed grotesk UPPERCASE at about 40-48px, tight leading, mixed with a thin light-weight line ("Club D — 47 ©"). Tiny uppercase micro-labels ("INSPIRATION · ART · DESIGN"). Distorted or warped type effect.
- **Colour:** Strict duotone pairs per screen: mint #B8E6A0 with plum #6B2347, and blush #F7B9C0 with plum.
- **Interactions implied:** Horizontal carousel, map.
- **Adopt:** Editorial poster headers for charts or curated playlists ("TOP 10 THIS WEEK"). Duotone theming per playlist. The split CTA bar (label plus arrow block) for "Play all" or "Shuffle". Uppercase micro-labels.
- **Ignore:** The map, schools and kinetic distortion (heavy to build).

## 9. `Find a Shift Mobile App.jpg` (736x920)
- **What it shows:** Two versions of a shift-finder home. Light cream: location dropdown, bell plus avatar, a 2-line headline ("Grab a shift, / get paid fast." with the second line in orange), search with a black filter button, a week date-strip, a big orange "ticket" card with notches, photo, price and a "Grab it ↗" button, category chips with counts. Gradient (peach to lilac top): a "Good Afternoon" greeting, a headline, a dark earnings card with a donut ring and stats, category chips, an event card with an avatar stack.
- **Navigation:** A floating black pill bottom bar (radius about 32px, height about 56px). The active item is an orange pill with icon plus label ("Find"), the others are white line icons. Variant 2: a white pill bar with a black active circle.
- **Cards:** Radius about 20-24px. The ticket card has semicircular side notches. White cards on a light grey background with very subtle shadow. Date chips are about 44x56 with radius 12, and the selected one is black with an orange count badge.
- **Typography:** Bold grotesk headline (about 28px, Satoshi, General Sans or Inter Tight) with a two-colour line. Light-weight headline in variant 2 (about 26px regular). Labels 12-13px.
- **Colour:** Cream #F3F1EC, black, orange #FF5A1F. Variant 2 uses lime-green chips and a soft pastel gradient header.
- **Background:** A soft mesh gradient at the top (peach, pink, lilac) fading to grey.
- **Buttons:** Black pill "Grab it ↗", circular icon buttons (36-40px) for search and bell, avatar stack "+2".
- **Density:** Comfortable. 20px margins, 12px gaps.
- **Interactions implied:** Horizontal chip scroll, date strip select, expandable nav pill.
- **Adopt:** A time-based greeting plus a 2-tone headline (TuneMate already has a time-based greeting per commit 4767cfe). A floating black pill nav with an accent active pill. Filter chips with counts (e.g. "Downloads 24"). An avatar stack for shared or friend listens. A mesh-gradient header. A ticket-style card for concerts or events if ever added.
- **Ignore:** Pay rates and the calendar.

## 10. `ImagiCraft's AIart.jpg` (736x1313)
- **What it shows:** An AI-generated, abstract poster-like phone screen. Black, red and orange blobs, circles, line connectors, a central black disc with a "((o))" broadcast or listen icon, a pill segmented control, a slider pill and a dark bar. The bottom bar has a back circle, a centre square icon and a red circle FAB. **Most text is gibberish (an AI artefact), so this is not a real UI.**
- **Style:** Memphis or Bauhaus-style geometry. Off-white #F2F2F2 background, black #1C1C1C, red #E53935, orange #F7931E. Pill controls at radius about 999px with soft shadow. Thin 1px line connectors with small dot terminals.
- **Adopt:** Only the mood. A central "listening" disc for a recognise or record screen (a fit for the Record feature: "capture songs nearby"). Geometric shapes as decorative empty-state art. A red record FAB.
- **Ignore:** Everything literal. The content is unreadable, so the layout cannot be relied on.

## 11. `i've been overly obsessed w_ music the past few weeks, thanks work.jpg` (736x1308)
- **What it shows:** A real Spotify screenshot, the weekly "Listening stats" view. Header "This week (?)" with the date range "Aug 31 – Sep 6" and a share icon. A 2-column masonry of cards: "Minutes listened 3,640 / #1 among friends", "Top songs with friends" (fanned stack of 3 album covers plus friend avatars), "Top artist Phoebe Bridgers ▲4" with a large circular artist photo, "Top song The Adults Are Talking" with square album art, "Top artists with friends". A Spotify mini player at the bottom.
- **Layout:** Staggered 2-column masonry (Pinterest-like), cards of varying height. 16px gutters.
- **Cards:** #1F1F1F to #2A2A2A on a #121212 background, radius about 8-10px (tighter than the other references), no border or shadow. A chevron ">" at the top right of each card means tappable.
- **Typography:** Spotify Mix / Circular. Grey card label (about 16px medium, #B3B3B3), white bold title (about 22-26px), huge bold numeral "3,640" at about 56px. Sentence case.
- **Colour:** Spotify dark greys plus green #1ED760 for a rank-up arrow, the connected-device state and the liked checkmark.
- **Media:** A circle crop for artists and a square for tracks (a classic convention). Fanned overlapping covers for a group.
- **Player (mini):** Full-width dark bar (radius about 8px) above the tab bar: small cover art, "Title • Artist" in white bold, the device line in green ("Wired Connection"), a device icon, a liked check and pause. A thin progress line along the bottom edge.
- **Navigation:** Standard bottom tab bar, partly cut off.
- **Interactions implied:** Tap card to drill in, share the stats card.
- **Adopt (high priority):** A weekly stats or "Your week" masonry screen (minutes listened, top artist, top song, rank change badge). Circle artist and square track crops. A fanned cover stack for collections. The mini player anatomy (progress hairline on the bottom edge, output-device line). A share button for stats.
- **Ignore:** Friend comparison (TuneMate social features unclear).

## 12. `Jack R_ _ Dribbble.jpg` (736x552), air purifier
- **What it shows:** Home with avatar, bell, device name, a big date "06.04 Thursday", a product photo, and a lime "Air Test" capsule bar chart (VOC, PM 1.0, PM 2.5). "Filter Status" with a big circular dial at 74% and a "Bad" pill, plus a lime notification card with a refresh button. "Repeat Filter" product: a lime price card with a −/1/+ stepper and a black "Buy Now >>>" slide pill.
- **Navigation:** A bottom row of 4 separate white circles (about 48px). The active one is filled lime. Not a bar, just discrete floating circles.
- **Cards:** Lime #DDF44A cards at radius about 28px. Product photography breaks out of the card bounds. Tooltip-style message card. Soft grey #E9E9E9 gradient background with a blurred room photo.
- **Typography:** Light vs bold pairing in one headline ("Filter" light at about 30px / "**Status**" bold). Big light numerals "06.04" at about 44px. Neo-grotesk (Inter or Helvetica Now).
- **Colour:** Lime, black, white, grey.
- **Interactions implied:** Slide-to-buy, stepper, circular gauge.
- **Adopt:** Light/bold two-word headings ("Your **Library**", "Now **Playing**"). Discrete circular nav buttons as an alternative nav. Objects breaking out of card bounds (album art overlapping its card edge, as in Kept). Slide-to-act pill.
- **Ignore:** The product shop and air metrics.

## 13. `Kept_ A private archive for your record collection.jpg` (736x1472)
- **What it shows:** The "Kept" record-collection app. Header: logo badge, "73 items · 3 formats · €1,338" and a people icon. A glass segmented control (A–Z / Collection / Styles) plus two circular icon buttons (view toggle, sort). The main content is a **3D vertical stack of record cards** (a rolodex or carousel stack). The focused card ("The Loop – Jordan Rakei – 2024 – Signed, Colored – Living room · Shelf 1 · left") is full size, and the cards above and below shrink, tilt and recede (perspective). Each card is tinted with a colour from its album art (mustard, cobalt, terracotta, burgundy). Square album art sits on the right of each card. Monospace tag chips (VINYL, VG+). At the bottom: a glass search pill ("Find a record, artist, or memory") and a separate circular glass "+" button.
- **Layout:** Full-screen immersive list. Content runs under the header and the search bar, which float as glass.
- **Navigation:** No tab bar. Floating search plus FAB at the bottom, segmented tabs at the top.
- **Cards:** Radius about 24px. **Background colour is extracted from the album art.** Art thumbnail radius about 14px. Cards overlap with depth (scale about 0.92-0.96 per step back, slight 3D rotation), with a drop shadow on the focused card.
- **Typography:** Heavy rounded or geometric display for titles ("The Loop" at about 30px black weight, maybe Recoleta Black or Cooper-ish bold sans, unclear). Artist name in regular sans at about 18px. Year and tags in **monospace** (about 13px, letter-spaced). This 3-family mix (display, sans, mono) is distinctive.
- **Colour:** Near-black #141010 warm background. Card colours come dynamically from the art. Glass elements are translucent warm grey.
- **Background:** Dark, with glass blur on the top and bottom chrome.
- **Media:** Square art with rounded corners inside coloured cards. The card's colour is part of the media identity.
- **Interactions implied (high value):** Vertical scroll where cards stack and fan in 3D (a coverflow-style "cascade"), snap to focused card, segmented sort, search-first navigation.
- **Adopt (very high priority):** **Album-art-derived card colours** (palette extraction). A 3D stacked-card scroller for Library or Recorded Songs or Downloads. Monospace metadata chips (format, bitrate, duration, "Recorded · location"). The glass search pill plus separate glass FAB at the bottom. The header summary line ("128 songs · 6 h 12 m · 2.1 GB"). The "memory" angle maps well onto Recorded Songs (where and when it was captured).
- **Ignore:** Price totals and condition grades (VG+), except as a pattern for metadata chips.

---

## Synthesis: common design language

### Overall direction
Bold, flat, high-contrast "soft-brutal" mobile UI: near-black (or warm off-white) canvases, **one loud accent per context**, very rounded geometry, floating pill navigation, and big numerals or headlines. Music-specific polish comes from images 3, 5, 11 and 13: ambient art-derived colour, glass chrome, immersive player and stacked art cards.

### Corner radii (pt/px at 1x)
| Token | Value | Used for |
|---|---|---|
| `r-xs` | 8 | tags, tooltips, Spotify-style tight cards (img 11) |
| `r-sm` | 12-14 | album art thumbnails inside cards, date chips |
| `r-md` | 20 | standard cards, inputs, CTA bars (imgs 2, 4, 6, 9) |
| `r-lg` | 24-28 | hero or feature cards, sheets, record cards (imgs 3, 4, 12, 13) |
| `r-xl` | 32-40 | stadium device cards, big panels (imgs 4, 7) |
| `r-full` | 999 | pills, chips, nav bars, buttons, icon buttons (all) |
Squircle avatars use about 30% radius (img 6). Artists are circles and tracks are rounded squares (img 11).

### Spacing scale
4-pt base: **4, 8, 12, 16, 20, 24, 32, 40**. Screen side margin 20 (16 on dense stats screens). Card inner padding 16-20. Gap between cards 12 (8 in dense grids, 16 in masonry). Section header to content gap 12. Section to section 28-32. Bottom nav floats about 16-24 above the home indicator with 16-20 side insets.

### Type scale (one neo-grotesk plus an optional condensed display plus mono)
| Role | Size / weight | Notes |
|---|---|---|
| Display / hero | 40-56 / 800 condensed UPPERCASE, or 28-32 light/bold mix | imgs 1, 2, 4, 12 |
| Big numeral | 36-56 / 300 (thin, imgs 3, 12) or 700 (img 11) | stats, timers |
| Screen title | 22-28 / 600-700 | sentence case, or condensed uppercase |
| Card title | 18-22 / 700 | |
| Body | 14-15 / 400-500 | |
| Label / meta | 12-13 / 500, 60% opacity | |
| Micro / tag | 10-11 / 500-600, uppercase or **monospace**, +4-8% tracking | imgs 4, 13 |
Likely families: Inter, Inter Tight, Manrope, General Sans or Satoshi (body and UI). A condensed display such as Anton, Druk or Barlow Condensed (accent headlines). A mono such as JetBrains Mono, IBM Plex Mono or Space Mono (metadata). Two signature devices: **a light plus bold word pair** in one heading, and **two-colour headlines** (second line in the accent).

### Colour model
- Base: near-black #0E0E0E to #141414 (warm-tinted in imgs 3 and 13). Surface-1 #1A1A1A, surface-2 #232323 to #2A2A2A. Text #FFFFFF / 70% / 45%.
- A single accent per app. The candidates seen: **orange #FF5A1F to #FF6A1A** (imgs 3, 5, 9), **lime #D7F23A to #DFF23A** (imgs 4, 7, 12), coral, periwinkle or butter multi-accent (img 2). Orange appears most often across images and suits warm music UI.
- **Dynamic colour from album art** (img 13 cards, img 3 glow) is the most music-relevant idea. Extract a dominant or vibrant swatch and use it for card fill, Now Playing glow and the mini-player tint.
- Status: green presence or "connected" (img 11), orange or red LIVE / REC dot (imgs 5, 6).

### Surface and elevation model
1. **Canvas:** flat solid colour, optionally a radial glow or mesh gradient in the top 40% (imgs 3, 9).
2. **Surface cards:** tonal step up (+6-10% lightness), **no borders, no or near-zero shadow.** Elevation comes from tone, not shadow.
3. **Accent cards:** saturated solid fill (accent or art colour) for the single most important item on screen.
4. **Floating chrome** (bottom nav, search pill, FAB, segmented control): **glass**, meaning about 60-75% opacity dark fill, 20-30px backdrop blur, 1px 8-12% white hairline, soft large shadow (0 8 24 rgba(0,0,0,.35)) (imgs 6, 13). Light-theme variant: solid black pill (img 9).
5. **Sheets:** glass or solid panel at r-lg with a top drag handle (img 6).
Avoid true neumorphism except as a decorative accent (img 5).

### Navigation pattern
A floating, inset, pill-shaped bottom bar (height 56-64, r-full) with 4-5 line icons. **The active tab expands into an accent-filled pill with icon plus label** (imgs 4, 9), or a centre accent pill for the primary action (img 3). Alternative: search pill plus separate circular FAB with no tab bar (img 13). The mini player sits directly above the nav as a separate r-md card with a hairline progress bar on its bottom edge (img 11).

### Iconography
Outline or line icons, 1.75-2px stroke, rounded caps, 20-24px glyph, inside **36-48px circular buttons** (white on dark, or dark on light). A diagonal "↗" arrow as the universal "open/go" affordance (imgs 2, 4, 9). Chevron ">" for drill-in (img 11). ">>>" for slide-to-act (imgs 7, 12). Small LED dots for state.

### Media presentation
Square art at r-sm to r-md. Circle crop for artists. Fanned or overlapping stacks of 3 covers for collections (imgs 4, 11). Art breaking out of the card edge (img 12). Large portrait cards with a bottom scrim and uppercase title for features or radio (img 6). Art-coloured cards (img 13). Now Playing: art or ambient blur fills the background, a dot-matrix waveform scrubber or circular tick-ring scrubber, white primary pill plus ghost secondary (imgs 3, 5).

### Motion and interactions implied
- **3D stacked-card cascade scroll** with snap and focus scaling (img 13): scale about 0.94 per step back, slight rotateX, about 300ms spring.
- Expanding nav pill (width and label animate in about 250ms ease-out) (imgs 4, 9).
- Fanned deck expand-on-tap (imgs 2, 4).
- Horizontal snap carousels with right-edge peek (imgs 3, 6, 8, 9). Date or day strips.
- Swipe-to-reveal row actions, slide-to-confirm pills (imgs 7, 12).
- Press-and-hold actions (img 3). Rotary or knob scrubbing (img 5).
- Ambient glow that shifts colour with the track (img 3). Bottom sheets with a handle (img 6).
- A pulsing "listening" disc for recognise or record (img 10).

### Priority list for TuneMate
1. Album-art dynamic colour for cards, the player glow and the mini player (imgs 13, 3).
2. Floating glass pill nav with an expanding active pill, mini player above it (imgs 6, 9, 11).
3. Immersive Now Playing with an ambient blurred-art background, waveform-dot scrubber and pill controls (img 3). Optional ring scrubber (img 5).
4. 3D stacked-card view for Library, Downloads or Recorded Songs, with monospace metadata chips (img 13).
5. "Your week" stats masonry with a share button (img 11) and capsule bar charts or pill heatmap (imgs 3, 4).
6. Editorial headline system: time-based greeting plus two-tone or light/bold headline; condensed uppercase for charts or curated sections (imgs 2, 4, 9, 12).
7. Record or recognise screen: central pulsing disc, orange REC LED, slide-to-stop (imgs 10, 5, 7).

### Ignore across the set
Non-music domain content (finance, restaurants, HVAC, air purifiers, casino, shifts, design schools, meditation body maps), maps, price steppers and shop flows, full neumorphism, kinetic or warped type, and the AI-generated gibberish layout in `ImagiCraft's AIart.jpg`.

### Caveats
- `4594023562989439360.jpg` is only 236x177, so I am not confident about its details.
- `ImagiCraft's AIart.jpg` is AI-generated with unreadable text.
- `download (2).jpg` has a "CASINO APP" watermark but shows a social or live-feed UI.
- All measurements are visual estimates, not specs.