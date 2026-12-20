#!/usr/bin/env python3
"""Render the approved chemistry-series cover as a store thumbnail.

The source cover is preserved in ``editorial/chemistry/selected-series`` and
verified against the intake record before use. The two currently published
series entries share the same cover image; their PDFs remain unchanged.
"""
from __future__ import annotations

import hashlib
import json
from pathlib import Path, PurePosixPath

ROOT = Path(__file__).resolve().parents[1]
INTAKE_PATH = ROOT / "store/reviews/selected-series/intake.json"

UNIT12_DEST = "books/study/summaries/09-الوحدتان_الأولى_والثانية.pdf"
UNIT3_DEST = "books/study/summaries/09-الوحدة_الثالثة.pdf"
SERIES_DESTINATIONS = frozenset({UNIT12_DEST, UNIT3_DEST})

# Match the reviewed units 1–2 PDF cover page and the store's normal thumbnail
# dimensions/quality. The source JPEG itself is never edited or recompressed.
SOURCE_SCALE = 0.24
COVER_PAGE_WIDTH = 504.0
THUMBNAIL_WIDTH = 360.0
JPEG_QUALITY = 72


def is_series_destination(dest: str) -> bool:
    """Whether ``dest`` is one of the currently published series documents."""
    return dest in SERIES_DESTINATIONS


def _load_cover_source() -> tuple[bytes, dict[str, object]]:
    intake = json.loads(INTAKE_PATH.read_text(encoding="utf-8"))
    if not isinstance(intake, dict) or intake.get("series_id") != "selected-series":
        raise ValueError("Selected-series intake record is missing or invalid")
    if intake.get("publishable") is not True:
        raise ValueError("Selected-series intake is not marked publishable")
    spec = intake.get("cover")
    if not isinstance(spec, dict):
        raise ValueError("The approved selected-series cover is not recorded")

    relative = spec.get("path")
    if not isinstance(relative, str):
        raise ValueError("The approved selected-series cover path is invalid")
    source_path = PurePosixPath(relative)
    if source_path.is_absolute() or ".." in source_path.parts or "\\" in relative:
        raise ValueError(f"Unsafe selected-series cover path: {relative!r}")
    path = ROOT.joinpath(*source_path.parts)
    if not path.is_file():
        raise ValueError(f"The approved selected-series cover is missing: {relative}")

    data = path.read_bytes()
    expected_size = spec.get("bytes")
    expected_sha256 = spec.get("sha256")
    if type(expected_size) is not int or len(data) != expected_size:
        raise ValueError("The approved selected-series cover byte size differs from intake.json")
    actual_sha256 = hashlib.sha256(data).hexdigest()
    if not isinstance(expected_sha256, str) or actual_sha256 != expected_sha256:
        raise ValueError("The approved selected-series cover SHA-256 differs from intake.json")
    if not data.startswith(b"\xff\xd8\xff"):
        raise ValueError("The approved selected-series cover is not a JPEG")
    return data, spec


def _load_renderer():
    try:
        import pymupdf as fitz
    except ImportError:  # Compatibility with runners exposing only the legacy module name.
        try:
            import fitz  # type: ignore[no-redef]
        except ImportError as error:
            raise RuntimeError("PyMuPDF is required to render the selected-series cover") from error
    return fitz


def render_thumbnail(output_path: Path) -> tuple[int, str]:
    """Render the approved source cover to a 360px-wide JPEG thumbnail.

    The geometry and renderer settings mirror the cover page in
    ``build_selected_series_pdf.py`` followed by ``build_store_catalog.make_cover``.
    This intentionally yields the same bytes as the already-published units
    1–2 thumbnail, while allowing the unit 3 preview to use that same cover.
    """
    fitz = _load_renderer()
    data, _spec = _load_cover_source()
    image = fitz.Pixmap(data)
    width, height = image.width, image.height
    if width <= 0 or height <= 0:
        raise ValueError("The approved selected-series cover has invalid dimensions")

    source_doc = fitz.open()
    output_doc = fitz.open()
    try:
        source_page = source_doc.new_page(
            width=width * SOURCE_SCALE,
            height=height * SOURCE_SCALE,
        )
        xref = source_page.insert_image(
            source_page.rect,
            stream=data,
            alpha=0,
            keep_proportion=False,
        )
        embedded = source_doc.extract_image(xref).get("image")
        if not isinstance(embedded, bytes) or hashlib.sha256(embedded).digest() != hashlib.sha256(data).digest():
            raise ValueError("The original JPEG bytes changed while preparing the series cover")

        cover_height = COVER_PAGE_WIDTH * height / width
        cover_page = output_doc.new_page(width=COVER_PAGE_WIDTH, height=cover_height)
        cover_page.show_pdf_page(cover_page.rect, source_doc, 0, keep_proportion=True)
        zoom = THUMBNAIL_WIDTH / max(cover_page.rect.width, 1.0)
        pixmap = cover_page.get_pixmap(matrix=fitz.Matrix(zoom, zoom))
        try:
            thumbnail = pixmap.tobytes("jpg", jpg_quality=JPEG_QUALITY)
        except TypeError:  # Older PyMuPDF releases use their default JPEG quality.
            thumbnail = pixmap.tobytes("jpg")
    finally:
        output_doc.close()
        source_doc.close()

    if not thumbnail.startswith(b"\xff\xd8\xff"):
        raise ValueError("PyMuPDF did not produce a JPEG selected-series thumbnail")
    output_path.parent.mkdir(parents=True, exist_ok=True)
    output_path.write_bytes(thumbnail)
    return len(thumbnail), hashlib.sha256(thumbnail).hexdigest()
