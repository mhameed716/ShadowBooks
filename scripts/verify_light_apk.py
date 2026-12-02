#!/usr/bin/env python3
"""Verify the store-based (light) APK bundles only what must stay on-device.

Required: the pupil translation pair, both Quran recitations, the two
ministry-model guides, and the offline Quran exam-model data asset.
Forbidden: every other textbook PDF and study PDF — those ship via the store.
"""
from __future__ import annotations

import argparse
from pathlib import Path
import sys
from zipfile import ZipFile

GUIDES = {
    "assets/books/study/exams/كيف_تستفيد_من_النماذج_الوزارية.pdf",
    "assets/books/study/exams/الفرق_بين_النموذج_وبنك_الأسئلة.pdf",
}
EXAM_BANK_PATH = "assets/exams/quran_2026_models.json"
EXAM_BANK_SOURCE = Path(__file__).resolve().parents[1] / "docs/exams/نماذج اختبار 2026.json"
EXAM_BANK_ASSET = Path(__file__).resolve().parents[1] / "app/src/shared/assets/exams/quran_2026_models.json"

REQUIRED = {
    "assets/reviewed/pupil6-ar.pdf",
    "assets/reviewed/pupil6-ar.json",
    "assets/books/quran-audio/an-nur-abdul-basit-r1.mp3",
    "assets/books/quran-audio/an-nur-islam-sobhi.mp3",
    EXAM_BANK_PATH,
} | GUIDES


def main() -> int:
    parser = argparse.ArgumentParser()
    parser.add_argument("--apk", required=True)
    args = parser.parse_args()

    def true_name(name: str) -> str:
        # APK zips store non-ASCII entry names as raw UTF-8 bytes without the
        # UTF-8 flag, so Python hands them back decoded as cp437; undo that.
        try:
            return name.encode("cp437").decode("utf-8")
        except (UnicodeEncodeError, UnicodeDecodeError):
            return name

    exam_bank_bytes = EXAM_BANK_ASSET.read_bytes()
    if exam_bank_bytes != EXAM_BANK_SOURCE.read_bytes():
        print("ERROR: app exam bank is out of sync with docs/exams/نماذج اختبار 2026.json")
        return 1

    with ZipFile(args.apk) as archive:
        names = {true_name(name) for name in archive.namelist()}
        sizes = {
            true_name(info.filename): info.file_size for info in archive.infolist()
        }
        archived_by_name = {true_name(info.filename): info for info in archive.infolist()}
        if EXAM_BANK_PATH in names and archive.read(archived_by_name[EXAM_BANK_PATH]) != exam_bank_bytes:
            print("ERROR: packaged app exam bank differs from the checked-in asset")
            return 1

    missing = sorted(REQUIRED - names)
    if missing:
        print(f"ERROR: light APK is missing bundled assets: {missing}")
        return 1

    forbidden = sorted(
        name
        for name in names
        if name not in GUIDES
        and (
            name.startswith("assets/books/study/")
            or (name.startswith("assets/books/") and name.endswith(".pdf"))
        )
    )
    if forbidden:
        print("ERROR: light APK still bundles store content:")
        for name in forbidden:
            print(f"  {name} ({sizes.get(name, 0):,} bytes)")
        return 1

    total = sum(sizes[name] for name in REQUIRED)
    print(
        f"Light APK verified: translation, recitations, two guides and Quran exam bank bundled "
        f"({total / 1_000_000:.1f} MB), no textbooks or other study PDFs packaged."
    )
    return 0


if __name__ == "__main__":
    sys.exit(main())
