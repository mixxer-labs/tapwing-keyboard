// SPDX-License-Identifier: GPL-3.0-or-later

package com.tapwing.keyboard

import com.tapwing.keyboard.clipboard.ClipboardCategory
import com.tapwing.keyboard.clipboard.ClipboardClassifier
import com.tapwing.keyboard.clipboard.ClipboardClip
import com.tapwing.keyboard.clipboard.ClipboardPanelFilter
import com.tapwing.keyboard.clipboard.ClipboardStore
import com.tapwing.keyboard.data.ClipboardRetention
import com.tapwing.keyboard.data.DialectProfile
import com.tapwing.keyboard.data.PersonalProfile
import com.tapwing.keyboard.data.SmartFieldType
import com.tapwing.keyboard.dictionary.AdaptiveDictionaryStore
import com.tapwing.keyboard.dictionary.AutoCorrectAndGrammarRules
import com.tapwing.keyboard.dictionary.BavarianVocabulary
import com.tapwing.keyboard.dictionary.BundledDictionaryLoader
import com.tapwing.keyboard.dictionary.CandidateRanker
import com.tapwing.keyboard.dictionary.CustomDictionaryParser
import com.tapwing.keyboard.dictionary.DictionaryIndex
import com.tapwing.keyboard.dictionary.DictionaryPersistenceCodec
import com.tapwing.keyboard.dictionary.DictionaryPersistenceState
import com.tapwing.keyboard.dictionary.InlineMathEvaluator
import com.tapwing.keyboard.dictionary.KeyCenter
import com.tapwing.keyboard.dictionary.LoadedDictionaryPack
import com.tapwing.keyboard.dictionary.NaturalShortcuts
import com.tapwing.keyboard.dictionary.OfflineDictionaryPackManager
import com.tapwing.keyboard.dictionary.PackInstallState
import com.tapwing.keyboard.dictionary.ProfileLearningStore
import com.tapwing.keyboard.dictionary.SnippetPlaceholderResolver
import com.tapwing.keyboard.dictionary.SuggestionEngine
import com.tapwing.keyboard.dictionary.SwipeGestureDecoder
import com.tapwing.keyboard.dictionary.SwipePoint
import com.tapwing.keyboard.dictionary.TextSnippet
import com.tapwing.keyboard.dictionary.trimOuterMap
import com.tapwing.keyboard.dictionary.trimSubMap
import com.tapwing.keyboard.emoji.EmojiCatalog
import com.tapwing.keyboard.emoji.StickerCatalog
import com.tapwing.keyboard.undo.UndoAnchor
import com.tapwing.keyboard.undo.UndoManager
import com.tapwing.keyboard.undo.UndoReason
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.File
import java.nio.charset.StandardCharsets
import java.util.Date
import java.util.TimeZone
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream


class ClipboardAndUndoEdgesTest {

    @get:Rule
    val tempFolder = TemporaryFolder()

    // -------------------------------------------------------------------------
    // undo/UndoManager.kt
    // -------------------------------------------------------------------------

    @Test
    fun undoManager_overflowsBothStacksAndAttachesRawTranscript() {
        val manager = UndoManager(maxHistory = 2)

        assertFalse(manager.attachRawTranscript("ignored on empty"))
        assertFalse(manager.attachRawTranscript("   "))
        assertNull(manager.popUndo())
        assertNull(manager.popRedo())

        val anchor1 = UndoAnchor(before = "a", selected = "", after = "b", offset = 1)
        manager.record("a", "b", UndoReason.VOICE_INSERT, "v1", timestampMs = 1L, anchor = anchor1)
        assertTrue(manager.attachRawTranscript("raw one"))
        assertTrue(manager.attachRawTranscript("raw one")) // idempotent
        assertEquals("raw one", manager.activeBanner()?.rawTranscript)

        // Attach when banner was dismissed updates the stack top without resurrecting banner
        manager.dismissBanner()
        assertNull(manager.activeBanner())
        assertTrue(manager.attachRawTranscript("raw one updated"))
        assertNull(manager.activeBanner())

        // Unrelated typing while no banner active is a no-op
        manager.notifyUnrelatedTyping()

        // Overflow undo history (maxHistory = 2)
        manager.record("b", "c", UndoReason.AUTOCORRECT, "v2", timestampMs = 2L)
        manager.record("c", "d", UndoReason.INSERT, "v3", timestampMs = 3L)
        assertNull(manager.matchingUndo(UndoAnchor("", "", "", null)))

        val popped1 = manager.popUndo()
        assertEquals("d", popped1?.afterText)
        val popped2 = manager.popUndo()
        assertEquals("c", popped2?.afterText)
        assertFalse(manager.canUndo())
        assertTrue(manager.canRedo())

        // Redo back and exceed maxHistory on stack
        val redone1 = manager.popRedo()
        assertEquals("c", redone1?.afterText)
        assertTrue(manager.canUndo())
        val redone2 = manager.popRedo()
        assertEquals("d", redone2?.afterText)
        assertFalse(manager.canRedo())

        // Trigger redoStack eviction branch when popping with smaller maxHistory
        val small = UndoManager(maxHistory = 1)
        small.record("x", "y", UndoReason.INSERT, "1")
        assertNotNull(small.popUndo())
        small.record("y", "z", UndoReason.INSERT, "2")
        assertNotNull(small.popUndo())
        assertTrue(small.canRedo())
        small.clear()
        assertFalse(small.canUndo())
        assertFalse(small.canRedo())
    }

    // -------------------------------------------------------------------------
    // clipboard/ClipboardClassifier.kt
    // -------------------------------------------------------------------------

    @Test
    fun clipboardClassifier_coversFiltersAgeMaskingAndPhoneEntityExtraction() {
        val emailClip = ClipboardClip("1", "alice@example.org", 10L)
        val phoneClip = ClipboardClip("2", "+49 170 1234567", 10L)
        val addrClip = ClipboardClip("3", "Musterstraße 12, 80331 München", 10L)
        val imgClip = ClipboardClip("4", "Screenshot", 10L, imagePath = "/tmp/fake.webp")

        assertTrue(ClipboardClassifier.matchesFilter(emailClip, ClipboardPanelFilter.CONTACTS_ADDRESS))
        assertTrue(ClipboardClassifier.matchesFilter(phoneClip, ClipboardPanelFilter.CONTACTS_ADDRESS))
        assertTrue(ClipboardClassifier.matchesFilter(addrClip, ClipboardPanelFilter.CONTACTS_ADDRESS))
        assertFalse(ClipboardClassifier.matchesFilter(imgClip, ClipboardPanelFilter.CONTACTS_ADDRESS))
        assertFalse(ClipboardClassifier.matchesFilter(imgClip, ClipboardPanelFilter.LINKS))
        assertFalse(ClipboardClassifier.matchesFilter(imgClip, ClipboardPanelFilter.CODES))
        assertFalse(ClipboardClassifier.matchesFilter(imgClip, ClipboardPanelFilter.TEXT))
        assertTrue(ClipboardClassifier.matchesFilter(imgClip, ClipboardPanelFilter.IMAGES))

        assertEquals("••••", ClipboardClassifier.maskSensitivePreview("123", isVerificationCode = true))
        assertEquals("••••••••", ClipboardClassifier.maskSensitivePreview("1234567890", isVerificationCode = true))
        assertEquals("••••••••", ClipboardClassifier.maskSensitivePreview("supersecretpassword", isVerificationCode = false))

        assertEquals("", ClipboardClassifier.formatCompactAge(0L, 10_000L, german = true))
        assertEquals("Jetzt", ClipboardClassifier.formatCompactAge(10_000L, 15_000L, german = true))
        assertEquals("Now", ClipboardClassifier.formatCompactAge(10_000L, 15_000L, german = false))
        assertEquals("5m", ClipboardClassifier.formatCompactAge(0L.coerceAtLeast(1_000L), 301_000L, german = false))
        assertEquals("2h", ClipboardClassifier.formatCompactAge(1_000L, 7_201_000L, german = true))
        assertEquals("3d", ClipboardClassifier.formatCompactAge(1_000L, 259_201_000L, german = false))

        val block = "Kontakt: max@example.de\nWeb: https://tapwing.org.\nTel: +49 170 5556677\nDein Verifizierungscode ist 482910"
        val entities = ClipboardClassifier.extractEntities(block, maxEntities = 4)
        assertTrue(entities.any { it.category == ClipboardCategory.EMAIL })
        assertTrue(entities.any { it.category == ClipboardCategory.URL && it.value == "https://tapwing.org" })
        assertTrue(entities.any { it.category == ClipboardCategory.CODE && it.value == "482910" })
        val phoneBlock = "Erreichbar unter +49 170 5556677 oder im Büro"
        val phoneEntities = ClipboardClassifier.extractEntities(phoneBlock, maxEntities = 3)
        assertTrue(phoneEntities.any { it.category == ClipboardCategory.PHONE })
    }

    // -------------------------------------------------------------------------
    // clipboard/ClipboardStore.kt
    // -------------------------------------------------------------------------

    @Test
    fun clipboardStore_coversEditingMergeSoftDeleteRestoreFlushAndQuota() {
        var now = 1_000_000L
        val dir = tempFolder.newFolder("clip_store")
        val file = File(dir, "clipboard.json")
        val store = ClipboardStore(storageFile = file, synchronousPersistence = true, clockMs = { now })

        // Edit merge branch: editing clip1 to match clip2 merges pinned state
        store.addManualClip("alpha", pinned = true)
        now += 100
        store.addManualClip("beta", pinned = false)
        val betaId = store.items.value.first { it.text == "beta" }.id
        now += 100
        assertTrue(store.editClip(betaId, "alpha"))
        assertEquals(1, store.items.value.size)
        assertTrue(store.items.value.first().pinned)

        // Truncate fallback with high surrogate at maxChars boundary
        val emojiLead = "\uD83D\uDE00".repeat(3000)
        store.addClip(emojiLead)
        assertTrue(store.items.value.first().text.length <= 5000)

        // Image clip soft-delete, restore, and commitPendingDeletions
        val imgFile1 = File(dir, "img1.webp").apply { writeBytes(ByteArray(128) { 1 }) }
        val imgFile2 = File(dir, "img2.webp").apply { writeBytes(ByteArray(128) { 2 }) }
        val clip1 = store.addImageClip(imgFile1.absolutePath, displayLabel = "Shot 1")!!
        now += 10
        val clip2 = store.addImageClip(imgFile2.absolutePath, displayLabel = "Shot 2")!!

        // deleteClip queues image deletion without removing immediately
        val deleted1 = store.deleteClip(clip1.id, ClipboardRetention.DAYS_7, 100)
        assertNotNull(deleted1)
        assertTrue(imgFile1.exists())

        // Restoring cancels pending deletion
        store.restoreClips(listOf(clip1), ClipboardRetention.DAYS_7, 100)
        assertTrue(store.items.value.any { it.id == clip1.id })

        // deleteClips + clearUnpinned + prune flush pending image deletions
        store.deleteClips(setOf(clip1.id), ClipboardRetention.DAYS_7, 100)
        val removedUnpinned = store.clearUnpinned(ClipboardRetention.DAYS_7, 100)
        assertTrue(removedUnpinned.any { it.id == clip2.id })
        assertFalse(imgFile1.exists()) // flushed by clearUnpinned
        assertTrue(imgFile2.exists())  // still pending

        store.restoreClips(removedUnpinned, ClipboardRetention.DAYS_7, 100)
        assertTrue(store.items.value.any { it.id == clip2.id })
        store.deleteClip(clip2.id, ClipboardRetention.DAYS_7, 100)
        store.commitPendingDeletions()
        assertFalse(imgFile2.exists())

        // Clear remaining unpinned text clip, then clearUnpinned on empty/pinned-only store returns emptyList
        assertFalse(store.clearUnpinned(ClipboardRetention.DAYS_7, 100).isEmpty())
        assertTrue(store.clearUnpinned(ClipboardRetention.DAYS_7, 100).isEmpty())

        // prune & syncIfClearedExternally
        store.prune(ClipboardRetention.DAYS_7, 100)
        assertFalse(store.syncIfClearedExternally())

        // Async persistence + flush()
        val asyncFile = File(dir, "async_clip.json")
        val asyncStore = ClipboardStore(storageFile = asyncFile, synchronousPersistence = false, clockMs = { now })
        asyncStore.flush() // dirty == false branch
        asyncStore.addClip("hello async clip")
        asyncStore.flush()
        assertTrue(asyncFile.isFile)
        asyncStore.addClip("second async clip")
        Thread.sleep(1_100L) // allow 800 ms scheduled debounced flush to run
        val reloadedAsync = ClipboardStore(storageFile = asyncFile, synchronousPersistence = true)
        assertTrue(reloadedAsync.items.value.any { it.text == "second async clip" })

        // Legacy plaintext file with blocked OTP triggers migration cleanup
        val migFile = File(dir, "mig_clip.json")
        val migImg = File(dir, "mig.webp").apply { writeBytes(ByteArray(64) { 3 }) }
        val legacyArr = JSONArray().apply {
            put(JSONObject().apply {
                put("id", "otp1")
                put("text", "123456")
                put("ts", now)
                put("pinned", false)
            })
            put(JSONObject().apply {
                put("id", "ok1")
                put("text", "keep me")
                put("ts", now)
                put("pinned", false)
            })
            put(JSONObject().apply {
                put("id", "im1")
                put("text", "img")
                put("ts", now)
                put("pinned", false)
                put("imagePath", migImg.absolutePath)
            })
            put(JSONObject().apply {
                put("id", "im2")
                put("text", "img dup")
                put("ts", now + 5)
                put("pinned", false)
                put("imagePath", migImg.absolutePath)
            })
        }
        migFile.writeText(legacyArr.toString(), StandardCharsets.UTF_8)
        val migrated = ClipboardStore(storageFile = migFile, synchronousPersistence = true)
        assertEquals(2, migrated.items.value.size)
        assertTrue(migrated.items.value.none { it.text == "123456" })
    }

    @Test
    fun clipboardStore_evictsOldestPinnedImagesWhenOverQuota() {
        val dir = tempFolder.newFolder("clip_quota")
        val file = File(dir, "clipboard.json")
        val big1 = File(dir, "big1.webp")
        val big2 = File(dir, "big2.webp")
        val big3 = File(dir, "big3.webp")
        java.io.RandomAccessFile(big1, "rw").use { it.setLength(20L * 1024L * 1024L) }
        java.io.RandomAccessFile(big2, "rw").use { it.setLength(20L * 1024L * 1024L) }
        java.io.RandomAccessFile(big3, "rw").use { it.setLength(20L * 1024L * 1024L) }

        val arr = JSONArray().apply {
            listOf(
                Triple("p1", big1, 10_000L),
                Triple("p2", big2, 10_100L),
                Triple("p3", big3, 10_200L)
            ).forEach { (id, f, ts) ->
                put(JSONObject().apply {
                    put("id", id)
                    put("text", id)
                    put("ts", ts)
                    put("pinned", true)
                    put("imagePath", f.absolutePath)
                    put("imageDigest", "digest_$id")
                })
            }
        }
        file.writeText(arr.toString(), StandardCharsets.UTF_8)
        val store = ClipboardStore(storageFile = file, synchronousPersistence = true, clockMs = { 10_300L })

        // Total 60 MB > 50 MB quota across pinned images -> oldest pinned image (p1) must be evicted
        assertFalse(store.items.value.any { it.id == "p1" })
        assertTrue(store.items.value.any { it.id == "p2" })
        assertTrue(store.items.value.any { it.id == "p3" })
        assertFalse(big1.exists())
    }

}
