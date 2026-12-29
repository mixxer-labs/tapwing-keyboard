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

internal fun runNativeUnloadSafely(label: String, block: () -> Unit): Boolean =
    try {
        block()
        true
    } catch (e: Exception) {
        android.util.Log.w("TapwingIME", "Native teardown failed ($label): ${e.javaClass.simpleName}")
        false
    } catch (e: LinkageError) {
        android.util.Log.w("TapwingIME", "Native linkage error during teardown ($label): ${e.javaClass.simpleName}")
        false
    }

internal fun unloadAllNativeEnginesSafely(
    whisperOnly: Boolean = false,
    unloadWhisper: () -> Unit,
    unloadInferenceAll: () -> Unit,
    unloadLlm: () -> Unit,
    unloadAudioLlm: () -> Unit,
    unloadSherpa: () -> Unit,
    unloadNeuralSwipe: (() -> Unit)? = null
) {
    if (whisperOnly) {
        runNativeUnloadSafely("whisper", unloadWhisper)
    } else {
        runNativeUnloadSafely("inference", unloadInferenceAll)
    }
    runNativeUnloadSafely("llm", unloadLlm)
    runNativeUnloadSafely("audio-llm", unloadAudioLlm)
    runNativeUnloadSafely("sherpa", unloadSherpa)
    if (unloadNeuralSwipe != null) {
        runNativeUnloadSafely("neural-swipe", unloadNeuralSwipe)
    }
}

internal fun TapwingInputMethodService.unloadNativeEngines(
    whisperOnly: Boolean = false,
    includeNeuralSwipe: Boolean = false
) = unloadAllNativeEnginesSafely(
    whisperOnly = whisperOnly,
    unloadWhisper = { com.tapwing.keyboard.ai.LocalInferenceEngine.unloadWhisper() },
    unloadInferenceAll = { com.tapwing.keyboard.ai.LocalInferenceEngine.unloadAll() },
    unloadLlm = { com.tapwing.keyboard.ai.LocalLlmEngine.unloadAll() },
    unloadAudioLlm = { com.tapwing.keyboard.ai.LocalAudioLlmEngine.unloadAll() },
    unloadSherpa = { com.tapwing.keyboard.ai.SherpaOnnxEngine.unloadAll() },
    unloadNeuralSwipe = if (includeNeuralSwipe) ({ neuralSwipeManager?.unload() }) else null
)

internal fun teardownEnginesForScreenOff(
    isolatedAiClient: IsolatedAiClient?,
    cancelVoice: () -> Unit = {},
    clearSensitiveClipboard: () -> Unit = {},
    clearKeyCache: () -> Unit = {},
    unloadLocalEngines: () -> Unit
) {
    runNativeUnloadSafely("cancel-voice", cancelVoice)
    runNativeUnloadSafely("clear-clipboard", clearSensitiveClipboard)
    runNativeUnloadSafely("clear-key-cache", clearKeyCache)
    runNativeUnloadSafely("isolated-ai-disconnect") { isolatedAiClient?.disconnect() }
    runNativeUnloadSafely("unload-local-engines", unloadLocalEngines)
}
