#!/usr/bin/env python3
"""Track and chunk the Quran narration re-authoring.

The narration is authored segment by segment (153 segments, see
``voice-previews/quran/manifest.json``). The speech generator used to author it
is limited to a handful of clips per request, so the work is done in batches:
this script reports what is still missing, and prints the next batch as
ready-to-speak blocks (one per clip, at most 1500 characters each, the limit of
the generator).

Usage:
    python3 scripts/narration_batches.py --next 10        # next clips to speak
    python3 scripts/narration_batches.py --status         # progress only
    python3 scripts/narration_batches.py --check          # validate clips + size

Clips live at ``voice-previews/quran/fatat/<segment id>.mp3``; the assembler
(``scripts/build_quran_narration.py``) needs exactly that layout.
"""
from __future__ import annotations

import argparse
import json
import sys
from pathlib import Path

ROOT = Path(__file__).resolve().parents[1]
SOURCE = ROOT / "voice-previews" / "quran"
CLIP_DIR = SOURCE / "fatat"
MAX_CHARS = 1500


def load_segments() -> list[dict]:
    manifest = json.loads((SOURCE / "manifest.json").read_text(encoding="utf-8"))
    segments: list[dict] = []
    for page in manifest["pages"]:
        for segment in page.get("segments") or []:
            segments.append(
                {
                    "id": segment["id"],
                    "page": page["pdf_page"],
                    "label": segment.get("label") or "",
                    "text": (segment.get("text") or "").strip(),
                }
            )
    return segments


def clip_path(segment_id: str) -> Path:
    return CLIP_DIR / f"{segment_id}.mp3"


def main() -> int:
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--next", type=int, default=0, metavar="N")
    parser.add_argument("--status", action="store_true")
    parser.add_argument("--check", action="store_true")
    args = parser.parse_args()

    segments = load_segments()
    done = [s for s in segments if clip_path(s["id"]).is_file()]
    pending = [s for s in segments if not clip_path(s["id"]).is_file()]
    total_bytes = sum(clip_path(s["id"]).stat().st_size for s in done)

    print(
        f"segments {len(segments)} · done {len(done)} · pending {len(pending)}"
        f" · audio {total_bytes / 1048576:.1f} MiB"
    )

    too_long = [s["id"] for s in segments if len(s["text"]) > MAX_CHARS]
    if too_long:
        print(f"ERROR: segments over {MAX_CHARS} characters: {too_long}", file=sys.stderr)
        return 1

    if args.status or not args.next:
        if args.check:
            empty = [s["id"] for s in segments if not s["text"]]
            if empty:
                print(f"ERROR: segments without text: {empty}", file=sys.stderr)
                return 1
            print("every segment has text and fits the generator limit")
            for segment in done:
                path = clip_path(segment["id"])
                head = path.read_bytes()[:3]
                if head[:3] != b"ID3" and not (head[0] == 0xFF and head[1] & 0xE0 == 0xE0):
                    print(f"ERROR: {path} is not an MP3", file=sys.stderr)
                    return 1
            print("every finished clip looks like an MP3")
            if pending:
                print("not ready: " + ", ".join(s["id"] for s in pending[:12]) + " …")
                return 1
            print("complete: run scripts/build_quran_narration.py")
        return 0

    for segment in pending[: args.next]:
        print(f"\n===== {segment['id']} (pdf page {segment['page']}) "
              f"{len(segment['text'])} chars =====")
        print(f"# {segment['label']}")
        print(segment["text"])
    print(f"\nremaining after this batch: {max(0, len(pending) - args.next)}")
    return 0


if __name__ == "__main__":
    raise SystemExit(main())
