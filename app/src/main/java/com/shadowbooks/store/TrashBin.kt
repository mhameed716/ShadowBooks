package com.shadowbooks.store

import android.content.Context
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.setValue
import java.io.File
import java.util.Locale
import java.util.concurrent.atomic.AtomicInteger
import org.json.JSONArray
import org.json.JSONObject

/** Why a store file copy is sitting in the trash. */
enum class TrashReason {
    DELETED,
    REPLACED_BY_UPDATE,
    SWAPPED_ON_RESTORE,
    ;

    companion object {
        fun fromStored(value: String?): TrashReason =
            entries.firstOrNull { it.name == value } ?: DELETED
    }
}

/** Outcome of restoring a file from the trash. */
data class TrashRestoreResult(
    val success: Boolean,
    val swappedCurrentToTrash: Boolean = false,
    val hasNewerUpdate: Boolean = false,
)

/** One file resting in the trash: where it belongs, its revision, digest, and when it moved there. */
data class TrashItem(
    val id: String,
    val dest: String,
    val size: Long,
    val deletedAt: Long,
    val rev: Int = 0,
    val sha256: String = "",
    val reason: TrashReason = TrashReason.DELETED,
) {
    val fileName: String get() = dest.substringAfterLast('/')
}

/** A PDF moved to Android's recoverable MediaStore trash; its original content URI remains intact. */
data class DeviceTrashItem(
    val id: String,
    val uri: String,
    val displayName: String,
    val size: Long,
    val deletedAt: Long,
)

/**
 * سلة المحذوفات:
 * - Deleting a downloaded file moves it here with its installed revision & digest.
 * - Updating a downloaded file archives the replaced older version here automatically.
 * - Restoring a version when another copy is already live moves the live copy into
 *   the trash so the student can freely switch back and forth without losing bytes.
 * - On restore, the file's real SHA-256 and byte size are verified against the cached
 *   catalog so an older file is never falsely marked as up to date.
 * - Anything older than 30 days is purged automatically when the app starts.
 */
object TrashBin {
    private const val RETENTION_MILLIS = 30L * 24 * 60 * 60 * 1000
    private val idSequence = AtomicInteger(0)

    /** Bumped on every change so the settings UI refreshes. */
    var version by mutableIntStateOf(0)
        private set

    @Synchronized
    fun items(context: Context): List<TrashItem> =
        readIndex(context).sortedByDescending(TrashItem::deletedAt)

    @Synchronized
    fun deviceItems(context: Context): List<DeviceTrashItem> =
        readDeviceIndex(context).sortedByDescending(DeviceTrashItem::deletedAt)

    @Synchronized
    fun totalBytes(context: Context): Long =
        readIndex(context).sumOf(TrashItem::size) + readDeviceIndex(context).sumOf(DeviceTrashItem::size)

    @Synchronized
    fun count(context: Context): Int = readIndex(context).size + readDeviceIndex(context).size

    /**
     * Pure revision resolver for restored trash copies.
     * Grants [catalogRev] only when BOTH byte size and SHA-256 match the catalog entry;
     * otherwise guarantees the restored file stays strictly below [catalogRev] when
     * a catalog entry exists, or preserves [savedRev] when offline without a catalog.
     */
    internal fun resolveRestoredRev(
        savedRev: Int,
        restoredSize: Long,
        restoredSha256: String,
        catalogSize: Long?,
        catalogRev: Int?,
        catalogSha256: String?,
    ): Int {
        val safeSaved = savedRev.coerceAtLeast(0)
        if (catalogRev == null || catalogSize == null || catalogSha256.isNullOrBlank()) {
            return safeSaved
        }
        val matchesCatalog = restoredSize == catalogSize &&
            restoredSha256.isNotBlank() &&
            restoredSha256.equals(catalogSha256, ignoreCase = true)
        return if (matchesCatalog) {
            catalogRev.coerceAtLeast(0)
        } else {
            minOf(safeSaved, (catalogRev - 1).coerceAtLeast(0))
        }
    }

    /** Adds a phone PDF only after Android confirms its move into MediaStore trash. */
    @Synchronized
    fun addDeviceFile(context: Context, uri: String, displayName: String, size: Long = 0L): DeviceTrashItem {
        val deletedAt = System.currentTimeMillis()
        val item = DeviceTrashItem(
            id = "device_${deletedAt}_${uri.hashCode()}",
            uri = uri,
            displayName = displayName,
            size = size.coerceAtLeast(0L),
            deletedAt = deletedAt,
        )
        val index = readDeviceIndex(context).filterNot { it.uri == uri }.toMutableList()
        index += item
        writeDeviceIndex(context, index)
        version++
        return item
    }

    @Synchronized
    fun removeDeviceFile(context: Context, item: DeviceTrashItem) {
        writeDeviceIndex(context, readDeviceIndex(context).filterNot { it.id == item.id })
        version++
    }

    /** Moves a downloaded file into the trash, keeping its installed revision and digest. */
    @Synchronized
    fun moveToTrash(context: Context, entry: StoreEntry): Boolean {
        val source = StoreContent.localFile(context, entry.dest)
        if (!source.isFile) return false
        val installedRev = StoreContent.installedRev(context, entry.dest)
        val installedSha = StoreContent.installedSha256(context, entry.dest)
        val archived = archiveFileLocked(
            context = context,
            source = source,
            dest = entry.dest,
            rev = installedRev,
            sha256 = installedSha,
            reason = TrashReason.DELETED,
        ) ?: return false
        File(source.path + ".part").delete()
        File(source.path + ".parts").delete()
        StoreContent.detach(context, entry)
        // Only suppress unused variable warning; archived is already indexed.
        if (archived.id.isNotEmpty()) version++
        return true
    }

    /**
     * Archives an existing live file right before replacing it with a verified update.
     * Does NOT detach the install registry because the caller immediately installs the new copy.
     */
    @Synchronized
    internal fun archiveReplaced(
        context: Context,
        liveFile: File,
        dest: String,
        previousRev: Int,
        previousSha256: String,
        reason: TrashReason = TrashReason.REPLACED_BY_UPDATE,
    ): TrashItem? {
        val archived = archiveFileLocked(
            context = context,
            source = liveFile,
            dest = dest,
            rev = previousRev,
            sha256 = previousSha256,
            reason = reason,
        ) ?: return null
        version++
        return archived
    }

    /** Restores an archived copy straight back to [target] if installing a replacement fails. */
    @Synchronized
    internal fun rollbackArchive(context: Context, archived: TrashItem, target: File): Boolean {
        val source = File(trashDir(context), archived.id)
        if (!source.isFile) return false
        target.parentFile?.mkdirs()
        if (target.exists()) target.delete()
        if (!moveFile(source, target)) return false
        removeFromIndex(context, archived)
        version++
        return true
    }

    /**
     * Restores [item] to its catalog destination.
     * - If another version is already live at that destination, moves the live version into
     *   the trash (`SWAPPED_ON_RESTORE`) so the student can switch back at any time.
     * - Computes the restored file's real SHA-256 and checks it against the cached catalog
     *   before updating the install registry so old content never masquerades as current.
     *
     * Call off the main thread for large PDFs.
     */
    @Synchronized
    fun restore(context: Context, item: TrashItem): TrashRestoreResult {
        val source = File(trashDir(context), item.id)
        if (!source.isFile) {
            removeFromIndex(context, item)
            version++
            return TrashRestoreResult(success = false)
        }
        val target = StoreContent.localFile(context, item.dest)
        target.parentFile?.mkdirs()

        // Clear any leftover partial download for this destination before swapping.
        StoreDownloader.cancel(item.dest)
        File(target.path + ".part").delete()
        File(target.path + ".parts").delete()

        var swappedItem: TrashItem? = null
        if (target.isFile) {
            val currentRev = StoreContent.installedRev(context, item.dest)
            val currentSha = StoreContent.installedSha256(context, item.dest)
                .ifBlank { runCatching { StoreContent.sha256Hex(target) }.getOrDefault("") }
            swappedItem = archiveFileLocked(
                context = context,
                source = target,
                dest = item.dest,
                rev = currentRev,
                sha256 = currentSha,
                reason = TrashReason.SWAPPED_ON_RESTORE,
            )
            if (swappedItem == null) {
                return TrashRestoreResult(success = false)
            }
        }

        if (!moveFile(source, target)) {
            swappedItem?.let { archived ->
                val archivedFile = File(trashDir(context), archived.id)
                if (archivedFile.isFile && moveFile(archivedFile, target)) {
                    removeFromIndex(context, archived)
                }
            }
            return TrashRestoreResult(success = false)
        }

        val restoredSize = target.length()
        val restoredSha = runCatching { StoreContent.sha256Hex(target) }.getOrDefault("")
        val catalogEntry = StoreContent.cachedCatalog(context).firstOrNull { it.dest == item.dest }
        val resolvedRev = resolveRestoredRev(
            savedRev = item.rev,
            restoredSize = restoredSize,
            restoredSha256 = restoredSha,
            catalogSize = catalogEntry?.size,
            catalogRev = catalogEntry?.rev,
            catalogSha256 = catalogEntry?.sha256,
        )
        StoreContent.markInstalled(
            context,
            StoreEntry(item.dest, restoredSize, restoredSha, resolvedRev),
        )
        StoreDownloader.forget(item.dest)
        removeFromIndex(context, item)
        version++

        val hasNewer = catalogEntry != null && StoreContent.hasUpdate(context, catalogEntry)
        return TrashRestoreResult(
            success = true,
            swappedCurrentToTrash = swappedItem != null,
            hasNewerUpdate = hasNewer,
        )
    }

    @Synchronized
    fun deleteForever(context: Context, item: TrashItem) {
        File(trashDir(context), item.id).delete()
        removeFromIndex(context, item)
        version++
    }

    @Synchronized
    fun emptyAll(context: Context) {
        readIndex(context).forEach { File(trashDir(context), it.id).delete() }
        writeIndex(context, emptyList())
        version++
    }

    /** Monthly auto-empty, run at app start: purge anything older than 30 days. */
    @Synchronized
    fun purgeExpired(context: Context) {
        val cutoff = System.currentTimeMillis() - RETENTION_MILLIS
        val index = readIndex(context)
        val expired = index.filter { it.deletedAt < cutoff }
        val deviceIndex = readDeviceIndex(context)
        val expiredDevice = deviceIndex.filter { it.deletedAt < cutoff }
        if (expired.isEmpty() && expiredDevice.isEmpty()) return
        expired.forEach { File(trashDir(context), it.id).delete() }
        writeIndex(context, index - expired.toSet())
        writeDeviceIndex(context, deviceIndex - expiredDevice.toSet())
        version++
    }

    // ------------------------------------------------------------ internals

    private fun archiveFileLocked(
        context: Context,
        source: File,
        dest: String,
        rev: Int,
        sha256: String,
        reason: TrashReason,
    ): TrashItem? {
        if (!source.isFile) return null
        val deletedAt = System.currentTimeMillis()
        val id = "${deletedAt}_${idSequence.incrementAndGet()}__${dest.replace('/', '_')}"
        val target = File(trashDir(context), id)
        if (!moveFile(source, target)) return null
        val item = TrashItem(
            id = id,
            dest = dest,
            size = target.length(),
            deletedAt = deletedAt,
            rev = rev.coerceAtLeast(0),
            sha256 = sha256.trim().lowercase(Locale.US),
            reason = reason,
        )
        val index = readIndex(context).toMutableList()
        index += item
        writeIndex(context, index)
        return item
    }

    private fun moveFile(source: File, target: File): Boolean =
        source.renameTo(target) || run {
            try {
                source.copyTo(target, overwrite = true)
                source.delete()
                true
            } catch (_: Exception) {
                false
            }
        }

    private fun trashDir(context: Context): File =
        File(context.filesDir, "trash").apply { mkdirs() }

    private fun indexFile(context: Context): File = File(trashDir(context), "index.json")

    private fun deviceIndexFile(context: Context): File = File(trashDir(context), "device-index.json")

    private fun readDeviceIndex(context: Context): List<DeviceTrashItem> {
        val file = deviceIndexFile(context)
        if (!file.isFile) return emptyList()
        return runCatching {
            val array = JSONObject(file.readText(Charsets.UTF_8)).optJSONArray("items") ?: JSONArray()
            buildList {
                for (index in 0 until array.length()) {
                    val item = array.optJSONObject(index) ?: continue
                    val id = item.optString("id")
                    val uri = item.optString("uri")
                    val name = item.optString("displayName")
                    if (id.isNotBlank() && uri.startsWith("content://") && name.isNotBlank()) {
                        add(
                            DeviceTrashItem(
                                id = id,
                                uri = uri,
                                displayName = name,
                                size = item.optLong("size", 0L).coerceAtLeast(0L),
                                deletedAt = item.optLong("deletedAt", 0L),
                            ),
                        )
                    }
                }
            }.distinctBy(DeviceTrashItem::id)
        }.getOrDefault(emptyList())
    }

    private fun writeDeviceIndex(context: Context, items: List<DeviceTrashItem>) {
        runCatching {
            val array = JSONArray()
            items.forEach { item ->
                array.put(
                    JSONObject()
                        .put("id", item.id)
                        .put("uri", item.uri)
                        .put("displayName", item.displayName)
                        .put("size", item.size)
                        .put("deletedAt", item.deletedAt),
                )
            }
            deviceIndexFile(context).writeText(JSONObject().put("items", array).toString(), Charsets.UTF_8)
        }
    }

    private fun removeFromIndex(context: Context, item: TrashItem) {
        writeIndex(context, readIndex(context).filterNot { it.id == item.id })
    }

    private fun readIndex(context: Context): List<TrashItem> {
        val file = indexFile(context)
        if (!file.isFile) return emptyList()
        return try {
            val array = JSONObject(file.readText(Charsets.UTF_8)).optJSONArray("items")
                ?: JSONArray()
            buildList {
                for (i in 0 until array.length()) {
                    val item = array.optJSONObject(i) ?: continue
                    val id = item.optString("id")
                    val dest = item.optString("dest")
                    if (id.isNotBlank() && StoreContent.isSupportedDest(dest)) {
                        add(
                            TrashItem(
                                id = id,
                                dest = dest,
                                size = item.optLong("size", 0L),
                                deletedAt = item.optLong("deletedAt", 0L),
                                rev = item.optInt("rev", 0).coerceAtLeast(0),
                                sha256 = item.optString("sha256").trim().lowercase(Locale.US),
                                reason = TrashReason.fromStored(item.optString("reason")),
                            ),
                        )
                    }
                }
            }
        } catch (_: Exception) {
            emptyList()
        }
    }

    private fun writeIndex(context: Context, items: List<TrashItem>) {
        try {
            val array = JSONArray()
            items.forEach { item ->
                array.put(
                    JSONObject()
                        .put("id", item.id)
                        .put("dest", item.dest)
                        .put("size", item.size)
                        .put("deletedAt", item.deletedAt)
                        .put("rev", item.rev)
                        .put("sha256", item.sha256)
                        .put("reason", item.reason.name),
                )
            }
            indexFile(context).writeText(
                JSONObject().put("items", array).toString(),
                Charsets.UTF_8,
            )
        } catch (_: Exception) {
            // A lost index orphans trashed bytes, never live content.
        }
    }
}
