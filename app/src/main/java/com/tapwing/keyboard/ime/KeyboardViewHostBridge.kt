// SPDX-License-Identifier: GPL-3.0-or-later

package com.tapwing.keyboard.ime

import android.content.Context
import android.os.Build
import android.view.View
import android.view.Window
import android.view.inputmethod.EditorInfo
import android.view.inputmethod.InputConnection
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsControllerCompat
import androidx.lifecycle.LifecycleOwner
import androidx.lifecycle.ViewModelStoreOwner
import androidx.lifecycle.setViewTreeLifecycleOwner
import androidx.lifecycle.setViewTreeViewModelStoreOwner
import androidx.savedstate.SavedStateRegistryOwner
import androidx.savedstate.setViewTreeSavedStateRegistryOwner
import com.tapwing.keyboard.ai.LocalModelManager
import com.tapwing.keyboard.ai.WritingToolsEngine
import com.tapwing.keyboard.data.TapwingPrefs
import com.tapwing.keyboard.data.TypingStatsStore
import com.tapwing.keyboard.dictionary.AdaptiveDictionaryStore
import com.tapwing.keyboard.ui.keyboard.KeyboardPanelMode
import kotlinx.coroutines.CoroutineScope

internal interface KeyboardServiceBridge {
    val context: Context
    val scope: CoroutineScope
    val prefs: TapwingPrefs
    val prefsLoaded: Boolean
    val uiState: ImeUiState
    val inputViewActive: Boolean
    val editorController: EditorSessionController
    val textCoordinator: TextInputCoordinator
    val clipboardController: ClipboardSessionController
    val writingCoordinator: WritingToolsCoordinator
    val voiceCoordinator: VoiceSessionCoordinator
    val autofillCoordinator: InlineAutofillCoordinator
    val textInputHost: TextInputHost
    val writingToolsEngine: WritingToolsEngine
    val modelManager: LocalModelManager
    fun activeDictionaryStore(): AdaptiveDictionaryStore
    fun activeStatsStore(): TypingStatsStore
    fun currentInputConnection(): InputConnection?
    fun currentInputEditorInfo(): EditorInfo?
    fun currentTarget(): TextTarget?
    fun updateUiState(transform: (ImeUiState) -> ImeUiState)
    fun updatePref(transform: (TapwingPrefs) -> TapwingPrefs)
    fun clipboardAllowed(): Boolean
    fun isCurrentEditor(generation: Long): Boolean
    fun syncClipboard(updateStrip: Boolean = true)
    fun syncWritingUiState()
    fun toggleLocale()
    fun cycleOneHanded()
    fun swapOneHandedSide()
    fun hideKeyboard()
    fun syncBackCallback(mode: KeyboardPanelMode)
}

internal fun attachViewTreeOwners(
    view: View?,
    lifecycleOwner: LifecycleOwner,
    viewModelStoreOwner: ViewModelStoreOwner,
    savedStateRegistryOwner: SavedStateRegistryOwner
) {
    view ?: return
    view.setViewTreeLifecycleOwner(lifecycleOwner)
    view.setViewTreeViewModelStoreOwner(viewModelStoreOwner)
    view.setViewTreeSavedStateRegistryOwner(savedStateRegistryOwner)
}

internal fun updateWindowNavBarAppearance(window: Window?, prefs: TapwingPrefs, systemNightMode: Boolean) {
    val win = window ?: return
    runCatching {
        WindowCompat.setDecorFitsSystemWindows(win, false)
        val isDark = isDarkThemeForNavBar(prefs, systemNightMode)
        WindowInsetsControllerCompat(win, win.decorView).isAppearanceLightNavigationBars = !isDark
    }
}

internal class PanelBackSyncState {
    var registered: Boolean = false
    var callback: Any? = null

    fun sync(window: Window?, mode: KeyboardPanelMode, onCloseToKeys: () -> Unit) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) return
        val dispatcher = runCatching { window?.onBackInvokedDispatcher }.getOrNull() ?: return
        val shouldRegister = shouldInterceptBackForPanel(mode)
        if (shouldRegister && !registered) {
            val cb = (callback as? android.window.OnBackInvokedCallback)
                ?: android.window.OnBackInvokedCallback { onCloseToKeys() }.also { callback = it }
            runCatching {
                dispatcher.registerOnBackInvokedCallback(
                    android.window.OnBackInvokedDispatcher.PRIORITY_DEFAULT,
                    cb
                )
                registered = true
            }
        } else if (!shouldRegister && registered) {
            (callback as? android.window.OnBackInvokedCallback)?.let { cb ->
                runCatching { dispatcher.unregisterOnBackInvokedCallback(cb) }
            }
            registered = false
        }
    }
}

internal fun isLocalInlineTranslateProvider(
    prefs: TapwingPrefs,
    isSensitiveOrIncognito: Boolean
): Boolean {
    val safePrimary = WritingToolsCoordinator.sanitizeProviderForPrivacy(
        provider = prefs.aiProvider,
        prefs = prefs,
        privateEditor = isSensitiveOrIncognito
    )
    return safePrimary !in WritingToolsEngine.CLOUD_PROVIDERS
}

internal fun shouldAutoRunInlineTranslate(
    inlineTranslateEnabled: Boolean,
    panelMode: KeyboardPanelMode,
    isSensitiveOrIncognito: Boolean,
    languageToolsAllowed: Boolean,
    prefs: TapwingPrefs,
    trailingLine: String,
    lastTranslatedHash: Int?,
    lastAppliedTranslation: String?
): Boolean {
    if (!inlineTranslateEnabled || panelMode != KeyboardPanelMode.KEYS) return false
    if (isSensitiveOrIncognito || !languageToolsAllowed) return false
    if (!isLocalInlineTranslateProvider(prefs, isSensitiveOrIncognito)) return false
    val trimmed = trailingLine.trim()
    if (trimmed.length < 2) return false
    if (lastAppliedTranslation != null && trimmed == lastAppliedTranslation.trim()) return false
    if (lastTranslatedHash != null && trimmed.hashCode() == lastTranslatedHash) return false
    return true
}

