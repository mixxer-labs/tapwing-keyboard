// SPDX-License-Identifier: MIT

package com.tapwing.keyboard

import com.tapwing.keyboard.ai.LocalModelCatalog
import com.tapwing.keyboard.ai.LocalModelKind
import com.tapwing.keyboard.ai.TarBz2Extractor
import org.apache.commons.compress.archivers.tar.TarArchiveEntry
import org.apache.commons.compress.archivers.tar.TarArchiveOutputStream
import org.apache.commons.compress.compressors.bzip2.BZip2CompressorOutputStream
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.ByteArrayOutputStream
import java.io.File
import java.nio.file.Files

class LocalModelCatalogAndArchiveTest {

    @Test
    fun catalogEntriesHaveUniqueIdsValidUrlsAndSherpaRequiredFiles() {
        val ids = LocalModelCatalog.allModels.map { it.id }
        assertEquals(ids.size, ids.toSet().size)

        for (spec in LocalModelCatalog.allModels) {
            assertTrue("${spec.id} downloadUrl must be https", spec.downloadUrl.startsWith("https://"))
            assertTrue("${spec.id} repoUrl must be https", spec.repoUrl.startsWith("https://"))
            assertTrue("${spec.id} summaryDe non-blank", spec.summaryDe.isNotBlank())
            assertTrue("${spec.id} summaryEn non-blank", spec.summaryEn.isNotBlank())
            assertTrue("${spec.id} approxSizeMb > 0", spec.approxSizeMb > 0)
            if (spec.kind.isSherpa) {
                assertTrue("${spec.id} must declare .tar.bz2 fileName", spec.fileName.endsWith(".tar.bz2"))
                assertTrue("${spec.id} must declare requiredFiles", spec.requiredFiles.isNotEmpty())
                val hasVocabOrTokens = "tokens.txt" in spec.requiredFiles || "tokenizer/vocab.json" in spec.requiredFiles
                assertTrue("${spec.id} must include tokens.txt or tokenizer/vocab.json", hasVocabOrTokens)
            }
        }

        assertEquals(5, LocalModelCatalog.allModels.size)
        assertEquals(4, LocalModelCatalog.sherpaModels.size)
        assertEquals(1, LocalModelCatalog.audioLlmModels.size)

        val kroko = LocalModelCatalog.findById(LocalModelCatalog.ID_STREAMING_KROKO_DE)!!
        assertEquals(LocalModelKind.SHERPA_STREAMING_TRANSDUCER, kroko.kind)
        assertTrue(kroko.supportsStreaming)
        assertEquals(57_565_698L, kroko.exactSizeBytes)
        assertEquals("9e27b783c20e67b0d0f13a258c1861fce199917c969d9176a438bee38df64962", kroko.sha256)
        assertTrue(kroko.supportsLocale("de-DE"))

        val qwen3 = LocalModelCatalog.findById(LocalModelCatalog.ID_QWEN3_ASR_06B)!!
        assertEquals(LocalModelKind.SHERPA_QWEN3_ASR, qwen3.kind)
        assertTrue(qwen3.supportsMultilingualCodeSwitching)
        assertEquals(878_702_423L, qwen3.exactSizeBytes)
        assertEquals("393f8a14e2f5fb96746aaab342997a40641001fbd5bf9592a080a8329178ee96", qwen3.sha256)
        assertTrue("tokenizer/vocab.json" in qwen3.requiredFiles)

        val parakeet = LocalModelCatalog.findById("sherpa-parakeet-ultra-0.6b-int8")!!
        assertTrue(parakeet.isRecommended)
        assertEquals(LocalModelKind.SHERPA_TRANSDUCER, parakeet.kind)
        assertEquals(487_805_035L, parakeet.exactSizeBytes)
        assertEquals("daf0c8a415d98707b4d0815387d9fce02449725710f7447062578a5dd823d50b", parakeet.sha256)
        assertTrue("encoder.int8.weights" in parakeet.requiredFiles)
        assertTrue(parakeet.supportsLocale("pl-PL"))
        assertTrue(parakeet.supportsLocale("de-DE"))
        assertTrue(parakeet.supportsLocale("en-US"))
        assertFalse(parakeet.supportsLocale("ja-JP"))

        val fastConformer = LocalModelCatalog.findById("sherpa-fastconformer-de-pc-int8")!!
        assertEquals(LocalModelKind.SHERPA_TRANSDUCER, fastConformer.kind)
        assertEquals(108_124_747L, fastConformer.exactSizeBytes)
        assertEquals("73b3cce9f94a19fc04bc54b55abd576b622e3925a84ddd554a95e5984bc11677", fastConformer.sha256)
        assertTrue(fastConformer.supportsLocale("de-AT"))
        assertFalse(fastConformer.supportsLocale("en-US"))

        assertEquals(fastConformer.id, LocalModelCatalog.recommendedForLocale("de-DE", multilingual = false, totalRamGb = 4).id)
        assertEquals(parakeet.id, LocalModelCatalog.recommendedForLocale("de-DE", multilingual = false, totalRamGb = 8).id)
        assertEquals(parakeet.id, LocalModelCatalog.recommendedForLocale("de-DE", multilingual = true, totalRamGb = 8).id)

        val gemma4 = LocalModelCatalog.findById("gemma-4-e2b-it-litertlm")!!
        assertEquals(LocalModelKind.LOCAL_AUDIO_LLM, gemma4.kind)
        assertTrue(gemma4.isRecommended)
        assertEquals(gemma4.id, LocalModelCatalog.recommendedAudioLlm().id)

        // Retired model migration
        assertEquals(fastConformer.id, LocalModelCatalog.migrateRemovedModelId("sherpa-streaming-zipformer-de"))
        assertEquals(parakeet.id, LocalModelCatalog.migrateRemovedModelId("sherpa-parakeet-v3-0.6b-int8", totalRamGb = 8))
        assertEquals(fastConformer.id, LocalModelCatalog.migrateRemovedModelId("whisper-base-q5_1", totalRamGb = 4))
        assertEquals(parakeet.id, LocalModelCatalog.migrateRemovedModelId("whisper-base-q5_1", totalRamGb = 8))
        assertEquals(gemma4.id, LocalModelCatalog.migrateRemovedModelId("llm-lfm2.5-1.2b-q4km"))
        assertEquals(gemma4.id, LocalModelCatalog.migrateRemovedModelId("gemma-4-e4b-it-litertlm"))
        assertEquals(parakeet.id, LocalModelCatalog.migrateRemovedModelId(parakeet.id))
    }

    @Test
    fun tarBz2ExtractorFlattensSingleTopFolderAndSkipsTestWavsAndDocs() {
        val dir = Files.createTempDirectory("tar-bz2-test").toFile()
        try {
            val archive = File(dir, "model.tar.bz2")
            writeSyntheticTarBz2(
                archive,
                mapOf(
                    "sherpa-model-v1/encoder.int8.onnx" to "enc".toByteArray(),
                    "sherpa-model-v1/decoder.int8.onnx" to "dec".toByteArray(),
                    "sherpa-model-v1/joiner.int8.onnx" to "joi".toByteArray(),
                    "sherpa-model-v1/tokens.txt" to "a 1\nb 2\n".toByteArray(),
                    "sherpa-model-v1/README.md" to "# ignored".toByteArray(),
                    "sherpa-model-v1/._AppleDouble" to byteArrayOf(0, 1),
                    "sherpa-model-v1/test_wavs/sample.wav" to byteArrayOf(1, 2, 3, 4)
                )
            )

            val outDir = File(dir, "extracted")
            val result = TarBz2Extractor.extract(archive, outDir)

            assertEquals(4, result.extractedFiles)
            assertTrue(File(outDir, "encoder.int8.onnx").isFile)
            assertTrue(File(outDir, "decoder.int8.onnx").isFile)
            assertTrue(File(outDir, "joiner.int8.onnx").isFile)
            assertTrue(File(outDir, "tokens.txt").isFile)
            assertFalse(File(outDir, "README.md").exists())
            assertFalse(File(outDir, "._AppleDouble").exists())
            assertFalse(File(outDir, "test_wavs").exists())
        } finally {
            dir.deleteRecursively()
        }
    }

    @Test
    fun tarBz2ExtractorExtractsConcatenatedBzip2Streams() {
        val dir = Files.createTempDirectory("tar-bz2-concat-test").toFile()
        try {
            val tarBytes = ByteArrayOutputStream().use { rawTar ->
                TarArchiveOutputStream(rawTar).use { tar ->
                    tar.setLongFileMode(TarArchiveOutputStream.LONGFILE_POSIX)
                    val data = "hello-concat".toByteArray()
                    val entry = TarArchiveEntry("model/tokens.txt").apply { size = data.size.toLong() }
                    tar.putArchiveEntry(entry)
                    tar.write(data)
                    tar.closeArchiveEntry()
                }
                rawTar.toByteArray()
            }
            val split = tarBytes.size / 2
            val part1 = ByteArrayOutputStream().also { out ->
                BZip2CompressorOutputStream(out).use { it.write(tarBytes, 0, split) }
            }.toByteArray()
            val part2 = ByteArrayOutputStream().also { out ->
                BZip2CompressorOutputStream(out).use { it.write(tarBytes, split, tarBytes.size - split) }
            }.toByteArray()

            val archive = File(dir, "concat.tar.bz2").apply { writeBytes(part1 + part2) }
            val outDir = File(dir, "extracted")
            val result = TarBz2Extractor.extract(archive, outDir)
            assertEquals(1, result.extractedFiles)
            assertEquals("hello-concat", File(outDir, "tokens.txt").readText())
        } finally {
            dir.deleteRecursively()
        }
    }

    @Test
    fun tarBz2ExtractorBlocksPathTraversalZipSlipAttempts() {
        val dir = Files.createTempDirectory("tar-bz2-slip-test").toFile()
        try {
            val archive = File(dir, "evil.tar.bz2")
            writeSyntheticTarBz2(
                archive,
                mapOf("foo/../../escape.txt" to "pwn".toByteArray())
            )
            var thrown = false
            try {
                TarBz2Extractor.extract(archive, File(dir, "target"))
            } catch (_: SecurityException) {
                thrown = true
            }
            assertTrue("Expected SecurityException on path traversal", thrown)
            assertFalse(File(dir, "escape.txt").exists())
        } finally {
            dir.deleteRecursively()
        }
    }

    private fun writeSyntheticTarBz2(target: File, entries: Map<String, ByteArray>) {
        val rawOut = ByteArrayOutputStream()
        BZip2CompressorOutputStream(rawOut).use { bz ->
            TarArchiveOutputStream(bz).use { tar ->
                tar.setLongFileMode(TarArchiveOutputStream.LONGFILE_POSIX)
                for ((name, data) in entries) {
                    val entry = TarArchiveEntry(name)
                    entry.size = data.size.toLong()
                    tar.putArchiveEntry(entry)
                    tar.write(data)
                    tar.closeArchiveEntry()
                }
            }
        }
        target.writeBytes(rawOut.toByteArray())
    }
}
