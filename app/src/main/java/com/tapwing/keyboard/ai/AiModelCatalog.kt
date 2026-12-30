// SPDX-License-Identifier: GPL-3.0-or-later

package com.tapwing.keyboard.ai

import com.tapwing.keyboard.data.AiProviderType

data class AiModelPreset(
    val id: String,
    val label: String,
    val isFreeTier: Boolean,
    val supportsAudio: Boolean,
    val supportsText: Boolean,
    val noteDe: String,
    val noteEn: String
)

/**
 * Curated catalog of verified free-tier & low-latency models per provider,
 * while always allowing users to type any custom model ID.
 */
object AiModelCatalog {

    val allModels: Map<AiProviderType, List<AiModelPreset>> = mapOf(
        AiProviderType.GEMINI_API to listOf(
            AiModelPreset(
                id = "gemini-3.5-transcribe",
                label = "Gemini 3.5 Transcribe",
                isFreeTier = true,
                supportsAudio = true,
                supportsText = false,
                noteDe = "Festes Diktatmodell",
                noteEn = "Fixed dictation model"
            ),
            AiModelPreset(
                id = "gemini-3.8-flash",
                label = "Gemini 3.8 Flash",
                isFreeTier = true,
                supportsAudio = false,
                supportsText = true,
                noteDe = "Festes Schreibmodell",
                noteEn = "Fixed writing model"
            )
        ),
        AiProviderType.GROQ_API to listOf(
            AiModelPreset(
                id = "whisper-large-v3-turbo",
                label = "Whisper Large v3 Turbo",
                isFreeTier = true,
                supportsAudio = true,
                supportsText = false,
                noteDe = "Festes Diktatmodell (~0,2 s)",
                noteEn = "Fixed dictation model (~0.2s)"
            ),
            AiModelPreset(
                id = "openai/gpt-oss-20b",
                label = "GPT-OSS 20B",
                isFreeTier = true,
                supportsAudio = false,
                supportsText = true,
                noteDe = "Festes Schreibmodell",
                noteEn = "Fixed writing model"
            )
        )
    )

    /**
     * Retired, shut-down, or scheduled-deprecation model IDs that must not appear in [allModels]
     * or defaults and are automatically migrated to the provider's current default on startup.
     */
    val KNOWN_DEPRECATED_MODEL_IDS: Set<String> = setOf(
        // OpenAI retired / scheduled deprecations
        "gpt-4.1-nano",
        "gpt-4.1-mini",
        "gpt-4.1",
        "gpt-4o-mini",
        "gpt-4o",
        "whisper-1",
        "gpt-4o-mini-transcribe",
        "gpt-4o-transcribe",
        // Gemini deprecated
        "gemini-2.5-flash",
        "gemini-2.5-flash-lite",
        "gemini-2.5-pro",
        "gemini-3.7-flash",
        // xAI retired
        "grok-3-mini",
        "grok-3",
        "grok-2-latest",
        "grok-2",
        "grok-2-1212",
        "grok-4.1-fast",
        // Groq deprecated
        "llama-3.3-70b-versatile",
        "llama-3.1-8b-instant",
        "distil-whisper-large-v3-en",
        "llama3-70b-8192",
        "llama3-8b-8192",
        "qwen/qwen3-32b",
        "qwen/qwen3.6-27b",
        // OpenRouter rotated :free slugs
        "meta-llama/llama-3.3-70b-instruct:free",
        "google/gemma-3-27b-it:free",
        "qwen/qwen3-32b:free",
        "deepseek/deepseek-r1:free"
    )

    private val DEPRECATED_AUDIO_MODEL_IDS: Set<String> = setOf(
        "whisper-1",
        "gpt-4o-mini-transcribe",
        "gpt-4o-transcribe",
        "distil-whisper-large-v3-en"
    )

    fun textModelsFor(provider: AiProviderType): List<AiModelPreset> =
        allModels[provider].orEmpty().filter { it.supportsText }

    fun audioModelsFor(provider: AiProviderType): List<AiModelPreset> =
        allModels[provider].orEmpty().filter { it.supportsAudio }

    fun defaultTextModelFor(provider: AiProviderType): String = when (provider) {
        AiProviderType.GEMINI_API -> "gemini-3.8-flash"
        AiProviderType.GROQ_API -> "openai/gpt-oss-20b"
        AiProviderType.LOCAL_LLM -> LocalModelCatalog.recommendedAudioLlm().id
        AiProviderType.GEMINI_NANO, AiProviderType.LOCAL_RULES -> ""
    }

    fun defaultAudioModelFor(provider: AiProviderType): String = when (provider) {
        AiProviderType.GEMINI_API -> "gemini-3.5-transcribe"
        AiProviderType.GROQ_API -> "whisper-large-v3-turbo"
        else -> ""
    }

    fun isDeprecatedModelId(modelId: String): Boolean =
        modelId.trim().lowercase(java.util.Locale.ROOT) in KNOWN_DEPRECATED_MODEL_IDS

    /**
     * Migrates known retired/deprecated model IDs to the current default model for [provider]
     * (or the provider inferred from the deprecated ID when [provider] is local/unassigned),
     * while leaving blank or unknown IDs untouched.
     */
    fun migrateDeprecatedModelId(
        provider: AiProviderType,
        modelId: String,
        isAudio: Boolean
    ): String {
        val trimmed = modelId.trim()
        if (trimmed.isEmpty()) return modelId
        val lower = trimmed.lowercase(java.util.Locale.ROOT)
        if (lower !in KNOWN_DEPRECATED_MODEL_IDS) return modelId

        val targetProvider = when (provider) {
            AiProviderType.GEMINI_API,
            AiProviderType.GROQ_API -> provider
            AiProviderType.LOCAL_RULES,
            AiProviderType.LOCAL_LLM,
            AiProviderType.GEMINI_NANO -> inferProviderForDeprecatedId(lower) ?: return ""
        }
        return if (isAudio || lower in DEPRECATED_AUDIO_MODEL_IDS) {
            defaultAudioModelFor(targetProvider)
        } else {
            defaultTextModelFor(targetProvider)
        }
    }

    private fun inferProviderForDeprecatedId(lowerModelId: String): AiProviderType? = when {
        lowerModelId.startsWith("gemini-") -> AiProviderType.GEMINI_API
        lowerModelId.startsWith("distil-whisper") ||
            lowerModelId.startsWith("llama3-") ||
            lowerModelId.startsWith("llama-3") ||
            lowerModelId.startsWith("qwen/") -> AiProviderType.GROQ_API
        else -> null
    }

    fun displayName(provider: AiProviderType, de: Boolean): String = when (provider) {
        AiProviderType.LOCAL_RULES -> if (de) "On-Device Regeln (Offline)" else "On-Device Rules (Offline)"
        AiProviderType.LOCAL_LLM -> if (de) "Lokales KI-Modell (Offline)" else "Local AI Model (Offline)"
        AiProviderType.GEMINI_NANO -> "Gemini Nano (AICore)"
        AiProviderType.GEMINI_API -> "Google Gemini"
        AiProviderType.GROQ_API -> "Groq (LPU)"
    }

    fun modelsUrl(provider: AiProviderType): String? = when (provider) {
        AiProviderType.GEMINI_API -> "https://ai.google.dev/gemini-api/docs/models"
        AiProviderType.GROQ_API -> "https://console.groq.com/docs/models"
        AiProviderType.GEMINI_NANO -> "https://developer.android.com/ai/gemini-nano"
        AiProviderType.LOCAL_LLM, AiProviderType.LOCAL_RULES -> null
    }

    fun signupUrl(provider: AiProviderType): String = when (provider) {
        AiProviderType.GEMINI_API -> "https://aistudio.google.com/apikey"
        AiProviderType.GROQ_API -> "https://console.groq.com/keys"
        else -> ""
    }

    fun freeTierSummary(provider: AiProviderType, de: Boolean): String = when (provider) {
        AiProviderType.GEMINI_API -> if (de) {
            "Festes Modell: gemini-3.8-flash (Schreibhilfe) · gemini-3.5-transcribe (Diktat)."
        } else {
            "Fixed model: gemini-3.8-flash (writing aid) · gemini-3.5-transcribe (dictation)."
        }
        AiProviderType.GROQ_API -> if (de) {
            "Festes Modell: openai/gpt-oss-20b (Schreibhilfe) · whisper-large-v3-turbo (Diktat)."
        } else {
            "Fixed model: openai/gpt-oss-20b (writing aid) · whisper-large-v3-turbo (dictation)."
        }
        else -> ""
    }
}
