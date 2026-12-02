package com.shadowbooks.ui

import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Modifier
import androidx.compose.ui.composed
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.PointerId
import androidx.compose.ui.input.pointer.pointerInput

private const val MAX_TWO_FINGER_TAP_MILLIS = 600L
private const val MAX_FINGER_SPREAD_MILLIS = 350L

/**
 * A short, nearly stationary two-finger tap anywhere in the app resumes the
 * saved reading position. One-finger taps and scrolling are left to the screen.
 */
internal fun Modifier.resumeLastReadOnTwoFingerTap(
    enabled: Boolean,
    onResume: () -> Unit,
): Modifier = composed {
    val currentOnResume by rememberUpdatedState(onResume)
    if (!enabled) {
        this
    } else {
        pointerInput(enabled) {
            val slop = viewConfiguration.touchSlop
            val slopSquared = slop * slop

            awaitEachGesture {
                val firstDown = awaitFirstDown(
                    requireUnconsumed = false,
                    pass = PointerEventPass.Initial,
                )
                val startedAt = firstDown.uptimeMillis
                var eventTime = startedAt
                val origins = mutableMapOf<PointerId, Offset>(firstDown.id to firstDown.position)
                var twoFingerTapStarted = false
                var validTap = true

                do {
                    val event = awaitPointerEvent(PointerEventPass.Initial)
                    eventTime = event.changes.maxOfOrNull { it.uptimeMillis } ?: eventTime
                    val pressed = event.changes.filter { it.pressed }

                    if (pressed.size > 2) validTap = false

                    if (!twoFingerTapStarted && pressed.size == 2 && validTap) {
                        if (pressed.none { it.id == firstDown.id }) {
                            validTap = false
                        } else {
                            twoFingerTapStarted = true
                            pressed.forEach { change ->
                                if (change.id !in origins) origins[change.id] = change.position
                            }
                            if (eventTime - startedAt > MAX_FINGER_SPREAD_MILLIS) validTap = false
                        }
                    } else if (twoFingerTapStarted) {
                        // A third finger or a replacement finger means this was not a two-finger tap.
                        if (event.changes.any { change ->
                                change.id !in origins && (change.pressed || change.previousPressed)
                            }
                        ) {
                            validTap = false
                        }
                    }

                    if (twoFingerTapStarted) {
                        if (eventTime - startedAt > MAX_TWO_FINGER_TAP_MILLIS) validTap = false
                        event.changes.forEach { change ->
                            val origin = origins[change.id]
                            if (origin != null) {
                                val dx = change.position.x - origin.x
                                val dy = change.position.y - origin.y
                                if (dx * dx + dy * dy > slopSquared) validTap = false
                            }
                            // Once the second finger arrives, keep the two-finger gesture
                            // from also activating a button beneath the user's fingers.
                            change.consume()
                        }
                    } else if (pressed.isEmpty()) {
                        validTap = false
                    }
                } while (event.changes.any { it.pressed })

                if (
                    twoFingerTapStarted &&
                    validTap &&
                    eventTime - startedAt <= MAX_TWO_FINGER_TAP_MILLIS
                ) {
                    currentOnResume()
                }
            }
        }
    }
}
