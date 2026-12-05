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
        assertFalse(StoreContent.isSupportedDest("audio/alarms/../evil.mp3"))
        assertFalse(StoreContent.isSupportedDest("audio/alarms/script.exe"))
        assertFalse(StoreContent.isSupportedDest("audio/alarms/temp.mp3.replacing"))
    }

    @Test
    fun catalogAcceptsStoreAlarmSoundsAndRejectsWrongTypeOrOversizedAudio() {
        val sound = JSONObject()
            .put("dest", "audio/alarms/dawn_motivation.mp3")
            .put("size", 512_000)
            .put("sha256", "e".repeat(64))
            .put("rev", 2)
            .put("asset", "f-dawn.mp3")
            .put("contentType", "alarm_sound")
            .put("soundTitle", "همّة الفجر")
        val fallbackTitle = JSONObject()
            .put("dest", "audio/alarms/calm-chime.ogg")
            .put("size", 10_000)
            .put("sha256", "f".repeat(64))
        val wrongType = JSONObject()
            .put("dest", "audio/alarms/bad_type.mp3")
            .put("size", 10_000)
            .put("sha256", "2".repeat(64))
            .put("contentType", "exam_models")
        val oversized = JSONObject()
            .put("dest", "audio/alarms/too_big.mp3")
            .put("size", StoreContent.MAX_ALARM_SOUND_BYTES + 1L)
            .put("sha256", "1".repeat(64))
            .put("contentType", "alarm_sound")
            .put("soundTitle", "ضخم")
        val catalog = JSONObject().put(
            "entries",
            JSONArray().put(sound).put(fallbackTitle).put(wrongType).put(oversized),
        )

        val entries = StoreContent.parseCatalog(catalog.toString())
        assertEquals(2, entries.size)
        val parsed = entries.single { it.dest.endsWith("dawn_motivation.mp3") }
        assertTrue(parsed.isAlarmSound)
        assertFalse(parsed.isBook)
        assertFalse(parsed.isStudy)
        assertFalse(parsed.isExamModel)
        assertEquals("همّة الفجر", parsed.soundTitle)
        val fallback = entries.single { it.dest.endsWith("calm-chime.ogg") }
        assertTrue(fallback.isAlarmSound)
        assertEquals("calm chime", fallback.soundTitle)
        assertTrue(StoreContent.isAlarmSoundDest("audio/alarms/clip.m4a"))
        assertTrue(StoreContent.isAlarmSoundDest("audio/alarms/clip.ogg"))
        assertTrue(StoreContent.isAlarmSoundDest("audio/alarms/clip.wav"))
        assertEquals("dawn motivation", StoreContent.defaultAlarmSoundTitle("audio/alarms/dawn_motivation.mp3"))
    }
}
