# TuneMate — evaluation report

Generated 2026-11-03 by `backend/scripts/evaluate.py`. Every figure here is reproducible from the repository.

## How to read this

The **tuning split** is what the gazetteer, the window table and every threshold were built against, so its numbers are optimistic by construction. The **held-out split** was sealed before any tuning began and opened once, for this report. The honest figure is the held-out one; the gap between them is the cost of fitting to a development set, and is itself a result.

## 1. NLP metrics

### Tuning split

141 sentences — 115 with a gold hobby, 26 with none.

| Metric | Precision | Recall | F1 | Target |
| --- | --- | --- | --- | --- |
| Activity span, exact | 0.949 | 0.965 | **0.957** | > 0.80 |
| Activity span, partial | 0.966 | 0.983 | **0.974** | > 0.90 |

| Metric | Value | n | Target |
| --- | --- | --- | --- |
| Temporal window within ±30 min | **100.0%** | 33 | > 75% |
| Mood accuracy | **95.6%** | 114 | > 70% |
| Correctly returned nothing (NONE rows) | **88.5%** | 26 | — |

### Held-out split — the reportable figures

59 sentences — 48 with a gold hobby, 11 with none.

| Metric | Precision | Recall | F1 | Target |
| --- | --- | --- | --- | --- |
| Activity span, exact | 0.920 | 0.958 | **0.939** | > 0.80 |
| Activity span, partial | 0.960 | 1.000 | **0.980** | > 0.90 |

| Metric | Value | n | Target |
| --- | --- | --- | --- |
| Temporal window within ±30 min | **94.4%** | 18 | > 75% |
| Mood accuracy | **100.0%** | 48 | > 70% |
| Correctly returned nothing (NONE rows) | **81.8%** | 11 | — |

### The gap

| Metric | Tuning | Held out | Change |
| --- | --- | --- | --- |
| Span F1, exact | 0.957 | 0.939 | -0.018 |
| Span F1, partial | 0.974 | 0.980 | +0.005 |
| Temporal ±30 min | 100.0% | 94.4% | -5.6% |
| Mood accuracy | 95.6% | 100.0% | +4.4% |
| NONE rows correct | 88.5% | 81.8% | -6.6% |

## 2. Mood confusion matrix

Held-out split.

| gold \ predicted | energetic | focus | calm | calm-creative | uplifting |
| --- | --- | --- | --- | --- | --- |
| **energetic** | 10 | · | · | · | · |
| **focus** | · | 10 | · | · | · |
| **calm** | · | · | 8 | · | · |
| **calm-creative** | · | · | · | 7 | · |
| **uplifting** | · | · | · | · | 13 |

## 3. Recommendation metrics

Catalogue: 4764 tracks, 1767 playable (37.1%).

| Mood | Tracks | Mean score | Intra-list diversity | Distinct artists | Playable |
| --- | --- | --- | --- | --- | --- |
| calm | 30 | 0.794 | 0.415 | 25 | 30/30 |
| calm-creative | 30 | 0.750 | 0.692 | 23 | 30/30 |
| energetic | 30 | 0.901 | 0.268 | 26 | 30/30 |
| focus | 30 | 0.760 | 0.468 | 23 | 30/30 |
| melancholic | 30 | 0.821 | 0.489 | 24 | 30/30 |
| neutral | 30 | 0.831 | 0.378 | 26 | 30/30 |
| uplifting | 30 | 0.891 | 0.298 | 25 | 30/30 |

Catalogue coverage at 30 tracks per mood: **4.1%**.

Precision@10 needs human judgement and is not computed here — see `docs/user-study.md`.

## 4. Notification log

4 rows logged.

| Status | Count |
| --- | --- |
| suppressed | 3 |
| sent | 1 |

| Suppression reason | Count |
| --- | --- |
| quiet_hours | 3 |

No notification responses recorded yet. The acceptance rate is the headline user-satisfaction metric and comes from the user study.

## 5. Error analysis

Every disagreement on the held-out split.

| Row | Kind | Gold | Predicted | Sentence |
| --- | --- | --- | --- | --- |
| s013 | window | `06:00-08:00` | `(none)` | I typically spend the first 30 minutes of the day preparing for class. |
| s028 | span | `studying` | `studying far more` | As exams approach I typically find myself studying far more. |
| s155 | span | `cooking` | `cooking myself` | I tend to prefer cooking myself over ordering outside food. |
| s157 | false positive | `(none)` | `recipes` | The majority of my recipes where gained from my mother. |
| s158 | false positive | `(none)` | `travelling` | I find it interesting to try a variety of foods when travelling. |

Counts by kind: span (2), false positive (2), window (1)

## 6. Threats to validity

- **The evaluation set was annotated with model assistance** and reviewed by the author, so the κ reported in phase 2 is annotation consistency between two passes, not inter-annotator agreement between two people.
- **The gazetteer and the window table were written by the same author as the gold labels**, so agreement between system and gold is higher than it would be against an independent annotator.
- **The temporal metric rests on a minority of rows** — only the sentences that state a time are scored.
- **Audio features for Jamendo tracks are borrowed**, not computed, by nearest genre and duration match (section 7).

