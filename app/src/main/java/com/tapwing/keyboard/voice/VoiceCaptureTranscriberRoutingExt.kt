// SPDX-License-Identifier: MIT

package com.tapwing.keyboard.voice

import com.tapwing.keyboard.ai.IsolatedAiClient
import com.tapwing.keyboard.ai.IsolatedAiOutcome
import com.tapwing.keyboard.ai.LocalInferenceEngine
import com.tapwing.keyboard.ai.LocalModelSpec
import com.tapwing.keyboard.ai.SherpaOnlineStreamingEngine
import java.io.File

internal suspend fun VoiceCaptureTranscriber.startOnlineStreamRouted(
    sessionId: Long,
    spec: LocalModelSpec,
    modelDir: File,
    preferredClient: IsolatedAiClient? = null
): Result<Unit> {
    val client = preferredClient ?: currentIsolatedAiClient()
    if (client != null) {
        return when (val outcome = client.startOnlineStream(sessionId, spec.id, modelDir.absolutePath)) {
            is IsolatedAiOutcome.Success -> Result.success(Unit)
            is IsolatedAiOutcome.Fallback -> Result.failure(
                IllegalStateException(formatIsolatedFallbackInternal("Local streaming start", outcome))
            )
        }
    }
    return SherpaOnlineStreamingEngine.startSession(sessionId, spec, modelDir)
}

internal suspend fun VoiceCaptureTranscriber.feedOnlineStreamRouted(
    sessionId: Long,
    pcm16Bytes: ByteArray,
    lengthBytes: Int,
    preferredClient: IsolatedAiClient? = null
): Result<String> {
    val client = preferredClient ?: currentIsolatedAiClient()
    if (client != null) {
        return when (val outcome = client.feedOnlineAudio(sessionId, pcm16Bytes, lengthBytes)) {
            is IsolatedAiOutcome.Success -> Result.success(outcome.value)
            is IsolatedAiOutcome.Fallback -> Result.failure(
                IllegalStateException(formatIsolatedFallbackInternal("Local streaming feed", outcome))
            )
        }
    }
    return SherpaOnlineStreamingEngine.feedPcm16(sessionId, pcm16Bytes, lengthBytes)
}

internal suspend fun VoiceCaptureTranscriber.finishOnlineStreamRouted(
    sessionId: Long,
    preferredClient: IsolatedAiClient? = null
): Result<String> {
    val client = preferredClient ?: currentIsolatedAiClient()
    if (client != null) {
        return when (val outcome = client.finishOnlineStream(sessionId)) {
            is IsolatedAiOutcome.Success -> Result.success(outcome.value)
            is IsolatedAiOutcome.Fallback -> Result.failure(
                IllegalStateException(formatIsolatedFallbackInternal("Local streaming finish", outcome))
            )
        }
    }
    return SherpaOnlineStreamingEngine.finishSession(sessionId)
}

internal fun VoiceCaptureTranscriber.cancelOnlineStreamRouted(
    sessionId: Long,
    preferredClient: IsolatedAiClient? = null
) {
    val client = preferredClient ?: currentIsolatedAiClient()
    if (client != null) {
        client.cancelOnlineStream(sessionId)
        return
    }
    SherpaOnlineStreamingEngine.cancelSession(sessionId)
}

/**
 * Warms a local speech or Audio-LLM model in `:ai` when an [IsolatedAiClient] is bound.
 * Never falls back to loading native weights inside the main IME process when isolated IPC
 * is active, preventing duplicate ~645 MB native heap allocations (main + `:ai`).
 */
internal suspend fun VoiceCaptureTranscriber.warmSpeechModelRouted(
    spec: LocalModelSpec,
    modelPath: File,
    languageCode: String?,
    hotwords: Set<String> = emptySet(),
    preferredClient: IsolatedAiClient? = null
): Result<Unit> {
    val client = preferredClient ?: currentIsolatedAiClient()
    if (client != null) {
        return when (
            val outcome = client.warmModel(
                modelId = spec.id,
                modelPath = modelPath.absolutePath,
                languageCode = languageCode,
                hotwords = hotwords
            )
        ) {
            is IsolatedAiOutcome.Success -> Result.success(Unit)
            is IsolatedAiOutcome.Fallback -> Result.failure(
                IllegalStateException(formatIsolatedFallbackInternal("Local speech model warm", outcome))
            )
        }
    }
    return LocalInferenceEngine.warmSpeechModel(
        spec = spec,
        modelPath = modelPath,
        languageCode = languageCode,
        hotwords = hotwords
    )
}

/**
 * Transcribes a local WAV file via `:ai` when an [IsolatedAiClient] is bound.
 * Never falls back in-process when isolated IPC is active.
 */
internal suspend fun VoiceCaptureTranscriber.transcribeWavRouted(
    wavFile: File,
    spec: LocalModelSpec,
    modelPath: File,
    languageCode: String?,
    initialPrompt: String? = null,
    translateToEnglish: Boolean = false,
    hotwords: Set<String> = emptySet(),
    preferredClient: IsolatedAiClient? = null
): Result<String> {
    val client = preferredClient ?: currentIsolatedAiClient()
    if (client != null) {
        return when (
            val outcome = client.transcribeWav(
                wavPath = wavFile.absolutePath,
                modelId = spec.id,
                modelPath = modelPath.absolutePath,
                languageCode = languageCode,
                initialPrompt = initialPrompt,
                translateToEnglish = translateToEnglish,
                hotwords = hotwords
            )
        ) {
            is IsolatedAiOutcome.Success -> Result.success(outcome.value)
            is IsolatedAiOutcome.Fallback -> Result.failure(
                IllegalStateException(formatIsolatedFallbackInternal("Local speech model", outcome))
            )
        }
    }
    return LocalInferenceEngine.transcribeWav(
        wavPath = wavFile.absolutePath,
        spec = spec,
        modelPath = modelPath,
        languageCode = languageCode,
        initialPrompt = initialPrompt,
        translateToEnglish = translateToEnglish,
        hotwords = hotwords
    )
}
