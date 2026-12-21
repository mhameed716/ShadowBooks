#!/usr/bin/env python3
"""Build the mathematics «التفاضل» summary from its cover and numbered full-page photos.

The user asked to order all source sheets by the printed number at the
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
STAGING = ROOT / "app/build/store-content"
DEST = "books/study/summaries/12-التفاضل.pdf"
TARGET = STAGING.joinpath(*DEST.split("/"))
SOURCE_SCALE = 0.24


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


def load_numbered_batches(intake: dict) -> tuple[list[int], dict[int, dict]]:
    records = intake.get("received_page_batches")
    if not isinstance(records, list) or not records:
        raise ValueError("The intake has no received page batches")

    numbered: dict[int, dict] = {}
    batch_numbers: set[int] = set()
    for record in records:
        if not isinstance(record, dict):
            raise ValueError("Invalid received page-batch record in the intake")
        batch_number = record.get("batch_number")
        if type(batch_number) is not int or batch_number < 1 or batch_number in batch_numbers:
            raise ValueError(f"Invalid or duplicate batch number in intake: {batch_number!r}")
        batch_numbers.add(batch_number)

        raw_path = str(record.get("manifest_path", ""))
        relative = Path(raw_path)
        if not raw_path or relative.is_absolute() or ".." in relative.parts:
            raise ValueError(f"Unsafe batch manifest path: {raw_path!r}")
        manifest = load_json(ROOT / relative)
        if (
            manifest.get("series_id") != "mathematics-differentiation"
            or manifest.get("batch_number") != batch_number
            or manifest.get("missing_printed_page_numbers") != []
            or manifest.get("duplicate_printed_page_numbers") != []
        ):
            raise ValueError(f"Batch {batch_number} manifest is invalid or incomplete")
        page_range = manifest.get("complete_for_range")
        if (
            not isinstance(page_range, list)
            or len(page_range) != 2
            or any(type(value) is not int for value in page_range)
            or page_range[0] < 1
            or page_range[1] < page_range[0]
        ):
            raise ValueError(f"Batch {batch_number} has an invalid printed-page range")
        expected_batch_pages = list(range(page_range[0], page_range[1] + 1))
        if record.get("complete_for_range", page_range) != page_range:
            raise ValueError(f"Intake and manifest disagree about batch {batch_number}'s page range")
        if record.get("verified_printed_page_numbers", expected_batch_pages) != expected_batch_pages:
            raise ValueError(f"Intake and manifest disagree about batch {batch_number}'s printed pages")
        if record.get("missing_printed_page_numbers", []) != [] or record.get("duplicate_printed_page_numbers", []) != []:
            raise ValueError(f"Intake batch {batch_number} records missing or duplicate pages")

        images = manifest.get("images")
        excluded_duplicates = manifest.get("excluded_duplicate_images", [])
        if not isinstance(excluded_duplicates, list):
            raise ValueError(f"Batch {batch_number} has an invalid excluded-duplicate list")
        received_count = len(images) + len(excluded_duplicates) if isinstance(images, list) else -1
        if (
            not isinstance(images, list)
            or manifest.get("source_image_count") != len(images)
            or len(images) != len(expected_batch_pages)
            or record.get("image_count") != len(images)
            or manifest.get("received_file_count", received_count) != received_count
            or record.get("received_file_count", received_count) != received_count
            or manifest.get("excluded_duplicate_image_count", len(excluded_duplicates))
            != len(excluded_duplicates)
            or record.get("excluded_duplicate_image_count", len(excluded_duplicates))
            != len(excluded_duplicates)
        ):
            raise ValueError(f"Batch {batch_number} image counts do not match its reviewed records")
        reported_count = record.get("user_reported_image_count")
        if reported_count is not None and reported_count != received_count:
            raise ValueError(f"Batch {batch_number} count differs from the user's received image count")

        batch_pages: set[int] = set()
        for image in images:
            pages = image.get("pages", []) if isinstance(image, dict) else []
            if len(pages) != 1 or not isinstance(pages[0], dict):
                raise ValueError(f"Each image in batch {batch_number} must map to one printed page")
            page_number = pages[0].get("printed_page_number")
            if (
                type(page_number) is not int
                or page_number not in expected_batch_pages
                or page_number in batch_pages
                or page_number in numbered
            ):
                raise ValueError(f"Invalid or duplicate printed page number: {page_number!r}")
            if pages[0].get("included_in_pdf") is not True:
                raise ValueError(f"Printed page {page_number} is not marked for PDF inclusion")
            if pages[0].get("visual_review_status") != "reviewed":
                raise ValueError(f"Printed page {page_number} has not been visually reviewed")
            batch_pages.add(page_number)
            numbered[page_number] = image
        if batch_pages != set(expected_batch_pages):
            raise ValueError(
                f"Batch {batch_number} does not cover its declared range: "
                f"expected {expected_batch_pages}, found {sorted(batch_pages)}"
            )

        excluded_page_numbers: list[int] = []
        for duplicate in excluded_duplicates:
            if not isinstance(duplicate, dict):
                raise ValueError(f"Batch {batch_number} has an invalid excluded duplicate")
            page_number = duplicate.get("printed_page_number")
            if (
                type(page_number) is not int
                or page_number not in numbered
                or page_number in batch_pages
                or duplicate.get("duplicate_of_existing_printed_page_number") != page_number
            ):
                raise ValueError(f"Batch {batch_number} has an unverified duplicate page: {page_number!r}")
            if duplicate.get("included_in_pdf") is not False:
                raise ValueError(f"Duplicate printed page {page_number} must be excluded from the PDF")
            if duplicate.get("visual_review_status") != "reviewed":
                raise ValueError(f"Duplicate printed page {page_number} has not been visually reviewed")
            duplicate_source = validate_source(duplicate, label=f"excluded duplicate page {page_number}")
            duplicate_source["doc"].close()
            excluded_page_numbers.append(page_number)
        if len(set(excluded_page_numbers)) != len(excluded_page_numbers):
            raise ValueError(f"Batch {batch_number} repeats an excluded duplicate page number")
        if (
            manifest.get("excluded_duplicate_printed_page_numbers", []) != excluded_page_numbers
            or record.get("excluded_duplicate_printed_page_numbers", excluded_page_numbers)
            != excluded_page_numbers
        ):
            raise ValueError(f"Intake and manifest disagree about batch {batch_number}'s excluded duplicates")

    expected_pages = list(range(1, max(numbered) + 1))
    if sorted(numbered) != expected_pages:
        raise ValueError(f"Printed page sequence must be contiguous from 1; found {sorted(numbered)}")
    return expected_pages, numbered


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

    expected_printed_pages, numbered = load_numbered_batches(intake)
    document_spec = intake.get("combined_document", {}).get("final_pdf", {})
    expected_pdf_pages = 1 + len(expected_printed_pages)
    last_printed_page = expected_printed_pages[-1]
    if (
        document_spec.get("dest") != DEST
        or document_spec.get("expected_pages") != expected_pdf_pages
        or document_spec.get("page_order") != ["cover", *expected_printed_pages]
    ):
        raise ValueError("The combined-document specification does not match the reviewed page batches")

    cover = validate_source(cover_spec, label="cover")
    page_sources: list[tuple[int, dict, dict]] = []
    for printed_page_number in expected_printed_pages:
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

        if output.page_count != expected_pdf_pages:
            raise ValueError(f"Expected {expected_pdf_pages} PDF pages; created {output.page_count}")
        output.set_metadata(
            {
                "title": "التفاضل",
                "subject": f"ملخص التفاضل في الرياضيات؛ الغلاف ثم الصفحات المطبوعة 1–{last_printed_page}",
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
    rendered_pages = 0
    try:
        if not check.is_pdf or check.is_repaired or check.needs_pass or check.page_count != expected_pdf_pages:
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
            preview = page.get_pixmap(matrix=fitz.Matrix(0.1, 0.1), alpha=False)
            if len(set(preview.samples)) < 8:
                raise ValueError(f"PDF page {index} did not render its source photograph")
            rendered_pages += 1
    finally:
        check.close()

    payload = TARGET.read_bytes()
    print(
        json.dumps(
            {
                "dest": DEST,
                "size": len(payload),
                "sha256": sha256(payload),
                "pdf_pages": expected_pdf_pages,
                "cover_first": True,
                "printed_page_numbers_in_order": expected_printed_pages,
                "original_jpeg_streams_verified": len(expected_hashes),
                "rendered_pages_verified": rendered_pages,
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
