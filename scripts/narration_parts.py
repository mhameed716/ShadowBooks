#!/usr/bin/env python3
"""Split every narration segment into short, sentence-aligned parts.

The speech generator silently cut long texts (on 2026-12-08 a 1189-character
segment came back as 47 seconds instead of ≈83): the audio stops mid-sentence
with no error. Short parts remove that failure mode, and each part is small
enough to re-record alone when a check fails.

Output layout (consumed by ``scripts/build_quran_narration.py``):

    voice-previews/quran/parts/<segment id>/part-01.txt
    voice-previews/quran/parts/<segment id>/part-02.txt
    …

and the clips themselves at ``voice-previews/quran/fatat/<segment id>--p01.mp3``.

Usage:
    python3 scripts/narration_parts.py --write      # (re)generate the part files
    python3 scripts/narration_parts.py --status     # what is recorded
    python3 scripts/narration_parts.py --next 6     # next clips to speak
"""
from __future__ import annotations

import argparse
import json
import re
import sys
from pathlib import Path

ROOT = Path(__file__).resolve().parents[1]
SOURCE = ROOT / "voice-previews" / "quran"
PARTS_DIR = SOURCE / "parts"
CLIP_DIR = SOURCE / "fatat"
MAX_CHARS = 400

# Sentence ends in this book: full stop, question mark, semicolon, colon and the
# Arabic comma are all breath points; only the first three end a sentence.
SENTENCE_END = re.compile(r"(?<=[.؟!])\s+|(?<=[؛:])\s+")


def load_segments() -> list[dict]:
    manifest = json.loads((SOURCE / "manifest.json").read_text(encoding="utf-8"))
    out: list[dict] = []
    for page in manifest["pages"]:
        for segment in page.get("segments") or []:
            out.append(
                {
                    "id": segment["id"],
                    "page": page["pdf_page"],
                    "text": (segment.get("text") or "").strip(),
                }
            )
    return out


def split_text(text: str, limit: int = MAX_CHARS) -> list[str]:
    pieces = [piece.strip() for piece in SENTENCE_END.split(text) if piece.strip()]
    parts: list[str] = []
    current = ""
    for piece in pieces:
        if not current:
            current = piece
        elif len(current) + 1 + len(piece) <= limit:
            current = f"{current} {piece}"
        else:
            parts.append(current)
            current = piece
        # A single sentence longer than the limit is cut on a word boundary.
        while len(current) > limit:
            cut = current.rfind(" ", 0, limit)
            cut = cut if cut > limit // 2 else limit
            parts.append(current[:cut].strip())
            current = current[cut:].strip()
    if current:
        parts.append(current)
    return parts


def part_files(segment_id: str) -> list[Path]:
    folder = PARTS_DIR / segment_id
    if not folder.is_dir():
        return []
    return sorted(folder.glob("part-*.txt"))


def clip_for(segment_id: str, index: int) -> Path:
    return CLIP_DIR / f"{segment_id}--p{index:02d}.mp3"


def write_parts(segments: list[dict]) -> dict[str, int]:
    PARTS_DIR.mkdir(parents=True, exist_ok=True)
    counts: dict[str, int] = {}
    for segment in segments:
        parts = split_text(segment["text"])
        folder = PARTS_DIR / segment["id"]
        folder.mkdir(parents=True, exist_ok=True)
        for stale in folder.glob("part-*.txt"):
            stale.unlink()
        for index, part in enumerate(parts, 1):
            (folder / f"part-{index:02d}.txt").write_text(part + "\n", encoding="utf-8")
        counts[segment["id"]] = len(parts)
    return counts


def main() -> int:
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--write", action="store_true")
    parser.add_argument("--status", action="store_true")
    parser.add_argument("--next", type=int, default=0, metavar="N")
    args = parser.parse_args()

    segments = load_segments()
    if args.write or not part_files(segments[0]["id"]):
        counts = write_parts(segments)
        total = sum(counts.values())
        longest = max(
            len(path.read_text(encoding="utf-8").strip())
            for segment in segments
            for path in part_files(segment["id"])
        )
        print(f"wrote {total} parts for {len(segments)} segments (longest {longest} chars)")
        if longest > MAX_CHARS:
            print("ERROR: a part exceeds the limit", file=sys.stderr)
            return 1

    jobs: list[tuple[str, int, Path, str]] = []
    for segment in segments:
        for index, path in enumerate(part_files(segment["id"]), 1):
            text = path.read_text(encoding="utf-8").strip()
            jobs.append((segment["id"], index, clip_for(segment["id"], index), text))
    done = [job for job in jobs if job[2].is_file()]
    pending = [job for job in jobs if not job[2].is_file()]
    audio = sum(job[2].stat().st_size for job in done)
    print(f"parts {len(jobs)} · recorded {len(done)} · pending {len(pending)} · audio {audio / 1048576:.1f} MiB")
    print(
        f"characters: recorded {sum(len(j[3]) for j in done):,} of "
        f"{sum(len(j[3]) for j in jobs):,}"
    )

    if args.next:
        for segment_id, index, path, text in pending[: args.next]:
            print(f"\n===== {path.name} ({len(text)} chars) =====")
            print(text)
        print(f"\nremaining after this batch: {max(0, len(pending) - args.next)}")
    return 0 if not pending else 1


if __name__ == "__main__":
    raise SystemExit(main())
