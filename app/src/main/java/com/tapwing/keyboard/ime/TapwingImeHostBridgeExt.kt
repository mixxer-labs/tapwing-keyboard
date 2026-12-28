// SPDX-License-Identifier: GPL-3.0-or-later

package com.tapwing.keyboard.ime

import android.provider.Settings
import android.content.res.Configuration
import android.content.Context
import android.os.SystemClock
import android.text.InputType
import android.view.inputmethod.EditorInfo
import android.view.inputmethod.InputConnection
import androidx.lifecycle.Lifecycle
import com.tapwing.keyboard.R
import com.tapwing.keyboard.clipboard.ClipboardStore
import com.tapwing.keyboard.data.AppLocaleMemory
import com.tapwing.keyboard.data.TapwingPreferencesRepository
import com.tapwing.keyboard.data.TapwingPrefs
import com.tapwing.keyboard.data.TypingStatsStore
import com.tapwing.keyboard.dictionary.AdaptiveDictionaryStore
import com.tapwing.keyboard.dictionary.LoadedDictionaryPack
import com.tapwing.keyboard.ui.keyboard.KeyboardPanelMode
import com.tapwing.keyboard.ui.keyboard.ShiftState
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext


internal fun TapwingInputMethodService.createTextInputHost(): TextInputHost = object : TextInputHost {
    override val scope: CoroutineScope get() = serviceScope
    override val currentPrefs: TapwingPrefs get() = prefs
    override val editorSnapshot: EditorSessionSnapshot get() = editorController.snapshot
    override val resolvedImeAction: ResolvedImeAction get() = editorController.resolvedImeAction
    override val uiState: ImeUiState get() = this@createTextInputHost.uiState
    override fun updateUiState(transform: (ImeUiState) -> ImeUiState) {
        this@createTextInputHost.uiState = transform(this@createTextInputHost.uiState)
    }
    override fun dictionaryStoreOrNull(): AdaptiveDictionaryStore? = dictionaryStore
    override fun offlinePack(locale: String): LoadedDictionaryPack? =
        this@createTextInputHost.cachedOfflinePackOrNull(locale)
    override fun statsStoreOrNull(): TypingStatsStore? = statsStore
    override fun latestClipboardText(): String =
        if (clipboardAllowed()) clipboardController.clipboardStore.items.value.firstOrNull { !it.isImage }?.text.orEmpty() else ""
    override fun lastVoiceInsertedWords(): Set<String> =
        this@createTextInputHost.lastVoiceInsertedWordsOrEmpty()
    override fun isUserUnlocked(): Boolean = TapwingPreferencesRepository.isUserUnlocked(this@createTextInputHost)
    override fun onClearVoiceError() {
        this@createTextInputHost.clearVoiceErrorIfReady()
    }
    override fun onDismissRegularPasteChip() = clipboardController.onKeyPressedDismissRegular()
    override fun onToggleLocale() = toggleLocale()
    override fun onResetWritingRequest() = resetWritingRequest()
    override fun defaultUndoLabel(): String = getString(R.string.btn_undo)
}

internal fun TapwingInputMethodService.createViewBridge(): KeyboardServiceBridge = object : KeyboardServiceBridge {
    override val context: Context get() = this@createViewBridge
    override val scope: CoroutineScope get() = serviceScope
    override val prefs: TapwingPrefs get() = this@createViewBridge.prefs
    override val prefsLoaded: Boolean get() = this@createViewBridge.prefsLoaded
    override val uiState: ImeUiState get() = this@createViewBridge.uiState
    override val inputViewActive: Boolean get() = this@createViewBridge.inputViewActive
    override val editorController get() = this@createViewBridge.editorController
    override val textCoordinator get() = this@createViewBridge.textCoordinator
    override val clipboardController get() = this@createViewBridge.clipboardController
    override val writingCoordinator get() = this@createViewBridge.writingCoordinator
    override val voiceCoordinator get() = this@createViewBridge.voiceCoordinator
    override val autofillCoordinator get() = this@createViewBridge.autofillCoordinator
    override val textInputHost get() = this@createViewBridge.textInputHost
    override val writingToolsEngine get() = this@createViewBridge.writingToolsEngine
    override val modelManager get() = this@createViewBridge.modelManager
    override fun activeDictionaryStore(): AdaptiveDictionaryStore = getOrCreateDictionaryStore()
    override fun activeStatsStore(): TypingStatsStore = getOrCreateStatsStore()
    override fun currentInputConnection(): InputConnection? = getCurrentInputConnection()
    override fun currentInputEditorInfo(): EditorInfo? = getCurrentInputEditorInfo()
    override fun currentTarget(): TextTarget? = this@createViewBridge.currentTarget()
    override fun updateUiState(transform: (ImeUiState) -> ImeUiState) {
        this@createViewBridge.updateUiStateAndSync(transform)
    }
    override fun updatePref(transform: (TapwingPrefs) -> TapwingPrefs) = this@createViewBridge.updatePref(transform)
    override fun clipboardAllowed(): Boolean = this@createViewBridge.clipboardAllowed()
    override fun isCurrentEditor(generation: Long): Boolean = this@createViewBridge.isCurrentEditor(generation)
    override fun syncClipboard(updateStrip: Boolean) = this@createViewBridge.syncClipboard(updateStrip)
    override fun syncWritingUiState() = this@createViewBridge.syncWritingUiState()
    override fun toggleLocale() = this@createViewBridge.toggleLocale()
    override fun cycleOneHanded() = this@createViewBridge.cycleOneHanded()
    override fun swapOneHandedSide() = this@createViewBridge.swapOneHandedSide()
    override fun hideKeyboard() = this@createViewBridge.hideKeyboard()
    override fun syncBackCallback(mode: KeyboardPanelMode) = this@createViewBridge.syncBackCallback(mode)
}


internal fun TapwingInputMethodService.loadInitialStoresAsync() {
    val svc = this
    val initialUnlockEpoch = unlockEpoch.get()
    serviceScope.launch {
        val (loadedDict, loadedStats, loadedClipboard) = withContext(Dispatchers.IO) {
            val dict = getOrCreateDictionaryStore()
            val stats = getOrCreateStatsStore()
            val clip = ClipboardStore.createForContext(svc)
            Triple(dict, stats, clip)
        }
        if (unlockEpoch.get() != initialUnlockEpoch) return@launch
        val initialSnippets = withContext(Dispatchers.IO) { loadedDict.listSnippets() }
        val initialEmojis = withContext(Dispatchers.IO) { loadedDict.listRecentEmojis() }
        val initialSkinTones = withContext(Dispatchers.IO) { loadedDict.listEmojiSkinTones() }
        if (unlockEpoch.get() != initialUnlockEpoch) return@launch
        clipboardController.attachStore(loadedClipboard, prefsLoaded, prefs)
        uiState = uiState.copy(
            snippets = initialSnippets,
            recentEmojis = initialEmojis,
            emojiSkinTones = initialSkinTones
        )
        if (inputViewActive) {
            syncClipboard()
            textCoordinator.refreshContextAndSuggestions(textInputHost, currentTarget(), force = true)
        }
    }
}

internal fun TapwingInputMethodService.handleStartInputImpl(info: EditorInfo?, restarting: Boolean) {
    val svc = this
    hardwareKeyboardActive = isHardwareKeyboardActive(resources.configuration)
    showImeWithHardKeyboard = queryShowImeWithHardKeyboard()
    val changedEditor = editorController.onStartEditor(info, prefs.enterKeyAlwaysNewline, restarting)
    if (changedEditor) {
        textCoordinator.commitPendingProfileSnapshot(textInputHost)
        resetWritingRequest()
        if (editorController.snapshot.privateEditor) clipboardController.recentScreenshot = null
        voiceCoordinator.cancel()
        voiceCoordinator.clearPendingRetryAudio()
        voiceCoordinator.clearLastInsertedWords()
        textCoordinator.resetForNewEditor()
        autofillCoordinator.clearForEditorChange(currentEditorKey(info), restarting)
        uiState = uiState.copy(
            proactiveUndo = null,
            pendingVoiceVocabOffer = null,
            suggestions = emptyList(),
            isTyping = false,
            shiftState = ShiftState.OFF,
            layoutPage = SmartLayoutBehavior.initialPageForInputType(info?.inputType ?: InputType.TYPE_CLASS_TEXT),
            panelMode = KeyboardPanelMode.KEYS,
            textEditSelectionActive = false
        )
    }
    syncInputRootView()
    syncEditorUiState()
    syncWindowBackgroundBlur(powerSaveMode = uiState.isPowerSaveMode)
    if (inputViewActive) {
        clipboardController.updatePasteSuggestion(
            context = this,
            scope = serviceScope,
            inputViewActive = inputViewActive,
            historyAllowed = clipboardAllowed(),
            sensitiveChipAllowed = clipboardController.isSensitiveChipAllowed(prefsLoaded, prefs)
        )
        textCoordinator.refreshContextAndSuggestions(textInputHost, currentTarget())
    }
}

internal fun TapwingInputMethodService.handleStartInputViewImpl(info: EditorInfo?, restarting: Boolean) {
    val svc = this
    lifecycleRegistry.handleLifecycleEvent(Lifecycle.Event.ON_START)
    lifecycleRegistry.handleLifecycleEvent(Lifecycle.Event.ON_RESUME)

    val nowElapsedMs = SystemClock.elapsedRealtime()
    val shouldRefreshDisk = PowerEfficiencyPolicy.shouldRefreshDiskState(lastDiskStateRefreshElapsedMs, nowElapsedMs)
    if (shouldRefreshDisk) {
        lastDiskStateRefreshElapsedMs = nowElapsedMs
    }
    serviceScope.launch(Dispatchers.IO) {
        val dict = getOrCreateDictionaryStore()
        dict.reloadIfModifiedOnDisk()
        if (shouldRefreshDisk) {
            offlinePackManager.refreshStates()
            modelManager.refreshStates()
        }
        val refreshedSnippets = dict.listSnippets()
        val refreshedEmojis = dict.listRecentEmojis()
        val refreshedSkinTones = dict.listEmojiSkinTones()
        withContext(Dispatchers.Main) {
            if (uiState.snippets != refreshedSnippets ||
                uiState.recentEmojis != refreshedEmojis ||
                uiState.emojiSkinTones != refreshedSkinTones
            ) {
                uiState = uiState.copy(
                    snippets = refreshedSnippets,
                    recentEmojis = refreshedEmojis,
                    emojiSkinTones = refreshedSkinTones
                )
            }
            if (inputViewActive) {
                textCoordinator.refreshContextAndSuggestions(textInputHost, currentTarget(), force = true)
            }
        }
    }
    val changedEditor = editorController.onStartEditor(
        info = info,
        enterKeyAlwaysNewline = prefs.enterKeyAlwaysNewline,
        restarting = restarting,
        fromInputViewStart = true
    )
    if (changedEditor) {
        textCoordinator.resetForNewEditor()
        autofillCoordinator.clearForEditorChange(currentEditorKey(info), restarting)
    } else {
        textCoordinator.resetForInputViewStart()
    }
    val rememberedLocale = AppLocaleMemory.resolveLocaleForApp(
        existing = prefs.perAppLocaleMap,
        packageName = editorController.snapshot.packageName,
        enabledLocales = prefs.enabledLocales,
        enabled = prefs.perAppLanguageMemoryEnabled,
        incognitoMode = prefs.incognitoMode
    )
    if (rememberedLocale != null && rememberedLocale != prefs.activeLocale) {
        updatePref { it.copy(activeLocale = rememberedLocale) }
    }
    offlinePackManager.preloadLocaleAsync(rememberedLocale ?: prefs.activeLocale)
    preloadStaticNgramsAsync(rememberedLocale ?: prefs.activeLocale)
    inputViewActive = true
    clipboardController.pruneIfReady(prefs)
    syncClipboard(updateStrip = true)

    hardwareKeyboardActive = isHardwareKeyboardActive(resources.configuration)
    showImeWithHardKeyboard = queryShowImeWithHardKeyboard()
    uiState = uiState.copy(
        panelMode = KeyboardPanelMode.KEYS,
        layoutPage = SmartLayoutBehavior.initialPageForInputType(info?.inputType ?: InputType.TYPE_CLASS_TEXT),
        shiftState = if (changedEditor || uiState.shiftState == ShiftState.CAPS_LOCK) ShiftState.OFF else uiState.shiftState,
        proactiveUndo = if (changedEditor) null else uiState.proactiveUndo,
        suggestions = if (changedEditor) emptyList() else uiState.suggestions,
        isTyping = if (changedEditor) false else uiState.isTyping,
        textEditSelectionActive = false,
        isPowerSaveMode = isDevicePowerSaveMode()
    )
    syncInputRootView()
    syncEditorUiState()
    syncWindowBackgroundBlur(powerSaveMode = uiState.isPowerSaveMode)

    val target = currentTarget()
    textCoordinator.refreshContextAndSuggestions(textInputHost, target)
    voiceCoordinator.voiceController.resumeIfWithinGrace(
        graceMs = prefs.voiceRotationGraceMs,
        strictLanguageLock = prefs.voiceStrictLanguageLock
    )
}


internal fun TapwingInputMethodService.handleFinishInputImpl() {
    val svc = this
    textCoordinator.finishComposing(currentTarget())
    textCoordinator.commitPendingProfileSnapshot(textInputHost)
    textCoordinator.resetForNewEditor()
    clipboardController.clearSensitiveVolatile()
    editorController.reset()
    uiState = uiState.copy(
        proactiveUndo = null,
        pendingVoiceVocabOffer = null,
        suggestions = emptyList(),
        isTyping = false,
        shiftState = ShiftState.OFF,
        textEditSelectionActive = false
    )
    syncEditorUiState()
    resetWritingRequest()
    autofillCoordinator.clear()
    voiceCoordinator.cancel()
    voiceCoordinator.clearPendingRetryAudio()
}

internal fun TapwingInputMethodService.currentEditorKey(info: EditorInfo?): String? {
    if (info == null) return null
    val hintHash = info.hintText?.toString()?.hashCode() ?: 0
    return "${info.packageName.orEmpty()}:${info.fieldId}:${info.fieldName.orEmpty()}:${info.inputType}:${info.imeOptions}:$hintHash"
}

internal fun TapwingInputMethodService.queryShowImeWithHardKeyboardImpl(): Boolean =
    runCatching {
        Settings.Secure.getInt(contentResolver, "show_ime_with_hard_keyboard", 0) == 1
    }.getOrDefault(false)

internal fun TapwingInputMethodService.isSystemNightModeImpl(): Boolean =
    (resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK) == Configuration.UI_MODE_NIGHT_YES

internal fun TapwingInputMethodService.updateUiStateAndSyncImpl(transform: (ImeUiState) -> ImeUiState) {
    val previousPanel = uiState.panelMode
    val next = transform(uiState)
    uiState = next
    if (next.panelMode != previousPanel) {
        syncInputRootView()
    }
}
