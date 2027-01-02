// SPDX-License-Identifier: MIT

package com.tapwing.keyboard.ai

import com.tapwing.keyboard.data.KeyboardLocales
import java.io.File

/** Capability of a local speech model when routing Speech-to-Text translation (Issue #351). */
enum class LocalSpeechTranslationCapability {
    /** On-device ASR transcription paired with a separate text translator (local Gemma 4 E2B / Gemini Nano). */
    ASR_PLUS_TEXT_TRANSLATION,
    /** Model cannot transcribe speech for translation. */
    NONE
}

/** Result of the local ASR stage in the Speech-Translation pipeline (Issue #351). */
data class LocalSpeechTranslationOutput(
    val text: String,
    val sourceLanguage: String?,
    val targetLanguage: String,
    val alreadyTranslated: Boolean,
    val capability: LocalSpeechTranslationCapability
)

/**
 * Thread-safe on-device speech inference engine orchestrating:
 * - Sherpa-ONNX v2.0.3 offline transducers (Parakeet TDT 0.6B Ultra, FastConformer DE)
 * - LiteRT-LM Gemma 4 E2B (optional Audio-LLM & text writing aid via [LocalAudioLlmEngine])
 */
object LocalInferenceEngine {

    internal fun resolveTranslationCapability(
        spec: LocalModelSpec,
        @Suppress("UNUSED_PARAMETER") targetLanguage: String
    ): LocalSpeechTranslationCapability =
        if (spec.kind.isSpeechModel) {
            LocalSpeechTranslationCapability.ASR_PLUS_TEXT_TRANSLATION
        } else {
            LocalSpeechTranslationCapability.NONE
        }

    internal fun normalizeTranslationLanguage(language: String?): String {
        val cleaned = language?.trim()?.lowercase().orEmpty()
        if (cleaned.isEmpty() || cleaned == "auto") return ""
        return KeyboardLocales.baseLang(cleaned)
    }

    suspend fun transcribeForTranslation(
        wavPath: String,
        spec: LocalModelSpec,
        modelPath: File,
        sourceLanguage: String? = null,
        targetLanguage: String,
        initialPrompt: String? = null,
        hotwords: Set<String> = emptySet()
    ): Result<LocalSpeechTranslationOutput> {
        val capability = resolveTranslationCapability(spec, targetLanguage)
        if (capability == LocalSpeechTranslationCapability.NONE) {
            return Result.failure(IllegalArgumentException("Model ${spec.id} is not a speech model"))
        }
        return transcribeWav(
            wavPath = wavPath,
            spec = spec,
            modelPath = modelPath,
            languageCode = sourceLanguage,
            initialPrompt = initialPrompt,
            translateToEnglish = false,
            hotwords = hotwords
        ).map { text ->
            LocalSpeechTranslationOutput(
                text = text,
                sourceLanguage = normalizeTranslationLanguage(sourceLanguage).ifEmpty { null },
                targetLanguage = normalizeTranslationLanguage(targetLanguage).ifEmpty { targetLanguage.trim().lowercase() },
                alreadyTranslated = false,
                capability = capability
            )
        }
    }

    suspend fun transcribeWav(
        wavPath: String,
        spec: LocalModelSpec,
        modelPath: File,
        languageCode: String? = null,
        @Suppress("UNUSED_PARAMETER") initialPrompt: String? = null,
        @Suppress("UNUSED_PARAMETER") translateToEnglish: Boolean = false,
        hotwords: Set<String> = emptySet()
    ): Result<String> = when {
        spec.kind.isSherpa -> SherpaOnnxEngine.transcribeWav(
            wavPath = wavPath,
            spec = spec,
            modelDir = modelPath,
            languageCode = languageCode,
            hotwords = hotwords
        )
        spec.kind.isAudioLlm -> LocalAudioLlmEngine.transcribeAudio(
            wavPath = wavPath,
            modelFile = modelPath,
            spec = spec,
            languageCode = languageCode
        )
        else -> Result.failure(IllegalArgumentException("Unsupported model kind: ${spec.kind}"))
    }

    suspend fun warmSpeechModel(
        spec: LocalModelSpec,
        modelPath: File,
        languageCode: String? = null,
        hotwords: Set<String> = emptySet()
    ): Result<Unit> = when {
        spec.kind.isAudioLlm -> LocalAudioLlmEngine.warmModel(modelPath, spec)
        spec.kind.isSherpa -> SherpaOnnxEngine.warmModel(spec, modelPath, languageCode, hotwords)
        else -> Result.failure(IllegalArgumentException("Unsupported model kind: ${spec.kind}"))
    }

    fun unloadIfModel(path: String) {
        SherpaOnlineStreamingEngine.unloadIfModel(path)
        SherpaOnnxEngine.unloadIfModel(path)
        LocalAudioLlmEngine.unloadIfModel(path)
    }

    suspend fun unloadIfModelBlocking(path: String) {
        SherpaOnlineStreamingEngine.unloadIfModel(path)
        SherpaOnnxEngine.unloadIfModelBlocking(path)
        LocalAudioLlmEngine.unloadIfModelBlocking(path)
    }

    fun unloadAll() {
        SherpaOnlineStreamingEngine.unloadAll()
        SherpaOnnxEngine.unloadAll()
        LocalAudioLlmEngine.unloadAll()
        GeminiNanoClient.closePersistentClient()
    }

    suspend fun unloadAllBlocking() {
        SherpaOnlineStreamingEngine.unloadAll()
        SherpaOnnxEngine.unloadAllBlocking()
        LocalAudioLlmEngine.unloadAllBlocking()
        GeminiNanoClient.closePersistentClient()
    }
}
