package com.shadowbooks.video

import java.util.Locale

/** Unit IDs are unique inside a subject, not across the entire library. */
internal fun videoFolderKey(subject: Int, unitId: String) = "$subject:$unitId"
internal fun toggleVideoFolder(expanded: Set<String>, key: String): Set<String> =
    if (key in expanded) expanded - key else expanded + key

internal enum class VideoSort(val title: String) {
    Curriculum("ترتيب الدروس"), Name("الاسم"), Duration("المدة"), WatchState("حالة المشاهدة"),
}
internal enum class VideoWatchFilter(val title: String) {
    All("الكل"), New("غير مُشاهد"), InProgress("قيد المشاهدة"), Complete("مكتمل"),
}
internal fun matchesVideoWatch(watch: VideoWatch, filter: VideoWatchFilter): Boolean = when (filter) {
    VideoWatchFilter.All -> true
    VideoWatchFilter.New -> !watch.completed && watch.positionMs <= 0
    VideoWatchFilter.InProgress -> !watch.completed && watch.positionMs > 0
    VideoWatchFilter.Complete -> watch.completed
}
private fun videoSearchText(text: String) = text.replace(Regex("[\u064B-\u065F\u0670\u0640]"), "")
    .replace('أ', 'ا').replace('إ', 'ا').replace('آ', 'ا').replace('ى', 'ي').lowercase(Locale.ROOT).trim()
internal fun videoMatchesSearch(title: String, query: String): Boolean = videoSearchText(title).contains(videoSearchText(query))

internal fun sortedVideoLessons(videos: List<LessonVideo>, sort: VideoSort, watch: (String) -> VideoWatch): List<LessonVideo> = when (sort) {
    VideoSort.Curriculum -> videos
    VideoSort.Name -> videos.sortedWith(compareBy<LessonVideo> { videoSearchText(it.title) }.thenBy { it.id })
    VideoSort.Duration -> videos.sortedWith(compareBy<LessonVideo> { it.durationMs }.thenBy { it.id })
    VideoSort.WatchState -> videos.sortedBy { video ->
        val state = watch(video.id)
        when { state.completed -> 2; state.positionMs > 0 -> 1; else -> 0 }
    }
}

internal fun videoBytes(bytes: Long): String {
    val safe = bytes.coerceAtLeast(0)
    return when {
        safe < 1024 -> "$safe B"
        safe < 1024 * 1024 -> String.format(Locale.US, "%.1f KB", safe / 1024.0)
        safe < 1024L * 1024 * 1024 -> String.format(Locale.US, "%.1f MB", safe / 1048576.0)
        else -> String.format(Locale.US, "%.2f GB", safe / 1073741824.0)
    }
}
internal fun videoDownloadProgress(done: Long, total: Long): Float =
    if (total > 0) (done.toDouble() / total).toFloat().coerceIn(0f, 1f) else 0f
internal fun keepVideoPlaybackIntent(hasMedia: Boolean, playWhenReady: Boolean): Boolean = !hasMedia || playWhenReady
internal fun videoSeekPosition(fraction: Float, duration: Long): Long =
    if (duration <= 0 || !fraction.isFinite()) 0 else (duration * fraction.coerceIn(0f, 1f)).toLong()

internal data class VideoPlayerLayout(val tiny: Boolean, val compact: Boolean)
internal fun videoPlayerLayout(width: Float, height: Float, full: Boolean) =
    VideoPlayerLayout(tiny = height < 180f, compact = !full || width < 460f || height < 240f)
