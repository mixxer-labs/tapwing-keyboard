// SPDX-License-Identifier: GPL-3.0-or-later

package com.tapwing.keyboard

import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import androidx.datastore.preferences.core.edit
import com.tapwing.keyboard.data.InstallIdentityGuard
import com.tapwing.keyboard.data.PersonalProfile
import com.tapwing.keyboard.data.PersonalProfileStorage
import com.tapwing.keyboard.data.TapwingPreferencesRepository
import com.tapwing.keyboard.data.TapwingPrefs
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.nio.file.Files

@OptIn(ExperimentalCoroutinesApi::class)
class RestoreConsentResetTest {

    private class EmptyKvStore : PersonalProfileStorage.KvStore {
        override fun getString(key: String): String? = null
        override fun getBoolean(key: String, default: Boolean): Boolean = default
        override fun putValues(strings: Map<String, String?>, booleans: Map<String, Boolean>) = Unit
        override fun clearAll() = Unit
    }

    private class NoOpCipherBackend : PersonalProfileStorage.CipherBackend {
        override fun encrypt(plainText: String): Pair<String, String> = plainText to "iv"
        override fun decrypt(cipherB64: String, ivB64: String): String = cipherB64
    }

    private fun testProfileStorage(): PersonalProfileStorage = PersonalProfileStorage(
        isUnlocked = { true },
        kvStore = EmptyKvStore(),
        cipherBackend = NoOpCipherBackend()
    )

    @Test
    fun pureResetDecisionHandlesRestoreLegacyAndInPlaceUpgrade() {
        assertTrue(
            InstallIdentityGuard.shouldResetRestoredCloudConsents(
                storedConsentInstallId = "install-A",
                currentInstallId = "install-B",
                pendingRestoreMarkerPresent = false
            )
        )
        assertTrue(
            InstallIdentityGuard.shouldResetRestoredCloudConsents(
                storedConsentInstallId = null,
                currentInstallId = "install-B",
                pendingRestoreMarkerPresent = true
            )
        )
        assertFalse(
            InstallIdentityGuard.shouldResetRestoredCloudConsents(
                storedConsentInstallId = null,
                currentInstallId = "install-A",
                pendingRestoreMarkerPresent = false
            )
        )
        assertFalse(
            InstallIdentityGuard.shouldResetRestoredCloudConsents(
                storedConsentInstallId = "install-A",
                currentInstallId = "install-A",
                pendingRestoreMarkerPresent = false
            )
        )
    }

    @Test
    fun sanitizeClearsAllFourCloudConsentAndUploadFlags() {
        val sanitized = InstallIdentityGuard.sanitizeRestoredCloudConsents(
            TapwingPrefs(
                consentedCloudProviders = setOf("GEMINI_API", "GROQ_API"),
                voiceCloudSendContext = true,
                voiceCloudSendVocabulary = true,
                voiceAllowSystemSpeechFallback = true
            )
        )
        assertTrue(sanitized.consentedCloudProviders.isEmpty())
        assertFalse(sanitized.voiceCloudSendContext)
        assertFalse(sanitized.voiceCloudSendVocabulary)
        assertFalse(sanitized.voiceAllowSystemSpeechFallback)
    }

    @Test
    fun repositoryFailsClosedOnFirstReadAndPersistsResetAfterRestore() = runTest {
        val dir = Files.createTempDirectory("tapwing-restore-consent").toFile()
        try {
            val dsFile = File(dir, "prefs.preferences_pb")
            val testScope = TestScope(UnconfinedTestDispatcher(testScheduler))
            val dataStore = PreferenceDataStoreFactory.create(
                scope = testScope,
                produceFile = { dsFile }
            )
            dataStore.edit { mutable ->
                mutable[TapwingPreferencesRepository.Keys.CLOUD_CONSENTED_PROVIDERS] = "GEMINI_API"
                mutable[TapwingPreferencesRepository.Keys.VOICE_CLOUD_SEND_CONTEXT] = true
                mutable[TapwingPreferencesRepository.Keys.VOICE_CLOUD_SEND_VOCABULARY] = true
                mutable[TapwingPreferencesRepository.Keys.VOICE_ALLOW_SYSTEM_SPEECH_FALLBACK] = true
                mutable[TapwingPreferencesRepository.Keys.CONSENT_INSTALL_ID] = "install-A"
            }

            var marker = false
            var cleared = false
            val repo = TapwingPreferencesRepository(
                dataStore = dataStore,
                profileStorage = testProfileStorage(),
                isUserUnlockedProvider = { true },
                forTesting = Unit,
                installIdProvider = { "install-B" },
                restoreMarkerPresentProvider = { marker },
                clearRestoreMarker = {
                    marker = false
                    cleared = true
                }
            )
            val first = repo.prefsFlow.first()
            assertTrue(first.consentedCloudProviders.isEmpty())
            assertFalse(first.voiceCloudSendContext)
            assertFalse(first.voiceCloudSendVocabulary)
            assertFalse(first.voiceAllowSystemSpeechFallback)
            assertTrue(cleared)

            val rawAfter = dataStore.data.first()
            assertEquals("install-B", rawAfter[TapwingPreferencesRepository.Keys.CONSENT_INSTALL_ID])
            assertEquals("", rawAfter[TapwingPreferencesRepository.Keys.CLOUD_CONSENTED_PROVIDERS])
        } finally {
            dir.deleteRecursively()
        }
    }

    @Test
    fun repositoryPreservesConsentsOnInPlaceUpgradeWithoutMarker() = runTest {
        val dir = Files.createTempDirectory("tapwing-upgrade-consent").toFile()
        try {
            val dsFile = File(dir, "prefs.preferences_pb")
            val testScope = TestScope(UnconfinedTestDispatcher(testScheduler))
            val dataStore = PreferenceDataStoreFactory.create(
                scope = testScope,
                produceFile = { dsFile }
            )
            dataStore.edit { mutable ->
                mutable[TapwingPreferencesRepository.Keys.CLOUD_CONSENTED_PROVIDERS] = "GROQ_API"
                mutable[TapwingPreferencesRepository.Keys.VOICE_CLOUD_SEND_CONTEXT] = true
            }

            val repo = TapwingPreferencesRepository(
                dataStore = dataStore,
                profileStorage = testProfileStorage(),
                isUserUnlockedProvider = { true },
                forTesting = Unit,
                installIdProvider = { "install-A" },
                restoreMarkerPresentProvider = { false },
                clearRestoreMarker = {}
            )
            val loaded = repo.prefsFlow.first()
            assertEquals(setOf("GROQ_API"), loaded.consentedCloudProviders)
            assertTrue(loaded.voiceCloudSendContext)

            val rawAfter = dataStore.data.first()
            assertEquals("install-A", rawAfter[TapwingPreferencesRepository.Keys.CONSENT_INSTALL_ID])
        } finally {
            dir.deleteRecursively()
        }
    }

    @Test
    fun repositoryResetsLegacyBackupWhenRestoreMarkerPresent() = runTest {
        val dir = Files.createTempDirectory("tapwing-legacy-restore").toFile()
        try {
            val dsFile = File(dir, "prefs.preferences_pb")
            val testScope = TestScope(UnconfinedTestDispatcher(testScheduler))
            val dataStore = PreferenceDataStoreFactory.create(
                scope = testScope,
                produceFile = { dsFile }
            )
            dataStore.edit { mutable ->
                mutable[TapwingPreferencesRepository.Keys.CLOUD_CONSENTED_PROVIDERS] = "GEMINI_API"
                mutable[TapwingPreferencesRepository.Keys.VOICE_CLOUD_SEND_VOCABULARY] = true
            }

            var marker = true
            val repo = TapwingPreferencesRepository(
                dataStore = dataStore,
                profileStorage = testProfileStorage(),
                isUserUnlockedProvider = { true },
                forTesting = Unit,
                installIdProvider = { "install-fresh" },
                restoreMarkerPresentProvider = { marker },
                clearRestoreMarker = { marker = false }
            )
            val loaded = repo.prefsFlow.first()
            assertTrue("Expected empty consents, got ${loaded.consentedCloudProviders}", loaded.consentedCloudProviders.isEmpty())
            assertFalse("Expected voiceCloudSendVocabulary=false", loaded.voiceCloudSendVocabulary)
            assertFalse("Expected marker cleared", marker)
            val rawAfter = dataStore.data.first()
            assertEquals("install-fresh", rawAfter[TapwingPreferencesRepository.Keys.CONSENT_INSTALL_ID])
            assertEquals("", rawAfter[TapwingPreferencesRepository.Keys.CLOUD_CONSENTED_PROVIDERS])
        } finally {
            dir.deleteRecursively()
        }
    }
}
