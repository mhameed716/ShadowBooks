package com.shadowbooks.video

import android.content.Context
import com.shadowbooks.BuildConfig
import com.shadowbooks.store.StoreContent
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.net.URI
import java.net.URL

data class VideoQuality(val id: String, val label: String, val url: String, val bytes: Long, val sha256: String)
data class LessonVideo(val id: String, val title: String, val subject: Int, val unitId: String,
    val durationMs: Long, val thumbnail: String, val qualities: List<VideoQuality>, val stream: String? = null)
data class VideoUnit(val id: String, val title: String, val order: Int, val videos: List<LessonVideo>)
data class VideoSubject(val number: Int, val year: String, val units: List<VideoUnit>)

fun supportsVideoLessons(subject: Int): Boolean = subject in 6..13
fun validVideoUrl(value: String, allowAssets: Boolean): Boolean = runCatching {
    val uri = URI(value)
    if (allowAssets && uri.scheme == "asset") return@runCatching uri.path.orEmpty().startsWith("/videos/") &&
        !uri.path.orEmpty().contains("..") && uri.host == null
    uri.scheme == "https" && !uri.host.isNullOrBlank() && uri.userInfo == null
}.getOrDefault(false)

/** Store-controlled names/order. No hard-coded curriculum-unit labels in the UI. */
fun parseVideoSubjects(text: String, allowAssets: Boolean = false): List<VideoSubject> {
    val root = JSONObject(text)
    if (!root.has("videoSubjects")) return emptyList()
    val subjects = root.getJSONArray("videoSubjects")
    require(subjects.length() <= 8)
    val videoIds = mutableSetOf<String>()
    val subjectIds = mutableSetOf<Int>()
    val safeId = Regex("[A-Za-z0-9][A-Za-z0-9_-]{0,79}")
    return (0 until subjects.length()).map { si ->
        val subject = subjects.getJSONObject(si)
        val number = subject.getInt("subjectNumber")
        require(supportsVideoLessons(number) && subjectIds.add(number))
        val unitIds = mutableSetOf<String>()
        val units = subject.getJSONArray("units")
        require(units.length() <= 100)
        VideoSubject(number, subject.optString("year", "2026"), (0 until units.length()).map { ui ->
            val unit = units.getJSONObject(ui)
            val id = unit.getString("id"); require(safeId.matches(id) && unitIds.add(id))
            val title = unit.getString("title"); require(title.isNotBlank() && title.length <= 150)
            val videos = unit.getJSONArray("videos"); require(videos.length() <= 500)
            VideoUnit(id, title, unit.optInt("order", ui), (0 until videos.length()).map { vi ->
                val video = videos.getJSONObject(vi)
                val videoId = video.getString("id"); require(safeId.matches(videoId) && videoIds.add(videoId))
                val name = video.getString("title"); require(name.isNotBlank() && name.length <= 250)
                val qualities = video.getJSONArray("qualities"); require(qualities.length() in 1..10)
                val qualityIds = mutableSetOf<String>()
                val stream = video.optString("stream").takeIf(String::isNotBlank)
                require(stream == null || validVideoUrl(stream, false))
                LessonVideo(videoId, name, number, id, video.optLong("durationMs", 0).coerceAtLeast(0),
                    video.optString("thumbnail"), (0 until qualities.length()).map { qi ->
                        val q = qualities.getJSONObject(qi)
                        val qid = q.getString("id"); val url = q.getString("url")
                        val bytes = q.getLong("bytes"); val hash = q.getString("sha256")
                        require(safeId.matches(qid) && qualityIds.add(qid) && validVideoUrl(url, allowAssets))
                        require(URI(url).path.orEmpty().endsWith(".mp4", true))
                        require(bytes in 1..8L*1024*1024*1024 && hash.matches(Regex("[0-9a-f]{64}")))
                        val label = q.getString("label"); require(label.isNotBlank() && label.length <= 40)
                        VideoQuality(qid, label, url, bytes, hash)
                    }, stream)
            })
        }.sortedBy { it.order })
    }
}

object VideoCatalog {
    private fun cache(context: Context) = java.io.File(context.filesDir, "video-catalog.json")
    fun load(context: Context): List<VideoSubject> {
        val trial = BuildConfig.BUILD_TYPE == "trial"
        val remote = runCatching { parseVideoSubjects(cache(context).readText()) }.getOrDefault(emptyList())
        if (remote.isNotEmpty()) return remote
        return if (trial) runCatching {
            parseVideoSubjects(context.assets.open("videos/catalog.json").bufferedReader().use { it.readText() }, true)
        }.getOrDefault(emptyList()) else emptyList()
    }
    suspend fun refresh(context: Context): Result<List<VideoSubject>> = withContext(Dispatchers.IO) { runCatching {
        val connection = URL(StoreContent.CATALOG_URL).openConnection().apply { connectTimeout = 15000; readTimeout = 20000 }
        val bytes = connection.getInputStream().use { it.readNBytesCompat(4 * 1024 * 1024) }
        val text = bytes.toString(Charsets.UTF_8)
        val parsed = parseVideoSubjects(text)
        if (parsed.isNotEmpty() || JSONObject(text).has("videoSubjects")) {
            val file = cache(context); val temp = java.io.File(file.path + ".tmp")
            temp.writeText(text); check(temp.renameTo(file))
        }
        load(context)
    } }
    fun videos(context: Context) = load(context).flatMap { it.units }.flatMap { it.videos }
}

internal fun java.io.InputStream.readNBytesCompat(limit: Int): ByteArray {
    val output = java.io.ByteArrayOutputStream()
    val buffer = ByteArray(8192)
    while (true) { val n = read(buffer); if (n < 0) break; require(output.size() + n <= limit); output.write(buffer, 0, n) }
    return output.toByteArray()
}
