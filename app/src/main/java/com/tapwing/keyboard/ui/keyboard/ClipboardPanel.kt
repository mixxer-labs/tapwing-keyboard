// SPDX-License-Identifier: GPL-3.0-or-later

package com.tapwing.keyboard.ui.keyboard

import android.graphics.Bitmap
import android.util.LruCache
import android.view.HapticFeedbackConstants
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.Undo
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material3.Icon
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.tapwing.keyboard.R
import com.tapwing.keyboard.clipboard.ClipboardClassifier
import com.tapwing.keyboard.clipboard.ClipboardClip
import com.tapwing.keyboard.clipboard.ClipboardPanelFilter
import com.tapwing.keyboard.data.KeyboardLocales
import com.tapwing.keyboard.data.TapwingPrefs
import com.tapwing.keyboard.ui.theme.LocalTapwingKeyboardColors
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.StateFlow


@OptIn(ExperimentalFoundationApi::class)
@Composable
fun ClipboardPanel(
    prefs: TapwingPrefs,
    clipsFlow: StateFlow<List<ClipboardClip>>,
    clipsAllowed: Boolean,
    panelHeight: Dp = 270.dp,
    onBack: () -> Unit,
    onPasteClip: (ClipboardClip) -> Unit,
    onPasteRawText: ((String, Boolean) -> Unit)? = null,
    onPasteClipOcr: (ClipboardClip) -> Unit = {},
    onTogglePin: (ClipboardClip) -> Unit,
    onDeleteClip: (ClipboardClip) -> Unit,
    onClearUnpinned: () -> Unit,
    onEditClip: (ClipboardClip, String) -> Boolean = { _, _ -> false },
    onAddManualClip: (String, Boolean) -> Boolean = { _, _ -> false },
    onBatchSetPinned: (Set<String>, Boolean) -> Unit = { _, _ -> },
    onBatchDelete: (Set<String>) -> List<ClipboardClip> = { emptyList() },
    onDeleteClipWithUndo: ((ClipboardClip) -> ClipboardClip?)? = null,
    onClearUnpinnedWithUndo: (() -> List<ClipboardClip>)? = null,
    onRestoreClips: (List<ClipboardClip>) -> Unit = {},
    onToggleClipboardEnabled: ((Boolean) -> Unit)? = null,
    onSwitchLanguage: () -> Unit = {}
) {
    val kbColors = LocalTapwingKeyboardColors.current
    val view = LocalView.current
    val isGerman = KeyboardLocales.baseLang(prefs.activeLocale) == "de"
    // Collected only inside the panel (previously at the composition root),
    // so clip changes never invalidate the rest of the keyboard. The privacy
    // gate is applied here exactly as before: disallowed -> empty list.
    val collectedClips by clipsFlow.collectAsState()
    val clips: List<ClipboardClip> = if (clipsAllowed) collectedClips else emptyList()

    var filterMode by remember { mutableStateOf(ClipboardPanelFilter.ALL) }
    var searchQuery by remember { mutableStateOf("") }
    var inputMode by remember { mutableStateOf(ClipboardInputMode.NONE) }
    var editingClip by remember { mutableStateOf<ClipboardClip?>(null) }
    var editorField by remember { mutableStateOf(TextFieldValue("")) }
    var addAsPinned by remember { mutableStateOf(true) }
    var editorSensitiveRejected by remember { mutableStateOf(false) }
    var stayOpenMultiPaste by remember { mutableStateOf(false) }

    var selectionMode by remember { mutableStateOf(false) }
    var selectedIds by remember { mutableStateOf<Set<String>>(emptySet()) }
    var undoBuffer by remember { mutableStateOf<List<ClipboardClip>>(emptyList()) }

    val thumbnailCache = remember {
        val maxKb = 8 * 1024
        object : LruCache<String, Bitmap>(maxKb) {
            override fun sizeOf(key: String, value: Bitmap): Int = (value.byteCount / 1024).coerceAtLeast(1)
        }
    }

    // Keep selection clean when clip list changes
    LaunchedEffect(clips) {
        val validIds = clips.map { it.id }.toSet()
        if (selectedIds.any { it !in validIds }) {
            selectedIds = selectedIds.intersect(validIds)
            if (selectedIds.isEmpty() && selectionMode && clips.isEmpty()) {
                selectionMode = false
            }
        }
    }

    // Auto-expire Undo banner after 6 seconds
    LaunchedEffect(undoBuffer) {
        if (undoBuffer.isNotEmpty()) {
            delay(6_000L)
            undoBuffer = emptyList()
        }
    }

    val unpinnedCount = remember(clips) { clips.count { !it.pinned } }
    val pinnedCount = remember(clips) { clips.count { it.pinned } }
    val hasPinned = pinnedCount > 0
    val hasImages = remember(clips) { clips.any { it.isImage } }
    val hasLinks = remember(clips) { clips.any { ClipboardClassifier.matchesFilter(it, ClipboardPanelFilter.LINKS) } }
    val hasContacts = remember(clips) { clips.any { ClipboardClassifier.matchesFilter(it, ClipboardPanelFilter.CONTACTS_ADDRESS) } }
    val hasCodes = remember(clips) { clips.any { ClipboardClassifier.matchesFilter(it, ClipboardPanelFilter.CODES) } }

    // Reset filter to ALL if current smart filter became empty (except when actively searching)
    LaunchedEffect(hasPinned, hasImages, hasLinks, hasContacts, hasCodes) {
        val keep = when (filterMode) {
            ClipboardPanelFilter.ALL, ClipboardPanelFilter.TEXT -> true
            ClipboardPanelFilter.PINNED -> hasPinned
            ClipboardPanelFilter.IMAGES -> hasImages
            ClipboardPanelFilter.LINKS -> hasLinks
            ClipboardPanelFilter.CONTACTS_ADDRESS -> hasContacts
            ClipboardPanelFilter.CODES -> hasCodes
        }
        if (!keep) filterMode = ClipboardPanelFilter.ALL
    }

    val filteredClips = remember(clips, filterMode, searchQuery) {
        ClipboardClassifier.filterAndSearch(clips, filterMode, searchQuery)
    }

    fun startSearch() {
        selectionMode = false
        selectedIds = emptySet()
        editingClip = null
        editorSensitiveRejected = false
        editorField = TextFieldValue(searchQuery, TextRange(searchQuery.length))
        inputMode = ClipboardInputMode.SEARCH
    }

    fun startAddClip() {
        selectionMode = false
        selectedIds = emptySet()
        editingClip = null
        addAsPinned = true
        editorSensitiveRejected = false
        editorField = TextFieldValue("")
        inputMode = ClipboardInputMode.ADD
    }

    fun startEditClip(clip: ClipboardClip) {
        if (clip.isImage) return
        selectionMode = false
        selectedIds = emptySet()
        editingClip = clip
        editorSensitiveRejected = false
        editorField = TextFieldValue(clip.text, TextRange(clip.text.length))
        inputMode = ClipboardInputMode.EDIT
    }

    fun closeInlineInput() {
        inputMode = ClipboardInputMode.NONE
        editingClip = null
        editorSensitiveRejected = false
    }

    fun submitInlineEditor() {
        val text = editorField.text
        when (inputMode) {
            ClipboardInputMode.SEARCH -> {
                searchQuery = text
                closeInlineInput()
            }
            ClipboardInputMode.ADD -> {
                if (text.isBlank()) return
                val ok = onAddManualClip(text, addAsPinned)
                if (ok) {
                    closeInlineInput()
                } else {
                    editorSensitiveRejected = true
                }
            }
            ClipboardInputMode.EDIT -> {
                val target = editingClip ?: return
                if (text.isBlank()) return
                val ok = onEditClip(target, text)
                if (ok) {
                    closeInlineInput()
                } else {
                    editorSensitiveRejected = true
                }
            }
            ClipboardInputMode.NONE -> Unit
        }
    }

    val inlineTypingActive = inputMode != ClipboardInputMode.NONE

    if (inlineTypingActive) {
        ClipboardInlineInputView(
            prefs = prefs,
            mode = inputMode,
            field = editorField,
            addAsPinned = addAsPinned,
            sensitiveRejected = editorSensitiveRejected,
            matchingClips = if (inputMode == ClipboardInputMode.SEARCH) filteredClips else emptyList(),
            onFieldChange = { next ->
                editorField = next
                editorSensitiveRejected = false
                if (inputMode == ClipboardInputMode.SEARCH) {
                    searchQuery = next.text
                }
            },
            onToggleAddAsPinned = { addAsPinned = !addAsPinned },
            onPasteFromSearch = { clip ->
                closeInlineInput()
                onPasteClip(clip)
            },
            onSubmit = ::submitInlineEditor,
            onCancel = ::closeInlineInput,
            onSwitchLanguage = onSwitchLanguage
        )
        return
    }

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .height(panelHeight)
            .padding(horizontal = 10.dp, vertical = 6.dp)
    ) {
        // Header Row
        ClipboardPanelHeader(
            prefs = prefs,
            clips = clips,
            filteredClips = filteredClips,
            pinnedCount = pinnedCount,
            unpinnedCount = unpinnedCount,
            searchQuery = searchQuery,
            selectionMode = selectionMode,
            selectedIds = selectedIds,
            stayOpenMultiPaste = stayOpenMultiPaste,
            onBack = onBack,
            onStartSearch = ::startSearch,
            onStartAddClip = ::startAddClip,
            onPasteRawText = onPasteRawText,
            onBatchSetPinned = onBatchSetPinned,
            onBatchDelete = onBatchDelete,
            onClearUnpinned = onClearUnpinned,
            onClearUnpinnedWithUndo = onClearUnpinnedWithUndo,
            onToggleClipboardEnabled = onToggleClipboardEnabled,
            onSetSelectionMode = { selectionMode = it },
            onSetSelectedIds = { selectedIds = it },
            onSetUndoBuffer = { undoBuffer = it },
            onSetStayOpenMultiPaste = { stayOpenMultiPaste = it }
        )

        if (searchQuery.isNotBlank() && !selectionMode) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(bottom = 4.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                Surface(
                    shape = RoundedCornerShape(12.dp),
                    color = kbColors.actionSurface.copy(alpha = 0.22f),
                    modifier = Modifier
                        .weight(1f)
                        .clickable { startSearch() }
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        Icon(Icons.Rounded.Search, contentDescription = null, tint = kbColors.keyText, modifier = Modifier.size(14.dp))
                        Text(
                            text = searchQuery,
                            color = kbColors.keyText,
                            fontSize = 12.sp,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f)
                        )
                        Icon(
                            Icons.Rounded.Close,
                            contentDescription = stringResource(R.string.search_clear),
                            tint = kbColors.keyHintText,
                            modifier = Modifier
                                .size(16.dp)
                                .clickable { searchQuery = "" }
                        )
                    }
                }
            }
        }

        // Undo Banner (for deleted or cleared text clips)
        if (undoBuffer.isNotEmpty()) {
            Surface(
                shape = RoundedCornerShape(12.dp),
                color = kbColors.cardAltSurface,
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(bottom = 6.dp)
            ) {
                Row(
                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Text(
                        text = stringResource(R.string.clipboard_deleted_notice, undoBuffer.size),
                        color = kbColors.keyText,
                        fontSize = 12.sp,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f)
                    )
                    TextButton(
                        onClick = {
                            if (prefs.hapticFeedback) view.performHapticFeedback(HapticFeedbackConstants.KEYBOARD_TAP)
                            onRestoreClips(undoBuffer)
                            undoBuffer = emptyList()
                        }
                    ) {
                        Icon(
                            Icons.AutoMirrored.Rounded.Undo,
                            contentDescription = null,
                            modifier = Modifier.size(14.dp)
                        )
                        Spacer(Modifier.width(4.dp))
                        Text(stringResource(R.string.btn_undo), fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
                    }
                }
            }
        }

        // Smart Category Filter Bar
        if (clips.isNotEmpty() && !selectionMode) {
            val filterAll = stringResource(R.string.clipboard_filter_all)
            val filterPinned = stringResource(R.string.clipboard_filter_pinned)
            val filterLinks = stringResource(R.string.clipboard_filter_links)
            val filterContacts = stringResource(R.string.clipboard_filter_contacts)
            val filterCodes = stringResource(R.string.clipboard_filter_codes)
            val filterImages = stringResource(R.string.clipboard_filter_images)
            val filterText = stringResource(R.string.clipboard_filter_text)
            val tabs = buildList {
                add(ClipboardPanelFilter.ALL to filterAll)
                if (hasPinned) add(ClipboardPanelFilter.PINNED to filterPinned)
                if (hasLinks) add(ClipboardPanelFilter.LINKS to filterLinks)
                if (hasContacts) add(ClipboardPanelFilter.CONTACTS_ADDRESS to filterContacts)
                if (hasCodes) add(ClipboardPanelFilter.CODES to filterCodes)
                if (hasImages) add(ClipboardPanelFilter.IMAGES to filterImages)
                if (hasImages || hasLinks || hasContacts || hasCodes) add(ClipboardPanelFilter.TEXT to filterText)
            }
            if (tabs.size > 1) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .horizontalScroll(rememberScrollState())
                        .padding(bottom = 6.dp),
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    tabs.forEach { (filter, label) ->
                        val selected = filterMode == filter
                        Surface(
                            shape = RoundedCornerShape(14.dp),
                            color = if (selected) kbColors.actionSurface.copy(alpha = 0.28f) else kbColors.cardSurface,
                            border = if (selected) BorderStroke(1.dp, kbColors.actionSurface) else null,
                            modifier = Modifier.clickable {
                                if (prefs.hapticFeedback) view.performHapticFeedback(HapticFeedbackConstants.KEYBOARD_TAP)
                                filterMode = filter
                            }
                        ) {
                            Text(
                                text = label,
                                color = kbColors.keyText,
                                fontSize = 11.5.sp,
                                fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal,
                                modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp)
                            )
                        }
                    }
                }
            }
        }

        ClipboardPanelClipsContent(
            prefs = prefs,
            clips = clips,
            filteredClips = filteredClips,
            searchQuery = searchQuery,
            isGerman = isGerman,
            selectionMode = selectionMode,
            selectedIds = selectedIds,
            stayOpenMultiPaste = stayOpenMultiPaste,
            thumbnailCache = thumbnailCache,
            onPasteClip = onPasteClip,
            onPasteRawText = onPasteRawText,
            onPasteClipOcr = onPasteClipOcr,
            onTogglePin = onTogglePin,
            onDeleteClip = onDeleteClip,
            onDeleteClipWithUndo = onDeleteClipWithUndo,
            onStartEditClip = ::startEditClip,
            onSetSelectionMode = { selectionMode = it },
            onSetSelectedIds = { selectedIds = it },
            onSetUndoBuffer = { undoBuffer = it }
        )
    }
}
