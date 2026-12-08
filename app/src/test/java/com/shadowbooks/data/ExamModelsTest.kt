package com.shadowbooks.data

import java.io.File
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ExamModelsTest {
    @Test
    fun loadsTheApprovedQuranModelAndLeavesWrittenAnswerUnkeyed() {
        val models = ExamModelRepository.parseApprovedModels(quranAssetText())

        assertEquals(1, models.size)
        val model = models.single()
        assertEquals("model-01", model.id)
        assertEquals("النموذج الأول", model.title)
        assertEquals("2026", model.academicYear)
        assertEquals((1..47).toList(), model.questions.map(ExamQuestion::number))
        assertEquals(46, model.questions.count { it.correctOptionIndex != null })

        val question21 = model.questions[20]
        assertEquals("افْتَرَاهُ", question21.options[3])
        assertEquals(2, question21.correctOptionIndex)

        val question45 = model.questions[44]
        assertEquals("لَمْ", question45.options[2])

        val writtenQuestion = model.questions[46]
        assertEquals(ExamQuestionType.WrittenResponse, writtenQuestion.type)
        assertEquals(4, writtenQuestion.points)
        assertNull(writtenQuestion.correctOptionIndex)
        assertTrue(writtenQuestion.options.isEmpty())
        assertEquals(
            76,
            model.questions.filter { it.correctOptionIndex != null }.sumOf { it.points ?: 1 },
        )
    }

    @Test
    fun parsesAnApprovedStorePackWithoutChangingTheBundledModel() {
        val pack = makeStorePackFromApprovedQuranModel()

        val parsed = ExamModelRepository.parseDownloadedModelPack(
            pack,
            expectedSubjectNumber = 1,
        )

        assertEquals(1, parsed.subjectNumber)
        assertEquals("حزمة اختبار تجريبية", parsed.title)
        assertEquals(1, parsed.models.size)
        val model = parsed.models.single()
        assertEquals("النموذج الأول", model.title)
        assertEquals(47, model.questions.size)
        assertEquals(46, model.questions.count { it.correctOptionIndex != null })
        assertNull(model.questions[46].correctOptionIndex)
    }

    @Test
    fun parsesTheReviewedSecondQuranModelStorePackAndItsAnswerKey() {
        val pack = ExamModelRepository.parseDownloadedModelPack(
            quranModel02PackText(),
            expectedSubjectNumber = 1,
        )

        assertEquals("النموذج الثاني", pack.title)
        val model = pack.models.single()
        assertEquals("model-02", model.id)
        assertEquals("النموذج الثاني", model.title)
        assertEquals((1..47).toList(), model.questions.map(ExamQuestion::number))
        assertEquals(
            // Q19 was corrected to «إِلَيْكُمْ» (النور 34) in the reviewed pack,
            // so this key follows the content, not the older transcription.
            listOf(1, 2, 1, 1, 1, 2, 2, 1, 1, 1, 1, 2, 2, 1, 1, 2,
                1, 2, 1, 3, 2, 4, 3, 1, 2, 4, 4, 1, 3, 3, 1, 3,
                4, 1, 1, 2, 3, 3, 4, 1, 3, 2, 2, 4, 1, 4),
            model.questions.take(46).map { checkNotNull(it.correctOptionIndex) + 1 },
        )
        assertEquals(ExamQuestionType.WrittenResponse, model.questions[46].type)
        assertEquals(4, model.questions[46].points)
        assertNull(model.questions[46].correctOptionIndex)
        assertTrue(model.questions[46].options.isEmpty())
    }

    @Test
    fun parsesChemistry2025Model01WithTheOfficialKeyAndInlineDiagram() {
        val pack = ExamModelRepository.parseDownloadedModelPack(
            chemistryModel01PackText(),
            expectedSubjectNumber = 9,
        )

        assertEquals(9, pack.subjectNumber)
        // The pack's declared title now names the model itself, since every
        // chemistry model ships as its own store file.
        assertEquals("نماذج الاختبار الآلي للكيمياء 2025 — النموذج 01", pack.title)
        val model = pack.models.single()
        assertEquals("model-01", model.id)
        assertEquals("النموذج الأول", model.title)
        assertEquals("2025", model.academicYear)
        assertEquals((1..50).toList(), model.questions.map(ExamQuestion::number))
        assertEquals(20, model.questions.count { it.type == ExamQuestionType.TrueFalse })
        assertEquals(30, model.questions.count { it.type == ExamQuestionType.MultipleChoice })
        assertEquals(
            listOf(1, 1, 2, 1, 1, 2, 1, 1, 2, 1, 2, 1, 2, 1, 2, 1, 1, 1, 1, 2,
                1, 4, 2, 4, 3, 2, 2, 4, 2, 1, 2, 2, 3, 3, 2, 4, 2, 4, 4, 3,
                3, 4, 1, 3, 2, 1, 3, 4, 3, 2),
            model.questions.map { checkNotNull(it.correctOptionIndex) + 1 },
        )
        assertEquals(80, model.questions.sumOf { it.points ?: 0 })

        val question44 = model.questions[43]
        // The reviewed key is ⁵⁶₂₆Fe; the explanation still names the stable
        // carbon isotope it must not be confused with.
        assertEquals("¹³₆C", question44.options[3])
        assertEquals(3, checkNotNull(question44.correctOptionIndex) + 1)
        assertEquals("⁵⁶₂₆Fe", question44.correctAnswerText)
        assertTrue(checkNotNull(question44.explanation).contains("مستقر طبيعيًا أيضًا"))
        val question48 = model.questions[47]
        assertEquals(question48.options[1], question48.options[2])

        val question50 = model.questions[49]
        assertEquals(2, checkNotNull(question50.correctOptionIndex) + 1)
        assertEquals("image/png", question50.imageMimeType)
        val png = java.util.Base64.getDecoder().decode(checkNotNull(question50.imageDataBase64))
        assertTrue(png.take(8).toByteArray().contentEquals(byteArrayOf(
            0x89.toByte(), 0x50, 0x4e, 0x47, 0x0d, 0x0a, 0x1a, 0x0a,
        )))
    }

    @Test
    fun parsesChemistry2025Model02WithTheOfficialKeyAndCompleteDiagram() {
        val pack = ExamModelRepository.parseDownloadedModelPack(
            chemistryModel02PackText(),
            expectedSubjectNumber = 9,
        )

        assertEquals(9, pack.subjectNumber)
        assertEquals("نماذج الاختبار الآلي للكيمياء 2025 — النموذج 02", pack.title)
        val model = pack.models.single()
        assertEquals("model-02", model.id)
        assertEquals("النموذج الثاني", model.title)
        assertEquals("2025", model.academicYear)
        assertEquals((1..50).toList(), model.questions.map(ExamQuestion::number))
        assertEquals(20, model.questions.count { it.type == ExamQuestionType.TrueFalse })
        assertEquals(30, model.questions.count { it.type == ExamQuestionType.MultipleChoice })
        assertEquals(
            listOf(1, 2, 1, 1, 1, 1, 2, 1, 1, 2, 2, 1, 1, 2, 1, 1, 2, 1, 1, 2,
                2, 1, 4, 3, 2, 2, 3, 2, 4, 3, 2, 3, 3, 3, 3, 3, 2, 2, 4, 3,
                1, 4, 1, 2, 2, 3, 4, 2, 2, 2),
            model.questions.map { checkNotNull(it.correctOptionIndex) + 1 },
        )
        assertEquals(80, model.questions.sumOf { it.points ?: 0 })

        val question50 = model.questions[49]
        assertEquals("نقل الإلكترونات", question50.options[1])
        assertEquals(2, checkNotNull(question50.correctOptionIndex) + 1)
        assertEquals("image/jpeg", question50.imageMimeType)
        val jpeg = java.util.Base64.getDecoder().decode(checkNotNull(question50.imageDataBase64))
        assertTrue(jpeg.size > 5_000)
        assertTrue(jpeg.take(3).toByteArray().contentEquals(byteArrayOf(0xff.toByte(), 0xd8.toByte(), 0xff.toByte())))
    }

    @Test
    fun rejectsMalformedInlineQuestionImages() {
        val root = JSONObject(chemistryModel01PackText())
        root.getJSONArray("models").getJSONObject(0)
            .getJSONArray("questions").getJSONObject(49)
            .put("image_data_base64", "not-base64")
        assertTrue(
            runCatching {
                ExamModelRepository.parseDownloadedModelPack(
                    root.toString(),
                    expectedSubjectNumber = 9,
                )
            }.isFailure,
        )
    }

    @Test(expected = IllegalArgumentException::class)
    fun rejectsAStorePackWhoseSubjectDoesNotMatchItsDestination() {
        ExamModelRepository.parseDownloadedModelPack(
            makeStorePackFromApprovedQuranModel(),
            expectedSubjectNumber = 9,
        )
    }

    @Test(expected = IllegalArgumentException::class)
    fun rejectsAnUnapprovedOrUnmarkedStoreModelPack() {
        val root = JSONObject(makeStorePackFromApprovedQuranModel())
        root.getJSONArray("models").getJSONObject(0)
            .put("app_delivery_status", "bundled_asset")
        ExamModelRepository.parseDownloadedModelPack(root.toString(), expectedSubjectNumber = 1)
    }

    @Test
    fun rejectsNonIntegerSchemaVersionsAndDuplicateQuestionNumbers() {
        val fractionalVersion = JSONObject(makeStorePackFromApprovedQuranModel())
            .put("schema_version", 1.5)
        assertTrue(
            runCatching {
                ExamModelRepository.parseDownloadedModelPack(
                    fractionalVersion.toString(),
                    expectedSubjectNumber = 1,
                )
            }.isFailure,
        )

        val duplicateNumber = JSONObject(makeStorePackFromApprovedQuranModel())
        val questions = duplicateNumber.getJSONArray("models").getJSONObject(0)
            .getJSONArray("questions")
        questions.getJSONObject(1).put("number", questions.getJSONObject(0).getInt("number"))
        assertTrue(
            runCatching {
                ExamModelRepository.parseDownloadedModelPack(
                    duplicateNumber.toString(),
                    expectedSubjectNumber = 1,
                )
            }.isFailure,
        )

        val writtenAnswerKey = JSONObject(makeStorePackFromApprovedQuranModel())
        writtenAnswerKey.getJSONArray("models").getJSONObject(0)
            .getJSONArray("questions").getJSONObject(46)
            .put("correct_answer_text", "test-only forbidden answer")
        assertTrue(
            runCatching {
                ExamModelRepository.parseDownloadedModelPack(
                    writtenAnswerKey.toString(),
                    expectedSubjectNumber = 1,
                )
            }.isFailure,
        )
    }

    private fun chemistryModel01PackText(): String {
        val pack = listOf(
            File("store/packs/chemistry-2025-model-01.json"),
            File("../store/packs/chemistry-2025-model-01.json"),
        ).firstOrNull { it.isFile }
        assertTrue("The chemistry 2025 model-01 store pack should be available to tests", pack != null)
        return checkNotNull(pack).readText(Charsets.UTF_8)
    }

    private fun chemistryModel02PackText(): String {
        val pack = listOf(
            File("store/packs/chemistry-2025-model-02.json"),
            File("../store/packs/chemistry-2025-model-02.json"),
        ).firstOrNull { it.isFile }
        assertTrue("The chemistry 2025 model-02 store pack should be available to tests", pack != null)
        return checkNotNull(pack).readText(Charsets.UTF_8)
    }

    private fun quranModel02PackText(): String {
        val pack = listOf(
            File("store/packs/quran-2026-model-02.json"),
            File("../store/packs/quran-2026-model-02.json"),
        ).firstOrNull { it.isFile }
        assertTrue("The Quran model-02 store pack should be available to tests", pack != null)
        return checkNotNull(pack).readText(Charsets.UTF_8)
    }

    private fun quranAssetText(): String {
        val asset = listOf(
            File("src/shared/assets/exams/quran_2026_models.json"),
            File("app/src/shared/assets/exams/quran_2026_models.json"),
        ).firstOrNull { it.isFile }
        assertTrue("The Quran model asset should be available to tests", asset != null)
        return checkNotNull(asset).readText(Charsets.UTF_8)
    }

    /** A test-only transport wrapper around the real reviewed model; no new questions are authored. */
    private fun makeStorePackFromApprovedQuranModel(): String {
        val quran = JSONObject(quranAssetText())
        val approvedModel = quran.getJSONArray("models").getJSONObject(0)
            .put("app_delivery_status", "store_asset")
        return JSONObject()
            .put("kind", ExamModelRepository.DOWNLOAD_PACK_KIND)
            .put("schema_version", ExamModelRepository.DOWNLOAD_PACK_SCHEMA_VERSION)
            .put("subject_number", 1)
            .put("title", "حزمة اختبار تجريبية")
            .put("models", JSONArray().put(approvedModel))
            .toString()
    }
}
