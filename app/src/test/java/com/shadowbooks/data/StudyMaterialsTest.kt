package com.shadowbooks.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class StudyMaterialsTest {
    @Test fun goldenEnglishUnitsAreGroupedAndOrdered() {
        val units = StudyMaterialCatalog.goldenEnglishUnits(listOf(
            "02-الوحدة_الثانية.pdf", "01-الوحدة_الأولى.pdf", "notes.txt",
        ))
        assertEquals(listOf("الوحدة الأولى", "الوحدة الثانية"), units.map { it.title })
        assertEquals("study/summaries/${StudyMaterialCatalog.GOLDEN_ENGLISH_FOLDER}/01-الوحدة_الأولى.pdf", units.first().assetPath)
        assertEquals(StudyMaterialCatalog.GOLDEN_ENGLISH_TITLE, StudyMaterialCatalog.goldenEnglishGroup(units)?.title)
        assertEquals(null, StudyMaterialCatalog.goldenEnglishGroup(emptyList()))
    }

    @Test fun onlyNumberedPdfsForKnownSubjectsAreShown() {
        val files = StudyMaterialCatalog.fromAssetNames(
            StudyMaterialKind.Summary,
            listOf("09-chemistry-review.pdf", "13-english-final.pdf", "14-outside-catalog.pdf", "bad-name.pdf", "02-note.txt"),
        )
        assertEquals(listOf(9, 13), files.map { it.bookNumber })
        assertEquals("chemistry-review", files[0].title)
        assertEquals("study/summaries/09-chemistry-review.pdf", files[0].assetPath)
        assertEquals(StudyMaterialKind.Summary, files[0].kind)
    }

    @Test fun examsUseTheirOwnFolderAndCanBeOpenedAsOrdinaryReaderVolumes() {
        val file = StudyMaterialCatalog.fromAssetNames(StudyMaterialKind.Exam, listOf("01-midyear.pdf")).single()
        assertEquals("study/exams/01-midyear.pdf", file.assetPath)
        assertTrue(file.title.contains("midyear"))
        assertEquals("exam", file.kind.name.lowercase())
    }

    @Test fun islamicGroupIncludesFaithFiqhHadithAndSeerahButKeepsQuranSeparate() {
        val files = StudyMaterialCatalog.fromAssetNames(
            StudyMaterialKind.Exam,
            listOf(
                "00-general-islamic-models.pdf",
                "01-quran.pdf",
                "02-faith.pdf",
                "03-fiqh.pdf",
                "04-hadith.pdf",
                "05-seerah.pdf",
                "06-grammar.pdf",
            ),
        ).groupBy(StudyMaterialFile::bookNumber)

        assertEquals(listOf(0, 2, 3, 4, 5), StudyMaterialCatalog.islamicGroupFiles(files).map { it.bookNumber })
        assertTrue(StudyMaterialCatalog.belongsToIslamicGroup(0))
        assertTrue(StudyMaterialCatalog.isIslamicBook(4))
        assertFalse(StudyMaterialCatalog.belongsToIslamicGroup(1))
        assertFalse(StudyMaterialCatalog.isIslamicBook(1))
        assertFalse(StudyMaterialCatalog.belongsToIslamicGroup(6))

        val summaryFiles = StudyMaterialCatalog.fromAssetNames(
            StudyMaterialKind.Summary,
            listOf(
                "00-general-islamic-summary.pdf",
                "01-quran-summary.pdf",
                "02-faith-summary.pdf",
                "03-fiqh-summary.pdf",
                "04-hadith-summary.pdf",
                "05-seerah-summary.pdf",
            ),
        ).groupBy(StudyMaterialFile::bookNumber)
        val sharedIslamicSummaries = StudyMaterialCatalog.islamicGroupFiles(summaryFiles)
        listOf(2, 3, 4, 5).forEach { bookNumber ->
            assertEquals(
                sharedIslamicSummaries,
                StudyMaterialCatalog.filesForBookOrGroup(bookNumber, summaryFiles),
            )
        }
        assertEquals(summaryFiles[1], StudyMaterialCatalog.filesForBookOrGroup(1, summaryFiles))
    }

    @Test fun guideFilesAreMatchedByExactNameWithoutNumericPrefix() {
        val exams = StudyMaterialCatalog.fromAssetNames(
            StudyMaterialKind.Exam,
            listOf(
                StudyMaterialCatalog.MINISTRY_MODELS_GUIDE_FILE,
                StudyMaterialCatalog.MODEL_VS_QUESTION_BANK_FILE,
                "14-ministry-models-guide.pdf",
            ),
        )
        assertEquals(
            listOf(
                StudyMaterialCatalog.MINISTRY_MODELS_GUIDE_NUMBER,
                StudyMaterialCatalog.MODEL_VS_QUESTION_BANK_NUMBER,
            ),
            exams.map { it.bookNumber },
        )
        assertEquals("كيف تستفيد من النماذج الوزارية", exams.first().title)
        assertEquals("الفرق بين النموذج وبنك الأسئلة", exams.last().title)
        assertTrue(StudyMaterialCatalog.isGuideBook(StudyMaterialCatalog.MINISTRY_MODELS_GUIDE_NUMBER))
        assertTrue(
            StudyMaterialCatalog.fromAssetNames(
                StudyMaterialKind.Summary,
                listOf(StudyMaterialCatalog.MINISTRY_MODELS_GUIDE_FILE),
            ).isEmpty(),
        )
    }

    @Test fun arabicGroupIncludesGrammarReadingLiteratureTextsAndCriticism() {
        val files = StudyMaterialCatalog.fromAssetNames(
            StudyMaterialKind.Exam,
            listOf(
                "01-quran.pdf",
                "06-grammar.pdf",
                "07-reading.pdf",
                "08-literature.pdf",
                "09-chemistry.pdf",
            ),
        ).groupBy(StudyMaterialFile::bookNumber)

        assertEquals(listOf(6, 7, 8), StudyMaterialCatalog.arabicGroupFiles(files).map { it.bookNumber })
        assertTrue(StudyMaterialCatalog.isArabicBook(6))
        assertTrue(StudyMaterialCatalog.isArabicBook(7))
        assertTrue(StudyMaterialCatalog.isArabicBook(8))
        assertFalse(StudyMaterialCatalog.isArabicBook(1))
        assertFalse(StudyMaterialCatalog.isArabicBook(9))

        val sharedArabicFiles = StudyMaterialCatalog.arabicGroupFiles(files)
        listOf(6, 7, 8).forEach { bookNumber ->
            assertEquals(
                sharedArabicFiles,
                StudyMaterialCatalog.filesForBookOrGroup(bookNumber, files),
            )
        }
    }

    @Test fun automaticQuizSharesIslamicAndArabicGroupsWhileKeepingOthersSeparate() {
        val islamicBranches = listOf(2, 3, 4, 5)
        val arabicBranches = listOf(6, 7, 8)
        val standaloneSubjects = listOf(1, 9, 10, 11, 12, 13)

        islamicBranches.forEach { branch ->
            assertEquals(
                StudyMaterialCatalog.ISLAMIC_EXAM_CANONICAL_NUMBER,
                StudyMaterialCatalog.automaticQuizGroupNumber(branch),
            )
            assertEquals("التربية الإسلامية", StudyMaterialCatalog.automaticQuizGroupTitle(branch))
            islamicBranches.forEach { packSubject ->
                assertTrue(StudyMaterialCatalog.matchesAutomaticQuizSubject(branch, packSubject))
            }
            (arabicBranches + standaloneSubjects + listOf(StudyMaterialCatalog.GENERAL_ISLAMIC_NUMBER)).forEach { other ->
                assertFalse(StudyMaterialCatalog.matchesAutomaticQuizSubject(branch, other))
            }
            assertFalse(StudyMaterialCatalog.matchesAutomaticQuizSubject(branch, null))
        }

        arabicBranches.forEach { branch ->
            assertEquals(
                StudyMaterialCatalog.ARABIC_EXAM_CANONICAL_NUMBER,
                StudyMaterialCatalog.automaticQuizGroupNumber(branch),
            )
            assertEquals("اللغة العربية", StudyMaterialCatalog.automaticQuizGroupTitle(branch))
            arabicBranches.forEach { packSubject ->
                assertTrue(StudyMaterialCatalog.matchesAutomaticQuizSubject(branch, packSubject))
            }
            (islamicBranches + standaloneSubjects + listOf(StudyMaterialCatalog.GENERAL_ISLAMIC_NUMBER)).forEach { other ->
                assertFalse(StudyMaterialCatalog.matchesAutomaticQuizSubject(branch, other))
            }
            assertFalse(StudyMaterialCatalog.matchesAutomaticQuizSubject(branch, null))
        }

        standaloneSubjects.forEach { subject ->
            assertEquals(subject, StudyMaterialCatalog.automaticQuizGroupNumber(subject))
            assertEquals(
                BookCatalog.books.first { it.number == subject }.title,
                StudyMaterialCatalog.automaticQuizGroupTitle(subject),
            )
            assertTrue(StudyMaterialCatalog.matchesAutomaticQuizSubject(subject, subject))
            (BookCatalog.books.map(Book::number) - subject).forEach { other ->
                assertFalse(StudyMaterialCatalog.matchesAutomaticQuizSubject(subject, other))
            }
            assertFalse(StudyMaterialCatalog.matchesAutomaticQuizSubject(subject, null))
        }
    }
}
