from __future__ import annotations

import json
import sys
import unittest
from pathlib import Path

try:
    import pymupdf as fitz
except ImportError:  # Compatibility with PyMuPDF installations exposing only fitz.
    import fitz  # type: ignore[no-redef]

sys.path.insert(0, str(Path(__file__).resolve().parent))
import build_selected_series_unit3_pdf as unit3_builder  # noqa: E402
from selected_series_pdf_utils import add_full_source_page, displayed_dimensions  # noqa: E402

ROOT = Path(__file__).resolve().parents[1]


class FullPhotoPageTests(unittest.TestCase):
    def test_manifest_rotation_swaps_the_complete_image_dimensions(self) -> None:
        self.assertEqual((4032, 3024), displayed_dimensions(3024, 4032, 90))
        self.assertEqual((4032, 3024), displayed_dimensions(3024, 4032, 270))
        self.assertEqual((1280, 960), displayed_dimensions(1280, 960, 180))
        with self.assertRaises(ValueError):
            displayed_dimensions(3024, 4032, 45)

    def test_full_photo_page_has_rotated_full_frame_geometry(self) -> None:
        source = fitz.open()
        source_page = source.new_page(width=4, height=3)
        colors = [
            ((0, 0, 2, 1.5), (1, 0, 0)),
            ((2, 0, 4, 1.5), (0, 1, 0)),
            ((0, 1.5, 2, 3), (0, 0, 1)),
            ((2, 1.5, 4, 3), (1, 1, 0)),
        ]
        for rect, color in colors:
            source_page.draw_rect(fitz.Rect(*rect), color=color, fill=color)

        output = fitz.open()
        record = {"width": 4, "height": 3, "doc": source}
        page = add_full_source_page(output, record, 90, 1.0)

        self.assertEqual(1, output.page_count)
        self.assertAlmostEqual(3, page.rect.width)
        self.assertAlmostEqual(4, page.rect.height)
        pix = page.get_pixmap(matrix=fitz.Matrix(20, 20), alpha=False)
        samples = pix.samples
        stride = pix.stride
        points = [
            (pix.width // 4, pix.height // 4),
            (3 * pix.width // 4, pix.height // 4),
            (pix.width // 4, 3 * pix.height // 4),
            (3 * pix.width // 4, 3 * pix.height // 4),
        ]
        actual = {
            tuple(samples[y * stride + x * pix.n : y * stride + x * pix.n + 3])
            for x, y in points
        }
        self.assertEqual(4, len(actual), "all four source corners should remain visible")
        output.close()
        source.close()

    def test_units12_manifests_are_complete_full_photo_spreads(self) -> None:
        intake = json.loads(
            (ROOT / "store/reviews/selected-series/intake.json").read_text(encoding="utf-8")
        )
        source_images: dict[str, dict] = {}
        folios: list[int] = []
        for batch in intake["received_page_batches"]:
            manifest = json.loads((ROOT / batch["manifest_path"]).read_text(encoding="utf-8"))
            for image in manifest["images"]:
                source_images[image["path"]] = image
                for page in image.get("pages", []):
                    folio = page.get("printed_folio")
                    if type(folio) is int and 1 <= folio <= 42:
                        folios.append(folio)
                width, height = displayed_dimensions(
                    image["raw_pixels"][0], image["raw_pixels"][1], image["display_rotation_ccw"]
                )
                self.assertEqual(height * 4, width * 3, image["source_filename"])

        self.assertEqual(22, len(source_images))
        self.assertEqual(list(range(1, 43)), sorted(folios))
        self.assertEqual(
            90,
            source_images[
                "editorial/chemistry/selected-series/batches/002/1000282745.jpg"
            ]["display_rotation_ccw"],
        )
        boundary = source_images[
            "editorial/chemistry/selected-series/batches/003/1000282762.jpg"
        ]
        self.assertEqual([42, 43], [page["printed_folio"] for page in boundary["pages"]])

    def test_unit3_has_twenty_one_full_photo_sources_and_both_boundary_spreads(self) -> None:
        pages = unit3_builder.collect_unit3_pages()
        unique: dict[str, dict] = {}
        for _, image, _ in pages:
            unique.setdefault(image["path"], image)
        self.assertEqual(21, len(unique))
        self.assertEqual(
            [42, 43],
            [page["printed_folio"] for page in unique[pages[0][1]["path"]]["pages"]],
        )
        last_image = unique[pages[-1][1]["path"]]
        self.assertEqual([82, 83], [page["printed_folio"] for page in last_image["pages"]])
        for image in unique.values():
            width, height = displayed_dimensions(
                image["raw_pixels"][0], image["raw_pixels"][1], image["display_rotation_ccw"]
            )
            self.assertEqual(height * 4, width * 3, image["source_filename"])


if __name__ == "__main__":
    unittest.main()
