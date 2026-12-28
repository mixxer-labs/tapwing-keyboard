// SPDX-License-Identifier: GPL-3.0-or-later

package com.tapwing.keyboard.dictionary

import androidx.compose.runtime.Immutable
import com.tapwing.keyboard.data.SmartFieldType
import com.tapwing.keyboard.data.SmartFillKind


@Immutable
data class SuggestionChip(
    val text: String,
    val isCorrection: Boolean = false,
    val isGrammarFix: Boolean = false,
    val isEmoji: Boolean = false,
    val isShortcut: Boolean = false,
    val isMath: Boolean = false,
    val isOtp: Boolean = false,
    val isNextWord: Boolean = false,
    val replaceCharCount: Int = 0,
    val appendSpace: Boolean = true,
    val isSmartFill: Boolean = false,
    val smartFillKind: SmartFillKind? = null,
    val smartFieldType: SmartFieldType? = null,
    /** Plain-text provenance shown in the long-press "Why?" sheet (e.g. "correction", "next_word"). */
    val source: String = "",
    /** Ranking score shown in the long-press "Why?" sheet when available. */
    val score: Double = 0.0
)

/**
 * Formats a plain-text explanation of why [chip] was suggested.
 */
fun explainSuggestionPlainText(chip: SuggestionChip, de: Boolean): String {
    val origin = chip.source.ifBlank {
        when {
            chip.isSmartFill -> if (de) "Persönliches Profil" else "Personal profile"
            chip.isCorrection -> if (de) "Autokorrektur (Touch/Wörterbuch)" else "Autocorrect (touch/dictionary)"
            chip.isGrammarFix -> if (de) "Grammatikregel" else "Grammar rule"
            chip.isNextWord -> if (de) "Nächstes Wort (N-Gramm)" else "Next word (n-gram)"
            chip.isShortcut -> if (de) "Kurzbefehl" else "Shortcut"
            chip.isMath -> if (de) "Rechner" else "Calculator"
            else -> if (de) "Wörterbuch / gelernt" else "Dictionary / learned"
        }
    }
    return if (chip.score > 0.0) {
        val scoreStr = "%.2f".format(java.util.Locale.ROOT, chip.score)
        if (de) "Quelle: $origin · Score: $scoreStr" else "Source: $origin · Score: $scoreStr"
    } else {
        if (de) "Quelle: $origin" else "Source: $origin"
    }
}

data class GrammarHint(
    val description: String,
    val replaceCharCount: Int,
    val replacement: String
)
