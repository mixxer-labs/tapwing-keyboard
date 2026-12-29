// SPDX-License-Identifier: GPL-3.0-or-later

package com.tapwing.keyboard.ime

import android.text.InputType
import com.tapwing.keyboard.data.AiProviderType
import com.tapwing.keyboard.data.CloudTransparencyLog
import com.tapwing.keyboard.data.SecureKeyStorage
import com.tapwing.keyboard.data.TapwingPrefs
import com.tapwing.keyboard.data.TextEncryptionCodec
import com.tapwing.keyboard.data.TypingStatsStore
import com.tapwing.keyboard.dictionary.AdaptiveDictionaryStore
import com.tapwing.keyboard.dictionary.LoadedDictionaryPack
import com.tapwing.keyboard.dictionary.TrigramTable
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicReference

/**
 * Verifies StrictMode debug-only policy gating and elimination of synchronous
 * Main-Thread disk/KeyStore/asset I/O in the IME startup and typing paths.
 */
class ImeStrictModeAndIoTest {

    @get:Rule
    val tempFolder = TemporaryFolder()

    @Test
    fun strictModePolicyInstallsOnlyWhenDebug() {
        var applied = 0
        assertFalse(
            ImeStrictMode.installIfDebug(isDebug = false) { applied++ }
        )
        assertEquals(0, applied)

        assertTrue(
            ImeStrictMode.installIfDebug(isDebug = true) { applied++ }
        )
        assertEquals(1, applied)
    }

    @Test
    fun cloudTransparencyLogAsyncInitDoesNotTouchCodecOnCallerThread() {
        val file = File(tempFolder.root, "cloud_log.json").apply {
            writeText("TWENC1:fake:payload")
        }
        val callerThread = Thread.currentThread()
        val decryptOnCaller = AtomicInteger(0)
        val decryptLatch = CountDownLatch(1)
        val decryptThreadName = AtomicReference("")
        val trackingCodec = object : TextEncryptionCodec {
            override fun encrypt(plaintext: String): String = "TWENC1:$plaintext"
            override fun decrypt(raw: String): String {
                if (Thread.currentThread() === callerThread) {
                    decryptOnCaller.incrementAndGet()
                }
                decryptThreadName.set(Thread.currentThread().name)
                decryptLatch.countDown()
                return """[{"ts":1700000000000,"p":"Groq","k":"dictation"}]"""
            }
        }

        val log = CloudTransparencyLog(
            storageFile = file,
            codec = trackingCodec,
            synchronousPersistence = false
        )

        assertTrue("Expected async disk load to run on background thread", decryptLatch.await(2, TimeUnit.SECONDS))
        assertEquals("CloudTransparencyLog init must NOT call codec.decrypt on caller thread", 0, decryptOnCaller.get())
        assertTrue(
            "Expected background IO thread name, got ${decryptThreadName.get()}",
            decryptThreadName.get().contains("tapwing-cloud-log")
        )
        // Wait briefly for in-memory buffer update after decrypt
        val deadline = System.currentTimeMillis() + 1_000L
        while (log.entries().isEmpty() && System.currentTimeMillis() < deadline) {
            Thread.sleep(5L)
        }
        assertEquals(1, log.entries().size)
        assertEquals("Groq", log.entries().first().providerLabel)
    }

    @Test
    fun cloudTransparencyLogClearBeforeAsyncLoadDoesNotResurrectEntries() {
        val file = File(tempFolder.root, "cloud_log_wipe.json").apply {
            writeText("""[{"ts":1700000000000,"p":"Gemini","k":"rewrite"}]""")
        }
        val gate = CountDownLatch(1)
        val started = CountDownLatch(1)
        val delayedCodec = object : TextEncryptionCodec {
            override fun encrypt(plaintext: String): String = plaintext
            override fun decrypt(raw: String): String {
                started.countDown()
                gate.await(2, TimeUnit.SECONDS)
                return raw
            }
        }

        val log = CloudTransparencyLog(
            storageFile = file,
            codec = delayedCodec,
            synchronousPersistence = false
        )
        assertTrue(started.await(2, TimeUnit.SECONDS))
        log.clear()
        gate.countDown()
        Thread.sleep(50L)

        assertTrue("clear() before async load finishes must keep log empty", log.entries().isEmpty())
    }

    @Test
    fun secureKeyStorageWarmCacheAndCachedReadsAvoidMainThreadIo() {
        val backing = mutableMapOf<String, String?>()
        val kvReads = AtomicInteger(0)
        val decryptCalls = AtomicInteger(0)
        val kv = object : SecureKeyStorage.KvStore {
            override fun getAll(): Map<String, *> {
                kvReads.incrementAndGet()
                return HashMap(backing)
            }
            override fun getString(key: String): String? {
                kvReads.incrementAndGet()
                return backing[key]
            }
            override fun putStrings(values: Map<String, String?>) {
                values.forEach { (k, v) -> if (v == null) backing.remove(k) else backing[k] = v }
            }
        }
        val cipher = object : SecureKeyStorage.CipherBackend {
            override fun encrypt(plainText: String): Pair<String, String> = "enc:$plainText" to "iv"
            override fun decrypt(cipherB64: String, ivB64: String): String {
                decryptCalls.incrementAndGet()
                return cipherB64.removePrefix("enc:")
            }
        }
        val storage = SecureKeyStorage(isUnlocked = { true }, kvStore = kv, cipherBackend = cipher)
        assertTrue(storage.saveKey(AiProviderType.GROQ_API, "sk-groq-test-123"))
        // Simulate cold cache (e.g. fresh process or post screen-off)
        storage.clearMemoryCache()
        assertFalse(storage.isCacheWarmed())
        assertNull("Cold cache must return null without hitting disk", storage.readKeyIfCached(AiProviderType.GROQ_API))
        assertEquals(0, kvReads.get())
        assertEquals(0, decryptCalls.get())

        // Warm off caller thread
        val callerThread = Thread.currentThread()
        val warmedOnCaller = AtomicInteger(0)
        val warmedLatch = CountDownLatch(1)
        storage.warmCacheAsync {
            if (Thread.currentThread() === callerThread) warmedOnCaller.incrementAndGet()
            warmedLatch.countDown()
        }
        assertTrue(warmedLatch.await(2, TimeUnit.SECONDS))
        assertEquals(0, warmedOnCaller.get())
        assertTrue(storage.isCacheWarmed())
        val readsAfterWarm = kvReads.get()
        val decryptsAfterWarm = decryptCalls.get()
        assertTrue(readsAfterWarm >= 1)
        assertTrue(decryptsAfterWarm >= 1)

        // Cached reads hit zero disk/KeyStore calls for both configured and missing providers
        assertEquals("sk-groq-test-123", storage.readKeyIfCached(AiProviderType.GROQ_API))
        assertEquals("", storage.readKeyIfCached(AiProviderType.GEMINI_API))
        assertEquals("sk-groq-test-123", storage.readDictationKeyIfCached("GROQ"))
        assertEquals("", storage.readDictationKeyIfCached("OPENAI"))
        assertEquals(readsAfterWarm, kvReads.get())
        assertEquals(decryptsAfterWarm, decryptCalls.get())

        // Screen-off cache wipe drops warm state and clears keys from RAM
        storage.clearMemoryCache()
        assertFalse(storage.isCacheWarmed())
        assertNull(storage.readKeyIfCached(AiProviderType.GROQ_API))
    }

    @Test
    fun saveKeyAndDeleteKeyDuringInFlightWarmCacheAreNotOverwritten() {
        val backing = mutableMapOf<String, String?>()
        val decryptGate = AtomicReference<Pair<CountDownLatch, CountDownLatch>?>(null)
        val kv = object : SecureKeyStorage.KvStore {
            override fun getAll(): Map<String, *> = HashMap(backing)
            override fun getString(key: String): String? = backing[key]
            override fun putStrings(values: Map<String, String?>) {
                values.forEach { (k, v) -> if (v == null) backing.remove(k) else backing[k] = v }
            }
        }
        val cipher = object : SecureKeyStorage.CipherBackend {
            override fun encrypt(plainText: String): Pair<String, String> = "enc:$plainText" to "iv"
            override fun decrypt(cipherB64: String, ivB64: String): String {
                decryptGate.getAndSet(null)?.let { (started, release) ->
                    started.countDown()
                    release.await(2, TimeUnit.SECONDS)
                }
                return cipherB64.removePrefix("enc:")
            }
        }
        val storage = SecureKeyStorage(isUnlocked = { true }, kvStore = kv, cipherBackend = cipher)
        assertTrue(storage.saveKey(AiProviderType.GROQ_API, "sk-old-stale"))
        storage.clearMemoryCache()

        // 1. Overwrite via saveKey() while warmCache() holds stale snapshot
        val saveStarted = CountDownLatch(1)
        val saveRelease = CountDownLatch(1)
        decryptGate.set(saveStarted to saveRelease)
        val saveWarmDone = CountDownLatch(1)
        val saveWarmThread = Thread {
            storage.warmCache()
            saveWarmDone.countDown()
        }.apply { start() }
        assertTrue(saveStarted.await(2, TimeUnit.SECONDS))
        assertTrue(storage.saveKey(AiProviderType.GROQ_API, "sk-new-fresh"))
        saveRelease.countDown()
        assertTrue(saveWarmDone.await(2, TimeUnit.SECONDS))
        saveWarmThread.join(1_000L)
        assertEquals("sk-new-fresh", storage.readKeyIfCached(AiProviderType.GROQ_API))
        assertEquals("sk-new-fresh", storage.readKey(AiProviderType.GROQ_API))

        // 2. Delete via deleteKey() while warmCache() holds stale snapshot
        storage.clearMemoryCache()
        val delStarted = CountDownLatch(1)
        val delRelease = CountDownLatch(1)
        decryptGate.set(delStarted to delRelease)
        val delWarmDone = CountDownLatch(1)
        val delWarmThread = Thread {
            storage.warmCache()
            delWarmDone.countDown()
        }.apply { start() }
        assertTrue(delStarted.await(2, TimeUnit.SECONDS))
        storage.deleteKey(AiProviderType.GROQ_API)
        delRelease.countDown()
        assertTrue(delWarmDone.await(2, TimeUnit.SECONDS))
        delWarmThread.join(1_000L)
        assertTrue(storage.readKeyIfCached(AiProviderType.GROQ_API).isNullOrEmpty())
        assertEquals("", storage.readKey(AiProviderType.GROQ_API))
    }

    @Test
    fun spacebarRetroactiveCorrectionNeverCallsBlockingTrigramProviderWhenIfLoadedWired() {
        val callerThread = Thread.currentThread()
        val blockingOnCaller = AtomicInteger(0)
        val nonBlockingCalls = AtomicInteger(0)
        val coord = TextInputCoordinator(
            trigramTableProvider = {
                if (Thread.currentThread() === callerThread) {
                    blockingOnCaller.incrementAndGet()
                }
                TrigramTable.empty("de")
            }
        ).apply {
            trigramTableIfLoadedProvider = {
                nonBlockingCalls.incrementAndGet()
                null
            }
        }
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
        try {
            val host = object : TextInputHost {
                override val scope: CoroutineScope = scope
                override val currentPrefs: TapwingPrefs = TapwingPrefs(activeLocale = "de", autoCorrect = true)
                override val editorSnapshot: EditorSessionSnapshot = EditorSessionSnapshot(
                    generation = 1L,
                    packageName = "com.example.chat",
                    inputType = InputType.TYPE_CLASS_TEXT,
                    privateEditor = false,
                    languageToolsAllowed = true,
                    interactiveTypingAllowed = true
                )
                override val resolvedImeAction: ResolvedImeAction = ResolvedImeAction(editorSnapshot.imeActionLabel, true)
                override var uiState: ImeUiState = ImeUiState()
                override fun updateUiState(transform: (ImeUiState) -> ImeUiState) {
                    uiState = transform(uiState)
                }
                override fun dictionaryStoreOrNull(): AdaptiveDictionaryStore? = null
                override fun offlinePack(locale: String): LoadedDictionaryPack? = null
                override fun statsStoreOrNull(): TypingStatsStore? = null
                override fun latestClipboardText(): String = ""
                override fun lastVoiceInsertedWords(): Set<String> = emptySet()
                override fun isUserUnlocked(): Boolean = true
                override fun onClearVoiceError() {}
                override fun onDismissRegularPasteChip() {}
                override fun onToggleLocale() {}
                override fun onResetWritingRequest() {}
                override fun defaultUndoLabel(): String = "Undo"
            }
            val target = FakeTextTarget("Das ist")
            coord.handleSpaceKey(host, target)
            assertEquals("Das ist ", target.text)
            assertEquals("Spacebar must never call blocking trigram provider on caller thread", 0, blockingOnCaller.get())
            assertNotNull(coord.trigramTableIfLoadedProvider)
            assertTrue(nonBlockingCalls.get() >= 1)
        } finally {
            scope.cancel()
        }
    }
}
