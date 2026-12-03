#!/usr/bin/env python3
"""Verify trial sample PDFs and the approved Quran exam-data asset are packaged correctly."""
from hashlib import sha256
import json
from pathlib import Path
import re
import sys
from zipfile import ZipFile

from verify_prepared_book import reject_retired_assets

ROOT = Path(__file__).resolve().parents[1]
SAMPLE = ROOT / 'app/src/trial/assets/books/reader-sample.pdf'
CATALOG = ROOT / 'app/src/trial/assets/store/catalog.json'
EXAM_BANK_SOURCE = ROOT / 'docs/exams/نماذج اختبار 2026.json'
EXAM_BANK_ASSET = ROOT / 'app/src/shared/assets/exams/quran_2026_models.json'
EXAM_BANK_APK_PATH = 'assets/exams/quran_2026_models.json'


def expected_book_destinations() -> set[str]:
    files = {
        'quran-and-its-sciences.pdf',
        'faith-and-purification.pdf',
        'fiqh.pdf',
        'hadith-part-1.pdf',
        'seerah.pdf',
        'grammar-and-morphology.pdf',
        'reading-and-expression.pdf',
        'literature-and-criticism.pdf',
        'chemistry.pdf',
        'physics.pdf',
        'biology.pdf',
        'mathematics.pdf',
        'english-student-book.pdf',
        'english-workbook.pdf',
    }
    return {f'books/{name}' for name in files}


def expected_study_destinations() -> set[str]:
    summaries = {
        f'books/study/summaries/{number:02d}-ملخص_تجريبي.pdf'
        for number in range(1, 13)
    }
    summaries.add(
        'books/study/summaries/13-المميز_الذهبي_في_اللغة_الإنجليزية/01-الوحدة_التجريبية.pdf'
    )
    exams = {
        f'books/study/exams/{number:02d}-اختبار_تجريبي.pdf'
        for number in range(1, 14)
    }
    exams.update({
        'books/study/exams/كيف_تستفيد_من_النماذج_الوزارية.pdf',
        'books/study/exams/الفرق_بين_النموذج_وبنك_الأسئلة.pdf',
    })
    return summaries | exams


def normalized_zip_name(name: str) -> str:
    """Android APKs may store UTF-8 asset names without the ZIP UTF-8 flag."""
    try:
        decoded = name.encode('cp437').decode('utf-8')
        return decoded if decoded != name else name
    except (UnicodeEncodeError, UnicodeDecodeError):
        return name


def verify(apk: Path) -> None:
    sample = SAMPLE.read_bytes()
    catalog_bytes = CATALOG.read_bytes()
    exam_bank_bytes = EXAM_BANK_ASSET.read_bytes()
    if exam_bank_bytes != EXAM_BANK_SOURCE.read_bytes():
        raise SystemExit('The packaged-source exam bank is out of sync with docs/exams')
    exam_bank = json.loads(exam_bank_bytes)
    first_model = next((item for item in exam_bank.get('models', []) if item.get('id') == 'model-01'), None)
    if first_model is None or len(first_model.get('questions', [])) != 47:
        raise SystemExit('The app exam bank must include all 47 questions in model-01')
    catalog = json.loads(catalog_bytes)
    entries = catalog.get('entries', [])
    expected = expected_book_destinations() | expected_study_destinations()
    catalog_dests = {entry['dest'] for entry in entries}
    if catalog_dests != expected or len(entries) != len(expected):
        raise SystemExit(
            f'Trial catalog mismatch: expected {len(expected)} unique sample entries, got {len(entries)}.'
        )

    if len(re.findall(rb'/Type\s*/Page\b', sample)) != 5:
        raise SystemExit('The checked-in trial sample must have exactly five pages')

    expected_assets = {'assets/books/reader-sample.pdf'} | {
        f'assets/{dest}' for dest in expected
    }
    with ZipFile(apk) as archive:
        info_by_name = {normalized_zip_name(info.filename): info for info in archive.infolist()}
        names = set(info_by_name)
        reject_retired_assets(names)
        if any(name.startswith('assets/reviewed/') for name in names):
            raise SystemExit('The full student translation must not enter the trial')
        if 'assets/store/catalog.json' not in names:
            raise SystemExit('The trial store must use its bundled, offline sample catalog')
        if archive.read(info_by_name['assets/store/catalog.json']) != catalog_bytes:
            raise SystemExit('The packaged trial catalog differs from the checked-in catalog')
        if EXAM_BANK_APK_PATH not in names:
            raise SystemExit('The app exam bank is missing from the trial APK')
        if archive.read(info_by_name[EXAM_BANK_APK_PATH]) != exam_bank_bytes:
            raise SystemExit('The packaged exam bank differs from the checked-in app asset')
        pdfs = {name for name in names if name.lower().endswith('.pdf')}
        if pdfs != expected_assets:
            raise SystemExit(
                f'Expected {len(expected_assets)} five-page sample PDFs; '
                f'found {len(pdfs)} PDFs, extras={sorted(pdfs - expected_assets)}, '
                f'missing={sorted(expected_assets - pdfs)}'
            )
        if not any(name.startswith('assets/books/') and not name.endswith('/') for name in names):
            raise SystemExit('The trial must contain sample book assets')

        for entry in entries:
            if entry.get('rev') != 0:
                raise SystemExit(f'Trial sample {entry["dest"]} must not offer a real-store update')
            asset = f'assets/{entry["dest"]}'
            data = archive.read(info_by_name[asset])
            if data != sample:
                raise SystemExit(f'{asset} is not the lightweight five-page sample')
            if entry.get('size') != len(data) or entry.get('sha256') != sha256(data).hexdigest():
                raise SystemExit(f'Trial catalog metadata does not match {asset}')
            if len(re.findall(rb'/Type\s*/Page\b', data)) != 5:
                raise SystemExit(f'{asset} must have exactly five pages')

        for license_asset in (
            'assets/licenses/Tajawal-OFL.txt',
            'assets/licenses/NotoNaskhArabic-OFL.txt',
        ):
            if license_asset not in names:
                raise SystemExit(f'Missing shared font license: {license_asset}')

    size = apk.stat().st_size
    digest = sha256(apk.read_bytes()).hexdigest()
    print(
        f'{apk.name}: {size:,} bytes ({size / 1_000_000:.2f} MB); '
        f'{len(expected_assets)} five-page sample PDFs; 30-model question bank with '
        f'{len(first_model["questions"])} questions in model-01; no original textbooks/audio.'
    )
    print(f'SHA-256: {digest}')


if __name__ == '__main__':
    if len(sys.argv) != 2:
        raise SystemExit('Usage: python3 scripts/verify_trial_apk.py path/to/app-trial.apk')
    verify(Path(sys.argv[1]))
