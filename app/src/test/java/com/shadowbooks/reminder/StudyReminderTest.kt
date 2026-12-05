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

    @Test
    fun schedulesNextSelectedWeekdayAcrossWeekBoundaries() {
        // 2026-12-04 is Friday.
        val fridayEvening = utcMillis(2026, 12, 4, 18, 0)
        // Picking Monday & Wednesday jumps to Monday 2026-12-07 at 06:30.
        val expectedMonday = utcMillis(2026, 12, 7, 6, 30)
        assertEquals(
            expectedMonday,
            StudyReminder.computeNextTriggerMillisForDays(
                hour = 6,
                minute = 30,
                daysOfWeek = setOf(Calendar.MONDAY, Calendar.WEDNESDAY),
                nowMillis = fridayEvening,
                timeZone = utc,
            ),
        )
        // Picking Friday after 18:00 rolls forward a full 7 days to Friday 2026-12-11.
        val expectedNextFriday = utcMillis(2026, 12, 11, 17, 0)
        assertEquals(
            expectedNextFriday,
            StudyReminder.computeNextTriggerMillisForDays(
                hour = 17,
                minute = 0,
                daysOfWeek = setOf(Calendar.FRIDAY),
                nowMillis = fridayEvening,
                timeZone = utc,
            ),
        )
        // Picking Friday later the same evening triggers today.
        val expectedSameFriday = utcMillis(2026, 12, 4, 20, 15)
        assertEquals(
            expectedSameFriday,
            StudyReminder.computeNextTriggerMillisForDays(
                hour = 20,
                minute = 15,
                daysOfWeek = setOf(Calendar.FRIDAY),
                nowMillis = fridayEvening,
                timeZone = utc,
            ),
        )
    }

    @Test
    fun formatsDaysSummaryRespectingWeekStart() {
        assertEquals("مرة واحدة", StudyReminder.formatDaysSummary(emptySet()))
        assertEquals("كل يوم", StudyReminder.formatDaysSummary(StudyReminder.ALL_DAYS))
        assertEquals(
            "السبت، الإثنين",
            StudyReminder.formatDaysSummary(setOf(Calendar.MONDAY, Calendar.SATURDAY), Calendar.SATURDAY),
        )
        assertEquals(
            "الإثنين، السبت",
            StudyReminder.formatDaysSummary(setOf(Calendar.MONDAY, Calendar.SATURDAY), Calendar.SUNDAY),
        )
    }

    @Test
    fun parsesVolumeButtonActionAndStoreSoundKeys() {
        assertEquals(VolumeButtonAction.SNOOZE, VolumeButtonAction.fromStored(null))
        assertEquals(VolumeButtonAction.DISMISS, VolumeButtonAction.fromStored("dismiss"))
        assertEquals(VolumeButtonAction.NONE, VolumeButtonAction.fromStored("none"))
        val key = StudySounds.storeKey("audio/alarms/morning.mp3")
        assertEquals("store:audio/alarms/morning.mp3", key)
        assertEquals("audio/alarms/morning.mp3", StudySounds.storeDestOrNull(key))
        assertEquals(null, StudySounds.storeDestOrNull("study_sound_1"))
    }
}
