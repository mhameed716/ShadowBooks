package com.shadowbooks.video

import android.graphics.BitmapFactory
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.shadowbooks.BuildConfig
import com.shadowbooks.data.BookCatalog
import com.shadowbooks.store.StoreContent
import com.shadowbooks.store.TrashBin
import com.shadowbooks.ui.SettingsFont
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

private val VBg = Color(0xFFF7F8FC)
private val VInk = Color(0xFF202335)
private val VCard = Color.White
private val VCyan = Color(0xFF1553D1)

/** Used both by the material card and the reader's split-screen chooser. */
@Composable
fun VideoLessonsScreen(subjectNumber: Int, onBack: () -> Unit, onChoose: ((LessonVideo) -> Unit)? = null,
                       downloadsOnly: Boolean = false, modifier: Modifier = Modifier) {
    val context = LocalContext.current
    val installedVersion = StoreContent.installedVersion
    val trashVersion = TrashBin.version
    val version = VideoLibrary.version
    var catalog by remember { mutableStateOf(VideoCatalog.load(context)) }
    var selectedUnit by rememberSaveable(subjectNumber) { mutableStateOf("all") }
    var expanded by rememberSaveable(subjectNumber) { mutableStateOf("") }
    var query by rememberSaveable { mutableStateOf("") }
    var watchFilter by rememberSaveable { mutableStateOf("الكل") }
    var playingId by rememberSaveable(subjectNumber) { mutableStateOf<String?>(null) }
    var descending by rememberSaveable { mutableStateOf(false) }
    LaunchedEffect(Unit) { VideoCatalog.refresh(context).onSuccess { catalog = it } }
    val subjects = catalog.filter { supportsVideoLessons(it.number) && (subjectNumber == 0 || it.number == subjectNumber) }
    val allVideos = subjects.flatMap { it.units }.flatMap { it.videos }
    val playing = allVideos.firstOrNull { it.id == playingId }
    val bookTitle = BookCatalog.books.firstOrNull { it.number == subjectNumber }?.title.orEmpty()
    BackHandler { if (playingId != null) playingId = null else onBack() }
    Column(modifier.fillMaxSize().background(VBg).safeDrawingPadding()) {
        Row(Modifier.fillMaxWidth().background(VCard).padding(6.dp), verticalAlignment = Alignment.CenterVertically) {
            IconButton(onClick = { if (playingId != null) playingId = null else onBack() }) { Icon(Icons.AutoMirrored.Filled.ArrowBack, "رجوع", tint = VCyan) }
            Text(if (downloadsOnly) "الفيديوهات المحمّلة" else "الشرح عبر الفيديو · $bookTitle", color = VInk,
                fontFamily = SettingsFont, fontWeight = FontWeight.Bold, modifier = Modifier.weight(1f), fontSize = 17.sp)
            IconButton(onClick = { descending = !descending }) { Icon(Icons.Filled.SortByAlpha, "عكس ترتيب الدروس", tint = VCyan) }
        }
        if (playing != null && onChoose == null) {
            val list = allVideos.filter { it.unitId == playing.unitId && it.subject == playing.subject }
            val index = list.indexOfFirst { it.id == playing.id }
            key(playing.id) {
                LessonVideoPlayer(playing, Modifier.fillMaxWidth().aspectRatio(16f/9f), onClose = { playingId = null },
                    onPrevious = list.getOrNull(index - 1)?.let { { playingId = it.id } },
                    onNext = list.getOrNull(index + 1)?.let { { playingId = it.id } })
            }
        }
        if (BuildConfig.BUILD_TYPE == "trial") Text("عينات تجربة للمشغّل وليست محتوى المنهج النهائي", color = Color(0xFFFFC86B),
            fontFamily = SettingsFont, fontSize = 11.sp, modifier = Modifier.padding(horizontal = 16.dp, vertical = 6.dp))
        Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(horizontal = 12.dp), horizontalArrangement = Arrangement.spacedBy(7.dp)) {
            FilterChip(selected = selectedUnit == "all", onClick = { selectedUnit = "all" }, label = { Text("الكل", fontFamily = SettingsFont) })
            subjects.flatMap { it.units }.distinctBy { it.id }.forEach { unit ->
                FilterChip(selected = selectedUnit == unit.id, onClick = { selectedUnit = unit.id; expanded = unit.id }, label = { Text(unit.title, fontFamily = SettingsFont) })
            }
        }
        Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp), verticalAlignment = Alignment.CenterVertically) {
            OutlinedTextField(value = query, onValueChange = { query = it }, singleLine = true,
                modifier = Modifier.weight(1f), label = { Text("بحث عن درس", fontFamily = SettingsFont) },
                textStyle = LocalTextStyle.current.copy(color = VInk, fontFamily = SettingsFont))
            if (subjects.isNotEmpty()) FilterChip(selected = true, onClick = {}, modifier = Modifier.padding(start = 8.dp),
                label = { Text(subjects.first().year, fontFamily = SettingsFont) })
        }
        Row(Modifier.horizontalScroll(rememberScrollState()).padding(horizontal = 12.dp), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            listOf("الكل", "غير مُشاهد", "قيد المشاهدة", "مكتمل").forEach { label ->
                FilterChip(selected = watchFilter == label, onClick = { watchFilter = label }, label = { Text(label, fontFamily = SettingsFont) })
            }
        }
        LazyColumn(Modifier.weight(1f), contentPadding = PaddingValues(12.dp), verticalArrangement = Arrangement.spacedBy(9.dp)) {
            if (downloadsOnly && allVideos.none { VideoLibrary.local(context, it) != null || VideoDownloads.states.containsKey(it.id) || it.qualities.any { q -> VideoDownloads.hasPart(context, it, q) } }) item {
                Text("لا فيديوهات محمّلة بعد", color = VInk, fontFamily = SettingsFont)
            }
            if (subjects.isEmpty()) item { Text("لا فيديوهات متاحة لهذه المادة حاليًا", color = VInk, fontFamily = SettingsFont) }
            subjects.forEach { subject -> subject.units.filter { selectedUnit == "all" || selectedUnit == it.id }.forEach unitLoop@{ unit ->
                val visible = unit.videos.filter { video ->
                    video.title.contains(query.trim(), true) && (!downloadsOnly || VideoLibrary.local(context, video) != null || VideoDownloads.states.containsKey(video.id) || video.qualities.any { VideoDownloads.hasPart(context, video, it) }) &&
                        (watchFilter == "الكل" || VideoLibrary.watch(context, video.id).label == watchFilter)
                }.let { if (descending) it.reversed() else it }
                if (downloadsOnly && visible.isEmpty()) return@unitLoop
                item(key = "folder:${subject.number}:${unit.id}") {
                    Card(colors = CardDefaults.cardColors(containerColor = VCard), modifier = Modifier.fillMaxWidth().clickable { expanded = if (expanded == unit.id) "" else unit.id }) {
                        Row(Modifier.padding(16.dp), verticalAlignment = Alignment.CenterVertically) {
                            Icon(Icons.Filled.Folder, null, tint = VCyan); Spacer(Modifier.width(10.dp))
                            Text((if (subjectNumber == 0) BookCatalog.books.firstOrNull { it.number == subject.number }?.title.orEmpty() + " · " else "") + unit.title,
                                modifier = Modifier.weight(1f), color = VInk, fontFamily = SettingsFont)
                            Text("${visible.size}", color = VCyan)
                        }
                    }
                }
                if (expanded == unit.id || query.isNotBlank() || selectedUnit == unit.id) {
                    if (visible.isEmpty()) item { Text("لا نتائج", color = Color.Gray, fontFamily = SettingsFont) }
                    items(visible, key = { "video:${it.id}" }) { video ->
                        VideoLessonRow(video, onPlay = { if (onChoose != null) onChoose(video) else playingId = video.id })
                    }
                }
            } }
        }
    }
}

@Composable
fun VideoLessonRow(video: LessonVideo, onPlay: () -> Unit) {
    val context = LocalContext.current
    val version = VideoLibrary.version
    val installed = StoreContent.installedVersion
    val trash = TrashBin.version
    val local = VideoLibrary.local(context, video)
    val watch = VideoLibrary.watch(context, video.id)
    val download = VideoDownloads.states[video.id]
    var menu by remember { mutableStateOf(false) }
    var qualityMenu by remember { mutableStateOf(false) }
    var replace by remember { mutableStateOf<VideoQuality?>(null) }
    var delete by remember { mutableStateOf(false) }
    val thumb by produceState<android.graphics.Bitmap?>(null, video.thumbnail) {
        value = withContext(Dispatchers.IO) { runCatching {
            if (video.thumbnail.startsWith("asset:///videos/")) context.assets.open(video.thumbnail.removePrefix("asset:///" )).use { BitmapFactory.decodeStream(it) }
            else if (validVideoUrl(video.thumbnail, false)) {
                val connection = java.net.URL(video.thumbnail).openConnection().apply { connectTimeout = 10000; readTimeout = 10000 }
                connection.getInputStream().use { stream ->
                    val bytes = stream.readNBytesCompat(1024 * 1024)
                    val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
                    BitmapFactory.decodeByteArray(bytes, 0, bytes.size, bounds)
                    val options = BitmapFactory.Options().apply {
                        while (bounds.outWidth / inSampleSize > 640 || bounds.outHeight / inSampleSize > 360) inSampleSize *= 2
                    }
                    BitmapFactory.decodeByteArray(bytes, 0, bytes.size, options)
                }
            } else null
        }.getOrNull() }
    }
    Card(Modifier.fillMaxWidth(), colors = CardDefaults.cardColors(containerColor = VCard)) {
        Column(Modifier.padding(10.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Box(Modifier.size(112.dp, 68.dp).clip(RoundedCornerShape(10.dp)).background(Color.Black).clickable(onClick = onPlay)) {
                    thumb?.let { Image(it.asImageBitmap(), null, Modifier.fillMaxSize()) }
                    Icon(Icons.Filled.PlayArrow, "تشغيل", tint = Color.White, modifier = Modifier.align(Alignment.Center))
                    Text(videoTime(video.durationMs), color = Color.White, fontSize = 10.sp, modifier = Modifier.align(Alignment.BottomEnd).background(Color.Black.copy(alpha = .7f)).padding(3.dp))
                }
                Column(Modifier.weight(1f).padding(horizontal = 9.dp).clickable(onClick = onPlay)) {
                    Text(video.title, color = VInk, fontFamily = SettingsFont, fontSize = 14.sp)
                    Text(watch.label + if (local != null) " · محمّل · ${VideoLibrary.quality(context, video).orEmpty()}" else "", color = VCyan, fontFamily = SettingsFont, fontSize = 11.sp)
                    if (local != null) Text("${"%.1f".format(local.length()/1048576.0)} MB", color = Color.Gray, fontSize = 10.sp)
                }
                Box {
                    IconButton(onClick = { menu = true }) { Icon(Icons.Filled.MoreVert, "خيارات الفيديو", tint = Color.White) }
                    DropdownMenu(expanded = menu, onDismissRequest = { menu = false }) {
                        DropdownMenuItem(text = { Text(if (watch.completed) "تعليم كغير مشاهد" else "تعليم كمشاهد", fontFamily = SettingsFont) }, onClick = { menu = false; VideoLibrary.mark(context, video, !watch.completed) })
                        if (download != null || video.qualities.any { VideoDownloads.hasPart(context, video, it) })
                            DropdownMenuItem(text = { Text("إلغاء التنزيل الجزئي", fontFamily = SettingsFont) }, onClick = { menu = false; VideoDownloads.cancel(context, video) })
                        if (local != null) DropdownMenuItem(text = { Text("نقل إلى السلة", fontFamily = SettingsFont) }, onClick = { menu = false; delete = true })
                    }
                }
            }
            if (watch.fraction > 0) LinearProgressIndicator(progress = { watch.fraction }, modifier = Modifier.fillMaxWidth(), color = VCyan)
            Row(verticalAlignment = Alignment.CenterVertically) {
                TextButton(onClick = onPlay) { Text(if (watch.positionMs > 0 && !watch.completed) "استكمال" else "تشغيل", fontFamily = SettingsFont, color = VCyan) }
                Spacer(Modifier.weight(1f))
                if (download?.running == true) TextButton(onClick = { VideoDownloads.pause(video.id) }) { Text("إيقاف مؤقت", fontFamily = SettingsFont, color = VCyan) }
                else TextButton(onClick = { qualityMenu = true }) { Text(if (local == null) "تحميل / استئناف" else "تغيير دقة التنزيل", fontFamily = SettingsFont, color = VCyan) }
            }
            if (download != null) {
                if (download.running || download.done < download.total) LinearProgressIndicator(progress = { if (download.total > 0) (download.done.toFloat()/download.total).coerceIn(0f, 1f) else 0f }, modifier = Modifier.fillMaxWidth(), color = VCyan)
                download.error?.let { Text(it, color = Color(0xFFFF9D9D), fontFamily = SettingsFont, fontSize = 12.sp) }
            }
        }
    }
    if (qualityMenu) AlertDialog(onDismissRequest = { qualityMenu = false }, title = { Text("دقة التنزيل", fontFamily = SettingsFont) },
        text = { Column { video.qualities.forEach { q ->
            TextButton(onClick = {
                qualityMenu = false
                if (local != null && VideoLibrary.quality(context, video) != q.id) replace = q
                else if (local == null) VideoDownloads.enqueue(context, video, q)
            }) { Text("${q.label} · ${"%.1f".format(q.bytes/1048576.0)} MB" + if (VideoDownloads.hasPart(context, video, q)) " · استئناف" else "", fontFamily = SettingsFont) }
        } } }, confirmButton = {})
    replace?.let { q -> AlertDialog(onDismissRequest = { replace = null }, title = { Text("استبدال النسخة المحمّلة؟", fontFamily = SettingsFont) },
        text = { Text("${q.label} · ${"%.1f".format(q.bytes/1048576.0)} MB", fontFamily = SettingsFont) },
        confirmButton = { TextButton(onClick = { replace = null; VideoDownloads.enqueue(context, video, q) }) { Text("استبدال", fontFamily = SettingsFont) } },
        dismissButton = { TextButton(onClick = { replace = null }) { Text("إلغاء", fontFamily = SettingsFont) } }) }
    if (delete) AlertDialog(onDismissRequest = { delete = false }, title = { Text("نقل إلى السلة؟", fontFamily = SettingsFont) },
        text = { Text(video.title, fontFamily = SettingsFont) }, confirmButton = { TextButton(onClick = {
            delete = false
            if (!VideoLibrary.trash(context, video)) android.widget.Toast.makeText(context, "أوقف التنزيل ثم حاول مجددًا", android.widget.Toast.LENGTH_SHORT).show()
        }) { Text("نقل إلى السلة", fontFamily = SettingsFont) } }, dismissButton = { TextButton(onClick = { delete = false }) { Text("إلغاء", fontFamily = SettingsFont) } })
}

@Composable
fun VideoLessonPicker(subject: Int, onChoose: (LessonVideo) -> Unit, onDismiss: () -> Unit) {
    Dialog(onDismissRequest = onDismiss, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        VideoLessonsScreen(subject, onDismiss, onChoose)
    }
}
