// SPDX-License-Identifier: GPL-3.0-or-later

package com.tapwing.keyboard.ui.keyboard

import androidx.compose.material.icons.rounded.Mic
import androidx.compose.material.icons.rounded.Undo
import com.tapwing.keyboard.ai.WritingToolsOutput
import com.tapwing.keyboard.data.KeyboardLocales


internal const val MAX_TRANSLATE_INPUT_LENGTH = 500
internal val TRAILING_TRANSLATE_WORD = Regex("""\s*\S+\s*$""")

internal data class TranslateLanguageOption(
    val code: String,
    val labelDe: String,
    val labelEn: String
)

internal val TRANSLATE_LANGUAGES: List<TranslateLanguageOption> = listOf(
    TranslateLanguageOption("de", "Deutsch", "German"),
    TranslateLanguageOption("en", "Englisch", "English"),
    TranslateLanguageOption("fr", "Französisch", "French"),
    TranslateLanguageOption("es", "Spanisch", "Spanish"),
    TranslateLanguageOption("it", "Italienisch", "Italian"),
    TranslateLanguageOption("pt", "Portugiesisch", "Portuguese"),
    TranslateLanguageOption("nl", "Niederländisch", "Dutch"),
    TranslateLanguageOption("pl", "Polnisch", "Polish"),
    TranslateLanguageOption("tr", "Türkisch", "Turkish"),
    TranslateLanguageOption("ru", "Russisch", "Russian"),
    TranslateLanguageOption("uk", "Ukrainisch", "Ukrainian"),
    TranslateLanguageOption("ar", "Arabisch", "Arabic"),
    TranslateLanguageOption("el", "Griechisch", "Greek")
)

internal fun defaultTargetLocaleFor(activeLocale: String): String {
    val base = KeyboardLocales.baseLang(activeLocale)
    return if (base == "de") "en" else "de"
}

internal fun swapTranslateLanguages(
    sourceCode: String,
    targetCode: String,
    activeLocale: String
): Pair<String, String> {
    if (sourceCode == "auto") {
        val fallbackTarget = KeyboardLocales.baseLang(activeLocale).takeIf { it != targetCode }
            ?: defaultTargetLocaleFor(targetCode)
        return targetCode to fallbackTarget
    }
    return targetCode to sourceCode
}

internal fun translateLanguageDisplayName(code: String, isDe: Boolean, autoLabel: String): String {
    if (code == "auto") return autoLabel
    val opt = TRANSLATE_LANGUAGES.firstOrNull { it.code == code }
    return if (opt != null) {
        if (isDe) opt.labelDe else opt.labelEn
    } else {
        code.uppercase()
    }
}

internal enum class TranslatePickerSide {
    NONE,
    SOURCE,
    TARGET
}

/**
 * Mic-button state for the TranslatePanel (Issue #350, UI only). The
 * speech-to-text wiring lands in #351; this part only owns the button,
 * its ready/recording states and the source-text preview. Transcripts
 * are appended through [applyMicTranscript] so the future STT hook does
 * not need to re-derive the merge rules.
 */
internal enum class TranslateMicState {
    IDLE,
    RECORDING
}

internal fun toggleTranslateMicState(current: TranslateMicState): TranslateMicState =
    if (current == TranslateMicState.RECORDING) TranslateMicState.IDLE else TranslateMicState.RECORDING

internal fun cancelTranslateMic(current: TranslateMicState): TranslateMicState =
    if (current == TranslateMicState.RECORDING) TranslateMicState.IDLE else current

internal fun applyMicTranscript(
    currentInput: String,
    transcript: String,
    maxLength: Int = MAX_TRANSLATE_INPUT_LENGTH
): String {
    val spoken = transcript.trim()
    if (spoken.isEmpty()) return currentInput
    val merged = if (currentInput.isBlank()) spoken else currentInput.trimEnd() + " " + spoken
    return merged.take(maxLength)
}

/**
 * Pure-JVM phase for speech-to-text translation inside [TranslatePanel] (Issue #352).
 */
internal enum class TranslateSpeechPhase {
    IDLE,
    RECORDING,
    TRANSLATING,
    PREVIEW_READY,
    COMMITTED
}

internal data class PendingSpeechTranslation(
    val sourceText: String,
    val translatedText: String,
    val badge: String = "",
    val isLocal: Boolean = true,
    val fallbackNote: String? = null
)

internal data class TranslateSpeechUiState(
    val micState: TranslateMicState = TranslateMicState.IDLE,
    val phase: TranslateSpeechPhase = TranslateSpeechPhase.IDLE,
    val inputText: String = "",
    val sourcePreviewText: String = "",
    val pendingTranslation: PendingSpeechTranslation? = null,
    val priorInputSnapshot: String? = null,
    val lastCommittedText: String? = null,
    val statusNote: String? = null
) {
    val isRecording: Boolean
        get() = micState == TranslateMicState.RECORDING
    val hasPendingPreview: Boolean
        get() = phase == TranslateSpeechPhase.PREVIEW_READY &&
            pendingTranslation != null &&
            pendingTranslation.translatedText.isNotBlank()
    val canUndoCommit: Boolean
        get() = lastCommittedText != null && priorInputSnapshot != null
}

/**
 * Pure-JVM state machine for TranslatePanel speech translation preview,
 * commit, cancel, and 1-tap Undo (Issue #352).
 */
internal object TranslateSpeechStateMachine {

    fun startRecording(state: TranslateSpeechUiState): TranslateSpeechUiState =
        state.copy(
            micState = TranslateMicState.RECORDING,
            phase = TranslateSpeechPhase.RECORDING,
            sourcePreviewText = state.inputText.trim(),
            pendingTranslation = null,
            statusNote = null
        )

    fun onTranscriptReceived(
        state: TranslateSpeechUiState,
        transcript: String,
        maxLength: Int = MAX_TRANSLATE_INPUT_LENGTH
    ): TranslateSpeechUiState {
        val merged = applyMicTranscript(state.inputText, transcript, maxLength)
        return state.copy(
            inputText = merged,
            sourcePreviewText = merged.trim(),
            pendingTranslation = null,
            statusNote = null
        )
    }

    fun onInputEdited(
        state: TranslateSpeechUiState,
        newText: String
    ): TranslateSpeechUiState = state.copy(
        inputText = newText,
        sourcePreviewText = if (state.isRecording) newText.trim() else state.sourcePreviewText,
        pendingTranslation = null,
        phase = if (state.isRecording) TranslateSpeechPhase.RECORDING else TranslateSpeechPhase.IDLE,
        statusNote = null
    )

    fun beginTranslating(
        state: TranslateSpeechUiState,
        sourceText: String = state.sourcePreviewText.ifBlank { state.inputText }
    ): TranslateSpeechUiState {
        val cleanSource = sourceText.trim()
        if (cleanSource.isEmpty()) {
            return cancelPending(state)
        }
        return state.copy(
            micState = TranslateMicState.IDLE,
            phase = TranslateSpeechPhase.TRANSLATING,
            sourcePreviewText = cleanSource,
            pendingTranslation = null,
            statusNote = null
        )
    }

    fun onTranslationReady(
        state: TranslateSpeechUiState,
        output: WritingToolsOutput,
        sourceText: String = state.sourcePreviewText.ifBlank { state.inputText },
        isLocal: Boolean = true
    ): TranslateSpeechUiState {
        val cleanSource = sourceText.trim()
        val cleanTranslated = output.rewrittenText.trim()
        if (cleanTranslated.isEmpty()) {
            return state.copy(
                micState = TranslateMicState.IDLE,
                phase = TranslateSpeechPhase.IDLE,
                sourcePreviewText = "",
                pendingTranslation = null,
                statusNote = output.fallbackNote?.takeIf { it.isNotBlank() }
            )
        }
        return state.copy(
            micState = TranslateMicState.IDLE,
            phase = TranslateSpeechPhase.PREVIEW_READY,
            sourcePreviewText = cleanSource,
            pendingTranslation = PendingSpeechTranslation(
                sourceText = cleanSource,
                translatedText = cleanTranslated,
                badge = output.badge,
                isLocal = isLocal,
                fallbackNote = output.fallbackNote
            ),
            statusNote = null
        )
    }

    fun commitPendingTranslation(
        state: TranslateSpeechUiState,
        currentInputSnapshot: String = state.inputText
    ): Pair<TranslateSpeechUiState, String?> {
        val translated = state.pendingTranslation?.translatedText?.trim()?.takeIf { it.isNotEmpty() }
            ?: return state to null
        val next = state.copy(
            micState = TranslateMicState.IDLE,
            phase = TranslateSpeechPhase.COMMITTED,
            sourcePreviewText = "",
            pendingTranslation = null,
            priorInputSnapshot = currentInputSnapshot,
            lastCommittedText = translated,
            statusNote = null
        )
        return next to translated
    }

    fun undoLastCommit(
        state: TranslateSpeechUiState
    ): Pair<TranslateSpeechUiState, String?> {
        val snapshot = state.priorInputSnapshot ?: return state to null
        if (state.lastCommittedText == null) return state to null
        val next = state.copy(
            micState = TranslateMicState.IDLE,
            phase = TranslateSpeechPhase.IDLE,
            inputText = snapshot,
            sourcePreviewText = "",
            pendingTranslation = null,
            priorInputSnapshot = null,
            lastCommittedText = null,
            statusNote = null
        )
        return next to snapshot
    }

    fun cancelPending(
        state: TranslateSpeechUiState,
        statusNote: String? = null
    ): TranslateSpeechUiState = state.copy(
        micState = cancelTranslateMic(state.micState),
        phase = TranslateSpeechPhase.IDLE,
        sourcePreviewText = "",
        pendingTranslation = null,
        statusNote = statusNote?.takeIf { it.isNotBlank() }
    )
}
