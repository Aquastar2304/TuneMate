"""Recorded Songs: what the listener recorded with the microphone.

How it fits together:
- The phone records, cleans and encodes the audio itself (frontend
  src/record/). Nothing is sent until the listener presses Save.
- Save creates the recording's details here, then uploads each version
  ('original', and 'cleaned' when there is room) as the request body.
- The audio is stored in the database the rest of the app already uses,
  split into 256 KB chunks in a table of their own, so no row is large and a
  seek reads only the chunks it needs. Each file and each listener's total
  are capped (config.RECORDING_*).
- Recordings are private. They are listed only to their owner, and played
  through links signed for one recording, one version and one owner, which
  expire after a few hours. An <audio> element cannot send the
  Authorization header, which is why the link carries its own proof.
"""

from __future__ import annotations

import datetime as dt
import json
import re

import jwt
from fastapi import APIRouter, Depends, Path, Query, Request, Response, status
from starlette.concurrency import run_in_threadpool

from . import config, db, schemas
from .security import ALGORITHM, ApiError, jwt_secret

CHUNK = 256 * 1024
LINK_HOURS = 12
# What a browser's recorder or TuneMate's own encoder makes, and the bytes
# each kind of file starts with, so the name on the upload can't lie.
MIMES = {
    "audio/webm": lambda b: b[:4] == b"\x1a\x45\xdf\xa3",
    "audio/ogg": lambda b: b[:4] == b"OggS",
    "audio/mp4": lambda b: b[4:8] == b"ftyp",
    "audio/wav": lambda b: b[:4] == b"RIFF" and b[8:12] == b"WAVE",
}
ALIASES = {"video/webm": "audio/webm", "audio/x-wav": "audio/wav",
           "audio/wave": "audio/wav", "audio/x-m4a": "audio/mp4", "audio/m4a": "audio/mp4"}

API_PREFIX = "/api/v1"


def max_file_bytes() -> int:
    return int(config.RECORDING_MAX_FILE_MB * 1024 * 1024)


def quota_bytes() -> int:
    return int(config.RECORDING_QUOTA_MB * 1024 * 1024)


# ================================================================ storage
def used_bytes(user_id: int) -> int:
    rows = db.query("SELECT COALESCE(SUM(f.size), 0) AS used FROM recording_files f "
                    "JOIN recordings r ON r.id = f.recording_id WHERE r.user_id = ?", (user_id,))
    return int(rows[0]["used"]) if rows else 0


def _row(recording_id: int, user_id: int):
    rows = db.query("SELECT * FROM recordings WHERE id = ? AND user_id = ?",
                    (recording_id, user_id))
    if not rows:
        raise ApiError("RECORDING_NOT_FOUND", "That recording doesn't exist", 404)
    return dict(rows[0])


def _files(recording_ids: list[int]) -> dict[int, dict[str, dict]]:
    if not recording_ids:
        return {}
    marks = ",".join("?" * len(recording_ids))
    out: dict[int, dict[str, dict]] = {}
    for f in db.query(f"SELECT id, recording_id, version, mime, size, chunk_size FROM recording_files "
                      f"WHERE recording_id IN ({marks})", tuple(recording_ids)):
        out.setdefault(f["recording_id"], {})[f["version"]] = dict(f)
    return out


def store_file(recording_id: int, version: str, mime: str, data: bytes) -> None:
    """Save one version's audio, replacing any earlier upload of it."""
    conn = db.connect()
    try:
        old = conn.execute("SELECT id FROM recording_files WHERE recording_id = ? AND version = ?",
                           (recording_id, version)).fetchall()
        for row in old:
            conn.execute("DELETE FROM recording_chunks WHERE file_id = ?", (row["id"],))
        conn.execute("DELETE FROM recording_files WHERE recording_id = ? AND version = ?",
                     (recording_id, version))
        cursor = conn.execute(
            "INSERT INTO recording_files (recording_id, version, mime, size, chunk_size) "
            "VALUES (?, ?, ?, ?, ?)", (recording_id, version, mime, len(data), CHUNK))
        file_id = cursor.lastrowid
        conn.executemany(
            "INSERT INTO recording_chunks (file_id, seq, data) VALUES (?, ?, ?)",
            [(file_id, n, data[at:at + CHUNK]) for n, at in enumerate(range(0, len(data), CHUNK))])
        conn.commit()
    except Exception:
        conn.rollback()
        raise
    finally:
        conn.close()


def read_range(file: dict, start: int, end: int) -> bytes:
    """Bytes start..end (inclusive) of a stored file."""
    size = file["chunk_size"]
    first, last = start // size, end // size
    rows = db.query("SELECT seq, data FROM recording_chunks WHERE file_id = ? AND seq BETWEEN ? AND ? "
                    "ORDER BY seq", (file["id"], first, last))
    blob = b"".join(bytes(r["data"]) for r in rows)
    offset = start - first * size
    return blob[offset:offset + (end - start + 1)]


def forget_unfinished(user_id: int) -> None:
    """A save that never uploaded any audio (the app closed mid-way) is
    removed after an hour, so it never shows up half-made."""
    cutoff = (dt.datetime.now(dt.timezone.utc) - dt.timedelta(hours=1)).strftime("%Y-%m-%d %H:%M:%S")
    db.execute("DELETE FROM recordings WHERE user_id = ? AND created_at < ? AND NOT EXISTS "
               "(SELECT 1 FROM recording_files f WHERE f.recording_id = recordings.id)",
               (user_id, cutoff))


# ================================================================== links
def sign_link(recording_id: int, user_id: int, version: str, hours: int = LINK_HOURS) -> str:
    now = dt.datetime.now(dt.timezone.utc)
    payload = {"typ": "rec", "rid": recording_id, "uid": user_id, "v": version,
               "exp": int((now + dt.timedelta(hours=hours)).timestamp())}
    signed = jwt.encode(payload, jwt_secret(), algorithm=ALGORITHM)
    return f"{API_PREFIX}/recordings/{recording_id}/audio/{version}?t={signed}"


def check_link(token: str, recording_id: int, version: str) -> int:
    try:
        payload = jwt.decode(token, jwt_secret(), algorithms=[ALGORITHM])
    except jwt.ExpiredSignatureError:
        raise ApiError("LINK_EXPIRED", "This link has expired", 403)
    except jwt.InvalidTokenError:
        raise ApiError("FORBIDDEN", "Not allowed", 403)
    if payload.get("typ") != "rec" or payload.get("rid") != recording_id or payload.get("v") != version:
        raise ApiError("FORBIDDEN", "Not allowed", 403)
    return int(payload["uid"])


# ================================================================ answers
def _out(row: dict, files: dict[str, dict]) -> schemas.RecordingOut:
    versions = {v: schemas.RecordingFileOut(mime=f["mime"], size=f["size"],
                                             url=sign_link(row["id"], row["user_id"], v))
                for v, f in files.items()}
    preferred = row["preferred"] if row["preferred"] in versions else (
        "cleaned" if "cleaned" in versions else "original")
    return schemas.RecordingOut(
        id=row["id"], title=row["title"], duration_ms=row["duration_ms"],
        recorded_at=row["recorded_at"], created_at=row["created_at"],
        preferred=preferred, processing=db.loads(row["processing"], {}),
        peaks=db.loads(row["peaks"], []), versions=versions, ready=bool(versions))


def _one(recording_id: int, user_id: int) -> schemas.RecordingOut:
    row = _row(recording_id, user_id)
    return _out(row, _files([recording_id]).get(recording_id, {}))


# ================================================================ routes
def _signed_in(request: Request) -> dict:
    from .routers import current_user       # the one definition of "signed in"
    return current_user(request.headers.get("authorization", ""))


me_router = APIRouter(prefix="/me/recordings", tags=["recordings"])
audio_router = APIRouter(prefix="/recordings", tags=["recordings"])


@me_router.get("", response_model=schemas.RecordingsOut)
def list_recordings(user: dict = Depends(_signed_in)) -> schemas.RecordingsOut:
    forget_unfinished(user["id"])
    rows = [dict(r) for r in db.query(
        "SELECT * FROM recordings WHERE user_id = ? ORDER BY recorded_at DESC, id DESC", (user["id"],))]
    files = _files([r["id"] for r in rows])
    items = [_out(r, files.get(r["id"], {})) for r in rows]
    return schemas.RecordingsOut(
        items=[i for i in items if i.ready], used_bytes=used_bytes(user["id"]),
        quota_bytes=quota_bytes(), max_file_bytes=max_file_bytes(),
        max_minutes=config.RECORDING_MAX_MINUTES)


@me_router.post("", response_model=schemas.RecordingOut, status_code=status.HTTP_201_CREATED)
def create_recording(payload: schemas.RecordingIn,
                     user: dict = Depends(_signed_in)) -> schemas.RecordingOut:
    if payload.duration_ms > config.RECORDING_MAX_MINUTES * 60_000 + 5_000:
        raise ApiError("RECORDING_TOO_LONG",
                       f"Recordings can be up to {config.RECORDING_MAX_MINUTES} minutes", 413)
    if used_bytes(user["id"]) >= quota_bytes():
        raise ApiError("STORAGE_FULL", "Your recordings storage is full. Delete a recording to make room.", 413)
    recorded = payload.recorded_at
    if recorded.tzinfo is not None:
        recorded = recorded.astimezone(dt.timezone.utc).replace(tzinfo=None)
    conn = db.connect()
    try:
        cursor = conn.execute(
            "INSERT INTO recordings (user_id, title, duration_ms, recorded_at, preferred, processing, peaks) "
            "VALUES (?, ?, ?, ?, ?, ?, ?)",
            (user["id"], payload.title, payload.duration_ms, recorded.strftime("%Y-%m-%d %H:%M:%S"),
             payload.preferred, json.dumps(payload.processing)[:8000],
             json.dumps([round(max(0.0, min(1.0, p)), 3) for p in payload.peaks])))
        conn.commit()
        new_id = cursor.lastrowid
    finally:
        conn.close()
    return _one(new_id, user["id"])


@me_router.put("/{recording_id}/files/{version}", response_model=schemas.RecordingOut)
async def upload_file(request: Request,
                      recording_id: int = Path(ge=1),
                      version: str = Path(pattern="^(original|cleaned)$")) -> schemas.RecordingOut:
    user = await run_in_threadpool(_signed_in, request)
    await run_in_threadpool(_row, recording_id, user["id"])          # yours, or 404
    mime = (request.headers.get("content-type") or "").split(";")[0].strip().lower()
    mime = ALIASES.get(mime, mime)
    if mime not in MIMES:
        raise ApiError("UNSUPPORTED_AUDIO", "That audio format isn't supported", 415)
    limit = max_file_bytes()
    too_big = ApiError("FILE_TOO_LARGE",
                       f"A recording file can be up to {config.RECORDING_MAX_FILE_MB:g} MB", 413)
    declared = request.headers.get("content-length")
    if declared and declared.isdigit() and int(declared) > limit:
        raise too_big
    body = bytearray()
    async for part in request.stream():
        body.extend(part)
        if len(body) > limit:
            raise too_big
    data = bytes(body)
    if len(data) < 64 or not MIMES[mime](data):
        raise ApiError("BAD_AUDIO", "That file isn't audio TuneMate can play", 422)

    def save() -> schemas.RecordingOut:
        existing = _files([recording_id]).get(recording_id, {}).get(version)
        used = used_bytes(user["id"]) - (existing["size"] if existing else 0)
        if used + len(data) > quota_bytes():
            raise ApiError("STORAGE_FULL",
                           "Not enough room left for this recording. Delete a recording to make room.", 413)
        store_file(recording_id, version, mime, data)
        return _one(recording_id, user["id"])

    return await run_in_threadpool(save)


@me_router.patch("/{recording_id}", response_model=schemas.RecordingOut)
def edit_recording(payload: schemas.RecordingPatch, recording_id: int = Path(ge=1),
                   user: dict = Depends(_signed_in)) -> schemas.RecordingOut:
    _row(recording_id, user["id"])
    if payload.title is not None:
        db.execute("UPDATE recordings SET title = ? WHERE id = ? AND user_id = ?",
                   (payload.title, recording_id, user["id"]))
    if payload.preferred is not None:
        if payload.preferred not in _files([recording_id]).get(recording_id, {}):
            raise ApiError("VERSION_MISSING", f"This recording has no {payload.preferred} version", 409)
        db.execute("UPDATE recordings SET preferred = ? WHERE id = ? AND user_id = ?",
                   (payload.preferred, recording_id, user["id"]))
    return _one(recording_id, user["id"])


@me_router.delete("/{recording_id}", status_code=status.HTTP_204_NO_CONTENT)
def delete_recording(recording_id: int = Path(ge=1),
                     user: dict = Depends(_signed_in)) -> Response:
    _row(recording_id, user["id"])
    # Every version and every stored chunk goes with it. ON DELETE CASCADE
    # would do it too; done explicitly so it holds wherever cascades are off.
    conn = db.connect()
    try:
        file_ids = [r["id"] for r in conn.execute(
            "SELECT id FROM recording_files WHERE recording_id = ?", (recording_id,)).fetchall()]
        for file_id in file_ids:
            conn.execute("DELETE FROM recording_chunks WHERE file_id = ?", (file_id,))
        conn.execute("DELETE FROM recording_files WHERE recording_id = ?", (recording_id,))
        conn.execute("DELETE FROM recordings WHERE id = ? AND user_id = ?", (recording_id, user["id"]))
        conn.commit()
    finally:
        conn.close()
    return Response(status_code=status.HTTP_204_NO_CONTENT)


_RANGE = re.compile(r"^bytes=(\d*)-(\d*)$")


@audio_router.get("/{recording_id}/audio/{version}")
def stream(request: Request, recording_id: int = Path(ge=1),
           version: str = Path(pattern="^(original|cleaned)$"),
           t: str = Query(min_length=10, max_length=2000)) -> Response:
    owner = check_link(t, recording_id, version)
    _row(recording_id, owner)                       # deleted since the link was made: 404
    file = _files([recording_id]).get(recording_id, {}).get(version)
    if not file:
        raise ApiError("RECORDING_NOT_FOUND", "That recording doesn't exist", 404)
    total = file["size"]
    headers = {"Accept-Ranges": "bytes", "Cache-Control": "private, max-age=3600",
               "X-Content-Type-Options": "nosniff"}
    match = _RANGE.match(request.headers.get("range", "").strip())
    if not match or (not match.group(1) and not match.group(2)):
        return Response(read_range(file, 0, total - 1), media_type=file["mime"], headers=headers)
    first, last = match.group(1), match.group(2)
    if first:
        start, end = int(first), min(int(last) if last else total - 1, total - 1)
    else:                                            # "bytes=-500": the last 500
        start, end = max(0, total - int(last)), total - 1
    if start >= total or start > end:
        return Response(status_code=416, headers={**headers, "Content-Range": f"bytes */{total}"})
    return Response(read_range(file, start, end), status_code=206, media_type=file["mime"],
                    headers={**headers, "Content-Range": f"bytes {start}-{end}/{total}"})
