# Annotation guidelines — TuneMate evaluation set

Two people annotate all 100 sentences **independently**, then reconcile. The
disagreement rate before reconciliation is itself a reportable number
(inter-annotator agreement), so do not discuss rows while annotating.

Read this whole page before you start. Most disagreement comes from two
annotators applying different unwritten rules, not from genuinely hard
sentences.

---

## 1. Collecting the sentences

Post exactly this in the group chat:

> Describe your daily routine and hobbies in two or three sentences.

Paste the replies into `backend/data/eval/responses.txt`, one reply per
paragraph with a blank line between people. Then:

```bash
cd backend
python scripts/make_annotation_sheet.py --target 100
```

**Do not record names, usernames or anything identifying.** The sheet is a
deliverable and goes into the repo. If a reply contains a name, edit it out.

Keep the messy phrasing. "gym ard 6ish" is more valuable than a sentence you
wrote yourself, because that is what the pipeline will actually meet.

---

## 2. The columns

| Column | What goes in it |
| --- | --- |
| `id` | Pre-filled. Do not change. |
| `sentence` | Pre-filled. Do not edit, not even typos. |
| `activity_span` | The hobby, **copied verbatim from the sentence** |
| `time_expression` | The time phrase, **copied verbatim** — blank if none |
| `days` | `DAILY`, or `MON;WED;FRI` |
| `start_time` | `HH:MM`, 24-hour — blank if no time expression |
| `end_time` | `HH:MM`, 24-hour |
| `mood` | One of the seven labels in section 5 below |
| `notes` | Anything you were unsure about. Free text. |

`activity_span` and `time_expression` must appear **character-for-character**
in the sentence. `scripts/check_annotations.py` rejects the row otherwise, and
span F1 is meaningless if the gold span cannot be located in its own sentence.

---

## 3. The activity span

**Mark the shortest span that names the hobby.**

| Sentence | Span | Not |
| --- | --- | --- |
| I go jogging early in the morning | `jogging` | `go jogging` |
| I read novels before sleeping | `read novels` | `read` |
| I code after dinner most days | `code` | `I code` |
| Gym at 6 every evening | `Gym` | `Gym at 6` |

Rules, in priority order:

1. **Exclude the verb of motion or intent**: `go`, `like to`, `try to`,
   `usually`, `love`. "I love painting" → `painting`.
2. **Include a direct object when it changes what music suits it**:
   `read novels` not `read`, because `read research papers` is a different
   mood. "Play football" → `football`, since `play` carries nothing.
3. **Never include the time expression** in the span.
4. **Keep the original case and spelling.** `Gym`, not `gym`.

### One hobby per row

If a sentence names two hobbies, annotate the **first** one and write the
second in `notes` as `also: <hobby>`. Sentences with two hobbies are a known
v1 limitation (section 14) — recording them gives the report a real number for
how often it happens.

### No hobby in the sentence

Write `NONE` in `activity_span` and leave every other column blank. These rows
matter: the pipeline must learn to return nothing rather than inventing a
hobby, and they are the only thing keeping precision honest.

"I wake up at 7 and check my phone" → `NONE`. Waking and phone-checking are
not hobbies.

---

## 4. The time expression and the window

Copy the time phrase verbatim into `time_expression`, then normalise it into
`start_time` / `end_time` using this table.

| Phrase | Window |
| --- | --- |
| early in the morning / early morning | 05:30–08:00 |
| morning | 07:00–11:00 |
| afternoon | 13:00–17:00 |
| evening | 17:00–20:00 |
| night | 21:00–23:30 |
| after dinner | 20:00–22:00 |
| before sleeping / before bed / prior to bed | 22:00–23:30 |
| before breakfast / prior to going to college | 06:00–08:00 |
| after college / once back from college / following university | 16:00–18:00 |
| lunch / during lunch | 12:00–14:00 |
| late in the evening / the later evening | 19:00–21:00 |
| late at night / until midnight | 22:30–00:30 |

The last five were added once the collected sentences turned out to use
phrases Appendix B does not cover. `app/temporal.py` holds the same table in
`WINDOWS` — change one and you must change the other, or the gold data and
the pipeline will disagree about the same phrase.

**An explicit clock time always wins over a fuzzy phrase.** Centre a one-hour
window on it: "at 6 every evening" → `17:30–18:30`.

**Bare numerals take the half of the day the surrounding word implies.**
"6 every evening" is 18:00, not 06:00. "6 in the morning" is 06:00. If nothing
disambiguates a bare numeral, use the reading a person would assume and write
your reasoning in `notes` — these rows are worth discussing in the report.

**Ranges are taken literally.** "between 7 and 9" → `07:00–09:00`.

**Vague frequency is not a time.** "whenever I get time", "most days", "often"
→ leave `time_expression`, `start_time` and `end_time` blank, keep `days` as
`DAILY`. Only fill a window when the sentence actually points at a time of day.

### Days

`DAILY` unless the sentence names days. "Sunday afternoons" → `SUN`.
"weekends" → `SAT;SUN`. "weekdays" → `MON;TUE;WED;THU;FRI`.
"most days", "usually" → still `DAILY`.

---

## 5. The mood label

Pick the mood for **the music that suits the activity**, not the mood the
person is in.

| Label | Use for | Examples |
| --- | --- | --- |
| `energetic` | High-intensity physical effort | jogging, gym, cycling, swimming, football, gaming |
| `focus` | Concentrated mental work | studying, coding, revision, reading research |
| `calm` | Restful, low-stimulation | meditation, yoga, reading, journaling, gardening, praying |
| `calm-creative` | Unhurried creative work | painting, sketching, writing, photography, pottery |
| `uplifting` | Cheerful everyday activity | cooking, baking, cleaning, chores, dancing, commuting |
| `melancholic` | Explicitly sad or reflective framing | "I listen to sad songs when it rains" |
| `neutral` | A real hobby that fits none of the above | — |

The seed mapping in Appendix A of the project documentation settles most rows.
Use it rather than your own instinct, so both annotators land on the same label.

### The two that get confused

`calm` vs `calm-creative`: ask whether the person is **making something**.
Reading is `calm`; writing is `calm-creative`. This pair is expected to be the
largest block in the confusion matrix, and that is a genuine finding worth a
paragraph in the discussion — not a mistake to annotate around.

Do not reach for `neutral` to avoid a hard call. If the activity is a hobby and
one of the five real labels is even slightly better than the rest, use it.
`neutral` is for hobbies the scheme genuinely does not cover.

---

## 6. Workflow

```bash
cd backend

# A and B annotate these two files independently
#   data/eval/annotations_A.csv
#   data/eval/annotations_B.csv

python scripts/check_annotations.py   # catches format mistakes in both
python scripts/agreement.py           # kappa + writes disagreements.csv
#   -> fill the reconciled_* columns of disagreements.csv together
python scripts/reconcile.py           # -> annotations_final.csv
python scripts/split_eval.py          # -> 70 tune / 30 holdout, holdout sealed
```

**Record the kappa from `agreement.py` before reconciling.** It only exists
once. Paste it into the report — a low figure is a finding about the task's
difficulty, not a failure, and reconciling first destroys the number forever.

After the split, the held-out 30 are sealed. `app.evalset.load_holdout()`
refuses to return them until `TUNEMATE_UNSEAL_HOLDOUT=1` is set, which should
not happen before phase 10. Tune every threshold in phases 3–5 against
`tune_split.csv` only.
