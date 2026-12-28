// SPDX-License-Identifier: GPL-3.0-or-later

package com.tapwing.keyboard.ai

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
import java.io.File

internal fun SherpaOnnxEngine.loadOfflineLocked(
    spec: LocalModelSpec,
    modelDir: File,
    languageCode: String?,
    cacheKey: String,
    useBeamHotwords: Boolean = false
) {
    ensureOffMainThread()
    val canaryLang = resolveCanaryLanguage(languageCode)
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
        when (spec.kind) {
            LocalModelKind.SHERPA_TRANSDUCER -> {
                transducer = OfflineTransducerModelConfig().apply {
                    encoder = File(modelDir, "encoder.int8.onnx").absolutePath
                    decoder = File(modelDir, "decoder.int8.onnx").absolutePath
                    joiner = File(modelDir, "joiner.int8.onnx").absolutePath
                }
                modelType = "nemo_transducer"
            }
            LocalModelKind.SHERPA_CANARY -> {
                canary = OfflineCanaryModelConfig().apply {
                    encoder = File(modelDir, "encoder.int8.onnx").absolutePath
                    decoder = File(modelDir, "decoder.int8.onnx").absolutePath
                    srcLang = canaryLang
                    tgtLang = canaryLang
                    usePnc = true
                }
                modelType = "canary"
            }
            else -> error("Unsupported offline Sherpa kind: ${spec.kind}")
        }
    }

    val config = OfflineRecognizerConfig().apply {
        featConfig = FeatureConfig(sampleRate = SAMPLE_RATE, featureDim = 80)
        this.modelConfig = modelConfig
        if (allowBeam) {
            decodingMethod = "modified_beam_search"
            maxActivePaths = 4
            hotwordsScore = DEFAULT_HOTWORDS_SCORE
        } else {
            decodingMethod = "greedy_search"
        }
    }

    val created = if (allowBeam) {
        runCatching { OfflineRecognizer(assetManager = null, config = config) }
            .getOrElse { ex ->
                Log.w(TAG, "modified_beam_search failed for ${spec.id}, falling back to greedy_search", ex)
                config.decodingMethod = "greedy_search"
                OfflineRecognizer(assetManager = null, config = config)
            }
    } else {
        OfflineRecognizer(assetManager = null, config = config)
    }
    offlineRecognizer = created
    Log.i(TAG, "Loaded offline Sherpa model $cacheKey in ${(System.nanoTime() - t0) / 1_000_000} ms (threads=$threads)")
}

internal fun SherpaOnnxEngine.loadOnlineLocked(
    spec: LocalModelSpec,
    modelDir: File,
    cacheKey: String,
    useBeamHotwords: Boolean = false
) {
    ensureOffMainThread()
    require(LocalModelManager.hasValidSherpaInstallation(spec, modelDir)) {
        "Sherpa streaming model files missing for ${spec.id}"
    }
    val t0 = System.nanoTime()

    val threads = optimalThreads()
    val encoderName = spec.requiredFiles.firstOrNull { it.startsWith("encoder") && it.endsWith(".onnx") } ?: "encoder.onnx"
    val decoderName = spec.requiredFiles.firstOrNull { it.startsWith("decoder") && it.endsWith(".onnx") } ?: "decoder.onnx"
    val joinerName = spec.requiredFiles.firstOrNull { it.startsWith("joiner") && it.endsWith(".onnx") } ?: "joiner.onnx"
    val bpeVocabPath = File(modelDir, "bpe.vocab").takeIf { it.isFile }?.absolutePath
    val modelConfig = OnlineModelConfig().apply {
        transducer = OnlineTransducerModelConfig().apply {
            encoder = File(modelDir, encoderName).absolutePath
            decoder = File(modelDir, decoderName).absolutePath
            joiner = File(modelDir, joinerName).absolutePath
        }
        tokens = File(modelDir, "tokens.txt").absolutePath
        numThreads = threads
        debug = false
        provider = "cpu"
        modelType = spec.streamingModelType
        if (bpeVocabPath != null) {
            modelingUnit = "bpe"
            bpeVocab = bpeVocabPath
        }
    }

    val config = OnlineRecognizerConfig().apply {
        featConfig = FeatureConfig(sampleRate = SAMPLE_RATE, featureDim = 80)
        this.modelConfig = modelConfig
        endpointConfig = EndpointConfig(
            rule1 = EndpointRule(false, 6.0f, 0f),
            rule2 = EndpointRule(true, 4.0f, 0f),
            rule3 = EndpointRule(false, 0f, 45.0f)
        )
        enableEndpoint = true
        if (useBeamHotwords) {
            decodingMethod = "modified_beam_search"
            maxActivePaths = 4
            hotwordsScore = DEFAULT_HOTWORDS_SCORE
        } else {
            decodingMethod = "greedy_search"
        }
    }

    val created = if (useBeamHotwords) {
        runCatching { OnlineRecognizer(assetManager = null, config = config) }
            .getOrElse { ex ->
                Log.w(TAG, "Streaming modified_beam_search failed for ${spec.id}, falling back to greedy_search", ex)
                config.decodingMethod = "greedy_search"
                OnlineRecognizer(assetManager = null, config = config)
            }
    } else {
        OnlineRecognizer(assetManager = null, config = config)
    }
    onlineRecognizer = created
    Log.i(TAG, "Loaded streaming Sherpa model $cacheKey in ${(System.nanoTime() - t0) / 1_000_000} ms (threads=$threads)")
}

internal fun createOfflineStreamSafe(rec: OfflineRecognizer, hotwordsStr: String) =
    if (hotwordsStr.isNotEmpty()) {
        runCatching { rec.createStream(hotwordsStr) }.getOrElse { rec.createStream() }
    } else {
        rec.createStream()
    }

internal fun createOnlineStreamSafe(rec: OnlineRecognizer, hotwordsStr: String): OnlineStream =
    if (hotwordsStr.isNotEmpty()) {
        runCatching { rec.createStream(hotwordsStr) }.getOrElse { rec.createStream("") }
    } else {
        rec.createStream("")
    }

/**
 * Converts personal hotwords (names, domain terms, custom dictionary words) into
 * SentencePiece/BPE token lines compatible with Sherpa-ONNX's per-stream hotwords parameter.
 */
