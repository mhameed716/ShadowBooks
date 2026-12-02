package com.shadowbooks.ui

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class AppTourTest {
    @Test
    fun latestFeaturesHaveInAppGuidance() {
        val resume = AppTour.steps.single { it.id == "two-finger-resume" }
        assertEquals(21, resume.sinceBuild)
        assertTrue(resume.body.contains("إصبعين"))
        assertTrue(resume.body.contains("الملخصات والاختبارات"))
        assertTrue(resume.body.contains("الاختبار الآلي"))

        val automaticQuiz = AppTour.steps.single { it.id == "automatic-quiz-packs" }
        assertEquals(21, automaticQuiz.sinceBuild)
        assertEquals(TourScreen.AutomaticQuiz, automaticQuiz.screen)
        assertTrue(automaticQuiz.body.contains("JSON"))
        assertTrue(automaticQuiz.body.contains("دون إنترنت"))

        val newBadge = AppTour.steps.single { it.id == "new-store-badge" }
        assertEquals(22, newBadge.sinceBuild)
        assertEquals(TourScreen.Store, newBadge.screen)
        assertTrue(newBadge.body.contains("14 يومًا"))
        assertTrue(newBadge.body.contains("لا يظهر تاريخ الإضافة"))
    }
}
