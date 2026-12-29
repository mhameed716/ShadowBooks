#!/usr/bin/env python3
"""Classify unclassified 2025 Chem-model bank questions into Unit 4
(Nuclear Energy and Reactions) and Unit 5 (Organic Nitrogen Compounds)
buckets, mirroring the Unit 6 extraction pipeline.

Input : store/reviews/chemistry-unit45/unclassified.json (assembled from
        scripts/chemistry_unit06_extract/chem_bankA7.json minus the 83
        Unit-6 items already used).
Output: source-bank-u4.jsonl / source-bank-u5.jsonl with the same row
        shape as store/reviews/chemistry-unit06/source-bank.jsonl
        (source_model, source_q, type, text, options, correct, bucket,
        source, image_needed, image_reason).

Dedup: question texts are normalized (dot leaders and spacing removed);
the curated representative list below keeps only one source item per
distinct text. A few OCR garbles visible in the extracted `text` are
restored (الصفات امتية -> الآتية, جسميات -> جسيمات). The hopelessly
garbled TF item "H22&" (in models 5/14/21) is dropped rather than guessed.
Questions about the bomb calorimeter (heat of combustion, Unit 1
thermochemistry) are not Unit 4 and are excluded.
"""
import json
import re
from pathlib import Path

ROOT = Path(__file__).resolve().parent.parent
REVIEW = ROOT / 'store' / 'reviews' / 'chemistry-unit45'

# (model, question) -> bucket. One representative per distinct text.
U4 = {
    'nuclear_equations': [(1, 13), (4, 12), (7, 14), (8, 12), (9, 13), (10, 14),
                          (12, 11), (14, 12), (15, 12), (18, 13), (19, 13),
                          (21, 11), (22, 11)],
    'binding_energy': [(11, 13), (24, 13)],
    'nucleus_stability': [(1, 15), (2, 13)],
    'radiation_decay': [(1, 24), (2, 24), (3, 24), (4, 25), (5, 24), (7, 25),
                        (13, 23), (16, 23), (18, 23), (19, 22), (20, 24)],
    'fission_fusion': [(1, 14), (2, 12), (3, 14), (5, 12), (6, 15), (14, 13),
                       (1, 25), (2, 25), (3, 25), (4, 26), (6, 25), (7, 26),
                       (8, 25), (9, 24), (10, 23), (13, 24), (14, 24), (15, 24),
                       (21, 24), (22, 24)],
}
U5 = {
    'amines_intro': [(5, 14), (23, 15)],
    'amines_reactions': [(1, 16), (3, 17), (10, 17), (14, 15), (22, 14),
                         (3, 26), (4, 27), (9, 25), (15, 25), (16, 25),
                         (17, 25), (19, 24), (23, 25)],
    'amides_nitriles': [(4, 16), (7, 18), (11, 15), (20, 16),
                        (1, 26), (6, 26), (7, 27), (10, 24), (11, 26),
                        (14, 25), (21, 25), (22, 25)],
    'amino_acids_intro': [(10, 18), (15, 16), (1, 27)],
    'amino_reactions': [(1, 17), (2, 27), (8, 27), (13, 25), (14, 26),
                        (20, 26), (22, 26)],
}

FIXES = [('الصفات امتية', 'الصفات الآتية'), ('جسميات ألفا', 'جسيمات ألفا')]


def norm(text):
    t = re.sub(r'\.{2,}', '', text)
    t = re.sub(r'\s+', ' ', t).strip()
    return t


def main():
    bank = {(q['model'], q['n']): q
            for q in json.loads((REVIEW / 'unclassified.json').read_text(encoding='utf-8'))}
    for unit, table in (('u4', U4), ('u5', U5)):
        rows, seen = [], set()
        for bucket, pairs in table.items():
            for mno, n in pairs:
                q = bank[(mno, n)]
                text = q['text']
                for bad, good in FIXES:
                    text = text.replace(bad, good)
                key = norm(text)
                assert key not in seen, f'duplicate text for m{mno}-q{n}: {text}'
                seen.add(key)
                if q['type'] == 'tf':
                    assert q['correct'] in (1, 2), (mno, n, q['correct'])
                    opts, typ = ['صح', 'خطأ'], 'true_false'
                else:
                    opts = [o.strip() for o in q['options']
                            if isinstance(o, str) and o.strip()]
                    assert len(opts) == 4, (mno, n, opts)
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
        print(unit, len(rows), dict(Counter((r['bucket'], r['type']) for r in rows)))


if __name__ == '__main__':
    main()
