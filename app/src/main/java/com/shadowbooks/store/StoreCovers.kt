package com.shadowbooks.store

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.pdf.PdfRenderer
import android.net.Uri
import android.os.ParcelFileDescriptor
import android.util.LruCache
import java.io.File
import java.io.FileOutputStream
import java.net.HttpURLConnection
import java.net.URL
import java.security.MessageDigest
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * Store thumbnails and local PDF previews.
 *
 * Generic previews may render the local PDF page. Store cards prefer the
 * publisher-controlled thumbnail, even when the PDF is downloaded. Its
 * versioned cache is separate from locally rendered previews so store updates
 * cannot remain hidden behind an old PDF thumbnail. Large bundled books use
 * the publisher cover rather than copying hundreds of megabytes around.
 */
object StoreCovers {
    private const val COVER_BASE =
        "https://github.com/mhameed716/ShadowBooks/releases/download/store/"
    private const val COVER_WIDTH = 360
    private val COVER_SHA256 = Regex("^[0-9a-f]{64}$")

    private val memory = LruCache<String, Bitmap>(48)

    fun peek(dest: String): Bitmap? = memory.get(dest)

    private fun storeCardMemoryKey(entry: StoreEntry): String =
        "store|${entry.dest}|${entry.cover}|${entry.coverSize}|${entry.coverSha256.lowercase()}"

    fun peekStoreCard(entry: StoreEntry): Bitmap? = memory.get(storeCardMemoryKey(entry))

    suspend fun load(context: Context, entry: StoreEntry): Bitmap? =
        withContext(Dispatchers.IO) {
            if (entry.isExamModel || entry.isAlarmSound) return@withContext null
            memory.get(entry.dest)?.let { return@withContext it }
            val bitmap = decodeLocalCached(context, entry)
                ?: renderLocal(context, entry)
                ?: decodePublishedCached(context, entry)
                ?: downloadCover(context, entry)
                ?: renderBundled(context, entry)
            if (bitmap != null) memory.put(entry.dest, bitmap)
            bitmap
        }

    /** Store cards prefer the GitHub catalog thumbnail over a local PDF page. */
    suspend fun loadStoreCard(context: Context, entry: StoreEntry): Bitmap? =
        withContext(Dispatchers.IO) {
            if (entry.isExamModel || entry.isAlarmSound) return@withContext null
            val key = storeCardMemoryKey(entry)
            memory.get(key)?.let { return@withContext it }
            val bitmap = decodePublishedCached(context, entry)
                ?: downloadCover(context, entry)
                ?: decodeLocalCached(context, entry)
                ?: renderLocal(context, entry)
                ?: renderBundled(context, entry)
            if (bitmap != null) memory.put(key, bitmap)
            bitmap
        }

    /** Cover for any catalog-shaped destination, even without a StoreEntry at hand. */
    suspend fun loadForDest(context: Context, dest: String, sizeHint: Long = 0L): Bitmap? {
        val known = StoreContent.cachedCatalog(context).firstOrNull { it.dest == dest }
        return load(context, known ?: StoreEntry(dest, sizeHint, "", 0))
    }

    /** Cover for a user-picked device PDF, rendered from its content Uri. */
    suspend fun loadUri(context: Context, uri: Uri, key: String): Bitmap? =
        withContext(Dispatchers.IO) {
            val cacheKey = "uri:$key"
            memory.get(cacheKey)?.let { return@withContext it }
            val cached = uriCacheFile(context, key)
            val bitmap = (if (cached.isFile) {
                try {
                    BitmapFactory.decodeFile(cached.path)
                } catch (e: Exception) {
                    null
                }
            } else {
                null
            }) ?: renderUri(context, uri)?.also { rendered ->
                try {
                    cached.outputStream().use { output ->
                        rendered.compress(Bitmap.CompressFormat.JPEG, 80, output)
                    }
                } catch (e: Exception) {
                    // Cache misses only re-render next time.
                }
            }
            if (bitmap != null) memory.put(cacheKey, bitmap)
            bitmap
        }

    private const val PREVIEW_WIDTH = 540

    /**
     * «قراءة الملف»: up to [maxPages] real pages of a store file, rendered
     * with the same PdfRenderer the reader uses. Pages exist only when the
     * file's bytes are on the phone — downloaded into the content folder,
     * or bundled in the APK (copied out once, then discarded). A file that
     * has not been downloaded yet returns an empty list.
     */
    suspend fun loadPreviewPages(
        context: Context,
        entry: StoreEntry,
        maxPages: Int = 6,
    ): List<Bitmap> = withContext(Dispatchers.IO) {
        if (entry.isExamModel || entry.isAlarmSound) return@withContext emptyList()
        val local = StoreContent.localFile(context, entry.dest)
        if (local.isFile) return@withContext renderPages(local, maxPages)
        if (StoreContent.isBundled(context, entry.dest)) {
            val temp = File(context.cacheDir, "preview-${entry.dest.hashCode()}.pdf")
            try {
                context.assets.open(entry.dest).use { input ->
                    FileOutputStream(temp).use { output -> input.copyTo(output) }
                }
                return@withContext renderPages(temp, maxPages)
            } catch (e: Exception) {
                return@withContext emptyList()
            } finally {
                temp.delete()
            }
        }
        emptyList()
    }

    private fun renderPages(pdf: File, maxPages: Int): List<Bitmap> = try {
        ParcelFileDescriptor.open(pdf, ParcelFileDescriptor.MODE_READ_ONLY).use { fd ->
            PdfRenderer(fd).use { renderer ->
                val count = minOf(renderer.pageCount, maxPages)
                val pages = ArrayList<Bitmap>(count)
                for (index in 0 until count) {
                    renderer.openPage(index).use { page ->
                        val height = (
                            PREVIEW_WIDTH * page.height / maxOf(page.width, 1)
                            ).coerceIn(1, 1400)
                        val bitmap = Bitmap.createBitmap(
                            PREVIEW_WIDTH,
                            height,
                            Bitmap.Config.ARGB_8888,
                        )
                        Canvas(bitmap).drawColor(Color.WHITE)
                        page.render(
                            bitmap,
                            null,
                            null,
                            PdfRenderer.Page.RENDER_MODE_FOR_DISPLAY,
                        )
                        pages.add(bitmap)
                    }
                }
                pages
            }
        }
    } catch (e: Exception) {
        emptyList()
    }

    private fun renderLocal(context: Context, entry: StoreEntry): Bitmap? {
        val local = StoreContent.localFile(context, entry.dest)
        if (!local.isFile) return null
        return renderFirstPage(local)?.also { cacheJpeg(context, entry, it) }
    }

    /** Last resort for APK-bundled files: copy out, render once, cache the JPEG. */
    private fun renderBundled(context: Context, entry: StoreEntry): Bitmap? {
        // Never copy a huge bundled book out just for a thumbnail; its
        // publisher cover (or the placeholder) serves instead.
        if (entry.size > 8_000_000L) return null
        if (!StoreContent.isBundled(context, entry.dest)) return null
        val temp = File(context.cacheDir, "cover-source-${entry.dest.hashCode()}.pdf")
        return try {
            context.assets.open(entry.dest).use { input ->
                FileOutputStream(temp).use { output -> input.copyTo(output) }
            }
            renderFirstPage(temp)?.also { cacheJpeg(context, entry, it) }
        } catch (e: Exception) {
            null
        } finally {
            temp.delete()
        }
    }

    private fun renderUri(context: Context, uri: Uri): Bitmap? = try {
        context.contentResolver.openFileDescriptor(uri, "r")?.use { fd ->
            PdfRenderer(fd).use { renderer ->
                if (renderer.pageCount < 1) {
                    null
                } else {
                    renderer.openPage(0).use { page ->
                        val height = (
                            COVER_WIDTH * page.height / maxOf(page.width, 1)
                            ).coerceIn(1, 720)
                        val bitmap = Bitmap.createBitmap(
                            COVER_WIDTH,
                            height,
                            Bitmap.Config.ARGB_8888,
                        )
                        Canvas(bitmap).drawColor(Color.WHITE)
                        page.render(
                            bitmap,
                            null,
                            null,
                            PdfRenderer.Page.RENDER_MODE_FOR_DISPLAY,
                        )
                        bitmap
                    }
                }
            }
        }
    } catch (e: Exception) {
        null
    }

    private fun uriCacheFile(context: Context, key: String): File {
        val dir = File(context.filesDir, "store/covers").apply { mkdirs() }
        val digest = MessageDigest.getInstance("SHA-256")
            .digest(key.toByteArray(Charsets.UTF_8))
            .joinToString("") { "%02x".format(it) }
            .take(24)
        return File(dir, "device-$digest.jpg")
    }

    private fun renderFirstPage(pdf: File): Bitmap? = try {
        ParcelFileDescriptor.open(pdf, ParcelFileDescriptor.MODE_READ_ONLY).use { fd ->
            PdfRenderer(fd).use { renderer ->
                if (renderer.pageCount < 1) {
                    null
                } else {
                    renderer.openPage(0).use { page ->
                        val height = (
                            COVER_WIDTH * page.height / maxOf(page.width, 1)
                            ).coerceIn(1, 720)
                        val bitmap = Bitmap.createBitmap(
                            COVER_WIDTH,
                            height,
                            Bitmap.Config.ARGB_8888,
                        )
                        Canvas(bitmap).drawColor(Color.WHITE)
                        page.render(
                            bitmap,
                            null,
                            null,
                            PdfRenderer.Page.RENDER_MODE_FOR_DISPLAY,
                        )
                        bitmap
                    }
                }
            }
        }
    } catch (e: Exception) {
        null
    }

    private fun decodeLocalCached(context: Context, entry: StoreEntry): Bitmap? =
        decodeCachedFile(localPreviewCacheFile(context, entry))

    private fun decodePublishedCached(context: Context, entry: StoreEntry): Bitmap? {
        if (entry.cover.isBlank()) return null
        return decodeCachedFile(publishedCoverCacheFile(context, entry))
    }

    private fun decodeCachedFile(file: File): Bitmap? {
        if (!file.isFile) return null
        return try {
            BitmapFactory.decodeFile(file.path)
        } catch (e: Exception) {
            null
        }
    }

    private fun downloadCover(context: Context, entry: StoreEntry): Bitmap? {
        if (entry.cover.isBlank()) return null
        return try {
            val bytes = fetchBytes(COVER_BASE + entry.cover)
            if (entry.coverSize > 0L && bytes.size.toLong() != entry.coverSize) return null
            val expectedSha256 = entry.coverSha256.lowercase()
            if (COVER_SHA256.matches(expectedSha256) && sha256(bytes) != expectedSha256) return null
            val bitmap = BitmapFactory.decodeByteArray(bytes, 0, bytes.size)
                ?: return null
            val file = publishedCoverCacheFile(context, entry)
            file.outputStream().use { it.write(bytes) }
            bitmap
        } catch (e: Exception) {
            null
        }
    }

    private fun cacheJpeg(context: Context, entry: StoreEntry, bitmap: Bitmap) {
        try {
            localPreviewCacheFile(context, entry).outputStream().use { output ->
                bitmap.compress(Bitmap.CompressFormat.JPEG, 80, output)
            }
        } catch (e: Exception) {
            // A missing cache only means the cover renders again next time.
        }
    }

    private fun localPreviewCacheFile(context: Context, entry: StoreEntry): File {
        val dir = File(context.filesDir, "store/covers").apply { mkdirs() }
        val base = cacheToken(entry.asset.ifBlank { entry.dest }.removeSuffix(".pdf"))
        return File(dir, "pdf-$base.jpg")
    }

    private fun publishedCoverCacheFile(context: Context, entry: StoreEntry): File {
        val dir = File(context.filesDir, "store/covers").apply { mkdirs() }
        val base = cacheToken(entry.cover.substringAfterLast('/').removeSuffix(".jpg"))
        val digest = entry.coverSha256.lowercase().takeIf(COVER_SHA256::matches)
        val version = digest?.take(16)?.let { "-$it" }
            ?: entry.coverSize.takeIf { it > 0L }?.let { "-size$it" }.orEmpty()
        return File(dir, "store-$base$version.jpg")
    }

    private fun cacheToken(value: String): String =
        value.replace(Regex("[^A-Za-z0-9._-]"), "_").take(180).ifBlank { "cover" }

    private fun sha256(bytes: ByteArray): String = MessageDigest.getInstance("SHA-256")
        .digest(bytes)
        .joinToString("") { "%02x".format(it.toInt() and 0xff) }

    /** GET with manual redirect handling (release URLs redirect to signed hosts). */
    private fun fetchBytes(initialUrl: String): ByteArray {
        var currentUrl = initialUrl
        for (redirect in 0 until 7) {
            val connection = URL(currentUrl).openConnection() as HttpURLConnection
            try {
                connection.instanceFollowRedirects = false
                connection.useCaches = false
                connection.connectTimeout = 20_000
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
                return connection.inputStream.use { it.readBytes() }
            } finally {
                connection.disconnect()
            }
        }
        throw IllegalStateException("Too many redirects")
    }
}
