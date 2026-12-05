"""FastAPI application. Deployment runs `uvicorn app.main:app`.

Everything hangs off one process (section 3), which keeps deployment to a
single container and a single database.

The models load once, in the lifespan handler. Section 8 is blunt about
why: loading spaCy and SBERT per request adds 3-8 seconds and makes a live
demo look broken.
"""

from __future__ import annotations

import contextlib
import logging
import time

from fastapi import FastAPI, Request
from fastapi.exceptions import RequestValidationError
from fastapi.middleware.cors import CORSMiddleware
from fastapi.responses import JSONResponse
from starlette.exceptions import HTTPException as StarletteHTTPException

from . import config, db, mailer, recordings, routers
from .recommend import EmptyCatalogue
from .security import ApiError

API_PREFIX = "/api/v1"

log = logging.getLogger("tunemate")


@contextlib.asynccontextmanager
async def lifespan(app: FastAPI):
    db.init_db()

    # A host with an ephemeral filesystem and no shell (Render's free tier)
    # cannot be seeded by hand, and *.db is gitignored, so the catalogue
    # would arrive empty and every playlist build would fail. Loading the
    # committed seed here makes the deployed API self-sufficient.
    from .seed import seed_tracks_if_empty
    seed_tracks_if_empty()

    # The reviewed regional catalogue (data/regional/tracks.json). Skipped
    # in one query when the file has not changed since the last boot. A
    # problem here must not stop the API: the rest of the app still works.
    from .regional import load_audius_rights, load_regional_catalogue
    try:
        load_regional_catalogue()
    except Exception:                                   # noqa: BLE001
        log.exception("regional catalogue could not be applied")
    # Which Audius songs their artists allow to be downloaded.
    try:
        load_audius_rights()
    except Exception:                                   # noqa: BLE001
        log.exception("Audius download rights could not be applied")

    began = time.perf_counter()
    from .pipeline import get_pipeline
    from .recommend import get_recommender

    get_pipeline()                      # spaCy + SBERT, once
    try:
        catalogue = len(get_recommender())
    except EmptyCatalogue:
        # An empty tracks table must not stop the API booting: the NLP
        # endpoints still work, and /health reports the gap.
        log.warning("tracks table is empty - run scripts/ingest_tracks.py")
        catalogue = 0

    # Without JWT_SECRET, security.jwt_secret() mints a random key per
    # process. A free-tier host sleeps when idle, so every cold start would
    # then invalidate every token already issued and the client would get
    # 401s on requests that worked minutes earlier. Say so loudly.
    if not config.JWT_SECRET:
        log.warning(
            "JWT_SECRET is not set: tokens are signed with a random "
            "per-process key and every restart will sign all users out. "
            "Set JWT_SECRET in the host's environment.")

    app.state.catalogue_size = catalogue
    app.state.jwt_secret_set = bool(config.JWT_SECRET)
    app.state.models_loaded = True
    log.info("models ready in %.1fs, %d tracks",
             time.perf_counter() - began, catalogue)
    yield


app = FastAPI(
    title="TuneMate API",
    version="1.0.0",
    summary="Hobby-aware music recommendation and reminder system",
    description=(
        "Type a paragraph about your routine; get the right playlist at "
        "the right time.\n\n"
        "`POST /hobbies/analyze` returns structured hobbies without saving "
        "anything, so a wrong extraction never reaches the database. "
        "`POST /hobbies/confirm` persists the reviewed version and builds "
        "a playlist for each hobby."
    ),
    lifespan=lifespan,
)

app.add_middleware(
    CORSMiddleware,
    allow_origins=[o.strip() for o in config.ALLOWED_ORIGINS.split(",")
                   if o.strip()],
    allow_credentials=True,
    allow_methods=["*"],
    allow_headers=["*"],
)


# --------------------------------------------------------- error shape
# Section 9: one shape for every error, so the client has one code path.
@app.exception_handler(ApiError)
async def api_error_handler(request: Request, exc: ApiError) -> JSONResponse:
    return JSONResponse(status_code=exc.status, content=exc.payload())


@app.exception_handler(EmptyCatalogue)
async def empty_catalogue_handler(request: Request,
                                  exc: EmptyCatalogue) -> JSONResponse:
    """Same shape as every other error, so the response carries CORS headers.

    Without this the exception would reach uvicorn and the browser would see
    a bodiless 500 with no Access-Control-Allow-Origin header, which reads
    like a CORS misconfiguration and hides the real cause.
    """
    return JSONResponse(
        status_code=exc.status,
        content={"error": {"code": exc.code, "message": exc.message,
                           "status": exc.status}},
    )


@app.exception_handler(StarletteHTTPException)
async def http_error_handler(request: Request,
                             exc: StarletteHTTPException) -> JSONResponse:
    codes = {401: "NOT_AUTHENTICATED", 403: "FORBIDDEN", 404: "NOT_FOUND",
             405: "METHOD_NOT_ALLOWED", 409: "CONFLICT"}
    return JSONResponse(
        status_code=exc.status_code,
        content={"error": {"code": codes.get(exc.status_code, "HTTP_ERROR"),
                           "message": str(exc.detail),
                           "status": exc.status_code}},
    )


@app.exception_handler(RequestValidationError)
async def validation_error_handler(request: Request,
                                   exc: RequestValidationError) -> JSONResponse:
    first = exc.errors()[0] if exc.errors() else {}
    field = ".".join(str(p) for p in first.get("loc", ())[1:]) or "body"
    return JSONResponse(
        status_code=422,
        content={"error": {"code": "VALIDATION_ERROR",
                           "message": f"{field}: {first.get('msg', 'invalid')}",
                           "status": 422}},
    )


# ------------------------------------------------------------- routing
for _router in (routers.auth_router, routers.hobbies_router,
                routers.playlists_router, routers.tracks_router,
                routers.feedback_router,
                routers.catalogue_router, routers.library_router,
                routers.shared_router,
                routers.me_router, routers.reference_router, routers.regional_router,
                routers.internal_router,
                recordings.me_router, recordings.audio_router):
    app.include_router(_router, prefix=API_PREFIX)


@app.get("/health", tags=["internal"])
def health() -> dict:
    """Liveness check for the host. No auth, by design (section 9)."""
    return {
        "status": "ok",
        "tracks": getattr(app.state, "catalogue_size", 0),
        "models_loaded": getattr(app.state, "models_loaded", False),
        # Surfaced so a deploy check can spot the cold-start logout trap
        # without reading the logs. Never the value, only whether it is set.
        "jwt_secret_set": getattr(app.state, "jwt_secret_set", False),
        # Whether sign-up asks for an emailed code. Never any mail settings.
        "email_verification": mailer.enabled(),
        # Which engine holds the data, so a deploy check can confirm the
        # hosted Postgres is in use (SQLite on the free host is wiped on
        # every restart). Only the engine's name, never the URL.
        "database": "postgres" if db.is_postgres() else "sqlite",
    }
