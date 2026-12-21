#!/usr/bin/env python3
"""Build the mathematics «التفاضل» summary from its cover and numbered full-page photos.

The user asked to order the ten source sheets by the printed number at the
bottom. The PDF keeps the complete original JPEG for every page: no crop,
resampling, raster rotation, color correction, or JPEG recompression is applied.
EXIF orientation is represented as a PDF placement rotation only.
"""
from __future__ import annotations

import hashlib
import json
import struct
import sys
from pathlib import Path

try:
    import pymupdf as fitz
except ImportError:  # Compatibility with PyMuPDF installations exposing only fitz.
    import fitz  # type: ignore[no-redef]

from selected_series_pdf_utils import (
    add_full_source_page,
    canonicalize_resource_names,
    displayed_dimensions,
)

ROOT = Path(__file__).resolve().parents[1]
INTAKE_PATH = ROOT / "editorial/mathematics/differentiation/intake.json"
BATCH_PATH = ROOT / "editorial/mathematics/differentiation/batches/001/manifest.json"
STAGING = ROOT / "app/build/store-content"
DEST = "books/study/summaries/12-التفاضل.pdf"
TARGET = STAGING.joinpath(*DEST.split("/"))
SOURCE_SCALE = 0.24
EXPECTED_PRINTED_PAGES = list(range(1, 11))
EXPECTED_PDF_PAGES = 1 + len(EXPECTED_PRINTED_PAGES)


def sha256(data: bytes) -> str:
    return hashlib.sha256(data).hexdigest()


def load_json(path: Path) -> dict:
    value = json.loads(path.read_text(encoding="utf-8"))
    if not isinstance(value, dict):
        raise ValueError(f"Expected a JSON object in {path}")
    return value


def jpeg_exif_orientation(data: bytes) -> int:
    """Read EXIF orientation without decoding or changing the source JPEG."""
    index = 2
    while index < len(data):
        if data[index] != 0xFF:
            index += 1
            continue
        while index < len(data) and data[index] == 0xFF:
            index += 1
        if index >= len(data):
            break
        marker = data[index]
        index += 1
        if marker in (0xD8, 0xD9) or 0xD0 <= marker <= 0xD7:
            continue
        if index + 2 > len(data):
            break
        segment_size = int.from_bytes(data[index : index + 2], "big")
        segment = data[index + 2 : index + segment_size]
        if marker == 0xE1 and segment.startswith(b"Exif\x00\x00"):
            tiff = segment[6:]
            endian = "<" if tiff[:2] == b"II" else ">" if tiff[:2] == b"MM" else None
            if endian is None or len(tiff) < 8:
                raise ValueError("Malformed EXIF orientation metadata")
            ifd_offset = struct.unpack(endian + "I", tiff[4:8])[0]
            if ifd_offset + 2 > len(tiff):
                raise ValueError("Malformed EXIF IFD offset")
            count = struct.unpack(endian + "H", tiff[ifd_offset : ifd_offset + 2])[0]
            for item in range(count):
                entry_offset = ifd_offset + 2 + item * 12
                if entry_offset + 12 > len(tiff):
                    break
                tag, kind, item_count = struct.unpack(
                    endian + "HHI", tiff[entry_offset : entry_offset + 8]
                )
                if tag == 0x0112 and kind == 3 and item_count >= 1:
                    return struct.unpack(endian + "H", tiff[entry_offset + 8 : entry_offset + 10])[0]
            return 0
        index += segment_size
    return 0


def validate_source(spec: dict, *, label: str) -> dict:
    relative = Path(str(spec.get("path", "")))
    if relative.is_absolute() or ".." in relative.parts:
        raise ValueError(f"Unsafe source image path for {label}: {relative}")
    path = ROOT / relative
    data = path.read_bytes()
    digest = sha256(data)
    if not data.startswith(b"\xff\xd8\xff"):
        raise ValueError(f"Expected an original JPEG for {label}: {path}")
    if len(data) != spec.get("bytes") or digest != spec.get("sha256"):
        raise ValueError(f"Source image size/hash differs from its intake record: {path}")

    pixmap = fitz.Pixmap(data)
    width, height = pixmap.width, pixmap.height
    expected_pixels = spec.get("raw_pixels")
    if expected_pixels is not None and expected_pixels != [width, height]:
        raise ValueError(
            f"Raw pixel dimensions differ for {path}: expected {expected_pixels}, got {[width, height]}"
        )
    exif_orientation = spec.get("source_exif_orientation", 0)
    actual_exif_orientation = jpeg_exif_orientation(data)
    if actual_exif_orientation != exif_orientation:
        raise ValueError(
            f"EXIF orientation differs from the manifest for {path}: "
            f"expected {exif_orientation}, got {actual_exif_orientation}"
        )
    rotation = spec.get("display_rotation_ccw", 0)
    orientation_rotations = {0: 0, 1: 0, 3: 180, 6: 270, 8: 90}
    if type(exif_orientation) is not int or exif_orientation not in orientation_rotations:
        raise ValueError(f"Unsupported recorded EXIF orientation for {path}: {exif_orientation!r}")
    if type(rotation) is not int or rotation != orientation_rotations[exif_orientation]:
        raise ValueError(f"Incorrect PDF display rotation for {path}: {rotation!r}")

    source_doc = fitz.open()
    source_page = source_doc.new_page(width=width * SOURCE_SCALE, height=height * SOURCE_SCALE)
    xref = source_page.insert_image(source_page.rect, stream=data, alpha=0, keep_proportion=False)
    embedded = source_doc.extract_image(xref)["image"]
    if sha256(embedded) != digest:
        source_doc.close()
        raise ValueError(f"Original JPEG stream changed during PDF placement: {path}")
    return {
        "path": path,
        "sha256": digest,
        "bytes": len(data),
        "width": width,
        "height": height,
        "rotation": rotation,
        "doc": source_doc,
    }


def main() -> int:
    intake = load_json(INTAKE_PATH)
    if (
        intake.get("series_id") != "mathematics-differentiation"
        or intake.get("subject_number") != 12
        or intake.get("material_kind") != "summary"
        or intake.get("planned_store_dest") != DEST
        or intake.get("publishable") is not True
    ):
        raise ValueError("Math differentiation intake is not approved for the requested store publication")
    authorization = intake.get("publication_authorization", {})
    if authorization.get("user_requested_publish_now") is not True:
        raise ValueError("The intake does not record the user's immediate store-publication request")

    cover_spec = intake.get("cover")
    if not isinstance(cover_spec, dict):
        raise ValueError("The user-supplied summary cover is missing")
    cover_spec = dict(cover_spec)
    cover_spec.update({"raw_pixels": cover_spec.get("pixels"), "source_exif_orientation": 0, "display_rotation_ccw": 0})

    batch = load_json(BATCH_PATH)
    if (
        batch.get("series_id") != "mathematics-differentiation"
        or batch.get("complete_for_range") != [1, 10]
        or batch.get("missing_printed_page_numbers") != []
        or batch.get("duplicate_printed_page_numbers") != []
    ):
        raise ValueError("The received page batch is not a complete, non-duplicated sequence 1–10")
    images = batch.get("images")
    if not isinstance(images, list) or len(images) != len(EXPECTED_PRINTED_PAGES):
        raise ValueError("Expected exactly ten original page photographs")

    numbered: dict[int, dict] = {}
    for image in images:
        pages = image.get("pages", []) if isinstance(image, dict) else []
        if len(pages) != 1 or not isinstance(pages[0], dict):
            raise ValueError("Each source photograph must identify exactly one printed page number")
        page_number = pages[0].get("printed_page_number")
        if type(page_number) is not int or page_number in numbered:
            raise ValueError(f"Missing or duplicated printed page number: {page_number!r}")
        if pages[0].get("included_in_pdf") is not True:
            raise ValueError(f"Printed page {page_number} is not marked for inclusion")
        numbered[page_number] = image
    if sorted(numbered) != EXPECTED_PRINTED_PAGES:
        raise ValueError(f"Printed page numbers must be exactly 1–10; found {sorted(numbered)}")

    cover = validate_source(cover_spec, label="cover")
    page_sources: list[tuple[int, dict, dict]] = []
    for printed_page_number in EXPECTED_PRINTED_PAGES:
        spec = numbered[printed_page_number]
        source = validate_source(spec, label=f"printed page {printed_page_number}")
        page_sources.append((printed_page_number, spec, source))

    output = fitz.open()
    source_docs = [cover["doc"], *(source["doc"] for _, _, source in page_sources)]
    expected_hashes: list[str] = []
    expected_dimensions: list[tuple[float, float]] = []
    page_audit: list[dict] = []
    try:
        ordered_sources = [(None, cover_spec, cover)] + page_sources
        for pdf_page_number, (printed_page_number, spec, source) in enumerate(ordered_sources, start=1):
            rotation = source["rotation"]
            display_width, display_height = displayed_dimensions(
                source["width"], source["height"], rotation
            )
            page = add_full_source_page(output, source, rotation, SOURCE_SCALE)
            expected_hashes.append(source["sha256"])
            expected_dimensions.append(
                (display_width * SOURCE_SCALE, display_height * SOURCE_SCALE)
            )
            page_audit.append(
                {
                    "pdf_page": pdf_page_number,
                    "role": "cover" if printed_page_number is None else "numbered_summary_page",
                    "printed_page_number": printed_page_number,
                    "source_filename": spec.get("source_filename", Path(source["path"]).name),
                    "display_rotation_ccw": rotation,
                    "uncropped_full_source": True,
                }
            )
            if page.rotation != 0:
                raise ValueError(f"Unexpected page-level rotation on PDF page {pdf_page_number}")

        if output.page_count != EXPECTED_PDF_PAGES:
            raise ValueError(f"Expected {EXPECTED_PDF_PAGES} PDF pages; created {output.page_count}")
        output.set_metadata(
            {
                "title": "التفاضل",
                "subject": "ملخص التفاضل في الرياضيات؛ الغلاف ثم الصفحات المطبوعة 1–10",
                "creator": "ShadowBooks mathematics summary builder",
                "producer": f"PyMuPDF {fitz.VersionBind}; original JPEG streams preserved",
                "keywords": "الرياضيات، التفاضل، ملخص، صور كاملة",
            }
        )
        TARGET.parent.mkdir(parents=True, exist_ok=True)
        TARGET.unlink(missing_ok=True)
        output.save(TARGET, garbage=0, deflate=False, clean=False, no_new_id=True, reproducible=True)
    finally:
        output.close()
        for doc in source_docs:
            doc.close()

    canonicalized_names = canonicalize_resource_names(TARGET, namespace="MathDiff")
    check = fitz.open(TARGET)
    try:
        if not check.is_pdf or check.is_repaired or check.needs_pass or check.page_count != EXPECTED_PDF_PAGES:
            raise ValueError("Serialized mathematics summary PDF failed structural validation")
        for index, (page, expected_hash, expected_size) in enumerate(
            zip(check, expected_hashes, expected_dimensions), start=1
        ):
            embedded_hashes = [
                sha256(check.extract_image(image[0])["image"])
                for image in check.get_page_images(index - 1, full=True)
            ]
            if embedded_hashes != [expected_hash]:
                raise ValueError(
                    f"Original full-photo JPEG mismatch on PDF page {index}: {embedded_hashes}"
                )
            if page.rotation != 0 or (
                abs(page.rect.width - expected_size[0]) > 0.01
                or abs(page.rect.height - expected_size[1]) > 0.01
            ):
                raise ValueError(f"Full-photo page geometry mismatch on PDF page {index}")
    finally:
        check.close()

    payload = TARGET.read_bytes()
    print(
        json.dumps(
            {
                "dest": DEST,
                "size": len(payload),
                "sha256": sha256(payload),
                "pdf_pages": EXPECTED_PDF_PAGES,
                "cover_first": True,
                "printed_page_numbers_in_order": EXPECTED_PRINTED_PAGES,
                "original_jpeg_streams_verified": len(expected_hashes),
                "source_photos_cropped_or_raster_edited": False,
                "canonicalized_resource_name_occurrences": canonicalized_names,
                "source_photo_audit": page_audit,
            },
            ensure_ascii=False,
            indent=2,
        )
    )
    return 0


if __name__ == "__main__":
    sys.exit(main())
