package com.shadowbooks.data

import android.content.Context
import android.content.SharedPreferences
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import java.security.MessageDigest
import org.json.JSONObject

/** Last opened document for the shortcut; each document ALSO has its own durable page. */
data class LastRead(
    val fileName: String,
    val title: String,
    val description: String,
    val contentUri: String,
    /** library | resources | store | device */
    val origin: String,
    val bookNumber: Int,
    /** Zero-based physical PDF page (including the final page). */
    val page: Int,
)

/** Titles and entry points are not identities. Phone documents are identified by their URI. */
internal fun readingDocumentKey(fileName: String, contentUri: String = ""): String {
    val identity = if (contentUri.isNotBlank()) "uri:$contentUri" else "file:$fileName"
    return MessageDigest.getInstance("SHA-256").digest(identity.toByteArray(Charsets.UTF_8))
        .joinToString("") { byte -> "%02x".format(byte.toInt() and 0xff) }
}

internal fun clampReadingPage(page: Int, pageCount: Int): Int =
    if (pageCount <= 0) 0 else page.coerceIn(0, pageCount - 1)

/** Preference-backed logic is separately testable, including legacy migration and late callbacks. */
internal class ReadingProgressRepository(private val prefs: SharedPreferences) {
    private fun pageKey(fileName: String, contentUri: String) = "page_${readingDocumentKey(fileName, contentUri)}"

    fun lastRead(): LastRead? = runCatching {
        val raw = prefs.getString("last", null) ?: return@runCatching null
        val json = JSONObject(raw)
        val fileName = json.optString("fileName")
        if (fileName.isBlank()) return@runCatching null
        LastRead(fileName, json.optString("title"), json.optString("description"),
            json.optString("contentUri"), json.optString("origin", "resources"),
            json.optInt("bookNumber", 0), json.optInt("page", 0).coerceAtLeast(0))
    }.getOrNull()

    fun pageFor(fileName: String, contentUri: String = ""): Int {
        val key = pageKey(fileName, contentUri)
        val stored = runCatching { if (prefs.contains(key)) prefs.getInt(key, -1) else -1 }.getOrDefault(-1)
        if (stored >= 0) return stored
        // The previous app stored only one last-read JSON record. Preserve that page on upgrade.
        return lastRead()?.takeIf { readingDocumentKey(it.fileName, it.contentUri) == readingDocumentKey(fileName, contentUri) }
            ?.page ?: 0
    }

    fun save(record: LastRead) {
        if (record.fileName.isBlank()) return
        val safe = record.copy(page = record.page.coerceAtLeast(0))
        prefs.edit().putString("last", encode(safe))
            .putInt(pageKey(safe.fileName, safe.contentUri), safe.page).apply()
    }

    /** A disposed reader may finish saving AFTER another document opened; never move its shortcut. */
    fun updatePage(fileName: String, contentUri: String, page: Int): LastRead? {
        if (page < 0 || fileName.isBlank()) return null
        val current = lastRead()
        val updated = current?.takeIf {
            readingDocumentKey(it.fileName, it.contentUri) == readingDocumentKey(fileName, contentUri)
        }?.copy(page = page)
        val editor = prefs.edit().putInt(pageKey(fileName, contentUri), page)
        if (updated != null) editor.putString("last", encode(updated))
        editor.apply()
        return updated
    }

    /** Flushes outstanding apply() writes at reader exit/background without inventing a page. */
    fun flush() { prefs.edit().putLong("flush_marker", System.currentTimeMillis()).commit() }

    private fun encode(record: LastRead): String = JSONObject()
        .put("fileName", record.fileName).put("title", record.title)
        .put("description", record.description).put("contentUri", record.contentUri)
        .put("origin", record.origin).put("bookNumber", record.bookNumber).put("page", record.page).toString()
}

object LastReadStore {
    private const val PREFS = "reading_last"

    var lastRead by mutableStateOf<LastRead?>(null)
        private set
    private var loaded = false
    private fun repository(context: Context) = ReadingProgressRepository(
        context.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE),
    )

    @Synchronized
    fun peek(context: Context): LastRead? {
        if (!loaded) {
            lastRead = load(context)
            loaded = true
        }
        return lastRead
    }

    @Synchronized
    fun load(context: Context): LastRead? = repository(context).lastRead()

    @Synchronized
    fun pageFor(context: Context, fileName: String, contentUri: String = ""): Int =
        repository(context).pageFor(fileName, contentUri)

    @Synchronized
    fun save(context: Context, record: LastRead) {
        if (record.fileName.isBlank()) return
        repository(context).save(record)
        lastRead = record.copy(page = record.page.coerceAtLeast(0))
        loaded = true
    }

    @Synchronized
    fun updatePage(context: Context, fileName: String, contentUri: String, page: Int) {
        repository(context).updatePage(fileName, contentUri, page)?.let {
            lastRead = it
            loaded = true
        }
    }

    @Synchronized
    fun flush(context: Context) { repository(context).flush() }
}
