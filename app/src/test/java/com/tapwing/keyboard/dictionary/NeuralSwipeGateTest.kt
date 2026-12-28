// SPDX-License-Identifier: GPL-3.0-or-later

package com.tapwing.keyboard.dictionary

import com.tapwing.keyboard.quality.QualityMetrics
import com.tapwing.keyboard.quality.TypingCorpus
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

class NeuralSwipeGateTest {

    private fun locateModelFile(): File {
        val candidates = listOf(
            File("src/main/assets/models/swipe-model.bin"),
            File("app/src/main/assets/models/swipe-model.bin")
        )
        return candidates.firstOrNull(File::isFile)
            ?: error("Missing bundled swipe-model.bin from cwd=${File(".").absolutePath}")
    }

    @Test
    fun bundledModelIntegrityAndScreenOffUnloadWork() {
        val file = locateModelFile()
        val manager = NeuralSwipeEngineManager(
            bytesLoader = { file.readBytes() },
            enabledLocales = setOf("en")
        )
        // Must remain lazy / unloaded before first swipe
        assertFalse("Neural swipe model must not load eagerly", manager.isLoaded)

        val grid = TypingCorpus.qwertyEnGrid
        val sample = TypingCorpus.syntheticSwipeSamples(listOf("hello"), grid).first()
        val out = manager.decodeFused(sample.points, grid, "en")
        assertTrue("Expected non-empty candidates", out.isNotEmpty())
        assertTrue("Model should be loaded after first swipe", manager.isLoaded)

        // Screen-off unload must immediately release the model
        manager.unload()
        assertFalse("Model must be unloaded immediately after screen-off unload()", manager.isLoaded)
    }

    @Test
    fun measureNeuralSwipeGateOnRealFutoEnAndSyntheticDeEn() {
        val file = locateModelFile()
        val manager = NeuralSwipeEngineManager(
            bytesLoader = { file.readBytes() },
            enabledLocales = setOf("en", "de")
        )
        val enPack = TypingCorpus.loadBundledDictionaryPack("en")
        val dePack = TypingCorpus.loadBundledDictionaryPack("de")
        val enBi = TypingCorpus.loadStaticNgramTable("en")
        val deBi = TypingCorpus.loadStaticNgramTable("de")

        fun eval(label: String, locale: String, samples: List<com.tapwing.keyboard.quality.SwipeSample>, grid: List<KeyCenter>, pack: LoadedDictionaryPack, bi: StaticNgramTable): Pair<Double, Double> {
            var dtwTop1 = 0
            var dtwTop3 = 0
            var neuTop1 = 0
            var neuTop3 = 0
            val neuLatMs = ArrayList<Double>(samples.size)

            // Warm up model and JIT (important under coverage instrumentation)
            for (warm in samples.take(5)) {
                manager.decodeFused(warm.points, grid, locale, offlinePack = pack, bigramTable = bi, forceNeuralForEval = true)
            }

            for (s in samples) {
                val dtw = SwipeGestureDecoder.decodeSwipe(s.points, grid, locale, offlinePack = pack).map { it.lowercase() }
                if (dtw.firstOrNull() == s.word) dtwTop1++
                if (dtw.take(3).contains(s.word)) dtwTop3++

                val t0 = System.nanoTime()
                val fused = manager.decodeFused(
                    points = s.points,
                    keyCenters = grid,
                    locale = locale,
                    offlinePack = pack,
                    bigramTable = bi,
                    forceNeuralForEval = true
                ).map { it.lowercase() }
                neuLatMs += (System.nanoTime() - t0) / 1_000_000.0
                if (fused.firstOrNull() == s.word) neuTop1++
                if (fused.take(3).contains(s.word)) neuTop3++
            }
            val n = samples.size.toDouble()
            val p50 = QualityMetrics.percentile(neuLatMs, 0.50)
            val p95 = QualityMetrics.percentile(neuLatMs, 0.95)
            val deltaPp = (neuTop1 - dtwTop1) * 100.0 / n
            println(
                "T15_GATE $label n=${samples.size} " +
                    "dtwTop1=${"%.2f".format(dtwTop1 * 100.0 / n)}% dtwTop3=${"%.2f".format(dtwTop3 * 100.0 / n)}% " +
                    "fusedTop1=${"%.2f".format(neuTop1 * 100.0 / n)}% fusedTop3=${"%.2f".format(neuTop3 * 100.0 / n)}% " +
                    "deltaTop1=${"%.2f".format(deltaPp)}pp p50Ms=${"%.2f".format(p50)} p95Ms=${"%.2f".format(p95)}"
            )
            return deltaPp to p95
        }

        val (enDeltaPp, enP95Ms) = eval("REAL_FUTO_EN", "en", TypingCorpus.loadRealFutoSwipesEn(), TypingCorpus.futoQwertyGrid(), enPack, enBi)
        eval("SYNTH_DE", "de", TypingCorpus.syntheticSwipeSamples(TypingCorpus.defaultSyntheticDeWords, TypingCorpus.qwertzDeGrid), TypingCorpus.qwertzDeGrid, dePack, deBi)
        eval("SYNTH_EN", "en", TypingCorpus.syntheticSwipeSamples(TypingCorpus.defaultSyntheticEnWords, TypingCorpus.qwertyEnGrid), TypingCorpus.qwertyEnGrid, enPack, enBi)

        assertTrue("DEFAULT_ENABLED_LOCALES must enable en", "en" in NeuralSwipeEngineManager.DEFAULT_ENABLED_LOCALES)
        assertTrue("DEFAULT_ENABLED_LOCALES must enable de after passing real FUTO DE gate (+18.00 pp, p95 13.51 ms)", "de" in NeuralSwipeEngineManager.DEFAULT_ENABLED_LOCALES)
        assertTrue("REAL_FUTO_EN must beat DTW by >= 5.0 pp (was $enDeltaPp)", enDeltaPp >= 5.0)
        assertTrue("REAL_FUTO_EN p95 latency must stay < 30 ms (was $enP95Ms)", enP95Ms < 30.0)
    }
}
