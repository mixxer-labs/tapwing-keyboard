// SPDX-License-Identifier: MIT

package com.tapwing.keyboard.ime

import android.content.Intent
import com.tapwing.keyboard.R
import com.tapwing.keyboard.ai.LocalModelCatalog
import com.tapwing.keyboard.ai.WritingAction
import com.tapwing.keyboard.ai.WritingToolsOutput
import com.tapwing.keyboard.data.KeyboardLocales
import com.tapwing.keyboard.data.OneHandedMode
import com.tapwing.keyboard.data.QuickBarAction
import com.tapwing.keyboard.settings.SettingsActivity
import com.tapwing.keyboard.ui.keyboard.PanelNavigationCallbacks
import com.tapwing.keyboard.ui.keyboard.VoiceCallbacks
import com.tapwing.keyboard.ui.keyboard.KeyboardPanelMode
import com.tapwing.keyboard.undo.UndoReason
import kotlinx.coroutines.launch

internal fun buildVoiceCallbacks(
    bridge: KeyboardServiceBridge,
    getTrackedBannerModelId: () -> String?,
    onSetTrackedBannerModelId: (String?) -> Unit,
    onSetDismissedBannerModelId: (String?) -> Unit
): VoiceCallbacks =
VoiceCallbacks(
    onStartVoice = bridge.voiceCoordinator::handleMicClicked,
    onHoldStartVoice = bridge.voiceCoordinator::handleMicHoldStart,
    onHoldReleaseVoice = bridge.voiceCoordinator::handleMicHoldRelease,
    onVoiceOnboardingGetStarted = {
        bridge.updatePref { it.copy(voiceOnboardingSeen = true) }
        bridge.updateUiState { it.copy(panelMode = KeyboardPanelMode.KEYS) }
        bridge.voiceCoordinator.startVoice()
    },
    onFinishVoice = { bridge.voiceCoordinator.voiceController.finishAndCommit() },
    onCancelVoice = { bridge.voiceCoordinator.cancel() },
    onToggleVoiceMinimize = { bridge.voiceCoordinator.voiceController.toggleMinimized() },
    onToggleVoicePause = { bridge.voiceCoordinator.voiceController.togglePause() },
    onToggleVoiceMultilingual = bridge.voiceCoordinator::toggleMultilingual,
    activeVoiceStyleProfile = bridge.voiceCoordinator.currentStyleOverrideOrDetected(),
    onCycleVoiceStyleProfile = bridge.voiceCoordinator::cycleStyleProfile,
    onQuickVoicePolish = bridge.voiceCoordinator::runQuickVoicePolish,
    onShowRawTranscript = bridge.voiceCoordinator::applyRawTranscriptSwap,
    onDismissVoiceError = { bridge.voiceCoordinator.voiceController.clearError() },
    onRetryVoice = bridge.voiceCoordinator::retryLastVoice,
    onOpenVoiceModelDownload = {
        bridge.voiceCoordinator.cancel(keepRotationResume = false)
        val intent = Intent(bridge.context, SettingsActivity::class.java)
            .putExtra(SettingsActivity.EXTRA_INITIAL_ROUTE, com.tapwing.keyboard.settings.SettingsRoute.VOICE.name)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        bridge.context.startActivity(intent)
    },
    onStartVoiceModelDownload = { modelId ->
        onSetDismissedBannerModelId(null)
        onSetTrackedBannerModelId(modelId)
        LocalModelCatalog.findById(modelId)?.let { spec ->
            bridge.modelManager.startDownload(spec)
        }
    },
    onCancelVoiceModelDownload = { modelId ->
        bridge.modelManager.cancelDownload(modelId)
        onSetTrackedBannerModelId(null)
    },
    onDismissVoiceBanner = { modelId ->
        onSetDismissedBannerModelId(modelId)
        if (getTrackedBannerModelId() == modelId) {
            onSetTrackedBannerModelId(null)
        }
    },
    onRestoreVoiceDraft = {
        val draft = bridge.uiState.pendingVoiceDraft
        bridge.updateUiState { it.copy(pendingVoiceDraft = null) }
        if (!draft.isNullOrBlank()) {
            bridge.textCoordinator.commitTextWithUndo(
                bridge.textInputHost,
                bridge.currentTarget(),
                draft,
                UndoReason.VOICE_INSERT
            )
        }
    },
    onDismissVoiceDraft = {
        bridge.updateUiState { it.copy(pendingVoiceDraft = null) }
    },
    onAcceptVoiceVocabOffer = { heard, corrected ->
        bridge.voiceCoordinator.acceptVoiceVocabOffer(heard, corrected)
    },
    onDismissVoiceVocabOffer = {
        bridge.voiceCoordinator.dismissVoiceVocabOffer()
    }
)

internal fun buildPanelNavigationCallbacks(
    bridge: KeyboardServiceBridge,
    onSetLastTranslatedHash: (Int?) -> Unit,
    onSetLastAppliedInlineTranslation: (String?) -> Unit,
    onRunInlineTranslationNow: suspend (String, Boolean) -> Unit
): PanelNavigationCallbacks =
PanelNavigationCallbacks(
    onOpenToolsHub = { bridge.updateUiState { it.copy(panelMode = KeyboardPanelMode.TOOLS_HUB) } },
    onOpenCustomizeBar = { bridge.updateUiState { it.copy(panelMode = KeyboardPanelMode.CUSTOMIZE_BAR) } },
    onQuickAction = { action ->
        safeRunPanelAction(bridge) {
            when (action) {
                QuickBarAction.WRITING_TOOLS -> openWritingTools(bridge)
                QuickBarAction.CLIPBOARD -> openClipboard(bridge)
                QuickBarAction.TEXT_EDIT -> bridge.updateUiState { it.copy(panelMode = KeyboardPanelMode.TEXT_EDIT) }
                QuickBarAction.SETTINGS -> launchSettings(bridge)
                QuickBarAction.RESIZE -> bridge.updateUiState { it.copy(panelMode = KeyboardPanelMode.RESIZE) }
                QuickBarAction.EMOJI -> bridge.updateUiState { it.copy(panelMode = KeyboardPanelMode.EMOJI) }
                QuickBarAction.ONE_HANDED -> bridge.cycleOneHanded()
                QuickBarAction.INCOGNITO -> {
                    bridge.updatePref { it.copy(incognitoMode = !it.incognitoMode) }
                    bridge.updateUiState { it.copy(panelMode = KeyboardPanelMode.KEYS) }
                }
                QuickBarAction.APPLE_MODE -> bridge.updatePref { it.copy(appleModeEnabled = !it.appleModeEnabled) }
                QuickBarAction.LANGUAGE -> bridge.toggleLocale()
                QuickBarAction.UNDO -> {
                    bridge.textCoordinator.performUndoWithSideEffects(
                        bridge.textInputHost,
                        bridge.currentTarget(),
                        allowHostUndo = true
                    )
                }
                QuickBarAction.SNIPPETS -> openSnippets(bridge)
                QuickBarAction.TRANSLATE -> openTranslate(bridge)
            }
        }
    },
    onUpdateQuickBar = { list -> bridge.updatePref { it.copy(quickBarActions = list) } },
    onResetQuickBar = { bridge.updatePref { it.copy(quickBarActions = QuickBarAction.DEFAULT_ACTIONS) } },
    onCloseSubPanel = {
        if (bridge.uiState.panelMode == KeyboardPanelMode.TRANSLATE) {
            bridge.voiceCoordinator.cancelPendingSpeechTranslation()
        }
        bridge.updateUiState { it.copy(textEditSelectionActive = false, panelMode = KeyboardPanelMode.KEYS) }
    },
    onOpenWritingTools = { openWritingTools(bridge) },
    onOpenTranslate = { openTranslate(bridge) },
    onTranslateText = { sourceText, targetLocale ->
        val snapshot = bridge.editorController.snapshot
        if (snapshot.privateEditor || !snapshot.languageToolsAllowed) {
            WritingToolsOutput(
                rewrittenText = "",
                badge = "On-Device",
                fallbackNote = bridge.context.getString(R.string.ai_fallback_offline)
            )
        } else {
            val safePrimary = WritingToolsCoordinator.sanitizeProviderForPrivacy(
                bridge.prefs.aiProvider,
                bridge.prefs,
                snapshot.privateEditor
            )
            val safeFallback = WritingToolsCoordinator.sanitizeProviderForPrivacy(
                bridge.prefs.aiFallbackProvider,
                bridge.prefs,
                snapshot.privateEditor
            )
            val translatePrefs = bridge.prefs.copy(
                activeLocale = targetLocale,
                aiProvider = safePrimary,
                aiFallbackProvider = safeFallback
            )
            val appPkg = if (bridge.prefs.perAppLearningEnabled) snapshot.packageName else null
            bridge.writingToolsEngine.runAction(
                sourceText = sourceText,
                action = WritingAction.TRANSLATE,
                prefs = translatePrefs,
                appPackage = appPkg
            )
        }
    },
    onCommitTranslatedText = { translated ->
        if (translated.isNotBlank()) {
            bridge.textCoordinator.commitTextWithUndo(
                bridge.textInputHost,
                bridge.currentTarget(),
                translated
            )
        }
        bridge.updateUiState { it.copy(panelMode = KeyboardPanelMode.KEYS) }
    },
    onWritingOnboardingContinue = {
        bridge.updatePref { it.copy(aiOnboardingSeen = true) }
        bridge.writingCoordinator.openWritingToolsScreen(
            languageToolsAllowed = bridge.editorController.snapshot.languageToolsAllowed,
            connectionProvider = bridge::currentInputConnection,
            onPanelChange = { mode -> bridge.updateUiState { it.copy(panelMode = mode) } },
            onStateSync = bridge::syncWritingUiState
        )
    },
    onRunWritingAction = { action: WritingAction ->
        bridge.writingCoordinator.runWritingAction(
            action = action,
            prefs = bridge.prefs,
            editorSnapshot = bridge.editorController.snapshot,
            scope = bridge.scope,
            writingToolsEngine = bridge.writingToolsEngine,
            dictionaryStore = bridge.activeDictionaryStore(),
            connectionProvider = bridge::currentInputConnection,
            editorGenerationProvider = { bridge.editorController.snapshot.generation },
            onStateSync = bridge::syncWritingUiState
        )
    },
    onApplyWritingResult = { rewritten ->
        bridge.writingCoordinator.applyResult(
            rewritten = rewritten,
            prefs = bridge.prefs,
            languageToolsAllowed = bridge.editorController.snapshot.languageToolsAllowed,
            connectionProvider = bridge::currentInputConnection,
            onRecordUndo = { before, after, reason, label ->
                bridge.currentTarget()?.let {
                    bridge.textCoordinator.recordEditorUndo(bridge.textInputHost, it, before, after, reason, label)
                }
            },
            onPanelChange = { mode -> bridge.updateUiState { it.copy(panelMode = mode) } },
            onStateSync = bridge::syncWritingUiState,
            onRefreshContext = {
                bridge.textCoordinator.refreshContextAndSuggestions(bridge.textInputHost, bridge.currentTarget())
            }
        )
    },
    onOpenClipboard = { openClipboard(bridge) },
    onOpenSnippets = { openSnippets(bridge) },
    onOpenResize = { bridge.updateUiState { it.copy(panelMode = KeyboardPanelMode.RESIZE) } },
    onUpdateScalePercent = { pct -> bridge.updatePref { it.copy(keyboardScalePercent = pct) } },
    onUpdateBottomLiftDp = { dp -> bridge.updatePref { it.copy(keyboardBottomLiftDp = dp) } },
    onResetResize = {
        bridge.updatePref {
            it.copy(
                keyboardScalePercent = 100,
                keyboardBottomLiftDp = 0,
                oneHandedMode = OneHandedMode.OFF
            )
        }
    },
    onOpenTextEdit = { bridge.updateUiState { it.copy(panelMode = KeyboardPanelMode.TEXT_EDIT) } },
    onOpenEmoji = { bridge.updateUiState { it.copy(panelMode = KeyboardPanelMode.EMOJI) } },
    onCycleOneHanded = bridge::cycleOneHanded,
    onSetOneHandedMode = { mode -> bridge.updatePref { it.copy(oneHandedMode = mode) } },
    onToggleOneHandedSide = bridge::swapOneHandedSide,
    onExitOneHanded = { bridge.updatePref { it.copy(oneHandedMode = OneHandedMode.OFF) } },
    onToggleIncognito = {
        bridge.updatePref { it.copy(incognitoMode = !it.incognitoMode) }
        bridge.updateUiState { it.copy(panelMode = KeyboardPanelMode.KEYS) }
    },
    onToggleAppleMode = { bridge.updatePref { it.copy(appleModeEnabled = !it.appleModeEnabled) } },
    onOpenSettings = { launchSettings(bridge) },
    onOpenPasswordManager = {
        AutofillProviderInspector.launchActiveOrInstalledPasswordManager(bridge.context)
    },
    onEnableInlineTranslate = { targetLocale ->
        onSetLastTranslatedHash(null)
        onSetLastAppliedInlineTranslation(null)
        bridge.updateUiState {
            it.copy(
                panelMode = KeyboardPanelMode.KEYS,
                inlineTranslateEnabled = true,
                inlineTranslateTargetLocale = targetLocale,
                inlineTranslatePreview = ""
            )
        }
    },
    onTriggerInlineTranslate = {
        onSetLastAppliedInlineTranslation(null)
        bridge.scope.launch {
            onRunInlineTranslationNow(bridge.uiState.inlineTranslateTargetLocale, true)
        }
    },
    onApplyInlineTranslation = {
        val translated = bridge.uiState.inlineTranslatePreview
        if (translated.isNotBlank()) {
            val de = KeyboardLocales.baseLang(bridge.prefs.activeLocale) == "de"
            val applied = bridge.textCoordinator.applyInlineTranslation(
                host = bridge.textInputHost,
                target = bridge.currentTarget(),
                translatedText = translated,
                undoLabel = if (de) "Übersetzung rückgängig" else "Undo translation"
            )
            if (applied) {
                onSetLastAppliedInlineTranslation(translated.trim())
                onSetLastTranslatedHash(translated.trim().hashCode())
            }
            bridge.updateUiState { it.copy(inlineTranslatePreview = "") }
        }
    },
    onCloseInlineTranslate = {
        onSetLastTranslatedHash(null)
        onSetLastAppliedInlineTranslation(null)
        bridge.updateUiState {
            it.copy(
                inlineTranslateEnabled = false,
                inlineTranslatePreview = "",
                inlineTranslateLoading = false
            )
        }
    },
    onHideKeyboard = bridge::hideKeyboard
)

internal fun safeRunPanelAction(bridge: KeyboardServiceBridge, block: () -> Unit) {
    try {
        block()
    } catch (ex: Exception) {
        android.util.Log.w("TapwingIME", "Recovered from panel error: ${ex.javaClass.simpleName}")
        bridge.updateUiState { it.copy(panelMode = KeyboardPanelMode.KEYS) }
    }
}

internal fun openWritingTools(bridge: KeyboardServiceBridge) = bridge.writingCoordinator.openWritingTools(
    prefs = bridge.prefs,
    languageToolsAllowed = bridge.editorController.snapshot.languageToolsAllowed,
    connectionProvider = bridge::currentInputConnection,
    onPanelChange = { mode -> bridge.updateUiState { it.copy(panelMode = mode) } },
    onStateSync = bridge::syncWritingUiState
)

internal fun openClipboard(bridge: KeyboardServiceBridge) {
    val isPrivate = bridge.editorController.snapshot.privateEditor || bridge.prefs.incognitoMode
    if (!isPrivate) {
        if (bridge.clipboardAllowed()) {
            bridge.syncClipboard(updateStrip = false)
        }
        bridge.updateUiState { it.copy(panelMode = KeyboardPanelMode.CLIPBOARD) }
    }
}

internal fun openTranslate(bridge: KeyboardServiceBridge) {
    if (!bridge.editorController.snapshot.languageToolsAllowed) return
    bridge.updateUiState { it.copy(panelMode = KeyboardPanelMode.TRANSLATE) }
}

internal fun openSnippets(bridge: KeyboardServiceBridge) {
    bridge.updateUiState {
        it.copy(snippets = bridge.activeDictionaryStore().listSnippets(), panelMode = KeyboardPanelMode.SNIPPETS)
    }
}

internal fun launchSettings(bridge: KeyboardServiceBridge) {
    bridge.context.startActivity(
        Intent(bridge.context, SettingsActivity::class.java).apply { addFlags(Intent.FLAG_ACTIVITY_NEW_TASK) }
    )
}
