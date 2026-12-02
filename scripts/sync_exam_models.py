#!/usr/bin/env python3
"""Copy the reviewed exam-model collection into shared Android assets.

The docs JSON is the editing source. The shared-asset copy is packaged into all
app variants; run this after adding/editing a model. Use --check in CI/builds.
"""
from __future__ import annotations

import argparse
import json
from pathlib import Path
import shutil
import sys

ROOT = Path(__file__).resolve().parents[1]
SOURCE = ROOT / 'docs/exams/نماذج اختبار 2026.json'
TARGET = ROOT / 'app/src/shared/assets/exams/quran_2026_models.json'


def validate(path: Path) -> None:
    data = json.loads(path.read_text(encoding='utf-8'))
    models = data.get('models')
    if not isinstance(models, list) or len(models) != 30:
        raise SystemExit(f'{path}: expected the 30-model collection')
    first = next((model for model in models if model.get('id') == 'model-01'), None)
    if first is None or first.get('title') != 'النموذج الأول':
        raise SystemExit(f'{path}: model-01 is missing')
    questions = first.get('questions')
    if not isinstance(questions, list) or len(questions) != 47:
        raise SystemExit(f'{path}: model-01 must contain 47 questions')
    if [q.get('number') for q in questions] != list(range(1, 48)):
        raise SystemExit(f'{path}: model-01 question numbers must run from 1 to 47')
    for question in questions[:46]:
        answer = question.get('correct_option_number')
        options = question.get('options', [])
        if not isinstance(answer, int) or not 1 <= answer <= len(options):
            raise SystemExit(f'{path}: question {question.get("number")} has no valid keyed answer')
    if questions[46].get('correct_option_number') is not None:
        raise SystemExit(f'{path}: written question 47 must remain without a multiple-choice key')


def main() -> int:
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument('--check', action='store_true', help='fail if the packaged app copy is missing or out of sync')
    args = parser.parse_args()
    validate(SOURCE)
    if args.check:
        if not TARGET.is_file():
            raise SystemExit(f'App asset is missing: {TARGET.relative_to(ROOT)}')
        validate(TARGET)
        if SOURCE.read_bytes() != TARGET.read_bytes():
            raise SystemExit('App exam asset is out of sync with the documentation source')
        print('Exam bank asset is valid and synchronized.')
        return 0
    TARGET.parent.mkdir(parents=True, exist_ok=True)
    shutil.copyfile(SOURCE, TARGET)
    print(f'Synchronized {len(json.loads(SOURCE.read_text(encoding="utf-8"))["models"])} models to {TARGET.relative_to(ROOT)}.')
    return 0


if __name__ == '__main__':
    sys.exit(main())
