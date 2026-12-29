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

internal enum class SpeechTranslationRoute {
    REFUSED_PRIVACY,
    PASSTHROUGH_SAME_LANGUAGE,
    LOCAL_MLKIT_GENAI_SPEECH_TRANSLATION,
    LOCAL_WHISPER_DIRECT_ENGLISH,
    LOCAL_ASR_PLUS_GEMINI_NANO,
    LOCAL_ASR_PLUS_LOCAL_LLM,
    CLOUD_CONSENTED_TRANSLATION,
    UNAVAILABLE
}

internal enum class SpeechTranslationBlockReason {
    PRIVATE_EDITOR,
    INCOGNITO_MODE,
    NON_INTERACTIVE_EDITOR,
    NO_PERSONALIZED_LEARNING,
    SENSITIVE_FIELD,
    OFFLINE_ONLY,
    MISSING_CLOUD_CONSENT,
    MISSING_API_KEY,
    NO_NETWORK,
    NO_LOCAL_ENGINE
}

internal data class SpeechTranslationRoutingInput(
    val sourceLanguage: String,
    val targetLanguage: String,
    val isPrivateEditor: Boolean = false,
    val isIncognitoMode: Boolean = false,
    val interactiveTypingAllowed: Boolean = true,
    val languageToolsAllowed: Boolean = true,
    val isSensitiveContextField: Boolean = false,
    val processingMode: VoiceProcessingMode = VoiceProcessingMode.AUTOMATIC,
    val sttPipelineMode: SttPipelineMode = SttPipelineMode.TURBO_FREE_CASCADE,
    val hasValidatedNetwork: Boolean = false,
    val hasInstalledWhisperModel: Boolean = false,
    val hasInstalledAnyLocalAsr: Boolean = false,
    val hasInstalledLocalLlm: Boolean = false,
    val mlKitGenAiSpeechTranslationAvailable: Boolean = false,
    val geminiNanoAvailable: Boolean = false,
    val geminiNanoCoolingDown: Boolean = false,
    val cloudProvider: AiProviderType = AiProviderType.LOCAL_RULES,
    val consentedCloudProviders: Set<String> = emptySet(),
    val hasCloudApiKey: Boolean = false,
    val allowSurroundingContext: Boolean = false
)

internal data class SpeechTranslationRoutePlan(
    val route: SpeechTranslationRoute,
    val isLocal: Boolean,
    val allowCloudNetwork: Boolean,
    val allowSurroundingContext: Boolean,
    val allowCustomVocabulary: Boolean,
    val cloudProvider: AiProviderType? = null,
    val cloudConsent: CloudConsent? = null,
    val blockReason: SpeechTranslationBlockReason? = null,
    val fallbackRoutes: List<SpeechTranslationRoute> = emptyList()
)

internal data class SpeechTranslationExecutionResult(
    val translatedText: String,
    val usedRoute: SpeechTranslationRoute,
    val isLocal: Boolean,
    val usedCloudProvider: AiProviderType? = null,
    val fallbackUsed: Boolean = false
)

internal class SpeechTranslationUnavailableException(
    val plan: SpeechTranslationRoutePlan,
    message: String
) : IllegalStateException(message)

internal enum class SpeechTranslationSessionPhase {
    IDLE,
    RECORDING,
    TRANSLATING,
    PREVIEW_READY,
    COMMITTED,
    CANCELLED
}

internal data class SpeechTranslationCommitSnapshot(
    val sourceText: String,
    val translatedText: String,
    val priorEditorText: String,
    val usedRoute: SpeechTranslationRoute,
    val isLocal: Boolean,
    val usedCloudProvider: AiProviderType? = null,
    val undoLabel: String = ""
)

internal data class SpeechTranslationSessionState(
    val phase: SpeechTranslationSessionPhase = SpeechTranslationSessionPhase.IDLE,
    val sourceText: String = "",
    val translatedText: String = "",
    val usedRoute: SpeechTranslationRoute? = null,
    val isLocal: Boolean = true,
    val usedCloudProvider: AiProviderType? = null,
    val fallbackUsed: Boolean = false,
    val pendingCommit: SpeechTranslationCommitSnapshot? = null,
    val lastCommitSnapshot: SpeechTranslationCommitSnapshot? = null,
    val errorMessage: String? = null
) {
    val hasPendingPreview: Boolean
        get() = phase == SpeechTranslationSessionPhase.PREVIEW_READY &&
            translatedText.isNotBlank()
    val canUndo: Boolean
        get() = lastCommitSnapshot != null
}

/**
 * Pure-JVM state machine for previewing, committing, cancelling, and undoing
 * speech-translated text (Issue #352).
 *
 * Guarantees:
 * - A preview always carries the source text alongside the translated output before commit.
 * - Committing records the exact prior text snapshot so 1-tap Undo restores it verbatim.
 * - Cancelling inserts nothing and clears every pending preview field cleanly.
 */
internal object SpeechTranslationCommitStateMachine {

    fun beginRecording(
        current: SpeechTranslationSessionState = SpeechTranslationSessionState()
    ): SpeechTranslationSessionState = SpeechTranslationSessionState(
        phase = SpeechTranslationSessionPhase.RECORDING,
        lastCommitSnapshot = current.lastCommitSnapshot
    )

    fun updateSourceTranscript(
        current: SpeechTranslationSessionState,
        transcript: String
    ): SpeechTranslationSessionState {
        val clean = transcript.trim()
        return current.copy(
            sourceText = clean,
            translatedText = "",
            pendingCommit = null,
            errorMessage = null
        )
    }

    fun beginTranslating(
        current: SpeechTranslationSessionState,
        sourceText: String = current.sourceText
    ): SpeechTranslationSessionState {
        val clean = sourceText.trim()
        if (clean.isEmpty()) {
            return cancel(current)
        }
        return current.copy(
            phase = SpeechTranslationSessionPhase.TRANSLATING,
            sourceText = clean,
            translatedText = "",
            pendingCommit = null,
            errorMessage = null
        )
    }

    fun onTranslationResult(
        current: SpeechTranslationSessionState,
        sourceText: String,
        result: SpeechTranslationExecutionResult,
        priorEditorText: String,
        de: Boolean = true
    ): SpeechTranslationSessionState {
        val cleanSource = sourceText.trim()
        val cleanTranslated = result.translatedText.trim()
        if (cleanTranslated.isEmpty()) {
            return current.copy(
                phase = SpeechTranslationSessionPhase.IDLE,
                sourceText = cleanSource,
                translatedText = "",
                pendingCommit = null,
                usedRoute = result.usedRoute,
                isLocal = result.isLocal,
                usedCloudProvider = result.usedCloudProvider,
                fallbackUsed = result.fallbackUsed
            )
        }
        val undoLabel = if (de) "Übersetzung rückgängig" else "Undo translation"
        val snapshot = SpeechTranslationCommitSnapshot(
            sourceText = cleanSource,
            translatedText = cleanTranslated,
            priorEditorText = priorEditorText,
            usedRoute = result.usedRoute,
            isLocal = result.isLocal,
            usedCloudProvider = result.usedCloudProvider,
            undoLabel = undoLabel
        )
        return current.copy(
            phase = SpeechTranslationSessionPhase.PREVIEW_READY,
            sourceText = cleanSource,
            translatedText = cleanTranslated,
            usedRoute = result.usedRoute,
            isLocal = result.isLocal,
            usedCloudProvider = result.usedCloudProvider,
            fallbackUsed = result.fallbackUsed,
            pendingCommit = snapshot,
            errorMessage = null
        )
    }

    fun onTranslationError(
        current: SpeechTranslationSessionState,
        message: String
    ): SpeechTranslationSessionState = current.copy(
        phase = SpeechTranslationSessionPhase.IDLE,
        translatedText = "",
        pendingCommit = null,
        errorMessage = message
    )

    fun commit(
        current: SpeechTranslationSessionState,
        priorEditorTextOverride: String? = null
    ): Pair<SpeechTranslationSessionState, SpeechTranslationCommitSnapshot?> {
        val pending = current.pendingCommit
        val translated = pending?.translatedText?.trim().orEmpty()
        if (pending == null || current.phase != SpeechTranslationSessionPhase.PREVIEW_READY || translated.isEmpty()) {
            return current to null
        }
        val finalSnapshot = if (priorEditorTextOverride != null) {
            pending.copy(priorEditorText = priorEditorTextOverride)
        } else {
            pending
        }
        val next = SpeechTranslationSessionState(
            phase = SpeechTranslationSessionPhase.COMMITTED,
            sourceText = finalSnapshot.sourceText,
            translatedText = finalSnapshot.translatedText,
            usedRoute = finalSnapshot.usedRoute,
            isLocal = finalSnapshot.isLocal,
            usedCloudProvider = finalSnapshot.usedCloudProvider,
            fallbackUsed = current.fallbackUsed,
            pendingCommit = null,
            lastCommitSnapshot = finalSnapshot
        )
        return next to finalSnapshot
    }

    fun undo(
        current: SpeechTranslationSessionState
    ): Pair<SpeechTranslationSessionState, String?> {
        val committed = current.lastCommitSnapshot ?: return current to null
        val next = SpeechTranslationSessionState(
            phase = SpeechTranslationSessionPhase.IDLE,
            sourceText = "",
            translatedText = "",
            pendingCommit = null,
            lastCommitSnapshot = null
        )
        return next to committed.priorEditorText
    }

    fun cancel(
        current: SpeechTranslationSessionState
    ): SpeechTranslationSessionState = SpeechTranslationSessionState(
        phase = SpeechTranslationSessionPhase.CANCELLED,
        sourceText = "",
        translatedText = "",
        usedRoute = null,
        isLocal = true,
        usedCloudProvider = null,
        fallbackUsed = false,
        pendingCommit = null,
        lastCommitSnapshot = current.lastCommitSnapshot,
        errorMessage = null
    )
}

/**
 * Pure-JVM local-first routing and execution policy for Speech-to-Text translation (Issue #351).
 *
 * Enforces:
 * - Hard privacy refusal in `privateEditor`, `incognitoMode`, or non-interactive editors.
 * - Zero surrounding context / custom vocabulary / cloud egress when `IME_FLAG_NO_PERSONALIZED_LEARNING`
 *   (`languageToolsAllowed == false`) or `isSensitiveContextField` is set.
 * - Local-first execution: ML Kit GenAI Speech Translation (play when available) -> Whisper direct
 *   to English -> Local ASR + Gemini Nano -> Local ASR + Local LLM.
 * - Cloud translation ONLY when explicitly permitted by per-provider [CloudConsent], validated network,
 *   API key, and non-offline mode.
 */
internal object SpeechTranslationRouter {

    private fun normalizeLang(raw: String): String {
        val cleaned = raw.trim().lowercase()
        if (cleaned.isEmpty() || cleaned == "auto") return ""
        return KeyboardLocales.baseLang(cleaned)
    }

    fun resolvePlan(input: SpeechTranslationRoutingInput): SpeechTranslationRoutePlan {
        // Hard privacy refusal gates (zero local/cloud context, zero network)
        if (input.isPrivateEditor) {
            return SpeechTranslationRoutePlan(
                route = SpeechTranslationRoute.REFUSED_PRIVACY,
                isLocal = true,
                allowCloudNetwork = false,
                allowSurroundingContext = false,
                allowCustomVocabulary = false,
                blockReason = SpeechTranslationBlockReason.PRIVATE_EDITOR
            )
        }
        if (input.isIncognitoMode) {
            return SpeechTranslationRoutePlan(
                route = SpeechTranslationRoute.REFUSED_PRIVACY,
                isLocal = true,
                allowCloudNetwork = false,
                allowSurroundingContext = false,
                allowCustomVocabulary = false,
                blockReason = SpeechTranslationBlockReason.INCOGNITO_MODE
            )
        }
        if (!input.interactiveTypingAllowed) {
            return SpeechTranslationRoutePlan(
                route = SpeechTranslationRoute.REFUSED_PRIVACY,
                isLocal = true,
                allowCloudNetwork = false,
                allowSurroundingContext = false,
                allowCustomVocabulary = false,
                blockReason = SpeechTranslationBlockReason.NON_INTERACTIVE_EDITOR
            )
        }

        val srcBase = normalizeLang(input.sourceLanguage)
        val tgtBase = normalizeLang(input.targetLanguage)
        val contextBlocked = !input.languageToolsAllowed || input.isSensitiveContextField
        val allowContext = !contextBlocked && input.allowSurroundingContext
        val allowVocab = !contextBlocked

        if (srcBase.isNotEmpty() && srcBase == tgtBase) {
            return SpeechTranslationRoutePlan(
                route = SpeechTranslationRoute.PASSTHROUGH_SAME_LANGUAGE,
                isLocal = true,
                allowCloudNetwork = false,
                allowSurroundingContext = allowContext,
                allowCustomVocabulary = allowVocab
            )
        }

        val isOfflineOnly = input.processingMode == VoiceProcessingMode.OFFLINE_ONLY ||
            input.sttPipelineMode == SttPipelineMode.LOCAL_ONLY
        val isCloudCandidate = CloudProviderPolicy.isCloudProvider(input.cloudProvider)
        val consent = if (isCloudCandidate) {
            CloudProviderPolicy.consentOrNull(input.consentedCloudProviders, input.cloudProvider)
        } else {
            null
        }
        val cloudBlockReason: SpeechTranslationBlockReason? = when {
            isOfflineOnly -> SpeechTranslationBlockReason.OFFLINE_ONLY
            !input.languageToolsAllowed -> SpeechTranslationBlockReason.NO_PERSONALIZED_LEARNING
            input.isSensitiveContextField -> SpeechTranslationBlockReason.SENSITIVE_FIELD
            !isCloudCandidate -> SpeechTranslationBlockReason.NO_LOCAL_ENGINE
            consent == null -> SpeechTranslationBlockReason.MISSING_CLOUD_CONSENT
            !input.hasCloudApiKey -> SpeechTranslationBlockReason.MISSING_API_KEY
            !input.hasValidatedNetwork -> SpeechTranslationBlockReason.NO_NETWORK
            else -> null
        }
        val cloudAllowed = cloudBlockReason == null && consent != null

        val localRoutes = mutableListOf<SpeechTranslationRoute>()
        val hasAnyLocalAsr = input.hasInstalledAnyLocalAsr || input.hasInstalledWhisperModel

        if (input.mlKitGenAiSpeechTranslationAvailable) {
            localRoutes += SpeechTranslationRoute.LOCAL_MLKIT_GENAI_SPEECH_TRANSLATION
        }
        if (tgtBase == "en" && input.hasInstalledWhisperModel) {
            localRoutes += SpeechTranslationRoute.LOCAL_WHISPER_DIRECT_ENGLISH
        }
        if (hasAnyLocalAsr && input.geminiNanoAvailable && !input.geminiNanoCoolingDown) {
            localRoutes += SpeechTranslationRoute.LOCAL_ASR_PLUS_GEMINI_NANO
        }
        if (hasAnyLocalAsr && input.hasInstalledLocalLlm) {
            localRoutes += SpeechTranslationRoute.LOCAL_ASR_PLUS_LOCAL_LLM
        }

        if (localRoutes.isNotEmpty()) {
            val primary = localRoutes.first()
            val fallbacks = localRoutes.drop(1).toMutableList()
            if (cloudAllowed) {
                fallbacks += SpeechTranslationRoute.CLOUD_CONSENTED_TRANSLATION
            }
            return SpeechTranslationRoutePlan(
                route = primary,
                isLocal = true,
                allowCloudNetwork = cloudAllowed,
                allowSurroundingContext = allowContext,
                allowCustomVocabulary = allowVocab,
                cloudProvider = if (cloudAllowed) input.cloudProvider else null,
                cloudConsent = if (cloudAllowed) consent else null,
                fallbackRoutes = fallbacks
            )
        }

        if (cloudAllowed) {
            return SpeechTranslationRoutePlan(
                route = SpeechTranslationRoute.CLOUD_CONSENTED_TRANSLATION,
                isLocal = false,
                allowCloudNetwork = true,
                allowSurroundingContext = allowContext,
                allowCustomVocabulary = allowVocab,
                cloudProvider = input.cloudProvider,
                cloudConsent = consent
            )
        }

        return SpeechTranslationRoutePlan(
            route = SpeechTranslationRoute.UNAVAILABLE,
            isLocal = true,
            allowCloudNetwork = false,
            allowSurroundingContext = allowContext,
            allowCustomVocabulary = allowVocab,
            blockReason = cloudBlockReason ?: SpeechTranslationBlockReason.NO_LOCAL_ENGINE
        )
    }

    /**
     * Executes the resolved [plan] with strict privacy and consent gating.
     * Cloud callbacks are never invoked when [SpeechTranslationRoutePlan.allowCloudNetwork] is false
     * or [SpeechTranslationRoutePlan.cloudConsent] is missing.
     */
    suspend fun execute(
        plan: SpeechTranslationRoutePlan,
        onPassthrough: suspend () -> Result<String> = { Result.success("") },
        onMlKitGenAi: (suspend () -> Result<String>)? = null,
        onWhisperDirectEnglish: (suspend () -> Result<String>)? = null,
        onGeminiNano: (suspend () -> Result<String>)? = null,
        onLocalLlm: (suspend () -> Result<String>)? = null,
        onCloud: (suspend (AiProviderType, CloudConsent) -> Result<String>)? = null
    ): Result<SpeechTranslationExecutionResult> {
        if (plan.route == SpeechTranslationRoute.REFUSED_PRIVACY ||
            plan.route == SpeechTranslationRoute.UNAVAILABLE
        ) {
            return Result.failure(
                SpeechTranslationUnavailableException(
                    plan = plan,
                    message = "Speech translation blocked (${plan.route.name}: ${plan.blockReason?.name ?: "UNKNOWN"})"
                )
            )
        }

        if (plan.route == SpeechTranslationRoute.PASSTHROUGH_SAME_LANGUAGE) {
            return runCatchingCancellable {
                val text = onPassthrough().getOrThrow()
                SpeechTranslationExecutionResult(
                    translatedText = text,
                    usedRoute = SpeechTranslationRoute.PASSTHROUGH_SAME_LANGUAGE,
                    isLocal = true
                )
            }
        }

        val candidates = listOf(plan.route) + plan.fallbackRoutes
        var lastError: Throwable? = null
        suspend fun invokeRoute(block: suspend () -> Result<String>): Result<String> =
            try {
                block()
            } catch (e: kotlinx.coroutines.CancellationException) {
                throw e
            } catch (e: Exception) {
                Result.failure(e)
            } catch (e: LinkageError) {
                Result.failure(e)
            }
        for ((index, candidate) in candidates.withIndex()) {
            val result: Result<String>? = when (candidate) {
                SpeechTranslationRoute.LOCAL_MLKIT_GENAI_SPEECH_TRANSLATION -> onMlKitGenAi?.let { invokeRoute(it) }
                SpeechTranslationRoute.LOCAL_WHISPER_DIRECT_ENGLISH -> onWhisperDirectEnglish?.let { invokeRoute(it) }
                SpeechTranslationRoute.LOCAL_ASR_PLUS_GEMINI_NANO -> onGeminiNano?.let { invokeRoute(it) }
                SpeechTranslationRoute.LOCAL_ASR_PLUS_LOCAL_LLM -> onLocalLlm?.let { invokeRoute(it) }
                SpeechTranslationRoute.CLOUD_CONSENTED_TRANSLATION -> {
                    val provider = plan.cloudProvider
                    val consent = plan.cloudConsent
                    if (plan.allowCloudNetwork &&
                        provider != null &&
                        consent != null &&
                        CloudProviderPolicy.isConsentValid(consent, provider)
                    ) {
                        onCloud?.let { fn -> invokeRoute { fn(provider, consent) } }
                    } else {
                        null
                    }
                }
                SpeechTranslationRoute.REFUSED_PRIVACY,
                SpeechTranslationRoute.PASSTHROUGH_SAME_LANGUAGE,
                SpeechTranslationRoute.UNAVAILABLE -> null
            }
            if (result == null) continue
            val value = result.getOrNull()
            if (result.isSuccess && value != null) {
                return Result.success(
                    SpeechTranslationExecutionResult(
                        translatedText = value,
                        usedRoute = candidate,
                        isLocal = candidate != SpeechTranslationRoute.CLOUD_CONSENTED_TRANSLATION,
                        usedCloudProvider = if (candidate == SpeechTranslationRoute.CLOUD_CONSENTED_TRANSLATION) plan.cloudProvider else null,
                        fallbackUsed = index > 0
                    )
                )
            }
            lastError = result.exceptionOrNull()
        }

        return Result.failure(
            lastError ?: SpeechTranslationUnavailableException(
                plan = plan,
                message = "No speech translation route succeeded (${plan.route.name})"
            )
        )
    }
}

internal val VOICE_WORD_REGEX = Regex("""[\p{L}]{2,}""")

