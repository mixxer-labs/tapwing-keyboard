// SPDX-License-Identifier: GPL-3.0-or-later

package com.tapwing.keyboard.voice

import com.tapwing.keyboard.ai.LocalModelCatalog
import com.tapwing.keyboard.ai.LocalModelManager
import com.tapwing.keyboard.data.AiProviderType
import com.tapwing.keyboard.data.TapwingPrefs
import com.tapwing.keyboard.data.VoiceDictationMode
import com.tapwing.keyboard.data.VoiceEngineMode
import com.tapwing.keyboard.data.VoiceProcessingMode
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

class DictationTrackDHardeningTest {

    // ---- Task 1: Defaults, fidelity, no profanity filter, no unrequested language switching, 1-tap verbatim ----

    @Test
    fun dictationDefaultsAreLocalFirstWithNoProfanityFilterAndNoUnrequestedCloud() {
        val defaults = TapwingPrefs()
        assertTrue(DictationDefaultsPolicy.isLocalFirstEffective(defaults))
        assertFalse(DictationDefaultsPolicy.isProfanityFilterEnabled())
        assertFalse(defaults.voiceAllowSystemSpeechFallback)
        assertTrue(defaults.consentedCloudProviders.isEmpty())
        assertEquals(VoiceEngineMode.AUTO_LOCAL_FIRST, defaults.voiceEngine)

        val consentedCloud = defaults.copy(
            consentedCloudProviders = setOf(AiProviderType.GROQ_API.name)
        )
        assertFalse(DictationDefaultsPolicy.isLocalFirstEffective(consentedCloud))
    }

    @Test
    fun oneTapVerbatimToggleSwitchesAndRestoresPreviousMode() {
        // NATURAL_CLEANUP -> VERBATIM (remembers NATURAL_CLEANUP)
        val (toVerbatim, remembered1) = DictationDefaultsPolicy.toggleVerbatim(
            currentMode = VoiceDictationMode.NATURAL_CLEANUP,
            previousNonVerbatimMode = VoiceDictationMode.CONCISE
        )
        assertEquals(VoiceDictationMode.VERBATIM, toVerbatim)
        assertEquals(VoiceDictationMode.NATURAL_CLEANUP, remembered1)
        assertTrue(DictationDefaultsPolicy.isVerbatim(toVerbatim))

        // VERBATIM -> restores NATURAL_CLEANUP
        val (restored1, _) = DictationDefaultsPolicy.toggleVerbatim(
            currentMode = toVerbatim,
            previousNonVerbatimMode = remembered1
        )
        assertEquals(VoiceDictationMode.NATURAL_CLEANUP, restored1)

        // CONCISE -> VERBATIM -> CONCISE
        val (toVerbatim2, remembered2) = DictationDefaultsPolicy.toggleVerbatim(
            currentMode = VoiceDictationMode.CONCISE,
            previousNonVerbatimMode = VoiceDictationMode.NATURAL_CLEANUP
        )
        assertEquals(VoiceDictationMode.VERBATIM, toVerbatim2)
        assertEquals(VoiceDictationMode.CONCISE, remembered2)
        val (restored2, _) = DictationDefaultsPolicy.toggleVerbatim(
            currentMode = toVerbatim2,
            previousNonVerbatimMode = remembered2
        )
        assertEquals(VoiceDictationMode.CONCISE, restored2)

        // Guard against corrupt previousNonVerbatimMode == VERBATIM
        val (safeRestore, _) = DictationDefaultsPolicy.toggleVerbatim(
            currentMode = VoiceDictationMode.VERBATIM,
            previousNonVerbatimMode = VoiceDictationMode.VERBATIM
        )
        assertEquals(VoiceDictationMode.NATURAL_CLEANUP, safeRestore)
    }

    @Test
    fun verbatimModeAndLanguageSwitchingPolicyPreserveExactWordingIncludingProfanity() {
        val rawDe = "Verdammt nochmal, das ist äh total scheiße gelaufen"
        val verbatimOut = NaturalVoiceCleaner.cleanForMode(
            rawTranscript = rawDe,
            locale = "de-DE",
            mode = VoiceDictationMode.VERBATIM
        )
        assertEquals(rawDe, verbatimOut)
        assertTrue(
            DictationFidelityGuard.isFaithfulForMode(
                rawTranscript = rawDe,
                candidate = verbatimOut,
                mode = VoiceDictationMode.VERBATIM
            )
        )

        assertTrue(DictationDefaultsPolicy.isLanguageSwitchAllowed(multilingualEnabled = true, strictLanguageLock = false))
        assertFalse(DictationDefaultsPolicy.isLanguageSwitchAllowed(multilingualEnabled = false, strictLanguageLock = false))
        assertFalse(DictationDefaultsPolicy.isLanguageSwitchAllowed(multilingualEnabled = true, strictLanguageLock = true))
    }

    // ---- Task 2: Zero text loss lifecycle hardening ----

    @Test
    fun recoverableDraftSurvivesCancelFocusLossDisconnectTimeoutAndFinalPassFailure() {
        val reasons = listOf(
            WavStopReason.USER_STOP to DraftRecoveryReason.CANCELLED,
            WavStopReason.AUDIO_FOCUS_LOST to DraftRecoveryReason.FOCUS_LOSS,
            WavStopReason.DEVICE_DISCONNECTED to DraftRecoveryReason.DEVICE_DISCONNECTED,
            WavStopReason.MAX_DURATION_REACHED to DraftRecoveryReason.TIMEOUT,
            WavStopReason.SILENCE_TIMEOUT to DraftRecoveryReason.TIMEOUT,
            WavStopReason.RECORD_ERROR to DraftRecoveryReason.FINAL_PASS_FAILED
        )
        for ((stopReason, expected) in reasons) {
            assertEquals(expected, VoiceControllerCore.mapStopReasonToDraftReason(stopReason))
            val draft = VoiceControllerCore.resolveCancelDraft(
                allowRecoverableDraft = true,
                previewText = "  Wichtige Nachricht ohne Verlust  ",
                stopReason = stopReason
            )
            assertNotNull("Expected recoverable draft for $stopReason", draft)
            assertEquals("Wichtige Nachricht ohne Verlust", draft?.first)
            assertEquals(expected, draft?.second)
        }
    }

    @Test
    fun recoverableDraftIsBlockedInPrivateSessionsAndRespectsSingleConsumeAndTtl() {
        assertNull(
            VoiceControllerCore.resolveCancelDraft(
                allowRecoverableDraft = false,
                previewText = "Geheimer Text",
                stopReason = WavStopReason.AUDIO_FOCUS_LOST
            )
        )
        assertNull(
            VoiceControllerCore.resolveCancelDraft(
                allowRecoverableDraft = true,
                previewText = "   ",
                stopReason = WavStopReason.USER_STOP
            )
        )

        var nowMs = 1_000L
        val guard = VoiceSessionLifecycleGuard(clockMs = { nowMs })
        val s1 = guard.beginSession()
        assertTrue(
            guard.registerRecoverableDraft(
                sessionId = s1,
                text = "Hallo Welt, nichts verloren",
                reason = DraftRecoveryReason.FOCUS_LOSS
            )
        )
        assertTrue(guard.hasRecoverableDraft())
        // Invalidating with preserveDraft=true wipes audio bytes while keeping the text draft.
        val audioBytes = ByteArray(WavHeaderUtil.HEADER_BYTES + 64) { 9 }
        assertTrue(guard.registerRetryAudioBytes(s1, audioBytes))
        guard.invalidateActiveSession(preserveDraft = true)
        assertTrue("Audio retry bytes must still be zeroed on cancel", audioBytes.all { it == 0.toByte() })
        assertNull(guard.consumeValidRetryArtifact())
        assertTrue(guard.hasRecoverableDraft())

        val restored = guard.consumeRecoverableDraft()
        assertNotNull(restored)
        assertEquals("Hallo Welt, nichts verloren", restored?.text)
        assertEquals(DraftRecoveryReason.FOCUS_LOSS, restored?.reason)
        // Single-consume
        assertNull(guard.consumeRecoverableDraft())

        // TTL expiry
        val s2 = guard.beginSession()
        assertTrue(
            guard.registerRecoverableDraft(
                sessionId = s2,
                text = "Vergänglicher Entwurf",
                reason = DraftRecoveryReason.CANCELLED,
                maxAgeMs = 5_000L
            )
        )
        nowMs += 5_001L
        assertFalse(guard.hasRecoverableDraft())
        assertNull(guard.consumeRecoverableDraft())
    }

    // ---- Task 3: First-run model recommendation with RAM + storage + exactSizeBytes ----

    @Test
    fun firstRunModelRecommendationSelectsOneModelFittingRamAndStorageWithExactSizeBytes() {
        val roomyDe = DictationSetupAdvisor.recommendFirstRunModel(
            locale = "de-DE",
            multilingual = false,
            totalRamGb = 6,
            freeStorageBytes = 5_000_000_000L
        )
        assertNotNull(roomyDe.model)
        assertEquals(FirstRunModelStatus.RECOMMENDED, roomyDe.status)
        assertTrue(roomyDe.fitsRam)
        assertTrue(roomyDe.fitsStorage)
        assertEquals(roomyDe.model?.exactSizeBytes, roomyDe.exactSizeBytes)
        assertTrue(roomyDe.exactSizeBytes > 0L)
        assertTrue(roomyDe.requiredFreeBytes >= roomyDe.exactSizeBytes)
        assertTrue(roomyDe.summaryDe.isNotBlank())
        assertTrue(roomyDe.summaryEn.isNotBlank())

        // Tight storage forces fallback to a smaller compatible model fitting storage.
        val primary = checkNotNull(roomyDe.model)
        val primaryRequired = LocalModelManager.requiredSpaceMbFor(primary) * 1_000_000L
        val tightDe = DictationSetupAdvisor.recommendFirstRunModel(
            locale = "de-DE",
            multilingual = false,
            totalRamGb = 6,
            freeStorageBytes = primaryRequired - 10_000_000L
        )
        if (tightDe.model != null) {
            assertEquals(FirstRunModelStatus.FALLBACK_FOR_STORAGE, tightDe.status)
            assertTrue(tightDe.fitsStorage)
            assertTrue(tightDe.requiredFreeBytes <= primaryRequired - 10_000_000L)
            assertEquals(tightDe.model.exactSizeBytes, tightDe.exactSizeBytes)
        }

        // Tiny storage reports INSUFFICIENT_STORAGE cleanly with no model selected.
        val noSpace = DictationSetupAdvisor.recommendFirstRunModel(
            locale = "de-DE",
            multilingual = false,
            totalRamGb = 6,
            freeStorageBytes = 10_000_000L
        )
        assertNull(noSpace.model)
        assertEquals(FirstRunModelStatus.INSUFFICIENT_STORAGE, noSpace.status)
        assertFalse(noSpace.fitsStorage)
        assertTrue(noSpace.exactSizeBytes > 0L)
        assertTrue(noSpace.requiredFreeBytes > 10_000_000L)
    }

    @Test
    fun honestyPolicySurfacesExactSizeBytesForRecommendedModel() {
        val recommended = LocalModelCatalog.recommendedForLocale("de-DE", false, totalRamGb = 4)
        val status = DictationHonestyPolicy.evaluate(
            isLocalModelActive = false,
            isAndroidOffline = false,
            isExplicitCloud = false,
            isSystemSpeechFallback = true,
            prefs = TapwingPrefs(voiceProcessingMode = VoiceProcessingMode.AUTOMATIC),
            recommendedModel = recommended,
            hasInstalledLocalModel = false
        )
        assertNotNull(status.missingModelNotice)
        assertEquals(recommended.exactSizeBytes, status.missingModelNotice?.exactSizeBytes)
        assertEquals(recommended.approxSizeMb, status.missingModelNotice?.approxSizeMb)
        assertTrue((status.missingModelNotice?.exactSizeBytes ?: 0L) > 0L)
    }

    @Test
    fun catalogModelsAllHavePinnedSha256AndExactSizeBytes() {
        assertTrue(LocalModelCatalog.allModels.isNotEmpty())
        val shaRegex = Regex("^[0-9a-f]{64}$")
        for (spec in LocalModelCatalog.allModels) {
            assertTrue("Missing exactSizeBytes for ${spec.id}", spec.exactSizeBytes > 0L)
            assertTrue(
                "Invalid SHA-256 for ${spec.id}: '${spec.sha256}'",
                shaRegex.matches(spec.sha256.trim().lowercase())
            )
            assertTrue("Non-HTTPS URL for ${spec.id}", LocalModelManager.isHttpsUrl(spec.downloadUrl))
        }
    }

    // ---- Task 5: ACTION_SCREEN_OFF unload & no warmup outside mic press ----

    @Test
    fun imeServiceNeverWarmsModelsAndAllVoiceServicesUnloadOnScreenOff() {
        val imeSrc = File("src/main/java/com/tapwing/keyboard/ime/TapwingInputMethodService.kt").readText()
        assertFalse(imeSrc.contains("warmInstalledLocalModel"))
        assertFalse(imeSrc.contains("warmSpeechModel"))
        assertFalse(imeSrc.contains(".warmModel("))

        val screenOffIdx = imeSrc.indexOf("Intent.ACTION_SCREEN_OFF")
        assertTrue(screenOffIdx > 0)
        val screenOffBlock = imeSrc.substring(screenOffIdx, (screenOffIdx + 1400).coerceAtMost(imeSrc.length))
        assertTrue(screenOffBlock.contains("LocalInferenceEngine.unloadAll()"))
        assertTrue(screenOffBlock.contains("LocalLlmEngine.unloadAll()"))
        assertTrue(screenOffBlock.contains("LocalAudioLlmEngine.unloadAll()"))
        assertTrue(screenOffBlock.contains("SherpaOnnxEngine.unloadAll()"))

        val inferenceSrc = File("src/main/java/com/tapwing/keyboard/ai/LocalInferenceEngine.kt").readText()
        val unloadIdx = inferenceSrc.indexOf("fun unloadAll()")
        assertTrue(unloadIdx > 0)
        val unloadBlock = inferenceSrc.substring(unloadIdx, (unloadIdx + 400).coerceAtMost(inferenceSrc.length))
        assertTrue(unloadBlock.contains("SherpaOnnxEngine.unloadAll()"))
        assertTrue(unloadBlock.contains("MoonshineOnnxEngine.unloadAll()"))
        assertTrue(unloadBlock.contains("LocalLlmEngine.unloadAll()"))
        assertTrue(unloadBlock.contains("LocalAudioLlmEngine.unloadAll()"))

        val voiceServices = listOf(
            "src/main/java/com/tapwing/keyboard/ai/IsolatedAiService.kt" to "cancelActiveWorkAndUnload()",
            "src/main/java/com/tapwing/keyboard/voice/TapwingRecognitionService.kt" to "runner.releaseNativeEngines()",
            "src/main/java/com/tapwing/keyboard/voice/TapwingVoiceInputMethodService.kt" to "runner.releaseNativeEngines()",
            "src/main/java/com/tapwing/keyboard/voice/TapwingVoiceRecognitionActivity.kt" to "runner.releaseNativeEngines()"
        )
        for ((path, expectedUnloadCall) in voiceServices) {
            val src = File(path).readText()
            assertTrue("$path must register ACTION_SCREEN_OFF", src.contains("IntentFilter(Intent.ACTION_SCREEN_OFF)"))
            assertTrue("$path must use RECEIVER_NOT_EXPORTED", src.contains("ContextCompat.RECEIVER_NOT_EXPORTED"))
            assertTrue("$path must call $expectedUnloadCall on screen off", src.contains(expectedUnloadCall))
        }
    }
}
