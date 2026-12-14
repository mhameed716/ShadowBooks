package com.shadowbooks.data

/** This rubric validates submission requirements, NOT language quality or a mark. */
data class EssayRequirements(val minLines: Int, val topics: List<String>)

/** The topic and accepted draft are durable; editing either invalidates acceptance. */
data class EssayCheckState(
    val topicIndex: Int? = null,
    val acceptedText: String? = null,
    val acceptedTopicIndex: Int? = null,
)

data class EssayValidationResult(val lineCount: Int, val warnings: List<String>) {
    val canAccept: Boolean get() = warnings.isEmpty()
}

private val arabicWord = Regex("[\u0621-\u063A\u0641-\u064A\u066E-\u06D3]{2,}")
private val arabicMarks = Regex("[\u064B-\u065F\u0670\u06D6-\u06ED\u0640]")

/** Count explicit non-empty Arabic writing lines, independent of screen wrapping. */
fun essayLineCount(text: String): Int = text.replace("\r\n", "\n").replace('\r', '\n')
    .split('\n').count { arabicWord.containsMatchIn(arabicMarks.replace(it, "")) }

fun validateEssayAnswer(text: String, topicIndex: Int?, requirements: EssayRequirements): EssayValidationResult {
    val count = essayLineCount(text)
    val warnings = buildList {
        if (topicIndex == null || topicIndex !in requirements.topics.indices) {
            add("اختر أحد الموضوعين قبل التصحيح.")
        }
        if (text.isBlank()) {
            add("اكتب تعبيرك أولا؛ لا يمكن قبول إجابة فارغة.")
        }
        if (count < requirements.minLines) {
            add("المطلوب ${requirements.minLines} أسطر على الأقل. كتبت $count أسطر تحتوي كلمات عربية؛ لا تحسب الأسطر الفارغة أو الرموز فقط.")
        }
    }
    return EssayValidationResult(count, warnings)
}

fun EssayCheckState.isAccepted(text: String, requirements: EssayRequirements): Boolean =
    acceptedText == text && acceptedTopicIndex == topicIndex &&
        validateEssayAnswer(text, topicIndex, requirements).canAccept

/** Safe compatibility for the two already downloaded Arabic packs only. */
internal fun legacyArabicEssayRequirements(id: String, text: String): EssayRequirements? {
    if (id !in setOf("AR-2026-P28-final-q47", "AR-2026-P63-final-q47")) return null
    val topics = text.lineSequence().map(String::trim)
        .filter { it.startsWith("1.") || it.startsWith("2.") }
        .map { it.substringAfter('.').trim() }.toList()
    return if (topics.size == 2 && topics.all(String::isNotBlank)) EssayRequirements(8, topics) else null
}

/** Free compositions move only after validation; the final question opens delivery confirmation. */
enum class EssayNextStep { Revise, NextQuestion, ConfirmFinish }

fun essayNextStep(result: EssayValidationResult, isLastQuestion: Boolean): EssayNextStep = when {
    !result.canAccept -> EssayNextStep.Revise
    isLastQuestion -> EssayNextStep.ConfirmFinish
    else -> EssayNextStep.NextQuestion
}
