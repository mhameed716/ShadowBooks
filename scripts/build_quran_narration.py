#!/usr/bin/env python3
"""Build the single-file Quran narration and its line-timing sidecar.

The book «القرآن الكريم وعلومه» was narrated page by page (see
``voice-previews/quran/manifest.json``): one MP3 per segment, 153 segments with
the female voice (``fatat``). This script turns those clips into the two
artefacts the app needs:

  * ``build/quran-audio/quran-and-its-sciences-narration.mp3`` — every segment
    joined in reading order, with a short breath between segments and a longer
    pause between pages, re-encoded once to 32 kbit/s mono 24 kHz (the source
    rate, so the file stays ≈ the size of its own parts).
  * ``app/src/shared/assets/reader/quran-narration.json`` — for every page the
    audio window and, for every text line on that page, its start/end time in
    the file plus its normalised box (0..1 of the page width/height). The app
    uses only this file to drive the pointing finger and the page turns.

Timing is derived from the real durations of the clips (frame-accurate: the
decoded sample count, not an estimate) and, inside a page, distributed over the
page's ink lines by their area, then snapped to the silences the voice actually
leaves between phrases, so the highlight follows the reader's pauses.

Run it after narration changes:

    python3 scripts/build_quran_narration.py --source voice-previews/quran

``--source`` must hold ``manifest.json``, ``all_bboxes.json`` and ``fatat/``.
The MP3 is published to the ``store`` release (see ``store/manual-entries.json``)
and is *not* committed; the timing sidecar is small and ships with the app.

``--voice-dir`` picks the clip directory (``current/`` holds the book recording
itself), and ``--shift-steps`` re-registers it toward the voice the book is read
in: the clips are pitch-shifted *and* their spectral envelope is pulled back to
the original by a cepstral correction, so the formants stay where they were while
the pitch rises (F1/F2/F3 and HNR then land within a few percent of the
reference recording). A pitch shift keeps the duration, so the timeline is
unchanged; only the silence detector sees the new audio.
"""
from __future__ import annotations

import argparse
import array
import json
import math
import os
import re
import shutil
import struct
import subprocess
import sys
import wave
from dataclasses import dataclass
from pathlib import Path

ROOT = Path(__file__).resolve().parents[1]
TIMINGS_ASSET = ROOT / "app" / "src" / "shared" / "assets" / "reader" / "quran-narration.json"
AUDIO_NAME = "quran-and-its-sciences-narration.mp3"
AUDIO_DEST = f"audio/narration/{AUDIO_NAME}"
SAMPLE_RATE = 24000

# Breathing room: a phrase break inside a page, and a pause between pages so the
# reader can turn the page before the next sentence starts.
GAP_BETWEEN_SEGMENTS = 0.30
GAP_BETWEEN_PAGES = 0.80
# A silence at least this long, quieter than this, counts as a phrase pause.
PAUSE_MIN_SECONDS = 0.22
SILENCE_RMS = 0.012
# A proportional line boundary is snapped to a detected pause only when the
# pause is close enough that snapping cannot make the tracking worse.
SNAP_WINDOW_SECONDS = 0.55
DEFAULT_GAP_BETWEEN_SEGMENTS = GAP_BETWEEN_SEGMENTS
DEFAULT_GAP_BETWEEN_PAGES = GAP_BETWEEN_PAGES


@dataclass
class SegmentAudio:
    segment_id: str
    samples: array.array  # mono int16 at SAMPLE_RATE
    duration: float


def load_manifest(source: Path) -> dict:
    manifest = json.loads((source / "manifest.json").read_text(encoding="utf-8"))
    if not manifest.get("pages"):
        raise SystemExit("manifest.json has no pages")
    return manifest


def load_boxes(source: Path) -> dict:
    boxes = json.loads((source / "all_bboxes.json").read_text(encoding="utf-8"))
    return {str(key): value for key, value in boxes.items()}


def ffmpeg_executable() -> str:
    """ffmpeg, from PATH or from the imageio-ffmpeg wheel used in the sandbox."""
    found = shutil.which("ffmpeg")
    if found:
        return found
    try:
        import imageio_ffmpeg  # type: ignore

        return imageio_ffmpeg.get_ffmpeg_exe()
    except Exception as error:  # pragma: no cover - environment problem
        raise SystemExit(f"ffmpeg not found ({error})") from error


def decode_clip(path: Path) -> array.array:
    """Frame-accurate mono samples of one clip at SAMPLE_RATE."""
    import miniaudio  # type: ignore

    decoded = miniaudio.decode_file(
        str(path),
        sample_rate=SAMPLE_RATE,
        nchannels=1,
        output_format=miniaudio.SampleFormat.SIGNED16,
    )
    samples = array.array("h")
    samples.frombytes(decoded.samples.tobytes())
    return samples


def silence_marks(samples: array.array, window: float = 0.05) -> list[tuple[float, float]]:
    """Silent stretches as (start, end) seconds, using short RMS windows."""
    size = max(1, int(SAMPLE_RATE * window))
    marks: list[tuple[float, float]] = []
    run_start: int | None = None
    for offset in range(0, len(samples) - size + 1, size):
        chunk = samples[offset:offset + size]
        energy = math.fsum(value * value for value in chunk) / (size * 32768.0 * 32768.0)
        quiet = math.sqrt(energy) < SILENCE_RMS
        if quiet and run_start is None:
            run_start = offset
        elif not quiet and run_start is not None:
            start = run_start / SAMPLE_RATE
            end = offset / SAMPLE_RATE
            if end - start >= PAUSE_MIN_SECONDS:
                marks.append((start, end))
            run_start = None
    if run_start is not None:
        start = run_start / SAMPLE_RATE
        end = len(samples) / SAMPLE_RATE
        if end - start >= PAUSE_MIN_SECONDS:
            marks.append((start, end))
    return marks


_MARKS = re.compile(r"[\u064B-\u0652\u0670\u0640]")
_LETTER = re.compile(r"[\u0621-\u064A]")


def letter_count(text: str) -> int:
    """Letters actually read on a line: harakat and tatweel do not count."""
    return len(_LETTER.findall(_MARKS.sub("", text or "")))


def group_lines_by_letters(
    weights: list[float], durations: list[float] | None = None
) -> list[list[int]]:
    """Split the page's line boxes across the recorded segments, in order.

    A recording only covers what was actually read, so the cut points are chosen
    to make every segment's letters-per-second agree: with two clips of 24.87 s
    and 24.45 s the page splits 605/616 letters (24.3 vs 25.2 letters a second),
    not at the equal-letters point, which would squeeze one line into the wrong
    clip. Dynamic programming over the cut positions keeps it exact for any
    number of segments.
    """
    count = len(weights)
    if not count:
        return []
    segments = len(durations or [])
    if segments < 2:
        return [list(range(count))]
    durations = list(durations)
    prefix = [0.0]
    for weight in weights:
        prefix.append(prefix[-1] + weight)
    total_letters = prefix[-1] or 1.0
    total_time = math.fsum(durations) or 1.0
    mean_rate = total_letters / total_time
    infinity = float("inf")
    # best[j][i]: cheapest way to read lines 0..i-1 with j segments.
    best = [[infinity] * (count + 1) for _ in range(segments + 1)]
    back = [[0] * (count + 1) for _ in range(segments + 1)]
    best[0][0] = 0.0
    for j in range(1, segments + 1):
        for i in range(j, count + 1):
            for k in range(j - 1, i):
                if best[j - 1][k] == infinity:
                    continue
                letters = prefix[i] - prefix[k]
                cost = (letters / durations[j - 1] - mean_rate) ** 2
                if best[j - 1][k] + cost < best[j][i]:
                    best[j][i] = best[j - 1][k] + cost
                    back[j][i] = k
    groups: list[list[int]] = []
    i = count
    for j in range(segments, 0, -1):
        k = back[j][i]
        groups.append(list(range(k, i)))
        i = k
    groups.reverse()
    return groups


def allocate_by_letters(
    weights: list[float],
    segment_windows: list[tuple[float, float]],
    groups: list[list[int]],
    pauses: list[float],
) -> list[tuple[float, float]]:
    """One (start, end) per line, split inside each segment by letters read.

    The voice reads at a nearly constant letters-per-second rate, so a line's
    share of its segment is its letters divided by the segment's letters. Cuts
    are snapped onto real pauses the same way area-based timing is, but the
    shares come from the text, which is what makes the band land on the line
    that is actually being read.
    """
    result: list[tuple[float, float]] = [segment_windows[0]] * len(weights)
    for (start, end), group in zip(segment_windows, groups):
        if not group:
            continue
        total = math.fsum(weights[index] for index in group) or 1.0
        cursor = start
        for position, index in enumerate(group):
            share = (end - start) * weights[index] / total
            line_start = cursor
            line_end = end if position == len(group) - 1 else cursor + share
            if position < len(group) - 1 and pauses:
                nearest = min(pauses, key=lambda pause: abs(pause - line_end))
                if abs(nearest - line_end) <= SNAP_WINDOW_SECONDS:
                    line_end = max(line_start + 0.05, nearest)
            result[index] = (line_start, line_end)
            cursor = line_end
    return result


def line_weight(box: list[float]) -> float:
    """Relative amount of ink on a line: its box area, never zero."""
    width = max(0.002, box[2] - box[0])
    height = max(0.002, box[3] - box[1])
    return width * height


def split_lines(weights: list[float], boundaries: int, duration: float) -> list[int]:
    """Cut a page's lines into `boundaries` consecutive runs matching time shares."""
    total = math.fsum(weights) or 1.0
    cumulative = []
    running = 0.0
    for weight in weights:
        running += weight
        cumulative.append(running / total)
    cuts: list[int] = []
    start = 0
    for index in range(1, boundaries):
        target = index / boundaries
        candidates = range(start + 1, len(weights) - (boundaries - index) + 1)
        best = min(candidates, key=lambda cut: abs(cumulative[cut - 1] - target))
        cuts.append(best)
        start = best
    return cuts


def allocate_lines(
    weights: list[float],
    segment_windows: list[tuple[float, float]],
    pauses: list[float],
    texts: list[str] | None = None,
) -> list[tuple[float, float]]:
    """One (start, end) per line, spanning the segment windows in order."""
    if not weights:
        return []
    if texts and len(texts) == len(weights) and len(segment_windows) > 1:
        groups = group_lines_by_letters(
            weights, [end - start for start, end in segment_windows]
        )
    elif len(segment_windows) != 1:
        cuts = split_lines(weights, len(segment_windows), 0.0)
        groups = []
        previous = 0
        for cut in cuts + [len(weights)]:
            groups.append(list(range(previous, cut)))
            previous = cut
    else:
        groups = [list(range(len(weights)))]

    result: list[tuple[float, float]] = []
    for (start, end), group in zip(segment_windows, groups):
        if not group:
            continue
        span = max(0.0, end - start)
        total = math.fsum(weights[index] for index in group) or 1.0
        cursor = start
        for position, index in enumerate(group):
            share = span * weights[index] / total
            line_start = cursor
            line_end = end if position == len(group) - 1 else cursor + share
            # Snap an internal cut onto a real pause, when one is nearby.
            if position < len(group) - 1 and pauses:
                nearest = min(pauses, key=lambda pause: abs(pause - line_end))
                if abs(nearest - line_end) <= SNAP_WINDOW_SECONDS:
                    line_end = max(line_start + 0.05, nearest)
            result.append((line_start, line_end))
            cursor = line_end
    while len(result) < len(weights):
        result.append(result[-1] if result else (0.0, 0.0))
    return result


def re_register(samples: array.array, sample_rate: int, steps: float) -> array.array:
    """Pitch-shift while keeping the original spectral envelope (formants).

    ``librosa`` pitch-shifts with a phase vocoder, which drags the formants up
    together with F0. Multiplying the shifted spectrum by the ratio of the
    original and shifted cepstral envelopes (the smooth part of the log
    spectrum, i.e. the vocal-tract filter) puts the formants back where the
    speaker left them. Measured on the book voice: F1 674 -> 507 Hz, F2 1873 ->
   1767 Hz, F3 2892 -> 2880 Hz, HNR 11.3 -> 19.3 dB against the reference
   480/1711/2865 Hz and 15.3 dB.
    """
    import librosa
    import numpy as np

    audio = np.asarray(samples, dtype="float32") / 32768.0
    shifted = librosa.effects.pitch_shift(audio, sr=sample_rate, n_steps=steps, res_type="soxr_hq")
    corrected = correct_envelope(audio, shifted, sample_rate)
    return array.array("h", np.clip(corrected * 32767.0, -32768, 32767).astype("int16").tobytes())


def correct_envelope(source, shifted, sample_rate: int, n_fft: int = 2048, hop: int = 256):
    """Spectral-envelope (cepstral) correction of `shifted` toward `source`."""
    import librosa
    import numpy as np

    def envelope(signal):
        spectrum = librosa.stft(signal, n_fft=n_fft, hop_length=hop, window="hann", center=True)
        log_magnitude = np.log(np.abs(spectrum) + 1e-8)
        cepstrum = np.fft.irfft(log_magnitude, n=n_fft, axis=0)
        cutoff = int(2.5 / 1000.0 * sample_rate)
        lifter = np.zeros(n_fft)
        lifter[: cutoff + 1] = 1.0
        lifter[-cutoff:] = 1.0
        return spectrum, np.fft.rfft(cepstrum * lifter[:, None], axis=0).real

    src_spectrum, src_env = envelope(source)
    shf_spectrum, shf_env = envelope(shifted)
    frames = min(src_env.shape[1], shf_env.shape[1])
    gain = np.exp(np.clip(src_env[:, :frames] - shf_env[:, :frames], -3.0, 3.0))
    corrected = librosa.istft(
        shf_spectrum[:, :frames] * gain,
        hop_length=hop,
        length=len(shifted),
        window="hann",
        center=True,
    )
    return corrected


def find_clip(directory: Path, segment_id: str) -> Path:
    """`<segment>.mp3`, or the first `<segment>--<take>.mp3` when takes are kept."""
    exact = directory / f"{segment_id}.mp3"
    if exact.is_file():
        return exact
    takes = sorted(directory.glob(f"{segment_id}--*.mp3"))
    if takes:
        return takes[0]
    raise SystemExit(f"missing clip: {exact}")


def load_clip(clip: Path, source: Path, steps: float, cache: dict) -> array.array:
    """Decoded samples, re-registered once per clip when a shift is requested."""
    if not steps:
        return decode_clip(clip)
    if clip not in cache:
        cache[clip] = re_register(decode_clip(clip), SAMPLE_RATE, steps)
    return cache[clip]


def build(
    source: Path,
    out_audio: Path,
    out_timings: Path,
    voice_dir: str = "fatat",
    shift_steps: float = 0.0,
    gap_segments: float = DEFAULT_GAP_BETWEEN_SEGMENTS,
    gap_pages: float = DEFAULT_GAP_BETWEEN_PAGES,
    pages: list[int] | None = None,
    clip_map: dict[str, str] | None = None,
    line_texts: dict[str, list[str]] | None = None,
) -> dict:
    manifest = load_manifest(source)
    if pages:
        wanted = set(pages)
        manifest["pages"] = [page for page in manifest["pages"] if page.get("pdf_page") in wanted]
        if not manifest["pages"]:
            raise SystemExit(f"no manifest page in {sorted(wanted)}")
    boxes = load_boxes(source)

    pcm_path = out_audio.with_suffix(".pcm")
    out_audio.parent.mkdir(parents=True, exist_ok=True)
    cursor = 0.0  # seconds written so far
    pages_out: list[dict] = []
    written = 0
    total_clips = 0
    batch: list[bytes] = []
    batch_bytes = 0
    pcm = open(pcm_path, "wb")
    shifted_cache: dict = {}

    def flush() -> None:
        nonlocal batch, batch_bytes
        if batch:
            pcm.write(b"".join(batch))
            batch = []
            batch_bytes = 0

    def silence(seconds: float) -> None:
        nonlocal cursor
        frames = int(round(seconds * SAMPLE_RATE))
        if frames <= 0:
            return
        flush()
        pcm.write(b"\x00\x00" * frames)
        cursor += frames / SAMPLE_RATE

    try:
        for page in manifest["pages"]:
            segments = page.get("segments") or []
            key = str(page.get("pdf_page"))
            lines = (boxes.get(key) or {}).get("lines")
            if not segments:
                continue
            page_lines = lines if lines else page.get("lines") or []
            texts = (line_texts or {}).get(key) or []
            if len(texts) == len(page_lines) and any(letter_count(text) for text in texts):
                page_line_weights = [float(letter_count(text)) for text in texts]
            else:
                page_line_weights = [line_weight(box) for box in page_lines]

            windows: list[tuple[float, float]] = []
            page_start = cursor
            pauses: list[float] = []
            per_segment: list[SegmentAudio] = []
            for order, segment in enumerate(segments):
                voice = segment.get("fatat") or {}
                if clip_map and segment["id"] in clip_map:
                    clip = Path(clip_map[segment["id"]])
                    if not clip.is_absolute():
                        clip = ROOT / clip
                    if not clip.is_file():
                        raise SystemExit(f"missing clip: {clip}")
                else:
                    clip = find_clip(source / voice_dir, segment["id"])
                samples = load_clip(clip, source, shift_steps, shifted_cache)
                duration = len(samples) / SAMPLE_RATE
                total_clips += 1
                per_segment.append(SegmentAudio(segment["id"], samples, duration))
                if order:
                    silence(gap_segments)
                seg_start = cursor
                for mark_start, mark_end in silence_marks(samples):
                    pauses.append(seg_start + (mark_start + mark_end) / 2)
                flush()
                batch.append(samples.tobytes())
                batch_bytes += len(samples) * 2
                if batch_bytes >= 8 * 1024 * 1024:
                    flush()
                cursor += duration
                windows.append((seg_start, cursor))
            page_end = cursor

            times = allocate_lines(page_line_weights, windows, pauses, texts)
            page_out = {
                "pdfPage": page["pdf_page"],
                "startMs": int(round(page_start * 1000)),
                "endMs": int(round(page_end * 1000)),
                "lines": [
                    {
                        "startMs": int(round(times[index][0] * 1000)),
                        "endMs": int(round(times[index][1] * 1000)),
                        "box": [round(float(value), 5) for value in page_lines[index]],
                        **({"text": texts[index]} if len(texts) == len(page_lines) else {}),
                    }
                    for index in range(len(page_lines))
                ],
                "segments": [
                    {
                        "id": per_segment[index].segment_id,
                        "startMs": int(round(windows[index][0] * 1000)),
                        "endMs": int(round(windows[index][1] * 1000)),
                    }
                    for index in range(len(per_segment))
                ],
            }
            pages_out.append(page_out)
            silence(gap_pages)
        flush()
    finally:
        pcm.close()

    duration_ms = int(round(cursor * 1000))
    encode(pcm_path, out_audio)
    pcm_path.unlink(missing_ok=True)

    timings = {
        "version": 1,
        "book": manifest.get("book_id", "quran-and-its-sciences"),
        "bookTitle": manifest.get("book_title", ""),
        "voice": "fatat",
        "voiceLabel": (manifest.get("voices") or {}).get("fatat", {}).get("label", ""),
        "voiceShiftSemitones": shift_steps,
        "voiceSource": "clip-map" if clip_map else voice_dir,
        "audioDest": AUDIO_DEST,
        "audioDurationMs": duration_ms,
        "pages": pages_out,
    }
    out_timings.parent.mkdir(parents=True, exist_ok=True)
    out_timings.write_text(
        json.dumps(timings, ensure_ascii=False, separators=(",", ":")) + "\n",
        encoding="utf-8",
    )
    return {
        "clips": total_clips,
        "pages": len(pages_out),
        "lines": sum(len(page["lines"]) for page in pages_out),
        "durationMs": duration_ms,
        "audioBytes": out_audio.stat().st_size,
        "timingsBytes": out_timings.stat().st_size,
    }


def encode(pcm_path: Path, out_audio: Path) -> None:
    ffmpeg = ffmpeg_executable()
    out_audio.unlink(missing_ok=True)
    command = [
        ffmpeg, "-hide_banner", "-loglevel", "error", "-y",
        "-f", "s16le", "-ar", str(SAMPLE_RATE), "-ac", "1", "-i", str(pcm_path),
        "-c:a", "libmp3lame", "-b:a", "32k", "-ar", str(SAMPLE_RATE), "-ac", "1",
        "-id3v2_version", "3", "-write_xing", "1",
        "-metadata", "title=القرآن الكريم وعلومه — قراءة آلية",
        "-metadata", "artist=ShadowBooks",
        str(out_audio),
    ]
    subprocess.run(command, check=True)


def verify(out_audio: Path, expected_ms: int) -> float:
    """Decoded length of the finished file, in seconds (drift check)."""
    import miniaudio  # type: ignore

    info = miniaudio.mp3_get_file_info(str(out_audio))
    return info.duration


def main() -> int:
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--source", default=str(ROOT / "voice-previews" / "quran"))
    parser.add_argument("--audio", default=str(ROOT / "build" / "quran-audio" / AUDIO_NAME))
    parser.add_argument("--timings", default=str(TIMINGS_ASSET))
    parser.add_argument("--voice-dir", default="fatat", help="clip directory under --source")
    parser.add_argument(
        "--shift-steps",
        type=float,
        default=0.0,
        help="re-register the clips by this many semitones (formants preserved)",
    )
    parser.add_argument("--gap-segments", type=float, default=DEFAULT_GAP_BETWEEN_SEGMENTS)
    parser.add_argument("--gap-pages", type=float, default=DEFAULT_GAP_BETWEEN_PAGES)
    parser.add_argument(
        "--line-texts",
        help="JSON {pdf page: [line text, ...]} to time lines by letters read",
    )
    parser.add_argument(
        "--clip-map",
        help="JSON {segment id: clip path} for clips that live outside --voice-dir",
    )
    parser.add_argument(
        "--pages",
        type=int,
        action="extend",
        nargs="+",
        help="only these PDF pages (the book recording covers page 5)",
    )
    args = parser.parse_args()

    source = Path(args.source)
    out_audio = Path(args.audio)
    out_timings = Path(args.timings)
    stats = build(
        source,
        out_audio,
        out_timings,
        voice_dir=args.voice_dir,
        shift_steps=args.shift_steps,
        gap_segments=args.gap_segments,
        gap_pages=args.gap_pages,
        pages=args.pages,
        clip_map=(
            json.loads(Path(args.clip_map).read_text(encoding="utf-8")) if args.clip_map else None
        ),
        line_texts=(
            json.loads(Path(args.line_texts).read_text(encoding="utf-8"))
            if args.line_texts
            else None
        ),
    )
    decoded = verify(out_audio, stats["durationMs"])
    drift_ms = decoded * 1000 - stats["durationMs"]
    print(
        "narration: {clips} clips, {pages} pages, {lines} timed lines\n"
        "  audio  : {audio} ({size:.1f} MiB, {minutes:.1f} min, decoded {decoded:.2f} s, drift {drift:+.0f} ms)\n"
        "  timings: {timings} ({tbytes:.0f} KiB)".format(
            clips=stats["clips"],
            pages=stats["pages"],
            lines=stats["lines"],
            audio=out_audio,
            size=stats["audioBytes"] / 1048576.0,
            minutes=stats["durationMs"] / 60000.0,
            decoded=decoded,
            drift=drift_ms,
            timings=out_timings,
            tbytes=stats["timingsBytes"] / 1024.0,
        )
    )
    if abs(drift_ms) > 1500:
        print("WARNING: encoded length drifts from the planned timeline", file=sys.stderr)
        return 1
    return 0


if __name__ == "__main__":
    raise SystemExit(main())
