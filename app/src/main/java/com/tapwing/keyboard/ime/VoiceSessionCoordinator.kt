// SPDX-License-Identifier: MIT

package com.tapwing.keyboard.ime

import android.content.Context
import android.view.inputmethod.InputConnection
import com.tapwing.keyboard.ai.LocalModelManager
import com.tapwing.keyboard.ai.WritingAction
import com.tapwing.keyboard.ai.WritingToolsEngine
import com.tapwing.keyboard.data.AiProviderType
import com.tapwing.keyboard.data.KeyboardLocales
import com.tapwing.keyboard.data.SecureKeyStorage
import com.tapwing.keyboard.data.TapwingPrefs
import com.tapwing.keyboard.data.TypingStatsStore
import com.tapwing.keyboard.data.VoiceEngineTierPreference
import com.tapwing.keyboard.dictionary.AdaptiveDictionaryStore
import com.tapwing.keyboard.stt.AppStyleProfile
import com.tapwing.keyboard.stt.AppStyleProfiles
import com.tapwing.keyboard.stt.SttGesture
import com.tapwing.keyboard.ui.keyboard.KeyboardPanelMode
import com.tapwing.keyboard.undo.UndoReason
import com.tapwing.keyboard.voice.DictationContextPolicy
import com.tapwing.keyboard.voice.ResolvedVoiceTier
import com.tapwing.keyboard.voice.TapwingVoiceController
import com.tapwing.keyboard.voice.VoiceEngineTierSelector
import com.tapwing.keyboard.voice.VoicePlan
import com.tapwing.keyboard.voice.VoiceSessionPlan
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch


internal class VoiceSessionCoordinator(
    internal val context: Context,
    internal val scope: CoroutineScope,
    internal val modelManager: LocalModelManager,
    internal val secureKeyStorage: SecureKeyStorage,
    internal val writingToolsEngine: WritingToolsEngine,
    internal val dictionaryStoreProvider: () -> AdaptiveDictionaryStore,
    internal val statsStoreProvider: () -> TypingStatsStore,
    internal val prefsProvider: () -> TapwingPrefs,
    internal val editorSnapshotProvider: () -> EditorSessionSnapshot,
    internal val inputViewActiveProvider: () -> Boolean,
    internal val connectionProvider: () -> InputConnection?,
    internal val updatePref: ((TapwingPrefs) -> TapwingPrefs) -> Unit,
    internal val onPanelChange: (KeyboardPanelMode) -> Unit,
    internal val onCloudBadgeChange: (String?) -> Unit,
    internal val onCommitTextWithUndo: (String, UndoReason, String) -> Boolean,
    internal val onRecordEditorUndo: (String, String, UndoReason, String) -> Unit,
    internal val onDeletePreviousWord: () -> Unit,
    internal val onPerformUndo: () -> Boolean,
    internal val onPerformEnter: (TextTarget) -> Unit,
    internal val onRefreshContext: () -> Unit,
    internal val onSavePendingVoiceDraft: (String?) -> Unit = {},
    internal val onAttachRawTranscript: (String, Boolean) -> Unit = { _, _ -> },
    internal val onVoiceVocabOffer: (Pair<String, String>?) -> Unit = {},
    internal val onVoiceCommitDiff: (VoiceCommitDiffEvent) -> Unit = {},
    onTranscriptReady: (String, Boolean) -> Unit
) {
    internal var streamingComposingActive: Boolean = false
    internal var activeComposingText: String = ""
    internal var activeSessionPlan: VoiceSessionPlan? = null
    internal var activeSessionId: Long = 0L
    internal var activeCustomVocabForSession: Set<String> = emptySet()
    internal var activeDirectAudioContext: DirectAudioSessionContext? = null
    internal val holdGestureTracker = VoiceHoldGestureTracker()

    val voiceController: TapwingVoiceController = TapwingVoiceController(
        context = context,
        modelManager = modelManager,
        onTranscriptReady = onTranscriptReady,
        onNeedAudioPermission = { PermissionBridgeActivity.requestRecordAudio(context) },
        onPartialTextChanged = { partial -> updateLiveComposingText(partial) },
        onDirectAudioReady = { direct -> handleDirectAudio(direct) }
    )

    var lastVoiceInsertedWords: Set<String> = emptySet()
        internal set

    var lastDictatedBlockText: String = ""
        internal set

    internal val voiceCommitDiffTracker = VoiceCommitDiffTracker()
    internal val detachedDictation = DetachedDictationSession()
    internal var detachedErrorJob: Job? = null

    internal var lastRawTranscriptForUndo: String = ""
    internal var lastCleanedTranscriptForSwap: String = ""
    internal var lastSwapIsShowingRaw: Boolean = false
    internal var sessionStyleOverride: AppStyleProfile? = null
    internal var speechTranslationState: SpeechTranslationSessionState = SpeechTranslationSessionState()

    internal fun effectiveStyleProfile(snapshot: EditorSessionSnapshot, prefs: TapwingPrefs = prefsProvider()): AppStyleProfile {
        if (snapshot.privateEditor || prefs.incognitoMode || !snapshot.languageToolsAllowed) {
            return AppStyleProfile.DEFAULT
        }
        val category = DictationContextPolicy.classifyField(snapshot)
        return sessionStyleOverride ?: AppStyleProfiles.fromCategory(category.name)
    }

    internal fun currentStyleOverrideOrDetected(): AppStyleProfile {
        return effectiveStyleProfile(editorSnapshotProvider(), prefsProvider())
    }

    fun cycleStyleProfile() {
        val snapshot = editorSnapshotProvider()
        val prefs = prefsProvider()
        if (snapshot.privateEditor || prefs.incognitoMode || !snapshot.languageToolsAllowed) {
            sessionStyleOverride = null
            return
        }
        val current = effectiveStyleProfile(snapshot, prefs)
        val order = listOf(
            AppStyleProfile.CASUAL_CHAT,
            AppStyleProfile.FORMAL_EMAIL,
            AppStyleProfile.NOTES_STRUCTURED,
            AppStyleProfile.CODE_TECHNICAL,
            AppStyleProfile.DEFAULT
        )
        val next = order[(order.indexOf(current) + 1) % order.size]
        sessionStyleOverride = next
    }

    internal var voicePrefs: TapwingPrefs? = null
    internal var voiceTierChain: List<ResolvedVoiceTier> = listOf(ResolvedVoiceTier.LOCAL_BASIC)
    internal var voiceEditJob: Job? = null
    internal var pendingWarmStartJob: Job? = null
    internal var voiceEditGeneration = 0
    @Volatile
    internal var cachedNanoPromptAvailable: Boolean = false


    internal fun updateLiveComposingText(partial: String) {
        val snapshot = editorSnapshotProvider()
        val prefs = prefsProvider()
        if (detachedDictation.isActive) {
            if (partial.isNotEmpty()) {
                detachedDictation.deliverPartial(
                    partial = partial,
                    currentEditorGeneration = snapshot.generation,
                    privateEditor = snapshot.privateEditor,
                    interactiveTypingAllowed = snapshot.interactiveTypingAllowed
                )
            }
            return
        }
        val ic = connectionProvider() ?: run {
            streamingComposingActive = false
            activeComposingText = ""
            return
        }
        if (partial.isEmpty()) {
            clearLiveComposingText()
            return
        }
        if (!VoiceCoordinatorCore.shouldUpdateLiveComposingText(
                hasConnection = true,
                inputViewActive = inputViewActiveProvider(),
                privateEditor = snapshot.privateEditor,
                incognitoMode = prefs.incognitoMode,
                interactiveTypingAllowed = snapshot.interactiveTypingAllowed,
                isSensitiveContextField = DictationContextPolicy.isSensitiveContextField(snapshot)
            )
        ) {
            return
        }
        runCatching {
            ic.setComposingText(partial, 1)
            streamingComposingActive = true
            activeComposingText = partial
        }
    }

    internal fun clearLiveComposingText() {
        if (!streamingComposingActive) return
        streamingComposingActive = false
        activeComposingText = ""
        val ic = connectionProvider() ?: return
        runCatching {
            ic.setComposingText("", 1)
            ic.finishComposingText()
        }
    }

    fun clearLastInsertedWords() {
        lastVoiceInsertedWords = emptySet()
        lastDictatedBlockText = ""
        voiceCommitDiffTracker.clear()
    }

    fun handleMicClicked() {
        val vs = voiceController.state.value
        val prefs = prefsProvider()
        when (VoiceCoordinatorCore.resolveMicClickAction(vs.isListening, vs.isProcessing, prefs.voiceOnboardingSeen, prefs.voiceMode)) {
            VoiceCoordinatorCore.MicAction.FINISH_AND_COMMIT -> {
                holdGestureTracker.cancel()
                voiceController.finishAndCommit()
            }
            VoiceCoordinatorCore.MicAction.OPEN_ONBOARDING -> onPanelChange(KeyboardPanelMode.VOICE_ONBOARDING)
            VoiceCoordinatorCore.MicAction.START_LISTENING,
            VoiceCoordinatorCore.MicAction.BLOCKED -> {
                onPanelChange(KeyboardPanelMode.KEYS)
                startVoice(gesture = SttGesture.TAP)
            }
        }
    }

    fun handleMicHoldStart(): Boolean {
        val vs = voiceController.state.value
        val prefs = prefsProvider()
        return when (VoiceCoordinatorCore.resolveMicHoldStartAction(vs.isListening, vs.isProcessing, prefs.voiceOnboardingSeen, prefs.voiceMode)) {
            VoiceCoordinatorCore.MicAction.BLOCKED -> holdGestureTracker.onHoldStart(canStart = false, started = false)
            VoiceCoordinatorCore.MicAction.OPEN_ONBOARDING -> {
                onPanelChange(KeyboardPanelMode.VOICE_ONBOARDING)
                holdGestureTracker.onHoldStart(canStart = false, started = false)
            }
            VoiceCoordinatorCore.MicAction.START_LISTENING,
            VoiceCoordinatorCore.MicAction.FINISH_AND_COMMIT -> {
                onPanelChange(KeyboardPanelMode.KEYS)
                startVoice(gesture = SttGesture.HOLD)
                holdGestureTracker.onHoldStart(canStart = true, started = voiceController.state.value.isListening)
            }
        }
    }

    fun handleMicHoldRelease() {
        val isListening = voiceController.state.value.isListening
        if (holdGestureTracker.consumeRelease(isListening)) {
            voiceController.finishAndCommit()
        }
    }

    fun resolveMultilingualLanguages(prefs: TapwingPrefs): Pair<List<String>, String?> =
        VoiceCoordinatorCore.resolveMultilingualLanguages(prefs)

    /**
     * Resolves the local-first Speech-to-Text translation route plan for the current editor and
     * privacy state (Issue #351). Never enables surrounding context or cloud calls in
     * `privateEditor`, `incognitoMode`, or `IME_FLAG_NO_PERSONALIZED_LEARNING`.
     */
    fun toggleMultilingual() {
        val next = !prefsProvider().voiceMultilingualCodeSwitching
        updatePref {
            it.copy(
                voiceMultilingualCodeSwitching = next,
                voiceStrictLanguageLock = if (next) false else it.voiceStrictLanguageLock
            )
        }
        val currentState = voiceController.state.value
        val (restartKind, restartDelayMs) = VoiceCoordinatorCore.resolveMultilingualToggleRestart(
            currentState.isListening,
            currentState.partialText
        )
        when (restartKind) {
            VoiceCoordinatorCore.MultilingualRestartKind.NONE -> Unit
            VoiceCoordinatorCore.MultilingualRestartKind.FINISH_THEN_RESTART -> {
                // Commit already spoken text cleanly instead of discarding it on language toggle.
                voiceController.finishAndCommit()
                scope.launch {
                    delay(restartDelayMs)
                    if (inputViewActiveProvider() && !voiceController.state.value.isListening && !voiceController.state.value.isProcessing) {
                        startVoice()
                    }
                }
            }
            VoiceCoordinatorCore.MultilingualRestartKind.CANCEL_THEN_RESTART -> {
                cancel()
                scope.launch {
                    delay(restartDelayMs)
                    if (inputViewActiveProvider()) startVoice()
                }
            }
        }
    }

    fun runQuickVoicePolish(action: WritingAction) {
        val snapshot = editorSnapshotProvider()
        val prefs = prefsProvider()
        if (!VoiceCoordinatorCore.canRunQuickPolish(snapshot.privateEditor, snapshot.languageToolsAllowed, prefs.aiWritingToolsEnabled)) return
        val target = connectionProvider()?.readWritingTarget() ?: return
        val fieldText = target.text
        if (fieldText.isBlank()) return
        val de = KeyboardLocales.baseLang(prefs.activeLocale) == "de"
        val processingPrefs = VoiceCoordinatorCore.sanitizePrefsForPrivacy(prefs, snapshot.privateEditor, includeCleanup = false)
        voiceEditGeneration++
        val generation = voiceEditGeneration
        voiceEditJob?.cancel()
        onCloudBadgeChange(VoiceCoordinatorCore.resolveProviderBadge(processingPrefs.aiProvider))
        voiceController.beginExternalProcessing(VoiceCoordinatorCore.resolveQuickPolishLabel(action, de))
        voiceEditJob = scope.launch {
            try {
                val appPkg = if (prefs.perAppLearningEnabled) snapshot.packageName else null
                val out = writingToolsEngine.runAction(
                    sourceText = fieldText,
                    action = action,
                    prefs = processingPrefs,
                    appPackage = appPkg,
                    onProviderAttempt = { activeProvider ->
                        if (generation == voiceEditGeneration) {
                            onCloudBadgeChange(VoiceCoordinatorCore.resolveProviderBadge(activeProvider))
                        }
                    }
                )
                val connection = connectionProvider()
                if (generation == voiceEditGeneration && inputViewActiveProvider() && connection != null &&
                    out.rewrittenText.isNotBlank() && target.replace(connection, out.rewrittenText)
                ) {
                    onRecordEditorUndo(
                        fieldText,
                        out.rewrittenText,
                        UndoReason.AI_REWRITE,
                        if (de) "KI rückgängig" else "Undo AI edit"
                    )
                    onRefreshContext()
                }
            } finally {
                if (generation == voiceEditGeneration) {
                    onCloudBadgeChange(null)
                    voiceController.finishExternalProcessing()
                }
            }
        }
    }

    fun startDetachedDictation(
        onTranscript: (String) -> Unit,
        onError: (String?) -> Unit
    ): Boolean {
        val snapshot = editorSnapshotProvider()
        if (!VoiceCoordinatorCore.canStartVoice(snapshot.privateEditor, snapshot.interactiveTypingAllowed)) {
            onError(null)
            return false
        }
        holdGestureTracker.cancel()
        clearLiveComposingText()
        detachedErrorJob?.cancel()
        voiceController.clearError()
        detachedDictation.start(
            editorGeneration = snapshot.generation,
            onTranscript = onTranscript,
            onError = onError
        )
        detachedErrorJob = scope.launch {
            voiceController.state.collect { state ->
                val error = state.errorMessage
                if (!error.isNullOrBlank() && detachedDictation.consumeError(error)) {
                    detachedErrorJob?.cancel()
                    detachedErrorJob = null
                }
            }
        }
        startVoice(gesture = SttGesture.TAP, detached = true)
        return true
    }

    fun stopDetachedDictation() {
        if (!detachedDictation.isActive) return
        holdGestureTracker.cancel()
        voiceController.finishAndCommit()
    }

    fun cancelDetachedDictation() {
        val wasActive = detachedDictation.isActive
        detachedErrorJob?.cancel()
        detachedErrorJob = null
        detachedDictation.clear()
        if (wasActive) {
            cancel()
        }
    }

    fun dispatchDetachedTranscript(raw: String): Boolean {
        if (!detachedDictation.isActive) return false
        val sessionId = activeSessionId
        if (sessionId > 0L && !voiceController.tryMarkSessionCommitted(sessionId)) {
            return true
        }
        val snapshot = editorSnapshotProvider()
        onCloudBadgeChange(null)
        detachedErrorJob?.cancel()
        detachedErrorJob = null
        activeDirectAudioContext = null
        activeSessionPlan = null
        activeSessionId = 0L
        voicePrefs = null
        return detachedDictation.consumeFinal(
            raw = raw,
            currentEditorGeneration = snapshot.generation,
            privateEditor = snapshot.privateEditor,
            interactiveTypingAllowed = snapshot.interactiveTypingAllowed
        )
    }


    fun retryLastVoice() {
        if (!voiceController.retryLastFailedCloud()) {
            startVoice()
        } else {
            activeSessionId = voiceController.currentSessionId()
        }
    }

    fun clearPendingRetryAudio() {
        voiceController.clearPendingRetryAudio()
    }

    fun cancel(keepRotationResume: Boolean = false) {
        holdGestureTracker.cancel()
        lastRawTranscriptForUndo = ""
        lastCleanedTranscriptForSwap = ""
        lastSwapIsShowingRaw = false
        onVoiceVocabOffer(null)
        clearLiveComposingText()
        detachedErrorJob?.cancel()
        detachedErrorJob = null
        detachedDictation.clear()
        voiceEditGeneration++
        pendingWarmStartJob?.cancel()
        pendingWarmStartJob = null
        voiceEditJob?.cancel()
        voiceEditJob = null
        onCloudBadgeChange(null)
        if (!keepRotationResume) {
            voicePrefs = null
            activeSessionPlan = null
            activeSessionId = 0L
            activeDirectAudioContext = null
            sessionStyleOverride = null
            voiceCommitDiffTracker.clear()
        }
        voiceController.cancel(keepRotationResume)
    }


    fun resolveSpeechTranslationPlan(
        sourceLanguage: String,
        targetLanguage: String,
        mlKitGenAiSpeechTranslationAvailable: Boolean = false,
        forWavAudio: Boolean = true
    ): SpeechTranslationRoutePlan = resolveSpeechTranslationPlanImpl(
        sourceLanguage, targetLanguage, mlKitGenAiSpeechTranslationAvailable, forWavAudio
    )

    suspend fun translateSpeechTranscript(
        transcript: String,
        sourceLanguage: String,
        targetLanguage: String,
        mlKitGenAiSpeechTranslationAvailable: Boolean = false,
        onMlKitGenAi: (suspend () -> Result<String>)? = null
    ): Result<SpeechTranslationExecutionResult> = translateSpeechTranscriptImpl(
        transcript, sourceLanguage, targetLanguage, mlKitGenAiSpeechTranslationAvailable, onMlKitGenAi
    )

    fun currentSpeechTranslationState(): SpeechTranslationSessionState = speechTranslationState

    suspend fun previewSpeechTranslation(
        transcript: String,
        sourceLanguage: String,
        targetLanguage: String,
        mlKitGenAiSpeechTranslationAvailable: Boolean = false,
        onMlKitGenAi: (suspend () -> Result<String>)? = null
    ): Result<SpeechTranslationSessionState> = previewSpeechTranslationImpl(
        transcript, sourceLanguage, targetLanguage, mlKitGenAiSpeechTranslationAvailable, onMlKitGenAi
    )

    fun commitPendingSpeechTranslation(): Boolean = commitPendingSpeechTranslationImpl()

    fun cancelPendingSpeechTranslation() {
        speechTranslationState = SpeechTranslationCommitStateMachine.cancel(speechTranslationState)
    }

    fun undoLastSpeechTranslation(): Boolean = undoLastSpeechTranslationImpl()

    fun startVoice(gesture: SttGesture = SttGesture.TAP, detached: Boolean = false) =
        startVoiceImpl(gesture, detached)

    fun handleTranscript(raw: String, alreadyFormatted: Boolean) =
        handleTranscriptImpl(raw, alreadyFormatted)

    fun handleDirectAudio(direct: com.tapwing.keyboard.stt.DirectTranscription) =
        handleDirectAudioImpl(direct)

    fun applyRawTranscriptSwap() = applyRawTranscriptSwapImpl()

    fun acceptVoiceVocabOffer(heardWord: String, correctedWord: String): Boolean =
        acceptVoiceVocabOfferImpl(heardWord, correctedWord)

    fun dismissVoiceVocabOffer() {
        onVoiceVocabOffer(null)
    }

    internal fun resolveEditTarget(useLastBlockFirst: Boolean, useSelection: Boolean = true): WritingTarget? =
        resolveEditTargetImpl(useLastBlockFirst, useSelection)

    internal fun executeVoicePlan(
        plan: VoicePlan,
        prefs: TapwingPrefs,
        processingPrefs: TapwingPrefs,
        dictionaryStore: AdaptiveDictionaryStore?,
        appPkg: String?,
        de: Boolean
    ) = executeVoicePlanImpl(plan, prefs, processingPrefs, dictionaryStore, appPkg, de)

    internal fun captureVoiceCommitSnapshot(
        committedText: String,
        prefs: TapwingPrefs,
        snapshot: EditorSessionSnapshot
    ) = captureVoiceCommitSnapshotImpl(committedText, prefs, snapshot)

    internal fun handleVoiceCommitDiff(event: VoiceCommitDiffEvent): Int =
        handleVoiceCommitDiffImpl(event)

    internal fun maybeLearnFromEditedVoiceBlock(prefs: TapwingPrefs) =
        maybeLearnFromEditedVoiceBlockImpl(prefs)

    internal fun insertVoiceText(
        text: String,
        prefs: TapwingPrefs,
        customUndoLabel: String? = null,
        rawTranscript: String? = null
    ) = insertVoiceTextImpl(text, prefs, customUndoLabel, rawTranscript)

    internal fun deletePreviousSentence(de: Boolean) = deletePreviousSentenceImpl(de)

    internal fun applyVoiceTextReplacement(targetText: String, replacementText: String, de: Boolean) =
        applyVoiceTextReplacementImpl(targetText, replacementText, de)

    internal fun clearWholeFieldWithUndo(de: Boolean) = clearWholeFieldWithUndoImpl(de)

    companion object {
        /**
         * Collects non-sensitive custom vocabulary terms from [AdaptiveDictionaryStore] and
         * non-sensitive [PersonalProfile] fields (first/last name, company, city) when not
         * in incognito or private editor mode. Never exposes passwords, OTPs, emails, phones, or addresses.
         */
        internal fun buildCustomVoiceVocabulary(
            prefs: TapwingPrefs,
            privateEditor: Boolean,
            dictionaryStore: AdaptiveDictionaryStore,
            appPackage: String?
        ): Set<String> {
            if (prefs.incognitoMode || privateEditor) return emptySet()
            val out = LinkedHashSet<String>(36)
            val seenLower = HashSet<String>(36)
            fun addUnique(raw: String) {
                val clean = raw.trim()
                if (clean.length in 2..36 && clean.any(Char::isLetter) && seenLower.add(clean.lowercase())) {
                    out += clean
                }
            }
            // Personal profile names and explicit custom hotwords always rank strictly ahead of generic learned words.
            val profile = prefs.personalProfile
            listOf(profile.firstName, profile.lastName, profile.company, profile.city).forEach(::addUnique)
            dictionaryStore.topCustomHotwordsForVoice(limit = 24).forEach(::addUnique)
            dictionaryStore.topVocabularyForVoice(appPackage = appPackage, limit = 24).forEach(::addUnique)
            return out
        }

        /**
         * Aligns cleanup provider routing with the resolved [VoiceEngineTierSelector] tier chain:
         * - LOCAL_BASIC forces pure rule-only cleanup (no LLM or cloud calls)
         * - LOCAL_PLUS / GEMINI_NANO enables on-device AI cleanup when selected
         * - Offline/unconsented cloud cleanup downgrades directly to local LLM or rules without network wait
         */
        internal fun applyVoiceTierToCleanupPrefs(
            prefs: TapwingPrefs,
            tierChain: List<ResolvedVoiceTier>,
            hasInstalledLocalLlm: Boolean
        ): TapwingPrefs {
            if (prefs.voiceEngineTier == VoiceEngineTierPreference.LOCAL_BASIC) {
                return prefs.copy(
                    voiceAiPolish = false,
                    cleanupProvider = AiProviderType.LOCAL_RULES,
                    cleanupFallbackProvider = AiProviderType.LOCAL_RULES
                )
            }
            val topTier = tierChain.firstOrNull() ?: ResolvedVoiceTier.LOCAL_BASIC
            var resolved = prefs

            if (resolved.cleanupProvider in WritingToolsEngine.CLOUD_PROVIDERS &&
                ResolvedVoiceTier.CLOUD !in tierChain
            ) {
                val localFallback = if (hasInstalledLocalLlm && ResolvedVoiceTier.LOCAL_PLUS in tierChain) {
                    AiProviderType.LOCAL_LLM
                } else if (ResolvedVoiceTier.GEMINI_NANO in tierChain) {
                    AiProviderType.GEMINI_NANO
                } else {
                    AiProviderType.LOCAL_RULES
                }
                resolved = resolved.copy(
                    cleanupProvider = localFallback,
                    cleanupFallbackProvider = AiProviderType.LOCAL_RULES
                )
            } else if (resolved.voiceAiPolish && resolved.cleanupProvider == AiProviderType.LOCAL_RULES) {
                when (topTier) {
                    ResolvedVoiceTier.LOCAL_PLUS -> if (hasInstalledLocalLlm) {
                        resolved = resolved.copy(
                            cleanupProvider = AiProviderType.LOCAL_LLM,
                            cleanupFallbackProvider = AiProviderType.LOCAL_RULES
                        )
                    }
                    ResolvedVoiceTier.GEMINI_NANO -> {
                        resolved = resolved.copy(
                            cleanupProvider = AiProviderType.GEMINI_NANO,
                            cleanupFallbackProvider = if (hasInstalledLocalLlm) AiProviderType.LOCAL_LLM else AiProviderType.LOCAL_RULES
                        )
                    }
                    else -> Unit
                }
            }
            return resolved
        }
    }
}
