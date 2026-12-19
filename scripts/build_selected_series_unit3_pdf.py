#!/usr/bin/env python3
"""Build standalone chemistry unit 3 from original, unchanged spread JPEGs.

Every output page is a PDF viewport over an original JPEG stream. The printed
folio and each image's display_rotation_ccw/display_side in the intake
manifests determine the crop and PDF-only rotation; source pixels are never
rotated, resized, enhanced, or recompressed.
"""
from __future__ import annotations

import hashlib
import json
import re
import sys
from pathlib import Path, PurePosixPath

try:
    import pymupdf as fitz
except ImportError:  # Compatibility with PyMuPDF installations exposing only fitz.
    import fitz  # type: ignore[no-redef]

ROOT = Path(__file__).resolve().parents[1]
BATCH_003 = ROOT / "editorial/chemistry/selected-series/batches/003/manifest.json"
BATCH_004 = ROOT / "editorial/chemistry/selected-series/batches/004/manifest.json"
STAGING = ROOT / "app/build/store-content"
DEST = "books/study/summaries/09-الوحدة_الثالثة.pdf"
TARGET = STAGING.joinpath(*PurePosixPath(DEST).parts)
SOURCE_SCALE = 0.24  # points per source pixel; only defines a PDF source page
PAGE_WIDTH, PAGE_HEIGHT = 504.0, 756.0  # custom 7 x 10.5 in portrait page
EXPECTED_FOLIOS = list(range(43, 83))
UNIT_TITLE = "الطاقة الكهربائية الناتجة عن تفاعلات الأكسدة والاختزال (الكيمياء الكهربائية)"


def sha256(data: bytes) -> str:
    return hashlib.sha256(data).hexdigest()


def load_manifest(path: Path) -> dict:
    value = json.loads(path.read_text(encoding="utf-8"))
    if not isinstance(value, dict):
        raise ValueError(f"Manifest root must be an object: {path}")
    return value


def safe_source_path(value: object) -> Path:
    if not isinstance(value, str):
        raise ValueError(f"Invalid source image path: {value!r}")
    relative = PurePosixPath(value)
    if relative.is_absolute() or ".." in relative.parts or "\\" in value:
        raise ValueError(f"Unsafe source image path: {value!r}")
    path = ROOT.joinpath(*relative.parts)
    if not path.is_file():
        raise ValueError(f"Source image is missing: {value}")
    return path


def collect_unit3_pages() -> list[tuple[int, dict, dict]]:
    """Collect exactly printed folios 43–82 from the confirmed manifests."""
    first = load_manifest(BATCH_003)
    latest = load_manifest(BATCH_004)
    completion = latest.get("unit_3_collection_completion", {})
    if completion.get("complete") is not True:
        raise ValueError("Batch 004 does not confirm complete unit 3 folio coverage")
    if completion.get("missing_printed_folios") != []:
        raise ValueError("Batch 004 reports missing printed folios")
    authorization = latest.get("unit_3_publication_authorization", {})
    if (
        authorization.get("received") is not True
        or authorization.get("obstruction_acceptance_received") is not True
    ):
        raise ValueError("Unit 3 publication and documented-obstruction authorization is not recorded")

    pages: list[tuple[int, dict, dict]] = []
    for image in first.get("images", []):
        for page in image.get("pages", []):
            if (
                page.get("printed_folio") == 43
                and page.get("role") == "unit_page"
                and page.get("confirmed_unit_number") == 3
            ):
                pages.append((43, image, page))

    for image in latest.get("images", []):
        for page in image.get("pages", []):
            if page.get("eligible_for_standalone_unit_3_document") is True:
                folio = page.get("printed_folio")
                if (
                    type(folio) is not int
                    or page.get("role") != "unit_page"
                    or page.get("confirmed_unit_number") != 3
                ):
                    raise ValueError(
                        f"Invalid unit 3 page marked eligible: {image.get('source_filename')} {page!r}"
                    )
                pages.append((folio, image, page))

    pages.sort(key=lambda item: item[0])
    folios = [item[0] for item in pages]
    if folios != EXPECTED_FOLIOS:
        raise ValueError(f"Printed folios must be exactly 43–82 once each; found {folios}")

    for folio, image, page in pages:
        if page.get("confirmed_unit_title") != UNIT_TITLE:
            raise ValueError(f"Unexpected unit title for printed folio {folio}")
        if page.get("display_side") not in {"left", "right"}:
            raise ValueError(f"Missing/invalid display side for printed folio {folio}")
        if type(image.get("display_rotation_ccw")) is not int or image["display_rotation_ccw"] not in {0, 90, 180, 270}:
            raise ValueError(f"Missing/invalid display_rotation_ccw for printed folio {folio}")
        # A page-specific quarter turn would turn this portrait book page
        # sideways. Current manifests confirm zero for every unit 3 page.
        if page.get("additional_rotation_ccw", 0) != 0:
            raise ValueError(f"Unexpected additional page rotation for printed folio {folio}")
        safe_source_path(image.get("path"))

    # Folio 43 is intentionally sourced from the previous intake batch; folios
    # 44–82 come from batch 004. Folio 83 is a page of unit 4 and is excluded.
    if pages[0][1].get("source_filename") != "1000282762.jpg":
        raise ValueError("Printed folio 43 no longer maps to its confirmed source image")
    if any(folio == 83 for folio, _, _ in pages):
        raise ValueError("Printed folio 83 is outside unit 3 and must not be included")
    return pages


def source_clip_for_side(
    width: int,
    height: int,
    display_side: str,
    display_rotation_ccw: int,
):
    """Map the displayed left/right page half back to raw-image coordinates.

    Rotation uses the manifest's counter-clockwise convention (the same
    direction PyMuPDF's ``show_pdf_page(..., rotate=...)`` applies). A quarter
    turn swaps the raw vertical halves into displayed left/right halves; a
    half turn swaps the raw left/right halves.
    """
    if display_side not in {"left", "right"}:
        raise ValueError(f"Unknown spread side: {display_side!r}")
    if type(display_rotation_ccw) is not int or display_rotation_ccw not in {0, 90, 180, 270}:
        raise ValueError(f"Invalid display rotation: {display_rotation_ccw!r}")
    if width <= 0 or height <= 0:
        raise ValueError(f"Invalid source dimensions: {width} x {height}")

    display_width, display_height = (
        (height, width) if display_rotation_ccw in {90, 270} else (width, height)
    )
    # Each photographed spread is 4:3 after display rotation; each half-page
    # is 2:3 and therefore fits the portrait PDF viewport without trimming.
    if display_width <= display_height or display_width * 3 != display_height * 4:
        raise ValueError(
            f"Expected a 4:3 landscape spread after rotation; got {display_width} x {display_height}"
        )

    right = display_side == "right"
    if display_rotation_ccw == 0:
        bounds = (width / 2, 0, width, height) if right else (0, 0, width / 2, height)
    elif display_rotation_ccw == 90:
        bounds = (0, height / 2, width, height) if right else (0, 0, width, height / 2)
    elif display_rotation_ccw == 180:
        bounds = (0, 0, width / 2, height) if right else (width / 2, 0, width, height)
    else:  # 270 degrees counter-clockwise
        bounds = (0, 0, width, height / 2) if right else (0, height / 2, width, height)
    return fitz.Rect(*bounds)


def make_source_record(image: dict) -> dict:
    path = safe_source_path(image.get("path"))
    if image.get("source_filename") != path.name:
        raise ValueError(f"Manifest source filename does not match its path: {path.relative_to(ROOT)}")
    data = path.read_bytes()
    expected_bytes = image.get("bytes")
    expected_sha = image.get("sha256")
    expected_pixels = image.get("raw_pixels")
    if type(expected_bytes) is not int or len(data) != expected_bytes:
        raise ValueError(f"Original image byte-size mismatch: {path.relative_to(ROOT)}")
    actual_sha = sha256(data)
    if not isinstance(expected_sha, str) or actual_sha != expected_sha:
        raise ValueError(f"Original image SHA-256 mismatch: {path.relative_to(ROOT)}")
    if not data.startswith(b"\xff\xd8\xff"):
        raise ValueError(f"Expected original JPEG bytes: {path.relative_to(ROOT)}")

    pixmap = fitz.Pixmap(data)
    width, height = pixmap.width, pixmap.height
    if expected_pixels != [width, height]:
        raise ValueError(f"JPEG dimensions differ from manifest: {path.relative_to(ROOT)}")

    source_doc = fitz.open()
    source_page = source_doc.new_page(width=width * SOURCE_SCALE, height=height * SOURCE_SCALE)
    xref = source_page.insert_image(source_page.rect, stream=data, alpha=0, keep_proportion=False)
    embedded = source_doc.extract_image(xref)["image"]
    if sha256(embedded) != actual_sha:
        source_doc.close()
        raise ValueError(f"JPEG stream changed during PDF placement: {path.relative_to(ROOT)}")

    return {
        "path": path,
        "sha": actual_sha,
        "width": width,
        "height": height,
        "doc": source_doc,
    }


def canonicalize_resource_names(path: Path) -> int:
    """Replace randomized XObject names and repair classic xref offsets.

    MuPDF's temporary namespace length can vary between processes. Fixed-length
    stable names make the PDF byte-identical across builds; xref entries are
    adjusted for the resulting stream-length changes without touching image
    data or page pixels.
    """
    data = path.read_bytes()
    token_pattern = re.compile(rb"(fz(?:Img|Frm)-)([A-Za-z0-9]+-[A-Za-z0-9]+)(?=-[0-9]+)")
    first_seen: dict[bytes, int] = {}
    for match in token_pattern.finditer(data):
        first_seen.setdefault(match.group(2), match.start())
    tokens = sorted(first_seen, key=first_seen.get)
    if not tokens:
        raise ValueError("Could not find MuPDF XObject names to canonicalize")

    matches: list[tuple[int, int, bytes]] = []
    stable_names: dict[bytes, bytes] = {}
    for index, token in enumerate(tokens):
        stable_names[token] = f"U3-{index:014d}".encode("ascii")
    for match in token_pattern.finditer(data):
        replacement = match.group(1) + stable_names[match.group(2)]
        if replacement != match.group(0):
            matches.append((match.start(), match.end(), replacement))

    # Use the original startxref offset as the canonical source of the xref
    # table position; all name replacements occur in indirect objects before it.
    start_match = re.search(rb"startxref\s+(\d+)\s+%%EOF\s*$", data)
    if start_match is None:
        raise ValueError("Could not find the PDF startxref pointer")
    old_xref_start = int(start_match.group(1))
    if data[old_xref_start : old_xref_start + 4] != b"xref":
        raise ValueError("Expected a classic PDF xref table")

    events: list[tuple[int, int]] = []
    for start, end, replacement in matches:
        events.append((start, len(replacement) - (end - start)))
    for start, end, replacement in reversed(matches):
        data = data[:start] + replacement + data[end:]

    def offset_delta(old_offset: int) -> int:
        return sum(delta for position, delta in events if position < old_offset)

    new_xref_start = old_xref_start + offset_delta(old_xref_start)
    if data[new_xref_start : new_xref_start + 4] != b"xref":
        raise ValueError("Xref table moved to an unexpected location")
    xref_header_end = data.find(b"\n", new_xref_start) + 1
    trailer_pos = data.find(b"trailer", xref_header_end)
    if xref_header_end <= new_xref_start or trailer_pos < 0:
        raise ValueError("Could not parse the classic PDF xref table")

    lines = data[xref_header_end:trailer_pos].splitlines(keepends=True)
    rewritten: list[bytes] = []
    line_index = 0
    while line_index < len(lines):
        header = lines[line_index]
        if not header.strip():
            rewritten.append(header)
            line_index += 1
            continue
        section = re.fullmatch(rb"\s*(\d+)\s+(\d+)\s*\r?\n?", header)
        if section is None:
            raise ValueError(f"Unexpected xref subsection header: {header!r}")
        count = int(section.group(2))
        rewritten.append(header)
        line_index += 1
        if line_index + count > len(lines):
            raise ValueError("Truncated PDF xref subsection")
        for relative in range(count):
            entry = lines[line_index + relative]
            record = re.fullmatch(rb"(\d{10})\s+(\d{5})\s+([nf])(\s*\r?\n?)", entry)
            if record is None:
                raise ValueError(f"Unexpected PDF xref entry: {entry!r}")
            old_offset = int(record.group(1))
            generation = record.group(2)
            flag = record.group(3)
            suffix = record.group(4)
            if flag == b"n":
                adjusted = old_offset + offset_delta(old_offset)
                if adjusted >= 10_000_000_000:
                    raise ValueError("PDF object offset exceeds the classic xref limit")
                entry = f"{adjusted:010d}".encode("ascii") + b" " + generation + b" " + flag + suffix
            rewritten.append(entry)
        line_index += count

    rebuilt_xref = b"".join(rewritten)
    data = data[:xref_header_end] + rebuilt_xref + data[trailer_pos:]
    start_match = re.search(rb"startxref\s+(\d+)\s+%%EOF\s*$", data)
    if start_match is None:
        raise ValueError("Lost the PDF startxref pointer while rebuilding xref entries")
    data = (
        data[: start_match.start(1)]
        + str(new_xref_start).encode("ascii")
        + data[start_match.end(1) :]
    )
    path.write_bytes(data)
    return len(matches)


def main() -> int:
    folio_pages = collect_unit3_pages()
    sources: dict[str, dict] = {}
    for _, image, _ in folio_pages:
        source_path = str(image["path"])
        if source_path not in sources:
            sources[source_path] = make_source_record(image)

    output = fitz.open()
    expected_streams: list[tuple[int, str]] = []
    crop_audit: list[dict[str, object]] = []
    try:
        for folio, image, page_entry in folio_pages:
            source_path = str(image["path"])
            record = sources[source_path]
            rotation = int(image["display_rotation_ccw"])
            clip = source_clip_for_side(
                record["width"],
                record["height"],
                str(page_entry["display_side"]),
                rotation,
            ) * SOURCE_SCALE
            page = output.new_page(width=PAGE_WIDTH, height=PAGE_HEIGHT)
            page.show_pdf_page(
                page.rect,
                record["doc"],
                0,
                clip=clip,
                rotate=rotation,
                keep_proportion=True,
            )
            expected_streams.append((folio, record["sha"]))
            crop_audit.append(
                {
                    "printed_folio": folio,
                    "source_filename": image["source_filename"],
                    "display_side": page_entry["display_side"],
                    "display_rotation_ccw": rotation,
                    "raw_clip_pixels": [round(value) for value in source_clip_for_side(
                        record["width"], record["height"], str(page_entry["display_side"]), rotation
                    )],
                }
            )

        if output.page_count != len(EXPECTED_FOLIOS):
            raise ValueError(f"Expected 40 PDF pages; created {output.page_count}")
        output.set_metadata(
            {
                "title": "السلسلة المختارة في الكيمياء — الوحدة الثالثة",
                "subject": f"الكيمياء؛ الوحدة الثالثة؛ الفوليوهات المطبوعة 43–82؛ {UNIT_TITLE}",
                "creator": "ShadowBooks store PDF builder",
                "producer": f"PyMuPDF {fitz.VersionBind}; original JPEG streams preserved",
                "keywords": "الكيمياء، الكيمياء الكهربائية، الأكسدة والاختزال",
            }
        )
        output.set_toc([[1, f"الوحدة الثالثة — {UNIT_TITLE}", 1]])

        TARGET.parent.mkdir(parents=True, exist_ok=True)
        TARGET.unlink(missing_ok=True)
        output.save(TARGET, garbage=0, deflate=False, clean=False, no_new_id=True, reproducible=True)
    finally:
        output.close()
        for record in sources.values():
            record["doc"].close()

    canonicalized = canonicalize_resource_names(TARGET)
    check = fitz.open(TARGET)
    try:
        if not check.is_pdf or check.is_repaired or check.needs_pass or check.page_count != 40:
            raise ValueError("Serialized unit 3 PDF failed structural validation")
        for index, ((folio, expected_sha), page) in enumerate(zip(expected_streams, check), start=1):
            embedded_hashes = [
                sha256(check.extract_image(image[0])["image"])
                for image in check.get_page_images(index - 1, full=True)
            ]
            if embedded_hashes != [expected_sha]:
                raise ValueError(
                    f"Original JPEG stream mismatch on PDF page {index} (folio {folio}): {embedded_hashes}"
                )
            if page.rotation != 0 or abs(page.rect.width - PAGE_WIDTH) > 0.01 or abs(page.rect.height - PAGE_HEIGHT) > 0.01:
                raise ValueError(f"Unexpected PDF page geometry on printed folio {folio}")
    finally:
        check.close()

    data = TARGET.read_bytes()
    manifest = load_manifest(BATCH_004)
    print(
        json.dumps(
            {
                "dest": DEST,
                "size": len(data),
                "sha256": sha256(data),
                "pdf_pages": len(EXPECTED_FOLIOS),
                "printed_folios": EXPECTED_FOLIOS,
                "excluded_folio_83": True,
                "original_source_images_verified": len(sources),
                "embedded_original_jpeg_streams_verified": len(expected_streams),
                "visible_obstructions_retained": [item["id"] for item in manifest.get("visible_obstructions", [])],
                "source_raster_edits": False,
                "canonicalized_resource_name_occurrences": canonicalized,
                "crop_audit": crop_audit,
            },
            ensure_ascii=False,
            indent=2,
        )
    )
    return 0


if __name__ == "__main__":
    sys.exit(main())
