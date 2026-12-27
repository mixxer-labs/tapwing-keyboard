// SPDX-License-Identifier: GPL-3.0-or-later

package com.tapwing.keyboard

import android.security.keystore.KeyPermanentlyInvalidatedException
import android.text.InputType
import android.view.inputmethod.ExtractedText
import android.view.inputmethod.InputConnection
import com.sun.net.httpserver.HttpServer
import com.tapwing.keyboard.ai.AiModelCatalog
import com.tapwing.keyboard.ai.CleanupPromptBuilder
import com.tapwing.keyboard.ai.CloudAiClient
import com.tapwing.keyboard.ai.CloudAiResult
import com.tapwing.keyboard.ai.CloudPromptParts
import com.tapwing.keyboard.ai.DistributionCapabilities
import com.tapwing.keyboard.stt.CloudRateLimitTracker
import com.tapwing.keyboard.ai.ConnectionPreWarmer
import com.tapwing.keyboard.ai.LocalModelCatalog
import com.tapwing.keyboard.ai.LocalModelKind
import com.tapwing.keyboard.ai.LocalModelManager
import com.tapwing.keyboard.ai.LocalWritingAssistant
import com.tapwing.keyboard.ai.NativeEngineSlotController
import com.tapwing.keyboard.ai.NativeModelMemoryGuard
import com.tapwing.keyboard.ai.NativeModelSlot
import com.tapwing.keyboard.ai.CloudConsent
import com.tapwing.keyboard.ai.WritingAction
import com.tapwing.keyboard.ai.WritingToolsEngine
import com.tapwing.keyboard.ai.WritingToolsOutput
import com.tapwing.keyboard.data.SecureKeyStorage
import com.tapwing.keyboard.dictionary.AdaptiveDictionaryStore
import com.tapwing.keyboard.ime.EditorSessionSnapshot
import com.tapwing.keyboard.ime.TextInputCoordinator
import com.tapwing.keyboard.ime.WritingToolsCoordinator
import com.tapwing.keyboard.ui.keyboard.KeyboardPanelMode
import com.tapwing.keyboard.undo.UndoManager
import com.tapwing.keyboard.undo.UndoReason
import com.tapwing.keyboard.data.AiProviderType
import com.tapwing.keyboard.data.AndroidKeyStoreFileCodec
import com.tapwing.keyboard.data.CloudTransparencyLog
import com.tapwing.keyboard.data.DialectProfile
import com.tapwing.keyboard.data.EncryptedFileStore
import com.tapwing.keyboard.data.LocalDataWiper
import com.tapwing.keyboard.data.PersonalProfile
import com.tapwing.keyboard.data.PersonalProfileStorage
import com.tapwing.keyboard.data.PlaintextPassThroughCodec
import com.tapwing.keyboard.data.QuickBarAction
import com.tapwing.keyboard.data.SettingsBackupCodec
import com.tapwing.keyboard.data.SmartFieldType
import com.tapwing.keyboard.data.TapwingPrefs
import com.tapwing.keyboard.data.TextEncryptionCodec
import com.tapwing.keyboard.data.TypingStats
import com.tapwing.keyboard.data.TypingStatsStore
import com.tapwing.keyboard.data.VoiceDictationMode
import com.tapwing.keyboard.data.ZeroPiiDiagnosticInput
import com.tapwing.keyboard.data.ZeroPiiDiagnosticReport
import com.tapwing.keyboard.ime.EditorSessionController
import com.tapwing.keyboard.ime.InputConnectionTextTarget
import com.tapwing.keyboard.ime.SmartFieldDetector
import com.tapwing.keyboard.ime.WritingTarget
import com.tapwing.keyboard.ime.firstGraphemeClusterLength
import com.tapwing.keyboard.ime.lastGraphemeClusterLength
import com.tapwing.keyboard.ime.lastGraphemeCodePointCount
import com.tapwing.keyboard.ime.readLastBlockTarget
import com.tapwing.keyboard.ime.readUndoAnchor
import com.tapwing.keyboard.ime.readWritingTarget
import com.tapwing.keyboard.ime.replaceEditorText
import com.tapwing.keyboard.ime.safeBatchEdit
import com.tapwing.keyboard.ime.safeCommitText
import com.tapwing.keyboard.ime.safeDeleteBeforeText
import com.tapwing.keyboard.ime.safeDeleteLastGrapheme
import com.tapwing.keyboard.ime.safeDeleteSurroundingCodePoints
import com.tapwing.keyboard.ime.safeFinishComposingText
import com.tapwing.keyboard.ime.safeGetSelectedText
import com.tapwing.keyboard.ime.safeGetSurroundingSnapshot
import com.tapwing.keyboard.ime.safeGetTextAfterCursor
import com.tapwing.keyboard.ime.safeGetTextBeforeCursor
import com.tapwing.keyboard.ime.safePerformContextMenuAction
import com.tapwing.keyboard.ime.safePerformEditorAction
import com.tapwing.keyboard.ime.safeSetSelection
import com.tapwing.keyboard.ime.trimLeadingPartialGrapheme
import com.tapwing.keyboard.stt.AppStyleProfile
import com.tapwing.keyboard.stt.AsrRequest
import com.tapwing.keyboard.stt.AsrResult
import com.tapwing.keyboard.stt.AudioInput
import com.tapwing.keyboard.stt.DirectAudioProtocol
import com.tapwing.keyboard.stt.DirectTranscription
import com.tapwing.keyboard.stt.SttAction
import com.tapwing.keyboard.stt.TextProcessRequest
import com.tapwing.keyboard.stt.TextProcessResult
import com.tapwing.keyboard.ui.keyboard.KeyboardFieldContext
import com.tapwing.keyboard.voice.DictationFieldCategory
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File
import java.lang.reflect.Proxy
import java.net.InetSocketAddress
import java.nio.charset.StandardCharsets
import java.util.Locale
import java.util.concurrent.atomic.AtomicInteger


internal fun fakeSecureKeyStorage(unlocked: () -> Boolean = { true }): Pair<SecureKeyStorage, MutableMap<String, String?>> {
        val backing = mutableMapOf<String, String?>()
        val kv = object : SecureKeyStorage.KvStore {
            override fun getAll(): Map<String, *> = backing.toMap()
            override fun getString(key: String): String? = backing[key]
            override fun putStrings(values: Map<String, String?>) {
                values.forEach { (k, v) -> if (v == null) backing.remove(k) else backing[k] = v }
            }
        }
        val cipher = object : SecureKeyStorage.CipherBackend {
            override fun encrypt(plainText: String): Pair<String, String> = "ENC:$plainText" to "IV"
            override fun decrypt(cipherB64: String, ivB64: String): String = cipherB64.removePrefix("ENC:")
        }
        return SecureKeyStorage(isUnlocked = unlocked, kvStore = kv, cipherBackend = cipher) to backing
    }


@OptIn(ExperimentalCoroutinesApi::class)
class StorageAndPrivacyEdgesTest {

    @get:Rule
    val tempFolder = TemporaryFolder()

    // =========================================================================
    // data/EncryptedFileStore.kt, ZeroPiiDiagnosticReport.kt, TypingStatsStore.kt,
    // CloudTransparencyLog.kt, LocalDataWiper.kt, PersonalProfileStorage.kt,
    // SettingsBackupCodec.kt, PersonalProfile.kt
    // =========================================================================

    @Test
    fun encryptedFileStore_handlesPlaintextLegacyAndFailurePaths() {
        assertEquals("abc", PlaintextPassThroughCodec.encrypt("abc"))
        assertEquals("abc", PlaintextPassThroughCodec.decrypt("abc"))
        assertFalse(PlaintextPassThroughCodec.needsMigration("abc"))

        val missing = File(tempFolder.root, "missing.json")
        assertNull(EncryptedFileStore.readDecrypted(missing, PlaintextPassThroughCodec))

        val empty = tempFolder.newFile("empty.json")
        assertNull(EncryptedFileStore.readDecrypted(empty, PlaintextPassThroughCodec))

        val legacyCodec = object : TextEncryptionCodec {
            override fun encrypt(plaintext: String): String = "ENC:$plaintext"
            override fun decrypt(raw: String): String? =
                if (raw.startsWith("BAD")) null else raw.removePrefix("ENC:")
            override fun needsMigration(raw: String): Boolean = !raw.startsWith("ENC:")
        }
        val legacyFile = tempFolder.newFile("legacy.json").apply { writeText("{\"a\":1}") }
        val dec = EncryptedFileStore.readDecrypted(legacyFile, legacyCodec)
        assertNotNull(dec)
        assertEquals("{\"a\":1}", dec?.plaintext)
        assertTrue(dec?.wasLegacyPlaintext == true)

        val badFile = tempFolder.newFile("bad.json").apply { writeText("BAD") }
        assertNull(EncryptedFileStore.readDecrypted(badFile, legacyCodec))

        val target = File(tempFolder.root, "out.json")
        assertTrue(EncryptedFileStore.writeEncryptedAtomically(target, "secret", legacyCodec, "enc-"))
        assertEquals("ENC:secret", target.readText())

        val failingCodec = object : TextEncryptionCodec {
            override fun encrypt(plaintext: String): String = error("boom")
            override fun decrypt(raw: String): String? = null
        }
        assertFalse(EncryptedFileStore.writeEncryptedAtomically(target, "secret", failingCodec, "enc-"))

        val ksCodec = AndroidKeyStoreFileCodec("unused_alias")
        assertTrue(ksCodec.needsMigration("{\"plain\":true}"))
        assertFalse(ksCodec.needsMigration("${AndroidKeyStoreFileCodec.PREFIX}iv:ct"))
        assertNull(ksCodec.decrypt("   "))
        assertEquals("{\"plain\":true}", ksCodec.decrypt("{\"plain\":true}"))
        assertNull(ksCodec.decrypt("${AndroidKeyStoreFileCodec.PREFIX}missingcolon"))
        assertNull(ksCodec.decrypt("${AndroidKeyStoreFileCodec.PREFIX}:ct"))
    }

    @Test
    fun zeroPiiDiagnosticReport_sanitizesCodesAndHandlesInvalidMetrics() {
        assertEquals("unknown", ZeroPiiDiagnosticReport.sanitizeCode(null))
        assertEquals("unknown", ZeroPiiDiagnosticReport.sanitizeCode("has space"))
        assertEquals("unknown", ZeroPiiDiagnosticReport.sanitizeCode("/etc/passwd"))
        assertEquals("unknown", ZeroPiiDiagnosticReport.sanitizeCode("sk-123456"))
        assertEquals("unknown", ZeroPiiDiagnosticReport.sanitizeCode("bad\$char"))
        assertEquals("ok_model-1.0", ZeroPiiDiagnosticReport.sanitizeCode("ok_model-1.0"))

        val rendered = ZeroPiiDiagnosticReport.render(
            ZeroPiiDiagnosticInput(
                appVersionName = "2.9.0",
                versionCode = -1L,
                abi = "arm64-v8a",
                androidApi = 0,
                totalRamGb = Double.NaN,
                thermalStatus = 99,
                powerSaveMode = true,
                activeLocaleCode = "de",
                voiceEngine = "SHERPA",
                voiceTier = "BALANCED",
                aiProvider = "LOCAL_RULES",
                inlineAutofillStatus = "enabled",
                installedModelIds = listOf("model-a", "sk-secret", "model-a", "bad path/x")
            )
        )
        assertTrue(rendered.contains("version_code=unknown"))
        assertTrue(rendered.contains("android_api=unknown"))
        assertTrue(rendered.contains("ram_gb=unknown"))
        assertTrue(rendered.contains("thermal_status=unknown"))
        assertTrue(rendered.contains("power_save_mode=on"))
        assertTrue(rendered.contains("installed_models=model-a"))
        assertTrue(rendered.contains("installed_model_count=1"))
        assertFalse(rendered.contains("sk-secret"))
    }

    @Test
    fun typingStatsStore_cloudTransparencyLog_andLocalDataWiper_workEndToEnd() {
        val zeroStats = TypingStats(charactersTyped = 100L, activeTypingMs = 5_000L)
        assertEquals(0, zeroStats.estimatedWpm)
        val activeStats = TypingStats(charactersTyped = 250L, activeTypingMs = 60_000L)
        assertEquals(50, activeStats.estimatedWpm)

        var now = 1_000L
        val statsFile = File(tempFolder.root, "stats.json")
        val statsStore = TypingStatsStore(
            storageFile = statsFile,
            clockMs = { now },
            synchronousPersistence = true
        )
        statsStore.recordKeystroke(5, incognito = true)
        statsStore.recordWordCompleted(incognito = true)
        statsStore.recordAutocorrect(incognito = true)
        statsStore.recordSuggestionAccepted(3, incognito = true)
        statsStore.recordSwipeWord(6, incognito = true)
        statsStore.recordVoiceDictation(10, incognito = true)
        statsStore.recordSnippetInserted(8, incognito = true)
        assertEquals(0L, statsStore.stats.value.charactersTyped)

        statsStore.recordKeystroke(10, incognito = false)
        now += 1_500L
        statsStore.recordKeystroke(15, incognito = false)
        statsStore.recordWordCompleted(incognito = false)
        statsStore.recordAutocorrect(incognito = false)
        statsStore.recordSuggestionAccepted(4, incognito = false)
        statsStore.recordSwipeWord(6, incognito = false)
        statsStore.recordVoiceDictation(20, incognito = false)
        statsStore.recordSnippetInserted(5, incognito = false)
        statsStore.flush()

        assertEquals(25L, statsStore.stats.value.charactersTyped)
        assertEquals(1_500L, statsStore.stats.value.activeTypingMs)
        assertEquals(3L, statsStore.stats.value.wordsTyped)
        assertEquals(1L, statsStore.stats.value.autocorrectionsApplied)
        assertEquals(34L, statsStore.stats.value.charactersSaved)

        statsFile.setLastModified(statsFile.lastModified() + 2_000L)
        statsStore.reloadIfModifiedOnDisk()
        assertEquals(25L, statsStore.stats.value.charactersTyped)

        val logFile = File(tempFolder.root, "cloud.log")
        val log = CloudTransparencyLog(storageFile = logFile, maxEntries = 2, clockMs = { 123L }, synchronousPersistence = true)
        log.record("Groq\nInjected", "cleanup")
        log.record("", "")
        log.record("Gemini", "audio")
        assertEquals(2, log.entries().size)
        assertEquals("Gemini", log.entries().first().providerLabel)
        val reloadedLog = CloudTransparencyLog(storageFile = logFile, maxEntries = 2, synchronousPersistence = true)
        assertEquals(2, reloadedLog.entries().size)

        var clipboardCleared = false
        var updatedPrefs = TapwingPrefs(
            personalProfile = PersonalProfile(firstName = "Anna"),
            consentedCloudProviders = setOf("GROQ_API"),
            aiCustomEndpoint = "https://example.com"
        )
        LocalDataWiper.wipeStores(
            profileStorage = null,
            dictionaryStore = null,
            clearClipboard = { clipboardCleared = true },
            statsStore = statsStore,
            secureKeyStorage = null,
            transparencyLog = log,
            onUpdatePrefs = { transform -> updatedPrefs = transform(updatedPrefs) }
        )
        assertTrue(clipboardCleared)
        assertEquals(0L, statsStore.stats.value.charactersTyped)
        assertTrue(log.entries().isEmpty())
        assertEquals("", updatedPrefs.personalProfile.firstName)
        assertTrue(updatedPrefs.consentedCloudProviders.isEmpty())
        assertEquals("", updatedPrefs.aiCustomEndpoint)
    }

    @Test
    fun personalProfileStorage_coversLockedMigrationRecoveryAndClear() {
        val strings = mutableMapOf<String, String?>()
        val booleans = mutableMapOf<String, Boolean>()
        val kv = object : PersonalProfileStorage.KvStore {
            override fun getString(key: String): String? = strings[key]
            override fun getBoolean(key: String, default: Boolean): Boolean = booleans[key] ?: default
            override fun putValues(strings: Map<String, String?>, booleans: Map<String, Boolean>) {
                strings.forEach { (k, v) -> if (v == null) backingStrings.remove(k) else backingStrings[k] = v }
                booleans.forEach { (k, v) -> backingBooleans[k] = v }
            }
            override fun clearAll() {
                backingStrings.clear()
                backingBooleans.clear()
            }
            private val backingStrings = strings
            private val backingBooleans = booleans
        }

        var unlocked = false
        var resetCalled = 0
        var failOnce = true
        val cipher = object : PersonalProfileStorage.CipherBackend {
            override fun encrypt(plainText: String): Pair<String, String> {
                if (failOnce) {
                    failOnce = false
                    throw KeyPermanentlyInvalidatedException("invalidated")
                }
                return "CT:$plainText" to "IV"
            }
            override fun decrypt(cipherB64: String, ivB64: String): String =
                cipherB64.removePrefix("CT:")
            override fun resetKey() {
                resetCalled++
            }
        }

        val storage = PersonalProfileStorage(
            isUnlocked = { unlocked },
            kvStore = kv,
            cipherBackend = cipher,
            loadInitialAsync = false
        )
        assertFalse(storage.isInitialized())
        assertFalse(storage.save(PersonalProfile(firstName = "Max")))
        assertFalse(storage.migrateFromLegacyIfNeeded(null, "Max Mustermann", "max@example.com"))

        unlocked = true
        assertTrue(storage.migrateFromLegacyIfNeeded(null, "Max Mustermann", "max@example.com"))
        assertEquals(1, resetCalled)
        assertTrue(storage.isInitialized())
        val loaded = storage.reloadAfterUnlock()
        assertEquals("Max", loaded.firstName)
        assertEquals("Mustermann", loaded.lastName)
        assertEquals(listOf("max@example.com"), loaded.emails)

        // Subsequent migration call is a no-op once initialized
        assertFalse(storage.migrateFromLegacyIfNeeded(null, "Other", "other@example.com"))

        storage.clear()
        assertEquals("", storage.load().firstName)
    }

    @Test
    fun settingsBackupCodec_andPersonalProfile_coverLegacyAndDateEdgeCases() {
        val prefs = TapwingPrefs(
            enabledLocales = listOf("de", "en"),
            activeLocale = "de",
            quickBarActions = listOf(QuickBarAction.CLIPBOARD, QuickBarAction.WRITING_TOOLS)
        )
        val map = SettingsBackupCodec.exportCanonicalFieldMap(prefs)
        assertEquals("de", map["activeLocale"])

        val legacyJson = JSONObject()
            .put("showWritingToolsIcon", true)
            .put("showClipboardIcon", false)
            .put("showScanTextIcon", true)
            .put("voiceEngine", "UNKNOWN_ENGINE")
            .toString()
        val imported = SettingsBackupCodec.importFromJson(legacyJson, prefs)
        assertTrue(QuickBarAction.WRITING_TOOLS in imported.quickBarActions)
        assertFalse(QuickBarAction.CLIPBOARD in imported.quickBarActions)
        assertEquals(prefs.voiceEngine, imported.voiceEngine)

        assertNotNull(SmartFieldType.FIRST_NAME.fillKind())
        assertNull(SmartFieldType.NONE.fillKind())
        assertTrue(SmartFieldType.CITY.prefersLeadingCapitalization())
        assertFalse(SmartFieldType.EMAIL.prefersLeadingCapitalization())
        assertTrue(PersonalProfile.isValidCalendarDate(2024, 2, 29))
        assertFalse(PersonalProfile.isValidCalendarDate(2023, 2, 29))
        assertEquals(Triple(2024, 2, 29), PersonalProfile.parseDateParts("29.02.2024"))
        assertNull(PersonalProfile.parseDateParts("31.02.2024"))
        val singleName = PersonalProfile.fromJson("not-json", legacyUserName = "Madonna", legacyUserEmail = "m@x.com")
        assertEquals("Madonna", singleName.firstName)
        assertEquals("", singleName.lastName)
    }

    @Test
    fun secureKeyStorage_coversCrudLockedStateAndClearAll() {
        var unlocked = false
        val (storage, backing) = fakeSecureKeyStorage(unlocked = { unlocked })

        assertEquals("", storage.readKey(AiProviderType.GROQ_API))
        assertFalse(storage.hasKey(AiProviderType.GROQ_API))
        assertFalse(storage.saveKey(AiProviderType.GROQ_API, "sk-test"))
        assertFalse(storage.hasApiKey())

        unlocked = true
        assertTrue(storage.saveKey(AiProviderType.GROQ_API, "  sk-test-123  "))
        assertTrue(storage.hasKey(AiProviderType.GROQ_API))
        assertTrue(storage.hasApiKey())
        assertEquals("sk-test-123", storage.readKey(AiProviderType.GROQ_API))
        assertEquals(listOf(AiProviderType.GROQ_API), storage.configuredCloudProviders())
        assertTrue(storage.maskedPreview(AiProviderType.GROQ_API).isNotBlank())
        assertTrue(backing.isNotEmpty())

        // Saving blank removes key
        assertTrue(storage.saveKey(AiProviderType.GROQ_API, "   "))
        assertFalse(storage.hasKey(AiProviderType.GROQ_API))

        // Populate multiple and clear all
        assertTrue(storage.saveKey(AiProviderType.GEMINI_API, "g-key"))
        assertTrue(storage.saveKey(AiProviderType.OPENROUTER_API, "or-key"))
        storage.clearAllKeys()
        assertFalse(storage.hasKey(AiProviderType.GEMINI_API))
        assertFalse(storage.hasKey(AiProviderType.OPENROUTER_API))
        assertFalse(storage.hasApiKey())
    }

}
