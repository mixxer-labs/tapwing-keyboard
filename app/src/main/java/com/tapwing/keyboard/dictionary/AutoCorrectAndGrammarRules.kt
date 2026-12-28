// SPDX-License-Identifier: GPL-3.0-or-later

package com.tapwing.keyboard.dictionary

import com.tapwing.keyboard.data.AutoCorrectStrength
import com.tapwing.keyboard.data.KeyboardLocales
import kotlin.math.abs

/**
 * Autocorrect, missing-space word splitting, URL input guards, grammar hints, and OTP extraction
 * rules delegated from [SuggestionEngine].
 */
internal object AutoCorrectAndGrammarRules {

    internal val englishSentenceCues = setOf(
        "and", "but", "because", "when", "that", "think", "thought", "hope", "know",
        "said", "told", "asked", "wish", "believe", "mean", "guess", "yes", "well",
        "actually", "really", "sure", "maybe", "today", "tomorrow", "yesterday", "what", "why", "how",
        "the", "you", "your", "are", "have", "can", "would", "could", "should", "let", "thank", "thanks", "please", "see", "looking"
    )

    internal val englishContractionFixes = mapOf(
        "dont" to "don't",
        "cant" to "can't",
        "wont" to "won't",
        "didnt" to "didn't",
        "doesnt" to "doesn't",
        "isnt" to "isn't",
        "arent" to "aren't",
        "wasnt" to "wasn't",
        "werent" to "weren't",
        "hasnt" to "hasn't",
        "havent" to "haven't",
        "hadnt" to "hadn't",
        "wouldnt" to "wouldn't",
        "couldnt" to "couldn't",
        "shouldnt" to "shouldn't",
        "youre" to "you're",
        "theyre" to "they're",
        "thats" to "that's",
        "whats" to "what's",
        "whos" to "who's",
        "heres" to "here's",
        "theres" to "there's",
        "ive" to "I've",
        "im" to "I'm"
    )

    internal val EXTENDED_NAME_DIACRITICS: Set<Char> = setOf(
        'ç', 'Ç', 'ğ', 'Ğ', 'ı', 'İ', 'ş', 'Ş',
        'č', 'Č', 'ć', 'Ć', 'đ', 'Đ', 'ď', 'Ď', 'ě', 'Ě', 'ł', 'Ł',
        'ń', 'Ń', 'ň', 'Ň', 'ř', 'Ř', 'š', 'Š', 'ś', 'Ś', 'ť', 'Ť',
        'ž', 'Ž', 'ź', 'Ź', 'ż', 'Ż', 'ů', 'Ů',
        'ā', 'Ā', 'ī', 'Ī', 'ū', 'Ū', 'ḥ', 'Ḥ', 'ṣ', 'Ṣ', 'ṭ', 'Ṭ', 'ḍ', 'Ḍ', 'ẓ', 'Ẓ'
    )

    internal val TURKISH_NATIVE_DIACRITICS: Set<Char> = setOf('ç', 'Ç', 'ğ', 'Ğ', 'ı', 'İ', 'ş', 'Ş')
    internal val POLISH_NATIVE_DIACRITICS: Set<Char> = setOf(
        'ć', 'Ć', 'ł', 'Ł', 'ń', 'Ń', 'ś', 'Ś', 'ź', 'Ź', 'ż', 'Ż'
    )
    internal val CEDILLA_NATIVE_DIACRITICS: Set<Char> = setOf('ç', 'Ç')
    internal val LATIN_FOLD_RESTORE_LOCALES: Set<String> = setOf("fr", "es", "it", "pt", "nl", "pl", "tr")
    internal val ELISION_PREFIXES: Set<String> = setOf("l'", "d'", "j'", "qu'", "un'", "m'", "t'", "s'", "n'", "c'")

    // Lowercase letters of every supported locale's script, used to generate
    // 1-edit neighbors in [primaryIndexNeighborCandidates] without scanning
    // the vocabulary (Issue #300). Missing a letter only loses that single
    // substitution/insertion candidate; scoring is unchanged.
    internal const val NEIGHBOR_ALPHABET =
        "abcdefghijklmnopqrstuvwxyzäöüßéèêëàáâãçíìîïóòôõúùûñšžćčďľŕśşźżąćęńłøå" +
        "αβγδεζηθικλμνξοπρστυφχψωабвгдежзийклмнопрстуфхцчшщъыьэюяіїєґ"

    internal fun nativeExtendedDiacriticsFor(baseLang: String): Set<Char> = when (baseLang) {
        "tr" -> TURKISH_NATIVE_DIACRITICS
        "pl" -> POLISH_NATIVE_DIACRITICS
        "fr", "pt" -> CEDILLA_NATIVE_DIACRITICS
        else -> emptySet()
    }

    fun isExplicitUrlInput(textBeforeCursor: String, trailingToken: String): Boolean {
        val candidate = trailingToken.ifEmpty { CandidateRanker.extractTrailingToken(textBeforeCursor) }
        if (candidate.isEmpty()) return false
        return candidate.contains("://") ||
            candidate.startsWith("www.", ignoreCase = true) ||
            candidate.contains('.')
    }

    internal val GERMAN_NON_COMPOUND_STARTS = setOf(
        "ich", "du", "er", "sie", "es", "wir", "ihr", "man", "mir", "dir", "ihm", "uns", "euch",
        "der", "die", "das", "den", "dem", "des",
        "ein", "eine", "einen", "einem", "einer", "eines",
        "mein", "meine", "meinen", "meinem", "meiner", "dein", "deine", "sein", "seine", "kein", "keine",
        "und", "oder", "aber", "weil", "dass", "wenn", "wie", "wo", "wer", "was",
        "nicht", "noch", "schon", "auch", "nur", "sehr",
        "hallo", "danke", "bitte",
        "bin", "bist", "ist", "sind", "war", "hat", "habe", "hast", "haben", "wird", "kann", "muss", "will"
    )

    fun shouldSkipAutoCorrectToken(word: String, locale: String = ""): Boolean {
        if (word.length < 2) return true
        val lower = word.lowercase()
        if (lower.startsWith("http://") || lower.startsWith("https://") || lower.startsWith("www.")) {
            return true
        }
        if (lower.contains("::") || lower.contains("->") || lower.contains("=>")) return true
        for (i in word.indices) {
            val ch = word[i]
            if (ch == '_' || ch == '/' || ch == '@' || ch == ':' || ch == '#' || ch == '+' ||
                ch == '$' || ch == '=' || ch == '<' || ch == '>' || ch == '{' || ch == '}' ||
                ch == '[' || ch == ']' || ch == '|' || ch == '~' || ch == '`' || ch == '\\' ||
                ch.isDigit()
            ) {
                return true
            }
            if (ch == '.' && i > 0 && i < word.lastIndex) return true
        }
        if (word.length >= 2 && word.all { !it.isLetter() || it.isUpperCase() } && word.any { it.isLetter() }) {
            return true
        }
        for (i in 1 until word.length) {
            if (word[i].isUpperCase()) return true
        }
        val nativeAllowed = if (locale.isNotEmpty()) {
            nativeExtendedDiacriticsFor(KeyboardLocales.baseLang(locale))
        } else {
            emptySet()
        }
        for (ch in word) {
            if (ch in EXTENDED_NAME_DIACRITICS && ch !in nativeAllowed) return true
        }
        return false
    }

    fun autoCorrectionFor(
        word: String,
        locale: String,
        dictionaryStore: AdaptiveDictionaryStore? = null,
        atSentenceStart: Boolean = false,
        secondaryLocales: List<String> = emptyList(),
        offlinePack: LoadedDictionaryPack? = null,
        previousWord: String? = null,
        previousTwoWord: String? = null,
        appPackage: String? = null,
        secondaryOfflinePacks: Map<String, LoadedDictionaryPack> = emptyMap(),
        blockOffensiveWords: Boolean = true,
        liveKeyCenters: List<KeyCenter> = emptyList(),
        bavarianEnabled: Boolean = false,
        staticNgramTable: StaticNgramTable? = null,
        nextWord: String? = null,
        tapSamples: List<TapSample> = emptyList(),
        personalTouchOffsets: Map<Char, Pair<Float, Float>> = emptyMap(),
        autoCorrectStrength: AutoCorrectStrength = AutoCorrectStrength.NORMAL
    ): String? {
        if (autoCorrectStrength == AutoCorrectStrength.OFF) return null
        val isConservative = autoCorrectStrength == AutoCorrectStrength.CONSERVATIVE
        val baseLocale = KeyboardLocales.baseLang(locale)
        val hasEnglishSecondary = secondaryLocales.any { KeyboardLocales.baseLang(it) == "en" }
        val hasGermanLocale = baseLocale == "de" || secondaryLocales.any { KeyboardLocales.baseLang(it) == "de" }
        val prevLower = previousWord?.trim()?.lowercase().orEmpty()
        val prev2Lower = previousTwoWord?.trim()?.lowercase().orEmpty()

        fun finalizeCandidate(raw: String?): String? {
            val cand = raw?.takeIf { it.isNotEmpty() } ?: return null
            if (dictionaryStore?.isBlockedWord(cand) == true) return null
            if (blockOffensiveWords && LanguageVocabularies.isOffensiveWord(cand)) return null
            val localized = LanguageVocabularies.applySwissGermanOrthography(cand, locale)
            return if (localized == word) null else localized
        }

        if (word == "i" && (baseLocale == "en" ||
                (hasEnglishSecondary && (prevLower in englishSentenceCues || prev2Lower in englishSentenceCues)))
        ) {
            return "I"
        }
        if (word.length < 2) return null
        // FR/IT elision (l'homme, j'ai, d'accord, l'amico): autocorrect only
        // the part after the apostrophe, preserving the clitic prefix.
        if (baseLocale == "fr" || baseLocale == "it") {
            val apostropheIdx = maxOf(word.lastIndexOf('\''), word.lastIndexOf('’'))
            if (apostropheIdx > 0 && apostropheIdx < word.lastIndex) {
                val prefix = word.substring(0, apostropheIdx + 1)
                val remainder = word.substring(apostropheIdx + 1)
                if (prefix.lowercase().replace('’', '\'') in ELISION_PREFIXES && remainder.length >= 2) {
                    val fixedRemainder = autoCorrectionFor(
                        word = remainder,
                        locale = locale,
                        dictionaryStore = dictionaryStore,
                        atSentenceStart = atSentenceStart,
                        secondaryLocales = secondaryLocales,
                        offlinePack = offlinePack,
                        previousWord = previousWord,
                        previousTwoWord = previousTwoWord,
                        appPackage = appPackage,
                        secondaryOfflinePacks = secondaryOfflinePacks,
                        blockOffensiveWords = blockOffensiveWords,
                        liveKeyCenters = liveKeyCenters,
                        bavarianEnabled = bavarianEnabled,
                        staticNgramTable = staticNgramTable,
                        nextWord = nextWord
                    )
                    if (fixedRemainder != null && fixedRemainder != remainder) {
                        return finalizeCandidate(prefix + fixedRemainder)
                    }
                }
            }
        }
        if (shouldSkipAutoCorrectToken(word, locale)) return null
        if (dictionaryStore?.isKnownWord(word) == true) {
            return null
        }
        val lower = word.lowercase()

        val canonical = dictionaryStore?.canonicalMidSentenceCasingFor(word, locale)
        if (canonical != null && canonical != word) {
            return finalizeCandidate(canonical)
        }

        val personalCorrection = dictionaryStore?.preferredCorrectionFor(word)
        if (personalCorrection != null && personalCorrection != word) {
            val guarded = if (!atSentenceStart &&
                hasGermanLocale &&
                LanguageVocabularies.isNeverAutoCapitalizeMidSentence(personalCorrection, "de")
            ) {
                personalCorrection.lowercase()
            } else {
                CandidateRanker.preserveLeadingCase(word, personalCorrection)
            }
            if (guarded != word) {
                return finalizeCandidate(guarded)
            }
        }

        val primaryIndex = LanguageVocabularies.indexFor(locale)
        val bavarianExactValid = bavarianEnabled && baseLocale == "de" && BavarianVocabulary.contains(word)
        if (bavarianExactValid) {
            return null
        }
        if (bavarianEnabled && baseLocale == "de") {
            BavarianVocabulary.fuzzyCorrection(word)?.let { bavFix ->
                return finalizeCandidate(CandidateRanker.preserveLeadingCase(word, bavFix))
            }
        }
        val primaryExactValid = primaryIndex.lowerToCanonical.containsKey(lower) ||
            offlinePack?.contains(word) == true ||
            isLikelyValidCompoundOrInflection(lower, locale, primaryIndex, offlinePack, dictionaryStore)

        val activeSentenceBase = KeyboardLocales.baseLang(
            CandidateRanker.detectSentenceLocale(
                primaryLocale = locale,
                secondaryLocales = secondaryLocales,
                prevWord = prevLower,
                prevTwoWord = prev2Lower,
                currentWord = lower,
                dictionaryStore = dictionaryStore
            )
        )
        val staticTableMatchesSentence = staticNgramTable != null &&
            !staticNgramTable.isEmpty &&
            KeyboardLocales.baseLang(staticNgramTable.langCode) == activeSentenceBase
        if (activeSentenceBase == "en") {
            val contraction = englishContractionFixes[lower]
            if (contraction != null && !(lower == "im" && baseLocale != "en")) {
                val cased = if (contraction.startsWith("I'")) contraction else CandidateRanker.preserveLeadingCase(word, contraction)
                return finalizeCandidate(cased)
            }
        }

        val secondaryExactValid = secondaryLocales.any { sec ->
            val secBase = KeyboardLocales.baseLang(sec)
            if (secBase == baseLocale) return@any false
            val secIndex = LanguageVocabularies.indexFor(sec)
            secIndex.lowerToCanonical.containsKey(lower) ||
                (secBase == "en" && LanguageVocabularies.isKnownBilingualLoanword(lower)) ||
                secondaryOfflinePacks[secBase]?.contains(word) == true ||
                secondaryOfflinePacks[sec]?.contains(word) == true
        }
        if (secondaryExactValid) {
            return if (LanguageVocabularies.isSwissGerman(locale) && word.contains('ß')) {
                finalizeCandidate(word)
            } else {
                null
            }
        }

        val typoMap = LanguageVocabularies.typoMapFor(locale)
        val mapped = typoMap[lower]
        if (mapped != null && !(lower == "im" && (baseLocale != "en" || activeSentenceBase != "en"))) {
            return finalizeCandidate(CandidateRanker.preserveLeadingCase(word, mapped))
        }

        if (baseLocale == "de" &&
            !LanguageVocabularies.isNeverAutoCapitalizeMidSentence(lower, locale) &&
            word.first().isLowerCase() &&
            (lower in LanguageVocabularies.germanCapitalNouns || LanguageVocabularies.isLikelyGermanNounBySuffix(lower))
        ) {
            return finalizeCandidate(word.replaceFirstChar { it.uppercaseChar() })
        }

        if (baseLocale == "de" &&
            prevLower in LanguageVocabularies.germanGreetingPrecursors &&
            lower in LanguageVocabularies.germanGreetingTimeNouns &&
            word.first().isLowerCase()
        ) {
            return finalizeCandidate(word.replaceFirstChar { it.uppercaseChar() })
        }

        if (baseLocale == "de" &&
            prevLower in LanguageVocabularies.germanNounPrecursors &&
            word.first().isLowerCase() &&
            !LanguageVocabularies.isNeverAutoCapitalizeMidSentence(lower, locale)
        ) {
            val capitalNoun = primaryIndex.lowerToCanonical[lower]?.takeIf { it.firstOrNull()?.isUpperCase() == true }
                ?: if (lower in LanguageVocabularies.germanCapitalNouns) {
                    word.replaceFirstChar { it.uppercaseChar() }
                } else {
                    dictionaryStore?.canonicalMidSentenceCasingFor(lower, locale)
                        ?.takeIf { it.firstOrNull()?.isUpperCase() == true }
                }
            if (capitalNoun != null) {
                return finalizeCandidate(capitalNoun)
            }
        }

        if (CandidateRanker.realWordConfusionPartner(word, activeSentenceBase) != null) {
            if (staticTableMatchesSentence && (prevLower.isNotEmpty() || !nextWord.isNullOrBlank())) {
                val realWordFix = CandidateRanker.resolveRealWordConfusion(
                    word = word,
                    locale = activeSentenceBase,
                    staticNgramTable = staticNgramTable,
                    previousWord = prevLower.takeIf { it.isNotEmpty() },
                    nextWord = nextWord
                )
                if (realWordFix != null) {
                    return finalizeCandidate(CandidateRanker.preserveLeadingCase(word, realWordFix))
                }
            }
            // Real-word confusion tokens (e.g. DE "seid"/"seit", EN "its"/"it's") must never
            // be force-corrected by edit-distance fallback when context is absent or ambiguous.
            return if (LanguageVocabularies.isSwissGerman(locale) && word.contains('ß')) {
                finalizeCandidate(word)
            } else {
                null
            }
        }

        if (primaryExactValid) {
            return if (LanguageVocabularies.isSwissGerman(locale) && word.contains('ß')) {
                finalizeCandidate(word)
            } else {
                null
            }
        }

        for (sec in secondaryLocales) {
            if (KeyboardLocales.baseLang(sec) == baseLocale) continue
            val secMapped = LanguageVocabularies.typoMapFor(sec)[lower]
            if (secMapped != null && !(hasGermanLocale && lower == "im")) {
                return finalizeCandidate(CandidateRanker.preserveLeadingCase(word, secMapped))
            }
        }

        if (baseLocale == "de" && lower.length >= 4 &&
            (lower.contains("ae") || lower.contains("oe") || lower.contains("ue"))
        ) {
            val foldedMatch = primaryIndex.foldedPrefix2[lower.substring(0, 2)]
                ?.firstOrNull { LanguageVocabularies.foldDiacritics(it, isGerman = true) == lower }
                ?: offlinePack?.foldedPrefixMatches(lower, limit = 4)
                    ?.firstOrNull { LanguageVocabularies.foldDiacritics(it, isGerman = true) == lower }
            if (foldedMatch != null && !foldedMatch.equals(word, ignoreCase = true)) {
                return finalizeCandidate(CandidateRanker.adjustCandidateCase(word, foldedMatch, locale, atSentenceStart, dictionaryStore))
            }
        }

        if (baseLocale in LATIN_FOLD_RESTORE_LOCALES && lower.length >= 4 &&
            !LanguageVocabularies.hasSpecialDiacritic(lower)
        ) {
            val stockMatches = primaryIndex.foldedExact[lower]
            val foldedMatch = when {
                stockMatches != null -> stockMatches.singleOrNull()
                offlinePack != null -> offlinePack.foldedPrefixMatches(lower, limit = 4)
                    .filter { LanguageVocabularies.foldDiacritics(it, isGerman = false) == lower }
                    .singleOrNull()
                else -> null
            }
            if (foldedMatch != null && !foldedMatch.equals(word, ignoreCase = true)) {
                return finalizeCandidate(CandidateRanker.adjustCandidateCase(word, foldedMatch, locale, atSentenceStart, dictionaryStore))
            }
        }

        if (lower.length in 4..26) {
            val split = findWordSplitCorrection(
                lower = lower,
                locale = locale,
                primaryIndex = primaryIndex,
                offlinePack = offlinePack,
                dictionaryStore = dictionaryStore,
                staticNgramTable = if (staticTableMatchesSentence) staticNgramTable else null
            )
            if (split != null) {
                return finalizeCandidate(CandidateRanker.preserveLeadingCase(word, split))
            }
        }

        val contextNext = HashSet<String>(12)
        if (prevLower.isNotEmpty()) {
            dictionaryStore?.predictNextWords(
                previousWord = prevLower,
                limit = 8,
                previousTwoWord = prev2Lower.takeIf { it.isNotEmpty() },
                appPackage = appPackage,
                locale = activeSentenceBase
            )?.forEach { contextNext += it.lowercase() }
            LanguageVocabularies.commonNextWords(activeSentenceBase, prevLower, prev2Lower)
                .forEach { contextNext += it.lowercase() }
        }

        val coordTable = if (liveKeyCenters.size >= 10) {
            CandidateRanker.buildLiveKeyCoordTable(liveKeyCenters)
        } else {
            CandidateRanker.keyGridCoordTable(locale)
        }

        if (word.length >= 4 && dictionaryStore != null) {
            var bestLearned: String? = null
            var bestDist = 99.0
            var secondDist = 99.0
            val candidates = dictionaryStore.symSpellCandidates(lower, limit = 32)
            for (cand in candidates) {
                if (abs(cand.length - word.length) > 1) continue
                // Never let a 1-time unconfirmed typo become an autocorrect target via recency boost.
                if (!dictionaryStore.isKnownWord(cand)) continue
                val rawDist = CandidateRanker.weightedKeyboardDistance(
                    lower,
                    cand.lowercase(),
                    locale,
                    maxDistance = 0.85,
                    liveKeyCenters = liveKeyCenters,
                    precomputedCoordTable = coordTable
                )
                if (rawDist <= 0.0) continue
                val ctxDiscount = if (cand.lowercase() in contextNext) 0.18 else 0.0
                val score = (rawDist - ctxDiscount).coerceAtLeast(0.01)
                if (score <= 0.85) {
                    if (score < bestDist) {
                        secondDist = bestDist
                        bestDist = score
                        bestLearned = cand
                    } else if (score < secondDist) {
                        secondDist = score
                    }
                }
            }
            if (bestLearned != null &&
                (secondDist - bestDist) >= 0.12 &&
                !bestLearned.equals(word, ignoreCase = true)
            ) {
                return finalizeCandidate(CandidateRanker.adjustCandidateCase(word, bestLearned, locale, atSentenceStart, dictionaryStore))
            }
        }

        if (word.length >= 3) {
            var bestWord: String? = null
            var bestScore = 99.0
            var secondScore = 99.0
            val baseMaxAllowed = when {
                word.length == 3 -> 0.50
                word.length == 4 -> 0.68
                else -> 0.78
            }
            val maxAllowed = if (isConservative) baseMaxAllowed * 0.75 else baseMaxAllowed
            val baseMinMargin = if (word.length >= 5) 0.12 else 0.18
            val minMargin = if (isConservative) baseMinMargin + 0.08 else baseMinMargin
            val candidates = LinkedHashSet<String>(96).apply {
                addAll(primaryIndex.symSpellCandidates(lower))
                dictionaryStore?.symSpellCandidates(lower, limit = 24)
                    ?.filter { dictionaryStore.isKnownWord(it) }
                    ?.let { addAll(it) }
                offlinePack?.symSpellCandidates(lower, limit = 32)?.let { addAll(it) }
                for (sec in secondaryLocales) {
                    val secBase = KeyboardLocales.baseLang(sec)
                    if (secBase == baseLocale) continue
                    (secondaryOfflinePacks[secBase] ?: secondaryOfflinePacks[sec])
                        ?.symSpellCandidates(lower, limit = 16)
                        ?.let { addAll(it) }
                }
                val collapsed = collapseRepeatedLetters(lower)
                if (collapsed != lower) {
                    primaryIndex.lowerToCanonical[collapsed]?.let { add(it) }
                    if (offlinePack?.contains(collapsed) == true) add(collapsed)
                }
                // O(1)-hash neighbor lookup (Issue #300): 1-edit and
                // 2-deletion neighbors via hash lookups instead of a
                // linear scan over every vocabulary word.
                if (word.length <= 6) {
                    addAll(primaryIndexNeighborCandidates(lower, primaryIndex))
                }
            }
            val maxRawDist = if (word.length >= 4) 1.05 else 0.95
            val useTouchModel = tapSamples.size == word.length && liveKeyCenters.isNotEmpty()
            val typedTouchLL = if (useTouchModel) {
                TouchModel.logLikelihood(tapSamples, lower, liveKeyCenters, personalTouchOffsets)
            } else {
                0.0
            }
            for (cand in candidates) {
                if (abs(cand.length - word.length) > 1) continue
                val cl = cand.lowercase()
                if (dictionaryStore?.isBlockedWord(cl) == true) continue
                if (blockOffensiveWords && LanguageVocabularies.isOffensiveWord(cl)) continue
                val inContext = cl in contextNext
                val stockRank = primaryIndex.frequencyRank[cl]
                val rawDist = CandidateRanker.weightedKeyboardDistance(
                    lower,
                    cl,
                    locale,
                    maxDistance = maxRawDist,
                    liveKeyCenters = liveKeyCenters,
                    precomputedCoordTable = coordTable
                )
                if (rawDist <= 0.0 || rawDist > maxRawDist) continue
                val personalScore = dictionaryStore?.wordScore(cand) ?: 0
                val highConfidenceShortWord = word.length == 3 && rawDist <= 0.65 && (
                    (stockRank != null && stockRank < 120) || personalScore >= 25
                )
                if (word.length == 3 && !inContext && !highConfidenceShortWord) continue
                val packFreq = offlinePack?.wordFreq?.get(cl) ?: 0
                val freqBonus = when {
                    (stockRank != null && stockRank < 450) || packFreq >= 500 || personalScore >= 30 -> 0.28
                    (stockRank != null && stockRank < 1_500) || packFreq >= 100 || personalScore >= 15 -> 0.16
                    else -> 0.0
                }
                val bigramBonus = if (staticTableMatchesSentence) {
                    CandidateRanker.bigramContextBonus(prevLower, cl, staticNgramTable)
                } else {
                    0.0
                }
                val ctxBonus = if (inContext) 0.22 + (bigramBonus * 0.5) else bigramBonus
                // Spatial Noisy Channel bonus: favor candidates whose key centers match actual taps.
                val touchBonus = if (useTouchModel) {
                    val candLL = TouchModel.logLikelihood(tapSamples, cl, liveKeyCenters, personalTouchOffsets)
                    val deltaLL = candLL - typedTouchLL
                    (deltaLL * 0.08).coerceIn(-0.45, 0.45)
                } else {
                    0.0
                }
                val effectiveScore = (rawDist - ctxBonus - freqBonus - touchBonus).coerceAtLeast(0.01)
                if (effectiveScore < bestScore) {
                    secondScore = bestScore
                    bestScore = effectiveScore
                    bestWord = cand
                } else if (effectiveScore < secondScore) {
                    secondScore = effectiveScore
                }
            }
            if (bestWord != null && bestScore <= maxAllowed && (secondScore - bestScore) >= minMargin) {
                return finalizeCandidate(CandidateRanker.adjustCandidateCase(word, bestWord, locale, atSentenceStart, dictionaryStore))
            }
        }

        return null
    }

    fun isLikelyValidCompoundOrInflection(
    lower: String,
    locale: String,
    primaryIndex: LanguageVocabularies.VocabIndex,
    offlinePack: LoadedDictionaryPack? = null,
    dictionaryStore: AdaptiveDictionaryStore? = null
) : Boolean = isLikelyValidCompoundOrInflectionImpl(lower, locale, primaryIndex, offlinePack, dictionaryStore)

    fun isLikelyValidGermanCompoundOrInflection(
    lower: String,
    primaryIndex: LanguageVocabularies.VocabIndex,
    offlinePack: LoadedDictionaryPack?,
    dictionaryStore: AdaptiveDictionaryStore?
) : Boolean = isLikelyValidGermanCompoundOrInflectionImpl(lower, primaryIndex, offlinePack, dictionaryStore)

    fun findWordSplitCorrection(
    lower: String,
    locale: String,
    primaryIndex: LanguageVocabularies.VocabIndex = LanguageVocabularies.indexFor(locale),
    offlinePack: LoadedDictionaryPack? = null,
    dictionaryStore: AdaptiveDictionaryStore? = null,
    staticNgramTable: StaticNgramTable? = null
) : String? = findWordSplitCorrectionImpl(lower, locale, primaryIndex, offlinePack, dictionaryStore, staticNgramTable)

    fun primaryIndexNeighborCandidates(
    lower: String,
    primaryIndex: LanguageVocabularies.VocabIndex
) : Set<String> = primaryIndexNeighborCandidatesImpl(lower, primaryIndex)

    fun detectGrammarHint(
    textBeforeCursor: String,
    locale: String,
    staticNgramTable: StaticNgramTable? = null
) : GrammarHint? = detectGrammarHintImpl(textBeforeCursor, locale, staticNgramTable)

    fun extractOtpFromClipboard(clipText: String) : String? = extractOtpFromClipboardImpl(clipText)
}
