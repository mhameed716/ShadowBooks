#!/usr/bin/env python3
"""Analyse a voice recording with Praat, so its character can be described.

The environment has no voice-cloning model (and no access to the model hubs), so
this cannot make a new recording speak in someone's voice. What it *can* do is
measure that voice with the same toolkit a phonetician uses, and then pick the
closest available synthesiser by numbers instead of by guessing:

  * **F0** — median, range and the 10th/90th percentile of the pitch. This is
    what "a soft voice" means acoustically.
  * **Formants** — F1/F2 medians: the vowel space the speaker lives in, which
    separates a bright, fronted delivery from a dark, back one.
  * **HNR** — harmonics-to-noise ratio: how clean/breathy the voice is.
  * **Rhythm** — speech rate (syllables ≈ voiced vowel nuclei per second) and
    the pause profile, which is what makes a reading sound unhurried.
  * **Loudness** — mean and 95th percentile intensity in dB.

Usage:
    python3 scripts/analyze_voice.py clip.mp3 [clip2.mp3 …] [--json out.json]
"""
from __future__ import annotations

import argparse
import json
import math
import subprocess
import tempfile
from pathlib import Path

import numpy as np
import parselmouth
from parselmouth.praat import call

WAV_RATE = 16000


def to_wav(path: Path) -> Path:
    """Praat reads WAV best; decode anything with the ffmpeg from imageio."""
    handle = tempfile.NamedTemporaryFile(suffix=".wav", delete=False)
    handle.close()
    target = Path(handle.name)
    if path.suffix.lower() == ".wav":
        return path
    import imageio_ffmpeg

    subprocess.run(
        [
            imageio_ffmpeg.get_ffmpeg_exe(), "-hide_banner", "-loglevel", "error",
            "-y", "-i", str(path), "-ac", "1", "-ar", str(WAV_RATE), str(target),
        ],
        check=True,
    )
    return target


def percentile(values: np.ndarray, q: float) -> float:
    values = values[~np.isnan(values)]
    if values.size == 0:
        return float("nan")
    return float(np.percentile(values, q))


def analyse(path: Path) -> dict:
    wav = to_wav(path)
    sound = parselmouth.Sound(str(wav))
    pitch = sound.to_pitch(time_step=0.01, pitch_floor=70, pitch_ceiling=500)
    f0 = pitch.selected_array["frequency"]
    f0 = f0[f0 > 0]

    formants = sound.to_formant_burg(time_step=0.01, max_number_of_formants=5)
    times = formants.xs()
    f1, f2, f3 = [], [], []
    for t in times:
        v1 = formants.get_value_at_time(1, t)
        v2 = formants.get_value_at_time(2, t)
        v3 = formants.get_value_at_time(3, t)
        if v1 and not math.isnan(v1) and v1 < 1200:
            f1.append(v1)
        if v2 and not math.isnan(v2):
            f2.append(v2)
        if v3 and not math.isnan(v3):
            f3.append(v3)

    harmonicity = sound.to_harmonicity_cc(minimum_pitch=70.0)
    hnr = harmonicity.values[harmonicity.values > -200]
    intensity = sound.to_intensity(minimum_pitch=70.0)
    db = intensity.values.T[intensity.values.shape[1] // 10:]
    db = db[~np.isnan(db)]

    # (floor, time step, silence threshold, min silent, min sounding, labels)
    # This Praat build takes: silence threshold, min silent, min sounding, labels.
    silence = call(intensity, "To TextGrid (silences)", -25.0, 0.20, 0.10,
                   "silent", "sounding")
    pauses = 0
    pause_total = 0.0
    labels = call(silence, "Get number of intervals", 1)
    for index in range(1, labels + 1):
        label = call(silence, "Get label of interval", 1, index)
        if label == "silent":
            start = call(silence, "Get start time of interval", 1, index)
            end = call(silence, "Get end time of interval", 1, index)
            pauses += 1
            pause_total += end - start

    # Speech rate, in syllables per second of *speech* (pauses excluded).
    # Without a language model, a syllable is counted as one continuous stretch
    # of voicing: fricatives and stops interrupt voicing, so a run of voicing
    # between two voicing breaks is a syllable nucleus or a short cluster of
    # them. The count is a rate indicator, not a phonetic transcript.
    duration = sound.get_total_duration()
    f0_series = pitch.selected_array["frequency"]
    voiced_flag = f0_series > 0
    runs = 0
    silent_steps = 0
    for voiced_step in voiced_flag:
        if voiced_step:
            if silent_steps >= 2:      # >= 20 ms without voicing starts a new run
                runs += 1
            silent_steps = 0
        else:
            silent_steps += 1
    if voiced_flag.size and voiced_flag[-1]:
        runs += 1
    speech_seconds = max(0.2, duration - pause_total)
    syllable_rate = runs / speech_seconds

    result = {
        "file": path.name,
        "duration_s": round(duration, 2),
        "f0_median_hz": round(float(np.median(f0)), 1) if f0.size else None,
        "f0_p10_hz": round(percentile(f0, 10), 1),
        "f0_p90_hz": round(percentile(f0, 90), 1),
        "f0_range_st": round(12 * math.log2(percentile(f0, 90) / percentile(f0, 10)), 2)
        if f0.size else None,
        "f1_median_hz": round(float(np.median(f1)), 1) if f1 else None,
        "f2_median_hz": round(float(np.median(f2)), 1) if f2 else None,
        "f3_median_hz": round(float(np.median(f3)), 1) if f3 else None,
        "hnr_db": round(float(np.median(hnr)), 1) if hnr.size else None,
        "intensity_mean_db": round(float(np.mean(db)), 1) if db.size else None,
        "intensity_p95_db": round(float(np.percentile(db, 95)), 1) if db.size else None,
        "syllables_per_s": round(syllable_rate, 2),
        "pauses": pauses,
        "pause_share": round(pause_total / duration, 2) if duration else 0.0,
    }
    if wav != path:
        wav.unlink(missing_ok=True)
    return result


def describe(row: dict) -> str:
    """One line of plain Arabic about what the numbers mean."""
    f0 = row["f0_median_hz"] or 0
    if f0 < 165:
        pitch = "طبقة منخفضة (رنانة، ثقيلة)"
    elif f0 < 200:
        pitch = "طبقة متوسطة (دافئة)"
    elif f0 < 240:
        pitch = "طبقة متوسطة عالية (فتاة/شاب)"
    else:
        pitch = "طبقة عالية (خفيفة جدًا)"
    f2 = row["f2_median_hz"] or 0
    tone = "أمامية/مشرقة" if f2 > 1700 else ("خلفية/داكنة" if f2 < 1300 else "متوازنة")
    hnr = row["hnr_db"] or 0
    clean = "نظيف" if hnr > 15 else ("نَفَسي قليلًا" if hnr > 9 else "نَفَسي")
    pace = "هادئ" if row["syllables_per_s"] < 4.2 else ("متوسط" if row["syllables_per_s"] < 5.2 else "سريع")
    return f"{pitch} · نبرة {tone} · صوت {clean} · إيقاع {pace} ({row['syllables_per_s']} مقطع/ثانية) · وقفات {row['pause_share']*100:.0f}%"


def main() -> int:
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("files", nargs="+")
    parser.add_argument("--json", default=None)
    args = parser.parse_args()
    rows = [analyse(Path(name)) for name in args.files]
    for row in rows:
        print(f"\n{row['file']}  ({row['duration_s']} s)")
        print(f"  F0 median {row['f0_median_hz']} Hz  (p10 {row['f0_p10_hz']} · "
              f"p90 {row['f0_p90_hz']} · range {row['f0_range_st']} semitones)")
        print(f"  F1 {row['f1_median_hz']}  F2 {row['f2_median_hz']}  F3 {row['f3_median_hz']} Hz")
        print(f"  HNR {row['hnr_db']} dB · intensity {row['intensity_mean_db']} dB "
              f"(p95 {row['intensity_p95_db']})")
        print(f"  rhythm: {row['syllables_per_s']} syll/s · pauses {row['pauses']} "
              f"({row['pause_share']*100:.0f}% of the time)")
        print(f"  → {describe(row)}")
    if args.json:
        Path(args.json).write_text(json.dumps(rows, ensure_ascii=False, indent=1), encoding="utf-8")
    return 0


if __name__ == "__main__":
    raise SystemExit(main())
