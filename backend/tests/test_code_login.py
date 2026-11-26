"""Signing in with a code: by email, or to a verified phone by text or call.

Twilio Verify and the mailer are replaced by fakes, so these run offline
and never send a real message.
"""

import pytest
from fastapi.testclient import TestClient

from app import config, db, mailer, twilio_verify
from app.main import app

API = "/api/v1"


class FakeTwilio:
    """Remembers what it was asked to send; any code is right if it was
    the one 'sent' to that number."""

    def __init__(self):
        self.sent = []                     # (phone, channel)
        self.codes = {}

    def start(self, phone, channel):
        self.sent.append((phone, channel))
        self.codes[phone] = "424242"

    def check(self, phone, code):
        return self.codes.get(phone) == code


@pytest.fixture()
def phones(monkeypatch):
    fake = FakeTwilio()
    monkeypatch.setattr(config, "TWILIO_ACCOUNT_SID", "AC-test")
    monkeypatch.setattr(config, "TWILIO_AUTH_TOKEN", "token-test")
    monkeypatch.setattr(config, "TWILIO_VERIFY_SID", "VA-test")
    monkeypatch.setattr(twilio_verify, "start", fake.start)
    monkeypatch.setattr(twilio_verify, "check", fake.check)
    return fake


@pytest.fixture()
def mail(monkeypatch):
    sent = []
    monkeypatch.setattr(config, "BREVO_API_KEY", "test-key")
    monkeypatch.setattr(config, "MAIL_FROM", "codes@tunemate.dev")
    monkeypatch.setattr(mailer, "send_code",
                        lambda to, name, code, minutes, purpose="signup":
                        sent.append({"to": to, "code": code, "purpose": purpose}))
    return sent


@pytest.fixture(scope="module")
def client():
    db.init_db()
    with TestClient(app) as test_client:
        yield test_client


def _account(client, email):
    """A normal password account, made while verification is off."""
    response = client.post(f"{API}/auth/register", json={
        "email": email, "password": "a-good-password",
        "display_name": "Ravi", "timezone": "Asia/Kolkata"})
    assert response.status_code == 201, response.text
    return {"Authorization": f"Bearer {response.json()['access_token']}"}


# ------------------------------------------------------------ the methods
def test_methods_report_what_is_configured(client, monkeypatch):
    off = client.get(f"{API}/auth/methods").json()
    assert off == {"password": True, "email_code": False, "phone_code": False}
    monkeypatch.setattr(config, "TWILIO_ACCOUNT_SID", "AC")
    monkeypatch.setattr(config, "TWILIO_AUTH_TOKEN", "t")
    monkeypatch.setattr(config, "TWILIO_VERIFY_SID", "VA")
    assert client.get(f"{API}/auth/methods").json()["phone_code"] is True


# -------------------------------------------------------------- by email
def test_email_code_signs_in(client):
    # The account is made first, while email verification is still off.
    _account(client, "code.mail@tunemate.dev")
    sent = []
    with pytest.MonkeyPatch.context() as mp:
        mp.setattr(config, "BREVO_API_KEY", "k")
        mp.setattr(config, "MAIL_FROM", "codes@tunemate.dev")
        mp.setattr(mailer, "send_code", lambda to, name, code, minutes, purpose="signup":
                   sent.append({"code": code, "purpose": purpose}))
        started = client.post(f"{API}/auth/code/start",
                              json={"channel": "email", "email": "code.mail@tunemate.dev"})
        assert started.status_code == 202, started.text
        assert started.json()["sent_to"] == "c********@tunemate.dev"
        assert sent and sent[-1]["purpose"] == "signin"
        done = client.post(f"{API}/auth/code/verify",
                           json={"email": "code.mail@tunemate.dev", "code": sent[-1]["code"]})
    assert done.status_code == 200, done.text
    assert done.json()["user"]["email"] == "code.mail@tunemate.dev"


def test_unknown_email_gets_the_same_answer_and_no_mail(client, mail):
    response = client.post(f"{API}/auth/code/start",
                           json={"channel": "email", "email": "nobody@tunemate.dev"})
    assert response.status_code == 202
    assert mail == []
    # And there is nothing to verify against.
    assert client.post(f"{API}/auth/code/verify", json={
        "email": "nobody@tunemate.dev", "code": "123456"}).status_code == 400


def test_wrong_email_codes_lock_out(client):
    _account(client, "code.lock@tunemate.dev")
    sent = []
    with pytest.MonkeyPatch.context() as mp:
        mp.setattr(config, "BREVO_API_KEY", "k")
        mp.setattr(config, "MAIL_FROM", "codes@tunemate.dev")
        mp.setattr(mailer, "send_code", lambda to, name, code, minutes, purpose="signup":
                   sent.append(code))
        client.post(f"{API}/auth/code/start",
                    json={"channel": "email", "email": "code.lock@tunemate.dev"})
        real = sent[-1]
        wrong = f"{(int(real) + 1) % 1_000_000:06d}"
        for _ in range(4):
            r = client.post(f"{API}/auth/code/verify",
                            json={"email": "code.lock@tunemate.dev", "code": wrong})
            assert r.status_code == 400
        assert client.post(f"{API}/auth/code/verify", json={
            "email": "code.lock@tunemate.dev", "code": wrong}).status_code == 429
        assert client.post(f"{API}/auth/code/verify", json={
            "email": "code.lock@tunemate.dev", "code": real}).status_code == 400


def test_codes_off_when_no_mail_service(client):
    response = client.post(f"{API}/auth/code/start",
                           json={"channel": "email", "email": "a@tunemate.dev"})
    assert response.status_code == 503
    assert response.json()["error"]["code"] == "CODES_OFF"


# --------------------------------------------------------------- by phone
def test_phone_must_be_verified_before_it_signs_in(client, phones):
    auth = _account(client, "code.phone@tunemate.dev")

    # Not linked yet: the same answer, but nothing is texted.
    r = client.post(f"{API}/auth/code/start",
                    json={"channel": "sms", "phone": "98765 43210"})
    assert r.status_code == 202 and phones.sent == []

    # Link it from the profile, by a voice call this time.
    start = client.post(f"{API}/auth/me/phone/start", headers=auth,
                        json={"phone": "098765-43210", "channel": "call"})
    assert start.status_code == 202, start.text
    assert phones.sent == [("+919876543210", "call")]
    linked = client.post(f"{API}/auth/me/phone/verify", headers=auth,
                         json={"phone": "+91 98765 43210", "code": "424242"})
    assert linked.status_code == 200, linked.text
    assert linked.json()["phone"] == "+919876543210"
    assert client.get(f"{API}/auth/me", headers=auth).json()["phone"] == "+919876543210"

    # Now a text signs in.
    r = client.post(f"{API}/auth/code/start",
                    json={"channel": "sms", "phone": "+919876543210"})
    assert r.status_code == 202 and phones.sent[-1] == ("+919876543210", "sms")
    assert "43210" in r.json()["sent_to"] and "98765" not in r.json()["sent_to"]
    done = client.post(f"{API}/auth/code/verify",
                       json={"phone": "9876543210", "code": "424242"})
    assert done.status_code == 200, done.text
    assert done.json()["user"]["email"] == "code.phone@tunemate.dev"


def test_a_wrong_phone_code_is_refused(client, phones):
    auth = _account(client, "code.wrong@tunemate.dev")
    client.post(f"{API}/auth/me/phone/start", headers=auth,
                json={"phone": "+919000000001"})
    r = client.post(f"{API}/auth/me/phone/verify", headers=auth,
                    json={"phone": "+919000000001", "code": "000000"})
    assert r.status_code == 400
    assert client.get(f"{API}/auth/me", headers=auth).json()["phone"] is None


def test_a_number_cannot_be_on_two_accounts(client, phones):
    first = _account(client, "code.first@tunemate.dev")
    client.post(f"{API}/auth/me/phone/start", headers=first, json={"phone": "+919000000002"})
    client.post(f"{API}/auth/me/phone/verify", headers=first,
                json={"phone": "+919000000002", "code": "424242"})
    second = _account(client, "code.second@tunemate.dev")
    r = client.post(f"{API}/auth/me/phone/start", headers=second,
                    json={"phone": "+919000000002"})
    assert r.status_code == 409


def test_removing_the_phone_stops_phone_sign_in(client, phones):
    auth = _account(client, "code.remove@tunemate.dev")
    client.post(f"{API}/auth/me/phone/start", headers=auth, json={"phone": "+919000000003"})
    client.post(f"{API}/auth/me/phone/verify", headers=auth,
                json={"phone": "+919000000003", "code": "424242"})
    gone = client.delete(f"{API}/auth/me/phone", headers=auth)
    assert gone.status_code == 200 and gone.json()["phone"] is None
    before = len(phones.sent)
    client.post(f"{API}/auth/code/start", json={"channel": "sms", "phone": "+919000000003"})
    assert len(phones.sent) == before                    # nothing texted


def test_resends_are_paced(client, phones):
    auth = _account(client, "code.pace@tunemate.dev")
    first = client.post(f"{API}/auth/me/phone/start", headers=auth,
                        json={"phone": "+919000000004"})
    assert first.status_code == 202
    again = client.post(f"{API}/auth/me/phone/start", headers=auth,
                        json={"phone": "+919000000004", "channel": "call"})
    assert again.status_code == 429


def test_twilio_trouble_is_a_clear_error(client, phones, monkeypatch):
    auth = _account(client, "code.down@tunemate.dev")

    def down(*args):
        raise twilio_verify.VerifyError("down")

    monkeypatch.setattr(twilio_verify, "start", down)
    r = client.post(f"{API}/auth/me/phone/start", headers=auth,
                    json={"phone": "+919000000005"})
    assert r.status_code == 502
    assert r.json()["error"]["code"] == "CODE_NOT_SENT"


@pytest.mark.parametrize("raw, expected", [
    ("9876543210", "+919876543210"),
    ("+91 98765 43210", "+919876543210"),
    ("098765-43210", "+919876543210"),
    ("0091 98765 43210", "+919876543210"),
    ("+1 (415) 555-0100", "+14155550100"),
    ("12345", None),
    ("not a number", None),
])
def test_phone_numbers_are_normalised(raw, expected):
    assert twilio_verify.normalise_phone(raw) == expected
