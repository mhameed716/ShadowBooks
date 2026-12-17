package com.shadowbooks.ui

/** Spacing for the trial-only welcome. Short windows scroll; text never shrinks to fit. */
internal data class WelcomeTrialGeometry(
    val contentWidth: Float,
    val horizontalInset: Float,
    val topInset: Float,
    val iconWidth: Float,
    val sectionGap: Float,
    val bottomInset: Float,
)

internal fun welcomeTrialGeometry(widthDp: Float, heightDp: Float): WelcomeTrialGeometry {
    val width = widthDp.coerceIn(240f, 480f)
    val compact = heightDp < 700f
    return WelcomeTrialGeometry(
        contentWidth = width,
        horizontalInset = if (width < 360f) 18f else 24f,
        topInset = if (compact) 12f else 22f,
        iconWidth = (width * if (compact) 0.62f else 0.68f).coerceIn(170f, 286f),
        sectionGap = if (compact) 18f else 24f,
        bottomInset = 28f,
    )
}
