// SPDX-License-Identifier: GPL-3.0-or-later

package com.tapwing.keyboard.ime

import android.text.InputType
import android.view.inputmethod.EditorInfo
import com.tapwing.keyboard.data.AutoCorrectStrength
import com.tapwing.keyboard.data.KeyboardLocales
import com.tapwing.keyboard.dictionary.KeyCenter
import com.tapwing.keyboard.dictionary.LoadedDictionaryPack
import com.tapwing.keyboard.dictionary.SuggestionEngine
import com.tapwing.keyboard.ui.keyboard.KeyboardLayoutPage
import com.tapwing.keyboard.ui.keyboard.KeyboardPanelMode
import com.tapwing.keyboard.ui.keyboard.ShiftState
import com.tapwing.keyboard.undo.UndoAnchor
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

internal fun TextInputCoordinator.isExpectedBackspaceSwipeSelectionUpdateImpl(newSelStart: Int, newSelEnd: Int): Boolean {
    val anchor = swipeSelectionAnchorEnd
    if (anchor < 0) return false
    val normStart = minOf(newSelStart, newSelEnd)
    val normEnd = maxOf(newSelStart, newSelEnd)
    return normEnd == anchor && normStart in swipeSelectionStarts
}


internal fun TextInputCoordinator.onSelectionChangedImpl(
    host: TextInputHost,
    target: TextTarget?,
    oldSelStart: Int,
    oldSelEnd: Int,
    newSelStart: Int,
    newSelEnd: Int,
    candidatesStart: Int = -1,
    candidatesEnd: Int = -1
) {
    if (!isVoiceDiffAllowed(host)) {
        voiceCommitDiffTracker.clear()
    } else if (oldSelStart != newSelStart || oldSelEnd != newSelEnd) {
        val jumpEvent = voiceCommitDiffTracker.onSelectionChanged(
            newSelStart = newSelStart,
            newSelEnd = newSelEnd,
            editorGeneration = host.editorSnapshot.generation,
            learningEnabled = host.currentPrefs.learningEnabled,
            incognitoMode = host.currentPrefs.incognitoMode,
            privateEditor = host.editorSnapshot.privateEditor,
            languageToolsAllowed = host.editorSnapshot.languageToolsAllowed
        )
        if (jumpEvent != null) {
            onVoiceCommitDiff?.invoke(jumpEvent)
        }
    }
    if (oldSelStart == newSelStart && oldSelEnd == newSelEnd) {
        // Still clear stale composing state if cursor offset is unchanged after an in-place replacement
        if (composingActive && composingWord.isNotEmpty() &&
            target?.getTextBeforeCursor(composingWord.length) != composingWord.toString()
        ) {
            composingWord.clear()
            composingActive = false
        }
        return
    }
    val isActiveComposingUpdate = composingActive &&
        candidatesStart >= 0 &&
        candidatesEnd >= candidatesStart &&
        newSelStart == candidatesEnd &&
        newSelEnd == candidatesEnd
    if (!isActiveComposingUpdate) {
        composingWord.clear()
        composingActive = false
    }
    val expectedSelf = pendingSelfSelectionTarget
    val withinSelfWindow = pendingSelfSelectionUptimeMs > 0L &&
        (uptimeMsProvider() - pendingSelfSelectionUptimeMs) in 0L..250L
    val isSwipeSelectionUpdate = isExpectedBackspaceSwipeSelectionUpdate(newSelStart, newSelEnd)
    val isSelfSelectionUpdate = (withinSelfWindow &&
        newSelStart == newSelEnd &&
        (expectedSelf == null || newSelStart == expectedSelf)) || isSwipeSelectionUpdate
    pendingSelfSelectionTarget = null
    pendingSelfSelectionUptimeMs = 0L
    if (!isSelfSelectionUpdate) {
        lastSpaceTapUptimeMs = 0L
        pendingSmartUndoPair = null
        pendingSuggestionSpace = null
        pendingSwipeWordUndo = null
        swipeSelectionAnchorEnd = -1
        swipeSelectionStarts.clear()
        swipeSelectionUsedFallback = false
    }
    if (host.uiState.proactiveUndo != null &&
        target?.readUndoAnchor()?.let(undoManager::matchingUndo) == null
    ) {
        undoManager.dismissBanner()
        host.updateUiState { it.copy(proactiveUndo = null) }
    }
    if (host.uiState.panelMode == KeyboardPanelMode.KEYS) {
        refreshContextAndSuggestions(host, target)
    }
}


internal fun TextInputCoordinator.refreshContextAndSuggestionsImpl(host: TextInputHost, target: TextTarget?, force: Boolean = false) {
    val editor = host.editorSnapshot
    val prefs = host.currentPrefs
    if (!isVoiceDiffAllowed(host)) {
        voiceCommitDiffTracker.clear()
    }
    val snapshot = if (editor.privateEditor || (!editor.languageToolsAllowed && !editor.isEmailField && !editor.isUrlField && !editor.hasSmartField)) {
        null
    } else {
        target?.getSurroundingSnapshot(160, 120)
    }
    if (snapshot == null || snapshot.selected.isNotEmpty()) {
        suggestionJob?.cancel()
        suggestionJob = null
        suggestionGeneration.incrementAndGet()
        profileLearningController.clear()
        lastSuggestionKey = ""
        val nextShift = if (host.uiState.shiftState == ShiftState.ONCE && !manualShiftActive) {
            ShiftState.OFF
        } else {
            host.uiState.shiftState
        }
        host.updateUiState {
            it.copy(
                shiftState = nextShift,
                isTyping = false,
                suggestions = emptyList()
            )
        }
        return
    }
    val before = snapshot.before
    val afterWordSuffix = snapshot.after.takeWhile(::isWordChar)
    refreshPendingProfileSnapshot(host, before, snapshot.after)
    val noPersonalizedLearning =
        (editor.imeOptions and EditorInfo.IME_FLAG_NO_PERSONALIZED_LEARNING) != 0
    val isPowerSaveMode = host.uiState.isPowerSaveMode
    val contextKey = buildString(256) {
        append(prefs.activeLocale).append('|')
        append(prefs.incognitoMode).append('|')
        append(prefs.learningEnabled).append('|')
        append(prefs.perAppLearningEnabled).append('|')
        append(prefs.multilingualPredictions).append('|')
        for (i in prefs.enabledLocales.indices) {
            if (i > 0) append(',')
            append(prefs.enabledLocales[i])
        }
        append('|')
        append(prefs.candidateEmojiSuggestions).append('|')
        append(prefs.spellGrammarChips).append('|')
        append(prefs.inlineMathEnabled).append('|')
        append(prefs.blockOffensiveWords).append('|')
        append(prefs.bavarianTypingEnabled).append('|')
        append(prefs.naturalShortcutsEnabled).append('|')
        append(editor.privateEditor).append('|')
        append(editor.isPasswordField).append('|')
        append(noPersonalizedLearning).append('|')
        append(isPowerSaveMode).append('|')
        append(editor.languageToolsAllowed).append('|')
        append(editor.isEmailField).append('|')
        append(editor.isUrlField).append('|')
        append(editor.smartFieldType).append('|')
        append(prefs.smartFillEnabled).append('|')
        append(prefs.autoCapitalize).append('|')
        append(prefs.personalProfile.hashCode()).append('|')
        append(before).append('|')
        append(afterWordSuffix)
    }
    if (!force && contextKey == lastSuggestionKey) return
    lastSuggestionKey = contextKey

    val trailing = SuggestionEngine.extractTrailingWord(before)
    if (host.uiState.layoutPage == KeyboardLayoutPage.LETTERS && host.uiState.shiftState != ShiftState.CAPS_LOCK) {
        val inputType = editor.inputType
        val capsMode = if (prefs.autoCapitalize && inputType != 0 && target != null) {
            target.getCursorCapsMode(inputType)
        } else 0
        val fieldWantsAllCaps = (capsMode and InputType.TYPE_TEXT_FLAG_CAP_CHARACTERS) != 0
        val fieldWantsCap = (capsMode and (InputType.TYPE_TEXT_FLAG_CAP_WORDS or InputType.TYPE_TEXT_FLAG_CAP_SENTENCES)) != 0
        val preservedManual = manualShiftActive && host.uiState.shiftState == ShiftState.ONCE
        val shouldCap = when {
            preservedManual -> true
            !prefs.autoCapitalize -> false
            fieldWantsAllCaps -> true
            trailing.isNotEmpty() -> false
            fieldWantsCap -> true
            else -> (editor.languageToolsAllowed && SuggestionEngine.isAtSentenceStart(before)) ||
                (editor.hasSmartField && editor.smartFieldType.prefersLeadingCapitalization() && before.isBlank())
        }
        val nextShift = if (shouldCap) ShiftState.ONCE else ShiftState.OFF
        if (shouldCap && !preservedManual) {
            shiftActivatedByAutoCap = true
            lastManualShiftTapUptimeMs = 0L
        } else if (!shouldCap) {
            manualShiftActive = false
            shiftActivatedByAutoCap = false
            lastManualShiftTapUptimeMs = 0L
        }
        host.updateUiState { it.copy(shiftState = nextShift) }
    }

    val gen = suggestionGeneration.incrementAndGet()
    val editorGen = editor.generation
    val dictSnapshot = host.dictionaryStoreOrNull()?.takeUnless { prefs.incognitoMode }
    val secondarySnapshot = secondaryLocales(prefs)
    val offlinePackSnapshot = host.offlinePack(prefs.activeLocale)
    val secondaryOfflinePacksSnapshot = if (secondarySnapshot.isEmpty()) {
        emptyMap()
    } else {
        HashMap<String, LoadedDictionaryPack>(secondarySnapshot.size).apply {
            for (sec in secondarySnapshot) {
                host.offlinePack(sec)?.let { pack ->
                    put(KeyboardLocales.baseLang(sec), pack)
                }
            }
        }
    }
    val appPkgSnapshot = if (prefs.perAppLearningEnabled) editor.packageName else null
    val latestClipText = host.latestClipboardText()
    val staticNgramTableSnapshot = staticNgramTableProvider?.invoke(prefs.activeLocale)
    val trigramProviderSnapshot = trigramTableProvider
    val activeLocaleSnapshot = prefs.activeLocale
    val tapSnapshot = if (trailing.isNotEmpty() && currentWordTaps.size == trailing.length && lastLiveKeyCenters.isNotEmpty()) {
        ArrayList(currentWordTaps)
    } else {
        emptyList()
    }
    val keyCentersSnapshot = if (tapSnapshot.isNotEmpty()) lastLiveKeyCenters else emptyList()
    val needTouchOffsets = tapSnapshot.isNotEmpty() && !editor.privateEditor && !editor.isPasswordField &&
        !prefs.incognitoMode && !noPersonalizedLearning
    val touchProviderSnapshot = if (needTouchOffsets) touchOffsetStoreProvider else null

    suggestionJob?.cancel()
    suggestionJob = host.scope.launch {
        val nextSuggestions = withContext(Dispatchers.Default) {
            ensureActive()
            // Load trigram assets & personal touch offsets strictly off the main/IME thread.
            val trigramTableSnapshot = trigramProviderSnapshot?.invoke(activeLocaleSnapshot)
            ensureActive()
            val offsetsSnapshot = touchProviderSnapshot?.invoke()?.offsetsSnapshot().orEmpty()
            ensureActive()
            SuggestionEngine.suggestionsFor(
                textBeforeCursor = before,
                locale = activeLocaleSnapshot,
                includeEmoji = prefs.candidateEmojiSuggestions,
                includeGrammarChips = prefs.spellGrammarChips,
                includeMath = prefs.inlineMathEnabled,
                dictionaryStore = dictSnapshot,
                secondaryLocales = secondarySnapshot,
                isEmailField = editor.isEmailField,
                isUrlField = editor.isUrlField,
                offlinePack = offlinePackSnapshot,
                appPackage = appPkgSnapshot,
                latestClipboardText = latestClipText,
                userName = prefs.snippetUserName,
                userEmail = prefs.snippetUserEmail,
                smartFieldType = editor.smartFieldType,
                personalProfile = prefs.personalProfile,
                smartFillEnabled = prefs.smartFillEnabled,
                blockOffensiveWords = prefs.blockOffensiveWords,
                bavarianEnabled = prefs.bavarianTypingEnabled,
                includeNaturalShortcuts = prefs.naturalShortcutsEnabled && !editor.privateEditor && !prefs.incognitoMode,
                secondaryOfflinePacks = secondaryOfflinePacksSnapshot,
                staticNgramTable = staticNgramTableSnapshot,
                staticNgramProvider = staticNgramTableProvider,
                privateEditor = editor.privateEditor,
                incognitoMode = prefs.incognitoMode,
                isPasswordField = editor.isPasswordField,
                noPersonalizedLearning = noPersonalizedLearning,
                isPowerSaveMode = isPowerSaveMode,
                tapSamples = tapSnapshot,
                liveKeyCenters = keyCentersSnapshot,
                personalTouchOffsets = offsetsSnapshot,
                autoCorrectStrength = if (prefs.autoCorrect) prefs.autoCorrectStrength else AutoCorrectStrength.OFF,
                trigramTable = trigramTableSnapshot
            )
        }
        if (suggestionGeneration.get() == gen && host.editorSnapshot.generation == editorGen) {
            host.updateUiState {
                it.copy(
                    suggestions = nextSuggestions,
                    isTyping = trailing.isNotEmpty() || editor.isEmailField || editor.isUrlField ||
                        nextSuggestions.any { chip -> chip.isSmartFill }
                )
            }
        }
    }
}
