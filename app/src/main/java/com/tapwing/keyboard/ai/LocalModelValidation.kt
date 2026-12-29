// SPDX-License-Identifier: GPL-3.0-or-later

package com.tapwing.keyboard.ai

import kotlinx.coroutines.CancellationException
import java.io.File
import java.net.URL

data class PausedDownloadState(
    val progress: Float,
    val downloadedBytes: Long,
    val totalBytes: Long
)

internal class PauseDownloadException : CancellationException("Download paused")

sealed interface ModelInstallState {
    data object NotInstalled : ModelInstallState
    data class Downloading(val progress: Float, val downloadedBytes: Long, val totalBytes: Long) : ModelInstallState
    data class Extracting(val progress: Float) : ModelInstallState
    data class Installed(val filePath: String, val sizeBytes: Long) : ModelInstallState
    data class Error(val message: String) : ModelInstallState
}

/**
 * Downloads, extracts, imports, validates, and deletes on-device speech and LLM models
 * (Sherpa-ONNX directory packages, Whisper .bin files, and GGUF language models) inside app-private noBackupFilesDir.
 */

internal fun isHttpsUrlImpl(raw: String): Boolean = runCatching {
    val u = URL(raw.trim())
    u.protocol.equals("https", ignoreCase = true) && u.host.isNotBlank()
}.getOrDefault(false)

internal fun isAllowedDownloadUrl(raw: String, allowLoopbackHttpForTests: Boolean): Boolean {
    if (isHttpsUrlImpl(raw)) return true
    if (!allowLoopbackHttpForTests) return false
    return runCatching {
        val u = URL(raw.trim())
        u.protocol.equals("http", ignoreCase = true) &&
            (u.host == "127.0.0.1" || u.host.equals("localhost", ignoreCase = true))
    }.getOrDefault(false)
}

internal fun parseContentRangeTotal(header: String?): Long? {
    if (header.isNullOrBlank()) return null
    val slashIdx = header.lastIndexOf('/')
    if (slashIdx < 0 || slashIdx + 1 >= header.length) return null
    val totalPart = header.substring(slashIdx + 1).trim()
    if (totalPart == "*") return null
    return totalPart.toLongOrNull()
}

internal fun requiredSpaceMbForImpl(spec: LocalModelSpec): Long {
    val factor = if (spec.kind.isSherpa) 2.8 else 1.15
    return (spec.approxSizeMb * factor).toLong().coerceAtLeast(spec.approxSizeMb + 20L)
}

internal fun hasEnoughStorageForDownloadImpl(
    usableSpaceBytes: Long,
    spec: LocalModelSpec,
    allowUnknownZeroSpace: Boolean = false
): Boolean {
    if (usableSpaceBytes <= 0L) return allowUnknownZeroSpace
    val neededBytes = requiredSpaceMbForImpl(spec) * 1_000_000L
    return usableSpaceBytes >= neededBytes
}

internal fun hasValidModelHeaderImpl(file: File, kind: LocalModelKind): Boolean {
    return runCatching {
        val hdr = ByteArray(4)
        file.inputStream().use { input ->
            if (input.read(hdr) < 4) return false
        }
        val s = String(hdr, Charsets.US_ASCII)
        when (kind) {
            LocalModelKind.WHISPER_STT -> s in setOf("lmgg", "ggml", "fmgg", "ggmf", "tjgg", "ggjt", "GGUF")
            LocalModelKind.LOCAL_LLM -> s == "GGUF"
            LocalModelKind.LOCAL_AUDIO_LLM -> s == "LITE"
            LocalModelKind.SHERPA_STREAMING,
            LocalModelKind.SHERPA_TRANSDUCER,
            LocalModelKind.SHERPA_CANARY -> false
        }
    }.getOrDefault(false)
}

internal fun selectBestInstalledSpeechSpecImpl(
    installedIds: Set<String>,
    preferredId: String,
    locale: String,
    preferMultilingual: Boolean = false,
    totalRamGb: Int? = null
): LocalModelSpec? = selectBestInstalledSpeechSpecImpl(
    isInstalled = { it in installedIds },
    preferredId = preferredId,
    locale = locale,
    preferMultilingual = preferMultilingual,
    totalRamGb = totalRamGb
)

internal fun selectBestInstalledSpeechSpecImpl(
    isInstalled: (String) -> Boolean,
    preferredId: String,
    locale: String,
    preferMultilingual: Boolean,
    totalRamGb: Int?
): LocalModelSpec? {
    val normalizedLocale = LocalModelCatalog.normalizeSpeechLocale(locale)
    val preferred = LocalModelCatalog.findById(preferredId)?.takeIf { it.kind.isSpeechModel }
    val recommended = LocalModelCatalog.recommendedForLocale(
        locale = normalizedLocale,
        multilingual = preferMultilingual,
        totalRamGb = totalRamGb
    )

    fun fitsRam(spec: LocalModelSpec): Boolean =
        totalRamGb == null || spec.minRamGb <= totalRamGb

    fun pick(requireRamFit: Boolean): LocalModelSpec? {
        if (preferred != null &&
            (!requireRamFit || fitsRam(preferred)) &&
            preferred.supportsLocale(normalizedLocale) &&
            (!preferMultilingual || preferred.supportsMultilingualCodeSwitching) &&
            isInstalled(preferred.id)
        ) {
            return preferred
        }
        if ((!requireRamFit || fitsRam(recommended)) &&
            recommended.supportsLocale(normalizedLocale) &&
            (!preferMultilingual || recommended.supportsMultilingualCodeSwitching) &&
            isInstalled(recommended.id)
        ) {
            return recommended
        }
        if (preferMultilingual) {
            LocalModelCatalog.speechModels.firstOrNull { spec ->
                (!requireRamFit || fitsRam(spec)) &&
                    spec.supportsMultilingualCodeSwitching &&
                    spec.supportsLocale(normalizedLocale) &&
                    isInstalled(spec.id)
            }?.let { return it }
        }
        if (preferred != null &&
            (!requireRamFit || fitsRam(preferred)) &&
            preferred.supportsLocale(normalizedLocale) &&
            isInstalled(preferred.id)
        ) {
            return preferred
        }
        LocalModelCatalog.sherpaModels.firstOrNull { spec ->
            (!requireRamFit || fitsRam(spec)) &&
                spec.supportsLocale(normalizedLocale) &&
                isInstalled(spec.id)
        }?.let { return it }
        LocalModelCatalog.whisperModels.firstOrNull { spec ->
            (!requireRamFit || fitsRam(spec)) &&
                spec.supportsLocale(normalizedLocale) &&
                isInstalled(spec.id)
        }?.let { return it }
        return null
    }

    if (totalRamGb != null) {
        pick(requireRamFit = true)?.let { return it }
    }
    pick(requireRamFit = false)?.let { return it }

    if (preferred != null && isInstalled(preferred.id)) return preferred
    return LocalModelCatalog.speechModels.firstOrNull { isInstalled(it.id) }
}

internal fun hasValidSherpaInstallationImpl(spec: LocalModelSpec, dir: File): Boolean {
    if (!spec.kind.isSherpa || !dir.isDirectory || spec.requiredFiles.isEmpty()) return false
    return spec.requiredFiles.all { name ->
        val f = File(dir, name)
        if (!f.isFile || f.length() == 0L) return@all false
        if (name.endsWith(".onnx", ignoreCase = true)) f.length() >= LocalModelManager.MIN_VALID_ONNX_BYTES else true
    }
}

internal fun directorySizeBytes(dir: File): Long {
    if (!dir.exists()) return 0L
    return dir.walkTopDown().filter { it.isFile }.sumOf { it.length() }
}
