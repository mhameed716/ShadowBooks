package com.shadowbooks.data

import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test

class EssayAnswerCheckerTest {
    private val requirements = EssayRequirements(8, listOf("الموضوع الأول", "الموضوع الثاني"))
    private val eightLines = (1..8).joinToString("\n") { "هذه جملة عربية في السطر رقم $it." }

    @Test fun emptyAnswerCannotBeAccepted() {
        val result = validateEssayAnswer("\n \n", null, requirements)
        assertFalse(result.canAccept)
        assertEquals(0, result.lineCount)
        assertEquals(3, result.warnings.size)
    }

    @Test fun sevenLinesShowWarningAndStayOnQuestion() {
        val result = validateEssayAnswer(eightLines.substringBeforeLast('\n'), 0, requirements)
        assertEquals(7, result.lineCount)
        assertFalse(result.canAccept)
        assertEquals(EssayNextStep.Revise, essayNextStep(result, false))
        assertEquals(EssayNextStep.Revise, essayNextStep(result, true))
    }

    @Test fun explicitEightLinesAndEitherTopicAreAccepted() {
        for (topic in 0..1) {
            val result = validateEssayAnswer(eightLines, topic, requirements)
            assertEquals(8, result.lineCount)
            assertTrue(result.canAccept)
            assertEquals(EssayNextStep.NextQuestion, essayNextStep(result, false))
            assertEquals(EssayNextStep.ConfirmFinish, essayNextStep(result, true))
        }
    }

    @Test fun mustChooseOneValidTopic() {
        listOf(null, -1, 2, 999).forEach { topic ->
            assertFalse(validateEssayAnswer(eightLines, topic, requirements).canAccept)
        }
    }

    @Test fun blankOrSymbolOnlyLinesDoNotSatisfyEightLines() {
        assertEquals(1, essayLineCount("هذه جملة\n\n   \n123\n...\n!!!"))
        assertFalse(validateEssayAnswer("هذه جملة\n\n\n\n\n\n\n\n", 0, requirements).canAccept)
        assertEquals(0, essayLineCount("English text only\n1234\n!!!"))
    }

    @Test fun handlesWindowsMacLineBreaksAndArabicDiacritics() {
        assertEquals(8, essayLineCount(eightLines.replace("\n", "\r\n")))
        assertEquals(8, essayLineCount(eightLines.replace("\n", "\r")))
        assertEquals(2, essayLineCount("بِرُّ الوالدين\nخُلُقٌ كريم"))
    }

    @Test fun screenWrappingIsNotAnExtraLine() {
        assertEquals(1, essayLineCount((1..100).joinToString(" ") { "كلمات عربية" }))
        assertTrue(validateEssayAnswer(eightLines + "\nسطر إضافي", 1, requirements).canAccept)
    }

    @Test fun typingAloneNeverCountsAsChecked() {
        assertFalse(EssayCheckState(topicIndex = 0).isAccepted(eightLines, requirements))
        val accepted = EssayCheckState(topicIndex = 0, acceptedText = eightLines, acceptedTopicIndex = 0)
        assertTrue(accepted.isAccepted(eightLines, requirements))
        assertFalse(accepted.isAccepted(eightLines + " تعديل", requirements))
        assertFalse(accepted.copy(topicIndex = 1).isAccepted(eightLines, requirements))
        assertFalse(accepted.copy(acceptedText = "قصير").isAccepted("قصير", requirements))
    }

    @Test fun stateSurvivesDraftCodecRoundTripWithoutImplicitAcceptance() {
        val progress = QuizProgressState(6, "arabic-2026-p63-final", "Questions", 46, 600, 30,
            1, emptyList(), true, emptyList(), listOf(eightLines), "attempt-essay",
            mapOf("essay" to EssayCheckState(1, eightLines, 1)))
        val decoded = QuizProgressCodec.decode(JSONObject(QuizProgressCodec.encode(progress).toString()))
        assertEquals(progress, decoded)
        assertTrue(decoded.essayChecks.getValue("essay").isAccepted(eightLines, requirements))
        assertTrue(decodeEssayChecks(null).isEmpty())
        assertEquals(progress.essayChecks, decodeEssayChecks(JSONObject(encodeEssayChecks(progress.essayChecks).toString())))
    }

    @Test fun compatibilityIsOnlyForTheTwoArabicFinalEssaysNotQuranOrOtherQuestions() {
        val text = "اكتب ثمانية أسطر\n1. الموضوع الأول\n2. الموضوع الثاني"
        assertEquals(requirements, legacyArabicEssayRequirements("AR-2026-P63-final-q47", text))
        assertEquals(requirements, legacyArabicEssayRequirements("AR-2026-P28-final-q47", text))
        assertNull(legacyArabicEssayRequirements("quran-q47", text))
        assertNull(legacyArabicEssayRequirements("AR-2026-P63-final-q46", text))
        assertNull(legacyArabicEssayRequirements("AR-2026-P63-final-q47", "لا مواضيع هنا"))
    }
}
