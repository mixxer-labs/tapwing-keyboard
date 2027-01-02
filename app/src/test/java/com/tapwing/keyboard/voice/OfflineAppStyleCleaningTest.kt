// SPDX-License-Identifier: MIT

package com.tapwing.keyboard.voice

import com.tapwing.keyboard.stt.AppStyleProfile
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class OfflineAppStyleCleaningTest {

    @Test
    fun casualChatTrimsTrailingPeriodForShortSingleSentence() {
        val out = NaturalVoiceCleaner.clean(
            rawTranscript = "bin gleich da",
            locale = "de-DE",
            styleProfile = AppStyleProfile.CASUAL_CHAT
        )
        assertEquals("Bin gleich da", out)

        // Preserves ellipsis and abbreviations.
        assertEquals(
            "Bis später...",
            NaturalVoiceCleaner.applyStyleProfile("Bis später...", AppStyleProfile.CASUAL_CHAT, "de")
        )
        assertEquals(
            "Ich meine z.B.",
            NaturalVoiceCleaner.applyStyleProfile("Ich meine z.B.", AppStyleProfile.CASUAL_CHAT, "de")
        )
    }

    @Test
    fun formalEmailFormatsGreetingAndClosingParagraphs() {
        val out = NaturalVoiceCleaner.clean(
            rawTranscript = "hallo Anna, ich schicke dir die Unterlagen morgen Viele Grüße Max",
            locale = "de-DE",
            styleProfile = AppStyleProfile.FORMAL_EMAIL
        )
        assertTrue("Expected greeting paragraph break in: $out", out.contains("Hallo Anna,\n\n"))
        assertTrue("Expected closing paragraph break in: $out", out.contains("\n\nViele Grüße"))
    }

    @Test
    fun notesStructuredSplitsSemicolonListItems() {
        val out = NaturalVoiceCleaner.applyStyleProfile(
            text = "Aufgaben: Milch kaufen; Rechnung zahlen; Termin bestätigen.",
            styleProfile = AppStyleProfile.NOTES_STRUCTURED,
            baseLang = "de"
        )
        assertEquals(
            "Aufgaben:\n- Milch kaufen\n- Rechnung zahlen\n- Termin bestätigen",
            out
        )
    }

    @Test
    fun codeTechnicalPreservesIdentifiersAndSkipsTerminalPeriod() {
        val raw = "useCamelCase and snake_case --dry-run"
        val out = NaturalVoiceCleaner.clean(
            rawTranscript = raw,
            locale = "en-US",
            styleProfile = AppStyleProfile.CODE_TECHNICAL
        )
        assertEquals(raw, out)
        assertFalse(out.endsWith("."))
    }

    @Test
    fun defaultStyleLeavesNormalSentencePunctuated() {
        val out = NaturalVoiceCleaner.clean(
            rawTranscript = "bin gleich da",
            locale = "de-DE",
            styleProfile = AppStyleProfile.DEFAULT
        )
        assertEquals("Bin gleich da.", out)
    }
}
