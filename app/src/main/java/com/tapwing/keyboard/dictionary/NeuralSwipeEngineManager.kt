// SPDX-License-Identifier: GPL-3.0-or-later

package com.tapwing.keyboard.dictionary

import android.content.Context
import com.tapwing.keyboard.data.KeyboardLocales
import java.io.IOException
import java.security.MessageDigest
import kotlin.math.ln1p

/**
 * Lazily-loaded lifecycle manager for the bundled MIT `SKNN` v1 neural swipe model
 * (`assets/models/swipe-model.bin`, verified by exact byte size & SHA-256).
 *
 * Battery & privacy invariants:
 * - Never loaded from `TapwingInputMethodService.onCreate` or `onStartInputView`.
 * - Loaded strictly on first swipe for an enabled locale.
 * - Released immediately on `ACTION_SCREEN_OFF` via [unload].
 * - Zero network access (bundled in both `play` and `foss` flavors).
 * - Uses the exact same [decodeFused] fusion function for both live preview and commit.
 */
class NeuralSwipeEngineManager(
    private val bytesLoader: () -> ByteArray?,
    private val enabledLocales: Set<String> = DEFAULT_ENABLED_LOCALES
) {
    private val lock = Any()

    @Volatile
    private var runner: SknnSwipeModelRunner? = null

    @Volatile
    private var loadFailed: Boolean = false

    private val trieCache = object : LinkedHashMap<String, Pair<Int, SwipePrefixTrie>>(4, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, Pair<Int, SwipePrefixTrie>>?): Boolean =
            size > 2
    }

    val isLoaded: Boolean
        get() = runner != null

    fun isEnabledForLocale(locale: String): Boolean =
        KeyboardLocales.baseLang(locale) in enabledLocales

    fun unload() {
        synchronized(lock) {
            runner = null
            trieCache.clear()
        }
    }

    internal fun ensureLoaded(): SknnSwipeModelRunner? {
        runner?.let { return it }
        if (loadFailed) return null
        return synchronized(lock) {
            runner?.let { return@synchronized it }
            if (loadFailed) return@synchronized null
            val bytes = runCatching { bytesLoader() }.getOrNull()
            if (bytes == null || !verifyModelBytes(bytes)) {
                loadFailed = true
                return@synchronized null
            }
            val loaded = SknnSwipeModelRunner.loadFromBytes(bytes).getOrNull()
            if (loaded == null) {
                loadFailed = true
                return@synchronized null
            }
            runner = loaded
            loaded
        }
    }

    private fun trieForPack(locale: String, pack: LoadedDictionaryPack?): SwipePrefixTrie? {
        val base = KeyboardLocales.baseLang(locale)
        val expectedSize = pack?.wordFreq?.size ?: 0
        synchronized(lock) {
            val cached = trieCache[base]
            if (cached != null && cached.first == expectedSize) return cached.second
        }
        val entries: List<Pair<String, Double>> = if (pack != null && pack.wordFreq.isNotEmpty()) {
            // Tuned on disjoint FUTO swipe-5 splits: 80k covers 95.6% EN; 150k covers 91.1% DE
            // (inflected/compound German words benefit strongly from the larger tail).
            val cap = if (base == "de") MAX_TRIE_WORDS_DE else MAX_TRIE_WORDS
            pack.wordFreq.entries
                .sortedByDescending { it.value }
                .take(cap)
                .filterNot { (w, _) -> base == "de" && w.lowercase() in PRE_1996_GERMAN_SS_WORDS }
                .map { (w, freq) -> w to ln1p(freq.toDouble()) }
        } else {
            val idx = LanguageVocabularies.indexFor(base)
            idx.words.map { w ->
                val rank = idx.frequencyRank[w.lowercase()] ?: 500
                w.lowercase() to (10.0 - ln1p(rank.toDouble())).coerceAtLeast(0.5)
            }
        }
        val trie = SwipePrefixTrie.fromWeightedWords(entries, locale = base)
        synchronized(lock) {
            trieCache[base] = expectedSize to trie
        }
        return trie
    }

    /**
     * Unified neural + DTW + n-gram fusion entry point used for both live preview and commit.
     * Falls back seamlessly to geometric DTW whenever the locale is disabled/unsupported,
     * the neural runner is unavailable, or neural decoding throws/returns empty.
     */
    fun decodeFused(
        points: List<SwipePoint>,
        keyCenters: List<KeyCenter>,
        locale: String,
        previousWord: String? = null,
        previousTwoWord: String? = null,
        dictionaryStore: AdaptiveDictionaryStore? = null,
        secondaryLocales: List<String> = emptyList(),
        atSentenceStart: Boolean = false,
        offlinePack: LoadedDictionaryPack? = null,
        bigramTable: StaticNgramTable? = null,
        trigramTable: TrigramTable? = null,
        appPackage: String? = null,
        blockOffensiveWords: Boolean = true,
        forceNeuralForEval: Boolean = false
    ): List<String> {
        val dtwCandidates = SwipeGestureDecoder.decodeSwipe(
            points = points,
            keyCenters = keyCenters,
            locale = locale,
            previousWord = previousWord,
            dictionaryStore = dictionaryStore,
            secondaryLocales = secondaryLocales,
            atSentenceStart = atSentenceStart,
            offlinePack = offlinePack,
            previousTwoWord = previousTwoWord,
            appPackage = appPackage,
            blockOffensiveWords = blockOffensiveWords
        )
        val base = KeyboardLocales.baseLang(locale)
        if (!forceNeuralForEval && base !in enabledLocales) {
            return dtwCandidates
        }
        val activeRunner = ensureLoaded() ?: return dtwCandidates
        if (base !in activeRunner.supportedLocales) return dtwCandidates
        val trie = trieForPack(base, offlinePack) ?: return dtwCandidates

        val neuralDecoder = NeuralSwipeDecoder(
            runner = activeRunner,
            trieProvider = { trie },
            supportedLocales = activeRunner.supportedLocales
        )
        val neuralScored = runCatching {
            neuralDecoder.decodeWithScores(
                SwipeDecodeRequest(
                    points = points,
                    keyCenters = keyCenters,
                    locale = base,
                    maxResults = 5,
                    atSentenceStart = atSentenceStart,
                    previousWord = previousWord,
                    blockOffensiveWords = blockOffensiveWords
                )
            )
        }.getOrNull().orEmpty()
        if (neuralScored.isEmpty()) return dtwCandidates

        return fuseCandidates(
            neuralCandidates = neuralScored,
            dtwCandidates = dtwCandidates,
            previousWord = previousWord,
            previousTwoWord = previousTwoWord,
            bigramTable = bigramTable,
            trigramTable = trigramTable,
            offlinePack = offlinePack,
            locale = base
        )
    }

    companion object {
        const val ASSET_PATH = "models/swipe-model.bin"
        const val EXPECTED_SIZE_BYTES = 2_115_260L
        const val EXPECTED_SHA256 = "941272a7017229a73e07d1c0bd766757e739174db3a42fb622c26256b8c46110"
        private const val MAX_TRIE_WORDS = 80_000
        private const val MAX_TRIE_WORDS_DE = 150_000

        /**
         * Unambiguously pre-1996 German short-vowel `ß` spellings that should not outrank modern
         * `ss` spellings when `ß` collapses onto `s` in 26-key QWERTZ swipe decoding.
         * Legitimate `ß` words (Straße, Maße, Buße, groß, weiß, heiß, außer, Fuß, Gruß, Spaß) are kept.
         */
        internal val PRE_1996_GERMAN_SS_WORDS: Set<String> = setOf(
            "daß", "muß", "mußt", "mußte", "mußten", "mußtest", "mußtet",
            "müßte", "müßten", "müßtest", "müßtet", "müßen", "müßt",
            "läßt", "bißchen", "paß", "fluß", "kuß", "schloß", "haß",
            "faßt", "paßt", "haßt", "wußte", "wußten", "wüßte", "wüßten",
            "schluß", "laßt", "vergißt", "vermißt", "mißt", "küßt", "preßt", "meßt",
            "gewußt", "bewußt", "gewiß", "imbiß", "riß", "biß", "expreß"
        )

        /**
         * Enabled ONLY for languages verified to pass BOTH T1.5 gates:
         * - Top-1 >= +5 pp over geometric DTW
         * - p95 latency on JVM < 30 ms
         * Measured on `REAL_FUTO_EN` (n=300): +21.67 pp Top-1 (54.00% -> 75.67%, Top-3 84.67%), p95=13.56 ms.
         * Measured on `REAL_FUTO_DE` (n=300, MIT `swipe-5` QWERTZ): +18.00 pp Top-1 (59.00% -> 77.00%,
         * Top-3 70.67% -> 85.33%), p95=13.51 ms after umlaut/ß fallback & beam/prior/trie tuning.
         * `es`/`fr` remain disabled until real human swipe datasets pass the gate.
         */
        val DEFAULT_ENABLED_LOCALES: Set<String> = setOf("en", "de")

        fun verifyModelBytes(bytes: ByteArray): Boolean {
            if (bytes.size.toLong() != EXPECTED_SIZE_BYTES) return false
            val digest = MessageDigest.getInstance("SHA-256").digest(bytes)
            val hex = digest.joinToString("") { "%02x".format(it) }
            return hex == EXPECTED_SHA256
        }

        fun fuseCandidates(
            neuralCandidates: List<SwipeDecodeCandidate>,
            dtwCandidates: List<String>,
            previousWord: String? = null,
            previousTwoWord: String? = null,
            bigramTable: StaticNgramTable? = null,
            trigramTable: TrigramTable? = null,
            offlinePack: LoadedDictionaryPack? = null,
            locale: String = "en"
        ): List<String> {
            val base = KeyboardLocales.baseLang(locale)
            val scores = LinkedHashMap<String, Double>(12)
            val forms = LinkedHashMap<String, String>(12)

            val maxNeural = neuralCandidates.maxOfOrNull { it.score } ?: 0.0
            neuralCandidates.forEachIndexed { idx, cand ->
                val key = BundledDictionaryLoader.normalizeKey(cand.word, base)
                forms.putIfAbsent(key, cand.word)
                val rel = (cand.score - maxNeural).coerceIn(-6.0, 0.0)
                val rankBonus = (neuralCandidates.size - idx) * 0.25
                scores[key] = (scores[key] ?: 0.0) + 3.0 + rel * 0.45 + rankBonus
            }

            dtwCandidates.take(5).forEachIndexed { idx, word ->
                val key = BundledDictionaryLoader.normalizeKey(word, base)
                forms.putIfAbsent(key, word)
                val dtwBonus = (5 - idx) * 0.35
                scores[key] = (scores[key] ?: 0.0) + dtwBonus
            }

            val p1 = previousWord?.trim().orEmpty()
            val p2 = previousTwoWord?.trim().orEmpty()
            if (p1.isNotEmpty() && (trigramTable != null || bigramTable != null)) {
                for (key in scores.keys.toList()) {
                    val ctx = if (p2.isNotEmpty()) {
                        TrigramModel.backoffScore(p2, p1, key, trigramTable, bigramTable)
                    } else {
                        (bigramTable?.bigramScore(p1, key) ?: 0) * TrigramModel.BACKOFF_ALPHA
                    }
                    if (ctx > 0.0) {
                        scores[key] = (scores[key] ?: 0.0) + (ctx / 255.0) * 1.2
                    }
                }
            }

            // Preserve canonical casing from dictionary pack when available
            return scores.entries
                .sortedByDescending { it.value }
                .take(5)
                .map { (key, _) ->
                    val raw = forms.getValue(key)
                    if (raw.firstOrNull()?.isUpperCase() == true) raw
                    else offlinePack?.canonicalOf(key) ?: raw
                }
        }

        fun fromContext(context: Context): NeuralSwipeEngineManager {
            val appCtx = context.applicationContext ?: context
            return NeuralSwipeEngineManager(
                bytesLoader = {
                    try {
                        appCtx.assets.open(ASSET_PATH).use { it.readBytes() }
                    } catch (_: IOException) {
                        null
                    }
                }
            )
        }
    }
}
