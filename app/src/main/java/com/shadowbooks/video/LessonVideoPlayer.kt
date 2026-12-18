package com.shadowbooks.video

import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import android.content.pm.ActivityInfo
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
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
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.media3.common.AudioAttributes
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

/** One decoder/session, including fullscreen and quality switches. UI adapts to the actual pane. */
@androidx.annotation.OptIn(androidx.media3.common.util.UnstableApi::class)
@Composable
fun LessonVideoPlayer(video: LessonVideo, modifier: Modifier = Modifier, onClose: () -> Unit,
                      onPrevious: (() -> Unit)? = null, onNext: (() -> Unit)? = null) {
    val context = LocalContext.current
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    val player = remember(video.id) { ExoPlayer.Builder(context.applicationContext)
        .setLoadControl(DefaultLoadControl.Builder().setBufferDurationsMs(15000, 50000, 1500, 2500).build()).build()
        .apply { setAudioAttributes(AudioAttributes.DEFAULT, true); setHandleAudioBecomingNoisy(true) } }
    var full by rememberSaveable(video.id) { mutableStateOf(false) }
    var controls by remember(video.id) { mutableStateOf(true) }
    var locked by remember(video.id) { mutableStateOf(false) }
    var playing by remember(video.id) { mutableStateOf(false) }
    var buffering by remember(video.id) { mutableStateOf(false) }
    var position by remember(video.id) { mutableLongStateOf(0L) }
    var duration by remember(video.id) { mutableLongStateOf(video.durationMs) }
    var error by remember(video.id) { mutableStateOf<String?>(null) }
    var qualityId by rememberSaveable(video.id) { mutableStateOf("auto") }
    var settings by remember(video.id) { mutableStateOf(false) }
    var speed by remember(video.id) { mutableFloatStateOf(1f) }
    var scrubbing by remember(video.id) { mutableStateOf(false) }
    var scrub by remember(video.id) { mutableFloatStateOf(0f) }
    var interactionTick by remember(video.id) { mutableIntStateOf(0) }
    val saved = remember(video.id) { VideoLibrary.watch(context, video.id) }
    var resumePrompt by rememberSaveable(video.id) { mutableStateOf(saved.positionMs > 0 && !saved.completed) }
    var resumeAt by rememberSaveable(video.id) { mutableLongStateOf(if (saved.completed) 0 else saved.positionMs) }
    val activity = context.videoActivity()
    val newestNext by rememberUpdatedState(onNext)
    val newestPrevious by rememberUpdatedState(onPrevious)
    fun persist() {
        if (!resumePrompt && player.mediaItemCount > 0) VideoLibrary.saveWatch(context, video.id,
            player.currentPosition, player.duration.takeIf { it > 0 } ?: duration)
    }
    fun seek(delta: Long) {
        interactionTick++
        val end = player.duration.takeIf { it > 0 } ?: duration
        val target = (player.currentPosition + delta).coerceAtLeast(0).let { if (end > 0) it.coerceAtMost(end) else it }
        player.seekTo(target); position = target
    }
    LaunchedEffect(player, qualityId, resumePrompt) {
        if (resumePrompt) return@LaunchedEffect
        error = null
        val start = if (player.mediaItemCount > 0) player.currentPosition else resumeAt
        // isPlaying is FALSE while buffering, even when the student intends playback.
        val intent = keepVideoPlaybackIntent(player.mediaItemCount > 0, player.playWhenReady)
        val quality = video.qualities.firstOrNull { it.id == qualityId }
        player.setMediaItem(MediaItem.fromUri(VideoLibrary.uri(context, video, quality, qualityId == "auto")))
        player.seekTo(start); player.prepare(); player.playWhenReady = intent
        position = start; interactionTick++
    }
    DisposableEffect(player, lifecycle) {
        val listener = object : Player.Listener {
            override fun onIsPlayingChanged(value: Boolean) { playing = value }
            override fun onPlaybackStateChanged(state: Int) {
                buffering = state == Player.STATE_BUFFERING
                if (player.duration > 0) duration = player.duration
                if (state == Player.STATE_ENDED) { VideoLibrary.mark(context, video, true); controls = true }
            }
            override fun onPlayerError(e: PlaybackException) {
                error = "تحقق من الاتصال أو اختر دقة أخرى"; controls = true
            }
        }
        player.addListener(listener)
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_PAUSE || event == Lifecycle.Event.ON_STOP) { persist(); player.pause(); controls = true }
        }
        lifecycle.addObserver(observer)
        onDispose { persist(); player.removeListener(listener); lifecycle.removeObserver(observer); player.release(); VideoLibrary.changed() }
    }
    LaunchedEffect(player) { while (true) { delay(1000); if (!scrubbing) position = player.currentPosition; persist() } }
    LaunchedEffect(playing, controls, locked, settings, scrubbing, interactionTick) {
        if (playing && controls && !locked && !settings && !scrubbing) { delay(3500); controls = false }
    }
    DisposableEffect(full, activity) {
        val before = activity?.requestedOrientation
        if (full) activity?.requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE
        onDispose { if (full && before != null) activity?.requestedOrientation = before }
    }
    @Composable fun iconButton(icon: androidx.compose.ui.graphics.vector.ImageVector, label: String,
                               enabled: Boolean = true, small: Boolean = false, action: () -> Unit) {
        IconButton(onClick = { interactionTick++; action() }, enabled = enabled,
            modifier = Modifier.size(if (small) 36.dp else 48.dp)) {
            Icon(icon, label, tint = if (enabled) Color.White else Color.White.copy(alpha = .35f),
                modifier = Modifier.size(if (small) 21.dp else 26.dp))
        }
    }
    @Composable fun surface(mod: Modifier) {
        val view = LocalView.current
        DisposableEffect(view, playing) {
            val previous = view.keepScreenOn; view.keepScreenOn = playing
            onDispose { view.keepScreenOn = previous }
        }
        BoxWithConstraints(mod.background(Color.Black)) {
            val layout = videoPlayerLayout(maxWidth.value, maxHeight.value, full)
            AndroidView(factory = { PlayerView(it).apply { useController = false; this.player = player } },
                modifier = Modifier.fillMaxSize(), update = { it.player = player }, onRelease = { it.player = null })
            Box(Modifier.fillMaxSize().clickable { if (!locked) { controls = !controls; interactionTick++ } })
            if (locked) {
                Box(Modifier.align(Alignment.BottomStart).padding(6.dp).background(Color.Black.copy(alpha = .6f), CircleShape)) {
                    iconButton(Icons.Filled.LockOpen, "إلغاء قفل اللمس") { locked = false; controls = true }
                }
            } else if (controls || error != null) {
                if (!layout.tiny) Row(Modifier.align(Alignment.TopCenter).fillMaxWidth().height(44.dp)
                    .background(Color.Black.copy(alpha = .55f)), verticalAlignment = Alignment.CenterVertically) {
                    iconButton(Icons.AutoMirrored.Filled.ArrowBack, "رجوع") { persist(); if (full) full = false else onClose() }
                    Text(video.title, color = Color.White, fontFamily = SettingsFont, maxLines = 1,
                        overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f), fontSize = 13.sp)
                    iconButton(Icons.Filled.MoreVert, "إعدادات التشغيل") { settings = true }
                }
                if (error == null && !buffering) CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) {
                    Row(Modifier.align(Alignment.Center).offset(y = if (layout.tiny) (-19).dp else (-4).dp)
                        .background(Color.Black.copy(alpha = .28f), RoundedCornerShapeForPlayer),
                        horizontalArrangement = Arrangement.spacedBy(if (layout.compact) 8.dp else 22.dp), verticalAlignment = Alignment.CenterVertically) {
                        if (onPrevious != null) iconButton(Icons.Filled.SkipPrevious, "الفيديو السابق") { persist(); newestPrevious?.invoke() }
                        if (!layout.compact) iconButton(Icons.Filled.Replay10, "رجوع عشر ثوان") { seek(-10000) }
                        iconButton(if (playing) Icons.Filled.Pause else Icons.Filled.PlayArrow, if (playing) "إيقاف مؤقت" else "تشغيل") {
                            if (player.playWhenReady) player.pause() else player.play()
                        }
                        if (!layout.compact) iconButton(Icons.Filled.Forward10, "تقدم عشر ثوان") { seek(10000) }
                        if (onNext != null) iconButton(Icons.Filled.SkipNext, "الفيديو التالي") { persist(); newestNext?.invoke() }
                    }
                }
                CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) {
                    Column(Modifier.align(Alignment.BottomCenter).fillMaxWidth().background(Color.Black.copy(alpha = .62f)).padding(horizontal = 8.dp)) {
                        if (!layout.tiny) Slider(value = if (scrubbing) scrub else videoDownloadProgress(position, duration),
                            onValueChange = { scrubbing = true; scrub = it; interactionTick++ },
                            onValueChangeFinished = { val target = videoSeekPosition(scrub, duration); player.seekTo(target); position = target; scrubbing = false; interactionTick++ },
                            enabled = duration > 0, modifier = Modifier.fillMaxWidth().height(28.dp))
                        else LinearProgressIndicator(progress = { videoDownloadProgress(position, duration) }, modifier = Modifier.fillMaxWidth().height(2.dp), color = Color.Cyan)
                        Row(Modifier.fillMaxWidth().height(if (layout.tiny) 36.dp else 38.dp), verticalAlignment = Alignment.CenterVertically) {
                            Text("${videoTime(if (scrubbing) videoSeekPosition(scrub, duration) else position)} / ${videoTime(duration)}",
                                color = Color.White, fontSize = 11.sp, modifier = Modifier.weight(1f), maxLines = 1)
                            if (!layout.tiny) Text(if (qualityId == "auto") "تلقائي" else video.qualities.firstOrNull { it.id == qualityId }?.label.orEmpty(),
                                color = Color.Cyan, fontSize = 11.sp, fontFamily = SettingsFont, modifier = Modifier.padding(horizontal = 8.dp))
                            if (layout.tiny) iconButton(Icons.Filled.MoreVert, "إعدادات التشغيل", small = true) { settings = true }
                            iconButton(if (full) Icons.Filled.FullscreenExit else Icons.Filled.Fullscreen, "ملء الشاشة", small = true) { full = !full }
                        }
                    }
                }
            }
            if (buffering && error == null && !locked) CircularProgressIndicator(Modifier.align(Alignment.Center).offset(y = if (layout.tiny) (-19).dp else 0.dp).size(28.dp), color = Color.Cyan, strokeWidth = 2.dp)
            error?.let { message ->
                Column(Modifier.align(Alignment.Center).background(Color.Black.copy(alpha = .9f)).padding(horizontal = 14.dp, vertical = 4.dp),
                    horizontalAlignment = Alignment.CenterHorizontally) {
                    if (!layout.tiny) Text("تعذّر التشغيل", color = Color.White, fontFamily = SettingsFont, fontSize = 14.sp)
                    if (!layout.tiny) Text(message, color = Color.LightGray, fontFamily = SettingsFont, fontSize = 11.sp)
                    TextButton(onClick = { error = null; player.prepare(); player.play() }) { Text("إعادة المحاولة", fontFamily = SettingsFont, color = Color.Cyan) }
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
    if (settings) AlertDialog(onDismissRequest = { settings = false },
        title = { Text("إعدادات التشغيل", fontFamily = SettingsFont) },
        text = { androidx.compose.foundation.lazy.LazyColumn(Modifier.heightIn(max = 340.dp)) {
            item { Text("الدقة", fontFamily = SettingsFont, fontWeight = androidx.compose.ui.text.font.FontWeight.Bold) }
            item { TextButton(onClick = { qualityId = "auto"; settings = false }) { Text("${if (qualityId == "auto") "✓ " else ""}تلقائي", fontFamily = SettingsFont) } }
            items(video.qualities.size) { index -> val q = video.qualities[index]
                TextButton(onClick = { qualityId = q.id; settings = false }) { Text("${if (qualityId == q.id) "✓ " else ""}${q.label}") }
            }
            item { HorizontalDivider(); Text("السرعة", fontFamily = SettingsFont, fontWeight = androidx.compose.ui.text.font.FontWeight.Bold) }
            item { Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceEvenly) {
                listOf(.75f, 1f, 1.25f, 1.5f, 2f).forEach { value -> TextButton(onClick = { speed = value; player.setPlaybackSpeed(value); settings = false }, contentPadding = PaddingValues(2.dp)) {
                    Text("${if (speed == value) "✓" else ""}×$value", fontSize = 12.sp)
                } }
            } }
            item { HorizontalDivider() }
            item { TextButton(onClick = { seek(-10000); settings = false }) { Text("رجوع عشر ثوان", fontFamily = SettingsFont) } }
            item { TextButton(onClick = { seek(10000); settings = false }) { Text("تقدم عشر ثوان", fontFamily = SettingsFont) } }
            item { TextButton(onClick = { locked = true; settings = false }) { Text("قفل اللمس", fontFamily = SettingsFont) } }
        } }, confirmButton = { TextButton(onClick = { settings = false }) { Text("إغلاق", fontFamily = SettingsFont) } })
    if (resumePrompt) AlertDialog(onDismissRequest = { onClose() },
        title = { Text("استكمال المشاهدة؟", fontFamily = SettingsFont) }, text = { Text(videoTime(saved.positionMs)) },
        confirmButton = { TextButton(onClick = { resumeAt = saved.positionMs; resumePrompt = false }) { Text("استكمال المشاهدة", fontFamily = SettingsFont) } },
        dismissButton = { TextButton(onClick = { resumeAt = 0; resumePrompt = false }) { Text("البدء من البداية", fontFamily = SettingsFont) } })
}

private val RoundedCornerShapeForPlayer = androidx.compose.foundation.shape.RoundedCornerShape(28.dp)
