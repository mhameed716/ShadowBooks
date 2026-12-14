package com.shadowbooks.data

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.security.MessageDigest

/** Durable, model-specific state for an unfinished automatic-exam attempt. */
data class QuizProgressState(
    val bookNumber: Int,
    val modelId: String,
    val stage: String,
    val questionIndex: Int,
    val secondsRemaining: Int,
    val elapsedSeconds: Int,
    val attemptCount: Int,
    val questionScopeIndices: List<Int>,
    val instantFeedback: Boolean,
    val answers: List<Int?>,
    val writtenResponses: List<String>,
    val attemptId: String,
    val essayChecks: Map<String, EssayCheckState> = emptyMap(),
)

internal fun QuizProgressState?.hasUnfinishedAttempt(): Boolean =
    this?.stage == "Questions"

/** A completed attempt stores its answers and a de-duplicated snapshot of the exact question model. */
data class CompletedQuizAttempt(
    val id: String,
    val bookNumber: Int,
    val model: ExamModel,
    val answers: List<Int?>,
    val writtenResponses: List<String>,
    val activeQuestionIndices: List<Int>,
    val elapsedSeconds: Int,
    val attemptNumber: Int,
    val completedAt: Long,
    val essayChecks: Map<String, EssayCheckState> = emptyMap(),
)

/** Persists a separate resumable draft for each model. */
object QuizProgressStore {
    private const val PREFS = "automatic_quiz_progress_v1"

    fun load(context: Context, bookNumber: Int, modelId: String): QuizProgressState? {
        if (modelId.isBlank()) return null
        val raw = prefs(context).getString(progressKey(bookNumber, modelId), null) ?: return null
        return runCatching { QuizProgressCodec.decode(JSONObject(raw)) }.getOrNull()
            ?.takeIf { it.bookNumber == bookNumber && it.modelId == modelId }
    }

    fun save(context: Context, progress: QuizProgressState) {
        if (progress.modelId.isBlank()) return
        prefs(context).edit()
            .putString(progressKey(progress.bookNumber, progress.modelId), QuizProgressCodec.encode(progress).toString())
            .apply()
    }

    fun clearModel(context: Context, bookNumber: Int, modelId: String) {
        if (modelId.isBlank()) return
        val preferences = prefs(context)
        preferences.edit().remove(progressKey(bookNumber, modelId)).apply()
    }

    fun clearAll(context: Context) {
        val preferences = prefs(context)
        preferences.edit().clear().commit()
    }

    fun flush(context: Context) {
        prefs(context).edit().putLong("flush_marker", System.currentTimeMillis()).commit()
    }

    private fun progressKey(bookNumber: Int, modelId: String) =
        "progress_${bookNumber}_${sha256(modelId)}"

    private fun prefs(context: Context) =
        context.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

}

/** Pure JSON codec for the draft so persistence of answers and timers is unit-testable. */
internal object QuizProgressCodec {
    fun encode(progress: QuizProgressState) = JSONObject()
        .put("bookNumber", progress.bookNumber)
        .put("modelId", progress.modelId)
        .put("stage", progress.stage)
        .put("questionIndex", progress.questionIndex)
        .put("secondsRemaining", progress.secondsRemaining)
        .put("elapsedSeconds", progress.elapsedSeconds)
        .put("attemptCount", progress.attemptCount)
        .put("questionScopeIndices", JSONArray().also { array -> progress.questionScopeIndices.forEach { array.put(it) } })
        .put("instantFeedback", progress.instantFeedback)
        .put("answers", JSONArray().also { array -> progress.answers.forEach { array.put(it ?: JSONObject.NULL) } })
        .put("writtenResponses", JSONArray().also { array -> progress.writtenResponses.forEach { array.put(it) } })
        .put("attemptId", progress.attemptId)
        .put("essayChecks", encodeEssayChecks(progress.essayChecks))

    fun decode(json: JSONObject): QuizProgressState = QuizProgressState(
        bookNumber = json.optInt("bookNumber", -1),
        modelId = json.optString("modelId"),
        stage = json.optString("stage", "Models"),
        questionIndex = json.optInt("questionIndex", 0).coerceAtLeast(0),
        secondsRemaining = json.optInt("secondsRemaining", 0).coerceAtLeast(0),
        elapsedSeconds = json.optInt("elapsedSeconds", 0).coerceAtLeast(0),
        attemptCount = json.optInt("attemptCount", 0).coerceAtLeast(0),
        questionScopeIndices = json.optJSONArray("questionScopeIndices").toIntList(),
        instantFeedback = json.optBoolean("instantFeedback", true),
        answers = json.optJSONArray("answers").toNullableIntList(),
        writtenResponses = json.optJSONArray("writtenResponses").toStringList(),
        attemptId = json.optString("attemptId"),
        essayChecks = decodeEssayChecks(json.optJSONObject("essayChecks")),
    )
}

/** Completed results are append-only and de-duplicate their model snapshot on disk. */
object QuizAttemptHistoryStore {
    private const val HISTORY_FILE = "automatic_quiz_history.json"
    private const val SNAPSHOT_DIR = "automatic_quiz_models"

    fun completed(context: Context, bookNumber: Int, modelId: String): List<CompletedQuizAttempt> =
        readAll(context)
            .filter { it.bookNumber == bookNumber && it.model.id == modelId }
            .sortedByDescending(CompletedQuizAttempt::completedAt)

    fun record(context: Context, attempt: CompletedQuizAttempt) {
        if (attempt.id.isBlank()) return
        val root = historyFile(context)
        val records = readRecords(context).toMutableList()
        if (records.any { it.optString("id") == attempt.id }) return

        val snapshot = encodeModel(attempt.model).toString()
        val snapshotKey = sha256(snapshot)
        val snapshotFile = File(snapshotDirectory(context), "$snapshotKey.json")
        if (!snapshotFile.isFile) writeAtomically(snapshotFile, snapshot)

        val answerArray = JSONArray().also { array -> attempt.answers.forEach { array.put(it ?: JSONObject.NULL) } }
        val writtenArray = JSONArray().also { array -> attempt.writtenResponses.forEach(array::put) }
        val activeArray = JSONArray().also { array -> attempt.activeQuestionIndices.forEach(array::put) }
        records += JSONObject()
            .put("id", attempt.id)
            .put("bookNumber", attempt.bookNumber)
            .put("snapshot", snapshotKey)
            .put("answers", answerArray)
            .put("writtenResponses", writtenArray)
            .put("essayChecks", encodeEssayChecks(attempt.essayChecks))
            .put("activeQuestionIndices", activeArray)
            .put("elapsedSeconds", attempt.elapsedSeconds.coerceAtLeast(0))
            .put("attemptNumber", attempt.attemptNumber.coerceAtLeast(1))
            .put("completedAt", attempt.completedAt)

        writeAtomically(root, JSONObject().put("attempts", JSONArray().also { array -> records.forEach(array::put) }).toString())
    }

    private fun readAll(context: Context): List<CompletedQuizAttempt> {
        val modelsDirectory = snapshotDirectory(context)
        return readRecords(context).mapNotNull { record ->
            runCatching {
                val id = record.optString("id")
                val bookNumber = record.optInt("bookNumber", -1)
                val snapshotKey = record.optString("snapshot")
                require(id.isNotBlank() && bookNumber > 0 && snapshotKey.matches(Regex("[0-9a-f]{64}")))
                val modelFile = File(modelsDirectory, "$snapshotKey.json")
                val model = decodeModel(JSONObject(modelFile.readText(Charsets.UTF_8)))
                require(model.questions.isNotEmpty())
                CompletedQuizAttempt(
                    id = id,
                    bookNumber = bookNumber,
                    model = model,
                    answers = record.optJSONArray("answers").toNullableIntList(),
                    writtenResponses = record.optJSONArray("writtenResponses").toStringList(),
                    essayChecks = decodeEssayChecks(record.optJSONObject("essayChecks")),
                    activeQuestionIndices = record.optJSONArray("activeQuestionIndices").toIntList(),
                    elapsedSeconds = record.optInt("elapsedSeconds", 0).coerceAtLeast(0),
                    attemptNumber = record.optInt("attemptNumber", 1).coerceAtLeast(1),
                    completedAt = record.optLong("completedAt", 0L),
                )
            }.getOrNull()
        }
    }

    private fun readRecords(context: Context): List<JSONObject> {
        val file = historyFile(context)
        if (!file.isFile) return emptyList()
        return runCatching {
            val array = JSONObject(file.readText(Charsets.UTF_8)).optJSONArray("attempts") ?: JSONArray()
            buildList { for (index in 0 until array.length()) array.optJSONObject(index)?.let(::add) }
        }.getOrDefault(emptyList())
    }

    internal fun encodeModel(model: ExamModel) = JSONObject()
        .put("id", model.id)
        .put("title", model.title)
        .put("durationSeconds", model.durationSeconds ?: JSONObject.NULL)
        .put("academicYear", model.academicYear ?: JSONObject.NULL)
        .put("questions", JSONArray().also { array -> model.questions.forEach { array.put(encodeQuestion(it)) } })

    private fun encodeQuestion(question: ExamQuestion) = JSONObject()
        .put("id", question.id)
        .put("number", question.number)
        .put("type", question.type.name)
        .put("text", question.text)
        .put("options", JSONArray().also { array -> question.options.forEach(array::put) })
        .put("correctOptionIndex", question.correctOptionIndex ?: JSONObject.NULL)
        .put("points", question.points ?: JSONObject.NULL)
        .put("explanation", question.explanation ?: JSONObject.NULL)
        .put("bookPageForExplanation", question.bookPageForExplanation ?: JSONObject.NULL)
        .put("imageMimeType", question.imageMimeType ?: JSONObject.NULL)
        .put("imageDataBase64", question.imageDataBase64 ?: JSONObject.NULL)
        .put("modelAnswerText", question.modelAnswerText ?: JSONObject.NULL)
        .put("essayRequirements", question.essayRequirements?.let { rubric ->
            JSONObject().put("minLines", rubric.minLines).put("topics", JSONArray(rubric.topics))
        } ?: JSONObject.NULL)

    internal fun decodeModel(json: JSONObject): ExamModel {
        val questions = json.optJSONArray("questions") ?: JSONArray()
        return ExamModel(
            id = json.optString("id"),
            title = json.optString("title"),
            questions = buildList {
                for (index in 0 until questions.length()) {
                    questions.optJSONObject(index)?.let { question ->
                        add(
                            ExamQuestion(
                                id = question.optString("id"),
                                number = question.optInt("number"),
                                type = ExamQuestionType.valueOf(question.optString("type")),
                                text = question.optString("text"),
                                options = question.optJSONArray("options").toStringList(),
                                correctOptionIndex = question.optNullableInt("correctOptionIndex"),
                                points = question.optNullableInt("points"),
                                explanation = question.optNullableString("explanation"),
                                bookPageForExplanation = question.optNullableInt("bookPageForExplanation"),
                                imageMimeType = question.optNullableString("imageMimeType"),
                                imageDataBase64 = question.optNullableString("imageDataBase64"),
                                modelAnswerText = question.optNullableString("modelAnswerText"),
                                essayRequirements = question.optJSONObject("essayRequirements")?.let { rubric ->
                                    EssayRequirements(rubric.getInt("minLines"), rubric.getJSONArray("topics").toStringList())
                                } ?: legacyArabicEssayRequirements(question.optString("id"), question.optString("text")),
                            ),
                        )
                    }
                }
            },
            durationSeconds = json.optNullableInt("durationSeconds"),
            academicYear = json.optNullableString("academicYear"),
        )
    }

    private fun historyFile(context: Context) = File(context.applicationContext.filesDir, HISTORY_FILE)

    private fun snapshotDirectory(context: Context) =
        File(context.applicationContext.filesDir, SNAPSHOT_DIR).apply { mkdirs() }

    private fun writeAtomically(target: File, content: String) {
        runCatching {
            target.parentFile?.mkdirs()
            val temporary = File(target.parentFile, "${target.name}.tmp")
            temporary.writeText(content, Charsets.UTF_8)
            if (!temporary.renameTo(target)) {
                temporary.copyTo(target, overwrite = true)
                temporary.delete()
            }
        }
    }
}

private fun JSONArray?.toIntList(): List<Int> {
    val array = this ?: return emptyList()
    return buildList { for (index in 0 until array.length()) if (!array.isNull(index)) add(array.optInt(index)) }
}

private fun JSONArray?.toNullableIntList(): List<Int?> {
    val array = this ?: return emptyList()
    return buildList {
        for (index in 0 until array.length()) {
            add(if (array.isNull(index)) null else array.optInt(index))
        }
    }
}

private fun JSONArray?.toStringList(): List<String> {
    val array = this ?: return emptyList()
    return buildList { for (index in 0 until array.length()) add(array.optString(index)) }
}

private fun JSONObject.optNullableInt(key: String): Int? =
    if (!has(key) || isNull(key)) null else optInt(key)

private fun JSONObject.optNullableString(key: String): String? =
    if (!has(key) || isNull(key)) null else optString(key).takeIf(String::isNotBlank)

private fun sha256(value: String): String =
    MessageDigest.getInstance("SHA-256")
        .digest(value.toByteArray(Charsets.UTF_8))
        .joinToString("") { byte -> "%02x".format(byte.toInt() and 0xff) }

/** Also used for result history: a saved draft alone must never count as accepted. */
internal fun encodeEssayChecks(checks: Map<String, EssayCheckState>): JSONObject = JSONObject().also { root ->
    checks.forEach { (id, state) ->
        root.put(id, JSONObject()
            .put("topicIndex", state.topicIndex ?: JSONObject.NULL)
            .put("acceptedText", state.acceptedText ?: JSONObject.NULL)
            .put("acceptedTopicIndex", state.acceptedTopicIndex ?: JSONObject.NULL))
    }
}

internal fun decodeEssayChecks(json: JSONObject?): Map<String, EssayCheckState> = buildMap {
    json?.let { root -> root.keys().forEach { id ->
        root.optJSONObject(id)?.let { value ->
            put(id, EssayCheckState(
                topicIndex = value.optNullableInt("topicIndex"),
                acceptedText = value.optNullableString("acceptedText"),
                acceptedTopicIndex = value.optNullableInt("acceptedTopicIndex"),
            ))
        }
    } }
}
