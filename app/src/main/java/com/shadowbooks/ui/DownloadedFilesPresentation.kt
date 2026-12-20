package com.shadowbooks.ui

import com.shadowbooks.store.StoreEntry

internal enum class DownloadedFileFilter(val label: String) {
    All("الكل"), Books("الكتب"), Summaries("الملخصات"), Exams("الاختبارات"),
    Quizzes("الاختبار الآلي"), Sounds("الأصوات"), Updates("التحديثات"),
}

internal enum class DownloadedFileSort(val label: String) {
    Name("الاسم"), Largest("الأكبر حجمًا"), Smallest("الأصغر حجمًا"),
}

private val searchMarks = Regex("[\u064B-\u065F\u0670\u0640]")
internal fun normalizeDownloadedSearch(value: String): String = searchMarks.replace(value, "")
    .replace('أ', 'ا').replace('إ', 'ا').replace('آ', 'ا').replace('ى', 'ي')
    .trim().lowercase(java.util.Locale.ROOT)

/** Presentation only: filtering never changes the installed list or the export payload. */
internal fun visibleDownloadedFiles(
    entries: List<StoreEntry>,
    titles: Map<String, String>,
    updates: Set<String>,
    query: String,
    filter: DownloadedFileFilter,
    sort: DownloadedFileSort,
): List<StoreEntry> {
    val search = normalizeDownloadedSearch(query)
    val filtered = entries.filter { entry ->
        val matchesFilter = when (filter) {
            DownloadedFileFilter.All -> true
            DownloadedFileFilter.Books -> entry.isBook
            DownloadedFileFilter.Summaries -> entry.dest.startsWith("books/study/summaries/")
            DownloadedFileFilter.Exams -> entry.dest.startsWith("books/study/exams/")
            DownloadedFileFilter.Quizzes -> entry.isExamModel
            DownloadedFileFilter.Sounds -> entry.isAlarmSound
            DownloadedFileFilter.Updates -> entry.dest in updates
        }
        matchesFilter && (search.isBlank() ||
            normalizeDownloadedSearch(titles[entry.dest].orEmpty()).contains(search) ||
            normalizeDownloadedSearch(entry.fileName).contains(search))
    }
    val byName = compareBy<StoreEntry> { normalizeDownloadedSearch(titles[it.dest] ?: it.fileName) }
        .thenBy(StoreEntry::dest)
    return when (sort) {
        DownloadedFileSort.Name -> filtered.sortedWith(byName)
        DownloadedFileSort.Largest -> filtered.sortedWith(compareByDescending<StoreEntry> { it.size }.then(byName))
        DownloadedFileSort.Smallest -> filtered.sortedWith(compareBy<StoreEntry> { it.size }.then(byName))
    }
}

internal fun normalizedTransferProgress(value: Float): Float =
    if (value.isFinite()) value.coerceIn(0f, 1f) else 0f
