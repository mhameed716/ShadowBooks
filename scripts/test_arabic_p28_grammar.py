"""Regression checks for the first reviewed, page-referenced Arabic grammar model."""
import json
from pathlib import Path
import unittest

import build_store_catalog as catalog
import prepare_arabic_p28_grammar as prepare

ROOT = Path(__file__).resolve().parents[1]


def pack(suffix=""):
    return json.loads((ROOT / "store/packs" / f"{prepare.SLUG}{suffix}.json").read_text(encoding="utf-8"))


class ArabicP28GrammarTest(unittest.TestCase):
    def test_store_validation_and_registration(self):
        sources = json.loads((ROOT / "store/sources.json").read_text(encoding="utf-8"))
        dests = [e["dest"] for e in sources["entries"]]
        for suffix in ("", "-half1", "-half2", "-midterm"):
            name = f"{prepare.SLUG}{suffix}.json"
            dest = f"exams/06/{name}"
            self.assertEqual(dests.count(dest), 1)
            metadata = catalog.parse_exam_model_pack(ROOT / "store/packs" / name, dest)
            self.assertEqual(metadata["section"], pack(suffix)["section"])

    def test_halves_are_disjoint_and_cover_final(self):
        def keys(suffix):
            return {q["source_question_number"] for q in pack(suffix)["models"][0]["questions"]}
        self.assertFalse(keys("-half1") & keys("-half2"))
        self.assertEqual(keys("-half1") | keys("-half2"), keys(""))
        self.assertEqual(keys("-midterm"), keys("-half1"))
        self.assertEqual(len(keys("-half1")), 9)
        self.assertEqual(len(keys("-half2")), 6)
        self.assertEqual(pack()["section"], "grammar_all")
        self.assertEqual(pack("-midterm")["section"], "midterm")

    def test_printed_page_boundary_and_references(self):
        for suffix in ("", "-half1", "-half2", "-midterm"):
            for q in pack(suffix)["models"][0]["questions"]:
                ref = q["textbook"]
                first, last = ref["printed_page_start"], ref["printed_page_end"]
                self.assertLessEqual(first, last)
                self.assertEqual(q["book_page_for_explanation"], first)
                self.assertIn("المصدر: النحو والصرف", q["explanation"])
                self.assertIn(ref["printed_page"], q["explanation"])
                self.assertEqual(q["explanation"].count("المصدر:"), 1)
                self.assertEqual(q["curriculum_half"], 1 if last <= 98 else 2)
                if suffix in ("-half1", "-midterm"):
                    self.assertLessEqual(last, 98)
                elif suffix == "-half2":
                    self.assertGreaterEqual(first, 99)

    def test_question_content_and_answer_keys_preserved_in_extracts(self):
        original = {q["source_question_number"]: q for q in pack()["models"][0]["questions"]}
        fields = ("text", "options", "type", "points", "correct_option_number", "correct_answer_text", "source_pdf_page", "answer_key_pdf_page", "explanation", "textbook")
        for suffix in ("-half1", "-half2", "-midterm"):
            model = pack(suffix)["models"][0]
            self.assertEqual([q["number"] for q in model["questions"]], list(range(1, len(model["questions"]) + 1)))
            for q in model["questions"]:
                for field in fields:
                    self.assertEqual(q.get(field), original[q["source_question_number"]].get(field))

    def test_counts_points_and_ids(self):
        ids = set()
        for suffix, count, points in (("", 15, 25), ("-half1", 9, 15), ("-half2", 6, 10), ("-midterm", 9, 15)):
            model = pack(suffix)["models"][0]
            self.assertNotIn(model["id"], ids)
            ids.add(model["id"])
            self.assertEqual(len(model["questions"]), count)
            self.assertEqual(model["question_count_from_source"], count)
            self.assertEqual(model["total_points"], points)
            self.assertEqual(model["auto_graded_points"], points)
            self.assertEqual(sum(q["points"] for q in model["questions"]), points)


if __name__ == "__main__":
    unittest.main()
