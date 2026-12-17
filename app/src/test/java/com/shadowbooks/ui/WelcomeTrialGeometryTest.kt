package com.shadowbooks.ui

import org.junit.Assert.*
import org.junit.Test

class WelcomeTrialGeometryTest {
    @Test fun compactPhoneUsesSmallerIconAndTighterNotDistributedSpacing() {
        val compact = welcomeTrialGeometry(360f, 640f)
        val tall = welcomeTrialGeometry(360f, 850f)
        assertTrue(compact.iconWidth < tall.iconWidth)
        assertTrue(compact.sectionGap < tall.sectionGap)
        assertEquals(18f, compact.sectionGap)
        assertTrue(compact.bottomInset >= 24f)
    }

    @Test fun tabletContentIsCenteredWithinBoundedReadableWidth() {
        val tablet = welcomeTrialGeometry(1000f, 1200f)
        assertEquals(480f, tablet.contentWidth)
        assertTrue(tablet.iconWidth <= 286f)
        assertTrue(tablet.horizontalInset >= 18f)
    }

    @Test fun shortLandscapeKeepsTapTargetAndScrollLayoutRatherThanShrinkingText() {
        val landscape = welcomeTrialGeometry(800f, 320f)
        assertEquals(18f, landscape.sectionGap)
        assertTrue(landscape.iconWidth >= 170f)
        assertEquals(28f, landscape.bottomInset)
    }

    @Test fun iconFitsInsideTheSharedMarginsOnNarrowScreens() {
        listOf(280f, 320f, 360f, 390f, 430f, 600f).forEach { width ->
            val layout = welcomeTrialGeometry(width, 700f)
            assertTrue(layout.iconWidth <= layout.contentWidth - 2f * layout.horizontalInset)
        }
    }
}
