"""Regression checks for the source-reviewed THIRD Arabic final, P.10 only."""
import hashlib
import json
from pathlib import Path
import unittest

import build_store_catalog as catalog
import prepare_arabic_p10_final as generator

ROOT = Path(__file__).resolve().parents[1]
PATH = ROOT / "store/packs/arabic-2026-p10-final.json"
AUDIT = ROOT / "store/reviews/arabic-2026-p10-final-sources.json"


class ArabicP10FinalTest(unittest.TestCase):
    def setUp(self):
        self.pack = json.loads(PATH.read_text(encoding="utf-8"))
        self.model = self.pack["models"][0]
        self.questions = self.model["questions"]

    def test_complete_third_final_in_original_source_order(self):
        self.assertEqual(self.pack["section"], "final_exam")
        self.assertEqual(self.model["title"], "النموذج الثالث")
        self.assertEqual(self.model["source_model_label"], "P.10")
        self.assertEqual(self.model["exam_code"], "AR-2026-P10")
        self.assertEqual(self.model["question_count_from_source"], 47)
        self.assertEqual([q["number"] for q in self.questions], list(range(1, 48)))
        self.assertEqual([q["source_question_number"] for q in self.questions], list(range(1, 48)))
        self.assertEqual(len({q["id"] for q in self.questions}), 47)
        self.assertEqual([q["type"] for q in self.questions], ["true_false"] * 16 + ["multiple_choice"] * 30 + ["written_response"])

    def test_independent_transcription_of_all_46_official_keys(self):
        # Original correction table below the bubble sheet on 2026.pdf page12.
        tf = [1, 2, 1, 2, 2, 1, 2, 2, 1, 2, 1, 1, 2, 1, 1, 2]
        mc = [3, 2, 4, 4, 1, 3, 3, 2, 3, 4, 2, 3, 1, 2,
              2, 3, 3, 3, 1, 3, 3, 1, 2, 1, 2, 3, 3, 2, 3, 3]
        self.assertEqual([q["correct_option_number"] for q in self.questions], tf + mc + [None])
        for q in self.questions[:-1]:
            self.assertEqual(q["correct_answer_text"], q["options"][q["correct_option_number"] - 1]["text"])
            self.assertEqual([o["number"] for o in q["options"]], list(range(1, 3 if q["number"] <= 16 else 5)))
            self.assertEqual(q["answer_status"], "transcribed_from_answer_key")
            self.assertGreater(len(q["explanation"].split("\n\nالمصدر:")[0]), 60)

    def test_source_coordinates_and_original_point_totals(self):
        self.assertEqual(self.model["source_pdf_pages"], [10, 11])
        self.assertEqual(self.model["answer_key_pdf_page"], 12)
        self.assertEqual([q["source_pdf_page"] for q in self.questions], [10] * 28 + [11] * 19)
        self.assertEqual([q["answer_key_pdf_page"] for q in self.questions], [12] * 47)
        self.assertEqual([q["points"] for q in self.questions], [1] * 16 + [2] * 30 + [4])
        self.assertEqual(sum(q["points"] for q in self.questions), 80)
        self.assertEqual(self.model["total_points"], 80)
        self.assertEqual(self.model["auto_graded_points"], 76)

    def test_visually_transcribed_printed_folios(self):
        expected = {
            1: 103, 2: 79, 3: 88, 4: 95, 5: 50, 8: 79, 9: 44,
            10: 15, 11: 73, 12: 108, 13: 114, 14: 34, 16: 15,
            17: 128, 18: 38, 19: 17, 20: 116, 21: 29, 22: 77,
            23: 59, 24: 122, 25: 66, 26: 146, 27: 11, 28: 20,
            29: 23, 30: 80, 31: 32, 32: 14, 33: 47, 34: 61,
            35: 74, 36: 53, 37: 101, 38: 32, 39: 20, 40: 53,
            41: 44, 42: 46, 43: 118, 44: 124,
        }
        actual = {q["number"]: int(q["textbook"]["printed_page"])
                  for q in self.questions if q.get("textbook")}
        self.assertEqual(actual, expected)
        audit = json.loads(AUDIT.read_text(encoding="utf-8"))
        self.assertEqual(audit["method"], "visual_printed_folio_and_passage")
        self.assertEqual(set(audit["without_verified_textbook_page"]), {"6", "7", "15", "45", "46", "47"})
        for q in self.questions:
            if q["number"] not in expected:
                self.assertNotIn("textbook", q)
                continue
            ref = audit["references"][str(q["number"])]
            self.assertEqual(q["textbook"]["scan_page_index"], ref["pdf_page"] - 1)
            self.assertEqual(q["textbook"]["printed_page_start"], expected[q["number"]])
            self.assertEqual(q["textbook"]["printed_page_end"], expected[q["number"]])
            self.assertEqual(q["textbook"]["title"], audit["books"][ref["book"]]["title"])
            self.assertTrue(ref["passage"])

    def test_only_one_short_source_line_after_the_explanation(self):
        for q in self.questions:
            explanation = q["explanation"] or ""
            self.assertNotIn("book_page_for_explanation", q)
            for forbidden in ["PDF", "2026.pdf", "موضع السؤال الأصلي", "مفتاح الإجابة ص", "ترقيم الكتاب المطبوع"]:
                self.assertNotIn(forbidden, explanation)
            if q.get("textbook"):
                t = q["textbook"]
                self.assertEqual(explanation.split("\n\n")[-1], f"المصدر: {t['title']}، ص {t['printed_page']}.")
                self.assertEqual(explanation.count("المصدر:"), 1)
            else:
                self.assertNotIn("المصدر:", explanation)

    def test_source_wording_and_option_order_preserved(self):
        self.assertEqual(self.questions[1]["text"], "الاستثناء الناقص هو ما حذف منه (المستثنى).")
        self.assertEqual(self.questions[18]["text"], "(انتصارا لأهلنا في غزة). في الجملة السابقة مفعول:")
        self.assertEqual([o["text"] for o in self.questions[18]["options"]], ["له", "معه", "فيه", "مطلق"])
        self.assertIn("نحن اليمانين", self.questions[36]["text"])
        self.assertEqual([o["text"] for o in self.questions[24]["options"]], ["خمسة عشرة", "خمسة عشر", "خمس عشرة", "خمس عشر"])
        self.assertEqual([o["text"] for o in self.questions[25]["options"]], ["ط ا م", "ط ي م", "ط م ة", "ط م م"])
        self.assertEqual([o["text"] for o in self.questions[44]["options"]], ["استمع / والداك", "إستمع / والداك", "استمع / والديك", "إستمع / والديك"])
        self.assertEqual([o["text"] for o in self.questions[45]["options"]], [": ، ؟", ": ؛ .", "، ، .", "، ، ،"])

    def test_free_essay_keeps_both_original_topics_and_no_ready_answer(self):
        q = self.questions[-1]
        self.assertEqual(q["type"], "written_response")
        self.assertEqual(q["options"], [])
        self.assertIsNone(q["correct_option_number"])
        self.assertIsNone(q["correct_answer_text"])
        self.assertIsNone(q["explanation"])
        self.assertNotIn("model_answer_text", q)
        self.assertIn("ثمانية أسطر", q["text"])
        self.assertEqual(q["essay_requirements"]["min_lines"], 8)
        self.assertEqual(q["essay_requirements"]["review_mode"], "formal_requirements_only")
        self.assertEqual(q["essay_requirements"]["topics"], [
            "المقاطعة الاقتصادية ودورها في إفشال مشروع إبقاء الأمة الإسلامية سوقا استهلاكية لمنتجات أعدائها.",
            "أهمية الاحتفاء بالمولد النبوي الشريف على صاحبه وآله أفضل الصلاة والتسليم في ترسيخ الهوية الإيمانية.",
        ])
        for topic in q["essay_requirements"]["topics"]:
            self.assertIn(topic, q["text"])
        self.assertFalse(any("base64" in key for key in q))

    def test_catalog_registration_adds_exactly_the_third_complete_final(self):
        dest = "exams/06/" + PATH.name
        self.assertEqual(catalog.parse_exam_model_pack(PATH, dest)["section"], "final_exam")
        entries = json.loads((ROOT / "store/sources.json").read_text(encoding="utf-8"))["entries"]
        self.assertEqual(sum(e["dest"] == dest for e in entries), 1)
        labels = []
        for entry in entries:
            if entry["dest"].startswith("exams/06/arabic-2026-"):
                pack = json.loads((ROOT / "store/packs" / Path(entry["dest"]).name).read_text(encoding="utf-8"))
                if pack["section"] == "final_exam":
                    self.assertEqual(len(pack["models"][0]["questions"]), 47)
                    labels.append(pack["models"][0]["source_model_label"])
        self.assertEqual(labels, ["P.28", "P.63", "P.10", "P.2"])

    def test_generator_reproduces_reviewed_pack(self):
        self.assertEqual(generator.build_pack(), self.pack)


if __name__ == "__main__":
    unittest.main()
