// SPDX-License-Identifier: MIT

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
    staticNgramProvider: ((String) -> StaticNgramTable?)?,
    trigramTable: TrigramTable? = null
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

    val activeStaticForRank = resolveStaticNgramTable(
        language = primaryLang,
        staticNgramTable = staticNgramTable,
        staticNgramProvider = staticNgramProvider
    )
    val prefixMatches = LinkedHashSet<String>(16).apply {
        addAll(bavarianPrefixMatches)
        addAll(vocabPrefixMatches)
        addAll(packPrefixes)
        addAll(diacriticMatches)
    }.let { set ->
        if (set.size <= 1 || (activeOfflinePack == null && contextualBoostWords.isEmpty() && activeStaticForRank == null && trigramTable == null)) {
            set.toList()
        } else {
            val bavSet = if (bavarianPrefixMatches.isEmpty()) emptySet() else bavarianPrefixMatches.mapTo(HashSet()) { it.lowercase() }
            set.sortedByDescending { cand ->
                val cl = cand.lowercase()
                val packFreq = activeOfflinePack?.frequencyOf(cl) ?: 0
                val freq = if (packFreq > 0) {
                    packFreq.toDouble()
                } else {
                    primaryIndex.frequencyRank[cl]?.let { (1500 - it).coerceAtLeast(10).toDouble() } ?: 10.0
                }
                val freqScore = kotlin.math.ln1p(freq) * 0.45
                val bgScore = if (prevWord.isNotEmpty() && activeStaticForRank != null) {
                    (activeStaticForRank.bigramScore(prevWord, cl) / 255.0) * 6.0
                } else 0.0
                val triScore = if (prevWord.isNotEmpty() && prevTwoWord.isNotEmpty() && trigramTable != null) {
                    (trigramTable.trigramScore(prevTwoWord, prevWord, cl) / 255.0) * 7.5
                } else 0.0
                val ctxBonus = if (cl in contextualBoostWords) 1.5 else 0.0
                val bavBonus = if (cl in bavSet) 2.0 else 0.0
                freqScore + bgScore + triScore + ctxBonus + bavBonus
            }
        }
    }

    val exactKnownFreq = if (primaryIndex.lowerToCanonical.containsKey(lower)) {
        maxOf(activeOfflinePack?.frequencyOf(lower) ?: 0, 2_000)
    } else {
        activeOfflinePack?.frequencyOf(lower) ?: 0
    }
    val minExtensionFreqForKnownWord = if (exactKnownFreq >= 1_000 && lower.length >= 3) {
        maxOf(exactKnownFreq / 40, 150)
    } else {
        0
    }
    for (match in prefixMatches) {
        if (results.size >= candidateLimit) break
        val ml = match.lowercase()
        val matchFreq = activeOfflinePack?.frequencyOf(ml) ?: 0
        val inPrimaryOrUser = primaryIndex.lowerToCanonical.containsKey(ml) ||
            (dictionaryStore?.isKnownWord(match) == true) ||
            ml in contextualBoostWords ||
            ml in bavarianPrefixMatches.mapTo(HashSet()) { it.lowercase() }
        if (minExtensionFreqForKnownWord > 0 && !inPrimaryOrUser && matchFreq in 0 until minExtensionFreqForKnownWord) {
            continue
        }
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
    // Zero-bigram splits are deferred until after fuzzy matching so OOV single-word typos
    // (e.g. "happned" -> "happened", "Nohting" -> "Nothing") are not split into rare fragments.
    var deferredWeakSpaceFix: SpaceRepairResult? = null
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
            if (spaceFix.hasBigramEvidence) {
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
            } else {
                deferredWeakSpaceFix = spaceFix
            }
        }
    }
    if (allowCorrectionHere && !knownByUser && prevWord.isNotEmpty() && currentWord.isNotEmpty() &&
        results.none { it.isCorrection && !it.text.equals(currentWord, ignoreCase = true) }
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
            deferredWeakSpaceFix = null
        }
    }

    // Ultra-fast SymSpell 1-delete + Keyboard-Proximity weighted Damerau-Levenshtein fuzzy matching
    val needCorrectionFromFuzzy = allowCorrectionHere && !isTrustedInVocab && results.none { it.isCorrection }
    if ((results.size < candidateLimit || needCorrectionFromFuzzy) && lower.length >= 3 && !isTrustedInVocab) {
        val seen = HashSet<String>(128)
        // (word, adjustedDist, combinedLinearScore, rawFreq, rawBigram)
        data class FuzzyHit(
            val word: String,
            val dist: Double,
            val score: Double,
            val freq: Int,
            val bigram: Int
        )
        val fuzzy = ArrayList<FuzzyHit>(24)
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
                val adjustedDist = if (useTouchModel) {
                    (dist - (deltaLL * 0.12).coerceIn(-0.6, 0.6)).coerceAtLeast(0.01)
                } else {
                    dist
                }
                val rawFreq = activeOfflinePack?.frequencyOf(wl)
                    ?: primaryIndex.frequencyRank[wl]?.let { (2000 - it * 2).coerceAtLeast(10) }
                    ?: 1
                val bgRaw = if (prevWord.isNotEmpty() && activeStaticForRank != null) {
                    activeStaticForRank.bigramScore(prevWord, wl)
                } else 0
                val triRaw = if (prevWord.isNotEmpty() && prevTwoWord.isNotEmpty() && trigramTable != null) {
                    trigramTable.trigramScore(prevTwoWord, prevWord, wl)
                } else 0
                val freqTerm = kotlin.math.ln1p(rawFreq.toDouble()) * 0.55
                val bigramTerm = (bgRaw / 255.0) * 3.8 + (triRaw / 255.0) * 4.5 + if (wl in contextualBoostWords) 1.0 else 0.0
                val touchTerm = if (useTouchModel) (deltaLL * 0.85).coerceIn(-6.0, 6.0) else 0.0
                val personalTerm = (dictionaryStore?.wordScore(word) ?: 0) * 0.05 + rankBonus * 0.01
                val linearScore = -4.2 * adjustedDist + freqTerm + bigramTerm + touchTerm + personalTerm
                fuzzy += FuzzyHit(word, adjustedDist, linearScore, rawFreq, bgRaw)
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

        fuzzy.sortWith(compareByDescending<FuzzyHit> { it.score }.thenBy { it.dist })

        val topFuzzy = fuzzy.firstOrNull()
        val typedPackFreq = packFreqCurrent
        val strongOverRare = !isKnownInVocab || (topFuzzy != null && topFuzzy.dist <= 1.05 && topFuzzy.freq >= maxOf(typedPackFreq * 100, 1000))
        val firstResultLower = results.firstOrNull()?.text?.lowercase()
        val firstPrefixBigram = if (firstResultLower != null && prevWord.isNotEmpty() && activeStaticForRank != null) {
            activeStaticForRank.bigramScore(prevWord, firstResultLower)
        } else 0
        val firstPrefixFreq = if (firstResultLower != null) {
            activeOfflinePack?.frequencyOf(firstResultLower)
                ?: primaryIndex.frequencyRank[firstResultLower]?.let { (2000 - it * 2).coerceAtLeast(10) }
                ?: 1
        } else 0
        val topFuzzyLower = topFuzzy?.word?.lowercase()
        val topFuzzyBeatsPrefix = !isKnownInVocab &&
            topFuzzy != null &&
            topFuzzy.dist <= 1.25 &&
            results.isNotEmpty() &&
            results.none { it.isCorrection } &&
            (
                (topFuzzy.bigram > 0 && topFuzzy.bigram > firstPrefixBigram) ||
                    (topFuzzyLower != null && topFuzzyLower in contextualBoostWords && firstResultLower !in contextualBoostWords) ||
                    (topFuzzy.freq >= maxOf(firstPrefixFreq * 5, 250) && firstPrefixBigram == 0 && !primaryIndex.lowerToCanonical.containsKey(lower))
                )
        val hasStrongPrefixMatch = results.any { chip ->
            val cl = chip.text.lowercase()
            primaryIndex.lowerToCanonical.containsKey(cl) || (activeOfflinePack?.frequencyOf(cl) ?: 0) >= 500
        }
        val strongSingleWordBeatsWeakSplit = deferredWeakSpaceFix != null &&
            topFuzzy != null &&
            topFuzzy.dist <= 1.05 &&
            (topFuzzy.freq >= 100 || primaryIndex.lowerToCanonical.containsKey(topFuzzy.word.lowercase()))
        if (topFuzzyBeatsPrefix && topFuzzy != null) {
            val adjusted = CandidateRanker.adjustCandidateCase(currentWord, topFuzzy.word, primaryLang, atSentenceStart, dictionaryStore)
            if (adjusted != currentWord) {
                results.removeAll { it.text.equals(adjusted, ignoreCase = true) }
                results.add(
                    0,
                    SuggestionChip(
                        text = adjusted,
                        isCorrection = allowCorrectionHere,
                        replaceCharCount = currentWord.length
                    )
                )
                deferredWeakSpaceFix = null
            }
        } else if (strongSingleWordBeatsWeakSplit) {
            val adjusted = CandidateRanker.adjustCandidateCase(currentWord, topFuzzy.word, primaryLang, atSentenceStart, dictionaryStore)
            if (adjusted != currentWord && results.none { it.text == adjusted }) {
                results.add(
                    0,
                    SuggestionChip(
                        text = adjusted,
                        isCorrection = true,
                        replaceCharCount = currentWord.length
                    )
                )
                deferredWeakSpaceFix = null
            }
        } else if (needCorrectionFromFuzzy && topFuzzy != null && results.size >= candidateLimit && strongOverRare && !hasStrongPrefixMatch &&
            (topFuzzy.dist <= 1.25 && (topFuzzy.freq >= 50 || topFuzzy.bigram > 0 || primaryIndex.lowerToCanonical.containsKey(topFuzzy.word.lowercase())))
        ) {
            val adjusted = CandidateRanker.adjustCandidateCase(currentWord, topFuzzy.word, primaryLang, atSentenceStart, dictionaryStore)
            if (adjusted != currentWord && results.none { it.text == adjusted }) {
                results.add(
                    0,
                    SuggestionChip(
                        text = adjusted,
                        isCorrection = true,
                        replaceCharCount = currentWord.length
                    )
                )
                deferredWeakSpaceFix = null
            }
        }

        for (hit in fuzzy) {
            if (results.size >= candidateLimit) break
            val allowRareAuto = !isKnownInVocab || (hit.dist <= 1.05 && hit.freq >= maxOf(typedPackFreq * 100, 1000))
            if (isKnownInVocab && !allowRareAuto) continue
            val adjusted = CandidateRanker.adjustCandidateCase(currentWord, hit.word, primaryLang, atSentenceStart, dictionaryStore)
            if (adjusted != currentWord && results.none { it.text == adjusted }) {
                results += SuggestionChip(
                    text = adjusted,
                    isCorrection = allowCorrectionHere && allowRareAuto,
                    replaceCharCount = currentWord.length
                )
                if (allowCorrectionHere && allowRareAuto) deferredWeakSpaceFix = null
            }
        }
    }

    deferredWeakSpaceFix?.let { spaceFix ->
        if (results.none { it.isCorrection }) {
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

}

internal fun blendTrigramAndBigramScores(
    trigramTable: TrigramTable?,
    prevTwoWord: String,
    prevWord: String,
    bigrams: List<BigramScore>,
    limit: Int
): List<BigramScore> {
    if (trigramTable == null || trigramTable.isEmpty || prevTwoWord.isEmpty() || prevWord.isEmpty()) {
        return bigrams
    }
    val trigrams = trigramTable.nextWordScores(prevTwoWord, prevWord, limit = limit)
    if (trigrams.isEmpty()) return bigrams
    val merged = LinkedHashMap<String, Int>(trigrams.size + bigrams.size)
    // Backoff bigrams occupy the lower band (scaled by BACKOFF_ALPHA); exact trigram matches rank above.
    for (bg in bigrams) {
        val k = bg.nextWord.lowercase()
        val backedOff = (bg.score * TrigramModel.BACKOFF_ALPHA).toInt().coerceAtLeast(1)
        merged[k] = maxOf(merged[k] ?: 0, backedOff)
    }
    for (tri in trigrams) {
        val k = tri.nextWord.lowercase()
        val boosted = (tri.score + 120).coerceAtMost(StaticNgramStore.MAX_SCORE)
        merged[k] = maxOf(merged[k] ?: 0, boosted)
    }
    return merged.entries
        .map { BigramScore(it.key, it.value) }
        .sortedWith(compareByDescending<BigramScore> { it.score }.thenBy { it.nextWord })
        .take(maxOf(limit, bigrams.size))
}
