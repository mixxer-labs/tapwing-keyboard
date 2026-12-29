// SPDX-License-Identifier: GPL-3.0-or-later

package com.tapwing.keyboard.ai

import android.net.Uri
import com.tapwing.keyboard.util.runCatchingCancellable
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileOutputStream
import java.io.IOException

internal fun LocalModelManager.pauseDownloadImpl(modelId: String) {
    val spec = LocalModelCatalog.findById(modelId) ?: return
    val part = if (spec.kind.isSherpa) {
        File(sherpaModelDirFor(spec).parentFile ?: modelsRoot, "${spec.id}.tar.bz2.part")
    } else {
        File(modelFileFor(spec).parentFile, "${spec.fileName}.part")
    }
    val pausedMarker = File(part.parentFile, "${part.name}.paused")
    if (part.isFile) {
        runCatching { pausedMarker.writeText("1") }
    }
    val totalBytes = if (spec.exactSizeBytes > 0L) spec.exactSizeBytes else spec.approxSizeMb * 1_000_000L
    val downloadedBytes = if (part.isFile) part.length().coerceAtLeast(0L) else 0L
    val progress = (downloadedBytes.toFloat() / totalBytes.coerceAtLeast(1L).toFloat()).coerceIn(0f, 0.99f)
    recordPausedState(modelId, PausedDownloadState(progress, downloadedBytes, totalBytes))
    removeActiveJob(modelId)?.cancel(PauseDownloadException())
    updateState(modelId, ModelInstallState.NotInstalled)
}

internal fun LocalModelManager.clearPausedMarker(spec: LocalModelSpec) {
    val marker = if (spec.kind.isSherpa) {
        File(sherpaModelDirFor(spec).parentFile ?: modelsRoot, "${spec.id}.tar.bz2.part.paused")
    } else {
        File(modelFileFor(spec).parentFile, "${spec.fileName}.part.paused")
    }
    marker.delete()
}

internal suspend fun LocalModelManager.downloadAndInstallSingleFile(spec: LocalModelSpec) {
    clearPausedMarker(spec)
    val target = modelFileFor(spec)
    val part = File(target.parentFile, "${spec.fileName}.part")
    val maxBytes = if (spec.exactSizeBytes > 0L) spec.exactSizeBytes else spec.approxSizeMb * 1_200_000L
    val resumeOffset = if (part.isFile) part.length().coerceAtLeast(0L) else 0L
    updateState(spec.id, ModelInstallState.Downloading((resumeOffset.toFloat() / maxBytes.coerceAtLeast(1L)).coerceIn(0f, 0.99f), resumeOffset, maxBytes))
    try {
        val digest = downloadWithResume(spec.downloadUrl, part, maxBytes) { downloaded, total ->
            val effectiveTotal = if (total > 0L) total else maxBytes
            val progress = (downloaded.toFloat() / effectiveTotal.toFloat()).coerceIn(0f, 0.99f)
            updateState(spec.id, ModelInstallState.Downloading(progress, downloaded, effectiveTotal))
        }
        val integrity = DownloadIntegrityVerifier.verify(
            file = part,
            expectedSizeBytes = spec.exactSizeBytes,
            expectedSha256 = spec.sha256,
            precomputedSha256 = digest
        )
        if (integrity.isFailure || !part.isFile || part.length() <= LocalModelManager.MIN_VALID_MODEL_BYTES || !LocalModelManager.hasValidModelHeader(part, spec.kind)) {
            part.delete()
            File(part.parentFile, "${part.name}.etag").delete()
            val msg = integrity.exceptionOrNull()?.localizedMessage ?: "Downloaded file failed integrity verification"
            updateState(spec.id, ModelInstallState.Error(msg))
            return
        }
        if (spec.kind.isLlm) {
            LocalLlmEngine.unloadIfModelBlocking(target.absolutePath)
        } else if (spec.kind.isAudioLlm) {
            LocalAudioLlmEngine.unloadIfModelBlocking(target.absolutePath)
        } else {
            LocalInferenceEngine.unloadIfModelBlocking(target.absolutePath)
        }
        if (target.exists()) target.delete()
        if (!part.renameTo(target)) {
            part.copyTo(target, overwrite = true)
            part.delete()
        }
        File(part.parentFile, "${part.name}.etag").delete()
        updateState(spec.id, ModelInstallState.Installed(target.absolutePath, target.length()))
    } catch (ce: CancellationException) {
        if (ce is PauseDownloadException || spec.id in pausedModelIds) {
            val downloaded = if (part.isFile) part.length().coerceAtLeast(0L) else 0L
            val prog = (downloaded.toFloat() / maxBytes.coerceAtLeast(1L).toFloat()).coerceIn(0f, 0.99f)
            recordPausedState(spec.id, PausedDownloadState(prog, downloaded, maxBytes))
            updateState(spec.id, ModelInstallState.NotInstalled)
        } else {
            part.delete()
            File(part.parentFile, "${part.name}.etag").delete()
            clearPausedState(spec.id)
            updateState(spec.id, ModelInstallState.NotInstalled)
        }
        throw ce
    } catch (se: SecurityException) {
        part.delete()
        File(part.parentFile, "${part.name}.etag").delete()
        updateState(spec.id, ModelInstallState.Error(se.localizedMessage ?: "Download blocked"))
    } catch (ex: Exception) {
        if (ex !is IOException) {
            part.delete()
            File(part.parentFile, "${part.name}.etag").delete()
        }
        updateState(spec.id, ModelInstallState.Error(ex.localizedMessage ?: "Download failed"))
    }
}

internal suspend fun LocalModelManager.downloadAndInstallSherpa(spec: LocalModelSpec) {
    clearPausedMarker(spec)
    val targetDir = sherpaModelDirFor(spec)
    val parentDir = targetDir.parentFile ?: modelsRoot
    val archivePart = File(parentDir, "${spec.id}.tar.bz2.part")
    val extractTmpDir = File(parentDir, "${spec.id}.tmp")
    val estBytes = if (spec.exactSizeBytes > 0L) spec.exactSizeBytes else spec.approxSizeMb * 1_000_000L
    val resumeOffset = if (archivePart.isFile) archivePart.length().coerceAtLeast(0L) else 0L
    updateState(spec.id, ModelInstallState.Downloading(((resumeOffset.toFloat() / estBytes.coerceAtLeast(1L)) * 0.85f).coerceIn(0f, 0.85f), resumeOffset, estBytes))
    try {
        val digest = downloadWithResume(spec.downloadUrl, archivePart, estBytes) { downloaded, total ->
            val effectiveTotal = if (total > 0L) total else estBytes
            val progress = ((downloaded.toFloat() / effectiveTotal.toFloat()) * 0.85f).coerceIn(0f, 0.85f)
            updateState(spec.id, ModelInstallState.Downloading(progress, downloaded, effectiveTotal))
        }
        val integrity = DownloadIntegrityVerifier.verify(
            file = archivePart,
            expectedSizeBytes = spec.exactSizeBytes,
            expectedSha256 = spec.sha256,
            precomputedSha256 = digest
        )
        if (integrity.isFailure || !archivePart.isFile || archivePart.length() <= LocalModelManager.MIN_VALID_MODEL_BYTES) {
            archivePart.delete()
            File(archivePart.parentFile, "${archivePart.name}.etag").delete()
            val msg = integrity.exceptionOrNull()?.localizedMessage ?: "Downloaded archive failed integrity check"
            updateState(spec.id, ModelInstallState.Error(msg))
            return
        }
        updateState(spec.id, ModelInstallState.Extracting(0.86f))
        if (extractTmpDir.exists()) extractTmpDir.deleteRecursively()
        extractTmpDir.mkdirs()

        val coroutineCtx = currentCoroutineContext()
        TarBz2Extractor.extract(
            archiveFile = archivePart,
            targetDir = extractTmpDir,
            checkCancelled = { coroutineCtx.ensureActive() }
        ) { count, _ ->
            val frac = (0.86f + (count.coerceAtMost(5) / 5f) * 0.12f).coerceIn(0.86f, 0.99f)
            updateState(spec.id, ModelInstallState.Extracting(frac))
        }
        archivePart.delete()
        File(archivePart.parentFile, "${archivePart.name}.etag").delete()

        if (!LocalModelManager.hasValidSherpaInstallation(spec, extractTmpDir)) {
            extractTmpDir.deleteRecursively()
            updateState(spec.id, ModelInstallState.Error("Extracted archive missing required ONNX files"))
            return
        }

        SherpaOnnxEngine.unloadIfModelBlocking(spec.id)
        if (targetDir.exists()) targetDir.deleteRecursively()
        if (!extractTmpDir.renameTo(targetDir)) {
            extractTmpDir.copyRecursively(targetDir, overwrite = true)
            extractTmpDir.deleteRecursively()
        }
        updateState(spec.id, ModelInstallState.Installed(targetDir.absolutePath, directorySizeBytes(targetDir)))
    } catch (ce: CancellationException) {
        if (ce is PauseDownloadException || spec.id in pausedModelIds) {
            val downloaded = if (archivePart.isFile) archivePart.length().coerceAtLeast(0L) else 0L
            val prog = ((downloaded.toFloat() / estBytes.coerceAtLeast(1L).toFloat()) * 0.85f).coerceIn(0f, 0.85f)
            recordPausedState(spec.id, PausedDownloadState(prog, downloaded, estBytes))
            extractTmpDir.deleteRecursively()
            updateState(spec.id, ModelInstallState.NotInstalled)
        } else {
            archivePart.delete()
            File(archivePart.parentFile, "${archivePart.name}.etag").delete()
            extractTmpDir.deleteRecursively()
            clearPausedState(spec.id)
            updateState(spec.id, ModelInstallState.NotInstalled)
        }
        throw ce
    } catch (se: SecurityException) {
        archivePart.delete()
        File(archivePart.parentFile, "${archivePart.name}.etag").delete()
        extractTmpDir.deleteRecursively()
        updateState(spec.id, ModelInstallState.Error(se.localizedMessage ?: "Archive failed security validation"))
    } catch (ex: Exception) {
        if (ex !is IOException) {
            archivePart.delete()
            File(archivePart.parentFile, "${archivePart.name}.etag").delete()
        }
        extractTmpDir.deleteRecursively()
        updateState(spec.id, ModelInstallState.Error(ex.localizedMessage ?: "Download failed"))
    }
}


internal suspend fun LocalModelManager.importModelFromUriImpl(spec: LocalModelSpec, uri: Uri): Boolean = withContext(Dispatchers.IO) {
    if (!modelsRoot.exists()) modelsRoot.mkdirs()
    if (!LocalModelManager.hasEnoughStorageForDownload(modelsRoot.usableSpace, spec)) {
        val needMb = LocalModelManager.requiredSpaceMbFor(spec)
        updateState(spec.id, ModelInstallState.Error("Not enough free storage (need ~${needMb} MB)"))
        return@withContext false
    }

    if (spec.kind.isSherpa) {
        val targetDir = sherpaModelDirFor(spec)
        val parentDir = targetDir.parentFile ?: modelsRoot
        val archivePart = File(parentDir, "${spec.id}.tar.bz2.part")
        val extractTmpDir = File(parentDir, "${spec.id}.tmp")
        updateState(spec.id, ModelInstallState.Downloading(0.15f, 0L, spec.approxSizeMb * 1_000_000L))
        return@withContext runCatchingCancellable {
            copyUriWithSizeLimit(uri, archivePart, LocalModelManager.MAX_IMPORT_BYTES)

            updateState(spec.id, ModelInstallState.Extracting(0.86f))
            if (extractTmpDir.exists()) extractTmpDir.deleteRecursively()
            extractTmpDir.mkdirs()
            val ctx = currentCoroutineContext()
            TarBz2Extractor.extract(
                archiveFile = archivePart,
                targetDir = extractTmpDir,
                checkCancelled = { ctx.ensureActive() }
            )
            archivePart.delete()

            if (!LocalModelManager.hasValidSherpaInstallation(spec, extractTmpDir)) {
                extractTmpDir.deleteRecursively()
                updateState(spec.id, ModelInstallState.Error("Selected archive is missing required model files"))
                return@withContext false
            }
            SherpaOnnxEngine.unloadIfModelBlocking(spec.id)
            if (targetDir.exists()) targetDir.deleteRecursively()
            if (!extractTmpDir.renameTo(targetDir)) {
                extractTmpDir.copyRecursively(targetDir, overwrite = true)
                extractTmpDir.deleteRecursively()
            }
            updateState(spec.id, ModelInstallState.Installed(targetDir.absolutePath, directorySizeBytes(targetDir)))
            true
        }.getOrElse { ex ->
            archivePart.delete()
            extractTmpDir.deleteRecursively()
            updateState(spec.id, ModelInstallState.Error(ex.localizedMessage ?: "Import failed"))
            false
        }
    }

    val target = modelFileFor(spec)
    val part = File(target.parentFile, "${spec.fileName}.part")
    updateState(spec.id, ModelInstallState.Downloading(0.1f, 0L, spec.approxSizeMb * 1_000_000L))
    return@withContext runCatchingCancellable {
        copyUriWithSizeLimit(uri, part, LocalModelManager.MAX_IMPORT_BYTES)

        if (!part.isFile || part.length() <= LocalModelManager.MIN_VALID_MODEL_BYTES || !LocalModelManager.hasValidModelHeader(part, spec.kind)) {
            part.delete()
            val errMsg = when {
                spec.kind.isLlm -> "Selected file is not a valid GGUF language model"
                spec.kind.isAudioLlm -> "Selected file is not a valid LiteRT-LM audio model"
                else -> "Selected file is not a valid Whisper speech model"
            }
            updateState(spec.id, ModelInstallState.Error(errMsg))
            return@withContext false
        }
        if (spec.kind.isLlm) {
            LocalLlmEngine.unloadIfModelBlocking(target.absolutePath)
        } else if (spec.kind.isAudioLlm) {
            LocalAudioLlmEngine.unloadIfModelBlocking(target.absolutePath)
        } else {
            LocalInferenceEngine.unloadIfModelBlocking(target.absolutePath)
        }
        if (target.exists()) target.delete()
        if (!part.renameTo(target)) {
            part.copyTo(target, overwrite = true)
            part.delete()
        }
        updateState(spec.id, ModelInstallState.Installed(target.absolutePath, target.length()))
        true
    }.getOrElse { ex ->
        part.delete()
        updateState(spec.id, ModelInstallState.Error(ex.localizedMessage ?: "Import failed"))
        false
    }
}

internal suspend fun LocalModelManager.copyUriWithSizeLimit(uri: Uri, dest: File, maxBytes: Long) {
    val ctx = currentCoroutineContext()
    appContext.contentResolver.openInputStream(uri)?.use { input ->
        FileOutputStream(dest).use { output ->
            val buffer = ByteArray(32 * 1024)
            var total = 0L
            while (true) {
                ctx.ensureActive()
                val n = input.read(buffer)
                if (n <= 0) break
                total += n
                if (total > maxBytes) {
                    throw SecurityException("Imported model exceeds max allowed size ($maxBytes bytes)")
                }
                output.write(buffer, 0, n)
            }
            output.flush()
        }
    } ?: error("Cannot open selected model file")
}
