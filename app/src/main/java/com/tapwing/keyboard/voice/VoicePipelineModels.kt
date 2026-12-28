// SPDX-License-Identifier: GPL-3.0-or-later

package com.tapwing.keyboard.voice

import com.tapwing.keyboard.ai.LocalModelCatalog
import com.tapwing.keyboard.ai.LocalModelSpec
import com.tapwing.keyboard.ai.MoonshineOnnxEngine
import com.tapwing.keyboard.data.AiProviderType
import com.tapwing.keyboard.data.VoiceDictationMode
import com.tapwing.keyboard.data.VoiceEngineMode
import com.tapwing.keyboard.data.VoiceProcessingMode
import com.tapwing.keyboard.stt.SttPipelineMode
import java.io.File
import java.util.concurrent.ConcurrentHashMap

/**
 * Feature-flag holder for the canonical two-pass dictation pipeline.
 * Two-Pass is now the single canonical runtime pipeline across all dictation modes.
 */
object VoicePipelineFeatureFlags {
    const val DEFAULT_TWO_PASS_PIPELINE_ENABLED: Boolean = true
}

enum class VoiceThermalState {
    NONE,
    LIGHT,
    MODERATE,
    SEVERE,
    CRITICAL;

    val restrictsHeavyLocalModels: Boolean
        get() = this == MODERATE || this == SEVERE || this == CRITICAL

    val skipsSecondHeavyLocalPass: Boolean
        get() = this == SEVERE || this == CRITICAL
}

enum class VoicePreviewEngine {
    SHERPA_STREAMING,
    MOONSHINE_STREAMING,
    INCREMENTAL_LOCAL_STT,
    ANDROID_ON_DEVICE,
    GEMINI_LIVE_STREAM,
    NONE
}

enum class VoiceFinalEngine {
    REUSE_PREVIEW,
    LOCAL_OFFLINE_STT,
    LOCAL_AUDIO_LLM,
    CLOUD_GEMINI_TRANSCRIBE,
    CLOUD_STT_HTTP,
    ANDROID_ON_DEVICE,
    NONE
}

enum class VoiceCleanupEngine {
    NONE_VERBATIM,
    LOCAL_RULES_ONLY,
    LOCAL_LLM,
    GEMINI_NANO,
    CLOUD_LLM
}

data class VoiceCaptureConfig(
    val sampleRateHz: Int = WavAudioRecorder.SAMPLE_RATE,
    val maxDurationSeconds: Int = 300,
    val maxPcmBytes: Long = 300L * WavAudioRecorder.SAMPLE_RATE * 2L,
    val keepFullCaptureForPass2: Boolean = true,
    val skipFinalTrim: Boolean = false,
    val chunkSoftMaxSeconds: Int = 14,
    val chunkHardMaxSeconds: Int = 18,
    /** Silence auto-stop timeout in ms; 0 = Off (Issue #321). */
    val silenceAutoStopMs: Long = 0L
)

data class VoicePrivacyPolicy(
    val cloudAudioAllowed: Boolean,
    val cloudCleanupAllowed: Boolean,
    val localCursorContextAllowed: Boolean,
    val cloudCursorContextAllowed: Boolean,
    val customVocabularyAllowed: Boolean,
    val recoverableDraftAllowed: Boolean,
    val diagnosticReason: String
)

data class VoiceResourceLimits(
    val allowSecondHeavyLocalDecode: Boolean,
    val allowLocalLlmCleanup: Boolean,
    val allowHeavyLocalModels: Boolean,
    val maxFinalDecodeTimeoutMs: Long,
    val maxCleanupTimeoutMs: Long,
    val skipSecondPassReason: String? = null
)

data class VoiceSessionPlan(
    val twoPassEnabled: Boolean,
    val processingMode: VoiceProcessingMode,
    val writingMode: VoiceDictationMode,
    val captureConfig: VoiceCaptureConfig,
    val previewEngine: VoicePreviewEngine,
    val finalEngine: VoiceFinalEngine,
    val cleanupEngine: VoiceCleanupEngine,
    val fallbackChain: List<VoiceFinalEngine>,
    val privacyPolicy: VoicePrivacyPolicy,
    val resourceLimits: VoiceResourceLimits,
    val preferredStreamingModelId: String? = null,
    val preferredFinalLocalModelId: String? = null,
    val preferredAudioLlmModelId: String? = null,
    val preferredMoonshineModelId: String? = null,
    val preferredCloudAudioProvider: AiProviderType? = null,
    val preferredCloudAudioModel: String? = null,
    val preferredCloudCleanupProvider: AiProviderType? = null,
    val preferredCloudCleanupModel: String? = null,
    val diagnosticSummary: String,
    val sttPipelineMode: SttPipelineMode = SttPipelineMode.TURBO_FREE_CASCADE,
    val directAudioEnabled: Boolean = false,
    val allowSystemSpeechFallback: Boolean = false,
    val preferMlKitGenAiSpeech: Boolean = false
)

data class InstalledVoiceModels(
    val streamingModel: LocalModelSpec? = null,
    val offlineSpeechModel: LocalModelSpec? = null,
    val localLlmModel: LocalModelSpec? = null,
    val audioLlmModel: LocalModelSpec? = null,
    val moonshineModel: LocalModelCatalog.MoonshineModelSpec? = null,
    val moonshineModelDir: File? = null
)

data class VoicePolicyInput(
    @Deprecated("Two-Pass is now the single canonical pipeline; this flag is ignored.")
    val twoPassFlagEnabled: Boolean = VoicePipelineFeatureFlags.DEFAULT_TWO_PASS_PIPELINE_ENABLED,
    val processingMode: VoiceProcessingMode,
    val writingMode: VoiceDictationMode,
    val sttPipelineMode: SttPipelineMode = SttPipelineMode.TURBO_FREE_CASCADE,
    val legacyEngineMode: VoiceEngineMode = VoiceEngineMode.AUTO_LOCAL_FIRST,
    val activeLocale: String = "de",
    val multilingualCodeSwitching: Boolean = true,
    val isPrivateEditor: Boolean = false,
    val isIncognitoMode: Boolean = false,
    val isSensitiveContextField: Boolean = false,
    val languageToolsAllowed: Boolean = true,
    val voiceCloudSendContext: Boolean = false,
    val voiceAiPolish: Boolean = true,
    val silenceAutoStopMs: Long = 0L,
    val hasValidatedNetwork: Boolean = false,
    val isPowerSaveMode: Boolean = false,
    val thermalState: VoiceThermalState = VoiceThermalState.NONE,
    val totalRamGb: Int = 6,
    val installedModels: InstalledVoiceModels = InstalledVoiceModels(),
    val androidOnDeviceAvailable: Boolean = false,
    val androidSystemSpeechAvailable: Boolean = false,
    val allowSystemSpeechFallbackConsent: Boolean = false,
    val mlKitGenAiSpeechAvailable: Boolean = false,
    val geminiNanoAvailable: Boolean = false,
    val geminiNanoCooldownActive: Boolean = false,
    val consentedCloudProviders: Set<String> = emptySet(),
    val primaryCloudAudioProvider: AiProviderType = AiProviderType.GEMINI_API,
    val primaryCloudAudioModel: String = CloudDictation.GEMINI_MODEL,
    val hasPrimaryCloudAudioKey: Boolean = false,
    val fallbackCloudAudioProvider: AiProviderType = AiProviderType.LOCAL_RULES,
    val fallbackCloudAudioModel: String = "",
    val hasFallbackCloudAudioKey: Boolean = false,
    val hasGeminiApiKey: Boolean = false,
    val cleanupProvider: AiProviderType = AiProviderType.LOCAL_RULES,
    val cleanupModel: String = "",
    val hasCleanupCloudKey: Boolean = false,
    val sessionEngineFailures: Map<String, Int> = emptyMap(),
    val moonshineRuntimeInfo: MoonshineOnnxEngine.MoonshineRuntimeInfo? = null
)

/**
 * Tracks per-engine failures across recent dictation attempts so the session policy can
 * automatically avoid repeatedly selecting a broken engine within the same IME session.
 */
class VoiceEngineFailureTracker(
    private val failureCooldownMs: Long = 120_000L,
    private val clockMs: () -> Long = { System.currentTimeMillis() }
) {
    private data class FailureRecord(val count: Int, val lastFailureMs: Long)

    private val records = ConcurrentHashMap<String, FailureRecord>()

    fun recordFailure(engineKey: String) {
        val now = clockMs()
        records.compute(engineKey) { _, prev ->
            if (prev == null || now - prev.lastFailureMs > failureCooldownMs) {
                FailureRecord(count = 1, lastFailureMs = now)
            } else {
                FailureRecord(count = prev.count + 1, lastFailureMs = now)
            }
        }
    }

    fun recordSuccess(engineKey: String) {
        records.remove(engineKey)
    }

    fun snapshot(): Map<String, Int> {
        val now = clockMs()
        val active = LinkedHashMap<String, Int>()
        for ((key, rec) in records) {
            if (now - rec.lastFailureMs <= failureCooldownMs) {
                active[key] = rec.count
            } else {
                records.remove(key, rec)
            }
        }
        return active
    }

    fun clear() {
        records.clear()
    }
}
