// SPDX-License-Identifier: GPL-3.0-or-later

package com.tapwing.keyboard.data

import android.annotation.SuppressLint
import android.content.Context
import android.os.Build
import android.os.LocaleList
import android.os.UserManager
import androidx.compose.runtime.Immutable
import androidx.core.content.ContextCompat
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.MutablePreferences
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.emptyPreferences
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.longPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import com.tapwing.keyboard.ai.AiModelCatalog
import com.tapwing.keyboard.ai.CloudProviderPolicy
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.onEach
import java.io.IOException

enum class KeyboardHeightMode(val rowHeightDp: Int, val defaultScalePercent: Int) {
    COMPACT(44, 88),
    NORMAL(48, 100),
    TALL(56, 116)
}

enum class ThemeMode {
    SLATE,
    EXPRESSIVE_LAVENDER,
    DYNAMIC,
    COBALT,
    AMOLED_DARK
}

enum class DarkModePreference {
    SYSTEM,
    LIGHT,
    DARK
}

enum class OneHandedMode {
    OFF,
    LEFT,
    RIGHT
}

enum class SplitKeyboardMode {
    OFF,
    AUTO,
    ALWAYS
}

enum class VoiceDictationMode {
    VERBATIM,
    NATURAL_CLEANUP,
    CONCISE
}

/** Silence auto-stop for hands-free dictation (Issue #321). OFF never stops. */
enum class SilenceAutoStop(val timeoutMs: Long) {
    OFF(0L),
    SECONDS_3(3_000L),
    SECONDS_6(6_000L),
    SECONDS_10(10_000L)
}

/**
 * Simplified consumer-facing processing mode for voice dictation.
 * Legacy technical keys ([VoiceEngineMode], [VoiceEngineTierPreference], [AiProviderType])
 * remain intact for backward compatibility and instant rollback.
 */
enum class AutoCorrectStrength {
    OFF,
    CONSERVATIVE,
    NORMAL;

    companion object {
        fun fromLegacy(raw: String?, legacyEnabled: Boolean): AutoCorrectStrength =
            when (raw?.uppercase()) {
                "OFF" -> OFF
                "CONSERVATIVE" -> CONSERVATIVE
                "NORMAL" -> NORMAL
                else -> if (legacyEnabled) NORMAL else OFF
            }
    }
}

enum class VoiceProcessingMode {
    AUTOMATIC,
    OFFLINE_ONLY,
    BEST_QUALITY
}

enum class VoiceEngineTierPreference {
    AUTO,
    LOCAL_BASIC,
    LOCAL_PLUS,
    LOCAL_AUDIO_LLM,
    GEMINI_NANO,
    CLOUD
}

enum class DialectProfile(val promptLabel: String) {
    STANDARD("Standard"),
    BAVARIAN("Bavarian (Bairisch)"),
    AUSTRIAN("Austrian German"),
    SWISS_GERMAN("Swiss German (Schweizerdeutsch)"),
    SWABIAN("Swabian (Schwäbisch)"),
    FRANCONIAN("Franconian (Fränkisch)")
}

enum class VoiceEngineMode {
    AUTO_LOCAL_FIRST,
    LOCAL_WHISPER,
    ON_DEVICE_SPEECH,
    CLOUD,
    GEMINI_LIVE,
    SYSTEM_SPEECH;

    val usesCloudAudio: Boolean get() = this == CLOUD || this == GEMINI_LIVE
}

enum class AiProviderType {
    LOCAL_RULES,
    LOCAL_LLM,
    GEMINI_NANO,
    GROQ_API,
    GEMINI_API,
    OPENROUTER_API,
    XAI_API,
    OPENAI_COMPATIBLE
}

enum class ClipboardRetention(val durationMs: Long) {
    HOUR_1(60L * 60L * 1000L),
    HOURS_24(24L * 60L * 60L * 1000L),
    DAYS_7(7L * 24L * 60L * 60L * 1000L),
    DAYS_30(30L * 24L * 60L * 60L * 1000L),
    NEVER(-1L)
}

fun defaultThemeMode(sdkInt: Int = Build.VERSION.SDK_INT): ThemeMode =
    if (sdkInt >= Build.VERSION_CODES.S) ThemeMode.DYNAMIC else ThemeMode.SLATE

fun defaultEnabledLocalesFromList(systemLanguages: List<String>): List<String> {
    val mapped = systemLanguages.mapNotNull { raw ->
        val lang = raw.lowercase(java.util.Locale.ROOT).trim().replace('-', '_')
        if (lang.isEmpty()) return@mapNotNull null
        val exact = KeyboardLocales.allTypingLocales.firstOrNull { it.code.lowercase(java.util.Locale.ROOT) == lang }
        if (exact != null) return@mapNotNull exact.code
        val base = lang.substringBefore('_')
        KeyboardLocales.allTypingLocales.firstOrNull { it.baseLanguage == base || it.code == base }?.code
    }.distinct()
    return mapped.ifEmpty { listOf("en") }
}

private fun systemLanguageTagsOrFallback(): List<String> = runCatching {
    val list = LocaleList.getDefault()
    (0 until list.size()).mapNotNull { idx -> list.get(idx)?.language?.takeIf { it.isNotBlank() } }
}.getOrDefault(emptyList()).ifEmpty {
    listOf(java.util.Locale.getDefault().language)
}

fun defaultActiveLocale(systemLanguage: String = systemLanguageTagsOrFallback().first()): String {
    val lang = systemLanguage.lowercase(java.util.Locale.ROOT).trim()
    val supported = KeyboardLocales.allTypingLocales.firstOrNull { it.baseLanguage == lang || it.code == lang }
    return supported?.code ?: "en"
}

fun defaultEnabledLocales(primaryLocale: String = defaultActiveLocale()): List<String> {
    val fromSystem = defaultEnabledLocalesFromList(systemLanguageTagsOrFallback())
    return if (fromSystem.size > 1 && primaryLocale in fromSystem) {
        (listOf(primaryLocale) + fromSystem).distinct()
    } else if (fromSystem.size > 1) {
        fromSystem
    } else {
        listOf(primaryLocale)
    }
}

@Immutable
data class TapwingPrefs(
    val activeLocale: String = defaultActiveLocale(),
    val enabledLocales: List<String> = defaultEnabledLocales(activeLocale),
    val appUiLocale: String = "system",
    val multilingualPredictions: Boolean = true,
    val showNumberRow: Boolean = true,
    val showGermanUmlautKeys: Boolean = false,
    val showSpacebarLanguageLabel: Boolean = enabledLocales.size > 1,
    val enterKeyAlwaysNewline: Boolean = false,
    val roundedExpressiveKeys: Boolean = true,
    val classicRectKeys: Boolean = false,
    val showKeyBorders: Boolean = false,
    val showKeyPopupPreview: Boolean = true,
    val keyboardHeight: KeyboardHeightMode = KeyboardHeightMode.NORMAL,
    val keyboardScalePercent: Int = 100,
    val keyboardBottomLiftDp: Int = 0,
    val showBottomNavBar: Boolean = true,
    val longPressDelayMs: Int = 280,
    val oneHandedMode: OneHandedMode = OneHandedMode.OFF,
    val splitKeyboardMode: SplitKeyboardMode = SplitKeyboardMode.AUTO,
    val floatingKeyboardEnabled: Boolean = false,
    val floatingKeyboardWidthPercent: Int = 80,
    val floatingKeyboardOffsetXDp: Int = 0,
    val floatingKeyboardOffsetYDp: Int = 0,
    val hapticFeedback: Boolean = true,
    val hapticIntensityPercent: Int = 100,
    val hapticUseRichComposition: Boolean = false,
    val soundOnKeypress: Boolean = false,

    val themeMode: ThemeMode = defaultThemeMode(),
    val darkMode: DarkModePreference = DarkModePreference.SYSTEM,
    val appleModeEnabled: Boolean = false,
    val customBackgroundImagePath: String = "",
    val customBackgroundDimPercent: Int = 55,
    val initialOnboardingCompleted: Boolean = false,

    val autoCorrect: Boolean = true,
    val autoCorrectStrength: AutoCorrectStrength = AutoCorrectStrength.NORMAL,
    val autoCapitalize: Boolean = true,
    val blockOffensiveWords: Boolean = true,
    val spellGrammarChips: Boolean = true,
    val proactiveUndo: Boolean = true,
    val smartBackspaceUndo: Boolean = true,
    val glideTypingEnabled: Boolean = true,
    val multiWordSwipeEnabled: Boolean = false,
    val swipeTraceRecordingEnabled: Boolean = false,
    val doubleSpacePeriod: Boolean = true,
    val learningEnabled: Boolean = true,
    val perAppLearningEnabled: Boolean = true,
    val perAppLanguageMemoryEnabled: Boolean = true,
    val perAppLocaleMap: Map<String, String> = emptyMap(),
    val inlineAutofillEnabled: Boolean = true,
    val smartFillEnabled: Boolean = true,
    val smartProfileAutoLearn: Boolean = false,
    val profileAutoLearnNoticeSeen: Boolean = false,
    val personalProfile: PersonalProfile = PersonalProfile(),
    val incognitoMode: Boolean = false,
    val snippetUserName: String = "",
    val snippetUserEmail: String = "",
    val inlineMathEnabled: Boolean = true,
    val naturalShortcutsEnabled: Boolean = true,
    val swipeBackspaceDeleteWord: Boolean = true,
    val quickBarActions: List<QuickBarAction> = QuickBarAction.DEFAULT_ACTIONS,

    val voiceMode: VoiceDictationMode = VoiceDictationMode.NATURAL_CLEANUP,
    val voiceProcessingMode: VoiceProcessingMode = VoiceProcessingMode.AUTOMATIC,
    val voiceTwoPassPipelineEnabled: Boolean = com.tapwing.keyboard.voice.VoicePipelineFeatureFlags.DEFAULT_TWO_PASS_PIPELINE_ENABLED,
    val voiceEngine: VoiceEngineMode = VoiceEngineMode.AUTO_LOCAL_FIRST,
    val voiceEngineTier: VoiceEngineTierPreference = VoiceEngineTierPreference.AUTO,
    val selectedWhisperModelId: String = "sherpa-fastconformer-de-pc-int8",
    val selectedAudioLlmModelId: String = "gemma-4-e2b-it-litertlm",
    val voiceCleanupPrompt: String = "",
    val voiceCleanupUseSystemLanguage: Boolean = true,
    val voiceRemoveFillers: Boolean = true,
    val voiceAutoPunctuate: Boolean = true,
    val voiceAutoBulletLists: Boolean = true,
    val voiceMultilingualCodeSwitching: Boolean = true,
    val voiceStrictLanguageLock: Boolean = false,
    val voiceCloudSendContext: Boolean = false,
    val voiceCloudSendVocabulary: Boolean = false,
    val voiceAllowSystemSpeechFallback: Boolean = false,
    val backupSettingsOnly: Boolean = false,
    val voiceMinimizeButton: Boolean = true,
    val voiceRotationGraceMs: Long = 1500L,
    val voiceAiPolish: Boolean = true,
    val voiceSilenceAutoStop: SilenceAutoStop = SilenceAutoStop.OFF,
    val voiceOnboardingSeen: Boolean = false,
    val sttPipelineMode: com.tapwing.keyboard.stt.SttPipelineMode =
        com.tapwing.keyboard.stt.SttPipelineMode.TURBO_FREE_CASCADE,
    val dialectProfile: DialectProfile = DialectProfile.STANDARD,
    val bavarianTypingEnabled: Boolean = false,

    val aiWritingToolsEnabled: Boolean = true,
    val selectedLlmModelId: String = "llm-lfm2.5-1.2b-q4km",
    val aiProvider: AiProviderType = AiProviderType.LOCAL_RULES,
    val aiModel: String = "gemini-3.8-flash",
    val aiCustomEndpoint: String = "",
    val aiFallbackProvider: AiProviderType = AiProviderType.LOCAL_RULES,
    val aiFallbackModel: String = "",
    val dictationProvider: AiProviderType = AiProviderType.GROQ_API,
    val dictationModel: String = "whisper-large-v3-turbo",
    val dictationFallbackProvider: AiProviderType = AiProviderType.LOCAL_RULES,
    val dictationFallbackModel: String = "",
    val cleanupProvider: AiProviderType = AiProviderType.LOCAL_RULES,
    val cleanupModel: String = "",
    val cleanupFallbackProvider: AiProviderType = AiProviderType.LOCAL_RULES,
    val cleanupFallbackModel: String = "",
    val consentedCloudProviders: Set<String> = emptySet(),
    val aiOnboardingSeen: Boolean = false,

    val clipboardEnabled: Boolean = true,
    val clipboardRetention: ClipboardRetention = ClipboardRetention.DAYS_7,
    val clipboardMaxItems: Int = 100,
    val screenshotSuggestionChip: Boolean = true,
    val clipboardSensitiveMaskedChip: Boolean = true,
    val clipboardAutoClearSystemSensitive: Boolean = false,

    val emojiScale: Int = 26,
    val candidateEmojiSuggestions: Boolean = true,

    val highContrastKeys: Boolean = false,
    val largeKeyLabels: Boolean = false
)

internal val Context.tapwingDataStore: DataStore<Preferences> by preferencesDataStore(
    name = "tapwing_preferences"
)
