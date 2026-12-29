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
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File


internal fun VoiceSessionCoordinator.resolveSpeechTranslationPlanImpl(
    sourceLanguage: String,
    targetLanguage: String,
    mlKitGenAiSpeechTranslationAvailable: Boolean = false,
    forWavAudio: Boolean = true
): SpeechTranslationRoutePlan {
    val prefs = prefsProvider()
    val snapshot = editorSnapshotProvider()
    val isSensitive = DictationContextPolicy.isSensitiveContextField(snapshot)
    val cloudProvider = prefs.aiProvider.takeIf(CloudProviderPolicy::isCloudProvider)
        ?: prefs.aiFallbackProvider.takeIf(CloudProviderPolicy::isCloudProvider)
        ?: AiProviderType.LOCAL_RULES
    val cachedCloudKey = if (CloudProviderPolicy.isCloudProvider(cloudProvider)) {
        secureKeyStorage.readKeyIfCached(cloudProvider)
    } else {
        ""
    }
    if (cachedCloudKey == null && CloudProviderPolicy.consentOrNull(prefs.consentedCloudProviders, cloudProvider) != null) {
        secureKeyStorage.warmCacheAsync()
    }
    val hasCloudKey = CloudProviderPolicy.isCloudProvider(cloudProvider) &&
        SecureKeyStorage.isValidApiKey(cachedCloudKey.orEmpty())
    val installedWhisper = if (forWavAudio) {
        modelManager.firstInstalledModel(
            kind = com.tapwing.keyboard.ai.LocalModelKind.WHISPER_STT,
            preferredId = prefs.selectedWhisperModelId
        ) != null
    } else {
        false
    }
    val hasInstalledAnyLocalAsr = installedWhisper || modelManager.bestInstalledSpeechModel(
        preferredId = prefs.selectedWhisperModelId,
        locale = sourceLanguage.ifBlank { prefs.activeLocale },
        preferMultilingual = true
    ) != null
    val hasInstalledLocalLlm = modelManager.bestInstalledLlmModel(prefs.selectedLlmModelId) != null
    return SpeechTranslationRouter.resolvePlan(
        SpeechTranslationRoutingInput(
            sourceLanguage = sourceLanguage,
            targetLanguage = targetLanguage,
            isPrivateEditor = snapshot.privateEditor,
            isIncognitoMode = prefs.incognitoMode,
            interactiveTypingAllowed = snapshot.interactiveTypingAllowed,
            languageToolsAllowed = snapshot.languageToolsAllowed,
            isSensitiveContextField = isSensitive,
            processingMode = VoiceCoordinatorCore.resolveEffectiveProcessingMode(
                prefs.sttPipelineMode,
                prefs.voiceProcessingMode
            ),
            sttPipelineMode = prefs.sttPipelineMode,
            hasValidatedNetwork = VoicePipelinePolicy.hasValidatedNetwork(context),
            hasInstalledWhisperModel = installedWhisper,
            hasInstalledAnyLocalAsr = hasInstalledAnyLocalAsr,
            hasInstalledLocalLlm = hasInstalledLocalLlm,
            mlKitGenAiSpeechTranslationAvailable = mlKitGenAiSpeechTranslationAvailable,
            geminiNanoAvailable = cachedNanoPromptAvailable,
            cloudProvider = cloudProvider,
            consentedCloudProviders = prefs.consentedCloudProviders,
            hasCloudApiKey = hasCloudKey,
            allowSurroundingContext = false
        )
    )
}

/**
 * Translates an already-transcribed speech utterance using local-first routing (Issue #351).
 * Uses only `GeminiNanoClient.runPrompt(...)` (foss-compatible; Play handles BUSY/quota
 * instant fallback inside `GeminiNanoClient`), `LocalLlmEngine.translateText(...)`, and
 * cloud translation strictly gated by explicit per-provider [CloudConsent].
 */

internal suspend fun VoiceSessionCoordinator.translateSpeechTranscriptImpl(
    transcript: String,
    sourceLanguage: String,
    targetLanguage: String,
    mlKitGenAiSpeechTranslationAvailable: Boolean = false,
    onMlKitGenAi: (suspend () -> Result<String>)? = null
): Result<SpeechTranslationExecutionResult> {
    val cleanInput = transcript.trim()
    val prePrefs = prefsProvider()
    if (!secureKeyStorage.isCacheWarmed() && prePrefs.consentedCloudProviders.isNotEmpty()) {
        withContext(Dispatchers.IO) {
            secureKeyStorage.warmCache()
        }
    }
    val plan = resolveSpeechTranslationPlan(
        sourceLanguage = sourceLanguage,
        targetLanguage = targetLanguage,
        mlKitGenAiSpeechTranslationAvailable = mlKitGenAiSpeechTranslationAvailable,
        forWavAudio = false
    )
    if (plan.route == SpeechTranslationRoute.REFUSED_PRIVACY) {
        return Result.failure(
            SpeechTranslationUnavailableException(
                plan = plan,
                message = "Speech translation refused by privacy policy (${plan.blockReason?.name})"
            )
        )
    }
    if (cleanInput.isEmpty()) {
        return Result.success(
            SpeechTranslationExecutionResult(
                translatedText = "",
                usedRoute = plan.route,
                isLocal = plan.isLocal
            )
        )
    }
    val prefs = prefsProvider()
    val snapshot = editorSnapshotProvider()
    val customVocab = if (plan.allowCustomVocabulary) {
        VoiceSessionCoordinator.buildCustomVoiceVocabulary(
            prefs = prefs,
            privateEditor = snapshot.privateEditor,
            dictionaryStore = dictionaryStoreProvider(),
            appPackage = if (prefs.perAppLearningEnabled) snapshot.packageName else null
        )
    } else {
        emptySet()
    }
    return SpeechTranslationRouter.execute(
        plan = plan,
        onPassthrough = { Result.success(cleanInput) },
        onMlKitGenAi = onMlKitGenAi,
        onGeminiNano = {
            val prompt = LocalLlmEngine.buildTranslationSystemPrompt(
                sourceLanguage = sourceLanguage,
                targetLanguage = targetLanguage,
                customVocabulary = customVocab
            ) + "\n\n" + com.tapwing.keyboard.voice.PromptInjectionGuard.wrapUserSpeech(
                CleanupPromptBuilder.sanitizeUserInput(cleanInput)
            )
            GeminiNanoClient.runPrompt(prompt).map(CleanupPromptBuilder::sanitizeModelOutput)
        },
        onLocalLlm = {
            val installed = modelManager.bestInstalledLlmModel(prefs.selectedLlmModelId)
                ?: return@execute Result.failure(IllegalStateException("No local LLM installed"))
            LocalLlmEngine.translateText(
                text = cleanInput,
                sourceLanguage = sourceLanguage,
                targetLanguage = targetLanguage,
                spec = installed.first,
                modelFile = installed.second,
                customVocabulary = customVocab
            )
        },
        onCloud = { provider, _ ->
            onCloudBadgeChange(CloudProviderPolicy.badgeLabelFor(provider))
            try {
                val cloudPrefs = prefs.copy(
                    activeLocale = targetLanguage,
                    aiProvider = provider,
                    aiFallbackProvider = AiProviderType.LOCAL_RULES
                )
                val out = writingToolsEngine.runAction(
                    sourceText = cleanInput,
                    action = WritingAction.TRANSLATE,
                    prefs = cloudPrefs,
                    appPackage = null
                )
                if (out.rewrittenText.isNotBlank()) {
                    Result.success(out.rewrittenText)
                } else {
                    Result.failure(IllegalStateException(out.fallbackNote ?: "Cloud translation returned empty text"))
                }
            } finally {
                onCloudBadgeChange(null)
            }
        }
    )
}


internal suspend fun VoiceSessionCoordinator.previewSpeechTranslationImpl(
    transcript: String,
    sourceLanguage: String,
    targetLanguage: String,
    mlKitGenAiSpeechTranslationAvailable: Boolean = false,
    onMlKitGenAi: (suspend () -> Result<String>)? = null
): Result<SpeechTranslationSessionState> {
    val prefs = prefsProvider()
    val snapshot = editorSnapshotProvider()
    val de = KeyboardLocales.baseLang(prefs.activeLocale) == "de"
    val cleanSource = transcript.trim()
    speechTranslationState = SpeechTranslationCommitStateMachine.beginTranslating(
        current = speechTranslationState,
        sourceText = cleanSource
    )
    if (cleanSource.isEmpty()) {
        return Result.success(speechTranslationState)
    }
    val priorEditorText = if (!snapshot.privateEditor && !prefs.incognitoMode && snapshot.languageToolsAllowed) {
        connectionProvider()?.safeGetSurroundingSnapshot(beforeChars = 500, afterChars = 500)?.let {
            it.before + it.selected + it.after
        }.orEmpty()
    } else {
        ""
    }
    val result = translateSpeechTranscript(
        transcript = cleanSource,
        sourceLanguage = sourceLanguage,
        targetLanguage = targetLanguage,
        mlKitGenAiSpeechTranslationAvailable = mlKitGenAiSpeechTranslationAvailable,
        onMlKitGenAi = onMlKitGenAi
    )
    return result.fold(
        onSuccess = { execution ->
            speechTranslationState = SpeechTranslationCommitStateMachine.onTranslationResult(
                current = speechTranslationState,
                sourceText = cleanSource,
                result = execution,
                priorEditorText = priorEditorText,
                de = de
            )
            Result.success(speechTranslationState)
        },
        onFailure = { error ->
            speechTranslationState = SpeechTranslationCommitStateMachine.onTranslationError(
                current = speechTranslationState,
                message = error.message ?: "Speech translation failed"
            )
            Result.failure(error)
        }
    )
}

/**
 * Commits the pending translated preview into the editor with an undo snapshot
 * and preserves the source utterance as the raw transcript (Issue #352).
 */

internal fun VoiceSessionCoordinator.commitPendingSpeechTranslationImpl(): Boolean {
    val snapshot = editorSnapshotProvider()
    if (snapshot.privateEditor || !snapshot.interactiveTypingAllowed) {
        return false
    }
    val (next, commitSnapshot) = SpeechTranslationCommitStateMachine.commit(speechTranslationState)
    if (commitSnapshot == null) return false
    val committed = onCommitTextWithUndo(
        commitSnapshot.translatedText,
        UndoReason.VOICE_INSERT,
        commitSnapshot.undoLabel
    )
    if (!committed) return false
    speechTranslationState = next
    lastDictatedBlockText = commitSnapshot.translatedText
    captureVoiceCommitSnapshot(commitSnapshot.translatedText, prefsProvider(), snapshot)
    val rawToAttach = VoiceCoordinatorCore.resolveRawTranscriptToAttach(
        rawTranscript = commitSnapshot.sourceText,
        committedText = commitSnapshot.translatedText
    )
    if (rawToAttach != null) {
        lastRawTranscriptForUndo = rawToAttach
        lastCleanedTranscriptForSwap = commitSnapshot.translatedText
        lastSwapIsShowingRaw = false
        onAttachRawTranscript(rawToAttach, false)
    }
    onRefreshContext()
    return true
}

/**
 * Discards any pending speech-translation preview cleanly without inserting text (Issue #352).
 */

internal fun VoiceSessionCoordinator.undoLastSpeechTranslationImpl(): Boolean {
    val (next, restoredSnapshot) = SpeechTranslationCommitStateMachine.undo(speechTranslationState)
    if (restoredSnapshot == null) return false
    val undone = onPerformUndo()
    if (undone) {
        speechTranslationState = next
        lastDictatedBlockText = ""
        lastRawTranscriptForUndo = ""
        lastCleanedTranscriptForSwap = ""
        lastSwapIsShowingRaw = false
        voiceCommitDiffTracker.clear()
        onRefreshContext()
    }
    return undone
}

