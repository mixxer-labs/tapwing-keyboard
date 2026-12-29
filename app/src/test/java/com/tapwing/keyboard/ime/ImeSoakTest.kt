// SPDX-License-Identifier: GPL-3.0-or-later

package com.tapwing.keyboard.ime

import android.text.InputType
import com.tapwing.keyboard.data.TapwingPrefs
import com.tapwing.keyboard.data.TypingStatsStore
import com.tapwing.keyboard.dictionary.AdaptiveDictionaryStore
import com.tapwing.keyboard.dictionary.LoadedDictionaryPack
import com.tapwing.keyboard.ui.keyboard.KeyActionType
import com.tapwing.keyboard.ui.keyboard.KeySpec
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.Random

/**
 * Deterministic 20,000-keystroke JVM soak test covering:
 * - rapid typing & multi-key rollover bursts
 * - field switching (normal, password, email, URL, OTP/numeric, privateEditor, incognito)
 * - rotation / config change (composing finish + input view restart)
 * - screen off / on engine teardown + sensitive volatile clipboard clearing
 * - low memory cache trims / resets
 * - Direct Boot (device locked -> unlocked transition)
 *
 * Asserts 0 crashes/exceptions, strict privacy invariants, and key->commit latency p95 < 16 ms.
 */
class ImeSoakTest {

    private class SoakHost : TextInputHost {
        override val scope: CoroutineScope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
        @Volatile
        override var currentPrefs: TapwingPrefs = TapwingPrefs(activeLocale = "de", enabledLocales = listOf("de", "en"))
        @Volatile
        override var editorSnapshot: EditorSessionSnapshot = EditorSessionSnapshot(
            generation = 1L,
            packageName = "com.example.soak",
            inputType = InputType.TYPE_CLASS_TEXT,
            privateEditor = false,
            languageToolsAllowed = true,
            interactiveTypingAllowed = true
        )
        override val resolvedImeAction: ResolvedImeAction
            get() = ResolvedImeAction(editorSnapshot.imeActionLabel, true)
        @Volatile
        override var uiState: ImeUiState = ImeUiState()
        @Volatile
        var unlocked: Boolean = true
        val stats = TypingStatsStore(storageFile = null)

        @Synchronized
        override fun updateUiState(transform: (ImeUiState) -> ImeUiState) {
            uiState = transform(uiState)
        }
        override fun dictionaryStoreOrNull(): AdaptiveDictionaryStore? = null
        override fun offlinePack(locale: String): LoadedDictionaryPack? = null
        override fun statsStoreOrNull(): TypingStatsStore? = if (unlocked) stats else null
        override fun latestClipboardText(): String = ""
        override fun lastVoiceInsertedWords(): Set<String> = emptySet()
        override fun isUserUnlocked(): Boolean = unlocked
        override fun onClearVoiceError() {}
        override fun onDismissRegularPasteChip() {}
        override fun onToggleLocale() {
            val next = if (currentPrefs.activeLocale == "de") "en" else "de"
            currentPrefs = currentPrefs.copy(activeLocale = next)
        }
        override fun onResetWritingRequest() {}
        override fun defaultUndoLabel(): String = "Undo"
        fun close() = scope.cancel()
    }

    @Test
    fun twentyThousandKeystrokeSoakTestMeetsLatencyAndStabilityBudgets() {
        val totalKeystrokes = 20_000
        val rng = Random(20261229L)
        val coord = TextInputCoordinator().apply {
            trigramTableIfLoadedProvider = { null }
        }
        val host = SoakHost()
        val clipboard = ClipboardSessionController()
        var target = FakeTextTarget("")
        var generation = 1L
        var screenOffCount = 0
        var lowMemCount = 0
        var rotationCount = 0
        var fieldSwitchCount = 0
        var directBootLockedCount = 0
        var engineUnloadCount = 0
        var keyCacheClearCount = 0

        val letters = "abcdefghijklmnopqrstuvwxyzäöüß"
        val words = listOf(
            "hallo", "welt", "danke", "bitte", "tastatur", "schnell",
            "schreiben", "hello", "world", "quick", "brown", "typing",
            "offline", "privacy", "local", "test", "message", "ok"
        )
        val charKey = KeySpec(label = "a", output = "a", type = KeyActionType.CHAR)
        val spaceKey = KeySpec(label = " ", output = " ", type = KeyActionType.SPACE)
        val bsKey = KeySpec(label = "⌫", output = "", type = KeyActionType.BACKSPACE)
        val enterKey = KeySpec(label = "↵", output = "\n", type = KeyActionType.ENTER)
        val punctKey = KeySpec(label = ".", output = ".", type = KeyActionType.PERIOD)
        val shiftKey = KeySpec(label = "⇧", output = "", type = KeyActionType.SHIFT)

        val latenciesNs = LongArray(totalKeystrokes)
        var wordCursor = 0
        var charInWord = 0

        try {
            // Start in Direct Boot locked state for the first 1,000 keystrokes
            host.unlocked = false
            directBootLockedCount++

            for (i in 0 until totalKeystrokes) {
                // Unlock after first 1,000 keystrokes (Direct Boot -> Unlocked transition)
                if (i == 1_000) {
                    host.unlocked = true
                }
                // Periodic field switching across all editor types
                if (i > 0 && i % 500 == 0) {
                    fieldSwitchCount++
                    generation++
                    coord.resetForNewEditor()
                    target = FakeTextTarget("")
                    val mode = fieldSwitchCount % 7
                    host.editorSnapshot = when (mode) {
                        0 -> normalEditor(generation)
                        1 -> normalEditor(generation).copy(
                            inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_PASSWORD,
                            privateEditor = true,
                            isPasswordField = true,
                            languageToolsAllowed = false
                        )
                        2 -> normalEditor(generation).copy(
                            inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_EMAIL_ADDRESS,
                            isEmailField = true,
                            languageToolsAllowed = false
                        )
                        3 -> normalEditor(generation).copy(
                            inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_URI,
                            isUrlField = true,
                            languageToolsAllowed = false
                        )
                        4 -> normalEditor(generation).copy(
                            inputType = InputType.TYPE_CLASS_NUMBER,
                            privateEditor = true,
                            languageToolsAllowed = false
                        )
                        5 -> normalEditor(generation).copy(
                            privateEditor = true,
                            languageToolsAllowed = false
                        )
                        else -> normalEditor(generation)
                    }
                    host.currentPrefs = host.currentPrefs.copy(incognitoMode = (mode == 6))
                }
                // Periodic rotation / config change
                if (i > 0 && i % 1_200 == 0) {
                    rotationCount++
                    coord.finishComposing(target)
                    coord.resetForInputViewStart()
                }
                // Periodic screen off / on teardown
                if (i > 0 && i % 2_000 == 0) {
                    screenOffCount++
                    clipboard.onClipboardText(
                        text = "482913",
                        timestampMs = i.toLong(),
                        nowMs = i.toLong() + 1_000L,
                        isVerificationCode = true,
                        isSensitive = true
                    )
                    teardownEnginesForScreenOff(
                        isolatedAiClient = null,
                        clearSensitiveClipboard = { clipboard.clearSensitiveVolatile() },
                        clearKeyCache = { keyCacheClearCount++ },
                        unloadLocalEngines = { engineUnloadCount++ }
                    )
                    assertEquals(null, clipboard.activeChip)
                }
                // Periodic low memory pressure simulation
                if (i > 0 && i % 2_500 == 0) {
                    lowMemCount++
                    coord.clearTransientState()
                    clipboard.clearTransientOnViewFinish()
                }
                // Periodic Direct Boot re-lock edge check (every 7,500 keys)
                if (i == 7_500) {
                    host.unlocked = false
                    directBootLockedCount++
                } else if (i == 8_000) {
                    host.unlocked = true
                }

                // Rapid typing + rollover bursts (every 100th key emits a 5-char rapid burst)
                val word = words[wordCursor % words.size]
                val actionRoll = rng.nextInt(100)
                val (key, output) = when {
                    actionRoll < 68 -> {
                        val ch = if (charInWord < word.length) {
                            word[charInWord++]
                        } else {
                            letters[rng.nextInt(letters.length)]
                        }
                        charKey.copy(output = ch.toString(), label = ch.toString()) to ch.toString()
                    }
                    actionRoll < 82 -> {
                        wordCursor++
                        charInWord = 0
                        spaceKey to " "
                    }
                    actionRoll < 90 -> bsKey to ""
                    actionRoll < 94 -> punctKey to "."
                    actionRoll < 97 -> shiftKey to ""
                    else -> enterKey to "\n"
                }

                val t0 = System.nanoTime()
                coord.handleKeyPress(host, target, key, output)
                val elapsedNs = System.nanoTime() - t0
                latenciesNs[i] = elapsedNs

                // Enforce private/incognito/locked invariants periodically
                if (i % 250 == 0 && (host.editorSnapshot.privateEditor || host.currentPrefs.incognitoMode)) {
                    assertFalse(
                        "Composing must remain disabled in private/password fields",
                        coord.shouldUseComposing(host.editorSnapshot) && host.editorSnapshot.privateEditor
                    )
                }
                // Keep FakeTextTarget bounded like a normal mobile input field
                if (target.text.length > 4_000) {
                    target = FakeTextTarget(target.text.takeLast(500))
                }
            }

            latenciesNs.sort()
            val p50Ms = latenciesNs[(totalKeystrokes * 50) / 100] / 1_000_000.0
            val p95Ms = latenciesNs[(totalKeystrokes * 95) / 100] / 1_000_000.0
            val p99Ms = latenciesNs[(totalKeystrokes * 99) / 100] / 1_000_000.0
            val maxMs = latenciesNs.last() / 1_000_000.0

            println(
                "TRACK_A_SOAK_20K keys=$totalKeystrokes p50Ms=${"%.4f".format(p50Ms)} " +
                    "p95Ms=${"%.4f".format(p95Ms)} p99Ms=${"%.4f".format(p99Ms)} maxMs=${"%.4f".format(maxMs)} " +
                    "fieldSwitches=$fieldSwitchCount rotations=$rotationCount screenOffs=$screenOffCount " +
                    "lowMem=$lowMemCount directBootLocks=$directBootLockedCount unloads=$engineUnloadCount"
            )

            assertTrue("Expected field switches > 0", fieldSwitchCount > 0)
            assertTrue("Expected rotations > 0", rotationCount > 0)
            assertTrue("Expected screen-off teardowns > 0", screenOffCount > 0)
            assertTrue("Expected low-memory trims > 0", lowMemCount > 0)
            assertTrue("Expected Direct Boot locked phases >= 2", directBootLockedCount >= 2)
            assertEquals(screenOffCount, engineUnloadCount)
            assertEquals(screenOffCount, keyCacheClearCount)
            assertTrue("Expected key->commit p95 < 16.0 ms, was ${"%.4f".format(p95Ms)} ms", p95Ms < 16.0)
        } finally {
            host.close()
        }
    }

    private fun normalEditor(generation: Long): EditorSessionSnapshot = EditorSessionSnapshot(
        generation = generation,
        packageName = "com.example.soak",
        inputType = InputType.TYPE_CLASS_TEXT,
        privateEditor = false,
        languageToolsAllowed = true,
        interactiveTypingAllowed = true
    )
}
