// SPDX-License-Identifier: GPL-3.0-or-later

package com.tapwing.keyboard

import com.tapwing.keyboard.data.TapwingPrefs
import com.tapwing.keyboard.ui.keyboard.RichHapticsEngine
import com.tapwing.keyboard.ui.keyboard.RichHapticsPlayer
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

class RichHapticsPlayerTest {

    private class FakeBackend(
        var hasMotor: Boolean = true,
        val supportedPrimitives: Set<Int> = emptySet(),
        var vibrateResult: Boolean = true,
        var vibrateThrows: Boolean = false,
        var systemResult: Boolean = true
    ) : RichHapticsPlayer.HapticsBackend {
        var hasVibratorCalls = 0
        val queriedPrimitives = mutableListOf<Int>()
        val vibratedCalls = mutableListOf<Pair<Int, Float>>()
        val systemCalls = mutableListOf<Int>()

        override fun hasVibrator(): Boolean {
            hasVibratorCalls++
            return hasMotor
        }

        override fun isPrimitiveSupported(primitiveId: Int): Boolean {
            queriedPrimitives += primitiveId
            return primitiveId in supportedPrimitives
        }

        override fun vibrateComposition(primitiveId: Int, scale: Float): Boolean {
            vibratedCalls += primitiveId to scale
            if (vibrateThrows) throw IllegalStateException("composition failed")
            return vibrateResult
        }

        override fun performSystemHaptic(fallbackConstant: Int): Boolean {
            systemCalls += fallbackConstant
            return systemResult
        }
    }

    @Before
    fun setUp() {
        RichHapticsPlayer.clearCacheForTesting()
    }

    @Test
    fun disabledToggleMakesZeroBackendCalls() {
        val backend = FakeBackend(supportedPrimitives = setOf(RichHapticsEngine.PRIMITIVE_LOW_TICK))
        val played = RichHapticsPlayer.playWithBackend(
            kind = RichHapticsEngine.Kind.LETTER,
            prefs = TapwingPrefs(hapticFeedback = false, hapticUseRichComposition = true),
            apiLevel = 35,
            backend = backend
        )
        assertFalse(played)
        assertEquals(0, backend.hasVibratorCalls)
        assertTrue(backend.queriedPrimitives.isEmpty())
        assertTrue(backend.vibratedCalls.isEmpty())
        assertTrue(backend.systemCalls.isEmpty())
    }

    @Test
    fun defaultPrefsUseSystemHapticsOnceWithoutQueryingPrimitives() {
        val backend = FakeBackend(supportedPrimitives = setOf(RichHapticsEngine.PRIMITIVE_LOW_TICK))
        val played = RichHapticsPlayer.playWithBackend(
            kind = RichHapticsEngine.Kind.LETTER,
            prefs = TapwingPrefs(hapticFeedback = true),
            apiLevel = 35,
            backend = backend
        )
        assertTrue(played)
        assertTrue(backend.queriedPrimitives.isEmpty())
        assertTrue(backend.vibratedCalls.isEmpty())
        assertEquals(listOf(RichHapticsEngine.FALLBACK_KEYBOARD_TAP), backend.systemCalls)
    }

    @Test
    fun api29And30AlwaysUseSystemHapticsEvenWhenRichOptedIn() {
        for (api in listOf(29, 30)) {
            RichHapticsPlayer.clearCacheForTesting()
            val backend = FakeBackend(supportedPrimitives = setOf(RichHapticsEngine.PRIMITIVE_CLICK))
            val played = RichHapticsPlayer.playWithBackend(
                kind = RichHapticsEngine.Kind.CONFIRM,
                prefs = TapwingPrefs(hapticFeedback = true, hapticUseRichComposition = true),
                apiLevel = api,
                backend = backend
            )
            assertTrue(played)
            assertTrue(backend.queriedPrimitives.isEmpty())
            assertTrue(backend.vibratedCalls.isEmpty())
            assertEquals(listOf(RichHapticsEngine.FALLBACK_CONFIRM), backend.systemCalls)
        }
    }

    @Test
    fun missingVibratorFallsBackToSystemHapticWithoutQueryingPrimitives() {
        val backend = FakeBackend(hasMotor = false, supportedPrimitives = setOf(RichHapticsEngine.PRIMITIVE_LOW_TICK))
        val played = RichHapticsPlayer.playWithBackend(
            kind = RichHapticsEngine.Kind.LETTER,
            prefs = TapwingPrefs(hapticFeedback = true, hapticUseRichComposition = true),
            apiLevel = 35,
            backend = backend
        )
        assertTrue(played)
        assertTrue(backend.queriedPrimitives.isEmpty())
        assertTrue(backend.vibratedCalls.isEmpty())
        assertEquals(listOf(RichHapticsEngine.FALLBACK_KEYBOARD_TAP), backend.systemCalls)
    }

    @Test
    fun unsupportedRequestedPrimitiveFallsBackOnce() {
        val backend = FakeBackend(supportedPrimitives = emptySet())
        val played = RichHapticsPlayer.playWithBackend(
            kind = RichHapticsEngine.Kind.LETTER,
            prefs = TapwingPrefs(hapticFeedback = true, hapticUseRichComposition = true),
            apiLevel = 35,
            backend = backend
        )
        assertTrue(played)
        assertEquals(listOf(RichHapticsEngine.PRIMITIVE_LOW_TICK), backend.queriedPrimitives)
        assertTrue(backend.vibratedCalls.isEmpty())
        assertEquals(listOf(RichHapticsEngine.FALLBACK_KEYBOARD_TAP), backend.systemCalls)
    }

    @Test
    fun partialPrimitiveSupportRoutesPerKind() {
        val backend = FakeBackend(supportedPrimitives = setOf(RichHapticsEngine.PRIMITIVE_CLICK))
        val prefs = TapwingPrefs(hapticFeedback = true, hapticUseRichComposition = true, hapticIntensityPercent = 70)

        assertTrue(RichHapticsPlayer.playWithBackend(RichHapticsEngine.Kind.CONFIRM, prefs, 35, backend))
        assertTrue(RichHapticsPlayer.playWithBackend(RichHapticsEngine.Kind.LETTER, prefs, 35, backend))

        assertEquals(listOf(RichHapticsEngine.PRIMITIVE_CLICK to 0.7f), backend.vibratedCalls)
        assertEquals(listOf(RichHapticsEngine.FALLBACK_KEYBOARD_TAP), backend.systemCalls)
    }

    @Test
    fun richFailureOrExceptionFallsBackExactlyOnce() {
        val throwingBackend = FakeBackend(
            supportedPrimitives = setOf(RichHapticsEngine.PRIMITIVE_THUD),
            vibrateThrows = true
        )
        val prefs = TapwingPrefs(hapticFeedback = true, hapticUseRichComposition = true)
        assertTrue(RichHapticsPlayer.playWithBackend(RichHapticsEngine.Kind.SOFT, prefs, 35, throwingBackend))
        assertEquals(1, throwingBackend.vibratedCalls.size)
        assertEquals(listOf(RichHapticsEngine.FALLBACK_LONG_PRESS), throwingBackend.systemCalls)

        RichHapticsPlayer.clearCacheForTesting()
        val falseBackend = FakeBackend(
            supportedPrimitives = setOf(RichHapticsEngine.PRIMITIVE_TICK),
            vibrateResult = false
        )
        assertTrue(RichHapticsPlayer.playWithBackend(RichHapticsEngine.Kind.TRACKPAD_TICK, prefs, 35, falseBackend))
        assertEquals(1, falseBackend.vibratedCalls.size)
        assertEquals(listOf(RichHapticsEngine.FALLBACK_CLOCK_TICK), falseBackend.systemCalls)
    }

    @Test
    fun systemHapticFalseIsRespectedWithoutRetryOrCompositionOverride() {
        val backend = FakeBackend(
            supportedPrimitives = setOf(RichHapticsEngine.PRIMITIVE_LOW_TICK),
            systemResult = false
        )
        val played = RichHapticsPlayer.playWithBackend(
            kind = RichHapticsEngine.Kind.LETTER,
            prefs = TapwingPrefs(hapticFeedback = true, hapticUseRichComposition = false),
            apiLevel = 35,
            backend = backend
        )
        assertFalse(played)
        assertTrue(backend.vibratedCalls.isEmpty())
        assertEquals(listOf(RichHapticsEngine.FALLBACK_KEYBOARD_TAP), backend.systemCalls)
    }

    @Test
    fun supportedRichCompositionPlaysOnceAndCachesSupportLookup() {
        val backend = FakeBackend(supportedPrimitives = setOf(RichHapticsEngine.PRIMITIVE_LOW_TICK))
        val prefs = TapwingPrefs(hapticFeedback = true, hapticUseRichComposition = true, hapticIntensityPercent = 80)

        assertTrue(RichHapticsPlayer.playWithBackend(RichHapticsEngine.Kind.LETTER, prefs, 35, backend))
        assertTrue(RichHapticsPlayer.playWithBackend(RichHapticsEngine.Kind.LETTER, prefs, 35, backend))

        assertEquals(2, backend.vibratedCalls.size)
        assertEquals(listOf(RichHapticsEngine.PRIMITIVE_LOW_TICK), backend.queriedPrimitives)
        assertTrue(backend.systemCalls.isEmpty())
    }
}
