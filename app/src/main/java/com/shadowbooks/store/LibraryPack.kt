package com.shadowbooks.store

import android.content.ClipData
import android.content.ContentValues
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import android.provider.OpenableColumns
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.core.content.FileProvider
import com.shadowbooks.data.ExamModelRepository
import java.io.BufferedInputStream
import java.io.BufferedOutputStream
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.io.IOException
import java.io.OutputStream
import java.security.MessageDigest
import java.util.concurrent.CancellationException
import java.util.zip.Deflater
import java.util.zip.ZipEntry
import java.util.zip.ZipException
import java.util.zip.ZipInputStream
import java.util.zip.ZipOutputStream
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONException
import org.json.JSONObject

/**
 * Holds a library-pack Uri handed to the app from outside ("open with
 * ShadowBooks" / share target) until the store screen consumes it.
 */
object PackImportRequest {
    var pendingUri by mutableStateOf<String?>(null)
}

/**
 * "Send my downloaded files": everything the store filed under the content
 * root is packed into ONE zip (dest paths preserved, PDFs stored uncompressed)
 * plus a manifest carrying each file's destination, size, SHA-256 and revision.
 * This includes supported automatic-exam JSON packs as well as the usual PDFs.
 * A friend imports the pack in the store: every file is hash-verified and
 * filed at exactly its catalog destination, so it shows up in the library,
 * summaries and exams as if downloaded — and the rest can be topped up from
 * the store as usual. Works fully offline on both sides.
 */
object LibraryPack {
    const val PACK_FILE_NAME = "ShadowBooks-Library.zip"
    private const val MANIFEST_NAME = "shadowbooks-pack.json"
    private const val BUFFER = 256 * 1024
    private const val MAX_MANIFEST_BYTES = 4 * 1024 * 1024L
    private const val MAX_PACK_UNCOMPRESSED_BYTES = 4L * 1024L * 1024L * 1024L
    private const val PREPARATION_PROGRESS = 0.12f
    private const val PROGRESS_REPORT_BYTES = 4L * 1024L * 1024L

    class PackException(message: String) : Exception(message)

    data class ExportResult(
        val file: File,
        val savedToDownloads: Boolean,
        val count: Int,
        val bytes: Long,
    )

    data class ImportResult(
        val imported: Int,
        val skipped: Int,
        val failed: Int,
    )

    private data class PackFile(
        val dest: String,
        val size: Long,
        val sha256: String,
        val rev: Int,
    )

    private data class ExportSource(
        val entry: StoreEntry,
        val file: File,
        val size: Long,
    )

    /** Build a share intent with the URI in both Android's legacy extra and ClipData.
     * The ClipData form is what Android's URI-grant machinery and many receivers
     * inspect; keeping both makes the pack readable across share targets. */
    fun shareIntent(context: Context, file: File): Intent {
        val uri = FileProvider.getUriForFile(
            context,
            "${context.packageName}.fileprovider",
            file,
        )
        return Intent(Intent.ACTION_SEND)
            .setType("application/zip")
            .putExtra(Intent.EXTRA_STREAM, uri)
            .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            .apply {
                clipData = ClipData.newUri(context.contentResolver, PACK_FILE_NAME, uri)
            }
    }

    // ---------------------------------------------------------------- export

    suspend fun export(
        context: Context,
        onProgress: (Float) -> Unit,
    ): ExportResult = withContext(Dispatchers.IO) {
        val entries = StoreContent.downloadedEntries(context)
        if (entries.isEmpty()) throw PackException("لا توجد ملفات منزّلة بعد.")
        val sources = entries.mapNotNull { entry ->
            val file = StoreContent.localFile(context, entry.dest)
            if (file.isFile && file.length() > 0L) ExportSource(entry, file, file.length()) else null
        }
        if (sources.isEmpty()) throw PackException("لا توجد ملفات منزّلة بعد.")
        val total = sources.sumOf(ExportSource::size).coerceAtLeast(1L)
        val buffer = ByteArray(BUFFER)
        val packFiles = mutableListOf<PackFile>()
        var hashed = 0L
        var lastHashProgress = 0L
        for (source in sources) {
            val digest = MessageDigest.getInstance("SHA-256")
            var size = 0L
            BufferedInputStream(FileInputStream(source.file)).use { input ->
                while (true) {
                    val count = input.read(buffer)
                    if (count < 0) break
                    size += count
                    digest.update(buffer, 0, count)
                    hashed += count
                    if (hashed - lastHashProgress >= PROGRESS_REPORT_BYTES) {
                        lastHashProgress = hashed
                        onProgress((0.5f * hashed.toFloat() / total).coerceIn(0f, 0.5f))
                    }
                }
            }
            if (size != source.size || source.file.length() != size) {
                throw PackException("تغيّر أحد الملفات أثناء تجهيز الحزمة. أعد المحاولة.")
            }
            packFiles += PackFile(
                dest = source.entry.dest,
                size = size,
                sha256 = digest.digest().toHex(),
                rev = maxOf(source.entry.rev, 1),
            )
        }
        onProgress(0.5f)

        val manifest = JSONObject()
            .put("app", "ShadowBooks")
            .put("kind", "library-pack")
            .put("version", 1)
            .put("files", JSONArray().apply {
                packFiles.forEach { file ->
                    put(
                        JSONObject()
                            .put("dest", file.dest)
                            .put("size", file.size)
                            .put("sha256", file.sha256)
                            .put("rev", file.rev),
                    )
                }
            })
        val shareDir = File(context.cacheDir, "share").apply { mkdirs() }
        val outFile = File(shareDir, PACK_FILE_NAME)
        outFile.delete()
        var written = 0L
        var lastWriteProgress = 0L
        try {
            ZipOutputStream(BufferedOutputStream(FileOutputStream(outFile))).use { zip ->
                zip.setLevel(Deflater.NO_COMPRESSION)
                zip.putNextEntry(ZipEntry(MANIFEST_NAME))
                zip.write(manifest.toString().toByteArray(Charsets.UTF_8))
                zip.closeEntry()
                for ((source, packFile) in sources.zip(packFiles)) {
                    val digest = MessageDigest.getInstance("SHA-256")
                    var size = 0L
                    zip.putNextEntry(ZipEntry(packFile.dest))
                    BufferedInputStream(FileInputStream(source.file)).use { input ->
                        while (true) {
                            val count = input.read(buffer)
                            if (count < 0) break
                            zip.write(buffer, 0, count)
                            digest.update(buffer, 0, count)
                            size += count
                            written += count
                            if (written - lastWriteProgress >= PROGRESS_REPORT_BYTES) {
                                lastWriteProgress = written
                                onProgress(
                                    (0.5f + 0.5f * written.toFloat() / total).coerceIn(0f, 1f),
                                )
                            }
                        }
                    }
                    zip.closeEntry()
                    if (size != packFile.size || digest.digest().toHex() != packFile.sha256) {
                        throw PackException("تغيّر أحد الملفات أثناء تجهيز الحزمة. أعد المحاولة.")
                    }
                }
            }
        } catch (e: Exception) {
            outFile.delete()
            throw e
        }
        onProgress(1f)
        val saved = copyToDownloads(context, outFile)
        ExportResult(outFile, saved, packFiles.size, written)
    }

    /** Best-effort public copy, so the pack can also be sent later from Downloads. */
    private fun copyToDownloads(context: Context, file: File): Boolean {
        if (Build.VERSION.SDK_INT < 29) return false
        val resolver = context.contentResolver
        val values = ContentValues().apply {
            put(MediaStore.Downloads.DISPLAY_NAME, PACK_FILE_NAME)
            put(MediaStore.Downloads.MIME_TYPE, "application/zip")
            put(MediaStore.Downloads.RELATIVE_PATH, Environment.DIRECTORY_DOWNLOADS)
            // Keep incomplete copies hidden until the stream has closed successfully.
            put(MediaStore.MediaColumns.IS_PENDING, 1)
        }
        var uri: Uri? = null
        return try {
            uri = resolver.insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, values)
                ?: return false
            val insertedUri = checkNotNull(uri)
            val copied = resolver.openOutputStream(insertedUri, "w")?.use { output ->
                BufferedInputStream(FileInputStream(file)).use { input ->
                    input.copyTo(output, BUFFER)
                }
            } ?: throw IOException("Downloads provider did not open the output stream.")
            if (copied != file.length()) {
                throw IOException("The exported pack copy was incomplete.")
            }
            val publish = ContentValues().apply {
                put(MediaStore.MediaColumns.IS_PENDING, 0)
            }
            if (resolver.update(insertedUri, publish, null, null) != 1) {
                throw IOException("Downloads provider did not publish the exported pack.")
            }
            true
        } catch (e: Exception) {
            uri?.let { runCatching { resolver.delete(it, null, null) } }
            false
        }
    }

    // ---------------------------------------------------------------- import

    suspend fun import(
        context: Context,
        uri: Uri,
        onProgress: (Float) -> Unit,
    ): ImportResult = withContext(Dispatchers.IO) {
        try {
            val archiveSizeHint = querySourceSize(context, uri)
            val buffer = ByteArray(BUFFER)
            var manifestText: String? = null
            var packFiles: List<PackFile>? = null
            var directResult: ImportResult? = null
            var archiveBytes = 0L
            var hasFileBeforeManifest = false

            // Do not duplicate a large selected ZIP in cache. A leading manifest
            // allows one-pass import; existing exports put it last, so scan to it
            // and reopen the provider stream for the actual import.
            ZipInputStream(BufferedInputStream(openPackStream(context, uri))).use { zip ->
                while (true) {
                    val entry = zip.nextEntry
                        ?: throw PackException("هذه ليست حزمة مكتبة ShadowBooks صالحة.")
                    if (entry.name == MANIFEST_NAME) {
                        val (text, bytesRead) = readManifestEntry(zip, buffer, archiveBytes)
                        archiveBytes = bytesRead
                        manifestText = text
                        val parsedFiles = parsePackFiles(text)
                        packFiles = parsedFiles
                        zip.closeEntry()
                        if (!hasFileBeforeManifest) {
                            directResult = importZipEntries(
                                context = context,
                                zip = zip,
                                buffer = buffer,
                                packFiles = parsedFiles,
                                expectedManifest = text,
                                manifestAlreadyRead = true,
                                initialArchiveBytes = archiveBytes,
                                progressBase = 0f,
                                onProgress = onProgress,
                            )
                        }
                        break
                    }

                    if (!entry.isDirectory) hasFileBeforeManifest = true
                    val beforeEntry = archiveBytes
                    var lastReported = beforeEntry
                    val read = readZipEntry(
                        zip = zip,
                        buffer = buffer,
                        previousArchiveBytes = beforeEntry,
                        onEntryProgress = { entryBytes ->
                            val scannedBytes = beforeEntry + entryBytes
                            if (archiveSizeHint != null &&
                                scannedBytes - lastReported >= PROGRESS_REPORT_BYTES
                            ) {
                                lastReported = scannedBytes
                                onProgress(
                                    (PREPARATION_PROGRESS *
                                        (scannedBytes.toFloat() / archiveSizeHint.toFloat()))
                                        .coerceIn(0f, PREPARATION_PROGRESS),
                                )
                            }
                        },
                    )
                    archiveBytes = read.archiveBytes
                    zip.closeEntry()
                }
            }

            val parsedManifest = manifestText
                ?: throw PackException("هذه ليست حزمة مكتبة ShadowBooks صالحة.")
            val parsedFiles = packFiles
                ?: throw PackException("الحزمة لا تحتوي ملفات صالحة.")
            directResult ?: run {
                if (hasFileBeforeManifest) onProgress(PREPARATION_PROGRESS)
                ZipInputStream(BufferedInputStream(openPackStream(context, uri))).use { zip ->
                    importZipEntries(
                        context = context,
                        zip = zip,
                        buffer = buffer,
                        packFiles = parsedFiles,
                        expectedManifest = parsedManifest,
                        manifestAlreadyRead = false,
                        initialArchiveBytes = 0L,
                        progressBase = if (hasFileBeforeManifest) PREPARATION_PROGRESS else 0f,
                        onProgress = onProgress,
                    )
                }
            }
        } catch (e: PackException) {
            throw e
        } catch (e: ZipException) {
            throw PackException("ملف ZIP تالف أو غير مكتمل.")
        } catch (e: SecurityException) {
            throw PackException("لا يملك التطبيق إذنًا لقراءة الملف المحدد. اختر الحزمة من جديد.")
        } catch (e: IOException) {
            if (e.isStorageFull()) {
                throw PackException("لا توجد مساحة كافية على الجهاز لإتمام الاستيراد. أفرغ مساحة ثم أعد المحاولة.")
            }
            throw PackException("تعذّرت قراءة الحزمة بالكامل. تأكد من توفر الملف ثم أعد المحاولة.")
        } catch (e: JSONException) {
            throw PackException("بيانات تعريف الحزمة تالفة.")
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            throw PackException("حدث خطأ غير متوقع أثناء استيراد الحزمة. تحقق من الملف ثم أعد المحاولة.")
        }
    }

    private data class ZipReadResult(
        val archiveBytes: Long,
        val sizeMatches: Boolean,
    )

    private fun openPackStream(context: Context, uri: Uri) =
        context.contentResolver.openInputStream(uri)
            ?: throw PackException("تعذّر فتح الملف المختار.")

    private fun querySourceSize(context: Context, uri: Uri): Long? {
        if (uri.scheme == "file") {
            return uri.path?.let { File(it).length() }?.takeIf { it > 0L }
        }
        return try {
            context.contentResolver.query(
                uri,
                arrayOf(OpenableColumns.SIZE),
                null,
                null,
                null,
            )?.use { cursor ->
                val column = cursor.getColumnIndex(OpenableColumns.SIZE)
                if (column < 0 || !cursor.moveToFirst() || cursor.isNull(column)) {
                    null
                } else {
                    cursor.getLong(column).takeIf { it > 0L }
                }
            }
        } catch (_: Exception) {
            null
        }
    }

    private fun readZipEntry(
        zip: ZipInputStream,
        buffer: ByteArray,
        previousArchiveBytes: Long,
        expectedEntryBytes: Long? = null,
        maxEntryBytes: Long = MAX_PACK_UNCOMPRESSED_BYTES,
        output: OutputStream? = null,
        digest: MessageDigest? = null,
        onEntryProgress: ((Long) -> Unit)? = null,
    ): ZipReadResult {
        var archiveBytes = previousArchiveBytes
        var entryBytes = 0L
        var withinExpectedSize = true
        while (true) {
            val count = zip.read(buffer)
            if (count < 0) break
            if (count == 0) continue
            val countLong = count.toLong()
            if (archiveBytes > MAX_PACK_UNCOMPRESSED_BYTES - countLong) {
                throw PackException("يتجاوز حجم الحزمة الحد المسموح به للاستيراد.")
            }
            if (entryBytes > maxEntryBytes - countLong) {
                throw PackException("أحد عناصر الحزمة أكبر من الحد المسموح به.")
            }
            archiveBytes += countLong
            entryBytes += countLong
            if (expectedEntryBytes != null && entryBytes > expectedEntryBytes) {
                withinExpectedSize = false
            }
            if (withinExpectedSize) {
                output?.write(buffer, 0, count)
                digest?.update(buffer, 0, count)
            }
            onEntryProgress?.invoke(entryBytes)
        }
        return ZipReadResult(
            archiveBytes = archiveBytes,
            sizeMatches = withinExpectedSize &&
                (expectedEntryBytes == null || entryBytes == expectedEntryBytes),
        )
    }

    private fun readManifestEntry(
        zip: ZipInputStream,
        buffer: ByteArray,
        previousArchiveBytes: Long,
    ): Pair<String, Long> {
        val bytes = ByteArrayOutputStream()
        val read = readZipEntry(
            zip = zip,
            buffer = buffer,
            previousArchiveBytes = previousArchiveBytes,
            maxEntryBytes = MAX_MANIFEST_BYTES,
            output = bytes,
        )
        return String(bytes.toByteArray(), Charsets.UTF_8) to read.archiveBytes
    }

    private fun parsePackFiles(manifestText: String): List<PackFile> {
        val manifest = JSONObject(manifestText)
        if (manifest.optString("app") != "ShadowBooks" ||
            manifest.optString("kind") != "library-pack"
        ) {
            throw PackException("هذه ليست حزمة مكتبة ShadowBooks صالحة.")
        }
        val filesJson: JSONArray = manifest.optJSONArray("files") ?: JSONArray()
        val destinations = mutableSetOf<String>()
        val files = mutableListOf<PackFile>()
        var totalBytes = 0L
        for (index in 0 until filesJson.length()) {
            val item = filesJson.optJSONObject(index) ?: continue
            val dest = item.optString("dest")
            val size = item.optLong("size", -1L)
            val sha = item.optString("sha256")
            val isValid = isValidDest(dest) && size > 0L && sha.length == 64 &&
                sha.all { it in '0'..'9' || it in 'a'..'f' || it in 'A'..'F' } &&
                (!StoreContent.isExamModelDest(dest) ||
                    size <= ExamModelRepository.MAX_DOWNLOAD_PACK_BYTES.toLong()) &&
                (!StoreContent.isAlarmSoundDest(dest) ||
                    size <= StoreContent.MAX_ALARM_SOUND_BYTES)
            if (!isValid) continue
            if (!destinations.add(dest)) {
                throw PackException("تحتوي الحزمة على مسار ملف مكرر.")
            }
            if (totalBytes > MAX_PACK_UNCOMPRESSED_BYTES - size) {
                throw PackException("يتجاوز حجم الحزمة الحد المسموح به للاستيراد.")
            }
            totalBytes += size
            files += PackFile(dest, size, sha, item.optInt("rev", 1))
        }
        if (files.isEmpty()) throw PackException("الحزمة لا تحتوي ملفات صالحة.")
        return files
    }

    private fun importZipEntries(
        context: Context,
        zip: ZipInputStream,
        buffer: ByteArray,
        packFiles: List<PackFile>,
        expectedManifest: String,
        manifestAlreadyRead: Boolean,
        initialArchiveBytes: Long,
        progressBase: Float,
        onProgress: (Float) -> Unit,
    ): ImportResult {
        val filesByDest = packFiles.associateBy(PackFile::dest)
        val seen = mutableSetOf<String>()
        val total = packFiles.sumOf(PackFile::size).coerceAtLeast(1L)
        var archiveBytes = initialArchiveBytes
        var processed = 0L
        var imported = 0
        var skipped = 0
        var failed = 0
        var manifestSeen = manifestAlreadyRead

        fun reportProgress() {
            val fraction = (processed.toDouble() / total.toDouble()).toFloat()
            onProgress(progressBase + (1f - progressBase) * fraction.coerceIn(0f, 1f))
        }

        var entry = zip.nextEntry
        while (entry != null) {
            when {
                entry.name == MANIFEST_NAME -> {
                    if (manifestSeen) throw PackException("تحتوي الحزمة على تعريف مكرر.")
                    val (text, bytesRead) = readManifestEntry(zip, buffer, archiveBytes)
                    archiveBytes = bytesRead
                    if (text != expectedManifest) {
                        throw PackException("تغيّر محتوى الحزمة أثناء الاستيراد. أعد المحاولة.")
                    }
                    manifestSeen = true
                }
                entry.isDirectory -> {
                    archiveBytes = readZipEntry(zip, buffer, archiveBytes).archiveBytes
                }
                else -> {
                    val packFile = filesByDest[entry.name]
                    if (packFile == null) {
                        archiveBytes = readZipEntry(zip, buffer, archiveBytes).archiveBytes
                    } else {
                        if (!seen.add(packFile.dest)) {
                            throw PackException("تحتوي الحزمة على نسخة مكررة من أحد الملفات.")
                        }
                        val target = StoreContent.localFile(context, packFile.dest)
                        val alreadyGood = target.isFile && target.length() == packFile.size &&
                            sha256Hex(target) == packFile.sha256 &&
                            isValidExamModelPack(packFile.dest, target)
                        if (alreadyGood) {
                            var lastReported = 0L
                            archiveBytes = readZipEntry(
                                zip = zip,
                                buffer = buffer,
                                previousArchiveBytes = archiveBytes,
                                onEntryProgress = { entryBytes ->
                                    if (entryBytes - lastReported >= PROGRESS_REPORT_BYTES) {
                                        lastReported = entryBytes
                                        val visible = processed + entryBytes.coerceAtMost(packFile.size)
                                        val fraction = (visible.toDouble() / total.toDouble()).toFloat()
                                        onProgress(progressBase + (1f - progressBase) * fraction.coerceIn(0f, 1f))
                                    }
                                },
                            ).archiveBytes
                            StoreContent.markInstalled(
                                context,
                                StoreEntry(packFile.dest, packFile.size, packFile.sha256, packFile.rev),
                            )
                            skipped++
                        } else {
                            val parent = target.parentFile
                            if (parent != null && !parent.isDirectory && !parent.mkdirs()) {
                                throw IOException("Could not create the destination directory.")
                            }
                            val partial = File(target.path + ".importing")
                            if (partial.exists() && !partial.delete()) {
                                throw IOException("Could not remove an incomplete imported file.")
                            }
                            try {
                                val digest = MessageDigest.getInstance("SHA-256")
                                var lastReported = 0L
                                val copied = BufferedOutputStream(FileOutputStream(partial)).use { output ->
                                    readZipEntry(
                                        zip = zip,
                                        buffer = buffer,
                                        previousArchiveBytes = archiveBytes,
                                        expectedEntryBytes = packFile.size,
                                        output = output,
                                        digest = digest,
                                        onEntryProgress = { entryBytes ->
                                            if (entryBytes - lastReported >= PROGRESS_REPORT_BYTES) {
                                                lastReported = entryBytes
                                                val visible = processed + entryBytes.coerceAtMost(packFile.size)
                                                val fraction = (visible.toDouble() / total.toDouble()).toFloat()
                                                onProgress(progressBase + (1f - progressBase) * fraction.coerceIn(0f, 1f))
                                            }
                                        },
                                    )
                                }
                                archiveBytes = copied.archiveBytes
                                val digestMatches = copied.sizeMatches &&
                                    digest.digest().toHex() == packFile.sha256
                                val contentIsValid = digestMatches &&
                                    isValidExamModelPack(packFile.dest, partial)
                                if (!contentIsValid) {
                                    failed++
                                } else {
                                    if (target.exists() && !target.delete()) {
                                        throw IOException("Could not replace an existing imported file.")
                                    }
                                    if (!partial.renameTo(target)) {
                                        partial.copyTo(target, overwrite = true)
                                    }
                                    StoreContent.markInstalled(
                                        context,
                                        StoreEntry(packFile.dest, packFile.size, packFile.sha256, packFile.rev),
                                    )
                                    imported++
                                }
                            } finally {
                                partial.delete()
                            }
                        }
                        processed += packFile.size
                        reportProgress()
                    }
                }
            }
            zip.closeEntry()
            entry = zip.nextEntry
        }

        if (!manifestSeen) throw PackException("هذه ليست حزمة مكتبة ShadowBooks صالحة.")
        for (packFile in packFiles) {
            if (packFile.dest in seen) continue
            val target = StoreContent.localFile(context, packFile.dest)
            val alreadyGood = target.isFile && target.length() == packFile.size &&
                sha256Hex(target) == packFile.sha256 &&
                isValidExamModelPack(packFile.dest, target)
            if (alreadyGood) {
                StoreContent.markInstalled(
                    context,
                    StoreEntry(packFile.dest, packFile.size, packFile.sha256, packFile.rev),
                )
                skipped++
            } else {
                failed++
            }
            processed += packFile.size
            reportProgress()
        }
        return ImportResult(imported, skipped, failed)
    }

    private fun Throwable.isStorageFull(): Boolean {
        var current: Throwable? = this
        while (current != null) {
            val message = current.message.orEmpty().lowercase()
            if ("enospc" in message || "no space left" in message ||
                "not enough space" in message || "disk full" in message
            ) return true
            current = current.cause
        }
        return false
    }

    private fun isValidDest(dest: String): Boolean = StoreContent.isSupportedDest(dest)

    private fun isValidExamModelPack(dest: String, file: File): Boolean {
        if (!StoreContent.isExamModelDest(dest)) return true
        return runCatching {
            val subjectNumber = checkNotNull(StoreContent.examModelSubjectNumber(dest))
            ExamModelRepository.parseDownloadedModelPack(
                file.readText(Charsets.UTF_8),
                expectedSubjectNumber = subjectNumber,
            )
        }.isSuccess
    }

    private fun sha256Hex(file: File): String {
        val digest = MessageDigest.getInstance("SHA-256")
        BufferedInputStream(FileInputStream(file)).use { input ->
            val buffer = ByteArray(BUFFER)
            while (true) {
                val count = input.read(buffer)
                if (count < 0) break
                digest.update(buffer, 0, count)
            }
        }
        return digest.digest().toHex()
    }

    private fun ByteArray.toHex(): String =
        joinToString("") { "%02x".format(it) }
}
