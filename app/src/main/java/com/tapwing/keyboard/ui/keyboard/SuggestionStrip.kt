// SPDX-License-Identifier: MIT

package com.tapwing.keyboard.ui.keyboard

import android.os.Build
import android.view.HapticFeedbackConstants
import android.view.View
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.snap
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.Undo
import androidx.compose.material.icons.rounded.GridView
import androidx.compose.material.icons.rounded.Key
import androidx.compose.material.icons.rounded.VisibilityOff
import androidx.compose.material3.Icon
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.tapwing.keyboard.R
import com.tapwing.keyboard.ai.ModelInstallState
import com.tapwing.keyboard.ai.WritingAction
import com.tapwing.keyboard.clipboard.ClipboardCategory
import com.tapwing.keyboard.clipboard.RecentScreenshot
import com.tapwing.keyboard.data.KeyboardLocales
import com.tapwing.keyboard.data.QuickBarAction
import com.tapwing.keyboard.data.TapwingPrefs
import com.tapwing.keyboard.dictionary.SuggestionChip
import com.tapwing.keyboard.ime.InlineAutofillCoordinator
import com.tapwing.keyboard.ime.InlineAutofillStripState
import com.tapwing.keyboard.ime.PowerEfficiencyPolicy
import com.tapwing.keyboard.ui.theme.LocalTapwingKeyboardColors
import com.tapwing.keyboard.ui.theme.TapwingMotion
import com.tapwing.keyboard.ui.theme.liquidGlassBlurLayer
import com.tapwing.keyboard.ui.theme.resolveLiquidGlassBlurState
import com.tapwing.keyboard.undo.UndoReason
import com.tapwing.keyboard.undo.UndoSnapshot
import com.tapwing.keyboard.voice.VoiceUiState
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn

internal fun View.tapHaptic(enabled: Boolean, prefs: com.tapwing.keyboard.data.TapwingPrefs? = null) {
    if (prefs != null) RichHapticsPlayer.play(this, RichHapticsEngine.Kind.LETTER, prefs)
    else if (enabled) performHapticFeedback(HapticFeedbackConstants.KEYBOARD_TAP)
}

internal fun View.confirmHaptic(enabled: Boolean, prefs: com.tapwing.keyboard.data.TapwingPrefs? = null) {
    if (prefs != null) RichHapticsPlayer.play(this, RichHapticsEngine.Kind.CONFIRM, prefs)
    else if (enabled) {
        val flag = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            HapticFeedbackConstants.CONFIRM
        } else {
            HapticFeedbackConstants.KEYBOARD_TAP
        }
        performHapticFeedback(flag)
    }
}

@Composable
fun SuggestionStrip(
    prefs: TapwingPrefs,
    suggestions: List<SuggestionChip>,
    proactiveUndo: UndoSnapshot?,
    recentScreenshot: RecentScreenshot?,
    activeCloudLabel: String? = null,

    clipboardPreview: String?,
    clipboardTimestamp: Long?,
    clipboardVerificationCode: Boolean,
    clipboardSensitive: Boolean = false,
    clipboardCategory: ClipboardCategory = ClipboardCategory.TEXT,
    onPasteClipboard: (Long) -> Unit,
    onDismissClipboard: (Long) -> Unit,
    inlineAutofillState: InlineAutofillStripState = InlineAutofillStripState(),
    suppressAutofillSurfaces: Boolean = false,
    isPasswordField: Boolean = false,
    onOpenPasswordManager: (() -> Unit)? = null,
    pendingVoiceDraft: String? = null,
    onRestoreVoiceDraft: () -> Unit = {},
    onDismissVoiceDraft: () -> Unit = {},
    pendingVoiceVocabOffer: Pair<String, String>? = null,
    onAcceptVoiceVocabOffer: (String, String) -> Unit = { _, _ -> },
    onDismissVoiceVocabOffer: () -> Unit = {},
    voiceStateFlow: StateFlow<VoiceUiState>,
    isTyping: Boolean,
    onOpenToolsHub: () -> Unit,
    onQuickAction: (QuickBarAction) -> Unit,
    onLongPressQuickBar: () -> Unit,
    onSelectSuggestion: (SuggestionChip) -> Unit,
    onLongPressSuggestion: (SuggestionChip) -> Unit = {},
    onForgetSuggestion: (SuggestionChip) -> Unit = {},
    onTriggerUndo: () -> Unit,
    onDismissUndo: () -> Unit,
    onTapScreenshotChip: (RecentScreenshot) -> Unit,
    onTapScreenshotOcr: (RecentScreenshot) -> Unit,
    onDismissScreenshotChip: () -> Unit,

    onStartVoice: () -> Unit,
    onFinishVoice: () -> Unit,
    onHoldStartVoice: () -> Boolean = {
        onStartVoice()
        true
    },
    onHoldReleaseVoice: () -> Unit = onFinishVoice,
    onCancelVoice: () -> Unit,
    onToggleVoiceMinimize: () -> Unit,
    onToggleVoicePause: () -> Unit = {},
    onToggleVoiceMultilingual: () -> Unit = {},
    activeVoiceStyleProfile: com.tapwing.keyboard.stt.AppStyleProfile? = null,
    onCycleVoiceStyleProfile: (() -> Unit)? = null,
    onQuickVoicePolish: (WritingAction) -> Unit = {},
    onShowRawTranscript: () -> Unit = {},
    onDismissVoiceError: () -> Unit = {},
    onRetryVoice: () -> Unit = {},
    onOpenVoiceModelDownload: () -> Unit = {},
    modelInstallStatesFlow: StateFlow<Map<String, ModelInstallState>> = kotlinx.coroutines.flow.MutableStateFlow(emptyMap()),
    bannerTrackedModelId: String? = null,
    bannerDismissedModelId: String? = null,
    onVoiceBannerInstalled: (String) -> Unit = {},
    onStartVoiceModelDownload: (String) -> Unit = {},
    onCancelVoiceModelDownload: (String) -> Unit = {},
    onDismissVoiceBanner: (String) -> Unit = {},
    inlineTranslateEnabled: Boolean = false,
    inlineTranslateTargetLocale: String = "en",
    inlineTranslatePreview: String = "",
    inlineTranslateLoading: Boolean = false,
    onApplyInlineTranslation: () -> Unit = {},
    onTriggerInlineTranslate: () -> Unit = {},
    onCloseInlineTranslate: () -> Unit = {},
    reduceAnimations: Boolean = false
) {
    val kbColors = LocalTapwingKeyboardColors.current
    val view = LocalView.current
    val density = LocalDensity.current

    // Structural state only: rms-only emissions are filtered out here, so
    // the strip (and KeyboardGrid above it) never invalidates at 20 Hz.
    // The raw rmsDb is collected only inside VoiceToolbarRow.
    val structuralScope = rememberCoroutineScope()
    val structuralVoiceStateFlow = remember(voiceStateFlow, structuralScope) {
        voiceStateFlow.map { structuralVoiceState(it) }
            .distinctUntilChanged()
            .stateIn(structuralScope, SharingStarted.WhileSubscribed(), VoiceUiState())
    }
    val voiceState by structuralVoiceStateFlow.collectAsState()
    val modelInstallStates by modelInstallStatesFlow.collectAsState()

    val voiceActive = voiceState.isListening || voiceState.isProcessing
    val undoAvailable = proactiveUndo != null && prefs.proactiveUndo
    // Password manager inline suggestions (Bitwarden, Proton Pass, 1Password, etc.) ALWAYS
    // take top priority over lingering undo banners, smart-fill, paste chips, and predictions.
    val showAutofill = !inlineAutofillState.isEmpty && !voiceActive
    // Allow 2FA OTP clipboard chip to coexist beside pinned-only autofill vault icons
    // so users don't lose copied verification codes when a manager only shows its vault badge.
    val showOtpBesidePinnedAutofill = showAutofill &&
        inlineAutofillState.scrollableViews.isEmpty() &&
        clipboardVerificationCode &&
        !clipboardPreview.isNullOrBlank() &&
        clipboardTimestamp != null
    val showCloudStatus = !activeCloudLabel.isNullOrBlank() && !voiceActive && !showAutofill
    val showVoiceError = !showAutofill && !voiceActive && !voiceState.errorMessage.isNullOrBlank()
    val showVoiceDraft = !showAutofill && !voiceActive && !showCloudStatus && !showVoiceError &&
        !pendingVoiceDraft.isNullOrBlank()
    val hasSmartFill = suggestions.any { it.isSmartFill }
    val showNextWords = suggestions.any { it.isNextWord }
    val isBulkDeleteUndo = proactiveUndo?.reason == UndoReason.BULK_DELETE
    val showUndo = !showCloudStatus && !showVoiceError && !showVoiceDraft && !showAutofill &&
        undoAvailable && (isBulkDeleteUndo || (!showNextWords && !hasSmartFill))
    val isProtectedClipboard = clipboardSensitive || clipboardVerificationCode
    val showClipboard = !showCloudStatus && !showVoiceError && !showVoiceDraft && !showAutofill &&
        (!undoAvailable || (isProtectedClipboard && !isBulkDeleteUndo)) &&
        (!hasSmartFill || isProtectedClipboard) && !clipboardPreview.isNullOrBlank()
    val showPasswordFallback = android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.R &&
        !showCloudStatus && !showVoiceError && !showVoiceDraft && !showAutofill &&
        !showClipboard && !showUndo && isPasswordField && !isTyping && prefs.inlineAutofillEnabled &&
        onOpenPasswordManager != null
    val showShot = !showCloudStatus && !showClipboard && !showVoiceError && !showVoiceDraft && !undoAvailable &&
        !showAutofill && !showPasswordFallback && !hasSmartFill &&
        recentScreenshot != null && prefs.screenshotSuggestionChip && !isTyping
    val showSuggestions = !showCloudStatus && !showVoiceError && !showVoiceDraft && !showUndo && !showShot &&
        !showAutofill && !showPasswordFallback && suggestions.isNotEmpty() &&
        (isTyping || showNextWords || hasSmartFill || suggestions.any { it.isMath || it.isShortcut || it.isGrammarFix })
    val showInlineTranslate = inlineTranslateEnabled && !voiceActive && !showAutofill && !isPasswordField && !showVoiceError && !showCloudStatus
    val middleKind = when {
        showInlineTranslate -> 5
        showCloudStatus || showVoiceError || showVoiceDraft || showUndo || showShot || showPasswordFallback -> 1
        showClipboard -> 4
        showAutofill -> 3
        showSuggestions -> 2
        else -> 0
    }
    val stripHeight = if (showAutofill || showClipboard || density.fontScale > 1.3f) {
        InlineAutofillCoordinator.computeStripHeightDp(density.fontScale).dp
    } else {
        44.dp
    }

    // Download banner resolved here (model install states are collected only
    // in this strip, not at the composition root). Same inputs as before.
    val resolvedBanner = remember(
        voiceState.missingModelNotice,
        bannerTrackedModelId,
        bannerDismissedModelId,
        prefs.activeLocale,
        prefs.voiceMultilingualCodeSwitching,
        modelInstallStates
    ) {
        resolveVoiceBannerDownloadState(
            notice = voiceState.missingModelNotice,
            trackedModelId = bannerTrackedModelId,
            dismissedModelId = bannerDismissedModelId,
            activeLocale = prefs.activeLocale,
            multilingual = prefs.voiceMultilingualCodeSwitching,
            installStates = modelInstallStates
        )
    }
    LaunchedEffect(resolvedBanner) {
        val installed = resolvedBanner as? VoiceBannerDownloadState.Installed ?: return@LaunchedEffect
        onVoiceBannerInstalled(installed.modelId)
    }

    // Avoid wrapping InlineAutofillStripHost in AnimatedContent/scaleIn(graphicsLayer), which
    // misaligns remote SurfaceView bounds & touch routing for third-party password managers.
    // Keep VoiceMicStripButton permanently mounted in the same composition slot beneath
    // VoiceToolbarRow so an in-flight push-to-talk hold survives the voiceActive transition
    // and delivers its release event, while new taps while active hit VoiceToolbarRow directly.
    Column(modifier = Modifier.fillMaxWidth()) {
        if (!voiceActive && resolvedBanner != null && resolvedBanner !is VoiceBannerDownloadState.Idle) {
            VoiceOneClickDownloadBanner(
                bannerState = resolvedBanner,
                hapticEnabled = prefs.hapticFeedback,
                onStartDownload = onStartVoiceModelDownload,
                onCancelDownload = onCancelVoiceModelDownload,
                onDismiss = onDismissVoiceBanner,
                onOpenSettings = onOpenVoiceModelDownload
            )
        }

        Box(modifier = Modifier.fillMaxWidth()) {
            val stripBlurState = remember(
                kbColors.appleLiquidGlass,
                kbColors.hardwareBlurEnabled,
                kbColors.windowBlurRadiusDp,
                prefs.highContrastKeys,
                reduceAnimations
            ) {
                resolveLiquidGlassBlurState(
                    appleLiquidGlass = kbColors.appleLiquidGlass,
                    apiLevel = Build.VERSION.SDK_INT,
                    powerSaveMode = reduceAnimations || (kbColors.appleLiquidGlass && !kbColors.hardwareBlurEnabled),
                    highContrast = prefs.highContrastKeys,
                    crossWindowBlurEnabled = kbColors.windowBlurRadiusDp > 0f
                )
            }
            if (stripBlurState.hardwareBlurEnabled) {
                // Sibling RenderEffect backdrop layer keeps InlineAutofillStripHost outside any
                // graphicsLayer (preserving remote SurfaceView bounds) and keeps text/icons sharp.
                Box(
                    modifier = Modifier
                        .matchParentSize()
                        .liquidGlassBlurLayer(stripBlurState)
                        .background(
                            Brush.verticalGradient(
                                listOf(
                                    kbColors.stripChipSurface.copy(
                                        alpha = (kbColors.stripChipSurface.alpha * 0.55f).coerceIn(0f, 1f)
                                    ),
                                    kbColors.boardBackground.copy(
                                        alpha = (kbColors.boardBackground.alpha * 0.35f).coerceIn(0f, 1f)
                                    )
                                )
                            )
                        )
                        .background(
                            Brush.verticalGradient(
                                listOf(
                                    kbColors.keyGlassHighlight.copy(
                                        alpha = (kbColors.keyGlassHighlight.alpha * 0.28f).coerceIn(0f, 1f)
                                    ),
                                    Color.Transparent
                                )
                            )
                        )
                )
            }
            if (!voiceActive) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(stripHeight)
                        .padding(start = 4.dp, end = 44.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
            FlatStripButton(
                icon = if (prefs.incognitoMode) Icons.Rounded.VisibilityOff else Icons.Rounded.GridView,
                contentDescription = stringResource(R.string.cd_tools_hub),
                hapticEnabled = prefs.hapticFeedback,
                onClick = onOpenToolsHub
            )

            if (showAutofill) {
                val showOtpChip = showOtpBesidePinnedAutofill && clipboardPreview != null && clipboardTimestamp != null
                Row(
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxHeight(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    // Single stable Compose call site so toggling the OTP chip NEVER detaches
                    // or recreates Android InlineContentView remote surfaces.
                    InlineAutofillStripHost(
                        stripState = inlineAutofillState,
                        suppressSurfaces = suppressAutofillSurfaces,
                        modifier = if (showOtpChip) {
                            Modifier.fillMaxHeight()
                        } else {
                            Modifier
                                .weight(1f)
                                .fillMaxHeight()
                        }
                    )
                    if (showOtpChip) {
                        Surface(
                            color = kbColors.actionSurface.copy(alpha = 0.32f),
                            shape = RoundedCornerShape(18.dp),
                            modifier = Modifier
                                .weight(1f)
                                .clickable(
                                    role = Role.Button,
                                    onClickLabel = stringResource(R.string.clipboard_paste_suggestion),
                                    onClick = {
                                        view.tapHaptic(prefs.hapticFeedback)
                                        onPasteClipboard(clipboardTimestamp)
                                    }
                                )
                        ) {
                            Row(
                                modifier = Modifier
                                    .padding(horizontal = 10.dp)
                                    .heightIn(min = 36.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(6.dp)
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.Key,
                                    contentDescription = null,
                                    tint = kbColors.keyText,
                                    modifier = Modifier.size(16.dp)
                                )
                                Text(
                                    text = stringResource(R.string.clipboard_verification_code, clipboardPreview),
                                    color = kbColors.keyText,
                                    fontSize = 13.sp,
                                    fontWeight = FontWeight.SemiBold,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                        }
                    }
                }
            } else {
                AnimatedContent(
                    targetState = middleKind,
                    modifier = Modifier.weight(1f),
                    transitionSpec = {
                        if (reduceAnimations) {
                            fadeIn(snap()) togetherWith fadeOut(snap())
                        } else {
                            (fadeIn(TapwingMotion.fastEffects()) +
                                scaleIn(
                                    initialScale = 0.96f,
                                    animationSpec = TapwingMotion.fastSpatial()
                                )) togetherWith fadeOut(TapwingMotion.fastEffects())
                        }
                    },
                    label = "stripMiddle"
                ) { kind ->
                    when (kind) {
                        5 -> InlineTranslateStripRow(
                            prefs = prefs,
                            inlineTranslateTargetLocale = inlineTranslateTargetLocale,
                            inlineTranslatePreview = inlineTranslatePreview,
                            inlineTranslateLoading = inlineTranslateLoading,
                            onApplyInlineTranslation = onApplyInlineTranslation,
                            onTriggerInlineTranslate = onTriggerInlineTranslate,
                            onCloseInlineTranslate = onCloseInlineTranslate
                        )
                        4 -> ClipboardStripChipRow(
                            prefs = prefs,
                            clipboardPreview = clipboardPreview,
                            clipboardTimestamp = clipboardTimestamp,
                            clipboardSensitive = clipboardSensitive,
                            clipboardVerificationCode = clipboardVerificationCode,
                            clipboardCategory = clipboardCategory,
                            onPasteClipboard = onPasteClipboard,
                            onDismissClipboard = onDismissClipboard
                        )
                        2 -> Row(verticalAlignment = Alignment.CenterVertically) {
                            Box(Modifier.weight(1f)) {
                                SuggestionCells(
                                    suggestions = suggestions.take(3),
                                    hapticEnabled = prefs.hapticFeedback,
                                    isGerman = com.tapwing.keyboard.data.KeyboardLocales.baseLang(prefs.activeLocale) == "de",
                                    autoCorrectActive = prefs.autoCorrect &&
                                        prefs.autoCorrectStrength != com.tapwing.keyboard.data.AutoCorrectStrength.OFF,
                                    onSelect = onSelectSuggestion,
                                    onLongPress = onLongPressSuggestion,
                                    onForget = onForgetSuggestion
                                )
                            }
                            if (showNextWords && undoAvailable) {
                                FlatStripButton(
                                    icon = Icons.AutoMirrored.Rounded.Undo,
                                    contentDescription = proactiveUndo.label,
                                    hapticEnabled = prefs.hapticFeedback,
                                    onClick = onTriggerUndo
                                )
                            }
                        }
                        1 -> VoiceStatusAndUndoStripRow(
                            prefs = prefs,
                            voiceState = voiceState,
                            activeCloudLabel = activeCloudLabel,
                            showCloudStatus = showCloudStatus,
                            showVoiceError = showVoiceError,
                            showVoiceDraft = showVoiceDraft,
                            showPasswordFallback = showPasswordFallback,
                            showUndo = showUndo,
                            showShot = showShot,
                            pendingVoiceDraft = pendingVoiceDraft,
                            proactiveUndo = proactiveUndo,
                            recentScreenshot = recentScreenshot,
                            pendingVoiceVocabOffer = pendingVoiceVocabOffer,
                            onRetryVoice = onRetryVoice,
                            onDismissVoiceError = onDismissVoiceError,
                            onRestoreVoiceDraft = onRestoreVoiceDraft,
                            onDismissVoiceDraft = onDismissVoiceDraft,
                            onOpenPasswordManager = onOpenPasswordManager,
                            onTriggerUndo = onTriggerUndo,
                            onDismissUndo = onDismissUndo,
                            onQuickVoicePolish = onQuickVoicePolish,
                            onShowRawTranscript = onShowRawTranscript,
                            onTapScreenshotChip = onTapScreenshotChip,
                            onTapScreenshotOcr = onTapScreenshotOcr,
                            onDismissScreenshotChip = onDismissScreenshotChip,
                            onAcceptVoiceVocabOffer = onAcceptVoiceVocabOffer,
                            onDismissVoiceVocabOffer = onDismissVoiceVocabOffer
                        )
                        else -> QuickBarRow(
                            prefs = prefs,
                            onQuickAction = { action ->
                                view.tapHaptic(prefs.hapticFeedback)
                                onQuickAction(action)
                            },
                            onLongPressQuickBar = onLongPressQuickBar,
                            onHaptic = {
                                if (prefs.hapticFeedback) {
                                    view.performHapticFeedback(HapticFeedbackConstants.LONG_PRESS)
                                }
                            }
                        )
                    }
                }
                }
                }
            }

            VoiceMicStripButton(
                contentDescription = stringResource(R.string.cd_voice_mic),
                hapticEnabled = prefs.hapticFeedback,
                onTap = onStartVoice,
                onHoldStart = onHoldStartVoice,
                onHoldRelease = onHoldReleaseVoice,
                visible = !voiceActive,
                isVoiceActive = voiceActive,
                modifier = Modifier
                    .align(Alignment.CenterEnd)
                    .padding(end = 4.dp)
            )

            if (voiceActive) {
                val allowWaveAnimation = PowerEfficiencyPolicy.shouldRunDecorativeVoiceAnimation(
                    isListening = voiceState.isListening && !voiceState.isPaused,
                    isPaused = false,
                    isPowerSaveMode = reduceAnimations
                )
                val allowDonePulse = PowerEfficiencyPolicy.shouldRunDecorativeVoiceAnimation(
                    isListening = voiceState.isListening,
                    isPaused = voiceState.isPaused,
                    isPowerSaveMode = reduceAnimations
                )
                VoiceToolbarRow(
                    prefs = prefs,
                    voiceState = voiceState,
                    voiceStateFlow = voiceStateFlow,
                    activeCloudLabel = activeCloudLabel,
                    allowWaveAnimation = allowWaveAnimation,
                    allowDonePulse = allowDonePulse,
                    onFinishVoice = onFinishVoice,
                    onCancelVoice = onCancelVoice,
                    onToggleMinimize = onToggleVoiceMinimize,
                    onTogglePause = onToggleVoicePause,
                    onToggleMultilingual = onToggleVoiceMultilingual,
                    activeStyleProfile = activeVoiceStyleProfile,
                    onCycleStyleProfile = onCycleVoiceStyleProfile
                )
            }
        }

        if (voiceActive && resolvedBanner != null) {
            VoiceOneClickDownloadBanner(
                bannerState = resolvedBanner,
                hapticEnabled = prefs.hapticFeedback,
                onStartDownload = onStartVoiceModelDownload,
                onCancelDownload = onCancelVoiceModelDownload,
                onDismiss = onDismissVoiceBanner,
                onOpenSettings = onOpenVoiceModelDownload
            )
        }
    }
}
