#!/usr/bin/env python3
"""Build the ShadowBooks store catalog from staged content files.

The store is a fixed GitHub Release (tag ``store``). Its ``catalog.json`` is the
single source of truth the app reads: every entry names a content file by its
destination path inside the app (``books/...``), its exact size, its SHA-256 and
a revision. The app files each download under exactly that destination, so the
placement of every file is decided here on GitHub, never guessed by the app.

Inputs (all paths relative to the repository root):
  * ``app/build/store-content/`` — staged PDFs mirroring asset paths
    (``books/<textbook>.pdf``, ``books/study/...``) and reviewed automatic-exam
    JSON packs under ``exams/<two-digit-subject>/<slug>.json``.
  * ``store/sources.json`` — link-based intake: entries declare a URL and the
    destination the file belongs to; PDFs and approved model packs are verified.
  * ``store/manual-entries.json`` — files uploaded to the store release by hand
    (e.g. attached in a work session); their placement and, for model packs,
    display metadata are declared here and verified against the release.

Output: ``app/build/store-content/catalog.json`` plus a human-readable report.
Revisions are preserved across runs: an entry whose SHA-256 is unchanged keeps
its revision (fetched from the currently published catalog); a changed file
bumps it, which is how installed apps learn an update exists.
"""
from __future__ import annotations

import base64
import binascii
import hashlib
import json
import re
import subprocess
import sys
import urllib.request
from datetime import datetime, timezone
from pathlib import Path

import selected_series_cover

ROOT = Path(__file__).resolve().parents[1]
STAGING = ROOT / "app" / "build" / "store-content"
SOURCES_PATH = ROOT / "store" / "sources.json"
MANUAL_PATH = ROOT / "store" / "manual-entries.json"
QUIZ_SECTIONS_PATH = ROOT / "store" / "quiz_sections.json"
CATALOG_URL = (
    "https://github.com/mhameed716/ShadowBooks/releases/download/store/catalog.json"
)
EXAM_MODEL_PACK_KIND = "shadowbooks_exam_models"
EXAM_MODEL_PACK_SCHEMA_VERSION = 1
EXAM_MODEL_DELIVERY_STATUS = "store_asset"
MAX_EXAM_MODEL_PACK_BYTES = 10 * 1024 * 1024
MAX_ALARM_SOUND_BYTES = 25 * 1024 * 1024
# One narrated book, two hours of speech at 32 kbit/s: the whole book in a
# single downloadable file, so the reader can start anywhere quickly.
MAX_QURAN_AUDIO_BYTES = 96 * 1024 * 1024
ALARM_SOUND_EXTENSIONS = {".mp3", ".m4a", ".ogg", ".wav"}
MAX_QUESTION_IMAGE_BYTES = 2 * 1024 * 1024
MAX_QUESTION_IMAGE_BASE64_CHARS = ((MAX_QUESTION_IMAGE_BYTES + 2) // 3) * 4
EXAM_MODEL_DEST = re.compile(r"^exams/(\d{2})/([A-Za-z0-9][A-Za-z0-9._-]*\.json)$")
# The narrated edition of a book ships as one long audio file. It lives under
# audio/narration/ (not audio/alarms/, which the alarm picker reads) and is the
# biggest thing the store ever publishes: a two-hour book at 32 kbit/s mono.
QURAN_AUDIO_DEST = re.compile(r"^audio/narration/([A-Za-z0-9][A-Za-z0-9._-]*\.mp3)$")


def sha256_file(path: Path) -> str:
    digest = hashlib.sha256()
    with path.open("rb") as stream:
        for chunk in iter(lambda: stream.read(1024 * 1024), b""):
            digest.update(chunk)
    return digest.hexdigest()


def asset_name(dest: str) -> str:
    """Release asset name for a destination.

    GitHub rewrites uploaded asset names, replacing every run of characters
    outside [A-Za-z0-9._-] with dots — which destroyed every Arabic file name
    on the store release (the app asked for the Arabic name, the release held
    a dotted one, and downloads died with HTTP 404). Asset names are therefore
    pure ASCII derived from the destination itself: stable across runs (so
    unchanged files are still skipped) and identical for publisher and app,
    which reads the name from this catalog and never guesses. The destination
    extension is kept, so old PDF asset names remain byte-for-byte unchanged.
    """
    suffix = Path(dest).suffix.lower()
    if suffix not in {".pdf", ".json"} | ALARM_SOUND_EXTENSIONS:
        raise ValueError(f"Unsupported store content extension: {dest}")
    return "f-" + hashlib.sha256(dest.encode("utf-8")).hexdigest() + suffix


def cover_name(dest: str) -> str:
    """Release asset name for a destination's cover thumbnail."""
    return "c-" + hashlib.sha256(dest.encode("utf-8")).hexdigest() + ".jpg"


_COVER_RENDERER = None


def make_cover(pdf: Path, out: Path) -> tuple[int, str] | None:
    """Render page 1 of a PDF as a small JPEG; return (size, sha256).

    Optional polish: without PyMuPDF the store simply has no cover for the
    file (the app falls back to rendering downloaded files locally).
    """
    global _COVER_RENDERER
    if _COVER_RENDERER is None:
        try:
            import fitz  # PyMuPDF

            _COVER_RENDERER = fitz
        except Exception:
            _COVER_RENDERER = False
            print("PyMuPDF unavailable; covers skipped.")
    if not _COVER_RENDERER:
        return None
    try:
        fitz = _COVER_RENDERER
        doc = fitz.open(pdf)
        try:
            if doc.page_count < 1:
                return None
            page = doc[0]
            zoom = 360.0 / max(page.rect.width, 1.0)
            pixmap = page.get_pixmap(matrix=fitz.Matrix(zoom, zoom))
            try:
                data = pixmap.tobytes("jpg", jpg_quality=72)
            except TypeError:
                data = pixmap.tobytes("jpg")
        finally:
            doc.close()
        out.parent.mkdir(parents=True, exist_ok=True)
        out.write_bytes(data)
        return len(data), hashlib.sha256(data).hexdigest()
    except Exception as error:
        print(f"Cover failed for {pdf.name}: {error}")
        return None


def make_store_cover(dest: str, pdf: Path, out: Path) -> tuple[int, str] | None:
    """Render the store cover, honoring the approved selected-series artwork."""
    if selected_series_cover.is_series_destination(dest):
        # A missing renderer or changed source image is a hard error for these
        # reviewed entries; silently falling back to a spread page would undo
        # the explicit series-cover choice.
        return selected_series_cover.render_thumbnail(out)
    return make_cover(pdf, out)


def is_pdf(path: Path) -> bool:
    if not path.is_file() or path.stat().st_size <= 1024:
        return False
    with path.open("rb") as stream:
        return stream.read(5) == b"%PDF-"


def exam_model_destination_subject(dest: str) -> int | None:
    if dest.startswith("/") or "\\" in dest or ".." in dest:
        return None
    match = EXAM_MODEL_DEST.fullmatch(dest)
    if not match:
        return None
    number = int(match.group(1))
    return number if 1 <= number <= 13 else None


def is_pdf_destination(dest: str) -> bool:
    if not dest.startswith("books/") or not dest.endswith(".pdf"):
        return False
    return not dest.startswith("/") and "\\" not in dest and ".." not in dest and all(
        segment not in ("", ".", "..") for segment in dest.split("/")
    )


def is_alarm_sound_destination(dest: str) -> bool:
    if not dest.startswith("audio/alarms/"):
        return False
    if dest.startswith("/") or "\\" in dest or ".." in dest:
        return False
    segments = dest.split("/")
    if len(segments) != 3:
        return False
    filename = segments[2]
    if not filename or filename.startswith(".") or filename in (".", ".."):
        return False
    return Path(filename).suffix.lower() in ALARM_SOUND_EXTENSIONS


def default_alarm_sound_title(dest: str) -> str:
    stem = Path(dest).stem.replace("_", " ").replace("-", " ").strip()
    return re.sub(r"\s+", " ", stem) or Path(dest).name


def is_valid_alarm_sound(path: Path, dest: str) -> bool:
    if not is_alarm_sound_destination(dest) or not path.is_file():
        return False
    size = path.stat().st_size
    if size <= 12 or size > MAX_ALARM_SOUND_BYTES:
        return False
    with path.open("rb") as stream:
        header = stream.read(16)
    suffix = Path(dest).suffix.lower()
    if suffix == ".mp3":
        return header.startswith(b"ID3") or (len(header) >= 2 and header[0] == 0xFF and (header[1] & 0xE0) == 0xE0)
    if suffix == ".ogg":
        return header.startswith(b"OggS")
    if suffix == ".wav":
        return len(header) >= 12 and header[:4] == b"RIFF" and header[8:12] == b"WAVE"
    if suffix == ".m4a":
        return len(header) >= 8 and header[4:8] == b"ftyp"
    return False


def is_quran_audio_destination(dest: str) -> bool:
    """``audio/narration/<name>.mp3``: one narrated book, published as one file."""
    return bool(QURAN_AUDIO_DEST.fullmatch(dest))


def is_valid_quran_audio(path: Path, dest: str) -> bool:
    if not is_quran_audio_destination(dest) or not path.is_file():
        return False
    size = path.stat().st_size
    if size <= 1024 or size > MAX_QURAN_AUDIO_BYTES:
        return False
    with path.open("rb") as stream:
        header = stream.read(16)
    return header.startswith(b"ID3") or (len(header) >= 2 and header[0] == 0xFF and (header[1] & 0xE0) == 0xE0)


def quran_audio_metadata(dest: str, explicit_title: object = None) -> dict[str, object]:
    """Metadata that files the narration under its book in the app's library."""
    stem = Path(dest).stem
    title = (
        explicit_title.strip()
        if isinstance(explicit_title, str) and explicit_title.strip()
        else stem.replace("_", " ").replace("-", " ").strip()
    )
    book_file = stem.replace("-narration", "") + ".pdf"
    return {
        "contentType": "quran_audio",
        "audioTitle": title,
        "audioBook": "books/" + book_file,
        "audioDurationMs": 0,
    }


def _apply_quran_audio_overrides(entry: dict[str, object], declared: dict[str, object]) -> None:
    """Let sources.json/manual-entries.json name the book and the exact length."""
    book = declared.get("audioBook")
    if isinstance(book, str) and is_pdf_destination(book.strip()):
        entry["audioBook"] = book.strip()
    elif "audioBook" in declared and isinstance(book, str) and not book.strip():
        # An explicit empty book is the truth for a recording that reads no
        # pages (the reviewer's collections): do not let the file name invent one.
        entry["audioBook"] = ""
    title = declared.get("audioTitle") or declared.get("title")
    if isinstance(title, str) and title.strip():
        entry["audioTitle"] = title.strip()
    duration = declared.get("audioDurationMs")
    if type(duration) is int and duration > 0:
        entry["audioDurationMs"] = duration


def alarm_sound_metadata(dest: str, explicit_title: object = None) -> dict[str, object]:
    title = (
        explicit_title.strip()
        if isinstance(explicit_title, str) and explicit_title.strip()
        else default_alarm_sound_title(dest)
    )
    return {
        "contentType": "alarm_sound",
        "soundTitle": title,
    }


def _required_text(value: object, field: str) -> str:
    if not isinstance(value, str) or not value.strip():
        raise ValueError(f"{field} must be a non-empty string")
    return value.strip()


def _validate_question_image(question: dict[str, object], model_id: str, number: int) -> None:
    mime_type = question.get("image_mime_type")
    encoded = question.get("image_data_base64")
    if mime_type is None and encoded is None:
        return
    if (
        not isinstance(mime_type, str)
        or mime_type not in {"image/png", "image/jpeg"}
        or not isinstance(encoded, str)
        or not encoded
    ):
        raise ValueError(f"Invalid inline image metadata in {model_id}, question {number}")
    if len(encoded) > MAX_QUESTION_IMAGE_BASE64_CHARS:
        raise ValueError(f"Inline image is too large in {model_id}, question {number}")
    try:
        image_bytes = base64.b64decode(encoded, validate=True)
    except (binascii.Error, ValueError) as error:
        raise ValueError(f"Invalid Base64 image in {model_id}, question {number}") from error
    if not image_bytes or len(image_bytes) > MAX_QUESTION_IMAGE_BYTES:
        raise ValueError(f"Inline image is too large or empty in {model_id}, question {number}")
    signature_is_valid = (
        mime_type == "image/png" and image_bytes.startswith(b"\x89PNG\r\n\x1a\n")
    ) or (
        mime_type == "image/jpeg" and image_bytes.startswith(b"\xff\xd8\xff")
    )
    if not signature_is_valid:
        raise ValueError(f"Inline image MIME type does not match its data in {model_id}, question {number}")


def _validate_exam_question(question: object, model_id: str) -> None:
    if not isinstance(question, dict):
        raise ValueError(f"Invalid question in {model_id}")
    if question.get("review_status") != "approved_for_app":
        raise ValueError(f"Question {question.get('number')} in {model_id} is not approved")
    _required_text(question.get("id"), f"Question ID in {model_id}")
    _required_text(question.get("text"), f"Question text in {model_id}")
    number = question.get("number")
    if type(number) is not int or number <= 0:
        raise ValueError(f"Invalid question number in {model_id}")
    for field in ("points", "book_page_for_explanation"):
        value = question.get(field)
        if value is not None and type(value) is not int:
            raise ValueError(f"Invalid {field} in {model_id}, question {number}")
    explanation = question.get("explanation")
    if explanation is not None and not isinstance(explanation, str):
        raise ValueError(f"Invalid explanation in {model_id}, question {number}")
    _validate_question_image(question, model_id, number)

    question_type = question.get("type")
    options = question.get("options", [])
    if not isinstance(options, list):
        raise ValueError(f"Invalid options in {model_id}, question {number}")
    option_texts: list[str] = []
    for option in options:
        if not isinstance(option, dict):
            raise ValueError(f"Invalid option in {model_id}, question {number}")
        option_texts.append(_required_text(option.get("text"), f"Option text in {model_id}, question {number}"))
    correct = question.get("correct_option_number")
    if question_type == "true_false":
        valid = len(option_texts) == 2 and type(correct) is int and 1 <= correct <= len(option_texts)
    elif question_type == "multiple_choice":
        valid = len(option_texts) >= 2 and type(correct) is int and 1 <= correct <= len(option_texts)
    elif question_type == "written_response":
        # Written questions deliberately have no answer key, including free text.
        valid = not option_texts and correct is None and question.get("correct_answer_text") is None
        model_answer = question.get("model_answer_text")
        if model_answer is not None and (not isinstance(model_answer, str) or not model_answer.strip()):
            raise ValueError(f"Invalid model answer in {model_id}, question {number}")
    else:
        valid = False
    if "essay_requirements" in question:
        rubric = question["essay_requirements"]
        if (
            question_type != "written_response" or not isinstance(rubric, dict)
            or type(rubric.get("min_lines")) is not int
            or not 1 <= rubric["min_lines"] <= 100
            or rubric.get("review_mode") != "formal_requirements_only"
            or not isinstance(rubric.get("topics"), list) or len(rubric["topics"]) != 2
            or not all(isinstance(t, str) and t.strip() for t in rubric["topics"])
            or question.get("model_answer_text") is not None
        ):
            raise ValueError(f"Invalid essay requirements in {model_id}, question {number}")
    if not valid:
        raise ValueError(f"Invalid answer-key structure in {model_id}, question {number}")


def parse_exam_model_pack(path: Path, dest: str) -> dict[str, object]:
    """Validate a reviewed JSON pack and return its safe store-card metadata."""
    subject_number = exam_model_destination_subject(dest)
    if subject_number is None:
        raise ValueError(f"Invalid automatic-exam destination: {dest}")
    if path.stat().st_size > MAX_EXAM_MODEL_PACK_BYTES:
        raise ValueError(f"Automatic-exam pack is larger than {MAX_EXAM_MODEL_PACK_BYTES} bytes")
    data = json.loads(path.read_text(encoding="utf-8"))
    if not isinstance(data, dict):
        raise ValueError("Automatic-exam pack root must be an object")
    if data.get("kind") != EXAM_MODEL_PACK_KIND:
        raise ValueError("Unsupported automatic-exam pack kind")
    if type(data.get("schema_version")) is not int or data.get("schema_version") != EXAM_MODEL_PACK_SCHEMA_VERSION:
        raise ValueError("Unsupported automatic-exam pack schema")
    if type(data.get("subject_number")) is not int or data.get("subject_number") != subject_number:
        raise ValueError("Pack subject_number does not match its exams/<subject>/ destination")
    pack_title = _required_text(data.get("title"), "Pack title")
    models = data.get("models")
    if not isinstance(models, list):
        raise ValueError("Automatic-exam pack models must be a list")

    approved_titles: list[str] = []
    approved_ids: set[str] = set()
    for model in models:
        if not isinstance(model, dict):
            raise ValueError("Invalid model in automatic-exam pack")
        if model.get("review_status") != "approved_for_app":
            continue
        if model.get("app_delivery_status") != EXAM_MODEL_DELIVERY_STATUS:
            raise ValueError(f"Approved model {model.get('id')} is not marked for store delivery")
        model_id = _required_text(model.get("id"), "Model ID")
        model_title = _required_text(model.get("title"), f"Model title for {model_id}")
        if model_id in approved_ids:
            raise ValueError(f"Duplicate model ID: {model_id}")
        approved_ids.add(model_id)
        questions = model.get("questions")
        if not isinstance(questions, list) or not questions:
            raise ValueError(f"Approved model {model_id} must contain questions")
        question_ids: set[str] = set()
        question_numbers: set[int] = set()
        for question in questions:
            _validate_exam_question(question, model_id)
            assert isinstance(question, dict)
            question_id = str(question["id"]).strip()
            question_number = int(question["number"])
            if question_id in question_ids or question_number in question_numbers:
                raise ValueError(f"Duplicate question ID or number in {model_id}")
            question_ids.add(question_id)
            question_numbers.add(question_number)
        duration = model.get("duration_seconds")
        if duration is not None and (type(duration) is not int or duration <= 0):
            raise ValueError(f"Invalid duration_seconds for {model_id}")
        approved_titles.append(model_title)

    if not approved_titles:
        raise ValueError("Automatic-exam pack contains no approved store models")
    metadata: dict[str, object] = {
        "contentType": "exam_models",
        "subjectNumber": subject_number,
        "packTitle": pack_title,
        "modelTitles": approved_titles,
    }
    raw_section = data.get("section")
    raw_section_label = data.get("section_label")
    if (not isinstance(raw_section, str) or not raw_section.strip()) and len(models) == 1 and isinstance(models[0], dict):
        raw_section = models[0].get("section")
        raw_section_label = raw_section_label or models[0].get("section_label")
    if isinstance(raw_section, str) and raw_section.strip():
        metadata["section"] = raw_section.strip()
    if isinstance(raw_section_label, str) and raw_section_label.strip():
        metadata["sectionLabel"] = raw_section_label.strip()
    return metadata


def manual_exam_pack_metadata(entry: dict[str, object], dest: str) -> dict[str, object]:
    subject_number = exam_model_destination_subject(dest)
    assert subject_number is not None
    declared_subject = entry.get("subjectNumber")
    if type(declared_subject) is not int or declared_subject != subject_number:
        raise ValueError("Manual model-pack subjectNumber does not match its destination")
    pack_title = _required_text(entry.get("packTitle"), "Manual packTitle")
    titles = entry.get("modelTitles")
    if not isinstance(titles, list) or not titles:
        raise ValueError("Manual modelTitles must be a non-empty list")
    model_titles = [_required_text(title, "Manual model title") for title in titles]
    metadata: dict[str, object] = {
        "contentType": "exam_models",
        "subjectNumber": subject_number,
        "packTitle": pack_title,
        "modelTitles": model_titles,
    }
    raw_section = entry.get("section")
    raw_label = entry.get("sectionLabel") or entry.get("section_label")
    if isinstance(raw_section, str) and raw_section.strip():
        metadata["section"] = raw_section.strip()
    if isinstance(raw_label, str) and raw_label.strip():
        metadata["sectionLabel"] = raw_label.strip()
    return metadata


def load_quiz_sections(path: Path = QUIZ_SECTIONS_PATH) -> dict[str, list[object]]:
    """Read optional per-subject custom navigation strips (`store/quiz_sections.json`)."""
    if not path.is_file():
        return {}
    raw = json.loads(path.read_text(encoding="utf-8"))
    if not isinstance(raw, dict):
        raise ValueError("quiz_sections.json must be a JSON object mapping subject numbers to tab arrays")
    cleaned: dict[str, list[object]] = {}
    for key, items in raw.items():
        key_str = str(key).strip()
        if key_str != "default":
            if not key_str.isdigit() or not (1 <= int(key_str) <= 13):
                raise ValueError(f"Invalid subject key in quiz_sections.json: {key!r}")
            key_str = str(int(key_str))
        if not isinstance(items, list) or not items:
            raise ValueError(f"Section list for subject {key_str} must be a non-empty array")
        out_items: list[object] = []
        for item in items:
            if isinstance(item, str) and item.strip():
                out_items.append(item.strip())
            elif isinstance(item, dict):
                label = item.get("label") or item.get("title")
                if not isinstance(label, str) or not label.strip():
                    raise ValueError(f"Section object in subject {key_str} is missing a label")
                entry_obj: dict[str, object] = {"label": label.strip()}
                if isinstance(item.get("id"), str) and item["id"].strip():
                    entry_obj["id"] = item["id"].strip()
                if isinstance(item.get("milestone"), bool):
                    entry_obj["milestone"] = item["milestone"]
                out_items.append(entry_obj)
            else:
                raise ValueError(f"Invalid section entry in subject {key_str}: {item!r}")
        cleaned[key_str] = out_items
    return cleaned


def is_store_content(dest: str) -> bool:
    return (
        is_pdf_destination(dest)
        or exam_model_destination_subject(dest) is not None
        or is_alarm_sound_destination(dest)
        or is_quran_audio_destination(dest)
    )


def is_valid_store_content(path: Path, dest: str) -> bool:
    if is_pdf_destination(dest):
        return is_pdf(path)
    if is_alarm_sound_destination(dest):
        return is_valid_alarm_sound(path, dest)
    if is_quran_audio_destination(dest):
        return is_valid_quran_audio(path, dest)
    try:
        parse_exam_model_pack(path, dest)
        return True
    except (OSError, UnicodeDecodeError, json.JSONDecodeError, ValueError, TypeError):
        return False


def load_json(path: Path, default):
    try:
        return json.loads(path.read_text(encoding="utf-8"))
    except (OSError, json.JSONDecodeError):
        return default


def fetch_previous_revisions() -> dict[str, dict[str, object]]:
    """Map dest -> {sha256, rev, added} from the published catalog, if any."""
    try:
        request = urllib.request.Request(
            CATALOG_URL, headers={"User-Agent": "ShadowBooks-Store-Publish"}
        )
        with urllib.request.urlopen(request, timeout=60) as response:
            catalog = json.loads(response.read().decode("utf-8"))
        return {
            str(entry["dest"]): {
                "sha256": str(entry.get("sha256", "")),
                "rev": int(entry.get("rev", 1)),
                "added": str(entry.get("added", "")),
            }
            for entry in catalog.get("entries", [])
        }
    except Exception as error:  # First publish or offline: everything is rev 1.
        print(f"No previous catalog ({error}); starting revisions at 1.")
        return {}


def download_sources() -> list[str]:
    """Download every sources.json link into staging; return failure messages."""
    failures: list[str] = []
    sources = load_json(SOURCES_PATH, {"entries": []}).get("entries", [])
    for entry in sources:
        if not isinstance(entry, dict):
            failures.append(f"Invalid source entry skipped: {entry!r}")
            continue
        dest = str(entry.get("dest", "")).strip()
        url = str(entry.get("url", "")).strip()
        if not is_store_content(dest) or not url:
            failures.append(f"Invalid source entry skipped: {entry!r}")
            continue
        target = STAGING / dest
        target.parent.mkdir(parents=True, exist_ok=True)
        if is_valid_store_content(target, dest):
            print(f"Source already staged: {dest}")
            continue
        temporary = target.with_suffix(".part")
        print(f"Downloading source {dest} ...")
        result = subprocess.run(
            [
                "curl", "--fail", "--location", "--retry", "3",
                "--retry-all-errors", "--retry-delay", "2",
                "--connect-timeout", "30", "--max-time", "1200",
                url, "--output", str(temporary),
            ],
            check=False,
        )
        if result.returncode != 0 or not is_valid_store_content(temporary, dest):
            failures.append(f"Source download failed validation: {dest} ({url})")
            temporary.unlink(missing_ok=True)
            continue
        temporary.rename(target)
    return failures


def main() -> int:
    STAGING.mkdir(parents=True, exist_ok=True)
    failures = download_sources()

    pdfs = sorted(
        path for path in STAGING.rglob("*.pdf") if path.is_file()
    )
    previous = fetch_previous_revisions()
    entries: list[dict[str, object]] = []
    seen: set[str] = set()
    for pdf in pdfs:
        dest = pdf.relative_to(STAGING).as_posix()
        if not is_pdf(pdf):
            failures.append(f"Staged file is not a valid PDF: {dest}")
            continue
        size = pdf.stat().st_size
        digest = sha256_file(pdf)
        old = previous.get(dest)
        rev = int(old["rev"]) if old and old["sha256"] == digest else (
            int(old["rev"]) + 1 if old else 1
        )
        # "added" stamps a destination the first time it ever enters the
        # catalog (the app shows a red New badge for 14 days from it). Later
        # revisions of the same file keep the original stamp.
        added = (
            str(old.get("added", ""))
            if old
            else datetime.now(timezone.utc).date().isoformat()
        )
        entry: dict[str, object] = {
            "dest": dest,
            "size": size,
            "sha256": digest,
            "rev": rev,
            "asset": asset_name(dest),
        }
        if added:
            entry["added"] = added
        cover = make_store_cover(dest, pdf, STAGING / "covers" / cover_name(dest))
        if cover is not None:
            entry["cover"] = cover_name(dest)
            entry["coverSize"] = cover[0]
            entry["coverSha256"] = cover[1]
        entries.append(entry)
        seen.add(dest)

    # Reviewed JSON model packs are versioned like PDFs, but carry their
    # subject and model titles so the app can list them before downloading.
    exam_packs = sorted(
        path for path in STAGING.glob("exams/**/*.json") if path.is_file()
    )
    for pack in exam_packs:
        dest = pack.relative_to(STAGING).as_posix()
        try:
            metadata = parse_exam_model_pack(pack, dest)
        except (OSError, UnicodeDecodeError, json.JSONDecodeError, ValueError, TypeError) as error:
            failures.append(f"Invalid automatic-exam pack {dest}: {error}")
            continue
        size = pack.stat().st_size
        digest = sha256_file(pack)
        old = previous.get(dest)
        rev = int(old["rev"]) if old and old["sha256"] == digest else (
            int(old["rev"]) + 1 if old else 1
        )
        added = (
            str(old.get("added", ""))
            if old
            else datetime.now(timezone.utc).date().isoformat()
        )
        entry = {
            "dest": dest,
            "size": size,
            "sha256": digest,
            "rev": rev,
            "asset": asset_name(dest),
            **metadata,
        }
        if added:
            entry["added"] = added
        entries.append(entry)
        seen.add(dest)

    # Downloadable alarm sounds appear automatically inside the app's alarm
    # sound picker with a download button whenever added under audio/alarms/.
    source_titles = {
        str(item.get("dest", "")).strip(): item.get("title") or item.get("soundTitle")
        for item in load_json(SOURCES_PATH, {"entries": []}).get("entries", [])
        if isinstance(item, dict)
    }
    alarm_sounds = sorted(
        path for path in STAGING.glob("audio/alarms/*") if path.is_file()
    )
    for sound in alarm_sounds:
        dest = sound.relative_to(STAGING).as_posix()
        if not is_valid_alarm_sound(sound, dest):
            failures.append(f"Invalid alarm sound {dest}")
            continue
        size = sound.stat().st_size
        digest = sha256_file(sound)
        old = previous.get(dest)
        rev = int(old["rev"]) if old and old["sha256"] == digest else (
            int(old["rev"]) + 1 if old else 1
        )
        added = (
            str(old.get("added", ""))
            if old
            else datetime.now(timezone.utc).date().isoformat()
        )
        entry = {
            "dest": dest,
            "size": size,
            "sha256": digest,
            "rev": rev,
            "asset": asset_name(dest),
            **alarm_sound_metadata(dest, source_titles.get(dest)),
        }
        if added:
            entry["added"] = added
        entries.append(entry)
        seen.add(dest)

    # The narrated Quran book: one long MP3 for the whole book, built by
    # scripts/build_quran_narration.py. Staged under audio/narration/ when present;
    # otherwise its manifest declaration (store/manual-entries.json) is verified
    # against the release by publish_store.sh.
    source_metadata = {
        str(item.get("dest", "")).strip(): item
        for item in load_json(SOURCES_PATH, {"entries": []}).get("entries", [])
        if isinstance(item, dict)
    }
    manual_metadata = {
        str(item.get("dest", "")).strip(): item
        for item in load_json(MANUAL_PATH, {"entries": []}).get("entries", [])
        if isinstance(item, dict)
    }
    quran_audio_files = sorted(
        path for path in STAGING.glob("audio/narration/*") if path.is_file()
    )
    for audio in quran_audio_files:
        dest = audio.relative_to(STAGING).as_posix()
        if not is_valid_quran_audio(audio, dest):
            failures.append(f"Invalid narration audio {dest}")
            continue
        size = audio.stat().st_size
        digest = sha256_file(audio)
        old = previous.get(dest)
        rev = int(old["rev"]) if old and old["sha256"] == digest else (
            int(old["rev"]) + 1 if old else 1
        )
        added = (
            str(old.get("added", ""))
            if old
            else datetime.now(timezone.utc).date().isoformat()
        )
        declared = manual_metadata.get(dest) or source_metadata.get(dest) or {}
        entry = {
            "dest": dest,
            "size": size,
            "sha256": digest,
            "rev": rev,
            "asset": asset_name(dest),
            **quran_audio_metadata(dest, declared.get("audioTitle")),
        }
        _apply_quran_audio_overrides(entry, declared)
        if added:
            entry["added"] = added
        entries.append(entry)
        seen.add(dest)

    # Manually uploaded files are not staged locally; their declared placement
    # joins the catalog verbatim (publish_store.sh verifies them on the release).
    manual = load_json(MANUAL_PATH, {"entries": []}).get("entries", [])
    for entry in manual:
        if not isinstance(entry, dict):
            failures.append(f"Invalid manual entry skipped: {entry!r}")
            continue
        dest = str(entry.get("dest", "")).strip()
        size = entry.get("size")
        digest = str(entry.get("sha256", "")).strip().lower()
        # Already catalogued from its staged file (the narration is staged
        # whenever this run carries it): the file on disk wins, it is what was
        # hashed, and the declaration is only a fallback for absent bytes.
        if dest in seen:
            continue
        # A narration declared here is uploaded by hand (see publish_store.sh);
        # keep its declared metadata instead of letting a bare entry fall back
        # to a title and a book guessed from the file name.
        if is_quran_audio_destination(dest) and (
            not is_valid_quran_audio(Path(dest), dest)
        ):
            declared = dict(entry)
            size = entry.get("size")
            digest = str(entry.get("sha256", "")).strip().lower()
            if (
                type(size) is int
                and size > 0
                and len(digest) == 64
                and all(character in "0123456789abcdef" for character in digest)
            ):
                metadata = dict(quran_audio_metadata(dest, declared.get("audioTitle")))
                _apply_quran_audio_overrides(metadata, declared)
                added = str(declared.get("added", "")) or datetime.now(timezone.utc).date().isoformat()
                record = {
                    "dest": dest,
                    "size": size,
                    "sha256": digest,
                    "rev": int(declared.get("rev", 1)),
                    "asset": asset_name(dest),
                    **metadata,
                    "added": added,
                }
                entries.append(record)
                seen.add(dest)
                continue
        if (
            not is_store_content(dest)
            or type(size) is not int
            or size <= 0
            or len(digest) != 64
            or any(character not in "0123456789abcdef" for character in digest)
        ):
            failures.append(f"Invalid manual entry skipped: {entry!r}")
            continue
        metadata: dict[str, object] = {}
        if exam_model_destination_subject(dest) is not None:
            try:
                metadata = manual_exam_pack_metadata(entry, dest)
                if size > MAX_EXAM_MODEL_PACK_BYTES:
                    raise ValueError("Manual model pack exceeds the size limit")
            except ValueError as error:
                failures.append(f"Invalid manual model entry {dest}: {error}")
                continue
        elif is_alarm_sound_destination(dest):
            if size > MAX_ALARM_SOUND_BYTES:
                failures.append(f"Invalid manual alarm sound {dest}: exceeds size limit")
                continue
            metadata = alarm_sound_metadata(dest, entry.get("soundTitle") or entry.get("title"))
        elif is_quran_audio_destination(dest):
            # The bytes are NOT rebuilt here: the narration is authored audio
            # (scripts/build_quran_narration.py) published once to the release.
            # A publish that does not carry the file forwards the declaration
            # verbatim; publish_store.sh verifies size and SHA-256 on the release.
            if size > MAX_QURAN_AUDIO_BYTES:
                failures.append(f"Invalid manual narration audio {dest}: exceeds size limit")
                continue
            if size <= 1024:
                failures.append(f"Invalid manual narration audio {dest}: file is empty")
                continue
            metadata = quran_audio_metadata(dest, entry.get("audioTitle") or entry.get("title"))
            _apply_quran_audio_overrides(metadata, entry)
        old = previous.get(dest)
        rev = int(entry.get("rev", 1))
        if old and old["sha256"] == digest:
            rev = int(old["rev"])
        elif old:
            rev = max(rev, int(old["rev"]) + 1)
        added = (
            str(old.get("added", ""))
            if old
            else datetime.now(timezone.utc).date().isoformat()
        )
        manual_entry: dict[str, object] = {
            "dest": dest,
            "size": size,
            "sha256": digest,
            "rev": rev,
            "asset": asset_name(dest),
            **metadata,
        }
        if added:
            manual_entry["added"] = added
        entries.append(manual_entry)
        seen.add(dest)

    if not entries:
        print("No valid PDFs or automatic-exam packs found; refusing to publish an empty catalog.")
        return 1

    entries.sort(key=lambda item: str(item["dest"]))
    catalog: dict[str, object] = {"version": 1, "entries": entries}
    quiz_sections = load_quiz_sections()
    if quiz_sections:
        catalog["quizSections"] = quiz_sections
    catalog_path = STAGING / "catalog.json"
    catalog_path.write_text(
        json.dumps(catalog, ensure_ascii=False, indent=1), encoding="utf-8"
    )

    total = sum(int(entry["size"]) for entry in entries)
    print(f"Catalog: {len(entries)} entries, {total / 1_000_000:.1f} MB total.")
    for entry in entries:
        print(f"  {entry['dest']}  {int(entry['size']) / 1_000_000:.1f} MB  rev {entry['rev']}")
    if failures:
        print("\nFAILURES:")
        for failure in failures:
            print(f"  - {failure}")
        return 1
    return 0


if __name__ == "__main__":
    sys.exit(main())
