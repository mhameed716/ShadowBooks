"""Regression tests for the PDF-only publish that hid automatic exams."""
from copy import deepcopy
import hashlib
import json
from pathlib import Path
import unittest

import build_store_catalog as builder
from guard_exam_catalog import assert_preserves_exam_catalog, indexed_entries, validate_exam_entry
from restore_automatic_exam_store import additive_catalog

ROOT = Path(__file__).resolve().parents[1]


def exam(dest, title="النموذج الأول"):
    return {"dest": dest, "size": 100, "sha256": "a" * 64, "rev": 5,
            "asset": builder.asset_name(dest), "contentType": "exam_models", "subjectNumber": int(dest.split('/')[1]),
            "packTitle": title, "modelTitles": [title], "added": "2026-12-03"}


class ExamCatalogRestorationTest(unittest.TestCase):
    def setUp(self):
        self.pdf = {"dest": "books/study/summaries/09-الوحدتان_الأولى_والثانية.pdf", "size": 57686203,
                    "sha256": "b" * 64, "rev": 2, "asset": "preserved.pdf", "cover": "custom-cover.jpg",
                    "coverSize": 37474, "coverSha256": "c" * 64}
        self.old = exam("exams/09/chemistry-2025-model-01.json")
        self.live = {"version": 1, "entries": [self.pdf, self.old],
                     "videoSubjects": [{"subjectNumber": 12, "units": []}], "futureMetadata": {"keep": True}}

    def test_pdf_only_rebuild_cannot_hide_live_exams_again(self):
        with self.assertRaisesRegex(ValueError, "Refusing to hide 1"):
            assert_preserves_exam_catalog(self.live, {"version": 1, "entries": [self.pdf]})

    def test_a_catalog_entry_that_android_would_skip_is_refused(self):
        for key, value in [("contentType", "pdf"), ("subjectNumber", 6), ("packTitle", ""),
                           ("modelTitles", []), ("modelTitles", [""]), ("size", 0), ("sha256", "bad")]:
            malformed = deepcopy(self.old); malformed[key] = value
            with self.assertRaises(ValueError, msg=key):
                assert_preserves_exam_catalog(self.live, {"entries": [self.pdf, malformed]})

    def test_additive_restore_preserves_new_pdfs_covers_existing_exams_and_unknown_metadata(self):
        before = deepcopy(self.live)
        new = exam("exams/06/arabic-2026-p28-final.json")
        result = additive_catalog(self.live, [new], {"6": [{"id": "final_exam", "label": "اختبار آخر العام"}]})
        self.assertEqual(self.live, before)
        indexed = indexed_entries(result)
        self.assertEqual(indexed[self.pdf["dest"]], self.pdf)
        self.assertEqual(indexed[self.old["dest"]], self.old)
        self.assertEqual(result["videoSubjects"], self.live["videoSubjects"])
        self.assertEqual(result["futureMetadata"], self.live["futureMetadata"])
        self.assertEqual(len(indexed), 3)

    def test_existing_live_pack_must_not_be_replaced_by_an_older_branch_copy(self):
        with self.assertRaisesRegex(ValueError, "must not overwrite"):
            additive_catalog(self.live, [self.old], {})

    def test_section_labels_are_added_without_overwriting_published_custom_labels(self):
        self.live["quizSections"] = {"6": [{"id": "final_exam", "label": "التسمية الحالية"}]}
        result = additive_catalog(self.live, [], {"6": [{"id": "final_exam", "label": "تسمية أقدم"},
                                                        {"id": "midterm", "label": "اختبار نصف العام"}]})
        self.assertEqual(result["quizSections"]["6"], [{"id": "final_exam", "label": "التسمية الحالية"},
                                                       {"id": "midterm", "label": "اختبار نصف العام"}])

    def test_duplicate_destinations_are_not_silently_collapsed(self):
        with self.assertRaises(ValueError):
            indexed_entries({"entries": [self.pdf, self.pdf]})

    def test_every_registered_pack_exists_and_produces_android_visible_metadata(self):
        entries = json.loads((ROOT / "store/sources.json").read_text())["entries"]
        exams = [entry for entry in entries if entry["dest"].startswith("exams/")]
        self.assertGreaterEqual(len(exams), 196)
        for item in exams:
            file = ROOT / "store/packs" / Path(item["dest"]).name
            metadata = builder.parse_exam_model_pack(file, item["dest"])
            entry = {"dest": item["dest"], "size": file.stat().st_size,
                     "sha256": hashlib.sha256(file.read_bytes()).hexdigest(), "asset": builder.asset_name(item["dest"]), **metadata}
            validate_exam_entry(entry)

    def test_the_four_reviewed_arabic_finals_keep_the_same_destinations_ids_and_full_questions(self):
        for paper, title in [("p28", "النموذج الأول"), ("p63", "النموذج الثاني"),
                             ("p10", "النموذج الثالث"), ("p2", "النموذج الرابع")]:
            path = ROOT / f"store/packs/arabic-2026-{paper}-final.json"
            pack = json.loads(path.read_text())
            model = pack["models"][0]
            self.assertEqual(model["title"], title)
            self.assertEqual(model["id"], f"arabic-2026-{paper}-final")
            self.assertEqual(len(model["questions"]), 47)
            self.assertEqual(pack["section"], "final_exam")
            self.assertEqual(sum(q["points"] for q in model["questions"]), 80)


if __name__ == "__main__":
    unittest.main()
