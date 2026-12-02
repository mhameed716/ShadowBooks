package com.shadowbooks.ui

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.Canvas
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
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Timer
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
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
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.shadowbooks.R
import com.shadowbooks.data.Book
import kotlinx.coroutines.delay

private val QuizBackground = Color(0xFFF5F7FA)
private val QuizInk = Color(0xFF1C2633)
private val QuizMuted = Color(0xFF697586)
private val QuizTeal = Color(0xFF2A9D9A)
private val QuizGreen = Color(0xFF159B64)
private val QuizRed = Color(0xFFE43E5B)
private val QuizFont = FontFamily(
    Font(R.font.tajawal_regular),
    Font(R.font.tajawal_extrabold, FontWeight.ExtraBold),
)

/** Temporary, visibly labeled data for previewing the quiz flow before the Quran PDF is reviewed. */
private data class PreviewQuestion(
    val text: String,
    val options: List<String>,
    val correctIndex: Int,
    val lessonPlaceholder: String,
)

private val PreviewQuestions = listOf(
    PreviewQuestion(
        text = "سورة الفاتحة هي أطول سورة في القرآن الكريم.",
        options = listOf("صح", "خطأ"),
        correctIndex = 1,
        lessonPlaceholder = "يُحدَّد اسم الدرس بعد مراجعة ملف القرآن",
    ),
    PreviewQuestion(
        text = "كم عدد سور القرآن الكريم؟",
        options = listOf("112", "113", "114", "115"),
        correctIndex = 2,
        lessonPlaceholder = "يُحدَّد اسم الدرس بعد مراجعة ملف القرآن",
    ),
)

private data class PreviewModel(
    val title: String,
    val durationSeconds: Int,
    val questions: List<PreviewQuestion>,
)

// Both entries are deliberately sample-only; the second demonstrates a different question count.
private val PreviewModels = listOf(
    PreviewModel("نموذج معاينة ١", 5 * 60, PreviewQuestions),
    PreviewModel("نموذج معاينة ٢", 3 * 60, PreviewQuestions.take(1)),
)

private enum class QuizStage { Models, Questions, Results }

@Composable
fun AutomaticQuizScreen(
    book: Book,
    onBack: () -> Unit,
) {
    var stage by remember { mutableStateOf(QuizStage.Models) }
    var selectedModelIndex by rememberSaveable { mutableIntStateOf(0) }
    var questionIndex by remember { mutableIntStateOf(0) }
    var secondsRemaining by remember { mutableIntStateOf(5 * 60) }
    val answers = remember { mutableStateListOf<Int?>() }
    val selectedModel = PreviewModels[selectedModelIndex]
    val questions = selectedModel.questions

    fun goBack() {
        when (stage) {
            QuizStage.Models -> onBack()
            QuizStage.Questions, QuizStage.Results -> stage = QuizStage.Models
        }
    }

    BackHandler(onBack = ::goBack)

    LaunchedEffect(stage, secondsRemaining) {
        if (stage != QuizStage.Questions) return@LaunchedEffect
        if (secondsRemaining <= 0) {
            stage = QuizStage.Results
        } else {
            delay(1_000)
            secondsRemaining -= 1
        }
    }

    val correctCount = questions.indices.count { index ->
        answers.getOrNull(index) == questions[index].correctIndex
    }
    val wrongCount = questions.indices.count { index ->
        val answer = answers.getOrNull(index)
        answer != null && answer != questions[index].correctIndex
    }
    val unansweredCount = questions.size - correctCount - wrongCount

    Column(
        modifier = Modifier.fillMaxSize().background(QuizBackground),
    ) {
        QuizTopBar(
            title = when (stage) {
                QuizStage.Models -> "الاختبار الآلي"
                QuizStage.Questions -> "اختبار ${book.title}"
                QuizStage.Results -> "نتيجة النموذج"
            },
            onBack = ::goBack,
        )

        when (stage) {
            QuizStage.Models -> ModelPicker(
                bookTitle = book.title,
                models = PreviewModels,
                selectedModelIndex = selectedModelIndex,
                onModelSelect = { selectedModelIndex = it },
                onStart = {
                    questionIndex = 0
                    secondsRemaining = selectedModel.durationSeconds
                    answers.clear()
                    repeat(selectedModel.questions.size) { answers.add(null) }
                    stage = QuizStage.Questions
                },
            )
            QuizStage.Questions -> QuestionPage(
                question = questions[questionIndex],
                questionNumber = questionIndex + 1,
                questionCount = questions.size,
                secondsRemaining = secondsRemaining,
                selectedAnswer = answers[questionIndex],
                onSelect = { selected ->
                    if (answers[questionIndex] == null) answers[questionIndex] = selected
                },
                onFinish = { stage = QuizStage.Results },
                onNext = {
                    if (questionIndex == questions.lastIndex) {
                        stage = QuizStage.Results
                    } else {
                        questionIndex += 1
                    }
                },
            )
            QuizStage.Results -> ResultsPage(
                questions = questions,
                answers = answers,
                correctCount = correctCount,
                wrongCount = wrongCount,
                unansweredCount = unansweredCount,
                onRetry = {
                    questionIndex = 0
                    secondsRemaining = selectedModel.durationSeconds
                    answers.indices.forEach { answers[it] = null }
                    stage = QuizStage.Questions
                },
                onBackToBook = onBack,
            )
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
            .background(Color.White)
            .padding(horizontal = 10.dp, vertical = 6.dp),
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
            modifier = Modifier.weight(1f).padding(end = 8.dp),
            color = QuizInk,
            fontFamily = QuizFont,
            fontWeight = FontWeight.Bold,
            fontSize = 18.sp,
            textAlign = TextAlign.Center,
        )
        Spacer(Modifier.width(42.dp))
    }
}

@Composable
private fun ModelPicker(
    bookTitle: String,
    models: List<PreviewModel>,
    selectedModelIndex: Int,
    onModelSelect: (Int) -> Unit,
    onStart: () -> Unit,
) {
    Column(
        modifier = Modifier.fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 20.dp, vertical = 18.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        PreviewNotice()
        Text(
            text = "نماذج $bookTitle",
            color = QuizInk,
            fontFamily = QuizFont,
            fontWeight = FontWeight.ExtraBold,
            fontSize = 25.sp,
        )
        models.forEachIndexed { index, model ->
            val selected = index == selectedModelIndex
            val shape = RoundedCornerShape(22.dp)
            Card(
                modifier = Modifier.fillMaxWidth()
                    .clickable(role = Role.Button, onClick = { onModelSelect(index) })
                    .border(
                        width = 1.5.dp,
                        color = if (selected) QuizTeal else Color(0xFFE7EBEF),
                        shape = shape,
                    ),
                shape = shape,
                colors = CardDefaults.cardColors(
                    containerColor = if (selected) Color(0xFFEAF7F6) else Color.White,
                ),
            ) {
                Column(
                    modifier = Modifier.fillMaxWidth().padding(18.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween,
                    ) {
                        Text(
                            text = model.title,
                            color = QuizInk,
                            fontFamily = QuizFont,
                            fontWeight = FontWeight.Bold,
                            fontSize = 19.sp,
                        )
                        if (selected) {
                            Icon(
                                imageVector = Icons.Filled.CheckCircle,
                                contentDescription = "النموذج المحدد",
                                tint = QuizTeal,
                            )
                        }
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        QuizInfoChip("${model.questions.size} سؤال")
                        QuizInfoChip("المدة ${formatQuizTime(model.durationSeconds)}")
                    }
                    if (selected) {
                        Text(
                            text = "يدعم صح/خطأ والاختيار من أربعة بدائل، مع إظهار التصحيح فورًا.",
                            color = QuizMuted,
                            fontFamily = QuizFont,
                            fontSize = 14.sp,
                            lineHeight = 21.sp,
                        )
                    }
                }
            }
        }
        Text(
            text = "النموذجان والأسئلة هنا للمعاينة فقط، وليسا من نماذجك الأصلية. سيُستبدل المحتوى بعد استلام ملف القرآن ومراجعته.",
            color = QuizMuted,
            fontFamily = QuizFont,
            fontSize = 13.sp,
            lineHeight = 20.sp,
        )
        Spacer(Modifier.weight(1f, fill = false))
        Button(
            onClick = onStart,
            modifier = Modifier.fillMaxWidth().height(54.dp),
            shape = RoundedCornerShape(18.dp),
            colors = ButtonDefaults.buttonColors(containerColor = QuizTeal),
            contentPadding = PaddingValues(horizontal = 18.dp),
        ) {
            Text("ابدأ نموذج المعاينة المحدد", fontFamily = QuizFont, fontWeight = FontWeight.Bold, fontSize = 17.sp)
        }
    }
}

@Composable
private fun QuizInfoChip(text: String) {
    Text(
        text = text,
        color = QuizTeal,
        fontFamily = QuizFont,
        fontWeight = FontWeight.Bold,
        fontSize = 12.sp,
        modifier = Modifier.clip(RoundedCornerShape(50))
            .background(QuizTeal.copy(alpha = 0.1f))
            .padding(horizontal = 12.dp, vertical = 7.dp),
    )
}

@Composable
private fun PreviewNotice() {
    Row(
        modifier = Modifier.fillMaxWidth()
            .clip(RoundedCornerShape(14.dp))
            .background(Color(0xFFFFF4D8))
            .padding(horizontal = 12.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            text = "معاينة مؤقتة — لا تمثل محتوى النماذج الأصلية",
            color = Color(0xFF795315),
            fontFamily = QuizFont,
            fontWeight = FontWeight.Bold,
            fontSize = 12.sp,
            lineHeight = 18.sp,
        )
    }
}

@Composable
private fun QuestionPage(
    question: PreviewQuestion,
    questionNumber: Int,
    questionCount: Int,
    secondsRemaining: Int,
    selectedAnswer: Int?,
    onSelect: (Int) -> Unit,
    onFinish: () -> Unit,
    onNext: () -> Unit,
) {
    val answered = selectedAnswer != null
    val selectedIsCorrect = selectedAnswer == question.correctIndex
    Column(
        modifier = Modifier.fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 18.dp, vertical = 14.dp),
        verticalArrangement = Arrangement.spacedBy(13.dp),
    ) {
        PreviewNotice()
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            Text(
                text = "السؤال $questionNumber من $questionCount",
                color = QuizInk,
                fontFamily = QuizFont,
                fontWeight = FontWeight.Bold,
                fontSize = 15.sp,
            )
            Row(
                modifier = Modifier.clip(RoundedCornerShape(50))
                    .background(Color.White)
                    .padding(horizontal = 11.dp, vertical = 7.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Icon(Icons.Filled.Timer, contentDescription = null, tint = QuizTeal, modifier = Modifier.size(18.dp))
                Spacer(Modifier.width(6.dp))
                Text(formatQuizTime(secondsRemaining), color = QuizInk, fontFamily = QuizFont, fontWeight = FontWeight.Bold, fontSize = 14.sp)
            }
        }
        LinearProgressIndicator(
            progress = { questionNumber.toFloat() / questionCount.coerceAtLeast(1) },
            modifier = Modifier.fillMaxWidth().height(8.dp).clip(CircleShape),
            color = QuizTeal,
            trackColor = Color(0xFFE1E7EB),
        )
        Text(
            text = question.text,
            modifier = Modifier.fillMaxWidth().padding(top = 12.dp, bottom = 6.dp),
            color = QuizInk,
            fontFamily = QuizFont,
            fontWeight = FontWeight.Bold,
            fontSize = 22.sp,
            lineHeight = 34.sp,
            textAlign = TextAlign.Center,
        )
        question.options.forEachIndexed { index, option ->
            QuizAnswerOption(
                text = option,
                isCorrectOption = answered && index == question.correctIndex,
                isWrongSelection = answered && index == selectedAnswer && !selectedIsCorrect,
                enabled = !answered,
                onClick = { onSelect(index) },
            )
        }
        if (answered) {
            Text(
                text = if (selectedIsCorrect) {
                    "إجابتك صحيحة"
                } else {
                    "إجابتك غير صحيحة — الإجابة الصحيحة: ${question.options[question.correctIndex]}"
                },
                color = if (selectedIsCorrect) QuizGreen else QuizRed,
                fontFamily = QuizFont,
                fontWeight = FontWeight.Bold,
                fontSize = 15.sp,
                modifier = Modifier.fillMaxWidth().padding(vertical = 4.dp),
                textAlign = TextAlign.Center,
            )
        }
        Spacer(Modifier.height(2.dp))
        Button(
            onClick = onNext,
            enabled = answered,
            modifier = Modifier.fillMaxWidth().height(52.dp),
            shape = RoundedCornerShape(17.dp),
            colors = ButtonDefaults.buttonColors(containerColor = QuizTeal, disabledContainerColor = Color(0xFFBBC4CA)),
        ) {
            Text(
                if (questionNumber == questionCount) "عرض النتيجة" else "السؤال التالي",
                fontFamily = QuizFont,
                fontWeight = FontWeight.Bold,
                fontSize = 16.sp,
            )
        }
        TextButton(onClick = onFinish, modifier = Modifier.align(Alignment.CenterHorizontally)) {
            Text("إنهاء النموذج الآن", color = QuizMuted, fontFamily = QuizFont, fontSize = 13.sp)
        }
    }
}

@Composable
private fun QuizAnswerOption(
    text: String,
    isCorrectOption: Boolean,
    isWrongSelection: Boolean,
    enabled: Boolean,
    onClick: () -> Unit,
) {
    val background = when {
        isWrongSelection -> Color(0xFFFFE6EA)
        isCorrectOption -> Color(0xFFE5F6EC)
        else -> Color.White
    }
    val accent = when {
        isWrongSelection -> QuizRed
        isCorrectOption -> QuizGreen
        else -> Color(0xFF6E7A86)
    }
    Card(
        modifier = Modifier.fillMaxWidth()
            .height(66.dp)
            .clickable(enabled = enabled, role = Role.Button, onClick = onClick),
        shape = RoundedCornerShape(18.dp),
        colors = CardDefaults.cardColors(containerColor = background),
    ) {
        Row(
            modifier = Modifier.fillMaxSize().border(1.dp, accent.copy(alpha = 0.35f), RoundedCornerShape(18.dp))
                .padding(horizontal = 16.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            Text(text, color = if (isCorrectOption || isWrongSelection) accent else QuizInk, fontFamily = QuizFont, fontWeight = FontWeight.Bold, fontSize = 18.sp)
            when {
                isWrongSelection -> Icon(Icons.Filled.Close, contentDescription = "إجابة خاطئة", tint = QuizRed)
                isCorrectOption -> Icon(Icons.Filled.CheckCircle, contentDescription = "الإجابة الصحيحة", tint = QuizGreen)
                else -> Box(Modifier.size(22.dp).border(2.dp, Color(0xFFADB7BF), CircleShape))
            }
        }
    }
}

@Composable
private fun ResultsPage(
    questions: List<PreviewQuestion>,
    answers: List<Int?>,
    correctCount: Int,
    wrongCount: Int,
    unansweredCount: Int,
    onRetry: () -> Unit,
    onBackToBook: () -> Unit,
) {
    val total = questions.size.coerceAtLeast(1)
    val scorePercent = (correctCount * 100) / total
    val reviewIndices = questions.indices.filter { index ->
        answers[index] == null || answers[index] != questions[index].correctIndex
    }
    Column(
        modifier = Modifier.fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 18.dp, vertical = 14.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(13.dp),
    ) {
        PreviewNotice()
        Text("نتيجة نموذج المعاينة", color = QuizInk, fontFamily = QuizFont, fontWeight = FontWeight.ExtraBold, fontSize = 22.sp)
        ResultDonut(
            correct = correctCount,
            wrong = wrongCount,
            unanswered = unansweredCount,
            total = total,
            scorePercent = scorePercent,
        )
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            ResultCountCard("صحيح", correctCount, QuizGreen, Modifier.weight(1f))
            ResultCountCard("خطأ", wrongCount, QuizRed, Modifier.weight(1f))
            ResultCountCard("بلا إجابة", unansweredCount, QuizMuted, Modifier.weight(1f))
        }
        Text(
            text = "ما يحتاج إلى مذاكرة أكثر",
            modifier = Modifier.fillMaxWidth().padding(top = 8.dp),
            color = QuizInk,
            fontFamily = QuizFont,
            fontWeight = FontWeight.ExtraBold,
            fontSize = 18.sp,
            textAlign = TextAlign.Start,
        )
        if (reviewIndices.isEmpty()) {
            Card(
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(16.dp),
                colors = CardDefaults.cardColors(containerColor = Color.White),
            ) {
                Text(
                    "لا توجد إجابات خاطئة في هذه المحاولة التجريبية.",
                    modifier = Modifier.padding(15.dp),
                    color = QuizGreen,
                    fontFamily = QuizFont,
                    fontWeight = FontWeight.Bold,
                    fontSize = 14.sp,
                )
            }
        } else {
            reviewIndices.forEach { index ->
                val question = questions[index]
                val answer = answers[index]
                Card(
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(17.dp),
                    colors = CardDefaults.cardColors(containerColor = Color.White),
                ) {
                    Column(
                        modifier = Modifier.fillMaxWidth().padding(14.dp),
                        verticalArrangement = Arrangement.spacedBy(7.dp),
                    ) {
                        Text(
                            question.lessonPlaceholder,
                            color = QuizTeal,
                            fontFamily = QuizFont,
                            fontWeight = FontWeight.Bold,
                            fontSize = 12.sp,
                        )
                        Text(
                            "السؤال ${index + 1}: ${question.text}",
                            color = QuizInk,
                            fontFamily = QuizFont,
                            fontWeight = FontWeight.Bold,
                            fontSize = 14.sp,
                            lineHeight = 22.sp,
                        )
                        Text(
                            "إجابتك: ${answer?.let(question.options::get) ?: "لم تُجب"}",
                            color = if (answer == null) QuizMuted else QuizRed,
                            fontFamily = QuizFont,
                            fontSize = 13.sp,
                        )
                        Text(
                            "الإجابة الصحيحة: ${question.options[question.correctIndex]}",
                            color = QuizGreen,
                            fontFamily = QuizFont,
                            fontWeight = FontWeight.Bold,
                            fontSize = 13.sp,
                        )
                        Text(
                            "يُضاف شرح الدرس بعد مراجعة ملف القرآن والنموذج الأصلي.",
                            color = QuizMuted,
                            fontFamily = QuizFont,
                            fontSize = 12.sp,
                            lineHeight = 18.sp,
                        )
                    }
                }
            }
        }
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            Button(
                onClick = onRetry,
                modifier = Modifier.weight(1f).height(50.dp),
                shape = RoundedCornerShape(16.dp),
                colors = ButtonDefaults.buttonColors(containerColor = QuizTeal),
            ) { Text("إعادة المعاينة", fontFamily = QuizFont, fontWeight = FontWeight.Bold, fontSize = 14.sp) }
            TextButton(onClick = onBackToBook, modifier = Modifier.weight(1f).height(50.dp)) {
                Text("العودة للكتاب", color = QuizInk, fontFamily = QuizFont, fontWeight = FontWeight.Bold, fontSize = 14.sp)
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
) {
    Box(Modifier.size(170.dp), contentAlignment = Alignment.Center) {
        Canvas(Modifier.fillMaxSize()) {
            val stroke = size.minDimension * 0.13f
            val diameter = size.minDimension - stroke
            val origin = Offset((size.width - diameter) / 2f, (size.height - diameter) / 2f)
            val chartSize = Size(diameter, diameter)
            val style = Stroke(width = stroke, cap = StrokeCap.Round)
            drawArc(
                color = Color(0xFFE4E9ED),
                startAngle = -90f,
                sweepAngle = 360f,
                useCenter = false,
                topLeft = origin,
                size = chartSize,
                style = style,
            )
            var startAngle = -90f
            val slices = listOf(
                correct to QuizGreen,
                wrong to QuizRed,
                unanswered to QuizMuted,
            )
            slices.forEach { (count, color) ->
                if (count > 0) {
                    val sweep = 360f * count / total.coerceAtLeast(1)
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
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            Text("$scorePercent٪", color = QuizInk, fontFamily = QuizFont, fontWeight = FontWeight.ExtraBold, fontSize = 28.sp)
            Text("النتيجة", color = QuizMuted, fontFamily = QuizFont, fontSize = 12.sp)
        }
    }
}

@Composable
private fun ResultCountCard(
    label: String,
    count: Int,
    accent: Color,
    modifier: Modifier = Modifier,
) {
    Card(
        modifier = modifier,
        shape = RoundedCornerShape(15.dp),
        colors = CardDefaults.cardColors(containerColor = Color.White),
    ) {
        Column(
            modifier = Modifier.fillMaxWidth().padding(vertical = 11.dp, horizontal = 6.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(3.dp),
        ) {
            Text("$count", color = accent, fontFamily = QuizFont, fontWeight = FontWeight.ExtraBold, fontSize = 19.sp)
            Text(label, color = QuizMuted, fontFamily = QuizFont, fontSize = 10.sp, textAlign = TextAlign.Center)
        }
    }
}

private fun formatQuizTime(seconds: Int): String {
    val minutes = seconds.coerceAtLeast(0) / 60
    val remaining = seconds.coerceAtLeast(0) % 60
    return "%02d:%02d".format(minutes, remaining)
}
