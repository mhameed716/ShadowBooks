package com.shadowbooks.data

import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test

class EssayPackTest {
    private fun pack(): JSONObject = JSONObject().put("kind", "shadowbooks_exam_models")
        .put("schema_version", 1).put("subject_number", 6).put("title", "التعبير")
        .put("models", JSONArray().put(JSONObject()
            .put("id", "arabic-final").put("title", "اختبار التعبير")
            .put("review_status", "approved_for_app").put("app_delivery_status", "store_asset")
            .put("questions", JSONArray().put(JSONObject()
                .put("id", "AR-2026-P63-final-q47").put("number", 47)
                .put("type", "written_response")
                .put("text", "اكتب ثمانية أسطر\n1. بر الوالدين\n2. دور المعلم")
                .put("options", JSONArray()).put("points", 4)
                .put("review_status", "approved_for_app")))))

    private fun question(root: JSONObject) = root.getJSONArray("models").getJSONObject(0)
        .getJSONArray("questions").getJSONObject(0)

    private fun parse(root: JSONObject) = ExamModelRepository.parseDownloadedModelPack(root.toString(), 6)
        .models.single().questions.single()

    @Test fun parsesFormalRubricWithoutAnAnswerOrAutomaticGrade() {
        val root = pack()
        question(root).put("essay_requirements", JSONObject().put("min_lines", 8)
            .put("topics", JSONArray(listOf("بر الوالدين", "دور المعلم")))
            .put("review_mode", "formal_requirements_only"))
        val essay = parse(root)
        assertEquals(EssayRequirements(8, listOf("بر الوالدين", "دور المعلم")), essay.essayRequirements)
        assertNull(essay.modelAnswerText)
        assertNull(essay.correctOptionIndex)
        assertEquals(4, essay.points)
    }

    @Test fun oldDownloadedGuidanceIsNotUsedAsAReferenceAnswer() {
        val root = pack()
        question(root).put("model_answer_text", "توجيه قديم وليس إجابة الطالب")
            .put("explanation", "توجيه استرشادي قديم")
        val essay = parse(root)
        assertEquals(8, essay.essayRequirements?.minLines)
        assertNull(essay.modelAnswerText)
        assertNull(essay.explanation)
    }

    @Test fun unrelatedWrittenQuestionsStillUseTheirExactReferenceChecker() {
        val root = pack()
        question(root).put("id", "quran-written").put("model_answer_text", "إجابة نصية محفوظة")
        val written = parse(root)
        assertNull(written.essayRequirements)
        assertEquals("إجابة نصية محفوظة", written.modelAnswerText)
    }

    @Test fun completedModelSnapshotsKeepRubricAndOtherWrittenAnswerTypes() {
        val essay = parse(pack())
        val model = ExamModel("test", "اختبار", listOf(essay), 600)
        val restored = QuizAttemptHistoryStore.decodeModel(QuizAttemptHistoryStore.encodeModel(model))
        assertEquals(model, restored)
    }

    @Test(expected = IllegalArgumentException::class)
    fun rejectsInvalidRubricBeforeItCanBypassValidation() {
        val root = pack()
        question(root).put("essay_requirements", JSONObject().put("min_lines", 0)
            .put("topics", JSONArray(listOf("أول", "ثان"))).put("review_mode", "formal_requirements_only"))
        parse(root)
    }
}
