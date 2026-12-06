# TuneMate 8.0 (native Android): Testing Report

Date: 2026-12-06. Build tested: `com.tunemate.app`, versionCode 8, versionName 8.0.

## Read this first: what was and was not tested

- **No physical device was used.** Every device-level result below comes from the Android emulator: AVD Pixel_7, API 37, 1080×2400, x86_64, on Windows 11. Real phones may behave differently. This applies especially to timing, OEM battery savers, Bluetooth and the microphone.
- **Signed-in emulator tests ran against a local copy of the backend.** The local backend was the unchanged FastAPI code running on a scratch copy of `backend/tunemate.db` (6,972 tracks), with a local test account. No account was created on the production server and the production database was not touched. Audio came from the real catalogue sources (Jamendo, Audius, Internet Archive, Wikimedia), which were reachable over the internet.
- **The final release APK** (`Downloads\TuneMate.apk`) was installed on the emulator and launched against the production server. Tested: start, the sign-in screen, Back. **Signing in to production with the release APK was not tested**, because that needs a real account.
- "PASS" below means the case was executed and the result observed, with evidence saved. Cases that were not executed are marked NOT RUN.

## 1. Automated tests

| Suite | Command | Result |
|---|---|---|
| Android JVM unit tests (26 classes) | `./gradlew.bat --no-daemon testDebugUnitTest` | **233 tests, 0 failures, 0 errors, 0 skipped** (final clean build) |
| Android lint | `./gradlew.bat --no-daemon lintDebug` | 0 errors; about 56 warnings, mostly newer library versions and KTX suggestions |
| Release build (R8, signed) | `copyApkToDownloads` → `assembleRelease` | BUILD SUCCESSFUL; 3.7 MB APK |
| Benchmark build (R8, local backend) | `assembleBenchmark` | BUILD SUCCESSFUL (used for performance numbers) |
| Backend (pytest) | not re-run | The backend was not changed in this rebuild. Last recorded run: 425 tests (see FEATURE_INVENTORY §8.1) |
| Web frontend (Vitest) | not re-run | The web app was not changed. Last recorded run: 144 tests |

The unit tests cover:
- the back policy: overlay first, then pop, then the exit hint, then exit within 2 s;
- navigator stacks: tabs, no duplicate entries, cold-start stacks, links while a gate is shown, save and restore, warm "Play now" pushing on top;
- deep-link and web-hash-link parsing, and launch-token trust;
- API client error, retry and wake handling;
- server wake timing;
- reminder maths: DST, time zones, quiet hours, missed reminders;
- the listening tracker and listen queue;
- the download store, including covers and cancel;
- the error-skip policy;
- the DSP port of `dsp.js`;
- generated artwork that matches `art.js`;
- API coverage: all 77 routes have a typed function;
- a check that the source has exactly one back handler and no window dialogs.

## 2. Emulator test rounds

There were 3 rounds. Each round tested, then a fix pass followed.

1. **Round 1:** full suites covering navigation, playback and notifications, every screen, and performance, plus two read-only code reviews. The reviews were correctness, and security/UX/accessibility.
2. **Round 2:** retest of every failed case, plus regression. It found 1 crash (N1) and some smaller issues, which were then fixed.
3. **Round 3:** a focused final retest of the fixes, plus a one-pass core regression. The final two cosmetic fixes were checked afterwards.

Evidence (screenshots, UI dumps, screen recordings, logcat, command output) was saved in the session scratchpad under `emu-evidence/{setup,nav,playback,screens,perf,retest,r1,final,final2}`. That folder is temporary and is not part of the repository.

### 2.1 Navigation and back

Each case ran in both gesture navigation and 3-button navigation.

| Case | Result |
|---|---|
| Back from the Search, Record, For You and Library tab roots goes to Home | PASS (G and B, rounds 1–3) |
| Back on Home shows "Press back again to exit"; a second Back within 2 s backgrounds the app, and the process stays alive | PASS (G and B). On the release APK: 3/3 |
| A Back after more than 2 s shows the hint again | PASS |
| Deep stack: a sheet closes first, then screens pop one at a time; an inner screen never closes the app | PASS |
| Full player open: Back collapses it first. Queue over the player: Back closes only the queue. A dialog: Back cancels it | PASS |
| "New playlist" dialog with text typed (gesture): Back 1 hides the keyboard, Back 2 closes only the dialog | PASS 3/3 in the final round. Round 2 saw an intermittent double pop; it could not be reproduced after the predictive-back rework |
| Predictive back gesture: in-app preview (the screen scales, the player follows); cancel restores, commit takes exactly one step; Home shows no fake pop | PASS (screen and full player) |
| Tapping the current tab again scrolls to the top and never adds an entry | PASS (all 5 tabs, including Record after a fix) |
| Cold start (force-stop, then launch) always opens Home | PASS |
| Warm resume (Home button, then launcher or Recents) keeps the exact screen and scroll | PASS |
| Process death while in the background restores the stack and the scroll position | PASS, after a fix: restoring list scroll position |
| Deep links (`tunemate://shared/…`, hobby, notifications, `https://tunemate-web.pages.dev/#/…`), cold and warm, without duplicate screens | PASS |
| After a cold start from a deep link: Back 1 goes to Home, Back 2 shows the hint, Back 3 exits | PASS for Back 1 and Back 2 in every run. Back 3 left the app in some runs only (about 4–5 of 7 per round). Screen recordings showed the emulator delivered that gesture late (after the 2 s window) or not at all. No app defect was found. Recheck on a real phone |

### 2.2 Playback, background and notifications

| Case | Result |
|---|---|
| Play from a hobby playlist, a mix or search: audio plays, the media session is PLAYING and the position advances | PASS |
| Mini player opens the full player (shared artwork); play/pause, next, previous, seek, shuffle, repeat, like, queue drag-reorder and remove, sleep timer | PASS |
| Full player artwork modes Turntable, Disc and Square | PASS (screenshots of each) |
| Home button: playback continues for 30–60 s | PASS (position 7.6 s → 37.7 s) |
| Media notification: pause, play and next work | PASS |
| Lock screen: playback continues for 20 s with the screen off; lock-screen controls are present | PASS (position 61.9 s → 82.0 s) |
| Tapping the media notification opens the full player over the existing stack | PASS |
| Offline: play a downloaded song with airplane mode on; the offline banner shows; non-downloaded songs are skipped with a message | PASS |
| Hobby reminder set through the UI, app in the background: the notification arrives on time with a cover; "Play now" opens the playlist and plays | PASS |
| Reminder with the app open on another screen: "Play now" pushes the playlist on top, and Back returns to the previous screen | PASS (new behaviour in this round) |
| Reminder after the process was killed (`kill -9`, not force-stop): the notification arrives; "Play now" cold-starts, opens the playlist and plays | PASS |
| Reminder after a **force-stop** | FAIL, platform limit. Android cancels a force-stopped app's alarms. On the next launch the app re-arms its alarms and shows a "missed reminder" card for reminders due in the last 60 minutes. The card is covered by unit tests only, not by an emulator run |
| Reboot: alarms re-armed without opening the app | PASS (BootReceiver, about 20–30 s after boot) |
| The reminder notification clears after "Play now" | Fixed after the final round. **Build and code only; not re-run on the emulator** |
| A song that fails to play is skipped, and a queue where nothing plays never loops forever | Unit tests PASS; the offline case PASS on the emulator |

### 2.3 Screens

Every screen was opened with real data and screenshotted:
- Auth, including sign-out and sign-in again, and a second account
- Onboarding (4 steps)
- Home, Search with browse grid and results, Genre, Mood, Artist, Regional, For You
- the hobby flow: input → analyse → review → confirm → playlist
- Mix, Library, Liked, Downloads
- user playlist: create, add songs, rename, reorder, remove, share link
- Shared playlist, signed out and signed in
- Recently played, Insights, Recap, Notifications
- Record: microphone permission through the system prompt, record, review, clean, upload
- Recorded Songs, Profile, Settings: every toggle

Result: **no app crashes**. Defects found in rounds 1 and 2 were fixed, including:
- a session left wrong after signing in to a second account;
- the offline banner covering content;
- a stray pull-to-refresh spinner when offline;
- equaliser bars still animating after an error;
- signed-out shared playback that could not be paused;
- the Settings switch accessibility label.

The header Play button now shows Pause while that collection is playing (checked on Downloads after the final round).

Also checked:
- Font scale 1.3 on 3 screens: usable, with minor wrapping.
- System dark mode: the app keeps its light design as intended, and the player stays dark.

**Recording on the emulator uses a virtual microphone**, so the audio quality of the cleaning pipeline was not judged by ear.

### 2.4 Performance (emulator)

| Measure | Result |
|---|---|
| Cold start to Home, benchmark build (R8 + baseline profile, signed in) | Median **853 ms** (815–974) in the fix round; 1.65–1.74 s in the final round, when the emulator was under heavier load |
| Cold start, release APK against production (to the sign-in screen) | 2.6 s (first launch after install, before the profile was applied) |
| Cold start, debug build | 3.8–4.3 s; debug Compose is unoptimised. Not representative |
| Hot start, release | 0.5–0.9 s |
| Scrolling jank | Measured only on the **debug** build, where the 99th percentile was poor (Home 750 ms, Search 900 ms, Library 200 ms). After the round-2 changes the emulator was too loaded for a valid comparison. **Jank on the release build was not measured reliably**; check on a real phone |
| Monkey (3,000 events ×2 seeds) | No crash and no ANR in the app (round 1) |
| Crash scan | 0 TuneMate fatal errors across the final round: 10 debug and 5 benchmark start/stop cycles with requests in flight. One fatal crash (N1, a response closed on the main thread during cancellation) was seen in round 2 and fixed |

## 3. Known gaps and limitations found by testing

1. No physical device. Not tested at all:
   - Bluetooth or wired headset controls and the "becoming noisy" pause;
   - phone-call audio focus;
   - real Doze and OEM battery savers (Xiaomi, Samsung, Oppo);
   - real microphone quality;
   - real-world cold start and scrolling on a mid-range phone.
2. A force-stop cancels reminder alarms (Android rule). The missed-reminder card is only covered by unit tests.
3. Android has no server push (FCM is not used). Server-side notifications reach Android through a WorkManager check about every 15 minutes, plus the in-app bell. Web push still works on the website.
4. Signing in to the production server with the 8.0 APK was not exercised. The same API code paths were tested against the local backend.
5. Installing 8.0 **over the old version 7** was not run on a device. The APK was checked to have the same package (`com.tunemate.app`), a higher versionCode (8 > 7) and the **same signing certificate** (SHA-256 `5bb7b35f…6a95`) as the old `TuneMate.apk`, so Android will accept it as an update. After the update the user has to sign in once.
6. Old WebView data (offline downloads, unsent recording drafts) is not migrated.
7. Two fixes made after the final round are verified by build only, not on the emulator: the reminder notification clearing after "Play now", and the header Pause on Hobby, Mix, Liked and User playlist. The header Pause was checked on Downloads.
