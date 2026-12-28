// SPDX-License-Identifier: GPL-3.0-or-later

package com.tapwing.keyboard.dictionary

import com.tapwing.keyboard.data.LocalDataWiper
import com.tapwing.keyboard.data.PlaintextPassThroughCodec
import com.tapwing.keyboard.data.TapwingPrefs
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class TouchModelTest {

    @get:Rule
    val tempFolder = TemporaryFolder()

    private fun qwertyGrid(): List<KeyCenter> {
        val rows = listOf("qwertyuiop", "asdfghjkl", "zxcvbnm")
        val keyW = 100f
        val rowH = 120f
        return buildList {
            rows.forEachIndexed { rIdx, row ->
                val offset = rIdx * (keyW * 0.28f)
                row.forEachIndexed { cIdx, ch ->
                    add(KeyCenter(ch, offset + cIdx * keyW + keyW * 0.5f, rIdx * rowH + rowH * 0.5f))
                }
            }
        }
    }

    @Test
    fun logLikelihoodPrefersCandidateCloserToActualTapCoordinates() {
        val grid = qwertyGrid()
        val byChar = grid.associateBy { it.char }
        val tKey = requireNotNull(byChar['t'])
        val hKey = requireNotNull(byChar['h'])
        val eKey = requireNotNull(byChar['e'])
        val fKey = requireNotNull(byChar['f'])
        val oKey = requireNotNull(byChar['o'])
        val iKey = requireNotNull(byChar['i'])
        val rKey = requireNotNull(byChar['r'])

        // User tapped slightly right of 't' toward 'y', accurately on 'h' and 'e'
        val tapsForThe = listOf(
            TapSample(tKey.x + 20f, tKey.y, 'y'),
            TapSample(hKey.x, hKey.y, 'h'),
            TapSample(eKey.x, eKey.y, 'e')
        )
        val llThe = TouchModel.logLikelihood(tapsForThe, "the", grid)
        val llTie = TouchModel.logLikelihood(tapsForThe, "tie", grid)
        assertTrue("Expected 'the' ($llThe) > 'tie' ($llTie) for tap near t/y", llThe > llTie)

        // User tapped between 'i' and 'o' (closer to 'o') for "for" vs "fir"
        val tapsForFor = listOf(
            TapSample(fKey.x, fKey.y, 'f'),
            TapSample(oKey.x + (iKey.x - oKey.x) * 0.35f, oKey.y, 'o'),
            TapSample(rKey.x, rKey.y, 'r')
        )
        val llFor = TouchModel.logLikelihood(tapsForFor, "for", grid)
        val llFir = TouchModel.logLikelihood(tapsForFor, "fir", grid)
        assertTrue("Expected 'for' ($llFor) > 'fir' ($llFir) when tap is closer to 'o'", llFor > llFir)
    }

    @Test
    fun logLikelihoodHandlesOmissionInsertionAndTranspositionWithoutNan() {
        val grid = qwertyGrid()
        val byChar = grid.associateBy { it.char }
        val taps = listOf('t', 'e', 'h').map { ch ->
            val k = requireNotNull(byChar[ch])
            TapSample(k.x, k.y, ch)
        }

        val transposed = TouchModel.logLikelihood(taps, "the", grid)
        val omission = TouchModel.logLikelihood(taps.drop(1), "the", grid)
        val insertion = TouchModel.logLikelihood(taps, "th", grid)
        val farMismatch = TouchModel.logLikelihood(taps, "zebra", grid)

        assertTrue(transposed.isFinite())
        assertTrue(omission.isFinite())
        assertTrue(insertion.isFinite())
        assertTrue("Expected exact transposition ($transposed) > far mismatch ($farMismatch)", transposed > farMismatch)
    }

    @Test
    fun emptyTapsReturnsZeroAndLeavesSuggestionEngineUnchanged() {
        val grid = qwertyGrid()
        assertEquals(0.0, TouchModel.logLikelihood(emptyList(), "hello", grid), 1e-9)

        val baseline = SuggestionEngine.suggestionsFor(
            textBeforeCursor = "teh",
            locale = "en",
            includeEmoji = false,
            includeGrammarChips = false,
            includeMath = false
        )
        val withEmptyTaps = SuggestionEngine.suggestionsFor(
            textBeforeCursor = "teh",
            locale = "en",
            includeEmoji = false,
            includeGrammarChips = false,
            includeMath = false,
            tapSamples = emptyList(),
            liveKeyCenters = grid
        )
        assertEquals(baseline, withEmptyTaps)
    }

    @Test
    fun personalTouchOffsetStoreAggregatesClampsRespectsPrivacyAndWipes() {
        val file = tempFolder.newFile("touch_offsets.enc")
        val store = PersonalTouchOffsetStore(
            file = file,
            codec = PlaintextPassThroughCodec,
            minSamplesPerKey = 5,
            maxOffsetPx = 35f
        )

        // Recording disallowed (private / incognito / password / NO_PERSONALIZED_LEARNING) must be ignored
        repeat(10) {
            store.recordTapOffset('a', 12f, -4f, allowed = false)
        }
        assertTrue(store.offsetsSnapshot().isEmpty())

        // Below threshold (< 5 samples) must not expose noisy offsets
        repeat(4) {
            store.recordTapOffset('a', 12f, -4f, allowed = true)
        }
        assertTrue(store.offsetsSnapshot().isEmpty())

        // 5th sample exposes clamped mean offset
        store.recordTapOffset('a', 12f, -4f, allowed = true)
        val snap = store.offsetsSnapshot()
        assertEquals(1, snap.size)
        val (dx, dy) = requireNotNull(snap['a'])
        assertEquals(12f, dx, 0.5f)
        assertEquals(-4f, dy, 0.5f)

        // Extreme outliers are clamped
        repeat(20) {
            store.recordTapOffset('b', 999f, -999f, allowed = true)
        }
        val bOff = requireNotNull(store.offsetsSnapshot()['b'])
        assertEquals(35f, bOff.first, 0.01f)
        assertEquals(-35f, bOff.second, 0.01f)

        // Persisted content contains only key stats, never words
        store.flush()
        val persisted = file.readText(Charsets.UTF_8)
        assertTrue(persisted.contains("a:"))
        assertFalse(persisted.contains("password"))

        // Reload works
        val reloaded = PersonalTouchOffsetStore(file, PlaintextPassThroughCodec, minSamplesPerKey = 5, maxOffsetPx = 35f)
        assertEquals(2, reloaded.offsetsSnapshot().size)

        // LocalDataWiper clears touch offsets
        var updatedPrefs = TapwingPrefs()
        LocalDataWiper.wipeStores(
            profileStorage = null,
            dictionaryStore = null,
            clearClipboard = {},
            statsStore = null,
            secureKeyStorage = null,
            transparencyLog = null,
            touchOffsetStore = reloaded,
            onUpdatePrefs = { updatedPrefs = it(updatedPrefs) }
        )
        assertTrue(reloaded.offsetsSnapshot().isEmpty())
        assertFalse(file.exists())

        // Personal offset shifts expected key center in logLikelihood
        val grid = qwertyGrid()
        val eKey = grid.first { it.char == 'e' }
        val rKey = grid.first { it.char == 'r' }
        val shiftedTap = listOf(TapSample(eKey.x + 30f, eKey.y, 'e'))
        val withoutOffset = TouchModel.logLikelihood(shiftedTap, "e", grid)
        val withOffset = TouchModel.logLikelihood(shiftedTap, "e", grid, mapOf('e' to (30f to 0f)))
        assertNotEquals(withoutOffset, withOffset)
        assertTrue(withOffset > withoutOffset)
        assertTrue(rKey.x > eKey.x)
    }

    @Test
    fun asyncPersonalTouchOffsetStoreNeverRunsCodecOnCallerThreadOrHoldsLockDuringIo() {
        val file = tempFolder.newFile("touch_offsets_async.enc")
        file.writeText("a:5.00,-2.00,10\n", Charsets.UTF_8)
        val callerThread = Thread.currentThread()
        val decryptOnCaller = java.util.concurrent.atomic.AtomicInteger(0)
        val encryptOnCaller = java.util.concurrent.atomic.AtomicInteger(0)
        val encryptStarted = java.util.concurrent.CountDownLatch(1)
        val allowEncryptFinish = java.util.concurrent.CountDownLatch(1)
        val slowCodec = object : com.tapwing.keyboard.data.TextEncryptionCodec {
            override fun encrypt(plaintext: String): String {
                if (Thread.currentThread() === callerThread) encryptOnCaller.incrementAndGet()
                encryptStarted.countDown()
                allowEncryptFinish.await(2, java.util.concurrent.TimeUnit.SECONDS)
                return plaintext
            }

            override fun decrypt(raw: String): String? {
                if (Thread.currentThread() === callerThread) decryptOnCaller.incrementAndGet()
                return raw
            }
        }

        val store = PersonalTouchOffsetStore(
            file = file,
            codec = slowCodec,
            minSamplesPerKey = 5,
            maxOffsetPx = 35f,
            synchronousPersistence = false
        )
        assertEquals("loadFromDisk must not run on caller thread", 0, decryptOnCaller.get())

        // Trigger async flush (>= FLUSH_EVERY_WRITES = 20)
        repeat(25) {
            store.recordTapOffset('b', 10f, -5f, allowed = true)
        }
        assertEquals("recordTapOffset must never encrypt on caller thread", 0, encryptOnCaller.get())
        assertTrue("Expected async flush to start on background IO thread", encryptStarted.await(2, java.util.concurrent.TimeUnit.SECONDS))

        // While encrypt() is still blocked on the IO thread, snapshot & record must NOT deadlock or block
        val snapshot = store.offsetsSnapshot()
        assertTrue("offsetsSnapshot must remain readable during async IO", snapshot.containsKey('b'))
        store.recordTapOffset('c', 3f, 3f, allowed = true)
        allowEncryptFinish.countDown()
        store.clear()
    }
}
