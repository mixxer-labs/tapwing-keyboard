// SPDX-License-Identifier: MIT

package com.tapwing.keyboard.ui.keyboard

import android.view.HapticFeedbackConstants
import androidx.compose.animation.animateColorAsState
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.grid.LazyGridState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.selected as semSelected
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.tapwing.keyboard.R
import com.tapwing.keyboard.data.TapwingPrefs
import com.tapwing.keyboard.emoji.KaomojiCatalog
import com.tapwing.keyboard.emoji.LocalSticker
import com.tapwing.keyboard.emoji.StickerPackCategory
import com.tapwing.keyboard.ui.theme.LocalTapwingKeyboardColors
import com.tapwing.keyboard.ui.theme.TapwingMotion
import kotlinx.coroutines.launch

@Composable
internal fun EmojiPanelHeaderBar(
    prefs: TapwingPrefs,
    isDe: Boolean,
    activeTab: EmojiPanelTab,
    activeCategoryId: String,
    gridModel: ContinuousEmojiGridModel,
    emojiGridState: LazyGridState,
    selectedStickerPack: StickerPackCategory?,
    customStickers: List<LocalSticker>,
    selectedKaomojiCatId: String,
    onOpenSearch: () -> Unit,
    onBack: () -> Unit,
    onSelectStickerPack: (StickerPackCategory?) -> Unit,
    onSelectKaomojiCat: (String) -> Unit,
    onSetSkinToneTarget: (List<String>?) -> Unit
) {
    val kbColors = LocalTapwingKeyboardColors.current
    val view = LocalView.current
    val scope = rememberCoroutineScope()
    when (activeTab) {
        EmojiPanelTab.EMOJI -> {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(46.dp)
                    .padding(horizontal = 6.dp, vertical = 4.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                IconButton(onClick = onBack, modifier = Modifier.size(34.dp)) {
                    Icon(
                        imageVector = Icons.AutoMirrored.Rounded.ArrowBack,
                        contentDescription = stringResource(R.string.cd_back),
                        tint = kbColors.keyText
                    )
                }

                // Compact "Suchen" stadium pill (#1C1D26)
                Surface(
                    shape = RoundedCornerShape(18.dp),
                    color = if (kbColors.isDark && !kbColors.appleLiquidGlass) Color(0xFF1C1D26) else kbColors.cardSurface,
                    modifier = Modifier
                        .height(34.dp)
                        .clip(RoundedCornerShape(18.dp))
                        .clickable(role = Role.Button) {
                            if (prefs.hapticFeedback) view.performHapticFeedback(HapticFeedbackConstants.KEYBOARD_TAP)
                            onOpenSearch()
                        }
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 12.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(5.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Search,
                            contentDescription = null,
                            tint = kbColors.keyHintText,
                            modifier = Modifier.size(16.dp)
                        )
                        Text(
                            text = stringResource(R.string.emoji_search_button),
                            color = kbColors.keyHintText,
                            fontSize = 13.sp,
                            fontWeight = FontWeight.Medium,
                            maxLines = 1
                        )
                    }
                }

                // Horizontal category icon strip with bright circular active indicator + subtle right scroll fade
                val stripBg = kbColors.boardBackground
                Row(
                    modifier = Modifier
                        .weight(1f)
                        .drawWithContent {
                            drawContent()
                            val fadeWidth = 20.dp.toPx()
                            drawRect(
                                brush = Brush.horizontalGradient(
                                    colors = listOf(Color.Transparent, stripBg),
                                    startX = (size.width - fadeWidth).coerceAtLeast(0f),
                                    endX = size.width
                                )
                            )
                        }
                        .horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(2.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    gridModel.categoryIds.forEach { catId ->
                        val selected = catId == activeCategoryId
                        val tabTitle = categoryDisplayName(catId)
                        val circleBg by animateColorAsState(
                            targetValue = if (selected) kbColors.actionSurface else Color.Transparent,
                            animationSpec = TapwingMotion.default(),
                            label = "emojiCatCircle"
                        )
                        Box(
                            modifier = Modifier
                                .size(34.dp)
                                .clip(CircleShape)
                                .background(circleBg)
                                .semantics(mergeDescendants = true) {
                                    role = Role.Tab
                                    contentDescription = tabTitle
                                    semSelected = selected
                                }
                                .clickable(onClickLabel = tabTitle) {
                                    if (prefs.hapticFeedback) view.performHapticFeedback(HapticFeedbackConstants.KEYBOARD_TAP)
                                    onSetSkinToneTarget(null)
                                    val targetIndex = gridModel.categoryHeaderIndex[catId] ?: 0
                                    scope.launch {
                                        emojiGridState.scrollToItem(targetIndex)
                                    }
                                },
                            contentAlignment = Alignment.Center
                        ) {
                            Icon(
                                imageVector = emojiCategoryIcon(catId),
                                contentDescription = null,
                                tint = if (selected) kbColors.actionText else kbColors.keyHintText,
                                modifier = Modifier.size(19.dp)
                            )
                        }
                    }
                }
            }
        }

        EmojiPanelTab.STICKERS -> {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(46.dp)
                    .padding(horizontal = 6.dp, vertical = 4.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                IconButton(onClick = onBack, modifier = Modifier.size(34.dp)) {
                    Icon(
                        imageVector = Icons.AutoMirrored.Rounded.ArrowBack,
                        contentDescription = stringResource(R.string.cd_back),
                        tint = kbColors.keyText
                    )
                }
                Surface(
                    shape = RoundedCornerShape(18.dp),
                    color = if (kbColors.isDark && !kbColors.appleLiquidGlass) Color(0xFF1C1D26) else kbColors.cardSurface,
                    modifier = Modifier
                        .height(34.dp)
                        .clip(RoundedCornerShape(18.dp))
                        .clickable(role = Role.Button) {
                            if (prefs.hapticFeedback) view.performHapticFeedback(HapticFeedbackConstants.KEYBOARD_TAP)
                            onOpenSearch()
                        }
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 12.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(5.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Search,
                            contentDescription = null,
                            tint = kbColors.keyHintText,
                            modifier = Modifier.size(16.dp)
                        )
                        Text(
                            text = stringResource(R.string.emoji_search_button),
                            color = kbColors.keyHintText,
                            fontSize = 13.sp,
                            fontWeight = FontWeight.Medium,
                            maxLines = 1
                        )
                    }
                }
                Row(
                    modifier = Modifier
                        .weight(1f)
                        .horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    val allSelected = selectedStickerPack == null
                    Surface(
                        shape = RoundedCornerShape(18.dp),
                        color = if (allSelected) kbColors.actionSurface else Color.Transparent,
                        modifier = Modifier
                            .clip(RoundedCornerShape(18.dp))
                            .clickable(role = Role.Tab) {
                                if (prefs.hapticFeedback) view.performHapticFeedback(HapticFeedbackConstants.KEYBOARD_TAP)
                                onSelectStickerPack(null)
                            }
                    ) {
                        Text(
                            text = stringResource(R.string.sticker_pack_all),
                            color = if (allSelected) kbColors.actionText else kbColors.keyHintText,
                            fontSize = 13.sp,
                            fontWeight = if (allSelected) FontWeight.SemiBold else FontWeight.Medium,
                            modifier = Modifier.padding(horizontal = 11.dp, vertical = 6.dp)
                        )
                    }
                    StickerPackCategory.entries.forEach { pack ->
                        if (pack == StickerPackCategory.CUSTOM && customStickers.isEmpty()) return@forEach
                        val selected = selectedStickerPack == pack
                        Surface(
                            shape = RoundedCornerShape(18.dp),
                            color = if (selected) kbColors.actionSurface else Color.Transparent,
                            modifier = Modifier
                                .clip(RoundedCornerShape(18.dp))
                                .clickable(role = Role.Tab) {
                                    if (prefs.hapticFeedback) view.performHapticFeedback(HapticFeedbackConstants.KEYBOARD_TAP)
                                    onSelectStickerPack(pack)
                                }
                        ) {
                            Text(
                                text = if (isDe) pack.titleDe else pack.titleEn,
                                color = if (selected) kbColors.actionText else kbColors.keyHintText,
                                fontSize = 13.sp,
                                fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Medium,
                                maxLines = 1,
                                modifier = Modifier.padding(horizontal = 11.dp, vertical = 6.dp)
                            )
                        }
                    }
                }
            }
        }

        EmojiPanelTab.KAOMOJI -> {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(46.dp)
                    .padding(horizontal = 6.dp, vertical = 4.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                IconButton(onClick = onBack, modifier = Modifier.size(34.dp)) {
                    Icon(
                        imageVector = Icons.AutoMirrored.Rounded.ArrowBack,
                        contentDescription = stringResource(R.string.cd_back),
                        tint = kbColors.keyText
                    )
                }
                Row(
                    modifier = Modifier
                        .weight(1f)
                        .horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    KaomojiCatalog.categories.forEach { cat ->
                        val selected = cat.id == selectedKaomojiCatId
                        val label = if (isDe) cat.titleDe else cat.titleEn
                        Surface(
                            shape = RoundedCornerShape(18.dp),
                            color = if (selected) kbColors.actionSurface else Color.Transparent,
                            modifier = Modifier
                                .clip(RoundedCornerShape(18.dp))
                                .clickable(role = Role.Tab) {
                                    if (prefs.hapticFeedback) view.performHapticFeedback(HapticFeedbackConstants.KEYBOARD_TAP)
                                    onSelectKaomojiCat(cat.id)
                                }
                        ) {
                            Text(
                                text = label,
                                color = if (selected) kbColors.actionText else kbColors.keyHintText,
                                fontSize = 13.sp,
                                fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Medium,
                                maxLines = 1,
                                modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp)
                            )
                        }
                    }
                }
            }
        }

        EmojiPanelTab.COMBOS, EmojiPanelTab.SYMBOLS -> {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(46.dp)
                    .padding(horizontal = 6.dp, vertical = 4.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                IconButton(onClick = onBack, modifier = Modifier.size(34.dp)) {
                    Icon(
                        imageVector = Icons.AutoMirrored.Rounded.ArrowBack,
                        contentDescription = stringResource(R.string.cd_back),
                        tint = kbColors.keyText
                    )
                }
                Text(
                    text = if (activeTab == EmojiPanelTab.COMBOS) {
                        stringResource(R.string.emoji_tab_combos)
                    } else {
                        stringResource(R.string.emoji_tab_symbols)
                    },
                    color = kbColors.keyText,
                    fontSize = 14.sp,
                    fontWeight = FontWeight.SemiBold
                )
            }
        }
    }

}
