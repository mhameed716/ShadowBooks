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

    def test_free_essay_rubric_requires_two_topics_and_no_reference_answer(self):
        pack = self.quran_store_pack()
        question = pack["models"][0]["questions"][-1]
        question.pop("model_answer_text", None)
        question["essay_requirements"] = {
            "min_lines": 8, "topics": ["الموضوع الأول", "الموضوع الثاني"],
            "review_mode": "formal_requirements_only",
        }
        catalog_builder._validate_exam_question(question, "essay-test")
        invalid = [
            {"min_lines": 0}, {"min_lines": True}, {"topics": ["واحد"]},
            {"topics": ["", "ثان"]}, {"review_mode": "full_language_grade"},
        ]
        for mutation in invalid:
            bad = copy.deepcopy(question)
            bad["essay_requirements"].update(mutation)
            with self.assertRaises(ValueError):
                catalog_builder._validate_exam_question(bad, "essay-test")
        question["model_answer_text"] = "لا ينبغي مطابقة التعبير مع نص جاهز"
        with self.assertRaises(ValueError):
            catalog_builder._validate_exam_question(question, "essay-test")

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


    def test_book_narration_destination_and_metadata(self) -> None:
        dest = "audio/narration/quran-and-its-sciences-narration.mp3"
        self.assertTrue(catalog_builder.is_quran_audio_destination(dest))
        self.assertTrue(catalog_builder.is_store_content(dest))
        self.assertEqual(
            "f-" + hashlib.sha256(dest.encode("utf-8")).hexdigest() + ".mp3",
            catalog_builder.asset_name(dest),
        )
        # Never confused with the alarm-sound shelf or with traversal.
        self.assertFalse(catalog_builder.is_alarm_sound_destination(dest))
        self.assertFalse(catalog_builder.is_quran_audio_destination("audio/alarms/bell.mp3"))
        self.assertFalse(catalog_builder.is_quran_audio_destination("audio/narration/../evil.mp3"))
        self.assertFalse(catalog_builder.is_quran_audio_destination("audio/narration/nested/a.mp3"))
        self.assertFalse(catalog_builder.is_quran_audio_destination("audio/narration/clip.ogg"))

        metadata = catalog_builder.quran_audio_metadata(dest, "الكتاب كاملًا")
        self.assertEqual("quran_audio", metadata["contentType"])
        self.assertEqual("الكتاب كاملًا", metadata["audioTitle"])
        self.assertEqual("books/quran-and-its-sciences.pdf", metadata["audioBook"])

        catalog_builder._apply_quran_audio_overrides(
            metadata,
            {"audioBook": "books/other.pdf", "audioDurationMs": 8_406_460},
        )
        self.assertEqual("books/other.pdf", metadata["audioBook"])
        self.assertEqual(8_406_460, metadata["audioDurationMs"])

        # A PDF destination may never masquerade as narration audio.
        self.assertFalse(catalog_builder.is_quran_audio_destination("books/quran-and-its-sciences.pdf"))

    def test_narration_audio_validation_rejects_tiny_and_oversized_files(self) -> None:
        dest = "audio/narration/quran-and-its-sciences-narration.mp3"
        with tempfile.TemporaryDirectory() as directory:
            good = Path(directory) / "narration.mp3"
            good.write_bytes(b"ID3\x04\x00\x00\x00\x00\x00\x00" + b"\xff\xfb" * 2048)
            self.assertTrue(catalog_builder.is_valid_quran_audio(good, dest))

            tiny = Path(directory) / "tiny.mp3"
            tiny.write_bytes(b"ID3\x04")
            self.assertFalse(catalog_builder.is_valid_quran_audio(tiny, dest))

            fake = Path(directory) / "fake.mp3"
            fake.write_bytes(b"%PDF-1.7" + b"x" * 4096)
            self.assertFalse(catalog_builder.is_valid_quran_audio(fake, dest))

            self.assertFalse(catalog_builder.is_valid_quran_audio(good, "audio/alarms/clip.mp3"))

    def test_manual_narration_entry_is_kept_in_the_catalog(self) -> None:
        dest = "audio/narration/quran-and-its-sciences-narration.mp3"
        size = 33_626_452
        digest = "a" * 64
        entry = {
            "dest": dest,
            "size": size,
            "sha256": digest,
            "rev": 1,
            "audioTitle": "القرآن الكريم وعلومه — الكتاب كاملًا",
            "audioBook": "books/quran-and-its-sciences.pdf",
            "audioDurationMs": 8_406_460,
        }
        with tempfile.TemporaryDirectory() as directory:
            staging = Path(directory) / "store-content"
            staging.mkdir()
            (staging / "books").mkdir()
            (staging / "books" / "quran-and-its-sciences.pdf").write_bytes(
                b"%PDF-1.7\n" + b"x" * 2040,
            )
            sources = Path(directory) / "sources.json"
            sources.write_text(json.dumps({"entries": []}), encoding="utf-8")
            manual = Path(directory) / "manual-entries.json"
            manual.write_text(json.dumps({"entries": [entry]}), encoding="utf-8")
            with patch.object(catalog_builder, "STAGING", staging), \
                    patch.object(catalog_builder, "SOURCES_PATH", sources), \
                    patch.object(catalog_builder, "MANUAL_PATH", manual), \
                    patch.object(catalog_builder, "QUIZ_SECTIONS_PATH", Path(directory) / "none.json"), \
                    patch.object(catalog_builder, "fetch_previous_revisions", lambda: {}), \
                    patch.object(catalog_builder, "download_sources", lambda: []), \
                    patch.object(catalog_builder, "make_cover", lambda *a, **k: None), \
                    redirect_stdout(io.StringIO()):
                self.assertEqual(0, catalog_builder.main())
            catalog = json.loads((staging / "catalog.json").read_text(encoding="utf-8"))
        narration = next(item for item in catalog["entries"] if item["dest"] == dest)
        self.assertEqual("quran_audio", narration["contentType"])
        self.assertEqual("books/quran-and-its-sciences.pdf", narration["audioBook"])
        self.assertEqual(8_406_460, narration["audioDurationMs"])
        self.assertTrue(narration["asset"].endswith(".mp3"))

    def test_staged_narration_is_not_duplicated_by_its_manual_declaration(self) -> None:
        """A publish that carries the MP3 and its declaration lists the book once."""
        dest = "audio/narration/quran-and-its-sciences-narration.mp3"
        declared = {
            "dest": dest,
            "size": 33_626_452,
            "sha256": "b" * 64,
            "rev": 1,
            "audioTitle": "القرآن الكريم وعلومه — الكتاب كاملًا",
            "audioBook": "books/quran-and-its-sciences.pdf",
            "audioDurationMs": 8_406_460,
        }
        with tempfile.TemporaryDirectory() as directory:
            staging = Path(directory) / "store-content"
            (staging / "audio" / "narration").mkdir(parents=True)
            (staging / "books").mkdir()
            (staging / "books" / "quran-and-its-sciences.pdf").write_bytes(
                b"%PDF-1.7\n" + b"x" * 2040,
            )
            audio = staging / dest
            audio.write_bytes(b"ID3" + b"\0" * 4096)
            sources = Path(directory) / "sources.json"
            sources.write_text(json.dumps({"entries": []}), encoding="utf-8")
            manual = Path(directory) / "manual-entries.json"
            manual.write_text(json.dumps({"entries": [declared]}), encoding="utf-8")
            previous = {dest: {"sha256": "c" * 64, "rev": 4, "added": "2026-11-01"}}
            with patch.object(catalog_builder, "STAGING", staging), \
                    patch.object(catalog_builder, "SOURCES_PATH", sources), \
                    patch.object(catalog_builder, "MANUAL_PATH", manual), \
                    patch.object(catalog_builder, "QUIZ_SECTIONS_PATH", Path(directory) / "none.json"), \
                    patch.object(catalog_builder, "fetch_previous_revisions", lambda: previous), \
                    patch.object(catalog_builder, "download_sources", lambda: []), \
                    patch.object(catalog_builder, "make_cover", lambda *a, **k: None), \
                    redirect_stdout(io.StringIO()):
                self.assertEqual(0, catalog_builder.main())
            catalog = json.loads((staging / "catalog.json").read_text(encoding="utf-8"))
        matching = [item for item in catalog["entries"] if item["dest"] == dest]
        self.assertEqual(1, len(matching))
        narration = matching[0]
        # The bytes on disk win over the declaration, and the change is a revision.
        self.assertEqual(len(b"ID3" + b"\0" * 4096), narration["size"])
        self.assertEqual(5, narration["rev"])
        self.assertEqual("2026-11-01", narration["added"])
        self.assertEqual("quran_audio", narration["contentType"])
        self.assertEqual(8_406_460, narration["audioDurationMs"])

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


    def test_a_recording_that_reads_no_pages_declares_no_book(self) -> None:
        """The reviewer's collections read no pages: an empty audioBook must survive."""
        entry = {
            "dest": "audio/narration/quran-and-its-sciences-narration.mp3",
            "contentType": "quran_audio",
            "audioTitle": "المجموعات السبع",
            "audioBook": "books/" + "quran-and-its-sciences" + ".pdf",
            "audioDurationMs": 0,
        }
        catalog_builder._apply_quran_audio_overrides(entry, {"audioBook": "", "audioDurationMs": 164620})
        self.assertEqual("", entry["audioBook"])
        self.assertEqual(164620, entry["audioDurationMs"])
        # A named book is still honoured when it is a real PDF destination.
        catalog_builder._apply_quran_audio_overrides(entry, {"audioBook": "books/x.pdf"})
        self.assertEqual("books/x.pdf", entry["audioBook"])


if __name__ == "__main__":
    unittest.main()
