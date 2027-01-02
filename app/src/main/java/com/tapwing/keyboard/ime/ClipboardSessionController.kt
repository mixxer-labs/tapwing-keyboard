// SPDX-License-Identifier: MIT

package com.tapwing.keyboard.ime

import android.content.ClipData
import android.content.ClipDescription
import android.content.ClipboardManager
import android.content.Context
import android.net.Uri
import android.os.Build
import android.view.inputmethod.EditorInfo
import android.view.inputmethod.InputConnection
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.tapwing.keyboard.R
import com.tapwing.keyboard.clipboard.ClipboardCategory
import com.tapwing.keyboard.clipboard.ClipboardClassifier
import com.tapwing.keyboard.clipboard.ClipboardClip
import com.tapwing.keyboard.clipboard.ClipboardStore
import com.tapwing.keyboard.clipboard.RecentScreenshot
import com.tapwing.keyboard.clipboard.SENSITIVE_CLIP_EXTRA
import com.tapwing.keyboard.clipboard.ScreenshotMonitor
import com.tapwing.keyboard.data.TapwingPrefs
import com.tapwing.keyboard.dictionary.SuggestionEngine
import com.tapwing.keyboard.undo.UndoReason
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import java.io.File

private const val SCREENSHOT_LIFETIME_SEC = 180L
private val WHITESPACE_COLLAPSE_REGEX = Regex("""\s+""")

/**
 * True when the source app marked this clip sensitive via
 * `android.content.extra.IS_SENSITIVE` (Tapwing's own key copies) or the
 * API-33+ `ClipDescription.EXTRA_IS_SENSITIVE`. Marked clips are never
 * persisted; at most they become short-lived masked volatile chips.
 */
internal fun ClipDescription.isMarkedSensitive(): Boolean {
    if (extras?.getBoolean(SENSITIVE_CLIP_EXTRA) == true) return true
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
        extras?.getBoolean(ClipDescription.EXTRA_IS_SENSITIVE) == true
    ) {
        return true
    }
    return false
}

enum class ImagePasteOutcome {
    COMMITTED,
    COPIED_FALLBACK_WITH_OCR,
    COPIED_FALLBACK,
    FAILED
}

/**
 * Coordinates both pure clipboard paste-chip TTL + masked sensitive-vault logic (JVM-testable)
 * and Android system clipboard sync, screenshot caching, image commit, and OCR paste operations.
 *
 * Security guarantee:
 * - Sensitive clips (`IS_SENSITIVE`, detected passwords/IBANs/cards/API keys/JWTs) and 2FA codes
 *   are NEVER written to persistent ClipboardStore or disk.
 * - When enabled, they are held strictly in volatile RAM with a short TTL, displayed masked in
 *   the suggestion strip (including inside password/OTP fields), and immediately wiped on paste,
 *   dismiss, expiry, incognito toggle, view finish, or screen off.
 */
class ClipboardSessionController(
    internal val normalChipLifetimeMs: Long = 3_600_000L,
    internal val sensitiveChipLifetimeMs: Long = 45_000L,
    internal val verificationCodeLifetimeMs: Long = 90_000L
) {
    data class PasteChip(
        val text: String,
        val timestampMs: Long,
        val isVerificationCode: Boolean,
        val isSensitive: Boolean = false,
        val category: ClipboardCategory = ClipboardCategory.TEXT,
        val maskedPreview: String? = null
    ) {
        val isProtected: Boolean get() = isSensitive || isVerificationCode
    }

    var activeChip: PasteChip? = null
        private set

    internal var dismissedTimestampMs: Long = -1L

    @Volatile
    var clipboardStoreRef: ClipboardStore = ClipboardStore(storageFile = null)
        private set
    var clipboardStore by mutableStateOf(clipboardStoreRef)
        private set
    var clipboardReady: Boolean = false
        private set

    var recentScreenshot by mutableStateOf<RecentScreenshot?>(null)
    var pasteSuggestion by mutableStateOf<PasteChip?>(null)
        private set

    internal var lastSyncedClipKey: String? = null
    internal var lastMissingTimestampClipHash: Int? = null
    internal var lastMissingTimestampAssignedMs: Long = 0L
    internal var pasteExpiryJob: Job? = null

    fun onClipboardText(
        text: String,
        timestampMs: Long,
        nowMs: Long,
        isVerificationCode: Boolean,
        isSensitive: Boolean = false
    ): PasteChip? {
        if (text.isBlank() || timestampMs <= dismissedTimestampMs) return activeChip
        val lifetime = lifetimeFor(isVerificationCode, isSensitive)
        if ((nowMs - timestampMs) > lifetime) {
            activeChip = null
            return null
        }
        val category = when {
            isVerificationCode -> ClipboardCategory.CODE
            isSensitive -> ClipboardCategory.TEXT
            else -> ClipboardClassifier.classify(text)
        }
        val masked = if (isSensitive || isVerificationCode) {
            ClipboardClassifier.maskSensitivePreview(text, isVerificationCode)
        } else null
        val chip = PasteChip(
            text = text,
            timestampMs = timestampMs,
            isVerificationCode = isVerificationCode,
            isSensitive = isSensitive,
            category = category,
            maskedPreview = masked
        )
        activeChip = chip
        return chip
    }

    fun dismiss(timestampMs: Long) {
        dismissedTimestampMs = maxOf(dismissedTimestampMs, timestampMs)
        if (activeChip?.timestampMs == timestampMs) {
            activeChip = null
        }
        if (pasteSuggestion?.timestampMs == timestampMs) {
            pasteExpiryJob?.cancel()
            pasteExpiryJob = null
            pasteSuggestion = null
        }
    }

    fun onKeyPressedDismissRegular() {
        val current = activeChip
        if (current != null && !current.isProtected) {
            dismiss(current.timestampMs)
        }
        val shown = pasteSuggestion
        if (shown != null && !shown.isProtected) {
            dismiss(shown.timestampMs)
        }
    }

    fun expireIfNeeded(nowMs: Long): Boolean {
        val current = activeChip ?: return false
        val lifetime = lifetimeFor(current.isVerificationCode, current.isSensitive)
        if ((nowMs - current.timestampMs) > lifetime) {
            activeChip = null
            return true
        }
        return false
    }

    fun clearSensitiveVolatile() {
        if (activeChip?.isProtected == true) {
            activeChip = null
        }
        if (pasteSuggestion?.isProtected == true) {
            pasteExpiryJob?.cancel()
            pasteExpiryJob = null
            pasteSuggestion = null
        }
    }

    fun attachStore(store: ClipboardStore, prefsLoaded: Boolean, prefs: TapwingPrefs) {
        clipboardStoreRef = store
        clipboardStore = store
        clipboardReady = true
        if (prefsLoaded) {
            store.prune(prefs.clipboardRetention, prefs.clipboardMaxItems)
        }
    }

    fun isAllowed(prefsLoaded: Boolean, prefs: TapwingPrefs, privateEditor: Boolean): Boolean =
        clipboardReady && prefsLoaded && prefs.clipboardEnabled && !prefs.incognitoMode && !privateEditor

    fun isSensitiveChipAllowed(prefsLoaded: Boolean, prefs: TapwingPrefs): Boolean =
        prefsLoaded && prefs.clipboardEnabled && !prefs.incognitoMode && prefs.clipboardSensitiveMaskedChip

    fun previewText(): String? {
        val chip = pasteSuggestion ?: return null
        if (chip.isProtected) {
            return chip.maskedPreview ?: ClipboardClassifier.maskSensitivePreview(chip.text, chip.isVerificationCode)
        }
        return chip.text.take(160).replace(WHITESPACE_COLLAPSE_REGEX, " ")
    }

    /**
     * Resolves an optional offline Smart Paste 2.0 offer (tracking-free URL, single-line address,
     * grouped IBAN, or foreign-snippet translate chip) while strictly blocking non-OTP offers in
     * sensitive/private contexts and respecting the 5-minute OTP TTL.
     */
    fun smartPasteOfferFor(
        chip: PasteChip,
        nowMs: Long,
        isPrivateEditor: Boolean,
        activeLocale: String
    ): com.tapwing.keyboard.clipboard.SmartPasteOffer? =
        com.tapwing.keyboard.clipboard.SmartPasteTransform.resolveSmartPasteOffer(
            text = chip.text,
            timestampMs = chip.timestampMs,
            nowMs = nowMs,
            isSensitive = chip.isSensitive,
            isVerificationCode = chip.isVerificationCode,
            isPrivateEditor = isPrivateEditor,
            activeLocale = activeLocale
        )

    fun clearTransientOnViewFinish() {
        pasteExpiryJob?.cancel()
        pasteExpiryJob = null
        pasteSuggestion = null
        if (activeChip?.isProtected == true) {
            activeChip = null
        }
    }

    fun flushIfReady() {
        if (clipboardReady) clipboardStore.flush()
    }

    fun pruneIfReady(prefs: TapwingPrefs) {
        if (clipboardReady) {
            clipboardStore.prune(prefs.clipboardRetention, prefs.clipboardMaxItems)
        }
    }

    internal fun lifetimeFor(isVerificationCode: Boolean, isSensitive: Boolean): Long = when {
        isVerificationCode -> verificationCodeLifetimeMs
        isSensitive -> sensitiveChipLifetimeMs
        else -> normalChipLifetimeMs
    }

    internal fun resolveClipTimestamp(clip: ClipData, contentHash: Int): Long {
        val osTs = clip.description.timestamp
        if (osTs > 0L) return osTs
        if (lastMissingTimestampClipHash == contentHash && lastMissingTimestampAssignedMs > 0L) {
            return lastMissingTimestampAssignedMs
        }
        val now = System.currentTimeMillis()
        lastMissingTimestampClipHash = contentHash
        lastMissingTimestampAssignedMs = now
        return now
    }

    internal fun extractClipText(context: Context, clip: ClipData): String {
        val parts = ArrayList<String>(clip.itemCount)
        for (idx in 0 until clip.itemCount) {
            val item = clip.getItemAt(idx)
            val raw = item.text?.toString()
                ?: runCatching { item.coerceToText(context)?.toString() }.getOrNull()
            if (!raw.isNullOrBlank()) {
                parts.add(raw)
            }
        }
        return parts.joinToString("\n")
    }

    internal fun buildClipSignature(clip: ClipData, extractedText: String): String {
        val firstUri = if (clip.itemCount > 0) clip.getItemAt(0).uri?.toString() else null
        return "${clip.description.timestamp}_${clip.itemCount}_${firstUri ?: ""}_${extractedText.hashCode()}"
    }

    fun syncSystemClipboard(
        context: Context,
        scope: CoroutineScope,
        inputViewActive: Boolean,
        prefsLoaded: Boolean,
        prefs: TapwingPrefs,
        privateEditor: Boolean,
        editorGeneration: Long,
        isCurrentEditor: (Long) -> Boolean,
        updateStrip: Boolean = true
    ) {
        if (!clipboardReady || !prefsLoaded) return
        clipboardStore.syncIfClearedExternally()
        val historyAllowed = isAllowed(prefsLoaded, prefs, privateEditor)
        val sensitiveChipAllowed = isSensitiveChipAllowed(prefsLoaded, prefs)
        if (!historyAllowed && !sensitiveChipAllowed) {
            if (updateStrip) {
                pasteExpiryJob?.cancel()
                pasteExpiryJob = null
                pasteSuggestion = null
            }
            return
        }

        val clip = runCatching { context.getSystemService(ClipboardManager::class.java)?.primaryClip }.getOrNull()
        if (updateStrip && inputViewActive) {
            updatePasteSuggestion(
                context = context,
                scope = scope,
                inputViewActive = inputViewActive,
                historyAllowed = historyAllowed,
                sensitiveChipAllowed = sensitiveChipAllowed,
                explicitClip = clip
            )
        }
        if (clip == null || clip.itemCount == 0) return

        val first = clip.getItemAt(0)
        val isImageClip = first.uri != null && clip.description.hasMimeType("image/*")
        val extractedText = if (isImageClip) "" else extractClipText(context, clip)
        val key = buildClipSignature(clip, extractedText)
        if (key == lastSyncedClipKey) return
        lastSyncedClipKey = key

        val markedSensitive = clip.description.isMarkedSensitive()
        if (markedSensitive) {
            // NEVER persist sensitive system clips to disk or ClipboardStore!
            return
        }
        if (!historyAllowed) return

        val uri = first.uri
        if (isImageClip && uri != null) {
            if (ScreenshotMonitor.isSelfCopiedEvent(uri)) return
            scope.launch {
                val image = ScreenshotMonitor.cacheImageLocally(context, uri) ?: return@launch
                if ((inputViewActive && !isCurrentEditor(editorGeneration)) || !historyAllowed) {
                    image.file.delete()
                    if (lastSyncedClipKey == key) lastSyncedClipKey = null
                    return@launch
                }
                val saved = saveClipboardImage(image, context.getString(R.string.clipboard_copied_image), prefs)
                    ?: return@launch
                val ts = resolveClipTimestamp(clip, uri.toString().hashCode())
                val ageSec = (System.currentTimeMillis() - ts) / 1000L
                if (inputViewActive && key == lastSyncedClipKey && prefs.screenshotSuggestionChip &&
                    ageSec in 0..SCREENSHOT_LIFETIME_SEC
                ) {
                    val file = File(requireNotNull(saved.imagePath))
                    recentScreenshot = RecentScreenshot(
                        uri = ScreenshotMonitor.fileProviderUri(context, file),
                        displayName = saved.text,
                        dateAddedSec = ts / 1000L,
                        localImagePath = file.absolutePath,
                        ocrText = saved.ocrText
                    )
                }
            }
            return
        }

        if (extractedText.isNotBlank()) {
            val isVerificationCode = SuggestionEngine.extractOtpFromClipboard(extractedText) != null
            if (SensitiveEditorGuard.shouldPersistClipboardEntry(
                    isMarkedSensitive = false,
                    isVerificationCode = isVerificationCode,
                    text = extractedText
                )
            ) {
                clipboardStore.addClip(extractedText, prefs.clipboardRetention, prefs.clipboardMaxItems)
            }
        }
    }

    internal fun saveClipboardImage(
        image: ScreenshotMonitor.CachedImage,
        label: String,
        prefs: TapwingPrefs
    ): ClipboardClip? {
        val mime = if (image.file.extension.equals("webp", ignoreCase = true)) "image/webp" else "image/png"
        val saved = clipboardStore.addImageClip(
            imagePath = image.file.path,
            mimeType = mime,
            displayLabel = label,
            retention = prefs.clipboardRetention,
            maxUnpinnedItems = prefs.clipboardMaxItems,
            imageDigest = image.digest
        )
        if (saved == null) image.file.delete()
        return saved
    }

    fun updatePasteSuggestion(
        context: Context,
        scope: CoroutineScope,
        inputViewActive: Boolean,
        historyAllowed: Boolean,
        sensitiveChipAllowed: Boolean = false,
        explicitClip: ClipData? = if (historyAllowed || sensitiveChipAllowed) {
            runCatching { context.getSystemService(ClipboardManager::class.java)?.primaryClip }.getOrNull()
        } else null
    ) {
        pasteExpiryJob?.cancel()
        pasteExpiryJob = null
        val clip = explicitClip
        val next = if ((historyAllowed || sensitiveChipAllowed) && inputViewActive && clip != null &&
            clip.itemCount > 0 && !clip.description.hasMimeType("image/*")
        ) {
            val rawText = extractClipText(context, clip)
            rawText.takeIf { it.isNotBlank() }?.let { text ->
                val timestamp = resolveClipTimestamp(clip, text.hashCode())
                if (timestamp <= dismissedTimestampMs) {
                    null
                } else {
                    val markedSensitive = clip.description.isMarkedSensitive()
                    val detectedSensitive = SensitiveEditorGuard.isSensitiveClipboardText(text)
                    val otpCode = if (!markedSensitive) SuggestionEngine.extractOtpFromClipboard(text) else null
                    val isVerificationCode = otpCode != null
                    val isSensitive = markedSensitive || detectedSensitive
                    val now = System.currentTimeMillis()
                    when {
                        isSensitive -> {
                            if (sensitiveChipAllowed && now - timestamp in 0 until sensitiveChipLifetimeMs) {
                                PasteChip(
                                    text = text,
                                    timestampMs = timestamp,
                                    isVerificationCode = false,
                                    isSensitive = true,
                                    category = ClipboardCategory.TEXT,
                                    maskedPreview = ClipboardClassifier.maskSensitivePreview(text, isVerificationCode = false)
                                )
                            } else null
                        }
                        isVerificationCode -> {
                            // 2FA codes MUST work in OTP/private fields too whenever sensitive masked chip OR normal history is allowed!
                            val allowOtp = sensitiveChipAllowed || historyAllowed
                            if (allowOtp && now - timestamp in 0 until verificationCodeLifetimeMs) {
                                PasteChip(
                                    text = otpCode,
                                    timestampMs = timestamp,
                                    isVerificationCode = true,
                                    isSensitive = false,
                                    category = ClipboardCategory.CODE,
                                    maskedPreview = ClipboardClassifier.maskSensitivePreview(otpCode, isVerificationCode = true)
                                )
                            } else null
                        }
                        historyAllowed && now - timestamp in 0 until normalChipLifetimeMs -> {
                            PasteChip(
                                text = text,
                                timestampMs = timestamp,
                                isVerificationCode = false,
                                isSensitive = false,
                                category = ClipboardClassifier.classify(text),
                                maskedPreview = null
                            )
                        }
                        else -> null
                    }
                }
            }
        } else null

        pasteSuggestion = next
        if (next != null) {
            val lifetime = lifetimeFor(next.isVerificationCode, next.isSensitive)
            pasteExpiryJob = scope.launch {
                delay((next.timestampMs + lifetime - System.currentTimeMillis()).coerceAtLeast(0))
                if (pasteSuggestion == next) {
                    pasteSuggestion = null
                }
            }
        }
    }

    fun pasteFromSuggestion(
        timestamp: Long,
        context: Context,
        scope: CoroutineScope,
        inputViewActive: Boolean,
        historyAllowed: Boolean,
        sensitiveChipAllowed: Boolean,
        autoClearSystemOnSensitive: Boolean,
        commitText: (String) -> Boolean
    ) {
        val shown = pasteSuggestion?.takeIf { it.timestampMs == timestamp } ?: return
        updatePasteSuggestion(
            context = context,
            scope = scope,
            inputViewActive = inputViewActive,
            historyAllowed = historyAllowed,
            sensitiveChipAllowed = sensitiveChipAllowed
        )
        val current = pasteSuggestion ?: return
        if (current.timestampMs != shown.timestampMs || current.text != shown.text) return
        if (commitText(current.text)) {
            dismiss(timestamp)
            if (current.isProtected && autoClearSystemOnSensitive) {
                clearSystemClipboard(context)
            }
        }
    }

    fun clearSystemClipboard(context: Context): Boolean {
        return runCatching {
            val cm = context.getSystemService(ClipboardManager::class.java) ?: return false
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
                cm.clearPrimaryClip()
            } else {
                cm.setPrimaryClip(ClipData.newPlainText("", ""))
            }
            true
        }.getOrDefault(false)
    }

    fun handleScreenshotPasteImage(
        context: Context,
        scope: CoroutineScope,
        shot: RecentScreenshot,
        ic: InputConnection?,
        info: EditorInfo?,
        privateEditor: Boolean,
        prefs: TapwingPrefs,
        editorGeneration: Long,
        isCurrentEditor: (Long) -> Boolean,
        commitOcr: (String) -> Unit
    ) = handleScreenshotPasteImageImpl(context, scope, shot, ic, info, privateEditor, prefs, editorGeneration, isCurrentEditor, commitOcr)

    fun handleScreenshotPasteOcr(
        context: Context,
        scope: CoroutineScope,
        shot: RecentScreenshot,
        privateEditor: Boolean,
        prefs: TapwingPrefs,
        editorGeneration: Long,
        isCurrentEditor: (Long) -> Boolean,
        commitOcr: (String) -> Unit
    ) = handleScreenshotPasteOcrImpl(context, scope, shot, privateEditor, prefs, editorGeneration, isCurrentEditor, commitOcr)

    fun pasteImageClip(
        context: Context,
        clip: ClipboardClip,
        ic: InputConnection?,
        info: EditorInfo?,
        allowed: Boolean,
        commitOcr: (String) -> Unit
    ): ImagePasteOutcome = pasteImageClipImpl(context, clip, ic, info, allowed, commitOcr)

    fun handleClipOcrPaste(
        context: Context,
        scope: CoroutineScope,
        clip: ClipboardClip,
        allowed: Boolean,
        prefs: TapwingPrefs,
        editorGeneration: Long,
        isCurrentEditor: (Long) -> Boolean,
        commitOcr: (String, UndoReason) -> Unit
    ) = handleClipOcrPasteImpl(context, scope, clip, allowed, prefs, editorGeneration, isCurrentEditor, commitOcr)

    fun commitImageToEditor(
        context: Context,
        ic: InputConnection?,
        info: EditorInfo?,
        localPath: String?,
        contentUri: Uri,
        mimeType: String
    ): Boolean = commitImageToEditorImpl(context, ic, info, localPath, contentUri, mimeType)
}
