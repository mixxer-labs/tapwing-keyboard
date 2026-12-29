// SPDX-License-Identifier: GPL-3.0-or-later

package com.tapwing.keyboard

import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.tapwing.keyboard.data.TapwingPrefs
import com.tapwing.keyboard.ui.keyboard.EmojiPanel
import com.tapwing.keyboard.ui.theme.TapwingTheme
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/**
 * Regression test for the EmojiPanel browse mode bug where a duplicate
 * `if (searchMode)` guard wrapped the entire non-search UI and collapsed
 * the IME window to the bottom nav bar.
 */
@RunWith(AndroidJUnit4::class)
class EmojiPanelInstrumentedTest {

    @get:Rule
    val composeRule = createComposeRule()

    @Test
    fun emojiPanelBrowseModeRendersAbcAndInsertsEmoji() {
        var backClicks = 0
        val inserted = mutableListOf<String>()

        composeRule.setContent {
            TapwingTheme {
                EmojiPanel(
                    prefs = TapwingPrefs(hapticFeedback = false),
                    recentEmojis = listOf("😀", "🎉"),
                    onBack = { backClicks++ },
                    onInsertEmoji = { inserted += it },
                    onBackspace = {}
                )
            }
        }

        composeRule.onNodeWithText("ABC").assertIsDisplayed()
        composeRule.onAllNodesWithText("😀")[0].assertIsDisplayed().performClick()
        assertEquals(listOf("😀"), inserted)

        composeRule.onNodeWithText("ABC").performClick()
        assertTrue("Expected ABC button to trigger onBack", backClicks == 1)
    }
}
