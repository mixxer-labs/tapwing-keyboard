// SPDX-License-Identifier: GPL-3.0-or-later

package com.tapwing.keyboard.dictionary

import android.content.Context
import com.tapwing.keyboard.data.KeyboardLocales
import java.io.BufferedReader
import java.io.IOException
import java.io.InputStream
import java.io.InputStreamReader
import java.util.zip.GZIPInputStream

/**
 * Immutable, read-only quantized trigram table (`w1\tw2\tw3\tscore`, scores `1..255`).
 * Zero network calls, zero user-text mutation — safe for private/incognito editors.
 */
class TrigramTable private constructor(
    val langCode: String,
    private val entries: Map<String, Map<String, Int>>,
    val entryCount: Int
) {
    val isEmpty: Boolean
        get() = entryCount == 0

    fun trigramScore(w1: String, w2: String, w3: String): Int {
        if (entries.isEmpty()) return 0
        val k1 = StaticNgramStore.normalizeKey(w1, langCode)
        val k2 = StaticNgramStore.normalizeKey(w2, langCode)
        val k3 = StaticNgramStore.normalizeKey(w3, langCode)
        return entries["$k1 $k2"]?.get(k3) ?: 0
    }

    fun nextWordScores(w1: String, w2: String, limit: Int = 6): List<BigramScore> {
        if (entries.isEmpty() || limit <= 0) return emptyList()
        val k1 = StaticNgramStore.normalizeKey(w1, langCode)
        val k2 = StaticNgramStore.normalizeKey(w2, langCode)
        val bucket = entries["$k1 $k2"] ?: return emptyList()
        return bucket.entries
            .map { BigramScore(it.key, it.value) }
            .sortedWith(compareByDescending<BigramScore> { it.score }.thenBy { it.nextWord })
            .take(limit)
    }

    companion object {
        fun empty(langCode: String): TrigramTable = TrigramTable(
            langCode = KeyboardLocales.baseLang(langCode),
            entries = emptyMap(),
            entryCount = 0
        )

        fun parseLines(langCode: String, lines: Sequence<String>): TrigramTable {
            val baseLang = KeyboardLocales.baseLang(langCode)
            val grouped = HashMap<String, HashMap<String, Int>>()
            var total = 0

            for (rawLine in lines) {
                if (rawLine.length > 256) continue
                val trimmed = rawLine.trim()
                if (trimmed.isEmpty() || trimmed.startsWith("#")) continue
                val parts = trimmed.split('\t')
                if (parts.size != 4) continue
                val score = parts[3].trim().toIntOrNull() ?: continue
                if (score < StaticNgramStore.MIN_SCORE || score > StaticNgramStore.MAX_SCORE) continue
                val w1 = StaticNgramStore.normalizeKey(parts[0], baseLang)
                val w2 = StaticNgramStore.normalizeKey(parts[1], baseLang)
                val w3 = StaticNgramStore.normalizeKey(parts[2], baseLang)
                if (!StaticNgramStore.isValidWord(w1, baseLang) ||
                    !StaticNgramStore.isValidWord(w2, baseLang) ||
                    !StaticNgramStore.isValidWord(w3, baseLang)
                ) {
                    continue
                }
                val ctxKey = "$w1 $w2"
                val followers = grouped.getOrPut(ctxKey) { HashMap() }
                val existing = followers[w3]
                if (existing == null) {
                    if (total >= MAX_TRIGRAMS) break
                    followers[w3] = score
                    total++
                } else if (score > existing) {
                    followers[w3] = score
                }
            }
            return if (total == 0) empty(baseLang) else TrigramTable(baseLang, grouped, total)
        }

        fun parseStream(langCode: String, input: InputStream): TrigramTable {
            val baseLang = KeyboardLocales.baseLang(langCode)
            return try {
                GZIPInputStream(input).use { gzip ->
                    BufferedReader(InputStreamReader(gzip, Charsets.UTF_8)).useLines { lines ->
                        parseLines(baseLang, lines)
                    }
                }
            } catch (_: IOException) {
                empty(baseLang)
            } catch (_: IllegalArgumentException) {
                empty(baseLang)
            }
        }

        private const val MAX_TRIGRAMS = 60_000
    }
}

/**
 * Stupid-backoff trigram language model plus retroactive 1-word confusion correction.
 */
object TrigramModel {
    const val BACKOFF_ALPHA = 0.4
    const val RETROACTIVE_MIN_SCORE_DELTA = 55.0

    private val DE_CONFUSION_PAIRS: Map<String, String> = mapOf(
        "seid" to "seit",
        "seit" to "seid",
        "das" to "dass"
    )
    private val EN_CONFUSION_PAIRS: Map<String, String> = mapOf(
        "their" to "there",
        "there" to "their",
        "your" to "you're",
        "you're" to "your",
        "its" to "it's",
        "it's" to "its",
        "then" to "than",
        "than" to "then",
        "to" to "too",
        "too" to "to"
    )

    fun backoffScore(
        w1: String,
        w2: String,
        w3: String,
        trigramTable: TrigramTable?,
        bigramTable: StaticNgramTable?
    ): Double {
        if (trigramTable != null && !trigramTable.isEmpty) {
            val tri = trigramTable.trigramScore(w1, w2, w3)
            if (tri > 0) return tri.toDouble()
        }
        if (bigramTable != null && !bigramTable.isEmpty) {
            val bi = bigramTable.bigramScore(w2, w3)
            if (bi > 0) return bi.toDouble() * BACKOFF_ALPHA
        }
        return 0.0
    }

    /**
     * Retroactively checks whether [previousWord] should be swapped with its real-word confusion
     * partner now that [committedWord] is known. Returns the replacement preserving leading case,
     * or `null` when evidence is insufficient.
     */
    fun retroactivePreviousWordCorrection(
        prevTwoWord: String,
        previousWord: String,
        committedWord: String,
        locale: String,
        trigramTable: TrigramTable?,
        bigramTable: StaticNgramTable?
    ): String? {
        if (previousWord.isEmpty() || committedWord.isEmpty()) return null
        val baseLang = KeyboardLocales.baseLang(locale)
        val pairs = when (baseLang) {
            "de" -> DE_CONFUSION_PAIRS
            "en" -> EN_CONFUSION_PAIRS
            else -> return null
        }
        val prevLower = StaticNgramStore.normalizeKey(previousWord, baseLang)
        val partner = pairs[prevLower] ?: return null
        val p2 = prevTwoWord.trim()
        val nextLower = StaticNgramStore.normalizeKey(committedWord, baseLang)

        val currentScore = (if (p2.isNotEmpty()) {
            backoffScore(p2, prevLower, nextLower, trigramTable, bigramTable)
        } else {
            (bigramTable?.bigramScore(prevLower, nextLower) ?: 0) * BACKOFF_ALPHA
        }) + (if (p2.isNotEmpty() && trigramTable != null) {
            trigramTable.trigramScore(p2, prevLower, nextLower).toDouble()
        } else 0.0)

        val partnerScore = (if (p2.isNotEmpty()) {
            backoffScore(p2, partner, nextLower, trigramTable, bigramTable)
        } else {
            (bigramTable?.bigramScore(partner, nextLower) ?: 0) * BACKOFF_ALPHA
        }) + (if (p2.isNotEmpty() && trigramTable != null) {
            trigramTable.trigramScore(p2, partner, nextLower).toDouble()
        } else 0.0)

        if (partnerScore - currentScore < RETROACTIVE_MIN_SCORE_DELTA) return null
        if (currentScore > 0.0 && partnerScore < currentScore * 2.5) return null
        return CandidateRanker.preserveLeadingCase(previousWord, partner)
    }

    fun defaultAssetPath(langCode: String): String =
        "${StaticNgramStore.ASSETS_DIR}/${KeyboardLocales.baseLang(langCode)}_tri${StaticNgramStore.FILE_EXTENSION}"

    fun loadFromAsset(context: Context, langCode: String): TrigramTable {
        val path = defaultAssetPath(langCode)
        return try {
            (context.applicationContext ?: context).assets.open(path).use {
                TrigramTable.parseStream(langCode, it)
            }
        } catch (_: IOException) {
            TrigramTable.empty(langCode)
        }
    }
}
