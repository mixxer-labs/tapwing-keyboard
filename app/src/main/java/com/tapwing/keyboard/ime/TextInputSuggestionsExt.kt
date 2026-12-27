// SPDX-License-Identifier: GPL-3.0-or-later

package com.tapwing.keyboard.ime

import com.tapwing.keyboard.dictionary.SuggestionChip
import com.tapwing.keyboard.dictionary.SuggestionEngine
import com.tapwing.keyboard.undo.UndoAnchor
import com.tapwing.keyboard.undo.UndoReason

internal fun TextInputCoordinator.applySuggestionChipImpl(host: TextInputHost, target: TextTarget, chip: SuggestionChip) {
    val editor = host.editorSnapshot
    val prefs = host.currentPrefs
    if (editor.privateEditor || chip !in host.uiState.suggestions) return
    if (target.getSelectedText().isNotEmpty()) return
    finishComposing(target)
    pendingSmartUndoPair = null
    pendingSwipeWordUndo = null
    val fullBefore = target.getTextBeforeCursor(160)
    val fullAfter = target.getTextAfterCursor(32)
    val before = if (chip.replaceCharCount > 0) {
        if (fullBefore.length < chip.replaceCharCount) return
        fullBefore.takeLast(chip.replaceCharCount)
    } else ""
    if (before.length != chip.replaceCharCount) return
    val afterWord = if (chip.replaceCharCount > 0 && !chip.isEmoji && !chip.isMath && !chip.isGrammarFix) {
        fullAfter.takeWhile { it.isLetterOrDigit() || it == '\'' || it == '-' || it == '_' }
    } else ""
    val remainingAfter = fullAfter.drop(afterWord.length)
    val nextCharSuppressesSpace = remainingAfter.firstOrNull()?.let { ch ->
        ch.isWhitespace() || ch.toString() in PUNCTUATION_OUTPUTS
    } == true
    val contextBefore = if (editor.languageToolsAllowed) {
        fullBefore.dropLast(before.length)
    } else ""
    val shouldAppendSpace = chip.appendSpace && !chip.isEmoji && !chip.isMath && !nextCharSuppressesSpace
    val insertion = if (shouldAppendSpace) "${chip.text} " else chip.text
    val originalReplaced = before + afterWord
    if (!target.replaceText(before.length, afterWord.length, originalReplaced, insertion)) return

    pendingSuggestionSpace = if (insertion.endsWith(" ") && !chip.isEmoji && !chip.isMath) target.readUndoAnchor() else null
    val saved = (chip.text.length - originalReplaced.length).coerceAtLeast(0)
    val stats = host.statsStoreOrNull()
    if (chip.isShortcut) {
        stats?.recordSnippetInserted(chip.text.length, editor.privateEditor || prefs.incognitoMode)
    } else if (!chip.isEmoji && !chip.isMath) {
        stats?.recordSuggestionAccepted(saved, editor.privateEditor || prefs.incognitoMode)
    }

    val dict = host.dictionaryStoreOrNull()
    if (chip.isSmartFill && chip.smartFieldType != null) {
        dict?.recordProfileSelection(
            fieldType = chip.smartFieldType,
            value = chip.text,
            appPackage = if (prefs.perAppLearningEnabled) editor.packageName else null,
            learningEnabled = prefs.learningEnabled && prefs.smartProfileAutoLearn,
            incognito = prefs.incognitoMode
        )
    } else if (editor.languageToolsAllowed && !chip.isEmoji && !chip.isMath && !chip.isShortcut && !chip.isGrammarFix) {
        val cleanWord = chip.text.trim()
        val atStart = SuggestionEngine.isAtSentenceStart(contextBefore, "")
        val (prev1, prev2) = SuggestionEngine.extractPreviousTwoWords(contextBefore)
        val detectedLocale = SuggestionEngine.detectSentenceLocale(
            primaryLocale = prefs.activeLocale,
            secondaryLocales = secondaryLocales(prefs),
            prevWord = prev1,
            prevTwoWord = prev2,
            currentWord = cleanWord,
            dictionaryStore = dict
        )
        dict?.recordTypedWord(
            word = cleanWord,
            previousWord = prev1.takeIf { it.isNotEmpty() },
            learningEnabled = prefs.learningEnabled,
            incognito = prefs.incognitoMode,
            previousTwoWord = prev2.takeIf { it.isNotEmpty() },
            wasSentenceStart = atStart,
            locale = detectedLocale,
            appPackage = if (prefs.perAppLearningEnabled) editor.packageName else null
        )
        maybeLearnFromManualWordReplacement(
            host = host,
            dict = dict,
            prefixBeforeReplacement = contextBefore,
            replacementWord = cleanWord,
            detectedLocale = detectedLocale
        )
    }

    if (editor.languageToolsAllowed && before.isNotEmpty() && chip.isCorrection) {
        dict?.recordChosenCorrection(
            mistypedWord = before,
            chosenWord = chip.text,
            learningEnabled = prefs.learningEnabled,
            incognito = prefs.incognitoMode
        )
        if (before.lowercase() in host.lastVoiceInsertedWords()) {
            dict?.recordVoiceCorrection(
                heardWord = before,
                correctedWord = chip.text,
                learningEnabled = prefs.learningEnabled,
                incognito = prefs.incognitoMode
            )
        }
    }

    if (before.isNotEmpty()) {
        recordVoiceCommitManualEdit(host, target)
        maybeEmitVoiceCommitDiff(host, target, VoiceCommitDiffReason.MANUAL_EDIT)
    }
    recordEditorUndo(
        host = host,
        target = target,
        beforeText = originalReplaced,
        afterText = insertion,
        reason = if (chip.isCorrection) UndoReason.AUTOCORRECT else UndoReason.INSERT,
        label = UndoLabels.format(prefs.activeLocale, UndoLabelKind.UNDO_SUGGESTION)
    )
    refreshContextAndSuggestions(host, target)
}


internal fun TextInputCoordinator.recordEditorUndoImpl(
    host: TextInputHost,
    target: TextTarget,
    beforeText: String,
    afterText: String,
    reason: UndoReason,
    label: String,
    originalCorrectionWord: String? = null
) {
    if (host.editorSnapshot.privateEditor || host.currentPrefs.incognitoMode) {
        voiceCommitDiffTracker.clear()
        lastVoiceDiffLearningAllowed = false
        return
    }
    if (reason == UndoReason.VOICE_INSERT) {
        captureVoiceCommitSnapshot(host, target, afterText)
    }
    val anchor = target.readUndoAnchor() ?: return
    if (anchor.selected.isNotEmpty()) return
    undoManager.record(
        beforeText,
        afterText,
        reason,
        label,
        anchor = anchor,
        originalCorrectionWord = originalCorrectionWord
    )
    host.updateUiState { it.copy(proactiveUndo = undoManager.activeBanner()) }
}

/**
 * Attaches the raw dictation transcript to the just-recorded voice undo
 * snapshot so the strip can offer the 1-tap raw-text swap. Privacy: the
 * undo snapshot itself is already blocked in private/incognito editors.
 */

internal fun TextInputCoordinator.attachRawTranscriptImpl(host: TextInputHost, rawTranscript: String, showingRaw: Boolean = false) {
    if (undoManager.attachRawTranscript(rawTranscript, showingRaw)) {
        host.updateUiState { it.copy(proactiveUndo = undoManager.activeBanner()) }
    }
}


internal fun TextInputCoordinator.performUndoWithSideEffectsImpl(
    host: TextInputHost,
    target: TextTarget?,
    smartBackspace: Boolean = false,
    allowHostUndo: Boolean = false
): Boolean {
    val editor = host.editorSnapshot
    if (editor.privateEditor || (smartBackspace && pendingSmartUndoPair == null)) return false
    if (target == null) return false
    val snapshot = if (undoManager.canUndo()) target.readUndoAnchor()?.let(undoManager::matchingUndo) else null
    if (snapshot == null) {
        if (smartBackspace) {
            val pair = pendingSmartUndoPair ?: return false
            val expectedAfter = pair.second + " "
            val actualAfter = target.getTextBeforeCursor(expectedAfter.length)
            if (actualAfter != expectedAfter) return false
            if (!target.replaceText(expectedAfter.length, 0, expectedAfter, pair.first)) return false
            sessionRejectedCorrections += (pair.first.lowercase() to pair.second.lowercase())
            pendingSmartUndoPair = null
            pendingSuggestionSpace = null
            lastSpaceTapUptimeMs = 0L
            refreshContextAndSuggestions(host, target)
            return true
        }
        undoManager.dismissBanner()
        host.updateUiState { it.copy(proactiveUndo = null) }
        val undone = allowHostUndo && target.performContextMenuAction(android.R.id.undo)
        if (undone) refreshContextAndSuggestions(host, target)
        return undone
    }
    if (smartBackspace && (snapshot.reason != UndoReason.AUTOCORRECT ||
            pendingSmartUndoPair == null || !snapshot.afterText.endsWith(" "))
    ) {
        return false
    }
    val actual = if (snapshot.afterText.isEmpty()) "" else target.getTextBeforeCursor(snapshot.afterText.length)
    if (actual != snapshot.afterText) return false
    val original = if (smartBackspace) snapshot.beforeText.removeSuffix(" ") else snapshot.beforeText
    if (!target.replaceText(snapshot.afterText.length, 0, snapshot.afterText, original)) return false

    undoManager.popUndo()
    host.updateUiState { it.copy(proactiveUndo = undoManager.activeBanner()) }
    pendingSmartUndoPair = null
    pendingSuggestionSpace = null
    lastSpaceTapUptimeMs = 0L
    val prefs = host.currentPrefs
    if (snapshot.reason == UndoReason.AUTOCORRECT) {
        val rejectedWord = snapshot.originalCorrectionWord ?: snapshot.beforeText.trim()
        val rejectedTarget = snapshot.afterText.trim().takeIf { it.isNotEmpty() }
        if (rejectedWord.isNotEmpty() && rejectedTarget != null) {
            sessionRejectedCorrections += (rejectedWord.lowercase() to rejectedTarget.lowercase())
        }
        val learned = lastAutoLearnedCorrection
        if (learned != null && rejectedTarget != null && learned.targetWord.equals(rejectedTarget, ignoreCase = true)) {
            host.dictionaryStoreOrNull()?.rollbackAutoLearnedCorrection(
                targetWord = learned.targetWord,
                previousWord = learned.previousWord,
                previousTwoWord = learned.previousTwoWord,
                appPackage = learned.appPackage
            )
            lastAutoLearnedCorrection = null
        }
        if (editor.languageToolsAllowed && rejectedWord.isNotEmpty()) {
            host.dictionaryStoreOrNull()?.recordCorrectionRejected(
                originalWord = rejectedWord,
                learningEnabled = prefs.learningEnabled,
                incognito = prefs.incognitoMode,
                rejectedTarget = rejectedTarget
            )
        }
    }
    if (snapshot.reason == UndoReason.VOICE_INSERT) {
        clearVoiceCommitSnapshot()
    } else {
        observeVoiceCommitText(host, target)
    }
    if (snapshot.reason == UndoReason.AI_REWRITE) host.onResetWritingRequest()
    refreshContextAndSuggestions(host, target)
    return true
}


internal fun TextInputCoordinator.insertEmojiImpl(host: TextInputHost, target: TextTarget?, emoji: String) {
    val prefs = host.currentPrefs
    val dict = host.dictionaryStoreOrNull()
    if (host.editorSnapshot.languageToolsAllowed && lastWordBeforeEmoji.isNotEmpty()) {
        dict?.recordEmojiAfterWord(
            word = lastWordBeforeEmoji,
            emoji = emoji,
            learningEnabled = prefs.learningEnabled,
            incognito = prefs.incognitoMode
        )
    }
    val emojiLearningAllowed = prefs.learningEnabled &&
        host.editorSnapshot.languageToolsAllowed &&
        !host.editorSnapshot.privateEditor &&
        !prefs.incognitoMode
    dict?.recordRecentEmoji(
        emoji = emoji,
        learningEnabled = emojiLearningAllowed,
        incognito = prefs.incognitoMode || !emojiLearningAllowed
    )
    dict?.recordEmojiSkinTone(
        emoji = emoji,
        incognito = prefs.incognitoMode || !emojiLearningAllowed
    )
    host.updateUiState {
        it.copy(
            recentEmojis = dict?.listRecentEmojis() ?: it.recentEmojis,
            emojiSkinTones = dict?.listEmojiSkinTones() ?: it.emojiSkinTones
        )
    }
    finishComposing(target)
    target?.commitText(emoji, 1)
    pendingSmartUndoPair = null
    pendingSuggestionSpace = null
    refreshContextAndSuggestions(host, target)
}


internal fun TextInputCoordinator.handleLongPressSuggestionImpl(host: TextInputHost, target: TextTarget?, chip: SuggestionChip) {
    val prefs = host.currentPrefs
    if (host.editorSnapshot.privateEditor || prefs.incognitoMode) return
    if (chip.isEmoji || chip.isMath || chip.isShortcut || chip.isGrammarFix) return
    val dict = host.dictionaryStoreOrNull() ?: return
    if (chip.isSmartFill && chip.smartFieldType != null) {
        dict.removeLearnedProfileValue(chip.smartFieldType, chip.text)
    } else {
        dict.removeLearnedWord(chip.text)
    }
    refreshContextAndSuggestions(host, target, force = true)
}


internal fun TextInputCoordinator.handleForgetSuggestionImpl(host: TextInputHost, target: TextTarget?, chip: SuggestionChip) {
    val prefs = host.currentPrefs
    if (host.editorSnapshot.privateEditor || prefs.incognitoMode) return
    if (chip.isEmoji || chip.isMath || chip.isShortcut || chip.isGrammarFix) return
    val dict = host.dictionaryStoreOrNull() ?: return
    if (chip.isSmartFill && chip.smartFieldType != null) {
        dict.removeLearnedProfileValue(chip.smartFieldType, chip.text)
    } else {
        dict.forgetLearnedWordOnly(chip.text)
    }
    refreshContextAndSuggestions(host, target, force = true)
}

/**
 * Replaces the trailing line before the cursor with [translatedText] (or commits it when
 * the current line is empty), always closing any active or external composing span, using
 * codepoint-safe replacement, and recording an [UndoReason.AI_REWRITE] snapshot.
 */

internal fun TextInputCoordinator.applyInlineTranslationImpl(
    host: TextInputHost,
    target: TextTarget?,
    translatedText: String,
    undoLabel: String
): Boolean {
    if (target == null || translatedText.isBlank()) return false
    finishComposing(target)
    target.finishComposingText()
    pendingSmartUndoPair = null
    pendingSuggestionSpace = null
    pendingSwipeWordUndo = null
    val beforeRaw = target.getSurroundingSnapshot(240, 0).before
    val trailingLine = beforeRaw.substringAfterLast('\n')
    return if (trailingLine.isNotEmpty()) {
        val replaced = target.replaceText(trailingLine.length, 0, trailingLine, translatedText)
        if (replaced) {
            recordEditorUndo(
                host = host,
                target = target,
                beforeText = trailingLine,
                afterText = translatedText,
                reason = UndoReason.AI_REWRITE,
                label = undoLabel
            )
            refreshContextAndSuggestions(host, target)
        }
        replaced
    } else {
        commitTextWithUndo(host, target, translatedText, UndoReason.AI_REWRITE, undoLabel)
    }
}


internal fun TextInputCoordinator.commitTextWithUndoImpl(
    host: TextInputHost,
    target: TextTarget?,
    text: String,
    reason: UndoReason = UndoReason.INSERT,
    label: String = host.defaultUndoLabel(),
    addSpace: Boolean = true,
    recordUndo: Boolean = true,
    suppressLearning: Boolean = false
): Boolean {
    if (text.isEmpty() || target == null) return false
    finishComposing(target)
    val snapshot = target.getSurroundingSnapshot(beforeChars = 1, afterChars = 0)
    val selected = snapshot.selected
    val before = snapshot.before
    val needsSpace = addSpace && selected.isEmpty() && before.isNotEmpty() &&
        !before.last().isWhitespace() && !text.first().isWhitespace()
    val insertion = if (needsSpace) " $text" else text
    if (!target.commitText(insertion, 1)) return false
    if (suppressLearning) {
        pastedSkipAnchor = target.readUndoAnchor()
        profileLearningController.clear()
    }
    if (recordUndo) {
        recordEditorUndo(host, target, selected, insertion, reason, label)
    }
    if (!suppressLearning) {
        refreshContextAndSuggestions(host, target)
    } else {
        // Keep UI suggestions in sync without staging pasted content into ProfileLearningStore.
        val editor = host.editorSnapshot
        if (editor.hasSmartField) {
            host.updateUiState { it.copy(suggestions = emptyList(), isTyping = false) }
        } else {
            refreshContextAndSuggestions(host, target)
            profileLearningController.clear()
        }
    }
    return true
}


