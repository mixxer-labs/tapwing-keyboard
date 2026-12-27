// SPDX-License-Identifier: GPL-3.0-or-later

package com.tapwing.keyboard.dictionary

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class TrigramModelTest {

    @Test
    fun scoresTrigramsWithStupidBackoffToBigrams() {
        val bigrams = StaticNgramStore.parseLines(
            "en",
            sequenceOf(
                "good\tmorning\t180",
                "good\tnight\t150",
                "in\tthe\t220",
                "the\tmorning\t140"
            )
        )
        val trigrams = TrigramTable.parseLines(
            "en",
            sequenceOf(
                "have\ta\tgood\t160",
                "in\tthe\tmorning\t210",
                "i\tam\thappy\t190",
                "malformed_line",
                "a\tb\tc\t999"
            )
        )

        assertEquals(3, trigrams.entryCount)
        assertEquals(210, trigrams.trigramScore("in", "the", "morning"))
        assertEquals(0, trigrams.trigramScore("in", "the", "zebra"))

        // Backoff: unseen trigram ("good", "morning", ...) falls back to alpha * bigramScore
        val exactScore = TrigramModel.backoffScore("in", "the", "morning", trigrams, bigrams)
        val backoffScore = TrigramModel.backoffScore("very", "the", "morning", trigrams, bigrams)
        assertTrue("Exact trigram ($exactScore) must beat bigram backoff ($backoffScore)", exactScore > backoffScore)
        assertEquals(140.0 * TrigramModel.BACKOFF_ALPHA, backoffScore, 1e-6)
        assertEquals(0.0, TrigramModel.backoffScore("foo", "bar", "baz", trigrams, bigrams), 1e-9)
    }

    @Test
    fun detectsRetroactiveConfusionCorrectionWhenNextWordStronglyFavorsPartner() {
        val deBigrams = StaticNgramStore.parseLines(
            "de",
            sequenceOf(
                "seit\tgestern\t210",
                "seit\teiner\t190",
                "seid\tihr\t200",
                "ihr\tseid\t195"
            )
        )
        val deTrigrams = TrigramTable.parseLines(
            "de",
            sequenceOf(
                "ich\tseit\tgestern\t180",
                "wie\tseit\teiner\t120",
                "wo\tseid\tihr\t210"
            )
        )

        assertEquals(
            "seit",
            TrigramModel.retroactivePreviousWordCorrection(
                prevTwoWord = "ich",
                previousWord = "seid",
                committedWord = "gestern",
                locale = "de",
                trigramTable = deTrigrams,
                bigramTable = deBigrams
            )
        )
        assertEquals(
            "seid",
            TrigramModel.retroactivePreviousWordCorrection(
                prevTwoWord = "wo",
                previousWord = "seit",
                committedWord = "ihr",
                locale = "de",
                trigramTable = deTrigrams,
                bigramTable = deBigrams
            )
        )
        // Correct usage must NOT be reversed
        assertNull(
            TrigramModel.retroactivePreviousWordCorrection(
                prevTwoWord = "ich",
                previousWord = "seit",
                committedWord = "gestern",
                locale = "de",
                trigramTable = deTrigrams,
                bigramTable = deBigrams
            )
        )
        // Non-confusion words are untouched
        assertNull(
            TrigramModel.retroactivePreviousWordCorrection(
                prevTwoWord = "ich",
                previousWord = "bin",
                committedWord = "gestern",
                locale = "de",
                trigramTable = deTrigrams,
                bigramTable = deBigrams
            )
        )
    }
}
