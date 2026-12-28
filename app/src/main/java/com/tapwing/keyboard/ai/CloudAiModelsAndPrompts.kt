// SPDX-License-Identifier: GPL-3.0-or-later

package com.tapwing.keyboard.ai

import com.tapwing.keyboard.data.AiProviderType
import com.tapwing.keyboard.data.KeyboardLocales
import com.tapwing.keyboard.data.DialectProfile
import com.tapwing.keyboard.data.VoiceDictationMode
import com.tapwing.keyboard.stt.AppStyleProfiles
import com.tapwing.keyboard.voice.DictationFieldCategory
import com.tapwing.keyboard.voice.PromptInjectionGuard
import org.json.JSONArray
import org.json.JSONObject
import java.net.URL

sealed interface CloudAiResult {
    data class Success(val text: String, val providerLabel: String) : CloudAiResult
    data class Failure(val message: String) : CloudAiResult
}

internal data class CloudPromptParts(
    val systemPrompt: String,
    val userPrompt: String
)

internal fun buildPromptPartsImpl(
    text: String,
    action: WritingAction,
    locale: String,
    customCleanupPrompt: String = "",
    useSystemLanguageForCleanup: Boolean = true,
    customVocabulary: Set<String> = emptySet(),
    autoBulletLists: Boolean = true,
    dialectProfile: DialectProfile = DialectProfile.STANDARD,
    voiceMode: VoiceDictationMode = VoiceDictationMode.NATURAL_CLEANUP,
    fieldCategory: DictationFieldCategory = DictationFieldCategory.GENERAL
): CloudPromptParts {
    val sanitizedUserText = CleanupPromptBuilder.sanitizeUserInput(text)
    if (action == WritingAction.VOICE_CLEANUP) {
        val sys = CleanupPromptBuilder.resolveSystemPrompt(
            customPrompt = customCleanupPrompt,
            useSystemLanguage = useSystemLanguageForCleanup,
            activeKeyboardLocale = locale,
            customVocabulary = customVocabulary,
            autoBulletLists = autoBulletLists,
            dialectProfile = dialectProfile,
            mode = voiceMode,
            fieldCategory = fieldCategory,
            styleProfile = AppStyleProfiles.fromCategory(fieldCategory.name)
        )
        return CloudPromptParts(sys, PromptInjectionGuard.wrapUserSpeech(sanitizedUserText))
    }
    val sys = CleanupPromptBuilder.buildWritingActionSystemPrompt(
        action = action,
        locale = locale,
        customVocabulary = customVocabulary
    )
    return CloudPromptParts(sys, "Text:\n$sanitizedUserText")
}

internal fun buildPromptImpl(
    text: String,
    action: WritingAction,
    locale: String,
    customCleanupPrompt: String = "",
    useSystemLanguageForCleanup: Boolean = true,
    customVocabulary: Set<String> = emptySet(),
    autoBulletLists: Boolean = true,
    dialectProfile: DialectProfile = DialectProfile.STANDARD,
    voiceMode: VoiceDictationMode = VoiceDictationMode.NATURAL_CLEANUP,
    fieldCategory: DictationFieldCategory = DictationFieldCategory.GENERAL
): String {
    val parts = buildPromptPartsImpl(
        text = text,
        action = action,
        locale = locale,
        customCleanupPrompt = customCleanupPrompt,
        useSystemLanguageForCleanup = useSystemLanguageForCleanup,
        customVocabulary = customVocabulary,
        autoBulletLists = autoBulletLists,
        dialectProfile = dialectProfile,
        voiceMode = voiceMode,
        fieldCategory = fieldCategory
    )
    return "${parts.systemPrompt}\n\n${parts.userPrompt}"
}

internal fun isValidGeminiModelImpl(model: String): Boolean = CloudAiClient.MODEL_NAME_REGEX.matches(model)

internal fun computeFastMaxTokensImpl(userText: String): Int {
    val words = userText.trim().split(CloudAiClient.WHITESPACE_REGEX).count { it.isNotBlank() }
    return maxOf(512, words * 2).coerceAtMost(4096)
}

internal fun buildGeminiPayloadImpl(cleanModel: String, parts: CloudPromptParts, fastMode: Boolean): JSONObject {
    val genConfig = JSONObject().put("temperature", if (fastMode) 0.1 else 0.25)
    if (fastMode && cleanModel.startsWith("gemini-")) {
        val thinking = if (cleanModel.contains("2.5")) {
            JSONObject().put("thinkingBudget", 0)
        } else {
            JSONObject().put("thinkingLevel", "MINIMAL")
        }
        genConfig.put("thinkingConfig", thinking)
    }
    if (fastMode) {
        genConfig.put("maxOutputTokens", computeFastMaxTokensImpl(parts.userPrompt))
    }
    return JSONObject().apply {
        put(
            "systemInstruction",
            JSONObject().put(
                "parts",
                JSONArray().put(JSONObject().put("text", parts.systemPrompt))
            )
        )
        put(
            "contents",
            JSONArray().put(
                JSONObject()
                    .put("role", "user")
                    .put("parts", JSONArray().put(JSONObject().put("text", parts.userPrompt)))
            )
        )
        put("generationConfig", genConfig)
    }
}

internal fun buildOpenAiPayloadImpl(
    model: String,
    parts: CloudPromptParts,
    fastMode: Boolean,
    endpointIsGroq: Boolean = false
): JSONObject {
    return JSONObject().apply {
        put("model", model)
        put("temperature", if (fastMode) 0.1 else 0.25)
        // GPT-OSS on Groq is a reasoning model: keep effort minimal so
        // cleanup stays fast and <think> blocks never leak into output.
        if (endpointIsGroq && model.contains("gpt-oss", ignoreCase = true)) {
            put("reasoning_effort", "low")
        }
        if (fastMode) put("max_tokens", computeFastMaxTokensImpl(parts.userPrompt))
        put(
            "messages",
            JSONArray()
                .put(
                    JSONObject()
                        .put("role", "system")
                        .put("content", parts.systemPrompt)
                )
                .put(
                    JSONObject()
                        .put("role", "user")
                        .put("content", parts.userPrompt)
                )
        )
    }
}

internal fun isValidHttpUrlImpl(raw: String): Boolean {
    val trimmed = raw.trim()
    return runCatching {
        val u = URL(trimmed)
        val host = u.host.lowercase()
        if (host.isBlank()) return@runCatching false
        when (u.protocol.lowercase()) {
            "https" -> true
            "http" -> isLoopbackHostImpl(host)
            else -> false
        }
    }.getOrDefault(false)
}

internal fun isLoopbackHostImpl(rawHost: String): Boolean {
    val host = rawHost.trim().lowercase().removePrefix("[").removeSuffix("]")
    return host == "localhost" || host == "127.0.0.1" || host == "::1"
}

/**
 * Warms the TLS connection to the primary cloud host when recording starts,
 * so the upload after "Done" does not pay the handshake latency. Only ever
 * called for a consented, key-backed cloud session — never on keyboard open
 * (battery policy). The request carries no payload and no credentials.
 */
object ConnectionPreWarmer {

    fun warmUrlForProvider(provider: AiProviderType, customEndpoint: String): String? =
        when (provider) {
            AiProviderType.GROQ_API -> "https://api.groq.com/"
            AiProviderType.GEMINI_API -> "https://generativelanguage.googleapis.com/"
            AiProviderType.XAI_API -> "https://api.x.ai/"
            AiProviderType.OPENROUTER_API -> "https://openrouter.ai/"
            AiProviderType.OPENAI_COMPATIBLE -> {
                val endpoint = customEndpoint.trim()
                if (endpoint.isEmpty()) {
                    "https://api.openai.com/"
                } else {
                    runCatching {
                        val url = java.net.URL(endpoint)
                        if (url.protocol.equals("https", ignoreCase = true) && url.host.isNotBlank()) {
                            "https://${url.host}/"
                        } else {
                            null
                        }
                    }.getOrNull()
                }
            }
            else -> null
        }

    fun warm(url: String): Boolean {
        if (!DistributionCapabilities.CLOUD_ENABLED) return false
        val trimmed = url.trim()
        if (!trimmed.startsWith("https://", ignoreCase = true)) return false
        runCatching {
            val request = okhttp3.Request.Builder().url(trimmed).get().build()
            SttHttpClient.shared.newCall(request).enqueue(object : okhttp3.Callback {
                override fun onFailure(call: okhttp3.Call, e: java.io.IOException) = Unit
                override fun onResponse(call: okhttp3.Call, response: okhttp3.Response) {
                    response.close()
                }
            })
        }
        return true
    }

    fun warmForProvider(provider: AiProviderType, customEndpoint: String = ""): Boolean =
        warmUrlForProvider(provider, customEndpoint)?.let { warm(it) } ?: false
}

internal suspend fun CloudAiClient.callGroq(apiKey: String, model: String, parts: CloudPromptParts, fastMode: Boolean): CloudAiResult {
    val cleanModel = model.trim().ifEmpty { CloudAiClient.DEFAULT_GROQ_MODEL }
    val (primaryStatus, primaryResult) = this.callOpenAiCompatibleWithStatus(
        apiKey = apiKey,
        model = cleanModel,
        endpoint = CloudAiClient.GROQ_ENDPOINT,
        parts = parts,
        fastMode = fastMode,
        label = "Groq ($cleanModel)",
        rateLimitKey = "GROQ_API"
    )
    if (primaryResult is CloudAiResult.Success) return primaryResult
    if (shouldFallbackGroqModel(cleanModel, primaryStatus)) {
        val (_, fallbackResult) = this.callOpenAiCompatibleWithStatus(
            apiKey = apiKey,
            model = CloudAiClient.GROQ_FALLBACK_TEXT_MODEL,
            endpoint = CloudAiClient.GROQ_ENDPOINT,
            parts = parts,
            fastMode = fastMode,
            label = "Groq ($CloudAiClient.GROQ_FALLBACK_TEXT_MODEL)",
            rateLimitKey = "GROQ_API"
        )
        if (fallbackResult is CloudAiResult.Success) return fallbackResult
    }
    return primaryResult
}

internal suspend fun CloudAiClient.callOpenRouter(apiKey: String, model: String, parts: CloudPromptParts, fastMode: Boolean): CloudAiResult {
    val cleanModel = model.trim().ifEmpty { AiModelCatalog.defaultTextModelFor(AiProviderType.OPENROUTER_API) }
    return this.callOpenAiCompatible(
        apiKey = apiKey,
        model = cleanModel,
        endpoint = CloudAiClient.OPENROUTER_ENDPOINT,
        parts = parts,
        fastMode = fastMode,
        label = "OpenRouter ($cleanModel)",
        extraHeaders = mapOf(
            "HTTP-Referer" to CloudAiClient.OPENROUTER_REFERER,
            "X-Title" to "Tapwing Keyboard"
        ),
        rateLimitKey = "OPENROUTER_API"
    )
}

internal suspend fun CloudAiClient.callXai(apiKey: String, model: String, parts: CloudPromptParts, fastMode: Boolean): CloudAiResult {
    val cleanModel = model.trim().ifEmpty { AiModelCatalog.defaultTextModelFor(AiProviderType.XAI_API) }
    return this.callOpenAiCompatible(
        apiKey = apiKey,
        model = cleanModel,
        endpoint = CloudAiClient.XAI_ENDPOINT,
        parts = parts,
        fastMode = fastMode,
        label = "Grok ($cleanModel)",
        rateLimitKey = "XAI_API"
    )
}

internal suspend fun CloudAiClient.callOpenAi(
    apiKey: String,
    model: String,
    customEndpoint: String,
    parts: CloudPromptParts,
    fastMode: Boolean
): CloudAiResult {
    val cleanModel = model.trim().ifEmpty { AiModelCatalog.defaultTextModelFor(AiProviderType.OPENAI_COMPATIBLE) }
    val base = customEndpoint.trim().ifEmpty { CloudAiClient.OPENAI_ENDPOINT }
    if (!isValidHttpUrl(base)) {
        return CloudAiResult.Failure("Invalid custom endpoint URL (HTTPS required; HTTP only for localhost)")
    }
    return this.callOpenAiCompatible(
        apiKey = apiKey,
        model = cleanModel,
        endpoint = base,
        parts = parts,
        fastMode = fastMode,
        label = "API ($cleanModel)",
        rateLimitKey = "OPENAI_COMPATIBLE"
    )
}
