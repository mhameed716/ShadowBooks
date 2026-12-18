package com.shadowbooks.reminder

import java.util.TimeZone
import org.json.JSONObject

/** Scheduled wall-clock occurrence, not just an enabled toggle. Kept separately from user alarm data. */
internal data class ScheduledStudyOccurrence(val triggerMillis: Long, val rule: String)
internal const val STUDY_ALARM_RECOVERY_WINDOW_MS = 15 * 60_000L

internal fun studyAlarmTimeRule(alarm: StudyAlarmItem, zone: TimeZone): String =
    listOf(alarm.hour, alarm.minute, alarm.daysOfWeek.sorted().joinToString(","), zone.id).joinToString("|")

/**
 * Reopening the app at 07:00:02 must not replace the undelivered 07:00 alarm with tomorrow.
 * A past AlarmManager trigger is delivered immediately. Never recover older than 15 minutes.
 * Called for reconciliation only, NEVER when rearming an occurrence that just fired.
 */
internal fun retainedStudyAlarmTrigger(alarm: StudyAlarmItem, saved: ScheduledStudyOccurrence?,
                                      nowMillis: Long, zone: TimeZone): Long? {
    if (!alarm.enabled || saved == null || saved.triggerMillis <= 0 || saved.rule != studyAlarmTimeRule(alarm, zone)) return null
    val age = nowMillis - saved.triggerMillis
    return saved.triggerMillis.takeIf { age in -8L * 24 * 60 * 60_000..STUDY_ALARM_RECOVERY_WINDOW_MS }
}

internal fun encodeStudyOccurrences(items: Map<Int, ScheduledStudyOccurrence>): String = JSONObject().also { root ->
    items.forEach { (id, value) -> root.put(id.toString(), JSONObject()
        .put("trigger", value.triggerMillis).put("rule", value.rule)) }
}.toString()

internal fun decodeStudyOccurrences(raw: String?): Map<Int, ScheduledStudyOccurrence> = runCatching {
    val root = JSONObject(raw ?: "{}")
    buildMap {
        root.keys().forEach { key ->
            val id = key.toIntOrNull()
            val value = root.optJSONObject(key)
            val trigger = value?.optLong("trigger", -1) ?: -1
            val rule = value?.optString("rule").orEmpty()
            if (id != null && id > 0 && trigger > 0 && rule.isNotBlank()) put(id, ScheduledStudyOccurrence(trigger, rule))
        }
    }
}.getOrDefault(emptyMap())
