#!/usr/bin/env python3
"""Build the Unit 4 (Electronic Devices) physics pack: 5 models x 50 questions.

Bank: the 138 manually classified Unit-4 questions from the 20 source models
(store/packs/physics-2025-model-01..20.json), each with an authored explanation
(store/reviews/physics-unit04/explanations.jsonl).
Supplement: 112 textbook questions (store/reviews/physics-unit04/supplements.jsonl)
filling every lesson bucket to 25 true/false + 25 multiple-choice, so each of
the 5 models holds 25 TF (q1-25) + 25 MCQ (q26-50), balanced 5+5 per lesson.

Every question carries: explanation, book unit/lesson, and the printed textbook
page where the topic is explained (store/reviews/physics-unit04/book-pages.json).
"""
import hashlib
import json
import random
import sys
from pathlib import Path

ROOT = Path(__file__).resolve().parent.parent
PACKS = ROOT / "store" / "packs"
REVIEW = ROOT / "store" / "reviews" / "physics-unit04"
UNIT_LABEL = "الوحدة الرابعة"
UNIT_SLUG = "physics-t2-unit4"
UNIT_AR = "الوحدة الرابعة: الأجهزة الإلكترونية"
BUCKETS = ["غازات", "كاثود", "اسيلوسكوب", "رادار", "لاسلكي"]
BUCKET_LESSON = {
    "غازات": "التوصيل الكهربائي في الغازات",
    "كاثود": "أنبوبة أشعة الكاثود",
    "اسيلوسكوب": "كاشف الذبذبات (الإسيلوسكوب)",
    "رادار": "الرادار",
    "لاسلكي": "إرسال واستقبال الموجات اللاسلكية",
}
LESSON_BUCKET = {
    "التوصيل الكهربائي في الغازات": "غازات",
    "أنبوبة أشعة الكاثود": "كاثود",
    "كاشف الذبذبات (الإسيلوسكوب)": "اسيلوسكوب",
    "الرادار": "رادار",
    "إرسال واستقبال الموجات اللاسلكية": "لاسلكي",
    "الإرسال الإذاعي": "لاسلكي",
    "الاستقبال الإذاعي": "لاسلكي",
    "التلفاز": "لاسلكي",
    "عملية إرسال الصور تلفازيًّا": "لاسلكي",
    "التلفاز الملون": "لاسلكي",
}
ORDINALS = ["الأول", "الثاني", "الثالث", "الرابع", "الخامس", "السادس", "السابع", "الثامن", "التاسع", "العاشر"]


def load_jsonl(path):
    return [json.loads(line) for line in path.read_text(encoding="utf-8").splitlines() if line.strip()]


def source_model_sha():
    d = json.loads((PACKS / "physics-2025-model-01.json").read_text(encoding="utf-8"))
    return d["models"][0]["source_pdf_sha256"]


def main():
    pages = {}
    pages_path = REVIEW / "book-pages.json"
    if pages_path.exists():
        pages = json.loads(pages_path.read_text(encoding="utf-8"))
    missing = [lesson for lesson in LESSON_BUCKET if not isinstance(pages.get(lesson), int)]
    if missing:
        sys.exit(f"Missing printed textbook pages in book-pages.json for lessons: {missing}")

    explanations = {row["id"]: row for row in load_jsonl(REVIEW / "explanations.jsonl")}
    # Exclude source questions whose text duplicates another bank question
    # (same stem repeated across the original models); replaced by fresh
    # textbook supplements so the 250 bank questions are all unique.
    EXCLUDE_DUPLICATES = {
        "m20-q9", "m17-q33", "m12-q47", "m02-q47", "m20-q20", "m05-q31",
        "m14-q19", "m03-q32", "m17-q31", "m12-q9", "m04-q31", "m19-q47", "m22-q30", "m23-q48",
    }
    for key in EXCLUDE_DUPLICATES:
        explanations.pop(key, None)
    supplements = load_jsonl(REVIEW / "supplements.jsonl")

    # ---- bank questions from the 20 source models (via explanations keys) ----
    bank = []  # each: dict with bucket, type, question payload fields
    by_model = {}
    for key in explanations:
        mnum = int(key[1:3])
        qnum = int(key[5:])
        if mnum not in by_model:
            d = json.loads((PACKS / f"physics-2025-model-{mnum:02d}.json").read_text(encoding="utf-8"))
            by_model[mnum] = {q["number"]: q for q in d["models"][0]["questions"]}
        orig = by_model[mnum][qnum]
        row = explanations[key]
        bucket = LESSON_BUCKET[row["lesson"]]
        bank.append({
            "bucket": bucket,
            "lesson": row["lesson"],
            "type": orig["type"],
            "text": orig["text"],
            "options": [o["text"] for o in orig["options"]],
            "correct": orig["correct_option_number"],
            "points": orig["points"],
            "explanation": row["explanation"],
            "source_model_number": mnum,
            "source_pdf_page": orig.get("source_pdf_page"),
            "source_question_number": orig.get("source_question_number"),
            "answer_key_pdf_page": orig.get("answer_key_pdf_page"),
            "answer_status": orig.get("answer_status"),
            "image": (orig.get("image_mime_type"), orig.get("image_data_base64")),
        })

    # ---- supplement questions from the textbook lessons ----
    for s in supplements:
        bank.append({
            "bucket": LESSON_BUCKET[s["lesson"]],
            "lesson": s["lesson"],
            "type": s["type"],
            "text": s["text"],
            "options": s.get("options") or ["صح", "خطأ"],
            "correct": s["correct"],
            "points": 1 if s["type"] == "true_false" else 2,
            "explanation": s["explanation"],
            "source_model_number": None,
            "source_pdf_page": None,
            "source_question_number": None,
            "answer_key_pdf_page": None,
            "answer_status": "supplement_from_textbook",
            "image": (None, None),
        })

    # normalize TF options for supplements (stored as plain strings too)
    for item in bank:
        if item["type"] == "true_false" and item["options"] and isinstance(item["options"][0], str):
            item["options"] = ["صح", "خطأ"]

    # ---- deal into 5 models: per bucket 25 TF + 25 MCQ -> 5+5 per model ----
    rng = random.Random(20251224)
    dealt = {b: {"true_false": [[] for _ in range(10)], "multiple_choice": [[] for _ in range(10)]} for b in BUCKETS}
    for bucket in BUCKETS:
        for qtype in ("true_false", "multiple_choice"):
            pool = [x for x in bank if x["bucket"] == bucket and x["type"] == qtype]
            assert len(pool) == 50, f"{bucket}/{qtype}: expected 50, got {len(pool)}"
            seed = int(hashlib.sha256(f"{bucket}|{qtype}".encode()).hexdigest()[:8], 16)
            random.Random(seed).shuffle(pool)
            for i, item in enumerate(pool):
                dealt[bucket][qtype][i % 10].append(item)

    def interleave(items_by_bucket):
        out = []
        idx = 0
        remaining = True
        while remaining:
            remaining = False
            for b in BUCKETS:
                lst = items_by_bucket[b]
                if idx < len(lst):
                    out.append(lst[idx])
                    remaining = True
            idx += 1
        return out

    models = []
    for k in range(10):
        tf_items = interleave({b: dealt[b]["true_false"][k] for b in BUCKETS})
        mcq_items = interleave({b: dealt[b]["multiple_choice"][k] for b in BUCKETS})
        ordered = tf_items + mcq_items
        assert len(ordered) == 50 and len(tf_items) == 25 and len(mcq_items) == 25
        questions = []
        for n, item in enumerate(ordered, start=1):
            opts = list(item["options"])
            correct = item["correct"]
            if item["type"] == "multiple_choice":
                seed = int(hashlib.sha256(f"u04-m{k+1}-q{n}|{item['text']}".encode()).hexdigest()[:8], 16)
                order = list(range(len(opts)))
                random.Random(seed).shuffle(order)
                correct_text = opts[item["correct"] - 1]
                new_opts = [opts[i] for i in order]
                correct = new_opts.index(correct_text) + 1
                opts = new_opts
            else:
                correct_text = opts[correct - 1]
            q = {
                "id": f"u04-m{k+1:02d}-q{n:02d}",
                "number": n,
                "type": item["type"],
                "text": item["text"],
                "options": [{"number": i + 1, "text": t} for i, t in enumerate(opts)],
                "correct_option_number": correct,
                "correct_answer_text": correct_text,
                "points": item["points"],
                "source_pdf_page": item["source_pdf_page"],
                "source_question_number": item["source_question_number"],
                "answer_key_pdf_page": item["answer_key_pdf_page"],
                "answer_status": item["answer_status"],
                "explanation": item["explanation"],
                "book_page_for_explanation": pages[item["lesson"]],
                "review_status": "approved_for_app",
                "source_model_number": item["source_model_number"],
                "book_unit_ar": UNIT_AR,
                "book_lesson_ar": item["lesson"],
            }
            if item["image"][0] and item["image"][1]:
                q["image_mime_type"], q["image_data_base64"] = item["image"]
            questions.append(q)
        models.append({
            "id": f"unit04-model-{k+1:02d}",
            "title": f"{UNIT_LABEL} — النموذج {ORDINALS[k]}",
            "academic_year": "2025",
            "duration_seconds": None,
            "source_pdf": "نماذج_اختبارات_فيزياء_ثالث_ثانوي_2025م.pdf + كتاب الفيزياء للصف الثالث الثانوي (الوحدة الرابعة)",
            "source_pdf_sha256": source_model_sha(),
            "source_pdf_pages": [3],
            "answer_key_pdf_page": None,
            "review_status": "approved_for_app",
            "app_delivery_status": "store_asset",
            "review_notes_ar": [
                "نموذج من نماذج الوحدة الرابعة (الأجهزة الإلكترونية): 50 سؤالًا (25 صح/خطأ + 25 اختيار من متعدد)، متوازنة على دروس الوحدة الخمسة.",
                "الأسئلة مأخوذة من النماذج الأربعة والعشرين للفيزياء 2025 (موثقة برقم النموذج والسؤال الأصلي) مع أسئلة مكمّلة من دروس كتاب الفيزياء لسد النقص حتى 500 سؤال فريد للوحدة.",
                "لكل سؤال تفسير للإجابة وموثع في الكتاب: الوحدة والدرس ورقم صفحة بداية الدرس في كتاب الفيزياء.",
            ],
            "questions": questions,
        })

    # One single-model pack per model, exactly like the published chemistry
    # unit packs: packTitle "الوحدة الرابعة — النموذج NN", model title
    # "الوحدة الرابعة — النموذج الأول", section t2_u1 in the store catalog.
    sys.path.insert(0, str(ROOT / "scripts"))
    from build_store_catalog import parse_exam_model_pack
    for k, model in enumerate(models):
        filename = f"{UNIT_SLUG}-2025-model-{k + 1:02d}.json"
        out = PACKS / filename
        pack = {
            "kind": "shadowbooks_exam_models",
            "schema_version": 1,
            "subject_number": 10,
            "title": f"{UNIT_LABEL} — النموذج {k + 1:02d}",
            "year": 2025,
            "models": [model],
        }
        out.write_text(json.dumps(pack, ensure_ascii=False, indent=2) + "\n", encoding="utf-8")
        meta = parse_exam_model_pack(out, f"exams/10/{filename}")
        print("Wrote", out, out.stat().st_size, "bytes")
        print("Validated:", meta)
    for model in models:
        src = sum(1 for q in model["questions"] if q["source_model_number"] is not None)
        print(model["id"], "questions:", len(model["questions"]), "from-models:", src, "supplements:", 50 - src)


if __name__ == "__main__":
    main()
