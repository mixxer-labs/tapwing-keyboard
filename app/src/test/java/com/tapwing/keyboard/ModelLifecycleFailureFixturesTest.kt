// SPDX-License-Identifier: GPL-3.0-or-later

package com.tapwing.keyboard

import com.tapwing.keyboard.ai.DownloadIntegrityVerifier
import com.tapwing.keyboard.ai.LocalModelKind
import com.tapwing.keyboard.ai.LocalModelSpec
import com.tapwing.keyboard.ai.TarBz2Extractor
import com.tapwing.keyboard.data.VoiceDictationMode
import com.tapwing.keyboard.data.VoiceProcessingMode
import com.tapwing.keyboard.ime.StylusGesture
import com.tapwing.keyboard.ime.StylusGestureRecognizer
import com.tapwing.keyboard.ime.StylusStroke
import com.tapwing.keyboard.ui.keyboard.RichHapticsEngine
import com.tapwing.keyboard.voice.InstalledVoiceModels
import com.tapwing.keyboard.voice.VoiceFinalEngine
import com.tapwing.keyboard.voice.VoicePipelinePolicy
import com.tapwing.keyboard.voice.VoicePolicyInput
import org.apache.commons.compress.archivers.tar.TarArchiveEntry
import org.apache.commons.compress.archivers.tar.TarArchiveOutputStream
import org.apache.commons.compress.compressors.bzip2.BZip2CompressorOutputStream
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.ByteArrayOutputStream
import java.io.File

/**
 * Failure-mode fixtures for model lifecycle integrity (A12) and optional hardware
 * fallbacks (A18).
 */
class ModelLifecycleFailureFixturesTest {

    @get:Rule
    val tempFolder = TemporaryFolder()

    @Test
    fun verifierRejectsTruncatedOversizedZeroByteMissingAndCorruptedFiles() {
        val valid = File(tempFolder.root, "ok.bin").apply { writeBytes("tapwing-ok-payload".toByteArray()) }
        val sha = DownloadIntegrityVerifier.sha256Of(valid)
        val size = valid.length()

        assertTrue(DownloadIntegrityVerifier.verify(valid, size, sha).isSuccess)
        assertTrue(DownloadIntegrityVerifier.verify(valid, size + 10, sha).isFailure) // truncated
        assertTrue(DownloadIntegrityVerifier.verify(valid, size - 2, sha).isFailure)  // oversized

        val empty = File(tempFolder.root, "empty.bin").apply { writeBytes(ByteArray(0)) }
        assertTrue(DownloadIntegrityVerifier.verify(empty, size, sha).isFailure)

        val missing = File(tempFolder.root, "missing.bin")
        assertTrue(DownloadIntegrityVerifier.verify(missing, size, sha).isFailure)

        val badSha = (if (sha.startsWith("a")) "b" else "a") + sha.drop(1)
        assertTrue(DownloadIntegrityVerifier.verify(valid, size, badSha).isFailure)
    }

    @Test
    fun truncatedAndPathTraversalArchivesNeverActivateGarbage() {
        val truncated = File(tempFolder.root, "truncated.tar.bz2").apply {
            writeBytes(byteArrayOf('B'.code.toByte(), 'Z'.code.toByte(), 'h'.code.toByte(), 0x39, 0x11))
        }
        val outTruncated = File(tempFolder.root, "out_trunc")
        assertTrue(runCatching { TarBz2Extractor.extract(truncated, outTruncated) }.isFailure)

        val traversal = File(tempFolder.root, "traversal.tar.bz2")
        val raw = ByteArrayOutputStream()
        BZip2CompressorOutputStream(raw).use { bz ->
            TarArchiveOutputStream(bz).use { tar ->
                val data = "evil".toByteArray()
                val entry = TarArchiveEntry("../escape.bin").apply { size = data.size.toLong() }
                tar.putArchiveEntry(entry)
                tar.write(data)
                tar.closeArchiveEntry()
            }
        }
        traversal.writeBytes(raw.toByteArray())
        val outTraversal = File(tempFolder.root, "out_trav")
        val result = runCatching { TarBz2Extractor.extract(traversal, outTraversal) }
        assertTrue("Path traversal archive must fail", result.isFailure)
        assertFalse("Escaped file must not exist", File(tempFolder.root, "escape.bin").exists())
    }

    @Test
    fun coolingDownLocalEngineNeverSilentlyEscalatesToNonLocalSystemSpeech() {
        val offline = LocalModelSpec(
            id = "sherpa-local-cooldown",
            kind = LocalModelKind.SHERPA_TRANSDUCER,
            displayName = "Offline",
            fileName = "offline",
            approxSizeMb = 100,
            minRamGb = 3,
            downloadUrl = "https://example.invalid/offline.tar.bz2",
            repoUrl = "https://example.invalid/offline",
            summaryDe = "Offline",
            summaryEn = "Offline",
            supportedLanguages = setOf("de", "en"),
            supportsMultilingualCodeSwitching = true
        )
        val plan = VoicePipelinePolicy.createPlan(
            VoicePolicyInput(
                processingMode = VoiceProcessingMode.AUTOMATIC,
                writingMode = VoiceDictationMode.NATURAL_CLEANUP,
                installedModels = InstalledVoiceModels(offlineSpeechModel = offline),
                androidSystemSpeechAvailable = true,
                allowSystemSpeechFallbackConsent = false,
                sessionEngineFailures = mapOf(VoicePipelinePolicy.ENGINE_KEY_LOCAL_OFFLINE to 2)
            )
        )
        assertEquals(VoiceFinalEngine.NONE, plan.finalEngine)
        assertFalse("Must fail closed instead of using non-local system recognizer", plan.allowSystemSpeechFallback)
    }

    @Test
    fun optionalHardwareFallbacksDegradeCleanly() {
        assertFalse(RichHapticsEngine.shouldUseHardwareBlur(apiLevel = 30, powerSaveMode = false, highContrast = false))
        assertFalse(RichHapticsEngine.shouldUseHardwareBlur(apiLevel = 35, powerSaveMode = true, highContrast = false))
        assertFalse(RichHapticsEngine.shouldUseHardwareBlur(apiLevel = 35, powerSaveMode = false, highContrast = true))
        val emptyGesture = StylusGestureRecognizer.classify(StylusStroke(emptyList()))
        assertEquals(StylusGesture.None, emptyGesture)
    }
}
