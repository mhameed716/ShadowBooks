#!/usr/bin/env python3
"""Follow the pronunciation of every recorded narration part.

Every time a part is recorded it is checked against its text and the result is
appended to ``voice-previews/quran/pronunciation.jsonl`` (one JSON object per
line, never rewritten), so the whole book has an auditable record:

    {"at": "...", "id": "p06_s1--p01", "page": 7, "voice": "voice-09",
     "chars": 225, "duration_s": 15.0, "expected_s": 14.7, "ratio": 1.02,
     "speech_s": 13.7, "lead_silence_s": 0.12, "gaps": 12,
     "page_match": 1.0, "flags": []}

``speech_s`` is the voiced time (total minus pauses longer than 0.2 s), which
tells a full reading from a quick one; ``page_match`` is the fuzzy match
against the OCR of the book page (see ``verify_narration_clips.py``).

Usage:
    python3 scripts/narration_pronunciation.py record p06_s1--p01
    python3 scripts/narration_pronunciation.py record --all
    python3 scripts/narration_pronunciation.py report [--page 7]
"""
from __future__ import annotations

import argparse
import array
import datetime as dt
import json
import math
import sys
from pathlib import Path

ROOT = Path(__file__).resolve().parents[1]
SOURCE = ROOT / "voice-previews" / "quran"
LOG = SOURCE / "pronunciation.jsonl"
VOICES = SOURCE / "voices.json"
SAMPLE_RATE = 24000
SILENCE_RMS = 0.012
MIN_GAP = 0.20


def part_paths() -> list[tuple[str, int, Path]]:
    """(id, page, clip, text) for every part that has text."""
    manifest = json.loads((SOURCE / "manifest.json").read_text(encoding="utf-8"))
    pages = {}
    for page in manifest["pages"]:
        for segment in page.get("segments") or []:
            pages[segment["id"]] = page["pdf_page"]
    out = []
    for folder in sorted((SOURCE / "parts").iterdir()):
        if not folder.is_dir():
            continue
        for index, text_file in enumerate(sorted(folder.glob("part-*.txt")), 1):
            clip = SOURCE / "fatat" / f"{folder.name}--p{index:02d}.mp3"
            out.append((f"{folder.name}--p{index:02d}", pages.get(folder.name, 0), clip,
                        text_file.read_text(encoding="utf-8").strip()))
    return out


def voice_revision() -> str:
    if VOICES.is_file():
        data = json.loads(VOICES.read_text(encoding="utf-8"))
        return data.get("narration_voice", "")
    return ""


def analyse(clip: Path) -> dict:
    import miniaudio  # type: ignore

    decoded = miniaudio.decode_file(
        str(clip), sample_rate=SAMPLE_RATE, nchannels=1,
        output_format=miniaudio.SampleFormat.SIGNED16,
    )
    samples = array.array("h")
    samples.frombytes(decoded.samples.tobytes())
    total = len(samples) / SAMPLE_RATE
    window = int(0.05 * SAMPLE_RATE)
    voiced = 0.0
    gaps = 0
    run = 0.0
    lead = None
    for offset in range(0, len(samples) - window + 1, window):
        chunk = samples[offset:offset + window]
        rms = math.sqrt(sum(v * v for v in chunk) / window) / 32768.0
        loud = rms >= SILENCE_RMS
        if loud:
            if lead is None:
                lead = offset / SAMPLE_RATE
            voiced += window / SAMPLE_RATE
            run = 0.0
        else:
            run += window / SAMPLE_RATE
            if run >= MIN_GAP:
                gaps += 1
    return {
        "duration_s": round(total, 2),
        "speech_s": round(voiced, 2),
        "lead_silence_s": round(lead if lead is not None else total, 2),
        "gaps": gaps,
    }


def record(ids: list[str] | None) -> int:
    sys.path.insert(0, str(ROOT / "scripts"))
    import importlib.util

    spec = importlib.util.spec_from_file_location(
        "verify", ROOT / "scripts" / "verify_narration_clips.py"
    )
    verify = importlib.util.module_from_spec(spec)
    spec.loader.exec_module(verify)

    written = 0
    with LOG.open("a", encoding="utf-8") as log:
        for part_id, page, clip, text in part_paths():
            if ids and part_id not in ids:
                continue
            if not clip.is_file():
                continue
            audio = analyse(clip)
            expected = len(text) * verify.SECONDS_PER_CHAR
            ratio = audio["duration_s"] / expected if expected else 1.0
            text_of_page = verify.page_text(page)
            match = (
                verify.coverage(verify.normalise(text), verify.normalise(text_of_page))
                if text_of_page else None
            )
            flags = list(verify.verse_problems(text))
            if ratio < verify.MIN_RATIO:
                flags.append("SHORT")
            elif ratio > verify.MAX_RATIO:
                flags.append("LONG")
            if match is not None and match < verify.DEFAULT_MIN_COVERAGE:
                flags.append("WEAK PAGE OCR")
            entry = {
                "at": dt.datetime.now(dt.timezone.utc).strftime("%Y-%m-%dT%H:%M:%SZ"),
                "id": part_id,
                "page": page,
                "voice": voice_revision(),
                "chars": len(text),
                "duration_s": audio["duration_s"],
                "speech_s": audio["speech_s"],
                "lead_silence_s": audio["lead_silence_s"],
                "gaps": audio["gaps"],
                "expected_s": round(expected, 1),
                "ratio": round(ratio, 2),
                "page_match": None if match is None else round(match, 2),
                "flags": flags,
            }
            log.write(json.dumps(entry, ensure_ascii=False) + "\n")
            log.flush()
            written += 1
            print(f"{part_id:16} {audio['duration_s']:6.1f}s ratio {ratio:4.2f} "
                  f"match {'-' if match is None else f'{match:.2f}'} "
                  f"{' '.join(flags)}")
    print(f"logged {written} part(s) to {LOG}")
    return 0 if written else 1


def report(page: int | None) -> int:
    if not LOG.is_file():
        print("no pronunciation log yet", file=sys.stderr)
        return 1
    rows = [json.loads(line) for line in LOG.read_text(encoding="utf-8").splitlines() if line.strip()]
    latest: dict[str, dict] = {}
    for row in rows:
        latest[row["id"]] = row  # later records win
    chosen = [row for row in latest.values() if page is None or row["page"] == page]
    chosen.sort(key=lambda row: (row["page"], row["id"]))
    print(f"{'part':16} {'pg':>3} {'chars':>5} {'voice s':>8} {'speech s':>8} {'ratio':>5} {'match':>5}  flags")
    print("-" * 82)
    bad = 0
    for row in chosen:
        match = "-" if row["page_match"] is None else f"{row['page_match']:.2f}"
        print(f"{row['id']:16} {row['page']:>3} {row['chars']:>5} {row['duration_s']:>8.1f}"
              f" {row['speech_s']:>8.1f} {row['ratio']:>5.2f} {match:>5}  {' '.join(row['flags'])}")
        bad += 1 if row["flags"] else 0
    print("-" * 82)
    print(f"{len(chosen) - bad}/{len(chosen)} clean · {len(rows)} records in the log")
    return 1 if bad else 0


def main() -> int:
    parser = argparse.ArgumentParser(description=__doc__)
    sub = parser.add_subparsers(dest="command", required=True)
    rec = sub.add_parser("record")
    rec.add_argument("ids", nargs="*")
    rec.add_argument("--all", action="store_true")
    rep = sub.add_parser("report")
    rep.add_argument("--page", type=int, default=None)
    args = parser.parse_args()
    if args.command == "record":
        ids = None if args.all else args.ids
        if not ids and not args.all:
            print("give part ids or --all", file=sys.stderr)
            return 1
        return record(ids)
    return report(args.page)


if __name__ == "__main__":
    raise SystemExit(main())
