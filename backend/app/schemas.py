"""Request and response models for the API (section 9).

`days` is a JSON array here - `["DAILY"]`, `["MON","WED"]` - matching the
documented response shape, while the database stores the same value as
JSON text in one column.
"""

from __future__ import annotations

from typing import Literal

import re

from pydantic import BaseModel, EmailStr, Field, field_validator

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
