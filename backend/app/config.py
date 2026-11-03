"""Environment configuration.

Reads backend/.env if present, else falls back to the documented defaults so
`python slice.py` and the phase-1 scripts run with no setup at all.
"""

import os
from pathlib import Path

BACKEND_DIR = Path(__file__).resolve().parent.parent
DATA_DIR = BACKEND_DIR / "data"
RAW_DIR = DATA_DIR / "raw"


def _load_dotenv() -> None:
    env_file = BACKEND_DIR / ".env"
    if not env_file.exists():
        return
    for line in env_file.read_text(encoding="utf-8").splitlines():
        line = line.strip()
        if not line or line.startswith("#") or "=" not in line:
            continue
        key, _, value = line.partition("=")
        os.environ.setdefault(key.strip(), value.strip())


_load_dotenv()

DATABASE_URL = os.getenv("DATABASE_URL", "sqlite:///./tunemate.db")
JAMENDO_CLIENT_ID = os.getenv("JAMENDO_CLIENT_ID", "")
JWT_SECRET = os.getenv("JWT_SECRET", "")
JWT_EXPIRY_HOURS = int(os.getenv("JWT_EXPIRY_HOURS", "168"))
INTERNAL_TICK_SECRET = os.getenv("INTERNAL_TICK_SECRET", "")
VAPID_PUBLIC_KEY = os.getenv("VAPID_PUBLIC_KEY", "")
VAPID_PRIVATE_KEY = os.getenv("VAPID_PRIVATE_KEY", "")
# Web Push requires a contact the push service can reach if a sender
# misbehaves; it is sent as the "sub" VAPID claim.
VAPID_CONTACT = os.getenv("VAPID_CONTACT", "admin@example.com")
ALLOWED_ORIGINS = os.getenv("ALLOWED_ORIGINS", "http://localhost:5173")


def sqlite_path() -> Path:
    """Resolve DATABASE_URL to a concrete SQLite file path."""
    url = DATABASE_URL
    if not url.startswith("sqlite"):
        raise ValueError(
            f"Only sqlite:// URLs are supported in tiers 1-2, got: {url!r}"
        )
    raw = url.split("///", 1)[1] if "///" in url else "tunemate.db"
    path = Path(raw)
    return path if path.is_absolute() else (BACKEND_DIR / raw).resolve()
