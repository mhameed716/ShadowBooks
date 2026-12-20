from __future__ import annotations

import copy
import hashlib
import io
import json
import sys
import tempfile
import unittest
from contextlib import redirect_stdout
from pathlib import Path
from unittest import mock

sys.path.insert(0, str(Path(__file__).resolve().parent))
import publish_selected_series_cover as publisher  # noqa: E402


class SelectedSeriesCoverPublisherTests(unittest.TestCase):
    def approved_cover(self) -> tuple[int, str]:
        return publisher.APPROVED_COVER_METADATA

    def current_entry(self, dest: str) -> dict[str, object]:
        pdf_size, pdf_sha = publisher.CURRENT_PDF_METADATA[dest]
        cover_size, cover_sha = publisher.CURRENT_COVER_METADATA[dest]
        pdf_asset, cover_asset = publisher.PUBLISHED_ASSETS[dest]
        return {
            "dest": dest,
            "size": pdf_size,
            "sha256": pdf_sha,
            "rev": 2,
            "asset": pdf_asset,
            "added": "2026-12-19",
            "cover": cover_asset,
            "coverSize": cover_size,
            "coverSha256": cover_sha,
        }

    def test_revised_entry_changes_only_cover_pointer_and_metadata(self) -> None:
        for dest in publisher.TARGET_DESTINATIONS:
            with self.subTest(dest=dest):
                old = self.current_entry(dest)
                snapshot = copy.deepcopy(old)
                revised = publisher.revised_entry(old, dest, self.approved_cover())
                self.assertEqual(snapshot, old)
                self.assertEqual(self.approved_cover()[0], revised["coverSize"])
                self.assertEqual(self.approved_cover()[1], revised["coverSha256"])
                self.assertEqual(publisher.APPROVED_COVER_ASSETS[dest], revised["cover"])
                self.assertEqual(snapshot["size"], revised["size"])
                self.assertEqual(snapshot["sha256"], revised["sha256"])
                self.assertEqual(snapshot["rev"], revised["rev"])
                self.assertEqual(snapshot["asset"], revised["asset"])
                self.assertEqual(snapshot["added"], revised["added"])

    def test_merge_changes_only_the_two_series_cover_fields_and_keeps_order(self) -> None:
        other = {"dest": "books/study/summaries/10-other.pdf", "size": 1234}
        old12 = self.current_entry(publisher.UNIT12_DEST)
        old3 = self.current_entry(publisher.UNIT3_DEST)
        original = {"version": 1, "entries": [other, old3, old12]}
        snapshot = copy.deepcopy(original)

        updated = publisher.merge_catalog(original, self.approved_cover())

        self.assertEqual(snapshot, original)
        self.assertEqual([other, publisher.revised_entry(old3, publisher.UNIT3_DEST, self.approved_cover()),
                          publisher.revised_entry(old12, publisher.UNIT12_DEST, self.approved_cover())],
                         updated["entries"])
        self.assertEqual(3, len(updated["entries"]))

    def test_rejects_unexpected_pdf_or_cover_metadata(self) -> None:
        entry = self.current_entry(publisher.UNIT3_DEST)
        entry["sha256"] = "0" * 64
        with self.assertRaisesRegex(ValueError, "PDF metadata"):
            publisher.revised_entry(entry, publisher.UNIT3_DEST, self.approved_cover())

        entry = self.current_entry(publisher.UNIT3_DEST)
        entry["coverSha256"] = "f" * 64
        with self.assertRaisesRegex(ValueError, "thumbnail metadata"):
            publisher.revised_entry(entry, publisher.UNIT3_DEST, self.approved_cover())

    def test_rejects_missing_or_duplicate_target_entries(self) -> None:
        with self.assertRaisesRegex(ValueError, "exactly one published entry"):
            publisher.merge_catalog({"version": 1, "entries": []}, self.approved_cover())
        with self.assertRaisesRegex(ValueError, "exactly one published entry"):
            publisher.merge_catalog(
                {
                    "version": 1,
                    "entries": [
                        self.current_entry(publisher.UNIT12_DEST),
                        self.current_entry(publisher.UNIT12_DEST),
                        self.current_entry(publisher.UNIT3_DEST),
                    ],
                },
                self.approved_cover(),
            )

    def test_catalog_payload_integrity_is_verified(self) -> None:
        payload = b'{"version":1,"entries":[]}'
        digest = hashlib.sha256(payload).hexdigest()
        self.assertEqual(
            {"version": 1, "entries": []},
            publisher.parse_published_catalog(
                payload,
                expected_size=len(payload),
                expected_sha256=digest,
            ),
        )
        with self.assertRaisesRegex(ValueError, "size mismatch"):
            publisher.parse_published_catalog(
                payload,
                expected_size=len(payload) + 1,
                expected_sha256=digest,
            )
        with self.assertRaisesRegex(ValueError, "SHA-256"):
            publisher.parse_published_catalog(
                payload,
                expected_size=len(payload),
                expected_sha256="0" * 64,
            )

    def test_main_uploads_fresh_series_thumbnails_and_catalog_only(self) -> None:
        cover_bytes = b"approved-test-cover"
        cover_metadata = (len(cover_bytes), hashlib.sha256(cover_bytes).hexdigest())
        with tempfile.TemporaryDirectory() as temporary:
            root = Path(temporary)
            catalog_payload_before = b"published catalog placeholder"
            old_entries = {
                dest: self.current_entry(dest)
                for dest in publisher.TARGET_DESTINATIONS
            }
            for dest in publisher.TARGET_DESTINATIONS:
                old_entries[dest]["coverSize"] = cover_metadata[0]
                old_entries[dest]["coverSha256"] = cover_metadata[1]
            catalog = {
                "version": 1,
                "entries": [
                    {"dest": "books/study/other.pdf", "size": 321, "sha256": "d" * 64},
                    old_entries[publisher.UNIT12_DEST],
                    old_entries[publisher.UNIT3_DEST],
                ],
            }
            current_assets: dict[str, dict[str, object]] = {
                "catalog.json": {
                    "size": len(catalog_payload_before),
                    "digest": "sha256:" + hashlib.sha256(catalog_payload_before).hexdigest(),
                }
            }
            for dest in publisher.TARGET_DESTINATIONS:
                pdf_asset, cover_asset = publisher.PUBLISHED_ASSETS[dest]
                pdf_size, pdf_sha = publisher.CURRENT_PDF_METADATA[dest]
                current_assets[pdf_asset] = {"size": pdf_size, "digest": f"sha256:{pdf_sha}"}
                cover_size, cover_sha = cover_metadata
                current_assets[cover_asset] = {
                    "size": cover_size,
                    "digest": f"sha256:{cover_sha}",
                }
            current_assets["f-unrelated.pdf"] = {"size": 55, "digest": "sha256:" + "e" * 64}
            uploaded: list[str] = []

            def render_thumbnail(path: Path) -> tuple[int, str]:
                path.parent.mkdir(parents=True, exist_ok=True)
                path.write_bytes(cover_bytes)
                return cover_metadata

            def fake_upload(path: Path, asset_name: str, _temp: Path) -> None:
                data = path.read_bytes()
                uploaded.append(asset_name)
                current_assets[asset_name] = {
                    "size": len(data),
                    "digest": "sha256:" + hashlib.sha256(data).hexdigest(),
                }

            def assets_snapshot() -> dict[str, dict[str, object]]:
                return {name: dict(asset) for name, asset in current_assets.items()}

            with (
                mock.patch.object(publisher, "STAGING", root / "staging"),
                mock.patch.object(publisher, "CATALOG_PATH", root / "staging/catalog.json"),
                mock.patch.object(publisher, "APPROVED_COVER_METADATA", cover_metadata),
                mock.patch.object(
                    publisher,
                    "CURRENT_COVER_METADATA",
                    {
                        publisher.UNIT12_DEST: cover_metadata,
                        publisher.UNIT3_DEST: publisher.CURRENT_COVER_METADATA[publisher.UNIT3_DEST],
                    },
                ),
                mock.patch.object(publisher.selected_series_cover, "render_thumbnail", side_effect=render_thumbnail),
                mock.patch.object(publisher, "release_assets", side_effect=assets_snapshot),
                mock.patch.object(publisher, "fetch_published_catalog", return_value=catalog),
                mock.patch.object(publisher, "upload_one", side_effect=fake_upload),
                redirect_stdout(io.StringIO()),
            ):
                self.assertEqual(0, publisher.main())

            self.assertEqual(
                [
                    publisher.APPROVED_COVER_ASSETS[publisher.UNIT12_DEST],
                    publisher.APPROVED_COVER_ASSETS[publisher.UNIT3_DEST],
                    "catalog.json",
                ],
                uploaded,
            )
            self.assertEqual(
                "sha256:" + hashlib.sha256(cover_bytes).hexdigest(),
                current_assets[publisher.APPROVED_COVER_ASSETS[publisher.UNIT3_DEST]]["digest"],
            )
            self.assertEqual(
                "sha256:" + "e" * 64,
                current_assets["f-unrelated.pdf"]["digest"],
            )
            revised_catalog = json.loads((root / "staging/catalog.json").read_text(encoding="utf-8"))
            revised_unit3 = next(
                entry for entry in revised_catalog["entries"]
                if entry["dest"] == publisher.UNIT3_DEST
            )
            self.assertEqual(2, revised_unit3["rev"])
            self.assertEqual(publisher.APPROVED_COVER_ASSETS[publisher.UNIT3_DEST], revised_unit3["cover"])
            self.assertEqual(publisher.CURRENT_PDF_METADATA[publisher.UNIT3_DEST][1], revised_unit3["sha256"])
            revised_unit12 = next(
                entry for entry in revised_catalog["entries"]
                if entry["dest"] == publisher.UNIT12_DEST
            )
            self.assertEqual(publisher.APPROVED_COVER_ASSETS[publisher.UNIT12_DEST], revised_unit12["cover"])


if __name__ == "__main__":
    unittest.main()
