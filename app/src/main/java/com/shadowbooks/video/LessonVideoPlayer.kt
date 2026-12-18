package com.shadowbooks.video

import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import android.content.pm.ActivityInfo
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.media3.common.MediaItem
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.exoplayer.DefaultLoadControl
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.ui.PlayerView
import com.shadowbooks.ui.SettingsFont
import kotlinx.coroutines.delay

private fun Context.videoActivity(): Activity? = when (this) { is Activity -> this; is ContextWrapper -> baseContext.videoActivity(); else -> null }
fun videoTime(ms: Long): String = "%02d:%02d".format((ms.coerceAtLeast(0) / 60000), (ms.coerceAtLeast(0) / 1000) % 60)

/** One player instance survives quality changes AND inline/full-screen transfers. */
@androidx.annotation.OptIn(androidx.media3.common.util.UnstableApi::class)
@Composable
fun LessonVideoPlayer(video: LessonVideo, modifier: Modifier = Modifier, onClose: () -> Unit,
                      onPrevious: (() -> Unit)? = null, onNext: (() -> Unit)? = null) {
    val context = LocalContext.current
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    val player = remember(video.id) { ExoPlayer.Builder(context.applicationContext)
        .setLoadControl(DefaultLoadControl.Builder().setBufferDurationsMs(15000, 50000, 1500, 2500).build()).build() }
    var full by rememberSaveable(video.id) { mutableStateOf(false) }
    var controls by remember(video.id) { mutableStateOf(true) }
    var locked by remember(video.id) { mutableStateOf(false) }
    var playing by remember(video.id) { mutableStateOf(false) }
    var buffering by remember(video.id) { mutableStateOf(false) }
    var position by remember(video.id) { mutableLongStateOf(0L) }
    var duration by remember(video.id) { mutableLongStateOf(video.durationMs) }
    var error by remember(video.id) { mutableStateOf<String?>(null) }
    var qualityId by rememberSaveable(video.id) { mutableStateOf("auto") }
    var qualityMenu by remember { mutableStateOf(false) }
    val saved = remember(video.id) { VideoLibrary.watch(context, video.id) }
    var resumePrompt by rememberSaveable(video.id) { mutableStateOf(saved.positionMs > 0 && !saved.completed) }
    var resumeAt by rememberSaveable(video.id) { mutableLongStateOf(if (saved.completed) 0 else saved.positionMs) }
    val activity = context.videoActivity()
    fun persist() { if (!resumePrompt && player.mediaItemCount > 0) VideoLibrary.saveWatch(context, video.id, player.currentPosition, player.duration.takeIf { it > 0 } ?: duration) }
    LaunchedEffect(player, qualityId, resumePrompt) {
        if (resumePrompt) return@LaunchedEffect
        error = null
        val start = if (player.mediaItemCount > 0) player.currentPosition else resumeAt
        val wasPlaying = player.isPlaying || player.mediaItemCount == 0
        val quality = video.qualities.firstOrNull { it.id == qualityId }
        player.setMediaItem(MediaItem.fromUri(VideoLibrary.uri(context, video, quality, qualityId == "auto")))
        player.seekTo(start); player.prepare(); player.playWhenReady = wasPlaying
    }
    DisposableEffect(player, lifecycle) {
        val listener = object : Player.Listener {
            override fun onIsPlayingChanged(value: Boolean) { playing = value }
            override fun onPlaybackStateChanged(state: Int) {
                buffering = state == Player.STATE_BUFFERING
                if (player.duration > 0) duration = player.duration
                if (state == Player.STATE_ENDED) { VideoLibrary.mark(context, video, true); controls = true }
            }
            override fun onPlayerError(e: PlaybackException) { error = "تعذّر التشغيل. تحقق من الاتصال أو اختر دقة أخرى ثم أعد المحاولة."; controls = true }
        }
        player.addListener(listener)
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_PAUSE || event == Lifecycle.Event.ON_STOP) { persist(); player.pause() }
        }
        lifecycle.addObserver(observer)
        onDispose { persist(); player.removeListener(listener); lifecycle.removeObserver(observer); player.release(); VideoLibrary.changed() }
    }
    LaunchedEffect(player) { while (true) { delay(1000); position = player.currentPosition; persist() } }
    LaunchedEffect(playing, controls, locked) { if (playing && controls && !locked) { delay(3500); controls = false } }
    DisposableEffect(full, activity) {
        val before = activity?.requestedOrientation
        if (full) activity?.requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE
        onDispose { if (full && before != null) activity?.requestedOrientation = before }
    }
    @Composable fun surface(mod: Modifier) {
        val view = LocalView.current
        DisposableEffect(view, playing) {
            val previous = view.keepScreenOn; view.keepScreenOn = playing
            onDispose { view.keepScreenOn = previous }
        }
        Box(mod.background(Color.Black)) {
            AndroidView(factory = { PlayerView(it).apply { useController = false; this.player = player } },
                modifier = Modifier.fillMaxSize(), update = { it.player = player }, onRelease = { it.player = null })
            // Tap toggles overlays; locking leaves only an unlock button accessible.
            Box(Modifier.fillMaxSize().clickable { if (!locked) controls = !controls })
            if (buffering) CircularProgressIndicator(Modifier.align(Alignment.Center).size(36.dp), color = Color.Cyan)
            if (locked) {
                IconButton(onClick = { locked = false; controls = true }, modifier = Modifier.align(Alignment.BottomStart)) {
                    Icon(Icons.Filled.LockOpen, "إلغاء قفل اللمس", tint = Color.White)
                }
            } else if (controls) {
                Row(Modifier.align(Alignment.TopCenter).fillMaxWidth().background(Color.Black.copy(alpha = .55f)), verticalAlignment = Alignment.CenterVertically) {
                    IconButton(onClick = { persist(); if (full) full = false else onClose() }) { Icon(Icons.AutoMirrored.Filled.ArrowBack, "رجوع", tint = Color.White) }
                    Text(video.title, color = Color.White, fontFamily = SettingsFont, maxLines = 1, modifier = Modifier.weight(1f), fontSize = 13.sp)
                    Box {
                        TextButton(onClick = { qualityMenu = true }) { Text(if (qualityId == "auto") "تلقائي" else video.qualities.firstOrNull { it.id == qualityId }?.label.orEmpty(), color = Color.Cyan, fontFamily = SettingsFont) }
                        DropdownMenu(expanded = qualityMenu, onDismissRequest = { qualityMenu = false }) {
                            DropdownMenuItem(text = { Text("تلقائي", fontFamily = SettingsFont) }, onClick = { qualityId = "auto"; qualityMenu = false })
                            video.qualities.forEach { q -> DropdownMenuItem(text = { Text(q.label) }, onClick = { qualityId = q.id; qualityMenu = false }) }
                            listOf(.75f, 1f, 1.25f, 1.5f, 2f).forEach { speed -> DropdownMenuItem(text = { Text("سرعة ×$speed", fontFamily = SettingsFont) }, onClick = { player.setPlaybackSpeed(speed); qualityMenu = false }) }
                        }
                    }
                }
                Column(Modifier.align(Alignment.BottomCenter).fillMaxWidth().background(Color.Black.copy(alpha = .6f)).padding(horizontal = 8.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(videoTime(position), color = Color.White, fontSize = 11.sp)
                        Slider(value = if (duration > 0) (position.toFloat() / duration).coerceIn(0f, 1f) else 0f,
                            onValueChange = { player.seekTo((duration * it).toLong()); position = player.currentPosition }, modifier = Modifier.weight(1f))
                        Text(videoTime(duration), color = Color.White, fontSize = 11.sp)
                    }
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceEvenly, verticalAlignment = Alignment.CenterVertically) {
                        IconButton(onClick = { locked = true }, modifier = Modifier.size(40.dp)) { Icon(Icons.Filled.Lock, "قفل اللمس", tint = Color.White) }
                        IconButton(onClick = { persist(); onPrevious?.invoke() }, enabled = onPrevious != null, modifier = Modifier.size(40.dp)) { Icon(Icons.Filled.SkipPrevious, "الفيديو السابق", tint = if (onPrevious != null) Color.White else Color.Gray) }
                        IconButton(onClick = { player.seekTo((player.currentPosition - 10000).coerceAtLeast(0)) }) { Icon(Icons.Filled.Replay10, "رجوع عشر ثوان", tint = Color.White) }
                        IconButton(onClick = { if (player.isPlaying) player.pause() else player.play() }) { Icon(if (playing) Icons.Filled.Pause else Icons.Filled.PlayArrow, "تشغيل أو إيقاف", tint = Color.White) }
                        IconButton(onClick = { player.seekTo((player.currentPosition + 10000).coerceAtMost(duration.coerceAtLeast(0))) }) { Icon(Icons.Filled.Forward10, "تقدم عشر ثوان", tint = Color.White) }
                        IconButton(onClick = { persist(); onNext?.invoke() }, enabled = onNext != null, modifier = Modifier.size(40.dp)) { Icon(Icons.Filled.SkipNext, "الفيديو التالي", tint = if (onNext != null) Color.White else Color.Gray) }
                        IconButton(onClick = { full = !full }, modifier = Modifier.size(40.dp)) { Icon(if (full) Icons.Filled.FullscreenExit else Icons.Filled.Fullscreen, "ملء الشاشة", tint = Color.White) }
                    }
                }
            }
            error?.let { message ->
                Column(Modifier.align(Alignment.Center).background(Color.Black.copy(alpha = .85f)).padding(16.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                    Text(message, color = Color.White, fontFamily = SettingsFont)
                    TextButton(onClick = { error = null; player.prepare(); player.play() }) { Text("إعادة المحاولة", fontFamily = SettingsFont) }
                }
            }
        }
    }
    if (!full) surface(modifier)
    else {
        Box(modifier.background(Color.Black))
        Dialog(onDismissRequest = { full = false }, properties = DialogProperties(usePlatformDefaultWidth = false, decorFitsSystemWindows = false)) {
            BackHandler { if (locked) locked = false else full = false }
            surface(Modifier.fillMaxSize().safeDrawingPadding())
        }
    }
    if (resumePrompt) AlertDialog(onDismissRequest = { onClose() },
        title = { Text("استكمال المشاهدة؟", fontFamily = SettingsFont) }, text = { Text(videoTime(saved.positionMs)) },
        confirmButton = { TextButton(onClick = { resumeAt = saved.positionMs; resumePrompt = false }) { Text("استكمال المشاهدة", fontFamily = SettingsFont) } },
        dismissButton = { TextButton(onClick = { resumeAt = 0; resumePrompt = false }) { Text("البدء من البداية", fontFamily = SettingsFont) } })
}
