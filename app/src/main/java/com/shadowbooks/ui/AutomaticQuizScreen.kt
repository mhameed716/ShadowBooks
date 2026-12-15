package com.shadowbooks.ui

import android.Manifest
import android.content.Context
import android.graphics.BitmapFactory
import android.os.Build
import android.util.Base64
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTransformGestures
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.requiredWidth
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
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.ExpandLess
import androidx.compose.material.icons.filled.ExpandMore
import androidx.compose.material.icons.filled.Folder
import androidx.compose.material.icons.filled.FolderOpen
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Replay
import androidx.compose.material.icons.filled.ScreenRotation
import androidx.compose.material.icons.filled.Timer
import androidx.compose.material.icons.filled.Visibility
import androidx.compose.material.icons.filled.ZoomIn
import androidx.compose.material.icons.filled.ZoomOut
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
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateMapOf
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
import androidx.compose.ui.graphics.FilterQuality
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.style.TextDirection
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.shadowbooks.R
import com.shadowbooks.data.EssayNextStep
import com.shadowbooks.data.essayNextStep
import com.shadowbooks.data.OfflineEssayReview
import com.shadowbooks.data.reviewArabicEssayOffline
import com.shadowbooks.data.EssayCheckState
import com.shadowbooks.data.EssayRequirements
import com.shadowbooks.data.essayLineCount
import com.shadowbooks.data.isAccepted
import com.shadowbooks.data.validateEssayAnswer
import com.shadowbooks.data.Book
import com.shadowbooks.data.CompletedQuizAttempt
import com.shadowbooks.data.ExamModel
import com.shadowbooks.data.ExamModelRepository
import com.shadowbooks.data.ExamQuestion
import com.shadowbooks.data.QuizAttemptHistoryStore
import com.shadowbooks.data.QuizProgressState
import com.shadowbooks.data.QuizProgressStore
import com.shadowbooks.data.QuizSectionTab
import com.shadowbooks.data.QuizSections
import com.shadowbooks.data.StudyMaterialCatalog
import com.shadowbooks.data.WrittenCorrectionEntry
import com.shadowbooks.data.WrittenCorrectionKind
import com.shadowbooks.data.WrittenCorrectionResult
import com.shadowbooks.data.WrittenSegmentKind
import com.shadowbooks.data.analyzeWrittenAnswer
import com.shadowbooks.data.hasUnfinishedAttempt
import com.shadowbooks.store.StoreContent
import com.shadowbooks.store.StoreDownloadState
import com.shadowbooks.store.StoreDownloader
import com.shadowbooks.store.StoreEntry
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.UUID

private val QuizBackground = Color(0xFFF7F8FC)
private val QuizSurface = Color.White
private val QuizInk = Color(0xFF202335)
private val QuizMuted = Color(0xFF77798B)
private val QuizBlue = Color(0xFF1553D1)
private const val PHYSICS_BOOK_NUMBER = 10
private val QuizBlueLight = Color(0xFFEAF0FF)
private val QuizGreen = Color(0xFF178446)
private val QuizGreenLight = Color(0xFFEAF6E6)
private val QuizRed = Color(0xFFB51655)
private val QuizRedLight = Color(0xFFFFEEF2)
private val WrittenErrorRed = Color(0xFFC62828)
private val WrittenErrorRedBg = Color(0xFFFFEBEE)
private val QuizLine = Color(0xFFE3E5EC)
private val QuizFont = FontFamily(
    Font(R.font.tajawal_regular),
    Font(R.font.tajawal_extrabold, FontWeight.ExtraBold),
)
// All automatic-quiz subjects share the same serif face and regular weight as the Quran and Chemistry exams.
internal fun examQuestionFont(@Suppress("UNUSED_PARAMETER") bookNumber: Int): FontFamily =
    FontFamily.Serif

internal fun examQuestionWeight(@Suppress("UNUSED_PARAMETER") bookNumber: Int): FontWeight =
    FontWeight.Normal

private enum class QuizStage { Models, Intro, Questions, Results }

@Composable
fun AutomaticQuizScreen(
    book: Book,
    onBack: () -> Unit,
) {
    val context = LocalContext.current.applicationContext
    val installedVersion = StoreContent.installedVersion
    val quizGroupNumber = StudyMaterialCatalog.automaticQuizGroupNumber(book.number)
    var models by remember(quizGroupNumber) { mutableStateOf<List<ExamModel>?>(null) }
    var loadFailed by remember(quizGroupNumber) { mutableStateOf(false) }
    var catalog by remember(quizGroupNumber) { mutableStateOf(StoreContent.cachedCatalog(context)) }
    var configuredSections by remember(quizGroupNumber) {
        mutableStateOf(StoreContent.cachedQuizSections(context, quizGroupNumber))
    }
    val downloadedEntries = remember(installedVersion) {
        StoreContent.downloadedEntries(context)
    }
    val downloadablePacks = remember(catalog, downloadedEntries, installedVersion, quizGroupNumber) {
        (catalog + downloadedEntries)
            .distinctBy(StoreEntry::dest)
            .filter { entry ->
                entry.isExamModel &&
                    StudyMaterialCatalog.matchesAutomaticQuizSubject(book.number, entry.examSubjectNumber) &&
                    (!StoreContent.hasLocalFile(context, entry.dest) || StoreContent.hasUpdate(context, entry))
            }
            .sortedWith(
                compareByDescending<StoreEntry> { quizYearFromSource(it.dest)?.toIntOrNull() ?: Int.MIN_VALUE }
                    .thenBy(StoreEntry::packTitle),
            )
    }

    LaunchedEffect(quizGroupNumber) {
        StoreContent.refreshCatalog(context).onSuccess {
            catalog = it
            configuredSections = StoreContent.cachedQuizSections(context, quizGroupNumber)
        }
    }

    LaunchedEffect(quizGroupNumber, installedVersion, context) {
        val loaded = withContext(Dispatchers.IO) {
            val found = mutableListOf<ExamModel>()
            var failed = false
            if (book.number == 1) {
                runCatching { ExamModelRepository.loadApprovedModels(context) }
                    .onSuccess { found.addAll(it) }
                    .onFailure { failed = true }
            }
            StoreContent.downloadedEntries(context)
                .filter {
                    it.isExamModel &&
                        StudyMaterialCatalog.matchesAutomaticQuizSubject(book.number, it.examSubjectNumber)
                }
                .forEach { entry ->
                    val file = StoreContent.localFile(context, entry.dest)
                    runCatching {
                        ExamModelRepository.parseDownloadedModelPack(
                            file.readText(Charsets.UTF_8),
                            expectedSubjectNumber = entry.examSubjectNumber,
                        )
                    }.onSuccess { pack ->
                        val packYear = quizYearFromSource(entry.dest)
                        found += pack.models.map { model ->
                            model.copy(
                                id = "${entry.dest}:${model.id}",
                                academicYear = model.academicYear ?: packYear,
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
            models.isNullOrEmpty() && downloadablePacks.isEmpty() && loadFailed -> QuizStatusScreen(
                title = "الاختبار الآلي",
                message = "تعذّر تحميل النماذج الآن. تحقّق من اتصالك وحاول مجددًا لاحقًا.",
                loading = false,
                onBack = onBack,
            )
            else -> ExamQuizContent(
                context = context,
                book = book,
                models = checkNotNull(models),
                downloadablePacks = downloadablePacks,
                configuredSections = configuredSections,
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
    context: Context,
    book: Book,
    models: List<ExamModel>,
    downloadablePacks: List<StoreEntry>,
    configuredSections: List<QuizSectionTab>?,
    onBack: () -> Unit,
) {
    // Always enter through the model list. An unfinished draft is resumed only
    // after the student explicitly selects that model and taps the resume button.
    val quizGroupNumber = StudyMaterialCatalog.automaticQuizGroupNumber(book.number)
    val quizSubjectTitle = StudyMaterialCatalog.automaticQuizGroupTitle(book.number).ifBlank { book.title }
    var selectedModelId by remember(quizGroupNumber) { mutableStateOf("") }
    val selectedModelIndex = models.indexOfFirst { it.id == selectedModelId }

    if (models.isEmpty()) {
        Column(Modifier.fillMaxSize().background(QuizBackground)) {
            QuizTopBar(title = "الاختبار الآلي · $quizSubjectTitle", onBack = onBack)
            ModelPicker(
                bookTitle = quizSubjectTitle,
                models = models,
                downloadablePacks = downloadablePacks,
                configuredSections = configuredSections,
                selectedModelIndex = -1,
                onModelSelect = {},
                onStart = null,
                modifier = Modifier.weight(1f),
            )
        }
        return
    }

    val selectedModel = models.getOrElse(selectedModelIndex) { models.first() }
    var progressRefreshTick by remember(quizGroupNumber) { mutableIntStateOf(0) }
    val unfinishedModelIds = remember(quizGroupNumber, models, progressRefreshTick) {
        models.mapNotNull { model ->
            val state = QuizProgressStore.load(context, quizGroupNumber, model.id)
            if (state.hasUnfinishedAttempt()) model.id else null
        }.toSet()
    }
    val savedProgress = remember(quizGroupNumber, selectedModel.id, progressRefreshTick) {
        QuizProgressStore.load(context, quizGroupNumber, selectedModel.id)
    }
    val canResumeSavedAttempt = selectedModelIndex >= 0 && savedProgress.hasUnfinishedAttempt()
    var showResumeChoice by remember(selectedModel.id) { mutableStateOf(false) }
    var stage by remember(selectedModel.id) {
        mutableStateOf(QuizStage.Models)
    }
    var questionIndex by rememberSaveable(selectedModel.id) { mutableIntStateOf(savedProgress?.questionIndex ?: 0) }
    var secondsRemaining by rememberSaveable(selectedModel.id) {
        // Attempts saved before models had a timer hold 0 here: resume them with
        // the time left from the full duration instead of ending them at once.
        mutableIntStateOf(
            savedProgress?.secondsRemaining?.takeIf { it > 0 }
                ?: selectedModel.durationSeconds?.let { duration ->
                    (duration - (savedProgress?.elapsedSeconds ?: 0)).coerceAtLeast(0)
                }
                ?: 0
        )
    }
    var elapsedSeconds by rememberSaveable(selectedModel.id) { mutableIntStateOf(savedProgress?.elapsedSeconds ?: 0) }
    var attemptCount by rememberSaveable(selectedModel.id) {
        mutableIntStateOf(
            savedProgress?.attemptCount
                ?: QuizAttemptHistoryStore.completed(context, quizGroupNumber, selectedModel.id).size
        )
    }
    var questionScopeCsv by rememberSaveable(selectedModel.id) {
        mutableStateOf(savedProgress?.questionScopeIndices?.joinToString(",").orEmpty())
    }
    var instantFeedback by rememberSaveable(selectedModel.id) {
        mutableStateOf(savedProgress?.instantFeedback ?: true)
    }
    var showExitConfirmation by rememberSaveable(selectedModel.id) { mutableStateOf(false) }
    var attemptId by rememberSaveable(selectedModel.id) { mutableStateOf(savedProgress?.attemptId.orEmpty()) }
    val answers = remember(selectedModel.id) {
        mutableStateListOf<Int?>().apply {
            repeat(selectedModel.questions.size) { index -> add(savedProgress?.answers?.getOrNull(index)) }
        }
    }
    val writtenResponses = remember(selectedModel.id) {
        mutableStateListOf<String>().apply {
            repeat(selectedModel.questions.size) { index -> add(savedProgress?.writtenResponses?.getOrNull(index).orEmpty()) }
        }
    }
    val essayChecks = remember(selectedModel.id) {
        mutableStateMapOf<String, EssayCheckState>().apply { putAll(savedProgress?.essayChecks.orEmpty()) }
    }
    var attemptHistory by remember(quizGroupNumber, selectedModel.id) {
        mutableStateOf(QuizAttemptHistoryStore.completed(context, quizGroupNumber, selectedModel.id))
    }
    var showAttemptHistory by rememberSaveable(selectedModel.id) { mutableStateOf(false) }
    var historicalAttempt by remember { mutableStateOf<CompletedQuizAttempt?>(null) }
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

    SideEffect {
        // Do not overwrite a saved in-progress draft merely because the model
        // picker is visible or the user has not chosen a model yet.
        if (selectedModelId.isNotBlank() && stage != QuizStage.Models) {
            QuizProgressStore.save(
                context,
                QuizProgressState(
                    bookNumber = quizGroupNumber,
                    modelId = selectedModel.id,
                    stage = stage.name,
                    questionIndex = questionIndex,
                    secondsRemaining = secondsRemaining,
                    elapsedSeconds = elapsedSeconds,
                    attemptCount = attemptCount,
                    questionScopeIndices = questionScopeCsv.split(',').mapNotNull(String::toIntOrNull),
                    instantFeedback = instantFeedback,
                    answers = answers.toList(),
                    writtenResponses = writtenResponses.toList(),
                    attemptId = attemptId,
                    essayChecks = essayChecks.toMap(),
                ),
            )
        }
    }

    fun resetAttempt(onlyIndices: List<Int>? = null) {
        if (onlyIndices == null) {
            answers.indices.forEach { answers[it] = null }
            writtenResponses.indices.forEach { writtenResponses[it] = "" }
            essayChecks.clear()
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
        attemptId = UUID.randomUUID().toString()
        stage = QuizStage.Questions
    }

    fun completeAttempt() {
        if (attemptId.isBlank()) attemptId = UUID.randomUUID().toString()
        QuizAttemptHistoryStore.record(
            context,
            CompletedQuizAttempt(
                id = attemptId,
                bookNumber = quizGroupNumber,
                model = selectedModel,
                answers = answers.toList(),
                writtenResponses = writtenResponses.toList(),
                activeQuestionIndices = activeQuestionIndices,
                elapsedSeconds = elapsedSeconds,
                attemptNumber = attemptCount.coerceAtLeast(1),
                completedAt = System.currentTimeMillis(),
                essayChecks = essayChecks.toMap(),
            ),
        )
        attemptHistory = QuizAttemptHistoryStore.completed(context, quizGroupNumber, selectedModel.id)
        stage = QuizStage.Results
    }

    fun goBack() {
        when (stage) {
            QuizStage.Models -> onBack()
            QuizStage.Intro, QuizStage.Results -> {
                progressRefreshTick++
                stage = QuizStage.Models
            }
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
                    completeAttempt()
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
                QuizTopBar(title = "الاختبار الآلي · $quizSubjectTitle", onBack = ::goBack)
                ModelPicker(
                    bookTitle = quizSubjectTitle,
                    models = models,
                    downloadablePacks = downloadablePacks,
                    configuredSections = configuredSections,
                    selectedModelIndex = selectedModelIndex,
                    unfinishedModelIds = unfinishedModelIds,
                    onModelSelect = { index ->
                        selectedModelId = models.getOrNull(index)?.id.orEmpty()
                        showResumeChoice = false
                    },
                    onStart = {
                        if (selectedModelIndex >= 0) {
                            if (canResumeSavedAttempt) {
                                showResumeChoice = true
                            } else {
                                stage = QuizStage.Intro
                            }
                        }
                    },
                    startLabel = "دخول الاختبار",
                    modifier = Modifier.weight(1f),
                )
            }
            QuizStage.Intro -> {
                QuizTopBar(title = selectedModel.title, onBack = ::goBack)
                QuizIntroPage(
                    bookTitle = quizSubjectTitle,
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
                        val text = writtenResponses.getOrNull(index).orEmpty()
                        candidate.essayRequirements?.let { rubric ->
                            essayChecks[candidate.id]?.isAccepted(text, rubric) != true
                        } ?: text.isBlank()
                    }
                }
                QuestionPage(
                    model = selectedModel,
                    isQuran = book.number == 1,
                    showPhysicsConstants = book.number == PHYSICS_BOOK_NUMBER,
                    questionFont = examQuestionFont(book.number),
                    questionWeight = examQuestionWeight(book.number),
                    question = currentQuestion,
                    questions = questions,
                    activeQuestionIndices = activeQuestionIndices,
                    questionIndex = activePosition,
                    answerValues = answers,
                    writtenResponses = writtenResponses,
                    essayChecks = essayChecks,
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
                        val id = questions[sourceIndex].id
                        essayChecks[id]?.let { essayChecks[id] = it.copy(acceptedText = null, acceptedTopicIndex = null) }
                    },
                    onEssayCheckChange = { id, state -> essayChecks[id] = state },
                    onFinish = ::completeAttempt,
                )
            }
            QuizStage.Results -> {
                QuizTopBar(title = selectedModel.title, onBack = ::goBack)
                ResultsPage(
                    model = selectedModel,
                    bookTitle = quizSubjectTitle,
                    isQuran = book.number == 1,
                    questionFont = examQuestionFont(book.number),
                    questionWeight = examQuestionWeight(book.number),
                    questions = questions,
                    answers = answers,
                    writtenResponses = writtenResponses,
                    essayChecks = essayChecks,
                    correctCount = correctCount,
                    wrongCount = wrongCount,
                    unansweredCount = unansweredCount,
                    elapsedSeconds = elapsedSeconds,
                    attemptCount = attemptCount,
                    showMistakeRetry = wrongIndices.isNotEmpty(),
                    savedAttemptCount = attemptHistory.size,
                    onOpenPreviousAttempts = { showAttemptHistory = true },
                    onRetry = { resetAttempt() },
                    onRetryWrong = { resetAttempt(wrongIndices) },
                    onContinue = onBack,
                    modifier = Modifier.weight(1f),
                )
            }
        }
    }

    if (showResumeChoice && stage == QuizStage.Models && canResumeSavedAttempt) {
        val savedAnswered = savedProgress?.let { progress ->
            questions.indices.count { idx ->
                val q = questions[idx]
                if (q.correctOptionIndex != null) {
                    progress.answers.getOrNull(idx) != null
                } else {
                    val text = progress.writtenResponses.getOrNull(idx).orEmpty()
                    q.essayRequirements?.let { rubric ->
                        progress.essayChecks[q.id]?.isAccepted(text, rubric) == true
                    } ?: text.isNotBlank()
                }
            }
        } ?: 0
        AlertDialog(
            onDismissRequest = { showResumeChoice = false },
            containerColor = QuizSurface,
            shape = RoundedCornerShape(22.dp),
            title = {
                Text(
                    text = "متابعة أم اختبار جديد؟",
                    color = QuizInk,
                    fontFamily = QuizFont,
                    fontWeight = FontWeight.ExtraBold,
                    fontSize = 18.sp,
                )
            },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text(
                        text = "لديك محاولة سابقة غير مكتملة في ${selectedModel.title} (أجبت عن $savedAnswered من ${questions.size} سؤال). ماذا تريد أن تفعل؟",
                        color = QuizMuted,
                        fontFamily = QuizFont,
                        fontSize = 14.sp,
                        lineHeight = 22.sp,
                    )
                    Button(
                        onClick = {
                            showResumeChoice = false
                            stage = QuizStage.Questions
                        },
                        modifier = Modifier.fillMaxWidth().height(48.dp),
                        shape = RoundedCornerShape(14.dp),
                        colors = ButtonDefaults.buttonColors(containerColor = QuizBlue),
                    ) {
                        Icon(Icons.Filled.PlayArrow, contentDescription = null, modifier = Modifier.size(19.dp))
                        Spacer(Modifier.width(6.dp))
                        Text(
                            "استكمال الاختبار السابق",
                            fontFamily = QuizFont,
                            fontWeight = FontWeight.Bold,
                            fontSize = 15.sp,
                        )
                    }
                    OutlinedButton(
                        onClick = {
                            showResumeChoice = false
                            QuizProgressStore.clearModel(context, quizGroupNumber, selectedModel.id)
                            answers.indices.forEach { answers[it] = null }
                            writtenResponses.indices.forEach { writtenResponses[it] = "" }
                            essayChecks.clear()
                            questionScopeCsv = ""
                            questionIndex = 0
                            secondsRemaining = selectedModel.durationSeconds ?: 0
                            elapsedSeconds = 0
                            attemptId = ""
                            progressRefreshTick++
                            stage = QuizStage.Intro
                        },
                        modifier = Modifier.fillMaxWidth().height(48.dp),
                        shape = RoundedCornerShape(14.dp),
                        border = BorderStroke(1.2.dp, QuizBlue),
                        colors = ButtonDefaults.outlinedButtonColors(contentColor = QuizBlue),
                    ) {
                        Icon(Icons.Filled.Replay, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(6.dp))
                        Text(
                            "بدء اختبار جديد",
                            fontFamily = QuizFont,
                            fontWeight = FontWeight.Bold,
                            fontSize = 15.sp,
                        )
                    }
                }
            },
            confirmButton = {},
            dismissButton = {
                TextButton(onClick = { showResumeChoice = false }) {
                    Text("إلغاء", color = QuizMuted, fontFamily = QuizFont)
                }
            },
        )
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

    val savedAttempts = attemptHistory
    if (showAttemptHistory) {
        QuizAttemptHistoryDialog(
            attempts = savedAttempts,
            onDismiss = { showAttemptHistory = false },
            onSelect = { attempt ->
                showAttemptHistory = false
                historicalAttempt = attempt
            },
        )
    }
    historicalAttempt?.let { attempt ->
        val historicQuestions = attempt.model.questions
        val historicAutoCount = historicQuestions.count { it.correctOptionIndex != null }
        val historicCorrect = historicQuestions.indices.count { index ->
            val correct = historicQuestions[index].correctOptionIndex
            correct != null && attempt.answers.getOrNull(index) == correct
        }
        val historicWrong = historicQuestions.indices.count { index ->
            val correct = historicQuestions[index].correctOptionIndex
            correct != null && attempt.answers.getOrNull(index) != null && attempt.answers.getOrNull(index) != correct
        }
        Dialog(
            onDismissRequest = { historicalAttempt = null },
            properties = DialogProperties(usePlatformDefaultWidth = false),
        ) {
            Column(Modifier.fillMaxSize().background(QuizBackground)) {
                QuizTopBar(title = "نتيجة محاولة سابقة") { historicalAttempt = null }
                ResultsPage(
                    model = attempt.model,
                    bookTitle = quizSubjectTitle,
                    isQuran = attempt.bookNumber == 1,
                    questionFont = examQuestionFont(attempt.bookNumber),
                    questionWeight = examQuestionWeight(attempt.bookNumber),
                    questions = historicQuestions,
                    answers = attempt.answers,
                    writtenResponses = attempt.writtenResponses,
                    essayChecks = attempt.essayChecks,
                    correctCount = historicCorrect,
                    wrongCount = historicWrong,
                    unansweredCount = historicAutoCount - historicCorrect - historicWrong,
                    elapsedSeconds = attempt.elapsedSeconds,
                    attemptCount = attempt.attemptNumber,
                    showMistakeRetry = false,
                    savedAttemptCount = 0,
                    onOpenPreviousAttempts = null,
                    onRetry = {},
                    onRetryWrong = {},
                    onContinue = { historicalAttempt = null },
                    readOnly = true,
                    completedAt = attempt.completedAt,
                    modifier = Modifier.weight(1f),
                )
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
            .padding(horizontal = 8.dp, vertical = 2.dp),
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
            modifier = Modifier.weight(1f).padding(horizontal = 6.dp),
            color = QuizInk,
            fontFamily = QuizFont,
            fontWeight = FontWeight.Bold,
            fontSize = 15.sp,
            textAlign = TextAlign.Center,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
        Spacer(Modifier.width(40.dp))
    }
}

@Composable
private fun QuizAttemptHistoryDialog(
    attempts: List<CompletedQuizAttempt>,
    onDismiss: () -> Unit,
    onSelect: (CompletedQuizAttempt) -> Unit,
) {
    Dialog(onDismissRequest = onDismiss) {
        Column(
            Modifier.fillMaxWidth(0.94f)
                .heightIn(max = 680.dp)
                .clip(RoundedCornerShape(22.dp))
                .background(QuizSurface)
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Text("سجل المحاولات (${attempts.size})", color = QuizInk, fontFamily = QuizFont, fontWeight = FontWeight.ExtraBold, fontSize = 19.sp)
            Text("اختر محاولة لعرض نتيجتها ومراجعة إجاباتها.", color = QuizMuted, fontFamily = QuizFont, fontSize = 13.sp)
            if (attempts.isEmpty()) {
                Text("لا توجد نتائج محفوظة لهذا النموذج بعد.", color = QuizMuted, fontFamily = QuizFont, fontSize = 14.sp)
            } else {
                Column(
                    Modifier.weight(1f, fill = false).verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    attempts.forEachIndexed { index, attempt ->
                        val autoScored = attempt.model.questions.filter { it.correctOptionIndex != null }
                        val correct = attempt.model.questions.indices.count { questionIndex ->
                            val expected = attempt.model.questions[questionIndex].correctOptionIndex
                            expected != null && attempt.answers.getOrNull(questionIndex) == expected
                        }
                        val percent = if (autoScored.isEmpty()) 0 else (correct * 100) / autoScored.size
                        Card(
                            modifier = Modifier.fillMaxWidth().clickable(role = Role.Button) { onSelect(attempt) },
                            shape = RoundedCornerShape(15.dp),
                            colors = CardDefaults.cardColors(containerColor = QuizBackground),
                        ) {
                            Row(
                                Modifier.fillMaxWidth().padding(horizontal = 13.dp, vertical = 11.dp),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                                    Text("المحاولة ${attempt.attemptNumber}", color = QuizInk, fontFamily = QuizFont, fontWeight = FontWeight.Bold, fontSize = 15.sp)
                                    Text(formatAttemptDate(attempt.completedAt), color = QuizMuted, fontFamily = QuizFont, fontSize = 12.sp)
                                }
                                Text("$percent٪", color = QuizBlue, fontFamily = QuizFont, fontWeight = FontWeight.ExtraBold, fontSize = 18.sp)
                            }
                        }
                    }
                }
            }
            TextButton(onClick = onDismiss, modifier = Modifier.align(Alignment.End)) {
                Text("إغلاق", color = QuizBlue, fontFamily = QuizFont, fontWeight = FontWeight.Bold)
            }
        }
    }
}

private fun formatAttemptDate(timestamp: Long): String =
    SimpleDateFormat("yyyy/MM/dd · HH:mm", Locale.getDefault()).format(Date(timestamp))

@Composable
private fun ModelPicker(
    bookTitle: String,
    models: List<ExamModel>,
    downloadablePacks: List<StoreEntry>,
    selectedModelIndex: Int,
    onModelSelect: (Int) -> Unit,
    onStart: (() -> Unit)?,
    configuredSections: List<QuizSectionTab>? = null,
    unfinishedModelIds: Set<String> = emptySet(),
    startLabel: String = "دخول الاختبار",
    modifier: Modifier = Modifier,
) {
    val sectionTabs = remember(configuredSections, models, downloadablePacks) {
        val itemSections = models.map { it.section to it.sectionLabel } +
            downloadablePacks.map {
                it.section.ifBlank { null } to it.sectionLabel.ifBlank { null }
            }
        QuizSections.resolveTabs(configuredSections, itemSections)
    }
    var selectedSectionId by rememberSaveable(bookTitle) { mutableStateOf(QuizSections.ALL_ID) }
    val activeSectionId = remember(sectionTabs, selectedSectionId) {
        if (sectionTabs.any { it.id == selectedSectionId }) selectedSectionId else QuizSections.ALL_ID
    }
    val activeSectionTab = remember(sectionTabs, activeSectionId) {
        sectionTabs.firstOrNull { it.id == activeSectionId }
    }
    var selectedYear by rememberSaveable(bookTitle) { mutableStateOf("") }
    // Comma-separated set of expanded folder keys ("2026", "2025", or "other").
    // Folders start collapsed so large year sets stay tidy as "نماذج اختبار 2025", etc.
    var expandedCsv by rememberSaveable(bookTitle) { mutableStateOf("") }
    val expandedKeys = remember(expandedCsv) {
        expandedCsv.split(',').filter { it.isNotBlank() }.toSet()
    }
    fun setFolderExpanded(key: String, expanded: Boolean) {
        val next = expandedKeys.toMutableSet()
        if (expanded) next.add(key) else next.remove(key)
        expandedCsv = next.joinToString(",")
    }

    val availableYears = remember(models, downloadablePacks) {
        (models.mapNotNull(::modelAcademicYear) + downloadablePacks.mapNotNull { quizYearFromSource(it.dest) })
            .distinct()
            .sortedByDescending { it.toIntOrNull() ?: 0 }
    }
    val folderGroups = remember(models, downloadablePacks, sectionTabs, activeSectionId, selectedYear) {
        val indexedModels = models.withIndex().filter { (_, model) ->
            val sectionMatches = activeSectionId == QuizSections.ALL_ID ||
                QuizSections.resolveItemSectionId(model.section, model.sectionLabel, sectionTabs) == activeSectionId
            val yearMatches = selectedYear.isBlank() || modelAcademicYear(model) == selectedYear
            sectionMatches && yearMatches
        }
        val filteredPacks = downloadablePacks.filter { entry ->
            val sectionMatches = activeSectionId == QuizSections.ALL_ID ||
                QuizSections.resolveItemSectionId(
                    entry.section.ifBlank { null },
                    entry.sectionLabel.ifBlank { null },
                    sectionTabs,
                ) == activeSectionId
            val yearMatches = selectedYear.isBlank() || quizYearFromSource(entry.dest) == selectedYear
            sectionMatches && yearMatches
        }
        val keys = (indexedModels.map { modelAcademicYear(it.value).orEmpty() } +
            filteredPacks.map { quizYearFromSource(it.dest).orEmpty() })
            .distinct()
            .sortedWith(
                compareByDescending<String> { it.isNotBlank() }
                    .thenByDescending { it.toIntOrNull() ?: 0 }
                    .thenBy { it },
            )
        keys.map { year ->
            QuizYearFolder(
                key = year.ifBlank { "other" },
                year = year,
                title = if (year.isNotBlank()) "نماذج اختبار $year" else "نماذج اختبار أخرى",
                models = indexedModels.filter { modelAcademicYear(it.value).orEmpty() == year },
                packs = filteredPacks.filter { quizYearFromSource(it.dest).orEmpty() == year },
            )
        }
    }

    // Floating entry button is visible ONLY when a model inside an currently expanded folder is selected.
    val selectedFolderKey = remember(folderGroups, selectedModelIndex) {
        folderGroups.firstOrNull { folder ->
            folder.models.any { it.index == selectedModelIndex }
        }?.key
    }
    val canStartSelectedModel = onStart != null &&
        selectedModelIndex >= 0 &&
        selectedFolderKey != null &&
        selectedFolderKey in expandedKeys
    val selectedHasUnfinished = canStartSelectedModel &&
        models.getOrNull(selectedModelIndex)?.id in unfinishedModelIds

    Box(modifier = modifier.fillMaxSize().background(QuizBackground)) {
        Column(modifier = Modifier.fillMaxSize()) {
            // Compact fixed header: subject title, ultra-slim scrollable unit/term strip, and compact year bar.
            Column(
                modifier = Modifier.fillMaxWidth().padding(start = 16.dp, end = 16.dp, top = 8.dp, bottom = 6.dp),
                verticalArrangement = Arrangement.spacedBy(5.dp),
            ) {
                Text(
                    text = "نماذج $bookTitle",
                    color = QuizInk,
                    fontFamily = QuizFont,
                    fontWeight = FontWeight.ExtraBold,
                    fontSize = 15.sp,
                    lineHeight = 20.sp,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Row(
                    modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(5.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    sectionTabs.forEach { tab ->
                        QuizSectionChip(
                            label = tab.label,
                            selected = activeSectionId == tab.id,
                            isMilestone = tab.isExamMilestone,
                            onClick = {
                                selectedSectionId = tab.id
                                val selectedModel = models.getOrNull(selectedModelIndex)
                                val stillMatches = selectedModel != null && (
                                    tab.id == QuizSections.ALL_ID ||
                                        QuizSections.resolveItemSectionId(
                                            selectedModel.section,
                                            selectedModel.sectionLabel,
                                            sectionTabs,
                                        ) == tab.id
                                    )
                                if (!stillMatches && selectedModelIndex >= 0) onModelSelect(-1)
                            },
                        )
                    }
                }
                if (availableYears.isNotEmpty()) {
                    Row(
                        modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                        verticalAlignment = Alignment.CenterVertically,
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
                                    setFolderExpanded(year, true)
                                    val selectedStillVisible = models.getOrNull(selectedModelIndex)
                                        ?.let(::modelAcademicYear) == year
                                    if (!selectedStillVisible && selectedModelIndex >= 0) onModelSelect(-1)
                                },
                            )
                        }
                    }
                }
            }

            Column(
                modifier = Modifier.weight(1f).verticalScroll(rememberScrollState())
                    .padding(
                        start = 16.dp,
                        end = 16.dp,
                        top = 6.dp,
                        bottom = if (canStartSelectedModel) 92.dp else 20.dp,
                    ),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                if (folderGroups.isEmpty()) {
                    val emptyMessage = when {
                        activeSectionId != QuizSections.ALL_ID && selectedYear.isNotBlank() ->
                            "لا توجد نماذج متاحة لقسم «${activeSectionTab?.label.orEmpty()}» لعام $selectedYear حاليًا."
                        activeSectionId != QuizSections.ALL_ID ->
                            "لا توجد نماذج متاحة لقسم «${activeSectionTab?.label.orEmpty()}» حاليًا."
                        selectedYear.isNotBlank() ->
                            "لا توجد نماذج متاحة لعام $selectedYear حاليًا."
                        else ->
                            "لا توجد نماذج متاحة بعد لهذه المادة."
                    }
                    Card(
                        modifier = Modifier.fillMaxWidth(),
                        shape = RoundedCornerShape(16.dp),
                        colors = CardDefaults.cardColors(containerColor = QuizSurface),
                    ) {
                        Text(
                            emptyMessage,
                            modifier = Modifier.padding(16.dp),
                            color = QuizMuted,
                            fontFamily = QuizFont,
                            fontSize = 13.sp,
                            lineHeight = 20.sp,
                        )
                    }
                } else {
                    if (models.isEmpty()) {
                        Card(
                            modifier = Modifier.fillMaxWidth(),
                            shape = RoundedCornerShape(16.dp),
                            colors = CardDefaults.cardColors(containerColor = QuizSurface),
                        ) {
                            Text(
                                "افتح مجلد العام أدناه لتنزيل أي نموذج وبدء الاختبار مباشرة.",
                                modifier = Modifier.padding(horizontal = 14.dp, vertical = 12.dp),
                                color = QuizMuted,
                                fontFamily = QuizFont,
                                fontSize = 13.sp,
                                lineHeight = 20.sp,
                            )
                        }
                    }

                    folderGroups.forEach { folder ->
                        val isExpanded = folder.key in expandedKeys
                        val unfinishedCount = folder.models.count { it.value.id in unfinishedModelIds }
                        QuizYearFolderCard(
                            folder = folder,
                            expanded = isExpanded,
                            unfinishedCount = unfinishedCount,
                            onToggle = {
                                val nextExpanded = !isExpanded
                                setFolderExpanded(folder.key, nextExpanded)
                                if (!nextExpanded && folder.models.any { it.index == selectedModelIndex }) {
                                    onModelSelect(-1)
                                }
                            },
                        ) {
                            Column(
                                modifier = Modifier.fillMaxWidth().padding(top = 6.dp),
                                verticalArrangement = Arrangement.spacedBy(10.dp),
                            ) {
                                folder.models.forEach { (index, model) ->
                                    ModelCard(
                                        model = model,
                                        selected = index == selectedModelIndex,
                                        hasUnfinished = model.id in unfinishedModelIds,
                                        onClick = { onModelSelect(index) },
                                    )
                                }
                                if (folder.packs.isNotEmpty()) {
                                    if (folder.models.isNotEmpty()) {
                                        Text(
                                            "نماذج قابلة للتنزيل",
                                            color = QuizMuted,
                                            fontFamily = QuizFont,
                                            fontWeight = FontWeight.Bold,
                                            fontSize = 13.sp,
                                            modifier = Modifier.padding(top = 4.dp, start = 4.dp),
                                        )
                                    }
                                    folder.packs.forEach { entry ->
                                        QuizPackDownloadCard(entry)
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }

        // Semi-transparent floating button: hidden until a student chooses an exam model.
        AnimatedVisibility(
            visible = canStartSelectedModel,
            enter = fadeIn() + slideInVertically { it / 2 },
            exit = fadeOut() + slideOutVertically { it / 2 },
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .fillMaxWidth()
                .padding(horizontal = 24.dp, vertical = 16.dp),
        ) {
            val pillShape = RoundedCornerShape(28.dp)
            Surface(
                onClick = { onStart?.invoke() },
                shape = pillShape,
                color = QuizBlue.copy(alpha = 0.78f),
                contentColor = Color.White,
                border = BorderStroke(1.2.dp, Color.White.copy(alpha = 0.50f)),
                shadowElevation = 6.dp,
                modifier = Modifier.fillMaxWidth().height(54.dp),
            ) {
                Row(
                    modifier = Modifier.fillMaxSize().padding(horizontal = 20.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.Center,
                ) {
                    Icon(
                        imageVector = Icons.Filled.PlayArrow,
                        contentDescription = null,
                        tint = Color.White,
                        modifier = Modifier.size(21.dp),
                    )
                    Spacer(Modifier.width(8.dp))
                    Text(
                        text = if (selectedHasUnfinished) "متابعة أو اختبار جديد" else startLabel,
                        color = Color.White,
                        fontFamily = QuizFont,
                        fontWeight = FontWeight.Bold,
                        fontSize = 16.sp,
                    )
                }
            }
        }
    }
}

private data class QuizYearFolder(
    val key: String,
    val year: String,
    val title: String,
    val models: List<IndexedValue<ExamModel>>,
    val packs: List<StoreEntry>,
)

@Composable
private fun QuizYearFolderCard(
    folder: QuizYearFolder,
    expanded: Boolean,
    unfinishedCount: Int,
    onToggle: () -> Unit,
    content: @Composable () -> Unit,
) {
    val shape = RoundedCornerShape(18.dp)
    val countParts = buildList {
        if (folder.models.isNotEmpty()) add("${folder.models.size} مثبت")
        if (folder.packs.isNotEmpty()) add("${folder.packs.size} للتنزيل")
    }.joinToString(" · ")
    Card(
        modifier = Modifier
            .fillMaxWidth()
            .border(1.2.dp, if (expanded) QuizBlue.copy(alpha = 0.65f) else QuizLine, shape),
        shape = shape,
        colors = CardDefaults.cardColors(containerColor = QuizSurface),
    ) {
        Column(modifier = Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 12.dp)) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(12.dp))
                    .clickable(role = Role.Button, onClick = onToggle)
                    .padding(vertical = 2.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Box(
                    modifier = Modifier
                        .size(44.dp)
                        .clip(RoundedCornerShape(12.dp))
                        .background(if (expanded) QuizBlue.copy(alpha = 0.16f) else QuizBlueLight),
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(
                        imageVector = if (expanded) Icons.Filled.FolderOpen else Icons.Filled.Folder,
                        contentDescription = null,
                        tint = QuizBlue,
                        modifier = Modifier.size(25.dp),
                    )
                }
                Spacer(Modifier.width(12.dp))
                Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    Text(
                        text = folder.title,
                        color = QuizInk,
                        fontFamily = QuizFont,
                        fontWeight = FontWeight.ExtraBold,
                        fontSize = 16.sp,
                    )
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        if (countParts.isNotBlank()) {
                            Text(
                                text = countParts,
                                color = QuizMuted,
                                fontFamily = QuizFont,
                                fontSize = 12.sp,
                            )
                        }
                        if (unfinishedCount > 0) {
                            Text(
                                text = "$unfinishedCount غير مكتمل",
                                color = QuizBlue,
                                fontFamily = QuizFont,
                                fontWeight = FontWeight.Bold,
                                fontSize = 11.sp,
                                modifier = Modifier
                                    .clip(RoundedCornerShape(8.dp))
                                    .background(QuizBlueLight)
                                    .padding(horizontal = 7.dp, vertical = 2.dp),
                            )
                        }
                    }
                }
                Icon(
                    imageVector = if (expanded) Icons.Filled.ExpandLess else Icons.Filled.ExpandMore,
                    contentDescription = if (expanded) "طي المجلد" else "فتح المجلد",
                    tint = QuizBlue,
                    modifier = Modifier.size(24.dp),
                )
            }
            AnimatedVisibility(
                visible = expanded,
                enter = expandVertically() + fadeIn(),
                exit = shrinkVertically() + fadeOut(),
            ) {
                Column {
                    Spacer(Modifier.height(8.dp))
                    HorizontalDivider(color = QuizLine)
                    content()
                }
            }
        }
    }
}

/** Ultra-compact unit/term pill displayed above the academic-year strip. */
@Composable
private fun QuizSectionChip(
    label: String,
    selected: Boolean,
    isMilestone: Boolean,
    onClick: () -> Unit,
) {
    val shape = RoundedCornerShape(6.dp)
    val bgColor = when {
        selected -> QuizBlue
        isMilestone -> QuizBlueLight.copy(alpha = 0.65f)
        else -> QuizSurface
    }
    val borderColor = when {
        selected -> QuizBlue
        isMilestone -> QuizBlue.copy(alpha = 0.42f)
        else -> QuizLine
    }
    val textColor = when {
        selected -> Color.White
        isMilestone -> QuizInk
        else -> QuizMuted
    }
    Text(
        text = label,
        maxLines = 1,
        softWrap = false,
        modifier = Modifier
            .clip(shape)
            .background(bgColor)
            .border(0.8.dp, borderColor, shape)
            .clickable(role = Role.Button, onClick = onClick)
            .padding(horizontal = 8.dp, vertical = 2.dp),
        color = textColor,
        fontFamily = QuizFont,
        fontWeight = if (selected || isMilestone) FontWeight.Bold else FontWeight.Normal,
        fontSize = 10.sp,
        lineHeight = 14.sp,
    )
}

/** Compact academic-year rectangle (shorter than before, slightly taller than [QuizSectionChip]). */
@Composable
private fun QuizFilterChip(
    label: String,
    selected: Boolean,
    onClick: () -> Unit,
) {
    val shape = RoundedCornerShape(8.dp)
    Text(
        text = label,
        maxLines = 1,
        softWrap = false,
        modifier = Modifier
            .clip(shape)
            .background(if (selected) QuizBlueLight else QuizSurface)
            .border(1.dp, if (selected) QuizBlue else QuizLine, shape)
            .clickable(role = Role.Button, onClick = onClick)
            .padding(horizontal = 11.dp, vertical = 4.5.dp),
        color = if (selected) QuizBlue else QuizMuted,
        fontFamily = QuizFont,
        fontWeight = if (selected) FontWeight.Bold else FontWeight.Normal,
        fontSize = 12.sp,
        lineHeight = 16.sp,
    )
}

@Composable
private fun ModelCard(
    model: ExamModel,
    selected: Boolean,
    hasUnfinished: Boolean = false,
    onClick: () -> Unit,
) {
    val shape = RoundedCornerShape(14.dp)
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
            modifier = Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 9.dp),
            verticalArrangement = Arrangement.spacedBy(5.dp),
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Row(
                    modifier = Modifier.weight(1f),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Text(
                        model.title,
                        color = QuizInk,
                        fontFamily = QuizFont,
                        fontWeight = FontWeight.Bold,
                        fontSize = 16.sp,
                    )
                    if (hasUnfinished) {
                        Text(
                            text = "غير مكتمل",
                            color = QuizBlue,
                            fontFamily = QuizFont,
                            fontWeight = FontWeight.Bold,
                            fontSize = 11.sp,
                            modifier = Modifier
                                .clip(RoundedCornerShape(8.dp))
                                .background(Color.White.copy(alpha = if (selected) 0.85f else 0.0f))
                                .border(1.dp, QuizBlue.copy(alpha = 0.5f), RoundedCornerShape(8.dp))
                                .padding(horizontal = 6.dp, vertical = 1.dp),
                        )
                    }
                }
                if (selected) {
                    Icon(Icons.Filled.CheckCircle, contentDescription = "النموذج المحدد", tint = QuizBlue)
                }
            }
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                QuizInfoChip("${model.questions.size} سؤال")
                QuizInfoChip("$totalPoints نقطة")
                if (autoCount != model.questions.size) QuizInfoChip("$autoCount آليًا")
                model.durationSeconds?.let { QuizInfoChip("المدة ${formatQuizTime(it)}") }
            }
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
                            hasUpdate -> "تحديث"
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
                    if (hasUpdate) "يتوفر تحديث للنماذج (تُحفظ النسخة القديمة في السلة)" else "الحجم ${formatQuizSize(entry.size)}",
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
    isQuran: Boolean,
    showPhysicsConstants: Boolean,
    questionFont: FontFamily,
    questionWeight: FontWeight,
    question: ExamQuestion,
    questions: List<ExamQuestion>,
    activeQuestionIndices: List<Int>,
    questionIndex: Int,
    answerValues: List<Int?>,
    writtenResponses: List<String>,
    essayChecks: Map<String, EssayCheckState>,
    elapsedSeconds: Int,
    secondsRemaining: Int?,
    feedbackEnabled: Boolean,
    unansweredCount: Int,
    onBack: () -> Unit,
    onNavigate: (Int) -> Unit,
    onSelectAnswer: (Int, Int) -> Unit,
    onWrittenResponseChange: (Int, String) -> Unit,
    onEssayCheckChange: (String, EssayCheckState) -> Unit,
    onFinish: () -> Unit,
) {
    var showExplanation by rememberSaveable(model.id, question.id) { mutableStateOf(false) }
    var showSubmitConfirmation by rememberSaveable(model.id, question.id) { mutableStateOf(false) }
    var essayValidationAttempted by rememberSaveable(model.id, question.id) { mutableStateOf(false) }
    var showEssayRequiredNotice by rememberSaveable(model.id) { mutableStateOf(false) }
    val essayText = writtenResponses.getOrNull(activeQuestionIndices[questionIndex]).orEmpty()
    val essayState = essayChecks[question.id] ?: EssayCheckState()
    var essayReviewReady by rememberSaveable(model.id, question.id, essayText, essayState.topicIndex) {
        mutableStateOf(false)
    }

    fun pendingEssayPosition(): Int = activeQuestionIndices.indexOfFirst { index ->
        val candidate = questions[index]
        candidate.essayRequirements?.let { rubric ->
            essayChecks[candidate.id]?.isAccepted(writtenResponses.getOrNull(index).orEmpty(), rubric) != true
        } ?: false
    }
    fun requestSubmission() {
        val pending = pendingEssayPosition()
        if (pending >= 0) {
            onNavigate(pending)
            showEssayRequiredNotice = true
        } else showSubmitConfirmation = true
    }
    fun checkEssayAndContinue() {
        val rubric = question.essayRequirements ?: return
        essayValidationAttempted = true
        val next = essayNextStep(validateEssayAnswer(essayText, essayState.topicIndex, rubric),
            isLastQuestion = questionIndex == activeQuestionIndices.lastIndex)
        if (next != EssayNextStep.Revise && !essayReviewReady) {
            // Show the optional local hints before any acceptance/navigation.
            essayReviewReady = true
            return
        }
        if (next != EssayNextStep.Revise) {
            onEssayCheckChange(question.id, essayState.copy(
                acceptedText = essayText, acceptedTopicIndex = essayState.topicIndex,
            ))
            if (next == EssayNextStep.NextQuestion) onNavigate(questionIndex + 1)
            else showSubmitConfirmation = true
        }
    }
    val listState = rememberLazyListState()
    val selectedAnswer = answerValues.getOrNull(activeQuestionIndices[questionIndex])
    val answered = selectedAnswer != null
    val showFeedback = feedbackEnabled && answered && question.correctOptionIndex != null

    LaunchedEffect(questionIndex, activeQuestionIndices.size) {
        listState.animateScrollToItem(questionIndex.coerceIn(0, activeQuestionIndices.lastIndex))
    }

    Column(Modifier.fillMaxSize().imePadding()) {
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
                val essayAccepted = navQuestion.essayRequirements?.let { rubric ->
                    essayChecks[navQuestion.id]?.isAccepted(writtenResponses.getOrNull(originalIndex).orEmpty(), rubric) == true
                }
                val answeredNav = answer != null || (navQuestion.correctOptionIndex == null && (essayAccepted ?: responseWritten))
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
            if (showPhysicsConstants) {
                PhysicsConstantsPanel()
            }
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
            QuestionTextBlock(
                question = question,
                questionFont = questionFont,
                questionWeight = questionWeight,
                isQuran = isQuran,
            )
            if (question.correctOptionIndex == null) {
                val studentText = writtenResponses.getOrNull(activeQuestionIndices[questionIndex]).orEmpty()
                val rubric = question.essayRequirements
                if (rubric != null) {
                    EssayAnswerEditor(
                        studentText = studentText, requirements = rubric, state = essayState,
                        showWarnings = essayValidationAttempted, showLocalReview = essayReviewReady,
                        questionFont = questionFont,
                        onTopicChange = { topic ->
                            essayValidationAttempted = false
                            onEssayCheckChange(question.id, EssayCheckState(topicIndex = topic))
                        },
                        onTextChange = {
                            essayValidationAttempted = false
                            onWrittenResponseChange(questionIndex, it)
                        },
                        onCheck = ::checkEssayAndContinue,
                    )
                } else {
                    if (question.modelAnswerText == null) {
                        Text("إجابة كتابية — لا يتضمن مفتاح النموذج إجابة نصية للتصحيح الآلي.",
                            color = QuizMuted, fontFamily = QuizFont, fontSize = 14.sp, lineHeight = 22.sp)
                    }
                    WrittenAnswerEditorAndChecker(
                        questionKey = "${model.id}:${question.id}", studentText = studentText,
                        modelAnswer = question.modelAnswerText, questionFont = questionFont,
                        isQuran = isQuran, onValueChange = { onWrittenResponseChange(questionIndex, it) },
                    )
                }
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
                        questionFont = questionFont,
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
                        fontFamily = if (isCorrect) QuizFont else questionFont,
                        fontWeight = if (isCorrect) FontWeight.Bold else FontWeight.Normal,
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
                                    Text("الإجابة الصحيحة: ${question.options[checkNotNull(question.correctOptionIndex)]}", color = QuizGreen, fontFamily = questionFont, fontWeight = FontWeight.Bold, fontSize = 15.sp)
                                    Text(explanation, color = QuizInk, fontFamily = questionFont, fontSize = 14.sp, lineHeight = 23.sp)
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
                    onClick = {
                        if (question.essayRequirements != null) checkEssayAndContinue()
                        else requestSubmission()
                    },
                    modifier = Modifier.weight(1.45f).height(50.dp),
                    shape = RoundedCornerShape(15.dp),
                    colors = ButtonDefaults.buttonColors(containerColor = QuizBlue),
                    contentPadding = PaddingValues(horizontal = 8.dp),
                ) {
                    Text(if (question.essayRequirements != null) {
                        if (essayReviewReady) "اعتماد ومتابعة" else "تصحيح"
                    } else "تسليم الاختبار", fontFamily = QuizFont, fontWeight = FontWeight.Bold, fontSize = 14.sp, maxLines = 1)
                }
                TextButton(
                    onClick = {
                        if (question.essayRequirements != null) checkEssayAndContinue()
                        else onNavigate(questionIndex + 1)
                    },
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

    if (showEssayRequiredNotice) {
        AlertDialog(
            onDismissRequest = { showEssayRequiredNotice = false },
            title = { Text("لم يتم قبول التعبير بعد", fontFamily = QuizFont) },
            text = { Text("اختر أحد الموضوعين، واكتب عدد الأسطر المطلوبة ثم اضغط «تصحيح». لا يكفي حفظ المسودة لتسليم الإجابة.", fontFamily = QuizFont) },
            confirmButton = { TextButton(onClick = { showEssayRequiredNotice = false }) { Text("العودة للتعبير", fontFamily = QuizFont) } },
        )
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
                    if (question.essayRequirements != null && essayState.isAccepted(essayText, question.essayRequirements))
                        "تم قبول التعبير لاستيفاء الشروط الشكلية، وليس تصحيحا لغويا أو منحا للدرجات الأربع. هذا آخر سؤال؛ هل تريد تسليم الاختبار وعرض النتيجة؟"
                    else if (unansweredCount == 0) "هل تريد إنهاء الاختبار وعرض نتيجتك؟"
                    else "بقيت $unansweredCount إجابة دون تحديد. هل تريد تسليم الاختبار الآن؟",
                    color = QuizMuted,
                    fontFamily = QuizFont,
                    lineHeight = 23.sp,
                )
            },
            confirmButton = {
                TextButton(onClick = {
                    showSubmitConfirmation = false
                    if (pendingEssayPosition() >= 0) requestSubmission() else onFinish()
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
private fun PhysicsConstantsPanel() {
    val context = LocalContext.current
    val constantsBitmap = remember(context) {
        val options = BitmapFactory.Options().apply { inScaled = false }
        BitmapFactory.decodeResource(context.resources, R.drawable.physics_constants_strip, options)
            ?.asImageBitmap()
    }
    var showZoomDialog by remember { mutableStateOf(false) }

    Column(
        modifier = Modifier.fillMaxWidth()
            .clip(RoundedCornerShape(13.dp))
            .background(Color(0xFFF3F4FA))
            .border(1.dp, QuizLine, RoundedCornerShape(13.dp))
            .padding(horizontal = 11.dp, vertical = 9.dp),
        verticalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            Text(
                "بيانات الفيزياء (من النموذج الوزاري)",
                color = QuizInk,
                fontFamily = QuizFont,
                fontWeight = FontWeight.Bold,
                fontSize = 13.sp,
            )
            if (constantsBitmap != null) {
                Row(
                    modifier = Modifier
                        .clip(RoundedCornerShape(999.dp))
                        .background(QuizBlueLight)
                        .clickable(role = Role.Button) { showZoomDialog = true }
                        .padding(horizontal = 9.dp, vertical = 4.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(3.dp),
                ) {
                    Icon(
                        Icons.Filled.ZoomIn,
                        contentDescription = "تكبير بيانات الفيزياء",
                        tint = QuizBlue,
                        modifier = Modifier.size(15.dp),
                    )
                    Text(
                        "تكبير",
                        color = QuizBlue,
                        fontFamily = QuizFont,
                        fontWeight = FontWeight.Bold,
                        fontSize = 11.sp,
                    )
                }
            }
        }
        if (constantsBitmap != null) {
            val aspectRatio = constantsBitmap.width.toFloat() / constantsBitmap.height.toFloat().coerceAtLeast(1f)
            val stripHeight = 76.dp
            val scrollState = rememberScrollState()
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(10.dp))
                    .background(Color.White)
                    .border(1.dp, QuizLine, RoundedCornerShape(10.dp))
                    .clickable(role = Role.Button) { showZoomDialog = true }
                    .horizontalScroll(scrollState)
                    .padding(vertical = 4.dp, horizontal = 4.dp),
            ) {
                Image(
                    bitmap = constantsBitmap,
                    contentDescription = "صورة جدول ثوابت وبيانات الفيزياء من النموذج الوزاري",
                    contentScale = ContentScale.Fit,
                    filterQuality = FilterQuality.High,
                    modifier = Modifier
                        .height(stripHeight)
                        .width(stripHeight * aspectRatio),
                )
            }
            Text(
                "اسحب الصورة أفقيًا لعرض باقي البيانات أو اضغط عليها للتكبير",
                color = QuizMuted,
                fontFamily = QuizFont,
                fontSize = 11.sp,
                textAlign = TextAlign.Center,
                modifier = Modifier.fillMaxWidth(),
            )
        }
    }

    if (showZoomDialog && constantsBitmap != null) {
        PhysicsConstantsZoomDialog(
            bitmap = constantsBitmap,
            onDismiss = { showZoomDialog = false },
        )
    }
}

@Composable
private fun PhysicsConstantsZoomDialog(
    bitmap: ImageBitmap,
    onDismiss: () -> Unit,
) {
    var scale by remember { mutableFloatStateOf(1f) }
    var offset by remember { mutableStateOf(Offset.Zero) }
    var rotated by remember { mutableStateOf(false) }
    val aspectRatio = bitmap.width.toFloat() / bitmap.height.toFloat().coerceAtLeast(1f)

    fun resetView() {
        scale = 1f
        offset = Offset.Zero
    }

    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false),
    ) {
        CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Rtl) {
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .background(Color(0xFF0E1320)),
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .background(Color(0xFF151C2E))
                        .padding(horizontal = 8.dp, vertical = 6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    IconButton(onClick = onDismiss) {
                        Icon(Icons.Filled.Close, contentDescription = "إغلاق", tint = Color.White)
                    }
                    Text(
                        "بيانات الفيزياء",
                        color = Color.White,
                        fontFamily = QuizFont,
                        fontWeight = FontWeight.Bold,
                        fontSize = 15.sp,
                        modifier = Modifier.weight(1f),
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    TextButton(
                        onClick = {
                            rotated = !rotated
                            resetView()
                        },
                    ) {
                        Icon(
                            Icons.Filled.ScreenRotation,
                            contentDescription = "تدوير الصورة",
                            tint = Color.White,
                            modifier = Modifier.size(18.dp),
                        )
                        Spacer(Modifier.width(4.dp))
                        Text("تدوير", color = Color.White, fontFamily = QuizFont, fontSize = 12.sp)
                    }
                    if (scale > 1.01f || offset != Offset.Zero) {
                        TextButton(onClick = ::resetView) {
                            Text("إعادة", color = Color(0xFF93B4FF), fontFamily = QuizFont, fontSize = 12.sp)
                        }
                    }
                }

                BoxWithConstraints(
                    modifier = Modifier
                        .fillMaxWidth()
                        .weight(1f)
                        .clip(RoundedCornerShape(0.dp))
                        .pointerInput(rotated) {
                            detectTransformGestures { _, pan, zoom, _ ->
                                val nextScale = (scale * zoom).coerceIn(1f, 6f)
                                scale = nextScale
                                if (nextScale <= 1.01f) {
                                    offset = Offset.Zero
                                } else {
                                    val maxX = size.width * (nextScale - 1f) * 0.8f + size.width * 0.25f
                                    val maxY = size.height * (nextScale - 1f) * 0.8f + size.height * 0.25f
                                    offset = Offset(
                                        x = (offset.x + pan.x).coerceIn(-maxX, maxX),
                                        y = (offset.y + pan.y).coerceIn(-maxY, maxY),
                                    )
                                }
                            }
                        },
                    contentAlignment = Alignment.Center,
                ) {
                    val baseWidth = if (rotated) maxHeight * 0.94f else maxWidth * 0.96f
                    val baseHeight = baseWidth / aspectRatio
                    Box(
                        modifier = Modifier
                            .requiredWidth(baseWidth)
                            .height(baseHeight)
                            .graphicsLayer {
                                scaleX = scale
                                scaleY = scale
                                rotationZ = if (rotated) 90f else 0f
                                translationX = offset.x
                                translationY = offset.y
                            }
                            .clip(RoundedCornerShape(8.dp))
                            .background(Color.White)
                            .padding(3.dp),
                        contentAlignment = Alignment.Center,
                    ) {
                        Image(
                            bitmap = bitmap,
                            contentDescription = "جدول ثوابت وبيانات الفيزياء مكبرًا",
                            contentScale = ContentScale.Fit,
                            filterQuality = FilterQuality.High,
                            modifier = Modifier.fillMaxSize(),
                        )
                    }
                }

                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .background(Color(0xFF151C2E))
                        .padding(horizontal = 14.dp, vertical = 8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.Center,
                ) {
                    IconButton(
                        onClick = {
                            val next = (scale - 0.75f).coerceAtLeast(1f)
                            scale = next
                            if (next <= 1.01f) offset = Offset.Zero
                        },
                        enabled = scale > 1.01f,
                    ) {
                        Icon(
                            Icons.Filled.ZoomOut,
                            contentDescription = "تصغير",
                            tint = if (scale > 1.01f) Color.White else Color.White.copy(alpha = 0.35f),
                        )
                    }
                    Text(
                        "${(scale * 100).toInt()}%",
                        color = Color.White,
                        fontFamily = QuizFont,
                        fontWeight = FontWeight.Bold,
                        fontSize = 13.sp,
                        modifier = Modifier.padding(horizontal = 14.dp),
                    )
                    IconButton(
                        onClick = { scale = (scale + 0.75f).coerceAtMost(6f) },
                        enabled = scale < 5.99f,
                    ) {
                        Icon(
                            Icons.Filled.ZoomIn,
                            contentDescription = "تكبير",
                            tint = if (scale < 5.99f) Color.White else Color.White.copy(alpha = 0.35f),
                        )
                    }
                }
            }
        }
    }
}

/** Marks where a question's illustration appears inside the question text. */
internal const val INLINE_IMAGE_MARKER = "{{image}}"

@Composable
private fun QuestionTextBlock(
    question: ExamQuestion,
    questionFont: FontFamily,
    questionWeight: FontWeight,
    isQuran: Boolean,
) {
    val parts = question.text.split(INLINE_IMAGE_MARKER)
    val hasInlineImage = parts.size > 1
    parts.forEachIndexed { index, part ->
        if (index > 0) {
            question.imageDataBase64?.let { QuestionIllustration(it) }
        }
        val cleaned = part.trim()
        if (cleaned.isNotEmpty()) {
            Text(
                text = cleaned,
                modifier = Modifier.fillMaxWidth().padding(top = 4.dp, bottom = 2.dp),
                color = QuizInk,
                fontFamily = questionFont,
                fontWeight = questionWeight,
                fontSize = if (isQuran) 23.sp else 21.sp,
                lineHeight = if (isQuran) 39.sp else 34.sp,
                textAlign = TextAlign.Start,
            )
        }
    }
    if (!hasInlineImage) {
        question.imageDataBase64?.let { QuestionIllustration(it) }
    }
}

private fun buildCorrectedAnnotatedString(result: WrittenCorrectionResult): AnnotatedString =
    buildAnnotatedString {
        result.segments.forEachIndexed { index, segment ->
            if (index > 0) append(' ')
            val style = when (segment.kind) {
                WrittenSegmentKind.Correct -> SpanStyle(color = QuizInk)
                WrittenSegmentKind.Wrong -> SpanStyle(
                    color = WrittenErrorRed,
                    fontWeight = FontWeight.Bold,
                    background = WrittenErrorRedBg,
                )
                WrittenSegmentKind.Missing -> SpanStyle(
                    color = WrittenErrorRed,
                    fontWeight = FontWeight.Bold,
                    textDecoration = TextDecoration.Underline,
                    background = WrittenErrorRedBg,
                )
                WrittenSegmentKind.Extra -> SpanStyle(
                    color = WrittenErrorRed,
                    fontWeight = FontWeight.Bold,
                    textDecoration = TextDecoration.LineThrough,
                    background = WrittenErrorRedBg,
                )
            }
            withStyle(style) { append(segment.text) }
        }
    }

/** Free composition is never compared against the former writing guidance. */
@Composable
private fun EssayAnswerEditor(
    studentText: String,
    requirements: EssayRequirements,
    state: EssayCheckState,
    showWarnings: Boolean,
    showLocalReview: Boolean,
    questionFont: FontFamily,
    onTopicChange: (Int) -> Unit,
    onTextChange: (String) -> Unit,
    onCheck: () -> Unit,
) {
    val validation = validateEssayAnswer(studentText, state.topicIndex, requirements)
    Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Text("اختر موضوعا واحدا واكتب تعبيرك بنفسك", fontFamily = QuizFont, fontWeight = FontWeight.Bold, color = QuizInk)
        requirements.topics.forEachIndexed { index, topic ->
            OutlinedButton(
                onClick = { onTopicChange(index) },
                modifier = Modifier.fillMaxWidth(),
                border = BorderStroke(if (state.topicIndex == index) 2.dp else 1.dp,
                    if (state.topicIndex == index) QuizBlue else QuizLine),
                colors = ButtonDefaults.outlinedButtonColors(
                    containerColor = if (state.topicIndex == index) QuizBlueLight else QuizSurface,
                ),
            ) {
                Text("${if (state.topicIndex == index) "✓ " else ""}${index + 1}. $topic",
                    fontFamily = questionFont, color = QuizInk, textAlign = TextAlign.Start)
            }
        }
        Text("اكتب ${requirements.minLines} أسطر على الأقل. افصل الأسطر بزر الإدخال؛ التفاف النص على الشاشة لا يزيد العدد. لا تحسب الأسطر الفارغة أو الرموز وحدها.",
            color = QuizMuted, fontFamily = QuizFont, fontSize = 13.sp, lineHeight = 22.sp)
        OutlinedTextField(
            value = studentText, onValueChange = onTextChange,
            modifier = Modifier.fillMaxWidth(), minLines = requirements.minLines, maxLines = 16,
            label = { Text("اكتب تعبيرك هنا", fontFamily = QuizFont) },
            isError = showWarnings && !validation.canAccept,
            textStyle = TextStyle(fontFamily = questionFont, fontSize = 16.sp, lineHeight = 26.sp,
                textDirection = TextDirection.ContentOrRtl, textAlign = TextAlign.Start, color = QuizInk),
            shape = RoundedCornerShape(14.dp),
        )
        Text("الأسطر المكتوبة: ${validation.lineCount} / ${requirements.minLines}",
            color = if (validation.lineCount >= requirements.minLines) QuizGreen else QuizMuted,
            fontFamily = QuizFont, fontSize = 13.sp)
        Text("يفحص الزر شروط التسليم ويعرض اقتراحات محلية للأخطاء الشائعة والتكرار والمسافات، دون إنترنت. لا يقيّم الأفكار أو النحو كاملا ولا يمنح الدرجة الأدبية.",
            fontFamily = QuizFont, color = QuizMuted, fontSize = 12.sp, lineHeight = 20.sp)
        if (showWarnings) {
            validation.warnings.forEach { warning ->
                Text(warning, color = QuizRed, fontFamily = QuizFont, fontSize = 14.sp, lineHeight = 23.sp)
            }
        }
        if (state.isAccepted(studentText, requirements)) {
            Text("مقبول من حيث الشروط الشكلية؛ أي تعديل يستلزم التصحيح مجددا.", color = QuizGreen, fontFamily = QuizFont)
        }
        if (showLocalReview) {
            val review = remember(studentText) { reviewArabicEssayOffline(studentText) }
            OfflineEssayReviewPanel(review)
            Text("عدّل ما تراه مناسبا ثم اضغط «تصحيح» مجددا، أو اختر «اعتماد ومتابعة» للاحتفاظ بنصك. الاقتراحات لا تمنع التسليم ولا تغير إجابتك تلقائيا.",
                fontFamily = QuizFont, color = QuizMuted, fontSize = 13.sp, lineHeight = 22.sp)
        }
        Button(onClick = onCheck, modifier = Modifier.fillMaxWidth(),
            colors = ButtonDefaults.buttonColors(containerColor = QuizBlue)) {
            Text(if (showLocalReview) "اعتماد ومتابعة" else "تصحيح", fontFamily = QuizFont, fontWeight = FontWeight.Bold)
        }
    }
}

@Composable
private fun OfflineEssayReviewPanel(review: OfflineEssayReview) {
    Card(modifier = Modifier.fillMaxWidth(), colors = CardDefaults.cardColors(containerColor = QuizBlueLight)) {
        Column(Modifier.padding(13.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text("مراجعة لغوية محلية محدودة", fontFamily = QuizFont, fontWeight = FontWeight.Bold, color = QuizInk)
            Text(review.notice, fontFamily = QuizFont, fontSize = 12.sp, color = QuizMuted, lineHeight = 21.sp)
            Text("عدد الكلمات${if (review.truncated) " في الجزء المفحوص" else ""}: ${review.wordCount}",
                fontFamily = QuizFont, color = QuizInk, fontSize = 13.sp)
            if (review.hints.isEmpty()) {
                Text("لم يرصد الفحص المحدود ملاحظات. هذا لا يعني أن التعبير خال من الأخطاء أو مرتبط بالموضوع.",
                    fontFamily = QuizFont, color = QuizInk, fontSize = 13.sp, lineHeight = 22.sp)
            }
            review.hints.forEach { hint ->
                HorizontalDivider(color = QuizLine)
                Text("المكتوب: «${hint.written.take(150)}»", fontFamily = QuizFont, color = QuizInk, fontSize = 14.sp)
                hint.suggestion?.let { suggestion ->
                    Text("اقتراح للمراجعة: «$suggestion»", fontFamily = QuizFont, color = QuizBlue, fontSize = 14.sp)
                }
                Text(hint.message, fontFamily = QuizFont, color = QuizMuted, fontSize = 12.sp, lineHeight = 21.sp)
            }
            if (review.truncated || review.hintsLimited) {
                Text("للحفاظ على سرعة الجهاز، يفحص أول 20000 محرف ويعرض حتى 30 ملاحظة فقط. بقية النص محفوظة ولم تتغير.",
                    fontFamily = QuizFont, color = QuizMuted, fontSize = 12.sp)
            }
            Text("راجع بنفسك: هل التزمت بالموضوع؟ هل رتبت الأفكار وربطت الجمل؟ هل كتبت مقدمة وخاتمة مناسبتين؟ هل تحققت من سلامة الشواهد؟",
                fontFamily = QuizFont, color = QuizInk, fontSize = 13.sp, lineHeight = 22.sp)
        }
    }
}

@Composable
private fun EssayAnswerReview(
    studentText: String,
    requirements: EssayRequirements,
    state: EssayCheckState,
    questionFont: FontFamily,
) {
    val accepted = state.isAccepted(studentText, requirements)
    Text(if (accepted) "تم قبول التعبير لاستيفاء الشروط الشكلية" else "التعبير غير معتمد — لم يتم قبوله بزر التصحيح أو تغيرت الإجابة",
        color = if (accepted) QuizGreen else QuizRed, fontFamily = QuizFont, fontSize = 13.sp)
    state.topicIndex?.let { index -> requirements.topics.getOrNull(index)?.let { topic ->
        Text("الموضوع المختار: $topic", fontFamily = questionFont, color = QuizInk)
    } }
    Text(studentText.ifBlank { "لم تكتب إجابة" }, fontFamily = questionFont, color = QuizInk,
        fontSize = 15.sp, lineHeight = 26.sp)
    Text("الأسطر المكتوبة: ${essayLineCount(studentText)} / ${requirements.minLines}. الفحص شكلي، وليس تقييما للأفكار أو النحو والإملاء؛ درجة التعبير لا تدخل في التصحيح الآلي.",
        fontFamily = QuizFont, color = QuizMuted, fontSize = 12.sp, lineHeight = 20.sp)
    if (studentText.isNotBlank()) {
        val review = remember(studentText) { reviewArabicEssayOffline(studentText) }
        OfflineEssayReviewPanel(review)
    }
}

@Composable
private fun WrittenAnswerEditorAndChecker(
    questionKey: String,
    studentText: String,
    modelAnswer: String?,
    questionFont: FontFamily,
    isQuran: Boolean,
    onValueChange: (String) -> Unit,
) {
    var correction by remember(questionKey, modelAnswer) { mutableStateOf<WrittenCorrectionResult?>(null) }
    var emptyNotice by remember(questionKey, modelAnswer) { mutableStateOf(false) }

    val activeCorrection = correction
    Column(
        modifier = Modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        if (activeCorrection == null) {
            OutlinedTextField(
                value = studentText,
                onValueChange = {
                    emptyNotice = false
                    onValueChange(it)
                },
                modifier = Modifier.fillMaxWidth(),
                minLines = 5,
                shape = RoundedCornerShape(14.dp),
                textStyle = TextStyle(
                    color = QuizInk,
                    fontFamily = questionFont,
                    fontSize = if (isQuran) 19.sp else 16.sp,
                    lineHeight = if (isQuran) 34.sp else 26.sp,
                    textAlign = TextAlign.Start,
                    textDirection = TextDirection.ContentOrRtl,
                ),
                label = {
                    Text(
                        "اكتب إجابتك هنا",
                        fontFamily = QuizFont,
                        fontSize = 13.sp,
                    )
                },
                placeholder = {
                    Text(
                        if (isQuran) "اكتب الآيات المطلوبة هنا..." else "اكتب الإجابة هنا...",
                        fontFamily = QuizFont,
                        fontSize = 14.sp,
                        color = QuizMuted.copy(alpha = 0.75f),
                    )
                },
                colors = OutlinedTextFieldDefaults.colors(
                    focusedTextColor = QuizInk,
                    unfocusedTextColor = QuizInk,
                    disabledTextColor = QuizInk,
                    cursorColor = QuizBlue,
                    focusedContainerColor = QuizSurface,
                    unfocusedContainerColor = QuizSurface,
                    focusedBorderColor = QuizBlue,
                    unfocusedBorderColor = Color(0xFFBDC2D2),
                    focusedLabelColor = QuizBlue,
                    unfocusedLabelColor = QuizMuted,
                    focusedPlaceholderColor = QuizMuted,
                    unfocusedPlaceholderColor = QuizMuted,
                ),
            )
            if (modelAnswer != null) {
                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
                    Button(
                        onClick = {
                            if (studentText.isBlank()) {
                                emptyNotice = true
                                correction = null
                            } else {
                                emptyNotice = false
                                correction = analyzeWrittenAnswer(studentText, modelAnswer)
                            }
                        },
                        colors = ButtonDefaults.buttonColors(
                            containerColor = QuizBlue,
                            contentColor = Color.White,
                        ),
                    ) {
                        Text("قم بتصحيحه", fontFamily = QuizFont, fontWeight = FontWeight.Bold)
                    }
                }
                if (emptyNotice) {
                    Text(
                        "اكتب إجابتك أولًا ثم اضغط «قم بتصحيحه».",
                        color = QuizMuted,
                        fontFamily = QuizFont,
                        fontSize = 14.sp,
                    )
                }
            }
        } else {
            CorrectedWrittenAnswerBox(
                result = activeCorrection,
                questionFont = questionFont,
                isQuran = isQuran,
                onEditClick = { correction = null },
            )
            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
                OutlinedButton(
                    onClick = { correction = null },
                    border = BorderStroke(1.dp, QuizBlue),
                    colors = ButtonDefaults.outlinedButtonColors(contentColor = QuizBlue),
                ) {
                    Icon(Icons.Filled.Edit, contentDescription = null, modifier = Modifier.size(16.dp))
                    Spacer(Modifier.width(6.dp))
                    Text("تعديل الإجابة", fontFamily = QuizFont, fontWeight = FontWeight.Bold)
                }
            }
            WrittenCorrectionOutsideList(
                result = activeCorrection,
                questionFont = questionFont,
                isQuran = isQuran,
            )
        }
    }
}

@Composable
private fun WrittenAnswerReviewSection(
    questionKey: String,
    studentText: String,
    modelAnswer: String?,
    questionFont: FontFamily,
    isQuran: Boolean,
) {
    var correction by remember(questionKey, studentText, modelAnswer) {
        mutableStateOf<WrittenCorrectionResult?>(null)
    }
    val activeCorrection = correction

    Column(
        modifier = Modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        if (activeCorrection == null) {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(12.dp))
                    .background(Color(0xFFF8F9FC))
                    .border(1.dp, QuizLine, RoundedCornerShape(12.dp))
                    .padding(horizontal = 12.dp, vertical = 10.dp),
            ) {
                Text(
                    text = if (studentText.isBlank()) "لم تُكتب إجابة في هذه المحاولة." else studentText,
                    color = if (studentText.isBlank()) QuizMuted else QuizInk,
                    fontFamily = if (studentText.isBlank()) QuizFont else questionFont,
                    fontSize = if (studentText.isBlank()) 13.sp else if (isQuran) 18.sp else 14.sp,
                    lineHeight = if (studentText.isBlank()) 21.sp else if (isQuran) 32.sp else 23.sp,
                    style = TextStyle(textDirection = TextDirection.ContentOrRtl),
                )
            }
            if (modelAnswer != null) {
                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
                    Button(
                        onClick = { correction = analyzeWrittenAnswer(studentText, modelAnswer) },
                        colors = ButtonDefaults.buttonColors(
                            containerColor = QuizBlue,
                            contentColor = Color.White,
                        ),
                    ) {
                        Text("قم بتصحيحه", fontFamily = QuizFont, fontWeight = FontWeight.Bold)
                    }
                }
            }
        } else {
            CorrectedWrittenAnswerBox(
                result = activeCorrection,
                questionFont = questionFont,
                isQuran = isQuran,
                onEditClick = null,
            )
            WrittenCorrectionOutsideList(
                result = activeCorrection,
                questionFont = questionFont,
                isQuran = isQuran,
            )
        }
    }
}

@Composable
private fun CorrectedWrittenAnswerBox(
    result: WrittenCorrectionResult,
    questionFont: FontFamily,
    isQuran: Boolean,
    onEditClick: (() -> Unit)?,
) {
    val borderColor = if (result.isPerfect) QuizGreen else WrittenErrorRed.copy(alpha = 0.65f)
    val annotated = remember(result) { buildCorrectedAnnotatedString(result) }
    val hasWrong = result.segments.any { it.kind == WrittenSegmentKind.Wrong }
    val hasMissing = result.segments.any { it.kind == WrittenSegmentKind.Missing }
    val hasExtra = result.segments.any { it.kind == WrittenSegmentKind.Extra }

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = 120.dp)
            .clip(RoundedCornerShape(14.dp))
            .background(QuizSurface)
            .border(1.5.dp, borderColor, RoundedCornerShape(14.dp))
            .then(if (onEditClick != null) Modifier.clickable(role = Role.Button, onClick = onEditClick) else Modifier)
            .padding(horizontal = 14.dp, vertical = 11.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            Text(
                if (result.isPerfect) "إجابتك — صحيحة بالكامل" else "التصحيح داخل المربع",
                color = if (result.isPerfect) QuizGreen else WrittenErrorRed,
                fontFamily = QuizFont,
                fontWeight = FontWeight.Bold,
                fontSize = 12.sp,
            )
            if (onEditClick != null) {
                Text(
                    "اضغط للتعديل",
                    color = QuizBlue,
                    fontFamily = QuizFont,
                    fontWeight = FontWeight.Bold,
                    fontSize = 11.sp,
                )
            }
        }
        Text(
            text = annotated,
            modifier = Modifier.fillMaxWidth(),
            style = TextStyle(
                color = QuizInk,
                fontFamily = questionFont,
                fontSize = if (isQuran) 19.sp else 16.sp,
                lineHeight = if (isQuran) 34.sp else 26.sp,
                textAlign = TextAlign.Start,
                textDirection = TextDirection.ContentOrRtl,
            ),
        )
        if (!result.isPerfect) {
            HorizontalDivider(color = QuizLine, thickness = 0.8.dp)
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(12.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                if (hasWrong) {
                    Text(
                        "كلمة خاطئة",
                        color = WrittenErrorRed,
                        fontFamily = QuizFont,
                        fontWeight = FontWeight.Bold,
                        fontSize = 11.sp,
                        modifier = Modifier
                            .clip(RoundedCornerShape(4.dp))
                            .background(WrittenErrorRedBg)
                            .padding(horizontal = 5.dp, vertical = 1.dp),
                    )
                }
                if (hasMissing) {
                    Text(
                        "ناقص (لم يُكتب)",
                        color = WrittenErrorRed,
                        fontFamily = QuizFont,
                        fontWeight = FontWeight.Bold,
                        fontSize = 11.sp,
                        textDecoration = TextDecoration.Underline,
                        modifier = Modifier
                            .clip(RoundedCornerShape(4.dp))
                            .background(WrittenErrorRedBg)
                            .padding(horizontal = 5.dp, vertical = 1.dp),
                    )
                }
                if (hasExtra) {
                    Text(
                        "كلمة زائدة",
                        color = WrittenErrorRed,
                        fontFamily = QuizFont,
                        fontWeight = FontWeight.Bold,
                        fontSize = 11.sp,
                        textDecoration = TextDecoration.LineThrough,
                        modifier = Modifier
                            .clip(RoundedCornerShape(4.dp))
                            .background(WrittenErrorRedBg)
                            .padding(horizontal = 5.dp, vertical = 1.dp),
                    )
                }
            }
        }
    }
}

@Composable
private fun WrittenCorrectionOutsideList(
    result: WrittenCorrectionResult,
    questionFont: FontFamily,
    isQuran: Boolean,
) {
    Column(
        modifier = Modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        if (result.isPerfect) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(12.dp))
                    .background(QuizGreenLight)
                    .padding(horizontal = 12.dp, vertical = 10.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Icon(Icons.Filled.CheckCircle, contentDescription = null, tint = QuizGreen, modifier = Modifier.size(20.dp))
                Text(
                    "لا توجد أخطاء إملائية في الكتابة.",
                    color = QuizGreen,
                    fontFamily = QuizFont,
                    fontWeight = FontWeight.Bold,
                    fontSize = 14.sp,
                )
            }
        } else {
            Text(
                "تفاصيل التصحيح (${result.entries.size})",
                color = QuizInk,
                fontFamily = QuizFont,
                fontWeight = FontWeight.Bold,
                fontSize = 14.sp,
            )
            result.entries.forEach { entry ->
                WrittenCorrectionEntryRow(
                    entry = entry,
                    questionFont = questionFont,
                    isQuran = isQuran,
                )
            }
        }
    }
}

@Composable
private fun WrittenCorrectionEntryRow(
    entry: WrittenCorrectionEntry,
    questionFont: FontFamily,
    isQuran: Boolean,
) {
    val itemFontSize = if (isQuran) 17.sp else 15.sp
    val itemLineHeight = if (isQuran) 30.sp else 24.sp

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(12.dp))
            .background(Color(0xFFF8F9FC))
            .border(1.dp, QuizLine, RoundedCornerShape(12.dp))
            .padding(8.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        when (entry.kind) {
            WrittenCorrectionKind.Wrong -> {
                Column(
                    modifier = Modifier
                        .weight(1f)
                        .clip(RoundedCornerShape(9.dp))
                        .background(WrittenErrorRedBg)
                        .padding(horizontal = 10.dp, vertical = 7.dp),
                    verticalArrangement = Arrangement.spacedBy(2.dp),
                ) {
                    Text(
                        "كتبتها",
                        color = WrittenErrorRed.copy(alpha = 0.85f),
                        fontFamily = QuizFont,
                        fontWeight = FontWeight.Bold,
                        fontSize = 11.sp,
                    )
                    Text(
                        entry.written,
                        color = WrittenErrorRed,
                        fontFamily = questionFont,
                        fontWeight = FontWeight.Bold,
                        fontSize = itemFontSize,
                        lineHeight = itemLineHeight,
                        style = TextStyle(textDirection = TextDirection.ContentOrRtl),
                    )
                }
                Text(
                    "←",
                    color = QuizMuted,
                    fontFamily = QuizFont,
                    fontWeight = FontWeight.Bold,
                    fontSize = 16.sp,
                )
                Column(
                    modifier = Modifier
                        .weight(1f)
                        .clip(RoundedCornerShape(9.dp))
                        .background(QuizGreenLight)
                        .padding(horizontal = 10.dp, vertical = 7.dp),
                    verticalArrangement = Arrangement.spacedBy(2.dp),
                ) {
                    Text(
                        "الصحيح",
                        color = QuizGreen.copy(alpha = 0.85f),
                        fontFamily = QuizFont,
                        fontWeight = FontWeight.Bold,
                        fontSize = 11.sp,
                    )
                    Text(
                        entry.expected,
                        color = QuizGreen,
                        fontFamily = questionFont,
                        fontWeight = FontWeight.Bold,
                        fontSize = itemFontSize,
                        lineHeight = itemLineHeight,
                        style = TextStyle(textDirection = TextDirection.ContentOrRtl),
                    )
                }
            }

            WrittenCorrectionKind.Missing -> {
                Box(
                    modifier = Modifier
                        .weight(1f)
                        .clip(RoundedCornerShape(9.dp))
                        .background(QuizGreenLight)
                        .padding(horizontal = 10.dp, vertical = 8.dp),
                ) {
                    Text(
                        entry.expected,
                        color = QuizGreen,
                        fontFamily = questionFont,
                        fontWeight = FontWeight.Bold,
                        fontSize = itemFontSize,
                        lineHeight = itemLineHeight,
                        style = TextStyle(textDirection = TextDirection.ContentOrRtl),
                    )
                }
                Box(
                    modifier = Modifier
                        .clip(RoundedCornerShape(9.dp))
                        .background(WrittenErrorRedBg)
                        .border(1.dp, WrittenErrorRed.copy(alpha = 0.35f), RoundedCornerShape(9.dp))
                        .padding(horizontal = 10.dp, vertical = 7.dp),
                    contentAlignment = Alignment.Center,
                ) {
                    Text(
                        "لم تكتب هذا",
                        color = WrittenErrorRed,
                        fontFamily = QuizFont,
                        fontWeight = FontWeight.Bold,
                        fontSize = 12.sp,
                    )
                }
            }

            WrittenCorrectionKind.Extra -> {
                Box(
                    modifier = Modifier
                        .weight(1f)
                        .clip(RoundedCornerShape(9.dp))
                        .background(WrittenErrorRedBg)
                        .padding(horizontal = 10.dp, vertical = 8.dp),
                ) {
                    Text(
                        entry.written,
                        color = WrittenErrorRed,
                        fontFamily = questionFont,
                        fontWeight = FontWeight.Bold,
                        fontSize = itemFontSize,
                        lineHeight = itemLineHeight,
                        textDecoration = TextDecoration.LineThrough,
                        style = TextStyle(textDirection = TextDirection.ContentOrRtl),
                    )
                }
                Box(
                    modifier = Modifier
                        .clip(RoundedCornerShape(9.dp))
                        .background(WrittenErrorRedBg)
                        .border(1.dp, WrittenErrorRed.copy(alpha = 0.35f), RoundedCornerShape(9.dp))
                        .padding(horizontal = 10.dp, vertical = 7.dp),
                    contentAlignment = Alignment.Center,
                ) {
                    Text(
                        "كلمة زائدة",
                        color = WrittenErrorRed,
                        fontFamily = QuizFont,
                        fontWeight = FontWeight.Bold,
                        fontSize = 12.sp,
                    )
                }
            }
        }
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
        Box(
            modifier = Modifier.fillMaxWidth()
                .clip(RoundedCornerShape(14.dp))
                .background(Color.White)
                .border(1.dp, QuizLine, RoundedCornerShape(14.dp))
                .padding(6.dp),
        ) {
            Image(
                bitmap = bitmap,
                contentDescription = "رسم توضيحي للسؤال",
                modifier = Modifier.fillMaxWidth()
                    .aspectRatio(bitmap.width.toFloat() / bitmap.height.coerceAtLeast(1)),
                contentScale = ContentScale.Fit,
            )
        }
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
    questionFont: FontFamily = FontFamily.Serif,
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
                    fontFamily = questionFont,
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
    isQuran: Boolean,
    questionFont: FontFamily,
    questionWeight: FontWeight,
    questions: List<ExamQuestion>,
    answers: List<Int?>,
    writtenResponses: List<String>,
    essayChecks: Map<String, EssayCheckState>,
    correctCount: Int,
    wrongCount: Int,
    unansweredCount: Int,
    elapsedSeconds: Int,
    attemptCount: Int,
    showMistakeRetry: Boolean,
    savedAttemptCount: Int = 0,
    onOpenPreviousAttempts: (() -> Unit)? = null,
    onRetry: () -> Unit,
    onRetryWrong: () -> Unit,
    onContinue: () -> Unit,
    modifier: Modifier = Modifier,
    readOnly: Boolean = false,
    completedAt: Long? = null,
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
        completedAt?.let { timestamp ->
            Text("تاريخ المحاولة: ${formatAttemptDate(timestamp)}", color = QuizMuted, fontFamily = QuizFont, fontSize = 12.sp, textAlign = TextAlign.Center)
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
                    isQuran = isQuran,
                    questionFont = questionFont,
                    questionWeight = questionWeight,
                    selectedAnswer = answers.getOrNull(index),
                    writtenResponse = writtenResponses.getOrNull(index).orEmpty(),
                    essayCheck = essayChecks[question.id],
                    referenceBookTitle = bookTitle,
                )
            }
        }

        if (!readOnly && onOpenPreviousAttempts != null) {
            TextButton(
                onClick = onOpenPreviousAttempts,
                enabled = savedAttemptCount > 0,
                modifier = Modifier.fillMaxWidth(),
            ) {
                Text(
                    "المحاولات المحفوظة ($savedAttemptCount) · عرض النتائج",
                    color = if (savedAttemptCount > 0) QuizBlue else QuizMuted,
                    fontFamily = QuizFont,
                    fontWeight = FontWeight.Bold,
                    fontSize = 14.sp,
                )
            }
        }

        if (!readOnly && showMistakeRetry) {
            TextButton(
                onClick = onRetryWrong,
                modifier = Modifier.fillMaxWidth(),
            ) {
                Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = null, tint = QuizBlue)
                Spacer(Modifier.width(7.dp))
                Text("إعادة الخاطئة وغير المجابة فقط", color = QuizBlue, fontFamily = QuizFont, fontWeight = FontWeight.Bold, fontSize = 15.sp)
            }
        }
        if (readOnly) {
            TextButton(onClick = onContinue, modifier = Modifier.fillMaxWidth().height(50.dp)) {
                Text("إغلاق تفاصيل المحاولة", color = QuizBlue, fontFamily = QuizFont, fontWeight = FontWeight.Bold, fontSize = 15.sp)
            }
        } else {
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
}

@Composable
private fun ResultReviewCard(
    question: ExamQuestion,
    isQuran: Boolean,
    questionFont: FontFamily,
    questionWeight: FontWeight,
    selectedAnswer: Int?,
    writtenResponse: String,
    essayCheck: EssayCheckState?,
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
                "السؤال ${question.number}: ${question.text.replace(INLINE_IMAGE_MARKER, " ")}",
                color = QuizInk,
                fontFamily = questionFont,
                fontWeight = questionWeight,
                fontSize = if (isQuran) 17.sp else 14.sp,
                lineHeight = if (isQuran) 31.sp else 22.sp,
            )
            question.imageDataBase64?.let { imageData ->
                QuestionIllustration(imageData)
            }
            if (question.correctOptionIndex == null) {
                val rubric = question.essayRequirements
                if (rubric != null) {
                    EssayAnswerReview(studentText = writtenResponse, requirements = rubric,
                        state = essayCheck ?: EssayCheckState(), questionFont = questionFont)
                } else {
                    if (question.modelAnswerText == null) {
                        Text("سؤال كتابي — لا توجد إجابة نموذجية في مفتاح التصحيح.", color = QuizMuted, fontFamily = QuizFont, fontSize = 12.sp, lineHeight = 19.sp)
                    }
                    WrittenAnswerReviewSection(
                        questionKey = question.id,
                        studentText = writtenResponse,
                        modelAnswer = question.modelAnswerText,
                        questionFont = questionFont,
                        isQuran = isQuran,
                    )
                }
            } else {
                val correctIndex = checkNotNull(question.correctOptionIndex)
                Text(
                    "إجابتك: ${selectedAnswer?.let { question.options.getOrNull(it) } ?: "لم تُجب"}",
                    color = if (selectedAnswer == correctIndex) QuizGreen else if (selectedAnswer == null) QuizMuted else QuizRed,
                    fontFamily = questionFont,
                    fontSize = 13.sp,
                )
                Text(
                    "الإجابة الصحيحة: ${question.options[correctIndex]}",
                    color = QuizGreen,
                    fontFamily = questionFont,
                    fontWeight = FontWeight.Bold,
                    fontSize = 13.sp,
                )
                question.explanation?.let { explanation ->
                    Text(explanation, color = QuizMuted, fontFamily = questionFont, fontSize = 12.sp, lineHeight = 19.sp)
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
    val donutTrackColor = Color(0xFFECEEF7)
    val correctColor = QuizBlue
    val wrongColor = QuizRed
    val unansweredColor = Color(0xFFD7D9E3)
    Box(Modifier.size(198.dp), contentAlignment = Alignment.Center) {
        Canvas(Modifier.fillMaxSize()) {
            val stroke = size.minDimension * 0.14f
            val diameter = size.minDimension - stroke
            val origin = Offset((size.width - diameter) / 2f, (size.height - diameter) / 2f)
            val chartSize = Size(diameter, diameter)
            val style = Stroke(width = stroke, cap = StrokeCap.Round)
            drawArc(
                color = donutTrackColor,
                startAngle = -90f,
                sweepAngle = 360f,
                useCenter = false,
                topLeft = origin,
                size = chartSize,
                style = style,
            )
            var startAngle = -90f
            listOf(correct to correctColor, wrong to wrongColor, unanswered to unansweredColor).forEach { (count, color) ->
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

/** Formats quiz durations and countdowns as hours:minutes (e.g. `3:00`, `2:59`, `0:45`). */
internal fun formatQuizTime(seconds: Int): String {
    val safeSeconds = seconds.coerceAtLeast(0)
    val hours = safeSeconds / 3600
    val minutes = (safeSeconds % 3600) / 60
    return "%d:%02d".format(Locale.US, hours, minutes)
}

private fun formatQuizSize(bytes: Long): String = when {
    bytes >= 1024L * 1024L -> "%.1f م.ب".format(bytes.toDouble() / (1024L * 1024L))
    bytes >= 1024L -> "%.0f ك.ب".format(bytes.toDouble() / 1024L)
    else -> "$bytes بايت"
}
