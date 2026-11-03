"""Request and response models for the API (section 9).

`days` is a JSON array here - `["DAILY"]`, `["MON","WED"]` - matching the
documented response shape, while the database stores the same value as
JSON text in one column.
"""

from __future__ import annotations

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


class TokenResponse(BaseModel):
    access_token: str
    token_type: str = "bearer"
    user: UserOut


class PushSubscriptionRequest(BaseModel):
    subscription: dict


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


class PlaylistOut(BaseModel):
    id: int
    hobby_id: int
    name: str
    track_count: int
    generated_at: str | None = None


class PlaylistDetail(PlaylistOut):
    tracks: list[TrackOut]


class ConfirmResponse(BaseModel):
    hobbies: list[HobbyOut]
    playlists: list[PlaylistOut]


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
