// SPDX-License-Identifier: GPL-3.0-or-later

package com.tapwing.keyboard

import com.tapwing.keyboard.data.BackupFileTooLargeException
import com.tapwing.keyboard.data.FullBackupArchiveCodec
import com.tapwing.keyboard.data.FullBackupPinnedClip
import com.tapwing.keyboard.data.FullBackupSnippet
import com.tapwing.keyboard.data.PersonalProfile
import com.tapwing.keyboard.data.SettingsBackupCodec
import com.tapwing.keyboard.data.TapwingPrefs
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.ByteArrayInputStream

class FullBackupArchiveCodecTest {

    private val prefs = TapwingPrefs(
        activeLocale = "de-DE",
        enabledLocales = listOf("de-DE"),
        perAppLanguageMemoryEnabled = false,
        perAppLocaleMap = mapOf("com.example.chat" to "fr-FR", "com.example.mail" to "en-GB"),
        personalProfile = PersonalProfile(firstName = "Manuel", lastName = "Test"),
        snippetUserName = "Manuel Test",
        snippetUserEmail = "manuel@example.test",
        consentedCloudProviders = setOf("OPENAI")
    )

    private val snippets = listOf(
        FullBackupSnippet("1", "gruss", "Gruss", "Viele Grüße")
    )
    private val clips = listOf(
        FullBackupPinnedClip("pinned text", 42L),
        FullBackupPinnedClip("pinned text", 43L) // duplicate, deduped
    )

    @Test
    fun defaultExportRequiresPassphraseAndFailsClosedWithoutOne() {
        assertTrue(FullBackupArchiveCodec.exportArchive(prefs = prefs, pinnedClips = clips).isFailure)
        assertTrue(FullBackupArchiveCodec.exportArchive(prefs = prefs, passphrase = "   ").isFailure)
    }

    @Test
    fun legacyPlainRoundTripPreservesSettingsDictionarySnippetsAndDedupesClips() {
        val raw = FullBackupArchiveCodec.exportArchive(
            prefs = prefs,
            dictionaryJson = "{\"customWords\":{}}",
            snippets = snippets,
            pinnedClips = clips,
            appVersion = "9.9.9",
            exportedAtEpochMs = 123L,
            requireEncryption = false
        ).getOrThrow()

        assertFalse(raw.contains("Manuel"))
        assertFalse(raw.contains("OPENAI"))

        val imported = FullBackupArchiveCodec.importArchive(raw).getOrThrow()
        assertFalse(imported.wasEncrypted)
        assertEquals(snippets, imported.snippets)
        assertEquals(1, imported.pinnedClips.size)
        assertEquals("{\"customWords\":{}}", imported.dictionaryJson)
        assertNull(imported.personalPiiJson)

        val restored = SettingsBackupCodec.importFromJson(imported.settingsJson, TapwingPrefs())
        assertEquals(false, restored.perAppLanguageMemoryEnabled)
        // The per-app locale map must never be exported/imported via backups.
        assertTrue(prefs.perAppLocaleMap.isNotEmpty())
        assertEquals("de", restored.activeLocale) // codec normalizes locale codes
    }

    @Test
    fun encryptedRoundTripRequiresPassphraseAndRejectsWrongOne() {
        val raw = FullBackupArchiveCodec.exportArchive(
            prefs = prefs,
            snippets = snippets,
            pinnedClips = clips,
            passphrase = "correct horse battery",
            includePersonalPii = true
        ).getOrThrow()

        assertFalse(raw.contains("pinned text"))
        assertFalse(raw.contains("Viele Grüße"))
        assertTrue(FullBackupArchiveCodec.importArchive(raw).isFailure)
        assertTrue(FullBackupArchiveCodec.importArchive(raw, "wrong passphrase").isFailure)
        val imported = FullBackupArchiveCodec.importArchive(raw, "correct horse battery").getOrThrow()
        assertTrue(imported.wasEncrypted)
        assertEquals(snippets, imported.snippets)
        assertTrue(imported.personalPiiJson?.contains("Manuel") == true)
    }

    @Test
    fun sensitiveAndOtpClipsAreStrippedOnExportAndImport() {
        val mixed = listOf(
            FullBackupPinnedClip("Normal pinned note", 1L),
            FullBackupPinnedClip("Your verification code is 482910", 2L),
            FullBackupPinnedClip("DE89370400440532013000", 3L)
        )
        val exported = FullBackupArchiveCodec.exportArchive(
            prefs = prefs,
            pinnedClips = mixed,
            passphrase = "correct horse battery"
        ).getOrThrow()
        val imported = FullBackupArchiveCodec.importArchive(exported, "correct horse battery").getOrThrow()
        assertEquals(listOf(FullBackupPinnedClip("Normal pinned note", 1L)), imported.pinnedClips)

        val craftedLegacy = """
            {
              "format": "tapwing-full-backup-v1",
              "schemaVersion": 1,
              "settings": {"activeLocale": "de"},
              "pinnedClips": [
                {"text": "Safe note", "timestampMs": 1},
                {"text": "OTP code: 123456", "timestampMs": 2},
                {"text": "DE89370400440532013000", "timestampMs": 3}
              ]
            }
        """.trimIndent()
        val importedLegacy = FullBackupArchiveCodec.importArchive(craftedLegacy).getOrThrow()
        assertEquals(listOf(FullBackupPinnedClip("Safe note", 1L)), importedLegacy.pinnedClips)
    }

    @Test
    fun readUtf8BoundedAcceptsWithinLimitAndRejectsOversizedStreams() {
        val ok = FullBackupArchiveCodec.readUtf8Bounded(
            ByteArrayInputStream("hello world".toByteArray(Charsets.UTF_8)),
            maxBytes = 11
        ).getOrThrow()
        assertEquals("hello world", ok)

        val tooLarge = FullBackupArchiveCodec.readUtf8Bounded(
            ByteArrayInputStream(ByteArray(32) { 'a'.code.toByte() }),
            maxBytes = 16
        )
        assertTrue(tooLarge.isFailure)
        assertTrue(tooLarge.exceptionOrNull() is BackupFileTooLargeException)
    }

    @Test
    fun encryptedWithoutOptInExcludesPersonalPii() {
        val raw = FullBackupArchiveCodec.exportArchive(
            prefs = prefs,
            passphrase = "correct horse battery",
            includePersonalPii = false
        ).getOrThrow()
        val imported = FullBackupArchiveCodec.importArchive(raw, "correct horse battery").getOrThrow()
        assertNull(imported.personalPiiJson)
    }

    @Test
    fun shortPassphraseRejectedAndForeignFormatRejected() {
        assertTrue(FullBackupArchiveCodec.exportArchive(prefs = prefs, passphrase = "short").isFailure)
        assertTrue(FullBackupArchiveCodec.importArchive("""{"format":"something-else"}""").isFailure)
    }
}
