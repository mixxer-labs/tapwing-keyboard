// SPDX-License-Identifier: MIT

package com.tapwing.keyboard.ai

import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.ServiceConnection
import android.os.DeadObjectException
import android.os.IBinder
import android.os.RemoteException
import android.util.Log
import com.tapwing.keyboard.util.runCatchingCancellable
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import java.io.Closeable
import kotlin.math.pow

/**
 * Connection lifecycle states for [IsolatedAiClient].
 */
/**
 * Fault-isolated IPC client for [IAiInferenceService] running in the `:ai` process.
 *
 * Guarantees:
 * - Never warms models eagerly on construction or bind; callers explicitly request [warmModel]
 *   or an inference call.
 * - If the `:ai` process dies (`onBindingDied` or [DeadObjectException]), the caller never
 *   receives an exception; calls return [IsolatedAiOutcome.Fallback] with
 *   [IsolatedAiFallbackReason.PROCESS_DIED] so the IME stays alive and falls back immediately.
 * - Reconnect attempts use bounded exponential backoff ([IsolatedAiBackoffPolicy]) and stop
 *   in [IsolatedAiConnectionState.DEGRADED] instead of retrying forever.
 * - Failure counters reset only after a successful remote call, preventing connect-then-crash
 *   loops from bypassing the retry bound.
 * - Never logs crashes, stack traces, audio, text, or vocabulary.
 */
class IsolatedAiClient(
    internal val connector: IsolatedAiServiceConnector,
    internal val scope: CoroutineScope,
    internal val backoffPolicy: IsolatedAiBackoffPolicy = IsolatedAiBackoffPolicy(),
    internal val bindTimeoutMs: Long = DEFAULT_BIND_TIMEOUT_MS,
    private val ioDispatcher: CoroutineDispatcher = Dispatchers.IO,
    internal val onDiagnostic: (String) -> Unit = { event -> Log.w(TAG, event) }
) : Closeable {

    init {
        require(bindTimeoutMs > 0L) { "bindTimeoutMs must be > 0" }
    }

    internal val lock = Any()
    internal val _connectionState = MutableStateFlow(IsolatedAiConnectionState.DISCONNECTED)
    val connectionState: StateFlow<IsolatedAiConnectionState> = _connectionState.asStateFlow()

    private var activeService: IAiInferenceService? = null
    internal var activeGeneration: Long = 0L
    private var pendingBind: CompletableDeferred<IAiInferenceService?>? = null
    internal var reconnectJob: Job? = null
    internal var consecutiveFailures: Int = 0
    private var isBound: Boolean = false
    internal var explicitlyClosed: Boolean = false

    /**
     * Checks binder liveness without throwing or forcing a model load.
     * Does not auto-bind when disconnected.
     */
    suspend fun ping(): Boolean {
        val snapshot = synchronized(lock) {
            val svc = activeService ?: return false
            activeGeneration to svc
        }
        return invokeRemote(snapshot.first, snapshot.second) { it.ping() }
            .getOrElse { false }
    }

    /**
     * Explicitly loads a catalog model in `:ai` (for example on microphone press).
     */
    suspend fun warmModel(
        modelId: String,
        modelPath: String,
        languageCode: String? = null,
        hotwords: Set<String> = emptySet()
    ): IsolatedAiOutcome<Boolean> {
        val hotwordArray = hotwords.toTypedArray()
        return executeCall { service ->
            service.warmModel(modelId, modelPath, languageCode, hotwordArray)
        }
    }

    /**
     * Transcribes a local WAV file with Sherpa-ONNX or Whisper in the `:ai` process.
     */
    suspend fun transcribeWav(
        wavPath: String,
        modelId: String,
        modelPath: String,
        languageCode: String? = null,
        initialPrompt: String? = null,
        translateToEnglish: Boolean = false,
        hotwords: Set<String> = emptySet()
    ): IsolatedAiOutcome<String> {
        val hotwordArray = hotwords.toTypedArray()
        return executeCall { service ->
            service.transcribeWav(
                wavPath,
                modelId,
                modelPath,
                languageCode,
                initialPrompt,
                translateToEnglish,
                hotwordArray
            )
        }
    }

    /**
     * Transcribes a local WAV file with an on-device Audio-LLM in the `:ai` process.
     * Privacy-gated inputs ([customVocabulary], [cursorContext]) must already be filtered by the caller.
     */
    suspend fun transcribeAudioLlm(
        wavPath: String,
        modelId: String,
        modelPath: String,
        voiceModeName: String,
        languageCode: String? = null,
        multilingualLanguages: List<String> = emptyList(),
        customVocabulary: Set<String> = emptySet(),
        dialectProfileName: String,
        cursorContext: String = ""
    ): IsolatedAiOutcome<String> {
        val multiLangArray = multilingualLanguages.toTypedArray()
        val vocabArray = customVocabulary.toTypedArray()
        return executeCall { service ->
            service.transcribeAudioLlm(
                wavPath,
                modelId,
                modelPath,
                voiceModeName,
                languageCode,
                multiLangArray,
                vocabArray,
                dialectProfileName,
                cursorContext
            )
        }
    }

    /**
     * Runs a local GGUF LLM writing or cleanup action in the `:ai` process.
     * Privacy-gated inputs ([customVocabulary]) must already be filtered by the caller.
     */
    suspend fun processText(
        text: String,
        actionName: String,
        locale: String,
        modelId: String,
        modelPath: String,
        customCleanupPrompt: String = "",
        useSystemLanguageForCleanup: Boolean = false,
        customVocabulary: Set<String> = emptySet(),
        autoBulletLists: Boolean = false,
        dialectProfileName: String,
        voiceModeName: String,
        fieldCategoryName: String
    ): IsolatedAiOutcome<String> {
        val vocabArray = customVocabulary.toTypedArray()
        return executeCall { service ->
            service.processText(
                text,
                actionName,
                locale,
                modelId,
                modelPath,
                customCleanupPrompt,
                useSystemLanguageForCleanup,
                vocabArray,
                autoBulletLists,
                dialectProfileName,
                voiceModeName,
                fieldCategoryName
            )
        }
    }

    /** Starts a real-time streaming Sherpa-ONNX session in the `:ai` process. */
    suspend fun startOnlineStream(
        sessionId: Long,
        modelId: String,
        modelPath: String
    ): IsolatedAiOutcome<Boolean> = executeCall { service ->
        service.startOnlineStream(sessionId, modelId, modelPath)
    }

    /** Feeds LE 16-bit mono 16 kHz PCM bytes to an active streaming session in `:ai`. */
    suspend fun feedOnlineAudio(
        sessionId: Long,
        pcm16Bytes: ByteArray,
        lengthBytes: Int
    ): IsolatedAiOutcome<String> = executeCall { service ->
        service.feedOnlineAudio(sessionId, pcm16Bytes, lengthBytes)
    }

    /** Finishes an active streaming session in `:ai` and returns the drained transcript. */
    suspend fun finishOnlineStream(sessionId: Long): IsolatedAiOutcome<String> = executeCall { service ->
        service.finishOnlineStream(sessionId)
    }

    /** Requests non-blocking cancellation of an active streaming session if connected. */
    fun cancelOnlineStream(sessionId: Long) {
        val snapshot = synchronized(lock) {
            val svc = activeService ?: return
            activeGeneration to svc
        }
        try {
            snapshot.second.cancelOnlineStream(sessionId)
        } catch (_: DeadObjectException) {
            handleProcessDeath(snapshot.first, "isolated_ai_dead_on_cancel_stream")
        } catch (_: RemoteException) {
            emitDiagnostic("isolated_ai_remote_error_on_cancel_stream")
        } catch (_: Throwable) {
            emitDiagnostic("isolated_ai_error_on_cancel_stream")
        }
    }

    /**
     * Requests non-blocking unload of a single model if currently connected.
     * Never binds or wakes the `:ai` process when disconnected.
     */
    fun unloadModel(modelPathOrId: String) {
        val snapshot = synchronized(lock) {
            val svc = activeService ?: return
            activeGeneration to svc
        }
        try {
            snapshot.second.unloadModel(modelPathOrId)
        } catch (_: DeadObjectException) {
            handleProcessDeath(snapshot.first, "isolated_ai_dead_on_unload_model")
        } catch (_: RemoteException) {
            emitDiagnostic("isolated_ai_remote_error_on_unload_model")
        } catch (_: Throwable) {
            emitDiagnostic("isolated_ai_error_on_unload_model")
        }
    }

    /**
     * Requests immediate non-blocking unload of all native engines if currently connected.
     * Never binds or wakes the `:ai` process when disconnected.
     */
    fun unloadAll() {
        val snapshot = synchronized(lock) {
            val svc = activeService ?: return
            activeGeneration to svc
        }
        try {
            snapshot.second.unloadAll()
        } catch (_: DeadObjectException) {
            handleProcessDeath(snapshot.first, "isolated_ai_dead_on_unload_all")
        } catch (_: RemoteException) {
            emitDiagnostic("isolated_ai_remote_error_on_unload_all")
        } catch (_: Throwable) {
            emitDiagnostic("isolated_ai_error_on_unload_all")
        }
    }

    /**
     * Explicitly resets backoff state and attempts to bind again (e.g. after entering [DEGRADED]).
     */
    suspend fun resetAndConnect(): IsolatedAiOutcome<Unit> {
        synchronized(lock) {
            if (explicitlyClosed) {
                return IsolatedAiOutcome.Fallback(
                    IsolatedAiFallbackReason.SERVICE_UNAVAILABLE,
                    "Client is closed"
                )
            }
            if (activeService != null && _connectionState.value == IsolatedAiConnectionState.CONNECTED) {
                return IsolatedAiOutcome.Success(Unit)
            }
            reconnectJob?.cancel()
            reconnectJob = null
            consecutiveFailures = 0
            if (_connectionState.value == IsolatedAiConnectionState.DEGRADED ||
                _connectionState.value == IsolatedAiConnectionState.RECONNECTING
            ) {
                _connectionState.value = IsolatedAiConnectionState.DISCONNECTED
            }
        }
        return when (val bound = ensureConnected()) {
            is IsolatedAiOutcome.Success -> IsolatedAiOutcome.Success(Unit)
            is IsolatedAiOutcome.Fallback -> bound
        }
    }

    /**
     * Requests best-effort unload, cancels pending reconnects, and unbinds the `:ai` service.
     * The client remains reusable for subsequent explicit requests.
     */
    fun disconnect() {
        var serviceToUnload: IAiInferenceService?
        var shouldUnbind: Boolean
        var jobToCancel: Job?
        var deferredToCancel: CompletableDeferred<IAiInferenceService?>?
        synchronized(lock) {
            serviceToUnload = activeService
            activeService = null
            activeGeneration++
            shouldUnbind = isBound
            isBound = false
            jobToCancel = reconnectJob
            reconnectJob = null
            deferredToCancel = pendingBind
            pendingBind = null
            consecutiveFailures = 0
            _connectionState.value = IsolatedAiConnectionState.DISCONNECTED
        }
        jobToCancel?.cancel()
        deferredToCancel?.complete(null)
        serviceToUnload?.let { service ->
            try {
                service.unloadAll()
            } catch (_: Throwable) {
                // Best-effort cleanup on disconnect; never throw into caller.
            }
        }
        if (shouldUnbind) {
            safeUnbind()
        }
    }

    override fun close() {
        synchronized(lock) {
            explicitlyClosed = true
        }
        disconnect()
    }

    private suspend fun <T> executeCall(
        block: (IAiInferenceService) -> T
    ): IsolatedAiOutcome<T> {
        val conn = ensureConnected()
        val (generation, service) = when (conn) {
            is IsolatedAiOutcome.Success -> conn.value
            is IsolatedAiOutcome.Fallback -> return conn
        }
        return invokeRemote(generation, service, block)
    }

    private suspend fun <T> invokeRemote(
        generation: Long,
        service: IAiInferenceService,
        block: (IAiInferenceService) -> T
    ): IsolatedAiOutcome<T> = withContext(ioDispatcher) {
        val result = runCatchingCancellable { block(service) }
        result.fold(
            onSuccess = { value ->
                synchronized(lock) {
                    if (generation == activeGeneration) {
                        consecutiveFailures = 0
                    }
                }
                IsolatedAiOutcome.Success(value)
            },
            onFailure = { error ->
                when (error) {
                    is DeadObjectException -> {
                        handleProcessDeath(generation, "isolated_ai_dead_object")
                        IsolatedAiOutcome.Fallback(
                            IsolatedAiFallbackReason.PROCESS_DIED,
                            "Isolated AI process terminated"
                        )
                    }

                    is RemoteException -> {
                        emitDiagnostic("isolated_ai_remote_exception")
                        IsolatedAiOutcome.Fallback(
                            IsolatedAiFallbackReason.REMOTE_ERROR,
                            error.message.orEmpty()
                        )
                    }

                    else -> {
                        emitDiagnostic("isolated_ai_inference_error")
                        IsolatedAiOutcome.Fallback(
                            IsolatedAiFallbackReason.INFERENCE_ERROR,
                            error.message.orEmpty()
                        )
                    }
                }
            }
        )
    }

    private suspend fun ensureConnected(): IsolatedAiOutcome<Pair<Long, IAiInferenceService>> {
        val deferredToAwait: CompletableDeferred<IAiInferenceService?>
        val expectedGeneration: Long
        var startedBind = false

        synchronized(lock) {
            if (explicitlyClosed) {
                return IsolatedAiOutcome.Fallback(
                    IsolatedAiFallbackReason.SERVICE_UNAVAILABLE,
                    "Client is closed"
                )
            }
            val current = activeService
            if (current != null && _connectionState.value == IsolatedAiConnectionState.CONNECTED) {
                return IsolatedAiOutcome.Success(activeGeneration to current)
            }
            when (_connectionState.value) {
                IsolatedAiConnectionState.RECONNECTING -> {
                    return IsolatedAiOutcome.Fallback(
                        IsolatedAiFallbackReason.PROCESS_DIED,
                        "Isolated AI process is reconnecting"
                    )
                }

                IsolatedAiConnectionState.DEGRADED -> {
                    return IsolatedAiOutcome.Fallback(
                        IsolatedAiFallbackReason.SERVICE_UNAVAILABLE,
                        "Isolated AI reconnect limit reached"
                    )
                }

                IsolatedAiConnectionState.BINDING -> {
                    val existing = pendingBind
                    if (existing != null) {
                        deferredToAwait = existing
                        expectedGeneration = activeGeneration
                    } else {
                        val started = prepareBindLocked(IsolatedAiConnectionState.BINDING)
                        deferredToAwait = started.second
                        expectedGeneration = started.first
                        startedBind = true
                    }
                }

                IsolatedAiConnectionState.DISCONNECTED,
                IsolatedAiConnectionState.CONNECTED -> {
                    val started = prepareBindLocked(IsolatedAiConnectionState.BINDING)
                    deferredToAwait = started.second
                    expectedGeneration = started.first
                    startedBind = true
                }
            }
        }

        if (startedBind) {
            val accepted = try {
                connector.bind(createCallbacks(expectedGeneration))
            } catch (_: Throwable) {
                false
            }
            if (!accepted) {
                handleBindFailure(expectedGeneration, "isolated_ai_bind_rejected")
                return IsolatedAiOutcome.Fallback(
                    IsolatedAiFallbackReason.SERVICE_UNAVAILABLE,
                    "Could not bind isolated AI service"
                )
            }
        }

        val boundService = withTimeoutOrNull(bindTimeoutMs) {
            deferredToAwait.await()
        }
        if (boundService == null) {
            val reason = synchronized(lock) {
                if (expectedGeneration == activeGeneration && pendingBind === deferredToAwait) {
                    IsolatedAiFallbackReason.SERVICE_UNAVAILABLE
                } else {
                    IsolatedAiFallbackReason.PROCESS_DIED
                }
            }
            if (startedBind) {
                handleBindFailure(expectedGeneration, "isolated_ai_bind_timeout")
            }
            return IsolatedAiOutcome.Fallback(reason, "Timed out binding isolated AI service")
        }

        return IsolatedAiOutcome.Success(expectedGeneration to boundService)
    }

    internal fun prepareBindLocked(
        nextState: IsolatedAiConnectionState
    ): Pair<Long, CompletableDeferred<IAiInferenceService?>> {
        val gen = ++activeGeneration
        val deferred = CompletableDeferred<IAiInferenceService?>()
        pendingBind?.complete(null)
        pendingBind = deferred
        activeService = null
        isBound = true
        _connectionState.value = nextState
        return gen to deferred
    }

    internal fun createCallbacks(generation: Long): IsolatedAiBinderCallbacks =
        object : IsolatedAiBinderCallbacks {
            override fun onConnected(service: IAiInferenceService) {
                var shouldUnbindLate = false
                var deferredToComplete: CompletableDeferred<IAiInferenceService?>? = null
                synchronized(lock) {
                    if (generation == activeGeneration) {
                        deferredToComplete = pendingBind
                        pendingBind = null
                        if (explicitlyClosed) {
                            shouldUnbindLate = isBound
                            isBound = false
                        } else {
                            activeService = service
                            _connectionState.value = IsolatedAiConnectionState.CONNECTED
                            reconnectJob?.cancel()
                            reconnectJob = null
                        }
                    }
                }
                deferredToComplete?.complete(if (shouldUnbindLate) null else service)
                if (shouldUnbindLate) {
                    safeUnbind()
                }
            }

            override fun onDisconnected() {
                handleProcessDeath(generation, "isolated_ai_service_disconnected")
            }

            override fun onBindingDied() {
                handleProcessDeath(generation, "isolated_ai_binding_died")
            }

            override fun onNullBinding() {
                val shouldUnbind: Boolean
                val deferredToFail: CompletableDeferred<IAiInferenceService?>?
                synchronized(lock) {
                    if (explicitlyClosed || generation != activeGeneration) return
                    activeGeneration++
                    activeService = null
                    shouldUnbind = isBound
                    isBound = false
                    deferredToFail = pendingBind
                    pendingBind = null
                    reconnectJob?.cancel()
                    reconnectJob = null
                    _connectionState.value = IsolatedAiConnectionState.DEGRADED
                }
                deferredToFail?.complete(null)
                if (shouldUnbind) safeUnbind()
                emitDiagnostic("isolated_ai_null_binding")
            }
        }

    private fun handleProcessDeath(generation: Long, diagnosticEvent: String) =
        failConnection(generation, diagnosticEvent)

    internal fun handleBindFailure(generation: Long, diagnosticEvent: String) =
        failConnection(generation, diagnosticEvent)

    private fun failConnection(generation: Long, diagnosticEvent: String) {
        val shouldUnbind: Boolean
        val deferredToFail: CompletableDeferred<IAiInferenceService?>?
        val scheduledDelayMs: Long?

        synchronized(lock) {
            if (explicitlyClosed || generation != activeGeneration) return
            activeGeneration++
            activeService = null
            shouldUnbind = isBound
            isBound = false
            deferredToFail = pendingBind
            pendingBind = null
            scheduledDelayMs = scheduleReconnectLocked()
        }

        deferredToFail?.complete(null)
        if (shouldUnbind) {
            safeUnbind()
        }
        emitDiagnostic(diagnosticEvent)
        if (scheduledDelayMs == null) {
            emitDiagnostic("isolated_ai_reconnect_exhausted")
        }
    }

    companion object {
        private const val TAG = "TapwingAI"
        const val DEFAULT_BIND_TIMEOUT_MS = 2_000L

        fun create(
            context: Context,
            scope: CoroutineScope,
            backoffPolicy: IsolatedAiBackoffPolicy = IsolatedAiBackoffPolicy(),
            bindTimeoutMs: Long = DEFAULT_BIND_TIMEOUT_MS
        ): IsolatedAiClient = IsolatedAiClient(
            connector = AndroidIsolatedAiServiceConnector(context.applicationContext),
            scope = scope,
            backoffPolicy = backoffPolicy,
            bindTimeoutMs = bindTimeoutMs
        )
    }
}
