#!/usr/bin/env python3
"""Republish the approved selected-series cover under fresh store URLs.

Both chemistry entries point to the same reviewed cover design. Versioned
thumbnail assets and the catalog pointers may change; existing PDFs and all
unrelated release assets remain untouched. No APK is built or released.
"""
from __future__ import annotations

import hashlib
import json
import shutil
import subprocess
import sys
import tempfile
import time
from pathlib import Path
from urllib.error import HTTPError, URLError
from urllib.request import Request, urlopen

ROOT = Path(__file__).resolve().parents[1]
STAGING = ROOT / "app/build/store-content"
CATALOG_PATH = STAGING / "catalog.json"
REPO = "mhameed716/ShadowBooks"
TAG = "store"
CATALOG_URL = f"https://github.com/{REPO}/releases/download/{TAG}/catalog.json"

sys.path.insert(0, str(ROOT / "scripts"))
import build_store_catalog as store_catalog  # noqa: E402
import selected_series_cover  # noqa: E402

UNIT12_DEST = selected_series_cover.UNIT12_DEST
UNIT3_DEST = selected_series_cover.UNIT3_DEST
TARGET_DESTINATIONS = (UNIT12_DEST, UNIT3_DEST)

# Exact current full-photo PDF state. This cover-only publisher refuses to
# modify the catalog if either PDF has changed since the reviewed publication.
CURRENT_PDF_METADATA = {
    UNIT12_DEST: (
        57_686_203,
        "a02304e6d2d177e2f4bb33ab26479c0ef82f86722b9559b739e73d454fa0b72f",
    ),
    UNIT3_DEST: (
        18_142_832,
        "8c4504ba8e4b6455b80acb35d98f4acee2663889df5de9b84c1e0c51bac7d012",
    ),
}
# Existing PDF and thumbnail release assets stay untouched. Publish fresh,
# content-addressed thumbnail URLs so clients/CDNs cannot serve a replaced blob.
PUBLISHED_ASSETS = {
    UNIT12_DEST: (
        "f-046a36bd844ce978ffabae264b802ff3f1be236588d830911cfb82db462726df.pdf",
        "c-046a36bd844ce978ffabae264b802ff3f1be236588d830911cfb82db462726df.jpg",
    ),
    UNIT3_DEST: (
        "f-5ccfe946e5c6951f087719ec1b513bde9945554d9d3a18cea88578d780596b05.pdf",
        "c-5ccfe946e5c6951f087719ec1b513bde9945554d9d3a18cea88578d780596b05.jpg",
    ),
}
APPROVED_COVER_ASSETS = {
    UNIT12_DEST: "c-selected-series-u12-39c9a714f4add8590af2f2dfa1d04d30a6ffa6c72cc36ef431f83dcb539c2a7c.jpg",
    UNIT3_DEST: "c-selected-series-u3-39c9a714f4add8590af2f2dfa1d04d30a6ffa6c72cc36ef431f83dcb539c2a7c.jpg",
}
CURRENT_COVER_METADATA = {
    UNIT12_DEST: (
        37_474,
        "39c9a714f4add8590af2f2dfa1d04d30a6ffa6c72cc36ef431f83dcb539c2a7c",
    ),
    UNIT3_DEST: (
        22_738,
        "6ac3a6458a1adc3d97c1bcdcc5ef0d7195674325ad9acbdd8a9b20c021b6f814",
    ),
}
# PyMuPDF 2.3 renders the approved source cover to the already-published units
# 1–2 thumbnail exactly. A mismatch is treated as a build integrity failure.
APPROVED_COVER_METADATA = (
    37_474,
    "39c9a714f4add8590af2f2dfa1d04d30a6ffa6c72cc36ef431f83dcb539c2a7c",
)


def parse_published_catalog(
    payload: bytes, *, expected_size: int, expected_sha256: str
) -> dict[str, object]:
    if len(payload) != expected_size:
        raise ValueError(
            f"Downloaded catalog size mismatch: expected {expected_size}, received {len(payload)}"
        )
    actual_sha256 = hashlib.sha256(payload).hexdigest()
    if actual_sha256 != expected_sha256:
        raise ValueError("Downloaded catalog SHA-256 does not match the current release asset")
    try:
        catalog = json.loads(payload.decode("utf-8-sig"))
    except (UnicodeDecodeError, json.JSONDecodeError) as error:
        raise ValueError("The published store catalog is not valid UTF-8 JSON") from error
    if not isinstance(catalog, dict) or catalog.get("version") != 1:
        raise ValueError("The published store catalog has an unsupported format")
    entries = catalog.get("entries")
    if not isinstance(entries, list) or any(not isinstance(entry, dict) for entry in entries):
        raise ValueError("The published store catalog has an invalid entries list")
    return catalog


def fetch_published_catalog(*, expected_size: int, expected_sha256: str) -> dict[str, object]:
    """Fetch the live catalog with transient-network retries and exact integrity checks."""
    request = Request(
        CATALOG_URL,
        headers={
            "User-Agent": "ShadowBooks-Selected-Series-Cover-Publisher",
            "Accept": "application/json",
            "Cache-Control": "no-cache, no-store",
            "Pragma": "no-cache",
        },
    )
    retryable_http_statuses = {408, 425, 429, 500, 502, 503, 504}
    last_error: Exception | None = None
    for attempt in range(4):
        try:
            with urlopen(request, timeout=60) as response:
                payload = response.read()
            return parse_published_catalog(
                payload,
                expected_size=expected_size,
                expected_sha256=expected_sha256,
            )
        except HTTPError as error:
            if error.code not in retryable_http_statuses:
                raise RuntimeError(
                    f"Could not fetch the published store catalog (HTTP {error.code})"
                ) from error
            last_error = error
        except (URLError, TimeoutError, OSError) as error:
            last_error = error

        if attempt < 3:
            time.sleep(2**attempt)

    raise RuntimeError(
        "Could not fetch the published store catalog after four attempts; "
        f"check GitHub release-download connectivity ({last_error})"
    ) from last_error


def find_destination(entries: list[object], dest: str) -> list[dict[str, object]]:
    return [entry for entry in entries if isinstance(entry, dict) and entry.get("dest") == dest]


def validate_current_entry(
    entry: dict[str, object],
    dest: str,
    approved_cover: tuple[int, str],
) -> None:
    if dest not in PUBLISHED_ASSETS:
        raise ValueError(f"Unsupported selected-series destination: {dest}")
    expected_pdf_asset, legacy_cover_asset = PUBLISHED_ASSETS[dest]
    if entry.get("dest") != dest or entry.get("asset") != expected_pdf_asset:
        raise ValueError(f"Unexpected destination or PDF asset in the {dest} catalog entry")
    if entry.get("cover") not in {legacy_cover_asset, APPROVED_COVER_ASSETS[dest]}:
        raise ValueError(f"Unexpected thumbnail asset in the {dest} catalog entry")
    if (entry.get("size"), entry.get("sha256")) != CURRENT_PDF_METADATA[dest]:
        raise ValueError(f"Published PDF metadata for {dest} differs from the reviewed full-photo edition")
    current_cover = (entry.get("coverSize"), entry.get("coverSha256"))
    if current_cover not in {CURRENT_COVER_METADATA[dest], approved_cover}:
        raise ValueError(f"Published thumbnail metadata for {dest} is unexpected")
    if type(entry.get("rev")) is not int or entry["rev"] < 1:
        raise ValueError(f"Invalid catalog revision for {dest}")


def revised_entry(
    old: dict[str, object],
    dest: str,
    approved_cover: tuple[int, str],
) -> dict[str, object]:
    validate_current_entry(old, dest, approved_cover)
    updated = dict(old)
    updated["cover"] = APPROVED_COVER_ASSETS[dest]
    updated["coverSize"] = approved_cover[0]
    updated["coverSha256"] = approved_cover[1]
    return updated


def merge_catalog(
    catalog: dict[str, object], approved_cover: tuple[int, str]
) -> dict[str, object]:
    """Update the cover metadata on exactly the two published series entries."""
    entries = catalog.get("entries")
    if not isinstance(entries, list) or any(not isinstance(entry, dict) for entry in entries):
        raise ValueError("The published store catalog has an invalid entries list")

    originals: dict[str, dict[str, object]] = {}
    replacements: dict[str, dict[str, object]] = {}
    for dest in TARGET_DESTINATIONS:
        matches = find_destination(entries, dest)
        if len(matches) != 1:
            raise ValueError(f"Expected exactly one published entry for {dest}")
        originals[dest] = matches[0]
        replacements[dest] = revised_entry(matches[0], dest, approved_cover)

    updated_entries = [
        dict(replacements[str(entry["dest"])])
        if str(entry.get("dest")) in replacements and entry is originals[str(entry["dest"])]
        else entry
        for entry in entries
    ]
    updated = dict(catalog)
    updated["entries"] = updated_entries

    if len(updated_entries) != len(entries):
        raise ValueError("Catalog merge changed the number of entries")
    old_others = [entry for entry in entries if entry.get("dest") not in replacements]
    new_others = [entry for entry in updated_entries if entry.get("dest") not in replacements]
    if old_others != new_others:
        raise ValueError("Catalog merge unexpectedly modified or removed another store entry")
    for dest in TARGET_DESTINATIONS:
        if len(find_destination(updated_entries, dest)) != 1:
            raise ValueError(f"Catalog merge did not retain exactly one entry for {dest}")
    return updated


def gh_json(arguments: list[str]) -> dict[str, object]:
    result = subprocess.run(["gh", *arguments], check=True, capture_output=True, text=True)
    value = json.loads(result.stdout)
    if not isinstance(value, dict):
        raise ValueError("GitHub CLI returned an unexpected JSON response")
    return value


def release_assets() -> dict[str, dict[str, object]]:
    release = gh_json(["api", f"repos/{REPO}/releases/tags/{TAG}"])
    raw_assets = release.get("assets")
    if not isinstance(raw_assets, list):
        raise ValueError("GitHub returned a release without an assets list")
    result: dict[str, dict[str, object]] = {}
    for asset in raw_assets:
        if not isinstance(asset, dict) or not asset.get("name"):
            continue
        name = str(asset["name"])
        if name in result:
            raise ValueError(f"The store release has a duplicate asset name: {name}")
        result[name] = asset
    return result


def verify_asset(
    assets: dict[str, dict[str, object]],
    name: str,
    size: int,
    digest: str,
) -> None:
    asset = assets.get(name)
    if asset is None or asset.get("size") != size or asset.get("digest") != f"sha256:{digest}":
        raise ValueError(f"Release asset failed exact size/SHA-256 verification: {name}")


def asset_inventory(
    assets: dict[str, dict[str, object]],
) -> dict[str, tuple[object, object]]:
    return {name: (asset.get("size"), asset.get("digest")) for name, asset in assets.items()}


def assert_only_allowed_assets_changed(
    before: dict[str, dict[str, object]],
    after: dict[str, dict[str, object]],
    allowed_names: set[str],
) -> None:
    old_inventory = asset_inventory(before)
    new_inventory = asset_inventory(after)
    removed = old_inventory.keys() - new_inventory.keys()
    added = new_inventory.keys() - old_inventory.keys()
    if removed:
        raise ValueError(f"The limited cover publication unexpectedly removed release assets: {sorted(removed)}")
    if added - allowed_names:
        raise ValueError(f"The limited cover publication unexpectedly added release assets: {sorted(added - allowed_names)}")
    for name in old_inventory.keys() - allowed_names:
        if old_inventory[name] != new_inventory[name]:
            raise ValueError(f"The limited cover publication unexpectedly changed asset: {name}")


def upload_one(path: Path, asset_name: str, temp_dir: Path) -> None:
    staged = temp_dir / asset_name
    if path.resolve() != staged.resolve():
        shutil.copyfile(path, staged)
    subprocess.run(
        ["gh", "release", "upload", TAG, str(staged), "--clobber", "--repo", REPO],
        check=True,
    )


def build_approved_cover_paths() -> tuple[dict[str, Path], tuple[int, str]]:
    paths = {
        dest: STAGING / "covers" / APPROVED_COVER_ASSETS[dest]
        for dest in TARGET_DESTINATIONS
    }
    metadata = selected_series_cover.render_thumbnail(paths[UNIT12_DEST])
    if metadata != APPROVED_COVER_METADATA:
        raise ValueError(
            "Rendered selected-series cover differs from the approved/published units 1–2 thumbnail"
        )
    shutil.copyfile(paths[UNIT12_DEST], paths[UNIT3_DEST])
    return paths, metadata


def main() -> int:
    STAGING.mkdir(parents=True, exist_ok=True)
    candidate_covers, approved_cover = build_approved_cover_paths()

    with tempfile.TemporaryDirectory(prefix="shadowbooks-series-cover-") as temporary:
        temp_dir = Path(temporary)
        assets_before = release_assets()
        catalog_asset = assets_before.get("catalog.json")
        if catalog_asset is None:
            raise ValueError("The published store catalog is missing")
        catalog_size = catalog_asset.get("size")
        catalog_digest = catalog_asset.get("digest")
        if (
            type(catalog_size) is not int
            or not isinstance(catalog_digest, str)
            or not catalog_digest.startswith("sha256:")
            or len(catalog_digest) != 71
        ):
            raise ValueError("The published catalog has no valid size/SHA-256 metadata")

        for dest in TARGET_DESTINATIONS:
            pdf_asset, legacy_cover_asset = PUBLISHED_ASSETS[dest]
            pdf_size, pdf_sha = CURRENT_PDF_METADATA[dest]
            verify_asset(assets_before, pdf_asset, pdf_size, pdf_sha)
            legacy_cover = assets_before.get(legacy_cover_asset)
            if legacy_cover is None:
                raise ValueError(f"The legacy published thumbnail asset is missing: {legacy_cover_asset}")
            legacy_cover_state = (legacy_cover.get("size"), legacy_cover.get("digest"))
            allowed_cover_states = {
                (CURRENT_COVER_METADATA[dest][0], f"sha256:{CURRENT_COVER_METADATA[dest][1]}"),
                (approved_cover[0], f"sha256:{approved_cover[1]}"),
            }
            if legacy_cover_state not in allowed_cover_states:
                raise ValueError(f"Unexpected legacy thumbnail asset state for {dest}")
            if (
                candidate_covers[dest].stat().st_size != approved_cover[0]
                or hashlib.sha256(candidate_covers[dest].read_bytes()).hexdigest() != approved_cover[1]
            ):
                raise ValueError(f"Staged thumbnail failed integrity verification: {APPROVED_COVER_ASSETS[dest]}")
            versioned_cover = assets_before.get(APPROVED_COVER_ASSETS[dest])
            if versioned_cover is not None and (
                versioned_cover.get("size"), versioned_cover.get("digest")
            ) != (approved_cover[0], f"sha256:{approved_cover[1]}"):
                raise ValueError(f"Versioned thumbnail asset has unexpected bytes: {APPROVED_COVER_ASSETS[dest]}")

        catalog = fetch_published_catalog(
            expected_size=catalog_size,
            expected_sha256=catalog_digest.removeprefix("sha256:"),
        )
        updated = merge_catalog(catalog, approved_cover)
        catalog_payload = json.dumps(updated, ensure_ascii=False, indent=1) + "\n"
        CATALOG_PATH.parent.mkdir(parents=True, exist_ok=True)
        CATALOG_PATH.write_text(catalog_payload, encoding="utf-8")
        new_catalog_size = CATALOG_PATH.stat().st_size
        new_catalog_digest = hashlib.sha256(catalog_payload.encode("utf-8")).hexdigest()

        uploaded_covers: set[str] = set()
        for dest in TARGET_DESTINATIONS:
            asset_name = APPROVED_COVER_ASSETS[dest]
            published = assets_before.get(asset_name)
            if published is None or (published.get("size"), published.get("digest")) != (
                approved_cover[0], f"sha256:{approved_cover[1]}"
            ):
                upload_one(candidate_covers[dest], asset_name, temp_dir)
                uploaded_covers.add(asset_name)

        assets_after_covers = release_assets()
        for dest in TARGET_DESTINATIONS:
            verify_asset(assets_after_covers, PUBLISHED_ASSETS[dest][0], *CURRENT_PDF_METADATA[dest])
            verify_asset(
                assets_after_covers,
                APPROVED_COVER_ASSETS[dest],
                approved_cover[0],
                approved_cover[1],
            )
        assert_only_allowed_assets_changed(assets_before, assets_after_covers, uploaded_covers)

        catalog_changed = updated != catalog
        if catalog_changed:
            upload_one(CATALOG_PATH, "catalog.json", temp_dir)

        assets_after = release_assets()
        for dest in TARGET_DESTINATIONS:
            verify_asset(assets_after, PUBLISHED_ASSETS[dest][0], *CURRENT_PDF_METADATA[dest])
            verify_asset(
                assets_after,
                APPROVED_COVER_ASSETS[dest],
                approved_cover[0],
                approved_cover[1],
            )
        if catalog_changed:
            verify_asset(assets_after, "catalog.json", new_catalog_size, new_catalog_digest)
        else:
            verify_asset(assets_after, "catalog.json", catalog_size, catalog_digest.removeprefix("sha256:"))
        allowed_final_changes = set(uploaded_covers)
        if catalog_changed:
            allowed_final_changes.add("catalog.json")
        assert_only_allowed_assets_changed(assets_before, assets_after, allowed_final_changes)

        result = {
            "status": "selected_series_cover_published" if catalog_changed or uploaded_covers else "already_current",
            "store_only": True,
            "source": "editorial/chemistry/selected-series/cover-original.jpg",
            "cover_size": approved_cover[0],
            "cover_sha256": approved_cover[1],
            "updated_entries": [],
            "uploaded_assets": sorted(allowed_final_changes),
            "pdfs_unchanged": True,
            "unrelated_release_assets_changed": False,
            "app_built_or_released": False,
            "store_sources_json_modified": False,
            "catalog_size": new_catalog_size if catalog_changed else catalog_size,
            "catalog_sha256": new_catalog_digest if catalog_changed else catalog_digest.removeprefix("sha256:"),
        }
        for dest in TARGET_DESTINATIONS:
            entry = next(
                item for item in updated["entries"]
                if isinstance(item, dict) and item.get("dest") == dest
            )
            result["updated_entries"].append(
                {
                    "dest": dest,
                    "pdf_asset": PUBLISHED_ASSETS[dest][0],
                    "pdf_size": CURRENT_PDF_METADATA[dest][0],
                    "pdf_sha256": CURRENT_PDF_METADATA[dest][1],
                    "cover_asset": APPROVED_COVER_ASSETS[dest],
                    "cover_size": entry["coverSize"],
                    "cover_sha256": entry["coverSha256"],
                    "cover_reuploaded": APPROVED_COVER_ASSETS[dest] in uploaded_covers,
                    "pdf_revision": entry["rev"],
                }
            )
        print(json.dumps(result, ensure_ascii=False, indent=2))
    return 0


if __name__ == "__main__":
    raise SystemExit(main())
