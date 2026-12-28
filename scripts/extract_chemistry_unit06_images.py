#!/usr/bin/env python3
"""Crop question strips from the Chemistry 2025 models PDF for the
Unit-6 (Biochemistry) questions whose source-bank rows are flagged
image_needed (chemical equations/formulas and vitamin-letter options
that were unclear in text extraction). Mirrors the physics packs:
the strip PNG is attached to the question as image_data_base64.

Run with the venv that has pymupdf:  /tmp/pdfvenv/bin/python scripts/extract_chemistry_unit06_images.py
Output: store/reviews/chemistry-unit06/images.json  {mXX-qYY: {image_mime_type, image_data_base64}}
        /tmp/chemImg/crops/*.png  (verification strips)
"""
import base64, io, json
from pathlib import Path
import fitz  # pymupdf

ROOT = Path(__file__).resolve().parent.parent
PDF = ROOT / 'google_drive' / 'نماذج_اختبارات_الكيمياء_ثالث_ثانوي_2025م.pdf'
OUT = ROOT / 'store' / 'reviews' / 'chemistry-unit06' / 'images.json'
CROP_DIR = Path('/tmp/chemImg/crops')

# (key, model, page_kind, y0_frac, y1_frac)  -- bands eyeballed from 200dpi renders
TARGETS = [
    # bands verified visually against question numbers printed at strip right edge.
    # TF cells (raw grid lines): q14=0.416-0.437, q16=0.458-0.478, q17=0.478-0.499, q20=0.540-0.561
    # MCQ cells: q26=0.777-0.816 (stem+options), q29=0.894-0.932, q30=0.932-0.971; B q49=0.840-0.879
    ('m02-q14', 2, 'A', 0.4145, 0.4385),
    ('m02-q20', 2, 'A', 0.5385, 0.5625),
    ('m02-q30', 2, 'A', 0.9305, 0.9725),
    ('m03-q30', 3, 'A', 0.9305, 0.9725),
    ('m05-q16', 5, 'A', 0.4565, 0.4795),
    ('m09-q26', 9, 'A', 0.7755, 0.8175),
    ('m09-q29', 9, 'A', 0.8925, 0.9335),
    ('m13-q20', 13, 'A', 0.5385, 0.5625),
    ('m13-q29', 13, 'A', 0.8925, 0.9335),
    ('m14-q17', 14, 'A', 0.4765, 0.5005),
    ('m22-q20', 22, 'A', 0.5385, 0.5625),
    ('m23-q20', 23, 'A', 0.5385, 0.5625),
    ('m17-q49', 17, 'B', 0.8385, 0.8805),
]
def page_index(model, kind):
    return 5 + 4 * (model - 1) + (0 if kind == 'A' else 1)  # 0-based

def main():
    CROP_DIR.mkdir(parents=True, exist_ok=True)
    doc = fitz.open(PDF)
    images = {}
    for key, model, kind, y0, y1 in TARGETS:
        page = doc[page_index(model, kind)]
        r = page.rect
        clip = fitz.Rect(r.width * 0.030, r.height * y0, r.width * 0.992, r.height * y1)
        pix = page.get_pixmap(dpi=250, clip=clip)
        png = pix.tobytes('png')
        (CROP_DIR / f'{key}.png').write_bytes(png)
        images[key] = {'image_mime_type': 'image/png',
                       'image_data_base64': base64.b64encode(png).decode('ascii')}
        print(key, pix.width, 'x', pix.height, len(png), 'bytes')
    OUT.write_text(json.dumps(images, ensure_ascii=False, indent=1) + '\n', encoding='utf-8')
    print('wrote', OUT, OUT.stat().st_size)

if __name__ == '__main__':
    main()
