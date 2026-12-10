package com.shadowbooks.ui

import android.Manifest
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.PowerManager
import android.provider.Settings
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.core.content.FileProvider
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.DeleteOutline
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.MenuBook
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.SystemUpdateAlt
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.shadowbooks.R
import com.shadowbooks.data.Book
import com.shadowbooks.data.BookCatalog
import com.shadowbooks.data.BookVolume
import com.shadowbooks.data.Favorites
import com.shadowbooks.data.StudyMaterialCatalog
import com.shadowbooks.data.StudyMaterialFile
import com.shadowbooks.data.StudyMaterialKind
import com.shadowbooks.store.LibraryPack
import com.shadowbooks.store.TrashBin
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.ui.window.Dialog
import androidx.compose.material.icons.filled.Star
import androidx.compose.material.icons.filled.StarBorder
import com.shadowbooks.store.PackImportRequest
import com.shadowbooks.store.StoreContent
import com.shadowbooks.store.StoreCovers
import com.shadowbooks.store.StoreDownloadState
import com.shadowbooks.store.StoreDownloader
import com.shadowbooks.store.StoreEntry
import com.shadowbooks.store.StoreFreshness
import java.io.File
import java.util.Locale
import kotlinx.coroutines.launch

private val StoreNight = Color(0xFF071326)
private val StoreCard = Color(0xFF101E32)
private val StoreCyan = Color(0xFF65D4FA)
private val StoreMuted = Color(0xFF9DADC0)
private val StoreFont = FontFamily(
    Font(R.font.tajawal_regular),
    Font(R.font.tajawal_extrabold, FontWeight.ExtraBold),
)

internal const val STORE_SECTION_LIBRARY = 0
internal const val STORE_SECTION_SUMMARY = 1
internal const val STORE_SECTION_EXAM = 2

private data class StoreCategory(
    val number: Int,
    val title: String,
    val files: List<StudyMaterialFile>,
)

@Composable
fun StoreScreen(
    section: Int,
    onSectionChange: (Int) -> Unit,
    onLibrary: () -> Unit,
    onTimetable: () -> Unit,
    onDevicePdfs: () -> Unit,
    onOpenBook: (BookVolume) -> Unit,
    onOpenStudy: (BookVolume) -> Unit,
) {
    val context = LocalContext.current
    // Subscribing to this snapshot state refreshes the lists as downloads finish.
    val installedVersion = StoreContent.installedVersion
    var catalog by remember { mutableStateOf(StoreContent.cachedCatalog(context)) }
    var refreshing by remember { mutableStateOf(false) }
    var refreshFailed by remember { mutableStateOf(false) }
    var refreshTick by remember { mutableIntStateOf(0) }
    var showSettings by remember { mutableStateOf(false) }
    var trashTarget by remember { mutableStateOf<StoreEntry?>(null) }
    // «قراءة الملف»: the small reader that opens when a store file is tapped.
    var previewTarget by remember { mutableStateOf<FilePreviewTarget?>(null) }
    // The reviewer's recordings belong to no book, so they cannot ride on a book
    // card: they play where they sit, in the store's own little player.
    var playingNarration by remember { mutableStateOf<String?>(null) }
    LaunchedEffect(Unit) { Favorites.load(context) }

    val notificationPermission = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission(),
    ) { }
    fun enqueue(entry: StoreEntry) {
        if (Build.VERSION.SDK_INT >= 33) {
            notificationPermission.launch(Manifest.permission.POST_NOTIFICATIONS)
        }
        StoreDownloader.enqueue(context, entry)
    }

    LaunchedEffect(refreshTick) {
        refreshing = true
        StoreContent.refreshCatalog(context)
            .onSuccess { catalog = it }
            .onFailure { refreshFailed = true }
        refreshing = false
    }

    // Library-pack export/import ("send my downloaded files" to a friend).
    val scope = rememberCoroutineScope()
    var packBusy by remember { mutableStateOf(false) }
    var packProgress by remember { mutableFloatStateOf(0f) }
    var packDialog by remember { mutableStateOf<String?>(null) }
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
        if (packBusy) return
        packBusy = true
        packProgress = 0f
        scope.launch {
            try {
                val result = LibraryPack.import(context, uri) { packProgress = it }
                packDialog = buildString {
                    append("تم الاستيراد: ${result.imported} ملف جديد")
                    if (result.skipped > 0) append("، و${result.skipped} موجودة لديك أصلًا")
                    if (result.failed > 0) append("، وتعذّر استيراد ${result.failed} ملف")
                    append(". تجدها الآن في أماكنها بالمكتبة والملخصات والاختبارات.")
                }
            } catch (e: Exception) {
                packDialog = e.message ?: "تعذّر استيراد الحزمة."
            } finally {
                packBusy = false
            }
        }
    }

    fun startExport() {
        if (packBusy) return
        packBusy = true
        packProgress = 0f
        scope.launch {
            try {
                val result = LibraryPack.export(context) { packProgress = it }
                exportedPack = result.file
                packDialog = "تم تجهيز حزمة مكتبتك: ${result.count} ملف " +
                    "(${formatStoreSize(result.bytes)})." +
                    if (result.savedToDownloads) {
                        " حُفظت نسخة منها في مجلد التنزيلات باسم " +
                            "${LibraryPack.PACK_FILE_NAME} لإعادة إرسالها في أي وقت."
                    } else {
                        ""
                    }
            } catch (e: Exception) {
                packDialog = e.message ?: "تعذّر تجهيز الحزمة."
            } finally {
                packBusy = false
            }
        }
    }

    val importPicker = rememberLauncherForActivityResult(
        ActivityResultContracts.OpenDocument(),
    ) { uri -> if (uri != null) startImport(uri) }

    // A pack opened from a file manager ("open with ShadowBooks") lands here.
    val pendingPackUri = PackImportRequest.pendingUri
    LaunchedEffect(pendingPackUri) {
        if (pendingPackUri != null) {
            PackImportRequest.pendingUri = null
            startImport(Uri.parse(pendingPackUri))
        }
    }

    // On-disk files (including freshly imported ones) must list even before
    // the catalog is known; the catalog overrides them whenever available.
    val diskEntries = remember(installedVersion) { StoreContent.downloadedEntries(context) }
    val entriesByDest = remember(catalog, diskEntries) {
        buildMap {
            diskEntries.forEach { put(it.dest, it) }
            catalog.forEach { put(it.dest, it) }
        }
    }
    // Recordings with no book pages to follow (the reviewer's collections) get
    // their own shelf: under a book card they would claim a narration that book
    // does not have.
    val storeRecordings = remember(entriesByDest) {
        entriesByDest.values
            .filter { it.isBookNarration && it.audioBook.isBlank() }
            .sortedBy { it.audioTitle }
            .map { recording ->
                recording to (BookCatalog.books.firstOrNull {
                    it.title.contains("القرآن") || it.fileName.contains("quran")
                } ?: BookCatalog.books.first())
            }
    }
    fun studyMaterials(kind: StudyMaterialKind): Map<Int, List<StudyMaterialFile>> {
        val prefix = "books/study/${kind.folder}/"
        val names = entriesByDest.keys
            .filter { it.startsWith(prefix) }
            .map { it.removePrefix(prefix) }
            .filter { '/' !in it }
        val files = StudyMaterialCatalog.fromAssetNames(kind, names)
        val golden = if (kind == StudyMaterialKind.Summary) {
            val goldenPrefix = "books/${StudyMaterialCatalog.GOLDEN_ENGLISH_PATH}/"
            val units = StudyMaterialCatalog.goldenEnglishUnits(
                entriesByDest.keys
                    .filter { it.startsWith(goldenPrefix) }
                    .map { it.removePrefix(goldenPrefix) },
            )
            listOfNotNull(StudyMaterialCatalog.goldenEnglishGroup(units))
        } else {
            emptyList()
        }
        return (files + golden).groupBy(StudyMaterialFile::bookNumber)
    }

    fun studyCategories(kind: StudyMaterialKind): List<StoreCategory> {
        val bySubject = studyMaterials(kind)
        fun single(number: Int): StoreCategory? =
            BookCatalog.books.firstOrNull { it.number == number }?.let { book ->
                StoreCategory(book.number, book.title, bySubject[book.number].orEmpty())
            }
        val quran = BookCatalog.books.first { it.number == 1 }
        val grouped = listOf(
            StoreCategory(quran.number, quran.title, bySubject[quran.number].orEmpty()),
            StoreCategory(
                StudyMaterialCatalog.GENERAL_ISLAMIC_NUMBER,
                "الإسلامية",
                StudyMaterialCatalog.islamicGroupFiles(bySubject),
            ),
            StoreCategory(6, "اللغة العربية", StudyMaterialCatalog.arabicGroupFiles(bySubject)),
        )
        val singles = listOf(9, 11, 12, 10, 13).mapNotNull { single(it) }
        // The two ministry guides are NOT sold here: they ship inside the
        // app itself and live in «الملخصات والاختبارات» from the first run.
        return grouped + singles
    }

    fun materialEntry(material: StudyMaterialFile): StoreEntry? =
        entriesByDest["books/${material.assetPath}"]

    fun goldenUnits(): List<StudyMaterialFile> {
        val goldenPrefix = "books/${StudyMaterialCatalog.GOLDEN_ENGLISH_PATH}/"
        return StudyMaterialCatalog.goldenEnglishUnits(
            entriesByDest.keys
                .filter { it.startsWith(goldenPrefix) }
                .map { it.removePrefix(goldenPrefix) },
        )
    }

    Column(Modifier.fillMaxSize().background(StoreNight).safeDrawingPadding()) {
        Column(Modifier.weight(1f).fillMaxWidth().padding(horizontal = 16.dp)) {
            Row(
                Modifier.fillMaxWidth().padding(top = 14.dp, bottom = 10.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    "المتجر",
                    color = Color.White,
                    fontFamily = StoreFont,
                    fontWeight = FontWeight.ExtraBold,
                    fontSize = 25.sp,
                    modifier = Modifier.weight(1f),
                )
                SpinningGearButton(onClick = { showSettings = true })
                if (refreshing) {
                    CircularProgressIndicator(Modifier.size(20.dp), strokeWidth = 2.dp, color = StoreCyan)
                } else {
                    IconButton(onClick = { refreshTick++ }) {
                        Icon(Icons.Filled.Refresh, contentDescription = "تحديث", tint = StoreCyan)
                    }
                }
            }

            // Section toggle.
            Row(
                Modifier.fillMaxWidth().padding(bottom = 12.dp),
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                StoreChip("المكتبة", section == STORE_SECTION_LIBRARY, Modifier.weight(1f)) {
                    onSectionChange(STORE_SECTION_LIBRARY)
                }
                StoreChip("الملخصات", section == STORE_SECTION_SUMMARY, Modifier.weight(1f)) {
                    onSectionChange(STORE_SECTION_SUMMARY)
                }
                StoreChip("الاختبارات", section == STORE_SECTION_EXAM, Modifier.weight(1f)) {
                    onSectionChange(STORE_SECTION_EXAM)
                }
            }

            if (packBusy) {
                AlertDialog(
                    onDismissRequest = {},
                    containerColor = StoreCard,
                    title = {
                        Text(
                            "جارٍ العمل على الحزمة...",
                            color = Color.White,
                            fontFamily = StoreFont,
                            fontWeight = FontWeight.Bold,
                        )
                    },
                    text = {
                        Column {
                            LinearProgressIndicator(
                                progress = { packProgress },
                                color = StoreCyan,
                                modifier = Modifier.fillMaxWidth(),
                            )
                            Text(
                                "${(packProgress * 100).toInt()}٪",
                                color = StoreMuted,
                                fontFamily = StoreFont,
                                fontSize = 13.sp,
                                modifier = Modifier.padding(top = 8.dp),
                            )
                        }
                    },
                    confirmButton = {},
                )
            }

            packDialog?.let { message ->
                AlertDialog(
                    onDismissRequest = { packDialog = null; exportedPack = null },
                    containerColor = StoreCard,
                    title = {
                        Text(
                            "مكتبة ShadowBooks",
                            color = Color.White,
                            fontFamily = StoreFont,
                            fontWeight = FontWeight.Bold,
                        )
                    },
                    text = {
                        Text(
                            message,
                            color = StoreMuted,
                            fontFamily = StoreFont,
                            fontSize = 14.sp,
                        )
                    },
                    confirmButton = {
                        if (exportedPack != null) {
                            TextButton(onClick = {
                                val file = exportedPack
                                packDialog = null
                                exportedPack = null
                                if (file != null) sharePack(file)
                            }) {
                                Text("إرسال الآن", color = StoreCyan, fontFamily = StoreFont)
                            }
                        }
                        TextButton(onClick = { packDialog = null; exportedPack = null }) {
                            Text("حسنًا", color = StoreCyan, fontFamily = StoreFont)
                        }
                    },
                )
            }

            if (entriesByDest.values.none { it.isBook || it.isStudy } && !refreshing) {
                Text(
                    if (refreshFailed) "تعذر تحديث القائمة. تحقق من الاتصال ثم أعد المحاولة."
                    else "لا توجد ملفات متاحة بعد.",
                    color = StoreMuted,
                    fontFamily = StoreFont,
                    fontSize = 14.sp,
                    modifier = Modifier.padding(top = 24.dp),
                )
            }

            LazyColumn(
                Modifier.weight(1f).fillMaxWidth(),
                verticalArrangement = Arrangement.spacedBy(9.dp),
                contentPadding = PaddingValues(bottom = 16.dp),
            ) {
                when (section) {
                    STORE_SECTION_LIBRARY -> {
                        items(BookCatalog.books, key = Book::number) { book ->
                            val volumes = book.volumes.ifEmpty {
                                listOf(BookVolume(book.title, book.fileName))
                            }
                            val rows = volumes.mapNotNull { volume ->
                                entriesByDest["books/${volume.fileName}"]?.let { volume to it }
                            }
                            // The whole-book narration is offered under its own book,
                            // wearing the book's cover — one file for the whole book.
                            val narration = entriesByDest.values.firstOrNull { entry ->
                                entry.isBookNarration && (
                                    entry.audioBook == "books/${book.fileName}" ||
                                        entry.dest == StoreContent.narrationDestFor(book)
                                    )
                            }
                            // Once an up-to-date book is on the device it leaves the
                            // shop window (living in «الملفات المحمّلة»); it reappears
                            // automatically whenever a newer update is available.
                            val visible = rows.filter { (_, entry) ->
                                !StoreContent.localFile(context, entry.dest).isFile ||
                                    StoreContent.hasUpdate(context, entry)
                            }.sortedWith(
                                compareByDescending<Pair<BookVolume, StoreEntry>> {
                                    StoreContent.hasUpdate(context, it.second)
                                }.thenByDescending {
                                    Favorites.isFavorite(it.second.dest)
                                },
                            )
                            // Once the audio is on the phone its card leaves the shop
                            // (it lives in «الملفات المحمّلة») — but it must not vanish
                            // mid-download, and it must come back when the store has a
                            // newer recording than the one installed.
                            val narrationVisible = narration?.takeIf { entry ->
                                val onPhone = StoreContent.localFile(context, entry.dest).isFile
                                val downloading = StoreDownloader.states[entry.dest] is StoreDownloadState.Running
                                val update = onPhone && StoreContent.hasUpdate(context, entry)
                                downloading || update || (!onPhone && visible.isNotEmpty())
                            }
                            if (visible.isNotEmpty() || narrationVisible != null) {
                                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                                    StoreHeader(book.title)
                                    visible.chunked(3).forEach { pair ->
                                        Row(
                                            Modifier.fillMaxWidth(),
                                            horizontalArrangement = Arrangement.spacedBy(9.dp),
                                        ) {
                                            pair.forEach { (volume, entry) ->
                                                Box(Modifier.weight(1f)) {
                                                    StoreEntryRow(
                                                        entry = entry,
                                                        title = volume.title,
                                                        downloadedMode = false,
                                                        onOpen = { onOpenBook(volume) },
                                                        onDownload = { enqueue(entry) },
                                                        onDelete = { trashTarget = entry },
                                                        onPreview = {
                                                            previewTarget = FilePreviewTarget(
                                                                entry = entry,
                                                                title = volume.title,
                                                                onOpenFull = { onOpenBook(volume) },
                                                            )
                                                        },
                                                    )
                                                }
                                            }
                                            if (pair.size == 1) Spacer(Modifier.weight(1f))
                                        }
                                    }
                                    val card = narrationVisible
                                    if (card != null) {
                                        NarrationStoreRow(
                                            entry = card,
                                            book = book,
                                            playing = playingNarration == card.dest,
                                            onDownload = { enqueue(card) },
                                            onTogglePlay = {
                                                playingNarration =
                                                    if (playingNarration == card.dest) null else card.dest
                                            },
                                            onStop = { playingNarration = null },
                                        )
                                    }
                                }
                            }
                        }
                        // The recordings from the shelf above, each in its own row.
                        storeRecordings.forEach { (recording, recordingBook) ->
                            item(key = "recording-${recording.dest}") {
                                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                                    StoreHeader(recording.audioTitle.ifBlank { "تسجيل صوتي" })
                                    NarrationStoreRow(
                                        entry = recording,
                                        book = recordingBook,
                                        playing = playingNarration == recording.dest,
                                        onDownload = { enqueue(recording) },
                                        onTogglePlay = {
                                            playingNarration =
                                                if (playingNarration == recording.dest) null else recording.dest
                                        },
                                        onStop = { playingNarration = null },
                                    )
                                }
                            }
                        }
                    }
                    else -> {
                        val kind = if (section == STORE_SECTION_SUMMARY) {
                            StudyMaterialKind.Summary
                        } else {
                            StudyMaterialKind.Exam
                        }
                        // Sections = subject categories, plus the golden-English
                        // units as their own section inside the summaries.
                        data class StudySection(
                            val key: String,
                            val title: String,
                            val rows: List<Pair<StudyMaterialFile, StoreEntry>>,
                        )
                        val sections = buildList {
                            studyCategories(kind).forEach { category ->
                                val rows = category.files
                                    .filter { it.assetPath != StudyMaterialCatalog.GOLDEN_ENGLISH_PATH }
                                    .mapNotNull { material ->
                                        materialEntry(material)?.let { material to it }
                                    }
                                add(StudySection("cat-${category.number}", category.title, rows))
                            }
                            if (kind == StudyMaterialKind.Summary) {
                                val rows = goldenUnits().mapNotNull { unit ->
                                    materialEntry(unit)?.let { unit to it }
                                }
                                if (rows.isNotEmpty()) {
                                    add(
                                        StudySection(
                                            "golden",
                                            StudyMaterialCatalog.GOLDEN_ENGLISH_TITLE,
                                            rows,
                                        ),
                                    )
                                }
                            }
                        }
                        items(sections, key = { it.key }) { studySection ->
                            val visible = studySection.rows.filter { (_, entry) ->
                                !StoreContent.localFile(context, entry.dest).isFile ||
                                    StoreContent.hasUpdate(context, entry)
                            }.sortedWith(
                                compareByDescending<Pair<StudyMaterialFile, StoreEntry>> {
                                    StoreContent.hasUpdate(context, it.second)
                                }.thenByDescending {
                                    Favorites.isFavorite(it.second.dest)
                                },
                            )
                            if (visible.isNotEmpty()) {
                                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                                    StoreHeader(studySection.title)
                                    visible.chunked(3).forEach { pair ->
                                        Row(
                                            Modifier.fillMaxWidth(),
                                            horizontalArrangement = Arrangement.spacedBy(9.dp),
                                        ) {
                                            pair.forEach { (material, entry) ->
                                                Box(Modifier.weight(1f)) {
                                                    StoreEntryRow(
                                                        entry = entry,
                                                        title = material.title,
                                                        downloadedMode = false,
                                                        onOpen = {
                                                            onOpenStudy(
                                                                BookVolume(
                                                                    material.title,
                                                                    material.assetPath,
                                                                    kind.label,
                                                                ),
                                                            )
                                                        },
                                                        onDownload = { enqueue(entry) },
                                                        onDelete = { trashTarget = entry },
                                                        onPreview = {
                                                            previewTarget = FilePreviewTarget(
                                                                entry = entry,
                                                                title = material.title,
                                                                onOpenFull = {
                                                                    onOpenStudy(
                                                                        BookVolume(
                                                                            material.title,
                                                                            material.assetPath,
                                                                            kind.label,
                                                                        ),
                                                                    )
                                                                },
                                                            )
                                                        },
                                                    )
                                                }
                                            }
                                            if (pair.size == 1) Spacer(Modifier.weight(1f))
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
        HomeBottomNavigation(
            selected = HomeTab.Store,
            onLibrary = onLibrary,
            onTimetable = onTimetable,
            onDevicePdfs = onDevicePdfs,
            onStore = {},
        )
    }

    previewTarget?.let { target ->
        FilePreviewDialog(
            target = target,
            onDownload = { enqueue(target.entry) },
            onDismiss = { previewTarget = null },
        )
    }

    trashTarget?.let { entry ->
        ConfirmTwiceDialog(
            what = entry.fileName.removeSuffix(".pdf").replace('_', ' '),
            note = "سينتقل إلى سلة المحذوفات في الإعدادات، ويمكنك استرجاعه منها خلال شهر.",
            onDismiss = { trashTarget = null },
            onConfirmed = {
                trashTarget = null
                StoreDownloader.cancel(entry.dest)
                TrashBin.moveToTrash(context, entry)
            },
        )
    }

    if (showSettings) {
        SettingsSheet(onDismiss = { showSettings = false })
    }
}


/** A store file tapped in the shelf, with the way into the full reader. */
private data class FilePreviewTarget(
    val entry: StoreEntry,
    val title: String,
    val onOpenFull: () -> Unit,
)

/**
 * «قراءة الملف» — a small reader bound to the very same page renderer as
 * the full reader: up to six real pages of the tapped file, swiped through
 * with a page counter. The pages can only be drawn once the file's bytes
 * are on the phone, so an undownloaded file offers its download right
 * here; the moment it lands, its pages appear in this same window.
 */
@Composable
private fun FilePreviewDialog(
    target: FilePreviewTarget,
    onDownload: () -> Unit,
    onDismiss: () -> Unit,
) {
    val context = LocalContext.current
    val entry = target.entry
    // Subscribing refreshes the dialog the moment a download or update lands.
    val installedVersion = StoreContent.installedVersion
    val hasLocal = StoreContent.hasLocalOrBundled(context, entry)
    val update = StoreContent.hasUpdate(context, entry)
    val state = StoreDownloader.states[entry.dest]
    val running = state as? StoreDownloadState.Running
    var pages by remember(entry.dest) { mutableStateOf<List<android.graphics.Bitmap>>(emptyList()) }
    var loading by remember(entry.dest) { mutableStateOf(true) }
    LaunchedEffect(entry.dest, installedVersion, hasLocal) {
        loading = true
        pages = StoreCovers.loadPreviewPages(context, entry)
        loading = false
    }
    Dialog(onDismissRequest = onDismiss) {
        Card(
            shape = RoundedCornerShape(18.dp),
            colors = CardDefaults.cardColors(containerColor = StoreCard),
        ) {
            Column(
                Modifier.fillMaxWidth().padding(14.dp),
                verticalArrangement = Arrangement.spacedBy(9.dp),
            ) {
                Text(
                    "قراءة الملف",
                    color = Color.White,
                    fontFamily = StoreFont,
                    fontWeight = FontWeight.ExtraBold,
                    fontSize = 17.sp,
                )
                Text(
                    target.title,
                    color = StoreMuted,
                    fontFamily = StoreFont,
                    fontSize = 12.sp,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                when {
                    pages.isNotEmpty() -> {
                        val pagerState = rememberPagerState(pageCount = { pages.size })
                        val scope = rememberCoroutineScope()
                        Box(
                            Modifier.fillMaxWidth().aspectRatio(0.72f)
                                .clip(RoundedCornerShape(10.dp))
                                .background(Color(0xFF1B2C47)),
                            contentAlignment = Alignment.Center,
                        ) {
                            HorizontalPager(
                                state = pagerState,
                                modifier = Modifier.fillMaxSize(),
                            ) { page ->
                                Image(
                                    pages[page].asImageBitmap(),
                                    contentDescription = null,
                                    modifier = Modifier.fillMaxSize(),
                                    contentScale = ContentScale.Fit,
                                )
                            }
                        }
                        Row(
                            Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            TextButton(
                                onClick = {
                                    scope.launch {
                                        pagerState.animateScrollToPage(
                                            (pagerState.currentPage - 1).coerceAtLeast(0),
                                        )
                                    }
                                },
                            ) { Text("السابق", color = StoreCyan, fontFamily = StoreFont, fontSize = 12.sp) }
                            Text(
                                "صفحة ${pagerState.currentPage + 1} من ${pages.size}",
                                color = StoreMuted,
                                fontFamily = StoreFont,
                                fontSize = 12.sp,
                                modifier = Modifier.weight(1f),
                                textAlign = androidx.compose.ui.text.style.TextAlign.Center,
                            )
                            TextButton(
                                onClick = {
                                    scope.launch {
                                        pagerState.animateScrollToPage(
                                            (pagerState.currentPage + 1).coerceAtMost(pages.size - 1),
                                        )
                                    }
                                },
                            ) { Text("التالي", color = StoreCyan, fontFamily = StoreFont, fontSize = 12.sp) }
                        }
                    }
                    loading -> {
                        Column(
                            Modifier.fillMaxWidth().padding(vertical = 26.dp),
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            CircularProgressIndicator(Modifier.size(26.dp), strokeWidth = 2.dp, color = StoreCyan)
                            Text(
                                "جارٍ تجهيز الصفحات...",
                                color = StoreMuted,
                                fontFamily = StoreFont,
                                fontSize = 12.sp,
                            )
                        }
                    }
                    else -> {
                        StoreCover(entry, Modifier.fillMaxWidth().aspectRatio(0.72f))
                        if (running != null) {
                            LinearProgressIndicator(
                                progress = {
                                    if (running.total > 0) {
                                        (running.done.toFloat() / running.total).coerceIn(0f, 1f)
                                    } else {
                                        0f
                                    }
                                },
                                modifier = Modifier.fillMaxWidth(),
                                color = StoreCyan,
                            )
                            Text(
                                "جارٍ التنزيل... ${formatStoreSize(running.done)} من ${formatStoreSize(running.total)}",
                                color = StoreMuted,
                                fontFamily = StoreFont,
                                fontSize = 11.sp,
                            )
                        } else {
                            Text(
                                "نزّل الملف أولًا، وستظهر هنا أول ٦ صفحات منه للقراءة.",
                                color = StoreMuted,
                                fontFamily = StoreFont,
                                fontSize = 12.sp,
                            )
                        }
                    }
                }
                if (pages.isNotEmpty() && running != null) {
                    LinearProgressIndicator(
                        progress = {
                            if (running.total > 0) {
                                (running.done.toFloat() / running.total).coerceIn(0f, 1f)
                            } else {
                                0f
                            }
                        },
                        modifier = Modifier.fillMaxWidth(),
                        color = StoreCyan,
                    )
                    Text(
                        "جارٍ التحديث... ${formatStoreSize(running.done)} من ${formatStoreSize(running.total)}",
                        color = Color(0xFFFFCA6B),
                        fontFamily = StoreFont,
                        fontSize = 11.sp,
                    )
                } else if (pages.isNotEmpty() && update) {
                    Text(
                        "يتوفر تحديث جديد (${formatStoreSize(entry.size)}) — ستُحفظ النسخة القديمة في سلة المحذوفات.",
                        color = Color(0xFFFFCA6B),
                        fontFamily = StoreFont,
                        fontSize = 11.sp,
                    )
                }
                Row(
                    Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.End,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    if (pages.isNotEmpty() || hasLocal) {
                        TextButton(onClick = { onDismiss(); target.onOpenFull() }) {
                            Text("فتح في القارئ", color = StoreCyan, fontFamily = StoreFont, fontWeight = FontWeight.Bold)
                        }
                    }
                    if (!hasLocal || update) {
                        TextButton(
                            onClick = {
                                if (running != null) StoreDownloader.pause(entry.dest) else onDownload()
                            },
                        ) {
                            Text(
                                when {
                                    running != null -> "إيقاف مؤقت"
                                    update -> "تحديث"
                                    else -> "تنزيل"
                                },
                                color = if (update && running == null) Color(0xFFFFCA6B) else StoreCyan,
                                fontFamily = StoreFont,
                                fontWeight = FontWeight.Bold,
                            )
                        }
                    }
                    TextButton(onClick = onDismiss) {
                        Text("إغلاق", color = StoreMuted, fontFamily = StoreFont)
                    }
                }
            }
        }
    }
}

@Composable
private fun StoreHeader(title: String) {
    Text(
        title,
        color = StoreCyan,
        fontFamily = StoreFont,
        fontWeight = FontWeight.Bold,
        fontSize = 15.sp,
        modifier = Modifier.padding(top = 6.dp, bottom = 2.dp),
    )
}

@Composable
private fun StoreChip(label: String, selected: Boolean, modifier: Modifier, onClick: () -> Unit) {
    Row(
        modifier = modifier.height(42.dp).clip(RoundedCornerShape(14.dp))
            .background(if (selected) Color(0xFF123E59) else StoreCard)
            .border(
                1.dp,
                if (selected) StoreCyan.copy(alpha = .8f) else Color(0xFF30445D),
                RoundedCornerShape(14.dp),
            )
            .clickable(role = Role.Button, onClick = onClick)
            .padding(horizontal = 8.dp),
        horizontalArrangement = Arrangement.Center,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            label,
            color = if (selected) StoreCyan else Color(0xFFB9C6D8),
            fontFamily = StoreFont,
            fontSize = 14.sp,
        )
    }
}

@Composable
private fun StoreEntryRow(
    entry: StoreEntry,
    title: String,
    downloadedMode: Boolean,
    onOpen: () -> Unit,
    onDownload: () -> Unit,
    onDelete: () -> Unit = {},
    onPreview: () -> Unit = onOpen,
) {
    val context = LocalContext.current
    val state = StoreDownloader.states[entry.dest]
    val hasLocal = StoreContent.hasLocalOrBundled(context, entry)
    val update = StoreContent.hasUpdate(context, entry)
    val partial = if ((!hasLocal || update) && state !is StoreDownloadState.Running) {
        StoreDownloader.partialBytes(context, entry)
    } else {
        0L
    }
    val favorite = Favorites.isFavorite(entry.dest)
    val running = state as? StoreDownloadState.Running
    Card(
        modifier = Modifier.fillMaxWidth()
            .clickable(role = Role.Button, onClick = onPreview),
        shape = RoundedCornerShape(12.dp),
        colors = CardDefaults.cardColors(containerColor = StoreCard),
    ) {
        Column(Modifier.fillMaxWidth()) {
            // Slim shelf cover, three to a row, exactly how «ملفات الهاتف»
            // shows the phone's own books — the whole page visible.
            Box(
                Modifier.fillMaxWidth().aspectRatio(0.72f)
                    .background(Color(0xFF1B2C47)),
                contentAlignment = Alignment.Center,
            ) {
                StoreCover(entry, Modifier.fillMaxSize())
                if (update) {
                    Text(
                        "تحديث",
                        color = Color.White,
                        fontFamily = StoreFont,
                        fontWeight = FontWeight.ExtraBold,
                        fontSize = 9.sp,
                        modifier = Modifier.align(Alignment.TopStart)
                            .padding(start = 6.dp, top = 6.dp)
                            .background(Color(0xFFEF6C00), RoundedCornerShape(50))
                            .padding(horizontal = 6.dp, vertical = 2.dp),
                    )
                } else if (StoreFreshness.hasNewBadge(entry.added)) {
                    Text(
                        "New",
                        color = Color.White,
                        fontFamily = StoreFont,
                        fontWeight = FontWeight.ExtraBold,
                        fontSize = 9.sp,
                        modifier = Modifier.align(Alignment.TopStart)
                            .padding(start = 6.dp, top = 6.dp)
                            .background(Color(0xFFE53935), RoundedCornerShape(50))
                            .padding(horizontal = 6.dp, vertical = 2.dp),
                    )
                }
                IconButton(
                    onClick = { Favorites.toggle(context, entry.dest) },
                    modifier = Modifier.align(Alignment.TopEnd).size(30.dp),
                ) {
                    Icon(
                        if (favorite) Icons.Filled.Star else Icons.Filled.StarBorder,
                        contentDescription = if (favorite) "إزالة من المفضلة" else "إضافة إلى المفضلة",
                        tint = if (favorite) Color(0xFFFFC86B) else Color.White,
                        modifier = Modifier.size(17.dp),
                    )
                }
                if (running != null) {
                    Column(
                        Modifier.align(Alignment.BottomCenter).fillMaxWidth()
                            .background(Color(0xB3071326))
                            .padding(horizontal = 6.dp, vertical = 4.dp),
                    ) {
                        LinearProgressIndicator(
                            progress = {
                                if (running.total > 0) {
                                    (running.done.toFloat() / running.total).coerceIn(0f, 1f)
                                } else {
                                    0f
                                }
                            },
                            modifier = Modifier.fillMaxWidth(),
                            color = StoreCyan,
                        )
                        val speed = StoreDownloader.speedBps(entry.dest)
                        Text(
                            if (speed > 0L && running.total > running.done) {
                                "المتبقي ${formatEta((running.total - running.done) / speed)}"
                            } else {
                                "جارٍ التنزيل..."
                            },
                            color = StoreCyan,
                            fontFamily = StoreFont,
                            fontSize = 8.sp,
                            modifier = Modifier.padding(top = 2.dp),
                        )
                    }
                }
                // Download arrow: a small bare cyan arrow floating in the
                // bottom-End corner — no circle, no background at all
                // (pause while running).
                if (running != null || !hasLocal || update) {
                    if (update && running == null) {
                        Row(
                            modifier = Modifier.align(Alignment.BottomEnd)
                                .padding(4.dp)
                                .clip(RoundedCornerShape(50))
                                .background(Color(0xE6EF6C00))
                                .clickable(role = Role.Button, onClick = onDownload)
                                .padding(horizontal = 6.dp, vertical = 2.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(2.dp),
                        ) {
                            Icon(
                                Icons.Filled.SystemUpdateAlt,
                                contentDescription = "تحديث",
                                tint = Color.White,
                                modifier = Modifier.size(12.dp),
                            )
                            Text(
                                "تحديث",
                                color = Color.White,
                                fontFamily = StoreFont,
                                fontWeight = FontWeight.Bold,
                                fontSize = 8.5.sp,
                            )
                        }
                    } else {
                        Box(
                            modifier = Modifier.align(Alignment.BottomEnd)
                                .padding(3.dp).size(24.dp)
                                .clickable(role = Role.Button) {
                                    if (running != null) {
                                        StoreDownloader.pause(entry.dest)
                                    } else {
                                        onDownload()
                                    }
                                },
                            contentAlignment = Alignment.Center,
                        ) {
                            Icon(
                                if (running != null) Icons.Filled.Pause else Icons.Filled.Download,
                                contentDescription = if (running != null) "إيقاف مؤقت" else "تنزيل",
                                tint = StoreCyan,
                                modifier = Modifier.size(17.dp),
                            )
                        }
                    }
                }
            }
            // Name + size in one small transparent strip under the cover.
            Column(
                Modifier.fillMaxWidth().padding(horizontal = 5.dp, vertical = 5.dp)
                    .clip(RoundedCornerShape(8.dp))
                    .background(Color.White.copy(alpha = 0.07f))
                    .padding(horizontal = 6.dp, vertical = 4.dp),
            ) {
                Text(
                    title,
                    color = Color.White,
                    fontFamily = StoreFont,
                    fontWeight = FontWeight.Bold,
                    fontSize = 9.5.sp,
                    lineHeight = 12.sp,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
                val detail = when {
                    running != null ->
                        "${formatStoreSize(running.done)} من ${formatStoreSize(running.total)}"
                    state is StoreDownloadState.Failed -> state.message
                    update -> "يتوفر تحديث · ${formatStoreSize(entry.size)}"
                    hasLocal -> formatStoreSize(entry.size)
                    partial > 0L -> "محفوظ ${formatStoreSize(partial)} من ${formatStoreSize(entry.size)}"
                    else -> formatStoreSize(entry.size)
                }
                Text(
                    detail,
                    color = when {
                        state is StoreDownloadState.Failed -> Color(0xFFFF9D9D)
                        update -> Color(0xFFFFCA6B)
                        else -> StoreMuted
                    },
                    fontFamily = StoreFont,
                    fontSize = 8.sp,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
    }
}


/**
 * «الكتاب كاملًا بصوت واحد» — the single narration file of a book, shown under
 * that book in the library section of the store. It borrows the book's own
 * cover; downloading it makes «القراءة الآلية» work inside the reader.
 */
@Composable
private fun NarrationStoreRow(
    entry: StoreEntry,
    book: Book,
    playing: Boolean,
    onDownload: () -> Unit,
    onTogglePlay: () -> Unit,
    onStop: () -> Unit,
) {
    val context = LocalContext.current
    val hasLocal = StoreContent.isNarrationAvailable(context, entry)
    val running = StoreDownloader.states[entry.dest] as? StoreDownloadState.Running
    val minutes = (entry.audioDurationMs / 60000L).toInt().takeIf { it > 0 }
    // A newer recording is offered as «تحديث», and only the student's click
    // replaces the audio that is already on the phone.
    val update = remember(entry.dest, entry.sha256, entry.rev, hasLocal) {
        hasLocal && StoreContent.hasUpdate(context, entry)
    }
    var confirmingUpdate by remember(entry.dest) { mutableStateOf(false) }
    val cover = painterResource(book.coverRes)
    Column {
    Row(
        Modifier.fillMaxWidth()
            .clip(RoundedCornerShape(12.dp))
            .background(StoreCard)
            .padding(8.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Box(
            Modifier.width(46.dp).aspectRatio(0.72f)
                .clip(RoundedCornerShape(6.dp)).background(Color(0xFF1B2C47)),
        ) {
            Image(
                painter = cover,
                contentDescription = null,
                modifier = Modifier.fillMaxSize(),
                contentScale = ContentScale.Fit,
            )
            Box(
                Modifier.align(Alignment.BottomEnd).padding(1.dp).size(15.dp)
                    .clip(CircleShape).background(Color(0xE6071326)),
                contentAlignment = Alignment.Center,
            ) {
                Icon(
                    Icons.Filled.PlayArrow,
                    contentDescription = null,
                    tint = StoreCyan,
                    modifier = Modifier.size(11.dp),
                )
            }
        }
        Column(Modifier.weight(1f)) {
            Text(
                entry.audioTitle.ifBlank { "${book.title} — الكتاب كاملًا بصوت واحد" },
                color = Color.White,
                fontFamily = StoreFont,
                fontWeight = FontWeight.Bold,
                fontSize = 11.sp,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
            Text(
                buildString {
                    when {
                        update -> append("يتوفر تحديث · ${formatStoreSize(entry.size)}")
                        hasLocal -> append("جاهز على هذا الهاتف")
                        else -> append("الكتاب كاملًا بصوت واحد")
                    }
                    if (minutes != null) append(" · ${minutes} دقيقة")
                    if (!update) append(" · ${formatStoreSize(entry.size)}")
                },
                color = when {
                    update -> Color(0xFFFFCA6B)
                    hasLocal -> Color(0xFF91E6C2)
                    else -> StoreMuted
                },
                fontFamily = StoreFont,
                fontSize = 9.sp,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.padding(top = 2.dp),
            )
        }
        when {
            running != null -> Text(
                "${(if (running.total > 0) running.done * 100 / running.total else 0)}٪",
                color = StoreCyan,
                fontFamily = StoreFont,
                fontSize = 11.sp,
            )
            update -> TextButton(onClick = { confirmingUpdate = true }) {
                Text(
                    "تحديث",
                    color = Color(0xFFFFCA6B),
                    fontFamily = StoreFont,
                    fontWeight = FontWeight.Bold,
                    fontSize = 11.sp,
                )
            }
            hasLocal -> IconButton(onClick = onTogglePlay, modifier = Modifier.size(32.dp)) {
                Icon(
                    if (playing) Icons.Filled.Pause else Icons.Filled.PlayArrow,
                    contentDescription = if (playing) "إيقاف مؤقت" else "استماع",
                    tint = Color(0xFF91E6C2),
                    modifier = Modifier.size(22.dp),
                )
            }
            else -> IconButton(onClick = onDownload, modifier = Modifier.size(32.dp)) {
                Icon(
                    Icons.Filled.Download,
                    contentDescription = "تنزيل القراءة الآلية",
                    tint = StoreCyan,
                    modifier = Modifier.size(20.dp),
                )
            }
        }
    }
        if (playing) {
            val file = StoreContent.narrationFile(context, entry)
            if (file != null) {
                NarrationPlayBar(
                    entry = entry,
                    file = file,
                    title = entry.audioTitle.ifBlank { book.title },
                    onClose = onStop,
                    modifier = Modifier.padding(top = 6.dp, start = 2.dp, end = 2.dp),
                )
            }
        }
    }
    if (confirmingUpdate) {
        ConfirmTwiceDialog(
            what = entry.audioTitle.ifBlank { book.title },
            note = "سيُستبدل التسجيل الموجود على هذا الهاتف بالنسخة الجديدة من المتجر، " +
                "وتُحفظ النسخة القديمة في سلة المحذوفات إن كان خيار الحفظ مفعّلًا.",
            confirmLabel = "نعم، حدّث",
            onDismiss = { confirmingUpdate = false },
            onConfirmed = {
                confirmingUpdate = false
                onDownload()
            },
        )
    }
}

private fun formatEta(seconds: Long): String = when {
    seconds < 60L -> "أقل من دقيقة"
    seconds < 3600L -> "حوالي ${(seconds + 59) / 60} دقيقة"
    else -> "حوالي ${seconds / 3600} ساعة و${(seconds % 3600 + 59) / 60} دقيقة"
}

/** The PDF's own first page, large on top of each card; placeholder until it lands. */
@Composable
private fun StoreCover(entry: StoreEntry, modifier: Modifier = Modifier) {
    val context = LocalContext.current
    // Golden-English units 2 and 3 keep their supplied antique covers here
    // too, exactly as in «الملخصات والاختبارات».
    val goldenCover = remember(entry.dest) {
        when (StudyMaterialCatalog.goldenUnitNumber(entry.dest.removePrefix("books/"))) {
            1 -> R.drawable.golden_english_unit1
            2 -> R.drawable.golden_english_unit2
            3 -> R.drawable.golden_english_unit3
            else -> null
        }
    }
    var bitmap by remember(entry.dest) { mutableStateOf(StoreCovers.peek(entry.dest)) }
    LaunchedEffect(entry.dest) {
        if (bitmap == null && goldenCover == null) bitmap = StoreCovers.load(context, entry)
    }
    Box(
        modifier.background(Color(0xFF1B2C47)),
        contentAlignment = Alignment.Center,
    ) {
        val cover = bitmap
        if (goldenCover != null) {
            Image(
                painter = painterResource(goldenCover),
                contentDescription = null,
                modifier = Modifier.fillMaxSize(),
                contentScale = ContentScale.Crop,
            )
        } else if (cover != null) {
            // The WHOLE cover, never cropped — like the books on the library
            // shelves. Any spare width stays the calm dark backing.
            Image(
                cover.asImageBitmap(),
                contentDescription = null,
                modifier = Modifier.fillMaxSize(),
                contentScale = ContentScale.Fit,
            )
        } else {
            Icon(
                Icons.Filled.MenuBook,
                contentDescription = null,
                tint = StoreMuted,
                modifier = Modifier.size(34.dp),
            )
        }
    }
}

private fun formatStoreSize(bytes: Long): String {
    if (bytes < 1024L) return "$bytes بايت"
    val megabytes = bytes / 1_048_576.0
    return if (megabytes < 1024.0) {
        String.format(Locale.US, "%.1f ميجا", megabytes)
    } else {
        String.format(Locale.US, "%.2f جيجا", megabytes / 1024.0)
    }
}
