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

internal fun AdaptiveDictionaryStore.recordTypedWordImpl(
    word: String,
    previousWord: String?,
    learningEnabled: Boolean,
    incognito: Boolean,
    previousTwoWord: String?,
    wasSentenceStart: Boolean,
    locale: String,
    appPackage: String?) = rwLock.write {
    if (!learningEnabled || incognito) return@write
    if (learnWord(word, previousWord, previousTwoWord, wasSentenceStart, locale, appPackage)) saveToDisk()
}

internal fun AdaptiveDictionaryStore.learnWord(
    word: String,
    previousWord: String?,
    previousTwoWord: String?,
    wasSentenceStart: Boolean,
    locale: String,
    appPackage: String?
): Boolean {
    val clean = word.trim()
    if (clean.isEmpty() || clean.none { it.isLetter() } || clean.any { !it.isLetter() && it !in "'’-" }) return false

    val lower = clean.lowercase()
    val isSingleLeadingCap = clean.length >= 2 &&
        clean[0].isUpperCase() &&
        clean.drop(1).all { it.isLowerCase() }

    // If typed at the start of a sentence with simple TitleCase (e.g. "Und", "Ich", "The"),
    // store its base unigram as lowercase unless it's already an explicitly capitalized custom word
    // or a known German noun.
    val customExact = customWordsLower[lower]
    val storedForm = when {
        customExact != null -> customExact
        wasSentenceStart && isSingleLeadingCap &&
            !(KeyboardLocales.baseLang(locale) == "de" && lower in LanguageVocabularies.germanCapitalNouns) -> lower
        else -> clean
    }

    val existingForm = learnedUnigramsLower[lower]
    val unigramKey = if (existingForm != null && !wasSentenceStart) {
        // Keep existing unless mid-sentence usage establishes the new casing
        existingForm
    } else if (existingForm != null) {
        existingForm
    } else {
        storedForm
    }

    val currentCount = learnedUnigrams[unigramKey] ?: 0
    learnedUnigrams[unigramKey] = (currentCount + 1).coerceAtMost(20_000)
    learnedUnigramsLower.putIfAbsent(lower, unigramKey)
    indexWord(unigramKey)
    recencyClock++
    wordRecency[lower] = recencyClock

    val baseLang = KeyboardLocales.baseLang(locale)
    val langMap = learnedWordLocales.getOrPut(lower) { linkedMapOf() }
    langMap[baseLang] = ((langMap[baseLang] ?: 0) + 1).coerceAtMost(10_000)

    if (!wasSentenceStart) {
        val caseMap = midSentenceCaseCounts.getOrPut(lower) { linkedMapOf() }
        caseMap[clean] = ((caseMap[clean] ?: 0) + 1).coerceAtMost(10_000)
        // Update displayed preferred form if this mid-sentence form clearly dominates
        val dominant = dominantMidSentenceForm(lower, locale)
        if (dominant != null && dominant != unigramKey) {
            val movedCount = learnedUnigrams.remove(unigramKey) ?: (currentCount + 1)
            if (!customWords.containsKey(unigramKey)) unindexWord(unigramKey)
            learnedUnigrams[dominant] = movedCount
            learnedUnigramsLower[lower] = dominant
            indexWord(dominant)
        }
    }

    trimUnigramsIfNeeded()

    val prev = previousWord?.trim()?.lowercase().orEmpty()
    if (prev.isNotEmpty()) {
        val nextMap = touchOrPutLru(learnedBigrams, prev) { linkedMapOf() }
        val nextStored = if (wasSentenceStart && isSingleLeadingCap && lower in LanguageVocabularies.germanNeverAutoCapMidSentence) {
            lower
        } else {
            storedForm
        }
        nextMap[nextStored] = ((nextMap[nextStored] ?: 0) + 1).coerceAtMost(10_000)
        trimSubMap(nextMap, AdaptiveDictionaryStore.MAX_FOLLOWERS_PER_HEAD)
        trimOuterMap(learnedBigrams, AdaptiveDictionaryStore.MAX_BIGRAM_HEADS)

        val prev2 = previousTwoWord?.trim()?.lowercase().orEmpty()
        if (prev2.isNotEmpty()) {
            val trigramKey = "$prev2 $prev"
            val triMap = touchOrPutLru(learnedTrigrams, trigramKey) { linkedMapOf() }
            triMap[nextStored] = ((triMap[nextStored] ?: 0) + 1).coerceAtMost(10_000)
            trimSubMap(triMap, AdaptiveDictionaryStore.MAX_TRIGRAM_FOLLOWERS)
            trimOuterMap(learnedTrigrams, AdaptiveDictionaryStore.MAX_TRIGRAM_CONTEXTS)
        }
    }

    val cleanPkg = appPackage?.trim()?.takeIf { it.isNotEmpty() }
    if (wasSentenceStart) {
        sentenceStartWords[storedForm] = ((sentenceStartWords[storedForm] ?: 0) + 1).coerceAtMost(5_000)
        trimSubMap(sentenceStartWords, AdaptiveDictionaryStore.MAX_SENTENCE_START_WORDS)
        if (cleanPkg != null) {
            val appStarts = touchOrPutLru(perAppSentenceStarts, cleanPkg) { linkedMapOf() }
            appStarts[storedForm] = ((appStarts[storedForm] ?: 0) + 1).coerceAtMost(5_000)
            trimSubMap(appStarts, AdaptiveDictionaryStore.MAX_SENTENCE_START_WORDS)
            trimOuterMap(perAppSentenceStarts, AdaptiveDictionaryStore.MAX_APP_PROFILES)
        }
    }
    if (cleanPkg != null) {
        val appMap = touchOrPutLru(perAppUnigrams, cleanPkg) { linkedMapOf() }
        appMap[storedForm] = ((appMap[storedForm] ?: 0) + 1).coerceAtMost(5_000)
        trimSubMap(appMap, AdaptiveDictionaryStore.MAX_PER_APP_WORDS)
        trimOuterMap(perAppUnigrams, AdaptiveDictionaryStore.MAX_APP_PROFILES)

        if (prev.isNotEmpty()) {
            val appBiHead = touchOrPutLru(perAppBigrams, cleanPkg) { linkedMapOf() }
            val appFollowers = touchOrPutLru(appBiHead, prev) { linkedMapOf() }
            val nextStored = if (wasSentenceStart && isSingleLeadingCap && lower in LanguageVocabularies.germanNeverAutoCapMidSentence) {
                lower
            } else {
                storedForm
            }
            appFollowers[nextStored] = ((appFollowers[nextStored] ?: 0) + 1).coerceAtMost(5_000)
            trimSubMap(appFollowers, AdaptiveDictionaryStore.MAX_TRIGRAM_FOLLOWERS)
            trimOuterMap(appBiHead, AdaptiveDictionaryStore.MAX_PER_APP_BIGRAMS)
            trimOuterMap(perAppBigrams, AdaptiveDictionaryStore.MAX_APP_PROFILES)
        }
    }
    return true
}

internal fun AdaptiveDictionaryStore.recordAppWritingActionImpl(appPackage: String?, action: WritingAction, learningEnabled: Boolean, incognito: Boolean) = rwLock.write {
    if (!learningEnabled || incognito) return@write
    val pkg = appPackage?.trim()?.takeIf { it.isNotEmpty() } ?: return@write
    if (action in setOf(WritingAction.PROFESSIONAL, WritingAction.CASUAL, WritingAction.CONCISE, WritingAction.EMOTIVE)) {
        perAppTones.remove(pkg)
        perAppTones[pkg] = action.name
        trimOuterMap(perAppTones, AdaptiveDictionaryStore.MAX_APP_PROFILES)
        saveToDisk()
    }
}

internal fun AdaptiveDictionaryStore.preferredToneForAppImpl(appPackage: String?) : WritingAction? = rwLock.read {
    val pkg = appPackage?.trim()?.takeIf { it.isNotEmpty() } ?: return null
    perAppTones[pkg]?.let { raw ->
        return runCatching { WritingAction.valueOf(raw) }.getOrNull()
    }
    val lowerPkg = pkg.lowercase()
    return when {
        lowerPkg.contains("whatsapp") || lowerPkg.contains("telegram") ||
            lowerPkg.contains("signal") || lowerPkg.contains("discord") ||
            lowerPkg.contains("instagram") || lowerPkg.contains("messaging") -> WritingAction.CASUAL
        lowerPkg.contains("gm") || lowerPkg.contains("outlook") ||
            lowerPkg.contains("office") || lowerPkg.contains("teams") ||
            lowerPkg.contains("slack") || lowerPkg.contains("linkedin") -> WritingAction.PROFESSIONAL
        else -> null
    }
}

internal fun AdaptiveDictionaryStore.listSnippetsImpl() : List<TextSnippet> = rwLock.read {
    snippets.toList()
}

internal fun AdaptiveDictionaryStore.addOrUpdateSnippetImpl(trigger: String, title: String, body: String, existingId: String?) = rwLock.write {
    val cleanTrigger = trigger.trim().lowercase().let {
        if (it.startsWith("/")) it else "/$it"
    }
    val cleanTitle = title.trim().ifEmpty { cleanTrigger }
    val cleanBody = body.trim()
    if (cleanTrigger.length < 2 || cleanBody.isEmpty()) return@write

    val idx = if (existingId != null) snippets.indexOfFirst { it.id == existingId } else -1
    val item = TextSnippet(
        id = existingId ?: UUID.randomUUID().toString(),
        trigger = cleanTrigger,
        title = cleanTitle,
        body = cleanBody
    )
    if (idx >= 0) {
        snippets[idx] = item
    } else {
        snippets.removeAll { it.trigger.equals(cleanTrigger, ignoreCase = true) }
        snippets.add(0, item)
    }
    saveToDisk()
}

internal fun AdaptiveDictionaryStore.deleteSnippetImpl(id: String) = rwLock.write {
    snippets.removeAll { it.id == id }
    saveToDisk()
}

internal fun AdaptiveDictionaryStore.lookupSnippetImpl(token: String) : TextSnippet? = rwLock.read {
    val lower = token.trim().lowercase()
    if (lower.isEmpty()) return null
    return snippets.firstOrNull { it.trigger.equals(lower, ignoreCase = true) }
}

internal fun AdaptiveDictionaryStore.recordEmojiAfterWordImpl(word: String, emoji: String, learningEnabled: Boolean, incognito: Boolean) = rwLock.write {
    if (!learningEnabled || incognito) return@write
    val lower = word.trim().lowercase()
    val cleanEmoji = emoji.trim()
    if (lower.length < 2 || cleanEmoji.isEmpty()) return@write
    val map = learnedEmojis.getOrPut(lower) { linkedMapOf() }
    map[cleanEmoji] = ((map[cleanEmoji] ?: 0) + 1).coerceAtMost(500)
    trimSubMap(map, 6)
    trimOuterMap(learnedEmojis, 400)
    saveToDisk()
}

internal fun AdaptiveDictionaryStore.preferredEmojiForImpl(word: String) : String? = rwLock.read {
    val lower = word.trim().lowercase()
    return learnedEmojis[lower]?.maxByOrNull { it.value }?.key
}

internal fun AdaptiveDictionaryStore.recordRecentEmojiImpl(emoji: String, learningEnabled: Boolean, incognito: Boolean) = rwLock.write {
    if (!learningEnabled || incognito) return@write
    val clean = emoji.trim()
    if (clean.isEmpty()) return@write
    recentEmojis.remove(clean)
    recentEmojis.add(0, clean)
    while (recentEmojis.size > AdaptiveDictionaryStore.MAX_RECENT_EMOJIS) {
        recentEmojis.removeAt(recentEmojis.lastIndex)
    }
    val stripped = EmojiCatalog.stripSkinTone(clean)
    if (stripped != clean && EmojiCatalog.skinToneVariantsFor(stripped).isNotEmpty()) {
        recordEmojiSkinToneLocked(clean)
    }
    saveToDisk()
}

internal fun AdaptiveDictionaryStore.listRecentEmojisImpl() : List<String> = rwLock.read {
    recentEmojis.toList()
}

internal fun AdaptiveDictionaryStore.recordEmojiSkinToneImpl(emoji: String, incognito: Boolean) = rwLock.write {
    if (incognito) return@write
    if (recordEmojiSkinToneLocked(emoji)) {
        saveToDisk()
    }
}

internal fun AdaptiveDictionaryStore.recordEmojiSkinToneLocked(emoji: String): Boolean {
    val clean = emoji.trim()
    if (clean.isEmpty()) return false
    val base = EmojiCatalog.stripSkinTone(clean)
    if (EmojiCatalog.skinToneVariantsFor(base).isEmpty()) return false
    if (clean == base) {
        val removed = emojiSkinTones.remove(base) != null
        val removedVs = emojiSkinTones.remove(base.removeSuffix("\uFE0F")) != null
        return removed || removedVs
    }
    emojiSkinTones.remove(base)
    emojiSkinTones[base] = clean
    while (emojiSkinTones.size > AdaptiveDictionaryStore.MAX_SKIN_TONE_PREFS) {
        val oldest = emojiSkinTones.keys.firstOrNull() ?: break
        emojiSkinTones.remove(oldest)
    }
    return true
}

internal fun AdaptiveDictionaryStore.listEmojiSkinTonesImpl() : Map<String, String> = rwLock.read {
    emojiSkinTones.toMap()
}

internal fun AdaptiveDictionaryStore.recordChosenCorrectionImpl(
    mistypedWord: String,
    chosenWord: String,
    learningEnabled: Boolean,
    incognito: Boolean) = rwLock.write {
    if (!learningEnabled || incognito) return@write
    val rawLower = mistypedWord.trim().lowercase()
    val chosen = chosenWord.trim()
    if (rawLower.length < 2 || chosen.length < 2 || rawLower == chosen.lowercase()) return@write
    rejectedCorrections.remove(rawLower)
    rejectedCorrectionPairs.remove("$rawLower->${chosen.lowercase()}")
    val votes = touchOrPutLru(learnedCorrectionVotes, rawLower) { linkedMapOf() }
    votes[chosen] = ((votes[chosen] ?: 0) + 1).coerceAtMost(1_000)
    trimSubMap(votes, 4)
    trimOuterMap(learnedCorrectionVotes, AdaptiveDictionaryStore.MAX_LEARNED_CORRECTIONS)
    val bestChoice = votes.entries.maxByOrNull { it.value }?.key ?: chosen
    learnedCorrections.remove(rawLower)
    learnedCorrections[rawLower] = bestChoice
    if (learnedCorrections.size > AdaptiveDictionaryStore.MAX_LEARNED_CORRECTIONS) {
        val oldest = learnedCorrections.keys.firstOrNull()
        if (oldest != null) {
            learnedCorrections.remove(oldest)
            learnedCorrectionVotes.remove(oldest)
        }
    }
    saveToDisk()
}

internal fun AdaptiveDictionaryStore.preferredCorrectionForImpl(word: String) : String? = rwLock.read {
    val lower = word.trim().lowercase()
    if (lower in rejectedCorrections) return null
    val target = learnedCorrections[lower] ?: return null
    if ("$lower->${target.lowercase()}" in rejectedCorrectionPairs) return null
    return target
}
