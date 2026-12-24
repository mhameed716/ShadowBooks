package com.shadowbooks.ui

import android.Manifest
import android.graphics.BitmapFactory
import android.os.Build
import android.util.Base64
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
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
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.ArrowForward
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.ExpandLess
import androidx.compose.material.icons.filled.ExpandMore
import androidx.compose.material.icons.filled.Replay
import androidx.compose.material.icons.filled.Timer
import androidx.compose.material.icons.filled.Visibility
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.shadowbooks.R
import com.shadowbooks.data.Book
import com.shadowbooks.data.ExamModel
import com.shadowbooks.data.ExamModelRepository
import com.shadowbooks.data.ExamQuestion
import com.shadowbooks.store.QuizSection
import com.shadowbooks.store.StoreContent
import com.shadowbooks.store.StoreDownloadState
import com.shadowbooks.store.StoreDownloader
import com.shadowbooks.store.StoreEntry
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext

private val QuizBackground = Color(0xFFF7F8FC)
private val QuizSurface = Color.White
private val QuizInk = Color(0xFF202335)
private val QuizMuted = Color(0xFF77798B)
private val QuizBlue = Color(0xFF1553D1)
private val QuizBlueLight = Color(0xFFEAF0FF)
private val QuizGreen = Color(0xFF178446)
private val QuizGreenLight = Color(0xFFEAF6E6)
private val QuizRed = Color(0xFFB51655)
private val QuizRedLight = Color(0xFFFFEEF2)
private val QuizLine = Color(0xFFE3E5EC)
private val QuizFont = FontFamily(
    Font(R.font.tajawal_regular),
    Font(R.font.tajawal_extrabold, FontWeight.ExtraBold),
)

private enum class QuizStage { Models, Intro, Questions, Results }

@Composable
fun AutomaticQuizScreen(
    book: Book,
    onBack: () -> Unit,
) {
    val context = LocalContext.current.applicationContext
    val installedVersion = StoreContent.installedVersion
    var models by remember(book.number) { mutableStateOf<List<ExamModel>?>(null) }
    var loadFailed by remember(book.number) { mutableStateOf(false) }
    var catalog by remember(book.number) { mutableStateOf(StoreContent.cachedCatalog(context)) }
    var quizSections by remember(book.number) {
        mutableStateOf(StoreContent.cachedQuizSections(context)[book.number].orEmpty())
    }
    val downloadedEntries = remember(installedVersion) {
        StoreContent.downloadedEntries(context)
    }
    val downloadablePacks = remember(catalog, downloadedEntries, installedVersion, book.number) {
        (catalog + downloadedEntries)
            .distinctBy(StoreEntry::dest)
            .filter { entry ->
                entry.isExamModel && entry.examSubjectNumber == book.number &&
                    (!StoreContent.isInstalled(context, entry) || StoreContent.hasUpdate(context, entry))
            }
            .sortedWith(
                compareByDescending<StoreEntry> { quizYearFromSource(it.dest)?.toIntOrNull() ?: Int.MIN_VALUE }
                    .thenBy(StoreEntry::packTitle),
            )
    }

    LaunchedEffect(book.number) {
        StoreContent.refreshCatalog(context).onSuccess {
            catalog = it
            quizSections = StoreContent.cachedQuizSections(context)[book.number].orEmpty()
        }
    }

    LaunchedEffect(book.number, installedVersion, context) {
        val loaded = withContext(Dispatchers.IO) {
            val found = mutableListOf<ExamModel>()
            var failed = false
            if (book.number == 1) {
                runCatching { ExamModelRepository.loadApprovedModels(context) }
                    .onSuccess { found.addAll(it) }
                    .onFailure { failed = true }
            }
            StoreContent.downloadedEntries(context)
                .filter { it.isExamModel && it.examSubjectNumber == book.number }
                .forEach { entry ->
                    val file = StoreContent.localFile(context, entry.dest)
                    runCatching {
                        ExamModelRepository.parseDownloadedModelPack(
                            file.readText(Charsets.UTF_8),
                            expectedSubjectNumber = book.number,
                        )
                    }.onSuccess { pack ->
                        val packYear = quizYearFromSource(entry.dest)
                        found += pack.models.map { model ->
                            model.copy(
                                id = "${entry.dest}:${model.id}",
                                academicYear = model.academicYear ?: packYear,
                                // Keep the pack under its catalog section after
                                // download (the pack file itself may not carry
                                // it); fall back to any section inside the pack.
                                sectionId = entry.section.takeIf(String::isNotBlank)
                                    ?: model.sectionId,
                                sectionLabel = entry.sectionLabel.takeIf(String::isNotBlank)
                                    ?: model.sectionLabel,
                            )
                        }
                    }.onFailure { failed = true }
                }
            found.distinctBy(ExamModel::id) to failed
        }
        models = loaded.first
        loadFailed = loaded.second
    }

    CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Rtl) {
        when {
            models == null -> QuizStatusScreen(
                title = "الاختبار الآلي",
                message = "جارٍ تحميل النماذج المعتمدة…",
                loading = true,
                onBack = onBack,
            )
            models.isNullOrEmpty() && downloadablePacks.isEmpty() -> QuizStatusScreen(
                title = "الاختبار الآلي",
                message = if (loadFailed) {
                    "تعذّر تحميل النماذج الآن. تحقّق من اتصالك وحاول مجددًا لاحقًا."
                } else {
                    "لا توجد نماذج اختبار آلي متاحة لهذه المادة حتى الآن."
                },
                loading = false,
                onBack = onBack,
            )
            else -> ExamQuizContent(
                book = book,
                models = checkNotNull(models),
                downloadablePacks = downloadablePacks,
                sections = quizSections,
                onBack = onBack,
            )
        }
    }
}

@Composable
private fun QuizStatusScreen(
    title: String,
    message: String,
    loading: Boolean,
    onBack: () -> Unit,
) {
    Column(Modifier.fillMaxSize().background(QuizBackground)) {
        QuizTopBar(title = title, onBack = onBack)
        Column(
            modifier = Modifier.fillMaxSize().padding(28.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.Center,
        ) {
            if (loading) {
                CircularProgressIndicator(color = QuizBlue)
                Spacer(Modifier.height(18.dp))
            }
            Text(
                text = message,
                color = QuizInk,
                fontFamily = QuizFont,
                fontWeight = FontWeight.Bold,
                fontSize = 17.sp,
                textAlign = TextAlign.Center,
                lineHeight = 27.sp,
            )
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun ExamQuizContent(
    book: Book,
    models: List<ExamModel>,
    downloadablePacks: List<StoreEntry>,
    sections: List<QuizSection>,
    onBack: () -> Unit,
) {
    var stage by rememberSaveable(book.number) { mutableStateOf(QuizStage.Models) }
    var selectedModelIndex by rememberSaveable(book.number) { mutableIntStateOf(0) }

    if (models.isEmpty()) {
        Column(Modifier.fillMaxSize().background(QuizBackground)) {
            QuizTopBar(title = "نماذج ${book.title}", onBack = onBack)
            ModelPicker(
                bookTitle = book.title,
                models = models,
                downloadablePacks = downloadablePacks,
                sections = sections,
                selectedModelIndex = -1,
                onModelSelect = {},
                onStart = null,
                modifier = Modifier.weight(1f),
            )
        }
        return
    }

    val selectedModel = models.getOrElse(selectedModelIndex) { models.first() }
    var questionIndex by rememberSaveable(selectedModel.id) { mutableIntStateOf(0) }
    var secondsRemaining by rememberSaveable(selectedModel.id) {
        mutableIntStateOf(selectedModel.durationSeconds ?: 0)
    }
    var elapsedSeconds by rememberSaveable(selectedModel.id) { mutableIntStateOf(0) }
    var attemptCount by rememberSaveable(selectedModel.id) { mutableIntStateOf(0) }
    var questionScopeCsv by rememberSaveable(selectedModel.id) { mutableStateOf("") }
    var instantFeedback by rememberSaveable(selectedModel.id) { mutableStateOf(true) }
    var showExitConfirmation by rememberSaveable(selectedModel.id) { mutableStateOf(false) }
    val answers = remember(selectedModel.id) {
        mutableStateListOf<Int?>().apply {
            repeat(selectedModel.questions.size) { add(null) }
        }
    }
    val writtenResponses = remember(selectedModel.id) {
        mutableStateListOf<String>().apply {
            repeat(selectedModel.questions.size) { add("") }
        }
    }
    val questions = selectedModel.questions
    val activeQuestionIndices = remember(selectedModel.id, questionScopeCsv) {
        if (questionScopeCsv.isBlank()) {
            questions.indices.toList()
        } else {
            questionScopeCsv.split(',')
                .mapNotNull(String::toIntOrNull)
                .filter { it in questions.indices }
                .ifEmpty { questions.indices.toList() }
        }
    }

    fun resetAttempt(onlyIndices: List<Int>? = null) {
        if (onlyIndices == null) {
            answers.indices.forEach { answers[it] = null }
            writtenResponses.indices.forEach { writtenResponses[it] = "" }
            questionScopeCsv = ""
        } else {
            questionScopeCsv = onlyIndices.joinToString(",")
            onlyIndices.forEach { index ->
                if (index in answers.indices) answers[index] = null
            }
        }
        questionIndex = 0
        secondsRemaining = selectedModel.durationSeconds ?: 0
        elapsedSeconds = 0
        attemptCount += 1
        stage = QuizStage.Questions
    }

    fun goBack() {
        when (stage) {
            QuizStage.Models -> onBack()
            QuizStage.Intro, QuizStage.Results -> stage = QuizStage.Models
            QuizStage.Questions -> showExitConfirmation = true
        }
    }

    BackHandler(onBack = ::goBack)

    LaunchedEffect(stage, selectedModel.id) {
        if (stage != QuizStage.Questions) return@LaunchedEffect
        while (true) {
            delay(1_000)
            elapsedSeconds += 1
            if (selectedModel.durationSeconds != null) {
                secondsRemaining = (secondsRemaining - 1).coerceAtLeast(0)
                if (secondsRemaining == 0) {
                    stage = QuizStage.Results
                    break
                }
            }
        }
    }

    val autoScoredQuestionCount = questions.count { it.correctOptionIndex != null }
    val correctCount = questions.indices.count { index ->
        val correctIndex = questions[index].correctOptionIndex
        correctIndex != null && answers.getOrNull(index) == correctIndex
    }
    val wrongCount = questions.indices.count { index ->
        val correctIndex = questions[index].correctOptionIndex
        val answer = answers.getOrNull(index)
        correctIndex != null && answer != null && answer != correctIndex
    }
    val unansweredCount = autoScoredQuestionCount - correctCount - wrongCount
    val wrongIndices = questions.indices.filter { index ->
        val correctIndex = questions[index].correctOptionIndex
        correctIndex != null && answers.getOrNull(index) != correctIndex
    }

    Column(modifier = Modifier.fillMaxSize().background(QuizBackground)) {
        when (stage) {
            QuizStage.Models -> {
                QuizTopBar(title = "الاختبار الآلي · ${book.title}", onBack = ::goBack)
                ModelPicker(
                    bookTitle = book.title,
                    models = models,
                    downloadablePacks = downloadablePacks,
                    sections = sections,
                    selectedModelIndex = selectedModelIndex,
                    onModelSelect = { selectedModelIndex = it },
                    onStart = { stage = QuizStage.Intro },
                    modifier = Modifier.weight(1f),
                )
            }
            QuizStage.Intro -> {
                QuizTopBar(title = selectedModel.title, onBack = ::goBack)
                QuizIntroPage(
                    bookTitle = book.title,
                    model = selectedModel,
                    feedbackEnabled = instantFeedback,
                    onFeedbackEnabledChange = { instantFeedback = it },
                    onStart = { resetAttempt() },
                    modifier = Modifier.weight(1f),
                )
            }
            QuizStage.Questions -> {
                val activePosition = questionIndex.coerceIn(0, activeQuestionIndices.lastIndex)
                val originalQuestionIndex = activeQuestionIndices[activePosition]
                val currentQuestion = questions[originalQuestionIndex]
                val unansweredInAttempt = activeQuestionIndices.count { index ->
                    val candidate = questions[index]
                    if (candidate.correctOptionIndex != null) {
                        answers.getOrNull(index) == null
                    } else {
                        writtenResponses.getOrNull(index).orEmpty().isBlank()
                    }
                }
                QuestionPage(
                    model = selectedModel,
                    question = currentQuestion,
                    questions = questions,
                    activeQuestionIndices = activeQuestionIndices,
                    questionIndex = activePosition,
                    answerValues = answers,
                    writtenResponses = writtenResponses,
                    elapsedSeconds = elapsedSeconds,
                    secondsRemaining = selectedModel.durationSeconds?.let { secondsRemaining },
                    feedbackEnabled = instantFeedback,
                    unansweredCount = unansweredInAttempt,
                    onBack = ::goBack,
                    onNavigate = { questionIndex = it },
                    onSelectAnswer = { questionPosition, answer ->
                        val sourceIndex = activeQuestionIndices[questionPosition]
                        if (!instantFeedback || answers[sourceIndex] == null) {
                            answers[sourceIndex] = answer
                        }
                    },
                    onWrittenResponseChange = { questionPosition, response ->
                        val sourceIndex = activeQuestionIndices[questionPosition]
                        writtenResponses[sourceIndex] = response
                    },
                    onFinish = { stage = QuizStage.Results },
                )
            }
            QuizStage.Results -> {
                QuizTopBar(title = selectedModel.title, onBack = ::goBack)
                ResultsPage(
                    model = selectedModel,
                    bookTitle = book.title,
                    questions = questions,
                    answers = answers,
                    writtenResponses = writtenResponses,
                    correctCount = correctCount,
                    wrongCount = wrongCount,
                    unansweredCount = unansweredCount,
                    elapsedSeconds = elapsedSeconds,
                    attemptCount = attemptCount,
                    showMistakeRetry = wrongIndices.isNotEmpty(),
                    onRetry = { resetAttempt() },
                    onRetryWrong = { resetAttempt(wrongIndices) },
                    onContinue = onBack,
                    modifier = Modifier.weight(1f),
                )
            }
        }
    }

    if (showExitConfirmation && stage == QuizStage.Questions) {
        ModalBottomSheet(
            onDismissRequest = { showExitConfirmation = false },
            containerColor = QuizSurface,
            shape = RoundedCornerShape(topStart = 28.dp, topEnd = 28.dp),
        ) {
            Column(
                modifier = Modifier.fillMaxWidth().padding(horizontal = 24.dp).padding(bottom = 20.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                Text(
                    "لم تنتهِ من أسئلة الاختبار بعد. هل أنت متأكد من رغبتك في الخروج؟",
                    color = QuizInk,
                    fontFamily = QuizFont,
                    fontWeight = FontWeight.Bold,
                    fontSize = 18.sp,
                    textAlign = TextAlign.Center,
                    lineHeight = 28.sp,
                    modifier = Modifier.padding(vertical = 15.dp),
                )
                HorizontalDivider(color = QuizLine)
                TextButton(
                    onClick = {
                        showExitConfirmation = false
                        onBack()
                    },
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Text("الخروج الآن", color = QuizRed, fontFamily = QuizFont, fontWeight = FontWeight.Bold, fontSize = 17.sp)
                }
                TextButton(
                    onClick = { showExitConfirmation = false },
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Text("البقاء في الاختبار", color = QuizBlue, fontFamily = QuizFont, fontWeight = FontWeight.Bold, fontSize = 17.sp)
                }
            }
        }
    }
}

@Composable
private fun QuizTopBar(
    title: String,
    onBack: () -> Unit,
) {
    Row(
        modifier = Modifier.fillMaxWidth()
            .background(QuizSurface)
            .padding(horizontal = 10.dp, vertical = 5.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        IconButton(onClick = onBack) {
            Icon(
                imageVector = Icons.AutoMirrored.Filled.ArrowBack,
                contentDescription = "رجوع",
                tint = QuizInk,
            )
        }
        Text(
            text = title,
            modifier = Modifier.weight(1f).padding(horizontal = 8.dp),
            color = QuizInk,
            fontFamily = QuizFont,
            fontWeight = FontWeight.Bold,
            fontSize = 18.sp,
            textAlign = TextAlign.Center,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
        Spacer(Modifier.width(40.dp))
    }
}

@Composable
private fun ModelPicker(
    bookTitle: String,
    models: List<ExamModel>,
    downloadablePacks: List<StoreEntry>,
    sections: List<QuizSection> = emptyList(),
    selectedModelIndex: Int,
    onModelSelect: (Int) -> Unit,
    onStart: (() -> Unit)?,
    modifier: Modifier = Modifier,
) {
    var selectedYear by rememberSaveable(bookTitle) { mutableStateOf("") }
    // Blank (or the catalog's "all" chip) means every section: «الكل».
    var selectedSection by rememberSaveable(bookTitle) { mutableStateOf("") }
    val availableSections = remember(models, downloadablePacks, sections) {
        if (sections.isNotEmpty()) {
            sections
        } else {
            // No published chip list for this subject: derive chips from the
            // sections the installed/downloadable packs actually carry.
            val derived = (
                models.mapNotNull { model ->
                    model.sectionId?.takeIf(String::isNotBlank)?.let { id ->
                        id to (model.sectionLabel?.takeIf(String::isNotBlank) ?: id)
                    }
                } + downloadablePacks.mapNotNull { entry ->
                    entry.section.takeIf(String::isNotBlank)?.let { id ->
                        id to entry.sectionLabel.takeIf(String::isNotBlank).orEmpty().ifBlank { id }
                    }
                }
                ).distinctBy { it.first }
            if (derived.isEmpty()) {
                emptyList()
            } else {
                listOf(QuizSection(id = "all", label = "الكل")) +
                    derived.map { (id, label) -> QuizSection(id = id, label = label) }
            }
        }
    }
    val availableYears = remember(models, downloadablePacks) {
        (models.mapNotNull(::modelAcademicYear) + downloadablePacks.mapNotNull { quizYearFromSource(it.dest) })
            .distinct()
            .sortedByDescending { it.toIntOrNull() ?: 0 }
    }
    fun matchesSection(sectionId: String?): Boolean =
        selectedSection.isBlank() || selectedSection == "all" || sectionId == selectedSection
    val visibleModels = models.withIndex().filter { (_, model) ->
        (selectedYear.isBlank() || modelAcademicYear(model) == selectedYear) &&
            matchesSection(model.sectionId)
    }
    val visiblePacks = downloadablePacks.filter { entry ->
        (selectedYear.isBlank() || quizYearFromSource(entry.dest) == selectedYear) &&
            matchesSection(entry.section.takeIf(String::isNotBlank))
    }
    val selectedSectionLabel = availableSections
        .firstOrNull { it.id == selectedSection }?.label
    fun selectFirstMatching(year: String, section: String) {
        val first = models.indexOfFirst { model ->
            (year.isBlank() || modelAcademicYear(model) == year) &&
                (section.isBlank() || section == "all" || model.sectionId == section)
        }
        if (first >= 0) onModelSelect(first)
    }
    val canStartSelectedModel = visibleModels.any { it.index == selectedModelIndex }

    Column(modifier = modifier.fillMaxSize().background(QuizBackground)) {
        Column(
            modifier = Modifier.weight(1f).verticalScroll(rememberScrollState())
                .padding(horizontal = 18.dp, vertical = 14.dp),
            verticalArrangement = Arrangement.spacedBy(13.dp),
        ) {
            Text(
                text = "نماذج $bookTitle",
                color = QuizInk,
                fontFamily = QuizFont,
                fontWeight = FontWeight.ExtraBold,
                fontSize = 24.sp,
            )
            Text(
                "اختر قسم الاختبار وسنته والنموذج، أو نزّل نموذجًا معتمدًا مباشرةً من هنا.",
                color = QuizMuted,
                fontFamily = QuizFont,
                fontSize = 14.sp,
                lineHeight = 21.sp,
            )

            if (availableSections.size > 1) {
                Row(
                    modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    availableSections.forEach { section ->
                        val isAll = section.id == "all"
                        QuizFilterChip(
                            label = section.label,
                            selected = if (isAll) {
                                selectedSection.isBlank() || selectedSection == "all"
                            } else {
                                selectedSection == section.id
                            },
                            onClick = {
                                selectedSection = if (isAll) "" else section.id
                                selectFirstMatching(selectedYear, selectedSection)
                            },
                        )
                    }
                }
            }

            if (availableYears.isNotEmpty()) {
                Row(
                    modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    QuizFilterChip(
                        label = "كل الأعوام",
                        selected = selectedYear.isBlank(),
                        onClick = { selectedYear = "" },
                    )
                    availableYears.forEach { year ->
                        QuizFilterChip(
                            label = year,
                            selected = selectedYear == year,
                            onClick = {
                                selectedYear = year
                                selectFirstMatching(year, selectedSection)
                            },
                        )
                    }
                }
            }

            if (models.isEmpty()) {
                Card(
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(18.dp),
                    colors = CardDefaults.cardColors(containerColor = QuizSurface),
                ) {
                    Text(
                        "لا توجد نماذج مثبتة بعد. نزّل نموذجًا أدناه ليظهر في هذه القائمة ويمكنك بدء الاختبار دون الرجوع إلى المتجر.",
                        modifier = Modifier.padding(16.dp),
                        color = QuizMuted,
                        fontFamily = QuizFont,
                        fontSize = 14.sp,
                        lineHeight = 22.sp,
                    )
                }
            } else if (visibleModels.isEmpty()) {
                Text(
                    when {
                        selectedSectionLabel != null && selectedSection.isNotBlank() &&
                            selectedSection != "all" ->
                            "لا توجد نماذج متاحة في قسم «$selectedSectionLabel» حاليًا."
                        selectedYear.isNotBlank() -> "لا توجد نماذج متاحة لهذا العام حاليًا."
                        else -> "لا توجد نماذج متاحة حاليًا."
                    },
                    color = QuizMuted,
                    fontFamily = QuizFont,
                    fontSize = 14.sp,
                )
            } else {
                Text(
                    if (selectedYear.isBlank()) "النماذج المتاحة" else "نماذج عام $selectedYear",
                    color = QuizInk,
                    fontFamily = QuizFont,
                    fontWeight = FontWeight.Bold,
                    fontSize = 17.sp,
                )
                visibleModels.forEach { (index, model) ->
                    ModelCard(
                        model = model,
                        selected = index == selectedModelIndex,
                        onClick = { onModelSelect(index) },
                    )
                }
            }

            if (visiblePacks.isNotEmpty()) {
                Text(
                    "نماذج أخرى قابلة للتنزيل",
                    color = QuizInk,
                    fontFamily = QuizFont,
                    fontWeight = FontWeight.Bold,
                    fontSize = 17.sp,
                    modifier = Modifier.padding(top = 5.dp),
                )
                visiblePacks.forEach { entry ->
                    QuizPackDownloadCard(entry)
                }
            }
            if (downloadablePacks.isNotEmpty() && visiblePacks.isEmpty() &&
                (selectedYear.isNotBlank() ||
                    (selectedSection.isNotBlank() && selectedSection != "all"))
            ) {
                Text(
                    if (selectedYear.isNotBlank()) {
                        "لا توجد حزم تنزيل مسجلة لعام $selectedYear."
                    } else {
                        "لا توجد حزم تنزيل مسجلة في هذا القسم."
                    },
                    color = QuizMuted,
                    fontFamily = QuizFont,
                    fontSize = 13.sp,
                )
            }
        }

        if (onStart != null) {
            Surface(color = QuizSurface, shadowElevation = 5.dp) {
                Button(
                    onClick = onStart,
                    enabled = canStartSelectedModel,
                    modifier = Modifier.fillMaxWidth().padding(horizontal = 18.dp, vertical = 12.dp).height(54.dp),
                    shape = RoundedCornerShape(16.dp),
                    colors = ButtonDefaults.buttonColors(containerColor = QuizBlue),
                    contentPadding = PaddingValues(horizontal = 18.dp),
                ) {
                    Text("متابعة إلى التعليمات", fontFamily = QuizFont, fontWeight = FontWeight.Bold, fontSize = 17.sp)
                }
            }
        }
    }
}

@Composable
private fun QuizFilterChip(
    label: String,
    selected: Boolean,
    onClick: () -> Unit,
) {
    Text(
        text = label,
        modifier = Modifier.clip(RoundedCornerShape(12.dp))
            .background(if (selected) QuizBlueLight else QuizSurface)
            .border(1.dp, if (selected) QuizBlue else QuizLine, RoundedCornerShape(12.dp))
            .clickable(role = Role.Button, onClick = onClick)
            .padding(horizontal = 15.dp, vertical = 9.dp),
        color = if (selected) QuizBlue else QuizMuted,
        fontFamily = QuizFont,
        fontWeight = if (selected) FontWeight.Bold else FontWeight.Normal,
        fontSize = 14.sp,
    )
}

@Composable
private fun ModelCard(
    model: ExamModel,
    selected: Boolean,
    onClick: () -> Unit,
) {
    val shape = RoundedCornerShape(18.dp)
    val autoCount = model.questions.count { it.correctOptionIndex != null }
    val totalPoints = model.questions.sumOf { question ->
        question.points ?: if (question.correctOptionIndex != null) 1 else 0
    }
    Card(
        modifier = Modifier.fillMaxWidth()
            .clickable(role = Role.Button, onClick = onClick)
            .border(1.5.dp, if (selected) QuizBlue else QuizLine, shape),
        shape = shape,
        colors = CardDefaults.cardColors(containerColor = if (selected) QuizBlueLight else QuizSurface),
    ) {
        Column(
            modifier = Modifier.fillMaxWidth().padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(11.dp),
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text(
                        model.title,
                        color = QuizInk,
                        fontFamily = QuizFont,
                        fontWeight = FontWeight.Bold,
                        fontSize = 18.sp,
                    )
                    modelAcademicYear(model)?.let { year ->
                        Text("عام $year", color = QuizMuted, fontFamily = QuizFont, fontSize = 13.sp)
                    }
                    model.sectionLabel?.takeIf(String::isNotBlank)?.let { sectionLabel ->
                        Text(sectionLabel, color = QuizMuted, fontFamily = QuizFont, fontSize = 13.sp)
                    }
                }
                if (selected) {
                    Icon(Icons.Filled.CheckCircle, contentDescription = "النموذج المحدد", tint = QuizBlue)
                }
            }
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                QuizInfoChip("${model.questions.size} سؤال")
                QuizInfoChip("$totalPoints نقطة")
                if (autoCount != model.questions.size) QuizInfoChip("$autoCount آليًا")
            }
            model.durationSeconds?.let { QuizInfoChip("المدة ${formatQuizTime(it)}") }
        }
    }
}

@Composable
private fun QuizPackDownloadCard(entry: StoreEntry) {
    val context = LocalContext.current
    val notificationPermission = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission(),
    ) { }
    val state = StoreDownloader.states[entry.dest]
    val installed = StoreContent.isInstalled(context, entry)
    val hasUpdate = StoreContent.hasUpdate(context, entry)
    val running = state as? StoreDownloadState.Running
    val paused = state as? StoreDownloadState.Paused
    val progressDone = when {
        running != null -> running.done
        paused != null -> paused.done
        else -> 0L
    }
    val progressTotal = when {
        running != null -> running.total
        paused != null -> paused.total
        else -> entry.size
    }
    val packTitle = entry.packTitle.ifBlank {
        entry.fileName.removeSuffix(".json").replace('-', ' ').replace('_', ' ')
    }
    val year = quizYearFromSource(entry.dest)

    Card(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(18.dp),
        colors = CardDefaults.cardColors(containerColor = QuizSurface),
    ) {
        Column(
            modifier = Modifier.fillMaxWidth().padding(15.dp),
            verticalArrangement = Arrangement.spacedBy(9.dp),
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text(packTitle, color = QuizInk, fontFamily = QuizFont, fontWeight = FontWeight.Bold, fontSize = 16.sp)
                    Text(
                        buildString {
                            if (entry.sectionLabel.isNotBlank()) append("${entry.sectionLabel} · ")
                            if (year != null) append("عام $year · ")
                            append("${entry.modelTitles.size} نموذج")
                        },
                        color = QuizMuted,
                        fontFamily = QuizFont,
                        fontSize = 13.sp,
                    )
                }
                TextButton(
                    onClick = {
                        if (running != null) {
                            StoreDownloader.pause(entry.dest)
                        } else {
                            if (Build.VERSION.SDK_INT >= 33) {
                                notificationPermission.launch(Manifest.permission.POST_NOTIFICATIONS)
                            }
                            StoreDownloader.enqueue(context, entry)
                        }
                    },
                ) {
                    Text(
                        when {
                            running != null -> "إيقاف"
                            paused != null -> "استئناف"
                            installed && hasUpdate -> "تحديث"
                            state is StoreDownloadState.Failed -> "إعادة المحاولة"
                            else -> "تنزيل"
                        },
                        color = QuizBlue,
                        fontFamily = QuizFont,
                        fontWeight = FontWeight.Bold,
                    )
                }
            }
            if (entry.modelTitles.isNotEmpty()) {
                Text(
                    entry.modelTitles.joinToString("، "),
                    color = QuizMuted,
                    fontFamily = QuizFont,
                    fontSize = 12.sp,
                    lineHeight = 19.sp,
                )
            }
            if (running != null || paused != null) {
                LinearProgressIndicator(
                    progress = {
                        if (progressTotal > 0L) (progressDone.toFloat() / progressTotal).coerceIn(0f, 1f) else 0f
                    },
                    modifier = Modifier.fillMaxWidth(),
                    color = QuizBlue,
                )
                Text(
                    "${formatQuizSize(progressDone)} من ${formatQuizSize(progressTotal)}",
                    color = QuizMuted,
                    fontFamily = QuizFont,
                    fontSize = 11.sp,
                )
            } else if (state is StoreDownloadState.Failed) {
                Text(state.message, color = QuizRed, fontFamily = QuizFont, fontSize = 12.sp, lineHeight = 18.sp)
            } else {
                Text(
                    if (installed && hasUpdate) "يتوفر تحديث للنماذج" else "الحجم ${formatQuizSize(entry.size)}",
                    color = QuizMuted,
                    fontFamily = QuizFont,
                    fontSize = 11.sp,
                )
            }
        }
    }
}

@Composable
private fun QuizInfoChip(text: String) {
    Text(
        text = text,
        color = QuizBlue,
        fontFamily = QuizFont,
        fontWeight = FontWeight.Bold,
        fontSize = 12.sp,
        modifier = Modifier.clip(RoundedCornerShape(50))
            .background(QuizBlueLight)
            .padding(horizontal = 10.dp, vertical = 7.dp),
    )
}

@Composable
private fun QuizIntroPage(
    bookTitle: String,
    model: ExamModel,
    feedbackEnabled: Boolean,
    onFeedbackEnabledChange: (Boolean) -> Unit,
    onStart: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val writtenQuestions = model.questions.filter { it.correctOptionIndex == null }
    val autoCount = model.questions.size - writtenQuestions.size
    val modelPoints = model.questions.sumOf { question ->
        question.points ?: if (question.correctOptionIndex != null) 1 else 0
    }
    val writtenPoints = writtenQuestions.sumOf { it.points ?: 0 }

    Column(modifier = modifier.fillMaxSize().background(QuizBackground)) {
        Column(
            modifier = Modifier.weight(1f).verticalScroll(rememberScrollState())
                .padding(horizontal = 20.dp, vertical = 14.dp),
            verticalArrangement = Arrangement.spacedBy(15.dp),
        ) {
            Card(
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(22.dp),
                colors = CardDefaults.cardColors(containerColor = QuizBlueLight),
            ) {
                Column(
                    modifier = Modifier.fillMaxWidth().padding(18.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(7.dp),
                ) {
                    Text("استعد للاختبار", color = QuizBlue, fontFamily = QuizFont, fontWeight = FontWeight.ExtraBold, fontSize = 21.sp)
                    Text(
                        "$bookTitle · ${model.title}",
                        color = QuizInk,
                        fontFamily = QuizFont,
                        fontWeight = FontWeight.Bold,
                        fontSize = 15.sp,
                        textAlign = TextAlign.Center,
                    )
                }
            }

            Column(verticalArrangement = Arrangement.spacedBy(9.dp)) {
                Row(horizontalArrangement = Arrangement.spacedBy(9.dp)) {
                    QuizSummaryTile("عدد الأسئلة", "${model.questions.size}", Modifier.weight(1f))
                    QuizSummaryTile("درجة النموذج", "$modelPoints نقطة", Modifier.weight(1f))
                }
                Row(horizontalArrangement = Arrangement.spacedBy(9.dp)) {
                    QuizSummaryTile("عام الاختبار", modelAcademicYear(model) ?: "غير محدد", Modifier.weight(1f))
                    QuizSummaryTile("تصحيح آلي", "$autoCount سؤالًا", Modifier.weight(1f))
                }
            }
            if (writtenQuestions.isNotEmpty()) {
                Text(
                    "تتضمن الدرجة $writtenPoints نقاطًا لسؤال كتابي لا يملك إجابة نموذجية ولا يدخل في التصحيح الآلي.",
                    color = QuizMuted,
                    fontFamily = QuizFont,
                    fontSize = 13.sp,
                    lineHeight = 20.sp,
                )
            }

            Card(
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(18.dp),
                colors = CardDefaults.cardColors(containerColor = QuizSurface),
            ) {
                Column(
                    modifier = Modifier.fillMaxWidth().padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(13.dp),
                ) {
                    Text("ملاحظات قبل البدء", color = QuizInk, fontFamily = QuizFont, fontWeight = FontWeight.Bold, fontSize = 17.sp)
                    QuizNotice("سيُسجّل الوقت المستغرق ويظهر في صفحة النتيجة.")
                    QuizNotice("يمكنك التنقل بين الأسئلة والعودة إليها قبل تسليم الاختبار.")
                    if (model.durationSeconds != null) {
                        QuizNotice("المدة المحددة ${formatQuizTime(model.durationSeconds)}؛ ينتهي الاختبار عند وصول المؤقت إلى الصفر.")
                    } else {
                        QuizNotice("لا توجد مدة محددة لهذا النموذج؛ يمكنك التسليم متى شئت.")
                    }
                    if (writtenQuestions.isNotEmpty()) {
                        QuizNotice("الإجابة الكتابية تُحفظ للمراجعة الذاتية فقط ولا يصححها التطبيق.")
                    }
                    Row(
                        modifier = Modifier.fillMaxWidth().padding(top = 2.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween,
                    ) {
                        Text(
                            "عرض نتيجة كل سؤال فور الإجابة",
                            modifier = Modifier.weight(1f).padding(end = 12.dp),
                            color = QuizInk,
                            fontFamily = QuizFont,
                            fontWeight = FontWeight.Bold,
                            fontSize = 14.sp,
                            lineHeight = 20.sp,
                        )
                        Switch(checked = feedbackEnabled, onCheckedChange = onFeedbackEnabledChange)
                    }
                }
            }
        }
        Surface(color = QuizSurface, shadowElevation = 5.dp) {
            Button(
                onClick = onStart,
                modifier = Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 12.dp).height(56.dp),
                shape = RoundedCornerShape(16.dp),
                colors = ButtonDefaults.buttonColors(containerColor = QuizBlue),
            ) {
                Text("ابدأ الاختبار", fontFamily = QuizFont, fontWeight = FontWeight.Bold, fontSize = 18.sp)
            }
        }
    }
}

@Composable
private fun QuizSummaryTile(
    label: String,
    value: String,
    modifier: Modifier = Modifier,
) {
    Card(
        modifier = modifier,
        shape = RoundedCornerShape(16.dp),
        colors = CardDefaults.cardColors(containerColor = QuizSurface),
    ) {
        Column(
            modifier = Modifier.fillMaxWidth().padding(vertical = 15.dp, horizontal = 10.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            Text(label, color = QuizMuted, fontFamily = QuizFont, fontSize = 12.sp, textAlign = TextAlign.Center)
            Text(value, color = QuizInk, fontFamily = QuizFont, fontWeight = FontWeight.Bold, fontSize = 17.sp, textAlign = TextAlign.Center)
        }
    }
}

@Composable
private fun QuizNotice(text: String) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.Top,
        horizontalArrangement = Arrangement.spacedBy(9.dp),
    ) {
        Box(
            modifier = Modifier.padding(top = 7.dp).size(7.dp).background(QuizBlue, CircleShape),
        )
        Text(text, color = QuizMuted, fontFamily = QuizFont, fontSize = 13.sp, lineHeight = 20.sp)
    }
}

@Composable
private fun QuestionPage(
    model: ExamModel,
    question: ExamQuestion,
    questions: List<ExamQuestion>,
    activeQuestionIndices: List<Int>,
    questionIndex: Int,
    answerValues: List<Int?>,
    writtenResponses: List<String>,
    elapsedSeconds: Int,
    secondsRemaining: Int?,
    feedbackEnabled: Boolean,
    unansweredCount: Int,
    onBack: () -> Unit,
    onNavigate: (Int) -> Unit,
    onSelectAnswer: (Int, Int) -> Unit,
    onWrittenResponseChange: (Int, String) -> Unit,
    onFinish: () -> Unit,
) {
    var showExplanation by rememberSaveable(model.id, question.id) { mutableStateOf(false) }
    var showSubmitConfirmation by rememberSaveable(model.id, question.id) { mutableStateOf(false) }
    val listState = rememberLazyListState()
    val selectedAnswer = answerValues.getOrNull(activeQuestionIndices[questionIndex])
    val answered = selectedAnswer != null
    val showFeedback = feedbackEnabled && answered && question.correctOptionIndex != null

    LaunchedEffect(questionIndex, activeQuestionIndices.size) {
        listState.animateScrollToItem(questionIndex.coerceIn(0, activeQuestionIndices.lastIndex))
    }

    Column(Modifier.fillMaxSize()) {
        Row(
            modifier = Modifier.fillMaxWidth().background(QuizSurface).padding(horizontal = 10.dp, vertical = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            IconButton(onClick = onBack) {
                Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "رجوع", tint = QuizInk)
            }
            Text(
                model.title,
                modifier = Modifier.weight(1f).padding(horizontal = 5.dp),
                color = QuizInk,
                fontFamily = QuizFont,
                fontWeight = FontWeight.Bold,
                fontSize = 16.sp,
                textAlign = TextAlign.End,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            TimeChip(seconds = secondsRemaining ?: elapsedSeconds, countdown = secondsRemaining != null)
        }

        LazyRow(
            state = listState,
            modifier = Modifier.fillMaxWidth().background(QuizSurface).padding(vertical = 7.dp),
            contentPadding = PaddingValues(horizontal = 16.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            itemsIndexed(activeQuestionIndices, key = { _, originalIndex -> originalIndex }) { position, originalIndex ->
                val navQuestion = questions[originalIndex]
                val selected = position == questionIndex
                val answer = answerValues.getOrNull(originalIndex)
                val responseWritten = writtenResponses.getOrNull(originalIndex).orEmpty().isNotBlank()
                val answeredNav = answer != null || (navQuestion.correctOptionIndex == null && responseWritten)
                val isCorrect = feedbackEnabled && navQuestion.correctOptionIndex != null && answer == navQuestion.correctOptionIndex
                val isWrong = feedbackEnabled && navQuestion.correctOptionIndex != null && answer != null && answer != navQuestion.correctOptionIndex
                val color = when {
                    isCorrect -> QuizGreen
                    isWrong -> QuizRed
                    answeredNav && !feedbackEnabled -> QuizBlue
                    answeredNav -> QuizBlueLight
                    else -> Color(0xFFF0F1F6)
                }
                val textColor = if (isCorrect || isWrong || (answeredNav && !feedbackEnabled)) Color.White else QuizInk
                Box(
                    modifier = Modifier.size(42.dp)
                        .clip(CircleShape)
                        .background(if (answeredNav) color else Color(0xFFF0F1F6))
                        .border(if (selected) 2.dp else 1.dp, if (selected) QuizBlue else Color.Transparent, CircleShape)
                        .clickable(role = Role.Button, onClick = { onNavigate(position) }),
                    contentAlignment = Alignment.Center,
                ) {
                    Text(
                        navQuestion.number.toString(),
                        color = if (answeredNav) textColor else QuizInk,
                        fontFamily = QuizFont,
                        fontWeight = if (selected) FontWeight.Bold else FontWeight.Normal,
                        fontSize = 14.sp,
                    )
                }
            }
        }
        LinearProgressIndicator(
            progress = { (questionIndex + 1).toFloat() / activeQuestionIndices.size.coerceAtLeast(1) },
            modifier = Modifier.fillMaxWidth().height(3.dp),
            color = QuizBlue,
            trackColor = Color(0xFFE6E9F1),
        )

        Column(
            modifier = Modifier.weight(1f).verticalScroll(rememberScrollState())
                .padding(horizontal = 18.dp, vertical = 13.dp),
            verticalArrangement = Arrangement.spacedBy(13.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth()
                    .clip(RoundedCornerShape(13.dp))
                    .background(Color(0xFFF3F4FA))
                    .padding(horizontal = 13.dp, vertical = 10.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Text(
                    "سؤال ${question.number} من ${model.questions.size}",
                    color = QuizInk,
                    fontFamily = QuizFont,
                    fontWeight = FontWeight.Bold,
                    fontSize = 13.sp,
                )
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(7.dp)) {
                    modelAcademicYear(model)?.let { QuizInfoChip("عام $it") }
                    Text(
                        "الدرجة: ${question.points ?: if (question.correctOptionIndex != null) 1 else 0}",
                        color = QuizMuted,
                        fontFamily = QuizFont,
                        fontWeight = FontWeight.Bold,
                        fontSize = 13.sp,
                    )
                }
            }
            Text(
                text = question.text,
                modifier = Modifier.fillMaxWidth().padding(top = 4.dp, bottom = 2.dp),
                color = QuizInk,
                fontFamily = QuizFont,
                fontWeight = FontWeight.Bold,
                fontSize = 21.sp,
                lineHeight = 34.sp,
                textAlign = TextAlign.Start,
            )
            question.imageDataBase64?.let { imageData ->
                QuestionIllustration(imageData)
            }
            if (question.correctOptionIndex == null) {
                Text(
                    "إجابة كتابية — لا يتضمن مفتاح النموذج إجابة نصية للتصحيح الآلي.",
                    color = QuizMuted,
                    fontFamily = QuizFont,
                    fontSize = 14.sp,
                    lineHeight = 22.sp,
                )
                OutlinedTextField(
                    value = writtenResponses.getOrNull(activeQuestionIndices[questionIndex]).orEmpty(),
                    onValueChange = { onWrittenResponseChange(questionIndex, it) },
                    modifier = Modifier.fillMaxWidth(),
                    minLines = 4,
                    label = { Text("اكتب إجابتك للمراجعة الذاتية", fontFamily = QuizFont) },
                )
            } else {
                question.options.forEachIndexed { optionIndex, option ->
                    val correctIndex = question.correctOptionIndex
                    val correctOption = showFeedback && optionIndex == correctIndex
                    val wrongSelection = showFeedback && optionIndex == selectedAnswer && selectedAnswer != correctIndex
                    QuizAnswerOption(
                        text = option,
                        isCorrectOption = correctOption,
                        isWrongSelection = wrongSelection,
                        isSelected = optionIndex == selectedAnswer,
                        showFeedback = showFeedback,
                        enabled = !showFeedback || !answered,
                        onClick = { onSelectAnswer(questionIndex, optionIndex) },
                    )
                }
                if (showFeedback) {
                    val isCorrect = selectedAnswer == question.correctOptionIndex
                    Text(
                        if (isCorrect) "أحسنت، إجابتك صحيحة!"
                        else "حظًا أوفر، الإجابة الصحيحة: ${question.options[checkNotNull(question.correctOptionIndex)]}",
                        modifier = Modifier.fillMaxWidth().padding(top = 1.dp),
                        color = if (isCorrect) QuizGreen else QuizRed,
                        fontFamily = QuizFont,
                        fontWeight = FontWeight.Bold,
                        fontSize = 15.sp,
                        lineHeight = 22.sp,
                        textAlign = TextAlign.Start,
                    )
                    question.explanation?.let { explanation ->
                        TextButton(
                            onClick = { showExplanation = !showExplanation },
                            modifier = Modifier.fillMaxWidth(),
                        ) {
                            Text(
                                if (showExplanation) "إخفاء التوضيح" else "توضيح الحل",
                                color = QuizGreen,
                                fontFamily = QuizFont,
                                fontWeight = FontWeight.Bold,
                                fontSize = 16.sp,
                            )
                            Spacer(Modifier.width(5.dp))
                            Icon(
                                if (showExplanation) Icons.Filled.ExpandLess else Icons.Filled.ExpandMore,
                                contentDescription = null,
                                tint = QuizGreen,
                            )
                        }
                        if (showExplanation) {
                            Card(
                                modifier = Modifier.fillMaxWidth(),
                                shape = RoundedCornerShape(15.dp),
                                colors = CardDefaults.cardColors(containerColor = QuizGreenLight),
                            ) {
                                Column(Modifier.fillMaxWidth().padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                    Text("الإجابة الصحيحة: ${question.options[checkNotNull(question.correctOptionIndex)]}", color = QuizGreen, fontFamily = QuizFont, fontWeight = FontWeight.Bold, fontSize = 15.sp)
                                    Text(explanation, color = QuizInk, fontFamily = QuizFont, fontSize = 14.sp, lineHeight = 23.sp)
                                    question.bookPageForExplanation?.let { page ->
                                        Text("المرجع: صفحة $page", color = QuizMuted, fontFamily = QuizFont, fontSize = 12.sp)
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }

        Surface(color = QuizSurface, shadowElevation = 6.dp) {
            Row(
                modifier = Modifier.fillMaxWidth().padding(horizontal = 10.dp, vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(5.dp),
            ) {
                TextButton(
                    onClick = { onNavigate(questionIndex - 1) },
                    enabled = questionIndex > 0,
                    modifier = Modifier.weight(1f),
                ) {
                    Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = null, tint = if (questionIndex > 0) QuizBlue else QuizMuted)
                    Spacer(Modifier.width(4.dp))
                    Text("السابق", color = if (questionIndex > 0) QuizBlue else QuizMuted, fontFamily = QuizFont, fontWeight = FontWeight.Bold, fontSize = 13.sp)
                }
                Button(
                    onClick = { showSubmitConfirmation = true },
                    modifier = Modifier.weight(1.45f).height(50.dp),
                    shape = RoundedCornerShape(15.dp),
                    colors = ButtonDefaults.buttonColors(containerColor = QuizBlue),
                    contentPadding = PaddingValues(horizontal = 8.dp),
                ) {
                    Text("تسليم الاختبار", fontFamily = QuizFont, fontWeight = FontWeight.Bold, fontSize = 14.sp, maxLines = 1)
                }
                TextButton(
                    onClick = { onNavigate(questionIndex + 1) },
                    enabled = questionIndex < activeQuestionIndices.lastIndex,
                    modifier = Modifier.weight(1f),
                ) {
                    Text("التالي", color = if (questionIndex < activeQuestionIndices.lastIndex) QuizBlue else QuizMuted, fontFamily = QuizFont, fontWeight = FontWeight.Bold, fontSize = 13.sp)
                    Spacer(Modifier.width(4.dp))
                    Icon(Icons.AutoMirrored.Filled.ArrowForward, contentDescription = null, tint = if (questionIndex < activeQuestionIndices.lastIndex) QuizBlue else QuizMuted)
                }
            }
        }
    }

    if (showSubmitConfirmation) {
        AlertDialog(
            onDismissRequest = { showSubmitConfirmation = false },
            containerColor = QuizSurface,
            shape = RoundedCornerShape(24.dp),
            title = {
                Text("تسليم الاختبار؟", color = QuizInk, fontFamily = QuizFont, fontWeight = FontWeight.Bold)
            },
            text = {
                Text(
                    if (unansweredCount == 0) "هل تريد إنهاء الاختبار وعرض نتيجتك؟"
                    else "بقيت $unansweredCount إجابة دون تحديد. هل تريد تسليم الاختبار الآن؟",
                    color = QuizMuted,
                    fontFamily = QuizFont,
                    lineHeight = 23.sp,
                )
            },
            confirmButton = {
                TextButton(onClick = {
                    showSubmitConfirmation = false
                    onFinish()
                }) {
                    Text("تسليم الاختبار", color = QuizBlue, fontFamily = QuizFont, fontWeight = FontWeight.Bold)
                }
            },
            dismissButton = {
                TextButton(onClick = { showSubmitConfirmation = false }) {
                    Text("العودة للأسئلة", color = QuizMuted, fontFamily = QuizFont)
                }
            },
        )
    }
}

@Composable
private fun QuestionIllustration(imageDataBase64: String) {
    val image = remember(imageDataBase64) {
        runCatching {
            val bytes = Base64.decode(imageDataBase64, Base64.DEFAULT)
            BitmapFactory.decodeByteArray(bytes, 0, bytes.size)?.asImageBitmap()
        }.getOrNull()
    }
    image?.let { bitmap ->
        Image(
            bitmap = bitmap,
            contentDescription = "رسم توضيحي للسؤال",
            modifier = Modifier.fillMaxWidth()
                .heightIn(max = 320.dp)
                .clip(RoundedCornerShape(14.dp))
                .background(QuizSurface)
                .border(1.dp, QuizLine, RoundedCornerShape(14.dp)),
            contentScale = ContentScale.Fit,
        )
    }
}

@Composable
private fun TimeChip(seconds: Int, countdown: Boolean) {
    Row(
        modifier = Modifier.clip(RoundedCornerShape(50))
            .background(QuizBlueLight)
            .padding(horizontal = 11.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        val timerColor = if (countdown && seconds <= 60) QuizRed else QuizBlue
        Icon(Icons.Filled.Timer, contentDescription = null, tint = timerColor, modifier = Modifier.size(18.dp))
        Spacer(Modifier.width(6.dp))
        Text(
            formatQuizTime(seconds),
            color = if (countdown && seconds <= 60) QuizRed else QuizInk,
            fontFamily = QuizFont,
            fontWeight = FontWeight.Bold,
            fontSize = 13.sp,
        )
    }
}

@Composable
private fun QuizAnswerOption(
    text: String,
    isCorrectOption: Boolean,
    isWrongSelection: Boolean,
    isSelected: Boolean,
    showFeedback: Boolean,
    enabled: Boolean,
    onClick: () -> Unit,
) {
    val backgroundColor = when {
        isWrongSelection -> QuizRedLight
        isCorrectOption -> QuizGreenLight
        else -> QuizSurface
    }
    val accent = when {
        isWrongSelection -> QuizRed
        isCorrectOption -> QuizGreen
        isSelected && !showFeedback -> QuizBlue
        else -> QuizLine
    }
    val shape = RoundedCornerShape(17.dp)
    Card(
        modifier = Modifier.fillMaxWidth()
            .heightIn(min = 68.dp)
            .clickable(enabled = enabled, role = Role.Button, onClick = onClick)
            .border(if (isSelected || isCorrectOption) 1.7.dp else 1.dp, accent, shape),
        shape = shape,
        colors = CardDefaults.cardColors(containerColor = backgroundColor),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 13.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(13.dp),
        ) {
            Box(
                modifier = Modifier.size(22.dp).border(2.dp, accent, CircleShape),
                contentAlignment = Alignment.Center,
            ) {
                if (isCorrectOption || isWrongSelection || (isSelected && !showFeedback)) {
                    Box(Modifier.size(11.dp).background(accent, CircleShape))
                }
            }
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                if (showFeedback && isCorrectOption) {
                    Text("الإجابة الصحيحة", color = QuizGreen, fontFamily = QuizFont, fontWeight = FontWeight.Bold, fontSize = 12.sp)
                } else if (showFeedback && isWrongSelection) {
                    Text("إجابتك", color = QuizRed, fontFamily = QuizFont, fontWeight = FontWeight.Bold, fontSize = 12.sp)
                }
                Text(
                    text,
                    color = if (isCorrectOption || isWrongSelection) accent else QuizInk,
                    fontFamily = QuizFont,
                    fontWeight = FontWeight.Normal,
                    fontSize = 19.sp,
                    lineHeight = 27.sp,
                    textAlign = TextAlign.Start,
                )
            }
            when {
                isWrongSelection -> Icon(Icons.Filled.Close, contentDescription = "إجابة خاطئة", tint = QuizRed)
                isCorrectOption -> Icon(Icons.Filled.CheckCircle, contentDescription = "الإجابة الصحيحة", tint = QuizGreen)
            }
        }
    }
}

@Composable
private fun ResultsPage(
    model: ExamModel,
    bookTitle: String,
    questions: List<ExamQuestion>,
    answers: List<Int?>,
    writtenResponses: List<String>,
    correctCount: Int,
    wrongCount: Int,
    unansweredCount: Int,
    elapsedSeconds: Int,
    attemptCount: Int,
    showMistakeRetry: Boolean,
    onRetry: () -> Unit,
    onRetryWrong: () -> Unit,
    onContinue: () -> Unit,
    modifier: Modifier = Modifier,
) {
    var showReview by rememberSaveable(model.id) { mutableStateOf(false) }
    val autoScoredQuestions = questions.filter { it.correctOptionIndex != null }
    val total = autoScoredQuestions.size
    val scorePercent = if (total == 0) 0 else (correctCount * 100) / total
    val earnedPoints = questions.indices.sumOf { index ->
        val question = questions[index]
        if (question.correctOptionIndex != null && answers.getOrNull(index) == question.correctOptionIndex) {
            question.points ?: 1
        } else {
            0
        }
    }
    val possibleAutoPoints = autoScoredQuestions.sumOf { it.points ?: 1 }
    val grade = quizGrade(scorePercent)

    Column(
        modifier = modifier.fillMaxSize().verticalScroll(rememberScrollState())
            .padding(horizontal = 18.dp, vertical = 14.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(13.dp),
    ) {
        Text(model.title, color = QuizInk, fontFamily = QuizFont, fontWeight = FontWeight.ExtraBold, fontSize = 21.sp, textAlign = TextAlign.Center)
        modelAcademicYear(model)?.let { year ->
            Text("$bookTitle · عام $year", color = QuizMuted, fontFamily = QuizFont, fontSize = 13.sp, textAlign = TextAlign.Center)
        }
        ResultDonut(
            correct = correctCount,
            wrong = wrongCount,
            unanswered = unansweredCount,
            total = total,
            scorePercent = scorePercent,
            grade = grade,
        )
        Card(
            modifier = Modifier.fillMaxWidth(),
            shape = RoundedCornerShape(16.dp),
            colors = CardDefaults.cardColors(containerColor = QuizBlueLight),
        ) {
            Text(
                quizEncouragement(scorePercent),
                modifier = Modifier.fillMaxWidth().padding(15.dp),
                color = QuizInk,
                fontFamily = QuizFont,
                fontSize = 14.sp,
                lineHeight = 22.sp,
                textAlign = TextAlign.Center,
            )
        }
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(9.dp)) {
            ResultCountCard("الوقت المستغرق", formatQuizTime(elapsedSeconds), Modifier.weight(1f))
            ResultCountCard("المحاولات", attemptCount.toString(), Modifier.weight(1f))
        }
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            ResultCountCard("إجابة صحيحة", correctCount.toString(), Modifier.weight(1f), valueColor = QuizGreen)
            ResultCountCard("إجابة خاطئة", wrongCount.toString(), Modifier.weight(1f), valueColor = QuizRed)
            ResultCountCard("نقاط صحيحة", "$earnedPoints / $possibleAutoPoints", Modifier.weight(1f), valueColor = QuizBlue)
        }
        Text(
            "النسبة محسوبة بعدد الأسئلة ذات الإجابة المعتمدة؛ النقاط موزونة للعرض فقط. السؤال الكتابي لا يدخل في التصحيح الآلي.",
            modifier = Modifier.fillMaxWidth(),
            color = QuizMuted,
            fontFamily = QuizFont,
            fontSize = 12.sp,
            lineHeight = 19.sp,
            textAlign = TextAlign.Center,
        )

        Button(
            onClick = { showReview = !showReview },
            modifier = Modifier.fillMaxWidth().height(52.dp),
            shape = RoundedCornerShape(15.dp),
            colors = ButtonDefaults.buttonColors(containerColor = QuizBlue),
        ) {
            Icon(Icons.Filled.Visibility, contentDescription = null, tint = Color.White)
            Spacer(Modifier.width(8.dp))
            Text(if (showReview) "إخفاء مراجعة الإجابات" else "استعراض إجاباتك", fontFamily = QuizFont, fontWeight = FontWeight.Bold, fontSize = 16.sp)
        }

        if (showReview) {
            Text(
                "مراجعة الإجابات",
                modifier = Modifier.fillMaxWidth().padding(top = 4.dp),
                color = QuizInk,
                fontFamily = QuizFont,
                fontWeight = FontWeight.ExtraBold,
                fontSize = 18.sp,
                textAlign = TextAlign.Start,
            )
            questions.forEachIndexed { index, question ->
                ResultReviewCard(
                    question = question,
                    selectedAnswer = answers.getOrNull(index),
                    writtenResponse = writtenResponses.getOrNull(index).orEmpty(),
                    referenceBookTitle = bookTitle,
                )
            }
        }

        if (showMistakeRetry) {
            TextButton(
                onClick = onRetryWrong,
                modifier = Modifier.fillMaxWidth(),
            ) {
                Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = null, tint = QuizBlue)
                Spacer(Modifier.width(7.dp))
                Text("إعادة الخاطئة وغير المجابة فقط", color = QuizBlue, fontFamily = QuizFont, fontWeight = FontWeight.Bold, fontSize = 15.sp)
            }
        }
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(9.dp)) {
            Button(
                onClick = onRetry,
                modifier = Modifier.weight(1f).height(50.dp),
                shape = RoundedCornerShape(15.dp),
                colors = ButtonDefaults.buttonColors(containerColor = QuizBlue),
            ) {
                Icon(Icons.Filled.Replay, contentDescription = null, tint = Color.White, modifier = Modifier.size(18.dp))
                Spacer(Modifier.width(4.dp))
                Text("إعادة الاختبار", fontFamily = QuizFont, fontWeight = FontWeight.Bold, fontSize = 13.sp)
            }
            TextButton(onClick = onContinue, modifier = Modifier.weight(1f).height(50.dp)) {
                Text("متابعة", color = QuizBlue, fontFamily = QuizFont, fontWeight = FontWeight.Bold, fontSize = 15.sp)
            }
        }
    }
}

@Composable
private fun ResultReviewCard(
    question: ExamQuestion,
    selectedAnswer: Int?,
    writtenResponse: String,
    referenceBookTitle: String,
) {
    Card(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(16.dp),
        colors = CardDefaults.cardColors(containerColor = QuizSurface),
    ) {
        Column(
            modifier = Modifier.fillMaxWidth().padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(7.dp),
        ) {
            Text(
                "السؤال ${question.number}: ${question.text}",
                color = QuizInk,
                fontFamily = QuizFont,
                fontWeight = FontWeight.Bold,
                fontSize = 14.sp,
                lineHeight = 22.sp,
            )
            question.imageDataBase64?.let { imageData ->
                QuestionIllustration(imageData)
            }
            if (question.correctOptionIndex == null) {
                Text("سؤال كتابي — لا توجد إجابة نموذجية في مفتاح التصحيح.", color = QuizMuted, fontFamily = QuizFont, fontSize = 12.sp, lineHeight = 19.sp)
                Text(
                    if (writtenResponse.isBlank()) "لم تُكتب إجابة في هذه المحاولة."
                    else "إجابتك للمراجعة الذاتية: $writtenResponse",
                    color = QuizInk,
                    fontFamily = QuizFont,
                    fontSize = 13.sp,
                    lineHeight = 21.sp,
                )
            } else {
                val correctIndex = checkNotNull(question.correctOptionIndex)
                Text(
                    "إجابتك: ${selectedAnswer?.let { question.options.getOrNull(it) } ?: "لم تُجب"}",
                    color = if (selectedAnswer == correctIndex) QuizGreen else if (selectedAnswer == null) QuizMuted else QuizRed,
                    fontFamily = QuizFont,
                    fontSize = 13.sp,
                )
                Text(
                    "الإجابة الصحيحة: ${question.options[correctIndex]}",
                    color = QuizGreen,
                    fontFamily = QuizFont,
                    fontWeight = FontWeight.Bold,
                    fontSize = 13.sp,
                )
                question.explanation?.let { explanation ->
                    Text(explanation, color = QuizMuted, fontFamily = QuizFont, fontSize = 12.sp, lineHeight = 19.sp)
                }
                question.bookPageForExplanation?.let { page ->
                    Text("المرجع: $referenceBookTitle، صفحة $page", color = QuizMuted, fontFamily = QuizFont, fontSize = 12.sp)
                }
            }
        }
    }
}

@Composable
private fun ResultDonut(
    correct: Int,
    wrong: Int,
    unanswered: Int,
    total: Int,
    scorePercent: Int,
    grade: String,
) {
    Box(Modifier.size(198.dp), contentAlignment = Alignment.Center) {
        Canvas(Modifier.fillMaxSize()) {
            val stroke = size.minDimension * 0.14f
            val diameter = size.minDimension - stroke
            val origin = Offset((size.width - diameter) / 2f, (size.height - diameter) / 2f)
            val chartSize = Size(diameter, diameter)
            val style = Stroke(width = stroke, cap = StrokeCap.Round)
            drawArc(
                color = Color(0xFFECEEF7),
                startAngle = -90f,
                sweepAngle = 360f,
                useCenter = false,
                topLeft = origin,
                size = chartSize,
                style = style,
            )
            var startAngle = -90f
            listOf(correct to QuizBlue, wrong to QuizRed, unanswered to Color(0xFFD7D9E3)).forEach { (count, color) ->
                if (count > 0 && total > 0) {
                    val sweep = 360f * count / total
                    drawArc(
                        color = color,
                        startAngle = startAngle,
                        sweepAngle = sweep,
                        useCenter = false,
                        topLeft = origin,
                        size = chartSize,
                        style = style,
                    )
                    startAngle += sweep
                }
            }
        }
        Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(1.dp)) {
            Text("$scorePercent٪", color = QuizInk, fontFamily = QuizFont, fontWeight = FontWeight.ExtraBold, fontSize = 35.sp)
            Text(grade, color = QuizMuted, fontFamily = QuizFont, fontSize = 17.sp)
        }
    }
}

@Composable
private fun ResultCountCard(
    label: String,
    value: String,
    modifier: Modifier = Modifier,
    valueColor: Color = QuizInk,
) {
    Card(
        modifier = modifier,
        shape = RoundedCornerShape(15.dp),
        colors = CardDefaults.cardColors(containerColor = QuizSurface),
    ) {
        Column(
            modifier = Modifier.fillMaxWidth().padding(vertical = 12.dp, horizontal = 5.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            Text(label, color = QuizMuted, fontFamily = QuizFont, fontSize = 10.sp, textAlign = TextAlign.Center, lineHeight = 15.sp)
            Text(value, color = valueColor, fontFamily = QuizFont, fontWeight = FontWeight.ExtraBold, fontSize = 17.sp, textAlign = TextAlign.Center, maxLines = 1)
        }
    }
}

private fun modelAcademicYear(model: ExamModel): String? =
    model.academicYear?.takeIf(String::isNotBlank)
        ?: quizYearFromSource(model.title)

private fun quizYearFromSource(source: String): String? =
    Regex("20\\d{2}").find(source)?.value

private fun quizGrade(scorePercent: Int): String = when {
    scorePercent >= 90 -> "ممتاز"
    scorePercent >= 80 -> "جيد جدًا"
    scorePercent >= 65 -> "جيد"
    scorePercent >= 50 -> "مقبول"
    else -> "بحاجة إلى مراجعة"
}

private fun quizEncouragement(scorePercent: Int): String = when {
    scorePercent >= 90 -> "أداء مميز! واصل التعلّم والمحافظة على هذا المستوى."
    scorePercent >= 75 -> "خطوة موفقة كبداية؛ راجع الإجابات وحاول مجددًا لتحسين نتيجتك."
    scorePercent >= 50 -> "أحسنت في المحاولة. ستساعدك مراجعة الإجابات على التقدم."
    else -> "كل محاولة فرصة للتعلّم؛ راجع الإجابات ثم أعد الاختبار متى شئت."
}

private fun formatQuizTime(seconds: Int): String {
    val minutes = seconds.coerceAtLeast(0) / 60
    val remaining = seconds.coerceAtLeast(0) % 60
    return "%02d:%02d".format(minutes, remaining)
}

private fun formatQuizSize(bytes: Long): String = when {
    bytes >= 1024L * 1024L -> "%.1f م.ب".format(bytes.toDouble() / (1024L * 1024L))
    bytes >= 1024L -> "%.0f ك.ب".format(bytes.toDouble() / 1024L)
    else -> "$bytes بايت"
}
