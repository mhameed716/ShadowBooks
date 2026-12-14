"""Source-order and answer-sheet regression tests for complete Arabic P.28."""
import json
from pathlib import Path
import unittest

import build_store_catalog as catalog

ROOT = Path(__file__).resolve().parents[1]
PATH = ROOT / "store/packs/arabic-2026-p28-final.json"


class ArabicP28FinalTest(unittest.TestCase):
    def setUp(self):
        self.pack = json.loads(PATH.read_text(encoding="utf-8"))
        self.model = self.pack["models"][0]
        self.questions = self.model["questions"]

    def test_complete_paper_in_original_order(self):
        self.assertEqual(self.pack["section"], "final_exam")
        self.assertEqual(self.model["title"], "النموذج الأول")
        self.assertEqual(len(self.questions), 47)
        self.assertEqual([q["number"] for q in self.questions], list(range(1, 48)))
        self.assertEqual([q["source_question_number"] for q in self.questions], list(range(1, 48)))
        self.assertEqual([q["type"] for q in self.questions], ["true_false"] * 16 + ["multiple_choice"] * 30 + ["written_response"])
        self.assertEqual(len({q["id"] for q in self.questions}), 47)

    def test_official_answer_sheet(self):
        # Independently transcribed from the printed table on source PDF page 6.
        tf = [2, 1, 2, 2, 1, 2, 1, 1, 1, 2, 2, 1, 1, 1, 2, 1]
        mc = [4, 3, 4, 3, 2, 4, 3, 3, 1, 3, 2, 2, 2, 4, 3, 2, 1, 3, 3, 1, 1, 3, 3, 1, 3, 4, 3, 4, 3, 3]
        self.assertEqual([q["correct_option_number"] for q in self.questions], tf + mc + [None])
        for q in self.questions[:-1]:
            self.assertEqual(q["correct_answer_text"], q["options"][q["correct_option_number"] - 1]["text"])
            self.assertTrue(q["explanation"])

    def test_correct_source_coordinates(self):
        self.assertEqual(self.model["source_pdf_pages"], [3, 4, 5])
        for q in self.questions:
            n = q["number"]
            self.assertEqual(q["source_pdf_page"], 3 if n <= 27 else (4 if n <= 46 else 5))
            self.assertEqual(q["answer_key_pdf_page"], 6)
            self.assertNotIn("صفحة النموذج 39", q["explanation"])
            self.assertNotIn("2026.pdf", q["explanation"])
            self.assertNotIn("موضع السؤال الأصلي", q["explanation"])
            self.assertNotIn("مفتاح الإجابة ص", q["explanation"])
            self.assertNotIn("ترقيم الكتاب المطبوع", q["explanation"])
            self.assertNotIn("book_page_for_explanation", q)
            if q.get("textbook"):
                page = q["textbook"]["printed_page"]
                self.assertTrue(page.isdigit())
                self.assertEqual(q["explanation"].split("\n\n")[-1], f"المصدر: {q['textbook']['title']}، ص {page}.")
                self.assertEqual(q["explanation"].count("المصدر:"), 1)
            else:
                self.assertNotIn("المصدر:", q["explanation"])

    def test_written_question_is_complete_and_not_auto_keyed(self):
        q = self.questions[-1]
        self.assertIn("ثمانية أسطر", q["text"])
        self.assertIn("تفاعل الشعب اليمني مع قضايا الأمة دليل على الأصالة والشجاعة", q["text"])
        self.assertIn("دور المعلم في بناء الأجيال والأوطان", q["text"])
        self.assertFalse(q["options"])
        self.assertIsNone(q["correct_option_number"])
        self.assertIsNone(q["correct_answer_text"])
        self.assertEqual(q["points"], 4)
        self.assertNotIn("image_data_base64", q)
        self.assertIn("استرشادي", q["explanation"])
        self.assertIn("ليس", q["explanation"])

    def test_points_follow_paper_instructions(self):
        self.assertEqual([q["points"] for q in self.questions], [1] * 16 + [2] * 30 + [4])
        self.assertEqual(sum(q["points"] for q in self.questions), 80)
        self.assertEqual(self.model["auto_graded_points"], 76)
        self.assertEqual(self.model["total_points"], 80)

    def test_store_metadata_and_single_complete_final(self):
        dest = "exams/06/" + PATH.name
        metadata = catalog.parse_exam_model_pack(PATH, dest)
        self.assertEqual(metadata["section"], "final_exam")
        sources = json.loads((ROOT / "store/sources.json").read_text(encoding="utf-8"))["entries"]
        self.assertEqual(sum(e["dest"] == dest for e in sources), 1)
        for entry in sources:
            if "arabic-2026-p28-" in entry["dest"]:
                p = json.loads((ROOT / "store/packs" / Path(entry["dest"]).name).read_text(encoding="utf-8"))
                if p.get("section") == "final_exam":
                    self.assertEqual(len(p["models"][0]["questions"]), 47)

    def test_exam_wording_not_silently_corrected(self):
        self.assertIn("حللا فواضلها", self.questions[31]["text"])
        self.assertIn("النصر......... الشهادة", self.questions[19]["text"])
        self.assertEqual([o["text"] for o in self.questions[44]["options"]], ["إرحم / الآخرين", "إرحم / الآخرون", "ارحم / الآخرين", "ارحم / الآخرون"])
        self.assertEqual([o["text"] for o in self.questions[45]["options"]], [": ؛ ،", "- - :", ": ؟ !", "، ، ؛"])


if __name__ == "__main__":
    unittest.main()
