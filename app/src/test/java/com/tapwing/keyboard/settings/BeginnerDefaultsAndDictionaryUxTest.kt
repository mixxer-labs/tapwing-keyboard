// SPDX-License-Identifier: MIT

package com.tapwing.keyboard.settings

import com.tapwing.keyboard.ai.LocalModelCatalog
import com.tapwing.keyboard.data.AiProviderType
import com.tapwing.keyboard.data.AutoCorrectStrength
import com.tapwing.keyboard.data.TapwingPrefs
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class BeginnerDefaultsAndDictionaryUxTest {

    @Test
    fun freshInstallDefaultsAreBeginnerSafeAndLocalFirst() {
        val defaults = TapwingPrefs()
        assertTrue(defaults.autoCorrect)
        assertEquals(AutoCorrectStrength.NORMAL, defaults.autoCorrectStrength)
        assertTrue(defaults.smartBackspaceUndo)
        assertTrue(defaults.proactiveUndo)
        assertTrue(defaults.hapticFeedback)
        assertTrue(defaults.showNumberRow)
        assertTrue(defaults.consentedCloudProviders.isEmpty())
        assertEquals(AiProviderType.LOCAL_RULES, defaults.aiProvider)
    }

    @Test
    fun filterDisplayableCustomWordsHidesStockWordsByDefault() {
        val entries = listOf("und" to 92, "Tapwing" to 12, "der" to 40, "Graz" to 5)
        val stock = setOf("und", "der", "die", "das")
        val filtered = filterDisplayableCustomWords(entries, stock, showStockWords = false)
        assertEquals(listOf("Tapwing" to 12, "Graz" to 5), filtered)

        val all = filterDisplayableCustomWords(entries, stock, showStockWords = true)
        assertEquals(4, all.size)
    }

    @Test
    fun onboardingSelectsCompactModelForLowRamAndMultilingualFor6GbPlus() {
        val compact = OnboardingFlow.selectRecommendedSpeechModel(
            models = LocalModelCatalog.speechModels,
            totalRamGb = 4,
            languageCode = "de"
        )
        assertEquals(LocalModelCatalog.ID_FASTCONFORMER_DE, compact?.id)

        val multi = OnboardingFlow.selectRecommendedSpeechModel(
            models = LocalModelCatalog.speechModels,
            totalRamGb = 8,
            languageCode = "de"
        )
        assertEquals(LocalModelCatalog.ID_PARAKEET_ULTRA, multi?.id)
    }
}
