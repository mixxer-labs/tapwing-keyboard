// SPDX-License-Identifier: MIT

package com.tapwing.keyboard.settings

import com.tapwing.keyboard.ai.LocalModelCatalog
import com.tapwing.keyboard.data.KeyboardLocales
import com.tapwing.keyboard.data.SettingsBackupCodec
import com.tapwing.keyboard.data.TapwingPrefs
import com.tapwing.keyboard.data.VoiceDictationMode
import com.tapwing.keyboard.data.VoiceProcessingMode
import com.tapwing.keyboard.dictionary.AdaptiveDictionaryStore
import com.tapwing.keyboard.dictionary.LanguageVocabularies
import com.tapwing.keyboard.dictionary.SuggestionEngine
import com.tapwing.keyboard.ime.VoiceCoordinatorCore
import com.tapwing.keyboard.ui.keyboard.KeyboardLayoutPage
import com.tapwing.keyboard.ui.keyboard.KeyboardLayouts
import com.tapwing.keyboard.ui.keyboard.computeSubPanelFooterSpacerDp
import com.tapwing.keyboard.voice.InstalledVoiceModels
import com.tapwing.keyboard.voice.VoicePipelinePolicy
import com.tapwing.keyboard.voice.VoicePolicyInput
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.nio.file.Files

/**
 * Structural guardrails for Track B (settings minimization) plus one focused
 * unit test per remaining visible setting proving its effect in keyboard logic.
 */
class SettingsEffectVerificationTest {

    @Test
    fun settingsSurfaceMeetsMinimizationBudgets() {
        val settingsDir = listOf(
            File("app/src/main/java/com/tapwing/keyboard/settings"),
            File("src/main/java/com/tapwing/keyboard/settings")
        ).first { it.isDirectory }
        val callSites = settingsDir.walkTopDown()
            .filter { it.isFile && it.extension == "kt" && it.name != "SettingsRowComponents.kt" }
            .sumOf { file -> file.readLines().count { "MinimalToggleRow(" in it } }

        // Budget bumped 20 -> 21 to expose existing orthogonal `swipeBackspaceDeleteWord` setting in GlideTypingScreen.
        assertTrue("Expected <= 21 MinimalToggleRow call sites, found $callSites", callSites <= 21)
        assertTrue("Expected <= 6 top-level settings sections", SettingsSection.entries.size <= 6)
        assertTrue("Expected <= 3 onboarding steps", OnboardingStep.entries.size <= 3)
    }

    @Test
    fun subPanelFooterSpacerClearsSystemGlobeBarUnlessFloatingOrHidden() {
        assertEquals(44f, computeSubPanelFooterSpacerDp(showBottomNavBar = true, isFloating = false), 0.01f)
        assertEquals(0f, computeSubPanelFooterSpacerDp(showBottomNavBar = false, isFloating = false), 0.01f)
        assertEquals(0f, computeSubPanelFooterSpacerDp(showBottomNavBar = true, isFloating = true), 0.01f)
    }

    @Test
    fun showNumberRowTogglesTopNumberRow() {
        val withNumbers = KeyboardLayouts.rowsFor(KeyboardLayoutPage.LETTERS, "de", showGermanUmlauts = false, showNumberRow = true)
        val withoutNumbers = KeyboardLayouts.rowsFor(KeyboardLayoutPage.LETTERS, "de", showGermanUmlauts = false, showNumberRow = false)
        assertEquals(5, withNumbers.size)
        assertEquals(4, withoutNumbers.size)
    }

    @Test
    fun showGermanUmlautKeysAddsDirectUmlauts() {
        val withUmlauts = KeyboardLayouts.rowsFor(KeyboardLayoutPage.LETTERS, "de", showGermanUmlauts = true, showNumberRow = false)
            .flatten().map { it.label }.toSet()
        val withoutUmlauts = KeyboardLayouts.rowsFor(KeyboardLayoutPage.LETTERS, "de", showGermanUmlauts = false, showNumberRow = false)
            .flatten().map { it.label }.toSet()
        assertTrue("ü" in withUmlauts && "ö" in withUmlauts && "ä" in withUmlauts)
        assertFalse("ü" in withoutUmlauts)
    }

    @Test
    fun enabledLocalesCyclesOnlyActiveLanguages() {
        val enabled = listOf("de", "en")
        assertEquals("en", KeyboardLocales.nextEnabledLocale("de", enabled))
        assertEquals("de", KeyboardLocales.nextEnabledLocale("en", enabled))
    }

    @Test
    fun blockOffensiveWordsFiltersSuggestionCandidates() {
        val offensive = "fuck"
        assertTrue("Expected test word to be in offensive vocabulary", LanguageVocabularies.isOffensiveWord(offensive))
        val tmpDir = Files.createTempDirectory("tapwing-offensive-test").toFile()
        try {
            val store = AdaptiveDictionaryStore(File(tmpDir, "dict.tsv"), synchronousPersistence = true)
            store.addCustomWord(offensive, weight = 100)
            val blocked = SuggestionEngine.suggestionsFor(
                textBeforeCursor = "fuc",
                locale = "en",
                dictionaryStore = store,
                blockOffensiveWords = true
            )
            val allowed = SuggestionEngine.suggestionsFor(
                textBeforeCursor = "fuc",
                locale = "en",
                dictionaryStore = store,
                blockOffensiveWords = false
            )
            assertFalse(blocked.any { it.text.equals(offensive, ignoreCase = true) })
            assertTrue(allowed.any { it.text.equals(offensive, ignoreCase = true) })
        } finally {
            tmpDir.deleteRecursively()
        }
    }

    @Test
    fun incognitoModeBlocksCloudAudioContextAndRecoverableDraft() {
        val parakeet = LocalModelCatalog.recommendedSherpa()
        val plan = VoicePipelinePolicy.createPlan(
            VoicePolicyInput(
                processingMode = VoiceProcessingMode.BEST_QUALITY,
                writingMode = VoiceDictationMode.NATURAL_CLEANUP,
                isIncognitoMode = true,
                hasValidatedNetwork = true,
                installedModels = InstalledVoiceModels(offlineSpeechModel = parakeet),
                hasGeminiApiKey = true
            )
        )
        assertFalse(plan.privacyPolicy.cloudAudioAllowed)
        assertFalse(plan.privacyPolicy.cloudCleanupAllowed)
        assertFalse(plan.privacyPolicy.recoverableDraftAllowed)
    }

    @Test
    fun aiWritingToolsEnabledGatesQuickPolish() {
        assertTrue(VoiceCoordinatorCore.canRunQuickPolish(privateEditor = false, languageToolsAllowed = true, aiWritingToolsEnabled = true))
        assertFalse(VoiceCoordinatorCore.canRunQuickPolish(privateEditor = false, languageToolsAllowed = true, aiWritingToolsEnabled = false))
    }

    @Test
    fun voiceAllowSystemSpeechFallbackFlowsIntoSessionPlan() {
        val disabled = VoicePipelinePolicy.createPlan(
            VoicePolicyInput(
                processingMode = VoiceProcessingMode.AUTOMATIC,
                writingMode = VoiceDictationMode.NATURAL_CLEANUP,
                androidSystemSpeechAvailable = true,
                allowSystemSpeechFallbackConsent = false
            )
        )
        val enabled = VoicePipelinePolicy.createPlan(
            VoicePolicyInput(
                processingMode = VoiceProcessingMode.AUTOMATIC,
                writingMode = VoiceDictationMode.NATURAL_CLEANUP,
                androidSystemSpeechAvailable = true,
                allowSystemSpeechFallbackConsent = true
            )
        )
        assertFalse(disabled.allowSystemSpeechFallback)
        assertTrue(enabled.allowSystemSpeechFallback)
    }

    @Test
    fun voiceMultilingualCodeSwitchingChangesRecommendedSpeechBehavior() {
        val monoDe = LocalModelCatalog.recommendedForLocale("de-DE", multilingual = false, totalRamGb = 4)
        val multiDe = LocalModelCatalog.recommendedForLocale("de-DE", multilingual = true, totalRamGb = 4)
        assertNotEquals(monoDe.id, multiDe.id)
        assertTrue(multiDe.supportsMultilingualCodeSwitching)
    }

    @Test
    fun remainingBooleanPrefsRoundTripThroughBackupCodec() {
        val toggled = TapwingPrefs(
            hapticFeedback = false,
            soundOnKeypress = true,
            showKeyPopupPreview = false,
            glideTypingEnabled = false,
            autoCapitalize = false,
            doubleSpacePeriod = false,
            multilingualPredictions = false,
            showKeyBorders = true,
            largeKeyLabels = true,
            clipboardEnabled = false,
            learningEnabled = false,
            inlineAutofillEnabled = false
        )
        val restored = SettingsBackupCodec.importFromJson(SettingsBackupCodec.exportToJson(toggled))
        assertEquals(false, restored.hapticFeedback)
        assertEquals(true, restored.soundOnKeypress)
        assertEquals(false, restored.showKeyPopupPreview)
        assertEquals(false, restored.glideTypingEnabled)
        assertEquals(false, restored.autoCapitalize)
        assertEquals(false, restored.doubleSpacePeriod)
        assertEquals(false, restored.multilingualPredictions)
        assertEquals(true, restored.showKeyBorders)
        assertEquals(true, restored.largeKeyLabels)
        assertEquals(false, restored.clipboardEnabled)
        assertEquals(false, restored.learningEnabled)
        assertEquals(false, restored.inlineAutofillEnabled)
    }
}
