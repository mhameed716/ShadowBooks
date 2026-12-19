#!/usr/bin/env python3
"""Publish only the two selected-series full-photo PDFs and their catalog entries.

The existing store release is updated in place, without a full sync, app build,
APK, ``store/sources.json`` edit, or changes to unrelated release assets. The
units 1–2 thumbnail must remain byte-identical; unit 3's thumbnail is refreshed
only if the new first full-photo page changes it. The catalog is uploaded last.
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

try:
    import pymupdf as fitz
except ImportError:  # Compatibility with PyMuPDF installations exposing only fitz.
    import fitz  # type: ignore[no-redef]

ROOT = Path(__file__).resolve().parents[1]
STAGING = ROOT / "app/build/store-content"
REPO = "mhameed716/ShadowBooks"
TAG = "store"
CATALOG_URL = f"https://github.com/{REPO}/releases/download/{TAG}/catalog.json"
CATALOG_PATH = STAGING / "catalog.json"

UNIT12_DEST = "books/study/summaries/09-الوحدتان_الأولى_والثانية.pdf"
UNIT3_DEST = "books/study/summaries/09-الوحدة_الثالثة.pdf"
UNIT12_OLD_SIZE = 57_696_950
UNIT12_OLD_SHA256 = "a2c9bc388c26cb1a9e82c8b745852bda94fc2409bdaf9ab7756f54b45c4310f5"
UNIT3_OLD_SIZE = 18_153_384
UNIT3_OLD_SHA256 = "2609710f7c52819b954f821f3bce81ed5e4510b7233ba5e6a8392aba52b0b756"
UNIT12_OLD_COVER_SIZE = 37_474
UNIT12_OLD_COVER_SHA256 = "39c9a714f4add8590af2f2dfa1d04d30a6ffa6c72cc36ef431f83dcb539c2a7c"
UNIT3_OLD_COVER_SIZE = 44_157
UNIT3_OLD_COVER_SHA256 = "9601085756e0da44487c92f39088a7703f6dcf8624fc5ebc861448b5b7d77688"

sys.path.insert(0, str(ROOT / "scripts"))
import build_store_catalog as store_catalog  # noqa: E402

PDF_PATHS = {
    UNIT12_DEST: STAGING.joinpath(*UNIT12_DEST.split("/")),
    UNIT3_DEST: STAGING.joinpath(*UNIT3_DEST.split("/")),
}
OLD_PDF_METADATA = {
    UNIT12_DEST: (UNIT12_OLD_SIZE, UNIT12_OLD_SHA256),
    UNIT3_DEST: (UNIT3_OLD_SIZE, UNIT3_OLD_SHA256),
}
OLD_COVER_METADATA = {
    UNIT12_DEST: (UNIT12_OLD_COVER_SIZE, UNIT12_OLD_COVER_SHA256),
    UNIT3_DEST: (UNIT3_OLD_COVER_SIZE, UNIT3_OLD_COVER_SHA256),
}
EXPECTED_PAGES = {UNIT12_DEST: 23, UNIT3_DEST: 21}
# Keep each already-published asset path stable. Units 1–2 was released under
# its original legacy name before the destination-hash naming convention.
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


def sha256_file(path: Path) -> str:
    digest = hashlib.sha256()
    with path.open("rb") as stream:
        for chunk in iter(lambda: stream.read(1024 * 1024), b""):
            digest.update(chunk)
    return digest.hexdigest()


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
    if not isinstance(catalog.get("entries"), list):
        raise ValueError("The published store catalog has no entries list")
    return catalog


def fetch_published_catalog(*, expected_size: int, expected_sha256: str) -> dict[str, object]:
    """Fetch the live catalog, retry transient TLS/EOF failures, and verify bytes.

    The release API supplies the catalog asset's authoritative size and digest.
    Comparing the downloaded payload to that metadata avoids merging a cached
    or stale catalog while updating the same release.
    """
    request = Request(
        CATALOG_URL,
        headers={
            "User-Agent": "ShadowBooks-Selected-Series-Full-Photo-Publisher",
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
        f"check GitHub release-download TLS connectivity ({last_error})"
    ) from last_error


def find_destination(entries: list[object], dest: str) -> list[dict[str, object]]:
    return [entry for entry in entries if isinstance(entry, dict) and entry.get("dest") == dest]


def validate_current_entry(
    entry: dict[str, object],
    dest: str,
    candidate_size: int,
    candidate_sha256: str,
    candidate_cover: tuple[int, str],
) -> None:
    expected_asset, expected_cover = PUBLISHED_ASSETS[dest]
    if entry.get("dest") != dest or entry.get("asset") != expected_asset:
        raise ValueError(f"Unexpected destination or PDF asset in the {dest} catalog entry")
    if entry.get("cover") != expected_cover:
        raise ValueError(f"Unexpected thumbnail asset in the {dest} catalog entry")
    current_pdf = (entry.get("size"), entry.get("sha256"))
    if current_pdf not in {OLD_PDF_METADATA[dest], (candidate_size, candidate_sha256)}:
        raise ValueError(f"Published PDF bytes for {dest} are neither the known nor candidate version")
    current_cover = (entry.get("coverSize"), entry.get("coverSha256"))
    if current_cover not in {OLD_COVER_METADATA[dest], candidate_cover}:
        raise ValueError(f"Published thumbnail metadata for {dest} is unexpected")
    if type(entry.get("rev")) is not int or entry["rev"] < 1:
        raise ValueError(f"Invalid catalog revision for {dest}")


def revised_entry(
    old: dict[str, object],
    dest: str,
    candidate_size: int,
    candidate_sha256: str,
    candidate_cover: tuple[int, str],
) -> dict[str, object]:
    validate_current_entry(old, dest, candidate_size, candidate_sha256, candidate_cover)
    updated = dict(old)
    if old.get("sha256") != candidate_sha256:
        updated["rev"] = int(old["rev"]) + 1
    updated["size"] = candidate_size
    updated["sha256"] = candidate_sha256
    updated["asset"], updated["cover"] = PUBLISHED_ASSETS[dest]
    updated["coverSize"] = candidate_cover[0]
    updated["coverSha256"] = candidate_cover[1]
    return updated


def merge_catalog(
    catalog: dict[str, object], new_entries: dict[str, dict[str, object]]
) -> dict[str, object]:
    """Replace exactly the two authorized entries and preserve every other one."""
    if set(new_entries) != {UNIT12_DEST, UNIT3_DEST}:
        raise ValueError("Only the units 1–2 and unit 3 entries may be replaced")
    entries = catalog.get("entries")
    if not isinstance(entries, list) or any(not isinstance(entry, dict) for entry in entries):
        raise ValueError("The published store catalog has an invalid entries list")
    target_entries: dict[str, dict[str, object]] = {}
    for dest in (UNIT12_DEST, UNIT3_DEST):
        matches = find_destination(entries, dest)
        if len(matches) != 1:
            raise ValueError(f"Expected exactly one published entry for {dest}")
        target_entries[dest] = matches[0]
        if new_entries[dest].get("dest") != dest:
            raise ValueError(f"Refusing an entry for the wrong destination: {dest}")

    updated_entries = [
        dict(new_entries[str(entry["dest"])])
        if entry is target_entries.get(str(entry.get("dest")))
        else entry
        for entry in entries
    ]
    updated = dict(catalog)
    updated["entries"] = updated_entries

    old_others = [
        entry for entry in entries
        if entry is not target_entries[UNIT12_DEST] and entry is not target_entries[UNIT3_DEST]
    ]
    new_others = [
        entry for entry in updated_entries
        if entry.get("dest") not in {UNIT12_DEST, UNIT3_DEST}
    ]
    if new_others != old_others or len(updated_entries) != len(entries):
        raise ValueError("Catalog merge modified or removed an unrelated entry")
    for dest in (UNIT12_DEST, UNIT3_DEST):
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
        raise ValueError("The store release has no assets list")
    assets: dict[str, dict[str, object]] = {}
    for item in raw_assets:
        if not isinstance(item, dict) or not isinstance(item.get("name"), str):
            raise ValueError("The store release has an invalid asset record")
        name = str(item["name"])
        if name in assets:
            raise ValueError(f"The store release contains duplicate asset names: {name}")
        assets[name] = item
    return assets


def verify_asset(assets: dict[str, dict[str, object]], name: str, size: int, digest: str) -> None:
    asset = assets.get(name)
    if (
        asset is None
        or asset.get("size") != size
        or asset.get("digest") != f"sha256:{digest}"
    ):
        raise ValueError(f"Release asset failed exact size/SHA-256 verification: {name}")


def asset_inventory(assets: dict[str, dict[str, object]]) -> dict[str, tuple[object, object]]:
    return {
        name: (asset.get("size"), asset.get("digest"))
        for name, asset in assets.items()
    }


def assert_only_allowed_assets_changed(
    before: dict[str, dict[str, object]],
    after: dict[str, dict[str, object]],
    allowed_names: set[str],
) -> None:
    before_inventory = asset_inventory(before)
    after_inventory = asset_inventory(after)
    if before_inventory.keys() != after_inventory.keys():
        raise ValueError("The limited publication unexpectedly added or removed release assets")
    for name in before_inventory.keys() - allowed_names:
        if before_inventory[name] != after_inventory[name]:
            raise ValueError(f"The limited publication unexpectedly changed release asset: {name}")


def plan_asset_uploads(
    assets_before: dict[str, dict[str, object]],
    old_entries: dict[str, dict[str, object]],
    candidates: dict[str, dict[str, object]],
    candidate_covers: dict[str, Path],
) -> tuple[list[tuple[Path, str]], set[str]]:
    """Plan content uploads and their allowlist before touching the release."""
    upload_names: set[str] = {"catalog.json"}
    upload_jobs: list[tuple[Path, str]] = []
    for dest in (UNIT12_DEST, UNIT3_DEST):
        old = old_entries[dest]
        candidate = candidates[dest]
        pdf_asset = str(candidate["asset"])
        cover_asset = str(candidate["cover"])
        candidate_size = int(candidate["size"])
        candidate_sha = str(candidate["sha256"])

        published_pdf = assets_before.get(pdf_asset)
        if published_pdf is None:
            raise ValueError(f"Existing PDF release asset is missing: {pdf_asset}")
        release_pdf_state = (published_pdf.get("size"), published_pdf.get("digest"))
        old_pdf_size, old_pdf_sha = OLD_PDF_METADATA[dest]
        allowed_pdf_states = {
            (old_pdf_size, f"sha256:{old_pdf_sha}"),
            (candidate_size, f"sha256:{candidate_sha}"),
        }
        if release_pdf_state not in allowed_pdf_states:
            raise ValueError(f"Unexpected current release PDF state for {dest}")
        if (old.get("size"), old.get("sha256")) not in {
            OLD_PDF_METADATA[dest],
            (candidate_size, candidate_sha),
        }:
            raise ValueError(f"Unexpected current catalog PDF state for {dest}")

        old_cover_size, old_cover_sha = OLD_COVER_METADATA[dest]
        candidate_cover_size = int(candidate["coverSize"])
        candidate_cover_sha = str(candidate["coverSha256"])
        published_cover = assets_before.get(cover_asset)
        if published_cover is None:
            raise ValueError(f"Existing cover release asset is missing: {cover_asset}")
        release_cover_state = (published_cover.get("size"), published_cover.get("digest"))
        allowed_cover_states = {
            (old_cover_size, f"sha256:{old_cover_sha}"),
            (candidate_cover_size, f"sha256:{candidate_cover_sha}"),
        }
        if release_cover_state not in allowed_cover_states:
            raise ValueError(f"Unexpected current release thumbnail state for {dest}")
        if (old.get("coverSize"), old.get("coverSha256")) not in {
            (old_cover_size, old_cover_sha),
            (candidate_cover_size, candidate_cover_sha),
        }:
            raise ValueError(f"Unexpected current catalog thumbnail state for {dest}")

        if release_pdf_state != (candidate_size, f"sha256:{candidate_sha}"):
            upload_jobs.append((PDF_PATHS[dest], pdf_asset))
        # The PDF asset is always allowlisted because it may need replacement.
        upload_names.add(pdf_asset)

        if release_cover_state != (
            candidate_cover_size,
            f"sha256:{candidate_cover_sha}",
        ):
            upload_jobs.append((candidate_covers[dest], cover_asset))
            # Add a cover to the allowlist exactly when its bytes will be uploaded.
            upload_names.add(cover_asset)

    return upload_jobs, upload_names


def upload_one(path: Path, asset_name: str, temp_dir: Path) -> None:
    staged = temp_dir / asset_name
    if path.resolve() != staged.resolve():
        shutil.copyfile(path, staged)
    subprocess.run(
        ["gh", "release", "upload", TAG, str(staged), "--clobber", "--repo", REPO],
        check=True,
    )


def build_candidate_metadata(temp_dir: Path) -> tuple[dict[str, dict[str, object]], dict[str, Path]]:
    entries: dict[str, dict[str, object]] = {}
    covers: dict[str, Path] = {}
    for dest, pdf_path in PDF_PATHS.items():
        if not store_catalog.is_pdf(pdf_path):
            raise ValueError(f"Built full-photo PDF is missing or invalid: {pdf_path}")
        document = fitz.open(pdf_path)
        try:
            expected_pages = EXPECTED_PAGES[dest]
            if document.is_repaired or document.needs_pass or document.page_count != expected_pages:
                raise ValueError(f"{dest} must be a valid {expected_pages}-page PDF before publication")
            if any(page.rotation != 0 for page in document):
                raise ValueError(f"Unexpected PDF page dictionary rotation in {dest}")
        finally:
            document.close()

        size = pdf_path.stat().st_size
        digest = sha256_file(pdf_path)
        asset_name, cover_name = PUBLISHED_ASSETS[dest]
        cover_path = temp_dir / cover_name
        cover = store_catalog.make_cover(pdf_path, cover_path)
        if cover is None:
            raise ValueError(f"Could not render the store thumbnail for {dest}")
        entries[dest] = {
            "dest": dest,
            "size": size,
            "sha256": digest,
            "asset": asset_name,
            "cover": cover_name,
            "coverSize": cover[0],
            "coverSha256": cover[1],
        }
        covers[dest] = cover_path
    return entries, covers


def main() -> int:
    with tempfile.TemporaryDirectory(prefix="shadowbooks-full-photo-pdfs-") as temporary:
        temp_dir = Path(temporary)
        candidates, candidate_covers = build_candidate_metadata(temp_dir)

        # The units 1–2 cover page is unchanged and its release thumbnail must
        # remain byte-for-byte identical. Unit 3's first full photo changes its
        # thumbnail, so that asset is updated only when its digest differs.
        unit12_cover = candidates[UNIT12_DEST]
        if (
            unit12_cover["coverSize"], unit12_cover["coverSha256"]
        ) != OLD_COVER_METADATA[UNIT12_DEST]:
            raise ValueError("Units 1–2 cover changed; refusing to update unrelated cover content")

        assets_before = release_assets()
        catalog_asset = assets_before.get("catalog.json")
        if catalog_asset is None:
            raise ValueError("The published catalog asset is missing from the store release")
        catalog_asset_size = catalog_asset.get("size")
        catalog_asset_digest = catalog_asset.get("digest")
        if (
            type(catalog_asset_size) is not int
            or not isinstance(catalog_asset_digest, str)
            or not catalog_asset_digest.startswith("sha256:")
            or len(catalog_asset_digest) != 71
        ):
            raise ValueError("The published catalog asset has no valid size/SHA-256 metadata")
        catalog = fetch_published_catalog(
            expected_size=catalog_asset_size,
            expected_sha256=catalog_asset_digest.removeprefix("sha256:"),
        )
        entries = catalog["entries"]
        assert isinstance(entries, list)
        old_entries: dict[str, dict[str, object]] = {}
        new_entries: dict[str, dict[str, object]] = {}
        for dest in (UNIT12_DEST, UNIT3_DEST):
            matches = find_destination(entries, dest)
            if len(matches) != 1:
                raise ValueError(f"Expected exactly one published entry for {dest}")
            old_entries[dest] = matches[0]
            candidate = candidates[dest]
            new_entries[dest] = revised_entry(
                matches[0],
                dest,
                int(candidate["size"]),
                str(candidate["sha256"]),
                (int(candidate["coverSize"]), str(candidate["coverSha256"])),
            )
        updated_catalog = merge_catalog(catalog, new_entries)
        catalog_payload = json.dumps(updated_catalog, ensure_ascii=False, indent=1) + "\n"
        CATALOG_PATH.parent.mkdir(parents=True, exist_ok=True)
        CATALOG_PATH.write_text(catalog_payload, encoding="utf-8")
        catalog_size = CATALOG_PATH.stat().st_size
        catalog_digest = hashlib.sha256(catalog_payload.encode("utf-8")).hexdigest()

        upload_jobs, upload_names = plan_asset_uploads(
            assets_before,
            old_entries,
            candidates,
            candidate_covers,
        )
        for path, asset_name in upload_jobs:
            upload_one(path, asset_name, temp_dir)

        assets_after_content = release_assets()
        for dest in (UNIT12_DEST, UNIT3_DEST):
            candidate = candidates[dest]
            verify_asset(
                assets_after_content,
                str(candidate["asset"]),
                int(candidate["size"]),
                str(candidate["sha256"]),
            )
            verify_asset(
                assets_after_content,
                str(candidate["cover"]),
                int(candidate["coverSize"]),
                str(candidate["coverSha256"]),
            )
        assert_only_allowed_assets_changed(assets_before, assets_after_content, upload_names - {"catalog.json"})

        # Keep catalog.json as the last pointer switched to the new revisions.
        upload_one(CATALOG_PATH, "catalog.json", temp_dir)
        assets_after_catalog = release_assets()
        for dest in (UNIT12_DEST, UNIT3_DEST):
            candidate = candidates[dest]
            verify_asset(
                assets_after_catalog,
                str(candidate["asset"]),
                int(candidate["size"]),
                str(candidate["sha256"]),
            )
            verify_asset(
                assets_after_catalog,
                str(candidate["cover"]),
                int(candidate["coverSize"]),
                str(candidate["coverSha256"]),
            )
        verify_asset(assets_after_catalog, "catalog.json", catalog_size, catalog_digest)
        assert_only_allowed_assets_changed(
            assets_before,
            assets_after_catalog,
            upload_names,
        )

        final = {
            "status": "full_photo_selected_series_pdfs_published",
            "store_only": True,
            "app_built_or_released": False,
            "source_images_cropped_or_recompressed": False,
            "updated_pdfs": [],
            "catalog_sha256": catalog_digest,
            "only_release_assets_changed": sorted(upload_names),
            "other_release_assets_preserved": True,
        }
        for dest in (UNIT12_DEST, UNIT3_DEST):
            candidate = candidates[dest]
            final["updated_pdfs"].append(
                {
                    "dest": dest,
                    "pages": EXPECTED_PAGES[dest],
                    "size": candidate["size"],
                    "sha256": candidate["sha256"],
                    "asset": candidate["asset"],
                    "download_url": f"https://github.com/{REPO}/releases/download/{TAG}/{candidate['asset']}",
                    "cover": candidate["cover"],
                    "cover_reuploaded": str(candidate["cover"]) in upload_names,
                }
            )
        print(json.dumps(final, ensure_ascii=False, indent=2))
    return 0


if __name__ == "__main__":
    sys.exit(main())
