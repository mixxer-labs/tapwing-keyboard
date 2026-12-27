// SPDX-License-Identifier: GPL-3.0-or-later

package com.tapwing.keyboard.quality

import com.tapwing.keyboard.dictionary.KeyCenter
import com.tapwing.keyboard.dictionary.SuggestionEngine
import com.tapwing.keyboard.dictionary.SwipeGestureDecoder
import com.tapwing.keyboard.dictionary.TapSample
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * T0.2 Quality Harness unit tests and deterministic DE/EN typing & swipe evaluation runner.
 *
 * Uses held-out Tatoeba sentence corpora (2,000 DE + 2,000 EN) and 300 real human FUTO swipe
 * traces (EN), plus clearly tagged synthetic swipe sets (DE/EN).
 */
class QualityHarnessTest {

    @Test
    fun corpusLoadsFullHeldOutSetsAndRealFutoSwipes() {
        val de = TypingCorpus.loadSentences("de")
        val en = TypingCorpus.loadSentences("en")
        val futo = TypingCorpus.loadRealFutoSwipesEn()

        assertTrue("Expected >= 2000 DE sentences, got ${de.size}", de.size >= 2000)
        assertTrue("Expected >= 2000 EN sentences, got ${en.size}", en.size >= 2000)
        assertTrue("Expected >= 300 real FUTO EN swipes, got ${futo.size}", futo.size >= 300)
        assertTrue("All real FUTO swipes must be tagged REAL_FUTO", futo.all { it.kind == SwipeDatasetKind.REAL_FUTO })
        assertTrue("Every DE sentence id must satisfy held-out rule id % 10 == 9", de.all { it.id % 10L == 9L })
        assertTrue("Every EN sentence id must satisfy held-out rule id % 10 == 9", en.all { it.id % 10L == 9L })
        assertTrue("All FUTO traces must have >= 6 points", futo.all { it.points.size >= 6 })
    }

    @Test
    fun touchNoiseSimulatorIsDeterministicAndCoversAllErrorKinds() {
        val sentences = TypingCorpus.loadSentences("en").take(250)
        val simA = TouchNoiseSimulator(seed = 42L)
        val simB = TouchNoiseSimulator(seed = 42L)
        val config = NoiseConfig(
            tapSigmaRatio = 0.28f,
            omissionProb = 0.08,
            transpositionProb = 0.08,
            missingSpaceProb = 0.06,
            accidentalSpaceProb = 0.06,
            missedSpacebarProb = 0.06
        )

        val firstA = simA.corruptSentence(sentences.first().words, TypingCorpus.qwertyEnGrid, config)
        val firstB = simB.corruptSentence(sentences.first().words, TypingCorpus.qwertyEnGrid, config)
        assertEquals("Same seed must produce identical noisy tokens", firstA, firstB)

        val seenKinds = mutableSetOf<NoiseKind>()
        for (sentence in sentences) {
            simA.corruptSentence(sentence.words, TypingCorpus.qwertyEnGrid, config)
                .forEach { seenKinds += it.noiseKind }
        }
        assertEquals("Simulator must cover every noise kind", NoiseKind.entries.toSet(), seenKinds)
    }

    @Test
    fun qualityMetricsAndRegressionGateWorkCorrectly() {
        assertEquals(0.0, QualityMetrics.wordErrorRate(listOf("hallo", "welt"), listOf("Hallo", "welt")), 1e-9)
        assertEquals(0.5, QualityMetrics.wordErrorRate(listOf("hallo", "welt"), listOf("hallo", "wald")), 1e-9)
        assertEquals(0.4, QualityMetrics.keystrokeSavings(10, 6), 1e-9)

        val baseline = TypingThresholds(
            werAfterAutocorrect = 0.20,
            falseCorrectionRate = 0.02,
            top1Accuracy = 0.50,
            top3Accuracy = 0.70,
            keystrokeSavings = 0.15
        )
        val okReport = TypingQualityReport(
            locale = "en",
            sentenceCount = 2000,
            evaluatedTokens = 10000,
            werAfterAutocorrect = 0.205,
            falseCorrectionRate = 0.025,
            top1Accuracy = 0.495,
            top3Accuracy = 0.695,
            keystrokeSavings = 0.145,
            latencyP50Ms = 0.3,
            latencyP95Ms = 2.0
        )
        assertTrue(QualityMetrics.findTypingRegressions(okReport, baseline).isEmpty())

        val badReport = okReport.copy(
            werAfterAutocorrect = 0.22,
            top1Accuracy = 0.48
        )
        val violations = QualityMetrics.findTypingRegressions(badReport, baseline)
        assertEquals(2, violations.size)
    }

    @Test
    fun evaluateAndCheckQualityBaseline() {
        val deTyping = evaluateTyping("de", TypingCorpus.qwertzDeGrid, seed = 20261227L)
        val enTyping = evaluateTyping("en", TypingCorpus.qwertyEnGrid, seed = 20261228L)

        val futoRealEn = evaluateSwipe(
            locale = "en",
            samples = TypingCorpus.loadRealFutoSwipesEn(),
            grid = TypingCorpus.futoQwertyGrid(),
            kind = SwipeDatasetKind.REAL_FUTO
        )
        val synthDe = evaluateSwipe(
            locale = "de",
            samples = TypingCorpus.syntheticSwipeSamples(TypingCorpus.defaultSyntheticDeWords, TypingCorpus.qwertzDeGrid),
            grid = TypingCorpus.qwertzDeGrid,
            kind = SwipeDatasetKind.SYNTHETIC
        )
        val synthEn = evaluateSwipe(
            locale = "en",
            samples = TypingCorpus.syntheticSwipeSamples(TypingCorpus.defaultSyntheticEnWords, TypingCorpus.qwertyEnGrid),
            grid = TypingCorpus.qwertyEnGrid,
            kind = SwipeDatasetKind.SYNTHETIC
        )

        println("QUALITY_TYPING_DE $deTyping")
        println("QUALITY_TYPING_EN $enTyping")
        println("QUALITY_SWIPE_REAL_FUTO_EN $futoRealEn")
        println("QUALITY_SWIPE_SYNTH_DE $synthDe")
        println("QUALITY_SWIPE_SYNTH_EN $synthEn")

        val baselineStream = TypingCorpus::class.java.classLoader
            ?.getResourceAsStream("quality/baseline_thresholds.json")
        if (baselineStream != null) {
            val baselineText = baselineStream.bufferedReader(Charsets.UTF_8).use { it.readText() }
            val baseline = parseBaselineJson(baselineText)
            val violations = buildList {
                addAll(QualityMetrics.findTypingRegressions(deTyping, baseline.typingDe))
                addAll(QualityMetrics.findTypingRegressions(enTyping, baseline.typingEn))
                addAll(QualityMetrics.findSwipeRegressions(futoRealEn, baseline.swipeRealFutoEn))
                addAll(QualityMetrics.findSwipeRegressions(synthDe, baseline.swipeSyntheticDe))
                addAll(QualityMetrics.findSwipeRegressions(synthEn, baseline.swipeSyntheticEn))
            }
            assertTrue(
                "Quality baseline regressed (> 1.0 pp):\n${violations.joinToString("\n")}",
                violations.isEmpty()
            )
        }
    }

    private fun evaluateTyping(
        locale: String,
        grid: List<KeyCenter>,
        seed: Long
    ): TypingQualityReport {
        val sentences = TypingCorpus.loadSentences(locale)
        val pack = TypingCorpus.loadBundledDictionaryPack(locale)
        val ngram = TypingCorpus.loadStaticNgramTable(locale)
        val sim = TouchNoiseSimulator(seed)
        val config = NoiseConfig()

        var refWordsTotal = 0
        var wordErrorsTotal = 0
        var cleanWordsTotal = 0
        var falseCorrections = 0
        var top1Hits = 0
        var top3Hits = 0
        var evaluatedTokens = 0
        var targetChars = 0
        var typedChars = 0
        val latenciesMs = ArrayList<Double>(sentences.size * 6)
        val kindTotal = IntArray(NoiseKind.entries.size)
        val kindWrong = IntArray(NoiseKind.entries.size)

        for (sentence in sentences) {
            // 1. Clean-word false correction measurement (uncorrupted input)
            val cleanContext = StringBuilder()
            for (word in sentence.words) {
                val query = "$cleanContext$word"
                val chips = SuggestionEngine.suggestionsFor(
                    textBeforeCursor = query,
                    locale = locale,
                    includeEmoji = false,
                    includeGrammarChips = false,
                    includeMath = false,
                    offlinePack = pack,
                    staticNgramTable = ngram
                )
                cleanWordsTotal++
                val autoChip = chips.firstOrNull { it.isCorrection }
                if (autoChip != null && !autoChip.text.equals(word, ignoreCase = true)) {
                    falseCorrections++
                }
                cleanContext.append(word).append(' ')
            }

            // 2. Noisy-sentence WER, Top-1/Top-3, Keystroke Savings & latency
            val noisyTokens = sim.corruptSentence(sentence.words, grid, config)
            val refWords = sentence.words
            val hypWords = ArrayList<String>(refWords.size)
            val typedContext = StringBuilder()

            for (token in noisyTokens) {
                val query = "$typedContext${token.typedText}"
                val taps = token.taps.map { TapSample(it.x, it.y, it.key) }
                val t0 = System.nanoTime()
                val chips = SuggestionEngine.suggestionsFor(
                    textBeforeCursor = query,
                    locale = locale,
                    includeEmoji = false,
                    includeGrammarChips = false,
                    includeMath = false,
                    offlinePack = pack,
                    staticNgramTable = ngram,
                    tapSamples = taps,
                    liveKeyCenters = if (taps.isNotEmpty()) grid else emptyList()
                )
                latenciesMs += (System.nanoTime() - t0) / 1_000_000.0

                val expectedJoined = token.expectedWords.joinToString(" ")
                val autoChip = chips.firstOrNull { it.isCorrection }
                val committed = autoChip?.text ?: token.typedText
                hypWords.addAll(committed.split(' ').filter(String::isNotEmpty))
                val kIdx = token.noiseKind.ordinal
                kindTotal[kIdx]++
                if (!committed.equals(expectedJoined, ignoreCase = true)) kindWrong[kIdx]++

                evaluatedTokens++
                val topCandidates = chips.map { it.text }
                val top1 = autoChip?.text ?: topCandidates.firstOrNull() ?: token.typedText
                if (top1.equals(expectedJoined, ignoreCase = true)) top1Hits++
                if (top1.equals(expectedJoined, ignoreCase = true) ||
                    topCandidates.take(3).any { it.equals(expectedJoined, ignoreCase = true) }
                ) {
                    top3Hits++
                }

                // Prefix keystroke savings proxy: measure first prefix length where exact word appears in top-3
                if (token.expectedWords.size == 1) {
                    val target = token.expectedWords.first()
                    targetChars += target.length
                    var savedLen = target.length
                    val maxPrefix = minOf(target.length - 1, 5)
                    for (len in 2..maxPrefix) {
                        val prefixQuery = "$typedContext${target.substring(0, len)}"
                        val pChips = SuggestionEngine.suggestionsFor(
                            textBeforeCursor = prefixQuery,
                            locale = locale,
                            includeEmoji = false,
                            includeGrammarChips = false,
                            includeMath = false,
                            offlinePack = pack,
                            staticNgramTable = ngram
                        )
                        if (pChips.take(3).any { it.text.equals(target, ignoreCase = true) }) {
                            savedLen = len
                            break
                        }
                    }
                    typedChars += savedLen
                }

                typedContext.append(committed).append(' ')
            }

            refWordsTotal += refWords.size
            wordErrorsTotal += QualityMetrics.wordEditDistance(refWords, hypWords)
        }

        val breakdown = NoiseKind.entries.joinToString(" ") { k ->
            "${k.name}=${kindWrong[k.ordinal]}/${kindTotal[k.ordinal]}"
        }
        println("QUALITY_BREAKDOWN_$locale $breakdown")

        return TypingQualityReport(
            locale = locale,
            sentenceCount = sentences.size,
            evaluatedTokens = evaluatedTokens,
            werAfterAutocorrect = if (refWordsTotal == 0) 0.0 else wordErrorsTotal.toDouble() / refWordsTotal,
            falseCorrectionRate = if (cleanWordsTotal == 0) 0.0 else falseCorrections.toDouble() / cleanWordsTotal,
            top1Accuracy = if (evaluatedTokens == 0) 0.0 else top1Hits.toDouble() / evaluatedTokens,
            top3Accuracy = if (evaluatedTokens == 0) 0.0 else top3Hits.toDouble() / evaluatedTokens,
            keystrokeSavings = QualityMetrics.keystrokeSavings(targetChars, typedChars),
            latencyP50Ms = QualityMetrics.percentile(latenciesMs, 0.50),
            latencyP95Ms = QualityMetrics.percentile(latenciesMs, 0.95)
        )
    }

    private fun evaluateSwipe(
        locale: String,
        samples: List<SwipeSample>,
        grid: List<KeyCenter>,
        kind: SwipeDatasetKind
    ): SwipeQualityReport {
        val pack = TypingCorpus.loadBundledDictionaryPack(locale)
        // Warm up once
        SwipeGestureDecoder.decodeSwipe(samples.first().points, grid, locale, offlinePack = pack)

        var top1 = 0
        var top3 = 0
        val latenciesMs = ArrayList<Double>(samples.size)

        for (sample in samples) {
            val t0 = System.nanoTime()
            val candidates = SwipeGestureDecoder.decodeSwipe(
                points = sample.points,
                keyCenters = grid,
                locale = locale,
                offlinePack = pack
            )
            latenciesMs += (System.nanoTime() - t0) / 1_000_000.0
            val normalized = candidates.map { it.lowercase() }
            if (normalized.firstOrNull() == sample.word) top1++
            if (normalized.take(3).contains(sample.word)) top3++
        }

        val total = samples.size
        return SwipeQualityReport(
            locale = locale,
            datasetKind = kind,
            total = total,
            top1Accuracy = if (total == 0) 0.0 else top1.toDouble() / total,
            top3Accuracy = if (total == 0) 0.0 else top3.toDouble() / total,
            latencyP50Ms = QualityMetrics.percentile(latenciesMs, 0.50),
            latencyP95Ms = QualityMetrics.percentile(latenciesMs, 0.95)
        )
    }

    private fun parseBaselineJson(json: String): QualityBaseline {
        fun section(name: String): String {
            val marker = "\"$name\""
            val idx = json.indexOf(marker)
            require(idx >= 0) { "Missing section $name in baseline_thresholds.json" }
            val start = json.indexOf('{', idx)
            val end = json.indexOf('}', start)
            return json.substring(start + 1, end)
        }
        fun doubleVal(body: String, key: String): Double {
            val marker = "\"$key\":"
            val idx = body.indexOf(marker)
            require(idx >= 0) { "Missing key $key in section: $body" }
            val start = idx + marker.length
            val end = body.indexOf(',', start).let { if (it < 0) body.length else it }
            return body.substring(start, end).trim().toDouble()
        }
        fun typing(name: String): TypingThresholds {
            val b = section(name)
            return TypingThresholds(
                werAfterAutocorrect = doubleVal(b, "werAfterAutocorrect"),
                falseCorrectionRate = doubleVal(b, "falseCorrectionRate"),
                top1Accuracy = doubleVal(b, "top1Accuracy"),
                top3Accuracy = doubleVal(b, "top3Accuracy"),
                keystrokeSavings = doubleVal(b, "keystrokeSavings")
            )
        }
        fun swipe(name: String): SwipeThresholds {
            val b = section(name)
            return SwipeThresholds(
                top1Accuracy = doubleVal(b, "top1Accuracy"),
                top3Accuracy = doubleVal(b, "top3Accuracy")
            )
        }
        return QualityBaseline(
            typingDe = typing("typingDe"),
            typingEn = typing("typingEn"),
            swipeRealFutoEn = swipe("swipeRealFutoEn"),
            swipeSyntheticDe = swipe("swipeSyntheticDe"),
            swipeSyntheticEn = swipe("swipeSyntheticEn")
        )
    }
}
