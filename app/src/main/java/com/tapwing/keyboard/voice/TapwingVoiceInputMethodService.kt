// SPDX-License-Identifier: MIT

package com.tapwing.keyboard.voice

import android.Manifest
import android.content.BroadcastReceiver
import android.content.ComponentCallbacks2
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.PackageManager
import android.inputmethodservice.InputMethodService
import android.view.KeyEvent
import android.view.View
import android.view.inputmethod.EditorInfo
import android.view.inputmethod.InputMethodManager
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.platform.ComposeView
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.ViewCompositionStrategy
import androidx.core.content.ContextCompat
import androidx.core.view.WindowInsetsControllerCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleOwner
import androidx.lifecycle.LifecycleRegistry
import androidx.lifecycle.ViewModelStore
import androidx.lifecycle.ViewModelStoreOwner
import androidx.savedstate.SavedStateRegistry
import androidx.savedstate.SavedStateRegistryController
import androidx.savedstate.SavedStateRegistryOwner
import com.tapwing.keyboard.R
import com.tapwing.keyboard.data.KeyboardLocales
import com.tapwing.keyboard.data.SilenceAutoStop
import com.tapwing.keyboard.data.TapwingPreferencesRepository
import com.tapwing.keyboard.data.TapwingPrefs
import com.tapwing.keyboard.ime.SensitiveEditorGuard
import com.tapwing.keyboard.ime.attachViewTreeOwners
import com.tapwing.keyboard.ime.isDarkThemeForNavBar
import com.tapwing.keyboard.settings.SettingsActivity
import com.tapwing.keyboard.settings.SettingsRoute
import com.tapwing.keyboard.util.runCatchingCancellable
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

/**
 * Standalone auxiliary Voice Input Method ("Tapwing Voice Typing" / "Tapwing Spracheingabe")
 * selectable independently in Android's system keyboard list — even while another main keyboard
 * is active, matching the system "Voice typing" slot UX cleanly without eager model warming.
 */
class TapwingVoiceInputMethodService :
    InputMethodService(),
    LifecycleOwner,
    ViewModelStoreOwner,
    SavedStateRegistryOwner {

    private val lifecycleRegistry = LifecycleRegistry(this)
    private val store = ViewModelStore()
    private val savedStateController = SavedStateRegistryController.create(this)

    override val lifecycle: Lifecycle get() = lifecycleRegistry
    override val viewModelStore: ViewModelStore get() = store
    override val savedStateRegistry: SavedStateRegistry get() = savedStateController.savedStateRegistry

    private val serviceScope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private val voiceUiState = MutableStateFlow(VoiceImeUiState())
    private val silenceTracker = VoiceSilenceTracker()
    private lateinit var runner: ExternalVoiceSessionRunner
    private lateinit var prefsRepo: TapwingPreferencesRepository
    private var screenOffReceiver: BroadcastReceiver? = null

    private var activeJob: Job? = null
    private var timerJob: Job? = null
    private var isListening = false
    private var isProcessing = false
    private var lastCommittedText: String? = null
    private var activeSilenceAutoStop: SilenceAutoStop = SilenceAutoStop.OFF

    override fun onCreate() {
        super.onCreate()
        savedStateController.performRestore(null)
        lifecycleRegistry.handleLifecycleEvent(Lifecycle.Event.ON_CREATE)
        runner = ExternalVoiceSessionRunner(applicationContext)
        prefsRepo = TapwingPreferencesRepository.getInstance(applicationContext)
        registerScreenOffReceiver()
    }

    private fun registerScreenOffReceiver() {
        if (screenOffReceiver != null) return
        val receiver = object : BroadcastReceiver() {
            override fun onReceive(context: Context?, intent: Intent?) {
                if (intent?.action != Intent.ACTION_SCREEN_OFF) return
                stopAndCancelCapture()
                if (::runner.isInitialized) {
                    runner.releaseNativeEngines()
                }
            }
        }
        screenOffReceiver = receiver
        try {
            ContextCompat.registerReceiver(
                this,
                receiver,
                IntentFilter(Intent.ACTION_SCREEN_OFF),
                ContextCompat.RECEIVER_NOT_EXPORTED
            )
        } catch (_: Exception) {
            // Receiver registration may fail on torn-down service contexts.
        }
    }

    private fun unregisterScreenOffReceiver() {
        val receiver = screenOffReceiver ?: return
        screenOffReceiver = null
        try {
            unregisterReceiver(receiver)
        } catch (_: Exception) {
            // Already unregistered.
        }
    }

    override fun onCreateInputView(): View {
        attachViewTreeOwners(window?.window?.decorView, this, this, this)
        if (voiceUiState.value.status.isEmpty()) {
            voiceUiState.value = VoiceImeUiState(
                phase = VoiceImePhase.IDLE,
                status = getString(R.string.voice_ime_tap_to_speak),
                editorActionKind = resolveVoiceEditorActionKind(currentInputEditorInfo?.imeOptions ?: 0)
            )
        }
        return ComposeView(this).apply {
            setViewCompositionStrategy(ViewCompositionStrategy.DisposeOnViewTreeLifecycleDestroyed)
            attachViewTreeOwners(
                this,
                this@TapwingVoiceInputMethodService,
                this@TapwingVoiceInputMethodService,
                this@TapwingVoiceInputMethodService
            )
            setContent {
                val state by voiceUiState.collectAsState()
                val prefs by prefsRepo.prefsFlow.collectAsState(initial = TapwingPrefs())
                val baseCtx = LocalContext.current
                val systemNight = (resources.configuration.uiMode and android.content.res.Configuration.UI_MODE_NIGHT_MASK) ==
                    android.content.res.Configuration.UI_MODE_NIGHT_YES
                val isDark = isDarkThemeForNavBar(prefs, systemNight)
                LaunchedEffect(isDark) {
                    window?.window?.let { win ->
                        WindowInsetsControllerCompat(win, win.decorView).isAppearanceLightNavigationBars = !isDark
                    }
                }
                val localizedCtx = remember(baseCtx, prefs.appUiLocale) {
                    KeyboardLocales.localizedContext(baseCtx, prefs.appUiLocale)
                }
                CompositionLocalProvider(LocalContext provides localizedCtx) {
                    VoiceImeContent(
                        state = state,
                        prefs = prefs,
                        onToggleCapture = { toggleCapture() },
                        onCancelCapture = { cancelCurrentCapture() },
                        onToggleMultilingual = { toggleMultilingual() },
                        onCycleVoiceStyle = { cycleVoiceStyle() },
                        onSwitchKeyboard = { switchBackToKeyboard() },
                        onInsertQuickToken = { token -> insertQuickToken(token) },
                        onUndoLastDictation = { undoLastDictation() },
                        onPerformEditorAction = { performEditorAction() },
                        onBackspace = { handleBackspace() },
                        onOpenSettings = { openVoiceSettings() }
                    )
                }
            }
        }
    }

    override fun onStartInputView(info: EditorInfo?, restarting: Boolean) {
        super.onStartInputView(info, restarting)
        lifecycleRegistry.handleLifecycleEvent(Lifecycle.Event.ON_START)
        lifecycleRegistry.handleLifecycleEvent(Lifecycle.Event.ON_RESUME)
        lastCommittedText = null
        if (ContextCompat.checkSelfPermission(this, Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED) {
            startCapture()
        } else {
            updateUi(phase = VoiceImePhase.IDLE, label = getString(R.string.voice_ime_tap_to_speak), level = 10)
        }
    }

    override fun onFinishInputView(finishingInput: Boolean) {
        stopAndCancelCapture()
        if (lifecycleRegistry.currentState.isAtLeast(Lifecycle.State.RESUMED)) {
            lifecycleRegistry.handleLifecycleEvent(Lifecycle.Event.ON_PAUSE)
        }
        if (lifecycleRegistry.currentState.isAtLeast(Lifecycle.State.STARTED)) {
            lifecycleRegistry.handleLifecycleEvent(Lifecycle.Event.ON_STOP)
        }
        super.onFinishInputView(finishingInput)
    }

    override fun onTrimMemory(level: Int) {
        super.onTrimMemory(level)
        if (level >= ComponentCallbacks2.TRIM_MEMORY_BACKGROUND) {
            stopAndCancelCapture()
            if (::runner.isInitialized) {
                runner.releaseNativeEngines()
            }
        } else if (!isListening && !isProcessing && level >= ComponentCallbacks2.TRIM_MEMORY_RUNNING_LOW) {
            if (::runner.isInitialized) {
                runner.releaseNativeEngines()
            }
        }
    }

    override fun onDestroy() {
        unregisterScreenOffReceiver()
        stopAndCancelCapture()
        if (::runner.isInitialized) {
            runner.releaseNativeEngines()
        }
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

    private fun toggleCapture() {
        when {
            isProcessing -> Unit
            isListening -> finishCaptureAndCommit()
            else -> startCapture()
        }
    }

    private fun cancelCurrentCapture() {
        stopAndCancelCapture()
        updateUi(phase = VoiceImePhase.IDLE, label = getString(R.string.voice_ime_tap_to_speak), level = 10)
    }

    private fun insertQuickToken(token: String) {
        currentInputConnection?.commitText(token, 1)
        lastCommittedText = null
        voiceUiState.update { it.copy(canUndo = false) }
    }

    private fun handleBackspace() {
        currentInputConnection?.deleteSurroundingText(1, 0)
        lastCommittedText = null
        voiceUiState.update { it.copy(canUndo = false) }
    }

    private fun undoLastDictation() {
        val committed = lastCommittedText ?: return
        val ic = currentInputConnection ?: return
        val before = runCatching { ic.getTextBeforeCursor(committed.length, 0) }.getOrNull()
        if (canUndoCommittedDictation(committed, before)) {
            ic.deleteSurroundingText(committed.length, 0)
        }
        lastCommittedText = null
        voiceUiState.update { it.copy(canUndo = false) }
    }

    private fun performEditorAction() {
        val ic = currentInputConnection ?: return
        val action = (currentInputEditorInfo?.imeOptions ?: 0) and EditorInfo.IME_MASK_ACTION
        val handled = if (action != EditorInfo.IME_ACTION_NONE && action != EditorInfo.IME_ACTION_UNSPECIFIED) {
            ic.performEditorAction(action)
        } else {
            false
        }
        if (!handled) {
            ic.sendKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_ENTER))
            ic.sendKeyEvent(KeyEvent(KeyEvent.ACTION_UP, KeyEvent.KEYCODE_ENTER))
        }
        lastCommittedText = null
        voiceUiState.update { it.copy(canUndo = false) }
    }

    private fun startCapture() {
        if (ContextCompat.checkSelfPermission(this, Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED) {
            updateUi(phase = VoiceImePhase.ERROR, label = getString(R.string.voice_service_perm_needed), level = 10)
            openVoiceSettings()
            return
        }

        stopAndCancelCapture()
        isListening = true
        isProcessing = false
        silenceTracker.reset(System.currentTimeMillis())
        updateUi(phase = VoiceImePhase.LISTENING, label = getString(R.string.voice_service_listening), level = 20, elapsedSeconds = 0)
        startElapsedTimer()

        activeJob = serviceScope.launch {
            runCatchingCancellable {
                val editorInfo = currentInputEditorInfo
                val isSensitiveEditor = SensitiveEditorGuard.isSensitiveEditor(editorInfo)
                val noPersonalizedLearning =
                    ((editorInfo?.imeOptions ?: 0) and EditorInfo.IME_FLAG_NO_PERSONALIZED_LEARNING) != 0
                val currentPrefs = runCatchingCancellable { prefsRepo.prefsFlow.first() }
                    .getOrDefault(TapwingPrefs())
                activeSilenceAutoStop = currentPrefs.voiceSilenceAutoStop
                val incognito = currentPrefs.incognitoMode
                val started = runner.startListening(
                    languageHint = null,
                    preferOffline = incognito,
                    onReady = {
                        if (isListening) {
                            updateUi(
                                phase = VoiceImePhase.LISTENING,
                                label = getString(R.string.voice_service_listening),
                                level = 24,
                                elapsedSeconds = voiceUiState.value.elapsedSeconds
                            )
                        }
                    },
                    onRmsDb = { db ->
                        silenceTracker.observe(db, System.currentTimeMillis())
                        voiceUiState.update { it.copy(level = scaledVoiceLevel(db), rmsDb = db) }
                    },
                    onError = { msg ->
                        isListening = false
                        isProcessing = false
                        timerJob?.cancel()
                        updateUi(phase = VoiceImePhase.ERROR, label = msg, level = 10)
                    },
                    isSensitiveEditor = isSensitiveEditor,
                    noPersonalizedLearning = noPersonalizedLearning
                )
                if (!started) {
                    isListening = false
                    isProcessing = false
                    timerJob?.cancel()
                    updateUi(phase = VoiceImePhase.ERROR, label = getString(R.string.voice_service_error_generic), level = 10)
                }
            }.onFailure { err ->
                if (err is CancellationException) throw err
                isListening = false
                isProcessing = false
                timerJob?.cancel()
                val msg = if (err is ExternalVoiceNoModelException) {
                    formatNoModelNotice(err)
                } else {
                    getString(R.string.voice_service_error_generic)
                }
                updateUi(phase = VoiceImePhase.ERROR, label = msg, level = 10)
            }
        }
    }

    private fun startElapsedTimer() {
        timerJob?.cancel()
        timerJob = serviceScope.launch {
            var seconds = 0
            while (isListening) {
                delay(1000L)
                if (!isListening) break
                seconds += 1
                voiceUiState.update { it.copy(elapsedSeconds = seconds) }
                if (silenceTracker.shouldAutoStop(System.currentTimeMillis(), activeSilenceAutoStop.timeoutMs)) {
                    finishCaptureAndCommit()
                    break
                }
            }
        }
    }

    private fun toggleMultilingual() {
        serviceScope.launch {
            prefsRepo.update { current ->
                current.copy(
                    voiceMultilingualCodeSwitching = !current.voiceMultilingualCodeSwitching
                )
            }
        }
    }

    private fun cycleVoiceStyle() {
        serviceScope.launch {
            prefsRepo.update { current ->
                current.copy(voiceMode = nextVoiceDictationMode(current.voiceMode))
            }
        }
    }

    private fun deleteLastWordBeforeCursor() {
        val ic = currentInputConnection ?: return
        val before = runCatching { ic.getTextBeforeCursor(80, 0)?.toString() }.getOrNull().orEmpty()
        val trimmed = before.trimEnd()
        if (trimmed.isEmpty()) return
        val trailingSpaces = before.length - trimmed.length
        val lastSpace = trimmed.lastIndexOfAny(charArrayOf(' ', '\n', '\t'))
        val wordLen = if (lastSpace >= 0) trimmed.length - lastSpace - 1 else trimmed.length
        ic.deleteSurroundingText(wordLen + trailingSpaces, 0)
        lastCommittedText = null
        voiceUiState.update { it.copy(canUndo = false) }
    }

    private fun finishCaptureAndCommit() {
        isListening = false
        isProcessing = true
        timerJob?.cancel()
        updateUi(
            phase = VoiceImePhase.PROCESSING,
            label = getString(R.string.voice_service_processing),
            level = 45,
            elapsedSeconds = voiceUiState.value.elapsedSeconds
        )
        activeJob?.cancel()
        activeJob = serviceScope.launch {
            val result = runner.stopAndTranscribe()
            isProcessing = false
            result.onSuccess { text ->
                val activeLocale = prefsRepo.prefsFlow.first().activeLocale
                when (NaturalVoiceCleaner.parseCommandOrClean(text, activeLocale)) {
                    VoiceCommandResult.SendAction -> {
                        performEditorAction()
                        updateUi(phase = VoiceImePhase.IDLE, label = getString(R.string.voice_ime_tap_to_speak), level = 10)
                        return@onSuccess
                    }
                    VoiceCommandResult.UndoLast -> {
                        undoLastDictation()
                        updateUi(phase = VoiceImePhase.IDLE, label = getString(R.string.voice_ime_tap_to_speak), level = 10)
                        return@onSuccess
                    }
                    VoiceCommandResult.DeleteLastWord -> {
                        deleteLastWordBeforeCursor()
                        updateUi(phase = VoiceImePhase.IDLE, label = getString(R.string.voice_ime_tap_to_speak), level = 10)
                        return@onSuccess
                    }
                    else -> Unit
                }
                val ic = currentInputConnection
                val beforeCursor = runCatching { ic?.getTextBeforeCursor(2, 0) }.getOrNull()
                val committed = smartVoiceCommitText(
                    text = text,
                    editorInfo = currentInputEditorInfo,
                    textBeforeCursor = beforeCursor
                )
                if (committed != null) {
                    ic?.commitText(committed, 1)
                    lastCommittedText = committed
                    updateUi(phase = VoiceImePhase.IDLE, label = getString(R.string.voice_ime_tap_to_speak), level = 10)
                } else {
                    lastCommittedText = null
                    updateUi(phase = VoiceImePhase.IDLE, label = getString(R.string.voice_ime_nothing_heard), level = 10)
                }
            }.onFailure { err ->
                if (err is CancellationException) throw err
                val msg = if (err is ExternalVoiceNoModelException) {
                    formatNoModelNotice(err)
                } else {
                    getString(R.string.voice_service_error_generic)
                }
                updateUi(phase = VoiceImePhase.ERROR, label = msg, level = 10)
            }
        }
    }

    private fun formatNoModelNotice(err: ExternalVoiceNoModelException): String {
        val base = getString(R.string.voice_service_no_model)
        return if (err.blockedByPrivacy) {
            "${getString(R.string.voice_consumer_processing_footer)} $base"
        } else {
            base
        }
    }

    private fun stopAndCancelCapture() {
        isListening = false
        isProcessing = false
        timerJob?.cancel()
        timerJob = null
        activeJob?.cancel()
        activeJob = null
        runner.cancel()
    }

    private fun updateUi(
        phase: VoiceImePhase,
        label: String,
        level: Int,
        elapsedSeconds: Int = 0
    ) {
        voiceUiState.value = VoiceImeUiState(
            isListening = phase == VoiceImePhase.LISTENING,
            phase = phase,
            status = label,
            level = level,
            rmsDb = if (phase == VoiceImePhase.LISTENING) voiceUiState.value.rmsDb else 0f,
            elapsedSeconds = elapsedSeconds,
            isCloud = ::runner.isInitialized && runner.activeIsCloud,
            providerLabel = if (::runner.isInitialized) runner.activeProviderLabel else null,
            canUndo = lastCommittedText != null,
            editorActionKind = resolveVoiceEditorActionKind(currentInputEditorInfo?.imeOptions ?: 0)
        )
    }

    private fun switchBackToKeyboard() {
        stopAndCancelCapture()
        val switched = runCatching { switchToPreviousInputMethod() }.getOrDefault(false)
        if (!switched) {
            try {
                getSystemService(InputMethodManager::class.java)?.showInputMethodPicker()
            } catch (_: Exception) {
                // System picker unavailable.
            }
        }
    }

    private fun openVoiceSettings() {
        stopAndCancelCapture()
        try {
            val intent = Intent(this, SettingsActivity::class.java)
                .putExtra(SettingsActivity.EXTRA_INITIAL_ROUTE, SettingsRoute.VOICE.name)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            startActivity(intent)
        } catch (_: Exception) {
            // Settings activity unavailable.
        }
    }
}
