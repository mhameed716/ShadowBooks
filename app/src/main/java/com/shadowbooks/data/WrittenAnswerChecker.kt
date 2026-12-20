package com.shadowbooks.data

/** Visual role of one inline span rendered inside the written-answer box. */
enum class WrittenSegmentKind {
    Correct,
    Wrong,
    Missing,
    Extra,
}

/** One contiguous inline span inside the corrected written-answer box. */
data class WrittenSegment(
    val text: String,
    val kind: WrittenSegmentKind,
)

/** Category of a correction card shown outside/below the written-answer box. */
enum class WrittenCorrectionKind {
    /** Student wrote a wrong word, phrase, or verse instead of [WrittenCorrectionEntry.expected]. */
    Wrong,

    /** Student omitted a word, half-verse, or full verse ([WrittenCorrectionEntry.expected]). */
    Missing,

    /** Student added extra word(s) ([WrittenCorrectionEntry.written]) not in the model answer. */
    Extra,
}

/** One paired correction item pulled out beside/below the written-answer box. */
data class WrittenCorrectionEntry(
    val kind: WrittenCorrectionKind,
    val written: String,
    val expected: String,
)

/** Combined result of checking a student's written response against the model answer. */
data class WrittenCorrectionResult(
    /** Ordered spans to render inline inside the answer box itself. */
    val segments: List<WrittenSegment>,
    /** Paired mismatches and omissions pulled out outside the answer box. */
    val entries: List<WrittenCorrectionEntry>,
) {
    val isPerfect: Boolean get() = entries.isEmpty()
}

private data class WrittenToken(val display: String, val normalized: String)

private const val TYPO_SIMILARITY_THRESHOLD = 0.55

/**
 * Letters only, with hamza, ta-marbuta, alif-maqsura, and ya variants unified;
 * diacritics (harakat), Quran pause marks, and tatweel are ignored.
 */
internal fun normalizeWrittenWord(token: String): String = buildString {
    for (ch in token) {
        if (!ch.isLetter() || ch == '\u0640') continue
        when (ch) {
            'أ', 'إ', 'آ', 'ٱ' -> append('ا')
            'ؤ' -> append('و')
            'ئ', 'ى' -> append('ي')
            'ة' -> append('ه')
            else -> append(ch)
        }
    }
}

private fun writtenTokens(text: String): List<WrittenToken> =
    text.trim().split(Regex("\\s+")).mapNotNull { token ->
        val normalized = normalizeWrittenWord(token)
        if (normalized.isEmpty()) null else WrittenToken(token, normalized)
    }

private fun wordSimilarity(a: String, b: String): Double {
    val maxLen = maxOf(a.length, b.length)
    if (maxLen == 0) return 1.0
    val prev = IntArray(b.length + 1) { it }
    val curr = IntArray(b.length + 1)
    for (i in 1..a.length) {
        curr[0] = i
        for (j in 1..b.length) {
            val cost = if (a[i - 1] == b[j - 1]) 0 else 1
            curr[j] = minOf(prev[j] + 1, curr[j - 1] + 1, prev[j - 1] + cost)
        }
        System.arraycopy(curr, 0, prev, 0, b.length + 1)
    }
    return 1.0 - prev[b.length].toDouble() / maxLen.toDouble()
}

private fun looksLikeSingleWordTypo(studentWord: String, modelWord: String): Boolean {
    val maxLen = maxOf(studentWord.length, modelWord.length)
    return maxLen >= 3 && wordSimilarity(studentWord, modelWord) >= TYPO_SIMILARITY_THRESHOLD
}

/**
 * Word-level alignment that ignores diacritics, pause marks, merged/split word joins,
 * and standard Arabic hamza / ta-marbuta / alif-maqsura variants.
 *
 * Contiguous omitted words (whether one word, half a verse, or entire verses) stay grouped
 * as a single [WrittenSegmentKind.Missing] / [WrittenCorrectionKind.Missing] span, and
 * contiguous substituted phrases or verses stay paired together as a single
 * [WrittenSegmentKind.Wrong] / [WrittenCorrectionKind.Wrong] item. When a student makes a
 * single-word spelling mistake immediately before or after skipping a longer passage, the
 * typo is cleanly separated from the omitted passage.
 */
fun analyzeWrittenAnswer(studentText: String, modelAnswer: String): WrittenCorrectionResult {
    val student = writtenTokens(studentText)
    val model = writtenTokens(modelAnswer)
    val n = student.size
    val m = model.size

    val lcs = Array(n + 1) { IntArray(m + 1) }
    for (i in n - 1 downTo 0) {
        for (j in m - 1 downTo 0) {
            lcs[i][j] = if (student[i].normalized == model[j].normalized) {
                lcs[i + 1][j + 1] + 1
            } else {
                maxOf(lcs[i + 1][j], lcs[i][j + 1])
            }
        }
    }

    val segments = mutableListOf<WrittenSegment>()
    val entries = mutableListOf<WrittenCorrectionEntry>()

    fun addSegment(text: String, kind: WrittenSegmentKind) {
        if (text.isEmpty()) return
        val last = segments.lastOrNull()
        if (last != null && last.kind == WrittenSegmentKind.Correct && kind == WrittenSegmentKind.Correct) {
            segments[segments.lastIndex] = last.copy(text = "${last.text} $text")
        } else {
            segments += WrittenSegment(text, kind)
        }
    }

    fun emitWrong(writtenTokens: List<WrittenToken>, expectedTokens: List<WrittenToken>) {
        val written = writtenTokens.joinToString(" ") { it.display }
        val expected = expectedTokens.joinToString(" ") { it.display }
        addSegment(written, WrittenSegmentKind.Wrong)
        entries += WrittenCorrectionEntry(
            kind = WrittenCorrectionKind.Wrong,
            written = written,
            expected = expected,
        )
    }

    fun emitMissing(missingTokens: List<WrittenToken>) {
        val expected = missingTokens.joinToString(" ") { it.display }
        addSegment(expected, WrittenSegmentKind.Missing)
        entries += WrittenCorrectionEntry(
            kind = WrittenCorrectionKind.Missing,
            written = "",
            expected = expected,
        )
    }

    fun emitExtra(extraTokens: List<WrittenToken>) {
        val written = extraTokens.joinToString(" ") { it.display }
        addSegment(written, WrittenSegmentKind.Extra)
        entries += WrittenCorrectionEntry(
            kind = WrittenCorrectionKind.Extra,
            written = written,
            expected = "",
        )
    }

    val extra = mutableListOf<WrittenToken>()
    val missing = mutableListOf<WrittenToken>()

    fun flush() {
        if (extra.isEmpty() && missing.isEmpty()) return
        // Same letters joined differently (for example a merged or split word) are not errors.
        if (extra.joinToString("") { it.normalized } == missing.joinToString("") { it.normalized }) {
            addSegment(extra.joinToString(" ") { it.display }, WrittenSegmentKind.Correct)
            extra.clear()
            missing.clear()
            return
        }
        when {
            extra.isEmpty() -> emitMissing(missing)
            missing.isEmpty() -> emitExtra(extra)
            else -> {
                var eStart = 0
                var eEnd = extra.size
                var mStart = 0
                var mEnd = missing.size
                val frontPairs = mutableListOf<Pair<WrittenToken, WrittenToken>>()
                val backPairs = mutableListOf<Pair<WrittenToken, WrittenToken>>()

                while (
                    eStart < eEnd &&
                    (mEnd - mStart) > (eEnd - eStart) &&
                    looksLikeSingleWordTypo(extra[eStart].normalized, missing[mStart].normalized)
                ) {
                    frontPairs += extra[eStart] to missing[mStart]
                    eStart++
                    mStart++
                }
                while (
                    eStart < eEnd &&
                    (mEnd - mStart) > (eEnd - eStart) &&
                    looksLikeSingleWordTypo(extra[eEnd - 1].normalized, missing[mEnd - 1].normalized)
                ) {
                    backPairs += extra[eEnd - 1] to missing[mEnd - 1]
                    eEnd--
                    mEnd--
                }

                for ((w, e) in frontPairs) {
                    emitWrong(listOf(w), listOf(e))
                }

                val remExtra = extra.subList(eStart, eEnd)
                val remMissing = missing.subList(mStart, mEnd)
                when {
                    remExtra.isEmpty() && remMissing.isNotEmpty() -> emitMissing(remMissing)
                    remMissing.isEmpty() && remExtra.isNotEmpty() -> emitExtra(remExtra)
                    remExtra.isNotEmpty() && remMissing.isNotEmpty() -> {
                        if (remExtra.joinToString("") { it.normalized } == remMissing.joinToString("") { it.normalized }) {
                            addSegment(remExtra.joinToString(" ") { it.display }, WrittenSegmentKind.Correct)
                        } else if (remMissing.size > remExtra.size * 2 + 2) {
                            // Keep a short wrong span from swallowing a long omitted passage/verse.
                            emitWrong(remExtra, remMissing.subList(0, remExtra.size))
                            emitMissing(remMissing.subList(remExtra.size, remMissing.size))
                        } else {
                            emitWrong(remExtra, remMissing)
                        }
                    }
                }

                for ((w, e) in backPairs.asReversed()) {
                    emitWrong(listOf(w), listOf(e))
                }
            }
        }
        extra.clear()
        missing.clear()
    }

    var i = 0
    var j = 0
    while (i < n || j < m) {
        when {
            i < n && j < m && student[i].normalized == model[j].normalized -> {
                flush()
                addSegment(student[i].display, WrittenSegmentKind.Correct)
                i++
                j++
            }
            i < n && (j >= m || lcs[i + 1][j] >= lcs[i][j + 1]) -> {
                extra += student[i]
                i++
            }
            else -> {
                missing += model[j]
                j++
            }
        }
    }
    flush()

    return WrittenCorrectionResult(segments = segments, entries = entries)
}
