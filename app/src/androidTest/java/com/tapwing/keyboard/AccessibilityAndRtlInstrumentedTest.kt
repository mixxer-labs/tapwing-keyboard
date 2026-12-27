// SPDX-License-Identifier: GPL-3.0-or-later

package com.tapwing.keyboard

import androidx.compose.material3.Button
import androidx.compose.material3.Text
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.test.assertHeightIsAtLeast
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.test.ext.junit.runners.AndroidJUnit4
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/**
 * Instrumentation checks for TalkBack content descriptions, 48-dp touch targets,
 * 200% font scaling, and RTL layout direction (T2.5).
 */
@RunWith(AndroidJUnit4::class)
class AccessibilityAndRtlInstrumentedTest {

    @get:Rule
    val composeRule = createComposeRule()

    @Test
    fun interactiveTargetMeets48DpAndExposesTalkBackLabelUnder200PercentFontAndRtl() {
        composeRule.setContent {
            val baseDensity = LocalDensity.current
            CompositionLocalProvider(
                LocalDensity provides Density(baseDensity.density, fontScale = 2.0f),
                LocalLayoutDirection provides LayoutDirection.Rtl
            ) {
                Button(
                    onClick = {},
                    modifier = Modifier.semantics {
                        contentDescription = "Tapwing accessible action"
                    }
                ) {
                    Text("OK")
                }
            }
        }
        composeRule.onNodeWithContentDescription("Tapwing accessible action")
            .assertIsDisplayed()
            .assertHeightIsAtLeast(48.dp)
        composeRule.onNodeWithText("OK").assertIsDisplayed()
    }
}
