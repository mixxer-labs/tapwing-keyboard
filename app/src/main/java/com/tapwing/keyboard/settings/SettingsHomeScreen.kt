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
internal fun HomeSettingsScreen(
    prefs: TapwingPrefs,
    stats: TypingStats,
    imeEnabled: Boolean,
    imeSelected: Boolean,
    hasAutofillProvider: Boolean,
    searchQuery: String,
    onSearchQueryChange: (String) -> Unit,
    testInputText: String,
    onTestInputChange: (String) -> Unit,
    onOpenImeSystemSettings: () -> Unit,
    onShowImePicker: () -> Unit,
    onNavigate: (SettingsRoute) -> Unit
) {
    val resources = LocalResources.current
    val search = searchQuery.trim()
    val searchMatches = remember(search, prefs.appUiLocale, resources) {
        if (search.isEmpty()) emptyList()
        else SettingsCatalog.search(search) { r -> resources.getString(r.label()) }
    }
    var showMoreSettings by rememberSaveable { mutableStateOf(false) }
    val scrollBehavior = TopAppBarDefaults.exitUntilCollapsedScrollBehavior()
    val canvasColor = pixelCanvasColor()

    Scaffold(
        modifier = Modifier
            .fillMaxSize()
            .nestedScroll(scrollBehavior.nestedScrollConnection),
        containerColor = canvasColor,
        contentWindowInsets = WindowInsets(0, 0, 0, 0),
        topBar = {
            LargeTopAppBar(
                colors = TopAppBarDefaults.topAppBarColors(
                    containerColor = canvasColor,
                    scrolledContainerColor = MaterialTheme.colorScheme.surfaceContainerHigh
                ),
                scrollBehavior = scrollBehavior,
                windowInsets = TopAppBarDefaults.windowInsets,
                title = {
                    Text(
                        text = stringResource(R.string.settings_title),
                        fontWeight = FontWeight.Bold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                },
                actions = {
                    Surface(
                        shape = CircleShape,
                        color = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.85f),
                        modifier = Modifier.padding(end = 12.dp)
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.Keyboard,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.onPrimaryContainer,
                                modifier = Modifier.size(15.dp)
                            )
                            Text(
                                text = "Tapwing",
                                style = MaterialTheme.typography.labelMedium,
                                fontWeight = FontWeight.SemiBold,
                                color = MaterialTheme.colorScheme.onPrimaryContainer
                            )
                        }
                    }
                }
            )
        }
    ) { innerPadding ->
        LazyColumn(
            modifier = Modifier
                .fillMaxSize()
                .padding(horizontal = 16.dp),
            contentPadding = PaddingValues(
                top = innerPadding.calculateTopPadding() + 6.dp,
                bottom = 32.dp
            ),
            verticalArrangement = Arrangement.spacedBy(20.dp)
        ) {
            item(key = "search_bar") {
                AppleSearchPill(
                    query = searchQuery,
                    onQueryChange = onSearchQueryChange,
                    placeholder = stringResource(R.string.settings_search_placeholder)
                )
            }

            if (search.isNotEmpty()) {
                item(key = "search_results") {
                    if (searchMatches.isEmpty()) {
                        AppleSectionFooter(stringResource(R.string.settings_no_results))
                    } else {
                        Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                            searchMatches.forEachIndexed { index, target ->
                                ExpressiveNavCard(
                                    icon = target.icon(),
                                    iconTint = target.iconTint(),
                                    title = stringResource(target.label()),
                                    subtitle = target.liveSummary(prefs, stats, hasAutofillProvider),
                                    shape = expressiveItemShape(index, searchMatches.size),
                                    swatchColor = if (target == SettingsRoute.APPEARANCE) {
                                        themePreviewAccent(prefs.themeMode, MaterialTheme.colorScheme.primary)
                                    } else null,
                                    onClick = { onNavigate(target) }
                                )
                            }
                        }
                    }
                }
            } else {
                // Setup Hero Card (when not enabled/active) OR Live Keyboard Test Pill (when ready)
                item(key = "setup_or_test") {
                    AnimatedContent(
                        targetState = imeEnabled to imeSelected,
                        transitionSpec = {
                            (fadeIn(TapwingMotion.fastEffects()) +
                                scaleIn(initialScale = 0.97f, animationSpec = TapwingMotion.defaultSpatial())) togetherWith
                                fadeOut(TapwingMotion.fastEffects())
                        },
                        label = "setupStatus"
                    ) { (enabled, selected) ->
                        if (enabled && selected) {
                            Surface(
                                shape = RoundedCornerShape(24.dp),
                                color = pixelCardColor(),
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                AppleInlineField(
                                    value = testInputText,
                                    onValueChange = onTestInputChange,
                                    placeholder = stringResource(R.string.settings_test_placeholder),
                                    leadingIcon = Icons.Rounded.Keyboard,
                                    containerAlpha = 0f,
                                    fieldHeight = 56.dp
                                )
                            }
                        } else {
                            Surface(
                                color = MaterialTheme.colorScheme.primaryContainer,
                                shape = RoundedCornerShape(28.dp),
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                val currentStep = if (!enabled) 1 else 2
                                val ctaInteraction = remember { MutableInteractionSource() }
                                Column(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(20.dp),
                                    verticalArrangement = Arrangement.spacedBy(12.dp)
                                ) {
                                    Row(
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                                    ) {
                                        Box(
                                            modifier = Modifier
                                                .size(40.dp)
                                                .clip(CircleShape)
                                                .background(MaterialTheme.colorScheme.primary.copy(alpha = 0.16f)),
                                            contentAlignment = Alignment.Center
                                        ) {
                                            Icon(
                                                imageVector = Icons.Rounded.Keyboard,
                                                contentDescription = null,
                                                tint = MaterialTheme.colorScheme.onPrimaryContainer,
                                                modifier = Modifier.size(21.dp)
                                            )
                                        }
                                        Column(modifier = Modifier.weight(1f)) {
                                            Text(
                                                text = stringResource(R.string.settings_setup_title),
                                                style = MaterialTheme.typography.titleMedium,
                                                fontWeight = FontWeight.SemiBold,
                                                color = MaterialTheme.colorScheme.onPrimaryContainer
                                            )
                                            val stepAction = stringResource(if (currentStep == 1) R.string.setup_step_enable else R.string.setup_step_select)
                                            Text(
                                                text = stringResource(R.string.setup_step_fmt, currentStep, stepAction),
                                                style = MaterialTheme.typography.labelMedium,
                                                color = MaterialTheme.colorScheme.onPrimaryContainer.copy(alpha = 0.8f)
                                            )
                                        }
                                    }
                                    Row(
                                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                                        modifier = Modifier.fillMaxWidth()
                                    ) {
                                        repeat(2) { idx ->
                                            val active = idx < currentStep
                                            Box(
                                                modifier = Modifier
                                                    .weight(1f)
                                                    .height(4.dp)
                                                    .clip(CircleShape)
                                                    .background(
                                                        if (active) MaterialTheme.colorScheme.primary
                                                        else MaterialTheme.colorScheme.onPrimaryContainer.copy(alpha = 0.22f)
                                                    )
                                            )
                                        }
                                    }
                                    Text(
                                        text = stringResource(
                                            if (!enabled) R.string.setup_enable_tapwing else R.string.setup_select_tapwing
                                        ),
                                        style = MaterialTheme.typography.bodyMedium,
                                        color = MaterialTheme.colorScheme.onPrimaryContainer.copy(alpha = 0.92f)
                                    )
                                    if (!enabled) {
                                        Text(
                                            text = stringResource(R.string.setup_android_warning_note),
                                            style = MaterialTheme.typography.bodySmall,
                                            color = MaterialTheme.colorScheme.onPrimaryContainer.copy(alpha = 0.78f)
                                        )
                                    }
                                    Button(
                                        onClick = if (!enabled) onOpenImeSystemSettings else onShowImePicker,
                                        shape = CircleShape,
                                        interactionSource = ctaInteraction,
                                        modifier = Modifier.springPressScale(ctaInteraction, pressedScale = 0.96f)
                                    ) {
                                        Text(stringResource(if (!enabled) R.string.settings_enable else R.string.settings_select))
                                    }
                                }
                            }
                        }
                    }
                }

                // Active Incognito status banner (jumps directly to the single toggle in Privacy)
                if (prefs.incognitoMode) {
                    item(key = "incognito_banner") {
                        Surface(
                            shape = RoundedCornerShape(20.dp),
                            color = MaterialTheme.colorScheme.secondaryContainer,
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(20.dp))
                                .clickable { onNavigate(SettingsRoute.PRIVACY) }
                        ) {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = 16.dp, vertical = 12.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(12.dp)
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.VisibilityOff,
                                    contentDescription = null,
                                    tint = MaterialTheme.colorScheme.onSecondaryContainer,
                                    modifier = Modifier.size(20.dp)
                                )
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(
                                        text = stringResource(R.string.summary_incognito_active),
                                        style = MaterialTheme.typography.labelLarge,
                                        fontWeight = FontWeight.SemiBold,
                                        color = MaterialTheme.colorScheme.onSecondaryContainer
                                    )
                                    Text(
                                        text = stringResource(R.string.home_incognito_tap_privacy),
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSecondaryContainer.copy(alpha = 0.85f)
                                    )
                                }
                            }
                        }
                    }
                }

                // Beginner-friendly primary sections first; advanced AI & system tools expand on demand.
                SettingsSection.primarySections.forEach { section ->
                    settingsSectionGroup(
                        section = section,
                        prefs = prefs,
                        stats = stats,
                        hasAutofillProvider = hasAutofillProvider,
                        onNavigate = onNavigate
                    )
                }

                item(key = "more_settings_toggle") {
                    ExpressiveNavCard(
                        icon = if (showMoreSettings) Icons.Rounded.ExpandLess else Icons.Rounded.ExpandMore,
                        iconTint = MaterialTheme.colorScheme.secondary,
                        title = stringResource(R.string.settings_more_title),
                        subtitle = stringResource(R.string.settings_more_subtitle),
                        shape = expressiveItemShape(0, 1),
                        onClick = { showMoreSettings = !showMoreSettings }
                    )
                }

                if (showMoreSettings) {
                    SettingsSection.moreSections.forEach { section ->
                        settingsSectionGroup(
                            section = section,
                            prefs = prefs,
                            stats = stats,
                            hasAutofillProvider = hasAutofillProvider,
                            onNavigate = onNavigate
                        )
                    }
                }
            }
        }
    }
}

internal fun LazyListScope.settingsSectionGroup(
    section: SettingsSection,
    prefs: TapwingPrefs,
    stats: TypingStats,
    hasAutofillProvider: Boolean,
    onNavigate: (SettingsRoute) -> Unit
) {
    item(key = "section_${section.name}") {
        Column {
            AppleSectionHeader(stringResource(section.titleRes))
            Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                section.routes.forEachIndexed { index, target ->
                    ExpressiveNavCard(
                        icon = target.icon(),
                        iconTint = target.iconTint(),
                        title = stringResource(target.label()),
                        subtitle = target.liveSummary(prefs, stats, hasAutofillProvider),
                        shape = expressiveItemShape(index, section.routes.size),
                        swatchColor = if (target == SettingsRoute.APPEARANCE) {
                            themePreviewAccent(prefs.themeMode, MaterialTheme.colorScheme.primary)
                        } else null,
                        onClick = { onNavigate(target) }
                    )
                }
            }
        }
    }
}
