"""Clean the Kaggle Spotify Tracks CSV and load it into the `tracks` table.

    python scripts/ingest_tracks.py                      # auto-detect CSV in data/raw
    python scripts/ingest_tracks.py --csv path/to.csv --limit 3000

Section 7 of the documentation: start with 2,000-5,000 tracks, not the full
114k catalogue. The sample is stratified by genre so every mood has candidates.

Tempo is normalised as bpm / 250 (section 5) so all six dimensions share the
0-1 scale; without this, tempo dominates the Euclidean distance.
"""

import argparse
import sys
from pathlib import Path

import pandas as pd

sys.path.insert(0, str(Path(__file__).resolve().parent.parent))

from app import config, db  # noqa: E402

TEMPO_MAX = 250.0

# The Kaggle dataset has been republished under several column namings.
# Map each canonical name to the aliases seen in the wild.
ALIASES = {
    "source_id": ["track_id", "id"],
    "title": ["track_name", "name", "title"],
    "artist": ["artists", "artist", "artist_name"],
    "genre": ["track_genre", "genre", "playlist_genre"],
    "duration_ms": ["duration_ms"],
    "tempo": ["tempo"],
    "energy": ["energy"],
    "valence": ["valence"],
    "danceability": ["danceability"],
    "acousticness": ["acousticness"],
    "instrumentalness": ["instrumentalness"],
}

REQUIRED = ["title", "artist", "tempo", "energy", "valence",
            "danceability", "acousticness", "instrumentalness"]

UNIT_FEATURES = ["energy", "valence", "danceability",
                 "acousticness", "instrumentalness"]


def find_csv(explicit: str | None) -> Path:
    if explicit:
        path = Path(explicit)
        if not path.is_absolute():
            path = (Path.cwd() / path).resolve()
        if not path.exists():
            raise SystemExit(f"CSV not found: {path}")
        return path

    candidates = sorted(config.RAW_DIR.glob("*.csv"))
    if not candidates:
        raise SystemExit(
            f"No CSV found in {config.RAW_DIR}.\n"
            "Download the Kaggle Spotify Tracks dataset and drop the .csv there:\n"
            "  https://www.kaggle.com/datasets/maharshipandya/"
            "-spotify-tracks-dataset"
        )
    if len(candidates) > 1:
        print(f"note: {len(candidates)} CSVs found, using {candidates[0].name}")
    return candidates[0]


def resolve_columns(frame: pd.DataFrame) -> dict[str, str]:
    lower = {c.lower().strip(): c for c in frame.columns}
    resolved: dict[str, str] = {}
    for canonical, aliases in ALIASES.items():
        for alias in aliases:
            if alias in lower:
                resolved[canonical] = lower[alias]
                break
    missing = [c for c in REQUIRED if c not in resolved]
    if missing:
        raise SystemExit(
            "CSV is missing required columns: " + ", ".join(missing)
            + f"\nColumns present: {', '.join(frame.columns)}"
        )
    return resolved


def clean(frame: pd.DataFrame, cols: dict[str, str], limit: int,
          seed: int) -> pd.DataFrame:
    out = pd.DataFrame({k: frame[v] for k, v in cols.items()})
    before = len(out)

    out = out.dropna(subset=REQUIRED)
    for col in UNIT_FEATURES + ["tempo"]:
        out[col] = pd.to_numeric(out[col], errors="coerce")
    out = out.dropna(subset=UNIT_FEATURES + ["tempo"])

    # A tempo of 0 means the feature was never computed - those rows are noise.
    out = out[out["tempo"] > 0]
    for col in UNIT_FEATURES:
        out = out[out[col].between(0, 1)]

    if "duration_ms" in out:
        out["duration_ms"] = pd.to_numeric(out["duration_ms"], errors="coerce")
        # 30 s - 12 min: drop jingles, sound effects and hour-long mixes.
        keep = out["duration_ms"].between(30_000, 720_000) | out["duration_ms"].isna()
        out = out[keep]

    out["title"] = out["title"].astype(str).str.strip()
    out["artist"] = out["artist"].astype(str).str.strip().str.split(";").str[0]
    out = out[(out["title"] != "") & (out["artist"] != "")]
    out = out.drop_duplicates(subset=["title", "artist"])

    print(f"cleaned : {before} rows -> {len(out)} usable")

    if limit and len(out) > limit:
        if "genre" in out and out["genre"].notna().any():
            # Stratify by genre so no mood is left without candidates.
            total = len(out)
            keep_index = []
            for _, group in out.groupby("genre", observed=True):
                take = min(len(group), max(1, round(limit * len(group) / total)))
                keep_index.extend(group.sample(n=take, random_state=seed).index)
            out = out.loc[keep_index]
            if len(out) > limit:
                out = out.sample(n=limit, random_state=seed)
            print(f"sampled : {len(out)} tracks across {out['genre'].nunique()} genres")
        else:
            out = out.sample(n=limit, random_state=seed)
            print(f"sampled : {len(out)} tracks")

    out["tempo_n"] = (out["tempo"] / TEMPO_MAX).clip(0, 1)
    return out


def to_rows(frame: pd.DataFrame) -> list[dict]:
    rows = []
    for rec in frame.to_dict("records"):
        duration = rec.get("duration_ms")
        rows.append({
            "source": "kaggle",
            "source_id": str(rec.get("source_id") or f"{rec['artist']}|{rec['title']}"),
            "title": rec["title"],
            "artist": rec["artist"],
            "genre": rec.get("genre"),
            "duration_ms": int(duration) if pd.notna(duration) else None,
            "tempo_n": float(rec["tempo_n"]),
            "energy": float(rec["energy"]),
            "valence": float(rec["valence"]),
            "danceability": float(rec["danceability"]),
            "acousticness": float(rec["acousticness"]),
            "instrumentalness": float(rec["instrumentalness"]),
            "audio_url": None,   # bridged to Jamendo in phase 6
            "cover_url": None,
        })
    return rows


def main() -> int:
    parser = argparse.ArgumentParser(
        description=__doc__,
        formatter_class=argparse.RawDescriptionHelpFormatter,
    )
    parser.add_argument("--csv", help="path to the dataset CSV (default: data/raw/*.csv)")
    parser.add_argument("--limit", type=int, default=3000,
                        help="tracks to keep, 0 for all (default: 3000)")
    parser.add_argument("--seed", type=int, default=42, help="sampling seed")
    parser.add_argument("--truncate", action="store_true",
                        help="empty the tracks table before loading")
    args = parser.parse_args()

    path = find_csv(args.csv)
    print(f"reading : {path}")
    frame = pd.read_csv(path)
    cols = resolve_columns(frame)

    db.init_db()
    if args.truncate:
        conn = db.connect()
        conn.execute("DELETE FROM tracks")
        conn.commit()
        conn.close()
        print("truncated tracks table")

    rows = to_rows(clean(frame, cols, args.limit, args.seed))
    inserted = db.insert_tracks(rows)

    total = db.query("SELECT COUNT(*) AS n FROM tracks")[0]["n"]
    complete = db.query(
        "SELECT COUNT(*) AS n FROM tracks WHERE "
        + " AND ".join(f"{c} IS NOT NULL" for c in db.FEATURE_COLUMNS)
    )[0]["n"]
    print(f"inserted: {inserted} new rows")
    print(f"tracks  : {total} total, {complete} with all six features")
    return 0


if __name__ == "__main__":
    raise SystemExit(main())
