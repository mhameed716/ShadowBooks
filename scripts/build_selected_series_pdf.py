#!/usr/bin/env python3
"""Build the selected chemistry units 1–2 PDF from complete original photos.

The cover remains its own page. Each received spread JPEG is placed as one
complete PDF page in printed-folio order; no source photo is cropped, edited,
resampled, or recompressed. Manifest rotations are PDF display transforms only.
"""
from __future__ import annotations

import hashlib
import json
import sys
from pathlib import Path, PurePosixPath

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
INTAKE_PATH = ROOT / "store/reviews/selected-series/intake.json"
STAGING = ROOT / "app/build/store-content"
SOURCE_SCALE = 0.24  # points per source pixel for PDF page geometry
COVER_PAGE_WIDTH = 504.0
EXPECTED_FOLIOS = list(range(1, 43))
EXPECTED_SPREAD_IMAGES = 22


def sha256(data: bytes) -> str:
    return hashlib.sha256(data).hexdigest()


def load_json(path: Path) -> dict:
    return json.loads(path.read_text(encoding="utf-8"))


def validate_destination(dest: str) -> Path:
    path = PurePosixPath(dest)
    if path.is_absolute() or ".." in path.parts or not dest.startswith("books/") or path.suffix.lower() != ".pdf":
        raise ValueError(f"Unsafe or invalid PDF destination: {dest!r}")
    return STAGING.joinpath(*path.parts)


def make_source_record(
    root_relative_path: str,
    expected_sha: str,
    expected_bytes: int,
    expected_pixels: list[int] | None = None,
) -> dict:
    path = ROOT / root_relative_path
    data = path.read_bytes()
    actual_sha = sha256(data)
    if len(data) != expected_bytes or actual_sha != expected_sha:
        raise ValueError(f"Original image integrity mismatch: {root_relative_path}")
    if not data.startswith(b"\xff\xd8\xff"):
        raise ValueError(f"Expected an original JPEG stream: {root_relative_path}")

    pixmap = fitz.Pixmap(data)
    width, height = pixmap.width, pixmap.height
    if expected_pixels is not None and [width, height] != expected_pixels:
        raise ValueError(f"Pixel dimensions differ from the manifest: {root_relative_path}")

    source_doc = fitz.open()
    source_page = source_doc.new_page(width=width * SOURCE_SCALE, height=height * SOURCE_SCALE)
    xref = source_page.insert_image(source_page.rect, stream=data, alpha=0, keep_proportion=False)
    embedded = source_doc.extract_image(xref)["image"]
    if sha256(embedded) != actual_sha:
        source_doc.close()
        raise ValueError(f"JPEG stream changed during PDF placement: {root_relative_path}")

    return {
        "path": path,
        "sha": actual_sha,
        "width": width,
        "height": height,
        "doc": source_doc,
    }


def _checked_rotation(image: dict) -> int:
    rotation = image.get("display_rotation_ccw")
    if type(rotation) is not int or rotation not in {0, 90, 180, 270}:
        raise ValueError(
            f"Missing/invalid display_rotation_ccw for {image.get('source_filename')}: {rotation!r}"
        )
    return rotation


def main() -> int:
    intake = load_json(INTAKE_PATH)
    confirmation = intake.get("user_completion_confirmation", {})
    if intake.get("publishable") is not True or confirmation.get("received") is not True:
        raise ValueError("Selected-series intake is not confirmed and publishable")

    combined = intake.get("combined_document", {})
    if combined.get("unit_numbers") != [1, 2]:
        raise ValueError("This builder only assembles combined units 1 and 2")
    dest = combined.get("final_pdf", {}).get("dest")
    if not isinstance(dest, str):
        raise ValueError("The confirmed final PDF destination is missing from intake.json")
    target = validate_destination(dest)

    cover_spec = intake["cover"]
    cover = make_source_record(cover_spec["path"], cover_spec["sha256"], cover_spec["bytes"])

    sources: dict[str, dict] = {}
    image_specs: dict[str, dict] = {}
    folio_pages: list[tuple[int, dict, dict]] = []
    periodic_tables: list[tuple[dict, dict]] = []
    try:
        for batch in intake.get("received_page_batches", []):
            manifest_path = ROOT / batch["manifest_path"]
            manifest = load_json(manifest_path)
            for image in manifest.get("images", []):
                image_path = image["path"]
                if image_path in sources:
                    raise ValueError(f"Duplicate source image in manifests: {image_path}")
                sources[image_path] = make_source_record(
                    image_path, image["sha256"], image["bytes"], image["raw_pixels"]
                )
                image_specs[image_path] = image
                _checked_rotation(image)
                for page in image.get("pages", []):
                    if page.get("role") == "periodic_table":
                        periodic_tables.append((image, page))
                        continue
                    folio = page.get("printed_folio")
                    if folio is None or page.get("included_in_combined_document") is False:
                        continue
                    if type(folio) is int and folio in EXPECTED_FOLIOS:
                        folio_pages.append((folio, image, page))

        folio_pages.sort(key=lambda entry: entry[0])
        folios = [entry[0] for entry in folio_pages]
        if folios != EXPECTED_FOLIOS:
            raise ValueError(f"Printed folios must be exactly 1–42 once each; found {folios}")
        if len(sources) != EXPECTED_SPREAD_IMAGES:
            raise ValueError(
                f"Expected {EXPECTED_SPREAD_IMAGES} received spread images; found {len(sources)}"
            )
        if len(periodic_tables) != 1:
            raise ValueError(f"Expected one unnumbered periodic table; found {len(periodic_tables)}")

        table_source_path = periodic_tables[0][0]["path"]
        if table_source_path not in sources:
            raise ValueError("The periodic table must remain in its complete source photograph")

        first_folio_by_source: dict[str, int] = {}
        folios_by_source: dict[str, list[int]] = {}
        for folio, image, _ in folio_pages:
            source_path = image["path"]
            first_folio_by_source[source_path] = min(
                folio, first_folio_by_source.get(source_path, folio)
            )
            folios_by_source.setdefault(source_path, []).append(folio)
        ordered_sources = sorted(first_folio_by_source, key=first_folio_by_source.get)
        if len(ordered_sources) != EXPECTED_SPREAD_IMAGES:
            raise ValueError(
                f"Expected {EXPECTED_SPREAD_IMAGES} full photo pages; found {len(ordered_sources)}"
            )

        output = fitz.open()
        expected_hashes: list[str] = []
        expected_sizes: list[tuple[float, float]] = []
        source_audit: list[dict[str, object]] = []
        unit_start_pages: dict[int, int] = {}
        try:
            cover_height = COVER_PAGE_WIDTH * cover["height"] / cover["width"]
            cover_page = output.new_page(width=COVER_PAGE_WIDTH, height=cover_height)
            cover_page.show_pdf_page(cover_page.rect, cover["doc"], 0, keep_proportion=True)
            expected_hashes.append(cover["sha"])
            expected_sizes.append((COVER_PAGE_WIDTH, cover_height))

            for source_path in ordered_sources:
                image = image_specs[source_path]
                record = sources[source_path]
                rotation = _checked_rotation(image)
                display_width, display_height = displayed_dimensions(
                    record["width"], record["height"], rotation
                )
                if display_width * 3 != display_height * 4:
                    raise ValueError(
                        f"Expected a full 4:3 spread after rotation: {image.get('source_filename')} "
                        f"({display_width} x {display_height})"
                    )
                page = add_full_source_page(output, record, rotation, SOURCE_SCALE)
                expected_hashes.append(record["sha"])
                expected_sizes.append((display_width * SOURCE_SCALE, display_height * SOURCE_SCALE))
                page_number = output.page_count
                for folio in folios_by_source[source_path]:
                    if folio in {1, 15}:
                        unit_start_pages.setdefault(1 if folio == 1 else 2, page_number)

                source_folios = [
                    entry.get("printed_folio")
                    for entry in image.get("pages", [])
                    if type(entry.get("printed_folio")) is int
                ]
                source_audit.append(
                    {
                        "pdf_page": page_number,
                        "source_filename": image["source_filename"],
                        "included_folios": folios_by_source[source_path],
                        "full_photo_folios_visible": source_folios,
                        "display_rotation_ccw": rotation,
                        "uncropped_full_source": True,
                    }
                )

            if output.page_count != EXPECTED_SPREAD_IMAGES + 1:
                raise ValueError(f"Expected 23 PDF pages; created {output.page_count}")
            if set(unit_start_pages) != {1, 2}:
                raise ValueError(f"Could not locate both unit starts in the full-photo PDF: {unit_start_pages}")

            output.set_metadata(
                {
                    "title": str(combined.get("title", "السلسلة المختارة في الكيمياء")),
                    "subject": "الكيمياء؛ الوحدتان الأولى والثانية؛ صور كاملة للفوليوهات 1–42",
                    "creator": "ShadowBooks store PDF builder",
                    "producer": f"PyMuPDF {fitz.VersionBind}; original full JPEG streams preserved",
                    "keywords": "الكيمياء، العناصر الانتقالية، الكيمياء الحرارية، صور كاملة",
                }
            )
            output.set_toc(
                [
                    [1, "الوحدة الأولى — العناصر الانتقالية", unit_start_pages[1]],
                    [1, "الوحدة الثانية — الكيمياء الحرارية", unit_start_pages[2]],
                ]
            )

            target.parent.mkdir(parents=True, exist_ok=True)
            target.unlink(missing_ok=True)
            output.save(target, garbage=0, deflate=False, clean=False, no_new_id=True, reproducible=True)
        finally:
            output.close()

        canonicalized_names = canonicalize_resource_names(target, namespace="U12")
        check = fitz.open(target)
        try:
            if not check.is_pdf or check.is_repaired or check.needs_pass or check.page_count != 23:
                raise ValueError("Serialized full-photo PDF failed structural validation")
            for index, (page, expected_sha, expected_size) in enumerate(
                zip(check, expected_hashes, expected_sizes), start=1
            ):
                embedded_hashes = [
                    sha256(check.extract_image(image[0])["image"])
                    for image in check.get_page_images(index - 1, full=True)
                ]
                if embedded_hashes != [expected_sha]:
                    raise ValueError(
                        f"Original full JPEG stream mismatch on PDF page {index}: {embedded_hashes}"
                    )
                if page.rotation != 0:
                    raise ValueError(f"Unexpected page dictionary rotation on PDF page {index}")
                if (
                    abs(page.rect.width - expected_size[0]) > 0.01
                    or abs(page.rect.height - expected_size[1]) > 0.01
                ):
                    raise ValueError(f"Full-photo page geometry mismatch on PDF page {index}")
        finally:
            check.close()

        data = target.read_bytes()
        boundary_folios = sorted(
            {
                folio
                for item in source_audit
                for folio in item["full_photo_folios_visible"]
                if type(folio) is int and folio not in EXPECTED_FOLIOS
            }
        )
        print(
            json.dumps(
                {
                    "dest": dest,
                    "size": len(data),
                    "sha256": sha256(data),
                    "pdf_pages": 23,
                    "printed_folios_included_as_full_photos": EXPECTED_FOLIOS,
                    "folio_43_not_a_separate_source_page": True,
                    "adjacent_boundary_folios_visible_in_full_photo": boundary_folios,
                    "source_spread_images_verified": len(sources),
                    "embedded_original_jpeg_streams_verified": len(expected_hashes),
                    "no_source_cropping": True,
                    "source_raster_edits": False,
                    "canonicalized_resource_name_occurrences": canonicalized_names,
                    "source_photo_audit": source_audit,
                },
                ensure_ascii=False,
                indent=2,
            )
        )
    finally:
        cover["doc"].close()
        for record in sources.values():
            record["doc"].close()
    return 0


if __name__ == "__main__":
    sys.exit(main())
