// SPDX-License-Identifier: GPL-3.0-or-later

package com.tapwing.keyboard.ime

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.os.Build
import android.view.WindowManager
import androidx.core.content.ContextCompat
import com.tapwing.keyboard.clipboard.ClipboardStore
import com.tapwing.keyboard.data.TapwingPreferencesRepository
import com.tapwing.keyboard.data.TypingStatsStore
import com.tapwing.keyboard.dictionary.AdaptiveDictionaryStore
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.util.function.Consumer

internal fun TapwingInputMethodService.collectPreferencesImpl() {
    serviceScope.launch {
        prefsRepo.prefsFlow.collect { nextPrefs ->
            val previous = prefs
            val hadPrefs = prefsLoaded
            val clipboardWasAllowed = clipboardAllowed()
            prefs = nextPrefs
            prefsLoaded = true
            val blurPrefsChanged = !hadPrefs ||
                previous.appleModeEnabled != nextPrefs.appleModeEnabled ||
                previous.highContrastKeys != nextPrefs.highContrastKeys
            if (!hadPrefs || previous.darkMode != nextPrefs.darkMode ||
                previous.themeMode != nextPrefs.themeMode ||
                previous.appleModeEnabled != nextPrefs.appleModeEnabled
            ) {
                updateWindowNavBarAppearance(window?.window, nextPrefs, isSystemNightMode())
            }
            if (blurPrefsChanged) {
                syncWindowBackgroundBlur(targetPrefs = nextPrefs)
            }
            if (inputViewActive) {
                editorController.refreshImeAction(nextPrefs.enterKeyAlwaysNewline)
                syncEditorUiState()
            }
            val sensitiveChipWasAllowed = clipboardController.isSensitiveChipAllowed(hadPrefs, previous)
            val sensitiveChipNowAllowed = clipboardController.isSensitiveChipAllowed(prefsLoaded, nextPrefs)
            if (inputViewActive && (clipboardWasAllowed != clipboardAllowed() || sensitiveChipWasAllowed != sensitiveChipNowAllowed)) {
                if (clipboardAllowed() || sensitiveChipNowAllowed) syncClipboard()
                else clipboardController.updatePasteSuggestion(
                    this@collectPreferencesImpl,
                    serviceScope,
                    inputViewActive,
                    historyAllowed = false,
                    sensitiveChipAllowed = false
                )
            }
            if (hadPrefs && previous.incognitoMode != nextPrefs.incognitoMode) {
                resetWritingRequest()
                voiceCoordinator.cancel()
                clipboardController.recentScreenshot = null
                if (nextPrefs.incognitoMode) {
                    clipboardController.clearSensitiveVolatile()
                    uiState = uiState.copy(pendingVoiceDraft = null)
                }
            }
            if (!nextPrefs.clipboardSensitiveMaskedChip) {
                clipboardController.clearSensitiveVolatile()
            }
            if (inputViewActive) textCoordinator.refreshContextAndSuggestions(textInputHost, currentTarget())
            if (!nextPrefs.inlineAutofillEnabled) autofillCoordinator.clear()
            if (nextPrefs.consentedCloudProviders.isNotEmpty() &&
                !secureKeyStorage.isCacheWarmed() &&
                TapwingPreferencesRepository.isUserUnlocked(this@collectPreferencesImpl)
            ) {
                secureKeyStorage.warmCacheAsync()
            }
            val languageChanged = !hadPrefs || previous.activeLocale != nextPrefs.activeLocale
            if (languageChanged) {
                offlinePackManager.preloadLocaleAsync(nextPrefs.activeLocale)
                preloadStaticNgramsAsync(nextPrefs.activeLocale)
            }
            if (!hadPrefs || previous.clipboardRetention != nextPrefs.clipboardRetention ||
                previous.clipboardMaxItems != nextPrefs.clipboardMaxItems
            ) {
                clipboardController.pruneIfReady(nextPrefs)
            }
        }
    }
}

internal fun TapwingInputMethodService.registerCrossWindowBlurListenerIfNeededImpl() {
    if (Build.VERSION.SDK_INT < Build.VERSION_CODES.S || crossWindowBlurListener != null) return
    val windowManager = runCatching { getSystemService(WindowManager::class.java) }.getOrNull() ?: return
    val listener = Consumer<Boolean> { enabled ->
        syncWindowBackgroundBlur(crossWindowBlurEnabled = enabled)
    }
    val registered = runCatching {
        windowManager.addCrossWindowBlurEnabledListener(ContextCompat.getMainExecutor(this), listener)
        true
    }.getOrDefault(false)
    if (registered) {
        crossWindowBlurListener = listener
    }
}

internal fun TapwingInputMethodService.registerUserUnlockedReceiverIfNeededImpl() {
    if (TapwingPreferencesRepository.isUserUnlocked(this) || userUnlockedReceiver != null) return
    val receiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context?, intent: Intent?) {
            if (intent?.action != Intent.ACTION_USER_UNLOCKED) return
            runCatching { unregisterReceiver(this) }
            userUnlockedReceiver = null
            handleUserUnlocked()
        }
    }
    userUnlockedReceiver = receiver
    runCatching {
        ContextCompat.registerReceiver(this, receiver, IntentFilter(Intent.ACTION_USER_UNLOCKED), ContextCompat.RECEIVER_NOT_EXPORTED)
    }
    if (TapwingPreferencesRepository.isUserUnlocked(this)) {
        runCatching { unregisterReceiver(receiver) }
        userUnlockedReceiver = null
        handleUserUnlocked()
    }
}

internal fun TapwingInputMethodService.handleUserUnlockedImpl() {
    if (!unlockHandled.compareAndSet(false, true)) return
    val epoch = unlockEpoch.incrementAndGet()
    com.tapwing.keyboard.data.CloudTransparencyLog.init(this)
    prefsRepo.reloadAfterUnlock()
    offlinePackManager.onUserUnlocked()
    modelManager.onUserUnlocked()
    serviceScope.launch(Dispatchers.IO) {
        val unlockedDict = AdaptiveDictionaryStore.createForContext(this@handleUserUnlockedImpl)
        val unlockedStats = TypingStatsStore.createForContext(this@handleUserUnlockedImpl)
        val unlockedClipboard = ClipboardStore.createForContext(this@handleUserUnlockedImpl)
        val refreshedSnippets = unlockedDict.listSnippets()
        val refreshedEmojis = unlockedDict.listRecentEmojis()
        val refreshedSkinTones = unlockedDict.listEmojiSkinTones()
        synchronized(storeInitLock) {
            dictionaryStore = unlockedDict
            statsStore = unlockedStats
        }
        withContext(Dispatchers.Main) {
            if (unlockEpoch.get() != epoch) return@withContext
            clipboardController.attachStore(unlockedClipboard, prefsLoaded, prefs)
            uiState = uiState.copy(
                snippets = refreshedSnippets,
                recentEmojis = refreshedEmojis,
                emojiSkinTones = refreshedSkinTones
            )
            if (inputViewActive) {
                syncClipboard()
                textCoordinator.refreshContextAndSuggestions(textInputHost, currentTarget(), force = true)
            }
        }
    }
}
