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

internal fun AdaptiveDictionaryStore.listCustomWordsImpl() : List<Pair<String, Int>> = rwLock.read {
    customWords.entries.sortedByDescending { it.value }.map { it.key to it.value }
}

internal fun AdaptiveDictionaryStore.listTopLearnedWordsImpl(limit: Int) : List<Pair<String, Int>> = rwLock.read {
    learnedUnigrams.entries.sortedByDescending { it.value }.take(limit).map { it.key to it.value }
}

internal fun AdaptiveDictionaryStore.listRejectedCorrectionsImpl() : List<String> = rwLock.read {
    rejectedCorrections.sorted()
}

internal fun AdaptiveDictionaryStore.listShortcutsImpl() : List<Pair<String, String>> = rwLock.read {
    shortcuts.entries.sortedBy { it.key }.map { it.key to it.value }
}

internal fun AdaptiveDictionaryStore.exportJsonImpl() : String = rwLock.read {
    DictionaryPersistenceCodec.exportJson(persistenceState)
}

/** Captures a full in-memory snapshot (including snippets & learned maps) for atomic backup rollback. */
internal fun AdaptiveDictionaryStore.exportFullSnapshotJsonImpl() : String = rwLock.read {
    DictionaryPersistenceCodec.serializeState(persistenceState, recencyClock)
}

/** Replaces dictionary state completely from a snapshot created by [exportFullSnapshotJson]. */
internal fun AdaptiveDictionaryStore.replaceFromFullSnapshotJsonImpl(rawJson: String) : Boolean = rwLock.write {
    val root = runCatching { org.json.JSONObject(rawJson) }.getOrNull() ?: return@write false
    runCatching {
        recencyClock = DictionaryPersistenceCodec.loadFromJson(
            root = root,
            state = persistenceState,
            mergeWithExisting = false,
            seedDefaultShortcuts = ::seedDefaultShortcutsIfEmpty,
            seedDefaultSnippets = ::seedDefaultSnippetsIfEmpty
        )
        rebuildPrefixIndex()
        saveToDisk()
        true
    }.getOrDefault(false)
}

/** Restores a dictionary exported via [exportJson] (e.g. from a full backup), merging with existing data. */
internal fun AdaptiveDictionaryStore.restoreFromExportJsonImpl(rawJson: String) : Boolean = rwLock.write {
    val root = runCatching { org.json.JSONObject(rawJson) }.getOrNull() ?: return@write false
    runCatching {
        recencyClock = DictionaryPersistenceCodec.loadFromJson(
            root = root,
            state = persistenceState,
            mergeWithExisting = true,
            seedDefaultShortcuts = ::seedDefaultShortcutsIfEmpty,
            seedDefaultSnippets = ::seedDefaultSnippetsIfEmpty
        )
        rebuildPrefixIndex()
        saveToDisk()
        true
    }.getOrDefault(false)
}

internal fun AdaptiveDictionaryStore.exportGboardTsvImpl(defaultLocaleTag: String) : String = rwLock.read {
    DictionaryPersistenceCodec.exportGboardTsv(persistenceState, defaultLocaleTag)
}

internal fun AdaptiveDictionaryStore.exportGboardZipImpl(outputStream: OutputStream, defaultLocaleTag: String) : Int = rwLock.read {
    DictionaryPersistenceCodec.exportGboardZip(persistenceState, outputStream, defaultLocaleTag)
}

internal fun AdaptiveDictionaryStore.clearLearnedDataImpl() = rwLock.write {
    learnedUnigrams.clear()
    learnedUnigramsLower.clear()
    midSentenceCaseCounts.clear()
    wordRecency.clear()
    recencyClock = 0L
    learnedBigrams.clear()
    learnedTrigrams.clear()
    sentenceStartWords.clear()
    perAppSentenceStarts.clear()
    learnedWordLocales.clear()
    learnedEmojis.clear()
    perAppUnigrams.clear()
    perAppBigrams.clear()
    perAppTones.clear()
    emojiSkinTones.clear()
    learnedCorrections.clear()
    learnedCorrectionVotes.clear()
    voiceCorrections.clear()
    recentEmojis.clear()
    rejectedCorrections.clear()
    rejectedCorrectionPairs.clear()
    blockedWords.clear()
    profileLearningStore.clear()
    rebuildPrefixIndex()
    saveToDisk()
}

/** Clears ALL custom words, shortcuts, snippets, and learned data (for full local data wipe). */
internal fun AdaptiveDictionaryStore.clearAllDataImpl() {
    val json = rwLock.write {
        pendingFlush?.cancel(false)
        pendingFlush = null
        customWords.clear()
        customWordsLower.clear()
        shortcuts.clear()
        entryLocales.clear()
        snippets.clear()
        learnedUnigrams.clear()
        learnedUnigramsLower.clear()
        midSentenceCaseCounts.clear()
        wordRecency.clear()
        recencyClock = 0L
        learnedBigrams.clear()
        learnedTrigrams.clear()
        sentenceStartWords.clear()
        perAppSentenceStarts.clear()
        learnedWordLocales.clear()
        learnedEmojis.clear()
        perAppUnigrams.clear()
        perAppBigrams.clear()
        perAppTones.clear()
        emojiSkinTones.clear()
        learnedCorrections.clear()
        learnedCorrectionVotes.clear()
        voiceCorrections.clear()
        recentEmojis.clear()
        rejectedCorrections.clear()
        rejectedCorrectionPairs.clear()
        blockedWords.clear()
        profileLearningStore.clear()
        rebuildPrefixIndex()
        dirty = false
        serializeStateLocked()
    }
    storageFile?.let { file ->
        writeSnapshot(file, json)
    }
}

internal fun AdaptiveDictionaryStore.clearCustomWordsImpl() = rwLock.write {
    customWords.clear()
    customWordsLower.clear()
    val shortcutKeys = shortcuts.keys
    entryLocales.keys.retainAll { it in shortcutKeys }
    rebuildPrefixIndex()
    saveToDisk()
}

internal fun AdaptiveDictionaryStore.statsImpl() : DictionaryStats = rwLock.read {
    val bigramPairs = learnedBigrams.values.sumOf { it.size }
    val trigramPairs = learnedTrigrams.values.sumOf { it.size }
    return DictionaryStats(
        customWordCount = customWords.size,
        shortcutCount = shortcuts.size,
        snippetCount = snippets.size,
        learnedWordCount = learnedUnigrams.size,
        learnedBigramCount = bigramPairs,
        learnedTrigramCount = trigramPairs,
        perAppProfileCount = perAppUnigrams.size,
        rejectedCount = rejectedCorrections.size,
        voiceCorrectionCount = voiceCorrections.size
    )
}

internal fun AdaptiveDictionaryStore.seedDefaultShortcutsIfEmpty() {
    if (shortcuts.isEmpty()) {
        shortcuts["mfg"] = "Mit freundlichen Grüßen"
        shortcuts["lg"] = "Liebe Grüße"
        shortcuts["vg"] = "Viele Grüße"
        shortcuts["br"] = "Best regards"
        shortcuts["omw"] = "On my way!"
    }
}

internal fun AdaptiveDictionaryStore.seedDefaultSnippetsIfEmpty() {
    if (snippets.isEmpty()) {
        snippets += TextSnippet(
            id = "default_sig",
            trigger = "/sig",
            title = "Signatur",
            body = "Viele Grüße\n{NAME}\n{EMAIL}"
        )
        snippets += TextSnippet(
            id = "default_termin",
            trigger = "/termin",
            title = "Termin-Vorschlag",
            body = "Hallo,\nwie wäre es am {WOCHENTAG}, {DATUM} um {ZEIT} Uhr?\nViele Grüße\n{NAME}"
        )
        snippets += TextSnippet(
            id = "default_meeting_en",
            trigger = "/meet",
            title = "Meeting Reply (EN)",
            body = "Hi,\nLet's connect on {DATE} ({WEEK}) at {TIME}.\nBest,\n{NAME}"
        )
    }
}

internal fun AdaptiveDictionaryStore.trimUnigramsIfNeeded() {
    if (learnedUnigrams.size <= AdaptiveDictionaryStore.MAX_UNIGRAMS) return
    val maxClock = maxOf(1L, recencyClock)
    // LFU + LRU hybrid eviction: protect recently typed personal words even if count is still low.
    val toRemove = learnedUnigrams.entries
        .sortedBy { (word, count) ->
            val rec = wordRecency[word.lowercase()] ?: 0L
            count * 10L + (rec * 25L / maxClock)
        }
        .take(learnedUnigrams.size - AdaptiveDictionaryStore.MAX_UNIGRAMS)
        .map { it.key }
    toRemove.forEach { key ->
        learnedUnigrams.remove(key)
        if (!customWords.containsKey(key)) unindexWord(key)
        val lower = key.lowercase()
        learnedUnigramsLower.remove(lower)
        midSentenceCaseCounts.remove(lower)
        wordRecency.remove(lower)
        learnedWordLocales.remove(lower)
    }
}

internal inline fun <K, V> touchOrPutLru(map: LinkedHashMap<K, V>, key: K, create: () -> V): V {
    val existing = map.remove(key)
    val value = existing ?: create()
    map[key] = value
    return value
}

internal fun AdaptiveDictionaryStore.loadFromDisk(mergeWithExisting: Boolean = false) {
    val file = storageFile ?: return
    if (!file.isFile) return
    val decoded = com.tapwing.keyboard.data.EncryptedFileStore.readDecrypted(file, codec) ?: return
    val root = runCatching { JSONObject(decoded.plaintext) }.getOrNull() ?: return
    val modMs = file.lastModified()
    rwLock.write {
        runCatching {
            recencyClock = DictionaryPersistenceCodec.loadFromJson(
                root = root,
                state = persistenceState,
                mergeWithExisting = mergeWithExisting,
                seedDefaultShortcuts = ::seedDefaultShortcutsIfEmpty,
                seedDefaultSnippets = ::seedDefaultSnippetsIfEmpty
            )
            rebuildPrefixIndex()
            lastLoadedModMs = modMs
        }
    }
    if (decoded.wasLegacyPlaintext) {
        saveToDisk()
    }
}

internal fun AdaptiveDictionaryStore.flushImpl() {
    val file = storageFile ?: return
    val json: String? = rwLock.write {
        pendingFlush?.cancel(false)
        pendingFlush = null
        if (!dirty) return@write null
        dirty = false
        serializeStateLocked()
    }
    if (json != null) {
        writeSnapshot(file, json)
    }
}

internal fun AdaptiveDictionaryStore.saveToDisk() {
    val file = storageFile ?: return
    dirty = true
    if (synchronousPersistence) {
        pendingFlush?.cancel(false)
        pendingFlush = null
        val json = serializeStateLocked()
        dirty = false
        writeSnapshot(file, json)
        return
    }
    pendingFlush?.cancel(false)
    pendingFlush = AdaptiveDictionaryStore.ioExecutor.schedule({
        val json = rwLock.read {
            if (!dirty) return@schedule
            dirty = false
            serializeStateLocked()
        }
        writeSnapshot(file, json)
    }, AdaptiveDictionaryStore.PERSIST_DEBOUNCE_MS, java.util.concurrent.TimeUnit.MILLISECONDS)
}

internal fun AdaptiveDictionaryStore.writeSnapshot(file: File, json: String) {
    if (com.tapwing.keyboard.data.EncryptedFileStore.writeEncryptedAtomically(file, json, codec, tempPrefix = "dict-")) {
        lastLoadedModMs = file.lastModified()
    }
}

internal fun AdaptiveDictionaryStore.serializeStateLocked(): String =
    DictionaryPersistenceCodec.serializeState(persistenceState, recencyClock)
