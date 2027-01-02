// SPDX-License-Identifier: MIT

package com.tapwing.keyboard.ime

import android.content.Context
import android.view.inputmethod.InputConnection
import com.tapwing.keyboard.ai.AiModelCatalog
import com.tapwing.keyboard.ai.CleanupPromptBuilder
import com.tapwing.keyboard.ai.CloudConsent
import com.tapwing.keyboard.ai.CloudProviderPolicy
import com.tapwing.keyboard.ai.GeminiNanoClient
import com.tapwing.keyboard.ai.LocalModelManager
import com.tapwing.keyboard.ai.NanoAvailability
import com.tapwing.keyboard.ai.ConnectionPreWarmer
import com.tapwing.keyboard.ai.WritingAction
import com.tapwing.keyboard.ai.WritingToolsEngine
import com.tapwing.keyboard.data.AiProviderType
import com.tapwing.keyboard.data.KeyboardLocales
import com.tapwing.keyboard.data.SecureKeyStorage
import com.tapwing.keyboard.data.TapwingPrefs
import com.tapwing.keyboard.data.TypingStatsStore
import com.tapwing.keyboard.data.VoiceDictationMode
import com.tapwing.keyboard.data.VoiceEngineMode
import com.tapwing.keyboard.data.VoiceEngineTierPreference
import com.tapwing.keyboard.data.VoiceProcessingMode
import com.tapwing.keyboard.dictionary.AdaptiveDictionaryStore
import com.tapwing.keyboard.dictionary.BavarianVocabulary
import com.tapwing.keyboard.stt.AppStyleProfiles
import com.tapwing.keyboard.stt.SttAction
import com.tapwing.keyboard.stt.SttAudioPreparer
import com.tapwing.keyboard.stt.SttGesture
import com.tapwing.keyboard.stt.SttPipelineMode
import com.tapwing.keyboard.stt.SttVocabularySelector
import com.tapwing.keyboard.ui.keyboard.KeyboardPanelMode
import com.tapwing.keyboard.undo.UndoReason
import com.tapwing.keyboard.voice.AtomicVoiceCommitFormatter
import com.tapwing.keyboard.voice.CloudDictation
import com.tapwing.keyboard.voice.CloudSpeechProvider
import com.tapwing.keyboard.voice.DictationContextPolicy
import com.tapwing.keyboard.voice.DictationFidelityGuard
import com.tapwing.keyboard.voice.GeminiLiveConfig
import com.tapwing.keyboard.voice.NaturalVoiceCleaner
import com.tapwing.keyboard.voice.ResolvedVoiceTier
import com.tapwing.keyboard.voice.TapwingVoiceController
import com.tapwing.keyboard.voice.VoiceCleanupEngine
import com.tapwing.keyboard.voice.VoiceCommandResult
import com.tapwing.keyboard.voice.VoiceEditExecutor
import com.tapwing.keyboard.voice.VoiceEditOp
import com.tapwing.keyboard.voice.VoiceEditScope
import com.tapwing.keyboard.voice.VoiceEngineTierSelector
import com.tapwing.keyboard.voice.VoicePipelinePolicy
import com.tapwing.keyboard.voice.VoicePlan
import com.tapwing.keyboard.voice.VoicePolicyInput
import com.tapwing.keyboard.voice.VoiceSessionPlan
import com.tapwing.keyboard.util.runCatchingCancellable
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import java.io.File


internal fun VoiceSessionCoordinator.handleTranscriptImpl(raw: String, alreadyFormatted: Boolean) {
    val prefs = voicePrefs ?: return
    val sessionId = activeSessionId
    if (sessionId > 0L && !voiceController.tryMarkSessionCommitted(sessionId)) {
        return
    }
    val plan = activeSessionPlan
    onCloudBadgeChange(null)
    val snapshot = editorSnapshotProvider()
    val fieldCategory = DictationContextPolicy.classifyField(snapshot)
    val effectiveStyle = effectiveStyleProfile(snapshot, prefs)
    if (!inputViewActiveProvider()) {
        streamingComposingActive = false
        activeComposingText = ""
        // Preserve dictated speech as a recoverable draft chip if keyboard closed mid-transcription.
        if (VoiceCoordinatorCore.resolveRecoverableDraftAllowed(plan, snapshot.privateEditor, prefs.incognitoMode) &&
            raw.isNotBlank()
        ) {
            val recovered = if (alreadyFormatted || prefs.voiceMode == VoiceDictationMode.VERBATIM) {
                raw.trim()
            } else {
                NaturalVoiceCleaner.cleanForMode(
                    rawTranscript = raw,
                    locale = prefs.activeLocale,
                    mode = prefs.voiceMode,
                    fieldCategory = fieldCategory,
                    removeFillers = prefs.voiceRemoveFillers,
                    autoPunctuate = prefs.voiceAutoPunctuate,
                    dictionaryStore = dictionaryStoreProvider(),
                    multilingual = prefs.voiceMultilingualCodeSwitching,
                    autoBulletLists = prefs.voiceAutoBulletLists,
                    dialectProfile = prefs.dialectProfile,
                    styleProfile = effectiveStyle
                )
            }
            if (recovered.isNotBlank()) {
                onSavePendingVoiceDraft(recovered)
            }
        }
        return
    }
    val de = KeyboardLocales.baseLang(prefs.activeLocale) == "de"
    if (prefs.voiceMode == VoiceDictationMode.VERBATIM) {
        insertVoiceText(raw.trim(), prefs)
        return
    }
    val dictionaryStore = dictionaryStoreProvider()
    val effectivePunctuate = prefs.voiceAutoPunctuate && !fieldCategory.suppressAutoFormatting
    val effectiveBullets = prefs.voiceAutoBulletLists && !fieldCategory.suppressAutoFormatting
    val parsed = NaturalVoiceCleaner.parseCommandOrClean(
        rawTranscript = raw,
        locale = prefs.activeLocale,
        removeFillers = prefs.voiceRemoveFillers,
        autoPunctuate = effectivePunctuate,
        dictionaryStore = dictionaryStore.takeUnless { prefs.incognitoMode },
        multilingual = prefs.voiceMultilingualCodeSwitching,
        autoBulletLists = effectiveBullets,
        dialectProfile = prefs.dialectProfile,
        styleProfile = effectiveStyle
    )
    val generation = voiceEditGeneration
    val appPkg = if (prefs.perAppLearningEnabled) snapshot.packageName else null
    val sanitizedPrefs = VoiceCoordinatorCore.sanitizePrefsForPrivacy(prefs, snapshot.privateEditor, includeCleanup = true)
    val hasInstalledLocalLlm = modelManager.bestInstalledLlmModel(prefs.selectedLlmModelId) != null
    val baseProcessingPrefs = VoiceSessionCoordinator.applyVoiceTierToCleanupPrefs(
        prefs = sanitizedPrefs,
        tierChain = voiceTierChain,
        hasInstalledLocalLlm = hasInstalledLocalLlm
    )
    val processingPrefs = VoiceCoordinatorCore.resolveTwoPassCleanupPrefs(baseProcessingPrefs, plan, hasInstalledLocalLlm)

    if (parsed !is VoiceCommandResult.Text) {
        clearLiveComposingText()
    }

    when (parsed) {
        VoiceCommandResult.DeleteLastWord -> onDeletePreviousWord()
        VoiceCommandResult.DeleteLastSentence -> deletePreviousSentence(de)
        VoiceCommandResult.ClearAll -> clearWholeFieldWithUndo(de)
        VoiceCommandResult.UndoLast -> { onPerformUndo() }
        VoiceCommandResult.SelectAll -> {
            connectionProvider()?.safePerformContextMenuAction(android.R.id.selectAll)
        }
        VoiceCommandResult.CopyAll -> {
            connectionProvider()?.let { ic ->
                ic.safePerformContextMenuAction(android.R.id.selectAll)
                ic.safePerformContextMenuAction(android.R.id.copy)
            }
        }
        VoiceCommandResult.PasteClipboard -> {
            connectionProvider()?.safePerformContextMenuAction(android.R.id.paste)
            onRefreshContext()
        }
        VoiceCommandResult.SendAction -> {
            val ic = connectionProvider() ?: return
            val existing = ic.safeGetSurroundingSnapshot(beforeChars = 200, afterChars = 40)
            if (!VoiceCoordinatorCore.resolveSendActionAllowed(existing.before, existing.after, existing.selected, fieldCategory.suppressAutoFormatting)) {
                // Never accidentally submit an empty field or search/code box on a stray "senden"/"send".
                return
            }
            onPerformEnter(InputConnectionTextTarget(ic))
            onRefreshContext()
        }
        is VoiceCommandResult.ReplaceText -> {
            applyVoiceTextReplacement(parsed.target, parsed.replacement, de)
        }
        is VoiceCommandResult.AppendEmojis -> {
            val ic = connectionProvider() ?: return
            val beforeFull = ic.safeGetSurroundingSnapshot(beforeChars = 240, afterChars = 0).before
            val emojis = if (parsed.isContextual) {
                com.tapwing.keyboard.voice.VoiceEditCommandParser.selectContextualEmojis(
                    lastDictatedBlockText.ifBlank { beforeFull },
                    parsed.count
                )
            } else {
                parsed.emojis
            }
            insertVoiceText("${VoiceCoordinatorCore.resolveAppendEmojiPrefix(beforeFull)}$emojis", prefs)
        }
        is VoiceCommandResult.RewriteAction -> {
            val target = resolveEditTarget(useLastBlockFirst = true) ?: return
            val fieldText = target.text
            if (fieldText.isBlank()) return
            voiceController.beginExternalProcessing(if (de) "Überarbeite Text …" else "Rewriting text…")
            voiceEditJob = scope.launch {
                try {
                    val out = writingToolsEngine.runAction(fieldText, parsed.action, processingPrefs, appPackage = appPkg)
                    val connection = connectionProvider()
                    if (generation == voiceEditGeneration && inputViewActiveProvider() && connection != null &&
                        out.rewrittenText.isNotBlank() && target.replace(connection, out.rewrittenText)
                    ) {
                        lastDictatedBlockText = out.rewrittenText
                        onRecordEditorUndo(
                            fieldText,
                            out.rewrittenText,
                            UndoReason.AI_REWRITE,
                            if (de) "KI rückgängig" else "Undo AI edit"
                        )
                    }
                } finally {
                    if (generation == voiceEditGeneration) voiceController.finishExternalProcessing()
                }
            }
        }
        is VoiceCommandResult.Plan -> {
            executeVoicePlan(
                plan = parsed.plan,
                prefs = prefs,
                processingPrefs = processingPrefs,
                dictionaryStore = dictionaryStore.takeUnless { prefs.incognitoMode },
                appPkg = appPkg,
                de = de
            )
        }
        is VoiceCommandResult.Text -> {
            // Cleanup stage 2: deterministic local rules
            val ruleCleaned = if (alreadyFormatted) {
                DictationFidelityGuard.selectSafeCleanupForMode(
                    rawTranscript = raw,
                    ruleCleaned = parsed.cleanedText,
                    aiCandidate = raw,
                    mode = prefs.voiceMode,
                    customVocabulary = activeCustomVocabForSession
                )
            } else {
                if (prefs.voiceMode == VoiceDictationMode.CONCISE) {
                    NaturalVoiceCleaner.condenseConciseRules(parsed.cleanedText, KeyboardLocales.baseLang(prefs.activeLocale))
                } else {
                    parsed.cleanedText
                }
            }
            if (!VoiceCoordinatorCore.shouldRunAiCleanup(processingPrefs, alreadyFormatted, prefs.voiceMode, raw, ruleCleaned)) {
                insertVoiceText(ruleCleaned, prefs, rawTranscript = raw)
                return
            }
            // Cleanup stage 3 & 4: optional local/cloud model -> Fidelity Guard -> single atomic commit
            voiceController.beginExternalProcessing(
                VoiceCoordinatorCore.resolveCleanupProcessingLabel(processingPrefs.cleanupProvider == AiProviderType.LOCAL_LLM, de)
            )
            voiceEditJob = scope.launch {
                try {
                    val text = writingToolsEngine.cleanupVoiceTranscript(
                        rawTranscript = raw,
                        prefs = processingPrefs,
                        ruleCleaned = ruleCleaned,
                        appPackage = appPkg,
                        fieldCategory = fieldCategory
                    )
                    val safeFinal = DictationFidelityGuard.selectSafeCleanupForMode(
                        rawTranscript = raw,
                        ruleCleaned = ruleCleaned,
                        aiCandidate = text.rewrittenText,
                        mode = prefs.voiceMode,
                        customVocabulary = activeCustomVocabForSession
                    )
                    if (generation == voiceEditGeneration) {
                        if (inputViewActiveProvider()) {
                            insertVoiceText(safeFinal, prefs, rawTranscript = raw)
                        } else if (VoiceCoordinatorCore.resolveRecoverableDraftAllowed(plan, snapshot.privateEditor, prefs.incognitoMode) &&
                            safeFinal.isNotBlank()
                        ) {
                            streamingComposingActive = false
                            activeComposingText = ""
                            onSavePendingVoiceDraft(safeFinal)
                        }
                    }
                } finally {
                    if (generation == voiceEditGeneration) voiceController.finishExternalProcessing()
                }
            }
        }
    }
}

/**
 * Entry point for the Gemini direct-audio 1-hop mode: the model already
 * decided the action, so INSERT commits directly (no second cleanup
 * pass), edits go through the existing deterministic replacement path.
 */

internal fun VoiceSessionCoordinator.handleDirectAudioImpl(direct: com.tapwing.keyboard.stt.DirectTranscription) {
    if (detachedDictation.isActive) {
        dispatchDetachedTranscript(direct.text)
        return
    }
    val prefs = voicePrefs ?: return
    val sessionId = activeSessionId
    if (sessionId > 0L && !voiceController.tryMarkSessionCommitted(sessionId)) {
        return
    }
    val sessionCtx = activeDirectAudioContext
    activeDirectAudioContext = null
    onCloudBadgeChange(null)
    val de = KeyboardLocales.baseLang(prefs.activeLocale) == "de"
    val snapshot = editorSnapshotProvider()
    if (!inputViewActiveProvider() || snapshot.privateEditor) {
        return
    }
    val connection = connectionProvider() ?: return
    val liveSurrounding = connection.safeGetSurroundingSnapshot(beforeChars = 500, afterChars = 0)
    val plan = resolveDirectAudioEditPlan(
        direct = direct,
        sessionCtx = sessionCtx,
        currentGeneration = snapshot.generation,
        currentBeforeCursor = liveSurrounding.before,
        currentSelection = liveSurrounding.selected
    )
    when (plan) {
        is DirectAudioEditPlan.Insert -> insertVoiceText(
            plan.text, prefs, rawTranscript = plan.rawTranscript
        )
        is DirectAudioEditPlan.ReplaceSelection -> {
            val target = connection.readWritingTarget(useSelection = true)
            val isSelectionTarget = target != null && VoiceCoordinatorCore.isExactSelectionTarget(
                selected = target.anchor.selected,
                beforeLength = target.beforeLength,
                afterLength = target.afterLength,
                targetText = target.text,
                expectedSelection = plan.originalSelection
            )
            if (target == null || !isSelectionTarget) {
                voiceController.finishExternalProcessing(
                    VoiceCoordinatorCore.resolveDirectAudioSelectionErrorMessage(de)
                )
                return
            }
            if (target.replace(connection, plan.replacement)) {
                onRecordEditorUndo(
                    target.text,
                    plan.replacement,
                    UndoReason.AI_REWRITE,
                    if (de) "Auswahl ersetzen · Rückgängig" else "Replace selection · Undo"
                )
                onRefreshContext()
            }
        }
        is DirectAudioEditPlan.EditBeforeCursor -> {
            if (connection.replaceEditorText(
                    beforeLength = plan.originalSuffix.length,
                    afterLength = 0,
                    original = plan.originalSuffix,
                    replacement = plan.replacementSuffix
                )
            ) {
                if (lastDictatedBlockText == plan.originalSuffix) {
                    lastDictatedBlockText = plan.replacementSuffix
                }
                voiceCommitDiffTracker.updateCommittedText(
                    expectedOriginal = plan.originalSuffix,
                    updatedText = plan.replacementSuffix,
                    editorGeneration = snapshot.generation,
                    learningEnabled = prefs.learningEnabled,
                    incognitoMode = prefs.incognitoMode,
                    privateEditor = snapshot.privateEditor,
                    languageToolsAllowed = snapshot.languageToolsAllowed
                )
                onRecordEditorUndo(
                    plan.originalSuffix,
                    plan.replacementSuffix,
                    UndoReason.AI_REWRITE,
                    if (de) "${plan.target} → ${plan.replacement} · Rückgängig"
                    else "${plan.target} → ${plan.replacement} · Undo"
                )
                onRefreshContext()
            }
        }
        is DirectAudioEditPlan.Reject -> {
            voiceController.finishExternalProcessing(
                VoiceCoordinatorCore.resolveDirectAudioRejectMessage(plan.messageKey, de)
            )
        }
    }
}

/**
 * Post-commit atomic "Raw ↔ Cleaned" swap: toggles the just-inserted block
 * between cleaned and raw transcript — only while the block still matches
 * the currently displayed text exactly ([com.tapwing.keyboard.stt.RawSwapPolicy]).
 * The swap itself is undoable and keeps both versions available for toggling back.
 */

internal fun VoiceSessionCoordinator.applyRawTranscriptSwapImpl() {
    val raw = lastRawTranscriptForUndo.trim()
    val cleaned = lastCleanedTranscriptForSwap.trim().ifEmpty { lastDictatedBlockText.trim() }
    if (raw.isEmpty() || cleaned.isEmpty() || raw == cleaned) return
    val connection = connectionProvider() ?: return
    val target = resolveEditTarget(useLastBlockFirst = true) ?: return
    val toggle = com.tapwing.keyboard.stt.RawSwapPolicy.toggleTarget(
        cleanedText = cleaned,
        rawTranscript = raw,
        currentlyShowingRaw = lastSwapIsShowingRaw,
        currentTargetText = target.text
    ) ?: return
    val de = voicePrefs?.let { KeyboardLocales.baseLang(it.activeLocale) == "de" } ?: true
    if (target.replace(connection, toggle.replacementText)) {
        val previous = target.text
        lastDictatedBlockText = toggle.replacementText
        lastCleanedTranscriptForSwap = cleaned
        lastRawTranscriptForUndo = raw
        lastSwapIsShowingRaw = toggle.nowShowingRaw
        val prefs = voicePrefs ?: prefsProvider()
        val snapshot = editorSnapshotProvider()
        voiceCommitDiffTracker.updateCommittedText(
            expectedOriginal = previous,
            updatedText = toggle.replacementText,
            editorGeneration = snapshot.generation,
            learningEnabled = prefs.learningEnabled,
            incognitoMode = prefs.incognitoMode,
            privateEditor = snapshot.privateEditor,
            languageToolsAllowed = snapshot.languageToolsAllowed
        )
        onRecordEditorUndo(
            previous,
            toggle.replacementText,
            UndoReason.VOICE_INSERT,
            if (toggle.nowShowingRaw) {
                if (de) "Rohtranskript" else "Raw transcript"
            } else {
                if (de) "Bereinigt" else "Cleaned"
            }
        )
        onAttachRawTranscript(raw, toggle.nowShowingRaw)
        onRefreshContext()
    }
}

/**
 * Explicitly accepts the local-only offer to save a corrected dictated word.
 * Fail-closed in private, incognito, no-personalized-learning, or learning-off modes.
 */

internal fun VoiceSessionCoordinator.acceptVoiceVocabOfferImpl(heardWord: String, correctedWord: String): Boolean {
    onVoiceVocabOffer(null)
    val prefs = prefsProvider()
    val snapshot = editorSnapshotProvider()
    if (!prefs.learningEnabled || prefs.incognitoMode || snapshot.privateEditor || !snapshot.languageToolsAllowed) {
        return false
    }
    val heard = heardWord.trim()
    val corrected = correctedWord.trim()
    if (heard.isEmpty() || corrected.isEmpty() || heard.equals(corrected, ignoreCase = true)) {
        return false
    }
    dictionaryStoreProvider().recordVoiceCorrection(
        heardWord = heard,
        correctedWord = corrected,
        learningEnabled = prefs.learningEnabled,
        incognito = prefs.incognitoMode
    )
    return true
}


internal fun VoiceSessionCoordinator.resolveEditTargetImpl(useLastBlockFirst: Boolean, useSelection: Boolean = true): WritingTarget? {
    val connection = connectionProvider() ?: return null
    if (useSelection) {
        connection.readWritingTarget(useSelection = true)?.let { target ->
            if (target.beforeLength == 0 && target.afterLength == 0) return target
        }
    }
    if (useLastBlockFirst && lastDictatedBlockText.isNotEmpty()) {
        connection.readLastBlockTarget(lastDictatedBlockText)?.let { return it }
    }
    return connection.readWritingTarget(useSelection = useSelection)
}

