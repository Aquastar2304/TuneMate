"""Turn raw collected responses into blank annotation sheets.

    # 1. paste what classmates sent you into data/eval/responses.txt,
    #    one response per paragraph, blank line between people
    # 2. then:
    python scripts/make_annotation_sheet.py --target 100

Writes one sheet per annotator (A and B), identical and empty, so the two of
you annotate independently - which is the whole point of the agreement figure.

Sentences are split with the same spaCy model the pipeline uses, so the
evaluation set is segmented exactly the way phases 3-5 will see it.
"""

import argparse
import sys
from pathlib import Path

sys.path.insert(0, str(Path(__file__).resolve().parent.parent))

from app import evalset  # noqa: E402
from app.evalset import Row  # noqa: E402

RESPONSES = evalset.EVAL_DIR / "responses.txt"
MIN_WORDS = 3


def load_responses(path: Path) -> list[str]:
    if not path.exists():
        raise SystemExit(
            f"{path} not found.\n\n"
            "Collect the responses first. Post one question in the group chat:\n"
            '  "describe your daily routine and hobbies in two or three sentences"\n'
            "then paste the replies into that file, one per paragraph.\n"
            "Do not record names - the sheet is a deliverable and goes in the repo."
        )
    text = path.read_text(encoding="utf-8")
    blocks = [b.strip() for b in text.split("\n\n")]
    return [b for b in blocks if b and not b.startswith("#")]


def split_sentences(responses: list[str]) -> list[str]:
    import spacy  # imported late: the model load takes a couple of seconds

    nlp = spacy.load("en_core_web_sm")
    out: list[str] = []
    for doc in nlp.pipe(responses):
        for sent in doc.sents:
            text = " ".join(sent.text.split())
            if len(text.split()) >= MIN_WORDS:
                out.append(text)
    return out


def dedupe(sentences: list[str]) -> list[str]:
    seen: set[str] = set()
    out: list[str] = []
    for text in sentences:
        key = text.lower().rstrip(".!? ")
        if key not in seen:
            seen.add(key)
            out.append(text)
    return out


def main() -> int:
    parser = argparse.ArgumentParser(
        description=__doc__,
        formatter_class=argparse.RawDescriptionHelpFormatter,
    )
    parser.add_argument("--responses", default=str(RESPONSES),
                        help="raw responses file (default: data/eval/responses.txt)")
    parser.add_argument("--target", type=int, default=100,
                        help="sentences to keep (default: 100)")
    parser.add_argument("--annotators", default="A,B",
                        help="comma-separated annotator initials (default: A,B)")
    parser.add_argument("--force", action="store_true",
                        help="overwrite sheets that already have annotations in them")
    args = parser.parse_args()

    responses = load_responses(Path(args.responses))
    sentences = dedupe(split_sentences(responses))
    print(f"responses : {len(responses)}")
    print(f"sentences : {len(sentences)} after splitting and deduping")

    if len(sentences) < args.target:
        print(f"\n  short by {args.target - len(sentences)} - collect more responses.")
        print("  Writing the sheet anyway so you can start on what you have.\n")
    sentences = sentences[: args.target]

    rows = [
        Row(id=f"s{i:03d}", sentence=text, activity_span="", mood="", days="DAILY")
        for i, text in enumerate(sentences, start=1)
    ]

    for initial in [a.strip() for a in args.annotators.split(",") if a.strip()]:
        path = evalset.EVAL_DIR / f"annotations_{initial}.csv"
        if path.exists() and not args.force:
            existing = evalset.read(path)
            filled = sum(1 for r in existing if r.activity_span)
            if filled:
                print(f"  SKIPPED {path.name}: {filled} rows already annotated "
                      "(pass --force to overwrite)")
                continue
        evalset.write(path, rows)
        print(f"  wrote {path.name}: {len(rows)} blank rows")

    print("\nNext: annotate both sheets independently, then run")
    print("  python scripts/check_annotations.py")
    print("  python scripts/agreement.py")
    return 0


if __name__ == "__main__":
    raise SystemExit(main())
