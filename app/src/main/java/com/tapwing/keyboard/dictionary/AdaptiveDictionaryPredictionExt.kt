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

internal fun AdaptiveDictionaryStore.lookupShortcutImpl(token: String, locale: String) : String? = rwLock.read {
    val lower = token.trim().lowercase()
    val spec = KeyboardLocales.specFor(locale)
    val cal = Calendar.getInstance()
    return when (lower) {
        "/datum", "/date" -> SimpleDateFormat(spec.datePattern, Locale.getDefault()).format(Date())
        "/zeit", "/time" -> SimpleDateFormat("HH:mm", Locale.getDefault()).format(Date())
        "/woche", "/week" -> {
            val wk = cal.get(Calendar.WEEK_OF_YEAR)
            if (spec.baseLanguage == "de") "KW $wk" else "Week $wk"
        }
        "/monat", "/month" -> SimpleDateFormat("MMMM", Locale.forLanguageTag(spec.bcp47Tag)).format(Date())
        "/jahr", "/year" -> SimpleDateFormat("yyyy", Locale.getDefault()).format(Date())
        else -> {
            val entryLocale = entryLocales[lower]
            if (entryLocale != null && KeyboardLocales.baseLang(entryLocale) != KeyboardLocales.baseLang(locale)) {
                null
            } else {
                shortcuts[lower]
            }
        }
    }
}

internal fun AdaptiveDictionaryStore.rankedPrefixCandidatesImpl(
    prefix: String,
    limit: Int,
    previousWord: String?,
    previousTwoWord: String?,
    atSentenceStart: Boolean,
    appPackage: String?,
    locale: String?) : List<String> = rwLock.read {
    val lower = prefix.lowercase()
    if (lower.isEmpty()) return emptyList()
    val scored = linkedMapOf<String, Double>()
    val targetBaseLang = locale?.let { KeyboardLocales.baseLang(it) }

    val prevLower = previousWord?.trim()?.lowercase().orEmpty()
    val prev2Lower = previousTwoWord?.trim()?.lowercase().orEmpty()
    val bigramMap = if (prevLower.isNotEmpty()) learnedBigrams[prevLower] else null
    val trigramMap = if (prevLower.isNotEmpty() && prev2Lower.isNotEmpty()) {
        learnedTrigrams["$prev2Lower $prevLower"]
    } else null
    val cleanApp = appPackage?.trim()?.takeIf { it.isNotEmpty() }
    val appMap = cleanApp?.let { perAppUnigrams[it] }
    val appBigramFollowers = if (cleanApp != null && prevLower.isNotEmpty()) {
        perAppBigrams[cleanApp]?.get(prevLower)
    } else null

    fun addScore(word: String, baseScore: Double) {
        val cleanWord = if (!atSentenceStart &&
            word.firstOrNull()?.isUpperCase() == true &&
            prefix.firstOrNull()?.isLowerCase() == true &&
            word.lowercase() in LanguageVocabularies.germanNeverAutoCapMidSentence
        ) {
            word.lowercase()
        } else {
            word
        }
        if (!cleanWord.lowercase().startsWith(lower) || cleanWord == prefix) return
        val wordLower = cleanWord.lowercase()
        val recencyBonus = ((wordRecency[wordLower] ?: 0L).toDouble() / maxOf(1L, recencyClock)) * 180.0
        val biBoost = (bigramMap?.get(cleanWord) ?: bigramMap?.get(wordLower) ?: 0) * 400.0
        val appBiBoost = (appBigramFollowers?.get(cleanWord) ?: appBigramFollowers?.get(wordLower) ?: 0) * 600.0
        val triBoost = (trigramMap?.get(cleanWord) ?: trigramMap?.get(wordLower) ?: 0) * 750.0
        val appBoost = (appMap?.get(cleanWord) ?: appMap?.get(wordLower) ?: 0) * 260.0
        val langMultiplier = if (targetBaseLang != null && !customWordsLower.containsKey(wordLower)) {
            val langMap = learnedWordLocales[wordLower]
            if (!langMap.isNullOrEmpty()) {
                val total = langMap.values.sum().coerceAtLeast(1)
                val share = (langMap[targetBaseLang] ?: 0).toDouble() / total.toDouble()
                when {
                    share >= 0.5 -> 1.15
                    share == 0.0 && total >= 2 -> 0.55
                    else -> 0.90
                }
            } else 1.0
        } else 1.0
        val total = (baseScore + recencyBonus + biBoost + appBiBoost + triBoost + appBoost) * langMultiplier
        scored[cleanWord] = maxOf(scored[cleanWord] ?: 0.0, total)
    }

    fun isEligibleLearnedCandidate(word: String, contextCount: Int): Boolean {
        val wl = word.lowercase()
        if (customWordsLower.containsKey(wl)) return true
        val uniKey = learnedUnigramsLower[wl]
        val uniCount = if (uniKey != null) learnedUnigrams[uniKey] ?: 0 else 0
        if (uniCount >= 2 || contextCount >= 2) return true
        return LanguageVocabularies.containsStandardWord(wl, locale ?: "de")
    }

    val bucket = index.prefixBucket(lower)
    if (bucket != null) {
        for (word in bucket) {
            val customWeight = customWords[word]
            if (customWeight != null) {
                addScore(word, 1_000.0 + customWeight)
            }
            val learnedCount = learnedUnigrams[word]
            val maxContextCount = maxOf(
                bigramMap?.get(word) ?: bigramMap?.get(word.lowercase()) ?: 0,
                trigramMap?.get(word) ?: trigramMap?.get(word.lowercase()) ?: 0,
                appBigramFollowers?.get(word) ?: appBigramFollowers?.get(word.lowercase()) ?: 0,
                appMap?.get(word) ?: appMap?.get(word.lowercase()) ?: 0
            )
            // Require at least 2 observations (or custom/stock dictionary membership) so 1-time OOV typos never pollute.
            if (learnedCount != null && (learnedCount >= 2 || maxContextCount >= 2 || customWeight != null)) {
                addScore(word, 500.0 + learnedCount * 15.0)
            }
        }
    }
    appMap?.forEach { (word, count) ->
        if (isEligibleLearnedCandidate(word, count)) {
            addScore(word, 650.0 + count * 30.0)
        }
    }
    appBigramFollowers?.forEach { (word, count) ->
        if (isEligibleLearnedCandidate(word, count)) {
            addScore(word, 780.0 + count * 40.0)
        }
    }
    bigramMap?.forEach { (word, count) ->
        if (isEligibleLearnedCandidate(word, count)) {
            addScore(word, 700.0 + count * 20.0)
        }
    }
    trigramMap?.forEach { (word, count) ->
        if (isEligibleLearnedCandidate(word, count)) {
            addScore(word, 820.0 + count * 50.0)
        }
    }

    return scored.entries
        .sortedByDescending { it.value }
        .take(limit)
        .map { it.key }
}

/**
 * Dynamically auto-learns a verified personal info value (e.g. email, phone, name, address)
 * entered by the user, plus tracks per-app preference (e.g. work email in Outlook, private in Chrome).
 */
internal fun AdaptiveDictionaryStore.recordLearnedProfileValueImpl(
    fieldType: SmartFieldType,
    rawValue: String,
    appPackage: String?,
    learningEnabled: Boolean,
    incognito: Boolean) = rwLock.write {
    if (!learningEnabled || incognito) return@write
    if (profileLearningStore.recordLearnedValue(fieldType, rawValue, appPackage)) {
        saveToDisk()
    }
}

/** Records that the user picked a specific Smart-Fill chip in an app so that app prefers it next time. */
internal fun AdaptiveDictionaryStore.recordProfileSelectionImpl(
    fieldType: SmartFieldType,
    value: String,
    appPackage: String?,
    learningEnabled: Boolean,
    incognito: Boolean) = rwLock.write {
    if (!learningEnabled || incognito) return@write
    if (profileLearningStore.recordSelection(fieldType, value, appPackage)) {
        saveToDisk()
    }
}

/**
 * Merges explicitly configured PersonalProfile entries with dynamically auto-learned values,
 * ranking the per-app preferred choice first and filtering smoothly by any typed prefix.
 */
internal fun AdaptiveDictionaryStore.suggestProfileValuesImpl(
    fieldType: SmartFieldType,
    profile: PersonalProfile?,
    locale: String,
    prefix: String,
    appPackage: String?,
    limit: Int) : List<String> = rwLock.read {
    profileLearningStore.suggestValues(fieldType, profile, locale, prefix, appPackage, limit)
}

internal fun AdaptiveDictionaryStore.listLearnedProfileValuesImpl() : Map<SmartFieldType, List<String>> = rwLock.read {
    profileLearningStore.listLearnedValues()
}

internal fun AdaptiveDictionaryStore.removeLearnedProfileValueImpl(fieldType: SmartFieldType, value: String) = rwLock.write {
    if (profileLearningStore.removeLearnedValue(fieldType, value)) {
        saveToDisk()
    }
}

internal fun AdaptiveDictionaryStore.clearAllLearnedProfileValuesImpl() = rwLock.write {
    if (profileLearningStore.clear()) {
        saveToDisk()
    }
}

internal fun AdaptiveDictionaryStore.allKnownVocabularyWordsImpl() : Set<String> = rwLock.read {
    val out = linkedSetOf<String>()
    out.addAll(customWords.keys)
    out.addAll(learnedUnigrams.keys)
    return out
}

internal fun AdaptiveDictionaryStore.wordScoreImpl(word: String) : Int = rwLock.read {
    val custom = customWords[word] ?: customWords[customWordsLower[word.lowercase()]] ?: 0
    val learned = learnedUnigrams[word] ?: learnedUnigrams[learnedUnigramsLower[word.lowercase()]] ?: 0
    val recency = ((wordRecency[word.lowercase()] ?: 0L) * 20 / maxOf(1L, recencyClock)).toInt()
    return custom * 2 + learned * 5 + recency
}

internal fun AdaptiveDictionaryStore.predictNextWordsImpl(
    previousWord: String,
    limit: Int,
    previousTwoWord: String?,
    appPackage: String?,
    locale: String?) : List<String> = predictNextWordsScored(
    previousWord = previousWord,
    limit = limit,
    previousTwoWord = previousTwoWord,
    appPackage = appPackage,
    locale = locale
).map { it.first }

/**
 * Interpolated Stupid-Backoff next-word predictor combining trigram, per-app bigram,
 * global bigram, unigram frequency prior, recency decay, and optional active-language affinity.
 */
internal fun AdaptiveDictionaryStore.predictNextWordsScoredImpl(
    previousWord: String,
    limit: Int,
    previousTwoWord: String?,
    appPackage: String?,
    locale: String?) : List<Pair<String, Double>> = rwLock.read {
    val prevLower = previousWord.trim().lowercase()
    if (prevLower.isEmpty() || limit <= 0) return emptyList()
    val scores = linkedMapOf<String, Double>()
    val forms = linkedMapOf<String, String>()
    val cleanPkg = appPackage?.trim()?.takeIf { it.isNotEmpty() }
    val maxClock = maxOf(1L, recencyClock).toDouble()
    val targetBaseLang = locale?.let { KeyboardLocales.baseLang(it) }

    fun isEligibleNextWord(word: String, count: Int): Boolean {
        val key = word.lowercase()
        if (customWordsLower.containsKey(key)) return true
        val uniKey = learnedUnigramsLower[key]
        val uniCount = if (uniKey != null) learnedUnigrams[uniKey] ?: 0 else 0
        if (uniCount >= 2 || count >= 2) return true
        return LanguageVocabularies.containsStandardWord(key, locale ?: "de")
    }

    fun addContext(words: Map<String, Int>?, weight: Double) {
        if (words.isNullOrEmpty()) return
        val total = words.values.sum().toDouble() + 1.0
        for ((word, count) in words.entries) {
            if (!isEligibleNextWord(word, count)) continue
            val key = word.lowercase()
            forms.putIfAbsent(key, word)
            val prob = count.toDouble() / total
            scores[key] = (scores[key] ?: 0.0) + weight * prob
        }
    }

    val prev2Lower = previousTwoWord?.trim()?.lowercase().orEmpty()
    if (prev2Lower.isNotEmpty()) {
        addContext(learnedTrigrams["$prev2Lower $prevLower"], 0.62)
    }
    addContext(cleanPkg?.let { perAppBigrams[it]?.get(prevLower) }, 0.22)
    addContext(learnedBigrams[prevLower], 0.12)

    if (scores.isEmpty()) return emptyList()

    // Smooth interpolation with recency decay, unigram frequency prior, and bilingual language affinity
    for (key in scores.keys) {
        val recencyRatio = (wordRecency[key] ?: 0L).toDouble() / maxClock
        val unigramForm = learnedUnigramsLower[key]
        val uniCount = unigramForm?.let { learnedUnigrams[it] } ?: 0
        val prior = kotlin.math.ln1p(uniCount.toDouble()) * 0.008
        val langFactor = if (targetBaseLang != null) {
            val langMap = learnedWordLocales[key]
            if (!langMap.isNullOrEmpty()) {
                val total = langMap.values.sum().coerceAtLeast(1)
                val share = (langMap[targetBaseLang] ?: 0).toDouble() / total.toDouble()
                when {
                    share >= 0.5 -> 1.18
                    share == 0.0 && total >= 2 -> 0.45
                    else -> 0.90
                }
            } else 1.0
        } else 1.0
        scores[key] = ((scores[key] ?: 0.0) + recencyRatio * 0.04 + prior) * langFactor
    }

    return scores.entries
        .sortedWith(
            compareByDescending<Map.Entry<String, Double>> { it.value }
                .thenByDescending { wordRecency[it.key] ?: 0L }
        )
        .take(limit)
        .map { (key, score) ->
            (dominantMidSentenceForm(key, locale) ?: forms.getValue(key)) to score
        }
}

/**
 * Returns confirmed user sentence-start words (requiring count >= 2 or custom word status
 * so single-occurrence typos never pollute sentence starts), blending per-app and global priors.
 */
internal fun AdaptiveDictionaryStore.predictSentenceStartWordsImpl(
    limit: Int,
    appPackage: String?,
    locale: String?) : List<String> = rwLock.read {
    if (limit <= 0) return emptyList()
    val scores = linkedMapOf<String, Double>()
    val forms = linkedMapOf<String, String>()
    val cleanPkg = appPackage?.trim()?.takeIf { it.isNotEmpty() }
    val maxClock = maxOf(1L, recencyClock).toDouble()
    val targetBaseLang = locale?.let { KeyboardLocales.baseLang(it) }

    fun accumulate(map: Map<String, Int>?, weight: Double) {
        if (map.isNullOrEmpty()) return
        val total = map.values.sum().toDouble() + 1.0
        for ((word, count) in map) {
            val lower = word.lowercase()
            if (count < 2 && !customWordsLower.containsKey(lower)) continue
            forms.putIfAbsent(lower, word)
            val langFactor = if (targetBaseLang != null) {
                val langMap = learnedWordLocales[lower]
                if (!langMap.isNullOrEmpty()) {
                    val langTotal = langMap.values.sum().coerceAtLeast(1)
                    val share = (langMap[targetBaseLang] ?: 0).toDouble() / langTotal.toDouble()
                    if (share >= 0.5) 1.20 else if (share == 0.0 && langTotal >= 2) 0.50 else 1.0
                } else 1.0
            } else 1.0
            scores[lower] = (scores[lower] ?: 0.0) + weight * (count.toDouble() / total) * langFactor
        }
    }

    accumulate(cleanPkg?.let { perAppSentenceStarts[it] }, 2.5)
    accumulate(sentenceStartWords, 1.0)
    if (scores.isEmpty()) return emptyList()

    return scores.entries
        .sortedByDescending { (k, v) -> v + ((wordRecency[k] ?: 0L).toDouble() / maxClock) * 0.1 }
        .take(limit)
        .map { (k, _) -> forms.getValue(k) }
}
