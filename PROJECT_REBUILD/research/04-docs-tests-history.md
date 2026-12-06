# TuneMate: what the docs, tests and git history say

Sources read: README.md, TuneMate-Project-Documentation.md (1141 lines), docs/*.md, docs/tunemate-2.0/*.md, all 27 backend test files, all 14 frontend test files, and `git log --oneline -60` (43 commits, 21eac6d → 2883313). I also read the message bodies of about 30 of those commits.

I skipped docs/TuneMate-Progress.pptx. It is the 7-slide progress deck from commit f8341d5, and docs/presentation-script.md is its speaking script. Nothing secret was opened.

---

## 1. Features recovered from the docs and commit history

### A. NLP core (Tier 1, phases 1–5)
| Feature | Evidence |
|---|---|
| Free-text routine paragraph → structured hobbies (activity, mood, days, start/end, confidence, source sentence) | TuneMate-Project-Documentation.md:11, :229-246; README.md:3-4 |
| Week-1 slice `backend/slice.py` (about 40 lines, keyword + window table + SBERT mood) | Doc:91-165; README.md:98-115 |
| Preprocessing rules: stop-word removal only on the mood branch, never before temporal extraction; lemmas only for matcher patterns | Doc:248-256 |
| Activity NER, layer A: spaCy `EntityRuler` gazetteer (354 terms; the doc said "about 300"), longest phrase wins | Doc:262; docs/report-notes.md:32; tests/test_extract.py:24,59 |
| Activity NER, layer B: dependency fallback (first-person verb + object, e.g. "restore radios") | Doc:264; test_extract.py:76-82 |
| Activity NER, layer C: SBERT similarity filter against the gazetteer centroid (threshold 0.45 in the doc) rejects chores like "pay my bills" | Doc:266; test_extract.py:110-115 |
| Rejects routine self-care, and "listening to music" as a hobby | report-notes.md:46-50; test_extract.py:40,94,99 |
| Temporal: fuzzy-phrase window table, explicit clock overrides with a 60-minute centred window, bare numeral takes its half of the day from context ("6 every evening" → 18:00), named days / weekends / weekdays, nearest-time association by dependency distance, midnight-crossing windows | Doc:268-293, :1112; docs/annotation-guidelines.md:94-139; test_temporal.py |
| Extended window table: before breakfast, after college, lunch, late evening, late at night (must stay in sync with `app/temporal.py` WINDOWS) | annotation-guidelines.md:102-118 |
| A hobby with no time is "unscheduled": it still gets a playlist but no notification | Doc:293; test_pipeline.py:44 |
| Mood mapping: seed table (Appendix A), then head-word fallback, then SBERT descriptors; below 0.35 the mood is `neutral` | Doc:295-305, :1080-1098; test_mood.py |
| 7 moods: energetic, focus, calm, calm-creative, uplifting, melancholic, neutral | Doc:305; test_db.py:25 |
| Models load once in the FastAPI lifespan handler | README.md:85-87; commit 7d22612 |

### B. Evaluation tooling (phases 2 and 10)
| Feature | Evidence |
|---|---|
| Annotation workflow: make sheet → check → Cohen's kappa → reconcile → 70/30 split | README.md:172-208; annotation-guidelines.md:172-195 |
| Held-out split sealed in code: `HoldoutSealed` unless `TUNEMATE_UNSEAL_HOLDOUT=1`; seal stores a SHA-256; split refuses to re-run | README.md:202-205; report-notes.md:22-25; test_evalset.py:103 |
| `scripts/evaluate.py` writes the report (span F1, ±30 min windows, mood accuracy, confusion matrix, recommender metrics, notification log, error analysis) | docs/evaluation-report.md:1-116 |
| `scripts/score_study.py`: Precision@10, SUS, acceptance rate, correction rate, from the study CSVs | docs/user-study.md:120-129 |
| Results, held out: span F1 0.939 exact / 0.980 partial, 94.4% of windows within ±30 min, mood 100%. The doc calls the mood figure inflated | README.md:251-256; evaluation-report.md:26-39 |
| Final dataset is 200 sentences (141 tuning / 59 held out), not 100 | README.md:13; evaluation-report.md:13,28 |

### C. Recommender (phase 6, original)
| Feature | Evidence |
|---|---|
| 6-D vector `[tempo_n, energy, valence, danceability, acousticness, instrumentalness]`, with tempo_n = bpm/250 | README.md:162-170; test_db.py:32 |
| Mood target table (7 rows) | Doc:337-349; test_db.py:25 |
| score = 1 − ‖t−v‖/√6; genre exclusions (energetic excludes ambient/sleep, focus excludes metal/hardcore, every mood drops spoken word); top-200 pool, seeded shuffle, 30 tracks, max 3 per artist; `require_audio` on by default | Doc:353-371; commits 6dfcdfa, be2bd21; test_recommend.py |
| Feedback drift: α = 0.05; like or full play w = +1; skip before 15 s w = −0.5; late skip ignored; vector clamped to [0, 1] | Doc:382-390; test_recommend.py:212-245 |
| Hobby playlists are cached and regenerated on refresh | Doc:380; test_api.py:240 |

### D. Backend API and auth (phases 7 and 9, plus later)
| Feature | Evidence |
|---|---|
| Analyze saves nothing; confirm persists the reviewed hobbies and builds the playlists | README.md:89-93; commit 7d22612; test_api.py:147 |
| One error shape: `{"error": {"code", "message", "status"}}` | Doc:705-711 |
| JWT HS256 + bcrypt cost 12; same error for an unknown email and a wrong password | commit 7d22612; test_api.py:108 |
| Sign-up verified by emailed 6-digit code: HMAC-hashed, 10-minute life, 5 tries, resend after 30 s. One-step sign-up is closed while verification is on, and stays open when no mail service is configured | commit 0a40cc8; test_otp.py |
| Code sign-in by email, or to a verified phone by SMS or call (Twilio Verify). Never reveals whether an account exists; paced, expiring, locks after 5 wrong tries | commit e16d08d; test_code_login.py |
| Phone add/verify/remove; one number per account; numbers normalised | test_code_login.py:141-236 |
| Profile: PATCH /auth/me accepts display_name and timezone only (no email or password change) | commit 8ca2ee8; test_library.py:503-532 |
| Profile photo (crop to circle, raster only, stored on the server) and custom playlist covers | commit 9211a75; test_profile_media.py |
| `/health` reports tracks, models_loaded, jwt_secret_set and database engine | deployment.md:70,89,191; test_preferences.py:360 |
| Catalogue seeds itself from `backend/data/seed/tracks.csv.gz` when the table is empty. An empty catalogue raises `EmptyCatalogue` → 503 with CORS headers (it used to be a SystemExit bug) | deployment.md:53-81; commit fdb412a; test_seed.py |
| SQLite by default; Postgres when DATABASE_URL is a Postgres URL. SQL is written once and translated at the connection point; connections pooled and revalidated | commit 1e873e7; deployment.md:91-127 |

### E. Scheduler, push and reminders
| Feature | Evidence |
|---|---|
| Local wall clock + IANA zone, never UTC; Kolkata, New York DST and just-after-midnight cases | Doc:412-418; report-notes.md:17-20; test_scheduler.py:35-80 |
| Suppression rules, in order: disabled → quiet hours (may wrap midnight) → already playing → dismissed within 2 h → daily cap of 6. Every decision is logged | Doc:420-432; commit 9c03e4a; app/scheduler.py:31-32; test_scheduler.py:189-257 |
| `/internal/tick` guarded by the `X-Tick-Secret` header (constant-time compare); refuses when no secret is configured | Doc:703; test_api.py:340-366 |
| Each window is handled once even with a tick every minute | commit 9211a75; test_scheduler.py:296 |
| Web Push via VAPID; service worker shows Play / Not now and posts to /feedback/notification; payload carries the cover; dead subscriptions are dropped; one browser subscription belongs to one account | Doc:434-480; commit 25a3d64; test_profile_media.py:104-123 |
| Native Android reminders: exact AlarmManager alarms with the hobby name, playlist cover and "Play now"; survive reboot; work offline or with the server asleep | commits e16d08d, 1b25804, 9211a75; docs/tunemate-2.0/current_architecture.md:8,76 |
| Reminder prompt shown after each sign-in while reminders are off; Profile has a real on/off switch; Profile > Reminders lists real reminders, each with a switch | commits 25a3d64, 4cb73ac; frontend/src/round3.test.jsx:124-144 |
| Keep-alive Cloudflare Worker (`keepalive/`), cron every minute (`keepalive/wrangler.toml:8`), calls /health and /internal/tick | current_architecture.md:14; commits 2e3b463, e16d08d |

### F. Library and player (commit 32ab52a onward)
| Feature | Evidence |
|---|---|
| Catalogue browse: search by title, artist and genre; genre filter; whitelisted sort; paging; playable-only filter; metadata-only rows shown dimmed rather than hidden | commit 32ab52a; test_library.py:75-167 |
| Mood browse via nearest-neighbour query (the catalogue has no mood column); no album section in search (there is no album data) | commit 32ab52a; test_library.py:167 |
| Liked Songs, hand-made playlists (CRUD, add/remove, reorder, same track in several playlists, cover from the first track), recently played | test_library.py:175-390 |
| Hand-made playlists are kept apart from hobby playlists, so regenerating recommendations never touches them | commit 32ab52a; test_library.py:353 |
| Public read-only share links: random token, sharing twice gives the same link, revoke or delete kills it, owner shown by display name only, no write routes on the public router, "save a copy" for signed-in visitors | commit ffc6474; test_library.py:413-495 |
| Player plays `track.audio_url` directly from the CDN, never the authenticated stream endpoint | commit d45b9a8 |
| Keyboard shortcuts (Space, ←/→ seek 5 s, Shift+arrow change track, M mute; inactive in text fields); drag to reorder with pointer events and long-press; sleep timer (15/30/45/60 min or end of track, 4 s fade-out) | commits ffc6474, 0a40cc8 |
| Full-screen player, queue, playback follows a reordered playlist, playing from a Home row queues the whole row | commits 8ca2ee8, 25a3d64, c20b427 |
| Waking screen: client waits for /health ("Waking up the server"); a stale token produces "Your session ended" | commit 1e873e7; deployment.md:129-135 |

### G. Android shell
| Feature | Evidence |
|---|---|
| Capacitor 8 shell loading the live site (`tunemate-web.pages.dev`), with offline.html as the error page. UI changes ship without a new APK | commit c2d7b17; current_architecture.md:5-11,74-77 |
| NativePlayer plugin + PlaybackService (media notification, lock screen, headset); does not decode audio | current_architecture.md:76 |
| Hardware Back plus edge swipe; status-bar and gesture-bar safe areas | commits 2e3b463, 25a3d64, 9ae8722 |
| Earlier TWA path: assetlinks.json served as application/json via `_headers` | commit 4b25b48 |
| Logo (two equaliser bars over a smile) and its launch animation; the vinyl-record logo was tried and withdrawn | commits b343c8c, 1b25804, efeddd6 |
| RECORD_AUDIO permission for Record (needs a new APK) | commit 2883313 |
| One APK file, overwritten in place (`Downloads\TuneMate.apk`) | implementation_plan.md:45; user memory |

### H. TuneMate 2.0 (commits 5239fe5 → 2883313)
| Feature | Evidence |
|---|---|
| Onboarding (3–4 steps): age group (6 bands, no date of birth), country/state/city, languages (22 scheduled + English + instrumental), genres, regional styles, artists, listening times and contexts. Saved per step, resumable, skippable, shown once; edited from Profile > Music preferences | proposed_features.md:21-38; project_explanation.md:60; test_preferences.py |
| Listening events: per-play seconds and outcome (complete/skip/partial/stopped), context, local hour. Batched, idempotent, capped at track length; sendBeacon on page hide | database_changes.md:40-54; implementation_plan.md:33; player/listening.test.js |
| Regional catalogue: 708 reviewed Indian recordings from Wikimedia Commons and the Internet Archive in `backend/data/regional/tracks.json`. Hash-gated loader with a loader version; withdrawals supported; tags only on evidence | DEVLOG.md:44-89; test_regional.py |
| Regional endpoints: `/regional/IN/overview[?region=]`, `/regional/IN/tracks`, `/regional/IN/search`, `/regional/for-you` | DEVLOG.md:72 |
| Regional UI is now inside Browse (by language). It shows only states that have songs, with no counts and no credits section. This reverses the earlier 36-states-with-real-counts and Credits-and-licences design | commit d1b76e2; screens/Regional.test.jsx:57,120; screens/Browse.test.jsx:31-53 |
| Offline downloads: IndexedDB per account; player uses a `blob:` copy; Download all one at a time; Downloads screen (count, size, free space, remove); service worker caches the app shell; with no connection the app opens to Downloads | DEVLOG.md:91-119; commit e109dd3; offline/downloads.test.js |
| Made Just For You (`app/personalise.py`): explainable hybrid score, weights overridable via `RECO_WEIGHTS`; MMR with an artist cap; 30% discovery quota; day-seeded jitter; no artist twice in a row; up to 10 collections; collections under 5 candidates are hidden, not padded; reason = largest score term; "Why this song?"; Not for me / More like this; stored per local day for 14 days | DEVLOG.md:123-144; test_personalise.py |
| Daily playlists (`app/daily.py`): 10 kinds (Weekend Vibes only at weekends); at most half carries over, up to 40% overall; the ones that suit the current time come first, marked "Now" | DEVLOG.md:146-150 |
| Insights (`#/insights`) and monthly recap (`#/insights/YYYY-MM`, only months with ≥5 plays); hand-made SVG charts; listener's timezone | DEVLOG.md:151-156; screens/Insights.test.jsx |
| Home: time-of-day greeting; per-section messages that rotate; discovery sections shown in a new order every 4.5 h (English songs with real art first, regional songs spread through the rest); general mixes keep ≥30% international songs | commit 4767cfe; displayOrder.test.js |
| Real artwork everywhere: mix covers are a 4-cover mosaic; generated music artwork, never letters, when no cover exists | commit d1b76e2; art.test.js |
| In-app notifications from real events (welcome, mixes, daily, reminders, recap, reset): unread bell, mark read / read all, 90-day history | commit 4cb73ac; test_round3.py:50-128 |
| Jump back in: recent songs mixed with the playlists and mixes they were played from, via `/me/recent-items` | test_round3.py:89 |
| Search lives in the top bar and shows Browse while empty; the Explore and Browse tabs were removed | commits d1b76e2, 4cb73ac; round3.test.jsx:63-80 |
| Back never closes the app from an inner screen: popup → full player → previous screen; per-entry page state; one gesture reported twice goes back once | commit 9ae8722; navigation.test.jsx |
| Record (replaced the Search tab): mic capture with waveform, pause/resume, optional countdown, 10-minute limit. On-device cleaning in a worker (50 Hz rumble filter, spectral noise reduction, EQ, compression, silence trim, −14 LUFS with a limiter), Ogg Opus via WebCodecs. Review compares original and cleaned. Recorded Songs playlist. Private chunked storage in the DB with per-file and per-user quotas, signed short-lived links with byte ranges | commit 2883313; test_recordings.py; record/*.test.* |

---

## 2. Test inventory

### Backend (`backend/tests`, pytest; run with the `~/.venvs/tunemate` python)
- **conftest.py**: shared fixtures. Postgres runs need `TUNEMATE_TEST_POSTGRES_URL` and refuse any host but localhost (conftest.py:20-32). **fixtures/sample_tracks.csv**: ingest fixture.
- **test_agreement.py** (16): Cohen's kappa (perfect = 1, chance ≈ 0, punishes a dominant label, undefined for one label, empty input); token-Jaccard span overlap ignoring case; window agreement within tolerance; 70/30 split is stratified by mood, a partition, deterministic per seed, and rare moods reach the holdout.
- **test_api.py** (37):
  - Auth: /health needs no auth; OpenAPI documents every group; register / duplicate / short password / login; same error for an unknown email; protected routes need a token; garbage token rejected.
  - Hobbies: analyze returns hobbies, saves nothing and reports unplaced sentences; empty text rejected; confirm saves and builds playlists, rejects a bad mood or clock format; PATCH, clean 404, DELETE; cross-user isolation.
  - Playlists and tracks: detail carries full tracks; refresh regenerates; search needs q; stream gives a 302, or an explicit error when there is no audio.
  - Feedback: a like drifts the vector; unknown event rejected; notification responses logged.
  - End to end: analyze → confirm → playlist.
  - Tick: refuses no secret or a wrong one, refuses when unconfigured, runs with the right secret. VAPID public key is served.
- **test_audius.py** (5): Audius → playable row (entities decoded, genre mapped, stream URL `?app_name=TuneMate`); tempo measured from BPM, other features borrowed; gated or unstreamable tracks refused; podcasts and odd lengths refused; unknown genre still gets features.
- **test_code_login.py** (12): methods report what is configured; email code sign-in; unknown email gets the same answer and no mail; lockout after wrong codes; codes off without a mail service; phone must be verified first; wrong phone code; one number per account; removing the phone stops phone sign-in; resends are paced; Twilio errors are clear; phone numbers normalised.
- **test_db.py** (4): init creates every table and is idempotent; 7 mood profiles match the doc; feature order is the documented one.
- **test_downloads.py** (4): `download_allowed` by source (jamendo/wikimedia/archive yes; audius/kaggle/None no; no audio means no; per-entry `downloadable` respected); the flag reaches Liked Songs and search; a new loader version re-applies the same file.
- **test_evalset.py** (17): row validation (mood in the 7; span and time expression verbatim in the sentence; HH:MM zero-padded; both window ends; NONE rows empty everywhere else; duplicate ids; day syntax); DAILY expansion; minutes conversion; CSV round trip; missing columns fail loudly; holdout sealed; blank rows treated as work in progress.
- **test_extract.py** (20): gazetteer size, moods, lowercase and unique; self-care excluded; longest phrase wins; determiners not swallowed; main clause beats a subordinate one; unlisted hobby via fallback, labelled as such; gazetteer hit scores 1; "listening to music" rejected; adjective-only modifiers rejected; similarity ranks hobbies above chores; raising the threshold rejects more; one extraction per sentence; span quoted verbatim.
- **test_ingest.py** (7): Kaggle column mapping; missing column is a clear error; bad rows dropped; duplicate (title, artist) collapsed; tempo normalised; `--limit` samples down; rows load into `tracks`.
- **test_jamendo.py** (18): tag → genre alias table (case and spacing insensitive, dedup, lowercase targets); nearest-duration match within the genre, whole-catalogue fallback, missing duration handled; bridged rows never used as sources; empty catalogue fails loudly; row mapping (catalogue genre name, no stream refused, no title or artist refused, album-image cover fallback).
- **test_library.py** (43):
  - Catalogue: browse auth, paging, playable flag, metadata-only rows discoverable, playable-only filter, search, genre filter, sort whitelist, genres list, no album group.
  - Likes: idempotent, date added, heart shown everywhere, unlike, 404, isolation.
  - Playlists: CRUD, reorder, multi-membership, rename, delete cascade, cover from first track, unknown track rejected, isolation, separate from hobby playlists.
  - Recently played: dedup and per listener; all endpoints need a token.
  - Sharing: link reused; opens without an account; reveals nothing private; revoke or delete kills it; owner only; fake token is a 404; public router has no write routes.
  - Profile: created-at date; rename; blank name or bad timezone refused; email immutable; needs a token.
- **test_mood.py** (12): one descriptor per mood; neutral is a fallback only; descriptors describe activities; exact lookup, head-word fallback, case-insensitive; SBERT fallback; scores for every ranked mood; low score → neutral; the floor never overrides a listed hobby; confidence reported; dict shape.
- **test_otp.py** (10): right code creates the account; code stored hashed; wrong codes count down then lock; expired code refused; resend waits then replaces the code; taken email gets no code; one-step sign-up closed while verification is on; a mail failure leaves nothing behind; no mail service means immediate sign-up; code must be 6 digits.
- **test_personalise.py** (20): language match outranks mismatch; skipped tracks sink; Daily Mix keeps an outside-home share; cold start uses answers only; nothing to go on means no mixes, with a reason; every reason is the biggest factor; nothing used or stored when personalisation is off; same day gives the same lists; "Not for me" sticks; reset and clear forget the lists; feedback validated; session required; daily playlists stable and carry over at most half; Weekend Vibes only at weekends; current time of day first; insights match hand counts; recap needs enough listening; insights private; Regional for you off without personalisation; no artist twice in a row; general mixes keep international songs, regional mixes don't force them.
- **test_phase2_pipeline.py** (3): identical sheets agree with nothing to reconcile; a disagreement is written out, reconciled and split; split refuses an invalid gold set.
- **test_pipeline.py** (9): the week-1 demo still works; one hobby per sentence; no-hobby sentences dropped; no time means no window; days survive; clock override survives; each time attaches to its own activity; output shape matches the hobbies table; empty input handled.
- **test_preferences.py** (23): reference lists public and complete; new account has no answers; partial save and resume; finished once; skip-all still completes; null clears one answer; clearing the country clears the state; unknown or oversized answers refused; session needed; artist count limit; plays stored once and summed; seconds capped at track length; impossible or malformed plays dropped; batch size limits; local hour in the listener's timezone; under-18 has nothing recorded; personalisation off stops recording and on resumes; clearing history keeps likes and preferences; isolation; account deletion cascades; shared playlists expose no preferences; /health names the DB engine.
- **test_profile_media.py** (9): avatar persists, can be replaced and removed, raster only, isolated; playlist cover set and cleared; rename doesn't touch covers; push status reported and persists; push can be turned off; one browser subscription per account.
- **test_recommend.py** (31): score bounds and ordering; wrong-size target and empty catalogue rejected; genre exclusions, can be switched off, fallback when everything is excluded; artist cap of 3, configurable; short catalogue returns fewer tracks rather than repeating; seeded shuffle; mood resolution and unknown mood; intra-list diversity; payload shape; feedback drift (like, full play, early skip at −0.5, late or no-position skip ignored, clamped, unknown event rejected).
- **test_recordings.py** (7): save, list and play after re-login, newest first, `recorded_at` in UTC, `used_bytes`; signed link with no auth header, Range 206/416 across chunks; private (404 for others; forged, wrong-version or expired link → 403); not-audio 422, wrong MIME 415, too large 413 `FILE_TOO_LARGE`, too long, blank title; quota 413 `STORAGE_FULL`; rename, preferred version (409 if missing), delete removes chunks; unfinished saves cleared; Postgres translation of the new SQL.
- **test_regional.py** (17): only valid entries applied (HTTPS audio, known source, tags); tags and licence stored; hash-gated re-apply; overview lists every state with real counts, or one state's own songs; unknown country 404; session needed; filters combine; paging and totals; unknown filters refused; credit and tags on every track, following into likes and shared playlists; search finds states and songs; for-you uses only the listener's answers, is empty without answers, drops empty sections; withdrawn recordings disappear.
- **test_round3.py** (6): notifications come from real events, once each (welcome, mixes, daily; link `#/mix/reco:`); mark read and read all; reset writes a notification; private; Jump back in order and a deleted playlist dropped; Audius downloadable only per the artist's rights file, with `download_reason` "The artist hasn't allowed downloads of this song"; bell count matches from the start.
- **test_scheduler.py** (28): window-in-tick maths, including just after midnight; Kolkata +5:30; New York DST; unknown timezone falls back to UTC; day matching; quiet hours wrapping and same-day; payload fields; hobby with no playlist still notifies; tick finds due windows and is quiet otherwise; every decision logged; each suppression (disabled, playing, quiet, dismissed 30 min ago yes / 5 h ago no, 7th notification capped); check order (disabled first); no subscription is recorded, not a crash; no window means never due; handled once with a per-minute tick.
- **test_seed.py** (8): seed file committed; header matches `insert_tracks`; rows typed and playable; seeding fills an empty table and is idempotent; missing seed logged, not raised; `EmptyCatalogue` catchable as `Exception`; confirm on an empty catalogue gives 503 with CORS headers.
- **test_temporal.py** (19): 6 every evening → 18:00; 6 in the morning stays morning; clock overrides phrase; "before 7" runs up to it; durations are not clock times; decimal times ("6.30"); phrase windows, longest wins, may cross midnight; no time → nothing; named, plural, weekend and weekday days; no day → DAILY; a day with no time → no window; nearest time wins; safe fallback; expression quoted verbatim; dict shape.

### Frontend (`frontend/src`, Vitest + Testing Library + jsdom)
- **art.test.js**: generated artwork is musical (never letters), stable per song, added only where there is no cover; mix covers are a 4-cover mosaic or a single cover, follow the displayed order, and use drawn art only when no song has real art.
- **components/DownloadButton.test.jsx**: hidden when the server disallows; progress then remove; failure with retry; a list counts what can't be downloaded and ends as Downloaded; hidden when nothing in the list is downloadable.
- **displayOrder.test.js**: greeting by local time; section messages short, unique and steady within a window, changing through the day; display shuffle keeps every song once, doesn't mutate, is stable per 4.5 h window, puts 4 English songs with covers first, spreads regional songs, doesn't force English, avoids identical openers across sections; listener-ordered sections never shuffle.
- **navigation.test.jsx**: Back through screen stacks; one gesture reported twice goes back once; deep link → Back → Home → "nowhere to go"; no duplicate entries; the full player is a history entry; Back closes a popup first; page state kept per entry; edge swipe rules (left edge, length, not on sliders or scrollable rows, works on a row at its start).
- **offline/downloads.test.js**: save, list and play; refuse disallowed tracks or no session; refuse non-audio; keep the song when the cover fails; keep generated art; no half files; cancel; per-account isolation that survives restart; sign-out empties the list; Download all sequential with skips; newest first; remove one or all; change events; size formatting.
- **player/listening.test.js**: counts only playing time; ignores seeks; skip / partial / complete / stopped outcomes; nothing for a never-played track; repeat-one counts each loop; records context and start time; upload strips the owner field; retries a failed batch unchanged; one batch at a time; never mixes accounts' sessions; no recording when signed out or with personalisation off (queue dropped); `contextKey` and `tokenOwner` helpers.
- **record/dsp.test.js**: FFT round trip; BS.1770 loudness (−20 dBFS tone ≈ −20 LUFS; silence = −∞); noise reduction lowers noise and spares bass, voice and highs, barely touches clean audio; full clean-up trims silence with some air, reaches streaming loudness without clipping, keeps tonal balance within the EQ limit, reports what it did, refuses empty recordings; limiter never lets a peak through; identical stereo folded to mono; waveform outline normalised to 0–1.
- **record/record.test.jsx**: mic asked only on Record, refusal explained; record, pause, resume, stop → review of both versions; save both with progress; save failure keeps the take; near-full storage saves only the played version; pauses in the background; mic loss keeps audio; Back stops and keeps; "nothing heard"; recovers an unsaved take after the app closes; confirm before delete; Recorded Songs empty state, plays via the normal player, rename / switch version / delete with confirmation; a recording-as-track plays its signed link and can't be liked or downloaded; Ogg Opus page writer (headers, CRC, length).
- **round3.test.jsx**: Back with a popup open stays on the screen, and a non-dismissable popup never leaves the app; Search shows Browse when empty, results with playlists and genres once typed; Notifications list, mark read on open, navigate, empty state; disallowed downloads explain why (or show nothing in a list row); Profile > Reminders lists real reminders with switches, or an empty state.
- **screens/Browse.test.jsx**: Browse > Regional by language with real songs, switch language, play, open the full list, hidden when there is no regional music; Record replaces Search in nav; Library marked while Recorded Songs is open.
- **screens/Insights.test.jsx**: human-readable time format; real numbers since counting began; period switch; recap link; empty state; under-18 explanation; recap story; no recap for a thin month.
- **screens/Mix.test.jsx**: every song shows its reason; "Why this song?" with factor shares; Not for me removes the song and tells the server; plain message when today's mix is absent; Play all uses the mix name as context.
- **screens/Onboarding.test.jsx**: step one saves and advances; multi-language search keeps order; resumes at the saved step; finish marks complete with an all-set screen; "Skip for now" invents nothing; step Skip saves nothing; under-18 notice; name change saved; server error shown and stays put; editing from Profile saves only that section and never re-marks progress.
- **screens/Regional.test.jsx**: only states with songs, most music first, no counts; tile opens the state; a language is its own screen; language filter; search matches state names; Play all through the player; no credits section or source links; state page shows only its songs and only the filters that find songs; an empty state redirects to India; Back to India.

---

## 3. What TuneMate is

- **Concept.** "A hobby-aware music recommendation and reminder system using NLP" (README.md:3). It recommends from what the user is about to do, not from listening history, which addresses cold start and missing context (Doc:11-22). The academic contribution is three NLP tasks: hobby NER, temporal normalisation, and SBERT hobby-to-mood mapping (Doc:36-44). The review screen is the core design choice: the user sees and corrects the extraction, and each correction is labelled data (Doc:735-745).
- **Delivery.** Playlists per hobby, timed reminders (web push plus native alarms), and a full streaming-style app around them: library, sharing, offline, insights, personal mixes, regional Indian music and recording (project_explanation.md:5-13).
- **Recommendations.** Two engines.
  - Hobby playlists: 6-D content-based nearest neighbour with feedback drift (Doc §5).
  - 2.0 personal mixes and daily playlists: explainable hybrid with MMR, a discovery quota and reasons that are true by construction (proposed_features.md §4; DEVLOG.md:123-150).
  - Collaborative filtering and "trending" are explicitly not built: too few users and no trend data (proposed_features.md:143-146).
- **Regional music.** India-first: ISO 3166-2:IN codes, 36 states and UTs, and the 22 scheduled languages. A language never implies a state, and tags come only from evidence. Coverage is uneven and shown as it is (proposed_features.md:32-35,56; DEVLOG.md:64-68). The design is keyed by country so other countries are new data, not new code (proposed_features.md:52).

### Legitimate sources and licensing constraints
- **Spotify API: not used.** Audio features are restricted for new apps and it only gives 30 s previews (Doc:507-509).
- **Kaggle/HF Spotify Tracks dataset (BSD): features only, no audio.** It feeds the recommender. Jamendo and Audius tracks borrow feature vectors from the nearest Kaggle track by genre and duration (README.md:147-160; Doc:511-513; evaluation-report.md:115).
- **Jamendo (Creative Commons): stream and download.** Every CC licence allows a private non-commercial copy. Its per-track `audiodownload_allowed` flag should be honoured once filtered queries work. Open fault F1: filtered Jamendo queries return 0 (DEVLOG.md:96, :177).
- **Audius (independent artists): stream.** Downloads changed over time:
  - Commit e109dd3 and DEVLOG.md:98 say "never", because artists keep their rights.
  - Commit 4cb73ac and test_round3.py:105-122 changed this: a download is allowed only when the artist allows it, via a rights file loaded by `regional.load_audius_rights`.
  - Without that per-track allowance, `download_allowed("audius", True)` is still False (test_downloads.py:30).
  - Re-uploads of commercial film songs on Audius must never be ingested. There are auto-reject rules for label names, "full song", "lyrical", "ringtone", AI and similar (project_explanation.md:31; proposed_features.md:57-61).
- **Wikimedia Commons and Internet Archive: the reviewed regional catalogue.** Every track needs HTTPS audio, a licence, a credit and a source page. Rejected: no proof of pre-1926 public domain, pending licence review, composer-not-performer credit, AI-generated (DEVLOG.md:53-63). Many items are NC or ND, so **TuneMate must stay non-commercial** (DEVLOG.md:87). One recording can be marked `downloadable: false`.
- **Downloads are decided by the server** (`TrackOut.downloadable`, plus `download_reason`); the client refuses anything else (DEVLOG.md:99).
- **Not shown in the UI any more.** Credits and source links were removed from Regional and the full player in d1b76e2; the credit is kept in the desktop Now Playing panel. Backend tracks still carry credit and tags (test_regional.py:206-228). Whether hiding attribution fits CC BY terms is unclear: no doc discusses it.
- **Removed from the catalogue, but there is no takedown process.** A withdrawn recording disappears everywhere (test_regional.py:271).

### Privacy commitments
- **Under-18s are covered by India's DPDP Act 2023.**
  - No date of birth is collected, only an age band.
  - Under-18 accounts get no behavioural tracking and no personalisation, and nothing is recorded, including recently played.
  - The UI explains this.
  - Evidence: proposed_features.md:27,36-38; DEVLOG.md:19; test_preferences.py:265; Insights.test.jsx:78.
- **Turning personalisation off:**
  - stops recording, and the client drops its queue;
  - the only mix shown is "New on TuneMate";
  - Regional for you returns nothing.
  - Evidence: DEVLOG.md:142-144; listening.test.js:158; test_personalise.py:148,306.
- **Clear listening history** deletes events, recently played, recommendation runs and daily playlists. Likes and preferences are kept. **Reset recommendations** deletes runs, recommendation feedback and daily playlists. **Account deletion** cascades through every table. Evidence: database_changes.md:115-121; test_preferences.py:292,336.
- **Profile details** can be removed (project_explanation.md:64).
- **Isolation:** every user query is scoped by the JWT user id, with isolation tests per table (current_architecture.md:66; database_changes.md:9-12).
- **Shared playlists** show only the name, tracks, cover and the owner's display name. They never show email, id, likes, age, location or preferences (commit ffc6474; proposed_features.md:141; test_preferences.py:347).
- **Auth answers** never reveal whether an account exists (test_api.py:108; test_code_login.py:101; test_otp.py:126).
- **Recordings** are private, served by signed short-lived links, and nothing uploads before Save (commit 2883313).
- **Evaluation data:** raw replies (`responses.txt`) stay local, no names in the annotation sheets, and the study consent form records no audio or location (README.md:207; annotation-guidelines.md:28-29; user-study.md:43-45).
- **Secrets:** `.env` is gitignored; the signing key lives outside the repo (deployment.md:15-17; commit c2d7b17).

---

## 4. Constraints a rebuild must keep

**Deployment**
- **Backend:** FastAPI on Render free tier (`tunemate-oeko.onrender.com`), built from the Dockerfile in `backend/`. spaCy and SBERT are baked into the image. Python 3.11 because of spaCy 3.7. Memory is about 512 MB, so models load once. Evidence: project_explanation.md:18; deployment.md:39-51; README.md:46.
- **Database:** Neon Postgres via `DATABASE_URL` (with sslmode=require). SQLite stays the default locally and in tests. The Render disk is wiped on redeploy and on wake. The full suite must pass on both engines. Evidence: deployment.md:91-127; DEVLOG.md:17,160.
- **Schema:** only additive `CREATE TABLE IF NOT EXISTS` changes. New per-track data goes in side tables, because `ALTER TABLE` doesn't reach deployed databases (database_changes.md:3-13).
- **Client:**
  - React 18 + Vite static build on Cloudflare Pages (`tunemate-web.pages.dev`), built with `VITE_API_BASE`.
  - Must be HTTPS for the service worker. The origin must be in `ALLOWED_ORIGINS`.
  - Hash routing, so there are no SPA rewrites.
  - `public/_headers` serves assetlinks.
  - Minimal runtime dependencies: react, react-dom, lucide-react, @fontsource/fredoka; no state library, no map or chart library.
  - Evidence: deployment.md:137-149; project_explanation.md:20; commit 32ab52a; proposed_features.md:44,102.
- **Keep-alive and tick:** Cloudflare Worker cron (`keepalive/wrangler.toml:8`, every minute) calls /health and `POST /api/v1/internal/tick` with `X-Tick-Secret`.
- **Android:** Capacitor shell loading the live site, so most changes ship without an APK. Native plugins: NativePlayer, Reminders, RECORD_AUDIO. One overwritten `Downloads\TuneMate.apk`.
- **Environment variables (names only):** DATABASE_URL, JWT_SECRET (must be set or every cold start logs users out), JWT_EXPIRY_HOURS, BREVO_API_KEY, MAIL_FROM, SMTP_USER/SMTP_PASSWORD, TWILIO_ACCOUNT_SID/AUTH_TOKEN/VERIFY_SID, VAPID_PRIVATE_KEY/PUBLIC_KEY/CONTACT, JAMENDO_CLIENT_ID, INTERNAL_TICK_SECRET, ALLOWED_ORIGINS, RECO_WEIGHTS, TUNEMATE_UNSEAL_HOLDOUT, TUNEMATE_TEST_POSTGRES_URL. Evidence: deployment.md:19-37; DEVLOG.md:128.

**API contracts (base `/api/v1`, Bearer JWT except the auth, shared and health routes)**
- **auth:** `register/start|verify|resend`, `register`, `methods`, `code/start|verify`, `login`, `me` GET/PATCH, `me/avatar` PUT/DELETE, `me/phone/start|verify`, `me/phone` DELETE, `push-subscription` (null turns push off).
- **hobbies:** `analyze` (no persistence; returns `hobbies[]` with activity, mood, confidence, days, start_time, end_time, source_sentence, plus `unresolved` and `processing_ms`), `confirm`, list, PATCH/DELETE `{id}`.
- **playlists:** list, `{id}`, `{id}/refresh`.
- **tracks:** `tracks/{id}/stream` (302 to source); `search?q=`.
- **catalogue:** `tracks` (q, genre, sort, playable_only, limit, offset), `genres`, `mood/{mood}`, `search/all`.
- **library:** likes, playlists CRUD, `{id}/tracks`, `{id}/order`, `{id}/share`; `recent`. **Shared:** `shared/{token}` (read only).
- **feedback:** `feedback/track`, `feedback/notification`.
- **internal:** `push/vapid-public-key`, `internal/tick`.
- **2.0:**
  - `/reference`, `/me/preferences` GET/PATCH, `/me/listening-events`, `/me/listening-history` (DELETE clears).
  - `/me/recommendations` GET/DELETE (DELETE resets).
  - `/me/daily`; insights and recap routes (exact paths unclear from docs).
  - `/me/notifications`, `/{id}/read`, `/read-all`, `/unread`; `/me/recent-items`.
  - `/me/recordings` (+ `/files/{version}` PUT, PATCH, DELETE, signed GET with Range).
  - `/regional/IN/overview|tracks|search`, `/regional/for-you`.
- **Track payloads** carry `downloadable`, `download_reason`, tags, credit and licence.
- **Errors:** one shape, `{"error":{"code","message","status"}}`, with codes such as FILE_TOO_LARGE, STORAGE_FULL and HOBBY_NOT_FOUND. Every error must keep its CORS headers; the empty catalogue answers 503.
- Evidence: Doc:633-711; current_architecture.md:50-66; DEVLOG.md:26-27,72; test files above.

**Data and NLP invariants**
- Feature order and tempo/250 normalisation; the 7 mood vectors; α = 0.05 and the −0.5 early-skip rule.
- Scheduler: 2 h dismissal cooldown and daily cap of 6 (`app/scheduler.py:31-32`), suppression order disabled-first, wall clock + IANA zone.
- The temporal WINDOWS table must stay in sync with the annotation guidelines.
- The held-out seal must stay intact.
- The committed seed `backend/data/seed/tracks.csv.gz` and `backend/data/regional/tracks.json` must ship with the code.

**Source rules**
- No Spotify streaming.
- No commercial re-uploads; regional additions only from reviewed, evidence-tagged, HTTPS, licensed sources.
- Non-commercial use only, because of NC/ND items.
- Downloads only where the source allows: Jamendo yes; regional yes unless flagged; Audius only with the artist's permission; Kaggle never.
- No invented metadata: a language never implies a state, collections without enough data are hidden, no "trending" claims.

**Where documents disagree (the newer source wins)**
- Dismissal cooldown: the presentation script says 1 h (presentation-script.md:61); the code and tests use 2 h.
- Tick cadence: the docs say every 5 min; the Worker now runs every minute, and duplicate sends are prevented by test_scheduler.py:296.
- Regional screen: DEVLOG and proposed_features describe 36 states with counts and a credits section; the current tests require only states with songs, no counts and no credits (Regional.test.jsx:57,120).
- Audius downloads: "never" (DEVLOG, e109dd3) became "only when the artist allows" (4cb73ac).
- Onboarding: proposed as 4 steps, implemented as 3 (project_explanation.md:60).
- Interactive India map (datameet): approved as D2 but never built; a state grid was used instead (DEVLOG.md:44-47).
- Older docs say there are no frontend tests; that is out of date, since Vitest exists from Phase 1 (project_explanation.md:86 vs :67).
