package com.shadowbooks.ui

import android.content.Context
import android.media.AudioAttributes
import android.media.MediaPlayer
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.shadowbooks.store.StoreEntry
import com.shadowbooks.ui.reader.arabicDigits
import kotlinx.coroutines.delay
import java.io.File

/**
 * One narration file, played where it is: no book, no page, no timings.
 *
 * The recorded collections are not a reading of the book's pages — nothing in
 * them knows which line it is on — so they are played whole, from the phone's
 * own copy, and the finger stays out of it. The player is deliberately plain:
 * play/pause, a bar, a running clock, and a close button that stops the sound.
 */
internal class NarrationPlayback(context: Context, file: File) {
    private val player = MediaPlayer()
    var durationMs by mutableIntStateOf(0)
        private set
    var positionMs by mutableIntStateOf(0)
        private set
    var playing by mutableStateOf(false)
        private set
    var finished by mutableStateOf(false)
        private set

    init {
        player.setAudioAttributes(
            AudioAttributes.Builder()
                .setUsage(AudioAttributes.USAGE_MEDIA)
                .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH)
                .build(),
        )
        player.setDataSource(file.absolutePath)
        player.prepare()
        durationMs = player.duration.coerceAtLeast(0)
        player.setOnCompletionListener {
            playing = false
            finished = true
            positionMs = durationMs
        }
    }

    fun toggle() {
        if (playing) {
            player.pause()
            playing = false
        } else {
            if (finished) {
                player.seekTo(0)
                positionMs = 0
                finished = false
            }
            player.start()
            playing = true
        }
    }

    /** Push the audio clock into state so the bar and the clock can follow it. */
    fun poll() {
        if (!playing) return
        positionMs = runCatching { player.currentPosition }.getOrDefault(positionMs)
    }

    fun release() {
        runCatching { player.stop() }
        runCatching { player.release() }
        playing = false
    }
}

/**
 * The card that appears under the narration row once its file is on the phone.
 * It owns the [NarrationPlayback], so leaving the screen stops the sound.
 */
@Composable
internal fun NarrationPlayBar(
    entry: StoreEntry,
    file: File,
    title: String,
    onClose: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val context = androidx.compose.ui.platform.LocalContext.current
    val playback = remember(entry.dest, file.absolutePath) { NarrationPlayback(context, file) }
    DisposableEffect(playback) {
        onDispose { playback.release() }
    }
    LaunchedEffect(playback) {
        while (true) {
            playback.poll()
            delay(200)
        }
    }
    val total = playback.durationMs.coerceAtLeast(entry.audioDurationMs.toInt())
    val fraction = if (total > 0) (playback.positionMs.toFloat() / total).coerceIn(0f, 1f) else 0f
    Row(
        modifier.fillMaxWidth()
            .background(Color(0xFF10203A), CircleShape)
            .padding(start = 4.dp, end = 6.dp, top = 2.dp, bottom = 2.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        IconButton(onClick = { playback.toggle() }, modifier = Modifier.size(34.dp)) {
            Icon(
                if (playback.playing) Icons.Filled.Pause else Icons.Filled.PlayArrow,
                contentDescription = if (playback.playing) "إيقاف مؤقت" else "تشغيل",
                tint = Color(0xFF6FD3F5),
                modifier = Modifier.size(20.dp),
            )
        }
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
            Text(
                title,
                color = Color.White,
                fontWeight = FontWeight.Bold,
                fontSize = 10.sp,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Box(
                Modifier.fillMaxWidth().height(4.dp)
                    .background(Color(0xFF22375A), CircleShape),
            ) {
                Box(
                    Modifier.fillMaxWidth(fraction).height(4.dp)
                        .background(Color(0xFF6FD3F5), CircleShape),
                )
            }
            Text(
                "${clock(playback.positionMs)} / ${clock(total)}",
                color = Color(0xFF9FB6D4),
                fontSize = 9.sp,
            )
        }
        IconButton(onClick = onClose, modifier = Modifier.size(30.dp)) {
            Icon(
                Icons.Filled.Close,
                contentDescription = "إغلاق",
                tint = Color(0xFF9FB6D4),
                modifier = Modifier.size(16.dp),
            )
        }
    }
}

/** m:ss in Arabic-Indic digits, the same digits the rest of the reader uses. */
private fun clock(ms: Int): String {
    val total = (ms / 1000).coerceAtLeast(0)
    val minutes = total / 60
    val seconds = total % 60
    return minutes.arabicDigits() + ":" + seconds.toString().padStart(2, '0').map {
        if (it.isDigit()) ('٠'.code + it.digitToInt()).toChar() else it
    }.joinToString("")
}

