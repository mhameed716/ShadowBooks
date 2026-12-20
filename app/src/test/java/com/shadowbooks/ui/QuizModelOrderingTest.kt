package com.shadowbooks.ui

import com.shadowbooks.data.ExamModel
import com.shadowbooks.store.StoreEntry
import org.junit.Assert.*
import org.junit.Test

class QuizModelOrderingTest {
    private fun model(title: String, id: String) = ExamModel(id, title, emptyList(), 10800, academicYear = "2026")
    private fun pack(title: String, code: String) = StoreEntry("exams/06/arabic-2026-$code-final.json", 100,
        "a".repeat(64), 1, packTitle = "$title — اللغة العربية كاملة (47 سؤالا)", modelTitles = listOf(title))

    @Test fun reproducesAndFixesScreenshotThirdFirstSecondOrder() {
        val models = listOf(model("النموذج الثالث", "p10"), model("النموذج الأول", "p28"), model("النموذج الثاني", "p63"))
        val result = orderedQuizItems(models.withIndex().toList(), emptyList())
        assertEquals(listOf("النموذج الأول", "النموذج الثاني", "النموذج الثالث"), result.map { it.title })
        // Buttons must select ORIGINAL models, not their new visual positions.
        assertEquals(listOf(1, 2, 0), result.map { it.model!!.index })
    }

    @Test fun sourcePaperCodesNeverControlTheOrder() {
        val packs = listOf(pack("النموذج الرابع", "p2"), pack("النموذج الثالث", "p10"),
            pack("النموذج الثاني", "p63"), pack("النموذج الأول", "p28"))
        assertEquals(listOf("النموذج الأول", "النموذج الثاني", "النموذج الثالث", "النموذج الرابع"),
            orderedQuizItems(emptyList(), packs).map { it.title })
        assertNull(quizModelSequence("عنوان بلا رقم", "exams/06/arabic-2026-p2-final.json"))
    }

    @Test fun installedAndNotYetDownloadedModelsShareOneSequence() {
        val installed = listOf(model("النموذج الرابع", "four"), model("النموذج الثاني", "two"))
        val downloads = listOf(pack("النموذج الثالث", "p10"), pack("النموذج الأول", "p28"))
        val result = orderedQuizItems(installed.withIndex().toList(), downloads)
        assertEquals(listOf(1, 2, 3, 4), result.map { quizModelSequence(it.title) })
        assertEquals(listOf(false, true, false, true), result.map { it.model != null })
    }

    @Test fun installingAModelDoesNotMoveItToTheTopOrChangeOtherModels() {
        val one = pack("النموذج الأول", "p28")
        val two = pack("النموذج الثاني", "p63")
        val three = pack("النموذج الثالث", "p10")
        val before = orderedQuizItems(emptyList(), listOf(three, one, two))
        val after = orderedQuizItems(listOf(IndexedValue(8, model("النموذج الثالث", three.dest + ":third"))), listOf(one, two))
        assertEquals(before.map { it.title }, after.map { it.title })
        assertEquals(8, after.last().model!!.index)
    }

    @Test fun updateBelongsToItsExistingModelNotAnExtraNumberedCard() {
        val two = pack("النموذج الثاني", "p63")
        val models = listOf(model("النموذج الثاني", two.dest + ":second"))
        val result = orderedQuizItems(models.withIndex().toList(), listOf(two, pack("النموذج الأول", "p28")))
        assertEquals(2, result.size)
        assertEquals("النموذج الأول", result.first().title)
        assertEquals(two, result.last().pack)
        assertNotNull(result.last().model)
    }

    @Test fun keepsAllModelsOfAnInstalledMultiModelPackAndAttachesUpdateOnce() {
        val shared = pack("حزمة", "multi").copy(modelTitles = listOf("النموذج الأول", "النموذج الثاني"))
        val models = listOf(model("النموذج الثاني", shared.dest + ":two"), model("النموذج الأول", shared.dest + ":one"))
        val result = orderedQuizItems(models.withIndex().toList(), listOf(shared))
        assertEquals(2, result.size)
        assertEquals(listOf(1, 2), result.map { quizModelSequence(it.title) })
        assertEquals(1, result.count { it.pack != null })
    }

    @Test fun ArabicOrdinalsAreNumericNotAlphabeticIncludingCompounds() {
        val pairs = listOf("الأول" to 1, "الثاني" to 2, "الثالث" to 3, "الرابع" to 4,
            "التاسع" to 9, "العاشر" to 10, "الحادي عشر" to 11, "الثاني عشر" to 12,
            "الثالث عشر" to 13, "التاسع عشر" to 19, "العشرون" to 20,
            "الحادي والعشرون" to 21, "الثاني والثلاثون" to 32, "التاسع والتسعون" to 99, "المائة" to 100)
        pairs.forEach { (name, n) -> assertEquals(name, n, quizModelSequence("النموذج $name — النحو والصرف")) }
    }

    @Test fun digitNamesAreNaturalIncludingArabicAndPersianDigits() {
        listOf("النموذج ٢" to 2, "النموذج ۱۲" to 12, "النموذج رقم 02" to 2,
            "model 10" to 10, "النموذج 100" to 100).forEach { (text, n) ->
            assertEquals(text, n, quizModelSequence(text))
        }
        val result = orderedQuizItems(emptyList(), listOf(pack("النموذج 10", "x10"),
            pack("النموذج 2", "x2"), pack("النموذج 1", "x1")))
        assertEquals(listOf(1, 2, 10), result.map { quizModelSequence(it.title) })
    }

    @Test fun diacriticsAndHamzaDoNotBreakArabicSequence() {
        assertEquals(1, quizModelSequence("النَّمُوذَج الأَوَّل"))
        assertEquals(11, quizModelSequence("النموذج الحادي عشر"))
        assertEquals(20, quizModelSequence("النموذج العشرين"))
    }

    @Test fun legacyModelIdIsFallbackButNeverOverridesDisplayTitle() {
        assertEquals(2, quizModelSequence("اختبار", "exams/01/quran-2025-model-02.json"))
        assertEquals(4, quizModelSequence("النموذج الرابع", "exams/01/quran-2025-model-02.json"))
        assertNull(quizModelSequence("اختبار 2026", "exams/06/p28"))
    }

    @Test fun unknownTitlesStayVisibleAfterKnownModelsWithDeterministicOrder() {
        val entries = listOf(pack("عنوان ب", "b"), pack("النموذج الثاني", "p63"), pack("عنوان أ", "a"))
        val result = orderedQuizItems(emptyList(), entries)
        assertEquals(3, result.size)
        assertEquals("النموذج الثاني", result.first().title)
        assertEquals(result, orderedQuizItems(emptyList(), entries.reversed()))
        assertTrue(orderedQuizItems(emptyList(), emptyList()).isEmpty())
    }
}
