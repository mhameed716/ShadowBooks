package com.shadowbooks.data

/** Study PDFs are optional. Add them under app/src/main/assets/books/study/<folder>/. */
enum class StudyMaterialKind(val folder: String, val label: String) {
    Summary("summaries", "الملخصات"),
    Exam("exams", "الاختبارات"),
}

data class StudyMaterialFile(
    val bookNumber: Int,
    val kind: StudyMaterialKind,
    val assetPath: String,
    val title: String,
)

object StudyMaterialCatalog {
    /** Prefix 00 is a general Islamic resource shared by religious books in both sections. */
    const val GENERAL_ISLAMIC_NUMBER = 0

    private const val ROOT = "study"
    const val GOLDEN_ENGLISH_FOLDER = "13-المميز_الذهبي_في_اللغة_الإنجليزية"
    const val GOLDEN_ENGLISH_TITLE = "المميز الذهبي في اللغة الإنجليزية"
    const val GOLDEN_ENGLISH_PATH = "$ROOT/summaries/$GOLDEN_ENGLISH_FOLDER"

    /** Unit filenames start with a two-digit ordering prefix. */
    fun goldenEnglishUnits(fileNames: List<String>): List<StudyMaterialFile> =
        fileNames.mapNotNull { name ->
            val match = numberedPdf.matchEntire(name) ?: return@mapNotNull null
            val number = match.groupValues[1].toIntOrNull() ?: return@mapNotNull null
            if (number < 1) return@mapNotNull null
            StudyMaterialFile(13, StudyMaterialKind.Summary, "$GOLDEN_ENGLISH_PATH/$name", match.groupValues[2].replace('_', ' ')) to number
        }.sortedBy { it.second }.map { it.first }

    fun goldenEnglishGroup(units: List<StudyMaterialFile>): StudyMaterialFile? =
        if (units.isEmpty()) null else StudyMaterialFile(13, StudyMaterialKind.Summary, GOLDEN_ENGLISH_PATH, GOLDEN_ENGLISH_TITLE)

    /** The unit number of a golden-English file, from its name prefix. */
    fun goldenUnitNumber(assetPath: String): Int? {
        if (!assetPath.startsWith("$GOLDEN_ENGLISH_PATH/")) return null
        val name = assetPath.substringAfterLast('/')
        return Regex("^(\\d{1,2})[-_]").find(name)?.groupValues?.get(1)?.toIntOrNull()
    }
    private val islamicBookNumbers = setOf(2, 3, 4, 5)
    private val numberedPdf = Regex("^(\\d{1,2})[-_](.+)\\.pdf$", RegexOption.IGNORE_CASE)

    fun isIslamicBook(number: Int): Boolean = number in islamicBookNumbers

    fun belongsToIslamicGroup(number: Int): Boolean =
        number == GENERAL_ISLAMIC_NUMBER || isIslamicBook(number)

    /** Combine general Islamic PDFs (00) with faith, fiqh, hadith, and seerah (02–05); keep Quran (01) separate. */
    fun islamicGroupFiles(filesByBook: Map<Int, List<StudyMaterialFile>>): List<StudyMaterialFile> =
        filesByBook.filterKeys(::belongsToIslamicGroup)
            .values.flatten()
            .sortedWith(compareBy(StudyMaterialFile::bookNumber, StudyMaterialFile::title))

    private val arabicBookNumbers = setOf(6, 7, 8)

    fun isArabicBook(number: Int): Boolean = number in arabicBookNumbers

    /** Combine grammar, reading, literature, texts, and criticism (06–08) into one Arabic-language group. */
    fun arabicGroupFiles(filesByBook: Map<Int, List<StudyMaterialFile>>): List<StudyMaterialFile> =
        filesByBook.filterKeys(::isArabicBook)
            .values.flatten()
            .sortedWith(compareBy(StudyMaterialFile::bookNumber, StudyMaterialFile::title))

    /** Return the shared materials for the selected group's book, or only that book's files otherwise. */
    fun filesForBookOrGroup(
        number: Int,
        filesByBook: Map<Int, List<StudyMaterialFile>>,
    ): List<StudyMaterialFile> = when {
        isIslamicBook(number) -> islamicGroupFiles(filesByBook)
        isArabicBook(number) -> arabicGroupFiles(filesByBook)
        else -> filesByBook[number].orEmpty()
    }

    /** Canonical subject number storing shared Islamic automatic-quiz packs (الإيمان، الفقه، الحديث، السيرة). */
    const val ISLAMIC_EXAM_CANONICAL_NUMBER = 2

    /** Canonical subject number storing shared Arabic automatic-quiz packs (النحو، القراءة، الأدب والنصوص). */
    const val ARABIC_EXAM_CANONICAL_NUMBER = 6

    /**
     * Canonical subject number shared by automatic-quiz packs, in-progress drafts, and attempt history.
     * - Islamic branches (2..5) share canonical key 2 while keeping Quran (1) independent.
     * - Arabic branches (6..8) share canonical key 6.
     * - Every other subject uses its own book number.
     */
    fun automaticQuizGroupNumber(bookNumber: Int): Int = when {
        isIslamicBook(bookNumber) -> ISLAMIC_EXAM_CANONICAL_NUMBER
        isArabicBook(bookNumber) -> ARABIC_EXAM_CANONICAL_NUMBER
        else -> bookNumber
    }

    /** True when an automatic-exam pack belongs to the same subject or shared group as [bookNumber]. */
    fun matchesAutomaticQuizSubject(bookNumber: Int, packSubjectNumber: Int?): Boolean =
        packSubjectNumber != null &&
            automaticQuizGroupNumber(bookNumber) == automaticQuizGroupNumber(packSubjectNumber)

    /** Display title for a grouped automatic-quiz subject, or the book's own title otherwise. */
    fun automaticQuizGroupTitle(bookNumber: Int): String = when {
        isIslamicBook(bookNumber) -> "التربية الإسلامية"
        isArabicBook(bookNumber) -> "اللغة العربية"
        else -> BookCatalog.books.firstOrNull { it.number == bookNumber }?.title.orEmpty()
    }

    /** Advisory guide cards shown beside the subject exam cards; each holds a single file matched by its exact name (no numeric prefix). */
    const val MINISTRY_MODELS_GUIDE_NUMBER = 14
    const val MODEL_VS_QUESTION_BANK_NUMBER = 15
    const val MINISTRY_MODELS_GUIDE_FILE = "كيف_تستفيد_من_النماذج_الوزارية.pdf"
    const val MODEL_VS_QUESTION_BANK_FILE = "الفرق_بين_النموذج_وبنك_الأسئلة.pdf"
    private val guideFileNumbers = mapOf(
        MINISTRY_MODELS_GUIDE_FILE to MINISTRY_MODELS_GUIDE_NUMBER,
        MODEL_VS_QUESTION_BANK_FILE to MODEL_VS_QUESTION_BANK_NUMBER,
    )

    fun isGuideBook(number: Int): Boolean = number in guideFileNumbers.values

    /** Prefix 00 is a shared Islamic-education resource; other prefixes must match the catalogue. */
    fun fromAssetNames(kind: StudyMaterialKind, fileNames: List<String>): List<StudyMaterialFile> =
        fileNames.mapNotNull { name ->
            // Guide files are matched by their exact names, with no numeric prefix in the name.
            val guideNumber = if (kind == StudyMaterialKind.Exam) guideFileNumbers[name] else null
            if (guideNumber != null) {
                return@mapNotNull StudyMaterialFile(
                    guideNumber,
                    kind,
                    "$ROOT/${kind.folder}/$name",
                    name.substringBeforeLast('.').replace('_', ' '),
                )
            }
            val match = numberedPdf.matchEntire(name) ?: return@mapNotNull null
            val number = match.groupValues[1].toIntOrNull() ?: return@mapNotNull null
            val book = BookCatalog.books.firstOrNull { it.number == number }
            if (number != GENERAL_ISLAMIC_NUMBER && book == null) return@mapNotNull null
            val title = match.groupValues[2].replace('_', ' ').trim().ifBlank { book?.title ?: "الإسلامية" }
            StudyMaterialFile(
                bookNumber = number,
                kind = kind,
                assetPath = "$ROOT/${kind.folder}/$name",
                title = title,
            )
        }.sortedWith(compareBy(StudyMaterialFile::bookNumber, StudyMaterialFile::title))
}
