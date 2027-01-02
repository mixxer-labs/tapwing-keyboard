// SPDX-License-Identifier: MIT

package com.tapwing.keyboard.ai

import android.util.Log
import com.k2fsa.sherpa.onnx.OfflineRecognizer
import com.tapwing.keyboard.util.runCatchingCancellable
import com.tapwing.keyboard.voice.AudioSignalProcessor
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.withContext
import java.io.File
import java.util.concurrent.ConcurrentHashMap

/**
 * Thread-safe on-device offline speech recognition engine powered by Sherpa-ONNX (v2.0.3).
 * Supports offline NeMo transducers: Parakeet TDT 0.6B Ultra (default) and FastConformer DE (compact).
 */
object SherpaOnnxEngine {

    internal const val TAG = "TapwingSherpa"
    internal const val SAMPLE_RATE = 16_000
    private const val IDLE_UNLOAD_MS = 45_000L
    internal const val DEFAULT_HOTWORDS_SCORE = 1.2f

    private val watchdogScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    @Volatile
    internal var offlineRecognizer: OfflineRecognizer? = null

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
            LocalAudioLlmEngine.unloadAllBlocking()
        }
    )

    internal data class CachedTokenVocab(val tokens: Set<String>, val maxTokenLen: Int)
    internal val tokenVocabCache = ConcurrentHashMap<String, CachedTokenVocab>()

    internal fun optimalThreads(): Int =
        (Runtime.getRuntime().availableProcessors() / 2).coerceIn(2, 4)

    internal fun cacheKeyFor(
        spec: LocalModelSpec,
        @Suppress("UNUSED_PARAMETER") languageCode: String? = null,
        useBeamHotwords: Boolean = false
    ): String {
        val allowBeam = useBeamHotwords && spec.kind == LocalModelKind.SHERPA_TRANSDUCER
        return if (allowBeam) "${spec.id}:beam" else spec.id
    }

    suspend fun warmModel(
        spec: LocalModelSpec,
        modelDir: File,
        languageCode: String? = null,
        hotwords: Set<String> = emptySet()
    ): Result<Unit> = withContext(Dispatchers.Default) {
        runCatchingCancellable {
            if (!spec.kind.isOfflineSherpa) return@runCatchingCancellable
            val isQwen3 = spec.kind == LocalModelKind.SHERPA_QWEN3_ASR
            val useBeamHotwords = if (!isQwen3 && hotwords.isNotEmpty()) {
                buildHotwordsString(hotwords, File(modelDir, "tokens.txt")).isNotEmpty()
            } else {
                false
            }
            val qwenHotwordsCsv = if (isQwen3) hotwords.filter { it.isNotBlank() }.take(25).joinToString(",") else ""
            val key = cacheKeyFor(spec, languageCode, useBeamHotwords)
            offlineController.withLoadedModel(
                modelId = key,
                spec = spec,
                loadNative = { loadOfflineLocked(spec, modelDir, key, useBeamHotwords, qwenHotwordsCsv) },
                block = {}
            )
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
            if (!spec.kind.isOfflineSherpa) return@runCatchingCancellable ""
            val isQwen3 = spec.kind == LocalModelKind.SHERPA_QWEN3_ASR
            val tokensFile = File(modelDir, "tokens.txt")
            val hotwordsStr = if (!isQwen3 && hotwords.isNotEmpty()) {
                buildHotwordsString(hotwords, tokensFile)
            } else {
                ""
            }
            val qwenHotwordsCsv = if (isQwen3) hotwords.filter { it.isNotBlank() }.take(25).joinToString(",") else ""
            val useBeamHotwords = hotwordsStr.isNotEmpty()
            require(LocalModelManager.hasValidSherpaInstallation(spec, modelDir)) {
                "Sherpa model files missing for ${spec.id}"
            }
            val parsed = AudioSignalProcessor.readWavToNormalizedFloats(File(wavPath))
            if (parsed.samples.isEmpty()) return@runCatchingCancellable ""
            val key = cacheKeyFor(spec, languageCode, useBeamHotwords)
            val t0 = System.currentTimeMillis()
            val text = offlineController.withLoadedModel(
                modelId = key,
                spec = spec,
                loadNative = { loadOfflineLocked(spec, modelDir, key, useBeamHotwords, qwenHotwordsCsv) },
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
            val cleaned = cleanTranscript(text)
            Log.i(
                TAG,
                "Sherpa(${spec.id}) transcribed ${parsed.samples.size} samples in ${System.currentTimeMillis() - t0} ms -> ${cleaned.length} chars (hotwords=${if (useBeamHotwords || qwenHotwordsCsv.isNotEmpty()) "on" else "off"})"
            )
            cleaned
        }
    }

    fun unloadIfModel(modelId: String) {
        offlineController.unloadIfModelNonBlocking(modelId)
    }

    suspend fun unloadIfModelBlocking(modelId: String) {
        offlineController.unloadIfModelBlocking(modelId)
    }

    fun unloadAll() {
        offlineController.unloadAllNonBlocking()
    }

    suspend fun unloadAllBlocking() {
        offlineController.unloadAllBlocking()
    }

    internal fun buildHotwordsString(
        hotwords: Collection<String>,
        tokensFile: File?,
        maxTerms: Int = 25
    ): String = buildHotwordsStringImpl(hotwords, tokensFile, maxTerms)

    internal fun ensureOffMainThread() = ensureOffMainThreadImpl()

    internal fun cleanTranscript(raw: String): String = cleanTranscriptImpl(raw)
}
