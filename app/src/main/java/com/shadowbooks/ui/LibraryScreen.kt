package com.shadowbooks.ui

import androidx.annotation.DrawableRes
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.Headphones
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.painter.Painter
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.shadowbooks.R
import com.shadowbooks.data.Book
import com.shadowbooks.data.BookCatalog
import com.shadowbooks.data.BookVolume
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.material.icons.filled.Close
import androidx.compose.material3.IconButton
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.text.TextStyle
import com.shadowbooks.data.Favorites
import com.shadowbooks.store.StoreContent
import com.shadowbooks.ui.reader.NarrationTimeline
import androidx.compose.material.icons.filled.Search
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import java.text.NumberFormat
import java.util.Locale

private val LibraryNight = Color(0xFF02142B)
private val LibraryFont = FontFamily(Font(R.font.tajawal_regular), Font(R.font.tajawal_extrabold, FontWeight.ExtraBold))
private val ShelfTextures = intArrayOf(
    R.drawable.library_shelf_1, R.drawable.library_shelf_2, R.drawable.library_shelf_3,
    R.drawable.library_shelf_4, R.drawable.library_shelf_5,
)

// Coordinates in the approved artwork. See scripts/prepare_library_art.py. Only the
// decorative wall and plank go in a shelf texture; the covers are separate controls.
private const val BoardWidth = 952f
private const val CoverWidth = 282f
private const val CoverGap = 14f
private const val CoverTop = 15f
private val Painter.artAspect: Float get() = intrinsicSize.width / intrinsicSize.height

@OptIn(ExperimentalFoundationApi::class)
@Composable
fun LibraryScreen(
    state: LazyListState = rememberLazyListState(),
    onSelectBook: (Book) -> Unit,
    onOpenTimetable: () -> Unit,
    onOpenDevicePdfs: () -> Unit,
    onOpenStore: () -> Unit,
    onSearchOpen: (BookVolume, Boolean) -> Unit = { _, _ -> },
) {
    val context = LocalContext.current
    // Refresh shelf badges when store downloads land.
    val installedVersion = StoreContent.installedVersion
    var showSettings by remember { mutableStateOf(false) }
    // Direct in-library search: typing swaps the shelves for the results.
    var query by rememberSaveable { mutableStateOf("") }
    var searchIndex by remember { mutableStateOf<GlobalSearchIndex?>(null) }
    LaunchedEffect(Unit) {
        Favorites.load(context)
        searchIndex = buildGlobalSearchIndex(context)
    }
    val searching = query.isNotBlank()
    val results = remember(searchIndex, query, Favorites.keys) {
        if (!searching) {
            emptyList()
        } else {
            searchIndex?.query(query).orEmpty().sortedWith(
                compareByDescending<GlobalSearchHit> { Favorites.isFavorite(it.dest) }
                    .thenBy { it.section }
                    .thenBy { it.title },
            )
        }
    }
    val undownloaded = remember(context, installedVersion) {
        BookCatalog.books
            .filterNot { StoreContent.isBookAvailable(context, it) }
            .map { it.number }
            .toSet()
    }
    // «الكتاب كاملًا بصوت واحد»: books whose narration is on the device wear a
    // small headphone badge on the shelf, so the audio is discoverable where the
    // student looks for the book, not only inside the reader.
    val narrated = remember(context, installedVersion) {
        BookCatalog.books
            .filter { book ->
                val narration = StoreContent.narrationForBook(context, book) ?: return@filter false
                // The badge means «this book can be heard while its pages turn», so
                // it needs the timings too, not just the audio.
                if (NarrationTimeline.load(context) == null) return@filter false
                StoreContent.isNarrationAvailable(context, narration)
            }
            .map { it.number }
            .toSet()
    }
    val shelves = remember { BookCatalog.books.chunked(3) }
    val count = remember {
        NumberFormat.getIntegerInstance(Locale.forLanguageTag("ar-YE-u-nu-arab")).format(BookCatalog.books.size.toLong())
    }
    BoxWithConstraints(
        modifier = Modifier.fillMaxSize().background(LibraryNight).safeDrawingPadding(),
        contentAlignment = Alignment.TopCenter,
    ) {
        // Base shelf sizing on the original full safe area, not the height left after adding
        // navigation. This keeps the library artwork at its existing scale in landscape too.
        val width = minOf(maxWidth, 600.dp, (maxHeight * 1.3f).coerceAtLeast(320.dp))
        val unit = width / BoardWidth
        // Keep the heading while browsing on a phone, but let it scroll out of the way
        // in a short window or at large accessibility font sizes.
        val pinHeader = maxHeight >= 400.dp && LocalDensity.current.fontScale <= 1.35f
        Column(Modifier.fillMaxSize()) {
            Box(
                modifier = Modifier.weight(1f).fillMaxWidth(),
                contentAlignment = Alignment.TopCenter,
            ) {
                LazyColumn(state = state, modifier = Modifier.width(width).fillMaxHeight()) {
                    if (pinHeader) {
                        stickyHeader(key = "library-header") {
                            LibraryHeader(unit, count, onSettings = { showSettings = true })
                        }
                    } else {
                        item(key = "library-header") {
                            LibraryHeader(unit, count, onSettings = { showSettings = true })
                        }
                    }
                    item(key = "library-actions") {
                        LibrarySearchBar(query = query, onQueryChange = { query = it })
                    }
                    if (searching) {
                        if (query.trim().length < 2) {
                            item(key = "search-hint") { SearchHint("اكتب حرفين على الأقل. المفضّلة (★) تظهر أولًا دائمًا.") }
                        } else if (results.isEmpty()) {
                            item(key = "search-empty") { SearchHint("لا نتائج مطابقة.") }
                        } else {
                            itemsIndexed(results.chunked(2), key = { _, pair -> pair.first().dest }) { _, pair ->
                                Row(
                                    Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 4.dp),
                                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                                ) {
                                    pair.forEach { hit ->
                                        Box(Modifier.weight(1f)) {
                                            SearchHitCard(
                                                hit = hit,
                                                onOpen = onSearchOpen,
                                                onOpenStore = onOpenStore,
                                            )
                                        }
                                    }
                                    if (pair.size == 1) Spacer(Modifier.weight(1f))
                                }
                            }
                        }
                    } else {
                        itemsIndexed(shelves, key = { _, books -> books.first().number }) { index, books ->
                            ShelfRow(unit, ShelfTextures[index % ShelfTextures.size], books, undownloaded, narrated, onSelectBook)
                        }
                    }
                }
            }
            HomeBottomNavigation(
                selected = HomeTab.Library,
                onLibrary = {},
                onTimetable = onOpenTimetable,
                onDevicePdfs = onOpenDevicePdfs,
                onStore = onOpenStore,
            )
        }
    }
    if (showSettings) {
        SettingsSheet(onDismiss = { showSettings = false })
    }
}

/** Direct search field under the library header: type, and the shelves
 *  below swap themselves for the matching books — no popup, no dialog. */
@Composable
private fun LibrarySearchBar(query: String, onQueryChange: (String) -> Unit) {
    Row(
        Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 10.dp)
            .height(46.dp)
            .clip(RoundedCornerShape(14.dp))
            .background(Color(0xFF101E32))
            .border(1.dp, Color(0xFF30445D), RoundedCornerShape(14.dp))
            .padding(horizontal = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(
            Icons.Filled.Search,
            contentDescription = null,
            tint = Color(0xFF65D4FA),
            modifier = Modifier.size(20.dp),
        )
        Spacer(Modifier.width(8.dp))
        Box(Modifier.weight(1f), contentAlignment = Alignment.CenterStart) {
            if (query.isEmpty()) {
                Text(
                    "ابحث في الكتب والملخصات والاختبارات...",
                    color = Color(0xFF9DADC0),
                    fontFamily = LibraryFont,
                    fontSize = 13.sp,
                )
            }
            BasicTextField(
                value = query,
                onValueChange = onQueryChange,
                singleLine = true,
                cursorBrush = SolidColor(Color(0xFF65D4FA)),
                textStyle = TextStyle(
                    color = Color.White,
                    fontFamily = LibraryFont,
                    fontSize = 14.sp,
                ),
                modifier = Modifier.fillMaxWidth(),
            )
        }
        if (query.isNotEmpty()) {
            IconButton(onClick = { onQueryChange("") }) {
                Icon(
                    Icons.Filled.Close,
                    contentDescription = "مسح البحث",
                    tint = Color(0xFF9DADC0),
                    modifier = Modifier.size(18.dp),
                )
            }
        }
    }
}

@Composable
private fun SearchHint(text: String) {
    Text(
        text,
        color = Color(0xFF9DADC0),
        fontFamily = LibraryFont,
        fontSize = 13.sp,
        modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 18.dp),
        textAlign = TextAlign.Center,
    )
}

@Composable
private fun LibraryHeader(unit: Dp, count: String, onSettings: () -> Unit = {}) {
    Box(Modifier.fillMaxWidth().heightIn(min = unit * 223).background(LibraryNight)) {
        Image(
            painterResource(R.drawable.library_header_sky), contentDescription = null,
            modifier = Modifier.matchParentSize(), contentScale = ContentScale.FillBounds,
        )
        // The spinning settings gear lives at the top-left of every screen.
        SpinningGearButton(
            modifier = Modifier.align(Alignment.TopEnd).padding(6.dp),
            onClick = onSettings,
        )
        Row(Modifier.fillMaxWidth().padding(start = unit * 52, end = unit * 51, top = unit * 20, bottom = unit * 3)) {
            Column(Modifier.weight(1f), horizontalAlignment = Alignment.Start) {
                val logo = painterResource(R.drawable.library_wordmark)
                Image(
                    logo, contentDescription = stringResource(R.string.library_brand),
                    modifier = Modifier.padding(start = unit * 5).width(unit * 273).aspectRatio(logo.artAspect),
                )
                Spacer(Modifier.height(unit * 26))
                Text(
                    stringResource(R.string.library_title),
                    modifier = Modifier.semantics { heading() }, color = Color(0xFFF5F6F7),
                    fontFamily = LibraryFont, fontWeight = FontWeight.ExtraBold,
                    fontSize = (unit.value * 77).sp, lineHeight = (unit.value * 86).sp, letterSpacing = 0.sp,
                )
                Text(
                    stringResource(R.string.library_subtitle), color = Color(0xFF78E6F4), fontFamily = LibraryFont,
                    fontSize = (unit.value * 31).coerceAtLeast(12f).sp,
                    lineHeight = (unit.value * 39).coerceAtLeast(16f).sp, letterSpacing = 0.sp,
                )
            }
            Spacer(Modifier.width(unit * 16))
            Box(
                modifier = Modifier.padding(top = unit * 47).widthIn(min = unit * 182, max = unit * 285)
                    .heightIn(min = unit * 64)
                    .border((unit * 1.8f).coerceAtLeast(0.7.dp), Color(0xFF06B8F4), CircleShape)
                    .padding(horizontal = unit * 10, vertical = unit * 3),
                contentAlignment = Alignment.Center,
            ) {
                Text(
                    stringResource(R.string.library_subject_count, count), color = Color.White,
                    fontFamily = LibraryFont, fontSize = (unit.value * 36).coerceAtLeast(12f).sp,
                    lineHeight = (unit.value * 43).coerceAtLeast(15f).sp, letterSpacing = 0.sp, textAlign = TextAlign.Center,
                )
            }
        }
    }
}

@Composable
private fun ShelfRow(
    unit: Dp,
    @DrawableRes texture: Int,
    books: List<Book>,
    undownloaded: Set<Int>,
    narrated: Set<Int>,
    onSelectBook: (Book) -> Unit,
) {
    val shelf = painterResource(texture)
    Box(Modifier.fillMaxWidth().aspectRatio(shelf.artAspect)) {
        Image(shelf, contentDescription = null, modifier = Modifier.matchParentSize(), contentScale = ContentScale.FillBounds)
        // The app's RTL direction places the first subject on the right. A short final
        // row is centred as a group, without stretching English to fill empty slots.
        Row(
            modifier = Modifier.align(Alignment.TopCenter).padding(top = unit * CoverTop),
            horizontalArrangement = Arrangement.spacedBy(unit * CoverGap),
        ) {
            books.forEach { book ->
                val cover = painterResource(book.coverRes)
                val action = R.string.library_open_book
                Box {
                    Image(
                        painter = cover, contentDescription = book.title, contentScale = ContentScale.FillBounds,
                        modifier = Modifier.width(unit * CoverWidth).aspectRatio(cover.artAspect).clipToBounds()
                            .clickable(role = Role.Button, onClickLabel = stringResource(action)) { onSelectBook(book) },
                    )
                    if (book.number in undownloaded) {
                        Box(
                            modifier = Modifier.align(Alignment.BottomEnd).padding(3.dp).size(22.dp)
                                .clip(CircleShape).background(Color(0xCC0B1B2E)),
                            contentAlignment = Alignment.Center,
                        ) {
                            Icon(
                                Icons.Filled.Download,
                                contentDescription = "غير منزّل",
                                tint = Color(0xFF65D4FA),
                                modifier = Modifier.size(14.dp),
                            )
                        }
                    }
                    if (book.number in narrated) {
                        Box(
                            modifier = Modifier.align(Alignment.TopEnd).padding(3.dp).size(22.dp)
                                .clip(CircleShape).background(Color(0xCC0B1B2E)),
                            contentAlignment = Alignment.Center,
                        ) {
                            Icon(
                                Icons.Filled.Headphones,
                                contentDescription = "الكتاب كاملًا بصوت واحد",
                                tint = Color(0xFFFFD37A),
                                modifier = Modifier.size(14.dp),
                            )
                        }
                    }
                }
            }
        }
    }
}
