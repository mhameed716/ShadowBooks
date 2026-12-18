package com.shadowbooks.reminder

import java.util.Calendar
import java.util.TimeZone
import org.junit.Assert.*
import org.junit.Test

class StudyAlarmRecoveryTest {
    private val zone = TimeZone.getTimeZone("Asia/Aden")
    private fun time(day: Int, hour: Int, minute: Int, second: Int = 0): Long = Calendar.getInstance(zone).apply {
        clear(); set(2026, Calendar.DECEMBER, day, hour, minute, second)
    }.timeInMillis
    private fun alarm(days: Set<Int> = StudyReminder.ALL_DAYS) = StudyAlarmItem(
        id = 1, hour = 7, minute = 0, enabled = true, daysOfWeek = days,
    )
    private fun saved(alarm: StudyAlarmItem, due: Long) = ScheduledStudyOccurrence(due, studyAlarmTimeRule(alarm, zone))

    @Test fun openingAppTwoSecondsAfterDueDoesNotPostponeUndeliveredAlarmUntilTomorrow() {
        val alarm = alarm()
        val due = time(7, 7, 0)
        val now = due + 2_000L
        assertEquals(time(8, 7, 0), StudyReminder.computeNextTriggerMillisForDays(7, 0, alarm.daysOfWeek, now, timeZone = zone))
        assertEquals(due, retainedStudyAlarmTrigger(alarm, saved(alarm, due), now, zone))
    }

    @Test fun delayedMondayAlarmIsNotMovedAnEntireWeekForward() {
        val alarm = alarm(setOf(Calendar.MONDAY))
        val due = time(7, 7, 0)
        assertEquals(time(14, 7, 0), StudyReminder.computeNextTriggerMillisForDays(7, 0, alarm.daysOfWeek, due + 5000, timeZone = zone))
        assertEquals(due, retainedStudyAlarmTrigger(alarm, saved(alarm, due), due + 5000, zone))
    }

    @Test fun reconciliationOfSimultaneousAlarmsKeepsBothOccurrencesIndependent() {
        val a = alarm()
        val b = a.copy(id = 2, label = "المنبه الثاني")
        val due = time(7, 7, 0)
        val records = decodeStudyOccurrences(encodeStudyOccurrences(mapOf(a.id to saved(a, due), b.id to saved(b, due))))
        assertEquals(due, retainedStudyAlarmTrigger(b, records[b.id], due + 5000, zone))
        // Once A is delivered, its freshly calculated NEXT occurrence must replace its own old record only.
        val nextA = StudyReminder.computeNextTriggerMillisForDays(7, 0, a.daysOfWeek, due + 5000, minLeadMillis = 60_000, timeZone = zone)
        val updated = records + (a.id to saved(a, nextA))
        assertEquals(time(8, 7, 0), retainedStudyAlarmTrigger(a, updated[a.id], due + 6000, zone))
        assertEquals(due, retainedStudyAlarmTrigger(b, updated[b.id], due + 6000, zone))
    }

    @Test fun shortLateDeliveryCanRecoverButOldDaysCannotRingUnexpectedly() {
        val alarm = alarm()
        val due = time(7, 7, 0)
        assertEquals(due, retainedStudyAlarmTrigger(alarm, saved(alarm, due), due + 15 * 60_000, zone))
        assertNull(retainedStudyAlarmTrigger(alarm, saved(alarm, due), due + 15 * 60_000 + 1, zone))
        assertNull(retainedStudyAlarmTrigger(alarm, saved(alarm, due), due + 24 * 60 * 60_000, zone))
    }

    @Test fun futureOccurrenceSurvivesRepositoryRestartAndPermissionReturn() {
        val alarm = alarm(setOf(Calendar.MONDAY))
        val due = time(14, 7, 0)
        val restored = decodeStudyOccurrences(encodeStudyOccurrences(mapOf(1 to saved(alarm, due))))
        assertEquals(due, retainedStudyAlarmTrigger(alarm, restored[1], time(8, 12, 0), zone))
    }

    @Test fun changedTimeDaysOrZoneInvalidatesRetainedOccurrence() {
        val alarm = alarm()
        val due = time(7, 7, 0)
        val old = saved(alarm, due)
        assertNull(retainedStudyAlarmTrigger(alarm.copy(hour = 8), old, due + 1000, zone))
        assertNull(retainedStudyAlarmTrigger(alarm.copy(minute = 5), old, due + 1000, zone))
        assertNull(retainedStudyAlarmTrigger(alarm.copy(daysOfWeek = setOf(Calendar.FRIDAY)), old, due + 1000, zone))
        assertNull(retainedStudyAlarmTrigger(alarm, old, due + 1000, TimeZone.getTimeZone("UTC")))
    }

    @Test fun soundAndLabelChangesDoNotSkipAnOtherwiseDueAlarm() {
        val alarm = alarm()
        val due = time(7, 7, 0)
        assertEquals(due, retainedStudyAlarmTrigger(alarm.copy(label = "اسم جديد", soundKey = "study_sound_2"),
            saved(alarm, due), due + 1000, zone))
    }

    @Test fun disabledDeletedAndDeliveredOneShotsDoNotRecover() {
        val alarm = alarm(emptySet())
        val due = time(7, 7, 0)
        assertEquals(due, retainedStudyAlarmTrigger(alarm, saved(alarm, due), due + 1000, zone))
        assertNull(retainedStudyAlarmTrigger(alarm.copy(enabled = false), saved(alarm, due), due + 1000, zone))
        assertNull(retainedStudyAlarmTrigger(alarm, null, due + 1000, zone))
    }

    @Test fun malformedOrFarFutureDataIsIgnoredSafely() {
        val alarm = alarm()
        val now = time(7, 7, 0)
        assertTrue(decodeStudyOccurrences("broken").isEmpty())
        assertTrue(decodeStudyOccurrences(null).isEmpty())
        assertTrue(decodeStudyOccurrences("{\"-1\":{\"trigger\":1,\"rule\":\"x\"}}").isEmpty())
        assertNull(retainedStudyAlarmTrigger(alarm, saved(alarm, -1), now, zone))
        assertNull(retainedStudyAlarmTrigger(alarm, saved(alarm, now + 9L * 24 * 60 * 60_000), now, zone))
    }

    @Test fun repeatingSelectedWeekdaysStayCorrectOverSeveralWeeks() {
        val days = setOf(Calendar.SATURDAY, Calendar.MONDAY, Calendar.WEDNESDAY)
        var now = time(4, 21, 0)
        var previous = now
        repeat(30) {
            val next = StudyReminder.computeNextTriggerMillisForDays(7, 0, days, now, timeZone = zone)
            val calendar = Calendar.getInstance(zone).apply { timeInMillis = next }
            assertTrue(calendar.get(Calendar.DAY_OF_WEEK) in days)
            assertEquals(7, calendar.get(Calendar.HOUR_OF_DAY))
            assertEquals(0, calendar.get(Calendar.MINUTE))
            assertTrue(next > previous)
            previous = next
            now = next + 2_000
        }
    }

    @Test fun everyDayChoiceSchedulesAgainAfterFiringWithoutSameMinuteLoop() {
        val due = time(7, 7, 0)
        val next = StudyReminder.computeNextTriggerMillisForDays(7, 0, StudyReminder.ALL_DAYS,
            due - 20, minLeadMillis = 60_000, timeZone = zone)
        assertEquals(time(8, 7, 0), next)
    }
}
