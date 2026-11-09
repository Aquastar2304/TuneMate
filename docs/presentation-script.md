# TuneMate — presentation script

One section per slide of `TuneMate-Progress.pptx`. Roughly 10–12 minutes spoken. Lines in *italics* are stage directions, not things to say.

---

## Slide 1 — Title (about 1 minute)

Good morning / afternoon. My project is called TuneMate. It is a hobby-aware music recommendation and reminder system, and the idea behind it is simple.

Most music apps know what you like. None of them know what you are *doing*. If I go running every morning at six and sketch on Sunday evenings, those two moments need very different music, and I should not have to go hunting for it each time.

TuneMate lets you describe your week in plain English, works out what your hobbies are and when they happen, and then, at the right moment, sends you a reminder with the right playlist attached.

Today I will show you what is built and working so far: how it understands a sentence, how it picks music, what the app looks like, how it is put together, and the numbers we have measured.

---

## Slide 2 — What it does (about 1.5 minutes)

Let me start with the experience from the user's side.

*(Point to the cream card.)* You type a paragraph like this one: "I go running every morning around 6, and on Sunday evenings I like to sketch for a couple of hours." No forms, no dropdowns. Just how you would tell a friend.

*(Point to the orange chips.)* From that, the system pulls out two hobbies. Running, every day at six in the morning, tagged "energetic". Sketching, Sunday at six in the evening for two hours, tagged "calm-creative". Each one has an activity, a time window, and a mood.

Then there are three steps. **Type**, which you have just seen. **Review**: every hobby is shown back to you with its time and mood, and you can correct anything before it is saved. This is deliberate. The language processing will not be right every time, so a wrong guess never reaches the database without a human looking at it. And **Listen**: each hobby gets a thirty-track playlist tuned to its mood, and when the time window opens, a reminder arrives with a Play button.

---

## Slide 3 — How it reads a sentence (about 2 minutes)

This is the natural-language part, and it runs in four stages.

**Stage one, split.** The paragraph is broken into sentences using spaCy. Each sentence is processed on its own, and it keeps its original text, so the review screen can show you exactly where each hobby came from. It also means one strange sentence never breaks the rest of the paragraph.

**Stage two, find the activity.** First we check the sentence against a gazetteer, which is a list of 354 hobby terms I built, each already mapped to a mood. If nothing matches, we fall back to the dependency parse: we look for the verb the person is doing and the object attached to it. There are also filters. Words like "tea" or "class" are stop nouns. Light verbs like "have" or "do" on their own are ignored. And a phrase like "listening to music" is rejected, because music is what we recommend, not a hobby we schedule around.

**Stage three, pin the time.** We handle clock times, like "around 6", and part-of-day phrases, like "after dinner", using a window table, so "after dinner" becomes seven to nine in the evening. One detail that caused a real bug: "about two hours" used to be read as two o'clock. Now a number followed by a unit is always a duration, never a time. Times are stored as wall-clock in the user's own timezone, so a daylight-saving change does not shift anyone's reminders.

**Stage four, map the mood.** The sentence is turned into an embedding with a small sentence-transformer model, MiniLM, and compared by cosine similarity with seven mood descriptors. The threshold is 0.60. I chose it at the midpoint of the plateau, not at the single best point, so it is less sensitive to the exact sentences I tuned on.

---

## Slide 4 — How it picks music (about 2 minutes)

Now the recommendation side. This is content-based filtering, and it is deliberately simple so I can explain every decision it makes.

*(Left column.)* Every track is represented as a point in six dimensions: tempo, energy, valence, which is how positive it sounds, danceability, acousticness and instrumentalness. All six are scaled between zero and one.

*(Centre.)* Each of the seven moods has a target point in that same space. For a track, the score is one minus the distance between the mood's target and the track, divided by root six so it lands between zero and one. A score of one would be a perfect match. The playlist is the thirty highest-scoring tracks that pass the rules.

*(Right column.)* The rules run after scoring. A **genre filter**: each mood excludes genres that never fit it, so no metal in a calm playlist. An **artist cap** of three tracks per artist, so you do not get one band's whole album. **Playable first**: tracks with real audio are preferred when they exist. And **feedback drift**: a thumbs up or down moves the mood's target vector five percent of the way toward or away from that track. Five percent is small on purpose. The playlist learns, but it never jumps.

---

## Slide 5 — The app, end to end (about 1.5 minutes)

Here is the app itself. It is six screens.

**Sign in**, with email and password, and the session is a signed token. **Your week**, which is one text box where you describe your routine. **Review**, where each hobby, time and mood is editable before anything is saved. The system also counts how often people correct it, which is itself a quality measure. **Home**, with one card per hobby showing its next window and a Play button. **Playlist**, thirty tracks per hobby with thumbs up and down. And **Now playing**, which streams the track and records that the reminder was accepted.

*(Bottom row.)* The reminder logic is a gate that runs every five minutes. When a hobby's window opens, a reminder is sent only if it is not quiet hours, nothing is already playing, that hobby was not dismissed in the last hour, and the user is under the daily cap of six. Each check has a reason attached, so when a reminder is suppressed, the log says exactly why.

---

## Slide 6 — How it's built (about 1.5 minutes)

Briefly, how it is put together. Three layers, all in one repository.

The **client** is React with Vite. Six screens, plain fetch calls, no state library, because the app did not need one. It is an installable web app: it has a manifest, icons and a service worker, so it goes on a phone's home screen and receives push reminders.

The **API** is FastAPI in Python. Signed-token login with hashed passwords. Two separate endpoints, analyze and confirm, which is how the review step is enforced on the server, not just in the interface. Every error comes back in the same shape, so the client has one code path for failures. And the reminder tick runs every five minutes.

**Data and models.** SQLite with seven tables, all behind a single data-access module, so nothing else in the code touches storage directly. The catalogue is 4,764 tracks. The audio features came from a public Kaggle dataset, and the playable audio is borrowed from Jamendo, a free-licence music service, by matching each track to its nearest genre. Plus the 354-term gazetteer and the seven mood vectors.

Every layer is covered by the same test suite, and it runs automatically on every push.

---

## Slide 7 — Results so far (about 2 minutes)

Finally, the numbers, and I want to be careful about how they were produced.

I collected and annotated 200 sentences and split them. 141 were used for tuning: building the gazetteer, the window table and every threshold. The other 59 were sealed, with a hash, before any tuning began, and opened once, for this report. The figures on this slide are from that sealed set.

**Activity span F1 of 0.94** on exact match, against a target of 0.80. That means when the system picks out a hobby, it gets the exact words right 94 percent of the time, balancing precision and recall.

**94 percent of time windows** land within thirty minutes of the annotated time, against a target of 75 percent.

**100 percent mood accuracy**, against a target of 70. And I need to flag this one. *(Point to the caveat card.)* It is inflated. I wrote the gazetteer and I wrote the gold labels, so the two agree with each other more than they would with an independent annotator. It is reported as such, and the user study is what will give the honest version.

**1,767 playable tracks** out of 4,764, and every mood's playlist is fully streamable, thirty out of thirty.

Behind all of this there are 233 automated tests, all passing.

That is where the project stands today. The understanding, the recommendation and the app are built and measured. Thank you. I am happy to take questions.

---

## Likely questions and short answers

- **Why not use a large language model for extraction?** Cost, latency and explainability. This pipeline runs in milliseconds on a laptop, and every decision can be traced to a rule or a threshold, which matters for a review screen.
- **Why only 59 held-out sentences?** It is a final-year project with one annotator. The protocol, sealing before tuning, matters more than the size, and the report states the sample sizes next to every figure.
- **What happens if the extraction is wrong?** The review screen. Nothing is saved until the user confirms it, and corrections are counted as a metric.
- **Why six audio features?** They are the ones the public dataset provides for every track, and six dimensions are enough to separate the seven moods while staying explainable.
- **How does it learn?** Only through the feedback drift on the mood target. There is no model retraining; it is a controlled, small adjustment.
