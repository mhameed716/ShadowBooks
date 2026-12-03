package com.shadowbooks.data

import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class QuizPersistenceTest {
    @Test
    fun progressRoundTripsModelQuestionTimerAndAnswers() {
        val expected = QuizProgressState(
            bookNumber = 1,
            modelId = "quran-model-2026",
            stage = "Questions",
            questionIndex = 4,
            secondsRemaining = 517,
            elapsedSeconds = 83,
            attemptCount = 2,
            questionScopeIndices = listOf(0, 2, 4),
            instantFeedback = false,
            answers = listOf(1, null, 0, null, 2),
            writtenResponses = listOf("", "إجابة", "", "", "نصٌّ مُشكَّل"),
            attemptId = "attempt-42",
        )

        val encoded = QuizProgressCodec.encode(expected).toString()
        val decoded = QuizProgressCodec.decode(JSONObject(encoded))

        assertEquals(expected, decoded)
    }

    @Test
    fun progressDecoderUsesSafeDefaultsForMissingOptionalFields() {
        val decoded = QuizProgressCodec.decode(
            JSONObject()
                .put("bookNumber", 3)
                .put("modelId", "model-a")
                .put("stage", "Models"),
        )

        assertEquals(3, decoded.bookNumber)
        assertEquals("model-a", decoded.modelId)
        assertEquals(0, decoded.questionIndex)
        assertEquals(0, decoded.elapsedSeconds)
        assertEquals(emptyList<Int>(), decoded.questionScopeIndices)
        assertEquals(true, decoded.instantFeedback)
        assertNull(decoded.answers.firstOrNull())
    }
}
