#!/usr/bin/env python3
"""Build Chemistry Unit 6 (Biochemistry) packs: 10 models x 50 questions
(25 true/false + 25 MCQ), balanced 5+5 per lesson bucket per model.

Bank items come from store/reviews/chemistry-unit06/source-bank.jsonl
(83 unique questions extracted from the 24 Chemistry 2025 exam models,
with authored explanations in explanations.jsonl and cropped source
images in images.json for the flagged questions); supplements from the
textbook (supplements.jsonl, gen_chemistry_unit06_supplements.py) fill
each bucket to 50 TF + 50 MCQ = 500 unique questions. Every question
carries explanation, book unit/lesson and the printed textbook page
(book-pages.json).

Output mirrors the published physics unit packs
(physics-t1-unit{2,3}-2025-model-NN.json), titled
"الوحدة السادسة — النموذج الأول" ..., with the store quiz section
(t2_u3) injected into the pack root and model from creation. Slug
chemistry-t2-unit6-* is auto-tagged t2_u3 by exam_section_for_dest in
build_store_catalog.py.
"""
import hashlib
import json
import random
import sys
from pathlib import Path

ROOT = Path(__file__).resolve().parent.parent
PACKS = ROOT / 'store' / 'packs'
REVIEW = ROOT / 'store' / 'reviews' / 'chemistry-unit06'
MODELS_PDF = ROOT / 'google_drive' / 'نماذج_اختبارات_الكيمياء_ثالث_ثانوي_2025م.pdf'
ORDINALS = ['الأول', 'الثاني', 'الثالث', 'الرابع', 'الخامس', 'السادس', 'السابع', 'الثامن', 'التاسع', 'العاشر', 'الحادي عشر', 'الثاني عشر']
N_MODELS = 12
# 6 buckets x 100 questions = 600 = 12 models x 50. Per model TF25/MCQ25 are
# split across the 6 buckets by cyclically rotating weights (6,5,5,3,3,3):
# every bucket sums to 25 per 6 models, i.e. exactly 50 over 12 models.
WEIGHT_BASE = [6, 5, 5, 3, 3, 3]

def bucket_weight(model_idx, bucket_idx):
    return WEIGHT_BASE[(bucket_idx - model_idx) % 6]

UNIT_AR = 'الوحدة السادسة: الكيمياء الحيوية'
UNIT_LABEL = 'الوحدة السادسة'
SLUG = 'chemistry-t2-unit6'
SECTION = 't2_u3'
SECTION_LABEL = 'الوحدة السادسة'
BUCKETS = ['intro', 'carbohydrates', 'proteins', 'lipids', 'vitamins', 'enzymes']
LESSON_AR = {'intro': 'مقدمة الكيمياء الحيوية', 'carbohydrates': 'الكربوهيدرات',
             'proteins': 'البروتينات', 'lipids': 'الليبيدات',
             'vitamins': 'الفيتامينات', 'enzymes': 'الإنزيمات'}


def load_jsonl(path):
    return [json.loads(line) for line in path.read_text(encoding='utf-8').splitlines() if line.strip()]


def models_pdf_sha():
    return hashlib.sha256(MODELS_PDF.read_bytes()).hexdigest()


def source_page(model_num, source_kind):
    """1-based PDF page of a source question: A=start, B=start+1, key=start+3."""
    start = 6 + 4 * (model_num - 1)
    return start + (1 if source_kind == 'B-image' else 0), start + 3


def build_bank():
    pages_meta = json.loads((REVIEW / 'book-pages.json').read_text(encoding='utf-8'))
    pages = {les['key']: les['printed_pages'][0] for les in pages_meta['lessons']}
    explanations = {r['id']: r for r in load_jsonl(REVIEW / 'explanations.jsonl')}
    images = json.loads((REVIEW / 'images.json').read_text(encoding='utf-8'))
    bank = []
    for row in load_jsonl(REVIEW / 'source-bank.jsonl'):
        key = f"m{row['source_model']:02d}-q{row['source_q']:02d}"
        expl = explanations[key]  # KeyError surfaces any missing explanation
        assert expl['bucket'] == row['bucket'], f'bucket mismatch for {key}'
        spage, kpage = source_page(row['source_model'], row['source'])
        img = images.get(key) if row.get('image_needed') else None
        assert bool(img) == bool(row.get('image_needed')), f'image map mismatch for {key}'
        bank.append({
            'bucket': row['bucket'], 'lesson': expl['lesson'], 'type': row['type'],
            'text': row['text'], 'options': list(row['options']), 'correct': row['correct'],
            'points': 1 if row['type'] == 'true_false' else 2,
            'explanation': expl['explanation'], 'source_model_number': row['source_model'],
            'source_pdf_page': spage, 'source_question_number': row['source_q'],
            'answer_key_pdf_page': kpage, 'answer_status': 'transcribed_from_answer_key',
            'image': (img['image_mime_type'], img['image_data_base64']) if img else (None, None),
        })
    for s in load_jsonl(REVIEW / 'supplements.jsonl'):
        bank.append({
            'bucket': s['bucket'], 'lesson': s['lesson'], 'type': s['type'],
            'text': s['text'], 'options': s.get('options') or ['صح', 'خطأ'],
            'correct': s['correct'], 'points': 1 if s['type'] == 'true_false' else 2,
            'explanation': s['explanation'], 'source_model_number': None,
            'source_pdf_page': None, 'source_question_number': None,
            'answer_key_pdf_page': None, 'answer_status': 'supplement_from_textbook',
            'image': (None, None),
        })
    for item in bank:
        if item['type'] == 'true_false' and item['options'] and isinstance(item['options'][0], str):
            item['options'] = ['صح', 'خطأ']
    texts = [i['text'] for i in bank]
    assert len(texts) == len(set(texts)), 'duplicate question texts in bank'
    return bank, pages


def build_packs():
    bank, pages = build_bank()
    dealt = {b: {'true_false': [[] for _ in range(N_MODELS)], 'multiple_choice': [[] for _ in range(N_MODELS)]} for b in BUCKETS}
    for bi, bucket in enumerate(BUCKETS):
        assert bucket in pages, f'no book page for bucket {bucket}'
        for qtype in ('true_false', 'multiple_choice'):
            pool = [x for x in bank if x['bucket'] == bucket and x['type'] == qtype]
            assert len(pool) >= 50, f'{bucket}/{qtype}: expected >=50, got {len(pool)}'
            seed = int(hashlib.sha256(f'chem-u6|{bucket}|{qtype}'.encode()).hexdigest()[:8], 16)
            random.Random(seed).shuffle(pool)
            pool = pool[:50]  # trim any surplus (lipids/vitamins MCQ)
            assert sum(bucket_weight(k, bi) for k in range(N_MODELS)) == 50
            pos = 0
            for k in range(N_MODELS):
                w = bucket_weight(k, bi)
                dealt[bucket][qtype][k] = pool[pos:pos + w]
                pos += w
            assert pos == 50

    def interleave(items_by_bucket):
        out, idx, remaining = [], 0, True
        while remaining:
            remaining = False
            for b in BUCKETS:
                lst = items_by_bucket[b]
                if idx < len(lst):
                    out.append(lst[idx]); remaining = True
            idx += 1
        return out

    sha = models_pdf_sha()
    models = []
    for k in range(N_MODELS):
        tf_items = interleave({b: dealt[b]['true_false'][k] for b in BUCKETS})
        mcq_items = interleave({b: dealt[b]['multiple_choice'][k] for b in BUCKETS})
        ordered = tf_items + mcq_items
        assert len(ordered) == 50 and len(tf_items) == 25 and len(mcq_items) == 25
        questions = []
        for n, item in enumerate(ordered, start=1):
            opts = list(item['options']); correct = item['correct']
            if item['type'] == 'multiple_choice':
                seed = int(hashlib.sha256(f'u06-m{k+1}-q{n}|{item["text"]}'.encode()).hexdigest()[:8], 16)
                order = list(range(len(opts))); random.Random(seed).shuffle(order)
                correct_text = opts[item['correct'] - 1]
                new_opts = [opts[i] for i in order]
                correct = new_opts.index(correct_text) + 1; opts = new_opts
            else:
                correct_text = opts[correct - 1]
            q = {
                'id': f'u06-m{k+1:02d}-q{n:02d}', 'number': n, 'type': item['type'],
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
                'book_unit_ar': UNIT_AR, 'book_lesson_ar': item['lesson'],
            }
            if item['image'][0] and item['image'][1]:
                q['image_mime_type'], q['image_data_base64'] = item['image']
            questions.append(q)
        topic_names = '، '.join(LESSON_AR[b] for b in BUCKETS)
        src_pages = sorted({q['source_pdf_page'] for q in questions if q['source_pdf_page'] is not None})
        models.append({
            'id': f'unit06-model-{k+1:02d}',
            'title': f'{UNIT_LABEL} — النموذج {ORDINALS[k]}',
            'section': SECTION,
            'sectionLabel': SECTION_LABEL,
            'section_label': SECTION_LABEL,
            'academic_year': '2025', 'duration_seconds': None,
            'source_pdf': f'نماذج_اختبارات_الكيمياء_ثالث_ثانوي_2025م.pdf + كتاب الكيمياء للصف الثالث الثانوي ({UNIT_AR})',
            'source_pdf_sha256': sha,
            'source_pdf_pages': src_pages, 'answer_key_pdf_page': None,
            'review_status': 'approved_for_app', 'app_delivery_status': 'store_asset',
            'review_notes_ar': [
                f'نموذج من نماذج {UNIT_AR}: 50 سؤالًا (25 صح/خطأ + 25 اختيار من متعدد)، متوازنة على دروس الوحدة ({topic_names}).',
                'الأسئلة مأخوذة من النماذج الأربعة والعشرين للكيمياء 2025 (موثقة برقم النموذج والسؤال الأصلي) مع أسئلة مكمّلة من دروس كتاب الكيمياء لسد النقص (600 سؤال فريد للوحدة)، وبعض الأسئلة مرفقة بصورة من المصدر.',
                'لكل سؤال تفسير للإجابة وموثع في الكتاب: الوحدة والدرس ورقم صفحة بداية الدرس في كتاب الكيمياء.',
            ],
            'questions': questions,
        })

    sys.path.insert(0, str(ROOT / 'scripts'))
    from build_store_catalog import parse_exam_model_pack
    for k, model in enumerate(models):
        filename = f"{SLUG}-2025-model-{k + 1:02d}.json"
        out = PACKS / filename
        pack = {'kind': 'shadowbooks_exam_models', 'schema_version': 1, 'subject_number': 9,
                'title': f'{UNIT_LABEL} — النموذج {k + 1:02d}',
                'section': SECTION,
                'sectionLabel': SECTION_LABEL,
                'section_label': SECTION_LABEL,
                'year': 2025, 'models': [model]}
        out.write_text(json.dumps(pack, ensure_ascii=False, indent=2) + '\n', encoding='utf-8')
        meta = parse_exam_model_pack(out, f'exams/09/{filename}')
        print('Wrote', out, out.stat().st_size, 'bytes')
        print('Validated:', meta)
    for model in models:
        src = sum(1 for q in model['questions'] if q['source_model_number'] is not None)
        imgs = sum(1 for q in model['questions'] if q.get('image_data_base64'))
        print(model['id'], 'questions:', len(model['questions']), 'from-models:', src,
              'supplements:', 50 - src, 'images:', imgs)


if __name__ == '__main__':
    build_packs()
