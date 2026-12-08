package com.shadowbooks.store

import com.shadowbooks.data.QuizSections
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


    @Test
    fun catalogAcceptsOneNarrationFileForAWholeBook() {
        val dest = "audio/narration/quran-and-its-sciences-narration.mp3"
        val narration = JSONObject()
            .put("dest", dest)
            .put("size", 33_626_452)
            .put("sha256", "9".repeat(64))
            .put("rev", 1)
            .put("asset", "f-narration.mp3")
            .put("contentType", "quran_audio")
            .put("audioTitle", "القرآن الكريم وعلومه — الكتاب كاملًا")
            .put("audioBook", "books/quran-and-its-sciences.pdf")
            .put("audioDurationMs", 8_406_460)
        val oversized = JSONObject()
            .put("dest", "audio/narration/too-big-narration.mp3")
            .put("size", StoreContent.MAX_NARRATION_BYTES + 1L)
            .put("sha256", "8".repeat(64))
        val wrongType = JSONObject()
            .put("dest", "audio/narration/wrong-type.mp3")
            .put("size", 4096)
            .put("sha256", "7".repeat(64))
            .put("contentType", "alarm_sound")
        val catalog = JSONObject().put(
            "entries",
            JSONArray().put(narration).put(oversized).put(wrongType),
        )

        val entries = StoreContent.parseCatalog(catalog.toString())

        assertEquals(1, entries.size)
        val parsed = entries.single()
        assertEquals(dest, parsed.dest)
        assertTrue(parsed.isBookNarration)
        assertFalse(parsed.isAlarmSound)
        assertFalse(parsed.isBook)
        assertFalse(parsed.isStudy)
        assertEquals("books/quran-and-its-sciences.pdf", parsed.audioBook)
        assertEquals(8_406_460L, parsed.audioDurationMs)
        assertEquals("القرآن الكريم وعلومه — الكتاب كاملًا", parsed.audioTitle)
        assertEquals(
            "audio/narration/quran-and-its-sciences-narration.mp3",
            StoreContent.narrationDestFor(
                com.shadowbooks.data.BookCatalog.books.first { it.number == 1 },
            ),
        )
    }

    @Test
    fun narrationDestinationsAreStrictlySeparatedFromAlarmSoundsAndPdfs() {
        assertTrue(StoreContent.isSupportedDest("audio/narration/book-narration.mp3"))
        assertFalse(StoreContent.isBookNarrationDest("audio/alarms/bell.mp3"))
        assertFalse(StoreContent.isAlarmSoundDest("audio/narration/book-narration.mp3"))
        assertFalse(StoreContent.isBookNarrationDest("audio/narration/../evil.mp3"))
        assertFalse(StoreContent.isBookNarrationDest("audio/narration/nested/a.mp3"))
        assertFalse(StoreContent.isBookNarrationDest("audio/narration/clip.ogg"))
        assertFalse(StoreContent.isSupportedDest("audio/narration/clip.ogg"))
        assertFalse(StoreContent.isBookNarrationDest("books/quran-and-its-sciences.pdf"))
    }

    @Test
    fun quizSectionsSupportTwoTermDefaultsFreeTextLabelsAndCatalogOverrides() {
        val defaults = QuizSections.defaultTabs
        assertEquals(
            listOf(
                "الكل",
                "الوحدة الأولى",
                "الوحدة الثانية",
                "الوحدة الثالثة",
                "اختبار نصف العام",
                "الوحدة الأولى",
                "الوحدة الثانية",
                "الوحدة الثالثة",
                "الوحدة الرابعة",
                "اختبار آخر العام",
            ),
            defaults.map { it.label },
        )
        // Term 1 and Term 2 unit labels share display text but keep distinct IDs.
        assertEquals(defaults.size, defaults.map { it.id }.distinct().size)

        // Untagged ministerial packs default to final_exam.
        assertEquals(
            QuizSections.FINAL_EXAM_ID,
            QuizSections.resolveItemSectionId(null, null, defaults),
        )
        assertEquals("t1_u1", QuizSections.resolveItemSectionId("t1_u1", null, defaults))
        assertEquals("t2_u1", QuizSections.resolveItemSectionId("t2_u1", null, defaults))
        assertEquals(
            QuizSections.MIDTERM_ID,
            QuizSections.resolveItemSectionId("اختبار نصف العام", null, defaults),
        )

        // Arbitrary free-text custom labels from packs are inserted automatically before final_exam.
        val expanded = QuizSections.resolveTabs(
            configuredTabs = null,
            itemSections = listOf("الوحدة العاشرة" to null, "t2_u5" to "مراجعة شاملة"),
        )
        assertTrue(expanded.any { it.label == "الوحدة العاشرة" })
        assertTrue(expanded.any { it.id == "t2_u5" && it.label == "مراجعة شاملة" })
        assertEquals(QuizSections.FINAL_EXAM_ID, expanded.last().id)

        val catalogJson = JSONObject()
            .put(
                "entries",
                JSONArray().put(
                    JSONObject()
                        .put("dest", "exams/09/chem-u1.json")
                        .put("size", 2048)
                        .put("sha256", "a".repeat(64))
                        .put("contentType", "exam_models")
                        .put("subjectNumber", 9)
                        .put("packTitle", "كيمياء الوحدة الأولى")
                        .put("modelTitles", JSONArray().put("نموذج 1"))
                        .put("section", "t1_u1")
                        .put("sectionLabel", "الوحدة الأولى"),
                ),
            )
            .put(
                "quizSections",
                JSONObject().put(
                    "09",
                    JSONArray()
                        .put("الكيمياء العضوية")
                        .put(JSONObject().put("id", "midterm").put("label", "اختبار نصف العام").put("milestone", true))
                        .put("الكيمياء العضوية"),
                ),
            )
            .toString()

        val parsedEntry = StoreContent.parseCatalog(catalogJson).single()
        assertEquals("t1_u1", parsedEntry.section)
        assertEquals("الوحدة الأولى", parsedEntry.sectionLabel)

        val parsedSections = StoreContent.parseQuizSections(catalogJson)["9"]!!
        assertEquals(listOf("الكل", "الكيمياء العضوية", "اختبار نصف العام", "الكيمياء العضوية"), parsedSections.map { it.label })
        assertEquals(parsedSections.size, parsedSections.map { it.id }.distinct().size)
        assertTrue(parsedSections[2].isExamMilestone)
    }
}
