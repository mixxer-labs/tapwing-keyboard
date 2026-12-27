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

internal data class DirectAudioSessionContext(
    val editorGeneration: Long,
    val capturedSelection: String,
    val cloudContextAllowed: Boolean
)

internal sealed interface DirectAudioEditPlan {
    data class Insert(val text: String, val rawTranscript: String) : DirectAudioEditPlan
    data class ReplaceSelection(val originalSelection: String, val replacement: String) : DirectAudioEditPlan
    data class EditBeforeCursor(val originalSuffix: String, val replacementSuffix: String, val target: String, val replacement: String) : DirectAudioEditPlan
    data class Reject(val messageKey: RejectReason) : DirectAudioEditPlan

    enum class RejectReason {
        STALE_TARGET,
        SELECTION_MISMATCH,
        BEFORE_CURSOR_NOT_FOUND
    }
}

internal fun resolveDirectAudioEditPlan(
    direct: com.tapwing.keyboard.stt.DirectTranscription,
    sessionCtx: DirectAudioSessionContext?,
    currentGeneration: Long,
    currentBeforeCursor: String,
    currentSelection: String
): DirectAudioEditPlan {
    if (sessionCtx != null && currentGeneration != sessionCtx.editorGeneration) {
        return DirectAudioEditPlan.Reject(DirectAudioEditPlan.RejectReason.STALE_TARGET)
    }
    return when (direct.action) {
        SttAction.INSERT -> DirectAudioEditPlan.Insert(
            text = direct.text.trim(),
            rawTranscript = direct.rawTranscript
        )
        SttAction.REPLACE_SELECTION -> {
            val captured = sessionCtx?.capturedSelection.orEmpty()
            val expectedTarget = direct.target.trim()
            if (captured.isEmpty() || currentSelection != captured) {
                return DirectAudioEditPlan.Reject(DirectAudioEditPlan.RejectReason.SELECTION_MISMATCH)
            }
            if (expectedTarget.isNotEmpty() && expectedTarget != currentSelection) {
                return DirectAudioEditPlan.Reject(DirectAudioEditPlan.RejectReason.SELECTION_MISMATCH)
            }
            DirectAudioEditPlan.ReplaceSelection(
                originalSelection = currentSelection,
                replacement = direct.text
            )
        }
        SttAction.EDIT_BEFORE_CURSOR -> {
            val targetText = direct.target.trim()
            if (targetText.isEmpty() || currentSelection.isNotEmpty()) {
                return DirectAudioEditPlan.Reject(DirectAudioEditPlan.RejectReason.BEFORE_CURSOR_NOT_FOUND)
            }
            val idx = currentBeforeCursor.lastIndexOf(targetText)
            if (idx < 0) {
                return DirectAudioEditPlan.Reject(DirectAudioEditPlan.RejectReason.BEFORE_CURSOR_NOT_FOUND)
            }
            val originalSuffix = currentBeforeCursor.substring(idx)
            val replacementSuffix = direct.text + currentBeforeCursor.substring(idx + targetText.length)
            DirectAudioEditPlan.EditBeforeCursor(
                originalSuffix = originalSuffix,
                replacementSuffix = replacementSuffix,
                target = targetText,
                replacement = direct.text
            )
        }
    }
}

/**
 * Tracks an in-flight push-to-talk hold gesture so release finishes the session
 * exactly once and only when the hold actually started dictation (not onboarding or a blocked editor).
 */
internal class VoiceHoldGestureTracker {
    var active: Boolean = false
        private set

    fun onHoldStart(canStart: Boolean, started: Boolean): Boolean {
        val engaged = canStart && started
        active = engaged
        return engaged
    }

    fun consumeRelease(isListening: Boolean): Boolean {
        if (!active) return false
        active = false
        return isListening
    }

    fun cancel() {
        active = false
    }
}

