#!/usr/bin/env python3
"""Verify the release APK packages all four study reminder sounds in res/raw."""
from __future__ import annotations

from argparse import ArgumentParser
from hashlib import sha256
from pathlib import Path
import re
import subprocess
from zipfile import BadZipFile, ZIP_STORED, ZipFile

EXPECTED_SOUNDS = (
    'study_sound_1',
    'study_sound_2',
    'study_sound_3',
    'study_sound_4',
)

RESOURCE_HEADER_RE = re.compile(
    r'^\s*resource\s+(0x[0-9a-fA-F]+)\s+(?:[A-Za-z0-9_.]+:)?raw/([A-Za-z0-9_]+)\b'
)
FILE_ENTRY_RE = re.compile(r'\(file\)\s+(\S+)')


def is_mp3_header(chunk: bytes) -> bool:
    trimmed = chunk.lstrip(b'\x00')
    return trimmed.startswith(b'ID3') or (
        len(trimmed) >= 2 and trimmed[0] == 0xFF and (trimmed[1] & 0xE0) == 0xE0
    )


def resolve_raw_resources(apk: Path, aapt2: str) -> dict[str, tuple[str, str]]:
    """Map raw resource names to (resource_id, apk_zip_path) using aapt2."""
    proc = subprocess.run(
        [aapt2, 'dump', 'resources', str(apk)],
        capture_output=True,
        text=True,
        check=False,
    )
    if proc.returncode != 0:
        raise SystemExit(
            f'aapt2 dump resources failed ({proc.returncode}): {proc.stderr.strip()}'
        )

    found: dict[str, tuple[str, str]] = {}
    current_name: str | None = None
    current_id: str | None = None
    for line in proc.stdout.splitlines():
        header = RESOURCE_HEADER_RE.match(line)
        if header:
            current_id, current_name = header.group(1), header.group(2)
            continue
        if line.lstrip().startswith('resource '):
            current_name = None
            current_id = None
            continue
        if current_name and current_id and current_name not in found:
            file_match = FILE_ENTRY_RE.search(line)
            if file_match:
                found[current_name] = (current_id, file_match.group(1))
    return found


def verify(apk: Path, aapt2: str) -> None:
    raw_map = resolve_raw_resources(apk, aapt2)
    missing = [name for name in EXPECTED_SOUNDS if name not in raw_map]
    if missing:
        raise SystemExit(f'Missing study reminder raw resources in APK: {missing}')

    try:
        with ZipFile(apk) as archive:
            for name in EXPECTED_SOUNDS:
                res_id, entry_path = raw_map[name]
                try:
                    info = archive.getinfo(entry_path)
                except KeyError as error:
                    raise SystemExit(
                        f'Resource raw/{name} ({res_id}) points to missing APK entry: {entry_path}'
                    ) from error
                if info.compress_type != ZIP_STORED:
                    raise SystemExit(
                        f'raw/{name} ({entry_path}) must be stored uncompressed (ZIP_STORED), '
                        f'got compress_type={info.compress_type}'
                    )
                data = archive.read(info)
                if len(data) <= 1_024 or not is_mp3_header(data[:4096]):
                    raise SystemExit(
                        f'raw/{name} ({entry_path}) is not a valid MP3: '
                        f'{len(data)} bytes, head={data[:16].hex()}'
                    )
                digest = sha256(data).hexdigest()[:12]
                print(
                    f'Bundled study sound verified: raw/{name} ({res_id}) -> '
                    f'{entry_path}, {len(data):,} bytes, STORED, sha256:{digest}...'
                )
    except BadZipFile as error:
        raise SystemExit(f'Not a valid APK/ZIP: {apk}') from error


if __name__ == '__main__':
    parser = ArgumentParser(description=__doc__)
    parser.add_argument('--apk', required=True, type=Path)
    parser.add_argument('--aapt2', default='aapt2')
    args = parser.parse_args()
    verify(args.apk, args.aapt2)
