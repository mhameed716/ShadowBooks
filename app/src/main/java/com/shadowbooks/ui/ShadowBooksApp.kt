package com.shadowbooks.ui

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.ui.Modifier
import androidx.compose.runtime.Composable
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.unit.LayoutDirection
import com.shadowbooks.data.Book
import com.shadowbooks.data.BookCatalog
import com.shadowbooks.data.BookVolume
import com.shadowbooks.data.Favorites
import com.shadowbooks.data.LastRead
import com.shadowbooks.data.LastReadStore
import com.shadowbooks.data.QuizProgressStore
import com.shadowbooks.data.StudyMaterialKind
import com.shadowbooks.store.PackImportRequest
import com.shadowbooks.store.StoreContent
import com.shadowbooks.store.StoreDownloader
import com.shadowbooks.store.TrashBin

private enum class AppDestination { Welcome, Library, BookDetails, AutomaticQuiz, Timetable, StudyResources, DevicePdfs, VolumeChooser, Reader, Store }

private fun Book.availableVolumes() = volumes.ifEmpty { listOf(BookVolume(title, fileName)) }

private fun restoredDestination(name: String?, fallback: AppDestination): AppDestination =
    AppDestination.values().firstOrNull { it.name == name } ?: fallback

@Composable
fun ShadowBooksApp(onExit: () -> Unit) {
    val context = LocalContext.current.applicationContext
    val restoredSession = remember(context) { AppSessionStore.load(context) }
    // rememberSaveable restores Android's saved task state; the preferences snapshot
    // also covers process recreation when Android cannot retain the Compose bundle.
    var destination by rememberSaveable(key = "app_destination_welcome_v2") {
        mutableStateOf(restoredDestination(restoredSession?.destination, AppDestination.Welcome))
    }
    var bookNumber by rememberSaveable { mutableIntStateOf(restoredSession?.bookNumber ?: 0) }
    var volumeFile by rememberSaveable { mutableStateOf(restoredSession?.volumeFile.orEmpty()) }
    var readerTitle by rememberSaveable { mutableStateOf(restoredSession?.readerTitle.orEmpty()) }
    var readerDescription by rememberSaveable { mutableStateOf(restoredSession?.readerDescription.orEmpty()) }
    var readerContentUri by rememberSaveable { mutableStateOf(restoredSession?.readerContentUri.orEmpty()) }
    var readerFromResources by rememberSaveable { mutableStateOf(restoredSession?.readerFromResources ?: false) }
    var readerFromBookDetails by rememberSaveable { mutableStateOf(restoredSession?.readerFromBookDetails ?: false) }
    // A book-details entry filters the existing summaries/exams screen to that book only.
    var studyBookNumberFilter by rememberSaveable { mutableStateOf(restoredSession?.studyBookNumberFilter) }
    var storeReturnDestination by rememberSaveable {
        mutableStateOf(restoredDestination(restoredSession?.storeReturnDestination, AppDestination.Library))
    }
    var automaticQuizReturnDestination by rememberSaveable {
        mutableStateOf(restoredDestination(restoredSession?.automaticQuizReturnDestination, AppDestination.BookDetails))
    }
    // Kept at the root (never leaves composition) so returning from the reader restores the same tab.
    var studyKind by rememberSaveable {
        mutableStateOf(runCatching { StudyMaterialKind.valueOf(restoredSession?.studyKind.orEmpty()) }.getOrDefault(StudyMaterialKind.Exam))
    }
    // Same treatment for the file-chooser popup: still open when back from the reader.
    var studyChooserCategory by rememberSaveable { mutableStateOf(restoredSession?.studyChooserCategory) }
    var studyChoosingGoldenUnits by rememberSaveable { mutableStateOf(restoredSession?.studyChoosingGoldenUnits ?: false) }
    var readerFromDevicePdfs by rememberSaveable { mutableStateOf(restoredSession?.readerFromDevicePdfs ?: false) }
    var readerFromStore by rememberSaveable { mutableStateOf(restoredSession?.readerFromStore ?: false) }
    var storeSection by rememberSaveable { mutableIntStateOf(restoredSession?.storeSection ?: STORE_SECTION_LIBRARY) }
    var showAppExitConfirmation by rememberSaveable { mutableStateOf(false) }
    var appExitConfirmed by rememberSaveable { mutableStateOf(false) }
    val libraryScroll = rememberLazyListState()

    SideEffect {
        if (!appExitConfirmed) {
            AppSessionStore.save(
                context,
                AppSessionSnapshot(
                    destination = destination.name,
                    bookNumber = bookNumber,
                    volumeFile = volumeFile,
                    readerTitle = readerTitle,
                    readerDescription = readerDescription,
                    readerContentUri = readerContentUri,
                    readerFromResources = readerFromResources,
                    readerFromBookDetails = readerFromBookDetails,
                    readerFromDevicePdfs = readerFromDevicePdfs,
                    readerFromStore = readerFromStore,
                    studyBookNumberFilter = studyBookNumberFilter,
                    studyKind = studyKind.name,
                    studyChooserCategory = studyChooserCategory,
                    studyChoosingGoldenUnits = studyChoosingGoldenUnits,
                    storeReturnDestination = storeReturnDestination.name,
                    automaticQuizReturnDestination = automaticQuizReturnDestination.name,
                    storeSection = storeSection,
                ),
            )
        }
    }

    // «شرح التطبيق» guided tour: on a fresh install it walks through the
    // whole app; after an update it only explains what that update added.
    var tourSteps by remember { mutableStateOf<List<TourStep>>(emptyList()) }
    var tourIndex by rememberSaveable { mutableIntStateOf(0) }
    LaunchedEffect(Unit) {
        tourSteps = AppTour.pendingSteps(context, com.shadowbooks.BuildConfig.VERSION_CODE)
    }
    val tourStep = tourSteps.getOrNull(tourIndex)
    val finishTour: () -> Unit = {
        AppTour.markSeen(context, com.shadowbooks.BuildConfig.VERSION_CODE)
        tourSteps = emptyList()
        tourIndex = 0
        destination = AppDestination.Library
    }

    // Half-finished downloads pick themselves back up when the app opens.
    LaunchedEffect(Unit) {
        LastReadStore.peek(context)
        StoreDownloader.resumeUnfinished(context)
        // The trash purges itself monthly: anything deleted over 30 days ago
        // is erased forever at app start, as the settings promise.
        TrashBin.purgeExpired(context)
        Favorites.load(context)
    }

    // «متابعة القراءة»: every opened volume is remembered with its page.
    LaunchedEffect(destination, volumeFile, readerContentUri) {
        if (destination == AppDestination.Reader && volumeFile.isNotBlank()) {
            val previous = LastReadStore.load(context)
            val origin = when {
                readerContentUri.isNotBlank() -> "device"
                readerFromStore -> "store"
                readerFromResources -> "resources"
                else -> "library"
            }
            val catalogTitle = BookCatalog.books
                .firstOrNull { candidate ->
                    candidate.fileName == volumeFile ||
                        candidate.volumes.any { it.fileName == volumeFile }
                }
                ?.let { candidate ->
                    candidate.volumes.firstOrNull { it.fileName == volumeFile }?.title
                        ?: candidate.title
                }
            LastReadStore.save(
                context,
                LastRead(
                    fileName = volumeFile,
                    title = readerTitle.ifBlank {
                        catalogTitle ?: volumeFile.removeSuffix(".pdf").replace('_', ' ')
                    },
                    description = readerDescription,
                    contentUri = readerContentUri,
                    origin = origin,
                    bookNumber = bookNumber,
                    page = if (previous?.fileName == volumeFile) previous.page else 0,
                ),
            )
        }
    }

    // A downloaded file opened from the settings («الملفات المحمّلة») routes
    // straight into the reader, whichever screen the settings were opened on.
    val pendingSettingsOpen = SettingsOpenRequest.pending
    LaunchedEffect(pendingSettingsOpen, destination) {
        val request = pendingSettingsOpen ?: return@LaunchedEffect
        if (destination == AppDestination.Welcome || destination == AppDestination.Reader) {
            return@LaunchedEffect
        }
        SettingsOpenRequest.pending = null
        readerFromResources = request.fromResources
        readerFromBookDetails = false
        readerFromStore = false
        readerFromDevicePdfs = false
        readerContentUri = ""
        volumeFile = request.volume.fileName
        readerTitle = request.volume.title
        readerDescription = request.volume.description
        if (!request.fromResources) {
            BookCatalog.books.firstOrNull { candidate ->
                candidate.fileName == request.volume.fileName ||
                    candidate.volumes.any { it.fileName == request.volume.fileName }
            }?.let { bookNumber = it.number }
        }
        destination = AppDestination.Reader
    }

    val pendingAutomaticQuizBookNumber = SettingsOpenRequest.pendingAutomaticQuizBookNumber
    LaunchedEffect(pendingAutomaticQuizBookNumber, destination) {
        val targetNumber = pendingAutomaticQuizBookNumber ?: return@LaunchedEffect
        if (destination == AppDestination.Welcome || destination == AppDestination.Reader) {
            return@LaunchedEffect
        }
        SettingsOpenRequest.pendingAutomaticQuizBookNumber = null
        if (BookCatalog.books.none { it.number == targetNumber }) return@LaunchedEffect
        automaticQuizReturnDestination = destination
        bookNumber = targetNumber
        destination = AppDestination.AutomaticQuiz
    }

    // A library pack opened from outside goes to the store for import — after
    // the welcome screen, never instead of it.
    val pendingPackUri = PackImportRequest.pendingUri
    LaunchedEffect(pendingPackUri, destination) {
        if (pendingPackUri != null &&
            destination != AppDestination.Welcome &&
            destination != AppDestination.Store
        ) {
            studyBookNumberFilter = null
            storeReturnDestination = AppDestination.Library
            destination = AppDestination.Store
        }
    }
    val book = BookCatalog.books.firstOrNull { it.number == bookNumber }
    val bookVolume = book?.availableVolumes()?.find { it.fileName == volumeFile }
    val readerVolume = when {
        destination != AppDestination.Reader -> null
        readerContentUri.isNotBlank() -> BookVolume(
            title = readerTitle,
            fileName = volumeFile,
            description = readerDescription,
            contentUri = readerContentUri,
        )
        readerFromStore && volumeFile.isNotBlank() -> BookVolume(readerTitle, volumeFile, readerDescription)
        readerFromResources && volumeFile.isNotBlank() -> BookVolume(readerTitle, volumeFile, readerDescription)
        else -> bookVolume
    }
    val screen = when {
        // The global, unfiltered summaries/exams landing page is intentionally not a navigation route.
        // Study resources remain available from each book's own detail screen.
        destination == AppDestination.StudyResources && studyBookNumberFilter == null -> AppDestination.Library
        destination == AppDestination.Reader && readerVolume == null -> AppDestination.Library
        destination == AppDestination.BookDetails && book == null -> AppDestination.Library
        destination == AppDestination.AutomaticQuiz && book == null -> AppDestination.Library
        destination == AppDestination.VolumeChooser && book == null -> AppDestination.Library
        else -> destination
    }
    val back: () -> Unit = {
        when (screen) {
            AppDestination.Reader -> destination = when {
                readerFromStore -> AppDestination.Store
                readerFromDevicePdfs -> AppDestination.DevicePdfs
                readerFromResources -> if (studyBookNumberFilter != null) {
                    AppDestination.StudyResources
                } else if (book != null) {
                    AppDestination.BookDetails
                } else {
                    AppDestination.Library
                }
                readerFromBookDetails -> if ((book?.volumes?.size ?: 0) > 1) {
                    AppDestination.VolumeChooser
                } else {
                    AppDestination.BookDetails
                }
                book != null && book.volumes.size > 1 -> AppDestination.VolumeChooser
                else -> AppDestination.Library
            }
            AppDestination.StudyResources -> destination =
                if (studyBookNumberFilter != null) AppDestination.BookDetails else AppDestination.Library
            AppDestination.DevicePdfs -> destination = AppDestination.Library
            AppDestination.VolumeChooser -> destination =
                if (readerFromBookDetails) AppDestination.BookDetails else AppDestination.Library
            AppDestination.Timetable -> destination = AppDestination.Library
            AppDestination.Store -> {
                destination = storeReturnDestination
                storeReturnDestination = AppDestination.Library
            }
            AppDestination.AutomaticQuiz -> destination = automaticQuizReturnDestination
            AppDestination.BookDetails -> destination = AppDestination.Library
            AppDestination.Library -> destination = AppDestination.Welcome
            AppDestination.Welcome -> showAppExitConfirmation = true
        }
    }
    val continueReading: () -> Unit = {
        LastReadStore.load(context)?.let { last ->
            readerFromResources = last.origin == "resources"
            readerFromBookDetails = false
            // A book last opened from the store resumes AS a store book, so
            // Back returns to the store — not to the library shelf.
            readerFromStore = last.origin == "store"
            readerFromDevicePdfs = last.origin == "device"
            readerContentUri = last.contentUri
            volumeFile = last.fileName
            readerTitle = last.title
            readerDescription = last.description
            if (last.origin == "library") bookNumber = last.bookNumber
            destination = AppDestination.Reader
        }
        Unit
    }
    val hasLastRead = LastReadStore.lastRead != null
    // The tour walks the student to each step's own screen as it speaks.
    LaunchedEffect(tourStep?.id, screen) {
        val step = tourStep ?: return@LaunchedEffect
        if (screen == AppDestination.Welcome ||
            screen == AppDestination.Reader ||
            screen == AppDestination.VolumeChooser
        ) {
            return@LaunchedEffect
        }
        destination = when (step.screen) {
            TourScreen.Library -> AppDestination.Library
            TourScreen.Store -> AppDestination.Store
            TourScreen.Study -> {
                // Keep the tour's study stop inside the same book-specific route students use normally.
                bookNumber = 1
                studyKind = StudyMaterialKind.Summary
                studyBookNumberFilter = 1
                AppDestination.StudyResources
            }
            TourScreen.Device -> AppDestination.DevicePdfs
            TourScreen.Timetable -> AppDestination.Timetable
            TourScreen.AutomaticQuiz -> {
                bookNumber = 1
                automaticQuizReturnDestination = AppDestination.StudyResources
                AppDestination.AutomaticQuiz
            }
        }
    }
    CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Rtl) {
        BackHandler(onBack = back)
        // Replace the obstructive floating shortcut with a global two-finger tap.
        // Keep the PDF reader excluded so its existing pinch-to-zoom stays unchanged.
        Box(
            Modifier.fillMaxSize().resumeLastReadOnTwoFingerTap(
                enabled = hasLastRead && screen != AppDestination.Welcome && screen != AppDestination.Reader && screen != AppDestination.AutomaticQuiz,
                onResume = continueReading,
            ),
        ) {
        when (screen) {
            AppDestination.Welcome -> WelcomeScreen { destination = AppDestination.Library }
            AppDestination.Library -> LibraryScreen(
                state = libraryScroll,
                onSelectBook = { selected ->
                    bookNumber = selected.number
                    readerFromResources = false
                    readerFromBookDetails = false
                    readerFromDevicePdfs = false
                    readerFromStore = false
                    readerContentUri = ""
                    studyBookNumberFilter = null
                    storeReturnDestination = AppDestination.Library
                    destination = AppDestination.BookDetails
                },
                onOpenTimetable = {
                    studyBookNumberFilter = null
                    destination = AppDestination.Timetable
                },
                onOpenDevicePdfs = {
                    studyBookNumberFilter = null
                    destination = AppDestination.DevicePdfs
                },
                onOpenStore = {
                    studyBookNumberFilter = null
                    storeReturnDestination = AppDestination.Library
                    storeSection = STORE_SECTION_LIBRARY
                    destination = AppDestination.Store
                },
                onSearchOpen = { volume, fromResources ->
                    readerFromResources = fromResources
                    readerFromBookDetails = false
                    readerFromStore = false
                    readerFromDevicePdfs = false
                    readerContentUri = volume.contentUri.orEmpty()
                    volumeFile = volume.fileName
                    readerTitle = volume.title
                    readerDescription = volume.description
                    if (!fromResources) {
                        BookCatalog.books.firstOrNull { candidate ->
                            candidate.fileName == volume.fileName ||
                                candidate.volumes.any { it.fileName == volume.fileName }
                        }?.let { bookNumber = it.number }
                    }
                    destination = AppDestination.Reader
                },
            )
            AppDestination.AutomaticQuiz -> AutomaticQuizScreen(
                book = checkNotNull(book),
                onBack = { destination = automaticQuizReturnDestination },
            )
            AppDestination.BookDetails -> BookDetailScreen(
                book = checkNotNull(book),
                onBack = back,
                onOpenBook = {
                    val selected = checkNotNull(book)
                    readerFromResources = false
                    readerFromBookDetails = true
                    readerFromDevicePdfs = false
                    readerFromStore = false
                    readerContentUri = ""
                    storeReturnDestination = AppDestination.Library
                    val volumes = selected.availableVolumes()
                    volumeFile = volumes.first().fileName
                    destination = when {
                        volumes.size > 1 -> AppDestination.VolumeChooser
                        StoreContent.isBookAvailable(context, selected) -> AppDestination.Reader
                        else -> {
                            storeSection = STORE_SECTION_LIBRARY
                            storeReturnDestination = AppDestination.BookDetails
                            AppDestination.Store
                        }
                    }
                },
                onSummaries = {
                    studyKind = StudyMaterialKind.Summary
                    studyBookNumberFilter = checkNotNull(book).number
                    studyChooserCategory = null
                    studyChoosingGoldenUnits = false
                    storeReturnDestination = AppDestination.Library
                    destination = AppDestination.StudyResources
                },
                onExams = {
                    studyKind = StudyMaterialKind.Exam
                    studyBookNumberFilter = checkNotNull(book).number
                    studyChooserCategory = null
                    studyChoosingGoldenUnits = false
                    storeReturnDestination = AppDestination.Library
                    destination = AppDestination.StudyResources
                },
                onAutomaticTest = {
                    automaticQuizReturnDestination = AppDestination.BookDetails
                    destination = AppDestination.AutomaticQuiz
                },
                onLibrary = {
                    studyBookNumberFilter = null
                    storeReturnDestination = AppDestination.Library
                    destination = AppDestination.Library
                },
                onTimetable = {
                    studyBookNumberFilter = null
                    destination = AppDestination.Timetable
                },
                onDevicePdfs = {
                    studyBookNumberFilter = null
                    destination = AppDestination.DevicePdfs
                },
                onStore = {
                    studyBookNumberFilter = null
                    storeReturnDestination = AppDestination.BookDetails
                    storeSection = STORE_SECTION_LIBRARY
                    destination = AppDestination.Store
                },
            )
            AppDestination.Timetable -> TimetableScreen(
                onLibrary = { studyBookNumberFilter = null; destination = AppDestination.Library },
                onDevicePdfs = { studyBookNumberFilter = null; destination = AppDestination.DevicePdfs },
                onStore = { studyBookNumberFilter = null; storeReturnDestination = AppDestination.Library; destination = AppDestination.Store },
            )
            AppDestination.StudyResources -> StudyResourcesScreen(
                kind = studyKind,
                bookNumberFilter = studyBookNumberFilter,
                onKindChange = { studyKind = it; studyChooserCategory = null; studyChoosingGoldenUnits = false },
                chooserCategoryNumber = studyChooserCategory,
                onChooserCategoryChange = { studyChooserCategory = it },
                choosingGoldenUnits = studyChoosingGoldenUnits,
                onChoosingGoldenUnitsChange = { studyChoosingGoldenUnits = it },
                onLibrary = { studyBookNumberFilter = null; destination = AppDestination.Library },
                onTimetable = { studyBookNumberFilter = null; destination = AppDestination.Timetable },
                onDevicePdfs = { studyBookNumberFilter = null; destination = AppDestination.DevicePdfs },
                onOpenStore = {
                    storeReturnDestination = if (studyBookNumberFilter != null) {
                        AppDestination.StudyResources
                    } else {
                        AppDestination.Library
                    }
                    storeSection = if (studyKind == StudyMaterialKind.Summary) {
                        STORE_SECTION_SUMMARY
                    } else {
                        STORE_SECTION_EXAM
                    }
                    destination = AppDestination.Store
                },
                onOpenAutomaticQuiz = { targetNumber ->
                    automaticQuizReturnDestination = AppDestination.StudyResources
                    bookNumber = targetNumber
                    destination = AppDestination.AutomaticQuiz
                },
                onOpen = { selected ->
                    readerFromResources = true
                    readerFromBookDetails = false
                    readerFromDevicePdfs = false
                    readerFromStore = false
                    readerContentUri = ""
                    volumeFile = selected.fileName
                    readerTitle = selected.title
                    readerDescription = selected.description
                    destination = AppDestination.Reader
                },
            )
            AppDestination.DevicePdfs -> DevicePdfsScreen(
                onLibrary = { studyBookNumberFilter = null; destination = AppDestination.Library },
                onTimetable = { studyBookNumberFilter = null; destination = AppDestination.Timetable },
                onStore = { studyBookNumberFilter = null; storeReturnDestination = AppDestination.Library; destination = AppDestination.Store },
                onOpen = { selected ->
                    readerFromResources = false
                    readerFromBookDetails = false
                    readerFromDevicePdfs = true
                    readerFromStore = false
                    volumeFile = selected.fileName
                    readerTitle = selected.title
                    readerDescription = selected.description
                    readerContentUri = selected.contentUri.orEmpty()
                    destination = AppDestination.Reader
                },
            )
            AppDestination.VolumeChooser -> VolumeChooserScreen(
                book = checkNotNull(book), onBack = back,
                onSelectVolume = { selected ->
                    readerFromResources = false
                    readerFromDevicePdfs = false
                    readerFromStore = false
                    readerContentUri = ""
                    volumeFile = selected.fileName
                    destination = AppDestination.Reader
                },
                onOpenStore = {
                    studyBookNumberFilter = null
                    storeReturnDestination = if (readerFromBookDetails) AppDestination.BookDetails else AppDestination.Library
                    storeSection = STORE_SECTION_LIBRARY
                    destination = AppDestination.Store
                },
            )
            AppDestination.Store -> StoreScreen(
                section = storeSection,
                onSectionChange = { storeSection = it },
                onLibrary = {
                    studyBookNumberFilter = null
                    storeReturnDestination = AppDestination.Library
                    destination = AppDestination.Library
                },
                onTimetable = {
                    studyBookNumberFilter = null
                    storeReturnDestination = AppDestination.Library
                    destination = AppDestination.Timetable
                },
                onDevicePdfs = {
                    studyBookNumberFilter = null
                    storeReturnDestination = AppDestination.Library
                    destination = AppDestination.DevicePdfs
                },
                onOpenBook = { selected ->
                    readerFromResources = false
                    readerFromBookDetails = false
                    readerFromDevicePdfs = false
                    readerFromStore = true
                    readerContentUri = ""
                    volumeFile = selected.fileName
                    readerTitle = selected.title
                    readerDescription = selected.description
                    destination = AppDestination.Reader
                },
                onOpenStudy = { selected ->
                    readerFromResources = true
                    readerFromBookDetails = false
                    readerFromDevicePdfs = false
                    readerFromStore = true
                    readerContentUri = ""
                    volumeFile = selected.fileName
                    readerTitle = selected.title
                    readerDescription = selected.description
                    destination = AppDestination.Reader
                },
            )
            AppDestination.Reader -> PdfReaderScreen(
                volume = checkNotNull(readerVolume),
                initialPage = LastReadStore.peek(context)
                    ?.takeIf { it.fileName == volumeFile }?.page ?: 0,
                onPageChanged = { page -> LastReadStore.updatePage(context, page) },
                onBack = back,
            )
        }
        // The small translucent explanation card rides above everything
        // except the welcome gate and the reader itself.
        if (tourStep != null &&
            screen != AppDestination.Welcome &&
            screen != AppDestination.Reader
        ) {
            TourStepCard(
                step = tourStep,
                index = tourIndex,
                total = tourSteps.size,
                onNext = {
                    if (tourIndex + 1 >= tourSteps.size) finishTour() else tourIndex++
                },
                onSkip = finishTour,
            )
        }
        }
        if (showAppExitConfirmation) {
            AlertDialog(
                onDismissRequest = { showAppExitConfirmation = false },
                title = { Text("الخروج من التطبيق؟") },
                text = { Text("سيُغلق التطبيق وستُمسح حالة استئناف القراءة والاختبار. في المرة القادمة سيبدأ من صفحة الترحيب.") },
                confirmButton = {
                    TextButton(
                        onClick = {
                            showAppExitConfirmation = false
                            appExitConfirmed = true
                            AppSessionStore.clear(context)
                            LastReadStore.clear(context)
                            QuizProgressStore.clearAll(context)
                            destination = AppDestination.Welcome
                            onExit()
                        },
                    ) { Text("خروج") }
                },
                dismissButton = {
                    TextButton(onClick = { showAppExitConfirmation = false }) { Text("إلغاء") }
                },
            )
        }
    }
}
