// SPDX-License-Identifier: MIT

package com.tapwing.keyboard.dictionary

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.ZoneId
import java.time.ZonedDateTime

class NaturalSmartHelpersTest {

    private val fixedBerlinNow = ZonedDateTime.of(2027, 1, 2, 12, 0, 0, 0, ZoneId.of("Europe/Berlin")) // Saturday

    @Test
    fun resolvesRelativeWeekdaysAndDayAfterTomorrowDeterministically() {
        val tuesday = InlineSmartTokens.evaluateTrailingToken("Treffen nächsten dienstag", "de-DE", fixedBerlinNow)
        assertNotNull(tuesday)
        assertTrue(tuesday!!.formattedResult.contains("05.01.2027"))
        assertFalse(tuesday.appendEqualsPrefix)

        val nextTueEn = InlineSmartTokens.evaluateTrailingToken("meet next tuesday", "en-US", fixedBerlinNow)
        assertNotNull(nextTueEn)
        assertTrue(nextTueEn!!.formattedResult.contains("Jan 5, 2027"))

        val overmorrow = InlineSmartTokens.evaluateTrailingToken("bis übermorgen", "de-DE", fixedBerlinNow)
        assertNotNull(overmorrow)
        assertTrue(overmorrow!!.formattedResult.contains("04.01.2027"))
    }

    @Test
    fun convertsSingleZoneTimeToLocalZone() {
        // Jan 2, 2027: EST is UTC-5, Europe/Berlin (CET) is UTC+1 -> +6h
        val res = InlineSmartTokens.evaluateTrailingToken("call at 14:30 EST", "de-DE", fixedBerlinNow)
        assertNotNull(res)
        assertTrue("Expected 20:30 in ${res!!.formattedResult}", res.formattedResult.startsWith("20:30"))

        // 16:00 UTC -> 17:00 CET
        val utcRes = InlineSmartTokens.evaluateTrailingToken("deploy 16:00 UTC", "en-US", fixedBerlinNow)
        assertNotNull(utcRes)
        assertTrue("Expected 17:00 in ${utcRes!!.formattedResult}", utcRes.formattedResult.startsWith("17:00"))
    }

    @Test
    fun emitsIndicativeOfflineCurrencyHintChip() {
        val usd = InlineSmartTokens.evaluateTrailingToken("cost is 100 USD", "de-DE", fixedBerlinNow)
        assertNotNull(usd)
        assertEquals("≈ 92,00 € (ca.)", usd!!.formattedResult)

        val chf = InlineSmartTokens.evaluateTrailingToken("price 50 CHF", "en-US", fixedBerlinNow)
        assertNotNull(chf)
        assertEquals("≈ €53.00 (approx.)", chf!!.formattedResult)
    }

    @Test
    fun resolvesLocalSnippetsOnlyWhenNotPrivateOrIncognito() {
        val snippets = mapOf(
            "meine iban" to "DE89 3704 0044 0532 0130 00",
            "my email" to "user@example.com"
        )
        val ok = InlineSmartTokens.evaluateTrailingToken(
            textBeforeCursor = "Hier meine iban",
            locale = "de-DE",
            now = fixedBerlinNow,
            localSnippets = snippets,
            privateOrIncognito = false
        )
        assertEquals("DE89 3704 0044 0532 0130 00", ok?.formattedResult)

        assertNull(
            InlineSmartTokens.evaluateTrailingToken(
                textBeforeCursor = "Hier meine iban",
                locale = "de-DE",
                now = fixedBerlinNow,
                localSnippets = snippets,
                privateOrIncognito = true
            )
        )
    }
}
