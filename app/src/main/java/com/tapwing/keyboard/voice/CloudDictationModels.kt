// SPDX-License-Identifier: GPL-3.0-or-later

package com.tapwing.keyboard.voice

import com.tapwing.keyboard.data.AiProviderType
import com.tapwing.keyboard.data.VoiceDictationMode
import java.io.IOException

internal enum class CloudSpeechProvider {
    GEMINI, GROQ, OPENAI;

    fun toAiProviderType(): AiProviderType = when (this) {
        GEMINI -> AiProviderType.GEMINI_API
        GROQ -> AiProviderType.GROQ_API
        OPENAI -> AiProviderType.OPENAI_COMPATIBLE
    }

    companion object {
        fun from(provider: AiProviderType, customEndpoint: String): CloudSpeechProvider? =
            when (provider) {
                AiProviderType.GEMINI_API -> GEMINI
                AiProviderType.GROQ_API -> GROQ
                // CUSTOM_BYOK: any OpenAI-compatible base (official OpenAI or a
                // user endpoint) may serve STT via /audio/transcriptions.
                AiProviderType.OPENAI_COMPATIBLE -> OPENAI
                else -> null
            }
    }
}

/**
 * Explicit capability profile separating batch Gemini Transcribe models from
 * standard generateContent models and Gemini Live WebSocket models so Tapwing
 * never assumes identical API parameters across them.
 */
internal data class GeminiTranscribeCapabilities(
    val modelId: String,
    val supportsInteractionsTranscriptionConfig: Boolean,
    val supportsSmartMode: Boolean,
    val supportsCustomVocabularyField: Boolean,
    val isLiveSessionModel: Boolean
) {
    companion object {
        fun forModel(modelId: String): GeminiTranscribeCapabilities {
            val normalized = modelId.trim().lowercase()
            val isLive = normalized.contains("-live") || normalized.endsWith("live")
            val isBatchTranscribe = normalized.contains("transcribe") && !isLive
            return GeminiTranscribeCapabilities(
                modelId = modelId.trim().ifEmpty { CloudDictation.GEMINI_MODEL },
                supportsInteractionsTranscriptionConfig = isBatchTranscribe,
                supportsSmartMode = isBatchTranscribe,
                supportsCustomVocabularyField = isBatchTranscribe,
                isLiveSessionModel = isLive
            )
        }

        fun transcriptionModeFor(writingMode: VoiceDictationMode): String = when (writingMode) {
            VoiceDictationMode.VERBATIM -> "verbatim"
            VoiceDictationMode.NATURAL_CLEANUP,
            VoiceDictationMode.CONCISE -> "smart"
        }
    }
}

internal class TransientHttpException(
    val statusCode: Int,
    val retryAfterMs: Long? = null
) : IOException("API HTTP $statusCode")
