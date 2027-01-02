// SPDX-License-Identifier: MIT

package com.tapwing.keyboard.voice

import com.tapwing.keyboard.dictionary.AdaptiveDictionaryStore
import com.tapwing.keyboard.ime.VoiceCommitDiffEvent
import com.tapwing.keyboard.ime.VoiceCommitDiffReason
import com.tapwing.keyboard.ime.VoiceCommitDiffTracker
import com.tapwing.keyboard.ime.VoiceCoordinatorCore
import com.tapwing.keyboard.stt.AutoDiffLearner
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.nio.file.Files

class AutoDiffPrivacyAndVoiceEditTest {

    @Test
    fun diffTrackerRefusesCaptureAndClearsSnapshotOnAnyPrivacyGate() {
        val tracker = VoiceCommitDiffTracker()

        assertFalse(
            tracker.capture(
                committedText = "Hallo Frau Maier",
                editorGeneration = 1L,
                anchorStartOffset = 0,
                anchorEndOffset = 16,
                learningEnabled = true,
                incognitoMode = true,
                privateEditor = false,
                languageToolsAllowed = true
            )
        )
        assertFalse(tracker.hasSnapshot())

        assertFalse(
            tracker.capture(
                committedText = "Hallo Frau Maier",
                editorGeneration = 1L,
                anchorStartOffset = 0,
                anchorEndOffset = 16,
                learningEnabled = true,
                incognitoMode = false,
                privateEditor = true,
                languageToolsAllowed = true
            )
        )
        assertFalse(tracker.hasSnapshot())

        assertFalse(
            tracker.capture(
                committedText = "Hallo Frau Maier",
                editorGeneration = 1L,
                anchorStartOffset = 0,
                anchorEndOffset = 16,
                learningEnabled = true,
                incognitoMode = false,
                privateEditor = false,
                languageToolsAllowed = false
            )
        )
        assertFalse(tracker.hasSnapshot())

        // Capture succeeds when all gates permit learning, then switching incognito clears it.
        assertTrue(
            tracker.capture(
                committedText = "Hallo Frau Maier",
                editorGeneration = 2L,
                anchorStartOffset = 0,
                anchorEndOffset = 16,
                learningEnabled = true,
                incognitoMode = false,
                privateEditor = false,
                languageToolsAllowed = true
            )
        )
        assertTrue(tracker.hasSnapshot())
        assertNull(
            tracker.triggerDiffIfChanged(
                editedText = "Hallo Frau Meyer",
                reason = VoiceCommitDiffReason.MANUAL_EDIT,
                editorGeneration = 2L,
                learningEnabled = true,
                incognitoMode = false,
                privateEditor = false,
                languageToolsAllowed = false
            )
        )
        assertFalse(tracker.hasSnapshot())
    }

    @Test
    fun learnFromVoiceCommitDiffBlocksAllDisallowedModesAndStaleGenerations() {
        val tempDir = Files.createTempDirectory("autodiff-privacy-test").toFile()
        val store = AdaptiveDictionaryStore(File(tempDir, "dict.json"))
        try {
        val event = VoiceCommitDiffEvent(
            committedText = "Hallo Frau Maier",
            editedText = "Hallo Frau Meyer",
            reason = VoiceCommitDiffReason.MANUAL_EDIT,
            editorGeneration = 5L
        )
        assertEquals(
            0,
            VoiceCoordinatorCore.learnFromVoiceCommitDiff(
                event = event,
                dictionaryStore = store,
                learningEnabled = true,
                incognitoMode = true,
                privateEditor = false,
                languageToolsAllowed = true,
                currentEditorGeneration = 5L
            )
        )
        assertEquals(
            0,
            VoiceCoordinatorCore.learnFromVoiceCommitDiff(
                event = event,
                dictionaryStore = store,
                learningEnabled = true,
                incognitoMode = false,
                privateEditor = true,
                languageToolsAllowed = true,
                currentEditorGeneration = 5L
            )
        )
        assertEquals(
            0,
            VoiceCoordinatorCore.learnFromVoiceCommitDiff(
                event = event,
                dictionaryStore = store,
                learningEnabled = true,
                incognitoMode = false,
                privateEditor = false,
                languageToolsAllowed = false,
                currentEditorGeneration = 5L
            )
        )
        assertEquals(
            0,
            VoiceCoordinatorCore.learnFromVoiceCommitDiff(
                event = event,
                dictionaryStore = store,
                learningEnabled = true,
                incognitoMode = false,
                privateEditor = false,
                languageToolsAllowed = true,
                currentEditorGeneration = 6L
            )
        )
        assertNull(store.preferredVoiceCorrectionFor("Maier"))
        } finally {
            tempDir.deleteRecursively()
        }
    }

    @Test
    fun autoDiffDetectsSingleWordNameCorrection() {
        val fixes = AutoDiffLearner.correctionsFromEditedBlock(
            committedBlock = "Hallo Frau Maier",
            currentBeforeCursor = "Hallo Frau Meyer"
        )
        assertEquals(1, fixes.size)
        assertEquals("Maier", fixes.first().heardWord)
        assertEquals("Meyer", fixes.first().correctedWord)
    }

    @Test
    fun voiceEditExecutorAppliesReplaceAndDeleteDeterministically() {
        val replaceRes = VoiceEditExecutor.applyOps(
            initialText = "Wir treffen uns morgen um neun.",
            ops = listOf(VoiceEditOp.Replace("neun", "zehn")),
            locale = "de-DE"
        )
        assertNull(replaceRes.failedTarget)
        assertEquals(1, replaceRes.appliedOps)
        assertEquals("Wir treffen uns morgen um zehn.", replaceRes.updatedText)

        val deleteRes = VoiceEditExecutor.applyOps(
            initialText = "Bitte komm unbedingt morgen vorbei.",
            ops = listOf(VoiceEditOp.Delete("unbedingt")),
            locale = "de-DE"
        )
        assertNull(deleteRes.failedTarget)
        assertEquals("Bitte komm morgen vorbei.", deleteRes.updatedText)
    }
}
