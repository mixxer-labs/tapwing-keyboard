// SPDX-License-Identifier: GPL-3.0-or-later

package com.tapwing.keyboard.ime

import android.content.Context
import android.view.inputmethod.InputConnection
import com.tapwing.keyboard.ai.AiModelCatalog
import com.tapwing.keyboard.ai.CleanupPromptBuilder
import com.tapwing.keyboard.ai.CloudConsent
import com.tapwing.keyboard.ai.CloudProviderPolicy
import com.tapwing.keyboard.ai.GeminiNanoClient
import com.tapwing.keyboard.ai.LocalLlmEngine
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


internal fun VoiceSessionCoordinator.executeVoicePlanImpl(
    plan: VoicePlan,
    prefs: TapwingPrefs,
    processingPrefs: TapwingPrefs,
    dictionaryStore: AdaptiveDictionaryStore?,
    appPkg: String?,
    de: Boolean
) {
    when (plan) {
        is VoicePlan.Dictate -> {
            val cleaned = NaturalVoiceCleaner.cleanForMode(
                rawTranscript = plan.text,
                locale = prefs.activeLocale,
                mode = prefs.voiceMode,
                fieldCategory = DictationContextPolicy.classifyField(editorSnapshotProvider()),
                removeFillers = prefs.voiceRemoveFillers,
                autoPunctuate = prefs.voiceAutoPunctuate,
                dictionaryStore = dictionaryStore,
                multilingual = prefs.voiceMultilingualCodeSwitching,
                autoBulletLists = prefs.voiceAutoBulletLists,
                dialectProfile = prefs.dialectProfile
            )
            insertVoiceText(cleaned, prefs)
        }
        is VoicePlan.DictateAndEdit -> {
            val baseDictated = NaturalVoiceCleaner.cleanForMode(
                rawTranscript = plan.text,
                locale = prefs.activeLocale,
                mode = prefs.voiceMode,
                fieldCategory = DictationContextPolicy.classifyField(editorSnapshotProvider()),
                removeFillers = prefs.voiceRemoveFillers,
                autoPunctuate = prefs.voiceAutoPunctuate,
                dictionaryStore = dictionaryStore,
                multilingual = prefs.voiceMultilingualCodeSwitching,
                autoBulletLists = prefs.voiceAutoBulletLists,
                dialectProfile = prefs.dialectProfile
            )
            val exec = VoiceEditExecutor.applyOps(
                initialText = baseDictated,
                ops = plan.ops,
                locale = prefs.activeLocale,
                dictionaryStore = dictionaryStore
            )
            if (exec.updatedText.isNotBlank()) {
                insertVoiceText(
                    exec.updatedText,
                    prefs,
                    customUndoLabel = exec.changeSummary.takeIf { it.isNotBlank() }?.let {
                        VoiceCoordinatorCore.formatVoiceUndoLabel(it, de, "", "")
                    }
                )
            }
        }
        is VoicePlan.Edit -> {
            val hasRestyle = plan.ops.any { it is VoiceEditOp.Restyle }
            val target = resolveEditTarget(useLastBlockFirst = true) ?: return
            val originalText = target.text
            if (originalText.isBlank()) return
            val connection = connectionProvider() ?: return

            if (!VoiceCoordinatorCore.shouldUseVoiceAiRewrite(hasRestyle, processingPrefs)) {
                val exec = VoiceEditExecutor.applyOps(
                    initialText = originalText,
                    ops = plan.ops,
                    locale = prefs.activeLocale,
                    dictionaryStore = dictionaryStore
                )
                val failedTarget = exec.failedTarget
                if (failedTarget != null && exec.appliedOps == 0) {
                    voiceController.finishExternalProcessing(
                        VoiceCoordinatorCore.resolveVoiceNotFoundMessage(failedTarget, de)
                    )
                    return
                }
                if (exec.updatedText != originalText && target.replace(connection, exec.updatedText)) {
                    if (lastDictatedBlockText == originalText) {
                        lastDictatedBlockText = exec.updatedText
                    }
                    val label = VoiceCoordinatorCore.formatVoiceUndoLabel(
                        exec.changeSummary,
                        de,
                        "Bearbeitung rückgängig",
                        "Undo edit"
                    )
                    onRecordEditorUndo(originalText, exec.updatedText, UndoReason.AI_REWRITE, label)
                    onRefreshContext()
                }
                return
            }

            val generation = voiceEditGeneration
            voiceController.beginExternalProcessing(if (de) "Bearbeite per Sprache …" else "Applying voice edit…")
            voiceEditJob = scope.launch {
                try {
                    var current = originalText
                    val summaries = ArrayList<String>(plan.ops.size)
                    for (op in plan.ops) {
                        if (op is VoiceEditOp.Restyle) {
                            val out = writingToolsEngine.runAction(current, op.style.toWritingAction(), processingPrefs, appPackage = appPkg)
                            if (out.rewrittenText.isNotBlank()) {
                                current = out.rewrittenText
                                summaries += op.style.name.lowercase()
                            }
                        } else {
                            val step = VoiceEditExecutor.applyOps(current, listOf(op), prefs.activeLocale, dictionaryStore)
                            val stepFailedTarget = step.failedTarget
                            if (stepFailedTarget != null && step.appliedOps == 0) {
                                voiceController.finishExternalProcessing(
                                    VoiceCoordinatorCore.resolveVoiceNotFoundMessage(stepFailedTarget, de)
                                )
                                return@launch
                            }
                            current = step.updatedText
                            if (step.changeSummary.isNotBlank()) summaries += step.changeSummary
                        }
                    }
                    val activeConn = connectionProvider()
                    if (generation == voiceEditGeneration && inputViewActiveProvider() && activeConn != null &&
                        current != originalText && target.replace(activeConn, current)
                    ) {
                        if (lastDictatedBlockText == originalText) {
                            lastDictatedBlockText = current
                        }
                        val label = VoiceCoordinatorCore.formatVoiceUndoLabel(
                            summaries.joinToString(" · "),
                            de,
                            "KI rückgängig",
                            "Undo AI edit"
                        )
                        onRecordEditorUndo(originalText, current, UndoReason.AI_REWRITE, label)
                        onRefreshContext()
                    }
                } finally {
                    if (generation == voiceEditGeneration) voiceController.finishExternalProcessing()
                }
            }
        }
    }
}


internal fun VoiceSessionCoordinator.captureVoiceCommitSnapshotImpl(
    committedText: String,
    prefs: TapwingPrefs,
    snapshot: EditorSessionSnapshot
) {
    voiceCommitDiffTracker.capture(
        committedText = committedText,
        editorGeneration = snapshot.generation,
        anchorStartOffset = null,
        anchorEndOffset = null,
        learningEnabled = prefs.learningEnabled,
        incognitoMode = prefs.incognitoMode,
        privateEditor = snapshot.privateEditor,
        languageToolsAllowed = snapshot.languageToolsAllowed
    )
}

/**
 * Issue #246 / #319: consumes an external [VoiceCommitDiffEvent] (e.g. from
 * [TextInputCoordinator]) and learns high-confidence near-spelling fixes via
 * [AdaptiveDictionaryStore.recordVoiceCorrection]. Fail-closed in private,
 * incognito, no-personalized-learning, and learning-disabled modes.
 */

internal fun VoiceSessionCoordinator.handleVoiceCommitDiffImpl(event: VoiceCommitDiffEvent): Int {
    val prefs = prefsProvider()
    val snapshot = editorSnapshotProvider()
    return VoiceCoordinatorCore.learnFromVoiceCommitDiff(
        event = event,
        dictionaryStore = dictionaryStoreProvider(),
        learningEnabled = prefs.learningEnabled,
        incognitoMode = prefs.incognitoMode,
        privateEditor = snapshot.privateEditor,
        languageToolsAllowed = snapshot.languageToolsAllowed,
        currentEditorGeneration = snapshot.generation
    )
}

/**
 * Issue #246 / #318 / #319: if the user edited the previous dictation block
 * (e.g. ASR heard "Maier", user fixed it to "Meyer"), emit a
 * [VoiceCommitDiffEvent] and feed high-confidence near-spelling corrections
 * into [AdaptiveDictionaryStore.recordVoiceCorrection]. Strictly guarded:
 * learning must be enabled, and privateEditor / incognito / fields that
 * disallow language tools never trigger learning and always clear the snapshot.
 */

internal fun VoiceSessionCoordinator.maybeLearnFromEditedVoiceBlockImpl(prefs: TapwingPrefs) {
    val snapshot = editorSnapshotProvider()
    val committed = voiceCommitDiffTracker.currentSnapshot()?.committedText ?: lastDictatedBlockText
    if (!VoiceCoordinatorCore.shouldLearnFromEditedBlock(
            committed = committed,
            learningEnabled = prefs.learningEnabled,
            incognitoMode = prefs.incognitoMode,
            privateEditor = snapshot.privateEditor,
            languageToolsAllowed = snapshot.languageToolsAllowed
        )
    ) {
        voiceCommitDiffTracker.clear()
        return
    }
    val connection = connectionProvider() ?: run {
        voiceCommitDiffTracker.clear()
        return
    }
    val before = connection.safeGetSurroundingSnapshot(beforeChars = 600, afterChars = 0).before
    val diffEvent = voiceCommitDiffTracker.triggerDiffIfChanged(
        editedText = before,
        reason = VoiceCommitDiffReason.NEW_VOICE_COMMIT,
        editorGeneration = snapshot.generation,
        learningEnabled = prefs.learningEnabled,
        incognitoMode = prefs.incognitoMode,
        privateEditor = snapshot.privateEditor,
        languageToolsAllowed = snapshot.languageToolsAllowed,
        clearAfterEmit = true
    ) ?: return
    val corrections = com.tapwing.keyboard.stt.AutoDiffLearner.correctionsFromEditedBlock(
        committedBlock = diffEvent.committedText,
        currentBeforeCursor = diffEvent.editedText
    )
    if (corrections.isNotEmpty()) {
        val first = corrections.first()
        onVoiceVocabOffer(first.heardWord to first.correctedWord)
    }
    VoiceCoordinatorCore.learnFromVoiceCommitDiff(
        event = diffEvent,
        dictionaryStore = dictionaryStoreProvider(),
        learningEnabled = prefs.learningEnabled,
        incognitoMode = prefs.incognitoMode,
        privateEditor = snapshot.privateEditor,
        languageToolsAllowed = snapshot.languageToolsAllowed,
        currentEditorGeneration = snapshot.generation
    )
    onVoiceCommitDiff(diffEvent)
}


internal fun VoiceSessionCoordinator.insertVoiceTextImpl(
    text: String,
    prefs: TapwingPrefs,
    customUndoLabel: String? = null,
    rawTranscript: String? = null
) {
    if (text.isBlank()) {
        clearLiveComposingText()
        return
    }
    // Learn from edits the user made to the previously committed block.
    maybeLearnFromEditedVoiceBlock(prefs)
    val de = KeyboardLocales.baseLang(prefs.activeLocale) == "de"
    val undoLabel = customUndoLabel ?: if (de) "Diktat rückgängig" else "Undo dictation"
    val committedText: String = if (streamingComposingActive) {
        val ic = connectionProvider()
        val composing = activeComposingText
        streamingComposingActive = false
        activeComposingText = ""
        if (ic != null) {
            val beforeRaw = ic.safeGetSurroundingSnapshot(beforeChars = 120, afterChars = 0).before
            val beforeWithoutComposing = AtomicVoiceCommitFormatter.stripTrailingComposing(beforeRaw, composing)
            val formatted = AtomicVoiceCommitFormatter.formatForInsertion(text, beforeWithoutComposing)
            val replaced = runCatching {
                ic.beginBatchEdit()
                try {
                    ic.commitText(formatted, 1)
                } finally {
                    ic.endBatchEdit()
                }
            }.getOrDefault(false)
            if (!replaced) {
                if (!onCommitTextWithUndo(text, UndoReason.VOICE_INSERT, undoLabel)) return
                text
            } else {
                onRecordEditorUndo("", formatted, UndoReason.VOICE_INSERT, undoLabel)
                onRefreshContext()
                formatted.trim()
            }
        } else {
            if (!onCommitTextWithUndo(text, UndoReason.VOICE_INSERT, undoLabel)) return
            text
        }
    } else {
        if (!onCommitTextWithUndo(text, UndoReason.VOICE_INSERT, undoLabel)) return
        text
    }
    lastDictatedBlockText = committedText
    val rawToAttach = VoiceCoordinatorCore.resolveRawTranscriptToAttach(rawTranscript, committedText)
    if (rawToAttach != null) {
        lastRawTranscriptForUndo = rawToAttach
        lastCleanedTranscriptForSwap = committedText
        lastSwapIsShowingRaw = false
        onAttachRawTranscript(rawToAttach, false)
    } else {
        lastRawTranscriptForUndo = ""
        lastCleanedTranscriptForSwap = ""
        lastSwapIsShowingRaw = false
    }
    voiceController.recordInsertionTiming()
    val snapshot = editorSnapshotProvider()
    captureVoiceCommitSnapshot(committedText, prefs, snapshot)
    statsStoreProvider().recordVoiceDictation(committedText.length, snapshot.privateEditor || prefs.incognitoMode)
    lastVoiceInsertedWords = VoiceCoordinatorCore.extractVoiceInsertedWords(committedText)
    if (snapshot.languageToolsAllowed) {
        dictionaryStoreProvider().recordTextBatch(
            text = committedText,
            learningEnabled = prefs.learningEnabled,
            incognito = prefs.incognitoMode,
            locale = prefs.activeLocale,
            appPackage = if (prefs.perAppLearningEnabled) snapshot.packageName else null
        )
    }
}


internal fun VoiceSessionCoordinator.deletePreviousSentenceImpl(de: Boolean) {
    val ic = connectionProvider() ?: return
    val snapshot = ic.safeGetSurroundingSnapshot(beforeChars = 600, afterChars = 0)
    val deleted = VoiceCoordinatorCore.findPreviousSentenceDeleteText(snapshot.before, snapshot.selected) ?: return
    if (!ic.safeDeleteBeforeText(deleted)) return
    onRecordEditorUndo(
        deleted,
        "",
        UndoReason.BULK_DELETE,
        if (de) "Satz wiederherstellen" else "Restore sentence"
    )
    onRefreshContext()
}


internal fun VoiceSessionCoordinator.applyVoiceTextReplacementImpl(targetText: String, replacementText: String, de: Boolean) {
    val connection = connectionProvider() ?: return
    val target = resolveEditTarget(useLastBlockFirst = true, useSelection = false) ?: return
    val updated = com.tapwing.keyboard.voice.VoiceEditCommandParser.applyReplacement(
        existingText = target.text,
        target = targetText,
        replacement = replacementText
    )
    if (updated == null) {
        voiceController.finishExternalProcessing(VoiceCoordinatorCore.resolveVoiceNotFoundMessage(targetText, de))
        return
    }
    if (target.replace(connection, updated)) {
        if (lastDictatedBlockText == target.text) {
            lastDictatedBlockText = updated
        }
        val prefs = voicePrefs ?: prefsProvider()
        val snapshot = editorSnapshotProvider()
        voiceCommitDiffTracker.updateCommittedText(
            expectedOriginal = target.text,
            updatedText = updated,
            editorGeneration = snapshot.generation,
            learningEnabled = prefs.learningEnabled,
            incognitoMode = prefs.incognitoMode,
            privateEditor = snapshot.privateEditor,
            languageToolsAllowed = snapshot.languageToolsAllowed
        )
        onRecordEditorUndo(
            target.text,
            updated,
            UndoReason.AI_REWRITE,
            if (de) "$targetText → $replacementText · Rückgängig" else "$targetText → $replacementText · Undo"
        )
        onRefreshContext()
    }
}


internal fun VoiceSessionCoordinator.clearWholeFieldWithUndoImpl(de: Boolean) {
    val connection = connectionProvider() ?: return
    val target = connection.readWritingTarget(useSelection = false) ?: return
    if (target.text.isEmpty() || !target.replace(connection, "")) return
    lastDictatedBlockText = ""
    voiceCommitDiffTracker.clear()
    onRecordEditorUndo(
        target.text,
        "",
        UndoReason.BULK_DELETE,
        if (de) "Text wiederherstellen" else "Restore text"
    )
    onRefreshContext()
}
