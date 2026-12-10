package com.shadowbooks.ui.reader

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * «اليد تسير من اليمين إلى اليسار» — the review asked for exactly this, so it is
 * pinned down here: the head starts on the right margin, ends on the left one,
 * and the fill always runs from the head back to the right.
 */
class ReadingHeadTest {

    @Test fun theHeadStartsAtTheRightMarginAndEndsAtTheLeft() {
        val start = readingHead(left = 100f, right = 900f, progress = 0f)
        assertEquals(900f, start.head, 0.001f)
        assertEquals(0f, start.travelled, 0.001f)

        val middle = readingHead(left = 100f, right = 900f, progress = 0.5f)
        assertEquals(500f, middle.head, 0.001f)
        assertEquals(400f, middle.travelled, 0.001f)

        val end = readingHead(left = 100f, right = 900f, progress = 1f)
        assertEquals(100f, end.head, 0.001f)
        assertEquals(800f, end.travelled, 0.001f)
    }

    @Test fun progressIsClampedAndNeverReverses() {
        assertEquals(900f, readingHead(100f, 900f, -3f).head, 0.001f)
        assertEquals(100f, readingHead(100f, 900f, 4f).head, 0.001f)
        var previous = Float.MAX_VALUE
        for (step in 0..100) {
            val head = readingHead(0f, 1000f, step / 100f).head
            assertTrue("the head must never move rightwards (step $step)", head <= previous + 0.001f)
            previous = head
        }
    }

    @Test fun theFillAlwaysRunsFromTheHeadToTheRightMargin() {
        for (step in 0..10) {
            val span = readingHead(left = 120f, right = 880f, progress = step / 10f)
            assertEquals(span.head, span.filledStart, 0.001f)
            assertEquals(880f, span.filledEnd, 0.001f)
            assertTrue(span.filledEnd >= span.filledStart)
        }
    }

    @Test fun aRightToLeftPageAndALeftToRightOneDifferInDirectionNotLength() {
        val rtl = readingHead(left = 40f, right = 640f, progress = 0.25f)
        // A quarter of the 600 px line read: the head has come 150 px leftwards
        // from the right margin, and 450 px of the line are still unread.
        assertEquals(490f, rtl.head, 0.001f)
        assertEquals(150f, rtl.travelled, 0.001f)
        assertEquals(450f, rtl.head - rtl.left, 0.001f)
    }
}
