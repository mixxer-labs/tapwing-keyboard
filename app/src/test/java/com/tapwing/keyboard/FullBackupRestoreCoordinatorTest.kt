// SPDX-License-Identifier: GPL-3.0-or-later

package com.tapwing.keyboard

import com.tapwing.keyboard.clipboard.ClipboardClip
import com.tapwing.keyboard.data.FullBackupArchiveCodec
import com.tapwing.keyboard.data.FullBackupPinnedClip
import com.tapwing.keyboard.data.FullBackupRestoreCoordinator
import com.tapwing.keyboard.data.FullBackupSnippet
import com.tapwing.keyboard.data.TapwingPrefs
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class FullBackupRestoreCoordinatorTest {

    private class FakeDictAdapter(
        var snapshotJson: String = "{\"state\":\"initial\"}",
        var restoreResult: Boolean = true,
        var snippetResult: Boolean = true,
        var rollbackResult: Boolean = true
    ) : FullBackupRestoreCoordinator.DictionaryRestoreAdapter {
        var restoreCalls = 0
        var replaceCalls = 0
        val snippets = mutableListOf<FullBackupSnippet>()

        override fun exportFullSnapshotJson(): String = snapshotJson

        override fun replaceFromFullSnapshotJson(rawJson: String): Boolean {
            replaceCalls++
            if (!rollbackResult) return false
            snapshotJson = rawJson
            snippets.clear()
            return true
        }

        override fun restoreFromExportJson(rawJson: String): Boolean {
            restoreCalls++
            if (!restoreResult) return false
            snapshotJson = rawJson
            return true
        }

        override fun addOrUpdateSnippet(snippet: FullBackupSnippet): Boolean {
            if (!snippetResult) return false
            snippets.removeAll { it.id == snippet.id }
            snippets += snippet
            return true
        }
    }

    private class FakeClipAdapter(
        initial: List<ClipboardClip> = listOf(ClipboardClip("orig", "existing clip", 1L, pinned = true)),
        var addResult: Boolean = true,
        var addThrows: Boolean = false,
        var rollbackResult: Boolean = true
    ) : FullBackupRestoreCoordinator.ClipboardRestoreAdapter {
        val clips = initial.toMutableList()
        var replaceCalls = 0

        override fun snapshotClips(): List<ClipboardClip> = clips.toList()

        override fun replaceSnapshot(clips: List<ClipboardClip>): Boolean {
            replaceCalls++
            if (!rollbackResult) return false
            this.clips.clear()
            this.clips.addAll(clips)
            return true
        }

        override fun addPinnedClip(text: String): Boolean {
            if (addThrows) throw IllegalStateException("disk full")
            if (!addResult) return false
            if (clips.none { it.text == text }) {
                clips += ClipboardClip("clip-${clips.size}", text, 10L, pinned = true)
            }
            return true
        }
    }

    private val pass = "correct horse battery"
    private val prefs = TapwingPrefs(activeLocale = "de", showNumberRow = false)
    private val snippet = FullBackupSnippet("s1", "mfg", "Gruß", "Mit freundlichen Grüßen")
    private val clip = FullBackupPinnedClip("Meeting room B2", 99L)

    @Test
    fun encryptedRoundTripRestoresAllSections() {
        val raw = FullBackupArchiveCodec.exportArchive(
            prefs = prefs,
            dictionaryJson = "{\"customWords\":{\"Tapwing\":5}}",
            snippets = listOf(snippet),
            pinnedClips = listOf(clip),
            passphrase = pass
        ).getOrThrow()
        val dict = FakeDictAdapter()
        val clips = FakeClipAdapter()
        var appliedPrefs: TapwingPrefs? = null

        val result = FullBackupRestoreCoordinator.restore(
            raw = raw,
            passphrase = pass,
            basePrefs = TapwingPrefs(activeLocale = "en", showNumberRow = true),
            dictionaryAdapter = dict,
            clipboardAdapter = clips,
            applyPrefs = {
                appliedPrefs = it
                true
            }
        )
        assertTrue(result is FullBackupRestoreCoordinator.Result.Success)
        val ok = result as FullBackupRestoreCoordinator.Result.Success
        assertTrue(ok.dictionaryRestored)
        assertEquals(1, ok.snippetsRestored)
        assertEquals(1, ok.pinnedClipsRestored)
        assertFalse(ok.wasLegacyUnencrypted)
        assertEquals("de", appliedPrefs?.activeLocale)
        assertFalse(appliedPrefs?.showNumberRow ?: true)
    }

    @Test
    fun legacyUnencryptedImportIsFlaggedExplicitly() {
        val raw = FullBackupArchiveCodec.exportArchive(
            prefs = prefs,
            requireEncryption = false
        ).getOrThrow()
        val result = FullBackupRestoreCoordinator.restore(
            raw = raw,
            passphrase = null,
            basePrefs = TapwingPrefs(),
            dictionaryAdapter = FakeDictAdapter(),
            clipboardAdapter = FakeClipAdapter(),
            applyPrefs = { true }
        )
        assertTrue(result is FullBackupRestoreCoordinator.Result.Success)
        assertTrue((result as FullBackupRestoreCoordinator.Result.Success).wasLegacyUnencrypted)
    }

    @Test
    fun wrongPassphraseAndCorruptedDictionaryPerformZeroMutations() {
        val raw = FullBackupArchiveCodec.exportArchive(prefs = prefs, passphrase = pass).getOrThrow()
        val dict = FakeDictAdapter()
        val clips = FakeClipAdapter()
        var prefsApplied = false

        val wrongPass = FullBackupRestoreCoordinator.restore(
            raw = raw,
            passphrase = "wrong passphrase",
            basePrefs = TapwingPrefs(),
            dictionaryAdapter = dict,
            clipboardAdapter = clips,
            applyPrefs = { prefsApplied = true; true }
        )
        assertTrue(wrongPass is FullBackupRestoreCoordinator.Result.Failed)
        assertEquals(0, dict.restoreCalls)
        assertFalse(prefsApplied)

        val badDict = FullBackupArchiveCodec.exportArchive(
            prefs = prefs,
            dictionaryJson = "{truncated",
            passphrase = pass
        ).getOrThrow()
        val badDictResult = FullBackupRestoreCoordinator.restore(
            raw = badDict,
            passphrase = pass,
            basePrefs = TapwingPrefs(),
            dictionaryAdapter = dict,
            clipboardAdapter = clips,
            applyPrefs = { prefsApplied = true; true }
        )
        assertTrue(badDictResult is FullBackupRestoreCoordinator.Result.Failed)
        assertEquals(0, dict.restoreCalls)
        assertFalse(prefsApplied)
    }

    @Test
    fun dictionaryFailureRollsBackAndNeverReportsSuccess() {
        val raw = FullBackupArchiveCodec.exportArchive(
            prefs = prefs,
            dictionaryJson = "{\"customWords\":{}}",
            passphrase = pass
        ).getOrThrow()
        val dict = FakeDictAdapter(snapshotJson = "{\"state\":\"original\"}", restoreResult = false)
        val result = FullBackupRestoreCoordinator.restore(
            raw = raw,
            passphrase = pass,
            basePrefs = TapwingPrefs(),
            dictionaryAdapter = dict,
            clipboardAdapter = FakeClipAdapter(),
            applyPrefs = { true }
        )
        assertTrue(result is FullBackupRestoreCoordinator.Result.Failed)
        val failed = result as FullBackupRestoreCoordinator.Result.Failed
        assertEquals(FullBackupRestoreCoordinator.RestoreStage.DICTIONARY, failed.stage)
        assertTrue(failed.rolledBack)
        assertEquals("{\"state\":\"original\"}", dict.snapshotJson)
    }

    @Test
    fun clipExceptionRollsBackDictionaryAndClipsToSnapshot() {
        val raw = FullBackupArchiveCodec.exportArchive(
            prefs = prefs,
            dictionaryJson = "{\"customWords\":{\"New\":1}}",
            snippets = listOf(snippet),
            pinnedClips = listOf(clip),
            passphrase = pass
        ).getOrThrow()
        val dict = FakeDictAdapter(snapshotJson = "{\"state\":\"original\"}")
        val clips = FakeClipAdapter(addThrows = true)
        var prefsApplied = false

        val result = FullBackupRestoreCoordinator.restore(
            raw = raw,
            passphrase = pass,
            basePrefs = TapwingPrefs(),
            dictionaryAdapter = dict,
            clipboardAdapter = clips,
            applyPrefs = { prefsApplied = true; true }
        )
        assertTrue(result is FullBackupRestoreCoordinator.Result.Failed)
        val failed = result as FullBackupRestoreCoordinator.Result.Failed
        assertEquals(FullBackupRestoreCoordinator.RestoreStage.PINNED_CLIPS, failed.stage)
        assertTrue(failed.rolledBack)
        assertEquals("{\"state\":\"original\"}", dict.snapshotJson)
        assertTrue(dict.snippets.isEmpty())
        assertEquals(listOf("existing clip"), clips.clips.map { it.text })
        assertFalse(prefsApplied)
    }

    @Test
    fun rollbackFailureReportsPartialFailureHonestly() {
        val raw = FullBackupArchiveCodec.exportArchive(
            prefs = prefs,
            dictionaryJson = "{\"customWords\":{}}",
            pinnedClips = listOf(clip),
            passphrase = pass
        ).getOrThrow()
        val dict = FakeDictAdapter(rollbackResult = false)
        val clips = FakeClipAdapter(addResult = false)

        val result = FullBackupRestoreCoordinator.restore(
            raw = raw,
            passphrase = pass,
            basePrefs = TapwingPrefs(),
            dictionaryAdapter = dict,
            clipboardAdapter = clips,
            applyPrefs = { true }
        )
        assertTrue(result is FullBackupRestoreCoordinator.Result.PartialFailure)
        val partial = result as FullBackupRestoreCoordinator.Result.PartialFailure
        assertEquals(FullBackupRestoreCoordinator.RestoreStage.PINNED_CLIPS, partial.failedStage)
        assertTrue(FullBackupRestoreCoordinator.RestoreStage.DICTIONARY in partial.succeededStages)
    }

    @Test
    fun repeatedImportIsIdempotent() {
        val raw = FullBackupArchiveCodec.exportArchive(
            prefs = prefs,
            dictionaryJson = "{\"customWords\":{\"Tapwing\":1}}",
            snippets = listOf(snippet),
            pinnedClips = listOf(clip),
            passphrase = pass
        ).getOrThrow()
        val dict = FakeDictAdapter()
        val clips = FakeClipAdapter(initial = emptyList())

        val first = FullBackupRestoreCoordinator.restore(raw, pass, TapwingPrefs(), dict, clips) { true }
        val second = FullBackupRestoreCoordinator.restore(raw, pass, TapwingPrefs(), dict, clips) { true }
        assertTrue(first is FullBackupRestoreCoordinator.Result.Success)
        assertTrue(second is FullBackupRestoreCoordinator.Result.Success)
        assertEquals(1, dict.snippets.size)
        assertEquals(1, clips.clips.size)
    }
}
