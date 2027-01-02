// SPDX-License-Identifier: MIT

package com.tapwing.keyboard.dictionary




data class OfflinePackSpec(
    val langCode: String,
    val displayName: String,
    val approxSizeKb: Int,
    val downloadUrl: String,
    val exactSizeBytes: Long = 0L,
    val sha256: String = "",
    val licenseName: String = "MIT / CC-BY-SA-4.0",
    val licenseUrl: String = "https://github.com/hermitdave/FrequencyWords"
)

sealed interface PackInstallState {
    data object NotInstalled : PackInstallState
    data class Downloading(val progress: Float) : PackInstallState
    data class Installed(val wordCount: Int, val sizeBytes: Long) : PackInstallState
    data class Error(val message: String) : PackInstallState
}

class LoadedDictionaryPack(
    val langCode: String,
    val wordFreq: Map<String, Int>,
    val wordsByPrefix2: Map<String, List<Pair<String, Int>>>,
    val topSwipePool: List<String>,
    val symSpell1Deletes: Map<String, List<String>> = emptyMap(),
    val foldedPrefix2: Map<String, List<String>> = emptyMap(),
    val swipeBuckets: Map<Int, List<String>> = emptyMap(),
    val wordsByPrefix3: Map<String, List<Pair<String, Int>>> = emptyMap(),
    val lowerToCanonical: Map<String, String> = emptyMap(),
    val mappedPack: MappedDictionaryPack? = null
) {
    private fun normalizeKey(word: String): String =
        BundledDictionaryLoader.normalizeKey(word, langCode)

    private fun fastLower(word: String): String =
        if (langCode == "tr") normalizeKey(word) else word.lowercase()

    val wordCount: Int
        get() = mappedPack?.entryCount ?: wordFreq.size

    val hasCanonicalForms: Boolean
        get() = mappedPack != null || lowerToCanonical.isNotEmpty()

    fun topEntriesByFrequency(limit: Int): List<Pair<String, Int>> {
        val mapped = mappedPack
        return if (mapped != null) {
            mapped.topEntriesByFrequency(limit)
        } else {
            wordFreq.entries
                .sortedByDescending { it.value }
                .take(limit)
                .map { it.key to it.value }
        }
    }

    fun contains(word: String): Boolean {
        val mapped = mappedPack
        return if (mapped != null) mapped.contains(word) else wordFreq.containsKey(normalizeKey(word))
    }

    fun canonicalOf(word: String): String {
        val mapped = mappedPack
        if (mapped != null) return mapped.canonicalOf(word)
        if (lowerToCanonical.isEmpty()) return word
        return lowerToCanonical[normalizeKey(word)] ?: word
    }

    fun frequencyOf(word: String): Int {
        val mapped = mappedPack
        return if (mapped != null) mapped.frequencyOf(normalizeKey(word)) else (wordFreq[normalizeKey(word)] ?: 0)
    }

    fun prefixMatches(prefix: String, limit: Int = 6): List<String> {
        val lower = normalizeKey(prefix)
        if (lower.isEmpty()) return emptyList()
        val mapped = mappedPack
        if (mapped != null && lower.length >= 2) {
            return mapped.prefixMatches(lower, limit)
        }
        if (lower.length == 1) {
            return topSwipePool
                .asSequence()
                .filter {
                    val key = if (lowerToCanonical.isEmpty()) it else fastLower(it)
                    key.startsWith(lower) && key != lower
                }
                .take(limit)
                .map(::canonicalOf)
                .toList()
        }
        val bucket = if (lower.length >= 3 && wordsByPrefix3.isNotEmpty()) {
            wordsByPrefix3[lower.take(3)] ?: wordsByPrefix2[lower.take(2)]
        } else {
            wordsByPrefix2[lower.take(2)]
        } ?: return emptyList()
        val out = ArrayList<String>(limit)
        for ((w, _) in bucket) {
            if (w.length > lower.length && w.startsWith(lower)) {
                out += canonicalOf(w)
                if (out.size >= limit) break
            }
        }
        return out
    }

    fun foldedPrefixMatches(foldedPrefix: String, limit: Int = 4): List<String> {
        if (foldedPrefix.length < 2 || foldedPrefix2.isEmpty()) return emptyList()
        val bucket = foldedPrefix2[foldedPrefix.substring(0, 2)] ?: return emptyList()
        val isGerman = langCode == "de"
        val out = ArrayList<String>(limit)
        for (w in bucket) {
            if (LanguageVocabularies.foldDiacritics(w, isGerman).startsWith(foldedPrefix)) {
                out += canonicalOf(w)
                if (out.size >= limit) break
            }
        }
        return out
    }

    fun symSpellCandidates(lowerQuery: String, limit: Int = 48): List<String> {
        if (symSpell1Deletes.isEmpty() || lowerQuery.length < 3) return emptyList()
        val query = normalizeKey(lowerQuery)
        val out = LinkedHashSet<String>(limit)
        symSpell1Deletes[query]?.forEach { if (out.size < limit) out += canonicalOf(it) }
        val sb = StringBuilder(query.length - 1)
        for (i in query.indices) {
            if (out.size >= limit) break
            sb.setLength(0)
            sb.append(query, 0, i)
            sb.append(query, i + 1, query.length)
            val del = sb.toString()
            val delExists = mappedPack?.contains(del) ?: wordFreq.containsKey(del)
            if (delExists && out.size < limit) out += canonicalOf(del)
            symSpell1Deletes[del]?.forEach { if (out.size < limit) out += canonicalOf(it) }
        }
        return out.toList()
    }
}
