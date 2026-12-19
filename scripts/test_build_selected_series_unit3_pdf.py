from __future__ import annotations

import sys
import unittest
from pathlib import Path

sys.path.insert(0, str(Path(__file__).resolve().parent))
import build_selected_series_unit3_pdf as builder  # noqa: E402


class Unit3FullPhotoManifestTests(unittest.TestCase):
    def test_manifests_produce_exact_folio_sequence_and_full_photo_sources(self) -> None:
        pages = builder.collect_unit3_pages()
        self.assertEqual(list(range(43, 83)), [folio for folio, _, _ in pages])
        self.assertEqual("1000282762.jpg", pages[0][1]["source_filename"])
        self.assertEqual(0, pages[0][1]["display_rotation_ccw"])
        self.assertFalse(any(folio == 83 for folio, _, _ in pages))
        self.assertEqual(21, len({image["path"] for _, image, _ in pages}))
        self.assertEqual([42, 43], [page["printed_folio"] for page in pages[0][1]["pages"]])
        self.assertEqual([82, 83], [page["printed_folio"] for page in pages[-1][1]["pages"]])


if __name__ == "__main__":
    unittest.main()
