// SPDX-License-Identifier: MIT

package com.tapwing.keyboard.voice

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.util.Log
import androidx.core.content.ContextCompat
import com.tapwing.keyboard.ai.LocalModelCatalog
import com.tapwing.keyboard.ai.LocalModelManager
import com.tapwing.keyboard.ai.LocalModelSpec
import com.tapwing.keyboard.ai.SherpaOnnxEngine
import com.tapwing.keyboard.data.DialectProfile
import com.tapwing.keyboard.data.KeyboardLocales
import com.tapwing.keyboard.data.VoiceDictationMode
import com.tapwing.keyboard.data.VoiceEngineMode
import com.tapwing.keyboard.stt.DirectTranscription
import com.tapwing.keyboard.stt.SttGesture
import com.tapwing.keyboard.stt.SttSessionState
import com.tapwing.keyboard.stt.VoiceSessionStateMachine
import com.tapwing.keyboard.util.runCatchingCancellable
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import java.io.File


internal class TapwingVoiceController(
    internal val context: Context,
    internal val modelManager: LocalModelManager,
    internal val onTranscriptReady: (String, Boolean) -> Unit,
    internal val onNeedAudioPermission: () -> Unit,
    internal val onPartialTextChanged: ((String) -> Unit)? = null,
    internal val onDirectAudioReady: ((DirectTranscription) -> Unit)? = null
) {
    internal val mainHandler = Handler(Looper.getMainLooper())
    internal val controllerScope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    internal val wavRecorder = WavAudioRecorder(context.applicationContext)

    internal var pausedAtMs: Long = 0L
    internal var wasListeningBeforeConfigChange: Boolean = false
    internal var activeLocale: String = "de"
    internal var activeEngineMode: VoiceEngineMode = VoiceEngineMode.AUTO_LOCAL_FIRST
    internal var activeWhisperModelId: String = "sherpa-fastconformer-de-pc-int8"
    internal var activeLocalModel: Pair<LocalModelSpec, File>? = null
    internal var activeAudioLlmModel: Pair<LocalModelSpec, File>? = null
    internal var activeVoiceMode: VoiceDictationMode = VoiceDictationMode.NATURAL_CLEANUP
    internal var activeDialectProfile: DialectProfile = DialectProfile.STANDARD
    internal var activeCustomVocabulary: Set<String> = emptySet()
    internal var activeLocalCursorContext: String = ""
    internal var activeCloud: CloudDictation? = null
    internal var activeFallbackCloud: CloudDictation? = null
    internal var activeFallbackLocalModel: Pair<LocalModelSpec, File>? = null
    internal var activeLive: GeminiLiveDictation? = null
    @Volatile
    internal var liveFailed: Boolean = false
    internal var activeIncremental: IncrementalWhisper? = null
    internal var activeOnlineStreamSessionId: Long = 0L
    internal var activeOnlineStreamChannel: Channel<ByteArray>? = null
    internal var activeOnlineStreamJob: Job? = null
    internal val twoStageMerger = TwoStageVoiceMerger()
    internal var activeVocabularyHint: String? = null
    internal var stopStartedAt = 0L
    internal var activeStrictLanguage = false
    internal var activeMultilingual = true
    internal var activeMultilingualLabel: String? = null
    internal var activeOfflineOnly = false
    internal var activeFormatting = true
    internal var transcriptionJob: Job? = null
    internal var warmJob: Job? = null
    @Volatile
    internal var usingLocalAudioCapture: Boolean = false

    internal val lifecycleGuard = VoiceSessionLifecycleGuard()

    /** Session state machine (IDLE…ERROR_RETRYABLE), driven by the callbacks below. */
    internal val sttStateMachine = VoiceSessionStateMachine()

    fun sttSessionState(): SttSessionState = sttStateMachine.state

    internal val partialStabilizer = PartialHypothesisStabilizer()
    internal val engineFailureTracker = VoiceEngineFailureTracker()
    internal var activeSessionPlan: VoiceSessionPlan? = null
    internal var activeMissingModelNotice: MissingLocalModelNotice? = null
    internal var activeSessionId: Long = 0L
    internal var activeStreamingModel: Pair<LocalModelSpec, File>? = null
    internal var lastPreviewText: String = ""
    internal var lastStopReason: WavStopReason = WavStopReason.USER_STOP

    internal var activeAllowRetryArtifact: Boolean = true
    internal var activeAllowRecoverableDraft: Boolean = true

    internal data class PendingCloudRetry(
        val cloud: CloudDictation?,
        val fallbackCloud: CloudDictation?,
        val fallbackLocal: Pair<LocalModelSpec, File>?,
        val languageHint: String?,
        val vocabHint: String?,
        val locale: String,
        val sessionId: Long = 0L
    )
    internal var pendingCloudRetry: PendingCloudRetry? = null

    internal var lastCommittedSnapshot: String = ""
    @Volatile
    internal var sessionActive: Boolean = false
    @Volatile
    internal var stopRequested: Boolean = false
    @Volatile
    internal var sessionGeneration: Int = 0

    internal val _state = MutableStateFlow(VoiceUiState())
    val state: StateFlow<VoiceUiState> = _state.asStateFlow()

    internal val systemSpeechRunner = SystemSpeechSessionRunner(
        context = context,
        mainHandler = mainHandler,
        isCurrentGeneration = { gen -> gen == sessionGeneration },
        isSessionActive = { sessionActive },
        isStopRequested = { stopRequested },
        isFormattingEnabled = { activeFormatting },
        onElapsedSeconds = { secs ->
            if (secs != _state.value.elapsedSeconds) {
                _state.value = _state.value.copy(elapsedSeconds = secs)
            }
        },
        onMaxDurationReached = { finishAndCommit() },
        onStateReady = { listening, processing, tag ->
            _state.value = _state.value.copy(
                isListening = listening,
                isProcessing = processing,
                errorMessage = null,
                activeLocaleTag = tag
            )
        },
        onRmsChanged = { rms -> _state.value = _state.value.copy(rmsDb = rms) },
        onEndOfSpeechWhileStopping = {
            _state.value = _state.value.copy(isListening = false, isProcessing = true)
        },
        onPartialJoined = { joined ->
            val display = partialStabilizer.update(joined)
            lastPreviewText = display
            _state.value = _state.value.copy(partialText = display)
            onPartialTextChanged?.invoke(display)
        },
        onSegmentRestartUi = { partial ->
            _state.value = _state.value.copy(
                isListening = true,
                isProcessing = false,
                partialText = partial
            )
        },
        onCommitText = { text -> commitAccumulatedText(text) },
        onFatalSessionError = { wasStopping, restartableError, message ->
            finishSession()
            _state.value = _state.value.copy(
                isListening = false,
                isProcessing = false,
                errorMessage = VoiceControllerCore.resolveFatalSystemSpeechErrorMessage(wasStopping, restartableError, message)
            )
        }
    )

    fun currentSessionId(): Long = activeSessionId

    fun tryMarkSessionCommitted(sessionId: Long): Boolean = lifecycleGuard.tryMarkCommitted(sessionId)

    fun currentSessionPlan(): VoiceSessionPlan? = activeSessionPlan

    fun engineFailureSnapshot(): Map<String, Int> = engineFailureTracker.snapshot()

    init {
        val createdAt = System.currentTimeMillis()
        controllerScope.launch {
            withContext(Dispatchers.IO) {
                runCatching {
                    context.cacheDir.listFiles()
                        ?.filter { VoiceControllerCore.isStaleWavFile(it.name, it.lastModified(), createdAt) }
                        ?.forEach { it.delete() }
                }
            }
        }
    }

    fun warmInstalledLocalModel(
        locale: String,
        preferredModelId: String,
        preferMultilingual: Boolean = false,
        hotwords: Set<String> = emptySet()
    ) = warmInstalledLocalModelImpl(locale, preferredModelId, preferMultilingual, hotwords)

    fun prepareOfflineSpeech(locale: String) {
        systemSpeechRunner.prepareOfflineSpeech(locale)
    }

    fun hasAudioPermission(): Boolean {
        return ContextCompat.checkSelfPermission(
            context,
            Manifest.permission.RECORD_AUDIO
        ) == PackageManager.PERMISSION_GRANTED
    }

    fun markConfigurationPause() {
        if (VoiceControllerCore.shouldMarkConfigPause(_state.value.isListening, usingLocalAudioCapture)) {
            wasListeningBeforeConfigChange = true
            pausedAtMs = System.currentTimeMillis()
        }
    }

    fun resumeIfWithinGrace(graceMs: Long, strictLanguageLock: Boolean) = resumeIfWithinGraceImpl(graceMs, strictLanguageLock)

    fun toggleMinimized() {
        _state.value = _state.value.copy(isMinimized = !_state.value.isMinimized)
    }

    fun togglePause() {
        if (!VoiceControllerCore.canTogglePause(sessionActive, usingLocalAudioCapture, stopRequested)) return
        val nextPaused = !wavRecorder.isPaused()
        if (wavRecorder.setPaused(nextPaused)) {
            if (nextPaused) sttStateMachine.onPause() else sttStateMachine.onResume()
            _state.value = VoiceControllerCore.applyPauseToggle(_state.value, nextPaused)
        }
    }

    fun clearError() {
        clearPendingRetry()
        if (VoiceControllerCore.hasErrorOrRetry(_state.value)) {
            _state.value = _state.value.copy(errorMessage = null, canRetry = false)
        }
    }

    fun clearPendingRetryAudio() = clearPendingRetry()
    fun restoreRecoverableDraft(): Boolean = restoreRecoverableDraftImpl()
    fun discardRecoverableDraft() = discardRecoverableDraftImpl()

    internal fun clearPendingRetry() {
        lifecycleGuard.clearRetryArtifact()
        pendingCloudRetry = null
    }

    fun retryLastFailedCloud(): Boolean = retryLastFailedCloudImpl()

    fun beginExternalProcessing(label: String) {
        _state.value = VoiceControllerCore.buildExternalProcessingUiState(_state.value, label)
    }

    fun finishExternalProcessing(errorMessage: String? = null) {
        _state.value = VoiceUiState(errorMessage = errorMessage)
    }

    fun startListening(
        locale: String,
        strictLanguageLock: Boolean,
        engineMode: VoiceEngineMode,
        offlineOnly: Boolean,
        whisperModelId: String,
        formatText: Boolean,
        cloud: CloudDictation? = null,
        live: GeminiLiveConfig? = null,
        fallbackCloud: CloudDictation? = null,
        vocabularyHint: String? = null,
        multilingual: Boolean = false,
        multilingualLabel: String? = null,
        audioLlmModel: Pair<LocalModelSpec, File>? = null,
        voiceMode: VoiceDictationMode = VoiceDictationMode.NATURAL_CLEANUP,
        dialectProfile: DialectProfile = DialectProfile.STANDARD,
        customVocabulary: Set<String> = emptySet(),
        cursorContextForLocal: String = "",
        sessionPlan: VoiceSessionPlan? = null,
        missingModelNotice: MissingLocalModelNotice? = null,
        gesture: SttGesture = SttGesture.TAP,
        allowRetryArtifact: Boolean = true,
        allowSystemSpeechFallbackConsent: Boolean = false
    ) = startListeningImpl(locale, strictLanguageLock, engineMode, offlineOnly, whisperModelId, formatText, cloud, live, fallbackCloud, vocabularyHint, multilingual, multilingualLabel, audioLlmModel, voiceMode, dialectProfile, customVocabulary, cursorContextForLocal, sessionPlan, missingModelNotice, gesture, allowRetryArtifact, allowSystemSpeechFallbackConsent)

    internal fun showError(message: String, canRetry: Boolean = false, recoverableDraft: RecoverableDictationDraft? = null) {
        sttStateMachine.onError(retryable = canRetry)
        _state.value = VoiceUiState(errorMessage = message, canRetry = canRetry, recoverableDraft = recoverableDraft)
    }

    internal fun resolveInstalledPairById(modelId: String?): Pair<LocalModelSpec, File>? {
        val id = modelId?.trim()?.takeIf { it.isNotEmpty() } ?: return null
        val spec = LocalModelCatalog.findById(id) ?: return null
        val file = modelManager.installedModelFile(id) ?: return null
        return spec to file
    }

    internal fun startTwoPassSession(
        plan: VoiceSessionPlan,
        locale: String,
        strictLanguageLock: Boolean,
        cloud: CloudDictation?,
        live: GeminiLiveConfig?,
        fallbackCloud: CloudDictation?,
        audioLlmModel: Pair<LocalModelSpec, File>?
    ) = startTwoPassSessionImpl(plan, locale, strictLanguageLock, cloud, live, fallbackCloud, audioLlmModel)

    internal fun startSystemSpeechSession(locale: String, strictLanguageLock: Boolean, onDevice: Boolean) = startSystemSpeechSessionImpl(locale, strictLanguageLock, onDevice)

    internal fun finishSession(clearComposing: Boolean = true) = finishSessionImpl(clearComposing)

    internal fun commitAccumulatedText(rawText: String) = commitAccumulatedTextImpl(rawText)

    fun finishAndCommit() = finishAndCommitImpl()

    internal fun transcribeCaptureTwoPass(
        generation: Int,
        sessionId: Long,
        plan: VoiceSessionPlan
    ) {
        val finalLocalModel = activeLocalModel
        val streamingModel = activeStreamingModel
        val audioLlm = activeAudioLlmModel
        val cloud = activeCloud
        val fallbackCloud = activeFallbackCloud
        val fallbackLocal = VoiceControllerCore.resolveFallbackLocalAfterStop(activeFallbackLocalModel, finalLocalModel, streamingModel)
        val live = activeLive?.takeUnless { liveFailed }
        val incremental = activeIncremental
        val vocabHint = activeVocabularyHint
        val languageHint = VoiceControllerCore.resolveLanguageHint(
            modelKind = finalLocalModel?.first?.kind,
            locale = activeLocale,
            strictLanguage = activeStrictLanguage,
            multilingual = activeMultilingual
        )
        val de = KeyboardLocales.baseLang(activeLocale) == "de"

        _state.value = _state.value.copy(
            processingLabel = VoiceControllerCore.resolveTwoPassProcessingLabel(plan.finalEngine, de)
        )

        transcriptionJob = controllerScope.launch {
            val recording = wavRecorder.stopAndGetResult()
            if (generation != sessionGeneration || !lifecycleGuard.isCurrent(sessionId) || !sessionActive) {
                recording?.file?.delete()
                return@launch
            }

            // Finish Pass-1 preview handles so we have any fallback preview text and release native streams.
            val onlineStreamId = activeOnlineStreamSessionId
            val onlineStreamChannel = activeOnlineStreamChannel
            val onlineStreamJob = activeOnlineStreamJob
            activeOnlineStreamChannel = null
            activeOnlineStreamJob = null
            activeOnlineStreamSessionId = 0L
            onlineStreamChannel?.close()
            onlineStreamJob?.join()
            val streamedSherpa = if (onlineStreamId > 0L) {
                VoiceCaptureTranscriber.finishOnlineStreamRouted(onlineStreamId).getOrDefault("")
            } else {
                ""
            }
            val incrementalPreview = incremental?.finish().orEmpty()
            val livePreview = live?.finish()?.getOrNull().orEmpty()
            val bestPreviewText = VoiceControllerCore.resolveBestPreviewText(
                streamedSherpa,
                livePreview,
                incrementalPreview,
                lastPreviewText
            )

            if (recording == null || recording.isTooShort || recording.isSilent) {
                recording?.file?.delete()
                val draft = captureRecoverableDraftIfAllowed(sessionId, bestPreviewText, recording?.stopReason ?: lastStopReason)
                finishSession(clearComposing = true)
                showError(VoiceControllerCore.resolveTwoPassEmptyCaptureError(recording?.stopReason ?: lastStopReason, de), recoverableDraft = draft)
                return@launch
            }

            var outputFormatted = false
            var keepWavForRetry = false
            var finalResult: Result<String> = Result.failure(IllegalStateException("No final pass engine succeeded"))
            var usedEngine: VoiceFinalEngine? = null
            var directInsert: DirectTranscription? = null

            try {
                var handledDirect = false
                var chainPlan = plan
                if (plan.directAudioEnabled && cloud != null && cloud.isDirectAudioEnabled) {
                    val directRes = withTimeoutOrNull(plan.resourceLimits.maxFinalDecodeTimeoutMs) {
                        cloud.transcribeDirect(recording.file, languageHint)
                    } ?: Result.failure(IllegalStateException("Gemini direct-audio timeout"))
                    val direct = directRes.getOrNull()
                    when {
                        direct != null && direct.text.isNotBlank() -> {
                            engineFailureTracker.recordSuccess(VoicePipelinePolicy.ENGINE_KEY_CLOUD_GEMINI)
                            directInsert = direct
                            outputFormatted = true
                            finalResult = Result.success(direct.text)
                            usedEngine = VoiceFinalEngine.CLOUD_GEMINI_TRANSCRIBE
                            handledDirect = true
                        }
                        direct != null && direct.rawTranscript.isNotBlank() -> {
                            engineFailureTracker.recordSuccess(VoicePipelinePolicy.ENGINE_KEY_CLOUD_GEMINI)
                            outputFormatted = false
                            finalResult = Result.success(direct.rawTranscript)
                            usedEngine = VoiceFinalEngine.CLOUD_GEMINI_TRANSCRIBE
                            handledDirect = true
                        }
                        else -> {
                            engineFailureTracker.recordFailure(VoicePipelinePolicy.ENGINE_KEY_CLOUD_GEMINI)
                            finalResult = directRes.map { it.text }
                            chainPlan = plan.copy(
                                fallbackChain = plan.fallbackChain.filterNot {
                                    it == VoiceFinalEngine.CLOUD_GEMINI_TRANSCRIBE
                                }
                            )
                        }
                    }
                }

                if (!handledDirect) {
                    val outcome = VoiceCaptureTranscriber.runTwoPassFinalChain(
                        TwoPassFinalRequest(
                            wavFile = recording.file,
                            plan = chainPlan,
                            cloud = cloud,
                            fallbackCloud = fallbackCloud,
                            fallbackLocal = fallbackLocal,
                            finalLocalModel = finalLocalModel,
                            streamingModel = streamingModel,
                            audioLlm = audioLlm,
                            liveFormatsText = live?.formatsText == true,
                            livePreviewNotBlank = livePreview.isNotBlank(),
                            bestPreviewText = bestPreviewText,
                            languageHint = languageHint,
                            vocabHint = vocabHint,
                            voiceMode = activeVoiceMode,
                            customVocabulary = activeCustomVocabulary,
                            dialectProfile = activeDialectProfile,
                            cursorContext = activeLocalCursorContext,
                            failureTracker = engineFailureTracker
                        )
                    )
                    outputFormatted = outcome.outputFormatted
                    finalResult = outcome.result
                    usedEngine = outcome.usedEngine
                }

                if (VoiceControllerCore.shouldSaveRetryArtifact(
                        isFailureOrBlank = finalResult.isFailure || finalResult.getOrNull().isNullOrBlank(),
                        allowRetryArtifact = activeAllowRetryArtifact,
                        hasRetryEngine = cloud != null || fallbackCloud != null || fallbackLocal != null
                    ) &&
                    recording.file.length() in (WavHeaderUtil.HEADER_BYTES + 1L)..VoiceRetryArtifact.MAX_RETRY_AUDIO_BYTES.toLong()
                ) {
                    val ramBytes = runCatching { recording.file.inputStream().use { it.readBytes() } }.getOrNull()
                    if (ramBytes != null && lifecycleGuard.registerRetryAudioBytes(sessionId, ramBytes)) {
                        keepWavForRetry = true
                    }
                }
            } finally {
                // Disk WAV is always deleted immediately; optional retry audio lives in RAM only (<= 2 min).
                runCatching { recording.file.delete() }
            }

            if (generation != sessionGeneration || !lifecycleGuard.isCurrent(sessionId) || !sessionActive) {
                if (keepWavForRetry) {
                    lifecycleGuard.clearRetryArtifact()
                }
                return@launch
            }

            val text = finalResult.getOrNull().orEmpty().trim()
            when (
                val outcome = VoiceControllerCore.resolveTwoPassCaptureOutcome(
                    text = text,
                    keepWavForRetry = keepWavForRetry,
                    retryFileExists = lifecycleGuard.hasValidRetryArtifact(),
                    de = de
                )
            ) {
                is VoiceControllerCore.CaptureOutcome.Commit -> {
                    Log.i(
                        "TapwingVoice",
                        "Canonical two-pass final succeeded via=${usedEngine?.name} (direct=${directInsert != null}, skipReason=${plan.resourceLimits.skipSecondPassReason ?: "none"})"
                    )
                    val direct = directInsert
                    finishSession(clearComposing = direct != null)
                    _state.value = VoiceUiState()
                    sttStateMachine.onCommitted()
                    if (direct != null && onDirectAudioReady != null) {
                        onDirectAudioReady.invoke(direct)
                    } else {
                        onTranscriptReady(outcome.text, outputFormatted)
                    }
                }
                is VoiceControllerCore.CaptureOutcome.RetryableError -> {
                    val draft = captureRecoverableDraftIfAllowed(sessionId, bestPreviewText, lastStopReason, DraftRecoveryReason.FINAL_PASS_FAILED)
                    finishSession(clearComposing = true)
                    pendingCloudRetry = PendingCloudRetry(
                        cloud = cloud,
                        fallbackCloud = fallbackCloud,
                        fallbackLocal = fallbackLocal,
                        languageHint = languageHint,
                        vocabHint = vocabHint,
                        locale = activeLocale,
                        sessionId = sessionId
                    )
                    showError(message = outcome.message, canRetry = true, recoverableDraft = draft)
                }
                is VoiceControllerCore.CaptureOutcome.Error -> {
                    val draft = captureRecoverableDraftIfAllowed(sessionId, bestPreviewText, lastStopReason, DraftRecoveryReason.FINAL_PASS_FAILED)
                    finishSession(clearComposing = true)
                    showError(outcome.message, recoverableDraft = draft)
                }
            }
        }
    }

    fun recordInsertionTiming() {
        if (stopStartedAt == 0L) return
        Log.i("TapwingVoice", "Stop to insert (${activeEngineMode.name}): ${SystemClock.elapsedRealtime() - stopStartedAt} ms")
        stopStartedAt = 0L
    }

    fun cancel(keepRotationResume: Boolean = false) = cancelImpl(keepRotationResume)

    fun destroy() = destroyImpl()

    internal enum class CloudModeRoute {
        USE_CLOUD,
        USE_LOCAL_FALLBACK,
        ERROR_OFFLINE_NO_MODEL,
        ERROR_MISSING_KEY
    }

    internal enum class LocalVoiceRoute {
        AUDIO_LLM,
        SHERPA_LOCAL,
        ANDROID_OFFLINE_STRICT,
        BEST_LOCAL,
        SYSTEM_SPEECH,
        ERROR_NO_LOCAL_MODEL
    }

    companion object {
        internal const val MAX_CONSECUTIVE_SPEECH_ERRORS =
            SystemSpeechSessionRunner.MAX_CONSECUTIVE_SPEECH_ERRORS

        fun isOnDeviceSpeechAvailable(context: Context): Boolean =
            SystemSpeechSessionRunner.isOnDeviceSpeechAvailable(context)

        internal fun shouldRestartSpeechSegment(
            stopRequested: Boolean,
            error: Int,
            consecutiveErrors: Int
        ): Boolean = SystemSpeechSessionRunner.shouldRestartSpeechSegment(
            stopRequested = stopRequested,
            error = error,
            consecutiveErrors = consecutiveErrors
        )

        internal fun resolveCloudModeRoute(
            offlineOnly: Boolean,
            hasCloud: Boolean,
            hasBestLocal: Boolean
        ): CloudModeRoute = when {
            offlineOnly && hasBestLocal -> CloudModeRoute.USE_LOCAL_FALLBACK
            offlineOnly -> CloudModeRoute.ERROR_OFFLINE_NO_MODEL
            hasCloud -> CloudModeRoute.USE_CLOUD
            hasBestLocal -> CloudModeRoute.USE_LOCAL_FALLBACK
            else -> CloudModeRoute.ERROR_MISSING_KEY
        }

        internal fun resolveLocalVoiceRoute(
            engineMode: VoiceEngineMode,
            hasAudioLlm: Boolean,
            hasSherpaMatchingLocale: Boolean,
            hasStrictAndroidOffline: Boolean,
            hasBestLocal: Boolean
        ): LocalVoiceRoute {
            if ((engineMode == VoiceEngineMode.LOCAL_WHISPER || engineMode == VoiceEngineMode.AUTO_LOCAL_FIRST) && hasAudioLlm) {
                return LocalVoiceRoute.AUDIO_LLM
            }
            if (engineMode == VoiceEngineMode.AUTO_LOCAL_FIRST && hasSherpaMatchingLocale) {
                return LocalVoiceRoute.SHERPA_LOCAL
            }
            if (engineMode == VoiceEngineMode.AUTO_LOCAL_FIRST && hasStrictAndroidOffline) {
                return LocalVoiceRoute.ANDROID_OFFLINE_STRICT
            }
            if (engineMode == VoiceEngineMode.LOCAL_WHISPER || engineMode == VoiceEngineMode.AUTO_LOCAL_FIRST) {
                if (hasBestLocal) return LocalVoiceRoute.BEST_LOCAL
                if (engineMode == VoiceEngineMode.LOCAL_WHISPER) return LocalVoiceRoute.ERROR_NO_LOCAL_MODEL
            }
            return LocalVoiceRoute.SYSTEM_SPEECH
        }
    }
}
