"""Sign-up email verification: codes, expiry, retries, resend, bypass.

The mail service is replaced by a fake that records each code, so these
run offline and never send a real email.
"""

import time

import pytest
from fastapi.testclient import TestClient

from app import config, db, mailer, routers
from app.main import app

API = "/api/v1"


@pytest.fixture()
def outbox(monkeypatch):
    """Turn verification on, and capture codes instead of emailing them."""
    sent = []
    monkeypatch.setattr(config, "BREVO_API_KEY", "test-key")
    monkeypatch.setattr(config, "MAIL_FROM", "codes@tunemate.dev")
    monkeypatch.setattr(mailer, "send_code",
                        lambda to, name, code, minutes: sent.append(
                            {"to": to, "name": name, "code": code}))
    return sent


@pytest.fixture(scope="module")
def client():
    db.init_db()
    with TestClient(app) as test_client:
        yield test_client


def _start(client, email, password="a-good-password", name="Asha"):
    return client.post(f"{API}/auth/register/start", json={
        "email": email, "password": password, "display_name": name,
        "timezone": "Asia/Kolkata"})


def _verify(client, email, code):
    return client.post(f"{API}/auth/register/verify",
                       json={"email": email, "code": code})


def _wrong(code: str) -> str:
    return f"{(int(code) + 1) % 1_000_000:06d}"


def test_the_right_code_creates_the_account(client, outbox):
    started = _start(client, "Verify.Me@tunemate.dev")
    assert started.status_code == 202, started.text
    body = started.json()
    assert body["verification_required"] is True
    assert body["access_token"] is None
    assert db.user_by_email("verify.me@tunemate.dev") is None   # not yet

    assert len(outbox) == 1 and outbox[0]["to"] == "verify.me@tunemate.dev"
    code = outbox[0]["code"]
    assert len(code) == 6 and code.isdigit()

    done = _verify(client, "verify.me@tunemate.dev", code)
    assert done.status_code == 201, done.text
    assert done.json()["user"]["display_name"] == "Asha"
    # The password chosen at step one works for a normal sign-in.
    login = client.post(f"{API}/auth/login", json={
        "email": "verify.me@tunemate.dev", "password": "a-good-password"})
    assert login.status_code == 200
    assert db.pending_signup("verify.me@tunemate.dev") is None


def test_the_code_is_stored_hashed(client, outbox):
    _start(client, "hashed@tunemate.dev")
    row = db.pending_signup("hashed@tunemate.dev")
    code = outbox[-1]["code"]
    assert code not in row["code_hash"]
    assert "a-good-password" not in row["password_hash"]


def test_a_wrong_code_counts_down_then_locks(client, outbox):
    _start(client, "wrong@tunemate.dev")
    bad = _wrong(outbox[-1]["code"])
    for left in (4, 3, 2, 1):
        response = _verify(client, "wrong@tunemate.dev", bad)
        assert response.status_code == 400
        assert response.json()["error"]["code"] == "CODE_INVALID"
        assert f"{left} tr" in response.json()["error"]["message"]
    last = _verify(client, "wrong@tunemate.dev", bad)
    assert last.status_code == 429
    # Locked out: even the real code no longer works.
    assert _verify(client, "wrong@tunemate.dev",
                   outbox[-1]["code"]).status_code == 400
    assert db.user_by_email("wrong@tunemate.dev") is None


def test_an_expired_code_is_refused(client, outbox, monkeypatch):
    _start(client, "late@tunemate.dev")
    code = outbox[-1]["code"]
    later = time.time() + routers.CODE_MINUTES * 60 + 1
    monkeypatch.setattr(routers.time, "time", lambda: later)
    response = _verify(client, "late@tunemate.dev", code)
    assert response.status_code == 400
    assert response.json()["error"]["code"] == "CODE_EXPIRED"


def test_resend_waits_then_replaces_the_code(client, outbox, monkeypatch):
    _start(client, "again@tunemate.dev")
    first = outbox[-1]["code"]
    too_soon = client.post(f"{API}/auth/register/resend",
                           json={"email": "again@tunemate.dev"})
    assert too_soon.status_code == 429

    later = time.time() + routers.RESEND_SECONDS + 1
    monkeypatch.setattr(routers.time, "time", lambda: later)
    resent = client.post(f"{API}/auth/register/resend",
                         json={"email": "again@tunemate.dev"})
    assert resent.status_code == 202
    second = outbox[-1]["code"]
    if second != first:                      # one in a million they match
        assert _verify(client, "again@tunemate.dev", first).status_code == 400
    assert _verify(client, "again@tunemate.dev", second).status_code == 201


def test_a_taken_email_gets_no_code(client, outbox):
    _start(client, "taken@tunemate.dev")
    _verify(client, "taken@tunemate.dev", outbox[-1]["code"])
    sent_before = len(outbox)
    response = _start(client, "taken@tunemate.dev")
    assert response.status_code == 409
    assert len(outbox) == sent_before


def test_one_step_sign_up_is_closed_while_verification_is_on(client, outbox):
    response = client.post(f"{API}/auth/register", json={
        "email": "bypass@tunemate.dev", "password": "a-good-password",
        "display_name": "B", "timezone": "Asia/Kolkata"})
    assert response.status_code == 403
    assert response.json()["error"]["code"] == "VERIFICATION_REQUIRED"
    assert db.user_by_email("bypass@tunemate.dev") is None


def test_a_mail_failure_leaves_nothing_behind(client, monkeypatch):
    monkeypatch.setattr(config, "BREVO_API_KEY", "test-key")
    monkeypatch.setattr(config, "MAIL_FROM", "codes@tunemate.dev")

    def broken(*args, **kwargs):
        raise mailer.MailError("down")

    monkeypatch.setattr(mailer, "send_code", broken)
    response = _start(client, "nomail@tunemate.dev")
    assert response.status_code == 502
    assert response.json()["error"]["code"] == "EMAIL_NOT_SENT"
    assert db.pending_signup("nomail@tunemate.dev") is None


def test_without_a_mail_service_sign_up_is_immediate(client):
    assert not mailer.enabled()
    response = _start(client, "local@tunemate.dev")
    assert response.status_code == 201, response.text
    body = response.json()
    assert body["verification_required"] is False
    assert body["access_token"] and body["user"]["email"] == "local@tunemate.dev"


def test_codes_must_be_six_digits(client, outbox):
    _start(client, "shape@tunemate.dev")
    for bad in ("12345", "1234567", "12a456"):
        assert _verify(client, "shape@tunemate.dev", bad).status_code == 422
