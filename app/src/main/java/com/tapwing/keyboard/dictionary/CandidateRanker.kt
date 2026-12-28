// SPDX-License-Identifier: GPL-3.0-or-later

package com.tapwing.keyboard.dictionary

import com.tapwing.keyboard.data.KeyboardLocales
import java.util.concurrent.ConcurrentHashMap
import kotlin.math.abs
import kotlin.math.min

/**
 * Context-aware locale detection, next-word blending, token scanning, casing rules, and
 * keyboard-proximity distance scoring for [SuggestionEngine] and [AutoCorrectAndGrammarRules].
 */
internal object CandidateRanker {

    internal val sentenceDotAbbreviations = setOf(
        // DE / EN
        "dr.", "prof.", "hr.", "fr.", "mr.", "mrs.", "ms.", "st.", "ca.", "nr.", "tel.", "str.",
        "z.b.", "d.h.", "u.a.", "bzw.", "usw.", "evtl.", "inkl.", "zzgl.", "max.", "min.", "mio.", "mrd.",
        "vgl.", "ggf.", "abb.", "abs.", "bsp.", "bspw.", "bzgl.", "u.u.", "z.t.", "z.z.", "s.",
        "o.ä.", "i.d.r.", "v.a.", "n.chr.", "v.chr.", "a.", "b.", "d.", "h.", "u.", "z.", "o.",
        "e.g.", "i.e.", "etc.", "vs.", "fig.", "no.", "approx.",
        // FR
        "m.", "mme.", "mlle.", "env.", "ex.", "p.",
        // ES
        "sr.", "sra.", "srta.", "ud.", "uds.", "ej.", "pág.", "núm.",
        // IT
        "sig.", "sig.ra", "dott.", "es.", "pag.", "ecc.",
        // PT
        "obs.",
        // NL
        "dhr.", "mevr.", "bijv.", "enz.", "o.a.", "a.u.b.",
        // PL
        "np.", "itp.", "itd.", "tzn.", "tj.", "ok.", "ul.", "mgr.", "godz.",
        // TR
        "vb.", "ör.", "mah.", "cad.", "sok.", "bkz.",
        // RU / UK
        "т.д.", "т.п.", "т.е.", "г.", "ул.", "д.", "руб.", "см.",
        "т.ін.", "вул.", "м.", "грн.",
        // EL
        "π.χ.", "κ.ά.", "κ.λπ.", "δηλ.", "κ."
    )

    internal val germanOrdinalDotRegex = Regex("""^\d{1,3}\.$""")

    /**
     * Returns true when a whitespace-delimited token represents a URL, email, path, numeric value,
     * snake_case identifier, or mixed digit/letter technical token that must not be autocorrected or learned.
     */
    fun isNonWordOrTechnicalToken(rawToken: String): Boolean {
        val token = rawToken.trim().trimEnd(',', ';', '!', '?', ')', ']', '}', '"', '»', '”', '\'')
        if (token.isEmpty()) return false
        if (token.contains("://") || token.startsWith("www.", ignoreCase = true)) return true
        if (token.any { it == '@' || it == '/' || it == '\\' || it == '_' || it == ':' }) return true
        if (token.any { it.isDigit() }) return true
        val dotIdx = token.indexOf('.')
        if (dotIdx > 0 && dotIdx < token.lastIndex) return true
        return false
    }

    fun shouldSkipTrailingToken(textBeforeCursor: String): Boolean {
        val token = extractTrailingToken(textBeforeCursor)
        return isNonWordOrTechnicalToken(token)
    }

    internal const val COORD_TABLE_CHARS = 384
    internal val coordsTableByLanguage = ConcurrentHashMap<String, FloatArray>()
    internal val diacriticBaseTable: CharArray = CharArray(COORD_TABLE_CHARS) { code ->
        LanguageVocabularies.foldCharBase(code.toChar())
    }
    internal val dpRowScratch = object : ThreadLocal<Array<DoubleArray>>() {
        override fun initialValue(): Array<DoubleArray> = Array(3) { DoubleArray(64) }
    }

    fun detectSentenceLocale(
        primaryLocale: String,
        secondaryLocales: List<String>,
        prevWord: String = "",
        prevTwoWord: String = "",
        currentWord: String = "",
        dictionaryStore: AdaptiveDictionaryStore? = null
    ): String = resolveActiveLocaleOrder(
        primaryLocale = primaryLocale,
        secondaryLocales = secondaryLocales,
        prevWord = prevWord,
        prevTwoWord = prevTwoWord,
        currentWord = currentWord,
        dictionaryStore = dictionaryStore
    ).first()

    fun resolveActiveLocaleOrder(
        primaryLocale: String,
        secondaryLocales: List<String>,
        prevWord: String,
        prevTwoWord: String,
        currentWord: String = "",
        dictionaryStore: AdaptiveDictionaryStore? = null
    ): List<String> {
        if (secondaryLocales.isEmpty()) return listOf(primaryLocale)
        val primaryBase = KeyboardLocales.baseLang(primaryLocale)
        val filteredSecondary = secondaryLocales.filter { KeyboardLocales.baseLang(it) != primaryBase }
        if (filteredSecondary.isEmpty()) return listOf(primaryLocale)
        if (prevWord.isEmpty() && currentWord.length < 3) return listOf(primaryLocale) + filteredSecondary

        val p1 = prevWord.lowercase()
        val p1Base = p1.substringBefore('\'').substringBefore('’')
        val p2 = prevTwoWord.lowercase()
        val p2Base = p2.substringBefore('\'').substringBefore('’')
        val cur = currentWord.lowercase()

        fun scoreForLocale(loc: String, isSecondary: Boolean): Int {
            val base = KeyboardLocales.baseLang(loc)
            val idx = LanguageVocabularies.indexFor(loc)
            var score = 0
            if (p1.isNotEmpty()) {
                if (idx.lowerToCanonical.containsKey(p1) || (p1Base != p1 && idx.lowerToCanonical.containsKey(p1Base))) {
                    score += 2
                }
                if (dictionaryStore?.dominantLanguageFor(p1) == base) {
                    score += 1
                }
            }
            if (p2.isNotEmpty()) {
                if (idx.lowerToCanonical.containsKey(p2) || (p2Base != p2 && idx.lowerToCanonical.containsKey(p2Base))) {
                    score += 2
                }
                if (dictionaryStore?.dominantLanguageFor(p2) == base) {
                    score += 1
                }
            }
            if (p1.isNotEmpty() && p2.isNotEmpty() && LanguageVocabularies.hasPhraseNextWords(loc, p1, p2)) {
                score += 4
            } else if (p1.isNotEmpty() && LanguageVocabularies.commonNextWords(loc, p1, p2).isNotEmpty()) {
                score += 2
            }
            if (cur.length >= 3) {
                if (idx.lowerToCanonical.containsKey(cur)) {
                    score += 2
                } else if (p1.isEmpty() && idx.prefixMatches(cur, limit = 1).isNotEmpty()) {
                    score += 1
                }
                if (dictionaryStore?.dominantLanguageFor(cur) == base) {
                    score += 1
                }
            }
            return score
        }

        val primaryScore = scoreForLocale(primaryLocale, isSecondary = false)
        var bestSec: String? = null
        var bestSecScore = primaryScore
        for (sec in filteredSecondary) {
            val secScore = scoreForLocale(sec, isSecondary = true)
            if (secScore > bestSecScore) {
                bestSecScore = secScore
                bestSec = sec
            }
        }
        return if (bestSec != null) {
            listOf(bestSec, primaryLocale) + filteredSecondary.filter { it != bestSec }
        } else {
            listOf(primaryLocale) + filteredSecondary
        }
    }

    internal const val PERSONAL_PRIORITY_COUNT_THRESHOLD = 2
    internal const val LEARNED_SCORE_WEIGHT = 1.4
    internal const val HANDWRITTEN_CONTEXT_WEIGHT = 0.14
    internal const val CONFIRMED_PERSONAL_TIER = 2.0
    internal const val STATIC_BIGRAM_TIER = 1.0
    internal const val STATIC_BIGRAM_WEIGHT = 0.28
    internal const val TENTATIVE_PERSONAL_WEIGHT = 0.08
    // Strictly below 1/255 * STATIC_BIGRAM_WEIGHT (~0.001098) even combined (0.0007),
    // so tie-breakers never invert two static bigrams with different quantized scores.
    internal const val STATIC_TENTATIVE_TIE_BREAK_WEIGHT = 0.0005
    internal const val STATIC_CONTEXT_TIE_BREAK_WEIGHT = 0.0002

    // Bigram-assisted autocorrect tie-breaking and real-word confusion thresholds (#303).
    // Matches AutoCorrectAndGrammarRules' existing 0.22 context discount scale.
    internal const val BIGRAM_AUTOCORRECT_MAX_BONUS = 0.22
    internal const val BIGRAM_REAL_WORD_MIN_WIN_SCORE = 35
    internal const val BIGRAM_REAL_WORD_MIN_MARGIN = 25
    internal const val BIGRAM_REAL_WORD_MIN_RATIO = 2.0

    internal const val MAX_RERANK_CONTEXT_WORDS = 32

    internal val REAL_WORD_CONFUSION_PARTNERS: Map<String, Map<String, String>> = mapOf(
        "de" to mapOf(
            "das" to "dass",
            "dass" to "das",
            "seid" to "seit",
            "seit" to "seid"
        ),
        "en" to mapOf(
            "their" to "there",
            "there" to "their",
            "its" to "it's",
            "it's" to "its"
        )
    )

    /**
     * Returns the canonical real-word confusion partner for [word] in [locale]
     * (`das`/`dass`, `seid`/`seit`, `their`/`there`, `its`/`it's`), or `null` if [word]
     * is not part of a tracked pair.
     */
    internal fun realWordConfusionPartner(word: String, locale: String): String? {
        val baseLang = KeyboardLocales.baseLang(locale)
        val normalized = StaticNgramStore.normalizeKey(word, baseLang)
        return REAL_WORD_CONFUSION_PARTNERS[baseLang]?.get(normalized)
    }

    /**
     * Returns a normalized autocorrect tie-breaking bonus in `0.0..0.22` derived from
     * [staticNgramTable] for `(previousWord, candidate)`. Always returns `0.0` when the
     * table is absent/empty, [previousWord] is blank, or the bigram is unknown.
     */
    internal fun bigramContextBonus(
        previousWord: String?,
        candidate: String,
        staticNgramTable: StaticNgramTable?
    ): Double {
        if (staticNgramTable == null || staticNgramTable.isEmpty) return 0.0
        val prev = previousWord?.trim().orEmpty()
        if (prev.isEmpty() || candidate.isBlank()) return 0.0
        val rawScore = staticNgramTable.bigramScore(prev, candidate)
        if (rawScore <= 0) return 0.0
        val clamped = rawScore.coerceIn(StaticNgramStore.MIN_SCORE, StaticNgramStore.MAX_SCORE)
        return (clamped.toDouble() / StaticNgramStore.MAX_SCORE) * BIGRAM_AUTOCORRECT_MAX_BONUS
    }

    /**
     * Uses read-only bigram evidence from [staticNgramTable] to decide whether a real-word
     * confusion token ([word]) should be replaced with its partner (`das`/`dass`, `seid`/`seit`,
     * `their`/`there`, `its`/`it's`).
     *
     * Returns `null` whenever context is absent, the table is missing/empty, or the evidence
     * does not decisively favor the partner over the typed word.
     */
    internal fun resolveRealWordConfusion(
        word: String,
        locale: String,
        staticNgramTable: StaticNgramTable?,
        previousWord: String? = null,
        nextWord: String? = null,
        minWinScore: Int = BIGRAM_REAL_WORD_MIN_WIN_SCORE,
        minMargin: Int = BIGRAM_REAL_WORD_MIN_MARGIN,
        minRatio: Double = BIGRAM_REAL_WORD_MIN_RATIO
    ): String? {
        if (staticNgramTable == null || staticNgramTable.isEmpty) return null
        val baseLang = KeyboardLocales.baseLang(locale)
        val typedKey = StaticNgramStore.normalizeKey(word, baseLang)
        val partner = REAL_WORD_CONFUSION_PARTNERS[baseLang]?.get(typedKey) ?: return null

        val prevKey = previousWord
            ?.let { StaticNgramStore.normalizeKey(it, baseLang) }
            ?.takeIf { it.isNotEmpty() }
        val nextKey = nextWord
            ?.let { StaticNgramStore.normalizeKey(it, baseLang) }
            ?.takeIf { it.isNotEmpty() }
        if (prevKey == null && nextKey == null) return null

        val typedLeft = if (prevKey != null) staticNgramTable.bigramScore(prevKey, typedKey) else 0
        val partnerLeft = if (prevKey != null) staticNgramTable.bigramScore(prevKey, partner) else 0
        val typedRight = if (nextKey != null) staticNgramTable.bigramScore(typedKey, nextKey) else 0
        val partnerRight = if (nextKey != null) staticNgramTable.bigramScore(partner, nextKey) else 0

        // Avoid flipping German "das" -> "dass" solely on right-side pronoun frequency when
        // left context is absent (e.g., relative clause after a noun or sentence start).
        if (baseLang == "de" && typedKey == "das" && partner == "dass" &&
            prevKey == null && typedRight > 0
        ) {
            return null
        }

        val typedTotal = typedLeft + typedRight
        val partnerTotal = partnerLeft + partnerRight
        if (partnerTotal < minWinScore) return null
        if (partnerTotal - typedTotal < minMargin) return null
        if (typedTotal > 0 && partnerTotal.toDouble() < typedTotal.toDouble() * minRatio) return null
        return partner
    }

    /**
     * Blends personal learned next-word scores from [AdaptiveDictionaryStore], quantized static
     * bigram scores (`1..255`) from [StaticNgramTable], and handwritten contextual fallbacks.
     *
     * Priority rules (#302):
     * - Confirmed personal history (count >= [PERSONAL_PRIORITY_COUNT_THRESHOLD] in
     *   [personalCounts], or key present in [confirmedPersonalKeys]) deterministically ranks
     *   above static bigrams and handwritten fallbacks.
     * - Tentative personal observations (count < [PERSONAL_PRIORITY_COUNT_THRESHOLD]) never
     *   override static bigrams; they act only as tie-breakers for equal static scores and fill
     *   remaining slots below static bigrams.
     * - Calling with default empty [staticBigrams], empty [personalCounts], and null
     *   [confirmedPersonalKeys] preserves the original blending behavior.
     */
    fun blendNextWordCandidates(
        learnedScored: List<Pair<String, Double>>,
        contextual: List<String>,
        staticBigrams: List<BigramScore> = emptyList(),
        personalCounts: Map<String, Int> = emptyMap(),
        confirmedPersonalKeys: Set<String>? = null
    ): List<String> {
        if (staticBigrams.isEmpty() && personalCounts.isEmpty() && confirmedPersonalKeys == null) {
            if (learnedScored.isEmpty()) {
                return contextual
            }
            if (contextual.isEmpty()) {
                return learnedScored.map { it.first }
            }
            val combined = linkedMapOf<String, Double>()
            val forms = linkedMapOf<String, String>()
            for ((word, score) in learnedScored) {
                val k = word.lowercase()
                forms.putIfAbsent(k, word)
                combined[k] = (combined[k] ?: 0.0) + score * LEARNED_SCORE_WEIGHT
            }
            contextual.forEachIndexed { idx, word ->
                val k = word.lowercase()
                forms.putIfAbsent(k, word)
                val backoffScore = HANDWRITTEN_CONTEXT_WEIGHT / (idx + 1)
                combined[k] = (combined[k] ?: 0.0) + backoffScore
            }
            return combined.entries
                .sortedByDescending { it.value }
                .map { forms.getValue(it.key) }
        }

        val forms = linkedMapOf<String, String>()
        val learnedByKey = linkedMapOf<String, Double>()
        for ((word, score) in learnedScored) {
            val k = word.lowercase()
            forms.putIfAbsent(k, word)
            learnedByKey[k] = (learnedByKey[k] ?: 0.0) + score
        }

        val staticByKey = linkedMapOf<String, Int>()
        for (entry in staticBigrams) {
            if (entry.score <= 0) continue
            val k = entry.nextWord.lowercase()
            forms.putIfAbsent(k, entry.nextWord)
            val clamped = entry.score.coerceIn(StaticNgramStore.MIN_SCORE, StaticNgramStore.MAX_SCORE)
            val existing = staticByKey[k]
            if (existing == null || clamped > existing) {
                staticByKey[k] = clamped
            }
        }

        val contextRankByKey = linkedMapOf<String, Int>()
        contextual.forEachIndexed { idx, word ->
            val k = word.lowercase()
            forms.putIfAbsent(k, word)
            contextRankByKey.putIfAbsent(k, idx)
        }

        if (forms.isEmpty()) return emptyList()

        val normalizedCounts = HashMap<String, Int>(personalCounts.size)
        for ((word, count) in personalCounts) {
            normalizedCounts[word.lowercase()] = count
        }
        val normalizedConfirmed = confirmedPersonalKeys?.mapTo(HashSet(confirmedPersonalKeys.size)) { it.lowercase() }

        fun isConfirmedPersonal(key: String): Boolean {
            val explicitCount = normalizedCounts[key]
            if (explicitCount != null) {
                return explicitCount >= PERSONAL_PRIORITY_COUNT_THRESHOLD
            }
            if (normalizedConfirmed != null) {
                return key in normalizedConfirmed
            }
            return true
        }

        val combined = linkedMapOf<String, Double>()
        for (k in forms.keys) {
            val learnedScore = learnedByKey[k]
            val staticScore = staticByKey[k]
            val contextIdx = contextRankByKey[k]
            val staticNorm = if (staticScore != null) {
                staticScore.toDouble() / StaticNgramStore.MAX_SCORE
            } else {
                0.0
            }

            combined[k] = when {
                learnedScore != null && isConfirmedPersonal(k) -> {
                    val contextBonus = if (contextIdx != null) HANDWRITTEN_CONTEXT_WEIGHT / (contextIdx + 1) else 0.0
                    CONFIRMED_PERSONAL_TIER +
                        learnedScore * LEARNED_SCORE_WEIGHT +
                        staticNorm * STATIC_BIGRAM_WEIGHT +
                        contextBonus
                }
                staticScore != null -> {
                    val tentativeTieBreak = (learnedScore ?: 0.0).coerceIn(0.0, 1.0) * STATIC_TENTATIVE_TIE_BREAK_WEIGHT
                    val contextTieBreak = if (contextIdx != null) {
                        STATIC_CONTEXT_TIE_BREAK_WEIGHT / (contextIdx + 1)
                    } else {
                        0.0
                    }
                    STATIC_BIGRAM_TIER +
                        staticNorm * STATIC_BIGRAM_WEIGHT +
                        tentativeTieBreak +
                        contextTieBreak
                }
                else -> {
                    val tentativeScore = (learnedScore ?: 0.0).coerceIn(0.0, 1.0) * TENTATIVE_PERSONAL_WEIGHT
                    val contextScore = if (contextIdx != null) {
                        HANDWRITTEN_CONTEXT_WEIGHT / (contextIdx + 1)
                    } else {
                        0.0
                    }
                    tentativeScore + contextScore
                }
            }
        }

        return combined.entries
            .sortedWith(
                compareByDescending<Map.Entry<String, Double>> { it.value }
                    .thenBy { it.key }
            )
            .map { forms.getValue(it.key) }
    }

    fun isAtSentenceStart(textBeforeCursor: String, currentWord: String = extractTrailingWord(textBeforeCursor)) : Boolean = isAtSentenceStartImpl(textBeforeCursor, currentWord)

    fun extractTrailingWord(textBeforeCursor: String) : String = extractTrailingWordImpl(textBeforeCursor)

    fun extractTrailingToken(textBeforeCursor: String) : String = extractTrailingTokenImpl(textBeforeCursor)

    fun extractPreviousWord(textBeforeCursor: String) : String = extractPreviousWordImpl(textBeforeCursor)

    fun extractPreviousTwoWords(textBeforeCurrentWord: String) : Pair<String, String> = extractPreviousTwoWordsImpl(textBeforeCurrentWord)

    fun extractPreviousTwoWordsRange(text: String, endExclusive: Int) : Pair<String, String> = extractPreviousTwoWordsRangeImpl(text, endExclusive)

    fun normalizeForUmlautMatch(raw: String, baseLocale: String) : String = normalizeForUmlautMatchImpl(raw, baseLocale)

    fun keyGridCoordTable(locale: String) : FloatArray = keyGridCoordTableImpl(locale)

    fun buildLiveKeyCoordTable(liveKeyCenters: List<KeyCenter>) : FloatArray = buildLiveKeyCoordTableImpl(liveKeyCenters)

    fun weightedKeyboardDistance(
    a: String,
    b: String,
    locale: String = "de",
    maxDistance: Double = Double.MAX_VALUE,
    liveKeyCenters: List<KeyCenter> = emptyList(),
    precomputedCoordTable: FloatArray? = null
) : Double = weightedKeyboardDistanceImpl(a, b, locale, maxDistance, liveKeyCenters, precomputedCoordTable)

    fun damerauLevenshtein(a: String, b: String) : Int = damerauLevenshteinImpl(a, b)
}
