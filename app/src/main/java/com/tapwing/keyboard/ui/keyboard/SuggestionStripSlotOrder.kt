// SPDX-License-Identifier: MIT

package com.tapwing.keyboard.ui.keyboard

import com.tapwing.keyboard.dictionary.SuggestionChip

internal data class SuggestionSlot(
    val chip: SuggestionChip,
    val originalRank: Int,
    val isPrimaryCenter: Boolean,
    val showAutoCommitIndicator: Boolean
)

/**
 * Arranges ranked suggestion chips into display slots following Gboard/SwiftKey
 * muscle memory:
 * - For 3+ normal candidates, rank #0 sits in the center slot (index 1) so the
 *   primary suggestion is always bold and centered (`[rank1, rank0, rank2, ...]`).
 * - For 2 normal candidates, rank #0 remains primary without losing rank order.
 * - For 1 candidate, it is centered and primary.
 * - Whenever Smart-Fill or OTP chips are present, original order is preserved
 *   and the auto-commit underline indicator is suppressed.
 */
internal fun arrangeSuggestionSlots(
    suggestions: List<SuggestionChip>,
    autoCorrectActive: Boolean
): List<SuggestionSlot> {
    if (suggestions.isEmpty()) return emptyList()
    val hasPinnedOverride = suggestions.any { it.isSmartFill || it.isOtp }
    if (hasPinnedOverride) {
        return suggestions.mapIndexed { idx, chip ->
            SuggestionSlot(
                chip = chip,
                originalRank = idx,
                isPrimaryCenter = false,
                showAutoCommitIndicator = false
            )
        }
    }
    if (suggestions.size == 1) {
        val chip = suggestions[0]
        return listOf(
            SuggestionSlot(
                chip = chip,
                originalRank = 0,
                isPrimaryCenter = true,
                showAutoCommitIndicator = autoCorrectActive && (chip.isCorrection || chip.isGrammarFix)
            )
        )
    }
    if (suggestions.size == 2) {
        return suggestions.mapIndexed { idx, chip ->
            val primary = idx == 0
            SuggestionSlot(
                chip = chip,
                originalRank = idx,
                isPrimaryCenter = primary,
                showAutoCommitIndicator = primary && autoCorrectActive && (chip.isCorrection || chip.isGrammarFix)
            )
        }
    }
    val ordered = ArrayList<SuggestionSlot>(suggestions.size)
    // Center-slot promotion: [rank1, rank0, rank2, rank3...]
    ordered += SuggestionSlot(
        chip = suggestions[1],
        originalRank = 1,
        isPrimaryCenter = false,
        showAutoCommitIndicator = false
    )
    val primaryChip = suggestions[0]
    ordered += SuggestionSlot(
        chip = primaryChip,
        originalRank = 0,
        isPrimaryCenter = true,
        showAutoCommitIndicator = autoCorrectActive && (primaryChip.isCorrection || primaryChip.isGrammarFix)
    )
    for (i in 2 until suggestions.size) {
        ordered += SuggestionSlot(
            chip = suggestions[i],
            originalRank = i,
            isPrimaryCenter = false,
            showAutoCommitIndicator = false
        )
    }
    return ordered
}
