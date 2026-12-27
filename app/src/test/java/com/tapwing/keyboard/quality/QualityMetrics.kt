// SPDX-License-Identifier: GPL-3.0-or-later

package com.tapwing.keyboard.quality

import kotlin.math.min

data class TypingQualityReport(
    val locale: String,
    val sentenceCount: Int,
    val evaluatedTokens: Int,
    val werAfterAutocorrect: Double,
    val falseCorrectionRate: Double,
    val top1Accuracy: Double,
    val top3Accuracy: Double,
    val keystrokeSavings: Double,
    val latencyP50Ms: Double,
    val latencyP95Ms: Double
)

data class SwipeQualityReport(
    val locale: String,
    val datasetKind: SwipeDatasetKind,
    val total: Int,
    val top1Accuracy: Double,
    val top3Accuracy: Double,
    val latencyP50Ms: Double,
    val latencyP95Ms: Double
)

data class QualityBaseline(
    val typingDe: TypingThresholds,
    val typingEn: TypingThresholds,
    val swipeRealFutoEn: SwipeThresholds,
    val swipeSyntheticDe: SwipeThresholds,
    val swipeSyntheticEn: SwipeThresholds
)

data class TypingThresholds(
    val werAfterAutocorrect: Double,
    val falseCorrectionRate: Double,
    val top1Accuracy: Double,
    val top3Accuracy: Double,
    val keystrokeSavings: Double
)

data class SwipeThresholds(
    val top1Accuracy: Double,
    val top3Accuracy: Double
)

object QualityMetrics {
    const val MAX_REGRESSION_PP = 0.01 // 1.0 percentage point

    /**
     * Standard word-level Levenshtein distance (case-insensitive).
     */
    fun wordEditDistance(reference: List<String>, hypothesis: List<String>): Int {
        val n = reference.size
        val m = hypothesis.size
        if (n == 0) return m
        if (m == 0) return n
        var prev = IntArray(m + 1) { it }
        var curr = IntArray(m + 1)
        for (i in 1..n) {
            curr[0] = i
            val refWord = reference[i - 1]
            for (j in 1..m) {
                val cost = if (refWord.equals(hypothesis[j - 1], ignoreCase = true)) 0 else 1
                curr[j] = min(
                    min(prev[j] + 1, curr[j - 1] + 1),
                    prev[j - 1] + cost
                )
            }
            val tmp = prev
            prev = curr
            curr = tmp
        }
        return prev[m]
    }

    fun wordErrorRate(reference: List<String>, hypothesis: List<String>): Double {
        if (reference.isEmpty()) return if (hypothesis.isEmpty()) 0.0 else 1.0
        return wordEditDistance(reference, hypothesis).toDouble() / reference.size.toDouble()
    }

    fun keystrokeSavings(totalTargetChars: Int, totalTypedChars: Int): Double {
        if (totalTargetChars <= 0) return 0.0
        return ((totalTargetChars - totalTypedChars).toDouble() / totalTargetChars.toDouble())
            .coerceIn(0.0, 1.0)
    }

    fun percentile(values: List<Double>, p: Double): Double {
        if (values.isEmpty()) return 0.0
        val sorted = values.sorted()
        val idx = ((sorted.size - 1) * p).toInt().coerceIn(0, sorted.lastIndex)
        return sorted[idx]
    }

    /**
     * Returns a list of human-readable regression violations whenever [current] degrades
     * beyond [maxRegressionPp] (default 1.0 percentage point) relative to [baseline].
     */
    fun findTypingRegressions(
        current: TypingQualityReport,
        baseline: TypingThresholds,
        maxRegressionPp: Double = MAX_REGRESSION_PP
    ): List<String> {
        val violations = mutableListOf<String>()
        if (current.werAfterAutocorrect > baseline.werAfterAutocorrect + maxRegressionPp) {
            violations += "${current.locale} WER regressed: ${fmt(current.werAfterAutocorrect)} > ${fmt(baseline.werAfterAutocorrect)} + ${fmt(maxRegressionPp)}"
        }
        if (current.falseCorrectionRate > baseline.falseCorrectionRate + maxRegressionPp) {
            violations += "${current.locale} falseCorrectionRate regressed: ${fmt(current.falseCorrectionRate)} > ${fmt(baseline.falseCorrectionRate)} + ${fmt(maxRegressionPp)}"
        }
        if (current.top1Accuracy < baseline.top1Accuracy - maxRegressionPp) {
            violations += "${current.locale} top1Accuracy regressed: ${fmt(current.top1Accuracy)} < ${fmt(baseline.top1Accuracy)} - ${fmt(maxRegressionPp)}"
        }
        if (current.top3Accuracy < baseline.top3Accuracy - maxRegressionPp) {
            violations += "${current.locale} top3Accuracy regressed: ${fmt(current.top3Accuracy)} < ${fmt(baseline.top3Accuracy)} - ${fmt(maxRegressionPp)}"
        }
        if (current.keystrokeSavings < baseline.keystrokeSavings - maxRegressionPp) {
            violations += "${current.locale} keystrokeSavings regressed: ${fmt(current.keystrokeSavings)} < ${fmt(baseline.keystrokeSavings)} - ${fmt(maxRegressionPp)}"
        }
        return violations
    }

    fun findSwipeRegressions(
        current: SwipeQualityReport,
        baseline: SwipeThresholds,
        maxRegressionPp: Double = MAX_REGRESSION_PP
    ): List<String> {
        val violations = mutableListOf<String>()
        val label = "${current.locale}/${current.datasetKind}"
        if (current.top1Accuracy < baseline.top1Accuracy - maxRegressionPp) {
            violations += "$label top1Accuracy regressed: ${fmt(current.top1Accuracy)} < ${fmt(baseline.top1Accuracy)} - ${fmt(maxRegressionPp)}"
        }
        if (current.top3Accuracy < baseline.top3Accuracy - maxRegressionPp) {
            violations += "$label top3Accuracy regressed: ${fmt(current.top3Accuracy)} < ${fmt(baseline.top3Accuracy)} - ${fmt(maxRegressionPp)}"
        }
        return violations
    }

    private fun fmt(v: Double): String = "%.4f".format(v)
}
