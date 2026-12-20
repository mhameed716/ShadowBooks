package com.shadowbooks.ui

import org.junit.Assert.*
import org.junit.Test
import kotlin.math.abs

class WelcomeLightPathsTest {
    @Test fun orbitLightsChangePositionNotJustOpacity() {
        val a = FloatArray(2); val b = FloatArray(2)
        welcomeOrbitPoint(.1f, false, a); welcomeOrbitPoint(.35f, false, b)
        assertTrue(abs(a[0] - b[0]) + abs(a[1] - b[1]) > 100f)
    }
    @Test fun orbitsArePeriodicAndNeverReachTheTextBelowBook() {
        val a = FloatArray(2); val b = FloatArray(2)
        for (reverse in listOf(false, true)) {
            welcomeOrbitPoint(0f, reverse, a); welcomeOrbitPoint(1f, reverse, b)
            assertEquals(a[0], b[0], .001f); assertEquals(a[1], b[1], .001f)
            for (i in 0..100) {
                welcomeOrbitPoint(i / 100f, reverse, a)
                assertTrue(a[0] in 0f..842f && a[1] in 200f..610f)
            }
        }
    }
    @Test fun glintTravelsAllFourSidesAndWrapsContinuously() {
        val p = FloatArray(2); val q = FloatArray(2)
        welcomeBorderPoint(0f, 50f, 1408f, 742f, 120f, 60f, p)
        welcomeBorderPoint(1f, 50f, 1408f, 742f, 120f, 60f, q)
        assertEquals(p[0], q[0], .001f); assertEquals(p[1], q[1], .001f)
        val sides = mutableSetOf<String>()
        for (i in 0..1000) {
            welcomeBorderPoint(i / 1000f, 50f, 1408f, 742f, 120f, 60f, p)
            assertTrue(p[0] in 49.99f..792.01f && p[1] in 1407.99f..1528.01f)
            if (abs(p[1] - 1408f) < .1f) sides += "top"
            if (abs(p[1] - 1528f) < .1f) sides += "bottom"
            if (p[0] > 790f) sides += "right"
            if (p[0] < 52f) sides += "left"
        }
        assertEquals(4, sides.size)
    }
    @Test fun negativeTrailPhaseWrapsToTheSamePerimeterPoint() {
        val a = FloatArray(2); val b = FloatArray(2)
        welcomeBorderPoint(-.02f, 282f, 262f, 280f, 274f, 70f, a)
        welcomeBorderPoint(.98f, 282f, 262f, 280f, 274f, 70f, b)
        assertEquals(a[0], b[0], .001f); assertEquals(a[1], b[1], .001f)
    }
    @Test fun originalRibbonPixelsMoveButEveryBoundaryRemainsPinned() {
        assertTrue(abs(welcomeWaveOffset(.5f, .5f, .1f) - welcomeWaveOffset(.5f, .5f, .6f)) > 1f)
        for (i in 0..20) {
            val p = i / 20f
            assertEquals(0f, welcomeWaveOffset(0f, .5f, p), .001f)
            assertEquals(0f, welcomeWaveOffset(1f, .5f, p), .001f)
            assertEquals(0f, welcomeWaveOffset(.5f, 0f, p), .001f)
            assertEquals(0f, welcomeWaveOffset(.5f, 1f, p), .001f)
            assertTrue(abs(welcomeWaveOffset(.5f, .5f, p)) <= 9.01f)
            assertEquals(0f, welcomeWaveOffset(p, .5f, 0f), .001f)
            assertEquals(0f, welcomeWaveOffset(p, .5f, 1f), .001f)
        }
    }
}
