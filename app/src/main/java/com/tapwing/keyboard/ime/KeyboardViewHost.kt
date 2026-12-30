// SPDX-License-Identifier: GPL-3.0-or-later

package com.tapwing.keyboard.ime

import android.content.Intent
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.ComposeView
import androidx.compose.ui.platform.ViewCompositionStrategy
import androidx.lifecycle.LifecycleOwner
import androidx.lifecycle.ViewModelStoreOwner
import androidx.savedstate.SavedStateRegistryOwner
import com.tapwing.keyboard.R
import com.tapwing.keyboard.ai.CloudProviderPolicy
import com.tapwing.keyboard.ai.LocalModelCatalog
import com.tapwing.keyboard.ai.WritingAction
import com.tapwing.keyboard.ai.WritingToolsEngine
import com.tapwing.keyboard.ai.WritingToolsOutput
import com.tapwing.keyboard.clipboard.ClipboardCategory
import com.tapwing.keyboard.data.AiProviderType
import com.tapwing.keyboard.data.KeyboardLocales
import com.tapwing.keyboard.settings.SettingsActivity
import com.tapwing.keyboard.ui.keyboard.KeyboardPanelMode
import com.tapwing.keyboard.ui.keyboard.TapwingKeyboardRoot
import com.tapwing.keyboard.undo.UndoReason
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

internal fun createKeyboardComposeView(
    bridge: KeyboardServiceBridge,
    lifecycleOwner: LifecycleOwner,
    viewModelStoreOwner: ViewModelStoreOwner,
    savedStateRegistryOwner: SavedStateRegistryOwner
): ComposeView = ComposeView(bridge.context).apply {
    setViewCompositionStrategy(ViewCompositionStrategy.DisposeOnViewTreeLifecycleDestroyed)
    attachViewTreeOwners(this, lifecycleOwner, viewModelStoreOwner, savedStateRegistryOwner)
    setContent {
        val prefs = bridge.prefs
        val ui = bridge.uiState
        // No flow is collected at this root: voice/clips/install-state
        // collection happens in leaf composables (SuggestionStrip,
        // VoiceToolbarRow, ClipboardPanel), so a 20 Hz rmsDb emission
        // never invalidates this composition or KeyboardGrid.
        var trackedBannerModelId by remember { mutableStateOf<String?>(null) }
        var dismissedBannerModelId by remember { mutableStateOf<String?>(null) }
        val pasteChip = bridge.clipboardController.pasteSuggestion
        val recentShot = bridge.clipboardController.recentScreenshot
            .takeIf { !ui.privateEditor && !prefs.incognitoMode }

        LaunchedEffect(ui.panelMode) {
            bridge.syncBackCallback(ui.panelMode)
        }

        var lastTranslatedHash by remember { mutableStateOf<Int?>(null) }
        var lastAppliedInlineTranslation by remember { mutableStateOf<String?>(null) }
        var inlineTranslateTextRevision by remember { mutableIntStateOf(0) }

        fun bumpInlineTranslateRevisionIfActive() {
            if (bridge.uiState.inlineTranslateEnabled) {
                inlineTranslateTextRevision++
            }
        }

        suspend fun runInlineTranslationNow(targetLocale: String, allowCloud: Boolean) {
            val snapshot = bridge.editorController.snapshot
            val isSensitive = snapshot.privateEditor || bridge.prefs.incognitoMode || snapshot.isPasswordField
            if (isSensitive || !snapshot.languageToolsAllowed) {
                bridge.updateUiState { it.copy(inlineTranslatePreview = "", inlineTranslateLoading = false) }
                return
            }
            val rawSafePrimary = WritingToolsCoordinator.sanitizeProviderForPrivacy(bridge.prefs.aiProvider, bridge.prefs, snapshot.privateEditor)
            val rawSafeFallback = WritingToolsCoordinator.sanitizeProviderForPrivacy(bridge.prefs.aiFallbackProvider, bridge.prefs, snapshot.privateEditor)
            if (!allowCloud && rawSafePrimary in WritingToolsEngine.CLOUD_PROVIDERS) {
                bridge.updateUiState { it.copy(inlineTranslateLoading = false) }
                return
            }
            val safeFallback = if (!allowCloud && rawSafeFallback in WritingToolsEngine.CLOUD_PROVIDERS) {
                AiProviderType.LOCAL_RULES
            } else {
                rawSafeFallback
            }
            val beforeRaw = bridge.currentInputConnection()?.safeGetSurroundingSnapshot(240, 0)?.before.orEmpty()
            val trailingLine = beforeRaw.substringAfterLast('\n').trim()
            if (trailingLine.length < 2) {
                bridge.updateUiState { it.copy(inlineTranslatePreview = "", inlineTranslateLoading = false) }
                return
            }
            lastTranslatedHash = trailingLine.hashCode()
            bridge.updateUiState { it.copy(inlineTranslateLoading = true) }
            val translatePrefs = bridge.prefs.copy(activeLocale = targetLocale, aiProvider = rawSafePrimary, aiFallbackProvider = safeFallback)
            val appPkg = if (bridge.prefs.perAppLearningEnabled) snapshot.packageName else null
            val out = withContext(Dispatchers.IO) {
                bridge.writingToolsEngine.runAction(
                    sourceText = trailingLine,
                    action = WritingAction.TRANSLATE,
                    prefs = translatePrefs,
                    appPackage = appPkg
                )
            }
            if (!bridge.uiState.inlineTranslateEnabled || bridge.editorController.snapshot.generation != snapshot.generation) {
                bridge.updateUiState { it.copy(inlineTranslateLoading = false) }
                return
            }
            bridge.updateUiState {
                it.copy(
                    inlineTranslateLoading = false,
                    inlineTranslatePreview = out.rewrittenText.trim()
                )
            }
        }

        LaunchedEffect(
            ui.inlineTranslateEnabled,
            ui.inlineTranslateTargetLocale,
            ui.panelMode,
            ui.editorGeneration,
            inlineTranslateTextRevision,
            prefs.aiProvider,
            prefs.incognitoMode,
            ui.privateEditor,
            prefs.consentedCloudProviders
        ) {
            if (!ui.inlineTranslateEnabled || ui.panelMode != KeyboardPanelMode.KEYS) return@LaunchedEffect
            val snapshot = bridge.editorController.snapshot
            val isSensitive = snapshot.privateEditor || prefs.incognitoMode || snapshot.isPasswordField
            if (isSensitive || !snapshot.languageToolsAllowed) {
                bridge.updateUiState { it.copy(inlineTranslatePreview = "", inlineTranslateLoading = false) }
                return@LaunchedEffect
            }
            if (!isLocalInlineTranslateProvider(prefs, isSensitive)) {
                return@LaunchedEffect
            }
            val beforeRaw = bridge.currentInputConnection()?.safeGetSurroundingSnapshot(240, 0)?.before.orEmpty()
            val trailingLine = beforeRaw.substringAfterLast('\n')
            if (!shouldAutoRunInlineTranslate(
                    inlineTranslateEnabled = ui.inlineTranslateEnabled,
                    panelMode = ui.panelMode,
                    isSensitiveOrIncognito = isSensitive,
                    languageToolsAllowed = snapshot.languageToolsAllowed,
                    prefs = prefs,
                    trailingLine = trailingLine,
                    lastTranslatedHash = lastTranslatedHash,
                    lastAppliedTranslation = lastAppliedInlineTranslation
                )
            ) {
                if (trailingLine.trim().length < 2) {
                    lastTranslatedHash = null
                    bridge.updateUiState { it.copy(inlineTranslatePreview = "", inlineTranslateLoading = false) }
                }
                return@LaunchedEffect
            }
            kotlinx.coroutines.delay(600L)
            val latestSnapshot = bridge.editorController.snapshot
            val latestSensitive = latestSnapshot.privateEditor || bridge.prefs.incognitoMode || latestSnapshot.isPasswordField
            val latestTrailing = bridge.currentInputConnection()
                ?.safeGetSurroundingSnapshot(240, 0)
                ?.before
                .orEmpty()
                .substringAfterLast('\n')
            if (shouldAutoRunInlineTranslate(
                    inlineTranslateEnabled = bridge.uiState.inlineTranslateEnabled,
                    panelMode = bridge.uiState.panelMode,
                    isSensitiveOrIncognito = latestSensitive,
                    languageToolsAllowed = latestSnapshot.languageToolsAllowed,
                    prefs = bridge.prefs,
                    trailingLine = latestTrailing,
                    lastTranslatedHash = lastTranslatedHash,
                    lastAppliedTranslation = lastAppliedInlineTranslation
                )
            ) {
                runInlineTranslationNow(bridge.uiState.inlineTranslateTargetLocale, allowCloud = false)
            }
        }

        fun safeRunPanelAction(block: () -> Unit) {
            try {
                block()
            } catch (ex: Exception) {
                android.util.Log.w("TapwingIME", "Recovered from panel error: ${ex.javaClass.simpleName}")
                bridge.updateUiState { it.copy(panelMode = KeyboardPanelMode.KEYS) }
            }
        }

        fun openWritingTools() = bridge.writingCoordinator.openWritingTools(
            prefs = bridge.prefs,
            languageToolsAllowed = bridge.editorController.snapshot.languageToolsAllowed,
            connectionProvider = bridge::currentInputConnection,
            onPanelChange = { mode -> bridge.updateUiState { it.copy(panelMode = mode) } },
            onStateSync = bridge::syncWritingUiState
        )

        fun openClipboard() {
            val isPrivate = bridge.editorController.snapshot.privateEditor || bridge.prefs.incognitoMode
            if (!isPrivate) {
                if (bridge.clipboardAllowed()) {
                    bridge.syncClipboard(updateStrip = false)
                }
                bridge.updateUiState { it.copy(panelMode = KeyboardPanelMode.CLIPBOARD) }
            }
        }

        fun openTranslate() {
            if (!bridge.editorController.snapshot.languageToolsAllowed) return
            bridge.updateUiState { it.copy(panelMode = KeyboardPanelMode.TRANSLATE) }
        }

        fun openSnippets() {
            bridge.updateUiState {
                it.copy(snippets = bridge.activeDictionaryStore().listSnippets(), panelMode = KeyboardPanelMode.SNIPPETS)
            }
        }

        fun launchSettings() {
            bridge.context.startActivity(
                Intent(bridge.context, SettingsActivity::class.java).apply { addFlags(Intent.FLAG_ACTIVITY_NEW_TASK) }
            )
        }

        val inputCallbacks = remember(bridge) { buildKeyboardInputCallbacks(bridge) { bumpInlineTranslateRevisionIfActive() } }
        val clipboardCallbacks = remember(bridge) { buildClipboardCallbacks(bridge) }
        val voiceCallbacks = remember(bridge) {
            buildVoiceCallbacks(
                bridge = bridge,
                getTrackedBannerModelId = { trackedBannerModelId },
                onSetTrackedBannerModelId = { trackedBannerModelId = it },
                onSetDismissedBannerModelId = { dismissedBannerModelId = it }
            )
        }
        val panelCallbacks = remember(bridge) {
            buildPanelNavigationCallbacks(
                bridge = bridge,
                onSetLastTranslatedHash = { lastTranslatedHash = it },
                onSetLastAppliedInlineTranslation = { lastAppliedInlineTranslation = it },
                onRunInlineTranslationNow = { target, allowCloud -> runInlineTranslationNow(target, allowCloud) }
            )
        }

        val onTranslateSpeech: suspend (String, String, String) -> WritingToolsOutput = remember(bridge) {
            { sourceText, sourceLocale, targetLocale ->
                val snapshot = bridge.editorController.snapshot
                if (snapshot.privateEditor || bridge.prefs.incognitoMode || !snapshot.languageToolsAllowed) {
                    bridge.voiceCoordinator.cancelPendingSpeechTranslation()
                    WritingToolsOutput(
                        rewrittenText = "",
                        badge = "On-Device",
                        fallbackNote = bridge.context.getString(R.string.ai_fallback_offline)
                    )
                } else {
                    bridge.voiceCoordinator.previewSpeechTranslation(
                        transcript = sourceText,
                        sourceLanguage = sourceLocale,
                        targetLanguage = targetLocale
                    ).fold(
                        onSuccess = { state ->
                            val badge = when {
                                state.isLocal -> "On-Device"
                                state.usedCloudProvider != null -> CloudProviderPolicy.badgeLabelFor(state.usedCloudProvider)
                                else -> "On-Device"
                            }
                            WritingToolsOutput(
                                rewrittenText = state.translatedText,
                                badge = badge,
                                fallbackNote = state.errorMessage
                            )
                        },
                        onFailure = { error ->
                            WritingToolsOutput(
                                rewrittenText = "",
                                badge = "On-Device",
                                fallbackNote = error.message ?: bridge.context.getString(R.string.ai_fallback_offline)
                            )
                        }
                    )
                }
            }
        }
        val onStartVoiceDictation: ((onTranscript: (String) -> Unit, onError: (String?) -> Unit) -> Unit) = remember(bridge) {
            { onTranscript, onError ->
                bridge.voiceCoordinator.startDetachedDictation(
                    onTranscript = onTranscript,
                    onError = onError
                )
            }
        }
        val onStopVoiceDictation: () -> Unit = remember(bridge) {
            { bridge.voiceCoordinator.stopDetachedDictation() }
        }
        val onCancelVoiceDictation: () -> Unit = remember(bridge) {
            {
                bridge.voiceCoordinator.cancelDetachedDictation()
                bridge.voiceCoordinator.cancelPendingSpeechTranslation()
            }
        }
        val onCommitTranslatedWithUndo: (String, String) -> Unit = remember(bridge) {
            { translatedText, _ ->
                val snapshot = bridge.editorController.snapshot
                if (!snapshot.privateEditor && snapshot.interactiveTypingAllowed) {
                    val pending = bridge.voiceCoordinator.currentSpeechTranslationState()
                    val committed = if (pending.hasPendingPreview &&
                        pending.translatedText.trim() == translatedText.trim()
                    ) {
                        bridge.voiceCoordinator.commitPendingSpeechTranslation()
                    } else if (translatedText.isNotBlank()) {
                        val de = KeyboardLocales.baseLang(bridge.prefs.activeLocale) == "de"
                        bridge.textCoordinator.commitTextWithUndo(
                            bridge.textInputHost,
                            bridge.currentTarget(),
                            translatedText,
                            UndoReason.VOICE_INSERT,
                            if (de) "Übersetzung rückgängig" else "Undo translation"
                        )
                    } else {
                        false
                    }
                    if (!committed) {
                        bridge.voiceCoordinator.cancelPendingSpeechTranslation()
                    }
                } else {
                    bridge.voiceCoordinator.cancelPendingSpeechTranslation()
                }
            }
        }
        val onUndoCommittedTranslation: () -> Boolean = remember(bridge) {
            {
                if (bridge.voiceCoordinator.currentSpeechTranslationState().canUndo) {
                    bridge.voiceCoordinator.undoLastSpeechTranslation()
                } else {
                    bridge.textCoordinator.performUndoWithSideEffects(
                        bridge.textInputHost,
                        bridge.currentTarget()
                    )
                }
            }
        }

        TapwingKeyboardRoot(
            prefs = prefs,
            panelMode = ui.panelMode,
            layoutPage = ui.layoutPage,
            shiftState = ui.shiftState,
            imeActionLabel = ui.imeActionLabel,
            fieldContext = ui.fieldContext,
            isPasswordField = ui.isPasswordField,
            suggestions = ui.suggestions,
            isTyping = ui.isTyping,
            proactiveUndo = ui.proactiveUndo,
            recentScreenshot = recentShot,
            clipboardPreview = bridge.clipboardController.previewText(),
            clipboardTimestamp = pasteChip?.timestampMs,
            clipboardVerificationCode = pasteChip?.isVerificationCode == true,
            clipboardSensitive = pasteChip?.isSensitive == true,
            clipboardCategory = pasteChip?.category ?: ClipboardCategory.TEXT,
            inlineAutofillState = bridge.autofillCoordinator.stripState,
            snippets = ui.snippets,
            recentEmojis = ui.recentEmojis,
            emojiSkinTones = ui.emojiSkinTones,
            voiceStateFlow = bridge.voiceCoordinator.voiceController.state,
            writingSourceText = ui.writingSourceText,
            writingOutput = ui.writingOutput,
            writingLoading = ui.writingLoading,
            writingAction = ui.writingAction,
            activeCloudLabel = ui.activeCloudLabel,
            clipsFlow = bridge.clipboardController.clipboardStore.items,
            clipsAllowed = bridge.clipboardAllowed(),
            textEditSelectionActive = ui.textEditSelectionActive,
            reduceAnimations = ui.isPowerSaveMode || ui.isSystemAnimationsDisabled,
            pendingVoiceDraft = ui.pendingVoiceDraft,
            pendingVoiceVocabOffer = ui.pendingVoiceVocabOffer,
            modelInstallStatesFlow = bridge.modelManager.states,
            bannerTrackedModelId = trackedBannerModelId,
            bannerDismissedModelId = dismissedBannerModelId,
            onVoiceBannerInstalled = { modelId ->
                val spec = LocalModelCatalog.findById(modelId)
                bridge.updatePref { current ->
                    when {
                        spec?.kind?.isAudioLlm == true -> current.copy(selectedAudioLlmModelId = modelId)
                        else -> current.copy(selectedWhisperModelId = modelId)
                    }
                }
                bridge.scope.launch {
                    kotlinx.coroutines.delay(3_200L)
                    if (trackedBannerModelId == modelId) {
                        trackedBannerModelId = null
                    }
                }
            },
            inlineTranslateEnabled = ui.inlineTranslateEnabled,
            inlineTranslateTargetLocale = ui.inlineTranslateTargetLocale,
            inlineTranslatePreview = ui.inlineTranslatePreview,
            inlineTranslateLoading = ui.inlineTranslateLoading,
            editorGeneration = ui.editorGeneration,
            onTranslateSpeech = onTranslateSpeech,
            onStartVoiceDictation = onStartVoiceDictation,
            onStopVoiceDictation = onStopVoiceDictation,
            onCancelVoiceDictation = onCancelVoiceDictation,
            onCommitTranslatedWithUndo = onCommitTranslatedWithUndo,
            onUndoCommittedTranslation = onUndoCommittedTranslation,
            inputCallbacks = inputCallbacks,
            clipboardCallbacks = clipboardCallbacks,
            voiceCallbacks = voiceCallbacks,
            panelCallbacks = panelCallbacks
        )
    }
}
