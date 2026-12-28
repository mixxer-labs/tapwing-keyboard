// SPDX-License-Identifier: GPL-3.0-or-later

package com.tapwing.keyboard

import com.tapwing.keyboard.clipboard.ClipboardClassifier
import com.tapwing.keyboard.clipboard.ClipboardClip
import com.tapwing.keyboard.clipboard.ClipboardStore
import com.tapwing.keyboard.data.ClipboardRetention
import com.tapwing.keyboard.data.KeyboardHeightMode
import com.tapwing.keyboard.data.OneHandedMode
import com.tapwing.keyboard.data.QuickBarAction
import com.tapwing.keyboard.data.SettingsBackupCodec
import com.tapwing.keyboard.data.SplitKeyboardMode
import com.tapwing.keyboard.data.TapwingPrefs
import com.tapwing.keyboard.dictionary.AdaptiveDictionaryStore
import com.tapwing.keyboard.dictionary.SuggestionChip
import com.tapwing.keyboard.dictionary.explainSuggestionPlainText
import com.tapwing.keyboard.ui.keyboard.computeKeyCornerRadiusDp
import com.tapwing.keyboard.ui.keyboard.computeKeyboardGridMetrics
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

class EverydayStabilityT22Test {

    @Test
    fun pinnedClipsNeverExpireWhileUnpinnedExpireAndOtpStaysBlocked() {
        var nowMs = 1_000_000L
        val tempFile = File.createTempFile("tapwing_clip_t22_", ".json")
        tempFile.delete()
        try {
            val store = ClipboardStore(storageFile = tempFile, synchronousPersistence = true, clockMs = { nowMs })
            store.addClip("Keep me pinned", ClipboardRetention.HOUR_1)
            val pinnedId = store.items.value.first().id
            store.togglePin(pinnedId, ClipboardRetention.HOUR_1, 50)
            store.addClip("Temporary note", ClipboardRetention.HOUR_1)
            // OTP clip must remain blocked
            store.addClip("Your verification code is 482913", ClipboardRetention.HOUR_1)
            assertEquals(2, store.items.value.size)

            // Advance 365 days
            nowMs += 365L * 24L * 60L * 60L * 1000L
            store.prune(ClipboardRetention.HOUR_1, 50)
            val remaining = store.items.value
            assertEquals(1, remaining.size)
            assertEquals("Keep me pinned", remaining.first().text)
            assertTrue(remaining.first().pinned)
        } finally {
            tempFile.delete()
        }
    }

    @Test
    fun expiryLabelFormatsPinnedDaysHoursMinutesAndNever() {
        val now = 10_000_000L
        val pinned = ClipboardClip(id = "1", text = "a", timestampMs = now, pinned = true)
        assertEquals("Angepinnt · läuft nie ab", ClipboardClassifier.formatExpiryLabel(pinned, ClipboardRetention.HOUR_1, now, de = true))
        assertEquals("Pinned · never expires", ClipboardClassifier.formatExpiryLabel(pinned, ClipboardRetention.HOUR_1, now, de = false))

        val unpinned = ClipboardClip(id = "2", text = "b", timestampMs = now, pinned = false)
        assertNull(ClipboardClassifier.formatExpiryLabel(unpinned, ClipboardRetention.NEVER, now, de = true))
        assertEquals("Expires in 7d", ClipboardClassifier.formatExpiryLabel(unpinned, ClipboardRetention.DAYS_7, now, de = false))
        assertEquals("Läuft in 1 Std. ab", ClipboardClassifier.formatExpiryLabel(unpinned, ClipboardRetention.HOUR_1, now, de = true))
        assertEquals("Expires in 30m", ClipboardClassifier.formatExpiryLabel(unpinned, ClipboardRetention.HOUR_1, now + 30L * 60_000L, de = false))
    }

    @Test
    fun layoutPreferencesSurviveRoundTripAndLegacyMigrationWithoutChangingDefaults() {
        val custom = TapwingPrefs(
            keyboardHeight = KeyboardHeightMode.TALL,
            keyboardScalePercent = 115,
            keyboardBottomLiftDp = 12,
            showNumberRow = false,
            roundedExpressiveKeys = false,
            classicRectKeys = true,
            showKeyBorders = true,
            quickBarActions = listOf(QuickBarAction.CLIPBOARD, QuickBarAction.EMOJI),
            oneHandedMode = OneHandedMode.LEFT,
            splitKeyboardMode = SplitKeyboardMode.ALWAYS,
            largeKeyLabels = true,
            showBottomNavBar = false,
            clipboardRetention = ClipboardRetention.DAYS_30
        )
        val json = SettingsBackupCodec.exportToJson(custom)
        val restored = SettingsBackupCodec.importFromJson(json, TapwingPrefs())

        assertEquals(KeyboardHeightMode.TALL, restored.keyboardHeight)
        assertEquals(115, restored.keyboardScalePercent)
        assertEquals(12, restored.keyboardBottomLiftDp)
        assertFalse(restored.showNumberRow)
        assertFalse(restored.roundedExpressiveKeys)
        assertTrue(restored.classicRectKeys)
        assertTrue(restored.showKeyBorders)
        assertEquals(listOf(QuickBarAction.CLIPBOARD, QuickBarAction.EMOJI), restored.quickBarActions)
        assertEquals(OneHandedMode.LEFT, restored.oneHandedMode)
        assertEquals(SplitKeyboardMode.ALWAYS, restored.splitKeyboardMode)
        assertTrue(restored.largeKeyLabels)
        assertFalse(restored.showBottomNavBar)
        assertEquals(ClipboardRetention.DAYS_30, restored.clipboardRetention)

        // Legacy backup without `classicRectKeys` keeps default false (no layout surprise on update)
        val legacyObj = org.json.JSONObject(json)
        legacyObj.remove("classicRectKeys")
        legacyObj.optJSONObject("settings")?.remove("classicRectKeys")
        val migrated = SettingsBackupCodec.importFromJson(legacyObj.toString(), TapwingPrefs())
        assertFalse("Existing users must not silently flip to classicRectKeys", migrated.classicRectKeys)
        assertEquals(KeyboardHeightMode.TALL, migrated.keyboardHeight)
        assertEquals(115, migrated.keyboardScalePercent)
    }

    @Test
    fun keyboardBottomLiftDpSupportsUpTo120AndClampsHigherValues() {
        val maxPrefs = TapwingPrefs(keyboardBottomLiftDp = 120)
        val maxJson = SettingsBackupCodec.exportToJson(maxPrefs)
        assertEquals(120, SettingsBackupCodec.importFromJson(maxJson, TapwingPrefs()).keyboardBottomLiftDp)

        val overMaxPrefs = TapwingPrefs(keyboardBottomLiftDp = 150)
        val overMaxJson = SettingsBackupCodec.exportToJson(overMaxPrefs)
        assertEquals(120, SettingsBackupCodec.importFromJson(overMaxJson, TapwingPrefs()).keyboardBottomLiftDp)
    }

    @Test
    fun classicRectKeysGivesZeroRadiusAndLargerHitArea() {
        assertEquals(
            0f,
            computeKeyCornerRadiusDp(
                pressed = false,
                isNumpadKey = false,
                roundedExpressiveKeys = true,
                appleLiquidGlass = true,
                classicRectKeys = true
            ),
            0.001f
        )
        val rounded = computeKeyboardGridMetrics(
            presetRowHeightDp = 48,
            scalePercent = 100,
            showNumberRow = true,
            roundedExpressiveKeys = true,
            activeRowCount = 5,
            classicRectKeys = false
        )
        val rect = computeKeyboardGridMetrics(
            presetRowHeightDp = 48,
            scalePercent = 100,
            showNumberRow = true,
            roundedExpressiveKeys = false,
            activeRowCount = 5,
            classicRectKeys = true
        )
        assertTrue(
            "Classic rectangular keys must expose a larger visual height / hit area",
            rect.keyVisualHeightDp > rounded.keyVisualHeightDp
        )
    }

    @Test
    fun forgetLearnedWordOnlyDiffersFromNeverSuggestAndExplainerShowsSourceAndScore() {
        val tempFile = File.createTempFile("tapwing_dict_t22_", ".json")
        tempFile.delete()
        try {
            val store = AdaptiveDictionaryStore(tempFile)
            store.recordTypedWord("Testwort", previousWord = null, learningEnabled = true, incognito = false)
            store.recordTypedWord("Testwort", previousWord = null, learningEnabled = true, incognito = false)
            assertTrue(store.isKnownWord("Testwort"))

            // "Vergessen": clears learned entry without blocking forever
            store.forgetLearnedWordOnly("Testwort")
            assertFalse(store.isKnownWord("Testwort"))
            assertFalse(store.isBlockedWord("Testwort"))

            // "Nie vorschlagen": permanently blocks word
            store.removeLearnedWord("Sperrwort")
            assertTrue(store.isBlockedWord("Sperrwort"))
        } finally {
            tempFile.delete()
        }

        val chip = SuggestionChip(
            text = "Hallo",
            isNextWord = true,
            source = "Trigramm",
            score = 12.345
        )
        val explainedDe = explainSuggestionPlainText(chip, de = true)
        assertTrue(explainedDe.contains("Trigramm"))
        assertTrue(explainedDe.contains("12.35"))
        val explainedEn = explainSuggestionPlainText(chip.copy(source = "", score = 0.0), de = false)
        assertTrue(explainedEn.contains("Source:"))
    }
}
