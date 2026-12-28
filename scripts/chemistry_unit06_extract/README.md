# Chemistry Unit 6 — source extraction provenance

These one-off scripts extracted the Unit-6 (Biochemistry) question bank
from `google_drive/نماذج_اختبارات_الكيمياء_ثالث_ثانوي_2025م.pdf`
(24 models × 50 questions). They are kept for provenance/reproducibility;
the final bank is `store/reviews/chemistry-unit06/source-bank.jsonl`.
Paths inside refer to `/tmp` working files and the `google_drive/` PDF.

Pipeline order:

1. `decode_test.py`, `decode1.py` … `decode4.py` — crack the reversed
   token encoding of page-A text (89-glyph map) on model 1.
2. `extract_v4.py` — extract pages A (Q1–30) for all 24 models →
   `/tmp/chem_bankA.json` + `/tmp/glyphmap_v4.json`.
3. `finalize_bankA.py`, `fix_bank.py` … `fix_bank4.py`, `fix_keys.py` —
   clean glyphs and recover the 50/50 answer keys per model via
   per-model column histograms → `/tmp/chem_bankA7.json`,
   `/tmp/glyphmap_final3.json` (copied alongside).
4. `fix_allA.py`, `fix_allA2.py` — final text/option repairs.
5. `classifyA.py` — keyword-classify unit-6 candidates on page A.
6. Pages B (Q31–49) and C (Q50) of every model are image-only: they were
   rendered with pymupdf (`/tmp/chemBC/`) and read visually; the 15
   unit-6 B questions are merged in step 7. Formula-strip questions
   (TF16–20 `-NH₂`, MCQ29–30 vitamin letters, elements) were likewise
   read visually from `/tmp/chemGaps/` crops (`crop_gaps.py`).
7. `build_source_bank.py` — merge A + visual gaps + B questions, excludes,
   text repairs → `/tmp/chem_unit6_sourcebank.json` (143 occurrences →
   110 unique).
8. `dedup2.py` — semantic dedup (amino-acid stem group, H:O ratio
   variants) → `store/reviews/chemistry-unit06/source-bank.jsonl`
   (83 unique questions).

Downstream (in `scripts/` root):
`gen_chemistry_unit06_supplements.py` (textbook supplements),
`extract_chemistry_unit06_images.py` (source-image crops for
image_needed questions), `build_chemistry_unit06_pack.py` (12 packs).
