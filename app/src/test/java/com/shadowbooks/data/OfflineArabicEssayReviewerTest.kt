package com.shadowbooks.data

import org.junit.Assert.*
import org.junit.Test

class OfflineArabicEssayReviewerTest {
    @Test fun suggestsOnlyKnownWholeWordSpellingsWithoutRewritingTheResponse() {
        val text = "هاذا نص وهاذه كلمة؛ لاكن هاذاك ليست في القائمة"
        val result = reviewArabicEssayOffline(text)
        assertEquals(listOf("هاذا", "لاكن"), result.hints.filter { it.kind == EssayHintKind.Spelling }.map { it.written })
        assertEquals(listOf("هذا", "لكن"), result.hints.filter { it.kind == EssayHintKind.Spelling }.map { it.suggestion })
        assertEquals("هاذا نص وهاذه كلمة؛ لاكن هاذاك ليست في القائمة", text)
    }

    @Test fun diacriticsDoNotBreakMatchingAndOffsetsPointToOriginalText() {
        val text = "🙂 هَاذَا واجب لاكنه مهم؛ لاكِن هذا صحيح"
        val result = reviewArabicEssayOffline(text)
        assertTrue(result.hints.any { it.written == "هَاذَا" && it.suggestion == "هذا" })
        assertFalse(result.hints.any { it.written == "لاكنه" })
        result.hints.forEach { assertEquals(it.written, text.substring(it.start, it.end)) }
    }

    @Test fun reviewsFixedCommonPhraseButNotTheWordForConstructionAlone() {
        val result = reviewArabicEssayOffline("نبدأ إنشاء الله ثم نعمل في إنشاء مدرسة")
        assertEquals(1, result.hints.count { it.kind == EssayHintKind.Spelling })
        assertEquals("إن شاء الله", result.hints.single { it.kind == EssayHintKind.Spelling }.suggestion)
        assertTrue(reviewArabicEssayOffline("إن شاء الله نبني مدرسة").hints.isEmpty())
    }

    @Test fun flagsSpacesBeforeAndMissingSpacesAfterArabicPunctuation() {
        val text = "نص ،ثم كلام؛وبعده نص ؟"
        val result = reviewArabicEssayOffline(text)
        assertEquals(4, result.hints.count { it.kind == EssayHintKind.Spacing })
        assertTrue(result.hints.any { it.written == " ،" && it.suggestion == "،" })
        assertTrue(result.hints.any { it.written == "؛" && it.suggestion == "؛ " })
    }

    @Test fun leavesDecimalsUrlsAndWellSpacedPunctuationAlone() {
        val text = "العدد 1.25 والرابط https://example.test/path، ثم نختم."
        assertFalse(reviewArabicEssayOffline(text).hints.any { it.kind == EssayHintKind.Spacing })
    }

    @Test fun adjacentRepetitionIsOnlyAnOptionalHintNotADeletion() {
        val result = reviewArabicEssayOffline("هذا هذا مثال للتوكيد")
        val hint = result.hints.single { it.kind == EssayHintKind.Repetition }
        assertEquals("هذا هذا", hint.written)
        assertNull(hint.suggestion)
        assertTrue(hint.message.contains("مقصودا"))
    }

    @Test fun detectsRepeatedContentLineAndKeepsOffsetsWithWindowsNewlines() {
        val text = "بر الوالدين واجب عظيم\r\nبر الوالدين واجب عظيم"
        val hint = reviewArabicEssayOffline(text).hints.first { it.message.contains("السطر") }
        assertEquals(text.lastIndexOf("بر الوالدين"), hint.start)
        assertEquals("بر الوالدين واجب عظيم", text.substring(hint.start, hint.end))
    }

    @Test fun unknownWordsAndNamesAreNotTreatedAsSpellingErrors() {
        val result = reviewArabicEssayOffline("عبدالرحمن والبرمجة والخوارزميات وأسماء المدن")
        assertFalse(result.hints.any { it.kind == EssayHintKind.Spelling })
        assertEquals(5, result.wordCount)
    }

    @Test fun emptyOrCleanResultsDoNotClaimLanguageOrIdeasAreCorrect() {
        val result = reviewArabicEssayOffline("")
        assertTrue(result.hints.isEmpty())
        assertEquals(0, result.wordCount)
        assertTrue(result.notice.contains("محدودة"))
        assertTrue(result.notice.contains("لا تفحص النحو"))
        assertTrue(result.notice.contains("لا تمنح درجة"))
    }

    @Test fun reportIsBoundedSortedAndDeterministic() {
        val text = (1..100).joinToString(" ") { "هاذا" }
        val result = reviewArabicEssayOffline(text)
        assertEquals(30, result.hints.size)
        assertTrue(result.hintsLimited)
        assertEquals(result.hints.map { it.start }.sorted(), result.hints.map { it.start })
        assertEquals(result, reviewArabicEssayOffline(text))
    }

    @Test fun longInputIsNotModifiedAndAnalysisIsExplicitlyPartial() {
        val text = "هذا نص طويل ".repeat(3000)
        val result = reviewArabicEssayOffline(text)
        assertTrue(text.length > 20000)
        assertTrue(result.truncated)
        assertTrue(result.hints.all { it.start >= 0 && it.end <= 20000 })
        assertEquals("هذا نص طويل ".repeat(3000), text)
    }

    @Test fun languageHintsNeverChangeTheFormalSubmissionRequirements() {
        val text = (1..8).joinToString("\n") { "هاذا سطر يحتوي اقتراحا إملائيا" }
        val requirements = EssayRequirements(8, listOf("الموضوع الأول", "الموضوع الثاني"))
        assertTrue(reviewArabicEssayOffline(text).hints.isNotEmpty())
        assertTrue(validateEssayAnswer(text, 0, requirements).canAccept)
        assertFalse(validateEssayAnswer(text, null, requirements).canAccept)
        assertFalse(validateEssayAnswer(text.substringBeforeLast('\n'), 0, requirements).canAccept)
    }
}
