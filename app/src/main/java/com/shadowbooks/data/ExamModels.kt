package com.shadowbooks.data

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject

/** Length of every automatic exam model: 3 hours. */
const val DEFAULT_EXAM_DURATION_SECONDS = 3 * 60 * 60

/** Question types supported by reviewed automatic-exam model data. */
enum class ExamQuestionType {
    TrueFalse,
    MultipleChoice,
    WrittenResponse,
}

data class ExamQuestion(
    val id: String,
    val number: Int,
    val type: ExamQuestionType,
    val text: String,
    val options: List<String>,
    /** Zero-based option index, or null when the source has no automatic answer key. */
    val correctOptionIndex: Int?,
    val points: Int?,
    val explanation: String?,
    val bookPageForExplanation: Int?,
    /** Optional inline image, embedded in a downloadable pack as Base64. */
    val imageMimeType: String? = null,
    val imageDataBase64: String? = null,
    /** Model answer for a written question; the student's text is checked against it. */
    val modelAnswerText: String? = null,
)

data class ExamModel(
    val id: String,
    val title: String,
    val questions: List<ExamQuestion>,
    /** Null means the source did not specify a time limit. */
    val durationSeconds: Int?,
    /** Optional academic year inherited from the approved model pack. */
    val academicYear: String? = null,
)

data class ExamModelPack(
    val subjectNumber: Int,
    val title: String,
    val models: List<ExamModel>,
)

object ExamModelRepository {
    const val ASSET_PATH = "exams/quran_2026_models.json"
    const val DOWNLOAD_PACK_KIND = "shadowbooks_exam_models"
    const val DOWNLOAD_PACK_SCHEMA_VERSION = 1
    const val MAX_DOWNLOAD_PACK_BYTES = 10 * 1024 * 1024
    private const val MAX_QUESTION_IMAGE_BYTES = 2 * 1024 * 1024
    private const val MAX_QUESTION_IMAGE_BASE64_CHARS = 2_796_204
    private val BASE64_PATTERN = Regex(
        "(?:[A-Za-z0-9+/]{4})*(?:[A-Za-z0-9+/]{2}==|[A-Za-z0-9+/]{3}=)?",
    )

    fun loadApprovedModels(context: Context): List<ExamModel> {
        val json = context.assets.open(ASSET_PATH).bufferedReader(Charsets.UTF_8).use { it.readText() }
        return parseApprovedModels(json)
    }

    /** Parses only models explicitly approved and shipped in the application assets. */
    fun parseApprovedModels(json: String): List<ExamModel> {
        val root = JSONObject(json)
        val models = root.optJSONArray("models") ?: error("Exam model list is missing")
        return parseModels(
            models,
            deliveryStatus = "bundled_asset",
            defaultAcademicYear = root.optString("year").takeIf(String::isNotBlank),
        )
    }

    /**
     * Parses a catalog-downloaded JSON pack. Packs are separate from the
     * bundled Quran asset and are accepted only for the subject named by the
     * store destination, with models explicitly reviewed for store delivery.
     */
    fun parseDownloadedModelPack(
        json: String,
        expectedSubjectNumber: Int? = null,
    ): ExamModelPack {
        require(json.toByteArray(Charsets.UTF_8).size <= MAX_DOWNLOAD_PACK_BYTES) {
            "Automatic-exam pack is too large"
        }
        val root = JSONObject(json)
        require(root.optString("kind") == DOWNLOAD_PACK_KIND) {
            "Unsupported automatic-exam pack kind"
        }
        require(root.requiredInt("schema_version") == DOWNLOAD_PACK_SCHEMA_VERSION) {
            "Unsupported automatic-exam pack schema"
        }
        val subjectNumber = root.requiredInt("subject_number")
        require(BookCatalog.books.any { it.number == subjectNumber }) {
            "Unknown subject number in automatic-exam pack: $subjectNumber"
        }
        require(expectedSubjectNumber == null || expectedSubjectNumber == subjectNumber) {
            "Automatic-exam pack subject does not match its store destination"
        }
        val title = root.requiredText("title", "Automatic-exam pack title is missing").trim()
        val models = root.optJSONArray("models") ?: error("Exam model list is missing")
        val approved = parseModels(
            models,
            deliveryStatus = "store_asset",
            rejectUnexpectedDelivery = true,
            defaultAcademicYear = root.optString("year").takeIf(String::isNotBlank),
        )
        require(approved.isNotEmpty()) { "Automatic-exam pack contains no approved models" }
        require(approved.map(ExamModel::id).distinct().size == approved.size) {
            "Automatic-exam model IDs must be unique within a pack"
        }
        return ExamModelPack(subjectNumber, title, approved)
    }

    /** Empty future slots and models for other delivery channels remain hidden. */
    private fun parseModels(
        models: JSONArray,
        deliveryStatus: String,
        rejectUnexpectedDelivery: Boolean = false,
        defaultAcademicYear: String? = null,
    ): List<ExamModel> {
        val approved = mutableListOf<ExamModel>()
        for (modelIndex in 0 until models.length()) {
            val modelObject = models.optJSONObject(modelIndex)
                ?: error("Invalid model at index $modelIndex")
            if (modelObject.optString("review_status") != "approved_for_app") continue
            if (modelObject.optString("app_delivery_status") != deliveryStatus) {
                require(!rejectUnexpectedDelivery) {
                    "Approved model ${modelObject.optString("id")} is not marked for $deliveryStatus delivery"
                }
                continue
            }

            val questionsArray = modelObject.optJSONArray("questions")
            if (questionsArray == null || questionsArray.length() == 0) {
                require(!rejectUnexpectedDelivery) {
                    "Approved model ${modelObject.optString("id")} must contain questions"
                }
                continue
            }
            val questions = (0 until questionsArray.length()).map { questionIndex ->
                val question = questionsArray.optJSONObject(questionIndex)
                    ?: error("Invalid question at index $questionIndex in ${modelObject.optString("id")}")
                parseQuestion(question)
            }
            require(questions.all { it.type == ExamQuestionType.WrittenResponse || it.correctOptionIndex != null }) {
                "An approved choice question is missing its answer key in ${modelObject.optString("id")}"
            }
            val questionIds = mutableSetOf<String>()
            val questionNumbers = mutableSetOf<Int>()
            for (question in questions) {
                require(questionIds.add(question.id.trim()) && questionNumbers.add(question.number)) {
                    "Question IDs and numbers must be unique in ${modelObject.optString("id")}"
                }
            }

            val id = modelObject.requiredText("id", "An approved model is missing its ID").trim()
            val title = modelObject.requiredText("title", "An approved model is missing its title").trim()
            // Every automatic exam model lasts 3 hours unless a pack states otherwise.
            val duration = modelObject.optionalInt("duration_seconds") ?: DEFAULT_EXAM_DURATION_SECONDS
            require(duration == null || duration > 0) {
                "Invalid duration_seconds for $id"
            }
            approved += ExamModel(
                id = id,
                title = title,
                questions = questions,
                durationSeconds = duration,
                academicYear = modelObject.optString("academic_year")
                    .takeIf(String::isNotBlank) ?: defaultAcademicYear,
            )
        }
        return approved
    }

    private fun parseQuestion(question: JSONObject): ExamQuestion {
        val number = question.requiredInt("number")
        require(number > 0) { "Question number must be positive" }
        require(question.optString("review_status") == "approved_for_app") {
            "Question $number is not approved for app delivery"
        }
        val typeName = question.requiredText("type", "Question $number has no type")
        val type = when (typeName) {
            "true_false" -> ExamQuestionType.TrueFalse
            "multiple_choice" -> ExamQuestionType.MultipleChoice
            "written_response" -> ExamQuestionType.WrittenResponse
            else -> error("Unsupported question type $typeName")
        }
        val optionsArray = if (!question.has("options")) {
            null
        } else {
            question.optJSONArray("options") ?: error("Invalid options in question $number")
        }
        val options = if (optionsArray == null) {
            emptyList()
        } else {
            (0 until optionsArray.length()).map { optionIndex ->
                val option = optionsArray.optJSONObject(optionIndex)
                    ?: error("Invalid option $optionIndex in question $number")
                option.requiredText("text", "Option text is missing in question $number")
            }
        }
        val questionId = question.requiredText("id", "Question $number has no ID").trim()
        val text = question.requiredText("text", "Question $number has no text")
        val correctOptionNumber = question.optionalInt("correct_option_number")
        val correctOptionIndex = correctOptionNumber?.let { answerNumber ->
            require(answerNumber in 1..options.size) {
                "Invalid answer key for question $number: $answerNumber"
            }
            answerNumber - 1
        }

        when (type) {
            ExamQuestionType.TrueFalse -> require(options.size == 2 && correctOptionIndex != null)
            ExamQuestionType.MultipleChoice -> require(options.size >= 2 && correctOptionIndex != null)
            ExamQuestionType.WrittenResponse -> require(
                options.isEmpty() && correctOptionIndex == null &&
                    (!question.has("correct_answer_text") || question.isNull("correct_answer_text")),
            )
        }

        val explanationValue = question.opt("explanation")
        val explanation = when {
            explanationValue == null || question.isNull("explanation") -> null
            explanationValue is String -> explanationValue.takeIf { it.isNotBlank() }
            else -> error("Invalid explanation in question $number")
        }
        val imageMimeType = question.optionalText("image_mime_type")
        val imageDataBase64 = question.optionalText("image_data_base64")
        require((imageMimeType == null) == (imageDataBase64 == null)) {
            "Question $number must provide both image_mime_type and image_data_base64"
        }
        if (imageDataBase64 != null) {
            require(imageMimeType == "image/png" || imageMimeType == "image/jpeg") {
                "Unsupported image MIME type in question $number"
            }
            val signatureMatches = when (imageMimeType) {
                "image/png" -> imageDataBase64.startsWith("iVBORw0KGgo")
                "image/jpeg" -> imageDataBase64.startsWith("/9j/")
                else -> false
            }
            val paddingBytes = when {
                imageDataBase64.endsWith("==") -> 2
                imageDataBase64.endsWith("=") -> 1
                else -> 0
            }
            val decodedImageBytes = (imageDataBase64.length / 4) * 3 - paddingBytes
            require(
                imageDataBase64.length <= MAX_QUESTION_IMAGE_BASE64_CHARS &&
                    decodedImageBytes <= MAX_QUESTION_IMAGE_BYTES &&
                    imageDataBase64.length % 4 == 0 &&
                    BASE64_PATTERN.matches(imageDataBase64) && signatureMatches,
            ) {
                "Invalid or oversized image data in question $number"
            }
        }
        val modelAnswerText = question.optionalText("model_answer_text")
        require(modelAnswerText == null || type == ExamQuestionType.WrittenResponse) {
            "Model answer is only allowed for written questions (question $number)"
        }
        return ExamQuestion(
            id = questionId,
            number = number,
            type = type,
            text = text,
            options = options,
            correctOptionIndex = correctOptionIndex,
            points = question.optionalInt("points"),
            explanation = explanation,
            bookPageForExplanation = question.optionalInt("book_page_for_explanation"),
            imageMimeType = imageMimeType,
            imageDataBase64 = imageDataBase64,
            modelAnswerText = modelAnswerText,
        )
    }

    private fun JSONObject.optionalText(key: String): String? {
        if (!has(key) || isNull(key)) return null
        val value = opt(key)
        require(value is String && value.isNotBlank()) { "$key must be non-empty text" }
        return value.trim()
    }

    private fun JSONObject.requiredText(key: String, errorMessage: String): String {
        val value = opt(key)
        require(value is String && value.isNotBlank()) { errorMessage }
        return value
    }

    private fun JSONObject.requiredInt(key: String): Int =
        optionalInt(key) ?: error("$key must be an integer")

    private fun JSONObject.optionalInt(key: String): Int? {
        if (!has(key) || isNull(key)) return null
        return when (val value = opt(key)) {
            is Int -> value
            is Long -> value.takeIf { it in Int.MIN_VALUE.toLong()..Int.MAX_VALUE.toLong() }?.toInt()
            else -> null
        } ?: error("$key must be an integer")
    }
}
