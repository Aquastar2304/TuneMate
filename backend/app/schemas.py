"""Request and response models for the API (section 9).

`days` is a JSON array here - `["DAILY"]`, `["MON","WED"]` - matching the
documented response shape, while the database stores the same value as
JSON text in one column.
"""

from __future__ import annotations

from datetime import datetime
from typing import Literal

import re

from pydantic import BaseModel, EmailStr, Field, field_validator

from . import preferences as prefs_ref
from .evalset import MOOD_LABELS, WEEKDAYS

CLOCK = r"^([01]\d|2[0-3]):[0-5]\d$"
DAY_VALUES = set(WEEKDAYS) | {"DAILY"}


def _check_mood(value: str) -> str:
    if value not in MOOD_LABELS:
        raise ValueError(f"mood must be one of: {', '.join(MOOD_LABELS)}")
    return value


def _check_clock(value: str | None) -> str | None:
    if value in (None, ""):
        return None
    if not re.match(CLOCK, value):
        raise ValueError("time must be HH:MM in 24-hour clock")
    return value


def _check_days(value: list[str]) -> list[str]:
    unknown = [d for d in value if d not in DAY_VALUES]
    if unknown:
        raise ValueError(f"unknown days: {', '.join(unknown)}")
    return value or ["DAILY"]


# ----------------------------------------------------------------- auth
class RegisterRequest(BaseModel):
    email: EmailStr
    password: str = Field(min_length=8, max_length=128)
    display_name: str = Field(min_length=1, max_length=80)
    timezone: str = "Asia/Kolkata"          # IANA name


class LoginRequest(BaseModel):
    email: EmailStr
    password: str


class UserOut(BaseModel):
    id: int
    email: str
    display_name: str | None = None
    timezone: str
    # When the account was made, for the profile page.
    created_at: str | None = None
    # A verified phone for signing in by text or call, if one is added.
    phone: str | None = None
    # The profile picture as a data URL, or None for the initials avatar.
    avatar: str | None = None
    # Whether the server holds a web push subscription for this account.
    # (The phone app's own reminders do not need one.)
    push_enabled: bool = False
    # Whether first-run onboarding is finished (or was skipped). The client
    # shows onboarding until it is.
    onboarding_completed: bool = False


class UserUpdate(BaseModel):
    """What a listener may change about themselves from the profile page.

    Email and password are deliberately absent: changing those needs a
    confirmation flow this project does not have.
    """

    display_name: str | None = Field(default=None, min_length=1, max_length=80)
    timezone: str | None = Field(default=None, min_length=1, max_length=64)

    @field_validator("display_name")
    @classmethod
    def trimmed_name(cls, value: str | None) -> str | None:
        if value is None:
            return None
        value = value.strip()
        if not value:
            raise ValueError("display_name cannot be blank")
        return value

    @field_validator("timezone")
    @classmethod
    def real_timezone(cls, value: str | None) -> str | None:
        if value is None:
            return None
        from zoneinfo import ZoneInfo, ZoneInfoNotFoundError
        try:
            ZoneInfo(value)
        except (ZoneInfoNotFoundError, ValueError):
            raise ValueError(f"unknown timezone: {value}")
        return value


class TokenResponse(BaseModel):
    access_token: str
    token_type: str = "bearer"
    user: UserOut


class SignupStarted(BaseModel):
    """The answer to POST /auth/register/start.

    With email verification on, a code has been sent and the client asks
    for it. With it off, the account already exists and the token is here.
    """

    verification_required: bool
    email: str
    expires_in: int | None = None       # seconds the code stays valid
    resend_after: int | None = None     # seconds before another code
    access_token: str | None = None
    token_type: str = "bearer"
    user: UserOut | None = None


class VerifyRequest(BaseModel):
    email: EmailStr
    code: str = Field(min_length=6, max_length=6, pattern=r"^[0-9]{6}$")


class ResendRequest(BaseModel):
    email: EmailStr


class AuthMethods(BaseModel):
    """What this server can do, so the sign-in screen offers only that."""

    password: bool = True
    email_code: bool
    phone_code: bool


class CodeStart(BaseModel):
    """Ask for a sign-in code: by email, or to a phone by text or call."""

    channel: Literal["email", "sms", "call"]
    email: EmailStr | None = None
    phone: str | None = Field(default=None, max_length=24)


class CodeSent(BaseModel):
    channel: str
    sent_to: str                      # masked: a***@gmail.com, +91 ***** 43210
    resend_after: int
    expires_in: int


class CodeVerify(BaseModel):
    email: EmailStr | None = None
    phone: str | None = Field(default=None, max_length=24)
    code: str = Field(min_length=4, max_length=10, pattern=r"^[0-9]+$")


class PhoneStart(BaseModel):
    phone: str = Field(max_length=24)
    channel: Literal["sms", "call"] = "sms"


class PhoneVerify(BaseModel):
    phone: str = Field(max_length=24)
    code: str = Field(min_length=4, max_length=10, pattern=r"^[0-9]+$")


class PushSubscriptionRequest(BaseModel):
    # The browser's PushSubscription, or None to turn web reminders off.
    subscription: dict | None = None


# -------------------------------------------------------------- hobbies
class HobbyIn(BaseModel):
    """One hobby as the review screen sends it back, user edits included."""

    activity: str = Field(min_length=1, max_length=120)
    mood: str
    confidence: float = 1.0
    days: list[str] = Field(default_factory=lambda: ["DAILY"])
    start_time: str | None = None
    end_time: str | None = None
    source_sentence: str = ""
    notifications_on: bool = True

    _mood = field_validator("mood")(_check_mood)
    _days = field_validator("days")(_check_days)
    _clock = field_validator("start_time", "end_time")(_check_clock)


class HobbyOut(BaseModel):
    id: int | None = None
    activity: str
    mood: str
    confidence: float
    days: list[str]
    start_time: str | None = None
    end_time: str | None = None
    source_sentence: str = ""
    notifications_on: bool = True
    user_confirmed: bool = False


class HobbyPatch(BaseModel):
    activity: str | None = None
    mood: str | None = None
    days: list[str] | None = None
    start_time: str | None = None
    end_time: str | None = None
    notifications_on: bool | None = None

    _mood = field_validator("mood")(_check_mood)
    _clock = field_validator("start_time", "end_time")(_check_clock)


class AnalyzeRequest(BaseModel):
    text: str = Field(min_length=1, max_length=5000)


class AnalyzeResponse(BaseModel):
    hobbies: list[HobbyOut]
    unresolved: list[str] = Field(default_factory=list)
    processing_ms: int


class ConfirmRequest(BaseModel):
    hobbies: list[HobbyIn]
    raw_text: str | None = None


# ------------------------------------------------------------ playlists
class TrackOut(BaseModel):
    id: int
    title: str
    artist: str
    genre: str | None = None
    duration_ms: int | None = None
    audio_url: str | None = None
    cover_url: str | None = None
    # Stated outright rather than left for the client to infer from
    # audio_url: 63% of the catalogue carries features but no audio, and
    # such a row must never be offered as playable.
    playable: bool = False
    liked: bool = False
    # Where the audio comes from: jamendo or audius, for attribution.
    source: str | None = None
    # Only set where the listing carries it: liked_at on Liked Songs,
    # added_at inside a playlist, played_at on recently played.
    liked_at: str | None = None
    added_at: str | None = None
    played_at: str | None = None
    # Regional music (2.0): where the song is from and what it is, from the
    # reviewed catalogue, and the credit its licence requires. Empty / None
    # for the rest of the catalogue.
    languages: list[str] = []
    regions: list[str] = []
    styles: list[str] = []
    license: str | None = None
    # May the app keep a copy for offline listening, and if not, why not.
    downloadable: bool = False
    download_reason: str | None = None
    license_url: str | None = None
    attribution_url: str | None = None
    credit: str | None = None


class PlaylistOut(BaseModel):
    id: int
    hobby_id: int
    name: str
    track_count: int
    generated_at: str | None = None
    # The first song's artwork, used as the playlist cover.
    cover_url: str | None = None


class PlaylistDetail(PlaylistOut):
    tracks: list[TrackOut]


class ConfirmResponse(BaseModel):
    hobbies: list[HobbyOut]
    playlists: list[PlaylistOut]


# ======================================================== the library
# Hand-made playlists and liked songs, kept apart from the hobby
# playlists above so regenerating recommendations never touches them.
class TrackPage(BaseModel):
    """One page of the catalogue, with enough to page without guessing."""

    tracks: list[TrackOut]
    total: int
    limit: int
    offset: int


class GenreOut(BaseModel):
    genre: str
    track_count: int


class UserPlaylistCreate(BaseModel):
    name: str = Field(min_length=1, max_length=120)
    description: str | None = Field(default=None, max_length=500)
    track_ids: list[int] = Field(default_factory=list)


IMAGE_DATA_URL = r"^data:image/(jpeg|png|webp);base64,[A-Za-z0-9+/]+={0,2}$"


class UserPlaylistPatch(BaseModel):
    name: str | None = Field(default=None, min_length=1, max_length=120)
    description: str | None = Field(default=None, max_length=500)
    # A picture of the listener's own for the cover (a small data URL), or
    # "" to go back to the first song's artwork.
    cover_image: str | None = Field(default=None, max_length=400_000)

    @field_validator("cover_image")
    @classmethod
    def cover_is_an_image(cls, value: str | None) -> str | None:
        if value and not __import__("re").match(IMAGE_DATA_URL, value):
            raise ValueError("cover_image must be a JPEG, PNG or WebP data URL")
        return value


class AvatarIn(BaseModel):
    """A profile picture, already cropped square and shrunk by the client."""

    image: str = Field(min_length=32, max_length=400_000)

    @field_validator("image")
    @classmethod
    def is_an_image(cls, value: str) -> str:
        if not __import__("re").match(IMAGE_DATA_URL, value):
            raise ValueError("image must be a JPEG, PNG or WebP data URL")
        return value


class UserPlaylistOut(BaseModel):
    id: int
    name: str
    description: str | None = None
    cover_url: str | None = None
    track_count: int = 0
    created_at: str | None = None
    updated_at: str | None = None


class UserPlaylistDetail(UserPlaylistOut):
    tracks: list[TrackOut]
    # Only the owner ever receives this, so they can copy or revoke it.
    share_token: str | None = None


class ShareOut(BaseModel):
    token: str


class SharedPlaylistOut(BaseModel):
    """What a public link shows: the music, and the owner display name.

    Deliberately no email, no user id and no likes: a share link is read
    by people who are not signed in, and should reveal nothing else.
    """

    name: str
    description: str | None = None
    cover_url: str | None = None
    owner_name: str | None = None
    track_count: int
    tracks: list[TrackOut]


class TrackIds(BaseModel):
    """Used for adding tracks and for reordering them."""

    track_ids: list[int] = Field(min_length=1)


class SearchResults(BaseModel):
    """Grouped the way the client renders them.

    No album section: the catalogue has no album column, and inventing
    one would mean inventing data.
    """

    tracks: list[TrackOut]
    artists: list[str]
    genres: list[str]
    playlists: list[UserPlaylistOut]


# ------------------------------------------------------------- feedback
class TrackFeedback(BaseModel):
    track_id: int
    hobby_id: int | None = None
    event: str
    position_ms: int | None = None

    @field_validator("event")
    @classmethod
    def known_event(cls, value: str) -> str:
        allowed = {"like", "dislike", "skip", "complete"}
        if value not in allowed:
            raise ValueError(
                f"event must be one of: {', '.join(sorted(allowed))}")
        return value


class NotificationFeedback(BaseModel):
    hobby_id: int | None = None
    response: str

    @field_validator("response")
    @classmethod
    def known_response(cls, value: str) -> str:
        allowed = {"accepted", "dismissed", "ignored"}
        if value not in allowed:
            raise ValueError(
                f"response must be one of: {', '.join(sorted(allowed))}")
        return value


# ==================================================================
# TuneMate 2.0, phase 1: preferences and listening history
# ==================================================================
def _keys_from(allowed: frozenset[str], name: str):
    """A validator for a list answer: known keys only, duplicates dropped,
    the listener's order kept (the first language is the favourite)."""
    def check(value: list[str] | None) -> list[str] | None:
        if value is None:
            return None
        unknown = [v for v in value if v not in allowed]
        if unknown:
            raise ValueError(f"unknown {name}: {', '.join(map(str, unknown[:5]))}")
        return list(dict.fromkeys(value))
    return check


_LIST_CHECKS = {
    "languages": _keys_from(prefs_ref.LANGUAGE_CODES, "language"),
    "genres": _keys_from(prefs_ref.GENRE_KEYS, "genre"),
    "regional_styles": _keys_from(prefs_ref.STYLE_KEYS, "regional style"),
    "listening_times": _keys_from(prefs_ref.TIME_KEYS, "listening time"),
    "listening_contexts": _keys_from(prefs_ref.CONTEXT_KEYS, "listening context"),
}


class PreferencesUpdate(BaseModel):
    """Some or all onboarding answers. Fields left out are not touched;
    a field sent as null clears that answer."""

    age_group: str | None = None
    country: str | None = None
    region_code: str | None = None
    city: str | None = Field(default=None, max_length=prefs_ref.MAX_CITY_LENGTH)
    languages: list[str] | None = Field(default=None, max_length=40)
    genres: list[str] | None = Field(default=None, max_length=40)
    artists: list[str] | None = Field(default=None, max_length=prefs_ref.MAX_ARTISTS)
    regional_styles: list[str] | None = Field(default=None, max_length=20)
    listening_times: list[str] | None = Field(default=None, max_length=10)
    listening_contexts: list[str] | None = Field(default=None, max_length=10)
    personalisation_on: bool | None = None
    onboarding_step: int | None = Field(default=None, ge=0,
                                        le=prefs_ref.ONBOARDING_STEPS)
    # True marks onboarding finished (also when the listener skips it).
    complete: bool = False

    @field_validator("age_group")
    @classmethod
    def known_age(cls, value: str | None) -> str | None:
        if value is not None and value not in prefs_ref.AGE_KEYS:
            raise ValueError("unknown age group")
        return value

    @field_validator("country")
    @classmethod
    def known_country(cls, value: str | None) -> str | None:
        if value is not None and value not in prefs_ref.COUNTRY_CODES:
            raise ValueError("unknown country")
        return value

    @field_validator("region_code")
    @classmethod
    def known_region(cls, value: str | None) -> str | None:
        if value is not None and value not in prefs_ref.REGION_CODES:
            raise ValueError("unknown state or region")
        return value

    @field_validator("city")
    @classmethod
    def tidy_city(cls, value: str | None) -> str | None:
        if value is None:
            return None
        value = " ".join(value.split())
        return value or None

    @field_validator("artists")
    @classmethod
    def tidy_artists(cls, value: list[str] | None) -> list[str] | None:
        if value is None:
            return None
        names = []
        for raw in value:
            name = " ".join(str(raw).split())
            if not name:
                continue
            if len(name) > prefs_ref.MAX_ARTIST_LENGTH:
                raise ValueError(
                    f"artist names are at most {prefs_ref.MAX_ARTIST_LENGTH} characters")
            if name.lower() not in (n.lower() for n in names):
                names.append(name)
        return names

    @field_validator("languages", "genres", "regional_styles",
                     "listening_times", "listening_contexts")
    @classmethod
    def known_keys(cls, value: list[str] | None, info) -> list[str] | None:
        return _LIST_CHECKS[info.field_name](value)


class ListeningTotals(BaseModel):
    plays: int = 0
    seconds: int = 0
    since: str | None = None


class PreferencesOut(BaseModel):
    age_group: str | None = None
    country: str | None = None
    region_code: str | None = None
    city: str | None = None
    languages: list[str] = []
    genres: list[str] = []
    artists: list[str] = []
    regional_styles: list[str] = []
    listening_times: list[str] = []
    listening_contexts: list[str] = []
    # What the listener chose, and what actually applies: the under-18
    # group always has behaviour-based personalisation off.
    personalisation_on: bool = True
    personalisation_effective: bool = True
    personalisation_locked: str | None = None      # "minor" when locked off
    onboarding_step: int = 0
    onboarding_completed: bool = False
    listening: ListeningTotals = ListeningTotals()


_CLIENT_ID = r"^[A-Za-z0-9_-]{8,64}$"
_CONTEXT = r"^[a-z_]{1,20}(:[A-Za-z0-9_-]{1,40})?$"
MAX_PLAY_SECONDS = 4 * 60 * 60


class ListeningEventIn(BaseModel):
    """One play of one track, sent by the player when the play ends."""

    client_id: str = Field(pattern=_CLIENT_ID)
    track_id: int = Field(gt=0)
    started_at: datetime
    seconds: int = Field(ge=0, le=MAX_PLAY_SECONDS)
    outcome: Literal["complete", "skip", "partial", "stopped"]
    context: str | None = Field(default=None, pattern=_CONTEXT)
    offline: bool = False

    @field_validator("started_at")
    @classmethod
    def aware(cls, value: datetime) -> datetime:
        if value.tzinfo is None:
            raise ValueError("started_at needs a timezone (send ISO 8601 with Z)")
        return value


class ListeningEventsIn(BaseModel):
    events: list[ListeningEventIn] = Field(min_length=1, max_length=100)


class ListeningEventsOut(BaseModel):
    received: int
    stored: int
    # Why nothing was stored, when nothing was: "personalisation_off".
    reason: str | None = None


class HistoryCleared(BaseModel):
    listening_events: int
    recently_played: int
    feedback: int
    recommendation_runs: int = 0
    daily_playlists: int = 0


# ==================================================================
# TuneMate 2.0: regional music
# ==================================================================
class RegionCount(BaseModel):
    code: str                   # ISO 3166-2, 'IN-KA'
    label: str
    type: str                   # state | union_territory
    tracks: int                 # real, playable songs; 0 is shown as 0


class TagCount(BaseModel):
    key: str
    label: str
    tracks: int


class RegionalOverview(BaseModel):
    country: str
    total: int
    regions: list[RegionCount]
    languages: list[TagCount]
    styles: list[TagCount]


class RegionalSearch(BaseModel):
    regions: list[RegionCount]
    tracks: list[TrackOut]


class RegionalSection(BaseModel):
    key: str                    # 'region:IN-KA', 'language:kn', 'style:folk'
    title: str
    reason: str                 # why it is shown, in plain words
    tracks: list[TrackOut]


# ==================================================================
# TuneMate 2.0: Made Just For You, daily playlists, insights
# ==================================================================
class Reason(BaseModel):
    code: str
    text: str
    share: float | None = None          # part of the score, for "Why this song?"


class RecommendedTrack(TrackOut):
    reason: Reason | None = None
    factors: list[Reason] = []


class Mix(BaseModel):
    key: str
    title: str
    subtitle: str
    now: bool = False                   # daily playlists: suits this time of day
    tracks: list[RecommendedTrack]


class RecommendationsOut(BaseModel):
    for_date: str                       # listener-local day
    personalised: bool
    locked_reason: str | None = None    # 'off' | 'minor'
    needs: str | None = None            # what would make mixes possible
    collections: list[Mix]


class DailyOut(BaseModel):
    for_date: str
    playlists: list[Mix]


class RecoFeedbackIn(BaseModel):
    track_id: int = Field(ge=1)
    signal: Literal["not_interested", "more_like_this"]
    undo: bool = False


class RecoReset(BaseModel):
    recommendation_runs: int
    recommendation_feedback: int
    daily_playlists: int


class Share(BaseModel):
    key: str
    label: str
    seconds: int
    share: float


class ArtistPlays(BaseModel):
    name: str
    plays: int
    seconds: int


class TrackPlays(BaseModel):
    track: TrackOut
    plays: int
    seconds: int


class MonthTotal(BaseModel):
    month: str                          # 'YYYY-MM', listener-local
    seconds: int
    plays: int


class InsightTotals(BaseModel):
    seconds: int
    plays: int
    tracks: int
    artists: int
    completes: int
    skips: int
    days_active: int


class InsightsOut(BaseModel):
    period: str
    since: str | None                   # first recorded play, UTC
    timezone: str
    totals: InsightTotals
    top_tracks: list[TrackPlays]
    top_artists: list[ArtistPlays]
    genres: list[Share]
    languages: list[Share]
    untagged_language_seconds: int
    regions: list[Share]
    untagged_region_seconds: int
    hours: list[int]                    # 24 values, seconds per local hour
    weekdays: list[int]                 # 7 values, Monday first
    months: list[MonthTotal]
    recap_months: list[str]


class RecapOut(BaseModel):
    month: str
    label: str
    title: str
    totals: InsightTotals
    top_tracks: list[TrackPlays]
    top_artists: list[ArtistPlays]
    genres: list[Share]
    languages: list[Share]
    regions: list[Share]
    hours: list[int]
    weekdays: list[int]
    new_artists: list[str]
    new_artist_count: int
    busiest_weekday: str | None
    peak_hour: int | None
    top_genre: str | None
    top_language: str | None
    top_artist: str | None
    top_track_title: str | None


# ==================================================================
# Notifications and "Jump back in"
# ==================================================================
class NotificationOut(BaseModel):
    id: int
    kind: str
    title: str
    body: str | None = None
    link: str | None = None
    created_at: str
    read_at: str | None = None


class NotificationsOut(BaseModel):
    unread: int
    items: list[NotificationOut]


class UnreadOut(BaseModel):
    unread: int


class RecentItem(BaseModel):
    type: Literal["track", "collection"]
    track: TrackOut | None = None
    key: str | None = None
    title: str | None = None
    subtitle: str | None = None
    cover_url: str | None = None
    link: str | None = None
    icon: str | None = None


# ------------------------------------------------------------ recordings
class RecordingIn(BaseModel):
    """A new recording's details; the audio follows, one file per version."""
    title: str = Field(min_length=1, max_length=120)
    duration_ms: int = Field(ge=500, le=4 * 60 * 60 * 1000)
    recorded_at: datetime
    preferred: Literal["cleaned", "original"] = "cleaned"
    processing: dict = Field(default_factory=dict)
    peaks: list[float] = Field(default_factory=list, max_length=400)

    @field_validator("title")
    @classmethod
    def _title(cls, value: str) -> str:
        value = " ".join(value.split())
        if not value:
            raise ValueError("needs a title")
        return value


class RecordingPatch(BaseModel):
    title: str | None = Field(default=None, min_length=1, max_length=120)
    preferred: Literal["cleaned", "original"] | None = None

    @field_validator("title")
    @classmethod
    def _title(cls, value: str | None) -> str | None:
        if value is None:
            return None
        value = " ".join(value.split())
        if not value:
            raise ValueError("needs a title")
        return value


class RecordingFileOut(BaseModel):
    mime: str
    size: int
    url: str            # a signed, short-lived link an <audio> element can play


class RecordingOut(BaseModel):
    id: int
    title: str
    duration_ms: int
    recorded_at: str
    created_at: str
    preferred: Literal["cleaned", "original"]
    processing: dict
    peaks: list[float]
    versions: dict[str, RecordingFileOut]
    ready: bool


class RecordingsOut(BaseModel):
    items: list[RecordingOut]
    used_bytes: int
    quota_bytes: int
    max_file_bytes: int
    max_minutes: int
