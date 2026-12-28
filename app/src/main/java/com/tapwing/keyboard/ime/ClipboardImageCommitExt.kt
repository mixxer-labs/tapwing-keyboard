// SPDX-License-Identifier: GPL-3.0-or-later

package com.tapwing.keyboard.ime

import android.content.ClipDescription
import android.content.Context
import android.net.Uri
import android.view.inputmethod.EditorInfo
import android.view.inputmethod.InputConnection
import androidx.core.view.inputmethod.EditorInfoCompat
import androidx.core.view.inputmethod.InputConnectionCompat
import androidx.core.view.inputmethod.InputContentInfoCompat
import com.tapwing.keyboard.clipboard.ClipboardClip
import com.tapwing.keyboard.clipboard.ClipboardStore
import com.tapwing.keyboard.clipboard.RecentScreenshot
import com.tapwing.keyboard.clipboard.ScreenshotMonitor
import com.tapwing.keyboard.data.TapwingPrefs
import com.tapwing.keyboard.undo.UndoReason
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch
import java.io.File

internal fun ClipboardSessionController.handleScreenshotPasteImageImpl(
    context: Context,
    scope: CoroutineScope,
    shot: RecentScreenshot,
    ic: InputConnection?,
    info: EditorInfo?,
    privateEditor: Boolean,
    prefs: TapwingPrefs,
    editorGeneration: Long,
    isCurrentEditor: (Long) -> Boolean,
    commitOcr: (String) -> Unit) {
    if (privateEditor || prefs.incognitoMode) return
    val mime = when {
        shot.localImagePath?.endsWith(".webp", ignoreCase = true) == true -> "image/webp"
        shot.localImagePath != null -> "image/png"
        else -> context.contentResolver.getType(shot.uri) ?: "image/webp"
    }
    if (commitImageToEditor(context, ic, info, shot.localImagePath, shot.uri, mime)) {
        if (recentScreenshot == shot) recentScreenshot = null
    } else {
        handleScreenshotPasteOcr(context, scope, shot, privateEditor, prefs, editorGeneration, isCurrentEditor, commitOcr)
    }
}

internal fun ClipboardSessionController.handleScreenshotPasteOcrImpl(
    context: Context,
    scope: CoroutineScope,
    shot: RecentScreenshot,
    privateEditor: Boolean,
    prefs: TapwingPrefs,
    editorGeneration: Long,
    isCurrentEditor: (Long) -> Boolean,
    commitOcr: (String) -> Unit) {
    if (privateEditor || prefs.incognitoMode) return
    scope.launch {
        val ocr = shot.ocrText ?: ScreenshotMonitor.extractTextFromImageUri(context, shot.uri)
        if (isCurrentEditor(editorGeneration) && !privateEditor && !prefs.incognitoMode && ocr.isNotBlank()) {
            commitOcr(ocr)
            if (recentScreenshot == shot) recentScreenshot = null
        }
    }
}

internal fun ClipboardSessionController.pasteImageClipImpl(
    context: Context,
    clip: ClipboardClip,
    ic: InputConnection?,
    info: EditorInfo?,
    allowed: Boolean,
    commitOcr: (String) -> Unit) : ImagePasteOutcome {
    if (!allowed) return ImagePasteOutcome.FAILED
    val path = clip.imagePath ?: return ImagePasteOutcome.FAILED
    val file = File(path)
    if (!file.isFile) return ImagePasteOutcome.FAILED
    val uri = ScreenshotMonitor.fileProviderUri(context, file)
    if (commitImageToEditor(context, ic, info, path, uri, clip.mimeType ?: "image/png")) {
        return ImagePasteOutcome.COMMITTED
    }
    ScreenshotMonitor.copyImageToSystemClipboard(context, file)
    return if (!clip.ocrText.isNullOrBlank()) {
        commitOcr(clip.ocrText)
        ImagePasteOutcome.COPIED_FALLBACK_WITH_OCR
    } else {
        ImagePasteOutcome.COPIED_FALLBACK
    }
}

internal fun ClipboardSessionController.handleClipOcrPasteImpl(
    context: Context,
    scope: CoroutineScope,
    clip: ClipboardClip,
    allowed: Boolean,
    prefs: TapwingPrefs,
    editorGeneration: Long,
    isCurrentEditor: (Long) -> Boolean,
    commitOcr: (String, UndoReason) -> Unit) {
    if (!allowed) return
    val cachedOcr = clip.ocrText
    if (!cachedOcr.isNullOrBlank()) {
        commitOcr(cachedOcr, UndoReason.OCR_INSERT)
        return
    }
    val path = clip.imagePath ?: return
    scope.launch {
        val ocr = ScreenshotMonitor.extractTextFromFile(context, File(path))
        if (isCurrentEditor(editorGeneration) && allowed && ocr.isNotBlank()) {
            clipboardStore.updateClipOcrText(
                id = clip.id,
                ocrText = ocr,
                retention = prefs.clipboardRetention,
                maxUnpinnedItems = prefs.clipboardMaxItems
            )
            commitOcr(ocr, UndoReason.OCR_INSERT)
        }
    }
}

internal fun ClipboardSessionController.commitImageToEditorImpl(
    context: Context,
    ic: InputConnection?,
    info: EditorInfo?,
    localPath: String?,
    contentUri: Uri,
    mimeType: String) : Boolean {
    if (ic == null || info == null) return false
    val mimes = EditorInfoCompat.getContentMimeTypes(info)
    if (mimes.isEmpty()) return false

    val supportsOriginal = mimes.any { ClipDescription.compareMimeTypes(mimeType, it) }
    var resolvedMime = mimeType
    var targetUri = if (!localPath.isNullOrBlank() && File(localPath).isFile) {
        ScreenshotMonitor.fileProviderUri(context, File(localPath))
    } else {
        contentUri
    }

    if (!supportsOriginal) {
        // Many apps (Telegram, older WhatsApp builds, Outlook) accept image/png or image/jpeg
        // without advertising image/webp. Transcode cached WebP/PNG on the fly into the
        // FileProvider-exported clipboard_images directory.
        val fallbackFormat = when {
            mimes.any { ClipDescription.compareMimeTypes("image/png", it) } ->
                "image/png" to android.graphics.Bitmap.CompressFormat.PNG
            mimes.any { ClipDescription.compareMimeTypes("image/jpeg", it) } ->
                "image/jpeg" to android.graphics.Bitmap.CompressFormat.JPEG
            else -> return false
        }
        val sourceFile = localPath?.let(::File)?.takeIf { it.isFile } ?: return false
        val transcoded = transcodeImageForCommit(
            context = context,
            sourceFile = sourceFile,
            format = fallbackFormat.second,
            extension = if (fallbackFormat.first == "image/png") "png" else "jpg"
        ) ?: return false
        resolvedMime = fallbackFormat.first
        targetUri = ScreenshotMonitor.fileProviderUri(context, transcoded)
    }

    val desc = ClipDescription("Tapwing Screenshot", arrayOf(resolvedMime))
    val contentInfo = InputContentInfoCompat(targetUri, desc, null)
    return runCatching {
        InputConnectionCompat.commitContent(
            ic,
            info,
            contentInfo,
            InputConnectionCompat.INPUT_CONTENT_GRANT_READ_URI_PERMISSION,
            null
        )
    }.getOrDefault(false)
}

internal fun ClipboardSessionController.transcodeImageForCommit(
    context: Context,
    sourceFile: File,
    format: android.graphics.Bitmap.CompressFormat,
    extension: String) : File? = runCatching {
    val bitmap = android.graphics.BitmapFactory.decodeFile(sourceFile.absolutePath) ?: return null
    try {
        val dir = File(context.filesDir, ClipboardStore.IMAGES_DIR_NAME).apply { mkdirs() }
        val prefix = sourceFile.nameWithoutExtension.take(16).ifEmpty { "img" }
        val outFile = File(dir, "commit_compat_${prefix}_${System.nanoTime()}.$extension")
        outFile.outputStream().buffered().use { out ->
            val quality = if (format == android.graphics.Bitmap.CompressFormat.JPEG) 92 else 100
            if (!bitmap.compress(format, quality, out)) return null
        }
        outFile
    } finally {
        bitmap.recycle()
    }
}.getOrNull()
