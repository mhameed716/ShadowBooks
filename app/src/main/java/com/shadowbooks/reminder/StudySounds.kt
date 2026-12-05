package com.shadowbooks.reminder

import android.content.Context
import android.media.AudioAttributes
import android.media.MediaPlayer
import android.media.RingtoneManager
import android.net.Uri
import android.os.Handler
import android.os.Looper
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.shadowbooks.store.StoreContent
import com.shadowbooks.store.StoreEntry
import java.io.File

/**
 * One choice in the study-reminder sound list. [resName] is the file name in
 * res/raw without its extension; an empty name means the phone's alarm sound.
 */
data class StudySound(val resName: String, val title: String)

/**
 * Alarm sounds available for study reminders:
 * 1. The phone's default alarm sound (`""`).
 * 2. Bundled motivational MP3 files in `res/raw` (`study_sound_1` … `study_sound_4`).
 * 3. Extensible store-downloaded sounds under `audio/alarms/...` (`"store:<dest>"`),
 *    which appear automatically in the sound picker with a download button whenever
 *    added to the store catalog — no APK update required.
 * 4. Any ringtone picked from the phone (`SYSTEM_KEY`).
 */
object StudySounds {
    private const val PREFS = "study_reminder"
    private const val KEY_SOUND = "sound"
    private const val KEY_RINGTONE_URI = "ringtone_uri"

    /** Choice that opens the phone's own ringtone list. */
    const val SYSTEM_KEY = "system_ringtone"

    /** Prefix for alarm sounds downloaded from the in-app store (`audio/alarms/...`). */
    const val STORE_PREFIX = "store:"

    private const val PREVIEW_MILLIS = 10_000L

    /** Built-in choices (default alarm + 4 bundled clips + phone ringtone picker). */
    val options: List<StudySound> = listOf(
        StudySound("", "منبّه الهاتف"),
        StudySound("study_sound_1", "قم للطموح"),
        StudySound("study_sound_2", "ماذا يقف في طريق نجاحك"),
        StudySound("study_sound_3", "إذا لم تنهض اليوم فلن تنجح"),
        StudySound("study_sound_4", "ولا حدا رح يعطيك الحياة التي ترغبها"),
        StudySound(SYSTEM_KEY, "نغمة من هاتفك"),
    )

    /** Built-in alarm clips excluding the system ringtone picker row. */
    val builtInSounds: List<StudySound> = options.filterNot { it.resName == SYSTEM_KEY }

    /** Currently previewing sound key so Compose rows show an active stop button. */
    var previewingKey by mutableStateOf<String?>(null)
        private set

    private var preview: MediaPlayer? = null
    private val handler: Handler by lazy { Handler(Looper.getMainLooper()) }
    private val stopPreviewRunnable = Runnable { stopPreview() }

    fun storeKey(dest: String): String = STORE_PREFIX + dest

    fun storeDestOrNull(key: String): String? =
        if (key.startsWith(STORE_PREFIX)) {
            key.removePrefix(STORE_PREFIX).takeIf { StoreContent.isAlarmSoundDest(it) }
        } else {
            null
        }

    fun localFileForKey(context: Context, key: String): File? {
        val dest = storeDestOrNull(key) ?: return null
        val file = StoreContent.localFile(context, dest)
        return file.takeIf { it.isFile && it.length() > 0L }
    }

    /** Already-downloaded store alarm sounds, sorted by Arabic/display title. */
    fun downloadedStoreSounds(context: Context): List<StoreEntry> =
        StoreContent.downloadedEntries(context)
            .filter(StoreEntry::isAlarmSound)
            .sortedBy { it.soundTitle.ifBlank { StoreContent.defaultAlarmSoundTitle(it.dest) } }

    /** Store alarm sounds from [catalog] that are not installed yet or have a newer version. */
    fun downloadableStoreSounds(context: Context, catalog: List<StoreEntry>): List<StoreEntry> =
        catalog
            .distinctBy(StoreEntry::dest)
            .filter { entry ->
                entry.isAlarmSound &&
                    (!StoreContent.hasLocalFile(context, entry.dest) || StoreContent.hasUpdate(context, entry))
            }
            .sortedBy { it.soundTitle.ifBlank { StoreContent.defaultAlarmSoundTitle(it.dest) } }

    fun selectedKey(context: Context): String =
        prefs(context).getString(KEY_SOUND, "") ?: ""

    fun setSelected(context: Context, key: String) {
        prefs(context).edit().putString(KEY_SOUND, key).apply()
    }

    fun titleOf(context: Context, key: String, customRingtoneUri: Uri? = null): String {
        if (key == SYSTEM_KEY) {
            val chosen = customRingtoneUri ?: ringtoneUri(context)
            return if (chosen == null) {
                "نغمة من هاتفك"
            } else {
                runCatching { RingtoneManager.getRingtone(context, chosen)?.getTitle(context) }
                    .getOrNull()
                    ?.takeIf { it.isNotBlank() }
                    ?: "نغمة من هاتفك"
            }
        }
        val storeDest = storeDestOrNull(key)
        if (storeDest != null) {
            val fromCatalog = StoreContent.cachedCatalog(context)
                .firstOrNull { it.dest == storeDest }
                ?.soundTitle
                ?.takeIf { it.isNotBlank() }
            return fromCatalog ?: StoreContent.defaultAlarmSoundTitle(storeDest)
        }
        return options.firstOrNull { it.resName == key }?.title ?: options.first().title
    }

    /** The default ringtone the student picked from the phone, or null before a choice. */
    fun ringtoneUri(context: Context): Uri? =
        prefs(context).getString(KEY_RINGTONE_URI, null)?.let { Uri.parse(it) }

    fun setRingtoneUri(context: Context, uri: Uri) {
        prefs(context).edit().putString(KEY_RINGTONE_URI, uri.toString()).apply()
    }

    /** Notification channels are keyed by sound, because Android fixes a channel's sound once created. */
    fun channelId(context: Context, key: String, customRingtoneUri: Uri? = null): String = when {
        key == SYSTEM_KEY -> {
            val uri = customRingtoneUri ?: ringtoneUri(context)
            "study_reminder_ringtone_" + (uri?.toString()?.hashCode() ?: 0)
        }
        storeDestOrNull(key) != null -> "study_reminder_store_" + key.hashCode()
        key.isBlank() -> "study_reminder_alarm"
        else -> "study_reminder_$key"
    }

    /** Returns the bundled res/raw resource id for [key], or 0 when absent/store/system. */
    fun rawResId(context: Context, key: String): Int {
        if (key.isBlank() || key == SYSTEM_KEY || storeDestOrNull(key) != null) return 0
        return context.resources.getIdentifier(key, "raw", context.packageName)
    }

    /** The sound to ring for [key]: downloaded file, bundled res/raw, system ringtone, or default alarm. */
    fun soundUri(context: Context, key: String, customRingtoneUri: Uri? = null): Uri? {
        if (key == SYSTEM_KEY) {
            (customRingtoneUri ?: ringtoneUri(context))?.let { return it }
        } else {
            localFileForKey(context, key)?.let { return Uri.fromFile(it) }
            val resId = rawResId(context, key)
            if (resId != 0) return Uri.parse("android.resource://${context.packageName}/$resId")
        }
        return RingtoneManager.getDefaultUri(RingtoneManager.TYPE_ALARM)
            ?: RingtoneManager.getDefaultUri(RingtoneManager.TYPE_RINGTONE)
            ?: RingtoneManager.getDefaultUri(RingtoneManager.TYPE_NOTIFICATION)
    }

    /** Toggles preview playback for [key]. */
    fun togglePreview(context: Context, key: String, customRingtoneUri: Uri? = null) {
        if (previewingKey == key && preview != null) {
            stopPreview()
        } else {
            playPreview(context, key, customRingtoneUri)
        }
    }

    /** Plays a short preview of [key] on the alarm stream so the student can hear it before choosing. */
    fun playPreview(context: Context, key: String, customRingtoneUri: Uri? = null) {
        stopPreview()
        val localFile = localFileForKey(context, key)
        val uri = if (localFile == null) soundUri(context, key, customRingtoneUri) else null
        if (localFile == null && uri == null) return
        try {
            val player = MediaPlayer().apply {
                setAudioAttributes(
                    AudioAttributes.Builder()
                        .setUsage(AudioAttributes.USAGE_ALARM)
                        .setContentType(AudioAttributes.CONTENT_TYPE_MUSIC)
                        .build(),
                )
                if (localFile != null) {
                    setDataSource(localFile.absolutePath)
                } else {
                    setDataSource(context, checkNotNull(uri))
                }
                setOnCompletionListener { stopPreview() }
                setOnErrorListener { _, _, _ ->
                    stopPreview()
                    true
                }
                prepare()
                start()
            }
            preview = player
            previewingKey = key
            handler.postDelayed(stopPreviewRunnable, PREVIEW_MILLIS)
        } catch (_: Exception) {
            stopPreview()
        }
    }

    fun stopPreview() {
        handler.removeCallbacks(stopPreviewRunnable)
        previewingKey = null
        try {
            preview?.stop()
        } catch (_: Exception) {
            // Already stopped.
        }
        try {
            preview?.release()
        } catch (_: Exception) {
            // Already released.
        }
        preview = null
    }

    private fun prefs(context: Context) =
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
}
