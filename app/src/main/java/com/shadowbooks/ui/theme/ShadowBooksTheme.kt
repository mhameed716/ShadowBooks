package com.shadowbooks.ui.theme

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.graphics.Color

private val ShadowBooksDarkColors = darkColorScheme(
    primary = Color(0xFF65D4FA),
    onPrimary = Color(0xFF071522),
    secondary = Color(0xFFFFC86B),
    onSecondary = Color(0xFF2B1900),
    background = Color(0xFF0A1020),
    onBackground = Color(0xFFF3F7FC),
    surface = Color(0xFF111A2A),
    onSurface = Color(0xFFF3F7FC),
    surfaceVariant = Color(0xFF202B3E),
    onSurfaceVariant = Color(0xFFB9C6D8),
)

private val ShadowBooksLightColors = lightColorScheme(
    primary = Color(0xFF006B83),
    onPrimary = Color.White,
    secondary = Color(0xFF8A5800),
    onSecondary = Color.White,
    background = Color(0xFFF5F7FA),
    onBackground = Color(0xFF172235),
    surface = Color.White,
    onSurface = Color(0xFF172235),
    surfaceVariant = Color(0xFFE8EEF5),
    onSurfaceVariant = Color(0xFF5D6978),
)

@Composable
fun ShadowBooksTheme(darkMode: Boolean = true, content: @Composable () -> Unit) {
    CompositionLocalProvider(LocalAppDarkMode provides darkMode) {
        MaterialTheme(
            colorScheme = if (darkMode) ShadowBooksDarkColors else ShadowBooksLightColors,
            content = content,
        )
    }
}
