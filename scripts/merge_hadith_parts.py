#!/usr/bin/env python3
"""Merge the Hadith textbook parts 1 and 2 into one single PDF.

The app's Hadith book (Book 4, ``books/hadith-part-1.pdf``) is one file.
Part 1 as published ends with lesson 5 (الدرس الخامس), printed page 40;
part 2 continues with lesson 6 (الدرس السادس), printed page 41.  The merged
file is therefore part 1 in full, followed by part 2 *without* its own
cover page and the duplicated promo page (its pages 1-2), so the printed
page numbering stays continuous: 40 -> 41.

Both sources are the public Google Drive files already pinned by
``scripts/download_books.sh``; their SHA-256 values below are the exact
bytes currently published in the store release.  Anything else (a changed
Drive file, a wrong page count, a page whose rendering differs after the
merge) fails closed before anything is published.

Usage:
  # Merge already-downloaded files:
  python3 scripts/merge_hadith_parts.py --part1 P1.pdf --part2 P2.pdf --out merged.pdf

  # Full-collect integration (app assets): download part 2, merge it into
  # the part 1 already sitting in the assets folder, in place:
  python3 scripts/merge_hadith_parts.py --in-place path/to/hadith-part-1.pdf
"""
from __future__ import annotations

import argparse
import hashlib
import json
import subprocess
import sys
import tempfile
from pathlib import Path

try:
    import pymupdf as fitz
except ImportError:  # Compatibility with PyMuPDF installations exposing only fitz.
    import fitz  # type: ignore[no-redef]

DEST = "books/hadith-part-1.pdf"
PART1_DRIVE_ID = "14V64TVQ0KKgSrn7-dEM1DhzCixi-WxUs"
PART2_DRIVE_ID = "1azLcY4ZMfcSuhKEFg072b1mjuuuCg0MK"
PART1_SHA256 = "1e3311fb84168786edc9f9a63adb0c1213292d034c8b5b60b56bc4629b73e46d"
PART2_SHA256 = "77a55a23f56a3fa0c49ccd6801b95ec3b87b9e6e30e124f9711cdc6a729d0332"
# Filled after the first verified publish; lets --in-place and the limited
# publisher recognise an already-merged file instead of merging it twice.
MERGED_SHA256 = "7a6ea0a300856658e583f58a806a38368f586edd35e504a77af162ec3e8ba575"
EXPECTED_PART1_PAGES = 41
EXPECTED_PART2_PAGES = 34
# 0-based index of part 2's first content page (الدرس السادس, printed 41):
# pages 1 (its own cover) and 2 (the duplicated promo insert) are skipped.
PART2_FIRST_INCLUDED_INDEX = 2
EXPECTED_MERGED_PAGES = EXPECTED_PART1_PAGES + (
    EXPECTED_PART2_PAGES - PART2_FIRST_INCLUDED_INDEX
)
FOOTER_TEXT = "http://E-learning-moe.edu.ye"


def sha256_file(path: Path) -> str:
    digest = hashlib.sha256()
    with path.open("rb") as stream:
        for chunk in iter(lambda: stream.read(1024 * 1024), b""):
            digest.update(chunk)
    return digest.hexdigest()


def download_drive(file_id: str, target: Path) -> Path:
    """Download a public Drive file exactly like download_books.sh does."""
    target.parent.mkdir(parents=True, exist_ok=True)
    temporary = target.with_name(f".{target.name}.{target.suffix}.part")
    if temporary.exists():
        raise ValueError(f"Refusing to overwrite partial download: {temporary}")
    url = (
        "https://drive.usercontent.google.com/u/0/uc"
        f"?id={file_id}&export=download"
    )
    result = subprocess.run(
        [
            "curl", "--fail", "--location", "--retry", "3", "--retry-all-errors",
            "--retry-delay", "2", "--connect-timeout", "30", "--max-time", "1200",
            url, "--output", str(temporary),
        ],
        check=False,
    )
    if result.returncode != 0:
        raise ValueError(f"Drive download failed for file id {file_id}")
    if not temporary.is_file() or temporary.read_bytes()[:5] != b"%PDF-":
        raise ValueError(f"Drive download is not a PDF for file id {file_id}")
    temporary.rename(target)
    return target


def verify_source(
    path: Path,
    *,
    expected_sha256: str,
    expected_pages: int,
    label: str,
) -> dict:
    if not path.is_file():
        raise ValueError(f"Missing {label}: {path}")
    data_head = path.read_bytes()[:5]
    if data_head != b"%PDF-":
        raise ValueError(f"{label} is not a PDF: {path}")
    digest = sha256_file(path)
    if expected_sha256 and digest != expected_sha256:
        raise ValueError(
            f"{label} SHA-256 differs from the pinned published file: "
            f"expected {expected_sha256}, got {digest} ({path})"
        )
    doc = fitz.open(path)
    try:
        if doc.page_count != expected_pages:
            raise ValueError(
                f"{label} page count differs: expected {expected_pages}, "
                f"got {doc.page_count} ({path})"
            )
        return {
            "path": str(path),
            "bytes": path.stat().st_size,
            "sha256": digest,
            "pages": doc.page_count,
        }
    finally:
        doc.close()


def _page_text_without_footer(page) -> str:
    text = page.get_text().replace(FOOTER_TEXT, " ")
    return " ".join(text.split())


def boundary_text_status(
    part1: Path,
    part2: Path,
    *,
    lesson5_text: str = "الدرس الخامس",
    lesson6_text: str = "الدرس السادس",
) -> dict:
    """Report the lesson-boundary evidence available in the text layer.

    The published PDFs are scanned images whose only text layer is the
    footer line, so for the real files both entries come back ``None``
    (unknown) instead of guessing; the human visual check of the boundary
    pages (part 1 ends printed 40 / الدرس الخامس, part 2 begins printed 41 /
    الدرس السادس) is recorded in store/reviews/hadith/README.md.
    """
    status: dict[str, object] = {
        "part1_last_pages_contain_lesson5": None,
        "part2_first_pages_contain_lesson6": None,
    }
    doc1 = fitz.open(part1)
    try:
        tail = ""
        for index in range(max(0, doc1.page_count - 6), doc1.page_count):
            tail += " " + _page_text_without_footer(doc1[index])
        if tail.strip():
            status["part1_last_pages_contain_lesson5"] = lesson5_text in tail
    finally:
        doc1.close()

    doc2 = fitz.open(part2)
    try:
        head = ""
        last = min(doc2.page_count, PART2_FIRST_INCLUDED_INDEX + 6)
        for index in range(PART2_FIRST_INCLUDED_INDEX, last):
            head += " " + _page_text_without_footer(doc2[index])
        if head.strip():
            status["part2_first_pages_contain_lesson6"] = lesson6_text in head
    finally:
        doc2.close()
    return status


def merge_pdfs(
    part1: Path,
    part2: Path,
    out: Path,
    *,
    expected_part1_pages: int = EXPECTED_PART1_PAGES,
    expected_part2_pages: int = EXPECTED_PART2_PAGES,
    skip_part2_front_pages: int = PART2_FIRST_INCLUDED_INDEX,
) -> dict:
    """Merge part 1 in full plus part 2 from its first content page."""
    doc1 = fitz.open(part1)
    doc2 = fitz.open(part2)
    try:
        if doc1.page_count != expected_part1_pages:
            raise ValueError(
                f"Part 1 page count differs: expected {expected_part1_pages}, "
                f"got {doc1.page_count}"
            )
        if doc2.page_count != expected_part2_pages:
            raise ValueError(
                f"Part 2 page count differs: expected {expected_part2_pages}, "
                f"got {doc2.page_count}"
            )
        metadata = dict(doc1.metadata)
        doc1.insert_pdf(doc2, from_page=skip_part2_front_pages)
        expected_pages = expected_part1_pages + (
            expected_part2_pages - skip_part2_front_pages
        )
        if doc1.page_count != expected_pages:
            raise ValueError(
                f"Merged page count differs: expected {expected_pages}, "
                f"got {doc1.page_count}"
            )
        doc1.set_metadata(metadata)
        out.parent.mkdir(parents=True, exist_ok=True)
        doc1.save(
            out,
            garbage=0,
            deflate=False,
            clean=False,
            no_new_id=True,
            reproducible=True,
        )
    finally:
        doc1.close()
        doc2.close()
    return verify_merged(part1, part2, out, skip_part2_front_pages)


def _render_digest(page) -> str:
    pixmap = page.get_pixmap(matrix=fitz.Matrix(0.5, 0.5), alpha=False)
    digest = hashlib.sha256()
    digest.update(f"{pixmap.width}x{pixmap.height};".encode())
    digest.update(pixmap.samples)
    return digest.hexdigest()


def verify_merged(
    part1: Path,
    part2: Path,
    merged: Path,
    skip_part2_front_pages: int = PART2_FIRST_INCLUDED_INDEX,
) -> dict:
    """Every merged page must be pixel-identical to its source page."""
    sources = []
    for source_path, skip in ((part1, 0), (part2, skip_part2_front_pages)):
        doc = fitz.open(source_path)
        try:
            pages = []
            for index in range(skip, doc.page_count):
                page = doc[index]
                pages.append(((page.rect.width, page.rect.height), _render_digest(page)))
        finally:
            doc.close()
        sources.extend(pages)

    doc = fitz.open(merged)
    try:
        if doc.is_repaired or doc.needs_pass:
            raise ValueError("Merged PDF needs repair or a password")
        if doc.page_count != len(sources):
            raise ValueError(
                f"Merged page count {doc.page_count} != source pages {len(sources)}"
            )
        for index, ((width, height), digest) in enumerate(sources):
            page = doc[index]
            if abs(page.rect.width - width) > 0.01 or abs(page.rect.height - height) > 0.01:
                raise ValueError(f"Merged page {index + 1} size differs from its source")
            if _render_digest(page) != digest:
                raise ValueError(
                    f"Merged page {index + 1} renders differently from its source page"
                )
        pages = doc.page_count
    finally:
        doc.close()

    return {
        "dest": DEST,
        "merged_path": str(merged),
        "merged_pages": pages,
        "merged_bytes": merged.stat().st_size,
        "merged_sha256": sha256_file(merged),
        "skipped_part2_front_pages": skip_part2_front_pages,
        "boundary_text": boundary_text_status(part1, part2),
    }


def merge_downloaded(workdir: Path, out: Path) -> dict:
    """Download both pinned Drive sources into workdir and merge them."""
    part1 = download_drive(PART1_DRIVE_ID, workdir / "hadith-part-1.pdf")
    part2 = download_drive(PART2_DRIVE_ID, workdir / "hadith-part-2.pdf")
    info1 = verify_source(
        part1, expected_sha256=PART1_SHA256,
        expected_pages=EXPECTED_PART1_PAGES, label="Hadith part 1",
    )
    info2 = verify_source(
        part2, expected_sha256=PART2_SHA256,
        expected_pages=EXPECTED_PART2_PAGES, label="Hadith part 2",
    )
    result = merge_pdfs(part1, part2, out)
    result["part1"] = info1
    result["part2"] = info2
    if MERGED_SHA256 and result["merged_sha256"] != MERGED_SHA256:
        raise ValueError(
            "Merged SHA-256 differs from the pinned published merge: "
            f"expected {MERGED_SHA256}, got {result['merged_sha256']}"
        )
    return result


def merge_in_place(asset_path: Path) -> dict:
    """Merge part 2 into the part-1 asset already collected on disk.

    Used by download_books.sh so every future full collection stages the
    same merged single file instead of reverting to part 1 alone.
    """
    if not asset_path.is_file():
        raise ValueError(f"Missing part 1 asset: {asset_path}")
    current_sha = sha256_file(asset_path)
    if MERGED_SHA256 and current_sha == MERGED_SHA256:
        return {"status": "already_merged", "sha256": current_sha}
    info1 = verify_source(
        asset_path, expected_sha256=PART1_SHA256,
        expected_pages=EXPECTED_PART1_PAGES, label="Hadith part 1 asset",
    )
    with tempfile.TemporaryDirectory(prefix="hadith-merge-") as temporary:
        workdir = Path(temporary)
        part2 = download_drive(PART2_DRIVE_ID, workdir / "hadith-part-2.pdf")
        info2 = verify_source(
            part2, expected_sha256=PART2_SHA256,
            expected_pages=EXPECTED_PART2_PAGES, label="Hadith part 2",
        )
        merged = workdir / "merged.pdf"
        result = merge_pdfs(asset_path, part2, merged)
        if MERGED_SHA256 and result["merged_sha256"] != MERGED_SHA256:
            raise ValueError(
                "Merged SHA-256 differs from the pinned published merge: "
                f"expected {MERGED_SHA256}, got {result['merged_sha256']}"
            )
        staging = asset_path.with_name(f".{asset_path.name}.merged-{Path(temporary).name}")
        result_bytes = merged.read_bytes()
        staging.write_bytes(result_bytes)
        staging.replace(asset_path)
    stray = asset_path.with_name("hadith-part-2.pdf")
    if stray.is_file():
        stray.unlink()
    result["status"] = "merged"
    result["part1"] = info1
    result["part2"] = info2
    return result


def main() -> int:
    parser = argparse.ArgumentParser(description=__doc__)
    group = parser.add_mutually_exclusive_group(required=True)
    group.add_argument("--part1", type=Path, help="Local part 1 PDF (with --part2/--out)")
    group.add_argument("--download-dir", type=Path, help="Download both Drive sources here and merge")
    group.add_argument("--in-place", type=Path, help="Merge part 2 into this part 1 asset in place")
    parser.add_argument("--part2", type=Path, help="Local part 2 PDF")
    parser.add_argument("--out", type=Path, help="Merged output PDF")
    args = parser.parse_args()

    if args.in_place:
        result = merge_in_place(args.in_place)
    elif args.download_dir:
        if not args.out:
            parser.error("--download-dir requires --out")
        result = merge_downloaded(args.download_dir, args.out)
    else:
        if not args.part2 or not args.out:
            parser.error("--part1 requires --part2 and --out")
        info1 = verify_source(
            args.part1, expected_sha256=PART1_SHA256,
            expected_pages=EXPECTED_PART1_PAGES, label="Hadith part 1",
        )
        info2 = verify_source(
            args.part2, expected_sha256=PART2_SHA256,
            expected_pages=EXPECTED_PART2_PAGES, label="Hadith part 2",
        )
        # A clear content-text verdict, when a text layer exists, is a hard
        # boundary check; scanned files report None (see boundary_text_status).
        boundary = boundary_text_status(args.part1, args.part2)
        if boundary["part1_last_pages_contain_lesson5"] is False:
            raise SystemExit("Part 1 tail does not contain الدرس الخامس; refusing to merge")
        if boundary["part2_first_pages_contain_lesson6"] is False:
            raise SystemExit("Part 2 head does not contain الدرس السادس; refusing to merge")
        result = merge_pdfs(args.part1, args.part2, args.out)
        result["part1"] = info1
        result["part2"] = info2
        if MERGED_SHA256 and result["merged_sha256"] != MERGED_SHA256:
            raise SystemExit(
                "Merged SHA-256 differs from the pinned published merge: "
                f"expected {MERGED_SHA256}, got {result['merged_sha256']}"
            )
    print(json.dumps(result, ensure_ascii=False, indent=2))
    return 0


if __name__ == "__main__":
    sys.exit(main())
