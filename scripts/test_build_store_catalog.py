"""Focused tests for mixed PDF/automatic-exam store catalog inputs."""
from __future__ import annotations

import base64
import copy
import hashlib
import io
import json
import sys
import tempfile
import unittest
from contextlib import redirect_stdout
from unittest.mock import patch
from pathlib import Path

sys.path.insert(0, str(Path(__file__).resolve().parent))
import build_store_catalog as catalog_builder  # noqa: E402

ROOT = Path(__file__).resolve().parents[1]
QURAN_MODELS = ROOT / "app/src/shared/assets/exams/quran_2026_models.json"
CHEMISTRY_MODEL_01 = ROOT / "store/packs/chemistry-2025-model-01.json"
CHEMISTRY_MODEL_02 = ROOT / "store/packs/chemistry-2025-model-02.json"


class StoreCatalogContentTest(unittest.TestCase):
    def quran_store_pack(self) -> dict[str, object]:
        source = json.loads(QURAN_MODELS.read_text(encoding="utf-8"))
        model = copy.deepcopy(source["models"][0])
        model["app_delivery_status"] = catalog_builder.EXAM_MODEL_DELIVERY_STATUS
        return {
            "kind": catalog_builder.EXAM_MODEL_PACK_KIND,
            "schema_version": catalog_builder.EXAM_MODEL_PACK_SCHEMA_VERSION,
            "subject_number": 1,
            "title": "حزمة اختبار تجريبية",
            "models": [model],
        }

    def test_pdf_asset_names_and_validation_remain_unchanged(self) -> None:
        dest = "books/study/exams/01-test.pdf"
        expected = "f-" + hashlib.sha256(dest.encode("utf-8")).hexdigest() + ".pdf"
        self.assertEqual(expected, catalog_builder.asset_name(dest))
        self.assertTrue(catalog_builder.is_store_content(dest))
        self.assertFalse(catalog_builder.is_store_content("books/../private.pdf"))

        with tempfile.TemporaryDirectory() as directory:
            staged_pdf = Path(directory) / "sample.pdf"
            staged_pdf.write_bytes(b"%PDF-1.7\n" + b"x" * 2040)
            self.assertTrue(catalog_builder.is_valid_store_content(staged_pdf, dest))

    def test_reviewed_json_pack_is_validated_and_catalogued_with_names(self) -> None:
        pack = self.quran_store_pack()
        with tempfile.TemporaryDirectory() as directory:
            staged_pack = Path(directory) / "quran-models.json"
            staged_pack.write_text(json.dumps(pack, ensure_ascii=False), encoding="utf-8")
            metadata = catalog_builder.parse_exam_model_pack(
                staged_pack,
                "exams/01/quran-models.json",
            )

        self.assertEqual("exam_models", metadata["contentType"])
        self.assertEqual(1, metadata["subjectNumber"])
        self.assertEqual("حزمة اختبار تجريبية", metadata["packTitle"])
        self.assertEqual(["النموذج الأول"], metadata["modelTitles"])
        self.assertEqual(
            "f-" + hashlib.sha256(b"exams/01/quran-models.json").hexdigest() + ".json",
            catalog_builder.asset_name("exams/01/quran-models.json"),
        )

    def test_json_only_catalog_is_not_rejected_as_empty(self) -> None:
        with tempfile.TemporaryDirectory() as directory:
            root = Path(directory)
            staging = root / "staging"
            pack_path = staging / "exams/01/quran-models.json"
            pack_path.parent.mkdir(parents=True)
            pack_path.write_text(json.dumps(self.quran_store_pack(), ensure_ascii=False), encoding="utf-8")
            manual_path = root / "manual-entries.json"
            manual_path.write_text('{"entries": []}', encoding="utf-8")

            with (
                patch.object(catalog_builder, "STAGING", staging),
                patch.object(catalog_builder, "MANUAL_PATH", manual_path),
                patch.object(catalog_builder, "download_sources", return_value=[]),
                patch.object(catalog_builder, "fetch_previous_revisions", return_value={}),
                redirect_stdout(io.StringIO()),
            ):
                result = catalog_builder.main()

            self.assertEqual(0, result)
            generated = json.loads((staging / "catalog.json").read_text(encoding="utf-8"))
            self.assertEqual(["exams/01/quran-models.json"], [item["dest"] for item in generated["entries"]])
            self.assertRegex(generated["entries"][0]["added"], r"^\d{4}-\d{2}-\d{2}$")

    def test_quran_model02_is_registered_as_a_repository_store_source(self) -> None:
        sources = json.loads((ROOT / "store/sources.json").read_text(encoding="utf-8"))
        source = next(
            entry for entry in sources["entries"]
            if entry.get("dest") == "exams/01/quran-2026-model-02.json"
        )
        self.assertEqual(
            "https://raw.githubusercontent.com/mhameed716/ShadowBooks/main/store/packs/quran-2026-model-02.json",
            source["url"],
        )
        metadata = catalog_builder.parse_exam_model_pack(
            ROOT / "store/packs/quran-2026-model-02.json",
            source["dest"],
        )
        self.assertEqual("النموذج الثاني", metadata["packTitle"])
        self.assertEqual(["النموذج الثاني"], metadata["modelTitles"])
        manual = json.loads((ROOT / "store/manual-entries.json").read_text(encoding="utf-8"))
        self.assertFalse(any(entry.get("dest") == source["dest"] for entry in manual["entries"]))

    def test_quran_model02_pack_is_catalogued_by_its_store_name_and_full_key(self) -> None:
        path = ROOT / "store/packs/quran-2026-model-02.json"
        metadata = catalog_builder.parse_exam_model_pack(path, "exams/01/quran-2026-model-02.json")
        self.assertEqual("النموذج الثاني", metadata["packTitle"])
        self.assertEqual(["النموذج الثاني"], metadata["modelTitles"])

        pack = json.loads(path.read_text(encoding="utf-8"))
        model = pack["models"][0]
        self.assertEqual("model-02", model["id"])
        self.assertEqual("store_asset", model["app_delivery_status"])
        self.assertEqual(list(range(1, 48)), [question["number"] for question in model["questions"]])
        self.assertEqual(
            [1, 2, 1, 1, 1, 2, 2, 1, 1, 1, 1, 2, 2, 1, 1, 2,
             1, 2, 1, 3, 2, 4, 3, 1, 2, 4, 4, 1, 3, 3, 1, 3,
             4, 1, 1, 2, 3, 3, 4, 1, 3, 2, 2, 4, 1, 4],
            [question["correct_option_number"] for question in model["questions"][:46]],
        )
        written_question = model["questions"][46]
        self.assertEqual("written_response", written_question["type"])
        self.assertEqual([], written_question["options"])
        self.assertIsNone(written_question["correct_option_number"])
        self.assertEqual("0", written_question["answer_key_printed_value"])

    def test_chemistry_2025_model01_is_registered_with_its_reviewed_key_and_figure(self) -> None:
        sources = json.loads((ROOT / "store/sources.json").read_text(encoding="utf-8"))
        source = next(
            entry for entry in sources["entries"]
            if entry.get("dest") == "exams/09/chemistry-2025-model-01.json"
        )
        self.assertEqual(
            "https://raw.githubusercontent.com/mhameed716/ShadowBooks/main/store/packs/chemistry-2025-model-01.json",
            source["url"],
        )
        metadata = catalog_builder.parse_exam_model_pack(
            CHEMISTRY_MODEL_01,
            source["dest"],
        )
        self.assertEqual(9, metadata["subjectNumber"])
        self.assertEqual("نماذج الاختبار الآلي للكيمياء 2025 — النموذج 01", metadata["packTitle"])
        self.assertEqual(["النموذج الأول"], metadata["modelTitles"])
        self.assertEqual("final_exam", metadata["section"])

        pack = json.loads(CHEMISTRY_MODEL_01.read_text(encoding="utf-8"))
        model = pack["models"][0]
        questions = model["questions"]
        self.assertEqual("2025", model["academic_year"])
        self.assertEqual(list(range(1, 51)), [question["number"] for question in questions])
        self.assertEqual(
            [1, 1, 2, 1, 1, 2, 1, 1, 2, 1, 2, 1, 2, 1, 2, 1, 1, 1, 1, 2,
             1, 4, 2, 4, 3, 2, 2, 4, 2, 1, 2, 2, 3, 3, 2, 4, 2, 4, 4, 3,
             3, 4, 1, 3, 2, 1, 3, 4, 3, 2],
            [question["correct_option_number"] for question in questions],
        )
        self.assertEqual([1] * 20 + [2] * 30, [question["points"] for question in questions])
        self.assertEqual("¹³₆C", questions[43]["options"][3]["text"])
        self.assertEqual(3, questions[43]["correct_option_number"])
        self.assertEqual(questions[47]["options"][1]["text"], questions[47]["options"][2]["text"])
        figure = questions[49]
        self.assertEqual("image/png", figure["image_mime_type"])
        image_bytes = base64.b64decode(figure["image_data_base64"], validate=True)
        self.assertTrue(image_bytes.startswith(b"\x89PNG\r\n\x1a\n"))
        self.assertEqual(2, figure["correct_option_number"])

    def test_chemistry_2025_model02_is_registered_with_its_key_and_complete_diagram(self) -> None:
        sources = json.loads((ROOT / "store/sources.json").read_text(encoding="utf-8"))
        source = next(
            entry for entry in sources["entries"]
            if entry.get("dest") == "exams/09/chemistry-2025-model-02.json"
        )
        self.assertEqual(
            "https://raw.githubusercontent.com/mhameed716/ShadowBooks/main/store/packs/chemistry-2025-model-02.json",
            source["url"],
        )
        metadata = catalog_builder.parse_exam_model_pack(CHEMISTRY_MODEL_02, source["dest"])
        self.assertEqual(9, metadata["subjectNumber"])
        self.assertEqual("نماذج الاختبار الآلي للكيمياء 2025 — النموذج 02", metadata["packTitle"])
        self.assertEqual(["النموذج الثاني"], metadata["modelTitles"])
        self.assertEqual("final_exam", metadata["section"])

        pack = json.loads(CHEMISTRY_MODEL_02.read_text(encoding="utf-8"))
        model = pack["models"][0]
        questions = model["questions"]
        self.assertEqual("model-02", model["id"])
        self.assertEqual(list(range(1, 51)), [question["number"] for question in questions])
        self.assertEqual([1] * 20 + [2] * 30, [question["points"] for question in questions])
        self.assertEqual(
            [1, 2, 1, 1, 1, 1, 2, 1, 1, 2, 2, 1, 1, 2, 1, 1, 2, 1, 1, 2,
             2, 1, 4, 3, 2, 2, 3, 2, 4, 3, 2, 3, 3, 3, 3, 3, 2, 2, 4, 3,
             1, 4, 1, 2, 2, 3, 4, 2, 2, 2],
            [question["correct_option_number"] for question in questions],
        )
        figure = questions[49]
        self.assertEqual("image/jpeg", figure["image_mime_type"])
        image_bytes = base64.b64decode(figure["image_data_base64"], validate=True)
        self.assertTrue(image_bytes.startswith(b"\xff\xd8\xff"))
        self.assertGreater(len(image_bytes), 5_000)
        self.assertEqual(
            "0bfd917e678dc6ae73d193fe53fe479c0d9ed76c427856b365fa5336494133c3",
            hashlib.sha256(image_bytes).hexdigest(),
        )
        self.assertEqual(2, figure["correct_option_number"])

    def test_chemistry_inline_figure_rejects_wrong_mime_signature(self) -> None:
        pack = json.loads(CHEMISTRY_MODEL_01.read_text(encoding="utf-8"))
        pack["models"][0]["questions"][49]["image_mime_type"] = "image/jpeg"
        with tempfile.TemporaryDirectory() as directory:
            staged_pack = Path(directory) / "pack.json"
            staged_pack.write_text(json.dumps(pack, ensure_ascii=False), encoding="utf-8")
            with self.assertRaises(ValueError):
                catalog_builder.parse_exam_model_pack(
                    staged_pack,
                    "exams/09/chemistry-2025-model-01.json",
                )

    def test_wrong_subject_and_written_answer_key_are_rejected(self) -> None:
        with tempfile.TemporaryDirectory() as directory:
            staged_pack = Path(directory) / "pack.json"
            staged_pack.write_text(json.dumps(self.quran_store_pack(), ensure_ascii=False), encoding="utf-8")
            with self.assertRaises(ValueError):
                catalog_builder.parse_exam_model_pack(staged_pack, "exams/09/quran-models.json")

            pack = self.quran_store_pack()
            question47 = pack["models"][0]["questions"][46]  # type: ignore[index]
            question47["correct_option_number"] = 1
            staged_pack.write_text(json.dumps(pack, ensure_ascii=False), encoding="utf-8")
            with self.assertRaises(ValueError):
                catalog_builder.parse_exam_model_pack(staged_pack, "exams/01/quran-models.json")

            pack = self.quran_store_pack()
            question47 = pack["models"][0]["questions"][46]  # type: ignore[index]
            question47["correct_answer_text"] = "test-only forbidden answer"
            staged_pack.write_text(json.dumps(pack, ensure_ascii=False), encoding="utf-8")
            with self.assertRaises(ValueError):
                catalog_builder.parse_exam_model_pack(staged_pack, "exams/01/quran-models.json")

    def test_alarm_sound_destination_validation_and_metadata(self) -> None:
        self.assertTrue(catalog_builder.is_alarm_sound_destination("audio/alarms/fajr_motivation.mp3"))
        self.assertTrue(catalog_builder.is_alarm_sound_destination("audio/alarms/نهضة_الفجر.m4a"))
        self.assertTrue(catalog_builder.is_store_content("audio/alarms/bell.ogg"))
        self.assertFalse(catalog_builder.is_alarm_sound_destination("audio/alarms/nested/a.mp3"))
        self.assertFalse(catalog_builder.is_alarm_sound_destination("audio/alarms/../evil.mp3"))
        self.assertFalse(catalog_builder.is_alarm_sound_destination("audio/alarms/note.txt"))
        self.assertTrue(catalog_builder.asset_name("audio/alarms/نهضة_الفجر.mp3").endswith(".mp3"))
        self.assertEqual(
            {"contentType": "alarm_sound", "soundTitle": "نهضة الفجر"},
            catalog_builder.alarm_sound_metadata("audio/alarms/نهضة_الفجر.mp3"),
        )
        self.assertEqual(
            {"contentType": "alarm_sound", "soundTitle": "همّة عالية"},
            catalog_builder.alarm_sound_metadata("audio/alarms/clip1.mp3", "همّة عالية"),
        )
        with tempfile.TemporaryDirectory() as directory:
            mp3 = Path(directory) / "clip.mp3"
            mp3.write_bytes(b"ID3\x03\x00\x00\x00\x00\x00\x00" + b"\x00" * 32)
            self.assertTrue(catalog_builder.is_valid_alarm_sound(mp3, "audio/alarms/clip.mp3"))
            fake = Path(directory) / "fake.mp3"
            fake.write_bytes(b"<html>not audio</html>")
            self.assertFalse(catalog_builder.is_valid_alarm_sound(fake, "audio/alarms/fake.mp3"))

    def test_optional_quiz_sections_and_pack_section_metadata(self) -> None:
        with tempfile.TemporaryDirectory() as directory:
            sec_path = Path(directory) / "quiz_sections.json"
            sec_path.write_text(
                json.dumps(
                    {
                        "09": [
                            {"id": "t1_u1", "label": "الوحدة الأولى"},
                            {"id": "midterm", "label": "اختبار نصف العام", "milestone": True},
                            "الوحدة الخامسة",
                        ],
                        "default": ["الوحدة الأولى", "اختبار آخر العام"],
                    },
                    ensure_ascii=False,
                ),
                encoding="utf-8",
            )
            loaded = catalog_builder.load_quiz_sections(sec_path)
            self.assertIn("9", loaded)
            self.assertIn("default", loaded)
            self.assertEqual("الوحدة الخامسة", loaded["9"][2])

            pack = self.quran_store_pack()
            pack["section"] = "t1_u1"
            pack["section_label"] = "الوحدة الأولى"
            pack_path = Path(directory) / "unit1.json"
            pack_path.write_text(json.dumps(pack, ensure_ascii=False), encoding="utf-8")
            meta = catalog_builder.parse_exam_model_pack(pack_path, "exams/01/unit1.json")
            self.assertEqual("t1_u1", meta["section"])
            self.assertEqual("الوحدة الأولى", meta["sectionLabel"])


if __name__ == "__main__":
    unittest.main()
