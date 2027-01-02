// SPDX-License-Identifier: MIT

package com.tapwing.keyboard.ai

import android.util.Log
import com.k2fsa.sherpa.onnx.FeatureConfig
import com.k2fsa.sherpa.onnx.OnlineModelConfig
import com.k2fsa.sherpa.onnx.OnlineRecognizer
import com.k2fsa.sherpa.onnx.OnlineRecognizerConfig
import com.k2fsa.sherpa.onnx.OnlineStream
import com.k2fsa.sherpa.onnx.OnlineTransducerModelConfig
import com.tapwing.keyboard.util.runCatchingCancellable
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File

/**
 * Thread-safe real-time streaming speech recognition engine powered by Sherpa-ONNX v2.0.3
 * [OnlineRecognizer] (e.g. Kroko Streaming Zipformer DE).
 *
 * Lives strictly inside the isolated `:ai` process and is unloaded promptly on idle,
 * memory pressure, or `ACTION_SCREEN_OFF` via [LocalInferenceEngine.unloadAll].
 */
object SherpaOnlineStreamingEngine {

    private const val TAG = "TapwingSherpaStream"
    internal const val SAMPLE_RATE = 16_000
    private const val FEATURE_DIM = 80
    private const val PCM16_SCALE = 32768f

    private val lock = Any()

    @Volatile
    private var recognizer: OnlineRecognizer? = null

    @Volatile
    private var loadedModelId: String? = null

    @Volatile
    private var loadedModelDir: String? = null

    @Volatile
    private var activeSessionId: Long = 0L

    @Volatile
    private var activeStream: OnlineStream? = null

    suspend fun startSession(
        sessionId: Long,
        spec: LocalModelSpec,
        modelDir: File
    ): Result<Unit> = withContext(Dispatchers.Default) {
        runCatchingCancellable {
            require(spec.kind.isStreamingSherpa) {
                "Model ${spec.id} is not a streaming Sherpa transducer"
            }
            require(LocalModelManager.hasValidSherpaInstallation(spec, modelDir)) {
                "Streaming Sherpa model files missing for ${spec.id}"
            }
            ensureOffMainThreadImpl()
            synchronized(lock) {
                releaseActiveStreamLocked()
                val modelPath = modelDir.absolutePath
                val rec = if (recognizer != null && loadedModelId == spec.id && loadedModelDir == modelPath) {
                    recognizer
                } else {
                    releaseRecognizerLocked()
                    // Evict heavy offline/LLM slots before loading streaming weights in :ai.
                    SherpaOnnxEngine.unloadAll()
                    LocalAudioLlmEngine.unloadAll()
                    val created = createRecognizer(spec, modelDir)
                    recognizer = created
                    loadedModelId = spec.id
                    loadedModelDir = modelPath
                    created
                }
                val stream = (rec ?: error("Streaming Sherpa recognizer unavailable")).createStream("")
                activeSessionId = sessionId
                activeStream = stream
            }
        }
    }

    suspend fun feedPcm16(
        sessionId: Long,
        pcm16Bytes: ByteArray,
        lengthBytes: Int
    ): Result<String> = withContext(Dispatchers.Default) {
        runCatchingCancellable {
            val safeLen = lengthBytes.coerceIn(0, pcm16Bytes.size)
            if (safeLen < 2) return@runCatchingCancellable ""
            val samples = pcm16LeToFloatArray(pcm16Bytes, safeLen)
            synchronized(lock) {
                val rec = recognizer ?: return@runCatchingCancellable ""
                val stream = activeStream ?: return@runCatchingCancellable ""
                if (activeSessionId != sessionId) return@runCatchingCancellable ""
                stream.acceptWaveform(samples, SAMPLE_RATE)
                while (rec.isReady(stream)) {
                    rec.decode(stream)
                }
                rec.getResult(stream).text.trim()
            }
        }
    }

    suspend fun finishSession(sessionId: Long): Result<String> = withContext(Dispatchers.Default) {
        runCatchingCancellable {
            synchronized(lock) {
                val rec = recognizer ?: return@runCatchingCancellable ""
                val stream = activeStream ?: return@runCatchingCancellable ""
                if (activeSessionId != sessionId) return@runCatchingCancellable ""
                val text = try {
                    stream.inputFinished()
                    while (rec.isReady(stream)) {
                        rec.decode(stream)
                    }
                    rec.getResult(stream).text.trim()
                } finally {
                    releaseActiveStreamLocked()
                }
                cleanTranscriptImpl(text)
            }
        }
    }

    fun cancelSession(sessionId: Long) {
        synchronized(lock) {
            if (sessionId == 0L || activeSessionId == sessionId) {
                releaseActiveStreamLocked()
            }
        }
    }

    fun unloadIfModel(modelPathOrId: String) {
        val target = modelPathOrId.trim()
        if (target.isEmpty()) return
        synchronized(lock) {
            if (loadedModelId == target || loadedModelDir == target) {
                releaseActiveStreamLocked()
                releaseRecognizerLocked()
            }
        }
    }

    fun unloadAll() {
        synchronized(lock) {
            releaseActiveStreamLocked()
            releaseRecognizerLocked()
        }
    }

    private fun createRecognizer(spec: LocalModelSpec, modelDir: File): OnlineRecognizer {
        val t0 = System.nanoTime()
        val threads = (Runtime.getRuntime().availableProcessors() / 2).coerceIn(2, 4)
        val modelConfig = OnlineModelConfig().apply {
            transducer = OnlineTransducerModelConfig().apply {
                encoder = File(modelDir, "encoder.onnx").absolutePath
                decoder = File(modelDir, "decoder.onnx").absolutePath
                joiner = File(modelDir, "joiner.onnx").absolutePath
            }
            tokens = File(modelDir, "tokens.txt").absolutePath
            numThreads = threads
            debug = false
            provider = "cpu"
            modelType = spec.streamingModelType.ifBlank { "zipformer2" }
        }
        val config = OnlineRecognizerConfig().apply {
            featConfig = FeatureConfig(sampleRate = SAMPLE_RATE, featureDim = FEATURE_DIM)
            this.modelConfig = modelConfig
            enableEndpoint = true
            decodingMethod = "greedy_search"
        }
        return OnlineRecognizer(assetManager = null, config = config).also {
            Log.i(TAG, "Loaded streaming Sherpa model ${spec.id} in ${(System.nanoTime() - t0) / 1_000_000} ms (threads=$threads)")
        }
    }

    private fun releaseActiveStreamLocked() {
        val stream = activeStream
        activeStream = null
        activeSessionId = 0L
        try {
            stream?.release()
        } catch (_: Throwable) {
        }
    }

    private fun releaseRecognizerLocked() {
        val current = recognizer
        recognizer = null
        loadedModelId = null
        loadedModelDir = null
        try {
            current?.release()
        } catch (_: Throwable) {
        }
    }

    internal fun pcm16LeToFloatArray(bytes: ByteArray, lengthBytes: Int): FloatArray {
        val sampleCount = lengthBytes.coerceIn(0, bytes.size) / 2
        val out = FloatArray(sampleCount)
        for (i in 0 until sampleCount) {
            val lo = bytes[i * 2].toInt() and 0xFF
            val hi = bytes[i * 2 + 1].toInt()
            val sample = ((hi shl 8) or lo).toShort()
            out[i] = (sample / PCM16_SCALE).coerceIn(-1f, 1f)
        }
        return out
    }
}
