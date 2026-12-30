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
import android.text.InputType
import android.view.View
import android.view.inputmethod.EditorInfo
import android.view.inputmethod.InputMethodManager
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.Backspace
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.CloudUpload
import androidx.compose.material.icons.rounded.Keyboard
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material.icons.rounded.Mic
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material.icons.rounded.Stop
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilledTonalIconButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.ComposeView
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.ViewCompositionStrategy
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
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
import com.tapwing.keyboard.ui.keyboard.VoiceWaveform
import com.tapwing.keyboard.ui.theme.TapwingTheme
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

internal enum class VoiceImePhase {
    IDLE,
    LISTENING,
    PROCESSING,
    ERROR
}

internal data class VoiceImeUiState(
    val isListening: Boolean = false,
    val phase: VoiceImePhase = if (isListening) VoiceImePhase.LISTENING else VoiceImePhase.IDLE,
    val status: String = "",
    val level: Int = 10,
    val rmsDb: Float = 0f,
    val elapsedSeconds: Int = 0,
    val isCloud: Boolean = false,
    val providerLabel: String? = null
) {
    val levelFraction: Float = level.coerceIn(0, 100) / 100f
    val isProcessing: Boolean get() = phase == VoiceImePhase.PROCESSING
}

internal fun voiceImeMicLabelRes(isListening: Boolean): Int =
    if (isListening) R.string.voice_ime_stop_btn else R.string.voice_ime_start_btn

internal fun scaledVoiceLevel(db: Float): Int =
    (((db + 2f) / 14f) * 100f).toInt().coerceIn(8, 100)

internal fun formatVoiceElapsed(elapsedSeconds: Int): String {
    val clamped = elapsedSeconds.coerceAtLeast(0)
    return "%02d:%02d".format(clamped / 60, clamped % 60)
}

internal fun voiceCommitText(text: String?): String? =
    if (text.isNullOrBlank()) null else "$text "

internal fun smartVoiceCommitText(
    text: String?,
    editorInfo: EditorInfo? = null,
    textBeforeCursor: CharSequence? = null
): String? {
    val trimmed = text?.trim().orEmpty()
    if (trimmed.isEmpty()) return null
    val imeAction = (editorInfo?.imeOptions ?: 0) and EditorInfo.IME_MASK_ACTION
    val inputTypeClass = (editorInfo?.inputType ?: 0) and InputType.TYPE_MASK_CLASS
    val inputVariation = (editorInfo?.inputType ?: 0) and InputType.TYPE_MASK_VARIATION
    val isSearchOrUri = imeAction == EditorInfo.IME_ACTION_SEARCH ||
        imeAction == EditorInfo.IME_ACTION_GO ||
        inputVariation == InputType.TYPE_TEXT_VARIATION_URI ||
        inputVariation == InputType.TYPE_TEXT_VARIATION_EMAIL_ADDRESS ||
        inputTypeClass == InputType.TYPE_CLASS_NUMBER
    val needsLeadingSpace = !textBeforeCursor.isNullOrEmpty() &&
        !textBeforeCursor.last().isWhitespace() &&
        !trimmed.first().let { it == '.' || it == ',' || it == '!' || it == '?' || it == ':' || it == ';' }
    val prefix = if (needsLeadingSpace) " " else ""
    val suffix = if (isSearchOrUri || trimmed.last().let { it.isWhitespace() }) "" else " "
    return "$prefix$trimmed$suffix"
}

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
    private lateinit var runner: ExternalVoiceSessionRunner
    private lateinit var prefsRepo: TapwingPreferencesRepository
    private var screenOffReceiver: BroadcastReceiver? = null

    private var activeJob: Job? = null
    private var timerJob: Job? = null
    private var isListening = false
    private var isProcessing = false
    private var speechHeardInSession = false
    private var lastSpeechTimestampMs = 0L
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
                status = getString(R.string.voice_ime_tap_to_speak)
            )
        }
        return ComposeView(this).apply {
            setViewCompositionStrategy(ViewCompositionStrategy.DisposeOnViewTreeLifecycleDestroyed)
            attachViewTreeOwners(this, this@TapwingVoiceInputMethodService, this@TapwingVoiceInputMethodService, this@TapwingVoiceInputMethodService)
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
                        onSwitchKeyboard = { switchBackToKeyboard() },
                        onBackspace = { currentInputConnection?.deleteSurroundingText(1, 0) },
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

    private fun startCapture() {
        if (ContextCompat.checkSelfPermission(this, Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED) {
            updateUi(phase = VoiceImePhase.ERROR, label = getString(R.string.voice_service_perm_needed), level = 10)
            openVoiceSettings()
            return
        }

        stopAndCancelCapture()
        isListening = true
        isProcessing = false
        speechHeardInSession = false
        lastSpeechTimestampMs = System.currentTimeMillis()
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
                        if (db > 2.5f) {
                            speechHeardInSession = true
                            lastSpeechTimestampMs = System.currentTimeMillis()
                        }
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
                val timeoutMs = activeSilenceAutoStop.timeoutMs
                if (timeoutMs > 0L && speechHeardInSession) {
                    val silentMs = System.currentTimeMillis() - lastSpeechTimestampMs
                    if (silentMs >= timeoutMs) {
                        finishCaptureAndCommit()
                        break
                    }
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
                val ic = currentInputConnection
                val beforeCursor = runCatching { ic?.getTextBeforeCursor(2, 0) }.getOrNull()
                val committed = smartVoiceCommitText(
                    text = text,
                    editorInfo = currentInputEditorInfo,
                    textBeforeCursor = beforeCursor
                )
                if (committed != null) {
                    ic?.commitText(committed, 1)
                    updateUi(phase = VoiceImePhase.IDLE, label = getString(R.string.voice_ime_tap_to_speak), level = 10)
                } else {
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
            providerLabel = if (::runner.isInitialized) runner.activeProviderLabel else null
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

@Composable
private fun VoiceImeContent(
    state: VoiceImeUiState,
    prefs: TapwingPrefs,
    onToggleCapture: () -> Unit,
    onCancelCapture: () -> Unit,
    onToggleMultilingual: () -> Unit,
    onSwitchKeyboard: () -> Unit,
    onBackspace: () -> Unit,
    onOpenSettings: () -> Unit
) {
    TapwingTheme(
        themeMode = prefs.themeMode,
        darkModePreference = prefs.darkMode,
        appleModeEnabled = prefs.appleModeEnabled,
        highContrast = prefs.highContrastKeys
    ) {
        val navBarBottom = WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding()
        val langLabel = if (prefs.voiceMultilingualCodeSwitching) {
            "DE+EN"
        } else {
            KeyboardLocales.baseLang(prefs.activeLocale).uppercase()
        }
        Surface(color = MaterialTheme.colorScheme.background) {
            Column(modifier = Modifier.fillMaxWidth()) {
                HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.55f))
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(start = 16.dp, top = 12.dp, end = 16.dp, bottom = 18.dp + navBarBottom)
                ) {
                    Surface(
                        shape = RoundedCornerShape(24.dp),
                        color = MaterialTheme.colorScheme.surfaceContainerHigh,
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Column(
                            modifier = Modifier.padding(horizontal = 16.dp, vertical = 14.dp),
                            verticalArrangement = Arrangement.spacedBy(12.dp)
                        ) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Surface(
                                    shape = RoundedCornerShape(999.dp),
                                    color = MaterialTheme.colorScheme.secondaryContainer.copy(alpha = 0.85f),
                                    modifier = Modifier.clickable(onClick = onToggleMultilingual)
                                ) {
                                    Row(
                                        modifier = Modifier.padding(horizontal = 9.dp, vertical = 4.dp),
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(4.dp)
                                    ) {
                                        Icon(
                                            imageVector = if (state.isCloud) Icons.Rounded.CloudUpload else Icons.Rounded.Lock,
                                            contentDescription = null,
                                            tint = MaterialTheme.colorScheme.onSecondaryContainer,
                                            modifier = Modifier.size(12.dp)
                                        )
                                        val badgePrefix = if (state.isCloud) {
                                            state.providerLabel ?: "Cloud"
                                        } else {
                                            stringResource(R.string.voice_badge_local)
                                        }
                                        Text(
                                            text = "$badgePrefix · $langLabel",
                                            fontSize = 11.sp,
                                            fontWeight = FontWeight.SemiBold,
                                            color = MaterialTheme.colorScheme.onSecondaryContainer,
                                            maxLines = 1
                                        )
                                    }
                                }
                                if (state.phase == VoiceImePhase.LISTENING || state.phase == VoiceImePhase.PROCESSING) {
                                    Text(
                                        text = formatVoiceElapsed(state.elapsedSeconds),
                                        style = MaterialTheme.typography.labelLarge,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }
                                Spacer(modifier = Modifier.weight(1f))
                                TextButton(onClick = onSwitchKeyboard) {
                                    Icon(
                                        imageVector = Icons.Rounded.Keyboard,
                                        contentDescription = null,
                                        modifier = Modifier.size(16.dp)
                                    )
                                    Spacer(modifier = Modifier.width(6.dp))
                                    Text(stringResource(R.string.voice_ime_switch_keyboard))
                                }
                            }

                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(12.dp),
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                VoiceWaveform(
                                    rmsDb = state.rmsDb,
                                    isListening = state.phase == VoiceImePhase.LISTENING,
                                    allowAnimation = !prefs.incognitoMode || state.phase == VoiceImePhase.LISTENING
                                )
                                Text(
                                    text = state.status,
                                    style = MaterialTheme.typography.bodyMedium,
                                    fontWeight = FontWeight.Medium,
                                    color = if (state.phase == VoiceImePhase.ERROR) {
                                        MaterialTheme.colorScheme.error
                                    } else {
                                        MaterialTheme.colorScheme.onSurface
                                    },
                                    maxLines = 2,
                                    overflow = TextOverflow.Ellipsis,
                                    modifier = Modifier.weight(1f)
                                )
                            }

                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                if (state.phase == VoiceImePhase.LISTENING || state.phase == VoiceImePhase.PROCESSING) {
                                    FilledTonalIconButton(
                                        onClick = onCancelCapture,
                                        shape = CircleShape,
                                        modifier = Modifier.size(48.dp)
                                    ) {
                                        Icon(
                                            imageVector = Icons.Rounded.Close,
                                            contentDescription = stringResource(R.string.btn_cancel)
                                        )
                                    }
                                }
                                Button(
                                    onClick = onToggleCapture,
                                    enabled = !state.isProcessing,
                                    shape = RoundedCornerShape(999.dp),
                                    modifier = Modifier
                                        .weight(1f)
                                        .height(48.dp)
                                ) {
                                    when (state.phase) {
                                        VoiceImePhase.PROCESSING -> {
                                            CircularProgressIndicator(
                                                modifier = Modifier.size(18.dp),
                                                strokeWidth = 2.dp,
                                                color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.7f)
                                            )
                                            Spacer(modifier = Modifier.width(8.dp))
                                            Text(stringResource(R.string.voice_service_processing))
                                        }
                                        VoiceImePhase.LISTENING -> {
                                            Icon(
                                                imageVector = Icons.Rounded.Stop,
                                                contentDescription = null,
                                                modifier = Modifier.size(18.dp)
                                            )
                                            Spacer(modifier = Modifier.width(8.dp))
                                            Text(stringResource(voiceImeMicLabelRes(true)))
                                        }
                                        else -> {
                                            Icon(
                                                imageVector = Icons.Rounded.Mic,
                                                contentDescription = null,
                                                modifier = Modifier.size(18.dp)
                                            )
                                            Spacer(modifier = Modifier.width(8.dp))
                                            Text(stringResource(voiceImeMicLabelRes(false)))
                                        }
                                    }
                                }
                                IconButton(onClick = onBackspace, modifier = Modifier.size(44.dp)) {
                                    Icon(
                                        imageVector = Icons.AutoMirrored.Rounded.Backspace,
                                        contentDescription = stringResource(R.string.cd_delete),
                                        tint = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }
                                IconButton(onClick = onOpenSettings, modifier = Modifier.size(44.dp)) {
                                    Icon(
                                        imageVector = Icons.Rounded.Settings,
                                        contentDescription = stringResource(R.string.settings_title),
                                        tint = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}
