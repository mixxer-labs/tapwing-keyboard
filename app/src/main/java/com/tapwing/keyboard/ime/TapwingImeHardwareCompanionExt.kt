// SPDX-License-Identifier: GPL-3.0-or-later

package com.tapwing.keyboard.ime

import android.view.ViewGroup
import android.view.inputmethod.InputMethodManager
import android.widget.FrameLayout
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.ComposeView
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.ViewCompositionStrategy
import androidx.compose.ui.unit.dp
import com.tapwing.keyboard.data.AppLocaleMemory
import com.tapwing.keyboard.data.HardwareKeyboardCompactState
import com.tapwing.keyboard.data.KeyboardLocales
import com.tapwing.keyboard.data.OneHandedMode
import com.tapwing.keyboard.ui.keyboard.HardwareKeyboardCompanionBar
import com.tapwing.keyboard.ui.keyboard.KeyboardPanelMode
import com.tapwing.keyboard.ui.theme.LocalTapwingKeyboardColors
import com.tapwing.keyboard.ui.theme.TapwingTheme
import kotlinx.coroutines.cancel

internal fun TapwingInputMethodService.syncInputRootViewImpl(force: Boolean) {
    val container = inputRootContainer ?: return
    val compactState = HardwareKeyboardCompactState(
        hardwareKeyboardActive = hardwareKeyboardActive,
        softKeysExpanded = hardwareSoftKeysExpanded || uiState.panelMode != KeyboardPanelMode.KEYS,
        showImeWithHardKeyboard = showImeWithHardKeyboard
    )
    val showCompanion = compactState.showCompanionBar
    if (!force && showingCompanionBar == showCompanion && container.childCount > 0) return
    showingCompanionBar = showCompanion
    val nextView = if (showCompanion) {
        // Dispose the full keyboard view only if we were previously showing it so
        // InlineAutofillStripHost never keeps two live remote-surface owners mounted.
        fullKeyboardView?.disposeComposition()
        fullKeyboardView = null
        companionBarView ?: createHardwareCompanionComposeView().also { companionBarView = it }
    } else {
        companionBarView?.disposeComposition()
        companionBarView = null
        fullKeyboardView ?: createKeyboardComposeView(viewBridge, this, this, this).also { fullKeyboardView = it }
    }
    if (container.childCount == 1 && container.getChildAt(0) === nextView) return
    container.removeAllViews()
    (nextView.parent as? ViewGroup)?.removeView(nextView)
    container.addView(
        nextView,
        FrameLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT,
            ViewGroup.LayoutParams.WRAP_CONTENT
        )
    )
    container.requestLayout()
    syncBackCallback(uiState.panelMode)
}

internal fun TapwingInputMethodService.createHardwareCompanionComposeViewImpl() : ComposeView = ComposeView(this).apply {
    setViewCompositionStrategy(ViewCompositionStrategy.DisposeOnViewTreeLifecycleDestroyed)
    attachViewTreeOwners(this, this@createHardwareCompanionComposeViewImpl, this@createHardwareCompanionComposeViewImpl, this@createHardwareCompanionComposeViewImpl)
    setContent {
        val currentPrefs = prefs
        val currentUi = uiState
        val baseCtx = LocalContext.current
        val localizedCtx = remember(baseCtx, currentPrefs.appUiLocale) {
            KeyboardLocales.localizedContext(baseCtx, currentPrefs.appUiLocale)
        }
        val pasteChip = clipboardController.pasteSuggestion
        val isPrivate = editorController.snapshot.privateEditor || currentPrefs.incognitoMode

        CompositionLocalProvider(LocalContext provides localizedCtx) {
            TapwingTheme(
                themeMode = currentPrefs.themeMode,
                darkModePreference = currentPrefs.darkMode,
                appleModeEnabled = currentPrefs.appleModeEnabled,
                highContrast = currentPrefs.highContrastKeys
            ) {
                val kbColors = LocalTapwingKeyboardColors.current
                val navBarBottom = WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding()
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .background(kbColors.boardBackground)
                        .padding(bottom = navBarBottom + 20.dp)
                ) {
                    HardwareKeyboardCompanionBar(
                        prefs = currentPrefs,
                        suggestions = currentUi.suggestions,
                        clipboardPreview = clipboardController.previewText(),
                        clipboardTimestamp = pasteChip?.timestampMs,
                        clipboardVerificationCode = pasteChip?.isVerificationCode == true,
                        clipboardSensitive = pasteChip?.isSensitive == true,
                        showClipboardAction = !isPrivate,
                        inlineAutofillState = autofillCoordinator.stripState,
                        voiceStateFlow = voiceCoordinator.voiceController.state,
                        onSelectSuggestion = { chip ->
                            currentTarget()?.let {
                                textCoordinator.applySuggestionChip(textInputHost, it, chip)
                            }
                        },
                        onPasteClipboard = { ts ->
                            clipboardController.pasteFromSuggestion(
                                timestamp = ts,
                                context = this@createHardwareCompanionComposeViewImpl,
                                scope = serviceScope,
                                inputViewActive = inputViewActive,
                                historyAllowed = clipboardAllowed(),
                                sensitiveChipAllowed = clipboardController.isSensitiveChipAllowed(prefsLoaded, prefs),
                                autoClearSystemOnSensitive = prefs.clipboardAutoClearSystemSensitive,
                                commitText = { text ->
                                    val isProtected = uiState.clipboardVerificationCode ||
                                        clipboardController.pasteSuggestion?.isProtected == true
                                    textCoordinator.commitTextWithUndo(
                                        textInputHost,
                                        currentTarget(),
                                        text,
                                        addSpace = false,
                                        recordUndo = !isProtected,
                                        suppressLearning = true
                                    )
                                }
                            )
                        },
                        onDismissClipboard = clipboardController::dismiss,
                        onOpenClipboard = {
                            val privateNow = editorController.snapshot.privateEditor || prefs.incognitoMode
                            if (!privateNow) {
                                if (clipboardAllowed()) {
                                    syncClipboard(updateStrip = false)
                                }
                                updateUiStateAndSync { it.copy(panelMode = KeyboardPanelMode.CLIPBOARD) }
                            }
                        },
                        onOpenEmoji = {
                            updateUiStateAndSync { it.copy(panelMode = KeyboardPanelMode.EMOJI) }
                        },
                        onExpandSoftKeys = {
                            hardwareSoftKeysExpanded = true
                            syncInputRootView()
                        },
                        onStartVoice = voiceCoordinator::handleMicClicked,
                        onHoldStartVoice = voiceCoordinator::handleMicHoldStart,
                        onHoldReleaseVoice = voiceCoordinator::handleMicHoldRelease,
                        onFinishVoice = { voiceCoordinator.voiceController.finishAndCommit() },
                        onCancelVoice = { voiceCoordinator.cancel() }
                    )
                }
            }
        }
    }
}

internal fun TapwingInputMethodService.toggleLocaleImpl() {
    val pool = prefs.enabledLocales.ifEmpty { listOf(prefs.activeLocale) }.distinct()
    if (pool.size <= 1) {
        val shouldOffer = runCatching { shouldOfferSwitchingToNextInputMethod() }.getOrDefault(false)
        val switched = if (shouldOffer) runCatching { switchToNextInputMethod(false) }.getOrDefault(false) else false
        if (!switched) {
            runCatching { (getSystemService(android.content.Context.INPUT_METHOD_SERVICE) as? InputMethodManager)?.showInputMethodPicker() }
        }
        return
    }
    val next = KeyboardLocales.nextEnabledLocale(prefs.activeLocale, pool)
    val snapshot = editorController.snapshot
    updatePref {
        it.copy(
            activeLocale = next,
            perAppLocaleMap = AppLocaleMemory.recordLocaleForApp(
                existing = it.perAppLocaleMap,
                packageName = snapshot.packageName,
                locale = next,
                enabled = it.perAppLanguageMemoryEnabled,
                incognitoMode = it.incognitoMode,
                privateEditor = snapshot.privateEditor
            )
        )
    }
}

internal fun TapwingInputMethodService.cycleOneHandedImpl() {
    val next = when (prefs.oneHandedMode) {
        OneHandedMode.OFF -> OneHandedMode.RIGHT
        OneHandedMode.RIGHT -> OneHandedMode.LEFT
        OneHandedMode.LEFT -> OneHandedMode.OFF
    }
    updatePref { it.copy(oneHandedMode = next) }
    updateUiStateAndSync { it.copy(panelMode = KeyboardPanelMode.KEYS) }
}

internal fun TapwingInputMethodService.swapOneHandedSideImpl() {
    val next = if (prefs.oneHandedMode == OneHandedMode.RIGHT) OneHandedMode.LEFT else OneHandedMode.RIGHT
    updatePref { it.copy(oneHandedMode = next) }
}

internal fun TapwingInputMethodService.hideKeyboardImpl() {
    textCoordinator.clearUndoHistory()
    updateUiStateAndSync { it.copy(panelMode = KeyboardPanelMode.KEYS, textEditSelectionActive = false, proactiveUndo = null) }
    voiceCoordinator.cancel()
    requestHideSelf(0)
}
