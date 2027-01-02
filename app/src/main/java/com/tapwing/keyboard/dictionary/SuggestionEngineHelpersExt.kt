// SPDX-License-Identifier: MIT

package com.tapwing.keyboard.dictionary

import com.tapwing.keyboard.data.AutoCorrectStrength
import com.tapwing.keyboard.data.KeyboardLocales
import com.tapwing.keyboard.data.PersonalProfile
import com.tapwing.keyboard.data.SmartFieldType

internal fun SuggestionEngine.resolveStaticNgramTable(
    language: String,
    staticNgramTable: StaticNgramTable?,
    staticNgramProvider: ((String) -> StaticNgramTable?)?
): StaticNgramTable? {
    if (staticNgramTable == null && staticNgramProvider == null) return null
    val targetBase = KeyboardLocales.baseLang(language)
    return staticNgramTable?.takeIf {
        !it.isEmpty && KeyboardLocales.baseLang(it.langCode) == targetBase
    } ?: staticNgramProvider?.invoke(language)?.takeIf {
        !it.isEmpty && KeyboardLocales.baseLang(it.langCode) == targetBase
    }
}

internal fun SuggestionEngine.resolveStaticBigramScores(
    langOrder: List<String>,
    prevWord: String,
    staticNgramTable: StaticNgramTable?,
    staticNgramProvider: ((String) -> StaticNgramTable?)?
): List<BigramScore> {
    if (prevWord.isEmpty() || (staticNgramTable == null && staticNgramProvider == null)) {
        return emptyList()
    }
    return langOrder.firstNotNullOfOrNull { language ->
        resolveStaticNgramTable(
            language = language,
            staticNgramTable = staticNgramTable,
            staticNgramProvider = staticNgramProvider
        )?.nextWordScores(prevWord, limit = StaticNgramStore.DEFAULT_NEXT_WORD_LIMIT)
            ?.takeIf { it.isNotEmpty() }
    }.orEmpty()
}

internal fun SuggestionEngine.resolveSmartProfileSuggestions(
    fieldType: SmartFieldType,
    profile: PersonalProfile?,
    dictionaryStore: AdaptiveDictionaryStore?,
    locale: String,
    prefix: String,
    appPackage: String?,
    limit: Int
): List<String> {
    if (dictionaryStore != null) {
        return dictionaryStore.suggestProfileValues(
            fieldType = fieldType,
            profile = profile,
            locale = locale,
            prefix = prefix,
            appPackage = appPackage,
            limit = limit
        )
    }
    if (profile == null || profile.isEmpty) return emptyList()
    val raw = when (fieldType) {
        SmartFieldType.FIRST_NAME -> listOfNotNull(
            profile.firstName.takeIf { it.isNotBlank() },
            profile.fullName.takeIf { it.isNotBlank() && it != profile.firstName }
        )
        SmartFieldType.LAST_NAME -> listOfNotNull(profile.lastName.takeIf { it.isNotBlank() })
        SmartFieldType.FULL_NAME -> listOfNotNull(
            profile.fullName.takeIf { it.isNotBlank() },
            profile.firstName.takeIf { it.isNotBlank() && it != profile.fullName }
        )
        SmartFieldType.EMAIL -> profile.emails.filter { it.isNotBlank() }
        SmartFieldType.PHONE -> profile.phones.filter { it.isNotBlank() }
        SmartFieldType.STREET_ADDRESS -> listOfNotNull(
            profile.fullAddress.takeIf { it.isNotBlank() && it != profile.street },
            profile.street.takeIf { it.isNotBlank() }
        )
        SmartFieldType.POSTAL_CODE -> listOfNotNull(profile.postalCode.takeIf { it.isNotBlank() })
        SmartFieldType.CITY -> listOfNotNull(profile.city.takeIf { it.isNotBlank() })
        SmartFieldType.COUNTRY -> listOfNotNull(profile.country.takeIf { it.isNotBlank() })
        SmartFieldType.BIRTHDATE -> listOfNotNull(profile.formattedBirthDate(locale).takeIf { it.isNotBlank() })
        SmartFieldType.AGE -> listOfNotNull(profile.computedAgeYears()?.toString())
        SmartFieldType.COMPANY -> listOfNotNull(profile.company.takeIf { it.isNotBlank() })
        SmartFieldType.WEBSITE -> listOfNotNull(profile.website.takeIf { it.isNotBlank() })
        SmartFieldType.NONE -> emptyList()
    }
    val cleanPrefix = prefix.trim()
    val filtered = if (cleanPrefix.isEmpty()) raw else {
        val digitsPrefix = if (fieldType == SmartFieldType.PHONE) cleanPrefix.filter(Char::isDigit) else ""
        raw.filter { cand ->
            !cand.equals(cleanPrefix, ignoreCase = true) && (
                cand.startsWith(cleanPrefix, ignoreCase = true) ||
                    (fieldType == SmartFieldType.PHONE && digitsPrefix.isNotEmpty() && cand.filter(Char::isDigit).contains(digitsPrefix))
                )
        }
    }
    return filtered.distinctBy { it.lowercase() }.take(limit)
}

internal fun SuggestionEngine.detectSentenceLocaleImpl(
    primaryLocale: String,
    secondaryLocales: List<String>,
    prevWord: String = "",
    prevTwoWord: String = "",
    currentWord: String = "",
    dictionaryStore: AdaptiveDictionaryStore? = null
): String = CandidateRanker.detectSentenceLocale(
    primaryLocale = primaryLocale,
    secondaryLocales = secondaryLocales,
    prevWord = prevWord,
    prevTwoWord = prevTwoWord,
    currentWord = currentWord,
    dictionaryStore = dictionaryStore
)

internal fun SuggestionEngine.isLikelyValidGermanCompoundOrInflectionImpl(
    lower: String,
    primaryIndex: LanguageVocabularies.VocabIndex,
    offlinePack: LoadedDictionaryPack?,
    dictionaryStore: AdaptiveDictionaryStore?
): Boolean = AutoCorrectAndGrammarRules.isLikelyValidGermanCompoundOrInflection(
    lower = lower,
    primaryIndex = primaryIndex,
    offlinePack = offlinePack,
    dictionaryStore = dictionaryStore
)

internal fun SuggestionEngine.findWordSplitCorrectionImpl(
    lower: String,
    locale: String,
    primaryIndex: LanguageVocabularies.VocabIndex = LanguageVocabularies.indexFor(locale),
    offlinePack: LoadedDictionaryPack? = null,
    dictionaryStore: AdaptiveDictionaryStore? = null
): String? = AutoCorrectAndGrammarRules.findWordSplitCorrection(
    lower = lower,
    locale = locale,
    primaryIndex = primaryIndex,
    offlinePack = offlinePack,
    dictionaryStore = dictionaryStore
)

internal fun SuggestionEngine.shouldSkipAutoCorrectTokenImpl(word: String, locale: String = ""): Boolean =
    AutoCorrectAndGrammarRules.shouldSkipAutoCorrectToken(word, locale)

internal fun SuggestionEngine.autoCorrectionForImpl(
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
    val baseResult = AutoCorrectAndGrammarRules.autoCorrectionFor(
        word = word,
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
        nextWord = nextWord,
        tapSamples = tapSamples,
        personalTouchOffsets = personalTouchOffsets,
        autoCorrectStrength = autoCorrectStrength
    )
    if (baseResult != null) return baseResult
    return canonicalPackAutoCorrection(
        word = word,
        locale = locale,
        dictionaryStore = dictionaryStore,
        secondaryLocales = secondaryLocales,
        offlinePack = offlinePack,
        secondaryOfflinePacks = secondaryOfflinePacks,
        blockOffensiveWords = blockOffensiveWords,
        bavarianEnabled = bavarianEnabled
    )
}

internal fun SuggestionEngine.canonicalPackAutoCorrection(
    word: String,
    locale: String,
    dictionaryStore: AdaptiveDictionaryStore?,
    secondaryLocales: List<String>,
    offlinePack: LoadedDictionaryPack?,
    secondaryOfflinePacks: Map<String, LoadedDictionaryPack>,
    blockOffensiveWords: Boolean,
    bavarianEnabled: Boolean
): String? {
    if (offlinePack == null || offlinePack.lowerToCanonical.isEmpty()) return null
    if (word.length < 2 || !word.first().isLowerCase()) return null
    if (shouldSkipAutoCorrectToken(word, locale)) return null
    if (dictionaryStore?.isKnownWord(word) == true) return null
    if (dictionaryStore?.canonicalMidSentenceCasingFor(word, locale) != null) return null
    val baseLocale = KeyboardLocales.baseLang(locale)
    if (bavarianEnabled && baseLocale == "de" && BavarianVocabulary.contains(word)) return null
    val lower = BundledDictionaryLoader.normalizeKey(word, baseLocale)
    if (LanguageVocabularies.isNeverAutoCapitalizeMidSentence(lower, locale)) return null
    val validLowerInSecondary = secondaryLocales.any { sec ->
        val secBase = KeyboardLocales.baseLang(sec)
        if (secBase == baseLocale) return@any false
        val secIdx = LanguageVocabularies.indexFor(sec)
        val secCanon = secIdx.lowerToCanonical[lower]
        (secCanon != null && secCanon.first().isLowerCase()) ||
            (secondaryOfflinePacks[secBase]?.let {
                it.contains(lower) && it.canonicalOf(lower).first().isLowerCase()
            } == true)
    }
    if (validLowerInSecondary) return null
    val canonical = offlinePack.canonicalOf(word)
    if (canonical == word) return null
    if (dictionaryStore?.isBlockedWord(canonical) == true) return null
    if (blockOffensiveWords && LanguageVocabularies.isOffensiveWord(canonical)) return null
    val localized = LanguageVocabularies.applySwissGermanOrthography(canonical, locale)
    return if (localized == word) null else localized
}

internal fun SuggestionEngine.detectGrammarHintImpl(
    textBeforeCursor: String,
    locale: String,
    staticNgramTable: StaticNgramTable? = null
): GrammarHint? =
    AutoCorrectAndGrammarRules.detectGrammarHint(textBeforeCursor, locale, staticNgramTable)

internal fun SuggestionEngine.extractOtpFromClipboardImpl(clipText: String): String? =
    AutoCorrectAndGrammarRules.extractOtpFromClipboard(clipText)

internal fun SuggestionEngine.isAtSentenceStartImpl(textBeforeCursor: String, currentWord: String = extractTrailingWord(textBeforeCursor)): Boolean =
    CandidateRanker.isAtSentenceStart(textBeforeCursor, currentWord)

internal fun SuggestionEngine.extractTrailingWordImpl(textBeforeCursor: String): String =
    CandidateRanker.extractTrailingWord(textBeforeCursor)

internal fun SuggestionEngine.extractTrailingTokenImpl(textBeforeCursor: String): String =
    CandidateRanker.extractTrailingToken(textBeforeCursor)

internal fun SuggestionEngine.extractPreviousWordImpl(textBeforeCursor: String): String =
    CandidateRanker.extractPreviousWord(textBeforeCursor)

internal fun SuggestionEngine.extractPreviousTwoWordsImpl(textBeforeCurrentWord: String): Pair<String, String> =
    CandidateRanker.extractPreviousTwoWords(textBeforeCurrentWord)

internal fun SuggestionEngine.normalizeForUmlautMatchImpl(raw: String, baseLocale: String): String =
    CandidateRanker.normalizeForUmlautMatch(raw, baseLocale)

internal fun SuggestionEngine.weightedKeyboardDistanceImpl(
    a: String,
    b: String,
    locale: String = "de",
    maxDistance: Double = Double.MAX_VALUE,
    liveKeyCenters: List<KeyCenter> = emptyList(),
    precomputedCoordTable: FloatArray? = null
): Double = CandidateRanker.weightedKeyboardDistance(
    a = a,
    b = b,
    locale = locale,
    maxDistance = maxDistance,
    liveKeyCenters = liveKeyCenters,
    precomputedCoordTable = precomputedCoordTable
)

internal fun SuggestionEngine.damerauLevenshteinImpl(a: String, b: String): Int =
    CandidateRanker.damerauLevenshtein(a, b)

internal fun shouldPromoteTopFuzzyOverPrefix(
    isKnownInVocab: Boolean,
    topFuzzyDist: Double,
    topFuzzyLower: String,
    topFuzzyBigram: Int,
    topFuzzyFreq: Int,
    hasExistingCorrection: Boolean,
    firstResultLower: String?,
    firstPrefixBigram: Int,
    firstPrefixFreq: Int,
    contextualBoostWords: Set<String>,
    lowerInPrimaryIndex: Boolean
): Boolean {
    if (isKnownInVocab || topFuzzyDist > 1.25 || firstResultLower == null || hasExistingCorrection) {
        return false
    }
    return (topFuzzyBigram > 0 && topFuzzyBigram > firstPrefixBigram) ||
        (topFuzzyLower in contextualBoostWords && firstResultLower !in contextualBoostWords) ||
        (topFuzzyFreq >= maxOf(firstPrefixFreq * 5, 250) && firstPrefixBigram == 0 && !lowerInPrimaryIndex)
}

/**
 * Computes normalized `[0f..0.75f]` probability weights for likely next characters
 * following [prefix] in [locale] using the bundled local vocabulary index.
 */
internal fun SuggestionEngine.prefixNextCharWeightsImpl(
    prefix: String,
    locale: String,
    limit: Int = 12
): Map<Char, Float> {
    val clean = prefix.trim().lowercase()
    if (clean.isEmpty() || clean.length > 24) return emptyMap()
    val index = LanguageVocabularies.indexFor(locale)
    val matches = index.prefixMatches(clean, limit = limit)
    if (matches.isEmpty()) return emptyMap()
    val rawScores = HashMap<Char, Float>(8)
    matches.forEachIndexed { idx, word ->
        if (word.length > clean.length) {
            val nextCh = word[clean.length].lowercaseChar()
            if (nextCh.isLetter()) {
                val freqRank = index.frequencyRank[word.lowercase()] ?: 300
                val score = (1f / (idx + 1.5f)) * (1f / (1f + freqRank / 120f))
                rawScores[nextCh] = (rawScores[nextCh] ?: 0f) + score
            }
        }
    }
    val maxScore = rawScores.values.maxOrNull() ?: return emptyMap()
    if (maxScore <= 0f) return emptyMap()
    return rawScores.mapValues { (_, v) -> ((v / maxScore) * 0.75f).coerceIn(0f, 0.75f) }
}

internal fun SuggestionEngine.fillShortcutAndSnippetSuggestions(
    trailingToken: String,
    locale: String,
    dictionaryStore: AdaptiveDictionaryStore?,
    latestClipboardText: String,
    userName: String,
    userEmail: String,
    personalProfile: PersonalProfile?,
    includeNaturalShortcuts: Boolean,
    results: MutableList<SuggestionChip>
) {
    // 1. Text shortcuts & Multi-line Snippets with Placeholders (e.g. "mfg", "/sig", "/termin")
    if (trailingToken.isNotEmpty() && dictionaryStore != null) {
        val snippet = dictionaryStore.lookupSnippet(trailingToken)
        if (snippet != null) {
            val resolved = SnippetPlaceholderResolver.resolve(
                template = snippet.body,
                locale = locale,
                latestClipboardText = latestClipboardText,
                userName = userName,
                userEmail = userEmail,
                profile = personalProfile
            )
            results += SuggestionChip(
                text = resolved,
                isShortcut = true,
                replaceCharCount = trailingToken.length
            )
        } else {
            val expansion = dictionaryStore.lookupShortcut(trailingToken, locale)
            if (!expansion.isNullOrBlank()) {
                results += SuggestionChip(
                    text = expansion,
                    isShortcut = true,
                    replaceCharCount = trailingToken.length
                )
            }
        }
    }

    // 1b. Built-in everyday natural shortcuts without '/' prefix (never overrides user-defined shortcuts)
    if (includeNaturalShortcuts && trailingToken.isNotEmpty() && results.none { it.isShortcut }) {
        NaturalShortcuts.resolve(
            token = trailingToken,
            locale = locale,
            profile = personalProfile ?: PersonalProfile(),
            userName = userName,
            userEmail = userEmail
        ).forEach { match ->
            results += SuggestionChip(
                text = match.expansion,
                isShortcut = true,
                replaceCharCount = trailingToken.length
            )
        }
    }

}
