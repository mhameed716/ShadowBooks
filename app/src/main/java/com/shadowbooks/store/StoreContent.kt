package com.shadowbooks.store

import android.content.Context
import com.shadowbooks.BuildConfig
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.setValue
import java.io.File
import java.net.HttpURLConnection
import java.net.URL
import java.security.MessageDigest
import java.util.Locale
import com.shadowbooks.data.Book
import com.shadowbooks.data.BookCatalog
import com.shadowbooks.data.BookVolume
import com.shadowbooks.data.ExamModelRepository
import com.shadowbooks.data.QuizSectionTab
import com.shadowbooks.data.QuizSections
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
    /** Release asset name of the publisher-controlled store thumbnail, if any. */
    val cover: String = "",
    /** Published thumbnail metadata used to validate and version its local cache. */
    val coverSize: Long = 0L,
    val coverSha256: String = "",
    /** Metadata used only by downloadable automatic-exam model packs. */
    val examSubjectNumber: Int? = null,
    val packTitle: String = "",
    val modelTitles: List<String> = emptyList(),
    /** Optional unit/term key or free label for automatic-exam filtering (blank → final_exam). */
    val section: String = "",
    val sectionLabel: String = "",
    /** Display label used only by downloadable alarm sounds (`audio/alarms/...`). */
    val soundTitle: String = "",
    /**
     * Kept so an older catalog that still carries these keys parses cleanly. The
     * narration itself was removed at the reviewer's request; nothing reads them.
     */
    val audioTitle: String = "",
    val audioBook: String = "",
    val audioDurationMs: Long = 0L,
) {
    val fileName: String get() = dest.substringAfterLast('/')
    val isExamModel: Boolean get() = StoreContent.isExamModelDest(dest)
    val isAlarmSound: Boolean get() = StoreContent.isAlarmSoundDest(dest)
    val isBook: Boolean get() = dest.startsWith("books/") &&
        dest.endsWith(".pdf", ignoreCase = true) && !dest.startsWith("books/study/")
    val isStudy: Boolean get() = dest.startsWith("books/study/") &&
        dest.endsWith(".pdf", ignoreCase = true)
}

object StoreContent {
    private val SHA256_HEX = Regex("^[0-9a-f]{64}$")
    private val EXAM_MODEL_DEST = Regex("^exams/(\\d{2})/([A-Za-z0-9][A-Za-z0-9._-]*\\.json)$")
    private val ALARM_SOUND_EXTENSIONS = setOf("mp3", "m4a", "ogg", "wav")
    const val MAX_ALARM_SOUND_BYTES = 25L * 1024L * 1024L
    /** A whole narrated book in one MP3: two hours of speech at 32 kbit/s. */

    const val CATALOG_URL =
        "https://github.com/mhameed716/ShadowBooks/releases/download/store/catalog.json"
    private fun versionedCatalogUrl(): String =
        "$CATALOG_URL?app_version=${BuildConfig.VERSION_CODE}&cache_bust=${System.currentTimeMillis()}"
    private const val TRIAL_CATALOG_ASSET = "store/catalog.json"

    /** Reviewed automatic quiz-model packs (`exams/XX/<name>.json`). */
    fun isExamModelDest(dest: String): Boolean = EXAM_MODEL_DEST.matches(dest)

    /** Extensible downloadable alarm sounds (`audio/alarms/<name>.<mp3|m4a|ogg|wav>`). */
    fun isAlarmSoundDest(dest: String): Boolean {
        if (!dest.startsWith("audio/alarms/") || dest.startsWith('/') || dest.contains('\\') || dest.contains("..")) {
            return false
        }
        val segments = dest.split('/')
        if (segments.size != 3) return false
        val name = segments[2]
        if (name.isBlank() || name.startsWith('.') || name == "." || name == "..") return false
        val ext = name.substringAfterLast('.', "").lowercase(Locale.US)
        return ext in ALARM_SOUND_EXTENSIONS
    }

    fun defaultAlarmSoundTitle(dest: String): String =
        dest.substringAfterLast('/')
            .substringBeforeLast('.')
            .replace('_', ' ')
            .replace('-', ' ')
            .replace(Regex("\\s+"), " ")
            .trim()
            .ifBlank { dest.substringAfterLast('/') }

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
            isAlarmSoundDest(dest) ||
            (dest.startsWith("books/") && dest.endsWith(".pdf", ignoreCase = true))
    }

    private fun bundledTrialCatalog(context: Context): List<StoreEntry> =
        context.assets.open(TRIAL_CATALOG_ASSET).bufferedReader(Charsets.UTF_8).use { reader ->
            parseCatalog(reader.readText())
        }

    /** Bumped whenever a file is installed or deleted, so lists can refresh. */
    var installedVersion by mutableIntStateOf(0)
        private set

    private data class InstalledRecord(val rev: Int, val sha256: String = "")

    private const val REGISTRY_NAME = "installed.json"
    private var registryCache: MutableMap<String, InstalledRecord>? = null

    fun contentRoot(context: Context): File = File(context.filesDir, "content")

    fun localFile(context: Context, dest: String): File = File(contentRoot(context), dest)

    fun hasLocalFile(context: Context, dest: String): Boolean = localFile(context, dest).isFile

    fun hasLocalOrBundled(context: Context, entry: StoreEntry): Boolean =
        localFile(context, entry.dest).isFile || isBundled(context, entry.dest)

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

    @Synchronized
    fun installedRev(context: Context, dest: String): Int =
        registry(context)[dest]?.rev ?: 0

    @Synchronized
    fun installedSha256(context: Context, dest: String): String =
        registry(context)[dest]?.sha256.orEmpty()

    /** Pure update check so revision, size, and content digest mismatches are testable offline. */
    internal fun needsUpdate(
        localExists: Boolean,
        localSize: Long,
        installedRev: Int,
        installedSha256: String,
        catalogSize: Long,
        catalogRev: Int,
        catalogSha256: String,
    ): Boolean {
        if (!localExists) return false
        if (catalogRev > 0 && installedRev < catalogRev) return true
        if (catalogSize > 0L && localSize != catalogSize) return true
        if (catalogSha256.isNotBlank() &&
            installedSha256.isNotBlank() &&
            !installedSha256.equals(catalogSha256, ignoreCase = true)
        ) {
            return true
        }
        return false
    }

    /**
     * True when a locally downloaded copy exists and differs from the catalog entry
     * by revision, byte size, or recorded SHA-256 digest.
     */
    fun hasUpdate(context: Context, entry: StoreEntry): Boolean {
        val file = localFile(context, entry.dest)
        val exists = file.isFile
        return needsUpdate(
            localExists = exists,
            localSize = if (exists) file.length() else 0L,
            installedRev = installedRev(context, entry.dest),
            installedSha256 = installedSha256(context, entry.dest),
            catalogSize = entry.size,
            catalogRev = entry.rev,
            catalogSha256 = entry.sha256,
        )
    }

    internal fun sha256Hex(file: File): String {
        val digest = MessageDigest.getInstance("SHA-256")
        file.inputStream().use { input ->
            val buffer = ByteArray(64 * 1024)
            while (true) {
                val read = input.read(buffer)
                if (read <= 0) break
                digest.update(buffer, 0, read)
            }
        }
        val out = StringBuilder(64)
        for (b in digest.digest()) out.append("%02x".format(Locale.US, b.toInt() and 0xff))
        return out.toString()
    }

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
    /**
     * Files left on a phone by an older build that this build no longer knows.
     * The narration audio was removed at the reviewer's request; a device that
     * upgraded still has it in filesDir, and it is listed nowhere.
     */
    private fun isRetiredDest(dest: String): Boolean = dest.startsWith("audio/narration/")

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
            .filter { isSupportedDest(it) && !isRetiredDest(it) }
            .sorted()
            .map { dest ->
                val catalogEntry = catalogByDest[dest]
                StoreEntry(
                    dest = dest,
                    size = localFile(context, dest).length(),
                    sha256 = installedSha256(context, dest),
                    rev = installedRev(context, dest),
                    asset = catalogEntry?.asset.orEmpty(),
                    added = catalogEntry?.added.orEmpty(),
                    cover = catalogEntry?.cover.orEmpty(),
                    coverSize = catalogEntry?.coverSize ?: 0L,
                    coverSha256 = catalogEntry?.coverSha256.orEmpty(),
                    examSubjectNumber = examModelSubjectNumber(dest),
                    packTitle = catalogEntry?.packTitle?.takeIf { it.isNotBlank() }
                        ?: if (isExamModelDest(dest)) {
                            dest.substringAfterLast('/').removeSuffix(".json").replace('-', ' ').replace('_', ' ')
                        } else {
                            ""
                        },
                    modelTitles = catalogEntry?.modelTitles.orEmpty(),
                    soundTitle = catalogEntry?.soundTitle?.takeIf { it.isNotBlank() }
                        ?: if (isAlarmSoundDest(dest)) defaultAlarmSoundTitle(dest) else "",
                    audioTitle = catalogEntry?.audioTitle.orEmpty(),
                    audioBook = catalogEntry?.audioBook.orEmpty(),
                    audioDurationMs = catalogEntry?.audioDurationMs ?: 0L,
                )
            }
            .toList()
    }

    @Synchronized
    internal fun markInstalled(context: Context, entry: StoreEntry) {
        val registry = registry(context)
        registry[entry.dest] = InstalledRecord(
            rev = entry.rev.coerceAtLeast(0),
            sha256 = entry.sha256.trim().lowercase(Locale.US),
        )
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
    @Synchronized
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

    /** Optional per-subject custom unit/term navigation strip embedded in `catalog.json`. */
    fun cachedQuizSections(context: Context, subjectGroupNumber: Int): List<QuizSectionTab>? {
        val text = if (BuildConfig.BUILD_TYPE == "trial") {
            runCatching {
                context.assets.open(TRIAL_CATALOG_ASSET).bufferedReader(Charsets.UTF_8).use { it.readText() }
            }.getOrNull()
        } else {
            val cache = catalogCacheFile(context)
            if (cache.isFile) runCatching { cache.readText(Charsets.UTF_8) }.getOrNull() else null
        } ?: return null
        val parsed = runCatching { parseQuizSections(text) }.getOrDefault(emptyMap())
        return parsed[subjectGroupNumber.toString()] ?: parsed["default"]
    }

    fun parseQuizSections(text: String): Map<String, List<QuizSectionTab>> {
        val root = JSONObject(text)
        val obj = root.optJSONObject("quizSections") ?: return emptyMap()
        val result = linkedMapOf<String, List<QuizSectionTab>>()
        val keys = obj.keys()
        while (keys.hasNext()) {
            val rawKey = keys.next()
            val arr = obj.optJSONArray(rawKey) ?: continue
            val tabs = QuizSections.parseSectionArray(arr)
            if (tabs.isNotEmpty()) {
                val normalizedKey = rawKey.trim().let { k ->
                    k.toIntOrNull()?.toString() ?: k
                }
                result[normalizedKey] = tabs
            }
        }
        return result
    }

    suspend fun refreshCatalog(context: Context): Result<List<StoreEntry>> =
        withContext(Dispatchers.IO) {
            if (BuildConfig.BUILD_TYPE == "trial") {
                return@withContext runCatching { bundledTrialCatalog(context) }
            }
            try {
                val text = fetchText(versionedCatalogUrl())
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
                val coverSize = item.optLong("coverSize", 0L).coerceAtLeast(0L)
                val rawCoverSha256 = item.optString("coverSha256").trim().lowercase(Locale.US)
                val coverSha256 = rawCoverSha256.takeIf(SHA256_HEX::matches).orEmpty()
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
                    val section = (item.opt("section") as? String)?.trim().orEmpty()
                    val sectionLabel = (item.opt("sectionLabel") as? String)?.trim()
                        ?.takeIf { it.isNotEmpty() }
                        ?: (item.opt("section_label") as? String)?.trim().orEmpty()
                    add(
                        StoreEntry(
                            dest = dest,
                            size = size,
                            sha256 = sha,
                            rev = rev,
                            asset = asset,
                            added = added,
                            cover = cover,
                            coverSize = coverSize,
                            coverSha256 = coverSha256,
                            examSubjectNumber = subjectNumber,
                            packTitle = packTitle,
                            modelTitles = modelTitles,
                            section = section,
                            sectionLabel = sectionLabel,
                        ),
                    )
                } else if (isAlarmSoundDest(dest)) {
                    if (size > MAX_ALARM_SOUND_BYTES) continue
                    val contentType = item.opt("contentType")
                    if (contentType != null && contentType != JSONObject.NULL && contentType != "alarm_sound") {
                        continue
                    }
                    val soundTitle = (item.opt("soundTitle") as? String)?.trim()?.takeIf { it.isNotEmpty() }
                        ?: (item.opt("title") as? String)?.trim()?.takeIf { it.isNotEmpty() }
                        ?: defaultAlarmSoundTitle(dest)
                    add(
                        StoreEntry(
                            dest = dest,
                            size = size,
                            sha256 = sha,
                            rev = rev,
                            asset = asset,
                            added = added,
                            cover = "",
                            soundTitle = soundTitle,
                        ),
                    )
                } else {
                    // Optional cover fields are controlled by the live store catalog.
                    add(
                        StoreEntry(
                            dest,
                            size,
                            sha,
                            rev,
                            asset,
                            added,
                            cover,
                            coverSize,
                            coverSha256,
                        ),
                    )
                }
            }
        }
    }

    /** GET with manual redirect handling (release URLs redirect to signed hosts). */
    private fun fetchText(initialUrl: String): String {
        var currentUrl = initialUrl
        for (redirect in 0 until 7) {
            val connection = URL(currentUrl).openConnection() as HttpURLConnection
            try {
                connection.instanceFollowRedirects = false
                connection.useCaches = false
                connection.connectTimeout = 30_000
                connection.readTimeout = 30_000
                connection.setRequestProperty("User-Agent", "ShadowBooks-Store/1.0")
                connection.setRequestProperty("Cache-Control", "no-cache, no-store")
                connection.setRequestProperty("Pragma", "no-cache")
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
    private fun registry(context: Context): MutableMap<String, InstalledRecord> {
        registryCache?.let { return it }
        val file = registryFile(context)
        val map = mutableMapOf<String, InstalledRecord>()
        if (file.isFile) {
            try {
                val json = JSONObject(file.readText(Charsets.UTF_8))
                val keys = json.keys()
                while (keys.hasNext()) {
                    val key = keys.next()
                    val obj = json.optJSONObject(key)
                    map[key] = if (obj != null) {
                        InstalledRecord(
                            rev = obj.optInt("rev", 0).coerceAtLeast(0),
                            sha256 = obj.optString("sha256").trim().lowercase(Locale.US),
                        )
                    } else {
                        InstalledRecord(rev = json.optInt(key, 0).coerceAtLeast(0))
                    }
                }
            } catch (e: Exception) {
                // A corrupt registry only loses revision numbers; files remain.
            }
        }
        registryCache = map
        return map
    }

    @Synchronized
    private fun saveRegistry(context: Context, registry: Map<String, InstalledRecord>) {
        try {
            val json = JSONObject()
            registry.forEach { (dest, record) ->
                json.put(
                    dest,
                    JSONObject()
                        .put("rev", record.rev)
                        .put("sha256", record.sha256),
                )
            }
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
