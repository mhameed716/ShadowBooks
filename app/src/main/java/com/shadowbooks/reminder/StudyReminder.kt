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
import androidx.core.app.NotificationCompat
import androidx.core.content.ContextCompat
import com.shadowbooks.MainActivity
import java.util.Calendar
import java.util.TimeZone
import java.util.concurrent.CopyOnWriteArraySet

/**
 * Daily "حان وقت المذاكرة" alarm clock.
 *
 * Uses [AlarmManager.setAlarmClock] when exact alarms are allowed so Android wakes
 * the phone directly out of deep Doze / sleep mode at the exact minute, then hands off
 * under a [PowerManager.PARTIAL_WAKE_LOCK] to [StudyAlarmService] (a `mediaPlayback`
 * foreground service) so the chosen MP3 loops on `USAGE_ALARM` even after the user
 * exits the app or turns the screen off.
 */
object StudyReminder {
    private const val PREFS = "study_reminder"
    internal const val NOTIFICATION_ID = 77
    private const val REQUEST_CODE_DAILY = 7701
    private const val REQUEST_CODE_SNOOZE = 7702
    private const val REQUEST_CODE_TEST = 7703
    private const val REQUEST_CODE_SHOW_APP = 7704
    private const val REQUEST_CODE_OPEN_APP = 7705
    private const val REQUEST_CODE_STOP = 7706
    private const val REQUEST_CODE_SNOOZE_ACTION = 7707
    private const val REQUEST_CODE_ALARM_UI = 7708

    const val SNOOZE_MINUTES = 5
    const val ACTION_ALARM = "com.shadowbooks.reminder.ALARM"
    const val ACTION_STOP = "com.shadowbooks.reminder.STOP"
    const val ACTION_SNOOZE = "com.shadowbooks.reminder.SNOOZE"
    const val EXTRA_ONE_SHOT = "com.shadowbooks.reminder.ONE_SHOT"
    const val EXTRA_IS_TEST = "com.shadowbooks.reminder.IS_TEST"
    const val EXTRA_FROM_ALARM = "com.shadowbooks.reminder.FROM_ALARM"

    private const val EARLY_DELIVERY_GUARD_MS = 60_000L
    private const val HANDOFF_WAKE_LOCK_MS = 20_000L

    /** Settings display: 12-hour clock with ص/م, like every clock on the phone. */
    fun formatTime(hour: Int, minute: Int): String {
        val suffix = if (hour < 12) "ص" else "م"
        val h12 = ((hour + 11) % 12) + 1
        return "%d:%02d %s".format(h12, minute, suffix)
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
    ): Long {
        val trigger = Calendar.getInstance(timeZone).apply {
            timeInMillis = nowMillis
            set(Calendar.HOUR_OF_DAY, hour)
            set(Calendar.MINUTE, minute)
            set(Calendar.SECOND, 0)
            set(Calendar.MILLISECOND, 0)
            while (timeInMillis <= nowMillis + minLeadMillis) {
                add(Calendar.DAY_OF_YEAR, 1)
            }
        }
        return trigger.timeInMillis
    }

    /** Pure calculation for snooze / quick test alarms. */
    internal fun computeDelayedTriggerMillis(nowMillis: Long, delayMillis: Long): Long =
        nowMillis + delayMillis.coerceAtLeast(1_000L)

    fun isEnabled(context: Context): Boolean =
        prefs(context).getBoolean("enabled", false)

    fun hour(context: Context): Int = prefs(context).getInt("hour", 19)

    fun minute(context: Context): Int = prefs(context).getInt("minute", 0)

    fun setEnabled(context: Context, enabled: Boolean) {
        prefs(context).edit().putBoolean("enabled", enabled).apply()
        if (enabled) scheduleNext(context) else cancel(context)
    }

    fun setTime(context: Context, hour: Int, minute: Int) {
        prefs(context).edit().putInt("hour", hour).putInt("minute", minute).apply()
        if (isEnabled(context)) scheduleNext(context)
    }

    fun scheduleNext(context: Context) {
        scheduleNextInternal(context, minLeadMillis = 0L)
    }

    private fun scheduleNextAfterFire(context: Context) {
        scheduleNextInternal(context, minLeadMillis = EARLY_DELIVERY_GUARD_MS)
    }

    private fun scheduleNextInternal(context: Context, minLeadMillis: Long) {
        if (!isEnabled(context)) return
        val triggerAt = computeNextTriggerMillis(
            hour = hour(context),
            minute = minute(context),
            nowMillis = System.currentTimeMillis(),
            minLeadMillis = minLeadMillis,
        )
        scheduleExact(
            context = context,
            triggerAtMillis = triggerAt,
            operation = alarmPendingIntent(context, REQUEST_CODE_DAILY, oneShot = false, isTest = false),
        )
    }

    /** Stops the currently ringing alarm and schedules a one-shot snooze alarm. */
    fun scheduleSnooze(context: Context, minutes: Int = SNOOZE_MINUTES) {
        stopRinging(context)
        val triggerAt = computeDelayedTriggerMillis(
            nowMillis = System.currentTimeMillis(),
            delayMillis = minutes * 60_000L,
        )
        scheduleExact(
            context = context,
            triggerAtMillis = triggerAt,
            operation = alarmPendingIntent(context, REQUEST_CODE_SNOOZE, oneShot = true, isTest = false),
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
            operation = alarmPendingIntent(context, REQUEST_CODE_TEST, oneShot = true, isTest = true),
        )
    }

    fun cancel(context: Context) {
        val manager = alarmManager(context)
        try {
            manager.cancel(alarmPendingIntent(context, REQUEST_CODE_DAILY, oneShot = false, isTest = false))
            manager.cancel(alarmPendingIntent(context, REQUEST_CODE_SNOOZE, oneShot = true, isTest = false))
            manager.cancel(alarmPendingIntent(context, REQUEST_CODE_TEST, oneShot = true, isTest = true))
        } catch (_: Exception) {
            // Already cancelled.
        }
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
                Intent(
                    Settings.ACTION_APP_NOTIFICATION_SETTINGS,
                ).putExtra(Settings.EXTRA_APP_PACKAGE, context.packageName),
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
    ) {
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
                return
            } catch (_: SecurityException) {
                // Fall through to exact/inexact below.
            } catch (_: Exception) {
                // Fall through.
            }
            try {
                manager.setExactAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, triggerAtMillis, operation)
                return
            } catch (_: Exception) {
                // Fall through.
            }
        }
        try {
            manager.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, triggerAtMillis, operation)
        } catch (_: Exception) {
            // A refused alarm only silences the reminder; nothing else breaks.
        }
    }

    internal fun fire(context: Context, oneShot: Boolean, isTest: Boolean) {
        val appContext = context.applicationContext
        if (!oneShot) {
            scheduleNextAfterFire(appContext)
        }
        // Hold the CPU awake across the BroadcastReceiver -> ForegroundService handoff.
        AlarmWakeLock.acquire(appContext, HANDOFF_WAKE_LOCK_MS)
        val serviceIntent = Intent(appContext, StudyAlarmService::class.java)
            .setAction(ACTION_ALARM)
            .putExtra(EXTRA_IS_TEST, isTest)
        try {
            ContextCompat.startForegroundService(appContext, serviceIntent)
        } catch (_: Exception) {
            // Fallback when the OS blocks background foreground-service startup
            // (e.g. exact-alarm permission manually revoked on Android 12+).
            AlarmWakeLock.release()
            postFallbackSoundNotification(appContext, isTest)
        }
    }

    /** Creates the PendingIntent that opens the full-screen lock-screen alarm UI. */
    internal fun alarmActivityPendingIntent(context: Context, isTest: Boolean): PendingIntent =
        PendingIntent.getActivity(
            context,
            REQUEST_CODE_ALARM_UI,
            Intent(context, StudyAlarmActivity::class.java)
                .putExtra(EXTRA_IS_TEST, isTest)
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

    private fun postFallbackSoundNotification(context: Context, isTest: Boolean) {
        val key = StudySounds.selectedKey(context)
        val channelId = ensureFallbackChannel(context, key)
        val soundUri = StudySounds.soundUri(context, key)
        val alarmUi = alarmActivityPendingIntent(context, isTest)
        val title = if (isTest) "تجربة منبّه المذاكرة" else "حان وقت المذاكرة"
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
            .addAction(0, "غفوة $SNOOZE_MINUTES د", snoozePendingIntent(context))
            .addAction(0, "فتح التطبيق", openAppPendingIntent(context))
            .apply {
                if (Build.VERSION.SDK_INT < 26) {
                    setSound(soundUri, AudioManager.STREAM_ALARM)
                    setVibrate(longArrayOf(0, 900, 400, 900, 400, 900))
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

    private fun ensureFallbackChannel(context: Context, key: String): String {
        val channelId = StudySounds.channelId(context, key)
        if (Build.VERSION.SDK_INT >= 26) {
            val manager = context.getSystemService(NotificationManager::class.java)
            val alarmSound = StudySounds.soundUri(context, key)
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
                enableVibration(true)
                vibrationPattern = longArrayOf(0, 900, 400, 900, 400, 900)
                setBypassDnd(true)
                lockscreenVisibility = Notification.VISIBILITY_PUBLIC
            }
            manager?.createNotificationChannel(channel)
        }
        return channelId
    }

    private fun alarmPendingIntent(
        context: Context,
        requestCode: Int,
        oneShot: Boolean,
        isTest: Boolean,
    ): PendingIntent =
        PendingIntent.getBroadcast(
            context,
            requestCode,
            Intent(context, StudyReminderReceiver::class.java)
                .setAction(ACTION_ALARM)
                .putExtra(EXTRA_ONE_SHOT, oneShot)
                .putExtra(EXTRA_IS_TEST, isTest),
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
            )
        }
    }
}

/** Re-arms the daily reminder after a reboot, app update, time change, or exact-alarm grant. */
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
                StudyReminder.scheduleNext(context)
            } catch (_: Exception) {
                // Storage not yet unlocked or alarm refused; MainActivity also re-arms on launch.
            }
        }
    }
}
