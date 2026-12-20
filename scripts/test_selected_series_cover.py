from __future__ import annotations

import hashlib
import sys
import tempfile
import unittest
from pathlib import Path
from unittest import mock

sys.path.insert(0, str(Path(__file__).resolve().parent))
import build_store_catalog as catalog_builder  # noqa: E402
import selected_series_cover as series_cover  # noqa: E402

try:
    import pymupdf as fitz
except ImportError:
    try:
        import fitz  # type: ignore[no-redef]
    except ImportError:
        fitz = None  # type: ignore[assignment]


class SelectedSeriesCoverTests(unittest.TestCase):
    def test_targets_only_currently_published_chemistry_series_entries(self) -> None:
        self.assertTrue(series_cover.is_series_destination(series_cover.UNIT12_DEST))
        self.assertTrue(series_cover.is_series_destination(series_cover.UNIT3_DEST))
        self.assertFalse(series_cover.is_series_destination("books/study/summaries/09-unit-4.pdf"))
        self.assertFalse(series_cover.is_series_destination("books/study/summaries/09-other-chemistry.pdf"))

    def test_catalog_builder_prefers_approved_cover_for_series_destinations(self) -> None:
        pdf = Path("unused.pdf")
        output = Path("unused.jpg")
        with (
            mock.patch.object(
                catalog_builder.selected_series_cover,
                "render_thumbnail",
                return_value=(123, "a" * 64),
            ) as render_series,
            mock.patch.object(catalog_builder, "make_cover") as render_pdf,
        ):
            result = catalog_builder.make_store_cover(series_cover.UNIT3_DEST, pdf, output)
        self.assertEqual((123, "a" * 64), result)
        render_series.assert_called_once_with(output)
        render_pdf.assert_not_called()

    @unittest.skipUnless(fitz is not None, "PyMuPDF is required for thumbnail rendering")
    def test_thumbnail_is_byte_identical_to_existing_units_1_2_cover(self) -> None:
        with tempfile.TemporaryDirectory() as temporary:
            output = Path(temporary) / "series-cover.jpg"
            size, digest = series_cover.render_thumbnail(output)
            data = output.read_bytes()

        self.assertEqual(37_474, size)
        self.assertEqual(
            "39c9a714f4add8590af2f2dfa1d04d30a6ffa6c72cc36ef431f83dcb539c2a7c",
            digest,
        )
        self.assertEqual(digest, hashlib.sha256(data).hexdigest())
        pixmap = fitz.Pixmap(data)
        self.assertEqual((360, 487), (pixmap.width, pixmap.height))


if __name__ == "__main__":
    unittest.main()
