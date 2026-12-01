# Current architecture (Phase 0 audit, 2026-12-01, commit 25a3d64)

## System diagram
```
 Android app (Capacitor 8 shell, APK v7)          Browser / installed PWA
   WebView loads https://tunemate-web.pages.dev     same site
   + NativePlayer plugin  -> PlaybackService (media notification, lock screen, headset)
   + Reminders plugin     -> exact AlarmManager alarms, BigPicture cover, "Play now"
   + @capacitor/app       -> hardware Back
            \                                         /
             \------ React 18 SPA (Vite build) ------/
                       |  fetch /api/v1 (JWT bearer)        <audio src = Jamendo/Audius CDN URL>
                       v
         FastAPI on Render (free)  <-- Cloudflare Worker cron (every min): /health + /internal/tick
           NLP: spaCy + SBERT        |
           Recommender: NumPy        |-- Brevo (email codes), Twilio Verify (sms/call), VAPID web push
           SQLite file | Postgres (Neon when DATABASE_URL set)
```

## Frontend (`frontend/src`, about 6.7k lines)
- **Routing:** hash routes in `App.jsx` (`useHashRoute`). Each history entry is stamped with `history.state.idx` so Back works.
  - Routes: `home`, `input`, `review`, `ai`, `hobby/<id>`, `explore`, `genre/<g>`, `browse`, `mood/<m>`, `library`, `liked`, `playlist/<id>`, `profile`, `shared/<token>`.
- **Screens:** Auth, Home, HobbyInput, Review, Recommendations, HobbyPlaylist, Explore, Browse, MoodView, Library, LikedSongs, UserPlaylist, SharedPlaylist, Profile.
- **Shared components:**
  - `Bits.jsx`: Overlay portal, NameDialog, Confirm.
  - `AddSongs`, `AddToPlaylist`, `TrackList`, `Player`, `FullPlayer`, `NowPlayingPanel`, `Sidebar`, `SearchBar`, `ImageCrop`, `DragToBin`, `Logo`, `Motion`.
- **Player:** `player/PlayerProvider.jsx` owns the queue, an HTML `<audio>`, the sleep timer and `followReorder`. `player/native.js` mirrors state to the Android `NativePlayer` plugin over `window.Capacitor.nativePromise`; no Capacitor code is bundled.
- **Hooks:** `useEdgeSwipe`, `useNow` (live clocks), `useDragReorder`.
- **Push and reminders:** `push.js` (web push and status), `reminders.js` (native Reminders wrapper).
- **Styles:** `styles.css` holds the design tokens on `:root` (charcoal + lavender `#a78bfa`, Inter stack, radius 12/16). Also `intro.css` and `motion.css`.
- **Service worker** `public/sw.js`: network-first for the shell with a cache fallback, push handler, notification actions. **No audio caching.**
- **Frontend tests:** none, and no test runner is installed.

## Backend (`backend/app`, about 5.2k lines)
| Module | Role |
|---|---|
| `main.py` | App factory, CORS, error mapping, startup (init DB, load models, warm recommender), `/health` |
| `routers.py` | All endpoints (below) |
| `db.py` | SQLite/Postgres access, `to_postgres` SQL translator, JSON helpers, all queries |
| `schema.sql`, `schema_postgres.sql` | `CREATE TABLE IF NOT EXISTS` schema (the only "migration" mechanism) |
| `schemas.py` | Pydantic request and response models |
| `security.py` | bcrypt, JWT, `current_user` dependency, `ApiError` |
| `extract.py`, `gazetteer.py`, `temporal.py`, `mood.py`, `pipeline.py` | Hobby NLP |
| `recommend.py` | 6-D content-based recommender with genre exclusions, artist cap, target-vector feedback |
| `jamendo.py`, `audius.py` | Source clients and mapping to track rows (feature vectors borrowed from the nearest Kaggle genre centroid) |
| `scheduler.py` | Reminder tick, web push payloads, dead-subscription cleanup |
| `mailer.py`, `twilio_verify.py` | Codes by email, sms, call |
| `seed.py`, `scripts/` | Seed export/import, ingestion (`ingest_jamendo.py`, `ingest_audius.py`), evaluation scripts |

## API surface (`/api/v1`, 52 routes)
- **auth:**
  - `register/start|verify|resend`, `register`, `methods`, `code/start|verify`, `login`;
  - `me` (GET/PATCH), `me/avatar` (PUT/DELETE), `me/phone/start|verify`, `me/phone` (DELETE), `push-subscription`.
- **hobbies:** `analyze`, `confirm`, list, PATCH/DELETE `{id}`.
- **playlists (hobby):** list, `{id}`, `{id}/refresh`.
- **tracks:** `tracks/{id}/stream` (302 to source), `search`.
- **catalogue:** `tracks` (q, genre, sort, playable_only, limit/offset), `genres`, `mood/{mood}`, `search/all`.
- **library:**
  - `likes` (GET, PUT/DELETE `{track}`);
  - `playlists` CRUD, `{id}/tracks` add/remove, `{id}/order`, `{id}/share` (POST/DELETE);
  - `recent` (GET, POST `{track}`).
- **shared:** `{token}` (public, read-only; returns no owner email).
- **feedback:** `track`, `notification`.
- **internal:** `push/vapid-public-key`, `internal/tick` (secret header).

**Isolation:** every library, hobby and playlist query filters on `user_id` taken from the JWT, and the tests check cross-user isolation for avatars, playlists and push.

## Database (12 tables + 5 added later via `CREATE TABLE IF NOT EXISTS`)
- **Core:** `users`, `hobbies`, `tracks`, `playlists` (hobby), `feedback`, `notification_log`, `mood_profiles`.
- **Library:** `liked_songs`, `user_playlists`, `user_playlist_tracks`, `recently_played`, `playlist_shares`.
- **Auth:** `pending_signups`, `user_phones`, `login_codes`, `user_avatars`.
- **Not present:** language, region, licence, listening duration, onboarding or preference tables.

## Android (`mobile/`)
- **Config:** `capacitor.config.json` sets `server.url` to the live site, with `errorPath` → bundled `www/offline.html`.
- **Native code:** `MainActivity` registers `NativePlayerPlugin` and `ReminderPlugin`. `PlaybackService` is a foreground media session that draws the notification and does **not** play audio itself. Also `Reminders`, `ReminderReceiver` (with reboot rescheduling).
- **Consequence:** UI and feature changes ship through Cloudflare Pages with no new APK. A new APK is needed only for native changes.

## Data flow for one play today
1. Tap a track.
2. `PlayerProvider` sets `<audio src=track.audio_url>` (the CDN directly).
3. `POST /library/recent/{id}` records the play.
4. Native mirror updates the notification.

**Not sent:** play duration, skip or completion.
