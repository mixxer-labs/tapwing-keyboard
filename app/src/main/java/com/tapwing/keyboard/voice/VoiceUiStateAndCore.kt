// SPDX-License-Identifier: GPL-3.0-or-later

package com.tapwing.keyboard.voice

import com.tapwing.keyboard.ai.LocalModelKind
import com.tapwing.keyboard.ai.LocalModelSpec
import com.tapwing.keyboard.data.KeyboardLocales
import java.io.File

data class VoiceUiState(
    val isListening: Boolean = false,
    val isProcessing: Boolean = false,
    val isPaused: Boolean = false,
    val canPause: Boolean = false,
    val isMinimized: Boolean = false,
    val rmsDb: Float = 0f,
    val elapsedSeconds: Int = 0,
    val isLocalWhisper: Boolean = false,
    val isCloud: Boolean = false,
    val isAndroidOffline: Boolean = false,
    val partialText: String = "",
    val processingLabel: String? = null,
    val errorMessage: String? = null,
    val canRetry: Boolean = false,
    val activeLocaleTag: String = "de-DE",
    val engineLabel: String? = null,
    val isMultilingual: Boolean = false,
    val multilingualLabel: String? = null,
    val isSystemCloudFallback: Boolean = false,
    val missingModelNotice: MissingLocalModelNotice? = null,
    val recoverableDraft: RecoverableDictationDraft? = null
)

/**
 * Pure-JVM policy and UI-state transition helpers for [TapwingVoiceController]
 * so lifecycle guards, labels, routing errors, and capture outcomes can be tested without Android.
 */
internal object VoiceControllerCore {
    const val MAX_PRE_STREAM_CHUNKS = 320
    const val MAX_RECORDING_SECONDS = 3600

    enum class TwoPassEntryAction { ERROR_NO_MODEL, SYSTEM_CLOUD_FALLBACK, SYSTEM_ON_DEVICE, LOCAL_TWO_PASS }
    enum class WarmAfterStartKind { AUDIO_LLM, LOCAL_SPEECH, NONE }

    sealed interface CaptureOutcome {
        data class Commit(val text: String) : CaptureOutcome
        data class RetryableError(val message: String) : CaptureOutcome
        data class Error(val message: String) : CaptureOutcome
    }

    fun isStaleWavFile(name: String, lastModifiedMs: Long, createdAtMs: Long): Boolean =
        (name.startsWith("tapwing_voice_") || name.startsWith("tapwing_cloud_chunk_")) &&
            name.endsWith(".wav") &&
            lastModifiedMs < createdAtMs

    fun shouldWarmLocalModel(sessionActive: Boolean, isProcessing: Boolean): Boolean =
        !sessionActive && !isProcessing

    fun resolveWarmLanguageCode(locale: String, preferMultilingual: Boolean): String? =
        if (preferMultilingual) null else KeyboardLocales.baseLang(locale)

    fun shouldMarkConfigPause(isListening: Boolean, usingLocalAudioCapture: Boolean): Boolean =
        isListening && !usingLocalAudioCapture

    fun canResumeAfterConfigPause(
        wasListening: Boolean,
        elapsedMs: Long,
        graceMs: Long,
        hasPermission: Boolean,
        isListening: Boolean
    ): Boolean = wasListening && elapsedMs <= graceMs && hasPermission && !isListening

    fun canTogglePause(sessionActive: Boolean, usingLocalAudioCapture: Boolean, stopRequested: Boolean): Boolean =
        sessionActive && usingLocalAudioCapture && !stopRequested

    fun applyPauseToggle(current: VoiceUiState, nextPaused: Boolean): VoiceUiState =
        current.copy(isPaused = nextPaused, rmsDb = if (nextPaused) 0f else current.rmsDb)

    fun hasErrorOrRetry(current: VoiceUiState): Boolean =
        current.errorMessage != null || current.canRetry

    fun canConsumeRetryArtifact(artifactSessionId: Long?, pendingSessionId: Long, fileExists: Boolean): Boolean =
        artifactSessionId != null && artifactSessionId == pendingSessionId && fileExists

    fun buildRetryingUiState(locale: String, de: Boolean): VoiceUiState = VoiceUiState(
        isProcessing = true,
        processingLabel = if (de) "Wiederhole Diktat …" else "Retrying dictation…",
        activeLocaleTag = KeyboardLocales.specFor(locale).bcp47Tag
    )

    fun buildExternalProcessingUiState(current: VoiceUiState, label: String): VoiceUiState = current.copy(
        isListening = false,
        isPaused = false,
        isProcessing = true,
        processingLabel = label,
        errorMessage = null
    )

    fun canStartListening(sessionActive: Boolean, isProcessing: Boolean): Boolean =
        !sessionActive && !isProcessing

    fun computeAllowRetryArtifact(allowRetryArtifact: Boolean, offlineOnly: Boolean): Boolean =
        allowRetryArtifact && !offlineOnly

    fun resolveTwoPassEntryAction(
        plan: VoiceSessionPlan,
        systemSpeechAvailable: Boolean = false
    ): TwoPassEntryAction = when {
        plan.finalEngine == VoiceFinalEngine.NONE && plan.previewEngine == VoicePreviewEngine.NONE ->
            if (plan.allowSystemSpeechFallback && systemSpeechAvailable) {
                TwoPassEntryAction.SYSTEM_CLOUD_FALLBACK
            } else {
                TwoPassEntryAction.ERROR_NO_MODEL
            }
        plan.previewEngine == VoicePreviewEngine.ANDROID_ON_DEVICE && !plan.captureConfig.keepFullCaptureForPass2 ->
            TwoPassEntryAction.SYSTEM_ON_DEVICE
        else -> TwoPassEntryAction.LOCAL_TWO_PASS
    }

    fun resolveLanguageHint(
        modelKind: LocalModelKind?,
        locale: String,
        strictLanguage: Boolean,
        multilingual: Boolean
    ): String? {
        val baseLang = KeyboardLocales.baseLang(locale)
        return if (modelKind == LocalModelKind.SHERPA_CANARY) {
            baseLang
        } else {
            baseLang.takeIf { strictLanguage && !multilingual }
        }
    }

    fun resolveStreamingLanguageCode(locale: String, multilingual: Boolean): String =
        if (multilingual) "auto" else KeyboardLocales.baseLang(locale)

    fun isCloudFinalEngine(engine: VoiceFinalEngine): Boolean =
        engine == VoiceFinalEngine.CLOUD_GEMINI_TRANSCRIBE || engine == VoiceFinalEngine.CLOUD_STT_HTTP

    fun resolveTwoPassEngineLabel(
        hasLive: Boolean = false,
        isCloudFinal: Boolean,
        audioLlmLabel: String?,
        streamingLabel: String?,
        finalLocalLabel: String?,
        de: Boolean
    ): String = when {
        hasLive -> "Gemini Live"
        isCloudFinal -> "Cloud"
        audioLlmLabel != null -> audioLlmLabel
        streamingLabel != null -> streamingLabel
        finalLocalLabel != null -> finalLocalLabel
        else -> if (de) "Lokal" else "Local"
    }

    fun buildTwoPassListeningUiState(
        locale: String,
        isCloudFinal: Boolean,
        engineLabel: String,
        isMultilingual: Boolean,
        multilingualLabel: String?,
        missingModelNotice: MissingLocalModelNotice?,
        de: Boolean
    ): VoiceUiState = VoiceUiState(
        isListening = true,
        canPause = true,
        isLocalWhisper = !isCloudFinal,
        isCloud = isCloudFinal,
        processingLabel = if (de) "Mikrofon startet …" else "Starting microphone…",
        activeLocaleTag = KeyboardLocales.specFor(locale).bcp47Tag,
        engineLabel = engineLabel,
        isMultilingual = isMultilingual,
        multilingualLabel = multilingualLabel,
        missingModelNotice = missingModelNotice
    )

    fun resolveSystemSpeechLabel(onDevice: Boolean, de: Boolean): String = when {
        onDevice -> if (de) "Android Lokal" else "Android Offline"
        de -> "System (evtl. Cloud)"
        else -> "System (may use cloud)"
    }

    fun buildSystemSpeechListeningUiState(
        locale: String,
        onDevice: Boolean,
        isMultilingual: Boolean,
        multilingualLabel: String?,
        missingModelNotice: MissingLocalModelNotice?,
        de: Boolean
    ): VoiceUiState = VoiceUiState(
        isListening = true,
        canPause = false,
        isAndroidOffline = onDevice,
        elapsedSeconds = 0,
        activeLocaleTag = KeyboardLocales.specFor(locale).bcp47Tag,
        engineLabel = resolveSystemSpeechLabel(onDevice, de),
        isMultilingual = isMultilingual,
        multilingualLabel = multilingualLabel,
        isSystemCloudFallback = !onDevice,
        missingModelNotice = missingModelNotice
    )

    fun shouldOfferPreStreamChunk(queueSize: Int): Boolean = queueSize < MAX_PRE_STREAM_CHUNKS

    fun resolveWarmAfterStart(
        isCloudFinal: Boolean,
        directAudioEnabled: Boolean,
        isAudioLlmFinal: Boolean,
        hasLocalModel: Boolean,
        hasIncremental: Boolean,
        hasStreamingDeferred: Boolean
    ): WarmAfterStartKind = when {
        isCloudFinal || directAudioEnabled -> WarmAfterStartKind.NONE
        isAudioLlmFinal -> WarmAfterStartKind.AUDIO_LLM
        hasLocalModel && !hasIncremental && !hasStreamingDeferred -> WarmAfterStartKind.LOCAL_SPEECH
        else -> WarmAfterStartKind.NONE
    }

    fun shouldUpdatePartialPreview(stabilized: String, lastPreviewText: String): Boolean =
        stabilized.isNotEmpty() && stabilized != lastPreviewText

    fun resolveFatalSystemSpeechErrorMessage(
        wasStopping: Boolean,
        restartableError: Boolean,
        message: String
    ): String? = if (wasStopping && restartableError) null else message

    fun shouldKeepComposingOnCommit(twoPassEnabled: Boolean, text: String): Boolean =
        twoPassEnabled && text.isNotEmpty()

    fun shouldCommitAccumulatedText(text: String, lastCommittedSnapshot: String): Boolean =
        text.isNotEmpty() && text != lastCommittedSnapshot

    fun resolveTwoPassProcessingLabel(finalEngine: VoiceFinalEngine, de: Boolean): String = when {
        isCloudFinalEngine(finalEngine) && de -> "Verbessere Transkript …"
        isCloudFinalEngine(finalEngine) -> "Refining transcript…"
        finalEngine == VoiceFinalEngine.REUSE_PREVIEW && de -> "Schließe Diktat ab …"
        finalEngine == VoiceFinalEngine.REUSE_PREVIEW -> "Finishing dictation…"
        de -> "Erstelle finales Transkript …"
        else -> "Finalizing transcript…"
    }

    fun resolveBestPreviewText(
        streamedSherpa: String,
        livePreview: String,
        incrementalPreview: String,
        lastPreviewText: String
    ): String = listOf(streamedSherpa, livePreview, incrementalPreview, lastPreviewText)
        .firstOrNull { it.isNotBlank() }
        .orEmpty()

    fun resolveNoSpeechStartError(de: Boolean): String =
        if (de) "Keine Sprache erkannt. Sprich nach dem Start." else "No speech detected. Speak after starting."

    fun resolveTwoPassEmptyCaptureError(stopReason: WavStopReason, de: Boolean): String = when (stopReason) {
        WavStopReason.AUDIO_FOCUS_LOST ->
            if (de) "Aufnahme unterbrochen (Audiofokus verloren)." else "Recording interrupted (audio focus lost)."
        WavStopReason.DEVICE_DISCONNECTED ->
            if (de) "Mikrofon oder Headset getrennt." else "Microphone or headset disconnected."
        else -> resolveNoSpeechStartError(de)
    }

    fun shouldSaveRetryArtifact(
        isFailureOrBlank: Boolean,
        allowRetryArtifact: Boolean,
        hasRetryEngine: Boolean
    ): Boolean = isFailureOrBlank && allowRetryArtifact && hasRetryEngine

    fun resolveRetryCompletionOutcome(isFailure: Boolean, text: String, de: Boolean): CaptureOutcome = when {
        isFailure -> CaptureOutcome.Error(
            if (de) "Wiederholen fehlgeschlagen. Prüfe Netz und Schlüssel."
            else "Retry failed. Check your connection and API key."
        )
        text.isBlank() -> CaptureOutcome.Error(
            if (de) "Keine Sprache erkannt. Versuch es erneut."
            else "No speech detected. Try again."
        )
        else -> CaptureOutcome.Commit(text)
    }

    fun resolveTwoPassCaptureOutcome(
        text: String,
        keepWavForRetry: Boolean,
        retryFileExists: Boolean,
        de: Boolean
    ): CaptureOutcome = when {
        text.isNotEmpty() -> CaptureOutcome.Commit(text)
        keepWavForRetry && retryFileExists -> CaptureOutcome.RetryableError(
            if (de) "Diktat fehlgeschlagen. Tippe zum Wiederholen." else "Dictation failed. Tap to retry."
        )
        else -> CaptureOutcome.Error(
            if (de) "Keine Sprache erkannt. Versuch es erneut."
            else "No speech detected. Try again."
        )
    }

    fun shouldRetainActiveSessionOnCancel(
        keepRotationResume: Boolean,
        usingLocalAudioCapture: Boolean,
        sessionActive: Boolean,
        stopRequested: Boolean
    ): Boolean = keepRotationResume && usingLocalAudioCapture && sessionActive && !stopRequested

    fun resolveFallbackLocalAfterStop(
        activeFallbackLocal: Pair<LocalModelSpec, File>?,
        finalLocal: Pair<LocalModelSpec, File>?,
        streaming: Pair<LocalModelSpec, File>?
    ): Pair<LocalModelSpec, File>? = activeFallbackLocal ?: finalLocal ?: streaming

    fun mapStopReasonToDraftReason(stopReason: WavStopReason): DraftRecoveryReason = when (stopReason) {
        WavStopReason.USER_STOP -> DraftRecoveryReason.CANCELLED
        WavStopReason.AUDIO_FOCUS_LOST -> DraftRecoveryReason.FOCUS_LOSS
        WavStopReason.DEVICE_DISCONNECTED -> DraftRecoveryReason.DEVICE_DISCONNECTED
        WavStopReason.MAX_DURATION_REACHED,
        WavStopReason.SILENCE_TIMEOUT -> DraftRecoveryReason.TIMEOUT
        WavStopReason.RECORD_ERROR -> DraftRecoveryReason.FINAL_PASS_FAILED
    }

    fun resolveCancelDraft(
        allowRecoverableDraft: Boolean,
        previewText: String,
        stopReason: WavStopReason
    ): Pair<String, DraftRecoveryReason>? {
        if (!allowRecoverableDraft) return null
        val clean = previewText.trim()
        if (clean.isEmpty()) return null
        return clean to mapStopReasonToDraftReason(stopReason)
    }
}
