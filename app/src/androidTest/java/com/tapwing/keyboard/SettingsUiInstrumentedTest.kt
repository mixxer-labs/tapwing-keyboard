// SPDX-License-Identifier: GPL-3.0-or-later

package com.tapwing.keyboard

import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasScrollAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollToNode
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.tapwing.keyboard.settings.SettingsActivity
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class SettingsUiInstrumentedTest {

    @get:Rule
    val composeRule = createAndroidComposeRule<SettingsActivity>()

    @Test
    fun privacyAndLicensesScreensAreReachableFromSettingsHome() {
        val context = composeRule.activity
        val skipLabel = context.getString(R.string.onboarding_skip_all)
        val moreLabel = context.getString(R.string.settings_more_title)
        val privacyLabel = context.getString(R.string.nav_privacy)
        val licensesLabel = context.getString(R.string.nav_licenses)
        composeRule.waitForIdle()
        if (composeRule.onAllNodesWithText(skipLabel).fetchSemanticsNodes().isNotEmpty()) {
            composeRule.onNodeWithText(skipLabel).performClick()
            composeRule.waitForIdle()
        }
        ensureAndScrollTo(moreLabel, privacyLabel)
        composeRule.onNodeWithText(privacyLabel).assertIsDisplayed().performClick()
        composeRule.waitForIdle()
        composeRule.onAllNodesWithText(privacyLabel).onFirst().assertIsDisplayed()

        composeRule.activityRule.scenario.onActivity { it.onBackPressedDispatcher.onBackPressed() }
        composeRule.waitForIdle()
        ensureAndScrollTo(moreLabel, licensesLabel)
        composeRule.onNodeWithText(licensesLabel).assertIsDisplayed().performClick()
        composeRule.waitForIdle()
        composeRule.onAllNodesWithText(licensesLabel).onFirst().assertIsDisplayed()
    }

    private fun ensureAndScrollTo(moreLabel: String, targetLabel: String) {
        val canScrollDirectly = runCatching {
            composeRule.onNode(hasScrollAction()).performScrollToNode(hasText(targetLabel))
        }.isSuccess
        if (!canScrollDirectly) {
            composeRule.onNode(hasScrollAction()).performScrollToNode(hasText(moreLabel))
            composeRule.onNodeWithText(moreLabel).performClick()
            composeRule.waitForIdle()
            composeRule.onNode(hasScrollAction()).performScrollToNode(hasText(targetLabel))
        }
    }
}
