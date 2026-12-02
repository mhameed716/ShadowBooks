package com.shadowbooks.store

import java.text.SimpleDateFormat
import java.util.Locale
import java.util.TimeZone
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class StoreFreshnessTest {
    @Test
    fun newBadgeIsVisibleForFourteenUtcCalendarDaysThenExpires() {
        val addedAt = utcMidnight("2026-03-01")
        val day = 86_400_000L

        assertTrue(StoreFreshness.hasNewBadge("2026-03-01", addedAt))
        assertTrue(StoreFreshness.hasNewBadge("2026-03-01", addedAt + 13 * day + day - 1))
        assertFalse(StoreFreshness.hasNewBadge("2026-03-01", addedAt + 14 * day))
        assertFalse(StoreFreshness.hasNewBadge("2026-03-02", addedAt))
    }

    @Test
    fun missingAndInvalidDatesNeverShowBadge() {
        val now = utcMidnight("2026-03-01")

        assertFalse(StoreFreshness.hasNewBadge("", now))
        assertFalse(StoreFreshness.hasNewBadge("not-a-date", now))
        assertFalse(StoreFreshness.hasNewBadge("2026-02-30", now))
    }

    private fun utcMidnight(date: String): Long =
        SimpleDateFormat("yyyy-MM-dd", Locale.US).apply {
            isLenient = false
            timeZone = TimeZone.getTimeZone("UTC")
        }.parse(date)!!.time
}
