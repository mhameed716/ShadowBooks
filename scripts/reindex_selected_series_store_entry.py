#!/usr/bin/env python3
"""Move the selected-series PDF's catalog destination to a UI-compatible path.

The published PDF bytes and existing GitHub release asset are retained. This
script only edits the live store catalog entry, so the released app can list the
PDF in Chemistry without building or publishing a new APK.
"""
from __future__ import annotations

import hashlib
import json
import subprocess
from pathlib import Path
from urllib.request import Request, urlopen

ROOT = Path(__file__).resolve().parents[1]
OUTPUT = ROOT / "app/build/store-content/catalog.json"
REPO = "mhameed716/ShadowBooks"
TAG = "store"
CATALOG_URL = f"https://github.com/{REPO}/releases/download/{TAG}/catalog.json"

OLD_DEST = "books/study/summaries/09-السلسلة_المختارة/الوحدتان_الأولى_والثانية.pdf"
NEW_DEST = "books/study/summaries/09-الوحدتان_الأولى_والثانية.pdf"
EXPECTED_SIZE = 57_696_950
EXPECTED_SHA256 = "a2c9bc388c26cb1a9e82c8b745852bda94fc2409bdaf9ab7756f54b45c4310f5"
# Keep these already-published ASCII release names: changing the catalog path
# does not change the PDF bytes or require a duplicate 58 MB upload.
EXPECTED_ASSET = "f-046a36bd844ce978ffabae264b802ff3f1be236588d830911cfb82db462726df.pdf"
EXPECTED_COVER = "c-selected-series-u12-39c9a714f4add8590af2f2dfa1d04d30a6ffa6c72cc36ef431f83dcb539c2a7c.jpg"
EXPECTED_COVER_SIZE = 37_474
EXPECTED_COVER_SHA256 = "39c9a714f4add8590af2f2dfa1d04d30a6ffa6c72cc36ef431f83dcb539c2a7c"


def _matching_entries(entries: list[object], dest: str) -> list[dict[str, object]]:
    return [entry for entry in entries if isinstance(entry, dict) and entry.get("dest") == dest]


def _validate_selected_entry(entry: dict[str, object]) -> None:
    if entry.get("size") != EXPECTED_SIZE or entry.get("sha256") != EXPECTED_SHA256:
        raise ValueError("The selected-series catalog entry does not match the reviewed PDF")
    if entry.get("asset") != EXPECTED_ASSET:
        raise ValueError("The catalog points to a different PDF release asset; refusing to reindex")
    if entry.get("cover") != EXPECTED_COVER:
        raise ValueError("The catalog points to a different cover asset; refusing to reindex")
    if entry.get("coverSize") != EXPECTED_COVER_SIZE or entry.get("coverSha256") != EXPECTED_COVER_SHA256:
        raise ValueError("The catalog cover metadata does not match the published cover")


def reindex_catalog(catalog: dict[str, object]) -> tuple[dict[str, object], dict[str, object]]:
    """Return a catalog with exactly one validated selected-series entry at NEW_DEST."""
    entries = catalog.get("entries")
    if not isinstance(entries, list):
        raise ValueError("The published store catalog has no entries list")

    old_entries = _matching_entries(entries, OLD_DEST)
    new_entries = _matching_entries(entries, NEW_DEST)
    if len(old_entries) > 1 or len(new_entries) > 1:
        raise ValueError("The catalog contains duplicate selected-series destinations")
    if not old_entries and not new_entries:
        raise ValueError("The selected-series PDF is not present in the published catalog")

    for entry in old_entries + new_entries:
        _validate_selected_entry(entry)
    selected = dict(new_entries[0] if new_entries else old_entries[0])
    selected["dest"] = NEW_DEST

    updated = dict(catalog)
    updated["entries"] = sorted(
        [entry for entry in entries if isinstance(entry, dict) and entry.get("dest") not in {OLD_DEST, NEW_DEST}]
        + [selected],
        key=lambda entry: str(entry.get("dest", "")),
    )
    return updated, selected


def fetch_published_catalog() -> dict[str, object]:
    request = Request(CATALOG_URL, headers={"User-Agent": "ShadowBooks-Store-Reindex"})
    with urlopen(request, timeout=60) as response:
        catalog = json.loads(response.read().decode("utf-8"))
    if not isinstance(catalog, dict):
        raise ValueError("The published catalog root is not an object")
    return catalog


def verify_existing_release_assets(entry: dict[str, object]) -> None:
    result = subprocess.run(
        ["gh", "api", f"repos/{REPO}/releases/tags/{TAG}"],
        check=True,
        capture_output=True,
        text=True,
    )
    release = json.loads(result.stdout)
    assets = {asset.get("name"): asset for asset in release.get("assets", [])}

    pdf = assets.get(EXPECTED_ASSET)
    if not pdf or pdf.get("size") != EXPECTED_SIZE or pdf.get("digest") != f"sha256:{EXPECTED_SHA256}":
        raise ValueError("The verified PDF asset is missing or changed on the store release")

    cover = assets.get(EXPECTED_COVER)
    if (
        not cover
        or cover.get("size") != EXPECTED_COVER_SIZE
        or cover.get("digest") != f"sha256:{EXPECTED_COVER_SHA256}"
    ):
        raise ValueError("The verified PDF cover is missing or changed on the store release")

    _validate_selected_entry(entry)


def main() -> int:
    catalog = fetch_published_catalog()
    updated, entry = reindex_catalog(catalog)
    verify_existing_release_assets(entry)

    OUTPUT.parent.mkdir(parents=True, exist_ok=True)
    payload = json.dumps(updated, ensure_ascii=False, indent=1) + "\n"
    OUTPUT.write_text(payload, encoding="utf-8")
    print(
        json.dumps(
            {
                "status": "catalog_only_reindex_ready",
                "old_dest": OLD_DEST,
                "new_dest": NEW_DEST,
                "existing_pdf_asset_reused": EXPECTED_ASSET,
                "size": EXPECTED_SIZE,
                "sha256": EXPECTED_SHA256,
                "catalog_sha256": hashlib.sha256(payload.encode("utf-8")).hexdigest(),
            },
            ensure_ascii=False,
            indent=2,
        )
    )
    return 0


if __name__ == "__main__":
    raise SystemExit(main())
