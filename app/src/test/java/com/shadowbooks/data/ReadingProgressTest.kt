package com.shadowbooks.data

import android.content.SharedPreferences
import java.lang.reflect.Proxy
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test

class ReadingProgressTest {
    private fun record(file: String, page: Int, uri: String = "", origin: String = "library") =
        LastRead(file, "عنوان $file", "وصف", uri, origin, 6, page)

    @Test fun keepsEveryBookSummaryAndDevicePdfAfterOpeningOtherFiles() {
        val disk = MemoryPreferences()
        val store = ReadingProgressRepository(disk.prefs)
        store.save(record("arabic.pdf", 44))
        store.save(record("study/summaries/arabic.pdf", 75, origin = "resources"))
        store.save(record("device-key", 12, "content://documents/42", "device"))
        assertEquals(44, store.pageFor("arabic.pdf"))
        assertEquals(75, store.pageFor("study/summaries/arabic.pdf"))
        assertEquals(12, store.pageFor("device-key", "content://documents/42"))
        assertEquals(0, store.pageFor("new-book.pdf"))
        // Simulate a fresh repository after process/activity recreation.
        val reopened = ReadingProgressRepository(disk.prefs)
        assertEquals(44, reopened.pageFor("arabic.pdf"))
        assertEquals(75, reopened.pageFor("study/summaries/arabic.pdf"))
        assertEquals("device-key", reopened.lastRead()?.fileName)
    }

    @Test fun sameFileFromStoreAndLibraryHasOnePositionRegardlessOfTitle() {
        val store = ReadingProgressRepository(MemoryPreferences().prefs)
        store.save(record("arabic.pdf", 28, origin = "store"))
        val library = record("arabic.pdf", store.pageFor("arabic.pdf"), origin = "library").copy(title = "اسم جديد")
        store.save(library)
        assertEquals(28, store.pageFor("arabic.pdf"))
        assertEquals(library, store.lastRead())
    }

    @Test fun identicallyNamedPhoneFilesHaveIndependentUriPositions() {
        val store = ReadingProgressRepository(MemoryPreferences().prefs)
        store.save(record("lesson.pdf", 9, "content://documents/one", "device"))
        store.save(record("lesson.pdf", 81, "content://documents/two", "device"))
        assertEquals(9, store.pageFor("lesson.pdf", "content://documents/one"))
        assertEquals(81, store.pageFor("lesson.pdf", "content://documents/two"))
        assertEquals(9, store.pageFor("renamed.pdf", "content://documents/one"))
    }

    @Test fun pathsNotJustBasenamesIdentifyBooksAndSummaries() {
        val store = ReadingProgressRepository(MemoryPreferences().prefs)
        store.save(record("one/lesson.pdf", 10))
        store.save(record("two/lesson.pdf", 30))
        assertEquals(10, store.pageFor("one/lesson.pdf"))
        assertEquals(30, store.pageFor("two/lesson.pdf"))
    }

    @Test fun legacyLastReadPageIsPreservedWhenUpgrading() {
        val disk = MemoryPreferences()
        disk.values["last"] = JSONObject().put("fileName", "old.pdf").put("title", "القديم")
            .put("page", 63).toString()
        val store = ReadingProgressRepository(disk.prefs)
        assertEquals(63, store.pageFor("old.pdf"))
        assertEquals(0, store.pageFor("other.pdf"))
        store.save(record("old.pdf", store.pageFor("old.pdf")))
        store.save(record("other.pdf", 3))
        assertEquals(63, ReadingProgressRepository(disk.prefs).pageFor("old.pdf"))
    }

    @Test fun legacyDeviceMigrationChecksUriNotOnlyName() {
        val disk = MemoryPreferences()
        disk.values["last"] = JSONObject().put("fileName", "same.pdf").put("contentUri", "content://one")
            .put("page", 60).toString()
        val store = ReadingProgressRepository(disk.prefs)
        assertEquals(60, store.pageFor("renamed.pdf", "content://one"))
        assertEquals(0, store.pageFor("same.pdf", "content://two"))
    }

    @Test fun lateOldReaderCallbackDoesNotOverwriteTheNewDocumentsShortcut() {
        val store = ReadingProgressRepository(MemoryPreferences().prefs)
        store.save(record("a.pdf", 10))
        val b = record("b.pdf", 20)
        store.save(b)
        assertNull(store.updatePage("a.pdf", "", 11))
        assertEquals(11, store.pageFor("a.pdf"))
        assertEquals(b, store.lastRead())
        assertEquals(b.copy(page = 21), store.updatePage("b.pdf", "", 21))
        assertEquals(21, store.lastRead()?.page)
    }

    @Test fun firstAndFinalPagesAreBothRealSavedPositions() {
        val store = ReadingProgressRepository(MemoryPreferences().prefs)
        store.save(record("book.pdf", 99))
        assertEquals(99, store.pageFor("book.pdf"))
        assertEquals(99, clampReadingPage(store.pageFor("book.pdf"), 100))
        store.updatePage("book.pdf", "", 0)
        assertEquals(0, store.pageFor("book.pdf"))
        assertEquals(0, store.lastRead()?.page)
    }

    @Test fun shorterReplacementPdfClampsOnlyAtOpeningAndNeverCrashes() {
        assertEquals(4, clampReadingPage(99, 5))
        assertEquals(0, clampReadingPage(-10, 5))
        assertEquals(0, clampReadingPage(20, 0))
        assertEquals(0, clampReadingPage(20, 1))
    }

    @Test fun malformedLegacyAndPerDocumentDataFailSafely() {
        val disk = MemoryPreferences()
        val store = ReadingProgressRepository(disk.prefs)
        disk.values["last"] = "broken-json"
        disk.values["page_${readingDocumentKey("a.pdf")}"] = "not-an-integer"
        assertNull(store.lastRead())
        assertEquals(0, store.pageFor("a.pdf"))
        store.save(record("a.pdf", -4))
        assertEquals(0, store.pageFor("a.pdf"))
        assertNull(store.updatePage("a.pdf", "", -9))
        assertEquals(0, store.lastRead()?.page)
    }

    @Test fun flushCommitsExistingUpdatesWithoutCreatingPageZero() {
        val disk = MemoryPreferences()
        val store = ReadingProgressRepository(disk.prefs)
        store.save(record("book.pdf", 40))
        store.updatePage("book.pdf", "", 42)
        store.flush()
        assertEquals(1, disk.commits)
        assertEquals(42, ReadingProgressRepository(disk.prefs).pageFor("book.pdf"))
    }

    @Test fun identityIsStablePrivateAndNamespaced() {
        val key = readingDocumentKey("file.pdf", "content://private/42")
        assertTrue(key.matches(Regex("[0-9a-f]{64}")))
        assertEquals(key, readingDocumentKey("renamed.pdf", "content://private/42"))
        assertNotEquals(key, readingDocumentKey("file.pdf", "content://private/43"))
        assertNotEquals(readingDocumentKey("same"), readingDocumentKey("", "same"))
    }

    /** Real repository exercised through the Android preference INTERFACE, no Context/SDK runtime. */
    private class MemoryPreferences {
        val values = mutableMapOf<String, Any>()
        var commits = 0
        val prefs: SharedPreferences = Proxy.newProxyInstance(SharedPreferences::class.java.classLoader,
            arrayOf(SharedPreferences::class.java)) { _, method, args ->
            val key = args?.firstOrNull() as? String
            when (method.name) {
                "getString" -> (values[key] ?: args!![1]) as String?
                "getInt" -> (values[key] ?: args!![1]) as Int
                "contains" -> values.containsKey(key)
                "edit" -> editor()
                else -> error("Unexpected preference read: ${method.name}")
            }
        } as SharedPreferences

        private fun editor(): SharedPreferences.Editor {
            val changes = mutableMapOf<String, Any?>()
            lateinit var result: SharedPreferences.Editor
            result = Proxy.newProxyInstance(SharedPreferences.Editor::class.java.classLoader,
                arrayOf(SharedPreferences.Editor::class.java)) { _, method, args ->
                when (method.name) {
                    "putString", "putInt", "putLong" -> { changes[args!![0] as String] = args[1]; result }
                    "apply", "commit" -> {
                        changes.forEach { (key, value) -> if (value == null) values.remove(key) else values[key] = value }
                        if (method.name == "commit") { commits++; true } else null
                    }
                    else -> error("Unexpected preference write: ${method.name}")
                }
            } as SharedPreferences.Editor
            return result
        }
    }
}
