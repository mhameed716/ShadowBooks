package com.shadowbooks.ui

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items as gridItems
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Bolt
import androidx.compose.material.icons.filled.Description
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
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
import com.shadowbooks.data.BookCatalog
import com.shadowbooks.data.BookVolume
import com.shadowbooks.data.Favorites
import com.shadowbooks.data.StudyMaterialCatalog
import com.shadowbooks.data.StudyMaterialFile
import com.shadowbooks.data.StudyMaterialKind
import com.shadowbooks.store.StoreContent
import com.shadowbooks.store.StoreCovers
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.material.icons.filled.Star
import androidx.compose.material.icons.filled.StarBorder
import androidx.compose.material3.IconButton
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale

import com.shadowbooks.ui.theme.appColor
private val StudyNight = Color(0xFF071326)
private val StudyCard = Color(0xFF101E32)
private val StudyCyan = Color(0xFF65D4FA)
private val StudyGold = Color(0xFFFFC86B)
private val StudyFont = FontFamily(Font(R.font.tajawal_regular), Font(R.font.tajawal_extrabold, FontWeight.ExtraBold))
private val SubjectTileColors = listOf(
    Color(0xFF765521), Color(0xFF137495), Color(0xFF147B69), Color(0xFF488A3D), Color(0xFF8C6430),
)

private data class StudyResourceCategory(
    val number: Int,
    val title: String,
    val files: List<StudyMaterialFile>,
)

@Composable
fun StudyResourcesScreen(
    kind: StudyMaterialKind,
    bookNumberFilter: Int?,
    onKindChange: (StudyMaterialKind) -> Unit,
    chooserCategoryNumber: Int?,
    onChooserCategoryChange: (Int?) -> Unit,
    choosingGoldenUnits: Boolean,
    onChoosingGoldenUnitsChange: (Boolean) -> Unit,
    onLibrary: () -> Unit,
    onTimetable: () -> Unit,
    onDevicePdfs: () -> Unit,
    onOpenStore: () -> Unit,
    onOpenAutomaticQuiz: (Int) -> Unit,
    onOpen: (BookVolume) -> Unit,
) {
    val context = LocalContext.current
    var showSettings by remember { mutableStateOf(false) }
    var showAutomaticQuizSubjectPicker by remember { mutableStateOf(false) }
    // Study files now arrive through the store; lists merge packaged assets
    // (trial sample only) with everything downloaded into the content folder.
    val installedVersion = StoreContent.installedVersion
    val goldenUnits = remember(context, installedVersion) {
        val names = (
            context.assets.list("books/${StudyMaterialCatalog.GOLDEN_ENGLISH_PATH}")?.toList().orEmpty() +
                StoreContent.localFileNames(context, "books/${StudyMaterialCatalog.GOLDEN_ENGLISH_PATH}")
            ).distinct()
        StudyMaterialCatalog.goldenEnglishUnits(names)
    }
    val materials = remember(context, goldenUnits, installedVersion) {
        StudyMaterialKind.values().associateWith { kind ->
            val names = (
                context.assets.list("books/study/${kind.folder}")?.toList().orEmpty() +
                    StoreContent.localFileNames(context, "books/study/${kind.folder}")
                ).distinct()
            val files = StudyMaterialCatalog.fromAssetNames(kind, names)
            val group = if (kind == StudyMaterialKind.Summary) StudyMaterialCatalog.goldenEnglishGroup(goldenUnits) else null
            (files + listOfNotNull(group)).groupBy(StudyMaterialFile::bookNumber)
        }
    }
    // The selected tab is hoisted to the app root: this screen leaves the composition while the
    // reader is open, so tab state kept here would reset to Exams on return.
    val bySubject = materials[kind].orEmpty()
    val visibleSubjects = remember(kind, bySubject) {
        // Display order: for exams, the two advisory guides first; then Quran, the shared
        // Islamic and Arabic groups, then Chemistry, Biology, Mathematics, Physics, English.
        val quranBook = BookCatalog.books.first { it.number == 1 }
        fun single(number: Int): StudyResourceCategory? =
            BookCatalog.books.firstOrNull { it.number == number }?.let { book ->
                StudyResourceCategory(book.number, book.title, bySubject[book.number].orEmpty())
            }
        // Both sections offer the same shared Islamic and Arabic groups, even when empty.
        val grouped = listOf(
            StudyResourceCategory(
                number = quranBook.number,
                title = quranBook.title,
                files = bySubject[quranBook.number].orEmpty(),
            ),
            StudyResourceCategory(
                number = StudyMaterialCatalog.GENERAL_ISLAMIC_NUMBER,
                title = "الإسلامية",
                files = StudyMaterialCatalog.islamicGroupFiles(bySubject),
            ),
            StudyResourceCategory(
                number = 6,
                title = "اللغة العربية",
                files = StudyMaterialCatalog.arabicGroupFiles(bySubject),
            ),
        )
        val orderedSingles = listOf(9, 11, 12, 10, 13).mapNotNull { number -> single(number) }
        if (kind == StudyMaterialKind.Exam) {
            // The two advisory guides open the exams list, ahead of every subject.
            listOf(
                StudyResourceCategory(
                    number = StudyMaterialCatalog.MINISTRY_MODELS_GUIDE_NUMBER,
                    title = "كيف تستفيد من النماذج الوزارية؟",
                    files = bySubject[StudyMaterialCatalog.MINISTRY_MODELS_GUIDE_NUMBER].orEmpty(),
                ),
                StudyResourceCategory(
                    number = StudyMaterialCatalog.MODEL_VS_QUESTION_BANK_NUMBER,
                    title = "الفرق بين النموذج وبنك الأسئلة",
                    files = bySubject[StudyMaterialCatalog.MODEL_VS_QUESTION_BANK_NUMBER].orEmpty(),
                ),
            ) + grouped + orderedSingles
        } else {
            grouped + orderedSingles
        }
    }
    val displayedSubjects = remember(kind, bySubject, visibleSubjects, bookNumberFilter) {
        if (bookNumberFilter == null) {
            visibleSubjects
        } else {
            val selectedBook = BookCatalog.books.firstOrNull { it.number == bookNumberFilter }
            val bookFiles = StudyMaterialCatalog.filesForBookOrGroup(bookNumberFilter, bySubject)
            selectedBook?.let { book ->
                listOf(
                    StudyResourceCategory(
                        number = book.number,
                        title = book.title,
                        files = bookFiles.distinctBy(StudyMaterialFile::assetPath),
                    ),
                )
            }.orEmpty()
        }
    }
    // Chooser state is hoisted to the app root (like the tab): this screen leaves the
    // composition while the reader is open, so a popup kept here would be gone on return.
    val chooseForCategory = chooserCategoryNumber?.let { number ->
        displayedSubjects.firstOrNull { it.number == number }
    }
    val openMaterial: (StudyMaterialFile, String) -> Unit = { file, categoryTitle ->
        if (file.assetPath == StudyMaterialCatalog.GOLDEN_ENGLISH_PATH) onChoosingGoldenUnitsChange(true)
        else onOpen(file.asVolume(categoryTitle))
    }
    val categories = listOf(StudyMaterialKind.Exam, StudyMaterialKind.Summary)

    Column(Modifier.fillMaxSize().background(appColor(StudyNight)).safeDrawingPadding()) {
        Column(Modifier.weight(1f).fillMaxWidth().padding(horizontal = 16.dp)) {
            Column(
                modifier = Modifier.fillMaxWidth().padding(top = 12.dp, bottom = 13.dp),
                horizontalAlignment = Alignment.Start,
            ) {
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    Image(
                        painter = painterResource(R.drawable.library_wordmark),
                        contentDescription = "SHADOWBOOKS",
                        modifier = Modifier.width(152.dp).height(30.dp),
                    )
                    Spacer(Modifier.weight(1f))
                    SpinningGearButton(onClick = { showSettings = true })
                }
                Spacer(Modifier.height(16.dp))
                Text(
                    if (bookNumberFilter == null) "الملخصات والاختبارات" else kind.label,
                    color = appColor(Color.White),
                    fontFamily = StudyFont,
                    fontWeight = FontWeight.ExtraBold,
                    fontSize = 25.sp,
                )
            }

            if (bookNumberFilter == null) {
                Row(
                    modifier = Modifier.fillMaxWidth().padding(bottom = 10.dp),
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    categories.forEach { option ->
                        val selected = option == kind
                        Row(
                            modifier = Modifier.weight(1f).height(44.dp).clip(RoundedCornerShape(16.dp))
                                .background(if (selected) appColor(Color(0xFF123E59)) else appColor(Color(0xFF101E32)))
                                .border(1.dp, if (selected) appColor(StudyCyan).copy(alpha = .8f) else appColor(Color(0xFF30445D)), RoundedCornerShape(16.dp))
                                .clickable(role = Role.Button, onClick = { onKindChange(option) })
                                .padding(horizontal = 8.dp),
                            horizontalArrangement = Arrangement.Center,
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Icon(
                                Icons.Filled.Description,
                                contentDescription = null,
                                tint = if (selected) appColor(StudyCyan) else appColor(Color(0xFF8DA2BB)),
                                modifier = Modifier.size(18.dp),
                            )
                            Spacer(Modifier.width(6.dp))
                            Text(
                                option.label,
                                color = if (selected) appColor(StudyCyan) else appColor(Color(0xFFB9C6D8)),
                                fontFamily = StudyFont,
                                fontSize = 14.sp,
                            )
                        }
                    }
                }
            }

            val count = if (bookNumberFilter == null) {
                bySubject.values.sumOf { it.size }
            } else {
                displayedSubjects.sumOf { it.files.size }
            }
            if (count == 0 && kind != StudyMaterialKind.Exam) {
                Card(
                    modifier = Modifier.fillMaxWidth().padding(bottom = 8.dp)
                        .clickable(role = Role.Button, onClick = onOpenStore),
                    shape = RoundedCornerShape(14.dp),
                    colors = CardDefaults.cardColors(containerColor = appColor(Color(0xFF12253B))),
                ) {
                    Row(
                        Modifier.fillMaxWidth().padding(horizontal = 13.dp, vertical = 11.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Icon(Icons.Filled.Description, contentDescription = null, tint = appColor(StudyGold), modifier = Modifier.size(21.dp))
                        Spacer(Modifier.width(9.dp))
                        Text(
                            "ستظهر الملفات هنا بعد إضافتها.",
                            color = appColor(Color(0xFFE0E9F4)),
                            fontFamily = StudyFont,
                            fontSize = 13.sp,
                        )
                    }
                }
            }

            // Same slim shelf as «ملفات الهاتف»: four narrow covers to a
            // row, small shortened names underneath — no full titles.
            LazyVerticalGrid(
                columns = GridCells.Fixed(4),
                modifier = Modifier.weight(1f).fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp),
                contentPadding = PaddingValues(top = 3.dp, bottom = 16.dp),
            ) {
                if (kind == StudyMaterialKind.Exam) {
                    if (bookNumberFilter != null) {
                        item(key = "automatic-quiz-$bookNumberFilter") {
                            AutomaticQuizShortcutCard(
                                detail = if (bookNumberFilter == 1) {
                                    "النموذج الأول داخل التطبيق"
                                } else {
                                    "نماذج معتمدة تُنزّل من المتجر"
                                },
                                onClick = { onOpenAutomaticQuiz(bookNumberFilter) },
                            )
                        }
                    } else {
                        item(key = "automatic-quiz-subject-picker") {
                            AutomaticQuizShortcutCard(
                                detail = "اختر المادة لبدء الاختبار",
                                onClick = { showAutomaticQuizSubjectPicker = true },
                            )
                        }
                    }
                }
                if (bookNumberFilter != null) {
                    val categoryTitle = displayedSubjects.firstOrNull()?.title.orEmpty()
                    val files = displayedSubjects.flatMap(StudyResourceCategory::files)
                        .distinctBy(StudyMaterialFile::assetPath)
                    gridItems(files, key = StudyMaterialFile::assetPath) { file ->
                        val fileCategory = BookCatalog.books.firstOrNull { it.number == file.bookNumber }?.title
                            ?: if (file.bookNumber == StudyMaterialCatalog.GENERAL_ISLAMIC_NUMBER) "الإسلامية" else categoryTitle
                        StudyFileCard(file) { openMaterial(file, fileCategory) }
                    }
                } else {
                    gridItems(displayedSubjects, key = { it.number }) { subject ->
                        StudySubjectCard(subject.title, subject.number, kind, subject.files) {
                            val files = subject.files
                            when (files.size) {
                                0 -> Unit
                                1 -> openMaterial(files.single(), subject.title)
                                else -> onChooserCategoryChange(subject.number)
                            }
                        }
                    }
                }
            }
        }
        HomeBottomNavigation(
            selected = HomeTab.Library,
            onLibrary = onLibrary,
            onTimetable = onTimetable,
            onDevicePdfs = onDevicePdfs,
            onStore = onOpenStore,
        )
    }

    chooseForCategory?.let { category ->
        AlertDialog(
            onDismissRequest = { onChooserCategoryChange(null) },
            containerColor = appColor(Color(0xFF13233A)),
            title = { Text(category.title, color = appColor(Color.White), fontFamily = StudyFont, fontWeight = FontWeight.Bold) },
            text = {
                StudyFileGrid(
                    files = category.files,
                    onOpen = { file -> openMaterial(file, category.title) },
                )
            },
            confirmButton = {},
        )
    }

    if (showAutomaticQuizSubjectPicker) {
        AlertDialog(
            onDismissRequest = { showAutomaticQuizSubjectPicker = false },
            containerColor = appColor(Color(0xFF13233A)),
            title = {
                Text("اختر مادة الاختبار الآلي", color = appColor(Color.White), fontFamily = StudyFont, fontWeight = FontWeight.Bold)
            },
            text = {
                Column(
                    Modifier.heightIn(max = 420.dp).verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(3.dp),
                ) {
                    BookCatalog.books.forEach { book ->
                        TextButton(onClick = {
                            showAutomaticQuizSubjectPicker = false
                            onOpenAutomaticQuiz(book.number)
                        }) {
                            Text(
                                book.title,
                                modifier = Modifier.fillMaxWidth(),
                                color = appColor(Color.White),
                                fontFamily = StudyFont,
                                fontWeight = FontWeight.Bold,
                                fontSize = 15.sp,
                            )
                        }
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = { showAutomaticQuizSubjectPicker = false }) {
                    Text("إغلاق", color = appColor(StudyCyan), fontFamily = StudyFont)
                }
            },
        )
    }

    if (choosingGoldenUnits) {
        AlertDialog(
            onDismissRequest = { onChoosingGoldenUnitsChange(false) },
            containerColor = appColor(Color(0xFF13233A)),
            title = { Text(StudyMaterialCatalog.GOLDEN_ENGLISH_TITLE, color = appColor(Color.White), fontFamily = StudyFont, fontWeight = FontWeight.Bold) },
            text = {
                StudyFileGrid(
                    files = goldenUnits,
                    onOpen = { unit ->
                        onOpen(unit.asVolume(StudyMaterialCatalog.GOLDEN_ENGLISH_TITLE))
                    },
                )
            },
            confirmButton = {},
        )
    }

    if (showSettings) {
        SettingsSheet(onDismiss = { showSettings = false })
    }
}

@Composable
private fun AutomaticQuizShortcutCard(
    detail: String,
    onClick: () -> Unit,
) {
    val shape = RoundedCornerShape(12.dp)
    Column(
        Modifier.fillMaxWidth()
            .clip(shape)
            .background(appColor(StudyCard))
            .clickable(role = Role.Button, onClick = onClick)
            .padding(5.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        Box(
            Modifier.fillMaxWidth().aspectRatio(0.72f)
                .clip(RoundedCornerShape(8.dp))
                .background(appColor(Color(0xFF123E59))),
            contentAlignment = Alignment.Center,
        ) {
            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                Icon(Icons.Filled.Bolt, contentDescription = null, tint = appColor(StudyCyan), modifier = Modifier.size(25.dp))
                Text(
                    "الاختبار الآلي",
                    color = appColor(Color.White),
                    fontFamily = StudyFont,
                    fontWeight = FontWeight.ExtraBold,
                    fontSize = 11.sp,
                    lineHeight = 14.sp,
                    textAlign = androidx.compose.ui.text.style.TextAlign.Center,
                )
            }
        }
        Text(
            detail,
            color = appColor(StudyCyan),
            fontFamily = StudyFont,
            fontSize = 8.sp,
            lineHeight = 11.sp,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

/** Two-column grid of file cards with real covers; favourites (★) pinned first. */
@Composable
private fun StudyFileGrid(
    files: List<StudyMaterialFile>,
    onOpen: (StudyMaterialFile) -> Unit,
) {
    val context = LocalContext.current
    LaunchedEffect(Unit) { Favorites.load(context) }
    val sorted = remember(files, Favorites.keys) {
        files.sortedWith(
            compareByDescending<StudyMaterialFile> {
                Favorites.isFavorite("books/${it.assetPath}")
            }.thenBy { it.title },
        )
    }
    Column(
        modifier = Modifier.heightIn(max = 430.dp).verticalScroll(rememberScrollState()),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        sorted.chunked(4).forEach { pair ->
            Row(
                Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                pair.forEach { file ->
                    Box(Modifier.weight(1f)) {
                        StudyFileCard(file = file, onOpen = { onOpen(file) })
                    }
                }
                if (pair.size == 1) Spacer(Modifier.weight(1f))
            }
        }
    }
}

/**
 * A drawn cover for the two built-in ministry guides: the title itself is
 * the artwork, on a bright ministry-flavoured gradient.
 */
@Composable
private fun GuideCover(title: String, number: Int, modifier: Modifier = Modifier) {
    val colors = if (number == StudyMaterialCatalog.MINISTRY_MODELS_GUIDE_NUMBER) {
        listOf(appColor(Color(0xFF0E5E78)), appColor(Color(0xFF123E59)), appColor(Color(0xFF147B69)))
    } else {
        listOf(appColor(Color(0xFF765521)), appColor(Color(0xFF8C6430)), appColor(Color(0xFF5E4A12)))
    }
    Box(
        modifier.background(androidx.compose.ui.graphics.Brush.linearGradient(colors))
            .padding(horizontal = 10.dp, vertical = 8.dp),
        contentAlignment = Alignment.Center,
    ) {
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            Icon(
                Icons.Filled.Description,
                contentDescription = null,
                tint = appColor(Color(0xFFFFE9B0)),
                modifier = Modifier.size(22.dp),
            )
            Spacer(Modifier.height(5.dp))
            Text(
                title,
                color = appColor(Color.White),
                fontFamily = StudyFont,
                fontWeight = FontWeight.ExtraBold,
                fontSize = 11.sp,
                lineHeight = 14.sp,
                maxLines = 4,
                overflow = TextOverflow.Ellipsis,
                textAlign = androidx.compose.ui.text.style.TextAlign.Center,
            )
            Text(
                "دليل داخل التطبيق",
                color = appColor(Color(0xFFFFC86B)),
                fontFamily = StudyFont,
                fontSize = 10.sp,
                modifier = Modifier.padding(top = 3.dp),
            )
        }
    }
}

@Composable
private fun StudyFileCard(file: StudyMaterialFile, onOpen: () -> Unit) {
    val context = LocalContext.current
    val dest = "books/${file.assetPath}"
    val favorite = Favorites.isFavorite(dest)
    // Golden-English units 2 and 3 wear their own supplied artwork
    // (the antique blue book) instead of the PDF's first page.
    val goldenCover = remember(file.assetPath) {
        when (StudyMaterialCatalog.goldenUnitNumber(file.assetPath)) {
            1 -> R.drawable.golden_english_unit1
            2 -> R.drawable.golden_english_unit2
            3 -> R.drawable.golden_english_unit3
            else -> null
        }
    }
    var cover by remember(dest) { mutableStateOf(StoreCovers.peek(dest)) }
    LaunchedEffect(dest) {
        if (cover == null && goldenCover == null) {
            cover = StoreCovers.loadForDest(context, dest)
        }
    }
    Column(
        Modifier.fillMaxWidth()
            .clip(RoundedCornerShape(12.dp))
            .background(appColor(Color(0xFF101E32)))
            .clickable(role = Role.Button, onClick = onOpen)
            .padding(7.dp),
    ) {
        Box(
            Modifier.fillMaxWidth().aspectRatio(0.72f)
                .clip(RoundedCornerShape(8.dp))
                .background(appColor(Color(0xFF1B2C47))),
            contentAlignment = Alignment.Center,
        ) {
            val bitmap = cover
            when {
                goldenCover != null -> Image(
                    painter = painterResource(goldenCover),
                    contentDescription = null,
                    modifier = Modifier.fillMaxSize(),
                    contentScale = ContentScale.Crop,
                )
                StudyMaterialCatalog.isGuideBook(file.bookNumber) ->
                    GuideCover(file.title, file.bookNumber, Modifier.fillMaxSize())
                bitmap != null -> Image(
                    bitmap.asImageBitmap(),
                    contentDescription = null,
                    modifier = Modifier.fillMaxSize(),
                    // Tall first page filling the slim tile, like ملفات الهاتف.
                    contentScale = ContentScale.Crop,
                )
                else -> Icon(
                    Icons.Filled.Description,
                    contentDescription = null,
                    tint = appColor(StudyCyan),
                    modifier = Modifier.size(28.dp),
                )
            }
            IconButton(
                onClick = { Favorites.toggle(context, dest) },
                modifier = Modifier.align(Alignment.TopEnd).size(32.dp),
            ) {
                Icon(
                    if (favorite) Icons.Filled.Star else Icons.Filled.StarBorder,
                    contentDescription = if (favorite) "إزالة من المفضلة" else "إضافة إلى المفضلة",
                    tint = if (favorite) appColor(Color(0xFFFFC86B)) else appColor(Color.White),
                    modifier = Modifier.size(19.dp),
                )
            }
        }
        Spacer(Modifier.height(6.dp))
        // Name + size in one small transparent strip under the cover.
        Column(
            Modifier.fillMaxWidth()
                .clip(RoundedCornerShape(8.dp))
                .background(appColor(Color.White).copy(alpha = 0.07f))
                .padding(horizontal = 7.dp, vertical = 5.dp),
        ) {
            Text(
                file.title,
                color = appColor(Color.White),
                fontFamily = StudyFont,
                fontWeight = FontWeight.Bold,
                fontSize = 9.5.sp,
                lineHeight = 12.sp,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
            val sizeText = remember(file.assetPath) { studyFileSizeText(context, file) }
            if (sizeText != null) {
                Text(
                    sizeText,
                    color = appColor(Color(0xFF9DADC0)),
                    fontFamily = StudyFont,
                    fontSize = 8.sp,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
    }
}

private fun studyFileSizeText(context: android.content.Context, file: StudyMaterialFile): String? {
    val bytes = try {
        val local = StoreContent.localFile(context, "books/${file.assetPath}")
        if (local.isFile) {
            local.length()
        } else {
            context.assets.openFd("books/${file.assetPath}").length
        }
    } catch (e: Exception) {
        0L
    }
    if (bytes <= 0L) return null
    val megabytes = bytes / 1_048_576.0
    return if (megabytes < 1.0) {
        "${bytes / 1024} كيلوبايت"
    } else {
        String.format(java.util.Locale.US, "%.1f ميجا", megabytes)
    }
}

@Composable
private fun StudySubjectCard(
    title: String,
    subjectNumber: Int,
    kind: StudyMaterialKind,
    files: List<StudyMaterialFile>,
    onClick: () -> Unit,
) {
    val context = LocalContext.current
    val enabled = files.isNotEmpty()
    val tileColor = SubjectTileColors[Math.floorMod(subjectNumber - 1, SubjectTileColors.size)]
    val firstDest = files.firstOrNull()?.let { "books/${it.assetPath}" }
    var cover by remember(firstDest) {
        mutableStateOf(firstDest?.let { StoreCovers.peek(it) })
    }
    LaunchedEffect(firstDest) {
        if (cover == null && firstDest != null) {
            cover = StoreCovers.loadForDest(context, firstDest)
        }
    }
    Card(
        modifier = Modifier.fillMaxWidth().clickable(enabled = enabled, role = Role.Button, onClick = onClick),
        shape = RoundedCornerShape(10.dp),
        colors = CardDefaults.cardColors(containerColor = appColor(StudyCard)),
    ) {
        Column(Modifier.fillMaxWidth()) {
            // Slim tall cover exactly like «ملفات الهاتف»: the subject wears
            // the real first page of its first file, cropped to the tile.
            Box(
                Modifier.fillMaxWidth().aspectRatio(0.72f).background(tileColor),
                contentAlignment = Alignment.Center,
            ) {
                val bitmap = cover
                when {
                    StudyMaterialCatalog.isGuideBook(subjectNumber) ->
                        GuideCover(title, subjectNumber, Modifier.fillMaxSize())
                    bitmap != null -> Image(
                        bitmap.asImageBitmap(),
                        contentDescription = null,
                        modifier = Modifier.fillMaxSize(),
                        contentScale = ContentScale.Crop,
                    )
                    else -> Icon(
                        Icons.Filled.Description,
                        contentDescription = null,
                        tint = appColor(Color.White),
                        modifier = Modifier.size(24.dp),
                    )
                }
            }
            // Small shortened name, like ملفات الهاتف — never the full title.
            Column(Modifier.fillMaxWidth().padding(horizontal = 5.dp, vertical = 5.dp)) {
                Text(
                    title,
                    color = appColor(Color.White),
                    fontFamily = StudyFont,
                    fontWeight = FontWeight.Bold,
                    fontSize = 9.5.sp,
                    lineHeight = 12.sp,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
                Text(
                    if (enabled) "${files.size} ملف" else "بانتظار الملف",
                    color = if (enabled) appColor(Color(0xFF91E6C2)) else appColor(Color(0xFF9DADC0)),
                    fontFamily = StudyFont,
                    fontSize = 8.sp,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
    }
}

private fun StudyMaterialFile.asVolume(categoryTitle: String) =
    BookVolume("$categoryTitle — $title", assetPath, "${kind.label} · $categoryTitle")
