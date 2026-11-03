"""Password hashing and JWT issuing.

Section 8: JWT plus bcrypt, stateless. Nothing here touches the database -
the routers do the lookup and call in here to check the result.
"""

from __future__ import annotations

import datetime as dt
import secrets

import bcrypt
import jwt

from . import config

ALGORITHM = "HS256"
BCRYPT_ROUNDS = 12          # section 7 specifies cost factor 12

_EPHEMERAL: str | None = None


class ApiError(Exception):
    """One error shape for the whole API (section 9).

        {"error": {"code": ..., "message": ..., "status": ...}}
    """

    def __init__(self, code: str, message: str, status: int = 400) -> None:
        super().__init__(message)
        self.code = code
        self.message = message
        self.status = status

    def payload(self) -> dict:
        return {"error": {"code": self.code, "message": self.message,
                          "status": self.status}}


def jwt_secret() -> str:
    """The signing key, or a random one per process in development.

    A missing secret must never silently become a predictable default. A
    random per-process key logs everyone out on restart, which is harmless
    in development and impossible to miss in deployment.
    """
    global _EPHEMERAL
    secret = config.JWT_SECRET
    if secret:
        return secret
    if _EPHEMERAL is None:
        _EPHEMERAL = secrets.token_urlsafe(48)
    return _EPHEMERAL


def hash_password(password: str) -> str:
    return bcrypt.hashpw(password.encode("utf-8"),
                         bcrypt.gensalt(rounds=BCRYPT_ROUNDS)).decode("utf-8")


def verify_password(password: str, password_hash: str) -> bool:
    try:
        return bcrypt.checkpw(password.encode("utf-8"),
                              password_hash.encode("utf-8"))
    except (ValueError, TypeError):
        return False


def create_access_token(user_id: int,
                        expires_hours: int | None = None) -> str:
    hours = config.JWT_EXPIRY_HOURS if expires_hours is None else expires_hours
    now = dt.datetime.now(dt.timezone.utc)
    payload = {
        "sub": str(user_id),
        "iat": int(now.timestamp()),
        "exp": int((now + dt.timedelta(hours=hours)).timestamp()),
    }
    return jwt.encode(payload, jwt_secret(), algorithm=ALGORITHM)


def decode_token(token: str) -> int:
    """Return the user id, or raise ApiError(401)."""
    try:
        payload = jwt.decode(token, jwt_secret(), algorithms=[ALGORITHM])
    except jwt.ExpiredSignatureError:
        raise ApiError("TOKEN_EXPIRED", "Your session has expired", 401)
    except jwt.InvalidTokenError:
        raise ApiError("INVALID_TOKEN", "Could not validate credentials", 401)

    subject = payload.get("sub")
    if subject is None:
        raise ApiError("INVALID_TOKEN", "Token carries no subject", 401)
    return int(subject)
