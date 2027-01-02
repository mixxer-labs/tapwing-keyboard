// SPDX-License-Identifier: MIT

package com.tapwing.keyboard.voice

import android.os.SystemClock
import com.tapwing.keyboard.data.KeyboardLocales
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch

internal fun TapwingVoiceController.warmInstalledLocalModelImpl(
    locale: String,
    preferredModelId: String,
    preferMultilingual: Boolean,
    hotwords: Set<String>) {
    if (!VoiceControllerCore.shouldWarmLocalModel(sessionActive, _state.value.isProcessing)) return
    val best = modelManager.bestInstalledSpeechModel(
        preferredId = preferredModelId,
        locale = locale,
        preferMultilingual = preferMultilingual
    ) ?: return
    warmJob?.cancel()
    warmJob = controllerScope.launch {
        VoiceCaptureTranscriber.warmSpeechModelRouted(
            spec = best.first,
            modelPath = best.second,
            languageCode = VoiceControllerCore.resolveWarmLanguageCode(locale, preferMultilingual),
            hotwords = hotwords
        )
    }
}

internal fun TapwingVoiceController.resumeIfWithinGraceImpl(graceMs: Long, strictLanguageLock: Boolean) {
    val wasListening = wasListeningBeforeConfigChange
    if (!wasListening) return
    val elapsed = System.currentTimeMillis() - pausedAtMs
    wasListeningBeforeConfigChange = false
    if (VoiceControllerCore.canResumeAfterConfigPause(wasListening, elapsed, graceMs, hasAudioPermission(), _state.value.isListening)) {
        startListening(
            locale = activeLocale,
            strictLanguageLock = strictLanguageLock,
            engineMode = activeEngineMode,
            offlineOnly = activeOfflineOnly,
            whisperModelId = activeWhisperModelId,
            formatText = activeFormatting,
            vocabularyHint = activeVocabularyHint,
            multilingual = activeMultilingual,
            multilingualLabel = activeMultilingualLabel
        )
    }
}

internal fun TapwingVoiceController.finishSessionImpl(clearComposing: Boolean) {
    sessionActive = false
    stopRequested = false
    usingLocalAudioCapture = false
    liveFailed = false
    activeLocalModel = null
    activeStreamingModel = null
    activeAudioLlmModel = null
    activeCloud = null
    activeFallbackCloud = null
    activeFallbackLocalModel = null
    activeLive?.close()
    activeLive = null
    activeIncremental?.cancel()
    activeIncremental = null
    activeOnlineStreamChannel?.close()
    activeOnlineStreamChannel = null
    activeOnlineStreamJob?.cancel()
    activeOnlineStreamJob = null
    val pendingStreamId = activeOnlineStreamSessionId
    activeOnlineStreamSessionId = 0L
    if (pendingStreamId > 0L) {
        VoiceCaptureTranscriber.cancelOnlineStreamRouted(pendingStreamId)
    }
    partialStabilizer.reset()
    mainHandler.removeCallbacksAndMessages(null)
    systemSpeechRunner.resetSegmentBuffers()
    if (clearComposing) {
        onPartialTextChanged?.invoke("")
    }
}

internal fun TapwingVoiceController.commitAccumulatedTextImpl(rawText: String) {
    val text = rawText.trim()
    val keepComposingForAtomicReplace = VoiceControllerCore.shouldKeepComposingOnCommit(
        twoPassEnabled = true,
        text = text
    )
    finishSession(clearComposing = !keepComposingForAtomicReplace)
    _state.value = VoiceUiState()
    if (VoiceControllerCore.shouldCommitAccumulatedText(text, lastCommittedSnapshot)) {
        lastCommittedSnapshot = text
        sttStateMachine.onCommitted()
        onTranscriptReady(text, false)
    }
}

internal fun TapwingVoiceController.finishAndCommitImpl() {
    if (!sessionActive || stopRequested) return
    stopRequested = true
    if (usingLocalAudioCapture) sttStateMachine.markBufferRetained()
    sttStateMachine.onStop()
    stopStartedAt = SystemClock.elapsedRealtime()
    val generation = sessionGeneration
    _state.value = _state.value.copy(isListening = false, isPaused = false, isProcessing = true)
    if (usingLocalAudioCapture) {
        val plan = activeSessionPlan
        if (plan != null) {
            transcribeCaptureTwoPass(generation, activeSessionId, plan)
        } else {
            finishSession(clearComposing = true)
            showError(
                if (KeyboardLocales.baseLang(activeLocale) == "de") "Keine aktive Diktat-Sitzung."
                else "No active dictation session."
            )
        }
        return
    }
    systemSpeechRunner.finishAndCommit(generation)
}

internal fun TapwingVoiceController.cancelImpl(keepRotationResume: Boolean) {
    if (VoiceControllerCore.shouldRetainActiveSessionOnCancel(keepRotationResume, usingLocalAudioCapture, sessionActive, stopRequested)) {
        return
    }
    val draftSpec = if (!keepRotationResume) {
        VoiceControllerCore.resolveCancelDraft(
            allowRecoverableDraft = activeAllowRecoverableDraft,
            previewText = lastPreviewText,
            stopReason = lastStopReason
        )
    } else null
    val savedDraft = if (draftSpec != null && activeSessionId > 0L) {
        lifecycleGuard.registerRecoverableDraft(activeSessionId, draftSpec.first, draftSpec.second)
        lifecycleGuard.peekRecoverableDraft()
    } else {
        null
    }
    stopStartedAt = 0L
    clearPendingRetry()
    sttStateMachine.onCancel()
    if (!keepRotationResume) wasListeningBeforeConfigChange = false
    sessionGeneration++
    lifecycleGuard.invalidateActiveSession(preserveDraft = savedDraft != null)
    activeSessionId = 0L
    transcriptionJob?.cancel()
    transcriptionJob = null
    wavRecorder.cancelAndDelete()
    systemSpeechRunner.resetSegmentBuffers()
    finishSession(clearComposing = true)
    _state.value = VoiceUiState(recoverableDraft = savedDraft)
}

internal fun TapwingVoiceController.captureRecoverableDraftIfAllowed(
    sessionId: Long,
    previewText: String,
    stopReason: WavStopReason,
    overrideReason: DraftRecoveryReason? = null
): RecoverableDictationDraft? {
    if (!activeAllowRecoverableDraft) return null
    val clean = previewText.trim()
    if (clean.isEmpty()) return null
    val reason = overrideReason ?: VoiceControllerCore.mapStopReasonToDraftReason(stopReason)
    return if (lifecycleGuard.registerRecoverableDraft(sessionId, clean, reason)) {
        lifecycleGuard.peekRecoverableDraft()
    } else {
        null
    }
}

internal fun TapwingVoiceController.restoreRecoverableDraftImpl(): Boolean {
    val draft = lifecycleGuard.consumeRecoverableDraft() ?: return false
    _state.value = _state.value.copy(recoverableDraft = null, errorMessage = null, canRetry = false)
    onTranscriptReady(draft.text, false)
    return true
}

internal fun TapwingVoiceController.discardRecoverableDraftImpl() {
    lifecycleGuard.clearRecoverableDraft()
    if (_state.value.recoverableDraft != null) {
        _state.value = _state.value.copy(recoverableDraft = null)
    }
}

internal fun TapwingVoiceController.destroyImpl() {
    cancel(keepRotationResume = false)
    lifecycleGuard.clearRecoverableDraft()
    wavRecorder.close()
    warmJob?.cancel()
    systemSpeechRunner.destroy()
    controllerScope.cancel()
}
