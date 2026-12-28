// SPDX-License-Identifier: GPL-3.0-or-later

package com.tapwing.keyboard.ime

import android.content.res.Configuration
import android.os.Build
import android.os.Bundle
import android.view.MotionEvent
import android.view.inputmethod.InlineSuggestionsRequest
import android.view.inputmethod.InlineSuggestionsResponse
import android.view.inputmethod.InputMethodSubtype
import androidx.annotation.RequiresApi
import com.tapwing.keyboard.R
import com.tapwing.keyboard.data.KeyboardLocales
import com.tapwing.keyboard.data.ThemeMode

internal fun TapwingInputMethodService.syncClipboardImpl(updateStrip: Boolean) {
    clipboardController.syncSystemClipboard(
        context = this,
        scope = serviceScope,
        inputViewActive = inputViewActive,
        prefsLoaded = prefsLoaded,
        prefs = prefs,
        privateEditor = editorController.snapshot.privateEditor,
        editorGeneration = editorController.snapshot.generation,
        isCurrentEditor = ::isCurrentEditor,
        updateStrip = updateStrip
    )
}

internal fun TapwingInputMethodService.syncEditorUiStateImpl() {
    val snap = editorController.snapshot
    uiState = uiState.copy(
        privateEditor = snap.privateEditor,
        smartFieldType = snap.smartFieldType,
        isPasswordField = snap.isPasswordField,
        fieldContext = snap.fieldContext,
        imeActionLabel = snap.imeActionLabel,
        editorGeneration = snap.generation
    )
}

internal fun TapwingInputMethodService.syncWritingUiStateImpl() {
    val ws = writingCoordinator.state
    uiState = uiState.copy(
        writingSourceText = ws.sourceText,
        writingOutput = ws.output,
        writingLoading = ws.isLoading,
        writingAction = ws.activeAction,
        activeCloudLabel = ws.activeCloudLabel
    )
}

internal fun TapwingInputMethodService.resetWritingRequestImpl() {
    writingCoordinator.reset()
    syncWritingUiState()
}

@RequiresApi(Build.VERSION_CODES.R)
internal fun TapwingInputMethodService.onCreateInlineSuggestionsRequestImpl(uiExtras: Bundle) : InlineSuggestionsRequest? =
    autofillCoordinator.createRequest(
        context = this,
        enabled = prefs.inlineAutofillEnabled,
        isDark = isKeyboardDark(),
        uiExtras = uiExtras,
        isAmoled = prefs.themeMode == ThemeMode.AMOLED_DARK,
        isHighContrast = prefs.highContrastKeys,
        activeLocale = prefs.activeLocale,
        editorKey = currentEditorKey(currentInputEditorInfo)
    )

@RequiresApi(Build.VERSION_CODES.R)
internal fun TapwingInputMethodService.onInlineSuggestionsResponseImpl(response: InlineSuggestionsResponse) : Boolean =
    autofillCoordinator.handleResponse(
        context = this,
        response = response,
        isEnabled = { prefs.inlineAutofillEnabled },
        editorKey = currentEditorKey(currentInputEditorInfo),
        isEditorActive = currentInputEditorInfo != null
    )

@RequiresApi(Build.VERSION_CODES.TIRAMISU)
internal fun TapwingInputMethodService.onStartStylusHandwritingImpl() : Boolean {
    if (currentInputConnection == null || editorController.snapshot.isPasswordField) return false
    if (!isStylusControllerReady()) return false
    stylusController.startSession()
    stylusController.attachOverlay(this, stylusHandwritingWindow)
    return true
}

@RequiresApi(Build.VERSION_CODES.TIRAMISU)
internal fun TapwingInputMethodService.onStylusHandwritingMotionEventImpl(motionEvent: MotionEvent) {
    if (!isStylusControllerReady()) return
    val strokeFinished = stylusController.onMotionEvent(motionEvent, currentInputConnection)
    if (strokeFinished) {
        finishStylusHandwriting()
    }
}

@RequiresApi(Build.VERSION_CODES.TIRAMISU)
internal fun TapwingInputMethodService.onFinishStylusHandwritingImpl() {
    if (isStylusControllerReady()) stylusController.finishSession()
}

internal fun TapwingInputMethodService.onConfigurationChangedImpl(newConfig: Configuration) {
    voiceCoordinator.voiceController.markConfigurationPause()
    val hwActive = isHardwareKeyboardActive(newConfig)
    if (hardwareKeyboardActive != hwActive) {
        hardwareKeyboardActive = hwActive
        if (!hwActive) hardwareSoftKeysExpanded = false
        syncInputRootView()
        runCatching { updateInputViewShown() }
    }
}

internal fun TapwingInputMethodService.onCurrentInputMethodSubtypeChangedImpl(newSubtype: InputMethodSubtype?) {
    @Suppress("DEPRECATION")
    val rawTag = newSubtype?.languageTag?.takeIf { it.isNotBlank() }
        ?: newSubtype?.locale?.takeIf { it.isNotBlank() }
        ?: return
    val mapped = KeyboardLocales.normalizeLocaleCode(rawTag)
    if (mapped != prefs.activeLocale) {
        updatePref { current ->
            val nextEnabled = if (mapped in current.enabledLocales) current.enabledLocales else current.enabledLocales + mapped
            current.copy(activeLocale = mapped, enabledLocales = nextEnabled)
        }
    }
}

internal fun TapwingInputMethodService.onUpdateSelectionImpl(
    oldSelStart: Int,
    oldSelEnd: Int,
    newSelStart: Int,
    newSelEnd: Int,
    candidatesStart: Int,
    candidatesEnd: Int) {
    textCoordinator.onSelectionChanged(
        host = textInputHost,
        target = currentTarget(),
        oldSelStart = oldSelStart,
        oldSelEnd = oldSelEnd,
        newSelStart = newSelStart,
        newSelEnd = newSelEnd,
        candidatesStart = candidatesStart,
        candidatesEnd = candidatesEnd
    )
}
