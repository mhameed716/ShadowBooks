package com.shadowbooks.store

import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class StoreContentTest {
    @Test
    fun catalogKeepsExistingPdfEntriesAndAcceptsTypedAutomaticExamPacks() {
        val pdf = JSONObject()
            .put("dest", "books/study/exams/01-اختبار.pdf")
            .put("size", 2048)
            .put("sha256", "a".repeat(64))
            .put("rev", 3)
            .put("asset", "f-existing.pdf")
        val modelPack = JSONObject()
            .put("dest", "exams/09/chemistry-2026-models.json")
            .put("size", 4096)
            .put("sha256", "b".repeat(64))
            .put("rev", 1)
            .put("asset", "f-model-pack.json")
            .put("contentType", "exam_models")
            .put("subjectNumber", 9)
            .put("packTitle", "نماذج الكيمياء")
            .put("modelTitles", JSONArray().put("النموذج الأول").put("النموذج الثاني"))
        val catalog = JSONObject().put("entries", JSONArray().put(pdf).put(modelPack))

        val entries = StoreContent.parseCatalog(catalog.toString())

        assertEquals(2, entries.size)
        val existingPdf = entries.single { it.dest.startsWith("books/") }
        assertTrue(existingPdf.isStudy)
        assertFalse(existingPdf.isExamModel)
        assertEquals("f-existing.pdf", existingPdf.asset)

        val downloadedPack = entries.single(StoreEntry::isExamModel)
        assertEquals(9, downloadedPack.examSubjectNumber)
        assertEquals("نماذج الكيمياء", downloadedPack.packTitle)
        assertEquals(listOf("النموذج الأول", "النموذج الثاني"), downloadedPack.modelTitles)
    }

    @Test
    fun catalogRejectsUnscopedJsonAndUnsafeDestinations() {
        val untypedJson = JSONObject()
            .put("dest", "exams/09/models.json")
            .put("size", 100)
            .put("sha256", "c".repeat(64))
            .put("subjectNumber", 9)
            .put("packTitle", "نماذج")
            .put("modelTitles", JSONArray().put("النموذج"))
        val traversal = JSONObject()
            .put("dest", "exams/09/../models.json")
            .put("size", 100)
            .put("sha256", "d".repeat(64))
            .put("contentType", "exam_models")
            .put("subjectNumber", 9)
            .put("packTitle", "نماذج")
            .put("modelTitles", JSONArray().put("النموذج"))
        val entries = StoreContent.parseCatalog(
            JSONObject().put("entries", JSONArray().put(untypedJson).put(traversal)).toString(),
        )

        assertTrue(entries.isEmpty())
        assertFalse(StoreContent.isSupportedDest("exams/99/models.json"))
        assertFalse(StoreContent.isSupportedDest("books/../private.pdf"))
    }
}
