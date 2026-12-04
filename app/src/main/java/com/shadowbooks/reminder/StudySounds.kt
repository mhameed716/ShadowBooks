package com.shadowbooks.reminder

import android.content.Context
import android.media.AudioAttributes
import android.media.MediaPlayer
import android.media.RingtoneManager
import android.net.Uri
import android.os.Handler
import android.os.Looper

/**
 * One choice in the study-reminder sound list. [resName] is the file name in
 * res/raw without its extension; an empty name means the phone's alarm sound.
 */
data class StudySound(val resName: String, val title: String)

/**
 * The sounds a student can pick for the daily study reminder. The audio files
 * are bundled in res/raw as study_sound_1 … study_sound_4 (and the fifth choice
 * opens the phone's own ringtone picker). If a file is missing,
 * that choice quietly uses the phone's alarm sound, so the app always works.
 */
object StudySounds {
    private const val PREFS = "study_reminder"
    private const val KEY_SOUND = "sound"
    private const val KEY_RINGTONE_URI = "ringtone_uri"
    /** Choice that opens the phone's own ringtone list. */
    const val SYSTEM_KEY = "system_ringtone"
    private const val PREVIEW_MILLIS = 6_000L

    /** The first entry is the phone's own alarm sound and stays available. */
    val options: List<StudySound> = listOf(
        StudySound("", "منبّه الهاتف"),
        StudySound("study_sound_1", "قم للطموح"),
        StudySound("study_sound_2", "ماذا يقف في طريق نجاحك"),
        StudySound("study_sound_3", "اذا لم تنهض اليوم فلن تنجح"),
        StudySound("study_sound_4", "ولا حدا رح يعطيك الحياه التي ترغبها"),
        StudySound(SYSTEM_KEY, "نغمة من هاتفك"),
    )

    private var preview: MediaPlayer? = null
    private val handler = Handler(Looper.getMainLooper())
    private val stopPreviewRunnable = Runnable { stopPreview() }

    fun selectedKey(context: Context): String =
        prefs(context).getString(KEY_SOUND, "") ?: ""

    fun setSelected(context: Context, key: String) {
        prefs(context).edit().putString(KEY_SOUND, key).apply()
    }

    fun titleOf(context: Context, key: String): String {
        if (key == SYSTEM_KEY) {
            val chosen = ringtoneUri(context)
            return if (chosen == null) "نغمة من هاتفك" else {
                RingtoneManager.getRingtone(context, chosen)?.getTitle(context) ?: "نغمة من هاتفك"
            }
        }
        return options.firstOrNull { it.resName == key }?.title ?: options.first().title
    }

    /** The ringtone the student picked from the phone, or null before a choice. */
    fun ringtoneUri(context: Context): Uri? =
        prefs(context).getString(KEY_RINGTONE_URI, null)?.let { Uri.parse(it) }

    fun setRingtoneUri(context: Context, uri: Uri) {
        prefs(context).edit().putString(KEY_RINGTONE_URI, uri.toString()).apply()
    }

    /** Notification channels are keyed by sound, because Android fixes a channel's sound once created. */
    fun channelId(context: Context, key: String): String = when {
        key == SYSTEM_KEY -> "study_reminder_ringtone_" + (ringtoneUri(context)?.toString()?.hashCode() ?: 0)
        key.isBlank() -> "study_reminder_alarm"
        else -> "study_reminder_$key"
    }

    /** Returns the bundled res/raw resource id for [key], or 0 when absent/system. */
    fun rawResId(context: Context, key: String): Int {
        if (key.isBlank() || key == SYSTEM_KEY) return 0
        return context.resources.getIdentifier(key, "raw", context.packageName)
    }

    /** The sound to ring for [key]: the bundled file, or the phone's alarm if the file is absent. */
    fun soundUri(context: Context, key: String): Uri? {
        if (key == SYSTEM_KEY) {
            ringtoneUri(context)?.let { return it }
        } else {
            val resId = rawResId(context, key)
            if (resId != 0) return Uri.parse("android.resource://${context.packageName}/$resId")
        }
        return RingtoneManager.getDefaultUri(RingtoneManager.TYPE_ALARM)
            ?: RingtoneManager.getDefaultUri(RingtoneManager.TYPE_NOTIFICATION)
    }

    /** Plays a few seconds of [key] so the student can hear it before choosing. */
    fun playPreview(context: Context, key: String) {
        stopPreview()
        val uri = soundUri(context, key) ?: return
        try {
            preview = MediaPlayer().apply {
                setAudioAttributes(
                    AudioAttributes.Builder()
                        .setUsage(AudioAttributes.USAGE_ALARM)
                        .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
                        .build(),
                )
                setDataSource(context, uri)
                setOnCompletionListener { stopPreview() }
                prepare()
                start()
            }
            handler.postDelayed(stopPreviewRunnable, PREVIEW_MILLIS)
        } catch (e: Exception) {
            stopPreview()
        }
    }

    fun stopPreview() {
        handler.removeCallbacks(stopPreviewRunnable)
        try {
            preview?.stop()
        } catch (e: Exception) {
            // Already stopped.
        }
        preview?.release()
        preview = null
    }

    private fun prefs(context: Context) =
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
}
