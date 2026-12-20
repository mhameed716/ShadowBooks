"""Regression checks for the second complete Arabic final, reviewed P.63."""
import json
from pathlib import Path
import unittest

import build_store_catalog as catalog
import prepare_arabic_p63_final as generator

ROOT = Path(__file__).resolve().parents[1]
PATH = ROOT / "store/packs/arabic-2026-p63-final.json"
AUDIT = ROOT / "store/reviews/arabic-2026-p63-final-sources.json"


class ArabicP63FinalTest(unittest.TestCase):
    def setUp(self):
        self.pack = json.loads(PATH.read_text(encoding="utf-8"))
        self.model = self.pack["models"][0]
        self.questions = self.model["questions"]

    def test_second_complete_final_and_source_order(self):
        self.assertEqual(self.pack["section"], "final_exam")
        self.assertEqual(self.model["title"], "النموذج الثاني")
        self.assertEqual(self.model["source_model_label"], "P.63")
        self.assertEqual(self.model["exam_code"], "AR-2026-P63")
        self.assertEqual(self.model["question_count_from_source"], 47)
        self.assertEqual([q["number"] for q in self.questions], list(range(1, 48)))
        self.assertEqual([q["source_question_number"] for q in self.questions], list(range(1, 48)))
        self.assertEqual(len({q["id"] for q in self.questions}), 47)
        self.assertEqual([q["type"] for q in self.questions], ["true_false"] * 16 + ["multiple_choice"] * 30 + ["written_response"])

    def test_independently_transcribed_answer_table(self):
        # Read from the bottom table of the original PDF page 9, not inferred.
        tf = [2, 1, 1, 2, 2, 1, 1, 1, 2, 2, 1, 2, 1, 2, 2, 1]
        mc = [3, 3, 3, 3, 4, 4, 3, 2, 1, 4, 1, 3, 1, 4,
              4, 2, 3, 4, 4, 4, 3, 1, 2, 3, 4, 4, 2, 2, 4, 4]
        self.assertEqual([q["correct_option_number"] for q in self.questions], tf + mc + [None])
        for q in self.questions[:-1]:
            count = 2 if q["number"] <= 16 else 4
            self.assertEqual([o["number"] for o in q["options"]], list(range(1, count + 1)))
            self.assertEqual(q["correct_answer_text"], q["options"][q["correct_option_number"] - 1]["text"])
            self.assertEqual(q["answer_status"], "transcribed_from_answer_key")
            self.assertGreater(len((q["explanation"] or "").split("\n\nالمصدر:")[0]), 60)

    def test_source_pages_and_points(self):
        self.assertEqual(self.model["source_pdf_pages"], [7, 8])
        self.assertEqual(self.model["answer_key_pdf_page"], 9)
        self.assertEqual([q["source_pdf_page"] for q in self.questions], [7] * 28 + [8] * 19)
        self.assertEqual([q["answer_key_pdf_page"] for q in self.questions], [9] * 47)
        self.assertEqual([q["points"] for q in self.questions], [1] * 16 + [2] * 30 + [4])
        self.assertEqual(sum(q["points"] for q in self.questions), 80)
        self.assertEqual(self.model["total_points"], 80)
        self.assertEqual(self.model["auto_graded_points"], 76)

    def test_visually_read_printed_folios_not_scan_arithmetic(self):
        expected = {
            1: 127, 2: 78, 3: 86, 4: 95, 5: 49, 8: 79, 9: 52,
            10: 72, 11: 32, 12: 106, 13: 112, 14: 32, 16: 14,
            17: 128, 18: 38, 19: 25, 20: 115, 21: 29, 22: 77,
            23: 59, 24: 104, 25: 66, 26: 148, 27: 10, 28: 20,
            29: 23, 30: 80, 31: 45, 32: 14, 33: 101, 34: 61,
            35: 75, 36: 53, 37: 33, 38: 31, 39: 19, 40: 52,
            41: 38, 42: 46, 43: 119, 44: 124,
        }
        self.assertEqual({q["number"]: int(q["textbook"]["printed_page"])
                          for q in self.questions if q.get("textbook")}, expected)
        audit = json.loads(AUDIT.read_text(encoding="utf-8"))
        self.assertEqual(audit["method"], "visual_printed_folio_and_passage")
        for q in self.questions:
            if q["number"] not in expected:
                self.assertIn(str(q["number"]), audit["without_verified_textbook_page"])
                self.assertNotIn("textbook", q)
                continue
            ref = audit["references"][str(q["number"])]
            self.assertEqual(q["textbook"]["scan_page_index"], ref["pdf_page"] - 1)
            self.assertEqual(q["textbook"]["printed_page_start"], expected[q["number"]])
            self.assertEqual(q["textbook"]["printed_page_end"], expected[q["number"]])
            self.assertTrue(ref["passage"])

    def test_short_citation_after_explanation_only(self):
        for q in self.questions:
            self.assertNotIn("book_page_for_explanation", q)
            for forbidden in ["2026.pdf", "PDF", "مفتاح الإجابة ص", "موضع السؤال الأصلي", "ترقيم الكتاب المطبوع"]:
                self.assertNotIn(forbidden, (q["explanation"] or ""))
            if q.get("textbook"):
                t = q["textbook"]
                self.assertEqual((q["explanation"] or "").split("\n\n")[-1], f"المصدر: {t['title']}، ص {t['printed_page']}.")
                self.assertEqual((q["explanation"] or "").count("المصدر:"), 1)
            else:
                self.assertNotIn("المصدر:", (q["explanation"] or ""))

    def test_unusual_source_options_not_silently_rewritten(self):
        self.assertEqual([o["text"] for o in self.questions[21]["options"]], ["إلا", "ما عدا", "ما حاشا", "سوى"])
        self.assertEqual([o["text"] for o in self.questions[25]["options"]], ["ي ؤ د", "أ د د", "أ د ه", "أ و د"])
        self.assertEqual(self.questions[43]["options"][0]["text"], "حقائق العلمية")
        self.assertEqual([o["text"] for o in self.questions[44]["options"]], ["إهتم/ والداك", "إهتم/ والديك", "اهتم/ والداك", "اهتم/ والديك"])
        self.assertEqual([o["text"] for o in self.questions[45]["options"]], ["، ، ،", "؟ ؛ .", "، ؟ .", "، ؛ ."])
        self.assertIn("وَلَا يَئُودُهُ", self.questions[25]["text"])

    def test_expression_both_topics_no_automatic_answer(self):
        q = self.questions[-1]
        self.assertIn("ثمانية أسطر", q["text"])
        self.assertIn("الجهاد في سبيل الله باب من أبواب الجنة، فتحه الله تعالى لخاصة أوليائه", q["text"])
        self.assertIn("بر الوالدين وأثره في حياة الإنسان", q["text"])
        self.assertEqual(q["options"], [])
        self.assertIsNone(q["correct_option_number"])
        self.assertIsNone(q["correct_answer_text"])
        self.assertEqual(q["points"], 4)
        self.assertIsNone(q["explanation"])
        self.assertNotIn("model_answer_text", q)
        self.assertEqual(q["essay_requirements"]["min_lines"], 8)
        self.assertEqual(q["essay_requirements"]["review_mode"], "formal_requirements_only")
        self.assertEqual(len(q["essay_requirements"]["topics"]), 2)
        self.assertFalse(any("base64" in key for key in q))

    def test_pack_schema_catalog_registration_and_existing_final(self):
        dest = "exams/06/" + PATH.name
        metadata = catalog.parse_exam_model_pack(PATH, dest)
        self.assertEqual(metadata["section"], "final_exam")
        sources = json.loads((ROOT / "store/sources.json").read_text(encoding="utf-8"))["entries"]
        self.assertEqual(sum(e["dest"] == dest for e in sources), 1)
        self.assertEqual(sum(e["dest"] == "exams/06/arabic-2026-p28-final.json" for e in sources), 1)
        finals = []
        for e in sources:
            if e["dest"].startswith("exams/06/arabic-2026-"):
                pack = json.loads((ROOT / "store/packs" / Path(e["dest"]).name).read_text(encoding="utf-8"))
                if pack["section"] == "final_exam":
                    finals.append(pack["models"][0]["source_model_label"])
        self.assertEqual(finals, ["P.28", "P.63", "P.10", "P.2"])

    def test_generator_reproduces_reviewed_pack(self):
        self.assertEqual(generator.build_pack(), self.pack)


if __name__ == "__main__":
    unittest.main()
