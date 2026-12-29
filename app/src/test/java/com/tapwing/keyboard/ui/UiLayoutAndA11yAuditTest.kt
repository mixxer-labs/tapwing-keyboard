// SPDX-License-Identifier: GPL-3.0-or-later

package com.tapwing.keyboard.ui

import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.compositeOver
import androidx.compose.ui.graphics.luminance
import com.tapwing.keyboard.data.SplitKeyboardMode
import com.tapwing.keyboard.data.ThemeMode
import com.tapwing.keyboard.settings.OnboardingLayoutPolicy
import com.tapwing.keyboard.settings.SettingsCatalog
import com.tapwing.keyboard.settings.SettingsRoute
import com.tapwing.keyboard.settings.SettingsSection
import com.tapwing.keyboard.ui.keyboard.FoldPosture
import com.tapwing.keyboard.ui.keyboard.computeClampedKeyFontSizeSp
import com.tapwing.keyboard.ui.keyboard.computeKeyboardFooterTotalHeightDp
import com.tapwing.keyboard.ui.keyboard.computeKeyboardGridMetrics
import com.tapwing.keyboard.ui.keyboard.shouldUseSplitKeyboard
import com.tapwing.keyboard.ui.theme.TapwingKeyboardColors
import com.tapwing.keyboard.ui.theme.applyHighContrast
import com.tapwing.keyboard.ui.theme.buildKeyboardColors
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.max
import kotlin.math.min

/**
 * Deterministic JVM layout, geometry, contrast, and accessibility audit suite
 * covering phone/landscape/foldable sizes, light/dark/high-contrast themes,
 * 1.0x–2.0x font scales, onboarding layout policy, and settings search.
 */
class UiLayoutAndA11yAuditTest {

    @Test
    fun onboardingLayoutPolicyStacksAndWrapsAt200PercentFontScaleAndNarrowWidths() {
        // Standard 1.0x on 360dp phone: side-by-side controls and 4 language pills fit.
        assertFalse(OnboardingLayoutPolicy.shouldStackOnboardingControls(fontScale = 1.0f, availableWidthDp = 360f))
        assertEquals(4, OnboardingLayoutPolicy.resolveLanguagePillColumns(fontScale = 1.0f, availableWidthDp = 360f))

        // 200% font scale on 360dp phone: stack controls & use 2x2 language grid to avoid truncation.
        assertTrue(OnboardingLayoutPolicy.shouldStackOnboardingControls(fontScale = 2.0f, availableWidthDp = 360f))
        assertEquals(2, OnboardingLayoutPolicy.resolveLanguagePillColumns(fontScale = 2.0f, availableWidthDp = 360f))

        // 150% font scale on phone also stacks cleanly.
        assertTrue(OnboardingLayoutPolicy.shouldStackOnboardingControls(fontScale = 1.5f, availableWidthDp = 360f))
        assertEquals(2, OnboardingLayoutPolicy.resolveLanguagePillColumns(fontScale = 1.5f, availableWidthDp = 360f))

        // Very narrow screen (< 340dp) stacks even at 1.0x.
        assertTrue(OnboardingLayoutPolicy.shouldStackOnboardingControls(fontScale = 1.0f, availableWidthDp = 320f))
        assertEquals(2, OnboardingLayoutPolicy.resolveLanguagePillColumns(fontScale = 1.0f, availableWidthDp = 320f))

        // Minimum touch target meets Android/WCAG 48dp floor.
        assertTrue(OnboardingLayoutPolicy.MIN_TOUCH_TARGET_DP >= 48f)
    }

    @Test
    fun keyCapClampedFontSizePreventsVerticalClippingAt200PercentFontScaleAcrossDeviceSizes() {
        val deviceMatrix = listOf(
            "phone_portrait" to (360 to 800),
            "phone_landscape" to (840 to 390),
            "foldable_unfolded" to (680 to 840),
            "tablet" to (900 to 1200)
        )
        val fontScales = listOf(1.0f, 1.3f, 1.5f, 2.0f)

        for ((label, dims) in deviceMatrix) {
            val (screenW, screenH) = dims
            val metrics = computeKeyboardGridMetrics(
                presetRowHeightDp = 48,
                scalePercent = 100,
                showNumberRow = true,
                roundedExpressiveKeys = true,
                activeRowCount = 5,
                screenWidthDp = screenW,
                screenHeightDp = screenH
            )
            for (fontScale in fontScales) {
                val baseSp = 22f
                val adjustedSp = computeClampedKeyFontSizeSp(baseSp = baseSp, systemFontScale = fontScale)
                val renderedGlyphDp = adjustedSp * fontScale

                // At 1.0x, font size is preserved exactly.
                if (fontScale == 1.0f) {
                    assertEquals(baseSp, adjustedSp, 0.01f)
                }
                // At 2.0x, glyph grows for readability (> 22dp) but NEVER exceeds key visual height.
                assertTrue(
                    "$label @ ${fontScale}x: rendered glyph ${renderedGlyphDp}dp must stay <= keyVisualHeight ${metrics.keyVisualHeightDp}dp",
                    renderedGlyphDp <= metrics.keyVisualHeightDp
                )
                assertTrue(
                    "$label @ ${fontScale}x: rendered glyph ${renderedGlyphDp}dp must be >= ${baseSp}dp",
                    renderedGlyphDp >= baseSp - 0.01f
                )
            }
        }
    }

    @Test
    fun settingsHierarchySplitsPrimaryAndAdvancedAndSearchFoldsUmlauts() {
        // Primary sections contain <= 10 everyday routes; advanced sections stay collapsed.
        val primaryCount = SettingsSection.primarySections.sumOf { it.routes.size }
        assertTrue("Expected <= 10 primary routes, got $primaryCount", primaryCount <= 10)
        assertTrue("Expected advanced sections to exist", SettingsSection.moreSections.isNotEmpty())

        // Umlaut-insensitive / diacritic-folded search works for German & English terms.
        assertTrue(SettingsRoute.PREFERENCES in SettingsCatalog.search("hohe") { it.name })
        assertTrue(SettingsRoute.PREFERENCES in SettingsCatalog.search("hoehe") { it.name })
        assertTrue(SettingsRoute.PREFERENCES in SettingsCatalog.search("floating") { it.name })
        assertTrue(SettingsRoute.PREFERENCES in SettingsCatalog.search("schwebend") { it.name })
        assertTrue(SettingsRoute.DICTIONARY in SettingsCatalog.search("worterbuch") { it.name })
        assertTrue(SettingsRoute.APPEARANCE in SettingsCatalog.search("grosse tasten") { it.name })
        assertTrue(SettingsRoute.APPEARANCE in SettingsCatalog.search("talkback") { it.name })
        assertTrue(SettingsRoute.QUICK_BAR in SettingsCatalog.search("ruhig") { it.name })
        assertTrue(SettingsRoute.ABOUT in SettingsCatalog.search("uber") { it.name })
    }

    @Test
    fun allKeyboardThemesMeetWcagContrastForKeysModifiersActionsAndHints() {
        val lightScheme = lightColorScheme()
        val darkScheme = darkColorScheme()

        data class ThemeCase(val name: String, val colors: TapwingKeyboardColors, val isHighContrast: Boolean = false)

        val cases = listOf(
            ThemeCase("Slate Light", buildKeyboardColors(ThemeMode.SLATE, useDark = false, appleModeEnabled = false, scheme = lightScheme)),
            ThemeCase("Slate Dark", buildKeyboardColors(ThemeMode.SLATE, useDark = true, appleModeEnabled = false, scheme = darkScheme)),
            ThemeCase("AMOLED Dark", buildKeyboardColors(ThemeMode.AMOLED_DARK, useDark = true, appleModeEnabled = false, scheme = darkScheme)),
            ThemeCase("Cobalt Light", buildKeyboardColors(ThemeMode.COBALT, useDark = false, appleModeEnabled = false, scheme = lightScheme)),
            ThemeCase("Cobalt Dark", buildKeyboardColors(ThemeMode.COBALT, useDark = true, appleModeEnabled = false, scheme = darkScheme)),
            ThemeCase("Lavender Light", buildKeyboardColors(ThemeMode.EXPRESSIVE_LAVENDER, useDark = false, appleModeEnabled = false, scheme = lightScheme)),
            ThemeCase("Lavender Dark", buildKeyboardColors(ThemeMode.EXPRESSIVE_LAVENDER, useDark = true, appleModeEnabled = false, scheme = darkScheme)),
            ThemeCase("Liquid Glass Light", buildKeyboardColors(ThemeMode.SLATE, useDark = false, appleModeEnabled = true, scheme = lightScheme)),
            ThemeCase("Liquid Glass Dark", buildKeyboardColors(ThemeMode.SLATE, useDark = true, appleModeEnabled = true, scheme = darkScheme)),
            ThemeCase(
                "High Contrast Light",
                applyHighContrast(buildKeyboardColors(ThemeMode.SLATE, useDark = false, appleModeEnabled = false, scheme = lightScheme)),
                isHighContrast = true
            ),
            ThemeCase(
                "High Contrast Dark",
                applyHighContrast(buildKeyboardColors(ThemeMode.SLATE, useDark = true, appleModeEnabled = false, scheme = darkScheme)),
                isHighContrast = true
            )
        )

        for (case in cases) {
            val c = case.colors
            val minPrimaryRatio = if (case.isHighContrast) 7.0 else 4.5
            val minHintRatio = if (case.isHighContrast) 7.0 else 4.5

            val keyBg = c.keySurface.compositeOver(c.boardBackground)
            val modBg = c.modifierSurface.compositeOver(c.boardBackground)
            val enterBg = c.enterKeySurface.compositeOver(c.boardBackground)
            val actionBg = c.actionSurface.compositeOver(c.boardBackground)
            val stripBg = c.stripChipSurface.compositeOver(c.boardBackground)

            assertContrastAtLeast("${case.name} keyText/keySurface", c.keyText, keyBg, minPrimaryRatio)
            assertContrastAtLeast("${case.name} keyHintText/keySurface", c.keyHintText, keyBg, minHintRatio)
            assertContrastAtLeast("${case.name} modifierText/modifierSurface", c.modifierText, modBg, minPrimaryRatio)
            assertContrastAtLeast("${case.name} enterKeyText/enterKeySurface", c.enterKeyText, enterBg, minPrimaryRatio)
            assertContrastAtLeast("${case.name} actionText/actionSurface", c.actionText, actionBg, minPrimaryRatio)
            assertContrastAtLeast("${case.name} stripChipText/stripChipSurface", c.stripChipText, stripBg, minPrimaryRatio)
        }
    }

    @Test
    fun keyboardGeometryMatrixCoversPhoneLandscapeFoldableAndNavInsetsWithoutOverlap() {
        // Gesture nav (24dp) vs 3-button nav (48dp) footer clearance
        assertEquals(68f, computeKeyboardFooterTotalHeightDp(navBarBottomDp = 24f), 0.01f)
        assertEquals(92f, computeKeyboardFooterTotalHeightDp(navBarBottomDp = 48f), 0.01f)
        assertEquals(48f, computeKeyboardFooterTotalHeightDp(navBarBottomDp = 48f, showBottomNavBar = false), 0.01f)

        // Foldable unfolded splits, phone portrait & landscape do not auto-split
        assertFalse(shouldUseSplitKeyboard(SplitKeyboardMode.AUTO, smallestScreenWidthDp = 360, isOneHanded = false, isNumpad = false, foldPosture = FoldPosture.NONE))
        assertFalse(shouldUseSplitKeyboard(SplitKeyboardMode.AUTO, smallestScreenWidthDp = 390, isOneHanded = false, isNumpad = false, foldPosture = FoldPosture.NONE))
        assertTrue(shouldUseSplitKeyboard(SplitKeyboardMode.AUTO, smallestScreenWidthDp = 680, isOneHanded = false, isNumpad = false, foldPosture = FoldPosture.UNFOLDED_VERTICAL))
        assertFalse(shouldUseSplitKeyboard(SplitKeyboardMode.AUTO, smallestScreenWidthDp = 680, isOneHanded = true, isNumpad = false, foldPosture = FoldPosture.UNFOLDED_VERTICAL))
    }

    private fun assertContrastAtLeast(label: String, fg: Color, bg: Color, minRatio: Double) {
        val ratio = wcagContrastRatio(fg.compositeOver(bg), bg)
        assertTrue(
            "$label contrast ratio ${"%.2f".format(ratio)}:1 is below WCAG minimum ${"%.1f".format(minRatio)}:1",
            ratio >= minRatio
        )
    }

    private fun wcagContrastRatio(fg: Color, bg: Color): Double {
        val l1 = fg.luminance().toDouble()
        val l2 = bg.luminance().toDouble()
        val lighter = max(l1, l2)
        val darker = min(l1, l2)
        return (lighter + 0.05) / (darker + 0.05)
    }
}
