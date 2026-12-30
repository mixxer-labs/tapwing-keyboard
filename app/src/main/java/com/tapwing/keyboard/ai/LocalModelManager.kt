// SPDX-License-Identifier: GPL-3.0-or-later

package com.tapwing.keyboard.ai

import android.content.Context
import android.net.Uri
import com.tapwing.keyboard.BuildConfig
import com.tapwing.keyboard.data.TapwingPreferencesRepository
import com.tapwing.keyboard.util.runCatchingCancellable
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import java.util.concurrent.ConcurrentHashMap

class LocalModelManager(
    context: Context,
    private val isUserUnlocked: () -> Boolean = {
        TapwingPreferencesRepository.isUserUnlocked(context.applicationContext)
    }
) {

    internal val appContext = context.applicationContext
    internal val modelsRoot: File by lazy {
        File(appContext.noBackupFilesDir ?: appContext.filesDir, "tapwing_models")
    }
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val activeJobs = ConcurrentHashMap<String, Job>()
    internal val pausedModelIds: MutableSet<String> = ConcurrentHashMap.newKeySet()

    private val _states = MutableStateFlow<Map<String, ModelInstallState>>(emptyMap())
    val states: StateFlow<Map<String, ModelInstallState>> = _states.asStateFlow()

    private val _pausedDownloads = MutableStateFlow<Map<String, PausedDownloadState>>(emptyMap())
    val pausedDownloads: StateFlow<Map<String, PausedDownloadState>> = _pausedDownloads.asStateFlow()

    fun isDownloadPaused(modelId: String): Boolean = modelId in pausedModelIds

    init {
        NativeModelMemoryGuard.init(appContext)
        if (isUserUnlocked()) {
            refreshStatesAsync()
        }
    }

    fun onUserUnlocked() {
        if (isUserUnlocked()) {
            refreshStatesAsync()
        }
    }

    fun refreshStatesAsync() {
        if (!isUserUnlocked()) return
        scope.launch { refreshStates() }
    }

    fun close() {
        activeJobs.values.forEach { it.cancel() }
        activeJobs.clear()
        scope.coroutineContext[Job]?.cancel()
    }

    fun refreshStates() {
        if (!isUserUnlocked()) return
        _states.update { currentMap ->
            val next = LinkedHashMap<String, ModelInstallState>()
            LocalModelCatalog.allModels.forEach { spec ->
                val current = currentMap[spec.id]
                val isDownloadingOrExtracting =
                    activeJobs[spec.id]?.isActive == true ||
                        current is ModelInstallState.Downloading ||
                        current is ModelInstallState.Extracting

                if (isDownloadingOrExtracting && (current is ModelInstallState.Downloading || current is ModelInstallState.Extracting)) {
                    next[spec.id] = current
                } else if (spec.kind.isSherpa) {
                    val dir = sherpaModelDirFor(spec)
                    if (!isDownloadingOrExtracting && current !is ModelInstallState.Error) {
                        cleanupOrphanArtifactsFor(spec)
                    }
                    if (hasValidSherpaInstallation(spec, dir)) {
                        next[spec.id] = ModelInstallState.Installed(dir.absolutePath, directorySizeBytes(dir))
                    } else {
                        if (dir.exists()) dir.deleteRecursively()
                        next[spec.id] = ModelInstallState.NotInstalled
                    }
                } else {
                    val file = modelFileFor(spec)
                    if (!isDownloadingOrExtracting && current !is ModelInstallState.Error) {
                        cleanupOrphanArtifactsFor(spec)
                    }
                    if (file.isFile && file.length() > MIN_VALID_MODEL_BYTES && hasValidModelHeader(file, spec.kind)) {
                        next[spec.id] = ModelInstallState.Installed(file.absolutePath, file.length())
                    } else {
                        if (file.isFile && (file.length() <= MIN_VALID_MODEL_BYTES || !hasValidModelHeader(file, spec.kind))) {
                            file.delete()
                        }
                        next[spec.id] = ModelInstallState.NotInstalled
                    }
                }
            }
            next
        }
    }

    internal fun cleanupOrphanArtifactsFor(spec: LocalModelSpec) {
        if (spec.id in pausedModelIds) return
        if (spec.kind.isSherpa) {
            val dir = sherpaModelDirFor(spec)
            val parent = dir.parentFile ?: return
            if (File(parent, "${spec.id}.tar.bz2.part.paused").isFile) return
            File(parent, "${spec.id}.tar.bz2.part").delete()
            File(parent, "${spec.id}.tar.bz2.part.etag").delete()
            File(parent, "${spec.id}.tmp").deleteRecursively()
        } else {
            val target = modelFileFor(spec)
            val parent = target.parentFile ?: return
            if (File(parent, "${spec.fileName}.part.paused").isFile) return
            File(parent, "${spec.fileName}.part").delete()
            File(parent, "${spec.fileName}.part.etag").delete()
        }
    }

    fun modelFileFor(spec: LocalModelSpec): File {
        return when {
            spec.kind.isSherpa -> sherpaModelDirFor(spec)
            spec.kind.isAudioLlm -> {
                val dir = File(modelsRoot, "audio_llm")
                if (!dir.exists()) dir.mkdirs()
                File(dir, spec.fileName)
            }
            else -> sherpaModelDirFor(spec)
        }
    }

    fun sherpaModelDirFor(spec: LocalModelSpec): File {
        val dir = File(modelsRoot, "sherpa")
        if (!dir.exists()) dir.mkdirs()
        return File(dir, spec.id)
    }

    fun installedModelFile(modelId: String): File? {
        if (!isUserUnlocked()) return null
        val spec = LocalModelCatalog.findById(modelId) ?: return null
        return if (spec.kind.isSherpa) {
            val dir = sherpaModelDirFor(spec)
            if (hasValidSherpaInstallation(spec, dir)) dir else null
        } else {
            val f = modelFileFor(spec)
            if (f.isFile && f.length() > MIN_VALID_MODEL_BYTES && hasValidModelHeader(f, spec.kind)) f else null
        }
    }

    /**
     * Picks the best installed on-device speech model for the active locale:
     * 1) Preferred model if installed, fits RAM (when specified), supports the active locale (and multilingual if requested)
     * 2) Catalog recommendation for the normalized locale (and RAM budget when specified) if installed
     * 3) When preferMultilingual=true, installed speech models with native multilingual code-switching
     * 4) Next-gen Sherpa-ONNX model supporting the active locale
     * 5) Any installed Whisper model (supports all locales)
     * 6) Fallback without RAM filter, preferred model regardless of locale, or any installed speech model
     */
    @JvmOverloads
    fun bestInstalledSpeechModel(
        preferredId: String,
        locale: String,
        preferMultilingual: Boolean = false,
        totalRamGb: Int? = null
    ): Pair<LocalModelSpec, File>? {
        if (!isUserUnlocked()) return null
        val resolvedFiles = HashMap<String, File?>()
        fun resolveFile(id: String): File? {
            if (resolvedFiles.containsKey(id)) return resolvedFiles[id]
            return installedModelFile(id).also { resolvedFiles[id] = it }
        }
        val chosen = selectBestInstalledSpeechSpecImpl(
            isInstalled = { id -> resolveFile(id) != null },
            preferredId = preferredId,
            locale = locale,
            preferMultilingual = preferMultilingual,
            totalRamGb = totalRamGb
        ) ?: return null
        val file = resolveFile(chosen.id) ?: return null
        return chosen to file
    }

    /**
     * Picks the best installed on-device AI model for local writing aid & translation
     * (Gemma 4 E2B LiteRT-LM is the single local model after removing Llamatik GGUF).
     */
    fun bestInstalledLlmModel(preferredId: String): Pair<LocalModelSpec, File>? =
        bestInstalledAudioLlmModel(preferredId)

    /**
     * Picks the best installed on-device LiteRT-LM model (Gemma 4 E2B).
     */
    fun bestInstalledAudioLlmModel(preferredId: String): Pair<LocalModelSpec, File>? {
        val preferred = LocalModelCatalog.findById(preferredId)?.takeIf { it.kind.isAudioLlm }
        if (preferred != null) {
            installedModelFile(preferred.id)?.let { return preferred to it }
        }
        for (spec in LocalModelCatalog.audioLlmModels) {
            installedModelFile(spec.id)?.let { return spec to it }
        }
        return null
    }

    /**
     * Scans retired model files left from earlier Tapwing versions (`whisper/`, `llm/`,
     * removed `sherpa/` dirs, `gemma-4-E4B-it.litertlm`) without deleting them.
     */
    fun scanLegacyRemovedModelBytes(): Long {
        if (!isUserUnlocked()) return 0L
        return legacyRemovedEntries(requireSuccessorInstalled = false).sumOf { f ->
            if (f.isDirectory) directorySizeBytes(f) else f.length()
        }
    }

    /**
     * Deletes retired model files left from earlier Tapwing versions. When
     * [requireSuccessorInstalled] is true, each legacy category is removed only once a
     * matching supported successor model is verified installed.
     */
    fun cleanupLegacyRemovedModels(requireSuccessorInstalled: Boolean = true): Long {
        if (!isUserUnlocked()) return 0L
        var freed = 0L
        for (entry in legacyRemovedEntries(requireSuccessorInstalled = requireSuccessorInstalled)) {
            val size = if (entry.isDirectory) directorySizeBytes(entry) else entry.length()
            val deleted = if (entry.isDirectory) entry.deleteRecursively() else entry.delete()
            if (deleted) freed += size
        }
        return freed
    }

    private fun legacyRemovedEntries(requireSuccessorInstalled: Boolean): List<File> {
        if (!modelsRoot.isDirectory) return emptyList()
        val hasSpeechSuccessor = LocalModelCatalog.speechModels.any { installedModelFile(it.id) != null }
        val hasAudioLlmSuccessor = LocalModelCatalog.audioLlmModels.any { installedModelFile(it.id) != null }
        val activeSherpaIds = LocalModelCatalog.sherpaModels.map { it.id }.toSet()
        val activeAudioLlmFiles = LocalModelCatalog.audioLlmModels.map { it.fileName }.toSet()
        val out = ArrayList<File>()
        if (!requireSuccessorInstalled || hasSpeechSuccessor) {
            File(modelsRoot, "whisper").takeIf { it.isDirectory }?.listFiles()?.forEach { out.add(it) }
            File(modelsRoot, "sherpa").takeIf { it.isDirectory }?.listFiles()?.forEach { child ->
                val isActive = child.isDirectory && child.name in activeSherpaIds
                val isActiveTemp = child.name.substringBefore(".tar.bz2") in activeSherpaIds ||
                    child.name.removeSuffix(".tmp") in activeSherpaIds
                if (!isActive && !isActiveTemp) out.add(child)
            }
        }
        if (!requireSuccessorInstalled || hasAudioLlmSuccessor) {
            File(modelsRoot, "llm").takeIf { it.isDirectory }?.listFiles()?.forEach { out.add(it) }
            File(modelsRoot, "audio_llm").takeIf { it.isDirectory }?.listFiles()?.forEach { child ->
                val isActive = child.name in activeAudioLlmFiles ||
                    activeAudioLlmFiles.any { child.name.startsWith("$it.part") } ||
                    child.name == ".cache"
                if (!isActive) out.add(child)
            }
        }
        return out
    }

    fun firstInstalledModel(kind: LocalModelKind, preferredId: String): Pair<LocalModelSpec, File>? {
        val preferred = LocalModelCatalog.findById(preferredId)
        if (preferred != null && preferred.kind == kind) {
            val f = installedModelFile(preferred.id)
            if (f != null) return preferred to f
        }
        for (spec in LocalModelCatalog.allModels) {
            if (spec.kind == kind) {
                val f = installedModelFile(spec.id)
                if (f != null) return spec to f
            }
        }
        return null
    }

    fun startDownload(spec: LocalModelSpec) {
        if (!DistributionCapabilities.IN_APP_DOWNLOADS_ENABLED) {
            // foss: no network permission; models arrive via importModelFromUri (Issue #326).
            updateState(spec.id, ModelInstallState.Error("In-app downloads are not part of this build; import the model file instead"))
            return
        }
        if (activeJobs[spec.id]?.isActive == true) return
        clearPausedState(spec.id)
        val totalRam = NativeModelMemoryGuard.deviceTotalRamBytes()
        if (totalRam != null && !NativeModelMemoryGuard.hasEnoughRam(totalRam, spec.minRamGb)) {
            updateState(
                spec.id,
                ModelInstallState.Error(NativeModelMemoryGuard.insufficientRamMessage(spec, totalRam))
            )
            return
        }
        if (!modelsRoot.exists()) modelsRoot.mkdirs()
        if (!hasEnoughStorageForDownload(modelsRoot.usableSpace, spec)) {
            val needMb = requiredSpaceMbFor(spec)
            updateState(
                spec.id,
                ModelInstallState.Error("Not enough free storage (need ~${needMb} MB)")
            )
            return
        }
        val job = scope.launch {
            try {
                if (spec.kind.isSherpa) {
                    downloadAndInstallSherpa(spec)
                } else {
                    downloadAndInstallSingleFile(spec)
                }
            } finally {
                activeJobs.remove(spec.id)
            }
        }
        activeJobs[spec.id] = job
    }

    fun resumeDownload(spec: LocalModelSpec) = startDownload(spec)

    fun pauseDownload(modelId: String) = pauseDownloadImpl(modelId)

    fun cancelDownload(modelId: String) {
        clearPausedState(modelId)
        activeJobs.remove(modelId)?.cancel()
        val spec = LocalModelCatalog.findById(modelId)
        if (spec != null) {
            cleanupOrphanArtifactsFor(spec)
        }
        _states.update { current ->
            val next = LinkedHashMap(current)
            next.remove(modelId)
            next
        }
        refreshStates()
    }

    fun deleteModel(modelId: String) {
        activeJobs.remove(modelId)?.cancel()
        scope.launch {
            deleteModelBlocking(modelId)
        }
    }

    suspend fun deleteModelBlocking(modelId: String) = withContext(Dispatchers.IO) {
        activeJobs.remove(modelId)?.cancel()
        val spec = LocalModelCatalog.findById(modelId) ?: return@withContext
        if (spec.kind.isSherpa) {
            SherpaOnnxEngine.unloadIfModelBlocking(spec.id)
            val dir = sherpaModelDirFor(spec)
            if (dir.exists()) dir.deleteRecursively()
        } else {
            val target = modelFileFor(spec)
            if (spec.kind.isAudioLlm) {
                LocalAudioLlmEngine.unloadIfModelBlocking(target.absolutePath)
            } else {
                LocalInferenceEngine.unloadIfModelBlocking(target.absolutePath)
            }
            if (target.exists()) target.delete()
        }
        cleanupOrphanArtifactsFor(spec)
        _states.update { current ->
            val next = LinkedHashMap(current)
            next.remove(modelId)
            next
        }
        refreshStates()
    }

    suspend fun importModelFromUri(spec: LocalModelSpec, uri: Uri): Boolean =
        importModelFromUriImpl(spec, uri)


    internal suspend fun downloadWithResume(
        startUrl: String,
        dest: File,
        maxBytes: Long,
        allowLoopbackHttpForTests: Boolean = false,
        maxRetries: Int = 2,
        retryDelayMs: Long = 800L,
        onProgress: (Long, Long) -> Unit
    ): String {
        val etagFile = File(dest.parentFile, "${dest.name}.etag")
        var attempt = 0
        while (true) {
            currentCoroutineContext().ensureActive()
            try {
                downloadSingleAttempt(
                    startUrl = startUrl,
                    dest = dest,
                    etagFile = etagFile,
                    maxBytes = maxBytes,
                    allowLoopbackHttpForTests = allowLoopbackHttpForTests,
                    onProgress = onProgress
                )
                return DownloadIntegrityVerifier.sha256Of(dest)
            } catch (ce: CancellationException) {
                throw ce
            } catch (se: SecurityException) {
                throw se
            } catch (ioe: IOException) {
                if (attempt >= maxRetries) throw ioe
                attempt++
                delay(retryDelayMs * attempt)
            }
        }
    }

    private suspend fun downloadSingleAttempt(
        startUrl: String,
        dest: File,
        etagFile: File,
        maxBytes: Long,
        allowLoopbackHttpForTests: Boolean,
        onProgress: (Long, Long) -> Unit
    ) {
        var existingBytes = if (dest.isFile) dest.length().coerceAtLeast(0L) else 0L
        if (maxBytes > 0L && existingBytes > maxBytes) {
            dest.delete()
            etagFile.delete()
            existingBytes = 0L
        }
        val savedEtag = if (existingBytes > 0L && etagFile.isFile) {
            etagFile.readText().trim().takeIf { it.isNotEmpty() }
        } else null

        var currentUrl = startUrl
        var redirects = 0
        var conn: HttpURLConnection
        while (true) {
            currentCoroutineContext().ensureActive()
            if (!isAllowedDownloadUrl(currentUrl, allowLoopbackHttpForTests)) {
                throw SecurityException("Blocked non-HTTPS model download URL")
            }
            conn = (URL(currentUrl).openConnection() as HttpURLConnection).apply {
                instanceFollowRedirects = false
                connectTimeout = 20_000
                readTimeout = 30_000
                setRequestProperty("User-Agent", "TapwingKeyboard/${BuildConfig.VERSION_NAME} (Android)")
                if (existingBytes > 0L) {
                    setRequestProperty("Range", "bytes=$existingBytes-")
                    if (savedEtag != null) {
                        setRequestProperty("If-Range", savedEtag)
                    }
                }
            }
            val code = conn.responseCode
            if (code in 300..399) {
                val loc = conn.getHeaderField("Location") ?: error("Redirect without Location")
                conn.disconnect()
                val nextUrl = URL(URL(currentUrl), loc).toString()
                if (!isAllowedDownloadUrl(nextUrl, allowLoopbackHttpForTests)) {
                    throw SecurityException("Blocked non-HTTPS redirect target")
                }
                currentUrl = nextUrl
                redirects++
                if (redirects > 10) error("Too many redirects")
                continue
            }
            if (code == HttpURLConnection.HTTP_ENTITY_TOO_LARGE || code == 416) {
                conn.disconnect()
                dest.delete()
                etagFile.delete()
                if (existingBytes > 0L) {
                    existingBytes = 0L
                    redirects = 0
                    currentUrl = startUrl
                    continue
                }
                throw IOException("HTTP $code")
            }
            if (code != HttpURLConnection.HTTP_OK && code != HttpURLConnection.HTTP_PARTIAL) {
                conn.disconnect()
                if (code in 500..599 || code == 429) {
                    throw IOException("HTTP $code")
                }
                error("HTTP $code")
            }
            break
        }

        val cancelHandle = currentCoroutineContext()[Job]?.invokeOnCompletion { cause ->
            if (cause != null) runCatching { conn.disconnect() }
        }
        try {
            val isPartial = conn.responseCode == HttpURLConnection.HTTP_PARTIAL && existingBytes > 0L
            val contentLength = conn.contentLengthLong
            val total = if (isPartial) {
                parseContentRangeTotal(conn.getHeaderField("Content-Range"))
                    ?: if (contentLength > 0L) existingBytes + contentLength else -1L
            } else {
                contentLength
            }
            if (maxBytes > 0L && total > maxBytes) {
                throw SecurityException("Model download exceeds expected size ($total > $maxBytes)")
            }

            conn.getHeaderField("ETag")?.trim()?.takeIf { it.isNotEmpty() }?.let { etag ->
                runCatching { etagFile.writeText(etag) }
            }

            val appendMode = isPartial
            if (!appendMode && existingBytes > 0L) {
                existingBytes = 0L
            }

            conn.inputStream.use { input ->
                FileOutputStream(dest, appendMode).use { output ->
                    val buffer = ByteArray(32 * 1024)
                    var downloaded = existingBytes
                    var lastReportMs = 0L
                    while (currentCoroutineContext().isActive) {
                        currentCoroutineContext().ensureActive()
                        val read = input.read(buffer)
                        if (read <= 0) break
                        downloaded += read
                        if (maxBytes > 0L && downloaded > maxBytes) {
                            throw SecurityException("Downloaded stream exceeded expected size limit ($maxBytes bytes)")
                        }
                        output.write(buffer, 0, read)
                        val now = System.currentTimeMillis()
                        if (now - lastReportMs >= 160L) {
                            lastReportMs = now
                            onProgress(downloaded, total)
                        }
                    }
                    currentCoroutineContext().ensureActive()
                    output.flush()
                    onProgress(downloaded, total)
                }
            }
        } finally {
            cancelHandle?.dispose()
            conn.disconnect()
        }
    }

    internal fun clearPausedState(modelId: String) {
        pausedModelIds.remove(modelId)
        LocalModelCatalog.findById(modelId)?.let { clearPausedMarker(it) }
        _pausedDownloads.update { cur -> if (modelId in cur) cur - modelId else cur }
    }

    internal fun recordPausedState(modelId: String, state: PausedDownloadState) {
        pausedModelIds.add(modelId)
        _pausedDownloads.update { cur -> cur + (modelId to state) }
    }

    internal fun removeActiveJob(modelId: String): Job? = activeJobs.remove(modelId)

    internal fun updateState(id: String, state: ModelInstallState) {
        _states.update { current ->
            val next = LinkedHashMap(current)
            next[id] = state
            next
        }
    }

    companion object {
        internal const val MIN_VALID_MODEL_BYTES = 1_000_000L
        internal const val MIN_VALID_ONNX_BYTES = 10_240L
        internal const val MAX_IMPORT_BYTES = 4_000_000_000L

        @Volatile
        private var instance: LocalModelManager? = null

        fun getInstance(context: Context): LocalModelManager {
            return instance ?: synchronized(this) {
                instance ?: LocalModelManager(context.applicationContext).also { instance = it }
            }
        }

        internal fun isHttpsUrl(raw: String): Boolean = isHttpsUrlImpl(raw)

        internal fun isAllowedDownloadUrl(raw: String, allowLoopbackHttpForTests: Boolean): Boolean =
            com.tapwing.keyboard.ai.isAllowedDownloadUrl(raw, allowLoopbackHttpForTests)

        internal fun parseContentRangeTotal(header: String?): Long? =
            com.tapwing.keyboard.ai.parseContentRangeTotal(header)

        internal fun requiredSpaceMbFor(spec: LocalModelSpec): Long = requiredSpaceMbForImpl(spec)

        internal fun hasEnoughStorageForDownload(
            usableSpaceBytes: Long,
            spec: LocalModelSpec,
            allowUnknownZeroSpace: Boolean = false
        ): Boolean = hasEnoughStorageForDownloadImpl(usableSpaceBytes, spec, allowUnknownZeroSpace)

        internal fun hasValidModelHeader(file: File, kind: LocalModelKind): Boolean =
            hasValidModelHeaderImpl(file, kind)

        internal fun selectBestInstalledSpeechSpec(
            installedIds: Set<String>,
            preferredId: String,
            locale: String,
            preferMultilingual: Boolean = false,
            totalRamGb: Int? = null
        ): LocalModelSpec? = selectBestInstalledSpeechSpecImpl(
            installedIds, preferredId, locale, preferMultilingual, totalRamGb
        )

        internal fun hasValidSherpaInstallation(spec: LocalModelSpec, dir: File): Boolean =
            hasValidSherpaInstallationImpl(spec, dir)
    }
}
