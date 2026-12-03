package com.shadowbooks.ui

import android.content.Context
import org.json.JSONObject

/** Persistent navigation snapshot used when Android recreates the process after backgrounding. */
internal data class AppSessionSnapshot(
    val destination: String,
    val bookNumber: Int,
    val volumeFile: String,
    val readerTitle: String,
    val readerDescription: String,
    val readerContentUri: String,
    val readerFromResources: Boolean,
    val readerFromBookDetails: Boolean,
    val readerFromDevicePdfs: Boolean,
    val readerFromStore: Boolean,
    val studyBookNumberFilter: Int?,
    val studyKind: String,
    val studyChooserCategory: Int?,
    val studyChoosingGoldenUnits: Boolean,
    val storeReturnDestination: String,
    val automaticQuizReturnDestination: String,
    val storeSection: Int,
)

internal object AppSessionStore {
    private const val PREFS = "app_session"
    private const val KEY_SNAPSHOT = "snapshot_v1"
    private var latest: AppSessionSnapshot? = null

    fun load(context: Context): AppSessionSnapshot? {
        val raw = context.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .getString(KEY_SNAPSHOT, null) ?: return null
        return runCatching {
            val json = JSONObject(raw)
            AppSessionSnapshot(
                destination = json.optString("destination", "Welcome"),
                bookNumber = json.optInt("bookNumber", 0),
                volumeFile = json.optString("volumeFile"),
                readerTitle = json.optString("readerTitle"),
                readerDescription = json.optString("readerDescription"),
                readerContentUri = json.optString("readerContentUri"),
                readerFromResources = json.optBoolean("readerFromResources", false),
                readerFromBookDetails = json.optBoolean("readerFromBookDetails", false),
                readerFromDevicePdfs = json.optBoolean("readerFromDevicePdfs", false),
                readerFromStore = json.optBoolean("readerFromStore", false),
                studyBookNumberFilter = if (json.has("studyBookNumberFilter") && !json.isNull("studyBookNumberFilter")) {
                    json.optInt("studyBookNumberFilter")
                } else null,
                studyKind = json.optString("studyKind", "Exam"),
                studyChooserCategory = if (json.has("studyChooserCategory") && !json.isNull("studyChooserCategory")) {
                    json.optInt("studyChooserCategory")
                } else null,
                studyChoosingGoldenUnits = json.optBoolean("studyChoosingGoldenUnits", false),
                storeReturnDestination = json.optString("storeReturnDestination", "Library"),
                automaticQuizReturnDestination = json.optString("automaticQuizReturnDestination", "BookDetails"),
                storeSection = json.optInt("storeSection", 0),
            ).also { latest = it }
        }.getOrNull()
    }

    fun save(context: Context, snapshot: AppSessionSnapshot) {
        latest = snapshot
        context.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .edit()
            .putString(KEY_SNAPSHOT, snapshot.toJson().toString())
            .apply()
    }

    /** Flush pending SharedPreferences.apply writes when the Activity enters the background. */
    fun flush(context: Context) {
        if (latest == null) return
        context.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .edit()
            .putLong("flush_marker", System.currentTimeMillis())
            .commit()
    }

    /** Only an explicitly confirmed full exit calls this. Backgrounding never clears the snapshot. */
    fun clear(context: Context) {
        latest = null
        context.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .edit()
            .remove(KEY_SNAPSHOT)
            .commit()
    }

    private fun AppSessionSnapshot.toJson() = JSONObject()
        .put("destination", destination)
        .put("bookNumber", bookNumber)
        .put("volumeFile", volumeFile)
        .put("readerTitle", readerTitle)
        .put("readerDescription", readerDescription)
        .put("readerContentUri", readerContentUri)
        .put("readerFromResources", readerFromResources)
        .put("readerFromBookDetails", readerFromBookDetails)
        .put("readerFromDevicePdfs", readerFromDevicePdfs)
        .put("readerFromStore", readerFromStore)
        .put("studyBookNumberFilter", studyBookNumberFilter ?: JSONObject.NULL)
        .put("studyKind", studyKind)
        .put("studyChooserCategory", studyChooserCategory ?: JSONObject.NULL)
        .put("studyChoosingGoldenUnits", studyChoosingGoldenUnits)
        .put("storeReturnDestination", storeReturnDestination)
        .put("automaticQuizReturnDestination", automaticQuizReturnDestination)
        .put("storeSection", storeSection)
}
