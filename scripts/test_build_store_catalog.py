"""Focused tests for mixed PDF/automatic-exam store catalog inputs."""
from __future__ import annotations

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


if __name__ == "__main__":
    unittest.main()
