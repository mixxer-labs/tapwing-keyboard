// SPDX-License-Identifier: GPL-3.0-or-later

package com.tapwing.keyboard.clipboard

import android.content.Context
import androidx.core.content.ContextCompat
import com.tapwing.keyboard.data.ClipboardRetention
import com.tapwing.keyboard.dictionary.SuggestionEngine
import com.tapwing.keyboard.ime.SensitiveEditorGuard
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.security.MessageDigest
import java.text.BreakIterator
import java.util.UUID
import java.util.concurrent.atomic.AtomicLong

data class ClipboardClip(
    val id: String,
    val text: String,
    val timestampMs: Long,
    val pinned: Boolean = false,
    val imagePath: String? = null,
    val mimeType: String? = null,
    val ocrText: String? = null,
    val imageDigest: String? = null
) {
    val isImage: Boolean get() = !imagePath.isNullOrBlank()
}

internal fun ClipboardStore.loadFromDisk() {
    val file = storageFile ?: return
    if (!file.isFile) {
        sweepOrphanImages(emptyList())
        return
    }
    runCatching {
        val decoded = com.tapwing.keyboard.data.EncryptedFileStore.readDecrypted(file, codec)
        if (decoded == null) {
            // Transient Keystore failure: preserve cached images on disk instead of wiping them.
            return
        }
        val arr = JSONArray(decoded.plaintext)
        val list = ArrayList<ClipboardClip>(arr.length())
        var needsMigration = decoded.wasLegacyPlaintext
        for (i in 0 until arr.length()) {
            val obj = arr.optJSONObject(i) ?: continue
            val id = obj.optString("id").takeIf { it.isNotEmpty() } ?: continue
            val imgPath = obj.optString("imagePath", "").takeIf { it.isNotBlank() }
            if (imgPath != null && !File(imgPath).isFile) continue
            val text = obj.optString("text")
            if (imgPath == null && isBlockedSecretOrOtp(text)) {
                needsMigration = true
                continue
            }
            if (imgPath != null && !obj.has("imageDigest")) needsMigration = true
            if (text.isBlank() && imgPath == null) continue
            list += ClipboardClip(
                id = id,
                text = text,
                timestampMs = obj.optLong("ts"),
                pinned = obj.optBoolean("pinned", false),
                imagePath = imgPath,
                mimeType = obj.optString("mimeType", "").takeIf { it.isNotBlank() },
                ocrText = obj.optString("ocrText", "").takeIf { it.isNotBlank() },
                imageDigest = obj.optString("imageDigest", "").takeIf { it.isNotBlank() }
                    ?: imgPath?.let { ClipboardStore.fingerprint(File(it)) }
            )
        }
        val merged = enforceImageQuota(
            list.groupBy { clip ->
                clip.isImage to (clip.imageDigest ?: clip.imagePath ?: clip.text)
            }.values.map { copies ->
                val primary = copies.maxWith(compareBy<ClipboardClip> { it.pinned }.thenBy { it.timestampMs })
                primary.copy(
                    timestampMs = copies.maxOf { it.timestampMs },
                    ocrText = primary.ocrText ?: copies.firstNotNullOfOrNull { it.ocrText }
                )
            }.sortedWith(compareByDescending<ClipboardClip> { it.pinned }.thenByDescending { it.timestampMs })
        )
        _items.value = merged
        if ((merged.size != list.size || needsMigration) && saveToDisk(merged)) {
            val retainedPaths = merged.mapNotNull { it.imagePath }.toSet()
            list.mapNotNull { it.imagePath }.distinct().filterNot { it in retainedPaths }.forEach {
                runCatching { File(it).delete() }
            }
        }
        sweepOrphanImages(merged)
    }
}

internal fun ClipboardStore.sweepOrphanImages(activeClips: List<ClipboardClip>) {
    val parent = storageFile?.parentFile ?: return
    val imagesDir = File(parent, ClipboardStore.IMAGES_DIR_NAME)
    if (!imagesDir.isDirectory) return
    val activePaths = activeClips.mapNotNull { it.imagePath }.flatMap { path ->
        val file = File(path)
        listOfNotNull(file.absolutePath, runCatching { file.canonicalPath }.getOrNull())
    }.toSet()
    imagesDir.listFiles()?.forEach { child ->
        if (!child.isFile) return@forEach
        val canonical = runCatching { child.canonicalPath }.getOrNull()
        if (child.absolutePath !in activePaths && (canonical == null || canonical !in activePaths)) {
            runCatching { child.delete() }
        }
    }
}

internal fun ClipboardStore.saveToDisk(list: List<ClipboardClip>, gen: Long = this.writeGeneration.incrementAndGet()): Boolean {
    val file = storageFile ?: return true
    return synchronized(diskWriteLock) {
        if (gen < writeGeneration.get()) return@synchronized true
        runCatching {
            file.parentFile?.mkdirs()
            val arr = JSONArray()
            for (clip in list) {
                arr.put(
                    JSONObject().apply {
                        put("id", clip.id)
                        put("text", clip.text)
                        put("ts", clip.timestampMs)
                        put("pinned", clip.pinned)
                        clip.imagePath?.let { put("imagePath", it) }
                        clip.mimeType?.let { put("mimeType", it) }
                        clip.ocrText?.let { put("ocrText", it) }
                        clip.imageDigest?.let { put("imageDigest", it) }
                    }
                )
            }
            com.tapwing.keyboard.data.EncryptedFileStore.writeEncryptedAtomically(
                file = file,
                plaintext = arr.toString(),
                codec = codec,
                tempPrefix = "clipboard-"
            )
        }.getOrDefault(false)
    }
}

internal fun ByteArray.toHexString(): String = joinToString("") { "%02x".format(it) }
