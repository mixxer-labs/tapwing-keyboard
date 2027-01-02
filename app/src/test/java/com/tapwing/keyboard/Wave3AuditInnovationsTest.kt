// SPDX-License-Identifier: MIT

package com.tapwing.keyboard

import com.tapwing.keyboard.clipboard.ClipboardCategory
import com.tapwing.keyboard.clipboard.ClipboardClassifier
import com.tapwing.keyboard.data.VoiceDictationMode
import com.tapwing.keyboard.dictionary.InlineSmartTokens
import com.tapwing.keyboard.dictionary.SuggestionEngine
import com.tapwing.keyboard.voice.nextVoiceDictationMode
import com.tapwing.keyboard.voice.resolveVoiceStyleChipResId
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.ZoneId
import java.time.ZonedDateTime

class Wave3AuditInnovationsTest {

    private val fixedBerlin = ZonedDateTime.of(2027, 1, 2, 14, 30, 0, 0, ZoneId.of("Europe/Berlin"))
    private val fixedUuid = "123e4567-e89b-12d3-a456-426614174000"

    @Test
    fun inlineSmartTokens_dateTimeWeekAndUuid() {
        assertEquals(
            "02.01.2027",
            InlineSmartTokens.evaluateTrailingToken("/heute", "de", fixedBerlin)?.formattedResult
        )
        assertEquals(
            "03.01.2027",
            InlineSmartTokens.evaluateTrailingToken("/morgen", "de", fixedBerlin)?.formattedResult
        )
        assertEquals(
            "01.01.2027",
            InlineSmartTokens.evaluateTrailingToken("/gestern", "de", fixedBerlin)?.formattedResult
        )
        assertEquals(
            "KW 53",
            InlineSmartTokens.evaluateTrailingToken("/kw", "de", fixedBerlin)?.formattedResult
        )
        assertEquals(
            "W53",
            InlineSmartTokens.evaluateTrailingToken("/week", "en", fixedBerlin)?.formattedResult
        )
        assertEquals(
            "14:30",
            InlineSmartTokens.evaluateTrailingToken("/zeit", "de", fixedBerlin)?.formattedResult
        )
        assertEquals(
            "2027-01-02",
            InlineSmartTokens.evaluateTrailingToken("/iso", "de", fixedBerlin)?.formattedResult
        )
        assertEquals(
            fixedUuid,
            InlineSmartTokens.evaluateTrailingToken("/uuid", "en", fixedBerlin) { fixedUuid }?.formattedResult
        )
    }

    @Test
    fun inlineSmartTokens_relativeDaysAndTimezones() {
        val in3De = InlineSmartTokens.evaluateTrailingToken("wir treffen uns in 3 tagen", "de", fixedBerlin)
        assertNotNull(in3De)
        assertEquals("in 3 tagen".length, in3De?.replaceCharCount)
        assertEquals("Dienstag, 05.01.2027", in3De?.formattedResult)

        val in5En = InlineSmartTokens.evaluateTrailingToken("in 5 days", "en", fixedBerlin)
        assertEquals("Thursday, Jan 7, 2027", in5En?.formattedResult)

        val ny = InlineSmartTokens.evaluateTrailingToken("14 uhr de in ny", "de", fixedBerlin)
        assertNotNull(ny)
        assertTrue("Expected 08:00 EST, got ${ny?.formattedResult}", ny?.formattedResult?.startsWith("08:00") == true)

        val tokyo = InlineSmartTokens.evaluateTrailingToken("18:30 berlin in tokyo", "de", fixedBerlin)
        assertNotNull(tokyo)
        assertTrue(
            "Expected next-day Tokyo time (+1d), got ${tokyo?.formattedResult}",
            tokyo?.formattedResult?.startsWith("02:30") == true && tokyo.formattedResult.contains("(+1d)")
        )

        val utc = InlineSmartTokens.evaluateTrailingToken("18 uhr in utc", "de", fixedBerlin)
        assertEquals("17:00 UTC", utc?.formattedResult)
    }

    @Test
    fun suggestionEngine_exposesSmartTokenChip() {
        val now = ZonedDateTime.now(ZoneId.systemDefault())
        val source = now.withHour(18).withMinute(0).withSecond(0).withNano(0)
        val target = source.withZoneSameInstant(ZoneId.of("UTC"))
        val dayDelta = java.time.temporal.ChronoUnit.DAYS.between(source.toLocalDate(), target.toLocalDate())
        val suffix = when {
            dayDelta > 0 -> " (+${dayDelta}d)"
            dayDelta < 0 -> " (${dayDelta}d)"
            else -> ""
        }
        val expected = "${target.format(java.time.format.DateTimeFormatter.ofPattern("HH:mm"))} UTC$suffix"

        val chips = SuggestionEngine.suggestionsFor(
            textBeforeCursor = "18 uhr in utc",
            locale = "de"
        )
        assertTrue("Expected math chip '$expected' in ${chips.map { it.text }}", chips.any { it.isMath && it.text == expected })
    }

    @Test
    fun clipboardClassifier_validatesAndFormatsIbans() {
        val rawDe = "de89370400440532013000"
        val formattedDe = "DE89 3704 0044 0532 0130 00"
        assertTrue(ClipboardClassifier.isValidIban(rawDe))
        assertTrue(ClipboardClassifier.isValidIban("AT611904300234573201"))
        assertTrue(ClipboardClassifier.isValidIban("CH9300762011623852957"))
        assertTrue(ClipboardClassifier.isValidIban("GB29NWBK60161331926819"))
        assertFalse(ClipboardClassifier.isValidIban("DE89370400440532013001"))
        assertFalse(ClipboardClassifier.isValidIban("NOTANIBAN1234567890"))

        assertEquals(formattedDe, ClipboardClassifier.formatIbanIfValid(rawDe))
        assertNull(ClipboardClassifier.formatIbanIfValid(formattedDe))
        assertEquals(ClipboardCategory.CODE, ClipboardClassifier.classify(rawDe))
    }

    @Test
    fun voiceStyleCycle_rotatesAllModesAndResolvesStrings() {
        assertEquals(VoiceDictationMode.VERBATIM, nextVoiceDictationMode(VoiceDictationMode.NATURAL_CLEANUP))
        assertEquals(VoiceDictationMode.CONCISE, nextVoiceDictationMode(VoiceDictationMode.VERBATIM))
        assertEquals(VoiceDictationMode.NATURAL_CLEANUP, nextVoiceDictationMode(VoiceDictationMode.CONCISE))

        assertEquals(R.string.voice_style_chip_natural, resolveVoiceStyleChipResId(VoiceDictationMode.NATURAL_CLEANUP))
        assertEquals(R.string.voice_style_chip_verbatim, resolveVoiceStyleChipResId(VoiceDictationMode.VERBATIM))
        assertEquals(R.string.voice_style_chip_concise, resolveVoiceStyleChipResId(VoiceDictationMode.CONCISE))
    }
}
