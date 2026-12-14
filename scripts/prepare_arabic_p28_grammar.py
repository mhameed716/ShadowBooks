"""Prepare only reviewed P.28 grammar sections; never process other papers.

References use printed folios, not scan indices. The grammar scan contains
facing-page spreads, so references deliberately retain both folios rather than
claiming a single page that cannot be isolated in the OCR transcription.
"""
from copy import deepcopy
import json
from pathlib import Path

ROOT = Path(__file__).resolve().parents[1]
SLUG = "arabic-2026-p28-nahw"
BOOK_TITLE = "النحو والصرف"
# Manually checked against the grammar textbook spreads. In particular, do not
# reuse the old automated matching (which routed الحال to عطف and التوكيد to النسب).
# number: (lesson, printed start, printed end, zero-based scan page)
REFERENCES = {
    1: ("النعت السببي؛ والبدل", 111, 112, 56),
    2: ("أسلوب الاستثناء: التام المثبت", 81, 82, 41),
    3: ("أسلوب النداء: المنادى المضاف", 89, 90, 45),
    4: ("أسلوب المدح والذم: أحكام المخصوص", 99, 100, 50),
    5: ("الحال: الحال الجملة وتعدد الحال", 49, 52, 25),
    6: ("التوكيد اللفظي", 127, 128, 64),
    7: ("المفعول معه: وجوب العطف وامتناع المعية", 39, 40, 20),
    8: ("المفعول لأجله", 25, 26, 13),
    9: ("عطف النسق: معاني حروف العطف", 121, 124, 61),
    10: ("المفعول فيه: ظرف الزمان", 29, 32, 15),
    11: ("أسلوب الاستثناء: إلا وغير وسوى", 79, 82, 40),
    12: ("التمييز: تمييز النسبة الملحوظ", 59, 60, 30),
    13: ("البدل: بدل التفصيل", 137, 138, 69),
    14: ("تمييز العدد: تذكير العدد وتأنيثه", 67, 68, 34),
    15: ("الكشف في المعاجم: معرفة أصول الكلمات", 155, 156, 78),
}


def dump(path, data):
    path.write_text(json.dumps(data, ensure_ascii=False, indent=1) + "\n", encoding="utf-8")


def prepare():
    path = ROOT / "store/packs" / f"{SLUG}.json"
    pack = json.loads(path.read_text(encoding="utf-8"))
    model = pack["models"][0]
    assert len(model["questions"]) == 15
    for question in model["questions"]:
        lesson, first, last, scan = REFERENCES[question["number"]]
        pages = f"{first}–{last}"
        body = question["explanation"].split("\n\nالمصدر:")[0]
        reference = f"المصدر: {BOOK_TITLE} — {lesson}، ص {pages} (ترقيم الكتاب المطبوع)."
        if question["number"] == 1:
            reference += " ولتعريف البدل: ص 135–136."
        question["explanation"] = body + "\n\n" + reference
        question["book_page_for_explanation"] = first
        question["explanation_source"] = "ministry_textbook"
        question["textbook"] = {
            "book": "nahw",
            "title": BOOK_TITLE,
            "lesson": lesson,
            "printed_page": pages,
            "printed_page_start": first,
            "printed_page_end": last,
            "scan_page_index": scan,
        }
        if question["number"] == 1:
            question["textbook"]["additional_printed_pages"] = "135–136"
        assert last <= 98 or first >= 99, "A reference straddles the term boundary"
        question["curriculum_half"] = 1 if last <= 98 else 2

    specs = [
        (None, "final_exam", "الاختبار النهائي — النحو والصرف", None),
        ("half1", "t1_grammar", "النحو والصرف — النصف الأول", 1),
        ("half2", "t2_grammar", "النحو والصرف — النصف الثاني", 2),
        ("midterm", "midterm", "الاختبار النصفي — النحو والصرف", 1),
    ]
    paths = []
    for suffix, section, label, half in specs:
        out = deepcopy(pack)
        target = out["models"][0]
        out["section"] = target["section"] = section
        out["section_label"] = target["section_label"] = label
        out["title"] = f"النموذج الأول — {label}"
        target["title"] = f"النموذج الأول — {label}"
        if suffix:
            target["id"] = f"{SLUG}-{suffix}"
            target["exam_code"] = f"AR-2026-P28-NAHW-{suffix.upper()}"
        target["questions"] = [q for q in target["questions"] if half is None or q["curriculum_half"] == half]
        for index, q in enumerate(target["questions"], 1):
            # Keep original ministry question numbers and answer-sheet coordinates.
            if suffix:
                q["id"] = f"{q['id']}-{suffix}"
            q["number"] = index
        count = len(target["questions"])
        points = sum(q["points"] for q in target["questions"])
        target["question_count_from_source"] = count
        target["total_points"] = target["auto_graded_points"] = points
        target["review_notes_ar"] = [
            "أسئلة مستخرجة من قسم النحو والصرف للنموذج الوزاري P.28 دون تغيير نصوصها أو مفاتيحها.",
            "النصف الأول حتى الصفحة المطبوعة 98 شاملة، والنصف الثاني من الصفحة 99 إلى نهاية الكتاب؛ التصنيف بحسب موضع القاعدة التي يختبرها السؤال.",
            "الاختبار النصفي يضم أسئلة النصف الأول فقط، والنهائي يضم أسئلة النصفين.",
            "تلي كل تفسير إحالة إلى الكتاب والدرس والصفحات المطبوعة؛ المدى يشير إلى صفحتي المسح المتقابلتين أو الصفحات التي تغطي القاعدة.",
        ]
        name = f"{SLUG}{'-' + suffix if suffix else ''}.json"
        dest = ROOT / "store/packs" / name
        dump(dest, out)
        paths.append(name)
        print(name, count, "questions", points, "points")

    sources_path = ROOT / "store/sources.json"
    sources = json.loads(sources_path.read_text(encoding="utf-8"))
    existing = {e["dest"] for e in sources["entries"]}
    for name in paths:
        dest = f"exams/06/{name}"
        if dest not in existing:
            sources["entries"].append({
                "dest": dest,
                "url": f"https://raw.githubusercontent.com/mhameed716/ShadowBooks/main/store/packs/{name}",
            })
    sources_path.write_text(json.dumps(sources, ensure_ascii=False, indent=2) + "\n", encoding="utf-8")


if __name__ == "__main__":
    prepare()
