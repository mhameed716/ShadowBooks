#!/usr/bin/env python3
"""Add the standalone unit 3 PDF to the existing store release, without a full sync.

The workflow mode that invokes this script uploads only unit 3's PDF, its
thumbnail, and an additive catalog update. It keeps every other catalog entry,
verifies the already-published units 1–2 entry, and does not touch
store/sources.json, manual entries, the app, or unrelated release assets.
"""
from __future__ import annotations

import hashlib
import json
import shutil
import subprocess
import sys
import tempfile
from datetime import datetime, timezone
from pathlib import Path
from urllib.request import Request, urlopen

try:
    import pymupdf as fitz
except ImportError:  # Compatibility with PyMuPDF installations exposing only fitz.
    import fitz  # type: ignore[no-redef]

ROOT = Path(__file__).resolve().parents[1]
STAGING = ROOT / "app/build/store-content"
DEST = "books/study/summaries/09-الوحدة_الثالثة.pdf"
PDF_PATH = STAGING.joinpath(*DEST.split("/"))
CATALOG_PATH = STAGING / "catalog.json"
REPO = "mhameed716/ShadowBooks"
TAG = "store"
CATALOG_URL = f"https://github.com/{REPO}/releases/download/{TAG}/catalog.json"
UNIT12_DEST = "books/study/summaries/09-الوحدتان_الأولى_والثانية.pdf"
UNIT12_SIZE = 57_686_203
UNIT12_SHA256 = "a02304e6d2d177e2f4bb33ab26479c0ef82f86722b9559b739e73d454fa0b72f"
UNIT12_ASSET = "f-046a36bd844ce978ffabae264b802ff3f1be236588d830911cfb82db462726df.pdf"

sys.path.insert(0, str(ROOT / "scripts"))
import build_store_catalog as store_catalog  # noqa: E402


def sha256_file(path: Path) -> str:
    digest = hashlib.sha256()
    with path.open("rb") as stream:
        for chunk in iter(lambda: stream.read(1024 * 1024), b""):
            digest.update(chunk)
    return digest.hexdigest()


def fetch_published_catalog() -> dict:
    request = Request(CATALOG_URL, headers={"User-Agent": "ShadowBooks-Unit3-Store-Publisher"})
    with urlopen(request, timeout=60) as response:
        catalog = json.loads(response.read().decode("utf-8"))
    if not isinstance(catalog, dict) or catalog.get("version") != 1:
        raise ValueError("The published store catalog has an unsupported format")
    if not isinstance(catalog.get("entries"), list):
        raise ValueError("The published store catalog has no entries list")
    return catalog


def find_destination(entries: list[object], dest: str) -> list[dict]:
    return [entry for entry in entries if isinstance(entry, dict) and entry.get("dest") == dest]


def verify_units12_entry(entries: list[object]) -> dict:
    matches = find_destination(entries, UNIT12_DEST)
    if len(matches) != 1:
        raise ValueError("Expected exactly one published units 1–2 entry; refusing to alter the store catalog")
    entry = matches[0]
    if (
        entry.get("size") != UNIT12_SIZE
        or entry.get("sha256") != UNIT12_SHA256
        or entry.get("asset") != UNIT12_ASSET
    ):
        raise ValueError("The existing units 1–2 catalog entry differs from the reviewed release; refusing to continue")
    return entry


def make_unit3_entry(old: dict | None) -> dict:
    if not PDF_PATH.is_file() or not store_catalog.is_pdf(PDF_PATH):
        raise ValueError(f"Built unit 3 PDF is missing or invalid: {PDF_PATH}")
    pdf = fitz.open(PDF_PATH)
    try:
        if pdf.is_repaired or pdf.needs_pass or pdf.page_count != 21:
            raise ValueError("Unit 3 PDF must be a valid 21-page full-photo document before publication")
    finally:
        pdf.close()

    digest = sha256_file(PDF_PATH)
    size = PDF_PATH.stat().st_size
    previous_digest = str(old.get("sha256", "")) if old else ""
    if old and previous_digest == digest:
        revision = int(old.get("rev", 1))
    elif old:
        revision = int(old.get("rev", 1)) + 1
    else:
        revision = 1
    added = str(old.get("added", "")) if old else ""
    if not added:
        added = datetime.now(timezone.utc).date().isoformat()

    cover_name = store_catalog.cover_name(DEST)
    cover_path = STAGING / "covers" / cover_name
    cover = store_catalog.make_store_cover(DEST, PDF_PATH, cover_path)
    if cover is None:
        raise ValueError("Could not render the unit 3 store thumbnail")

    entry: dict[str, object] = {
        "dest": DEST,
        "size": size,
        "sha256": digest,
        "rev": revision,
        "asset": store_catalog.asset_name(DEST),
        "added": added,
        "cover": cover_name,
        "coverSize": cover[0],
        "coverSha256": cover[1],
    }
    return entry


def merge_catalog(catalog: dict, new_entry: dict) -> dict:
    """Return an additive unit 3 update; all non-unit-3 entries are retained."""
    entries = catalog.get("entries")
    if not isinstance(entries, list) or any(not isinstance(entry, dict) for entry in entries):
        raise ValueError("The published store catalog has an invalid entries list")
    verify_units12_entry(entries)

    old_matches = find_destination(entries, DEST)
    if len(old_matches) > 1:
        raise ValueError("The store catalog contains duplicate unit 3 destinations")
    old = old_matches[0] if old_matches else None
    if old is not None and old.get("dest") != new_entry.get("dest"):
        raise ValueError("Existing unit 3 entry cannot be safely replaced")

    other_entries = [entry for entry in entries if not (isinstance(entry, dict) and entry.get("dest") == DEST)]
    updated_entries = sorted(other_entries + [dict(new_entry)], key=lambda entry: str(entry.get("dest", "")))
    updated = dict(catalog)
    updated["entries"] = updated_entries

    # Make accidental catalog truncation or modification impossible here.
    if len(updated_entries) != len(entries) + (0 if old is not None else 1):
        raise ValueError("Catalog merge changed the unexpected number of entries")
    if find_destination(updated_entries, UNIT12_DEST) != [verify_units12_entry(updated_entries)]:
        raise ValueError("Existing units 1–2 entry changed during unit 3 catalog merge")
    retained = [entry for entry in updated_entries if not (isinstance(entry, dict) and entry.get("dest") == DEST)]
    original_retained = [entry for entry in entries if not (isinstance(entry, dict) and entry.get("dest") == DEST)]
    if retained != sorted(original_retained, key=lambda entry: str(entry.get("dest", ""))):
        raise ValueError("Catalog merge unexpectedly modified or removed another store entry")
    return updated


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
    return {
        str(item.get("name")): item
        for item in release.get("assets", [])
        if isinstance(item, dict) and item.get("name")
    }


def verify_asset(assets: dict[str, dict], name: str, path: Path, digest: str) -> None:
    asset = assets.get(name)
    if (
        asset is None
        or asset.get("size") != path.stat().st_size
        or asset.get("digest") != f"sha256:{digest}"
    ):
        raise ValueError(f"Uploaded release asset failed SHA-256/size verification: {name}")


def upload_one(path: Path, asset_name: str, temp_dir: Path) -> None:
    staged = temp_dir / asset_name
    shutil.copyfile(path, staged)
    subprocess.run(
        ["gh", "release", "upload", TAG, str(staged), "--clobber", "--repo", REPO],
        check=True,
    )


def main() -> int:
    if not PDF_PATH.is_file():
        raise ValueError(f"Build the standalone unit 3 PDF before publishing: {PDF_PATH}")
    catalog = fetch_published_catalog()
    existing = find_destination(catalog["entries"], DEST)
    if len(existing) > 1:
        raise ValueError("The published catalog has duplicate unit 3 entries")
    new_entry = make_unit3_entry(existing[0] if existing else None)
    updated = merge_catalog(catalog, new_entry)

    payload = json.dumps(updated, ensure_ascii=False, indent=1) + "\n"
    CATALOG_PATH.parent.mkdir(parents=True, exist_ok=True)
    CATALOG_PATH.write_text(payload, encoding="utf-8")
    catalog_digest = hashlib.sha256(payload.encode("utf-8")).hexdigest()

    cover_path = STAGING / "covers" / str(new_entry["cover"])
    pdf_asset = str(new_entry["asset"])
    cover_asset = str(new_entry["cover"])
    with tempfile.TemporaryDirectory(prefix="shadowbooks-unit3-") as temp:
        temp_dir = Path(temp)
        # Upload new content first; the live catalog is the final pointer and is
        # not replaced until both release assets pass exact size/digest checks.
        upload_one(PDF_PATH, pdf_asset, temp_dir)
        upload_one(cover_path, cover_asset, temp_dir)
        assets = release_assets()
        verify_asset(assets, pdf_asset, PDF_PATH, str(new_entry["sha256"]))
        verify_asset(assets, cover_asset, cover_path, str(new_entry["coverSha256"]))

        catalog_stage = temp_dir / "catalog.json"
        shutil.copyfile(CATALOG_PATH, catalog_stage)
        subprocess.run(
            ["gh", "release", "upload", TAG, str(catalog_stage), "--clobber", "--repo", REPO],
            check=True,
        )

    final_assets = release_assets()
    verify_asset(final_assets, "catalog.json", CATALOG_PATH, catalog_digest)
    print(
        json.dumps(
            {
                "status": "unit_3_pdf_published_to_store",
                "store_only": True,
                "app_built_or_released": False,
                "dest": DEST,
                "pdf_pages": 21,
                "printed_folios": [43, *range(44, 83)],
                "size": new_entry["size"],
                "sha256": new_entry["sha256"],
                "asset": pdf_asset,
                "download_url": f"https://github.com/{REPO}/releases/download/{TAG}/{pdf_asset}",
                "cover": cover_asset,
                "catalog_entries": len(updated["entries"]),
                "catalog_sha256": catalog_digest,
                "catalog_size": len(payload.encode("utf-8")),
                "catalog_entry": new_entry,
                "units_1_2_entry_unchanged": True,
                "other_release_assets_deleted": False,
            },
            ensure_ascii=False,
            indent=2,
        )
    )
    return 0


if __name__ == "__main__":
    sys.exit(main())
