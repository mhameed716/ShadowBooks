#!/usr/bin/env bash
# Prepare the single-file Quran narration after the books are in place.
#
# The narration itself is authored outside the build (see
# `scripts/build_quran_narration.py`): once the segments in
# `voice-previews/quran/` are final, the joined MP3 and its line timings are
# published to the `store` release and only the compact timing sidecar travels
# in Git. CI therefore never re-encodes: it regenerates the timings file when
# the segment manifest is present, and otherwise keeps the committed one.
set -euo pipefail

ROOT_DIR="$(cd "$(dirname "${BASH_SOURCE[0]}")/.." && pwd)"
SOURCE_DIR="$ROOT_DIR/voice-previews/quran"
TIMINGS="$ROOT_DIR/app/src/shared/assets/reader/quran-narration.json"

if [[ -f "$SOURCE_DIR/manifest.json" && -d "$SOURCE_DIR/fatat" ]]; then
  echo "Rebuilding the Quran narration timings from $SOURCE_DIR ..."
  python3 "$ROOT_DIR/scripts/build_quran_narration.py" \
    --source "$SOURCE_DIR" \
    --audio "$ROOT_DIR/build/quran-audio/quran-and-its-sciences-narration.mp3" \
    --timings "$TIMINGS"
else
  echo "No narration segments in the checkout; keeping the committed timings ($TIMINGS)."
fi

if [[ ! -s "$TIMINGS" ]]; then
  echo "ERROR: $TIMINGS is missing and no source segments are available." >&2
  exit 1
fi

# The timings describe one specific audio file. If this run did not rebuild the
# MP3, say so loudly: the store cannot offer the narration until the authored
# file is uploaded by hand to the `store` release (see store/README.md).
if [[ -f "$ROOT_DIR/build/quran-audio/quran-and-its-sciences-narration.mp3" ]]; then
  echo "Narration audio rebuilt: build/quran-audio/quran-and-its-sciences-narration.mp3"
else
  echo "NOTE: narration MP3 not rebuilt in this run; the published copy on the store release is used."
fi
