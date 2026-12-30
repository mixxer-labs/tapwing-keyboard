// SPDX-License-Identifier: MIT

package com.tapwing.keyboard.dictionary

import com.tapwing.keyboard.data.AutoCorrectStrength
import com.tapwing.keyboard.data.KeyboardLocales
import com.tapwing.keyboard.data.PersonalProfile
import com.tapwing.keyboard.data.SmartFieldType
import com.tapwing.keyboard.data.SmartFillKind
import com.tapwing.keyboard.ime.SmartFieldDetector

object SuggestionEngine {
    private val emailDomainsDe = listOf("gmail.com", "gmx.de", "web.de", "icloud.com", "outlook.com", "t-online.de", "proton.me", "yahoo.com")
    private val emailDomainsDefault = listOf("gmail.com", "outlook.com", "icloud.com", "yahoo.com", "proton.me", "gmx.de", "web.de")

    internal fun isExplicitUrlInput(textBeforeCursor: String, trailingToken: String): Boolean =
        AutoCorrectAndGrammarRules.isExplicitUrlInput(textBeforeCursor, trailingToken)

    fun suggestionsFor(
        textBeforeCursor: String,
        locale: String,
        includeEmoji: Boolean = true,
        includeGrammarChips: Boolean = true,
        includeMath: Boolean = true,
        dictionaryStore: AdaptiveDictionaryStore? = null,
        secondaryLocales: List<String> = emptyList(),
        isEmailField: Boolean = false,
        isUrlField: Boolean = false,
        offlinePack: LoadedDictionaryPack? = null,
        appPackage: String? = null,
        latestClipboardText: String = "",
        userName: String = "",
        userEmail: String = "",
        smartFieldType: SmartFieldType = SmartFieldType.NONE,
        personalProfile: PersonalProfile? = null,
        smartFillEnabled: Boolean = true,
        blockOffensiveWords: Boolean = true,
        bavarianEnabled: Boolean = false,
        includeNaturalShortcuts: Boolean = true,
        secondaryOfflinePacks: Map<String, LoadedDictionaryPack> = emptyMap(),
        staticNgramTable: StaticNgramTable? = null,
        staticNgramProvider: ((String) -> StaticNgramTable?)? = null,
        privateEditor: Boolean = false,
        incognitoMode: Boolean = false,
        isPasswordField: Boolean = false,
        noPersonalizedLearning: Boolean = false,
        isPowerSaveMode: Boolean = false,
        tapSamples: List<TapSample> = emptyList(),
        liveKeyCenters: List<KeyCenter> = emptyList(),
        personalTouchOffsets: Map<Char, Pair<Float, Float>> = emptyMap(),
        autoCorrectStrength: AutoCorrectStrength = AutoCorrectStrength.NORMAL,
        maxResults: Int = 3,
        trigramTable: TrigramTable? = null
    ): List<SuggestionChip> {
        val allowAutoCorrect = autoCorrectStrength != AutoCorrectStrength.OFF
        val results = ArrayList<SuggestionChip>(4)
        val baseLocale = KeyboardLocales.baseLang(locale)
        val trailingToken = extractTrailingToken(textBeforeCursor)
        val effectiveField = when {
            smartFieldType != SmartFieldType.NONE -> smartFieldType
            isEmailField -> SmartFieldType.EMAIL
            else -> SmartFieldType.NONE
        }

        // 0. Email field: personal addresses before '@', domain completions after '@'
        if (isEmailField || effectiveField == SmartFieldType.EMAIL) {
            if ('@' in trailingToken) {
                if (trailingToken.count { it == '@' } != 1) return emptyList()
                val domain = trailingToken.substringAfter('@')
                val domains = if (baseLocale == "de") emailDomainsDe else emailDomainsDefault
                return domains
                    .filter { it.startsWith(domain, ignoreCase = true) && !it.equals(domain, ignoreCase = true) }
                    .take(3)
                    .map { SuggestionChip(it, replaceCharCount = domain.length, appendSpace = false) }
            }
            if (smartFillEnabled) {
                val matches = resolveSmartProfileSuggestions(
                    fieldType = SmartFieldType.EMAIL, profile = personalProfile, dictionaryStore = dictionaryStore,
                    locale = locale, prefix = trailingToken, appPackage = appPackage, limit = 3
                )
                if (matches.isNotEmpty()) {
                    return matches.map { email ->
                        SuggestionChip(text = email, replaceCharCount = trailingToken.length, appendSpace = false, isSmartFill = true, smartFillKind = SmartFillKind.EMAIL, smartFieldType = SmartFieldType.EMAIL)
                    }
                }
            }
            return emptyList()
        }

        if (isUrlField && isExplicitUrlInput(textBeforeCursor, trailingToken)) {
            val tlds = if (baseLocale == "de") listOf(".de", ".com", ".org") else listOf(".com", ".org", ".net")
            val hostPart = trailingToken.substringAfter("://").substringBefore('/')
            val hasSlashAfterHost = trailingToken.substringAfter("://").contains('/')
            return when {
                hasSlashAfterHost -> emptyList()
                hostPart.endsWith(".") -> tlds.map { tld ->
                    SuggestionChip(tld.removePrefix("."), replaceCharCount = 0, appendSpace = false)
                }
                '.' !in hostPart && hostPart.length >= 2 -> tlds.map { tld ->
                    SuggestionChip(tld, replaceCharCount = 0, appendSpace = false)
                }
                else -> {
                    val afterDot = "." + hostPart.substringAfterLast('.')
                    val matchingTlds = tlds.filter { it.startsWith(afterDot, ignoreCase = true) && !it.equals(afterDot, ignoreCase = true) }
                    if (matchingTlds.isNotEmpty()) {
                        matchingTlds.map { tld ->
                            SuggestionChip(tld, replaceCharCount = afterDot.length, appendSpace = false)
                        }
                    } else {
                        listOf(SuggestionChip("/", replaceCharCount = 0, appendSpace = false))
                    }
                }
            }
        }

        // 0c. Dedicated Form Fields (Vorname, Nachname, Name, Telefon, Straße, PLZ, Ort, Geburtsdatum, Alter, Firma)
        if (smartFillEnabled && effectiveField != SmartFieldType.NONE) {
            val fieldPrefix = textBeforeCursor.trimStart()
            val matches = resolveSmartProfileSuggestions(
                fieldType = effectiveField,
                profile = personalProfile,
                dictionaryStore = dictionaryStore,
                locale = locale,
                prefix = fieldPrefix,
                appPackage = appPackage,
                limit = 3
            )
            if (matches.isNotEmpty()) {
                val fillKind = effectiveField.fillKind()
                for (value in matches) {
                    if (results.size >= 3) break
                    results += SuggestionChip(text = value, replaceCharCount = fieldPrefix.length, appendSpace = false, isSmartFill = true, smartFillKind = fillKind, smartFieldType = effectiveField)
                }
                // For structured-only fields (phone, postal code, birthdate, age), return exclusively smart fill chips
                if (effectiveField in setOf(
                        SmartFieldType.PHONE,
                        SmartFieldType.POSTAL_CODE,
                        SmartFieldType.BIRTHDATE,
                        SmartFieldType.AGE
                    ) || fieldPrefix.isEmpty()
                ) {
                    return results
                }
            } else if (effectiveField in setOf(SmartFieldType.PHONE, SmartFieldType.POSTAL_CODE, SmartFieldType.BIRTHDATE, SmartFieldType.AGE)) {
                return emptyList()
            }
        }

        // 0d. Conversational Smart-Fill Intent Detection in Free Text (WhatsApp, Email, SMS, Notes)
        if (smartFillEnabled && effectiveField == SmartFieldType.NONE) {
            val intent = SmartFieldDetector.detectConversationalIntent(textBeforeCursor)
            if (intent != null) {
                val matches = resolveSmartProfileSuggestions(
                    fieldType = intent.fieldType,
                    profile = personalProfile,
                    dictionaryStore = dictionaryStore,
                    locale = locale,
                    prefix = intent.partialTyped,
                    appPackage = appPackage,
                    limit = 3
                )
                if (matches.isNotEmpty()) {
                    val fillKind = intent.fieldType.fillKind()
                    val appendSpaceAfter = intent.fieldType !in setOf(SmartFieldType.EMAIL, SmartFieldType.PHONE, SmartFieldType.WEBSITE)
                    for (value in matches) {
                        if (results.size >= 3) break
                        results += SuggestionChip(
                            text = value,
                            replaceCharCount = intent.partialTyped.length,
                            appendSpace = appendSpaceAfter,
                            isSmartFill = true,
                            smartFillKind = fillKind,
                            smartFieldType = intent.fieldType
                        )
                    }
                    if (intent.partialTyped.isEmpty() || results.size >= 2) {
                        return results.take(3)
                    }
                }
            }
        }

        fillShortcutAndSnippetSuggestions(
            trailingToken = trailingToken,
            locale = locale,
            dictionaryStore = dictionaryStore,
            latestClipboardText = latestClipboardText,
            userName = userName,
            userEmail = userEmail,
            personalProfile = personalProfile,
            includeNaturalShortcuts = includeNaturalShortcuts,
            results = results
        )

        // 2. Inline Math Evaluator & offline unit converter (e.g. "24*7=" -> "168", "250 km in mi" -> "155,34 mi")
        if (includeMath) {
            val math = InlineMathEvaluator.evaluateTrailingExpression(textBeforeCursor, locale)
            val unitConversion = if (math == null) {
                InlineUnitConverter.evaluateTrailingConversion(textBeforeCursor, locale)
            } else null
            val resolved = math ?: unitConversion
            if (resolved != null) {
                val chipText = if (resolved.appendEqualsPrefix) "=${resolved.formattedResult}" else resolved.formattedResult
                val replaceCount = if (resolved.appendEqualsPrefix) 0 else resolved.replaceCharCount
                results += SuggestionChip(
                    text = chipText,
                    isMath = true,
                    replaceCharCount = replaceCount
                )
                // Give unit conversion chips full strip width instead of crowding beside "minute"/"miss".
                if (unitConversion != null) return results
            }
        }

        if (includeGrammarChips && results.size < 3) {
            val activeGrammarTable = resolveStaticNgramTable(
                language = locale,
                staticNgramTable = staticNgramTable,
                staticNgramProvider = staticNgramProvider
            )
            val grammar = detectGrammarHint(textBeforeCursor, locale, activeGrammarTable)
            if (grammar != null) {
                results += SuggestionChip(
                    text = grammar.replacement,
                    isGrammarFix = true,
                    replaceCharCount = grammar.replaceCharCount
                )
            }
        }

        if (trailingToken.isNotEmpty() && CandidateRanker.isNonWordOrTechnicalToken(trailingToken)) {
            return results
        }

        val currentWord = extractTrailingWord(textBeforeCursor)
        val atSentenceStart = isAtSentenceStart(textBeforeCursor, currentWord)
        val prefixEndIdx = textBeforeCursor.length - currentWord.length
        val (prevWord, prevTwoWord) = CandidateRanker.extractPreviousTwoWordsRange(textBeforeCursor, prefixEndIdx)
        val candidateLimit = maxResults.coerceAtLeast(3)

        // Dynamic bilingual language detection for the current sentence (including current prefix & learned word language)
        val activeLangOrder = CandidateRanker.resolveActiveLocaleOrder(
            primaryLocale = locale,
            secondaryLocales = secondaryLocales,
            prevWord = prevWord,
            prevTwoWord = prevTwoWord,
            currentWord = currentWord,
            dictionaryStore = dictionaryStore
        )
        val primaryLang = activeLangOrder.first()
        val primaryBase = KeyboardLocales.baseLang(primaryLang)
        val primaryIndex = LanguageVocabularies.indexFor(primaryLang)
        val activeOfflinePack = if (primaryBase == baseLocale) {
            offlinePack
        } else {
            secondaryOfflinePacks[primaryBase] ?: secondaryOfflinePacks[primaryLang]
        }

        if (currentWord.isBlank()) {
            // In URL/browser search bar when completely empty, keep toolbar uncluttered (no forced "Hallo/Danke/Okay")
            if (isUrlField && textBeforeCursor.isBlank()) return results
            val nextWord = textBeforeCursor.lastOrNull()?.isWhitespace() == true && prevWord.isNotEmpty() && !atSentenceStart
            val candidates = when {
                nextWord -> {
                    val learnedScored = dictionaryStore?.predictNextWordsScored(
                        previousWord = prevWord,
                        limit = 6,
                        previousTwoWord = prevTwoWord,
                        appPackage = appPackage,
                        locale = primaryLang
                    ).orEmpty()
                    val contextual = activeLangOrder.firstNotNullOfOrNull { language ->
                        LanguageVocabularies.commonNextWords(language, prevWord, prevTwoWord).takeIf { it.isNotEmpty() }
                    }.orEmpty()
                    val bavarianNext = if (bavarianEnabled && primaryBase == "de") {
                        BavarianVocabulary.commonNextWords(prevWord)
                    } else emptyList()
                    val combinedContextual = if (bavarianNext.isEmpty()) {
                        contextual
                    } else {
                        (bavarianNext + contextual).distinctBy { it.lowercase() }
                    }
                    val staticBigrams = resolveStaticBigramScores(
                        langOrder = activeLangOrder,
                        prevWord = prevWord,
                        staticNgramTable = staticNgramTable,
                        staticNgramProvider = staticNgramProvider
                    )
                    val staticCombined = blendTrigramAndBigramScores(
                        trigramTable = trigramTable,
                        prevTwoWord = prevTwoWord,
                        prevWord = prevWord,
                        bigrams = staticBigrams,
                        limit = maxOf(candidateLimit, 10)
                    )
                    // AdaptiveDictionaryStore does not expose per-pair bigram counts directly;
                    // use isKnownWord (custom word or learnedUnigrams >= 2) as the confirmation gate
                    // when blending with static bigrams so 1-time observations stay below Day-1 static context.
                    val confirmedPersonalKeys = if (dictionaryStore != null && staticBigrams.isNotEmpty() && learnedScored.isNotEmpty()) {
                        learnedScored.mapNotNullTo(HashSet(learnedScored.size)) { (word, _) ->
                            word.lowercase().takeIf { dictionaryStore.isKnownWord(word) }
                        }
                    } else {
                        null
                    }
                    CandidateRanker.blendNextWordCandidates(
                        learnedScored = learnedScored,
                        contextual = combinedContextual,
                        staticBigrams = staticCombined,
                        confirmedPersonalKeys = confirmedPersonalKeys
                    )
                }
                atSentenceStart -> {
                    val learnedStarts = if (textBeforeCursor.isNotBlank()) {
                        dictionaryStore?.predictSentenceStartWords(
                            limit = 3,
                            appPackage = appPackage,
                            locale = primaryLang
                        ).orEmpty()
                    } else emptyList()
                    (learnedStarts + LanguageVocabularies.defaultEmptyChipsFor(primaryLang))
                        .distinctBy { it.lowercase() }
                }
                else -> emptyList()
            }
            for (word in candidates) {
                if (results.size >= candidateLimit) break
                val cased = CandidateRanker.enforceMidSentenceCasingRule(word, primaryLang, atSentenceStart, dictionaryStore)
                if (dictionaryStore?.isBlockedWord(cased) == true) continue
                if (blockOffensiveWords && LanguageVocabularies.isOffensiveWord(cased)) continue
                val localized = LanguageVocabularies.applySwissGermanOrthography(cased, locale)
                if (results.none { it.text.equals(localized, ignoreCase = true) }) {
                    results += SuggestionChip(text = localized, isNextWord = nextWord)
                }
            }
            return results
        }

        val lower = currentWord.lowercase()
        val skipAutoCorrect = AutoCorrectAndGrammarRules.shouldSkipAutoCorrectToken(currentWord, primaryLang)
        val allowCorrectionHere = allowAutoCorrect && !skipAutoCorrect
        val knownBavarian = bavarianEnabled && primaryBase == "de" && BavarianVocabulary.contains(currentWord)
        val knownByUser = dictionaryStore?.isKnownWord(currentWord) == true || knownBavarian
        val personalFix = if (allowCorrectionHere) dictionaryStore?.preferredCorrectionFor(currentWord) else null
        if (personalFix != null && personalFix != currentWord && results.size < candidateLimit) {
            val cased = CandidateRanker.preserveLeadingCase(currentWord, personalFix)
            results += SuggestionChip(
                text = cased,
                isCorrection = true,
                replaceCharCount = currentWord.length
            )
        }
        val typoMap = LanguageVocabularies.typoMapFor(primaryLang)
        val exactTypo = if (knownByUser || !allowCorrectionHere) null else typoMap[lower]
        if (exactTypo != null && exactTypo != currentWord && results.size < candidateLimit &&
            results.none { it.text.equals(exactTypo, ignoreCase = false) }
        ) {
            val cased = CandidateRanker.preserveLeadingCase(currentWord, exactTypo)
            results += SuggestionChip(
                text = cased,
                isCorrection = true,
                replaceCharCount = currentWord.length
            )
        }

        // Real-word bigram context correction (e.g. das/dass, seid/seit, their/there, its/it's)
        // Guard: never overwrite German subordinating conjunction "dass" -> "das" solely on prev-word bigram.
        if (allowCorrectionHere &&
            !knownByUser &&
            autoCorrectStrength == AutoCorrectStrength.NORMAL &&
            prevWord.isNotEmpty() &&
            !(primaryBase == "de" && lower == "dass") &&
            results.size < candidateLimit &&
            results.none { it.isGrammarFix } &&
            CandidateRanker.realWordConfusionPartner(currentWord, primaryBase) != null
        ) {
            val activeStaticTable = resolveStaticNgramTable(
                language = primaryLang,
                staticNgramTable = staticNgramTable,
                staticNgramProvider = staticNgramProvider
            )
            if (activeStaticTable != null) {
                val contextFix = autoCorrectionFor(
                    word = currentWord,
                    locale = primaryLang,
                    dictionaryStore = dictionaryStore,
                    atSentenceStart = atSentenceStart,
                    secondaryLocales = secondaryLocales,
                    offlinePack = activeOfflinePack,
                    previousWord = prevWord,
                    previousTwoWord = prevTwoWord.takeIf { it.isNotEmpty() },
                    appPackage = appPackage,
                    secondaryOfflinePacks = secondaryOfflinePacks,
                    blockOffensiveWords = blockOffensiveWords,
                    bavarianEnabled = bavarianEnabled,
                    staticNgramTable = activeStaticTable
                )
                if (contextFix != null && contextFix != currentWord &&
                    results.none { it.text.equals(contextFix, ignoreCase = false) }
                ) {
                    results += SuggestionChip(
                        text = contextFix,
                        isCorrection = true,
                        replaceCharCount = currentWord.length
                    )
                }
            }
        }

        // German noun capitalization (stock nouns + morphological suffix nouns like -ung, -heit, -keit, -schaft, -tion)
        if (allowAutoCorrect && !knownByUser && primaryBase == "de" &&
            currentWord.first().isLowerCase() &&
            !LanguageVocabularies.isNeverAutoCapitalizeMidSentence(lower, primaryLang) &&
            (lower in LanguageVocabularies.germanCapitalNouns || LanguageVocabularies.isLikelyGermanNounBySuffix(lower))
        ) {
            val capitalized = currentWord.replaceFirstChar { it.uppercaseChar() }
            if (results.size < candidateLimit && results.none { it.text == capitalized }) {
                results += SuggestionChip(
                    text = capitalized,
                    isCorrection = true,
                    replaceCharCount = currentWord.length
                )
            }
        }

        // Canonical casing from case-preserving offline pack (e.g. DE "fenster" -> "Fenster", EN "monday" -> "Monday").
        // Skip rare untrusted pack-tail entries (< 250) so typos like "musa"/"noe"/"np" are not hijacked
        // by proper-noun casing before TouchModel, SpaceRepair, or fuzzy matching run.
        if (allowAutoCorrect && !knownByUser &&
            results.size < candidateLimit &&
            currentWord.first().isLowerCase() &&
            activeOfflinePack != null &&
            activeOfflinePack.lowerToCanonical.isNotEmpty() &&
            !LanguageVocabularies.isNeverAutoCapitalizeMidSentence(lower, primaryLang) &&
            (primaryIndex.lowerToCanonical.containsKey(lower) || activeOfflinePack.frequencyOf(lower) >= 250)
        ) {
            val packCanonical = activeOfflinePack.canonicalOf(currentWord)
            if (packCanonical != currentWord && results.none { it.text == packCanonical }) {
                results += SuggestionChip(
                    text = packCanonical,
                    isCorrection = true,
                    replaceCharCount = currentWord.length
                )
            }
        }

        if (includeEmoji && results.size < candidateLimit) {
            val learnedEmoji = dictionaryStore?.preferredEmojiFor(lower)
            val emoji = learnedEmoji ?: LanguageVocabularies.emojiTriggers[lower]
            if (emoji != null) {
                results += SuggestionChip(
                    text = emoji,
                    isEmoji = true,
                    replaceCharCount = 0
                )
            }
        }

        fillPrefixAndFuzzyCandidates(
            textBeforeCursor = textBeforeCursor,
            prefixEndIdx = prefixEndIdx,
            lower = lower,
            currentWord = currentWord,
            primaryLang = primaryLang,
            primaryBase = primaryBase,
            primaryIndex = primaryIndex,
            activeOfflinePack = activeOfflinePack,
            activeLangOrder = activeLangOrder,
            atSentenceStart = atSentenceStart,
            prevWord = prevWord,
            prevTwoWord = prevTwoWord,
            dictionaryStore = dictionaryStore,
            bavarianEnabled = bavarianEnabled,
            allowCorrectionHere = allowCorrectionHere,
            knownByUser = knownByUser,
            candidateLimit = candidateLimit,
            results = results,
            appPackage = appPackage,
            staticNgramTable = staticNgramTable,
            liveKeyCenters = liveKeyCenters,
            locale = locale,
            blockOffensiveWords = blockOffensiveWords,
            offlinePack = offlinePack,
            tapSamples = tapSamples,
            personalTouchOffsets = personalTouchOffsets,
            staticNgramProvider = staticNgramProvider,
            trigramTable = trigramTable
        )

        val sanitized = results
            .asSequence()
            .filter { chip ->
                if (chip.isSmartFill || chip.isEmoji || chip.isMath || chip.isOtp || chip.isShortcut) return@filter true
                if (dictionaryStore?.isBlockedWord(chip.text) == true) return@filter false
                if (blockOffensiveWords && LanguageVocabularies.isOffensiveWord(chip.text)) return@filter false
                true
            }
            .map { chip ->
                if (chip.isSmartFill || chip.isEmoji || chip.isMath || chip.isOtp || chip.isShortcut) {
                    chip
                } else {
                    val localized = LanguageVocabularies.applySwissGermanOrthography(chip.text, locale)
                    if (localized != chip.text) {
                        chip.copy(text = localized)
                    } else chip
                }
            }
            .distinctBy { it.text }
            .toList()
        return sanitized.take(candidateLimit)
    }


    internal fun detectSentenceLocale(
        primaryLocale: String,
        secondaryLocales: List<String>,
        prevWord: String = "",
        prevTwoWord: String = "",
        currentWord: String = "",
        dictionaryStore: AdaptiveDictionaryStore? = null
    ): String = detectSentenceLocaleImpl(primaryLocale, secondaryLocales, prevWord, prevTwoWord, currentWord, dictionaryStore)

    internal fun isLikelyValidGermanCompoundOrInflection(
        lower: String,
        primaryIndex: LanguageVocabularies.VocabIndex,
        offlinePack: LoadedDictionaryPack?,
        dictionaryStore: AdaptiveDictionaryStore?
    ): Boolean = isLikelyValidGermanCompoundOrInflectionImpl(lower, primaryIndex, offlinePack, dictionaryStore)

    internal fun findWordSplitCorrection(
        lower: String,
        locale: String,
        primaryIndex: LanguageVocabularies.VocabIndex = LanguageVocabularies.indexFor(locale),
        offlinePack: LoadedDictionaryPack? = null,
        dictionaryStore: AdaptiveDictionaryStore? = null
    ): String? = findWordSplitCorrectionImpl(lower, locale, primaryIndex, offlinePack, dictionaryStore)

    internal fun shouldSkipAutoCorrectToken(word: String, locale: String = ""): Boolean = shouldSkipAutoCorrectTokenImpl(word, locale)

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
    ): String? = autoCorrectionForImpl(word, locale, dictionaryStore, atSentenceStart, secondaryLocales, offlinePack, previousWord, previousTwoWord, appPackage, secondaryOfflinePacks, blockOffensiveWords, liveKeyCenters, bavarianEnabled, staticNgramTable, nextWord, tapSamples, personalTouchOffsets, autoCorrectStrength)

    fun detectGrammarHint(
        textBeforeCursor: String,
        locale: String,
        staticNgramTable: StaticNgramTable? = null
    ): GrammarHint? = detectGrammarHintImpl(textBeforeCursor, locale, staticNgramTable)

    fun extractOtpFromClipboard(clipText: String): String? = extractOtpFromClipboardImpl(clipText)

    fun isAtSentenceStart(textBeforeCursor: String, currentWord: String = extractTrailingWord(textBeforeCursor)): Boolean = isAtSentenceStartImpl(textBeforeCursor, currentWord)

    fun extractTrailingWord(textBeforeCursor: String): String = extractTrailingWordImpl(textBeforeCursor)

    fun extractTrailingToken(textBeforeCursor: String): String = extractTrailingTokenImpl(textBeforeCursor)

    fun extractPreviousWord(textBeforeCursor: String): String = extractPreviousWordImpl(textBeforeCursor)

    fun extractPreviousTwoWords(textBeforeCurrentWord: String): Pair<String, String> = extractPreviousTwoWordsImpl(textBeforeCurrentWord)

    fun normalizeForUmlautMatch(raw: String, baseLocale: String): String = normalizeForUmlautMatchImpl(raw, baseLocale)

    fun weightedKeyboardDistance(
        a: String,
        b: String,
        locale: String = "de",
        maxDistance: Double = Double.MAX_VALUE,
        liveKeyCenters: List<KeyCenter> = emptyList(),
        precomputedCoordTable: FloatArray? = null
    ): Double = weightedKeyboardDistanceImpl(a, b, locale, maxDistance, liveKeyCenters, precomputedCoordTable)

    fun damerauLevenshtein(a: String, b: String): Int = damerauLevenshteinImpl(a, b)

    internal fun prefixNextCharWeights(
        prefix: String,
        locale: String,
        limit: Int = 12
    ): Map<Char, Float> = prefixNextCharWeightsImpl(prefix, locale, limit)
}
