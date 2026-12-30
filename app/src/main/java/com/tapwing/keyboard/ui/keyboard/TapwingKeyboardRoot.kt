// SPDX-License-Identifier: GPL-3.0-or-later

package com.tapwing.keyboard.ui.keyboard

import android.graphics.BitmapFactory
import android.view.HapticFeedbackConstants
import androidx.compose.foundation.Image
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.SizeTransform
import androidx.compose.animation.core.snap
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.togetherWith
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Language
import androidx.compose.material3.Icon
import androidx.compose.material3.Surface
import androidx.compose.material3.ripple
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.layout
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import kotlin.math.roundToInt
import com.tapwing.keyboard.R
import com.tapwing.keyboard.ai.ModelInstallState
import com.tapwing.keyboard.ai.WritingAction
import com.tapwing.keyboard.ai.WritingToolsOutput
import com.tapwing.keyboard.clipboard.ClipboardCategory
import com.tapwing.keyboard.clipboard.ClipboardClip
import com.tapwing.keyboard.clipboard.RecentScreenshot
import com.tapwing.keyboard.data.KeyboardLocales
import com.tapwing.keyboard.data.SplitKeyboardMode
import com.tapwing.keyboard.data.TapwingPreferencesRepository
import com.tapwing.keyboard.data.TapwingPrefs
import androidx.window.layout.WindowInfoTracker
import com.tapwing.keyboard.dictionary.SuggestionChip
import com.tapwing.keyboard.dictionary.TextSnippet
import com.tapwing.keyboard.ime.InlineAutofillStripState
import com.tapwing.keyboard.ui.theme.LocalTapwingKeyboardColors
import com.tapwing.keyboard.ui.theme.TapwingMotion
import com.tapwing.keyboard.ui.theme.TapwingTheme
import com.tapwing.keyboard.undo.UndoSnapshot
import com.tapwing.keyboard.util.runCatchingCancellable
import com.tapwing.keyboard.voice.VoiceUiState
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn

/**
 * Root IME keyboard composable.
 *
 * Stability contract (audited under Kotlin 2.5 Strong Skipping Mode, Issue #363):
 * - No `@Immutable`/`@Stable` types are declared in this file.
 * - Collection parameters (`suggestions`, `snippets`, `recentEmojis`, `emojiSkinTones`)
 *   and flows (`voiceStateFlow`, `clipsFlow`, `modelInstallStatesFlow`) are intentionally
 *   left unannotated so Strong Skipping compares them by reference (`===`) instead of
 *   running deep `.equals()` scans; do not wrap them in `@Immutable` raw-collection holders.
 * - Callback bundles (`*Callbacks`) hold function references only and remain `@Immutable`.
 * - External `@Immutable` models passed through this root (`TapwingPrefs`) are audited
 *   separately from this file; `InlineAutofillStripState` is intentionally unannotated.
 */
@Composable
fun TapwingKeyboardRoot(
    prefs: TapwingPrefs,
    panelMode: KeyboardPanelMode,
    layoutPage: KeyboardLayoutPage,
    shiftState: ShiftState,
    imeActionLabel: KeyActionLabel,
    fieldContext: KeyboardFieldContext = KeyboardFieldContext.DEFAULT,
    isPasswordField: Boolean = false,
    suggestions: List<SuggestionChip>,
    isTyping: Boolean,
    proactiveUndo: UndoSnapshot?,
    recentScreenshot: RecentScreenshot?,
    clipboardPreview: String?,
    clipboardTimestamp: Long?,
    clipboardVerificationCode: Boolean,
    clipboardSensitive: Boolean = false,
    clipboardCategory: ClipboardCategory = ClipboardCategory.TEXT,
    inlineAutofillState: InlineAutofillStripState = InlineAutofillStripState(),
    snippets: List<TextSnippet> = emptyList(),
    recentEmojis: List<String> = emptyList(),
    emojiSkinTones: Map<String, String> = emptyMap(),
    voiceStateFlow: StateFlow<VoiceUiState>,
    writingSourceText: String,
    writingOutput: WritingToolsOutput?,
    writingLoading: Boolean,
    writingAction: WritingAction?,
    activeCloudLabel: String? = null,
    clipsFlow: StateFlow<List<ClipboardClip>>,
    clipsAllowed: Boolean,
    textEditSelectionActive: Boolean,
    reduceAnimations: Boolean = false,
    pendingVoiceDraft: String? = null,
    pendingVoiceVocabOffer: Pair<String, String>? = null,
    modelInstallStatesFlow: StateFlow<Map<String, ModelInstallState>>,
    bannerTrackedModelId: String? = null,
    bannerDismissedModelId: String? = null,
    onVoiceBannerInstalled: (String) -> Unit = {},
    inlineTranslateEnabled: Boolean = false,
    inlineTranslateTargetLocale: String = "en",
    inlineTranslatePreview: String = "",
    inlineTranslateLoading: Boolean = false,
    editorGeneration: Long = 0L,
    onTranslateSpeech: (suspend (sourceText: String, sourceLocale: String, targetLocale: String) -> WritingToolsOutput)? = null,
    onStartVoiceDictation: ((onTranscript: (String) -> Unit, onError: (String?) -> Unit) -> Unit)? = null,
    onStopVoiceDictation: () -> Unit = {},
    onCancelVoiceDictation: () -> Unit = {},
    onCommitTranslatedWithUndo: ((translatedText: String, sourceText: String) -> Unit)? = null,
    onUndoCommittedTranslation: (() -> Boolean)? = null,
    inputCallbacks: KeyboardInputCallbacks,
    clipboardCallbacks: ClipboardCallbacks,
    voiceCallbacks: VoiceCallbacks,
    panelCallbacks: PanelNavigationCallbacks
) {
    @Suppress("UNUSED_VARIABLE")
    val unusedHideKeyboard = panelCallbacks.onHideKeyboard
    // Structural voice state only: rms-only emissions are filtered out, so
    // this root (and KeyboardGrid below it) never invalidates at 20 Hz.
    // Raw rmsDb is collected only inside VoiceToolbarRow.
    // Structural StateFlow: rms-only emissions are filtered out before
    // they reach a StateFlow, so this scope does not invalidate at 20 Hz.
    val structuralScope = rememberCoroutineScope()
    val structuralVoiceStateFlow = remember(voiceStateFlow, structuralScope) {
        voiceStateFlow.map { structuralVoiceState(it) }
            .distinctUntilChanged()
            .stateIn(structuralScope, SharingStarted.WhileSubscribed(), VoiceUiState())
    }
    val voiceState by structuralVoiceStateFlow.collectAsState()
    val baseCtx = LocalContext.current
    val localizedCtx = remember(baseCtx, prefs.appUiLocale) {
        KeyboardLocales.localizedContext(baseCtx, prefs.appUiLocale)
    }

    CompositionLocalProvider(LocalContext provides localizedCtx) {
        TapwingTheme(
            themeMode = prefs.themeMode,
            darkModePreference = prefs.darkMode,
            appleModeEnabled = prefs.appleModeEnabled,
            highContrast = prefs.highContrastKeys
        ) {
            val kbColors = LocalTapwingKeyboardColors.current
            val view = LocalView.current
            val navBarBottom = WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding()
            val footerHeight = KEYBOARD_FOOTER_HEIGHT_DP.dp
            val density = LocalDensity.current
            val configuration = androidx.compose.ui.platform.LocalConfiguration.current
            val orientation = configuration.orientation
            val foldPosture by produceState(
                initialValue = FoldPosture.NONE,
                key1 = baseCtx,
                key2 = prefs.splitKeyboardMode
            ) {
                if (prefs.splitKeyboardMode != SplitKeyboardMode.AUTO) {
                    value = FoldPosture.NONE
                    return@produceState
                }
                val tracker = runCatchingCancellable {
                    WindowInfoTracker.getOrCreate(baseCtx)
                }.getOrNull() ?: return@produceState
                runCatchingCancellable {
                    tracker.windowLayoutInfo(baseCtx)
                        .map(::extractFoldPosture)
                        .distinctUntilChanged()
                        .collect { posture ->
                            value = posture
                        }
                }
            }
            val effectiveSplitMode = resolveEffectiveSplitKeyboardMode(
                mode = prefs.splitKeyboardMode,
                smallestScreenWidthDp = configuration.smallestScreenWidthDp,
                foldPosture = foldPosture
            )
            val effectiveKeyboardPrefs = remember(prefs, effectiveSplitMode) {
                if (prefs.splitKeyboardMode == effectiveSplitMode) {
                    prefs
                } else {
                    prefs.copy(splitKeyboardMode = effectiveSplitMode)
                }
            }
            val keysHeightPxState = remember(orientation) { mutableIntStateOf(0) }
            val isFloating = prefs.floatingKeyboardEnabled
            val floatingOffsetXDpState = remember(prefs.floatingKeyboardOffsetXDp) {
                mutableFloatStateOf(prefs.floatingKeyboardOffsetXDp.toFloat())
            }
            val floatingOffsetYDpState = remember(prefs.floatingKeyboardOffsetYDp) {
                mutableFloatStateOf(prefs.floatingKeyboardOffsetYDp.toFloat())
            }
            var floatingWidthPercent by remember(prefs.floatingKeyboardWidthPercent) {
                mutableIntStateOf(clampFloatingWidthPercent(prefs.floatingKeyboardWidthPercent))
            }
            val footerReserveDp = if (prefs.showBottomNavBar) KEYBOARD_FOOTER_HEIGHT_DP else 0f
            val needsFloatingBounds = isFloating || panelMode == KeyboardPanelMode.RESIZE
            val measuredKbHeightDp = if (needsFloatingBounds && keysHeightPxState.intValue > 0) {
                with(density) { keysHeightPxState.intValue.toDp().value }
            } else {
                270f
            }
            val floatingTotalHeightDp = measuredKbHeightDp + FLOATING_HANDLE_HEIGHT_DP + footerReserveDp + navBarBottom.value
            val screenWidthDp = configuration.screenWidthDp.toFloat()
            val screenHeightDp = configuration.screenHeightDp.toFloat()
            // Read only width/max-offset bounds in Composition; live drag offsets
            // are deferred into Layout/offset lambdas so dragging never recomposes root.
            val floatingBounds = computeFloatingKeyboardBounds(
                screenWidthDp = screenWidthDp,
                screenHeightDp = screenHeightDp,
                keyboardHeightDp = floatingTotalHeightDp,
                widthPercent = floatingWidthPercent,
                offsetXDp = 0f,
                offsetYDp = 0f
            )
            val persistFloatingPrefs: ((TapwingPrefs) -> TapwingPrefs) -> Unit = remember(baseCtx, structuralScope) {
                { transform ->
                    structuralScope.launch(Dispatchers.IO) {
                        runCatchingCancellable {
                            TapwingPreferencesRepository.getInstance(baseCtx.applicationContext).update(transform)
                        }
                    }
                }
            }

            val customBgBitmap by produceState<ImageBitmap?>(
                initialValue = null,
                key1 = prefs.customBackgroundImagePath
            ) {
                value = if (prefs.customBackgroundImagePath.isBlank()) {
                    null
                } else {
                    withContext(Dispatchers.IO) {
                        runCatching {
                            BitmapFactory.decodeFile(prefs.customBackgroundImagePath)?.asImageBitmap()
                        }.getOrNull()
                    }
                }
            }

            val backgroundModifier = when {
                customBgBitmap != null -> Modifier.background(Color.Transparent)
                kbColors.appleLiquidGlass -> Modifier.background(
                    Brush.verticalGradient(
                        listOf(kbColors.boardBackground, kbColors.boardGradientBottom)
                    )
                )
                else -> Modifier.background(kbColors.boardBackground)
            }

            val outerModifier = if (isFloating) {
                Modifier
                    .fillMaxWidth()
                    .padding(bottom = navBarBottom)
                    .layout { measurable, constraints ->
                        val liftPx = floatingOffsetYDpState.floatValue
                            .coerceIn(0f, floatingBounds.maxOffsetYDp)
                            .dp.roundToPx()
                        val minH = (constraints.minHeight - liftPx).coerceAtLeast(0)
                        val maxH = if (constraints.hasBoundedHeight) {
                            (constraints.maxHeight - liftPx).coerceAtLeast(minH)
                        } else {
                            Constraints.Infinity
                        }
                        val placeable = measurable.measure(
                            constraints.copy(minHeight = minH, maxHeight = maxH)
                        )
                        val height = (placeable.height + liftPx)
                            .coerceIn(constraints.minHeight, constraints.maxHeight)
                        layout(placeable.width, height) {
                            placeable.placeRelative(0, 0)
                        }
                    }
            } else {
                Modifier.fillMaxWidth()
            }
            val cardShape = RoundedCornerShape(24.dp)
            val cardContent: @Composable () -> Unit = {
            Box(modifier = Modifier.fillMaxWidth()) {
                val bgBmp = customBgBitmap
                if (bgBmp != null) {
                    Image(
                        bitmap = bgBmp,
                        contentDescription = null,
                        contentScale = ContentScale.Crop,
                        modifier = Modifier.matchParentSize()
                    )
                    val scrimBase = if (kbColors.isDark) Color.Black else Color.White
                    val scrimAlpha = (prefs.customBackgroundDimPercent.coerceIn(30, 85) / 100f)
                    Box(
                        modifier = Modifier
                            .matchParentSize()
                            .background(scrimBase.copy(alpha = scrimAlpha))
                    )
                }

                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .then(backgroundModifier)
                        .then(if (!isFloating) Modifier.padding(bottom = navBarBottom) else Modifier)
                ) {
                if (isFloating) {
                    FloatingDragHandleBar(
                        widthPercent = floatingBounds.widthPercent,
                        hapticFeedback = prefs.hapticFeedback,
                        screenWidthDp = screenWidthDp,
                        screenHeightDp = screenHeightDp,
                        keyboardHeightDp = floatingTotalHeightDp,
                        currentOffsetXDpProvider = { floatingOffsetXDpState.floatValue },
                        currentOffsetYDpProvider = { floatingOffsetYDpState.floatValue },
                        maxOffsetXDp = floatingBounds.maxOffsetXDp,
                        maxOffsetYDp = floatingBounds.maxOffsetYDp,
                        onDragPreview = { nextX, nextY ->
                            floatingOffsetXDpState.floatValue = nextX
                            floatingOffsetYDpState.floatValue = nextY
                        },
                        onDragCommit = { finalX, finalY ->
                            floatingOffsetXDpState.floatValue = finalX
                            floatingOffsetYDpState.floatValue = finalY
                            persistFloatingPrefs {
                                it.copy(
                                    floatingKeyboardOffsetXDp = clampFloatingOffsetXDp(finalX.roundToInt()),
                                    floatingKeyboardOffsetYDp = clampFloatingOffsetYDp(finalY.roundToInt())
                                )
                            }
                        },
                        onAdjustWidth = { deltaPercent ->
                            val nextWidth = clampFloatingWidthPercent(floatingBounds.widthPercent + deltaPercent)
                            floatingWidthPercent = nextWidth
                            val recomputed = computeFloatingKeyboardBounds(
                                screenWidthDp = screenWidthDp,
                                screenHeightDp = screenHeightDp,
                                keyboardHeightDp = floatingTotalHeightDp,
                                widthPercent = nextWidth,
                                offsetXDp = floatingOffsetXDpState.floatValue,
                                offsetYDp = floatingOffsetYDpState.floatValue
                            )
                            floatingOffsetXDpState.floatValue = recomputed.offsetXDp
                            persistFloatingPrefs {
                                it.copy(
                                    floatingKeyboardWidthPercent = nextWidth,
                                    floatingKeyboardOffsetXDp = clampFloatingOffsetXDp(recomputed.offsetXDp.roundToInt())
                                )
                            }
                        },
                        onDock = {
                            persistFloatingPrefs { it.copy(floatingKeyboardEnabled = false) }
                        }
                    )
                } else if (kbColors.appleLiquidGlass) {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(0.8.dp)
                            .background(kbColors.keyGlassHighlight)
                    )
                }

                AnimatedContent(
                    targetState = panelMode,
                    transitionSpec = {
                        if (reduceAnimations) {
                            (fadeIn(snap()) togetherWith fadeOut(snap())).using(
                                SizeTransform(clip = false) { _, _ -> snap<IntSize>() }
                            )
                        } else {
                            val spatialScale = TapwingMotion.defaultSpatial<Float>()
                            val spatialOffset = TapwingMotion.defaultSpatial<IntOffset>()
                            val spatialSize = TapwingMotion.defaultSpatial<IntSize>()
                            val effectsFade = TapwingMotion.fastEffects<Float>()
                            val enter = fadeIn(effectsFade) +
                                scaleIn(initialScale = 0.965f, animationSpec = spatialScale) +
                                slideInVertically(animationSpec = spatialOffset) { it / 26 }
                            val exit = fadeOut(effectsFade)
                            (enter togetherWith exit).using(
                                SizeTransform(clip = false) { _, _ -> spatialSize }
                            )
                        }
                    },
                    label = "keyboardPanelTransition"
                ) { mode ->
                    val needsPanelHeight = mode != KeyboardPanelMode.KEYS &&
                        mode != KeyboardPanelMode.VOICE_ONBOARDING &&
                        mode != KeyboardPanelMode.WRITING_ONBOARDING &&
                        mode != KeyboardPanelMode.RESIZE &&
                        mode != KeyboardPanelMode.TRANSLATE
                    val panelHeight = if (needsPanelHeight) {
                        val measuredH = keysHeightPxState.intValue
                        if (measuredH > 0) with(density) { measuredH.toDp() } else 270.dp
                    } else {
                        270.dp
                    }
                    val lockedModifier = if (
                        mode == KeyboardPanelMode.KEYS ||
                        mode == KeyboardPanelMode.VOICE_ONBOARDING ||
                        mode == KeyboardPanelMode.WRITING_ONBOARDING ||
                        mode == KeyboardPanelMode.RESIZE ||
                        mode == KeyboardPanelMode.CLIPBOARD ||
                        mode == KeyboardPanelMode.EMOJI ||
                        mode == KeyboardPanelMode.TRANSLATE
                    ) Modifier else Modifier.fillMaxWidth().height(panelHeight)
                    Box(modifier = lockedModifier) {
                        when (mode) {
                            KeyboardPanelMode.TRANSLATE -> {
                                TranslatePanel(
                                    prefs = prefs,
                                    onBack = panelCallbacks.onCloseSubPanel,
                                    onTranslateText = panelCallbacks.onTranslateText,
                                    onCommitTranslatedText = panelCallbacks.onCommitTranslatedText,
                                    onEnableInlineTranslate = panelCallbacks.onEnableInlineTranslate,
                                    onSwitchLanguage = inputCallbacks.onSwitchLanguage,
                                    onTranslateSpeech = onTranslateSpeech,
                                    onStartVoiceDictation = onStartVoiceDictation,
                                    onStopVoiceDictation = onStopVoiceDictation,
                                    onCancelVoiceDictation = onCancelVoiceDictation,
                                    onCommitTranslatedWithUndo = onCommitTranslatedWithUndo,
                                    onUndoCommittedTranslation = onUndoCommittedTranslation
                                )
                            }
                            KeyboardPanelMode.KEYS -> TapwingKeyboardKeysPanelContent(
                                keysHeightPxState = keysHeightPxState,
                                voiceState = voiceState,
                                reduceAnimations = reduceAnimations,
                                pendingVoiceVocabOffer = pendingVoiceVocabOffer,
                                modelInstallStatesFlow = modelInstallStatesFlow,
                                effectiveKeyboardPrefs = effectiveKeyboardPrefs,
                                prefs = prefs,
                                panelMode = panelMode,
                                layoutPage = layoutPage,
                                shiftState = shiftState,
                                imeActionLabel = imeActionLabel,
                                fieldContext = fieldContext,
                                isPasswordField = isPasswordField,
                                suggestions = suggestions,
                                isTyping = isTyping,
                                proactiveUndo = proactiveUndo,
                                recentScreenshot = recentScreenshot,
                                clipboardPreview = clipboardPreview,
                                clipboardTimestamp = clipboardTimestamp,
                                clipboardVerificationCode = clipboardVerificationCode,
                                clipboardSensitive = clipboardSensitive,
                                clipboardCategory = clipboardCategory,
                                inlineAutofillState = inlineAutofillState,
                                voiceStateFlow = voiceStateFlow,
                                activeCloudLabel = activeCloudLabel,
                                pendingVoiceDraft = pendingVoiceDraft,
                                bannerTrackedModelId = bannerTrackedModelId,
                                bannerDismissedModelId = bannerDismissedModelId,
                                onVoiceBannerInstalled = onVoiceBannerInstalled,
                                inlineTranslateEnabled = inlineTranslateEnabled,
                                inlineTranslateTargetLocale = inlineTranslateTargetLocale,
                                inlineTranslatePreview = inlineTranslatePreview,
                                inlineTranslateLoading = inlineTranslateLoading,
                                editorGeneration = editorGeneration,
                                inputCallbacks = inputCallbacks,
                                clipboardCallbacks = clipboardCallbacks,
                                voiceCallbacks = voiceCallbacks,
                                panelCallbacks = panelCallbacks,
                                onSwipePreview = inputCallbacks.onSwipePreview
                            )
                            else -> TapwingKeyboardSubPanelContent(
                                mode = mode,
                                panelHeight = panelHeight,
                                isFloating = isFloating,
                                onToggleFloating = { persistFloatingPrefs { it.copy(floatingKeyboardEnabled = !it.floatingKeyboardEnabled) } },
                                emojiSkinTones = emojiSkinTones,
                                floatingBounds = floatingBounds,
                                floatingWidthPercent = floatingWidthPercent,
                                screenWidthDp = screenWidthDp,
                                screenHeightDp = screenHeightDp,
                                floatingTotalHeightDp = floatingTotalHeightDp,
                                floatingOffsetXDpState = floatingOffsetXDpState,
                                floatingOffsetYDpState = floatingOffsetYDpState,
                                onSetFloatingWidthPercent = { floatingWidthPercent = it },
                                onPersistFloatingPrefs = { persistFloatingPrefs(it) },
                                prefs = prefs,
                                layoutPage = layoutPage,
                                shiftState = shiftState,
                                imeActionLabel = imeActionLabel,
                                snippets = snippets,
                                recentEmojis = recentEmojis,
                                writingSourceText = writingSourceText,
                                writingOutput = writingOutput,
                                writingLoading = writingLoading,
                                writingAction = writingAction,
                                activeCloudLabel = activeCloudLabel,
                                clipsFlow = clipsFlow,
                                clipsAllowed = clipsAllowed,
                                textEditSelectionActive = textEditSelectionActive,
                                inputCallbacks = inputCallbacks,
                                clipboardCallbacks = clipboardCallbacks,
                                voiceCallbacks = voiceCallbacks,
                                panelCallbacks = panelCallbacks,
                                onBack = panelCallbacks.onCloseSubPanel
                            )
                            }
                        }
                    }

                if (!isFloating && prefs.keyboardBottomLiftDp > 0) {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(prefs.keyboardBottomLiftDp.dp)
                    )
                }

                if (prefs.showBottomNavBar && panelMode == KeyboardPanelMode.KEYS) {
                    KeyboardBottomNavBar(
                        hapticEnabled = prefs.hapticFeedback,
                        footerHeight = footerHeight,
                        onSwitchLanguage = inputCallbacks.onSwitchLanguage
                    )
                } else {
                    val subPanelSpacerDp = computeSubPanelFooterSpacerDp(
                        showBottomNavBar = prefs.showBottomNavBar,
                        isFloating = isFloating,
                        footerRowDp = footerHeight.value
                    )
                    if (subPanelSpacerDp > 0f) {
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(subPanelSpacerDp.dp)
                        )
                    }
                }
                }
            }
            }
            Box(
                modifier = outerModifier,
                contentAlignment = Alignment.BottomCenter
            ) {
                if (isFloating) {
                    Surface(
                        shape = cardShape,
                        color = Color.Transparent,
                        shadowElevation = 8.dp,
                        border = BorderStroke(1.dp, kbColors.keyHintText.copy(alpha = 0.28f)),
                        modifier = Modifier
                            .width(floatingBounds.widthDp.dp)
                            .offset {
                                val clampedX = floatingOffsetXDpState.floatValue
                                    .coerceIn(-floatingBounds.maxOffsetXDp, floatingBounds.maxOffsetXDp)
                                IntOffset(
                                    x = clampedX.dp.roundToPx(),
                                    y = 0
                                )
                            }
                    ) {
                        cardContent()
                    }
                } else {
                    cardContent()
                }
            }
        }
}
}
