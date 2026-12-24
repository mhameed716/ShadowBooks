#!/usr/bin/env python3
"""Focused tests for the Hadith part 1+2 merge (scripts/merge_hadith_parts.py)."""
from __future__ import annotations

import sys
import tempfile
import unittest
from pathlib import Path

ROOT = Path(__file__).resolve().parents[1]
sys.path.insert(0, str(ROOT / "scripts"))
import merge_hadith_parts as merger  # noqa: E402
import pymupdf as fitz  # noqa: E402


def make_pdf(path: Path, pages: list[str]) -> None:
    doc = fitz.open()
    for text in pages:
        page = doc.new_page(width=300, height=400)
        page.insert_text((40, 80), text)
    doc.save(path, no_new_id=True, reproducible=True)
    doc.close()


class MergeHadithPartsTest(unittest.TestCase):
    def test_merge_skips_part2_front_pages_and_keeps_order(self):
        with tempfile.TemporaryDirectory() as temporary:
            base = Path(temporary)
            part1 = base / "part1.pdf"
            part2 = base / "part2.pdf"
            merged = base / "merged.pdf"
            make_pdf(part1, ["cover", "LESSON5"])
            make_pdf(part2, ["second cover", "promo", "LESSON6", "end"])

            result = merger.merge_pdfs(
                part1, part2, merged,
                expected_part1_pages=2, expected_part2_pages=4,
                skip_part2_front_pages=2,
            )

            self.assertEqual(4, result["merged_pages"])
            doc = fitz.open(merged)
            try:
                texts = [doc[i].get_text() for i in range(doc.page_count)]
            finally:
                doc.close()
            self.assertIn("cover", texts[0])
            self.assertIn("LESSON5", texts[1])
            self.assertIn("LESSON6", texts[2])
            self.assertIn("end", texts[3])
            self.assertNotIn("second cover", "".join(texts))
            self.assertNotIn("promo", "".join(texts))

    def test_boundary_text_status_reads_real_text_when_present(self):
        with tempfile.TemporaryDirectory() as temporary:
            base = Path(temporary)
            part1 = base / "part1.pdf"
            part2 = base / "part2.pdf"
            make_pdf(part1, ["LESSON5"])
            make_pdf(part2, ["cover", "promo", "LESSON6"])

            # The synthetic pages use Latin stand-ins for the Arabic lesson
            # titles because PyMuPDF's base font has no Arabic glyphs, so the
            # needles are passed explicitly here; production uses the Arabic
            # defaults.
            status = merger.boundary_text_status(
                part1, part2,
                lesson5_text="LESSON5", lesson6_text="LESSON6",
            )

            self.assertIs(status["part1_last_pages_contain_lesson5"], True)
            self.assertIs(status["part2_first_pages_contain_lesson6"], True)

    def test_page_count_mismatch_fails_closed(self):
        with tempfile.TemporaryDirectory() as temporary:
            base = Path(temporary)
            part1 = base / "part1.pdf"
            part2 = base / "part2.pdf"
            make_pdf(part1, ["only one page"])
            make_pdf(part2, ["cover", "promo", "LESSON6"])
            with self.assertRaisesRegex(ValueError, "Part 1 page count"):
                merger.merge_pdfs(
                    part1, part2, base / "merged.pdf",
                    expected_part1_pages=2, expected_part2_pages=3,
                    skip_part2_front_pages=2,
                )

    def test_sha_pin_mismatch_fails_closed(self):
        with tempfile.TemporaryDirectory() as temporary:
            base = Path(temporary)
            part1 = base / "part1.pdf"
            make_pdf(part1, ["page"])
            with self.assertRaisesRegex(ValueError, "SHA-256 differs"):
                merger.verify_source(
                    part1, expected_sha256="0" * 64,
                    expected_pages=1, label="Hadith part 1",
                )

    def test_pinned_real_sources_match_expected_constants(self):
        # The constants must describe the files currently published in the
        # store (assets of books/hadith-part-1.pdf and -part-2.pdf).
        self.assertEqual(41, merger.EXPECTED_PART1_PAGES)
        self.assertEqual(34, merger.EXPECTED_PART2_PAGES)
        self.assertEqual(73, merger.EXPECTED_MERGED_PAGES)
        self.assertEqual(2, merger.PART2_FIRST_INCLUDED_INDEX)
        self.assertEqual(64, len(merger.PART1_SHA256))
        self.assertEqual(64, len(merger.PART2_SHA256))
        self.assertEqual(64, len(merger.MERGED_SHA256))


if __name__ == "__main__":
    unittest.main()
