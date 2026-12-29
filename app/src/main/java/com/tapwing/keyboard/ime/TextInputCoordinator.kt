// SPDX-License-Identifier: GPL-3.0-or-later

package com.tapwing.keyboard.ime

import android.os.SystemClock
import android.text.InputType
import android.view.KeyEvent
import com.tapwing.keyboard.data.SmartFieldType
import com.tapwing.keyboard.data.TapwingPrefs
import com.tapwing.keyboard.data.TypingStatsStore
import com.tapwing.keyboard.dictionary.AdaptiveDictionaryStore
import com.tapwing.keyboard.dictionary.KeyCenter
import com.tapwing.keyboard.dictionary.LoadedDictionaryPack
import com.tapwing.keyboard.dictionary.NeuralSwipeEngineManager
import com.tapwing.keyboard.dictionary.PersonalTouchOffsetStore
import com.tapwing.keyboard.dictionary.TapSample
import com.tapwing.keyboard.dictionary.TrigramTable
import com.tapwing.keyboard.dictionary.StaticNgramTable
import com.tapwing.keyboard.dictionary.SuggestionChip
import com.tapwing.keyboard.dictionary.SwipePoint
import com.tapwing.keyboard.ui.keyboard.KeyActionType
import com.tapwing.keyboard.ui.keyboard.KeySpec
import com.tapwing.keyboard.ui.keyboard.TextEditAction
import com.tapwing.keyboard.undo.UndoAnchor
import com.tapwing.keyboard.undo.UndoManager
import com.tapwing.keyboard.undo.UndoReason
import com.tapwing.keyboard.undo.UndoSnapshot
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import java.util.concurrent.atomic.AtomicLong


internal val PASTE_DISMISS_KEYS = setOf(
    KeyActionType.CHAR,
    KeyActionType.ENTER,
    KeyActionType.BACKSPACE,
    KeyActionType.COMMA,
    KeyActionType.PERIOD
)
internal val PUNCTUATION_OUTPUTS = setOf(".", ",", "!", "?", ":", ";", ")", "]", "}", "…")
internal val DOUBLE_SPACE_CLOSERS = setOf(')', ']', '"', '”', '“', '»', '’', '\'')
internal val FRENCH_SPACE_PUNCTUATION = setOf("!", "?", ":", ";")
internal const val SOFT_KEY_FLAGS = KeyEvent.FLAG_SOFT_KEYBOARD or KeyEvent.FLAG_KEEP_TOUCH_MODE

/**
 * Host contract providing environment dependencies for [TextInputCoordinator].
 */
internal interface TextInputHost {
    val scope: CoroutineScope
    val currentPrefs: TapwingPrefs
    val editorSnapshot: EditorSessionSnapshot
    val resolvedImeAction: ResolvedImeAction
    val uiState: ImeUiState
    fun updateUiState(transform: (ImeUiState) -> ImeUiState)
    fun dictionaryStoreOrNull(): AdaptiveDictionaryStore?
    fun offlinePack(locale: String): LoadedDictionaryPack?
    fun statsStoreOrNull(): TypingStatsStore?
    fun latestClipboardText(): String
    fun lastVoiceInsertedWords(): Set<String>
    fun isUserUnlocked(): Boolean
    fun onClearVoiceError()
    fun onDismissRegularPasteChip()
    fun onToggleLocale()
    fun onResetWritingRequest()
    fun defaultUndoLabel(): String
}


/**
 * Pure, JVM-testable text editing coordinator operating on [TextTarget] and [UndoManager].
 * Handles double-space period, 1-tap Backspace undo, selection-delete undo, deduplicated
 * word-delete / swipe-delete undo, composing/typing, autocorrect, suggestions, and Undo/Redo.
 */
class TextInputCoordinator(
    val undoManager: UndoManager = UndoManager(),
    internal val doubleSpaceWindowMs: Long = 420L,
    internal val uptimeMsProvider: () -> Long = { SystemClock.uptimeMillis() },
    internal val swipeDecodeDispatcher: CoroutineDispatcher = Dispatchers.Default,
    internal val onVoiceCommitDiff: ((VoiceCommitDiffEvent) -> Unit)? = null,
    internal val staticNgramTableProvider: ((String) -> StaticNgramTable?)? = null,
    internal val trigramTableProvider: ((String) -> TrigramTable?)? = null
) {
    internal val wordDeleteRegex = Regex("""[\p{Zs}\t]*[^\s]+[\p{Zs}\t]*$""")
    internal val trailingHorizontalWsRegex = Regex("""[\p{Zs}\t]+$""")
    internal val trailingNewlineRegex = Regex("""\r?\n$""")
    internal val pendingSwipeDeletedChunks = mutableListOf<String>()
    internal var pendingHoldCharCount: Int = 0
    internal var swipeSelectionAnchorEnd: Int = -1
    internal val swipeSelectionStarts = mutableListOf<Int>()
    internal var swipeSelectionUsedFallback: Boolean = false
    internal var lastSpaceTapUptimeMs: Long = 0L
    internal var pendingSmartUndoPair: Pair<String, String>? = null
    internal var pendingSuggestionSpace: UndoAnchor? = null
    internal var pendingSwipeWordUndo: Pair<String, UndoAnchor?>? = null
    internal var pendingSelfSelectionTarget: Int? = null
    internal var pendingSelfSelectionUptimeMs: Long = 0L
    internal var pastedSkipAnchor: UndoAnchor? = null
    internal var lastUndoPostAnchor: UndoAnchor? = null
    internal var swipePreviewJob: Job? = null
    internal var swipeCommitJob: Job? = null
    internal val swipeCommitGeneration = AtomicLong(0L)
    internal var lastSwipePreviewCache: CachedSwipePreview? = null
    internal var manualShiftActive: Boolean = false
    internal var lastManualShiftTapUptimeMs: Long = 0L
    internal var lastAutoCapDismissUptimeMs: Long = 0L
    internal var shiftActivatedByAutoCap: Boolean = true
    internal var lastWordBeforeEmoji: String = ""
    internal var lastSuggestionKey: String = ""
    internal var suggestionJob: Job? = null
    internal val suggestionGeneration = AtomicLong(0L)
    internal val profileLearningController = ImeProfileLearningController()
    internal val composingWord = StringBuilder()
    internal var composingActive: Boolean = false
    internal val currentWordTaps = ArrayList<TapSample>(16)
    internal var lastLiveKeyCenters: List<KeyCenter> = emptyList()
    var touchOffsetStoreProvider: (() -> PersonalTouchOffsetStore?)? = null
    var neuralSwipeManagerProvider: (() -> NeuralSwipeEngineManager?)? = null
    var trigramTableIfLoadedProvider: ((String) -> TrigramTable?)? = null


    // automatically teach personal typing corrections & voice corrections ("Remember Corrected Words").
    internal var pendingDeletedWord: String? = null
    internal var pendingDeletedWordWasVoice: Boolean = false
    internal var pendingDeletedContextBefore: String = ""
    internal val activeDeleteBuffer = StringBuilder()
    internal val sessionRejectedCorrections = mutableSetOf<Pair<String, String>>()
    internal var lastAutoLearnedCorrection: AutoLearnedRecord? = null
    internal val voiceCommitDiffTracker = VoiceCommitDiffTracker()
    internal var lastVoiceDiffLearningAllowed: Boolean = false


    fun clearTransientState() {
        pendingSmartUndoPair = null
        pendingSuggestionSpace = null
        pendingSwipeWordUndo = null
        pendingSelfSelectionTarget = null
        pendingSelfSelectionUptimeMs = 0L
        pastedSkipAnchor = null
        lastUndoPostAnchor = null
        lastAutoLearnedCorrection = null
        swipePreviewJob?.cancel()
        swipePreviewJob = null
        swipeCommitJob?.cancel()
        swipeCommitJob = null
        suggestionJob?.cancel()
        suggestionJob = null
        swipeCommitGeneration.incrementAndGet()
        lastSwipePreviewCache = null
        pendingSwipeDeletedChunks.clear()
        pendingHoldCharCount = 0
        swipeSelectionAnchorEnd = -1
        swipeSelectionStarts.clear()
        swipeSelectionUsedFallback = false
        lastSpaceTapUptimeMs = 0L
        clearDeletedWordTracking()
    }

    internal fun markSelfSelectionEdit(target: TextTarget, deltaChars: Int = 0) {
        val start = target.getSelectionStart()
        pendingSelfSelectionTarget = start?.let { (it + deltaChars).coerceAtLeast(0) }
        pendingSelfSelectionUptimeMs = uptimeMsProvider()
    }

    internal fun clearDeletedWordTracking() {
        pendingDeletedWord = null
        pendingDeletedWordWasVoice = false
        pendingDeletedContextBefore = ""
        activeDeleteBuffer.clear()
    }

    fun resetForNewEditor() {
        flushObservedVoiceCommitDiff(VoiceCommitDiffReason.EDITOR_CHANGE)
        suggestionGeneration.incrementAndGet()
        clearTransientState()
        sessionRejectedCorrections.clear()
        composingWord.clear()
        composingActive = false
        currentWordTaps.clear()
        undoManager.clear()
        lastSuggestionKey = ""
        lastWordBeforeEmoji = ""
        manualShiftActive = false
        shiftActivatedByAutoCap = false
        lastManualShiftTapUptimeMs = 0L
        lastAutoCapDismissUptimeMs = 0L
    }

    fun resetForInputViewStart() {
        clearVoiceCommitSnapshot()
        suggestionGeneration.incrementAndGet()
        clearTransientState()
        composingWord.clear()
        composingActive = false
        currentWordTaps.clear()
        lastSuggestionKey = ""
        manualShiftActive = false
        shiftActivatedByAutoCap = false
        lastManualShiftTapUptimeMs = 0L
        lastAutoCapDismissUptimeMs = 0L
    }

    fun clearUndoHistory() {
        flushObservedVoiceCommitDiff(VoiceCommitDiffReason.EDITOR_CHANGE)
        clearTransientState()
        undoManager.clear()
    }

    internal fun finishComposing(target: TextTarget?) {
        if (composingActive) {
            target?.finishComposingText()
            composingWord.clear()
            composingActive = false
        }
        currentWordTaps.clear()
    }

    internal fun shouldUseComposing(editor: EditorSessionSnapshot): Boolean =
        !editor.privateEditor &&
            !editor.isPasswordField &&
            (editor.inputType and InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS) == 0

    internal fun isWordChar(ch: Char): Boolean =
        ch.isLetterOrDigit() || ch == '\'' || ch == '-' || ch == '_'

    internal fun isComposingInputChar(output: String): Boolean {
        if (output.isEmpty() || output in PUNCTUATION_OUTPUTS) return false
        if (output == "-") return composingWord.isNotEmpty()
        return output.all { it.isLetterOrDigit() || it == '\'' }
    }

    fun handleSpace(
        target: TextTarget,
        nowUptimeMs: Long,
        doubleSpacePeriodEnabled: Boolean,
        languageToolsAllowed: Boolean,
        undoLabel: String = "Undo",
        privateEditor: Boolean = false
    ): Boolean {
        val before = target.getTextBeforeCursor(140)
        val hasTrailingWord = target.getTextAfterCursor(1).firstOrNull()?.let(::isWordChar) == true
        val prevCharBeforeSpace = if (before.endsWith(" ") && before.length >= 2) before[before.length - 2] else null
        val eligibleForPeriod = prevCharBeforeSpace != null &&
            (prevCharBeforeSpace.isLetterOrDigit() || prevCharBeforeSpace in DOUBLE_SPACE_CLOSERS)
        if (languageToolsAllowed && doubleSpacePeriodEnabled && !hasTrailingWord &&
            lastSpaceTapUptimeMs > 0L && (nowUptimeMs - lastSpaceTapUptimeMs) <= doubleSpaceWindowMs &&
            eligibleForPeriod &&
            target.getSelectedText().isEmpty() && target.replaceText(1, 0, " ", ". ")
        ) {
            lastSpaceTapUptimeMs = 0L
            if (!privateEditor) {
                pendingSmartUndoPair = " " to ". "
                val anchor = target.readUndoAnchor()
                if (anchor != null && anchor.selected.isEmpty()) {
                    undoManager.record("  ", ". ", UndoReason.AUTOCORRECT, undoLabel, anchor = anchor)
                }
            } else {
                pendingSmartUndoPair = null
            }
            return true
        }
        lastSpaceTapUptimeMs = nowUptimeMs
        pendingSmartUndoPair = null
        val committed = target.commitText(" ", 1)
        if (committed) {
            undoManager.notifyUnrelatedTyping()
        }
        return committed
    }

    fun handleBackspace(
        target: TextTarget,
        smartBackspaceUndo: Boolean,
        restoreSelectionLabel: String = "Restore selection",
        privateEditor: Boolean = false
    ): Boolean {
        val selected = target.getSelectedText()
        if (selected.isNotEmpty()) {
            pendingSmartUndoPair = null
            if (target.commitText("", 1)) {
                if (!privateEditor) {
                    val anchor = target.readUndoAnchor()
                    if (anchor != null && anchor.selected.isEmpty()) {
                        undoManager.record(selected, "", UndoReason.BULK_DELETE, restoreSelectionLabel, anchor = anchor)
                    }
                }
                return true
            }
            return false
        }

        if (!privateEditor && smartBackspaceUndo && performUndo(target, smartBackspace = true)) {
            return true
        }
        pendingSmartUndoPair = null
        if (target.deleteLastGrapheme()) return true
        val now = uptimeMsProvider()
        return target.sendKeyEvent(KeyEvent(now, now, KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_DEL, 0, 0)) &&
            target.sendKeyEvent(KeyEvent(now, now, KeyEvent.ACTION_UP, KeyEvent.KEYCODE_DEL, 0, 0))
    }

    internal fun findWordDeleteSlice(before: String): String? {
        val clean = trimLeadingPartialGrapheme(before)
        if (clean.isEmpty()) return null
        if (clean.endsWith("\r\n")) return "\r\n"
        if (clean.endsWith("\n") || clean.endsWith("\r")) return clean.takeLast(1)
        return wordDeleteRegex.find(clean)?.value
            ?: trailingHorizontalWsRegex.find(clean)?.value
            ?: trailingNewlineRegex.find(clean)?.value
    }

    /** Deduplicated word deletion shared by Backspace-swipe steps and single word-delete actions. */
    fun deletePreviousWordStep(target: TextTarget): String? {
        finishComposing(target)
        pendingSmartUndoPair = null
        pendingSwipeWordUndo = null
        pendingSuggestionSpace = null
        if (target.getSelectedText().isNotEmpty()) return null
        val before = target.getTextBeforeCursor(60)
        val deleted = findWordDeleteSlice(before) ?: return null
        if (!target.deleteBeforeText(deleted)) return null
        pendingSwipeDeletedChunks.add(0, deleted)
        return deleted
    }

    fun finishWordDeleteUndo(
        target: TextTarget,
        isGerman: Boolean = false,
        privateEditor: Boolean = false,
        locale: String = if (isGerman) "de" else "en"
    ): UndoSnapshot? {
        if (pendingSwipeDeletedChunks.isEmpty()) return null
        val count = pendingSwipeDeletedChunks.size
        val charCount = pendingHoldCharCount
        val combined = pendingSwipeDeletedChunks.joinToString(separator = "")
        pendingSwipeDeletedChunks.clear()
        pendingHoldCharCount = 0
        if (privateEditor) return null
        val label = if (charCount > 0 && charCount == count) {
            UndoLabels.format(locale, UndoLabelKind.RESTORE_CHARS, count = charCount)
        } else {
            UndoLabels.format(locale, UndoLabelKind.RESTORE_WORDS, count = count)
        }
        val anchor = target.readUndoAnchor() ?: return null
        if (anchor.selected.isNotEmpty()) return null
        undoManager.record(combined, "", UndoReason.BULK_DELETE, label, anchor = anchor)
        return undoManager.activeBanner()
    }

    fun performUndo(target: TextTarget, smartBackspace: Boolean = false): Boolean {
        finishComposing(target)
        if (smartBackspace && pendingSmartUndoPair == null) return false
        val snapshot = if (undoManager.canUndo()) target.readUndoAnchor()?.let(undoManager::matchingUndo) else null
        if (snapshot == null) return false
        if (smartBackspace && (snapshot.reason != UndoReason.AUTOCORRECT || !snapshot.afterText.endsWith(" "))) {
            return false
        }
        val actual = if (snapshot.afterText.isEmpty()) "" else target.getTextBeforeCursor(snapshot.afterText.length)
        if (actual != snapshot.afterText) return false
        val original = if (smartBackspace) snapshot.beforeText.removeSuffix(" ") else snapshot.beforeText
        if (!target.replaceText(snapshot.afterText.length, 0, snapshot.afterText, original)) return false
        undoManager.popUndo()
        lastUndoPostAnchor = target.readUndoAnchor()
        pendingSmartUndoPair = null
        pendingSuggestionSpace = null
        lastSpaceTapUptimeMs = 0L
        return true
    }

    fun performRedo(target: TextTarget, privateEditor: Boolean = false): Boolean {
        if (privateEditor) return false
        finishComposing(target)
        val expectedAnchor = lastUndoPostAnchor
        if (expectedAnchor != null) {
            val currentAnchor = target.readUndoAnchor()
            if (currentAnchor != expectedAnchor) {
                lastUndoPostAnchor = null
                return false
            }
        }
        val snapshot = undoManager.popRedo() ?: return false
        val actual = if (snapshot.beforeText.isEmpty()) "" else target.getTextBeforeCursor(snapshot.beforeText.length)
        if (actual != snapshot.beforeText) return false
        lastUndoPostAnchor = null
        return target.replaceText(snapshot.beforeText.length, 0, snapshot.beforeText, snapshot.afterText)
    }

    internal fun commitPendingProfileSnapshot(host: TextInputHost) {
        val snapshot = profileLearningController.consumePending() ?: return
        if (!host.isUserUnlocked()) return
        val prefs = host.currentPrefs
        if (!prefs.smartProfileAutoLearn || !prefs.learningEnabled || prefs.incognitoMode) return
        host.dictionaryStoreOrNull()?.recordLearnedProfileValue(
            fieldType = snapshot.fieldType,
            rawValue = snapshot.text,
            appPackage = if (prefs.perAppLearningEnabled) snapshot.appPackage else null,
            learningEnabled = true,
            incognito = false
        )
    }

    internal fun refreshPendingProfileSnapshot(host: TextInputHost, before: String, after: String) {
        val editor = host.editorSnapshot
        val prefs = host.currentPrefs
        if (editor.privateEditor || editor.smartFieldType == SmartFieldType.NONE ||
            !prefs.smartProfileAutoLearn || !prefs.learningEnabled || prefs.incognitoMode
        ) {
            profileLearningController.clear()
            return
        }
        profileLearningController.updateActiveFieldText(
            fieldType = editor.smartFieldType,
            rawText = before + after,
            appPackage = editor.packageName,
            editorGeneration = editor.generation,
            privateEditor = editor.privateEditor,
            autoLearnEnabled = prefs.smartProfileAutoLearn,
            learningEnabled = prefs.learningEnabled,
            incognitoMode = prefs.incognitoMode
        )
    }

    internal fun secondaryLocales(prefs: TapwingPrefs): List<String> =
        if (prefs.multilingualPredictions) {
            prefs.enabledLocales.filter { it != prefs.activeLocale }
        } else {
            emptyList()
        }


    internal fun decodeSwipeCandidates(
        points: List<SwipePoint>, keyCenters: List<KeyCenter>, locale: String,
        previousWord: String, previousTwoWord: String, dictionaryStore: AdaptiveDictionaryStore?,
        secondaryLocales: List<String>, atSentenceStart: Boolean, offlinePack: LoadedDictionaryPack?,
        appPackage: String?, blockOffensiveWords: Boolean
    ): List<String> = decodeSwipeCandidatesImpl(
        points, keyCenters, locale, previousWord, previousTwoWord, dictionaryStore,
        secondaryLocales, atSentenceStart, offlinePack, appPackage, blockOffensiveWords
    )
    internal fun currentVoiceCommitSnapshot(): VoiceCommitSnapshot? = currentVoiceCommitSnapshotImpl()
    internal fun clearVoiceCommitSnapshot() = clearVoiceCommitSnapshotImpl()
    internal fun isVoiceDiffAllowed(host: TextInputHost): Boolean = isVoiceDiffAllowedImpl(host)
    internal fun captureVoiceCommitSnapshot(host: TextInputHost, target: TextTarget, committedText: String) =
        captureVoiceCommitSnapshotImpl(host, target, committedText)
    internal fun readVoiceDiffCandidate(host: TextInputHost, target: TextTarget): String? = readVoiceDiffCandidateImpl(host, target)
    internal fun recordVoiceCommitManualEdit(host: TextInputHost, target: TextTarget) = recordVoiceCommitManualEditImpl(host, target)
    internal fun observeVoiceCommitText(host: TextInputHost, target: TextTarget) = observeVoiceCommitTextImpl(host, target)
    internal fun maybeEmitVoiceCommitDiff(host: TextInputHost, target: TextTarget, reason: VoiceCommitDiffReason) =
        maybeEmitVoiceCommitDiffImpl(host, target, reason)
    internal fun flushObservedVoiceCommitDiff(reason: VoiceCommitDiffReason): VoiceCommitDiffEvent? = flushObservedVoiceCommitDiffImpl(reason)

    internal fun handleKeyPress(
        host: TextInputHost,
        target: TextTarget,
        key: KeySpec,
        output: String,
        tapX: Float = Float.NaN,
        tapY: Float = Float.NaN,
        liveKeyCenters: List<KeyCenter> = emptyList()
    ) = handleKeyPressImpl(host, target, key, output, tapX, tapY, liveKeyCenters)
    internal fun performEditorEnterAction(host: TextInputHost, target: TextTarget) = performEditorEnterActionImpl(host, target)
    internal fun tryCycleSelectedTextCase(host: TextInputHost, target: TextTarget): Boolean = tryCycleSelectedTextCaseImpl(host, target)
    internal fun handleSwipePreview(host: TextInputHost, points: List<SwipePoint>, keyCenters: List<KeyCenter>, target: TextTarget? = null) =
        handleSwipePreviewImpl(host, points, keyCenters, target)
    internal fun handleSwipeWord(host: TextInputHost, target: TextTarget, points: List<SwipePoint>, keyCenters: List<KeyCenter>) =
        handleSwipeWordImpl(host, target, points, keyCenters)
    internal fun commitSwipeWord(host: TextInputHost, target: TextTarget, candidates: List<String>, before: String, p1: String, p2: String, atStart: Boolean, appPkg: String?, prefs: TapwingPrefs, editor: EditorSessionSnapshot) =
        commitSwipeWordImpl(host, target, candidates, before, p1, p2, atStart, appPkg, prefs, editor)
    internal fun handleSpaceKey(host: TextInputHost, target: TextTarget) = handleSpaceKeyImpl(host, target)
    internal fun maybeRetroactiveCorrectPreviousWord(host: TextInputHost, target: TextTarget, beforeSpace: String): Pair<String, String>? =
        maybeRetroactiveCorrectPreviousWordImpl(host, target, beforeSpace)
    internal fun recordAutocorrection(host: TextInputHost, target: TextTarget, correction: Pair<String, String>, delimiter: String) =
        recordAutocorrectionImpl(host, target, correction, delimiter)
    internal fun learnCompletedTrailingWord(host: TextInputHost, target: TextTarget, preFetchedBefore: String? = null) =
        learnCompletedTrailingWordImpl(host, target, preFetchedBefore)
    internal fun maybeLearnFromManualWordReplacement(host: TextInputHost, dict: AdaptiveDictionaryStore?, prefixBeforeReplacement: String, replacementWord: String, detectedLocale: String) =
        maybeLearnFromManualWordReplacementImpl(host, dict, prefixBeforeReplacement, replacementWord, detectedLocale)
    internal fun isPlausibleSpellingReplacement(deleted: String, replacement: String): Boolean = isPlausibleSpellingReplacementImpl(deleted, replacement)
    internal fun noteDeletedWordCandidate(host: TextInputHost, word: String, contextBeforeWord: String) =
        noteDeletedWordCandidateImpl(host, word, contextBeforeWord)
    internal fun maybeAutoCorrectTrailingWord(host: TextInputHost, target: TextTarget, preFetchedBefore: String? = null): Pair<String, String>? =
        maybeAutoCorrectTrailingWordImpl(host, target, preFetchedBefore)
    internal fun handleBackspaceKey(host: TextInputHost, target: TextTarget) = handleBackspaceKeyImpl(host, target)
    internal fun handleHoldBackspaceChar(host: TextInputHost, target: TextTarget): Boolean = handleHoldBackspaceCharImpl(host, target)
    internal fun adjustBackspaceSwipeSelection(target: TextTarget, deltaWords: Int) = adjustBackspaceSwipeSelectionImpl(target, deltaWords)
    internal fun cancelBackspaceSwipeSelection(host: TextInputHost, target: TextTarget?) = cancelBackspaceSwipeSelectionImpl(host, target)
    internal fun commitBackspaceSwipeSelection(host: TextInputHost, target: TextTarget) = commitBackspaceSwipeSelectionImpl(host, target)
    internal fun finishBackspaceSwipe(host: TextInputHost, target: TextTarget) = finishBackspaceSwipeImpl(host, target)
    internal fun deletePreviousWordWithUndo(host: TextInputHost, target: TextTarget) = deletePreviousWordWithUndoImpl(host, target)
    internal fun moveCursor2D(target: TextTarget, dx: Int, dy: Int, locale: String = "en") = moveCursor2DImpl(target, dx, dy, locale)
    internal fun moveCursorLogical(target: TextTarget, dx: Int) = moveCursorLogicalImpl(target, dx)
    internal fun performTextEditAction(host: TextInputHost, target: TextTarget, action: TextEditAction) = performTextEditActionImpl(host, target, action)
    internal fun performRedoWithSideEffects(host: TextInputHost, target: TextTarget?): Boolean = performRedoWithSideEffectsImpl(host, target)
    internal fun applySuggestionChip(host: TextInputHost, target: TextTarget, chip: SuggestionChip) = applySuggestionChipImpl(host, target, chip)
    internal fun recordEditorUndo(host: TextInputHost, target: TextTarget, beforeText: String, afterText: String, reason: UndoReason, label: String, originalCorrectionWord: String? = null) =
        recordEditorUndoImpl(host, target, beforeText, afterText, reason, label, originalCorrectionWord)
    internal fun attachRawTranscript(host: TextInputHost, rawTranscript: String, showingRaw: Boolean = false) = attachRawTranscriptImpl(host, rawTranscript, showingRaw)
    internal fun performUndoWithSideEffects(host: TextInputHost, target: TextTarget?, smartBackspace: Boolean = false, allowHostUndo: Boolean = false): Boolean =
        performUndoWithSideEffectsImpl(host, target, smartBackspace, allowHostUndo)
    internal fun insertEmoji(host: TextInputHost, target: TextTarget?, emoji: String) = insertEmojiImpl(host, target, emoji)
    internal fun handleLongPressSuggestion(host: TextInputHost, target: TextTarget?, chip: SuggestionChip) = handleLongPressSuggestionImpl(host, target, chip)
    internal fun handleForgetSuggestion(host: TextInputHost, target: TextTarget?, chip: SuggestionChip) = handleForgetSuggestionImpl(host, target, chip)
    internal fun applyInlineTranslation(host: TextInputHost, target: TextTarget?, translatedText: String, undoLabel: String): Boolean =
        applyInlineTranslationImpl(host, target, translatedText, undoLabel)
    internal fun commitTextWithUndo(
        host: TextInputHost,
        target: TextTarget?,
        text: String,
        reason: UndoReason = UndoReason.INSERT,
        label: String = host.defaultUndoLabel(),
        addSpace: Boolean = true,
        recordUndo: Boolean = true,
        suppressLearning: Boolean = false
    ): Boolean = commitTextWithUndoImpl(host, target, text, reason, label, addSpace, recordUndo, suppressLearning)
    internal fun isExpectedBackspaceSwipeSelectionUpdate(newSelStart: Int, newSelEnd: Int): Boolean = isExpectedBackspaceSwipeSelectionUpdateImpl(newSelStart, newSelEnd)
    internal fun onSelectionChanged(host: TextInputHost, target: TextTarget?, oldSelStart: Int, oldSelEnd: Int, newSelStart: Int, newSelEnd: Int, candidatesStart: Int = -1, candidatesEnd: Int = -1) =
        onSelectionChangedImpl(host, target, oldSelStart, oldSelEnd, newSelStart, newSelEnd, candidatesStart, candidatesEnd)
    internal fun refreshContextAndSuggestions(host: TextInputHost, target: TextTarget?, force: Boolean = false) =
        refreshContextAndSuggestionsImpl(host, target, force)
}
