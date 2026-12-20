package com.shadowbooks.reminder

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.media.AudioAttributes
import android.media.AudioFocusRequest
import android.media.AudioManager
import android.media.MediaPlayer
import android.media.RingtoneManager
import android.net.Uri
import android.os.Build
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.os.PowerManager
import android.os.SystemClock
import android.os.VibrationAttributes
import android.os.VibrationEffect
import android.os.Vibrator
import android.os.VibratorManager
import androidx.core.app.NotificationCompat
import java.io.File

/**
 * Foreground service (`mediaPlayback`) that holds a [PowerManager.PARTIAL_WAKE_LOCK],
 * loops the chosen study-reminder audio directly on [AudioAttributes.USAGE_ALARM]
 * (including bundled MP3s, store-downloaded alarm sounds under `audio/alarms/...`,
 * and device ringtones), supports gradual volume ramp-up and configurable auto-silence,
 * optionally vibrates, and displays the full-screen lock-screen alarm notification.
 */
class StudyAlarmService : Service() {
    companion object {
        private const val SERVICE_CHANNEL_ID = "study_reminder_alarm_service_v2"
        private const val MAX_WAKE_LOCK_MILLIS = 60 * 60 * 1000L
        private const val CRESCENDO_TICK_MS = 250L
        private const val CRESCENDO_START_VOL = 0.08f
        private val VIBRATION_PATTERN = longArrayOf(0, 800, 500, 800, 900)
    }

    private val handler = Handler(Looper.getMainLooper())
    private val autoStopRunnable = Runnable { stopSelf() }
    private var crescendoStartMs: Long = 0L
    private var crescendoDurationMs: Long = 0L
    private val crescendoRunnable = object : Runnable {
        override fun run() {
            val player = mediaPlayer ?: return
            val duration = crescendoDurationMs
            if (duration <= 0L) {
                runCatching { player.setVolume(1f, 1f) }
                return
            }
            val elapsed = (SystemClock.elapsedRealtime() - crescendoStartMs).coerceAtLeast(0L)
            val fraction = (elapsed.toFloat() / duration.toFloat()).coerceIn(0f, 1f)
            val vol = CRESCENDO_START_VOL + (1f - CRESCENDO_START_VOL) * fraction
            runCatching { player.setVolume(vol, vol) }
            if (fraction < 1f) {
                handler.postDelayed(this, CRESCENDO_TICK_MS)
            }
        }
    }

    private var mediaPlayer: MediaPlayer? = null
    private var serviceWakeLock: PowerManager.WakeLock? = null
    private var audioFocusRequest: AudioFocusRequest? = null
    private var vibrator: Vibrator? = null

    private val alarmAudioAttributes: AudioAttributes by lazy {
        AudioAttributes.Builder()
            .setUsage(AudioAttributes.USAGE_ALARM)
            .setContentType(AudioAttributes.CONTENT_TYPE_MUSIC)
            .build()
    }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.action == StudyReminder.ACTION_STOP) {
            stopSelf()
            return START_NOT_STICKY
        }

        val isTest = intent?.getBooleanExtra(StudyReminder.EXTRA_IS_TEST, false) == true
        val alarmLabel = intent?.getStringExtra(StudyReminder.EXTRA_ALARM_LABEL)?.trim().orEmpty()
        val soundKey = if (intent?.hasExtra(StudyReminder.EXTRA_SOUND_KEY) == true) {
            intent.getStringExtra(StudyReminder.EXTRA_SOUND_KEY).orEmpty()
        } else {
            StudySounds.selectedKey(this)
        }
        val ringtoneUriString = intent?.getStringExtra(StudyReminder.EXTRA_RINGTONE_URI)
            ?: StudySounds.ringtoneUri(this)?.toString()
        val vibrateEnabled = intent?.getBooleanExtra(
            StudyReminder.EXTRA_VIBRATE,
            StudyReminder.defaultVibrate(this),
        ) ?: StudyReminder.defaultVibrate(this)

        val silentAfterMin = StudyReminder.silentAfterMinutes(this)
        val autoStopMs = if (silentAfterMin > 0) silentAfterMin * 60_000L else 0L
        val crescendoSec = StudyReminder.crescendoSeconds(this)

        val notification = buildAlarmNotification(
            isTest = isTest,
            alarmLabel = alarmLabel,
            soundKey = soundKey,
            ringtoneUriString = ringtoneUriString,
        )
        if (Build.VERSION.SDK_INT >= 29) {
            startForeground(
                StudyReminder.NOTIFICATION_ID,
                notification,
                ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PLAYBACK,
            )
        } else {
            startForeground(StudyReminder.NOTIFICATION_ID, notification)
        }

        acquireServiceWakeLock(autoStopMs)
        AlarmWakeLock.release()
        StudyAlarmState.setRinging(true)

        startAlarmSound(
            soundKey = soundKey,
            customRingtoneUri = ringtoneUriString?.let { Uri.parse(it) },
            crescendoMs = crescendoSec * 1_000L,
        )
        stopVibration()
        if (vibrateEnabled) {
            startVibration()
        }

        handler.removeCallbacks(autoStopRunnable)
        if (autoStopMs > 0L) {
            handler.postDelayed(autoStopRunnable, autoStopMs)
        }
        return START_NOT_STICKY
    }

    override fun onDestroy() {
        handler.removeCallbacks(autoStopRunnable)
        handler.removeCallbacks(crescendoRunnable)
        stopAlarmSound()
        stopVibration()
        abandonAudioFocus()
        StudyAlarmState.setRinging(false)
        try {
            stopForeground(STOP_FOREGROUND_REMOVE)
        } catch (_: Exception) {
            // Already stopped.
        }
        releaseServiceWakeLock()
        AlarmWakeLock.release()
        super.onDestroy()
    }

    private fun buildAlarmNotification(
        isTest: Boolean,
        alarmLabel: String,
        soundKey: String,
        ringtoneUriString: String?,
    ): Notification {
        ensureSilentAlarmChannel()
        val parsedUri = ringtoneUriString?.let { Uri.parse(it) }
        val alarmUi = StudyReminder.alarmActivityPendingIntent(
            context = this,
            isTest = isTest,
            label = alarmLabel,
            soundKey = soundKey,
            ringtoneUri = ringtoneUriString,
        )
        val soundTitle = StudySounds.titleOf(this, soundKey, parsedUri)
        val snoozeMin = StudyReminder.snoozeMinutes(this)
        val title = when {
            isTest -> "تجربة منبّه المذاكرة"
            alarmLabel.isNotBlank() -> alarmLabel
            else -> "حان وقت المذاكرة"
        }
        return NotificationCompat.Builder(this, SERVICE_CHANNEL_ID)
            .setSmallIcon(android.R.drawable.ic_lock_idle_alarm)
            .setContentTitle(title)
            .setContentText("منبّه المذاكرة · $soundTitle")
            .setCategory(NotificationCompat.CATEGORY_ALARM)
            .setPriority(NotificationCompat.PRIORITY_MAX)
            .setVisibility(NotificationCompat.VISIBILITY_PUBLIC)
            .setOngoing(true)
            .setAutoCancel(false)
            .setSilent(true)
            .setForegroundServiceBehavior(NotificationCompat.FOREGROUND_SERVICE_IMMEDIATE)
            .setContentIntent(alarmUi)
            .setFullScreenIntent(alarmUi, true)
            .addAction(0, "إيقاف", StudyReminder.stopPendingIntent(this))
            .addAction(0, "غفوة $snoozeMin د", StudyReminder.snoozePendingIntent(this))
            .addAction(0, "فتح التطبيق", StudyReminder.openAppPendingIntent(this))
            .build()
    }

    private fun ensureSilentAlarmChannel() {
        if (Build.VERSION.SDK_INT < 26) return
        val manager = getSystemService(NotificationManager::class.java) ?: return
        val channel = NotificationChannel(
            SERVICE_CHANNEL_ID,
            "منبّه المذاكرة",
            NotificationManager.IMPORTANCE_HIGH,
        ).apply {
            description = "يعرض منبّه المذاكرة فوق شاشة القفل ويشغّل الصوت في وضع السكون."
            setSound(null, null)
            enableVibration(false)
            setBypassDnd(true)
            lockscreenVisibility = Notification.VISIBILITY_PUBLIC
            setShowBadge(true)
        }
        manager.createNotificationChannel(channel)
    }

    private fun startAlarmSound(
        soundKey: String,
        customRingtoneUri: Uri?,
        crescendoMs: Long,
    ) {
        StudySounds.stopPreview()
        stopAlarmSound()
        requestAudioFocus()
        crescendoDurationMs = crescendoMs
        val initialVol = if (crescendoMs > 0L) CRESCENDO_START_VOL else 1f

        val storeFile = StudySounds.localFileForKey(this, soundKey)
        if (storeFile != null && tryPlayFile(storeFile, initialVol)) {
            beginCrescendoIfNeeded()
            return
        }

        val rawId = StudySounds.rawResId(this, soundKey)
        if (rawId != 0 && tryPlayRawResource(rawId, initialVol)) {
            beginCrescendoIfNeeded()
            return
        }

        val candidateUris = buildList<Uri> {
            if (soundKey == StudySounds.SYSTEM_KEY) {
                (customRingtoneUri ?: StudySounds.ringtoneUri(this@StudyAlarmService))?.let(::add)
            }
            RingtoneManager.getDefaultUri(RingtoneManager.TYPE_ALARM)?.let(::add)
            RingtoneManager.getDefaultUri(RingtoneManager.TYPE_RINGTONE)?.let(::add)
            RingtoneManager.getDefaultUri(RingtoneManager.TYPE_NOTIFICATION)?.let(::add)
        }
        for (uri in candidateUris) {
            val isCustom = uri == customRingtoneUri || uri == StudySounds.ringtoneUri(this)
            if (tryPlayUri(uri, initialVol, allowFallbackOnError = isCustom)) {
                beginCrescendoIfNeeded()
                return
            }
        }
    }

    private fun beginCrescendoIfNeeded() {
        handler.removeCallbacks(crescendoRunnable)
        if (crescendoDurationMs > 0L) {
            crescendoStartMs = SystemClock.elapsedRealtime()
            handler.postDelayed(crescendoRunnable, CRESCENDO_TICK_MS)
        }
    }

    private fun tryPlayFile(file: File, initialVol: Float): Boolean {
        val player = MediaPlayer()
        return try {
            player.setAudioAttributes(alarmAudioAttributes)
            player.setWakeMode(applicationContext, PowerManager.PARTIAL_WAKE_LOCK)
            player.setDataSource(file.absolutePath)
            player.isLooping = true
            player.setVolume(initialVol, initialVol)
            player.setOnErrorListener { _, _, _ ->
                playDefaultFallbackUri()
                true
            }
            player.prepare()
            player.start()
            mediaPlayer = player
            true
        } catch (_: Exception) {
            safeRelease(player)
            false
        }
    }

    private fun tryPlayRawResource(resId: Int, initialVol: Float): Boolean {
        val player = MediaPlayer()
        return try {
            player.setAudioAttributes(alarmAudioAttributes)
            player.setWakeMode(applicationContext, PowerManager.PARTIAL_WAKE_LOCK)
            val afd = resources.openRawResourceFd(resId)
            try {
                player.setDataSource(afd.fileDescriptor, afd.startOffset, afd.length)
            } finally {
                afd.close()
            }
            player.isLooping = true
            player.setVolume(initialVol, initialVol)
            player.setOnErrorListener { _, _, _ ->
                playDefaultFallbackUri()
                true
            }
            player.prepare()
            player.start()
            mediaPlayer = player
            true
        } catch (_: Exception) {
            safeRelease(player)
            false
        }
    }

    private fun tryPlayUri(uri: Uri, initialVol: Float, allowFallbackOnError: Boolean): Boolean {
        val player = MediaPlayer()
        return try {
            player.setAudioAttributes(alarmAudioAttributes)
            player.setWakeMode(applicationContext, PowerManager.PARTIAL_WAKE_LOCK)
            player.setDataSource(this, uri)
            player.isLooping = true
            player.setVolume(initialVol, initialVol)
            player.setOnErrorListener { _, _, _ ->
                if (allowFallbackOnError) playDefaultFallbackUri()
                true
            }
            player.prepare()
            player.start()
            mediaPlayer = player
            true
        } catch (_: Exception) {
            safeRelease(player)
            false
        }
    }

    private fun playDefaultFallbackUri() {
        stopAlarmSound()
        val fallback = RingtoneManager.getDefaultUri(RingtoneManager.TYPE_ALARM)
            ?: RingtoneManager.getDefaultUri(RingtoneManager.TYPE_RINGTONE)
            ?: RingtoneManager.getDefaultUri(RingtoneManager.TYPE_NOTIFICATION)
            ?: return
        if (tryPlayUri(fallback, initialVol = 1f, allowFallbackOnError = false)) {
            crescendoDurationMs = 0L
        }
    }

    private fun stopAlarmSound() {
        handler.removeCallbacks(crescendoRunnable)
        val current = mediaPlayer ?: return
        mediaPlayer = null
        safeRelease(current)
    }

    private fun safeRelease(player: MediaPlayer) {
        try {
            if (player.isPlaying) player.stop()
        } catch (_: Exception) {
            // Already stopped.
        }
        try {
            player.release()
        } catch (_: Exception) {
            // Already released.
        }
    }

    private fun requestAudioFocus() {
        try {
            val am = getSystemService(Context.AUDIO_SERVICE) as? AudioManager ?: return
            if (Build.VERSION.SDK_INT >= 26) {
                val request = AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN_TRANSIENT)
                    .setAudioAttributes(alarmAudioAttributes)
                    .setWillPauseWhenDucked(false)
                    .build()
                audioFocusRequest = request
                am.requestAudioFocus(request)
            } else {
                @Suppress("DEPRECATION")
                am.requestAudioFocus(null, AudioManager.STREAM_ALARM, AudioManager.AUDIOFOCUS_GAIN_TRANSIENT)
            }
        } catch (_: Exception) {
            // Proceed to play even if audio focus call fails.
        }
    }

    private fun abandonAudioFocus() {
        try {
            val am = getSystemService(Context.AUDIO_SERVICE) as? AudioManager ?: return
            if (Build.VERSION.SDK_INT >= 26) {
                audioFocusRequest?.let { am.abandonAudioFocusRequest(it) }
                audioFocusRequest = null
            } else {
                @Suppress("DEPRECATION")
                am.abandonAudioFocus(null)
            }
        } catch (_: Exception) {
            // Ignore.
        }
    }

    private fun startVibration() {
        try {
            val v = if (Build.VERSION.SDK_INT >= 31) {
                (getSystemService(Context.VIBRATOR_MANAGER_SERVICE) as? VibratorManager)?.defaultVibrator
            } else {
                @Suppress("DEPRECATION")
                getSystemService(Context.VIBRATOR_SERVICE) as? Vibrator
            } ?: return
            if (!v.hasVibrator()) return
            vibrator = v
            when {
                Build.VERSION.SDK_INT >= 33 -> {
                    val effect = VibrationEffect.createWaveform(VIBRATION_PATTERN, 0)
                    val attrs = VibrationAttributes.Builder()
                        .setUsage(VibrationAttributes.USAGE_ALARM)
                        .build()
                    v.vibrate(effect, attrs)
                }
                Build.VERSION.SDK_INT >= 26 -> {
                    @Suppress("DEPRECATION")
                    v.vibrate(VibrationEffect.createWaveform(VIBRATION_PATTERN, 0), alarmAudioAttributes)
                }
                else -> {
                    @Suppress("DEPRECATION")
                    v.vibrate(VIBRATION_PATTERN, 0, alarmAudioAttributes)
                }
            }
        } catch (_: Exception) {
            // Ignore devices where vibration is unavailable or restricted.
        }
    }

    private fun stopVibration() {
        try {
            vibrator?.cancel()
        } catch (_: Exception) {
            // Ignore.
        }
        vibrator = null
    }

    private fun acquireServiceWakeLock(autoStopMs: Long) {
        try {
            releaseServiceWakeLock()
            val pm = getSystemService(Context.POWER_SERVICE) as? PowerManager ?: return
            val wl = pm.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "ShadowBooks:StudyAlarmRinging")
            wl.setReferenceCounted(false)
            val lockMs = if (autoStopMs > 0L) {
                (autoStopMs + 30_000L).coerceAtMost(MAX_WAKE_LOCK_MILLIS)
            } else {
                MAX_WAKE_LOCK_MILLIS
            }
            wl.acquire(lockMs)
            serviceWakeLock = wl
        } catch (_: Exception) {
            serviceWakeLock = null
        }
    }

    private fun releaseServiceWakeLock() {
        try {
            serviceWakeLock?.let { if (it.isHeld) it.release() }
        } catch (_: Exception) {
            // Already released.
        }
        serviceWakeLock = null
    }
}
