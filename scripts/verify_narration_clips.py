#!/usr/bin/env python3
"""Check every narration clip against the text of the book page it narrates.

Two independent signals are combined:

1. **Text coverage** — the words the voice was given must appear on that page of
   the book (OCR of the real PDF, see ``scripts/extract_quran_text.py``). OCR is
   imperfect, so coverage is reported, not enforced word by word.
2. **Duration plausibility** — the clip must be long enough to actually say its
   text. On 2026-12-08 the speech generator silently cut long texts (911
   characters came back as 52.6 s instead of ≈69 s), which total-duration checks
   cannot see; this can.

Usage:
    python3 scripts/verify_narration_clips.py            # every finished clip
    python3 scripts/verify_narration_clips.py --segments p04_s1,p05_s2
    python3 scripts/verify_narration_clips.py --json out.json

Exit code 1 when a clip is truncated, too short for its text, or (when the page
text is available) covers less than ``--min-coverage`` of the page vocabulary.
"""
from __future__ import annotations

import argparse
import json
import re
import sys
import unicodedata
from difflib import SequenceMatcher
from pathlib import Path

ROOT = Path(__file__).resolve().parents[1]
SOURCE = ROOT / "voice-previews" / "quran"
TEXT_DIR = SOURCE / "text"

# Measured on the chosen voice: a normal, unhurried reading of this book.
SECONDS_PER_CHAR = 0.0652
MIN_RATIO = 0.80          # a clip shorter than 80 % of its text is truncated
MAX_RATIO = 1.60          # much longer means the text drifted from the page
DEFAULT_MIN_COVERAGE = 0.60

ARABIC_DIACRITICS = re.compile(r"[\u0610-\u061A\u064B-\u065F\u0670\u06D6-\u06ED\u0640]")


# ---- Quranic verses: reference them, never recite them -------------------
# The book's narration refers to verses by number and surah
# («قَالَ تَعَالَى فِي الْآيَةِ الثَّالِثَةِ مِنْ سُورَةِ النُّورْ») and never reads
# them aloud. This guard fails a part that starts quoting the Qur'an instead.
VERSE_INTROS = (
    "قَالَ تَعَالَى", "يَقُولُ تَعَالَى", "قَوْلُهُ تَعَالَى", "قَالَ اللهُ تَعَالَى",
    "يَقُولُ اللهُ تَعَالَى", "قَالَ سُبْحَانَهُ",
)
VERSE_MARKERS = ("﴿", "﴾", "{", "}")
REFERENCE_WORDS = ("الْآيَة", "الْآيَتَيْن", "الْآيَات", "سُورَة")


def verse_problems(text: str) -> list[str]:
    """Reasons this text would recite the Qur'an instead of pointing at it."""
    problems: list[str] = []
    if any(marker in text for marker in VERSE_MARKERS):
        problems.append("QUOTED VERSE")
    for intro in VERSE_INTROS:
        start = text.find(intro)
        while start >= 0:
            window = text[start:start + 160]
            if not any(word in window for word in REFERENCE_WORDS):
                problems.append("VERSE WITHOUT A REFERENCE")
                break
            start = text.find(intro, start + 1)
    return problems


def normalise(text: str) -> list[str]:
    """Comparable Arabic words: no diacritics, unified letters, no punctuation."""
    text = ARABIC_DIACRITICS.sub("", text)
    text = unicodedata.normalize("NFKC", text)
    text = re.sub(r"[إأآٱ]", "ا", text)
    text = re.sub(r"[ىی]", "ي", text)
    text = re.sub(r"[ةۀ]", "ه", text)
    text = re.sub(r"[ؤئء]", "ء", text)
    text = re.sub(r"[^\w\u0600-\u06FF]+", " ", text)
    return [word for word in text.split() if word]


PARTS_DIR = SOURCE / "parts"


def part_clip(segment_id: str, index: int) -> Path:
    return SOURCE / "fatat" / f"{segment_id}--p{index:02d}.mp3"


def load_parts() -> list[dict]:
    """Every narration part: the unit that is spoken, checked and re-recorded."""
    manifest = json.loads((SOURCE / "manifest.json").read_text(encoding="utf-8"))
    pages = {}
    order: list[str] = []
    for page in manifest["pages"]:
        for segment in page.get("segments") or []:
            pages[segment["id"]] = page["pdf_page"]
            order.append(segment["id"])
    parts: list[dict] = []
    for segment_id in order:
        folder = PARTS_DIR / segment_id
        if not folder.is_dir():
            continue
        for index, path in enumerate(sorted(folder.glob("part-*.txt")), 1):
            parts.append(
                {
                    "id": f"{segment_id}--p{index:02d}",
                    "segment": segment_id,
                    "page": pages[segment_id],
                    "clip": part_clip(segment_id, index),
                    "text": path.read_text(encoding="utf-8").strip(),
                }
            )
    return parts


def page_text(page: int) -> str:
    path = TEXT_DIR / f"pdf-{page:03d}.txt"
    return path.read_text(encoding="utf-8") if path.is_file() else ""


def clip_duration(path: Path) -> float:
    import miniaudio  # type: ignore

    return float(miniaudio.mp3_get_file_info(str(path)).duration)


def coverage(segment_words: list[str], page_words: list[str]) -> float:
    """Share of the spoken words that the page also carries.

    OCR of this book's decorative font is noisy (ا/ل/ي confusions), so a word
    counts when a page word matches it closely; matched page words are consumed
    so one page word cannot vouch for several spoken ones.
    """
    if not segment_words:
        return 1.0
    remaining = list(page_words)
    found = 0
    for word in segment_words:
        best_index = -1
        best_score = 0.0
        for index, candidate in enumerate(remaining):
            if candidate == word:
                best_index, best_score = index, 1.0
                break
            score = SequenceMatcher(None, word, candidate).ratio()
            if score > best_score:
                best_index, best_score = index, score
        if best_score >= 0.78:
            found += 1
            if best_index >= 0:
                remaining.pop(best_index)
    return found / len(segment_words)


def main() -> int:
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--segments", default=None, help="comma separated ids")
    parser.add_argument("--min-coverage", type=float, default=DEFAULT_MIN_COVERAGE)
    parser.add_argument("--json", default=None)
    args = parser.parse_args()

    wanted = set(args.segments.split(",")) if args.segments else None
    rows: list[dict] = []
    failures = 0
    for segment in load_parts():
        if wanted and not (segment["id"] in wanted or segment["segment"] in wanted):
            continue
        clip = segment["clip"]
        if not clip.is_file():
            continue
        expected = len(segment["text"]) * SECONDS_PER_CHAR
        actual = clip_duration(clip)
        ratio = actual / expected if expected else 1.0
        text = page_text(segment["page"])
        words = normalise(segment["text"])
        page_words = normalise(text)
        cover = coverage(words, page_words) if page_words else None

        problems: list[str] = list(verse_problems(segment["text"]))
        if ratio < MIN_RATIO:
            problems.append("TRUNCATED")
        elif ratio > MAX_RATIO:
            problems.append("TOO LONG")
        if cover is not None and cover < args.min_coverage:
            problems.append("OFF-PAGE TEXT")
        if not text:
            problems.append("no page OCR")
        if problems:
            failures += 1
        rows.append(
            {
                "id": segment["id"],
                "page": segment["page"],
                "chars": len(segment["text"]),
                "expected_s": round(expected, 1),
                "actual_s": round(actual, 1),
                "ratio": round(ratio, 2),
                "coverage": None if cover is None else round(cover, 2),
                "problems": problems,
            }
        )

    width = 92
    print(f"{'segment':9} {'page':>4} {'chars':>5} {'exp s':>6} {'act s':>6} {'ratio':>5} {'cover':>5}  verdict")
    print("-" * width)
    for row in rows:
        verdict = "ok" if not row["problems"] else " ".join(row["problems"])
        cover = "  -  " if row["coverage"] is None else f"{row['coverage']:.2f}"
        print(
            f"{row['id']:9} {row['page']:>4} {row['chars']:>5} {row['expected_s']:>6.1f}"
            f" {row['actual_s']:>6.1f} {row['ratio']:>5.2f} {cover:>5}  {verdict}"
        )
    ok = len(rows) - failures
    print("-" * width)
    print(f"{ok}/{len(rows)} clips pass" + ("" if not rows else ""), end="")
    if rows:
        worst = min(
            (row for row in rows if row["coverage"] is not None),
            key=lambda row: row["coverage"],
            default=None,
        )
        if worst:
            print(f" · weakest page match {worst['coverage']:.2f} ({worst['id']})")
        else:
            print()
    else:
        print()

    if args.json:
        Path(args.json).write_text(json.dumps(rows, ensure_ascii=False, indent=1), encoding="utf-8")
    return 1 if failures else 0


if __name__ == "__main__":
    raise SystemExit(main())
