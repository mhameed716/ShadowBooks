package com.shadowbooks.ui

/** Only real, laid-out pages may update persistence; loading/disposal must not synthesize page 0. */
internal class ReaderPageProgress(private val pageCount: Int) {
    var lastVisiblePage: Int? = null
        private set

    fun observe(page: Int?): Int? {
        if (page == null || page !in 0 until pageCount || page == lastVisiblePage) return null
        lastVisiblePage = page
        return page
    }
}
