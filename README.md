# TuneMate

A hobby-aware music recommendation and reminder system using NLP.
Type a paragraph about your routine; get the right playlist at the right time.

Full specification: [`TuneMate-Project-Documentation.md`](TuneMate-Project-Documentation.md)

## Status

| Phase | Weeks | Tier | State |
| --- | --- | --- | --- |
| 1. Setup and data | 1–2 | T1 | **done** |
| 2. Evaluation set | 2 | T1 | ✅ done — 200 annotated, 141/59 split |
| 3. Activity extraction | 3–4 | T1 | ✅ done |
| 4. Temporal normalisation | 5–6 | T1 | ✅ done |
| 5. Mood mapping and tuning | 7 | T1 | ✅ done |
| 6. Recommender | 7–8 | T2 | ✅ done |
| 7. Backend API | 8–10 | T2 | ✅ done |
| 8. Web client (PWA) | 10–13 | T2 | ✅ done |
| 9. Scheduler, push, deployment | 13–16 | T2 | ✅ done — **T2 complete** |
| 10. Evaluation, study, report | 15–18 | T3 | ✅ evaluation done — study instruments ready |

## Tier 1 is complete

Text in, structured hobbies out. Measured on the tuning split only:

| Stage | Metric | Result | Target |
| --- | --- | --- | --- |
| Activity extraction | span F1, exact | **0.957** | > 0.80 |
| Activity extraction | span F1, partial | **0.974** | > 0.90 |
| Temporal normalisation | window within ±30 min | **100%** (33 rows) | > 75% |
| Mood assignment | accuracy vs human label | **95.7%** | > 70% |

```bash
cd backend
python -c "from app.pipeline import Pipeline; [print(h.as_dict()) for h in Pipeline().analyze('I go jogging early in the morning. Gym at 6 every evening.')]"
```

These are tuning-split figures and are optimistic by construction — the
gazetteer, the window table and the gold annotations were built together.
The held-out 59 sentences stay sealed until phase 10, and the gap between
the two is itself a result worth reporting.

## Setup

Python **3.11** (spaCy 3.7 has no wheels for 3.13 yet).

```bash
cd backend

# 1. virtualenv  -- keep it OUTSIDE the OneDrive folder; torch is ~1 GB and
#    OneDrive will sync every file of it and lock files mid-install.
python -m venv ~/.venvs/tunemate          # Windows: py -3.11 -m venv %USERPROFILE%\.venvs\tunemate
source ~/.venvs/tunemate/bin/activate     # Windows: %USERPROFILE%\.venvs\tunemate\Scripts\activate

# 2. dependencies -- CPU torch first, or pip pulls the 2.5 GB CUDA build
pip install torch --index-url https://download.pytorch.org/whl/cpu
pip install -r requirements.txt

# 3. spaCy model
python -m spacy download en_core_web_sm
#    If that fails (GitHub release assets are blocked on some networks),
#    install the same official wheel from Hugging Face instead:
#    pip install https://huggingface.co/spacy/en_core_web_sm/resolve/main/en_core_web_sm-any-py3-none-any.whl

# 4. config
cp .env.example .env     # fill in JAMENDO_CLIENT_ID; the rest can wait

# 5. database + catalogue
python scripts/init_db.py
python scripts/ingest_tracks.py --limit 3000
python scripts/ingest_jamendo.py --limit 600

# 6. check
python scripts/verify_phase1.py
```

## Running the API

```bash
cd backend
uvicorn app.main:app --reload --port 8000
```

Swagger at <http://localhost:8000/docs>, liveness at `/health`. The models
load once in the lifespan handler — loading them per request costs 3–8
seconds and makes a live demo look broken.

The whole flow works with no client at all: `POST /api/v1/hobbies/analyze`
returns structured hobbies and saves nothing, then
`POST /api/v1/hobbies/confirm` persists the reviewed version and builds a
playlist for each hobby. That split means a wrong extraction never reaches
the database, and every correction becomes labelled data.

The SBERT model (`all-MiniLM-L6-v2`, ~80 MB) downloads on first run and caches
to `~/.cache/huggingface`.

## The week-1 slice

```bash
python slice.py
```

The entire NLP contribution in miniature — 40 lines, text in, hobbies with
moods and time windows out. Expected output:

```
{'activity': 'jogging',  'mood': 'energetic', 'start': '05:30', 'end': '08:00', ...}
{'activity': 'study',    'mood': 'focus',     'start': '21:00', 'end': '23:30', ...}
{'activity': 'painting', 'mood': 'creative',  'start': '13:00', 'end': '17:00', ...}
```

Phases 3–5 grow each piece: the keyword list becomes a spaCy `EntityRuler` plus
a dependency fallback, `WINDOWS` gains clock-time handling, and the mood match
gains a confidence threshold.

## Layout

```
backend/
  slice.py              week-1 NLP slice (section 2)
  requirements.txt
  .env.example          copy to .env; .env is gitignored
  app/
    config.py           environment variables, paths
    db.py               the only module that touches storage
    schema.sql          7 tables, mirrors section 7
  scripts/
    init_db.py          create the database (--reset to start over)
    ingest_tracks.py    clean the dataset CSV into the tracks table
    verify_phase1.py    phase 1 exit gate
  app/
    evalset.py          evaluation-set schema, validation, sealed splits
  scripts/
    make_annotation_sheet.py  responses.txt -> blank sheets for A and B
    check_annotations.py      format validation
    agreement.py              Cohen's kappa + disagreements.csv
    reconcile.py              merge into the gold set
    split_eval.py             70/30 split, seals the holdout
  tests/                pytest; run with `pytest` from backend/
  data/raw/             dataset CSV lives here (gitignored)
  data/eval/            the evaluation set
docs/
  annotation-guidelines.md    read before annotating
```

## Data

**Features from the Spotify Tracks dataset, audio from Jamendo** (section 7).
The dataset ships all six audio features but no playable audio; Jamendo is
Creative Commons and streams full tracks on a free key. Phase 6 bridges the two
by nearest genre + duration match.

The catalogue is a genre-stratified 3,000-track sample of the 114k dataset, not
the full set: it loads instantly, fits a free-tier database, and makes tests
fast. Nothing in the design changes if you scale it up later.

Source: [maharshipandya/spotify-tracks-dataset](https://huggingface.co/datasets/maharshipandya/spotify-tracks-dataset)
(BSD; the same dataset as the Kaggle listing, mirrored by its author).
`data/raw/` is gitignored — each person downloads it once.

Feature vector order, everywhere in the codebase:

```
[tempo_n, energy, valence, danceability, acousticness, instrumentalness]
```

`tempo_n` is `bpm / 250`, so all six dimensions share the 0–1 scale. Without
that normalisation tempo dominates the Euclidean distance and every other
feature becomes noise.

## Evaluation set

100 real routine descriptions, annotated by two people independently and split
70 tuning / 30 held out. Everything downstream is measured against it, so it
gets built before the pipeline, not after.

Read [`docs/annotation-guidelines.md`](docs/annotation-guidelines.md) first —
most disagreement between annotators comes from unwritten rules, not hard
sentences.

```bash
cd backend
cp data/eval/responses.example.txt data/eval/responses.txt
#   paste the replies from your group chat into responses.txt, names stripped

python scripts/make_annotation_sheet.py --target 100
#   -> annotations_A.csv and annotations_B.csv, identical and blank

#   A and B now annotate independently, without discussing rows

python scripts/check_annotations.py   # format errors in both sheets
python scripts/agreement.py           # kappa + writes disagreements.csv
#   -> fill the reconciled_* columns together
python scripts/reconcile.py           # -> annotations_final.csv
python scripts/split_eval.py          # -> 70 tune / 30 holdout, sealed
```

**Write down the kappa from `agreement.py` before reconciling.** It exists
once; reconciling destroys it.

The held-out 30 are sealed after the split. `evalset.load_holdout()` raises
`HoldoutSealed` unless `TUNEMATE_UNSEAL_HOLDOUT=1` is set, which should not
happen before phase 10 — tuning thresholds against the set you report accuracy
for invalidates the number, and examiners ask.

`data/eval/responses.txt` is gitignored: raw replies stay on your machine, the
annotated sheets are what gets committed.

## Web client

```bash
cd frontend
npm install
npm run dev
```

Opens on <http://localhost:5173> and proxies `/api` to the backend on
port 8000, so the browser sees one origin and CORS never comes into it
during development.

Six screens: hobby input, **extraction review**, home, playlist, a
persistent now-playing bar, and sign-in. The review screen is the one that
matters — it shows exactly what the model understood, lets the user correct
it, and prints the source sentence under each card so you can see which
part of the paragraph produced which hobby.

Playback is live: 1,767 of the catalogue's tracks stream from Jamendo, and
the recommender prefers them, so every generated playlist is 30/30 playable.

## Notifications and deployment

The scheduler compares each user's **local wall clock** against their stored
window — never a UTC timestamp, so a hobby survives travel and DST. An
external cron hits the guarded tick endpoint every 5 minutes, which both
runs the scheduler and keeps a free-tier container awake:

```bash
curl -X POST http://localhost:8000/api/v1/internal/tick      -H "X-Tick-Secret: $INTERNAL_TICK_SECRET"
```

Generate the Web Push keys once with `python scripts/make_vapid_keys.py`.
Full instructions, including the pre-submission checklist:
[docs/deployment.md](docs/deployment.md).

## Evaluation

The held-out split was sealed before any tuning and opened once, for the
final run. Reportable figures, on 59 sentences the system had never seen:

| Metric | Held out | Target |
| --- | --- | --- |
| Activity span F1, exact | **0.939** | > 0.80 |
| Activity span F1, partial | **0.980** | > 0.90 |
| Temporal window within ±30 min | **94.4%** | > 75% |
| Mood accuracy | **100%** | > 70% |

Full report, confusion matrix, per-row error analysis and threats to
validity: [docs/evaluation-report.md](docs/evaluation-report.md).

```bash
cd backend
python scripts/evaluate.py --skip-holdout        # tuning split, seal intact
TUNEMATE_UNSEAL_HOLDOUT=1 python scripts/evaluate.py --out ../docs/evaluation-report.md
```

Precision@10 and the notification acceptance rate need human judgement.
The protocol, consent form and SUS questionnaire are in
[docs/user-study.md](docs/user-study.md); `scripts/score_study.py` turns
the filled sheets into numbers. Findings worth writing up are collected in
[docs/report-notes.md](docs/report-notes.md).

## Tests

```bash
cd backend && pytest
```
