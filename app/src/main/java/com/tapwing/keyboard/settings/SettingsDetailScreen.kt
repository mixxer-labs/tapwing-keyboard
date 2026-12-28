// SPDX-License-Identifier: GPL-3.0-or-later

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

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun SettingsDetailScreen(
    activeRoute: SettingsRoute,
    prefs: TapwingPrefs,
    secureKeyStorage: SecureKeyStorage,
    dictionaryStore: AdaptiveDictionaryStore,
    modelManager: LocalModelManager,
    packManager: OfflineDictionaryPackManager,
    statsStore: TypingStatsStore,
    liveStats: TypingStats,
    hasAutofillProvider: Boolean,
    autofillEnv: AutofillEnvironmentState,
    dictRevision: Int,
    onDictionaryChanged: () -> Unit,
    onBack: () -> Unit,
    onNavigate: (SettingsRoute) -> Unit,
    onOpenImeSystemSettings: () -> Unit,
    onShowImePicker: () -> Unit,
    onRestartOnboarding: () -> Unit,
    onUpdatePrefs: ((TapwingPrefs) -> TapwingPrefs) -> Unit
) {
    val subScrollBehavior = TopAppBarDefaults.exitUntilCollapsedScrollBehavior()
    Scaffold(
        modifier = Modifier
            .fillMaxSize()
            .nestedScroll(subScrollBehavior.nestedScrollConnection),
        containerColor = pixelCanvasColor(),
        contentWindowInsets = WindowInsets(0, 0, 0, 0),
        topBar = {
            SettingsHeader(
                route = activeRoute,
                scrollBehavior = subScrollBehavior,
                onBack = onBack
            )
        }
    ) { innerPadding ->
        Box(
            modifier = Modifier
                .fillMaxSize()
                .padding(top = innerPadding.calculateTopPadding())
        ) {
            when (activeRoute) {
                SettingsRoute.PREFERENCES -> PreferencesScreen(
                    prefs = prefs,
                    onOpenQuickBar = { onNavigate(SettingsRoute.QUICK_BAR) },
                    onUpdatePrefs = onUpdatePrefs
                )
                SettingsRoute.APPEARANCE -> AppearanceScreen(prefs, onUpdatePrefs)
                SettingsRoute.GLIDE_TYPING -> GlideTypingScreen(prefs, onUpdatePrefs)
                SettingsRoute.QUICK_BAR -> QuickBarSettingsScreen(prefs, onUpdatePrefs)
                SettingsRoute.AUTOFILL -> AutofillSettingsScreen(
                    prefs = prefs,
                    hasAutofillProvider = hasAutofillProvider,
                    autofillEnv = autofillEnv,
                    dictionaryStore = dictionaryStore,
                    onUpdatePrefs = onUpdatePrefs
                )
                SettingsRoute.LANGUAGES -> LanguagesScreen(
                    prefs = prefs,
                    onOpenImeSystemSettings = onOpenImeSystemSettings,
                    onShowImePicker = onShowImePicker,
                    onUpdatePrefs = onUpdatePrefs
                )
                SettingsRoute.DICTIONARY -> DictionaryLearningScreen(
                    prefs = prefs,
                    dictionaryStore = dictionaryStore,
                    packManager = packManager,
                    externalRevision = dictRevision,
                    onDictionaryChanged = onDictionaryChanged,
                    onUpdatePrefs = onUpdatePrefs
                )
                SettingsRoute.CORRECTIONS -> CorrectionsScreen(
                    prefs = prefs,
                    onOpenQuickBar = { onNavigate(SettingsRoute.QUICK_BAR) },
                    onUpdatePrefs = onUpdatePrefs
                )
                SettingsRoute.VOICE -> VoiceSettingsScreen(
                    prefs = prefs,
                    modelManager = modelManager,
                    secureKeyStorage = secureKeyStorage,
                    onOpenWritingTools = { onNavigate(SettingsRoute.WRITING_TOOLS) },
                    onOpenApiKeys = { onNavigate(SettingsRoute.API_KEYS) },
                    onOpenLanguages = { onNavigate(SettingsRoute.LANGUAGES) },
                    onOpenDictionary = { onNavigate(SettingsRoute.DICTIONARY) },
                    onUpdatePrefs = onUpdatePrefs
                )
                SettingsRoute.WRITING_TOOLS -> WritingToolsSettingsScreen(
                    prefs = prefs,
                    secureKeyStorage = secureKeyStorage,
                    modelManager = modelManager,
                    onOpenApiKeys = { onNavigate(SettingsRoute.API_KEYS) },
                    onUpdatePrefs = onUpdatePrefs
                )
                SettingsRoute.API_KEYS -> ApiKeysVaultScreen(
                    prefs = prefs,
                    secureKeyStorage = secureKeyStorage,
                    onUpdatePrefs = onUpdatePrefs
                )
                SettingsRoute.CLIPBOARD -> ClipboardSettingsScreen(prefs, onUpdatePrefs)
                SettingsRoute.EMOJI -> EmojiSettingsScreen(prefs, onUpdatePrefs)
                SettingsRoute.STATS -> TypingStatsScreen(
                    stats = liveStats,
                    onReset = { statsStore.reset() }
                )
                SettingsRoute.PRIVACY -> PrivacySettingsScreen(
                    prefs = prefs,
                    secureKeyStorage = secureKeyStorage,
                    dictionaryStore = dictionaryStore,
                    statsStore = statsStore,
                    onUpdatePrefs = onUpdatePrefs,
                    onOpenDictionary = { onNavigate(SettingsRoute.DICTIONARY) },
                    onOpenLicenses = { onNavigate(SettingsRoute.LICENSES) }
                )
                SettingsRoute.LICENSES -> LicensesScreen()
                SettingsRoute.ABOUT -> AboutSettingsScreen(
                    onOpenImeSystemSettings = onOpenImeSystemSettings,
                    onShowImePicker = onShowImePicker,
                    onRestartOnboarding = onRestartOnboarding,
                    onOpenPrivacy = { onNavigate(SettingsRoute.PRIVACY) },
                    onOpenLicenses = { onNavigate(SettingsRoute.LICENSES) }
                )
                SettingsRoute.HOME -> Unit
            }
        }
    }
}
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun SettingsHeader(
    route: SettingsRoute,
    scrollBehavior: androidx.compose.material3.TopAppBarScrollBehavior,
    onBack: () -> Unit
) {
    val backInteraction = remember { MutableInteractionSource() }
    val canvasColor = pixelCanvasColor()
    MediumTopAppBar(
        colors = TopAppBarDefaults.topAppBarColors(
            containerColor = canvasColor,
            scrolledContainerColor = MaterialTheme.colorScheme.surfaceContainerHigh
        ),
        scrollBehavior = scrollBehavior,
        title = {
            Text(
                text = stringResource(route.label()),
                fontWeight = FontWeight.Bold,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        },
        navigationIcon = {
            Surface(
                shape = CircleShape,
                color = pixelCardColor(),
                modifier = Modifier
                    .padding(start = 8.dp)
                    .size(40.dp)
                    .springPressScale(backInteraction, pressedScale = 0.90f)
                    .clip(CircleShape)
                    .clickable(
                        interactionSource = backInteraction,
                        indication = androidx.compose.material3.ripple(),
                        onClick = onBack
                    )
            ) {
                Box(contentAlignment = Alignment.Center) {
                    Icon(
                        imageVector = Icons.AutoMirrored.Rounded.ArrowBack,
                        contentDescription = stringResource(R.string.cd_back),
                        tint = MaterialTheme.colorScheme.onSurface,
                        modifier = Modifier.size(20.dp)
                    )
                }
            }
        },
        windowInsets = TopAppBarDefaults.windowInsets
    )
}
