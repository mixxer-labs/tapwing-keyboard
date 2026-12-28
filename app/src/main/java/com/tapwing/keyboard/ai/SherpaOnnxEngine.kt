// SPDX-License-Identifier: GPL-3.0-or-later

package com.tapwing.keyboard.ai

import android.os.Looper
import android.util.Log
import com.k2fsa.sherpa.onnx.EndpointConfig
import com.k2fsa.sherpa.onnx.EndpointRule
import com.k2fsa.sherpa.onnx.FeatureConfig
import com.k2fsa.sherpa.onnx.OfflineCanaryModelConfig
import com.k2fsa.sherpa.onnx.OfflineModelConfig
import com.k2fsa.sherpa.onnx.OfflineRecognizer
import com.k2fsa.sherpa.onnx.OfflineRecognizerConfig
import com.k2fsa.sherpa.onnx.OfflineTransducerModelConfig
import com.k2fsa.sherpa.onnx.OnlineModelConfig
import com.k2fsa.sherpa.onnx.OnlineRecognizer
import com.k2fsa.sherpa.onnx.OnlineRecognizerConfig
import com.k2fsa.sherpa.onnx.OnlineStream
import com.k2fsa.sherpa.onnx.OnlineTransducerModelConfig
import com.tapwing.keyboard.data.KeyboardLocales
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
import java.io.File
import java.util.Locale
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicInteger
import kotlin.math.abs

/**
 * Thread-safe on-device speech recognition engine powered by Sherpa-ONNX (v2.0.3).
 * Supports both ultra-fast offline NeMo models (FastConformer DE PC, Parakeet Ultra 0.6B, Canary 180M Flash)
 * and real-time word-by-word streaming transducers (Kroko Zipformer DE).
 */
object SherpaOnnxEngine {

    internal const val TAG = "TapwingSherpa"
    internal const val SAMPLE_RATE = 16_000
    private const val IDLE_UNLOAD_MS = 45_000L
    internal const val DEFAULT_HOTWORDS_SCORE = 1.2f
    internal val CANARY_LANGS = setOf("de", "en", "fr", "es")

    private val watchdogScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val activeStreamingSessions = AtomicInteger(0)

    @Volatile
    internal var offlineRecognizer: OfflineRecognizer? = null

    @Volatile
    internal var onlineRecognizer: OnlineRecognizer? = null

    private fun keyMatchesModelId(candidate: String?, modelId: String): Boolean =
        candidate != null && (candidate == modelId || candidate.startsWith("$modelId:"))

    internal val offlineController: NativeEngineSlotController = NativeEngineSlotController(
        slot = NativeModelSlot.SHERPA_OFFLINE,
        idleUnloadMs = IDLE_UNLOAD_MS,
        watchdogScope = watchdogScope,
        matchesModelId = ::keyMatchesModelId,
        onReleaseNative = {
            val current = offlineRecognizer
            offlineRecognizer = null
            runCatching { current?.release() }
        },
        onEvictOtherSlots = {
            onlineController.unloadAllBlocking()
            MoonshineOnnxEngine.unloadAllBlocking()
            LocalLlmEngine.unloadAllBlocking()
            LocalInferenceEngine.unloadWhisperBlocking()
            LocalAudioLlmEngine.unloadAllBlocking()
        }
    )

    internal val onlineController: NativeEngineSlotController = NativeEngineSlotController(
        slot = NativeModelSlot.SHERPA_ONLINE,
        idleUnloadMs = IDLE_UNLOAD_MS,
        watchdogScope = watchdogScope,
        canReleaseNow = { activeStreamingSessions.get() <= 0 },
        matchesModelId = ::keyMatchesModelId,
        onReleaseNative = {
            val current = onlineRecognizer
            onlineRecognizer = null
            runCatching { current?.release() }
        },
        onEvictOtherSlots = {
            offlineController.unloadAllBlocking()
            MoonshineOnnxEngine.unloadAllBlocking()
            if (!NativeModelMemoryGuard.canCoexistLightSpeechAndLlm()) {
                LocalLlmEngine.unloadAllBlocking()
            }
            LocalInferenceEngine.unloadWhisperBlocking()
            LocalAudioLlmEngine.unloadAllBlocking()
        }
    )

    internal data class CachedTokenVocab(val tokens: Set<String>, val maxTokenLen: Int)
    internal val tokenVocabCache = ConcurrentHashMap<String, CachedTokenVocab>()

    internal fun optimalThreads(): Int =
        (Runtime.getRuntime().availableProcessors() / 2).coerceIn(2, 4)

    private fun finalizeIdleOnlineSlot() {
        onlineController.completeDeferredUnloadIfIdle()
        if (onlineController.loadedModelId != null && activeStreamingSessions.get() <= 0) {
            onlineController.scheduleIdleUnload()
        }
    }

    internal fun cacheKeyFor(
        spec: LocalModelSpec,
        languageCode: String? = null,
        useBeamHotwords: Boolean = false
    ): String {
        val allowBeam = useBeamHotwords &&
            (spec.kind == LocalModelKind.SHERPA_TRANSDUCER || spec.kind == LocalModelKind.SHERPA_STREAMING)
        return when (spec.kind) {
            LocalModelKind.SHERPA_CANARY -> "${spec.id}:${resolveCanaryLanguage(languageCode)}"
            LocalModelKind.SHERPA_STREAMING,
            LocalModelKind.SHERPA_TRANSDUCER -> if (allowBeam) "${spec.id}:beam" else spec.id
            else -> spec.id
        }
    }

    suspend fun warmModel(
        spec: LocalModelSpec,
        modelDir: File,
        languageCode: String? = null,
        hotwords: Set<String> = emptySet()
    ): Result<Unit> = withContext(Dispatchers.Default) {
        runCatchingCancellable {
            val useBeamHotwords = if (hotwords.isNotEmpty() &&
                (spec.kind == LocalModelKind.SHERPA_TRANSDUCER || spec.kind == LocalModelKind.SHERPA_STREAMING)
            ) {
                buildHotwordsString(hotwords, File(modelDir, "tokens.txt")).isNotEmpty()
            } else {
                false
            }
            val key = cacheKeyFor(spec, languageCode, useBeamHotwords)
            when (spec.kind) {
                LocalModelKind.SHERPA_STREAMING -> {
                    onlineController.withLoadedModel(
                        modelId = key,
                        spec = spec,
                        loadNative = { loadOnlineLocked(spec, modelDir, key, useBeamHotwords) },
                        block = {}
                    )
                }
                LocalModelKind.SHERPA_TRANSDUCER,
                LocalModelKind.SHERPA_CANARY -> {
                    offlineController.withLoadedModel(
                        modelId = key,
                        spec = spec,
                        loadNative = { loadOfflineLocked(spec, modelDir, languageCode, key, useBeamHotwords) },
                        block = {}
                    )
                }
                LocalModelKind.WHISPER_STT,
                LocalModelKind.LOCAL_LLM,
                LocalModelKind.LOCAL_AUDIO_LLM -> Unit
            }
        }
    }

    suspend fun transcribeWav(
        wavPath: String,
        spec: LocalModelSpec,
        modelDir: File,
        languageCode: String? = null,
        hotwords: Set<String> = emptySet()
    ): Result<String> = withContext(Dispatchers.Default) {
        runCatchingCancellable {
            val tokensFile = File(modelDir, "tokens.txt")
            val hotwordsStr = if (hotwords.isNotEmpty() &&
                (spec.kind == LocalModelKind.SHERPA_TRANSDUCER || spec.kind == LocalModelKind.SHERPA_STREAMING)
            ) {
                buildHotwordsString(hotwords, tokensFile)
            } else {
                ""
            }
            val useBeamHotwords = hotwordsStr.isNotEmpty()
            require(LocalModelManager.hasValidSherpaInstallation(spec, modelDir)) {
                "Sherpa model files missing for ${spec.id}"
            }
            val parsed = AudioSignalProcessor.readWavToNormalizedFloats(File(wavPath))
            if (parsed.samples.isEmpty()) return@runCatchingCancellable ""
            val key = cacheKeyFor(spec, languageCode, useBeamHotwords)
            val t0 = System.currentTimeMillis()
            val text = when (spec.kind) {
                LocalModelKind.SHERPA_STREAMING -> {
                    onlineController.withLoadedModel(
                        modelId = key,
                        spec = spec,
                        loadNative = { loadOnlineLocked(spec, modelDir, key, useBeamHotwords) },
                        block = {
                            val rec = onlineRecognizer ?: error("Sherpa streaming recognizer not loaded")
                            val stream = createOnlineStreamSafe(rec, hotwordsStr)
                            try {
                                configureStreamingLanguage(spec, stream, languageCode)
                                stream.acceptWaveform(parsed.samples, parsed.sampleRate)
                                stream.acceptWaveform(FloatArray(SAMPLE_RATE / 3), parsed.sampleRate)
                                stream.inputFinished()
                                while (rec.isReady(stream)) {
                                    rec.decode(stream)
                                }
                                rec.getResult(stream).text.trim()
                            } finally {
                                runCatching { stream.release() }
                            }
                        }
                    )
                }
                LocalModelKind.SHERPA_TRANSDUCER,
                LocalModelKind.SHERPA_CANARY -> {
                    offlineController.withLoadedModel(
                        modelId = key,
                        spec = spec,
                        loadNative = { loadOfflineLocked(spec, modelDir, languageCode, key, useBeamHotwords) },
                        block = {
                            val rec = offlineRecognizer ?: error("Sherpa offline recognizer not loaded")
                            val stream = createOfflineStreamSafe(rec, hotwordsStr)
                            try {
                                stream.acceptWaveform(parsed.samples, parsed.sampleRate)
                                rec.decode(stream)
                                rec.getResult(stream).text.trim()
                            } finally {
                                runCatching { stream.release() }
                            }
                        }
                    )
                }
                LocalModelKind.WHISPER_STT,
                LocalModelKind.LOCAL_LLM,
                LocalModelKind.LOCAL_AUDIO_LLM -> ""
            }
            val cleaned = cleanTranscript(text)
            Log.i(
                TAG,
                "Sherpa(${spec.id}) transcribed ${parsed.samples.size} samples in ${System.currentTimeMillis() - t0} ms -> ${cleaned.length} chars (hotwords=${if (useBeamHotwords) "on" else "off"})"
            )
            cleaned
        }
    }

    suspend fun createStreamingSession(
        scope: CoroutineScope,
        spec: LocalModelSpec,
        modelDir: File,
        languageCode: String? = null,
        hotwords: Set<String> = emptySet(),
        onPreview: (String) -> Unit
    ): Result<SherpaStreamingSession> = withContext(Dispatchers.Default) {
        runCatchingCancellable {
            require(spec.kind == LocalModelKind.SHERPA_STREAMING) {
                "Model ${spec.id} is not a streaming model"
            }
            val hotwordsStr = if (hotwords.isNotEmpty()) {
                buildHotwordsString(hotwords, File(modelDir, "tokens.txt"))
            } else {
                ""
            }
            val useBeamHotwords = hotwordsStr.isNotEmpty()
            val key = cacheKeyFor(spec, languageCode, useBeamHotwords)
            onlineController.withLoadedModel(
                modelId = key,
                spec = spec,
                loadNative = { loadOnlineLocked(spec, modelDir, key, useBeamHotwords) },
                block = {
                    val rec = onlineRecognizer ?: error("Sherpa streaming recognizer not loaded")
                    val stream = createOnlineStreamSafe(rec, hotwordsStr)
                    try {
                        configureStreamingLanguage(spec, stream, languageCode)
                        activeStreamingSessions.incrementAndGet()
                        SherpaStreamingSession(
                            scope = scope,
                            recognizer = rec,
                            stream = stream,
                            onPreview = onPreview
                        )
                    } catch (t: Throwable) {
                        runCatching { stream.release() }
                        throw t
                    }
                }
            )
        }
    }

    private fun configureStreamingLanguage(
        spec: LocalModelSpec,
        stream: OnlineStream,
        languageCode: String?
    ) {
        if (spec.streamingModelType.isEmpty()) {
            // Auto-detected streaming architectures such as NVIDIA Nemotron 3.5 accept a stream-level language option.
            val lang = languageCode?.trim()?.lowercase()?.takeIf { it.isNotEmpty() } ?: "auto"
            runCatching { stream.setOption("language", lang) }
        }
    }

    fun unloadIfModel(modelId: String) {
        offlineController.unloadIfModelNonBlocking(modelId)
        onlineController.unloadIfModelNonBlocking(modelId)
        MoonshineOnnxEngine.unloadIfModel(modelId)
    }

    suspend fun unloadIfModelBlocking(modelId: String) {
        offlineController.unloadIfModelBlocking(modelId)
        onlineController.unloadIfModelBlocking(modelId)
        MoonshineOnnxEngine.unloadIfModelBlocking(modelId)
    }

    fun unloadAll() {
        offlineController.unloadAllNonBlocking()
        onlineController.unloadAllNonBlocking()
        MoonshineOnnxEngine.unloadAll()
    }

    suspend fun unloadAllBlocking() {
        unloadSherpaSlotsBlocking()
        MoonshineOnnxEngine.unloadAllBlocking()
    }

    internal suspend fun unloadSherpaSlotsBlocking() {
        offlineController.unloadAllBlocking()
        onlineController.unloadAllBlocking()
    }

    internal fun buildHotwordsString(
        hotwords: Collection<String>,
        tokensFile: File?,
        maxTerms: Int = 25
    ): String = buildHotwordsStringImpl(hotwords, tokensFile, maxTerms)

    internal fun ensureOffMainThread() = ensureOffMainThreadImpl()

    internal fun resolveCanaryLanguage(
        languageCode: String?,
        defaultLanguage: String = Locale.getDefault().language
    ): String = resolveCanaryLanguageImpl(languageCode, defaultLanguage)

    internal fun applyEndpointPreview(
        committedSegments: StringBuilder,
        segment: String,
        wasEndpoint: Boolean
    ): String = applyEndpointPreviewImpl(committedSegments, segment, wasEndpoint)

    internal fun cleanTranscript(raw: String): String = cleanTranscriptImpl(raw)

    class SherpaStreamingSession internal constructor(
        scope: CoroutineScope,
        private val recognizer: OnlineRecognizer,
        private val stream: OnlineStream,
        private val onPreview: (String) -> Unit
    ) {
        private val pcmQueue = Channel<FloatArray>(capacity = 96)
        private val committedSegments = StringBuilder()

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
                    onlineController.withSlotLock {
                        if (cancelled || released || onlineRecognizer !== recognizer) return@withSlotLock
                        stream.acceptWaveform(chunk, SAMPLE_RATE)
                        while (recognizer.isReady(stream)) {
                            recognizer.decode(stream)
                        }
                        val segment = recognizer.getResult(stream).text.trim()
                        val wasEndpoint = recognizer.isEndpoint(stream)
                        val previewText = applyEndpointPreview(committedSegments, segment, wasEndpoint)
                        if (wasEndpoint) {
                            recognizer.reset(stream)
                        }
                        if (previewText.isNotEmpty() && previewText != lastEmitted) {
                            lastEmitted = previewText
                            onPreview(previewText)
                        }
                    }
                }
            } catch (_: CancellationException) {
                // Normal session cancellation
            } catch (ex: Exception) {
                Log.w(TAG, "Streaming decode interrupted", ex)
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

        suspend fun finish(): String = withContext(Dispatchers.Default) {
            pcmQueue.close()
            worker.join()
            if (cancelled) return@withContext ""
            var becameIdle = false
            val result = onlineController.withSlotLock {
                if (cancelled || released) return@withSlotLock ""
                try {
                    if (onlineRecognizer === recognizer) {
                        // Feed 0.35s silence tail so Zipformer flushes the final word lookahead window.
                        stream.acceptWaveform(FloatArray(SAMPLE_RATE * 35 / 100), SAMPLE_RATE)
                        stream.inputFinished()
                        while (recognizer.isReady(stream)) {
                            recognizer.decode(stream)
                        }
                        val tail = recognizer.getResult(stream).text.trim()
                        if (tail.isNotEmpty()) {
                            if (committedSegments.isNotEmpty()) committedSegments.append(' ')
                            committedSegments.append(tail)
                        }
                    }
                    cleanTranscript(committedSegments.toString())
                } finally {
                    becameIdle = releaseStreamLocked()
                }
            }
            if (becameIdle) {
                finalizeIdleOnlineSlot()
            }
            result
        }

        fun cancel() {
            cancelled = true
            pcmQueue.cancel()
            worker.cancel()
            watchdogScope.launch {
                runCatching { worker.join() }
                var becameIdle = false
                onlineController.withSlotLock {
                    becameIdle = releaseStreamLocked()
                }
                if (becameIdle) {
                    finalizeIdleOnlineSlot()
                }
            }
        }

        private fun releaseStreamLocked(): Boolean {
            if (released) return false
            released = true
            runCatching { stream.release() }
            return if (activeStreamingSessions.decrementAndGet() <= 0) {
                activeStreamingSessions.set(0)
                true
            } else {
                false
            }
        }
    }
}
