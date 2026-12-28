// SPDX-License-Identifier: GPL-3.0-or-later

package com.tapwing.keyboard.ui.keyboard

import com.tapwing.keyboard.ai.WritingToolsOutput
import android.view.HapticFeedbackConstants
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Mic
import androidx.compose.material.icons.rounded.Undo
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.tapwing.keyboard.R
import com.tapwing.keyboard.data.OneHandedMode
import com.tapwing.keyboard.data.TapwingPrefs
import com.tapwing.keyboard.ui.theme.LocalTapwingKeyboardColors

@Composable
internal fun TranslatePanelInputAndKeyboard(
    prefs: TapwingPrefs,
    isDe: Boolean,
    inputBoxBg: Color,
    inputField: TextFieldValue,
    keyboardPage: KeyboardLayoutPage,
    shiftState: ShiftState,
    micState: TranslateMicState,
    speechState: TranslateSpeechUiState,
    hasVoiceSupport: Boolean,
    isTranslating: Boolean,
    inputText: String,
    translatedOutput: WritingToolsOutput?,
    lastShiftTapMsHolder: LongArray,
    onSetInputField: (TextFieldValue) -> Unit,
    onSetKeyboardPage: (KeyboardLayoutPage) -> Unit,
    onSetShiftState: (ShiftState) -> Unit,
    onSetSpeechState: (TranslateSpeechUiState) -> Unit,
    onCancelSpeechPreview: (Boolean, String?) -> Unit,
    onPerformUndo: () -> Unit,
    onCommitPreviewOrOutput: (String, String?) -> Unit,
    onReplaceSelection: (String, Int) -> Unit,
    onHandleBackspace: () -> Unit,
    onRunImmediateTranslateOrCommit: () -> Unit,
    onHandleMicTap: () -> Unit,
    onBack: () -> Unit,
    onSwitchLanguage: () -> Unit
) {
    val kbColors = LocalTapwingKeyboardColors.current
    val view = LocalView.current
    // Dark rounded translate input pill (#0E1016)
    Surface(
        shape = RoundedCornerShape(20.dp),
        color = inputBoxBg,
        border = BorderStroke(1.dp, kbColors.keyBorder),
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 10.dp, vertical = 4.dp)
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 14.dp, vertical = 9.dp),
            verticalArrangement = Arrangement.spacedBy(4.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Box(modifier = Modifier.weight(1f), contentAlignment = Alignment.CenterStart) {
                    if (inputText.isEmpty()) {
                        Text(
                            text = stringResource(R.string.translate_input_placeholder),
                            color = kbColors.keyHintText,
                            fontSize = 14.sp,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                    BasicTextField(
                        value = inputField,
                        onValueChange = { next ->
                            if (next.text.length <= MAX_TRANSLATE_INPUT_LENGTH) {
                                onSetInputField(next)
                                onSetSpeechState(TranslateSpeechStateMachine.onInputEdited(speechState, next.text))
                            }
                        },
                        singleLine = true,
                        keyboardOptions = KeyboardOptions(showKeyboardOnFocus = false),
                        textStyle = TextStyle(color = kbColors.keyText, fontSize = 14.5.sp),
                        cursorBrush = SolidColor(kbColors.actionSurface),
                        modifier = Modifier.fillMaxWidth()
                    )
                }
                if (inputText.isNotEmpty() || speechState.hasPendingPreview) {
                    Box(
                        modifier = Modifier
                            .size(22.dp)
                            .clip(CircleShape)
                            .clickable {
                                if (prefs.hapticFeedback) view.performHapticFeedback(HapticFeedbackConstants.KEYBOARD_TAP)
                                onCancelSpeechPreview(true, null)
                            },
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Close,
                            contentDescription = stringResource(R.string.cd_close),
                            tint = kbColors.keyHintText,
                            modifier = Modifier.size(15.dp)
                        )
                    }
                }
                // Mic button (Issues #350-#352): records speech, keeps a
                // visible source-text preview alongside the translated
                // output, supports cancel without commit and 1-tap Undo.
                Box(
                    modifier = Modifier
                        .size(28.dp)
                        .clip(CircleShape)
                        .background(
                            if (micState == TranslateMicState.RECORDING) {
                                kbColors.actionSurface
                            } else {
                                kbColors.modifierSurface
                            }
                        )
                        .clickable(role = Role.Button) { onHandleMicTap() },
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Mic,
                        contentDescription = stringResource(R.string.cd_voice_mic),
                        tint = if (micState == TranslateMicState.RECORDING) {
                            kbColors.actionText
                        } else {
                            kbColors.modifierText
                        },
                        modifier = Modifier.size(17.dp)
                    )
                }
            }

            // Source-text preview while dictating or waiting for commit,
            // plus Cancel (clears pending preview, inserts nothing) and
            // 1-tap Undo (restores exact prior text snapshot after commit).
            val activeSourcePreview = speechState.sourcePreviewText.ifBlank { inputText }
            val showSourcePreviewRow =
                (speechState.isRecording && activeSourcePreview.isNotEmpty()) ||
                    (speechState.phase == TranslateSpeechPhase.TRANSLATING && activeSourcePreview.isNotEmpty()) ||
                    speechState.canUndoCommit
            if (showSourcePreviewRow) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    Box(
                        modifier = Modifier
                            .size(8.dp)
                            .clip(CircleShape)
                            .background(
                                if (speechState.isRecording) kbColors.actionSurface
                                else kbColors.keyHintText.copy(alpha = 0.6f)
                            )
                    )
                    Text(
                        text = if (speechState.canUndoCommit && !speechState.isRecording) {
                            stringResource(R.string.btn_undo)
                        } else {
                            activeSourcePreview
                        },
                        color = kbColors.keyHintText,
                        fontSize = 12.5.sp,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f)
                    )
                    if (speechState.canUndoCommit) {
                        IconButton(
                            onClick = {
                                if (prefs.hapticFeedback) view.performHapticFeedback(HapticFeedbackConstants.KEYBOARD_TAP)
                                onPerformUndo()
                            },
                            modifier = Modifier.size(28.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.Undo,
                                contentDescription = stringResource(R.string.btn_undo),
                                tint = kbColors.actionSurface,
                                modifier = Modifier.size(16.dp)
                            )
                        }
                    }
                    if (speechState.isRecording || speechState.phase == TranslateSpeechPhase.TRANSLATING) {
                        IconButton(
                            onClick = {
                                if (prefs.hapticFeedback) view.performHapticFeedback(HapticFeedbackConstants.KEYBOARD_TAP)
                                onCancelSpeechPreview(false, null)
                            },
                            modifier = Modifier.size(28.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.Close,
                                contentDescription = stringResource(R.string.btn_cancel),
                                tint = kbColors.keyHintText,
                                modifier = Modifier.size(15.dp)
                            )
                        }
                    }
                }
            }

            // Live translated preview alongside source preview before commit
            val pending = speechState.pendingTranslation
            val translatedText = pending?.translatedText?.takeIf { it.isNotBlank() }
                ?: translatedOutput?.rewrittenText?.takeIf { it.isNotBlank() }
            val previewSourceText = pending?.sourceText?.takeIf { it.isNotBlank() }
                ?: speechState.sourcePreviewText.takeIf { it.isNotBlank() }
            val noteText = speechState.statusNote?.takeIf { it.isNotBlank() }
                ?: translatedOutput?.fallbackNote?.takeIf { it.isNotBlank() }
            if (translatedText != null) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(12.dp))
                        .background(kbColors.actionSurface.copy(alpha = 0.16f))
                        .clickable(role = Role.Button) {
                            if (prefs.hapticFeedback) view.performHapticFeedback(HapticFeedbackConstants.KEYBOARD_TAP)
                            onCommitPreviewOrOutput(translatedText, previewSourceText)
                        }
                        .padding(horizontal = 10.dp, vertical = 6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    Column(
                        modifier = Modifier.weight(1f),
                        verticalArrangement = Arrangement.spacedBy(2.dp)
                    ) {
                        if (!previewSourceText.isNullOrBlank() && previewSourceText != translatedText) {
                            Text(
                                text = previewSourceText,
                                color = kbColors.keyHintText,
                                fontSize = 11.5.sp,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                        Text(
                            text = translatedText,
                            color = kbColors.actionSurface,
                            fontSize = 13.5.sp,
                            fontWeight = FontWeight.Medium,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                    IconButton(
                        onClick = {
                            if (prefs.hapticFeedback) view.performHapticFeedback(HapticFeedbackConstants.KEYBOARD_TAP)
                            onCancelSpeechPreview(false, null)
                        },
                        modifier = Modifier.size(26.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Close,
                            contentDescription = stringResource(R.string.btn_cancel),
                            tint = kbColors.keyHintText,
                            modifier = Modifier.size(15.dp)
                        )
                    }
                    Icon(
                        imageVector = Icons.Rounded.Check,
                        contentDescription = stringResource(R.string.btn_apply),
                        tint = kbColors.actionSurface,
                        modifier = Modifier.size(16.dp)
                    )
                }
            } else if (noteText != null && !isTranslating) {
                Text(
                    text = noteText,
                    color = kbColors.keyHintText,
                    fontSize = 11.5.sp,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }
    }

    // Embedded keyboard underneath
    val translateGridPrefs = remember(prefs) {
        prefs.copy(showNumberRow = false, oneHandedMode = OneHandedMode.OFF, glideTypingEnabled = false)
    }
    KeyboardGrid(
        prefs = translateGridPrefs,
        layoutPage = keyboardPage,
        shiftState = shiftState,
        imeActionLabel = KeyActionLabel.DONE,
        onKeyPress = { key, output ->
            when (key.type) {
                KeyActionType.SHIFT -> {
                    val res = resolveShiftTap(
                        currentState = shiftState,
                        activatedByAutoCap = false,
                        lastManualTapUptimeMs = lastShiftTapMsHolder[0],
                        nowUptimeMs = android.os.SystemClock.uptimeMillis()
                    )
                    onSetShiftState(res.nextState)
                    lastShiftTapMsHolder[0] = res.lastManualTapUptimeMs
                }
                KeyActionType.BACKSPACE -> onHandleBackspace()
                KeyActionType.SYMBOLS_TOGGLE -> onSetKeyboardPage(if (keyboardPage == KeyboardLayoutPage.LETTERS) KeyboardLayoutPage.SYMBOLS else KeyboardLayoutPage.LETTERS)
                KeyActionType.SYMBOLS_EXT_TOGGLE -> onSetKeyboardPage(if (keyboardPage == KeyboardLayoutPage.SYMBOLS_EXT) KeyboardLayoutPage.SYMBOLS else KeyboardLayoutPage.SYMBOLS_EXT)
                KeyActionType.NUMPAD_TOGGLE -> onSetKeyboardPage(if (keyboardPage == KeyboardLayoutPage.NUMPAD) KeyboardLayoutPage.SYMBOLS else KeyboardLayoutPage.NUMPAD)
                KeyActionType.LANGUAGE_SWITCH -> onSwitchLanguage()
                KeyActionType.ENTER -> onRunImmediateTranslateOrCommit()
                KeyActionType.SPACE -> onReplaceSelection(" ", inputField.selection.min)
                KeyActionType.EMOJI_PANEL -> onBack()
                KeyActionType.CHAR, KeyActionType.COMMA, KeyActionType.PERIOD -> {
                    onReplaceSelection(output, inputField.selection.min)
                    if (shiftState == ShiftState.ONCE) onSetShiftState(ShiftState.OFF)
                }
            }
        },
        onSwipeWord = { _, _ -> },
        onCursorMove = { dx, _ ->
            if (dx != 0 && inputField.text.isNotEmpty()) {
                val cur = inputField.selection.end.coerceIn(0, inputField.text.length)
                val target = runCatching {
                    Character.offsetByCodePoints(inputField.text, cur, dx)
                }.getOrElse {
                    if (dx > 0) inputField.text.length else 0
                }.coerceIn(0, inputField.text.length)
                onSetInputField(inputField.copy(selection = TextRange(target)))
            }
        },
        onDeletePreviousWord = {
            val start = TRAILING_TRANSLATE_WORD.find(inputField.text.take(inputField.selection.min))?.range?.first
            if (start == null) onHandleBackspace() else onReplaceSelection("", start)
        },
        onSwitchLanguage = onSwitchLanguage,
        onToggleOneHandedSide = {},
        onExitOneHanded = {}
    )
}
