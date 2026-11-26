"""Every endpoint in section 9 except the internal tick, which is phase 9.

Grouped by resource. The one design point worth defending in the report
is the split between `/hobbies/analyze` and `/hobbies/confirm`: analysis
saves nothing, so a wrong extraction never reaches the database, and every
correction the user makes on the review screen becomes labelled data.
"""

from __future__ import annotations

import hashlib
import hmac
import secrets
import time

from fastapi import APIRouter, Depends, Header, Path, Query, Response, status
from fastapi.responses import RedirectResponse

from . import config, db, mailer, schemas, scheduler, twilio_verify
from .pipeline import get_pipeline
from .recommend import get_recommender, update_target_vector
from .security import (
    ApiError,
    create_access_token,
    decode_token,
    hash_password,
    jwt_secret,
    verify_password,
)

auth_router = APIRouter(prefix="/auth", tags=["auth"])
hobbies_router = APIRouter(prefix="/hobbies", tags=["hobbies"])
playlists_router = APIRouter(prefix="/playlists", tags=["playlists"])
tracks_router = APIRouter(tags=["tracks"])
feedback_router = APIRouter(prefix="/feedback", tags=["feedback"])
internal_router = APIRouter(tags=["internal"])
# Browsing the shared catalogue, and the listener's own library. Kept
# apart from playlists_router, which serves the hobby pipeline.
catalogue_router = APIRouter(prefix="/catalogue", tags=["catalogue"])
library_router = APIRouter(prefix="/library", tags=["library"])
# The only routes that need no token: a share link is meant to be opened
# by someone who does not have an account.
shared_router = APIRouter(prefix="/shared", tags=["shared"])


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
                           timezone=user["timezone"],
                           created_at=user.get("created_at"),
                           phone=db.phone_for(user["id"]),
                           avatar=db.avatar_for(user["id"]),
                           push_enabled=bool(user.get("push_subscription")))


# ------------------------------------------------------------------ auth
# Sign-up email verification. A code is 6 digits, valid for CODE_MINUTES,
# with MAX_ATTEMPTS tries; a new one can be asked for after RESEND_SECONDS.
CODE_MINUTES = 10
MAX_ATTEMPTS = 5
RESEND_SECONDS = 30


def _code_hash(email: str, code: str) -> str:
    """An HMAC, so a leaked table row does not reveal the code."""
    message = f"{email.lower().strip()}:{code}".encode("utf-8")
    return hmac.new(jwt_secret().encode("utf-8"), message,
                    hashlib.sha256).hexdigest()


def _new_code() -> str:
    return f"{secrets.randbelow(1_000_000):06d}"


def _send_code(email: str, name: str, code: str) -> None:
    try:
        mailer.send_code(email, name, code, CODE_MINUTES)
    except mailer.MailError as exc:
        raise ApiError("EMAIL_NOT_SENT",
                       "We could not send the code just now. Try again in a "
                       "minute.", 502) from exc


def _token_for(user_id: int) -> schemas.TokenResponse:
    user = dict(db.user_by_id(user_id))
    return schemas.TokenResponse(access_token=create_access_token(user_id),
                                 user=_user_out(user))


@auth_router.post("/register/start", response_model=schemas.SignupStarted)
def register_start(payload: schemas.RegisterRequest,
                   response: Response) -> schemas.SignupStarted:
    """Step one of sign-up: email a code. Without a mail service configured
    (local development), the account is created straight away instead."""
    email = str(payload.email).lower().strip()
    if db.user_by_email(email) is not None:
        raise ApiError("EMAIL_TAKEN", "That email is already registered", 409)

    if not mailer.enabled():
        token = register(payload)
        response.status_code = 201
        return schemas.SignupStarted(
            verification_required=False, email=email,
            access_token=token.access_token, user=token.user)

    now = time.time()
    pending = db.pending_signup(email)
    if pending is not None and now - pending["sent_at"] < RESEND_SECONDS:
        wait = int(RESEND_SECONDS - (now - pending["sent_at"])) + 1
        raise ApiError("TOO_SOON", f"Wait {wait} seconds before asking for "
                       "another code.", 429)

    code = _new_code()
    db.save_pending_signup(
        email=email, display_name=payload.display_name,
        timezone=payload.timezone,
        password_hash=hash_password(payload.password),
        code_hash=_code_hash(email, code),
        expires_at=now + CODE_MINUTES * 60, sent_at=now)
    try:
        _send_code(email, payload.display_name, code)
    except ApiError:
        db.delete_pending_signup(email)
        raise
    response.status_code = 202
    return schemas.SignupStarted(
        verification_required=True, email=email,
        expires_in=CODE_MINUTES * 60, resend_after=RESEND_SECONDS)


@auth_router.post("/register/verify", response_model=schemas.TokenResponse,
                  status_code=201)
def register_verify(payload: schemas.VerifyRequest) -> schemas.TokenResponse:
    """Step two: the code from the email creates the account."""
    email = str(payload.email).lower().strip()
    pending = db.pending_signup(email)
    if pending is None or pending["expires_at"] < time.time():
        raise ApiError("CODE_EXPIRED", "That code has expired. Ask for a "
                       "new one.", 400)
    if pending["attempts"] >= MAX_ATTEMPTS:
        db.delete_pending_signup(email)
        raise ApiError("TOO_MANY_ATTEMPTS", "Too many wrong codes. Start "
                       "sign-up again.", 429)

    if not hmac.compare_digest(pending["code_hash"],
                               _code_hash(email, payload.code)):
        db.count_failed_code(email)
        left = MAX_ATTEMPTS - pending["attempts"] - 1
        if left <= 0:
            db.delete_pending_signup(email)
            raise ApiError("TOO_MANY_ATTEMPTS", "Too many wrong codes. "
                           "Start sign-up again.", 429)
        raise ApiError("CODE_INVALID", "That code is not right. "
                       f"{left} {'try' if left == 1 else 'tries'} left.", 400)

    if db.user_by_email(email) is not None:          # finished elsewhere
        db.delete_pending_signup(email)
        raise ApiError("EMAIL_TAKEN", "That email is already registered", 409)
    user_id = db.create_user(
        email=email, password_hash=pending["password_hash"],
        display_name=pending["display_name"], timezone=pending["timezone"])
    db.delete_pending_signup(email)
    return _token_for(user_id)


@auth_router.post("/register/resend", response_model=schemas.SignupStarted,
                  status_code=202)
def register_resend(payload: schemas.ResendRequest) -> schemas.SignupStarted:
    """A fresh code for a sign-up already under way."""
    email = str(payload.email).lower().strip()
    pending = db.pending_signup(email)
    if pending is None:
        raise ApiError("CODE_EXPIRED", "That sign-up has expired. Start "
                       "again.", 400)
    now = time.time()
    if now - pending["sent_at"] < RESEND_SECONDS:
        wait = int(RESEND_SECONDS - (now - pending["sent_at"])) + 1
        raise ApiError("TOO_SOON", f"Wait {wait} seconds before asking for "
                       "another code.", 429)
    code = _new_code()
    _send_code(email, pending["display_name"], code)
    db.renew_pending_code(email, _code_hash(email, code),
                          now + CODE_MINUTES * 60, now)
    return schemas.SignupStarted(
        verification_required=True, email=email,
        expires_in=CODE_MINUTES * 60, resend_after=RESEND_SECONDS)


@auth_router.post("/register", response_model=schemas.TokenResponse,
                  status_code=201)
def register(payload: schemas.RegisterRequest) -> schemas.TokenResponse:
    """One-step sign-up, for when email verification is off. With it on,
    this would skip the code, so it is closed."""
    if mailer.enabled():
        raise ApiError("VERIFICATION_REQUIRED", "Sign up through "
                       "/auth/register/start to verify your email.", 403)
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


# ------------------------------------------------- sign in with a code
# Alongside the password: a code by email (ours, through the mailer), or
# to a verified phone by text or call (Twilio Verify). The answer to "send
# me a code" is the same whether or not the address has an account, so the
# form cannot be used to find out who uses TuneMate.
SIGNIN_MINUTES = 10


def _mask_email(email: str) -> str:
    name, _, domain = email.partition("@")
    return f"{name[:1]}{'*' * max(len(name) - 1, 2)}@{domain}"


def _mask_phone(phone: str) -> str:
    return f"{phone[:3]} ***** {phone[-5:]}"


def _phone_or_422(raw: str | None) -> str:
    phone = twilio_verify.normalise_phone(raw or "")
    if phone is None:
        raise ApiError("PHONE_INVALID", "Enter a phone number with its country "
                       "code, like +91 98765 43210.", 422)
    return phone


def _paced(key: str) -> None:
    """One code per destination every RESEND_SECONDS."""
    row = db.login_code(key)
    if row is not None and time.time() - row["sent_at"] < RESEND_SECONDS:
        wait = int(RESEND_SECONDS - (time.time() - row["sent_at"])) + 1
        raise ApiError("TOO_SOON", f"Wait {wait} seconds before asking for "
                       "another code.", 429)


def _twilio(call, *args):
    try:
        return call(*args)
    except twilio_verify.VerifyError as exc:
        raise ApiError("CODE_NOT_SENT", "We could not reach the phone "
                       "service just now. Try again in a minute.", 502) from exc


@auth_router.get("/methods", response_model=schemas.AuthMethods)
def auth_methods() -> schemas.AuthMethods:
    return schemas.AuthMethods(email_code=mailer.enabled(),
                               phone_code=twilio_verify.enabled())


@auth_router.post("/code/start", response_model=schemas.CodeSent,
                  status_code=202)
def code_start(payload: schemas.CodeStart) -> schemas.CodeSent:
    now = time.time()
    if payload.channel == "email":
        if not mailer.enabled():
            raise ApiError("CODES_OFF", "Email codes are not set up on this "
                           "server.", 503)
        if payload.email is None:
            raise ApiError("EMAIL_REQUIRED", "Enter your email.", 422)
        email = str(payload.email).lower().strip()
        key = f"login:email:{email}"
        _paced(key)
        user = db.user_by_email(email)
        if user is not None:
            code = _new_code()
            db.save_login_code(key, user["id"], _code_hash(email, code),
                               now + SIGNIN_MINUTES * 60, now)
            try:
                mailer.send_code(email, user["display_name"] or "there", code,
                                 SIGNIN_MINUTES, purpose="signin")
            except mailer.MailError as exc:
                db.delete_login_code(key)
                raise ApiError("EMAIL_NOT_SENT", "We could not send the code "
                               "just now. Try again in a minute.", 502) from exc
        sent_to = _mask_email(email)
    else:
        if not twilio_verify.enabled():
            raise ApiError("CODES_OFF", "Phone codes are not set up on this "
                           "server.", 503)
        phone = _phone_or_422(payload.phone)
        key = f"login:phone:{phone}"
        _paced(key)
        user = db.user_by_phone(phone)
        if user is not None:
            _twilio(twilio_verify.start, phone, payload.channel)
            db.save_login_code(key, user["id"], None,
                               now + SIGNIN_MINUTES * 60, now)
        sent_to = _mask_phone(phone)
    return schemas.CodeSent(channel=payload.channel, sent_to=sent_to,
                            resend_after=RESEND_SECONDS,
                            expires_in=SIGNIN_MINUTES * 60)


@auth_router.post("/code/verify", response_model=schemas.TokenResponse)
def code_verify(payload: schemas.CodeVerify) -> schemas.TokenResponse:
    if payload.email is not None:
        email = str(payload.email).lower().strip()
        key, phone = f"login:email:{email}", None
    elif payload.phone:
        phone = _phone_or_422(payload.phone)
        key, email = f"login:phone:{phone}", None
    else:
        raise ApiError("EMAIL_REQUIRED", "Enter your email or phone.", 422)

    row = db.login_code(key)
    if row is None or row["expires_at"] < time.time():
        raise ApiError("CODE_EXPIRED", "That code has expired. Ask for a "
                       "new one.", 400)
    if row["attempts"] >= MAX_ATTEMPTS:
        db.delete_login_code(key)
        raise ApiError("TOO_MANY_ATTEMPTS", "Too many wrong codes. Ask for "
                       "a new one.", 429)

    if email is not None:
        right = hmac.compare_digest(row["code_hash"] or "",
                                    _code_hash(email, payload.code))
    else:
        right = _twilio(twilio_verify.check, phone, payload.code)

    if not right:
        db.count_failed_login_code(key)
        left = MAX_ATTEMPTS - row["attempts"] - 1
        if left <= 0:
            db.delete_login_code(key)
            raise ApiError("TOO_MANY_ATTEMPTS", "Too many wrong codes. Ask "
                           "for a new one.", 429)
        raise ApiError("CODE_INVALID", "That code is not right. "
                       f"{left} {'try' if left == 1 else 'tries'} left.", 400)

    db.delete_login_code(key)
    return _token_for(row["user_id"])


# ------------------------------------------------- a phone on the account
@auth_router.post("/me/phone/start", response_model=schemas.CodeSent,
                  status_code=202)
def phone_start(payload: schemas.PhoneStart,
                user: dict = Depends(current_user)) -> schemas.CodeSent:
    if not twilio_verify.enabled():
        raise ApiError("CODES_OFF", "Phone codes are not set up on this "
                       "server.", 503)
    phone = _phone_or_422(payload.phone)
    owner = db.user_by_phone(phone)
    if owner is not None and owner["id"] != user["id"]:
        raise ApiError("PHONE_TAKEN", "That number is on another account.", 409)
    key = f"link:{user['id']}:{phone}"
    _paced(key)
    _twilio(twilio_verify.start, phone, payload.channel)
    now = time.time()
    db.save_login_code(key, user["id"], None, now + SIGNIN_MINUTES * 60, now)
    return schemas.CodeSent(channel=payload.channel, sent_to=_mask_phone(phone),
                            resend_after=RESEND_SECONDS,
                            expires_in=SIGNIN_MINUTES * 60)


@auth_router.post("/me/phone/verify", response_model=schemas.UserOut)
def phone_verify(payload: schemas.PhoneVerify,
                 user: dict = Depends(current_user)) -> schemas.UserOut:
    phone = _phone_or_422(payload.phone)
    key = f"link:{user['id']}:{phone}"
    row = db.login_code(key)
    if row is None or row["expires_at"] < time.time():
        raise ApiError("CODE_EXPIRED", "That code has expired. Ask for a "
                       "new one.", 400)
    if row["attempts"] >= MAX_ATTEMPTS:
        db.delete_login_code(key)
        raise ApiError("TOO_MANY_ATTEMPTS", "Too many wrong codes. Ask for "
                       "a new one.", 429)
    if not _twilio(twilio_verify.check, phone, payload.code):
        db.count_failed_login_code(key)
        left = MAX_ATTEMPTS - row["attempts"] - 1
        raise ApiError("CODE_INVALID", "That code is not right. "
                       f"{max(left, 0)} {'try' if left == 1 else 'tries'} left.", 400)
    owner = db.user_by_phone(phone)
    if owner is not None and owner["id"] != user["id"]:
        raise ApiError("PHONE_TAKEN", "That number is on another account.", 409)
    db.set_phone(user["id"], phone)
    db.delete_login_code(key)
    return _user_out(dict(db.user_by_id(user["id"])))


@auth_router.put("/me/avatar", response_model=schemas.UserOut)
def avatar_set(payload: schemas.AvatarIn,
               user: dict = Depends(current_user)) -> schemas.UserOut:
    """Set or replace the profile picture."""
    db.set_avatar(user["id"], payload.image)
    return _user_out(dict(db.user_by_id(user["id"])))


@auth_router.delete("/me/avatar", response_model=schemas.UserOut)
def avatar_remove(user: dict = Depends(current_user)) -> schemas.UserOut:
    db.remove_avatar(user["id"])
    return _user_out(dict(db.user_by_id(user["id"])))


@auth_router.delete("/me/phone", response_model=schemas.UserOut)
def phone_remove(user: dict = Depends(current_user)) -> schemas.UserOut:
    db.remove_phone(user["id"])
    return _user_out(dict(db.user_by_id(user["id"])))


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


@auth_router.patch("/me", response_model=schemas.UserOut)
def update_me(payload: schemas.UserUpdate,
              user: dict = Depends(current_user)) -> schemas.UserOut:
    """Change your display name or timezone. Only your own account."""
    fields = payload.model_dump(exclude_none=True)
    if fields:
        db.update_user(user["id"], **fields)
    return _user_out(dict(db.user_by_id(user["id"])))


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
            track_count=len(tracks),
            cover_url=next((t.cover_url for t in tracks if t.cover_url), None)))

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
    track_ids = db.loads(row["track_ids"], [])
    return schemas.PlaylistOut(
        id=row["id"], hobby_id=row["hobby_id"], name=row["name"],
        track_count=len(track_ids), generated_at=row["generated_at"],
        cover_url=db.first_cover(track_ids))


def _column(row, name: str):
    """Read a column that only some queries select."""
    return row[name] if name in row.keys() else None


def _track_out(row, liked_ids: set[int] | None = None) -> schemas.TrackOut:
    audio = row["audio_url"]
    return schemas.TrackOut(
        id=row["id"], title=row["title"], artist=row["artist"],
        genre=row["genre"], duration_ms=row["duration_ms"],
        audio_url=audio, cover_url=row["cover_url"],
        # The client must never have to guess this from a truthy string.
        playable=bool(audio),
        source=_column(row, "source"),
        liked=row["id"] in liked_ids if liked_ids is not None else False,
        liked_at=_column(row, "liked_at"),
        added_at=_column(row, "added_at"),
        played_at=_column(row, "played_at"),
    )


def _tracks_out(rows, user_id: int) -> list[schemas.TrackOut]:
    """Serialise a list, resolving every heart in one query."""
    liked = db.liked_track_ids(user_id)
    return [_track_out(r, liked) for r in rows]


def _user_playlist_out(row) -> schemas.UserPlaylistOut:
    return schemas.UserPlaylistOut(
        id=row["id"], name=row["name"], description=row["description"],
        cover_url=row["cover_url"] or _column(row, "derived_cover"),
        track_count=_column(row, "track_count") or 0,
        created_at=_column(row, "created_at"),
        updated_at=_column(row, "updated_at"))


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
        tracks=_tracks_out(
            db.tracks_by_ids(db.loads(row["track_ids"], [])), user["id"]))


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
        tracks=_tracks_out(
            db.tracks_by_ids(db.loads(refreshed["track_ids"], [])),
            user["id"]))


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
    return _tracks_out(db.search_tracks(q, limit), user["id"])


# ================================================== the music library
# Browsing the whole catalogue, liked songs, and hand-made playlists.
# Deliberately separate from /playlists, which is the hobby pipeline:
# regenerating recommendations must never disturb what a listener kept.
@catalogue_router.get("/tracks", response_model=schemas.TrackPage)
def browse_catalogue(
        q: str | None = Query(default=None, max_length=80),
        genre: str | None = Query(default=None, max_length=60),
        sort: str = Query(default="recent"),
        playable_only: bool = Query(default=False),
        limit: int = Query(default=50, ge=1, le=100),
        offset: int = Query(default=0, ge=0),
        user: dict = Depends(current_user)) -> schemas.TrackPage:
    """One page of the catalogue. Every row is discoverable, including
    the metadata-only ones, which come back with playable=false."""
    if sort not in db.BROWSE_SORTS:
        raise ApiError(
            "BAD_SORT",
            f"sort must be one of: {', '.join(sorted(db.BROWSE_SORTS))}", 422)

    rows = db.browse_tracks(search=q, genre=genre, sort=sort, limit=limit,
                            offset=offset, playable_only=playable_only)
    return schemas.TrackPage(
        tracks=_tracks_out(rows, user["id"]),
        total=db.count_tracks(search=q, genre=genre,
                              playable_only=playable_only),
        limit=limit, offset=offset)


@catalogue_router.get("/genres", response_model=list[schemas.GenreOut])
def list_genres(playable_only: bool = Query(default=True),
                minimum: int = Query(default=3, ge=1),
                user: dict = Depends(current_user)):
    """Only genres the catalogue really has. Nothing is invented here:
    a category with no tracks behind it would be a lie to the listener."""
    return [schemas.GenreOut(genre=r["genre"], track_count=r["n"])
            for r in db.genres_with_counts(playable_only, minimum)]


@catalogue_router.get("/mood/{mood}", response_model=list[schemas.TrackOut])
def tracks_for_mood(mood: str, limit: int = Query(default=50, ge=1, le=100),
                    user: dict = Depends(current_user)):
    """Tracks for a mood, scored by the same engine as the hobby playlists.

    This is what makes the Moods and Activities categories honest. The
    catalogue has no mood tags, so a mood category cannot be a metadata
    lookup; it is a nearest-neighbour query against the mood's target
    vector, exactly as section 5 defines it.
    """
    target = db.mood_vector(mood)
    if target is None:
        raise ApiError("MOOD_NOT_FOUND", f"No mood profile named {mood!r}", 404)

    picked = get_recommender().recommend(mood=mood, target=target, limit=limit)
    rows = db.tracks_by_ids([t.id for t in picked])
    return _tracks_out(rows, user["id"])


@catalogue_router.get("/search/all", response_model=schemas.SearchResults)
def search_everything(q: str = Query(min_length=1, max_length=80),
                      limit: int = Query(default=20, ge=1, le=50),
                      user: dict = Depends(current_user)):
    """Grouped results for the global search bar.

    Artists and genres are distinct values pulled off the matching
    tracks, not separate entities: the catalogue has no artist or album
    tables, so inventing them would mean inventing data.
    """
    rows = db.browse_tracks(search=q, sort="artist", limit=limit * 3)
    needle = q.strip().lower()
    return schemas.SearchResults(
        tracks=_tracks_out(rows[:limit], user["id"]),
        artists=sorted({r["artist"] for r in rows
                        if needle in (r["artist"] or "").lower()})[:8],
        genres=sorted({r["genre"] for r in rows
                       if r["genre"] and needle in r["genre"].lower()})[:8],
        playlists=[_user_playlist_out(p)
                   for p in db.user_playlists_for(user["id"])
                   if needle in p["name"].lower()][:8],
    )


# ---------------------------------------------------------- liked songs
@library_router.get("/likes", response_model=list[schemas.TrackOut])
def list_liked(limit: int = Query(default=500, ge=1, le=1000),
               offset: int = Query(default=0, ge=0),
               user: dict = Depends(current_user)):
    rows = db.liked_tracks(user["id"], limit, offset)
    # Every row here is liked by definition, so skip the extra query.
    return [_track_out(r, {r["id"] for r in rows}) for r in rows]


@library_router.put("/likes/{track_id}", status_code=204)
def like(track_id: int, user: dict = Depends(current_user)) -> Response:
    """PUT, not POST: liking twice is the same fact, not a second one."""
    if db.track_by_id(track_id) is None:
        raise ApiError("TRACK_NOT_FOUND", "No track with that id", 404)
    db.like_track(user["id"], track_id)
    return Response(status_code=204)


@library_router.delete("/likes/{track_id}", status_code=204)
def unlike(track_id: int, user: dict = Depends(current_user)) -> Response:
    db.unlike_track(user["id"], track_id)
    return Response(status_code=204)


# ------------------------------------------------------ user playlists
@library_router.get("/playlists", response_model=list[schemas.UserPlaylistOut])
def list_user_playlists(user: dict = Depends(current_user)):
    return [_user_playlist_out(r) for r in db.user_playlists_for(user["id"])]


@library_router.post("/playlists", response_model=schemas.UserPlaylistDetail,
                     status_code=201)
def create_playlist(payload: schemas.UserPlaylistCreate,
                    user: dict = Depends(current_user)):
    playlist_id = db.create_user_playlist(
        user["id"], payload.name.strip(), payload.description)
    if payload.track_ids:
        db.add_tracks_to_playlist(playlist_id, payload.track_ids)
    return _user_playlist_detail(playlist_id, user["id"])


def _user_playlist_detail(playlist_id: int,
                          user_id: int) -> schemas.UserPlaylistDetail:
    row = db.user_playlist_by_id(playlist_id, user_id)
    if row is None:
        raise ApiError("PLAYLIST_NOT_FOUND", "No playlist with that id", 404)

    tracks = db.user_playlist_tracks(playlist_id)
    cover = row["cover_url"] or next(
        (t["cover_url"] for t in tracks if t["cover_url"]), None)
    return schemas.UserPlaylistDetail(
        id=row["id"], name=row["name"], description=row["description"],
        cover_url=cover, track_count=len(tracks),
        created_at=row["created_at"], updated_at=row["updated_at"],
        tracks=_tracks_out(tracks, user_id),
        share_token=db.share_token_for(playlist_id))


@library_router.get("/playlists/{playlist_id}",
                    response_model=schemas.UserPlaylistDetail)
def get_user_playlist(playlist_id: int, user: dict = Depends(current_user)):
    return _user_playlist_detail(playlist_id, user["id"])


@library_router.patch("/playlists/{playlist_id}",
                      response_model=schemas.UserPlaylistDetail)
def rename_playlist(playlist_id: int, payload: schemas.UserPlaylistPatch,
                    user: dict = Depends(current_user)):
    if db.user_playlist_by_id(playlist_id, user["id"]) is None:
        raise ApiError("PLAYLIST_NOT_FOUND", "No playlist with that id", 404)

    fields = payload.model_dump(exclude_none=True)
    if "cover_image" in fields:
        # "" clears it, and the cover falls back to the first song's art.
        fields["cover_url"] = fields.pop("cover_image") or None
    if fields:
        db.update_user_playlist(playlist_id, user["id"], **fields)
    return _user_playlist_detail(playlist_id, user["id"])


@library_router.delete("/playlists/{playlist_id}", status_code=204)
def delete_playlist(playlist_id: int,
                    user: dict = Depends(current_user)) -> Response:
    """The client confirms first; the server just checks ownership."""
    if not db.delete_user_playlist(playlist_id, user["id"]):
        raise ApiError("PLAYLIST_NOT_FOUND", "No playlist with that id", 404)
    return Response(status_code=204)


@library_router.post("/playlists/{playlist_id}/tracks",
                     response_model=schemas.UserPlaylistDetail)
def add_playlist_tracks(playlist_id: int, payload: schemas.TrackIds,
                        user: dict = Depends(current_user)):
    if db.user_playlist_by_id(playlist_id, user["id"]) is None:
        raise ApiError("PLAYLIST_NOT_FOUND", "No playlist with that id", 404)

    known = {r["id"] for r in db.tracks_by_ids(payload.track_ids)}
    unknown = [t for t in payload.track_ids if t not in known]
    if unknown:
        raise ApiError("TRACK_NOT_FOUND",
                       f"No track with id {unknown[0]}", 404)

    db.add_tracks_to_playlist(playlist_id, payload.track_ids)
    return _user_playlist_detail(playlist_id, user["id"])


@library_router.delete("/playlists/{playlist_id}/tracks/{track_id}",
                       response_model=schemas.UserPlaylistDetail)
def remove_playlist_track(playlist_id: int, track_id: int,
                          user: dict = Depends(current_user)):
    if db.user_playlist_by_id(playlist_id, user["id"]) is None:
        raise ApiError("PLAYLIST_NOT_FOUND", "No playlist with that id", 404)
    db.remove_track_from_playlist(playlist_id, track_id)
    return _user_playlist_detail(playlist_id, user["id"])


@library_router.put("/playlists/{playlist_id}/order",
                    response_model=schemas.UserPlaylistDetail)
def reorder_playlist(playlist_id: int, payload: schemas.TrackIds,
                     user: dict = Depends(current_user)):
    if db.user_playlist_by_id(playlist_id, user["id"]) is None:
        raise ApiError("PLAYLIST_NOT_FOUND", "No playlist with that id", 404)
    db.reorder_playlist_tracks(playlist_id, payload.track_ids)
    return _user_playlist_detail(playlist_id, user["id"])


# ------------------------------------------------------------- sharing
@library_router.post("/playlists/{playlist_id}/share",
                     response_model=schemas.ShareOut)
def share_playlist(playlist_id: int, user: dict = Depends(current_user)):
    """Make, or hand back, the read-only public link for a playlist."""
    if db.user_playlist_by_id(playlist_id, user["id"]) is None:
        raise ApiError("PLAYLIST_NOT_FOUND", "No playlist with that id", 404)
    return schemas.ShareOut(token=db.create_share(playlist_id))


@library_router.delete("/playlists/{playlist_id}/share", status_code=204)
def unshare_playlist(playlist_id: int,
                     user: dict = Depends(current_user)) -> Response:
    """Stop sharing. The old link stops working at once."""
    if db.user_playlist_by_id(playlist_id, user["id"]) is None:
        raise ApiError("PLAYLIST_NOT_FOUND", "No playlist with that id", 404)
    db.revoke_share(playlist_id)
    return Response(status_code=204)


@shared_router.get("/{token}", response_model=schemas.SharedPlaylistOut)
def open_shared(token: str = Path(min_length=8, max_length=64)):
    """A shared playlist, readable with no account. Read-only by design:
    this router has no route that writes anything."""
    row = db.shared_playlist(token)
    if row is None:
        raise ApiError("SHARE_NOT_FOUND",
                       "This playlist is not shared, or the link was turned off",
                       404)
    tracks = db.user_playlist_tracks(row["id"])
    cover = row["cover_url"] or next(
        (t["cover_url"] for t in tracks if t["cover_url"]), None)
    return schemas.SharedPlaylistOut(
        name=row["name"], description=row["description"], cover_url=cover,
        owner_name=row["owner_name"], track_count=len(tracks),
        # No listener here, so no hearts: liked stays false for everyone.
        tracks=[_track_out(t) for t in tracks])


# ---------------------------------------------------- recently played
@library_router.get("/recent", response_model=list[schemas.TrackOut])
def list_recent(limit: int = Query(default=20, ge=1, le=50),
                user: dict = Depends(current_user)):
    return _tracks_out(db.recently_played_tracks(user["id"], limit),
                       user["id"])


@library_router.post("/recent/{track_id}", status_code=204)
def log_recent(track_id: int,
               user: dict = Depends(current_user)) -> Response:
    """Called by the player when a track actually starts."""
    if db.track_by_id(track_id) is None:
        raise ApiError("TRACK_NOT_FOUND", "No track with that id", 404)
    db.log_play(user["id"], track_id)
    return Response(status_code=204)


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
