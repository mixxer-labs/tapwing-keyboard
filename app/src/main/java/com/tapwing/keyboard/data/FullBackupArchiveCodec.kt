// SPDX-License-Identifier: GPL-3.0-or-later

package com.tapwing.keyboard.data

import com.tapwing.keyboard.BuildConfig
import com.tapwing.keyboard.dictionary.SuggestionEngine
import com.tapwing.keyboard.ime.SensitiveEditorGuard
import org.json.JSONArray
import org.json.JSONObject
import java.io.ByteArrayOutputStream
import java.io.InputStream

data class FullBackupSnippet(
    val id: String,
    val trigger: String,
    val title: String,
    val body: String
)

data class FullBackupPinnedClip(
    val text: String,
    val timestampMs: Long
)

class BackupFileTooLargeException(val maxBytes: Int) :
    IllegalArgumentException("Backup file exceeds maximum allowed size ($maxBytes bytes)")

/**
 * Unified one-file full backup (Issue #250, A02): non-secret settings
 * ([SettingsBackupCodec]), the custom dictionary export, snippets and pinned
 * non-sensitive text clips in a single versioned JSON document.
 *
 * Privacy rules, enforced by construction:
 * - Full exports require passphrase encryption by default (`requireEncryption = true`)
 *   using [ProfileEncryptionCodec] (PBKDF2WithHmacSHA256 + AES-256-GCM).
 * - Settings are exported through [SettingsBackupCodec], which never writes
 *   API keys, cloud consents, non-local system speech consent, or personal PII.
 * - Only non-sensitive pinned text clips are included (unpinned history and
 *   sensitive/OTP clips are filtered on both export and import).
 * - Personal PII (personal profile, snippet name/email) is included only
 *   when the caller explicitly opts in AND the archive is passphrase encrypted.
 * - Stream reads are strictly bounded via [readUtf8Bounded] before JSON parsing.
 */
object FullBackupArchiveCodec {

    const val FORMAT_ID = "tapwing-full-backup-v1"
    const val SCHEMA_VERSION = 1

    const val MAX_SETTINGS_BACKUP_BYTES = 2 * 1024 * 1024 // 2 MiB
    const val MAX_FULL_BACKUP_BYTES = 10 * 1024 * 1024 // 10 MiB
    const val MIN_PASSPHRASE_LENGTH = 8

    private const val READ_BUFFER_BYTES = 8 * 1024
    private const val MAX_SNIPPETS = 500
    private const val MAX_PINNED_CLIPS = 200
    private const val MAX_TEXT_LENGTH = 4096

    data class ImportedArchive(
        val settingsJson: String,
        val dictionaryJson: String?,
        val snippets: List<FullBackupSnippet>,
        val pinnedClips: List<FullBackupPinnedClip>,
        /** Personal PII, present only for encrypted opt-in archives. */
        val personalPiiJson: String?,
        val wasEncrypted: Boolean = false
    )

    fun readUtf8Bounded(inputStream: InputStream, maxBytes: Int): Result<String> = runCatching {
        require(maxBytes > 0) { "maxBytes must be positive" }
        val buffer = ByteArray(READ_BUFFER_BYTES)
        val out = ByteArrayOutputStream()
        var total = 0
        while (true) {
            val read = inputStream.read(buffer)
            if (read < 0) break
            total += read
            if (total > maxBytes) {
                throw BackupFileTooLargeException(maxBytes)
            }
            out.write(buffer, 0, read)
        }
        String(out.toByteArray(), Charsets.UTF_8)
    }

    internal fun isAllowedBackupClipText(text: String): Boolean =
        text.isNotBlank() &&
            !SensitiveEditorGuard.isSensitiveClipboardText(text) &&
            SuggestionEngine.extractOtpFromClipboard(text) == null

    fun exportArchive(
        prefs: TapwingPrefs,
        dictionaryJson: String? = null,
        snippets: List<FullBackupSnippet> = emptyList(),
        pinnedClips: List<FullBackupPinnedClip> = emptyList(),
        appVersion: String = BuildConfig.VERSION_NAME,
        exportedAtEpochMs: Long = System.currentTimeMillis(),
        passphrase: String? = null,
        includePersonalPii: Boolean = false,
        requireEncryption: Boolean = true
    ): Result<String> = runCatching {
        val cleanPass = passphrase?.trim().orEmpty()
        val encrypted = cleanPass.isNotEmpty()
        if (requireEncryption && !encrypted) {
            throw IllegalArgumentException("Passphrase encryption is required for full backup export")
        }
        require(!encrypted || cleanPass.length >= MIN_PASSPHRASE_LENGTH) {
            "Passphrase must be at least $MIN_PASSPHRASE_LENGTH characters"
        }
        val root = JSONObject().apply {
            put("format", FORMAT_ID)
            put("schemaVersion", SCHEMA_VERSION)
            put("exportedAtEpochMs", exportedAtEpochMs)
            put("appVersion", appVersion.trim().ifEmpty { BuildConfig.VERSION_NAME })
            put("settings", SettingsBackupCodec.exportSettingsJson(prefs))
            if (!dictionaryJson.isNullOrBlank()) put("dictionaryJson", dictionaryJson)
            put("snippets", JSONArray().apply {
                snippets
                    .filter { it.trigger.isNotBlank() && it.body.isNotBlank() }
                    .take(MAX_SNIPPETS)
                    .forEach { s ->
                        put(JSONObject().apply {
                            put("id", s.id)
                            put("trigger", s.trigger.take(MAX_TEXT_LENGTH))
                            put("title", s.title.take(MAX_TEXT_LENGTH))
                            put("body", s.body.take(MAX_TEXT_LENGTH))
                        })
                    }
            })
            put("pinnedClips", JSONArray().apply {
                pinnedClips
                    .filter { isAllowedBackupClipText(it.text) }
                    .distinctBy { it.text }
                    .take(MAX_PINNED_CLIPS)
                    .forEach { c ->
                        put(JSONObject().apply {
                            put("text", c.text.take(MAX_TEXT_LENGTH))
                            put("timestampMs", c.timestampMs)
                        })
                    }
            })
            if (encrypted && includePersonalPii) {
                put("personal", JSONObject().apply {
                    put("personalProfile", JSONObject(prefs.personalProfile.toJson()))
                    put("snippetUserName", prefs.snippetUserName)
                    put("snippetUserEmail", prefs.snippetUserEmail)
                })
            }
        }
        val plain = root.toString(2)
        if (encrypted) {
            ProfileEncryptionCodec.encryptProfileJson(plain, cleanPass, "Tapwing full backup")
                .getOrThrow()
        } else {
            plain
        }
    }

    fun importArchive(raw: String, passphrase: String? = null): Result<ImportedArchive> = runCatching {
        if (raw.toByteArray(Charsets.UTF_8).size > MAX_FULL_BACKUP_BYTES) {
            throw BackupFileTooLargeException(MAX_FULL_BACKUP_BYTES)
        }
        val wasEncrypted = ProfileEncryptionCodec.isEncryptedProfile(raw)
        val plain = if (wasEncrypted) {
            require(!passphrase.isNullOrBlank()) { "Passphrase required for encrypted backup" }
            ProfileEncryptionCodec.decryptProfileJson(raw, passphrase).getOrThrow()
        } else {
            raw
        }
        val root = JSONObject(plain)
        require(root.optString("format") == FORMAT_ID) { "Unsupported full backup format" }
        require(root.optInt("schemaVersion", SCHEMA_VERSION) in 1..SCHEMA_VERSION) {
            "Unsupported full backup schema version"
        }
        val settingsObj = root.getJSONObject("settings")
        val dictJson = root.optString("dictionaryJson").takeIf { it.isNotBlank() }
        if (dictJson != null) {
            // Pre-validate dictionary JSON before any caller mutates state.
            JSONObject(dictJson)
        }
        val snippets = buildList {
            val arr = root.optJSONArray("snippets") ?: return@buildList
            for (i in 0 until arr.length()) {
                val o = arr.optJSONObject(i) ?: continue
                val trigger = o.optString("trigger").trim()
                val body = o.optString("body")
                if (trigger.isNotEmpty() && body.isNotBlank()) {
                    add(
                        FullBackupSnippet(
                            id = o.optString("id").ifBlank { "snippet-$i" },
                            trigger = trigger,
                            title = o.optString("title"),
                            body = body
                        )
                    )
                }
            }
        }.take(MAX_SNIPPETS)
        val clips = buildList {
            val arr = root.optJSONArray("pinnedClips") ?: return@buildList
            for (i in 0 until arr.length()) {
                val o = arr.optJSONObject(i) ?: continue
                val text = o.optString("text")
                if (isAllowedBackupClipText(text)) {
                    add(FullBackupPinnedClip(text, o.optLong("timestampMs", 0L)))
                }
            }
        }.distinctBy { it.text }.take(MAX_PINNED_CLIPS)
        ImportedArchive(
            settingsJson = settingsObj.toString(),
            dictionaryJson = dictJson,
            snippets = snippets,
            pinnedClips = clips,
            personalPiiJson = if (wasEncrypted) root.optJSONObject("personal")?.toString() else null,
            wasEncrypted = wasEncrypted
        )
    }
}
