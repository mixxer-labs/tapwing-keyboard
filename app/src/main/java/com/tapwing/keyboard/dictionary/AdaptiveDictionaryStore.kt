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

data class DictionaryStats(
    val customWordCount: Int,
    val shortcutCount: Int,
    val snippetCount: Int = 0,
    val learnedWordCount: Int,
    val learnedBigramCount: Int,
    val learnedTrigramCount: Int = 0,
    val perAppProfileCount: Int = 0,
    val rejectedCount: Int,
    val voiceCorrectionCount: Int = 0
)

data class ImportSummary(
    val addedWords: Int,
    val addedShortcuts: Int,
    val sourceFormat: String = "text"
)

/**
 * Persistent custom dictionary & adaptive typing-learning store.
 * Learns unigrams, bigrams, trigrams, recency order, emoji habits, personal smart-fill entities,
 * per-app preferences, and rejected autocorrections while strictly separating sentence-start
 * capitalization from mid-sentence casing so words like "und" are never erroneously capitalized mid-sentence.
 */
class AdaptiveDictionaryStore(
    internal val storageFile: File?,
    internal val synchronousPersistence: Boolean = true,
    internal val codec: com.tapwing.keyboard.data.TextEncryptionCodec = com.tapwing.keyboard.data.PlaintextPassThroughCodec
) {

    internal val rwLock = ReentrantReadWriteLock()
    internal val isLoaded = AtomicBoolean(false)

    internal val customWords = linkedMapOf<String, Int>()
    internal val customWordsLower = linkedMapOf<String, String>()
    internal val shortcuts = linkedMapOf<String, String>()
    internal val entryLocales = linkedMapOf<String, String>()

    internal val learnedUnigrams = linkedMapOf<String, Int>()
    internal val learnedUnigramsLower = linkedMapOf<String, String>()
    internal val index = DictionaryIndex()
    // Tracks mid-sentence exact casing counts: lowercase -> (exactForm -> count)
    internal val midSentenceCaseCounts = linkedMapOf<String, LinkedHashMap<String, Int>>()
    // Monotonic order index for recency weighting
    internal val wordRecency = linkedMapOf<String, Long>()
    internal var recencyClock: Long = 0L

    internal val learnedBigrams = linkedMapOf<String, LinkedHashMap<String, Int>>()
    internal val learnedTrigrams = linkedMapOf<String, LinkedHashMap<String, Int>>()
    internal val sentenceStartWords = linkedMapOf<String, Int>()
    internal val perAppSentenceStarts = linkedMapOf<String, LinkedHashMap<String, Int>>()
    // Tracks per-word language observations: lowerWord -> (baseLang -> count) for clean bilingual DE/EN separation
    internal val learnedWordLocales = linkedMapOf<String, LinkedHashMap<String, Int>>()
    internal val learnedEmojis = linkedMapOf<String, LinkedHashMap<String, Int>>()
    internal val perAppUnigrams = linkedMapOf<String, LinkedHashMap<String, Int>>()
    internal val perAppBigrams = linkedMapOf<String, LinkedHashMap<String, LinkedHashMap<String, Int>>>()
    internal val perAppTones = linkedMapOf<String, String>()
    internal val emojiSkinTones = linkedMapOf<String, String>()
    internal val learnedCorrections = linkedMapOf<String, String>()
    // Tracks frequency of personal typo corrections: mistypedLower -> (chosenWord -> count)
    internal val learnedCorrectionVotes = linkedMapOf<String, LinkedHashMap<String, Int>>()
    internal val voiceCorrections = linkedMapOf<String, String>()
    internal val recentEmojis = mutableListOf<String>()
    internal val snippets = mutableListOf<TextSnippet>()
    internal val rejectedCorrections = linkedSetOf<String>()
    internal val rejectedCorrectionPairs = linkedSetOf<String>()
    internal val blockedWords = linkedSetOf<String>()
    internal val profileLearningStore = ProfileLearningStore(
        maxValuesPerType = MAX_PROFILE_VALUES_PER_TYPE,
        maxAppProfiles = MAX_APP_PROFILES
    )
    internal val persistenceState = DictionaryPersistenceState(
        customWords = customWords,
        customWordsLower = customWordsLower,
        shortcuts = shortcuts,
        entryLocales = entryLocales,
        learnedUnigrams = learnedUnigrams,
        learnedUnigramsLower = learnedUnigramsLower,
        midSentenceCaseCounts = midSentenceCaseCounts,
        wordRecency = wordRecency,
        learnedBigrams = learnedBigrams,
        learnedTrigrams = learnedTrigrams,
        sentenceStartWords = sentenceStartWords,
        perAppSentenceStarts = perAppSentenceStarts,
        learnedWordLocales = learnedWordLocales,
        learnedEmojis = learnedEmojis,
        perAppUnigrams = perAppUnigrams,
        perAppBigrams = perAppBigrams,
        perAppTones = perAppTones,
        emojiSkinTones = emojiSkinTones,
        learnedCorrections = learnedCorrections,
        learnedCorrectionVotes = learnedCorrectionVotes,
        voiceCorrections = voiceCorrections,
        recentEmojis = recentEmojis,
        snippets = snippets,
        rejectedCorrections = rejectedCorrections,
        rejectedCorrectionPairs = rejectedCorrectionPairs,
        blockedWords = blockedWords,
        profileLearningStore = profileLearningStore
    )

    @Volatile
    internal var lastLoadedModMs: Long = -1L
    @Volatile
    internal var dirty: Boolean = false
    internal var pendingFlush: java.util.concurrent.ScheduledFuture<*>? = null

    init {
        seedDefaultShortcutsIfEmpty()
        seedDefaultSnippetsIfEmpty()
        if (synchronousPersistence || storageFile == null) {
            loadFromDisk(mergeWithExisting = false)
            isLoaded.set(true)
        } else {
            ioExecutor.execute {
                loadFromDisk(mergeWithExisting = true)
                isLoaded.set(true)
            }
        }
    }

    internal fun indexWord(word: String) = index.indexWord(word)

    internal fun unindexWord(word: String) = index.unindexWord(word)

    internal fun rebuildPrefixIndex() = index.rebuild(customWords.keys, learnedUnigrams.keys)

    /**
     * O(1) spatial swipe candidate lookup across custom + learned words using folded (first, last) keys.
     */
    fun swipeCandidatesForBuckets(bucketKeys: IntArray): List<String> = rwLock.read {
        index.swipeCandidatesForBuckets(bucketKeys)
    }

    /**
     * O(1) SymSpell 1-delete candidate lookup over custom + learned words,
     * avoiding full 8,000-word set copies on every keystroke.
     */
    fun symSpellCandidates(lowerQuery: String, limit: Int = 32): List<String> = rwLock.read {
        index.symSpellCandidates(lowerQuery, customWordsLower, learnedUnigramsLower, limit)
    }

    fun reloadIfModifiedOnDisk() {
        if (dirty) return
        val file = storageFile ?: return
        if (!file.isFile) return
        val mod = file.lastModified()
        if (mod != lastLoadedModMs) {
            loadFromDisk(mergeWithExisting = false)
            isLoaded.set(true)
        }
    }

    fun importText(rawContent: String): ImportSummary = rwLock.write {
        return mergeParsed(CustomDictionaryParser.parse(rawContent))
    }

    fun importBytes(bytes: ByteArray): ImportSummary = rwLock.write {
        return mergeParsed(CustomDictionaryParser.parseBytes(bytes))
    }

    fun importStream(inputStream: InputStream): ImportSummary = rwLock.write {
        return mergeParsed(CustomDictionaryParser.parseStream(inputStream))
    }

    internal fun mergeParsed(parsed: ParsedDictionaryImport): ImportSummary {
        var wordsAdded = 0
        var shortcutsAdded = 0

        parsed.words.forEach { (word, weight) ->
            val clean = word.trim()
            if (clean.isNotEmpty()) {
                val prev = customWords[clean]
                if (prev == null) wordsAdded++
                customWords[clean] = maxOf(prev ?: 0, weight.coerceIn(1, 10_000))
                customWordsLower[clean.lowercase()] = clean
                indexWord(clean)
            }
        }

        parsed.shortcuts.forEach { (trigger, expansion) ->
            val t = trigger.trim().lowercase()
            val e = expansion.trim()
            if (t.isNotEmpty() && e.isNotEmpty()) {
                if (!shortcuts.containsKey(t)) shortcutsAdded++
                shortcuts[t] = e
            }
        }

        parsed.locales.forEach { (key, localeTag) ->
            val k = key.trim().lowercase()
            val loc = localeTag.trim()
            if (k.isNotEmpty() && loc.isNotEmpty()) {
                entryLocales[k] = loc
            }
        }

        saveToDisk()
        return ImportSummary(
            addedWords = wordsAdded,
            addedShortcuts = shortcutsAdded,
            sourceFormat = parsed.sourceFormat
        )
    }

    fun addCustomWord(word: String, weight: Int = 20) = rwLock.write {
        val clean = word.trim()
        if (clean.length < 2) return@write
        customWords[clean] = maxOf(customWords[clean] ?: 0, weight)
        customWordsLower[clean.lowercase()] = clean
        indexWord(clean)
        saveToDisk()
    }

    fun removeCustomWord(word: String) = rwLock.write {
        customWords.remove(word)
        customWordsLower.remove(word.lowercase())
        if (!learnedUnigrams.containsKey(word)) unindexWord(word)
        saveToDisk()
    }

    fun addShortcut(trigger: String, expansion: String) = rwLock.write {
        val t = trigger.trim().lowercase()
        val e = expansion.trim()
        if (t.isEmpty() || e.isEmpty()) return@write
        shortcuts[t] = e
        saveToDisk()
    }

    fun removeShortcut(trigger: String) = rwLock.write {
        shortcuts.remove(trigger.lowercase())
        saveToDisk()
    }

    fun recordTypedWord(
        word: String,
        previousWord: String?,
        learningEnabled: Boolean,
        incognito: Boolean,
        previousTwoWord: String? = null,
        wasSentenceStart: Boolean = false,
        locale: String = "de",
        appPackage: String? = null
    ) = recordTypedWordImpl(word, previousWord, learningEnabled, incognito, previousTwoWord, wasSentenceStart, locale, appPackage)

    fun recordAppWritingAction(appPackage: String?, action: WritingAction, learningEnabled: Boolean, incognito: Boolean) = recordAppWritingActionImpl(appPackage, action, learningEnabled, incognito)

    fun preferredToneForApp(appPackage: String?): WritingAction? = preferredToneForAppImpl(appPackage)

    fun listSnippets(): List<TextSnippet> = listSnippetsImpl()

    fun addOrUpdateSnippet(trigger: String, title: String, body: String, existingId: String? = null) = addOrUpdateSnippetImpl(trigger, title, body, existingId)

    fun deleteSnippet(id: String) = deleteSnippetImpl(id)

    fun lookupSnippet(token: String): TextSnippet? = lookupSnippetImpl(token)

    fun recordEmojiAfterWord(word: String, emoji: String, learningEnabled: Boolean, incognito: Boolean) = recordEmojiAfterWordImpl(word, emoji, learningEnabled, incognito)

    fun preferredEmojiFor(word: String): String? = preferredEmojiForImpl(word)

    fun recordRecentEmoji(emoji: String, learningEnabled: Boolean, incognito: Boolean) = recordRecentEmojiImpl(emoji, learningEnabled, incognito)

    fun listRecentEmojis(): List<String> = listRecentEmojisImpl()

    fun recordEmojiSkinTone(emoji: String, incognito: Boolean) = recordEmojiSkinToneImpl(emoji, incognito)

    fun listEmojiSkinTones(): Map<String, String> = listEmojiSkinTonesImpl()

    fun recordChosenCorrection(
        mistypedWord: String,
        chosenWord: String,
        learningEnabled: Boolean,
        incognito: Boolean
    ) = recordChosenCorrectionImpl(mistypedWord, chosenWord, learningEnabled, incognito)

    fun preferredCorrectionFor(word: String): String? = preferredCorrectionForImpl(word)

    fun recordVoiceCorrection(
        heardWord: String,
        correctedWord: String,
        learningEnabled: Boolean,
        incognito: Boolean,
        previousWord: String? = null
    ) = recordVoiceCorrectionImpl(heardWord, correctedWord, learningEnabled, incognito, previousWord)

    fun preferredVoiceCorrectionFor(word: String): String? = preferredVoiceCorrectionForImpl(word)

    fun listVoiceCorrections(): List<Pair<String, String>> = listVoiceCorrectionsImpl()

    fun removeVoiceCorrection(heardWord: String) = removeVoiceCorrectionImpl(heardWord)

    fun wordLanguageAffinity(word: String, baseLang: String): Double? = wordLanguageAffinityImpl(word, baseLang)

    fun dominantLanguageFor(word: String): String? = dominantLanguageForImpl(word)

    fun topCustomHotwordsForVoice(limit: Int = 25): Set<String> = topCustomHotwordsForVoiceImpl(limit)

    fun topVocabularyForVoice(appPackage: String? = null, limit: Int = 30): Set<String> = topVocabularyForVoiceImpl(appPackage, limit)

    fun bestFuzzyCustomMatch(word: String, locale: String): String? = bestFuzzyCustomMatchImpl(word, locale)

    fun recordTextBatch(
        text: String,
        learningEnabled: Boolean,
        incognito: Boolean,
        locale: String = "de",
        appPackage: String? = null
    ) = recordTextBatchImpl(text, learningEnabled, incognito, locale, appPackage)

    fun recordCorrectionRejected(
        originalWord: String,
        learningEnabled: Boolean,
        incognito: Boolean,
        rejectedTarget: String? = null
    ) = recordCorrectionRejectedImpl(originalWord, learningEnabled, incognito, rejectedTarget)

    fun rollbackAutoLearnedCorrection(
        targetWord: String,
        previousWord: String? = null,
        previousTwoWord: String? = null,
        appPackage: String? = null
    ) = rollbackAutoLearnedCorrectionImpl(targetWord, previousWord, previousTwoWord, appPackage)

    fun unrejectCorrection(word: String) = unrejectCorrectionImpl(word)

    fun removeLearnedWord(word: String) = removeLearnedWordImpl(word)

    fun forgetLearnedWordOnly(word: String) = forgetLearnedWordOnlyImpl(word)

    fun isBlockedWord(word: String): Boolean = isBlockedWordImpl(word)

    fun unblockWord(word: String) = unblockWordImpl(word)

    fun isKnownWord(word: String): Boolean = isKnownWordImpl(word)

    fun canonicalMidSentenceCasingFor(word: String, locale: String): String? = canonicalMidSentenceCasingForImpl(word, locale)

    fun lookupShortcut(token: String, locale: String): String? = lookupShortcutImpl(token, locale)

    fun rankedPrefixCandidates(
        prefix: String,
        limit: Int = 5,
        previousWord: String? = null,
        previousTwoWord: String? = null,
        atSentenceStart: Boolean = false,
        appPackage: String? = null,
        locale: String? = null
    ): List<String> = rankedPrefixCandidatesImpl(prefix, limit, previousWord, previousTwoWord, atSentenceStart, appPackage, locale)

    fun recordLearnedProfileValue(
        fieldType: SmartFieldType,
        rawValue: String,
        appPackage: String? = null,
        learningEnabled: Boolean = true,
        incognito: Boolean = false
    ) = recordLearnedProfileValueImpl(fieldType, rawValue, appPackage, learningEnabled, incognito)

    fun recordProfileSelection(
        fieldType: SmartFieldType,
        value: String,
        appPackage: String? = null,
        learningEnabled: Boolean = true,
        incognito: Boolean = false
    ) = recordProfileSelectionImpl(fieldType, value, appPackage, learningEnabled, incognito)

    fun suggestProfileValues(
        fieldType: SmartFieldType,
        profile: PersonalProfile?,
        locale: String,
        prefix: String = "",
        appPackage: String? = null,
        limit: Int = 3
    ): List<String> = suggestProfileValuesImpl(fieldType, profile, locale, prefix, appPackage, limit)

    fun listLearnedProfileValues(): Map<SmartFieldType, List<String>> = listLearnedProfileValuesImpl()

    fun removeLearnedProfileValue(fieldType: SmartFieldType, value: String) = removeLearnedProfileValueImpl(fieldType, value)

    fun clearAllLearnedProfileValues() = clearAllLearnedProfileValuesImpl()

    fun allKnownVocabularyWords(): Set<String> = allKnownVocabularyWordsImpl()

    fun wordScore(word: String): Int = wordScoreImpl(word)

    fun predictNextWords(
        previousWord: String,
        limit: Int = 3,
        previousTwoWord: String? = null,
        appPackage: String? = null,
        locale: String? = null
    ): List<String> = predictNextWordsImpl(previousWord, limit, previousTwoWord, appPackage, locale)

    fun predictNextWordsScored(
        previousWord: String,
        limit: Int = 3,
        previousTwoWord: String? = null,
        appPackage: String? = null,
        locale: String? = null
    ): List<Pair<String, Double>> = predictNextWordsScoredImpl(previousWord, limit, previousTwoWord, appPackage, locale)

    fun predictSentenceStartWords(
        limit: Int = 3,
        appPackage: String? = null,
        locale: String? = null
    ): List<String> = predictSentenceStartWordsImpl(limit, appPackage, locale)

    fun listCustomWords(): List<Pair<String, Int>> = listCustomWordsImpl()

    fun listTopLearnedWords(limit: Int = 40): List<Pair<String, Int>> = listTopLearnedWordsImpl(limit)

    fun listRejectedCorrections(): List<String> = listRejectedCorrectionsImpl()

    fun listShortcuts(): List<Pair<String, String>> = listShortcutsImpl()

    fun exportJson(): String = exportJsonImpl()

    internal fun exportFullSnapshotJson(): String = exportFullSnapshotJsonImpl()

    internal fun replaceFromFullSnapshotJson(rawJson: String): Boolean = replaceFromFullSnapshotJsonImpl(rawJson)

    fun restoreFromExportJson(rawJson: String): Boolean = restoreFromExportJsonImpl(rawJson)

    fun exportGboardTsv(defaultLocaleTag: String = "de-DE"): String = exportGboardTsvImpl(defaultLocaleTag)

    fun exportGboardZip(outputStream: OutputStream, defaultLocaleTag: String = "de-DE"): Int = exportGboardZipImpl(outputStream, defaultLocaleTag)

    fun clearLearnedData() = clearLearnedDataImpl()

    fun clearAllData() = clearAllDataImpl()

    fun clearCustomWords() = clearCustomWordsImpl()

    fun stats(): DictionaryStats = statsImpl()

    fun flush() = flushImpl()

    companion object {
        internal const val PERSIST_DEBOUNCE_MS = 1_500L
        internal const val MAX_UNIGRAMS = 8_000
        internal const val MAX_BIGRAM_HEADS = 3_000
        internal const val MAX_FOLLOWERS_PER_HEAD = 30
        internal const val MAX_TRIGRAM_CONTEXTS = 2_000
        internal const val MAX_TRIGRAM_FOLLOWERS = 15
        internal const val MAX_SENTENCE_START_WORDS = 300
        internal const val MAX_APP_PROFILES = 40
        internal const val MAX_PER_APP_WORDS = 200
        internal const val MAX_PER_APP_BIGRAMS = 250
        internal const val MAX_LEARNED_CORRECTIONS = 300
        internal const val MAX_VOICE_CORRECTIONS = 300
        internal const val MAX_RECENT_EMOJIS = 28
        internal const val MAX_SKIN_TONE_PREFS = 128
        internal const val MAX_PROFILE_VALUES_PER_TYPE = 6

        internal val BATCH_SENTENCE_SPLIT_REGEX = Regex("""[.!?\n]+""")
        internal val BATCH_WORD_REGEX = Regex("""[\p{L}][\p{L}'-]*""")
        internal val TRAILING_INFLECTION_CHARS = setOf('a', 'e', 'i', 'l', 'n', 'r', 's')
        internal val PROTECTED_DISTINCT_WORDS = setOf(
            // Confusable proper names & everyday German/English nouns/adjectives (Issues #108, #202)
            "manuel", "mandel", "mangel", "mängel", "mantel", "mäntel", "handel", "wandel",
            "manuell", "manuelle", "manuellen", "manueller", "manuelles",
            "manual", "manuals", "almond", "almonds", "mandate", "manner",
            "manuela", "emanuel", "daniel", "daniela", "martin", "martina", "stefan", "stefanie",
            "michael", "michaela", "christian", "christiane", "thomas", "lukas", "julia", "julius",
            "tobias", "florian", "andreas", "sebastian", "alexander", "alexandra", "katharina",
            "wieder", "wider", "seite", "saite", "mahlen", "malen", "wagen", "waagen",
            "stadt", "staat", "leere", "lehre", "weise", "waise", "mine", "miene",
            "style", "stile"
        )

        internal val ioExecutor = java.util.concurrent.Executors.newSingleThreadScheduledExecutor { r ->
            Thread(r, "tapwing-dict-io").apply { isDaemon = true }
        }
        internal val stores = mutableMapOf<String, AdaptiveDictionaryStore>()

        internal const val DICT_FILE_NAME = "tapwing_dictionary_state.json"

        @Synchronized
        fun createForContext(context: Context): AdaptiveDictionaryStore {
            val appCtx = context.applicationContext
            // Learned words, bigrams, and profile values contain sensitive user text and MUST live
            // in Credential-Encrypted storage (unavailable before device unlock / Direct Boot).
            if (!com.tapwing.keyboard.data.TapwingPreferencesRepository.isUserUnlocked(appCtx)) {
                return AdaptiveDictionaryStore(storageFile = null, synchronousPersistence = false)
            }
            val ceFile = File(appCtx.filesDir, DICT_FILE_NAME)
            runCatching {
                val deCtx = ContextCompat.createDeviceProtectedStorageContext(appCtx)
                if (deCtx != null && deCtx.filesDir != appCtx.filesDir) {
                    val legacyDeFile = File(deCtx.filesDir, DICT_FILE_NAME)
                    if (legacyDeFile.isFile) {
                        com.tapwing.keyboard.data.StorageMigration.migrateDeFileToCe(legacyDeFile, ceFile)
                    }
                }
            }
            return stores.getOrPut(ceFile.absolutePath) {
                AdaptiveDictionaryStore(
                    storageFile = ceFile,
                    synchronousPersistence = false,
                    codec = com.tapwing.keyboard.data.AndroidKeyStoreFileCodec("tapwing_dictionary_v1")
                )
            }
        }
    }
}
