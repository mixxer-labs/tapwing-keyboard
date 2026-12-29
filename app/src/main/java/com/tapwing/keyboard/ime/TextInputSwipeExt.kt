// SPDX-License-Identifier: GPL-3.0-or-later

package com.tapwing.keyboard.ime

import com.tapwing.keyboard.data.TapwingPrefs
import com.tapwing.keyboard.dictionary.AdaptiveDictionaryStore
import com.tapwing.keyboard.dictionary.KeyCenter
import com.tapwing.keyboard.dictionary.LoadedDictionaryPack
import com.tapwing.keyboard.dictionary.MultiWordSwipeSplitter
import com.tapwing.keyboard.dictionary.SuggestionChip
import com.tapwing.keyboard.dictionary.SuggestionEngine
import com.tapwing.keyboard.dictionary.SwipeGestureDecoder
import com.tapwing.keyboard.dictionary.SwipePoint
import com.tapwing.keyboard.ui.keyboard.ShiftState
import com.tapwing.keyboard.util.runCatchingCancellable
import com.tapwing.keyboard.undo.UndoAnchor
import com.tapwing.keyboard.undo.UndoReason
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlin.math.hypot


/**
 * Latest live-preview decode result, cached so finger-up can commit in 0 ms
 * when the gesture barely moved after the last preview (Issue #235).
 * [beforeText]/[locale] pin the decode context; [timestampMs] is the last
 * preview point's timestamp.
 */
internal data class CachedSwipePreview(
    val candidates: List<String>,
    val lastPoint: SwipePoint,
    val beforeText: String,
    val locale: String,
    val timestampMs: Long
)

internal const val SWIPE_PREVIEW_CACHE_MAX_AGE_MS: Long = 2_000L
internal const val SWIPE_PREVIEW_CACHE_MAX_ENDPOINT_DISTANCE_PX: Float = 56f

/**
 * Pure cache-validity check for the finger-up fast path. Any context drift
 * (editor text, locale), staleness, or endpoint movement falls back to the
 * asynchronous decode instead of committing a stale preview result.
 */
internal fun swipePreviewCacheMatches(
    cache: CachedSwipePreview,
    fingerUpPoints: List<SwipePoint>,
    beforeText: String,
    locale: String,
    nowUptimeMs: Long
): Boolean {
    if (cache.candidates.isEmpty() || fingerUpPoints.isEmpty()) return false
    if (cache.beforeText != beforeText || cache.locale != locale) return false
    val ageMs = (nowUptimeMs - cache.timestampMs).coerceAtLeast(0L)
    if (ageMs > SWIPE_PREVIEW_CACHE_MAX_AGE_MS) return false
    val end = fingerUpPoints.last()
    val dx = end.x - cache.lastPoint.x
    val dy = end.y - cache.lastPoint.y
    return hypot(dx, dy) <= SWIPE_PREVIEW_CACHE_MAX_ENDPOINT_DISTANCE_PX
}

internal fun TextInputCoordinator.decodeSwipeCandidatesImpl(
    points: List<SwipePoint>,
    keyCenters: List<KeyCenter>,
    locale: String,
    previousWord: String,
    previousTwoWord: String,
    dictionaryStore: AdaptiveDictionaryStore?,
    secondaryLocales: List<String>,
    atSentenceStart: Boolean,
    offlinePack: LoadedDictionaryPack?,
    appPackage: String?,
    blockOffensiveWords: Boolean
): List<String> {
    val manager = neuralSwipeManagerProvider?.invoke()
    val prevTwo = previousTwoWord.takeIf { it.isNotEmpty() }
    return if (manager != null) {
        manager.decodeFused(
            points = points,
            keyCenters = keyCenters,
            locale = locale,
            previousWord = previousWord,
            previousTwoWord = prevTwo,
            dictionaryStore = dictionaryStore,
            secondaryLocales = secondaryLocales,
            atSentenceStart = atSentenceStart,
            offlinePack = offlinePack,
            bigramTable = staticNgramTableProvider?.invoke(locale),
            trigramTable = trigramTableProvider?.invoke(locale),
            appPackage = appPackage,
            blockOffensiveWords = blockOffensiveWords
        )
    } else {
        SwipeGestureDecoder.decodeSwipe(
            points = points,
            keyCenters = keyCenters,
            locale = locale,
            previousWord = previousWord,
            dictionaryStore = dictionaryStore,
            secondaryLocales = secondaryLocales,
            atSentenceStart = atSentenceStart,
            offlinePack = offlinePack,
            previousTwoWord = prevTwo,
            appPackage = appPackage,
            blockOffensiveWords = blockOffensiveWords
        )
    }
}
// Tracks the most recently deleted single word so manual backspace-and-retype edits

internal fun TextInputCoordinator.handleSwipePreviewImpl(
    host: TextInputHost,
    points: List<SwipePoint>,
    keyCenters: List<KeyCenter>,
    target: TextTarget? = null
) {
    val prefs = host.currentPrefs
    val editor = host.editorSnapshot
    if (editor.privateEditor ||
        editor.isPasswordField ||
        editor.isEmailField ||
        !editor.interactiveTypingAllowed ||
        !prefs.glideTypingEnabled ||
        SwipeGestureDecoder.isLikelyAccidentalTapGlide(points, keyCenters)
    ) {
        return
    }
    pendingSwipeWordUndo = null
    swipePreviewJob?.cancel()
    val before = target?.getTextBeforeCursor(80).orEmpty()
    val atStart = if (before.isEmpty()) {
        host.uiState.shiftState != ShiftState.OFF
    } else {
        SuggestionEngine.isAtSentenceStart(before, "")
    }
    val (p1, p2) = SuggestionEngine.extractPreviousTwoWords(before)
    val dictSnapshot = host.dictionaryStoreOrNull()?.takeUnless { prefs.incognitoMode }
    val secondarySnapshot = secondaryLocales(prefs)
    val offlinePackSnapshot = host.offlinePack(prefs.activeLocale)
    val appPkg = if (prefs.perAppLearningEnabled) editor.packageName else null
    val gen = suggestionGeneration.incrementAndGet()
    swipePreviewJob = host.scope.launch {
        val candidates = withContext(Dispatchers.Default) {
            decodeSwipeCandidates(
                points = points,
                keyCenters = keyCenters,
                locale = prefs.activeLocale,
                previousWord = p1,
                previousTwoWord = p2,
                dictionaryStore = dictSnapshot,
                secondaryLocales = secondarySnapshot,
                atSentenceStart = atStart,
                offlinePack = offlinePackSnapshot,
                appPackage = appPkg,
                blockOffensiveWords = prefs.blockOffensiveWords
            )
        }
        if (suggestionGeneration.get() == gen && candidates.isNotEmpty()) {
            // Cache for the 0 ms finger-up commit (Issue #235): valid only
            // while editor text + locale stay identical and the finger
            // barely moves after this point (see swipePreviewCacheMatches).
            val lastPoint = points.lastOrNull()
            if (lastPoint != null) {
                lastSwipePreviewCache = CachedSwipePreview(
                    candidates = candidates,
                    lastPoint = lastPoint,
                    beforeText = before,
                    locale = prefs.activeLocale,
                    timestampMs = lastPoint.timestampMs
                )
            }
            undoManager.dismissBanner()
            host.updateUiState {
                it.copy(
                    proactiveUndo = null,
                    suggestions = candidates.mapIndexed { idx, word ->
                        SuggestionChip(
                            text = word,
                            isCorrection = idx == 0,
                            isNextWord = false,
                            replaceCharCount = 0
                        )
                    },
                    isTyping = true
                )
            }
        }
    }
}


internal fun TextInputCoordinator.handleSwipeWordImpl(host: TextInputHost, target: TextTarget, points: List<SwipePoint>, keyCenters: List<KeyCenter>) {
    val prefs = host.currentPrefs
    val editor = host.editorSnapshot
    if (!editor.interactiveTypingAllowed || !prefs.glideTypingEnabled) return
    if (SwipeGestureDecoder.isLikelyAccidentalTapGlide(points, keyCenters)) {
        swipePreviewJob?.cancel()
        swipePreviewJob = null
        lastSwipePreviewCache = null
        return
    }
    swipePreviewJob?.cancel()
    swipePreviewJob = null
    swipeCommitJob?.cancel()
    val commitGen = swipeCommitGeneration.incrementAndGet()
    val suggestionGenAtStart = suggestionGeneration.get()
    finishComposing(target)
    val before = target.getTextBeforeCursor(80)
    val atStart = SuggestionEngine.isAtSentenceStart(before, "")
    val (p1, p2) = SuggestionEngine.extractPreviousTwoWords(before)
    val appPkg = if (prefs.perAppLearningEnabled) editor.packageName else null

    // 0 ms fast path (Issue #235): the live preview already decoded this
    // exact gesture/context and the finger barely moved since. The cache
    // is single-use — consumed whether it matches or not.
    val swipeSegments = if (prefs.multiWordSwipeEnabled) {
        MultiWordSwipeSplitter.splitBySpacebarDwell(points, keyCenters)
    } else {
        listOf(points)
    }
    val cache = lastSwipePreviewCache
    lastSwipePreviewCache = null
    if (swipeSegments.size == 1 && cache != null && swipePreviewCacheMatches(
            cache = cache,
            fingerUpPoints = points,
            beforeText = before,
            locale = prefs.activeLocale,
            nowUptimeMs = uptimeMsProvider()
        )
    ) {
        commitSwipeWord(
            host = host,
            target = target,
            candidates = cache.candidates,
            before = before,
            p1 = p1,
            p2 = p2,
            atStart = atStart,
            appPkg = appPkg,
            prefs = prefs,
            editor = editor
        )
        return
    }

    // Asynchronous path (Issue #235): decode off the Main thread, then
    // commit on Main. Guards drop stale results so rapid consecutive
    // swipes can never commit out of order: a newer finger-up bumps
    // swipeCommitGeneration (and cancels this job), preview/editor
    // resets bump suggestionGeneration, and any text typed meanwhile is
    // caught by the before-text comparison at commit time.
    val dictSnapshot = host.dictionaryStoreOrNull()?.takeUnless { prefs.incognitoMode }
    val secondarySnapshot = secondaryLocales(prefs)
    val offlinePackSnapshot = host.offlinePack(prefs.activeLocale)
    if (swipeSegments.size > 1) {
        swipeCommitJob = host.scope.launch {
            val decodedList = runCatchingCancellable {
                withContext(swipeDecodeDispatcher) {
                    var curP1 = p1
                    var curP2 = p2
                    var curAtStart = atStart
                    val results = mutableListOf<Triple<List<String>, String, String>>()
                    for (segment in swipeSegments) {
                        val cands = decodeSwipeCandidates(
                            points = segment,
                            keyCenters = keyCenters,
                            locale = prefs.activeLocale,
                            previousWord = curP1,
                            previousTwoWord = curP2,
                            dictionaryStore = dictSnapshot,
                            secondaryLocales = secondarySnapshot,
                            atSentenceStart = curAtStart,
                            offlinePack = offlinePackSnapshot,
                            appPackage = appPkg,
                            blockOffensiveWords = prefs.blockOffensiveWords
                        )
                        val top = cands.firstOrNull() ?: continue
                        results.add(Triple(cands, curP1, curP2))
                        curP2 = curP1
                        curP1 = top
                        curAtStart = false
                    }
                    results
                }
            }.getOrDefault(emptyList())
            if (swipeCommitGeneration.get() != commitGen) return@launch
            if (suggestionGeneration.get() != suggestionGenAtStart) return@launch
            if (target.getTextBeforeCursor(80) != before) return@launch
            var runningBefore = before
            var runningAtStart = atStart
            for ((cands, segP1, segP2) in decodedList) {
                val top = cands.firstOrNull() ?: continue
                commitSwipeWord(
                    host = host,
                    target = target,
                    candidates = cands,
                    before = runningBefore,
                    p1 = segP1,
                    p2 = segP2,
                    atStart = runningAtStart,
                    appPkg = appPkg,
                    prefs = prefs,
                    editor = editor
                )
                val needsSpace = runningBefore.isNotEmpty() && !runningBefore.last().isWhitespace()
                runningBefore = (runningBefore + (if (needsSpace) " " else "") + top + " ").takeLast(80)
                runningAtStart = false
            }
        }
        return
    }
    swipeCommitJob = host.scope.launch {
        val candidates = runCatchingCancellable {
            withContext(swipeDecodeDispatcher) {
                decodeSwipeCandidates(
                    points = points,
                    keyCenters = keyCenters,
                    locale = prefs.activeLocale,
                    previousWord = p1,
                    previousTwoWord = p2,
                    dictionaryStore = dictSnapshot,
                    secondaryLocales = secondarySnapshot,
                    atSentenceStart = atStart,
                    offlinePack = offlinePackSnapshot,
                    appPackage = appPkg,
                    blockOffensiveWords = prefs.blockOffensiveWords
                )
            }
        }.getOrDefault(emptyList())
        if (swipeCommitGeneration.get() != commitGen) return@launch
        if (suggestionGeneration.get() != suggestionGenAtStart) return@launch
        if (target.getTextBeforeCursor(80) != before) return@launch
        commitSwipeWord(
            host = host,
            target = target,
            candidates = candidates,
            before = before,
            p1 = p1,
            p2 = p2,
            atStart = atStart,
            appPkg = appPkg,
            prefs = prefs,
            editor = editor
        )
    }
}


internal fun TextInputCoordinator.commitSwipeWordImpl(
    host: TextInputHost,
    target: TextTarget,
    candidates: List<String>,
    before: String,
    p1: String,
    p2: String,
    atStart: Boolean,
    appPkg: String?,
    prefs: TapwingPrefs,
    editor: EditorSessionSnapshot
) {
    val top = candidates.firstOrNull() ?: return
    val needsSpace = before.isNotEmpty() && !before.last().isWhitespace()
    val insertion = (if (needsSpace) " " else "") + top + " "
    val selected = target.getSelectedText()
    if (!target.commitText(insertion, 1)) return
    host.statsStoreOrNull()?.recordSwipeWord(top.length, editor.privateEditor || prefs.incognitoMode)
    pendingSuggestionSpace = target.readUndoAnchor()
    pendingSwipeWordUndo = insertion to pendingSuggestionSpace
    pendingSmartUndoPair = null

    if (editor.languageToolsAllowed) {
        host.dictionaryStoreOrNull()?.recordTypedWord(
            word = top,
            previousWord = p1.takeIf { it.isNotEmpty() },
            learningEnabled = prefs.learningEnabled,
            incognito = prefs.incognitoMode,
            previousTwoWord = p2.takeIf { it.isNotEmpty() },
            wasSentenceStart = atStart,
            locale = prefs.activeLocale,
            appPackage = appPkg
        )
    }

    recordEditorUndo(
        host = host,
        target = target,
        beforeText = selected,
        afterText = insertion,
        reason = UndoReason.INSERT,
        label = UndoLabels.format(prefs.activeLocale, UndoLabelKind.UNDO_SWIPE)
    )
    host.updateUiState {
        it.copy(
            proactiveUndo = undoManager.activeBanner(),
            shiftState = if (it.shiftState == ShiftState.ONCE) ShiftState.OFF else it.shiftState
        )
    }

    if (candidates.size > 1) {
        // Keep post-swipe 1-tap alternative chips intact instead of letting an async
        // next-word refresh overwrite them immediately after commit.
        suggestionJob?.cancel()
        suggestionJob = null
        suggestionGeneration.incrementAndGet()
        host.updateUiState {
            it.copy(
                suggestions = candidates.drop(1).map { alt ->
                    SuggestionChip(
                        text = alt,
                        isCorrection = false,
                        replaceCharCount = top.length + 1
                    )
                },
                isTyping = true
            )
        }
    } else {
        refreshContextAndSuggestions(host, target)
    }
}

