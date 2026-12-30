// SPDX-License-Identifier: GPL-3.0-or-later

package com.tapwing.keyboard.ai

import android.util.Log
import com.k2fsa.sherpa.onnx.FeatureConfig
import com.k2fsa.sherpa.onnx.OfflineModelConfig
import com.k2fsa.sherpa.onnx.OfflineRecognizer
import com.k2fsa.sherpa.onnx.OfflineRecognizerConfig
import com.k2fsa.sherpa.onnx.OfflineTransducerModelConfig
import java.io.File

internal fun SherpaOnnxEngine.loadOfflineLocked(
    spec: LocalModelSpec,
    modelDir: File,
    cacheKey: String,
    useBeamHotwords: Boolean = false
) {
    ensureOffMainThread()
    val allowBeam = useBeamHotwords && spec.kind == LocalModelKind.SHERPA_TRANSDUCER
    require(LocalModelManager.hasValidSherpaInstallation(spec, modelDir)) {
        "Sherpa model files missing for ${spec.id}"
    }
    val t0 = System.nanoTime()

    val threads = optimalThreads()
    val tokensPath = File(modelDir, "tokens.txt").absolutePath
    val bpeVocabPath = File(modelDir, "bpe.vocab").takeIf { it.isFile }?.absolutePath
    val modelConfig = OfflineModelConfig().apply {
        tokens = tokensPath
        numThreads = threads
        debug = false
        provider = "cpu"
        if (bpeVocabPath != null) {
            modelingUnit = "bpe"
            bpeVocab = bpeVocabPath
        }
        transducer = OfflineTransducerModelConfig().apply {
            encoder = File(modelDir, "encoder.int8.onnx").absolutePath
            decoder = File(modelDir, "decoder.int8.onnx").absolutePath
            joiner = File(modelDir, "joiner.int8.onnx").absolutePath
        }
        modelType = "nemo_transducer"
    }

    val config = OfflineRecognizerConfig().apply {
        featConfig = FeatureConfig(sampleRate = SherpaOnnxEngine.SAMPLE_RATE, featureDim = 80)
        this.modelConfig = modelConfig
        if (allowBeam) {
            decodingMethod = "modified_beam_search"
            maxActivePaths = 4
            hotwordsScore = SherpaOnnxEngine.DEFAULT_HOTWORDS_SCORE
        } else {
            decodingMethod = "greedy_search"
        }
    }

    val created = if (allowBeam) {
        runCatching { OfflineRecognizer(assetManager = null, config = config) }
            .getOrElse { ex ->
                Log.w(SherpaOnnxEngine.TAG, "modified_beam_search failed for ${spec.id}, falling back to greedy_search", ex)
                config.decodingMethod = "greedy_search"
                OfflineRecognizer(assetManager = null, config = config)
            }
    } else {
        OfflineRecognizer(assetManager = null, config = config)
    }
    offlineRecognizer = created
    Log.i(SherpaOnnxEngine.TAG, "Loaded offline Sherpa model $cacheKey in ${(System.nanoTime() - t0) / 1_000_000} ms (threads=$threads)")
}

internal fun createOfflineStreamSafe(rec: OfflineRecognizer, hotwordsStr: String) =
    if (hotwordsStr.isNotEmpty()) {
        runCatching { rec.createStream(hotwordsStr) }.getOrElse { rec.createStream() }
    } else {
        rec.createStream()
    }
