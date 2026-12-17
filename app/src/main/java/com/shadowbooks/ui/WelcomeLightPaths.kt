package com.shadowbooks.ui

import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin

/** Coordinates in the 842×1717 approved image; functions are periodic and allocation-free. */
internal fun welcomeOrbitPoint(phase: Float, reverse: Boolean, out: FloatArray) {
    val angle = (if (reverse) -phase else phase) * 2f * PI.toFloat()
    val x = 278f * cos(angle)
    val y = 119f * sin(angle)
    val tilt = -18f / 180f * PI.toFloat()
    out[0] = 421f + x * cos(tilt) - y * sin(tilt)
    out[1] = 410f + x * sin(tilt) + y * cos(tilt)
}

/** Continuous clockwise rounded-rectangle perimeter, shared by icon and enter-pill glints. */
internal fun welcomeBorderPoint(phase: Float, left: Float, top: Float, width: Float, height: Float,
                                radius: Float, out: FloatArray) {
    val r = radius.coerceIn(0f, minOf(width, height) / 2f)
    val horizontal = width - 2f * r
    val vertical = height - 2f * r
    val arc = PI.toFloat() * r / 2f
    val perimeter = 2f * (horizontal + vertical) + 4f * arc
    var distance = (((phase % 1f) + 1f) % 1f) * perimeter
    var segment = 0
    while (segment < 7) {
        val length = when (segment) { 0, 4 -> horizontal; 2, 6 -> vertical; else -> arc }
        if (distance <= length) break
        distance -= length
        segment++
    }
    when (segment) {
        0 -> { out[0] = left + r + distance; out[1] = top }
        2 -> { out[0] = left + width; out[1] = top + r + distance }
        4 -> { out[0] = left + width - r - distance; out[1] = top + height }
        6 -> { out[0] = left; out[1] = top + height - r - distance }
        else -> {
            val angle = when (segment) { 1 -> -PI.toFloat()/2; 3 -> 0f; 5 -> PI.toFloat()/2; else -> PI.toFloat() } +
                if (arc > 0) distance / arc * PI.toFloat()/2 else 0f
            val cx = if (segment == 1 || segment == 3) left + width - r else left + r
            val cy = if (segment == 1 || segment == 7) top + r else top + height - r
            out[0] = cx + r * cos(angle); out[1] = cy + r * sin(angle)
        }
    }
}

/** Bottom mesh starts BELOW credit text; boundaries stay pinned so no gaps can appear. */
internal fun welcomeWaveOffset(u: Float, v: Float, phase: Float): Float =
    sin(PI * u).toFloat() * sin(PI * v).toFloat() *
        (sin(2.0 * PI * (phase - u * .65f)) - sin(-2.0 * PI * u * .65f)).toFloat() * 4.5f
