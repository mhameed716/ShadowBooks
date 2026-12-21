"""Shared helpers for preserving full selected-series source photographs in PDFs."""
from __future__ import annotations

import re
from pathlib import Path

try:
    import pymupdf as fitz
except ImportError:  # Compatibility with PyMuPDF installations exposing only fitz.
    import fitz  # type: ignore[no-redef]


def displayed_dimensions(width: int, height: int, display_rotation_ccw: int) -> tuple[int, int]:
    """Return the full photograph's display dimensions after its PDF rotation."""
    if type(display_rotation_ccw) is not int or display_rotation_ccw not in {0, 90, 180, 270}:
        raise ValueError(f"Invalid display rotation: {display_rotation_ccw!r}")
    if type(width) is not int or type(height) is not int or width <= 0 or height <= 0:
        raise ValueError(f"Invalid source dimensions: {width!r} x {height!r}")
    return (height, width) if display_rotation_ccw in {90, 270} else (width, height)


def add_full_source_page(output, record: dict, display_rotation_ccw: int, scale: float):
    """Place an entire unchanged source JPEG on a proportional PDF page.

    No clip rectangle is passed: the complete source page/image remains visible.
    Rotation and scaling are PDF placement transforms only; the embedded JPEG
    stream remains byte-identical to the manifest source.
    """
    if not isinstance(scale, (int, float)) or scale <= 0:
        raise ValueError(f"Invalid PDF source scale: {scale!r}")
    display_width, display_height = displayed_dimensions(
        record["width"], record["height"], display_rotation_ccw
    )
    page = output.new_page(width=display_width * scale, height=display_height * scale)
    page.show_pdf_page(
        page.rect,
        record["doc"],
        0,
        rotate=display_rotation_ccw,
        keep_proportion=True,
    )
    return page


def canonicalize_resource_names(path: Path, *, namespace: str) -> int:
    """Stabilize MuPDF's random XObject names, including compressed form streams.

    Fixed-length stable names make otherwise identical builds byte-for-byte
    reproducible. Xref entries are adjusted for name-length changes without
    touching JPEG image streams or rendered page pixels. MuPDF may Flate-compress
    Form XObject streams; those streams are decoded and rewritten through its PDF
    API so their resource references stay in sync with the canonical names.
    """
    import os
    import tempfile

    if not re.fullmatch(r"[A-Za-z0-9]+", namespace):
        raise ValueError(f"Invalid stable resource namespace: {namespace!r}")
    data = path.read_bytes()
    token_pattern = re.compile(rb"(fz(?:Img|Frm)-)([A-Za-z0-9]+-[A-Za-z0-9]+)(?=-[0-9]+)")
    first_seen: dict[bytes, int] = {}
    for match in token_pattern.finditer(data):
        first_seen.setdefault(match.group(2), match.start())

    # Names inside Flate-compressed Form/page streams are invisible in the raw
    # PDF byte scan. Collect those too before assigning the stable sequence.
    stream_only_tokens: list[bytes] = []
    stream_only_seen: set[bytes] = set()
    source = fitz.open(path)
    try:
        for xref in range(1, source.xref_length()):
            if not source.xref_is_stream(xref):
                continue
            object_bytes = source.xref_object(xref, compressed=False).encode("latin1")
            if b"/Subtype /Image" in object_bytes:
                continue
            stream = source.xref_stream(xref)
            if not stream:
                continue
            for match in token_pattern.finditer(stream):
                token = match.group(2)
                if token not in first_seen and token not in stream_only_seen:
                    stream_only_seen.add(token)
                    stream_only_tokens.append(token)
    finally:
        source.close()

    tokens = [*sorted(first_seen, key=first_seen.get), *stream_only_tokens]
    if not tokens:
        raise ValueError("Could not find MuPDF XObject names to canonicalize")

    matches: list[tuple[int, int, bytes]] = []
    stable_names: dict[bytes, bytes] = {}
    for index, token in enumerate(tokens):
        stable_names[token] = f"{namespace}-{index:014d}".encode("ascii")
    for match in token_pattern.finditer(data):
        replacement = match.group(1) + stable_names[match.group(2)]
        if replacement != match.group(0):
            matches.append((match.start(), match.end(), replacement))

    start_match = re.search(rb"startxref\s+(\d+)\s+%%EOF\s*$", data)
    if start_match is None:
        raise ValueError("Could not find the PDF startxref pointer")
    old_xref_start = int(start_match.group(1))
    if data[old_xref_start : old_xref_start + 4] != b"xref":
        raise ValueError("Expected a classic PDF xref table")

    events = [(start, len(replacement) - (end - start)) for start, end, replacement in matches]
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

    data = data[:xref_header_end] + b"".join(rewritten) + data[trailer_pos:]
    start_match = re.search(rb"startxref\s+(\d+)\s+%%EOF\s*$", data)
    if start_match is None:
        raise ValueError("Lost the PDF startxref pointer while rebuilding xref entries")
    data = (
        data[: start_match.start(1)]
        + str(new_xref_start).encode("ascii")
        + data[start_match.end(1) :]
    )
    path.write_bytes(data)

    # Replace references hidden inside compressed non-image streams. Keep JPEG
    # DCTDecode streams untouched and let MuPDF repair stream lengths/xrefs.
    document = fitz.open(path)
    stream_replacements = 0
    temp_path: Path | None = None
    try:
        for xref in range(1, document.xref_length()):
            if not document.xref_is_stream(xref):
                continue
            object_bytes = document.xref_object(xref, compressed=False).encode("latin1")
            if b"/Subtype /Image" in object_bytes:
                continue
            stream = document.xref_stream(xref)
            if not stream:
                continue

            def replace_stream_name(match: re.Match[bytes]) -> bytes:
                token = match.group(2)
                return match.group(1) + stable_names.get(token, token)

            rewritten_stream, count = token_pattern.subn(replace_stream_name, stream)
            if count:
                document.update_stream(xref, rewritten_stream, compress=True)
                stream_replacements += count

        if stream_replacements:
            with tempfile.NamedTemporaryFile(
                prefix=f".{path.name}.", suffix=".tmp", dir=path.parent, delete=False
            ) as temporary:
                temp_path = Path(temporary.name)
            document.save(
                temp_path,
                garbage=0,
                deflate=False,
                clean=False,
                no_new_id=True,
                reproducible=True,
            )
            document.close()
            os.replace(temp_path, path)
            temp_path = None
    finally:
        if document.is_closed is False:
            document.close()
        if temp_path is not None:
            temp_path.unlink(missing_ok=True)

    return len(matches) + stream_replacements
