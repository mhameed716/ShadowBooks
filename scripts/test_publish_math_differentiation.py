#!/usr/bin/env python3
"""Focused tests for the math differentiation store publisher."""
from __future__ import annotations

import hashlib
import json
import sys
import tempfile
import unittest
from pathlib import Path
from unittest import mock

ROOT = Path(__file__).resolve().parents[1]
sys.path.insert(0, str(ROOT / "scripts"))
import build_math_differentiation_pdf as pdf_builder  # noqa: E402
import publish_math_differentiation as publisher  # noqa: E402
from selected_series_pdf_utils import add_full_source_page, canonicalize_resource_names  # noqa: E402


class FakeResponse:
    def __init__(self, payload: bytes):
        self.payload = payload

    def __enter__(self):
        return self

    def __exit__(self, *_args):
        return None

    def read(self) -> bytes:
        return self.payload


class MathDifferentiationPublisherTest(unittest.TestCase):
    def test_add_entry_preserves_existing_entries_and_top_level_metadata(self):
        before = {
            "version": 1,
            "generatedAt": "keep-me",
            "entries": [
                {"dest": "books/a.pdf", "sha256": "a"},
                {"dest": "books/z.pdf", "sha256": "z"},
            ],
        }
        added = {"dest": publisher.DEST, "sha256": "math"}

        result = publisher.merge_catalog(before, added)

        self.assertEqual("keep-me", result["generatedAt"])
        self.assertEqual(
            ["books/a.pdf", publisher.DEST, "books/z.pdf"],
            [entry["dest"] for entry in result["entries"]],
        )
        self.assertEqual(before["entries"], [
            entry for entry in result["entries"] if entry["dest"] != publisher.DEST
        ])
        self.assertEqual(2, len(before["entries"]))

    def test_replacing_existing_entry_keeps_its_position_and_all_other_entries(self):
        before = {
            "version": 1,
            "entries": [
                {"dest": "books/z.pdf", "keep": 1},
                {"dest": publisher.DEST, "sha256": "old"},
                {"dest": "books/a.pdf", "keep": 2},
            ],
        }
        added = {"dest": publisher.DEST, "sha256": "new"}

        result = publisher.merge_catalog(before, added)

        self.assertEqual(
            ["books/z.pdf", publisher.DEST, "books/a.pdf"],
            [entry["dest"] for entry in result["entries"]],
        )
        self.assertEqual({"dest": publisher.DEST, "sha256": "new"}, result["entries"][1])
        self.assertEqual([before["entries"][0], before["entries"][2]], [
            entry for entry in result["entries"] if entry["dest"] != publisher.DEST
        ])

    def test_duplicate_math_destination_fails_closed(self):
        catalog = {
            "version": 1,
            "entries": [{"dest": publisher.DEST}, {"dest": publisher.DEST}],
        }
        with self.assertRaisesRegex(ValueError, "duplicate"):
            publisher.merge_catalog(catalog, {"dest": publisher.DEST})

    def test_store_entry_date_comes_from_the_reviewed_intake_record(self):
        self.assertEqual("2026-12-19", publisher.store_entry_added_date())

    def test_catalog_download_must_match_current_release_metadata(self):
        payload = json.dumps(
            {"version": 1, "entries": [{"dest": "books/other.pdf"}]}
        ).encode()
        with mock.patch.object(publisher, "urlopen", return_value=FakeResponse(payload)):
            result = publisher.fetch_published_catalog(
                expected_size=len(payload), expected_sha256=hashlib.sha256(payload).hexdigest()
            )
        self.assertEqual("books/other.pdf", result["entries"][0]["dest"])

        with mock.patch.object(publisher, "urlopen", return_value=FakeResponse(payload)):
            with self.assertRaisesRegex(ValueError, "SHA-256"):
                publisher.fetch_published_catalog(
                    expected_size=len(payload), expected_sha256="0" * 64
                )

    def test_download_retries_a_transient_eof_or_transport_failure(self):
        payload = json.dumps({"version": 1, "entries": []}).encode()
        with (
            mock.patch.object(publisher, "urlopen", side_effect=[OSError("EOF"), FakeResponse(payload)]),
            mock.patch.object(publisher.time, "sleep"),
        ):
            result = publisher.fetch_published_catalog(
                expected_size=len(payload), expected_sha256=hashlib.sha256(payload).hexdigest()
            )
        self.assertEqual([], result["entries"])

    def test_canonicalizer_updates_resource_names_inside_compressed_form_streams(self):
        source_path = ROOT / "editorial/mathematics/differentiation/batches/003/1000284152.jpg"
        source_bytes = source_path.read_bytes()
        source_pixmap = pdf_builder.fitz.Pixmap(source_bytes)
        source = pdf_builder.fitz.open()
        source_page = source.new_page(width=source_pixmap.width, height=source_pixmap.height)
        source_page.insert_image(
            source_page.rect,
            stream=source_bytes,
            alpha=0,
            keep_proportion=False,
        )

        output = pdf_builder.fitz.open()
        add_full_source_page(
            output,
            {"width": source_pixmap.width, "height": source_pixmap.height, "doc": source},
            90,
            0.24,
        )
        with tempfile.TemporaryDirectory() as temporary:
            pdf_path = Path(temporary) / "compressed-form.pdf"
            output.save(
                pdf_path,
                garbage=0,
                deflate=False,
                clean=False,
                no_new_id=True,
                reproducible=True,
            )
            output.close()
            source.close()
            self.assertGreater(canonicalize_resource_names(pdf_path, namespace="Regression"), 0)

            checked = pdf_builder.fitz.open(pdf_path)
            try:
                rendered = checked[0].get_pixmap(matrix=pdf_builder.fitz.Matrix(1, 1), alpha=False)
                self.assertGreater(len(set(rendered.samples)), 8)
                image_xrefs = checked.get_page_images(0, full=True)
                self.assertEqual(1, len(image_xrefs))
                embedded = checked.extract_image(image_xrefs[0][0])["image"]
                self.assertEqual(hashlib.sha256(source_bytes).hexdigest(), hashlib.sha256(embedded).hexdigest())
            finally:
                checked.close()

    def test_all_manifest_batches_cover_pages_1_through_60_and_exclude_duplicate_50(self):
        intake = json.loads(
            (ROOT / "editorial/mathematics/differentiation/intake.json").read_text(encoding="utf-8")
        )
        page_numbers, numbered = pdf_builder.load_numbered_batches(intake)
        self.assertEqual(list(range(1, 61)), page_numbers)
        self.assertEqual(61, publisher.expected_pdf_pages())
        self.assertEqual(60, len(numbered))

        batch_record = intake["received_page_batches"][-1]
        manifest = json.loads((ROOT / batch_record["manifest_path"]).read_text(encoding="utf-8"))
        self.assertEqual([50], batch_record["excluded_duplicate_printed_page_numbers"])
        self.assertEqual([50], manifest["excluded_duplicate_printed_page_numbers"])
        self.assertEqual(11, manifest["received_file_count"])
        self.assertEqual(10, manifest["source_image_count"])
        self.assertEqual(1, manifest["excluded_duplicate_image_count"])
        self.assertEqual(1, len(manifest["excluded_duplicate_images"]))
        duplicate = manifest["excluded_duplicate_images"][0]
        self.assertEqual(50, duplicate["printed_page_number"])
        self.assertFalse(duplicate["included_in_pdf"])
        self.assertNotIn(duplicate["path"], [image["path"] for image in manifest["images"]])
        self.assertEqual(50, numbered[50]["pages"][0]["printed_page_number"])
        self.assertEqual(
            {
                31: "1000284163.jpg",
                32: "1000284162.jpg",
                33: "1000284171.jpg",
                34: "1000284170.jpg",
                35: "1000284169.jpg",
                36: "1000284168.jpg",
                37: "1000284167.jpg",
                38: "1000284166.jpg",
                39: "1000284165.jpg",
                40: "1000284227.jpg",
                41: "1000284232.jpg",
                42: "1000284233.jpg",
                43: "1000284234.jpg",
                44: "1000284235.jpg",
                45: "1000284236.jpg",
                46: "1000284238.jpg",
                47: "1000284237.jpg",
                48: "1000284249.jpg",
                49: "1000284239.jpg",
                50: "1000284240.jpg",
                51: "1000284644.jpg",
                52: "1000284645.jpg",
                53: "1000284646.jpg",
                54: "1000284647.jpg",
                55: "1000284648.jpg",
                56: "1000284649.jpg",
                57: "1000284659.jpg",
                58: "1000284657.jpg",
                59: "1000284658.jpg",
                60: "1000284660.jpg",
            },
            {
                page_number: Path(image["path"]).name
                for page_number, image in numbered.items()
                if page_number >= 31
            },
        )

        for page_number, image in numbered.items():
            with self.subTest(page=page_number):
                self.assertEqual(page_number, image["pages"][0]["printed_page_number"])
                self.assertEqual("reviewed", image["pages"][0]["visual_review_status"])
                self.assertTrue(image["pages"][0]["included_in_pdf"])
                source = (ROOT / image["path"]).read_bytes()
                self.assertEqual(image["bytes"], len(source))
                self.assertEqual(image["sha256"], hashlib.sha256(source).hexdigest())
                self.assertEqual(image["source_exif_orientation"], pdf_builder.jpeg_exif_orientation(source))
                orientation_rotations = {0: 0, 1: 0, 3: 180, 6: 270, 8: 90}
                self.assertEqual(
                    orientation_rotations[image["source_exif_orientation"]],
                    image["display_rotation_ccw"],
                )


if __name__ == "__main__":
    unittest.main()
