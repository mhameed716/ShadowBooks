from __future__ import annotations

import copy
import sys
import unittest
from pathlib import Path

sys.path.insert(0, str(Path(__file__).resolve().parent))
import publish_selected_series_unit3 as publisher  # noqa: E402


class Unit3StoreCatalogTests(unittest.TestCase):
    def units12_entry(self) -> dict[str, object]:
        return {
            "dest": publisher.UNIT12_DEST,
            "size": publisher.UNIT12_SIZE,
            "sha256": publisher.UNIT12_SHA256,
            "rev": 1,
            "asset": publisher.UNIT12_ASSET,
            "added": "2026-12-19",
        }

    def unit3_entry(self) -> dict[str, object]:
        return {
            "dest": publisher.DEST,
            "size": 10240,
            "sha256": "a" * 64,
            "rev": 1,
            "asset": "f-unit3.pdf",
        }

    def test_adds_unit3_and_preserves_every_existing_entry(self) -> None:
        other = {"dest": "books/study/summaries/09-other.pdf", "size": 2048}
        original = {"version": 1, "entries": [other, self.units12_entry()]}
        snapshot = copy.deepcopy(original)

        updated = publisher.merge_catalog(original, self.unit3_entry())

        self.assertEqual(snapshot, original)
        self.assertEqual(3, len(updated["entries"]))
        self.assertEqual(
            {other["dest"], publisher.UNIT12_DEST, publisher.DEST},
            {entry["dest"] for entry in updated["entries"]},
        )
        self.assertEqual(self.units12_entry(), next(e for e in updated["entries"] if e["dest"] == publisher.UNIT12_DEST))
        self.assertEqual(other, next(e for e in updated["entries"] if e["dest"] == other["dest"]))

    def test_replaces_only_existing_unit3_entry_without_duplicate(self) -> None:
        old = self.unit3_entry()
        old["sha256"] = "b" * 64
        other = {"dest": "books/regular.pdf", "size": 4096}
        original = {"version": 1, "entries": [self.units12_entry(), old, other]}

        updated = publisher.merge_catalog(original, self.unit3_entry())

        self.assertEqual(3, len(updated["entries"]))
        matches = [entry for entry in updated["entries"] if entry["dest"] == publisher.DEST]
        self.assertEqual([self.unit3_entry()], matches)
        self.assertIn(other, updated["entries"])

    def test_refuses_to_continue_if_existing_units12_entry_differs(self) -> None:
        units12 = self.units12_entry()
        units12["sha256"] = "0" * 64
        with self.assertRaisesRegex(ValueError, "differs from the reviewed release"):
            publisher.merge_catalog({"version": 1, "entries": [units12]}, self.unit3_entry())

    def test_refuses_duplicate_unit3_destinations(self) -> None:
        with self.assertRaisesRegex(ValueError, "duplicate unit 3 destinations"):
            publisher.merge_catalog(
                {"version": 1, "entries": [self.units12_entry(), self.unit3_entry(), self.unit3_entry()]},
                self.unit3_entry(),
            )

    def test_refuses_missing_units12_entry(self) -> None:
        with self.assertRaisesRegex(ValueError, "exactly one published units 1–2 entry"):
            publisher.merge_catalog({"version": 1, "entries": []}, self.unit3_entry())


if __name__ == "__main__":
    unittest.main()
