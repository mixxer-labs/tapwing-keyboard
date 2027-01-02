// SPDX-License-Identifier: MIT

package com.tapwing.keyboard.ui.keyboard

import android.view.HapticFeedbackConstants
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.AutoMode
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.SwapHoriz
import androidx.compose.material.icons.rounded.Undo
import androidx.compose.material.icons.rounded.Translate
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.tapwing.keyboard.R
import com.tapwing.keyboard.ai.WritingToolsOutput
import com.tapwing.keyboard.data.KeyboardLocales
import com.tapwing.keyboard.data.TapwingPrefs
import com.tapwing.keyboard.ui.theme.LocalTapwingKeyboardColors
import com.tapwing.keyboard.util.runCatchingCancellable
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/**
 * Inline Translate Panel matching Material 3 Expressive inline translation UX:
 * - Top bar: Back | Source language pill | Swap | Target language pill | Confirm/Apply
 * - Dark rounded input container ("Zum Übersetzen hier tippen") + live source/translated preview bar
 * - 1-tap Undo restoring the exact prior text snapshot after commit
 * - Embedded keyboard directly underneath for immediate typing.
 */
@Composable
fun TranslatePanel(
    prefs: TapwingPrefs,
    onBack: () -> Unit,
    onTranslateText: suspend (sourceText: String, targetLocale: String) -> WritingToolsOutput,
    onCommitTranslatedText: (String) -> Unit,
    onEnableInlineTranslate: (targetLocale: String) -> Unit = {},
    onSwitchLanguage: () -> Unit = {},
    onTranslateSpeech: (suspend (sourceText: String, sourceLocale: String, targetLocale: String) -> WritingToolsOutput)? = null,
    onStartVoiceDictation: ((onTranscript: (String) -> Unit, onError: (String?) -> Unit) -> Unit)? = null,
    onStopVoiceDictation: () -> Unit = {},
    onCancelVoiceDictation: () -> Unit = {},
    onCommitTranslatedWithUndo: ((translatedText: String, sourceText: String) -> Unit)? = null,
    onUndoCommittedTranslation: (() -> Boolean)? = null
) {
    val kbColors = LocalTapwingKeyboardColors.current
    val view = LocalView.current
    val scope = rememberCoroutineScope()
    val isDe = KeyboardLocales.baseLang(
        if (prefs.appUiLocale.isBlank() || prefs.appUiLocale == "system") {
            androidx.compose.ui.platform.LocalLocale.current.platformLocale.language
        } else {
            prefs.appUiLocale
        }
    ) == "de"
    val autoDetectLabel = stringResource(R.string.translate_detect_language)

    var sourceLang by remember { mutableStateOf("auto") }
    var targetLang by remember(prefs.activeLocale) { mutableStateOf(defaultTargetLocaleFor(prefs.activeLocale)) }
    var pickerSide by remember { mutableStateOf(TranslatePickerSide.NONE) }
    var inputField by remember { mutableStateOf(TextFieldValue("")) }
    var translatedOutput by remember { mutableStateOf<WritingToolsOutput?>(null) }
    var isTranslating by remember { mutableStateOf(false) }
    var speechState by remember { mutableStateOf(TranslateSpeechUiState()) }

    var keyboardPage by remember { mutableStateOf(KeyboardLayoutPage.LETTERS) }
    var shiftState by remember { mutableStateOf(ShiftState.OFF) }
    val lastShiftTapMsHolder = remember { longArrayOf(0L) }

    val inputText = inputField.text
    val micState = speechState.micState

    DisposableEffect(Unit) {
        onDispose {
            onCancelVoiceDictation()
        }
    }

    fun cancelSpeechPreview(clearInput: Boolean = false, statusNote: String? = null) {
        if (speechState.isRecording) {
            onCancelVoiceDictation()
        }
        speechState = TranslateSpeechStateMachine.cancelPending(
            state = if (clearInput) speechState.copy(inputText = "") else speechState,
            statusNote = statusNote
        )
        translatedOutput = null
        isTranslating = false
        if (clearInput) {
            inputField = TextFieldValue("")
        }
    }

    fun commitPreviewOrOutput(candidateText: String, sourceOverride: String? = null) {
        val cleanCandidate = candidateText.trim()
        if (cleanCandidate.isEmpty()) return
        val sourceForCommit = sourceOverride?.trim()?.ifEmpty { null }
            ?: speechState.sourcePreviewText.trim().ifEmpty { inputField.text.trim() }
        val stateWithReady = if (speechState.hasPendingPreview) {
            speechState
        } else {
            TranslateSpeechStateMachine.onTranslationReady(
                state = speechState,
                output = translatedOutput ?: WritingToolsOutput(cleanCandidate, "On-Device"),
                sourceText = sourceForCommit
            )
        }
        val (committedState, committedText) = TranslateSpeechStateMachine.commitPendingTranslation(
            state = stateWithReady,
            currentInputSnapshot = inputField.text
        )
        if (committedText == null) return
        speechState = committedState
        translatedOutput = null
        if (onCommitTranslatedWithUndo != null) {
            onCommitTranslatedWithUndo(committedText, sourceForCommit)
        } else {
            onCommitTranslatedText(committedText)
        }
    }

    fun performUndo() {
        val (restoredState, restoredSnapshot) = TranslateSpeechStateMachine.undoLastCommit(speechState)
        if (restoredSnapshot == null) return
        val editorUndone = onUndoCommittedTranslation?.invoke() ?: true
        if (!editorUndone) return
        speechState = restoredState
        inputField = TextFieldValue(restoredSnapshot, TextRange(restoredSnapshot.length))
        translatedOutput = null
    }

    suspend fun translateSource(trimmed: String, viaSpeech: Boolean): WritingToolsOutput {
        val result = runCatchingCancellable {
            if (viaSpeech && onTranslateSpeech != null) {
                onTranslateSpeech(trimmed, sourceLang, targetLang)
            } else {
                onTranslateText(trimmed, targetLang)
            }
        }
        return result.getOrElse { error ->
            WritingToolsOutput(
                rewrittenText = "",
                badge = "On-Device",
                fallbackNote = error.message
            )
        }
    }

    // Debounced live translation as the user types (paused while dictating,
    // translating, preview-ready, or immediately after commit)
    LaunchedEffect(inputText, targetLang, speechState.phase) {
        if (speechState.isRecording ||
            speechState.phase == TranslateSpeechPhase.TRANSLATING ||
            speechState.phase == TranslateSpeechPhase.COMMITTED
        ) {
            return@LaunchedEffect
        }
        val trimmed = inputText.trim()
        if (trimmed.isEmpty()) {
            translatedOutput = null
            isTranslating = false
            return@LaunchedEffect
        }
        if (speechState.hasPendingPreview && speechState.sourcePreviewText == trimmed) {
            return@LaunchedEffect
        }
        delay(550L)
        isTranslating = true
        val hasVoicePreview = speechState.sourcePreviewText.isNotEmpty()
        speechState = TranslateSpeechStateMachine.beginTranslating(
            state = speechState.copy(inputText = inputText),
            sourceText = trimmed
        )
        try {
            val out = translateSource(trimmed, viaSpeech = onTranslateSpeech != null && hasVoicePreview)
            translatedOutput = out
            speechState = TranslateSpeechStateMachine.onTranslationReady(
                state = speechState,
                output = out,
                sourceText = trimmed
            )
        } finally {
            isTranslating = false
        }
    }

    fun replaceSelection(text: String, start: Int = inputField.selection.min) {
        val safeStart = start.coerceIn(0, inputField.text.length)
        val safeEnd = inputField.selection.max.coerceIn(safeStart, inputField.text.length)
        val next = inputField.text.replaceRange(safeStart, safeEnd, text)
        if (next.length <= MAX_TRANSLATE_INPUT_LENGTH) {
            inputField = TextFieldValue(next, TextRange(safeStart + text.length))
            speechState = TranslateSpeechStateMachine.onInputEdited(speechState, next)
        }
    }

    fun handleBackspace() {
        val cursor = inputField.selection.min.coerceIn(0, inputField.text.length)
        val from = if (inputField.selection.collapsed && cursor > 0) {
            runCatching { inputField.text.offsetByCodePoints(cursor, -1) }.getOrDefault(cursor - 1)
        } else cursor
        replaceSelection("", from)
    }

    fun runImmediateTranslateOrCommit() {
        val ready = speechState.pendingTranslation?.translatedText?.takeIf { it.isNotBlank() }
            ?: translatedOutput?.rewrittenText?.takeIf { it.isNotBlank() }
        if (ready != null) {
            commitPreviewOrOutput(ready)
            return
        }
        val trimmed = inputText.trim()
        if (trimmed.isEmpty() || isTranslating) return
        scope.launch {
            isTranslating = true
            speechState = TranslateSpeechStateMachine.beginTranslating(
                state = speechState.copy(inputText = inputText),
                sourceText = trimmed
            )
            try {
                val out = translateSource(trimmed, viaSpeech = onTranslateSpeech != null)
                translatedOutput = out
                speechState = TranslateSpeechStateMachine.onTranslationReady(
                    state = speechState,
                    output = out,
                    sourceText = trimmed
                )
            } finally {
                isTranslating = false
            }
        }
    }

    fun handleMicTap() {
        if (prefs.hapticFeedback) view.performHapticFeedback(HapticFeedbackConstants.KEYBOARD_TAP)
        if (toggleTranslateMicState(speechState.micState) == TranslateMicState.RECORDING) {
            speechState = TranslateSpeechStateMachine.startRecording(speechState.copy(inputText = inputField.text))
            translatedOutput = null
            onStartVoiceDictation?.invoke(
                { spoken ->
                    val next = TranslateSpeechStateMachine.onTranscriptReceived(speechState, spoken)
                    speechState = next
                    inputField = TextFieldValue(next.inputText, TextRange(next.inputText.length))
                },
                { errorNote ->
                    cancelSpeechPreview(clearInput = false, statusNote = errorNote)
                }
            )
        } else {
            onStopVoiceDictation()
            val trimmed = inputField.text.trim()
            if (trimmed.isEmpty()) {
                speechState = TranslateSpeechStateMachine.cancelPending(speechState)
                return
            }
            scope.launch {
                isTranslating = true
                speechState = TranslateSpeechStateMachine.beginTranslating(
                    state = speechState.copy(inputText = inputField.text),
                    sourceText = trimmed
                )
                try {
                    val out = translateSource(trimmed, viaSpeech = true)
                    translatedOutput = out
                    speechState = TranslateSpeechStateMachine.onTranslationReady(
                        state = speechState,
                        output = out,
                        sourceText = trimmed
                    )
                } finally {
                    isTranslating = false
                }
            }
        }
    }

    val langPillBg = if (kbColors.isDark && !kbColors.appleLiquidGlass) Color(0xFF3A4666) else kbColors.modifierSurface
    val inputBoxBg = if (kbColors.isDark && !kbColors.appleLiquidGlass) Color(0xFF0E1016) else kbColors.cardSurface

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .background(kbColors.boardBackground)
            .padding(top = 4.dp)
    ) {
        // Top Translate Header Row: <- | [Source Pill] ⇄ [Target Pill] | ✓
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .height(44.dp)
                .padding(horizontal = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            IconButton(
                onClick = {
                    if (prefs.hapticFeedback) view.performHapticFeedback(HapticFeedbackConstants.KEYBOARD_TAP)
                    cancelSpeechPreview(clearInput = false)
                    onBack()
                },
                modifier = Modifier.size(34.dp)
            ) {
                Icon(
                    imageVector = Icons.AutoMirrored.Rounded.ArrowBack,
                    contentDescription = stringResource(R.string.cd_back),
                    tint = kbColors.keyText
                )
            }

            // Source Language Pill
            Surface(
                shape = RoundedCornerShape(18.dp),
                color = if (pickerSide == TranslatePickerSide.SOURCE) kbColors.actionSurface else langPillBg,
                modifier = Modifier
                    .weight(0.85f)
                    .height(34.dp)
                    .clip(RoundedCornerShape(18.dp))
                    .clickable(role = Role.Button) {
                        if (prefs.hapticFeedback) view.performHapticFeedback(HapticFeedbackConstants.KEYBOARD_TAP)
                        pickerSide = if (pickerSide == TranslatePickerSide.SOURCE) {
                            TranslatePickerSide.NONE
                        } else {
                            TranslatePickerSide.SOURCE
                        }
                    }
            ) {
                Box(
                    modifier = Modifier.padding(horizontal = 10.dp),
                    contentAlignment = Alignment.Center
                ) {
                    Text(
                        text = if (sourceLang == "auto") "Auto" else translateLanguageDisplayName(sourceLang, isDe, autoDetectLabel),
                        color = if (pickerSide == TranslatePickerSide.SOURCE) kbColors.actionText else kbColors.keyText,
                        fontSize = 12.5.sp,
                        fontWeight = FontWeight.Medium,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }

            // Swap Button
            IconButton(
                onClick = {
                    if (prefs.hapticFeedback) view.performHapticFeedback(HapticFeedbackConstants.KEYBOARD_TAP)
                    val (nextSrc, nextDst) = swapTranslateLanguages(sourceLang, targetLang, prefs.activeLocale)
                    sourceLang = nextSrc
                    targetLang = nextDst
                    pickerSide = TranslatePickerSide.NONE
                },
                modifier = Modifier.size(32.dp)
            ) {
                Icon(
                    imageVector = Icons.Rounded.SwapHoriz,
                    contentDescription = stringResource(R.string.translate_swap_languages),
                    tint = kbColors.keyHintText,
                    modifier = Modifier.size(20.dp)
                )
            }

            // Target Language Pill
            Surface(
                shape = RoundedCornerShape(18.dp),
                color = if (pickerSide == TranslatePickerSide.TARGET) kbColors.actionSurface else langPillBg,
                modifier = Modifier
                    .weight(1.25f)
                    .height(34.dp)
                    .clip(RoundedCornerShape(18.dp))
                    .clickable(role = Role.Button) {
                        if (prefs.hapticFeedback) view.performHapticFeedback(HapticFeedbackConstants.KEYBOARD_TAP)
                        pickerSide = if (pickerSide == TranslatePickerSide.TARGET) {
                            TranslatePickerSide.NONE
                        } else {
                            TranslatePickerSide.TARGET
                        }
                    }
            ) {
                Box(
                    modifier = Modifier.padding(horizontal = 10.dp),
                    contentAlignment = Alignment.Center
                ) {
                    Text(
                        text = translateLanguageDisplayName(targetLang, isDe, autoDetectLabel),
                        color = if (pickerSide == TranslatePickerSide.TARGET) kbColors.actionText else kbColors.keyText,
                        fontSize = 12.5.sp,
                        fontWeight = FontWeight.Medium,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }

            // Enable Inline Live Translation Pill
            Surface(
                shape = RoundedCornerShape(18.dp),
                color = kbColors.actionSurface.copy(alpha = 0.22f),
                modifier = Modifier
                    .height(34.dp)
                    .clip(RoundedCornerShape(18.dp))
                    .clickable(role = Role.Button) {
                        if (prefs.hapticFeedback) view.performHapticFeedback(HapticFeedbackConstants.KEYBOARD_TAP)
                        onEnableInlineTranslate(targetLang)
                    }
            ) {
                Row(
                    modifier = Modifier.padding(horizontal = 10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    Icon(
                        imageVector = Icons.Rounded.AutoMode,
                        contentDescription = null,
                        tint = kbColors.keyText,
                        modifier = Modifier.size(14.dp)
                    )
                    Text(
                        text = stringResource(R.string.translate_inline_btn),
                        color = kbColors.keyText,
                        fontSize = 11.5.sp,
                        fontWeight = FontWeight.SemiBold,
                        maxLines = 1
                    )
                }
            }

            // Active Translate / Apply Icon Pill
            val canApply = !translatedOutput?.rewrittenText.isNullOrBlank() || inputText.isNotBlank()
            Surface(
                shape = CircleShape,
                color = if (!translatedOutput?.rewrittenText.isNullOrBlank()) {
                    kbColors.actionSurface
                } else {
                    kbColors.modifierSurface
                },
                modifier = Modifier
                    .size(34.dp)
                    .clip(CircleShape)
                    .clickable(enabled = canApply, role = Role.Button) {
                        if (prefs.hapticFeedback) view.performHapticFeedback(HapticFeedbackConstants.KEYBOARD_TAP)
                        runImmediateTranslateOrCommit()
                    }
            ) {
                Box(contentAlignment = Alignment.Center) {
                    if (isTranslating) {
                        CircularProgressIndicator(
                            modifier = Modifier.size(16.dp),
                            strokeWidth = 2.dp,
                            strokeCap = StrokeCap.Round,
                            color = kbColors.keyText
                        )
                    } else {
                        Icon(
                            imageVector = if (!translatedOutput?.rewrittenText.isNullOrBlank()) {
                                Icons.Rounded.Check
                            } else {
                                Icons.Rounded.Translate
                            },
                            contentDescription = stringResource(R.string.btn_apply),
                            tint = if (!translatedOutput?.rewrittenText.isNullOrBlank()) {
                                kbColors.actionText
                            } else {
                                kbColors.modifierText
                            },
                            modifier = Modifier.size(18.dp)
                        )
                    }
                }
            }
        }

        // Inline language selector chips when user taps source or target pill
        if (pickerSide != TranslatePickerSide.NONE) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState())
                    .padding(horizontal = 10.dp, vertical = 4.dp),
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                if (pickerSide == TranslatePickerSide.SOURCE) {
                    val selected = sourceLang == "auto"
                    Surface(
                        shape = RoundedCornerShape(14.dp),
                        color = if (selected) kbColors.actionSurface else kbColors.cardSurface,
                        modifier = Modifier
                            .clip(RoundedCornerShape(14.dp))
                            .clickable {
                                if (prefs.hapticFeedback) view.performHapticFeedback(HapticFeedbackConstants.KEYBOARD_TAP)
                                sourceLang = "auto"
                                pickerSide = TranslatePickerSide.NONE
                            }
                    ) {
                        Text(
                            text = autoDetectLabel,
                            color = if (selected) kbColors.actionText else kbColors.keyText,
                            fontSize = 12.sp,
                            fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Medium,
                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp)
                        )
                    }
                }
                TRANSLATE_LANGUAGES.forEach { lang ->
                    val currentCode = if (pickerSide == TranslatePickerSide.SOURCE) sourceLang else targetLang
                    val selected = currentCode == lang.code
                    Surface(
                        shape = RoundedCornerShape(14.dp),
                        color = if (selected) kbColors.actionSurface else kbColors.cardSurface,
                        modifier = Modifier
                            .clip(RoundedCornerShape(14.dp))
                            .clickable {
                                if (prefs.hapticFeedback) view.performHapticFeedback(HapticFeedbackConstants.KEYBOARD_TAP)
                                if (pickerSide == TranslatePickerSide.SOURCE) {
                                    sourceLang = lang.code
                                } else {
                                    targetLang = lang.code
                                }
                                pickerSide = TranslatePickerSide.NONE
                            }
                    ) {
                        Text(
                            text = if (isDe) lang.labelDe else lang.labelEn,
                            color = if (selected) kbColors.actionText else kbColors.keyText,
                            fontSize = 12.sp,
                            fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Medium,
                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp)
                        )
                    }
                }
            }
        }

        TranslatePanelInputAndKeyboard(
            prefs = prefs,
            isDe = isDe,
            inputBoxBg = inputBoxBg,
            inputField = inputField,
            keyboardPage = keyboardPage,
            shiftState = shiftState,
            micState = micState,
            speechState = speechState,
            hasVoiceSupport = onStartVoiceDictation != null,
            isTranslating = isTranslating,
            inputText = inputText,
            translatedOutput = translatedOutput,
            onCancelSpeechPreview = { clear, note -> cancelSpeechPreview(clear, note) },
            onPerformUndo = ::performUndo,
            onCommitPreviewOrOutput = { cand, src -> commitPreviewOrOutput(cand, src) },
            lastShiftTapMsHolder = lastShiftTapMsHolder,
            onSetInputField = { inputField = it },
            onSetKeyboardPage = { keyboardPage = it },
            onSetShiftState = { shiftState = it },
            onSetSpeechState = { speechState = it },
            onReplaceSelection = { t, s -> replaceSelection(t, s) },
            onHandleBackspace = ::handleBackspace,
            onRunImmediateTranslateOrCommit = ::runImmediateTranslateOrCommit,
            onHandleMicTap = ::handleMicTap,
            onBack = onBack,
            onSwitchLanguage = onSwitchLanguage
        )
    }
}
