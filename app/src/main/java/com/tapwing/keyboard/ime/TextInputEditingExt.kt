// SPDX-License-Identifier: GPL-3.0-or-later

package com.tapwing.keyboard.ime

import android.view.KeyEvent
import com.tapwing.keyboard.dictionary.SuggestionEngine
import com.tapwing.keyboard.ui.keyboard.RtlBehavior
import com.tapwing.keyboard.ui.keyboard.TextEditAction
import com.tapwing.keyboard.undo.UndoAnchor
import com.tapwing.keyboard.undo.UndoReason
import kotlin.math.abs

internal fun TextInputCoordinator.handleBackspaceKeyImpl(host: TextInputHost, target: TextTarget) {
    pendingSuggestionSpace = null
    lastSpaceTapUptimeMs = 0L
    val prefs = host.currentPrefs
    val selected = target.getSelectedText()
    if (selected.isNotEmpty()) {
        val ctxBeforeSelection = target.getTextBeforeCursor(32)
        finishComposing(target)
        pendingSmartUndoPair = null
        if (target.commitText("", 1)) {
            val trimmedSel = selected.trim()
            if (trimmedSel.isNotEmpty() && !trimmedSel.any(Char::isWhitespace)) {
                noteDeletedWordCandidate(host, trimmedSel, ctxBeforeSelection)
            } else {
                clearDeletedWordTracking()
            }
            recordVoiceCommitManualEdit(host, target)
            recordEditorUndo(
                host = host,
                target = target,
                beforeText = selected,
                afterText = "",
                reason = UndoReason.BULK_DELETE,
                label = UndoLabels.format(prefs.activeLocale, UndoLabelKind.RESTORE_SELECTION)
            )
        }
        refreshContextAndSuggestions(host, target)
        return
    }

    if (composingActive && composingWord.isNotEmpty()) {
        if (target.getTextBeforeCursor(composingWord.length) == composingWord.toString()) {
            pendingSmartUndoPair = null
            val graphemeLen = lastGraphemeClusterLength(composingWord.toString()).coerceAtLeast(1)
            val deletedPart = composingWord.substring((composingWord.length - graphemeLen).coerceAtLeast(0))
            if (activeDeleteBuffer.isEmpty() && composingWord.length >= 3) {
                val beforeAll = target.getTextBeforeCursor(composingWord.length + 24)
                val ctxBefore = beforeAll.dropLast(composingWord.length)
                noteDeletedWordCandidate(host, composingWord.toString(), ctxBefore)
            }
            activeDeleteBuffer.insert(0, deletedPart)
            composingWord.delete((composingWord.length - graphemeLen).coerceAtLeast(0), composingWord.length)
            if (composingWord.isNotEmpty()) {
                target.setComposingText(composingWord.toString(), 1)
            } else {
                composingActive = false
                target.setComposingText("", 1)
                target.finishComposingText()
            }
            recordVoiceCommitManualEdit(host, target)
            refreshContextAndSuggestions(host, target)
            return
        } else {
            finishComposing(target)
        }
    }

    finishComposing(target)
    val swipeUndo = pendingSwipeWordUndo
    pendingSwipeWordUndo = null
    if (swipeUndo != null &&
        swipeUndo.second != null &&
        target.readUndoAnchor() == swipeUndo.second &&
        target.getTextBeforeCursor(swipeUndo.first.length) == swipeUndo.first &&
        target.replaceText(swipeUndo.first.length, 0, swipeUndo.first, "")
    ) {
        pendingSmartUndoPair = null
        recordEditorUndo(
            host = host,
            target = target,
            beforeText = swipeUndo.first,
            afterText = "",
            reason = UndoReason.BULK_DELETE,
            label = UndoLabels.format(prefs.activeLocale, UndoLabelKind.RESTORE_SWIPED_WORD)
        )
        refreshContextAndSuggestions(host, target)
        return
    }
    if (prefs.smartBackspaceUndo && performUndoWithSideEffects(host, target, smartBackspace = true)) return
    pendingSmartUndoPair = null

    // Capture the grapheme about to be deleted *before* deleting, so the
    // "Rückgängig machen" chip (Issue #139) can restore exactly that char
    // at the cursor position, even mid-word.
    val tailBeforeDelete = trimLeadingPartialGrapheme(target.getTextBeforeCursor(64))
    val deletedGrapheme = if (tailBeforeDelete.isEmpty()) {
        ""
    } else {
        tailBeforeDelete.takeLast(lastGraphemeClusterLength(tailBeforeDelete).coerceAtLeast(1))
    }
    val trailingWordBeforeDelete = SuggestionEngine.extractTrailingWord(tailBeforeDelete)
    val deleted = if (deletedGrapheme.isNotEmpty()) {
        target.deleteBeforeText(deletedGrapheme)
    } else if (target.getSelectionStart() == 0) {
        false
    } else if (target.deleteLastGrapheme()) {
        true
    } else {
        // Avoid blind KEYCODE_DEL at offset 0 or on unreadable editors where selection start is known 0
        val sel = target.getSelectionStart()
        if (sel != null && sel == 0) {
            false
        } else {
            val now = uptimeMsProvider()
            target.sendKeyEvent(KeyEvent(now, now, KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_DEL, 0, 0, -1, 0, SOFT_KEY_FLAGS)) &&
                target.sendKeyEvent(KeyEvent(now, now, KeyEvent.ACTION_UP, KeyEvent.KEYCODE_DEL, 0, 0, -1, 0, SOFT_KEY_FLAGS))
        }
    }
    if (deleted && deletedGrapheme.isNotEmpty()) {
        if (deletedGrapheme.all { it.isLetter() || it in "'’-" }) {
            if (activeDeleteBuffer.isEmpty() && trailingWordBeforeDelete.length >= 3) {
                val ctxBefore = tailBeforeDelete.dropLast(trailingWordBeforeDelete.length)
                noteDeletedWordCandidate(host, trailingWordBeforeDelete, ctxBefore)
            }
            activeDeleteBuffer.insert(0, deletedGrapheme)
        } else if (deletedGrapheme.all(Char::isWhitespace)) {
            activeDeleteBuffer.clear()
        }
        // Same label/banner mechanism as other edits; tapping the chip
        // restores the deleted grapheme via performUndoWithSideEffects().
        recordVoiceCommitManualEdit(host, target)
        recordEditorUndo(
            host = host,
            target = target,
            beforeText = deletedGrapheme,
            afterText = "",
            reason = UndoReason.BULK_DELETE,
            label = host.defaultUndoLabel()
        )
    }
    refreshContextAndSuggestions(host, target)
}

/**
 * Rapid hold-repeat Backspace deletes one grapheme at a time and coalesces all deleted
 * graphemes into [pendingSwipeDeletedChunks] so releasing Backspace creates a single Undo
 * banner instead of spamming 15+ individual single-char snapshots.
 */

internal fun TextInputCoordinator.handleHoldBackspaceCharImpl(host: TextInputHost, target: TextTarget): Boolean {
    pendingSuggestionSpace = null
    lastSpaceTapUptimeMs = 0L
    pendingSmartUndoPair = null
    val selected = target.getSelectedText()
    if (selected.isNotEmpty()) {
        finishComposing(target)
        if (target.commitText("", 1)) {
            recordEditorUndo(
                host = host,
                target = target,
                beforeText = selected,
                afterText = "",
                reason = UndoReason.BULK_DELETE,
                label = UndoLabels.format(host.currentPrefs.activeLocale, UndoLabelKind.RESTORE_SELECTION)
            )
            refreshContextAndSuggestions(host, target)
            return true
        }
        return false
    }
    finishComposing(target)
    val tailBeforeDelete = trimLeadingPartialGrapheme(target.getTextBeforeCursor(64))
    if (tailBeforeDelete.isEmpty() && target.getSelectionStart() == 0) {
        return false
    }
    val deletedGrapheme = if (tailBeforeDelete.isEmpty()) {
        ""
    } else {
        tailBeforeDelete.takeLast(lastGraphemeClusterLength(tailBeforeDelete).coerceAtLeast(1))
    }
    val deleted = if (deletedGrapheme.isNotEmpty()) {
        target.deleteBeforeText(deletedGrapheme)
    } else if (target.deleteLastGrapheme()) {
        true
    } else {
        false
    }
    if (deleted && deletedGrapheme.isNotEmpty()) {
        pendingSwipeDeletedChunks.add(0, deletedGrapheme)
        pendingHoldCharCount++
    }
    return deleted
}

/**
 * Gboard-style live-selection swipe-backspace:
 * - [deltaWords] < 0 extends the editor selection one word to the left.
 * - [deltaWords] > 0 shrinks the editor selection one word back to the right (can cancel cleanly).
 * Falls back to immediate word deletion on editors where [TextTarget.getSelectionStart] is unavailable.
 */

internal fun TextInputCoordinator.adjustBackspaceSwipeSelectionImpl(target: TextTarget, deltaWords: Int) {
    if (deltaWords == 0) return
    finishComposing(target)
    pendingSmartUndoPair = null
    pendingSwipeWordUndo = null
    pendingSuggestionSpace = null
    lastSpaceTapUptimeMs = 0L

    if (swipeSelectionUsedFallback) {
        if (deltaWords < 0) deletePreviousWordStep(target)
        return
    }

    if (swipeSelectionAnchorEnd < 0) {
        if (deltaWords > 0) return
        val cursorPos = target.getSelectionStart()
        if (cursorPos == null || target.getSelectedText().isNotEmpty()) {
            swipeSelectionUsedFallback = true
            deletePreviousWordStep(target)
            return
        }
        swipeSelectionAnchorEnd = cursorPos
        swipeSelectionStarts.clear()
    }

    if (deltaWords < 0) {
        val currentStart = swipeSelectionStarts.lastOrNull() ?: swipeSelectionAnchorEnd
        if (currentStart <= 0) return
        val before = target.getTextBeforeCursor(minOf(60, currentStart))
        val slice = findWordDeleteSlice(before) ?: return
        val nextStart = (currentStart - slice.length).coerceAtLeast(0)
        if (nextStart == currentStart) return
        if (target.setSelection(nextStart, swipeSelectionAnchorEnd)) {
            swipeSelectionStarts.add(nextStart)
        } else {
            // Editor rejected setSelection -> gracefully fall back to direct word deletion
            swipeSelectionAnchorEnd = -1
            swipeSelectionStarts.clear()
            swipeSelectionUsedFallback = true
            deletePreviousWordStep(target)
        }
    } else {
        if (swipeSelectionStarts.isEmpty()) return
        val nextStart = if (swipeSelectionStarts.size >= 2) {
            swipeSelectionStarts[swipeSelectionStarts.lastIndex - 1]
        } else {
            swipeSelectionAnchorEnd
        }
        if (target.setSelection(nextStart, swipeSelectionAnchorEnd)) {
            swipeSelectionStarts.removeAt(swipeSelectionStarts.lastIndex)
        }
    }
}

/**
 * Cancels an active live-selection swipe-backspace without deleting highlighted text,
 * collapsing the selection back to the original cursor position.
 */

internal fun TextInputCoordinator.cancelBackspaceSwipeSelectionImpl(host: TextInputHost, target: TextTarget?) {
    val anchor = swipeSelectionAnchorEnd
    val hadSelection = swipeSelectionStarts.isNotEmpty()
    swipeSelectionAnchorEnd = -1
    swipeSelectionStarts.clear()
    swipeSelectionUsedFallback = false
    if (hadSelection && anchor >= 0 && target != null) {
        target.setSelection(anchor, anchor)
    }
    if (pendingSwipeDeletedChunks.isNotEmpty()) {
        finishBackspaceSwipe(host, target ?: return)
    }
}


internal fun TextInputCoordinator.commitBackspaceSwipeSelectionImpl(host: TextInputHost, target: TextTarget) {
    if (swipeSelectionUsedFallback) {
        swipeSelectionUsedFallback = false
        finishBackspaceSwipe(host, target)
        return
    }
    val wordCount = swipeSelectionStarts.size
    swipeSelectionAnchorEnd = -1
    swipeSelectionStarts.clear()
    if (wordCount == 0) {
        refreshContextAndSuggestions(host, target, force = true)
        return
    }
    val selected = target.getSelectedText()
    if (selected.isEmpty()) {
        refreshContextAndSuggestions(host, target, force = true)
        return
    }
    val ctxBefore = target.getTextBeforeCursor(24)
    if (target.commitText("", 1)) {
        val activeLocale = host.currentPrefs.activeLocale
        val isPrivate = host.editorSnapshot.privateEditor || host.currentPrefs.incognitoMode
        val trimmed = selected.trim()
        if (!isPrivate && wordCount == 1 && trimmed.isNotEmpty() && !trimmed.any(Char::isWhitespace)) {
            noteDeletedWordCandidate(host, trimmed, ctxBefore)
        }
        recordVoiceCommitManualEdit(host, target)
        val label = UndoLabels.format(activeLocale, UndoLabelKind.RESTORE_WORDS, count = wordCount)
        recordEditorUndo(
            host = host,
            target = target,
            beforeText = selected,
            afterText = "",
            reason = UndoReason.BULK_DELETE,
            label = label
        )
    }
    refreshContextAndSuggestions(host, target, force = true)
}


internal fun TextInputCoordinator.finishBackspaceSwipeImpl(host: TextInputHost, target: TextTarget) {
    if (pendingSwipeDeletedChunks.isEmpty()) return
    val singleDeleted = if (pendingSwipeDeletedChunks.size == 1) pendingSwipeDeletedChunks.first().trim() else null
    val ctxBeforeSwipe = if (singleDeleted != null) target.getTextBeforeCursor(24) else ""
    val activeLocale = host.currentPrefs.activeLocale
    val isPrivate = host.editorSnapshot.privateEditor || host.currentPrefs.incognitoMode
    val banner = finishWordDeleteUndo(target, privateEditor = isPrivate, locale = activeLocale)
    if (!isPrivate && singleDeleted != null && !singleDeleted.any(Char::isWhitespace)) {
        noteDeletedWordCandidate(host, singleDeleted, ctxBeforeSwipe)
    }
    recordVoiceCommitManualEdit(host, target)
    host.updateUiState {
        it.copy(proactiveUndo = if (isPrivate) null else (banner ?: undoManager.activeBanner()))
    }
    refreshContextAndSuggestions(host, target, force = true)
}


internal fun TextInputCoordinator.deletePreviousWordWithUndoImpl(host: TextInputHost, target: TextTarget) {
    deletePreviousWordStep(target)
    finishBackspaceSwipe(host, target)
}


internal fun TextInputCoordinator.moveCursor2DImpl(
    target: TextTarget,
    dx: Int,
    @Suppress("UNUSED_PARAMETER") dy: Int,
    locale: String = "en"
) {
    moveCursorLogical(target, RtlBehavior.cursorDeltaForSwipe(locale, dx))
}


internal fun TextInputCoordinator.moveCursorLogicalImpl(target: TextTarget, dx: Int) {
    if (dx == 0) return
    finishComposing(target)
    pendingSmartUndoPair = null
    pendingSwipeWordUndo = null
    pendingSuggestionSpace = null
    lastSpaceTapUptimeMs = 0L

    // Prefer direct setSelection() when surrounding cursor offsets are available so Compose,
    // Chrome WebView, and rich editors move reliably without dropped DPAD key events.
    val selStart = target.getSelectionStart()
    if (selStart != null && target.getSelectedText().isEmpty()) {
        var remainingSteps = abs(dx)
        var utf16Delta = 0
        if (dx > 0) {
            val after = target.getTextAfterCursor(maxOf(64, abs(dx) * 16))
            var pos = 0
            while (remainingSteps > 0 && pos < after.length) {
                val stepLen = firstGraphemeClusterLength(after.substring(pos))
                pos += stepLen
                remainingSteps--
            }
            utf16Delta = pos
        } else {
            val before = trimLeadingPartialGrapheme(target.getTextBeforeCursor(maxOf(64, abs(dx) * 16)))
            var pos = before.length
            while (remainingSteps > 0 && pos > 0) {
                val stepLen = lastGraphemeClusterLength(before.substring(0, pos))
                pos -= stepLen
                remainingSteps--
            }
            utf16Delta = pos - before.length
        }
        if (utf16Delta != 0) {
            val newPos = (selStart + utf16Delta).coerceAtLeast(0)
            if (target.setSelection(newPos, newPos)) {
                return
            }
        } else if (dx < 0 && selStart == 0) {
            return
        } else if (dx > 0 && target.getTextAfterCursor(1).isEmpty()) {
            return
        }
    }

    val hCode = if (dx > 0) KeyEvent.KEYCODE_DPAD_RIGHT else KeyEvent.KEYCODE_DPAD_LEFT
    repeat(abs(dx)) {
        val now = uptimeMsProvider()
        target.sendKeyEvent(KeyEvent(now, now, KeyEvent.ACTION_DOWN, hCode, 0, 0, -1, 0, SOFT_KEY_FLAGS))
        target.sendKeyEvent(KeyEvent(now, now, KeyEvent.ACTION_UP, hCode, 0, 0, -1, 0, SOFT_KEY_FLAGS))
    }
}


internal fun TextInputCoordinator.performTextEditActionImpl(host: TextInputHost, target: TextTarget, action: TextEditAction) {
    finishComposing(target)
    val selecting = host.uiState.textEditSelectionActive
    val metaShift = if (selecting) KeyEvent.META_SHIFT_ON or KeyEvent.META_SHIFT_LEFT_ON else 0
    fun sendNav(code: Int, meta: Int = metaShift) {
        val now = uptimeMsProvider()
        if (selecting) {
            target.sendKeyEvent(KeyEvent(now, now, KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_SHIFT_LEFT, 0, meta, -1, 0, SOFT_KEY_FLAGS))
        }
        target.sendKeyEvent(KeyEvent(now, now, KeyEvent.ACTION_DOWN, code, 0, meta, -1, 0, SOFT_KEY_FLAGS))
        target.sendKeyEvent(KeyEvent(now, now, KeyEvent.ACTION_UP, code, 0, meta, -1, 0, SOFT_KEY_FLAGS))
        if (selecting) {
            target.sendKeyEvent(KeyEvent(now, now, KeyEvent.ACTION_UP, KeyEvent.KEYCODE_SHIFT_LEFT, 0, 0, -1, 0, SOFT_KEY_FLAGS))
        }
    }

    when (action) {
        TextEditAction.LEFT -> sendNav(KeyEvent.KEYCODE_DPAD_LEFT)
        TextEditAction.RIGHT -> sendNav(KeyEvent.KEYCODE_DPAD_RIGHT)
        TextEditAction.UP -> sendNav(KeyEvent.KEYCODE_DPAD_UP)
        TextEditAction.DOWN -> sendNav(KeyEvent.KEYCODE_DPAD_DOWN)
        TextEditAction.LINE_START -> sendNav(KeyEvent.KEYCODE_MOVE_HOME)
        TextEditAction.LINE_END -> sendNav(KeyEvent.KEYCODE_MOVE_END)
        TextEditAction.SELECT_ALL -> target.performContextMenuAction(android.R.id.selectAll)
        TextEditAction.COPY -> target.performContextMenuAction(android.R.id.copy)
        TextEditAction.CUT -> target.performContextMenuAction(android.R.id.cut)
        TextEditAction.PASTE -> {
            target.performContextMenuAction(android.R.id.paste)
            pastedSkipAnchor = target.readUndoAnchor()
            profileLearningController.clear()
        }
        TextEditAction.REDO -> performRedoWithSideEffects(host, target)
    }
    refreshContextAndSuggestions(host, target)
}


internal fun TextInputCoordinator.performRedoWithSideEffectsImpl(host: TextInputHost, target: TextTarget?): Boolean {
    if (host.editorSnapshot.privateEditor || target == null) return false
    val redone = performRedo(target, privateEditor = host.editorSnapshot.privateEditor) ||
        target.performContextMenuAction(android.R.id.redo)
    if (redone) {
        host.updateUiState { it.copy(proactiveUndo = undoManager.activeBanner()) }
        refreshContextAndSuggestions(host, target)
    }
    return redone
}

