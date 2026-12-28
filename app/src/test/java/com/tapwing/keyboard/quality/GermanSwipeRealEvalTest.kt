// SPDX-License-Identifier: GPL-3.0-or-later

package com.tapwing.keyboard.quality

import com.tapwing.keyboard.dictionary.NeuralSwipeDecoder
import com.tapwing.keyboard.dictionary.NeuralSwipeEngineManager
import com.tapwing.keyboard.dictionary.SknnSwipeModelLoader
import com.tapwing.keyboard.dictionary.SwipeDecodeRequest
import com.tapwing.keyboard.dictionary.SwipeGestureDecoder
import com.tapwing.keyboard.dictionary.SwipePrefixTrie
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * Evaluates real human FUTO German QWERTZ swipe traces (`futo_swipe_de_300.jsonl.gz`, MIT)
 * comparing geometric DTW vs bundled MIT `SKNN` v1 neural + DTW fusion.
 */
class GermanSwipeRealEvalTest {

    @Test
    fun measureRealGermanSwipeDtwVsNeuralFusion() {
        val samples = TypingCorpus.loadRealFutoSwipesDe()
        assertTrue("Expected 300 real DE FUTO swipes, got ${samples.size}", samples.size == 300)

        val grid = TypingCorpus.futoQwertzGrid()
        val pack = TypingCorpus.loadBundledDictionaryPack("de")
        val bigram = TypingCorpus.loadStaticNgramTable("de")
        val trigram: com.tapwing.keyboard.dictionary.TrigramTable? = null

        val modelFile = listOf(
            File("app/src/main/assets/${NeuralSwipeEngineManager.ASSET_PATH}"),
            File("src/main/assets/${NeuralSwipeEngineManager.ASSET_PATH}")
        ).firstOrNull { it.isFile } ?: error("Missing swipe-model.bin")
        val manager = NeuralSwipeEngineManager(bytesLoader = { modelFile.readBytes() })

        // Warm-up (matches real IME: model loaded once on first swipe)
        manager.decodeFused(
            points = samples.first().points,
            keyCenters = grid,
            locale = "de",
            offlinePack = pack,
            bigramTable = bigram,
            trigramTable = trigram,
            forceNeuralForEval = true
        )

        var dtwTop1 = 0
        var dtwTop3 = 0
        var fusedTop1 = 0
        var fusedTop3 = 0
        var dtwInVocab = 0
        val dtwLat = ArrayList<Double>(samples.size)
        val fusedLat = ArrayList<Double>(samples.size)
        val misses = ArrayList<String>()

        for (s in samples) {
            val target = s.word.lowercase()
            if (pack.contains(target)) dtwInVocab++

            val t0 = System.nanoTime()
            val dtw = SwipeGestureDecoder.decodeSwipe(
                points = s.points,
                keyCenters = grid,
                locale = "de",
                offlinePack = pack
            )
            dtwLat += (System.nanoTime() - t0) / 1_000_000.0
            if (dtw.firstOrNull()?.equals(s.word, ignoreCase = true) == true) dtwTop1++
            if (dtw.take(3).any { it.equals(s.word, ignoreCase = true) }) dtwTop3++

            val t1 = System.nanoTime()
            val fused = manager.decodeFused(
                points = s.points,
                keyCenters = grid,
                locale = "de",
                offlinePack = pack,
                bigramTable = bigram,
                trigramTable = trigram,
                forceNeuralForEval = true
            )
            fusedLat += (System.nanoTime() - t1) / 1_000_000.0
            if (fused.firstOrNull()?.equals(s.word, ignoreCase = true) == true) {
                fusedTop1++
            } else if (misses.size < 15) {
                misses += "${s.word} -> fused=${fused.take(3)} dtw=${dtw.take(3)} inPack=${pack.contains(target)}"
            }
            if (fused.take(3).any { it.equals(s.word, ignoreCase = true) }) fusedTop3++
        }

        val dtwSorted = dtwLat.sorted()
        val fusedSorted = fusedLat.sorted()
        val p50Dtw = dtwSorted[dtwSorted.size / 2]
        val p95Dtw = dtwSorted[(dtwSorted.size * 95) / 100]
        val p50Fused = fusedSorted[fusedSorted.size / 2]
        val p95Fused = fusedSorted[(fusedSorted.size * 95) / 100]

        println(
            "REAL_FUTO_DE (n=${samples.size}, inPack=$dtwInVocab): " +
                "DTW Top-1=${"%.2f".format(100.0 * dtwTop1 / samples.size)}% ($dtwTop1), " +
                "Top-3=${"%.2f".format(100.0 * dtwTop3 / samples.size)}% ($dtwTop3), " +
                "p50=${"%.2f".format(p50Dtw)}ms p95=${"%.2f".format(p95Dtw)}ms"
        )
        println(
            "REAL_FUTO_DE FUSED (SKNN+DTW): " +
                "Top-1=${"%.2f".format(100.0 * fusedTop1 / samples.size)}% ($fusedTop1), " +
                "Top-3=${"%.2f".format(100.0 * fusedTop3 / samples.size)}% ($fusedTop3), " +
                "p50=${"%.2f".format(p50Fused)}ms p95=${"%.2f".format(p95Fused)}ms"
        )
        misses.forEach { println("  MISS: $it") }
    }
}
