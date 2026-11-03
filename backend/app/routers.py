"""Every endpoint in section 9 except the internal tick, which is phase 9.

Grouped by resource. The one design point worth defending in the report
is the split between `/hobbies/analyze` and `/hobbies/confirm`: analysis
saves nothing, so a wrong extraction never reaches the database, and every
correction the user makes on the review screen becomes labelled data.
"""

from __future__ import annotations

import secrets
import time

from fastapi import APIRouter, Depends, Header, Query, Response, status
from fastapi.responses import RedirectResponse

from . import config, db, schemas, scheduler
from .pipeline import get_pipeline
from .recommend import get_recommender, update_target_vector
from .security import (
    ApiError,
    create_access_token,
    decode_token,
    hash_password,
    verify_password,
)

auth_router = APIRouter(prefix="/auth", tags=["auth"])
hobbies_router = APIRouter(prefix="/hobbies", tags=["hobbies"])
playlists_router = APIRouter(prefix="/playlists", tags=["playlists"])
tracks_router = APIRouter(tags=["tracks"])
feedback_router = APIRouter(prefix="/feedback", tags=["feedback"])
internal_router = APIRouter(tags=["internal"])


# ------------------------------------------------------------ dependency
def current_user(authorization: str = Header(default="")) -> dict:
    """Resolve `Authorization: Bearer <jwt>` to a user row."""
    scheme, _, token = authorization.partition(" ")
    if scheme.lower() != "bearer" or not token:
        raise ApiError("NOT_AUTHENTICATED", "Missing bearer token", 401)

    user = db.user_by_id(decode_token(token))
    if user is None:
        raise ApiError("USER_NOT_FOUND", "No user for that token", 401)
    return dict(user)


def _user_out(user: dict) -> schemas.UserOut:
    return schemas.UserOut(id=user["id"], email=user["email"],
                           display_name=user["display_name"],
                           timezone=user["timezone"])


# ------------------------------------------------------------------ auth
@auth_router.post("/register", response_model=schemas.TokenResponse,
                  status_code=201)
def register(payload: schemas.RegisterRequest) -> schemas.TokenResponse:
    if db.user_by_email(payload.email) is not None:
        raise ApiError("EMAIL_TAKEN", "That email is already registered", 409)

    user_id = db.create_user(
        email=str(payload.email),
        password_hash=hash_password(payload.password),
        display_name=payload.display_name,
        timezone=payload.timezone,
    )
    user = dict(db.user_by_id(user_id))
    return schemas.TokenResponse(access_token=create_access_token(user_id),
                                 user=_user_out(user))


@auth_router.post("/login", response_model=schemas.TokenResponse)
def login(payload: schemas.LoginRequest) -> schemas.TokenResponse:
    user = db.user_by_email(payload.email)
    # One message for both failures: saying which half was wrong tells an
    # attacker which emails are registered.
    if user is None or not verify_password(payload.password,
                                           user["password_hash"]):
        raise ApiError("INVALID_CREDENTIALS", "Email or password is wrong", 401)

    return schemas.TokenResponse(
        access_token=create_access_token(user["id"]),
        user=_user_out(dict(user)))


@auth_router.get("/me", response_model=schemas.UserOut)
def me(user: dict = Depends(current_user)) -> schemas.UserOut:
    return _user_out(user)


@auth_router.patch("/push-subscription", status_code=204)
def set_push_subscription(payload: schemas.PushSubscriptionRequest,
                          user: dict = Depends(current_user)) -> Response:
    db.set_push_subscription(user["id"], payload.subscription)
    return Response(status_code=status.HTTP_204_NO_CONTENT)


# --------------------------------------------------------------- hobbies
def _hobby_out(row) -> schemas.HobbyOut:
    return schemas.HobbyOut(
        id=row["id"],
        activity=row["activity"],
        mood=row["mood"],
        confidence=row["confidence"] or 0.0,
        days=db.loads(row["days"], ["DAILY"]),
        start_time=row["start_time"] or None,
        end_time=row["end_time"] or None,
        source_sentence=row["source_sentence"] or "",
        notifications_on=bool(row["notifications_on"]),
        user_confirmed=bool(row["user_confirmed"]),
    )


@hobbies_router.post("/analyze", response_model=schemas.AnalyzeResponse)
def analyze(payload: schemas.AnalyzeRequest,
            user: dict = Depends(current_user)) -> schemas.AnalyzeResponse:
    """Raw text in, structured hobbies out. Nothing is saved."""
    began = time.perf_counter()
    pipeline = get_pipeline()
    found = pipeline.analyze(payload.text)

    hobbies = [
        schemas.HobbyOut(
            activity=h.activity,
            mood=h.mood,
            confidence=h.confidence,
            days=["DAILY"] if h.days == "DAILY" else h.days.split(";"),
            start_time=h.start_time or None,
            end_time=h.end_time or None,
            source_sentence=h.sentence,
        )
        for h in found
    ]

    # Sentences the pipeline could not place, so the review screen can ask
    # about them rather than dropping them silently.
    matched = {h.sentence for h in found}
    unresolved = [s.text.strip()
                  for s in pipeline.extractor.nlp(payload.text).sents
                  if s.text.strip() and s.text.strip() not in matched]

    return schemas.AnalyzeResponse(
        hobbies=hobbies,
        unresolved=unresolved,
        processing_ms=int((time.perf_counter() - began) * 1000),
    )


def _playlist_name(mood: str, activity: str) -> str:
    titles = {
        "energetic": "High Energy", "focus": "Deep Focus", "calm": "Wind Down",
        "calm-creative": "Creative Flow", "uplifting": "Good Mood",
        "melancholic": "Slow Burn", "neutral": "Everyday",
    }
    return f"{titles.get(mood, 'Everyday')} {activity.title()}"


@hobbies_router.post("/confirm", response_model=schemas.ConfirmResponse,
                     status_code=201)
def confirm(payload: schemas.ConfirmRequest,
            user: dict = Depends(current_user)) -> schemas.ConfirmResponse:
    """Save the reviewed hobbies and build one playlist for each."""
    if not payload.hobbies:
        raise ApiError("NO_HOBBIES", "Send at least one hobby", 400)

    if payload.raw_text:
        db.set_raw_hobby_text(user["id"], payload.raw_text)

    recommender = get_recommender()
    saved, playlists = [], []

    for item in payload.hobbies:
        target = db.mood_vector(item.mood) or db.mood_vector("neutral")
        hobby_id = db.create_hobby(
            user["id"],
            activity=item.activity,
            mood=item.mood,
            confidence=item.confidence,
            days=db.dumps(item.days),
            start_time=item.start_time,
            end_time=item.end_time,
            target_vector=db.dumps(target),
            notifications_on=int(item.notifications_on),
            user_confirmed=1,
            source_sentence=item.source_sentence,
        )
        saved.append(_hobby_out(db.hobby_by_id(hobby_id, user["id"])))

        tracks = recommender.recommend(mood=item.mood, target=target)
        name = _playlist_name(item.mood, item.activity)
        playlist_id = db.upsert_playlist(user["id"], hobby_id, name,
                                         [t.id for t in tracks])
        playlists.append(schemas.PlaylistOut(
            id=playlist_id, hobby_id=hobby_id, name=name,
            track_count=len(tracks)))

    return schemas.ConfirmResponse(hobbies=saved, playlists=playlists)


@hobbies_router.get("", response_model=list[schemas.HobbyOut])
def list_hobbies(user: dict = Depends(current_user)) -> list[schemas.HobbyOut]:
    return [_hobby_out(r) for r in db.hobbies_for(user["id"])]


@hobbies_router.patch("/{hobby_id}", response_model=schemas.HobbyOut)
def patch_hobby(hobby_id: int, payload: schemas.HobbyPatch,
                user: dict = Depends(current_user)) -> schemas.HobbyOut:
    if db.hobby_by_id(hobby_id, user["id"]) is None:
        raise ApiError("HOBBY_NOT_FOUND", "No hobby with that id", 404)

    fields = payload.model_dump(exclude_none=True)
    if "days" in fields:
        fields["days"] = db.dumps(fields["days"])
    if "notifications_on" in fields:
        fields["notifications_on"] = int(fields["notifications_on"])
    db.update_hobby(hobby_id, user["id"], **fields)

    return _hobby_out(db.hobby_by_id(hobby_id, user["id"]))


@hobbies_router.delete("/{hobby_id}", status_code=204)
def delete_hobby(hobby_id: int, user: dict = Depends(current_user)) -> Response:
    if not db.remove_hobby(hobby_id, user["id"]):
        raise ApiError("HOBBY_NOT_FOUND", "No hobby with that id", 404)
    return Response(status_code=status.HTTP_204_NO_CONTENT)


# ------------------------------------------------------------- playlists
def _playlist_out(row) -> schemas.PlaylistOut:
    return schemas.PlaylistOut(
        id=row["id"], hobby_id=row["hobby_id"], name=row["name"],
        track_count=len(db.loads(row["track_ids"], [])),
        generated_at=row["generated_at"])


def _track_out(row) -> schemas.TrackOut:
    return schemas.TrackOut(
        id=row["id"], title=row["title"], artist=row["artist"],
        genre=row["genre"], duration_ms=row["duration_ms"],
        audio_url=row["audio_url"], cover_url=row["cover_url"])


@playlists_router.get("", response_model=list[schemas.PlaylistOut])
def list_playlists(user: dict = Depends(current_user)):
    return [_playlist_out(r) for r in db.playlists_for(user["id"])]


@playlists_router.get("/{playlist_id}", response_model=schemas.PlaylistDetail)
def get_playlist(playlist_id: int, user: dict = Depends(current_user)):
    row = db.playlist_by_id(playlist_id, user["id"])
    if row is None:
        raise ApiError("PLAYLIST_NOT_FOUND", "No playlist with that id", 404)

    base = _playlist_out(row)
    return schemas.PlaylistDetail(
        **base.model_dump(),
        tracks=[_track_out(t) for t in
                db.tracks_by_ids(db.loads(row["track_ids"], []))])


@playlists_router.post("/{playlist_id}/refresh",
                       response_model=schemas.PlaylistDetail)
def refresh_playlist(playlist_id: int, user: dict = Depends(current_user)):
    """Rebuild from the hobby's current target vector, which feedback drifts."""
    row = db.playlist_by_id(playlist_id, user["id"])
    if row is None:
        raise ApiError("PLAYLIST_NOT_FOUND", "No playlist with that id", 404)

    hobby = db.hobby_by_id(row["hobby_id"], user["id"])
    if hobby is None:
        raise ApiError("HOBBY_NOT_FOUND", "That playlist has no hobby", 404)

    target = db.loads(hobby["target_vector"]) or db.mood_vector(hobby["mood"])
    tracks = get_recommender().recommend(mood=hobby["mood"], target=target)
    db.upsert_playlist(user["id"], hobby["id"], row["name"],
                       [t.id for t in tracks])

    refreshed = db.playlist_by_id(playlist_id, user["id"])
    base = _playlist_out(refreshed)
    return schemas.PlaylistDetail(
        **base.model_dump(),
        tracks=[_track_out(t) for t in
                db.tracks_by_ids(db.loads(refreshed["track_ids"], []))])


# ---------------------------------------------------------------- tracks
@tracks_router.get("/tracks/{track_id}/stream")
def stream_track(track_id: int, user: dict = Depends(current_user)):
    row = db.track_by_id(track_id)
    if row is None:
        raise ApiError("TRACK_NOT_FOUND", "No track with that id", 404)
    if not row["audio_url"]:
        # The Kaggle catalogue carries features but no playable audio;
        # the Jamendo bridge fills this in (section 7).
        raise ApiError("NO_AUDIO", "That track has no audio source yet", 409)
    return RedirectResponse(row["audio_url"], status_code=302)


@tracks_router.get("/search", response_model=list[schemas.TrackOut])
def search(q: str = Query(min_length=1, max_length=80),
           limit: int = Query(default=30, ge=1, le=100),
           user: dict = Depends(current_user)):
    return [_track_out(r) for r in db.search_tracks(q, limit)]


# -------------------------------------------------------------- feedback
@feedback_router.post("/track", status_code=204)
def track_feedback(payload: schemas.TrackFeedback,
                   user: dict = Depends(current_user)) -> Response:
    """Log the event and drift the hobby's target vector (section 5)."""
    if db.track_by_id(payload.track_id) is None:
        raise ApiError("TRACK_NOT_FOUND", "No track with that id", 404)

    if payload.hobby_id is not None:
        hobby = db.hobby_by_id(payload.hobby_id, user["id"])
        if hobby is None:
            raise ApiError("HOBBY_NOT_FOUND", "No hobby with that id", 404)

    db.log_feedback(user["id"], payload.hobby_id, payload.track_id,
                    payload.event, payload.position_ms)

    if payload.hobby_id is not None:
        target = db.loads(hobby["target_vector"]) or db.mood_vector(hobby["mood"])
        features = get_recommender().features_of(payload.track_id)
        db.update_hobby(
            payload.hobby_id, user["id"],
            target_vector=db.dumps(update_target_vector(
                target, features, payload.event, payload.position_ms)))

    return Response(status_code=status.HTTP_204_NO_CONTENT)


@feedback_router.post("/notification", status_code=204)
def notification_feedback(payload: schemas.NotificationFeedback,
                          user: dict = Depends(current_user)) -> Response:
    db.log_notification_response(user["id"], payload.hobby_id, payload.response)
    return Response(status_code=status.HTTP_204_NO_CONTENT)


# -------------------------------------------------------------- internal
@internal_router.get("/push/vapid-public-key")
def vapid_public_key() -> dict:
    """The client needs this to call pushManager.subscribe()."""
    return {"public_key": config.VAPID_PUBLIC_KEY}


@internal_router.post("/internal/tick")
def internal_tick(x_tick_secret: str = Header(default="")) -> dict:
    """The scheduler pass, called by an external cron every 5 minutes.

    Guarded by a shared secret, not obscurity: an open endpoint that sends
    push notifications is an abuse vector (section 9). A deployment with
    no secret configured refuses rather than running unprotected.
    """
    expected = config.INTERNAL_TICK_SECRET
    if not expected:
        raise ApiError("TICK_NOT_CONFIGURED",
                       "INTERNAL_TICK_SECRET is not set on this server", 503)
    if not secrets.compare_digest(x_tick_secret, expected):
        raise ApiError("FORBIDDEN", "Bad tick secret", 403)

    results = scheduler.tick()
    return {
        "checked": len(results),
        "sent": sum(1 for r in results if r.status == "sent"),
        "suppressed": sum(1 for r in results if r.status == "suppressed"),
        "failed": sum(1 for r in results if r.status == "failed"),
        "reasons": sorted({r.reason for r in results if r.reason}),
    }
