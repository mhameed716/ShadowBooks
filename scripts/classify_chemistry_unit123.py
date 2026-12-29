#!/usr/bin/env python3
"""Classify remaining 2025 Chem-model bank questions into Units 1-3 buckets.

Input : store/reviews/chemistry-unit123/remaining.json (bank questions not
        used by Units 4/5/6, assembled from chemistry-unit45/unclassified.json
        minus source-bank-u4/u5 texts).
Output: source-bank-u{1,2,3}.jsonl in store/reviews/chemistry-unit123/ with
        the same row shape as source-bank-u4/u5.jsonl.

Curated (model, question) -> bucket tables from a full manual read of the
keyword candidates plus the leftover pool. OCR garbles are restored where
the intended text is unambiguous (subshell letters d/f rendered as G/I by
extraction, group labels (A)/(B), broken percentages, امنود -> المصعد).
Hopelessly garbled items (empty texts, truncated stems) and variants of
already-used Unit 4/5/6 questions are dropped.
"""
import json
import re
from pathlib import Path

ROOT = Path(__file__).resolve().parent.parent
REVIEW = ROOT / 'store' / 'reviews' / 'chemistry-unit123'

U1 = {
    'position_properties': [(1, 1), (3, 1), (5, 1), (6, 1), (8, 1), (13, 1),
                            (18, 1), (21, 1), (11, 1), (14, 1), (19, 1), (20, 1),
                            (9, 21), (18, 21)],
    'electronic_structure': [(10, 1), (12, 1), (15, 1),
                             (11, 21), (12, 21), (22, 21), (24, 21), (4, 21),
                             (5, 21), (14, 21), (15, 21), (17, 21)],
    'iron_extraction': [(1, 2), (3, 2), (3, 3), (5, 2), (6, 3), (7, 2), (7, 3),
                        (8, 2), (9, 2), (10, 3), (13, 2), (15, 2), (17, 2),
                        (18, 3), (19, 2), (19, 3), (20, 2), (10, 2)],
    'iron_properties': [(6, 22), (7, 22)],
}
U2 = {
    'energy_forms': [(1, 21), (2, 22), (5, 22), (8, 22), (9, 22), (10, 21),
                     (16, 10), (18, 22), (19, 21)],
    'specific_heat': [(2, 4), (1, 6), (3, 6), (5, 5), (6, 7), (9, 6), (10, 7),
                      (11, 4), (12, 4), (13, 6), (15, 5), (17, 6), (18, 6),
                      (19, 6), (21, 4), (23, 5), (24, 4), (4, 5)],
    'reaction_enthalpy': [(1, 3), (6, 4), (7, 4), (10, 4), (13, 3), (20, 3),
                          (4, 23), (5, 23), (7, 24), (20, 23)],
    'thermal_changes': [(1, 4), (2, 2), (6, 5), (11, 2), (12, 2), (15, 3),
                        (7, 5), (14, 3), (4, 3), (5, 3),
                        (1, 5), (2, 3), (6, 6), (8, 4), (11, 3), (15, 4),
                        (18, 5), (19, 5), (21, 3),
                        (3, 5), (7, 6), (13, 5), (16, 2), (17, 5), (12, 3),
                        (9, 5), (10, 6), (20, 5), (14, 4)],
    'formation_heat': [],
    'hess_law': [(1, 7), (6, 8), (7, 8), (11, 5), (24, 5),
                 (2, 5), (4, 6), (9, 7), (10, 8), (13, 7), (14, 6), (21, 5)],
}
U3 = {
    'redox_concepts': [(1, 8), (2, 6), (3, 8), (4, 7), (6, 9), (7, 9), (10, 9),
                       (16, 5), (17, 8), (23, 7), (24, 6),
                       (5, 6), (8, 7), (13, 8)],
    'galvanic_cells': [(1, 9), (1, 10), (2, 7), (3, 9), (5, 8), (6, 11), (9, 9),
                       (10, 10), (11, 8), (13, 9), (13, 10), (16, 6),
                       (18, 9), (21, 7)],
    'electrochemical_series': [(9, 10), (16, 7), (19, 10), (22, 9)],
    'galvanic_applications': [(2, 23), (4, 24), (14, 23), (17, 9), (6, 10),
                              (15, 9), (7, 10), (11, 7), (12, 8), (14, 9),
                              (18, 11)],
    'electrolysis': [(1, 12), (2, 9), (2, 10), (1, 11), (3, 12), (4, 9), (4, 10),
                     (4, 11), (5, 9), (5, 10), (6, 12), (7, 12), (7, 13),
                     (8, 10), (8, 11), (9, 11), (9, 12), (10, 11), (10, 12),
                     (10, 13), (11, 10), (12, 9), (13, 12), (14, 10), (16, 8),
                     (16, 9), (17, 11), (18, 10), (18, 12), (19, 12), (20, 11),
                     (21, 8), (21, 9), (21, 10), (22, 7), (22, 8), (22, 10),
                     (23, 11), (24, 9), (24, 8), (3, 10)],
    'corrosion': [(2, 21)],
}

FIXES = [
    ('المستوى الفرعي G4', 'المستوى الفرعي (4d)'),
    ('المستوى الفرعي G3', 'المستوى الفرعي (3d)'),
    ('الفرعي )G5(', 'الفرعي (5d)'),
    ('المستوى الفرعي I5', 'المستوى الفرعي (5f)'),
    ('المستوى الفرعي I4', 'المستوى الفرعي (4f)'),
    ('مستوى فرعي G أو I', 'مستوى فرعي (d) أو (f)'),
    ('غلاف فرعي G', 'غلاف فرعي (d)'),
    ('السلسلة G', 'السلسلة (d)'),
    ('الفرعي I5', 'الفرعي (5f)'),
    ('الفرعي I4', 'الفرعي (4f)'),
    ('الفرعي G', 'الفرعي (d)'),
    (')G4(', '(4d)'),
    (')$( ', '(A) و(B) '),
    ('امنود', 'المصعد'),
    ('04 ± 07 ْ', '40 - 70%'),
    ('54 ± 05 ْ', '45 - 50%'),
    ('عجينة من )H2. ± Q=(', 'عجينة من مسحوق الخارصين وهيدروكسيد البوتاسيوم'),
    (')خارصين ± كربون(', '(خارصين - كربون)'),
]


# MCQ option lists destroyed by glyph extraction, reconstructed from the
# answer key + question semantics (each reconstruction is forced by the key):
OPTION_FIXES = {
    (11, 21): ['3d', '4d', '5d', '6d'],
    (12, 21): ['3d', '4d', '5d', '6d'],
    (22, 21): ['3d', '4d', '5d', '6d'],
    (24, 21): ['3d', '4d', '5d', '6d'],
    (5, 21): ['5d', '6d', '4f', '5f'],
    (5, 23): ['(s)', '(l)', '(g)', '(aq)'],
    (7, 24): ['(s)', '(l)', '(g)', '(aq)'],
    (20, 23): ['(s)', '(l)', '(g)', '(aq)'],
}


def norm(text):
    t = re.sub(r'\.{2,}', '', text)
    t = re.sub(r'\s+', ' ', t).strip()
    return t


def main():
    bank = {(q['model'], q['n']): q
            for q in json.loads((REVIEW / 'remaining.json').read_text(encoding='utf-8'))}
    for unit, table in (('u1', U1), ('u2', U2), ('u3', U3)):
        rows, seen = [], set()
        for bucket, pairs in table.items():
            for mno, n in pairs:
                q = bank[(mno, n)]
                text = q['text'].strip()
                assert text, f'empty text m{mno}-q{n}'
                for bad, good in FIXES:
                    if bad in text:
                        text = text.replace(bad, good)
                key = norm(text)
                if key in seen:
                    print(f'  SKIP duplicate m{mno}-q{n}: {text[:60]}')
                    continue
                seen.add(key)
                if q['type'] == 'tf':
                    assert q['correct'] in (1, 2), (mno, n, q['correct'])
                    opts, typ = ['صح', 'خطأ'], 'true_false'
                else:
                    opts = OPTION_FIXES.get((mno, n)) or [o.strip() for o in q['options']
                            if isinstance(o, str) and o.strip()]
                    assert len(opts) == 4 and len(set(opts)) == 4, (mno, n, opts)
                    assert q['correct'] in (1, 2, 3, 4), (mno, n, q['correct'])
                    typ = 'multiple_choice'
                rows.append({'source_model': mno, 'source_q': n, 'type': typ,
                             'text': text, 'options': opts, 'correct': q['correct'],
                             'bucket': bucket, 'source': 'A',
                             'image_needed': False, 'image_reason': ''})
        out = REVIEW / f'source-bank-{unit}.jsonl'
        out.write_text(''.join(json.dumps(r, ensure_ascii=False) + '\n' for r in rows),
                       encoding='utf-8')
        from collections import Counter
        print(unit, len(rows), dict(sorted(Counter((r['bucket'], r['type']) for r in rows).items())))
        leftover_garble = [r['text'] for r in rows if re.search(r'[Għµ±&]', r['text'])]
        for t in leftover_garble:
            print('  GARBLE?:', t[:80])


if __name__ == '__main__':
    main()
