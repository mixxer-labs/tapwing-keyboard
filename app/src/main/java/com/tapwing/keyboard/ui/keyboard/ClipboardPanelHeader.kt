// SPDX-License-Identifier: GPL-3.0-or-later

package com.tapwing.keyboard.ui.keyboard

import android.view.HapticFeedbackConstants
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Checklist
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.PushPin
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.SelectAll
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.scale
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.tapwing.keyboard.R
import com.tapwing.keyboard.clipboard.ClipboardClip
import com.tapwing.keyboard.data.TapwingPrefs
import com.tapwing.keyboard.ui.theme.LocalTapwingKeyboardColors

@Composable
internal fun ClipboardPanelHeader(
    prefs: TapwingPrefs,
    clips: List<ClipboardClip>,
    filteredClips: List<ClipboardClip>,
    pinnedCount: Int,
    unpinnedCount: Int,
    searchQuery: String,
    selectionMode: Boolean,
    selectedIds: Set<String>,
    stayOpenMultiPaste: Boolean,
    onBack: () -> Unit,
    onStartSearch: () -> Unit,
    onStartAddClip: () -> Unit,
    onPasteRawText: ((String, Boolean) -> Unit)?,
    onBatchSetPinned: (Set<String>, Boolean) -> Unit,
    onBatchDelete: (Set<String>) -> List<ClipboardClip>,
    onClearUnpinned: () -> Unit,
    onClearUnpinnedWithUndo: (() -> List<ClipboardClip>)?,
    onToggleClipboardEnabled: ((Boolean) -> Unit)?,
    onSetSelectionMode: (Boolean) -> Unit,
    onSetSelectedIds: (Set<String>) -> Unit,
    onSetUndoBuffer: (List<ClipboardClip>) -> Unit,
    onSetStayOpenMultiPaste: (Boolean) -> Unit
) {
    val kbColors = LocalTapwingKeyboardColors.current
    val view = LocalView.current
    if (selectionMode) {
        val allVisibleSelected = filteredClips.isNotEmpty() && filteredClips.all { it.id in selectedIds }
        val selectedClips = clips.filter { it.id in selectedIds }
        val allSelectedPinned = selectedClips.isNotEmpty() && selectedClips.all { it.pinned }
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(4.dp)
        ) {
            IconButton(
                onClick = {
                    onSetSelectionMode(false)
                    onSetSelectedIds(emptySet())
                },
                modifier = Modifier.size(34.dp)
            ) {
                Icon(Icons.Rounded.Close, contentDescription = stringResource(R.string.btn_cancel), tint = kbColors.keyText)
            }
            Text(
                text = stringResource(R.string.clipboard_selected_count, selectedIds.size),
                color = kbColors.keyText,
                fontWeight = FontWeight.SemiBold,
                fontSize = 14.sp,
                modifier = Modifier.weight(1f)
            )
            IconButton(
                onClick = {
                    if (prefs.hapticFeedback) view.performHapticFeedback(HapticFeedbackConstants.KEYBOARD_TAP)
                    onSetSelectedIds(if (allVisibleSelected) emptySet() else filteredClips.map { it.id }.toSet())
                },
                modifier = Modifier.size(34.dp)
            ) {
                Icon(
                    Icons.Rounded.SelectAll,
                    contentDescription = stringResource(R.string.clipboard_select_all),
                    tint = if (allVisibleSelected) kbColors.actionSurface else kbColors.keyText,
                    modifier = Modifier.size(20.dp)
                )
            }
            IconButton(
                enabled = selectedIds.isNotEmpty(),
                onClick = {
                    if (prefs.hapticFeedback) view.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK)
                    onBatchSetPinned(selectedIds, !allSelectedPinned)
                    onSetSelectionMode(false)
                    onSetSelectedIds(emptySet())
                },
                modifier = Modifier.size(34.dp)
            ) {
                Icon(
                    Icons.Rounded.PushPin,
                    contentDescription = stringResource(
                        if (allSelectedPinned) R.string.cd_unpin else R.string.cd_pin
                    ),
                    tint = if (selectedIds.isNotEmpty()) kbColors.actionSurface else kbColors.keyHintText,
                    modifier = Modifier.size(20.dp)
                )
            }
            IconButton(
                enabled = selectedIds.isNotEmpty(),
                onClick = {
                    if (prefs.hapticFeedback) view.performHapticFeedback(HapticFeedbackConstants.KEYBOARD_TAP)
                    val removed = onBatchDelete(selectedIds)
                    if (removed.isNotEmpty()) {
                        onSetUndoBuffer(removed)
                    }
                    onSetSelectionMode(false)
                    onSetSelectedIds(emptySet())
                },
                modifier = Modifier.size(34.dp)
            ) {
                Icon(
                    Icons.Rounded.DeleteOutline,
                    contentDescription = stringResource(R.string.cd_delete),
                    tint = if (selectedIds.isNotEmpty()) kbColors.keyText else kbColors.keyHintText,
                    modifier = Modifier.size(20.dp)
                )
            }
        }
    } else {
        Column(modifier = Modifier.fillMaxWidth()) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically
            ) {
                IconButton(onClick = onBack, modifier = Modifier.size(36.dp)) {
                    Icon(
                        Icons.AutoMirrored.Rounded.ArrowBack,
                        contentDescription = stringResource(R.string.cd_back),
                        tint = kbColors.keyText
                    )
                }
                val titleText = if (pinnedCount > 0) {
                    "${stringResource(R.string.clipboard_title)} ($unpinnedCount/${prefs.clipboardMaxItems} · ★$pinnedCount)"
                } else {
                    "${stringResource(R.string.clipboard_title)} ($unpinnedCount/${prefs.clipboardMaxItems})"
                }
                Text(
                    text = titleText,
                    color = kbColors.keyText,
                    fontWeight = FontWeight.SemiBold,
                    fontSize = 14.sp,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f)
                )
                IconButton(
                    onClick = {
                        if (prefs.hapticFeedback) view.performHapticFeedback(HapticFeedbackConstants.KEYBOARD_TAP)
                        onStartSearch()
                    },
                    modifier = Modifier.size(36.dp)
                ) {
                    Icon(
                        Icons.Rounded.Search,
                        contentDescription = stringResource(R.string.clipboard_search_hint),
                        tint = if (searchQuery.isNotBlank()) kbColors.accentForeground else kbColors.keyText,
                        modifier = Modifier.size(19.dp)
                    )
                }
                IconButton(
                    onClick = {
                        if (prefs.hapticFeedback) view.performHapticFeedback(HapticFeedbackConstants.KEYBOARD_TAP)
                        onStartAddClip()
                    },
                    modifier = Modifier.size(36.dp)
                ) {
                    Icon(
                        Icons.Rounded.Add,
                        contentDescription = stringResource(R.string.clipboard_add_clip),
                        tint = kbColors.keyText,
                        modifier = Modifier.size(20.dp)
                    )
                }
                if (onToggleClipboardEnabled != null) {
                    val toggleCd = stringResource(R.string.clipboard_toggle_cd)
                    Switch(
                        checked = prefs.clipboardEnabled,
                        onCheckedChange = { enabled ->
                            if (prefs.hapticFeedback) view.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK)
                            onToggleClipboardEnabled(enabled)
                        },
                        colors = SwitchDefaults.colors(
                            checkedThumbColor = kbColors.actionText,
                            checkedTrackColor = kbColors.actionSurface,
                            uncheckedThumbColor = kbColors.keyHintText,
                            uncheckedTrackColor = kbColors.cardSurface,
                            uncheckedBorderColor = kbColors.keyBorder
                        ),
                        modifier = Modifier
                            .scale(0.76f)
                            .semantics { contentDescription = toggleCd }
                    )
                }
            }
            if (clips.isNotEmpty() || unpinnedCount > 0) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 4.dp, vertical = 2.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    if (clips.isNotEmpty() && onPasteRawText != null) {
                        Surface(
                            shape = RoundedCornerShape(12.dp),
                            color = if (stayOpenMultiPaste) kbColors.actionSurface.copy(alpha = 0.24f) else kbColors.cardSurface,
                            border = if (stayOpenMultiPaste) BorderStroke(1.dp, kbColors.accentForeground) else null,
                            modifier = Modifier
                                .weight(1f, fill = false)
                                .clickable(role = Role.Switch) {
                                    if (prefs.hapticFeedback) view.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK)
                                    onSetStayOpenMultiPaste(!stayOpenMultiPaste)
                                }
                        ) {
                            Text(
                                text = stringResource(R.string.clipboard_multi_paste),
                                color = if (stayOpenMultiPaste) kbColors.accentForeground else kbColors.keyHintText,
                                fontSize = 11.sp,
                                maxLines = 1,
                                softWrap = false,
                                overflow = TextOverflow.Ellipsis,
                                fontWeight = if (stayOpenMultiPaste) FontWeight.SemiBold else FontWeight.Medium,
                                modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp)
                            )
                        }
                    }
                    if (clips.isNotEmpty()) {
                        IconButton(
                            onClick = {
                                if (prefs.hapticFeedback) view.performHapticFeedback(HapticFeedbackConstants.KEYBOARD_TAP)
                                onSetSelectionMode(true)
                                onSetSelectedIds(emptySet())
                            },
                            modifier = Modifier.size(34.dp)
                        ) {
                            Icon(
                                Icons.Rounded.Checklist,
                                contentDescription = stringResource(R.string.clipboard_multi_select),
                                tint = kbColors.keyText,
                                modifier = Modifier.size(19.dp)
                            )
                        }
                    }
                    Spacer(Modifier.weight(1f))
                    if (unpinnedCount > 0) {
                        TextButton(
                            onClick = {
                                if (prefs.hapticFeedback) view.performHapticFeedback(HapticFeedbackConstants.KEYBOARD_TAP)
                                val removed = onClearUnpinnedWithUndo?.invoke() ?: run {
                                    onClearUnpinned()
                                    emptyList()
                                }
                                if (removed.isNotEmpty()) {
                                    onSetUndoBuffer(removed)
                                }
                            },
                            contentPadding = PaddingValues(horizontal = 8.dp, vertical = 2.dp)
                        ) {
                            Text(
                                text = stringResource(R.string.clipboard_clear),
                                color = kbColors.accentForeground,
                                fontSize = 11.5.sp,
                                maxLines = 1,
                                softWrap = false
                            )
                        }
                    }
                }
            }
        }
    }

    // Active search filter pill (when search query applied after collapsing keyboard)
}
