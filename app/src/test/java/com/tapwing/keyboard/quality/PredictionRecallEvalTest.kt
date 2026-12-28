// SPDX-License-Identifier: GPL-3.0-or-later

package com.tapwing.keyboard.quality

import com.tapwing.keyboard.dictionary.KeyCenter
import com.tapwing.keyboard.dictionary.SuggestionEngine
import com.tapwing.keyboard.dictionary.TapSample
import com.tapwing.keyboard.dictionary.TrigramTable
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.io.FileInputStream

/**
 * Separates typo correction, next-word prediction, and prefix completion metrics
 * and measures true Top-1, Top-3, and Recall@10 (before the 3-chip UI cap).
 */
class PredictionRecallEvalTest {

    @Test
    fun measureSeparatedTypoNextWordAndPrefixRecallAt10() {
        measureLocale("de", TypingCorpus.qwertzDeGrid, seed = 20261227L)
        measureLocale("en", TypingCorpus.qwertyEnGrid, seed = 20261228L)
    }

    private fun measureLocale(locale: String, grid: List<KeyCenter>, seed: Long) {
        val sentences = TypingCorpus.loadSentences(locale)
        val pack = TypingCorpus.loadBundledDictionaryPack(locale)
        val ngram = TypingCorpus.loadStaticNgramTable(locale)
        val triFile = listOf(
            File("src/main/assets/ngrams/${locale}_tri.tsv.gz"),
            File("app/src/main/assets/ngrams/${locale}_tri.tsv.gz")
        ).firstOrNull(File::isFile)
        val trigram = triFile?.let { FileInputStream(it).use { s -> TrigramTable.parseStream(locale, s) } }
        val sim = TouchNoiseSimulator(seed)
        val config = NoiseConfig()

        var typoTotal = 0
        var typoTop1 = 0
        var typoTop3 = 0
        var typoR10 = 0
        var omissionTotal = 0
        var omissionTop1 = 0
        var omissionTop3 = 0
        var omissionR10 = 0
        var transpTotal = 0
        var transpTop1 = 0
        var transpR10 = 0
        var gaussTotal = 0
        var gaussTop1 = 0
        var gaussR10 = 0
        val omissionMisses = ArrayList<String>()

        var nextTotal = 0
        var nextTop1 = 0
        var nextTop3 = 0
        var nextR10 = 0

        var prefixTotal = 0
        var prefixTop1 = 0
        var prefixTop3 = 0
        var prefixR10 = 0

        for (sentence in sentences) {
            // 1. Next-word prediction (space after previous word, no prefix typed) & prefix completion (2 chars)
            val cleanCtx = StringBuilder()
            for ((idx, word) in sentence.words.withIndex()) {
                if (idx > 0) {
                    val chips = SuggestionEngine.suggestionsFor(
                        textBeforeCursor = cleanCtx.toString(),
                        locale = locale,
                        includeEmoji = false,
                        includeGrammarChips = false,
                        includeMath = false,
                        offlinePack = pack,
                        staticNgramTable = ngram,
                        maxResults = 10,
                        trigramTable = trigram
                    ).map { it.text }
                    nextTotal++
                    if (chips.firstOrNull()?.equals(word, ignoreCase = true) == true) nextTop1++
                    if (chips.take(3).any { it.equals(word, ignoreCase = true) }) nextTop3++
                    if (chips.any { it.equals(word, ignoreCase = true) }) nextR10++

                    if (word.length >= 4) {
                        val pChips = SuggestionEngine.suggestionsFor(
                            textBeforeCursor = "$cleanCtx${word.substring(0, 2)}",
                            locale = locale,
                            includeEmoji = false,
                            includeGrammarChips = false,
                            includeMath = false,
                            offlinePack = pack,
                            staticNgramTable = ngram,
                            maxResults = 10,
                            trigramTable = trigram
                        ).map { it.text }
                        prefixTotal++
                        if (pChips.firstOrNull()?.equals(word, ignoreCase = true) == true) prefixTop1++
                        if (pChips.take(3).any { it.equals(word, ignoreCase = true) }) prefixTop3++
                        if (pChips.any { it.equals(word, ignoreCase = true) }) prefixR10++
                    }
                }
                cleanCtx.append(word).append(' ')
            }

            // 2. Typo correction ONLY (excluding CLEAN tokens so prefix completions don't pollute Top-1)
            val noisyTokens = sim.corruptSentence(sentence.words, grid, config)
            val typedCtx = StringBuilder()
            for (token in noisyTokens) {
                val expected = token.expectedWords.joinToString(" ")
                val taps = token.taps.map { TapSample(it.x, it.y, it.key) }
                val chips = SuggestionEngine.suggestionsFor(
                    textBeforeCursor = "$typedCtx${token.typedText}",
                    locale = locale,
                    includeEmoji = false,
                    includeGrammarChips = false,
                    includeMath = false,
                    offlinePack = pack,
                    staticNgramTable = ngram,
                    tapSamples = taps,
                    liveKeyCenters = if (taps.isNotEmpty()) grid else emptyList(),
                    maxResults = 10,
                    trigramTable = trigram
                )
                val autoChip = chips.firstOrNull { it.isCorrection }
                val committed = autoChip?.text ?: token.typedText

                if (token.noiseKind != NoiseKind.CLEAN) {
                    val texts = chips.map { it.text }
                    val hit1 = (autoChip?.text ?: texts.firstOrNull()).equals(expected, ignoreCase = true)
                    val hit3 = hit1 || texts.take(3).any { it.equals(expected, ignoreCase = true) }
                    val hit10 = hit1 || texts.any { it.equals(expected, ignoreCase = true) }
                    typoTotal++
                    if (hit1) typoTop1++
                    if (hit3) typoTop3++
                    if (hit10) typoR10++

                    when (token.noiseKind) {
                        NoiseKind.OMISSION -> {
                            omissionTotal++
                            if (hit1) omissionTop1++
                            if (hit3) omissionTop3++
                            if (hit10) omissionR10++
                            if (!hit1 && omissionMisses.size < 12) {
                                omissionMisses += "'${token.typedText}' -> '$expected' (chips=${texts.take(5)}, inPack=${pack.contains(expected.lowercase())})"
                            }
                        }
                        NoiseKind.TRANSPOSITION -> {
                            transpTotal++
                            if (hit1) transpTop1++
                            if (hit10) transpR10++
                        }
                        NoiseKind.GAUSSIAN_TAP -> {
                            gaussTotal++
                            if (hit1) gaussTop1++
                            if (hit10) gaussR10++
                        }
                        else -> Unit
                    }
                }
                typedCtx.append(committed).append(' ')
            }
        }

        fun fmt(num: Int, den: Int): String = if (den == 0) "0.00%" else "${"%.2f".format(100.0 * num / den)}%"
        println(
            "RECALL10_TYPO_$locale n=$typoTotal " +
                "Top1=${fmt(typoTop1, typoTotal)} Top3=${fmt(typoTop3, typoTotal)} R10=${fmt(typoR10, typoTotal)} " +
                "| GAUSS(n=$gaussTotal) T1=${fmt(gaussTop1, gaussTotal)} R10=${fmt(gaussR10, gaussTotal)} " +
                "| OMIT(n=$omissionTotal) T1=${fmt(omissionTop1, omissionTotal)} T3=${fmt(omissionTop3, omissionTotal)} R10=${fmt(omissionR10, omissionTotal)} " +
                "| TRANSP(n=$transpTotal) T1=${fmt(transpTop1, transpTotal)} R10=${fmt(transpR10, transpTotal)}"
        )
        println(
            "RECALL10_NEXT_$locale n=$nextTotal Top1=${fmt(nextTop1, nextTotal)} Top3=${fmt(nextTop3, nextTotal)} R10=${fmt(nextR10, nextTotal)} " +
                "| PREFIX2(n=$prefixTotal) Top1=${fmt(prefixTop1, prefixTotal)} Top3=${fmt(prefixTop3, prefixTotal)} R10=${fmt(prefixR10, prefixTotal)}"
        )
        omissionMisses.forEach { println("  OMIT_MISS_$locale: $it") }
        assertTrue(typoTotal > 0 && nextTotal > 0 && prefixTotal > 0)
    }
}
