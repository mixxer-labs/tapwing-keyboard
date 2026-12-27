// SPDX-License-Identifier: GPL-3.0-or-later

package com.tapwing.keyboard.quality

import com.tapwing.keyboard.dictionary.KeyCenter
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.ln
import kotlin.math.sqrt
import kotlin.random.Random

data class NoisyTap(
    val x: Float,
    val y: Float,
    val key: Char
)

enum class NoiseKind {
    CLEAN,
    GAUSSIAN_TAP,
    OMISSION,
    TRANSPOSITION,
    MISSING_SPACE,
    ACCIDENTAL_SPACE,
    MISSED_SPACEBAR
}

data class NoiseConfig(
    val tapSigmaRatio: Float = 0.24f,
    val keyWidth: Float = 100f,
    val keyHeight: Float = 120f,
    val omissionProb: Double = 0.025,
    val transpositionProb: Double = 0.025,
    val missingSpaceProb: Double = 0.02,
    val accidentalSpaceProb: Double = 0.015,
    val missedSpacebarProb: Double = 0.015
)

data class NoisyToken(
    val typedText: String,
    val expectedWords: List<String>,
    val taps: List<NoisyTap>,
    val noiseKind: NoiseKind
)

/**
 * Deterministic touch-noise generator for JVM typing-quality evaluation.
 *
 * Models Gaussian finger scatter relative to key width/height plus realistic mobile typing
 * errors: omissions, adjacent transpositions, missing spaces, accidental space splits, and
 * bottom-row misses (`c`/`v`/`b`/`n`/`m`) instead of the spacebar.
 */
class TouchNoiseSimulator(seed: Long) {
    private val random = Random(seed)
    private var spareGaussian: Double? = null

    fun nextGaussian(): Double {
        spareGaussian?.let {
            spareGaussian = null
            return it
        }
        var u1 = random.nextDouble()
        while (u1 <= 1e-12) u1 = random.nextDouble()
        val u2 = random.nextDouble()
        val mag = sqrt(-2.0 * ln(u1))
        val z0 = mag * cos(2.0 * PI * u2)
        val z1 = mag * kotlin.math.sin(2.0 * PI * u2)
        spareGaussian = z1
        return z0
    }

    fun nearestKey(x: Float, y: Float, grid: List<KeyCenter>): KeyCenter {
        var best = grid.first()
        var bestDist = hypot((x - best.x).toDouble(), (y - best.y).toDouble())
        for (i in 1 until grid.size) {
            val k = grid[i]
            val d = hypot((x - k.x).toDouble(), (y - k.y).toDouble())
            if (d < bestDist) {
                best = k
                bestDist = d
            }
        }
        return best
    }

    fun simulateWordTaps(word: String, grid: List<KeyCenter>, config: NoiseConfig): List<NoisyTap> {
        val byChar = grid.associateBy { it.char }
        val sigmaX = config.tapSigmaRatio * config.keyWidth
        val sigmaY = config.tapSigmaRatio * config.keyHeight
        return word.map { ch ->
            val center = byChar[ch.lowercaseChar()]
            if (center == null) {
                NoisyTap(x = -1f, y = -1f, key = ch)
            } else {
                val x = center.x + (nextGaussian() * sigmaX).toFloat()
                val y = center.y + (nextGaussian() * sigmaY).toFloat()
                val landed = nearestKey(x, y, grid).char
                val preserved = if (ch.isUpperCase()) landed.uppercaseChar() else landed
                NoisyTap(x = x, y = y, key = preserved)
            }
        }
    }

    fun corruptSentence(
        words: List<String>,
        grid: List<KeyCenter>,
        config: NoiseConfig = NoiseConfig()
    ): List<NoisyToken> {
        val out = ArrayList<NoisyToken>(words.size)
        var i = 0
        while (i < words.size) {
            val w = words[i]
            val r = random.nextDouble()

            if (i + 1 < words.size && w.length >= 2 && words[i + 1].length >= 2) {
                if (r < config.missingSpaceProb) {
                    val combined = w + words[i + 1]
                    out += NoisyToken(
                        typedText = combined,
                        expectedWords = listOf(w, words[i + 1]),
                        taps = emptyList(),
                        noiseKind = NoiseKind.MISSING_SPACE
                    )
                    i += 2
                    continue
                }
                if (r < config.missingSpaceProb + config.missedSpacebarProb) {
                    val spaceChar = SPACEBAR_NEIGHBORS[random.nextInt(SPACEBAR_NEIGHBORS.size)]
                    val combined = "$w$spaceChar${words[i + 1]}"
                    out += NoisyToken(
                        typedText = combined,
                        expectedWords = listOf(w, words[i + 1]),
                        taps = emptyList(),
                        noiseKind = NoiseKind.MISSED_SPACEBAR
                    )
                    i += 2
                    continue
                }
            }

            if (w.length >= 5 && r >= config.missingSpaceProb + config.missedSpacebarProb &&
                r < config.missingSpaceProb + config.missedSpacebarProb + config.accidentalSpaceProb
            ) {
                val splitAt = 1 + random.nextInt(w.length - 2)
                out += NoisyToken(
                    typedText = "${w.substring(0, splitAt)} ${w.substring(splitAt)}",
                    expectedWords = listOf(w),
                    taps = emptyList(),
                    noiseKind = NoiseKind.ACCIDENTAL_SPACE
                )
                i++
                continue
            }

            if (w.length >= 4 && random.nextDouble() < config.omissionProb) {
                val dropIdx = 1 + random.nextInt(w.length - 2)
                val typed = w.removeRange(dropIdx, dropIdx + 1)
                out += NoisyToken(
                    typedText = typed,
                    expectedWords = listOf(w),
                    taps = emptyList(),
                    noiseKind = NoiseKind.OMISSION
                )
                i++
                continue
            }

            if (w.length >= 4 && random.nextDouble() < config.transpositionProb) {
                val swapIdx = 1 + random.nextInt(w.length - 3)
                val chars = w.toCharArray()
                val tmp = chars[swapIdx]
                chars[swapIdx] = chars[swapIdx + 1]
                chars[swapIdx + 1] = tmp
                out += NoisyToken(
                    typedText = String(chars),
                    expectedWords = listOf(w),
                    taps = emptyList(),
                    noiseKind = NoiseKind.TRANSPOSITION
                )
                i++
                continue
            }

            val taps = simulateWordTaps(w, grid, config)
            val typed = buildString(taps.size) { taps.forEach { append(it.key) } }
            val kind = if (typed.equals(w, ignoreCase = true)) NoiseKind.CLEAN else NoiseKind.GAUSSIAN_TAP
            out += NoisyToken(
                typedText = typed,
                expectedWords = listOf(w),
                taps = taps,
                noiseKind = kind
            )
            i++
        }
        return out
    }

    companion object {
        private val SPACEBAR_NEIGHBORS = charArrayOf('c', 'v', 'b', 'n', 'm')
    }
}
