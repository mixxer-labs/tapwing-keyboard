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

enum class VoiceCommitDiffReason {
    EDIT_BOUNDARY,
    MANUAL_EDIT,
    EDITOR_CHANGE,
    NEW_VOICE_COMMIT,
    CURSOR_JUMP,
    EXPLICIT_FLUSH
}

internal data class VoiceCommitSnapshot(
    val committedText: String,
    val editorGeneration: Long,
    val anchorStartOffset: Int?,
    val anchorEndOffset: Int?
)

data class VoiceCommitDiffEvent(
    val committedText: String,
    val editedText: String,
    val reason: VoiceCommitDiffReason,
    val editorGeneration: Long
)

/**
 * Pure-JVM, strictly in-memory snapshot and diff-trigger tracker for post-dictation
 * manual edits (Issue #318). Never persists raw dictated text to disk and never
 * makes network calls. Any privacy gate violation clears the snapshot immediately.
 */
internal class VoiceCommitDiffTracker {
    private var snapshot: VoiceCommitSnapshot? = null
    private var lastObservedEditedText: String? = null
    private var dirty: Boolean = false

    fun currentSnapshot(): VoiceCommitSnapshot? = snapshot

    fun hasSnapshot(): Boolean = snapshot != null

    fun isDirty(): Boolean = dirty

    fun clear() {
        snapshot = null
        lastObservedEditedText = null
        dirty = false
    }

    fun capture(
        committedText: String,
        editorGeneration: Long,
        anchorStartOffset: Int?,
        anchorEndOffset: Int?,
        learningEnabled: Boolean,
        incognitoMode: Boolean,
        privateEditor: Boolean,
        languageToolsAllowed: Boolean
    ): Boolean {
        if (!VoiceCoordinatorCore.shouldLearnFromEditedBlock(
                committed = committedText,
                learningEnabled = learningEnabled,
                incognitoMode = incognitoMode,
                privateEditor = privateEditor,
                languageToolsAllowed = languageToolsAllowed
            )
        ) {
            clear()
            return false
        }
        val clean = committedText.trim()
        if (clean.isEmpty()) {
            clear()
            return false
        }
        snapshot = VoiceCommitSnapshot(
            committedText = clean,
            editorGeneration = editorGeneration,
            anchorStartOffset = anchorStartOffset,
            anchorEndOffset = anchorEndOffset
        )
        lastObservedEditedText = null
        dirty = false
        return true
    }

    fun enforcePrivacyAndGeneration(
        editorGeneration: Long,
        learningEnabled: Boolean,
        incognitoMode: Boolean,
        privateEditor: Boolean,
        languageToolsAllowed: Boolean
    ): Boolean {
        val current = snapshot ?: return false
        if (!learningEnabled || incognitoMode || privateEditor || !languageToolsAllowed ||
            current.editorGeneration != editorGeneration
        ) {
            clear()
            return false
        }
        return true
    }

    fun updateCommittedText(
        expectedOriginal: String,
        updatedText: String,
        editorGeneration: Long,
        learningEnabled: Boolean,
        incognitoMode: Boolean,
        privateEditor: Boolean,
        languageToolsAllowed: Boolean
    ) {
        if (!enforcePrivacyAndGeneration(
                editorGeneration,
                learningEnabled,
                incognitoMode,
                privateEditor,
                languageToolsAllowed
            )
        ) {
            return
        }
        val current = snapshot ?: return
        if (current.committedText != expectedOriginal.trim()) return
        val cleanUpdated = updatedText.trim()
        if (cleanUpdated.isEmpty()) {
            clear()
            return
        }
        val newEnd = current.anchorStartOffset?.let { it + cleanUpdated.length }
        snapshot = current.copy(
            committedText = cleanUpdated,
            anchorEndOffset = newEnd ?: current.anchorEndOffset
        )
        lastObservedEditedText = null
        dirty = false
    }

    fun markManualEdit(
        observedText: String?,
        editorGeneration: Long,
        learningEnabled: Boolean,
        incognitoMode: Boolean,
        privateEditor: Boolean,
        languageToolsAllowed: Boolean
    ): Boolean {
        if (!enforcePrivacyAndGeneration(
                editorGeneration,
                learningEnabled,
                incognitoMode,
                privateEditor,
                languageToolsAllowed
            )
        ) {
            return false
        }
        dirty = true
        if (!observedText.isNullOrBlank()) {
            lastObservedEditedText = observedText.trim()
        }
        return true
    }

    fun observeEditedText(
        observedText: String?,
        editorGeneration: Long,
        learningEnabled: Boolean,
        incognitoMode: Boolean,
        privateEditor: Boolean,
        languageToolsAllowed: Boolean
    ) {
        if (!enforcePrivacyAndGeneration(
                editorGeneration,
                learningEnabled,
                incognitoMode,
                privateEditor,
                languageToolsAllowed
            )
        ) {
            return
        }
        if (dirty && !observedText.isNullOrBlank()) {
            lastObservedEditedText = observedText.trim()
        }
    }

    fun onSelectionChanged(
        newSelStart: Int,
        newSelEnd: Int,
        editorGeneration: Long,
        learningEnabled: Boolean,
        incognitoMode: Boolean,
        privateEditor: Boolean,
        languageToolsAllowed: Boolean
    ): VoiceCommitDiffEvent? {
        if (!enforcePrivacyAndGeneration(
                editorGeneration,
                learningEnabled,
                incognitoMode,
                privateEditor,
                languageToolsAllowed
            )
        ) {
            return null
        }
        val current = snapshot ?: return null
        if (!isCursorOutsideSnapshot(current, newSelStart, newSelEnd)) {
            return null
        }
        return flushObserved(
            reason = VoiceCommitDiffReason.CURSOR_JUMP,
            learningEnabled = learningEnabled,
            incognitoMode = incognitoMode,
            privateEditor = privateEditor,
            languageToolsAllowed = languageToolsAllowed
        )
    }

    fun flushObserved(
        reason: VoiceCommitDiffReason,
        learningEnabled: Boolean,
        incognitoMode: Boolean,
        privateEditor: Boolean,
        languageToolsAllowed: Boolean
    ): VoiceCommitDiffEvent? {
        val current = snapshot
        val observed = lastObservedEditedText
        val wasDirty = dirty
        clear()
        if (current == null || !wasDirty || observed.isNullOrBlank()) return null
        if (!learningEnabled || incognitoMode || privateEditor || !languageToolsAllowed) return null
        val trimmedCommitted = current.committedText.trim()
        val trimmedObserved = observed.trim()
        if (trimmedObserved.isEmpty() ||
            trimmedObserved == trimmedCommitted ||
            trimmedObserved.endsWith(trimmedCommitted)
        ) {
            return null
        }
        return VoiceCommitDiffEvent(
            committedText = trimmedCommitted,
            editedText = trimmedObserved,
            reason = reason,
            editorGeneration = current.editorGeneration
        )
    }

    fun triggerDiffIfChanged(
        editedText: String,
        reason: VoiceCommitDiffReason,
        editorGeneration: Long,
        learningEnabled: Boolean,
        incognitoMode: Boolean,
        privateEditor: Boolean,
        languageToolsAllowed: Boolean,
        requireDirty: Boolean = false,
        clearAfterEmit: Boolean = true
    ): VoiceCommitDiffEvent? {
        if (!enforcePrivacyAndGeneration(
                editorGeneration,
                learningEnabled,
                incognitoMode,
                privateEditor,
                languageToolsAllowed
            )
        ) {
            return null
        }
        val current = snapshot ?: return null
        if (requireDirty && !dirty) {
            return null
        }
        val trimmedCommitted = current.committedText.trim()
        val candidate = editedText.trim().ifEmpty { lastObservedEditedText.orEmpty().trim() }
        if (clearAfterEmit) {
            clear()
        }
        if (candidate.isEmpty() ||
            candidate == trimmedCommitted ||
            candidate.endsWith(trimmedCommitted)
        ) {
            return null
        }
        return VoiceCommitDiffEvent(
            committedText = trimmedCommitted,
            editedText = candidate,
            reason = reason,
            editorGeneration = current.editorGeneration
        )
    }

    companion object {
        internal fun isCursorOutsideSnapshot(
            snapshot: VoiceCommitSnapshot,
            selStart: Int,
            selEnd: Int
        ): Boolean {
            val start = snapshot.anchorStartOffset ?: return false
            val end = snapshot.anchorEndOffset ?: return false
            if (selStart < 0 || selEnd < 0) return false
            val minAllowed = (start - 2).coerceAtLeast(0)
            val slack = maxOf(16, snapshot.committedText.length / 2)
            val maxAllowed = end + slack
            return selStart < minAllowed || selEnd < minAllowed || selStart > maxAllowed || selEnd > maxAllowed
        }

        internal fun extractEditedBlockCandidate(
            snapshot: VoiceCommitSnapshot,
            beforeCursor: String,
            afterCursor: String,
            currentSelStart: Int?
        ): String {
            if (afterCursor.isEmpty()) return beforeCursor
            val combined = beforeCursor + afterCursor
            if (combined.isBlank()) return ""
            val anchorStart = snapshot.anchorStartOffset
            if (anchorStart == null || currentSelStart == null) {
                return combined
            }
            val fieldStartOfBefore = currentSelStart - beforeCursor.length
            val blockStart = (anchorStart - fieldStartOfBefore).coerceIn(0, combined.length)
            val committedTokenCount = snapshot.committedText.trim()
                .split(Regex("""\s+"""))
                .count { it.isNotEmpty() }
            if (committedTokenCount <= 0) return combined.substring(blockStart)
            val tail = combined.substring(blockStart)
            val tokens = tail.trimStart().split(Regex("""\s+""")).filter { it.isNotEmpty() }
            return if (tokens.size > committedTokenCount) {
                tokens.take(committedTokenCount).joinToString(" ")
            } else {
                tail
            }
        }
    }
}

/**
 * Pure-JVM policy/decision helpers for [VoiceSessionCoordinator] so routing,
 * privacy gates, labels, and text boundary logic can be unit-tested without Android.
 */
