package com.shadowbooks.video

import org.junit.Assert.*
import org.junit.Test

class VideoPresentationTest {
    private fun video(id: String, title: String, duration: Long) = LessonVideo(id, title, 12, "unit-1", duration, "", emptyList())
    private val lessons = listOf(video("b", "باء", 30000), video("a", "ألف", 10000), video("c", "جيم", 20000))

    @Test fun sameUnitIdInDifferentSubjectsDoesNotShareSelectionOrExpansion() {
        val math = videoFolderKey(12, "unit-1")
        val physics = videoFolderKey(10, "unit-1")
        assertNotEquals(math, physics)
        assertEquals("12:unit-1", math)
        val expanded = toggleVideoFolder(emptySet(), math)
        assertTrue(math in expanded)
        assertFalse(physics in expanded)
    }

    @Test fun selectedFolderCanBeCollapsedAndOtherFoldersKeepTheirState() {
        val a = videoFolderKey(12, "a"); val b = videoFolderKey(12, "b")
        var expanded = toggleVideoFolder(emptySet(), a)
        expanded = toggleVideoFolder(expanded, b)
        assertEquals(setOf(a, b), expanded)
        expanded = toggleVideoFolder(expanded, a)
        assertEquals(setOf(b), expanded)
        expanded = toggleVideoFolder(expanded, a)
        assertEquals(setOf(a, b), expanded)
    }

    @Test fun curriculumOrderIsNotFalselyPresentedAsAlphabeticOrder() {
        val result = sortedVideoLessons(lessons, VideoSort.Curriculum) { VideoWatch() }
        assertEquals(listOf("b", "a", "c"), result.map { it.id })
        assertEquals(listOf("a", "b", "c"), sortedVideoLessons(lessons, VideoSort.Name) { VideoWatch() }.map { it.id })
        assertEquals(listOf("a", "c", "b"), sortedVideoLessons(lessons, VideoSort.Duration) { VideoWatch() }.map { it.id })
        assertEquals(listOf("b", "a", "c"), lessons.map { it.id })
    }

    @Test fun watchStatusSortingAndFilteringAgree() {
        val states = mapOf("a" to VideoWatch(100, 100, true), "b" to VideoWatch(10, 100), "c" to VideoWatch())
        assertEquals(listOf("c", "b", "a"), sortedVideoLessons(lessons, VideoSort.WatchState) { states.getValue(it) }.map { it.id })
        assertTrue(matchesVideoWatch(states.getValue("a"), VideoWatchFilter.Complete))
        assertFalse(matchesVideoWatch(states.getValue("a"), VideoWatchFilter.InProgress))
        assertTrue(matchesVideoWatch(states.getValue("b"), VideoWatchFilter.InProgress))
        assertTrue(matchesVideoWatch(states.getValue("c"), VideoWatchFilter.New))
        assertFalse(matchesVideoWatch(states.getValue("a"), VideoWatchFilter.New))
        assertTrue(states.values.all { matchesVideoWatch(it, VideoWatchFilter.All) })
    }

    @Test fun searchIgnoresArabicHarakatAlefAndSurroundingWhitespace() {
        assertTrue(videoMatchesSearch("إيجاد المشتقة", " ايجاد "))
        assertTrue(videoMatchesSearch("المُعَادَلَات", "معادلات"))
        assertFalse(videoMatchesSearch("المعادلات", "تكامل"))
        assertTrue(videoMatchesSearch("أي درس", ""))
    }

    @Test fun tinyFilesShowKilobytesRatherThanZeroMegabytes() {
        assertEquals("25.0 KB", videoBytes(25600))
        assertEquals("1.0 MB", videoBytes(1048576))
        assertEquals("1.00 GB", videoBytes(1073741824))
        assertEquals("0 B", videoBytes(-1))
        assertEquals("800 B", videoBytes(800))
    }

    @Test fun bufferingQualitySwitchRetainsPlayIntentAndPausedSwitchRemainsPaused() {
        assertTrue(keepVideoPlaybackIntent(hasMedia = true, playWhenReady = true))
        assertFalse(keepVideoPlaybackIntent(hasMedia = true, playWhenReady = false))
        assertTrue(keepVideoPlaybackIntent(hasMedia = false, playWhenReady = false))
    }

    @Test fun seekUsesOneBoundedTargetAfterDragging() {
        assertEquals(5000L, videoSeekPosition(.5f, 10000))
        assertEquals(0L, videoSeekPosition(-1f, 10000))
        assertEquals(10000L, videoSeekPosition(2f, 10000))
        assertEquals(0L, videoSeekPosition(Float.NaN, 10000))
        assertEquals(0L, videoSeekPosition(Float.POSITIVE_INFINITY, 10000))
        assertEquals(0L, videoSeekPosition(.5f, -1))
    }

    @Test fun downloadPercentageIsBoundedEvenForUnknownOrCorruptCounters() {
        assertEquals(.5f, videoDownloadProgress(50, 100), 0f)
        assertEquals(0f, videoDownloadProgress(100, 0), 0f)
        assertEquals(1f, videoDownloadProgress(200, 100), 0f)
        assertEquals(0f, videoDownloadProgress(-10, 100), 0f)
    }

    @Test fun splitPaneAndPhoneUseCompactControlsWhileWideFullscreenUsesExpandedControls() {
        val tiny = videoPlayerLayout(320f, 100f, false)
        assertTrue(tiny.tiny); assertTrue(tiny.compact)
        val phone = videoPlayerLayout(390f, 219f, false)
        assertFalse(phone.tiny); assertTrue(phone.compact)
        val full = videoPlayerLayout(800f, 360f, true)
        assertFalse(full.tiny); assertFalse(full.compact)
        assertTrue(videoPlayerLayout(800f, 160f, true).tiny)
    }
}
