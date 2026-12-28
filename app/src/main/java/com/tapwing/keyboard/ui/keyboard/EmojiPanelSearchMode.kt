// SPDX-License-Identifier: GPL-3.0-or-later

package com.tapwing.keyboard.ui.keyboard

import android.view.HapticFeedbackConstants
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyHorizontalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Search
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
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.tapwing.keyboard.R
import com.tapwing.keyboard.data.OneHandedMode
import com.tapwing.keyboard.data.TapwingPrefs
import com.tapwing.keyboard.emoji.EmojiCatalog
import com.tapwing.keyboard.emoji.LocalSticker
import com.tapwing.keyboard.ui.theme.LocalTapwingKeyboardColors


@OptIn(ExperimentalFoundationApi::class)
@Composable
internal fun EmojiPanelSearchView(
    prefs: TapwingPrefs,
    isDe: Boolean,
    activeTab: EmojiPanelTab,
    searchField: TextFieldValue,
    searchQuery: String,
    searchPage: KeyboardLayoutPage,
    searchShift: ShiftState,
    lastShiftTapMsHolder: LongArray,
    skinTonePickerTarget: List<String>?,
    searchResults: List<String>,
    stickerSearchResults: List<LocalSticker>,
    onInsertEmoji: (String) -> Unit,
    onInsertSticker: (LocalSticker) -> Unit,
    onSwitchLanguage: () -> Unit,
    onSetSearchField: (TextFieldValue) -> Unit,
    onSetSearchPage: (KeyboardLayoutPage) -> Unit,
    onSetSearchShift: (ShiftState) -> Unit,
    onSetSkinToneTarget: (List<String>?) -> Unit,
    onSetSearchText: (String) -> Unit,
    onReplaceSearchSelection: (String, Int) -> Unit,
    onSearchBackspace: () -> Unit,
    onCloseSearch: () -> Unit
) {
    val kbColors = LocalTapwingKeyboardColors.current
    val view = LocalView.current
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .background(kbColors.boardBackground)
            .padding(top = 4.dp)
    ) {
        // Header: <- Emoji suchen
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .height(40.dp)
                .padding(horizontal = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            IconButton(
                onClick = {
                    if (prefs.hapticFeedback) view.performHapticFeedback(HapticFeedbackConstants.KEYBOARD_TAP)
                    onCloseSearch()
                },
                modifier = Modifier.size(34.dp)
            ) {
                Icon(
                    imageVector = Icons.AutoMirrored.Rounded.ArrowBack,
                    contentDescription = stringResource(R.string.cd_back),
                    tint = kbColors.keyText
                )
            }
            Text(
                text = stringResource(
                    if (activeTab == EmojiPanelTab.STICKERS) R.string.sticker_search_title
                    else R.string.emoji_search_title
                ),
                color = kbColors.keyText,
                fontSize = 15.sp,
                fontWeight = FontWeight.Medium,
                modifier = Modifier.weight(1f)
            )
        }

        // Rounded 2-row horizontally scrollable results card (#1E202B)
        Surface(
            shape = RoundedCornerShape(20.dp),
            color = if (kbColors.isDark && !kbColors.appleLiquidGlass) Color(0xFF1E202B) else kbColors.cardSurface,
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 10.dp, vertical = 4.dp)
                .height(104.dp)
        ) {
            if (activeTab == EmojiPanelTab.STICKERS) {
                if (stickerSearchResults.isEmpty()) {
                    Box(
                        modifier = Modifier.fillMaxWidth(),
                        contentAlignment = Alignment.Center
                    ) {
                        Text(
                            text = stringResource(R.string.sticker_no_results),
                            color = kbColors.keyHintText,
                            fontSize = 13.sp
                        )
                    }
                } else {
                    LazyHorizontalGrid(
                        rows = GridCells.Fixed(1),
                        contentPadding = PaddingValues(horizontal = 10.dp, vertical = 8.dp),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        items(stickerSearchResults, key = { "stk_sr_${it.id}" }) { sticker ->
                            StickerTileCard(
                                sticker = sticker,
                                isDe = isDe,
                                compact = true,
                                onClick = {
                                    if (prefs.hapticFeedback) view.performHapticFeedback(HapticFeedbackConstants.KEYBOARD_TAP)
                                    onInsertSticker(sticker)
                                }
                            )
                        }
                    }
                }
            } else if (searchResults.isEmpty()) {
                Box(
                    modifier = Modifier.fillMaxWidth(),
                    contentAlignment = Alignment.Center
                ) {
                    Text(
                        text = stringResource(R.string.emoji_no_results),
                        color = kbColors.keyHintText,
                        fontSize = 13.sp
                    )
                }
            } else {
                LazyHorizontalGrid(
                    rows = GridCells.Fixed(2),
                    contentPadding = PaddingValues(horizontal = 10.dp, vertical = 6.dp),
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalArrangement = Arrangement.spacedBy(2.dp),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    items(searchResults, key = { "sr_$it" }) { emoji ->
                        val variants = remember(emoji) { EmojiCatalog.skinToneVariantsFor(emoji) }
                        Box(
                            modifier = Modifier
                                .size(44.dp)
                                .clip(RoundedCornerShape(12.dp))
                                .combinedClickable(
                                    onClick = {
                                        if (prefs.hapticFeedback) view.performHapticFeedback(HapticFeedbackConstants.KEYBOARD_TAP)
                                        onInsertEmoji(emoji)
                                    },
                                    onLongClick = {
                                        if (variants.isNotEmpty()) {
                                            if (prefs.hapticFeedback) view.performHapticFeedback(HapticFeedbackConstants.LONG_PRESS)
                                            onSetSkinToneTarget(variants)
                                        }
                                    }
                                ),
                            contentAlignment = Alignment.Center
                        ) {
                            Text(text = emoji, fontSize = 28.sp)
                        }
                    }
                }
            }
        }

        val activeTones = skinTonePickerTarget
        if (activeTones != null && activeTones.isNotEmpty()) {
            SkinTonePickerBar(
                variants = activeTones,
                emojiScale = prefs.emojiScale,
                hapticEnabled = prefs.hapticFeedback,
                onPick = { variant ->
                    onInsertEmoji(variant)
                    onSetSkinToneTarget(null)
                },
                onDismiss = { onSetSkinToneTarget(null) }
            )
        }

        // Dark search input pill
        Surface(
            shape = RoundedCornerShape(22.dp),
            color = if (kbColors.isDark && !kbColors.appleLiquidGlass) Color(0xFF0E1016) else kbColors.cardAltSurface,
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 10.dp, vertical = 4.dp)
                .height(40.dp)
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 14.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Icon(
                    imageVector = Icons.Rounded.Search,
                    contentDescription = null,
                    tint = kbColors.keyHintText,
                    modifier = Modifier.size(18.dp)
                )
                Box(modifier = Modifier.weight(1f), contentAlignment = Alignment.CenterStart) {
                    if (searchQuery.isEmpty()) {
                        Text(
                            text = stringResource(R.string.emoji_search_placeholder),
                            color = kbColors.keyHintText,
                            fontSize = 14.sp,
                            maxLines = 1
                        )
                    }
                    BasicTextField(
                        value = searchField,
                        onValueChange = { next ->
                            if (next.text.length <= MAX_EMOJI_QUERY_LENGTH) {
                                onSetSearchField(next)
                                onSetSkinToneTarget(null)
                            }
                        },
                        singleLine = true,
                        keyboardOptions = KeyboardOptions(showKeyboardOnFocus = false),
                        textStyle = TextStyle(color = kbColors.keyText, fontSize = 15.sp),
                        cursorBrush = SolidColor(kbColors.actionSurface),
                        modifier = Modifier.fillMaxWidth()
                    )
                }
                if (searchQuery.isNotEmpty()) {
                    Box(
                        modifier = Modifier
                            .size(24.dp)
                            .clip(CircleShape)
                            .clickable {
                                if (prefs.hapticFeedback) view.performHapticFeedback(HapticFeedbackConstants.KEYBOARD_TAP)
                                onSetSearchText("")
                            },
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Close,
                            contentDescription = stringResource(R.string.cd_close),
                            tint = kbColors.keyHintText,
                            modifier = Modifier.size(16.dp)
                        )
                    }
                }
            }
        }

        // Embedded QWERTZ/QWERTY search keyboard
        val searchGridPrefs = remember(prefs) {
            prefs.copy(showNumberRow = false, oneHandedMode = OneHandedMode.OFF, glideTypingEnabled = false)
        }
        KeyboardGrid(
            prefs = searchGridPrefs,
            layoutPage = searchPage,
            shiftState = searchShift,
            imeActionLabel = KeyActionLabel.SEARCH,
            onKeyPress = { key, output ->
                when (key.type) {
                    KeyActionType.SHIFT -> {
                        val res = resolveShiftTap(
                            currentState = searchShift,
                            activatedByAutoCap = false,
                            lastManualTapUptimeMs = lastShiftTapMsHolder[0],
                            nowUptimeMs = android.os.SystemClock.uptimeMillis()
                        )
                        onSetSearchShift(res.nextState)
                        lastShiftTapMsHolder[0] = res.lastManualTapUptimeMs
                    }
                    KeyActionType.BACKSPACE -> onSearchBackspace()
                    KeyActionType.SYMBOLS_TOGGLE -> onSetSearchPage(
                        if (searchPage == KeyboardLayoutPage.LETTERS) {
                            KeyboardLayoutPage.SYMBOLS
                        } else KeyboardLayoutPage.LETTERS
                    )
                    KeyActionType.SYMBOLS_EXT_TOGGLE -> onSetSearchPage(
                        if (searchPage == KeyboardLayoutPage.SYMBOLS_EXT) {
                            KeyboardLayoutPage.SYMBOLS
                        } else KeyboardLayoutPage.SYMBOLS_EXT
                    )
                    KeyActionType.NUMPAD_TOGGLE -> onSetSearchPage(
                        if (searchPage == KeyboardLayoutPage.NUMPAD) {
                            KeyboardLayoutPage.SYMBOLS
                        } else KeyboardLayoutPage.NUMPAD
                    )
                    KeyActionType.LANGUAGE_SWITCH -> onSwitchLanguage()
                    KeyActionType.ENTER -> {
                        searchResults.firstOrNull()?.let { onInsertEmoji(it) }
                    }
                    KeyActionType.SPACE -> onReplaceSearchSelection(" ", searchField.selection.min)
                    KeyActionType.EMOJI_PANEL -> onCloseSearch()
                    KeyActionType.CHAR, KeyActionType.COMMA, KeyActionType.PERIOD -> {
                        onReplaceSearchSelection(output, searchField.selection.min)
                        if (searchShift == ShiftState.ONCE) onSetSearchShift(ShiftState.OFF)
                    }
                }
            },
            onSwipeWord = { _, _ -> },
            onCursorMove = { dx, _ ->
                if (dx != 0 && searchField.text.isNotEmpty()) {
                    val cur = searchField.selection.end.coerceIn(0, searchField.text.length)
                    val target = runCatching {
                        Character.offsetByCodePoints(searchField.text, cur, dx)
                    }.getOrElse {
                        if (dx > 0) searchField.text.length else 0
                    }.coerceIn(0, searchField.text.length)
                    onSetSearchField(searchField.copy(selection = TextRange(target)))
                }
            },
            onDeletePreviousWord = {
                val start = trailingEmojiSearchWord.find(searchField.text.take(searchField.selection.min))?.range?.first
                if (start == null) onSearchBackspace() else onReplaceSearchSelection("", start)
            },
            onSwitchLanguage = onSwitchLanguage,
            onToggleOneHandedSide = {},
            onExitOneHanded = {}
        )
    }
}
