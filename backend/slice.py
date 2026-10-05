# slice.py
# The week-1 slice: the entire NLP contribution in miniature.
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
