# TuneMate — Full Project Documentation

### A Hobby-Aware Music Recommendation and Reminder System Using Natural Language Processing

*As of 4 October 2026*

---

## 1. Project overview

TuneMate recommends music from what the user is **doing**, not from what they have played before. The user describes their hobbies and routine in one paragraph of plain English. An NLP pipeline turns that paragraph into activity entities, normalised time windows, and mood profiles, then builds a playlist per hobby and notifies the user when that hobby's time arrives.

### Problem statement

Spotify, YouTube Music and Apple Music recommend through collaborative filtering and listening history. These systems answer "what is similar to what you played" but not "what suits what you are about to do". A user who jogs at 6 AM and studies at 10 PM gets the same ranked feed at both hours.

Two gaps follow from this:

1. **Cold start.** A new user with no history gets generic popularity-based results.
2. **No context.** The platform has no model of the user's day, so it cannot act first.

TuneMate closes both by asking the user to describe their life once, in their own words, and reading that description with NLP.

### Objectives

1. Extract hobby/activity entities from free-text user input using named entity recognition.
2. Extract and normalise temporal expressions ("early morning", "after dinner", "Sunday evenings") into machine-readable time windows.
3. Map each extracted hobby to a mood profile and a target audio-feature vector using sentence embeddings and semantic similarity.
4. Rank and retrieve songs matching each hobby profile, producing one playlist per hobby.
5. Trigger a push notification when the real-world clock enters a hobby's time window.
6. Capture accept/skip feedback and re-weight the hobby profile over time.
7. Deploy the system as a working, publicly reachable application that installs to a phone.

### Why this is an NLP project

The music player is the delivery vehicle. The academic contribution sits in three NLP tasks:

| Task | NLP technique | Output |
| --- | --- | --- |
| Hobby identification | Custom NER (spaCy `EntityRuler` + dependency rules) | `ACTIVITY` spans |
| Time understanding | Temporal expression recognition + normalisation rules | ISO time windows |
| Hobby-to-mood inference | Sentence embeddings (SBERT) + cosine similarity | Mood label + confidence |

The third task is the interesting one. The system has never seen "pottery" in its mood table, but SBERT places it near "painting" and "sculpting" in embedding space, so it inherits a calm, low-tempo profile without anyone hard-coding it.

---

## 2. Scope and deliverables

Version 1 is a working deployed app with one user flow end to end: type hobbies → get playlists → receive a timed notification → play music → give feedback. Everything that does not serve that loop is deferred.

### In scope for v1

| Feature | Detail |
| --- | --- |
| Account | Email + password signup, JWT session |
| Hobby input | Free-text paragraph, re-editable later |
| NLP extraction | Activity NER, temporal normalisation, mood mapping |
| Review screen | User sees and corrects what was extracted |
| Playlist generation | One auto-generated playlist per detected hobby |
| Music playback | Stream, pause, skip, queue, seek |
| Scheduled notification | Push at the start of each hobby window |
| Feedback capture | Accept/skip on notification; like/dislike on track |
| Profile re-weighting | Audio-feature centroid shifts toward liked tracks |
| Deployment | Public backend URL and an installable PWA |

### Out of scope for v1

- Social features (following, sharing, collaborative playlists)
- Offline download and caching
- Lyrics display or lyric-based analysis
- Voice input for hobby entry
- Multi-language hobby input (English only)
- Payment, subscription, or ads
- Native desktop client

Name these explicitly in the report. An examiner reads a clear scope boundary as planning, not as missing work.

### Build it in three tiers, not one

The single biggest risk in a project this size is having nothing that runs until week 14. Build in tiers, each one demonstrable on its own. If the semester runs short, you submit T2 and lose marks for polish, not for having nothing.

| Tier | What works | Weeks | If you stop here |
| --- | --- | --- | --- |
| T1 | Text in → hobbies, times and moods printed to a terminal | 1–7 | Not submittable, but proves the NLP works |
| T2 | Web app: type hobbies, see playlists, play audio, browser notification fires on time | 7–16 | Submittable. Covers every stated objective |
| T3 | Feedback loop, profile drift, user study, evaluation chapter | 15–18 | Full marks |

Everything beyond T3 — native mobile app, offline mode, search, social — is explicitly out.

### The week-1 slice

Write this file first. It is about 40 lines, it runs on a laptop, and it is the entire NLP contribution in miniature. Once it prints correct output for ten sentences, you know the project is viable.

```python
# slice.py
# pip install spacy sentence-transformers numpy
# python -m spacy download en_core_web_sm

import spacy
from sentence_transformers import SentenceTransformer, util

nlp = spacy.load("en_core_web_sm")
sbert = SentenceTransformer("all-MiniLM-L6-v2")

HOBBIES = ["jogging", "running", "gym", "workout", "studying", "study",
           "coding", "painting", "reading", "cooking", "yoga", "gaming"]

# longest phrases first: "morning" also matches inside "early in the morning"
WINDOWS = {
    "early in the morning": ("05:30", "08:00"),
    "early morning":        ("05:30", "08:00"),
    "before sleeping":      ("22:00", "23:30"),
    "after dinner":         ("20:00", "22:00"),
    "morning":              ("07:00", "11:00"),
    "afternoon":            ("13:00", "17:00"),
    "evening":              ("17:00", "20:00"),
    "night":                ("21:00", "23:30"),
}

MOODS = {
    "energetic": "high energy physical activity like running, gym or sport",
    "focus":     "quiet concentrated mental work like studying or coding",
    "calm":      "relaxed restful activity like reading or meditation",
    "creative":  "unhurried creative work like painting or writing",
    "uplifting": "cheerful everyday activity like cooking or cleaning",
}
MOOD_EMB = {m: sbert.encode(d) for m, d in MOODS.items()}


def analyze(text):
    results = []
    for sent in nlp(text).sents:
        s = sent.text.lower()
        activity = next((h for h in HOBBIES if h in s), None)
        if activity is None:
            continue
        start, end = next(((a, b) for p, (a, b) in WINDOWS.items() if p in s),
                          (None, None))
        emb = sbert.encode(activity)
        mood = max(MOOD_EMB, key=lambda m: util.cos_sim(emb, MOOD_EMB[m]).item())
        results.append({"activity": activity, "mood": mood,
                        "start": start, "end": end, "sentence": sent.text.strip()})
    return results


if __name__ == "__main__":
    demo = ("I go jogging early in the morning. "
            "I study at night. "
            "I love painting in the afternoon.")
    for hobby in analyze(demo):
        print(hobby)
```

Expected output:

```
{'activity': 'jogging', 'mood': 'energetic', 'start': '05:30', 'end': '08:00', ...}
{'activity': 'study',   'mood': 'focus',     'start': '21:00', 'end': '23:30', ...}
{'activity': 'painting','mood': 'creative',  'start': '13:00', 'end': '17:00', ...}
```

Everything else in this document is scaffolding around those forty lines. Section 4 describes how each piece grows: the keyword list becomes a spaCy `EntityRuler` plus a dependency fallback, the `WINDOWS` dict gains explicit clock-time handling, and the mood match gains a confidence threshold.

If `analyze` returns the wrong mood for a hobby, change the descriptor sentence in `MOODS` before changing anything else. The descriptor wording moves accuracy more than any other single knob.

### Deliverables

- [ ] Source code repository with README and setup instructions
- [ ] Configured NLP pipeline with a saved model artifact
- [ ] Annotated dataset of hobby sentences used for evaluation
- [ ] Deployed backend API with public base URL
- [ ] Installable PWA at a public URL
- [ ] Evaluation report: NER F1, recommendation Precision@K, notification acceptance rate
- [ ] Project report and presentation deck
- [ ] Demo video, 3–5 minutes, covering the full loop

---

## 3. System architecture

Five layers. Everything hangs off one FastAPI process, which keeps deployment to a single container and a single database.

```mermaid
flowchart TD
    C["<b>Client</b><br/>Installable PWA<br/>hobby text in, audio out"]
    A["<b>FastAPI backend</b> · JWT auth · REST<br/>/hobbies/analyze · /hobbies/confirm · /playlists · /feedback<br/>loads the models once at startup"]
    N["<b>NLP service — the core</b><br/>spaCy NER · temporal normaliser · SBERT mood mapper"]
    R["<b>Recommender</b><br/>NumPy distance over 6 features"]
    S["<b>Scheduler</b><br/>5-min tick · suppression rules"]
    D[("<b>Database</b><br/>users · hobbies · tracks · playlists · feedback · notification_log")]
    X["cron ping<br/>every 5 min"]

    C -->|"analyze / confirm"| A
    A --> N
    N --> R
    N --> S
    X --> S
    S -->|"web push"| C
    C -->|"feedback"| R
    R --- D
    S --- D
    A --- D
```

The client never talks to the NLP service directly; every call goes through the API layer, which holds the models in memory. The scheduler runs inside the same process but is woken by an external cron ping, because free hosting tiers sleep idle containers.

### End-to-end flow

1. User types a paragraph and taps Analyze.
2. `POST /hobbies/analyze` passes the text to the NLP service.
3. The service returns activities, time windows, and moods — nothing is saved yet.
4. The client shows the review screen; the user corrects anything wrong.
5. `POST /hobbies/confirm` saves the hobbies and asks the recommender for one playlist each.
6. The recommender scores the catalogue against each mood vector and stores the result.
7. Every 5 minutes the cron ping hits `/internal/tick`; the scheduler checks whose window just opened.
8. Matching users get a web push with the hobby and playlist.
9. Tap Play → the app opens the playlist and streams.
10. Likes, skips and notification responses post back and shift the hobby's target vector.

Steps 3 and 4 are the design decision worth defending in the report. Separating analysis from persistence means a wrong extraction never reaches the database, and every correction becomes labelled data.

---

## 4. NLP pipeline design

This is the core of the project. The pipeline takes one raw paragraph and returns a structured list of hobby objects.

**Input example:**

> "I usually go jogging early in the morning around 6, then I study for a few hours at night. On Sunday afternoons I love painting, and I read novels before sleeping."

**Output example:**

```json
[
  {"activity": "jogging", "mood": "energetic", "days": ["MON","TUE","WED","THU","FRI","SAT","SUN"],
   "start": "06:00", "end": "07:00", "confidence": 0.91},
  {"activity": "study", "mood": "focus", "days": ["DAILY"],
   "start": "21:00", "end": "23:00", "confidence": 0.88},
  {"activity": "painting", "mood": "calm-creative", "days": ["SUN"],
   "start": "14:00", "end": "17:00", "confidence": 0.84},
  {"activity": "reading", "mood": "calm", "days": ["DAILY"],
   "start": "22:00", "end": "23:30", "confidence": 0.79}
]
```

### Stage 1 — Preprocessing

1. Sentence segmentation with spaCy's `sentencizer`.
2. Lowercasing, with original casing retained for NER (casing carries signal).
3. Contraction expansion (`I'm` → `I am`) via a lookup dictionary.
4. Lemmatisation for the matcher patterns only, not for the embedding step — SBERT works better on natural text.
5. Stop-word removal applied only to the mood-mapping branch, never before temporal extraction ("in the morning" loses meaning without `in` and `the`).

That last point is worth writing up. Applying a single preprocessing recipe to all branches is the most common mistake in this kind of pipeline.

### Stage 2 — Activity extraction (NER)

A hybrid approach, because a pure statistical model needs more annotated data than a student project can produce.

**Layer A — rule-based matcher.** A spaCy `EntityRuler` holding a gazetteer of roughly 300 hobby terms (`jogging`, `running`, `yoga`, `gym`, `painting`, `sketching`, `gardening`, `cooking`, `coding`, `gaming`, `reading`, `studying`, `meditation`, `cycling`, `swimming`, …). Patterns cover inflections: `jog`, `jogs`, `jogging`, `go for a jog`.

**Layer B — dependency-based extraction.** For hobbies outside the gazetteer, extract the verb-object pair where the verb's subject is first person. In "I restore old radios on weekends", the pattern `nsubj=I → verb=restore → dobj=radios` yields the candidate activity `restore radios`.

**Layer C — embedding validation.** Each Layer B candidate is embedded with SBERT and compared against the centroid of the known-hobby gazetteer. Candidates above a cosine threshold of 0.45 are accepted as activities; the rest are discarded. This filters "I pay my bills on the 1st" out of the hobby list.

### Stage 3 — Temporal extraction and normalisation

Two sub-problems: find the time expression, then convert it to a window.

**Finding it.** spaCy's built-in `TIME` and `DATE` entity labels catch explicit forms (`6 AM`, `Sunday`, `weekends`). A custom matcher catches the vague forms that matter most here: `early morning`, `after dinner`, `before sleeping`, `late at night`, `after work`.

**Normalising it.** A lookup table maps fuzzy phrases to default windows, overridden whenever an explicit clock time appears in the same sentence.

| Expression | Window | Days |
| --- | --- | --- |
| early morning | 05:30 – 08:00 | daily |
| morning | 07:00 – 11:00 | daily |
| afternoon | 13:00 – 17:00 | daily |
| evening | 17:00 – 20:00 | daily |
| night / at night | 21:00 – 23:30 | daily |
| before sleeping | 22:00 – 23:30 | daily |
| after dinner | 20:00 – 22:00 | daily |
| after work | 18:00 – 20:00 | Mon–Fri |
| weekends | 10:00 – 18:00 | Sat, Sun |
| Sunday afternoons | 13:00 – 17:00 | Sun |

An explicit time narrows the window: "jogging early in the morning around 6" resolves to 06:00 – 07:00, not the 05:30 – 08:00 default. Implement as: if a `TIME` entity exists in the sentence, centre a 60-minute window on it; otherwise use the table.

**Association.** Match each time expression to the nearest activity within the same sentence, measured by dependency-tree distance rather than token distance. Token distance fails on "I paint, usually on Sunday afternoons, with music on."

Where a hobby has no time expression at all, mark it `unscheduled`. The playlist is still built; no notification fires. Prompt the user to add a time on the review screen.

### Stage 4 — Hobby-to-mood mapping

A seed table maps about 40 known hobbies to mood labels. Any hobby outside the table is resolved by semantic similarity.

1. Embed the extracted activity phrase with `all-MiniLM-L6-v2` (384 dimensions, 80 MB, fast enough for CPU inference).
2. Embed every mood label's descriptor sentence once at startup and cache it. Descriptor for `energetic`: *"high-energy physical activity like running, workout, or sports."*
3. Compute cosine similarity between the activity embedding and each descriptor.
4. Assign the highest-scoring mood; store the score as the confidence value.
5. If the top score falls below 0.35, assign the `neutral` mood and flag the hobby for user confirmation.

The mood labels for v1: `energetic`, `focus`, `calm`, `calm-creative`, `uplifting`, `melancholic`, `neutral`.

### Model choices and why

| Component | Choice | Reason |
| --- | --- | --- |
| Tokeniser / parser | spaCy `en_core_web_sm` | 13 MB, fast, good dependency parser |
| Embeddings | `sentence-transformers/all-MiniLM-L6-v2` | Strong semantic similarity at 80 MB; runs on free-tier CPU |
| NER | Rule layer + dependency layer | Avoids needing thousands of annotated sentences |
| Temporal | Rule-based normalisation | Deterministic, explainable, easy to evaluate |

A transformer-based NER model (`en_core_web_trf`, BERT-based) is a reasonable future upgrade and worth naming in the report as such. It needs roughly 2 GB of RAM at inference, which rules out free-tier hosting for v1.

---

## 5. Recommendation engine

Content-based filtering on audio features. Each mood is a point in 6-dimensional feature space; each song is a point; recommendation is a nearest-neighbour query.

### Audio features used

| Feature | Range | Meaning |
| --- | --- | --- |
| `tempo` | 0–250 BPM | Beats per minute, normalised to 0–1 by dividing by 250 |
| `energy` | 0–1 | Perceived intensity and activity |
| `valence` | 0–1 | Musical positivity; high = happy, low = sad |
| `danceability` | 0–1 | How suitable for dancing |
| `acousticness` | 0–1 | Confidence the track is acoustic |
| `instrumentalness` | 0–1 | Likelihood of no vocals |

All six ship with the Kaggle Spotify tracks dataset, so no feature extraction is needed. If you later use raw audio, these can be computed with `librosa`.

### Mood profile table

Target vectors, hand-tuned from the dataset's distribution. These are the v1 seeds; feedback shifts them per user.

| Mood | Tempo | Energy | Valence | Dance | Acoustic | Instrumental |
| --- | --- | --- | --- | --- | --- | --- |
| energetic | 0.60 | 0.85 | 0.70 | 0.75 | 0.10 | 0.10 |
| focus | 0.35 | 0.30 | 0.45 | 0.30 | 0.50 | 0.85 |
| calm | 0.30 | 0.25 | 0.45 | 0.30 | 0.70 | 0.40 |
| calm-creative | 0.38 | 0.35 | 0.55 | 0.35 | 0.60 | 0.60 |
| uplifting | 0.50 | 0.70 | 0.85 | 0.70 | 0.20 | 0.10 |
| melancholic | 0.32 | 0.30 | 0.18 | 0.30 | 0.55 | 0.25 |
| neutral | 0.45 | 0.50 | 0.50 | 0.50 | 0.40 | 0.30 |

Normalise tempo as `bpm / 250` so every dimension shares the 0–1 scale. Without this, tempo dominates the distance calculation and every other feature becomes noise.

### Ranking

For hobby *h* with target vector **t** and candidate song *s* with vector **v**:

```latex
\text{score}(s) = 1 - \frac{\lVert \mathbf{t} - \mathbf{v} \rVert_2}{\sqrt{6}}
```

Dividing by √6 (the maximum possible Euclidean distance in a 6-dimensional unit cube) bounds the score to 0–1.

The pipeline:

1. Filter the catalogue by the hobby's genre whitelist, if one applies. Jogging excludes `ambient` and `sleep`; focus excludes `metal` and `hardcore`.
2. Compute the score for every remaining track.
3. Sort descending, take the top 200.
4. Shuffle within that 200 and return 30 as the playlist, so the user does not hear the same order every session.
5. Apply a diversity cap: no more than 3 tracks per artist.

Step 5 matters more than it looks. Pure nearest-neighbour ranking on a feature vector tends to return the same artist repeatedly, because one artist's catalogue clusters tightly in feature space.

### Performance

Computing distances against 100,000+ tracks on every request is slow in a loop. Two options:

- **Vectorise with NumPy.** Store the catalogue as a single `(N, 6)` array. One broadcast subtraction and a norm along axis 1 handles the whole catalogue in milliseconds. Sufficient for v1.
- **Approximate nearest neighbour.** FAISS or Annoy, if the catalogue grows past a million tracks. Overkill for this project but worth a sentence in the future-work section.

Cache each hobby's playlist in the database and regenerate only when the profile changes or the user asks to refresh.

### Feedback loop

Every like, skip, and completed play adjusts the hobby's stored target vector:

```latex
\mathbf{t}_{new} = \mathbf{t}_{old} + \alpha \cdot w \cdot (\mathbf{v}_{track} - \mathbf{t}_{old})
```

where α = 0.05 (learning rate) and *w* is +1 for a like or full play, −0.5 for a skip within 15 seconds. Clamp every dimension to 0–1 after each update, or the vector drifts outside valid range after enough feedback.

Log every update with a timestamp. A plot of one user's vector drifting over two weeks makes a strong figure in the final report.

---

## 6. Temporal trigger and notification service

A background scheduler compares the clock to each user's hobby windows and sends a push notification when one opens. This is the part that makes the app feel alive, and the part most likely to break in deployment.

### Scheduler design

Run APScheduler inside the backend process with a single cron job firing **every 5 minutes**. On each tick:

1. Compute the current time in UTC.
2. Query all hobby schedules whose window start falls inside the last 5 minutes, adjusted for each user's stored timezone.
3. For each match, check the suppression rules (below).
4. Build the notification payload and web push.
5. Write a row to `notification_log` with status `sent`.

A 5-minute granularity is deliberate. Per-second precision gains nothing — nobody notices a jog reminder arriving at 06:03 instead of 06:00 — and it cuts scheduler load by 300×.

### Timezone handling

Store every hobby window as a **local wall-clock time plus the user's IANA timezone string** (`Asia/Kolkata`), never as a UTC timestamp. A user who says "I jog at 6 AM" means 6 AM wherever they are. Converting to UTC at write time breaks the moment they travel or the country shifts DST.

At tick time, convert the current UTC instant into each user's local time and compare against the stored wall-clock window. Python's `zoneinfo` module handles this in the standard library from 3.9 onward.

This is a classic bug and a good paragraph for the report — most student projects store a naive timestamp and never notice until someone tests from a different timezone.

### Suppression rules

A notification is skipped when any of these holds:

| Rule | Condition |
| --- | --- |
| Quiet hours | Current local time falls in the user's configured do-not-disturb range |
| Already playing | The user has an active playback session |
| Recently dismissed | The same hobby was dismissed within the last 2 hours |
| Daily cap | 6 notifications already sent to this user today |
| Disabled | The user turned notifications off for this hobby |

The daily cap exists because a user who enters eight hobbies will otherwise be pinged all day and uninstall the app. Make it configurable; default to 6.

### Notification payload

```json
{
  "title": "Jogging time",
  "body": "Your High Energy Run mix is ready. Play it?",
  "data": {
    "hobby_id": "h_8f3a21",
    "playlist_id": "pl_4c9e07",
    "action": "OPEN_PLAYLIST"
  }
}
```

Two action buttons: **Play** and **Not now**. Both post back to `/api/v1/feedback/notification`, which is where the accept/skip signal for your evaluation metric comes from.

With the Web Push API the backend sends this payload to the browser's push endpoint using the `pywebpush` library and a VAPID key pair you generate once. The service worker receives it and calls `self.registration.showNotification(...)`. No Firebase project, no device tokens, no Google account.

```javascript
// sw.js — the whole notification half of the client
self.addEventListener('push', event => {
  const d = event.data.json();
  event.waitUntil(
    self.registration.showNotification(d.title, {
      body: d.body,
      data: d.data,
      actions: [{action: 'play', title: 'Play'},
                {action: 'skip', title: 'Not now'}]
    })
  );
});

self.addEventListener('notificationclick', event => {
  event.notification.close();
  const response = event.action === 'play' ? 'accepted' : 'dismissed';
  fetch('/api/v1/feedback/notification', {
    method: 'POST',
    headers: {'Content-Type': 'application/json'},
    body: JSON.stringify({hobby_id: event.notification.data.hobby_id, response})
  });
  if (event.action === 'play') {
    clients.openWindow('/playlist/' + event.notification.data.playlist_id);
  }
});
```

That is roughly the entire client-side notification implementation. The Flutter and Firebase equivalent is several days of work.

### A deployment trap worth planning for

Free hosting tiers sleep an idle container after 15 minutes of no traffic. An in-process APScheduler dies with it, and notifications stop silently.

Three ways around it, in order of preference:

1. **External cron ping.** A free service such as cron-job.org hits a protected `/internal/tick` endpoint every 5 minutes. This both runs the scheduler and keeps the container awake. Simplest, and what v1 should use.
2. **Paid always-on instance.** Removes the problem entirely, costs roughly $5–7/month.
3. **Client-side local notifications.** The client schedules its own alarms from a downloaded window list. Works offline, but drifts out of sync when the user edits hobbies on another device.

Option 1 for the demo. Mention options 2 and 3 in the report as scaling considerations — examiners notice when you have thought about what happens after the demo.

---

## 7. Data sources and database schema

### Where the music comes from

This needs a decision early, because it shapes everything downstream. The problem: the dataset with good audio features is not the dataset you can legally stream.

| Source | Audio features | Playable audio | Verdict |
| --- | --- | --- | --- |
| Kaggle Spotify Tracks (~114k tracks) | Yes, all six | No | Use for the recommendation engine |
| Jamendo (Creative Commons) | Partial via API | Yes, full tracks | Use for playback |
| Free Music Archive (FMA) | Computable with `librosa` | Yes, full tracks | Good fallback, 100k+ tracks |
| Spotify Web API | Restricted for new apps | 30s previews only | Not viable — see below |

**On the Spotify API.** As of late 2024 Spotify restricted the Audio Features, Audio Analysis, and Recommendations endpoints for newly created applications. Even with access, the API only ever returned 30-second preview clips, not full tracks. Plan around this rather than discovering it in week 6.

**The decision: Kaggle for features, Jamendo for audio.** Build the recommender on the Kaggle dataset, which already has clean audio features and real metadata. Stream from Jamendo, which is Creative Commons and gives full-length tracks on a free key.

The two catalogues do not overlap, so you need a bridge. The simplest one that works: for each Jamendo track you ingest, find its nearest Kaggle track by genre and duration, and copy that track's feature vector. Cruder than computing features properly, but it takes an afternoon rather than a week, and the recommendation logic you are being marked on is identical either way.

If you want the cleaner version and have the time, skip Kaggle entirely: download FMA-small (8,000 tracks, 7 GB), compute the six features yourself with `librosa`, and serve those files. One coherent catalogue, no bridging, no licensing risk, and a genuine feature-extraction component to write about. Budget a week.

Start with 2,000–5,000 tracks, not the full catalogue. A smaller set loads instantly, keeps your free-tier database inside its quota, and makes every test faster. Scale up at the end if there is time; nothing in the design changes.

State whichever choice you make in the report, with the licensing reason. This is the kind of practical constraint that earns marks.

### Database schema

Shown as MongoDB collections. For tiers 1 and 2, the same shape works as SQLite tables with the array fields stored as JSON.

**`users`**

| Field | Type | Notes |
| --- | --- | --- |
| `_id` | ObjectId | Primary key |
| `email` | String | Unique index |
| `password_hash` | String | bcrypt, cost factor 12 |
| `display_name` | String | |
| `timezone` | String | IANA name, e.g. `Asia/Kolkata` |
| `push_subscription` | Object | Web Push subscription JSON from the service worker |
| `quiet_hours` | Object | `{start: "23:30", end: "06:00"}` |
| `raw_hobby_text` | String | The original paragraph, kept for re-processing |
| `created_at` | Date | |

**`hobbies`**

| Field | Type | Notes |
| --- | --- | --- |
| `_id` | ObjectId | |
| `user_id` | ObjectId | Indexed |
| `activity` | String | Extracted span, e.g. `jogging` |
| `mood` | String | One of the seven mood labels |
| `confidence` | Float | Cosine score from stage 4 |
| `days` | Array[String] | `["MON","WED","FRI"]` or `["DAILY"]` |
| `start_time` | String | `"06:00"`, local wall clock |
| `end_time` | String | `"07:00"` |
| `target_vector` | Array[Float] | 6 floats, drifts with feedback |
| `notifications_on` | Boolean | Per-hobby toggle |
| `user_confirmed` | Boolean | False until reviewed on the review screen |
| `source_sentence` | String | For debugging and for the report's error analysis |

**`tracks`**

| Field | Type | Notes |
| --- | --- | --- |
| `_id` | ObjectId | |
| `title` | String | |
| `artist` | String | Indexed |
| `genre` | String | |
| `duration_ms` | Int | |
| `features` | Array[Float] | `[tempo_n, energy, valence, dance, acoustic, instrumental]` |
| `audio_url` | String | Jamendo or local stream URL |
| `cover_url` | String | |

**`playlists`**

| Field | Type | Notes |
| --- | --- | --- |
| `_id` | ObjectId | |
| `user_id` | ObjectId | Indexed |
| `hobby_id` | ObjectId | Indexed |
| `name` | String | Auto-generated, e.g. `High Energy Run` |
| `track_ids` | Array[ObjectId] | |
| `generated_at` | Date | Regenerate when profile changes |

**`feedback`**

| Field | Type | Notes |
| --- | --- | --- |
| `_id` | ObjectId | |
| `user_id` | ObjectId | Compound index with `created_at` |
| `hobby_id` | ObjectId | |
| `track_id` | ObjectId | |
| `event` | String | `like` / `dislike` / `skip` / `complete` |
| `position_ms` | Int | Where the skip happened |
| `created_at` | Date | |

**`notification_log`**

| Field | Type | Notes |
| --- | --- | --- |
| `user_id` | ObjectId | |
| `hobby_id` | ObjectId | |
| `sent_at` | Date | |
| `status` | String | `sent` / `suppressed` / `failed` |
| `suppression_reason` | String | Null unless suppressed |
| `response` | String | `accepted` / `dismissed` / `ignored` |

The `response` column on this last collection is your notification acceptance rate — the headline user-satisfaction metric for the evaluation chapter. Build the logging from day one, not in the final week.

---

## 8. Technology stack

| Layer | Choice | Why |
| --- | --- | --- |
| Client | **Installable PWA** — React + Vite, or plain HTML/JS | Deploys as a URL, needs no app store, and the service worker gives real notifications. Removes the single heaviest part of the build |
| Backend | Python 3.11 + FastAPI | The NLP libraries are Python; auto-generated Swagger docs help the demo |
| NLP | spaCy 3.7, sentence-transformers 2.x | Industry standard, examiner-recognisable |
| Numerics | NumPy | Vectorised distance over the feature matrix |
| Database | SQLite for T1–T2, MongoDB Atlas free tier at deployment | Start with SQLite; no account, no network, one file |
| Notifications | Service Worker + Web Push API | Built into the browser. No Firebase project, no device tokens, no OEM quirks |
| Scheduler | APScheduler + external cron ping | See section 6 |
| Auth | JWT + bcrypt | Stateless |
| Audio | Jamendo API | Creative Commons, full-length streams, free key |
| Hosting | Render or Railway | Free tier, Docker support |
| Version control | Git + GitHub | |

**Why a PWA instead of Flutter.** A Flutter build adds a second language, a second toolchain, Firebase project setup, device tokens, APK signing, and the OEM battery-optimisation problems that silently kill Android notifications. None of that is NLP work, and all of it eats weeks. An installed PWA shows a real system notification on Android and desktop, and the examiner opens it by clicking a link.

The honest trade-off: iOS web push needs the user to add the app to their home screen first, and background delivery is less reliable than native. Say this in the report as a known limitation and move on. If someone on the team already knows Flutter well, keep Flutter — the rest of this document is unaffected.

**Start with SQLite.** For tiers 1 and 2 you have one developer machine and a few hundred rows. SQLite needs no connection string, no network, and no Atlas account, and it makes your tests fast. Swap to MongoDB or Postgres at deployment if you want the hosted-database line in your report. Write the data access behind two or three functions so the swap is a one-file change.

**Load the models once.** Load spaCy and SBERT at FastAPI startup via a lifespan handler and keep them in module state. Loading per request adds 3–8 seconds and makes a live demo look broken.

---

## 9. API specification

Base URL: `https://<your-host>/api/v1`. All endpoints except auth require `Authorization: Bearer <jwt>`.

### Authentication

| Method | Path | Body | Returns |
| --- | --- | --- | --- |
| POST | `/auth/register` | `email`, `password`, `display_name`, `timezone` | `access_token`, `user` |
| POST | `/auth/login` | `email`, `password` | `access_token`, `user` |
| GET | `/auth/me` | — | Current user object |
| PATCH | `/auth/push-subscription` | `subscription` | 204 |

### Hobby processing — the NLP endpoints

**`POST /hobbies/analyze`** — the heart of the API. Takes raw text, returns structured hobbies without saving.

```json
// request
{ "text": "I jog early in the morning and paint on Sunday afternoons." }

// response 200
{
  "hobbies": [
    { "activity": "jog", "mood": "energetic", "confidence": 0.91,
      "days": ["DAILY"], "start_time": "05:30", "end_time": "08:00",
      "source_sentence": "I jog early in the morning" },
    { "activity": "paint", "mood": "calm-creative", "confidence": 0.84,
      "days": ["SUN"], "start_time": "13:00", "end_time": "17:00",
      "source_sentence": "paint on Sunday afternoons" }
  ],
  "unresolved": [],
  "processing_ms": 312
}
```

Separating analysis from saving lets the user review and correct the extraction before anything is committed. It also makes the endpoint trivially testable in isolation, which matters for your evaluation chapter.

| Method | Path | Body | Returns |
| --- | --- | --- | --- |
| POST | `/hobbies/analyze` | `text` | Parsed hobbies, unsaved |
| POST | `/hobbies/confirm` | `hobbies[]` (possibly user-edited) | Saved hobbies + generated playlists |
| GET | `/hobbies` | — | All hobbies for the user |
| PATCH | `/hobbies/{id}` | Any mutable field | Updated hobby |
| DELETE | `/hobbies/{id}` | — | 204 |

### Playlists and playback

| Method | Path | Body | Returns |
| --- | --- | --- | --- |
| GET | `/playlists` | — | All playlists with hobby reference |
| GET | `/playlists/{id}` | — | Playlist with full track objects |
| POST | `/playlists/{id}/refresh` | — | Regenerated track list |
| GET | `/tracks/{id}/stream` | — | 302 redirect to the audio URL |
| GET | `/search?q=` | — | Track search by title or artist |

### Feedback

| Method | Path | Body | Returns |
| --- | --- | --- | --- |
| POST | `/feedback/track` | `track_id`, `hobby_id`, `event`, `position_ms` | 204, triggers vector update |
| POST | `/feedback/notification` | `hobby_id`, `response` | 204 |

### Internal

| Method | Path | Auth | Purpose |
| --- | --- | --- | --- |
| POST | `/internal/tick` | Shared secret header | Scheduler tick, called by external cron |
| GET | `/health` | None | Liveness check for the host |

Protect `/internal/tick` with a secret header value, not just obscurity. An open endpoint that sends push notifications is an abuse vector, and noticing that is worth a line in your security section.

### Error format

One shape for every error, so the client has one code path:

```json
{ "error": { "code": "HOBBY_NOT_FOUND", "message": "No hobby with that id", "status": 404 } }
```

---

## 10. Frontend screens

Six screens for tier 2, three more if time allows. The extraction review screen is the one that distinguishes this app from a generic player — build it first and build it properly.

| # | Screen | Tier | Contents |
| --- | --- | --- | --- |
| 1 | Hobby input | T2 | One large textarea, worked example as placeholder, Analyze button |
| 2 | Extraction review | T2 | Card per hobby: activity, mood, days, time range, source sentence. Editable |
| 3 | Home | T2 | Hobby cards, plus an Up-next banner for the nearest window |
| 4 | Playlist | T2 | Track list, play all, shuffle |
| 5 | Now playing | T2 | Seek bar, transport controls, like and dislike |
| 6 | Login / Register | T2 | Email, password, timezone detected from the browser |
| 7 | Settings | T3 | Quiet hours, per-hobby notification toggles, re-run analysis |
| 8 | Search | T3 | Track search by title or artist |
| 9 | History | T3 | What played when, and the profile drift chart |

The notification itself is a system notification raised by the service worker, not a screen. Clicking it opens screen 4 with the right playlist.

**Skip login until last.** For tiers 1 and 2, hard-code a single user id. Auth adds registration, hashing, token storage, refresh handling and an entire class of bugs, and it demonstrates nothing about NLP. Add it in week 11 when everything else works, or leave it out and say so.

### The review screen deserves attention

NLP extraction will be wrong sometimes. The sentence *I kill time gardening* may yield the activity `kill time`. Rather than hiding that, screen 2 shows exactly what the model understood and lets the user fix it.

Three benefits:

1. **Trust.** The user sees the system reasoning rather than a black box.
2. **Data.** Every correction is a labelled training example. Log the before-and-after pairs — they become your error analysis section and, if you have time, a fine-tuning set.
3. **Marks.** Showing extraction output in the UI demonstrates the NLP work visibly during the demo. A player that just plays music hides your entire contribution.

Each hobby card should show the source sentence in small grey text underneath. The user immediately understands which part of their paragraph produced which hobby.

### Placeholder text for screen 1

The quality of extraction depends heavily on how the user writes. Prompt them with a concrete example rather than an empty box:

> *Tell us about your routine. For example: I go running early in the morning, study at night, and paint on Sunday afternoons.*

A good placeholder raises extraction accuracy more than most model tuning will. Worth measuring: run your evaluation set with and without prompted input and report the difference.

### Empty and error states

- No hobbies detected → explain what went wrong, show the example again, keep the user's text in the box.
- Analysis timeout → a *taking longer than usual* message with a retry, never an infinite spinner.
- No audio match for a track → grey it out rather than failing the whole playlist.
- Offline → show cached playlists, disable refresh, show a banner.

---

## 11. Development roadmap

Eighteen weeks, assuming a two- or three-person team working part-time alongside coursework. Adjust the dates to your actual semester — the sequence and the overlaps matter more than the calendar.

| # | Phase | Weeks | Tier |
| --- | --- | --- | --- |
| 1 | Setup and data | 1–2 | T1 |
| 2 | Evaluation set (parallel) | 2 | T1 |
| 3 | Activity extraction | 3–4 | T1 |
| 4 | Temporal normalisation | 5–6 | T1 |
| 5 | Mood mapping and tuning | 7 | T1 |
| 6 | Recommender | 7–8 | T2 |
| 7 | Backend API | 8–10 | T2 |
| 8 | Web client (PWA) | 10–13 | T2 |
| 9 | Scheduler, push and deployment | 13–16 | T2 |
| 10 | Evaluation, study and report | 15–18 | T3 |
| — | **Submission** | end of 18 | — |

The phases overlap deliberately. The recommender starts before the NLP pipeline finishes, because it needs only the mood labels, not the extraction code. The web client starts before the recommender is done, because the UI can work against stubbed JSON.

### What happens in each phase

**Phase 1 — Setup and data (weeks 1–2) · T1.** Repo, virtualenv, SQLite. Download and clean the Kaggle dataset, trimmed to 2,000–5,000 tracks. Register for a Jamendo key. Get `slice.py` from section 2 running on day two — before anything else, so you know the libraries install and the models load on your machines.

*Done when:* `slice.py` prints correct output for three sentences, and a track table exists in SQLite with all six features populated.

**Phase 2 — Evaluation set (week 2, parallel) · T1.** Collect 100 routine descriptions from classmates. Annotate each with activity span, time expression, and expected mood. Two annotators independently, then reconcile. Split 70 tuning / 30 held out, and do not look at the held-out 30 again until phase 10.

This runs alongside phase 1 because it is gathering work, not coding work, and because every later phase is measured against it. A team that skips this has no numbers to report in February.

*Done when:* a spreadsheet of 100 annotated rows exists, with an inter-annotator agreement figure.

**Phase 3 — Activity extraction (weeks 3–4) · T1.** Replace the keyword list with a spaCy `EntityRuler` over a 300-term gazetteer, then add the dependency-based fallback for unlisted hobbies and the SBERT similarity filter that rejects non-hobbies.

*Done when:* span F1 above 0.80 exact, 0.90 partial, on the 70-sentence tuning split.

**Phase 4 — Temporal normalisation (weeks 5–6) · T1.** Time expression detection, the fuzzy-phrase window table, explicit clock-time override, day-of-week handling, and association of each time to the right activity by dependency distance.

Budget the full two weeks. This is fiddlier than it looks — *6 every evening* resolving to 18:00 rather than 06:00 is one of maybe fifteen cases you will find only by testing.

*Done when:* normalised windows are within ±30 minutes of the annotation on 75% of the tuning split.

**Phase 5 — Mood mapping and tuning (week 7) · T1.** Descriptor sentences for the seven moods, cached embeddings, cosine scoring, the low-confidence threshold. Then tune every threshold in phases 3 to 5 together, against the tuning split only.

*Done when:* mood accuracy above 0.70, and T1 is complete — text in, structured hobbies out.

**Phase 6 — Recommender (weeks 7–8) · T2.** Feature normalisation, the mood vector table, vectorised NumPy scoring, genre filtering, the per-artist diversity cap, and the feedback update rule.

Starts while phase 5 finishes, because it needs only the mood labels, not the extraction code.

*Done when:* given a mood string, it returns 30 plausible tracks in under 200 ms.

**Phase 7 — Backend API (weeks 8–10) · T2.** Wrap phases 3 to 6 in FastAPI. Every endpoint in section 9 except the internal tick. Models loaded once at startup. Swagger working.

*Done when:* the full analyze → confirm → playlist flow works end to end from `/docs`, with no client at all.

**Phase 8 — Web client (weeks 10–13) · T2.** Screens 1 to 5. Build the extraction review screen first; it is what proves the NLP works and it is what you will demo. Plain React with `fetch` — no state library, no component framework.

*Done when:* a person who has never seen the project can type a paragraph and end up playing music.

**Phase 9 — Scheduler, push and deployment (weeks 13–16) · T2.** APScheduler, timezone handling, suppression rules, VAPID keys, the service worker, the external cron ping. Then container to a host, environment variables, PWA manifest, install on a real phone.

These two are one phase because they only count as done together: a scheduler that works locally proves nothing.

*Done when:* a notification arrives on a phone at a scheduled time with the browser closed. **T2 complete — this is a submittable project.**

**Phase 10 — Evaluation, study and report (weeks 15–18) · T3.** Run the held-out 30 sentences. Run the week-long user study with 8–12 participants. Compute every metric in section 13. Write the report and record the demo video.

Overlaps phase 9 by two weeks because the report writing can start as soon as the numbers from phases 3 to 5 exist.

*Done when:* submitted.

### Suggested split by team size

| Team size | Split |
| --- | --- |
| 3 people | A: NLP pipeline, evaluation set, metrics. B: backend, recommender, scheduler, deployment. C: web client, service worker, user study |
| 2 people | A: NLP pipeline + evaluation. B: everything else. Cut to five screens and skip auth |
| 1 person | T1 and T2 only. Drop the user study, the feedback loop and auth. Report the NLP metrics and a working demo — that is a complete project at this scale |

Whoever owns the NLP pipeline should not also own deployment. Those two phases collide in the last month, and that is exactly when you cannot afford one person blocking on both.

### Weekly checkpoint

Agree one fixed slot each week where everyone demos what runs. Not what is written — what runs. Projects at this scale fail in the integration week, and a weekly running demo is what prevents that.

---

## 12. Deployment guide

The goal is a public URL an examiner can open and install to a phone, with no laptop running.

### Local setup

```
git clone <repo> && cd tunemate/backend
python -m venv venv && source venv/bin/activate
pip install -r requirements.txt
python -m spacy download en_core_web_sm
cp .env.example .env     # fill in the values below
uvicorn app.main:app --reload --port 8000
```

The SBERT model downloads on first run (about 80 MB) and caches to `~/.cache/torch`. In Docker, download it at build time instead — see below.

### Environment variables

| Variable | Example | Notes |
| --- | --- | --- |
| `DATABASE_URL` | `sqlite:///./tunemate.db` | Swap for a Mongo/Postgres URI at deployment |
| `JWT_SECRET` | 32+ random chars | Never commit this |
| `JWT_EXPIRY_HOURS` | `168` | One week |
| `VAPID_PRIVATE_KEY` | PEM contents | VAPID private key for Web Push |
| `VAPID_PUBLIC_KEY` | Base64url string | Sent to the client to subscribe |
| `JAMENDO_CLIENT_ID` | | Audio source key |
| `INTERNAL_TICK_SECRET` | 32+ random chars | Guards the scheduler endpoint |
| `ALLOWED_ORIGINS` | `https://app.example.com` | CORS whitelist |

Commit a `.env.example` with empty values and add `.env` to `.gitignore`. Leaked credentials in a public student repo is a common and avoidable mistake.

### Dockerfile

```
FROM python:3.11-slim
WORKDIR /app
RUN apt-get update && apt-get install -y --no-install-recommends gcc \
    && rm -rf /var/lib/apt/lists/*
COPY requirements.txt .
RUN pip install --no-cache-dir -r requirements.txt
RUN python -m spacy download en_core_web_sm
RUN python -c "from sentence_transformers import SentenceTransformer; \
    SentenceTransformer('all-MiniLM-L6-v2')"
COPY . .
EXPOSE 8000
CMD ["uvicorn", "app.main:app", "--host", "0.0.0.0", "--port", "8000"]
```

That second `RUN python -c` line bakes the SBERT weights into the image. Without it, the model downloads on first request after every cold start and the first user waits 30 seconds.

### Hosting

| Host | Free tier | Watch out for |
| --- | --- | --- |
| Render | 512 MB RAM, sleeps after 15 min idle | RAM is tight with SBERT loaded; the cron ping keeps it awake |
| Railway | $5 trial credit, no sleep | Credit runs out |
| Fly.io | 3 shared VMs | Needs `flyctl`, slightly more setup |
| MongoDB Atlas | M0, 512 MB | Whitelist `0.0.0.0/0` or the host cannot connect |

**Memory is the real constraint.** SBERT plus spaCy plus FastAPI sits around 400–450 MB resident. On a 512 MB tier that works but leaves no headroom. If you hit out-of-memory restarts, two fixes: switch to `paraphrase-MiniLM-L3-v2` (smaller, slightly worse), or precompute the mood descriptor embeddings offline, ship them as a `.npy` file, and drop SBERT from the runtime entirely — the only live embedding you need is the user's hobby phrase, and a cached gazetteer lookup covers most of those.

That second option is genuinely worth considering. It cuts your image size by hundreds of megabytes and makes cold starts fast.

### Keeping the scheduler alive

Set up a free cron service (cron-job.org or UptimeRobot) to POST to `https://<host>/internal/tick` every 5 minutes with the secret header. This both runs the scheduler and prevents the container sleeping.

### Making it installable

A PWA needs three things beyond an ordinary web page: HTTPS (your host provides it), a `manifest.json`, and a registered service worker.

```json
// static/manifest.json
{
  "name": "TuneMate",
  "short_name": "TuneMate",
  "start_url": "/",
  "display": "standalone",
  "background_color": "#101014",
  "theme_color": "#101014",
  "icons": [
    {"src": "/icon-192.png", "sizes": "192x192", "type": "image/png"},
    {"src": "/icon-512.png", "sizes": "512x512", "type": "image/png"}
  ]
}
```

Generate the VAPID key pair once and store the private half as an environment variable:

```
python -c "from py_vapid import Vapid; v=Vapid(); v.generate_keys(); v.save_key('vapid.pem')"
```

On the client, request permission and subscribe, then POST the subscription object to your backend and store it on the user row.

Install it on an Android phone through Chrome's **Add to Home screen** prompt. Notifications then arrive as real system notifications, even with the browser closed. On iOS the same works from Safari 16.4 onward, but only after the user adds it to the home screen — state that limitation in the report rather than discovering it during the demo.

### CI with GitHub Actions

A minimal workflow on every push: install dependencies, run `ruff` and `pytest`, build the Docker image. Do not deploy from CI unless you have time — manual deploys are fine for a project this size, and a broken auto-deploy the night before submission is a bad evening.

### Pre-submission checklist

- [ ] Public URL loads and `/health` responds
- [ ] `/docs` Swagger page works and endpoints are callable
- [ ] PWA installs to a phone home screen
- [ ] A notification arrives on a real phone at a scheduled time, browser closed
- [ ] No secrets in git history (`git log -p | grep -iE 'secret|password|key'`)
- [ ] README covers setup, env vars and architecture in under two pages
- [ ] Demo video recorded while everything is known to work
- [ ] A second person can clone the repo and run it from the README alone

---

## 13. Testing and evaluation

Two separate things: software testing (does it work) and model evaluation (is it any good). The report needs both, and the second carries more marks.

### Build the evaluation set first

Before writing the pipeline, write **100 hobby sentences by hand** and annotate each with the activity span, the time window, and the expected mood. Collect them from classmates rather than inventing them all yourself — real phrasing is messier than what you would write, and that messiness is the point.

A realistic way to gather them: post one question in a group chat — *describe your daily routine and hobbies in two or three sentences* — and you will have 40 responses by evening. Annotate in a spreadsheet, two people independently, and reconcile the disagreements. The disagreement rate is itself a reportable number (inter-annotator agreement) and takes an extra hour to compute.

Split 70 / 30: 70 to tune your rules and thresholds, 30 held out and touched only at the end. Tuning thresholds on the same set you report accuracy for invalidates the number, and examiners do ask.

### NLP metrics

| Task | Metric | Target |
| --- | --- | --- |
| Activity extraction | Precision, Recall, F1 (exact span match) | F1 > 0.80 |
| Activity extraction | F1 (partial overlap match) | F1 > 0.90 |
| Temporal extraction | Accuracy of normalised window within ±30 min | > 0.75 |
| Mood assignment | Accuracy against human-annotated label | > 0.70 |

Report both exact and partial span match. Exact match punishes `go jogging` versus `jogging`, which is not a real failure. Showing you understand the difference is itself worth something.

Include a confusion matrix for mood assignment. It will show `calm` and `calm-creative` getting mixed up, which is a genuine finding and good material for the discussion section.

### Recommendation metrics

| Metric | How to measure |
| --- | --- |
| Precision@10 | Of the top 10 tracks, how many did the user rate appropriate for that hobby |
| Mean cosine score | Average similarity of returned tracks to the target vector |
| Intra-list diversity | Mean pairwise distance within a playlist — guards against 30 near-identical songs |
| Coverage | Share of the catalogue reachable across all mood profiles |

Precision@K needs human judgement, so run a small study: 10 participants, each rating 10 tracks per hobby as suitable or not. That is 100 judgements per hobby, which is enough for a defensible number at this scale.

### User study

Recruit 8–12 classmates for a one-week trial. More is better but harder to coordinate, and the numbers below are indicative at any size — say so rather than overclaiming significance.

- **Notification acceptance rate** — accepted / (accepted + dismissed + ignored). This is your headline number.
- **Extraction correction rate** — how many hobbies users edited on the review screen. Low is good.
- **SUS questionnaire** at the end. Standard, 10 questions, gives a single comparable usability score.
- **Two or three open-ended questions.** The quotes make the report readable.

Get a consent form signed if your department requires one. Check before you start collecting, not after.

### Software testing

| Level | Tool | Coverage target |
| --- | --- | --- |
| Unit | `pytest` | NLP functions, normalisation table, scoring maths |
| Integration | `pytest` + `httpx` | Each API endpoint, happy path and error path |
| Scheduler | Frozen-clock tests with `freezegun` | Window matching across timezones and DST |
| Component | Vitest + React Testing Library | Review screen rendering and edit flow |
| Manual | Device testing | Notification delivery on a real phone |

The timezone tests matter most. Write explicit cases for a user in `Asia/Kolkata` (UTC+5:30, no DST), one in `America/New_York` (DST transitions), and one window crossing midnight. Those three cover nearly every scheduler bug you will hit.

---

## 14. Risks and limitations

Writing these down honestly is worth marks. A project that names its weaknesses reads as more competent than one that claims none.

| Risk | Impact | Mitigation |
| --- | --- | --- |
| Spotify API restricted for new apps | Cannot use their features or stream | Kaggle dataset for features, Jamendo for audio. Decided in section 7 |
| Free tier runs out of memory with SBERT loaded | Container restarts, demo fails | Precompute descriptor embeddings offline; or use the L3 model |
| Container sleeps, notifications stop | Core feature silently dies | External cron ping every 5 min |
| Small annotated dataset | NER accuracy limited | Hybrid rule + embedding approach; report the limitation |
| Vague user input (*I like music*) | Nothing extractable | Prompted placeholder, review screen, graceful empty state |
| Timezone and DST bugs | Notifications at wrong hours | Store wall-clock + IANA zone; `freezegun` tests |
| iOS web push needs home-screen install | Missed notifications | Demo on Android; state the iOS caveat in the report |
| Team member unavailable near deadline | Schedule slips | Front-load the NLP work; keep the player simple |

### Honest limitations to state in the report

1. **The mood-to-audio-feature mapping is hand-tuned, not learned.** The seven target vectors come from inspection of the dataset distribution, not from a trained model. A larger project would learn them from labelled listening data.
2. **Temporal normalisation is rule-based.** It handles common English time expressions and will fail on unusual ones (*between my second and third class*). A neural temporal tagger such as HeidelTime would generalise better.
3. **English only.** The embedding model and the normalisation table are both English-specific. Multilingual SBERT variants exist and are named in future work.
4. **No true personalisation at cold start.** The first playlist for a given hobby is identical for every user with that hobby. Personalisation only begins once feedback accumulates.
5. **Evaluation scale is small.** 100 annotated sentences and 8–12 study participants give indicative, not statistically strong, results. State the confidence limits rather than overclaiming.
6. **Activity detection assumes first-person present-habitual phrasing.** *I used to play guitar* should not become a scheduled hobby, and a rule-only system may not catch the tense.

---

## 15. Future enhancements

Ranked by value per unit of effort. The first three are realistic extensions if v1 lands early.

**Learned mood mapping.** Replace the hand-tuned target vectors with a model trained on (activity, liked-track) pairs collected from users. Turns the weakest part of the current design into a contribution.

**Transformer-based NER.** Fine-tune `distilbert-base-uncased` on 1,000+ annotated hobby sentences. Should lift activity F1 past 0.90 and handle unseen hobbies without the gazetteer. The bottleneck is annotation time, not compute.

**Calendar integration.** Read Google Calendar events and treat them as implicit activity signals. *Gym session, 7 AM* needs no typing at all. Also solves the vague-input problem for users who already keep a calendar.

**Sensor-based activity detection.** Use the phone's accelerometer and step counter to confirm the user is actually jogging before notifying. Moves the system from schedule-based to genuinely context-aware.

**Multilingual input.** Swap in `paraphrase-multilingual-MiniLM-L12-v2` and build Hindi and Tamil time-expression tables. Particularly relevant for an Indian user base, where routine descriptions are often code-mixed.

**Conversational refinement.** Let the user adjust a playlist in natural language: *make this a bit calmer*, *less vocals*. Parse the instruction into a feature-vector delta. Small, demo-friendly, and a clean second NLP contribution.

**Hybrid collaborative filtering.** Once enough users exist, blend content-based scores with matrix factorisation over the user-track matrix. Standard in the literature and easy to cite.

**Group mode.** Two or more users in the same room, one playlist, target vector = centroid of their profiles for the shared activity.

**Explainability.** Show the user *why* a track was recommended: *high energy, fast tempo — matches your jogging profile*. Cheap to build, and it demonstrates the model is not a black box, which examiners like.

---

## 16. Appendix

### A. Seed hobby-to-mood table

The starting gazetteer. Anything outside this resolves through SBERT similarity.

| Hobby | Mood | Hobby | Mood |
| --- | --- | --- | --- |
| jogging, running | energetic | reading | calm |
| gym, workout, lifting | energetic | writing | calm-creative |
| cycling | energetic | journaling | calm |
| swimming | energetic | painting, sketching | calm-creative |
| dancing | uplifting | photography | calm-creative |
| sports, football, cricket | energetic | pottery, crafts | calm-creative |
| studying, revision | focus | knitting, sewing | calm |
| coding, programming | focus | gardening | calm |
| writing code, debugging | focus | cooking, baking | uplifting |
| reading research | focus | cleaning, chores | uplifting |
| meditation | calm | gaming | energetic |
| yoga | calm | commuting, driving | uplifting |
| stretching | calm | praying | calm |

### B. Sample annotated sentences

Five rows from the evaluation set, in the format to use for all 100.

| Sentence | Activity span | Time expression | Normalised | Mood |
| --- | --- | --- | --- | --- |
| I go jogging early in the morning | jogging | early in the morning | daily 05:30–08:00 | energetic |
| Painting on Sunday afternoons keeps me sane | Painting | Sunday afternoons | SUN 13:00–17:00 | calm-creative |
| I code after dinner most days | code | after dinner | daily 20:00–22:00 | focus |
| Gym at 6 every evening | Gym | 6 every evening | daily 17:30–18:30 | energetic |
| I read novels before sleeping | read novels | before sleeping | daily 22:00–23:30 | calm |

Note row 4: *6 every evening* must resolve to 18:00, not 06:00. The word *evening* disambiguates the bare numeral. Handle this explicitly — it is a common failure case and a good one to discuss.

### C. Glossary

| Term | Meaning |
| --- | --- |
| NER | Named Entity Recognition — locating and classifying spans in text |
| Temporal normalisation | Converting a time phrase into a machine-readable value |
| SBERT | Sentence-BERT; produces sentence-level embeddings for similarity |
| Cosine similarity | Angle-based similarity between two vectors, range −1 to 1 |
| Audio features | Numeric descriptors of a track (tempo, energy, valence, …) |
| Content-based filtering | Recommending by item attributes rather than user overlap |
| Collaborative filtering | Recommending from patterns across many users |
| Cold start | Poor recommendations when no history exists |
| Precision@K | Share of the top K results that are relevant |
| Web Push | Browser-native push delivery through a service worker |
| VAPID | Key pair that authorises your server to send Web Push messages |
| PWA | Progressive Web App — a website installable to a phone home screen |

### D. Reading list

These are standard works in the area and the right places to start a literature review. **Verify every citation before it goes in your report** — these are pointers from memory, not checked references.

- Schedl, Zamani, Chen, Deldjoo & Elahi, *Current challenges and visions in music recommender systems research* (2018) — the standard survey; cite it for the context-awareness gap.
- Deldjoo, Schedl & Knees, work on content-driven music recommendation — relevant to the audio-feature approach.
- Reimers & Gurevych, *Sentence-BERT* (EMNLP 2019) — the citation for your embedding model.
- Strötgen & Gertz on HeidelTime — the reference point for temporal tagging, and what you compare your rule-based approach against.
- The spaCy and sentence-transformers documentation, cited as software.

Search Google Scholar for *context-aware music recommendation* and *activity-based music recommendation* for more recent work. Filter to the last five years.
