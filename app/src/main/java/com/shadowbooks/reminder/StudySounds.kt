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
 * are bundled in res/raw as study_sound_1 … study_sound_5. If a file is missing,
 * that choice quietly uses the phone's alarm sound, so the app always works.
 */
object StudySounds {
    private const val PREFS = "study_reminder"
    private const val KEY_SOUND = "sound"
    private const val PREVIEW_MILLIS = 6_000L

    /** The first entry is the phone's own alarm sound and stays available. */
    val options: List<StudySound> = listOf(
        StudySound("", "منبّه الهاتف"),
        // Titles below are placeholders; replace them with the final names.
        StudySound("study_sound_1", "الصوت الأول"),
        StudySound("study_sound_2", "الصوت الثاني"),
        StudySound("study_sound_3", "الصوت الثالث"),
        StudySound("study_sound_4", "الصوت الرابع"),
        StudySound("study_sound_5", "الصوت الخامس"),
    )

    private var preview: MediaPlayer? = null
    private val handler = Handler(Looper.getMainLooper())
    private val stopPreviewRunnable = Runnable { stopPreview() }

    fun selectedKey(context: Context): String =
        prefs(context).getString(KEY_SOUND, "") ?: ""

    fun setSelected(context: Context, key: String) {
        prefs(context).edit().putString(KEY_SOUND, key).apply()
    }

    fun titleOf(key: String): String =
        options.firstOrNull { it.resName == key }?.title ?: options.first().title

    /** Notification channels are keyed by sound, because Android fixes a channel's sound once created. */
    fun channelId(key: String): String =
        if (key.isBlank()) "study_reminder_alarm" else "study_reminder_$key"

    /** The sound to ring for [key]: the bundled file, or the phone's alarm if the file is absent. */
    fun soundUri(context: Context, key: String): Uri? {
        if (key.isNotBlank()) {
            val resId = context.resources.getIdentifier(key, "raw", context.packageName)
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
