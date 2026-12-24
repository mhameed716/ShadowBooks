"""Additively restore REGISTERED approved exam packs; never rewrite live PDFs/covers.

Run on the serialized store-publish workflow. Upload/verify data assets first,
then replace catalog.json last. Back up the original catalog and report counts.
No APK is built, no model/question ID is changed, and no release asset is deleted.
"""
from copy import deepcopy
from collections import Counter
from datetime import datetime, timezone
import hashlib
import json
import os
from pathlib import Path
import re
import shutil
import subprocess
import tempfile

import build_store_catalog as builder
from guard_exam_catalog import EXAM_DEST, assert_preserves_exam_catalog, indexed_entries, validate_exam_entry

REPO = "mhameed716/ShadowBooks"
ROOT = Path(__file__).resolve().parents[1]


def gh_json(*args):
    return json.loads(subprocess.check_output(["gh", *args], text=True))


def sha256(data):
    return hashlib.sha256(data).hexdigest()


def additive_catalog(live, additions, sections):
    result = deepcopy(live)
    indexed = indexed_entries(live)
    for entry in additions:
        validate_exam_entry(entry)
        if entry["dest"] in indexed:
            raise ValueError("Restoration must not overwrite a live entry")
        indexed[entry["dest"]] = deepcopy(entry)
    result["entries"] = sorted(indexed.values(), key=lambda e: e["dest"])
    # Keep existing labels/order, append only missing section IDs.
    merged = deepcopy(live.get("quizSections", {}))
    for subject, tabs in sections.items():
        existing = merged.setdefault(subject, [])
        known = {tab["id"] for tab in existing}
        existing += [deepcopy(tab) for tab in tabs if tab["id"] not in known]
    if merged:
        result["quizSections"] = merged
    assert_preserves_exam_catalog(live, result)
    final = indexed_entries(result)
    assert all(final[dest] == entry for dest, entry in indexed_entries(live).items()), "A live entry changed"
    for key, value in live.items():
        if key not in {"entries", "quizSections"}:
            assert result[key] == value, f"Live top-level metadata changed: {key}"
    return result


def run():
    registered = json.loads((ROOT / "store/sources.json").read_text(encoding="utf-8"))["entries"]
    declared = sorted({item["dest"] for item in registered if EXAM_DEST.fullmatch(item.get("dest", ""))})
    if not declared:
        raise ValueError("No registered exam packs; refusing restoration")
    # Validate ALL files before performing any public mutation.
    reviewed = []
    for dest in declared:
        file = ROOT / "store/packs" / Path(dest).name
        metadata = builder.parse_exam_model_pack(file, dest)
        reviewed.append((dest, file, metadata))
    release = gh_json("api", f"repos/{REPO}/releases/tags/store")
    assets = {item["name"]: item for item in release["assets"]}
    original_asset = assets["catalog.json"]
    with tempfile.TemporaryDirectory() as temporary:
        tmp = Path(temporary)
        subprocess.run(["gh", "release", "download", "store", "--repo", REPO, "--pattern", "catalog.json", "--dir", str(tmp)], check=True)
        original = (tmp / "catalog.json").read_bytes()
        if original_asset.get("digest"):
            assert original_asset["digest"] == "sha256:" + sha256(original), "Live catalog digest mismatch"
        live = json.loads(original)
        existing = indexed_entries(live)
        old_exams = [entry for dest, entry in existing.items() if EXAM_DEST.fullmatch(dest)]
        for entry in old_exams:
            validate_exam_entry(entry)
        # Immutable backup BEFORE repairs. Public catalog contains no private credentials.
        stamp = os.environ.get("GITHUB_RUN_ID", datetime.now(timezone.utc).strftime("%Y%m%d%H%M%S"))
        backup = tmp / f"catalog-before-exam-restore-{stamp}-{os.environ.get('GITHUB_RUN_ATTEMPT', '1')}.json"
        backup.write_bytes(original)
        subprocess.run(["gh", "release", "upload", "store", str(backup), "--repo", REPO], check=True)
        additions, uploaded, restored_files = [], 0, 0
        today = datetime.now(timezone.utc).date().isoformat()
        for dest, file, metadata in reviewed:
            if dest in existing:
                # The live Quran/Chemistry versions may be newer than this branch. Preserve them exactly.
                continue
            data = file.read_bytes()
            name = builder.asset_name(dest)
            digest = sha256(data)
            remote = assets.get(name)
            if remote is None or remote.get("digest") != "sha256:" + digest or remote["size"] != len(data):
                target = tmp / name
                shutil.copyfile(file, target)
                subprocess.run(["gh", "release", "upload", "store", str(target), "--repo", REPO, "--clobber"], check=True)
                target.unlink()
                uploaded += 1
                if remote is None:
                    restored_files += 1
            entry = {"dest": dest, "size": len(data), "sha256": digest, "rev": 1,
                     "asset": name, "added": today, **metadata}
            validate_exam_entry(entry)
            additions.append(entry)
        result = additive_catalog(live, additions, builder.load_quiz_sections())
        expected = indexed_entries(result)
        assert set(declared) <= set(expected)
        after_uploads = gh_json("api", f"repos/{REPO}/releases/tags/store")
        after_assets = {item["name"]: item for item in after_uploads["assets"]}
        # Verify every automatic pack Android will see, INCLUDING the preserved live versions.
        for dest, entry in expected.items():
            if not EXAM_DEST.fullmatch(dest):
                continue
            remote = after_assets[entry["asset"]]
            assert remote["size"] == entry["size"] and remote.get("digest") == "sha256:" + entry["sha256"], dest
        assert after_assets["catalog.json"]["id"] == original_asset["id"], "Catalog changed concurrently; aborting"
        assert after_assets["catalog.json"].get("digest") == original_asset.get("digest"), "Catalog changed concurrently; aborting"
        output = tmp / "catalog.json"
        output.write_text(json.dumps(result, ensure_ascii=False, indent=1) + "\n", encoding="utf-8")
        subprocess.run(["gh", "release", "upload", "store", str(output), "--repo", REPO, "--clobber"], check=True)
        published = gh_json("api", f"repos/{REPO}/releases/tags/store")
        public_catalog = next(item for item in published["assets"] if item["name"] == "catalog.json")
        assert public_catalog["digest"] == "sha256:" + sha256(output.read_bytes())
        counts = Counter(str(entry["subjectNumber"]) for dest, entry in expected.items() if EXAM_DEST.fullmatch(dest))
        report = {"status": "restored", "before_exam_packs": len(old_exams), "after_exam_packs": sum(counts.values()),
                  "registered_packs": len(declared), "added_catalog_entries": len(additions), "uploaded_packs": uploaded,
                  "restored_missing_files": restored_files, "by_subject": dict(sorted(counts.items())),
                  "preserved_live_entries": len(existing), "protected_non_exam_entries_unchanged": True,
                  "backup_asset": backup.name, "catalog_sha256": sha256(output.read_bytes())}
        print(json.dumps(report, ensure_ascii=False, indent=2))
        directory = ROOT / "build/exam-store-restoration"
        directory.mkdir(parents=True, exist_ok=True)
        (directory / "report.json").write_text(json.dumps(report, ensure_ascii=False, indent=2) + "\n")
        shutil.copyfile(output, directory / "catalog-after.json")
        # Small public machine-readable result for verification without artifact redirects.
        if os.environ.get("GITHUB_SHA"):
            body = tmp / "report.md"
            body.write_text("EXAM_STORE_RESTORATION_RESULT\n```json\n" + json.dumps(report, ensure_ascii=False, indent=2) + "\n```\n")
            subprocess.run(["gh", "api", f"repos/{REPO}/commits/{os.environ['GITHUB_SHA']}/comments", "-F", f"body=@{body}"], check=False)
    return 0


if __name__ == "__main__":
    raise SystemExit(run())
