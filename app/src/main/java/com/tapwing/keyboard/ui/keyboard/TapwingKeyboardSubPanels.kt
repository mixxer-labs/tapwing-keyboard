// SPDX-License-Identifier: MIT

package com.tapwing.keyboard.ui.keyboard

import androidx.compose.ui.unit.Dp
import androidx.compose.runtime.MutableFloatState
import androidx.compose.runtime.MutableIntState
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.runtime.Composable
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import java.util.concurrent.atomic.AtomicReference
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.onSizeChanged
import kotlin.math.roundToInt
import com.tapwing.keyboard.ai.WritingAction
import com.tapwing.keyboard.ai.WritingToolsOutput
import com.tapwing.keyboard.clipboard.ClipboardCategory
import com.tapwing.keyboard.clipboard.ClipboardClip
import com.tapwing.keyboard.clipboard.RecentScreenshot
import com.tapwing.keyboard.data.TapwingPrefs
import com.tapwing.keyboard.dictionary.SuggestionChip
import com.tapwing.keyboard.dictionary.TextSnippet
import com.tapwing.keyboard.ime.InlineAutofillStripState
import com.tapwing.keyboard.undo.UndoSnapshot
import com.tapwing.keyboard.voice.VoiceUiState
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.map

@Composable
internal fun TapwingKeyboardSubPanelContent(
    mode: KeyboardPanelMode,
    panelHeight: Dp,
    isFloating: Boolean,
    onToggleFloating: () -> Unit,
    emojiSkinTones: Map<String, String>,
    floatingBounds: FloatingKeyboardBounds,
    floatingWidthPercent: Int,
    screenWidthDp: Float,
    screenHeightDp: Float,
    floatingTotalHeightDp: Float,
    floatingOffsetXDpState: MutableFloatState,
    floatingOffsetYDpState: MutableFloatState,
    onSetFloatingWidthPercent: (Int) -> Unit,
    onPersistFloatingPrefs: ((TapwingPrefs) -> TapwingPrefs) -> Unit,
    prefs: TapwingPrefs,
    layoutPage: KeyboardLayoutPage,
    shiftState: ShiftState,
    imeActionLabel: KeyActionLabel,
    snippets: List<TextSnippet>,
    recentEmojis: List<String>,
    writingSourceText: String,
    writingOutput: WritingToolsOutput?,
    writingLoading: Boolean,
    writingAction: WritingAction?,
    activeCloudLabel: String?,
    clipsFlow: StateFlow<List<ClipboardClip>>,
    clipsAllowed: Boolean,
    textEditSelectionActive: Boolean,
    inputCallbacks: KeyboardInputCallbacks,
    clipboardCallbacks: ClipboardCallbacks,
    voiceCallbacks: VoiceCallbacks,
    panelCallbacks: PanelNavigationCallbacks,
    onBack: () -> Unit
) {
    when (mode) {
    KeyboardPanelMode.VOICE_ONBOARDING -> {
        NaturalVoiceOnboardingSheet(
            onGetStarted = voiceCallbacks.onVoiceOnboardingGetStarted,
            onDismiss = panelCallbacks.onCloseSubPanel
        )
    }
    KeyboardPanelMode.WRITING_ONBOARDING -> {
        WritingToolsOnboardingCard(
            onContinue = panelCallbacks.onWritingOnboardingContinue,
            onDismiss = panelCallbacks.onCloseSubPanel
        )
    }
    KeyboardPanelMode.WRITING_TOOLS -> {
        WritingToolsPanel(
            prefs = prefs,
            sourceText = writingSourceText,
            output = writingOutput,
            isLoading = writingLoading,
            selectedAction = writingAction,
            activeCloudLabel = activeCloudLabel,
            onBack = panelCallbacks.onCloseSubPanel,
            onRunAction = panelCallbacks.onRunWritingAction,
            onApplyResult = panelCallbacks.onApplyWritingResult,
            onUndoApplied = inputCallbacks.onTriggerUndo
        )
    }
    KeyboardPanelMode.TOOLS_HUB -> {
        Column(modifier = Modifier.fillMaxSize()) {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .weight(1f)
            ) {
                ToolsHubPanel(
                    prefs = prefs,
                    onClose = panelCallbacks.onCloseSubPanel,
                    onOpenCustomizeBar = panelCallbacks.onOpenCustomizeBar,
                    onQuickAction = panelCallbacks.onQuickAction,
                    onOpenWritingTools = panelCallbacks.onOpenWritingTools,
                    onOpenTranslate = panelCallbacks.onOpenTranslate,
                    onOpenClipboard = panelCallbacks.onOpenClipboard,
                    onOpenSnippets = panelCallbacks.onOpenSnippets,
                    onOpenResize = panelCallbacks.onOpenResize,
                    onOpenTextEdit = panelCallbacks.onOpenTextEdit,
                    onStartVoice = voiceCallbacks.onStartVoice,
                    onOpenEmoji = panelCallbacks.onOpenEmoji,
                    onCycleOneHanded = panelCallbacks.onCycleOneHanded,
                    onToggleIncognito = panelCallbacks.onToggleIncognito,
                    onToggleAppleMode = panelCallbacks.onToggleAppleMode,
                    onOpenSettings = panelCallbacks.onOpenSettings,
                    onSwitchLanguage = inputCallbacks.onSwitchLanguage,
                    onEditorUndo = inputCallbacks.onEditorUndo
                )
            }
            FloatingModeToggleStrip(
                isFloating = isFloating,
                hapticFeedback = prefs.hapticFeedback,
                onToggle = {
                    onPersistFloatingPrefs {
                        it.copy(floatingKeyboardEnabled = !it.floatingKeyboardEnabled)
                    }
                }
            )
        }
    }
    KeyboardPanelMode.CUSTOMIZE_BAR -> {
        QuickBarCustomizePanel(
            prefs = prefs,
            onUpdateQuickBar = panelCallbacks.onUpdateQuickBar,
            onResetQuickBar = panelCallbacks.onResetQuickBar,
            onDone = panelCallbacks.onCloseSubPanel
        )
    }
    KeyboardPanelMode.CLIPBOARD -> {
        ClipboardPanel(
            prefs = prefs,
            clipsFlow = clipsFlow,
            clipsAllowed = clipsAllowed,
            panelHeight = panelHeight,
            onBack = panelCallbacks.onCloseSubPanel,
            onPasteClip = clipboardCallbacks.onPasteClip,
            onPasteRawText = clipboardCallbacks.onPasteClipboardRawText,
            onPasteClipOcr = clipboardCallbacks.onPasteClipOcr,
            onTogglePin = clipboardCallbacks.onTogglePinClip,
            onDeleteClip = clipboardCallbacks.onDeleteClip,
            onClearUnpinned = clipboardCallbacks.onClearUnpinnedClips,
            onEditClip = clipboardCallbacks.onEditClip,
            onAddManualClip = clipboardCallbacks.onAddManualClip,
            onBatchSetPinned = clipboardCallbacks.onBatchSetPinnedClips,
            onBatchDelete = clipboardCallbacks.onBatchDeleteClips,
            onDeleteClipWithUndo = clipboardCallbacks.onDeleteClipWithUndo,
            onClearUnpinnedWithUndo = clipboardCallbacks.onClearUnpinnedWithUndo,
            onRestoreClips = clipboardCallbacks.onRestoreClips,
            onToggleClipboardEnabled = clipboardCallbacks.onToggleClipboardEnabled,
            onSwitchLanguage = inputCallbacks.onSwitchLanguage
        )
    }
    KeyboardPanelMode.SNIPPETS -> {
        // Collected only while the snippets panel is visible.
        val clips by clipsFlow.collectAsState()
        val latestClipText = if (clipsAllowed) {
            clips.firstOrNull { !it.isImage }?.text.orEmpty()
        } else {
            ""
        }
        SnippetsPanel(
            prefs = prefs,
            snippets = snippets,
            latestClipboardText = latestClipText,
            onBack = panelCallbacks.onCloseSubPanel,
            onInsertSnippet = inputCallbacks.onInsertSnippet
        )
    }
    KeyboardPanelMode.EMOJI -> {
        EmojiPanel(
            prefs = prefs,
            recentEmojis = recentEmojis,
            emojiSkinTones = emojiSkinTones,
            panelHeight = panelHeight,
            onBack = panelCallbacks.onCloseSubPanel,
            onInsertEmoji = inputCallbacks.onInsertEmoji,
            onInsertSticker = inputCallbacks.onInsertSticker,
            onBackspace = inputCallbacks.onBackspace,
            onSwitchLanguage = inputCallbacks.onSwitchLanguage
        )
    }
    KeyboardPanelMode.RESIZE -> {
        Column(modifier = Modifier.fillMaxWidth()) {
            FloatingResizeControlsStrip(
                isFloating = isFloating,
                widthPercent = floatingBounds.widthPercent,
                hapticFeedback = prefs.hapticFeedback,
                onToggleFloating = {
                    onPersistFloatingPrefs {
                        it.copy(floatingKeyboardEnabled = !it.floatingKeyboardEnabled)
                    }
                },
                onAdjustWidth = { deltaPercent ->
                    val nextWidth = clampFloatingWidthPercent(
                        floatingBounds.widthPercent + deltaPercent
                    )
                    onSetFloatingWidthPercent(nextWidth)
                    val recomputed = computeFloatingKeyboardBounds(
                        screenWidthDp = screenWidthDp,
                        screenHeightDp = screenHeightDp,
                        keyboardHeightDp = floatingTotalHeightDp,
                        widthPercent = nextWidth,
                        offsetXDp = floatingOffsetXDpState.floatValue,
                        offsetYDp = floatingOffsetYDpState.floatValue
                    )
                    floatingOffsetXDpState.floatValue = recomputed.offsetXDp
                    onPersistFloatingPrefs {
                        it.copy(
                            floatingKeyboardWidthPercent = nextWidth,
                            floatingKeyboardOffsetXDp = clampFloatingOffsetXDp(
                                recomputed.offsetXDp.roundToInt()
                            )
                        )
                    }
                },
                onCenterReset = {
                    floatingOffsetXDpState.floatValue = 0f
                    floatingOffsetYDpState.floatValue = 0f
                    onSetFloatingWidthPercent(FLOATING_WIDTH_DEFAULT_PERCENT)
                    onPersistFloatingPrefs {
                        it.copy(
                            floatingKeyboardWidthPercent = FLOATING_WIDTH_DEFAULT_PERCENT,
                            floatingKeyboardOffsetXDp = 0,
                            floatingKeyboardOffsetYDp = 0
                        )
                    }
                }
            )
            KeyboardResizePanel(
                prefs = prefs,
                layoutPage = layoutPage,
                shiftState = shiftState,
                imeActionLabel = imeActionLabel,
                onScaleChange = panelCallbacks.onUpdateScalePercent,
                onBottomLiftChange = panelCallbacks.onUpdateBottomLiftDp,
                onOneHandedModeChange = panelCallbacks.onSetOneHandedMode,
                onReset = panelCallbacks.onResetResize,
                onDone = panelCallbacks.onCloseSubPanel
            )
        }
    }
    KeyboardPanelMode.TEXT_EDIT -> {
        TextEditPanel(
            prefs = prefs,
            selectionActive = textEditSelectionActive,
            onBack = panelCallbacks.onCloseSubPanel,
            onToggleSelection = inputCallbacks.onToggleTextEditSelection,
            onAction = inputCallbacks.onTextEditAction,
            onUndo = inputCallbacks.onEditorUndo
        )
    }
        else -> Unit
    }
}

@Composable
internal fun TapwingKeyboardKeysPanelContent(
    keysHeightPxState: androidx.compose.runtime.MutableIntState,
    voiceState: VoiceUiState,
    reduceAnimations: Boolean,
    pendingVoiceVocabOffer: Pair<String, String>?,
    modelInstallStatesFlow: kotlinx.coroutines.flow.StateFlow<Map<String, com.tapwing.keyboard.ai.ModelInstallState>>,
    effectiveKeyboardPrefs: TapwingPrefs,
    prefs: TapwingPrefs,
    panelMode: KeyboardPanelMode,
    layoutPage: KeyboardLayoutPage,
    shiftState: ShiftState,
    imeActionLabel: KeyActionLabel,
    fieldContext: KeyboardFieldContext,
    isPasswordField: Boolean,
    suggestions: List<SuggestionChip>,
    isTyping: Boolean,
    proactiveUndo: UndoSnapshot?,
    recentScreenshot: RecentScreenshot?,
    clipboardPreview: String?,
    clipboardTimestamp: Long?,
    clipboardVerificationCode: Boolean,
    clipboardSensitive: Boolean,
    clipboardCategory: ClipboardCategory,
    inlineAutofillState: InlineAutofillStripState,
    voiceStateFlow: StateFlow<VoiceUiState>,
    activeCloudLabel: String?,
    pendingVoiceDraft: String?,
    bannerTrackedModelId: String?,
    bannerDismissedModelId: String?,
    onVoiceBannerInstalled: (String) -> Unit,
    inlineTranslateEnabled: Boolean,
    inlineTranslateTargetLocale: String,
    inlineTranslatePreview: String,
    inlineTranslateLoading: Boolean,
    editorGeneration: Long,
    inputCallbacks: KeyboardInputCallbacks,
    clipboardCallbacks: ClipboardCallbacks,
    voiceCallbacks: VoiceCallbacks,
    panelCallbacks: PanelNavigationCallbacks,
    onSwipePreview: ((List<com.tapwing.keyboard.dictionary.SwipePoint>, List<com.tapwing.keyboard.dictionary.KeyCenter>) -> Unit)?
) {
    val altPopupVisibleState = remember { mutableStateOf(false) }
    val altPopupVisible = altPopupVisibleState.value
    // Non-snapshot holder: suggestion changes update the
    // weights without invalidating KeyboardGrid. Keys
    // read the current map only on pointer down.
    val nextCharWeightsRef = remember { AtomicReference<Map<Char, Float>>(emptyMap()) }
    val computedNextCharWeights = remember(
        suggestions,
        isPasswordField,
        fieldContext,
        prefs.incognitoMode,
        prefs.activeLocale
    ) {
        computeNextCharWeights(
            suggestions = suggestions,
            isPasswordField = isPasswordField,
            fieldContext = fieldContext,
            incognitoMode = prefs.incognitoMode,
            locale = prefs.activeLocale
        )
    }
    SideEffect { nextCharWeightsRef.set(computedNextCharWeights) }
    val nextCharWeightsProvider: () -> Map<Char, Float> =
        remember { { nextCharWeightsRef.get() } }
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .onSizeChanged {
                if (!((voiceState.isListening || voiceState.isProcessing) && voiceState.isMinimized)) {
                    keysHeightPxState.intValue = it.height
                }
            }
    ) {
        SuggestionStrip(
            prefs = prefs,
            suggestions = suggestions,
            proactiveUndo = proactiveUndo,
            recentScreenshot = recentScreenshot,
            activeCloudLabel = activeCloudLabel,

            clipboardPreview = clipboardPreview,
            clipboardTimestamp = clipboardTimestamp,
            clipboardVerificationCode = clipboardVerificationCode,
            clipboardSensitive = clipboardSensitive,
            clipboardCategory = clipboardCategory,
            onPasteClipboard = clipboardCallbacks.onPasteClipboard,
            onDismissClipboard = clipboardCallbacks.onDismissClipboard,
            inlineAutofillState = inlineAutofillState,
            isPasswordField = isPasswordField,
            suppressAutofillSurfaces = altPopupVisible || panelMode != KeyboardPanelMode.KEYS,
            onOpenPasswordManager = panelCallbacks.onOpenPasswordManager,
            pendingVoiceDraft = pendingVoiceDraft,
            onRestoreVoiceDraft = voiceCallbacks.onRestoreVoiceDraft,
            onDismissVoiceDraft = voiceCallbacks.onDismissVoiceDraft,
            pendingVoiceVocabOffer = pendingVoiceVocabOffer,
            onAcceptVoiceVocabOffer = voiceCallbacks.onAcceptVoiceVocabOffer,
            onDismissVoiceVocabOffer = voiceCallbacks.onDismissVoiceVocabOffer,
            voiceStateFlow = voiceStateFlow,
            isTyping = isTyping,
            onOpenToolsHub = panelCallbacks.onOpenToolsHub,
            onQuickAction = panelCallbacks.onQuickAction,
            onLongPressQuickBar = panelCallbacks.onOpenCustomizeBar,
            onSelectSuggestion = inputCallbacks.onSelectSuggestion,
            onLongPressSuggestion = inputCallbacks.onLongPressSuggestion,
            onForgetSuggestion = inputCallbacks.onForgetSuggestion,
            onTriggerUndo = inputCallbacks.onTriggerUndo,
            onDismissUndo = inputCallbacks.onDismissUndo,
            onTapScreenshotChip = clipboardCallbacks.onTapScreenshotChip,
            onTapScreenshotOcr = clipboardCallbacks.onTapScreenshotOcr,
            onDismissScreenshotChip = clipboardCallbacks.onDismissScreenshotChip,


            onStartVoice = voiceCallbacks.onStartVoice,
            onHoldStartVoice = voiceCallbacks.onHoldStartVoice,
            onHoldReleaseVoice = voiceCallbacks.onHoldReleaseVoice,
            onFinishVoice = voiceCallbacks.onFinishVoice,
            onCancelVoice = voiceCallbacks.onCancelVoice,
            onToggleVoiceMinimize = voiceCallbacks.onToggleVoiceMinimize,
            onToggleVoicePause = voiceCallbacks.onToggleVoicePause,
            onToggleVoiceMultilingual = voiceCallbacks.onToggleVoiceMultilingual,
            activeVoiceStyleProfile = voiceCallbacks.activeVoiceStyleProfile,
            onCycleVoiceStyleProfile = voiceCallbacks.onCycleVoiceStyleProfile,
            onQuickVoicePolish = voiceCallbacks.onQuickVoicePolish,
            onShowRawTranscript = voiceCallbacks.onShowRawTranscript,
            onDismissVoiceError = voiceCallbacks.onDismissVoiceError,
            onRetryVoice = voiceCallbacks.onRetryVoice,
            onOpenVoiceModelDownload = voiceCallbacks.onOpenVoiceModelDownload,
            modelInstallStatesFlow = modelInstallStatesFlow,
            bannerTrackedModelId = bannerTrackedModelId,
            bannerDismissedModelId = bannerDismissedModelId,
            onVoiceBannerInstalled = onVoiceBannerInstalled,
            onStartVoiceModelDownload = voiceCallbacks.onStartVoiceModelDownload,
            onCancelVoiceModelDownload = voiceCallbacks.onCancelVoiceModelDownload,
            onDismissVoiceBanner = voiceCallbacks.onDismissVoiceBanner,
            inlineTranslateEnabled = inlineTranslateEnabled,
            inlineTranslateTargetLocale = inlineTranslateTargetLocale,
            inlineTranslatePreview = inlineTranslatePreview,
            inlineTranslateLoading = inlineTranslateLoading,
            onApplyInlineTranslation = panelCallbacks.onApplyInlineTranslation,
            onTriggerInlineTranslate = panelCallbacks.onTriggerInlineTranslate,
            onCloseInlineTranslate = panelCallbacks.onCloseInlineTranslate,
            reduceAnimations = reduceAnimations
        )

        if (!((voiceState.isListening || voiceState.isProcessing) && voiceState.isMinimized)) {
            KeyboardGrid(
                prefs = effectiveKeyboardPrefs,
                layoutPage = layoutPage,
                shiftState = shiftState,
                imeActionLabel = imeActionLabel,
                fieldContext = fieldContext,
                isPasswordField = isPasswordField,
                reduceAnimations = reduceAnimations,
                onKeyPress = inputCallbacks.onKeyPress,
                onKeyPressWithTap = inputCallbacks.onKeyPressWithTap,
                onSwipeWord = inputCallbacks.onSwipeWord,
                onSwipePreview = inputCallbacks.onSwipePreview,
                onCursorMove = inputCallbacks.onCursorMove,
                onDeletePreviousWord = inputCallbacks.onDeletePreviousWord,
                onSwipeBackspaceEnd = inputCallbacks.onSwipeBackspaceEnd,
                onSwipeBackspaceSelectDelta = inputCallbacks.onSwipeBackspaceSelectDelta,
                onSwipeBackspaceCommit = inputCallbacks.onSwipeBackspaceCommit,
                onSwipeBackspaceCancel = inputCallbacks.onSwipeBackspaceCancel,
                onHoldBackspaceChar = inputCallbacks.onHoldBackspaceChar,
                editorGeneration = editorGeneration,
                onAltPopupVisibilityChanged = remember {
                    { visible -> altPopupVisibleState.value = visible }
                },
                nextCharWeightsProvider = nextCharWeightsProvider,
                onSwitchLanguage = inputCallbacks.onSwitchLanguage,
                onToggleOneHandedSide = panelCallbacks.onToggleOneHandedSide,
                onExitOneHanded = panelCallbacks.onExitOneHanded
            )
}
}
}
