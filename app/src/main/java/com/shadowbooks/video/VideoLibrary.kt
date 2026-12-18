package com.shadowbooks.video

import android.content.Context
import android.content.Intent
import android.net.Uri
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.setValue
import androidx.core.content.ContextCompat
import com.shadowbooks.store.StoreContent
import com.shadowbooks.store.StoreEntry
import com.shadowbooks.store.TrashBin
import java.io.File
import java.net.HttpURLConnection
import java.net.URL
import java.security.MessageDigest
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicBoolean
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/** Stable ID across URLs, quality changes and downloads. */
data class VideoWatch(val positionMs: Long = 0, val durationMs: Long = 0, val completed: Boolean = false) {
    val fraction: Float get() = if (durationMs > 0) (positionMs.toFloat() / durationMs).coerceIn(0f, 1f) else 0f
    val label: String get() = if (completed) "مكتمل" else if (positionMs > 0) "قيد المشاهدة" else "غير مُشاهد"
}
internal fun safeVideoWatch(position: Long, duration: Long, completed: Boolean = false) =
    VideoWatch(position.coerceAtLeast(0).let { if (duration > 0) it.coerceAtMost(duration) else it },
        duration.coerceAtLeast(0), completed || (duration > 0 && position.toDouble() / duration >= .95))

object VideoLibrary {
    var version by mutableIntStateOf(0); private set
    fun changed() { version++ }
    fun dest(video: LessonVideo) = "videos/${video.subject}/${video.id}.mp4"
    fun local(context: Context, video: LessonVideo): File? {
        val file = StoreContent.localFile(context, dest(video))
        val backup = File(file.path + ".previous")
        if (!file.exists() && backup.isFile) backup.renameTo(file)
        if (file.isFile && backup.isFile) backup.delete()
        return file.takeIf { it.isFile && it.length() > 0 }
    }
    fun matchesQuality(context: Context, video: LessonVideo, q: VideoQuality): Boolean =
        quality(context, video) == q.id && local(context, video)?.length() == q.bytes &&
            StoreContent.installedSha256(context, dest(video)) == q.sha256
    fun quality(context: Context, video: LessonVideo): String? = prefs(context).getString("quality_${video.id}", null)
    fun watch(context: Context, id: String): VideoWatch = runCatching {
        val p = prefs(context)
        VideoWatch(p.getLong("position_$id", 0), p.getLong("duration_$id", 0), p.getBoolean("completed_$id", false))
    }.getOrDefault(VideoWatch())
    fun saveWatch(context: Context, id: String, position: Long, duration: Long, forceCompleted: Boolean? = null) {
        val before = watch(context, id)
        val state = if (forceCompleted != null) VideoWatch(if (forceCompleted) duration.coerceAtLeast(0) else 0,
            duration.coerceAtLeast(0), forceCompleted) else safeVideoWatch(position, duration, before.completed)
        prefs(context).edit().putLong("position_$id", state.positionMs).putLong("duration_$id", state.durationMs)
            .putBoolean("completed_$id", state.completed).apply()
    }
    fun mark(context: Context, video: LessonVideo, complete: Boolean) {
        saveWatch(context, video.id, 0, video.durationMs, complete); version++
    }
    fun installed(context: Context, video: LessonVideo, q: VideoQuality) {
        prefs(context).edit().putString("quality_${video.id}", q.id).commit()
        StoreContent.markInstalled(context, StoreEntry(dest(video), q.bytes, q.sha256, 1))
        version++
    }
    fun trash(context: Context, video: LessonVideo): Boolean {
        if (VideoDownloads.active.containsKey(video.id)) return false
        val file = local(context, video) ?: return false
        val ok = TrashBin.moveToTrash(context, StoreEntry(dest(video), file.length(), "", 1))
        if (ok) version++
        return ok
    }
    fun uri(context: Context, video: LessonVideo, quality: VideoQuality?, auto: Boolean): Uri {
        local(context, video)?.let { file ->
            if (auto || quality?.id == VideoLibrary.quality(context, video)) return Uri.fromFile(file)
        }
        return Uri.parse(if (auto && video.stream != null) video.stream else (quality ?: video.qualities.last()).url)
            .let { if (it.scheme == "asset") Uri.parse("asset:///" + it.path.orEmpty().removePrefix("/")) else it }
    }
    private fun prefs(context: Context) = context.applicationContext.getSharedPreferences("video_library_v1", Context.MODE_PRIVATE)
}

data class VideoDownloadState(val done: Long, val total: Long, val running: Boolean, val error: String? = null)
object VideoDownloads {
    val states = mutableStateMapOf<String, VideoDownloadState>()
    internal val active = ConcurrentHashMap<String, AtomicBoolean>()
    private val cancelled = ConcurrentHashMap.newKeySet<String>()
    private val executor = Executors.newFixedThreadPool(2)
    fun cancel(context: Context, video: LessonVideo) {
        if (active.containsKey(video.id)) { cancelled.add(video.id); pause(video.id) }
        else {
            video.qualities.forEach { part(context, video, it).delete() }
            states.remove(video.id)
        }
    }
    fun pause(id: String) { active[id]?.set(true) }
    fun part(context: Context, video: LessonVideo, q: VideoQuality): File = File(context.filesDir, "video-parts/${video.id}-${q.sha256}.part")
    fun hasPart(context: Context, video: LessonVideo, q: VideoQuality) = part(context, video, q).length() > 0
    fun enqueue(context: Context, video: LessonVideo, q: VideoQuality) {
        if (!validVideoUrl(q.url, com.shadowbooks.BuildConfig.BUILD_TYPE == "trial")) return
        val stop = AtomicBoolean(false)
        if (active.putIfAbsent(video.id, stop) != null) return
        cancelled.remove(video.id)
        val app = context.applicationContext
        states[video.id] = VideoDownloadState(part(app, video, q).length(), q.bytes, true)
        try { ContextCompat.startForegroundService(app, Intent(app, VideoDownloadService::class.java)) }
        catch (_: Exception) { active.remove(video.id); states[video.id] = VideoDownloadState(0, q.bytes, false, "تعذّر بدء التنزيل؛ افتح التطبيق وحاول مجددًا"); return }
        executor.execute {
            var failure: String? = null
            val partial = part(app, video, q).apply { parentFile?.mkdirs() }
            try {
                // A new quality replaces ONE finished file, only after verified completion. Keep the old file on failure.
                File(app.filesDir, "video-parts").listFiles()?.filter { it.name.startsWith(video.id + "-") && it != partial }?.forEach { it.delete() }
                var done = partial.length()
                if (done > q.bytes) { partial.delete(); done = 0 }
                if (q.url.startsWith("asset:")) {
                    app.assets.open(Uri.parse(q.url).path.orEmpty().removePrefix("/")).use { input ->
                        copy(app, video, q, input, partial, false, stop)
                    }
                } else {
                    var last: Exception? = null
                    for (attempt in 0..2) {
                        if (stop.get()) break
                        var connection: HttpURLConnection? = null
                        try {
                            connection = URL(q.url).openConnection() as HttpURLConnection
                            connection.connectTimeout = 15000; connection.readTimeout = 15000
                            connection.setRequestProperty("Accept-Encoding", "identity")
                            done = partial.length()
                            if (done > 0) connection.setRequestProperty("Range", "bytes=$done-")
                            val code = connection.responseCode
                            require(connection.url.protocol == "https")
                            val append = code == 206 && done > 0
                            require(code == 200 || code == 206) { "HTTP $code" }
                            if (append) require(connection.getHeaderField("Content-Range").orEmpty().startsWith("bytes $done-"))
                            connection.inputStream.use { copy(app, video, q, it, partial, append, stop) }
                            last = null; break
                        } catch (e: Exception) { last = e }
                        finally { connection?.disconnect() }
                    }
                    if (last != null && !stop.get()) throw last
                }
                if (!stop.get()) {
                    require(partial.length() == q.bytes) { "Incomplete video" }
                    val digest = MessageDigest.getInstance("SHA-256")
                    partial.inputStream().use { input -> val buf = ByteArray(65536); while (true) { val n = input.read(buf); if (n < 0) break; digest.update(buf, 0, n) } }
                    val hash = digest.digest().joinToString("") { "%02x".format(it.toInt() and 255) }
                    if (hash != q.sha256) { partial.delete(); error("Video integrity check failed") }
                    val destination = StoreContent.localFile(app, VideoLibrary.dest(video))
                    destination.parentFile?.mkdirs()
                    val backup = File(destination.path + ".previous")
                    if (destination.exists()) check(destination.renameTo(backup))
                    if (!partial.renameTo(destination)) { backup.renameTo(destination); error("Unable to install video") }
                    backup.delete() // Explicit user policy: replace, never retain two qualities.
                    kotlinx.coroutines.runBlocking(Dispatchers.Main) { VideoLibrary.installed(app, video, q) }
                }
            } catch (_: Exception) { failure = "تعذّر التنزيل أو التحقق. النسخة السابقة محفوظة؛ أعد المحاولة." }
            finally {
                val wasCancelled = cancelled.remove(video.id)
                if (wasCancelled) partial.delete()
                val error = failure
                android.os.Handler(android.os.Looper.getMainLooper()).post {
                    states[video.id] = VideoDownloadState(if (VideoLibrary.quality(app, video) == q.id && VideoLibrary.local(app, video) != null) q.bytes else partial.length(), q.bytes, false, error)
                    if (wasCancelled) states.remove(video.id)
                    active.remove(video.id)
                    if (active.isEmpty()) app.stopService(Intent(app, VideoDownloadService::class.java))
                }
            }
        }
    }
    private fun copy(context: Context, video: LessonVideo, q: VideoQuality, input: java.io.InputStream,
                     file: File, append: Boolean, stop: AtomicBoolean) {
        var bytes = if (append) file.length() else 0L
        java.io.FileOutputStream(file, append).use { output ->
            val buffer = ByteArray(65536); var last = 0L
            while (!stop.get()) {
                val n = input.read(buffer); if (n < 0) break
                require(bytes + n <= q.bytes); output.write(buffer, 0, n); bytes += n
                val now = android.os.SystemClock.elapsedRealtime()
                if (now - last > 250) {
                    last = now; val count = bytes
                    android.os.Handler(android.os.Looper.getMainLooper()).post { states[video.id] = VideoDownloadState(count, q.bytes, true) }
                }
            }
        }
    }
}
