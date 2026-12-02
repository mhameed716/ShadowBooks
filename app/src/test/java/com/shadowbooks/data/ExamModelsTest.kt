package com.shadowbooks.data

import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ExamModelsTest {
    @Test
    fun loadsTheApprovedQuranModelAndLeavesWrittenAnswerUnkeyed() {
        val asset = listOf(
            File("src/shared/assets/exams/quran_2026_models.json"),
            File("app/src/shared/assets/exams/quran_2026_models.json"),
        ).firstOrNull { it.isFile }
        assertTrue("The Quran model asset should be available to tests", asset != null)

        val models = ExamModelRepository.parseApprovedModels(checkNotNull(asset).readText(Charsets.UTF_8))

        assertEquals(1, models.size)
        val model = models.single()
        assertEquals("model-01", model.id)
        assertEquals("النموذج الأول", model.title)
        assertEquals((1..47).toList(), model.questions.map(ExamQuestion::number))
        assertEquals(46, model.questions.count { it.correctOptionIndex != null })

        val question21 = model.questions[20]
        assertEquals("افْتَرَاهُ", question21.options[3])
        assertEquals(2, question21.correctOptionIndex)

        val question45 = model.questions[44]
        assertEquals("لَمْ", question45.options[2])

        val writtenQuestion = model.questions[46]
        assertEquals(ExamQuestionType.WrittenResponse, writtenQuestion.type)
        assertNull(writtenQuestion.correctOptionIndex)
        assertTrue(writtenQuestion.options.isEmpty())
    }
}
