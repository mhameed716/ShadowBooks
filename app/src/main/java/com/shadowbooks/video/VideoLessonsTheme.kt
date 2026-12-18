package com.shadowbooks.video

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color

/** Browser owns a light palette: never inherit white-on-white labels from the app's dark settings theme. */
internal val VideoLessonColors = lightColorScheme(
    primary = Color(0xFF1553D1), onPrimary = Color.White,
    secondary = Color(0xFF006A6E), onSecondary = Color.White,
    secondaryContainer = Color(0xFFEAF0FF), onSecondaryContainer = Color(0xFF1553D1),
    background = Color(0xFFF7F8FC), onBackground = Color(0xFF202335),
    surface = Color.White, onSurface = Color(0xFF202335),
    surfaceVariant = Color(0xFFEAF0FF), onSurfaceVariant = Color(0xFF5F6676),
    outline = Color(0xFF8C98AD), error = Color(0xFFB3261E), onError = Color.White,
)

@Composable
internal fun VideoLessonsTheme(content: @Composable () -> Unit) {
    MaterialTheme(colorScheme = VideoLessonColors, typography = MaterialTheme.typography, content = content)
}
