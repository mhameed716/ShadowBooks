package com.shadowbooks.reminder

import android.app.AlarmManager
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.media.AudioAttributes
import android.media.AudioManager
import android.net.Uri
import android.os.Build
import android.os.PowerManager
import android.provider.Settings
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.setValue
import androidx.core.app.NotificationCompat
import androidx.core.content.ContextCompat
import com.shadowbooks.MainActivity
import java.util.Calendar
import java.util.TimeZone
import java.util.concurrent.CopyOnWriteArraySet
import org.json.JSONArray
import org.json.JSONObject

/** What hardware volume keys do while the full-screen study alarm is ringing. */
enum class VolumeButtonAction(val stored: String, val labelAr: String) {
    SNOOZE("snooze", "التذكير لاحقًا (غفوة)"),
    DISMISS("dismiss", "إيقاف المنبّه"),
    NONE("none", "بدون إجراء"),
    ;

    companion object {
        fun fromStored(value: String?): VolumeButtonAction =
            entries.firstOrNull { it.stored == value } ?: SNOOZE
    }
}

/** One scheduled study alarm with optional weekday repeat and per-alarm sound. */
data class StudyAlarmItem(
    val id: Int,
    val hour: Int,
    val minute: Int,
    val enabled: Boolean = true,
    val label: String = "",
    /** `Calendar.SUNDAY` (1) .. `Calendar.SATURDAY` (7). Empty means one-shot alarm. */
    val daysOfWeek: Set<Int> = StudyReminder.ALL_DAYS,
    /** Null means inherit the global default sound from [StudySounds.selectedKey]. */
    val soundKey: String? = null,
    /** Custom device ringtone URI when [soundKey] == [StudySounds.SYSTEM_KEY]. */
    val ringtoneUri: String? = null,
    val vibrate: Boolean = true,
)

/**
 * Multi-alarm study reminder engine ("منبّه المذاكرة").
 *
 * Uses [AlarmManager.setAlarmClock] when exact alarms are allowed so Android wakes
 * the phone directly out of deep Doze / sleep mode on every selected weekday at the
 * exact minute, then hands off under a [PowerManager.PARTIAL_WAKE_LOCK] to
 * [StudyAlarmService] (a `mediaPlayback` foreground service) so the chosen audio loops
 * on `USAGE_ALARM` even after the user exits the app or turns the screen off.
 */
object StudyReminder {
    private const val PREFS = "study_reminder"
    private const val KEY_ALARMS_JSON = "alarms_json"
    private const val KEY_NEXT_ID = "next_alarm_id"
    private const val KEY_SCHEDULED_IDS = "scheduled_alarm_ids"
    private const val KEY_SCHEDULED_OCCURRENCES = "scheduled_occurrences_v1"
    private const val KEY_SILENT_AFTER = "silent_after_minutes"
    private const val KEY_CRESCENDO_SEC = "crescendo_seconds"
    private const val KEY_SNOOZE_MIN = "snooze_minutes"
    private const val KEY_DEFAULT_VIBRATE = "default_vibrate"
    private const val KEY_VOLUME_ACTION = "volume_button_action"
    private const val KEY_WEEK_START = "week_start_day"
    private const val KEY_STOPWATCH_CENTIS = "stopwatch_show_centiseconds"
    private const val KEY_STOPWATCH_KEEP_AWAKE = "stopwatch_keep_screen_on"
    private const val KEY_LAST_LABEL = "last_active_label"
    private const val KEY_LAST_SOUND = "last_active_sound"
    private const val KEY_LAST_RINGTONE = "last_active_ringtone"
    private const val KEY_LAST_VIBRATE = "last_active_vibrate"

    internal const val NOTIFICATION_ID = 77
    private const val REQUEST_CODE_DAILY = 7701
    private const val REQUEST_CODE_SNOOZE = 7702
    private const val REQUEST_CODE_TEST = 7703
    private const val REQUEST_CODE_SHOW_APP = 7704
    private const val REQUEST_CODE_OPEN_APP = 7705
    private const val REQUEST_CODE_STOP = 7706
    private const val REQUEST_CODE_SNOOZE_ACTION = 7707
    private const val REQUEST_CODE_ALARM_UI = 7708
    private const val REQUEST_CODE_ALARM_BASE = 7800

    const val SNOOZE_MINUTES = 5
    const val ACTION_ALARM = "com.shadowbooks.reminder.ALARM"
    const val ACTION_STOP = "com.shadowbooks.reminder.STOP"
    const val ACTION_SNOOZE = "com.shadowbooks.reminder.SNOOZE"
    const val EXTRA_ONE_SHOT = "com.shadowbooks.reminder.ONE_SHOT"
    const val EXTRA_IS_TEST = "com.shadowbooks.reminder.IS_TEST"
    const val EXTRA_FROM_ALARM = "com.shadowbooks.reminder.FROM_ALARM"
    const val EXTRA_ALARM_ID = "com.shadowbooks.reminder.ALARM_ID"
    const val EXTRA_ALARM_LABEL = "com.shadowbooks.reminder.ALARM_LABEL"
    const val EXTRA_SOUND_KEY = "com.shadowbooks.reminder.SOUND_KEY"
    const val EXTRA_RINGTONE_URI = "com.shadowbooks.reminder.RINGTONE_URI"
    const val EXTRA_VIBRATE = "com.shadowbooks.reminder.VIBRATE"

    private const val EARLY_DELIVERY_GUARD_MS = 60_000L
    private const val HANDOFF_WAKE_LOCK_MS = 20_000L

    val ALL_DAYS: Set<Int> = setOf(
        Calendar.SATURDAY,
        Calendar.SUNDAY,
        Calendar.MONDAY,
        Calendar.TUESDAY,
        Calendar.WEDNESDAY,
        Calendar.THURSDAY,
        Calendar.FRIDAY,
    )

    val STUDY_DAYS: Set<Int> = setOf(
        Calendar.SATURDAY,
        Calendar.SUNDAY,
        Calendar.MONDAY,
        Calendar.TUESDAY,
        Calendar.WEDNESDAY,
        Calendar.THURSDAY,
    )

    /** Auto-silence choices in minutes; `0` means never auto-silence. */
    val SILENT_AFTER_CHOICES: List<Int> = listOf(1, 5, 10, 15, 20, 30, 0)

    /** Gradual volume ramp-up choices in seconds; `0` means off. */
    val CRESCENDO_CHOICES: List<Int> = listOf(0, 5, 10, 20, 30, 60)

    /** Snooze length choices in minutes. */
    val SNOOZE_CHOICES: List<Int> = listOf(5, 10, 15, 30)

    /** Configurable first day of week for weekday pickers and summaries. */
    val WEEK_START_CHOICES: List<Int> = listOf(
        Calendar.SATURDAY,
        Calendar.SUNDAY,
        Calendar.MONDAY,
    )

    /** Bumped on every alarm or settings mutation so Compose screens recompose immediately. */
    var version by mutableIntStateOf(0)
        private set

    /** Settings display: 12-hour clock with ص/م, like every clock on the phone. */
    fun formatTime(hour: Int, minute: Int): String {
        val suffix = if (hour < 12) "ص" else "م"
        val h12 = ((hour + 11) % 12) + 1
        return "%d:%02d %s".format(h12, minute, suffix)
    }

    /** Formats only the 12-hour numeric digits (`h:mm`), paired with [formatPeriod]. */
    fun formatTimeDigits(hour: Int, minute: Int): String {
        val h12 = ((hour + 11) % 12) + 1
        return "%d:%02d".format(h12, minute)
    }

    fun formatPeriod(hour: Int): String = if (hour < 12) "ص" else "م"

    fun orderedDaysOfWeek(weekStartDay: Int): List<Int> {
        val start = if (weekStartDay in Calendar.SUNDAY..Calendar.SATURDAY) {
            weekStartDay
        } else {
            Calendar.SATURDAY
        }
        return (0 until 7).map { offset -> ((start - 1 + offset) % 7) + 1 }
    }

    fun dayShortLabel(day: Int): String = when (day) {
        Calendar.SATURDAY -> "س"
        Calendar.SUNDAY -> "ح"
        Calendar.MONDAY -> "ن"
        Calendar.TUESDAY -> "ث"
        Calendar.WEDNESDAY -> "ر"
        Calendar.THURSDAY -> "خ"
        Calendar.FRIDAY -> "ج"
        else -> ""
    }

    fun dayFullName(day: Int): String = when (day) {
        Calendar.SATURDAY -> "السبت"
        Calendar.SUNDAY -> "الأحد"
        Calendar.MONDAY -> "الإثنين"
        Calendar.TUESDAY -> "الثلاثاء"
        Calendar.WEDNESDAY -> "الأربعاء"
        Calendar.THURSDAY -> "الخميس"
        Calendar.FRIDAY -> "الجمعة"
        else -> ""
    }

    fun formatDaysSummary(daysOfWeek: Set<Int>, weekStartDay: Int = Calendar.SATURDAY): String {
        val valid = daysOfWeek.filter { it in Calendar.SUNDAY..Calendar.SATURDAY }.toSet()
        return when {
            valid.isEmpty() -> "مرة واحدة"
            valid.size == 7 -> "كل يوم"
            else -> orderedDaysOfWeek(weekStartDay)
                .filter { it in valid }
                .joinToString("، ") { dayFullName(it) }
        }
    }

    fun formatSilentAfter(minutes: Int): String = when {
        minutes <= 0 -> "أبدًا"
        minutes == 1 -> "دقيقة واحدة"
        minutes == 2 -> "دقيقتان"
        minutes in 3..10 -> "$minutes دقائق"
        else -> "$minutes دقيقة"
    }

    fun formatCrescendo(seconds: Int): String = when {
        seconds <= 0 -> "إيقاف"
        seconds in 3..10 -> "$seconds ثوانٍ"
        else -> "$seconds ثانية"
    }

    fun formatSnooze(minutes: Int): String = when {
        minutes == 1 -> "دقيقة واحدة"
        minutes == 2 -> "دقيقتان"
        minutes in 3..10 -> "$minutes دقائق"
        else -> "$minutes دقيقة"
    }

    fun formatRemainingUntil(
        triggerAtMillis: Long,
        nowMillis: Long = System.currentTimeMillis(),
    ): String {
        val diffMinutes = ((triggerAtMillis - nowMillis).coerceAtLeast(0L) + 59_999L) / 60_000L
        if (diffMinutes <= 1L) return "سيرن بعد أقل من دقيقة"
        val days = diffMinutes / (24 * 60)
        val hours = (diffMinutes % (24 * 60)) / 60
        val mins = diffMinutes % 60
        val parts = buildList {
            when (days) {
                0L -> Unit
                1L -> add("يوم")
                2L -> add("يومين")
                in 3L..10L -> add("$days أيام")
                else -> add("$days يومًا")
            }
            when (hours) {
                0L -> Unit
                1L -> add("ساعة")
                2L -> add("ساعتين")
                in 3L..10L -> add("$hours ساعات")
                else -> add("$hours ساعة")
            }
            when (mins) {
                0L -> Unit
                1L -> add("دقيقة")
                2L -> add("دقيقتين")
                in 3L..10L -> add("$mins دقائق")
                else -> add("$mins دقيقة")
            }
        }
        return if (parts.isEmpty()) "سيرن قريبًا" else "سيرن بعد " + parts.joinToString(" و")
    }

    /**
     * Pure calculation of the next daily alarm instant at [hour]:[minute]:00.000.
     * [minLeadMillis] prevents double-firing when Android delivers an alarm a few
     * milliseconds or seconds before the exact minute boundary.
     */
    internal fun computeNextTriggerMillis(
        hour: Int,
        minute: Int,
        nowMillis: Long,
        minLeadMillis: Long = 0L,
        timeZone: TimeZone = TimeZone.getDefault(),
    ): Long = computeNextTriggerMillisForDays(
        hour = hour,
        minute = minute,
        daysOfWeek = emptySet(),
        nowMillis = nowMillis,
        minLeadMillis = minLeadMillis,
        timeZone = timeZone,
    )

    /**
     * Pure calculation of the next alarm instant matching [daysOfWeek].
     * When [daysOfWeek] is empty (one-shot) or contains all 7 days, schedules the next
     * occurrence of [hour]:[minute]:00.000 strictly after `nowMillis + minLeadMillis`.
     * Otherwise advances day-by-day (up to 8 days for safety across DST boundaries)
     * until both the weekday matches and the instant is strictly after the cutoff.
     */
    internal fun computeNextTriggerMillisForDays(
        hour: Int,
        minute: Int,
        daysOfWeek: Set<Int>,
        nowMillis: Long,
        minLeadMillis: Long = 0L,
        timeZone: TimeZone = TimeZone.getDefault(),
    ): Long {
        val validDays = daysOfWeek.filter { it in Calendar.SUNDAY..Calendar.SATURDAY }.toSet()
        val cutoff = nowMillis + minLeadMillis.coerceAtLeast(0L)
        val candidate = Calendar.getInstance(timeZone).apply {
            timeInMillis = nowMillis
            set(Calendar.HOUR_OF_DAY, hour.coerceIn(0, 23))
            set(Calendar.MINUTE, minute.coerceIn(0, 59))
            set(Calendar.SECOND, 0)
            set(Calendar.MILLISECOND, 0)
        }
        for (offset in 0..8) {
            val dayMatches = validDays.isEmpty() || validDays.size == 7 ||
                candidate.get(Calendar.DAY_OF_WEEK) in validDays
            if (dayMatches && candidate.timeInMillis > cutoff) {
                return candidate.timeInMillis
            }
            candidate.add(Calendar.DAY_OF_YEAR, 1)
            candidate.set(Calendar.HOUR_OF_DAY, hour.coerceIn(0, 23))
            candidate.set(Calendar.MINUTE, minute.coerceIn(0, 59))
            candidate.set(Calendar.SECOND, 0)
            candidate.set(Calendar.MILLISECOND, 0)
        }
        return candidate.timeInMillis
    }

    /** Pure calculation for snooze / quick test alarms. */
    internal fun computeDelayedTriggerMillis(nowMillis: Long, delayMillis: Long): Long =
        nowMillis + delayMillis.coerceAtLeast(1_000L)

    // ------------------------------------------------------------ settings

    fun silentAfterMinutes(context: Context): Int {
        val raw = prefs(context).getInt(KEY_SILENT_AFTER, 10)
        return if (raw in SILENT_AFTER_CHOICES) raw else 10
    }

    fun setSilentAfterMinutes(context: Context, minutes: Int) {
        val safe = if (minutes in SILENT_AFTER_CHOICES) minutes else 10
        prefs(context).edit().putInt(KEY_SILENT_AFTER, safe).apply()
        version++
    }

    fun crescendoSeconds(context: Context): Int {
        val raw = prefs(context).getInt(KEY_CRESCENDO_SEC, 0)
        return if (raw in CRESCENDO_CHOICES) raw else 0
    }

    fun setCrescendoSeconds(context: Context, seconds: Int) {
        val safe = if (seconds in CRESCENDO_CHOICES) seconds else 0
        prefs(context).edit().putInt(KEY_CRESCENDO_SEC, safe).apply()
        version++
    }

    fun snoozeMinutes(context: Context): Int {
        val raw = prefs(context).getInt(KEY_SNOOZE_MIN, SNOOZE_MINUTES)
        return if (raw in SNOOZE_CHOICES) raw else SNOOZE_MINUTES
    }

    fun setSnoozeMinutes(context: Context, minutes: Int) {
        val safe = if (minutes in SNOOZE_CHOICES) minutes else SNOOZE_MINUTES
        prefs(context).edit().putInt(KEY_SNOOZE_MIN, safe).apply()
        version++
    }

    fun defaultVibrate(context: Context): Boolean =
        prefs(context).getBoolean(KEY_DEFAULT_VIBRATE, true)

    fun setDefaultVibrate(context: Context, vibrate: Boolean) {
        prefs(context).edit().putBoolean(KEY_DEFAULT_VIBRATE, vibrate).apply()
        version++
    }

    fun volumeButtonAction(context: Context): VolumeButtonAction =
        VolumeButtonAction.fromStored(prefs(context).getString(KEY_VOLUME_ACTION, null))

    fun setVolumeButtonAction(context: Context, action: VolumeButtonAction) {
        prefs(context).edit().putString(KEY_VOLUME_ACTION, action.stored).apply()
        version++
    }

    fun weekStartDay(context: Context): Int {
        val raw = prefs(context).getInt(KEY_WEEK_START, Calendar.SATURDAY)
        return if (raw in WEEK_START_CHOICES) raw else Calendar.SATURDAY
    }

    fun setWeekStartDay(context: Context, day: Int) {
        val safe = if (day in WEEK_START_CHOICES) day else Calendar.SATURDAY
        prefs(context).edit().putInt(KEY_WEEK_START, safe).apply()
        version++
    }

    fun stopwatchShowCentiseconds(context: Context): Boolean =
        prefs(context).getBoolean(KEY_STOPWATCH_CENTIS, true)

    fun setStopwatchShowCentiseconds(context: Context, show: Boolean) {
        prefs(context).edit().putBoolean(KEY_STOPWATCH_CENTIS, show).apply()
        version++
    }

    fun stopwatchKeepScreenOn(context: Context): Boolean =
        prefs(context).getBoolean(KEY_STOPWATCH_KEEP_AWAKE, false)

    fun setStopwatchKeepScreenOn(context: Context, keepOn: Boolean) {
        prefs(context).edit().putBoolean(KEY_STOPWATCH_KEEP_AWAKE, keepOn).apply()
        version++
    }

    // ------------------------------------------------------------ multi-alarm store

    @Synchronized
    fun alarms(context: Context): List<StudyAlarmItem> {
        val p = prefs(context)
        if (!p.contains(KEY_ALARMS_JSON)) {
            migrateLegacyAlarmLocked(p)
        }
        val raw = p.getString(KEY_ALARMS_JSON, "[]") ?: "[]"
        return parseAlarmsJson(raw).sortedWith(
            compareBy<StudyAlarmItem> { it.hour * 60 + it.minute }.thenBy { it.id },
        )
    }

    @Synchronized
    fun addAlarm(
        context: Context,
        hour: Int,
        minute: Int,
        label: String = "",
        daysOfWeek: Set<Int> = ALL_DAYS,
        soundKey: String? = null,
        ringtoneUri: String? = null,
        vibrate: Boolean = defaultVibrate(context),
        enabled: Boolean = true,
    ): StudyAlarmItem {
        val p = prefs(context)
        val current = alarms(context).toMutableList()
        val maxId = current.maxOfOrNull(StudyAlarmItem::id) ?: 0
        val nextId = maxOf(p.getInt(KEY_NEXT_ID, 1), maxId + 1)
        val item = StudyAlarmItem(
            id = nextId,
            hour = hour.coerceIn(0, 23),
            minute = minute.coerceIn(0, 59),
            enabled = enabled,
            label = label.trim(),
            daysOfWeek = daysOfWeek.filter { it in Calendar.SUNDAY..Calendar.SATURDAY }.toSet(),
            soundKey = soundKey,
            ringtoneUri = ringtoneUri,
            vibrate = vibrate,
        )
        current += item
        saveAlarmsLocked(p, current, nextId + 1)
        scheduleAll(context)
        version++
        return item
    }

    @Synchronized
    fun updateAlarm(context: Context, updated: StudyAlarmItem) {
        val p = prefs(context)
        val current = alarms(context).map { existing ->
            if (existing.id == updated.id) {
                updated.copy(
                    hour = updated.hour.coerceIn(0, 23),
                    minute = updated.minute.coerceIn(0, 59),
                    label = updated.label.trim(),
                    daysOfWeek = updated.daysOfWeek.filter { it in Calendar.SUNDAY..Calendar.SATURDAY }.toSet(),
                )
            } else {
                existing
            }
        }
        saveAlarmsLocked(p, current)
        scheduleAll(context)
        version++
    }

    @Synchronized
    fun setAlarmEnabled(context: Context, id: Int, enabled: Boolean): Long? {
        val p = prefs(context)
        var target: StudyAlarmItem? = null
        val current = alarms(context).map { item ->
            if (item.id == id) {
                val next = item.copy(enabled = enabled)
                target = next
                next
            } else {
                item
            }
        }
        saveAlarmsLocked(p, current)
        scheduleAll(context)
        version++
        val active = target?.takeIf { it.enabled } ?: return null
        return computeNextTriggerMillisForDays(
            hour = active.hour,
            minute = active.minute,
            daysOfWeek = active.daysOfWeek,
            nowMillis = System.currentTimeMillis(),
        )
    }

    @Synchronized
    fun deleteAlarm(context: Context, id: Int) {
        deleteAlarms(context, listOf(id))
    }

    @Synchronized
    fun deleteAlarms(context: Context, ids: Collection<Int>) {
        if (ids.isEmpty()) return
        val idSet = ids.toSet()
        val p = prefs(context)
        val remaining = alarms(context).filterNot { it.id in idSet }
        saveAlarmsLocked(p, remaining)
        scheduleAll(context)
        version++
    }

    private fun migrateLegacyAlarmLocked(p: android.content.SharedPreferences) {
        val hasLegacy = p.contains("enabled") || p.contains("hour") || p.contains("minute")
        val legacyEnabled = p.getBoolean("enabled", false)
        val list = if (hasLegacy && legacyEnabled) {
            listOf(
                StudyAlarmItem(
                    id = 1,
                    hour = p.getInt("hour", 19).coerceIn(0, 23),
                    minute = p.getInt("minute", 0).coerceIn(0, 59),
                    enabled = true,
                    label = "مذاكرة",
                    daysOfWeek = ALL_DAYS,
                    soundKey = null,
                    vibrate = true,
                ),
            )
        } else {
            emptyList()
        }
        saveAlarmsLocked(p, list, if (list.isEmpty()) 1 else 2)
    }

    internal fun serializeAlarmsJson(items: List<StudyAlarmItem>): String {
        val array = JSONArray()
        for (item in items) {
            val daysArray = JSONArray()
            item.daysOfWeek.sorted().forEach(daysArray::put)
            array.put(
                JSONObject()
                    .put("id", item.id)
                    .put("hour", item.hour)
                    .put("minute", item.minute)
                    .put("enabled", item.enabled)
                    .put("label", item.label)
                    .put("days", daysArray)
                    .put("soundKey", item.soundKey ?: JSONObject.NULL)
                    .put("ringtoneUri", item.ringtoneUri ?: JSONObject.NULL)
                    .put("vibrate", item.vibrate),
            )
        }
        return array.toString()
    }

    internal fun parseAlarmsJson(raw: String): List<StudyAlarmItem> = runCatching {
        val array = JSONArray(raw)
        buildList {
            for (i in 0 until array.length()) {
                val obj = array.optJSONObject(i) ?: continue
                val id = obj.optInt("id", i + 1)
                val hour = obj.optInt("hour", 19).coerceIn(0, 23)
                val minute = obj.optInt("minute", 0).coerceIn(0, 59)
                val enabled = obj.optBoolean("enabled", false)
                val label = obj.optString("label", "").trim()
                val daysArray = obj.optJSONArray("days")
                val days = if (daysArray == null) {
                    ALL_DAYS
                } else {
                    buildSet {
                        for (j in 0 until daysArray.length()) {
                            val d = daysArray.optInt(j, -1)
                            if (d in Calendar.SUNDAY..Calendar.SATURDAY) add(d)
                        }
                    }
                }
                val soundKey = if (obj.isNull("soundKey")) null else obj.optString("soundKey")
                val ringtoneUri = if (obj.isNull("ringtoneUri")) null else obj.optString("ringtoneUri").takeIf { it.isNotBlank() }
                val vibrate = obj.optBoolean("vibrate", true)
                add(
                    StudyAlarmItem(
                        id = id,
                        hour = hour,
                        minute = minute,
                        enabled = enabled,
                        label = label,
                        daysOfWeek = days,
                        soundKey = soundKey,
                        ringtoneUri = ringtoneUri,
                        vibrate = vibrate,
                    ),
                )
            }
        }
    }.getOrDefault(emptyList())

    private fun saveAlarmsLocked(
        p: android.content.SharedPreferences,
        items: List<StudyAlarmItem>,
        nextId: Int? = null,
    ) {
        val anyEnabled = items.any(StudyAlarmItem::enabled)
        val first = items.firstOrNull(StudyAlarmItem::enabled) ?: items.firstOrNull()
        p.edit().apply {
            putString(KEY_ALARMS_JSON, serializeAlarmsJson(items))
            if (nextId != null) putInt(KEY_NEXT_ID, nextId)
            putBoolean("enabled", anyEnabled)
            if (first != null) {
                putInt("hour", first.hour)
                putInt("minute", first.minute)
            }
        }.apply()
    }

    // ------------------------------------------------------------ backward-compatible single-alarm API

    fun isEnabled(context: Context): Boolean = alarms(context).any(StudyAlarmItem::enabled)

    fun hour(context: Context): Int =
        (alarms(context).firstOrNull(StudyAlarmItem::enabled) ?: alarms(context).firstOrNull())?.hour
            ?: prefs(context).getInt("hour", 19)

    fun minute(context: Context): Int =
        (alarms(context).firstOrNull(StudyAlarmItem::enabled) ?: alarms(context).firstOrNull())?.minute
            ?: prefs(context).getInt("minute", 0)

    fun setEnabled(context: Context, enabled: Boolean) {
        val existing = alarms(context)
        if (existing.isEmpty()) {
            if (enabled) {
                addAlarm(context, hour(context), minute(context), enabled = true)
            }
        } else {
            val first = existing.first()
            setAlarmEnabled(context, first.id, enabled)
        }
    }

    fun setTime(context: Context, hour: Int, minute: Int) {
        val existing = alarms(context)
        if (existing.isEmpty()) {
            addAlarm(context, hour, minute, enabled = false)
        } else {
            updateAlarm(context, existing.first().copy(hour = hour, minute = minute))
        }
    }

    // ------------------------------------------------------------ scheduling

    fun scheduleNext(context: Context) {
        scheduleAll(context)
    }

    /** Reconciles every enabled alarm with Android's [AlarmManager] and cancels stale request codes. */
    @Synchronized
    fun scheduleAll(context: Context, resetTimeRules: Boolean = false) {
        val manager = alarmManager(context)
        val p = prefs(context)
        // Always cancel the legacy single-alarm request code so old builds never double-fire.
        runCatching {
            manager.cancel(alarmPendingIntent(context, REQUEST_CODE_DAILY, oneShot = false, isTest = false))
        }

        val currentAlarms = alarms(context)
        val enabledAlarms = currentAlarms.filter(StudyAlarmItem::enabled)
        val enabledIds = enabledAlarms.map { it.id.toString() }.toSet()
        val previouslyScheduled = p.getStringSet(KEY_SCHEDULED_IDS, emptySet()).orEmpty()
        for (oldIdStr in previouslyScheduled - enabledIds) {
            val oldId = oldIdStr.toIntOrNull() ?: continue
            runCatching {
                manager.cancel(
                    alarmPendingIntent(
                        context = context,
                        requestCode = requestCodeForAlarm(oldId),
                        oneShot = false,
                        isTest = false,
                        alarmId = oldId,
                    ),
                )
            }
        }

        val now = System.currentTimeMillis()
        val saved = if (resetTimeRules) emptyMap() else
            decodeStudyOccurrences(p.getString(KEY_SCHEDULED_OCCURRENCES, null))
        // Remove disabled/deleted occurrences before rearming. This never edits the user's alarms.
        p.edit().putString(KEY_SCHEDULED_OCCURRENCES,
            encodeStudyOccurrences(saved.filterKeys { it.toString() in enabledIds })).commit()
        val zone = TimeZone.getDefault()
        for (alarm in enabledAlarms) {
            val retained = retainedStudyAlarmTrigger(alarm, saved[alarm.id], now, zone)
            scheduleSingleAlarm(context, alarm, nowMillis = now, minLeadMillis = 0L, retainedTrigger = retained)
        }
        p.edit().putStringSet(KEY_SCHEDULED_IDS, enabledIds).apply()
    }

    private fun scheduleSingleAlarm(
        context: Context,
        alarm: StudyAlarmItem,
        nowMillis: Long,
        minLeadMillis: Long,
        retainedTrigger: Long? = null,
    ) {
        val triggerAt = retainedTrigger ?: computeNextTriggerMillisForDays(
            hour = alarm.hour,
            minute = alarm.minute,
            daysOfWeek = alarm.daysOfWeek,
            nowMillis = nowMillis,
            minLeadMillis = minLeadMillis,
        )
        val effectiveSoundKey = alarm.soundKey ?: StudySounds.selectedKey(context)
        val effectiveRingtoneUri = if (alarm.soundKey != null) {
            alarm.ringtoneUri
        } else {
            StudySounds.ringtoneUri(context)?.toString()
        }
        val scheduled = scheduleExact(
            context = context,
            triggerAtMillis = triggerAt,
            operation = alarmPendingIntent(
                context = context,
                requestCode = requestCodeForAlarm(alarm.id),
                oneShot = false,
                isTest = false,
                alarmId = alarm.id,
                label = alarm.label,
                soundKey = effectiveSoundKey,
                ringtoneUri = effectiveRingtoneUri,
                vibrate = alarm.vibrate,
            ),
        )
        val p = prefs(context)
        val occurrences = decodeStudyOccurrences(p.getString(KEY_SCHEDULED_OCCURRENCES, null)).toMutableMap()
        if (scheduled) {
            occurrences[alarm.id] = ScheduledStudyOccurrence(triggerAt, studyAlarmTimeRule(alarm, TimeZone.getDefault()))
        } else {
            occurrences.remove(alarm.id)
        }
        // Receiver may exit immediately: persist the occurrence before its process can be reclaimed.
        p.edit().putString(KEY_SCHEDULED_OCCURRENCES, encodeStudyOccurrences(occurrences)).commit()
    }

    /** Stops the currently ringing alarm and schedules a one-shot snooze alarm with the same sound. */
    fun scheduleSnooze(context: Context, minutes: Int = snoozeMinutes(context)) {
        val p = prefs(context)
        val label = p.getString(KEY_LAST_LABEL, "").orEmpty()
        val soundKey = p.getString(KEY_LAST_SOUND, null) ?: StudySounds.selectedKey(context)
        val ringtoneUri = p.getString(KEY_LAST_RINGTONE, null)
            ?: StudySounds.ringtoneUri(context)?.toString()
        val vibrate = p.getBoolean(KEY_LAST_VIBRATE, defaultVibrate(context))
        stopRinging(context)
        val triggerAt = computeDelayedTriggerMillis(
            nowMillis = System.currentTimeMillis(),
            delayMillis = minutes.coerceAtLeast(1) * 60_000L,
        )
        scheduleExact(
            context = context,
            triggerAtMillis = triggerAt,
            operation = alarmPendingIntent(
                context = context,
                requestCode = REQUEST_CODE_SNOOZE,
                oneShot = true,
                isTest = false,
                alarmId = -1,
                label = label,
                soundKey = soundKey,
                ringtoneUri = ringtoneUri,
                vibrate = vibrate,
            ),
        )
    }

    /** Schedules a one-shot test alarm so the student can lock the phone and verify ringing. */
    fun scheduleTestAlarm(context: Context, delaySeconds: Int = 10) {
        val triggerAt = computeDelayedTriggerMillis(
            nowMillis = System.currentTimeMillis(),
            delayMillis = delaySeconds * 1_000L,
        )
        scheduleExact(
            context = context,
            triggerAtMillis = triggerAt,
            operation = alarmPendingIntent(
                context = context,
                requestCode = REQUEST_CODE_TEST,
                oneShot = true,
                isTest = true,
                alarmId = -1,
                label = "تجربة منبّه المذاكرة",
                soundKey = StudySounds.selectedKey(context),
                ringtoneUri = StudySounds.ringtoneUri(context)?.toString(),
                vibrate = defaultVibrate(context),
            ),
        )
    }

    fun cancel(context: Context) {
        val manager = alarmManager(context)
        val p = prefs(context)
        val tracked = p.getStringSet(KEY_SCHEDULED_IDS, emptySet()).orEmpty()
        for (idStr in tracked) {
            val id = idStr.toIntOrNull() ?: continue
            runCatching {
                manager.cancel(
                    alarmPendingIntent(context, requestCodeForAlarm(id), oneShot = false, isTest = false, alarmId = id),
                )
            }
        }
        try {
            manager.cancel(alarmPendingIntent(context, REQUEST_CODE_DAILY, oneShot = false, isTest = false))
            manager.cancel(alarmPendingIntent(context, REQUEST_CODE_SNOOZE, oneShot = true, isTest = false))
            manager.cancel(alarmPendingIntent(context, REQUEST_CODE_TEST, oneShot = true, isTest = true))
        } catch (_: Exception) {
            // Already cancelled.
        }
        p.edit().remove(KEY_SCHEDULED_IDS).remove(KEY_SCHEDULED_OCCURRENCES).commit()
        stopRinging(context)
    }

    /** Stops the active alarm service, dismisses its notification, and closes the lock-screen UI. */
    fun stopRinging(context: Context) {
        val appContext = context.applicationContext
        try {
            appContext.stopService(Intent(appContext, StudyAlarmService::class.java))
        } catch (_: Exception) {
            // Service not running.
        }
        try {
            (appContext.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager)
                .cancel(NOTIFICATION_ID)
        } catch (_: Exception) {
            // Nothing to dismiss.
        }
        StudyAlarmState.setRinging(false)
        AlarmWakeLock.release()
    }

    /** True when Android permits exact `setAlarmClock` alarms for this app. */
    fun canScheduleExactAlarms(context: Context): Boolean =
        if (Build.VERSION.SDK_INT >= 31) {
            try {
                alarmManager(context).canScheduleExactAlarms()
            } catch (_: Exception) {
                false
            }
        } else {
            true
        }

    /** True when the app is exempted from Doze / OEM background battery restrictions. */
    fun isIgnoringBatteryOptimizations(context: Context): Boolean =
        try {
            val pm = context.getSystemService(Context.POWER_SERVICE) as? PowerManager
            pm?.isIgnoringBatteryOptimizations(context.packageName) == true
        } catch (_: Exception) {
            true
        }

    /** True when Android allows launching the full-screen alarm screen over the lock screen. */
    fun canUseFullScreenIntent(context: Context): Boolean =
        if (Build.VERSION.SDK_INT >= 34) {
            try {
                context.getSystemService(NotificationManager::class.java)?.canUseFullScreenIntent() == true
            } catch (_: Exception) {
                false
            }
        } else {
            true
        }

    /** True when the phone's alarm audio stream volume is muted to 0. */
    fun isAlarmVolumeMuted(context: Context): Boolean =
        try {
            val am = context.getSystemService(Context.AUDIO_SERVICE) as? AudioManager
            am != null && am.getStreamVolume(AudioManager.STREAM_ALARM) == 0
        } catch (_: Exception) {
            false
        }

    fun openExactAlarmSettings(context: Context) {
        val intents = buildList {
            if (Build.VERSION.SDK_INT >= 31) {
                add(
                    Intent(
                        Settings.ACTION_REQUEST_SCHEDULE_EXACT_ALARM,
                        Uri.parse("package:${context.packageName}"),
                    ),
                )
            }
            add(
                Intent(
                    Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
                    Uri.parse("package:${context.packageName}"),
                ),
            )
        }
        launchFirstAvailable(context, intents)
    }

    fun openFullScreenIntentSettings(context: Context) {
        val intents = buildList {
            if (Build.VERSION.SDK_INT >= 34) {
                add(
                    Intent(
                        Settings.ACTION_MANAGE_APP_USE_FULL_SCREEN_INTENT,
                        Uri.parse("package:${context.packageName}"),
                    ),
                )
            }
            add(
                Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS)
                    .putExtra(Settings.EXTRA_APP_PACKAGE, context.packageName),
            )
            add(
                Intent(
                    Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
                    Uri.parse("package:${context.packageName}"),
                ),
            )
        }
        launchFirstAvailable(context, intents)
    }

    private fun launchFirstAvailable(context: Context, intents: List<Intent>) {
        for (intent in intents) {
            try {
                context.startActivity(intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
                return
            } catch (_: Exception) {
                // Try the next settings screen.
            }
        }
    }

    private fun scheduleExact(
        context: Context,
        triggerAtMillis: Long,
        operation: PendingIntent,
    ): Boolean {
        val manager = alarmManager(context)
        val showIntent = PendingIntent.getActivity(
            context,
            REQUEST_CODE_SHOW_APP,
            Intent(context, MainActivity::class.java)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
        if (canScheduleExactAlarms(context)) {
            try {
                // setAlarmClock wakes out of deep Doze at the exact instant and grants
                // Android 12–15 exemption to start StudyAlarmService from the background.
                manager.setAlarmClock(AlarmManager.AlarmClockInfo(triggerAtMillis, showIntent), operation)
                return true
            } catch (_: SecurityException) {
                // Fall through to exact/inexact below.
            } catch (_: Exception) {
                // Fall through.
            }
            try {
                manager.setExactAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, triggerAtMillis, operation)
                return true
            } catch (_: Exception) {
                // Fall through.
            }
        }
        try {
            manager.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, triggerAtMillis, operation)
            return true
        } catch (error: Exception) {
            android.util.Log.w("StudyReminder", "Android refused to schedule the study alarm", error)
            return false
        }
    }

    internal fun fire(
        context: Context,
        oneShot: Boolean,
        isTest: Boolean,
        alarmId: Int = -1,
        label: String? = null,
        soundKey: String? = null,
        ringtoneUri: String? = null,
        vibrate: Boolean? = null,
    ) {
        val appContext = context.applicationContext
        var resolvedLabel = label?.trim().orEmpty()
        var resolvedSoundKey = soundKey ?: StudySounds.selectedKey(appContext)
        var resolvedRingtoneUri = ringtoneUri
        var resolvedVibrate = vibrate ?: defaultVibrate(appContext)

        if (!oneShot && !isTest) {
            if (alarmId > 0) {
                val matched = alarms(appContext).firstOrNull { it.id == alarmId }
                if (matched == null || !matched.enabled) {
                    // Stale PendingIntent from a deleted/disabled alarm: ignore silently.
                    return
                }
                resolvedLabel = matched.label
                resolvedSoundKey = matched.soundKey ?: StudySounds.selectedKey(appContext)
                resolvedRingtoneUri = if (matched.soundKey != null) {
                    matched.ringtoneUri
                } else {
                    StudySounds.ringtoneUri(appContext)?.toString()
                }
                resolvedVibrate = matched.vibrate
                if (matched.daysOfWeek.isEmpty()) {
                    // One-shot alarm: disable it automatically once it fires.
                    setAlarmEnabled(appContext, matched.id, enabled = false)
                } else {
                    // Repeating weekday alarm: advance strictly past the current minute.
                    scheduleSingleAlarm(
                        context = appContext,
                        alarm = matched,
                        nowMillis = System.currentTimeMillis(),
                        minLeadMillis = EARLY_DELIVERY_GUARD_MS,
                    )
                }
            } else {
                // Legacy pre-Build-34 alarm delivery: re-arm all active alarms.
                scheduleAll(appContext)
            }
        }

        prefs(appContext).edit()
            .putString(KEY_LAST_LABEL, resolvedLabel)
            .putString(KEY_LAST_SOUND, resolvedSoundKey)
            .putString(KEY_LAST_RINGTONE, resolvedRingtoneUri)
            .putBoolean(KEY_LAST_VIBRATE, resolvedVibrate)
            .apply()

        // Hold the CPU awake across the BroadcastReceiver -> ForegroundService handoff.
        AlarmWakeLock.acquire(appContext, HANDOFF_WAKE_LOCK_MS)
        val serviceIntent = Intent(appContext, StudyAlarmService::class.java)
            .setAction(ACTION_ALARM)
            .putExtra(EXTRA_IS_TEST, isTest)
            .putExtra(EXTRA_ALARM_LABEL, resolvedLabel)
            .putExtra(EXTRA_SOUND_KEY, resolvedSoundKey)
            .putExtra(EXTRA_RINGTONE_URI, resolvedRingtoneUri)
            .putExtra(EXTRA_VIBRATE, resolvedVibrate)
        try {
            ContextCompat.startForegroundService(appContext, serviceIntent)
        } catch (_: Exception) {
            // Fallback when the OS blocks background foreground-service startup.
            AlarmWakeLock.release()
            postFallbackSoundNotification(
                context = appContext,
                isTest = isTest,
                label = resolvedLabel,
                soundKey = resolvedSoundKey,
                ringtoneUri = resolvedRingtoneUri,
                vibrate = resolvedVibrate,
            )
        }
    }

    /** Creates the PendingIntent that opens the full-screen lock-screen alarm UI. */
    internal fun alarmActivityPendingIntent(
        context: Context,
        isTest: Boolean,
        label: String = "",
        soundKey: String = StudySounds.selectedKey(context),
        ringtoneUri: String? = StudySounds.ringtoneUri(context)?.toString(),
    ): PendingIntent =
        PendingIntent.getActivity(
            context,
            REQUEST_CODE_ALARM_UI,
            Intent(context, StudyAlarmActivity::class.java)
                .putExtra(EXTRA_IS_TEST, isTest)
                .putExtra(EXTRA_ALARM_LABEL, label)
                .putExtra(EXTRA_SOUND_KEY, soundKey)
                .putExtra(EXTRA_RINGTONE_URI, ringtoneUri)
                .addFlags(
                    Intent.FLAG_ACTIVITY_NEW_TASK or
                        Intent.FLAG_ACTIVITY_CLEAR_TOP or
                        Intent.FLAG_ACTIVITY_SINGLE_TOP,
                ),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )

    /** Creates the PendingIntent that opens the main app and stops the alarm. */
    internal fun openAppPendingIntent(context: Context): PendingIntent =
        PendingIntent.getActivity(
            context,
            REQUEST_CODE_OPEN_APP,
            Intent(context, MainActivity::class.java)
                .putExtra(EXTRA_FROM_ALARM, true)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )

    internal fun stopPendingIntent(context: Context): PendingIntent =
        PendingIntent.getBroadcast(
            context,
            REQUEST_CODE_STOP,
            Intent(context, StudyReminderReceiver::class.java).setAction(ACTION_STOP),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )

    internal fun snoozePendingIntent(context: Context): PendingIntent =
        PendingIntent.getBroadcast(
            context,
            REQUEST_CODE_SNOOZE_ACTION,
            Intent(context, StudyReminderReceiver::class.java).setAction(ACTION_SNOOZE),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )

    private fun postFallbackSoundNotification(
        context: Context,
        isTest: Boolean,
        label: String,
        soundKey: String,
        ringtoneUri: String?,
        vibrate: Boolean,
    ) {
        val parsedUri = ringtoneUri?.let { Uri.parse(it) }
        val channelId = ensureFallbackChannel(context, soundKey, parsedUri, vibrate)
        val soundUri = StudySounds.soundUri(context, soundKey, parsedUri)
        val alarmUi = alarmActivityPendingIntent(context, isTest, label, soundKey, ringtoneUri)
        val snoozeMin = snoozeMinutes(context)
        val title = when {
            isTest -> "تجربة منبّه المذاكرة"
            label.isNotBlank() -> label
            else -> "حان وقت المذاكرة"
        }
        val notification = NotificationCompat.Builder(context, channelId)
            .setSmallIcon(android.R.drawable.ic_lock_idle_alarm)
            .setContentTitle(title)
            .setContentText("جلسة تركيز قصيرة اليوم تصنع فرقًا كبيرًا غدًا. افتح ShadowBooks وتابع.")
            .setCategory(NotificationCompat.CATEGORY_ALARM)
            .setPriority(NotificationCompat.PRIORITY_MAX)
            .setVisibility(NotificationCompat.VISIBILITY_PUBLIC)
            .setOngoing(true)
            .setAutoCancel(false)
            .setContentIntent(alarmUi)
            .setFullScreenIntent(alarmUi, true)
            .addAction(0, "إيقاف", stopPendingIntent(context))
            .addAction(0, "غفوة $snoozeMin د", snoozePendingIntent(context))
            .addAction(0, "فتح التطبيق", openAppPendingIntent(context))
            .apply {
                if (Build.VERSION.SDK_INT < 26) {
                    setSound(soundUri, AudioManager.STREAM_ALARM)
                    if (vibrate) setVibrate(longArrayOf(0, 900, 400, 900, 400, 900))
                }
            }
            .build()
        notification.flags = notification.flags or Notification.FLAG_INSISTENT
        try {
            (context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager)
                .notify(NOTIFICATION_ID, notification)
        } catch (_: Exception) {
            // Permission denied: stay silent rather than crashing.
        }
    }

    private fun ensureFallbackChannel(
        context: Context,
        key: String,
        customRingtoneUri: Uri?,
        vibrate: Boolean,
    ): String {
        val channelId = StudySounds.channelId(context, key, customRingtoneUri)
        if (Build.VERSION.SDK_INT >= 26) {
            val manager = context.getSystemService(NotificationManager::class.java)
            val alarmSound = StudySounds.soundUri(context, key, customRingtoneUri)
            val attributes = AudioAttributes.Builder()
                .setUsage(AudioAttributes.USAGE_ALARM)
                .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
                .build()
            val channel = NotificationChannel(
                channelId,
                "تذكير المذاكرة (منبّه احتياطي)",
                NotificationManager.IMPORTANCE_HIGH,
            ).apply {
                setSound(alarmSound, attributes)
                enableVibration(vibrate)
                if (vibrate) vibrationPattern = longArrayOf(0, 900, 400, 900, 400, 900)
                setBypassDnd(true)
                lockscreenVisibility = Notification.VISIBILITY_PUBLIC
            }
            manager?.createNotificationChannel(channel)
        }
        return channelId
    }

    private fun requestCodeForAlarm(id: Int): Int =
        REQUEST_CODE_ALARM_BASE + (id and 0x7FFF)

    private fun alarmPendingIntent(
        context: Context,
        requestCode: Int,
        oneShot: Boolean,
        isTest: Boolean,
        alarmId: Int = -1,
        label: String = "",
        soundKey: String? = null,
        ringtoneUri: String? = null,
        vibrate: Boolean = true,
    ): PendingIntent =
        PendingIntent.getBroadcast(
            context,
            requestCode,
            Intent(context, StudyReminderReceiver::class.java)
                .setAction(ACTION_ALARM)
                .putExtra(EXTRA_ONE_SHOT, oneShot)
                .putExtra(EXTRA_IS_TEST, isTest)
                .putExtra(EXTRA_ALARM_ID, alarmId)
                .putExtra(EXTRA_ALARM_LABEL, label)
                .putExtra(EXTRA_VIBRATE, vibrate)
                .apply {
                    if (soundKey != null) putExtra(EXTRA_SOUND_KEY, soundKey)
                    if (ringtoneUri != null) putExtra(EXTRA_RINGTONE_URI, ringtoneUri)
                },
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )

    private fun alarmManager(context: Context): AlarmManager =
        context.getSystemService(Context.ALARM_SERVICE) as AlarmManager

    private fun prefs(context: Context) =
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
}

/** Short-lived partial wake lock holding the CPU awake from receiver to service startup. */
internal object AlarmWakeLock {
    private val lock = Any()
    private var wakeLock: PowerManager.WakeLock? = null

    fun acquire(context: Context, timeoutMillis: Long) {
        synchronized(lock) {
            try {
                releaseLocked()
                val pm = context.getSystemService(Context.POWER_SERVICE) as? PowerManager ?: return
                val wl = pm.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "ShadowBooks:StudyAlarmHandoff")
                wl.setReferenceCounted(false)
                wl.acquire(timeoutMillis)
                wakeLock = wl
            } catch (_: Exception) {
                wakeLock = null
            }
        }
    }

    fun release() {
        synchronized(lock) { releaseLocked() }
    }

    private fun releaseLocked() {
        try {
            wakeLock?.let { if (it.isHeld) it.release() }
        } catch (_: Exception) {
            // Already released.
        }
        wakeLock = null
    }
}

/** In-process ringing state so [StudyAlarmActivity] closes automatically when stopped elsewhere. */
internal object StudyAlarmState {
    @Volatile
    var isRinging: Boolean = false
        private set

    private val stopListeners = CopyOnWriteArraySet<() -> Unit>()

    fun setRinging(ringing: Boolean) {
        isRinging = ringing
        if (!ringing) {
            for (listener in stopListeners) {
                try {
                    listener()
                } catch (_: Exception) {
                    // Ignore UI teardown races.
                }
            }
        }
    }

    fun addStopListener(listener: () -> Unit) {
        stopListeners += listener
    }

    fun removeStopListener(listener: () -> Unit) {
        stopListeners -= listener
    }
}

class StudyReminderReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent?) {
        when (intent?.action) {
            StudyReminder.ACTION_STOP -> StudyReminder.stopRinging(context)
            StudyReminder.ACTION_SNOOZE -> StudyReminder.scheduleSnooze(context)
            else -> StudyReminder.fire(
                context = context,
                oneShot = intent?.getBooleanExtra(StudyReminder.EXTRA_ONE_SHOT, false) == true,
                isTest = intent?.getBooleanExtra(StudyReminder.EXTRA_IS_TEST, false) == true,
                alarmId = intent?.getIntExtra(StudyReminder.EXTRA_ALARM_ID, -1) ?: -1,
                label = intent?.getStringExtra(StudyReminder.EXTRA_ALARM_LABEL),
                soundKey = if (intent?.hasExtra(StudyReminder.EXTRA_SOUND_KEY) == true) {
                    intent.getStringExtra(StudyReminder.EXTRA_SOUND_KEY)
                } else {
                    null
                },
                ringtoneUri = intent?.getStringExtra(StudyReminder.EXTRA_RINGTONE_URI),
                vibrate = if (intent?.hasExtra(StudyReminder.EXTRA_VIBRATE) == true) {
                    intent.getBooleanExtra(StudyReminder.EXTRA_VIBRATE, true)
                } else {
                    null
                },
            )
        }
    }
}

/** Re-arms all enabled reminders after a reboot, app update, time change, or exact-alarm grant. */
class ReminderBootReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent?) {
        val action = intent?.action ?: return
        val shouldReschedule = action == Intent.ACTION_BOOT_COMPLETED ||
            action == Intent.ACTION_MY_PACKAGE_REPLACED ||
            action == Intent.ACTION_TIME_CHANGED ||
            action == Intent.ACTION_TIMEZONE_CHANGED ||
            action == "android.intent.action.QUICKBOOT_POWERON" ||
            action == "com.htc.intent.action.QUICKBOOT_POWERON" ||
            (Build.VERSION.SDK_INT >= 31 && action == AlarmManager.ACTION_SCHEDULE_EXACT_ALARM_PERMISSION_STATE_CHANGED)
        if (shouldReschedule) {
            try {
                StudyReminder.scheduleAll(context, resetTimeRules =
                    action == Intent.ACTION_TIME_CHANGED || action == Intent.ACTION_TIMEZONE_CHANGED)
            } catch (_: Exception) {
                // Storage not yet unlocked or alarm refused; MainActivity also re-arms on launch.
            }
        }
    }
}
