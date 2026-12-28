// SPDX-License-Identifier: GPL-3.0-or-later

package com.tapwing.keyboard

import com.tapwing.keyboard.ui.keyboard.computeKeyboardGridMetrics
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

class TouchPathPerformanceAndA11yT25Test {

    private fun readSource(relativePath: String): String {
        val candidates = listOf(File(relativePath), File("app/$relativePath"))
        return candidates.firstOrNull(File::isFile)?.readText()
            ?: error("Missing source file: $relativePath from cwd=${File(".").absolutePath}")
    }

    @Test
    fun keyCapPointerInputRemainsKeyedOnlyOnKeyIdentityWithNoDictionaryLookups() {
        val keyCap = readSource("src/main/java/com/tapwing/keyboard/ui/keyboard/KeyCap.kt") +
            "\n" + readSource("src/main/java/com/tapwing/keyboard/ui/keyboard/KeyCapTouchModifiers.kt")
        val pointerCalls = Regex("""pointerInput\(([^)]+)\)""").findAll(keyCap).map { it.groupValues[1].trim() }.toList()
        assertTrue("Expected pointerInput calls in KeyCap.kt", pointerCalls.isNotEmpty())
        pointerCalls.forEach { arg ->
            assertTrue("pointerInput must be keyed strictly on keyIdentity (found: $arg)", arg == "keyIdentity")
        }
        assertFalse("KeyCap must not access dictionaryStore on main thread", keyCap.contains("dictionaryStore"))
        assertFalse("KeyCap must not call offlinePack on main thread", keyCap.contains("offlinePack"))
        assertFalse("KeyCap must not invoke SuggestionEngine on main thread", keyCap.contains("SuggestionEngine"))
        assertFalse("KeyCap must not invoke decodeSwipe on main thread", keyCap.contains("decodeSwipe"))
    }

    @Test
    fun touchCoordinatorHasNoDictionaryOrDecodeCalls() {
        val path = "src/main/java/com/tapwing/keyboard/ui/keyboard/BoardTouchCoordinator.kt"
        val src = readSource(path)
        assertFalse(src.contains("dictionaryStore"))
        assertFalse(src.contains("offlinePack"))
        assertFalse(src.contains("SuggestionEngine"))
        assertFalse(src.contains("decodeSwipe"))
    }

    @Test
    fun defaultKeySlotHeightMeets48DpAccessibilityTarget() {
        val metrics = computeKeyboardGridMetrics(
            presetRowHeightDp = 48,
            scalePercent = 100,
            showNumberRow = true,
            roundedExpressiveKeys = true,
            activeRowCount = 5
        )
        assertTrue(
            "Default row slot height must be >= 48 dp for touch accessibility (was ${metrics.rowSlotHeightDp})",
            metrics.rowSlotHeightDp >= 48f
        )
    }
}
