// SPDX-License-Identifier: GPL-3.0-or-later

package com.tapwing.keyboard.ai

import com.tapwing.keyboard.data.AiProviderType
import com.tapwing.keyboard.data.TapwingPrefs
import com.tapwing.keyboard.voice.DictationFieldCategory
import com.tapwing.keyboard.voice.PromptInjectionGuard

data class WritingToolsOutput(
    val rewrittenText: String,
    val badge: String,
    val fallbackNote: String? = null,
    val usedProvider: AiProviderType = AiProviderType.LOCAL_RULES
)

internal fun buildNanoPromptImpl(
    sourceText: String,
    action: WritingAction,
    locale: String,
    prefs: TapwingPrefs,
    personalVocabulary: Set<String>,
    fieldCategory: DictationFieldCategory = DictationFieldCategory.GENERAL
): String {
    val sysPrompt = if (action == WritingAction.VOICE_CLEANUP) {
        CleanupPromptBuilder.resolveSystemPrompt(
            customPrompt = prefs.voiceCleanupPrompt,
            useSystemLanguage = prefs.voiceCleanupUseSystemLanguage,
            activeKeyboardLocale = locale,
            customVocabulary = personalVocabulary,
            autoBulletLists = prefs.voiceAutoBulletLists,
            dialectProfile = prefs.dialectProfile,
            mode = prefs.voiceMode,
            fieldCategory = fieldCategory
        )
    } else {
        CleanupPromptBuilder.buildWritingActionSystemPrompt(
            action = action,
            locale = locale,
            customCleanupPrompt = prefs.voiceCleanupPrompt,
            useSystemLanguageForCleanup = prefs.voiceCleanupUseSystemLanguage,
            customVocabulary = personalVocabulary,
            autoBulletLists = prefs.voiceAutoBulletLists
        )
    }
    val userPayload = PromptInjectionGuard.wrapUserSpeech(sourceText)
    return "$sysPrompt\n\n$userPayload"
}

internal fun looksOverTruncatedImpl(raw: String, cleaned: String): Boolean {
    val rawWords = raw.trim().split(WritingToolsEngine.WHITESPACE_REGEX).count { it.isNotBlank() }
    if (rawWords < 6) return false
    val lower = raw.lowercase()
    val hasShortenCmd = lower.contains("kürzer") || lower.contains("shorter") ||
        lower.contains("zusammenfass") || lower.contains("summarize")
    if (hasShortenCmd) return false
    val cleanWords = cleaned.trim().split(WritingToolsEngine.WHITESPACE_REGEX).count { it.isNotBlank() }
    return cleanWords * 100 < rawWords * 45
}
