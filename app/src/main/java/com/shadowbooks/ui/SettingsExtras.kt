package com.shadowbooks.ui

import android.content.Context
import android.widget.Toast
import android.content.Intent
import android.net.Uri
import android.provider.Settings
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Bolt
import androidx.compose.material.icons.filled.DeleteOutline
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.MenuBook
import androidx.compose.material.icons.filled.Headphones
import androidx.compose.material.icons.filled.MusicNote
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.runtime.DisposableEffect
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.core.content.FileProvider
import com.shadowbooks.R
import com.shadowbooks.data.BookCatalog
import com.shadowbooks.data.BookVolume
import com.shadowbooks.data.StudyMaterialCatalog
import com.shadowbooks.data.StudyMaterialKind
import com.shadowbooks.reminder.StudySounds
import com.shadowbooks.store.LibraryPack
import com.shadowbooks.store.StoreContent
import com.shadowbooks.ui.reader.NarrationTimeline
import com.shadowbooks.store.StoreCovers
import com.shadowbooks.store.StoreDownloadState
import com.shadowbooks.store.StoreEntry
import com.shadowbooks.store.StoreDownloader
import com.shadowbooks.store.TrashBin
import java.io.File
import java.util.Locale
import kotlinx.coroutines.launch

private val ExtraCard = Color(0xFF13233A)
private val ExtraPanel = Color(0xFF101E32)
private val ExtraCyan = Color(0xFF65D4FA)
private val ExtraGold = Color(0xFFFFC86B)
private val ExtraMint = Color(0xFF91E6C2)
private val ExtraMuted = Color(0xFF9DADC0)
private val ExtraFont = FontFamily(
    Font(R.font.tajawal_regular),
    Font(R.font.tajawal_extrabold, FontWeight.ExtraBold),
)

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

/**
 * The downloaded-files shelf that used to live behind the store's «المحمّلة»
 * tab — now a bright little room inside the settings, right below the trash.
 */
@Composable
fun DownloadedFilesSheet(onDismiss: () -> Unit, onOpenFile: () -> Unit) {
    val context = LocalContext.current
    // Which narration is open in its little player right now (null = none).
    var previewingNarration by remember { mutableStateOf<String?>(null) }
    DisposableEffect(Unit) {
        onDispose {
            StudySounds.stopPreview()
            previewingNarration = null
        }
    }
    val installedVersion = StoreContent.installedVersion
    val trashVersion = TrashBin.version
    val entries = remember(installedVersion, trashVersion) {
        StoreContent.downloadedEntries(context)
    }
    var catalogEntries by remember { mutableStateOf(StoreContent.cachedCatalog(context)) }
    LaunchedEffect(Unit) {
        StoreContent.refreshCatalog(context).onSuccess { fresh ->
            if (fresh.isNotEmpty()) catalogEntries = fresh
        }
    }
    val catalogByDest = remember(catalogEntries) { catalogEntries.associateBy(StoreEntry::dest) }
    val updateCount = remember(entries, catalogByDest, installedVersion) {
        entries.count { entry ->
            val cat = catalogByDest[entry.dest]
            cat != null && StoreContent.hasUpdate(context, cat)
        }
    }
    var deleteTarget by remember { mutableStateOf<StoreEntry?>(null) }

    Dialog(onDismissRequest = onDismiss) {
        Column(
            Modifier.fillMaxWidth(0.92f)
                .clip(RoundedCornerShape(20.dp))
                .background(ExtraCard)
                .padding(horizontal = 14.dp, vertical = 12.dp),
        ) {
            Box(
                Modifier.fillMaxWidth()
                    .clip(RoundedCornerShape(14.dp))
                    .background(
                        Brush.horizontalGradient(
                            listOf(Color(0xFF0E5E78), Color(0xFF147B69), Color(0xFF765521)),
                        ),
                    )
                    .padding(horizontal = 12.dp, vertical = 10.dp),
            ) {
                Column {
                    Text(
                        "الملفات المحمّلة",
                        color = Color.White,
                        fontFamily = ExtraFont,
                        fontWeight = FontWeight.ExtraBold,
                        fontSize = 17.sp,
                    )
                    Text(
                        when {
                            entries.isEmpty() -> "لا ملفات منزّلة بعد"
                            updateCount > 0 -> "${entries.size} ملف على هذا الهاتف · تحديث متاح لـ $updateCount"
                            else -> "${entries.size} ملف على هذا الهاتف"
                        },
                        color = Color(0xFFE8F6FF),
                        fontFamily = ExtraFont,
                        fontSize = 12.sp,
                    )
                }
            }
            Spacer(Modifier.height(10.dp))
            if (entries.isEmpty()) {
                Text(
                    "لا ملفات منزّلة بعد",
                    color = ExtraMuted,
                    fontFamily = ExtraFont,
                    fontSize = 13.sp,
                    modifier = Modifier.padding(vertical = 8.dp),
                )
            } else {
                Column(
                    Modifier.heightIn(max = 430.dp).verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    entries.forEach { entry ->
                        val catalogEntry = catalogByDest[entry.dest]
                        DownloadedFileRow(
                            entry = entry,
                            catalogEntry = catalogEntry,
                            hasUpdate = catalogEntry != null && StoreContent.hasUpdate(context, catalogEntry),
                            onUpdate = {
                                if (catalogEntry != null) {
                                    StoreDownloader.enqueue(context, catalogEntry)
                                }
                            },
                            onDelete = { deleteTarget = entry },
                            onOpen = onOpenFile,
                            previewing = previewingNarration == entry.dest,
                            onPreview = {
                                previewingNarration =
                                    if (previewingNarration == entry.dest) null else entry.dest
                            },
                            onClosePreview = { previewingNarration = null },
                        )
                    }
                }
            }
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
                TextButton(onClick = onDismiss) {
                    Text("إغلاق", color = ExtraCyan, fontFamily = ExtraFont, fontSize = 13.sp)
                }
            }
        }
    }

    deleteTarget?.let { entry ->
        ConfirmTwiceDialog(
            what = entry.fileName.substringBeforeLast('.').replace('_', ' ').replace('-', ' '),
            note = "سينتقل إلى سلة المحذوفات في الإعدادات، ويمكنك استرجاعه منها خلال شهر.",
            onDismiss = { deleteTarget = null },
            onConfirmed = {
                deleteTarget = null
                StoreDownloader.cancel(entry.dest)
                TrashBin.moveToTrash(context, entry)
            },
        )
    }
}

/**
 * True when a narration can drive the pages of a book the app has: the timings
 * are on the device, and the audio belongs to that book.
 */
private fun isPageSynced(context: Context, entry: StoreEntry): Boolean {
    if (NarrationTimeline.load(context) == null) return false
    val book = BookCatalog.books.firstOrNull { entry.audioBook == "books/${it.fileName}" }
    return book != null && StoreContent.narrationForBook(context, book)?.dest == entry.dest
}

/** True when the recording's bytes are on the phone, so it can be played here. */
private fun isPlayableInPlace(context: Context, entry: StoreEntry): Boolean =
    narrationFile(context, entry) != null

/** The recording's file, downloaded or unpacked from the APK. */
private fun narrationFile(context: Context, entry: StoreEntry) =
    StoreContent.narrationFile(context, entry)

@Composable
private fun DownloadedFileRow(
    entry: StoreEntry,
    catalogEntry: StoreEntry?,
    hasUpdate: Boolean,
    onUpdate: () -> Unit,
    onDelete: () -> Unit,
    onOpen: () -> Unit,
    previewing: Boolean,
    onPreview: () -> Unit,
    onClosePreview: () -> Unit,
) {
    val context = LocalContext.current
    val downloadState = StoreDownloader.states[entry.dest]
    val running = downloadState as? StoreDownloadState.Running
    val paused = downloadState as? StoreDownloadState.Paused
    val failed = downloadState as? StoreDownloadState.Failed
    var cover by remember(entry.dest) { mutableStateOf(StoreCovers.peek(entry.dest)) }
    LaunchedEffect(entry.dest) {
        if (!entry.isExamModel && !entry.isAlarmSound && !entry.isBookNarration && cover == null) {
            cover = StoreCovers.loadForDest(context, entry.dest)
        }
    }
    val title = remember(entry.dest, entry.packTitle, entry.soundTitle) { downloadedTitle(entry) }
    val sectionLabel = when {
        entry.isExamModel -> "الاختبار الآلي · " +
            entry.examSubjectNumber?.let(StudyMaterialCatalog::automaticQuizGroupTitle).orEmpty()
        entry.isBookNarration -> "الكتاب كاملًا بصوت واحد"
        entry.isAlarmSound -> "صوت منبّه"
        entry.dest.startsWith("books/study/summaries/") -> "ملخصات"
        entry.dest.startsWith("books/study/exams/") -> "اختبارات"
        else -> "المكتبة"
    }
    Column(
        Modifier.fillMaxWidth()
            .clip(RoundedCornerShape(14.dp))
            .background(ExtraPanel)
            .clickable {
                if (entry.isExamModel) {
                    SettingsOpenRequest.pendingAutomaticQuizBookNumber = entry.examSubjectNumber
                    onOpen()
                } else if (entry.isBookNarration && !isPageSynced(context, entry) &&
                    !isPlayableInPlace(context, entry)
                ) {
                    // Nothing to open and nothing to play: say so, quietly.
                    Toast.makeText(context, "هذا التسجيل غير محمّل على الهاتف بعد", Toast.LENGTH_SHORT).show()
                } else if (entry.isBookNarration && !isPageSynced(context, entry)) {
                    // A collection with no timings: no pages to follow, so it
                    // plays right here, under its own row.
                    onPreview()
                } else if (entry.isBookNarration) {
                    // A narration of a whole book opens that book and lets
                    // «القراءة الآلية» pick the audio up from here.
                    val book = BookCatalog.books.firstOrNull { candidate ->
                        entry.audioBook == "books/${candidate.fileName}"
                    }
                    if (book != null) {
                        SettingsOpenRequest.pending = SettingsOpenRequest.PendingDownloadedOpen(
                            volume = BookVolume(book.title, book.fileName),
                            fromResources = false,
                        )
                        onOpen()
                    }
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
                } else if (entry.isBookNarration) {
                    Icon(Icons.Filled.Headphones, contentDescription = null, tint = ExtraGold, modifier = Modifier.size(24.dp))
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
                        "يتوفر تحديث (${formatExtraSize(catalogEntry.size)}) · تُحفظ النسخة القديمة بالسلة",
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
                    if (entry.isBookNarration && !isPageSynced(context, entry)) {
                        when {
                            previewing -> "إخفاء"
                            !isPlayableInPlace(context, entry) -> "ناقص"
                            else -> "استماع"
                        }
                    } else {
                        "فتح"
                    },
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
        if (previewing) {
            val file = StoreContent.narrationFile(context, entry)
            if (file != null) {
                NarrationPlayBar(
                    entry = entry,
                    file = file,
                    title = title,
                    onClose = onClosePreview,
                    modifier = Modifier.padding(top = 6.dp),
                )
            }
        }
    }
}

private fun downloadedTitle(entry: StoreEntry): String {
    if (entry.isExamModel && entry.packTitle.isNotBlank()) return entry.packTitle
    if (entry.isBookNarration && entry.audioTitle.isNotBlank()) return entry.audioTitle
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

/**
 * «إرسال واستيراد الملفات» — its own settings room, separate from the
 * downloaded shelf: send your downloaded files to a friend, or import his.
 */
@Composable
fun FileTransferSheet(onDismiss: () -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var busy by remember { mutableStateOf(false) }
    var progress by remember { mutableFloatStateOf(0f) }
    var result by remember { mutableStateOf<String?>(null) }
    var exportedPack by remember { mutableStateOf<File?>(null) }

    fun sharePack(file: File) {
        val uri = FileProvider.getUriForFile(
            context,
            "${context.packageName}.fileprovider",
            file,
        )
        val intent = Intent(Intent.ACTION_SEND)
            .setType("application/zip")
            .putExtra(Intent.EXTRA_STREAM, uri)
            .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        context.startActivity(Intent.createChooser(intent, "إرسال ملفات ShadowBooks"))
    }

    fun startImport(uri: Uri) {
        if (busy) return
        busy = true
        progress = 0f
        scope.launch {
            try {
                val imported = LibraryPack.import(context, uri) { progress = it }
                result = buildString {
                    append("تم الاستيراد: ${imported.imported} ملف جديد")
                    if (imported.skipped > 0) append("، و${imported.skipped} موجودة لديك أصلًا")
                    if (imported.failed > 0) append("، وتعذّر استيراد ${imported.failed} ملف")
                    append(". تجدها الآن في أماكنها بالمكتبة والملخصات والاختبارات.")
                }
            } catch (e: Exception) {
                result = e.message ?: "تعذّر استيراد الحزمة."
            } finally {
                busy = false
            }
        }
    }

    fun startExport() {
        if (busy) return
        busy = true
        progress = 0f
        scope.launch {
            try {
                val packed = LibraryPack.export(context) { progress = it }
                exportedPack = packed.file
                result = "تم تجهيز حزمة مكتبتك: ${packed.count} ملف " +
                    "(${formatExtraSize(packed.bytes)})." +
                    if (packed.savedToDownloads) {
                        " حُفظت نسخة منها في مجلد التنزيلات باسم " +
                            "${LibraryPack.PACK_FILE_NAME} لإعادة إرسالها في أي وقت."
                    } else {
                        ""
                    }
            } catch (e: Exception) {
                result = e.message ?: "تعذّر تجهيز الحزمة."
            } finally {
                busy = false
            }
        }
    }

    val importPicker = rememberLauncherForActivityResult(
        ActivityResultContracts.OpenDocument(),
    ) { uri -> if (uri != null) startImport(uri) }

    Dialog(onDismissRequest = onDismiss) {
        Column(
            Modifier.fillMaxWidth(0.92f)
                .clip(RoundedCornerShape(20.dp))
                .background(ExtraCard)
                .padding(horizontal = 14.dp, vertical = 12.dp),
        ) {
            Text(
                "إرسال واستيراد الملفات",
                color = Color.White,
                fontFamily = ExtraFont,
                fontWeight = FontWeight.ExtraBold,
                fontSize = 17.sp,
            )
            Text(
                "أرسل ملفاتك أو استورد ملفات زميل — بلا إنترنت",
                color = ExtraMuted,
                fontFamily = ExtraFont,
                fontSize = 12.sp,
            )
            Spacer(Modifier.height(12.dp))
            TransferAction(
                title = "إرسال",
                detail = "تجهيز ملفاتي المنزّلة في حزمة واحدة وإرسالها",
                color = ExtraCyan,
            ) { startExport() }
            Spacer(Modifier.height(8.dp))
            TransferAction(
                title = "استيراد",
                detail = "اختيار حزمة ملفات وصلتك وإضافتها إلى مكتبتي",
                color = ExtraMint,
            ) { importPicker.launch(arrayOf("*/*")) }
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
                TextButton(onClick = onDismiss) {
                    Text("إغلاق", color = ExtraCyan, fontFamily = ExtraFont, fontSize = 13.sp)
                }
            }
        }
    }

    if (busy) {
        AlertDialog(
            onDismissRequest = {},
            containerColor = ExtraCard,
            title = {
                Text("جارٍ العمل على الحزمة...", color = Color.White, fontFamily = ExtraFont, fontWeight = FontWeight.Bold)
            },
            text = {
                Column {
                    LinearProgressIndicator(
                        progress = { progress },
                        color = ExtraCyan,
                        modifier = Modifier.fillMaxWidth(),
                    )
                    Text(
                        "${(progress * 100).toInt()}٪",
                        color = ExtraMuted,
                        fontFamily = ExtraFont,
                        fontSize = 13.sp,
                        modifier = Modifier.padding(top = 8.dp),
                    )
                }
            },
            confirmButton = {},
        )
    }

    result?.let { message ->
        AlertDialog(
            onDismissRequest = { result = null; exportedPack = null },
            containerColor = ExtraCard,
            title = {
                Text("مكتبة ShadowBooks", color = Color.White, fontFamily = ExtraFont, fontWeight = FontWeight.Bold)
            },
            text = { Text(message, color = ExtraMuted, fontFamily = ExtraFont, fontSize = 14.sp) },
            confirmButton = {
                if (exportedPack != null) {
                    TextButton(onClick = {
                        val file = exportedPack
                        result = null
                        exportedPack = null
                        if (file != null) sharePack(file)
                    }) {
                        Text("إرسال الآن", color = ExtraCyan, fontFamily = ExtraFont)
                    }
                }
                TextButton(onClick = { result = null; exportedPack = null }) {
                    Text("حسنًا", color = ExtraCyan, fontFamily = ExtraFont)
                }
            },
        )
    }
}

@Composable
private fun TransferAction(title: String, detail: String, color: Color, onClick: () -> Unit) {
    Column(
        Modifier.fillMaxWidth()
            .clip(RoundedCornerShape(16.dp))
            .background(ExtraPanel)
            .clickable(onClick = onClick)
            .padding(horizontal = 14.dp, vertical = 14.dp),
    ) {
        Text(title, color = color, fontFamily = ExtraFont, fontWeight = FontWeight.ExtraBold, fontSize = 17.sp)
        Text(detail, color = ExtraMuted, fontFamily = ExtraFont, fontSize = 12.sp)
    }
}

private fun formatExtraSize(bytes: Long): String {
    if (bytes < 1024L) return "$bytes بايت"
    val megabytes = bytes / 1_048_576.0
    return if (megabytes < 1024.0) {
        String.format(Locale.US, "%.1f ميجا", megabytes)
    } else {
        String.format(Locale.US, "%.2f جيجا", megabytes / 1024.0)
    }
}
