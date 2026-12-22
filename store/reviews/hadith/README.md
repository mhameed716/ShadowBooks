# Hadith book — parts 1 + 2 merged into one file

The app's Hadith book (`books/hadith-part-1.pdf`, Book 4 in `BookCatalog`)
is a **single file**. It is produced by merging the two published Drive
parts with `scripts/merge_hadith_parts.py`:

* part 1 in full — ends with lesson 5 (الدرس الخامس), printed page 40;
* part 2 from its first content page — lesson 6 (الدرس السادس), printed
  page 41. Part 2's own cover page and the duplicated promo insert
  (its pages 1–2) are skipped, so the printed page numbering continues
  40 → 41 with no gap and no repeated cover in the middle of the book.

## Pinned sources (public Google Drive files)

| Part | Drive file id | Bytes | SHA-256 | Pages |
|---|---|---|---|---|
| 1 — الحديث part 1 ثالث ثانوي اليمن.pdf | `14V64TVQ0KKgSrn7-dEM1DhzCixi-WxUs` | 86,870,668 | `1e3311fb84168786edc9f9a63adb0c1213292d034c8b5b60b56bc4629b73e46d` | 41 |
| 2 — الحديث part 2 ثالث ثانوي اليمن.pdf | `1azLcY4ZMfcSuhKEFg072b1mjuuuCg0MK` | 72,128,310 | `77a55a23f56a3fa0c49ccd6801b95ec3b87b9e6e30e124f9711cdc6a729d0332` | 34 |

Merged result: **73 pages**, 158,903,640 bytes,
SHA-256 `7a6ea0a300856658e583f58a806a38368f586edd35e504a77af162ec3e8ba575`
(PyMuPDF 2.3, reproducible byte-for-byte).

## Visual boundary verification (human check, 2026-12-22)

Both PDFs are scanned images; their only text layer is the footer line
(`http://E-learning-moe.edu.ye`), so lesson titles cannot be checked by
text extraction. The boundary was therefore verified by rendering the
pages to images and reading them:

* Part 1, last content page (file page 41): «التقويم» of lesson 5,
  printed page **٤٠** — the end of part 1.
* Part 2, file page 3: banner «الدرس السادس — فضل الجهاد في سبيل الله»,
  printed page **٤١** — the start of lesson 6, numbering continuing
  directly from part 1.
* Part 2, file page 1 is the book's own cover (identical design to part
  1's cover) and file page 2 is the same platform promo insert that
  follows part 1's cover — neither belongs inside the merged book.
* Part 2, last page (file page 34): ministry logo back page (no printed
  page number), kept as the natural end of the merged book.

After merging with `scripts/merge_hadith_parts.py`, rendered pages 41
(printed ٤٠, lesson 5 evaluation) and 42 (printed ٤١, lesson 6 opening)
of the merged file were re-rendered and confirmed against the sources.
The merger additionally proves every merged page pixel-identical to its
source page before anything is published, and fails closed on any
SHA-256, page-count or rendering mismatch.

## Publishing

* Limited publish: GitHub Actions `publish-store.yml` with
  `mode: hadith-merged` runs `scripts/publish_hadith_merged.py`, which
  re-downloads both pinned sources in CI, merges/verifies them, uploads
  the merged PDF over the existing `books/hadith-part-1.pdf` release
  asset, bumps that catalog entry's revision by one, drops the old
  separate `books/hadith-part-2.pdf` catalog entry if one remains, and
  uploads `catalog.json` last. The old part 2 release asset file is left
  in place, unreferenced; no app code ever pointed at it.
* Full collects stay merged: `scripts/download_books.sh` (full mode)
  runs the merger `--in-place` on `hadith-part-1.pdf` after downloading,
  so a later full publish stages the same single merged file and can
  never revert the book to part 1 alone.

## Publication record

* 2026-12-22 — GitHub Actions run `51176958700`
  (`mode: hadith-merged`) succeeded. The publisher downloaded both
  pinned Drive sources in CI, merged and pixel-verified them, and
  uploaded the result over the existing Hadith release asset.
* Published PDF asset
  `f-5273cd3864765249d19c109718fd1b6350e7c877db317df30d3ce1df0eaba5f1.pdf`:
  158,903,640 bytes,
  SHA-256 `7a6ea0a300856658e583f58a806a38368f586edd35e504a77af162ec3e8ba575`
  (matches the locally verified merge byte-for-byte).
* Cover asset
  `c-5273cd3864765249d19c109718fd1b6350e7c877db317df30d3ce1df0eaba5f1.jpg`:
  21,178 bytes, SHA-256
  `8dbca9280abe85109dde4b91fdc1136c014a4020a7e68c123fbbce3cdcdaf790`.
* `catalog.json` after publish: 35,799 bytes, SHA-256
  `252d97b71d4ccb7ceb4bf33b7160892382f07dabf29fcffc2d749e4579b0a8d7`;
  the Hadith entry's revision was bumped by one and every other entry
  verified unchanged by the publisher.
* The old separate part 2 release asset
  (`f-42d8735108d1c45b1430b45a45d3f51dbf0fb0ab221fbcae12c59fdf735d0260.pdf`,
  72,128,310 bytes) remains in the release, unreferenced.
