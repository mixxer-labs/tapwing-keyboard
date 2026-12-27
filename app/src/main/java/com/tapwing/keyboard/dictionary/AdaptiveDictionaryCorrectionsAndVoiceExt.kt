// SPDX-License-Identifier: GPL-3.0-or-later

package com.tapwing.keyboard.dictionary

import android.content.Context
import androidx.core.content.ContextCompat
import com.tapwing.keyboard.ai.WritingAction
import com.tapwing.keyboard.data.KeyboardLocales
import com.tapwing.keyboard.data.PersonalProfile
import com.tapwing.keyboard.data.SmartFieldType
import com.tapwing.keyboard.emoji.EmojiCatalog
import org.json.JSONObject
import java.io.File
import java.io.InputStream
import java.io.OutputStream
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale
import java.util.UUID
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.locks.ReentrantReadWriteLock
import kotlin.concurrent.read
import kotlin.concurrent.write

/**
 * Records a user correction made after voice dictation (e.g. ASR heard "Maier" -> user corrected to "Meyer").
 * Future voice transcripts automatically apply this mapping and also boost the target word in the custom vocabulary.
 */
internal fun AdaptiveDictionaryStore.recordVoiceCorrectionImpl(
    heardWord: String,
    correctedWord: String,
    learningEnabled: Boolean,
    incognito: Boolean,
    previousWord: String?) = rwLock.write {
    if (!learningEnabled || incognito) return@write
    val heardTrimmed = heardWord.trim()
    val heardLower = heardTrimmed.lowercase()
    val target = correctedWord.trim()
    if (heardLower.length < 2 || target.length < 2) return@write
    if (heardLower == target.lowercase() && heardTrimmed == target) return@write
    if (heardTrimmed.any { it.isWhitespace() } || target.any { it.isWhitespace() }) return@write
    if (heardLower.none { it.isLetter() } || target.none { it.isLetter() }) return@write
    voiceCorrections.remove(heardLower)
    voiceCorrections[heardLower] = target
    if (voiceCorrections.size > AdaptiveDictionaryStore.MAX_VOICE_CORRECTIONS) {
        val oldest = voiceCorrections.keys.firstOrNull()
        if (oldest != null) voiceCorrections.remove(oldest)
    }
    // Also reinforce the corrected spelling as a learned word so STT/LLM prompts prioritize it.
    val targetLower = target.lowercase()
    val existingKey = learnedUnigramsLower[targetLower]
    val existingCount = if (existingKey != null && existingKey != target) {
        val old = learnedUnigrams.remove(existingKey) ?: 0
        if (!customWords.containsKey(existingKey)) unindexWord(existingKey)
        old
    } else {
        learnedUnigrams[target] ?: 0
    }
    learnedUnigrams[target] = maxOf(existingCount + 2, 3).coerceAtMost(20_000)
    learnedUnigramsLower[targetLower] = target
    indexWord(target)
    recencyClock++
    wordRecency[targetLower] = recencyClock

    val prevLower = previousWord?.trim()?.lowercase().orEmpty()
    if (prevLower.isNotEmpty() && prevLower.any { it.isLetter() }) {
        val nextMap = touchOrPutLru(learnedBigrams, prevLower) { linkedMapOf() }
        nextMap[target] = ((nextMap[target] ?: 0) + 2).coerceAtMost(10_000)
        trimSubMap(nextMap, AdaptiveDictionaryStore.MAX_FOLLOWERS_PER_HEAD)
        trimOuterMap(learnedBigrams, AdaptiveDictionaryStore.MAX_BIGRAM_HEADS)
    }
    saveToDisk()
}

internal fun AdaptiveDictionaryStore.preferredVoiceCorrectionForImpl(word: String) : String? = rwLock.read {
    val lower = word.trim().lowercase()
    if (lower.length < 2) return null
    return voiceCorrections[lower]
}

internal fun AdaptiveDictionaryStore.listVoiceCorrectionsImpl() : List<Pair<String, String>> = rwLock.read {
    voiceCorrections.entries.toList().asReversed().map { it.key to it.value }
}

internal fun AdaptiveDictionaryStore.removeVoiceCorrectionImpl(heardWord: String) = rwLock.write {
    if (voiceCorrections.remove(heardWord.trim().lowercase()) != null) {
        saveToDisk()
    }
}

/**
 * Returns the user's observed language affinity in [0.0, 1.0] for [word] in [baseLang],
 * or null if no language observations exist for that word.
 */
internal fun AdaptiveDictionaryStore.wordLanguageAffinityImpl(word: String, baseLang: String) : Double? = rwLock.read {
    val langMap = learnedWordLocales[word.trim().lowercase()] ?: return null
    if (langMap.isEmpty()) return null
    val total = langMap.values.sum()
    if (total <= 0) return null
    return (langMap[baseLang] ?: 0).toDouble() / total.toDouble()
}

/** Returns the dominant observed base language for [word] when observed >= 2 times with >= 70% share. */
internal fun AdaptiveDictionaryStore.dominantLanguageForImpl(word: String) : String? = rwLock.read {
    val langMap = learnedWordLocales[word.trim().lowercase()] ?: return null
    val total = langMap.values.sum()
    if (total < 2) return null
    val top = langMap.entries.maxByOrNull { it.value } ?: return null
    return if (top.value.toDouble() / total.toDouble() >= 0.70) top.key else null
}

/**
 * Returns only explicit user-supplied hotwords (custom dictionary entries + learned voice
 * corrections) for acoustic beam-search biasing, preventing ordinary frequent words from
 * diluting hotword slots or biasing look-alike words.
 */
internal fun AdaptiveDictionaryStore.topCustomHotwordsForVoiceImpl(limit: Int) : Set<String> = rwLock.read {
    val out = linkedSetOf<String>()
    val seenLower = hashSetOf<String>()
    fun add(raw: String) {
        val clean = raw.trim()
        if (clean.length !in 2..36 || clean.none { it.isLetter() }) return
        if (seenLower.add(clean.lowercase())) out += clean
    }
    customWords.entries
        .sortedByDescending { it.value }
        .forEach { (w, _) ->
            if (out.size < limit) add(w)
        }
    voiceCorrections.values.reversed().forEach { target ->
        if (out.size < limit) add(target)
    }
    out
}

/**
 * Returns the highest-signal personal vocabulary for STT biasing and LLM cleanup/writing prompts:
 * custom dictionary entries, voice-corrected spellings, per-app frequent terms, and top learned words.
 */
internal fun AdaptiveDictionaryStore.topVocabularyForVoiceImpl(appPackage: String?, limit: Int) : Set<String> = rwLock.read {
    val out = linkedSetOf<String>()
    val seenLower = hashSetOf<String>()
    fun add(raw: String) {
        val clean = raw.trim()
        if (clean.length !in 2..36 || clean.none { it.isLetter() }) return
        val lower = clean.lowercase()
        if (seenLower.add(lower)) out += clean
    }

    // 1) Explicit custom dictionary entries (highest priority: names, brands, jargon)
    customWords.entries
        .sortedByDescending { it.value }
        .forEach { (w, _) ->
            if (out.size < limit) add(w)
        }
    // 2) Targets of learned voice corrections
    voiceCorrections.values.reversed().forEach { target ->
        if (out.size < limit) add(target)
    }
    // 3) Per-app vocabulary for the active app (e.g. work acronyms in Slack/Outlook, names in WhatsApp)
    val cleanPkg = appPackage?.trim()?.takeIf { it.isNotEmpty() }
    if (cleanPkg != null && out.size < limit) {
        perAppUnigrams[cleanPkg]?.entries
            ?.sortedByDescending { it.value }
            ?.forEach { (w, count) ->
                if (out.size < limit && count >= 2) add(w)
            }
    }
    // 4) Frequently typed / recently reinforced learned words (skip trivial short function words)
    learnedUnigrams.entries
        .asSequence()
        .filter { (w, count) -> count >= 2 && w.length >= 4 }
        .sortedByDescending { (w, count) ->
            count * 10L + ((wordRecency[w.lowercase()] ?: 0L) * 5L / maxOf(1L, recencyClock))
        }
        .forEach { (w, _) ->
            if (out.size < limit) add(w)
        }
    return out
}

/**
 * Conservative fuzzy match against explicit custom dictionary words for STT post-processing.
 * Fixes near-miss ASR spellings of personal names/brands (e.g. "Tapwig" -> "Tapwing", "Kubernetis" -> "Kubernetes")
 * while NEVER overwriting already-known words, common given names, or minimal-pair nouns (e.g. Manuel vs Mandel).
 */
internal fun AdaptiveDictionaryStore.bestFuzzyCustomMatchImpl(word: String, locale: String) : String? = rwLock.read {
    val clean = word.trim()
    if (clean.length < 5 || customWords.isEmpty()) return null
    val lower = clean.lowercase()
    // Exact/learned match is handled elsewhere; never rewrite already-known standard words or common names.
    if (customWordsLower.containsKey(lower) || learnedUnigramsLower.containsKey(lower)) return null
    if (lower in AdaptiveDictionaryStore.PROTECTED_DISTINCT_WORDS) return null
    if (LanguageVocabularies.isNeverAutoCapitalizeMidSentence(clean, locale)) return null
    if (LanguageVocabularies.containsStandardWord(clean, locale)) return null

    val maxDist = if (clean.length >= 8) 2 else 1
    var bestCandidate: String? = null
    var bestDist = Int.MAX_VALUE
    var bestWeight = -1

    for ((customWord, weight) in customWords) {
        // Require >=7 chars for fuzzy matches so short/medium words rely on exact match, ASR hotwords,
        // and explicit voiceCorrections rather than risking false minimal-pair overwrites.
        if (customWord.length < 7) continue
        val customLower = customWord.lowercase()
        if (rejectedCorrections.contains(lower) || rejectedCorrectionPairs.contains("$lower->$customLower")) continue
        if (kotlin.math.abs(customLower.length - lower.length) > maxDist) continue
        // Universally block same-length 1-char substitutions for words < 8 chars (e.g. Mandel/Mangel/Mantel,
        // Keller/Killer, Berger/Bürger, Martin/Marten, manual/Manuel).
        if (lower.length == customLower.length && lower.length < 8) continue
        // Never swap words that differ solely by a trailing 1-char inflection/gender letter (e.g. Manuel vs Manuela).
        if (isSingleTrailingSuffixDiff(lower, customLower)) continue
        // Require matching first letter (or German phonetic pair c/k, f/v, v/w, s/z) to avoid false hits.
        if (!compatibleInitial(lower[0], customLower[0])) continue
        val dist = levenshteinBounded(lower, customLower, maxDist)
        if (dist in 1..maxDist && (dist < bestDist || (dist == bestDist && weight > bestWeight))) {
            bestDist = dist
            bestWeight = weight
            bestCandidate = customWord
        }
    }
    return bestCandidate
}

internal fun AdaptiveDictionaryStore.isSingleTrailingSuffixDiff(a: String, b: String): Boolean {
    if (kotlin.math.abs(a.length - b.length) != 1) return false
    val shorter = if (a.length < b.length) a else b
    val longer = if (a.length < b.length) b else a
    return longer.startsWith(shorter) && longer.last() in AdaptiveDictionaryStore.TRAILING_INFLECTION_CHARS
}

internal fun AdaptiveDictionaryStore.compatibleInitial(a: Char, b: Char): Boolean {
    if (a == b) return true
    return when (a) {
        'c' -> b == 'k' || b == 'z'
        'k' -> b == 'c'
        'f' -> b == 'v' || b == 'p'
        'v' -> b == 'f' || b == 'w'
        'w' -> b == 'v'
        's' -> b == 'z'
        'z' -> b == 's' || b == 'c'
        else -> false
    }
}

internal fun AdaptiveDictionaryStore.levenshteinBounded(a: String, b: String, maxDist: Int): Int {
    val n = a.length
    val m = b.length
    if (kotlin.math.abs(n - m) > maxDist) return maxDist + 1
    var prev = IntArray(m + 1) { it }
    var curr = IntArray(m + 1)
    for (i in 1..n) {
        curr[0] = i
        var rowMin = curr[0]
        for (j in 1..m) {
            val cost = if (a[i - 1] == b[j - 1]) 0 else 1
            val v = minOf(
                prev[j] + 1,
                curr[j - 1] + 1,
                prev[j - 1] + cost
            )
            curr[j] = v
            if (v < rowMin) rowMin = v
        }
        if (rowMin > maxDist) return maxDist + 1
        val tmp = prev
        prev = curr
        curr = tmp
    }
    return prev[m]
}

internal fun AdaptiveDictionaryStore.recordTextBatchImpl(
    text: String,
    learningEnabled: Boolean,
    incognito: Boolean,
    locale: String,
    appPackage: String?) = rwLock.write {
    if (!learningEnabled || incognito || text.isBlank()) return@write
    val sentences = text.split(AdaptiveDictionaryStore.BATCH_SENTENCE_SPLIT_REGEX)
    for (sentence in sentences) {
        val words = AdaptiveDictionaryStore.BATCH_WORD_REGEX.findAll(sentence).map { it.value }.toList()
        var p1: String? = null
        var p2: String? = null
        words.forEachIndexed { idx, w ->
            learnWord(
                word = w,
                previousWord = p1,
                previousTwoWord = p2,
                wasSentenceStart = idx == 0,
                locale = locale,
                appPackage = appPackage
            )
            p2 = p1
            p1 = w
        }
    }
    saveToDisk()
}

internal fun AdaptiveDictionaryStore.recordCorrectionRejectedImpl(
    originalWord: String,
    learningEnabled: Boolean,
    incognito: Boolean,
    rejectedTarget: String?) = rwLock.write {
    if (!learningEnabled || incognito) return@write
    val clean = originalWord.trim()
    if (clean.length < 2) return@write
    val lower = clean.lowercase()
    rejectedCorrections += lower
    if (!rejectedTarget.isNullOrBlank()) {
        rejectedCorrectionPairs += "$lower->${rejectedTarget.trim().lowercase()}"
    }
    learnedCorrections.remove(lower)
    learnedCorrectionVotes.remove(lower)
    saveToDisk()
}

/**
 * Rolls back a word/context increment recorded immediately before an autocorrection was undone.
 */
internal fun AdaptiveDictionaryStore.rollbackAutoLearnedCorrectionImpl(
    targetWord: String,
    previousWord: String?,
    previousTwoWord: String?,
    appPackage: String?) = rwLock.write {
    val clean = targetWord.trim()
    if (clean.length < 2) return@write
    val lower = clean.lowercase()
    val uniKey = learnedUnigramsLower[lower] ?: clean
    val prevUni = learnedUnigrams[uniKey]
    if (prevUni != null) {
        if (prevUni <= 1) {
            learnedUnigrams.remove(uniKey)
            learnedUnigramsLower.remove(lower)
            if (!customWords.containsKey(uniKey)) unindexWord(uniKey)
            wordRecency.remove(lower)
        } else {
            learnedUnigrams[uniKey] = prevUni - 1
        }
    }
    fun decrement(map: MutableMap<String, Int>?, key: String) {
        if (map == null) return
        val existing = map.entries.firstOrNull { it.key.equals(key, ignoreCase = true) } ?: return
        if (existing.value <= 1) map.remove(existing.key) else map[existing.key] = existing.value - 1
    }
    val prevLower = previousWord?.trim()?.lowercase().orEmpty()
    val prev2Lower = previousTwoWord?.trim()?.lowercase().orEmpty()
    if (prevLower.isNotEmpty()) {
        decrement(learnedBigrams[prevLower], clean)
        if (learnedBigrams[prevLower]?.isEmpty() == true) learnedBigrams.remove(prevLower)
        if (prev2Lower.isNotEmpty()) {
            val triKey = "$prev2Lower $prevLower"
            decrement(learnedTrigrams[triKey], clean)
            if (learnedTrigrams[triKey]?.isEmpty() == true) learnedTrigrams.remove(triKey)
        }
    }
    val cleanApp = appPackage?.trim()?.takeIf { it.isNotEmpty() }
    if (cleanApp != null) {
        decrement(perAppUnigrams[cleanApp], clean)
        if (prevLower.isNotEmpty()) {
            decrement(perAppBigrams[cleanApp]?.get(prevLower), clean)
        }
    }
    midSentenceCaseCounts[lower]?.let { counts ->
        val count = counts[clean]
        if (count != null) {
            if (count <= 1) counts.remove(clean) else counts[clean] = count - 1
        }
        if (counts.isEmpty()) midSentenceCaseCounts.remove(lower)
    }
    saveToDisk()
}

internal fun AdaptiveDictionaryStore.unrejectCorrectionImpl(word: String) = rwLock.write {
    val lower = word.trim().lowercase()
    rejectedCorrections.remove(lower)
    rejectedCorrectionPairs.removeIf { it.startsWith("$lower->") }
    saveToDisk()
}

internal fun AdaptiveDictionaryStore.removeLearnedWordImpl(word: String) = rwLock.write {
    val clean = word.trim()
    val lower = clean.lowercase()
    if (lower.isEmpty()) return@write
    val existingKey = learnedUnigramsLower.remove(lower)
    if (existingKey != null) {
        learnedUnigrams.remove(existingKey)
        if (!customWords.containsKey(existingKey)) unindexWord(existingKey)
    }
    learnedUnigrams.remove(clean)
    if (!customWords.containsKey(clean)) unindexWord(clean)
    midSentenceCaseCounts.remove(lower)
    wordRecency.remove(lower)
    learnedWordLocales.remove(lower)

    // Clean bigram heads & followers
    learnedBigrams.remove(lower)
    learnedBigrams.values.forEach { followers ->
        followers.entries.removeIf { it.key.equals(lower, ignoreCase = true) }
    }
    // Clean trigram contexts & followers
    learnedTrigrams.entries.removeIf { (ctx, _) ->
        ctx.split(' ').any { it.equals(lower, ignoreCase = true) }
    }
    learnedTrigrams.values.forEach { followers ->
        followers.entries.removeIf { it.key.equals(lower, ignoreCase = true) }
    }
    // Clean emoji habits
    learnedEmojis.remove(lower)
    // Clean per-app unigrams & bigrams
    perAppUnigrams.values.forEach { appWords ->
        appWords.entries.removeIf { it.key.equals(lower, ignoreCase = true) }
    }
    perAppBigrams.values.forEach { appHeads ->
        appHeads.remove(lower)
        appHeads.values.forEach { followers ->
            followers.entries.removeIf { it.key.equals(lower, ignoreCase = true) }
        }
    }
    // Clean learned & voice corrections referencing this word
    sentenceStartWords.entries.removeIf { it.key.equals(lower, ignoreCase = true) }
    perAppSentenceStarts.values.forEach { appStarts ->
        appStarts.entries.removeIf { it.key.equals(lower, ignoreCase = true) }
    }
    learnedCorrections.entries.removeIf { (k, v) ->
        k.equals(lower, ignoreCase = true) || v.equals(lower, ignoreCase = true)
    }
    learnedCorrectionVotes.remove(lower)
    learnedCorrectionVotes.values.forEach { votes ->
        votes.entries.removeIf { it.key.equals(lower, ignoreCase = true) }
    }
    voiceCorrections.entries.removeIf { (k, v) ->
        k.equals(lower, ignoreCase = true) || v.equals(lower, ignoreCase = true)
    }
    rejectedCorrections.remove(lower)
    rejectedCorrectionPairs.removeIf { it.startsWith("$lower->") || it.endsWith("->$lower") }
    // Permanently suppress stock / 50k suggestions for removed word
    blockedWords += lower
    saveToDisk()
}

/**
 * Forgets learned usage/stats/n-grams for [word] without permanently adding it to
 * [blockedWords], allowing stock dictionary suggestions again.
 */
internal fun AdaptiveDictionaryStore.forgetLearnedWordOnlyImpl(word: String) = rwLock.write {
    val clean = word.trim()
    val lower = clean.lowercase()
    if (lower.isEmpty()) return@write
    val existingKey = learnedUnigramsLower.remove(lower)
    if (existingKey != null) {
        learnedUnigrams.remove(existingKey)
        if (!customWords.containsKey(existingKey)) unindexWord(existingKey)
    }
    learnedUnigrams.remove(clean)
    if (!customWords.containsKey(clean)) unindexWord(clean)
    midSentenceCaseCounts.remove(lower)
    wordRecency.remove(lower)
    learnedWordLocales.remove(lower)
    learnedBigrams.remove(lower)
    learnedBigrams.values.forEach { followers ->
        followers.entries.removeIf { it.key.equals(lower, ignoreCase = true) }
    }
    learnedTrigrams.entries.removeIf { (ctx, _) ->
        ctx.split(' ').any { it.equals(lower, ignoreCase = true) }
    }
    saveToDisk()
}

internal fun AdaptiveDictionaryStore.isBlockedWordImpl(word: String) : Boolean = rwLock.read {
    word.trim().lowercase() in blockedWords
}

internal fun AdaptiveDictionaryStore.unblockWordImpl(word: String) = rwLock.write {
    if (blockedWords.remove(word.trim().lowercase())) {
        saveToDisk()
    }
}

internal fun AdaptiveDictionaryStore.isKnownWordImpl(word: String) : Boolean = rwLock.read {
    val lower = word.lowercase()
    if (lower in rejectedCorrections) return true
    if (customWordsLower.containsKey(lower)) return true
    val key = learnedUnigramsLower[lower] ?: return false
    return (learnedUnigrams[key] ?: 0) >= 2
}

/**
 * Returns an explicit canonical casing for [word] ONLY if it comes from the user's explicit
 * custom dictionary OR has been consistently typed with that casing mid-sentence.
 * Never forces uppercase on words that were merely capitalized at sentence starts.
 */
internal fun AdaptiveDictionaryStore.canonicalMidSentenceCasingForImpl(word: String, locale: String) : String? = rwLock.read {
    if (LanguageVocabularies.isNeverAutoCapitalizeMidSentence(word, locale)) {
        return null
    }
    val lower = word.lowercase()
    customWords[word]?.let { return word }
    customWordsLower[lower]?.let { custom ->
        if (custom != word) return custom
    }
    val dominant = dominantMidSentenceForm(lower, locale)
    if (dominant != null && dominant != word) {
        return dominant
    }
    return null
}

internal fun AdaptiveDictionaryStore.dominantMidSentenceForm(lower: String, locale: String? = null): String? {
    val counts = midSentenceCaseCounts[lower] ?: return null
    if (counts.isEmpty()) return null
    val lowerCount = counts[lower] ?: 0
    val bestUpper = counts.entries
        .filter { it.key != lower }
        .maxByOrNull { it.value } ?: return null
    // Restore 1-observation mid-sentence promotion for genuine mixed-case brands (e.g. "iPhone", "GitHub")
    // while still requiring >= 2 observations for Shift slips on stock dictionary words (e.g. "hAllo").
    val hasInnerUpper = bestUpper.key.drop(1).any { it.isUpperCase() }
    val stockCanonical = locale?.let { LanguageVocabularies.indexFor(it).lowerToCanonical[lower] }
        ?: dominantLanguageFor(lower)?.let { LanguageVocabularies.indexFor(it).lowerToCanonical[lower] }
        ?: LanguageVocabularies.indexFor("de").lowerToCanonical[lower]
        ?: LanguageVocabularies.indexFor("en").lowerToCanonical[lower]
    val isMixedCaseBrand = hasInnerUpper && (stockCanonical == null || stockCanonical == bestUpper.key)
    val minCount = if (isMixedCaseBrand && lowerCount == 0) 1 else 2
    return if (bestUpper.value >= minCount && bestUpper.value > lowerCount * 2) {
        bestUpper.key
    } else {
        null
    }
}
