// SPDX-License-Identifier: MIT

package com.tapwing.keyboard.ui.keyboard

import android.view.HapticFeedbackConstants
import androidx.compose.animation.animateColorAsState
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.KeyboardArrowRight
import androidx.compose.material.icons.automirrored.rounded.Undo
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.ContentPaste
import androidx.compose.material.icons.rounded.Description
import androidx.compose.material.icons.rounded.Edit
import androidx.compose.material.icons.rounded.EmojiEmotions
import androidx.compose.material.icons.rounded.Height
import androidx.compose.material.icons.rounded.Language
import androidx.compose.material.icons.rounded.Mic
import androidx.compose.material.icons.rounded.OpenWith
import androidx.compose.material.icons.rounded.PhoneAndroid
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material.icons.rounded.Smartphone
import androidx.compose.material.icons.rounded.Translate
import androidx.compose.material.icons.rounded.VisibilityOff
import androidx.compose.material3.Icon
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.ripple
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import kotlinx.coroutines.launch
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.tapwing.keyboard.R
import com.tapwing.keyboard.data.OneHandedMode
import com.tapwing.keyboard.data.QuickBarAction
import com.tapwing.keyboard.data.TapwingPrefs
import com.tapwing.keyboard.settings.springPressScale
import com.tapwing.keyboard.ui.theme.LocalTapwingKeyboardColors
import com.tapwing.keyboard.ui.theme.TapwingMotion

internal data class ToolTileSpec(
    val label: String,
    val icon: ImageVector,
    val active: Boolean = false,
    val quickBarAction: QuickBarAction? = null,
    val onClick: () -> Unit
)

internal fun filterToolsNotInQuickBar(
    items: List<ToolTileSpec>,
    pinnedActions: List<QuickBarAction>
): List<ToolTileSpec> {
    val pinned = pinnedActions.take(5).toSet()
    val filtered = items.filter { it.quickBarAction == null || it.quickBarAction !in pinned }
    return filtered.ifEmpty { items }
}

internal fun <T> partitionToolsIntoPages(items: List<T>, pageSize: Int = 8): List<List<T>> {
    if (items.isEmpty() || pageSize <= 0) return emptyList()
    val chunks = items.chunked(pageSize)
    if (chunks.size >= 2 && chunks.last().size <= 2) {
        // Merge tiny orphan trailing page (1–2 items) cleanly into the previous page when <= pageSize + 2
        val merged = ArrayList<List<T>>(chunks.size - 1)
        for (i in 0 until chunks.size - 2) merged += chunks[i]
        merged += (chunks[chunks.size - 2] + chunks.last())
        return merged
    }
    return chunks
}

/**
 * Material 3 Expressive Horizontally Paged 2-column stadium-pill Tools Hub:
 * - Top bar: Circular tonal Close (`✕`), pinned quick-bar icons evenly spaced, Mic button.
 * - Body: HorizontalPager with 2 pages of 2×4 stadium-pill tiles (#1F212B, leading icon + label + `>`).
 * - Footer: Centered page indicator dots (`● ○`) + end-aligned outlined capsule Edit (`✎`) pill.
 */
@Composable
fun ToolsHubPanel(
    prefs: TapwingPrefs,
    onClose: () -> Unit,
    onOpenCustomizeBar: () -> Unit,
    onQuickAction: (QuickBarAction) -> Unit = {},
    onOpenWritingTools: () -> Unit,
    onOpenTranslate: () -> Unit = {},
    onOpenClipboard: () -> Unit,
    onOpenSnippets: () -> Unit = {},
    onOpenResize: () -> Unit,
    onOpenTextEdit: () -> Unit,
    onStartVoice: () -> Unit,
    onOpenEmoji: () -> Unit,
    onCycleOneHanded: () -> Unit,
    onToggleIncognito: () -> Unit,
    onToggleAppleMode: () -> Unit,
    onOpenSettings: () -> Unit,
    onSwitchLanguage: () -> Unit,
    onEditorUndo: () -> Unit = {}
) {
    val kbColors = LocalTapwingKeyboardColors.current
    val view = LocalView.current
    val scope = rememberCoroutineScope()

    val oneHandedLabel = when (prefs.oneHandedMode) {
        OneHandedMode.OFF -> stringResource(R.string.qb_short_one_hand)
        OneHandedMode.RIGHT -> stringResource(R.string.qb_short_right)
        OneHandedMode.LEFT -> stringResource(R.string.qb_short_left)
    }

    val allItems = listOf(
        ToolTileSpec(stringResource(R.string.qb_short_translate), Icons.Rounded.Translate, quickBarAction = QuickBarAction.TRANSLATE, onClick = onOpenTranslate),
        ToolTileSpec(stringResource(R.string.qb_short_settings), Icons.Rounded.Settings, quickBarAction = QuickBarAction.SETTINGS, onClick = onOpenSettings),
        ToolTileSpec(oneHandedLabel, Icons.Rounded.PhoneAndroid, active = prefs.oneHandedMode != OneHandedMode.OFF, quickBarAction = QuickBarAction.ONE_HANDED, onClick = onCycleOneHanded),
        ToolTileSpec(stringResource(R.string.qb_short_text_edit), Icons.Rounded.OpenWith, quickBarAction = QuickBarAction.TEXT_EDIT, onClick = onOpenTextEdit),
        ToolTileSpec(stringResource(R.string.qb_short_writing), Icons.Rounded.AutoAwesome, quickBarAction = QuickBarAction.WRITING_TOOLS, onClick = onOpenWritingTools),
        ToolTileSpec(stringResource(R.string.qb_short_clipboard), Icons.Rounded.ContentPaste, quickBarAction = QuickBarAction.CLIPBOARD, onClick = onOpenClipboard),
        ToolTileSpec(stringResource(R.string.qb_short_resize), Icons.Rounded.Height, quickBarAction = QuickBarAction.RESIZE, onClick = onOpenResize),
        ToolTileSpec(stringResource(R.string.qb_short_incognito), Icons.Rounded.VisibilityOff, active = prefs.incognitoMode, quickBarAction = QuickBarAction.INCOGNITO, onClick = onToggleIncognito),
        ToolTileSpec(stringResource(R.string.qb_short_snippets), Icons.Rounded.Description, quickBarAction = QuickBarAction.SNIPPETS, onClick = onOpenSnippets),
        ToolTileSpec(stringResource(R.string.tools_short_voice), Icons.Rounded.Mic, onClick = onStartVoice),
        ToolTileSpec("Emoji", Icons.Rounded.EmojiEmotions, quickBarAction = QuickBarAction.EMOJI, onClick = onOpenEmoji),
        ToolTileSpec(stringResource(R.string.qb_short_glass), Icons.Rounded.Smartphone, active = prefs.appleModeEnabled, quickBarAction = QuickBarAction.APPLE_MODE, onClick = onToggleAppleMode),
        ToolTileSpec(stringResource(R.string.tools_short_lang, prefs.activeLocale.uppercase()), Icons.Rounded.Language, quickBarAction = QuickBarAction.LANGUAGE, onClick = onSwitchLanguage),
        ToolTileSpec(stringResource(R.string.btn_undo), Icons.AutoMirrored.Rounded.Undo, quickBarAction = QuickBarAction.UNDO, onClick = onEditorUndo)
    )
    val items = remember(allItems, prefs.quickBarActions) {
        filterToolsNotInQuickBar(allItems, prefs.quickBarActions)
    }
    val pages = remember(items) { partitionToolsIntoPages(items, pageSize = 8) }
    val pagerState = rememberPagerState(pageCount = { pages.size.coerceAtLeast(1) })

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .fillMaxHeight()
    ) {
        // Top toolbar: Circular tonal Close (✕) | pinned quick-bar icons | Mic
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .height(44.dp)
                .padding(horizontal = 6.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            val closeInteraction = remember { MutableInteractionSource() }
            Surface(
                shape = CircleShape,
                color = kbColors.modifierSurface,
                modifier = Modifier
                    .size(34.dp)
                    .springPressScale(closeInteraction, pressedScale = 0.90f)
                    .clip(CircleShape)
                    .clickable(
                        interactionSource = closeInteraction,
                        indication = ripple(bounded = true)
                    ) {
                        if (prefs.hapticFeedback) view.performHapticFeedback(HapticFeedbackConstants.KEYBOARD_TAP)
                        onClose()
                    }
            ) {
                Box(contentAlignment = Alignment.Center) {
                    Icon(
                        imageVector = Icons.Rounded.Close,
                        contentDescription = stringResource(R.string.cd_back),
                        tint = kbColors.modifierText,
                        modifier = Modifier.size(19.dp)
                    )
                }
            }

            Row(
                modifier = Modifier.weight(1f),
                horizontalArrangement = Arrangement.SpaceEvenly,
                verticalAlignment = Alignment.CenterVertically
            ) {
                prefs.quickBarActions.take(5).forEach { action ->
                    val highlighted = action.isHighlighted(prefs)
                    val interaction = remember { MutableInteractionSource() }
                    Box(
                        modifier = Modifier
                            .size(38.dp)
                            .springPressScale(interaction, pressedScale = 0.90f)
                            .clip(CircleShape)
                            .background(
                                if (highlighted) kbColors.actionSurface.copy(alpha = 0.24f) else Color.Transparent
                            )
                            .clickable(
                                interactionSource = interaction,
                                indication = ripple(bounded = true)
                            ) {
                                if (prefs.hapticFeedback) view.performHapticFeedback(HapticFeedbackConstants.KEYBOARD_TAP)
                                onQuickAction(action)
                            },
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(
                            imageVector = action.icon(),
                            contentDescription = action.title(),
                            tint = if (highlighted) kbColors.actionSurface else kbColors.modifierText,
                            modifier = Modifier.size(20.dp)
                        )
                    }
                }
            }

            val micInteraction = remember { MutableInteractionSource() }
            Box(
                modifier = Modifier
                    .size(38.dp)
                    .springPressScale(micInteraction, pressedScale = 0.90f)
                    .clip(CircleShape)
                    .clickable(
                        interactionSource = micInteraction,
                        indication = ripple(bounded = true)
                    ) {
                        if (prefs.hapticFeedback) view.performHapticFeedback(HapticFeedbackConstants.KEYBOARD_TAP)
                        onStartVoice()
                    },
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    imageVector = Icons.Rounded.Mic,
                    contentDescription = stringResource(R.string.cd_voice_mic),
                    tint = kbColors.modifierText,
                    modifier = Modifier.size(21.dp)
                )
            }
        }

        // Horizontally paged 2-column × 4-row stadium-pill grid
        HorizontalPager(
            state = pagerState,
            modifier = Modifier
                .fillMaxWidth()
                .weight(1f)
        ) { pageIndex ->
            val pageTiles = pages.getOrElse(pageIndex) { emptyList() }
            LazyVerticalGrid(
                columns = GridCells.Fixed(2),
                contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                modifier = Modifier.fillMaxSize()
            ) {
                items(pageTiles) { tile ->
                    val interactionSource = remember { MutableInteractionSource() }
                    val tileBg by animateColorAsState(
                        targetValue = if (tile.active) kbColors.actionSurface.copy(alpha = 0.24f) else kbColors.toolsTileSurface,
                        animationSpec = TapwingMotion.fastEffects(),
                        label = "toolPillBg"
                    )
                    Surface(
                        shape = RoundedCornerShape(percent = 50),
                        color = tileBg,
                        border = if (tile.active) BorderStroke(1.dp, kbColors.actionSurface.copy(alpha = 0.8f)) else null,
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(48.dp)
                            .springPressScale(interactionSource, pressedScale = 0.96f)
                            .clip(RoundedCornerShape(percent = 50))
                            .clickable(
                                interactionSource = interactionSource,
                                indication = ripple()
                            ) {
                                if (prefs.hapticFeedback) view.performHapticFeedback(HapticFeedbackConstants.KEYBOARD_TAP)
                                tile.onClick()
                            }
                    ) {
                        Row(
                            modifier = Modifier
                                .fillMaxSize()
                                .padding(horizontal = 14.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            Icon(
                                imageVector = tile.icon,
                                contentDescription = null,
                                tint = if (tile.active) kbColors.actionSurface else kbColors.keyText,
                                modifier = Modifier.size(20.dp)
                            )
                            Text(
                                text = tile.label,
                                color = kbColors.keyText,
                                fontSize = 13.5.sp,
                                fontWeight = FontWeight.Medium,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.weight(1f)
                            )
                            Icon(
                                imageVector = Icons.AutoMirrored.Rounded.KeyboardArrowRight,
                                contentDescription = null,
                                tint = kbColors.keyHintText,
                                modifier = Modifier.size(18.dp)
                            )
                        }
                    }
                }
            }
        }

        // Footer: Centered page dots (● ○) + end-aligned outlined capsule Edit pill (✎)
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(44.dp)
                .padding(horizontal = 14.dp, vertical = 4.dp)
        ) {
            if (pages.size > 1) {
                Row(
                    modifier = Modifier.align(Alignment.Center),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    pages.indices.forEach { idx ->
                        val isCurrent = pagerState.currentPage == idx
                        Box(
                            modifier = Modifier
                                .size(if (isCurrent) 8.dp else 6.dp)
                                .clip(CircleShape)
                                .background(
                                    if (isCurrent) kbColors.actionSurface else kbColors.keyHintText.copy(alpha = 0.42f)
                                )
                                .clickable {
                                    if (prefs.hapticFeedback) view.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK)
                                    scope.launch { pagerState.animateScrollToPage(idx) }
                                }
                        )
                    }
                }
            }

            val editInteraction = remember { MutableInteractionSource() }
            Surface(
                shape = RoundedCornerShape(percent = 50),
                color = Color.Transparent,
                border = BorderStroke(1.dp, kbColors.keyHintText.copy(alpha = 0.45f)),
                modifier = Modifier
                    .align(Alignment.CenterEnd)
                    .width(52.dp)
                    .height(34.dp)
                    .springPressScale(editInteraction, pressedScale = 0.92f)
                    .clip(RoundedCornerShape(percent = 50))
                    .clickable(
                        interactionSource = editInteraction,
                        indication = ripple()
                    ) {
                        if (prefs.hapticFeedback) view.performHapticFeedback(HapticFeedbackConstants.KEYBOARD_TAP)
                        onOpenCustomizeBar()
                    }
            ) {
                Box(contentAlignment = Alignment.Center) {
                    Icon(
                        imageVector = Icons.Rounded.Edit,
                        contentDescription = stringResource(R.string.tools_edit_bar),
                        tint = kbColors.keyText,
                        modifier = Modifier.size(18.dp)
                    )
                }
            }
        }
    }
}
