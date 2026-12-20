#!/usr/bin/env python3
"""Extract the text of the Quran textbook pages (OCR) for narration review.

The book's PDF has no usable text layer: its glyphs come from a subset-encoded
font, so ``get_text()`` returns cipher-like characters. This script renders each
page and reads it with Tesseract's Arabic model instead, then keeps the result
next to the narration sources:

    voice-previews/quran/text/pdf-<page>.txt      # OCR of one page
    voice-previews/quran/text/pages.json          # {page: text} in one file

The output is *derived data* (not committed): it exists so every narration clip
can be checked against what the book actually says on that page.

Usage:
    python3 scripts/extract_quran_text.py --pdf <book.pdf> [--pages 5-42] [-j 8]
"""
from __future__ import annotations

import argparse
import json
import os
import sys
from concurrent.futures import ProcessPoolExecutor
from pathlib import Path

ROOT = Path(__file__).resolve().parents[1]
OUT_DIR = ROOT / "voice-previews" / "quran" / "text"
TESSDATA = Path(os.environ.get("SHADOWBOOKS_TESSDATA", "/tmp/tessdata"))
DPI = 300


def render(pdf: str, page_number: int, dpi: int = DPI):
    import pymupdf as fitz  # type: ignore
    from PIL import Image

    with fitz.open(pdf) as document:
        page = document[page_number - 1]
        pixmap = page.get_pixmap(dpi=dpi)
        return Image.frombytes("RGB", (pixmap.width, pixmap.height), pixmap.samples)


VARIANT_DPI = (300, 400)


def arabic_ratio(text: str) -> float:
    """Share of letters that are Arabic — decorations score badly, text well."""
    letters = [char for char in text if char.isalpha()]
    if not letters:
        return 0.0
    arabic = sum(1 for char in letters if "\u0600" <= char <= "\u06FF")
    return arabic / len(letters)


def ocr_page(args: tuple[str, int]) -> tuple[int, str]:
    """Best Arabic reading of the page among a few renderings/segmentations.

    The book mixes decorative fonts (headings, drop caps) with body text; one
    setting that reads the body well garbles a decorative line and vice versa,
    so each page is read more than once and the most Arabic-looking result wins.
    """
    import tesserocr  # type: ignore

    pdf, page_number = args
    readings: list[str] = []
    for dpi in VARIANT_DPI:
        image = render(pdf, page_number, dpi)
        for psm in (tesserocr.PSM.AUTO, tesserocr.PSM.SPARSE_TEXT):
            api = tesserocr.PyTessBaseAPI(path=str(TESSDATA), lang="ara", psm=psm)
            try:
                api.SetImage(image)
                text = api.GetUTF8Text()
            finally:
                api.End()
            if text.strip():
                readings.append(text)
    if not readings:
        return page_number, ""
    # Keep every reading: a checker can then accept a word that any reading
    # recognises, which is far more forgiving than one noisy transcription.
    return page_number, "\n".join(readings)


def parse_range(spec: str | None, total: int) -> list[int]:
    if not spec:
        return list(range(1, total + 1))
    pages: list[int] = []
    for part in spec.split(","):
        part = part.strip()
        if "-" in part:
            first, last = part.split("-", 1)
            pages.extend(range(int(first), int(last) + 1))
        elif part:
            pages.append(int(part))
    return [page for page in pages if 1 <= page <= total]


def main() -> int:
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--pdf", required=True)
    parser.add_argument("--pages", default=None, help="e.g. 5-42 or 5,7,9")
    parser.add_argument("-j", "--jobs", type=int, default=max(1, (os.cpu_count() or 2) - 1))
    args = parser.parse_args()

    import pymupdf as fitz  # type: ignore

    if not TESSDATA.is_dir():
        print(f"ERROR: traineddata folder {TESSDATA} is missing", file=sys.stderr)
        return 1

    OUT_DIR.mkdir(parents=True, exist_ok=True)
    with fitz.open(args.pdf) as document:
        total = document.page_count
    pages = parse_range(args.pages, total)
    print(f"OCRing {len(pages)} of {total} pages at {DPI} dpi with {args.jobs} workers …")

    collected: dict[str, str] = {}
    jobs = [(args.pdf, page) for page in pages]
    with ProcessPoolExecutor(max_workers=args.jobs) as pool:
        for done, (page, text) in enumerate(pool.map(ocr_page, jobs), 1):
            (OUT_DIR / f"pdf-{page:03d}.txt").write_text(text, encoding="utf-8")
            collected[str(page)] = text
            if done % 10 == 0 or done == len(pages):
                print(f"  {done}/{len(pages)}")

    index_path = OUT_DIR / "pages.json"
    index: dict[str, str] = {}
    if index_path.is_file():
        index = json.loads(index_path.read_text(encoding="utf-8"))
    index.update(collected)
    index_path.write_text(
        json.dumps(dict(sorted(index.items(), key=lambda item: int(item[0]))), ensure_ascii=False, indent=1),
        encoding="utf-8",
    )
    chars = sum(len(text) for text in collected.values())
    print(f"wrote {len(collected)} pages ({chars:,} characters) to {OUT_DIR}")
    return 0


if __name__ == "__main__":
    raise SystemExit(main())
