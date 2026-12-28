#!/usr/bin/env python3
"""Build Unit 2 (Alternating Current) and Unit 3 (Electronics) physics packs.

Each unit: 10 models x 50 questions (25 true/false + 25 MCQ), balanced
5+5 per topic bucket per model. Bank items come from the 24 source exam
models (physics-2025-model-01..24) with authored explanations
(store/reviews/physics-unit0{2,3}/explanations.jsonl); supplements are
textbook-based questions (supplements.jsonl) filling each bucket to
50 TF + 50 MCQ. Every question carries explanation, book unit/lesson and
the printed textbook page (book-pages.json). Bank questions keep their
original cropped image (image_data_base64) when the source pack has one.

Output mirrors the published single-model unit packs
(physics-t1-unit{2,3}-2025-model-NN.json) titled
"الوحدة الثانية — النموذج الأول" ... and, unlike the earlier builders,
the store quiz section (t1_u2 / t1_u3) is injected into the pack root and
model from creation so a downloaded model stays under its unit section.
"""
import hashlib
import json
import random
import sys
from pathlib import Path

ROOT = Path(__file__).resolve().parent.parent
PACKS = ROOT / 'store' / 'packs'
ORDINALS = ['الأول', 'الثاني', 'الثالث', 'الرابع', 'الخامس', 'السادس', 'السابع', 'الثامن', 'التاسع', 'العاشر']

CONFIG = {
    2: {
        'unit_ar': 'الوحدة الثانية: التيار المتردد (المتناوب)',
        'unit_label': 'الوحدة الثانية',
        'slug': 'physics-t1-unit2',
        'section': 't1_u2',
        'section_label': 'الوحدة الثانية',
        'buckets': ['متردد', 'سعوية', 'حثية', 'توالي', 'رنين'],
    },
    3: {
        'unit_ar': 'الوحدة الثالثة: الإلكترونيات',
        'unit_label': 'الوحدة الثالثة',
        'slug': 'physics-t1-unit3',
        'section': 't1_u3',
        'section_label': 'الوحدة الثالثة',
        'buckets': ['أشباه', 'وصلة', 'استخدامات', 'ترانزستور', 'تقويم'],
    },
}


def load_jsonl(path):
    return [json.loads(line) for line in path.read_text(encoding='utf-8').splitlines() if line.strip()]


def source_model_sha():
    d = json.loads((PACKS / 'physics-2025-model-01.json').read_text(encoding='utf-8'))
    return d['models'][0]['source_pdf_sha256']


def build_unit(unit):
    cfg = CONFIG[unit]
    review = ROOT / 'store' / 'reviews' / f'physics-unit0{unit}'
    pages = {k: v for k, v in json.loads((review / 'book-pages.json').read_text(encoding='utf-8')).items() if not k.startswith('_')}
    explanations = {r['id']: r for r in load_jsonl(review / 'explanations.jsonl')}
    supplements = load_jsonl(review / 'supplements.jsonl')
    buckets = cfg['buckets']

    bank = []
    by_model = {}
    for key, row in explanations.items():
        mnum = int(key[1:3]); qnum = int(key[5:])
        if mnum not in by_model:
            d = json.loads((PACKS / f'physics-2025-model-{mnum:02d}.json').read_text(encoding='utf-8'))
            by_model[mnum] = {q['number']: q for q in d['models'][0]['questions']}
        orig = by_model[mnum][qnum]
        bank.append({
            'bucket': row['bucket'], 'lesson': row['lesson'], 'type': orig['type'],
            'text': orig['text'], 'options': [o['text'] for o in orig['options']],
            'correct': orig['correct_option_number'], 'points': orig['points'],
            'explanation': row['explanation'], 'source_model_number': mnum,
            'source_pdf_page': orig.get('source_pdf_page'),
            'source_question_number': orig.get('source_question_number'),
            'answer_key_pdf_page': orig.get('answer_key_pdf_page'),
            'answer_status': orig.get('answer_status'),
            'image': (orig.get('image_mime_type'), orig.get('image_data_base64')),
        })
    for s in supplements:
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
    assert len(texts) == len(set(texts)), f'unit{unit}: duplicate question texts in bank'

    dealt = {b: {'true_false': [[] for _ in range(10)], 'multiple_choice': [[] for _ in range(10)]} for b in buckets}
    for bucket in buckets:
        for qtype in ('true_false', 'multiple_choice'):
            pool = [x for x in bank if x['bucket'] == bucket and x['type'] == qtype]
            assert len(pool) == 50, f'unit{unit} {bucket}/{qtype}: expected 50, got {len(pool)}'
            seed = int(hashlib.sha256(f'u{unit}|{bucket}|{qtype}'.encode()).hexdigest()[:8], 16)
            random.Random(seed).shuffle(pool)
            for i, item in enumerate(pool):
                dealt[bucket][qtype][i % 10].append(item)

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

    models = []
    uprefix = f'u{unit:02d}'
    for k in range(10):
        tf_items = interleave({b: dealt[b]['true_false'][k] for b in buckets})
        mcq_items = interleave({b: dealt[b]['multiple_choice'][k] for b in buckets})
        ordered = tf_items + mcq_items
        assert len(ordered) == 50 and len(tf_items) == 25 and len(mcq_items) == 25
        questions = []
        for n, item in enumerate(ordered, start=1):
            opts = list(item['options']); correct = item['correct']
            if item['type'] == 'multiple_choice':
                seed = int(hashlib.sha256(f'{uprefix}-m{k+1}-q{n}|{item["text"]}'.encode()).hexdigest()[:8], 16)
                order = list(range(len(opts))); random.Random(seed).shuffle(order)
                correct_text = opts[item['correct'] - 1]
                new_opts = [opts[i] for i in order]
                correct = new_opts.index(correct_text) + 1; opts = new_opts
            else:
                correct_text = opts[correct - 1]
            q = {
                'id': f'{uprefix}-m{k+1:02d}-q{n:02d}', 'number': n, 'type': item['type'],
                'text': item['text'],
                'options': [{'number': i + 1, 'text': t} for i, t in enumerate(opts)],
                'correct_option_number': correct, 'correct_answer_text': correct_text,
                'points': item['points'],
                'source_pdf_page': item['source_pdf_page'],
                'source_question_number': item['source_question_number'],
                'answer_key_pdf_page': item['answer_key_pdf_page'],
                'answer_status': item['answer_status'],
                'explanation': item['explanation'],
                'book_page_for_explanation': pages[item['lesson']],
                'review_status': 'approved_for_app',
                'source_model_number': item['source_model_number'],
                'book_unit_ar': cfg['unit_ar'], 'book_lesson_ar': item['lesson'],
            }
            if item['image'][0] and item['image'][1]:
                q['image_mime_type'], q['image_data_base64'] = item['image']
            questions.append(q)
        topic_names = '، '.join(buckets)
        models.append({
            'id': f'unit{unit:02d}-model-{k+1:02d}',
            'title': f"{cfg['unit_label']} — النموذج {ORDINALS[k]}",
            'section': cfg['section'],
            'sectionLabel': cfg['section_label'],
            'section_label': cfg['section_label'],
            'academic_year': '2025', 'duration_seconds': None,
            'source_pdf': f'نماذج_اختبارات_فيزياء_ثالث_ثانوي_2025م.pdf + كتاب الفيزياء للصف الثالث الثانوي ({cfg["unit_ar"]})',
            'source_pdf_sha256': source_model_sha(),
            'source_pdf_pages': [3], 'answer_key_pdf_page': None,
            'review_status': 'approved_for_app', 'app_delivery_status': 'store_asset',
            'review_notes_ar': [
                f'نموذج من نماذج {cfg["unit_ar"]}: 50 سؤالًا (25 صح/خطأ + 25 اختيار من متعدد)، متوازنة على موضوعات الوحدة ({topic_names}).',
                'الأسئلة مأخوذة من النماذج الأربعة والعشرين للفيزياء 2025 (موثقة برقم النموذج والسؤال الأصلي) مع أسئلة مكمّلة من دروس كتاب الفيزياء لسد النقص حتى 500 سؤال فريد للوحدة.',
                'لكل سؤال تفسير للإجابة وموثع في الكتاب: الوحدة والدرس ورقم صفحة بداية الدرس في كتاب الفيزياء.',
            ],
            'questions': questions,
        })

    sys.path.insert(0, str(ROOT / 'scripts'))
    from build_store_catalog import parse_exam_model_pack
    for k, model in enumerate(models):
        filename = f"{cfg['slug']}-2025-model-{k + 1:02d}.json"
        out = PACKS / filename
        pack = {'kind': 'shadowbooks_exam_models', 'schema_version': 1, 'subject_number': 10,
                'title': f"{cfg['unit_label']} — النموذج {k + 1:02d}",
                'section': cfg['section'],
                'sectionLabel': cfg['section_label'],
                'section_label': cfg['section_label'],
                'year': 2025, 'models': [model]}
        out.write_text(json.dumps(pack, ensure_ascii=False, indent=2) + '\n', encoding='utf-8')
        meta = parse_exam_model_pack(out, f'exams/10/{filename}')
        print('Wrote', out, out.stat().st_size, 'bytes')
        print('Validated:', meta)
    for model in models:
        src = sum(1 for q in model['questions'] if q['source_model_number'] is not None)
        print(model['id'], 'questions:', len(model['questions']), 'from-models:', src, 'supplements:', 50 - src)


if __name__ == '__main__':
    units = [int(a) for a in sys.argv[1:]] or [2, 3]
    for u in units:
        build_unit(u)
