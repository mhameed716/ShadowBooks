"""Validate store-controlled video tabs/folders without downloading media or publishing it."""
from pathlib import Path
import json
import re
from urllib.parse import urlsplit

DEFAULT_PATH = Path(__file__).resolve().parents[1] / "store/video_catalog.json"
ID = re.compile(r"[A-Za-z0-9][A-Za-z0-9_-]{0,79}\Z")
SHA = re.compile(r"[0-9a-f]{64}\Z")


def https_url(value):
    if not isinstance(value, str):
        return False
    parts = urlsplit(value)
    return parts.scheme == "https" and bool(parts.hostname) and parts.username is None and parts.password is None


def validate_video_subjects(subjects):
    if not isinstance(subjects, list) or len(subjects) > 8:
        raise ValueError("Invalid videoSubjects")
    numbers, ids = set(), set()
    for subject in subjects:
        number = subject.get("subjectNumber")
        if type(number) is not int or number not in range(6, 14) or number in numbers:
            raise ValueError("Video lessons exclude Quran and Islamic branches; each subject must be unique")
        numbers.add(number)
        units = subject.get("units")
        if not isinstance(units, list) or len(units) > 100:
            raise ValueError("Invalid video units")
        unit_ids = set()
        for unit in units:
            uid = unit.get("id", "")
            if not ID.fullmatch(uid) or uid in unit_ids or not isinstance(unit.get("title"), str) or not 1 <= len(unit["title"].strip()) <= 150:
                raise ValueError("Invalid unit ID/title")
            unit_ids.add(uid)
            videos = unit.get("videos")
            if not isinstance(videos, list) or len(videos) > 500:
                raise ValueError("Invalid video list")
            for video in videos:
                vid = video.get("id", "")
                if not ID.fullmatch(vid) or vid in ids or not isinstance(video.get("title"), str) or not 1 <= len(video["title"].strip()) <= 250:
                    raise ValueError("Invalid/duplicate video ID/title")
                ids.add(vid)
                if video.get("stream") is not None and not https_url(video["stream"]):
                    raise ValueError("Stream must use HTTPS")
                thumb = video.get("thumbnail", "")
                if thumb and not https_url(thumb):
                    raise ValueError("Thumbnail must use HTTPS")
                qualities = video.get("qualities")
                if not isinstance(qualities, list) or not 1 <= len(qualities) <= 10:
                    raise ValueError("Invalid video qualities")
                qids = set()
                for quality in qualities:
                    qid = quality.get("id", "")
                    if not ID.fullmatch(qid) or qid in qids:
                        raise ValueError("Invalid/duplicate quality ID")
                    qids.add(qid)
                    if not https_url(quality.get("url")) or not urlsplit(quality["url"]).path.lower().endswith(".mp4"):
                        raise ValueError("Downloadable quality must be HTTPS MP4")
                    if type(quality.get("bytes")) is not int or not 0 < quality["bytes"] <= 8 * 1024**3 or not SHA.fullmatch(quality.get("sha256", "")):
                        raise ValueError("Exact positive size and SHA-256 required")
                    if not isinstance(quality.get("label"), str) or not quality["label"].strip():
                        raise ValueError("Quality label required")
    return subjects


def load_video_subjects(path=DEFAULT_PATH):
    path = Path(path)
    if not path.exists():
        return None
    return validate_video_subjects(json.loads(path.read_text(encoding="utf-8"))["videoSubjects"])
