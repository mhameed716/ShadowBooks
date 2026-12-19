#!/usr/bin/env python3
"""Build the confirmed chemistry summary PDF from unchanged source JPEGs.

The PDF is staged under app/build/store-content and published by the existing
store workflow. Every page is a PDF viewport over the original compressed JPEG
stream: no source pixels are rotated, resized, enhanced, or recompressed.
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
INTAKE_PATH = ROOT / "store/reviews/selected-series/intake.json"
STAGING = ROOT / "app/build/store-content"
SOURCE_SCALE = 0.24  # points per source pixel for temporary source-page geometry
PAGE_WIDTH, PAGE_HEIGHT = 504.0, 756.0  # custom 7 x 10.5 in portrait page, 2:3 ratio
EXPECTED_FOLIOS = list(range(1, 43))


def sha256(data: bytes) -> str:
    return hashlib.sha256(data).hexdigest()


def load_json(path: Path) -> dict:
    return json.loads(path.read_text(encoding="utf-8"))


def validate_destination(dest: str) -> Path:
    path = PurePosixPath(dest)
    if path.is_absolute() or ".." in path.parts or not dest.startswith("books/") or path.suffix.lower() != ".pdf":
        raise ValueError(f"Unsafe or invalid PDF destination: {dest!r}")
    return STAGING.joinpath(*path.parts)


def make_source_record(root_relative_path: str, expected_sha: str, expected_bytes: int, expected_pixels: list[int] | None = None) -> dict:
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
        raise ValueError(f"JPEG stream changed during PDF placement: {root_relative_path}")

    return {
        "path": path,
        "sha": actual_sha,
        "width": width,
        "height": height,
        "doc": source_doc,
    }


def viewport_for_side(record: dict, display_side: str):
    """Return a source-coordinate clip and verified base rotation.

    Portrait spread photographs have the earlier/right printed folio in the
    lower raw half and the later/left folio in the upper raw half. Landscape
    photographs split vertically. This mapping was visually checked against
    the printed numbers, including 1–5, 6–9, 14–15, and 42. Rotation and split
    are PDF placement operations only.
    """
    if display_side not in {"left", "right"}:
        raise ValueError(f"Unknown spread side: {display_side!r}")
    width, height = record["width"], record["height"]
    if height > width:
        raw = (
            fitz.Rect(0, height / 2, width, height)
            if display_side == "right"
            else fitz.Rect(0, 0, width, height / 2)
        )
        base_rotation = 90
    elif width > height:
        raw = (
            fitz.Rect(width / 2, 0, width, height)
            if display_side == "right"
            else fitz.Rect(0, 0, width / 2, height)
        )
        base_rotation = 0
    else:
        raise ValueError(f"Unexpected square spread: {record['path']}")
    return raw * SOURCE_SCALE, base_rotation


def canonicalize_resource_names(path: Path) -> int:
    """Replace MuPDF's per-process random XObject namespace with a fixed name.

    The replacements touch only PDF Name references (not image streams or page
    pixels), making otherwise identical builds byte-for-byte reproducible.
    """
    data = path.read_bytes()
    token_pattern = re.compile(rb"(fz(?:Img|Frm)-)([A-Za-z0-9]+-[A-Za-z0-9]+)(?=-[0-9]+)")
    first_seen: dict[bytes, int] = {}
    for match in token_pattern.finditer(data):
        first_seen.setdefault(match.group(2), match.start())
    tokens = sorted(first_seen, key=first_seen.get)
    if not tokens:
        raise ValueError("Could not find MuPDF XObject names to canonicalize")

    total = 0
    for index, token in enumerate(tokens):
        pattern = re.compile(rb"(fz(?:Img|Frm)-)" + re.escape(token) + rb"(?=-[0-9]+)")
        suffix = str(index).encode("ascii")
        if len(suffix) > len(token):
            raise ValueError("Too many random XObject namespaces to canonicalize")
        stable_token = b"S" * (len(token) - len(suffix)) + suffix
        data, count = pattern.subn(
            lambda match: match.group(1) + stable_token,
            data,
        )
        if count == 0:
            raise ValueError("Failed to canonicalize a MuPDF XObject namespace")
        total += count
    path.write_bytes(data)
    return total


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
    folio_pages: list[tuple[int, dict, dict]] = []
    periodic_tables: list[tuple[dict, dict]] = []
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
    if len(sources) != 22:
        raise ValueError(f"Expected 22 received spread images; found {len(sources)}")
    if len(periodic_tables) != 1:
        raise ValueError(f"Expected one unnumbered periodic table; found {len(periodic_tables)}")

    out = fitz.open()
    expected_hashes: list[str] = []
    cover_height = PAGE_WIDTH * cover["height"] / cover["width"]
    page = out.new_page(width=PAGE_WIDTH, height=cover_height)
    page.show_pdf_page(page.rect, cover["doc"], 0, keep_proportion=True)
    expected_hashes.append(cover["sha"])

    table_image, table_entry = periodic_tables[0]
    table_record = sources[table_image["path"]]
    table_clip, base_rotation = viewport_for_side(table_record, table_entry["display_side"])
    table_rotation = (base_rotation + int(table_entry.get("additional_rotation_ccw", 0))) % 360
    page = out.new_page(width=PAGE_HEIGHT, height=PAGE_WIDTH)
    page.show_pdf_page(
        page.rect,
        table_record["doc"],
        0,
        clip=table_clip,
        rotate=table_rotation,
        keep_proportion=True,
    )
    expected_hashes.append(table_record["sha"])

    for folio, image, entry in folio_pages:
        record = sources[image["path"]]
        clip, base_rotation = viewport_for_side(record, entry["display_side"])
        rotation = (base_rotation + int(entry.get("additional_rotation_ccw", 0))) % 360
        page = out.new_page(width=PAGE_WIDTH, height=PAGE_HEIGHT)
        page.show_pdf_page(
            page.rect,
            record["doc"],
            0,
            clip=clip,
            rotate=rotation,
            keep_proportion=True,
        )
        expected_hashes.append(record["sha"])

    if out.page_count != 44 or len(expected_hashes) != 44:
        raise ValueError(f"Expected 44 PDF pages; created {out.page_count}")
    out.set_metadata(
        {
            "title": str(combined.get("title", "السلسلة المختارة في الكيمياء")),
            "subject": "الكيمياء؛ الوحدتان الأولى والثانية؛ الفوليوهات 1–42",
            "creator": "ShadowBooks store PDF builder",
            "producer": f"PyMuPDF {fitz.VersionBind}; original JPEG streams preserved",
            "keywords": "الكيمياء، العناصر الانتقالية، الكيمياء الحرارية",
        }
    )
    out.set_toc(
        [
            [1, "الوحدة الأولى — العناصر الانتقالية", 3],
            [1, "الوحدة الثانية — الكيمياء الحرارية", 17],
        ]
    )

    target.parent.mkdir(parents=True, exist_ok=True)
    target.unlink(missing_ok=True)
    out.save(target, garbage=0, deflate=False, clean=False, no_new_id=True, reproducible=True)
    out.close()
    canonicalized_names = canonicalize_resource_names(target)

    check = fitz.open(target)
    if not check.is_pdf or check.is_repaired or check.needs_pass or check.page_count != 44:
        raise ValueError("Serialized PDF failed structural validation")
    for index, (page, expected_sha) in enumerate(zip(check, expected_hashes), start=1):
        embedded_hashes = [
            sha256(check.extract_image(image[0])["image"])
            for image in check.get_page_images(index - 1, full=True)
        ]
        if embedded_hashes != [expected_sha]:
            raise ValueError(f"Original JPEG stream mismatch on PDF page {index}: {embedded_hashes}")
        if page.rotation != 0:
            raise ValueError(f"Unexpected page dictionary rotation on PDF page {index}")
    check.close()

    data = target.read_bytes()
    print(
        json.dumps(
            {
                "dest": dest,
                "size": len(data),
                "sha256": sha256(data),
                "pdf_pages": 44,
                "printed_folios": [1, 2, 3, 4, 5, *range(6, 43)],
                "printed_folio_43_excluded": True,
                "original_images_verified": len(sources) + 1,
                "embedded_jpeg_page_views_verified": len(expected_hashes),
                "source_raster_edits": False,
                "canonicalized_resource_name_occurrences": canonicalized_names,
            },
            ensure_ascii=False,
            indent=2,
        )
    )
    return 0


if __name__ == "__main__":
    sys.exit(main())
