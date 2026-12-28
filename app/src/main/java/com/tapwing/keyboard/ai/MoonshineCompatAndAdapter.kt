// SPDX-License-Identifier: GPL-3.0-or-later

package com.tapwing.keyboard.ai

import android.util.Log
import com.k2fsa.sherpa.onnx.FeatureConfig
import com.k2fsa.sherpa.onnx.OfflineModelConfig
import com.k2fsa.sherpa.onnx.OfflineMoonshineModelConfig
import com.k2fsa.sherpa.onnx.OfflineRecognizer
import com.k2fsa.sherpa.onnx.OfflineRecognizerConfig
import com.k2fsa.sherpa.onnx.VersionInfo
import java.io.File

private val FIVE_GRAPH_MARKER_FILES = setOf(
    "frontend.model.ort",
    "frontend.weights.ort",
    "adapter.ort",
    "cross_kv.ort",
    "decoder_kv.ort",
    "streaming_config.json",
    "tokenizer.bin"
)

internal fun assessCompatibilityImpl(
    spec: LocalModelCatalog.MoonshineModelSpec,
    runtimeInfo: MoonshineOnnxEngine.MoonshineRuntimeInfo
): MoonshineOnnxEngine.MoonshineCompatibility {
    val fileNames = spec.files.map { it.fileName }
    val fileNameSet = fileNames.toSet()

    if (FIVE_GRAPH_MARKER_FILES.any { it in fileNameSet }) {
        return if (runtimeInfo.supportsFiveGraphMoonshineVoiceAssets) {
            val encoderFile = fileNames.firstOrNull { it == "encoder.ort" || it == "encoder.onnx" } ?: "encoder.ort"
            val decoderFile = fileNames.firstOrNull { it == "decoder_kv.ort" || it == "decoder_kv.onnx" } ?: "decoder_kv.ort"
            val tokenizerFile = fileNames.firstOrNull { it == "tokenizer.bin" } ?: "tokenizer.bin"
            MoonshineOnnxEngine.MoonshineCompatibility.Supported(
                layout = MoonshineOnnxEngine.MoonshineModelLayout.MOONSHINE_VOICE_FIVE_GRAPH_ORT,
                encoderFile = encoderFile,
                mergedDecoderFile = decoderFile,
                tokensFile = tokenizerFile,
                ortVersion = runtimeInfo.onnxRuntimeVersion
            )
        } else {
            MoonshineOnnxEngine.MoonshineCompatibility.Unsupported(
                layout = MoonshineOnnxEngine.MoonshineModelLayout.MOONSHINE_VOICE_FIVE_GRAPH_ORT,
                reason = "Model ${spec.id} uses moonshine-voice-assets 5-graph incremental streaming .ort files " +
                    "(frontend/encoder/adapter/cross_kv/decoder_kv + streaming_config.json + tokenizer.bin). " +
                    "Bundled sherpa-onnx ${runtimeInfo.sherpaVersion} (linked ORT ${runtimeInfo.onnxRuntimeVersion}) " +
                    "only exposes OfflineMoonshineModelConfig (2-graph encoder + merged_decoder + tokens.txt) and " +
                    "does not expose raw OrtSession Java APIs.",
                ortVersion = runtimeInfo.onnxRuntimeVersion
            )
        }
    }

    val encoderFile = fileNames.firstOrNull { name ->
        !name.startsWith("frontend.") &&
            name.startsWith("encoder") &&
            (name.endsWith(".ort") || name.endsWith(".onnx"))
    }
    val mergedDecoderFile = fileNames.firstOrNull { name ->
        (name.startsWith("merged_decoder") || name.startsWith("decoder_model_merged")) &&
            (name.endsWith(".ort") || name.endsWith(".onnx"))
    }
    val tokensFile = fileNames.firstOrNull { it == "tokens.txt" }

    if (encoderFile == null || mergedDecoderFile == null || tokensFile == null) {
        return MoonshineOnnxEngine.MoonshineCompatibility.Unsupported(
            layout = MoonshineOnnxEngine.MoonshineModelLayout.UNSUPPORTED,
            reason = "Model ${spec.id} is missing required Sherpa Moonshine v2 files " +
                "(encoder.{ort,onnx}, merged_decoder.{ort,onnx}, tokens.txt).",
            ortVersion = runtimeInfo.onnxRuntimeVersion
        )
    }

    if (!runtimeInfo.supportsTwoGraphSherpaMoonshineV2) {
        return MoonshineOnnxEngine.MoonshineCompatibility.Unsupported(
            layout = MoonshineOnnxEngine.MoonshineModelLayout.SHERPA_V2_MERGED_GRAPH,
            reason = "Runtime sherpa-onnx ${runtimeInfo.sherpaVersion} does not support 2-graph Moonshine v2.",
            ortVersion = runtimeInfo.onnxRuntimeVersion
        )
    }

    val usesOrtFlatbuffer = encoderFile.endsWith(".ort") || mergedDecoderFile.endsWith(".ort")
    if (usesOrtFlatbuffer && !runtimeInfo.hasOrtFlatbufferLoader) {
        return MoonshineOnnxEngine.MoonshineCompatibility.Unsupported(
            layout = MoonshineOnnxEngine.MoonshineModelLayout.SHERPA_V2_MERGED_GRAPH,
            reason = "Linked ONNX Runtime ${runtimeInfo.onnxRuntimeVersion} does not include .ort flatbuffer loading.",
            ortVersion = runtimeInfo.onnxRuntimeVersion
        )
    }

    return MoonshineOnnxEngine.MoonshineCompatibility.Supported(
        layout = MoonshineOnnxEngine.MoonshineModelLayout.SHERPA_V2_MERGED_GRAPH,
        encoderFile = encoderFile,
        mergedDecoderFile = mergedDecoderFile,
        tokensFile = tokensFile,
        ortVersion = runtimeInfo.onnxRuntimeVersion
    )
}

internal fun verifyPinnedFilesImpl(
    spec: LocalModelCatalog.MoonshineModelSpec,
    modelDir: File
): Result<Unit> = runCatching {
    require(spec.files.isNotEmpty()) { "Model ${spec.id} defines no pinned files" }
    val canonicalDir = modelDir.canonicalFile
    for (pinned in spec.files) {
        val name = pinned.fileName
        if (name.isBlank() || name.contains('/') || name.contains('\\') || name == "." || name == "..") {
            throw SecurityException("Unsafe model filename: $name")
        }
        val file = File(canonicalDir, name)
        val canonicalFile = file.canonicalFile
        if (canonicalFile.parentFile != canonicalDir) {
            throw SecurityException("Model file escapes target directory: $name")
        }
        DownloadIntegrityVerifier.verify(
            file = canonicalFile,
            expectedSizeBytes = pinned.exactSizeBytes,
            expectedSha256 = pinned.sha256
        ).getOrThrow()
    }
}

/**
 * Bounded sliding-window PCM buffer (avoids Whisper's 30 s zero-padded window).
 * Pure JVM with no Android dependencies.
 */
internal class MoonshineSlidingWindowPcmBuffer(private val config: MoonshineOnnxEngine.MoonshineWindowConfig) {
    private val maxSamples = config.maxWindowSamples
    private var buffer = FloatArray(maxSamples)
    private var writePos = 0
    private var bufferedCount = 0
    private var samplesSinceLastDecode = 0L

    val size: Int
        get() = bufferedCount

    fun append(samples: FloatArray) {
        if (samples.isEmpty()) return
        if (samples.size >= maxSamples) {
            val startOffset = samples.size - maxSamples
            samples.copyInto(buffer, destinationOffset = 0, startIndex = startOffset, endIndex = samples.size)
            writePos = 0
            bufferedCount = maxSamples
        } else {
            val firstChunk = minOf(samples.size, maxSamples - writePos)
            samples.copyInto(buffer, destinationOffset = writePos, startIndex = 0, endIndex = firstChunk)
            val remaining = samples.size - firstChunk
            if (remaining > 0) {
                samples.copyInto(buffer, destinationOffset = 0, startIndex = firstChunk, endIndex = samples.size)
            }
            writePos = (writePos + samples.size) % maxSamples
            bufferedCount = minOf(maxSamples, bufferedCount + samples.size)
        }
        samplesSinceLastDecode += samples.size.toLong()
    }

    fun shouldDecodePreview(): Boolean =
        bufferedCount >= config.minSpeechSamples && samplesSinceLastDecode >= config.stepSamples.toLong()

    fun snapshot(extraTailSilenceSamples: Int = 0): FloatArray {
        if (bufferedCount == 0) return FloatArray(0)
        val tail = extraTailSilenceSamples.coerceAtLeast(0)
        val out = FloatArray(bufferedCount + tail)
        val startPos = if (bufferedCount < maxSamples) 0 else writePos
        val firstPart = minOf(bufferedCount, maxSamples - startPos)
        buffer.copyInto(out, destinationOffset = 0, startIndex = startPos, endIndex = startPos + firstPart)
        val remaining = bufferedCount - firstPart
        if (remaining > 0) {
            buffer.copyInto(out, destinationOffset = firstPart, startIndex = 0, endIndex = remaining)
        }
        samplesSinceLastDecode = 0L
        return out
    }

    fun clear() {
        writePos = 0
        bufferedCount = 0
        samplesSinceLastDecode = 0L
        buffer.fill(0f)
    }
}

internal object SherpaMoonshineRuntimeAdapter : MoonshineOnnxEngine.MoonshineRuntimeAdapter {
    override fun runtimeInfo(): MoonshineOnnxEngine.MoonshineRuntimeInfo {
        val sherpaVer = runCatching { VersionInfo.version }.getOrDefault("2.0.3")
        val ortVer = runCatching { VersionInfo.onnxruntimeVersion }.getOrDefault("1.28.2")
        return MoonshineOnnxEngine.MoonshineRuntimeInfo(
            sherpaVersion = sherpaVer,
            onnxRuntimeVersion = ortVer,
            hasDirectOrtJavaApi = false,
            hasOrtFlatbufferLoader = true,
            supportsTwoGraphSherpaMoonshineV2 = true,
            supportsFiveGraphMoonshineVoiceAssets = false
        )
    }

    override fun load(
        spec: LocalModelCatalog.MoonshineModelSpec,
        modelDir: File,
        compatibility: MoonshineOnnxEngine.MoonshineCompatibility.Supported,
        threads: Int
    ): MoonshineOnnxEngine.MoonshineRecognizerHandle {
        SherpaOnnxEngine.ensureOffMainThread()
        check(compatibility.layout == MoonshineOnnxEngine.MoonshineModelLayout.SHERPA_V2_MERGED_GRAPH) {
            "SherpaMoonshineRuntimeAdapter only supports 2-graph Sherpa Moonshine v2 models"
        }
        val modelConfig = OfflineModelConfig().apply {
            moonshine = OfflineMoonshineModelConfig().apply {
                encoder = File(modelDir, compatibility.encoderFile).absolutePath
                mergedDecoder = File(modelDir, compatibility.mergedDecoderFile).absolutePath
            }
            tokens = File(modelDir, compatibility.tokensFile).absolutePath
            numThreads = threads
            debug = false
            provider = "cpu"
        }
        val config = OfflineRecognizerConfig().apply {
            featConfig = FeatureConfig(sampleRate = MoonshineOnnxEngine.SAMPLE_RATE, featureDim = 80)
            this.modelConfig = modelConfig
            decodingMethod = "greedy_search"
        }
        val recognizer = OfflineRecognizer(assetManager = null, config = config)
        return object : MoonshineOnnxEngine.MoonshineRecognizerHandle {
            override fun decode(samples: FloatArray, sampleRate: Int): String {
                val stream = recognizer.createStream()
                return try {
                    stream.acceptWaveform(samples, sampleRate)
                    recognizer.decode(stream)
                    recognizer.getResult(stream).text.trim()
                } finally {
                    try {
                        stream.release()
                    } catch (ex: Exception) {
                        Log.w(MoonshineOnnxEngine.TAG, "Failed to release Moonshine stream", ex)
                    }
                }
            }

            override fun release() {
                try {
                    recognizer.release()
                } catch (ex: Exception) {
                    Log.w(MoonshineOnnxEngine.TAG, "Failed to release Moonshine recognizer", ex)
                }
            }
        }
    }
}
