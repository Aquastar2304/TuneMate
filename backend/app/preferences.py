"""Listener preferences: the reference lists and the rules around them.

Onboarding (TuneMate 2.0, phase 1) asks a listener about themselves and
their music. Every answer is one of a fixed set of keys, so the server can
validate it and later phases can match it against track metadata. The
lists live here, in one place, and are served to the client as-is by
GET /reference, so the onboarding screens and the validator can never
disagree about what a valid answer is.

Privacy rules (decided with the project owner, Phase 0, decision D1):
- Only an age *group* is asked for, never a date of birth.
- Under-18s may use the app, but India's DPDP Act 2023 restricts
  behavioural monitoring of children without verifiable parental consent,
  which TuneMate does not collect. So for the under-18 group behaviour-based
  personalisation is always off: listening is not recorded, and later
  recommendations use only the answers they gave.
"""

from __future__ import annotations

AGE_GROUPS: list[dict] = [
    {"key": "under_18", "label": "Under 18"},
    {"key": "18_24", "label": "18–24"},
    {"key": "25_34", "label": "25–34"},
    {"key": "35_44", "label": "35–44"},
    {"key": "45_54", "label": "45–54"},
    {"key": "55_plus", "label": "55+"},
]
MINOR_AGE_GROUP = "under_18"

COUNTRIES: list[dict] = [
    {"code": "IN", "label": "India"},
]

# ISO 3166-2:IN, current codes (2023 revision: IN-CG, IN-TG, IN-UK, IN-OD).
# 28 states and 8 union territories.
REGIONS: dict[str, list[dict]] = {
    "IN": [
        {"code": "IN-AP", "label": "Andhra Pradesh", "type": "state"},
        {"code": "IN-AR", "label": "Arunachal Pradesh", "type": "state"},
        {"code": "IN-AS", "label": "Assam", "type": "state"},
        {"code": "IN-BR", "label": "Bihar", "type": "state"},
        {"code": "IN-CG", "label": "Chhattisgarh", "type": "state"},
        {"code": "IN-GA", "label": "Goa", "type": "state"},
        {"code": "IN-GJ", "label": "Gujarat", "type": "state"},
        {"code": "IN-HR", "label": "Haryana", "type": "state"},
        {"code": "IN-HP", "label": "Himachal Pradesh", "type": "state"},
        {"code": "IN-JH", "label": "Jharkhand", "type": "state"},
        {"code": "IN-KA", "label": "Karnataka", "type": "state"},
        {"code": "IN-KL", "label": "Kerala", "type": "state"},
        {"code": "IN-MP", "label": "Madhya Pradesh", "type": "state"},
        {"code": "IN-MH", "label": "Maharashtra", "type": "state"},
        {"code": "IN-MN", "label": "Manipur", "type": "state"},
        {"code": "IN-ML", "label": "Meghalaya", "type": "state"},
        {"code": "IN-MZ", "label": "Mizoram", "type": "state"},
        {"code": "IN-NL", "label": "Nagaland", "type": "state"},
        {"code": "IN-OD", "label": "Odisha", "type": "state"},
        {"code": "IN-PB", "label": "Punjab", "type": "state"},
        {"code": "IN-RJ", "label": "Rajasthan", "type": "state"},
        {"code": "IN-SK", "label": "Sikkim", "type": "state"},
        {"code": "IN-TN", "label": "Tamil Nadu", "type": "state"},
        {"code": "IN-TG", "label": "Telangana", "type": "state"},
        {"code": "IN-TR", "label": "Tripura", "type": "state"},
        {"code": "IN-UP", "label": "Uttar Pradesh", "type": "state"},
        {"code": "IN-UK", "label": "Uttarakhand", "type": "state"},
        {"code": "IN-WB", "label": "West Bengal", "type": "state"},
        {"code": "IN-AN", "label": "Andaman and Nicobar Islands", "type": "union_territory"},
        {"code": "IN-CH", "label": "Chandigarh", "type": "union_territory"},
        {"code": "IN-DH", "label": "Dadra and Nagar Haveli and Daman and Diu",
         "type": "union_territory"},
        {"code": "IN-DL", "label": "Delhi", "type": "union_territory"},
        {"code": "IN-JK", "label": "Jammu and Kashmir", "type": "union_territory"},
        {"code": "IN-LA", "label": "Ladakh", "type": "union_territory"},
        {"code": "IN-LD", "label": "Lakshadweep", "type": "union_territory"},
        {"code": "IN-PY", "label": "Puducherry", "type": "union_territory"},
    ],
}

# The 22 languages of the Eighth Schedule, plus English and "no lyrics".
# ISO 639-1 where one exists, otherwise ISO 639-2/3.
LANGUAGES: list[dict] = [
    {"code": "as", "label": "Assamese", "native": "অসমীয়া"},
    {"code": "bn", "label": "Bengali", "native": "বাংলা"},
    {"code": "brx", "label": "Bodo", "native": "बड़ो"},
    {"code": "doi", "label": "Dogri", "native": "डोगरी"},
    {"code": "en", "label": "English", "native": "English"},
    {"code": "gu", "label": "Gujarati", "native": "ગુજરાતી"},
    {"code": "hi", "label": "Hindi", "native": "हिन्दी"},
    {"code": "kn", "label": "Kannada", "native": "ಕನ್ನಡ"},
    {"code": "ks", "label": "Kashmiri", "native": "کٲشُر"},
    {"code": "kok", "label": "Konkani", "native": "कोंकणी"},
    {"code": "mai", "label": "Maithili", "native": "मैथिली"},
    {"code": "ml", "label": "Malayalam", "native": "മലയാളം"},
    {"code": "mni", "label": "Manipuri", "native": "ꯃꯤꯇꯩꯂꯣꯟ"},
    {"code": "mr", "label": "Marathi", "native": "मराठी"},
    {"code": "ne", "label": "Nepali", "native": "नेपाली"},
    {"code": "or", "label": "Odia", "native": "ଓଡ଼ିଆ"},
    {"code": "pa", "label": "Punjabi", "native": "ਪੰਜਾਬੀ"},
    {"code": "sa", "label": "Sanskrit", "native": "संस्कृतम्"},
    {"code": "sat", "label": "Santali", "native": "ᱥᱟᱱᱛᱟᱲᱤ"},
    {"code": "sd", "label": "Sindhi", "native": "سنڌي"},
    {"code": "ta", "label": "Tamil", "native": "தமிழ்"},
    {"code": "te", "label": "Telugu", "native": "తెలుగు"},
    {"code": "ur", "label": "Urdu", "native": "اردو"},
    {"code": "zxx", "label": "Instrumental (no lyrics)", "native": ""},
]

# Genre keys as they appear in the catalogue's `genre` column, so a later
# phase can match them directly.
GENRES: list[dict] = [
    {"key": "pop", "label": "Pop"},
    {"key": "rock", "label": "Rock"},
    {"key": "hip-hop", "label": "Hip-hop"},
    {"key": "electronic", "label": "Electronic"},
    {"key": "indie", "label": "Indie"},
    {"key": "folk", "label": "Folk"},
    {"key": "classical", "label": "Classical"},
    {"key": "jazz", "label": "Jazz"},
    {"key": "r-n-b", "label": "R&B"},
    {"key": "chill", "label": "Chill"},
    {"key": "ambient", "label": "Ambient"},
    {"key": "house", "label": "House"},
    {"key": "dance", "label": "Dance"},
    {"key": "metal", "label": "Metal"},
    {"key": "blues", "label": "Blues"},
    {"key": "funk", "label": "Funk"},
    {"key": "reggae", "label": "Reggae"},
    {"key": "latin", "label": "Latin"},
    {"key": "world-music", "label": "World"},
    {"key": "filmscore", "label": "Film score"},
    {"key": "gospel", "label": "Gospel"},
    {"key": "country", "label": "Country"},
]

REGIONAL_STYLES: list[dict] = [
    {"key": "folk", "label": "Folk"},
    {"key": "classical", "label": "Classical"},
    {"key": "devotional", "label": "Devotional"},
    {"key": "traditional", "label": "Traditional"},
    {"key": "regional_pop", "label": "Regional pop"},
    {"key": "indie", "label": "Indie"},
    {"key": "instrumental", "label": "Instrumental"},
    {"key": "modern_regional", "label": "Modern regional"},
]

LISTENING_TIMES: list[dict] = [
    {"key": "morning", "label": "Morning"},
    {"key": "afternoon", "label": "Afternoon"},
    {"key": "evening", "label": "Evening"},
    {"key": "late_night", "label": "Late night"},
]

LISTENING_CONTEXTS: list[dict] = [
    {"key": "study", "label": "Study"},
    {"key": "workout", "label": "Workout"},
    {"key": "relax", "label": "Relaxation"},
    {"key": "travel", "label": "Travel"},
]

# Limits on list answers, so one request cannot store an unbounded blob.
MAX_ARTISTS = 20
MAX_ARTIST_LENGTH = 80
MAX_CITY_LENGTH = 80
ONBOARDING_STEPS = 4

AGE_KEYS = frozenset(a["key"] for a in AGE_GROUPS)
COUNTRY_CODES = frozenset(c["code"] for c in COUNTRIES)
REGION_CODES = frozenset(r["code"] for rows in REGIONS.values() for r in rows)
LANGUAGE_CODES = frozenset(l["code"] for l in LANGUAGES)
GENRE_KEYS = frozenset(g["key"] for g in GENRES)
STYLE_KEYS = frozenset(s["key"] for s in REGIONAL_STYLES)
TIME_KEYS = frozenset(t["key"] for t in LISTENING_TIMES)
CONTEXT_KEYS = frozenset(c["key"] for c in LISTENING_CONTEXTS)


def reference() -> dict:
    """Everything the onboarding screens need, in one payload."""
    return {
        "age_groups": AGE_GROUPS,
        "countries": COUNTRIES,
        "regions": REGIONS,
        "languages": LANGUAGES,
        "genres": GENRES,
        "regional_styles": REGIONAL_STYLES,
        "listening_times": LISTENING_TIMES,
        "listening_contexts": LISTENING_CONTEXTS,
        "onboarding_steps": ONBOARDING_STEPS,
    }


def region_country(code: str) -> str | None:
    """'IN-KA' -> 'IN', or None for an unknown code."""
    for country, rows in REGIONS.items():
        if any(r["code"] == code for r in rows):
            return country
    return None


def personalisation_effective(prefs: dict | None) -> bool:
    """Whether listening behaviour may be recorded and used for this person.

    Off when they turned it off, and always off for the under-18 group.
    A listener with no preferences saved yet has it on, as before 2.0.
    """
    if not prefs:
        return True
    if prefs.get("age_group") == MINOR_AGE_GROUP:
        return False
    return bool(prefs.get("personalisation_on", 1))


def locked_reason(prefs: dict | None) -> str | None:
    """Why personalisation cannot be switched on, if it cannot."""
    if prefs and prefs.get("age_group") == MINOR_AGE_GROUP:
        return "minor"
    return None
