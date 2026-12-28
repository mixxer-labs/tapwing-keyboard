// SPDX-License-Identifier: GPL-3.0-or-later

package com.tapwing.keyboard.dictionary

import com.tapwing.keyboard.data.KeyboardLocales
import kotlin.math.abs
import kotlin.math.min

internal fun CandidateRanker.isAtSentenceStartImpl(textBeforeCursor: String, currentWord: String = extractTrailingWord(textBeforeCursor)): Boolean {
    var i = textBeforeCursor.length - currentWord.length - 1
    var sawWhitespace = false
    while (i >= 0 && textBeforeCursor[i].isWhitespace()) {
        if (textBeforeCursor[i] == '\n' || textBeforeCursor[i] == '\r') return true
        sawWhitespace = true
        i--
    }
    if (i < 0) return true
    val ch = textBeforeCursor[i]
    if (ch != '.' && ch != '!' && ch != '?' && ch != '؟') return false
    if (!sawWhitespace) return false
    if (ch == '.') {
        var tokenStart = i
        while (tokenStart > 0 && !textBeforeCursor[tokenStart - 1].isWhitespace()) {
            tokenStart--
        }
        val token = textBeforeCursor.substring(tokenStart, i + 1).lowercase()
        if (token in sentenceDotAbbreviations || germanOrdinalDotRegex.matches(token)) return false
    }
    return true
}

internal fun CandidateRanker.extractTrailingWordImpl(textBeforeCursor: String): String {
    if (textBeforeCursor.isEmpty()) return ""
    var i = textBeforeCursor.length - 1
    while (i >= 0 && isWordChar(textBeforeCursor[i])) i--
    return if (i < 0) textBeforeCursor else textBeforeCursor.substring(i + 1)
}

internal fun CandidateRanker.extractTrailingTokenImpl(textBeforeCursor: String): String {
    if (textBeforeCursor.isEmpty()) return ""
    var i = textBeforeCursor.length - 1
    while (i >= 0 && !textBeforeCursor[i].isWhitespace()) i--
    return if (i < 0) textBeforeCursor else textBeforeCursor.substring(i + 1)
}

internal fun CandidateRanker.extractPreviousWordImpl(textBeforeCursor: String): String {
    var end = textBeforeCursor.length
    while (end > 0 && textBeforeCursor[end - 1].isWhitespace()) end--
    if (end == 0) return ""
    var start = end - 1
    while (start >= 0 && isWordChar(textBeforeCursor[start])) start--
    return textBeforeCursor.substring(start + 1, end)
}

internal fun CandidateRanker.extractPreviousTwoWordsImpl(textBeforeCurrentWord: String): Pair<String, String> =
    extractPreviousTwoWordsRange(textBeforeCurrentWord, textBeforeCurrentWord.length)

internal fun CandidateRanker.extractPreviousTwoWordsRangeImpl(text: String, endExclusive: Int): Pair<String, String> {
    var i = endExclusive - 1
    var first = ""
    var second = ""
    var found = 0

    while (i >= 0 && found < 2) {
        val ch = text[i]
        if (ch == '\n' || ch == '\r') break
        if ((ch == '.' || ch == '!' || ch == '?' || ch == '؟') && (i + 1 >= endExclusive || text[i + 1].isWhitespace())) {
            break
        }
        if (isWordChar(ch)) {
            val wordEnd = i + 1
            while (i >= 0 && isWordChar(text[i])) i--
            val wordStart = i + 1
            var cleanStart = wordStart
            while (cleanStart < wordEnd && !text[cleanStart].isLetter()) cleanStart++
            if (cleanStart < wordEnd) {
                val w = text.substring(cleanStart, wordEnd)
                if (found == 0) first = w else second = w
                found++
            }
        } else {
            i--
        }
    }
    return first to second
}

internal fun CandidateRanker.extractSessionContextWords(text: String, endExclusive: Int): List<String> {
    if (endExclusive < 8) return emptyList()
    val seen = LinkedHashSet<String>(12)
    var i = endExclusive - 1
    while (i >= 0 && seen.size < 12) {
        if (isWordChar(text[i])) {
            val end = i + 1
            while (i >= 0 && isWordChar(text[i])) i--
            val start = i + 1
            if (end - start >= 4 && text[start].isLetter()) {
                seen += text.substring(start, end)
            }
        } else {
            i--
        }
    }
    return seen.toList()
}

/**
 * Extracts up to the last [maxWords] preceding words ending before [endExclusive] in
 * chronological order (oldest first, immediate previous word last) for contextual reranking.
 * Unlike [extractSessionContextWords], short function words are preserved.
 */
internal fun CandidateRanker.extractPrecedingContextWords(
    text: String,
    endExclusive: Int = text.length,
    maxWords: Int = MAX_RERANK_CONTEXT_WORDS
): List<String> {
    val boundedEnd = endExclusive.coerceIn(0, text.length)
    if (boundedEnd == 0 || maxWords <= 0) return emptyList()
    val reversed = ArrayList<String>(min(maxWords, MAX_RERANK_CONTEXT_WORDS))
    var i = boundedEnd - 1
    while (i >= 0 && reversed.size < maxWords) {
        if (isWordChar(text[i])) {
            val wordEnd = i + 1
            while (i >= 0 && isWordChar(text[i])) i--
            var cleanStart = i + 1
            while (cleanStart < wordEnd && !text[cleanStart].isLetter()) cleanStart++
            var cleanEnd = wordEnd
            while (cleanEnd > cleanStart && !text[cleanEnd - 1].isLetter()) cleanEnd--
            if (cleanStart < cleanEnd) {
                reversed += text.substring(cleanStart, cleanEnd)
            }
        } else {
            i--
        }
    }
    reversed.reverse()
    return reversed
}

internal fun CandidateRanker.isWordChar(ch: Char): Boolean =
    ch.isLetter() || ch == '\'' || ch == '’' || ch == '-'

internal fun CandidateRanker.enforceMidSentenceCasingRule(
    candidate: String,
    locale: String,
    atSentenceStart: Boolean,
    dictionaryStore: AdaptiveDictionaryStore?
): String {
    if (atSentenceStart) {
        return candidate.replaceFirstChar { it.uppercaseChar() }
    }
    if (LanguageVocabularies.isNeverAutoCapitalizeMidSentence(candidate, locale) &&
        dictionaryStore?.canonicalMidSentenceCasingFor(candidate, locale) == null
    ) {
        return candidate.lowercase()
    }
    return candidate
}

internal fun CandidateRanker.adjustCandidateCase(
    typedWord: String,
    candidate: String,
    locale: String,
    atSentenceStart: Boolean,
    dictionaryStore: AdaptiveDictionaryStore?
): String {
    if (typedWord.isEmpty() || candidate.isEmpty()) return candidate
    if (typedWord.first().isUpperCase()) {
        return candidate.replaceFirstChar { it.uppercaseChar() }
    }
    if (!atSentenceStart &&
        LanguageVocabularies.isNeverAutoCapitalizeMidSentence(candidate, locale) &&
        dictionaryStore?.canonicalMidSentenceCasingFor(candidate, locale) == null
    ) {
        return candidate.lowercase()
    }
    return candidate
}

internal fun CandidateRanker.preserveLeadingCase(source: String, target: String): String {
    if (source.isEmpty() || target.isEmpty()) return target
    return if (source.first().isUpperCase()) {
        target.replaceFirstChar { it.uppercaseChar() }
    } else {
        target
    }
}

internal fun CandidateRanker.normalizeForUmlautMatchImpl(raw: String, baseLocale: String): String =
    LanguageVocabularies.foldDiacritics(raw, baseLocale == "de")

internal fun CandidateRanker.keyGridCoordTableImpl(locale: String): FloatArray =
    coordsTableByLanguage.getOrPut(KeyboardLocales.baseLang(locale)) {
        buildKeyGridTable(KeyboardLocales.baseLang(locale))
    }

internal fun CandidateRanker.buildKeyGridTable(baseLang: String): FloatArray {
    val top = when (baseLang) {
        "de" -> "qwertzuiop"
        "fr" -> "azertyuiop"
        "tr" -> "qwertyuıopğü"
        else -> "qwertyuiop"
    }
    val mid = when (baseLang) {
        "fr" -> "qsdfghjklm"
        "es" -> "asdfghjklñ"
        "tr" -> "asdfghjklşi"
        else -> "asdfghjkl"
    }
    val bot = when (baseLang) {
        "de" -> "yxcvbnm"
        "fr" -> "wxcvbn"
        "tr" -> "zxcvbnmöç"
        else -> "zxcvbnm"
    }
    val table = FloatArray(COORD_TABLE_CHARS * 2) { Float.NaN }
    fun put(ch: Char, x: Float, y: Float) {
        val code = ch.code
        if (code in 0 until COORD_TABLE_CHARS) {
            table[code * 2] = x
            table[code * 2 + 1] = y
        }
    }
    fun copyOrPut(ch: Char, ref: Char, fallbackX: Float, fallbackY: Float) {
        val rc = ref.code
        if (rc in 0 until COORD_TABLE_CHARS && !table[rc * 2].isNaN()) {
            put(ch, table[rc * 2], table[rc * 2 + 1])
        } else {
            put(ch, fallbackX, fallbackY)
        }
    }
    fun copyIfMissing(ch: Char, ref: Char) {
        val cc = ch.code
        val rc = ref.code
        if (cc in 0 until COORD_TABLE_CHARS && table[cc * 2].isNaN() &&
            rc in 0 until COORD_TABLE_CHARS && !table[rc * 2].isNaN()
        ) {
            put(ch, table[rc * 2], table[rc * 2 + 1])
        }
    }
    top.forEachIndexed { idx, ch -> put(ch, idx.toFloat(), 0f) }
    mid.forEachIndexed { idx, ch -> put(ch, idx + 0.5f, 1f) }
    bot.forEachIndexed { idx, ch -> put(ch, idx + 1.5f, 2f) }
    copyOrPut('ä', 'a', 0.5f, 1f)
    copyOrPut('ö', 'o', 8f, 0f)
    copyOrPut('ü', 'u', 6f, 0f)
    copyOrPut('ß', 's', 1.5f, 1f)
    for (ch in charArrayOf('à', 'á', 'â', 'ã', 'ą')) copyIfMissing(ch, 'a')
    for (ch in charArrayOf('è', 'é', 'ê', 'ë', 'ę')) copyIfMissing(ch, 'e')
    for (ch in charArrayOf('ì', 'í', 'î', 'ï', 'ı')) copyIfMissing(ch, 'i')
    for (ch in charArrayOf('ò', 'ó', 'ô', 'õ')) copyIfMissing(ch, 'o')
    for (ch in charArrayOf('ù', 'ú', 'û')) copyIfMissing(ch, 'u')
    for (ch in charArrayOf('ç', 'ć')) copyIfMissing(ch, 'c')
    for (ch in charArrayOf('ñ', 'ń')) copyIfMissing(ch, 'n')
    copyIfMissing('ğ', 'g')
    copyIfMissing('ł', 'l')
    for (ch in charArrayOf('ś', 'ş', 'š')) copyIfMissing(ch, 's')
    for (ch in charArrayOf('ź', 'ż')) copyIfMissing(ch, 'z')
    return table
}

internal fun CandidateRanker.isDiacriticEquivalent(ca: Char, cb: Char): Boolean {
    val ac = ca.code
    val bc = cb.code
    if (ac >= COORD_TABLE_CHARS || bc >= COORD_TABLE_CHARS) return false
    return diacriticBaseTable[ac] == diacriticBaseTable[bc]
}

internal fun CandidateRanker.buildLiveKeyCoordTableImpl(liveKeyCenters: List<KeyCenter>): FloatArray {
    val table = FloatArray(COORD_TABLE_CHARS * 2) { Float.NaN }
    val keyW = SwipeGestureDecoder.estimateKeyWidth(liveKeyCenters).coerceAtLeast(20f)
    for (kc in liveKeyCenters) {
        val code = kc.char.lowercaseChar().code
        if (code in 0 until COORD_TABLE_CHARS) {
            table[code * 2] = kc.x / keyW
            table[code * 2 + 1] = kc.y / keyW
        }
    }
    return table
}

internal fun CandidateRanker.weightedKeyboardDistanceImpl(
    a: String,
    b: String,
    locale: String = "de",
    maxDistance: Double = Double.MAX_VALUE,
    liveKeyCenters: List<KeyCenter> = emptyList(),
    precomputedCoordTable: FloatArray? = null
): Double {
    if (a == b) return 0.0
    val n = a.length
    val m = b.length
    if (abs(n - m) > 2) return 99.0
    val table = precomputedCoordTable
        ?: if (liveKeyCenters.size >= 10) buildLiveKeyCoordTable(liveKeyCenters) else keyGridCoordTable(locale)
    val scratch = dpRowScratch.get()
    val prev2: DoubleArray
    val prev1: DoubleArray
    val curr: DoubleArray
    if (scratch != null && m + 1 <= scratch[0].size) {
        prev2 = scratch[0]
        prev1 = scratch[1]
        curr = scratch[2]
    } else {
        prev2 = DoubleArray(m + 1)
        prev1 = DoubleArray(m + 1)
        curr = DoubleArray(m + 1)
    }
    return computeWeightedDistanceDp(a, b, n, m, table, maxDistance, prev2, prev1, curr)
}

internal fun CandidateRanker.computeWeightedDistanceDp(
    a: String,
    b: String,
    n: Int,
    m: Int,
    table: FloatArray,
    maxDistance: Double,
    initPrev2: DoubleArray,
    initPrev1: DoubleArray,
    initCurr: DoubleArray
): Double {
    var prev2 = initPrev2
    var prev1 = initPrev1
    var curr = initCurr
    for (j in 0..m) {
        prev2[j] = 0.0
        prev1[j] = j.toDouble()
    }
    for (i in 1..n) {
        curr[0] = i.toDouble()
        var rowMin = curr[0]
        val ca = a[i - 1]
        val delCost = if (i > 1 && ca == a[i - 2]) 0.42 else 1.0
        val caCode = ca.code
        val ax = if (caCode in 0 until COORD_TABLE_CHARS) table[caCode * 2] else Float.NaN
        val ay = if (!ax.isNaN()) table[caCode * 2 + 1] else Float.NaN
        for (j in 1..m) {
            val cb = b[j - 1]
            val insCost = if (j > 1 && cb == b[j - 2]) 0.55 else 1.0
            val subCost = when {
                ca == cb -> 0.0
                isDiacriticEquivalent(ca, cb) -> 0.25
                else -> {
                    val cbCode = cb.code
                    val bx = if (!ax.isNaN() && cbCode in 0 until COORD_TABLE_CHARS) table[cbCode * 2] else Float.NaN
                    if (!bx.isNaN()) {
                        val dx = ax - bx
                        val dy = ay - table[cbCode * 2 + 1]
                        val distSq = dx * dx + dy * dy
                        when {
                            distSq <= 1.25f -> 0.28 + 0.16 * kotlin.math.sqrt(distSq.toDouble())
                            distSq <= 3.4225f -> 0.38 + 0.20 * kotlin.math.sqrt(distSq.toDouble())
                            else -> 1.15
                        }
                    } else {
                        1.0
                    }
                }
            }
            var best = prev1[j] + delCost
            val ins = curr[j - 1] + insCost
            if (ins < best) best = ins
            val sub = prev1[j - 1] + subCost
            if (sub < best) best = sub
            if (i > 1 && j > 1 && ca == b[j - 2] && a[i - 2] == cb) {
                val trans = prev2[j - 2] + 0.65
                if (trans < best) best = trans
            }
            curr[j] = best
            if (best < rowMin) rowMin = best
        }
        if (rowMin > maxDistance + 0.65) return 99.0
        val tmp = prev2
        prev2 = prev1
        prev1 = curr
        curr = tmp
    }
    return prev1[m]
}

internal fun CandidateRanker.damerauLevenshteinImpl(a: String, b: String): Int {
    if (a == b) return 0
    val n = a.length
    val m = b.length
    if (abs(n - m) > 2) return 99
    var prev2 = IntArray(m + 1)
    var prev1 = IntArray(m + 1) { it }
    var curr = IntArray(m + 1)
    for (i in 1..n) {
        curr[0] = i
        val ca = a[i - 1]
        for (j in 1..m) {
            val cb = b[j - 1]
            val cost = if (ca == cb) 0 else 1
            var best = min(
                min(prev1[j] + 1, curr[j - 1] + 1),
                prev1[j - 1] + cost
            )
            if (i > 1 && j > 1 && ca == b[j - 2] && a[i - 2] == cb) {
                best = min(best, prev2[j - 2] + cost)
            }
            curr[j] = best
        }
        val tmp = prev2
        prev2 = prev1
        prev1 = curr
        curr = tmp
    }
    return prev1[m]
}
