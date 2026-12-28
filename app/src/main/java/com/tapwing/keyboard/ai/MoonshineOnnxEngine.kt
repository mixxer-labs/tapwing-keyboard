// SPDX-License-Identifier: GPL-3.0-or-later

package com.tapwing.keyboard.ai

import android.util.Log
import com.k2fsa.sherpa.onnx.FeatureConfig
import com.k2fsa.sherpa.onnx.OfflineModelConfig
import com.k2fsa.sherpa.onnx.OfflineMoonshineModelConfig
import com.k2fsa.sherpa.onnx.OfflineRecognizer
import com.k2fsa.sherpa.onnx.OfflineRecognizerConfig
import com.k2fsa.sherpa.onnx.VersionInfo
import com.tapwing.keyboard.util.runCatchingCancellable
import com.tapwing.keyboard.voice.AudioSignalProcessor
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.Closeable
import java.io.File
import java.util.concurrent.atomic.AtomicInteger
import kotlin.math.abs

/**
 * On-device Moonshine ASR engine reusing Sherpa-ONNX's statically linked ONNX Runtime
 * (`sherpa-onnx-static-link-onnxruntime:2.0.3`, embedded ORT `1.28.2`, zero extra `.so` libraries).
 *
 * ## ORT & Layout Compatibility Note (verified against `sherpa-onnx` 2.0.3 AAR)
 * - `libsherpa-onnx-jni.so` compiles in ORT flatbuffer loading (`LoadFromOrtFormat`) and reports
 *   the linked ORT version via [VersionInfo.onnxruntimeVersion].
 * - However, `sherpa-onnx` 2.0.3 does **not** expose raw `ai.onnxruntime.*` Java/JNI session APIs
 *   and provides **only** [OfflineMoonshineModelConfig] (no `OnlineMoonshineModelConfig`).
 * - Sherpa's Moonshine v2 native implementation (`offline-moonshine-model-v2.cc`) requires the
 *   **2-graph** layout (`encoder` + `merged_decoder` + `tokens.txt`, `decodingMethod = "greedy_search"`).
 * - Official `moonshine-ai/moonshine-voice-assets` (`quantized_26_11_07`) packs pinned in
 *   [LocalModelCatalog.moonshineModels] use the **5-graph** incremental streaming `.ort` layout
 *   (`frontend.model.ort`, `frontend.weights.ort`, `encoder.ort`, `adapter.ort`, `cross_kv.ort`,
 *   `decoder_kv.ort`, `streaming_config.json`, `tokenizer.bin`). Those packs are explicitly reported
 *   as [MoonshineCompatibility.Unsupported] until either a 5-graph ORT runner is added or models
 *   are supplied in Sherpa's 2-graph layout.
 * - Sliding-window streaming here bounds audio to [MoonshineWindowConfig.maxWindowMs] (no 30 s
 *   zero-padding), but re-decodes the bounded window via the offline recognizer interface rather
 *   than incremental KV-cache reuse; true 50–107 ms incremental end-of-speech latency requires the
 *   5-graph runner.
 *
 * ## Lifecycle & Privacy
 * - Strictly lazy loading: warms only on explicit [loadModel] / [warmModel] (e.g. microphone press),
 *   never from `TapwingInputMethodService`.
 * - Immediate unload via [unload] / [unloadAll] / [close] (also triggered automatically by
 *   [SherpaOnnxEngine.unloadAll] on `ACTION_SCREEN_OFF` and `ON_STOP`).
 * - Every file in [LocalModelCatalog.MoonshineModelSpec.files] is verified with
 *   [DownloadIntegrityVerifier] before native loading. Zero network calls, zero telemetry.
 */
object MoonshineOnnxEngine : Closeable {

    const val SAMPLE_RATE: Int = 16_000
    internal const val IDLE_UNLOAD_MS: Long = 45_000L
    internal const val TAG = "TapwingMoonshine"

    private val defaultWatchdogScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    private val defaultEngine = MoonshineEngineInstance(
        adapter = SherpaMoonshineRuntimeAdapter,
        watchdogScope = defaultWatchdogScope,
        idleUnloadMs = IDLE_UNLOAD_MS,
        onEvictOtherSlots = {
            SherpaOnnxEngine.unloadSherpaSlotsBlocking()
            if (!NativeModelMemoryGuard.canCoexistLightSpeechAndLlm()) {
                LocalLlmEngine.unloadAllBlocking()
            }
            LocalInferenceEngine.unloadWhisperBlocking()
            LocalAudioLlmEngine.unloadAllBlocking()
        }
    )

    val loadedModelId: String?
        get() = defaultEngine.loadedModelId

    val activeSessionCount: Int
        get() = defaultEngine.activeSessionCount

    fun runtimeInfo(): MoonshineRuntimeInfo = defaultEngine.runtimeInfo()

    fun checkCompatibility(
        spec: LocalModelCatalog.MoonshineModelSpec,
        runtimeInfo: MoonshineRuntimeInfo = defaultEngine.runtimeInfo()
    ): MoonshineCompatibility = assessCompatibility(spec, runtimeInfo)

    fun verifyModelFiles(
        spec: LocalModelCatalog.MoonshineModelSpec,
        modelDir: File
    ): Result<Unit> = verifyPinnedFiles(spec, modelDir)

    suspend fun loadModel(
        spec: LocalModelCatalog.MoonshineModelSpec,
        modelDir: File
    ): Result<Unit> = defaultEngine.loadModel(spec, modelDir)

    suspend fun warmModel(
        spec: LocalModelCatalog.MoonshineModelSpec,
        modelDir: File
    ): Result<Unit> = loadModel(spec, modelDir)

    suspend fun transcribeWav(
        wavPath: String,
        spec: LocalModelCatalog.MoonshineModelSpec,
        modelDir: File
    ): Result<String> = defaultEngine.transcribeWav(wavPath, spec, modelDir)

    suspend fun createStreamingSession(
        scope: CoroutineScope,
        spec: LocalModelCatalog.MoonshineModelSpec,
        modelDir: File,
        windowConfig: MoonshineWindowConfig = MoonshineWindowConfig(),
        onPreview: (String) -> Unit
    ): Result<MoonshineStreamingSession> =
        defaultEngine.createStreamingSession(scope, spec, modelDir, windowConfig, onPreview)

    fun unloadIfModel(modelId: String) {
        defaultEngine.unloadIfModel(modelId)
    }

    suspend fun unloadIfModelBlocking(modelId: String) {
        defaultEngine.unloadIfModelBlocking(modelId)
    }

    fun unload() {
        defaultEngine.unloadAll()
    }

    fun unloadAll() {
        defaultEngine.unloadAll()
    }

    suspend fun unloadAllBlocking() {
        defaultEngine.unloadAllBlocking()
    }

    override fun close() {
        unloadAll()
    }

    /**
     * Model layout classification distinguishing Sherpa-ONNX 2.0.3's 2-graph offline Moonshine v2
     * format from `moonshine-ai/moonshine-voice-assets`' 5-graph incremental streaming `.ort` layout.
     */
    enum class MoonshineModelLayout {
        SHERPA_V2_MERGED_GRAPH,
        MOONSHINE_VOICE_FIVE_GRAPH_ORT,
        UNSUPPORTED
    }

    data class MoonshineRuntimeInfo(
        val sherpaVersion: String,
        val onnxRuntimeVersion: String,
        val hasDirectOrtJavaApi: Boolean = false,
        val hasOrtFlatbufferLoader: Boolean = true,
        val supportsTwoGraphSherpaMoonshineV2: Boolean = true,
        val supportsFiveGraphMoonshineVoiceAssets: Boolean = false
    )

    sealed class MoonshineCompatibility {
        data class Supported(
            val layout: MoonshineModelLayout,
            val encoderFile: String,
            val mergedDecoderFile: String,
            val tokensFile: String,
            val ortVersion: String
        ) : MoonshineCompatibility()

        data class Unsupported(
            val layout: MoonshineModelLayout,
            val reason: String,
            val ortVersion: String
        ) : MoonshineCompatibility()
    }

    data class MoonshineWindowConfig(
        val sampleRate: Int = SAMPLE_RATE,
        val maxWindowMs: Int = 6_000,
        val stepMs: Int = 500,
        val minSpeechMs: Int = 200,
        val endOfSpeechTailMs: Int = 120
    ) {
        init {
            require(sampleRate > 0) { "sampleRate must be positive" }
            require(maxWindowMs > 0) { "maxWindowMs must be positive" }
            require(stepMs > 0) { "stepMs must be positive" }
            require(minSpeechMs >= 0) { "minSpeechMs must be non-negative" }
            require(endOfSpeechTailMs >= 0) { "endOfSpeechTailMs must be non-negative" }
        }

        val maxWindowSamples: Int
            get() = (sampleRate.toLong() * maxWindowMs / 1000L).toInt().coerceAtLeast(1)

        val stepSamples: Int
            get() = (sampleRate.toLong() * stepMs / 1000L).toInt().coerceAtLeast(1)

        val minSpeechSamples: Int
            get() = (sampleRate.toLong() * minSpeechMs / 1000L).toInt().coerceAtLeast(0)

        val endOfSpeechTailSamples: Int
            get() = (sampleRate.toLong() * endOfSpeechTailMs / 1000L).toInt().coerceAtLeast(0)
    }

    interface MoonshineRecognizerHandle {
        fun decode(samples: FloatArray, sampleRate: Int): String
        fun release()
    }

    interface MoonshineRuntimeAdapter {
        fun runtimeInfo(): MoonshineRuntimeInfo
        fun load(
            spec: LocalModelCatalog.MoonshineModelSpec,
            modelDir: File,
            compatibility: MoonshineCompatibility.Supported,
            threads: Int
        ): MoonshineRecognizerHandle
    }

    internal fun assessCompatibility(
        spec: LocalModelCatalog.MoonshineModelSpec,
        runtimeInfo: MoonshineRuntimeInfo
    ): MoonshineCompatibility = assessCompatibilityImpl(spec, runtimeInfo)

    internal fun verifyPinnedFiles(
        spec: LocalModelCatalog.MoonshineModelSpec,
        modelDir: File
    ): Result<Unit> = verifyPinnedFilesImpl(spec, modelDir)

    internal typealias SlidingWindowPcmBuffer = MoonshineSlidingWindowPcmBuffer

    /**
     * Isolated, unit-testable engine instance managing one Moonshine slot via [NativeEngineSlotController].
     */
    internal class MoonshineEngineInstance(
        private val adapter: MoonshineRuntimeAdapter,
        private val watchdogScope: CoroutineScope,
        idleUnloadMs: Long = IDLE_UNLOAD_MS,
        private val onEvictOtherSlots: suspend () -> Unit = {}
    ) {
        private val activeSessions = AtomicInteger(0)

        @Volatile
        private var recognizerHandle: MoonshineRecognizerHandle? = null

        private val slotController: NativeEngineSlotController = NativeEngineSlotController(
            slot = NativeModelSlot.SHERPA_ONLINE,
            idleUnloadMs = idleUnloadMs,
            watchdogScope = watchdogScope,
            canReleaseNow = { activeSessions.get() <= 0 },
            onReleaseNative = {
                val current = recognizerHandle
                recognizerHandle = null
                if (current != null) {
                    try {
                        current.release()
                    } catch (ex: Exception) {
                        Log.w(TAG, "Failed to release Moonshine recognizer", ex)
                    }
                }
            },
            onEvictOtherSlots = { onEvictOtherSlots() }
        )

        val loadedModelId: String?
            get() = slotController.loadedModelId

        val activeSessionCount: Int
            get() = activeSessions.get()

        fun runtimeInfo(): MoonshineRuntimeInfo = adapter.runtimeInfo()

        suspend fun loadModel(
            spec: LocalModelCatalog.MoonshineModelSpec,
            modelDir: File
        ): Result<Unit> = withContext(Dispatchers.Default) {
            runCatchingCancellable {
                val compatibility = validateAndVerify(spec, modelDir)
                slotController.withLoadedModel(
                    modelId = spec.id,
                    loadNative = { loadLocked(spec, modelDir, compatibility) },
                    block = {}
                )
            }
        }

        suspend fun transcribeWav(
            wavPath: String,
            spec: LocalModelCatalog.MoonshineModelSpec,
            modelDir: File
        ): Result<String> = withContext(Dispatchers.Default) {
            runCatchingCancellable {
                val compatibility = validateAndVerify(spec, modelDir)
                val parsed = AudioSignalProcessor.readWavToNormalizedFloats(File(wavPath))
                if (parsed.samples.isEmpty()) return@runCatchingCancellable ""
                val text = slotController.withLoadedModel(
                    modelId = spec.id,
                    loadNative = { loadLocked(spec, modelDir, compatibility) },
                    block = {
                        val handle = recognizerHandle ?: error("Moonshine recognizer not loaded")
                        handle.decode(parsed.samples, parsed.sampleRate)
                    }
                )
                SherpaOnnxEngine.cleanTranscript(text)
            }
        }

        suspend fun createStreamingSession(
            scope: CoroutineScope,
            spec: LocalModelCatalog.MoonshineModelSpec,
            modelDir: File,
            windowConfig: MoonshineWindowConfig = MoonshineWindowConfig(),
            onPreview: (String) -> Unit
        ): Result<MoonshineStreamingSession> = withContext(Dispatchers.Default) {
            runCatchingCancellable {
                val compatibility = validateAndVerify(spec, modelDir)
                slotController.withLoadedModel(
                    modelId = spec.id,
                    loadNative = { loadLocked(spec, modelDir, compatibility) },
                    block = {
                        val handle = recognizerHandle ?: error("Moonshine recognizer not loaded")
                        activeSessions.incrementAndGet()
                        MoonshineStreamingSession(
                            scope = scope,
                            engine = this@MoonshineEngineInstance,
                            handle = handle,
                            windowConfig = windowConfig,
                            onPreview = onPreview
                        )
                    }
                )
            }
        }

        internal fun currentHandle(): MoonshineRecognizerHandle? = recognizerHandle

        internal suspend fun <T> withSlotLock(block: () -> T): T = slotController.withSlotLock(block)

        internal fun onSessionReleased(): Boolean {
            return if (activeSessions.decrementAndGet() <= 0) {
                activeSessions.set(0)
                true
            } else {
                false
            }
        }

        internal fun finalizeIdleSlot() {
            slotController.completeDeferredUnloadIfIdle()
            if (slotController.loadedModelId != null && activeSessions.get() <= 0) {
                slotController.scheduleIdleUnload()
            }
        }

        internal fun launchCleanup(block: suspend () -> Unit) {
            watchdogScope.launch {
                runCatchingCancellable { block() }
            }
        }

        fun unloadIfModel(modelId: String) {
            slotController.unloadIfModelNonBlocking(modelId)
        }

        suspend fun unloadIfModelBlocking(modelId: String) {
            slotController.unloadIfModelBlocking(modelId)
        }

        fun unloadAll() {
            slotController.unloadAllNonBlocking()
        }

        suspend fun unloadAllBlocking() {
            slotController.unloadAllBlocking()
        }

        private fun validateAndVerify(
            spec: LocalModelCatalog.MoonshineModelSpec,
            modelDir: File
        ): MoonshineCompatibility.Supported {
            val compatibility = when (val result = assessCompatibility(spec, adapter.runtimeInfo())) {
                is MoonshineCompatibility.Supported -> result
                is MoonshineCompatibility.Unsupported -> throw UnsupportedOperationException(result.reason)
            }
            verifyPinnedFiles(spec, modelDir).getOrThrow()
            return compatibility
        }

        private fun loadLocked(
            spec: LocalModelCatalog.MoonshineModelSpec,
            modelDir: File,
            compatibility: MoonshineCompatibility.Supported
        ) {
            val threads = SherpaOnnxEngine.optimalThreads()
            val handle = adapter.load(spec, modelDir, compatibility, threads)
            recognizerHandle = handle
            Log.i(TAG, "Loaded Moonshine model ${spec.id} (${compatibility.layout}, ORT=${compatibility.ortVersion}, threads=$threads)")
        }
    }

    /**
     * Sliding-window streaming session for Moonshine ASR.
     * Ensures deterministic single-release cleanup on both [finish] and [cancel].
     */
    class MoonshineStreamingSession internal constructor(
        scope: CoroutineScope,
        private val engine: MoonshineEngineInstance,
        private val handle: MoonshineRecognizerHandle,
        private val windowConfig: MoonshineWindowConfig,
        private val onPreview: (String) -> Unit
    ) : Closeable {
        private val pcmQueue = Channel<FloatArray>(capacity = 96)
        private val windowBuffer = SlidingWindowPcmBuffer(windowConfig)

        @Volatile
        private var currentGain: Float = 1.0f

        @Volatile
        private var cancelled: Boolean = false

        @Volatile
        private var released: Boolean = false

        @Volatile
        private var lastEmitted: String = ""

        private val worker: Job = scope.launch(Dispatchers.Default) {
            try {
                for (chunk in pcmQueue) {
                    if (cancelled) break
                    engine.withSlotLock {
                        if (cancelled || released || engine.currentHandle() !== handle) return@withSlotLock
                        windowBuffer.append(chunk)
                        if (windowBuffer.shouldDecodePreview()) {
                            val snapshot = windowBuffer.snapshot()
                            if (snapshot.isNotEmpty()) {
                                val text = SherpaOnnxEngine.cleanTranscript(
                                    handle.decode(snapshot, windowConfig.sampleRate)
                                )
                                if (text.isNotEmpty() && text != lastEmitted) {
                                    lastEmitted = text
                                    onPreview(text)
                                }
                            }
                        }
                    }
                }
            } catch (_: CancellationException) {
                // Normal session cancellation
            } catch (ex: Exception) {
                Log.w(TAG, "Moonshine streaming decode interrupted", ex)
            }
        }

        fun offerPcm(pcmBytes: ByteArray, byteCount: Int) {
            if (cancelled || released) return
            val (floats, rawPeak) = AudioSignalProcessor.pcm16BytesToNormalizedFloats(
                pcmBytes = pcmBytes,
                byteCount = byteCount,
                gain = currentGain
            )
            if (floats.isEmpty()) return
            var peakScaled = 0f
            for (s in floats) {
                val a = abs(s)
                if (a > peakScaled) peakScaled = a
            }
            if (peakScaled > 0.001f) {
                currentGain = AudioSignalProcessor.nextStreamingGain(rawPeak, currentGain)
            }
            pcmQueue.trySend(floats)
        }

        fun offerSamples(samples: FloatArray) {
            if (cancelled || released || samples.isEmpty()) return
            pcmQueue.trySend(samples.copyOf())
        }

        suspend fun finish(): String = withContext(Dispatchers.Default) {
            pcmQueue.close()
            worker.join()
            if (cancelled) return@withContext ""
            var becameIdle = false
            val result = engine.withSlotLock {
                if (cancelled || released) return@withSlotLock ""
                try {
                    if (engine.currentHandle() !== handle || windowBuffer.size == 0) {
                        ""
                    } else {
                        val tailSamples = windowConfig.endOfSpeechTailSamples
                        val audio = windowBuffer.snapshot(extraTailSilenceSamples = tailSamples)
                        SherpaOnnxEngine.cleanTranscript(handle.decode(audio, windowConfig.sampleRate))
                    }
                } finally {
                    becameIdle = releaseSessionLocked()
                }
            }
            if (becameIdle) {
                engine.finalizeIdleSlot()
            }
            result
        }

        fun cancel() {
            cancelled = true
            pcmQueue.cancel()
            worker.cancel()
            engine.launchCleanup {
                try {
                    worker.join()
                } catch (_: CancellationException) {
                    // Normal cancellation during teardown
                }
                var becameIdle = false
                engine.withSlotLock {
                    becameIdle = releaseSessionLocked()
                }
                if (becameIdle) {
                    engine.finalizeIdleSlot()
                }
            }
        }

        internal suspend fun cancelAndJoin() {
            cancelled = true
            pcmQueue.cancel()
            worker.cancel()
            try {
                worker.join()
            } catch (_: CancellationException) {
                // Normal cancellation during teardown
            }
            var becameIdle = false
            engine.withSlotLock {
                becameIdle = releaseSessionLocked()
            }
            if (becameIdle) {
                engine.finalizeIdleSlot()
            }
        }

        override fun close() {
            cancel()
        }

        private fun releaseSessionLocked(): Boolean {
            if (released) return false
            released = true
            windowBuffer.clear()
            return engine.onSessionReleased()
        }
    }

    /**
     * Production runtime adapter backed exclusively by verified classes in
     * `com.k2fsa.sherpa.onnx` (v2.0.3, static ORT 1.28.2).
     */}
