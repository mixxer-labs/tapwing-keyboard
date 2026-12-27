// SPDX-License-Identifier: GPL-3.0-or-later

package com.tapwing.keyboard.dictionary

import com.tapwing.keyboard.settings.OnboardingFlow
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class SwitchingImportT23Test {

    @Test
    fun parsesHeliBoardAospFormatWithFrequencyLocaleAndShortcut() {
        val sample = """
            # HeliBoard personal dictionary export
            dictionary=main:de,locale=de,version=1
             word=Tapwing,f=250,locale=de,shortcut=tw
             word=Datenschutz,f=180,locale=de
        """.trimIndent()
        val parsed = CustomDictionaryParser.parse(sample)
        assertEquals("heliboard", parsed.sourceFormat)
        assertEquals(250, parsed.words["Tapwing"])
        assertEquals(180, parsed.words["Datenschutz"])
        assertEquals("de", parsed.locales["tapwing"])
        assertEquals("Tapwing", parsed.shortcuts["tw"])
    }

    @Test
    fun parsesSwiftKeyOpenJsonExportShapes() {
        val arrayJson = """["Kubernetes", {"word": "Datenschutzgrundverordnung", "count": 42, "locale": "de"}, {"text": "Heizkörper"}]"""
        val parsedArray = CustomDictionaryParser.parse(arrayJson)
        assertEquals("swiftkey_json", parsedArray.sourceFormat)
        assertEquals(10, parsedArray.words["Kubernetes"])
        assertEquals(42, parsedArray.words["Datenschutzgrundverordnung"])
        assertEquals("de", parsedArray.locales["datenschutzgrundverordnung"])
        assertEquals(10, parsedArray.words["Heizkörper"])

        val objJson = """
            {
              "user_words": ["Flugzeugträger", {"word": "Backofen", "frequency": 17}],
              "swiftkey_data": {
                "frequencies": {"Marmelade": 55}
              }
            }
        """.trimIndent()
        val parsedObj = CustomDictionaryParser.parse(objJson)
        assertEquals("swiftkey_json", parsedObj.sourceFormat)
        assertEquals(10, parsedObj.words["Flugzeugträger"])
        assertEquals(17, parsedObj.words["Backofen"])
        assertEquals(55, parsedObj.words["Marmelade"])
    }

    @Test
    fun preservesGboardTsvFormatAndOnboardingStaysMaxThreeSteps() {
        val gboard = """
            # Gboard Dictionary version:1
            mfg	Mit freundlichen Grüßen	de-DE
            	Quantencomputer	de-DE
        """.trimIndent()
        val parsed = CustomDictionaryParser.parse(gboard)
        assertEquals("gboard_tsv", parsed.sourceFormat)
        assertEquals("Mit freundlichen Grüßen", parsed.shortcuts["mfg"])
        assertTrue(parsed.words.containsKey("Quantencomputer"))

        assertTrue("Onboarding must have at most 3 steps", OnboardingFlow.TOTAL_STEPS <= 3)
        assertEquals(3, OnboardingFlow.TOTAL_STEPS)
    }
}
