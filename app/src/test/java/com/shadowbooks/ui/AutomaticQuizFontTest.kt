package com.shadowbooks.ui

import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import org.junit.Assert.assertEquals
import org.junit.Test

class AutomaticQuizFontTest {
    @Test
    fun allSubjectsUseQuranAndChemistrySerifFontAndNormalWeight() {
        val bookNumbers = listOf(1, 2, 3, 4, 5, 6, 7, 8, 9, 10, 11, 12, 99)
        for (bookNumber in bookNumbers) {
            assertEquals("Expected Serif font for book $bookNumber", FontFamily.Serif, examQuestionFont(bookNumber))
            assertEquals("Expected Normal weight for book $bookNumber", FontWeight.Normal, examQuestionWeight(bookNumber))
        }
    }
}
