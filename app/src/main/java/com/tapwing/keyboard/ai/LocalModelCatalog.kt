// SPDX-License-Identifier: MIT

package com.tapwing.keyboard.ai

import com.tapwing.keyboard.data.KeyboardLocales

enum class LocalModelKind {
    SHERPA_TRANSDUCER,
    SHERPA_STREAMING_TRANSDUCER,
    SHERPA_QWEN3_ASR,
    LOCAL_AUDIO_LLM;

    val isSherpa: Boolean
        get() = this == SHERPA_TRANSDUCER || this == SHERPA_STREAMING_TRANSDUCER || this == SHERPA_QWEN3_ASR

    val isOfflineSherpa: Boolean
        get() = this == SHERPA_TRANSDUCER || this == SHERPA_QWEN3_ASR

    val isStreamingSherpa: Boolean
        get() = this == SHERPA_STREAMING_TRANSDUCER

    val isSpeechModel: Boolean
        get() = isSherpa

    val isLlm: Boolean
        get() = false

    val isAudioLlm: Boolean
        get() = this == LOCAL_AUDIO_LLM
}

data class LocalModelSpec(
    val id: String,
    val kind: LocalModelKind,
    val displayName: String,
    val fileName: String,
    val approxSizeMb: Int,
    val minRamGb: Int,
    val downloadUrl: String,
    val repoUrl: String,
    val isRecommended: Boolean = false,
    val summaryDe: String,
    val summaryEn: String,
    val requiredFiles: List<String> = emptyList(),
    val supportedLanguages: Set<String> = emptySet(),
    val speedBadgeDe: String = "",
    val speedBadgeEn: String = "",
    val highlightTagDe: String = "",
    val highlightTagEn: String = "",
    val nativePunctuation: Boolean = false,
    val supportsStreaming: Boolean = false,
    val supportsMultilingualCodeSwitching: Boolean = false,
    val streamingModelType: String = "",
    val supportsNoThinkTag: Boolean = false,
    val isFlagshipTier: Boolean = false,
    val shortEngineLabel: String = "Parakeet",
    val exactSizeBytes: Long = 0L,
    val sha256: String = "",
    val licenseName: String = "",
    val licenseUrl: String = "",
    val attributionNotice: String = "",
    val commercialUseNote: String = ""
) {
    fun supportsLocale(locale: String): Boolean {
        if (supportedLanguages.isEmpty()) return true
        return LocalModelCatalog.normalizeSpeechLocale(locale) in supportedLanguages
    }
}

object LocalModelCatalog {

    const val ID_PARAKEET_ULTRA = "sherpa-parakeet-ultra-0.6b-int8"
    const val ID_FASTCONFORMER_DE = "sherpa-fastconformer-de-pc-int8"
    const val ID_STREAMING_KROKO_DE = "sherpa-streaming-kroko-de-2025"
    const val ID_QWEN3_ASR_06B = "sherpa-qwen3-asr-0.6b-int8"
    const val ID_GEMMA4_E2B = "gemma-4-e2b-it-litertlm"

    private val EUROPEAN_25_LANGS = setOf(
        "bg", "hr", "cs", "da", "nl", "en", "et", "fi", "fr", "de",
        "el", "hu", "it", "lv", "lt", "mt", "pl", "pt", "ro", "sk",
        "sl", "es", "sv", "ru", "uk"
    )

    val sherpaModels: List<LocalModelSpec> = listOf(
        LocalModelSpec(
            id = ID_PARAKEET_ULTRA,
            kind = LocalModelKind.SHERPA_TRANSDUCER,
            displayName = "Parakeet TDT 0.6B Ultra (Int8)",
            fileName = "sherpa-onnx-nemo-parakeet-tdt-0.6b-ultra-int8.tar.bz2",
            approxSizeMb = 465,
            minRamGb = 6,
            downloadUrl = "https://github.com/k2-fsa/sherpa-onnx/releases/download/asr-models/sherpa-onnx-nemo-parakeet-tdt-0.6b-ultra-int8.tar.bz2",
            repoUrl = "https://huggingface.co/moondream/parakeet-ultra",
            isRecommended = true,
            summaryDe = "Empfohlenes Standardmodell für Deutsch, Englisch & Mischsprache (25 EU-Sprachen) mit eingebauten Satzzeichen.",
            summaryEn = "Recommended default for German, English & code-switching across 25 EU languages with native punctuation.",
            requiredFiles = listOf("encoder.int8.onnx", "encoder.int8.weights", "decoder.int8.onnx", "joiner.int8.onnx", "tokens.txt"),
            supportedLanguages = EUROPEAN_25_LANGS,
            speedBadgeDe = "⚡ ~0,15 Sek.",
            speedBadgeEn = "⚡ ~0.15s",
            highlightTagDe = "Standard · 25 Sprachen",
            highlightTagEn = "Default · 25 languages",
            nativePunctuation = true,
            supportsStreaming = false,
            supportsMultilingualCodeSwitching = true,
            shortEngineLabel = "Parakeet Ultra",
            exactSizeBytes = 487_805_035L,
            sha256 = "daf0c8a415d98707b4d0815387d9fce02449725710f7447062578a5dd823d50b",
            licenseName = "CC-BY-4.0",
            licenseUrl = "https://creativecommons.org/licenses/by/4.0/",
            attributionNotice = "Moondream Parakeet Ultra / NVIDIA NeMo Parakeet v3 / k2-fsa Sherpa-ONNX",
            commercialUseNote = "Permitted with attribution (CC-BY-4.0)"
        ),
        LocalModelSpec(
            id = ID_FASTCONFORMER_DE,
            kind = LocalModelKind.SHERPA_TRANSDUCER,
            displayName = "FastConformer Deutsch (Int8)",
            fileName = "sherpa-onnx-nemo-transducer-stt_de_fastconformer_hybrid_large_pc-int8.tar.bz2",
            approxSizeMb = 103,
            minRamGb = 3,
            downloadUrl = "https://github.com/k2-fsa/sherpa-onnx/releases/download/asr-models/sherpa-onnx-nemo-transducer-stt_de_fastconformer_hybrid_large_pc-int8.tar.bz2",
            repoUrl = "https://huggingface.co/csukuangfj/sherpa-onnx-nemo-transducer-stt_de_fastconformer_hybrid_large_pc-int8",
            isRecommended = false,
            summaryDe = "Kompaktes Deutsch-Modell (103 MB) für Geräte mit wenig Speicher oder 3–5 GB RAM, inkl. Satzzeichen.",
            summaryEn = "Compact German model (103 MB) for low-storage or 3–5 GB RAM devices with built-in punctuation.",
            requiredFiles = listOf("encoder.int8.onnx", "decoder.int8.onnx", "joiner.int8.onnx", "tokens.txt"),
            supportedLanguages = setOf("de"),
            speedBadgeDe = "⚡ ~0,14 Sek.",
            speedBadgeEn = "⚡ ~0.14s",
            highlightTagDe = "Kompakt · Deutsch",
            highlightTagEn = "Compact · German",
            nativePunctuation = true,
            supportsStreaming = false,
            shortEngineLabel = "FastConformer DE",
            exactSizeBytes = 108_124_747L,
            sha256 = "73b3cce9f94a19fc04bc54b55abd576b622e3925a84ddd554a95e5984bc11677",
            licenseName = "CC-BY-4.0",
            licenseUrl = "https://creativecommons.org/licenses/by/4.0/",
            attributionNotice = "NVIDIA NeMo FastConformer / k2-fsa Sherpa-ONNX",
            commercialUseNote = "Permitted with attribution (CC-BY-4.0)"
        ),
        LocalModelSpec(
            id = ID_STREAMING_KROKO_DE,
            kind = LocalModelKind.SHERPA_STREAMING_TRANSDUCER,
            displayName = "Live-Diktat Deutsch (Kroko Streaming)",
            fileName = "sherpa-onnx-streaming-zipformer-de-kroko-2025-08-06.tar.bz2",
            approxSizeMb = 55,
            minRamGb = 2,
            downloadUrl = "https://github.com/k2-fsa/sherpa-onnx/releases/download/asr-models/sherpa-onnx-streaming-zipformer-de-kroko-2025-08-06.tar.bz2",
            repoUrl = "https://huggingface.co/Banafo/Kroko-ASR",
            isRecommended = false,
            summaryDe = "Ultra-schnelles Echtzeit-Diktat für Deutsch (55 MB) – zeigt Wörter live beim Sprechen.",
            summaryEn = "Ultra-fast real-time German streaming model (55 MB) — displays words live while speaking.",
            requiredFiles = listOf("encoder.onnx", "decoder.onnx", "joiner.onnx", "tokens.txt"),
            supportedLanguages = setOf("de"),
            speedBadgeDe = "⚡ Live-Stream",
            speedBadgeEn = "⚡ Live stream",
            highlightTagDe = "Echtzeit · 55 MB",
            highlightTagEn = "Real-time · 55 MB",
            nativePunctuation = false,
            supportsStreaming = true,
            streamingModelType = "zipformer2",
            shortEngineLabel = "Live DE",
            exactSizeBytes = 57_565_698L,
            sha256 = "9e27b783c20e67b0d0f13a258c1861fce199917c969d9176a438bee38df64962",
            licenseName = "Apache-2.0",
            licenseUrl = "https://www.apache.org/licenses/LICENSE-2.0",
            attributionNotice = "Banafo Kroko-ASR / k2-fsa Sherpa-ONNX",
            commercialUseNote = "Permitted (Apache-2.0)"
        ),
        LocalModelSpec(
            id = ID_QWEN3_ASR_06B,
            kind = LocalModelKind.SHERPA_QWEN3_ASR,
            displayName = "Mehrsprachig Pro (DE + EN Mix)",
            fileName = "sherpa-onnx-qwen3-asr-0.6B-int8-2026-03-25.tar.bz2",
            approxSizeMb = 838,
            minRamGb = 8,
            downloadUrl = "https://github.com/k2-fsa/sherpa-onnx/releases/download/asr-models/sherpa-onnx-qwen3-asr-0.6B-int8-2026-03-25.tar.bz2",
            repoUrl = "https://huggingface.co/Qwen/Qwen3-ASR-0.6B",
            isRecommended = false,
            summaryDe = "Premium-Modell für flüssiges Deutsch/Englisch-Mischen (Code-Switching) und Dialekte. Nur auf Geräten mit 8+ GB RAM.",
            summaryEn = "Premium opt-in model for seamless German/English code-switching and dialects. Best on 8+ GB RAM devices.",
            requiredFiles = listOf(
                "conv_frontend.onnx",
                "encoder.int8.onnx",
                "decoder.int8.onnx",
                "tokenizer/vocab.json",
                "tokenizer/tokenizer_config.json",
                "tokenizer/merges.txt"
            ),
            supportedLanguages = setOf(
                "de", "en", "fr", "es", "it", "pt", "nl", "pl", "tr", "ru", "uk", "ar", "el", "zh", "ja", "ko"
            ),
            speedBadgeDe = "Pro · 8+ GB RAM",
            speedBadgeEn = "Pro · 8+ GB RAM",
            highlightTagDe = "DE+EN Mix · Apache 2.0",
            highlightTagEn = "DE+EN Mix · Apache 2.0",
            nativePunctuation = true,
            supportsStreaming = false,
            supportsMultilingualCodeSwitching = true,
            isFlagshipTier = true,
            shortEngineLabel = "Qwen3-ASR",
            exactSizeBytes = 878_702_423L,
            sha256 = "393f8a14e2f5fb96746aaab342997a40641001fbd5bf9592a080a8329178ee96",
            licenseName = "Apache-2.0",
            licenseUrl = "https://www.apache.org/licenses/LICENSE-2.0",
            attributionNotice = "Qwen Team (Alibaba Cloud) / k2-fsa Sherpa-ONNX",
            commercialUseNote = "Permitted (Apache-2.0)"
        )
    )

    val audioLlmModels: List<LocalModelSpec> = listOf(
        LocalModelSpec(
            id = ID_GEMMA4_E2B,
            kind = LocalModelKind.LOCAL_AUDIO_LLM,
            displayName = "Gemma 4 E2B (LiteRT-LM)",
            fileName = "gemma-4-E2B-it.litertlm",
            approxSizeMb = 2468,
            minRamGb = 6,
            downloadUrl = "https://huggingface.co/litert-community/gemma-4-E2B-it-litert-lm/resolve/2e12bfd869b2962984f97a1f2a26807316d534cc/gemma-4-E2B-it.litertlm",
            repoUrl = "https://huggingface.co/litert-community/gemma-4-E2B-it-litert-lm",
            isRecommended = true,
            summaryDe = "Optionale Offline-Schreibhilfe & Audio-LLM (CPU-Modus, 6+ GB RAM) – komplett lokal ohne Cloud.",
            summaryEn = "Optional offline writing aid & Audio-LLM (CPU mode, 6+ GB RAM) — fully local with no cloud.",
            speedBadgeDe = "Lokal · 6+ GB RAM",
            speedBadgeEn = "Local · 6+ GB RAM",
            highlightTagDe = "Schreibhilfe · Apache 2.0",
            highlightTagEn = "Writing Aid · Apache 2.0",
            supportsMultilingualCodeSwitching = true,
            shortEngineLabel = "Gemma 4 E2B",
            exactSizeBytes = 2_588_147_712L,
            sha256 = "181938105e0eefd105961417e8da75903eacda102c4fce9ce90f50b97139a63c",
            licenseName = "Apache-2.0",
            licenseUrl = "https://www.apache.org/licenses/LICENSE-2.0",
            attributionNotice = "Google / LiteRT Community (gemma-4-E2B-it-litert-lm)",
            commercialUseNote = "Permitted (Apache-2.0)"
        )
    )

    val speechModels: List<LocalModelSpec> = sherpaModels

    val allModels: List<LocalModelSpec> = speechModels + audioLlmModels

    /**
     * Pinned neural swipe encoder model (invisible infrastructure bundled offline in play + foss).
     */
    data class NeuralSwipeModelSpec(
        val id: String,
        val displayName: String,
        val fileName: String,
        val format: String,
        val commitSha: String,
        val downloadUrl: String,
        val repoUrl: String,
        val supportedLanguages: Set<String>,
        val exactSizeBytes: Long,
        val sha256: String,
        val licenseName: String,
        val licenseUrl: String,
        val attributionNotice: String,
        val commercialUseNote: String,
        val formatNote: String
    )

    val neuralSwipeModels: List<NeuralSwipeModelSpec> = listOf(
        NeuralSwipeModelSpec(
            id = "youcoded-swipe-typing-sknn-v1",
            displayName = "youcoded swipe-typing CTC+GRU (EN/ES/FR/DE)",
            fileName = "swipe-model.bin",
            format = "SKNN v1 (custom Conv1D + 2-layer BiGRU + pointer/blank scorer, float32)",
            commitSha = "c12f9e049ff9fba47c8f489ee807b92c2563a75d",
            downloadUrl = "https://huggingface.co/youcoded/swipe-typing/resolve/c12f9e049ff9fba47c8f489ee807b92c2563a75d/swipe-model.bin",
            repoUrl = "https://huggingface.co/youcoded/swipe-typing",
            supportedLanguages = setOf("en", "es", "fr", "de"),
            exactSizeBytes = 2_115_260L,
            sha256 = "941272a7017229a73e07d1c0bd766757e739174db3a42fb622c26256b8c46110",
            licenseName = "MIT",
            licenseUrl = "https://huggingface.co/youcoded/swipe-typing/blob/c12f9e049ff9fba47c8f489ee807b92c2563a75d/NOTICE.md",
            attributionNotice = "Models trained and released by Destin Moss via youcoded.ai, 2026. Training data includes FUTO swipe.futo.org (MIT, Copyright (c) 2025 FUTO; see FUTO-SWIPE-DATA-LICENSE.txt).",
            commercialUseNote = "Permitted (MIT). Preserve NOTICE.md, credit line, and FUTO-SWIPE-DATA-LICENSE.txt when redistributing.",
            formatNote = "Custom little-endian SKNN v1 binary (not ONNX/LiteRT); ~529k float32 weights. Verify exact byte size and SHA-256 via DownloadIntegrityVerifier before loading."
        )
    )

    fun findNeuralSwipeById(id: String): NeuralSwipeModelSpec? = neuralSwipeModels.firstOrNull { it.id == id }

    private const val SILERO_VAD_COMMIT = "63d4a2a7bfce8cd9bb39ed8fa0afcb5236d73e01"
    private const val SILERO_VAD_VERSION = "v6.3"
    private const val SILERO_VAD_REPO_URL = "https://github.com/snakers4/silero-vad"
    private const val SILERO_VAD_LICENSE_URL =
        "https://raw.githubusercontent.com/snakers4/silero-vad/$SILERO_VAD_COMMIT/LICENSE"

    /**
     * Pinned optional neural VAD model (invisible infrastructure kept separate from [allModels]).
     */
    data class SileroVadModelSpec(
        val id: String,
        val displayName: String,
        val version: String,
        val fileName: String,
        val format: String,
        val commitSha: String,
        val downloadUrl: String,
        val repoUrl: String,
        val supportedSampleRatesHz: Set<Int>,
        val windowSamplesAt16kHz: Int,
        val contextSamplesAt16kHz: Int,
        val defaultThreshold: Float,
        val exactSizeBytes: Long,
        val sha256: String,
        val licenseName: String,
        val licenseUrl: String,
        val attributionNotice: String,
        val commercialUseNote: String,
        val formatNote: String
    ) {
        fun supportsSampleRate(sampleRateHz: Int): Boolean =
            sampleRateHz in supportedSampleRatesHz
    }

    val vadModels: List<SileroVadModelSpec> = listOf(
        SileroVadModelSpec(
            id = "silero-vad-v6.3-onnx",
            displayName = "Silero VAD v6.3 (ONNX)",
            version = SILERO_VAD_VERSION,
            fileName = "silero_vad.onnx",
            format = "ONNX (IR v8, stateful v5+ signature: input/state/sr -> output/stateN)",
            commitSha = SILERO_VAD_COMMIT,
            downloadUrl = "https://raw.githubusercontent.com/snakers4/silero-vad/$SILERO_VAD_COMMIT/src/silero_vad/data/silero_vad.onnx",
            repoUrl = SILERO_VAD_REPO_URL,
            supportedSampleRatesHz = setOf(8_000, 16_000),
            windowSamplesAt16kHz = 512,
            contextSamplesAt16kHz = 64,
            defaultThreshold = 0.5f,
            exactSizeBytes = 2_204_103L,
            sha256 = "f6f4407b41e05e277e7f5cfd9b9ae957b1dfe763c6076a934734c0b448e09b31",
            licenseName = "MIT",
            licenseUrl = SILERO_VAD_LICENSE_URL,
            attributionNotice = "Silero Team — snakers4/silero-vad ($SILERO_VAD_VERSION)",
            commercialUseNote = "Permitted (MIT). Preserve Copyright (c) 2020-present Silero Team notice when redistributing.",
            formatNote = "Upstream stateful ONNX model (~2.10 MiB; 512-sample window + 64-sample context at 16 kHz, 256 + 32 at 8 kHz, state shape [2, 1, 128]). Verify exact byte size and SHA-256 via DownloadIntegrityVerifier before loading."
        )
    )

    fun findVadById(id: String): SileroVadModelSpec? = vadModels.firstOrNull { it.id == id }

    fun recommendedVad(): SileroVadModelSpec = vadModels.first()

    fun findById(id: String): LocalModelSpec? = allModels.firstOrNull { it.id == id }

    fun recommendedSherpa(): LocalModelSpec = sherpaModels.first { it.isRecommended }

    fun recommendedAudioLlm(): LocalModelSpec = audioLlmModels.first { it.isRecommended }

    /**
     * Migrates retired model IDs from earlier Tapwing versions onto the 3 supported models
     * without breaking user preferences. Unknown IDs or currently valid IDs are left unchanged.
     */
    @JvmOverloads
    fun migrateRemovedModelId(oldId: String, totalRamGb: Int? = null): String {
        val trimmed = oldId.trim()
        if (trimmed.isEmpty() || findById(trimmed) != null) return oldId
        val lower = trimmed.lowercase()
        val lowRam = totalRamGb != null && totalRamGb < 6
        return when {
            lower == "sherpa-streaming-zipformer-de" -> ID_FASTCONFORMER_DE
            lower.startsWith("sherpa-") ||
                lower.startsWith("whisper-") ||
                lower.startsWith("moonshine-") -> if (lowRam) ID_FASTCONFORMER_DE else ID_PARAKEET_ULTRA
            lower.startsWith("llm-") || lower.startsWith("gemma-4-e4b") -> ID_GEMMA4_E2B
            else -> oldId
        }
    }

    data class SpeechModelRecommendation(
        val spec: LocalModelSpec,
        val normalizedLocale: String,
        val approxSizeMb: Int,
        val minRamGb: Int,
        val fitsDeviceRam: Boolean,
        val supportsMultilingualCodeSwitching: Boolean,
        val guidanceDe: String,
        val guidanceEn: String
    )

    /**
     * Normalizes regional BCP-47 tags and legacy ISO codes (e.g. `de-AT`, `en_GB`,
     * `es-MX`, `fr-CA`, `pt-BR`, `zh-Hans-CN`, `iw-IL`, `in-ID`, `no-NO`, `colemak`)
     * to the lowercase base language code used by speech model catalogs.
     */
    fun normalizeSpeechLocale(locale: String): String {
        val trimmed = locale.trim()
        if (trimmed.isEmpty()) return "en"
        val spec = KeyboardLocales.findSpec(trimmed)
        val base = spec?.baseLanguage?.lowercase() ?: KeyboardLocales.baseLang(trimmed)
        return when (base) {
            "iw" -> "he"
            "in" -> "id"
            "no" -> "nb"
            else -> base
        }
    }

    @JvmOverloads
    fun recommendedForLocale(
        locale: String,
        multilingual: Boolean = false,
        totalRamGb: Int? = null
    ): LocalModelSpec {
        val base = normalizeSpeechLocale(locale)
        val useCompactDe = base == "de" && !multilingual && totalRamGb != null && totalRamGb < 6
        return if (useCompactDe) {
            findById(ID_FASTCONFORMER_DE) ?: recommendedSherpa()
        } else {
            findById(ID_PARAKEET_ULTRA) ?: recommendedSherpa()
        }
    }

    @JvmOverloads
    fun speechRecommendationGuidance(
        locale: String,
        multilingual: Boolean = false,
        totalRamGb: Int? = null
    ): SpeechModelRecommendation {
        val normalized = normalizeSpeechLocale(locale)
        val spec = recommendedForLocale(normalized, multilingual = multilingual, totalRamGb = totalRamGb)
        val fitsRam = totalRamGb == null || spec.minRamGb <= totalRamGb
        val modeDe = if (multilingual) "mehrsprachig" else normalized.uppercase()
        val modeEn = if (multilingual) "multilingual" else normalized.uppercase()
        val ramNoteDe = if (fitsRam) {
            "ab ${spec.minRamGb} GB RAM"
        } else {
            "benötigt ${spec.minRamGb} GB RAM (Gerät: $totalRamGb GB)"
        }
        val ramNoteEn = if (fitsRam) {
            "requires ${spec.minRamGb}+ GB RAM"
        } else {
            "requires ${spec.minRamGb} GB RAM (device: $totalRamGb GB)"
        }
        return SpeechModelRecommendation(
            spec = spec,
            normalizedLocale = normalized,
            approxSizeMb = spec.approxSizeMb,
            minRamGb = spec.minRamGb,
            fitsDeviceRam = fitsRam,
            supportsMultilingualCodeSwitching = spec.supportsMultilingualCodeSwitching,
            guidanceDe = "${spec.displayName} (~${spec.approxSizeMb} MB, $ramNoteDe, $modeDe)",
            guidanceEn = "${spec.displayName} (~${spec.approxSizeMb} MB, $ramNoteEn, $modeEn)"
        )
    }

    /**
     * Returns the visible offline speech models (Parakeet Ultra default + FastConformer DE compact).
     */
    @JvmOverloads
    fun curatedPrimarySpeechModels(
        locale: String,
        totalRamGb: Int? = null
    ): List<LocalModelSpec> {
        val recommended = recommendedForLocale(locale, multilingual = false, totalRamGb = totalRamGb)
        val primary = speechModels.filter { it.kind == LocalModelKind.SHERPA_TRANSDUCER }
        val ordered = (listOf(recommended) + primary).distinctBy { it.id }
        if (totalRamGb != null && totalRamGb >= 2) {
            val ramFitting = ordered.filter { it.minRamGb <= totalRamGb }
            if (ramFitting.isNotEmpty()) return ramFitting
        }
        return ordered
    }
}
