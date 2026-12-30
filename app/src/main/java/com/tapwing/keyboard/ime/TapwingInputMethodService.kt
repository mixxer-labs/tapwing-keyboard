// SPDX-License-Identifier: GPL-3.0-or-later

package com.tapwing.keyboard.ime

import android.content.BroadcastReceiver
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.res.Configuration
import android.inputmethodservice.InputMethodService
import android.os.Build
import android.os.Bundle
import android.os.PowerManager
import android.provider.Settings
import android.view.KeyEvent
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import android.view.WindowManager
import android.view.inputmethod.EditorInfo
import android.view.inputmethod.InlineSuggestionsRequest
import android.view.inputmethod.InlineSuggestionsResponse
import android.view.inputmethod.InputMethodSubtype
import android.widget.FrameLayout
import androidx.annotation.RequiresApi
import androidx.compose.foundation.background
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.ComposeView
import androidx.core.content.ContextCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleOwner
import androidx.lifecycle.LifecycleRegistry
import androidx.lifecycle.ViewModelStore
import androidx.lifecycle.ViewModelStoreOwner
import androidx.savedstate.SavedStateRegistry
import androidx.savedstate.SavedStateRegistryController
import androidx.savedstate.SavedStateRegistryOwner
import com.tapwing.keyboard.R
import com.tapwing.keyboard.ai.IsolatedAiClient
import com.tapwing.keyboard.ai.LocalAudioLlmEngine
import com.tapwing.keyboard.ai.LocalInferenceEngine
import com.tapwing.keyboard.ai.LocalModelManager
import com.tapwing.keyboard.ai.SherpaOnnxEngine
import com.tapwing.keyboard.ai.WritingToolsEngine
import com.tapwing.keyboard.voice.VoiceCaptureTranscriber
import com.tapwing.keyboard.data.KeyboardLocales
import com.tapwing.keyboard.data.SecureKeyStorage
import com.tapwing.keyboard.data.TapwingPreferencesRepository
import com.tapwing.keyboard.data.TapwingPrefs
import com.tapwing.keyboard.data.TypingStatsStore
import com.tapwing.keyboard.dictionary.AdaptiveDictionaryStore
import com.tapwing.keyboard.dictionary.LoadedDictionaryPack
import com.tapwing.keyboard.dictionary.NeuralSwipeEngineManager
import com.tapwing.keyboard.dictionary.OfflineDictionaryPackManager
import com.tapwing.keyboard.dictionary.PersonalTouchOffsetStore
import com.tapwing.keyboard.dictionary.TrigramModel
import com.tapwing.keyboard.dictionary.TrigramTable
import com.tapwing.keyboard.dictionary.StaticNgramStore
import com.tapwing.keyboard.ui.keyboard.KeyboardPanelMode
import kotlinx.coroutines.CoroutineExceptionHandler
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicLong
import java.util.function.Consumer

class TapwingInputMethodService :
    InputMethodService(),
    LifecycleOwner,
    ViewModelStoreOwner,
    SavedStateRegistryOwner {

    internal val lifecycleRegistry = LifecycleRegistry(this)
    internal val store = ViewModelStore()
    internal val savedStateController = SavedStateRegistryController.create(this)
    internal val crashGuard = CoroutineExceptionHandler { _, throwable ->
        android.util.Log.w("TapwingIME", "Recovered from background coroutine error: ${throwable.javaClass.simpleName}")
    }
    internal val serviceScope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate + crashGuard)

    override val lifecycle: Lifecycle get() = lifecycleRegistry
    override val viewModelStore: ViewModelStore get() = store
    override val savedStateRegistry: SavedStateRegistry get() = savedStateController.savedStateRegistry

    internal lateinit var prefsRepo: TapwingPreferencesRepository
    internal lateinit var secureKeyStorage: SecureKeyStorage
    internal val storeInitLock = Any()
    @Volatile
    internal var dictionaryStore: AdaptiveDictionaryStore? = null
    internal lateinit var offlinePackManager: OfflineDictionaryPackManager
    internal lateinit var staticNgramStore: StaticNgramStore
    @Volatile
    internal var statsStore: TypingStatsStore? = null
    internal lateinit var modelManager: LocalModelManager
    internal lateinit var isolatedAiClient: IsolatedAiClient
    internal lateinit var writingToolsEngine: WritingToolsEngine

    internal fun getOrCreateDictionaryStore(): AdaptiveDictionaryStore =
        dictionaryStore ?: synchronized(storeInitLock) {
            dictionaryStore ?: AdaptiveDictionaryStore.createForContext(this).also { dictionaryStore = it }
        }

    internal fun getOrCreateStatsStore(): TypingStatsStore =
        statsStore ?: synchronized(storeInitLock) {
            statsStore ?: TypingStatsStore.createForContext(this).also { statsStore = it }
        }

    internal var neuralSwipeManager: NeuralSwipeEngineManager? = null

    internal fun getOrCreateNeuralSwipeManager(): NeuralSwipeEngineManager =
        neuralSwipeManager ?: synchronized(storeInitLock) {
            neuralSwipeManager ?: NeuralSwipeEngineManager.fromContext(this).also { neuralSwipeManager = it }
        }

    internal val trigramCache = object : LinkedHashMap<String, TrigramTable>(4, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, TrigramTable>?): Boolean = size > 2
    }
    internal val editorController = EditorSessionController()
    internal val textCoordinator = TextInputCoordinator(
        onVoiceCommitDiff = { event ->
            if (::voiceCoordinator.isInitialized) {
                voiceCoordinator.handleVoiceCommitDiff(event)
            }
        },
        staticNgramTableProvider = { locale ->
            if (::staticNgramStore.isInitialized) {
                staticNgramStore.getIfLoaded(locale).takeUnless { it.isEmpty }
            } else {
                null
            }
        },
        trigramTableProvider = { locale ->
            val base = KeyboardLocales.baseLang(locale)
            val cached = synchronized(trigramCache) { trigramCache[base] }
            (cached ?: TrigramModel.loadFromAsset(this@TapwingInputMethodService, base).also { loaded ->
                synchronized(trigramCache) { if (base !in trigramCache) trigramCache[base] = loaded }
            }).takeUnless { it.isEmpty }
        }
    ).also { coordinator ->
        coordinator.touchOffsetStoreProvider = {
            PersonalTouchOffsetStore.getInstance(this@TapwingInputMethodService)
        }
        coordinator.neuralSwipeManagerProvider = {
            getOrCreateNeuralSwipeManager()
        }
        coordinator.trigramTableIfLoadedProvider = { locale ->
            synchronized(trigramCache) { trigramCache[KeyboardLocales.baseLang(locale)] }?.takeUnless { it.isEmpty }
        }
    }
    internal val clipboardController = ClipboardSessionController()
    internal val writingCoordinator = WritingToolsCoordinator()
    internal val autofillCoordinator = InlineAutofillCoordinator()
    internal lateinit var stylusController: StylusHandwritingController
    internal lateinit var voiceCoordinator: VoiceSessionCoordinator

    internal var prefs by mutableStateOf(TapwingPrefs())
    internal var uiState by mutableStateOf(ImeUiState())
    internal var hardwareKeyboardActive by mutableStateOf(false)
    internal var hardwareSoftKeysExpanded by mutableStateOf(false)
    internal var showImeWithHardKeyboard by mutableStateOf(false)
    internal var inputViewActive: Boolean = false
    internal var inputRootContainer: FrameLayout? = null
    internal var fullKeyboardView: ComposeView? = null
    internal var companionBarView: ComposeView? = null
    internal var showingCompanionBar: Boolean? = null

    internal val unlockEpoch = AtomicLong(0L)
    internal val unlockHandled = AtomicBoolean(false)
    internal var userUnlockedReceiver: BroadcastReceiver? = null
    internal var screenOffReceiver: BroadcastReceiver? = null
    internal var crossWindowBlurListener: Consumer<Boolean>? = null
    internal var lastDiskStateRefreshElapsedMs: Long = -1L
    internal var prefsLoaded = false
    internal val panelBackSync = PanelBackSyncState()

    internal val clipboardListener = ClipboardManager.OnPrimaryClipChangedListener {
        syncClipboard(updateStrip = inputViewActive)
    }

    internal val textInputHost: TextInputHost = createTextInputHost()
    internal val viewBridge: KeyboardServiceBridge = createViewBridge()

    internal fun currentTarget(): TextTarget? = currentInputConnection?.let { InputConnectionTextTarget(it, this) }
    internal fun updatePref(transform: (TapwingPrefs) -> TapwingPrefs) {
        serviceScope.launch {
            prefsRepo.update(transform)
        }
    }

    internal fun clipboardAllowed(): Boolean =
        clipboardController.isAllowed(prefsLoaded, prefs, editorController.snapshot.privateEditor)

    internal fun isCurrentEditor(generation: Long): Boolean =
        generation == editorController.snapshot.generation && inputViewActive && currentInputConnection != null

    internal fun syncClipboard(updateStrip: Boolean = true) = syncClipboardImpl(updateStrip)

    internal fun syncEditorUiState() = syncEditorUiStateImpl()

    internal fun syncWritingUiState() = syncWritingUiStateImpl()

    internal fun resetWritingRequest() = resetWritingRequestImpl()

    override fun onCreate() {
        super.onCreate()
        ImeStrictMode.installIfDebug()
        savedStateController.performRestore(null)
        lifecycleRegistry.handleLifecycleEvent(Lifecycle.Event.ON_CREATE)

        prefsRepo = TapwingPreferencesRepository.getInstance(this)
        secureKeyStorage = SecureKeyStorage.getInstance(this)
        com.tapwing.keyboard.data.CloudTransparencyLog.init(this)
        offlinePackManager = OfflineDictionaryPackManager(this)
        staticNgramStore = StaticNgramStore(this)
        stylusController = StylusHandwritingController(
            config = StylusGestureConfig.fromDensity(resources.displayMetrics.density),
            inkRecognizer = MlKitDigitalInkRecognizer.create()
        )
        modelManager = LocalModelManager.getInstance(this)
        isolatedAiClient = IsolatedAiClient.create(this, serviceScope)
        VoiceCaptureTranscriber.attachIsolatedAiClient(isolatedAiClient)
        writingToolsEngine = WritingToolsEngine(
            secureKeyStorage = secureKeyStorage,
            dictionaryStoreProvider = { dictionaryStore },
            modelManager = modelManager,
            appContext = applicationContext,
            isolatedAiClient = isolatedAiClient
        )

        loadInitialStoresAsync()
        registerUserUnlockedReceiverIfNeeded()
        registerScreenOffReceiver()
        registerCrossWindowBlurListenerIfNeeded()
        uiState = uiState.copy(
            isPowerSaveMode = isDevicePowerSaveMode(),
            isSystemAnimationsDisabled = isSystemAnimationsDisabled()
        )
        hardwareKeyboardActive = isHardwareKeyboardActive(resources.configuration)
        showImeWithHardKeyboard = queryShowImeWithHardKeyboard()

        voiceCoordinator = VoiceSessionCoordinator(
            context = this,
            scope = serviceScope,
            modelManager = modelManager,
            secureKeyStorage = secureKeyStorage,
            writingToolsEngine = writingToolsEngine,
            dictionaryStoreProvider = { getOrCreateDictionaryStore() },
            statsStoreProvider = { getOrCreateStatsStore() },
            prefsProvider = { prefs },
            editorSnapshotProvider = { editorController.snapshot },
            inputViewActiveProvider = { inputViewActive },
            connectionProvider = { currentInputConnection },
            updatePref = ::updatePref,
            onPanelChange = { mode -> updateUiStateAndSync { it.copy(panelMode = mode) } },
            onCloudBadgeChange = { badge -> uiState = uiState.copy(activeCloudLabel = badge) },
            onCommitTextWithUndo = { text, reason, label ->
                textCoordinator.commitTextWithUndo(textInputHost, currentTarget(), text, reason, label)
            },
            onRecordEditorUndo = { before, after, reason, label ->
                currentTarget()?.let { textCoordinator.recordEditorUndo(textInputHost, it, before, after, reason, label) }
            },
            onDeletePreviousWord = {
                currentTarget()?.let { textCoordinator.deletePreviousWordWithUndo(textInputHost, it) }
            },
            onPerformUndo = { textCoordinator.performUndoWithSideEffects(textInputHost, currentTarget()) },
            onPerformEnter = { target -> textCoordinator.performEditorEnterAction(textInputHost, target) },
            onRefreshContext = { textCoordinator.refreshContextAndSuggestions(textInputHost, currentTarget()) },
            onSavePendingVoiceDraft = { draft -> uiState = uiState.copy(pendingVoiceDraft = draft) },
            onAttachRawTranscript = { raw, showingRaw -> textCoordinator.attachRawTranscript(textInputHost, raw, showingRaw) },
            onVoiceVocabOffer = { offer ->
                val allowOffer = offer != null &&
                    !editorController.snapshot.privateEditor &&
                    !prefs.incognitoMode &&
                    prefs.learningEnabled &&
                    editorController.snapshot.languageToolsAllowed
                uiState = uiState.copy(pendingVoiceVocabOffer = if (allowOffer) offer else null)
            },
            onTranscriptReady = { raw, formatted ->
                if (!voiceCoordinator.dispatchDetachedTranscript(raw)) {
                    voiceCoordinator.handleTranscript(raw, formatted)
                }
            }
        )

        collectPreferences()
        runCatching {
            getSystemService(ClipboardManager::class.java)?.addPrimaryClipChangedListener(clipboardListener)
        }
    }

    private fun collectPreferences() = collectPreferencesImpl()

    internal fun isDevicePowerSaveMode(): Boolean =
        runCatching { getSystemService(PowerManager::class.java)?.isPowerSaveMode == true }.getOrDefault(false)

    internal fun isSystemAnimationsDisabled(): Boolean =
        runCatching {
            Settings.Global.getFloat(
                contentResolver,
                Settings.Global.ANIMATOR_DURATION_SCALE,
                1f
            ) <= 0f
        }.getOrDefault(false)

    internal fun isCrossWindowBlurActive(): Boolean {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.S) return false
        return runCatching {
            getSystemService(WindowManager::class.java)?.isCrossWindowBlurEnabled == true
        }.getOrDefault(false)
    }

    internal fun syncWindowBackgroundBlur(
        targetPrefs: TapwingPrefs = prefs,
        powerSaveMode: Boolean = isDevicePowerSaveMode(),
        crossWindowBlurEnabled: Boolean = isCrossWindowBlurActive()
    ) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.S) return
        val win = window?.window ?: return
        val radiusPx = resolveWindowBackgroundBlurRadiusPx(
            prefs = targetPrefs,
            apiLevel = Build.VERSION.SDK_INT,
            powerSaveMode = powerSaveMode,
            crossWindowBlurEnabled = crossWindowBlurEnabled,
            density = resources.displayMetrics.density
        )
        runCatching { win.setBackgroundBlurRadius(radiusPx) }
    }

    private fun registerCrossWindowBlurListenerIfNeeded() = registerCrossWindowBlurListenerIfNeededImpl()

    internal fun registerScreenOffReceiver() {
        if (screenOffReceiver != null) return
        val receiver = object : BroadcastReceiver() {
            override fun onReceive(context: Context?, intent: Intent?) {
                if (intent?.action != Intent.ACTION_SCREEN_OFF) return
                teardownEnginesForScreenOff(
                    isolatedAiClient = if (::isolatedAiClient.isInitialized) isolatedAiClient else null,
                    cancelVoice = {
                        if (::voiceCoordinator.isInitialized) {
                            voiceCoordinator.cancel(keepRotationResume = false)
                            voiceCoordinator.clearPendingRetryAudio()
                        }
                    },
                    clearSensitiveClipboard = { clipboardController.clearSensitiveVolatile() },
                    clearKeyCache = {
                        if (::secureKeyStorage.isInitialized) {
                            secureKeyStorage.clearMemoryCache()
                        }
                    },
                    unloadLocalEngines = {
                        runNativeUnloadSafely("inference") { LocalInferenceEngine.unloadAll() }
                        runNativeUnloadSafely("audio-llm") { LocalAudioLlmEngine.unloadAll() }
                        runNativeUnloadSafely("sherpa") { SherpaOnnxEngine.unloadAll() }
                        runNativeUnloadSafely("neural-swipe") { neuralSwipeManager?.unload() }
                    }
                )
            }
        }
        screenOffReceiver = receiver
        runCatching {
            ContextCompat.registerReceiver(
                this,
                receiver,
                IntentFilter(Intent.ACTION_SCREEN_OFF),
                ContextCompat.RECEIVER_NOT_EXPORTED
            )
        }
    }

    private fun registerUserUnlockedReceiverIfNeeded() = registerUserUnlockedReceiverIfNeededImpl()

    internal fun handleUserUnlocked() = handleUserUnlockedImpl()

    override fun onCreateInputView(): View {
        attachViewTreeOwners(window?.window?.decorView, this, this, this)
        updateWindowNavBarAppearance(window?.window, prefs, isSystemNightMode())
        syncWindowBackgroundBlur()
        val container = FrameLayout(this).apply {
            layoutParams = ViewGroup.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
            )
        }
        inputRootContainer = container
        syncInputRootView(force = true)
        return container
    }

    override fun onEvaluateFullscreenMode(): Boolean = false

    override fun onEvaluateInputViewShown(): Boolean {
        val systemWantsInputView = super.onEvaluateInputViewShown()
        val hwActive = isHardwareKeyboardActive(resources.configuration)
        hardwareKeyboardActive = hwActive
        return shouldShowInputViewForHardwareKeyboard(
            systemWantsInputView = systemWantsInputView,
            hardwareKeyboardActive = hwActive
        )
    }

    override fun onStartInput(info: EditorInfo?, restarting: Boolean) {
        super.onStartInput(info, restarting)
        handleStartInputImpl(info, restarting)
        voiceCoordinator.clearPendingRetryAudio()
    }

    override fun onFinishInput() {
        super.onFinishInput()
        handleFinishInputImpl()
        voiceCoordinator.clearPendingRetryAudio()
    }

    override fun onStartInputView(info: EditorInfo?, restarting: Boolean) {
        super.onStartInputView(info, restarting)
        handleStartInputViewImpl(info, restarting)
        voiceCoordinator.clearPendingRetryAudio()
    }

    override fun onWindowShown() {
        super.onWindowShown()
        val powerSave = isDevicePowerSaveMode()
        val animationsDisabled = isSystemAnimationsDisabled()
        if (uiState.isPowerSaveMode != powerSave || uiState.isSystemAnimationsDisabled != animationsDisabled) {
            uiState = uiState.copy(
                isPowerSaveMode = powerSave,
                isSystemAnimationsDisabled = animationsDisabled
            )
        }
        syncClipboard(updateStrip = inputViewActive)
        updateWindowNavBarAppearance(window?.window, prefs, isSystemNightMode())
        syncWindowBackgroundBlur(powerSaveMode = powerSave)
        syncBackCallback(uiState.panelMode)
    }

    override fun onFinishInputView(finishingInput: Boolean) {
        super.onFinishInputView(finishingInput)
        textCoordinator.finishComposing(currentTarget())
        textCoordinator.commitPendingProfileSnapshot(textInputHost)
        textCoordinator.clearUndoHistory()
        inputViewActive = false
        uiState = uiState.copy(proactiveUndo = null)
        clipboardController.clearTransientOnViewFinish()
        if (::stylusController.isInitialized) stylusController.finishSession()
        val dictToFlush = dictionaryStore
        val statsToFlush = statsStore
        serviceScope.launch(Dispatchers.IO) {
            dictToFlush?.flush()
            statsToFlush?.flush()
            clipboardController.clipboardStore.commitPendingDeletions()
            clipboardController.flushIfReady()
        }
        PersonalTouchOffsetStore.flushExistingAsync()
        if (finishingInput) autofillCoordinator.clear()
        voiceCoordinator.cancel(keepRotationResume = !finishingInput)
        if (lifecycleRegistry.currentState.isAtLeast(Lifecycle.State.RESUMED)) {
            lifecycleRegistry.handleLifecycleEvent(Lifecycle.Event.ON_PAUSE)
        }
        if (lifecycleRegistry.currentState.isAtLeast(Lifecycle.State.STARTED)) {
            lifecycleRegistry.handleLifecycleEvent(Lifecycle.Event.ON_STOP)
        }
    }

    internal fun isSystemNightMode(): Boolean = isSystemNightModeImpl()

    internal fun isKeyboardDark(): Boolean = isDarkThemeForNavBar(prefs, isSystemNightMode())
    internal fun cachedOfflinePackOrNull(locale: String): LoadedDictionaryPack? = if (::offlinePackManager.isInitialized) offlinePackManager.getCachedPack(locale) else null
    internal fun lastVoiceInsertedWordsOrEmpty(): Set<String> = if (::voiceCoordinator.isInitialized) voiceCoordinator.lastVoiceInsertedWords else emptySet()
    internal fun isStylusControllerReady(): Boolean = ::stylusController.isInitialized
    internal fun clearVoiceErrorIfReady() { if (::voiceCoordinator.isInitialized) voiceCoordinator.voiceController.clearError() }

    @RequiresApi(Build.VERSION_CODES.R) override fun onCreateInlineSuggestionsRequest(uiExtras: Bundle): InlineSuggestionsRequest? = onCreateInlineSuggestionsRequestImpl(uiExtras)

    @RequiresApi(Build.VERSION_CODES.R) override fun onInlineSuggestionsResponse(response: InlineSuggestionsResponse): Boolean = onInlineSuggestionsResponseImpl(response)

    @RequiresApi(Build.VERSION_CODES.TIRAMISU) override fun onStartStylusHandwriting(): Boolean = onStartStylusHandwritingImpl()

    @RequiresApi(Build.VERSION_CODES.TIRAMISU) override fun onStylusHandwritingMotionEvent(motionEvent: MotionEvent) = onStylusHandwritingMotionEventImpl(motionEvent)

    @RequiresApi(Build.VERSION_CODES.TIRAMISU) override fun onFinishStylusHandwriting() { super.onFinishStylusHandwriting(); onFinishStylusHandwritingImpl() }

    override fun onConfigurationChanged(newConfig: Configuration) { super.onConfigurationChanged(newConfig); onConfigurationChangedImpl(newConfig) }

    override fun onCurrentInputMethodSubtypeChanged(newSubtype: InputMethodSubtype?) { super.onCurrentInputMethodSubtypeChanged(newSubtype); onCurrentInputMethodSubtypeChangedImpl(newSubtype) }

    override fun onUpdateSelection(
        oldSelStart: Int,
        oldSelEnd: Int,
        newSelStart: Int,
        newSelEnd: Int,
        candidatesStart: Int,
        candidatesEnd: Int
    ) { super.onUpdateSelection(oldSelStart, oldSelEnd, newSelStart, newSelEnd, candidatesStart, candidatesEnd); onUpdateSelectionImpl(oldSelStart, oldSelEnd, newSelStart, newSelEnd, candidatesStart, candidatesEnd) }

    override fun onTrimMemory(level: Int) {
        super.onTrimMemory(level)
        if (level >= TRIM_MEMORY_BACKGROUND) {
            if (::voiceCoordinator.isInitialized) voiceCoordinator.clearPendingRetryAudio()
            if (::isolatedAiClient.isInitialized) runNativeUnloadSafely("isolated-ai-disconnect") { isolatedAiClient.disconnect() }
            unloadNativeEngines()
            if (::offlinePackManager.isInitialized) offlinePackManager.clearMemoryCache()
            if (::staticNgramStore.isInitialized) staticNgramStore.clear()
        } else if (level >= TRIM_MEMORY_UI_HIDDEN || level >= TRIM_MEMORY_RUNNING_LOW) {
            if (::voiceCoordinator.isInitialized) voiceCoordinator.clearPendingRetryAudio()
            if (::isolatedAiClient.isInitialized) runNativeUnloadSafely("isolated-ai-unload") { isolatedAiClient.unloadAll() }
            unloadNativeEngines(whisperOnly = true)
        }
    }

    internal fun syncBackCallback(mode: KeyboardPanelMode) {
        panelBackSync.sync(window?.window, mode) {
            if (shouldInterceptBackForPanel(uiState.panelMode)) {
                updateUiStateAndSync { it.copy(panelMode = KeyboardPanelMode.KEYS) }
            }
        }
    }

    override fun onKeyDown(keyCode: Int, event: KeyEvent?): Boolean {
        if (keyCode == KeyEvent.KEYCODE_BACK && shouldInterceptBackForPanel(uiState.panelMode)) {
            updateUiStateAndSync { it.copy(panelMode = KeyboardPanelMode.KEYS) }
            return true
        }
        return super.onKeyDown(keyCode, event)
    }

    override fun onDestroy() {
        syncBackCallback(KeyboardPanelMode.KEYS)
        companionBarView?.disposeComposition()
        fullKeyboardView?.disposeComposition()
        companionBarView = null
        fullKeyboardView = null
        inputRootContainer = null
        showingCompanionBar = null
        if (::stylusController.isInitialized) stylusController.close()
        dictionaryStore?.flush()
        statsStore?.flush()
        clipboardController.flushIfReady()
        PersonalTouchOffsetStore.flushExistingAsync()
        if (::offlinePackManager.isInitialized) offlinePackManager.close()
        if (::staticNgramStore.isInitialized) staticNgramStore.clear()
        runCatching { getSystemService(ClipboardManager::class.java)?.removePrimaryClipChangedListener(clipboardListener) }
        userUnlockedReceiver?.let { receiver ->
            runCatching { unregisterReceiver(receiver) }
            userUnlockedReceiver = null
        }
        screenOffReceiver?.let { receiver ->
            runCatching { unregisterReceiver(receiver) }
            screenOffReceiver = null
        }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            crossWindowBlurListener?.let { listener ->
                runCatching {
                    getSystemService(WindowManager::class.java)?.removeCrossWindowBlurEnabledListener(listener)
                }
                crossWindowBlurListener = null
            }
        }
        if (::isolatedAiClient.isInitialized) {
            VoiceCaptureTranscriber.detachIsolatedAiClient(isolatedAiClient)
            runNativeUnloadSafely("isolated-ai-close") { isolatedAiClient.close() }
        }
        unloadNativeEngines()
        if (::secureKeyStorage.isInitialized) {
            secureKeyStorage.clearMemoryCache()
        }
        if (::voiceCoordinator.isInitialized) voiceCoordinator.voiceController.destroy()
        serviceScope.cancel()
        if (lifecycleRegistry.currentState.isAtLeast(Lifecycle.State.STARTED)) {
            lifecycleRegistry.handleLifecycleEvent(Lifecycle.Event.ON_STOP)
        }
        if (lifecycleRegistry.currentState != Lifecycle.State.DESTROYED) {
            lifecycleRegistry.handleLifecycleEvent(Lifecycle.Event.ON_DESTROY)
        }
        store.clear()
        super.onDestroy()
    }

    internal fun updateUiStateAndSync(transform: (ImeUiState) -> ImeUiState) = updateUiStateAndSyncImpl(transform)

    internal fun queryShowImeWithHardKeyboard(): Boolean = queryShowImeWithHardKeyboardImpl()

    internal fun syncInputRootView(force: Boolean = false) = syncInputRootViewImpl(force)

    internal fun createHardwareCompanionComposeView(): ComposeView = createHardwareCompanionComposeViewImpl()

    internal fun preloadStaticNgramsAsync(locale: String) {
        if (!::staticNgramStore.isInitialized) return
        val baseLang = KeyboardLocales.baseLang(locale)
        serviceScope.launch(Dispatchers.IO) {
            staticNgramStore.load(baseLang)
            if (synchronized(trigramCache) { baseLang !in trigramCache }) {
                val loaded = TrigramModel.loadFromAsset(this@TapwingInputMethodService, baseLang)
                synchronized(trigramCache) { if (baseLang !in trigramCache) trigramCache[baseLang] = loaded }
            }
        }
    }

    internal fun toggleLocale() = toggleLocaleImpl()

    internal fun cycleOneHanded() = cycleOneHandedImpl()

    internal fun swapOneHandedSide() = swapOneHandedSideImpl()

    internal fun hideKeyboard() = hideKeyboardImpl()

}
