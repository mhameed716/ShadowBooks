#!/usr/bin/env python3
"""Verify that an APK bundles the exact approved Quran exam-model data asset."""
from __future__ import annotations

import argparse
import json
from pathlib import Path
import sys
from zipfile import ZipFile

ROOT = Path(__file__).resolve().parents[1]
SOURCE = ROOT / 'docs/exams/نماذج اختبار 2026.json'
ASSET = ROOT / 'app/src/shared/assets/exams/quran_2026_models.json'
APK_ASSET = 'assets/exams/quran_2026_models.json'


def normalize_zip_name(name: str) -> str:
    try:
        decoded = name.encode('cp437').decode('utf-8')
        return decoded if decoded != name else name
    except (UnicodeEncodeError, UnicodeDecodeError):
        return name


def verify(apk: Path) -> None:
    source_bytes = SOURCE.read_bytes()
    asset_bytes = ASSET.read_bytes()
    if source_bytes != asset_bytes:
        raise SystemExit('The packaged exam asset is out of sync with docs/exams')
    bank = json.loads(asset_bytes)
    models = bank.get('models', [])
    model = next((item for item in models if item.get('id') == 'model-01'), None)
    if len(models) != 30 or model is None:
        raise SystemExit('The exam asset must contain 30 model slots including model-01')
    questions = model.get('questions', [])
    if len(questions) != 47:
        raise SystemExit('Model-01 must contain all 47 questions')
    if model.get('review_status') != 'approved_for_app':
        raise SystemExit('Model-01 is not marked approved for app inclusion')
    if sum(question.get('correct_option_number') is not None for question in questions) != 46:
        raise SystemExit('Model-01 must have keyed answers for questions 1–46')
    if questions[46].get('type') != 'written_response' or questions[46].get('correct_option_number') is not None:
        raise SystemExit('Question 47 must remain a written response without a guessed key')
    if questions[20]['options'][3]['text'] != 'افْتَرَاهُ':
        raise SystemExit('The user-confirmed wording for question 21 option 4 is missing')
    if questions[44]['options'][2]['text'] != 'لَمْ':
        raise SystemExit('The confirmed wording for question 45 option 3 is missing')

    with ZipFile(apk) as archive:
        entries = {normalize_zip_name(info.filename): info for info in archive.infolist()}
        info = entries.get(APK_ASSET)
        if info is None:
            raise SystemExit(f'{APK_ASSET} is missing from {apk.name}')
        if archive.read(info) != asset_bytes:
            raise SystemExit('The APK question bank differs from the approved shared asset')

    print(
        f'{apk.name}: verified {APK_ASSET}; model-01 has 47 questions, '
        '46 answer-key entries, and question 47 remains unkeyed.'
    )


def main() -> int:
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument('--apk', required=True, type=Path, help='APK to inspect')
    args = parser.parse_args()
    verify(args.apk)
    return 0


if __name__ == '__main__':
    sys.exit(main())
