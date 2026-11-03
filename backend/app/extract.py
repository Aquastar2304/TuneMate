"""Stage 2 of the NLP pipeline: pull the activity span out of a sentence.

Three layers, in the order section 4 of the documentation sets out:

1. **EntityRuler over the gazetteer.** Catches the ~350 listed hobbies.
   spaCy prefers the longest match, so `cook dinner` beats `cook`.
2. **Dependency fallback.** When nothing is listed, walk the parse for a
   gerund or a content verb with a direct object. This is what lets an
   unlisted hobby through.
3. **SBERT similarity filter.** Applied only to fallback candidates, since
   a gazetteer hit is already evidence. A candidate has to look like a
   hobby - measured against the gazetteer's own embeddings - or it is
   dropped and the sentence yields nothing.

Layer 3 is what makes the NONE rows work. Without it the fallback happily
returns `get up` for "I tend to get up around six".
"""

from __future__ import annotations

import functools
from dataclasses import dataclass

from . import gazetteer

SBERT_MODEL = "all-MiniLM-L6-v2"
SPACY_MODEL = "en_core_web_sm"

# Tuned jointly with MOOD_THRESHOLD on the tuning split only
# (scripts/tune_thresholds.py). The combined score plateaus from 0.55 to
# 0.80 within 0.002 - under one sentence in 141 - so this is the midpoint
# of that plateau rather than the grid's argmax, which would be fitting
# noise.
SIMILARITY_THRESHOLD = 0.60

# Verbs that carry no activity of their own. The fallback must not return
# these, or every "I tend to ..." sentence yields a bogus span.
LIGHT_VERBS = {
    "be", "have", "do", "get", "go", "come", "tend", "try", "like", "love",
    "enjoy", "prefer", "want", "need", "start", "begin", "keep", "stay",
    "make", "take", "put", "let", "seem", "feel", "find", "think", "know",
    "say", "tell", "use", "spend", "wake", "sleep", "look", "see", "watch",
    "help", "aid", "change", "set", "gain", "save", "forget", "can",
    "will", "may", "might", "must", "should", "would", "become", "give",
    "listen", "skip", "dress", "contact", "interest", "lie", "escape",
    "glance", "decide", "attempt", "release", "mean", "matter",
}

# Nouns the system must never soundtrack: the music itself is the output,
# not the activity. "I listen to relaxing music at night" names no hobby.
MEDIA_NOUNS = {"music", "song", "songs", "artist", "artists", "podcast",
               "podcasts", "radio", "playlist", "headphones"}

# Nouns that are routine scaffolding rather than hobbies.
STOP_NOUNS = {
    "day", "days", "time", "times", "morning", "afternoon", "evening",
    "night", "week", "weekend", "weekends", "month", "year", "hour",
    "hours", "minute", "minutes", "breakfast", "lunch", "dinner", "bed",
    "phone", "class", "classes", "college", "university", "school",
    "home", "house", "room", "city", "town", "family", "friends",
    "people", "mood", "music", "podcasts", "radio", "habits", "stress",
    "energy", "health", "things", "something", "anything", "nothing",
    "everything", "way", "sort", "kind", "bit", "lot", "pace", "plan",
    "objectives", "content", "skills", "foods", "food", "water", "tea",
    "coffee", "shower", "bus", "weather", "holiday", "holidays",
    "most", "some", "any", "glance", "cousins", "parents", "habits",
    "interests", "pressure", "periods", "members", "household", "intervals",
    # Singular forms too: the parser hands back lemmas, so a plural-only
    # entry here silently never matches.
    "cousin", "parent", "habit", "interest", "period", "member", "friend",
    "objective", "objectives", "podcast", "artist", "song", "skill",
    "interval", "novel",
}


def _is_stop_noun(token) -> bool:
    """Check lemma and surface form - spaCy lemmatises plurals."""
    return (token.lemma_.lower() in STOP_NOUNS
            or token.text.lower() in STOP_NOUNS)


@dataclass
class Extraction:
    """One activity found in one sentence."""

    span: str
    start_char: int
    end_char: int
    mood: str | None          # from the gazetteer; None when unlisted
    source: str               # "gazetteer" or "dependency"
    score: float              # 1.0 for a gazetteer hit, cosine otherwise
    sentence: str = ""

    def as_dict(self) -> dict:
        return {
            "activity": self.span,
            "mood": self.mood,
            "source": self.source,
            "score": round(self.score, 3),
            "sentence": self.sentence,
        }


class ActivityExtractor:
    def __init__(self, threshold: float = SIMILARITY_THRESHOLD,
                 use_sbert: bool = True) -> None:
        import spacy

        self.threshold = threshold
        self.nlp = spacy.load(SPACY_MODEL)

        ruler = self.nlp.add_pipe("entity_ruler", before="ner",
                                  config={"overwrite_ents": True})
        ruler.add_patterns([
            {"label": "HOBBY",
             "pattern": [{"LOWER": token} for token in term.split()]}
            for term in gazetteer.ALL_TERMS
        ])

        self._sbert = None
        self._prototypes = None
        if use_sbert:
            self._load_sbert()

    # ------------------------------------------------------------ SBERT
    def _load_sbert(self) -> None:
        from sentence_transformers import SentenceTransformer

        self._sbert = SentenceTransformer(SBERT_MODEL)
        # One embedding matrix over every gazetteer term. A candidate that
        # resembles none of them is not a hobby.
        self._prototypes = self._sbert.encode(
            gazetteer.ALL_TERMS, convert_to_tensor=True, show_progress_bar=False
        )

    def hobby_likeness(self, phrase: str) -> float:
        """Max cosine similarity between `phrase` and any gazetteer term."""
        if self._sbert is None:
            return 1.0
        from sentence_transformers import util

        embedding = self._sbert.encode(phrase, convert_to_tensor=True,
                                       show_progress_bar=False)
        return float(util.cos_sim(embedding, self._prototypes).max())

    # ------------------------------------------------------- the layers
    @staticmethod
    def _is_modifier_only(ent) -> bool:
        """True when the hit only describes a noun instead of naming an act.

        `relaxing music`, `cooking skills`, `gaming streams` - the word is
        there, but the sentence is not about doing it.
        """
        root = ent.root
        # `relaxing music` parses as pcomp of "to", not amod, so the
        # dependency label alone is not enough - look at what follows.
        nxt = root.doc[root.i + 1] if root.i + 1 < len(root.doc) else None
        if nxt is not None and nxt.lemma_.lower() in MEDIA_NOUNS:
            return True
        if root.dep_ in ("amod", "compound", "nmod") and root.head.i != root.i:
            return gazetteer.mood_for(root.head.lemma_.lower()) is None
        return False

    @staticmethod
    def _targets_media(ent) -> bool:
        """`exploring new music` - the object is the soundtrack, not a hobby."""
        for child in ent.root.children:
            if child.dep_ in ("dobj", "obj", "pobj") and \
                    child.lemma_.lower() in MEDIA_NOUNS:
                return True
        return False

    @staticmethod
    def _subordinate_depth(ent) -> int:
        """0 when the hit sits in the main clause, 1 when subordinate."""
        token = ent.root
        seen = 0
        while token.head.i != token.i and seen < 20:
            if token.dep_ in ("advcl", "pcomp", "prep", "relcl", "acl"):
                return 1
            token = token.head
            seen += 1
        return 0

    @classmethod
    def _gazetteer_span(cls, sent):
        hits = [e for e in sent.ents if e.label_ == "HOBBY"]
        usable = [e for e in hits
                  if not (cls._is_modifier_only(e) or cls._targets_media(e))]
        rejected = [(e.start_char, e.end_char) for e in hits if e not in usable]
        if not usable:
            return None, rejected
        # Main clause first, then earliest mention. Without the clause
        # test, "While traveling I often play mobile games" returns the
        # travelling rather than the games.
        usable.sort(key=lambda e: (cls._subordinate_depth(e), e.start_char))
        best = usable[0]
        return (best.start_char, best.end_char), rejected

    @staticmethod
    def _extend_with_object(doc, start: int, end: int) -> tuple[int, int]:
        """Pull in a direct object the gold spans would have kept.

        `cook` -> `cook dinner`, `take` -> `take photos`. Only when the
        object sits immediately after the span, so the result stays a
        contiguous quote from the sentence.
        """
        tokens = [t for t in doc if start <= t.idx < end]
        if not tokens:
            return start, end
        head = tokens[-1]
        if head.pos_ not in ("VERB", "AUX"):
            return start, end
        for child in head.children:
            if child.dep_ not in ("dobj", "obj", "prt"):
                continue
            subtree = list(child.subtree)
            first, last = subtree[0], subtree[-1]
            if first.idx < end:                       # already inside
                continue
            gap = doc.text[end:first.idx]
            if gap.strip():                           # not adjacent
                continue
            if child.lemma_.lower() in STOP_NOUNS or \
                    child.lemma_.lower() in MEDIA_NOUNS:
                continue
            # A bare object only. `read novels` yes; `read an entire novel`
            # no - the gold spans drop the determiner and its modifiers.
            if len(subtree) > 2 or any(t.pos_ == "DET" for t in subtree):
                continue
            return start, last.idx + len(last.text)
        return start, end

    def _dependency_candidate(self, sent) -> tuple[int, int] | None:
        """A gerund, or a content verb plus its object."""
        # Gerunds first: "I enjoy painting", "I have begun swimming".
        for token in sent:
            if token.tag_ == "VBG" and token.lemma_.lower() not in LIGHT_VERBS:
                return token.idx, token.idx + len(token.text)

        for token in sent:
            if token.pos_ != "VERB" or token.lemma_.lower() in LIGHT_VERBS:
                continue
            start = end = None
            for child in token.children:
                if child.dep_ in ("dobj", "obj"):
                    if _is_stop_noun(child):
                        continue
                    subtree = list(child.subtree)
                    start, end = token.idx, subtree[-1].idx + len(subtree[-1].text)
                    break
            if start is None:
                start, end = token.idx, token.idx + len(token.text)
            return start, end

        # Last resort: a content noun on its own ("Photography has become...").
        for token in sent:
            if token.pos_ in ("NOUN", "PROPN") and \
                    token.lemma_.lower() not in STOP_NOUNS:
                return token.idx, token.idx + len(token.text)
        return None

    # -------------------------------------------------------------- api
    def extract(self, text: str) -> list[Extraction]:
        """One Extraction per sentence that contains a hobby."""
        doc = self.nlp(text)
        found: list[Extraction] = []

        for sent in doc.sents:
            offsets, rejected = self._gazetteer_span(sent)
            source, score = "gazetteer", 1.0

            if offsets is None:
                offsets = self._dependency_candidate(sent)
                if offsets is None:
                    continue
                # A word already rejected as describing a noun must not
                # come back through the fallback: "cooking skills".
                if any(lo <= offsets[0] < hi for lo, hi in rejected):
                    continue
                source = "dependency"
                phrase = doc.text[offsets[0]:offsets[1]]
                score = self.hobby_likeness(phrase)
                if score < self.threshold:
                    continue          # not a hobby - the sentence yields none

            start, end = self._extend_with_object(doc, *offsets)
            span = doc.text[start:end].strip()
            if not span:
                continue

            found.append(Extraction(
                span=span,
                start_char=start,
                end_char=start + len(span),
                mood=gazetteer.mood_for(span) or gazetteer.mood_for(
                    doc.text[offsets[0]:offsets[1]]),
                source=source,
                score=score,
                sentence=sent.text.strip(),
            ))

        return found


@functools.lru_cache(maxsize=2)
def get_extractor(threshold: float = SIMILARITY_THRESHOLD,
                  use_sbert: bool = True) -> ActivityExtractor:
    """Cached extractor. Phase 7 loads this once at FastAPI startup -
    building it per request costs 3-8 seconds and makes a demo look broken."""
    return ActivityExtractor(threshold=threshold, use_sbert=use_sbert)
