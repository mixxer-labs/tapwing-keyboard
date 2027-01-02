// SPDX-License-Identifier: MIT

package com.tapwing.keyboard.ui.keyboard

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.util.LruCache
import android.view.HapticFeedbackConstants
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.Image
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.Edit
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material.icons.rounded.PushPin
import androidx.compose.material.icons.rounded.RadioButtonUnchecked
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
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
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.tapwing.keyboard.R
import com.tapwing.keyboard.clipboard.ClipboardClassifier
import com.tapwing.keyboard.clipboard.ClipboardClip
import com.tapwing.keyboard.data.KeyboardLocales
import com.tapwing.keyboard.data.TapwingPrefs
import com.tapwing.keyboard.ui.theme.LocalTapwingKeyboardColors
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext


@OptIn(ExperimentalFoundationApi::class)
@Composable
internal fun ColumnScope.ClipboardPanelClipsContent(
    prefs: TapwingPrefs,
    clips: List<ClipboardClip>,
    filteredClips: List<ClipboardClip>,
    searchQuery: String,
    isGerman: Boolean,
    selectionMode: Boolean,
    selectedIds: Set<String>,
    stayOpenMultiPaste: Boolean,
    thumbnailCache: LruCache<String, Bitmap>,
    onPasteClip: (ClipboardClip) -> Unit,
    onPasteRawText: ((String, Boolean) -> Unit)?,
    onPasteClipOcr: (ClipboardClip) -> Unit,
    onTogglePin: (ClipboardClip) -> Unit,
    onDeleteClip: (ClipboardClip) -> Unit,
    onDeleteClipWithUndo: ((ClipboardClip) -> ClipboardClip?)?,
    onStartEditClip: (ClipboardClip) -> Unit,
    onSetSelectionMode: (Boolean) -> Unit,
    onSetSelectedIds: (Set<String>) -> Unit,
    onSetUndoBuffer: (List<ClipboardClip>) -> Unit
) {
    val kbColors = LocalTapwingKeyboardColors.current
    val view = LocalView.current
    if (filteredClips.isEmpty()) {
        if (searchQuery.isNotBlank()) {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .weight(1f),
                contentAlignment = Alignment.Center
            ) {
                Text(
                    text = stringResource(R.string.clipboard_no_search_results),
                    color = kbColors.keyHintText,
                    fontSize = 13.sp,
                    textAlign = TextAlign.Center
                )
            }
        } else if (!prefs.clipboardEnabled) {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .weight(1f)
                    .padding(horizontal = 18.dp),
                contentAlignment = Alignment.Center
            ) {
                Text(
                    text = stringResource(R.string.clipboard_disabled_notice),
                    color = kbColors.keyHintText,
                    fontSize = 13.sp,
                    textAlign = TextAlign.Center
                )
            }
        } else {
            val tips = listOf(
                Icons.Rounded.ContentCopy to stringResource(R.string.clipboard_tip_copy),
                Icons.Rounded.PushPin to stringResource(R.string.clipboard_tip_pin),
                Icons.Rounded.Lock to stringResource(R.string.clipboard_tip_privacy)
            )
            LazyVerticalGrid(
                columns = GridCells.Fixed(2),
                verticalArrangement = Arrangement.spacedBy(8.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                modifier = Modifier
                    .fillMaxWidth()
                    .weight(1f)
                    .padding(top = 4.dp)
            ) {
                items(tips) { (icon, text) ->
                    Surface(
                        shape = RoundedCornerShape(16.dp),
                        color = kbColors.cardSurface
                    ) {
                        Column(
                            modifier = Modifier.padding(12.dp),
                            verticalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Icon(
                                imageVector = icon,
                                contentDescription = null,
                                tint = kbColors.actionSurface,
                                modifier = Modifier.size(18.dp)
                            )
                            Text(
                                text = text,
                                color = kbColors.keyText,
                                fontSize = 12.5.sp,
                                lineHeight = 17.sp
                            )
                        }
                    }
                }
            }
        }
    } else {
        val nowMs = remember(clips) { System.currentTimeMillis() }
        LazyVerticalGrid(
            columns = GridCells.Fixed(2),
            verticalArrangement = Arrangement.spacedBy(8.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            modifier = Modifier
                .fillMaxWidth()
                .weight(1f)
        ) {
            items(filteredClips, key = { it.id }) { clip ->
                val isSelected = clip.id in selectedIds
                val category = remember(clip.id, clip.text, clip.isImage) {
                    ClipboardClassifier.classify(clip.text, clip.isImage)
                }
                val ageText = remember(clip.timestampMs, nowMs, isGerman) {
                    ClipboardClassifier.formatCompactAge(clip.timestampMs, nowMs, isGerman)
                }
                val thumb by produceState<Bitmap?>(
                    initialValue = clip.imagePath?.let { thumbnailCache.get(it) },
                    clip.imagePath
                ) {
                    val path = clip.imagePath
                    if (path == null) {
                        value = null
                        return@produceState
                    }
                    val cached = thumbnailCache.get(path)
                    if (cached != null) {
                        value = cached
                        return@produceState
                    }
                    value = withContext(Dispatchers.IO) {
                        runCatching {
                            val opts = BitmapFactory.Options().apply { inSampleSize = 4 }
                            BitmapFactory.decodeFile(path, opts)?.also { bmp ->
                                thumbnailCache.put(path, bmp)
                            }
                        }.getOrNull()
                    }
                }
                Surface(
                    shape = RoundedCornerShape(16.dp),
                    color = when {
                        isSelected -> kbColors.actionSurface.copy(alpha = 0.24f)
                        clip.pinned -> kbColors.cardAltSurface
                        else -> kbColors.cardSurface
                    },
                    border = if (isSelected) BorderStroke(1.5.dp, kbColors.actionSurface) else null,
                    modifier = Modifier.combinedClickable(
                        onClick = {
                            if (prefs.hapticFeedback) view.performHapticFeedback(HapticFeedbackConstants.KEYBOARD_TAP)
                            if (selectionMode) {
                                onSetSelectedIds(if (isSelected) selectedIds - clip.id else selectedIds + clip.id)
                            } else if (!clip.isImage && stayOpenMultiPaste && onPasteRawText != null) {
                                onPasteRawText(clip.text, false)
                            } else {
                                onPasteClip(clip)
                            }
                        },
                        onLongClick = {
                            if (prefs.hapticFeedback) view.performHapticFeedback(HapticFeedbackConstants.LONG_PRESS)
                            onSetSelectionMode(true)
                            onSetSelectedIds(selectedIds + clip.id)
                        }
                    )
                ) {
                    Column(
                        modifier = Modifier.padding(start = 10.dp, end = 6.dp, top = 8.dp, bottom = 4.dp),
                        verticalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        // Top meta line (category badge + age or selection checkbox)
                        Row(
                            modifier = Modifier.fillMaxWidth().padding(end = 4.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(4.dp)
                            ) {
                                categoryBadgeIcon(category)?.let { icon ->
                                    Icon(
                                        imageVector = icon,
                                        contentDescription = null,
                                        tint = kbColors.actionSurface,
                                        modifier = Modifier.size(13.dp)
                                    )
                                }
                                if (ageText.isNotEmpty()) {
                                    Text(
                                        text = ageText,
                                        color = kbColors.keyHintText,
                                        fontSize = 10.sp
                                    )
                                }
                            }
                            if (selectionMode) {
                                Icon(
                                    imageVector = if (isSelected) Icons.Rounded.CheckCircle else Icons.Rounded.RadioButtonUnchecked,
                                    contentDescription = null,
                                    tint = if (isSelected) kbColors.actionSurface else kbColors.keyHintText,
                                    modifier = Modifier.size(18.dp)
                                )
                            }
                        }

                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(10.dp))
                        ) {
                            val bmp = thumb
                            if (clip.isImage && bmp != null) {
                                Image(
                                    bitmap = bmp.asImageBitmap(),
                                    contentDescription = clip.text,
                                    contentScale = ContentScale.Crop,
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .height(64.dp)
                                        .clip(RoundedCornerShape(10.dp))
                                )
                            } else {
                                Text(
                                    text = clip.text.trimStart('\r', '\n').ifEmpty { clip.text },
                                    color = kbColors.keyText,
                                    fontSize = 13.sp,
                                    maxLines = 3,
                                    overflow = TextOverflow.Ellipsis,
                                    modifier = Modifier.padding(end = 4.dp)
                                )
                            }
                        }

                        if (!selectionMode && !clip.isImage && onPasteRawText != null) {
                            val localPlatformLang = androidx.compose.ui.platform.LocalLocale.current.platformLocale.language
                            val uiLangCode = prefs.appUiLocale.takeIf { it.isNotBlank() && it != "system" }
                                ?: localPlatformLang
                            val expiryLabel = remember(clip.id, clip.pinned, clip.timestampMs, prefs.clipboardRetention, uiLangCode) {
                                ClipboardClassifier.formatExpiryLabel(
                                    clip = clip,
                                    retention = prefs.clipboardRetention,
                                    nowMs = System.currentTimeMillis(),
                                    de = com.tapwing.keyboard.data.KeyboardLocales.baseLang(uiLangCode) == "de"
                                )
                            }
                            if (expiryLabel != null) {
                                Text(
                                    text = expiryLabel,
                                    color = kbColors.keyHintText,
                                    fontSize = 9.5.sp,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                            val cleanedUrl = remember(clip.id, clip.text) {
                                ClipboardClassifier.stripTrackingParams(clip.text)
                            }
                            val formattedIban = remember(clip.id, clip.text) {
                                ClipboardClassifier.formatIbanIfValid(clip.text)
                            }
                            val entities = remember(clip.id, clip.text) {
                                ClipboardClassifier.extractEntities(clip.text, maxEntities = 2)
                            }
                            if (cleanedUrl != null || formattedIban != null || entities.isNotEmpty()) {
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .horizontalScroll(rememberScrollState()),
                                    horizontalArrangement = Arrangement.spacedBy(4.dp)
                                ) {
                                    if (formattedIban != null) {
                                        Surface(
                                            shape = RoundedCornerShape(8.dp),
                                            color = kbColors.actionSurface.copy(alpha = 0.24f),
                                            modifier = Modifier.clickable(role = Role.Button) {
                                                if (prefs.hapticFeedback) view.performHapticFeedback(HapticFeedbackConstants.KEYBOARD_TAP)
                                                onPasteRawText(formattedIban, !stayOpenMultiPaste)
                                            }
                                        ) {
                                            Text(
                                                text = stringResource(R.string.clip_format_iban),
                                                color = kbColors.keyText,
                                                fontSize = 10.sp,
                                                fontWeight = FontWeight.SemiBold,
                                                maxLines = 1,
                                                modifier = Modifier.padding(horizontal = 6.dp, vertical = 3.dp)
                                            )
                                        }
                                    }
                                    if (cleanedUrl != null) {
                                        Surface(
                                            shape = RoundedCornerShape(8.dp),
                                            color = kbColors.actionSurface.copy(alpha = 0.24f),
                                            modifier = Modifier.clickable {
                                                if (prefs.hapticFeedback) view.performHapticFeedback(HapticFeedbackConstants.KEYBOARD_TAP)
                                                onPasteRawText(cleanedUrl, !stayOpenMultiPaste)
                                            }
                                        ) {
                                            Text(
                                                text = stringResource(R.string.clipboard_clean_url),
                                                color = kbColors.keyText,
                                                fontSize = 10.sp,
                                                fontWeight = FontWeight.SemiBold,
                                                maxLines = 1,
                                                modifier = Modifier.padding(horizontal = 6.dp, vertical = 3.dp)
                                            )
                                        }
                                    }
                                    entities.forEach { entity ->
                                        Surface(
                                            shape = RoundedCornerShape(8.dp),
                                            color = kbColors.actionSurface.copy(alpha = 0.16f),
                                            modifier = Modifier.clickable {
                                                if (prefs.hapticFeedback) view.performHapticFeedback(HapticFeedbackConstants.KEYBOARD_TAP)
                                                onPasteRawText(entity.value, !stayOpenMultiPaste)
                                            }
                                        ) {
                                            Row(
                                                modifier = Modifier.padding(horizontal = 6.dp, vertical = 3.dp),
                                                verticalAlignment = Alignment.CenterVertically,
                                                horizontalArrangement = Arrangement.spacedBy(3.dp)
                                            ) {
                                                categoryBadgeIcon(entity.category)?.let { icon ->
                                                    Icon(
                                                        imageVector = icon,
                                                        contentDescription = null,
                                                        tint = kbColors.actionSurface,
                                                        modifier = Modifier.size(11.dp)
                                                    )
                                                }
                                                Text(
                                                    text = entity.value.take(22),
                                                    color = kbColors.keyText,
                                                    fontSize = 10.sp,
                                                    maxLines = 1,
                                                    overflow = TextOverflow.Ellipsis
                                                )
                                            }
                                        }
                                    }
                                }
                            }
                        }

                        if (!selectionMode) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                if (clip.isImage) {
                                    Surface(
                                        shape = RoundedCornerShape(8.dp),
                                        color = kbColors.actionSurface.copy(alpha = 0.18f),
                                        modifier = Modifier
                                            .weight(1f, fill = false)
                                            .clickable {
                                                if (prefs.hapticFeedback) view.performHapticFeedback(HapticFeedbackConstants.KEYBOARD_TAP)
                                                onPasteClipOcr(clip)
                                            }
                                    ) {
                                        Text(
                                            text = stringResource(R.string.strip_screenshot_ocr),
                                            color = kbColors.keyText,
                                            fontSize = 10.sp,
                                            maxLines = 1,
                                            softWrap = false,
                                            overflow = TextOverflow.Ellipsis,
                                            fontWeight = FontWeight.SemiBold,
                                            modifier = Modifier.padding(horizontal = 6.dp, vertical = 4.dp)
                                        )
                                    }
                                } else {
                                    Row(
                                        modifier = Modifier.weight(1f, fill = false),
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(2.dp)
                                    ) {
                                        Box(
                                            modifier = Modifier
                                                .size(34.dp)
                                                .clip(CircleShape)
                                                .clickable(role = Role.Button) {
                                                    if (prefs.hapticFeedback) view.performHapticFeedback(HapticFeedbackConstants.KEYBOARD_TAP)
                                                    onStartEditClip(clip)
                                                },
                                            contentAlignment = Alignment.Center
                                        ) {
                                            Icon(
                                                imageVector = Icons.Rounded.Edit,
                                                contentDescription = stringResource(R.string.clipboard_edit_clip),
                                                tint = kbColors.keyHintText,
                                                modifier = Modifier.size(16.dp)
                                            )
                                        }
                                        if (onPasteRawText != null && clip.text.contains('\n')) {
                                            Surface(
                                                shape = RoundedCornerShape(7.dp),
                                                color = kbColors.cardAltSurface,
                                                modifier = Modifier
                                                    .weight(1f, fill = false)
                                                    .clickable {
                                                        if (prefs.hapticFeedback) view.performHapticFeedback(HapticFeedbackConstants.KEYBOARD_TAP)
                                                        onPasteRawText(
                                                            ClipboardClassifier.normalizePlainText(clip.text),
                                                            !stayOpenMultiPaste
                                                        )
                                                    }
                                            ) {
                                                Text(
                                                    text = stringResource(R.string.clipboard_paste_plain),
                                                    color = kbColors.keyHintText,
                                                    fontSize = 9.5.sp,
                                                    maxLines = 1,
                                                    softWrap = false,
                                                    overflow = TextOverflow.Ellipsis,
                                                    modifier = Modifier.padding(horizontal = 5.dp, vertical = 3.dp)
                                                )
                                            }
                                        }
                                    }
                                }
                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    Box(
                                        modifier = Modifier
                                            .size(36.dp)
                                            .clip(CircleShape)
                                            .clickable(role = Role.Button) {
                                                if (prefs.hapticFeedback) view.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK)
                                                onTogglePin(clip)
                                            },
                                        contentAlignment = Alignment.Center
                                    ) {
                                        Icon(
                                            imageVector = Icons.Rounded.PushPin,
                                            contentDescription = stringResource(
                                                if (clip.pinned) R.string.cd_unpin else R.string.cd_pin
                                            ),
                                            tint = if (clip.pinned) kbColors.accentForeground else kbColors.keyHintText,
                                            modifier = Modifier.size(17.dp)
                                        )
                                    }
                                    Box(
                                        modifier = Modifier
                                            .size(36.dp)
                                            .clip(CircleShape)
                                            .clickable(role = Role.Button) {
                                                if (prefs.hapticFeedback) view.performHapticFeedback(HapticFeedbackConstants.KEYBOARD_TAP)
                                                val removed = onDeleteClipWithUndo?.invoke(clip) ?: run {
                                                    onDeleteClip(clip)
                                                    null
                                                }
                                                if (removed != null) {
                                                    onSetUndoBuffer(listOf(removed))
                                                }
                                            },
                                        contentAlignment = Alignment.Center
                                    ) {
                                        Icon(
                                            imageVector = Icons.Rounded.DeleteOutline,
                                            contentDescription = stringResource(R.string.cd_delete),
                                            tint = kbColors.keyHintText,
                                            modifier = Modifier.size(17.dp)
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}
