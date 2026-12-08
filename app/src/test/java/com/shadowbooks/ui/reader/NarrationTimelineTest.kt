package com.shadowbooks.ui.reader

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The audio is the clock: the time of day in the file must map to exactly one
 * printed line, and a page must never be skipped because its window starts a
 * frame before the reader polls.
 */
class NarrationTimelineTest {
    private fun page(number: Int, start: Int, lines: List<Pair<Int, Int>>) = NarrationPage(
        pdfPage = number,
        startMs = start,
        endMs = lines.last().second,
        lines = lines.mapIndexed { index, (from, to) ->
            NarrationLine(from, to, listOf(0.1f, 0.1f * index, 0.2f, 0.1f * index + 0.05f))
        },
    )

    private val timeline = NarrationTimeline(
        audioDest = "audio/narration/quran-and-its-sciences-narration.mp3",
        durationMs = 10_000,
        pages = listOf(
            page(5, 1_000, listOf(1_000 to 1_500, 1_500 to 2_000)),
            page(8, 3_000, listOf(3_000 to 4_000, 4_000 to 5_000)),
        ),
    )

    @Test fun everyMillisecondBelongsToOneLine() {
        assertEquals(0, timeline.page(4)!!.lineAt(1_000))
        assertEquals(0, timeline.page(4)!!.lineAt(1_499))
        assertEquals(1, timeline.page(4)!!.lineAt(1_500))
        assertEquals(1, timeline.page(4)!!.lineAt(1_999))
        // A trailing pause on the same page still points at its last line.
        assertEquals(1, timeline.page(4)!!.lineAt(2_400))
    }

    @Test fun pagesAreTrackedThroughTheirOwnWindowsAndGaps() {
        assertEquals(4, timeline.pageAt(1_200)!!.index)
        // Before the first page: the first page is the target, not nothing.
        assertEquals(4, timeline.firstFrom(0)!!.index)
        // A silent gap between pages belongs to the page just read, so the
        // reader never jumps ahead of the voice.
        assertEquals(4, timeline.pageAt(2_500)!!.index)
        assertEquals(7, timeline.pageAt(3_100)!!.index)
        // After the last page the last page stays on screen.
        assertEquals(7, timeline.pageAt(9_999)!!.index)
    }

    @Test fun firstFromSkipsPagesThatWereNeverNarrated() {
        assertEquals(4, timeline.firstFrom(0)!!.index)
        assertEquals(4, timeline.firstFrom(4)!!.index)
        assertEquals(7, timeline.firstFrom(5)!!.index)
        assertEquals(7, timeline.firstFrom(6)!!.index)
        assertEquals(7, timeline.firstFrom(90)!!.index)
        assertNull(timeline.page(0))
    }

    @Test fun lineBoxesAreNormalisedPageCoordinates() {
        val line = timeline.page(7)!!.lines[1]
        assertTrue(line.box.all { it in 0f..1f })
        assertEquals(4, line.box.size)
    }
}
