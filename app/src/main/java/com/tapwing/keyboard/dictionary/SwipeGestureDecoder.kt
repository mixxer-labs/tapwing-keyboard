// SPDX-License-Identifier: GPL-3.0-or-later

package com.tapwing.keyboard.dictionary

import com.tapwing.keyboard.data.KeyboardLocales
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.util.Locale
import kotlin.math.abs

data class KeyCenter(
    val char: Char,
    val x: Float,
    val y: Float
)

data class SwipePoint(
    val x: Float,
    val y: Float,
    val timestampMs: Long = 0L
)

/**
 * Independent on-device geometric glide/swipe decoder.
 * Uses (startKey, endKey) spatial bucketing + reusable ThreadLocal Sakoe-Chiba banded DTW buffers
 * for sub-millisecond decoding across stock vocabularies, 50k packs, and user-learned words.
 */
object SwipeGestureDecoder {

    internal const val RESAMPLE_COUNT = 20
    internal const val DTW_BAND = 4
    internal val TURKISH_LOCALE: Locale = Locale.forLanguageTag("tr")

    internal fun lowercaseForLang(text: String, baseLang: String): String =
        if (baseLang == "tr") {
            BundledDictionaryLoader.normalizeKey(text, baseLang)
        } else {
            text.lowercase(Locale.ROOT)
        }

    internal fun capitalizeFirstForLang(text: String, baseLang: String): String =
        text.replaceFirstChar { ch ->
            if (baseLang == "tr") ch.titlecase(TURKISH_LOCALE) else ch.titlecase(Locale.ROOT)
        }

    internal val dtwScratch = object : ThreadLocal<Pair<DoubleArray, DoubleArray>>() {
        override fun initialValue(): Pair<DoubleArray, DoubleArray> =
            DoubleArray(RESAMPLE_COUNT + 4) to DoubleArray(RESAMPLE_COUNT + 4)
    }

    internal val ACCENT_FALLBACKS: Array<Pair<Char, Char>> = arrayOf(
        'ä' to 'a', 'á' to 'a', 'à' to 'a', 'â' to 'a', 'ã' to 'a', 'ą' to 'a',
        'ö' to 'o', 'ó' to 'o', 'ò' to 'o', 'ô' to 'o', 'õ' to 'o',
        'ü' to 'u', 'ú' to 'u', 'ù' to 'u', 'û' to 'u',
        'é' to 'e', 'è' to 'e', 'ê' to 'e', 'ë' to 'e', 'ę' to 'e',
        'í' to 'i', 'ì' to 'i', 'î' to 'i', 'ï' to 'i', 'ı' to 'i',
        'ß' to 's', 'ś' to 's', 'ş' to 's', 'š' to 's',
        'ç' to 'c', 'ć' to 'c', 'ñ' to 'n', 'ń' to 'n', 'ğ' to 'g', 'ł' to 'l', 'ż' to 'z', 'ź' to 'z'
    )

    internal fun candidateRank(candidates: List<Pair<Char, Float>>, target: Char): Int {
        val folded = LanguageVocabularies.foldCharBase(target)
        var fallbackRank = -1
        for (i in candidates.indices) {
            val c = candidates[i].first
            if (c == target) return i
            if (fallbackRank == -1 && LanguageVocabularies.foldCharBase(c) == folded) {
                fallbackRank = i
            }
        }
        return fallbackRank
    }

    fun decodeSwipe(
        points: List<SwipePoint>,
        keyCenters: List<KeyCenter>,
        locale: String,
        previousWord: String? = null,
        dictionaryStore: AdaptiveDictionaryStore? = null,
        secondaryLocales: List<String> = emptyList(),
        atSentenceStart: Boolean = false,
        offlinePack: LoadedDictionaryPack? = null,
        previousTwoWord: String? = null,
        appPackage: String? = null,
        blockOffensiveWords: Boolean = true,
        neuralBackend: SwipeDecoderBackend? = null
    ): List<String> = decodeSwipeWithOutcome(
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
        blockOffensiveWords = blockOffensiveWords,
        neuralBackend = neuralBackend
    ).candidates

    /**
     * Decodes a swipe gesture using [neuralBackend] when available and supported for [locale],
     * falling back immediately to the geometric DTW decoder whenever the neural backend is
     * missing, unavailable, unsupported, returns empty candidates, or fails.
     *
     * [kotlinx.coroutines.CancellationException] is always propagated. No swipe points or
     * context are ever logged, persisted, or transmitted.
     */
    fun decodeSwipeWithOutcome(
        points: List<SwipePoint>,
        keyCenters: List<KeyCenter>,
        locale: String,
        previousWord: String? = null,
        dictionaryStore: AdaptiveDictionaryStore? = null,
        secondaryLocales: List<String> = emptyList(),
        atSentenceStart: Boolean = false,
        offlinePack: LoadedDictionaryPack? = null,
        previousTwoWord: String? = null,
        appPackage: String? = null,
        blockOffensiveWords: Boolean = true,
        neuralBackend: SwipeDecoderBackend? = null
    ): SwipeDecodeOutcome {
        if (neuralBackend == null) {
            return SwipeDecodeOutcome(
                candidates = decodeSwipeDtw(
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
                ),
                source = SwipeDecodeSource.DTW_FALLBACK,
                fallbackReason = SwipeFallbackReason.NO_NEURAL_BACKEND,
                backendName = CompositeSwipeDecoder.DTW_BACKEND_NAME
            )
        }

        val composite = createCompositeDecoder(
            neuralBackend = neuralBackend,
            locale = locale,
            dictionaryStore = dictionaryStore,
            secondaryLocales = secondaryLocales,
            offlinePack = offlinePack,
            previousTwoWord = previousTwoWord,
            appPackage = appPackage,
            blockOffensiveWords = blockOffensiveWords,
            latencyTracker = null
        )
        return composite.decodeWithFallback(
            SwipeDecodeRequest(
                points = points,
                keyCenters = keyCenters,
                locale = locale,
                maxResults = SwipeDecodeRequest.DEFAULT_MAX_RESULTS,
                atSentenceStart = atSentenceStart,
                previousWord = previousWord,
                blockOffensiveWords = blockOffensiveWords
            )
        )
    }

    /**
     * Asynchronous entry point running neural swipe inference on [dispatcher] (defaulting to
     * [Dispatchers.Default]) with a strict [budgetMs] timeout (defaulting to 15 ms) and optional
     * rolling p95 [latencyTracker], falling back immediately to geometric DTW on timeout,
     * budget overrun, unavailability, unsupported locale, empty result, or non-cancellation error.
     */
    suspend fun decodeSwipeAsync(
        points: List<SwipePoint>,
        keyCenters: List<KeyCenter>,
        locale: String,
        previousWord: String? = null,
        dictionaryStore: AdaptiveDictionaryStore? = null,
        secondaryLocales: List<String> = emptyList(),
        atSentenceStart: Boolean = false,
        offlinePack: LoadedDictionaryPack? = null,
        previousTwoWord: String? = null,
        appPackage: String? = null,
        blockOffensiveWords: Boolean = true,
        neuralBackend: SwipeDecoderBackend? = null,
        dispatcher: CoroutineDispatcher = Dispatchers.Default,
        budgetMs: Long = SwipeLatencyTracker.DEFAULT_BUDGET_MS,
        latencyTracker: SwipeLatencyTracker? = null
    ): List<String> = decodeSwipeWithOutcomeAsync(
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
        blockOffensiveWords = blockOffensiveWords,
        neuralBackend = neuralBackend,
        dispatcher = dispatcher,
        budgetMs = budgetMs,
        latencyTracker = latencyTracker
    ).candidates

    /**
     * Asynchronous variant of [decodeSwipeWithOutcome] running inference on [dispatcher] with a
     * strict [budgetMs] timeout and instant DTW fallback. [kotlinx.coroutines.CancellationException]
     * is always propagated. No swipe points or context are ever logged, persisted, or transmitted.
     */
    suspend fun decodeSwipeWithOutcomeAsync(
        points: List<SwipePoint>,
        keyCenters: List<KeyCenter>,
        locale: String,
        previousWord: String? = null,
        dictionaryStore: AdaptiveDictionaryStore? = null,
        secondaryLocales: List<String> = emptyList(),
        atSentenceStart: Boolean = false,
        offlinePack: LoadedDictionaryPack? = null,
        previousTwoWord: String? = null,
        appPackage: String? = null,
        blockOffensiveWords: Boolean = true,
        neuralBackend: SwipeDecoderBackend? = null,
        dispatcher: CoroutineDispatcher = Dispatchers.Default,
        budgetMs: Long = SwipeLatencyTracker.DEFAULT_BUDGET_MS,
        latencyTracker: SwipeLatencyTracker? = null
    ): SwipeDecodeOutcome {
        if (neuralBackend == null) {
            return withContext(dispatcher) {
                val startNanos = System.nanoTime()
                val candidates = decodeSwipeDtw(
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
                val elapsedMs = (System.nanoTime() - startNanos).coerceAtLeast(0L) /
                    SwipeLatencyTracker.NANOS_PER_MILLI
                SwipeDecodeOutcome(
                    candidates = candidates,
                    source = SwipeDecodeSource.DTW_FALLBACK,
                    fallbackReason = SwipeFallbackReason.NO_NEURAL_BACKEND,
                    backendName = CompositeSwipeDecoder.DTW_BACKEND_NAME,
                    latencyMs = elapsedMs
                )
            }
        }

        val composite = createCompositeDecoder(
            neuralBackend = neuralBackend,
            locale = locale,
            dictionaryStore = dictionaryStore,
            secondaryLocales = secondaryLocales,
            offlinePack = offlinePack,
            previousTwoWord = previousTwoWord,
            appPackage = appPackage,
            blockOffensiveWords = blockOffensiveWords,
            latencyTracker = latencyTracker
        )
        return composite.decodeWithFallbackAsync(
            request = SwipeDecodeRequest(
                points = points,
                keyCenters = keyCenters,
                locale = locale,
                maxResults = SwipeDecodeRequest.DEFAULT_MAX_RESULTS,
                atSentenceStart = atSentenceStart,
                previousWord = previousWord,
                blockOffensiveWords = blockOffensiveWords
            ),
            dispatcher = dispatcher,
            budgetMs = budgetMs
        )
    }

    internal fun createCompositeDecoder(
        neuralBackend: SwipeDecoderBackend,
        locale: String,
        dictionaryStore: AdaptiveDictionaryStore?,
        secondaryLocales: List<String>,
        offlinePack: LoadedDictionaryPack?,
        previousTwoWord: String?,
        appPackage: String?,
        blockOffensiveWords: Boolean,
        latencyTracker: SwipeLatencyTracker?
    ): CompositeSwipeDecoder {
        val baseLang = KeyboardLocales.baseLang(locale)
        val filteredBackend = if (dictionaryStore == null && !blockOffensiveWords) {
            neuralBackend
        } else {
            fun filterCandidates(raw: List<String>): List<String> = raw.filter { word ->
                val lower = lowercaseForLang(word.trim(), baseLang)
                lower.isNotEmpty() &&
                    dictionaryStore?.isBlockedWord(lower) != true &&
                    (!blockOffensiveWords || !LanguageVocabularies.isOffensiveWord(lower))
            }
            object : SwipeDecoderBackend {
                override val backendName: String
                    get() = neuralBackend.backendName
                override val supportedLocales: Set<String>
                    get() = neuralBackend.supportedLocales
                override val isAvailable: Boolean
                    get() = neuralBackend.isAvailable

                override fun supportsLocale(locale: String): Boolean =
                    neuralBackend.supportsLocale(locale)

                override fun decode(request: SwipeDecodeRequest): List<String> =
                    filterCandidates(neuralBackend.decode(request))

                override suspend fun decodeAsync(request: SwipeDecodeRequest): List<String> =
                    filterCandidates(neuralBackend.decodeAsync(request))
            }
        }

        return CompositeSwipeDecoder(
            neuralBackend = filteredBackend,
            dtwFallback = { request ->
                decodeSwipeDtw(
                    points = request.points,
                    keyCenters = request.keyCenters,
                    locale = request.locale,
                    previousWord = request.previousWord,
                    dictionaryStore = dictionaryStore,
                    secondaryLocales = secondaryLocales,
                    atSentenceStart = request.atSentenceStart,
                    offlinePack = offlinePack,
                    previousTwoWord = previousTwoWord,
                    appPackage = appPackage,
                    blockOffensiveWords = request.blockOffensiveWords
                )
            },
            latencyTracker = latencyTracker
        )
    }

    internal fun decodeSwipeDtw(
        points: List<SwipePoint>,
        keyCenters: List<KeyCenter>,
        locale: String,
        previousWord: String? = null,
        dictionaryStore: AdaptiveDictionaryStore? = null,
        secondaryLocales: List<String> = emptyList(),
        atSentenceStart: Boolean = false,
        offlinePack: LoadedDictionaryPack? = null,
        previousTwoWord: String? = null,
        appPackage: String? = null,
        blockOffensiveWords: Boolean = true
    ): List<String> {
        if (points.size < 2 || keyCenters.isEmpty()) return emptyList()
        if (isLikelyAccidentalTapGlide(points, keyCenters)) return emptyList()

        val startPt = points.first()
        val endPt = points.last()
        val startCandidates = nearestKeys(startPt, keyCenters, count = 3)
        val endCandidates = nearestKeys(endPt, keyCenters, count = 3)
        if (startCandidates.isEmpty() || endCandidates.isEmpty()) return emptyList()

        val centerByChar = buildEffectiveKeyMap(keyCenters)
        val foldedCenterByChar = buildFoldedKeyMap(keyCenters)
        val resampled = resamplePath(points, targetCount = RESAMPLE_COUNT)
        val pathLength = computePathLength(resampled).coerceAtLeast(1f)

        val avgKeyGap = estimateKeyWidth(keyCenters).coerceAtLeast(40f)
        val dwelledKeys = detectDwelledKeys(points, keyCenters, avgKeyGap)
        val baseLang = KeyboardLocales.baseLang(locale)
        val primaryIndex = LanguageVocabularies.indexFor(locale)
        val primaryRankMap = primaryIndex.frequencyRank
        val secondaryIndices = secondaryLocales
            .filter { KeyboardLocales.baseLang(it) != baseLang }
            .distinctBy { KeyboardLocales.baseLang(it) }
            .map { it to LanguageVocabularies.indexFor(it) }
        val activeSecondaryLangs = detectActiveSecondaryLangs(
            previousWord = previousWord,
            previousTwoWord = previousTwoWord,
            baseLang = baseLang,
            primaryIndex = primaryIndex,
            offlinePack = offlinePack,
            secondaryIndices = secondaryIndices
        )

        // Compute the 3x3 = 9 spatial bucket keys matching (startCandidates x endCandidates)
        val bucketKeys = IntArray(startCandidates.size * endCandidates.size)
        var bkIdx = 0
        for (s in startCandidates) {
            val sBase = LanguageVocabularies.foldCharBase(s.first).code shl 16
            for (e in endCandidates) {
                bucketKeys[bkIdx++] = sBase or LanguageVocabularies.foldCharBase(e.first).code
            }
        }

        // Gather ONLY spatially matching candidates (50x fewer candidates than scanning full 10k pool!)
        val seenLower = HashSet<String>(256)
        val candidatesPool = ArrayList<String>(192)
        fun addIfMatches(word: String) {
            if (word.length < 2) return
            val lower = lowercaseForLang(word, baseLang)
            if (dictionaryStore?.isBlockedWord(lower) == true) return
            if (blockOffensiveWords && LanguageVocabularies.isOffensiveWord(lower)) return
            if (seenLower.add(lower)) candidatesPool += word
        }

        dictionaryStore?.swipeCandidatesForBuckets(bucketKeys)
            ?.filter { dictionaryStore.isKnownWord(it) }
            ?.forEach(::addIfMatches)
        for (key in bucketKeys) {
            primaryIndex.swipeBuckets[key]?.forEach(::addIfMatches)
            offlinePack?.swipeBuckets?.get(key)?.forEach(::addIfMatches)
            for ((_, secIndex) in secondaryIndices) {
                secIndex.swipeBuckets[key]?.forEach(::addIfMatches)
            }
        }
        // Fallback when offlinePack was constructed without precomputed swipeBuckets (e.g. unit test mocks)
        if (offlinePack != null && offlinePack.swipeBuckets.isEmpty() && offlinePack.topSwipePool.isNotEmpty()) {
            for (word in offlinePack.topSwipePool) {
                if (word.length >= 2) {
                    val lowerWord = lowercaseForLang(word, baseLang)
                    val f = baseSwipeChar(lowerWord[0], centerByChar)
                    val l = baseSwipeChar(lowerWord[lowerWord.length - 1], centerByChar)
                    if (candidateRank(startCandidates, f) >= 0 && candidateRank(endCandidates, l) >= 0) {
                        addIfMatches(word)
                    }
                }
            }
        }

        val contextNextRank = HashMap<String, Int>(16)
        fun recordContextNext(word: String, rank: Int) {
            val key = lowercaseForLang(word, baseLang)
            val prev = contextNextRank[key]
            if (prev == null || rank < prev) {
                contextNextRank[key] = rank
            }
        }
        if (!previousWord.isNullOrBlank()) {
            dictionaryStore?.predictNextWords(
                previousWord = previousWord,
                limit = 10,
                previousTwoWord = previousTwoWord,
                appPackage = appPackage,
                locale = locale
            )?.forEachIndexed { idx, w -> recordContextNext(w, idx) }
            LanguageVocabularies.commonNextWords(locale, previousWord, previousTwoWord.orEmpty())
                .forEachIndexed { idx, w -> recordContextNext(w, idx) }
            for ((secLoc, _) in secondaryIndices) {
                val rankOffset = if (KeyboardLocales.baseLang(secLoc) in activeSecondaryLangs) 0 else 2
                LanguageVocabularies.commonNextWords(secLoc, previousWord, previousTwoWord.orEmpty())
                    .forEachIndexed { idx, w -> recordContextNext(w, idx + rankOffset) }
            }
        }

        val scored = ArrayList<Pair<String, Double>>(32)
        for (word in candidatesPool) {
            val clean = word.trim()
            if (clean.length < 2) continue
            val lower = lowercaseForLang(clean, baseLang)

            val firstChar = baseSwipeChar(lower[0], centerByChar)
            val startRank = candidateRank(startCandidates, firstChar)
            if (startRank == -1) continue

            val lastChar = baseSwipeChar(lower[lower.length - 1], centerByChar)
            val endRank = candidateRank(endCandidates, lastChar)
            if (endRank == -1) continue

            val idealNative = buildIdealWordPath(lower, centerByChar, resampled.size)
            val idealFolded = if (LanguageVocabularies.hasSpecialDiacritic(lower)) {
                buildIdealWordPath(lower, foldedCenterByChar, resampled.size)
            } else null
            if (idealNative == null && idealFolded == null) continue

            val nativeDtw = if (idealNative != null) bandedDtwDistance(resampled, idealNative) / avgKeyGap else Double.MAX_VALUE
            val foldedDtw = if (idealFolded != null) bandedDtwDistance(resampled, idealFolded) / avgKeyGap else Double.MAX_VALUE
            val (dtwDist, idealPoints) = when {
                idealFolded != null && foldedDtw < nativeDtw -> foldedDtw to idealFolded
                idealNative != null -> nativeDtw to idealNative
                else -> continue
            }
            if (dtwDist > 1.75) continue

            val idealLen = computePathLength(idealPoints)
            val lenRatioPenalty = abs(pathLength - idealLen) / maxOf(pathLength, idealLen, 1f)

            val startEndPenalty = startCandidates[startRank].second / avgKeyGap +
                endCandidates[endRank].second / avgKeyGap

            val turnBonus = turningPointBonus(resampled, idealPoints, avgKeyGap)

            val personalScore = (dictionaryStore?.wordScore(clean) ?: 0).coerceAtMost(200)
            val contextBonus = when (val ctxRank = contextNextRank[lower]) {
                0 -> 0.62
                1 -> 0.52
                null -> 0.0
                else -> 0.42
            }
            val personalBonus = (personalScore / 200.0) * 0.35
            val freqBonus = frequencyPriorBonus(
                clean = clean,
                lower = lower,
                baseLang = baseLang,
                primaryRankMap = primaryRankMap,
                offlinePack = offlinePack,
                secondaryIndices = secondaryIndices,
                activeSecondaryLangs = activeSecondaryLangs
            )
            val doubleLetterBonus = doubleLetterDwellBonus(lower, dwelledKeys)

            val totalCost = dtwDist * 1.0 + startEndPenalty * 0.55 + lenRatioPenalty * 0.30 -
                contextBonus - personalBonus - freqBonus - doubleLetterBonus - turnBonus
            val casedWord = resolveSwipeWordCase(
                clean = clean,
                lower = lower,
                locale = locale,
                baseLang = baseLang,
                atSentenceStart = atSentenceStart,
                previousWord = previousWord,
                primaryIndex = primaryIndex,
                secondaryIndices = secondaryIndices,
                dictionaryStore = dictionaryStore,
                offlinePack = offlinePack
            )
            val finalWord = LanguageVocabularies.applySwissGermanOrthography(casedWord, locale)
            scored += finalWord to totalCost
        }

        return scored
            .sortedBy { it.second }
            .map { it.first }
            .distinct()
            .take(3)
    }

    fun isLikelyAccidentalTapGlide(points: List<SwipePoint>, keyCenters: List<KeyCenter>): Boolean =
        isLikelyAccidentalTapGlideImpl(points, keyCenters)

    fun turningPoints(path: List<SwipePoint>, minSegmentPx: Float) : List<SwipePoint> = turningPointsImpl(path, minSegmentPx)

    fun estimateKeyWidth(centers: List<KeyCenter>) : Float = estimateKeyWidthImpl(centers)

    fun bandedDtwDistance(a: List<SwipePoint>, b: List<SwipePoint>, band: Int = DTW_BAND) : Double = bandedDtwDistanceImpl(a, b, band)
}
