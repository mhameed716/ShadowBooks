package com.shadowbooks.video

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import org.junit.Assert.*
import org.junit.Test

class VideoLessonsThemeTest {
    private fun contrast(a: Color, b: Color): Float {
        val x = a.luminance(); val y = b.luminance()
        return (maxOf(x, y) + .05f) / (minOf(x, y) + .05f)
    }
    @Test fun browserDoesNotUseWhiteLabelsOnWhiteSurface() {
        assertEquals(Color.White, VideoLessonColors.surface)
        assertTrue(contrast(VideoLessonColors.onSurface, VideoLessonColors.surface) >= 7f)
        assertTrue(contrast(VideoLessonColors.onSurfaceVariant, VideoLessonColors.surface) >= 4.5f)
    }
    @Test fun actionsSelectionsAndErrorsKeepReadableContrast() {
        assertTrue(contrast(VideoLessonColors.primary, VideoLessonColors.surface) >= 4.5f)
        assertTrue(contrast(VideoLessonColors.error, VideoLessonColors.surface) >= 4.5f)
        assertTrue(contrast(VideoLessonColors.onSecondaryContainer, VideoLessonColors.secondaryContainer) >= 4.5f)
    }
}
