# ShadowBooks store content

The in-app store reads one fixed GitHub Release (tag `store`). Its
`catalog.json` lists every content file with:

- `dest` — where the file belongs inside the app, e.g.
  `books/mathematics.pdf` (library), `books/study/summaries/…` or
  `books/study/exams/…` (traditional PDF resources), or
  `exams/09/chemistry-models.json` (automatic-exam model pack). The app stores
  each file under exactly this destination; placement is decided here, never
  guessed by the app.
- `size`, `sha256` — verified by the app before a download is accepted.
- `rev` — bumped automatically when a file's bytes change, so installed
  apps can offer an update.

## Publishing (one command)

Run the **Publish Store Content** workflow (Actions tab → Run workflow, or any
push touching this folder). It collects textbooks and study PDFs from their
existing sources, validates linked automatic-exam packs, rebuilds the catalog,
uploads new or changed files, and publishes `catalog.json` last. GitHub is
the durable source of truth for content; external links are only a first-intake
path.

## Adding traditional PDF content

- **By link**: add an entry to `sources.json`:
  `{"dest": "books/study/summaries/13-…/04-….pdf", "url": "https://…"}`.
  The publisher downloads it, verifies it is a real PDF, and catalogues it.
- **By hand** (e.g. a file attached in a work session): upload the PDF to the
  `store` release, then declare its placement in `manual-entries.json`:
  `{"dest": "books/study/exams/…pdf", "size": 123, "sha256": "…"}`. The next
  publish verifies the uploaded asset against the declaration.

## The whole-book narration («القراءة الآلية»)

One book can ship as **one audio file for the whole book**, read aloud page by
page. It lives at `audio/narration/<book>-narration.mp3` (never under
`audio/alarms/`, which the alarm picker reads) and is published by hand, once,
because it is authored audio rather than something a build can re-encode:
`scripts/build_quran_narration.py` joins the reviewed segments, writes the
timing sidecar at `app/src/shared/assets/reader/quran-narration.json`, and the
finished MP3 is uploaded to the `store` release under its catalog asset name
`f-<sha256(dest)>.mp3`. Repeat the `f-…` upload and swap the checksum in
`manual-entries.json` whenever the narration changes.

The declaration in `manual-entries.json` carries, besides `size`/`sha256`/`rev`:

- `audioTitle` — the title shown under the book in the store and in
  «الملفات المحمّلة»;
- `audioBook` — the PDF whose cover and library shelf the audio belongs to
  (for example `books/quran-and-its-sciences.pdf`);
- `audioDurationMs` — the exact length, so the app can show whole minutes
  before downloading.

If the checkout no longer holds the MP3 (it is deliberately not committed),
publish it through the **Upload the whole-book narration audio** workflow with a
download link — it converts a Google Drive link, checks the bytes against
`manual-entries.json`, and uploads them under the expected asset name. Until
that upload happens the publish keeps the narration *out* of `catalog.json`, so
no phone is ever offered a download that cannot finish.

The app then offers the file under its book in the store's library section,
badges the shelf cover once it is on the phone, and the reader's
«القراءة الآلية» button plays it with automatic page turns and the pointing
finger. `scripts/publish_store.sh` already verifies declared-only entries
against the release, so a publish that does not carry the MP3 keeps it intact.

## Adding automatic-exam model packs

Automatic-exam packs are JSON, separate from traditional exam PDFs. They are
stored at `exams/<two-digit-subject-number>/<ascii-slug>.json`; the supported
subject numbers are the numbered books in `BookCatalog` (01–13). A pack enters
the same size/SHA-256-verified catalog and is downloaded into the app's private
content directory (maximum pack size: 10 MiB). The app validates each pack's
schema and answer keys before installing it. Once downloaded, approved models
remain available without an internet connection. The existing Quran model at
`app/src/shared/assets/exams/quran_2026_models.json` stays bundled in the APK
and is not replaced by a store pack.

The pack schema is:

- root `kind`: `shadowbooks_exam_models`, `schema_version`: `1`,
  `subject_number`, `title`, and `models`;
- each deliverable model has `review_status: "approved_for_app"`,
  `app_delivery_status: "store_asset"`, an `id`, `title`, and `questions`;
- each question must have `review_status: "approved_for_app"`, the supported
  `type` (`true_false`, `multiple_choice`, or `written_response`), exact
  question text/options, and the reviewed answer-key fields. A question may
  include one inline illustration using paired `image_mime_type` (`image/png`
  or `image/jpeg`) and `image_data_base64` fields (maximum decoded size 2 MiB);
  the app displays it beneath the question text, and the publisher verifies its
  signature and size. A written
  response must have an empty `options` list, a null or absent
  `correct_option_number`, and no `correct_answer_text`; the app never
  invents or auto-scores a text answer.
- unapproved draft/future models are ignored; at least one approved model is
  required in a published pack. The builder checks the pack schema and that
  its subject number matches the `exams/<subject>/` destination before adding
  it to the catalog. It also publishes `contentType`, `subjectNumber`,
  `packTitle`, and approved `modelTitles` so the app can list a model by name
  before download.

- **By link**: add a `dest` ending in `.json` and a `url` to `sources.json`.
  The publisher first stages a matching checked-in `store/packs/<filename>` when
  present, otherwise it downloads the declared URL, then validates the JSON
  pack before publishing it.
- **By hand**: upload the pack to the `store` release as the asset named
  `f-<SHA-256 of the UTF-8 destination>.json`, then add its metadata and
  checksum to `manual-entries.json`, for example:

  ```json
  {
    "dest": "exams/09/chemistry-models.json",
    "size": 12345,
    "sha256": "<64-character SHA-256>",
    "subjectNumber": 9,
    "packTitle": "نماذج الاختبار الآلي للكيمياء",
    "modelTitles": ["النموذج الأول"]
  }
  ```

  For hand-uploaded packs the publisher verifies the declared size and hash
  against the release. The app separately validates the JSON schema and
  answer-key structure before showing questions.

Adding a later model is additive: it appears in **الاختبارات → الاختبار الآلي**
for its subject after download and remains available offline. Keep traditional
PDF tests under `books/study/exams/`; the two content paths do not overwrite
one another.

Nothing here requires an app build: phones see new or revised files the next
time they open the store.

## نماذج اللغة العربية الآلية (المادة 06)

تصل نماذج وزارة التربية اليمنية للغة العربية (2026: 28 نموذجا، 2025: 27 نموذجا)
في حزمتين لكل ورقة، مقسومتين كما يظهر في شريط التبويبات:

- `exams/06/arabic-<السنة>-p<رمز>-nahw.json` — النحو والصرف:
  الأسئلة 1–5 (صح/خطأ) و17–26 (اختيار من متعدد)، التبويب `t1_grammar`.
- `exams/06/arabic-<السنة>-p<رمز>-qiraa.json` — القراءة والنصوص والأدب:
  الأسئلة 6–16 (صح/خطأ) و27–46 (اختيار من متعدد) وسؤال التعبير 47، التبويب `t2_reading`.

كل سؤال يحمل `explanation` يذكر القاعدة ويحدد موضعها في الورقة (صفحة النموذج ورقم
السؤال)، و`correct_option_number` منقولا من ورقة الإجابة المرفقة بالنموذج نفسه
(`answer_status: transcribed_from_answer_key`). سؤال التعبير (47) لا يُصحح آليا ويصل
بصورة صندوق الموضوعين كما هي في الورقة (`image_data_base64`). أرقام الأسئلة داخل كل
حزمة متسلسلة من 1، ويحمل كل سؤال `source_question_number` برقمه الأصلي في الورقة.
