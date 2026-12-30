// SPDX-License-Identifier: GPL-3.0-or-later

package com.tapwing.keyboard.data

import android.annotation.SuppressLint
import android.content.Context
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
import com.tapwing.keyboard.ai.LocalModelCatalog
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.onEach
import java.io.IOException

internal fun TapwingPreferencesRepository.fromPreferences(p: Preferences, profile: PersonalProfile): TapwingPrefs {
    val showWritingLegacy = p[TapwingPreferencesRepository.Keys.SHOW_WRITING_TOOLS_ICON] ?: true
    val showClipboardLegacy = p[TapwingPreferencesRepository.Keys.SHOW_CLIPBOARD_ICON] ?: true
    val showScanLegacy = p[TapwingPreferencesRepository.Keys.SHOW_SCAN_TEXT_ICON] ?: true
    val resolvedQuickBar = p[TapwingPreferencesRepository.Keys.QUICK_BAR_ACTIONS]?.let { QuickBarAction.parse(it) }
        ?: QuickBarAction.fromLegacyToggles(
            showWritingTools = showWritingLegacy,
            showClipboard = showClipboardLegacy,
            showScanText = showScanLegacy
        )
    val rawEnabled = p[TapwingPreferencesRepository.Keys.ENABLED_LOCALES]
    val enabledLocales = if (rawEnabled.isNullOrBlank()) {
        defaultEnabledLocales()
    } else {
        KeyboardLocales.parseEnabledLocales(rawEnabled)
    }
    val activeLocale = (p[TapwingPreferencesRepository.Keys.ACTIVE_LOCALE] ?: enabledLocales.first()).let { loc ->
        if (loc in enabledLocales) loc else enabledLocales.first()
    }
    val voiceEngine = parseEnumImpl(p[TapwingPreferencesRepository.Keys.VOICE_ENGINE], VoiceEngineMode.AUTO_LOCAL_FIRST)
    val voiceEngineTier = parseEnumImpl(p[TapwingPreferencesRepository.Keys.VOICE_ENGINE_TIER], VoiceEngineTierPreference.AUTO)
    val voiceAiPolish = p[TapwingPreferencesRepository.Keys.VOICE_AI_POLISH] ?: true
    val explicitSttPipelineMode = p[TapwingPreferencesRepository.Keys.STT_PIPELINE_MODE]?.let {
        parseEnumOrNullImpl<com.tapwing.keyboard.stt.SttPipelineMode>(it)
    }
    val aiProvider = parseEnumImpl(p[TapwingPreferencesRepository.Keys.AI_PROVIDER], AiProviderType.LOCAL_RULES)
    val aiFallbackProvider = parseEnumImpl(p[TapwingPreferencesRepository.Keys.AI_FALLBACK_PROVIDER], AiProviderType.LOCAL_RULES)
    val dictationProvider = TapwingPreferencesRepository.resolveLegacyDictationProvider(p[TapwingPreferencesRepository.Keys.DICTATION_PROVIDER], aiProvider)
    val dictationFallbackProvider = parseEnumImpl(p[TapwingPreferencesRepository.Keys.DICTATION_FALLBACK_PROVIDER], AiProviderType.LOCAL_RULES)
    val cleanupProvider = TapwingPreferencesRepository.resolveLegacyCleanupProvider(p[TapwingPreferencesRepository.Keys.CLEANUP_PROVIDER], aiProvider)
    val cleanupFallbackProvider = parseEnumImpl(p[TapwingPreferencesRepository.Keys.CLEANUP_FALLBACK_PROVIDER], AiProviderType.LOCAL_RULES)

    val isLegacyUpgrade = (p[TapwingPreferencesRepository.Keys.DEFAULTS_MIGRATION_VERSION] ?: 0) <
        TapwingPreferencesRepository.CURRENT_DEFAULTS_MIGRATION_VERSION &&
        p.asMap().keys.any { key ->
            key != TapwingPreferencesRepository.Keys.CONSENT_INSTALL_ID &&
                key != TapwingPreferencesRepository.Keys.DEFAULTS_MIGRATION_VERSION
        }
    val fallbackTheme = if (isLegacyUpgrade) ThemeMode.SLATE else defaultThemeMode()
    val fallbackDarkMode = if (isLegacyUpgrade) DarkModePreference.DARK else DarkModePreference.SYSTEM
    val fallbackSpacebarLabel = if (isLegacyUpgrade) false else enabledLocales.size > 1

    return TapwingPrefs(
        activeLocale = activeLocale,
        enabledLocales = enabledLocales,
        appUiLocale = p[TapwingPreferencesRepository.Keys.APP_UI_LOCALE] ?: "system",
        multilingualPredictions = p[TapwingPreferencesRepository.Keys.MULTILINGUAL_PREDICTIONS] ?: true,
        showNumberRow = p[TapwingPreferencesRepository.Keys.SHOW_NUMBER_ROW] ?: true,
        showGermanUmlautKeys = p[TapwingPreferencesRepository.Keys.SHOW_GERMAN_UMLAUTS] ?: false,
        showSpacebarLanguageLabel = p[TapwingPreferencesRepository.Keys.SHOW_SPACEBAR_LABEL] ?: fallbackSpacebarLabel,
        enterKeyAlwaysNewline = p[TapwingPreferencesRepository.Keys.ENTER_KEY_ALWAYS_NEWLINE] ?: false,
        roundedExpressiveKeys = p[TapwingPreferencesRepository.Keys.ROUNDED_EXPRESSIVE_KEYS] ?: true,
        classicRectKeys = p[TapwingPreferencesRepository.Keys.CLASSIC_RECT_KEYS] ?: false,
        showKeyBorders = p[TapwingPreferencesRepository.Keys.SHOW_KEY_BORDERS] ?: false,
        showKeyPopupPreview = p[TapwingPreferencesRepository.Keys.SHOW_KEY_POPUP_PREVIEW] ?: true,
        keyboardHeight = parseEnumImpl(p[TapwingPreferencesRepository.Keys.KEYBOARD_HEIGHT], KeyboardHeightMode.NORMAL),
        keyboardScalePercent = (p[TapwingPreferencesRepository.Keys.KEYBOARD_SCALE_PERCENT] ?: 100).coerceIn(75, 135),
        keyboardBottomLiftDp = (p[TapwingPreferencesRepository.Keys.KEYBOARD_BOTTOM_LIFT_DP] ?: 0).coerceIn(0, 120),
        showBottomNavBar = p[TapwingPreferencesRepository.Keys.SHOW_BOTTOM_NAV_BAR] ?: true,
        longPressDelayMs = (p[TapwingPreferencesRepository.Keys.LONG_PRESS_DELAY_MS] ?: 280).coerceIn(150, 500),
        oneHandedMode = parseEnumImpl(p[TapwingPreferencesRepository.Keys.ONE_HANDED_MODE], OneHandedMode.OFF),
        splitKeyboardMode = parseEnumImpl(p[TapwingPreferencesRepository.Keys.SPLIT_KEYBOARD_MODE], SplitKeyboardMode.AUTO),
        floatingKeyboardEnabled = p[TapwingPreferencesRepository.Keys.FLOATING_KEYBOARD_ENABLED] ?: false,
        floatingKeyboardWidthPercent = (p[TapwingPreferencesRepository.Keys.FLOATING_KEYBOARD_WIDTH_PERCENT] ?: 80).coerceIn(55, 100),
        floatingKeyboardOffsetXDp = (p[TapwingPreferencesRepository.Keys.FLOATING_KEYBOARD_OFFSET_X_DP] ?: 0).coerceIn(-600, 600),
        floatingKeyboardOffsetYDp = (p[TapwingPreferencesRepository.Keys.FLOATING_KEYBOARD_OFFSET_Y_DP] ?: 0).coerceIn(0, 480),
        hapticFeedback = p[TapwingPreferencesRepository.Keys.HAPTIC_FEEDBACK] ?: true,
        hapticIntensityPercent = (p[TapwingPreferencesRepository.Keys.HAPTIC_INTENSITY_PERCENT] ?: 100).coerceIn(10, 100),
        hapticUseRichComposition = p[TapwingPreferencesRepository.Keys.HAPTIC_USE_RICH_COMPOSITION] ?: false,
        soundOnKeypress = p[TapwingPreferencesRepository.Keys.SOUND_ON_KEYPRESS] ?: false,

        themeMode = TapwingPreferencesRepository.parseThemeMode(
            p[TapwingPreferencesRepository.Keys.THEME_MODE],
            default = fallbackTheme
        ),
        darkMode = parseEnumImpl(p[TapwingPreferencesRepository.Keys.DARK_MODE], fallbackDarkMode),
        appleModeEnabled = p[TapwingPreferencesRepository.Keys.APPLE_MODE_ENABLED] ?: false,
        customBackgroundImagePath = p[TapwingPreferencesRepository.Keys.CUSTOM_BACKGROUND_IMAGE_PATH].orEmpty(),
        customBackgroundDimPercent = (p[TapwingPreferencesRepository.Keys.CUSTOM_BACKGROUND_DIM_PERCENT] ?: 55).coerceIn(30, 85),
        initialOnboardingCompleted = p[TapwingPreferencesRepository.Keys.INITIAL_ONBOARDING_COMPLETED] ?: false,

        autoCorrect = (p[TapwingPreferencesRepository.Keys.AUTO_CORRECT] ?: true) &&
            AutoCorrectStrength.fromLegacy(p[TapwingPreferencesRepository.Keys.AUTO_CORRECT_STRENGTH], p[TapwingPreferencesRepository.Keys.AUTO_CORRECT] ?: true) != AutoCorrectStrength.OFF,
        autoCorrectStrength = AutoCorrectStrength.fromLegacy(
            p[TapwingPreferencesRepository.Keys.AUTO_CORRECT_STRENGTH],
            p[TapwingPreferencesRepository.Keys.AUTO_CORRECT] ?: true
        ),
        autoCapitalize = p[TapwingPreferencesRepository.Keys.AUTO_CAPITALIZE] ?: true,
        blockOffensiveWords = p[TapwingPreferencesRepository.Keys.BLOCK_OFFENSIVE_WORDS] ?: true,
        spellGrammarChips = p[TapwingPreferencesRepository.Keys.SPELL_GRAMMAR_CHIPS] ?: true,
        proactiveUndo = p[TapwingPreferencesRepository.Keys.PROACTIVE_UNDO] ?: true,
        smartBackspaceUndo = p[TapwingPreferencesRepository.Keys.SMART_BACKSPACE_UNDO] ?: true,
        glideTypingEnabled = p[TapwingPreferencesRepository.Keys.GLIDE_TYPING_ENABLED] ?: true,
        multiWordSwipeEnabled = p[TapwingPreferencesRepository.Keys.MULTI_WORD_SWIPE_ENABLED] ?: false,
        swipeTraceRecordingEnabled = p[TapwingPreferencesRepository.Keys.SWIPE_TRACE_RECORDING_ENABLED] ?: false,
        doubleSpacePeriod = p[TapwingPreferencesRepository.Keys.DOUBLE_SPACE_PERIOD] ?: true,
        learningEnabled = p[TapwingPreferencesRepository.Keys.LEARNING_ENABLED] ?: true,
        perAppLearningEnabled = p[TapwingPreferencesRepository.Keys.PER_APP_LEARNING_ENABLED] ?: true,
        perAppLanguageMemoryEnabled = p[TapwingPreferencesRepository.Keys.PER_APP_LANGUAGE_MEMORY_ENABLED] ?: true,
        perAppLocaleMap = AppLocaleMemory.decode(p[TapwingPreferencesRepository.Keys.PER_APP_LOCALE_MAP]),
        inlineAutofillEnabled = p[TapwingPreferencesRepository.Keys.INLINE_AUTOFILL_ENABLED] ?: true,
        smartFillEnabled = p[TapwingPreferencesRepository.Keys.SMART_FILL_ENABLED] ?: true,
        smartProfileAutoLearn = p[TapwingPreferencesRepository.Keys.SMART_PROFILE_AUTO_LEARN] ?: false,
        profileAutoLearnNoticeSeen = p[TapwingPreferencesRepository.Keys.PROFILE_AUTO_LEARN_NOTICE_SEEN] ?: false,
        personalProfile = profile,
        incognitoMode = p[TapwingPreferencesRepository.Keys.INCOGNITO_MODE] ?: false,
        snippetUserName = profile.fullName,
        snippetUserEmail = profile.primaryEmail,
        inlineMathEnabled = p[TapwingPreferencesRepository.Keys.INLINE_MATH_ENABLED] ?: true,
        naturalShortcutsEnabled = p[TapwingPreferencesRepository.Keys.NATURAL_SHORTCUTS_ENABLED] ?: true,
        swipeBackspaceDeleteWord = p[TapwingPreferencesRepository.Keys.SWIPE_BACKSPACE_WORD] ?: true,
        quickBarActions = resolvedQuickBar,

        voiceMode = TapwingPreferencesRepository.parseVoiceDictationMode(p[TapwingPreferencesRepository.Keys.VOICE_MODE]),
        voiceProcessingMode = TapwingPreferencesRepository.migrateVoiceProcessingMode(
            explicitRaw = p[TapwingPreferencesRepository.Keys.VOICE_PROCESSING_MODE],
            voiceEngine = voiceEngine,
            voiceEngineTier = voiceEngineTier,
            cleanupProvider = cleanupProvider,
            voiceAiPolish = voiceAiPolish,
            sttPipelineMode = explicitSttPipelineMode
        ),
        // Retained on TapwingPrefs for backup codec compatibility (#315); Two-Pass is now canonical.
        voiceTwoPassPipelineEnabled = true,
        voiceEngine = voiceEngine,
        voiceEngineTier = voiceEngineTier,
        selectedWhisperModelId = LocalModelCatalog.migrateRemovedModelId(
            p[TapwingPreferencesRepository.Keys.SELECTED_WHISPER_MODEL_ID] ?: LocalModelCatalog.ID_PARAKEET_ULTRA
        ),
        selectedAudioLlmModelId = LocalModelCatalog.migrateRemovedModelId(
            p[TapwingPreferencesRepository.Keys.SELECTED_AUDIO_LLM_MODEL_ID] ?: LocalModelCatalog.ID_GEMMA4_E2B
        ),
        voiceCleanupPrompt = p[TapwingPreferencesRepository.Keys.VOICE_CLEANUP_PROMPT] ?: "",
        voiceCleanupUseSystemLanguage = p[TapwingPreferencesRepository.Keys.VOICE_CLEANUP_USE_SYSTEM_LANG] ?: true,
        voiceRemoveFillers = p[TapwingPreferencesRepository.Keys.VOICE_REMOVE_FILLERS] ?: true,
        voiceAutoPunctuate = p[TapwingPreferencesRepository.Keys.VOICE_AUTO_PUNCTUATE] ?: true,
        voiceAutoBulletLists = p[TapwingPreferencesRepository.Keys.VOICE_AUTO_BULLET_LISTS] ?: true,
        voiceMultilingualCodeSwitching = p[TapwingPreferencesRepository.Keys.VOICE_MULTILINGUAL_CODE_SWITCHING] ?: true,
        voiceStrictLanguageLock = p[TapwingPreferencesRepository.Keys.VOICE_STRICT_LANGUAGE_LOCK] ?: false,
        voiceCloudSendContext = p[TapwingPreferencesRepository.Keys.VOICE_CLOUD_SEND_CONTEXT] ?: false,
        voiceCloudSendVocabulary = p[TapwingPreferencesRepository.Keys.VOICE_CLOUD_SEND_VOCABULARY] ?: false,
        voiceAllowSystemSpeechFallback = p[TapwingPreferencesRepository.Keys.VOICE_ALLOW_SYSTEM_SPEECH_FALLBACK] ?: false,
        backupSettingsOnly = p[TapwingPreferencesRepository.Keys.BACKUP_SETTINGS_ONLY] ?: false,
        voiceMinimizeButton = p[TapwingPreferencesRepository.Keys.VOICE_MINIMIZE_BUTTON] ?: true,
        voiceRotationGraceMs = (p[TapwingPreferencesRepository.Keys.VOICE_ROTATION_GRACE_MS] ?: 1500L).coerceIn(500L, 4000L),
        voiceAiPolish = p[TapwingPreferencesRepository.Keys.VOICE_AI_POLISH] ?: true,
        voiceSilenceAutoStop = parseEnumImpl(p[TapwingPreferencesRepository.Keys.VOICE_SILENCE_AUTO_STOP], SilenceAutoStop.OFF),
        voiceOnboardingSeen = p[TapwingPreferencesRepository.Keys.VOICE_ONBOARDING_SEEN] ?: false,
        sttPipelineMode = parseEnumImpl(
            p[TapwingPreferencesRepository.Keys.STT_PIPELINE_MODE],
            com.tapwing.keyboard.stt.SttPipelineMode.TURBO_FREE_CASCADE
        ),
        dialectProfile = parseEnumImpl(p[TapwingPreferencesRepository.Keys.DIALECT_PROFILE], DialectProfile.STANDARD),
        bavarianTypingEnabled = p[TapwingPreferencesRepository.Keys.BAVARIAN_TYPING_ENABLED] ?: false,

        aiWritingToolsEnabled = p[TapwingPreferencesRepository.Keys.AI_WRITING_TOOLS_ENABLED] ?: true,
        selectedLlmModelId = LocalModelCatalog.migrateRemovedModelId(
            p[TapwingPreferencesRepository.Keys.SELECTED_LLM_MODEL_ID] ?: LocalModelCatalog.ID_GEMMA4_E2B
        ),
        aiProvider = aiProvider,
        aiModel = AiModelCatalog.migrateDeprecatedModelId(
            aiProvider,
            p[TapwingPreferencesRepository.Keys.AI_MODEL] ?: "gemini-3.8-flash",
            isAudio = false
        ),
        aiCustomEndpoint = p[TapwingPreferencesRepository.Keys.AI_CUSTOM_ENDPOINT] ?: "",
        aiFallbackProvider = aiFallbackProvider,
        aiFallbackModel = AiModelCatalog.migrateDeprecatedModelId(
            aiFallbackProvider,
            p[TapwingPreferencesRepository.Keys.AI_FALLBACK_MODEL] ?: "",
            isAudio = false
        ),
        dictationProvider = dictationProvider,
        dictationModel = AiModelCatalog.migrateDeprecatedModelId(
            dictationProvider,
            p[TapwingPreferencesRepository.Keys.DICTATION_MODEL] ?: "whisper-large-v3-turbo",
            isAudio = true
        ),
        dictationFallbackProvider = dictationFallbackProvider,
        dictationFallbackModel = AiModelCatalog.migrateDeprecatedModelId(
            dictationFallbackProvider,
            p[TapwingPreferencesRepository.Keys.DICTATION_FALLBACK_MODEL] ?: "",
            isAudio = true
        ),
        cleanupProvider = cleanupProvider,
        cleanupModel = TapwingPreferencesRepository.resolveLegacyCleanupModel(
            explicitModel = p[TapwingPreferencesRepository.Keys.CLEANUP_MODEL],
            aiModel = p[TapwingPreferencesRepository.Keys.AI_MODEL],
            cleanupProvider = cleanupProvider
        ),
        cleanupFallbackProvider = cleanupFallbackProvider,
        cleanupFallbackModel = AiModelCatalog.migrateDeprecatedModelId(
            cleanupFallbackProvider,
            p[TapwingPreferencesRepository.Keys.CLEANUP_FALLBACK_MODEL] ?: "",
            isAudio = false
        ),
        consentedCloudProviders = TapwingPreferencesRepository.parseStringSet(p[TapwingPreferencesRepository.Keys.CLOUD_CONSENTED_PROVIDERS]),
        aiOnboardingSeen = p[TapwingPreferencesRepository.Keys.AI_ONBOARDING_SEEN] ?: false,

        clipboardEnabled = p[TapwingPreferencesRepository.Keys.CLIPBOARD_ENABLED] ?: true,
        clipboardRetention = parseEnumImpl(p[TapwingPreferencesRepository.Keys.CLIPBOARD_RETENTION], ClipboardRetention.DAYS_7),
        clipboardMaxItems = (p[TapwingPreferencesRepository.Keys.CLIPBOARD_MAX_ITEMS] ?: 100).coerceIn(20, 200),
        screenshotSuggestionChip = p[TapwingPreferencesRepository.Keys.SCREENSHOT_SUGGESTION_CHIP] ?: true,
        clipboardSensitiveMaskedChip = p[TapwingPreferencesRepository.Keys.CLIPBOARD_SENSITIVE_MASKED_CHIP] ?: true,
        clipboardAutoClearSystemSensitive = p[TapwingPreferencesRepository.Keys.CLIPBOARD_AUTO_CLEAR_SYSTEM_SENSITIVE] ?: false,

        emojiScale = (p[TapwingPreferencesRepository.Keys.EMOJI_SCALE] ?: 26).coerceIn(20, 34),
        candidateEmojiSuggestions = p[TapwingPreferencesRepository.Keys.CANDIDATE_EMOJI_SUGGESTIONS] ?: true,

        highContrastKeys = p[TapwingPreferencesRepository.Keys.HIGH_CONTRAST_KEYS] ?: false,
        largeKeyLabels = p[TapwingPreferencesRepository.Keys.LARGE_KEY_LABELS] ?: false
    )
}

internal fun TapwingPreferencesRepository.writePreferences(
    mutable: MutablePreferences,
    next: TapwingPrefs,
    stripLegacyPersonalKeys: Boolean
) {
    val cleanEnabled = KeyboardLocales.serializeEnabledLocales(next.enabledLocales)
    val enabledList = KeyboardLocales.parseEnabledLocales(cleanEnabled)
    val cleanActive = if (next.activeLocale in enabledList) next.activeLocale else enabledList.first()

    mutable[TapwingPreferencesRepository.Keys.ACTIVE_LOCALE] = cleanActive
    mutable[TapwingPreferencesRepository.Keys.ENABLED_LOCALES] = cleanEnabled
    mutable[TapwingPreferencesRepository.Keys.APP_UI_LOCALE] = next.appUiLocale
    mutable[TapwingPreferencesRepository.Keys.MULTILINGUAL_PREDICTIONS] = next.multilingualPredictions
    mutable[TapwingPreferencesRepository.Keys.SHOW_NUMBER_ROW] = next.showNumberRow
    mutable[TapwingPreferencesRepository.Keys.SHOW_GERMAN_UMLAUTS] = next.showGermanUmlautKeys
    mutable[TapwingPreferencesRepository.Keys.SHOW_SPACEBAR_LABEL] = next.showSpacebarLanguageLabel
    mutable[TapwingPreferencesRepository.Keys.ENTER_KEY_ALWAYS_NEWLINE] = next.enterKeyAlwaysNewline
    mutable[TapwingPreferencesRepository.Keys.ROUNDED_EXPRESSIVE_KEYS] = next.roundedExpressiveKeys
    mutable[TapwingPreferencesRepository.Keys.CLASSIC_RECT_KEYS] = next.classicRectKeys
    mutable[TapwingPreferencesRepository.Keys.SHOW_KEY_BORDERS] = next.showKeyBorders
    mutable[TapwingPreferencesRepository.Keys.SHOW_KEY_POPUP_PREVIEW] = next.showKeyPopupPreview
    mutable[TapwingPreferencesRepository.Keys.KEYBOARD_HEIGHT] = next.keyboardHeight.name
    mutable[TapwingPreferencesRepository.Keys.KEYBOARD_SCALE_PERCENT] = next.keyboardScalePercent.coerceIn(75, 135)
    mutable[TapwingPreferencesRepository.Keys.KEYBOARD_BOTTOM_LIFT_DP] = next.keyboardBottomLiftDp.coerceIn(0, 120)
    mutable[TapwingPreferencesRepository.Keys.SHOW_BOTTOM_NAV_BAR] = next.showBottomNavBar
    mutable[TapwingPreferencesRepository.Keys.LONG_PRESS_DELAY_MS] = next.longPressDelayMs.coerceIn(150, 500)
    mutable[TapwingPreferencesRepository.Keys.ONE_HANDED_MODE] = next.oneHandedMode.name
    mutable[TapwingPreferencesRepository.Keys.SPLIT_KEYBOARD_MODE] = next.splitKeyboardMode.name
    mutable[TapwingPreferencesRepository.Keys.FLOATING_KEYBOARD_ENABLED] = next.floatingKeyboardEnabled
    mutable[TapwingPreferencesRepository.Keys.FLOATING_KEYBOARD_WIDTH_PERCENT] = next.floatingKeyboardWidthPercent.coerceIn(55, 100)
    mutable[TapwingPreferencesRepository.Keys.FLOATING_KEYBOARD_OFFSET_X_DP] = next.floatingKeyboardOffsetXDp.coerceIn(-600, 600)
    mutable[TapwingPreferencesRepository.Keys.FLOATING_KEYBOARD_OFFSET_Y_DP] = next.floatingKeyboardOffsetYDp.coerceIn(0, 480)
    mutable[TapwingPreferencesRepository.Keys.HAPTIC_FEEDBACK] = next.hapticFeedback
    mutable[TapwingPreferencesRepository.Keys.HAPTIC_INTENSITY_PERCENT] = next.hapticIntensityPercent.coerceIn(10, 100)
    mutable[TapwingPreferencesRepository.Keys.HAPTIC_USE_RICH_COMPOSITION] = next.hapticUseRichComposition
    mutable[TapwingPreferencesRepository.Keys.SOUND_ON_KEYPRESS] = next.soundOnKeypress
    mutable[TapwingPreferencesRepository.Keys.THEME_MODE] = next.themeMode.name
    mutable[TapwingPreferencesRepository.Keys.DARK_MODE] = next.darkMode.name
    mutable[TapwingPreferencesRepository.Keys.DEFAULTS_MIGRATION_VERSION] =
        TapwingPreferencesRepository.CURRENT_DEFAULTS_MIGRATION_VERSION
    mutable[TapwingPreferencesRepository.Keys.APPLE_MODE_ENABLED] = next.appleModeEnabled
    mutable[TapwingPreferencesRepository.Keys.CUSTOM_BACKGROUND_IMAGE_PATH] = next.customBackgroundImagePath
    mutable[TapwingPreferencesRepository.Keys.CUSTOM_BACKGROUND_DIM_PERCENT] = next.customBackgroundDimPercent.coerceIn(30, 85)
    mutable[TapwingPreferencesRepository.Keys.INITIAL_ONBOARDING_COMPLETED] = next.initialOnboardingCompleted
    mutable[TapwingPreferencesRepository.Keys.HIGH_CONTRAST_KEYS] = next.highContrastKeys
    mutable[TapwingPreferencesRepository.Keys.LARGE_KEY_LABELS] = next.largeKeyLabels
    val effectiveStrength = if (!next.autoCorrect && next.autoCorrectStrength != AutoCorrectStrength.OFF &&
        mutable[TapwingPreferencesRepository.Keys.AUTO_CORRECT_STRENGTH] == next.autoCorrectStrength.name
    ) {
        AutoCorrectStrength.OFF
    } else {
        next.autoCorrectStrength
    }
    mutable[TapwingPreferencesRepository.Keys.AUTO_CORRECT_STRENGTH] = effectiveStrength.name
    mutable[TapwingPreferencesRepository.Keys.AUTO_CORRECT] = effectiveStrength != AutoCorrectStrength.OFF
    mutable[TapwingPreferencesRepository.Keys.AUTO_CAPITALIZE] = next.autoCapitalize
    mutable[TapwingPreferencesRepository.Keys.BLOCK_OFFENSIVE_WORDS] = next.blockOffensiveWords
    mutable[TapwingPreferencesRepository.Keys.SPELL_GRAMMAR_CHIPS] = next.spellGrammarChips
    mutable[TapwingPreferencesRepository.Keys.PROACTIVE_UNDO] = next.proactiveUndo
    mutable[TapwingPreferencesRepository.Keys.SMART_BACKSPACE_UNDO] = next.smartBackspaceUndo
    mutable[TapwingPreferencesRepository.Keys.GLIDE_TYPING_ENABLED] = next.glideTypingEnabled
    mutable[TapwingPreferencesRepository.Keys.MULTI_WORD_SWIPE_ENABLED] = next.multiWordSwipeEnabled
    mutable[TapwingPreferencesRepository.Keys.SWIPE_TRACE_RECORDING_ENABLED] = next.swipeTraceRecordingEnabled
    mutable[TapwingPreferencesRepository.Keys.DOUBLE_SPACE_PERIOD] = next.doubleSpacePeriod
    mutable[TapwingPreferencesRepository.Keys.LEARNING_ENABLED] = next.learningEnabled
    mutable[TapwingPreferencesRepository.Keys.PER_APP_LEARNING_ENABLED] = next.perAppLearningEnabled
    mutable[TapwingPreferencesRepository.Keys.PER_APP_LANGUAGE_MEMORY_ENABLED] = next.perAppLanguageMemoryEnabled
    mutable[TapwingPreferencesRepository.Keys.PER_APP_LOCALE_MAP] = AppLocaleMemory.encode(next.perAppLocaleMap)
    mutable[TapwingPreferencesRepository.Keys.INLINE_AUTOFILL_ENABLED] = next.inlineAutofillEnabled
    mutable[TapwingPreferencesRepository.Keys.SMART_FILL_ENABLED] = next.smartFillEnabled
    mutable[TapwingPreferencesRepository.Keys.SMART_PROFILE_AUTO_LEARN] = next.smartProfileAutoLearn
    mutable[TapwingPreferencesRepository.Keys.PROFILE_AUTO_LEARN_NOTICE_SEEN] = next.profileAutoLearnNoticeSeen
    mutable[TapwingPreferencesRepository.Keys.INCOGNITO_MODE] = next.incognitoMode
    if (stripLegacyPersonalKeys) {
        mutable.remove(TapwingPreferencesRepository.Keys.PERSONAL_PROFILE_JSON)
        mutable.remove(TapwingPreferencesRepository.Keys.SNIPPET_USER_NAME)
        mutable.remove(TapwingPreferencesRepository.Keys.SNIPPET_USER_EMAIL)
    }
    mutable[TapwingPreferencesRepository.Keys.INLINE_MATH_ENABLED] = next.inlineMathEnabled
    mutable[TapwingPreferencesRepository.Keys.NATURAL_SHORTCUTS_ENABLED] = next.naturalShortcutsEnabled
    mutable[TapwingPreferencesRepository.Keys.SWIPE_BACKSPACE_WORD] = next.swipeBackspaceDeleteWord
    mutable[TapwingPreferencesRepository.Keys.QUICK_BAR_ACTIONS] = QuickBarAction.serialize(next.quickBarActions)
    mutable.remove(TapwingPreferencesRepository.Keys.SHOW_WRITING_TOOLS_ICON)
    mutable.remove(TapwingPreferencesRepository.Keys.SHOW_CLIPBOARD_ICON)
    mutable.remove(TapwingPreferencesRepository.Keys.SHOW_SCAN_TEXT_ICON)
    mutable[TapwingPreferencesRepository.Keys.VOICE_MODE] = next.voiceMode.name
    mutable[TapwingPreferencesRepository.Keys.VOICE_PROCESSING_MODE] = next.voiceProcessingMode.name
    mutable[TapwingPreferencesRepository.Keys.VOICE_TWO_PASS_PIPELINE_ENABLED] = next.voiceTwoPassPipelineEnabled
    mutable[TapwingPreferencesRepository.Keys.VOICE_ENGINE] = next.voiceEngine.name
    mutable[TapwingPreferencesRepository.Keys.VOICE_ENGINE_TIER] = next.voiceEngineTier.name
    mutable[TapwingPreferencesRepository.Keys.SELECTED_WHISPER_MODEL_ID] = next.selectedWhisperModelId
    mutable[TapwingPreferencesRepository.Keys.SELECTED_AUDIO_LLM_MODEL_ID] = next.selectedAudioLlmModelId
    mutable[TapwingPreferencesRepository.Keys.VOICE_CLEANUP_PROMPT] = next.voiceCleanupPrompt
    mutable[TapwingPreferencesRepository.Keys.VOICE_CLEANUP_USE_SYSTEM_LANG] = next.voiceCleanupUseSystemLanguage
    mutable[TapwingPreferencesRepository.Keys.VOICE_REMOVE_FILLERS] = next.voiceRemoveFillers
    mutable[TapwingPreferencesRepository.Keys.VOICE_AUTO_PUNCTUATE] = next.voiceAutoPunctuate
    mutable[TapwingPreferencesRepository.Keys.VOICE_AUTO_BULLET_LISTS] = next.voiceAutoBulletLists
    mutable[TapwingPreferencesRepository.Keys.VOICE_MULTILINGUAL_CODE_SWITCHING] = next.voiceMultilingualCodeSwitching
    mutable[TapwingPreferencesRepository.Keys.VOICE_STRICT_LANGUAGE_LOCK] = next.voiceStrictLanguageLock
    mutable[TapwingPreferencesRepository.Keys.VOICE_CLOUD_SEND_CONTEXT] = next.voiceCloudSendContext
    mutable[TapwingPreferencesRepository.Keys.VOICE_CLOUD_SEND_VOCABULARY] = next.voiceCloudSendVocabulary
    mutable[TapwingPreferencesRepository.Keys.VOICE_ALLOW_SYSTEM_SPEECH_FALLBACK] = next.voiceAllowSystemSpeechFallback
    mutable[TapwingPreferencesRepository.Keys.BACKUP_SETTINGS_ONLY] = next.backupSettingsOnly
    mutable[TapwingPreferencesRepository.Keys.VOICE_MINIMIZE_BUTTON] = next.voiceMinimizeButton
    mutable[TapwingPreferencesRepository.Keys.VOICE_ROTATION_GRACE_MS] = next.voiceRotationGraceMs.coerceIn(500L, 4000L)
    mutable[TapwingPreferencesRepository.Keys.VOICE_AI_POLISH] = next.voiceAiPolish
    mutable[TapwingPreferencesRepository.Keys.VOICE_SILENCE_AUTO_STOP] = next.voiceSilenceAutoStop.name
    mutable[TapwingPreferencesRepository.Keys.VOICE_ONBOARDING_SEEN] = next.voiceOnboardingSeen
    mutable[TapwingPreferencesRepository.Keys.STT_PIPELINE_MODE] = next.sttPipelineMode.name
    mutable[TapwingPreferencesRepository.Keys.DIALECT_PROFILE] = next.dialectProfile.name
    mutable[TapwingPreferencesRepository.Keys.BAVARIAN_TYPING_ENABLED] = next.bavarianTypingEnabled
    mutable[TapwingPreferencesRepository.Keys.AI_WRITING_TOOLS_ENABLED] = next.aiWritingToolsEnabled
    mutable.remove(booleanPreferencesKey("ai_support_all_keyboards"))
    mutable[TapwingPreferencesRepository.Keys.SELECTED_LLM_MODEL_ID] = next.selectedLlmModelId
    mutable[TapwingPreferencesRepository.Keys.AI_PROVIDER] = next.aiProvider.name
    mutable[TapwingPreferencesRepository.Keys.AI_MODEL] = next.aiModel
    mutable[TapwingPreferencesRepository.Keys.AI_CUSTOM_ENDPOINT] = next.aiCustomEndpoint
    mutable[TapwingPreferencesRepository.Keys.AI_FALLBACK_PROVIDER] = next.aiFallbackProvider.name
    mutable[TapwingPreferencesRepository.Keys.AI_FALLBACK_MODEL] = next.aiFallbackModel
    mutable[TapwingPreferencesRepository.Keys.DICTATION_PROVIDER] = next.dictationProvider.name
    mutable[TapwingPreferencesRepository.Keys.DICTATION_MODEL] = next.dictationModel
    mutable[TapwingPreferencesRepository.Keys.DICTATION_FALLBACK_PROVIDER] = next.dictationFallbackProvider.name
    mutable[TapwingPreferencesRepository.Keys.DICTATION_FALLBACK_MODEL] = next.dictationFallbackModel
    mutable[TapwingPreferencesRepository.Keys.CLEANUP_PROVIDER] = next.cleanupProvider.name
    mutable[TapwingPreferencesRepository.Keys.CLEANUP_MODEL] = next.cleanupModel
    mutable[TapwingPreferencesRepository.Keys.CLEANUP_FALLBACK_PROVIDER] = next.cleanupFallbackProvider.name
    mutable[TapwingPreferencesRepository.Keys.CLEANUP_FALLBACK_MODEL] = next.cleanupFallbackModel
    mutable[TapwingPreferencesRepository.Keys.CLOUD_CONSENTED_PROVIDERS] = next.consentedCloudProviders
        .map { it.trim() }
        .filter { it.isNotEmpty() }
        .sorted()
        .joinToString(",")
    mutable[TapwingPreferencesRepository.Keys.AI_ONBOARDING_SEEN] = next.aiOnboardingSeen
    mutable[TapwingPreferencesRepository.Keys.CLIPBOARD_ENABLED] = next.clipboardEnabled
    mutable[TapwingPreferencesRepository.Keys.CLIPBOARD_RETENTION] = next.clipboardRetention.name
    mutable[TapwingPreferencesRepository.Keys.CLIPBOARD_MAX_ITEMS] = next.clipboardMaxItems.coerceIn(20, 200)
    mutable[TapwingPreferencesRepository.Keys.SCREENSHOT_SUGGESTION_CHIP] = next.screenshotSuggestionChip
    mutable[TapwingPreferencesRepository.Keys.CLIPBOARD_SENSITIVE_MASKED_CHIP] = next.clipboardSensitiveMaskedChip
    mutable[TapwingPreferencesRepository.Keys.CLIPBOARD_AUTO_CLEAR_SYSTEM_SENSITIVE] = next.clipboardAutoClearSystemSensitive
    mutable.remove(booleanPreferencesKey("auto_copy_screenshots"))
    mutable[TapwingPreferencesRepository.Keys.EMOJI_SCALE] = next.emojiScale.coerceIn(20, 34)
    mutable[TapwingPreferencesRepository.Keys.CANDIDATE_EMOJI_SUGGESTIONS] = next.candidateEmojiSuggestions
}

internal fun parseVoiceDictationModeImpl(raw: String?): VoiceDictationMode = when (raw?.trim()?.uppercase()) {
    null, "" -> VoiceDictationMode.NATURAL_CLEANUP
    "STANDARD", "VERBATIM" -> VoiceDictationMode.VERBATIM
    "CONCISE" -> VoiceDictationMode.CONCISE
    "NATURAL_CLEANUP" -> VoiceDictationMode.NATURAL_CLEANUP
    else -> parseEnumImpl(raw, VoiceDictationMode.NATURAL_CLEANUP)
}

internal fun resolveLegacyDictationProviderImpl(
    explicitRaw: String?,
    aiProvider: AiProviderType
): AiProviderType {
    val trimmed = explicitRaw?.trim()?.uppercase().orEmpty()
    if (trimmed in REMOVED_CLOUD_PROVIDER_NAMES) return AiProviderType.LOCAL_RULES
    parseEnumOrNullImpl<AiProviderType>(trimmed)?.let { return it }
    return if (aiProvider == AiProviderType.GEMINI_API) {
        aiProvider
    } else {
        AiProviderType.LOCAL_RULES
    }
}

private val REMOVED_CLOUD_PROVIDER_NAMES = setOf(
    "OPENROUTER_API",
    "XAI_API",
    "OPENAI_COMPATIBLE"
)

internal fun resolveLegacyCleanupProviderImpl(
    explicitRaw: String?,
    aiProvider: AiProviderType
): AiProviderType =
    parseEnumOrNullImpl<AiProviderType>(explicitRaw?.trim()?.uppercase()) ?: aiProvider

internal fun resolveLegacyCleanupModelImpl(
    explicitModel: String?,
    aiModel: String?,
    cleanupProvider: AiProviderType
): String = AiModelCatalog.migrateDeprecatedModelId(
    provider = cleanupProvider,
    modelId = explicitModel ?: aiModel.orEmpty(),
    isAudio = false
)

internal fun migrateVoiceProcessingModeImpl(
    explicitRaw: String?,
    voiceEngine: VoiceEngineMode,
    voiceEngineTier: VoiceEngineTierPreference,
    cleanupProvider: AiProviderType,
    voiceAiPolish: Boolean,
    sttPipelineMode: com.tapwing.keyboard.stt.SttPipelineMode? = null
): VoiceProcessingMode {
    if (!explicitRaw.isNullOrBlank()) {
        parseEnumOrNullImpl<VoiceProcessingMode>(explicitRaw.trim().uppercase())?.let { return it }
    }
    if (sttPipelineMode == com.tapwing.keyboard.stt.SttPipelineMode.LOCAL_ONLY) {
        return VoiceProcessingMode.OFFLINE_ONLY
    }
    if (voiceEngine == VoiceEngineMode.CLOUD ||
        voiceEngine == VoiceEngineMode.GEMINI_LIVE ||
        voiceEngineTier == VoiceEngineTierPreference.CLOUD ||
        sttPipelineMode == com.tapwing.keyboard.stt.SttPipelineMode.RAMBLER_DIRECT_AUDIO
    ) {
        return VoiceProcessingMode.BEST_QUALITY
    }
    val usesCloudCleanup = voiceAiPolish && CloudProviderPolicy.isCloudProvider(cleanupProvider)
    if (!usesCloudCleanup && (
            voiceEngine == VoiceEngineMode.LOCAL_WHISPER ||
                voiceEngine == VoiceEngineMode.ON_DEVICE_SPEECH ||
                voiceEngineTier == VoiceEngineTierPreference.LOCAL_BASIC ||
                voiceEngineTier == VoiceEngineTierPreference.LOCAL_PLUS ||
                voiceEngineTier == VoiceEngineTierPreference.LOCAL_AUDIO_LLM
            )
    ) {
        return VoiceProcessingMode.OFFLINE_ONLY
    }
    return VoiceProcessingMode.AUTOMATIC
}

fun applyConsumerProcessingModeImpl(
    prefs: TapwingPrefs,
    mode: VoiceProcessingMode
): TapwingPrefs = when (mode) {
    VoiceProcessingMode.AUTOMATIC -> prefs.copy(
        voiceProcessingMode = VoiceProcessingMode.AUTOMATIC,
        voiceEngine = VoiceEngineMode.AUTO_LOCAL_FIRST,
        voiceEngineTier = VoiceEngineTierPreference.AUTO
    )
    VoiceProcessingMode.OFFLINE_ONLY -> prefs.copy(
        voiceProcessingMode = VoiceProcessingMode.OFFLINE_ONLY,
        voiceEngine = VoiceEngineMode.LOCAL_WHISPER,
        voiceEngineTier = if (prefs.voiceEngineTier == VoiceEngineTierPreference.CLOUD) {
            VoiceEngineTierPreference.AUTO
        } else {
            prefs.voiceEngineTier
        }
    )
    VoiceProcessingMode.BEST_QUALITY -> prefs.copy(
        voiceProcessingMode = VoiceProcessingMode.BEST_QUALITY,
        voiceEngine = VoiceEngineMode.CLOUD,
        voiceEngineTier = VoiceEngineTierPreference.CLOUD
    )
}

internal fun parseThemeModeImpl(raw: String?, default: ThemeMode = ThemeMode.SLATE): ThemeMode = when (raw?.trim()) {
    null, "" -> default
    "PIXEL_SLATE" -> ThemeMode.SLATE
    "PIXEL_BLUE" -> ThemeMode.COBALT
    else -> parseEnumImpl(raw, default)
}

internal fun parseStringSetImpl(raw: String?): Set<String> =
    raw.orEmpty()
        .split(',')
        .map { it.trim() }
        .filter { it.isNotEmpty() }
        .toSet()

internal inline fun <reified T : Enum<T>> parseEnumOrNullImpl(raw: String?): T? {
    if (raw.isNullOrBlank()) return null
    val normalized = raw.trim()
    return enumValues<T>().firstOrNull { it.name == normalized }
}

internal inline fun <reified T : Enum<T>> parseEnumImpl(raw: String?, default: T): T =
    parseEnumOrNullImpl<T>(raw) ?: default
