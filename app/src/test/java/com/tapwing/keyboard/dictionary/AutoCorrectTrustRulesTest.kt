// SPDX-License-Identifier: GPL-3.0-or-later

package com.tapwing.keyboard.dictionary

import com.tapwing.keyboard.data.AutoCorrectStrength
import com.tapwing.keyboard.data.TapwingPrefs
import com.tapwing.keyboard.ime.EditorSessionSnapshot
import com.tapwing.keyboard.ime.FakeTextTarget
import com.tapwing.keyboard.ime.ImeUiState
import com.tapwing.keyboard.ime.TextInputCoordinator
import com.tapwing.keyboard.ime.TextInputHost
import com.tapwing.keyboard.quality.TypingCorpus
import com.tapwing.keyboard.ui.keyboard.KeyActionType
import com.tapwing.keyboard.ui.keyboard.KeySpec
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class AutoCorrectTrustRulesTest {

    @Test
    fun neverAutoCorrectsUrlsEmailsCodeTokensMixedCaseOrLearnedWords() {
        val forbidden = listOf(
            "https://tapwing.de",
            "http://example.com/path",
            "www.example.com",
            "tapwing.de",
            "user@example.com",
            "myVarName",
            "snake_case",
            "foo::bar",
            "a->b",
            "\$HOME",
            "#123",
            "v2.11",
            "a=b",
            "<tag>",
            "{json}",
            "[arr]",
            "iPhone",
            "GitHub",
            "McDonald",
            "TapWing"
        )
        for (token in forbidden) {
            assertTrue(
                "Token '$token' must be skipped by autocorrect",
                AutoCorrectAndGrammarRules.shouldSkipAutoCorrectToken(token, "en")
            )
            assertNull(
                "Token '$token' must never be autocorrected",
                SuggestionEngine.autoCorrectionFor(token, "en")
            )
        }
    }

    @Test
    fun autoCorrectStrengthModesAndLegacyMigrationWork() {
        assertEquals(AutoCorrectStrength.NORMAL, AutoCorrectStrength.fromLegacy(null, legacyEnabled = true))
        assertEquals(AutoCorrectStrength.OFF, AutoCorrectStrength.fromLegacy(null, legacyEnabled = false))
        assertEquals(AutoCorrectStrength.CONSERVATIVE, AutoCorrectStrength.fromLegacy("CONSERVATIVE", legacyEnabled = true))
        assertEquals(AutoCorrectStrength.OFF, AutoCorrectStrength.fromLegacy("OFF", legacyEnabled = true))
        assertEquals(AutoCorrectStrength.NORMAL, AutoCorrectStrength.fromLegacy("UNKNOWN", legacyEnabled = true))

        // OFF disables all autocorrections
        assertNull(
            SuggestionEngine.autoCorrectionFor("teh", "en", autoCorrectStrength = AutoCorrectStrength.OFF)
        )
        assertTrue(
            SuggestionEngine.suggestionsFor(
                "teh", "en", includeEmoji = false, includeGrammarChips = false, includeMath = false,
                autoCorrectStrength = AutoCorrectStrength.OFF
            ).none { it.isCorrection }
        )

        // CONSERVATIVE still fixes clear typos
        assertEquals(
            "the",
            SuggestionEngine.autoCorrectionFor("teh", "en", autoCorrectStrength = AutoCorrectStrength.CONSERVATIVE)?.lowercase()
        )
        assertEquals(
            "don't",
            SuggestionEngine.autoCorrectionFor("dont", "en", autoCorrectStrength = AutoCorrectStrength.CONSERVATIVE)?.lowercase()
        )
    }

    @Test
    fun backspaceAfterAutocorrectRestoresOriginalAndBlocksReCorrection() {
        val target = FakeTextTarget("teh")
        val prefs = TapwingPrefs(
            activeLocale = "en",
            autoCorrect = true,
            autoCorrectStrength = AutoCorrectStrength.NORMAL,
            smartBackspaceUndo = true,
            proactiveUndo = true,
            incognitoMode = false
        )
        val editor = EditorSessionSnapshot(
            generation = 1L,
            privateEditor = false,
            isPasswordField = false,
            isEmailField = false,
            isUrlField = false,
            languageToolsAllowed = true,
            interactiveTypingAllowed = true
        )
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Unconfined)
        var uiState = ImeUiState()
        val host = object : TextInputHost {
            override val scope: CoroutineScope = scope
            override val currentPrefs: TapwingPrefs = prefs
            override val editorSnapshot: EditorSessionSnapshot = editor
            override val resolvedImeAction = com.tapwing.keyboard.ime.ResolvedImeAction(
                label = com.tapwing.keyboard.ui.keyboard.KeyActionLabel.ENTER,
                insertNewlineDirectly = true
            )
            override val uiState: ImeUiState
                get() = uiState
            override fun updateUiState(transform: (ImeUiState) -> ImeUiState) {
                uiState = transform(uiState)
            }
            override fun dictionaryStoreOrNull(): AdaptiveDictionaryStore? = null
            override fun offlinePack(locale: String): LoadedDictionaryPack? = null
            override fun statsStoreOrNull() = null
            override fun latestClipboardText(): String = ""
            override fun lastVoiceInsertedWords(): Set<String> = emptySet()
            override fun isUserUnlocked(): Boolean = true
            override fun onClearVoiceError() {}
            override fun onDismissRegularPasteChip() {}
            override fun onToggleLocale() {}
            override fun onResetWritingRequest() {}
            override fun defaultUndoLabel(): String = "Undo"
        }

        val coordinator = TextInputCoordinator()
        // Space triggers autocorrect: "teh" -> "the "
        coordinator.handleSpaceKey(host, target)
        assertEquals("the ", target.text)

        // Immediate Backspace restores exact original "teh"
        coordinator.handleBackspaceKey(host, target)
        assertEquals("teh", target.text)

        // Typing Space again must NOT re-correct the rejected ("teh", "the") pair
        coordinator.handleSpaceKey(host, target)
        assertEquals("teh ", target.text)
    }

    @Test
    fun falseCorrectionRateIsStrictlyBelowHalfPercentOnDeAndEnCorpora() {
        checkFalseCorrectionGate("de")
        checkFalseCorrectionGate("en")
    }

    private fun checkFalseCorrectionGate(locale: String) {
        val sentences = TypingCorpus.loadSentences(locale)
        val pack = TypingCorpus.loadBundledDictionaryPack(locale)
        val ngram = TypingCorpus.loadStaticNgramTable(locale)
        var cleanWords = 0
        var falseCorrections = 0

        for (sentence in sentences) {
            val context = StringBuilder()
            for (word in sentence.words) {
                val query = "$context$word"
                val chips = SuggestionEngine.suggestionsFor(
                    textBeforeCursor = query,
                    locale = locale,
                    includeEmoji = false,
                    includeGrammarChips = false,
                    includeMath = false,
                    offlinePack = pack,
                    staticNgramTable = ngram,
                    autoCorrectStrength = AutoCorrectStrength.NORMAL
                )
                cleanWords++
                val auto = chips.firstOrNull { it.isCorrection }
                if (auto != null && !auto.text.equals(word, ignoreCase = true)) {
                    falseCorrections++
                }
                context.append(word).append(' ')
            }
        }
        val rate = falseCorrections.toDouble() / cleanWords.coerceAtLeast(1)
        println("T13_FALSE_CORRECTION_$locale $falseCorrections/$cleanWords (${"%.3f".format(rate * 100)}%)")
        assertTrue(
            "Expected falseCorrectionRate < 0.5% for $locale, got ${"%.3f".format(rate * 100)}% ($falseCorrections/$cleanWords)",
            rate < 0.005
        )
    }
}
