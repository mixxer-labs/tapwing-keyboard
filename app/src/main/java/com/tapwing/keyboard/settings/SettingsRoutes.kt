// SPDX-License-Identifier: MIT

package com.tapwing.keyboard.settings

import android.content.Intent
import android.provider.Settings
import android.view.inputmethod.InputMethodManager
import com.tapwing.keyboard.ime.AutofillEnvironmentState
import com.tapwing.keyboard.ime.AutofillProviderInspector
import androidx.activity.BackEventCompat
import androidx.activity.compose.PredictiveBackHandler
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.ime
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.unit.IntOffset
import com.tapwing.keyboard.ui.theme.TapwingMotion
import com.tapwing.keyboard.ui.theme.pixelCanvasColor
import com.tapwing.keyboard.ui.theme.pixelCardColor
import kotlinx.coroutines.CancellationException
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.Badge
import androidx.compose.material.icons.rounded.BarChart
import androidx.compose.material.icons.rounded.Book
import androidx.compose.material.icons.rounded.DashboardCustomize
import androidx.compose.material.icons.rounded.Description
import androidx.compose.material.icons.rounded.Gesture
import androidx.compose.material.icons.rounded.ContentPaste
import androidx.compose.material.icons.rounded.EmojiEmotions
import androidx.compose.material.icons.rounded.ExpandLess
import androidx.compose.material.icons.rounded.ExpandMore
import androidx.compose.material.icons.rounded.Info
import androidx.compose.material.icons.rounded.Key
import androidx.compose.material.icons.rounded.Keyboard
import androidx.compose.material.icons.rounded.Language
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material.icons.rounded.Mic
import androidx.compose.material.icons.rounded.Palette
import androidx.compose.material.icons.rounded.Spellcheck
import androidx.compose.material.icons.rounded.Tune
import androidx.compose.material.icons.rounded.VisibilityOff
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LargeTopAppBar
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.MediumTopAppBar
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.material3.VerticalDivider
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.saveable.listSaver
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.tapwing.keyboard.BuildConfig
import androidx.compose.runtime.collectAsState
import androidx.compose.ui.res.stringResource
import com.tapwing.keyboard.R
import com.tapwing.keyboard.ai.AiModelCatalog
import com.tapwing.keyboard.ai.LocalModelCatalog
import com.tapwing.keyboard.ai.LocalModelManager
import com.tapwing.keyboard.data.AiProviderType
import com.tapwing.keyboard.data.AutoCorrectStrength
import com.tapwing.keyboard.data.DarkModePreference
import com.tapwing.keyboard.data.KeyboardLocales
import com.tapwing.keyboard.data.SecureKeyStorage
import com.tapwing.keyboard.data.TapwingPrefs
import com.tapwing.keyboard.data.ThemeMode
import com.tapwing.keyboard.data.TypingStats
import com.tapwing.keyboard.data.TypingStatsStore
import com.tapwing.keyboard.data.VoiceDictationMode
import com.tapwing.keyboard.data.VoiceEngineMode
import com.tapwing.keyboard.data.VoiceProcessingMode
import com.tapwing.keyboard.dictionary.AdaptiveDictionaryStore
import com.tapwing.keyboard.dictionary.OfflineDictionaryPackManager
import com.tapwing.keyboard.ui.keyboard.icon
import com.tapwing.keyboard.ui.keyboard.title
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

enum class SettingsRoute {
    HOME,
    LANGUAGES,
    PREFERENCES,
    APPEARANCE,
    CORRECTIONS,
    GLIDE_TYPING,
    VOICE,
    DICTIONARY,
    CLIPBOARD,
    EMOJI,
    QUICK_BAR,
    WRITING_TOOLS,
    API_KEYS,
    AUTOFILL,
    STATS,
    PRIVACY,
    LICENSES,
    ABOUT
}

/**
 * Material 3 window-width size classes for settings (Issue #356).
 *
 * Breakpoints follow Material 3: compact < 600dp, medium 600–839dp,
 * expanded >= 840dp. The adaptive-layout artifact that ships
 * `WindowSizeClass` is not a project dependency and adding one is outside
 * this issue's file list, so the breakpoint decision is kept as a pure
 * function here and fed with the real available width at runtime.
 */
internal enum class SettingsWindowSizeClass { COMPACT, MEDIUM, EXPANDED }

internal fun settingsWindowSizeClassForWidthDp(widthDp: Int): SettingsWindowSizeClass = when {
    widthDp >= 840 -> SettingsWindowSizeClass.EXPANDED
    widthDp >= 600 -> SettingsWindowSizeClass.MEDIUM
    else -> SettingsWindowSizeClass.COMPACT
}

/** Two-pane (list + detail) from medium (sw >= 600dp) upwards. */
internal fun isTwoPaneSettingsLayout(widthDp: Int): Boolean =
    settingsWindowSizeClassForWidthDp(widthDp) != SettingsWindowSizeClass.COMPACT


internal fun SettingsRoute.label(): Int = when (this) {
    SettingsRoute.HOME -> R.string.settings_title
    SettingsRoute.LANGUAGES -> R.string.nav_languages_short
    SettingsRoute.PREFERENCES -> R.string.nav_preferences
    SettingsRoute.APPEARANCE -> R.string.nav_theme_short
    SettingsRoute.CORRECTIONS -> R.string.nav_text_correction
    SettingsRoute.GLIDE_TYPING -> R.string.nav_glide_typing
    SettingsRoute.VOICE -> R.string.nav_voice_typing
    SettingsRoute.DICTIONARY -> R.string.nav_dictionary_short
    SettingsRoute.CLIPBOARD -> R.string.nav_clipboard_short
    SettingsRoute.EMOJI -> R.string.nav_emojis_short
    SettingsRoute.QUICK_BAR -> R.string.nav_quick_bar
    SettingsRoute.WRITING_TOOLS -> R.string.nav_writing_tools
    SettingsRoute.API_KEYS -> R.string.nav_api_keys
    SettingsRoute.AUTOFILL -> R.string.nav_autofill
    SettingsRoute.STATS -> R.string.nav_typing_stats
    SettingsRoute.PRIVACY -> R.string.nav_privacy
    SettingsRoute.LICENSES -> R.string.nav_licenses
    SettingsRoute.ABOUT -> R.string.nav_about
}
internal fun SettingsRoute.icon(): ImageVector = when (this) {
    SettingsRoute.HOME -> Icons.Rounded.Keyboard
    SettingsRoute.LANGUAGES -> Icons.Rounded.Language
    SettingsRoute.PREFERENCES -> Icons.Rounded.Tune
    SettingsRoute.APPEARANCE -> Icons.Rounded.Palette
    SettingsRoute.CORRECTIONS -> Icons.Rounded.Spellcheck
    SettingsRoute.GLIDE_TYPING -> Icons.Rounded.Gesture
    SettingsRoute.VOICE -> Icons.Rounded.Mic
    SettingsRoute.DICTIONARY -> Icons.Rounded.Book
    SettingsRoute.CLIPBOARD -> Icons.Rounded.ContentPaste
    SettingsRoute.EMOJI -> Icons.Rounded.EmojiEmotions
    SettingsRoute.QUICK_BAR -> Icons.Rounded.DashboardCustomize
    SettingsRoute.WRITING_TOOLS -> Icons.Rounded.AutoAwesome
    SettingsRoute.API_KEYS -> Icons.Rounded.Key
    SettingsRoute.AUTOFILL -> Icons.Rounded.Badge
    SettingsRoute.STATS -> Icons.Rounded.BarChart
    SettingsRoute.PRIVACY -> Icons.Rounded.Lock
    SettingsRoute.LICENSES -> Icons.Rounded.Description
    SettingsRoute.ABOUT -> Icons.Rounded.Info
}
@Composable
internal fun SettingsRoute.iconTint(): Color {
    val scheme = MaterialTheme.colorScheme
    return when (this) {
        SettingsRoute.LANGUAGES, SettingsRoute.PREFERENCES, SettingsRoute.APPEARANCE -> scheme.primary
        SettingsRoute.CORRECTIONS, SettingsRoute.GLIDE_TYPING, SettingsRoute.VOICE, SettingsRoute.DICTIONARY -> scheme.tertiary
        SettingsRoute.CLIPBOARD, SettingsRoute.EMOJI, SettingsRoute.QUICK_BAR -> scheme.secondary
        SettingsRoute.WRITING_TOOLS, SettingsRoute.API_KEYS -> scheme.primary
        SettingsRoute.AUTOFILL -> scheme.tertiary
        SettingsRoute.STATS, SettingsRoute.PRIVACY, SettingsRoute.LICENSES, SettingsRoute.ABOUT, SettingsRoute.HOME -> scheme.secondary
    }
}
internal fun themePreviewAccent(mode: ThemeMode, fallback: Color): Color = when (mode) {
    ThemeMode.SLATE -> Color(0xFFB0BEE6)
    ThemeMode.EXPRESSIVE_LAVENDER -> Color(0xFF6750A4)
    ThemeMode.DYNAMIC -> fallback
    ThemeMode.COBALT -> Color(0xFF1A73E8)
    ThemeMode.AMOLED_DARK -> Color(0xFF2B2B33)
}
@Composable
internal fun SettingsRoute.liveSummary(
    prefs: TapwingPrefs,
    stats: TypingStats,
    hasAutofillProvider: Boolean
): String = when (this) {
    SettingsRoute.LANGUAGES -> {
        val active = KeyboardLocales.specFor(prefs.activeLocale).nativeLabel.substringBefore(" ")
        val count = prefs.enabledLocales.size
        if (count > 1) "$active · +${count - 1}" else active
    }
    SettingsRoute.PREFERENCES -> {
        val haptic = stringResource(if (prefs.hapticFeedback) R.string.summary_haptics_on else R.string.summary_haptics_off)
        "${prefs.keyboardScalePercent}% · $haptic"
    }
    SettingsRoute.APPEARANCE -> {
        val preset = AppearancePreset.fromPrefs(prefs)
        val presetName = stringResource(preset.labelRes())
        if (!preset.supportsDarkModeSwitch || preset == AppearancePreset.LIQUID_GLASS || preset == AppearancePreset.HIGH_CONTRAST) {
            presetName
        } else {
            val mode = when (prefs.darkMode) {
                DarkModePreference.SYSTEM -> stringResource(R.string.summary_mode_auto)
                DarkModePreference.LIGHT -> stringResource(R.string.appearance_dark_light)
                DarkModePreference.DARK -> stringResource(R.string.appearance_dark_dark)
            }
            "$presetName · $mode"
        }
    }
    SettingsRoute.CORRECTIONS -> {
        when (prefs.autoCorrectStrength) {
            AutoCorrectStrength.OFF -> stringResource(R.string.summary_autocorrect_off)
            AutoCorrectStrength.CONSERVATIVE -> stringResource(R.string.summary_autocorrect_conservative)
            AutoCorrectStrength.NORMAL -> stringResource(R.string.summary_autocorrect_normal)
        }
    }
    SettingsRoute.GLIDE_TYPING -> {
        stringResource(if (prefs.glideTypingEnabled) R.string.summary_glide_on else R.string.summary_glide_off)
    }
    SettingsRoute.VOICE -> {
        val processingLabel = when (prefs.voiceProcessingMode) {
            VoiceProcessingMode.AUTOMATIC -> stringResource(R.string.voice_proc_auto_title)
            VoiceProcessingMode.OFFLINE_ONLY -> stringResource(R.string.voice_proc_offline_title)
            VoiceProcessingMode.BEST_QUALITY -> stringResource(R.string.voice_proc_best_title)
        }
        val styleLabel = when (prefs.voiceMode) {
            VoiceDictationMode.NATURAL_CLEANUP -> stringResource(R.string.voice_mode_natural_title)
            VoiceDictationMode.VERBATIM -> stringResource(R.string.voice_mode_verbatim_title)
            VoiceDictationMode.CONCISE -> stringResource(R.string.voice_mode_concise_title)
        }
        "$processingLabel · $styleLabel"
    }
    SettingsRoute.DICTIONARY -> {
        stringResource(if (prefs.learningEnabled) R.string.summary_dict_adaptive else R.string.summary_dict_personal)
    }
    SettingsRoute.CLIPBOARD -> {
        stringResource(if (prefs.clipboardEnabled) R.string.summary_clipboard_on else R.string.summary_clipboard_off)
    }
    SettingsRoute.EMOJI -> {
        if (prefs.candidateEmojiSuggestions) {
            stringResource(R.string.summary_emoji_on_fmt, prefs.emojiScale)
        } else {
            stringResource(R.string.summary_emoji_size_fmt, prefs.emojiScale)
        }
    }
    SettingsRoute.QUICK_BAR -> {
        stringResource(R.string.summary_quickbar_fmt, prefs.quickBarActions.size)
    }
    SettingsRoute.WRITING_TOOLS -> {
        if (!prefs.aiWritingToolsEnabled) {
            stringResource(R.string.basics_off)
        } else {
            when (prefs.aiProvider) {
                AiProviderType.LOCAL_LLM -> {
                    val spec = LocalModelCatalog.findById(prefs.selectedLlmModelId)
                    val label = spec?.shortEngineLabel ?: "Local AI"
                    stringResource(R.string.summary_local_ai_fmt, label)
                }
                AiProviderType.LOCAL_RULES -> stringResource(R.string.wa_mode_instant)
                AiProviderType.GEMINI_NANO -> "Gemini Nano"
                else -> stringResource(R.string.summary_cloud_fmt, prefs.aiProvider.localizedLabel())
            }
        }
    }
    SettingsRoute.API_KEYS -> {
        stringResource(R.string.summary_apikeys)
    }
    SettingsRoute.AUTOFILL -> {
        val count = prefs.personalProfile.filledFieldCount
        when {
            count > 0 && prefs.smartFillEnabled -> stringResource(R.string.summary_autofill_profile_fmt, count)
            prefs.smartFillEnabled && prefs.smartProfileAutoLearn -> stringResource(R.string.summary_autofill_autodetect)
            hasAutofillProvider && prefs.inlineAutofillEnabled -> stringResource(R.string.summary_autofill_pwman)
            else -> stringResource(R.string.summary_autofill_setup)
        }
    }
    SettingsRoute.STATS -> {
        if (stats.estimatedWpm > 0) {
            stringResource(R.string.summary_stats_wpm_fmt, stats.estimatedWpm, stats.wordsTyped)
        } else {
            stringResource(R.string.summary_stats_default)
        }
    }
    SettingsRoute.PRIVACY -> {
        val cloudCount = prefs.consentedCloudProviders.size
        val base = if (cloudCount == 0) {
            stringResource(R.string.summary_privacy_offline)
        } else {
            stringResource(R.string.summary_privacy_cloud_fmt, cloudCount)
        }
        if (prefs.incognitoMode) {
            "${stringResource(R.string.summary_incognito_active)} · $base"
        } else {
            base
        }
    }
    SettingsRoute.LICENSES -> stringResource(R.string.summary_licenses)
    SettingsRoute.ABOUT -> "Version ${BuildConfig.VERSION_NAME} · Tapwing"
    SettingsRoute.HOME -> ""
}
