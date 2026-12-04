package com.shadowbooks.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class WrittenAnswerCheckerTest {
    private val sampleVerses =
        "إِنَّمَا كَانَ قَوْلَ الْمُؤْمِنِينَ إِذَا دُعُوا إِلَى اللَّهِ وَرَسُولِهِ لِيَحْكُمَ بَيْنَهُمْ أَن يَقُولُوا سَمِعْنَا وَأَطَعْنَا ۚ وَأُولَٰئِكَ هُمُ الْمُفْلِحُونَ"

    @Test
    fun exactMatchIgnoringDiacriticsAndHamzaVariantsIsPerfect() {
        val student =
            "انما كان قول المومنين اذا دعوا الي الله ورسوله ليحكم بينهم ان يقولوا سمعنا واطعنا واولئك هم المفلحون"
        val result = analyzeWrittenAnswer(student, sampleVerses)
        assertTrue(result.isPerfect)
        assertEquals(1, result.segments.size)
        assertEquals(WrittenSegmentKind.Correct, result.segments[0].kind)
    }

    @Test
    fun singleWrongWordAppearsInlineAndPairedOutside() {
        val student =
            "انما كان قول المؤمنين اذا دعوا الى الله ورسوله ليحكم بينهم ان يقولون سمعنا واطعنا واولئك هم المفلحون"
        val result = analyzeWrittenAnswer(student, sampleVerses)
        assertFalse(result.isPerfect)
        assertEquals(1, result.entries.size)
        assertEquals(WrittenCorrectionKind.Wrong, result.entries[0].kind)
        assertEquals("يقولون", result.entries[0].written)
        assertEquals("يَقُولُوا", result.entries[0].expected)
        assertEquals(
            listOf(WrittenSegmentKind.Correct, WrittenSegmentKind.Wrong, WrittenSegmentKind.Correct),
            result.segments.map { it.kind },
        )
        assertEquals("يقولون", result.segments[1].text)
    }

    @Test
    fun omittedHalfVerseStaysGroupedInlineAndOutside() {
        val student = "انما كان قول المؤمنين ان يقولوا سمعنا واطعنا واولئك هم المفلحون"
        val result = analyzeWrittenAnswer(student, sampleVerses)
        assertEquals(1, result.entries.size)
        val entry = result.entries[0]
        assertEquals(WrittenCorrectionKind.Missing, entry.kind)
        assertEquals("", entry.written)
        assertEquals("إِذَا دُعُوا إِلَى اللَّهِ وَرَسُولِهِ لِيَحْكُمَ بَيْنَهُمْ", entry.expected)
        assertEquals(
            listOf(WrittenSegmentKind.Correct, WrittenSegmentKind.Missing, WrittenSegmentKind.Correct),
            result.segments.map { it.kind },
        )
        assertEquals(entry.expected, result.segments[1].text)
    }

    @Test
    fun substitutedPhraseOrVerseStaysPairedTogether() {
        val model = "إِنَّ اللَّهَ خَبِيرٌ بِمَا تَعْمَلُونَ"
        val student = "ان الله غفور رحيم"
        val result = analyzeWrittenAnswer(student, model)
        assertEquals(1, result.entries.size)
        assertEquals(WrittenCorrectionKind.Wrong, result.entries[0].kind)
        assertEquals("غفور رحيم", result.entries[0].written)
        assertEquals("خَبِيرٌ بِمَا تَعْمَلُونَ", result.entries[0].expected)
    }

    @Test
    fun typoBeforeOmittedPassageSeparatesTypoFromMissing() {
        val student = "انما كان قول المؤمنين اذا دعوا الى الله ورسوله ليحكم بينهم ان يقولون"
        val result = analyzeWrittenAnswer(student, sampleVerses)
        assertEquals(2, result.entries.size)
        assertEquals(WrittenCorrectionKind.Wrong, result.entries[0].kind)
        assertEquals("يقولون", result.entries[0].written)
        assertEquals("يَقُولُوا", result.entries[0].expected)
        assertEquals(WrittenCorrectionKind.Missing, result.entries[1].kind)
        assertEquals("سَمِعْنَا وَأَطَعْنَا وَأُولَٰئِكَ هُمُ الْمُفْلِحُونَ", result.entries[1].expected)
    }

    @Test
    fun omittedPassageBeforeTypoSeparatesMissingFromTypo() {
        val student = "انما كان قول المؤمنين يقولون سمعنا واطعنا واولئك هم المفلحون"
        val result = analyzeWrittenAnswer(student, sampleVerses)
        assertEquals(2, result.entries.size)
        assertEquals(WrittenCorrectionKind.Missing, result.entries[0].kind)
        assertEquals("إِذَا دُعُوا إِلَى اللَّهِ وَرَسُولِهِ لِيَحْكُمَ بَيْنَهُمْ أَن", result.entries[0].expected)
        assertEquals(WrittenCorrectionKind.Wrong, result.entries[1].kind)
        assertEquals("يقولون", result.entries[1].written)
        assertEquals("يَقُولُوا", result.entries[1].expected)
    }

    @Test
    fun mergedOrSplitWordsWithSameLettersAreAccepted() {
        val model = "أَن يَقُولُوا سَمِعْنَا وَأَطَعْنَا"
        val student = "انيقولوا سمعنا و أطعنا"
        val result = analyzeWrittenAnswer(student, model)
        assertTrue(result.isPerfect)
    }

    @Test
    fun extraWordMarkedAsExtraInlineAndOutside() {
        val model = "قُلْ أَطِيعُوا اللَّهَ وَأَطِيعُوا الرَّسُولَ"
        val student = "قل يا اطيعوا الله واطيعوا الرسول"
        val result = analyzeWrittenAnswer(student, model)
        assertEquals(1, result.entries.size)
        assertEquals(WrittenCorrectionKind.Extra, result.entries[0].kind)
        assertEquals("يا", result.entries[0].written)
    }

    @Test
    fun blankStudentTextProducesSingleMissingPassage() {
        val model = "سَمِعْنَا وَأَطَعْنَا"
        val result = analyzeWrittenAnswer("", model)
        assertEquals(1, result.entries.size)
        assertEquals(WrittenCorrectionKind.Missing, result.entries[0].kind)
        assertEquals("سَمِعْنَا وَأَطَعْنَا", result.entries[0].expected)
    }
}
