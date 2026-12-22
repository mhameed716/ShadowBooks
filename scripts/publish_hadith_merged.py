#!/usr/bin/env python3
"""Publish the merged Hadith book (parts 1+2 in one file) to the store.

Limited, additive publishing exactly like the mathematics differentiation
summary: download the two pinned Drive sources in CI, merge and verify
them with ``scripts/merge_hadith_parts.py``, upload the merged PDF over
the existing ``books/hadith-part-1.pdf`` release asset, bump only that
catalog entry's revision (dropping the old separate part 2 catalog entry
if one remains), and upload the catalog last.  Every unrelated
catalog entry and release asset is verified unchanged afterwards; no APK
is built and no other store content is touched.

Fails closed before uploading anything if a source differs from its
pinned published bytes, the merge is not pixel-identical to its sources,
or the live catalog entry is not the known original part 1.
"""
from __future__ import annotations

import hashlib
import json
import os
import shutil
import subprocess
import sys
import tempfile
import time
from http.client import HTTPException
from pathlib import Path
from urllib.error import HTTPError, URLError
from urllib.request import Request, urlopen

ROOT = Path(__file__).resolve().parents[1]
sys.path.insert(0, str(ROOT / "scripts"))

import build_store_catalog as store_catalog  # noqa: E402
import merge_hadith_parts as merger  # noqa: E402

STAGING = ROOT / "app" / "build" / "store-content"
DEST = merger.DEST
# The old separate part 2 destination: if the live catalog still lists it,
# this limited publish drops that entry (its release asset file is left
# untouched; nothing in the app references the destination any more).
DEST_PART2 = "books/hadith-part-2.pdf"
PDF_PATH = STAGING.joinpath(*DEST.split("/"))
CATALOG_PATH = STAGING / "catalog.json"
REPO = "mhameed716/ShadowBooks"
TAG = "store"
CATALOG_URL = f"https://github.com/{REPO}/releases/download/{TAG}/catalog.json"


def sha256_bytes(data: bytes) -> str:
    return hashlib.sha256(data).hexdigest()


def sha256_file(path: Path) -> str:
    digest = hashlib.sha256()
    with path.open("rb") as stream:
        for chunk in iter(lambda: stream.read(1024 * 1024), b""):
            digest.update(chunk)
    return digest.hexdigest()


def fetch_published_catalog(*, expected_size: int, expected_sha256: str) -> dict:
    """Fetch the live catalog matching the release asset's size/digest."""
    request = Request(
        CATALOG_URL,
        headers={
            "User-Agent": "ShadowBooks-Hadith-Publisher",
            "Accept": "application/json",
            "Cache-Control": "no-cache, no-store",
            "Pragma": "no-cache",
        },
    )
    retryable = {408, 425, 429, 500, 502, 503, 504}
    last_error: Exception | None = None
    for attempt in range(4):
        try:
            with urlopen(request, timeout=60) as response:
                payload = response.read()
            if len(payload) != expected_size:
                raise ValueError(
                    f"Published catalog size mismatch: expected {expected_size}, "
                    f"received {len(payload)}"
                )
            if sha256_bytes(payload) != expected_sha256:
                raise ValueError(
                    "Downloaded catalog SHA-256 differs from the current release asset"
                )
            catalog = json.loads(payload.decode("utf-8-sig"))
            if not isinstance(catalog, dict) or catalog.get("version") != 1:
                raise ValueError("The published store catalog has an unsupported format")
            entries = catalog.get("entries")
            if not isinstance(entries, list) or any(
                not isinstance(entry, dict) for entry in entries
            ):
                raise ValueError("The published store catalog has invalid entries")
            return catalog
        except HTTPError as error:
            if error.code not in retryable:
                raise RuntimeError(
                    f"Could not fetch the published store catalog (HTTP {error.code})"
                ) from error
            last_error = error
        except (URLError, TimeoutError, OSError, HTTPException) as error:
            last_error = error
        if attempt < 3:
            time.sleep(2**attempt)
    raise RuntimeError(
        f"Could not fetch the current published catalog after four attempts ({last_error})"
    ) from last_error


def gh_json(arguments: list[str]) -> dict:
    result = subprocess.run(
        ["gh", *arguments], check=True, capture_output=True, text=True
    )
    value = json.loads(result.stdout)
    if not isinstance(value, dict):
        raise ValueError("GitHub CLI returned an unexpected JSON response")
    return value


def release_assets() -> dict[str, dict]:
    release = gh_json(["api", f"repos/{REPO}/releases/tags/{TAG}"])
    assets: dict[str, dict] = {}
    for asset in release.get("assets", []):
        if not isinstance(asset, dict) or not asset.get("name"):
            continue
        name = str(asset["name"])
        if name in assets:
            raise ValueError(f"The store release has duplicate asset names: {name}")
        assets[name] = asset
    return assets


def asset_signature(asset: dict | None) -> tuple[int | None, str | None] | None:
    if asset is None:
        return None
    return asset.get("size"), asset.get("digest")


def verify_asset(assets: dict[str, dict], name: str, size: int, digest: str) -> None:
    asset = assets.get(name)
    if (
        asset is None
        or asset.get("size") != size
        or asset.get("digest") != f"sha256:{digest}"
    ):
        raise ValueError(f"Uploaded store asset failed verification: {name}")


def validate_previous_asset(assets: dict[str, dict], entry: dict, *, label: str) -> None:
    name = str(entry.get("asset", ""))
    size = entry.get("size")
    digest = str(entry.get("sha256", "")).lower()
    actual = assets.get(name)
    if (
        not name
        or type(size) is not int
        or not isinstance(actual, dict)
        or actual.get("size") != size
        or actual.get("digest") != f"sha256:{digest}"
    ):
        raise ValueError(f"Existing {label} catalog entry does not match its release asset")


def verify_other_assets_unchanged(
    before: dict[str, dict], after: dict[str, dict], allowed: set[str]
) -> None:
    before_unrelated = set(before) - allowed
    after_unrelated = set(after) - allowed
    if before_unrelated != after_unrelated:
        raise ValueError("Publishing unexpectedly added or removed an unrelated asset")
    for name in sorted(before_unrelated):
        if asset_signature(before[name]) != asset_signature(after[name]):
            raise ValueError(f"Publishing unexpectedly changed an unrelated asset: {name}")


def upload_one(path: Path, asset_name: str, temp_dir: Path) -> None:
    staged = temp_dir / asset_name
    shutil.copyfile(path, staged)
    subprocess.run(
        ["gh", "release", "upload", TAG, str(staged), "--clobber", "--repo", REPO],
        check=True,
    )


def merge_catalog(catalog: dict, new_entry: dict) -> tuple[dict, str | None]:
    """Swap in the merged Hadith entry and drop the old part 2 entry if any.

    Returns the updated catalog plus the SHA-256 of the removed part 2
    entry (``None`` when the live catalog had none).  Every other entry is
    verified byte-identical to the live catalog.
    """
    entries = catalog.get("entries")
    if not isinstance(entries, list):
        raise ValueError("The published store catalog has invalid entries")
    if [e for e in entries if e.get("dest") == DEST].__len__() != 1:
        raise ValueError("The published catalog must contain exactly one Hadith entry")
    removed_part2_sha: str | None = None
    updated_entries: list[dict] = []
    for entry in entries:
        dest = entry.get("dest")
        if dest == DEST:
            updated_entries.append(dict(new_entry))
        elif dest == DEST_PART2:
            removed_part2_sha = str(entry.get("sha256", "")).lower() or None
        else:
            updated_entries.append(entry)
    old_retained = [
        e for e in entries if e.get("dest") not in (DEST, DEST_PART2)
    ]
    new_retained = [
        e for e in updated_entries if e.get("dest") not in (DEST, DEST_PART2)
    ]
    if new_retained != old_retained:
        raise ValueError("Catalog merge unexpectedly changed another entry")
    updated = dict(catalog)
    updated["entries"] = updated_entries
    return updated, removed_part2_sha


def main() -> int:
    with tempfile.TemporaryDirectory(prefix="shadowbooks-hadith-merged-") as temporary:
        workdir = Path(temporary)
        result_merge = merger.merge_downloaded(workdir, PDF_PATH)
        merged_sha = result_merge["merged_sha256"]
        merged_size = result_merge["merged_bytes"]
        merged_pages = result_merge["merged_pages"]

        assets_before = release_assets()
        catalog_asset = assets_before.get("catalog.json")
        if catalog_asset is None:
            raise ValueError("The store release has no catalog.json asset")
        catalog_size = catalog_asset.get("size")
        catalog_digest = str(catalog_asset.get("digest", ""))
        if (
            type(catalog_size) is not int
            or catalog_size <= 0
            or not catalog_digest.startswith("sha256:")
            or len(catalog_digest) != len("sha256:") + 64
        ):
            raise ValueError("The store release catalog has no valid SHA-256/size metadata")
        catalog = fetch_published_catalog(
            expected_size=catalog_size,
            expected_sha256=catalog_digest.removeprefix("sha256:").lower(),
        )
        matches = [e for e in catalog["entries"] if e.get("dest") == DEST]
        if len(matches) != 1:
            raise ValueError("The published catalog must contain exactly one Hadith entry")
        old = matches[0]

        pdf_asset = store_catalog.asset_name(DEST)
        cover_asset = store_catalog.cover_name(DEST)
        if old.get("asset") != pdf_asset:
            raise ValueError("Existing Hadith entry uses an unexpected release-asset name")
        validate_previous_asset(assets_before, old, label="Hadith PDF")
        old_revision = old.get("rev", 1)
        if type(old_revision) is not int or old_revision < 1:
            raise ValueError("Existing Hadith entry has an invalid revision number")
        old_sha = str(old.get("sha256", "")).lower()

        cover_path = STAGING / "covers" / cover_asset
        cover = store_catalog.make_cover(PDF_PATH, cover_path)
        if cover is None:
            raise ValueError("Could not render the merged Hadith cover")
        cover_size, cover_sha = cover

        if old_sha == merged_sha:
            # Already published by an earlier run: verify and stop cleanly.
            verify_asset(assets_before, pdf_asset, merged_size, merged_sha)
            print(json.dumps({
                "status": "already_published_hadith_merged",
                "dest": DEST,
                "revision": old_revision,
                "pdf_asset": pdf_asset,
                "pdf_bytes": merged_size,
                "pdf_sha256": merged_sha,
                "pdf_pages": merged_pages,
                "apk_built_or_published": False,
            }, ensure_ascii=False, indent=2))
            return 0
        if old_sha != merger.PART1_SHA256:
            raise ValueError(
                "Existing Hadith entry is neither the pinned original part 1 "
                f"nor the merged file (entry sha256={old_sha})"
            )
        if old.get("cover") == cover_asset:
            validate_previous_asset(
                assets_before,
                {"asset": cover_asset, "size": old.get("coverSize"),
                 "sha256": old.get("coverSha256")},
                label="Hadith cover",
            )

        new_entry = dict(old)
        new_entry.update({
            "size": merged_size,
            "sha256": merged_sha,
            "rev": old_revision + 1,
            "asset": pdf_asset,
            "cover": cover_asset,
            "coverSize": cover_size,
            "coverSha256": cover_sha,
        })
        updated, removed_part2_sha = merge_catalog(catalog, new_entry)
        payload = json.dumps(updated, ensure_ascii=False, indent=1) + "\n"
        CATALOG_PATH.parent.mkdir(parents=True, exist_ok=True)
        CATALOG_PATH.write_text(payload, encoding="utf-8")
        new_catalog_sha = sha256_bytes(payload.encode("utf-8"))
        allowed = {pdf_asset, cover_asset, "catalog.json"}

        upload_dir = workdir / "upload"
        upload_dir.mkdir()
        if asset_signature(assets_before.get(pdf_asset)) != (
            merged_size, f"sha256:{merged_sha}"
        ):
            upload_one(PDF_PATH, pdf_asset, upload_dir)
        if asset_signature(assets_before.get(cover_asset)) != (
            cover_size, f"sha256:{cover_sha}"
        ):
            upload_one(cover_path, cover_asset, upload_dir)

        assets_after_content = release_assets()
        verify_asset(assets_after_content, pdf_asset, merged_size, merged_sha)
        verify_asset(assets_after_content, cover_asset, cover_size, cover_sha)
        verify_other_assets_unchanged(assets_before, assets_after_content, allowed)

        upload_one(CATALOG_PATH, "catalog.json", upload_dir)

        assets_after = release_assets()
        verify_asset(assets_after, pdf_asset, merged_size, merged_sha)
        verify_asset(assets_after, cover_asset, cover_size, cover_sha)
        verify_asset(
            assets_after, "catalog.json",
            CATALOG_PATH.stat().st_size, new_catalog_sha,
        )
        verify_other_assets_unchanged(assets_before, assets_after, allowed)

        summary = {
            "status": "published_hadith_merged_only",
            "dest": DEST,
            "previous_revision": old_revision,
            "revision": old_revision + 1,
            "pdf_asset": pdf_asset,
            "pdf_bytes": merged_size,
            "pdf_sha256": merged_sha,
            "pdf_pages": merged_pages,
            "part1_pages": result_merge["part1"]["pages"],
            "part2_pages": result_merge["part2"]["pages"],
            "part2_front_pages_skipped": result_merge["skipped_part2_front_pages"],
            "removed_part2_catalog_entry_sha256": removed_part2_sha,
            "cover_asset": cover_asset,
            "cover_bytes": cover_size,
            "cover_sha256": cover_sha,
            "catalog_bytes": CATALOG_PATH.stat().st_size,
            "catalog_sha256": new_catalog_sha,
            "other_release_assets_changed": False,
            "apk_built_or_published": False,
        }
        print(json.dumps(summary, ensure_ascii=False, indent=2))
        step_summary = os.environ.get("GITHUB_STEP_SUMMARY")
        if step_summary:
            with open(step_summary, "a", encoding="utf-8") as stream:
                stream.write("## Hadith merged publish\n\n")
                stream.write("```json\n" + json.dumps(summary, ensure_ascii=False, indent=2) + "\n```\n")
        return 0


if __name__ == "__main__":
    raise SystemExit(main())
