package com.shadowbooks.ui

import org.junit.Assert.*
import org.junit.Test

class ReaderPageProgressTest {
    @Test fun loadingAndImmediateExitDoNotInventPageZero() {
        val tracker = ReaderPageProgress(120)
        assertNull(tracker.observe(null))
        assertNull(tracker.lastVisiblePage)
    }

    @Test fun firstRealRestoredPageIsTheOnlyInitialReport() {
        val tracker = ReaderPageProgress(120)
        assertNull(tracker.observe(null))
        assertEquals(89, tracker.observe(89))
        assertEquals(89, tracker.lastVisiblePage)
        assertNull(tracker.observe(89))
    }

    @Test fun hiddenOrDisposedViewportKeepsLastRealPage() {
        val tracker = ReaderPageProgress(100)
        tracker.observe(40)
        tracker.observe(41)
        assertNull(tracker.observe(null))
        assertEquals(41, tracker.lastVisiblePage)
    }

    @Test fun acceptsFirstFinalAndBackwardsNavigation() {
        val tracker = ReaderPageProgress(100)
        assertEquals(0, tracker.observe(0))
        assertEquals(99, tracker.observe(99))
        assertEquals(20, tracker.observe(20))
        assertEquals(0, tracker.observe(0))
    }

    @Test fun invalidPageIndicesNeverReplaceARealPosition() {
        val tracker = ReaderPageProgress(10)
        tracker.observe(7)
        assertNull(tracker.observe(-1))
        assertNull(tracker.observe(10))
        assertEquals(7, tracker.lastVisiblePage)
        assertNull(ReaderPageProgress(0).observe(0))
    }

    @Test fun differentDocumentsDoNotShareViewportState() {
        val a = ReaderPageProgress(100)
        val b = ReaderPageProgress(50)
        a.observe(88)
        b.observe(12)
        assertEquals(88, a.lastVisiblePage)
        assertEquals(12, b.lastVisiblePage)
    }
}
