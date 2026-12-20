package com.shadowbooks.store

import android.content.ClipData
import android.content.ContentValues
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.core.content.FileProvider
import com.shadowbooks.data.ExamModelRepository
import java.io.BufferedInputStream
import java.io.BufferedOutputStream
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.io.IOException
import java.security.MessageDigest
import java.util.zip.Deflater
import java.util.zip.ZipEntry
import java.util.zip.ZipFile
import java.util.zip.ZipOutputStream
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONArray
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
        val total = entries.sumOf(StoreEntry::size).coerceAtLeast(1L)
        var written = 0L
        val packFiles = mutableListOf<PackFile>()

        val shareDir = File(context.cacheDir, "share").apply { mkdirs() }
        val outFile = File(shareDir, PACK_FILE_NAME)
        outFile.delete()
        ZipOutputStream(BufferedOutputStream(FileOutputStream(outFile))).use { zip ->
            zip.setLevel(Deflater.NO_COMPRESSION)
            val buffer = ByteArray(BUFFER)
            for (entry in entries) {
                val source = StoreContent.localFile(context, entry.dest)
                if (!source.isFile) continue
                val digest = MessageDigest.getInstance("SHA-256")
                zip.putNextEntry(ZipEntry(entry.dest))
                BufferedInputStream(FileInputStream(source)).use { input ->
                    while (true) {
                        val count = input.read(buffer)
                        if (count < 0) break
                        zip.write(buffer, 0, count)
                        digest.update(buffer, 0, count)
                        written += count
                    }
                }
                zip.closeEntry()
                packFiles += PackFile(
                    dest = entry.dest,
                    size = source.length(),
                    sha256 = digest.digest().toHex(),
                    rev = maxOf(entry.rev, 1),
                )
                onProgress((written.toFloat() / total).coerceIn(0f, 1f))
            }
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
            zip.putNextEntry(ZipEntry(MANIFEST_NAME))
            zip.write(manifest.toString().toByteArray(Charsets.UTF_8))
            zip.closeEntry()
        }
        if (packFiles.isEmpty()) {
            outFile.delete()
            throw PackException("لا توجد ملفات منزّلة بعد.")
        }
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
        val importDir = File(context.cacheDir, "import").apply { mkdirs() }
        val temp = File(importDir, "pack-${System.currentTimeMillis()}.zip")
        try {
            val input = context.contentResolver.openInputStream(uri)
                ?: throw PackException("تعذر فتح الملف المختار.")
            BufferedOutputStream(FileOutputStream(temp)).use { output ->
                input.use { it.copyTo(output, BUFFER) }
            }
            ZipFile(temp).use { zip ->
                val manifestEntry = zip.getEntry(MANIFEST_NAME)
                    ?: throw PackException("هذه ليست حزمة مكتبة ShadowBooks صالحة.")
                val manifest = JSONObject(
                    zip.getInputStream(manifestEntry).bufferedReader(Charsets.UTF_8)
                        .use { it.readText() },
                )
                if (manifest.optString("app") != "ShadowBooks" ||
                    manifest.optString("kind") != "library-pack"
                ) {
                    throw PackException("هذه ليست حزمة مكتبة ShadowBooks صالحة.")
                }
                val filesJson: JSONArray = manifest.optJSONArray("files") ?: JSONArray()
                val packFiles = buildList {
                    for (i in 0 until filesJson.length()) {
                        val item = filesJson.optJSONObject(i) ?: continue
                        val dest = item.optString("dest")
                        val size = item.optLong("size", -1L)
                        val sha = item.optString("sha256")
                        if (isValidDest(dest) && size > 0 && sha.length == 64 &&
                            (!StoreContent.isExamModelDest(dest) ||
                                size <= ExamModelRepository.MAX_DOWNLOAD_PACK_BYTES.toLong()) &&
                            (!StoreContent.isAlarmSoundDest(dest) ||
                                size <= StoreContent.MAX_ALARM_SOUND_BYTES)
                        ) {
                            add(PackFile(dest, size, sha, item.optInt("rev", 1)))
                        }
                    }
                }
                if (packFiles.isEmpty()) {
                    throw PackException("الحزمة لا تحتوي ملفات صالحة.")
                }
                val total = packFiles.sumOf(PackFile::size).coerceAtLeast(1L)
                var processed = 0L
                var imported = 0
                var skipped = 0
                var failed = 0
                val buffer = ByteArray(BUFFER)
                for (packFile in packFiles) {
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
                        processed += packFile.size
                        onProgress((processed.toFloat() / total).coerceIn(0f, 1f))
                        continue
                    }
                    val zipEntry = zip.getEntry(packFile.dest)
                    if (zipEntry == null) {
                        failed++
                        processed += packFile.size
                        continue
                    }
                    target.parentFile?.mkdirs()
                    val partial = File(target.path + ".importing")
                    val digest = MessageDigest.getInstance("SHA-256")
                    var bytes = 0L
                    BufferedOutputStream(FileOutputStream(partial)).use { output ->
                        zip.getInputStream(zipEntry).use { entryInput ->
                            while (true) {
                                val count = entryInput.read(buffer)
                                if (count < 0) break
                                val nextSize = bytes + count
                                if (nextSize > packFile.size ||
                                    (StoreContent.isExamModelDest(packFile.dest) &&
                                        nextSize > ExamModelRepository.MAX_DOWNLOAD_PACK_BYTES) ||
                                    (StoreContent.isAlarmSoundDest(packFile.dest) &&
                                        nextSize > StoreContent.MAX_ALARM_SOUND_BYTES)
                                ) {
                                    break
                                }
                                output.write(buffer, 0, count)
                                digest.update(buffer, 0, count)
                                bytes = nextSize
                            }
                        }
                    }
                    val digestMatches = bytes == packFile.size && digest.digest().toHex() == packFile.sha256
                    val contentIsValid = digestMatches && isValidExamModelPack(packFile.dest, partial)
                    if (!contentIsValid) {
                        partial.delete()
                        failed++
                    } else {
                        if (target.exists()) target.delete()
                        if (!partial.renameTo(target)) {
                            partial.copyTo(target, overwrite = true)
                            partial.delete()
                        }
                        StoreContent.markInstalled(
                            context,
                            StoreEntry(packFile.dest, packFile.size, packFile.sha256, packFile.rev),
                        )
                        imported++
                    }
                    processed += packFile.size
                    onProgress((processed.toFloat() / total).coerceIn(0f, 1f))
                }
                ImportResult(imported, skipped, failed)
            }
        } finally {
            temp.delete()
        }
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
