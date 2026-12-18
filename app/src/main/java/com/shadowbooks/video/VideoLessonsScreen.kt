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

/** A quiet fixed toolbar; subject-scoped folder identity and real filtering/sorting. */
@Composable
fun VideoLessonsScreen(subjectNumber: Int, onBack: () -> Unit, onChoose: ((LessonVideo) -> Unit)? = null,
                       downloadsOnly: Boolean = false, modifier: Modifier = Modifier) {
    VideoLessonsTheme {
        VideoLessonsContent(subjectNumber, onBack, onChoose, downloadsOnly, modifier)
    }
}

@Composable
private fun VideoLessonsContent(subjectNumber: Int, onBack: () -> Unit, onChoose: ((LessonVideo) -> Unit)?,
                                downloadsOnly: Boolean, modifier: Modifier) {
    val context = LocalContext.current
    val installedVersion = StoreContent.installedVersion
    val trashVersion = TrashBin.version
    val version = VideoLibrary.version
    var catalog by remember { mutableStateOf(VideoCatalog.load(context)) }
    var selectedUnit by rememberSaveable(subjectNumber) { mutableStateOf("all") }
    var selectedYear by rememberSaveable(subjectNumber) { mutableStateOf("") }
    var expandedCsv by rememberSaveable(subjectNumber) { mutableStateOf("") }
    var query by rememberSaveable { mutableStateOf("") }
    var showSearch by rememberSaveable { mutableStateOf(false) }
    var sort by rememberSaveable { mutableStateOf(VideoSort.Curriculum) }
    var watchFilter by rememberSaveable { mutableStateOf(VideoWatchFilter.All) }
    var sortMenu by remember { mutableStateOf(false) }
    var watchMenu by remember { mutableStateOf(false) }
    var yearMenu by remember { mutableStateOf(false) }
    var playingId by rememberSaveable(subjectNumber) { mutableStateOf<String?>(null) }
    var playlistCsv by rememberSaveable(subjectNumber) { mutableStateOf("") }
    var refreshFailed by remember { mutableStateOf(false) }
    LaunchedEffect(Unit) { VideoCatalog.refresh(context).onSuccess { catalog = it }.onFailure { refreshFailed = true } }
    val subjects = catalog.filter { supportsVideoLessons(it.number) && (subjectNumber == 0 || it.number == subjectNumber) }
    val years = subjects.map { it.year }.distinct().sortedDescending()
    LaunchedEffect(years) { if (selectedYear.isNotBlank() && selectedYear !in years) selectedYear = "" }
    val expanded = expandedCsv.split('|').filter(String::isNotBlank).toSet()
    val folders = subjects.filter { selectedYear.isBlank() || it.year == selectedYear }.flatMap { subject ->
        subject.units.map { unit -> Triple(subject, unit, videoFolderKey(subject.number, unit.id)) }
    }
    LaunchedEffect(folders.map { it.third }) {
        if (selectedUnit != "all" && folders.none { it.third == selectedUnit }) selectedUnit = "all"
    }
    val allVideos = subjects.flatMap { it.units }.flatMap { it.videos }
    val playing = allVideos.firstOrNull { it.id == playingId }
    val bookTitle = BookCatalog.books.firstOrNull { it.number == subjectNumber }?.title.orEmpty()
    val shownFolders = folders.filter { selectedUnit == "all" || it.third == selectedUnit }.map { (subject, unit, key) ->
        val visible = unit.videos.filter { video ->
            videoMatchesSearch(video.title, query) &&
                (!downloadsOnly || VideoLibrary.local(context, video) != null || VideoDownloads.states.containsKey(video.id) || video.qualities.any { VideoDownloads.hasPart(context, video, it) }) &&
                matchesVideoWatch(VideoLibrary.watch(context, video.id), watchFilter)
        }
        Triple(subject, unit.copy(videos = sortedVideoLessons(visible, sort) { VideoLibrary.watch(context, it) }), key)
    }.filter { it.second.videos.isNotEmpty() }
    val shownCount = shownFolders.sumOf { it.second.videos.size }
    BackHandler { if (playingId != null) playingId = null else if (showSearch) { showSearch = false; query = "" } else onBack() }
    Column(modifier.fillMaxSize().background(VBg).safeDrawingPadding()) {
        Row(Modifier.fillMaxWidth().background(VCard).padding(horizontal = 4.dp, vertical = 5.dp), verticalAlignment = Alignment.CenterVertically) {
            IconButton(onClick = { if (playingId != null) playingId = null else onBack() }) { Icon(Icons.AutoMirrored.Filled.ArrowBack, "رجوع", tint = VCyan) }
            Column(Modifier.weight(1f)) {
                Text(if (downloadsOnly) "الفيديوهات المحمّلة" else if (onChoose != null) "اختيار فيديو" else "الشرح عبر الفيديو",
                    color = VInk, fontFamily = SettingsFont, fontWeight = FontWeight.Bold, fontSize = 18.sp, maxLines = 1,
                    overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis)
                if (bookTitle.isNotBlank()) Text(bookTitle, color = Color(0xFF77798B), fontFamily = SettingsFont, fontSize = 12.sp)
            }
            IconButton(onClick = { showSearch = !showSearch; if (!showSearch) query = "" }) {
                Icon(if (showSearch) Icons.Filled.Close else Icons.Filled.Search, if (showSearch) "إغلاق البحث" else "بحث", tint = VCyan)
            }
            Box {
                IconButton(onClick = { sortMenu = true }) { Icon(Icons.Filled.Sort, "ترتيب الدروس", tint = VCyan) }
                DropdownMenu(expanded = sortMenu, onDismissRequest = { sortMenu = false }) {
                    VideoSort.entries.forEach { option -> DropdownMenuItem(text = { Text(option.title, fontFamily = SettingsFont) },
                        trailingIcon = { if (option == sort) Icon(Icons.Filled.Check, "محدد", tint = VCyan) },
                        onClick = { sort = option; sortMenu = false }) }
                }
            }
        }
        if (playing != null && onChoose == null) {
            val ids = playlistCsv.split('|')
            val list = ids.mapNotNull { id -> allVideos.firstOrNull { it.id == id } }
            val index = list.indexOfFirst { it.id == playing.id }
            key(playing.id) {
                LessonVideoPlayer(playing, Modifier.fillMaxWidth().aspectRatio(16f/9f), onClose = { playingId = null },
                    onPrevious = list.getOrNull(index - 1)?.let { { playingId = it.id } },
                    onNext = list.getOrNull(index + 1)?.let { { playingId = it.id } })
            }
        }
        if (showSearch) OutlinedTextField(value = query, onValueChange = { query = it }, singleLine = true,
            modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 4.dp),
            label = { Text("بحث عن درس", fontFamily = SettingsFont) }, shape = RoundedCornerShape(14.dp),
            textStyle = LocalTextStyle.current.copy(color = VInk, fontFamily = SettingsFont),
            trailingIcon = { if (query.isNotEmpty()) IconButton(onClick = { query = "" }) { Icon(Icons.Filled.Close, "مسح البحث") } })
        Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(horizontal = 12.dp), horizontalArrangement = Arrangement.spacedBy(7.dp)) {
            FilterChip(selected = selectedUnit == "all", onClick = { selectedUnit = "all" }, label = { Text("الكل", fontFamily = SettingsFont) })
            folders.forEach { (subject, unit, key) ->
                FilterChip(selected = selectedUnit == key, onClick = {
                    selectedUnit = key
                    expandedCsv = (expanded + key).joinToString("|")
                }, label = { Text((if (subjectNumber == 0) BookCatalog.books.firstOrNull { it.number == subject.number }?.title.orEmpty() + " · " else "") + unit.title,
                    fontFamily = SettingsFont) })
            }
        }
        Row(Modifier.fillMaxWidth().padding(horizontal = 12.dp), verticalAlignment = Alignment.CenterVertically) {
            Box {
                TextButton(onClick = { watchMenu = true }) {
                    Icon(Icons.Filled.FilterList, null, modifier = Modifier.size(17.dp)); Spacer(Modifier.width(5.dp))
                    Text(watchFilter.title, fontFamily = SettingsFont)
                }
                DropdownMenu(expanded = watchMenu, onDismissRequest = { watchMenu = false }) {
                    VideoWatchFilter.entries.forEach { option -> DropdownMenuItem(text = { Text(option.title, fontFamily = SettingsFont) },
                        trailingIcon = { if (option == watchFilter) Icon(Icons.Filled.Check, "محدد") },
                        onClick = { watchFilter = option; watchMenu = false }) }
                }
            }
            Spacer(Modifier.weight(1f))
            Text("$shownCount فيديو", color = Color(0xFF77798B), fontFamily = SettingsFont, fontSize = 12.sp)
            if (years.size > 1) Box {
                TextButton(onClick = { yearMenu = true }) { Text(selectedYear.ifBlank { "كل الأعوام" }, fontFamily = SettingsFont) }
                DropdownMenu(expanded = yearMenu, onDismissRequest = { yearMenu = false }) {
                    DropdownMenuItem(text = { Text("كل الأعوام", fontFamily = SettingsFont) }, onClick = { selectedYear = ""; yearMenu = false })
                    years.forEach { year -> DropdownMenuItem(text = { Text(year) }, onClick = { selectedYear = year; yearMenu = false }) }
                }
            } else years.firstOrNull()?.let { Text(it, color = VCyan, fontFamily = SettingsFont, fontSize = 12.sp, modifier = Modifier.padding(start = 12.dp)) }
        }
        LazyColumn(Modifier.weight(1f), contentPadding = PaddingValues(start = 12.dp, end = 12.dp, bottom = 20.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            if (BuildConfig.BUILD_TYPE == "trial") item(key = "demo-note") {
                Text("نسخة تجريبية · عينات للمشغّل", color = Color(0xFF796423), fontFamily = SettingsFont, fontSize = 11.sp,
                    modifier = Modifier.padding(horizontal = 3.dp, vertical = 2.dp))
            }
            if (refreshFailed && subjects.isNotEmpty()) item(key = "offline-note") {
                Text("تعذّر تحديث القائمة؛ المحتوى المحفوظ متاح", color = Color(0xFF77798B), fontFamily = SettingsFont, fontSize = 11.sp)
            }
            if (shownCount == 0) item(key = "empty") {
                Column(Modifier.fillMaxWidth().padding(vertical = 32.dp), horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Icon(if (downloadsOnly) Icons.Filled.VideoLibrary else Icons.Filled.SearchOff, null, tint = Color(0xFF8FA4C5), modifier = Modifier.size(42.dp))
                    Text(when {
                        subjects.isEmpty() -> "لا فيديوهات متاحة لهذه المادة حاليًا"
                        downloadsOnly && query.isBlank() && watchFilter == VideoWatchFilter.All -> "لا فيديوهات محمّلة بعد"
                        else -> "لا نتائج مطابقة"
                    }, fontFamily = SettingsFont, color = VInk)
                    if (query.isNotBlank() || watchFilter != VideoWatchFilter.All || selectedUnit != "all")
                        TextButton(onClick = { query = ""; watchFilter = VideoWatchFilter.All; selectedUnit = "all" }) { Text("إزالة الفلاتر", fontFamily = SettingsFont) }
                }
            }
            shownFolders.forEach { (subject, unit, key) ->
                val open = key in expanded
                item(key = "folder:$key") {
                    Card(colors = CardDefaults.cardColors(containerColor = VCard),
                        border = androidx.compose.foundation.BorderStroke(1.dp, Color(0xFFDEE5F0)),
                        shape = RoundedCornerShape(16.dp), modifier = Modifier.fillMaxWidth().clickable {
                            expandedCsv = toggleVideoFolder(expanded, key).joinToString("|")
                        }) {
                        Row(Modifier.padding(14.dp), verticalAlignment = Alignment.CenterVertically) {
                            Icon(if (open) Icons.Filled.FolderOpen else Icons.Filled.Folder, null, tint = VCyan)
                            Spacer(Modifier.width(10.dp))
                            Column(Modifier.weight(1f)) {
                                Text(unit.title, color = VInk, fontFamily = SettingsFont, fontWeight = FontWeight.Bold, fontSize = 14.sp)
                                if (subjectNumber == 0) Text(BookCatalog.books.firstOrNull { it.number == subject.number }?.title.orEmpty(),
                                    color = Color(0xFF77798B), fontFamily = SettingsFont, fontSize = 11.sp)
                            }
                            Text("${unit.videos.size}", color = VCyan, fontSize = 13.sp)
                            Icon(if (open) Icons.Filled.ExpandLess else Icons.Filled.ExpandMore, if (open) "طي المجلد" else "فتح المجلد", tint = VCyan)
                        }
                    }
                }
                if (open) items(unit.videos, key = { "video:${it.id}" }) { video ->
                    VideoLessonRow(video, onPlay = {
                        if (onChoose != null) onChoose(video) else {
                            playlistCsv = unit.videos.joinToString("|") { it.id }
                            playingId = video.id
                        }
                    })
                }
            }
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
    Card(Modifier.fillMaxWidth(), shape = RoundedCornerShape(16.dp),
        border = androidx.compose.foundation.BorderStroke(1.dp, Color(0xFFE3E8F1)),
        colors = CardDefaults.cardColors(containerColor = VCard)) {
        Column(Modifier.padding(10.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Box(Modifier.size(112.dp, 68.dp).clip(RoundedCornerShape(10.dp)).background(Color.Black).clickable(onClick = onPlay)) {
                    thumb?.let { Image(it.asImageBitmap(), null, Modifier.fillMaxSize()) }
                    Icon(Icons.Filled.PlayArrow, "تشغيل", tint = Color.White, modifier = Modifier.align(Alignment.Center))
                    Text(videoTime(video.durationMs), color = Color.White, fontSize = 10.sp, modifier = Modifier.align(Alignment.BottomEnd).background(Color.Black.copy(alpha = .7f)).padding(3.dp))
                }
                Column(Modifier.weight(1f).padding(horizontal = 9.dp).clickable(onClick = onPlay)) {
                    Text(video.title, color = VInk, fontFamily = SettingsFont, fontSize = 14.sp, maxLines = 2,
                        overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis)
                    Text(watch.label + if (local != null) " · محمّل · ${video.qualities.firstOrNull { it.id == VideoLibrary.quality(context, video) }?.label.orEmpty()}" else "", color = VCyan, fontFamily = SettingsFont, fontSize = 11.sp)
                    if (local != null) Text(videoBytes(local.length()), color = Color.Gray, fontSize = 10.sp)
                }
                Box {
                    IconButton(onClick = { menu = true }) { Icon(Icons.Filled.MoreVert, "خيارات الفيديو", tint = VInk) }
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
                else TextButton(onClick = { qualityMenu = true }) { Text(when {
                    download?.error != null -> "إعادة المحاولة"
                    local != null -> "دقة التنزيل"
                    video.qualities.any { VideoDownloads.hasPart(context, video, it) } -> "استئناف التنزيل"
                    else -> "تحميل"
                }, fontFamily = SettingsFont, color = VCyan) }
            }
            if (download != null) {
                if (download.running || download.done < download.total) {
                    LinearProgressIndicator(progress = { videoDownloadProgress(download.done, download.total) }, modifier = Modifier.fillMaxWidth(), color = VCyan)
                    Text("${if (download.running) "جارٍ التنزيل" else if (download.error == null) "متوقف مؤقتًا" else "لم يكتمل التنزيل"} · ${videoBytes(download.done)} / ${videoBytes(download.total)}",
                        color = Color(0xFF77798B), fontFamily = SettingsFont, fontSize = 11.sp)
                }
                download.error?.let { Text(it, color = Color(0xFFB3261E), fontFamily = SettingsFont, fontSize = 12.sp) }
            }
        }
    }
    if (qualityMenu) AlertDialog(onDismissRequest = { qualityMenu = false }, title = { Text("دقة التنزيل", fontFamily = SettingsFont) },
        text = { Column { video.qualities.forEach { q ->
            TextButton(onClick = {
                qualityMenu = false
                if (local != null && !VideoLibrary.matchesQuality(context, video, q)) replace = q
                else if (local == null) VideoDownloads.enqueue(context, video, q)
            }) { Text("${q.label} · ${videoBytes(q.bytes)}" + when {
                local != null && VideoLibrary.matchesQuality(context, video, q) -> " · محمّلة"
                VideoDownloads.hasPart(context, video, q) -> " · استئناف"
                else -> ""
            }, fontFamily = SettingsFont) }
        } } }, confirmButton = {})
    replace?.let { q -> AlertDialog(onDismissRequest = { replace = null }, title = { Text("استبدال النسخة المحمّلة؟", fontFamily = SettingsFont) },
        text = { Text("${q.label} · ${videoBytes(q.bytes)}", fontFamily = SettingsFont) },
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
