package com.shadowbooks.reminder

import org.junit.Assert.assertEquals
import org.junit.Test
import java.util.Calendar
import java.util.TimeZone

class StudyReminderTest {
    private val utc: TimeZone = TimeZone.getTimeZone("UTC")

    private fun utcMillis(year: Int, month: Int, day: Int, hour: Int, minute: Int, second: Int = 0, ms: Int = 0): Long =
        Calendar.getInstance(utc).apply {
            set(Calendar.YEAR, year)
            set(Calendar.MONTH, month - 1)
            set(Calendar.DAY_OF_MONTH, day)
            set(Calendar.HOUR_OF_DAY, hour)
            set(Calendar.MINUTE, minute)
            set(Calendar.SECOND, second)
            set(Calendar.MILLISECOND, ms)
        }.timeInMillis

    @Test
    fun schedulesLaterTodayWhenTargetTimeIsAhead() {
        val now = utcMillis(2026, 12, 4, 18, 30, 15, 500)
        val expected = utcMillis(2026, 12, 4, 19, 0, 0, 0)
        assertEquals(expected, StudyReminder.computeNextTriggerMillis(19, 0, now, timeZone = utc))
    }

    @Test
    fun schedulesTomorrowWhenTargetTimeHasPassed() {
        val now = utcMillis(2026, 12, 4, 19, 0, 1, 0)
        val expected = utcMillis(2026, 12, 5, 19, 0, 0, 0)
        assertEquals(expected, StudyReminder.computeNextTriggerMillis(19, 0, now, timeZone = utc))
    }

    @Test
    fun schedulesTomorrowWhenTargetTimeEqualsNow() {
        val now = utcMillis(2026, 12, 4, 19, 0, 0, 0)
        val expected = utcMillis(2026, 12, 5, 19, 0, 0, 0)
        assertEquals(expected, StudyReminder.computeNextTriggerMillis(19, 0, now, timeZone = utc))
    }

    @Test
    fun earlyDeliveryGuardPreventsDoubleFireOnSameDay() {
        // Android occasionally delivers an alarm a few milliseconds before the minute boundary.
        val now = utcMillis(2026, 12, 4, 18, 59, 59, 980)
        val expected = utcMillis(2026, 12, 5, 19, 0, 0, 0)
        assertEquals(
            expected,
            StudyReminder.computeNextTriggerMillis(19, 0, now, minLeadMillis = 60_000L, timeZone = utc),
        )
    }

    @Test
    fun rollsOverAcrossMidnightAndYearBoundary() {
        val now = utcMillis(2026, 12, 31, 23, 55, 0, 0)
        val expected = utcMillis(2027, 1, 1, 0, 5, 0, 0)
        assertEquals(expected, StudyReminder.computeNextTriggerMillis(0, 5, now, timeZone = utc))
    }

    @Test
    fun delayedTriggerRespectsMinimumOneSecond() {
        val base = 1_000_000L
        assertEquals(base + 10_000L, StudyReminder.computeDelayedTriggerMillis(base, 10_000L))
        assertEquals(base + 300_000L, StudyReminder.computeDelayedTriggerMillis(base, 5 * 60_000L))
        assertEquals(base + 1_000L, StudyReminder.computeDelayedTriggerMillis(base, 0L))
    }

    @Test
    fun formats12HourArabicClockCorrectly() {
        assertEquals("12:00 ص", StudyReminder.formatTime(0, 0))
        assertEquals("7:05 ص", StudyReminder.formatTime(7, 5))
        assertEquals("12:30 م", StudyReminder.formatTime(12, 30))
        assertEquals("7:00 م", StudyReminder.formatTime(19, 0))
        assertEquals("11:59 م", StudyReminder.formatTime(23, 59))
    }
}
