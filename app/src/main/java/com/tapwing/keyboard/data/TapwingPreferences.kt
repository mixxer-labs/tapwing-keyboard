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
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.onEach
import java.io.IOException

class TapwingPreferencesRepository private constructor(
    private val dataStore: DataStore<Preferences>,
    private val profileStorage: PersonalProfileStorage,
    private val isUserUnlockedProvider: () -> Boolean,
    private val onBackupPolicyChanged: (Boolean) -> Unit = {},
    private val installIdProvider: () -> String = { "default-install" },
    private val restoreMarkerPresentProvider: () -> Boolean = { false },
    private val clearRestoreMarker: () -> Unit = {}
) {

    constructor(context: Context) : this(
        dataStore = (ContextCompat.createDeviceProtectedStorageContext(context.applicationContext)
            ?: context.applicationContext).tapwingDataStore,
        profileStorage = PersonalProfileStorage.getInstance(context.applicationContext),
        isUserUnlockedProvider = { isUserUnlocked(context.applicationContext) },
        onBackupPolicyChanged = { settingsOnly ->
            TapwingBackupAgent.setSettingsOnlyMode(context.applicationContext, settingsOnly)
        },
        installIdProvider = { InstallIdentityGuard.getOrCreateInstallId(context.applicationContext) },
        restoreMarkerPresentProvider = { InstallIdentityGuard.isRestoreMarkerPresent(context.applicationContext) },
        clearRestoreMarker = { InstallIdentityGuard.clearRestoreMarker(context.applicationContext) }
    )

    internal constructor(
        dataStore: DataStore<Preferences>,
        profileStorage: PersonalProfileStorage,
        isUserUnlockedProvider: () -> Boolean,
        @Suppress("UNUSED_PARAMETER") forTesting: Unit = Unit,
        installIdProvider: () -> String = { "default-install" },
        restoreMarkerPresentProvider: () -> Boolean = { false },
        clearRestoreMarker: () -> Unit = {}
    ) : this(
        dataStore = dataStore,
        profileStorage = profileStorage,
        isUserUnlockedProvider = isUserUnlockedProvider,
        onBackupPolicyChanged = {},
        installIdProvider = installIdProvider,
        restoreMarkerPresentProvider = restoreMarkerPresentProvider,
        clearRestoreMarker = clearRestoreMarker
    )

    @Volatile
    private var legacyDeCleanedUp = false

    @Volatile
    private var lastResetInstallId: String? = null

    internal object Keys {
        val ACTIVE_LOCALE = stringPreferencesKey("active_locale")
        val ENABLED_LOCALES = stringPreferencesKey("enabled_locales")
        val APP_UI_LOCALE = stringPreferencesKey("app_ui_locale")
        val MULTILINGUAL_PREDICTIONS = booleanPreferencesKey("multilingual_predictions")
        val SHOW_NUMBER_ROW = booleanPreferencesKey("show_number_row")
        val SHOW_GERMAN_UMLAUTS = booleanPreferencesKey("show_german_umlauts")
        val SHOW_SPACEBAR_LABEL = booleanPreferencesKey("show_spacebar_label")
        val ENTER_KEY_ALWAYS_NEWLINE = booleanPreferencesKey("enter_key_always_newline")
        val ROUNDED_EXPRESSIVE_KEYS = booleanPreferencesKey("rounded_expressive_keys")
        val CLASSIC_RECT_KEYS = booleanPreferencesKey("classic_rect_keys")
        val SHOW_KEY_BORDERS = booleanPreferencesKey("show_key_borders")
        val SHOW_KEY_POPUP_PREVIEW = booleanPreferencesKey("show_key_popup_preview")
        val KEYBOARD_HEIGHT = stringPreferencesKey("keyboard_height")
        val KEYBOARD_SCALE_PERCENT = intPreferencesKey("keyboard_scale_percent")
        val KEYBOARD_BOTTOM_LIFT_DP = intPreferencesKey("keyboard_bottom_lift_dp")
        val SHOW_BOTTOM_NAV_BAR = booleanPreferencesKey("show_bottom_nav_bar")
        val LONG_PRESS_DELAY_MS = intPreferencesKey("long_press_delay_ms")
        val ONE_HANDED_MODE = stringPreferencesKey("one_handed_mode")
        val SPLIT_KEYBOARD_MODE = stringPreferencesKey("split_keyboard_mode")
        val FLOATING_KEYBOARD_ENABLED = booleanPreferencesKey("floating_keyboard_enabled")
        val FLOATING_KEYBOARD_WIDTH_PERCENT = intPreferencesKey("floating_keyboard_width_percent")
        val FLOATING_KEYBOARD_OFFSET_X_DP = intPreferencesKey("floating_keyboard_offset_x_dp")
        val FLOATING_KEYBOARD_OFFSET_Y_DP = intPreferencesKey("floating_keyboard_offset_y_dp")
        val HAPTIC_FEEDBACK = booleanPreferencesKey("haptic_feedback")
        val HAPTIC_INTENSITY_PERCENT = intPreferencesKey("haptic_intensity_percent")
        val HAPTIC_USE_RICH_COMPOSITION = booleanPreferencesKey("haptic_use_rich_composition")
        val SOUND_ON_KEYPRESS = booleanPreferencesKey("sound_on_keypress")

        val THEME_MODE = stringPreferencesKey("theme_mode")
        val DARK_MODE = stringPreferencesKey("dark_mode")
        val APPLE_MODE_ENABLED = booleanPreferencesKey("apple_mode_enabled")
        val CUSTOM_BACKGROUND_IMAGE_PATH = stringPreferencesKey("custom_background_image_path")
        val CUSTOM_BACKGROUND_DIM_PERCENT = intPreferencesKey("custom_background_dim_percent")
        val INITIAL_ONBOARDING_COMPLETED = booleanPreferencesKey("initial_onboarding_completed")
        val HIGH_CONTRAST_KEYS = booleanPreferencesKey("high_contrast_keys")
        val LARGE_KEY_LABELS = booleanPreferencesKey("large_key_labels")

        val AUTO_CORRECT = booleanPreferencesKey("auto_correct")
        val AUTO_CORRECT_STRENGTH = stringPreferencesKey("auto_correct_strength")
        val AUTO_CAPITALIZE = booleanPreferencesKey("auto_capitalize")
        val BLOCK_OFFENSIVE_WORDS = booleanPreferencesKey("block_offensive_words")
        val SPELL_GRAMMAR_CHIPS = booleanPreferencesKey("spell_grammar_chips")
        val PROACTIVE_UNDO = booleanPreferencesKey("proactive_undo")
        val SMART_BACKSPACE_UNDO = booleanPreferencesKey("smart_backspace_undo")
        val GLIDE_TYPING_ENABLED = booleanPreferencesKey("glide_typing_enabled")
        val MULTI_WORD_SWIPE_ENABLED = booleanPreferencesKey("multi_word_swipe_enabled")
        val SWIPE_TRACE_RECORDING_ENABLED = booleanPreferencesKey("swipe_trace_recording_enabled")
        val DOUBLE_SPACE_PERIOD = booleanPreferencesKey("double_space_period")
        val LEARNING_ENABLED = booleanPreferencesKey("learning_enabled")
        val PER_APP_LEARNING_ENABLED = booleanPreferencesKey("per_app_learning_enabled")
        val PER_APP_LANGUAGE_MEMORY_ENABLED = booleanPreferencesKey("per_app_language_memory_enabled")
        val PER_APP_LOCALE_MAP = stringPreferencesKey("per_app_locale_map")
        val INLINE_AUTOFILL_ENABLED = booleanPreferencesKey("inline_autofill_enabled")
        val SMART_FILL_ENABLED = booleanPreferencesKey("smart_fill_enabled")
        val SMART_PROFILE_AUTO_LEARN = booleanPreferencesKey("smart_profile_auto_learn")
        val PROFILE_AUTO_LEARN_NOTICE_SEEN = booleanPreferencesKey("profile_auto_learn_notice_seen")
        val PERSONAL_PROFILE_JSON = stringPreferencesKey("personal_profile_json")
        val INCOGNITO_MODE = booleanPreferencesKey("incognito_mode")
        val SNIPPET_USER_NAME = stringPreferencesKey("snippet_user_name")
        val SNIPPET_USER_EMAIL = stringPreferencesKey("snippet_user_email")
        val INLINE_MATH_ENABLED = booleanPreferencesKey("inline_math_enabled")
        val NATURAL_SHORTCUTS_ENABLED = booleanPreferencesKey("natural_shortcuts_enabled")
        val SWIPE_BACKSPACE_WORD = booleanPreferencesKey("swipe_backspace_word")
        val SHOW_WRITING_TOOLS_ICON = booleanPreferencesKey("show_writing_tools_icon")
        val SHOW_CLIPBOARD_ICON = booleanPreferencesKey("show_clipboard_icon")
        val SHOW_SCAN_TEXT_ICON = booleanPreferencesKey("show_scan_text_icon")
        val QUICK_BAR_ACTIONS = stringPreferencesKey("quick_bar_actions")

        val VOICE_MODE = stringPreferencesKey("voice_mode")
        val VOICE_PROCESSING_MODE = stringPreferencesKey("voice_processing_mode")
        val VOICE_TWO_PASS_PIPELINE_ENABLED = booleanPreferencesKey("voice_two_pass_pipeline_enabled")
        val VOICE_PREFS_MIGRATION_VERSION = intPreferencesKey("voice_prefs_migration_version")
        val VOICE_ENGINE = stringPreferencesKey("voice_engine")
        val VOICE_ENGINE_TIER = stringPreferencesKey("voice_engine_tier")
        val SELECTED_WHISPER_MODEL_ID = stringPreferencesKey("selected_whisper_model_id")
        val SELECTED_AUDIO_LLM_MODEL_ID = stringPreferencesKey("selected_audio_llm_model_id")
        val VOICE_CLEANUP_PROMPT = stringPreferencesKey("voice_cleanup_prompt")
        val VOICE_CLEANUP_USE_SYSTEM_LANG = booleanPreferencesKey("voice_cleanup_use_system_lang")
        val VOICE_REMOVE_FILLERS = booleanPreferencesKey("voice_remove_fillers")
        val VOICE_AUTO_PUNCTUATE = booleanPreferencesKey("voice_auto_punctuate")
        val VOICE_AUTO_BULLET_LISTS = booleanPreferencesKey("voice_auto_bullet_lists")
        val VOICE_MULTILINGUAL_CODE_SWITCHING = booleanPreferencesKey("voice_multilingual_code_switching")
        val VOICE_STRICT_LANGUAGE_LOCK = booleanPreferencesKey("voice_strict_language_lock")
        val VOICE_CLOUD_SEND_CONTEXT = booleanPreferencesKey("voice_cloud_send_context")
        val VOICE_CLOUD_SEND_VOCABULARY = booleanPreferencesKey("voice_cloud_send_vocabulary")
        val VOICE_ALLOW_SYSTEM_SPEECH_FALLBACK = booleanPreferencesKey("voice_allow_system_speech_fallback")
        val BACKUP_SETTINGS_ONLY = booleanPreferencesKey("backup_settings_only")
        val VOICE_MINIMIZE_BUTTON = booleanPreferencesKey("voice_minimize_button")
        val VOICE_ROTATION_GRACE_MS = longPreferencesKey("voice_rotation_grace_ms")
        val VOICE_AI_POLISH = booleanPreferencesKey("voice_ai_polish")
        val VOICE_SILENCE_AUTO_STOP = stringPreferencesKey("voice_silence_auto_stop")
        val VOICE_ONBOARDING_SEEN = booleanPreferencesKey("voice_onboarding_seen")
        val STT_PIPELINE_MODE = stringPreferencesKey("stt_pipeline_mode")
        val DIALECT_PROFILE = stringPreferencesKey("dialect_profile")
        val BAVARIAN_TYPING_ENABLED = booleanPreferencesKey("bavarian_typing_enabled")

        val AI_WRITING_TOOLS_ENABLED = booleanPreferencesKey("ai_writing_tools_enabled")
        val SELECTED_LLM_MODEL_ID = stringPreferencesKey("selected_llm_model_id")
        val AI_PROVIDER = stringPreferencesKey("ai_provider")
        val AI_MODEL = stringPreferencesKey("ai_model")
        val AI_CUSTOM_ENDPOINT = stringPreferencesKey("ai_custom_endpoint")
        val AI_FALLBACK_PROVIDER = stringPreferencesKey("ai_fallback_provider")
        val AI_FALLBACK_MODEL = stringPreferencesKey("ai_fallback_model")
        val DICTATION_PROVIDER = stringPreferencesKey("dictation_provider")
        val DICTATION_MODEL = stringPreferencesKey("dictation_model")
        val DICTATION_FALLBACK_PROVIDER = stringPreferencesKey("dictation_fallback_provider")
        val DICTATION_FALLBACK_MODEL = stringPreferencesKey("dictation_fallback_model")
        val CLEANUP_PROVIDER = stringPreferencesKey("cleanup_provider")
        val CLEANUP_MODEL = stringPreferencesKey("cleanup_model")
        val CLEANUP_FALLBACK_PROVIDER = stringPreferencesKey("cleanup_fallback_provider")
        val CLEANUP_FALLBACK_MODEL = stringPreferencesKey("cleanup_fallback_model")
        val CLOUD_CONSENTED_PROVIDERS = stringPreferencesKey("cloud_consented_providers")
        val CONSENT_INSTALL_ID = stringPreferencesKey("consent_install_id")
        val DEFAULTS_MIGRATION_VERSION = intPreferencesKey("defaults_migration_version")
        val AI_ONBOARDING_SEEN = booleanPreferencesKey("ai_onboarding_seen")

        val CLIPBOARD_ENABLED = booleanPreferencesKey("clipboard_enabled")
        val CLIPBOARD_RETENTION = stringPreferencesKey("clipboard_retention")
        val CLIPBOARD_MAX_ITEMS = intPreferencesKey("clipboard_max_items")
        val SCREENSHOT_SUGGESTION_CHIP = booleanPreferencesKey("screenshot_suggestion_chip")
        val CLIPBOARD_SENSITIVE_MASKED_CHIP = booleanPreferencesKey("clipboard_sensitive_masked_chip")
        val CLIPBOARD_AUTO_CLEAR_SYSTEM_SENSITIVE = booleanPreferencesKey("clipboard_auto_clear_system_sensitive")

        val EMOJI_SCALE = intPreferencesKey("emoji_scale")
        val CANDIDATE_EMOJI_SUGGESTIONS = booleanPreferencesKey("candidate_emoji_suggestions")
    }

    fun reloadAfterUnlock() {
        profileStorage.reloadAfterUnlock()
    }

    val prefsFlow: Flow<TapwingPrefs> = combine(
        dataStore.data
            .catch { exception ->
                if (exception is IOException) {
                    emit(emptyPreferences())
                } else {
                    throw exception
                }
            }
            .onEach { p ->
                val currentInstallId = installIdProvider()
                val storedInstallId = p[Keys.CONSENT_INSTALL_ID]
                val restoreMarkerPresent = restoreMarkerPresentProvider()
                val needsConsentReset = InstallIdentityGuard.shouldResetRestoredCloudConsents(
                    storedConsentInstallId = storedInstallId,
                    currentInstallId = currentInstallId,
                    pendingRestoreMarkerPresent = restoreMarkerPresent
                )
                val needsInstallIdStamp = storedInstallId.isNullOrBlank() && !needsConsentReset
                val needsPersonalMigration = !legacyDeCleanedUp && isUserUnlockedProvider() && hasLegacyPersonalKeys(p)
                val needsVoiceMigration = needsVoicePrefsMigration(p)
                val needsModelMigration = hasDeprecatedModels(p)
                val needsDefaultsMigration = needsDefaultsMigration(p)
                if (needsConsentReset || needsInstallIdStamp || needsPersonalMigration || needsVoiceMigration || needsModelMigration || needsDefaultsMigration) {
                    dataStore.edit { mutable ->
                        if (needsDefaultsMigration) {
                            migrateLegacyDefaultsIfNeeded(mutable)
                        }
                        if (needsConsentReset) {
                            mutable[Keys.CLOUD_CONSENTED_PROVIDERS] = ""
                            mutable[Keys.VOICE_CLOUD_SEND_CONTEXT] = false
                            mutable[Keys.VOICE_CLOUD_SEND_VOCABULARY] = false
                            mutable[Keys.VOICE_ALLOW_SYSTEM_SPEECH_FALLBACK] = false
                            mutable[Keys.CONSENT_INSTALL_ID] = currentInstallId
                        } else if (needsInstallIdStamp) {
                            mutable[Keys.CONSENT_INSTALL_ID] = currentInstallId
                        }
                        if (needsPersonalMigration) {
                            migrateAndStripLegacyPersonalKeys(mutable)
                        }
                        if (needsVoiceMigration) {
                            migrateLegacyVoicePreferences(mutable)
                        } else if (needsModelMigration) {
                            migrateDeprecatedModels(mutable)
                        }
                    }
                    if (needsConsentReset) {
                        lastResetInstallId = currentInstallId
                        clearRestoreMarker()
                    }
                    if (needsPersonalMigration) {
                        legacyDeCleanedUp = true
                    }
                }
            },
        profileStorage.profileFlow
    ) { prefs, ceProfile ->
        val resolvedProfile = if (isUserUnlockedProvider()) ceProfile else PersonalProfile()
        val parsed = fromPreferences(prefs, resolvedProfile)
        val resetNow = InstallIdentityGuard.shouldResetRestoredCloudConsents(
            storedConsentInstallId = prefs[Keys.CONSENT_INSTALL_ID],
            currentInstallId = installIdProvider(),
            pendingRestoreMarkerPresent = restoreMarkerPresentProvider()
        )
        // Fail closed even during the single emission right after dataStore.edit clears the
        // marker but before the updated DataStore snapshot arrives in combine().
        val clearedInProgress = prefs[Keys.CONSENT_INSTALL_ID].isNullOrBlank() && lastResetInstallId == installIdProvider()
        if (resetNow || clearedInProgress) {
            InstallIdentityGuard.sanitizeRestoredCloudConsents(parsed)
        } else {
            parsed
        }
    }

    suspend fun update(transform: (TapwingPrefs) -> TapwingPrefs) {
        var didResetRestoreConsent = false
        val currentInstallId = installIdProvider()
        dataStore.edit { mutable ->
            val unlocked = isUserUnlockedProvider()
            if (unlocked) {
                migrateAndStripLegacyPersonalKeys(mutable)
            }
            migrateLegacyDefaultsIfNeeded(mutable)
            migrateLegacyVoicePreferences(mutable)
            val needsConsentReset = InstallIdentityGuard.shouldResetRestoredCloudConsents(
                storedConsentInstallId = mutable[Keys.CONSENT_INSTALL_ID],
                currentInstallId = currentInstallId,
                pendingRestoreMarkerPresent = restoreMarkerPresentProvider()
            )
            if (needsConsentReset) {
                mutable[Keys.CLOUD_CONSENTED_PROVIDERS] = ""
                mutable[Keys.VOICE_CLOUD_SEND_CONTEXT] = false
                mutable[Keys.VOICE_CLOUD_SEND_VOCABULARY] = false
                mutable[Keys.VOICE_ALLOW_SYSTEM_SPEECH_FALLBACK] = false
                mutable[Keys.CONSENT_INSTALL_ID] = currentInstallId
                didResetRestoreConsent = true
            }
            val activeProfile = if (unlocked) profileStorage.load() else PersonalProfile()
            val current = fromPreferences(mutable, activeProfile)
            val next = transform(current)
            if (unlocked && next.personalProfile != activeProfile) {
                profileStorage.save(next.personalProfile)
            }
            writePreferences(mutable, next, stripLegacyPersonalKeys = unlocked)
            mutable[Keys.CONSENT_INSTALL_ID] = currentInstallId
            onBackupPolicyChanged(next.backupSettingsOnly)
        }
        if (didResetRestoreConsent) {
            lastResetInstallId = currentInstallId
            clearRestoreMarker()
        }
    }

    private fun hasLegacyPersonalKeys(p: Preferences): Boolean =
        p.contains(Keys.PERSONAL_PROFILE_JSON) ||
            p.contains(Keys.SNIPPET_USER_NAME) ||
            p.contains(Keys.SNIPPET_USER_EMAIL)

    private fun needsDefaultsMigration(p: Preferences): Boolean =
        (p[Keys.DEFAULTS_MIGRATION_VERSION] ?: 0) < CURRENT_DEFAULTS_MIGRATION_VERSION

    internal fun migrateLegacyDefaultsIfNeeded(mutable: MutablePreferences): Boolean {
        if (!needsDefaultsMigration(mutable)) return false
        val hasExistingUserState = mutable.asMap().keys.any { key ->
            key != Keys.CONSENT_INSTALL_ID && key != Keys.DEFAULTS_MIGRATION_VERSION
        }
        if (hasExistingUserState) {
            if (!mutable.contains(Keys.THEME_MODE)) {
                mutable[Keys.THEME_MODE] = ThemeMode.SLATE.name
            }
            if (!mutable.contains(Keys.DARK_MODE)) {
                mutable[Keys.DARK_MODE] = DarkModePreference.DARK.name
            }
            if (!mutable.contains(Keys.SHOW_SPACEBAR_LABEL)) {
                mutable[Keys.SHOW_SPACEBAR_LABEL] = false
            }
        }
        mutable[Keys.DEFAULTS_MIGRATION_VERSION] = CURRENT_DEFAULTS_MIGRATION_VERSION
        return hasExistingUserState
    }

    private fun needsVoicePrefsMigration(p: Preferences): Boolean =
        (p[Keys.VOICE_PREFS_MIGRATION_VERSION] ?: 0) < CURRENT_VOICE_PREFS_MIGRATION_VERSION

    private fun hasDeprecatedModels(p: Preferences): Boolean =
        listOf(
            p[Keys.AI_MODEL],
            p[Keys.AI_FALLBACK_MODEL],
            p[Keys.DICTATION_MODEL],
            p[Keys.DICTATION_FALLBACK_MODEL],
            p[Keys.CLEANUP_MODEL],
            p[Keys.CLEANUP_FALLBACK_MODEL]
        ).any { !it.isNullOrBlank() && AiModelCatalog.isDeprecatedModelId(it) }

    internal fun migrateLegacyVoicePreferences(mutable: MutablePreferences): Boolean {
        if (!needsVoicePrefsMigration(mutable)) return false

        val rawVoiceMode = mutable[Keys.VOICE_MODE]
        if (!rawVoiceMode.isNullOrBlank()) {
            val normalizedMode = parseVoiceDictationMode(rawVoiceMode)
            if (rawVoiceMode != normalizedMode.name) {
                mutable[Keys.VOICE_MODE] = normalizedMode.name
            }
        }

        val hasExplicitAiProvider = mutable.contains(Keys.AI_PROVIDER)
        val aiProvider = parseEnumImpl(mutable[Keys.AI_PROVIDER], AiProviderType.LOCAL_RULES)
        val voiceEngine = parseEnumImpl(mutable[Keys.VOICE_ENGINE], VoiceEngineMode.AUTO_LOCAL_FIRST)
        val voiceEngineTier = parseEnumImpl(mutable[Keys.VOICE_ENGINE_TIER], VoiceEngineTierPreference.AUTO)
        val explicitSttPipelineMode = mutable[Keys.STT_PIPELINE_MODE]?.let {
            parseEnumOrNullImpl<com.tapwing.keyboard.stt.SttPipelineMode>(it)
        }
        val voiceAiPolish = mutable[Keys.VOICE_AI_POLISH] ?: true

        val hasExplicitDictationProvider = mutable.contains(Keys.DICTATION_PROVIDER)
        if (!hasExplicitDictationProvider && hasExplicitAiProvider) {
            mutable[Keys.DICTATION_PROVIDER] = resolveLegacyDictationProvider(null, aiProvider).name
        }

        val hasExplicitCleanupProvider = mutable.contains(Keys.CLEANUP_PROVIDER)
        val resolvedCleanupProvider = if (hasExplicitCleanupProvider) {
            resolveLegacyCleanupProvider(mutable[Keys.CLEANUP_PROVIDER], aiProvider)
        } else {
            resolveLegacyCleanupProvider(null, aiProvider)
        }
        if (!hasExplicitCleanupProvider && hasExplicitAiProvider) {
            mutable[Keys.CLEANUP_PROVIDER] = resolvedCleanupProvider.name
        }

        if (!mutable.contains(Keys.CLEANUP_MODEL)) {
            val legacyAiModel = mutable[Keys.AI_MODEL]
            if (!legacyAiModel.isNullOrBlank()) {
                mutable[Keys.CLEANUP_MODEL] = resolveLegacyCleanupModel(
                    explicitModel = null,
                    aiModel = legacyAiModel,
                    cleanupProvider = resolvedCleanupProvider
                )
            }
        }

        val resolvedProcessingMode = migrateVoiceProcessingMode(
            explicitRaw = mutable[Keys.VOICE_PROCESSING_MODE],
            voiceEngine = voiceEngine,
            voiceEngineTier = voiceEngineTier,
            cleanupProvider = resolvedCleanupProvider,
            voiceAiPolish = voiceAiPolish,
            sttPipelineMode = explicitSttPipelineMode
        )
        mutable[Keys.VOICE_PROCESSING_MODE] = resolvedProcessingMode.name
        // Two-Pass is the single canonical pipeline (#314).
        mutable[Keys.VOICE_TWO_PASS_PIPELINE_ENABLED] = true

        migrateDeprecatedModels(mutable)
        mutable[Keys.VOICE_PREFS_MIGRATION_VERSION] = CURRENT_VOICE_PREFS_MIGRATION_VERSION
        return true
    }

    private fun migrateDeprecatedModels(mutable: MutablePreferences) {
        val aiProv = parseEnumImpl(mutable[Keys.AI_PROVIDER], AiProviderType.LOCAL_RULES)
        val aiFallbackProv = parseEnumImpl(mutable[Keys.AI_FALLBACK_PROVIDER], AiProviderType.LOCAL_RULES)
        val dictProv = resolveLegacyDictationProvider(mutable[Keys.DICTATION_PROVIDER], aiProv)
        val dictFallbackProv = parseEnumImpl(mutable[Keys.DICTATION_FALLBACK_PROVIDER], AiProviderType.LOCAL_RULES)
        val cleanupProv = resolveLegacyCleanupProvider(mutable[Keys.CLEANUP_PROVIDER], aiProv)
        val cleanupFallbackProv = parseEnumImpl(mutable[Keys.CLEANUP_FALLBACK_PROVIDER], AiProviderType.LOCAL_RULES)

        fun migrateKey(key: Preferences.Key<String>, prov: AiProviderType, isAudio: Boolean) {
            val current = mutable[key] ?: return
            val migrated = AiModelCatalog.migrateDeprecatedModelId(prov, current, isAudio)
            if (migrated != current) {
                mutable[key] = migrated
            }
        }
        migrateKey(Keys.AI_MODEL, aiProv, isAudio = false)
        migrateKey(Keys.AI_FALLBACK_MODEL, aiFallbackProv, isAudio = false)
        migrateKey(Keys.DICTATION_MODEL, dictProv, isAudio = true)
        migrateKey(Keys.DICTATION_FALLBACK_MODEL, dictFallbackProv, isAudio = true)
        migrateKey(Keys.CLEANUP_MODEL, cleanupProv, isAudio = false)
        migrateKey(Keys.CLEANUP_FALLBACK_MODEL, cleanupFallbackProv, isAudio = false)
    }

    private fun migrateAndStripLegacyPersonalKeys(mutable: MutablePreferences) {
        val legacyJson = mutable[Keys.PERSONAL_PROFILE_JSON]
        val legacyName = mutable[Keys.SNIPPET_USER_NAME].orEmpty()
        val legacyEmail = mutable[Keys.SNIPPET_USER_EMAIL].orEmpty()
        profileStorage.migrateFromLegacyIfNeeded(
            legacyProfileJson = legacyJson,
            legacyUserName = legacyName,
            legacyUserEmail = legacyEmail
        )
        mutable.remove(Keys.PERSONAL_PROFILE_JSON)
        mutable.remove(Keys.SNIPPET_USER_NAME)
        mutable.remove(Keys.SNIPPET_USER_EMAIL)
    }

    companion object {
        internal const val CURRENT_VOICE_PREFS_MIGRATION_VERSION = 1
        internal const val CURRENT_DEFAULTS_MIGRATION_VERSION = 1

        @SuppressLint("StaticFieldLeak")
        @Volatile
        private var instance: TapwingPreferencesRepository? = null

        fun getInstance(context: Context): TapwingPreferencesRepository {
            val appCtx = context.applicationContext
            return instance ?: synchronized(this) {
                instance ?: TapwingPreferencesRepository(appCtx).also { instance = it }
            }
        }

        fun isUserUnlocked(context: Context): Boolean {
            val um = context.getSystemService(UserManager::class.java)
            return um?.isUserUnlocked ?: false
        }

        internal fun parseVoiceDictationMode(raw: String?): VoiceDictationMode =
            parseVoiceDictationModeImpl(raw)

        internal fun resolveLegacyDictationProvider(explicitRaw: String?, aiProvider: AiProviderType): AiProviderType =
            resolveLegacyDictationProviderImpl(explicitRaw, aiProvider)

        internal fun resolveLegacyCleanupProvider(explicitRaw: String?, aiProvider: AiProviderType): AiProviderType =
            resolveLegacyCleanupProviderImpl(explicitRaw, aiProvider)

        internal fun resolveLegacyCleanupModel(explicitModel: String?, aiModel: String?, cleanupProvider: AiProviderType): String =
            resolveLegacyCleanupModelImpl(explicitModel, aiModel, cleanupProvider)

        internal fun migrateVoiceProcessingMode(
            explicitRaw: String?,
            voiceEngine: VoiceEngineMode,
            voiceEngineTier: VoiceEngineTierPreference,
            cleanupProvider: AiProviderType,
            voiceAiPolish: Boolean,
            sttPipelineMode: com.tapwing.keyboard.stt.SttPipelineMode? = null
        ): VoiceProcessingMode = migrateVoiceProcessingModeImpl(
            explicitRaw, voiceEngine, voiceEngineTier, cleanupProvider, voiceAiPolish, sttPipelineMode
        )

        fun applyConsumerProcessingMode(prefs: TapwingPrefs, mode: VoiceProcessingMode): TapwingPrefs =
            applyConsumerProcessingModeImpl(prefs, mode)

        internal fun parseThemeMode(raw: String?, default: ThemeMode = ThemeMode.SLATE): ThemeMode =
            parseThemeModeImpl(raw, default)

        internal fun parseStringSet(raw: String?): Set<String> = parseStringSetImpl(raw)
    }
}
