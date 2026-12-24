#!/usr/bin/env python3
"""Publish only the math differentiation PDF, its card cover, and a catalog update.

This is intentionally not a full store sync: every unrelated catalog entry and
release asset is preserved, the PDF and thumbnail are verified before the live
catalog pointer is switched, and no APK or other store content is touched.
"""
from __future__ import annotations

import hashlib
import json
import shutil
import subprocess
import tempfile
import time
from datetime import datetime
from http.client import HTTPException
from pathlib import Path
from urllib.error import HTTPError, URLError
from urllib.request import Request, urlopen

try:
    import pymupdf as fitz
except ImportError:  # Compatibility with PyMuPDF installations exposing only fitz.
    import fitz  # type: ignore[no-redef]

ROOT = Path(__file__).resolve().parents[1]
STAGING = ROOT / "app/build/store-content"
DEST = "books/study/summaries/12-التفاضل.pdf"
PDF_PATH = STAGING.joinpath(*DEST.split("/"))
CATALOG_PATH = STAGING / "catalog.json"
REPO = "mhameed716/ShadowBooks"
TAG = "store"
CATALOG_URL = f"https://github.com/{REPO}/releases/download/{TAG}/catalog.json"
INTAKE_PATH = ROOT / "editorial/mathematics/differentiation/intake.json"

import sys

sys.path.insert(0, str(ROOT / "scripts"))
import build_store_catalog as store_catalog  # noqa: E402


def sha256(data: bytes) -> str:
    return hashlib.sha256(data).hexdigest()


def sha256_file(path: Path) -> str:
    digest = hashlib.sha256()
    with path.open("rb") as stream:
        for chunk in iter(lambda: stream.read(1024 * 1024), b""):
            digest.update(chunk)
    return digest.hexdigest()


def fetch_published_catalog(*, expected_size: int, expected_sha256: str) -> dict:
    """Fetch a catalog matching GitHub's current release-asset metadata.

    The release API supplies the authoritative size and digest, so a cached or
    stale download can never be merged into a newer store catalog by mistake.
    Transient release-download EOF/TLS failures are retried.
    """
    request = Request(
        CATALOG_URL,
        headers={
            "User-Agent": "ShadowBooks-Math-Summary-Publisher",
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
            if len(payload) != expected_size:
                raise ValueError(
                    f"Published catalog size mismatch: expected {expected_size}, received {len(payload)}"
                )
            if sha256(payload) != expected_sha256:
                raise ValueError("Downloaded catalog SHA-256 differs from the current release asset")
            catalog = json.loads(payload.decode("utf-8-sig"))
            if not isinstance(catalog, dict) or catalog.get("version") != 1:
                raise ValueError("The published store catalog has an unsupported format")
            entries = catalog.get("entries")
            if not isinstance(entries, list) or any(not isinstance(entry, dict) for entry in entries):
                raise ValueError("The published store catalog has an invalid entries list")
            return catalog
        except HTTPError as error:
            if error.code not in retryable_http_statuses:
                raise RuntimeError(
                    f"Could not fetch the published store catalog (HTTP {error.code})"
                ) from error
            last_error = error
        except (URLError, TimeoutError, OSError, HTTPException) as error:
            last_error = error
        if attempt < 3:
            time.sleep(2**attempt)
    raise RuntimeError(
        "Could not fetch the current published catalog after four attempts; "
        f"check GitHub release-download connectivity ({last_error})"
    ) from last_error


def find_destination(entries: list[dict], dest: str) -> list[dict]:
    return [entry for entry in entries if entry.get("dest") == dest]


def gh_json(arguments: list[str]) -> dict:
    result = subprocess.run(["gh", *arguments], check=True, capture_output=True, text=True)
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


def verify_asset(assets: dict[str, dict], name: str, path: Path, digest: str) -> None:
    asset = assets.get(name)
    if (
        asset is None
        or asset.get("size") != path.stat().st_size
        or asset.get("digest") != f"sha256:{digest}"
    ):
        raise ValueError(f"Uploaded store asset failed SHA-256/size verification: {name}")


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
        raise ValueError(f"Existing {label} catalog entry does not match its GitHub release asset")


def store_entry_added_date() -> str:
    intake = json.loads(INTAKE_PATH.read_text(encoding="utf-8"))
    value = intake.get("store_entry_added_date") if isinstance(intake, dict) else None
    if not isinstance(value, str):
        raise ValueError("The intake must record a first-publication date for the store entry")
    try:
        parsed = datetime.strptime(value, "%Y-%m-%d")
    except ValueError as error:
        raise ValueError(f"Invalid store entry date in the intake: {value!r}") from error
    if parsed.strftime("%Y-%m-%d") != value:
        raise ValueError(f"Invalid store entry date in the intake: {value!r}")
    return value


def expected_pdf_pages() -> int:
    intake = json.loads(INTAKE_PATH.read_text(encoding="utf-8"))
    final_pdf = intake.get("combined_document", {}).get("final_pdf", {}) if isinstance(intake, dict) else {}
    expected = final_pdf.get("expected_pages") if isinstance(final_pdf, dict) else None
    page_order = final_pdf.get("page_order") if isinstance(final_pdf, dict) else None
    if type(expected) is not int or expected < 2 or not isinstance(page_order, list) or len(page_order) != expected:
        raise ValueError("The intake does not declare a valid expected math-summary page count")
    if page_order[0] != "cover" or page_order[1:] != list(range(1, expected)):
        raise ValueError("The intake page order must be the cover followed by consecutive printed pages")
    return expected


def make_entry(old: dict | None, assets_before: dict[str, dict]) -> dict:
    if not store_catalog.is_pdf(PDF_PATH):
        raise ValueError(f"Built mathematics summary PDF is missing or invalid: {PDF_PATH}")
    pdf_pages = expected_pdf_pages()
    pdf = fitz.open(PDF_PATH)
    try:
        if pdf.is_repaired or pdf.needs_pass or pdf.page_count != pdf_pages:
            raise ValueError(f"The math summary must be a valid {pdf_pages}-page PDF")
    finally:
        pdf.close()

    digest = sha256_file(PDF_PATH)
    size = PDF_PATH.stat().st_size
    pdf_asset = store_catalog.asset_name(DEST)
    cover_asset = store_catalog.cover_name(DEST)

    if old is not None:
        if old.get("asset") != pdf_asset:
            raise ValueError("Existing math summary uses an unexpected release-asset name")
        validate_previous_asset(assets_before, old, label="math-summary PDF")
        old_cover_name = str(old.get("cover", ""))
        if old_cover_name == cover_asset and old_cover_name:
            old_cover = {
                "asset": old_cover_name,
                "size": old.get("coverSize"),
                "sha256": old.get("coverSha256"),
            }
            validate_previous_asset(assets_before, old_cover, label="math-summary cover")
    else:
        for name, local_path, local_digest in (
            (pdf_asset, PDF_PATH, digest),
        ):
            existing = assets_before.get(name)
            if existing is not None and asset_signature(existing) != (
                local_path.stat().st_size,
                f"sha256:{local_digest}",
            ):
                raise ValueError(f"Uncatalogued release asset conflicts with this destination: {name}")

    cover_path = STAGING / "covers" / cover_asset
    cover = store_catalog.make_cover(PDF_PATH, cover_path)
    if cover is None:
        raise ValueError("Could not render the mathematics summary's store-card cover")
    cover_size, cover_digest = cover

    if old is None:
        existing_cover = assets_before.get(cover_asset)
        if existing_cover is not None and asset_signature(existing_cover) != (
            cover_size,
            f"sha256:{cover_digest}",
        ):
            raise ValueError(f"Uncatalogued release cover conflicts with this destination: {cover_asset}")

    old_digest = str(old.get("sha256", "")).lower() if old else ""
    old_revision = old.get("rev", 1) if old else None
    if old is not None and (type(old_revision) is not int or old_revision < 1):
        raise ValueError("Existing math summary has an invalid revision number")
    if old and old_digest == digest:
        revision = old_revision
    elif old:
        revision = old_revision + 1
    else:
        revision = 1
    # Keep the first-publication date aligned with the user-facing date in the
    # intake, rather than inheriting the runner's clock or a stale prior value.
    added = store_entry_added_date()

    return {
        "dest": DEST,
        "size": size,
        "sha256": digest,
        "rev": revision,
        "asset": pdf_asset,
        "added": added,
        "cover": cover_asset,
        "coverSize": cover_size,
        "coverSha256": cover_digest,
    }


def merge_catalog(catalog: dict, new_entry: dict) -> dict:
    entries = catalog.get("entries")
    if not isinstance(entries, list) or any(not isinstance(entry, dict) for entry in entries):
        raise ValueError("The published store catalog has an invalid entries list")
    matches = [index for index, entry in enumerate(entries) if entry.get("dest") == DEST]
    if len(matches) > 1:
        raise ValueError("The published catalog contains duplicate mathematics summary destinations")

    updated_entries = list(entries)
    if matches:
        updated_entries[matches[0]] = dict(new_entry)
    else:
        # Insert at the sorted location while leaving every prior entry in its
        # original order and unchanged.
        index = next(
            (
                position
                for position, entry in enumerate(entries)
                if str(entry.get("dest", "")) > DEST
            ),
            len(entries),
        )
        updated_entries.insert(index, dict(new_entry))
    updated = dict(catalog)
    updated["entries"] = updated_entries

    old_retained = [entry for entry in entries if entry.get("dest") != DEST]
    new_retained = [entry for entry in updated_entries if entry.get("dest") != DEST]
    if new_retained != old_retained or len(updated_entries) != len(entries) + (0 if matches else 1):
        raise ValueError("Catalog merge unexpectedly changed or removed another store entry")
    return updated


def upload_one(path: Path, asset_name: str, temp_dir: Path) -> None:
    staged = temp_dir / asset_name
    shutil.copyfile(path, staged)
    subprocess.run(
        ["gh", "release", "upload", TAG, str(staged), "--clobber", "--repo", REPO],
        check=True,
    )


def verify_other_assets_unchanged(
    before: dict[str, dict], after: dict[str, dict], allowed_names: set[str]
) -> None:
    before_unrelated = set(before) - allowed_names
    after_unrelated = set(after) - allowed_names
    if before_unrelated != after_unrelated:
        raise ValueError("Store publishing unexpectedly added or removed an unrelated release asset")
    for name in sorted(before_unrelated):
        if asset_signature(before[name]) != asset_signature(after[name]):
            raise ValueError(f"Store publishing unexpectedly changed an unrelated release asset: {name}")


def main() -> int:
    if not PDF_PATH.is_file():
        raise ValueError(f"Build the math summary PDF before publishing: {PDF_PATH}")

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
    matches = find_destination(catalog["entries"], DEST)
    if len(matches) > 1:
        raise ValueError("The published catalog contains duplicate mathematics summary destinations")
    entry = make_entry(matches[0] if matches else None, assets_before)
    updated = merge_catalog(catalog, entry)

    payload = json.dumps(updated, ensure_ascii=False, indent=1) + "\n"
    CATALOG_PATH.parent.mkdir(parents=True, exist_ok=True)
    CATALOG_PATH.write_text(payload, encoding="utf-8")
    catalog_digest = hashlib.sha256(payload.encode("utf-8")).hexdigest()

    pdf_asset = str(entry["asset"])
    cover_asset = str(entry["cover"])
    cover_path = STAGING / "covers" / cover_asset
    catalog_asset = "catalog.json"
    allowed_names = {pdf_asset, cover_asset, catalog_asset}

    with tempfile.TemporaryDirectory(prefix="shadowbooks-math-differentiation-") as temporary:
        temp_dir = Path(temporary)
        # Content files are uploaded and verified before catalog.json switches
        # the app's pointer to them.
        if asset_signature(assets_before.get(pdf_asset)) != (
            PDF_PATH.stat().st_size,
            f"sha256:{entry['sha256']}",
        ):
            upload_one(PDF_PATH, pdf_asset, temp_dir)
        if asset_signature(assets_before.get(cover_asset)) != (
            cover_path.stat().st_size,
            f"sha256:{entry['coverSha256']}",
        ):
            upload_one(cover_path, cover_asset, temp_dir)

        assets_after_content = release_assets()
        verify_asset(assets_after_content, pdf_asset, PDF_PATH, str(entry["sha256"]))
        verify_asset(assets_after_content, cover_asset, cover_path, str(entry["coverSha256"]))
        verify_other_assets_unchanged(assets_before, assets_after_content, allowed_names)

        previous_catalog = assets_before.get(catalog_asset)
        if not previous_catalog or asset_signature(previous_catalog) != (
            CATALOG_PATH.stat().st_size,
            f"sha256:{catalog_digest}",
        ):
            upload_one(CATALOG_PATH, catalog_asset, temp_dir)

    assets_after = release_assets()
    verify_asset(assets_after, pdf_asset, PDF_PATH, str(entry["sha256"]))
    verify_asset(assets_after, cover_asset, cover_path, str(entry["coverSha256"]))
    verify_asset(assets_after, catalog_asset, CATALOG_PATH, catalog_digest)
    verify_other_assets_unchanged(assets_before, assets_after, allowed_names)

    print(
        json.dumps(
            {
                "status": "published_math_differentiation_summary_only",
                "dest": DEST,
                "revision": entry["rev"],
                "pdf_asset": pdf_asset,
                "pdf_bytes": entry["size"],
                "pdf_sha256": entry["sha256"],
                "cover_asset": cover_asset,
                "cover_bytes": entry["coverSize"],
                "cover_sha256": entry["coverSha256"],
                "catalog_bytes": CATALOG_PATH.stat().st_size,
                "catalog_sha256": catalog_digest,
                "other_release_assets_changed": False,
                "apk_built_or_published": False,
            },
            ensure_ascii=False,
            indent=2,
        )
    )
    return 0


if __name__ == "__main__":
    raise SystemExit(main())
