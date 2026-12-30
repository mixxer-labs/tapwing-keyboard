// SPDX-License-Identifier: GPL-3.0-or-later

package com.tapwing.keyboard.voice

import android.speech.SpeechRecognizer
import com.tapwing.keyboard.ai.CloudProviderPolicy
import com.tapwing.keyboard.ai.LocalModelCatalog
import com.tapwing.keyboard.data.AiProviderType
import com.tapwing.keyboard.data.SettingsBackupCodec
import com.tapwing.keyboard.data.TapwingPrefs
import com.tapwing.keyboard.data.VoiceEngineMode
import com.tapwing.keyboard.data.VoiceEngineTierPreference
import com.tapwing.keyboard.data.VoiceProcessingMode
import com.tapwing.keyboard.settings.DictationModeMapping
import com.tapwing.keyboard.settings.SimpleSttMode
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class VoiceBackendConsolidationTest {

    @Test
    fun curatedPrimarySpeechModelsReturnParakeetUltraDefaultAndFastConformerCompact() {
        val deModels = LocalModelCatalog.curatedPrimarySpeechModels("de-DE")
        assertEquals(2, deModels.size)
        assertTrue(deModels.all { it.kind.isSherpa })
        assertEquals(LocalModelCatalog.ID_PARAKEET_ULTRA, deModels[0].id)
        assertEquals(LocalModelCatalog.ID_FASTCONFORMER_DE, deModels[1].id)
        assertTrue(deModels.all { it.sha256.length == 64 && it.exactSizeBytes > 0L })

        val enModels = LocalModelCatalog.curatedPrimarySpeechModels("en-US", totalRamGb = 6)
        assertEquals(2, enModels.size)
        assertEquals(LocalModelCatalog.ID_PARAKEET_ULTRA, enModels[0].id)
        assertTrue(enModels.all { it.sha256.length == 64 && it.exactSizeBytes > 0L })

        val deCompact = LocalModelCatalog.curatedPrimarySpeechModels("de-DE", totalRamGb = 4)
        assertEquals(listOf(LocalModelCatalog.ID_FASTCONFORMER_DE), deCompact.map { it.id })
    }

    @Test
    fun systemSpeechErrorMessagesAreLocalizedAndClear() {
        assertEquals(
            "Netzwerk-Timeout bei Spracherkennung",
            SystemSpeechSessionRunner.mapSpeechError(SpeechRecognizer.ERROR_NETWORK_TIMEOUT, "de-DE")
        )
        assertEquals(
            "Speech network timeout",
            SystemSpeechSessionRunner.mapSpeechError(SpeechRecognizer.ERROR_NETWORK, "en-US")
        )
        assertEquals(
            "Mikrofonberechtigung fehlt",
            SystemSpeechSessionRunner.mapSpeechError(SpeechRecognizer.ERROR_INSUFFICIENT_PERMISSIONS, "de")
        )
        assertEquals(
            "No speech matched",
            SystemSpeechSessionRunner.mapSpeechError(SpeechRecognizer.ERROR_NO_MATCH, "en-GB")
        )
        assertEquals(
            "Audio recording error",
            SystemSpeechSessionRunner.mapSpeechError(SpeechRecognizer.ERROR_AUDIO, "en")
        )
    }

    @Test
    fun legacyVoicePrefsMigrateCleanlyAndKeepConsentBoundariesIntact() {
        val legacyJson = """{"schemaVersion":1,"voiceEngineTier":"CLOUD","voiceEngine":"CLOUD","voiceTwoPassPipelineEnabled":false}"""
        val restored = SettingsBackupCodec.importFromJson(legacyJson, TapwingPrefs())
        assertEquals(VoiceProcessingMode.BEST_QUALITY, restored.voiceProcessingMode)
        assertFalse(restored.voiceTwoPassPipelineEnabled)
        assertFalse(CloudProviderPolicy.hasConsent(restored.consentedCloudProviders, AiProviderType.GROQ_API))

        val switchedLocal = DictationModeMapping.applySttMode(
            prefs = restored.copy(consentedCloudProviders = setOf(AiProviderType.GROQ_API.name)),
            mode = SimpleSttMode.LOCAL,
            androidOnDeviceAvailable = true
        )
        assertFalse(switchedLocal.voiceEngine.usesCloudAudio)
        assertEquals(VoiceEngineMode.LOCAL_WHISPER, switchedLocal.voiceEngine)
        assertEquals(VoiceEngineTierPreference.AUTO, switchedLocal.voiceEngineTier)
    }
}
