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
            listOf(1, 2, 1, 1, 1, 2, 2, 1, 1, 1, 1, 2, 2, 1, 1, 2,
                1, 2, 3, 3, 2, 4, 3, 1, 2, 4, 4, 1, 3, 3, 1, 3,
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
        assertEquals("نماذج الاختبار الآلي للكيمياء 2025", pack.title)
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
        assertEquals("¹³₆C", question44.options[3])
        assertEquals(3, checkNotNull(question44.correctOptionIndex) + 1)
        assertTrue(checkNotNull(question44.explanation).contains("نواة مستقرة أيضًا"))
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

    @Test
    fun parsesSectionAndNumericYearFromPublishedPackFields() {
        // Published packs (e.g. chemistry units) declare their section inside
        // the pack with snake_case keys and a numeric root "year".
        val root = JSONObject(makeStorePackFromApprovedQuranModel())
            .put("year", 2025)
            .put("section", "t1_u1")
            .put("section_label", "الوحدة الأولى")
        val model = root.getJSONArray("models").getJSONObject(0)
        model.remove("academic_year")
        model.put("section", "t1_u1")
        model.put("section_label", "الوحدة الأولى")

        val parsed = ExamModelRepository.parseDownloadedModelPack(
            root.toString(),
            expectedSubjectNumber = 1,
        )

        val parsedModel = parsed.models.single()
        assertEquals("t1_u1", parsedModel.sectionId)
        assertEquals("الوحدة الأولى", parsedModel.sectionLabel)
        assertEquals("2025", parsedModel.academicYear)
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
