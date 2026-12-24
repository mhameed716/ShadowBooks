"""Refuse a catalog publish that silently hides existing automatic exams.

Deliberate retirement must be reviewed separately; a partial PDF-only build must
never be treated as an authoritative deletion of live exam packs.
"""
import json
from pathlib import Path
import re
import sys

EXAM_DEST = re.compile(r"exams/(\d{2})/[A-Za-z0-9][A-Za-z0-9._-]*\.json\Z")


def indexed_entries(catalog):
    entries = catalog.get("entries")
    if not isinstance(entries, list):
        raise ValueError("Catalog entries must be an array")
    result = {}
    for entry in entries:
        if not isinstance(entry, dict) or not isinstance(entry.get("dest"), str) or entry["dest"] in result:
            raise ValueError("Invalid or duplicate catalog destination")
        result[entry["dest"]] = entry
    return result


def validate_exam_entry(entry):
    match = EXAM_DEST.fullmatch(entry.get("dest", ""))
    if not match:
        raise ValueError("Invalid automatic-exam destination")
    titles = entry.get("modelTitles")
    if (entry.get("contentType") != "exam_models" or type(entry.get("subjectNumber")) is not int
            or entry["subjectNumber"] != int(match[1]) or not 1 <= entry["subjectNumber"] <= 13
            or not isinstance(entry.get("packTitle"), str) or not entry["packTitle"].strip()
            or not isinstance(titles, list) or not titles
            or not all(isinstance(title, str) and title.strip() for title in titles)
            or type(entry.get("size")) is not int or entry["size"] <= 0
            or not re.fullmatch(r"[0-9a-f]{64}", entry.get("sha256", ""))
            or not isinstance(entry.get("asset"), str) or not entry["asset"].endswith(".json")):
        raise ValueError(f"Exam metadata would be invisible to Android: {entry.get('dest')}")


def assert_preserves_exam_catalog(previous, proposed):
    old = indexed_entries(previous)
    new = indexed_entries(proposed)
    missing = sorted(dest for dest in old if EXAM_DEST.fullmatch(dest) and dest not in new)
    if missing:
        raise ValueError(f"Refusing to hide {len(missing)} live automatic-exam packs: " + ", ".join(missing[:8]))
    for dest, entry in new.items():
        if EXAM_DEST.fullmatch(dest):
            validate_exam_entry(entry)
    return sum(bool(EXAM_DEST.fullmatch(dest)) for dest in new)


if __name__ == "__main__":
    previous = json.loads(Path(sys.argv[1]).read_text(encoding="utf-8"))
    proposed = json.loads(Path(sys.argv[2]).read_text(encoding="utf-8"))
    print(f"Automatic-exam catalog preservation verified: {assert_preserves_exam_catalog(previous, proposed)} packs")
