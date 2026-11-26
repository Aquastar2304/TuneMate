"""Phone codes by text message or voice call, through Twilio Verify.

Twilio generates the code, sends it (SMS) or reads it aloud (call), counts
the attempts and expires it; this module only asks it to start a check and
then whether a code is right. Plain HTTPS, so it works on hosts that block
SMTP and needs no extra dependency.

Configured by TWILIO_ACCOUNT_SID, TWILIO_AUTH_TOKEN and TWILIO_VERIFY_SID
(the Verify service, "VA..."). Without them enabled() is False and the
phone options are simply not offered.
"""

from __future__ import annotations

import base64
import json
import logging
import re
import urllib.error
import urllib.parse
import urllib.request

from . import config

log = logging.getLogger("tunemate")

CHANNELS = ("sms", "call")
_E164 = re.compile(r"^\+[1-9]\d{7,14}$")


class VerifyError(RuntimeError):
    """Twilio could not be reached, or refused the request."""


def enabled() -> bool:
    return bool(config.TWILIO_ACCOUNT_SID and config.TWILIO_AUTH_TOKEN
                and config.TWILIO_VERIFY_SID)


def normalise_phone(raw: str, default_country: str = "+91") -> str | None:
    """A phone number in E.164 (+919876543210), or None if it cannot be.

    Spaces, dashes and brackets are dropped; a bare 10-digit number is read
    as Indian, which is where TuneMate's users are; a leading 0 is a trunk
    prefix and goes.
    """
    digits = re.sub(r"[\s\-().]", "", raw or "")
    if digits.startswith("00"):
        digits = "+" + digits[2:]
    if not digits.startswith("+"):
        digits = digits.lstrip("0")
        if len(digits) == 10:
            digits = default_country + digits
        else:
            digits = "+" + digits
    return digits if _E164.match(digits) else None


def _post(path: str, fields: dict) -> dict:
    url = (f"https://verify.twilio.com/v2/Services/"
           f"{config.TWILIO_VERIFY_SID}/{path}")
    auth = base64.b64encode(
        f"{config.TWILIO_ACCOUNT_SID}:{config.TWILIO_AUTH_TOKEN}".encode()).decode()
    request = urllib.request.Request(
        url, data=urllib.parse.urlencode(fields).encode(), method="POST",
        headers={"Authorization": f"Basic {auth}",
                 "Content-Type": "application/x-www-form-urlencoded"})
    try:
        with urllib.request.urlopen(request, timeout=15) as response:
            return json.load(response)
    except urllib.error.HTTPError as exc:
        body = exc.read(400).decode("utf-8", "replace")
        log.warning("Twilio Verify refused %s: %s %s", path, exc.code, body)
        # 404 on a check means the verification expired or was used up.
        if exc.code == 404 and path == "VerificationCheck":
            return {"status": "expired"}
        raise VerifyError(f"Twilio answered {exc.code}") from exc
    except (urllib.error.URLError, TimeoutError) as exc:
        log.warning("could not reach Twilio: %s", exc)
        raise VerifyError("could not reach Twilio") from exc


def start(phone: str, channel: str) -> None:
    """Text or call `phone` with a fresh code."""
    if channel not in CHANNELS:
        raise ValueError(f"unknown channel {channel!r}")
    _post("Verifications", {"To": phone, "Channel": channel})


def check(phone: str, code: str) -> bool:
    """Whether `code` is the one Twilio sent to `phone`."""
    result = _post("VerificationCheck", {"To": phone, "Code": code})
    return result.get("status") == "approved"
