// SPDX-License-Identifier: GPL-3.0-or-later

package com.tapwing.keyboard.dictionary

import com.tapwing.keyboard.data.KeyboardLocales

internal fun AutoCorrectAndGrammarRules.isLikelyValidGermanCompoundOrInflectionImpl(
    lower: String,
    primaryIndex: LanguageVocabularies.VocabIndex,
    offlinePack: LoadedDictionaryPack?,
    dictionaryStore: AdaptiveDictionaryStore?
): Boolean {
    if (lower.length < 6) return false
    fun isKnownStem(stem: String): Boolean {
        if (stem.length < 3) return false
        return primaryIndex.lowerToCanonical.containsKey(stem) ||
            offlinePack?.contains(stem) == true ||
            dictionaryStore?.isKnownWord(stem) == true
    }

    fun isFrequentStem(stem: String): Boolean {
        if (stem.length < 3) return false
        return primaryIndex.lowerToCanonical.containsKey(stem) ||
            (offlinePack?.frequencyOf(stem) ?: 0) >= 250 ||
            dictionaryStore?.isKnownWord(stem) == true
    }

    val suffixes = arrayOf(
        "ungen", "heiten", "keiten", "schaften", "lichen", "licher", "liches",
        "baren", "barer", "bares", "eten", "eren", "eres", "erem", "enen",
        "ung", "heit", "keit", "schaft", "lich", "bar", "sam", "ete", "tet",
        "ten", "ern", "ers", "te", "en", "er", "es", "em"
    )
    for (suffix in suffixes) {
        if (lower.endsWith(suffix) && lower.length - suffix.length >= 4) {
            val stem = lower.substring(0, lower.length - suffix.length)
            if (isKnownStem(stem) || isKnownStem("${stem}e") || isKnownStem("${stem}en")) {
                return true
            }
        }
    }

    if (lower.length < 7) return false
    val maxSplit = lower.length - 3
    for (i in 3..maxSplit) {
        val left = lower.substring(0, i)
        val right = lower.substring(i)
        if (left in GERMAN_NON_COMPOUND_STARTS) continue
        if (right in LanguageVocabularies.germanNeverAutoCapMidSentence) continue
        val leftValid = isKnownStem(left) || hasKnownFugenStem(left, ::isKnownStem)
        if (!leftValid) continue
        if (isKnownStem(right)) {
            val rightIsNoun = primaryIndex.lowerToCanonical[right]?.firstOrNull()?.isUpperCase() == true ||
                right in LanguageVocabularies.germanCapitalNouns
            if (rightIsNoun || (left !in LanguageVocabularies.germanNeverAutoCapMidSentence && right.length >= 4)) {
                return true
            }
        }
        // Support 3-part German compounds (e.g. "sprach" + "modell" + "datei", "kunden" + "service" + "team")
        // while requiring frequent non-function-word parts and a noun tail so missed spaces/typos are not masked.
        if (lower.length >= 13 && right.length >= 7 &&
            left !in LanguageVocabularies.germanNeverAutoCapMidSentence &&
            (isFrequentStem(left) || hasKnownFugenStem(left, ::isFrequentStem))
        ) {
            for (j in 3..(right.length - 3)) {
                val mid = right.substring(0, j)
                val tail = right.substring(j)
                if (mid in LanguageVocabularies.germanNeverAutoCapMidSentence ||
                    tail in LanguageVocabularies.germanNeverAutoCapMidSentence
                ) continue
                val tailIsNoun = primaryIndex.lowerToCanonical[tail]?.firstOrNull()?.isUpperCase() == true ||
                    tail in LanguageVocabularies.germanCapitalNouns ||
                    offlinePack?.canonicalOf(tail)?.firstOrNull()?.isUpperCase() == true
                if (!tailIsNoun) continue
                val midValid = isFrequentStem(mid) || hasKnownFugenStem(mid, ::isFrequentStem)
                if (midValid && isFrequentStem(tail)) return true
            }
        }
    }
    return false
}

private fun hasKnownFugenStem(part: String, isKnownStem: (String) -> Boolean): Boolean {
    for (fuge in arrayOf("s", "n", "en", "es", "er")) {
        if (part.endsWith(fuge) && part.length - fuge.length >= 3) {
            val base = part.substring(0, part.length - fuge.length)
            if (base in AutoCorrectAndGrammarRules.GERMAN_NON_COMPOUND_STARTS ||
                base in LanguageVocabularies.germanNeverAutoCapMidSentence
            ) continue
            if (isKnownStem(base)) return true
        }
    }
    return false
}

/**
 * Language-aware compound/inflection guard (Issue #243): Dutch compounds
 * and Turkish agglutinative suffix chains are treated like German
 * compounds, so valid long words are never split or autocorrected away.
 * Conservative: a stem must be a known word (stock index, offline pack
 * or learned dictionary) and the suffix must be a productive one.
 */
internal fun AutoCorrectAndGrammarRules.isLikelyValidCompoundOrInflectionImpl(
    lower: String,
    locale: String,
    primaryIndex: LanguageVocabularies.VocabIndex,
    offlinePack: LoadedDictionaryPack? = null,
    dictionaryStore: AdaptiveDictionaryStore? = null
): Boolean {
    return when (KeyboardLocales.baseLang(locale)) {
        "de" -> isLikelyValidGermanCompoundOrInflection(lower, primaryIndex, offlinePack, dictionaryStore)
        "nl" -> isLikelyValidDutchCompound(lower, primaryIndex, offlinePack, dictionaryStore)
        "tr" -> isLikelyValidTurkishInflection(lower, primaryIndex, offlinePack, dictionaryStore)
        "sv", "no", "nb", "nn", "da" -> isLikelyValidScandinavianCompound(
            lower, KeyboardLocales.baseLang(locale), primaryIndex, offlinePack, dictionaryStore
        )
        "fi" -> isLikelyValidFinnishInflection(lower, primaryIndex, offlinePack, dictionaryStore)
        else -> false
    }
}

internal fun AutoCorrectAndGrammarRules.isKnownStem(
    stem: String,
    primaryIndex: LanguageVocabularies.VocabIndex,
    offlinePack: LoadedDictionaryPack?,
    dictionaryStore: AdaptiveDictionaryStore?
): Boolean = stem.length >= 3 && (
    primaryIndex.lowerToCanonical.containsKey(stem) ||
        offlinePack?.contains(stem) == true ||
        dictionaryStore?.isKnownWord(stem) == true
)

internal fun AutoCorrectAndGrammarRules.isLikelyValidDutchCompound(
    lower: String,
    primaryIndex: LanguageVocabularies.VocabIndex,
    offlinePack: LoadedDictionaryPack?,
    dictionaryStore: AdaptiveDictionaryStore?
): Boolean {
    if (lower.length < 7) return false
    val suffixes = arrayOf(
        "ingen", "heden", "heden", "ingen", "lich", "baar", "zaam", "ig", "ing",
        "heid", "en", "er", "es", "te", "t"
    )
    for (suffix in suffixes) {
        if (lower.endsWith(suffix) && lower.length - suffix.length >= 4 &&
            isKnownStem(lower.substring(0, lower.length - suffix.length), primaryIndex, offlinePack, dictionaryStore)
        ) {
            return true
        }
    }
    // Compound of two known words, with an optional Dutch linking
    // element (fiets + en + drager, huis + s + tuin).
    for (i in 3..lower.length - 3) {
        if (isKnownStem(lower.substring(0, i), primaryIndex, offlinePack, dictionaryStore) &&
            isKnownStem(lower.substring(i), primaryIndex, offlinePack, dictionaryStore)
        ) {
            return true
        }
        for (linker in arrayOf("en", "e", "s")) {
            val rest = lower.substring(i)
            if (rest.startsWith(linker) && rest.length - linker.length >= 3 &&
                isKnownStem(rest.substring(linker.length), primaryIndex, offlinePack, dictionaryStore)
            ) {
                return true
            }
        }
    }
    return false
}

/**
 * Swedish / Norwegian / Danish compounds (Issue #311): two known words,
 * optionally joined by a linking element (s, e, a/u/o), or a known stem
 * plus a productive inflection suffix. Locale-specific, no global list.
 */
internal fun AutoCorrectAndGrammarRules.isLikelyValidScandinavianCompound(
    lower: String,
    baseLang: String,
    primaryIndex: LanguageVocabularies.VocabIndex,
    offlinePack: LoadedDictionaryPack?,
    dictionaryStore: AdaptiveDictionaryStore?
): Boolean {
    if (lower.length < 7) return false
    val suffixes = when (baseLang) {
        "sv" -> arrayOf("arna", "erna", "orna", "ande", "ning", "het", "are", "ar", "er", "or", "en", "et", "na", "de", "te")
        "da" -> arrayOf("erne", "ende", "ning", "hed", "ere", "er", "en", "et", "ne", "de", "te")
        else -> arrayOf("ene", "ende", "ning", "het", "ere", "er", "en", "et", "ne", "de", "te")
    }
    for (suffix in suffixes) {
        if (lower.endsWith(suffix) && lower.length - suffix.length >= 4 &&
            isKnownStem(lower.substring(0, lower.length - suffix.length), primaryIndex, offlinePack, dictionaryStore)
        ) {
            return true
        }
    }
    val linkers = arrayOf("", "s", "e", "a", "u", "o")
    for (i in 3..lower.length - 3) {
        val right = lower.substring(i)
        if (!isKnownStem(right, primaryIndex, offlinePack, dictionaryStore)) continue
        val left = lower.substring(0, i)
        for (linker in linkers) {
            if (left.endsWith(linker) && left.length - linker.length >= 3 &&
                isKnownStem(left.substring(0, left.length - linker.length), primaryIndex, offlinePack, dictionaryStore)
            ) {
                return true
            }
        }
    }
    return false
}

/**
 * Finnish case/possessive suffix chains (Issue #311): strip up to two
 * productive suffixes and require a known remaining stem.
 */
internal fun AutoCorrectAndGrammarRules.isLikelyValidFinnishInflection(
    lower: String,
    primaryIndex: LanguageVocabularies.VocabIndex,
    offlinePack: LoadedDictionaryPack?,
    dictionaryStore: AdaptiveDictionaryStore?
): Boolean {
    if (lower.length < 6) return false
    val suffixes = arrayOf(
        "ssa", "ssä", "sta", "stä", "lla", "llä", "lta", "ltä", "lle", "ksi",
        "nsa", "nsä", "mme", "nne", "ineen", "iden", "itä", "ita", "illa", "illä",
        "ien", "jen", "den", "ten", "na", "nä", "an", "än", "en", "in", "ia", "iä",
        "a", "ä", "n", "t", "s"
    ).sortedByDescending { it.length }
    var remainder = lower
    repeat(2) {
        val stripped = suffixes.firstOrNull { suffix ->
            remainder.endsWith(suffix) && remainder.length - suffix.length >= 3
        }
        if (stripped != null) {
            remainder = remainder.substring(0, remainder.length - stripped.length)
            if (isKnownStem(remainder, primaryIndex, offlinePack, dictionaryStore)) return true
        }
    }
    // Finnish compounds are plain concatenations of known words.
    for (i in 3..lower.length - 3) {
        if (isKnownStem(lower.substring(0, i), primaryIndex, offlinePack, dictionaryStore) &&
            isKnownStem(lower.substring(i), primaryIndex, offlinePack, dictionaryStore)
        ) {
            return true
        }
    }
    return false
}

internal fun AutoCorrectAndGrammarRules.isLikelyValidTurkishInflection(
    lower: String,
    primaryIndex: LanguageVocabularies.VocabIndex,
    offlinePack: LoadedDictionaryPack?,
    dictionaryStore: AdaptiveDictionaryStore?
): Boolean {
    if (lower.length < 6) return false
    // Turkish stems can be 2 letters ("ev", "su"), so use a local check
    // instead of the >= 3 stem rule.
    fun knownStem(stem: String): Boolean = stem.length >= 2 && (
        primaryIndex.lowerToCanonical.containsKey(stem) ||
            offlinePack?.contains(stem) == true ||
            dictionaryStore?.isKnownWord(stem) == true
    )
    val suffixes = arrayOf(
        "lar", "ler", "lara", "lere", "lari", "leri", "lardan", "lerden",
        "imiz", "ımız", "umuz", "ümüz", "iniz", "ınız", "unuz", "ünüz",
        "lik", "lık", "luk", "lük", "cilik", "cılık", "culuk", "cülük",
        "daki", "deki", "dan", "den", "da", "de",
        "in", "ın", "un", "ün", "im", "ım", "um", "üm",
        "ya", "ye", "na", "ne"
    )
    // Turkish words stack suffixes (ev + imiz + de), so strip up to two
    // productive suffixes before testing the remaining stem.
    var remainder = lower
    repeat(2) {
        val stripped = suffixes.firstOrNull { suffix ->
            remainder.endsWith(suffix) && remainder.length - suffix.length >= 2
        } ?: return false
        remainder = remainder.substring(0, remainder.length - stripped.length)
        if (knownStem(remainder)) return true
    }
    return knownStem(remainder)
}

internal fun AutoCorrectAndGrammarRules.findWordSplitCorrectionImpl(
    lower: String,
    locale: String,
    primaryIndex: LanguageVocabularies.VocabIndex = LanguageVocabularies.indexFor(locale),
    offlinePack: LoadedDictionaryPack? = null,
    dictionaryStore: AdaptiveDictionaryStore? = null,
    staticNgramTable: StaticNgramTable? = null
): String? = SpaceRepair.findSplitOrMissedSpacebar(
    word = lower,
    locale = locale,
    primaryIndex = primaryIndex,
    offlinePack = offlinePack,
    dictionaryStore = dictionaryStore,
    staticNgramTable = staticNgramTable
)?.replacement

internal fun AutoCorrectAndGrammarRules.collapseRepeatedLetters(s: String): String {
    if (s.length < 3) return s
    var hasTriple = false
    for (i in 2 until s.length) {
        if (s[i] == s[i - 1] && s[i] == s[i - 2]) {
            hasTriple = true
            break
        }
    }
    if (!hasTriple) return s
    val sb = StringBuilder(s.length)
    var run = 1
    sb.append(s[0])
    for (i in 1 until s.length) {
        if (s[i] == s[i - 1]) {
            run++
            if (run <= 2) sb.append(s[i])
        } else {
            run = 1
            sb.append(s[i])
        }
    }
    return sb.toString()
}

/**
 * O(1)-hash neighbor lookup replacing the former linear scan over
 * `primaryIndex.words` for words up to 6 characters (Issue #300).
 * Generates every 1-edit neighbor (deletion, substitution, insertion,
 * transposition) and every 2-deletion variant of [lower] and resolves
 * each through `lowerToCanonical` / `symSpell1Deletes` hash lookups,
 * so cost is O(alphabet * length) instead of O(vocabulary size).
 * Downstream scoring in [autoCorrectionFor] still decides the winner,
 * so this only proposes candidates, it never accepts one directly.
 */
internal fun AutoCorrectAndGrammarRules.primaryIndexNeighborCandidatesImpl(
    lower: String,
    primaryIndex: LanguageVocabularies.VocabIndex
): Set<String> {
    if (lower.length < 2) return emptySet()
    val out = LinkedHashSet<String>(64)
    fun addLookup(key: String) {
        primaryIndex.lowerToCanonical[key]?.let { out += it }
    }
    fun addDeleteBucket(key: String) {
        primaryIndex.symSpell1Deletes[key]?.let { out.addAll(it) }
    }
    // 1-deletions (also covers pure deletions from the typed word).
    for (i in lower.indices) {
        addLookup(lower.removeRange(i, i + 1))
    }
    // Transpositions of adjacent characters.
    for (i in 0 until lower.length - 1) {
        val chars = lower.toCharArray()
        val tmp = chars[i]
        chars[i] = chars[i + 1]
        chars[i + 1] = tmp
        addLookup(String(chars))
    }
    // Substitutions and insertions over the supported-locale alphabet.
    for (pos in lower.indices) {
        for (ch in NEIGHBOR_ALPHABET) {
            if (ch != lower[pos]) {
                addLookup(lower.replaceRange(pos, pos + 1, ch.toString()))
            }
        }
    }
    for (pos in 0..lower.length) {
        for (ch in NEIGHBOR_ALPHABET) {
            addLookup(lower.substring(0, pos) + ch + lower.substring(pos))
        }
    }
    // 2-deletions: exact lookups plus SymSpell 1-delete buckets, so
    // two-edit neighbors (e.g. two substitutions sharing a delete key)
    // are proposed without scanning the vocabulary.
    for (i in lower.indices) {
        for (j in i + 1 until lower.length) {
            val twoDeleted = lower.removeRange(i, i + 1).removeRange(j - 1, j)
            addLookup(twoDeleted)
            addDeleteBucket(twoDeleted)
        }
    }
    return out
}
