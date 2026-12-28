// SPDX-License-Identifier: GPL-3.0-or-later

package com.tapwing.keyboard.dictionary

import kotlin.math.abs

internal fun SuggestionEngine.fillPrefixAndFuzzyCandidates(
    textBeforeCursor: String,
    prefixEndIdx: Int,
    lower: String,
    currentWord: String,
    primaryLang: String,
    primaryBase: String,
    primaryIndex: LanguageVocabularies.VocabIndex,
    activeOfflinePack: LoadedDictionaryPack?,
    activeLangOrder: List<String>,
    atSentenceStart: Boolean,
    prevWord: String,
    prevTwoWord: String,
    dictionaryStore: AdaptiveDictionaryStore?,
    bavarianEnabled: Boolean,
    allowCorrectionHere: Boolean,
    knownByUser: Boolean,
    candidateLimit: Int,
    results: MutableList<SuggestionChip>,
    appPackage: String?,
    staticNgramTable: StaticNgramTable?,
    liveKeyCenters: List<KeyCenter>,
    locale: String,
    blockOffensiveWords: Boolean,
    offlinePack: LoadedDictionaryPack?,
    tapSamples: List<TapSample>,
    personalTouchOffsets: Map<Char, Pair<Float, Float>>,
    staticNgramProvider: ((String) -> StaticNgramTable?)?
) {
    // Session topic context: words already typed earlier in this message get immediate prefix completion!
    val sessionWords = CandidateRanker.extractSessionContextWords(textBeforeCursor, prefixEndIdx)
    if (results.size < candidateLimit && lower.length >= 2 && sessionWords.isNotEmpty()) {
        for (sw in sessionWords) {
            if (results.size >= candidateLimit) break
            if (sw.length > lower.length && sw.startsWith(lower, ignoreCase = true) && !sw.equals(currentWord, ignoreCase = true)) {
                val adjusted = CandidateRanker.adjustCandidateCase(currentWord, sw, primaryLang, atSentenceStart, dictionaryStore)
                if (results.none { it.text == adjusted }) {
                    results += SuggestionChip(text = adjusted, replaceCharCount = currentWord.length)
                }
            }
        }
    }

    // Prioritize context-aware learned vocabulary, per-app words & custom dictionary (O(1) bucket lookup!)
    if (dictionaryStore != null && results.size < candidateLimit) {
        dictionaryStore.rankedPrefixCandidates(
            prefix = currentWord,
            limit = 4,
            previousWord = prevWord.takeIf { it.isNotEmpty() },
            previousTwoWord = prevTwoWord.takeIf { it.isNotEmpty() },
            atSentenceStart = atSentenceStart,
            appPackage = appPackage,
            locale = primaryLang
        ).forEach { match ->
            val adjusted = CandidateRanker.adjustCandidateCase(currentWord, match, primaryLang, atSentenceStart, dictionaryStore)
            if (results.size < candidateLimit && adjusted != currentWord && results.none { it.text == adjusted }) {
                results += SuggestionChip(
                    text = adjusted,
                    isCorrection = false,
                    replaceCharCount = currentWord.length
                )
            }
        }
    }

    // O(1) indexed prefix completions + diacritic-insensitive matches across active vocab & 50k offline pack
    val contextualBoostWords = if (prevWord.isNotEmpty()) {
        val boosts = HashSet<String>(16)
        LanguageVocabularies.commonNextWords(primaryLang, prevWord, prevTwoWord)
            .forEach { boosts += it.lowercase() }
        resolveStaticBigramScores(
            langOrder = activeLangOrder,
            prevWord = prevWord,
            staticNgramTable = staticNgramTable,
            staticNgramProvider = staticNgramProvider
        ).forEach { boosts += it.nextWord.lowercase() }
        boosts
    } else emptySet()

    val prefixFetchLimit = 6
    val vocabPrefixMatches = primaryIndex.prefixMatches(lower, limit = prefixFetchLimit)
    val bavarianPrefixMatches = if (bavarianEnabled && primaryBase == "de") {
        val typo = BavarianVocabulary.typoFixes[lower]?.takeIf { !it.equals(currentWord, ignoreCase = true) }
        val prefixes = BavarianVocabulary.prefixMatches(lower, limit = 4)
        listOfNotNull(typo) + prefixes
    } else emptyList()
    val packPrefixes = activeOfflinePack?.prefixMatches(lower, limit = prefixFetchLimit).orEmpty()

    // O(1) diacritic/umlaut restoration across ALL 9 languages (e.g. "uber"->"über", "francais"->"français", "manana"->"mañana")
    val diacriticMatches = if (lower.length >= 2) {
        val isGerman = primaryBase == "de"
        val normLower = LanguageVocabularies.foldDiacritics(lower, isGerman)
        val found = ArrayList<String>(4)
        primaryIndex.foldedExact[normLower]?.forEach { cand ->
            if (!cand.equals(currentWord, ignoreCase = true) && found.size < 4 && cand !in found) found += cand
        }
        if (found.size < 4 && normLower.length >= 2) {
            primaryIndex.foldedPrefix2[normLower.substring(0, 2)]?.forEach { cand ->
                if (found.size < 4 &&
                    !cand.equals(currentWord, ignoreCase = true) &&
                    LanguageVocabularies.foldDiacritics(cand, isGerman).startsWith(normLower) &&
                    cand !in found
                ) {
                    found += cand
                }
            }
        }
        if (found.size < 4 && activeOfflinePack != null && normLower.length >= 3) {
            activeOfflinePack.foldedPrefixMatches(normLower, limit = 4).forEach { cand ->
                if (found.size < 4 && !cand.equals(currentWord, ignoreCase = true) && cand !in found) found += cand
            }
        }
        found
    } else emptyList()

    val prefixMatches = LinkedHashSet<String>(16).apply {
        addAll(bavarianPrefixMatches)
        addAll(vocabPrefixMatches)
        addAll(packPrefixes)
        addAll(diacriticMatches)
    }.let { set ->
        if (contextualBoostWords.isEmpty()) set.toList()
        else set.sortedByDescending { if (it.lowercase() in contextualBoostWords) 1 else 0 }
    }

    for (match in prefixMatches) {
        if (results.size >= candidateLimit) break
        val adjusted = CandidateRanker.adjustCandidateCase(currentWord, match, primaryLang, atSentenceStart, dictionaryStore)
        if (adjusted != currentWord && results.none { it.text == adjusted }) {
            results += SuggestionChip(
                text = adjusted,
                isCorrection = false,
                replaceCharCount = currentWord.length
            )
        }
    }

    // Secondary enabled languages for seamless bilingual typing without switching layouts
    if (results.size < candidateLimit && activeLangOrder.size > 1) {
        for (i in 1 until activeLangOrder.size) {
            val sec = activeLangOrder[i]
            val secTypo = if (knownByUser) null else LanguageVocabularies.typoMapFor(sec)[lower]
            if (secTypo != null && secTypo != currentWord && results.size < candidateLimit) {
                val adjusted = CandidateRanker.preserveLeadingCase(currentWord, secTypo)
                if (results.none { it.text == adjusted }) {
                    results += SuggestionChip(
                        text = adjusted,
                        isCorrection = true,
                        replaceCharCount = currentWord.length
                    )
                }
            }
            val secIndex = LanguageVocabularies.indexFor(sec)
            for (match in secIndex.prefixMatches(lower, limit = 4)) {
                if (results.size >= candidateLimit) break
                val adjusted = CandidateRanker.adjustCandidateCase(currentWord, match, sec, atSentenceStart, dictionaryStore)
                if (adjusted != currentWord && results.none { it.text == adjusted }) {
                    results += SuggestionChip(
                        text = adjusted,
                        isCorrection = false,
                        replaceCharCount = currentWord.length
                    )
                }
            }
        }
    }

    // Algorithmic Missing-Space Word Split (Gboard-grade: "ichbin" -> "ich bin", "thankyou" -> "thank you")
    val packFreqCurrent = activeOfflinePack?.frequencyOf(lower) ?: 0
    val isTrustedInVocab = knownByUser ||
        primaryIndex.lowerToCanonical.containsKey(lower) ||
        packFreqCurrent >= 250 ||
        (primaryBase == "de" && isLikelyValidGermanCompoundOrInflection(lower, primaryIndex, activeOfflinePack, dictionaryStore))
    val isKnownInVocab = isTrustedInVocab || activeOfflinePack?.contains(lower) == true

    // Spatial Noisy Channel correction for short/unknown or strongly off-center Gaussian tap typos
    if (allowCorrectionHere &&
        tapSamples.size == currentWord.length &&
        liveKeyCenters.isNotEmpty() &&
        !knownByUser &&
        currentWord.length >= 2 &&
        results.none { it.isCorrection }
    ) {
        val typedLL = TouchModel.logLikelihood(tapSamples, lower, liveKeyCenters, personalTouchOffsets)
        val typedKnown = isTrustedInVocab
        // Only consider replacing a known word if the tap coordinates clearly favor a higher-probability neighbor.
        if (!typedKnown || typedLL < -1.8) {
            val spatialCands = TouchModel.spatialNeighborWords(
                taps = tapSamples,
                keyCenters = liveKeyCenters,
                personalOffsets = personalTouchOffsets,
                isKnownWord = { w ->
                    primaryIndex.lowerToCanonical.containsKey(w) ||
                        activeOfflinePack?.contains(w) == true ||
                        dictionaryStore?.isKnownWord(w) == true
                }
            )
            val typedFreq = activeOfflinePack?.frequencyOf(lower)?.coerceAtLeast(1) ?: 1
            val typedPrior = kotlin.math.ln(typedFreq.toDouble())
            val typedScore = typedLL + 0.55 * typedPrior

            var bestWord: String? = null
            var bestScore = if (typedKnown) typedScore + 1.8 else Double.NEGATIVE_INFINITY
            for (cand in spatialCands) {
                if (cand == lower) continue
                if (dictionaryStore?.isBlockedWord(cand) == true) continue
                if (blockOffensiveWords && LanguageVocabularies.isOffensiveWord(cand)) continue
                val candLL = TouchModel.logLikelihood(tapSamples, cand, liveKeyCenters, personalTouchOffsets)
                val candFreq = activeOfflinePack?.frequencyOf(cand)?.coerceAtLeast(1)
                    ?: if (primaryIndex.lowerToCanonical.containsKey(cand)) 50 else 1
                val bigramBoost = if (cand in contextualBoostWords) 2.2 else 0.0
                val score = candLL + 0.55 * kotlin.math.ln(candFreq.toDouble()) + bigramBoost
                if (score > bestScore) {
                    bestScore = score
                    bestWord = activeOfflinePack?.canonicalOf(cand)
                        ?: primaryIndex.lowerToCanonical[cand]
                        ?: cand
                }
            }
            if (bestWord != null) {
                val adjusted = CandidateRanker.adjustCandidateCase(
                    currentWord, bestWord, primaryLang, atSentenceStart, dictionaryStore
                )
                if (adjusted != currentWord) {
                    results.add(
                        0,
                        SuggestionChip(
                            text = adjusted,
                            isCorrection = true,
                            replaceCharCount = currentWord.length
                        )
                    )
                }
            }
        }
    }

    // Missing-space / missed-spacebar repair & accidental-space merge (T1.2 SpaceRepair)
    // Runs after spatial TouchModel so off-center single-word typos are not prematurely split.
    if (allowCorrectionHere && !knownByUser && !isTrustedInVocab && currentWord.length in 4..26 &&
        results.none { it.isCorrection }
    ) {
        val activeStatic = resolveStaticNgramTable(
            language = primaryLang,
            staticNgramTable = staticNgramTable,
            staticNgramProvider = staticNgramProvider
        )
        val spaceFix = SpaceRepair.findSplitOrMissedSpacebar(
            word = currentWord,
            locale = primaryLang,
            primaryIndex = primaryIndex,
            offlinePack = activeOfflinePack,
            dictionaryStore = dictionaryStore,
            staticNgramTable = activeStatic
        )
        if (spaceFix != null) {
            val cased = CandidateRanker.preserveLeadingCase(currentWord, spaceFix.replacement)
            if (results.none { it.text.equals(cased, ignoreCase = true) }) {
                results.add(
                    0,
                    SuggestionChip(
                        text = cased,
                        isCorrection = true,
                        replaceCharCount = spaceFix.replaceCharCount
                    )
                )
            }
        }
    }
    if (allowCorrectionHere && !knownByUser && prevWord.isNotEmpty() && currentWord.isNotEmpty() &&
        results.none { it.isCorrection }
    ) {
        val activeStatic = resolveStaticNgramTable(
            language = primaryLang,
            staticNgramTable = staticNgramTable,
            staticNgramProvider = staticNgramProvider
        )
        val mergeFix = SpaceRepair.findAccidentalSpaceMerge(
            previousWord = prevWord,
            currentWord = currentWord,
            locale = primaryLang,
            primaryIndex = primaryIndex,
            offlinePack = activeOfflinePack,
            dictionaryStore = dictionaryStore,
            staticNgramTable = activeStatic
        )
        if (mergeFix != null && textBeforeCursor.endsWith("$prevWord $currentWord")) {
            results.add(
                0,
                SuggestionChip(
                    text = mergeFix.replacement,
                    isCorrection = true,
                    replaceCharCount = mergeFix.replaceCharCount
                )
            )
        }
    }

    // Ultra-fast SymSpell 1-delete + Keyboard-Proximity weighted Damerau-Levenshtein fuzzy matching
    if (results.size < candidateLimit && lower.length >= 3 && !isKnownInVocab) {
        val seen = HashSet<String>(128)
        val fuzzy = ArrayList<Triple<String, Double, Int>>(24)
        val maxDist = 2.15
        val useTouchModel = tapSamples.size == currentWord.length && liveKeyCenters.isNotEmpty()
        val typedTouchLL = if (useTouchModel) {
            TouchModel.logLikelihood(tapSamples, lower, liveKeyCenters, personalTouchOffsets)
        } else {
            0.0
        }

        fun considerCandidate(word: String, rankBonus: Int) {
            if (abs(word.length - lower.length) > 2) return
            if (word == currentWord) return
            val wl = word.lowercase()
            if (!seen.add(wl)) return
            val dist = weightedKeyboardDistance(lower, wl, primaryLang, maxDistance = maxDist)
            if (dist > 0.0 && dist <= maxDist) {
                val deltaLL = if (useTouchModel) {
                    TouchModel.logLikelihood(tapSamples, wl, liveKeyCenters, personalTouchOffsets) - typedTouchLL
                } else {
                    0.0
                }
                val touchBoost = if (useTouchModel) (deltaLL * 12.0).coerceIn(-60.0, 60.0).toInt() else 0
                val adjustedDist = if (useTouchModel) {
                    (dist - (deltaLL * 0.12).coerceIn(-0.6, 0.6)).coerceAtLeast(0.01)
                } else {
                    dist
                }
                val contextBonus = if (wl in contextualBoostWords) 95 else 0
                val personalBoost = (dictionaryStore?.wordScore(word) ?: 0) + contextBonus + rankBonus + touchBoost
                fuzzy += Triple(word, adjustedDist, personalBoost)
            }
        }

        // 1. O(1) SymSpell candidates from primary vocab + 50k pack
        for (cand in primaryIndex.symSpellCandidates(lower)) {
            val rank = primaryIndex.frequencyRank[cand.lowercase()] ?: 500
            considerCandidate(cand, (40 - rank / 20).coerceAtLeast(0))
        }
        if (activeOfflinePack != null) {
            for (cand in activeOfflinePack.symSpellCandidates(lower, limit = 48)) {
                val freq = activeOfflinePack.frequencyOf(cand).coerceAtLeast(1)
                considerCandidate(cand, (kotlin.math.ln1p(freq.toDouble()) * 3.0).toInt())
            }
        }
        // 1b. Spatial Noisy Channel 1- and 2-substitution neighbors from actual tap coordinates
        if (useTouchModel) {
            val spatialCands = TouchModel.spatialNeighborWords(
                taps = tapSamples,
                keyCenters = liveKeyCenters,
                personalOffsets = personalTouchOffsets,
                isKnownWord = { w ->
                    primaryIndex.lowerToCanonical.containsKey(w) ||
                        activeOfflinePack?.contains(w) == true ||
                        dictionaryStore?.isKnownWord(w) == true
                }
            )
            for (cand in spatialCands) {
                val canonical = activeOfflinePack?.canonicalOf(cand)
                    ?: primaryIndex.lowerToCanonical[cand]
                    ?: cand
                val freq = activeOfflinePack?.frequencyOf(cand)?.coerceAtLeast(1) ?: 10
                val rankBonus = (kotlin.math.ln1p(freq.toDouble()) * 4.0).toInt()
                considerCandidate(canonical, rankBonus)
            }
        }
        // 2. Repeated-letter collapsed query lookup (e.g. "hallllo" -> "hallo", "hellooo" -> "hello")
        val collapsed = AutoCorrectAndGrammarRules.collapseRepeatedLetters(lower)
        if (collapsed != lower && collapsed.length >= 2) {
            primaryIndex.lowerToCanonical[collapsed]?.let { considerCandidate(it, 55) }
            if (activeOfflinePack?.contains(collapsed) == true) {
                considerCandidate(activeOfflinePack.canonicalOf(collapsed), 45)
            }
            for (cand in primaryIndex.symSpellCandidates(collapsed)) {
                considerCandidate(cand, 25)
            }
        }
        // 3. User's learned vocabulary via O(1) SymSpell 1-delete index (no 8,000-word set copy)
        dictionaryStore?.symSpellCandidates(lower, limit = 32)
            ?.filter { dictionaryStore.isKnownWord(it) }
            ?.forEach { w ->
                considerCandidate(w, 30)
            }
        // 4. Primary built-in vocab fallback for distance ~2 typos not caught by 1-delete SymSpell
        for (w in primaryIndex.words) {
            considerCandidate(w, 10)
        }
        // 5. Secondary languages SymSpell
        for (i in 1 until activeLangOrder.size) {
            val secIndex = LanguageVocabularies.indexFor(activeLangOrder[i])
            for (cand in secIndex.symSpellCandidates(lower)) {
                considerCandidate(cand, 8)
            }
        }

        fuzzy.sortWith(compareBy<Triple<String, Double, Int>> { it.second }.thenByDescending { it.third })

        for ((word, _, _) in fuzzy) {
            if (results.size >= candidateLimit) break
            val adjusted = CandidateRanker.adjustCandidateCase(currentWord, word, primaryLang, atSentenceStart, dictionaryStore)
            if (adjusted != currentWord && results.none { it.text == adjusted }) {
                results += SuggestionChip(
                    text = adjusted,
                    isCorrection = allowCorrectionHere,
                    replaceCharCount = currentWord.length
                )
            }
        }
    }

}
