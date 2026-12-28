// SPDX-License-Identifier: GPL-3.0-or-later

package com.tapwing.keyboard.data

import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.emptyPreferences
import androidx.datastore.preferences.core.mutablePreferencesOf
import com.tapwing.keyboard.ai.CloudProviderPolicy
import com.tapwing.keyboard.ui.keyboard.computeKeyCornerRadiusDp
import com.tapwing.keyboard.ui.keyboard.computeKeyboardGridMetrics
import com.tapwing.keyboard.voice.VoicePipelinePolicy
import com.tapwing.keyboard.voice.VoicePolicyInput
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Step 1 verification tests for v2.12.0 optimal defaults, system adaptation,
 * upgrade preservation from 2.11.1, and fail-closed safety of `dictationProvider = GROQ_API`.
 */
class OptimalDefaultsAndMigrationTest {

    @Test
    fun freshInstallDefaultsFollowSystemThemeAndDarkModeByApiLevel() {
        assertEquals(ThemeMode.SLATE, defaultThemeMode(sdkInt = 29))
        assertEquals(ThemeMode.SLATE, defaultThemeMode(sdkInt = 30))
        assertEquals(ThemeMode.DYNAMIC, defaultThemeMode(sdkInt = 31))
        assertEquals(ThemeMode.DYNAMIC, defaultThemeMode(sdkInt = 36))

        val fresh = TapwingPrefs()
        assertEquals(DarkModePreference.SYSTEM, fresh.darkMode)
        assertEquals(defaultThemeMode(), fresh.themeMode)
        assertTrue(fresh.autoCorrect)
        assertEquals(AutoCorrectStrength.NORMAL, fresh.autoCorrectStrength)
        assertTrue(fresh.showNumberRow)
        assertTrue(fresh.inlineAutofillEnabled)
        assertTrue(fresh.smartFillEnabled)
        assertTrue(fresh.learningEnabled)
        assertTrue(fresh.proactiveUndo)
        assertTrue(fresh.smartBackspaceUndo)
        assertTrue(fresh.glideTypingEnabled)
        assertFalse(fresh.multiWordSwipeEnabled)
        assertFalse(fresh.smartProfileAutoLearn)
        assertFalse(fresh.voiceCloudSendContext)
        assertFalse(fresh.voiceCloudSendVocabulary)
        assertFalse(fresh.voiceAllowSystemSpeechFallback)
        assertFalse(fresh.clipboardAutoClearSystemSensitive)
        assertTrue(fresh.consentedCloudProviders.isEmpty())
    }

    @Test
    fun systemLocaleListDrivesEnabledLocalesAndSpacebarLabelDefault() {
        assertEquals(listOf("fr"), defaultEnabledLocalesFromList(listOf("fr-FR")))
        assertEquals(listOf("de", "en"), defaultEnabledLocalesFromList(listOf("de-DE", "en-US")))
        assertEquals(listOf("de", "en_GB"), defaultEnabledLocalesFromList(listOf("de-AT", "de-DE", "en-GB")))
        assertEquals(listOf("en"), defaultEnabledLocalesFromList(listOf("ja-JP")))

        val singleLocale = TapwingPrefs(activeLocale = "de", enabledLocales = listOf("de"))
        assertFalse(singleLocale.showSpacebarLanguageLabel)

        val multiLocale = TapwingPrefs(activeLocale = "de", enabledLocales = listOf("de", "en"))
        assertTrue(multiLocale.showSpacebarLanguageLabel)
    }

    @Test
    fun freshEmptyStoreReceivesNewOptimalDefaultsAfterMigrationStamp() = runBlocking {
        val store = InMemoryPreferencesDataStore(emptyPreferences())
        val repo = TapwingPreferencesRepository(
            dataStore = store,
            profileStorage = inMemoryProfileStorage(),
            isUserUnlockedProvider = { true },
            forTesting = Unit
        )

        val prefs = repo.prefsFlow.first()
        assertEquals(DarkModePreference.SYSTEM, prefs.darkMode)
        assertEquals(defaultThemeMode(), prefs.themeMode)
        assertEquals(prefs.enabledLocales.size > 1, prefs.showSpacebarLanguageLabel)
        assertEquals(
            TapwingPreferencesRepository.CURRENT_DEFAULTS_MIGRATION_VERSION,
            store.current[TapwingPreferencesRepository.Keys.DEFAULTS_MIGRATION_VERSION]
        )
    }

    @Test
    fun upgradeFrom2111PreservesLegacyImplicitDefaultsAndExplicitUserChoices() = runBlocking {
        // 1. Existing 2.11.1 user who never explicitly toggled THEME_MODE / DARK_MODE / SHOW_SPACEBAR_LABEL
        val legacyImplicit = mutablePreferencesOf(
            TapwingPreferencesRepository.Keys.INITIAL_ONBOARDING_COMPLETED to true,
            TapwingPreferencesRepository.Keys.ENABLED_LOCALES to "de,en",
            TapwingPreferencesRepository.Keys.ACTIVE_LOCALE to "de"
        )
        val storeImplicit = InMemoryPreferencesDataStore(legacyImplicit)
        val repoImplicit = TapwingPreferencesRepository(
            dataStore = storeImplicit,
            profileStorage = inMemoryProfileStorage(),
            isUserUnlockedProvider = { true },
            forTesting = Unit
        )
        val upgradedImplicit = repoImplicit.prefsFlow.first()
        assertEquals(ThemeMode.SLATE, upgradedImplicit.themeMode)
        assertEquals(DarkModePreference.DARK, upgradedImplicit.darkMode)
        assertFalse(upgradedImplicit.showSpacebarLanguageLabel)
        assertEquals(ThemeMode.SLATE.name, storeImplicit.current[TapwingPreferencesRepository.Keys.THEME_MODE])
        assertEquals(DarkModePreference.DARK.name, storeImplicit.current[TapwingPreferencesRepository.Keys.DARK_MODE])
        assertEquals(false, storeImplicit.current[TapwingPreferencesRepository.Keys.SHOW_SPACEBAR_LABEL])

        // 2. Existing 2.11.1 user with explicit saved preferences keeps every single one unchanged
        val legacyExplicit = mutablePreferencesOf(
            TapwingPreferencesRepository.Keys.INITIAL_ONBOARDING_COMPLETED to true,
            TapwingPreferencesRepository.Keys.THEME_MODE to ThemeMode.COBALT.name,
            TapwingPreferencesRepository.Keys.DARK_MODE to DarkModePreference.LIGHT.name,
            TapwingPreferencesRepository.Keys.SHOW_SPACEBAR_LABEL to true,
            TapwingPreferencesRepository.Keys.SHOW_GERMAN_UMLAUTS to true,
            TapwingPreferencesRepository.Keys.CLASSIC_RECT_KEYS to true,
            TapwingPreferencesRepository.Keys.LONG_PRESS_DELAY_MS to 340
        )
        val storeExplicit = InMemoryPreferencesDataStore(legacyExplicit)
        val repoExplicit = TapwingPreferencesRepository(
            dataStore = storeExplicit,
            profileStorage = inMemoryProfileStorage(),
            isUserUnlockedProvider = { true },
            forTesting = Unit
        )
        val upgradedExplicit = repoExplicit.prefsFlow.first()
        assertEquals(ThemeMode.COBALT, upgradedExplicit.themeMode)
        assertEquals(DarkModePreference.LIGHT, upgradedExplicit.darkMode)
        assertTrue(upgradedExplicit.showSpacebarLanguageLabel)
        assertTrue(upgradedExplicit.showGermanUmlautKeys)
        assertTrue(upgradedExplicit.classicRectKeys)
        assertEquals(340, upgradedExplicit.longPressDelayMs)
    }

    @Test
    fun defaultGroqDictationProviderNeverSendsDataWithoutConsent() {
        val defaults = TapwingPrefs()
        assertEquals(AiProviderType.GROQ_API, defaults.dictationProvider)
        assertFalse(CloudProviderPolicy.hasConsent(defaults.consentedCloudProviders, defaults.dictationProvider))
        assertFalse(CloudProviderPolicy.isConsentValid(null, defaults.dictationProvider))

        val plan = VoicePipelinePolicy.createPlan(
            VoicePolicyInput(
                processingMode = defaults.voiceProcessingMode,
                writingMode = defaults.voiceMode,
                sttPipelineMode = defaults.sttPipelineMode,
                legacyEngineMode = defaults.voiceEngine,
                activeLocale = defaults.activeLocale,
                hasValidatedNetwork = true,
                primaryCloudAudioProvider = defaults.dictationProvider,
                primaryCloudAudioModel = defaults.dictationModel,
                hasPrimaryCloudAudioKey = true,
                consentedCloudProviders = defaults.consentedCloudProviders
            )
        )
        assertFalse("Cloud audio must stay blocked without explicit consent", plan.privacyPolicy.cloudAudioAllowed)
        assertFalse("Cloud cleanup must stay blocked without explicit consent", plan.privacyPolicy.cloudCleanupAllowed)
        assertFalse("Cloud context must stay blocked without explicit consent", plan.privacyPolicy.cloudCursorContextAllowed)
    }

    @Test
    fun keyGeometryMetricsMeasureClassicRectVsRoundedExpressiveKeys() {
        val rounded = computeKeyboardGridMetrics(
            presetRowHeightDp = 48,
            scalePercent = 100,
            showNumberRow = true,
            roundedExpressiveKeys = true,
            activeRowCount = 5,
            screenWidthDp = 400,
            screenHeightDp = 800,
            classicRectKeys = false
        )
        val classic = computeKeyboardGridMetrics(
            presetRowHeightDp = 48,
            scalePercent = 100,
            showNumberRow = true,
            roundedExpressiveKeys = false,
            activeRowCount = 5,
            screenWidthDp = 400,
            screenHeightDp = 800,
            classicRectKeys = true
        )
        // Same total grid height, classic rectangular keys expose taller visible key cap (+3 dp per row)
        assertEquals(rounded.totalGridHeightDp, classic.totalGridHeightDp, 0.01f)
        assertTrue(classic.keyVisualHeightDp > rounded.keyVisualHeightDp)
        assertEquals(0f, computeKeyCornerRadiusDp(false, false, false, false, classicRectKeys = true), 0.01f)
        assertEquals(28f, computeKeyCornerRadiusDp(false, false, true, false, classicRectKeys = false), 0.01f)
    }

    private fun inMemoryProfileStorage(): PersonalProfileStorage {
        val strMap = mutableMapOf<String, String?>()
        val boolMap = mutableMapOf<String, Boolean>()
        return PersonalProfileStorage(
            isUnlocked = { true },
            kvStore = object : PersonalProfileStorage.KvStore {
                override fun getString(key: String): String? = strMap[key]
                override fun getBoolean(key: String, default: Boolean): Boolean = boolMap[key] ?: default
                override fun putValues(strings: Map<String, String?>, booleans: Map<String, Boolean>) {
                    strings.forEach { (k, v) -> if (v == null) strMap.remove(k) else strMap[k] = v }
                    boolMap.putAll(booleans)
                }
                override fun clearAll() {
                    strMap.clear()
                    boolMap.clear()
                }
            },
            cipherBackend = object : PersonalProfileStorage.CipherBackend {
                override fun encrypt(plainText: String): Pair<String, String> = plainText to "iv"
                override fun decrypt(cipherB64: String, ivB64: String): String = cipherB64
            },
            loadInitialAsync = false
        )
    }

    private class InMemoryPreferencesDataStore(
        initial: Preferences
    ) : DataStore<Preferences> {
        private val state = MutableStateFlow(initial)
        val current: Preferences get() = state.value
        override val data: Flow<Preferences> = state

        override suspend fun updateData(
            transform: suspend (t: Preferences) -> Preferences
        ): Preferences {
            val updated = transform(state.value)
            state.value = updated
            return updated
        }
    }
}
