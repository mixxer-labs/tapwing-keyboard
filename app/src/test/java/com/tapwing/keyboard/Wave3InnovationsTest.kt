// SPDX-License-Identifier: MIT

package com.tapwing.keyboard

import com.tapwing.keyboard.clipboard.ClipboardClassifier
import com.tapwing.keyboard.dictionary.InlineUnitConverter
import com.tapwing.keyboard.dictionary.SuggestionEngine
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class Wave3InnovationsTest {

    @Test
    fun unitConverterHandlesLengthMassVolumeSpeedDataAndTemperature() {
        assertEquals("155,34 mi", InlineUnitConverter.evaluateTrailingConversion("250 km in mi", "de-DE")?.formattedResult)
        assertEquals("155.34 mi", InlineUnitConverter.evaluateTrailingConversion("250 km to mi", "en-US")?.formattedResult)
        assertEquals("220,46 lb", InlineUnitConverter.evaluateTrailingConversion("100 kg in lb", "de-DE")?.formattedResult)
        assertEquals("86 °F", InlineUnitConverter.evaluateTrailingConversion("30 c in f", "de-DE")?.formattedResult)
        assertEquals("30 °C", InlineUnitConverter.evaluateTrailingConversion("86°F in C", "en-US")?.formattedResult)
        assertEquals("74,56 mph", InlineUnitConverter.evaluateTrailingConversion("120 km/h in mph", "de-DE")?.formattedResult)
        assertEquals("2000 MB", InlineUnitConverter.evaluateTrailingConversion("2 gb in mb", "en-US")?.formattedResult)
        assertEquals("5,91 ft", InlineUnitConverter.evaluateTrailingConversion("180 cm in ft", "de-DE")?.formattedResult)
        assertEquals("36,26 psi", InlineUnitConverter.evaluateTrailingConversion("2,5 bar in psi", "de-DE")?.formattedResult)
        assertEquals("135,96 PS", InlineUnitConverter.evaluateTrailingConversion("100 kw in ps", "de-DE")?.formattedResult)
    }

    @Test
    fun unitConverterRejectsIncompatibleAndNoiseInputs() {
        assertNull(InlineUnitConverter.evaluateTrailingConversion("100 km in kg", "de-DE"))
        assertNull(InlineUnitConverter.evaluateTrailingConversion("100 km in km", "de-DE"))
        assertNull(InlineUnitConverter.evaluateTrailingConversion("ich bin in berlin", "de-DE"))
        assertNull(InlineUnitConverter.evaluateTrailingConversion("250 km in mi ", "de-DE"))
    }

    @Test
    fun suggestionEngineSurfacesOfflineUnitConversionChip() {
        val chips = SuggestionEngine.suggestionsFor(
            textBeforeCursor = "Wir fahren 100 km in mi",
            locale = "de-DE",
            includeMath = true
        )
        val match = chips.firstOrNull { it.isMath }
        assertNotNull(match)
        assertTrue(match?.text?.startsWith("62,14 mi") == true)
        assertEquals("100 km in mi".length, match?.replaceCharCount)
    }

    @Test
    fun stripTrackingParamsRemovesTrackersAndPreservesRealQueryAndFragment() {
        assertEquals(
            "https://example.com/watch?v=abc123#t=30",
            ClipboardClassifier.stripTrackingParams(
                "https://example.com/watch?v=abc123&si=xyz999&utm_source=share#t=30"
            )
        )
        assertEquals(
            "https://example.com/post",
            ClipboardClassifier.stripTrackingParams(
                "https://example.com/post?fbclid=12345&utm_medium=social"
            )
        )
        assertNull(ClipboardClassifier.stripTrackingParams("https://example.com/search?q=tapwing"))
        assertNull(ClipboardClassifier.stripTrackingParams("plain text with utm_source=foo"))
    }
}
