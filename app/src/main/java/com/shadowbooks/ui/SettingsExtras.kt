package com.shadowbooks.ui

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.provider.Settings
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.Sort
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.core.content.FileProvider
import com.shadowbooks.data.BookCatalog
import com.shadowbooks.data.BookVolume
import com.shadowbooks.data.StudyMaterialCatalog
import com.shadowbooks.data.StudyMaterialKind
import com.shadowbooks.reminder.StudySounds
import com.shadowbooks.store.LibraryPack
import com.shadowbooks.store.StoreContent
import com.shadowbooks.store.StoreCovers
import com.shadowbooks.store.StoreDownloadState
import com.shadowbooks.store.StoreEntry
import com.shadowbooks.store.StoreDownloader
import com.shadowbooks.store.TrashBin
import java.io.File
import java.util.Locale
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch

private val ExtraBg = Color(0xFF071326)
private val ExtraCard = Color(0xFF13233A)
private val ExtraPanel = Color(0xFF101E32)
private val ExtraLine = Color(0xFF233B5C)
private val ExtraCyan = Color(0xFF65D4FA)
private val ExtraGold = Color(0xFFFFC86B)
private val ExtraMint = Color(0xFF91E6C2)
private val ExtraMuted = Color(0xFF9DADC0)
private val ExtraDanger = Color(0xFFFF9D9D)
private val ExtraFont = SettingsFont

/** A downloaded file the student tapped inside the settings sheets; the app
 *  root watches this and routes it into the reader, from any screen. */
object SettingsOpenRequest {
    var pending by mutableStateOf<PendingDownloadedOpen?>(null)
    var pendingAutomaticQuizBookNumber by mutableStateOf<Int?>(null)

    data class PendingDownloadedOpen(val volume: BookVolume, val fromResources: Boolean)
}

/**
 * «التنزيل من غير قيود»: one tap takes the student straight to the phone's
 * own switch — battery exemption first, so downloads run without problems.
 */
fun openUnrestrictedDownload(context: Context) {
    val intents = listOf(
        Intent(
            Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS,
            Uri.parse("package:" + context.packageName),
        ),
        Intent(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS),
        Intent(
            Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
            Uri.parse("package:" + context.packageName),
        ),
    )
    for (intent in intents) {
        try {
            context.startActivity(intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
            return
        } catch (e: Exception) {
            // Try the next door until the phone opens one.
        }
    }
}

/** Same edge-to-edge RTL room/navigation as TrashScreen; no nested compact sheet. */
@Composable
private fun FilesSettingsRoom(
    title: String,
    onDismiss: () -> Unit,
    canDismiss: Boolean = true,
    actions: @Composable RowScope.() -> Unit = {},
    content: @Composable ColumnScope.() -> Unit,
) {
    Dialog(
        onDismissRequest = { if (canDismiss) onDismiss() },
        properties = DialogProperties(usePlatformDefaultWidth = false, decorFitsSystemWindows = false,
            dismissOnBackPress = canDismiss, dismissOnClickOutside = false),
    ) {
        CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Rtl) {
            BackHandler { if (canDismiss) onDismiss() }
            Column(Modifier.fillMaxSize().background(ExtraBg).safeDrawingPadding()) {
                Row(Modifier.fillMaxWidth().background(ExtraCard).padding(horizontal = 10.dp, vertical = 9.dp),
                    verticalAlignment = Alignment.CenterVertically) {
                    IconButton(onClick = onDismiss, enabled = canDismiss) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "رجوع",
                            tint = if (canDismiss) ExtraCyan else ExtraMuted)
                    }
                    Text(title, modifier = Modifier.weight(1f), color = Color.White,
                        fontFamily = ExtraFont, fontWeight = FontWeight.ExtraBold, fontSize = 20.sp)
                    actions()
                }
                content()
            }
        }
    }
}

@Composable
private fun FileRoomStat(label: String, value: String, modifier: Modifier = Modifier, tint: Color = ExtraCyan) {
    Column(modifier.clip(RoundedCornerShape(16.dp)).background(ExtraCard).padding(12.dp),
        verticalArrangement = Arrangement.spacedBy(5.dp)) {
        Text(value, color = tint, fontFamily = ExtraFont, fontWeight = FontWeight.ExtraBold,
            fontSize = 17.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
        Text(label, color = ExtraMuted, fontFamily = ExtraFont, fontSize = 12.sp)
    }
}

@Composable
private fun FileRoomEmpty(icon: ImageVector, title: String, modifier: Modifier = Modifier) {
    Column(modifier.padding(24.dp), horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(14.dp)) {
        Box(Modifier.size(80.dp).clip(CircleShape).background(ExtraCard), contentAlignment = Alignment.Center) {
            Icon(icon, contentDescription = null, tint = ExtraCyan, modifier = Modifier.size(34.dp))
        }
        Text(title, color = ExtraMuted, fontFamily = ExtraFont, fontSize = 16.sp)
    }
}

@Composable
fun DownloadedFilesScreen(onDismiss: () -> Unit, onOpenFile: () -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    DisposableEffect(Unit) { onDispose { StudySounds.stopPreview() } }
    val installedVersion = StoreContent.installedVersion
    val trashVersion = TrashBin.version
    val entries = remember(installedVersion, trashVersion) { StoreContent.downloadedEntries(context).filterNot { it.isVideo } }
    var showVideos by rememberSaveable { mutableStateOf(false) }
    var catalogEntries by remember { mutableStateOf(StoreContent.cachedCatalog(context)) }
    var refreshing by remember { mutableStateOf(false) }
    var refreshFailed by remember { mutableStateOf(false) }
    suspend fun refresh() {
        if (refreshing) return
        refreshing = true
        refreshFailed = false
        try {
            StoreContent.refreshCatalog(context).onSuccess { fresh ->
                if (fresh.isNotEmpty()) catalogEntries = fresh
            }.onFailure { refreshFailed = true }
        } finally { refreshing = false }
    }
    LaunchedEffect(Unit) { refresh() }
    val catalogByDest = remember(catalogEntries) { catalogEntries.associateBy(StoreEntry::dest) }
    val updates = remember(entries, catalogByDest, installedVersion) {
        entries.filter { entry -> catalogByDest[entry.dest]?.let { StoreContent.hasUpdate(context, it) } == true }
            .map(StoreEntry::dest).toSet()
    }
    val titles = remember(entries) { entries.associate { it.dest to downloadedTitle(it) } }
    var query by rememberSaveable { mutableStateOf("") }
    var filter by rememberSaveable { mutableStateOf(DownloadedFileFilter.All) }
    var sort by rememberSaveable { mutableStateOf(DownloadedFileSort.Name) }
    var showSort by remember { mutableStateOf(false) }
    var deleteTarget by remember { mutableStateOf<StoreEntry?>(null) }
    val visible = remember(entries, titles, updates, query, filter, sort) {
        visibleDownloadedFiles(entries, titles, updates, query, filter, sort)
    }
    FilesSettingsRoom(title = "الملفات المحمّلة", onDismiss = onDismiss, actions = {
        IconButton(onClick = { scope.launch { refresh() } }, enabled = !refreshing) {
            Icon(Icons.Filled.Refresh, contentDescription = "تحديث القائمة", tint = ExtraCyan)
        }
    }) {
        if (refreshing) LinearProgressIndicator(modifier = Modifier.fillMaxWidth(), color = ExtraCyan, trackColor = ExtraLine)
        Row(Modifier.fillMaxWidth().padding(16.dp), horizontalArrangement = Arrangement.spacedBy(9.dp)) {
            FileRoomStat("الملفات", "${entries.size}", Modifier.weight(1f))
            FileRoomStat("المساحة", formatExtraSize(entries.sumOf { it.size }), Modifier.weight(1f), ExtraMint)
            FileRoomStat("تحديثات", "${updates.size}", Modifier.weight(1f), ExtraGold)
        }
        Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp), verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            OutlinedTextField(value = query, onValueChange = { query = it }, singleLine = true,
                modifier = Modifier.weight(1f), shape = RoundedCornerShape(16.dp),
                textStyle = LocalTextStyle.current.copy(fontFamily = ExtraFont),
                placeholder = { Text("بحث", fontFamily = ExtraFont) },
                leadingIcon = { Icon(Icons.Filled.Search, contentDescription = null) },
                trailingIcon = { if (query.isNotEmpty()) IconButton(onClick = { query = "" }) {
                    Icon(Icons.Filled.Close, contentDescription = "مسح البحث")
                } },
                colors = OutlinedTextFieldDefaults.colors(focusedTextColor = Color.White,
                    unfocusedTextColor = Color.White, focusedBorderColor = ExtraCyan,
                    unfocusedBorderColor = ExtraLine, cursorColor = ExtraCyan,
                    focusedLeadingIconColor = ExtraCyan, unfocusedLeadingIconColor = ExtraMuted,
                    focusedTrailingIconColor = ExtraCyan, unfocusedTrailingIconColor = ExtraMuted))
            Box {
                IconButton(onClick = { showSort = true }) {
                    Icon(Icons.AutoMirrored.Filled.Sort, contentDescription = "ترتيب الملفات", tint = ExtraCyan)
                }
                DropdownMenu(expanded = showSort, onDismissRequest = { showSort = false }) {
                    DownloadedFileSort.entries.forEach { option ->
                        DropdownMenuItem(text = { Text(option.label, fontFamily = ExtraFont) },
                            trailingIcon = { if (option == sort) Icon(Icons.Filled.Check, contentDescription = "محدد") },
                            onClick = { sort = option; showSort = false })
                    }
                }
            }
        }
        Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(horizontal = 16.dp),
            horizontalArrangement = Arrangement.spacedBy(7.dp)) {
            if (com.shadowbooks.BuildConfig.BUILD_TYPE == "trial") FilterChip(selected = false, onClick = { showVideos = true },
                label = { Text("الفيديوهات", fontFamily = ExtraFont) },
                colors = FilterChipDefaults.filterChipColors(containerColor = ExtraPanel, labelColor = ExtraCyan))
            DownloadedFileFilter.entries.forEach { option ->
                FilterChip(selected = filter == option, onClick = { filter = option },
                    label = { Text(option.label, fontFamily = ExtraFont) },
                    colors = FilterChipDefaults.filterChipColors(containerColor = ExtraPanel, labelColor = ExtraMuted,
                        selectedContainerColor = ExtraCyan, selectedLabelColor = ExtraBg))
            }
        }
        Row(Modifier.fillMaxWidth().padding(horizontal = 18.dp), verticalAlignment = Alignment.CenterVertically) {
            Text("${visible.size} ملف", modifier = Modifier.weight(1f), color = ExtraMuted, fontFamily = ExtraFont, fontSize = 12.sp)
            if (updates.isNotEmpty()) TextButton(onClick = {
                updates.forEach { dest -> catalogByDest[dest]?.let { StoreDownloader.enqueue(context, it) } }
            }) { Text("تحديث الكل", color = ExtraCyan, fontFamily = ExtraFont) }
        }
        if (refreshFailed) Text("تعذّر تحديث القائمة", color = ExtraGold, fontFamily = ExtraFont,
            fontSize = 12.sp, modifier = Modifier.padding(horizontal = 18.dp, vertical = 5.dp))
        if (visible.isEmpty()) {
            Box(Modifier.weight(1f).fillMaxWidth(), contentAlignment = Alignment.Center) {
                FileRoomEmpty(Icons.Filled.FolderOpen, if (entries.isEmpty()) "لا ملفات محمّلة" else "لا نتائج")
            }
        } else {
            LazyColumn(Modifier.weight(1f).fillMaxWidth(), contentPadding = PaddingValues(start = 16.dp, end = 16.dp, bottom = 20.dp),
                verticalArrangement = Arrangement.spacedBy(9.dp)) {
                items(visible, key = StoreEntry::dest) { entry ->
                    val catalog = catalogByDest[entry.dest]
                    DownloadedFileRow(entry = entry, catalogEntry = catalog, hasUpdate = entry.dest in updates,
                        onUpdate = { if (catalog != null) StoreDownloader.enqueue(context, catalog) },
                        onDelete = { deleteTarget = entry }, onOpen = onOpenFile)
                }
            }
        }
    }
    if (showVideos) Dialog(onDismissRequest = { showVideos = false }, properties = DialogProperties(usePlatformDefaultWidth = false, decorFitsSystemWindows = false)) {
        com.shadowbooks.video.VideoLessonsScreen(0, onBack = { showVideos = false }, downloadsOnly = true)
    }
    deleteTarget?.let { entry ->
        AlertDialog(onDismissRequest = { deleteTarget = null }, containerColor = ExtraCard,
            title = { Text("نقل إلى السلة؟", color = Color.White, fontFamily = ExtraFont) },
            text = { Text(downloadedTitle(entry), color = ExtraMuted, fontFamily = ExtraFont) },
            confirmButton = { TextButton(onClick = {
                deleteTarget = null
                StudySounds.stopPreview()
                StoreDownloader.cancel(entry.dest)
                if (!TrashBin.moveToTrash(context, entry)) {
                    android.widget.Toast.makeText(context, "تعذّر النقل إلى السلة", android.widget.Toast.LENGTH_SHORT).show()
                }
            }) { Text("نقل إلى السلة", color = ExtraDanger, fontFamily = ExtraFont) } },
            dismissButton = { TextButton(onClick = { deleteTarget = null }) { Text("إلغاء", color = ExtraCyan, fontFamily = ExtraFont) } })
    }
}

@Composable
private fun DownloadedFileRow(
    entry: StoreEntry,
    catalogEntry: StoreEntry?,
    hasUpdate: Boolean,
    onUpdate: () -> Unit,
    onDelete: () -> Unit,
    onOpen: () -> Unit,
) {
    val context = LocalContext.current
    val downloadState = StoreDownloader.states[entry.dest]
    val running = downloadState as? StoreDownloadState.Running
    val paused = downloadState as? StoreDownloadState.Paused
    val failed = downloadState as? StoreDownloadState.Failed
    var cover by remember(entry.dest) { mutableStateOf(StoreCovers.peek(entry.dest)) }
    LaunchedEffect(entry.dest) {
        if (!entry.isExamModel && !entry.isAlarmSound && cover == null) {
            cover = StoreCovers.loadForDest(context, entry.dest)
        }
    }
    val title = remember(entry.dest, entry.packTitle, entry.soundTitle) { downloadedTitle(entry) }
    val sectionLabel = when {
        entry.isExamModel -> "الاختبار الآلي · " +
            entry.examSubjectNumber?.let(StudyMaterialCatalog::automaticQuizGroupTitle).orEmpty()
        entry.isAlarmSound -> "صوت منبّه"
        entry.dest.startsWith("books/study/summaries/") -> "ملخصات"
        entry.dest.startsWith("books/study/exams/") -> "اختبارات"
        else -> "المكتبة"
    }
    Column(
        Modifier.fillMaxWidth()
            .clip(RoundedCornerShape(14.dp))
            .background(ExtraPanel)
            .clickable(role = Role.Button) {
                if (entry.isExamModel) {
                    SettingsOpenRequest.pendingAutomaticQuizBookNumber = entry.examSubjectNumber
                    onOpen()
                } else if (entry.isAlarmSound) {
                    StudySounds.togglePreview(context, StudySounds.storeKey(entry.dest))
                } else {
                    val isStudy = entry.dest.startsWith("books/study/")
                    val kind = if (entry.dest.contains("/summaries/")) {
                        StudyMaterialKind.Summary
                    } else {
                        StudyMaterialKind.Exam
                    }
                    SettingsOpenRequest.pending = SettingsOpenRequest.PendingDownloadedOpen(
                        volume = BookVolume(
                            title = title,
                            fileName = entry.dest.removePrefix("books/"),
                            description = if (isStudy) kind.label else "",
                        ),
                        fromResources = isStudy,
                    )
                    onOpen()
                }
            }
            .padding(horizontal = 9.dp, vertical = 8.dp),
        verticalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        Row(
            Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Box(
                Modifier.size(width = 44.dp, height = 56.dp)
                    .clip(RoundedCornerShape(8.dp))
                    .background(Color(0xFF1B2C47)),
                contentAlignment = Alignment.Center,
            ) {
                val bitmap = cover
                if (entry.isExamModel) {
                    Icon(Icons.Filled.Bolt, contentDescription = null, tint = ExtraGold, modifier = Modifier.size(24.dp))
                } else if (entry.isAlarmSound) {
                    Icon(Icons.Filled.MusicNote, contentDescription = null, tint = ExtraCyan, modifier = Modifier.size(24.dp))
                } else if (bitmap != null) {
                    Image(
                        bitmap.asImageBitmap(),
                        contentDescription = null,
                        modifier = Modifier.fillMaxWidth().height(56.dp),
                        contentScale = ContentScale.Fit,
                    )
                } else {
                    Icon(Icons.Filled.MenuBook, contentDescription = null, tint = ExtraMuted, modifier = Modifier.size(20.dp))
                }
            }
            Spacer(Modifier.width(9.dp))
            Column(Modifier.weight(1f)) {
                Text(
                    title,
                    color = Color.White,
                    fontFamily = ExtraFont,
                    fontWeight = FontWeight.Bold,
                    fontSize = 13.sp,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
                Text(
                    "$sectionLabel · ${formatExtraSize(entry.size)}",
                    color = if (sectionLabel == "المكتبة") ExtraCyan else ExtraMint,
                    fontFamily = ExtraFont,
                    fontSize = 11.sp,
                )
                if (hasUpdate && catalogEntry != null && running == null && failed == null) {
                    Text(
                        "تحديث متاح · ${formatExtraSize(catalogEntry.size)}",
                        color = ExtraGold,
                        fontFamily = ExtraFont,
                        fontSize = 10.sp,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
            if (hasUpdate || running != null || paused != null) {
                TextButton(
                    onClick = {
                        if (running != null) StoreDownloader.pause(entry.dest) else onUpdate()
                    },
                ) {
                    Text(
                        when {
                            running != null -> "إيقاف"
                            paused != null -> "استئناف"
                            failed != null -> "إعادة"
                            else -> "تحديث"
                        },
                        color = if (running != null) ExtraCyan else Color(0xFFFFB74D),
                        fontFamily = ExtraFont,
                        fontWeight = FontWeight.ExtraBold,
                        fontSize = 12.sp,
                    )
                }
            } else {
                Text(
                    if (entry.isAlarmSound) {
                        if (StudySounds.previewingKey == StudySounds.storeKey(entry.dest)) "إيقاف" else "تشغيل"
                    } else "فتح",
                    color = ExtraGold,
                    fontFamily = ExtraFont,
                    fontWeight = FontWeight.Bold,
                    fontSize = 13.sp,
                )
            }
            IconButton(onClick = onDelete) {
                Icon(Icons.Filled.DeleteOutline, contentDescription = "حذف", tint = Color(0xFFFF9D9D), modifier = Modifier.size(19.dp))
            }
        }
        if (running != null || paused != null) {
            val done = running?.done ?: paused?.done ?: 0L
            val total = running?.total ?: paused?.total ?: catalogEntry?.size ?: 0L
            LinearProgressIndicator(
                progress = { if (total > 0L) (done.toFloat() / total).coerceIn(0f, 1f) else 0f },
                modifier = Modifier.fillMaxWidth(),
                color = ExtraCyan,
            )
            Text(
                if (running != null) {
                    "جارٍ التحديث... ${formatExtraSize(done)} من ${formatExtraSize(total)}"
                } else {
                    "متوقف مؤقتًا · ${formatExtraSize(done)} من ${formatExtraSize(total)}"
                },
                color = ExtraMuted,
                fontFamily = ExtraFont,
                fontSize = 10.sp,
            )
        } else if (failed != null) {
            Text(
                failed.message,
                color = Color(0xFFFF9D9D),
                fontFamily = ExtraFont,
                fontSize = 10.sp,
            )
        }
    }
}

private fun downloadedTitle(entry: StoreEntry): String {
    if (entry.isExamModel && entry.packTitle.isNotBlank()) return entry.packTitle
    if (entry.isAlarmSound) {
        return entry.soundTitle.ifBlank { StoreContent.defaultAlarmSoundTitle(entry.dest) }
    }
    BookCatalog.books.forEach { book ->
        val volumes = book.volumes.ifEmpty { listOf(BookVolume(book.title, book.fileName)) }
        volumes.firstOrNull { "books/${it.fileName}" == entry.dest }?.let { return it.title }
        if ("books/${book.fileName}" == entry.dest) return book.title
    }
    return entry.fileName.substringBeforeLast('.').replace('_', ' ').replace('-', ' ')
}

/** Full-screen transfer workspace. Progress/results stay in the room rather than stacking dialogs. */
@Composable
fun FileTransferScreen(onDismiss: () -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val installedVersion = StoreContent.installedVersion
    val entries = remember(installedVersion) { StoreContent.downloadedEntries(context) }
    var operation by remember { mutableStateOf<String?>(null) }
    val busy = operation != null
    var progress by remember { mutableFloatStateOf(0f) }
    var sequence by remember { mutableIntStateOf(0) }
    var imported by remember { mutableStateOf<LibraryPack.ImportResult?>(null) }
    var exported by remember { mutableStateOf<LibraryPack.ExportResult?>(null) }
    var error by remember { mutableStateOf<String?>(null) }

    fun sharePack(file: File) {
        try {
            val uri = FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", file)
            val intent = Intent(Intent.ACTION_SEND).setType("application/zip")
                .putExtra(Intent.EXTRA_STREAM, uri)
                .apply { clipData = android.content.ClipData.newUri(context.contentResolver, file.name, uri) }
                .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            context.startActivity(Intent.createChooser(intent, "إرسال الحزمة"))
        } catch (e: Exception) { error = "تعذّر فتح المشاركة" }
    }

    fun startImport(uri: Uri) {
        if (operation != null) return
        sequence += 1
        val run = sequence
        operation = "جارٍ الاستيراد"
        progress = 0f
        error = null
        imported = null
        exported = null
        scope.launch {
            try {
                imported = LibraryPack.import(context, uri) { value ->
                    scope.launch(Dispatchers.Main.immediate) {
                        if (run == sequence && operation != null) progress = normalizedTransferProgress(value)
                    }
                }
            } catch (e: CancellationException) { throw e
            } catch (e: Exception) {
                error = if (e is LibraryPack.PackException) e.message else "تعذّر استيراد الحزمة"
            } finally { operation = null }
        }
    }

    fun startExport() {
        if (operation != null || entries.isEmpty()) return
        sequence += 1
        val run = sequence
        operation = "جارٍ تجهيز الحزمة"
        progress = 0f
        error = null
        imported = null
        exported = null
        scope.launch {
            try {
                exported = LibraryPack.export(context) { value ->
                    scope.launch(Dispatchers.Main.immediate) {
                        if (run == sequence && operation != null) progress = normalizedTransferProgress(value)
                    }
                }
            } catch (e: CancellationException) { throw e
            } catch (e: Exception) {
                error = if (e is LibraryPack.PackException) e.message else "تعذّر تجهيز الحزمة"
            } finally { operation = null }
        }
    }
    val importPicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) startImport(uri)
    }
    FilesSettingsRoom(title = "إرسال واستيراد الملفات", onDismiss = onDismiss, canDismiss = !busy) {
        Column(Modifier.weight(1f).fillMaxWidth().verticalScroll(rememberScrollState()).padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp)) {
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                FileRoomStat("الملفات المحمّلة", "${entries.size}", Modifier.weight(1f))
                FileRoomStat("المساحة", formatExtraSize(entries.sumOf { it.size }), Modifier.weight(1f), ExtraMint)
            }
            TransferAction(title = "إرسال", value = "${entries.size} ملف", icon = Icons.Filled.Share,
                color = ExtraCyan, enabled = !busy && entries.isNotEmpty(), onClick = ::startExport)
            TransferAction(title = "استيراد", value = "ZIP", icon = Icons.Filled.FileDownload,
                color = ExtraMint, enabled = !busy, onClick = { importPicker.launch(arrayOf("*/*")) })
            if (busy) {
                TransferStatusCard {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        CircularProgressIndicator(Modifier.size(22.dp), color = ExtraCyan, strokeWidth = 2.dp)
                        Text(operation.orEmpty(), color = Color.White, fontFamily = ExtraFont, fontWeight = FontWeight.Bold)
                    }
                    LinearProgressIndicator(progress = { progress }, modifier = Modifier.fillMaxWidth(),
                        color = ExtraCyan, trackColor = ExtraLine)
                    Text("${(progress * 100).toInt()}٪", color = ExtraCyan, fontFamily = ExtraFont, fontSize = 14.sp)
                }
            }
            error?.let { message ->
                TransferStatusCard {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Icon(Icons.Filled.ErrorOutline, contentDescription = null, tint = ExtraDanger)
                        Text(message, color = ExtraDanger, fontFamily = ExtraFont, fontSize = 14.sp, modifier = Modifier.weight(1f))
                        IconButton(onClick = { error = null }) { Icon(Icons.Filled.Close, contentDescription = "إغلاق التنبيه", tint = ExtraMuted) }
                    }
                }
            }
            imported?.let { result ->
                TransferStatusCard {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Icon(if (result.failed > 0) Icons.Filled.ErrorOutline else Icons.Filled.CheckCircle,
                            contentDescription = null, tint = if (result.failed > 0) ExtraGold else ExtraMint)
                        Text(if (result.failed > 0) "اكتمل جزئيًا" else "اكتمل الاستيراد", color = Color.White,
                            fontFamily = ExtraFont, fontWeight = FontWeight.Bold)
                    }
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(7.dp)) {
                        FileRoomStat("جديد", "${result.imported}", Modifier.weight(1f), ExtraMint)
                        FileRoomStat("موجود", "${result.skipped}", Modifier.weight(1f), ExtraCyan)
                        FileRoomStat("تعذّر", "${result.failed}", Modifier.weight(1f), if (result.failed > 0) ExtraDanger else ExtraMuted)
                    }
                }
            }
            exported?.let { result ->
                TransferStatusCard {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Icon(Icons.Filled.FolderZip, contentDescription = null, tint = ExtraCyan)
                        Text("الحزمة جاهزة", color = Color.White, fontFamily = ExtraFont, fontWeight = FontWeight.Bold)
                    }
                    Text(LibraryPack.PACK_FILE_NAME, color = ExtraMuted, fontFamily = ExtraFont, fontSize = 13.sp)
                    Text("${result.count} ملف · ${formatExtraSize(result.bytes)}", color = ExtraMint, fontFamily = ExtraFont, fontSize = 13.sp)
                    if (result.savedToDownloads) Text("محفوظة في التنزيلات", color = ExtraMuted, fontFamily = ExtraFont, fontSize = 12.sp)
                    Button(onClick = { sharePack(result.file) }, modifier = Modifier.fillMaxWidth(),
                        colors = ButtonDefaults.buttonColors(containerColor = ExtraCyan, contentColor = ExtraBg),
                        shape = RoundedCornerShape(13.dp)) {
                        Icon(Icons.Filled.Share, contentDescription = null, modifier = Modifier.size(20.dp))
                        Spacer(Modifier.width(8.dp))
                        Text("إرسال الحزمة", fontFamily = ExtraFont, fontWeight = FontWeight.Bold)
                    }
                }
            }
        }
    }
}

@Composable
private fun TransferAction(title: String, value: String, icon: ImageVector, color: Color, enabled: Boolean, onClick: () -> Unit) {
    Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(22.dp)).background(ExtraCard)
        .clickable(enabled = enabled, role = Role.Button, onClick = onClick).padding(20.dp),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(16.dp)) {
        Box(Modifier.size(58.dp).clip(RoundedCornerShape(18.dp)).background(color.copy(alpha = if (enabled) 0.13f else 0.04f)),
            contentAlignment = Alignment.Center) {
            Icon(icon, contentDescription = null, tint = if (enabled) color else ExtraMuted, modifier = Modifier.size(27.dp))
        }
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(5.dp)) {
            Text(title, color = if (enabled) Color.White else ExtraMuted, fontFamily = ExtraFont,
                fontWeight = FontWeight.ExtraBold, fontSize = 20.sp)
            Text(value, color = ExtraMuted, fontFamily = ExtraFont, fontSize = 13.sp)
        }
        Icon(Icons.Filled.ChevronLeft, contentDescription = null, tint = if (enabled) color else ExtraMuted)
    }
}

@Composable
private fun TransferStatusCard(content: @Composable ColumnScope.() -> Unit) {
    Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(20.dp)).background(ExtraPanel).padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(13.dp), content = content)
}

private fun formatExtraSize(bytes: Long): String {
    if (bytes < 1024L) return "$bytes بايت"
    val megabytes = bytes / 1_048_576.0
    return if (megabytes < 1024.0) String.format(Locale.US, "%.1f ميجا", megabytes)
    else String.format(Locale.US, "%.2f جيجا", megabytes / 1024.0)
}
