// SPDX-License-Identifier: MIT

package com.tapwing.keyboard.ui.keyboard

import android.view.HapticFeedbackConstants
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.Backspace
import androidx.compose.material.icons.outlined.SentimentSatisfied
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.tapwing.keyboard.R
import com.tapwing.keyboard.data.KeyboardLocales
import com.tapwing.keyboard.data.TapwingPrefs
import com.tapwing.keyboard.emoji.CustomStickerStore
import com.tapwing.keyboard.emoji.KaomojiCatalog
import com.tapwing.keyboard.emoji.LocalSticker
import com.tapwing.keyboard.emoji.StickerCatalog
import com.tapwing.keyboard.emoji.StickerPackCategory
import com.tapwing.keyboard.ui.theme.LocalTapwingKeyboardColors
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext


@OptIn(ExperimentalFoundationApi::class)
@Composable
fun EmojiPanel(
    prefs: TapwingPrefs,
    recentEmojis: List<String> = emptyList(),
    emojiSkinTones: Map<String, String> = emptyMap(),
    panelHeight: Dp = 270.dp,
    onBack: () -> Unit,
    onInsertEmoji: (String) -> Unit,
    onInsertSticker: (LocalSticker) -> Unit = {},
    onBackspace: () -> Unit,
    onSwitchLanguage: () -> Unit = {}
) {
    val context = LocalContext.current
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

    var activeTab by remember { mutableStateOf(EmojiPanelTab.EMOJI) }
    var selectedStickerPack by remember { mutableStateOf<StickerPackCategory?>(null) }
    val customStickers by produceState<List<LocalSticker>>(initialValue = emptyList(), key1 = context) {
        value = withContext(Dispatchers.IO) { CustomStickerStore.listCustomStickers(context) }
    }
    var searchMode by remember { mutableStateOf(false) }
    var searchField by remember { mutableStateOf(TextFieldValue("")) }
    val searchQuery = searchField.text
    var searchPage by remember { mutableStateOf(KeyboardLayoutPage.LETTERS) }
    var searchShift by remember { mutableStateOf(ShiftState.OFF) }
    val lastShiftTapMsHolder = remember { longArrayOf(0L) }
    var skinTonePickerTarget by remember { mutableStateOf<List<String>?>(null) }
    var selectedKaomojiCatId by remember { mutableStateOf(KaomojiCatalog.categories.first().id) }

    val gridModel = remember(recentEmojis) { buildEmojiGridItems(recentEmojis) }
    val emojiGridState = rememberLazyGridState(
        initialFirstVisibleItemIndex = if (recentEmojis.isNotEmpty()) 0 else (gridModel.categoryHeaderIndex["smileys"] ?: 0)
    )
    val activeCategoryId by remember(gridModel) {
        derivedStateOf {
            resolveActiveCategoryForScrollIndex(emojiGridState.firstVisibleItemIndex, gridModel)
        }
    }

    fun setSearchText(text: String) {
        val clipped = text.take(MAX_EMOJI_QUERY_LENGTH)
        searchField = TextFieldValue(clipped, TextRange(clipped.length))
        skinTonePickerTarget = null
    }

    fun replaceSearchSelection(text: String, start: Int = searchField.selection.min) {
        val safeStart = start.coerceIn(0, searchField.text.length)
        val safeEnd = searchField.selection.max.coerceIn(safeStart, searchField.text.length)
        val result = searchField.text.replaceRange(safeStart, safeEnd, text)
        if (result.length <= MAX_EMOJI_QUERY_LENGTH) {
            searchField = TextFieldValue(result, TextRange(safeStart + text.length))
            skinTonePickerTarget = null
        }
    }

    fun searchBackspace() {
        val cursor = searchField.selection.min.coerceIn(0, searchField.text.length)
        val from = if (searchField.selection.collapsed && cursor > 0) {
            runCatching { searchField.text.offsetByCodePoints(cursor, -1) }.getOrDefault(cursor - 1)
        } else cursor
        replaceSearchSelection("", from)
    }

    val activeLocales = remember(prefs) {
        (listOf(prefs.activeLocale) + prefs.enabledLocales).distinct()
    }
    val searchResults = remember(searchQuery, recentEmojis, emojiSkinTones, activeLocales) {
        emojiSearchResults(searchQuery, recentEmojis, emojiSkinTones, activeLocales)
    }
    val stickerSearchResults = remember(searchQuery, customStickers) {
        StickerCatalog.search(searchQuery, customStickers, packFilter = null)
    }
    val browseStickers = remember(customStickers, selectedStickerPack) {
        StickerCatalog.search("", customStickers, packFilter = selectedStickerPack)
    }
    val currentOnBackspace by rememberUpdatedState(onBackspace)
    val currentHaptic by rememberUpdatedState(prefs.hapticFeedback)

    if (searchMode) {
        EmojiPanelSearchView(
            prefs = prefs,
            isDe = isDe,
            activeTab = activeTab,
            searchField = searchField,
            searchQuery = searchQuery,
            searchPage = searchPage,
            searchShift = searchShift,
            lastShiftTapMsHolder = lastShiftTapMsHolder,
            skinTonePickerTarget = skinTonePickerTarget,
            searchResults = searchResults,
            stickerSearchResults = stickerSearchResults,
            onInsertEmoji = onInsertEmoji,
            onInsertSticker = onInsertSticker,
            onSwitchLanguage = onSwitchLanguage,
            onSetSearchField = { searchField = it },
            onSetSearchPage = { searchPage = it },
            onSetSearchShift = { searchShift = it },
            onSetSkinToneTarget = { skinTonePickerTarget = it },
            onSetSearchText = ::setSearchText,
            onReplaceSearchSelection = { text, start -> replaceSearchSelection(text, start) },
            onSearchBackspace = ::searchBackspace,
            onCloseSearch = { searchMode = false }
        )
        return
    }
    // Main Browse View (video 00:12–00:23)
    val effectivePanelHeight = panelHeight.coerceAtLeast(288.dp)
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .height(effectivePanelHeight)
            .background(kbColors.emojiPanelBackground)
    ) {
        // Top Header Bar
        EmojiPanelHeaderBar(
            prefs = prefs,
            isDe = isDe,
            activeTab = activeTab,
            activeCategoryId = activeCategoryId,
            gridModel = gridModel,
            emojiGridState = emojiGridState,
            selectedStickerPack = selectedStickerPack,
            customStickers = customStickers,
            selectedKaomojiCatId = selectedKaomojiCatId,
            onOpenSearch = { searchMode = true },
            onBack = onBack,
            onSelectStickerPack = { selectedStickerPack = it },
            onSelectKaomojiCat = { selectedKaomojiCatId = it },
            onSetSkinToneTarget = { skinTonePickerTarget = it }
        )

        // Inline skin-tone selector popup bar
        val activeTones = skinTonePickerTarget
        if (activeTab == EmojiPanelTab.EMOJI && activeTones != null && activeTones.isNotEmpty()) {
            SkinTonePickerBar(
                variants = activeTones,
                emojiScale = prefs.emojiScale,
                hapticEnabled = prefs.hapticFeedback,
                onPick = { variant ->
                    onInsertEmoji(variant)
                    skinTonePickerTarget = null
                },
                onDismiss = { skinTonePickerTarget = null }
            )
        }

        // Main Content Area
        EmojiPanelTabContent(
            prefs = prefs,
            emojiSkinTones = emojiSkinTones,
            isDe = isDe,
            activeTab = activeTab,
            selectedKaomojiCatId = selectedKaomojiCatId,
            gridModel = gridModel,
            emojiGridState = emojiGridState,
            browseStickers = browseStickers,
            onInsertEmoji = onInsertEmoji,
            onInsertSticker = onInsertSticker,
            onSetSkinToneTarget = { skinTonePickerTarget = it }
        )

        // Bottom Mode Switcher Bar: ABC | [Emoji] [:-)] [✨] [★] | Backspace
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .height(48.dp)
                .background(kbColors.boardBackground)
                .padding(horizontal = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            // ABC return to keyboard
            Box(
                modifier = Modifier
                    .height(34.dp)
                    .clip(RoundedCornerShape(17.dp))
                    .clickable(role = Role.Button, onClickLabel = stringResource(R.string.cd_back)) {
                        if (prefs.hapticFeedback) view.performHapticFeedback(HapticFeedbackConstants.KEYBOARD_TAP)
                        onBack()
                    }
                    .padding(horizontal = 12.dp),
                contentAlignment = Alignment.Center
            ) {
                Text(
                    text = "ABC",
                    color = kbColors.keyText,
                    fontSize = 14.sp,
                    fontWeight = FontWeight.SemiBold
                )
            }

            // Center Mode Selector Pills
            Row(
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                ModePillButton(
                    selected = activeTab == EmojiPanelTab.EMOJI,
                    contentDescription = stringResource(R.string.qb_title_emoji),
                    onClick = {
                        if (prefs.hapticFeedback) view.performHapticFeedback(HapticFeedbackConstants.KEYBOARD_TAP)
                        activeTab = EmojiPanelTab.EMOJI
                    }
                ) { tint ->
                    Icon(
                        imageVector = Icons.Outlined.SentimentSatisfied,
                        contentDescription = null,
                        tint = tint,
                        modifier = Modifier.size(20.dp)
                    )
                }

                ModePillButton(
                    selected = activeTab == EmojiPanelTab.STICKERS,
                    contentDescription = stringResource(R.string.sticker_tab_label),
                    onClick = {
                        if (prefs.hapticFeedback) view.performHapticFeedback(HapticFeedbackConstants.KEYBOARD_TAP)
                        activeTab = EmojiPanelTab.STICKERS
                    }
                ) { tint ->
                    Text(
                        text = stringResource(R.string.emoji_tab_reactions_short),
                        color = tint,
                        fontSize = 11.sp,
                        fontWeight = FontWeight.Bold,
                        maxLines = 1
                    )
                }

                ModePillButton(
                    selected = activeTab == EmojiPanelTab.KAOMOJI,
                    contentDescription = stringResource(R.string.emoji_tab_kaomoji),
                    onClick = {
                        if (prefs.hapticFeedback) view.performHapticFeedback(HapticFeedbackConstants.KEYBOARD_TAP)
                        activeTab = EmojiPanelTab.KAOMOJI
                    }
                ) { tint ->
                    Text(
                        text = ":-)",
                        color = tint,
                        fontSize = 13.5.sp,
                        fontWeight = FontWeight.Bold
                    )
                }

                ModePillButton(
                    selected = activeTab == EmojiPanelTab.COMBOS,
                    contentDescription = stringResource(R.string.emoji_tab_combos),
                    onClick = {
                        if (prefs.hapticFeedback) view.performHapticFeedback(HapticFeedbackConstants.KEYBOARD_TAP)
                        activeTab = EmojiPanelTab.COMBOS
                    }
                ) { tint ->
                    Icon(
                        imageVector = Icons.Rounded.AutoAwesome,
                        contentDescription = null,
                        tint = tint,
                        modifier = Modifier.size(19.dp)
                    )
                }

                ModePillButton(
                    selected = activeTab == EmojiPanelTab.SYMBOLS,
                    contentDescription = stringResource(R.string.emoji_tab_symbols),
                    onClick = {
                        if (prefs.hapticFeedback) view.performHapticFeedback(HapticFeedbackConstants.KEYBOARD_TAP)
                        activeTab = EmojiPanelTab.SYMBOLS
                    }
                ) { tint ->
                    Text(
                        text = "★",
                        color = tint,
                        fontSize = 16.sp,
                        fontWeight = FontWeight.Medium
                    )
                }
            }

            // Hold-to-repeat Backspace
            val backspaceCd = stringResource(R.string.cd_backspace)
            Box(
                modifier = Modifier
                    .size(40.dp)
                    .clip(CircleShape)
                    .semantics(mergeDescendants = true) {
                        role = Role.Button
                        contentDescription = backspaceCd
                        onClick(label = backspaceCd) {
                            if (currentHaptic) view.performHapticFeedback(HapticFeedbackConstants.KEYBOARD_TAP)
                            currentOnBackspace()
                            true
                        }
                    }
                    .pointerInput(Unit) {
                        awaitEachGesture {
                            val down = awaitFirstDown(requireUnconsumed = false)
                            val pid = down.id
                            if (currentHaptic) view.performHapticFeedback(HapticFeedbackConstants.KEYBOARD_TAP)
                            currentOnBackspace()
                            val repeatJob = scope.launch {
                                delay(320L)
                                while (true) {
                                    currentOnBackspace()
                                    if (currentHaptic) view.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK)
                                    delay(55L)
                                }
                            }
                            try {
                                while (true) {
                                    val event = awaitPointerEvent()
                                    val change = event.changes.firstOrNull { it.id == pid } ?: break
                                    if (!change.pressed) break
                                }
                            } finally {
                                repeatJob.cancel()
                            }
                        }
                    },
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    imageVector = Icons.AutoMirrored.Outlined.Backspace,
                    contentDescription = backspaceCd,
                    tint = kbColors.keyText,
                    modifier = Modifier.size(21.dp)
                )
            }
        }
    }
}
