package com.shadowbooks.ui.reader

import android.content.Context
import android.media.AudioAttributes
import android.media.MediaPlayer
import android.media.PlaybackParams
import android.os.Build
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.shadowbooks.data.Book
import com.shadowbooks.data.BookCatalog
import com.shadowbooks.store.StoreContent
import com.shadowbooks.store.StoreEntry
import java.io.File
import org.json.JSONObject

/**
 * «القراءة الآلية»: the whole book read aloud as one continuous file, with every
 * printed line carrying its own time window and its own box on the page.
 *
 * The sidecar (`assets/reader/quran-narration.json`) is produced by
 * `scripts/build_quran_narration.py` from the same page texts that were read
 * aloud, so the audio, the page boxes and the voice can never drift apart.
 */
internal data class NarrationLine(
    val startMs: Int,
    val endMs: Int,
    /** Normalised page box: left, top, right, bottom in 0..1. */
    val box: List<Float>,
)

internal data class NarrationPage(
    /** 1-based PDF page number, as printed in the timings file. */
    val pdfPage: Int,
    val startMs: Int,
    val endMs: Int,
    val lines: List<NarrationLine>,
) {
    /** Reader page index (the reader counts from zero). */
    val index: Int get() = pdfPage - 1

    fun lineAt(positionMs: Int): Int {
        val inside = lines.indexOfFirst { positionMs >= it.startMs && positionMs < it.endMs }
        if (inside >= 0) return inside
        return if (positionMs < (lines.firstOrNull()?.startMs ?: startMs)) 0 else lines.lastIndex
    }
}

internal class NarrationTimeline(
    /** Store destination the timings were built for. */
    val audioDest: String,
    val durationMs: Int,
    val pages: List<NarrationPage>,
) {
    private val byIndex: Map<Int, NarrationPage> = pages.associateBy(NarrationPage::index)

    fun page(index: Int): NarrationPage? = byIndex[index]

    fun pageAt(positionMs: Int): NarrationPage? =
        pages.firstOrNull { positionMs >= it.startMs && positionMs < it.endMs }
            ?: pages.lastOrNull { positionMs >= it.endMs }

    /** First narrated page at or after [index] (covers skip past a cover page). */
    fun firstFrom(index: Int): NarrationPage? =
        pages.firstOrNull { it.index >= index } ?: pages.lastOrNull()

    companion object {
        const val ASSET = "reader/quran-narration.json"

        fun load(context: Context): NarrationTimeline? = runCatching {
            val text = context.assets.open(ASSET).bufferedReader(Charsets.UTF_8).use { it.readText() }
            val array = JSONObject(text).optJSONArray("pages") ?: return@runCatching null
            val pages = buildList {
                for (index in 0 until array.length()) {
                    val item = array.optJSONObject(index) ?: continue
                    val linesArray = item.optJSONArray("lines") ?: continue
                    val lines = buildList {
                        for (line in 0 until linesArray.length()) {
                            val entry = linesArray.optJSONObject(line) ?: continue
                            val box = entry.optJSONArray("box") ?: continue
                            if (box.length() < 4) continue
                            add(
                                NarrationLine(
                                    startMs = entry.optInt("startMs"),
                                    endMs = entry.optInt("endMs"),
                                    box = (0 until 4).map { at -> box.optDouble(at, 0.0).toFloat() },
                                ),
                            )
                        }
                    }
                    if (lines.isEmpty()) continue
                    add(
                        NarrationPage(
                            pdfPage = item.optInt("pdfPage"),
                            startMs = item.optInt("startMs"),
                            endMs = item.optInt("endMs"),
                            lines = lines,
                        ),
                    )
                }
            }
            if (pages.isEmpty()) {
                null
            } else {
                NarrationTimeline(
                    audioDest = JSONObject(text).optString("audioDest"),
                    durationMs = JSONObject(text).optInt("audioDurationMs"),
                    pages = pages.sortedBy(NarrationPage::pdfPage),
                )
            }
        }.getOrNull()
    }
}

/** A narration the reader can play: its timings plus the audio file on the device. */
internal class NarrationPack(
    val timeline: NarrationTimeline,
    val entry: StoreEntry,
    val file: File,
    val book: Book,
) {
    val label: String get() = entry.audioTitle.ifBlank { book.title }

    companion object {
        /** Null unless this volume has a narrated edition whose audio is on the device. */
        fun resolve(context: Context, fileName: String): NarrationPack? {
            val book = BookCatalog.books.firstOrNull {
                it.fileName == fileName || it.volumes.any { volume -> volume.fileName == fileName }
            } ?: return null
            val timeline = NarrationTimeline.load(context) ?: return null
            val entry = StoreContent.narrationForBook(context, book) ?: return null
            if (entry.audioBook.isNotBlank() && entry.audioBook != "books/${book.fileName}") return null
            val file = StoreContent.narrationFile(context, entry) ?: return null
            return NarrationPack(timeline, entry, file, book)
        }
    }
}

/** Playback of one narrated book: one MediaPlayer, polled by the reader. */
internal class NarrationSession(
    context: Context,
    val pack: NarrationPack,
) {
    private val appContext = context.applicationContext
    private var player: MediaPlayer? = null

    var playing by mutableStateOf(false)
        private set
    var preparing by mutableStateOf(false)
        private set
    var failed by mutableStateOf(false)
        private set
    var positionMs by mutableIntStateOf(0)
        private set
    var speed by mutableFloatStateOf(1f)
        private set
    var showFinger by mutableStateOf(true)
        private set
    /** 0 = the delivered voice (female), 1 = the male voice of the older clips. */
    var voiceIndex by mutableIntStateOf(0)
        private set
    /** True while the reader should follow the audio with automatic page turns. */
    var following by mutableStateOf(false)
        private set

    val page: NarrationPage? get() = pack.timeline.pageAt(positionMs)

    /** Resume the saved position when it is real, otherwise start at [index]. */
    fun playFromSaved(index: Int) {
        if (player != null) {
            start(index)
            return
        }
        // A saved position is only trustworthy inside this narration's own
        // timings; anything else (a re-published audio, a wiped file) starts
        // from the page on screen.
        val saved = prefs().getInt(positionKey(), 0)
        if (saved > 0 && saved < pack.timeline.durationMs - 500) openPlayer(saved) else start(index)
    }

    /**
     * Play from the page the student is on. A player that already exists only
     * resumes where it stopped — except when the reader is on a different page
     * than the voice, in which case the voice follows the page the student
     * chose instead of snapping the view back.
     */
    fun start(index: Int) {
        val current = player
        if (current != null) {
            val at = page?.index ?: index
            if (at != index) {
                seekToPage(index)
                if (!playing) resume(current)
                return
            }
            if (!playing) resume(current)
            return
        }
        val target = pack.timeline.firstFrom(index) ?: return
        openPlayer(target.startMs)
    }

    private fun resume(current: MediaPlayer) {
        following = true
        runCatching { current.start() }
            .onSuccess { playing = true }
            .onFailure { failed = true }
    }

    private fun openPlayer(startMs: Int) {
        releasePlayer()
        preparing = true
        failed = false
        following = true
        val media = MediaPlayer()
        player = media
        media.setAudioAttributes(
            AudioAttributes.Builder()
                .setUsage(AudioAttributes.USAGE_MEDIA)
                .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH)
                .build(),
        )
        media.setOnPreparedListener { ready ->
            preparing = false
            runCatching { ready.seekTo(startMs) }
            positionMs = startMs
            applySpeed(ready)
            val started = runCatching { ready.start() }.isSuccess
            playing = started
            failed = !started
        }
        media.setOnCompletionListener {
            playing = false
            following = false
            positionMs = pack.timeline.durationMs
        }
        media.setOnErrorListener { _, _, _ ->
            preparing = false
            playing = false
            failed = true
            true
        }
        runCatching {
            media.setDataSource(pack.file.absolutePath)
            media.prepareAsync()
        }.onFailure {
            preparing = false
            failed = true
        }
    }

    fun pause() {
        val current = player ?: return
        runCatching { current.pause() }
        playing = false
    }

    /** Full stop: silence, and rewind to the page the student is looking at. */
    fun stop(index: Int) {
        releasePlayer()
        playing = false
        preparing = false
        following = false
        positionMs = pack.timeline.firstFrom(index)?.startMs ?: 0
    }

    fun seekToPage(index: Int) {
        val target = pack.timeline.firstFrom(index) ?: return
        seekTo(target.startMs)
        following = true
    }

    /**
     * Step one printed line. Forward always goes to the next line's beginning;
     * back re-reads the current line from its start unless we are already at it,
     * which is how a student actually asks «أعد السطر» or «الذي قبله».
     */
    fun seekLine(delta: Int) {
        val current = page
        if (current == null) {
            seekToPage(pack.timeline.pages.firstOrNull()?.index ?: 0)
            return
        }
        val at = current.lineAt(positionMs)
        val line = current.lines[at]
        val into = positionMs - line.startMs
        val next = if (delta < 0 && into > 600) at else at + delta
        if (next in current.lines.indices) {
            seekTo(current.lines[next].startMs)
            return
        }
        val pages = pack.timeline.pages
        val position = pages.indexOf(current) + if (delta > 0) 1 else -1
        val target = pages.getOrNull(position.coerceIn(0, pages.lastIndex)) ?: return
        seekTo(if (delta > 0) target.startMs else target.lines.last().startMs)
    }

    /** The page a finger should sit on while [positionMs] is between pages. */
    fun activePage(): NarrationPage? = page ?: pack.timeline.pages.firstOrNull {
        positionMs < it.startMs
    }

    /** Jump whole pages; returns the page index the audio now points at. */
    fun seekPage(delta: Int): Int? {
        val pages = pack.timeline.pages
        val current = page ?: pages.firstOrNull() ?: return null
        val position = (pages.indexOf(current) + delta).coerceIn(0, pages.lastIndex)
        val target = pages[position]
        seekTo(target.startMs)
        return target.index
    }

    fun seekTo(ms: Int) {
        val clamped = ms.coerceIn(0, pack.timeline.durationMs.coerceAtLeast(0))
        positionMs = clamped
        // Any deliberate jump re-takes the page: the voice leads from here on.
        following = true
        runCatching { player?.seekTo(clamped) }
    }

    /**
     * The student turned a page by hand while listening: stop pulling the view
     * back to the narrated page until the next play/seek takes over again.
     */
    fun suspendFollowing() {
        following = false
    }

    /** `changeSpeed`, not `setSpeed`: a `speed` property cannot also carry that setter name. */
    fun changeSpeed(value: Float) {
        speed = value
        player?.let(::applySpeed)
    }

    fun toggleFinger() {
        showFinger = !showFinger
    }

    /**
     * Only one voice ships as one file (the female narration); the male chip is
     * kept for familiarity and reports that it cannot play here.
     */
    fun selectVoice(index: Int): Boolean {
        if (index == voiceIndex) return false
        if (index != 0) return false
        voiceIndex = 0
        return true
    }

    /** Refresh [positionMs] from the player; called by the reader's ticker. */
    fun poll() {
        val current = player ?: return
        runCatching { current.currentPosition }.getOrNull()?.let { positionMs = it }
    }

    fun release() {
        releasePlayer()
        playing = false
        preparing = false
        following = false
    }

    /**
     * Remember where the student stopped, per book: the next time the reader
     * opens the narration it continues from the paragraph it left off at.
     */
    fun savePosition() {
        prefs().edit().putInt(positionKey(), positionMs).apply()
    }

    fun restorePosition(index: Int) {
        val saved = prefs().getInt(positionKey(), 0)
        if (saved > 0) {
            positionMs = saved.coerceIn(0, pack.timeline.durationMs)
        } else {
            pack.timeline.firstFrom(index)?.let { positionMs = it.startMs }
        }
    }

    private fun prefs() = appContext.getSharedPreferences("narration", Context.MODE_PRIVATE)

    private fun positionKey(): String = "position:" + pack.entry.dest

    private fun releasePlayer() {
        val current = player ?: return
        player = null
        runCatching { current.stop() }
        runCatching { current.release() }
    }

    private fun applySpeed(target: MediaPlayer) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.M) return
        runCatching { target.playbackParams = PlaybackParams().setSpeed(speed).setPitch(1f) }
    }

    /** Progress through the highlighted line, 0..1 — the finger slides along it. */
    /**
     * How far through its line the voice is, shaped for the moving hand.
     *
     * A raw linear fraction raced ahead on long lines and then froze: the eye
     * reads the band, not the milliseconds. The first quarter and the last
     * eighth of a line are slowed down, so the hand settles on a line when the
     * voice starts it and lingers while the phrase ends, and the middle — where
     * most of the words are — carries the movement.
     */
    fun lineProgress(): Float {
        val current = page ?: return 0f
        if (current.lines.isEmpty()) return 0f
        val line = current.lines[current.lineAt(positionMs)]
        val span = (line.endMs - line.startMs).coerceAtLeast(1)
        val raw = ((positionMs - line.startMs).toFloat() / span).coerceIn(0f, 1f)
        return easeInOut(raw)
    }

    /** Symmetric ease with gentle ends: 0 → 0, 1 → 1, monotonic in between. */
    private fun easeInOut(t: Float): Float {
        val shaped = t * t * (3f - 2f * t)            // smoothstep
        return (0.65f * t + 0.35f * shaped)           // keep a steady core
    }
}

internal val NARRATION_SPEEDS = listOf(0.8f, 1f, 1.25f, 1.5f)
