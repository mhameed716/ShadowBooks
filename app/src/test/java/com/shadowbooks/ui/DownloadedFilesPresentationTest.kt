package com.shadowbooks.ui

import com.shadowbooks.store.StoreEntry
import org.junit.Assert.*
import org.junit.Test

class DownloadedFilesPresentationTest {
    private fun entry(dest: String, size: Long) = StoreEntry(dest, size, "a".repeat(64), 1)
    private val book = entry("books/arabic.pdf", 300)
    private val summary = entry("books/study/summaries/06-arabic.pdf", 200)
    private val exam = entry("books/study/exams/06-2026.pdf", 600)
    private val quiz = entry("exams/06/arabic-2026-p63-final.json", 100)
    private val sound = entry("audio/alarms/bell.mp3", 500)
    private val entries = listOf(book, summary, exam, quiz, sound)
    private val titles = mapOf(book.dest to "أدب", summary.dest to "ملخص العربية", exam.dest to "اختبارات الوزارة",
        quiz.dest to "النموذج الثاني", sound.dest to "منبه")
    private val updates = setOf(book.dest, quiz.dest)

    private fun visible(filter: DownloadedFileFilter = DownloadedFileFilter.All,
                        sort: DownloadedFileSort = DownloadedFileSort.Name, query: String = "") =
        visibleDownloadedFiles(entries, titles, updates, query, filter, sort)

    @Test fun categoriesKeepPdfExamsSeparateFromAutomaticQuizzesAndSounds() {
        assertEquals(setOf(book), visible(DownloadedFileFilter.Books).toSet())
        assertEquals(listOf(summary), visible(DownloadedFileFilter.Summaries))
        assertEquals(listOf(exam), visible(DownloadedFileFilter.Exams))
        assertEquals(listOf(quiz), visible(DownloadedFileFilter.Quizzes))
        assertEquals(listOf(sound), visible(DownloadedFileFilter.Sounds))
        assertEquals(setOf(book, quiz), visible(DownloadedFileFilter.Updates).toSet())
        assertEquals(entries.toSet(), visible().toSet())
    }

    @Test fun searchUsesDisplayTitleAndFileNameAndIgnoresHarakatAlefVariantsAndCase() {
        assertEquals(listOf(book), visible(query = "  اَدَب  "))
        assertEquals(listOf(quiz), visible(query = "P63-FINAL"))
        assertEquals(listOf(sound), visible(query = "BELL.MP3"))
        assertTrue(visible(query = "لا يوجد").isEmpty())
    }

    @Test fun searchAndCategoryAreAppliedTogether() {
        assertEquals(listOf(book), visible(DownloadedFileFilter.Updates, query = "ادب"))
        assertTrue(visible(DownloadedFileFilter.Sounds, query = "ادب").isEmpty())
    }

    @Test fun sortsByActualBytesInBothDirections() {
        assertEquals(listOf(exam, sound, book, summary, quiz), visible(sort = DownloadedFileSort.Largest))
        assertEquals(listOf(quiz, summary, book, sound, exam), visible(sort = DownloadedFileSort.Smallest))
    }

    @Test fun sameSizeUsesStableNameAndDestinationTieBreaks() {
        val a = entry("books/a.pdf", 100)
        val z = entry("books/z.pdf", 100)
        val result = visibleDownloadedFiles(listOf(z, a), mapOf(a.dest to "ملف", z.dest to "ملف"), emptySet(),
            "", DownloadedFileFilter.All, DownloadedFileSort.Largest)
        assertEquals(listOf(a, z), result)
    }

    @Test fun presentationNeverMutatesOrDropsInstalledExportEntries() {
        val before = entries.toList()
        visible(DownloadedFileFilter.Updates, DownloadedFileSort.Smallest, "ادب")
        assertEquals(before, entries)
        assertTrue(visibleDownloadedFiles(emptyList(), emptyMap(), emptySet(), "", DownloadedFileFilter.All,
            DownloadedFileSort.Name).isEmpty())
    }

    @Test fun progressValuesCannotBreakIndicator() {
        assertEquals(0f, normalizedTransferProgress(-1f), 0f)
        assertEquals(1f, normalizedTransferProgress(1.7f), 0f)
        assertEquals(0.5f, normalizedTransferProgress(0.5f), 0f)
        assertEquals(0f, normalizedTransferProgress(Float.NaN), 0f)
        assertEquals(0f, normalizedTransferProgress(Float.POSITIVE_INFINITY), 0f)
    }
}
