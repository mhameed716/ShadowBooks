import unittest

from reindex_selected_series_store_entry import (
    EXPECTED_ASSET,
    EXPECTED_COVER,
    EXPECTED_COVER_SHA256,
    EXPECTED_COVER_SIZE,
    EXPECTED_SHA256,
    EXPECTED_SIZE,
    NEW_DEST,
    OLD_DEST,
    reindex_catalog,
)


class ReindexSelectedSeriesCatalogTests(unittest.TestCase):
    def selected_entry(self, dest: str = OLD_DEST) -> dict[str, object]:
        return {
            "dest": dest,
            "size": EXPECTED_SIZE,
            "sha256": EXPECTED_SHA256,
            "rev": 1,
            "asset": EXPECTED_ASSET,
            "added": "2026-12-19",
            "cover": EXPECTED_COVER,
            "coverSize": EXPECTED_COVER_SIZE,
            "coverSha256": EXPECTED_COVER_SHA256,
        }

    def test_moves_only_the_selected_entry_and_reuses_published_assets(self) -> None:
        other = {"dest": "books/study/summaries/09-existing.pdf", "size": 2048}
        source = {"version": 1, "entries": [other, self.selected_entry()]}

        updated, selected = reindex_catalog(source)

        self.assertEqual(source, {"version": 1, "entries": [other, self.selected_entry()]})
        self.assertEqual(["books/study/summaries/09-existing.pdf", NEW_DEST], [e["dest"] for e in updated["entries"]])
        self.assertEqual(EXPECTED_ASSET, selected["asset"])
        self.assertEqual(EXPECTED_COVER, selected["cover"])
        self.assertEqual(EXPECTED_SHA256, selected["sha256"])

    def test_is_idempotent_after_the_entry_has_been_reindexed(self) -> None:
        updated, selected = reindex_catalog({"version": 1, "entries": [self.selected_entry(NEW_DEST)]})

        self.assertEqual([NEW_DEST], [entry["dest"] for entry in updated["entries"]])
        self.assertEqual(NEW_DEST, selected["dest"])

    def test_rejects_unexpected_pdf_bytes(self) -> None:
        entry = self.selected_entry()
        entry["sha256"] = "0" * 64

        with self.assertRaisesRegex(ValueError, "does not match the reviewed PDF"):
            reindex_catalog({"version": 1, "entries": [entry]})

    def test_rejects_missing_entry(self) -> None:
        with self.assertRaisesRegex(ValueError, "not present in the published catalog"):
            reindex_catalog({"version": 1, "entries": []})

    def test_rejects_duplicate_destinations(self) -> None:
        with self.assertRaisesRegex(ValueError, "duplicate selected-series destinations"):
            reindex_catalog({"version": 1, "entries": [self.selected_entry(), self.selected_entry()]})


if __name__ == "__main__":
    unittest.main()
