"""Generate the VAPID key pair for Web Push. Run once, keep the private key.

    python scripts/make_vapid_keys.py

VAPID is what lets the browser's push service verify that a message came
from your server. Section 8: no Firebase project, no device tokens, no
Google account - one key pair and the Web Push API.

The keys are printed, never written. Paste them into backend/.env, which
is gitignored; a private key in a public student repo is the mistake
section 12 warns about.
"""

import base64
import sys

from cryptography.hazmat.primitives import serialization
from cryptography.hazmat.primitives.asymmetric import ec


def b64(raw: bytes) -> str:
    return base64.urlsafe_b64encode(raw).decode("utf-8").rstrip("=")


def main() -> int:
    private = ec.generate_private_key(ec.SECP256R1())

    private_der = private.private_bytes(
        encoding=serialization.Encoding.DER,
        format=serialization.PrivateFormat.PKCS8,
        encryption_algorithm=serialization.NoEncryption(),
    )
    public_raw = private.public_key().public_bytes(
        encoding=serialization.Encoding.X962,
        format=serialization.PublicFormat.UncompressedPoint,
    )

    print("\n  Paste these into backend/.env\n")
    print(f"VAPID_PRIVATE_KEY={b64(private_der)}")
    print(f"VAPID_PUBLIC_KEY={b64(public_raw)}")
    print("VAPID_CONTACT=you@example.com")
    print("\n  The private key signs every push. Never commit it.\n")
    return 0


if __name__ == "__main__":
    sys.exit(main())
