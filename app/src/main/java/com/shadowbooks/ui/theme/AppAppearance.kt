package com.shadowbooks.ui.theme

import android.content.Context
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color

/** Shared appearance preference observed by the app root and individual screens. */
object AppAppearance {
    private const val PREFS = "app_appearance"
    private const val KEY_DARK_MODE = "dark_mode_v1"

    var darkMode by mutableStateOf(true)
        private set
    private var loaded = false

    fun load(context: Context): Boolean {
        if (!loaded) {
            darkMode = context.applicationContext
                .getSharedPreferences(PREFS, Context.MODE_PRIVATE)
                .getBoolean(KEY_DARK_MODE, true)
            loaded = true
        }
        return darkMode
    }

    fun setDarkMode(context: Context, enabled: Boolean) {
        loaded = true
        darkMode = enabled
        context.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .edit()
            .putBoolean(KEY_DARK_MODE, enabled)
            .apply()
    }
}

val LocalAppDarkMode = staticCompositionLocalOf { true }

/**
 * Keeps the existing branded dark palette intact while providing a light
 * counterpart for app-owned UI colors. Surfaces become light, ink and muted
 * text darken, and bright accents are adjusted for readable contrast.
 */
@Composable
internal fun appColor(color: Color): Color {
    if (LocalAppDarkMode.current) return color
    val alpha = color.alpha
    val opaque = color.copy(alpha = 1f)
    val light = when (opaque) {
        // Branded dark walls, cards, selections, and borders become light surfaces.
        Color(0xFF02142B), Color(0xFF02132D), Color(0xFF071326), Color(0xFF0A1020),
        Color(0xFF081322), Color(0xFF050D18), Color(0xFF0A1930), Color(0xFF101326),
        Color(0xFF122338), 
        Color(0xFF101E32), Color(0xFF10283B), Color(0xFF111A2A), Color(0xFF12233A),
        Color(0xFF13233A), Color(0xFF12253B), Color(0xFF122238), Color(0xFF11263C),
        Color(0xFF1B2C47), Color(0xFF1B3450), Color(0xFF152236), Color(0xFF214766),
        Color(0xFF123E59), Color(0xFF0E5E78), Color(0xFF147B69), Color(0xFF765521),
        Color(0xFF8C6430), Color(0xFF5E4A12), Color(0xFF123C55), Color(0xFF12253A),
        Color(0xFF123D39), Color(0xFF432B38), Color(0xFF493D28), Color(0xFF10445B),
        Color(0xFF17443E), Color(0xFF0C3A7A), Color(0xFF041A40), Color(0xFF07224A),
        Color(0xFF0B1B2E), Color(0xFF0E1E32), Color(0xFF0E3A5A), Color(0xFF13243A),
        Color(0xFF202B3E), Color(0xFF142029), Color(0xFF192F3A), Color(0xFF1B333D),
        Color(0xFF1A323D), Color(0xFF152B36) -> Color(0xFFF5F7FA)
        Color(0xFF26374A), Color(0xFF30445D), Color(0xFF344A62), Color(0xFF3B4B57),
        Color(0xFF324A54) -> Color(0xFFCDD6E1)

        // Bright accents are darkened slightly for contrast on a light surface.
        Color(0xFF65D4FA), Color(0xFF83DFFF), Color(0xFF9DE6FF), Color(0xFF78E6F4),
        Color(0xFF00CBFF), Color(0xFF00C8F3), Color(0xFF00ACF2), Color(0xFF06B8F4),
        Color(0xFF10C8E7), Color(0xFF88F0F8), Color(0xFF90E9D8), Color(0xFF48EAFF) -> Color(0xFF006B83)
        Color(0xFF65E1B0), Color(0xFF91E6C2), Color(0xFF8CF5B6), Color(0xFF7BE3A8),
        Color(0xFF1FA855), Color(0xFF22C55E), Color(0xFF25D366) -> Color(0xFF187447)
        Color(0xFFFFC86B), Color(0xFFFFD263), Color(0xFFFFD876), Color(0xFFFFC76B),
        Color(0xFFFFE9B0) -> Color(0xFF8A5800)
        Color(0xFFBFA8FF) -> Color(0xFF6546A5)
        Color(0xFFFF9D9D), Color(0xFFE7A0A0), Color(0xFFFF9CA8), Color(0xFFFF8A80),
        Color(0xFFFFB4A8), Color(0xFFFFA5B5) -> Color(0xFFAD3434)

        // Existing light ink and body text colors are translated to readable dark text.
        Color.White, Color.Black, Color(0xFF202335) -> Color(0xFF172235)
        Color(0xFFF5F6F7), Color(0xFFF4F7FC), Color(0xFFF3F7FC), Color(0xFFF1F6FC),
        Color(0xFFE0E9F4), Color(0xFFD4DEEA), Color(0xFFD5DFEA), Color(0xFFD0DCE8),
        Color(0xFFCFD9E5), Color(0xFFB9C6D8), Color(0xFFB8C8DA), Color(0xFFAFBED0),
        Color(0xFFB7C3D2), Color(0xFFE8F6FF), Color(0xFFE7E9F0), Color(0xFFEFEFF5),
        Color(0xFFF3F4FA), Color(0xFFF0F1F6), Color(0xFFECEEF7), Color(0xFFE3E5EC),
        Color(0xFFE6E9F1), Color(0xFFD7D9E3), Color(0xFFCDDFEE), Color(0xFFB7CADB) -> Color(0xFF243247)

        // Muted labels keep their hierarchy without disappearing on white.
        Color(0xFF9DADC0), Color(0xFF9BAEC4), Color(0xFF98ADC4), Color(0xFF8D9DB1),
        Color(0xFF8FA6BC), Color(0xFF8DA2BB), Color(0xFF8192A8), Color(0xFF7890AA),
        Color(0xFF71849A), Color(0xFF77798B), Color(0xFF99A7AB), Color(0xFFB1C3C8),
        Color(0xFF9AABB0) -> Color(0xFF5D6978)
        else -> color
    }
    return light.copy(alpha = alpha)
}
