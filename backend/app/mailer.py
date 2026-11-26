"""Email delivery for sign-up verification codes.

Two ways to send, chosen by what is configured:

* Brevo's HTTPS API (BREVO_API_KEY + MAIL_FROM). Works on Render's free
  plan, which blocks outgoing SMTP ports 25, 465 and 587. MAIL_FROM can be
  a Gmail address, once verified as a sender in Brevo.
* SMTP (SMTP_USER + SMTP_PASSWORD), Gmail by default: a Gmail address and
  an app password. For local runs, or a paid host where SMTP is open.

With neither, enabled() is False and sign-up skips verification, which is
what local development and the test suite rely on.
"""

from __future__ import annotations

import json
import logging
import smtplib
import ssl
import urllib.error
import urllib.request
from email.message import EmailMessage

from . import config

log = logging.getLogger("tunemate")


class MailError(RuntimeError):
    """The message could not be handed to the mail service."""


def enabled() -> bool:
    return bool((config.BREVO_API_KEY and config.MAIL_FROM)
                or (config.SMTP_USER and config.SMTP_PASSWORD))


def send_code(to: str, name: str, code: str, minutes: int,
              purpose: str = "signup") -> None:
    """Email a sign-up or sign-in code. Raises MailError if not sent."""
    signin = purpose == "signin"
    subject = f"{code} is your TuneMate {'sign-in ' if signin else ''}code"
    unasked = ("If you did not try to sign in, ignore this email; your "
               "account is safe." if signin else
               "If you did not try to create a TuneMate account, ignore this "
               "email and nothing will happen.")
    text = (f"Hi {name},\n\n"
            f"Your TuneMate {'sign-in' if signin else 'verification'} code is {code}.\n"
            f"It expires in {minutes} minutes.\n\n{unasked}\n")
    spaced = " ".join(code)
    html = f"""<!doctype html>
<html><body style="margin:0;background:#09090b;font-family:Arial,Helvetica,sans-serif;color:#f4f4f6">
  <table role="presentation" width="100%" cellpadding="0" cellspacing="0" style="background:#09090b;padding:32px 12px">
    <tr><td align="center">
      <table role="presentation" width="100%" cellpadding="0" cellspacing="0" style="max-width:440px;background:#141418;border:1px solid #26262c;border-radius:16px;padding:32px">
        <tr><td style="font-size:26px;font-weight:700;letter-spacing:-0.5px">tunemate<span style="color:#a78bfa">.</span></td></tr>
        <tr><td style="padding-top:18px;font-size:15px;color:#a1a1aa">Hi {_escape(name)}, here is your code:</td></tr>
        <tr><td style="padding:18px 0;font-size:36px;font-weight:700;letter-spacing:6px;color:#a78bfa">{spaced}</td></tr>
        <tr><td style="font-size:13px;color:#71717a;line-height:1.6">It expires in {minutes} minutes. {_escape(unasked)}</td></tr>
      </table>
    </td></tr>
  </table>
</body></html>"""
    _send(to, subject, text, html)


def _escape(value: str) -> str:
    return (value.replace("&", "&amp;").replace("<", "&lt;")
                 .replace(">", "&gt;").replace('"', "&quot;"))


def _send(to: str, subject: str, text: str, html: str) -> None:
    if config.BREVO_API_KEY and config.MAIL_FROM:
        _send_brevo(to, subject, text, html)
    elif config.SMTP_USER and config.SMTP_PASSWORD:
        _send_smtp(to, subject, text, html)
    else:
        raise MailError("no mail service is configured")


def _send_brevo(to: str, subject: str, text: str, html: str) -> None:
    body = json.dumps({
        "sender": {"name": config.MAIL_FROM_NAME, "email": config.MAIL_FROM},
        "to": [{"email": to}],
        "subject": subject,
        "textContent": text,
        "htmlContent": html,
    }).encode("utf-8")
    request = urllib.request.Request(
        "https://api.brevo.com/v3/smtp/email", data=body, method="POST",
        headers={"api-key": config.BREVO_API_KEY,
                 "content-type": "application/json",
                 "accept": "application/json"})
    try:
        with urllib.request.urlopen(request, timeout=15) as response:
            if response.status >= 300:
                raise MailError(f"Brevo answered {response.status}")
    except urllib.error.HTTPError as exc:
        # The body says why (unverified sender, bad key); never the key.
        detail = exc.read(300).decode("utf-8", "replace")
        log.warning("Brevo refused the message: %s %s", exc.code, detail)
        raise MailError(f"Brevo answered {exc.code}") from exc
    except (urllib.error.URLError, TimeoutError) as exc:
        log.warning("could not reach Brevo: %s", exc)
        raise MailError("could not reach the mail service") from exc


def _send_smtp(to: str, subject: str, text: str, html: str) -> None:
    message = EmailMessage()
    message["Subject"] = subject
    message["From"] = f"{config.MAIL_FROM_NAME} <{config.MAIL_FROM or config.SMTP_USER}>"
    message["To"] = to
    message.set_content(text)
    message.add_alternative(html, subtype="html")
    try:
        if config.SMTP_PORT == 465:
            with smtplib.SMTP_SSL(config.SMTP_HOST, config.SMTP_PORT, timeout=15,
                                  context=ssl.create_default_context()) as smtp:
                smtp.login(config.SMTP_USER, config.SMTP_PASSWORD)
                smtp.send_message(message)
        else:
            with smtplib.SMTP(config.SMTP_HOST, config.SMTP_PORT, timeout=15) as smtp:
                smtp.starttls(context=ssl.create_default_context())
                smtp.login(config.SMTP_USER, config.SMTP_PASSWORD)
                smtp.send_message(message)
    except (smtplib.SMTPException, OSError) as exc:
        log.warning("SMTP send failed: %s", exc)
        raise MailError("could not send the email") from exc
