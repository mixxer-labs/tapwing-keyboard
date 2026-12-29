// SPDX-License-Identifier: GPL-3.0-or-later

package com.tapwing.keyboard.voice

import android.os.SystemClock
import android.speech.SpeechRecognizer
import android.util.Log
import com.tapwing.keyboard.ai.LocalAudioLlmEngine
import com.tapwing.keyboard.ai.LocalInferenceEngine
import com.tapwing.keyboard.ai.LocalModelSpec
import com.tapwing.keyboard.ai.SherpaOnnxEngine
import com.tapwing.keyboard.data.DialectProfile
import com.tapwing.keyboard.data.KeyboardLocales
import com.tapwing.keyboard.data.VoiceDictationMode
import com.tapwing.keyboard.data.VoiceEngineMode
import com.tapwing.keyboard.data.VoiceProcessingMode
import com.tapwing.keyboard.stt.SttGesture
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import java.io.File
import java.util.concurrent.ConcurrentLinkedQueue

internal fun TapwingVoiceController.retryLastFailedCloudImpl() : Boolean {
    val pending = pendingCloudRetry ?: return false
    pendingCloudRetry = null
    sttStateMachine.onRetry()
    val artifact = lifecycleGuard.consumeValidRetryArtifact()
    if (!VoiceControllerCore.canConsumeRetryArtifact(
            artifact?.sessionId,
            pending.sessionId,
            artifact != null && artifact.audioBytes.size > WavHeaderUtil.HEADER_BYTES
        )
    ) {
        artifact?.wipe()
        _state.value = _state.value.copy(errorMessage = null, canRetry = false)
        return false
    }
    val retryBytes = artifact?.audioBytes ?: return false
    val de = KeyboardLocales.baseLang(pending.locale) == "de"
    val generation = ++sessionGeneration
    activeSessionId = lifecycleGuard.beginSession()
    sessionActive = true
    stopRequested = true
    stopStartedAt = SystemClock.elapsedRealtime()
    _state.value = VoiceControllerCore.buildRetryingUiState(pending.locale, de)
    transcriptionJob = controllerScope.launch {
        var outputFormatted = false
        val tempWav = runCatching {
            File.createTempFile("tapwing_retry_", ".wav", context.cacheDir).also { file ->
                file.writeBytes(retryBytes)
            }
        }.getOrNull()
        retryBytes.fill(0)
        if (tempWav == null) {
            if (generation != sessionGeneration || !sessionActive) return@launch
            finishSession()
            showError(
                if (de) "Wiederholen fehlgeschlagen." else "Retry failed."
            )
            return@launch
        }
        val result: Result<String> = try {
            val (chainResult, fmt) = VoiceCaptureTranscriber.transcribeWithCloudFallbackChain(
                wavFile = tempWav,
                cloud = pending.cloud,
                fallbackCloud = pending.fallbackCloud,
                fallbackLocal = pending.fallbackLocal,
                languageHint = pending.languageHint,
                vocabHint = pending.vocabHint
            )
            outputFormatted = fmt
            chainResult
        } finally {
            runCatching { tempWav.delete() }
        }
        if (generation != sessionGeneration || !sessionActive) return@launch
        finishSession()
        when (val outcome = VoiceControllerCore.resolveRetryCompletionOutcome(result.isFailure, result.getOrNull().orEmpty(), de)) {
            is VoiceControllerCore.CaptureOutcome.Error -> showError(outcome.message)
            is VoiceControllerCore.CaptureOutcome.RetryableError -> showError(outcome.message, canRetry = true)
            is VoiceControllerCore.CaptureOutcome.Commit -> {
                _state.value = VoiceUiState()
                sttStateMachine.onCommitted()
                onTranscriptReady(outcome.text, outputFormatted)
            }
        }
    }
    return true
}

internal fun TapwingVoiceController.startListeningImpl(
    locale: String,
    strictLanguageLock: Boolean,
    engineMode: VoiceEngineMode,
    offlineOnly: Boolean,
    whisperModelId: String,
    formatText: Boolean,
    cloud: CloudDictation?,
    live: GeminiLiveConfig?,
    fallbackCloud: CloudDictation?,
    vocabularyHint: String?,
    multilingual: Boolean,
    multilingualLabel: String?,
    audioLlmModel: Pair<LocalModelSpec, File>?,
    voiceMode: VoiceDictationMode,
    dialectProfile: DialectProfile,
    customVocabulary: Set<String>,
    cursorContextForLocal: String,
    sessionPlan: VoiceSessionPlan?,
    missingModelNotice: MissingLocalModelNotice?,
    gesture: SttGesture,
    allowRetryArtifact: Boolean,
    allowSystemSpeechFallbackConsent: Boolean) {
    if (!VoiceControllerCore.canStartListening(sessionActive, _state.value.isProcessing)) return
    clearPendingRetry()
    sttStateMachine.onStart(gesture)
    activeAllowRetryArtifact = VoiceControllerCore.computeAllowRetryArtifact(allowRetryArtifact, offlineOnly)
    activeLocale = locale
    activeEngineMode = engineMode
    activeWhisperModelId = whisperModelId
    activeMultilingual = multilingual
    activeMultilingualLabel = multilingualLabel
    activeStrictLanguage = strictLanguageLock && !multilingual
    activeFormatting = formatText
    activeOfflineOnly = offlineOnly
    activeVocabularyHint = vocabularyHint?.trim()?.takeIf { it.isNotEmpty() }
    activeVoiceMode = voiceMode
    activeDialectProfile = dialectProfile
    activeCustomVocabulary = customVocabulary
    activeLocalCursorContext = cursorContextForLocal
    activeSessionPlan = sessionPlan
    activeMissingModelNotice = missingModelNotice
    partialStabilizer.reset()
    lastPreviewText = ""
    lastStopReason = WavStopReason.USER_STOP
    stopStartedAt = 0L

    if (!hasAudioPermission()) {
        onNeedAudioPermission()
        return
    }
    val effectivePlan = sessionPlan ?: VoicePipelinePolicy.createPlan(
        VoicePolicyInput(
            processingMode = if (offlineOnly) VoiceProcessingMode.OFFLINE_ONLY else VoiceProcessingMode.AUTOMATIC,
            writingMode = voiceMode,
            legacyEngineMode = engineMode,
            activeLocale = locale,
            multilingualCodeSwitching = multilingual,
            isIncognitoMode = offlineOnly,
            installedModels = VoicePipelinePolicy.resolveInstalledVoiceModels(
                modelManager = modelManager,
                locale = locale,
                preferredSpeechId = whisperModelId,
                preferredAudioLlmId = audioLlmModel?.first?.id.orEmpty(),
                preferMultilingual = multilingual
            ),
            androidOnDeviceAvailable = TapwingVoiceController.isOnDeviceSpeechAvailable(context),
            androidSystemSpeechAvailable = !offlineOnly && SpeechRecognizer.isRecognitionAvailable(context),
            allowSystemSpeechFallbackConsent = allowSystemSpeechFallbackConsent && !offlineOnly,
            sessionEngineFailures = engineFailureSnapshot()
        )
    )
    activeSessionPlan = effectivePlan
    activeAllowRecoverableDraft = effectivePlan.privacyPolicy.recoverableDraftAllowed
    lifecycleGuard.clearRecoverableDraft()
    startTwoPassSession(
        plan = effectivePlan,
        locale = locale,
        strictLanguageLock = strictLanguageLock,
        cloud = cloud,
        live = live,
        fallbackCloud = fallbackCloud,
        audioLlmModel = audioLlmModel
    )
}

internal fun TapwingVoiceController.startTwoPassSessionImpl(
    plan: VoiceSessionPlan,
    locale: String,
    strictLanguageLock: Boolean,
    cloud: CloudDictation?,
    live: GeminiLiveConfig?,
    fallbackCloud: CloudDictation?,
    audioLlmModel: Pair<LocalModelSpec, File>?) {
    val de = KeyboardLocales.baseLang(locale) == "de"
    when (
        VoiceControllerCore.resolveTwoPassEntryAction(
            plan = plan,
            systemSpeechAvailable = SpeechRecognizer.isRecognitionAvailable(context)
        )
    ) {
        VoiceControllerCore.TwoPassEntryAction.SYSTEM_CLOUD_FALLBACK -> {
            activeSessionId = lifecycleGuard.beginSession()
            startSystemSpeechSession(locale, strictLanguageLock, onDevice = false)
            return
        }
        VoiceControllerCore.TwoPassEntryAction.ERROR_NO_MODEL -> {
            showError(
                if (de) "Kein Sprachmodell verfügbar. Lade in den Diktat-Einstellungen ein Offline-Modell."
                else "No speech model available. Download an offline model in Dictation settings."
            )
            return
        }
        VoiceControllerCore.TwoPassEntryAction.SYSTEM_ON_DEVICE -> {
            activeSessionId = lifecycleGuard.beginSession()
            startSystemSpeechSession(locale, strictLanguageLock, onDevice = true)
            return
        }
        VoiceControllerCore.TwoPassEntryAction.LOCAL_TWO_PASS -> Unit
    }

    clearPendingRetry()
    val sessionId = lifecycleGuard.beginSession()
    activeSessionId = sessionId
    val generation = ++sessionGeneration
    sessionActive = true
    stopRequested = false
    usingLocalAudioCapture = true
    liveFailed = false
    partialStabilizer.reset()
    lastPreviewText = ""
    lastStopReason = WavStopReason.USER_STOP

    val streamingPair = resolveInstalledPairById(plan.preferredStreamingModelId)
        ?: modelManager.bestInstalledStreamingModel(locale, activeMultilingual)
    val finalLocalPair = resolveInstalledPairById(plan.preferredFinalLocalModelId)
        ?: modelManager.bestInstalledSpeechModel(
            preferredId = activeWhisperModelId,
            locale = locale,
            preferMultilingual = activeMultilingual
        )
    val finalAudioLlmPair = audioLlmModel ?: resolveInstalledPairById(plan.preferredAudioLlmModelId)

    activeStreamingModel = streamingPair
    activeLocalModel = finalLocalPair
    activeAudioLlmModel = finalAudioLlmPair
    activeCloud = if (plan.privacyPolicy.cloudAudioAllowed) cloud else null
    activeFallbackCloud = if (plan.privacyPolicy.cloudAudioAllowed) fallbackCloud else null
    activeFallbackLocalModel = finalLocalPair ?: streamingPair
    activeSherpaStream = null
    activeSherpaStreamJob = null

    fun emitStabilizedPreview(rawText: String) {
        if (generation != sessionGeneration || !lifecycleGuard.isCurrent(sessionId) || !_state.value.isListening) {
            return
        }
        val stabilized = partialStabilizer.update(rawText)
        if (VoiceControllerCore.shouldUpdatePartialPreview(stabilized, lastPreviewText)) {
            lastPreviewText = stabilized
            _state.value = _state.value.copy(partialText = stabilized)
            onPartialTextChanged?.invoke(stabilized)
        }
    }

    val liveSession = if (!plan.directAudioEnabled &&
        plan.previewEngine == VoicePreviewEngine.GEMINI_LIVE_STREAM &&
        plan.privacyPolicy.cloudAudioAllowed &&
        live != null
    ) {
        GeminiLiveDictation(
            config = live,
            onPreview = { text -> mainHandler.post { if (!liveFailed) emitStabilizedPreview(text) } },
            onFailure = {
                mainHandler.post {
                    if (generation == sessionGeneration && lifecycleGuard.isCurrent(sessionId) && sessionActive) {
                        liveFailed = true
                        engineFailureTracker.recordFailure(VoicePipelinePolicy.ENGINE_KEY_GEMINI_LIVE)
                        activeLive?.close()
                        activeLive = null
                        val hasFallback = activeFallbackCloud != null || activeFallbackLocalModel != null
                        if (hasFallback && !stopRequested) {
                            _state.value = _state.value.copy(
                                isCloud = activeFallbackCloud != null,
                                isLocalWhisper = activeFallbackCloud == null && activeFallbackLocalModel != null,
                                engineLabel = activeFallbackCloud?.let { "Cloud" }
                                    ?: activeFallbackLocalModel?.first?.shortEngineLabel,
                                processingLabel = null
                            )
                        } else if (!stopRequested) {
                            wavRecorder.cancelAndDelete()
                            finishSession(clearComposing = true)
                            showError(
                                if (de) "Gemini Live ist nicht erreichbar. Prüfe Netz und Schlüssel."
                                else "Gemini Live is unavailable. Check your connection and key."
                            )
                        }
                    }
                }
            }
        )
    } else null

    val langHint = VoiceControllerCore.resolveLanguageHint(
        modelKind = finalLocalPair?.first?.kind,
        locale = locale,
        strictLanguage = activeStrictLanguage,
        multilingual = activeMultilingual
    )
    val useSherpaStreamingPreview = plan.previewEngine == VoicePreviewEngine.SHERPA_STREAMING && streamingPair != null
    val hotwords = IncrementalWhisper.parseHotwords(activeVocabularyHint)
    val preStreamBuffer = if (useSherpaStreamingPreview) ConcurrentLinkedQueue<ByteArray>() else null
    val streamingDeferred = if (plan.previewEngine == VoicePreviewEngine.SHERPA_STREAMING && streamingPair != null) {
        controllerScope.async(Dispatchers.Default) {
            val res = SherpaOnnxEngine.createStreamingSession(
                scope = controllerScope,
                spec = streamingPair.first,
                modelDir = streamingPair.second,
                languageCode = VoiceControllerCore.resolveStreamingLanguageCode(locale, activeMultilingual),
                hotwords = hotwords,
                onPreview = { text -> mainHandler.post { emitStabilizedPreview(text) } }
            )
            val session = res.getOrNull()
            if (session == null) {
                engineFailureTracker.recordFailure(VoicePipelinePolicy.ENGINE_KEY_SHERPA_STREAMING)
            }
            if (session != null && generation == sessionGeneration && lifecycleGuard.isCurrent(sessionId) && sessionActive) {
                val buf = preStreamBuffer
                if (buf != null) {
                    synchronized(buf) {
                        while (true) {
                            val queued = buf.poll() ?: break
                            session.offerPcm(queued, queued.size)
                        }
                        activeSherpaStream = session
                    }
                } else {
                    activeSherpaStream = session
                }
            } else {
                preStreamBuffer?.clear()
                session?.cancel()
            }
            session
        }
    } else null
    activeSherpaStreamJob = streamingDeferred

    val incremental = if (plan.previewEngine == VoicePreviewEngine.INCREMENTAL_LOCAL_STT && finalLocalPair != null) {
        IncrementalWhisper(
            scope = controllerScope,
            model = finalLocalPair.second,
            language = langHint,
            vocabularyHint = activeVocabularyHint,
            modelSpec = finalLocalPair.first,
            onPreview = ::emitStabilizedPreview
        )
    } else null

    activeLive = liveSession
    activeIncremental = incremental
    val wavFile = File(context.cacheDir, "tapwing_voice_${java.util.UUID.randomUUID()}.wav")

    val pcmHook: ((ByteArray, Int) -> Unit)? = when {
        liveSession != null -> { pcmBytes, count -> if (!liveFailed) liveSession.offerPcm(pcmBytes, count) }
        useSherpaStreamingPreview -> { pcmBytes, count ->
            val session = activeSherpaStream
            if (session != null) {
                session.offerPcm(pcmBytes, count)
            } else if (preStreamBuffer != null) {
                synchronized(preStreamBuffer) {
                    val active = activeSherpaStream
                    if (active != null) {
                        active.offerPcm(pcmBytes, count)
                    } else if (VoiceControllerCore.shouldOfferPreStreamChunk(preStreamBuffer.size)) {
                        preStreamBuffer.offer(pcmBytes.copyOf(count))
                    }
                }
            }
        }
        else -> null
    }

    val started = wavRecorder.start(
        outputFile = wavFile,
        onPcm = pcmHook,
        canScheduleChunk = incremental?.let { it::canSchedule },
        onSpeechChunk = incremental?.let { it::offer },
        skipFinalTrim = plan.captureConfig.skipFinalTrim,
        chunkSoftMaxSeconds = plan.captureConfig.chunkSoftMaxSeconds,
        chunkHardMaxSeconds = plan.captureConfig.chunkHardMaxSeconds,
        maxDurationSeconds = plan.captureConfig.maxDurationSeconds,
        maxPcmBytes = plan.captureConfig.maxPcmBytes,
        silenceAutoStopMs = plan.captureConfig.silenceAutoStopMs,
        onReady = {
            mainHandler.post {
                if (generation == sessionGeneration && lifecycleGuard.isCurrent(sessionId) && _state.value.isListening) {
                    _state.value = _state.value.copy(processingLabel = null)
                }
            }
        },
        onRmsDb = { db ->
            mainHandler.post {
                if (generation == sessionGeneration && lifecycleGuard.isCurrent(sessionId) && _state.value.isListening) {
                    _state.value = _state.value.copy(rmsDb = db)
                }
            }
        },
        onElapsedSeconds = { seconds ->
            mainHandler.post {
                if (generation == sessionGeneration && lifecycleGuard.isCurrent(sessionId) && _state.value.isListening) {
                    _state.value = _state.value.copy(elapsedSeconds = seconds)
                    if (seconds >= plan.captureConfig.maxDurationSeconds) finishAndCommit()
                }
            }
        },
        onAutoStop = { reason ->
            mainHandler.post {
                if (generation == sessionGeneration && lifecycleGuard.isCurrent(sessionId) && sessionActive && !stopRequested) {
                    lastStopReason = reason
                    finishAndCommit()
                }
            }
        },
        onError = {
            mainHandler.post {
                if (generation == sessionGeneration && lifecycleGuard.isCurrent(sessionId) && sessionActive) {
                    wavRecorder.cancelAndDelete()
                    finishSession(clearComposing = true)
                    showError(if (de) "Mikrofon nicht verfügbar" else "Microphone unavailable")
                }
            }
        }
    )
    if (!started) {
        finishSession(clearComposing = true)
        showError(if (de) "Mikrofon wird noch freigegeben" else "Microphone is still closing")
        return
    }

    val isCloudFinal = VoiceControllerCore.isCloudFinalEngine(plan.finalEngine)
    val engineLabel = VoiceControllerCore.resolveTwoPassEngineLabel(
        hasLive = liveSession != null,
        isCloudFinal = isCloudFinal,
        audioLlmLabel = finalAudioLlmPair?.takeIf { plan.finalEngine == VoiceFinalEngine.LOCAL_AUDIO_LLM }?.first?.shortEngineLabel,
        streamingLabel = streamingPair?.first?.shortEngineLabel,
        finalLocalLabel = finalLocalPair?.first?.shortEngineLabel,
        de = de
    )
    _state.value = VoiceControllerCore.buildTwoPassListeningUiState(
        locale = locale,
        isCloudFinal = isCloudFinal,
        engineLabel = engineLabel,
        isMultilingual = activeMultilingual,
        multilingualLabel = activeMultilingualLabel,
        missingModelNotice = activeMissingModelNotice,
        de = de
    )
    when (
        VoiceControllerCore.resolveWarmAfterStart(
            isCloudFinal = isCloudFinal,
            directAudioEnabled = plan.directAudioEnabled,
            isAudioLlmFinal = finalAudioLlmPair != null && plan.finalEngine == VoiceFinalEngine.LOCAL_AUDIO_LLM,
            hasLocalModel = finalLocalPair != null,
            hasIncremental = incremental != null,
            hasStreamingDeferred = streamingDeferred != null
        )
    ) {
        VoiceControllerCore.WarmAfterStartKind.AUDIO_LLM -> if (finalAudioLlmPair != null) {
            controllerScope.launch {
                LocalAudioLlmEngine.warmModel(finalAudioLlmPair.second, finalAudioLlmPair.first)
            }
        }
        VoiceControllerCore.WarmAfterStartKind.LOCAL_SPEECH -> if (finalLocalPair != null) {
            controllerScope.launch {
                LocalInferenceEngine.warmSpeechModel(
                    spec = finalLocalPair.first,
                    modelPath = finalLocalPair.second,
                    languageCode = langHint,
                    hotwords = hotwords
                )
            }
        }
        VoiceControllerCore.WarmAfterStartKind.NONE -> Unit
    }
    Log.i("TapwingVoice", "Canonical two-pass plan: ${plan.diagnosticSummary}")
}

internal fun TapwingVoiceController.startSystemSpeechSessionImpl(locale: String, strictLanguageLock: Boolean, onDevice: Boolean) {
    sessionGeneration++
    sessionActive = true
    stopRequested = false
    usingLocalAudioCapture = false
    activeLocalModel = null
    activeAudioLlmModel = null
    activeCloud = null
    activeFallbackCloud = null
    activeFallbackLocalModel = null
    lastCommittedSnapshot = ""
    mainHandler.removeCallbacksAndMessages(null)
    val de = KeyboardLocales.baseLang(locale) == "de"
    _state.value = VoiceControllerCore.buildSystemSpeechListeningUiState(
        locale = locale,
        onDevice = onDevice,
        isMultilingual = activeMultilingual,
        multilingualLabel = activeMultilingualLabel,
        missingModelNotice = activeMissingModelNotice,
        de = de
    )
    systemSpeechRunner.startSession(
        generation = sessionGeneration,
        locale = locale,
        strictLanguageLock = strictLanguageLock && !activeMultilingual,
        onDevice = onDevice
    )
}
