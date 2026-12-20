package com.shadowbooks.ui

/** Original screenshot without Android status/navigation bars: no crop, stretch or reflow. */
internal const val WELCOME_REFERENCE_WIDTH = 842f
internal const val WELCOME_REFERENCE_HEIGHT = 1717f

internal data class WelcomeReferenceFrame(val width: Float, val height: Float)

internal fun welcomeReferenceFrame(availableWidth: Float, availableHeight: Float): WelcomeReferenceFrame {
    if (!availableWidth.isFinite() || !availableHeight.isFinite() || availableWidth <= 0 || availableHeight <= 0) {
        return WelcomeReferenceFrame(0f, 0f)
    }
    val scale = minOf(availableWidth / WELCOME_REFERENCE_WIDTH, availableHeight / WELCOME_REFERENCE_HEIGHT)
    return WelcomeReferenceFrame(WELCOME_REFERENCE_WIDTH * scale, WELCOME_REFERENCE_HEIGHT * scale)
}

/** Enter pill bounds measured on the supplied artwork, excluding its halo. */
internal object WelcomeReferenceEnter {
    const val left = 50f / WELCOME_REFERENCE_WIDTH
    const val top = 1408f / WELCOME_REFERENCE_HEIGHT
    const val width = 742f / WELCOME_REFERENCE_WIDTH
    const val height = 120f / WELCOME_REFERENCE_HEIGHT
}
