// SPDX-License-Identifier: MIT

package com.tapwing.keyboard.settings

import com.tapwing.keyboard.ai.CloudAiClient
import com.tapwing.keyboard.data.QuickBarAction
import com.tapwing.keyboard.ui.keyboard.ToolTileSpec
import com.tapwing.keyboard.ui.keyboard.compactVoiceBadgeLabel
import com.tapwing.keyboard.ui.keyboard.filterToolsNotInQuickBar
import com.tapwing.keyboard.ui.keyboard.partitionToolsIntoPages
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Settings
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

class Wave1ConsumerPolishTest {

    private fun repoFile(rel: String): File =
        listOf(File(rel), File("..", rel), File("../..", rel)).first { it.isFile }

    @Test
    fun dictationPrivacyFooterNeverClaimsLocalWhenCloudActive() {
        val cloud = resolveDictationPrivacyFooter(cloudActive = true, providerLabel = "Groq (LPU)")
        assertTrue(cloud.isCloud)
        assertEquals("Groq (LPU)", cloud.providerLabel)

        val local = resolveDictationPrivacyFooter(cloudActive = false, providerLabel = "Groq (LPU)")
        assertFalse(local.isCloud)
        assertEquals(null, local.providerLabel)
    }

    @Test
    fun compactVoiceBadgeShortensLongModelNamesForToolbar() {
        assertEquals(
            "Ultra",
            compactVoiceBadgeLabel("Parakeet TDT 0.6B Ultra", isCloud = false, activeCloudLabel = null, localFallback = "Lokal")
        )
        assertEquals(
            "Groq",
            compactVoiceBadgeLabel("Groq (LPU)", isCloud = true, activeCloudLabel = "Groq", localFallback = "Lokal")
        )
    }

    @Test
    fun toolsGridDeduplicatesPinnedActionsAndAvoidsOrphanPage() {
        val dummy = (1..10).map { i ->
            ToolTileSpec(
                label = "Tool $i",
                icon = Icons.Rounded.Settings,
                quickBarAction = when (i) {
                    1 -> QuickBarAction.SETTINGS
                    2 -> QuickBarAction.WRITING_TOOLS
                    3 -> QuickBarAction.TRANSLATE
                    4 -> QuickBarAction.CLIPBOARD
                    else -> null
                },
                onClick = {}
            )
        }
        val filtered = filterToolsNotInQuickBar(dummy, QuickBarAction.DEFAULT_ACTIONS)
        assertEquals(6, filtered.size)

        val pages = partitionToolsIntoPages((1..10).toList(), pageSize = 8)
        assertEquals(1, pages.size)
        assertEquals(10, pages[0].size)

        val balanced = partitionToolsIntoPages((1..12).toList(), pageSize = 8)
        assertEquals(2, balanced.size)
        assertEquals(8, balanced[0].size)
        assertEquals(4, balanced[1].size)
    }

    @Test
    fun localizedStringsRemoveJargonAndClippingAcrossAllLocales() {
        val locales = listOf("", "-de", "-es", "-fr", "-it", "-nl", "-pl", "-pt", "-tr")
        for (suffix in locales) {
            val xml = repoFile("app/src/main/res/values$suffix/strings.xml").readText(Charsets.UTF_8)
            assertTrue("Missing about_foss_mit in values$suffix", "name=\"about_foss_mit\"" in xml)
            assertTrue("Missing about_releases_changelog in values$suffix", "name=\"about_releases_changelog\"" in xml)
            assertTrue("Missing voice_stt_cloud_footer_fmt in values$suffix", "name=\"voice_stt_cloud_footer_fmt\"" in xml)
            assertTrue("Missing settings_more_details in values$suffix", "name=\"settings_more_details\"" in xml)
            assertTrue("Missing onboarding_voice_pack_multi_title in values$suffix", "name=\"onboarding_voice_pack_multi_title\"" in xml)
            val sysDark = Regex("""<string name="appearance_dark_system">([^<]*)</string>""").find(xml)?.groupValues?.get(1)
            assertTrue("appearance_dark_system too long in values$suffix: $sysDark", (sysDark?.length ?: 99) <= 10)
            val clipSummary = Regex("""<string name="summary_clipboard_on">([^<]*)</string>""").find(xml)?.groupValues?.get(1).orEmpty()
            assertFalse("summary_clipboard_on must not expose OCR in values$suffix", "OCR" in clipSummary)
        }
        assertEquals("openai/gpt-oss-120b", CloudAiClient.GROQ_FALLBACK_TEXT_MODEL)
    }

    @Test
    fun quickBarRouteBelongsOnceToSmartAiSection() {
        val matches = SettingsSection.entries.count { SettingsRoute.QUICK_BAR in it.routes }
        assertEquals(1, matches)
        assertTrue(SettingsRoute.QUICK_BAR in SettingsSection.SMART_AI.routes)
    }
}
