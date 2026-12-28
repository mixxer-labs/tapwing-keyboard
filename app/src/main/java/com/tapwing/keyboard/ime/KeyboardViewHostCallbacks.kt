// SPDX-License-Identifier: GPL-3.0-or-later

package com.tapwing.keyboard.ime

import android.widget.Toast
import com.tapwing.keyboard.R
import com.tapwing.keyboard.clipboard.ClipboardClip
import com.tapwing.keyboard.clipboard.RecentScreenshot
import com.tapwing.keyboard.dictionary.KeyCenter
import com.tapwing.keyboard.dictionary.SwipePoint
import com.tapwing.keyboard.dictionary.TextSnippet
import com.tapwing.keyboard.emoji.StickerRenderer
import com.tapwing.keyboard.ui.keyboard.ClipboardCallbacks
import com.tapwing.keyboard.ui.keyboard.KeySpec
import com.tapwing.keyboard.ui.keyboard.KeyboardInputCallbacks
import com.tapwing.keyboard.ui.keyboard.KeyboardPanelMode
import com.tapwing.keyboard.ui.keyboard.TextEditAction
import com.tapwing.keyboard.undo.UndoReason
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

internal fun buildKeyboardInputCallbacks(
    bridge: KeyboardServiceBridge,
    onBumpInlineTranslateRevision: () -> Unit
): KeyboardInputCallbacks =
KeyboardInputCallbacks(
    onKeyPress = { key: KeySpec, output: String ->
        bridge.currentTarget()?.let { bridge.textCoordinator.handleKeyPress(bridge.textInputHost, it, key, output) }
        onBumpInlineTranslateRevision()
    },
    onKeyPressWithTap = { key: KeySpec, output: String, tapX: Float, tapY: Float, keyCenters ->
        bridge.currentTarget()?.let {
            bridge.textCoordinator.handleKeyPress(
                bridge.textInputHost,
                it,
                key,
                output,
                tapX = tapX,
                tapY = tapY,
                liveKeyCenters = keyCenters
            )
        }
        onBumpInlineTranslateRevision()
    },
    onSwipeWord = { points: List<SwipePoint>, keyCenters: List<KeyCenter> ->
        bridge.currentTarget()?.let { bridge.textCoordinator.handleSwipeWord(bridge.textInputHost, it, points, keyCenters) }
        onBumpInlineTranslateRevision()
    },
    onSwipePreview = { points, keyCenters ->
        bridge.textCoordinator.handleSwipePreview(
            host = bridge.textInputHost,
            points = points,
            keyCenters = keyCenters,
            target = bridge.currentTarget()
        )
    },
    onCursorMove = { dx, dy ->
        bridge.currentTarget()?.let { bridge.textCoordinator.moveCursor2D(it, dx, dy, bridge.textInputHost.currentPrefs.activeLocale) }
    },
    onDeletePreviousWord = {
        bridge.currentTarget()?.let { bridge.textCoordinator.deletePreviousWordStep(it) }
    },
    onSwipeBackspaceEnd = {
        bridge.currentTarget()?.let { bridge.textCoordinator.finishBackspaceSwipe(bridge.textInputHost, it) }
        onBumpInlineTranslateRevision()
    },
    onSwipeBackspaceSelectDelta = { delta ->
        bridge.currentTarget()?.let { bridge.textCoordinator.adjustBackspaceSwipeSelection(it, delta) }
    },
    onSwipeBackspaceCommit = {
        bridge.currentTarget()?.let { bridge.textCoordinator.commitBackspaceSwipeSelection(bridge.textInputHost, it) }
        onBumpInlineTranslateRevision()
    },
    onSwipeBackspaceCancel = {
        bridge.textCoordinator.cancelBackspaceSwipeSelection(bridge.textInputHost, bridge.currentTarget())
    },
    onHoldBackspaceChar = {
        val deleted = bridge.currentTarget()?.let { bridge.textCoordinator.handleHoldBackspaceChar(bridge.textInputHost, it) } ?: false
        if (deleted) onBumpInlineTranslateRevision()
        deleted
    },
    onBackspace = {
        bridge.currentTarget()?.let { bridge.textCoordinator.handleBackspaceKey(bridge.textInputHost, it) }
        onBumpInlineTranslateRevision()
    },
    onSwitchLanguage = bridge::toggleLocale,
    onSelectSuggestion = { chip ->
        bridge.currentTarget()?.let { bridge.textCoordinator.applySuggestionChip(bridge.textInputHost, it, chip) }
        onBumpInlineTranslateRevision()
    },
    onLongPressSuggestion = { chip ->
        bridge.textCoordinator.handleLongPressSuggestion(bridge.textInputHost, bridge.currentTarget(), chip)
    },
    onForgetSuggestion = { chip ->
        bridge.textCoordinator.handleForgetSuggestion(bridge.textInputHost, bridge.currentTarget(), chip)
    },
    onTriggerUndo = {
        bridge.textCoordinator.performUndoWithSideEffects(bridge.textInputHost, bridge.currentTarget())
        onBumpInlineTranslateRevision()
    },
    onEditorUndo = {
        bridge.textCoordinator.performUndoWithSideEffects(
            bridge.textInputHost,
            bridge.currentTarget(),
            allowHostUndo = true
        )
        onBumpInlineTranslateRevision()
    },
    onDismissUndo = {
        bridge.textCoordinator.undoManager.dismissBanner()
        bridge.updateUiState { it.copy(proactiveUndo = null) }
    },
    onInsertEmoji = { emoji ->
        bridge.textCoordinator.insertEmoji(bridge.textInputHost, bridge.currentTarget(), emoji)
        onBumpInlineTranslateRevision()
    },
    onInsertSticker = { sticker ->
        val targetIc = bridge.currentInputConnection()
        val targetInfo = bridge.currentInputEditorInfo()
        bridge.scope.launch(Dispatchers.IO) {
            val rendered = StickerRenderer.ensureRenderedFile(bridge.context, sticker)
            withContext(Dispatchers.Main) {
                val committedImage = rendered != null && bridge.clipboardController.commitImageToEditor(
                    context = bridge.context,
                    ic = targetIc,
                    info = targetInfo,
                    localPath = rendered.first.absolutePath,
                    contentUri = StickerRenderer.fileProviderUri(bridge.context, rendered.first),
                    mimeType = rendered.second
                )
                if (!committedImage) {
                    bridge.textCoordinator.commitTextWithUndo(
                        bridge.textInputHost,
                        bridge.currentTarget(),
                        "${sticker.artwork} ${sticker.badgeText}"
                    )
                }
            }
        }
    },
    onInsertSnippet = { _: TextSnippet, resolvedText: String ->
        if (bridge.editorController.snapshot.languageToolsAllowed &&
            bridge.textCoordinator.commitTextWithUndo(bridge.textInputHost, bridge.currentTarget(), resolvedText)
        ) {
            bridge.activeStatsStore().recordSnippetInserted(
                resolvedText.length,
                bridge.editorController.snapshot.privateEditor || bridge.prefs.incognitoMode
            )
            bridge.updateUiState { it.copy(panelMode = KeyboardPanelMode.KEYS) }
        }
    },
    onToggleTextEditSelection = {
        bridge.updateUiState { it.copy(textEditSelectionActive = !it.textEditSelectionActive) }
    },
    onTextEditAction = { action: TextEditAction ->
        bridge.currentTarget()?.let { bridge.textCoordinator.performTextEditAction(bridge.textInputHost, it, action) }
    }
)

internal fun buildClipboardCallbacks(bridge: KeyboardServiceBridge): ClipboardCallbacks =
ClipboardCallbacks(
    onPasteClipboard = { ts ->
        bridge.clipboardController.pasteFromSuggestion(
            timestamp = ts,
            context = bridge.context,
            scope = bridge.scope,
            inputViewActive = bridge.inputViewActive,
            historyAllowed = bridge.clipboardAllowed(),
            sensitiveChipAllowed = bridge.clipboardController.isSensitiveChipAllowed(bridge.prefsLoaded, bridge.prefs),
            autoClearSystemOnSensitive = bridge.prefs.clipboardAutoClearSystemSensitive,
            commitText = { text ->
                val isProtected = bridge.uiState.clipboardVerificationCode ||
                    bridge.clipboardController.pasteSuggestion?.isProtected == true
                bridge.textCoordinator.commitTextWithUndo(
                    bridge.textInputHost,
                    bridge.currentTarget(),
                    text,
                    addSpace = false,
                    recordUndo = !isProtected,
                    suppressLearning = true
                )
            }
        )
    },
    onDismissClipboard = bridge.clipboardController::dismiss,
    onTapScreenshotChip = { shot: RecentScreenshot ->
        bridge.clipboardController.handleScreenshotPasteImage(
            context = bridge.context,
            scope = bridge.scope,
            shot = shot,
            ic = bridge.currentInputConnection(),
            info = bridge.currentInputEditorInfo(),
            privateEditor = bridge.editorController.snapshot.privateEditor,
            prefs = bridge.prefs,
            editorGeneration = bridge.editorController.snapshot.generation,
            isCurrentEditor = bridge::isCurrentEditor,
            commitOcr = { ocr ->
                bridge.textCoordinator.commitTextWithUndo(
                    bridge.textInputHost,
                    bridge.currentTarget(),
                    ocr,
                    UndoReason.OCR_INSERT,
                    suppressLearning = true
                )
            }
        )
    },
    onTapScreenshotOcr = { shot: RecentScreenshot ->
        bridge.clipboardController.handleScreenshotPasteOcr(
            context = bridge.context,
            scope = bridge.scope,
            shot = shot,
            privateEditor = bridge.editorController.snapshot.privateEditor,
            prefs = bridge.prefs,
            editorGeneration = bridge.editorController.snapshot.generation,
            isCurrentEditor = bridge::isCurrentEditor,
            commitOcr = { ocr ->
                bridge.textCoordinator.commitTextWithUndo(
                    bridge.textInputHost,
                    bridge.currentTarget(),
                    ocr,
                    UndoReason.OCR_INSERT,
                    suppressLearning = true
                )
            }
        )
    },
    onDismissScreenshotChip = { bridge.clipboardController.recentScreenshot = null },
    onToggleClipboardEnabled = { enabled ->
        bridge.updatePref { it.copy(clipboardEnabled = enabled) }
        if (enabled) {
            bridge.syncClipboard(updateStrip = false)
        }
    },
    onPasteClip = { clip: ClipboardClip ->
        if (bridge.clipboardAllowed()) {
            if (clip.isImage) {
                val outcome = bridge.clipboardController.pasteImageClip(
                    context = bridge.context,
                    clip = clip,
                    ic = bridge.currentInputConnection(),
                    info = bridge.currentInputEditorInfo(),
                    allowed = true,
                    commitOcr = { ocr ->
                        bridge.textCoordinator.commitTextWithUndo(
                            bridge.textInputHost,
                            bridge.currentTarget(),
                            ocr,
                            UndoReason.OCR_INSERT,
                            suppressLearning = true
                        )
                    }
                )
                if (outcome == ImagePasteOutcome.COPIED_FALLBACK) {
                    Toast.makeText(
                        bridge.context,
                        R.string.clipboard_image_copied_fallback,
                        Toast.LENGTH_SHORT
                    ).show()
                }
            } else {
                bridge.textCoordinator.commitTextWithUndo(
                    bridge.textInputHost,
                    bridge.currentTarget(),
                    clip.text,
                    addSpace = false,
                    suppressLearning = true
                )
            }
            bridge.updateUiState { it.copy(panelMode = KeyboardPanelMode.KEYS) }
        }
    },
    onPasteClipboardRawText = { text: String, closePanel: Boolean ->
        if (bridge.clipboardAllowed() && text.isNotEmpty()) {
            bridge.textCoordinator.commitTextWithUndo(
                bridge.textInputHost,
                bridge.currentTarget(),
                text,
                addSpace = false,
                suppressLearning = true
            )
            if (closePanel) {
                bridge.updateUiState { it.copy(panelMode = KeyboardPanelMode.KEYS) }
            }
        }
    },
    onPasteClipOcr = { clip: ClipboardClip ->
        bridge.clipboardController.handleClipOcrPaste(
            context = bridge.context,
            scope = bridge.scope,
            clip = clip,
            allowed = bridge.clipboardAllowed(),
            prefs = bridge.prefs,
            editorGeneration = bridge.editorController.snapshot.generation,
            isCurrentEditor = bridge::isCurrentEditor,
            commitOcr = { ocr, reason ->
                bridge.textCoordinator.commitTextWithUndo(
                    bridge.textInputHost,
                    bridge.currentTarget(),
                    ocr,
                    reason,
                    suppressLearning = true
                )
            }
        )
        bridge.updateUiState { it.copy(panelMode = KeyboardPanelMode.KEYS) }
    },
    onTogglePinClip = { clip ->
        bridge.clipboardController.clipboardStore.togglePin(
            clip.id,
            bridge.prefs.clipboardRetention,
            bridge.prefs.clipboardMaxItems
        )
    },
    onDeleteClip = { clip ->
        bridge.clipboardController.clipboardStore.deleteClip(
            clip.id,
            bridge.prefs.clipboardRetention,
            bridge.prefs.clipboardMaxItems
        )
    },
    onClearUnpinnedClips = {
        bridge.clipboardController.clipboardStore.clearUnpinned(
            bridge.prefs.clipboardRetention,
            bridge.prefs.clipboardMaxItems
        )
    },
    onEditClip = { clip, newText ->
        bridge.clipboardController.clipboardStore.editClip(
            id = clip.id,
            rawText = newText,
            retention = bridge.prefs.clipboardRetention,
            maxUnpinnedItems = bridge.prefs.clipboardMaxItems
        )
    },
    onAddManualClip = { text, pinned ->
        bridge.clipboardController.clipboardStore.addManualClip(
            rawText = text,
            pinned = pinned,
            retention = bridge.prefs.clipboardRetention,
            maxUnpinnedItems = bridge.prefs.clipboardMaxItems
        ) != null
    },
    onBatchSetPinnedClips = { ids, pinned ->
        bridge.clipboardController.clipboardStore.setPinnedForClips(
            ids = ids,
            pinned = pinned,
            retention = bridge.prefs.clipboardRetention,
            maxUnpinnedItems = bridge.prefs.clipboardMaxItems
        )
    },
    onBatchDeleteClips = { ids ->
        bridge.clipboardController.clipboardStore.deleteClips(
            ids = ids,
            retention = bridge.prefs.clipboardRetention,
            maxUnpinnedItems = bridge.prefs.clipboardMaxItems
        )
    },
    onDeleteClipWithUndo = { clip ->
        bridge.clipboardController.clipboardStore.deleteClip(
            clip.id,
            bridge.prefs.clipboardRetention,
            bridge.prefs.clipboardMaxItems
        )
    },
    onClearUnpinnedWithUndo = {
        bridge.clipboardController.clipboardStore.clearUnpinned(
            bridge.prefs.clipboardRetention,
            bridge.prefs.clipboardMaxItems
        )
    },
    onRestoreClips = { removed ->
        bridge.clipboardController.clipboardStore.restoreClips(
            clipsToRestore = removed,
            retention = bridge.prefs.clipboardRetention,
            maxUnpinnedItems = bridge.prefs.clipboardMaxItems
        )
    }
)
