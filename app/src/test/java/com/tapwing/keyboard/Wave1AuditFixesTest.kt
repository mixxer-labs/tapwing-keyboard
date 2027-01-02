// SPDX-License-Identifier: MIT

package com.tapwing.keyboard

import com.tapwing.keyboard.data.AutoCorrectStrength
import com.tapwing.keyboard.data.TapwingPrefs
import com.tapwing.keyboard.dictionary.SuggestionEngine
import com.tapwing.keyboard.settings.resolveAboutProcessingResId
import com.tapwing.keyboard.ui.keyboard.KeyboardLayoutPage
import com.tapwing.keyboard.ui.keyboard.KeyboardLayouts
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class Wave1AuditFixesTest {

    @Test
    fun aboutProcessingResId_reflectsConsentedCloudProviders() {
        val localOnly = TapwingPrefs(consentedCloudProviders = emptySet())
        assertEquals(R.string.about_on_device, resolveAboutProcessingResId(localOnly))

        val withCloud = TapwingPrefs(consentedCloudProviders = setOf("GROQ"))
        assertEquals(R.string.about_local_and_cloud, resolveAboutProcessingResId(withCloud))
    }

    @Test
    fun compactGermanTopRow_preservesAllDigitHintsAndKeepsUmlautsFirstAlternate() {
        val rows = KeyboardLayouts.rowsFor(
            page = KeyboardLayoutPage.LETTERS,
            locale = "de",
            showGermanUmlauts = false,
            showNumberRow = false
        )
        val topRow = rows.first()
        val expectedDigits = listOf("1", "2", "3", "4", "5", "6", "7", "8", "9", "0")
        assertEquals(expectedDigits, topRow.take(10).map { it.hint })

        val keyU = topRow[6]
        val keyO = topRow[8]
        assertEquals("u", keyU.label.lowercase())
        assertEquals("ü", keyU.alternates.first())
        assertEquals("o", keyO.label.lowercase())
        assertEquals("ö", keyO.alternates.first())
    }

    @Test
    fun germanTransposition_wieGhet_ranksGehtFirstEvenWithoutAutoCorrect() {
        val suggestionsManual = SuggestionEngine.suggestionsFor(
            textBeforeCursor = "wie ghet",
            locale = "de",
            autoCorrectStrength = AutoCorrectStrength.OFF
        )
        assertTrue(
            "Expected 'geht' as top suggestion for 'wie ghet', got ${suggestionsManual.map { it.text }}",
            suggestionsManual.firstOrNull()?.text?.equals("geht", ignoreCase = true) == true
        )
        assertFalse(suggestionsManual.first().isCorrection)

        val suggestionsAuto = SuggestionEngine.suggestionsFor(
            textBeforeCursor = "wie ghet",
            locale = "de",
            autoCorrectStrength = AutoCorrectStrength.NORMAL
        )
        assertTrue(
            "Expected 'geht' as top suggestion for 'wie ghet', got ${suggestionsAuto.map { it.text }}",
            suggestionsAuto.firstOrNull()?.text?.equals("geht", ignoreCase = true) == true
        )
    }

    @Test
    fun repeatedLetterTypo_halll_suggestsHalloFirst() {
        val suggestions = SuggestionEngine.suggestionsFor(
            textBeforeCursor = "Halll",
            locale = "de",
            autoCorrectStrength = AutoCorrectStrength.OFF
        )
        assertTrue(
            "Expected 'Hallo' as top suggestion for 'Halll', got ${suggestions.map { it.text }}",
            suggestions.firstOrNull()?.text?.equals("Hallo", ignoreCase = true) == true
        )
    }
}
