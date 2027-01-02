// SPDX-License-Identifier: MIT

package com.tapwing.keyboard.clipboard

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class SmartPasteTransformTest {

    @Test
    fun stripsTrackingParamsWhilePreservingFunctionalOnes() {
        val cleaned = SmartPasteTransform.stripTrackingParams(
            "https://www.youtube.com/watch?v=abc123&utm_source=twitter&utm_medium=social&fbclid=xyz&t=42&si=999"
        )
        assertEquals("https://www.youtube.com/watch?v=abc123&t=42", cleaned)

        val onlyTracking = SmartPasteTransform.stripTrackingParams(
            "https://example.com/article?utm_campaign=launch&gclid=123&ref_src=share"
        )
        assertEquals("https://example.com/article", onlyTracking)

        // Already clean or non-http returns null
        assertNull(SmartPasteTransform.stripTrackingParams("https://example.com/search?q=tapwing&page=2"))
        assertNull(SmartPasteTransform.stripTrackingParams("ftp://example.com/file?utm_source=test"))
    }

    @Test
    fun normalizesMultiLineAddressAndFormatsValidIban() {
        val addr = "Hauptstraße 12\n80331 München\nDeutschland"
        assertEquals(
            "Hauptstraße 12, 80331 München, Deutschland",
            SmartPasteTransform.normalizeAddressSingleLine(addr)
        )
        assertNull(SmartPasteTransform.normalizeAddressSingleLine("Nur eine Zeile ohne Umbruch"))

        assertEquals(
            "DE89 3704 0044 0532 0130 00",
            SmartPasteTransform.formatIban("de89370400440532013000")
        )
        assertNull(SmartPasteTransform.formatIban("INVALID123"))
    }

    @Test
    fun enforcesOtpTtlAndBlocksSensitiveAndPrivateSmartPasteOffers() {
        val now = 1_000_000L
        assertTrue(SmartPasteTransform.isOtpWithinTtl(now - 299_000L, now))
        assertFalse(SmartPasteTransform.isOtpWithinTtl(now - 301_000L, now))

        val url = "https://example.com/deal?id=5&utm_source=newsletter"
        assertNull(
            SmartPasteTransform.resolveSmartPasteOffer(
                text = url,
                timestampMs = now,
                nowMs = now,
                isSensitive = true,
                isVerificationCode = false,
                isPrivateEditor = false,
                activeLocale = "de-DE"
            )
        )
        assertNull(
            SmartPasteTransform.resolveSmartPasteOffer(
                text = url,
                timestampMs = now,
                nowMs = now,
                isSensitive = false,
                isVerificationCode = false,
                isPrivateEditor = true,
                activeLocale = "de-DE"
            )
        )

        val offer = SmartPasteTransform.resolveSmartPasteOffer(
            text = url,
            timestampMs = now,
            nowMs = now,
            isSensitive = false,
            isVerificationCode = false,
            isPrivateEditor = false,
            activeLocale = "de-DE"
        )
        assertNotNull(offer)
        assertEquals(SmartPasteActionKind.CLEAN_URL, offer!!.kind)
        assertEquals("https://example.com/deal?id=5", offer.transformedText)
    }

    @Test
    fun detectsForeignLanguageSnippetForOneTapTranslate() {
        val offer = SmartPasteTransform.resolveSmartPasteOffer(
            text = "Please send the document tomorrow morning and thanks for the meeting",
            timestampMs = 100L,
            nowMs = 200L,
            isSensitive = false,
            isVerificationCode = false,
            isPrivateEditor = false,
            activeLocale = "de-DE"
        )
        assertNotNull(offer)
        assertEquals(SmartPasteActionKind.TRANSLATE_SNIPPET, offer!!.kind)
        assertEquals("en", offer.sourceLanguageHint)

        // Same language returns null
        assertNull(
            SmartPasteTransform.detectForeignSnippetHint(
                "Bitte danke wir sind morgen mit dem Team im Büro",
                activeLocale = "de-DE"
            )
        )
    }
}
