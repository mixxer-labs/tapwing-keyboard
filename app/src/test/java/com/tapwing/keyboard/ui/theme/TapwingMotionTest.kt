// SPDX-License-Identifier: GPL-3.0-or-later

package com.tapwing.keyboard.ui.theme

import androidx.compose.animation.core.SnapSpec
import androidx.compose.animation.core.SpringSpec
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class TapwingMotionTest {

    @Test
    fun canonicalTokensReturnSpringSpecsWhenAnimationsEnabled() {
        val fast = TapwingMotion.fast<Float>()
        val default = TapwingMotion.default<Float>()
        val bouncy = TapwingMotion.bouncy<Float>()

        assertTrue(fast is SpringSpec)
        assertTrue(default is SpringSpec)
        assertTrue(bouncy is SpringSpec)

        fast as SpringSpec<Float>
        default as SpringSpec<Float>
        bouncy as SpringSpec<Float>

        assertEquals(0.86f, fast.dampingRatio, 0.0001f)
        assertEquals(1200f, fast.stiffness, 0.0001f)
        assertEquals(0.85f, default.dampingRatio, 0.0001f)
        assertEquals(520f, default.stiffness, 0.0001f)
        assertEquals(0.74f, bouncy.dampingRatio, 0.0001f)
        assertEquals(700f, bouncy.stiffness, 0.0001f)
    }

    @Test
    fun canonicalTokensPreserveOrderingInvariants() {
        val fast = TapwingMotion.fast<Float>() as SpringSpec<Float>
        val default = TapwingMotion.default<Float>() as SpringSpec<Float>
        val bouncy = TapwingMotion.bouncy<Float>() as SpringSpec<Float>

        assertTrue(fast.stiffness > bouncy.stiffness)
        assertTrue(bouncy.stiffness > default.stiffness)
        assertTrue(bouncy.dampingRatio < fast.dampingRatio)
    }

    @Test
    fun reduceAnimationsReturnsSnapSpecForAllTokensAndAliases() {
        assertTrue(TapwingMotion.fast<Float>(reduceAnimations = true) is SnapSpec)
        assertTrue(TapwingMotion.default<Float>(reduceAnimations = true) is SnapSpec)
        assertTrue(TapwingMotion.bouncy<Float>(reduceAnimations = true) is SnapSpec)

        assertTrue(TapwingMotion.fastSpatial<Float>(reduceAnimations = true) is SnapSpec)
        assertTrue(TapwingMotion.defaultSpatial<Float>(reduceAnimations = true) is SnapSpec)
        assertTrue(TapwingMotion.slowSpatial<Float>(reduceAnimations = true) is SnapSpec)
        assertTrue(TapwingMotion.fastEffects<Float>(reduceAnimations = true) is SnapSpec)
        assertTrue(TapwingMotion.defaultEffects<Float>(reduceAnimations = true) is SnapSpec)
        assertTrue(TapwingMotion.slowEffects<Float>(reduceAnimations = true) is SnapSpec)
        assertTrue(TapwingMotion.keyPress<Float>(reduceAnimations = true) is SnapSpec)
    }

    @Test
    fun aliasesDelegateCleanlyToCanonicalTokens() {
        val fast = TapwingMotion.fast<Float>()
        val default = TapwingMotion.default<Float>()

        assertEquals(fast, TapwingMotion.fastSpatial<Float>())
        assertEquals(default, TapwingMotion.defaultSpatial<Float>())
        assertEquals(default, TapwingMotion.slowSpatial<Float>())
        assertEquals(fast, TapwingMotion.fastEffects<Float>())
        assertEquals(default, TapwingMotion.defaultEffects<Float>())
        assertEquals(default, TapwingMotion.slowEffects<Float>())
        assertEquals(fast, TapwingMotion.keyPress<Float>())
    }

    @Test
    fun shouldReduceAnimationsRespectsPowerSaveAndSystemScale() {
        assertFalse(shouldReduceAnimations(isPowerSaveMode = false, animatorDurationScale = 1f))
        assertFalse(shouldReduceAnimations(isPowerSaveMode = false, animatorDurationScale = 0.5f))
        assertTrue(shouldReduceAnimations(isPowerSaveMode = true, animatorDurationScale = 1f))
        assertTrue(shouldReduceAnimations(isPowerSaveMode = false, animatorDurationScale = 0f))
        assertTrue(shouldReduceAnimations(isPowerSaveMode = false, animatorDurationScale = -1f))
        assertTrue(shouldReduceAnimations(isPowerSaveMode = true, animatorDurationScale = 0f))
    }
}
