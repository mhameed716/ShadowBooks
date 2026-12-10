package com.shadowbooks.ui.reader

/**
 * Where the reading head is on one printed line, in page pixels.
 *
 * Arabic is read right to left, so the head starts at the line's right margin
 * and travels to its left margin as the line is spoken: at `progress = 0` the
 * head is on [right], at `progress = 1` it is on [left]. The band that fills
 * behind it runs from the head to [right] — the part already read.
 *
 * Kept as a plain function so the direction can be asserted in a unit test
 * rather than trusted by eye on a phone.
 */
internal class HeadSpan(val head: Float, val left: Float, val right: Float) {
    /** The filled part of the line: from the head to the right margin. */
    val filledStart: Float get() = head
    val filledEnd: Float get() = right
    val travelled: Float get() = right - head
}

internal fun readingHead(left: Float, right: Float, progress: Float): HeadSpan {
    val span = right - left
    val clamped = progress.coerceIn(0f, 1f)
    return HeadSpan(head = right - span * clamped, left = left, right = right)
}
