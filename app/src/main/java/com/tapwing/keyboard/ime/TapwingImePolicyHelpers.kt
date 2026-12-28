// SPDX-License-Identifier: GPL-3.0-or-later

package com.tapwing.keyboard.ime

import android.content.res.Configuration
import com.tapwing.keyboard.ai.IsolatedAiClient
import com.tapwing.keyboard.data.DarkModePreference
import com.tapwing.keyboard.data.HardwareKeyboardCompactState
import com.tapwing.keyboard.data.TapwingPrefs
import com.tapwing.keyboard.data.ThemeMode
import com.tapwing.keyboard.ui.keyboard.KeyboardPanelMode
import com.tapwing.keyboard.ui.theme.resolveLiquidGlassBlurState
import kotlin.math.roundToInt

internal fun isHardwareKeyboardActive(config: Configuration?): Boolean {
    if (config == null) return false
    return HardwareKeyboardCompactState.isHardwareKeyboardActive(
        hardKeyboardHidden = config.hardKeyboardHidden,
        keyboardType = config.keyboard
    )
}

internal fun shouldShowInputViewForHardwareKeyboard(
    systemWantsInputView: Boolean,
    hardwareKeyboardActive: Boolean
): Boolean = HardwareKeyboardCompactState.shouldEvaluateInputViewShown(
    systemWantsInputView = systemWantsInputView,
    hardwareKeyboardActive = hardwareKeyboardActive
)

internal fun resolveHardwareKeyboardCompactState(
    config: Configuration?,
    panelMode: KeyboardPanelMode,
    softKeysExpanded: Boolean = false,
    showImeWithHardKeyboard: Boolean = false
): HardwareKeyboardCompactState = HardwareKeyboardCompactState(
    hardwareKeyboardActive = isHardwareKeyboardActive(config),
    softKeysExpanded = softKeysExpanded || panelMode != KeyboardPanelMode.KEYS,
    showImeWithHardKeyboard = showImeWithHardKeyboard
)

internal fun shouldInterceptBackForPanel(panelMode: KeyboardPanelMode): Boolean =
    panelMode != KeyboardPanelMode.KEYS

internal fun isDarkThemeForNavBar(prefs: TapwingPrefs, systemNightMode: Boolean): Boolean =
    when (prefs.darkMode) {
        DarkModePreference.SYSTEM -> systemNightMode || prefs.themeMode == ThemeMode.AMOLED_DARK
        DarkModePreference.LIGHT -> false
        DarkModePreference.DARK -> true
    }

internal fun resolveWindowBackgroundBlurRadiusPx(
    prefs: TapwingPrefs,
    apiLevel: Int,
    powerSaveMode: Boolean,
    crossWindowBlurEnabled: Boolean,
    density: Float
): Int {
    val blurState = resolveLiquidGlassBlurState(
        appleLiquidGlass = prefs.appleModeEnabled,
        apiLevel = apiLevel,
        powerSaveMode = powerSaveMode,
        highContrast = prefs.highContrastKeys,
        crossWindowBlurEnabled = crossWindowBlurEnabled
    )
    return if (blurState.hardwareBlurEnabled && blurState.windowBlurRadiusDp > 0f && density > 0f) {
        (blurState.windowBlurRadiusDp * density).roundToInt()
    } else {
        0
    }
}

internal fun teardownEnginesForScreenOff(
    isolatedAiClient: IsolatedAiClient?,
    cancelVoice: () -> Unit = {},
    clearSensitiveClipboard: () -> Unit = {},
    clearKeyCache: () -> Unit = {},
    unloadLocalEngines: () -> Unit
) {
    cancelVoice()
    clearSensitiveClipboard()
    clearKeyCache()
    isolatedAiClient?.disconnect()
    unloadLocalEngines()
}
