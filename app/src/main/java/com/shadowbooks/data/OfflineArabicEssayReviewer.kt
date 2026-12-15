package com.shadowbooks.data

/** Conservative, deterministic hints only. No network, language model, marks or auto-rewrites. */
enum class EssayHintKind { Spelling, Spacing, Repetition }

data class EssayLanguageHint(
    val kind: EssayHintKind,
    /** UTF-16 offsets in the ORIGINAL response, suitable for displaying the exact occurrence. */
    val start: Int,
    val end: Int,
    val written: String,
    val suggestion: String?,
    val message: String,
)

data class OfflineEssayReview(
    val hints: List<EssayLanguageHint>,
    val wordCount: Int,
    val truncated: Boolean,
    val hintsLimited: Boolean,
) {
    // Never expose an isCorrect or numerical grade: absence of a hint proves neither.
    val notice: String get() = "مراجعة محلية محدودة: الاقتراحات قد لا تناسب السياق. لا تفحص النحو كاملا أو صحة الأفكار وارتباطها بالموضوع، ولا تمنح درجة للتعبير."
}

private const val MAX_REVIEW_CHARS = 20_000
private const val MAX_ESSAY_HINTS = 30
private val essayArabicToken = Regex("[\u0621-\u063A\u0641-\u064A][\u0621-\u063A\u0641-\u064A\u064B-\u065F\u0670\u0640]*")
private val essayDiacritics = Regex("[\u064B-\u065F\u0670\u0640]")
private fun essayPlainWord(word: String) = essayDiacritics.replace(word, "")

// Intentionally small and auditable. Do not "correct" unknown words, names,
// dialect, inflection or hamza variants merely because they are not in a lexicon.
private val commonEssaySpellings = mapOf(
    "هاذا" to "هذا",
    "هاذه" to "هذه",
    "هاؤلاء" to "هؤلاء",
    "هاؤلأ" to "هؤلاء",
    "ذالك" to "ذلك",
    "لاكن" to "لكن",
    "اولائك" to "أولئك",
    "أولائك" to "أولئك",
    "مسؤلية" to "مسؤولية",
    "مسؤليات" to "مسؤوليات",
)

/** Runs ONLY on an explicit review (not every keystroke). Returned offsets never change text. */
fun reviewArabicEssayOffline(studentText: String): OfflineEssayReview {
    val text = studentText.take(MAX_REVIEW_CHARS)
    val tokens = essayArabicToken.findAll(text).toList()
    val findings = mutableListOf<EssayLanguageHint>()
    var hintsLimited = false
    fun add(kind: EssayHintKind, start: Int, end: Int, suggestion: String?, message: String) {
        if (findings.size >= MAX_ESSAY_HINTS) {
            hintsLimited = true
            return
        }
        findings += EssayLanguageHint(kind, start, end, text.substring(start, end), suggestion, message)
    }
    tokens.forEach { token ->
        commonEssaySpellings[essayPlainWord(token.value)]?.let { suggestion ->
            add(EssayHintKind.Spelling, token.range.first, token.range.last + 1, suggestion,
                "صيغة إملائية شائعة تحتاج مراجعة؛ تحقق من الاقتراح في سياق جملتك.")
        }
    }
    tokens.zipWithNext().forEach { (first, second) ->
        val gap = text.substring(first.range.last + 1, second.range.first)
        if (gap.isNotEmpty() && gap.all(Char::isWhitespace)) {
            val a = essayPlainWord(first.value)
            val b = essayPlainWord(second.value)
            if (a in setOf("انشاء", "إنشاء") && b == "الله") {
                add(EssayHintKind.Spelling, first.range.first, second.range.last + 1, "إن شاء الله",
                    "إذا قصدت تعليق الأمر بالمشيئة فالصيغة «إن شاء الله» بثلاث كلمات. لا تغير النص إن كنت تنقله حرفيا.")
            } else if (a.length >= 2 && a == b) {
                add(EssayHintKind.Repetition, first.range.first, second.range.last + 1, null,
                    "تكررت كلمة متجاورة؛ راجع إن كان التكرار مقصودا للتوكيد. لا يحذف تلقائيا.")
            }
        }
    }
    // Arabic punctuation only: never split decimal numbers, URLs, or abbreviations.
    Regex("[ \\t]+[،؛:؟!]").findAll(text).forEach { match ->
        add(EssayHintKind.Spacing, match.range.first, match.range.last + 1,
            match.value.trimStart(), "توضع علامة الترقيم عادة ملاصقة للكلمة السابقة، دون مسافة قبلها.")
    }
    Regex("[،؛؟!](?=[\u0621-\u063A\u0641-\u064A])").findAll(text).forEach { match ->
        add(EssayHintKind.Spacing, match.range.first, match.range.last + 1,
            match.value + " ", "أضف مسافة بعد علامة الترقيم قبل الكلمة التالية.")
    }
    val lines = Regex("[^\\r\\n]+").findAll(text).toList()
    lines.zipWithNext().forEach { (first, second) ->
        val a = essayArabicToken.findAll(first.value).map { essayPlainWord(it.value) }.toList()
        val b = essayArabicToken.findAll(second.value).map { essayPlainWord(it.value) }.toList()
        if (a.size >= 3 && a == b) {
            add(EssayHintKind.Repetition, second.range.first, second.range.last + 1, null,
                "هذا السطر يكرر السابق؛ راجع إن كان يخدم الفكرة أم يمكنك إضافة فكرة جديدة.")
        }
    }
    return OfflineEssayReview(
        hints = findings.sortedWith(compareBy(EssayLanguageHint::start, EssayLanguageHint::end)),
        wordCount = tokens.size,
        truncated = studentText.length > MAX_REVIEW_CHARS,
        hintsLimited = hintsLimited,
    )
}
