#!/usr/bin/env python3
"""Build Chemistry Units 1-3 packs, mirroring build_chemistry_unit45_packs.py.

Unit 1 (العناصر الانتقالية): 4 lesson buckets x 100 questions = 400 unique
questions -> 8 models x 50 (25 TF + 25 MCQ), cyclic weights [7,6,6,6]
over the 4 buckets (each bucket totals 50 per type).
Units 2 and 3: 6 buckets x 100 = 600 -> 12 models each, cyclic weights
[6,5,5,3,3,3] over the 6 buckets (each bucket totals 50 per type).

Bank items come from store/reviews/chemistry-unit45/source-bank-u{N}.jsonl
(questions extracted from the 24 Chemistry 2025 exam models, explanations in
explanations-u{N}.jsonl); supplements-u{N}.jsonl (generated from the
textbook) fill every bucket to 50 TF + 50 MCQ. All source questions for
these units are clear text (image_needed=false throughout), so no cropped
images are attached.

Usage: python3 scripts/build_chemistry_unit123_packs.py [unit1|unit2|unit3|all]
"""
import hashlib
import json
import random
import sys
from pathlib import Path

ROOT = Path(__file__).resolve().parent.parent
PACKS = ROOT / 'store' / 'packs'
REVIEW = ROOT / 'store' / 'reviews' / 'chemistry-unit123'
MODELS_PDF = ROOT / 'google_drive' / 'نماذج_اختبارات_الكيمياء_ثالث_ثانوي_2025م.pdf'
ORDINALS = ['الأول', 'الثاني', 'الثالث', 'الرابع', 'الخامس', 'السادس', 'السابع',
            'الثامن', 'التاسع', 'العاشر', 'الحادي عشر', 'الثاني عشر']

UNITS = {
    'unit1': {
        'n_suffix': 1,
        'n_models': 8,
        'slug': 'chemistry-t1-unit1',
        'prefix': 'u01',
        'model_prefix': 'unit01',
        'section': 't1_u1',
        'section_label': 'الوحدة الأولى',
        'unit_label': 'الوحدة الأولى',
        'unit_ar': 'الوحدة الأولى: العناصر الانتقالية',
        'weights': [7, 6, 6, 6],
        'total_unique': 400,
    },
    'unit2': {
        'n_suffix': 2,
        'n_models': 12,
        'slug': 'chemistry-t1-unit2',
        'prefix': 'u02',
        'model_prefix': 'unit02',
        'section': 't1_u2',
        'section_label': 'الوحدة الثانية',
        'unit_label': 'الوحدة الثانية',
        'unit_ar': 'الوحدة الثانية: الطاقة الحرارية المصاحبة لتغيرات المادة',
        'weights': [6, 5, 5, 3, 3, 3],
        'total_unique': 600,
    },
    'unit3': {
        'n_suffix': 3,
        'n_models': 12,
        'slug': 'chemistry-t1-unit3',
        'prefix': 'u03',
        'model_prefix': 'unit03',
        'section': 't1_u3',
        'section_label': 'الوحدة الثالثة',
        'unit_label': 'الوحدة الثالثة',
        'unit_ar': 'الوحدة الثالثة: الطاقة الكهربائية وتفاعلات الأكسدة والاختزال',
        'weights': [6, 5, 5, 3, 3, 3],
        'total_unique': 600,
    },
}


def load_jsonl(path):
    return [json.loads(line) for line in path.read_text(encoding='utf-8').splitlines() if line.strip()]


def models_pdf_sha():
    return hashlib.sha256(MODELS_PDF.read_bytes()).hexdigest()


def source_page(model_num, source_kind):
    """1-based PDF page of a source question: A=start, B=start+1, key=start+3."""
    start = 6 + 4 * (model_num - 1)
    return start + (1 if source_kind == 'B-image' else 0), start + 3


def build_bank(cfg):
    n = cfg['n_suffix']
    pages_meta = json.loads((REVIEW / 'book-pages.json').read_text(encoding='utf-8'))[f'unit{n}']
    pages = {les['key']: les['printed_pages'][0] for les in pages_meta['lessons']}
    explanations = {r['id']: r for r in load_jsonl(REVIEW / f'explanations-u{n}.jsonl')}
    bank = []
    for row in load_jsonl(REVIEW / f'source-bank-u{n}.jsonl'):
        key = f"m{row['source_model']:02d}-q{row['source_q']:02d}"
        expl = explanations[key]  # KeyError surfaces any missing explanation
        assert expl['bucket'] == row['bucket'], f'bucket mismatch for {key}'
        assert not row.get('image_needed'), f'{key} flagged image_needed but no image pipeline here'
        spage, kpage = source_page(row['source_model'], row['source'])
        bank.append({
            'bucket': row['bucket'], 'lesson': expl['lesson'], 'type': row['type'],
            'text': row['text'], 'options': list(row['options']), 'correct': row['correct'],
            'points': 1 if row['type'] == 'true_false' else 2,
            'explanation': expl['explanation'], 'source_model_number': row['source_model'],
            'source_pdf_page': spage, 'source_question_number': row['source_q'],
            'answer_key_pdf_page': kpage, 'answer_status': 'transcribed_from_answer_key',
        })
    for s in load_jsonl(REVIEW / f'supplements-u{n}.jsonl'):
        bank.append({
            'bucket': s['bucket'], 'lesson': s['lesson'], 'type': s['type'],
            'text': s['text'], 'options': s.get('options') or ['صح', 'خطأ'],
            'correct': s['correct'], 'points': 1 if s['type'] == 'true_false' else 2,
            'explanation': s['explanation'], 'source_model_number': None,
            'source_pdf_page': None, 'source_question_number': None,
            'answer_key_pdf_page': None, 'answer_status': 'supplement_from_textbook',
        })
    for item in bank:
        if item['type'] == 'true_false' and item['options'] and isinstance(item['options'][0], str):
            item['options'] = ['صح', 'خطأ']
    texts = [i['text'] for i in bank]
    assert len(texts) == len(set(texts)), 'duplicate question texts in bank'
    assert len(bank) == cfg['total_unique'], f"expected {cfg['total_unique']} questions, got {len(bank)}"
    return bank, pages, pages_meta


def build_packs(unit_key):
    cfg = UNITS[unit_key]
    buckets = [les['key'] for les in
               json.loads((REVIEW / 'book-pages.json').read_text(encoding='utf-8'))[f"unit{cfg['n_suffix']}"]['lessons']]
    weights = cfg['weights']
    n_buckets = len(buckets)
    assert len(weights) == n_buckets and sum(weights) == 25
    n_models = cfg['n_models']

    def bucket_weight(model_idx, bucket_idx):
        return weights[(bucket_idx - model_idx) % n_buckets]

    bank, pages, pages_meta = build_bank(cfg)
    lesson_ar = {les['key']: les['title'] for les in pages_meta['lessons']}
    dealt = {b: {'true_false': [[] for _ in range(n_models)],
                'multiple_choice': [[] for _ in range(n_models)]} for b in buckets}
    for bi, bucket in enumerate(buckets):
        assert bucket in pages, f'no book page for bucket {bucket}'
        for qtype in ('true_false', 'multiple_choice'):
            pool = [x for x in bank if x['bucket'] == bucket and x['type'] == qtype]
            assert len(pool) >= 50, f'{bucket}/{qtype}: expected >=50, got {len(pool)}'
            seed = int(hashlib.sha256(f"chem-u{cfg['n_suffix']}|{bucket}|{qtype}".encode()).hexdigest()[:8], 16)
            random.Random(seed).shuffle(pool)
            pool = pool[:50]  # trim any surplus
            assert sum(bucket_weight(k, bi) for k in range(n_models)) == 50
            pos = 0
            for k in range(n_models):
                w = bucket_weight(k, bi)
                dealt[bucket][qtype][k] = pool[pos:pos + w]
                pos += w
            assert pos == 50

    def interleave(items_by_bucket):
        out, idx, remaining = [], 0, True
        while remaining:
            remaining = False
            for b in buckets:
                lst = items_by_bucket[b]
                if idx < len(lst):
                    out.append(lst[idx]); remaining = True
            idx += 1
        return out

    sha = models_pdf_sha()
    models = []
    for k in range(n_models):
        tf_items = interleave({b: dealt[b]['true_false'][k] for b in buckets})
        mcq_items = interleave({b: dealt[b]['multiple_choice'][k] for b in buckets})
        ordered = tf_items + mcq_items
        assert len(ordered) == 50 and len(tf_items) == 25 and len(mcq_items) == 25
        questions = []
        for num, item in enumerate(ordered, start=1):
            opts = list(item['options']); correct = item['correct']
            if item['type'] == 'multiple_choice':
                seed = int(hashlib.sha256(f"{cfg['prefix']}-m{k+1}-q{num}|{item['text']}".encode()).hexdigest()[:8], 16)
                order = list(range(len(opts))); random.Random(seed).shuffle(order)
                correct_text = opts[item['correct'] - 1]
                new_opts = [opts[i] for i in order]
                correct = new_opts.index(correct_text) + 1; opts = new_opts
            else:
                correct_text = opts[correct - 1]
            q = {
                'id': f"{cfg['prefix']}-m{k+1:02d}-q{num:02d}", 'number': num, 'type': item['type'],
                'text': item['text'],
                'options': [{'number': i + 1, 'text': t} for i, t in enumerate(opts)],
                'correct_option_number': correct, 'correct_answer_text': correct_text,
                'points': item['points'],
                'source_pdf_page': item['source_pdf_page'],
                'source_question_number': item['source_question_number'],
                'answer_key_pdf_page': item['answer_key_pdf_page'],
                'answer_status': item['answer_status'],
                'explanation': item['explanation'],
                'book_page_for_explanation': pages[item['bucket']],
                'review_status': 'approved_for_app',
                'source_model_number': item['source_model_number'],
                'book_unit_ar': cfg['unit_ar'], 'book_lesson_ar': item['lesson'],
            }
            questions.append(q)
        topic_names = '، '.join(lesson_ar[b] for b in buckets)
        src_pages = sorted({q['source_pdf_page'] for q in questions if q['source_pdf_page'] is not None})
        models.append({
            'id': f"{cfg['model_prefix']}-model-{k+1:02d}",
            'title': f"{cfg['unit_label']} — النموذج {ORDINALS[k]}",
            'section': cfg['section'],
            'sectionLabel': cfg['section_label'],
            'section_label': cfg['section_label'],
            'academic_year': '2025', 'duration_seconds': None,
            'source_pdf': f"نماذج_اختبارات_الكيمياء_ثالث_ثانوي_2025م.pdf + كتاب الكيمياء للصف الثالث الثانوي ({cfg['unit_ar']})",
            'source_pdf_sha256': sha,
            'source_pdf_pages': src_pages, 'answer_key_pdf_page': None,
            'review_status': 'approved_for_app', 'app_delivery_status': 'store_asset',
            'review_notes_ar': [
                f"نموذج من نماذج {cfg['unit_ar']}: 50 سؤالًا (25 صح/خطأ + 25 اختيار من متعدد)، متوازنة على دروس الوحدة ({topic_names}).",
                f"الأسئلة مأخوذة من النماذج الأربعة والعشرين للكيمياء 2025 (موثقة برقم النموذج والسؤال الأصلي) مع أسئلة مكمّلة من دروس كتاب الكيمياء لسد النقص ({cfg['total_unique']} سؤال فريد للوحدة).",
                'لكل سؤال تفسير للإجابة وموثع في الكتاب: الوحدة والدرس ورقم صفحة بداية الدرس في كتاب الكيمياء.',
            ],
            'questions': questions,
        })

    sys.path.insert(0, str(ROOT / 'scripts'))
    from build_store_catalog import parse_exam_model_pack
    for k, model in enumerate(models):
        filename = f"{cfg['slug']}-2025-model-{k + 1:02d}.json"
        out = PACKS / filename
        pack = {'kind': 'shadowbooks_exam_models', 'schema_version': 1, 'subject_number': 9,
                'title': f"{cfg['unit_label']} — النموذج {k + 1:02d}",
                'section': cfg['section'],
                'sectionLabel': cfg['section_label'],
                'section_label': cfg['section_label'],
                'year': 2025, 'models': [model]}
        out.write_text(json.dumps(pack, ensure_ascii=False, indent=2) + '\n', encoding='utf-8')
        meta = parse_exam_model_pack(out, f'exams/09/{filename}')
        print('Wrote', out, out.stat().st_size, 'bytes')
        print('Validated:', meta)
    for model in models:
        src = sum(1 for q in model['questions'] if q['source_model_number'] is not None)
        print(model['id'], 'questions:', len(model['questions']), 'from-models:', src,
              'supplements:', 50 - src)


if __name__ == '__main__':
    which = sys.argv[1] if len(sys.argv) > 1 else 'all'
    if which == 'all':
        build_packs('unit1')
        build_packs('unit2')
        build_packs('unit3')
    else:
        build_packs(which)
