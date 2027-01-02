// SPDX-License-Identifier: MIT

package com.tapwing.keyboard.voice

import com.tapwing.keyboard.ai.SherpaOnlineStreamingEngine
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class StreamingRefineRaceTest {

    @Test
    fun acceptsPartialsAndRefinesExactlyOnceForMatchingSession() {
        val merger = TwoStageVoiceMerger()
        merger.begin(sessionId = 10L, editorGeneration = 3L)

        assertEquals("Hallo", merger.acceptPartial(10L, 3L, " Hallo "))
        assertEquals("Hallo Welt", merger.acceptPartial(10L, 3L, "Hallo Welt"))
        assertEquals("Hallo Welt.", merger.acceptFinalRefine(10L, 3L, "Hallo Welt."))
        assertTrue(merger.isCommitted(10L))

        // Duplicate final refine or late partial after commit must be dropped.
        assertNull(merger.acceptFinalRefine(10L, 3L, "Hallo Welt!"))
        assertNull(merger.acceptPartial(10L, 3L, "Hallo Welt late"))
    }

    @Test
    fun dropsStaleSessionAndEditorGenerationMismatches() {
        val merger = TwoStageVoiceMerger()
        merger.begin(sessionId = 2L, editorGeneration = 7L)

        assertNull(merger.acceptPartial(1L, 7L, "stale session"))
        assertNull(merger.acceptPartial(2L, 6L, "stale editor"))
        assertNull(merger.acceptFinalRefine(1L, 7L, "stale final"))
        assertNull(merger.acceptFinalRefine(2L, 8L, "wrong editor final"))
        assertFalse(merger.isCommitted(2L))
    }

    @Test
    fun cancelBeforeRefinePreventsCommitAndClearsPartial() {
        val merger = TwoStageVoiceMerger()
        merger.begin(sessionId = 5L, editorGeneration = 1L)

        assertEquals("Test satz", merger.acceptPartial(5L, 1L, "Test satz"))
        merger.cancel(5L)
        assertTrue(merger.isCancelled(5L))
        assertEquals("", merger.currentPartial(5L))
        assertNull(merger.acceptPartial(5L, 1L, "after cancel"))
        assertNull(merger.acceptFinalRefine(5L, 1L, "final after cancel"))
    }

    @Test
    fun blankFinalRefineFallsBackToLatestPartial() {
        val merger = TwoStageVoiceMerger()
        merger.begin(sessionId = 9L, editorGeneration = 4L)

        assertEquals("Guten Morgen", merger.acceptPartial(9L, 4L, "Guten Morgen"))
        assertEquals("Guten Morgen", merger.acceptFinalRefine(9L, 4L, "   "))
        assertTrue(merger.isCommitted(9L))
    }

    @Test
    fun rapidSessionRestartIsolatesOldRefineCallbacks() {
        val merger = TwoStageVoiceMerger()
        merger.begin(sessionId = 1L, editorGeneration = 1L)
        assertEquals("first", merger.acceptPartial(1L, 1L, "first"))

        merger.begin(sessionId = 2L, editorGeneration = 1L)
        assertNull(merger.acceptFinalRefine(1L, 1L, "old refine"))
        assertEquals("second", merger.acceptFinalRefine(2L, 1L, "second"))
    }

    @Test
    fun pcm16LeToFloatArrayConvertsBoundsSafely() {
        // 0, +16384 (~0.5), -32768 (-1.0)
        val bytes = byteArrayOf(
            0x00, 0x00,
            0x00, 0x40,
            0x00, 0x80.toByte()
        )
        val samples = SherpaOnlineStreamingEngine.pcm16LeToFloatArray(bytes, bytes.size)
        assertEquals(3, samples.size)
        assertEquals(0f, samples[0], 1e-4f)
        assertEquals(0.5f, samples[1], 1e-4f)
        assertEquals(-1.0f, samples[2], 1e-4f)
    }
}
