"""Create the SQLite database and every table. Safe to re-run.

    python scripts/init_db.py [--reset]
"""

import argparse
import sys
from pathlib import Path

sys.path.insert(0, str(Path(__file__).resolve().parent.parent))

from app import config, db  # noqa: E402


def main() -> int:
    parser = argparse.ArgumentParser(description="Initialise the TuneMate database.")
    parser.add_argument(
        "--reset",
        action="store_true",
        help="delete the existing database file first (destroys all data)",
    )
    args = parser.parse_args()

    path = config.sqlite_path()
    if args.reset and path.exists():
        path.unlink()
        print(f"deleted {path}")

    db.init_db()
    tables = [r["name"] for r in db.query(
        "SELECT name FROM sqlite_master WHERE type='table' AND name NOT LIKE 'sqlite_%'"
        " ORDER BY name"
    )]
    moods = db.query("SELECT COUNT(*) AS n FROM mood_profiles")[0]["n"]

    print(f"database: {path}")
    print(f"tables  : {', '.join(tables)}")
    print(f"moods   : {moods} seed profiles")
    return 0


if __name__ == "__main__":
    raise SystemExit(main())
