package com.shadowbooks.data

import android.content.Context
import org.json.JSONObject

/** Question types supported by the reviewed ministry-model data. */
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
)

data class ExamModel(
    val id: String,
    val title: String,
    val questions: List<ExamQuestion>,
    /** Null means the source did not specify a time limit. */
    val durationSeconds: Int?,
)

object ExamModelRepository {
    const val ASSET_PATH = "exams/quran_2026_models.json"

    fun loadApprovedModels(context: Context): List<ExamModel> {
        val json = context.assets.open(ASSET_PATH).bufferedReader(Charsets.UTF_8).use { it.readText() }
        return parseApprovedModels(json)
    }

    /** Parses only models explicitly approved for app delivery; empty future slots stay hidden. */
    fun parseApprovedModels(json: String): List<ExamModel> {
        val root = JSONObject(json)
        val models = root.optJSONArray("models") ?: error("Exam model list is missing")
        val approved = mutableListOf<ExamModel>()

        for (modelIndex in 0 until models.length()) {
            val modelObject = models.optJSONObject(modelIndex) ?: error("Invalid model at index $modelIndex")
            if (modelObject.optString("review_status") != "approved_for_app") continue
            if (modelObject.optString("app_delivery_status") != "bundled_asset") continue

            val questionsArray = modelObject.optJSONArray("questions") ?: continue
            if (questionsArray.length() == 0) continue
            val questions = (0 until questionsArray.length()).map { questionIndex ->
                val question = questionsArray.optJSONObject(questionIndex)
                    ?: error("Invalid question at index $questionIndex in ${modelObject.optString("id")}")
                parseQuestion(question)
            }
            require(questions.all { it.type == ExamQuestionType.WrittenResponse || it.correctOptionIndex != null }) {
                "An approved choice question is missing its answer key in ${modelObject.optString("id")}"
            }

            val duration = modelObject.optInt("duration_seconds", 0).takeIf { it > 0 }
            approved += ExamModel(
                id = modelObject.getString("id"),
                title = modelObject.getString("title"),
                questions = questions,
                durationSeconds = duration,
            )
        }
        return approved
    }

    private fun parseQuestion(question: JSONObject): ExamQuestion {
        require(question.optString("review_status") == "approved_for_app") {
            "Question ${question.optInt("number")} is not approved for app delivery"
        }
        val type = when (question.getString("type")) {
            "true_false" -> ExamQuestionType.TrueFalse
            "multiple_choice" -> ExamQuestionType.MultipleChoice
            "written_response" -> ExamQuestionType.WrittenResponse
            else -> error("Unsupported question type ${question.optString("type")}")
        }
        val optionsArray = question.optJSONArray("options")
        val options = if (optionsArray == null) {
            emptyList()
        } else {
            (0 until optionsArray.length()).map { optionIndex ->
                optionsArray.getJSONObject(optionIndex).getString("text")
            }
        }
        val correctOptionNumber = if (question.isNull("correct_option_number")) {
            null
        } else {
            question.getInt("correct_option_number")
        }
        val correctOptionIndex = correctOptionNumber?.let { number ->
            require(number in 1..options.size) {
                "Invalid answer key for question ${question.optInt("number")}: $number"
            }
            number - 1
        }

        when (type) {
            ExamQuestionType.TrueFalse -> require(options.size == 2 && correctOptionIndex != null)
            ExamQuestionType.MultipleChoice -> require(options.size >= 2 && correctOptionIndex != null)
            ExamQuestionType.WrittenResponse -> require(options.isEmpty() && correctOptionIndex == null)
        }

        return ExamQuestion(
            id = question.getString("id"),
            number = question.getInt("number"),
            type = type,
            text = question.getString("text"),
            options = options,
            correctOptionIndex = correctOptionIndex,
            points = if (question.isNull("points")) null else question.optInt("points"),
            explanation = question.optString("explanation").takeIf { it.isNotBlank() && it != "null" },
            bookPageForExplanation = if (question.isNull("book_page_for_explanation")) {
                null
            } else {
                question.optInt("book_page_for_explanation")
            },
        )
    }
}
