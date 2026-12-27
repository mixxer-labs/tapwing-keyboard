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

internal object VoiceCoordinatorCore {
    enum class MicAction { FINISH_AND_COMMIT, OPEN_ONBOARDING, START_LISTENING, BLOCKED }
    enum class MultilingualRestartKind { NONE, FINISH_THEN_RESTART, CANCEL_THEN_RESTART }

    fun shouldUpdateLiveComposingText(
        hasConnection: Boolean,
        inputViewActive: Boolean,
        privateEditor: Boolean,
        incognitoMode: Boolean,
        interactiveTypingAllowed: Boolean,
        isSensitiveContextField: Boolean
    ): Boolean = hasConnection &&
        inputViewActive &&
        !privateEditor &&
        !incognitoMode &&
        interactiveTypingAllowed &&
        !isSensitiveContextField

    fun resolveMicClickAction(
        isListening: Boolean,
        isProcessing: Boolean,
        voiceOnboardingSeen: Boolean,
        voiceMode: VoiceDictationMode
    ): MicAction = when {
        isListening || isProcessing -> MicAction.FINISH_AND_COMMIT
        !voiceOnboardingSeen && voiceMode == VoiceDictationMode.NATURAL_CLEANUP -> MicAction.OPEN_ONBOARDING
        else -> MicAction.START_LISTENING
    }

    fun resolveMicHoldStartAction(
        isListening: Boolean,
        isProcessing: Boolean,
        voiceOnboardingSeen: Boolean,
        voiceMode: VoiceDictationMode
    ): MicAction = when {
        isListening || isProcessing -> MicAction.BLOCKED
        !voiceOnboardingSeen && voiceMode == VoiceDictationMode.NATURAL_CLEANUP -> MicAction.OPEN_ONBOARDING
        else -> MicAction.START_LISTENING
    }

    fun resolveMultilingualLanguages(prefs: TapwingPrefs): Pair<List<String>, String?> {
        if (!prefs.voiceMultilingualCodeSwitching) return emptyList<String>() to null
        val primarySpec = KeyboardLocales.specFor(prefs.activeLocale)
        val primaryBase = primarySpec.baseLanguage
        val tags = mutableListOf(primarySpec.bcp47Tag)
        val shortCodes = mutableListOf(primaryBase.uppercase())
        prefs.enabledLocales
            .map { KeyboardLocales.specFor(it) }
            .firstOrNull { it.baseLanguage != primaryBase }
            ?.let { sec ->
                tags += sec.bcp47Tag
                shortCodes += sec.baseLanguage.uppercase()
            }
        if (tags.size < 2) {
            val sec = KeyboardLocales.specFor(if (primaryBase == "en") "de" else "en")
            tags += sec.bcp47Tag
            shortCodes += sec.baseLanguage.uppercase()
        }
        return tags to shortCodes.distinct().take(2).joinToString("+")
    }

    fun resolveMultilingualToggleRestart(
        isListening: Boolean,
        partialText: String
    ): Pair<MultilingualRestartKind, Long> = when {
        !isListening -> MultilingualRestartKind.NONE to 0L
        partialText.trim().isNotEmpty() -> MultilingualRestartKind.FINISH_THEN_RESTART to 260L
        else -> MultilingualRestartKind.CANCEL_THEN_RESTART to 90L
    }

    fun canRunQuickPolish(
        privateEditor: Boolean,
        languageToolsAllowed: Boolean,
        aiWritingToolsEnabled: Boolean
    ): Boolean = !privateEditor && languageToolsAllowed && aiWritingToolsEnabled

    fun canStartVoice(privateEditor: Boolean, interactiveTypingAllowed: Boolean): Boolean =
        !privateEditor && interactiveTypingAllowed

    fun sanitizePrefsForPrivacy(
        prefs: TapwingPrefs,
        privateEditor: Boolean,
        includeCleanup: Boolean
    ): TapwingPrefs {
        val ai = WritingToolsCoordinator.sanitizeProviderForPrivacy(prefs.aiProvider, prefs, privateEditor)
        val aiFb = WritingToolsCoordinator.sanitizeProviderForPrivacy(prefs.aiFallbackProvider, prefs, privateEditor)
        if (!includeCleanup) return prefs.copy(aiProvider = ai, aiFallbackProvider = aiFb)
        return prefs.copy(
            aiProvider = ai,
            aiFallbackProvider = aiFb,
            cleanupProvider = WritingToolsCoordinator.sanitizeProviderForPrivacy(prefs.cleanupProvider, prefs, privateEditor),
            cleanupFallbackProvider = WritingToolsCoordinator.sanitizeProviderForPrivacy(prefs.cleanupFallbackProvider, prefs, privateEditor)
        )
    }

    fun resolveProviderBadge(provider: AiProviderType): String? =
        CloudProviderPolicy.badgeLabelFor(provider).takeIf { CloudProviderPolicy.isCloudProvider(provider) }

    fun resolveQuickPolishLabel(action: WritingAction, de: Boolean): String = when (action) {
        WritingAction.BULLET_LIST -> if (de) "Erstelle Stichpunkte …" else "Formatting bullets…"
        WritingAction.CONCISE -> if (de) "Kürze Text …" else "Shortening…"
        WritingAction.PROFESSIONAL -> if (de) "Formuliere formell …" else "Polishing tone…"
        else -> if (de) "Überarbeite Text …" else "Rewriting…"
    }

    fun resolveEffectiveProcessingMode(
        sttMode: SttPipelineMode,
        processingMode: VoiceProcessingMode
    ): VoiceProcessingMode =
        if (sttMode == SttPipelineMode.LOCAL_ONLY) VoiceProcessingMode.OFFLINE_ONLY else processingMode

    fun resolveCustomAudioUrl(providerType: AiProviderType, aiCustomEndpoint: String): String {
        if (providerType != AiProviderType.OPENAI_COMPATIBLE) return ""
        val endpoint = aiCustomEndpoint.trim().trimEnd('/')
        return when {
            endpoint.isEmpty() -> ""
            endpoint.endsWith("/chat/completions") ->
                endpoint.removeSuffix("/chat/completions") + "/audio/transcriptions"
            endpoint.endsWith("/audio/transcriptions") -> endpoint
            else -> "$endpoint/audio/transcriptions"
        }
    }

    fun resolveCloudUploadTarget(
        sessionPlan: VoiceSessionPlan
    ): Triple<AiProviderType, String, Boolean>? {
        if (!sessionPlan.privacyPolicy.cloudAudioAllowed) return null
        val prov = sessionPlan.preferredCloudAudioProvider ?: return null
        return Triple(prov, sessionPlan.preferredCloudAudioModel.orEmpty(), sessionPlan.directAudioEnabled)
    }

    fun resolveAllowLiveInit(
        sessionPlan: VoiceSessionPlan,
        sttMode: SttPipelineMode
    ): Boolean = sessionPlan.previewEngine == com.tapwing.keyboard.voice.VoicePreviewEngine.GEMINI_LIVE_STREAM &&
        sessionPlan.privacyPolicy.cloudAudioAllowed &&
        sttMode == SttPipelineMode.TURBO_FREE_CASCADE

    fun resolveCloudPreWarmProvider(
        sessionPlan: VoiceSessionPlan,
        effectivePrimaryCloudProvider: AiProviderType,
        hasCloud: Boolean,
        hasFallbackCloud: Boolean,
        dictationFallbackProvider: AiProviderType
    ): AiProviderType? = when {
        hasCloud -> sessionPlan.preferredCloudAudioProvider ?: effectivePrimaryCloudProvider
        hasFallbackCloud -> dictationFallbackProvider
        else -> null
    }

    fun resolveSelectedAudioLlmId(
        sessionPlan: VoiceSessionPlan
    ): String? = sessionPlan.preferredAudioLlmModelId

    fun shouldWarmGeminiNano(
        tier: VoiceEngineTierPreference,
        privateEditor: Boolean,
        incognitoMode: Boolean,
        isPowerSaveMode: Boolean
    ): Boolean = (tier == VoiceEngineTierPreference.GEMINI_NANO || tier == VoiceEngineTierPreference.AUTO) &&
        !privateEditor && !incognitoMode && !isPowerSaveMode

    fun resolveStartCloudBadge(
        sessionPlan: VoiceSessionPlan,
        hasLive: Boolean
    ): String? = when {
        sessionPlan.privacyPolicy.cloudAudioAllowed &&
            sessionPlan.previewEngine == com.tapwing.keyboard.voice.VoicePreviewEngine.GEMINI_LIVE_STREAM &&
            hasLive ->
            CloudProviderPolicy.badgeLabelFor(AiProviderType.GEMINI_API, isLive = true)
        sessionPlan.privacyPolicy.cloudAudioAllowed &&
            (sessionPlan.finalEngine == com.tapwing.keyboard.voice.VoiceFinalEngine.CLOUD_GEMINI_TRANSCRIBE ||
                sessionPlan.finalEngine == com.tapwing.keyboard.voice.VoiceFinalEngine.CLOUD_STT_HTTP) ->
            sessionPlan.preferredCloudAudioProvider?.let { CloudProviderPolicy.badgeLabelFor(it) }
        else -> null
    }

    fun resolveOfflineOnlyFlag(
        incognitoMode: Boolean,
        processingMode: VoiceProcessingMode,
        sttMode: SttPipelineMode
    ): Boolean = incognitoMode ||
        processingMode == VoiceProcessingMode.OFFLINE_ONLY ||
        sttMode == SttPipelineMode.LOCAL_ONLY

    fun resolveAllowRetryArtifact(
        privateEditor: Boolean,
        incognitoMode: Boolean,
        isSensitiveContextField: Boolean
    ): Boolean = !privateEditor && !incognitoMode && !isSensitiveContextField

    fun resolveCloudCursorSelection(cloudCursorContextAllowed: Boolean, capturedSelection: String): String =
        if (cloudCursorContextAllowed) {
            capturedSelection.take(com.tapwing.keyboard.stt.DirectAudioProtocol.MAX_SELECTION_CHARS)
        } else ""

    fun resolveRecoverableDraftAllowed(
        plan: VoiceSessionPlan?,
        privateEditor: Boolean,
        incognitoMode: Boolean
    ): Boolean = plan?.privacyPolicy?.recoverableDraftAllowed ?: (!privateEditor && !incognitoMode)

    fun resolveTwoPassCleanupPrefs(
        baseProcessingPrefs: TapwingPrefs,
        plan: VoiceSessionPlan?,
        hasInstalledLocalLlm: Boolean
    ): TapwingPrefs {
        if (plan == null) return baseProcessingPrefs
        val llmOrRules = if (hasInstalledLocalLlm) AiProviderType.LOCAL_LLM else AiProviderType.LOCAL_RULES
        return when (plan.cleanupEngine) {
            VoiceCleanupEngine.NONE_VERBATIM,
            VoiceCleanupEngine.LOCAL_RULES_ONLY -> baseProcessingPrefs.copy(
                voiceAiPolish = false,
                cleanupProvider = AiProviderType.LOCAL_RULES,
                cleanupFallbackProvider = AiProviderType.LOCAL_RULES
            )
            VoiceCleanupEngine.GEMINI_NANO -> baseProcessingPrefs.copy(
                voiceAiPolish = true,
                cleanupProvider = AiProviderType.GEMINI_NANO,
                cleanupFallbackProvider = llmOrRules
            )
            VoiceCleanupEngine.LOCAL_LLM -> baseProcessingPrefs.copy(
                voiceAiPolish = true,
                cleanupProvider = AiProviderType.LOCAL_LLM,
                cleanupFallbackProvider = AiProviderType.LOCAL_RULES
            )
            VoiceCleanupEngine.CLOUD_LLM -> baseProcessingPrefs.copy(
                voiceAiPolish = true,
                cleanupProvider = plan.preferredCloudCleanupProvider ?: baseProcessingPrefs.cleanupProvider,
                cleanupModel = plan.preferredCloudCleanupModel ?: baseProcessingPrefs.cleanupModel,
                cleanupFallbackProvider = llmOrRules
            )
        }
    }

    fun resolveSendActionAllowed(
        before: String,
        after: String,
        selected: String,
        suppressAutoFormatting: Boolean
    ): Boolean = (before.isNotBlank() || after.isNotBlank() || selected.isNotBlank()) && !suppressAutoFormatting

    fun resolveAppendEmojiPrefix(beforeFull: String): String =
        if (beforeFull.isNotEmpty() && !beforeFull.last().isWhitespace()) " " else ""

    fun shouldRunAiCleanup(
        processingPrefs: TapwingPrefs,
        alreadyFormatted: Boolean,
        voiceMode: VoiceDictationMode,
        raw: String,
        ruleCleaned: String
    ): Boolean {
        val noAiCleanup = processingPrefs.cleanupProvider == AiProviderType.LOCAL_RULES &&
            processingPrefs.cleanupFallbackProvider == AiProviderType.LOCAL_RULES
        val needsConciseAi = voiceMode == VoiceDictationMode.CONCISE && !noAiCleanup
        return processingPrefs.voiceAiPolish &&
            !noAiCleanup &&
            (!alreadyFormatted || voiceMode == VoiceDictationMode.CONCISE) &&
            (needsConciseAi || !WritingToolsEngine.shouldSkipCloudPolish(raw, ruleCleaned, processingPrefs.dialectProfile, voiceMode))
    }

    fun resolveCleanupProcessingLabel(isLocalLlm: Boolean, de: Boolean): String = when {
        isLocalLlm && de -> "Lokale KI bereinigt …"
        isLocalLlm -> "Local AI polishing…"
        de -> "Glätte Text …"
        else -> "Polishing text…"
    }

    fun isExactSelectionTarget(
        selected: String,
        beforeLength: Int,
        afterLength: Int,
        targetText: String,
        expectedSelection: String
    ): Boolean = selected.isNotEmpty() && beforeLength == 0 && afterLength == 0 && targetText == expectedSelection

    fun resolveDirectAudioSelectionErrorMessage(de: Boolean): String =
        if (de) "Auswahl wurde geändert – Änderung abgebrochen."
        else "Selection changed — edit cancelled."

    fun resolveDirectAudioRejectMessage(reason: DirectAudioEditPlan.RejectReason, de: Boolean): String = when (reason) {
        DirectAudioEditPlan.RejectReason.STALE_TARGET ->
            if (de) "Textfeld gewechselt – Änderung abgebrochen." else "Text field changed — edit cancelled."
        DirectAudioEditPlan.RejectReason.SELECTION_MISMATCH -> resolveDirectAudioSelectionErrorMessage(de)
        DirectAudioEditPlan.RejectReason.BEFORE_CURSOR_NOT_FOUND ->
            if (de) "Textstelle vor dem Cursor nicht gefunden." else "Target passage before the cursor not found."
    }

    fun formatVoiceUndoLabel(
        summary: String,
        de: Boolean,
        fallbackDe: String,
        fallbackEn: String
    ): String = summary.takeIf { it.isNotBlank() }
        ?.let { if (de) "$it · Rückgängig" else "$it · Undo" }
        ?: if (de) fallbackDe else fallbackEn

    fun resolveVoiceNotFoundMessage(target: String, de: Boolean): String =
        if (de) "„$target“ nicht im Text gefunden." else "\"$target\" not found in text."

    fun shouldUseVoiceAiRewrite(hasRestyle: Boolean, processingPrefs: TapwingPrefs): Boolean =
        hasRestyle && !(processingPrefs.aiProvider == AiProviderType.LOCAL_RULES &&
            processingPrefs.aiFallbackProvider == AiProviderType.LOCAL_RULES)

    fun shouldLearnFromEditedBlock(
        committed: String,
        learningEnabled: Boolean,
        incognitoMode: Boolean,
        privateEditor: Boolean,
        languageToolsAllowed: Boolean
    ): Boolean = committed.isNotBlank() && learningEnabled && !incognitoMode && !privateEditor && languageToolsAllowed

    /**
     * Pure-JVM handler linking [VoiceCommitDiffEvent] (Issue #318) through
     * [com.tapwing.keyboard.stt.AutoDiffLearner] into [AdaptiveDictionaryStore.recordVoiceCorrection]
     * (Issue #319). Strictly fail-closed when privacy gates forbid learning or when the event
     * comes from a stale editor generation.
     */
    fun learnFromVoiceCommitDiff(
        event: VoiceCommitDiffEvent,
        dictionaryStore: AdaptiveDictionaryStore,
        learningEnabled: Boolean,
        incognitoMode: Boolean,
        privateEditor: Boolean,
        languageToolsAllowed: Boolean,
        currentEditorGeneration: Long
    ): Int {
        if (!shouldLearnFromEditedBlock(
                committed = event.committedText,
                learningEnabled = learningEnabled,
                incognitoMode = incognitoMode,
                privateEditor = privateEditor,
                languageToolsAllowed = languageToolsAllowed
            )
        ) {
            return 0
        }
        if (event.reason != VoiceCommitDiffReason.EDITOR_CHANGE &&
            event.editorGeneration != currentEditorGeneration
        ) {
            return 0
        }
        val corrections = com.tapwing.keyboard.stt.AutoDiffLearner.correctionsFromEditedBlock(
            committedBlock = event.committedText,
            currentBeforeCursor = event.editedText
        )
        if (corrections.isEmpty()) return 0
        corrections.forEach { correction ->
            val previousWord = com.tapwing.keyboard.stt.AutoDiffLearner.precedingTokenForCorrection(
                committedText = event.committedText,
                editedText = event.editedText,
                correction = correction
            )
            dictionaryStore.recordVoiceCorrection(
                heardWord = correction.heardWord,
                correctedWord = correction.correctedWord,
                learningEnabled = learningEnabled,
                incognito = incognitoMode,
                previousWord = previousWord
            )
        }
        return corrections.size
    }

    fun resolveRawTranscriptToAttach(rawTranscript: String?, committedText: String): String? =
        rawTranscript?.trim()?.takeIf { it.isNotEmpty() && it != committedText }

    fun extractVoiceInsertedWords(committedText: String): Set<String> =
        VOICE_WORD_REGEX.findAll(committedText).map { it.value.lowercase() }.toSet()

    fun findPreviousSentenceDeleteText(before: String, selected: String): String? {
        if (selected.isNotEmpty() || before.isBlank()) return null
        val trimmedEnd = before.trimEnd()
        if (trimmedEnd.isEmpty()) return null
        var cutIdx = -1
        for (i in (trimmedEnd.length - 1).coerceAtLeast(0) downTo 0) {
            val ch = trimmedEnd[i]
            if (ch == '\n' || (ch in ".!?" && i < trimmedEnd.lastIndex && trimmedEnd[i + 1].isWhitespace())) {
                cutIdx = i + 1
                break
            }
        }
        return before.substring(if (cutIdx >= 0) cutIdx else 0).takeIf { it.isNotEmpty() }
    }
}

/**
 * Pure-JVM session tracker for detached (non-composing) dictation capture used by inline panels
 * such as `TranslatePanel`. Ensures partial and final transcripts never leak into the host editor,
 * are delivered at most once, and are dropped immediately on editor switch, privacy lock, or cancel.
 */
internal class DetachedDictationSession {
    data class Target(
        val editorGeneration: Long,
        val onTranscript: (String) -> Unit,
        val onError: (String?) -> Unit
    )

    @Volatile
    private var activeTarget: Target? = null

    val isActive: Boolean
        get() = activeTarget != null

    fun start(
        editorGeneration: Long,
        onTranscript: (String) -> Unit,
        onError: (String?) -> Unit
    ) {
        activeTarget = Target(
            editorGeneration = editorGeneration,
            onTranscript = onTranscript,
            onError = onError
        )
    }

    fun deliverPartial(
        partial: String,
        currentEditorGeneration: Long,
        privateEditor: Boolean,
        interactiveTypingAllowed: Boolean
    ): Boolean {
        val target = activeTarget ?: return false
        if (privateEditor || !interactiveTypingAllowed || target.editorGeneration != currentEditorGeneration) {
            activeTarget = null
            return false
        }
        val clean = partial.trim()
        if (clean.isNotEmpty()) {
            target.onTranscript(clean)
        }
        return true
    }

    fun consumeFinal(
        raw: String,
        currentEditorGeneration: Long,
        privateEditor: Boolean,
        interactiveTypingAllowed: Boolean
    ): Boolean {
        val target = activeTarget ?: return false
        activeTarget = null
        if (privateEditor || !interactiveTypingAllowed || target.editorGeneration != currentEditorGeneration) {
            return true // Consumed and dropped so it never leaks to the host editor.
        }
        val clean = raw.trim()
        if (clean.isNotEmpty()) {
            target.onTranscript(clean)
        }
        return true
    }

    fun consumeError(message: String?): Boolean {
        val target = activeTarget ?: return false
        activeTarget = null
        target.onError(message?.takeIf { it.isNotBlank() })
        return true
    }

    fun clear() {
        activeTarget = null
    }
}

/**
 * Coordinates voice dictation lifecycle, cloud/local provider setup, multilingual switching,
 * voice commands, and quick AI voice polish actions.
 */
