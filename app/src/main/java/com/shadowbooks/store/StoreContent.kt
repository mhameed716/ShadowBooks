package com.shadowbooks.store

import android.content.Context
import com.shadowbooks.BuildConfig
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.setValue
import java.io.File
import java.net.HttpURLConnection
import java.net.URL
import com.shadowbooks.data.Book
import com.shadowbooks.data.BookVolume
import com.shadowbooks.data.ExamModelRepository
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject

/**
 * One downloadable content file. [dest] is the destination decided on GitHub
 * (the store catalog): the relative path the file belongs at, e.g.
 * "books/mathematics.pdf", "books/study/exams/…pdf", or
 * "exams/09/chemistry-models.json". Downloaded bytes are filed under exactly
 * that destination in the app's private content directory; PDFs retain their
 * existing library/study paths and automatic-exam packs stay available offline.
 */
data class StoreEntry(
    val dest: String,
    val size: Long,
    val sha256: String,
    val rev: Int,
    /** Release asset name (pure ASCII, decided by the catalog). GitHub
     * rewrites uploaded names with Arabic/spaces into dotted ones, so the app
     * must ask for exactly this name and never derive one from [dest]. */
    val asset: String = "",
    /** ISO date (yyyy-MM-dd) the file first entered the catalog; the store
     * shows a red "New" badge for 14 days from it. Blank when unknown. */
    val added: String = "",
    /** Release asset name of the cover thumbnail (first-page render), if any. */
    val cover: String = "",
    /** Metadata used only by downloadable automatic-exam model packs. */
    val examSubjectNumber: Int? = null,
    val packTitle: String = "",
    val modelTitles: List<String> = emptyList(),
    /** Automatic-quiz section (chip) this pack belongs to, e.g. "t1_u1".
     * Blank for packs the catalog does not tag with a section; such packs
     * show only under the "الكل" chip. */
    val section: String = "",
    /** Arabic label of [section] as published in the catalog, e.g. "الوحدة الأولى". */
    val sectionLabel: String = "",
) {
    val fileName: String get() = dest.substringAfterLast('/')
    val isExamModel: Boolean get() = StoreContent.isExamModelDest(dest)
    val isBook: Boolean get() = dest.startsWith("books/") &&
        dest.endsWith(".pdf", ignoreCase = true) && !dest.startsWith("books/study/")
    val isStudy: Boolean get() = dest.startsWith("books/study/") &&
        dest.endsWith(".pdf", ignoreCase = true)
}

/**
 * One automatic-quiz section chip for a subject, as published in the
 * catalog's top-level "quizSections" map (keyed by subject number). The
 * first chip is always "all" / "الكل"; milestone chips (midterm/final exam)
 * carry [milestone] = true.
 */
data class QuizSection(
    val id: String,
    val label: String,
    val milestone: Boolean = false,
)

object StoreContent {
    private val EXAM_MODEL_DEST = Regex("^exams/(\\d{2})/([A-Za-z0-9][A-Za-z0-9._-]*\\.json)$")

    const val CATALOG_URL =
        "https://github.com/mhameed716/ShadowBooks/releases/download/store/catalog.json"
    private const val TRIAL_CATALOG_ASSET = "store/catalog.json"

    /** The one non-PDF content type accepted by the store: reviewed quiz-model packs. */
    fun isExamModelDest(dest: String): Boolean = EXAM_MODEL_DEST.matches(dest)

    fun examModelSubjectNumber(dest: String): Int? =
        EXAM_MODEL_DEST.matchEntire(dest)?.groupValues?.getOrNull(1)?.toIntOrNull()

    /** Strict allow-list shared by the catalog, downloaded shelf, trash, and library packs. */
    fun isSupportedDest(dest: String): Boolean {
        if (dest.isBlank() || dest.startsWith('/') || dest.contains('\\') || dest.contains("..")) {
            return false
        }
        val segments = dest.split('/')
        if (segments.any { it.isBlank() || it == "." || it == ".." }) return false
        val subjectNumber = examModelSubjectNumber(dest)
        return (isExamModelDest(dest) && subjectNumber != null && subjectNumber in 1..13) ||
            (dest.startsWith("books/") && dest.endsWith(".pdf", ignoreCase = true))
    }

    private fun bundledTrialCatalogText(context: Context): String =
        context.assets.open(TRIAL_CATALOG_ASSET).bufferedReader(Charsets.UTF_8).use { reader ->
            reader.readText()
        }

    private fun bundledTrialCatalog(context: Context): List<StoreEntry> =
        parseCatalog(bundledTrialCatalogText(context))

    /** Bumped whenever a file is installed or deleted, so lists can refresh. */
    var installedVersion by mutableIntStateOf(0)
        private set

    private const val REGISTRY_NAME = "installed.json"
    private var registryCache: MutableMap<String, Int>? = null

    fun contentRoot(context: Context): File = File(context.filesDir, "content")

    fun localFile(context: Context, dest: String): File = File(contentRoot(context), dest)

    fun isInstalled(context: Context, entry: StoreEntry): Boolean {
        val file = localFile(context, entry.dest)
        return (file.isFile && file.length() == entry.size) ||
            isBundled(context, entry.dest)
    }

    private val bundledListingCache = mutableMapOf<String, Set<String>>()

    /**
     * True when the file ships inside the APK itself at the same destination —
     * the two ministry-model guides in the light edition, and everything in
     * the complete edition. Such files open with no download at all.
     */
    fun isBundled(context: Context, dest: String): Boolean {
        val dir = dest.substringBeforeLast('/', "")
        if (dir.isEmpty()) return false
        val names = synchronized(bundledListingCache) {
            bundledListingCache.getOrPut(dir) {
                try {
                    context.assets.list(dir)?.toSet()
                } catch (e: Exception) {
                    null
                } ?: emptySet()
            }
        }
        return dest.substringAfterLast('/') in names
    }

    fun installedRev(context: Context, dest: String): Int =
        registry(context)[dest] ?: 0

    fun hasUpdate(context: Context, entry: StoreEntry): Boolean =
        isInstalled(context, entry) && installedRev(context, entry.dest) < entry.rev

    /** Names directly inside a downloaded content directory (mirrors AssetManager.list). */
    fun localFileNames(context: Context, destDir: String): List<String> =
        localFile(context, destDir).list()?.toList().orEmpty()

    fun isVolumeDownloaded(context: Context, fileName: String): Boolean =
        localFile(context, "books/$fileName").isFile

    fun isBookDownloaded(context: Context, book: Book): Boolean {
        val volumes = book.volumes.ifEmpty { listOf(BookVolume(book.title, book.fileName)) }
        return volumes.all { isVolumeDownloaded(context, it.fileName) }
    }

    fun downloadedBytes(context: Context): Long =
        contentRoot(context).walkTopDown()
            .filter {
                it.isFile && !it.name.endsWith(".part") &&
                    !it.name.endsWith(".parts") && !it.name.endsWith(".importing")
            }
            .sumOf { it.length() }

    /**
     * Every supported content file currently on disk, as catalog-shaped
     * entries. Files imported before a catalog is available have a blank SHA
     * and fall back to the install registry for revision information.
     */
    fun downloadedEntries(context: Context): List<StoreEntry> {
        val root = contentRoot(context)
        if (!root.isDirectory) return emptyList()
        val catalogByDest = cachedCatalog(context).associateBy(StoreEntry::dest)
        return root.walkTopDown()
            .filter {
                it.isFile && !it.name.endsWith(".part") &&
                    !it.name.endsWith(".parts") && !it.name.endsWith(".importing")
            }
            .map { it.relativeTo(root).invariantSeparatorsPath }
            .filter(::isSupportedDest)
            .sorted()
            .map { dest ->
                val catalogEntry = catalogByDest[dest]
                StoreEntry(
                    dest = dest,
                    size = localFile(context, dest).length(),
                    sha256 = "",
                    rev = installedRev(context, dest),
                    asset = catalogEntry?.asset.orEmpty(),
                    added = catalogEntry?.added.orEmpty(),
                    cover = catalogEntry?.cover.orEmpty(),
                    examSubjectNumber = examModelSubjectNumber(dest),
                    packTitle = catalogEntry?.packTitle?.takeIf { it.isNotBlank() }
                        ?: if (isExamModelDest(dest)) {
                            dest.substringAfterLast('/').removeSuffix(".json").replace('-', ' ').replace('_', ' ')
                        } else {
                            ""
                        },
                    modelTitles = catalogEntry?.modelTitles.orEmpty(),
                    section = catalogEntry?.section.orEmpty(),
                    sectionLabel = catalogEntry?.sectionLabel.orEmpty(),
                )
            }
            .toList()
    }

    internal fun markInstalled(context: Context, entry: StoreEntry) {
        val registry = registry(context)
        registry[entry.dest] = entry.rev
        saveRegistry(context, registry)
        installedVersion++
    }

    fun deleteLocal(context: Context, entry: StoreEntry) {
        localFile(context, entry.dest).delete()
        File(localFile(context, entry.dest).path + ".part").delete()
        File(localFile(context, entry.dest).path + ".parts").delete()
        detach(context, entry)
    }

    /** Unregisters a file (moved to the trash, say) without touching its bytes. */
    fun detach(context: Context, entry: StoreEntry) {
        val registry = registry(context)
        if (registry.remove(entry.dest) != null) saveRegistry(context, registry)
        StoreDownloader.forget(entry.dest)
        installedVersion++
    }

    /** A book is openable when every volume is downloaded or bundled in the APK. */
    fun isBookAvailable(context: Context, book: Book): Boolean {
        val volumes = book.volumes.ifEmpty { listOf(BookVolume(book.title, book.fileName)) }
        return volumes.all { volume ->
            isVolumeDownloaded(context, volume.fileName) ||
                isBundled(context, "books/${volume.fileName}")
        }
    }

    // ------------------------------------------------------------ catalog

    fun cachedCatalog(context: Context): List<StoreEntry> {
        if (BuildConfig.BUILD_TYPE == "trial") {
            return runCatching { bundledTrialCatalog(context) }.getOrDefault(emptyList())
        }
        val cache = catalogCacheFile(context)
        if (!cache.isFile) return emptyList()
        return try {
            parseCatalog(cache.readText(Charsets.UTF_8))
        } catch (e: Exception) {
            emptyList()
        }
    }

    /**
     * Automatic-quiz section chips per subject number, from the cached
     * catalog's top-level "quizSections" map. Empty when no catalog has
     * been cached yet (or the published catalog declares none).
     */
    fun cachedQuizSections(context: Context): Map<Int, List<QuizSection>> {
        val text = try {
            if (BuildConfig.BUILD_TYPE == "trial") {
                bundledTrialCatalogText(context)
            } else {
                val cache = catalogCacheFile(context)
                if (!cache.isFile) return emptyMap()
                cache.readText(Charsets.UTF_8)
            }
        } catch (e: Exception) {
            return emptyMap()
        }
        return try {
            parseQuizSections(text)
        } catch (e: Exception) {
            emptyMap()
        }
    }

    suspend fun refreshCatalog(context: Context): Result<List<StoreEntry>> =
        withContext(Dispatchers.IO) {
            if (BuildConfig.BUILD_TYPE == "trial") {
                return@withContext runCatching { bundledTrialCatalog(context) }
            }
            try {
                val text = fetchText(CATALOG_URL)
                val entries = parseCatalog(text)
                val cache = catalogCacheFile(context)
                cache.parentFile?.mkdirs()
                val temp = File(cache.path + ".tmp")
                temp.writeText(text, Charsets.UTF_8)
                if (!temp.renameTo(cache)) {
                    cache.writeText(text, Charsets.UTF_8)
                    temp.delete()
                }
                Result.success(entries)
            } catch (e: Exception) {
                Result.failure(e)
            }
        }

    fun parseCatalog(text: String): List<StoreEntry> {
        val root = JSONObject(text)
        val array: JSONArray = root.optJSONArray("entries") ?: JSONArray()
        return buildList {
            for (i in 0 until array.length()) {
                val item = array.optJSONObject(i) ?: continue
                val dest = item.optString("dest")
                val size = item.optLong("size", -1L)
                val sha = item.optString("sha256")
                val rev = item.optInt("rev", 1)
                val asset = item.optString("asset")
                val added = item.optString("added")
                val cover = item.optString("cover")
                if (size <= 0 || sha.length != 64 || !isSupportedDest(dest)) continue

                if (isExamModelDest(dest)) {
                    if (size > ExamModelRepository.MAX_DOWNLOAD_PACK_BYTES.toLong()) continue
                    val subjectNumber = when (val value = item.opt("subjectNumber")) {
                        is Int -> value
                        is Long -> value.takeIf { it in 1L..13L }?.toInt() ?: -1
                        else -> -1
                    }
                    val packTitle = (item.opt("packTitle") as? String)?.trim() ?: continue
                    val titlesArray = item.optJSONArray("modelTitles") ?: continue
                    val modelTitles = (0 until titlesArray.length()).mapNotNull { index ->
                        (titlesArray.opt(index) as? String)?.trim()?.takeIf { it.isNotEmpty() }
                    }
                    if (item.opt("contentType") != "exam_models" ||
                        subjectNumber != examModelSubjectNumber(dest) ||
                        packTitle.isEmpty() || modelTitles.isEmpty() ||
                        modelTitles.size != titlesArray.length()
                    ) {
                        continue
                    }
                    // The catalog tags some packs with their automatic-quiz
                    // section; keep it so a downloaded pack stays under its
                    // unit chip instead of falling back to "الكل".
                    val section = (item.opt("section") as? String)?.trim().orEmpty()
                    val sectionLabel = (item.opt("sectionLabel") as? String)?.trim().orEmpty()
                    add(
                        StoreEntry(
                            dest = dest,
                            size = size,
                            sha256 = sha,
                            rev = rev,
                            asset = asset,
                            added = added,
                            cover = cover,
                            examSubjectNumber = subjectNumber,
                            packTitle = packTitle,
                            modelTitles = modelTitles,
                            section = section,
                            sectionLabel = sectionLabel,
                        ),
                    )
                } else {
                    // Keep the existing PDF catalog contract unchanged.
                    add(StoreEntry(dest, size, sha, rev, asset, added, cover))
                }
            }
        }
    }

    /**
     * Parses the catalog's top-level "quizSections" map: subject number ->
     * ordered section chips. Malformed subjects/chips are skipped rather
     * than rejecting the whole catalog, so older catalogs without the map
     * (or without a given subject) simply yield no chips for that subject.
     */
    fun parseQuizSections(text: String): Map<Int, List<QuizSection>> {
        val root = JSONObject(text)
        val sectionsObject = root.optJSONObject("quizSections") ?: return emptyMap()
        val result = mutableMapOf<Int, List<QuizSection>>()
        val subjectKeys = sectionsObject.keys()
        while (subjectKeys.hasNext()) {
            val subjectNumber = subjectKeys.next().toIntOrNull() ?: continue
            val chipsArray = sectionsObject.optJSONArray(subjectNumber.toString()) ?: continue
            val chips = buildList {
                for (i in 0 until chipsArray.length()) {
                    val chip = chipsArray.optJSONObject(i) ?: continue
                    val id = (chip.opt("id") as? String)?.trim().orEmpty()
                    val label = (chip.opt("label") as? String)?.trim().orEmpty()
                    if (id.isEmpty() || label.isEmpty()) continue
                    add(
                        QuizSection(
                            id = id,
                            label = label,
                            milestone = chip.opt("milestone") == true,
                        ),
                    )
                }
            }
            if (chips.isNotEmpty()) result[subjectNumber] = chips
        }
        return result
    }

    /** GET with manual redirect handling (release URLs redirect to signed hosts). */
    private fun fetchText(initialUrl: String): String {
        var currentUrl = initialUrl
        for (redirect in 0 until 7) {
            val connection = URL(currentUrl).openConnection() as HttpURLConnection
            try {
                connection.instanceFollowRedirects = false
                connection.connectTimeout = 30_000
                connection.readTimeout = 30_000
                connection.setRequestProperty("User-Agent", "ShadowBooks-Store/1.0")
                val code = connection.responseCode
                if (code in intArrayOf(301, 302, 303, 307, 308)) {
                    val location = connection.getHeaderField("Location")
                    if (location.isNullOrBlank()) throw IllegalStateException("HTTP $code")
                    currentUrl = URL(URL(currentUrl), location).toString()
                    continue
                }
                if (code !in 200..299) throw IllegalStateException("HTTP $code")
                return connection.inputStream.bufferedReader(Charsets.UTF_8).use { it.readText() }
            } finally {
                connection.disconnect()
            }
        }
        throw IllegalStateException("Too many redirects")
    }

    private fun catalogCacheFile(context: Context): File =
        File(context.filesDir, "store/catalog.json")

    // ------------------------------------------------------------ registry

    @Synchronized
    private fun registry(context: Context): MutableMap<String, Int> {
        registryCache?.let { return it }
        val file = registryFile(context)
        val map = mutableMapOf<String, Int>()
        if (file.isFile) {
            try {
                val json = JSONObject(file.readText(Charsets.UTF_8))
                val keys = json.keys()
                while (keys.hasNext()) {
                    val key = keys.next()
                    map[key] = json.optInt(key, 0)
                }
            } catch (e: Exception) {
                // A corrupt registry only loses revision numbers; files remain.
            }
        }
        registryCache = map
        return map
    }

    @Synchronized
    private fun saveRegistry(context: Context, registry: Map<String, Int>) {
        try {
            val json = JSONObject()
            registry.forEach { (dest, rev) -> json.put(dest, rev) }
            val file = registryFile(context)
            file.parentFile?.mkdirs()
            file.writeText(json.toString(), Charsets.UTF_8)
        } catch (e: Exception) {
            // Non-fatal: revision tracking retries on the next install.
        }
    }

    private fun registryFile(context: Context): File =
        File(context.filesDir, "store/$REGISTRY_NAME")
}
