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
    /** Free composition: no reference-answer matching and no automatic language grade. */
    val essayRequirements: EssayRequirements? = null,
)

data class ExamModel(
    val id: String,
    val title: String,
    val questions: List<ExamQuestion>,
    /** Null means the source did not specify a time limit. */
    val durationSeconds: Int?,
    /** Optional academic year inherited from the approved model pack. */
    val academicYear: String? = null,
    /** Optional unit/term section key or free Arabic label (defaults to final_exam when blank). */
    val section: String? = null,
    /** Optional explicit Arabic display label for [section]. */
    val sectionLabel: String? = null,
)

/** One horizontal navigation pill above the academic-year bar on the automatic-quiz screen. */
data class QuizSectionTab(
    val id: String,
    val label: String,
    val isExamMilestone: Boolean = false,
)

/**
 * Default & extensible unit/term navigation strip shared across all automatic-quiz subjects.
 *
 * Every subject starts with the standard two-term academic strip:
 * الكل · الوحدة الأولى..الثالثة · اختبار نصف العام · الوحدة الأولى..الرابعة · اختبار آخر العام
 *
 * Any custom label published via a pack's `section` / `section_label` field or a subject entry
 * in `catalog.json` (`quizSections`) is added dynamically with no APK update needed.
 */
object QuizSections {
    const val ALL_ID = "all"
    const val MIDTERM_ID = "midterm"
    const val FINAL_EXAM_ID = "final_exam"

    val defaultTabs: List<QuizSectionTab> = listOf(
        QuizSectionTab(ALL_ID, "الكل"),
        QuizSectionTab("t1_u1", "الوحدة الأولى"),
        QuizSectionTab("t1_u2", "الوحدة الثانية"),
        QuizSectionTab("t1_u3", "الوحدة الثالثة"),
        QuizSectionTab(MIDTERM_ID, "اختبار نصف العام", isExamMilestone = true),
        QuizSectionTab("t2_u1", "الوحدة الأولى"),
        QuizSectionTab("t2_u2", "الوحدة الثانية"),
        QuizSectionTab("t2_u3", "الوحدة الثالثة"),
        QuizSectionTab("t2_u4", "الوحدة الرابعة"),
        QuizSectionTab(FINAL_EXAM_ID, "اختبار آخر العام", isExamMilestone = true),
    )

    fun looksLikeMilestone(label: String): Boolean {
        val trimmed = label.trim()
        return trimmed.contains("نصف العام") ||
            trimmed.contains("نصف السنة") ||
            trimmed.contains("آخر العام") ||
            trimmed.contains("اخر العام") ||
            trimmed.contains("نهاية العام") ||
            trimmed.contains("وزاري")
    }

    /** Parses an array of strings or `{id, label, milestone}` objects into unique [QuizSectionTab]s. */
    fun parseSectionArray(array: JSONArray): List<QuizSectionTab> {
        val usedIds = mutableSetOf<String>()
        val result = mutableListOf<QuizSectionTab>()
        for (i in 0 until array.length()) {
            val raw = array.opt(i) ?: continue
            val (rawId, rawLabel, explicitMilestone) = when (raw) {
                is String -> Triple("", raw.trim(), null)
                is JSONObject -> {
                    val label = raw.optString("label").trim().ifBlank { raw.optString("title").trim() }
                    val id = raw.optString("id").trim()
                    val milestone = if (raw.has("milestone") && !raw.isNull("milestone")) {
                        raw.optBoolean("milestone")
                    } else {
                        null
                    }
                    Triple(id, label, milestone)
                }
                else -> continue
            }
            if (rawLabel.isEmpty()) continue
            val baseId = rawId.ifBlank {
                when (rawLabel) {
                    "الكل" -> ALL_ID
                    "اختبار نصف العام" -> MIDTERM_ID
                    "اختبار آخر العام", "اختبار اخر العام" -> FINAL_EXAM_ID
                    else -> "sec_$i"
                }
            }
            var uniqueId = baseId
            var suffix = 2
            while (!usedIds.add(uniqueId)) {
                uniqueId = "${baseId}_$suffix"
                suffix++
            }
            result += QuizSectionTab(
                id = uniqueId,
                label = rawLabel,
                isExamMilestone = explicitMilestone ?: looksLikeMilestone(rawLabel),
            )
        }
        return ensureAllFirst(result)
    }

    /** Builds the final ordered list of tabs, appending any free-text section labels from models/packs. */
    fun resolveTabs(
        configuredTabs: List<QuizSectionTab>?,
        itemSections: List<Pair<String?, String?>>,
    ): List<QuizSectionTab> {
        val base = if (!configuredTabs.isNullOrEmpty()) {
            ensureAllFirst(configuredTabs)
        } else {
            defaultTabs
        }
        val tabs = base.toMutableList()
        val labelCounts = tabs.groupingBy { it.label.trim() }.eachCount().toMutableMap()

        for ((rawSection, rawLabel) in itemSections) {
            val key = rawSection?.trim().orEmpty()
            val label = rawLabel?.trim().orEmpty()
            if (key.isEmpty() && label.isEmpty()) continue
            if (key == ALL_ID) continue
            val matchedById = key.isNotEmpty() && tabs.any { it.id == key }
            if (matchedById) continue
            val candidateLabel = label.ifEmpty { key }
            val matchedUniqueLabel = (key.isEmpty() || key == candidateLabel) && (labelCounts[candidateLabel] == 1)
            if (matchedUniqueLabel) continue

            val customId = key.ifEmpty { "label:$candidateLabel" }
            if (tabs.any { it.id == customId }) continue
            val customTab = QuizSectionTab(
                id = customId,
                label = candidateLabel,
                isExamMilestone = looksLikeMilestone(candidateLabel),
            )
            val finalIdx = tabs.indexOfLast { it.id == FINAL_EXAM_ID }
            if (finalIdx > 0) {
                tabs.add(finalIdx, customTab)
            } else {
                tabs.add(customTab)
            }
            labelCounts[candidateLabel] = (labelCounts[candidateLabel] ?: 0) + 1
        }
        return tabs
    }

    /** Maps a model or downloadable pack to its owning tab ID (untagged packs belong to final_exam). */
    fun resolveItemSectionId(
        rawSection: String?,
        rawLabel: String?,
        tabs: List<QuizSectionTab>,
    ): String {
        val key = rawSection?.trim().orEmpty()
        val label = rawLabel?.trim().orEmpty()
        if (key.isEmpty() && label.isEmpty()) {
            return if (tabs.any { it.id == FINAL_EXAM_ID }) FINAL_EXAM_ID else ALL_ID
        }
        if (key.isNotEmpty()) {
            tabs.firstOrNull { it.id == key }?.let { return it.id }
        }
        val candidateLabel = label.ifEmpty { key }
        val matchingLabels = tabs.filter { it.label.trim() == candidateLabel }
        if (matchingLabels.size == 1) return matchingLabels.first().id
        val fallbackId = key.ifEmpty { "label:$candidateLabel" }
        return tabs.firstOrNull { it.id == fallbackId }?.id
            ?: if (tabs.any { it.id == FINAL_EXAM_ID }) FINAL_EXAM_ID else ALL_ID
    }

    private fun ensureAllFirst(items: List<QuizSectionTab>): List<QuizSectionTab> {
        if (items.isEmpty()) return defaultTabs
        val withoutAll = items.filterNot { it.id == ALL_ID || it.label == "الكل" }
        val existingAll = items.firstOrNull { it.id == ALL_ID || it.label == "الكل" }
            ?.copy(id = ALL_ID)
            ?: QuizSectionTab(ALL_ID, "الكل")
        return listOf(existingAll) + withoutAll
    }
}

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
            defaultSection = root.optString("section").trim().takeIf(String::isNotEmpty),
            defaultSectionLabel = root.optString("section_label").trim().takeIf(String::isNotEmpty),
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
            defaultSection = root.optString("section").trim().takeIf(String::isNotEmpty),
            defaultSectionLabel = root.optString("section_label").trim().takeIf(String::isNotEmpty),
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
        defaultSection: String? = null,
        defaultSectionLabel: String? = null,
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
                section = modelObject.optString("section").trim()
                    .takeIf(String::isNotEmpty) ?: defaultSection,
                sectionLabel = modelObject.optString("section_label").trim()
                    .takeIf(String::isNotEmpty) ?: defaultSectionLabel,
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
        val essayObject = question.optJSONObject("essay_requirements")
        require(!question.has("essay_requirements") || essayObject != null) { "Invalid essay requirements" }
        val essayRequirements = if (essayObject != null) {
            require(type == ExamQuestionType.WrittenResponse) { "Essay requirements require a written question" }
            val minLines = essayObject.requiredInt("min_lines")
            val topics = essayObject.getJSONArray("topics")
            require(minLines in 1..100 && topics.length() == 2) { "Invalid essay rubric" }
            require(essayObject.optString("review_mode") == "formal_requirements_only") { "Unsupported essay review mode" }
            EssayRequirements(minLines, (0 until topics.length()).map { index ->
                val topic = topics.get(index)
                require(topic is String && topic.isNotBlank()) { "Invalid essay topic" }
                topic.trim()
            })
        } else if (type == ExamQuestionType.WrittenResponse) {
            legacyArabicEssayRequirements(questionId, text)
        } else null
        return ExamQuestion(
            id = questionId,
            number = number,
            type = type,
            text = text,
            options = options,
            correctOptionIndex = correctOptionIndex,
            points = question.optionalInt("points"),
            explanation = if (essayRequirements == null) explanation else null,
            bookPageForExplanation = question.optionalInt("book_page_for_explanation"),
            imageMimeType = imageMimeType,
            imageDataBase64 = imageDataBase64,
            modelAnswerText = if (essayRequirements == null) modelAnswerText else null,
            essayRequirements = essayRequirements,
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
