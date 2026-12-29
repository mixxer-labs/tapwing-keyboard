// SPDX-License-Identifier: GPL-3.0-or-later

package com.tapwing.keyboard.dictionary

import com.tapwing.keyboard.data.KeyboardLocales
import kotlin.math.ln

enum class SpaceRepairKind {
    SPLIT,
    MERGE,
    MISSED_SPACEBAR
}

data class SpaceRepairResult(
    val replacement: String,
    val replaceCharCount: Int,
    val kind: SpaceRepairKind,
    val margin: Double,
    val hasBigramEvidence: Boolean = false
)

/**
 * Pure detector/repairer for the three common spacebar typing errors:
 * 1. Missing space / split (`"hallowie"` -> `"hallo wie"`)
 * 2. Missed spacebar hitting bottom-row neighbor `c`/`v`/`b`/`n`/`m` (`"hallovwie"` -> `"hallo wie"`)
 * 3. Accidental space / merge (`"ha" + "llo"` -> `"hallo"`)
 *
 * Strictly conservative against false splits: known words, loanwords, technical tokens, and
 * likely valid compounds/inflections are never split.
 */
object SpaceRepair {
    private val SPACEBAR_NEIGHBORS: Set<Char> = setOf('c', 'v', 'b', 'n', 'm')
    private const val MIN_WORD_SCORE_FLOOR = 1.5
    private const val MIN_SPLIT_MARGIN = 0.55
    private const val MISSED_SPACEBAR_PENALTY = 1.0
    private const val BIGRAM_BONUS_MAX = 4.0
    private const val STOCK_COMMON_BONUS = 2.0
    private const val MAX_SPLIT_LEN = 26
    // OpenSubtitles 150k tails contain literal typos/glued words (e.g. "howare"=47, "goodmorning"=111,
    // "mor"=77). Words below this threshold remain valid for lookup/completions but do not block repair.
    private const val MIN_BLOCKING_PACK_FREQ = 250

    private val COMMON_DE_SPLIT_STARTS = setOf(
        "ich", "du", "er", "sie", "es", "wir", "ihr", "man", "mir", "dir", "ihm", "uns",
        "und", "oder", "aber", "weil", "dass", "wenn", "wie", "wo", "wer", "was", "wann",
        "warum", "bin", "bist", "ist", "sind", "war", "hat", "habe", "hast", "haben", "wird",
        "kann", "muss", "will", "soll", "darf", "nicht", "noch", "schon", "auch", "nur",
        "sehr", "gut", "gute", "guten", "guter", "hallo", "danke", "bitte", "ja", "nein",
        "auf", "in", "im", "am", "an", "zu", "zum", "zur", "von", "vom", "mit", "für", "bei",
        "nach", "über", "unter", "vor", "der", "die", "das", "den", "dem", "des", "ein", "eine",
        "einen", "einem", "einer", "mein", "meine", "dein", "deine", "sein", "seine", "kein",
        "keine", "hier", "dort", "heute", "morgen", "gestern", "jetzt", "immer", "mal", "so"
    )

    private val COMMON_EN_SPLIT_STARTS = setOf(
        "i", "a", "you", "we", "they", "he", "she", "it", "my", "your", "our", "their",
        "the", "and", "or", "but", "if", "when", "what", "why", "how", "who", "where",
        "is", "are", "was", "were", "am", "be", "been", "have", "has", "had", "do", "does",
        "did", "will", "would", "can", "could", "should", "may", "not", "no", "yes", "to",
        "of", "in", "on", "at", "for", "with", "by", "from", "about", "as", "so", "very",
        "good", "hello", "thanks", "please", "that", "this", "there", "here", "all", "just"
    )

    private fun wordScore(
        lower: String,
        primaryIndex: LanguageVocabularies.VocabIndex,
        offlinePack: LoadedDictionaryPack?,
        dictionaryStore: AdaptiveDictionaryStore?
    ): Double? {
        val inPrimary = primaryIndex.lowerToCanonical.containsKey(lower)
        val packFreq = offlinePack?.frequencyOf(lower) ?: 0
        val inDict = dictionaryStore?.isKnownWord(lower) == true
        if (!inPrimary && packFreq <= 0 && !inDict) return null

        val freqScore = if (packFreq > 0) ln(packFreq.toDouble() + 1.0) else 0.0
        val rank = primaryIndex.frequencyRank[lower]
        val rankScore = when {
            rank == null -> 0.0
            rank < 120 -> 7.0
            rank < 400 -> 5.5
            rank < 1200 -> 4.0
            else -> 2.5
        }
        val personalScore = if (inDict) 3.5 else 0.0
        return maxOf(freqScore, rankScore, personalScore)
    }

    private fun canonicalFor(
        lower: String,
        primaryIndex: LanguageVocabularies.VocabIndex,
        offlinePack: LoadedDictionaryPack?,
        dictionaryStore: AdaptiveDictionaryStore?
    ): String {
        primaryIndex.lowerToCanonical[lower]?.let { return it }
        if (offlinePack != null && offlinePack.contains(lower)) {
            return offlinePack.canonicalOf(lower)
        }
        if (dictionaryStore?.isKnownWord(lower) == true) return lower
        return lower
    }

    fun findSplitOrMissedSpacebar(
        word: String,
        locale: String,
        primaryIndex: LanguageVocabularies.VocabIndex = LanguageVocabularies.indexFor(locale),
        offlinePack: LoadedDictionaryPack? = null,
        dictionaryStore: AdaptiveDictionaryStore? = null,
        staticNgramTable: StaticNgramTable? = null
    ): SpaceRepairResult? {
        if (word.length !in 4..MAX_SPLIT_LEN) return null
        if (AutoCorrectAndGrammarRules.shouldSkipAutoCorrectToken(word, locale)) return null
        val lower = BundledDictionaryLoader.normalizeKey(word, locale)
        if (lower.any { !it.isLetter() && it != '\'' }) return null

        // Never split known words, loanwords, or likely valid compounds/inflections.
        if (primaryIndex.lowerToCanonical.containsKey(lower)) return null
        if (LanguageVocabularies.isKnownBilingualLoanword(lower)) return null
        val packFreq = offlinePack?.frequencyOf(lower) ?: 0
        if (packFreq >= MIN_BLOCKING_PACK_FREQ) return null
        val inRarePackTail = packFreq in 1 until MIN_BLOCKING_PACK_FREQ
        if (dictionaryStore?.isKnownWord(lower) == true) return null
        val isLikelyCompound = AutoCorrectAndGrammarRules.isLikelyValidCompoundOrInflection(
            lower, locale, primaryIndex, offlinePack, dictionaryStore
        )

        val baseLang = KeyboardLocales.baseLang(locale)
        val hasNgram = staticNgramTable != null &&
            !staticNgramTable.isEmpty &&
            KeyboardLocales.baseLang(staticNgramTable.langCode) == baseLang
        val functionStarts = if (baseLang == "de") COMMON_DE_SPLIT_STARTS else COMMON_EN_SPLIT_STARTS

        data class ScoredCandidate(
            val text: String,
            val kind: SpaceRepairKind,
            val score: Double,
            val hasBigramEvidence: Boolean
        )

        var best: ScoredCandidate? = null
        var secondScore = Double.NEGATIVE_INFINITY

        fun consider(left: String, right: String, kind: SpaceRepairKind) {
            if (right.length < 2) return
            if (left.length == 1 && !(baseLang == "en" && (left == "i" || left == "a"))) return
            if (left.length < 1) return

            val leftScore = wordScore(left, primaryIndex, offlinePack, dictionaryStore) ?: return
            val rightScore = wordScore(right, primaryIndex, offlinePack, dictionaryStore) ?: return
            if (leftScore < MIN_WORD_SCORE_FLOOR || rightScore < MIN_WORD_SCORE_FLOOR) return

            val leftCanon = canonicalFor(left, primaryIndex, offlinePack, dictionaryStore)
            val rightCanon = canonicalFor(right, primaryIndex, offlinePack, dictionaryStore)

            val stockNext = LanguageVocabularies.commonNextWords(locale, left)
            val isStockBigram = stockNext.any { it.equals(right, ignoreCase = true) }
            val staticBigram = if (hasNgram) staticNgramTable.bigramScore(left, right) else 0
            val hasBigram = isStockBigram || staticBigram > 0

            // Rare valid words in the 150k dictionary tail (e.g. "chairperson"=161, "rereading"=121)
            // may only be split when strong bigram evidence shows a glued pair ("howare", "goodmorning").
            if (inRarePackTail && !isStockBigram && staticBigram < 60) return

            // Protect real German/Dutch/etc. compounds: only split a compound-shaped token when
            // strong bigram evidence supports a missing space or a high-confidence missed spacebar.
            if (isLikelyCompound) {
                if (kind == SpaceRepairKind.SPLIT) {
                    val bothUpper = leftCanon.firstOrNull()?.isUpperCase() == true &&
                        rightCanon.firstOrNull()?.isUpperCase() == true
                    if (bothUpper || (!isStockBigram && staticBigram < 40)) return
                } else {
                    if (!hasBigram && leftScore + rightScore < 18.0) return
                }
            }

            // German safety: never split two capitalized nouns (e.g. an unlisted German compound)
            // unless they are clearly separated by a missed spacebar or backed by a strong bigram.
            if (baseLang == "de" &&
                leftCanon.firstOrNull()?.isUpperCase() == true &&
                rightCanon.firstOrNull()?.isUpperCase() == true &&
                kind == SpaceRepairKind.SPLIT &&
                staticBigram < 100
            ) {
                return
            }

            // Extra conservative guard for 4-char tokens: never split without genuine bigram evidence
            // (prevents splitting valid 4-letter words missing from the small stock vocab, e.g. "noon" -> "no on").
            if (word.length <= 4 && !hasBigram) return
            if (kind == SpaceRepairKind.SPLIT && baseLang == "de" && !hasBigram &&
                left !in functionStarts && rightCanon.firstOrNull()?.isUpperCase() == true
            ) {
                return
            }
            if (kind == SpaceRepairKind.MISSED_SPACEBAR && !hasBigram && (leftScore + rightScore < 12.5)) {
                return
            }
            if (!hasBigram && leftScore + rightScore < 9.5) return
            // Guard against splitting unknown inflected German/English words where one side is very short and not a function word.
            if (!hasBigram && (left.length <= 2 || right.length <= 2) && left !in functionStarts) return

            val bigramBonus = when {
                staticBigram > 0 -> (staticBigram.toDouble() / 255.0) * BIGRAM_BONUS_MAX
                isStockBigram -> STOCK_COMMON_BONUS
                else -> 0.0
            }
            val startBonus = if (left in functionStarts) 0.6 else 0.0
            val penalty = if (kind == SpaceRepairKind.MISSED_SPACEBAR) MISSED_SPACEBAR_PENALTY else 0.0
            val totalScore = leftScore + rightScore + bigramBonus + startBonus - penalty

            val leftOut = if (baseLang == "en" && left == "i") "I" else leftCanon
            val shouldCapGermanNoun = baseLang == "de" && (
                (left in LanguageVocabularies.germanGreetingPrecursors &&
                    right in LanguageVocabularies.germanGreetingTimeNouns) ||
                    (left in LanguageVocabularies.germanNounPrecursors &&
                        (right in LanguageVocabularies.germanCapitalNouns ||
                            rightCanon.firstOrNull()?.isUpperCase() == true))
                )
            val rightOut = if (shouldCapGermanNoun) {
                rightCanon.replaceFirstChar { it.uppercaseChar() }
            } else {
                rightCanon
            }
            val formatted = CandidateRanker.preserveLeadingCase(word, "$leftOut $rightOut")

            if (best == null || totalScore > (best?.score ?: Double.NEGATIVE_INFINITY)) {
                secondScore = best?.score ?: Double.NEGATIVE_INFINITY
                best = ScoredCandidate(formatted, kind, totalScore, hasBigramEvidence = hasBigram)
            } else if (totalScore > secondScore) {
                secondScore = totalScore
            }
        }

        // 1. Pure missing space (split)
        for (i in 1 until lower.length) {
            consider(lower.substring(0, i), lower.substring(i), SpaceRepairKind.SPLIT)
        }

        // 2. Missed spacebar (neighboring bottom-row char between two words)
        if (lower.length >= 5) {
            for (i in 1 until lower.length - 1) {
                if (lower[i] !in SPACEBAR_NEIGHBORS) continue
                consider(lower.substring(0, i), lower.substring(i + 1), SpaceRepairKind.MISSED_SPACEBAR)
            }
        }

        val winner = best ?: return null
        val margin = if (secondScore.isFinite()) winner.score - secondScore else Double.POSITIVE_INFINITY
        if (margin < MIN_SPLIT_MARGIN) return null

        return SpaceRepairResult(
            replacement = winner.text,
            replaceCharCount = word.length,
            kind = winner.kind,
            margin = margin,
            hasBigramEvidence = winner.hasBigramEvidence
        )
    }

    fun findAccidentalSpaceMerge(
        previousWord: String,
        currentWord: String,
        locale: String,
        primaryIndex: LanguageVocabularies.VocabIndex = LanguageVocabularies.indexFor(locale),
        offlinePack: LoadedDictionaryPack? = null,
        dictionaryStore: AdaptiveDictionaryStore? = null,
        staticNgramTable: StaticNgramTable? = null
    ): SpaceRepairResult? {
        if (previousWord.isEmpty() || currentWord.isEmpty()) return null
        val combinedRaw = previousWord + currentWord
        if (combinedRaw.length < 4 || combinedRaw.length > MAX_SPLIT_LEN) return null
        if (!previousWord.all(Char::isLetter) || !currentWord.all(Char::isLetter)) return null
        if (AutoCorrectAndGrammarRules.shouldSkipAutoCorrectToken(previousWord, locale)) return null

        val baseLang = KeyboardLocales.baseLang(locale)
        val prevLower = BundledDictionaryLoader.normalizeKey(previousWord, locale)
        val curLower = BundledDictionaryLoader.normalizeKey(currentWord, locale)
        val mergedLower = prevLower + curLower

        val mergedScore = wordScore(mergedLower, primaryIndex, offlinePack, dictionaryStore) ?: return null
        if (mergedScore < 4.5) return null

        // Never merge valid bigrams.
        if (LanguageVocabularies.commonNextWords(locale, prevLower).any { it.equals(curLower, ignoreCase = true) }) {
            return null
        }
        val hasNgram = staticNgramTable != null &&
            !staticNgramTable.isEmpty &&
            KeyboardLocales.baseLang(staticNgramTable.langCode) == baseLang
        if (hasNgram && staticNgramTable.containsPair(prevLower, curLower)) {
            return null
        }

        val prevFreq = offlinePack?.frequencyOf(prevLower) ?: 0
        val curFreq = offlinePack?.frequencyOf(curLower) ?: 0
        fun isTrustedFragment(frag: String, freq: Int): Boolean {
            if (frag.length == 1) {
                return baseLang == "en" && (frag == "i" || frag == "a")
            }
            if (primaryIndex.lowerToCanonical.containsKey(frag) || dictionaryStore?.isKnownWord(frag) == true) {
                return true
            }
            val minFragFreq = if (frag.length == 2) 1_500 else MIN_BLOCKING_PACK_FREQ
            return freq >= minFragFreq
        }
        val prevKnown = isTrustedFragment(prevLower, prevFreq)
        val curKnown = isTrustedFragment(curLower, curFreq)
        // At least one fragment must be unknown (or a non-word short fragment like "ha" / "mor").
        if (prevKnown && curKnown) return null
        // Require a stronger merged word score when merging past a rare/short pack fragment.
        val hadPackFragment = prevLower.length == 1 || prevFreq >= MIN_BLOCKING_PACK_FREQ || curFreq >= MIN_BLOCKING_PACK_FREQ
        if (hadPackFragment && mergedScore < 6.0) return null

        // Guard against merging a valid common word with a real short typo.
        if (baseLang == "en" && (prevLower == "i" || prevLower == "a")) return null

        val canonical = canonicalFor(mergedLower, primaryIndex, offlinePack, dictionaryStore)
        val formatted = CandidateRanker.preserveLeadingCase(previousWord, canonical)

        return SpaceRepairResult(
            replacement = formatted,
            replaceCharCount = previousWord.length + 1 + currentWord.length,
            kind = SpaceRepairKind.MERGE,
            margin = mergedScore
        )
    }
}
