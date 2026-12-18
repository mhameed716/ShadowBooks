package com.shadowbooks.video

import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test
import java.io.File

class VideoCatalogTest {
    private fun trialCatalog() = File("src/trial/assets/videos/catalog.json").takeIf { it.exists() }
        ?: File("app/src/trial/assets/videos/catalog.json")
    @Test fun subjectsExcludeQuranAndAllIslamicBranches() {
        (1..5).forEach { assertFalse(supportsVideoLessons(it)) }
        (6..13).forEach { assertTrue(supportsVideoLessons(it)) }
        assertFalse(supportsVideoLessons(0)); assertFalse(supportsVideoLessons(14))
    }
    @Test fun trialCatalogNamesOrderAndQualityComeFromData() {
        val subjects = parseVideoSubjects(trialCatalog().readText(), true)
        assertEquals(12, subjects.single().number)
        assertEquals(listOf("demo-equations", "demo-online"), subjects.single().units.map { it.id })
        assertEquals(listOf("360p", "480p", "720p"), subjects.single().units.first().videos.first().qualities.map { it.label })
        assertTrue(subjects.single().units.last().videos.single().title.contains("ليست درس"))
    }
    @Test fun downloadableSamplesActuallyMatchTheirSizesAndHashes() {
        val root = trialCatalog().parentFile.parentFile
        parseVideoSubjects(trialCatalog().readText(), true).flatMap { it.units }.flatMap { it.videos }.flatMap { it.qualities }
            .filter { it.url.startsWith("asset:") }.forEach { quality ->
                val file = File(root, quality.url.removePrefix("asset:///"))
                assertEquals(quality.bytes, file.length())
                val digest = java.security.MessageDigest.getInstance("SHA-256").digest(file.readBytes()).joinToString("") { "%02x".format(it.toInt() and 255) }
                assertEquals(quality.sha256, digest)
            }
    }
    @Test fun credentialsPlaintextAndTraversalAreNotAccepted() {
        assertFalse(validVideoUrl("http://example.com/test.mp4", false))
        assertFalse(validVideoUrl("https://user:password@example.com/test.mp4", false))
        assertFalse(validVideoUrl("file:///etc/file", true))
        assertFalse(validVideoUrl("asset:///videos/../secret", true))
        assertFalse(validVideoUrl("asset:///videos/demo/360.mp4", false))
        assertTrue(validVideoUrl("https://example.com/test.mp4", false))
    }
    @Test(expected = IllegalArgumentException::class) fun duplicateVideoIdsCannotShareWatchHistory() {
        val root = JSONObject(trialCatalog().readText())
        val videos = root.getJSONArray("videoSubjects").getJSONObject(0).getJSONArray("units").getJSONObject(0).getJSONArray("videos")
        videos.getJSONObject(1).put("id", videos.getJSONObject(0).getString("id"))
        parseVideoSubjects(root.toString(), true)
    }
    @Test fun watchStateClampsAndKeepsCompletionSeparateFromErrors() {
        assertEquals(0, safeVideoWatch(-5, -10).positionMs.toInt())
        assertEquals(100, safeVideoWatch(1000, 100).positionMs.toInt())
        assertTrue(safeVideoWatch(96, 100).completed)
        assertFalse(safeVideoWatch(50, 100).completed)
        assertFalse(safeVideoWatch(20, 0).completed)
        assertEquals("غير مُشاهد", VideoWatch().label)
        assertEquals("قيد المشاهدة", VideoWatch(10, 100, false).label)
        assertEquals("مكتمل", VideoWatch(100, 100, true).label)
    }
    @Test fun qualityChangesKeepTheSameFinalPathForReplacement() {
        val video = parseVideoSubjects(trialCatalog().readText(), true).single().units.first().videos.first()
        assertEquals("videos/12/math-demo-1.mp4", VideoLibrary.dest(video))
        assertEquals(VideoLibrary.dest(video), VideoLibrary.dest(video.copy(qualities = video.qualities.reversed())))
    }
}
