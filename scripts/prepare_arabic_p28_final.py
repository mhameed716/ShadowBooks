"""Publish the COMPLETE first Arabic paper, not a grammar-only final.

P.28 was visually checked in the supplied 2026.pdf, PDF pages 3–5;
its electronic answer sheet is PDF page 6. Text overrides below are a
manual transcription of the displayed paper, not the damaged PDF text layer.
Existing reviewed explanations and textbook references are reused, not OCR
snippets. No other paper is generated or registered by this script.
"""
from copy import deepcopy
import json
from pathlib import Path

ROOT = Path(__file__).resolve().parents[1]
PACKS = ROOT / "store/packs"
SLUG = "arabic-2026-p28-final"
# Options 1..4 follow the source's right-to-left numbered cells.
ANSWER_KEY = [
    2, 1, 2, 2, 1, 2, 1, 1, 1, 2, 2, 1, 1, 1, 2, 1,
    4, 3, 4, 3, 2, 4, 3, 3, 1, 3, 2, 2, 2, 4, 3, 2,
    1, 3, 3, 1, 1, 3, 3, 1, 3, 4, 3, 4, 3, 3,
]
TEXT = {
    1: "النعت السببي هو التابع المقصود بالحكم بلا واسطة.",
    2: "الاستثناء المثبت هو ما لم يسبق بأداة نفي أو شبه نفي.",
    3: "قال تعالى: (يَا أُخْتَ هَارُونَ مَا كَانَ أَبُوكِ امْرَأَ سَوْءٍ). المنادى في الآية الكريمة شبيه بالمضاف.",
    4: "يجب حذف المخصوص بالمدح أو الذم مع الفعلين (نعم، وبئس).",
    5: "قال تعالى: (فَخَرَجَ مِنْهَا خَائِفًا يَتَرَقَّبُ). جملة (يَتَرَقَّبُ) في الآية الكريمة في محل نصب.",
    6: '"فلسطين في السجن" ديوان شعري لأحمد شوقي.',
    7: "اتسم الشعر اليمني في العهد العثماني بروح المقاومة والجهاد ضد الاحتلال التركي.",
    8: "يعد الأدب الثوري وثيقة تاريخية، وشهادات حية للثورات العربية.",
    9: '(الثقة بالفرج، وتغير الأحوال) من الأفكار التي تناولها نص "دمع وشوق".',
    10: 'الشعور بـ(البهجة، التفاؤل، النشاط) انفعالات نفسية تمثل العنصر الوجداني في نص "الأمل الجسور".',
    11: 'تقليد القدماء في وحدة الوزن والقافية من سمات المدرسة الكلاسيكية الظاهرة في نص "كفر قاسم".',
    12: "يقصد بـ(اللفظ والمعنى) في دراسة النصوص الأدبية: الشكل والمضمون.",
    13: "تجتمع عناصر التجربة الشعرية كلها في الشعر، لا النثر.",
    14: "الأمن السيبراني يحمي المعلومات والأجهزة من الوصول غير المصرح به.",
    15: "قال تعالى: (إِنَّ فِي ذَلِكَ لَآيَاتٍ لِلْعَالِمِينَ). (إِنَّ) في الآية الكريمة تفيد التبعيض.",
    16: "(... أو حقره لفقره، أو قلة ذات يده). التعبير (قلة ذات يده)، في الحديث الشريف، يدل على الحاجة والفقر.",
    17: "(الالتزام بمنهج القرآن القرآن طريق النجاة). نوع التابع في الجملة السابقة:",
    18: "(الطالب وكتابه). الواو في الجملة السابقة عاطفة وجوبا، ولا تجوز المعية؛ لأن:",
    19: "(وقف الأحرار مع الفلسطينيين التزاما بالحق). في العبارة السابقة مفعول:",
    20: "(هدف كل مجاهد في سبيل الله النصر......... الشهادة). حرف العطف المناسب في الفراغ:",
    21: "كلمة (شهر) مفعول فيه في الجملة:",
    22: "(لا ينهض بالوطن أحد ........... أبناءه). أداة الاستثناء التي تجعل الجملة السابقة صحيحة نحويا بفتح همزة (أبناء):",
    23: "(تاريخ اليمن لا يضاهى حضارة وعراقة). (حضارة) تمييز:",
    24: "إحدى الجمل الآتية تتضمن بدل (تفصيل): (قرأت عن..........):",
    25: "(حفظت (19) جزءا من القرآن الكريم). يكتب العدد لفظا:",
    26: "قال تعالى: (لَا تَأْخُذُهُ سِنَةٌ وَلَا نَوْمٌ). المادة الأصلية للكشف في المعاجم عن معنى (سِنَةٌ):",
    27: "ألغي (ديوان الإنشاء) الذي كان يعمل فيه أشهر الكتاب العرب في العصر:",
    28: "كان للمجامع العلمية والجمعيات الأدبية دورها في:",
    29: "بساطة الألفاظ والتراكيب، والامتزاج بالطبيعة من الخصائص الفنية للمدرسة:",
    30: "من شعراء اليمن الذين مثلوا الشعب، والثورة، والمقاومة في أشعارهم:",
    31: "إني امرؤ لا يرد الخوف بادرتي     ولا يحيف على أخلاقي الغضب\nالعنوان المناسب للبيت السابق:",
    32: "خلع الربيع على غصون البان     حللا فواضلها على الكثبان\nمفرد كلمة (حللا):",
    33: "بشرى النبوة طافت كالشذا سحرا     وأعلنت في الربا ميلاد أنوار\nالصورة الجمالية في (ميلاد أنوار):",
    34: "ركزوا رفاتك في الرمال لواء     يستنهض الوادي صباح مساء\nقائل البيت السابق:",
    35: "(وتوسلوا ألا نهيل على الدم الغالي التراب). يريد الشاعر في السطر السابق:",
    36: "يا قلب لا تقنع بشوك اليأس من بين الزهور\nمن مصادر الموسيقى في البيت السابق:",
    37: "فإن الإباء ووحي السماء     وفيض النبوة من منبع\nالغرض من الأسلوب الخبري في البيت السابق:",
    38: "الإعجاب بمظاهر الطبيعة التي تسحر النفوس، وتبهر العقول كان دافعا لنظم قصيدة:",
    39: "(وينبغي أن يشارك الجميع في نشر الوعي بأهمية الثروة الحيوانية). مرادف كلمة (الوعي) في هذا السياق:",
    40: '(من مزايا "المشروع القرآني العظيم" أنه مشروع حضاري شامل). المقصود بـ(حضاري شامل) أنه يهتم بـ:',
    41: "(يقوم الأعداء باستهداف المجال الصحي من خلال نشر الجوائح، بواسطة الفيروسات المتنوعة...). مقابل (المتنوعة):",
    42: "(الانحراف عن الإسلام نتيجة نشر الدعوات والمذاهب غير الإسلامية) من وسائل الهجمة الصهيونية على الأمة في المجال:",
    43: "الأحداث في القصة تنمو وتتعقد، ثم تنفرج فيما يسمى:",
    44: "يحاول الكاتب إخفاء الآتي في المقالة الموضوعية، ما عدا:",
    45: "(لا تعش لنفسك فقط، و... ؛ فمن لا يرحَم لا يُرحم). الكلمتان الصحيحتان نحويا وإملائيا في الفراغ السابق:",
    46: '(هل تأملت في قوله تعالى ... "وَاخْفِضْ لَهُمَا جَنَاحَ الذُّلِّ مِنَ الرَّحْمَةِ" ... ما أعظم المعنى!، وما أجمل التصوير...). علامات الترقيم في الفراغات السابقة على الترتيب:',
    47: "سؤال التعبير:\nاكتب (خلف ورقة الأسئلة) ما لا يقل عن ثمانية أسطر في أحد الموضوعين الآتيين، مراعيا حسن الخط، وسلامة الكتابة من الأخطاء:\n1. تفاعل الشعب اليمني مع قضايا الأمة دليل على الأصالة والشجاعة.\n2. دور المعلم في بناء الأجيال والأوطان.",
}
# Audited against the visible printed folio AND passage in each original PDF.
# PDF coordinates are audit metadata only; never derive printed pages from them.
SOURCE_AUDIT = json.loads(
    (ROOT / "store/reviews/arabic-2026-p28-final-sources.json").read_text(encoding="utf-8")
)
PRINTED_FOLIOS = {int(n): ref["printed_page"] for n, ref in SOURCE_AUDIT["references"].items()}


def compact_textbook_reference(question):
    """Keep source-file coordinates as metadata, never in the student text."""
    n = question["number"]
    body = question["explanation"].split("\n\nالمصدر:")[0]
    # The app renders this legacy field as a second «المرجع: صفحة ...» line.
    # The single complete citation below makes that duplicate unnecessary.
    question.pop("book_page_for_explanation", None)
    if n in PRINTED_FOLIOS:
        page = PRINTED_FOLIOS[n]
        ref = SOURCE_AUDIT["references"][str(n)]
        book = SOURCE_AUDIT["books"][ref["book"]]
        textbook = question.setdefault("textbook", {})
        textbook.update({
            "book": ref["book"], "title": book["title"],
            "lesson": ref["passage"], "printed_page": str(page),
            "printed_page_start": page, "printed_page_end": page,
            "scan_page_index": ref["pdf_page"] - 1,
        })
        textbook.pop("additional_printed_pages", None)
        question["explanation_source"] = "ministry_textbook"
        question["explanation"] = f"{body}\n\nالمصدر: {textbook['title']}، ص {page}."
    else:
        # No unverified book page and no substitute exam/PDF page is displayed.
        question.pop("textbook", None)
        question["explanation"] = body


ESSAY_GUIDANCE = """سؤال التعبير له أكثر من إجابة مقبولة، وليس له اختيار صحيح واحد. اختر موضوعا واحدا واكتب ثمانية أسطر على الأقل، مع الالتزام بالموضوع وترابط الأفكار وحسن الخط وسلامة اللغة والإملاء. الدرجة المطبوعة للسؤال 4 درجات؛ لا توزعها ورقة الأسئلة تفصيليا.

الموضوع الأول — توضيح استرشادي: عرّف بقضايا الأمة، ثم بيّن مظاهر تفاعل الشعب اليمني معها، واشرح صلة ذلك بالأصالة والشجاعة، وادعم أفكارك بأمثلة مناسبة، واختم بأهمية التضامن وتحمل المسؤولية.

الموضوع الثاني — توضيح استرشادي: بيّن دور المعلم في نشر العلم والقيم، وتنمية التفكير والمهارات، وتربية الأجيال على العمل والإخلاص وخدمة الوطن، ووضح واجب الطالب والمجتمع تجاهه، واختم بأثر التعليم في نهضة الأوطان.

هذا توجيه للكتابة، وليس إجابة وزارية حرفية ولا مفتاح تصحيح آلي."""


def dump(path, data, indent=1):
    path.write_text(json.dumps(data, ensure_ascii=False, indent=indent) + "\n", encoding="utf-8")


def prepare():
    grammar = json.loads((PACKS / "arabic-2026-p28-nahw.json").read_text(encoding="utf-8"))
    reading = json.loads((PACKS / "arabic-2026-p28-qiraa.json").read_text(encoding="utf-8"))
    questions = sorted(
        deepcopy(grammar["models"][0]["questions"] + reading["models"][0]["questions"]),
        key=lambda q: q["source_question_number"],
    )
    assert [q["source_question_number"] for q in questions] == list(range(1, 48))
    for q in questions:
        n = q["source_question_number"]
        q["id"] = f"AR-2026-P28-final-q{n:02d}"
        q["number"] = n
        q["text"] = TEXT[n]
        q["source_pdf_page"] = 3 if n <= 27 else (4 if n <= 46 else 5)
        q["answer_key_pdf_page"] = 6
        if n <= 46:
            assert q["correct_option_number"] == ANSWER_KEY[n - 1], (n, q["correct_option_number"])
            if n == 21:
                q["options"] = [{"number": i, "text": text} for i, text in enumerate([
                    "مر شهر رمضان سريعا.", "يصوم المسلمون شهر رمضان.",
                    "شهر رمضان أفضل الشهور.", "يضاعف الأجر في شهر رمضان.",
                ], 1)]
            q["correct_answer_text"] = q["options"][q["correct_option_number"] - 1]["text"]
        if "textbook" not in q:
            q["explanation_source"] = "ministry_exam_with_editorial_explanation"
        if n == 47:
            q["explanation"] = ESSAY_GUIDANCE
            q["model_answer_text"] = ESSAY_GUIDANCE
            q["answer_status"] = "written_response_no_official_model_answer"
            q["explanation_source"] = "ministry_exam_with_editorial_guidance"
            q.pop("image_mime_type", None)
            q.pop("image_data_base64", None)
        compact_textbook_reference(q)

    model = deepcopy(grammar["models"][0])
    model.update({
        "id": SLUG,
        "title": "النموذج الأول",
        "exam_code": "AR-2026-P28",
        "section": "final_exam",
        "section_label": "الاختبار النهائي",
        "question_count_from_source": 47,
        "total_points": 80,
        "auto_graded_points": 76,
        "source_pdf": "2026.pdf",
        "source_pdf_pages": [3, 4, 5],
        "answer_key_pdf_page": 6,
        "review_notes_ar": [
            "النموذج الأول P.28 كامل: أسئلة 1–16 صح/خطأ، 17–46 اختيار من متعدد، 47 تعبير.",
            "روجع نص الأسئلة والخيارات بصريا من صفحات 3–5 في المصدر، وقورنت مفاتيح الأسئلة الموضوعية بجدول الإجابة في صفحة 6.",
            "حفظ ترتيب المصدر وألفاظه حتى المواضع المطبوعة غير المعتادة مثل «حللا فواضلها»؛ لم تصحح صياغة الورقة من عندنا.",
            "المجموع وفق تعليمات ورقة الأسئلة 80 درجة: 76 موضوعية و4 للتعبير. جدول التصحيح الإلكتروني لا يحتسب التعبير ضمن مجموعه 76.",
            "التفسيرات توضيحات تعليمية وليست منقولة من مفتاح الإجابة؛ ترفق صفحات الكتب المتحقق منها، وإلا يذكر مصدر السؤال دون اختلاق صفحة كتاب.",
            "التعبير منقول بموضوعيه؛ التوجيه استرشادي ولا يمثل إجابة وزارية أو تصحيحا آليا.",
        ],
        "questions": questions,
    })
    pack = {"kind": "shadowbooks_exam_models", "schema_version": 1, "subject_number": 6,
            "title": "النموذج الأول — اللغة العربية كاملة (47 سؤالا)", "year": 2026,
            "section": "final_exam", "section_label": "الاختبار النهائي", "models": [model]}
    dump(PACKS / f"{SLUG}.json", pack)
    source_path = ROOT / "store/sources.json"
    sources = json.loads(source_path.read_text(encoding="utf-8"))
    dest = f"exams/06/{SLUG}.json"
    if not any(e["dest"] == dest for e in sources["entries"]):
        sources["entries"].append({"dest": dest, "url": f"https://raw.githubusercontent.com/mhameed716/ShadowBooks/main/store/packs/{SLUG}.json"})
    dump(source_path, sources, indent=2)
    print(f"Prepared {SLUG}: 47 questions, 46 automatically graded, 80 total points")


if __name__ == "__main__":
    prepare()
