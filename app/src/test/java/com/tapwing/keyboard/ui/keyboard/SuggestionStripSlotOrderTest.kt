// SPDX-License-Identifier: MIT

package com.tapwing.keyboard.ui.keyboard

import com.tapwing.keyboard.dictionary.SuggestionChip
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class SuggestionStripSlotOrderTest {

    @Test
    fun arrangeThreeSuggestionsPlacesRankZeroInCenter() {
        val chips = listOf(
            SuggestionChip("geht", isCorrection = true, replaceCharCount = 4),
            SuggestionChip("ghetto", isCorrection = false, replaceCharCount = 4),
            SuggestionChip("ghettos", isCorrection = false, replaceCharCount = 4)
        )
        val slots = arrangeSuggestionSlots(chips, autoCorrectActive = true)
        assertEquals(listOf("ghetto", "geht", "ghettos"), slots.map { it.chip.text })
        assertFalse(slots[0].isPrimaryCenter)
        assertTrue(slots[1].isPrimaryCenter)
        assertEquals(0, slots[1].originalRank)
        assertTrue(slots[1].showAutoCommitIndicator)
        assertFalse(slots[2].isPrimaryCenter)
    }

    @Test
    fun arrangeTwoSuggestionsKeepsRankZeroPrimary() {
        val chips = listOf(
            SuggestionChip("geht", isCorrection = true, replaceCharCount = 4),
            SuggestionChip("ghetto", isCorrection = false, replaceCharCount = 4)
        )
        val slots = arrangeSuggestionSlots(chips, autoCorrectActive = true)
        assertEquals(listOf("geht", "ghetto"), slots.map { it.chip.text })
        assertTrue(slots[0].isPrimaryCenter)
        assertTrue(slots[0].showAutoCommitIndicator)
        assertFalse(slots[1].isPrimaryCenter)
    }

    @Test
    fun arrangeOneSuggestionIsCenteredAndPrimary() {
        val chips = listOf(SuggestionChip("Hallo", isCorrection = false, replaceCharCount = 3))
        val slots = arrangeSuggestionSlots(chips, autoCorrectActive = true)
        assertEquals(1, slots.size)
        assertTrue(slots[0].isPrimaryCenter)
        assertFalse(slots[0].showAutoCommitIndicator)
    }

    @Test
    fun smartFillAndOtpNeverReordered() {
        val chips = listOf(
            SuggestionChip("123456", isOtp = true),
            SuggestionChip("mail@example.com", isSmartFill = true),
            SuggestionChip("other")
        )
        val slots = arrangeSuggestionSlots(chips, autoCorrectActive = true)
        assertEquals(listOf("123456", "mail@example.com", "other"), slots.map { it.chip.text })
        assertTrue(slots.none { it.showAutoCommitIndicator })
    }

    @Test
    fun autoCommitIndicatorSuppressedWhenAutoCorrectOff() {
        val chips = listOf(
            SuggestionChip("geht", isCorrection = true, replaceCharCount = 4),
            SuggestionChip("ghetto"),
            SuggestionChip("ghettos")
        )
        val slots = arrangeSuggestionSlots(chips, autoCorrectActive = false)
        assertEquals("geht", slots[1].chip.text)
        assertTrue(slots[1].isPrimaryCenter)
        assertFalse(slots[1].showAutoCommitIndicator)
    }
}
