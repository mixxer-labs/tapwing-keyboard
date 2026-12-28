// SPDX-License-Identifier: GPL-3.0-or-later

package com.tapwing.keyboard.ime

import android.text.InputType
import com.tapwing.keyboard.data.TapwingPrefs
import com.tapwing.keyboard.dictionary.AdaptiveDictionaryStore
import com.tapwing.keyboard.dictionary.LoadedDictionaryPack
import com.tapwing.keyboard.dictionary.SuggestionEngine
import com.tapwing.keyboard.dictionary.TrigramTable
import com.tapwing.keyboard.data.TypingStatsStore
import com.tapwing.keyboard.quality.TypingCorpus
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.concurrent.atomic.AtomicInteger

/**
 * Step 2.5 benchmark & regression suite:
 * - Verifies everyday UX helpers (OTP extraction, undo/redo, double-space period, cursor move, backspace swipe)
 * - Verifies `refreshContextAndSuggestions` does NOT run trigram/touchOffset providers synchronously on caller thread
 * - Measures key-press-to-suggestion p50/p95 latency and coordinator init time
 */
class EverydayPolishAndPerfTest {

    private class CountingHost(
        override var currentPrefs: TapwingPrefs = TapwingPrefs(activeLocale = "de", enabledLocales = listOf("de", "en")),
        override var editorSnapshot: EditorSessionSnapshot = EditorSessionSnapshot(
            generation = 1L,
            packageName = "com.example.notes",
            inputType = InputType.TYPE_CLASS_TEXT,
            privateEditor = false,
            languageToolsAllowed = true,
            interactiveTypingAllowed = true
        ),
        private val pack: LoadedDictionaryPack? = null
    ) : TextInputHost {
        override val scope: CoroutineScope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
        override val resolvedImeAction: ResolvedImeAction = ResolvedImeAction(editorSnapshot.imeActionLabel, true)
        @Volatile
        override var uiState: ImeUiState = ImeUiState()
        @Synchronized
        override fun updateUiState(transform: (ImeUiState) -> ImeUiState) {
            uiState = transform(uiState)
        }
        override fun dictionaryStoreOrNull(): AdaptiveDictionaryStore? = null
        override fun offlinePack(locale: String): LoadedDictionaryPack? = pack
        override fun statsStoreOrNull(): TypingStatsStore? = null
        override fun latestClipboardText(): String = ""
        override fun lastVoiceInsertedWords(): Set<String> = emptySet()
        override fun isUserUnlocked(): Boolean = false
        override fun onClearVoiceError() {}
        override fun onDismissRegularPasteChip() {}
        override fun onToggleLocale() {}
        override fun onResetWritingRequest() {}
        override fun defaultUndoLabel(): String = "Undo"
        fun close() = scope.cancel()
    }

    @Test
    fun refreshContextRunsHeavyProvidersOffCallerThread() {
        val callerThread = Thread.currentThread()
        val trigramOnCaller = AtomicInteger(0)
        val trigramCalls = AtomicInteger(0)
        val coord = TextInputCoordinator(
            trigramTableProvider = {
                trigramCalls.incrementAndGet()
                if (Thread.currentThread() === callerThread) {
                    trigramOnCaller.incrementAndGet()
                }
                TrigramTable.empty("de")
            }
        )
        val host = CountingHost()
        try {
            val target = FakeTextTarget("Hallo Welt ich ")
            coord.refreshContextAndSuggestions(host, target, force = true)
            // Give background Dispatchers.Default coroutine time to complete
            val deadline = System.currentTimeMillis() + 2_000L
            while (trigramCalls.get() == 0 && System.currentTimeMillis() < deadline) {
                Thread.sleep(5L)
            }
            assertTrue("Expected trigramTableProvider to be called on background dispatcher", trigramCalls.get() >= 1)
            assertEquals("trigramTableProvider must NEVER block caller/main thread", 0, trigramOnCaller.get())
        } finally {
            host.close()
        }
    }

    @Test
    fun measureColdStartInitAndKeystrokeSuggestionLatency() {
        val initTimesNs = ArrayList<Long>(20)
        repeat(20) {
            val t0 = System.nanoTime()
            val c = TextInputCoordinator()
            initTimesNs += (System.nanoTime() - t0)
            checkNotNull(c)
        }
        val initMedianMs = initTimesNs.sorted()[initTimesNs.size / 2] / 1_000_000.0

        val pack = TypingCorpus.loadBundledDictionaryPack("de")
        val ngram = TypingCorpus.loadStaticNgramTable("de")
        val inputs = listOf("Hal", "Hallo ", "Ich bin ", "Ich hab", "Wir treffen uns mor", "Das ist se", "Bitte prüf", "Danke für d")
        // Warm up
        repeat(5) {
            for (text in inputs) {
                SuggestionEngine.suggestionsFor(text, "de-DE", offlinePack = pack, staticNgramTable = ngram)
            }
        }
        val latMs = ArrayList<Double>(400)
        repeat(50) {
            for (text in inputs) {
                val t0 = System.nanoTime()
                SuggestionEngine.suggestionsFor(text, "de-DE", offlinePack = pack, staticNgramTable = ngram)
                latMs += (System.nanoTime() - t0) / 1_000_000.0
            }
        }
        latMs.sort()
        val p50 = latMs[latMs.size / 2]
        val p95 = latMs[(latMs.size * 95) / 100]
        println("STEP25_PERF coordInitP50Ms=${"%.4f".format(initMedianMs)} suggestP50Ms=${"%.4f".format(p50)} suggestP95Ms=${"%.4f".format(p95)}")
        assertTrue("Expected suggestion p95 < 10 ms (was $p95)", p95 < 10.0)
    }

    @Test
    fun everydayUxHelpersOtpDoubleSpaceUndoRedoAndCursorWork() {
        // 1. OTP extraction (German & English)
        assertEquals("482913", SuggestionEngine.extractOtpFromClipboard("Dein Bestätigungscode lautet 482913."))
        assertEquals("123456", SuggestionEngine.extractOtpFromClipboard("Your verification code is 123-456"))

        // 2. Double-space auto-period + undo/redo
        val coord = TextInputCoordinator()
        val target = FakeTextTarget("Hallo")
        assertTrue(coord.handleSpace(target, nowUptimeMs = 1_000L, doubleSpacePeriodEnabled = true, languageToolsAllowed = true))
        assertTrue(coord.handleSpace(target, nowUptimeMs = 1_200L, doubleSpacePeriodEnabled = true, languageToolsAllowed = true))
        assertEquals("Hallo. ", target.text)
        assertTrue(coord.handleBackspace(target, smartBackspaceUndo = true))
        assertEquals("Hallo ", target.text)

        // 3. Spacebar 2D cursor move + word delete undo
        val editTarget = FakeTextTarget("Eins Zwei Drei")
        coord.moveCursor2D(editTarget, dx = -1, dy = 0)
        assertEquals(editTarget.text.length - 1, editTarget.selStart)
        val endTarget = FakeTextTarget("Hallo Welt")
        coord.deletePreviousWordStep(endTarget)
        assertEquals("Hallo", endTarget.text)
        assertNotNull(coord.finishWordDeleteUndo(endTarget, locale = "de"))
        assertTrue(coord.performUndo(endTarget))
        assertEquals("Hallo Welt", endTarget.text)
        assertTrue(coord.performRedo(endTarget))
        assertEquals("Hallo", endTarget.text)
    }

    @Test
    fun refreshContextCancelsPreviousSuggestionJobOnRapidTyping() {
        val started = java.util.concurrent.atomic.AtomicInteger(0)
        val cancelled = java.util.concurrent.atomic.AtomicInteger(0)
        val coord = TextInputCoordinator(
            trigramTableProvider = {
                val idx = started.incrementAndGet()
                if (idx == 1) {
                    try {
                        Thread.sleep(300L)
                    } catch (_: InterruptedException) {
                        cancelled.incrementAndGet()
                    }
                }
                TrigramTable.empty("de")
            }
        )
        val host = CountingHost()
        try {
            coord.refreshContextAndSuggestions(host, FakeTextTarget("a"), force = true)
            val firstJob = coord.suggestionJob
            assertNotNull("Expected suggestionJob to be tracked on coordinator", firstJob)
            coord.refreshContextAndSuggestions(host, FakeTextTarget("ab"), force = true)
            assertTrue("Expected previous suggestionJob to be cancelled on next keystroke", firstJob?.isCancelled == true)
        } finally {
            host.close()
        }
    }
}
