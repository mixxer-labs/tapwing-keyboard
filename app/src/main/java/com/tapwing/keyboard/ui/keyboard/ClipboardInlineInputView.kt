// SPDX-License-Identifier: GPL-3.0-or-later

package com.tapwing.keyboard.ui.keyboard

import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.PushPin
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.tapwing.keyboard.R
import com.tapwing.keyboard.clipboard.ClipboardClip
import com.tapwing.keyboard.data.OneHandedMode
import com.tapwing.keyboard.data.TapwingPrefs
import com.tapwing.keyboard.ui.theme.LocalTapwingKeyboardColors


internal val TRAILING_WORD_REGEX = Regex("""\s*\S+\s*$""")

internal enum class ClipboardInputMode {
    NONE,
    SEARCH,
    ADD,
    EDIT
}

@Composable
internal fun ClipboardInlineInputView(
    prefs: TapwingPrefs,
    mode: ClipboardInputMode,
    field: TextFieldValue,
    addAsPinned: Boolean,
    sensitiveRejected: Boolean,
    matchingClips: List<ClipboardClip>,
    onFieldChange: (TextFieldValue) -> Unit,
    onToggleAddAsPinned: () -> Unit,
    onPasteFromSearch: (ClipboardClip) -> Unit,
    onSubmit: () -> Unit,
    onCancel: () -> Unit,
    onSwitchLanguage: () -> Unit
) {
    val kbColors = LocalTapwingKeyboardColors.current
    var page by remember { mutableStateOf(KeyboardLayoutPage.LETTERS) }
    var shift by remember { mutableStateOf(ShiftState.OFF) }
    val lastShiftTapMsHolder = remember { longArrayOf(0L) }
    val maxLen = if (mode == ClipboardInputMode.SEARCH) 160 else com.tapwing.keyboard.clipboard.ClipboardStore.MAX_CLIP_CHARS

    fun replaceSelection(text: String, start: Int = field.selection.min) {
        val safeStart = start.coerceIn(0, field.text.length)
        val safeEnd = field.selection.max.coerceIn(safeStart, field.text.length)
        val result = field.text.replaceRange(safeStart, safeEnd, text)
        // Always allow shrinking edits (e.g. Backspace) even if an imported clip exceeded maxLen
        if (result.length <= maxLen || result.length < field.text.length) {
            onFieldChange(TextFieldValue(result, TextRange(safeStart + text.length)))
        }
    }

    fun backspace() {
        val cursor = field.selection.min.coerceIn(0, field.text.length)
        val from = if (field.selection.collapsed && cursor > 0) {
            val len = com.tapwing.keyboard.ime.lastGraphemeClusterLength(field.text.substring(0, cursor)).coerceAtLeast(1)
            (cursor - len).coerceAtLeast(0)
        } else {
            cursor
        }
        replaceSelection("", from)
    }

    Column(Modifier.fillMaxWidth()) {
        Column(
            modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                IconButton(onClick = onCancel, modifier = Modifier.size(34.dp)) {
                    Icon(
                        Icons.AutoMirrored.Rounded.ArrowBack,
                        contentDescription = stringResource(R.string.cd_back),
                        tint = kbColors.keyText
                    )
                }
                OutlinedTextField(
                    value = field,
                    onValueChange = { if (it.text.length <= maxLen) onFieldChange(it) },
                    modifier = Modifier.weight(1f),
                    singleLine = mode == ClipboardInputMode.SEARCH,
                    maxLines = if (mode == ClipboardInputMode.SEARCH) 1 else 3,
                    keyboardOptions = KeyboardOptions(showKeyboardOnFocus = false),
                    label = {
                        Text(
                            when (mode) {
                                ClipboardInputMode.SEARCH -> stringResource(R.string.clipboard_search_hint)
                                ClipboardInputMode.ADD -> stringResource(R.string.clipboard_add_clip)
                                ClipboardInputMode.EDIT -> stringResource(R.string.clipboard_edit_clip)
                                ClipboardInputMode.NONE -> ""
                            }
                        )
                    },
                    trailingIcon = if (field.text.isNotEmpty()) {
                        {
                            IconButton(onClick = { onFieldChange(TextFieldValue("")) }) {
                                Icon(Icons.Rounded.Close, contentDescription = stringResource(R.string.search_clear))
                            }
                        }
                    } else null
                )
            }

            if (sensitiveRejected) {
                Text(
                    text = stringResource(R.string.clipboard_sensitive_not_saved),
                    color = androidx.compose.material3.MaterialTheme.colorScheme.error,
                    fontSize = 11.5.sp
                )
            }

            if (mode == ClipboardInputMode.SEARCH && matchingClips.isNotEmpty()) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    matchingClips.take(6).forEach { clip ->
                        Surface(
                            shape = RoundedCornerShape(12.dp),
                            color = kbColors.cardSurface,
                            modifier = Modifier.clickable { onPasteFromSearch(clip) }
                        ) {
                            Text(
                                text = clip.text.replace('\n', ' ').take(34),
                                color = kbColors.keyText,
                                fontSize = 12.sp,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp)
                            )
                        }
                    }
                }
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                if (mode == ClipboardInputMode.ADD) {
                    Surface(
                        shape = RoundedCornerShape(12.dp),
                        color = if (addAsPinned) kbColors.actionSurface.copy(alpha = 0.25f) else kbColors.cardSurface,
                        modifier = Modifier.clickable { onToggleAddAsPinned() }
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(4.dp)
                        ) {
                            Icon(
                                Icons.Rounded.PushPin,
                                contentDescription = null,
                                tint = if (addAsPinned) kbColors.actionSurface else kbColors.keyHintText,
                                modifier = Modifier.size(14.dp)
                            )
                            Text(
                                text = stringResource(R.string.clipboard_filter_pinned),
                                color = kbColors.keyText,
                                fontSize = 12.sp
                            )
                        }
                    }
                } else {
                    Spacer(Modifier.width(1.dp))
                }
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedButton(onClick = onCancel) {
                        Text(stringResource(R.string.btn_cancel), fontSize = 12.sp)
                    }
                    Button(
                        onClick = onSubmit,
                        enabled = mode == ClipboardInputMode.SEARCH || field.text.isNotBlank()
                    ) {
                        Text(
                            text = stringResource(
                                if (mode == ClipboardInputMode.SEARCH) R.string.btn_done else R.string.btn_save
                            ),
                            fontSize = 12.sp
                        )
                    }
                }
            }
        }

        val inlineGridPrefs = remember(prefs) {
            prefs.copy(showNumberRow = false, oneHandedMode = OneHandedMode.OFF, glideTypingEnabled = false)
        }
        KeyboardGrid(
            prefs = inlineGridPrefs,
            layoutPage = page,
            shiftState = shift,
            imeActionLabel = if (mode == ClipboardInputMode.SEARCH) KeyActionLabel.SEARCH else KeyActionLabel.DONE,
            onKeyPress = { key, output ->
                when (key.type) {
                    KeyActionType.SHIFT -> {
                        val res = resolveShiftTap(
                            currentState = shift,
                            activatedByAutoCap = false,
                            lastManualTapUptimeMs = lastShiftTapMsHolder[0],
                            nowUptimeMs = android.os.SystemClock.uptimeMillis()
                        )
                        shift = res.nextState
                        lastShiftTapMsHolder[0] = res.lastManualTapUptimeMs
                    }
                    KeyActionType.BACKSPACE -> backspace()
                    KeyActionType.SYMBOLS_TOGGLE -> page = if (page == KeyboardLayoutPage.LETTERS) {
                        KeyboardLayoutPage.SYMBOLS
                    } else KeyboardLayoutPage.LETTERS
                    KeyActionType.SYMBOLS_EXT_TOGGLE -> page = if (page == KeyboardLayoutPage.SYMBOLS_EXT) {
                        KeyboardLayoutPage.SYMBOLS
                    } else KeyboardLayoutPage.SYMBOLS_EXT
                    KeyActionType.NUMPAD_TOGGLE -> page = if (page == KeyboardLayoutPage.NUMPAD) {
                        KeyboardLayoutPage.SYMBOLS
                    } else KeyboardLayoutPage.NUMPAD
                    KeyActionType.LANGUAGE_SWITCH -> onSwitchLanguage()
                    KeyActionType.ENTER -> {
                        if (mode == ClipboardInputMode.SEARCH) {
                            onSubmit()
                        } else {
                            replaceSelection("\n")
                        }
                    }
                    KeyActionType.SPACE -> replaceSelection(" ")
                    KeyActionType.EMOJI_PANEL -> Unit
                    KeyActionType.CHAR, KeyActionType.COMMA, KeyActionType.PERIOD -> {
                        replaceSelection(output)
                        if (shift == ShiftState.ONCE) shift = ShiftState.OFF
                    }
                }
            },
            onSwipeWord = { _, _ -> },
            onCursorMove = { dx, _ ->
                if (dx != 0 && field.text.isNotEmpty()) {
                    val cur = field.selection.end.coerceIn(0, field.text.length)
                    val target = runCatching {
                        Character.offsetByCodePoints(field.text, cur, dx)
                    }.getOrElse {
                        if (dx > 0) field.text.length else 0
                    }.coerceIn(0, field.text.length)
                    onFieldChange(field.copy(selection = TextRange(target)))
                }
            },
            onDeletePreviousWord = {
                val start = TRAILING_WORD_REGEX.find(field.text.take(field.selection.min))?.range?.first
                if (start == null) backspace() else replaceSelection("", start)
            },
            onSwitchLanguage = onSwitchLanguage,
            onToggleOneHandedSide = {},
            onExitOneHanded = {}
        )
    }
}

