"""The hobby gazetteer: ~350 surface forms mapped to the seven mood labels.

Grown from Appendix A of the project documentation. This replaces the
12-item keyword list in slice.py (section 4, stage 2): the terms here feed a
spaCy EntityRuler, and anything outside the list is caught by the dependency
fallback plus the SBERT similarity filter in app/extract.py.

Two rules keep the list honest:

* No bare term that is routine self-care or a bare noun the sentence may use
  incidentally - `tea`, `class`, `phone`, `breakfast`. Those produce false
  positives on the NONE rows, which are precisely the rows that keep
  precision measurable.
* Multi-word forms are listed in full (`cook dinner`, `visit my grandparents`)
  because the gold spans keep the direct object when it changes the music.
  The EntityRuler prefers the longest match, so the phrase wins over its head.
"""

from __future__ import annotations

# Order matters only for readability; matching is longest-first in spaCy.
TERMS: dict[str, list[str]] = {
    "energetic": [
        "jogging", "jog", "running", "run", "runs", "sprinting", "marathon",
        "gym", "workout", "workouts", "working out", "work out",
        "lifting", "weightlifting", "weight training", "exercise",
        "exercising", "cardio", "crossfit", "aerobics", "zumba", "pilates",
        "warm up", "warming up", "skipping", "jump rope", "training",
        "cycling", "cycle", "biking", "bike ride", "bike rides",
        "rides on my bike", "swimming", "swim", "football", "soccer",
        "cricket", "basketball", "badminton", "tennis", "table tennis",
        "volleyball", "hockey", "rugby", "baseball", "squash", "golf",
        "boxing", "kickboxing", "martial arts", "karate", "judo",
        "taekwondo", "wrestling", "fencing", "archery", "rowing",
        "kayaking", "canoeing", "sailing", "surfing", "skating",
        "skateboarding", "climbing", "rock climbing", "bouldering",
        "hiking", "trekking", "sports", "outdoor sports", "athletics",
        "gaming", "gaming session", "play games", "playing games",
        "video games", "online games", "mobile games", "strategy games",
        "action games", "new games", "playing new games", "esports",
    ],
    "focus": [
        "study", "studying", "studies", "revision", "revise", "revising",
        "revise notes", "revision plan", "homework", "coursework",
        "assignments", "assignment", "programming assignments",
        "lectures", "lecture", "preparing for class", "exam preparation",
        "past papers", "mock tests", "practice problems", "tutorial",
        "tutorials", "online course", "online courses", "lecture notes",
        "textbooks", "textbook", "notes", "library", "reading research", "research", "research papers", "thesis",
        "dissertation", "project work",
        "coding", "coding practice", "code", "programming",
        "programming related videos", "debugging", "debugging code",
        "development", "development tasks", "developing",
        "developing on the web", "software development", "web development",
        "writing code", "scripting", "algorithms", "problem solving",
        "machine learning", "data analysis", "try new software",
        "explore new AI products", "create small personal websites",
        "technology related hobbies", "concentrate", "concentration",
    ],
    "calm": [
        "reading", "read", "reads", "reading a book", "reading a novel",
        "read novels", "novel", "novels", "fiction", "non-fiction",
        "biographies", "biography", "poetry", "comics", "magazines",
        "newspapers", "read the newspapers", "online articles", "articles",
        "read online articles", "travel blogs", "read travel blogs",
        "bookstores", "visit bookstores",
        "meditation", "meditating", "meditate", "mindfulness", "yoga",
        "breathing exercises", "stretching", "praying", "prayer", "journaling", "journal", "diary",
        "jot down random thoughts", "gardening", "watering plants",
        "knitting", "sewing", "crochet", "embroidery",
        "relaxation", "relaxing", "resting", "nap",
        "walk", "walks", "walking", "long walk", "stroll", "strolling",
        "watch a movie", "watching a movie", "see a movie", "movies",
        "documentaries", "plan a trip", "bird watching", "stargazing",
        "puzzles", "crossword", "sudoku", "colouring", "gaming streams",
    ],
    "calm-creative": [
        "painting", "paint", "watercolor painting", "watercolour painting",
        "sketching", "sketch", "drawing", "draw", "doodling",
        "digital art", "art", "artwork", "illustration", "calligraphy", "graphic design",
        "photography", "take photos",
        "taking photos", "photos", "photo editing", "edit my photos",
        "videography", "create videos", "video editing", "animations",
        "create small animations", "create items", "creating on my laptop",
        "crafts", "craft", "pottery", "ceramics", "sculpting", "origami",
        "scrapbooking", "posters", "created posters", "model making",
        "woodworking", "jewellery making", "creative activities",
        "writing", "write", "creative writing", "write short stories",
        "short stories", "writing poetry", "blogging", "songwriting",
        "music production", "curating music lists", "playlists",
        "learning guitar", "guitar", "piano", "violin", "drums", "flute",
        "ukulele", "singing", "sing along", "playing an instrument",
        "composing", "explore unknown areas with my camera",
    ],
    "uplifting": [
        "cooking", "cook", "cooks", "cooking dinner", "cook dinner",
        "cook breakfast", "cook snacks", "cook desserts", "cooking videos",
        "baking", "bake", "bake cookies", "recipes", "try recipes",
        "trying a new recipe", "kitchen", "meal prep",
        "experimenting with various spices", "grilling", "barbecue",
        "make coffee", "assist my mother in the kitchen",
        "cleaning", "chores", "tidying", "laundry", "washing dishes",
        "errands", "shopping", "grocery shopping",
        "dancing", "dance", "karaoke",
        "commuting", "commute", "driving", "travelling", "traveling",
        "the bus", "catch the bus", "road trips", "exploring",
        "visit somewhere new", "visit family", "visit my grandparents",
        "visiting", "picnic",
        "hang out", "hang out with my friends", "hanging out",
        "meet friends", "meet friends for coffee",
        "meet up with school friends", "meeting friends", "socialising",
        "socializing", "chat", "chatting", "catching up", "outings",
        "gets together", "get together", "board games", "get lunch",
        "have tea with my family", "parties", "celebrations", "festivals",
        "contact my parents", "feed my dog", "walking the dog",
        "playing with my dog",
    ],
    "melancholic": [
        "sad songs", "reflecting", "reminiscing", "quiet reflection",
        "nostalgia",
    ],
    "neutral": [
        "hobbies", "pastime", "past time",
    ],
}

# term -> mood, used by the EntityRuler and by phase 5's mood mapper.
TERM_MOOD: dict[str, str] = {
    term.lower(): mood for mood, terms in TERMS.items() for term in terms
}

ALL_TERMS: list[str] = sorted(TERM_MOOD, key=len, reverse=True)


def mood_for(term: str) -> str | None:
    """Mood for an exact gazetteer term, or None if it is not listed."""
    return TERM_MOOD.get(term.lower().strip())


def size() -> int:
    return len(TERM_MOOD)
