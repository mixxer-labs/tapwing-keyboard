// SPDX-License-Identifier: GPL-3.0-or-later

package com.tapwing.keyboard.dictionary

import com.tapwing.keyboard.data.SettingsBackupCodec
import com.tapwing.keyboard.data.TapwingPrefs
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class MultiWordSwipeT24Test {

    private val sampleGrid = listOf(
        KeyCenter('h', 60f, 100f),
        KeyCenter('i', 240f, 50f),
        KeyCenter('t', 150f, 50f),
        KeyCenter('o', 280f, 50f),
        KeyCenter('a', 30f, 100f),
        KeyCenter('m', 250f, 150f),
        KeyCenter(' ', 180f, 210f)
    )

    @Test
    fun multiWordSwipeDefaultsToOffAndRoundTrips() {
        val defaults = TapwingPrefs()
        assertFalse("Multi-word swipe must default to OFF", defaults.multiWordSwipeEnabled)

        val json = SettingsBackupCodec.exportToJson(defaults.copy(multiWordSwipeEnabled = true))
        val restored = SettingsBackupCodec.importFromJson(json, TapwingPrefs())
        assertTrue(restored.multiWordSwipeEnabled)
    }

    @Test
    fun spacebarDwellSplitsMultipleWordsCleanly() {
        val trace = listOf(
            // Word 1: "hi"
            SwipePoint(60f, 100f, 0L),
            SwipePoint(240f, 50f, 40L),
            // Dwell on spacebar >= 140 ms
            SwipePoint(180f, 210f, 80L),
            SwipePoint(182f, 212f, 160L),
            SwipePoint(181f, 210f, 240L),
            // Word 2: "to"
            SwipePoint(150f, 50f, 300L),
            SwipePoint(280f, 50f, 350L),
            // Dwell on spacebar again
            SwipePoint(179f, 209f, 400L),
            SwipePoint(180f, 211f, 580L),
            // Word 3: "am"
            SwipePoint(30f, 100f, 640L),
            SwipePoint(250f, 150f, 700L)
        )
        val segments = MultiWordSwipeSplitter.splitBySpacebarDwell(trace, sampleGrid)
        assertEquals(3, segments.size)
        assertEquals(2, segments[0].size)
        assertEquals(2, segments[1].size)
        assertEquals(2, segments[2].size)
    }

    @Test
    fun quickPassAcrossSpacebarDoesNotSplit() {
        val trace = listOf(
            SwipePoint(60f, 100f, 0L),
            SwipePoint(240f, 50f, 40L),
            // Quick 50 ms crossing over spacebar
            SwipePoint(180f, 210f, 80L),
            SwipePoint(182f, 211f, 130L),
            SwipePoint(150f, 50f, 180L),
            SwipePoint(280f, 50f, 220L)
        )
        val segments = MultiWordSwipeSplitter.splitBySpacebarDwell(trace, sampleGrid)
        assertEquals(1, segments.size)
        assertEquals(trace.size, segments[0].size)
    }

    @Test
    fun dwellOnLetterKeyDoesNotSplit() {
        val trace = listOf(
            SwipePoint(60f, 100f, 0L),
            SwipePoint(61f, 100f, 200L),
            SwipePoint(240f, 50f, 260L)
        )
        val segments = MultiWordSwipeSplitter.splitBySpacebarDwell(trace, sampleGrid)
        assertEquals(1, segments.size)
    }
}
