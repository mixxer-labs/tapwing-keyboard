// SPDX-License-Identifier: GPL-3.0-or-later

package com.tapwing.keyboard.data

import android.content.Context
import androidx.core.content.ContextCompat
import java.io.File
import java.util.UUID

/**
 * Tracks a per-installation random ID and Android Auto Backup restore marker inside
 * device-protected `noBackupFilesDir` (Direct-Boot safe and NEVER backed up by the OS).
 *
 * Used to guarantee that cloud provider consents and cloud context/vocabulary/fallback
 * flags are automatically reset whenever preferences are restored onto a fresh install
 * or a different device (A03), while preserving consents during in-place upgrades.
 */
object InstallIdentityGuard {

    private const val INSTALL_ID_FILE = "tapwing_install_id"
    private const val RESTORE_MARKER_FILE = "tapwing_pending_restore_consent_reset"

    internal fun shouldResetRestoredCloudConsents(
        storedConsentInstallId: String?,
        currentInstallId: String,
        pendingRestoreMarkerPresent: Boolean
    ): Boolean = pendingRestoreMarkerPresent ||
        (!storedConsentInstallId.isNullOrBlank() && storedConsentInstallId != currentInstallId)

    internal fun sanitizeRestoredCloudConsents(prefs: TapwingPrefs): TapwingPrefs =
        prefs.copy(
            consentedCloudProviders = emptySet(),
            voiceCloudSendContext = false,
            voiceCloudSendVocabulary = false,
            voiceAllowSystemSpeechFallback = false
        )

    private fun noBackupDir(context: Context): File {
        val appCtx = context.applicationContext
        val targetCtx = ContextCompat.createDeviceProtectedStorageContext(appCtx) ?: appCtx
        return targetCtx.noBackupFilesDir
    }

    @Synchronized
    fun getOrCreateInstallId(context: Context): String {
        val file = File(noBackupDir(context), INSTALL_ID_FILE)
        val existing = runCatching {
            if (file.isFile) file.readText(Charsets.UTF_8).trim() else ""
        }.getOrDefault("")
        if (existing.isNotEmpty()) return existing
        val generated = UUID.randomUUID().toString()
        runCatching {
            file.parentFile?.mkdirs()
            file.writeText(generated, Charsets.UTF_8)
        }
        return generated
    }

    @Synchronized
    fun markRestoreCompleted(context: Context) {
        runCatching {
            val marker = File(noBackupDir(context), RESTORE_MARKER_FILE)
            marker.parentFile?.mkdirs()
            marker.writeText(System.currentTimeMillis().toString(), Charsets.UTF_8)
        }
    }

    @Synchronized
    fun isRestoreMarkerPresent(context: Context): Boolean = runCatching {
        File(noBackupDir(context), RESTORE_MARKER_FILE).isFile
    }.getOrDefault(false)

    @Synchronized
    fun clearRestoreMarker(context: Context) {
        runCatching {
            val marker = File(noBackupDir(context), RESTORE_MARKER_FILE)
            if (marker.exists()) {
                marker.delete()
            }
        }
    }
}
