// SPDX-License-Identifier: MIT

package com.tapwing.keyboard.voice

import android.view.inputmethod.EditorInfo
import com.tapwing.keyboard.data.TapwingPrefs
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class Wave2VoiceStudioTest {

    @Test
    fun resolveVoiceLanguageBadge_handlesSingleAndMultilingualPairs() {
        val singleDe = TapwingPrefs(
            activeLocale = "de",
            enabledLocales = listOf("de", "en"),
            voiceMultilingualCodeSwitching = false
        )
        assertEquals("DE", resolveVoiceLanguageBadge(singleDe))

        val deEn = TapwingPrefs(
            activeLocale = "de",
            enabledLocales = listOf("de", "en"),
            voiceMultilingualCodeSwitching = true
        )
        assertEquals("DE+EN", resolveVoiceLanguageBadge(deEn))

        val deFr = TapwingPrefs(
            activeLocale = "de_CH",
            enabledLocales = listOf("de_CH", "fr"),
            voiceMultilingualCodeSwitching = true
        )
        assertEquals("DE+FR", resolveVoiceLanguageBadge(deFr))

        val singleEnabledMultiFlag = TapwingPrefs(
            activeLocale = "it",
            enabledLocales = listOf("it"),
            voiceMultilingualCodeSwitching = true
        )
        assertEquals("IT", resolveVoiceLanguageBadge(singleEnabledMultiFlag))
    }

    @Test
    fun voiceSilenceTracker_ignoresNoiseFloorAndDetectsSpeechAndSilence() {
        val tracker = VoiceSilenceTracker()
        tracker.reset(nowMs = 1_000L)

        // Quiet silence frames should never trigger speechDetected.
        assertFalse(tracker.observe(rmsDb = -1.0f, nowMs = 1_100L))
        assertFalse(tracker.observe(rmsDb = 0.5f, nowMs = 1_200L))
        assertFalse(tracker.speechDetected)
        assertFalse(tracker.shouldAutoStop(nowMs = 20_000L, timeoutMs = 3_000L))

        // Clear speech crosses dynamic threshold.
        assertTrue(tracker.observe(rmsDb = 6.5f, nowMs = 2_000L))
        assertTrue(tracker.speechDetected)
        assertFalse(tracker.shouldAutoStop(nowMs = 4_500L, timeoutMs = 3_000L))
        assertTrue(tracker.shouldAutoStop(nowMs = 5_100L, timeoutMs = 3_000L))
        assertFalse(tracker.shouldAutoStop(nowMs = 10_000L, timeoutMs = 0L))
    }

    @Test
    fun voiceSilenceTracker_adaptsUpwardToNoisyBackground() {
        val tracker = VoiceSilenceTracker()
        tracker.reset(nowMs = 0L)
        repeat(40) { idx ->
            tracker.observe(rmsDb = 1.8f, nowMs = idx * 100L)
        }
        assertTrue(tracker.noiseFloorDb > 0.0f)
        assertFalse(tracker.speechDetected)
    }

    @Test
    fun resolveVoiceEditorActionKind_mapsImeActionsAccurately() {
        assertEquals(VoiceEditorActionKind.SEND, resolveVoiceEditorActionKind(EditorInfo.IME_ACTION_SEND))
        assertEquals(VoiceEditorActionKind.SEARCH, resolveVoiceEditorActionKind(EditorInfo.IME_ACTION_SEARCH))
        assertEquals(VoiceEditorActionKind.SEARCH, resolveVoiceEditorActionKind(EditorInfo.IME_ACTION_GO))
        assertEquals(VoiceEditorActionKind.RETURN, resolveVoiceEditorActionKind(EditorInfo.IME_ACTION_DONE))
        assertEquals(VoiceEditorActionKind.RETURN, resolveVoiceEditorActionKind(EditorInfo.IME_ACTION_NONE))
    }

    @Test
    fun canUndoCommittedDictation_matchesTrailingCursorTextOnly() {
        assertTrue(canUndoCommittedDictation("Hallo Welt ", "Test Hallo Welt "))
        assertFalse(canUndoCommittedDictation("Hallo Welt ", "Test Hallo Welt?"))
        assertFalse(canUndoCommittedDictation("", "Test"))
        assertFalse(canUndoCommittedDictation(null, "Test"))
        assertFalse(canUndoCommittedDictation("Hallo", null))
    }
}
