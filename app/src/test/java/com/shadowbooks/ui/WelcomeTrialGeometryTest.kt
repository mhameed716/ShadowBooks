package com.shadowbooks.ui

import org.junit.Assert.*
import org.junit.Test

class WelcomeTrialGeometryTest {
    @Test fun referencePhoneUsesExactContentArea() {
        val frame = welcomeReferenceFrame(842f, 1717f)
        assertEquals(842f, frame.width, 0.001f)
        assertEquals(1717f, frame.height, 0.001f)
    }
    @Test fun allScreensPreserveRatiosWithoutCroppingOrStretching() {
        listOf(360f to 760f, 390f to 800f, 1000f to 1200f, 800f to 320f).forEach { (w, h) ->
            val frame = welcomeReferenceFrame(w, h)
            assertTrue(frame.width <= w + .001f && frame.height <= h + .001f)
            assertEquals(842f / 1717f, frame.width / frame.height, .00001f)
        }
    }
    @Test fun enterHitTargetMatchesTheScreenshot() {
        assertEquals(50f, WelcomeReferenceEnter.left * WELCOME_REFERENCE_WIDTH, .001f)
        assertEquals(1408f, WelcomeReferenceEnter.top * WELCOME_REFERENCE_HEIGHT, .001f)
        assertEquals(742f, WelcomeReferenceEnter.width * WELCOME_REFERENCE_WIDTH, .001f)
        assertEquals(120f, WelcomeReferenceEnter.height * WELCOME_REFERENCE_HEIGHT, .001f)
        assertTrue(WelcomeReferenceEnter.left + WelcomeReferenceEnter.width < 1f)
        assertTrue(WelcomeReferenceEnter.top + WelcomeReferenceEnter.height < 1f)
    }
    @Test fun invalidConstraintsFailSafely() {
        assertEquals(WelcomeReferenceFrame(0f, 0f), welcomeReferenceFrame(0f, 600f))
        assertEquals(WelcomeReferenceFrame(0f, 0f), welcomeReferenceFrame(400f, Float.POSITIVE_INFINITY))
    }
}
