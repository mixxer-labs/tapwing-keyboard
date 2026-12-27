// SPDX-License-Identifier: GPL-3.0-or-later

package com.tapwing.keyboard.voice

import com.tapwing.keyboard.ai.LocalModelKind
import com.tapwing.keyboard.ai.LocalModelSpec
import com.tapwing.keyboard.data.AiProviderType
import com.tapwing.keyboard.data.SettingsBackupCodec
import com.tapwing.keyboard.data.TapwingPrefs
import com.tapwing.keyboard.data.VoiceDictationMode
import com.tapwing.keyboard.data.VoiceProcessingMode
import com.tapwing.keyboard.stt.SttPipelineMode
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

class A01VoicePrivacyFailClosedTest {

    private val offlineModel = LocalModelSpec(
        id = "sherpa-test-offline",
        kind = LocalModelKind.SHERPA_TRANSDUCER,
        displayName = "Test Offline",
        fileName = "offline",
        approxSizeMb = 100,
        minRamGb = 3,
        downloadUrl = "https://example.invalid/offline.tar.bz2",
        repoUrl = "https://example.invalid/offline",
        summaryDe = "Test",
        summaryEn = "Test",
        supportedLanguages = setOf("de", "en"),
        supportsMultilingualCodeSwitching = true
    )

    @Test
    fun freshInstallWithoutModelFailsClosedByDefault() {
        val plan = VoicePipelinePolicy.createPlan(
            VoicePolicyInput(
                processingMode = VoiceProcessingMode.AUTOMATIC,
                writingMode = VoiceDictationMode.NATURAL_CLEANUP,
                androidOnDeviceAvailable = false,
                androidSystemSpeechAvailable = true,
                allowSystemSpeechFallbackConsent = false
            )
        )
        assertFalse(plan.allowSystemSpeechFallback)
        assertEquals(
            VoiceControllerCore.TwoPassEntryAction.ERROR_NO_MODEL,
            VoiceControllerCore.resolveTwoPassEntryAction(plan, systemSpeechAvailable = true)
        )
    }

    @Test
    fun consentedFallbackNeverOverridesOfflinePrivateIncognitoSensitiveOrNoLearning() {
        val cases = listOf(
            "offline_only" to VoicePolicyInput(
                processingMode = VoiceProcessingMode.OFFLINE_ONLY,
                writingMode = VoiceDictationMode.NATURAL_CLEANUP,
                androidSystemSpeechAvailable = true,
                allowSystemSpeechFallbackConsent = true
            ),
            "local_only" to VoicePolicyInput(
                processingMode = VoiceProcessingMode.AUTOMATIC,
                writingMode = VoiceDictationMode.NATURAL_CLEANUP,
                sttPipelineMode = SttPipelineMode.LOCAL_ONLY,
                androidSystemSpeechAvailable = true,
                allowSystemSpeechFallbackConsent = true
            ),
            "private_editor" to VoicePolicyInput(
                processingMode = VoiceProcessingMode.AUTOMATIC,
                writingMode = VoiceDictationMode.NATURAL_CLEANUP,
                isPrivateEditor = true,
                androidSystemSpeechAvailable = true,
                allowSystemSpeechFallbackConsent = true
            ),
            "incognito" to VoicePolicyInput(
                processingMode = VoiceProcessingMode.AUTOMATIC,
                writingMode = VoiceDictationMode.NATURAL_CLEANUP,
                isIncognitoMode = true,
                androidSystemSpeechAvailable = true,
                allowSystemSpeechFallbackConsent = true
            ),
            "sensitive_field" to VoicePolicyInput(
                processingMode = VoiceProcessingMode.AUTOMATIC,
                writingMode = VoiceDictationMode.NATURAL_CLEANUP,
                isSensitiveContextField = true,
                androidSystemSpeechAvailable = true,
                allowSystemSpeechFallbackConsent = true
            ),
            "no_personalized_learning" to VoicePolicyInput(
                processingMode = VoiceProcessingMode.AUTOMATIC,
                writingMode = VoiceDictationMode.NATURAL_CLEANUP,
                languageToolsAllowed = false,
                androidSystemSpeechAvailable = true,
                allowSystemSpeechFallbackConsent = true
            )
        )
        for ((name, input) in cases) {
            val plan = VoicePipelinePolicy.createPlan(input)
            assertFalse("Fallback must stay blocked for $name", plan.allowSystemSpeechFallback)
        }
    }

    @Test
    fun consentedFallbackNotUsedWhenLocalOrOnDeviceSpeechExists() {
        val withLocalModel = VoicePipelinePolicy.createPlan(
            VoicePolicyInput(
                processingMode = VoiceProcessingMode.AUTOMATIC,
                writingMode = VoiceDictationMode.NATURAL_CLEANUP,
                installedModels = InstalledVoiceModels(offlineSpeechModel = offlineModel),
                androidSystemSpeechAvailable = true,
                allowSystemSpeechFallbackConsent = true
            )
        )
        assertFalse(withLocalModel.allowSystemSpeechFallback)
        assertEquals(VoiceFinalEngine.LOCAL_OFFLINE_STT, withLocalModel.finalEngine)

        val withAndroidOnDevice = VoicePipelinePolicy.createPlan(
            VoicePolicyInput(
                processingMode = VoiceProcessingMode.AUTOMATIC,
                writingMode = VoiceDictationMode.NATURAL_CLEANUP,
                androidOnDeviceAvailable = true,
                androidSystemSpeechAvailable = true,
                allowSystemSpeechFallbackConsent = true
            )
        )
        assertFalse(withAndroidOnDevice.allowSystemSpeechFallback)
        assertEquals(VoiceFinalEngine.ANDROID_ON_DEVICE, withAndroidOnDevice.finalEngine)
    }

    @Test
    fun revokingConsentReturnsPlanToFailClosed() {
        val granted = VoicePipelinePolicy.createPlan(
            VoicePolicyInput(
                processingMode = VoiceProcessingMode.AUTOMATIC,
                writingMode = VoiceDictationMode.NATURAL_CLEANUP,
                androidSystemSpeechAvailable = true,
                allowSystemSpeechFallbackConsent = true
            )
        )
        assertTrue(granted.allowSystemSpeechFallback)

        val revoked = VoicePipelinePolicy.createPlan(
            VoicePolicyInput(
                processingMode = VoiceProcessingMode.AUTOMATIC,
                writingMode = VoiceDictationMode.NATURAL_CLEANUP,
                androidSystemSpeechAvailable = true,
                allowSystemSpeechFallbackConsent = false
            )
        )
        assertFalse(revoked.allowSystemSpeechFallback)
    }

    @Test
    fun systemCloudFallbackLabelNeverClaimsOffline() {
        val de = VoiceControllerCore.resolveSystemSpeechLabel(onDevice = false, de = true)
        val en = VoiceControllerCore.resolveSystemSpeechLabel(onDevice = false, de = false)
        assertTrue(de.contains("Cloud", ignoreCase = true))
        assertTrue(en.contains("cloud", ignoreCase = true))
        assertFalse(de.contains("offline", ignoreCase = true))
        assertFalse(en.contains("offline", ignoreCase = true))
    }

    @Test
    fun settingsBackupExcludesSystemSpeechFallbackConsent() {
        assertTrue("voiceAllowSystemSpeechFallback" in SettingsBackupCodec.excludedFieldNames)
        val source = TapwingPrefs(voiceAllowSystemSpeechFallback = true)
        val exported = SettingsBackupCodec.exportToJson(source)
        assertFalse(exported.contains("voiceAllowSystemSpeechFallback"))

        val imported = SettingsBackupCodec.importFromJson(exported, TapwingPrefs(voiceAllowSystemSpeechFallback = false))
        assertFalse(imported.voiceAllowSystemSpeechFallback)
    }

    @Test
    fun externalVoiceRunnerFailsClosedWithoutLocalModelOrConsentedCloud() {
        val basePrefs = TapwingPrefs(
            voiceAllowSystemSpeechFallback = true,
            consentedCloudProviders = setOf(AiProviderType.GROQ_API.name)
        )
        val fresh = selectExternalVoiceEngine(
            localCandidate = null,
            prefs = TapwingPrefs(voiceAllowSystemSpeechFallback = true),
            preferOffline = false,
            apiKeyFor = { "fake-key" }
        )
        assertEquals(ExternalVoiceEngineChoice.NoModelAvailable, fresh)

        val offline = selectExternalVoiceEngine(
            localCandidate = null,
            prefs = basePrefs,
            preferOffline = true,
            apiKeyFor = { "fake-key" }
        )
        assertEquals(ExternalVoiceEngineChoice.NoModelAvailable, offline)

        val sensitive = selectExternalVoiceEngine(
            localCandidate = null,
            prefs = basePrefs,
            preferOffline = false,
            apiKeyFor = { "fake-key" },
            isSensitiveEditor = true
        )
        assertEquals(ExternalVoiceEngineChoice.NoModelAvailable, sensitive)

        val noLearning = selectExternalVoiceEngine(
            localCandidate = null,
            prefs = basePrefs,
            preferOffline = false,
            apiKeyFor = { "fake-key" },
            noPersonalizedLearning = true
        )
        assertEquals(ExternalVoiceEngineChoice.NoModelAvailable, noLearning)

        val localWins = selectExternalVoiceEngine(
            localCandidate = offlineModel to File("/tmp/fake"),
            prefs = basePrefs.copy(incognitoMode = true),
            preferOffline = true,
            apiKeyFor = { "" }
        )
        assertTrue(localWins is ExternalVoiceEngineChoice.LocalModel)
    }
}
