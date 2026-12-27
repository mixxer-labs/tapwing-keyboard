// SPDX-License-Identifier: GPL-3.0-or-later

package com.tapwing.keyboard.voice

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

class VoiceAudioRetentionPrivacyTest {

    private fun createAudioBytes(size: Int = WavHeaderUtil.HEADER_BYTES + 128): ByteArray =
        ByteArray(size) { 7 }

    @Test
    fun defaultRetryTtlIsTwoMinutesMax() {
        assertEquals(2 * 60_000L, VoiceRetryArtifact.DEFAULT_RETRY_TTL_MS)
        var now = 10_000L
        val guard = VoiceSessionLifecycleGuard(clockMs = { now })
        val sessionId = guard.beginSession()
        val audio = createAudioBytes()

        // Requesting a longer TTL is clamped to 2 minutes
        assertTrue(guard.registerRetryAudioBytes(sessionId, audio, maxAgeMs = 10 * 60_000L))
        now += 120_000L
        assertTrue(guard.hasValidRetryArtifact())

        now += 1L
        assertFalse(guard.hasValidRetryArtifact())
        assertNull(guard.consumeValidRetryArtifact())
        assertTrue("Expired retry audio bytes must be zeroed in RAM", audio.all { it == 0.toByte() })
    }

    @Test
    fun retryArtifactClearedAndZeroedOnCancelNewSessionOrInvalidate() {
        val guard = VoiceSessionLifecycleGuard()
        val firstSession = guard.beginSession()
        val firstBytes = createAudioBytes()

        assertTrue(guard.registerRetryAudioBytes(firstSession, firstBytes))
        guard.clearRetryArtifact()
        assertTrue("Cleared bytes must be zeroed", firstBytes.all { it == 0.toByte() })
        assertNull(guard.consumeValidRetryArtifact())

        val secondSession = guard.beginSession()
        val secondBytes = createAudioBytes()
        assertTrue(guard.registerRetryAudioBytes(secondSession, secondBytes))
        guard.invalidateActiveSession()
        assertTrue("Invalidated bytes must be zeroed", secondBytes.all { it == 0.toByte() })
        assertNull(guard.consumeValidRetryArtifact())
    }

    @Test
    fun retryArtifactRejectsOversizedPayloadAndZeroesCallerBuffer() {
        val guard = VoiceSessionLifecycleGuard()
        val sessionId = guard.beginSession()
        val oversized = ByteArray(VoiceRetryArtifact.MAX_RETRY_AUDIO_BYTES + 1) { 3 }
        assertFalse(guard.registerRetryAudioBytes(sessionId, oversized))
        assertTrue(oversized.all { it == 0.toByte() })
        assertFalse(guard.hasValidRetryArtifact())
    }

    @Test
    fun retryArtifactCanOnlyBeConsumedOnce() {
        val guard = VoiceSessionLifecycleGuard()
        val sessionId = guard.beginSession()
        val audio = createAudioBytes()
        assertTrue(guard.registerRetryAudioBytes(sessionId, audio))
        val consumed = guard.consumeValidRetryArtifact()
        assertNotNull(consumed)
        consumed?.wipe()
        assertNull(guard.consumeValidRetryArtifact())
    }

    @Test
    fun voiceControllerDeletesDiskWavImmediatelyAndKeepsNoRingBuffer() {
        val controllerSrc = File("src/main/java/com/tapwing/keyboard/voice/TapwingVoiceController.kt").readText()
        assertFalse(controllerSrc.contains("LastAudioRingBuffer"))
        assertFalse(controllerSrc.contains("lastAudioRingBuffer"))
        assertTrue(controllerSrc.contains("registerRetryAudioBytes"))
        assertTrue(controllerSrc.contains("clearPendingRetryAudio()"))
        assertTrue(controllerSrc.contains("activeAllowRetryArtifact"))

        val ringBufferFile = File("src/main/java/com/tapwing/keyboard/stt/LastAudioRingBuffer.kt")
        assertFalse("LastAudioRingBuffer.kt must stay deleted", ringBufferFile.exists())
    }

    @Test
    fun imeServiceWipesRetryAudioOnScreenOffTrimMemoryAndEditorSwitch() {
        val imeSrc = File("src/main/java/com/tapwing/keyboard/ime/TapwingInputMethodService.kt").readText()
        val trimIdx = imeSrc.indexOf("override fun onTrimMemory")
        assertTrue(trimIdx > 0)
        val trimBlock = imeSrc.substring(trimIdx, (trimIdx + 700).coerceAtMost(imeSrc.length))
        assertTrue(trimBlock.contains("clearPendingRetryAudio()"))

        val screenOffIdx = imeSrc.indexOf("Intent.ACTION_SCREEN_OFF")
        assertTrue(screenOffIdx > 0)
        val screenOffBlock = imeSrc.substring(screenOffIdx, (screenOffIdx + 600).coerceAtMost(imeSrc.length))
        assertTrue(screenOffBlock.contains("voiceCoordinator.cancel(keepRotationResume = false)"))
        assertTrue(screenOffBlock.contains("clearPendingRetryAudio()"))

        val startInputIdx = imeSrc.indexOf("override fun onStartInput(")
        assertTrue(startInputIdx > 0)
        val startInputBlock = imeSrc.substring(startInputIdx, (startInputIdx + 900).coerceAtMost(imeSrc.length))
        assertTrue(startInputBlock.contains("voiceCoordinator.clearPendingRetryAudio()"))

        val finishInputIdx = imeSrc.indexOf("override fun onFinishInput()")
        assertTrue(finishInputIdx > 0)
        val finishInputBlock = imeSrc.substring(finishInputIdx, (finishInputIdx + 800).coerceAtMost(imeSrc.length))
        assertTrue(finishInputBlock.contains("voiceCoordinator.clearPendingRetryAudio()"))
    }
}
