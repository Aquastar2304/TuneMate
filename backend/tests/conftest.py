"""Point every test at a throwaway database before app.config is imported."""

import os
import sys
import tempfile
from pathlib import Path

BACKEND_DIR = Path(__file__).resolve().parent.parent
sys.path.insert(0, str(BACKEND_DIR))

_TMP = Path(tempfile.mkdtemp(prefix="tunemate-test-"))

# Never send real email from a test run, whatever backend/.env holds: blank
# values win over the .env file, which only fills variables that are unset.
for _key in ("BREVO_API_KEY", "MAIL_FROM", "SMTP_USER", "SMTP_PASSWORD",
             "TWILIO_ACCOUNT_SID", "TWILIO_AUTH_TOKEN", "TWILIO_VERIFY_SID"):
    os.environ[_key] = ""

# The suite runs on a throwaway SQLite file by default. Set
# TUNEMATE_TEST_POSTGRES_URL to run the very same tests against Postgres,
# which is how the hosted-database path is proven equivalent.
_PG = os.environ.get("TUNEMATE_TEST_POSTGRES_URL", "").strip()

if _PG:
    from urllib.parse import urlparse

    # The schema is dropped below, so refuse anything but a local server.
    # A production database URL pasted here by mistake must never be wiped.
    _host = (urlparse(_PG).hostname or "").lower()
    if _host not in {"localhost", "127.0.0.1", "::1"}:
        raise SystemExit(
            f"TUNEMATE_TEST_POSTGRES_URL must point at a local server, "
            f"not {_host!r}: the test run drops its schema.")

    import psycopg

    with psycopg.connect(_PG, autocommit=True) as _conn:
        _conn.execute("DROP SCHEMA IF EXISTS public CASCADE")
        _conn.execute("CREATE SCHEMA public")
    os.environ["DATABASE_URL"] = _PG
else:
    os.environ["DATABASE_URL"] = f"sqlite:///{(_TMP / 'test.db').as_posix()}"

FIXTURES = Path(__file__).resolve().parent / "fixtures"
