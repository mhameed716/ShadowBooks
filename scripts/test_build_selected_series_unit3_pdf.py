from __future__ import annotations

import sys
import unittest
from pathlib import Path

sys.path.insert(0, str(Path(__file__).resolve().parent))
import build_selected_series_unit3_pdf as builder  # noqa: E402


class Unit3PdfCropTests(unittest.TestCase):
    def assert_rect(self, actual, expected: tuple[float, float, float, float]) -> None:
        self.assertEqual(expected, tuple(actual))

    def test_rotation_zero_splits_landscape_raw_image_left_and_right(self) -> None:
        self.assert_rect(builder.source_clip_for_side(1280, 960, "right", 0), (640, 0, 1280, 960))
        self.assert_rect(builder.source_clip_for_side(1280, 960, "left", 0), (0, 0, 640, 960))

    def test_rotation_90_maps_raw_bottom_half_to_displayed_right_page(self) -> None:
        self.assert_rect(builder.source_clip_for_side(960, 1280, "right", 90), (0, 640, 960, 1280))
        self.assert_rect(builder.source_clip_for_side(960, 1280, "left", 90), (0, 0, 960, 640))

    def test_rotation_180_swaps_raw_left_and_right_halves(self) -> None:
        self.assert_rect(builder.source_clip_for_side(1280, 960, "right", 180), (0, 0, 640, 960))
        self.assert_rect(builder.source_clip_for_side(1280, 960, "left", 180), (640, 0, 1280, 960))

    def test_rotation_270_maps_raw_top_half_to_displayed_right_page(self) -> None:
        self.assert_rect(builder.source_clip_for_side(960, 1280, "right", 270), (0, 0, 960, 640))
        self.assert_rect(builder.source_clip_for_side(960, 1280, "left", 270), (0, 640, 960, 1280))

    def test_rejects_bad_rotation_side_and_spread_geometry(self) -> None:
        with self.assertRaises(ValueError):
            builder.source_clip_for_side(960, 1280, "center", 90)
        with self.assertRaises(ValueError):
            builder.source_clip_for_side(960, 1280, "right", 45)
        with self.assertRaises(ValueError):
            builder.source_clip_for_side(1000, 1000, "right", 0)

    def test_manifests_produce_exact_folio_sequence_and_exclude_unit_four(self) -> None:
        pages = builder.collect_unit3_pages()
        self.assertEqual(list(range(43, 83)), [folio for folio, _, _ in pages])
        self.assertEqual("1000282762.jpg", pages[0][1]["source_filename"])
        self.assertEqual(0, pages[0][1]["display_rotation_ccw"])
        self.assertFalse(any(folio == 83 for folio, _, _ in pages))
        self.assertEqual(21, len({image["path"] for _, image, _ in pages}))


if __name__ == "__main__":
    unittest.main()
