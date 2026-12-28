// SPDX-License-Identifier: GPL-3.0-or-later

package com.tapwing.keyboard.ui.keyboard

import android.graphics.BitmapFactory
import android.view.HapticFeedbackConstants
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.spring
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyGridState
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.selected as semSelected
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.tapwing.keyboard.R
import com.tapwing.keyboard.data.TapwingPrefs
import com.tapwing.keyboard.emoji.EmojiCatalog
import com.tapwing.keyboard.emoji.KaomojiCatalog
import com.tapwing.keyboard.emoji.LocalSticker
import com.tapwing.keyboard.ui.theme.LocalTapwingKeyboardColors
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext


@OptIn(ExperimentalFoundationApi::class)
@Composable
internal fun ColumnScope.EmojiPanelTabContent(
    prefs: TapwingPrefs,
    emojiSkinTones: Map<String, String>,
    isDe: Boolean,
    activeTab: EmojiPanelTab,
    selectedKaomojiCatId: String,
    gridModel: ContinuousEmojiGridModel,
    emojiGridState: LazyGridState,
    browseStickers: List<LocalSticker>,
    onInsertEmoji: (String) -> Unit,
    onInsertSticker: (LocalSticker) -> Unit,
    onSetSkinToneTarget: (List<String>?) -> Unit
) {
    val kbColors = LocalTapwingKeyboardColors.current
    val view = LocalView.current
    when (activeTab) {
        EmojiPanelTab.EMOJI -> {
            LazyVerticalGrid(
                state = emojiGridState,
                columns = GridCells.Fixed(8),
                contentPadding = PaddingValues(horizontal = 8.dp, vertical = 4.dp),
                verticalArrangement = Arrangement.spacedBy(4.dp),
                horizontalArrangement = Arrangement.spacedBy(2.dp),
                modifier = Modifier
                    .fillMaxWidth()
                    .weight(1f)
            ) {
                items(
                    items = gridModel.items,
                    key = { it.key },
                    span = { item ->
                        when (item) {
                            is EmojiGridItem.Header, is EmojiGridItem.EmptyRecent -> GridItemSpan(maxLineSpan)
                            is EmojiGridItem.EmojiCell -> GridItemSpan(1)
                        }
                    }
                ) { item ->
                    when (item) {
                        is EmojiGridItem.Header -> {
                            Text(
                                text = if (isDe) item.titleDe else item.titleEn,
                                color = kbColors.keyHintText,
                                fontSize = 11.5.sp,
                                fontWeight = FontWeight.SemiBold,
                                letterSpacing = 0.4.sp,
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(start = 6.dp, top = 8.dp, bottom = 4.dp)
                            )
                        }
                        is EmojiGridItem.EmptyRecent -> {
                            Box(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(vertical = 12.dp, horizontal = 12.dp),
                                contentAlignment = Alignment.Center
                            ) {
                                Text(
                                    text = stringResource(R.string.emoji_recent_empty),
                                    color = kbColors.keyHintText.copy(alpha = 0.8f),
                                    fontSize = 13.sp,
                                    textAlign = TextAlign.Center
                                )
                            }
                        }
                        is EmojiGridItem.EmojiCell -> {
                            val displayEmoji = remember(item.emoji, item.key, emojiSkinTones) {
                                if (item.key.startsWith("rec_")) item.emoji
                                else EmojiCatalog.applyPreferredSkinTone(item.emoji, emojiSkinTones)
                            }
                            val variants = remember(displayEmoji) { EmojiCatalog.skinToneVariantsFor(displayEmoji) }
                            Box(
                                modifier = Modifier
                                    .height(40.dp)
                                    .clip(RoundedCornerShape(10.dp))
                                    .combinedClickable(
                                        onClick = {
                                            if (prefs.hapticFeedback) view.performHapticFeedback(HapticFeedbackConstants.KEYBOARD_TAP)
                                            onSetSkinToneTarget(null)
                                            onInsertEmoji(displayEmoji)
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
                                Text(
                                    text = displayEmoji,
                                    fontSize = prefs.emojiScale.sp
                                )
                            }
                        }
                    }
                }
            }
        }

        EmojiPanelTab.STICKERS -> {
            LazyVerticalGrid(
                columns = GridCells.Fixed(3),
                contentPadding = PaddingValues(horizontal = 10.dp, vertical = 6.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                modifier = Modifier
                    .fillMaxWidth()
                    .weight(1f)
            ) {
                items(browseStickers, key = { "stk_${it.id}" }) { sticker ->
                    StickerTileCard(
                        sticker = sticker,
                        isDe = isDe,
                        compact = false,
                        onClick = {
                            if (prefs.hapticFeedback) view.performHapticFeedback(HapticFeedbackConstants.KEYBOARD_TAP)
                            onInsertSticker(sticker)
                        }
                    )
                }
            }
        }

        EmojiPanelTab.KAOMOJI -> {
            val activeKaomojiCat = remember(selectedKaomojiCatId) {
                KaomojiCatalog.categories.firstOrNull { it.id == selectedKaomojiCatId }
                    ?: KaomojiCatalog.categories.first()
            }
            LazyVerticalGrid(
                columns = GridCells.Fixed(3),
                contentPadding = PaddingValues(horizontal = 10.dp, vertical = 6.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                modifier = Modifier
                    .fillMaxWidth()
                    .weight(1f)
            ) {
                items(activeKaomojiCat.items, key = { "kao_${activeKaomojiCat.id}_$it" }) { kaomoji ->
                    Surface(
                        shape = RoundedCornerShape(14.dp),
                        color = kbColors.toolsTileSurface,
                        modifier = Modifier
                            .height(46.dp)
                            .clip(RoundedCornerShape(14.dp))
                            .clickable(role = Role.Button) {
                                if (prefs.hapticFeedback) view.performHapticFeedback(HapticFeedbackConstants.KEYBOARD_TAP)
                                onInsertEmoji(kaomoji)
                            }
                    ) {
                        Box(
                            modifier = Modifier.padding(horizontal = 6.dp),
                            contentAlignment = Alignment.Center
                        ) {
                            Text(
                                text = kaomoji,
                                color = kbColors.keyText,
                                fontSize = 14.sp,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    }
                }
            }
        }

        EmojiPanelTab.COMBOS -> {
            LazyVerticalGrid(
                columns = GridCells.Fixed(4),
                contentPadding = PaddingValues(horizontal = 10.dp, vertical = 8.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                modifier = Modifier
                    .fillMaxWidth()
                    .weight(1f)
            ) {
                items(KaomojiCatalog.emojiCombos, key = { "combo_${it.id}" }) { combo ->
                    Surface(
                        shape = RoundedCornerShape(16.dp),
                        color = kbColors.toolsTileSurface,
                        modifier = Modifier
                            .height(50.dp)
                            .clip(RoundedCornerShape(16.dp))
                            .clickable(role = Role.Button) {
                                if (prefs.hapticFeedback) view.performHapticFeedback(HapticFeedbackConstants.KEYBOARD_TAP)
                                onInsertEmoji(combo.text)
                            }
                    ) {
                        Box(contentAlignment = Alignment.Center) {
                            Text(text = combo.text, fontSize = 22.sp)
                        }
                    }
                }
            }
        }

        EmojiPanelTab.SYMBOLS -> {
            LazyVerticalGrid(
                columns = GridCells.Fixed(8),
                contentPadding = PaddingValues(horizontal = 10.dp, vertical = 6.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp),
                horizontalArrangement = Arrangement.spacedBy(4.dp),
                modifier = Modifier
                    .fillMaxWidth()
                    .weight(1f)
            ) {
                items(KaomojiCatalog.quickSymbols, key = { "sym_$it" }) { symbol ->
                    Surface(
                        shape = RoundedCornerShape(12.dp),
                        color = kbColors.toolsTileSurface,
                        modifier = Modifier
                            .height(42.dp)
                            .clip(RoundedCornerShape(12.dp))
                            .clickable(role = Role.Button) {
                                if (prefs.hapticFeedback) view.performHapticFeedback(HapticFeedbackConstants.KEYBOARD_TAP)
                                onInsertEmoji(symbol)
                            }
                    ) {
                        Box(contentAlignment = Alignment.Center) {
                            Text(
                                text = symbol,
                                color = kbColors.keyText,
                                fontSize = 18.sp,
                                fontWeight = FontWeight.Medium
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
internal fun ModePillButton(
    selected: Boolean,
    contentDescription: String,
    onClick: () -> Unit,
    content: @Composable (Color) -> Unit
) {
    val kbColors = LocalTapwingKeyboardColors.current
    val bg by animateColorAsState(
        targetValue = if (selected) kbColors.actionSurface else Color.Transparent,
        animationSpec = spring(stiffness = Spring.StiffnessMediumLow),
        label = "emojiModeBg"
    )
    val tint = if (selected) kbColors.actionText else kbColors.keyHintText
    Box(
        modifier = Modifier
            .width(if (selected) 54.dp else 44.dp)
            .height(32.dp)
            .clip(RoundedCornerShape(16.dp))
            .background(bg)
            .semantics(mergeDescendants = true) {
                role = Role.Tab
                this.contentDescription = contentDescription
                semSelected = selected
            }
            .clickable(onClickLabel = contentDescription, onClick = onClick),
        contentAlignment = Alignment.Center
    ) {
        content(tint)
    }
}

@Composable
internal fun SkinTonePickerBar(
    variants: List<String>,
    emojiScale: Int,
    hapticEnabled: Boolean,
    onPick: (String) -> Unit,
    onDismiss: () -> Unit
) {
    val kbColors = LocalTapwingKeyboardColors.current
    val view = LocalView.current
    Surface(
        shape = RoundedCornerShape(16.dp),
        color = kbColors.cardAltSurface,
        border = BorderStroke(1.dp, kbColors.actionSurface.copy(alpha = 0.55f)),
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 10.dp, vertical = 4.dp)
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 8.dp, vertical = 4.dp),
            horizontalArrangement = Arrangement.SpaceEvenly,
            verticalAlignment = Alignment.CenterVertically
        ) {
            variants.forEach { variant ->
                Box(
                    modifier = Modifier
                        .clip(RoundedCornerShape(10.dp))
                        .clickable {
                            if (hapticEnabled) view.performHapticFeedback(HapticFeedbackConstants.KEYBOARD_TAP)
                            onPick(variant)
                        }
                        .padding(horizontal = 6.dp, vertical = 3.dp),
                    contentAlignment = Alignment.Center
                ) {
                    Text(text = variant, fontSize = emojiScale.sp)
                }
            }
            IconButton(onClick = onDismiss, modifier = Modifier.size(28.dp)) {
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

@Composable
internal fun categoryDisplayName(catId: String): String = stringResource(
    when (catId) {
        "recent" -> R.string.emoji_cat_recent
        "smileys" -> R.string.emoji_cat_smileys
        "people" -> R.string.emoji_cat_people
        "animals" -> R.string.emoji_cat_animals
        "food" -> R.string.emoji_cat_food
        "travel" -> R.string.emoji_cat_travel
        "activities" -> R.string.emoji_cat_activities
        "objects" -> R.string.emoji_cat_objects
        "symbols" -> R.string.emoji_cat_symbols
        "flags" -> R.string.emoji_cat_flags
        else -> R.string.emoji_cat_smileys
    }
)

@Composable
internal fun StickerTileCard(
    sticker: LocalSticker,
    isDe: Boolean,
    compact: Boolean,
    onClick: () -> Unit
) {
    val customBitmap by produceState<ImageBitmap?>(initialValue = null, key1 = sticker.customImagePath) {
        value = sticker.customImagePath?.let { path ->
            withContext(Dispatchers.IO) {
                runCatching {
                    val opts = BitmapFactory.Options().apply { inSampleSize = 2 }
                    BitmapFactory.decodeFile(path, opts)?.asImageBitmap()
                }.getOrNull()
            }
        }
    }
    val cardHeight = if (compact) 84.dp else 94.dp
    val cardWidth = if (compact) Modifier.width(104.dp).height(cardHeight) else Modifier.fillMaxWidth().height(cardHeight)
    val accent = Color(sticker.accentHex)
    Surface(
        shape = RoundedCornerShape(16.dp),
        border = BorderStroke(1.dp, accent.copy(alpha = 0.45f)),
        color = Color.Transparent,
        modifier = cardWidth
            .clip(RoundedCornerShape(16.dp))
            .background(
                Brush.linearGradient(
                    listOf(Color(sticker.bgStartHex), Color(sticker.bgEndHex))
                )
            )
            .clickable(role = Role.Button, onClickLabel = if (isDe) sticker.titleDe else sticker.titleEn) {
                onClick()
            }
    ) {
        val loadedCustomBitmap = customBitmap
        if (loadedCustomBitmap != null) {
            Box {
                Image(
                    bitmap = loadedCustomBitmap,
                    contentDescription = if (isDe) sticker.titleDe else sticker.titleEn,
                    contentScale = ContentScale.Crop,
                    modifier = Modifier.fillMaxWidth().height(cardHeight)
                )
                Surface(
                    shape = RoundedCornerShape(8.dp),
                    color = Color.Black.copy(alpha = 0.65f),
                    modifier = Modifier
                        .align(Alignment.BottomCenter)
                        .padding(4.dp)
                ) {
                    Text(
                        text = sticker.localizedBadge(isDe),
                        color = Color.White,
                        fontSize = 10.sp,
                        fontWeight = FontWeight.Bold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp)
                    )
                }
            }
        } else {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(cardHeight)
                    .padding(horizontal = 6.dp, vertical = 6.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.SpaceBetween
            ) {
                Text(
                    text = sticker.artwork,
                    fontSize = if (compact) 28.sp else 32.sp
                )
                Surface(
                    shape = RoundedCornerShape(999.dp),
                    color = accent
                ) {
                    Text(
                        text = sticker.localizedBadge(isDe),
                        color = Color(0xFF14151B),
                        fontSize = 10.5.sp,
                        fontWeight = FontWeight.ExtraBold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 2.dp)
                    )
                }
            }
        }
    }
}
