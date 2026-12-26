// SPDX-License-Identifier: GPL-3.0-or-later

package com.tapwing.keyboard.data

import com.tapwing.keyboard.clipboard.ClipboardClip
import org.json.JSONObject

/**
 * Coordinates pre-validated, snapshot-backed, rollback-capable restore for full Tapwing
 * backups (A02) so failures never silently report success or leave partial unannounced mutations.
 */
object FullBackupRestoreCoordinator {

    enum class RestoreStage {
        ARCHIVE,
        SETTINGS_VALIDATION,
        DICTIONARY_VALIDATION,
        DICTIONARY,
        SNIPPETS,
        PINNED_CLIPS,
        SETTINGS
    }

    interface DictionaryRestoreAdapter {
        fun exportFullSnapshotJson(): String
        fun replaceFromFullSnapshotJson(rawJson: String): Boolean
        fun restoreFromExportJson(rawJson: String): Boolean
        fun addOrUpdateSnippet(snippet: FullBackupSnippet): Boolean
    }

    interface ClipboardRestoreAdapter {
        fun snapshotClips(): List<ClipboardClip>
        fun replaceSnapshot(clips: List<ClipboardClip>): Boolean
        fun addPinnedClip(text: String): Boolean
    }

    sealed interface Result {
        data class Success(
            val restoredSettings: TapwingPrefs,
            val dictionaryRestored: Boolean,
            val snippetsRestored: Int,
            val pinnedClipsRestored: Int,
            val wasLegacyUnencrypted: Boolean
        ) : Result

        data class Failed(
            val stage: RestoreStage,
            val message: String,
            val rolledBack: Boolean
        ) : Result

        data class PartialFailure(
            val succeededStages: List<RestoreStage>,
            val failedStage: RestoreStage,
            val message: String
        ) : Result
    }

    fun restore(
        raw: String,
        passphrase: String?,
        basePrefs: TapwingPrefs,
        dictionaryAdapter: DictionaryRestoreAdapter?,
        clipboardAdapter: ClipboardRestoreAdapter?,
        applyPrefs: (TapwingPrefs) -> Boolean
    ): Result {
        // 1) Pre-validate archive, settings JSON, and optional dictionary JSON before any mutation.
        val imported = FullBackupArchiveCodec.importArchive(raw, passphrase).getOrElse { err ->
            return Result.Failed(
                stage = RestoreStage.ARCHIVE,
                message = err.message ?: "Invalid backup archive",
                rolledBack = true
            )
        }
        val restoredPrefs = runCatching {
            SettingsBackupCodec.importFromJson(imported.settingsJson, basePrefs)
        }.getOrElse { err ->
            return Result.Failed(
                stage = RestoreStage.SETTINGS_VALIDATION,
                message = err.message ?: "Invalid settings section",
                rolledBack = true
            )
        }
        val dictionaryJson = imported.dictionaryJson
        if (dictionaryJson != null) {
            val validDict = runCatching { JSONObject(dictionaryJson) }.isSuccess
            if (!validDict) {
                return Result.Failed(
                    stage = RestoreStage.DICTIONARY_VALIDATION,
                    message = "Invalid dictionary JSON",
                    rolledBack = true
                )
            }
        }

        // 2) Capture rollback snapshots before applying any mutation.
        val dictSnapshot = if (dictionaryAdapter != null && (dictionaryJson != null || imported.snippets.isNotEmpty())) {
            runCatching { dictionaryAdapter.exportFullSnapshotJson() }.getOrElse { err ->
                return Result.Failed(
                    stage = RestoreStage.DICTIONARY,
                    message = err.message ?: "Failed to snapshot dictionary",
                    rolledBack = true
                )
            }
        } else null

        val clipSnapshot = if (clipboardAdapter != null && imported.pinnedClips.isNotEmpty()) {
            runCatching { clipboardAdapter.snapshotClips() }.getOrElse { err ->
                return Result.Failed(
                    stage = RestoreStage.PINNED_CLIPS,
                    message = err.message ?: "Failed to snapshot clipboard",
                    rolledBack = true
                )
            }
        } else null

        val succeeded = mutableListOf<RestoreStage>()
        var dictTouched = false
        var clipsTouched = false

        fun rollbackOrPartial(stage: RestoreStage, message: String): Result {
            var rollbackOk = true
            if (clipsTouched && clipboardAdapter != null && clipSnapshot != null) {
                rollbackOk = runCatching { clipboardAdapter.replaceSnapshot(clipSnapshot) }.getOrDefault(false) && rollbackOk
            }
            if (dictTouched && dictionaryAdapter != null && dictSnapshot != null) {
                rollbackOk = runCatching { dictionaryAdapter.replaceFromFullSnapshotJson(dictSnapshot) }.getOrDefault(false) && rollbackOk
            }
            return if (rollbackOk) {
                Result.Failed(stage = stage, message = message, rolledBack = true)
            } else {
                Result.PartialFailure(succeededStages = succeeded.toList(), failedStage = stage, message = message)
            }
        }

        // 3) Apply dictionary (merge so existing learned vocabulary is preserved on import;
        //    on any later failure, rollback replaces state completely with dictSnapshot).
        var dictRestored = false
        if (dictionaryAdapter != null && dictionaryJson != null) {
            dictTouched = true
            val ok = runCatching { dictionaryAdapter.restoreFromExportJson(dictionaryJson) }.getOrDefault(false)
            if (!ok) {
                return rollbackOrPartial(RestoreStage.DICTIONARY, "Dictionary restore failed")
            }
            dictRestored = true
            succeeded += RestoreStage.DICTIONARY
        }

        // 4) Apply snippets.
        var snippetsRestored = 0
        if (dictionaryAdapter != null && imported.snippets.isNotEmpty()) {
            dictTouched = true
            for (snippet in imported.snippets) {
                val ok = runCatching { dictionaryAdapter.addOrUpdateSnippet(snippet) }.getOrDefault(false)
                if (!ok) {
                    return rollbackOrPartial(RestoreStage.SNIPPETS, "Snippet restore failed: ${snippet.trigger}")
                }
                snippetsRestored++
            }
            succeeded += RestoreStage.SNIPPETS
        }

        // 5) Apply non-sensitive pinned clips.
        var clipsRestored = 0
        if (clipboardAdapter != null && imported.pinnedClips.isNotEmpty()) {
            clipsTouched = true
            for (clip in imported.pinnedClips) {
                val ok = runCatching { clipboardAdapter.addPinnedClip(clip.text) }.getOrDefault(false)
                if (!ok) {
                    return rollbackOrPartial(RestoreStage.PINNED_CLIPS, "Pinned clip restore failed")
                }
                clipsRestored++
            }
            succeeded += RestoreStage.PINNED_CLIPS
        }

        // 6) Apply settings last.
        val settingsOk = runCatching { applyPrefs(restoredPrefs) }.getOrDefault(false)
        if (!settingsOk) {
            return rollbackOrPartial(RestoreStage.SETTINGS, "Settings restore failed")
        }
        succeeded += RestoreStage.SETTINGS

        return Result.Success(
            restoredSettings = restoredPrefs,
            dictionaryRestored = dictRestored,
            snippetsRestored = snippetsRestored,
            pinnedClipsRestored = clipsRestored,
            wasLegacyUnencrypted = !imported.wasEncrypted
        )
    }
}
