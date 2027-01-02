// SPDX-License-Identifier: MIT

package com.tapwing.keyboard.dictionary

import com.tapwing.keyboard.data.KeyboardLocales
import kotlin.math.abs
import kotlin.math.hypot

internal fun SwipeGestureDecoder.resolveSwipeWordCase(
    clean: String,
    lower: String,
    locale: String,
    baseLang: String,
    atSentenceStart: Boolean,
    previousWord: String?,
    primaryIndex: LanguageVocabularies.VocabIndex,
    secondaryIndices: List<Pair<String, LanguageVocabularies.VocabIndex>>,
    dictionaryStore: AdaptiveDictionaryStore?,
    offlinePack: LoadedDictionaryPack? = null
): String {
    val packCanonical = offlinePack
        ?.takeIf { it.hasCanonicalForms }
        ?.let { pack ->
            val key = packKeyFor(clean, lower, baseLang, pack)
            val resolved = pack.canonicalOf(key)
            if (resolved != key) resolved else null
        }
    val stockCanonical = primaryIndex.lowerToCanonical[lower]
    val userCanonical = dictionaryStore?.canonicalMidSentenceCasingFor(clean, locale)

    if (atSentenceStart) {
        val base = userCanonical ?: packCanonical ?: stockCanonical ?: clean
        return capitalizeFirstForLang(base, baseLang)
    }
    val prevLower = previousWord?.trim()?.let { lowercaseForLang(it, baseLang) }.orEmpty()
    if (baseLang == "de" &&
        prevLower in LanguageVocabularies.germanGreetingPrecursors &&
        lower in LanguageVocabularies.germanGreetingTimeNouns
    ) {
        return capitalizeFirstForLang(clean, baseLang)
    }
    if (LanguageVocabularies.isNeverAutoCapitalizeMidSentence(clean, locale)) {
        return lowercaseForLang(clean, baseLang)
    }
    if (userCanonical != null) {
        return userCanonical
    }
    val knownInSecondaryLower = secondaryIndices.any { (_, secIdx) ->
        val secCanon = secIdx.lowerToCanonical[lower]
        secCanon != null && secCanon.firstOrNull()?.isLowerCase() == true
    }
    if (packCanonical != null) {
        return if (baseLang == "de" && knownInSecondaryLower && packCanonical.firstOrNull()?.isUpperCase() == true) {
            lower
        } else {
            packCanonical
        }
    }
    if (baseLang == "de") {
        if (stockCanonical != null && stockCanonical.firstOrNull()?.isUpperCase() == true) {
            return stockCanonical
        }
        val knownInSecondary = secondaryIndices.any { (_, secIdx) ->
            secIdx.lowerToCanonical.containsKey(lower)
        }
        if (!knownInSecondary && (
            lower in LanguageVocabularies.germanCapitalNouns ||
                LanguageVocabularies.isLikelyGermanNounBySuffix(lower)
            )
        ) {
            return capitalizeFirstForLang(clean, baseLang)
        }
    } else if (stockCanonical != null && stockCanonical != lower) {
        return stockCanonical
    }
    return clean
}

internal fun SwipeGestureDecoder.packKeyFor(clean: String, lower: String, baseLang: String, pack: LoadedDictionaryPack): String =
    if (pack.langCode == baseLang) lower else BundledDictionaryLoader.normalizeKey(clean, pack.langCode)

internal fun SwipeGestureDecoder.detectActiveSecondaryLangs(
    previousWord: String?,
    previousTwoWord: String?,
    baseLang: String,
    primaryIndex: LanguageVocabularies.VocabIndex,
    offlinePack: LoadedDictionaryPack?,
    secondaryIndices: List<Pair<String, LanguageVocabularies.VocabIndex>>
): Set<String> {
    if (secondaryIndices.isEmpty()) return emptySet()
    val prevTrimmed = previousWord?.trim().orEmpty()
    val prev2Trimmed = previousTwoWord?.trim().orEmpty()
    if (prevTrimmed.isEmpty() && prev2Trimmed.isEmpty()) return emptySet()
    val prevLower = prevTrimmed.takeIf { it.isNotEmpty() }?.let { lowercaseForLang(it, baseLang) }
    val prev2Lower = prev2Trimmed.takeIf { it.isNotEmpty() }?.let { lowercaseForLang(it, baseLang) }

    fun inPrimary(raw: String, lower: String): Boolean {
        if (primaryIndex.lowerToCanonical.containsKey(lower)) return true
        val pack = offlinePack ?: return false
        return pack.contains(packKeyFor(raw, lower, baseLang, pack))
    }

    val prevInPrimary = prevLower != null && inPrimary(prevTrimmed, prevLower)
    val prev2InPrimary = prev2Lower != null && inPrimary(prev2Trimmed, prev2Lower)
    val active = HashSet<String>(secondaryIndices.size)
    for ((secLoc, secIndex) in secondaryIndices) {
        val prevInSecOnly = prevLower != null && !prevInPrimary && secIndex.lowerToCanonical.containsKey(prevLower)
        val prev2InSecOnly = prev2Lower != null && !prev2InPrimary && secIndex.lowerToCanonical.containsKey(prev2Lower)
        val hasSecPhrase = prevLower != null && prev2Lower != null &&
            LanguageVocabularies.hasPhraseNextWords(secLoc, prevLower, prev2Lower) &&
            !LanguageVocabularies.hasPhraseNextWords(baseLang, prevLower, prev2Lower)
        if (prevInSecOnly || hasSecPhrase || (prev2InSecOnly && (prevLower == null || !prevInPrimary))) {
            active += KeyboardLocales.baseLang(secLoc)
        }
    }
    return active
}

internal fun SwipeGestureDecoder.frequencyPriorBonus(
    clean: String,
    lower: String,
    baseLang: String,
    primaryRankMap: Map<String, Int>,
    offlinePack: LoadedDictionaryPack?,
    secondaryIndices: List<Pair<String, LanguageVocabularies.VocabIndex>>,
    activeSecondaryLangs: Set<String>
): Double {
    var best = 0.0
    val primaryRank = primaryRankMap[lower]
    if (primaryRank != null) {
        best = (0.22 * (1.0 - (primaryRank.toDouble() / (primaryRankMap.size + 1)))).coerceIn(0.04, 0.22)
    } else if (offlinePack != null) {
        val freq = offlinePack.wordFreq[packKeyFor(clean, lower, baseLang, offlinePack)]
        if (freq != null) {
            best = (kotlin.math.ln1p(freq.toDouble()) / 20.0).coerceIn(0.0, 0.14)
        }
    }
    val primaryInStock = primaryRank != null
    for ((secLoc, secIndex) in secondaryIndices) {
        val secRank = secIndex.frequencyRank[lower] ?: continue
        val isActive = KeyboardLocales.baseLang(secLoc) in activeSecondaryLangs
        val maxBonus = when {
            isActive && !primaryInStock -> 0.22
            isActive -> 0.20
            else -> 0.17
        }
        val secBonus = (maxBonus * (1.0 - (secRank.toDouble() / (secIndex.frequencyRank.size + 1))))
            .coerceIn(0.03, maxBonus)
        if (secBonus > best) best = secBonus
    }
    return best
}

internal fun SwipeGestureDecoder.detectDwelledKeys(
    points: List<SwipePoint>,
    centers: List<KeyCenter>,
    avgKeyGap: Float
): Set<Char> {
    if (points.size < 3 || centers.isEmpty()) return emptySet()
    val hasTimestamps = points.last().timestampMs > points.first().timestampMs
    if (!hasTimestamps) return emptySet()
    val radius = avgKeyGap * 0.45f
    val dwelled = HashSet<Char>(4)
    var anchorIdx = 0
    for (i in 1 until points.size) {
        val dist = hypot(points[i].x - points[anchorIdx].x, points[i].y - points[anchorIdx].y)
        if (dist <= radius) {
            val dt = points[i].timestampMs - points[anchorIdx].timestampMs
            if (dt >= 65L) {
                val nearest = nearestKeys(points[anchorIdx], centers, count = 1).firstOrNull()?.first
                if (nearest != null) {
                    dwelled += nearest
                    dwelled += LanguageVocabularies.foldCharBase(nearest)
                }
            }
        } else {
            anchorIdx = i
        }
    }
    return dwelled
}

/**
 * Significant directional turning points (corners) of a path: interior
 * points where the direction changes sharply (cos(theta) < 0.2, i.e.
 * more than ~78 degrees) with both adjacent segments long enough to be
 * real travel, not resampling jitter.
 */
internal fun SwipeGestureDecoder.turningPointsImpl(path: List<SwipePoint>, minSegmentPx: Float): List<SwipePoint> {
    if (path.size < 3) return emptyList()
    val result = ArrayList<SwipePoint>(4)
    for (i in 1 until path.lastIndex) {
        val ax = path[i].x - path[i - 1].x
        val ay = path[i].y - path[i - 1].y
        val bx = path[i + 1].x - path[i].x
        val by = path[i + 1].y - path[i].y
        val lenA = hypot(ax, ay)
        val lenB = hypot(bx, by)
        if (lenA < minSegmentPx || lenB < minSegmentPx) continue
        val cosTheta = (ax * bx + ay * by) / (lenA * lenB)
        if (cosTheta < 0.2f) result += path[i]
    }
    return result
}

/**
 * Rewards candidates whose ideal path has turning points at the same
 * places the user turned. This separates straight-line neighbours
 * (mit/mir, und/uns) whose DTW distance is nearly tied but whose corner
 * structure differs. Bonus-only: paths without turns score 0, so
 * existing ranking is preserved for straight swipes.
 */
internal fun SwipeGestureDecoder.turningPointBonus(
    userPath: List<SwipePoint>,
    idealPath: List<SwipePoint>,
    avgKeyGap: Float
): Double {
    val userTurns = turningPoints(userPath, avgKeyGap * 0.35f)
    if (userTurns.isEmpty()) return 0.0
    val idealTurns = turningPoints(idealPath, avgKeyGap * 0.35f)
    if (idealTurns.isEmpty()) return 0.0
    val matched = userTurns.count { turn ->
        idealTurns.any { hypot(it.x - turn.x, it.y - turn.y) <= avgKeyGap * 1.5f }
    }
    if (matched == 0) return 0.0
    return (0.12 * matched.toDouble() / userTurns.size).coerceAtMost(0.12)
}

internal fun SwipeGestureDecoder.doubleLetterDwellBonus(lower: String, dwelledKeys: Set<Char>): Double {
    if (dwelledKeys.isEmpty() || lower.length < 3) return 0.0
    for (i in 1 until lower.length) {
        if (lower[i] == lower[i - 1]) {
            val ch = lower[i]
            if (ch in dwelledKeys || LanguageVocabularies.foldCharBase(ch) in dwelledKeys) {
                return 0.14
            }
        }
    }
    return 0.0
}

internal fun SwipeGestureDecoder.buildEffectiveKeyMap(centers: List<KeyCenter>): Map<Char, KeyCenter> {
    val map = HashMap<Char, KeyCenter>(centers.size + 16)
    for (kc in centers) {
        map[kc.char.lowercaseChar()] = kc
    }
    for ((accented, base) in ACCENT_FALLBACKS) {
        if (!map.containsKey(accented)) {
            map[base]?.let { map[accented] = it }
        }
    }
    return map
}

internal fun SwipeGestureDecoder.buildFoldedKeyMap(centers: List<KeyCenter>): Map<Char, KeyCenter> {
    val map = HashMap<Char, KeyCenter>(centers.size + 16)
    for (kc in centers) {
        map[kc.char.lowercaseChar()] = kc
    }
    for ((accented, base) in ACCENT_FALLBACKS) {
        map[base]?.let { map[accented] = it }
    }
    return map
}

internal fun SwipeGestureDecoder.baseSwipeChar(ch: Char, centerByChar: Map<Char, KeyCenter>): Char {
    return centerByChar[ch]?.char?.lowercaseChar() ?: ch
}

internal fun SwipeGestureDecoder.nearestKeys(pt: SwipePoint, centers: List<KeyCenter>, count: Int): List<Pair<Char, Float>> {
    return centers
        .map { it.char.lowercaseChar() to hypot(pt.x - it.x, pt.y - it.y) }
        .sortedBy { it.second }
        .take(count)
}

/**
 * Deterministic key-width estimator: computes the median nearest-same-row neighbor distance
 * across ALL rendered keys, completely independent of HashMap iteration order.
 */
internal fun SwipeGestureDecoder.estimateKeyWidthImpl(centers: List<KeyCenter>): Float {
    if (centers.size < 2) return 80f
    val rowNeighborGaps = ArrayList<Float>(centers.size)
    val fallbackGaps = ArrayList<Float>(centers.size)
    for (i in centers.indices) {
        val a = centers[i]
        var minRowGap = Float.MAX_VALUE
        var minAnyGap = Float.MAX_VALUE
        for (j in centers.indices) {
            if (i == j) continue
            val b = centers[j]
            val d = hypot(a.x - b.x, a.y - b.y)
            if (d <= 10f) continue
            if (d < minAnyGap) minAnyGap = d
            if (abs(a.y - b.y) <= 24f && d < minRowGap) {
                minRowGap = d
            }
        }
        if (minRowGap < Float.MAX_VALUE) rowNeighborGaps += minRowGap
        if (minAnyGap < Float.MAX_VALUE) fallbackGaps += minAnyGap
    }
    val gaps = if (rowNeighborGaps.isNotEmpty()) rowNeighborGaps else fallbackGaps
    if (gaps.isEmpty()) return 80f
    gaps.sort()
    return gaps[gaps.size / 2]
}

internal fun SwipeGestureDecoder.buildIdealWordPath(
    word: String,
    centers: Map<Char, KeyCenter>,
    samples: Int
): List<SwipePoint>? {
    val raw = ArrayList<SwipePoint>(word.length)
    var prevChar: Char? = null
    for (ch in word) {
        if (ch == prevChar) continue
        prevChar = ch
        val kc = centers[ch] ?: return null
        raw += SwipePoint(kc.x, kc.y)
    }
    return resamplePath(raw, samples)
}

internal fun SwipeGestureDecoder.resamplePath(points: List<SwipePoint>, targetCount: Int): List<SwipePoint> {
    if (points.size <= 1) return List(targetCount) { points.firstOrNull() ?: SwipePoint(0f, 0f) }
    val totalLen = computePathLength(points)
    if (totalLen < 1f) return List(targetCount) { points.first() }

    val out = ArrayList<SwipePoint>(targetCount)
    val step = totalLen / (targetCount - 1)
    var accumulated = 0f
    var idx = 1
    var prev = points[0]
    out += prev

    while (out.size < targetCount - 1 && idx < points.size) {
        val curr = points[idx]
        val seg = hypot(curr.x - prev.x, curr.y - prev.y)
        if (accumulated + seg >= step) {
            val t = ((step - accumulated) / seg).coerceIn(0f, 1f)
            val nx = prev.x + t * (curr.x - prev.x)
            val ny = prev.y + t * (curr.y - prev.y)
            val np = SwipePoint(nx, ny)
            out += np
            prev = np
            accumulated = 0f
        } else {
            accumulated += seg
            prev = curr
            idx++
        }
    }
    while (out.size < targetCount) {
        out += points.last()
    }
    return out
}

internal fun SwipeGestureDecoder.computePathLength(points: List<SwipePoint>): Float {
    var total = 0f
    for (i in 1 until points.size) {
        total += hypot(points[i].x - points[i - 1].x, points[i].y - points[i - 1].y)
    }
    return total
}

/**
 * Detects accidental finger-slips during fast tapping that should not decode as a glide word:
 * - Micro-drift that never leaves a 0.55-key-width radius of the start point and has total
 *   travel < 0.70 key widths (geometrically impossible to visit two distinct keys).
 * - Ultra-brief same-key rollover slip (duration in 1..45 ms, max displacement < 0.85 key
 *   widths, starting and ending on the exact same nearest key).
 *
 * Real short 2-letter swipes (e.g. "in", "es") travel >= 0.9 key widths to a different key,
 * and same-start-end words (e.g. "that", "ende") exceed 1.5 key widths of max displacement.
 */
internal fun SwipeGestureDecoder.isLikelyAccidentalTapGlideImpl(
    points: List<SwipePoint>,
    keyCenters: List<KeyCenter>
): Boolean {
    if (points.size < 2 || keyCenters.isEmpty()) return true
    val avgKeyGap = estimateKeyWidth(keyCenters).coerceAtLeast(1e-3f)
    val start = points.first()
    var maxDisp = 0f
    var totalLen = 0f
    var prev = start
    for (i in 1 until points.size) {
        val cur = points[i]
        totalLen += hypot(cur.x - prev.x, cur.y - prev.y)
        val disp = hypot(cur.x - start.x, cur.y - start.y)
        if (disp > maxDisp) maxDisp = disp
        prev = cur
    }
    if (maxDisp < avgKeyGap * 0.55f && totalLen < avgKeyGap * 0.70f) {
        return true
    }
    val durationMs = points.last().timestampMs - start.timestampMs
    if (durationMs in 1L..45L && maxDisp < avgKeyGap * 0.85f) {
        val startKey = nearestKeys(start, keyCenters, count = 1).firstOrNull()?.first
        val endKey = nearestKeys(points.last(), keyCenters, count = 1).firstOrNull()?.first
        if (startKey != null && startKey == endKey) {
            return true
        }
    }
    return false
}

/**
 * Fast Sakoe-Chiba banded Dynamic Time Warping distance normalized by path length,
 * using reusable ThreadLocal scratch buffers for zero per-candidate heap allocations.
 */
internal fun SwipeGestureDecoder.bandedDtwDistanceImpl(a: List<SwipePoint>, b: List<SwipePoint>, band: Int = DTW_BAND): Double {
    val n = a.size
    val m = b.size
    if (n == 0 || m == 0) return Double.MAX_VALUE
    val inf = 1e12
    val pair = dtwScratch.get()
    var prev: DoubleArray
    var curr: DoubleArray
    if (pair != null && m + 1 <= pair.first.size) {
        prev = pair.first
        curr = pair.second
        prev.fill(inf, 0, m + 1)
    } else {
        prev = DoubleArray(m + 1) { inf }
        curr = DoubleArray(m + 1) { inf }
    }
    prev[0] = 0.0
    for (i in 1..n) {
        val jStart = maxOf(1, i - band)
        val jEnd = minOf(m, i + band)
        // Only reset indices that could be read as boundary cells
        curr[0] = inf
        if (jStart > 1) curr[jStart - 1] = inf
        if (jEnd < m) curr[jEnd + 1] = inf
        val ax = a[i - 1].x
        val ay = a[i - 1].y
        for (j in jStart..jEnd) {
            val dx = (ax - b[j - 1].x).toDouble()
            val dy = (ay - b[j - 1].y).toDouble()
            val cost = hypot(dx, dy)
            val bestPrev = minOf(prev[j], curr[j - 1], prev[j - 1])
            curr[j] = cost + bestPrev
        }
        val tmp = prev
        prev = curr
        curr = tmp
    }
    return prev[m] / maxOf(n, m)
}
