// SPDX-License-Identifier: MIT

package com.tapwing.keyboard.ai

enum class DiffOp {
    UNCHANGED,
    ADDED,
    REMOVED
}

data class DiffSegment(
    val text: String,
    val op: DiffOp
)

/**
 * Pure JVM token-level LCS diff highlighter for Writing Aid 2.0 previews.
 * Produces compact merged segments of [DiffOp.UNCHANGED], [DiffOp.ADDED], and [DiffOp.REMOVED].
 */
object WritingDiffHighlighter {

    private val TOKEN_SPLIT = Regex("""\s+""")

    fun diffTokens(original: String, rewritten: String): List<DiffSegment> {
        val origTokens = original.trim().split(TOKEN_SPLIT).filter { it.isNotEmpty() }
        val newTokens = rewritten.trim().split(TOKEN_SPLIT).filter { it.isNotEmpty() }
        if (origTokens.isEmpty() && newTokens.isEmpty()) return emptyList()
        if (origTokens.isEmpty()) return listOf(DiffSegment(newTokens.joinToString(" "), DiffOp.ADDED))
        if (newTokens.isEmpty()) return listOf(DiffSegment(origTokens.joinToString(" "), DiffOp.REMOVED))

        val n = origTokens.size
        val m = newTokens.size
        val dp = Array(n + 1) { IntArray(m + 1) }
        for (i in n - 1 downTo 0) {
            for (j in m - 1 downTo 0) {
                dp[i][j] = if (origTokens[i] == newTokens[j]) {
                    dp[i + 1][j + 1] + 1
                } else {
                    maxOf(dp[i + 1][j], dp[i][j + 1])
                }
            }
        }

        val raw = ArrayList<Pair<String, DiffOp>>(n + m)
        var i = 0
        var j = 0
        while (i < n && j < m) {
            when {
                origTokens[i] == newTokens[j] -> {
                    raw += origTokens[i] to DiffOp.UNCHANGED
                    i++
                    j++
                }
                dp[i + 1][j] >= dp[i][j + 1] -> {
                    raw += origTokens[i] to DiffOp.REMOVED
                    i++
                }
                else -> {
                    raw += newTokens[j] to DiffOp.ADDED
                    j++
                }
            }
        }
        while (i < n) {
            raw += origTokens[i++] to DiffOp.REMOVED
        }
        while (j < m) {
            raw += newTokens[j++] to DiffOp.ADDED
        }

        val merged = ArrayList<DiffSegment>()
        for ((token, op) in raw) {
            val prev = merged.lastOrNull()
            if (prev != null && prev.op == op) {
                merged[merged.lastIndex] = prev.copy(text = "${prev.text} $token")
            } else {
                merged += DiffSegment(token, op)
            }
        }
        return merged
    }
}
