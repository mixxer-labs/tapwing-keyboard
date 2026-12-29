// SPDX-License-Identifier: GPL-3.0-or-later

package com.tapwing.keyboard.dictionary

import com.tapwing.keyboard.data.KeyboardLocales
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import java.util.Locale
import kotlin.math.exp
import kotlin.math.ln
import kotlin.math.pow


/**
 * Request passed to a [SwipeDecoderBackend].
 *
 * Implementations must treat [points] and [previousWord] as ephemeral in-memory input:
 * never persist, log, or transmit them (safe for `privateEditor`, `incognitoMode`, and
 * `IME_FLAG_NO_PERSONALIZED_LEARNING`).
 */
data class SwipeDecodeRequest(
    val points: List<SwipePoint>,
    val keyCenters: List<KeyCenter>,
    val locale: String,
    val maxResults: Int = DEFAULT_MAX_RESULTS,
    val atSentenceStart: Boolean = false,
    val previousWord: String? = null,
    val blockOffensiveWords: Boolean = true
) {
    companion object {
        const val DEFAULT_MAX_RESULTS = 3
    }
}

/**
 * Ranked word candidate emitted by a swipe decoder backend.
 */
data class SwipeDecodeCandidate(
    val word: String,
    val score: Double
)

/**
 * Abstraction for on-device swipe/glide decoding backends (e.g., neural CTC+GRU encoder with
 * Trie-masked beam search, ONNX/LiteRT runners, or geometric DTW fallback).
 */
interface SwipeDecoderBackend {
    val backendName: String
    val supportedLocales: Set<String>
    val isAvailable: Boolean

    fun supportsLocale(locale: String): Boolean {
        if (supportedLocales.isEmpty()) return true
        return KeyboardLocales.baseLang(locale) in supportedLocales
    }

    fun decode(request: SwipeDecodeRequest): List<String>

    /**
     * Asynchronous decode entry point. Defaults to calling [decode] so existing synchronous
     * backends remain source- and binary-compatible.
     */
    suspend fun decodeAsync(request: SwipeDecodeRequest): List<String> = decode(request)
}

/**
 * Frame-by-frame CTC logits produced by a [NeuralSwipeModelRunner].
 *
 * Keeping [blankLogits] separate from [charLogits] avoids index-offset ambiguity across
 * runtimes (some use blank index `0`, others use blank index `vocabSize - 1`).
 */
class NeuralSwipeLogits(
    val alphabet: CharArray,
    val charLogits: Array<FloatArray>,
    val blankLogits: FloatArray
) {
    val frameCount: Int
        get() = charLogits.size

    fun isWellFormed(): Boolean {
        if (alphabet.isEmpty() || charLogits.isEmpty()) return false
        if (blankLogits.size != charLogits.size) return false
        for (frame in charLogits) {
            if (frame.size != alphabet.size) return false
        }
        return true
    }
}

/**
 * Pluggable inference runner for neural swipe encoders (e.g., custom `SKNN` v1 CTC+GRU weights
 * such as `youcoded/swipe-typing`'s `swipe-model.bin`, ONNX Runtime, or LiteRT).
 *
 * Note: the pinned `youcoded/swipe-typing` model (`swipe-model.bin`) uses a custom little-endian
 * `SKNN` v1 binary format (Conv1D + 2-layer BiGRU + shared pointer/blank scorer), not ONNX or
 * LiteRT.
 */
interface NeuralSwipeModelRunner {
    val modelName: String
    val modelFormat: String
    val supportedLocales: Set<String>
    val isReady: Boolean

    fun infer(
        points: List<SwipePoint>,
        keyCenters: List<KeyCenter>,
        locale: String
    ): NeuralSwipeLogits?
}

/**
 * Pure-Kotlin prefix trie constraining neural CTC beam search strictly to valid dictionary words.
 */
class SwipePrefixTrie(
    private val baseLang: String = "en"
) {
    class TrieNode {
        internal var childChars: CharArray = EMPTY_CHARS
        internal var childNodes: Array<TrieNode?> = EMPTY_NODES
        internal var childCount: Int = 0
        var isWord: Boolean = false
        var weight: Double = 0.0
        var displayForm: String? = null

        internal fun getChild(ch: Char): TrieNode? {
            val count = childCount
            val chars = childChars
            if (count <= 8) {
                for (i in 0 until count) {
                    if (chars[i] == ch) return childNodes[i]
                }
                return null
            }
            var lo = 0
            var hi = count - 1
            while (lo <= hi) {
                val mid = (lo + hi) ushr 1
                val c = chars[mid]
                if (c < ch) lo = mid + 1
                else if (c > ch) hi = mid - 1
                else return childNodes[mid]
            }
            return null
        }

        internal fun getOrPutChild(ch: Char): TrieNode {
            val count = childCount
            var lo = 0
            var hi = count - 1
            while (lo <= hi) {
                val mid = (lo + hi) ushr 1
                val c = childChars[mid]
                if (c < ch) lo = mid + 1
                else if (c > ch) hi = mid - 1
                else return childNodes[mid] ?: TrieNode().also { childNodes[mid] = it }
            }
            val insertAt = lo
            if (count == childChars.size) {
                val newCap = if (count == 0) 2 else count * 2
                childChars = childChars.copyOf(newCap)
                childNodes = childNodes.copyOf(newCap)
            }
            if (insertAt < count) {
                System.arraycopy(childChars, insertAt, childChars, insertAt + 1, count - insertAt)
                System.arraycopy(childNodes, insertAt, childNodes, insertAt + 1, count - insertAt)
            }
            val created = TrieNode()
            childChars[insertAt] = ch
            childNodes[insertAt] = created
            childCount = count + 1
            return created
        }

        companion object {
            private val EMPTY_CHARS = CharArray(0)
            private val EMPTY_NODES = arrayOfNulls<TrieNode>(0)
        }
    }

    val root: TrieNode = TrieNode()

    var wordCount: Int = 0
        private set

    val isEmpty: Boolean
        get() = wordCount == 0

    fun insert(word: String, weight: Double = 0.0, displayForm: String = word) {
        val trimmed = word.trim()
        if (trimmed.isEmpty()) return
        val normalized = normalizeSwipeToken(trimmed, baseLang)
        var node = root
        for (ch in normalized) {
            node = node.getOrPutChild(ch)
        }
        if (!node.isWord) {
            node.isWord = true
            wordCount++
        }
        if (weight >= node.weight || node.displayForm == null) {
            node.weight = weight
            node.displayForm = displayForm.trim().ifEmpty { trimmed }
        }
    }

    fun contains(word: String): Boolean {
        val node = findNode(word) ?: return false
        return node.isWord
    }

    fun containsPrefix(prefix: String): Boolean = findNode(prefix) != null

    fun findNode(text: String): TrieNode? {
        val normalized = normalizeSwipeToken(text.trim(), baseLang)
        if (normalized.isEmpty()) return null
        var node = root
        for (ch in normalized) {
            node = node.getChild(ch) ?: return null
        }
        return node
    }

    companion object {
        private val TURKISH_LOCALE: Locale = Locale.forLanguageTag("tr")

        internal fun normalizeSwipeToken(text: String, baseLang: String): String =
            if (baseLang == "tr") {
                BundledDictionaryLoader.normalizeKey(text, baseLang)
            } else {
                text.lowercase(Locale.ROOT)
            }

        internal fun normalizeSwipeChar(ch: Char, baseLang: String): Char =
            if (baseLang == "tr") {
                when (ch) {
                    'I' -> 'ı'
                    'İ' -> 'i'
                    else -> ch.lowercaseChar()
                }
            } else {
                ch.lowercaseChar()
            }

        internal fun capitalizeFirst(text: String, baseLang: String): String =
            text.replaceFirstChar { ch ->
                if (baseLang == "tr") ch.titlecase(TURKISH_LOCALE) else ch.titlecase(Locale.ROOT)
            }

        fun fromWords(words: Iterable<String>, locale: String = "en"): SwipePrefixTrie {
            val trie = SwipePrefixTrie(KeyboardLocales.baseLang(locale))
            for (word in words) {
                trie.insert(word)
            }
            return trie
        }

        fun fromWeightedWords(
            entries: Iterable<Pair<String, Double>>,
            locale: String = "en"
        ): SwipePrefixTrie {
            val trie = SwipePrefixTrie(KeyboardLocales.baseLang(locale))
            for ((word, weight) in entries) {
                trie.insert(word, weight = weight)
            }
            return trie
        }
    }
}

/**
 * On-device neural swipe decoder combining a pluggable [NeuralSwipeModelRunner] with strict
 * Trie-masked CTC prefix beam search.
 *
 * Guarantees:
 * - Zero network calls, zero telemetry, zero persistent logging of swipe gestures or context.
 * - Never emits a word absent from the active [SwipePrefixTrie].
 * - Gracefully returns an empty list when the runner is unavailable, locale is unsupported,
 *   logits are malformed/non-finite, or the dictionary trie is missing.
 */
class NeuralSwipeDecoder(
    private val runner: NeuralSwipeModelRunner,
    private val trieProvider: (locale: String) -> SwipePrefixTrie?,
    override val backendName: String = DEFAULT_BACKEND_NAME,
    override val supportedLocales: Set<String> = runner.supportedLocales,
    beamWidth: Int = DEFAULT_BEAM_WIDTH,
    lengthNormAlpha: Double = DEFAULT_LENGTH_NORM_ALPHA,
    private val priorWeight: Double = DEFAULT_PRIOR_WEIGHT,
    private val minWordLength: Int = DEFAULT_MIN_WORD_LENGTH,
    private val canonicalizer: ((word: String, request: SwipeDecodeRequest) -> String)? = null
) : SwipeDecoderBackend {

    private val effectiveBeamWidth: Int = beamWidth.coerceAtLeast(1)
    private val effectiveLengthNormAlpha: Double = lengthNormAlpha.coerceAtLeast(0.0)

    override val isAvailable: Boolean
        get() = runner.isReady

    override fun decode(request: SwipeDecodeRequest): List<String> =
        decodeWithScores(request).map { it.word }

    /**
     * Runs [decodeWithScores] asynchronously on [dispatcher] (defaulting to [Dispatchers.Default])
     * with a strict [budgetMs] timeout. Returns an empty list on timeout so callers can fall back
     * immediately to DTW while external cancellation propagates normally.
     */
    suspend fun decodeWithScoresAsync(
        request: SwipeDecodeRequest,
        dispatcher: CoroutineDispatcher = Dispatchers.Default,
        budgetMs: Long = SwipeLatencyTracker.DEFAULT_BUDGET_MS
    ): List<SwipeDecodeCandidate> {
        val effectiveBudgetMs = budgetMs.coerceAtLeast(1L)
        return withTimeoutOrNull(effectiveBudgetMs) {
            withContext(dispatcher) {
                decodeWithScores(request)
            }
        } ?: emptyList()
    }

    fun decodeWithScores(request: SwipeDecodeRequest): List<SwipeDecodeCandidate> {
        if (!isAvailable || !supportsLocale(request.locale)) return emptyList()
        if (request.points.size < 2 || request.keyCenters.isEmpty() || request.maxResults <= 0) {
            return emptyList()
        }
        val trie = trieProvider(request.locale) ?: return emptyList()
        if (trie.isEmpty) return emptyList()

        val logits = runner.infer(request.points, request.keyCenters, request.locale) ?: return emptyList()
        if (!logits.isWellFormed()) return emptyList()

        val baseLang = KeyboardLocales.baseLang(request.locale)
        val rawCandidates = runTrieMaskedCtcBeamSearch(logits, trie, baseLang)
        if (rawCandidates.isEmpty()) return emptyList()

        val seen = HashSet<String>(rawCandidates.size)
        val results = ArrayList<SwipeDecodeCandidate>(minOf(request.maxResults, rawCandidates.size))
        for (candidate in rawCandidates) {
            val baseWord = canonicalizer?.invoke(candidate.word, request) ?: candidate.word
            val formatted = if (canonicalizer == null && request.atSentenceStart) {
                SwipePrefixTrie.capitalizeFirst(baseWord, baseLang)
            } else {
                baseWord
            }
            if (formatted.isNotEmpty() && seen.add(formatted)) {
                results += SwipeDecodeCandidate(formatted, candidate.score)
                if (results.size >= request.maxResults) break
            }
        }
        return results
    }

    private class BeamState(
        val parent: BeamState?,
        val char: Char,
        val length: Int,
        val node: SwipePrefixTrie.TrieNode,
        val lastLogitIdx: Int,
        var logProbBlank: Double,
        var logProbNonBlank: Double,
        var logProbTotal: Double = logSumExp(logProbBlank, logProbNonBlank)
    ) {
        fun refreshTotal() {
            logProbTotal = logSumExp(logProbBlank, logProbNonBlank)
        }

        fun buildPrefix(): String {
            if (length == 0) return ""
            val chars = CharArray(length)
            var cur: BeamState? = this
            var idx = length - 1
            while (cur != null && idx >= 0) {
                chars[idx--] = cur.char
                cur = cur.parent
            }
            return String(chars)
        }
    }

    private fun runTrieMaskedCtcBeamSearch(
        logits: NeuralSwipeLogits,
        trie: SwipePrefixTrie,
        baseLang: String
    ): List<SwipeDecodeCandidate> {
        val alphabet = logits.alphabet
        val latinFastLookup = IntArray(256) { -1 }
        val charToLogitIndex = HashMap<Char, Int>(alphabet.size + 40)
        for (i in alphabet.indices) {
            val normalized = SwipePrefixTrie.normalizeSwipeChar(alphabet[i], baseLang)
            // Keep first index if caller supplies duplicate normalized entries.
            if (!charToLogitIndex.containsKey(normalized)) {
                charToLogitIndex[normalized] = i
                if (normalized.code < 256) latinFastLookup[normalized.code] = i
            }
        }
        // Map accented / umlaut / sharp-s characters onto their base key logit index ONLY when
        // the active keyboard layout does not provide a dedicated key for that character (e.g.
        // 26-key QWERTZ lacks dedicated ä/ö/ü/ß keys). Skipped for "en" so rare accented words
        // cannot displace common English words, and dedicated umlaut layouts are unaffected.
        if (baseLang != "en") {
            for ((accented, base) in SwipeGestureDecoder.ACCENT_FALLBACKS) {
                if (!charToLogitIndex.containsKey(accented)) {
                    charToLogitIndex[base]?.let { idx ->
                        charToLogitIndex[accented] = idx
                        if (accented.code < 256) latinFastLookup[accented.code] = idx
                    }
                }
            }
        }
        if (charToLogitIndex.isEmpty()) return emptyList()

        fun logitIndexOf(ch: Char): Int =
            if (ch.code < 256) latinFastLookup[ch.code] else (charToLogitIndex[ch] ?: -1)

        val charLogProbs = DoubleArray(alphabet.size)
        var beams: List<BeamState> = listOf(
            BeamState(
                parent = null,
                char = '\u0000',
                length = 0,
                node = trie.root,
                lastLogitIdx = -1,
                logProbBlank = 0.0,
                logProbNonBlank = NEG_INF
            )
        )

        val beamComparator = Comparator<BeamState> { a, b ->
            val cmp = b.logProbTotal.compareTo(a.logProbTotal)
            if (cmp != 0) cmp
            else {
                val lenCmp = a.length.compareTo(b.length)
                if (lenCmp != 0) lenCmp else a.lastLogitIdx.compareTo(b.lastLogitIdx)
            }
        }

        // Reused across frames: key by TrieNode identity so each prefix maps to one BeamState
        // without per-frame IdentityHashMap or per-transition String allocations.
        val nextMap = java.util.IdentityHashMap<SwipePrefixTrie.TrieNode, BeamState>(effectiveBeamWidth * 8 + 16)
        val nextList = ArrayList<BeamState>(effectiveBeamWidth * 8 + 16)

        for (t in 0 until logits.frameCount) {
            val frame = logits.charLogits[t]
            val blankLogit = logits.blankLogits[t]
            val logProbBlank = computeFrameLogSoftmax(frame, blankLogit, charLogProbs)
            if (!logProbBlank.isFinite()) continue

            // Prune negligible character transitions (< e^-14 ≈ 8e-7 relative to best frame logit)
            // so irrelevant keys do not allocate BeamState objects or enter the frame sort.
            var maxFrameLp = logProbBlank
            for (i in charLogProbs.indices) {
                val lp = charLogProbs[i]
                if (lp > maxFrameLp) maxFrameLp = lp
            }
            val charPruneCutoff = maxFrameLp - FRAME_CHAR_PRUNE_MARGIN

            nextMap.clear()
            nextList.clear()

            for (bIdx in beams.indices) {
                val beam = beams[bIdx]
                val pTotal = beam.logProbTotal
                if (pTotal <= NEG_INF) continue

                // 1. Blank transition: keep current prefix unchanged.
                var same = nextMap[beam.node]
                if (same == null) {
                    same = BeamState(beam.parent, beam.char, beam.length, beam.node, beam.lastLogitIdx, NEG_INF, NEG_INF, NEG_INF)
                    nextMap[beam.node] = same
                    nextList.add(same)
                }
                same.logProbBlank = logSumExp(same.logProbBlank, pTotal + logProbBlank)

                // 2. Repeat-collapse transition: emitting the last character while already in non-blank.
                val lastLogitIdx = beam.lastLogitIdx
                if (lastLogitIdx >= 0 && beam.logProbNonBlank > NEG_INF) {
                    val lp = charLogProbs[lastLogitIdx]
                    if (lp > NEG_INF) {
                        same.logProbNonBlank = logSumExp(same.logProbNonBlank, beam.logProbNonBlank + lp)
                    }
                }

                // 3. Strictly Trie-masked extensions: only valid child characters in the dictionary trie.
                val node = beam.node
                val childCount = node.childCount
                val childChars = node.childChars
                val childNodes = node.childNodes
                for (cIdx in 0 until childCount) {
                    val nextChar = childChars[cIdx]
                    val logitIdx = logitIndexOf(nextChar)
                    if (logitIdx < 0) continue
                    val lp = charLogProbs[logitIdx]
                    if (lp < charPruneCutoff) continue

                    // In CTC, extending onto the same physical key requires a preceding blank.
                    val transitionLogProb = if (logitIdx == lastLogitIdx) {
                        beam.logProbBlank + lp
                    } else {
                        pTotal + lp
                    }
                    if (transitionLogProb <= NEG_INF) continue

                    val childNode = childNodes[cIdx] ?: continue
                    var extendedState = nextMap[childNode]
                    if (extendedState == null) {
                        extendedState = BeamState(beam, nextChar, beam.length + 1, childNode, logitIdx, NEG_INF, NEG_INF, NEG_INF)
                        nextMap[childNode] = extendedState
                        nextList.add(extendedState)
                    }
                    extendedState.logProbNonBlank = logSumExp(extendedState.logProbNonBlank, transitionLogProb)
                }
            }

            if (nextList.isEmpty()) return emptyList()

            for (i in 0 until nextList.size) {
                nextList[i].refreshTotal()
            }
            nextList.sortWith(beamComparator)
            val keep = minOf(effectiveBeamWidth, nextList.size)
            val pruned = ArrayList<BeamState>(keep)
            for (i in 0 until keep) {
                pruned.add(nextList[i])
            }
            beams = pruned
        }

        return beams
            .asSequence()
            .filter { it.node.isWord && it.length >= minWordLength }
            .map { beam ->
                val rawLogProb = beam.logProbTotal
                val lengthNorm = if (effectiveLengthNormAlpha == 0.0) {
                    1.0
                } else {
                    beam.length.toDouble().pow(effectiveLengthNormAlpha)
                }
                val normalizedScore = (rawLogProb / lengthNorm) + (priorWeight * beam.node.weight)
                val displayWord = beam.node.displayForm ?: beam.buildPrefix()
                SwipeDecodeCandidate(word = displayWord, score = normalizedScore)
            }
            .sortedWith(compareByDescending<SwipeDecodeCandidate> { it.score }.thenBy { it.word })
            .toList()
    }

    companion object {
        const val DEFAULT_BACKEND_NAME = "neural-swipe-ctc"
        const val DEFAULT_BEAM_WIDTH = 32
        const val DEFAULT_LENGTH_NORM_ALPHA = 0.0
        const val DEFAULT_PRIOR_WEIGHT = 0.8
        const val DEFAULT_MIN_WORD_LENGTH = 2

        private const val NEG_INF = -1.0e30
        private const val SANITIZED_NON_FINITE_LOGIT = -1.0e6
        private const val FRAME_CHAR_PRUNE_MARGIN = 14.0

        /**
         * Computes numerically stable log-softmax across all character logits plus [blankLogit].
         * Writes per-character log probabilities into [outCharLogProbs] and returns the blank log probability.
         */
        internal fun computeFrameLogSoftmax(
            charLogits: FloatArray,
            blankLogit: Float,
            outCharLogProbs: DoubleArray
        ): Double {
            var maxVal = sanitizeLogit(blankLogit)
            for (v in charLogits) {
                val s = sanitizeLogit(v)
                if (s > maxVal) maxVal = s
            }
            if (!maxVal.isFinite()) return Double.NaN

            var sumExp = exp(sanitizeLogit(blankLogit) - maxVal)
            for (i in charLogits.indices) {
                sumExp += exp(sanitizeLogit(charLogits[i]) - maxVal)
            }
            if (sumExp <= 0.0 || !sumExp.isFinite()) return Double.NaN

            val logZ = maxVal + ln(sumExp)
            for (i in charLogits.indices) {
                val s = sanitizeLogit(charLogits[i])
                outCharLogProbs[i] = s - logZ
            }
            return sanitizeLogit(blankLogit) - logZ
        }

        private fun sanitizeLogit(value: Float): Double =
            if (value.isFinite()) value.toDouble() else SANITIZED_NON_FINITE_LOGIT

        internal fun logSumExp(a: Double, b: Double): Double {
            if (a <= NEG_INF) return b
            if (b <= NEG_INF) return a
            val hi = if (a >= b) a else b
            val lo = if (a >= b) b else a
            val diff = lo - hi
            return if (diff < -60.0) hi else hi + ln(1.0 + exp(diff))
        }
    }
}
