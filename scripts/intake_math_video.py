"""Intake the user-requested PUBLIC mathematics video into store media assets.

No accounts, cookies, proxy rotation, private-video access, or DRM bypass.
No catalog is changed by this script: validated metadata is reported for review
before the ordinary catalog-last publish. Generated media NEVER enters Git.
"""
import json
import os
from pathlib import Path
import re
import subprocess
import sys
import hashlib
from urllib.parse import quote

VIDEO_ID = "mR1TcSrNZic"
URL = f"https://www.youtube.com/watch?v={VIDEO_ID}"
REPO = "mhameed716/ShadowBooks"
OUT = Path(os.environ.get("VIDEO_INTAKE_DIR", "build/video-intake"))


def report(data):
    OUT.mkdir(parents=True, exist_ok=True)
    path = OUT / "result.json"
    path.write_text(json.dumps(data, ensure_ascii=False, indent=2) + "\n", encoding="utf-8")
    print(path.read_text(encoding="utf-8"))
    # Temporary machine-readable report accessible through api.github.com even
    # when artifact-storage redirects cannot be fetched by the coding workspace.
    sha = os.environ.get("GITHUB_SHA")
    if sha and os.environ.get("GH_TOKEN"):
        body = OUT / "report.md"
        body.write_text("VIDEO_INTAKE_RESULT\n```json\n" + path.read_text(encoding="utf-8") + "```\n", encoding="utf-8")
        subprocess.run(["gh", "api", f"repos/{REPO}/commits/{sha}/comments", "-F", f"body=@{body}"], check=False)


def run():
    OUT.mkdir(parents=True, exist_ok=True)
    cmd = [sys.executable, "-m", "yt_dlp", "--ignore-config", "--no-cookies", "--no-playlist",
           "--no-cache-dir", "--no-progress", "--retries", "2", "--fragment-retries", "2",
           "--socket-timeout", "30", "--max-filesize", "512M", "--js-runtimes", "node",
           "--write-info-json", "--merge-output-format", "mp4",
           "-f", "bv*[ext=mp4][height<=720]+ba[ext=m4a]/b[ext=mp4][height<=720]",
           "-o", str(OUT / "source.%(ext)s"), URL]
    download = subprocess.run(cmd, text=True, stdout=subprocess.PIPE, stderr=subprocess.STDOUT, timeout=900)
    (OUT / "download.log").write_text(download.stdout, encoding="utf-8")
    if download.returncode != 0:
        report({"status": "download_failed", "source": URL, "error": download.stdout[-4500:]})
        return 1
    info = json.loads((OUT / "source.info.json").read_text(encoding="utf-8"))
    if info.get("id") != VIDEO_ID or not isinstance(info.get("title"), str) or not info["title"].strip():
        raise ValueError("Unexpected source identity/title")
    source = OUT / "source.mp4"
    if not source.is_file() or source.stat().st_size <= 0:
        raise ValueError("Public download did not provide an MP4 file")
    probe = json.loads(subprocess.check_output(["ffprobe", "-v", "error", "-show_streams", "-show_format", "-of", "json", str(source)], text=True))
    stream = next(s for s in probe["streams"] if s.get("codec_type") == "video")
    source_height = int(stream["height"])
    duration = float(probe["format"]["duration"])
    if not 0 < duration <= 3600:
        raise ValueError("Unexpected duration")
    heights = [h for h in [360, 480, 720] if h <= source_height]
    if not heights:
        heights = [source_height - source_height % 2]
    qualities = []
    for height in heights:
        name = f"math-{VIDEO_ID}-{height}p.mp4"
        file = OUT / name
        subprocess.run(["ffmpeg", "-nostdin", "-y", "-v", "error", "-i", str(source), "-map", "0:v:0", "-map", "0:a:0?",
                        "-vf", f"scale=-2:{height}", "-c:v", "libx264", "-preset", "fast", "-crf", "23",
                        "-c:a", "aac", "-b:a", "96k", "-pix_fmt", "yuv420p", "-movflags", "+faststart", str(file)], check=True, timeout=1800)
        size = file.stat().st_size
        if not 0 < size <= 1024**3:
            raise ValueError("Invalid encoded media size")
        digest = hashlib.file_digest(file.open("rb"), "sha256").hexdigest()
        subprocess.run(["gh", "release", "upload", "store", str(file), "--repo", REPO, "--clobber"], check=True)
        qualities.append({"id": str(height), "label": f"{height}p", "url": f"https://github.com/{REPO}/releases/download/store/{quote(name)}",
                          "bytes": size, "sha256": digest})
    video = {"id": f"math-complex-{VIDEO_ID}", "title": info["title"], "durationMs": round(duration * 1000),
             "thumbnail": f"https://i.ytimg.com/vi/{VIDEO_ID}/maxresdefault.jpg", "source": URL,
             "author": info.get("uploader", ""), "qualities": qualities}
    report({"status": "media_uploaded_not_catalogued", "video": video})
    return 0


if __name__ == "__main__":
    try:
        sys.exit(run())
    except (Exception, subprocess.TimeoutExpired) as error:
        report({"status": "intake_failed", "source": URL, "error": str(error)[:3000]})
        sys.exit(1)
