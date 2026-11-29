package com.shadowbooks.ui

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.ui.Modifier
import androidx.compose.runtime.Composable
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
import com.shadowbooks.data.StudyMaterialKind
import com.shadowbooks.store.PackImportRequest
import com.shadowbooks.store.StoreContent
import com.shadowbooks.store.StoreDownloader
import com.shadowbooks.store.TrashBin

private enum class AppDestination { Welcome, Library, Timetable, StudyResources, DevicePdfs, VolumeChooser, Reader, Store }

private fun Book.availableVolumes() = volumes.ifEmpty { listOf(BookVolume(title, fileName)) }

@Composable
fun ShadowBooksApp(onExit: () -> Unit) {
    // A fresh launch opens the welcome screen; the versioned key discards the old library-first saved route.
    // Preserve navigation in Android's restored task; timetable entries live in preferences.
    var destination by rememberSaveable(key = "app_destination_welcome_v1") { mutableStateOf(AppDestination.Welcome) }
    var bookNumber by rememberSaveable { mutableIntStateOf(0) }
    var volumeFile by rememberSaveable { mutableStateOf("") }
    var readerTitle by rememberSaveable { mutableStateOf("") }
    var readerDescription by rememberSaveable { mutableStateOf("") }
    var readerContentUri by rememberSaveable { mutableStateOf("") }
    var readerFromResources by rememberSaveable { mutableStateOf(false) }
    // Kept at the root (never leaves composition) so returning from the reader restores the same tab.
    var studyKind by rememberSaveable { mutableStateOf(StudyMaterialKind.Exam) }
    // Same treatment for the file-chooser popup: still open when back from the reader.
    var studyChooserCategory by rememberSaveable { mutableStateOf<Int?>(null) }
    var studyChoosingGoldenUnits by rememberSaveable { mutableStateOf(false) }
    var readerFromDevicePdfs by rememberSaveable { mutableStateOf(false) }
    var readerFromStore by rememberSaveable { mutableStateOf(false) }
    var storeSection by rememberSaveable { mutableIntStateOf(STORE_SECTION_LIBRARY) }
    val context = LocalContext.current
    val libraryScroll = rememberLazyListState()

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
                readerFromResources -> "resources"
                readerFromStore -> "store"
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

    // A library pack opened from outside goes to the store for import — after
    // the welcome screen, never instead of it.
    val pendingPackUri = PackImportRequest.pendingUri
    LaunchedEffect(pendingPackUri, destination) {
        if (pendingPackUri != null &&
            destination != AppDestination.Welcome &&
            destination != AppDestination.Store
        ) {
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
        destination == AppDestination.Reader && readerVolume == null -> AppDestination.Library
        destination == AppDestination.VolumeChooser && book == null -> AppDestination.Library
        else -> destination
    }
    val back: () -> Unit = {
        when (screen) {
            AppDestination.Reader -> destination = when {
                readerFromStore -> AppDestination.Store
                readerFromDevicePdfs -> AppDestination.DevicePdfs
                readerFromResources -> AppDestination.StudyResources
                book != null && book.volumes.size > 1 -> AppDestination.VolumeChooser
                else -> AppDestination.Library
            }
            AppDestination.StudyResources -> destination = AppDestination.Library
            AppDestination.DevicePdfs -> destination = AppDestination.Library
            AppDestination.VolumeChooser -> destination = AppDestination.Library
            AppDestination.Timetable -> destination = AppDestination.Library
            AppDestination.Store -> destination = AppDestination.Library
            AppDestination.Library -> destination = AppDestination.Welcome
            AppDestination.Welcome -> onExit()
        }
    }
    val continueReading: () -> Unit = {
        LastReadStore.load(context)?.let { last ->
            readerFromResources = last.origin == "resources"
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
            TourScreen.Study -> AppDestination.StudyResources
            TourScreen.Device -> AppDestination.DevicePdfs
            TourScreen.Timetable -> AppDestination.Timetable
        }
    }
    CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Rtl) {
        BackHandler(onBack = back)
        Box(Modifier.fillMaxSize()) {
        when (screen) {
            AppDestination.Welcome -> WelcomeScreen { destination = AppDestination.Library }
            AppDestination.Library -> LibraryScreen(
                state = libraryScroll,
                onSelectBook = { selected ->
                    bookNumber = selected.number
                    readerFromResources = false
                    readerFromDevicePdfs = false
                    readerFromStore = false
                    readerContentUri = ""
                    val volumes = selected.availableVolumes()
                    volumeFile = volumes.first().fileName
                    destination = when {
                        volumes.size > 1 -> AppDestination.VolumeChooser
                        StoreContent.isBookDownloaded(context, selected) -> AppDestination.Reader
                        else -> {
                            storeSection = STORE_SECTION_LIBRARY
                            AppDestination.Store
                        }
                    }
                },
                onOpenStudyResources = { destination = AppDestination.StudyResources },
                onOpenTimetable = { destination = AppDestination.Timetable },
                onOpenDevicePdfs = { destination = AppDestination.DevicePdfs },
                onOpenStore = {
                    storeSection = STORE_SECTION_LIBRARY
                    destination = AppDestination.Store
                },
                onSearchOpen = { volume, fromResources ->
                    readerFromResources = fromResources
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
            AppDestination.Timetable -> TimetableScreen(
                onLibrary = { destination = AppDestination.Library },
                onStudyResources = { destination = AppDestination.StudyResources },
                onDevicePdfs = { destination = AppDestination.DevicePdfs },
                onStore = { destination = AppDestination.Store },
            )
            AppDestination.StudyResources -> StudyResourcesScreen(
                kind = studyKind,
                onKindChange = { studyKind = it; studyChooserCategory = null; studyChoosingGoldenUnits = false },
                chooserCategoryNumber = studyChooserCategory,
                onChooserCategoryChange = { studyChooserCategory = it },
                choosingGoldenUnits = studyChoosingGoldenUnits,
                onChoosingGoldenUnitsChange = { studyChoosingGoldenUnits = it },
                onLibrary = { destination = AppDestination.Library },
                onTimetable = { destination = AppDestination.Timetable },
                onDevicePdfs = { destination = AppDestination.DevicePdfs },
                onOpenStore = {
                    storeSection = if (studyKind == StudyMaterialKind.Summary) {
                        STORE_SECTION_SUMMARY
                    } else {
                        STORE_SECTION_EXAM
                    }
                    destination = AppDestination.Store
                },
                onOpen = { selected ->
                    readerFromResources = true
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
                onLibrary = { destination = AppDestination.Library },
                onStudyResources = { destination = AppDestination.StudyResources },
                onTimetable = { destination = AppDestination.Timetable },
                onStore = { destination = AppDestination.Store },
                onOpen = { selected ->
                    readerFromResources = false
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
                    storeSection = STORE_SECTION_LIBRARY
                    destination = AppDestination.Store
                },
            )
            AppDestination.Store -> StoreScreen(
                section = storeSection,
                onSectionChange = { storeSection = it },
                onLibrary = { destination = AppDestination.Library },
                onStudyResources = { destination = AppDestination.StudyResources },
                onTimetable = { destination = AppDestination.Timetable },
                onDevicePdfs = { destination = AppDestination.DevicePdfs },
                onOpenBook = { selected ->
                    readerFromResources = false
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
        // The floating «متابعة القراءة» circle rides on the inner
        // bottom-bar screens — ملفات الهاتف included, where it resumes the
        // last book (device files too) at its saved page. Never over the
        // welcome screen, and not in the reader (the page already moves).
        if (screen == AppDestination.Library ||
            screen == AppDestination.StudyResources ||
            screen == AppDestination.Timetable ||
            screen == AppDestination.DevicePdfs ||
            screen == AppDestination.Store
        ) {
            ContinueReadingLayer(continueReading)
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
    }
}
