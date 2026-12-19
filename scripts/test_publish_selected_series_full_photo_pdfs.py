from __future__ import annotations

import copy
from contextlib import redirect_stdout
import hashlib
import io
import sys
import tempfile
import unittest
from pathlib import Path
from urllib.error import URLError
from unittest import mock

sys.path.insert(0, str(Path(__file__).resolve().parent))
import publish_selected_series_full_photo_pdfs as publisher  # noqa: E402


class FullPhotoStorePublisherTests(unittest.TestCase):
    def old_entry(self, dest: str) -> dict[str, object]:
        if dest == publisher.UNIT12_DEST:
            size, digest = publisher.UNIT12_OLD_SIZE, publisher.UNIT12_OLD_SHA256
        elif dest == publisher.UNIT3_DEST:
            size, digest = publisher.UNIT3_OLD_SIZE, publisher.UNIT3_OLD_SHA256
        else:
            raise AssertionError(dest)
        cover_size, cover_digest = publisher.OLD_COVER_METADATA[dest]
        return {
            "dest": dest,
            "size": size,
            "sha256": digest,
            "rev": 1,
            "asset": publisher.PUBLISHED_ASSETS[dest][0],
            "added": "2026-12-19",
            "cover": publisher.PUBLISHED_ASSETS[dest][1],
            "coverSize": cover_size,
            "coverSha256": cover_digest,
        }

    def candidate(self, dest: str) -> tuple[int, str, tuple[int, str]]:
        if dest == publisher.UNIT12_DEST:
            return (
                57_686_203,
                "a02304e6d2d177e2f4bb33ab26479c0ef82f86722b9559b739e73d454fa0b72f",
                publisher.OLD_COVER_METADATA[dest],
            )
        return (
            18_142_832,
            "8c4504ba8e4b6455b80acb35d98f4acee2663889df5de9b84c1e0c51bac7d012",
            (52_000, "b" * 64),
        )

    def test_revises_only_pdf_and_cover_metadata_for_each_target(self) -> None:
        for dest in (publisher.UNIT12_DEST, publisher.UNIT3_DEST):
            with self.subTest(dest=dest):
                size, digest, cover = self.candidate(dest)
                revised = publisher.revised_entry(self.old_entry(dest), dest, size, digest, cover)
                self.assertEqual(2, revised["rev"])
                self.assertEqual(size, revised["size"])
                self.assertEqual(digest, revised["sha256"])
                self.assertEqual(cover[0], revised["coverSize"])
                self.assertEqual(cover[1], revised["coverSha256"])
                self.assertEqual("2026-12-19", revised["added"])
                self.assertEqual(publisher.PUBLISHED_ASSETS[dest][0], revised["asset"])

    def test_repeated_candidate_keeps_revision(self) -> None:
        dest = publisher.UNIT3_DEST
        size, digest, cover = self.candidate(dest)
        current = publisher.revised_entry(self.old_entry(dest), dest, size, digest, cover)
        repeated = publisher.revised_entry(current, dest, size, digest, cover)
        self.assertEqual(2, repeated["rev"])
        self.assertEqual(current, repeated)

    def test_merge_replaces_only_two_entries_and_preserves_others(self) -> None:
        other = {"dest": "books/study/other.pdf", "size": 9_999}
        old12 = self.old_entry(publisher.UNIT12_DEST)
        old3 = self.old_entry(publisher.UNIT3_DEST)
        original = {"version": 1, "entries": [other, old3, old12]}
        snapshot = copy.deepcopy(original)
        candidates = {}
        for dest in (publisher.UNIT12_DEST, publisher.UNIT3_DEST):
            size, digest, cover = self.candidate(dest)
            candidates[dest] = publisher.revised_entry(self.old_entry(dest), dest, size, digest, cover)

        updated = publisher.merge_catalog(original, candidates)

        self.assertEqual(snapshot, original)
        self.assertEqual(3, len(updated["entries"]))
        self.assertEqual(other, updated["entries"][0])
        self.assertEqual(candidates[publisher.UNIT3_DEST], updated["entries"][1])
        self.assertEqual(candidates[publisher.UNIT12_DEST], updated["entries"][2])

    def test_refuses_unknown_pdf_bytes(self) -> None:
        dest = publisher.UNIT12_DEST
        old = self.old_entry(dest)
        old["sha256"] = "0" * 64
        size, digest, cover = self.candidate(dest)
        with self.assertRaisesRegex(ValueError, "neither the known nor candidate version"):
            publisher.revised_entry(old, dest, size, digest, cover)

    def test_refuses_missing_or_duplicate_target_entries(self) -> None:
        candidates = {}
        for dest in (publisher.UNIT12_DEST, publisher.UNIT3_DEST):
            size, digest, cover = self.candidate(dest)
            candidates[dest] = publisher.revised_entry(self.old_entry(dest), dest, size, digest, cover)
        with self.assertRaisesRegex(ValueError, "Expected exactly one published entry"):
            publisher.merge_catalog({"version": 1, "entries": []}, candidates)
        with self.assertRaisesRegex(ValueError, "Expected exactly one published entry"):
            publisher.merge_catalog(
                {"version": 1, "entries": [self.old_entry(publisher.UNIT12_DEST)]},
                candidates,
            )
        with self.assertRaisesRegex(ValueError, "Expected exactly one published entry"):
            publisher.merge_catalog(
                {
                    "version": 1,
                    "entries": [
                        self.old_entry(publisher.UNIT12_DEST),
                        self.old_entry(publisher.UNIT12_DEST),
                        self.old_entry(publisher.UNIT3_DEST),
                    ],
                },
                candidates,
            )

    def release_assets(self) -> dict[str, dict[str, object]]:
        assets = {"catalog.json": {"size": 35_713, "digest": "sha256:" + "c" * 64}}
        for dest in (publisher.UNIT12_DEST, publisher.UNIT3_DEST):
            pdf_size, pdf_digest = publisher.OLD_PDF_METADATA[dest]
            cover_size, cover_digest = publisher.OLD_COVER_METADATA[dest]
            assets[publisher.PUBLISHED_ASSETS[dest][0]] = {
                "size": pdf_size,
                "digest": f"sha256:{pdf_digest}",
            }
            assets[publisher.PUBLISHED_ASSETS[dest][1]] = {
                "size": cover_size,
                "digest": f"sha256:{cover_digest}",
            }
        return assets

    def test_changed_unit3_cover_is_in_upload_allowlist_only_when_uploaded(self) -> None:
        old_entries = {
            dest: self.old_entry(dest)
            for dest in (publisher.UNIT12_DEST, publisher.UNIT3_DEST)
        }
        candidates = {}
        for dest in (publisher.UNIT12_DEST, publisher.UNIT3_DEST):
            size, digest, cover = self.candidate(dest)
            candidates[dest] = publisher.revised_entry(old_entries[dest], dest, size, digest, cover)
        cover_paths = {
            dest: Path(f"/tmp/{publisher.PUBLISHED_ASSETS[dest][1]}")
            for dest in candidates
        }

        jobs, allowed_names = publisher.plan_asset_uploads(
            self.release_assets(), old_entries, candidates, cover_paths
        )

        self.assertEqual(
            [
                publisher.PUBLISHED_ASSETS[publisher.UNIT12_DEST][0],
                publisher.PUBLISHED_ASSETS[publisher.UNIT3_DEST][0],
                publisher.PUBLISHED_ASSETS[publisher.UNIT3_DEST][1],
            ],
            [name for _, name in jobs],
        )
        self.assertIn(publisher.PUBLISHED_ASSETS[publisher.UNIT3_DEST][1], allowed_names)
        self.assertNotIn(publisher.PUBLISHED_ASSETS[publisher.UNIT12_DEST][1], allowed_names)
        self.assertIn("catalog.json", allowed_names)

    def test_already_uploaded_candidates_do_not_schedule_cover_uploads(self) -> None:
        old_entries = {
            dest: self.old_entry(dest)
            for dest in (publisher.UNIT12_DEST, publisher.UNIT3_DEST)
        }
        candidates = {}
        assets = self.release_assets()
        for dest in (publisher.UNIT12_DEST, publisher.UNIT3_DEST):
            size, digest, cover = self.candidate(dest)
            candidates[dest] = publisher.revised_entry(old_entries[dest], dest, size, digest, cover)
            assets[publisher.PUBLISHED_ASSETS[dest][0]] = {
                "size": size,
                "digest": f"sha256:{digest}",
            }
            assets[publisher.PUBLISHED_ASSETS[dest][1]] = {
                "size": cover[0],
                "digest": f"sha256:{cover[1]}",
            }
        candidate_entries = {dest: dict(entry) for dest, entry in candidates.items()}
        cover_paths = {
            dest: Path(f"/tmp/{publisher.PUBLISHED_ASSETS[dest][1]}")
            for dest in candidates
        }

        jobs, allowed_names = publisher.plan_asset_uploads(
            assets, candidate_entries, candidates, cover_paths
        )

        self.assertEqual([], jobs)
        self.assertNotIn(publisher.PUBLISHED_ASSETS[publisher.UNIT3_DEST][1], allowed_names)
        self.assertIn(publisher.PUBLISHED_ASSETS[publisher.UNIT3_DEST][0], allowed_names)

    def test_catalog_bytes_are_verified_against_release_metadata(self) -> None:
        payload = b'{"version":1,"entries":[]}'
        digest = hashlib.sha256(payload).hexdigest()
        self.assertEqual(
            {"version": 1, "entries": []},
            publisher.parse_published_catalog(
                payload, expected_size=len(payload), expected_sha256=digest
            ),
        )
        with self.assertRaisesRegex(ValueError, "size mismatch"):
            publisher.parse_published_catalog(
                payload, expected_size=len(payload) + 1, expected_sha256=digest
            )
        with self.assertRaisesRegex(ValueError, "SHA-256"):
            publisher.parse_published_catalog(
                payload, expected_size=len(payload), expected_sha256="0" * 64
            )

    def test_catalog_fetch_retries_tls_eof_and_then_verifies_payload(self) -> None:
        payload = b'{"version":1,"entries":[]}'
        digest = hashlib.sha256(payload).hexdigest()
        with mock.patch.object(
            publisher, "urlopen", side_effect=[URLError("TLS EOF"), io.BytesIO(payload)]
        ) as open_url, mock.patch.object(publisher.time, "sleep") as sleep:
            fetched = publisher.fetch_published_catalog(
                expected_size=len(payload), expected_sha256=digest
            )
        self.assertEqual({"version": 1, "entries": []}, fetched)
        self.assertEqual(2, open_url.call_count)
        sleep.assert_called_once_with(1)

    def test_upload_one_accepts_a_file_already_in_its_staging_directory(self) -> None:
        with tempfile.TemporaryDirectory() as temporary:
            staged = Path(temporary) / "cover.jpg"
            staged.write_bytes(b"cover bytes")
            with mock.patch.object(publisher.subprocess, "run") as run:
                publisher.upload_one(staged, staged.name, Path(temporary))
        run.assert_called_once_with(
            [
                "gh",
                "release",
                "upload",
                publisher.TAG,
                str(staged),
                "--clobber",
                "--repo",
                publisher.REPO,
            ],
            check=True,
        )

    def test_main_uploads_only_two_pdfs_changed_unit3_cover_then_catalog_last(self) -> None:
        with tempfile.TemporaryDirectory() as temporary:
            root = Path(temporary)
            pdf_paths = {
                publisher.UNIT12_DEST: root / "units12.pdf",
                publisher.UNIT3_DEST: root / "unit3.pdf",
            }
            pdf_bytes = {
                publisher.UNIT12_DEST: b"candidate full-photo units 1-2 PDF",
                publisher.UNIT3_DEST: b"candidate full-photo unit 3 PDF",
            }
            for dest, path in pdf_paths.items():
                path.write_bytes(pdf_bytes[dest])
            cover_paths = {
                publisher.UNIT12_DEST: root / "units12-cover.jpg",
                publisher.UNIT3_DEST: root / "unit3-cover.jpg",
            }
            cover_paths[publisher.UNIT12_DEST].write_bytes(b"unchanged unit 1-2 cover")
            cover_paths[publisher.UNIT3_DEST].write_bytes(b"updated unit 3 cover")

            candidates = {}
            for dest in (publisher.UNIT12_DEST, publisher.UNIT3_DEST):
                cover_size, cover_sha = publisher.OLD_COVER_METADATA[dest]
                if dest == publisher.UNIT3_DEST:
                    unit3_cover_bytes = cover_paths[dest].read_bytes()
                    cover_size = len(unit3_cover_bytes)
                    cover_sha = hashlib.sha256(unit3_cover_bytes).hexdigest()
                data = pdf_paths[dest].read_bytes()
                asset_name, cover_name = publisher.PUBLISHED_ASSETS[dest]
                candidates[dest] = {
                    "dest": dest,
                    "size": len(data),
                    "sha256": hashlib.sha256(data).hexdigest(),
                    "asset": asset_name,
                    "cover": cover_name,
                    "coverSize": cover_size,
                    "coverSha256": cover_sha,
                }

            other_entry = {"dest": "books/study/other.pdf", "size": 321, "sha256": "d" * 64}
            old_entries = {
                dest: self.old_entry(dest)
                for dest in (publisher.UNIT12_DEST, publisher.UNIT3_DEST)
            }
            catalog = {
                "version": 1,
                "entries": [other_entry, old_entries[publisher.UNIT12_DEST], old_entries[publisher.UNIT3_DEST]],
            }
            catalog_bytes = b"old catalog placeholder"
            current_assets = self.release_assets()
            current_assets["catalog.json"] = {
                "size": len(catalog_bytes),
                "digest": f"sha256:{hashlib.sha256(catalog_bytes).hexdigest()}",
            }
            current_assets["books/study/other.pdf"] = {"size": 321, "digest": "sha256:" + "d" * 64}
            uploaded: list[str] = []

            def fake_upload(path: Path, asset_name: str, _temp_dir: Path) -> None:
                uploaded.append(asset_name)
                data = path.read_bytes()
                current_assets[asset_name] = {
                    "size": len(data),
                    "digest": f"sha256:{hashlib.sha256(data).hexdigest()}",
                }

            with (
                mock.patch.object(publisher, "PDF_PATHS", pdf_paths),
                mock.patch.object(publisher, "CATALOG_PATH", root / "catalog.json"),
                mock.patch.object(
                    publisher,
                    "build_candidate_metadata",
                    return_value=(candidates, cover_paths),
                ),
                mock.patch.object(publisher, "release_assets", side_effect=lambda: dict(current_assets)),
                mock.patch.object(publisher, "fetch_published_catalog", return_value=catalog),
                mock.patch.object(publisher, "upload_one", side_effect=fake_upload),
                redirect_stdout(io.StringIO()),
            ):
                self.assertEqual(0, publisher.main())

            self.assertEqual(
                [
                    publisher.PUBLISHED_ASSETS[publisher.UNIT12_DEST][0],
                    publisher.PUBLISHED_ASSETS[publisher.UNIT3_DEST][0],
                    publisher.PUBLISHED_ASSETS[publisher.UNIT3_DEST][1],
                    "catalog.json",
                ],
                uploaded,
            )


if __name__ == "__main__":
    unittest.main()
