package com.shadowbooks.ui

import com.shadowbooks.data.ExamModel
import com.shadowbooks.store.StoreEntry
import java.util.Locale

private fun normalizeQuizOrderText(value: String): String = value
    .replace(Regex("[\u064B-\u065F\u0670\u0640]"), "")
    .replace('أ', 'ا').replace('إ', 'ا').replace('آ', 'ا').replace('ى', 'ي')
    .map { char -> char.digitToIntOrNull()?.digitToChar() ?: char }.joinToString("")
    .lowercase(Locale.ROOT).trim()

/** Parse the DISPLAY sequence. P.10/P.2 are source codes, never sequence numbers. */
internal fun quizModelSequence(title: String, source: String = ""): Int? {
    val text = normalizeQuizOrderText(title)
    val prefix = Regex("(?:النموذج|نموذج|model)\\s*(?:رقم\\s*)?[-_: ]*([0-9]+)")
        .find(text)?.groupValues?.get(1)?.toIntOrNull()
    if (prefix != null && prefix > 0) return prefix
    val after = Regex("(?:النموذج|نموذج)\\s+").find(text)?.let { text.substring(it.range.last + 1) }
    if (after != null) {
        ordinalNames.firstOrNull { (name, _) -> after == name ||
            (after.startsWith(name) && after.getOrNull(name.length)?.isLetterOrDigit() == false) }
            ?.let { return it.second }
    }
    // Explicit legacy model-02 identifiers only. Never use P.2 or a year/subject in a path.
    return Regex("(?:^|[/_:.-])model[-_ ]*([0-9]+)(?=$|[^0-9])")
        .find(normalizeQuizOrderText(source))?.groupValues?.get(1)?.toIntOrNull()?.takeIf { it > 0 }
}

private val ordinalNames: List<Pair<String, Int>> = buildList {
    val units = listOf("الاول", "الثاني", "الثالث", "الرابع", "الخامس", "السادس", "السابع", "الثامن", "التاسع")
    units.forEachIndexed { index, word -> add(word to index + 1) }
    add("العاشر" to 10)
    add("الحادي عشر" to 11); add("الثاني عشر" to 12)
    (3..9).forEach { add("${units[it - 1]} عشر" to 10 + it) }
    val tens = listOf(20 to "العشر", 30 to "الثلاث", 40 to "الاربع", 50 to "الخمس",
        60 to "الست", 70 to "السبع", 80 to "الثمان", 90 to "التسع")
    tens.forEach { (n, stem) ->
        listOf("${stem}ون", "${stem}ين").forEach { ten ->
            add(ten to n)
            (1..9).forEach { u ->
                val word = if (u == 1) "الحادي" else units[u - 1]
                add("$word و$ten" to n + u)
            }
        }
    }
    add("المائة" to 100); add("المئة" to 100)
}.sortedByDescending { it.first.length }

internal data class QuizOrderedItem(
    val model: IndexedValue<ExamModel>? = null,
    /** Standalone download, or an update attached to the SAME installed model row. */
    val pack: StoreEntry? = null,
) {
    val title: String get() = model?.value?.title ?: pack?.modelTitles?.singleOrNull() ?: pack?.packTitle.orEmpty()
    val source: String get() = model?.value?.id ?: pack?.dest.orEmpty()
}

/** One numeric sequence, independent of installation order/status; original selection indices survive. */
internal fun orderedQuizItems(models: List<IndexedValue<ExamModel>>, packs: List<StoreEntry>): List<QuizOrderedItem> {
    val attached = mutableSetOf<String>()
    val items = models.map { model ->
        val update = packs.firstOrNull { model.value.id.startsWith(it.dest + ":") && it.dest !in attached }
        if (update != null) attached += update.dest
        QuizOrderedItem(model, update)
    } + packs.filterNot { it.dest in attached }.map { QuizOrderedItem(pack = it) }
    return items.sortedWith(compareBy<QuizOrderedItem> { quizModelSequence(it.title, it.source) ?: Int.MAX_VALUE }
        .thenBy { normalizeQuizOrderText(it.title) }.thenBy { it.source })
}
