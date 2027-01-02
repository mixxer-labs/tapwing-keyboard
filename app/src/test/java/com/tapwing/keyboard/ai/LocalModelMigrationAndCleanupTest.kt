// SPDX-License-Identifier: MIT

package com.tapwing.keyboard.ai

import android.content.Context
import android.content.ContextWrapper
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import java.io.File
import java.nio.file.Files

class LocalModelMigrationAndCleanupTest {

    private lateinit var tempDir: File

    @Before
    fun setUp() {
        tempDir = Files.createTempDirectory("tapwing-migration-test").toFile()
    }

    @After
    fun tearDown() {
        tempDir.deleteRecursively()
    }

    private fun fakeContext(): Context = object : ContextWrapper(null) {
        override fun getApplicationContext(): Context = this
        override fun getFilesDir(): File = tempDir
        override fun getNoBackupFilesDir(): File = tempDir
        override fun getCacheDir(): File = tempDir
    }

    @Test
    fun catalogContainsExactlyThreePinnedModels() {
        val ids = LocalModelCatalog.allModels.map { it.id }.toSet()
        assertEquals(
            setOf(
                LocalModelCatalog.ID_PARAKEET_ULTRA,
                LocalModelCatalog.ID_FASTCONFORMER_DE,
                LocalModelCatalog.ID_STREAMING_KROKO_DE,
                LocalModelCatalog.ID_QWEN3_ASR_06B,
                LocalModelCatalog.ID_GEMMA4_E2B
            ),
            ids
        )
        for (spec in LocalModelCatalog.allModels) {
            assertTrue("${spec.id} must have exactSizeBytes > 0", spec.exactSizeBytes > 0L)
            assertTrue(
                "${spec.id} must have 64-char hex sha256",
                spec.sha256.matches(Regex("^[0-9a-f]{64}$"))
            )
        }
    }

    @Test
    fun migrateRemovedModelIdMapsAllLegacyIdsSafely() {
        assertEquals(
            LocalModelCatalog.ID_FASTCONFORMER_DE,
            LocalModelCatalog.migrateRemovedModelId("sherpa-streaming-zipformer-de", totalRamGb = 8)
        )
        assertEquals(
            LocalModelCatalog.ID_PARAKEET_ULTRA,
            LocalModelCatalog.migrateRemovedModelId("sherpa-parakeet-v3-0.6b-int8", totalRamGb = 6)
        )
        assertEquals(
            LocalModelCatalog.ID_FASTCONFORMER_DE,
            LocalModelCatalog.migrateRemovedModelId("sherpa-parakeet-v2-en-int8", totalRamGb = 4)
        )
        assertEquals(
            LocalModelCatalog.ID_PARAKEET_ULTRA,
            LocalModelCatalog.migrateRemovedModelId("whisper-base-q5_1", totalRamGb = 8)
        )
        assertEquals(
            LocalModelCatalog.ID_GEMMA4_E2B,
            LocalModelCatalog.migrateRemovedModelId("llm-lfm2.5-1.2b-q4km")
        )
        assertEquals(
            LocalModelCatalog.ID_GEMMA4_E2B,
            LocalModelCatalog.migrateRemovedModelId("gemma-4-e4b-it-litertlm")
        )
        assertEquals(
            LocalModelCatalog.ID_PARAKEET_ULTRA,
            LocalModelCatalog.migrateRemovedModelId(LocalModelCatalog.ID_PARAKEET_ULTRA)
        )
        assertEquals("", LocalModelCatalog.migrateRemovedModelId(""))
    }

    @Test
    fun legacyFilesAreScannedWithoutAutoDeleteAndCleanedOnlyWithSuccessorOrExplicitConfirm() {
        val manager = LocalModelManager(fakeContext(), isUserUnlocked = { true })
        try {
            val root = manager.modelsRoot
            val legacyWhisper = File(root, "whisper/ggml-base-q5_1.bin").apply {
                parentFile?.mkdirs()
                writeBytes(ByteArray(2_048))
            }
            val legacyLlm = File(root, "llm/LFM2.5-1.2B-Instruct-Q4_K_M.gguf").apply {
                parentFile?.mkdirs()
                writeBytes(ByteArray(4_096))
            }
            val legacySherpa = File(root, "sherpa/sherpa-parakeet-v3-0.6b-int8/tokens.txt").apply {
                parentFile?.mkdirs()
                writeBytes(ByteArray(1_024))
            }
            val legacyAudioLlm = File(root, "audio_llm/gemma-4-E4B-it.litertlm").apply {
                parentFile?.mkdirs()
                writeBytes(ByteArray(3_072))
            }

            // refreshStates must NOT delete retired models.
            manager.refreshStates()
            assertTrue(legacyWhisper.isFile)
            assertTrue(legacyLlm.isFile)
            assertTrue(legacySherpa.isFile)
            assertTrue(legacyAudioLlm.isFile)

            assertEquals(10_240L, manager.scanLegacyRemovedModelBytes())

            // Without any successor installed, requireSuccessorInstalled = true keeps everything.
            assertEquals(0L, manager.cleanupLegacyRemovedModels(requireSuccessorInstalled = true))
            assertTrue(legacyWhisper.isFile)
            assertTrue(legacyLlm.isFile)

            // Install a valid FastConformer DE successor: only speech legacy files should be cleaned.
            val fcDir = File(root, "sherpa/${LocalModelCatalog.ID_FASTCONFORMER_DE}").apply { mkdirs() }
            listOf("encoder.int8.onnx", "decoder.int8.onnx", "joiner.int8.onnx").forEach {
                File(fcDir, it).writeBytes(ByteArray(12_000))
            }
            File(fcDir, "tokens.txt").writeText("a 0\n")

            val freedSpeech = manager.cleanupLegacyRemovedModels(requireSuccessorInstalled = true)
            assertEquals(3_072L, freedSpeech)
            assertFalse(legacyWhisper.exists())
            assertFalse(legacySherpa.exists())
            assertTrue(legacyLlm.isFile)
            assertTrue(legacyAudioLlm.isFile)
            assertTrue(fcDir.isDirectory)

            // Explicit user confirmation cleans remaining legacy LLM / Audio-LLM files.
            val freedRest = manager.cleanupLegacyRemovedModels(requireSuccessorInstalled = false)
            assertEquals(7_168L, freedRest)
            assertFalse(legacyLlm.exists())
            assertFalse(legacyAudioLlm.exists())
            assertEquals(0L, manager.scanLegacyRemovedModelBytes())
            assertTrue(fcDir.isDirectory)
        } finally {
            manager.close()
        }
    }
}
