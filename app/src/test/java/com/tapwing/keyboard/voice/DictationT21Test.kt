// SPDX-License-Identifier: GPL-3.0-or-later

package com.tapwing.keyboard.voice

import com.tapwing.keyboard.stt.RawSwapPolicy
import com.tapwing.keyboard.undo.UndoManager
import com.tapwing.keyboard.undo.UndoReason
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class DictationT21Test {

    @Test
    fun rawAndCleanedToggleSwapsAtomicallyBothDirections() {
        val cleaned = "Hallo Welt, wir treffen uns morgen."
        val raw = "äh hallo welt wir treffen uns morgen"

        // First toggle: cleaned -> raw
        val toRaw = RawSwapPolicy.toggleTarget(
            cleanedText = cleaned,
            rawTranscript = raw,
            currentlyShowingRaw = false,
            currentTargetText = cleaned
        )
        assertNotNull(toRaw)
        assertEquals(raw, toRaw?.replacementText)
        assertTrue(toRaw?.nowShowingRaw == true)

        // Second toggle: raw -> cleaned
        val backToCleaned = RawSwapPolicy.toggleTarget(
            cleanedText = cleaned,
            rawTranscript = raw,
            currentlyShowingRaw = true,
            currentTargetText = raw
        )
        assertNotNull(backToCleaned)
        assertEquals(cleaned, backToCleaned?.replacementText)
        assertFalse(backToCleaned?.nowShowingRaw == true)
    }

    @Test
    fun rawAndCleanedToggleRefusesSwapAfterManualEdit() {
        val result = RawSwapPolicy.toggleTarget(
            cleanedText = "Hallo Welt.",
            rawTranscript = "äh hallo welt",
            currentlyShowingRaw = false,
            currentTargetText = "Hallo lieber Freund."
        )
        assertNull(result)
    }

    @Test
    fun undoManagerTracksShowingRawTranscriptState() {
        val undo = UndoManager()
        undo.record("", "Hallo Welt.", UndoReason.VOICE_INSERT, "Diktat rückgängig")
        assertTrue(undo.attachRawTranscript("äh hallo welt", showingRaw = false))
        assertEquals("äh hallo welt", undo.activeBanner()?.rawTranscript)
        assertFalse(undo.activeBanner()?.showingRawTranscript == true)

        assertTrue(undo.attachRawTranscript("äh hallo welt", showingRaw = true))
        assertTrue(undo.activeBanner()?.showingRawTranscript == true)
    }

    @Test
    fun editedBlockLearningBlockedInPrivateIncognitoAndDisabledModes() {
        val block = "Wir treffen uns mit Maier"
        assertFalse(
            com.tapwing.keyboard.ime.VoiceCoordinatorCore.shouldLearnFromEditedBlock(
                committed = block,
                learningEnabled = true,
                incognitoMode = false,
                privateEditor = true,
                languageToolsAllowed = true
            )
        )
        assertFalse(
            com.tapwing.keyboard.ime.VoiceCoordinatorCore.shouldLearnFromEditedBlock(
                committed = block,
                learningEnabled = true,
                incognitoMode = true,
                privateEditor = false,
                languageToolsAllowed = true
            )
        )
        assertFalse(
            com.tapwing.keyboard.ime.VoiceCoordinatorCore.shouldLearnFromEditedBlock(
                committed = block,
                learningEnabled = true,
                incognitoMode = false,
                privateEditor = false,
                languageToolsAllowed = false
            )
        )
        assertFalse(
            com.tapwing.keyboard.ime.VoiceCoordinatorCore.shouldLearnFromEditedBlock(
                committed = block,
                learningEnabled = false,
                incognitoMode = false,
                privateEditor = false,
                languageToolsAllowed = true
            )
        )
        assertTrue(
            com.tapwing.keyboard.ime.VoiceCoordinatorCore.shouldLearnFromEditedBlock(
                committed = block,
                learningEnabled = true,
                incognitoMode = false,
                privateEditor = false,
                languageToolsAllowed = true
            )
        )
    }

    @Test
    fun editorSwitchInvalidatesRamRetryAudioImmediately() {
        val guard = VoiceSessionLifecycleGuard()
        val s1 = guard.beginSession()
        val audio = ByteArray(WavHeaderUtil.HEADER_BYTES + 256) { 9 }
        assertTrue(guard.registerRetryAudioBytes(s1, audio))
        assertTrue(guard.hasValidRetryArtifact())

        // Simulate editor switch calling clearPendingRetryAudio() -> clearRetryArtifact()
        guard.clearRetryArtifact()
        assertFalse(guard.hasValidRetryArtifact())
        assertTrue(audio.all { it == 0.toByte() })
    }
}
