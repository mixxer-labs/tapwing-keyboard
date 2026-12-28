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
fun TapwingSettingsApp(
    prefs: TapwingPrefs,
    secureKeyStorage: SecureKeyStorage,
    dictionaryStore: AdaptiveDictionaryStore,
    modelManager: LocalModelManager,
    packManager: OfflineDictionaryPackManager,
    statsStore: TypingStatsStore,
    initialRoute: SettingsRoute = SettingsRoute.HOME,
    onUpdatePrefs: ((TapwingPrefs) -> TapwingPrefs) -> Unit
) {
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    val focusManager = LocalFocusManager.current
    var backStack by rememberSaveable(stateSaver = listSaver(
        save = { stack: List<SettingsRoute> -> stack.map { it.name } },
        restore = { saved ->
            val restored = saved.mapNotNull { name ->
                runCatching { SettingsRoute.valueOf(name) }.getOrNull()
            }
            if (restored.isEmpty()) listOf(initialRoute) else restored
        }
    )) { mutableStateOf(listOf(initialRoute)) }
    LaunchedEffect(initialRoute) {
        if (initialRoute != SettingsRoute.HOME && backStack.lastOrNull() != initialRoute) {
            backStack = listOf(SettingsRoute.HOME, initialRoute)
        }
    }
    val stateHolder = rememberSaveableStateHolder()
    val route = backStack.last()
    val density = LocalDensity.current
    val imeVisible = WindowInsets.ime.getBottom(density) > 0
    var navigatingBack by remember { mutableStateOf(false) }
    var searchQuery by rememberSaveable { mutableStateOf("") }
    var testInputText by remember { mutableStateOf("") }
    var dictRevision by remember { mutableIntStateOf(0) }

    var imeEnabled by remember { mutableStateOf(false) }
    var imeSelected by remember { mutableStateOf(false) }
    var autofillEnv by remember {
        mutableStateOf(AutofillProviderInspector.inspect(context))
    }
    val hasAutofillProvider = autofillEnv.hasActiveProvider

    fun navigateTo(target: SettingsRoute) {
        if (route != target) {
            navigatingBack = false
            backStack = backStack + target
        }
    }

    fun navigateBack() {
        if (backStack.size > 1) {
            navigatingBack = true
            backStack = backStack.dropLast(1)
        } else if (searchQuery.isNotEmpty()) {
            focusManager.clearFocus()
            searchQuery = ""
        }
    }

    val backAnim = remember { Animatable(0f) }
    var backSwipeEdge by remember { mutableIntStateOf(BackEventCompat.EDGE_LEFT) }

    PredictiveBackHandler(
        enabled = !imeVisible && (backStack.size > 1 || searchQuery.isNotEmpty())
    ) { progressFlow ->
        try {
            progressFlow.collect { backEvent ->
                backSwipeEdge = backEvent.swipeEdge
                backAnim.snapTo(backEvent.progress)
            }
            backAnim.snapTo(0f)
            navigateBack()
        } catch (_: CancellationException) {
            backAnim.animateTo(
                targetValue = 0f,
                animationSpec = androidx.compose.animation.core.spring(
                    dampingRatio = 0.8f,
                    stiffness = 450f
                )
            )
        }
    }

    fun refreshImeStatus() {
        val imm = context.getSystemService(InputMethodManager::class.java)
        val pkg = context.packageName
        imeEnabled = imm?.enabledInputMethodList?.any { it.packageName == pkg } == true
        val defaultIme = Settings.Secure.getString(
            context.contentResolver,
            Settings.Secure.DEFAULT_INPUT_METHOD
        ).orEmpty()
        imeSelected = defaultIme.startsWith("$pkg/")
        autofillEnv = AutofillProviderInspector.inspect(context)
    }

    val ioScope = rememberCoroutineScope()

    DisposableEffect(lifecycleOwner) {
        refreshImeStatus()
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) {
                refreshImeStatus()
                ioScope.launch(Dispatchers.IO) {
                    dictionaryStore.reloadIfModifiedOnDisk()
                    statsStore.reloadIfModifiedOnDisk()
                    packManager.refreshStates()
                    withContext(Dispatchers.Main) {
                        dictRevision++
                    }
                }
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    val liveStats by statsStore.stats.collectAsState()
    Surface(
        modifier = Modifier.fillMaxSize(),
        color = pixelCanvasColor()
    ) {
        BoxWithConstraints(Modifier.fillMaxSize()) {
            // Issue #356: two-pane (list + detail) from sw >= 600dp (Material 3
            // medium). Onboarding stays full-screen single-pane on every size.
            val useTwoPaneSettings = prefs.initialOnboardingCompleted &&
                isTwoPaneSettingsLayout(maxWidth.value.toInt())
            Box(Modifier.fillMaxSize().navigationBarsPadding().imePadding()) {
                if (useTwoPaneSettings) {
                    Row(Modifier.fillMaxSize()) {
                        Box(Modifier.width(320.dp).fillMaxHeight()) {
                            HomeSettingsScreen(
                                prefs = prefs,
                                stats = liveStats,
                                imeEnabled = imeEnabled,
                                imeSelected = imeSelected,
                                hasAutofillProvider = hasAutofillProvider,
                                searchQuery = searchQuery,
                                onSearchQueryChange = { searchQuery = it },
                                testInputText = testInputText,
                                onTestInputChange = { testInputText = it },
                                onOpenImeSystemSettings = {
                                    context.startActivity(Intent(Settings.ACTION_INPUT_METHOD_SETTINGS))
                                },
                                onShowImePicker = {
                                    val imm = context.getSystemService(InputMethodManager::class.java)
                                    imm?.showInputMethodPicker()
                                },
                                onNavigate = { navigateTo(it) }
                            )
                        }
                        VerticalDivider()
                        Box(Modifier.weight(1f).fillMaxHeight()) {
                            if (route == SettingsRoute.HOME) {
                                Box(
                                    modifier = Modifier
                                        .fillMaxSize()
                                        .statusBarsPadding()
                                        .padding(24.dp),
                                    contentAlignment = Alignment.Center
                                ) {
                                    Column(
                                        horizontalAlignment = Alignment.CenterHorizontally,
                                        verticalArrangement = Arrangement.spacedBy(10.dp)
                                    ) {
                                        Icon(
                                            imageVector = Icons.Rounded.Keyboard,
                                            contentDescription = null,
                                            tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                            modifier = Modifier.size(48.dp)
                                        )
                                        Text(
                                            text = stringResource(R.string.app_name),
                                            style = MaterialTheme.typography.titleMedium,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant
                                        )
                                    }
                                }
                            } else {
                                stateHolder.SaveableStateProvider(route.name) {
                                    SettingsDetailScreen(
                                        activeRoute = route,
                                        prefs = prefs,
                                        secureKeyStorage = secureKeyStorage,
                                        dictionaryStore = dictionaryStore,
                                        modelManager = modelManager,
                                        packManager = packManager,
                                        statsStore = statsStore,
                                        liveStats = liveStats,
                                        hasAutofillProvider = hasAutofillProvider,
                                        autofillEnv = autofillEnv,
                                        dictRevision = dictRevision,
                                        onDictionaryChanged = { dictRevision++ },
                                        onBack = { navigateBack() },
                                        onNavigate = { navigateTo(it) },
                                        onOpenImeSystemSettings = {
                                            context.startActivity(Intent(Settings.ACTION_INPUT_METHOD_SETTINGS))
                                        },
                                        onShowImePicker = {
                                            val imm = context.getSystemService(InputMethodManager::class.java)
                                            imm?.showInputMethodPicker()
                                        },
                                        onRestartOnboarding = {
                                            onUpdatePrefs { it.copy(initialOnboardingCompleted = false) }
                                            backStack = listOf(SettingsRoute.HOME)
                                        },
                                        onUpdatePrefs = onUpdatePrefs
                                    )
                                }
                            }
                        }
                    }
                } else {
            AnimatedContent(
                modifier = Modifier
                    .fillMaxSize()
                    .graphicsLayer {
                        val p = backAnim.value
                        if (p > 0f) {
                            val s = 1f - p * 0.08f
                            scaleX = s
                            scaleY = s
                            val dir = if (backSwipeEdge == BackEventCompat.EDGE_LEFT) 1f else -1f
                            translationX = dir * p * size.width * 0.05f
                            shape = RoundedCornerShape((p * 28f).dp)
                            clip = true
                        }
                    },
                targetState = route,
                transitionSpec = {
                    val direction = if (navigatingBack) -1 else 1
                    val spatialOffset = TapwingMotion.defaultSpatial<IntOffset>()
                    val spatialScale = TapwingMotion.defaultSpatial<Float>()
                    val effectsFade = TapwingMotion.fastEffects<Float>()
                    (slideInHorizontally(spatialOffset) { direction * it / 6 } +
                        scaleIn(initialScale = 0.96f, animationSpec = spatialScale) +
                        fadeIn(effectsFade)) togetherWith
                        (slideOutHorizontally(spatialOffset) { -direction * it / 10 } +
                            scaleOut(targetScale = 0.96f, animationSpec = spatialScale) +
                            fadeOut(effectsFade))
                },
                label = "settingsNavigation"
            ) { activeRoute ->
                stateHolder.SaveableStateProvider(activeRoute.name) {
                    if (activeRoute == SettingsRoute.HOME && !prefs.initialOnboardingCompleted) {
                        OnboardingWizardScreen(
                            prefs = prefs,
                            imeEnabled = imeEnabled,
                            imeSelected = imeSelected,
                            modelManager = modelManager,
                            onOpenImeSystemSettings = {
                                context.startActivity(Intent(Settings.ACTION_INPUT_METHOD_SETTINGS))
                            },
                            onShowImePicker = {
                                val imm = context.getSystemService(InputMethodManager::class.java)
                                imm?.showInputMethodPicker()
                            },
                            onUpdatePrefs = onUpdatePrefs,
                            onOpenDictionaryImport = {
                                onUpdatePrefs { it.copy(initialOnboardingCompleted = true) }
                                navigateTo(SettingsRoute.DICTIONARY)
                            },
                            onFinish = {
                                onUpdatePrefs { it.copy(initialOnboardingCompleted = true) }
                            }
                        )
                    } else if (activeRoute == SettingsRoute.HOME) {
                        HomeSettingsScreen(
                            prefs = prefs,
                            stats = liveStats,
                            imeEnabled = imeEnabled,
                            imeSelected = imeSelected,
                            hasAutofillProvider = hasAutofillProvider,
                            searchQuery = searchQuery,
                            onSearchQueryChange = { searchQuery = it },
                            testInputText = testInputText,
                            onTestInputChange = { testInputText = it },
                            onOpenImeSystemSettings = {
                                context.startActivity(Intent(Settings.ACTION_INPUT_METHOD_SETTINGS))
                            },
                            onShowImePicker = {
                                val imm = context.getSystemService(InputMethodManager::class.java)
                                imm?.showInputMethodPicker()
                            },
                            onNavigate = { navigateTo(it) }
                        )
                    } else {
                        SettingsDetailScreen(
                            activeRoute = activeRoute,
                            prefs = prefs,
                            secureKeyStorage = secureKeyStorage,
                            dictionaryStore = dictionaryStore,
                            modelManager = modelManager,
                            packManager = packManager,
                            statsStore = statsStore,
                            liveStats = liveStats,
                            hasAutofillProvider = hasAutofillProvider,
                            autofillEnv = autofillEnv,
                            dictRevision = dictRevision,
                            onDictionaryChanged = { dictRevision++ },
                            onBack = { navigateBack() },
                            onNavigate = { navigateTo(it) },
                            onOpenImeSystemSettings = {
                                context.startActivity(Intent(Settings.ACTION_INPUT_METHOD_SETTINGS))
                            },
                            onShowImePicker = {
                                val imm = context.getSystemService(InputMethodManager::class.java)
                                imm?.showInputMethodPicker()
                            },
                            onRestartOnboarding = {
                                onUpdatePrefs { it.copy(initialOnboardingCompleted = false) }
                                backStack = listOf(SettingsRoute.HOME)
                            },
                            onUpdatePrefs = onUpdatePrefs
                        )
                    }
                }
            }
                }
            }
        }
    }
}
