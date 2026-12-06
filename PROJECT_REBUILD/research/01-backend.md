# TuneMate backend: full investigation

Scope: `backend/` (FastAPI). All paths below are relative to `backend/` unless they start with `frontend/` or `keepalive/`. I made no changes to any file. I did not open `.env`, `.env.example`, the keystore folder or `tunemate.db`. Env var names come from `app/config.py`.

Boot order (`app/main.py:32-85`):
1. `db.init_db()` runs the schema script.
2. `seed_tracks_if_empty()` loads the catalogue seed.
3. `load_regional_catalogue()` and `load_audius_rights()` run, each wrapped in try/except.
4. The NLP pipeline (spaCy + SBERT) and the recommender load once.
5. `app.state` is set: `catalogue_size`, `jwt_secret_set`, `models_loaded`.

Routers are mounted under `/api/v1` (`app/main.py:163-171`). The only routes outside that prefix are `/health` and the automatic OpenAPI docs.

---

## 1. Endpoint table

**Auth column key:**
- **Bearer**: `Authorization: Bearer <jwt>`, resolved by `current_user` (`app/routers.py:63-72`).
  - Missing or bad scheme gives 401 `NOT_AUTHENTICATED`.
  - A bad token gives 401 `INVALID_TOKEN`; an expired one gives 401 `TOKEN_EXPIRED`.
  - A deleted user gives 401 `USER_NOT_FOUND`.
- **None**: public.

**Error shape** for every error: `{"error":{"code","message","status"}}` (`app/main.py:113-159`, `app/security.py:23-37`). Validation errors are 422 `VALIDATION_ERROR` with message `"<field>: <msg>"`.

### Health
| Method | Path | Auth | Request | Response | Purpose | file:line |
|---|---|---|---|---|---|---|
| GET | `/health` (no prefix) | None | – | `{status:"ok", tracks:int, models_loaded:bool, jwt_secret_set:bool, email_verification:bool, database:"postgres"\|"sqlite"}` | Liveness/deploy check. Never returns secret values. | app/main.py:174-190 |

### auth (`/api/v1/auth`)
| Method | Path | Auth | Request body | Response | Purpose | file:line |
|---|---|---|---|---|---|---|
| POST | /api/v1/auth/register/start | None | `RegisterRequest {email, password(8-128), display_name(1-80), timezone="Asia/Kolkata"}` | `SignupStarted {verification_required, email, expires_in?, resend_after?, access_token?, token_type, user?}`. **202** when a code was emailed; **201** with a token when mail is off. | Sign-up step 1. 409 `EMAIL_TAKEN`; 429 `TOO_SOON` (30 s); 502 `EMAIL_NOT_SENT`. | app/routers.py:120-158 |
| POST | /api/v1/auth/register/verify | None | `VerifyRequest {email, code: 6 digits}` | `TokenResponse {access_token, token_type:"bearer", user: UserOut}` (201) | Step 2: creates the account. 400 `CODE_EXPIRED` / `CODE_INVALID` ("N tries left"); 429 `TOO_MANY_ATTEMPTS`; 409 `EMAIL_TAKEN`. | app/routers.py:161-193 |
| POST | /api/v1/auth/register/resend | None | `ResendRequest {email}` | `SignupStarted` (202) | New code for a pending sign-up. 400 `CODE_EXPIRED` if none pending; 429 `TOO_SOON`. | app/routers.py:196-216 |
| POST | /api/v1/auth/register | None | `RegisterRequest` | `TokenResponse` (201) | One-step sign-up. **403 `VERIFICATION_REQUIRED` when mail is configured.** 409 `EMAIL_TAKEN`. | app/routers.py:219-238 |
| GET | /api/v1/auth/methods | None | – | `AuthMethods {password:true, email_code:bool, phone_code:bool}` | Tells the client which sign-in options exist. | app/routers.py:283-286 |
| POST | /api/v1/auth/code/start | None | `CodeStart {channel:"email"\|"sms"\|"call", email?, phone?(≤24)}` | `CodeSent {channel, sent_to (masked), resend_after:30, expires_in:600}` (202) | Passwordless sign-in code. Same answer whether or not the account exists. 503 `CODES_OFF`; 422 `EMAIL_REQUIRED` / `PHONE_INVALID`; 429 `TOO_SOON`; 502 `EMAIL_NOT_SENT` / `CODE_NOT_SENT`. | app/routers.py:289-330 |
| POST | /api/v1/auth/code/verify | None | `CodeVerify {email? \| phone?, code: 4-10 digits}` | `TokenResponse` | Checks the code and signs in. Email codes are checked locally (HMAC); phone codes go to Twilio. | app/routers.py:333-370 |
| POST | /api/v1/auth/me/phone/start | Bearer | `PhoneStart {phone, channel:"sms"\|"call"="sms"}` | `CodeSent` (202) | Starts linking a phone. 409 `PHONE_TAKEN`; 503 `CODES_OFF`. | app/routers.py:374-392 |
| POST | /api/v1/auth/me/phone/verify | Bearer | `PhoneVerify {phone, code}` | `UserOut` | Confirms and saves the phone. | app/routers.py:395-418 |
| PUT | /api/v1/auth/me/avatar | Bearer | `AvatarIn {image: data:image/(jpeg\|png\|webp);base64,…, 32-400000 chars}` | `UserOut` | Sets or replaces the profile picture. | app/routers.py:421-426 |
| DELETE | /api/v1/auth/me/avatar | Bearer | – | `UserOut` | Removes the picture. | app/routers.py:429-432 |
| DELETE | /api/v1/auth/me/phone | Bearer | – | `UserOut` | Unlinks the phone. | app/routers.py:435-438 |
| POST | /api/v1/auth/login | None | `LoginRequest {email, password}` | `TokenResponse` | Password login. 401 `INVALID_CREDENTIALS`, the same for an unknown email and a wrong password. | app/routers.py:441-452 |
| GET | /api/v1/auth/me | Bearer | – | `UserOut {id, email, display_name, timezone, created_at, phone, avatar, push_enabled, onboarding_completed}` | Current user. | app/routers.py:455-457 |
| PATCH | /api/v1/auth/me | Bearer | `UserUpdate {display_name?(trimmed, non-blank), timezone?(valid IANA)}` | `UserOut` | Profile edit. Email and password cannot be changed here. | app/routers.py:460-467 |
| PATCH | /api/v1/auth/push-subscription | Bearer | `PushSubscriptionRequest {subscription: dict\|null}` | 204 | Saves or clears the Web Push subscription. | app/routers.py:470-474 |

### hobbies (`/api/v1/hobbies`)
| Method | Path | Auth | Request | Response | Purpose | file:line |
|---|---|---|---|---|---|---|
| POST | /api/v1/hobbies/analyze | Bearer | `AnalyzeRequest {text: 1-5000}` | `AnalyzeResponse {hobbies: HobbyOut[] (id null), unresolved: string[], processing_ms}` | NLP extraction. **Saves nothing.** | app/routers.py:493-525 |
| POST | /api/v1/hobbies/confirm | Bearer | `ConfirmRequest {hobbies: HobbyIn[], raw_text?}`. `HobbyIn = {activity 1-120, mood ∈ 7 labels, confidence=1.0, days=["DAILY"], start_time?, end_time? (HH:MM), source_sentence="", notifications_on=true}` | `ConfirmResponse {hobbies: HobbyOut[], playlists: PlaylistOut[]}` (201) | Saves the reviewed hobbies and builds one playlist each. 400 `NO_HOBBIES`; 503 `CATALOGUE_EMPTY`. | app/routers.py:537-577 |
| GET | /api/v1/hobbies | Bearer | – | `HobbyOut[]` | Lists your hobbies. | app/routers.py:580-582 |
| PATCH | /api/v1/hobbies/{hobby_id} | Bearer | `HobbyPatch {activity?, mood?, days?, start_time?, end_time?, notifications_on?}` | `HobbyOut` | Edits a hobby. 404 `HOBBY_NOT_FOUND`. | app/routers.py:585-598 |
| DELETE | /api/v1/hobbies/{hobby_id} | Bearer | – | 204 | Deletes the hobby; its playlist is removed by cascade. | app/routers.py:601-605 |

`HobbyOut = {id?, activity, mood, confidence, days[], start_time?, end_time?, source_sentence, notifications_on, user_confirmed}` (app/schemas.py:203-213).

### playlists (hobby playlists, `/api/v1/playlists`)
| Method | Path | Auth | Request | Response | Purpose | file:line |
|---|---|---|---|---|---|---|
| GET | /api/v1/playlists | Bearer | – | `PlaylistOut[] {id, hobby_id, name, track_count, generated_at, cover_url}` | Hobby playlists. | app/routers.py:669-671 |
| GET | /api/v1/playlists/{playlist_id} | Bearer | – | `PlaylistDetail = PlaylistOut + tracks: TrackOut[]` | Detail. 404 `PLAYLIST_NOT_FOUND`. | app/routers.py:674-684 |
| POST | /api/v1/playlists/{playlist_id}/refresh | Bearer | – | `PlaylistDetail` | Rebuilds from the hobby's drifted target vector and writes a `playlist` notification. | app/routers.py:687-713 |

### tracks (no prefix)
| Method | Path | Auth | Request | Response | Purpose | file:line |
|---|---|---|---|---|---|---|
| GET | /api/v1/tracks/{track_id}/stream | Bearer | – | 302 redirect to `audio_url` | Stream redirect. 404 `TRACK_NOT_FOUND`; 409 `NO_AUDIO`. The frontend player deliberately does not use it, because an `<audio>` element cannot send the header (frontend/src/player/PlayerProvider.jsx:17). | app/routers.py:717-726 |
| GET | /api/v1/search?q=(1-80)&limit=(1-100, default 30) | Bearer | – | `TrackOut[]` | Title/artist LIKE search. I found no use in the frontend client. | app/routers.py:729-733 |

`TrackOut` (app/schemas.py:244-276) fields:
- Basics: `id, title, artist, genre, duration_ms, audio_url, cover_url, playable, source`.
- Personal: `liked, liked_at, added_at, played_at`.
- Regional tags: `languages[], regions[], styles[]`.
- Licence and downloads: `license, license_url, attribution_url, credit, downloadable, download_reason`.

### feedback (`/api/v1/feedback`)
| Method | Path | Auth | Request | Response | Purpose | file:line |
|---|---|---|---|---|---|---|
| POST | /api/v1/feedback/track | Bearer | `TrackFeedback {track_id, hobby_id?, event: like\|dislike\|skip\|complete, position_ms?}` | 204 | Logs to `feedback`. With a `hobby_id`, it also drifts the hobby's `target_vector`. | app/routers.py:1010-1033 |
| POST | /api/v1/feedback/notification | Bearer | `NotificationFeedback {hobby_id?, response: accepted\|dismissed\|ignored}` | 204 | Logs a push-notification response. Called by frontend/public/sw.js:121. | app/routers.py:1036-1040 |

### catalogue (`/api/v1/catalogue`)
| Method | Path | Auth | Request (query) | Response | Purpose | file:line |
|---|---|---|---|---|---|---|
| GET | /api/v1/catalogue/tracks | Bearer | `q?(≤80), genre?(≤60), sort=recent\|title\|artist\|genre, playable_only=false, limit 1-100 (50), offset≥0` | `TrackPage {tracks, total, limit, offset}` | Paged browse. 422 `BAD_SORT`. | app/routers.py:740-762 |
| GET | /api/v1/catalogue/genres | Bearer | `playable_only=true, minimum≥1 (3)` | `GenreOut[] {genre, track_count}` | Only genres that really exist in the data. | app/routers.py:765-772 |
| GET | /api/v1/catalogue/mood/{mood} | Bearer | `limit 1-100 (50)` | `TrackOut[]` | Nearest-neighbour tracks for a mood. 404 `MOOD_NOT_FOUND`. | app/routers.py:775-791 |
| GET | /api/v1/catalogue/search/all | Bearer | `q(1-80), limit 1-50 (20)` | `SearchResults {tracks, artists[≤8], genres[≤8], playlists: UserPlaylistOut[≤8]}` | Grouped global search. There is no album section. | app/routers.py:794-815 |

### library (`/api/v1/library`)
| Method | Path | Auth | Request | Response | Purpose | file:line |
|---|---|---|---|---|---|---|
| GET | /api/v1/library/likes | Bearer | `limit 1-1000 (500), offset` | `TrackOut[]` (newest first, with `liked_at`) | Liked songs. | app/routers.py:819-824 |
| PUT | /api/v1/library/likes/{track_id} | Bearer | – | 204 | Like; idempotent. 404 `TRACK_NOT_FOUND`. | app/routers.py:827-833 |
| DELETE | /api/v1/library/likes/{track_id} | Bearer | – | 204 | Unlike. | app/routers.py:836-839 |
| GET | /api/v1/library/playlists | Bearer | – | `UserPlaylistOut[] {id, name, description, cover_url, track_count, created_at, updated_at}` | Hand-made playlists, ordered by `updated_at` DESC. | app/routers.py:843-845 |
| POST | /api/v1/library/playlists | Bearer | `UserPlaylistCreate {name 1-120, description?≤500, track_ids=[]}` | `UserPlaylistDetail` (201) | Create. | app/routers.py:848-856 |
| GET | /api/v1/library/playlists/{id} | Bearer | – | `UserPlaylistDetail = UserPlaylistOut + tracks + share_token?` | Detail. | app/routers.py:876-879 |
| PATCH | /api/v1/library/playlists/{id} | Bearer | `UserPlaylistPatch {name?, description?, cover_image? (data URL ≤400k, "" clears)}` | `UserPlaylistDetail` | Rename, describe, set cover. | app/routers.py:882-895 |
| DELETE | /api/v1/library/playlists/{id} | Bearer | – | 204 | Delete; tracks and share link go by cascade. | app/routers.py:898-904 |
| POST | /api/v1/library/playlists/{id}/tracks | Bearer | `TrackIds {track_ids: int[] min 1}` | `UserPlaylistDetail` | Append, skipping duplicates. 404 on any unknown id. | app/routers.py:907-921 |
| DELETE | /api/v1/library/playlists/{id}/tracks/{track_id} | Bearer | – | `UserPlaylistDetail` | Remove one track. | app/routers.py:924-931 |
| PUT | /api/v1/library/playlists/{id}/order | Bearer | `TrackIds` | `UserPlaylistDetail` | Reorder. A partial order is safe. | app/routers.py:934-941 |
| POST | /api/v1/library/playlists/{id}/share | Bearer | – | `ShareOut {token}` | Creates or returns the public link token. | app/routers.py:945-951 |
| DELETE | /api/v1/library/playlists/{id}/share | Bearer | – | 204 | Revokes the link. | app/routers.py:954-961 |
| GET | /api/v1/library/recent | Bearer | `limit 1-50 (20)` | `TrackOut[]` (with `played_at`, one row per track) | Recently played. | app/routers.py:987-991 |
| POST | /api/v1/library/recent/{track_id} | Bearer | – | 204 | Logs a play start. Skipped silently when personalisation is not in effect. | app/routers.py:994-1006 |

### shared (`/api/v1/shared`)
| Method | Path | Auth | Request | Response | Purpose | file:line |
|---|---|---|---|---|---|---|
| GET | /api/v1/shared/{token} (8-64 chars) | **None** | – | `SharedPlaylistOut {name, description, cover_url, owner_name, track_count, tracks: TrackOut[] (liked always false)}` | Public read-only playlist. 404 `SHARE_NOT_FOUND`. | app/routers.py:964-983 |

### me (`/api/v1/me`)
| Method | Path | Auth | Request | Response | Purpose | file:line |
|---|---|---|---|---|---|---|
| GET | /api/v1/me/preferences | Bearer | – | `PreferencesOut` (see below) | Onboarding/profile answers plus listening totals. | app/routers.py:1109-1112 |
| PATCH | /api/v1/me/preferences | Bearer | `PreferencesUpdate {age_group?, country?, region_code?, city?≤80, languages?≤40, genres?≤40, artists?≤20 (each ≤80), regional_styles?≤20, listening_times?≤10, listening_contexts?≤10, personalisation_on?, onboarding_step? 0-4, complete=false}` | `PreferencesOut` | Partial save. Only fields that are sent change; null clears. 422 `REGION_COUNTRY_MISMATCH`. | app/routers.py:1115-1143 |
| POST | /api/v1/me/listening-events | Bearer | `ListeningEventsIn {events: 1-100 × {client_id ^[A-Za-z0-9_-]{8,64}$, track_id>0, started_at (tz-aware), seconds 0-14400, outcome complete\|skip\|partial\|stopped, context? ^[a-z_]{1,20}(:[A-Za-z0-9_-]{1,40})?$, offline=false}}` | `ListeningEventsOut {received, stored, reason?:"personalisation_off"}` | Batch play upload, idempotent per `client_id`. | app/routers.py:1160-1200 |
| GET | /api/v1/me/recommendations | Bearer | – | `RecommendationsOut {for_date, personalised, locked_reason?: off\|minor, needs?, collections: Mix[]}` | "Made Just For You". | app/routers.py:1229-1239 |
| POST | /api/v1/me/recommendations/feedback | Bearer | `RecoFeedbackIn {track_id≥1, signal: not_interested\|more_like_this, undo=false}` | 204 | "Not for me" / "More like this". 404 `TRACK_NOT_FOUND`. | app/routers.py:1242-1249 |
| DELETE | /api/v1/me/recommendations | Bearer | – | `RecoReset {recommendation_runs, recommendation_feedback, daily_playlists}` | Resets recommendations and writes an `account` notification. | app/routers.py:1252-1260 |
| GET | /api/v1/me/daily | Bearer | – | `DailyOut {for_date, playlists: Mix[]}` | Daily playlists. | app/routers.py:1263-1269 |
| GET | /api/v1/me/insights?period=7d\|30d\|365d\|all | Bearer | – | `InsightsOut` (app/schemas.py:723-738) | Listening stats. | app/routers.py:1279-1285 |
| GET | /api/v1/me/insights/recap/{month YYYY-MM} | Bearer | – | `RecapOut` (app/schemas.py:741-760) | Monthly recap. 404 `NO_RECAP` under 5 plays. | app/routers.py:1288-1299 |
| GET | /api/v1/me/notifications | Bearer | – | `NotificationsOut {unread, items: NotificationOut[] {id, kind, title, body, link, created_at, read_at}}` | In-app list (max 50). Writes due notifications first: welcome, recaps. | app/routers.py:1312-1319 |
| GET | /api/v1/me/notifications/unread | Bearer | – | `UnreadOut {unread}` | Bell count. Also writes due notifications. | app/routers.py:1322-1325 |
| POST | /api/v1/me/notifications/{id}/read | Bearer | – | `UnreadOut` | Mark one read. | app/routers.py:1328-1331 |
| POST | /api/v1/me/notifications/read-all | Bearer | – | `UnreadOut {unread:0}` | Mark all read. | app/routers.py:1334-1337 |
| GET | /api/v1/me/recent-items | Bearer | – | `RecentItem[] {type: track\|collection, track?, key?, title?, subtitle?, cover_url?, link?, icon?}` | "Jump back in", up to 8 items. | app/routers.py:1341-1353 |
| DELETE | /api/v1/me/listening-history | Bearer | – | `HistoryCleared {listening_events, recently_played, feedback, recommendation_runs, daily_playlists}` | Clears history and writes an `account` notification. | app/routers.py:1356-1366 |

`PreferencesOut` (app/schemas.py:541-559):
- Answers: `age_group, country, region_code, city, languages[], genres[], artists[], regional_styles[], listening_times[], listening_contexts[]`.
- Personalisation: `personalisation_on, personalisation_effective, personalisation_locked ("minor"|null)`.
- Onboarding: `onboarding_step, onboarding_completed`.
- Totals: `listening {plays, seconds, since}`.

`Mix = {key, title, subtitle, now, tracks: RecommendedTrack[]}`, where `RecommendedTrack = TrackOut + reason {code, text, share?} + factors[]` (app/schemas.py:644-660).

### reference
| Method | Path | Auth | Request | Response | Purpose | file:line |
|---|---|---|---|---|---|---|
| GET | /api/v1/reference | None | – | `{age_groups, countries, regions{IN:[…]}, languages, genres, regional_styles, listening_times, listening_contexts, onboarding_steps:4}` | Static answer lists for onboarding; the server validates against the same lists. | app/routers.py:1078-1085; data at app/preferences.py:21-188 |

### regional (`/api/v1/regional`)
| Method | Path | Auth | Request (query) | Response | Purpose | file:line |
|---|---|---|---|---|---|---|
| GET | /api/v1/regional/{country}/overview | Bearer | `region?≤8` | `RegionalOverview {country, total, regions: RegionCount[] {code, label, type, tracks}, languages: TagCount[], styles: TagCount[]}` | State counts (0 included), plus languages and styles. With `region`, languages and styles are counted within that state. 404 `UNKNOWN_COUNTRY` (only `IN`); 422 `UNKNOWN_REGION`. | app/routers.py:1397-1417 |
| GET | /api/v1/regional/{country}/tracks | Bearer | `region?, language?≤4, style?≤20, q?≤80, limit 1-100 (40), offset` | `TrackPage` | Filtered regional songs. 422 `UNKNOWN_*`. | app/routers.py:1420-1436 |
| GET | /api/v1/regional/{country}/search | Bearer | `q 1-80` | `RegionalSearch {regions, tracks (≤30)}` | Matches state names plus songs/artists. | app/routers.py:1439-1449 |
| GET | /api/v1/regional/for-you | Bearer | – | `RegionalSection[] {key, title, reason, tracks}` | Built from your answers. `[]` when personalisation is off or the listener is under 18. | app/routers.py:1452-1464 |

### internal
| Method | Path | Auth | Request | Response | Purpose | file:line |
|---|---|---|---|---|---|---|
| GET | /api/v1/push/vapid-public-key | None | – | `{public_key}` | Used for `pushManager.subscribe`. | app/routers.py:1044-1047 |
| POST | /api/v1/internal/tick | Header `X-Tick-Secret` (constant-time compare) | – | `{checked, sent, suppressed, failed, reasons[]}` | One scheduler pass. 503 `TICK_NOT_CONFIGURED` if the secret is unset; 403 `FORBIDDEN` if wrong. | app/routers.py:1050-1072 |

### recordings (`app/recordings.py`)
| Method | Path | Auth | Request | Response | Purpose | file:line |
|---|---|---|---|---|---|---|
| GET | /api/v1/me/recordings | Bearer | – | `RecordingsOut {items: RecordingOut[] (ready only), used_bytes, quota_bytes, max_file_bytes, max_minutes}` | Lists recordings. First deletes unfinished saves older than 1 h. | app/recordings.py:176-186 |
| POST | /api/v1/me/recordings | Bearer | `RecordingIn {title 1-120 (whitespace collapsed), duration_ms 500-14,400,000, recorded_at, preferred=cleaned\|original, processing: dict (stored ≤8000 chars of JSON), peaks: float[] ≤400 (clamped 0-1, rounded to 3 decimals)}` | `RecordingOut` (201) | Creates the metadata row. 413 `RECORDING_TOO_LONG` (> max minutes + 5 s) or `STORAGE_FULL`. | app/recordings.py:189-212 |
| PUT | /api/v1/me/recordings/{id}/files/{version: original\|cleaned} | Bearer (read manually from the request) | Raw audio body. Content-Type is one of audio/webm, ogg, mp4, wav (plus aliases video/webm, audio/x-wav, audio/wave, audio/x-m4a, audio/m4a). | `RecordingOut` | Uploads one version. Checks magic bytes. 415 `UNSUPPORTED_AUDIO`; 413 `FILE_TOO_LARGE` / `STORAGE_FULL`; 422 `BAD_AUDIO` (<64 bytes or wrong magic). | app/recordings.py:215-249 |
| PATCH | /api/v1/me/recordings/{id} | Bearer | `RecordingPatch {title?, preferred?}` | `RecordingOut` | Renames or picks the preferred version. 409 `VERSION_MISSING`. | app/recordings.py:252-264 |
| DELETE | /api/v1/me/recordings/{id} | Bearer | – | 204 | Deletes the metadata, files and chunks explicitly. | app/recordings.py:267-284 |
| GET | /api/v1/recordings/{id}/audio/{version}?t=<signed jwt> | Signed link (`typ=rec`, rid, uid, v, exp 12 h) | Optional `Range: bytes=a-b` / `bytes=-n` | Audio bytes: 200, 206 with Content-Range, or 416. Headers: `Accept-Ranges`, `Cache-Control: private, max-age=3600`, `nosniff`. | Plays a private recording in `<audio>`. 403 `LINK_EXPIRED` / `FORBIDDEN`; 404 if deleted. | app/recordings.py:290-313 |

`RecordingOut = {id, title, duration_ms, recorded_at, created_at, preferred, processing, peaks, versions: {original|cleaned: {mime, size, url}}, ready}` (app/schemas.py:836-846).

**Total: 69 routes** (1 health, 16 auth, 5 hobbies, 3 playlists, 2 tracks, 2 feedback, 4 catalogue, 15 library, 1 shared, 15 me, 1 reference, 4 regional, 2 internal, 6 recordings).

---

## 2. Database tables

Definitions are in `app/schema.sql` (SQLite) and `app/schema_postgres.sql` (same tables). In Postgres, ids are SERIAL, REAL is DOUBLE PRECISION and BLOB is BYTEA. Timestamps stay TEXT `YYYY-MM-DD HH:MM:SS` UTC on both. JSON fields are stored as TEXT.

| Table | Columns | Purpose | file:line |
|---|---|---|---|
| users | id PK, email UNIQUE, password_hash (bcrypt-12), display_name, timezone DEFAULT 'Asia/Kolkata', push_subscription (JSON), quiet_hours DEFAULT `{"start":"23:30","end":"06:00"}`, raw_hobby_text, created_at | Accounts. No API sets `quiet_hours`. | schema.sql:8-18 |
| hobbies | id, user_id→users CASCADE, activity, mood, confidence, days JSON DEFAULT `["DAILY"]`, start_time, end_time ("HH:MM" local), target_vector JSON[6], notifications_on 0/1, user_confirmed 0/1, source_sentence, created_at | Confirmed hobbies and their drifting mood vector. | schema.sql:21-36 |
| tracks | id, source DEFAULT 'kaggle' (kaggle/jamendo/audius/wikimedia/archive…), source_id, title, artist, genre, duration_ms, tempo_n, energy, valence, danceability, acousticness, instrumentalness (all 0-1, NOT NULL), audio_url, cover_url, created_at, UNIQUE(source, source_id) | Shared catalogue with its 6 audio features. | schema.sql:43-63 |
| playlists | id, user_id, hobby_id→hobbies CASCADE (NOT NULL), name, track_ids JSON, generated_at | One generated playlist per hobby. | schema.sql:66-75 |
| feedback | id, user_id, hobby_id SET NULL, track_id SET NULL, event CHECK like/dislike/skip/complete, position_ms, created_at | Track feedback events. | schema.sql:78-87 |
| notification_log | id, user_id, hobby_id, sent_at, status CHECK sent/suppressed/failed, suppression_reason, response CHECK accepted/dismissed/ignored | Scheduler decisions and push responses (the evaluation metric). | schema.sql:92-101 |
| mood_profiles | mood PK + 6 features | The 7 seed mood vectors (energetic, focus, calm, calm-creative, uplifting, melancholic, neutral), re-seeded on every boot. | schema.sql:106-123 |
| liked_songs | user_id, track_id, created_at, PK(user_id, track_id) | Likes. | schema.sql:137-146 |
| user_playlists | id, user_id, name, description, cover_url (custom data URL or NULL), created_at, updated_at | Hand-made playlists. | schema.sql:149-159 |
| user_playlist_tracks | playlist_id CASCADE, track_id CASCADE, position, added_at, PK(playlist_id, track_id) | Playlist membership and order. | schema.sql:161-172 |
| recently_played | id, user_id, track_id, played_at | Append-only play starts. | schema.sql:177-184 |
| playlist_shares | token PK, playlist_id UNIQUE CASCADE, created_at | Public share links (`secrets.token_urlsafe(16)`). | schema.sql:192-197 |
| pending_signups | email PK, display_name, timezone, password_hash, code_hash (HMAC), expires_at REAL (unix), sent_at REAL, attempts | Email-verification sign-ups in progress. | schema.sql:204-213 |
| user_phones | user_id PK CASCADE, phone UNIQUE (E.164), verified_at | Verified phone per account. | schema.sql:219-223 |
| login_codes | key PK (`login:email:<e>`, `login:phone:<p>`, `link:<uid>:<p>`), user_id, code_hash (NULL for Twilio codes), expires_at, sent_at, attempts | Sign-in and phone-link codes. Rows a day past expiry are purged on each save. | schema.sql:230-237 |
| user_avatars | user_id PK, image (data URL), updated_at | Profile pictures. | schema.sql:243-247 |
| user_preferences | user_id PK, age_group, country, region_code, city, languages/genres/artists/regional_styles/listening_times/listening_contexts (JSON arrays), personalisation_on DEFAULT 1, onboarding_step, onboarding_completed_at, updated_at | Onboarding answers. | schema.sql:258-274 |
| listening_events | id, user_id, track_id, client_id, started_at (UTC), seconds, outcome CHECK complete/skip/partial/stopped, context, local_hour, offline, UNIQUE(user_id, client_id) | Finished plays. | schema.sql:281-297 |
| track_tags | track_id, kind CHECK language/region/style, value, evidence, PK(track_id, kind, value) | Regional tags. | schema.sql:308-315 |
| track_licenses | track_id PK, license, license_url, attribution_url NOT NULL, credit, downloadable 0/1 | Licence, credit and download permission. | schema.sql:320-327 |
| recommendation_runs | id, user_id, collection, for_date (local), track_ids JSON, reasons JSON `{tid:{reason, factors}}`, weights JSON `{title, subtitle, weights}`, created_at | Stored "Made Just For You" mixes, kept 14 days. | schema.sql:336-347 |
| recommendation_feedback | user_id, track_id, signal CHECK not_interested/more_like_this, created_at, PK(user_id, track_id, signal) | Mix feedback. | schema.sql:350-356 |
| daily_playlists | user_id, kind, for_date, track_ids, reasons, PK(user_id, kind, for_date) | Daily playlists, kept 7 days. Empty rows mark kinds that could not be made. | schema.sql:360-367 |
| notifications | id, user_id, kind, title, body, link, dedupe_key, created_at, read_at, UNIQUE(user_id, dedupe_key) | In-app notifications, kept 90 days. | schema.sql:374-386 |
| recordings | id, user_id, title, duration_ms, recorded_at, preferred DEFAULT 'cleaned', processing JSON, peaks JSON, created_at | Recording metadata. | schema.sql:393-404 |
| recording_files | id, recording_id CASCADE, version, mime, size, chunk_size, created_at, UNIQUE(recording_id, version) | One row per version. | schema.sql:406-415 |
| recording_chunks | file_id CASCADE, seq, data BLOB/BYTEA, PK(file_id, seq) | 256 KB audio chunks. | schema.sql:417-422 |
| app_meta | key PK, value | **Not in either schema file.** Created at runtime by `CREATE TABLE IF NOT EXISTS`. Stores the SHA-256 of the regional catalogue and the Audius rights file. | app/regional.py:59-60, 107, 288 |

---

## 3. Authentication model

**Passwords**
- bcrypt, cost 12 (`app/security.py:22, 60-70`).
- Rules: 8-128 chars, plus a display name of 1-80 chars (`app/schemas.py:46-50`).
- Emails are lower-cased and stripped in the code flows. One-step `/register` passes `payload.email` without lower-casing (`app/routers.py:227-235`), which is inconsistent.

**JWT**
- HS256. Payload `{sub: str(user_id), iat, exp}` (`app/security.py:73-97`).
- Expiry is `JWT_EXPIRY_HOURS`, default 168 (7 days).
- There are no refresh tokens and no revocation.
- If `JWT_SECRET` is unset, a random per-process key is used: every restart signs everyone out. Startup logs a warning, and `/health.jwt_secret_set` reports it (`app/security.py:44-57`, `app/main.py:74-81`).
- The same secret also keys the email-code HMAC (`app/routers.py:94-98`) and the recording links (`app/recordings.py:127-144`). Rotating it invalidates all three.

**Registration**
- Mail off (`mailer.enabled()` false): `/register/start` creates the account at once (201 with token). `/register` also works.
- Mail on: `/register/start` stores a `pending_signups` row (bcrypt hash plus an HMAC of a 6-digit code from `secrets.randbelow`).
  - The code is valid 10 minutes (`CODE_MINUTES`), allows 5 attempts (`MAX_ATTEMPTS`), and can be resent after 30 s (`RESEND_SECONDS`) (`app/routers.py:89-91`).
  - If the email fails to send, the pending row is deleted.
  - `/register/verify` creates the user; `/register/resend` sends a new code.
  - `/register` returns 403 while mail is on.
- Email content: `app/mailer.py:39-65`. Subject `"<code> is your TuneMate code"`; HTML in a dark theme.

**Passwordless sign-in** (`app/routers.py:241-370`)
- Channels are `email`, `sms` and `call`.
- Email codes are generated locally and HMAC-stored in `login_codes`.
- Phone codes are generated, sent and checked by Twilio Verify; the local row only binds the code to an account and paces resends.
- Account enumeration is prevented: the response is the same whether the account exists or not, and no mail is sent for unknown addresses.
- The destination is masked: `a**@domain`, `+91 ***** 43210`.
- Phone normalisation: a bare 10-digit number is read as `+91`; `00` becomes `+`; a leading 0 is dropped; the result must match E.164 `^\+[1-9]\d{7,14}$` (`app/twilio_verify.py:40-56`).

**Phone linking**: `/auth/me/phone/start|verify` with key `link:<uid>:<phone>`. One phone per account and one account per phone (409 `PHONE_TAKEN`). `DELETE /auth/me/phone` unlinks it.

**Avatar**: a data URL (jpeg/png/webp base64, ≤400 000 chars) stored in `user_avatars` and returned inline in `UserOut.avatar`. The client crops it to 256 px.

**Not implemented** (verified by grep):
- No password reset or forgot-password flow.
- No password or email change: `UserUpdate` says so explicitly (`app/schemas.py:77-85`).
- No account-deletion endpoint. `tests/test_preferences.py:336-344` deletes the users row directly in SQL to check cascades. Every child table uses ON DELETE CASCADE.
- No logout endpoint: tokens are stateless, so the client simply discards them.

---

## 4. Background jobs, push and email

**There is no in-process scheduler.** `app/scheduler.py:tick()` runs only when `POST /api/v1/internal/tick` is called with `X-Tick-Secret == INTERNAL_TICK_SECRET`.

**External cron**: a Cloudflare Worker in `keepalive/`.
- The cron is `* * * * *` (every minute; `keepalive/wrangler.toml`). The file's comment says every 5 minutes, which is stale.
- Each run calls `GET /health` (to keep the Render free tier awake) and, if the Worker secret `TICK_SECRET` is set, `POST /api/v1/internal/tick` (`keepalive/src/index.js:30-40`).
- Opening the Worker URL runs one pass by hand.
- The Android app schedules its own local reminders and does not need the tick (comment in `keepalive/src/index.js:11-12`).

**`tick()` logic** (`app/scheduler.py:203-282`)
1. Select every hobby with a `start_time`, joined to the user's timezone, push subscription and quiet hours.
2. Convert UTC now to the user's IANA zone. An unknown zone falls back to UTC.
3. The day must match: `DAILY` or a weekday code.
4. The window must have just opened: the circular minutes difference from `start_time` must be < 5 (`TICK_MINUTES`).
5. The hobby must not have been handled recently: any `notification_log` row for it within 10 minutes counts.
6. Suppression rules, checked in order (`app/scheduler.py:151-165`), each logged as `suppressed`:
   - `disabled` (`notifications_on`=0)
   - `quiet_hours` (from `users.quiet_hours`; wraps midnight)
   - `already_playing` (`playing_user_ids` is never passed by the endpoint, so this never fires in production)
   - `recently_dismissed` (a `dismissed` response in the last 2 h)
   - `daily_cap` (6 or more `sent` rows on the user's local date)
7. Payload: `{title: Activity, body: "Your mix is ready", image: first cover, data: {hobby_id, playlist_id, action: "OPEN_PLAYLIST"}}`.
8. Send with `pywebpush.webpush` (VAPID private key, claim `sub = mailto:VAPID_CONTACT`, timeout 10 s).
   - No subscription is recorded as `suppressed/no_subscription`.
   - An exception is recorded as `failed` (first 120 chars of the error).
   - A 404/410 from the push service clears the user's subscription.
9. Always insert a `notification_log` row. When delivering, also add an in-app `reminder` notification:
   - title `Time for <activity>`, link `#/hobby/<playlist_id>` (or `#/ai`)
   - dedupe key `reminder:<hobby>:<local YYYY-MM-DD HH:MM>`

**Push subscription**
- `PATCH /auth/push-subscription` saves it. A browser endpoint can belong to only one account: saving it clears the same endpoint from other users (`app/db.py:433-455`).
- `UserOut.push_enabled` is `bool(push_subscription)`.
- Client: `frontend/src/push.js`, `frontend/public/sw.js`. The service worker posts `/api/v1/feedback/notification` with `accepted` (tap or Play) or `dismissed` ("Not now").
- VAPID keys come from `scripts/make_vapid_keys.py`.

**In-app notifications** (`app/notify.py`)
- Kinds and when they are written:

| Kind | Written by | Link |
|---|---|---|
| `mixes` | first build of the day (app/personalise.py:913-918) | `#/mix/reco:<key>` |
| `daily` | first daily-playlist build of the day (app/daily.py:168-172) | `#/mix/daily:<kind>` |
| `reminder` | the tick | `#/hobby/<id>` |
| `recap` | lazily on list/unread (app/notify.py:62-72) | `#/insights/<YYYY-MM>` |
| `playlist` | hobby playlist refresh | `#/hobby/<id>` |
| `account` | welcome (written lazily on the first list/unread call), history cleared, recommendations reset | `#/`, `#/profile` |

- A recap for the current month waits until day 28 or later.
- Rows are deduplicated by `UNIQUE(user_id, dedupe_key)`. Title is capped at 140 chars, body at 300, key at 120.
- Rows older than 90 days are deleted when the list is read; the list returns at most 50.

**Email** (`app/mailer.py`)
- Brevo HTTPS API if `BREVO_API_KEY` and `MAIL_FROM` are set (POST `https://api.brevo.com/v3/smtp/email`, 15 s timeout). This route exists because Render's free tier blocks SMTP.
- Otherwise SMTP if `SMTP_USER` and `SMTP_PASSWORD` are set: SSL on port 465, otherwise STARTTLS. The default host is smtp.gmail.com.
- Used only for sign-up and sign-in codes.

**SMS and voice**: Twilio Verify over plain HTTPS with Basic auth (`app/twilio_verify.py:59-93`). A 404 on VerificationCheck is treated as expired.

---

## 5. Environment variables and config (`app/config.py`)

`.env` is loaded with `os.environ.setdefault`, so real environment variables win (`app/config.py:15-27`).

| Var | Default | Used for |
|---|---|---|
| DATABASE_URL | `sqlite:///./tunemate.db` (relative to backend/) | `postgres://` or `postgresql://` selects Postgres through a psycopg pool (min 1, max 8) (app/db.py:47, 159-182) |
| JAMENDO_CLIENT_ID | "" | scripts/ingest_jamendo.py only |
| RECO_WEIGHTS | "" | JSON override of the personalise weights (app/personalise.py:90-100) |
| JWT_SECRET | "" (random per process) | JWT, code HMAC, recording links |
| JWT_EXPIRY_HOURS | 168 | Token lifetime |
| INTERNAL_TICK_SECRET | "" (tick refuses with 503) | /internal/tick |
| VAPID_PUBLIC_KEY | "" | /push/vapid-public-key |
| VAPID_PRIVATE_KEY | "" | webpush; sending raises if unset |
| VAPID_CONTACT | admin@example.com | VAPID `sub` claim |
| ALLOWED_ORIGINS | http://localhost:5173 | CORS, comma-separated, credentials allowed |
| BREVO_API_KEY, MAIL_FROM | "" | Brevo email |
| MAIL_FROM_NAME | TuneMate | Sender name |
| SMTP_HOST / SMTP_PORT / SMTP_USER / SMTP_PASSWORD | smtp.gmail.com / 465 / "" / "" | SMTP email |
| TWILIO_ACCOUNT_SID / TWILIO_AUTH_TOKEN / TWILIO_VERIFY_SID | "" | Phone codes (all three required) |
| RECORDING_MAX_FILE_MB | 16 | Per-file upload cap |
| RECORDING_QUOTA_MB | 100 | Per-user recordings quota |
| RECORDING_MAX_MINUTES | 10 | Max recording length (+5 s slack) |
| TUNEMATE_UNSEAL_HOLDOUT | unset | Offline evaluation only (app/evalset.py:204-234, scripts/evaluate.py:357) |

Other settings:
- Keepalive Worker secret: `TICK_SECRET`, which must equal `INTERNAL_TICK_SECRET`.
- Frontend: `VITE_API_BASE` (`frontend/src/push.js:10`).
- Fixed paths in code: `DATA_DIR = backend/data` (seed `data/seed/tracks.csv.gz`, `data/regional/tracks.json`, `data/audius_rights.json`, `data/eval/*`).
- Models baked into the Docker image: spaCy `en_core_web_sm` and SBERT `all-MiniLM-L6-v2` (`Dockerfile`).
- Runtime: Python 3.11; pins are in `requirements.txt`.

---

## 6. Feature list

### Health / deploy check
- What it does: Returns liveness, catalogue size, whether models are loaded, whether `JWT_SECRET` is set, whether email verification is on, and the database engine.
- Where: app/main.py:174-190; frontend/src/api.js:53 (warm-up ping); keepalive/src/index.js:31.
- Depends on: `app.state`, mailer config, DATABASE_URL.
- User-visible entry point: none (the client uses it to wake the server).
- Existing tests: tests/test_api.py::test_health_needs_no_auth, tests/test_preferences.py::test_health_names_the_database_engine.
- Rebuild notes: Never expose secret values or the database URL. No auth. The keepalive Worker relies on this exact path, outside `/api/v1`.

### Email + password sign-up (with optional email-code verification)
- What it does: Two-step sign-up with a 6-digit emailed code when mail is configured; one-step otherwise.
- Where: app/routers.py:87-238; app/db.py:278-339; app/mailer.py; frontend/src/api.js:131-140.
- Depends on: `users`, `pending_signups`, BREVO_* or SMTP_*, JWT_SECRET (HMAC key).
- User-visible entry point: the sign-up screen.
- Existing tests: tests/test_otp.py (all 10), tests/test_api.py::test_register_*, test_a_duplicate_email_is_rejected, test_a_short_password_is_rejected.
- Rebuild notes:
  - Status codes differ by mode: 202 when a code is sent, 201 with a token when mail is off.
  - Values to keep: 10-minute expiry, 5 attempts, 30 s resend, "N tries left" message.
  - A mail failure deletes the pending row.
  - `/register` must return 403 while mail is on.
  - The code is stored only as an HMAC.
  - The default timezone is Asia/Kolkata.

### Sign-in methods discovery
- What it does: Reports whether email codes and phone codes are available.
- Where: app/routers.py:283-286; frontend/src/api.js:142.
- Depends on: mailer and Twilio env vars.
- User-visible entry point: the login screen options.
- Existing tests: tests/test_code_login.py::test_methods_report_what_is_configured.
- Rebuild notes: `password` is always true.

### Password login
- What it does: Checks the bcrypt hash and returns a JWT plus the user.
- Where: app/routers.py:441-452; app/security.py.
- Depends on: `users`, JWT_SECRET, JWT_EXPIRY_HOURS.
- User-visible entry point: the login screen.
- Existing tests: tests/test_api.py::test_login_works_and_wrong_passwords_do_not, test_an_unknown_email_gives_the_same_error_as_a_wrong_password.
- Rebuild notes: One error for an unknown email and a wrong password: 401 `INVALID_CREDENTIALS`.

### Passwordless sign-in code (email / SMS / voice call)
- What it does: Sends and verifies a one-time code to sign in.
- Where: app/routers.py:241-370; app/twilio_verify.py; app/db.py:388-414; frontend/src/api.js:144-146.
- Depends on: `login_codes`, `user_phones`, Brevo/SMTP, Twilio Verify.
- User-visible entry point: the login screen "use a code" option.
- Existing tests: tests/test_code_login.py (all 12).
- Rebuild notes:
  - Same response for unknown accounts (no mail or text is sent).
  - Masked destination.
  - Pacing per key.
  - Phone sign-in works only for a verified linked phone.
  - Normalisation defaults to +91.
  - A Twilio failure is 502 `CODE_NOT_SENT`.

### Phone number on the account
- What it does: Links, verifies and unlinks one E.164 phone per account.
- Where: app/routers.py:374-418, 435-438; frontend/src/api.js:148-151.
- Depends on: `user_phones`, `login_codes` (key `link:<uid>:<phone>`), Twilio.
- User-visible entry point: Profile / account settings.
- Existing tests: tests/test_code_login.py::test_phone_must_be_verified_before_it_signs_in, test_a_number_cannot_be_on_two_accounts, test_removing_the_phone_stops_phone_sign_in.
- Rebuild notes:
  - Ownership is re-checked at verify time.
  - On a wrong code, phone_verify does not delete the row when the attempts run out; it keeps decrementing to 0 (message uses `max(left, 0)`). This is less strict than the sign-in flow.

### Session and current user
- What it does: The Bearer JWT dependency, plus `GET /auth/me`.
- Where: app/routers.py:63-83, 455-457; app/security.py:73-97.
- Depends on: JWT_SECRET; `users`, `user_phones`, `user_avatars`, `user_preferences`.
- User-visible entry point: app startup.
- Existing tests: tests/test_api.py::test_me_returns_the_caller, test_protected_routes_need_a_token, test_a_garbage_token_is_rejected; tests/test_preferences.py::test_me_reports_when_the_account_was_made.
- Rebuild notes:
  - `UserOut` includes `avatar` (the full data URL), `push_enabled` and `onboarding_completed`.
  - The token `sub` is a string.
  - Error codes to keep: `TOKEN_EXPIRED` vs `INVALID_TOKEN` vs `USER_NOT_FOUND`.

### Profile edit (name, timezone)
- What it does: Changes the display name and IANA timezone.
- Where: app/routers.py:460-467; app/schemas.py:77-107; app/db.py:422-430.
- Depends on: `users`.
- User-visible entry point: the Profile screen.
- Existing tests: tests/test_preferences.py::test_a_listener_can_rename_themselves, test_a_blank_name_or_unknown_timezone_is_refused, test_email_cannot_be_changed_through_the_profile, test_renaming_needs_a_token.
- Rebuild notes: The timezone drives reminders, mixes, the daily-playlist day, insights and the `local_hour` of plays. Only these two columns are writable.

### Profile picture
- What it does: Stores a cropped JPEG/PNG/WebP data URL per user.
- Where: app/routers.py:421-432; app/db.py:342-359; app/schemas.py:321, 339-349.
- Depends on: `user_avatars`.
- User-visible entry point: the Profile avatar.
- Existing tests: tests/test_profile_media.py (picture tests).
- Rebuild notes: Stored in the database because the host disk is ephemeral. Max 400 000 chars. SVG is rejected.

### Web Push subscription and VAPID key
- What it does: Saves the browser push subscription and serves the VAPID public key.
- Where: app/routers.py:470-474, 1044-1047; app/db.py:433-455; frontend/src/push.js.
- Depends on: `users.push_subscription`, VAPID_* env vars.
- User-visible entry point: the "turn on reminders" toggle.
- Existing tests: tests/test_profile_media.py::test_push_status_is_reported_and_survives_a_new_sign_in, test_push_can_be_turned_off, test_one_browser_subscription_belongs_to_one_account; tests/test_api.py::test_the_vapid_public_key_is_served_for_subscribe.
- Rebuild notes: One endpoint, one account (other accounts are cleared). `null` clears it.

### Hobby analysis (NLP pipeline)
- What it does: Turns free text into hobbies (activity span, mood, confidence, days, start/end time, source sentence), plus sentences it could not place. It saves nothing.
- Where:
  - app/routers.py:493-525; app/pipeline.py
  - app/extract.py: spaCy EntityRuler over the gazetteer, a dependency fallback, then an SBERT likeness filter with `SIMILARITY_THRESHOLD=0.60`
  - app/mood.py: gazetteer term, then the head word, then SBERT cosine against mood descriptors; `MOOD_THRESHOLD=0.30`, otherwise `neutral`
  - app/temporal.py: phrase windows, clock regex, day patterns
  - app/gazetteer.py: about 350 terms
  - frontend/src/api.js:161
- Depends on: spaCy `en_core_web_sm`, SBERT `all-MiniLM-L6-v2` (loaded once at startup).
- User-visible entry point: the AI/hobby text entry screen (`#/ai`, inferred from the notification link).
- Existing tests: tests/test_api.py::test_analyze_*; tests/test_pipeline.py, tests/test_extract.py, tests/test_mood.py, tests/test_temporal.py (all).
- Rebuild notes:
  - Days are returned as `["DAILY"]` or weekday codes split from `"MON;WED"`.
  - An empty start or end becomes null.
  - The thresholds were tuned against the evaluation set, so keep them.
  - Loading the models per request costs 3-8 s.

### Hobby confirm and playlist generation
- What it does: Saves the reviewed hobbies (`user_confirmed=1`), stores the raw paragraph, and builds a 30-track playlist per hobby.
- Where: app/routers.py:528-577; app/recommend.py (nearest-neighbour over 6 features, genre exclusions per mood, top-200 pool shuffled, max 3 tracks per artist, playable only); app/db.py:516-537.
- Depends on: `hobbies`, `playlists`, `mood_profiles`, `tracks`.
- User-visible entry point: the review screen "Confirm".
- Existing tests: tests/test_api.py::test_confirm_*, test_analyze_confirm_playlist_end_to_end; tests/test_recommend.py; tests/test_seed.py::test_confirm_on_an_empty_catalogue_answers_503_with_cors_headers.
- Rebuild notes:
  - Playlist name is `<"High Energy"|"Deep Focus"|"Wind Down"|"Creative Flow"|"Good Mood"|"Slow Burn"|"Everyday"> <Activity Title>` (app/routers.py:528-534).
  - The target vector is the mood profile copy, falling back to neutral.
  - An empty catalogue returns 503 `CATALOGUE_EMPTY` with CORS headers.
  - Confirming again adds new hobby rows; it does not replace existing ones.

### Hobby management
- What it does: List, patch and delete hobbies.
- Where: app/routers.py:580-605; app/db.py:481-512; frontend/src/api.js:154, 168-170.
- Depends on: `hobbies` (playlists cascade on delete).
- User-visible entry point: the hobby list and edit screens.
- Existing tests: tests/test_api.py::test_patch_updates_a_hobby, test_patching_a_missing_hobby_is_a_clean_404, test_one_user_cannot_see_anothers_hobbies, test_delete_removes_a_hobby.
- Rebuild notes:
  - `HobbyPatch` has no days validator, so unknown day codes are accepted on PATCH.
  - A null or empty time cannot clear `start_time` or `end_time`: `exclude_none` plus `update_hobby` drop None values (app/db.py:495).
  - PATCHing the mood does not reset `target_vector`.

### Hobby playlists (view and refresh)
- What it does: Lists and opens the generated playlists; refresh rebuilds from the drifted target.
- Where: app/routers.py:669-713; frontend/src/api.js:172-175.
- Depends on: `playlists`, `hobbies.target_vector`, recommender, `notifications`.
- User-visible entry point: `#/hobby/<playlist_id>`.
- Existing tests: tests/test_api.py::test_playlist_detail_carries_full_tracks, test_refresh_regenerates_the_track_list, test_a_missing_playlist_is_a_clean_404.
- Rebuild notes: `cover_url` is the first track with a cover. Refresh writes a notification with key `refresh:<id>:<unix>`.

### Track feedback and target-vector drift
- What it does: Logs like/dislike/skip/complete. With a hobby, it moves the hobby's target: `t += 0.05·w·(v−t)`, where w is like=1, complete=1, dislike=−1, skip=−0.5 (only if the skip is ≤15 s), clamped to 0-1.
- Where: app/routers.py:1010-1033; app/recommend.py:70-73, 133-156.
- Depends on: `feedback`, `hobbies`.
- User-visible entry point: player like/skip inside hobby playlists (frontend/src/api.js:177).
- Existing tests: tests/test_api.py::test_a_like_drifts_the_target_vector, test_an_unknown_feedback_event_is_rejected; tests/test_recommend.py vector tests.
- Rebuild notes:
  - `features_of` reads the recommender cached at startup (`lru_cache`). A track added after boot raises KeyError, which becomes a 500.
  - A late skip or a skip with no position leaves the vector unchanged.

### Notification response tracking
- What it does: Logs accepted/dismissed/ignored for a push reminder.
- Where: app/routers.py:1036-1040; app/db.py:603-616; frontend/public/sw.js:110-128.
- Depends on: `notification_log`.
- User-visible entry point: tapping a push notification ("Play" / "Not now").
- Existing tests: tests/test_api.py::test_notification_responses_are_logged_from_day_one.
- Rebuild notes:
  - The response is inserted as a **new** row with `status='sent'`. That row counts toward the daily cap of 6 and the "handled recently" check, and its timestamp starts the 2 h dismissal cooldown.
  - sw.js posts to a relative `/api/v1/...` URL. If the frontend and API are on different origins, this may hit the wrong host. Unclear; it depends on deployment.

### Hobby reminders (scheduler tick + Web Push)
- What it does: Sends a push when a hobby's local start time arrives, subject to the suppression rules.
- Where: app/scheduler.py; app/routers.py:1050-1072; keepalive/src/index.js; keepalive/wrangler.toml.
- Depends on: `hobbies`, `users` (timezone, push_subscription, quiet_hours), `notification_log`, `notifications`, pywebpush, VAPID_*, INTERNAL_TICK_SECRET.
- User-visible entry point: the system push notification, which opens the playlist. The Android app uses local reminders instead (frontend/src/reminders.js, per the comment).
- Existing tests: tests/test_scheduler.py (28), tests/test_api.py tick tests.
- Rebuild notes:
  - Compare wall clock plus IANA zone; never store UTC times.
  - The 5-minute window is circular, so midnight is handled.
  - The 10-minute de-dupe makes per-minute ticks safe.
  - Suppression order is fixed: disabled, quiet_hours, already_playing, recently_dismissed, daily_cap.
  - 404/410 from the push service clears the subscription.
  - `quiet_hours` is only ever the column default; there is no API to change it.
  - `already_playing` never fires in production.

### In-app notifications (bell)
- What it does: Lists event notifications with an unread count and mark-read.
- Where: app/notify.py; app/routers.py:1302-1337; frontend/src/api.js:260-263.
- Depends on: `notifications`, `listening_events` (recap check).
- User-visible entry point: the bell icon and the notifications screen.
- Existing tests: tests/test_round3.py::test_notifications_come_from_real_events_once_each, test_marking_read, test_notifications_are_private, test_bell_count_matches_the_list_from_the_start.
- Rebuild notes:
  - Welcome and recap rows are written lazily on every list or unread call, before counting, so the bell and the list always agree.
  - Dedupe keys: `welcome`, `recap:<YYYY-MM>`, `mixes:<date>`, `daily:<date>`, `reminder:…`, `refresh:…`, `reset:<unix>`, `cleared:<unix>`.
  - 90-day retention, at most 50 listed.

### Catalogue browse, genres and grouped search
- What it does: Paged, filtered and sorted catalogue; genres derived from the data; grouped search returning tracks, artists, genres and your playlists.
- Where: app/routers.py:740-815; app/db.py:635-700; frontend/src/api.js:188-195.
- Depends on: `tracks`, `user_playlists`.
- User-visible entry point: the Browse and Search screens.
- Existing tests: tests/test_library.py browse/search/genre tests.
- Rebuild notes:
  - Sort keys are whitelisted.
  - Rows with no audio are still listed, with `playable=false`.
  - Genres default to `minimum=3` and playable only.
  - Search is case-insensitive LIKE (ILIKE on Postgres).

### Mood category tracks
- What it does: Tracks for one of the 7 moods, using the hobby recommender.
- Where: app/routers.py:775-791; frontend/src/screens/MoodView.jsx, frontend/src/api.js:191.
- Depends on: `mood_profiles`, recommender.
- User-visible entry point: `#/mood/<mood>`.
- Existing tests: unclear. I found no test named for this route.
- Rebuild notes: The order is random each call (pool shuffle). Max 3 tracks per artist.

### Simple search and stream redirect (legacy)
- What it does: `/search` does a title/artist LIKE; `/tracks/{id}/stream` sends a 302 to the audio.
- Where: app/routers.py:717-733.
- Depends on: `tracks`.
- User-visible entry point: none found. The frontend uses `/catalogue/search/all`, and the player uses `audio_url` directly.
- Existing tests: tests/test_api.py::test_search_matches_title_or_artist, test_search_needs_a_query, test_stream_redirects_when_audio_exists, test_stream_is_explicit_when_there_is_no_audio_yet.
- Rebuild notes: 409 `NO_AUDIO` for metadata-only rows.

### Liked songs
- What it does: An idempotent like/unlike; the heart flag appears on every track list.
- Where: app/routers.py:819-839; app/db.py:706-742; frontend/src/api.js:198-201.
- Depends on: `liked_songs`.
- User-visible entry point: heart buttons; `#/liked`.
- Existing tests: tests/test_library.py like tests.
- Rebuild notes: PUT, not POST. Newest first, with `liked_at`. Likes feed personalisation and popularity.

### Hand-made playlists
- What it does: CRUD, add/remove tracks, reorder, custom cover.
- Where: app/routers.py:843-941; app/db.py:748-883; frontend/src/api.js:203-218.
- Depends on: `user_playlists`, `user_playlist_tracks`.
- User-visible entry point: Library and `#/playlist/<id>`.
- Existing tests: tests/test_library.py playlist tests; tests/test_profile_media.py::test_a_playlist_cover_can_be_set_and_cleared, test_renaming_does_not_touch_the_cover_or_other_playlists.
- Rebuild notes:
  - Kept separate from hobby playlists.
  - Adding appends after the current max position and skips duplicates.
  - Adding validates every id first.
  - Reordering puts listed ids first and keeps the rest in their relative order.
  - The cover falls back to the first track art; `cover_image:""` clears it.
  - Every change bumps `updated_at`, which orders the list.

### Playlist sharing (public link)
- What it does: A read-only public link that is reused, revocable and needs no account.
- Where: app/routers.py:945-983; app/db.py:889-924; frontend/src/api.js:222-227.
- Depends on: `playlist_shares`.
- User-visible entry point: the share button; the shared-playlist page opened by token.
- Existing tests: tests/test_library.py share tests; tests/test_regional.py::test_credit_follows_the_track_into_likes_and_shared_playlists; tests/test_preferences.py::test_shared_playlists_expose_no_preferences.
- Rebuild notes:
  - Only `owner_name` is exposed: no email, no ids.
  - `liked` is always false.
  - Credits are included.
  - Deleting the playlist kills the link.
  - The shared router must have no write routes.

### Recently played
- What it does: Logs play starts and lists distinct tracks by their latest play.
- Where: app/routers.py:987-1006; app/db.py:930-945; frontend/src/api.js:268-270.
- Depends on: `recently_played`, `user_preferences`.
- User-visible entry point: the Home "recent" row.
- Existing tests: tests/test_library.py::test_recently_played_records_and_dedupes, test_recent_history_is_per_listener.
- Rebuild notes: Not recorded when personalisation is not in effect (turned off, or under 18). The request still returns 204.

### Reference lists
- What it does: Static onboarding lists:
  - age groups (6, including `under_18`)
  - country (`IN` only)
  - 36 states and union territories
  - 24 languages
  - genres
  - 8 regional styles
  - 4 listening times
  - 4 contexts
- Where: app/preferences.py; app/routers.py:1078-1085; frontend/src/api.js:230.
- Depends on: none.
- User-visible entry point: the onboarding screens.
- Existing tests: tests/test_preferences.py::test_reference_lists_are_public_and_complete.
- Rebuild notes: Public. The keys must match the validators and the catalogue genre names.

### Preferences / onboarding
- What it does: Saves answers step by step; `complete` stamps onboarding done once.
- Where: app/routers.py:1088-1143; app/db.py:951-999; app/schemas.py:440-559; frontend/src/api.js:231-232.
- Depends on: `user_preferences`, `listening_events` (totals).
- User-visible entry point: the onboarding flow and Profile preferences.
- Existing tests: tests/test_preferences.py (steps, null-clears, country/state, limits).
- Rebuild notes:
  - Only fields that are sent change.
  - A state with no country sets the country; clearing the country clears the state.
  - Artist names are de-duplicated case-insensitively; list keys are de-duplicated in order (the first language is the favourite).
  - Sending `personalisation_on: null` is ignored.

### Privacy: personalisation toggle and under-18 lock
- What it does: Personalisation is effective only if it is on and the age group is not `under_18`. When not effective, no plays are recorded, there are no personal mixes, and Regional for-you is empty.
- Where: app/preferences.py:199-216; used in app/routers.py:1004, 1172, 1459; app/personalise.py:247-262.
- Depends on: `user_preferences`.
- User-visible entry point: the Profile toggle; a "locked" state for minors.
- Existing tests: tests/test_preferences.py::test_under_18_has_nothing_recorded, test_personalisation_off_stops_recording_and_on_resumes; tests/test_personalise.py::test_no_personal_data_used_or_stored_when_off; tests/test_regional.py::test_for_you_is_off_with_personalisation.
- Rebuild notes: No preferences row means personalisation is on. This is a legal design decision (DPDP Act); keep it exactly.

### Listening events ingestion
- What it does: Batch upload of finished plays.
- Where: app/routers.py:1146-1200; app/db.py:1005-1036; frontend/src/api.js:234 (uses `keepalive`).
- Depends on: `listening_events`, `tracks`, `users.timezone`.
- User-visible entry point: none (the player sends it in the background).
- Existing tests: tests/test_preferences.py::test_plays_are_stored_once_and_summed, test_seconds_are_capped_at_the_track_length, test_impossible_plays_are_dropped, test_malformed_plays_are_refused, test_an_empty_or_huge_batch_is_refused, test_local_hour_uses_the_listeners_timezone.
- Rebuild notes:
  - Idempotent by `(user_id, client_id)`.
  - Plays older than 30 days, or more than 5 minutes in the future, are dropped.
  - Unknown tracks are dropped.
  - Seconds are capped at track length + 30 s.
  - `local_hour` is computed server-side.
  - The reply says `personalisation_off` so the client stops sending.

### Clear listening history
- What it does: Deletes plays, recently played, track feedback, recommendation runs and daily playlists. Keeps likes, playlists, hobbies and preferences.
- Where: app/routers.py:1356-1366; app/db.py:1039-1065.
- Depends on: the tables above.
- User-visible entry point: Profile, "Clear listening history" (frontend/src/api.js:235).
- Existing tests: tests/test_preferences.py::test_clearing_history_keeps_likes_and_preferences; tests/test_personalise.py::test_reset_and_clear_history_forget_the_lists.
- Rebuild notes: Returns per-table counts. Writes an `account` notification linking to `#/profile`. `recommendation_feedback` is **not** cleared here; only Reset clears it.

### "Made Just For You" recommendations
- What it does: Up to 11 collections per local day, each track with a reason and its top factors.
  - Collections: Daily Mix, Mood Today, Regional Favourites, `<Lang>` Mix, For `<activity>`, Discovery Mix, New Music For You, Hidden Gems, All-Time Favourites, Throwback; plus "New on TuneMate" when personalisation is off.
  - Hybrid score: lang 0.9, region 0.6, genre 0.7, mood 0.8, activity 0.4, artist 0.8, engage 0.5, pop 0.1, novelty 0.3, minus skip 1.2, minus recent 0.8.
  - Selection is MMR with λ=0.78, max 2 per artist, a 30% discovery quota, a 30% international (untagged) share, a seeded jitter, and no artist twice in a row.
- Where: app/personalise.py (scoring 364-464, selection 560-632, collections 676-848, storage 872-980); app/routers.py:1203-1260; frontend/src/api.js:254-257.
- Depends on: `recommendation_runs`, `recommendation_feedback`, `user_preferences`, `liked_songs`, `listening_events`, `hobbies`, `track_tags`, `tracks`; env RECO_WEIGHTS.
- User-visible entry point: the Home "Made just for you" section; `#/mix/reco:<key>`; the "Why this song?" detail; "Not for me" / "More like this"; reset.
- Existing tests: tests/test_personalise.py (all 20).
- Rebuild notes:
  - The same day returns the same lists. "Not for me" removes a track immediately and permanently, and the opposite signal is deleted.
  - A collection with fewer than 5 tracks is dropped, never padded.
  - Yesterday's tracks are penalised.
  - The reason is always the largest explainable term, so it is true by construction.
  - Runs are kept 14 days.
  - Only tracks with an `audio_url` are considered, and `_mixes` filters out unplayable ones.
  - Seeds are strings `"<uid>:<date>:<key>"` passed to `random.Random`.
  - The catalogue cache is keyed on track and tag counts.

### Daily playlists
- What it does: Up to 10 kinds made once per local day:
  - Morning Energy, Deep Focus, Workout Energy, Evening Unwind, Late Night Thoughts
  - Weekend Vibes (weekends only)
  - Regional Discoveries, Language Favourites, Songs You Might Have Missed, New Independent Music
  - 20 tracks each, minimum 8.
- Where: app/daily.py; app/routers.py:1263-1269; frontend/src/api.js:258.
- Depends on: `daily_playlists` plus everything personalise uses.
- User-visible entry point: the Home daily row; `#/mix/daily:<kind>`.
- Existing tests: tests/test_personalise.py::test_daily_playlists_are_stable_and_carry_over_at_most_half, test_weekend_vibes_only_at_weekends, test_daily_endpoint_puts_this_time_of_day_first.
- Rebuild notes:
  - Carry-over from yesterday: at most half because the listener enjoyed it, 40% in total.
  - Tracks skipped in the last 2 days are excluded.
  - Kinds that match the current time band come first, with `now=true`.
  - An empty row is stored for a kind that cannot be made, so it is not retried all day.
  - 7-day retention.
  - It also works when personalisation is off, using mood targets only.

### Listening insights and monthly recap
- What it does: Totals, top 5 tracks and artists, genre/language/region shares, 24-hour and 7-weekday histograms, months, and recap months. A recap needs 5 or more plays in the month and reports new artists, busiest weekday, peak hour and more.
- Where: app/insights.py; app/routers.py:1272-1299; frontend/src/api.js:265-266.
- Depends on: `listening_events`, `tracks`, `track_tags`, `users.timezone`.
- User-visible entry point: the Insights screen; `#/insights/<YYYY-MM>`.
- Existing tests: tests/test_personalise.py::test_insights_match_hand_counts, test_monthly_recap_only_with_enough_listening, test_insights_are_only_your_own.
- Rebuild notes: Language and region shares report untagged seconds rather than guessing. Weekdays start on Monday. Everything is in the local timezone. `since` is the first recorded play.

### Jump back in (recent items)
- What it does: Merges recent songs with recently used collections, resolved from `listening_events.context`. Supported contexts: `playlist:<id>`, `hobby:<id>`, `liked`, `downloads`, `mix:<reco key or daily kind>`, `regional:<code>`, `mood:<m>`. At most 8 items.
- Where: app/recent.py; app/routers.py:1340-1353; frontend/src/api.js:264.
- Depends on: `recently_played`, `listening_events`, `user_playlists`, `playlists`, `recommendation_runs`, `daily_playlists`.
- User-visible entry point: the Home "Jump back in" row.
- Existing tests: tests/test_round3.py::test_jump_back_in_mixes_songs_and_playlists.
- Rebuild notes: Mixes count only if they exist for today. Deleted playlists are dropped. The `link` values are hash routes the frontend must support.

### Regional music (India)
- What it does: State, language and style browsing of reviewed, openly licensed recordings; counts include zeros; search; "for you" sections from home state, up to 3 languages and up to 3 styles.
- Where: app/regional.py; app/routers.py:1369-1464; frontend/src/api.js:239-251.
- Depends on: `track_tags`, `track_licenses`, `tracks`, `user_preferences`, `app_meta`; data/regional/tracks.json.
- User-visible entry point: `#/regional`, `#/regional/<IN-XX>`.
- Existing tests: tests/test_regional.py (all 17).
- Rebuild notes:
  - Only `IN` is supported.
  - The catalogue loads on boot only when the SHA-256 of `LOADER_VERSION + file` changes.
  - Withdrawn entries lose their audio and tags.
  - A language never implies a state.
  - A song appears in only one "for you" section, and empty sections are omitted.
  - Sources are limited to wikimedia and archive, with https audio only.

### Download rights and licence credits
- What it does: Every `TrackOut` carries `downloadable` and `download_reason`, plus licence, credit and attribution URL.
  - jamendo/wikimedia/archive are downloadable unless flagged otherwise.
  - audius only when the artist allowed it (from data/audius_rights.json).
  - Everything else is not downloadable.
- Where: app/regional.py:245-323; app/routers.py:622-657.
- Depends on: `track_licenses`, `app_meta`.
- User-visible entry point: download buttons; offline downloads (`#/downloads`); credit lines.
- Existing tests: tests/test_downloads.py; tests/test_round3.py::test_audius_songs_follow_the_artists_choice; tests/test_regional.py::test_every_regional_track_carries_its_credit_and_tags.
- Rebuild notes: Keep the reason strings exactly. Audius rows are re-applied only when the file hash changes.

### Recorded songs (microphone recordings)
- What it does: Private recordings. Metadata is created first, then up to two versions (original, cleaned) are uploaded. Audio is stored as 256 KB chunks in the database and streamed with Range support through 12-hour signed links. Quota and length limits apply.
- Where: app/recordings.py; schema.sql:388-422; frontend/src/record/, frontend/src/api.js:279-283.
- Depends on: `recordings`, `recording_files`, `recording_chunks`; RECORDING_* env vars; JWT_SECRET.
- User-visible entry point: the Record tab, "Recorded Songs".
- Existing tests: tests/test_recordings.py (7, including Postgres SQL translation).
- Rebuild notes:
  - Magic-byte checks.
  - Content-Length is checked before streaming the body.
  - Replacing a version subtracts its old size from the quota.
  - Only `ready` recordings (with at least one file) are listed.
  - Saves left unfinished for an hour are purged on list.
  - The preferred version falls back to cleaned, then original.
  - Delete is explicit, without relying on cascade.

### Catalogue seeding and ingestion
- What it does: On boot, tops up `tracks` from data/seed/tracks.csv.gz when the row count is below the seed's. Offline scripts ingest Kaggle features, Jamendo and Audius, borrowing feature vectors from the nearest same-genre track by duration (Audius uses its real BPM for tempo).
- Where: app/seed.py; app/jamendo.py; app/audius.py; scripts/ingest_tracks.py, ingest_jamendo.py, ingest_audius.py, export_seed.py, init_db.py.
- Depends on: `tracks`; JAMENDO_CLIENT_ID (script only); Audius public API.
- User-visible entry point: none.
- Existing tests: tests/test_seed.py, test_ingest.py, test_jamendo.py, test_audius.py, test_db.py.
- Rebuild notes:
  - Seeding never raises.
  - `insert_tracks` ignores existing `(source, source_id)` pairs.
  - The recommender is cached at boot, so catalogue changes need a restart.

### Dual database engine (SQLite / Postgres)
- What it does: SQLite-dialect SQL is translated for Postgres on the fly:
  - `datetime('now')` becomes `to_char(...)`
  - `COLLATE NOCASE` becomes `LOWER()`
  - `LIKE` becomes `ILIKE`
  - `?` becomes `%s`
  - `INSERT OR IGNORE` becomes `ON CONFLICT DO NOTHING`
  - `RETURNING id` is added for tables that have an id
  - Connections are pooled.
- Where: app/db.py:33-216.
- Depends on: DATABASE_URL, psycopg, psycopg_pool.
- User-visible entry point: none.
- Existing tests: tests/test_db.py; tests/test_recordings.py::test_postgres_translation_of_the_new_sql.
- Rebuild notes:
  - The `?` replacement is global, so a literal `?` in SQL would break it.
  - Timestamps must stay TEXT in the same format on both engines.
  - `app_meta` is created outside the schema files.

### Uniform error shape and CORS
- What it does: One JSON error envelope for every error. CORS comes from ALLOWED_ORIGINS. `EmptyCatalogue` is mapped to 503 so CORS headers survive.
- Where: app/main.py:103-159; app/security.py:23-37.
- Depends on: ALLOWED_ORIGINS.
- User-visible entry point: none.
- Existing tests: tests/test_seed.py::test_confirm_on_an_empty_catalogue_answers_503_with_cors_headers.
- Rebuild notes: The frontend reads `error.code`. Keep the code strings listed in section 1.

### Offline evaluation tooling (not part of the API)
- What it does: Annotation sheets, inter-annotator agreement, a sealed holdout split, threshold tuning and scoring scripts.
- Where: app/evalset.py; scripts/agreement.py, check_annotations.py, reconcile.py, split_eval.py, tune_thresholds.py, score_*.py, evaluate.py, make_annotation_sheet.py, verify_phase1.py; slice.py; data/eval/.
- Depends on: TUNEMATE_UNSEAL_HOLDOUT.
- User-visible entry point: none.
- Existing tests: tests/test_evalset.py, test_agreement.py, test_phase2_pipeline.py.
- Rebuild notes: Not needed by the running app. The holdout must stay sealed.

### Keepalive / cron Worker
- What it does: A Cloudflare Worker that pings `/health` and triggers `/internal/tick` every minute.
- Where: keepalive/src/index.js; keepalive/wrangler.toml.
- Depends on: Worker secret TICK_SECRET; the API URL is hard-coded (Render).
- User-visible entry point: none.
- Existing tests: none.
- Rebuild notes: Without it, Render's free tier sleeps and web reminders never fire.

---

### CI
`.github/workflows/ci.yml` runs `pytest -q` in `backend/` (Python 3.11, CPU torch, spaCy model) and `npm ci && npm run build` in `frontend/`. The local memory note says to use the `~/.venvs/tunemate` Python for pytest.
