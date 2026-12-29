#!/usr/bin/env python3
"""Build chemistry midterm (اختبار نصف العام) packs for term 1.

20 single-model packs (chemistry-midterm-2025-model-01..20), each with 50
questions (25 true/false + 25 MCQ) compiled without repetition from the
term-1 unit packs (chemistry-t1-unit1/2/3-2025-model-*), so every model
mixes questions from Units 1, 2 and 3. Per model and question type the
three units contribute 9+8+8 (rotating which unit gives 9), giving
17/17/16 per unit per model and 167/167/166 questions per unit per type
over the 20 models (1000 unique questions of the 1600 pooled).
Questions keep their explanation, book unit/lesson/page and original
source-model provenance; MCQ options are reshuffled per question.
The store section (midterm / اختبار نصف العام) is injected into the pack
root and model from creation and auto-tagged by the catalog builder
from the "midterm" slug. Mirrors build_physics_midterm_pack.py.
"""
import copy
import glob
import hashlib
import json
import random
import sys
from pathlib import Path

ROOT = Path(__file__).resolve().parent.parent
PACKS = ROOT / 'store' / 'packs'
ORDINALS = ['الأول', 'الثاني', 'الثالث', 'الرابع', 'الخامس', 'السادس', 'السابع', 'الثامن', 'التاسع', 'العاشر',
            'الحادي عشر', 'الثاني عشر', 'الثالث عشر', 'الرابع عشر', 'الخامس عشر', 'السادس عشر', 'السابع عشر', 'الثامن عشر', 'التاسع عشر', 'العشرون']
SLUGS = {1: 'chemistry-t1-unit1', 2: 'chemistry-t1-unit2', 3: 'chemistry-t1-unit3'}
UNITS = [1, 2, 3]
MODELS = 20

# Models (0-indexed) where each unit contributes 9 instead of 8, per type.
NINE = {
    'true_false': {1: set(range(0, 7)), 2: set(range(7, 14)), 3: set(range(14, 20))},
    'multiple_choice': {1: set(range(7, 14)), 2: {0} | set(range(14, 20)), 3: set(range(1, 7))},
}


def source_model_sha():
    d = json.loads((PACKS / 'chemistry-t1-unit1-2025-model-01.json').read_text(encoding='utf-8'))
    return d['models'][0]['source_pdf_sha256']


def load_pool():
    pools = {}
    for unit in UNITS:
        qs = []
        for fp in sorted(glob.glob(str(PACKS / f'{SLUGS[unit]}-2025-model-*.json'))):
            d = json.loads(Path(fp).read_text(encoding='utf-8'))
            qs.extend(copy.deepcopy(d['models'][0]['questions']))
        pools[unit] = qs
    return pools


def main():
    pools = load_pool()
    dealt = {u: {'true_false': [[] for _ in range(MODELS)], 'multiple_choice': [[] for _ in range(MODELS)]} for u in UNITS}
    used_texts = set()
    for unit in UNITS:
        for qtype in ('true_false', 'multiple_choice'):
            pool = [q for q in pools[unit] if q['type'] == qtype]
            total_need = {1: 167, 2: 167, 3: 166}[unit]
            assert len(pool) >= total_need, f'unit{unit}/{qtype}: pool {len(pool)} < need {total_need}'
            seed = int(hashlib.sha256(f'midterm|chem-u{unit}|{qtype}'.encode()).hexdigest()[:8], 16)
            random.Random(seed).shuffle(pool)
            idx = 0
            for m in range(MODELS):
                n = 9 if m in NINE[qtype][unit] else 8
                dealt[unit][qtype][m] = pool[idx:idx + n]
                idx += n
            assert idx == total_need, f'unit{unit}/{qtype}: dealt {idx}, need {total_need}'

    def interleave(per_unit, start):
        order = [UNITS[(start + i) % 3] for i in range(3)]
        out, idx, remaining = [], 0, True
        while remaining:
            remaining = False
            for u in order:
                if idx < len(per_unit[u]):
                    out.append(per_unit[u][idx]); remaining = True
            idx += 1
        return out

    models = []
    for k in range(MODELS):
        tf_items = interleave({u: dealt[u]['true_false'][k] for u in UNITS}, k % 3)
        mcq_items = interleave({u: dealt[u]['multiple_choice'][k] for u in UNITS}, (k + 1) % 3)
        ordered = tf_items + mcq_items
        assert len(ordered) == 50 and len(tf_items) == 25 and len(mcq_items) == 25
        questions = []
        for n, src in enumerate(ordered, start=1):
            q = copy.deepcopy(src)
            q['id'] = f'cmid-m{k + 1:02d}-q{n:02d}'
            q['number'] = n
            if q['type'] == 'multiple_choice':
                opts = [o['text'] for o in q['options']]
                correct_text = opts[q['correct_option_number'] - 1]
                seed = int(hashlib.sha256(f'cmid-m{k + 1}-q{n}|{q["text"]}'.encode()).hexdigest()[:8], 16)
                order = list(range(len(opts)))
                random.Random(seed).shuffle(order)
                new_opts = [opts[i] for i in order]
                q['options'] = [{'number': i + 1, 'text': t} for i, t in enumerate(new_opts)]
                q['correct_option_number'] = new_opts.index(correct_text) + 1
                q['correct_answer_text'] = correct_text
            assert q['text'] not in used_texts, f'duplicate compiled text: {q["text"][:60]}'
            used_texts.add(q['text'])
            questions.append(q)
        src_pages = sorted({q['source_pdf_page'] for q in questions if q.get('source_pdf_page') is not None})
        models.append({
            'id': f'chem-midterm-model-{k + 1:02d}',
            'title': f'اختبار نصف العام — النموذج {ORDINALS[k]}',
            'section': 'midterm',
            'sectionLabel': 'اختبار نصف العام',
            'section_label': 'اختبار نصف العام',
            'academic_year': '2025', 'duration_seconds': None,
            'source_pdf': 'نماذج_اختبارات_الكيمياء_ثالث_ثانوي_2025م.pdf + كتاب الكيمياء للصف الثالث الثانوي (الوحدة الأولى + الوحدة الثانية + الوحدة الثالثة)',
            'source_pdf_sha256': source_model_sha(),
            'source_pdf_pages': src_pages, 'answer_key_pdf_page': None,
            'review_status': 'approved_for_app', 'app_delivery_status': 'store_asset',
            'review_notes_ar': [
                'نموذج من نماذج اختبار نصف العام للكيمياء 2025: 50 سؤالًا (25 صح/خطأ + 25 اختيار من متعدد) مخلوطة من أسئلة الوحدة الأولى والوحدة الثانية والوحدة الثالثة.',
                'الأسئلة مجمّعة دون تكرار من نماذج وحدات الفصل الدراسي الأول المنشورة في المتجر (الوحدة الأولى: العناصر الانتقالية، والوحدة الثانية: الطاقة الحرارية المصاحبة لتغيرات المادة، والوحدة الثالثة: الطاقة الكهربائية وتفاعلات الأكسدة والاختزال)، وموثقة برقم النموذج والسؤال الأصلي وموضعها في الكتاب.',
                'لكل سؤال تفسير للإجابة وموثع في الكتاب: الوحدة والدرس ورقم صفحة بداية الدرس في كتاب الكيمياء.',
            ],
            'questions': questions,
        })

    sys.path.insert(0, str(ROOT / 'scripts'))
    from build_store_catalog import parse_exam_model_pack
    for k, model in enumerate(models):
        filename = f'chemistry-midterm-2025-model-{k + 1:02d}.json'
        out = PACKS / filename
        pack = {'kind': 'shadowbooks_exam_models', 'schema_version': 1, 'subject_number': 9,
                'title': f'اختبار نصف العام — النموذج {k + 1:02d}',
                'section': 'midterm',
                'sectionLabel': 'اختبار نصف العام',
                'section_label': 'اختبار نصف العام',
                'year': 2025, 'models': [model]}
        out.write_text(json.dumps(pack, ensure_ascii=False, indent=2) + '\n', encoding='utf-8')
        meta = parse_exam_model_pack(out, f'exams/09/{filename}')
        assert meta.get('section') == 'midterm', meta
        print('Wrote', out, out.stat().st_size, 'bytes')
        print('Validated:', meta)
    print('compiled unique questions:', len(used_texts))


if __name__ == '__main__':
    main()
