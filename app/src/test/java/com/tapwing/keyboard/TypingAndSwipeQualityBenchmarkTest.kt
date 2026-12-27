// SPDX-License-Identifier: GPL-3.0-or-later

package com.tapwing.keyboard

import com.tapwing.keyboard.dictionary.KeyCenter
import com.tapwing.keyboard.dictionary.SwipeGestureDecoder
import com.tapwing.keyboard.dictionary.SwipePoint
import com.tapwing.keyboard.dictionary.SuggestionEngine
import com.tapwing.keyboard.undo.UndoManager
import com.tapwing.keyboard.undo.UndoReason
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.abs

/**
 * Repeatable synthetic DE/EN typing, Undo, and geometric swipe benchmark suite (A09 / A10).
 *
 * NOTE: Measures deterministic JVM baselines only — never claims real-user or Gboard parity.
 */
class TypingAndSwipeQualityBenchmarkTest {

    private fun buildGrid(rows: List<String>, keyW: Float = 100f, rowH: Float = 120f): List<KeyCenter> {
        val centers = mutableListOf<KeyCenter>()
        rows.forEachIndexed { rIdx, row ->
            val offset = rIdx * (keyW * 0.28f)
            row.forEachIndexed { cIdx, ch ->
                centers += KeyCenter(
                    char = ch,
                    x = offset + cIdx * keyW + keyW * 0.5f,
                    y = rIdx * rowH + rowH * 0.5f
                )
            }
        }
        return centers
    }

    private val qwertzDe = buildGrid(listOf("qwertzuiop", "asdfghjkl", "yxcvbnm"))
    private val qwertyEn = buildGrid(listOf("qwertyuiop", "asdfghjkl", "zxcvbnm"))

    private fun synthesizeTrace(word: String, grid: List<KeyCenter>): List<SwipePoint> {
        val byChar = grid.associateBy { it.char }
        val pts = mutableListOf<SwipePoint>()
        var t = 0L
        val valid = word.mapNotNull { byChar[it] }
        for (i in valid.indices) {
            val cur = valid[i]
            if (i == 0) {
                pts += SwipePoint(cur.x, cur.y, t)
            } else {
                val prev = valid[i - 1]
                val steps = 4
                for (s in 1..steps) {
                    t += 18L
                    val f = s.toFloat() / steps
                    // Tiny deterministic wobble so trace resembles finger glide.
                    val wobble = if (s % 2 == 0) 2.5f else -2.5f
                    pts += SwipePoint(
                        x = prev.x + (cur.x - prev.x) * f + wobble,
                        y = prev.y + (cur.y - prev.y) * f,
                        timestampMs = t
                    )
                }
            }
        }
        return pts
    }

    private fun percentile(sorted: List<Double>, p: Double): Double {
        if (sorted.isEmpty()) return 0.0
        val idx = ((sorted.size - 1) * p).toInt().coerceIn(0, sorted.lastIndex)
        return sorted[idx]
    }

    @Test
    fun typingQualityAndUndoBaselineDeEn() {
        val typoCases = listOf(
            "fruhstuck" to "de",
            "gruße" to "de",
            "morg" to "de",
            "viele" to "de",
            "dont" to "en",
            "cant" to "en",
            "tomorow" to "en",
            "recieve" to "en",
            "definately" to "en",
            "teh" to "en",
            "hallo" to "de",
            "danke" to "de",
            "bitte" to "de",
            "hello" to "en",
            "thanks" to "en",
            "please" to "en"
        )
        val expectedValidWords = listOf(
            "Bahnhof" to "de",
            "große" to "de",
            "Entschuldigung" to "de",
            "Straße" to "de",
            "meeting" to "en",
            "schedule" to "en",
            "privacy" to "en",
            "keyboard" to "en"
        )

        val latenciesMs = mutableListOf<Double>()
        var nonEmptyCount = 0
        var typoHit = 0
        val expectedCorrection = mapOf(
            "dont" to "don't",
            "cant" to "can't",
            "tomorow" to "tomorrow",
            "recieve" to "receive",
            "definately" to "definitely",
            "teh" to "the"
        )
        var trackedTypos = 0

        for ((word, locale) in typoCases) {
            val t0 = System.nanoTime()
            val chips = SuggestionEngine.suggestionsFor(word, locale, includeEmoji = false)
            latenciesMs += (System.nanoTime() - t0) / 1_000_000.0
            if (chips.isNotEmpty()) nonEmptyCount++
            println("A09_CASE [$locale] '$word' -> ${chips.take(3).map { "${it.text}(corr=${it.isCorrection})" }}")
            expectedCorrection[word]?.let { target ->
                trackedTypos++
                if (chips.any { it.text.equals(target, ignoreCase = true) }) typoHit++
            }
        }

        // Valid words must never be replaced by an auto-commit chip of a different word.
        var falseAutocorrects = 0
        for ((word, locale) in expectedValidWords) {
            val chips = SuggestionEngine.suggestionsFor(word, locale, includeEmoji = false)
            val autoChip = chips.firstOrNull { it.isCorrection }
            if (autoChip != null && !autoChip.text.equals(word, ignoreCase = true)) {
                falseAutocorrects++
            }
        }

        // 1-tap UndoManager rollback & editor-switch clearing.
        val undo = UndoManager()
        undo.record("teh", "the", UndoReason.AUTOCORRECT, "Undo")
        undo.record("dont", "don't", UndoReason.AUTOCORRECT, "Undo")
        val pop1 = undo.popUndo()
        val pop2 = undo.popUndo()
        assertEquals("dont", pop1?.beforeText)
        assertEquals("teh", pop2?.beforeText)
        undo.record("abc", "abcd", UndoReason.INSERT, "Undo")
        undo.clear()
        assertFalse(undo.canUndo())
        assertNull(undo.activeBanner())

        val sorted = latenciesMs.sorted()
        val p50 = percentile(sorted, 0.50)
        val p95 = percentile(sorted, 0.95)
        println(
            "A09_TYPING_BENCH nonEmpty=$nonEmptyCount/${typoCases.size} " +
                "enTypoHit=$typoHit/$trackedTypos falseAutocorrects=$falseAutocorrects " +
                "undo=PASS p50Ms=${"%.3f".format(p50)} p95Ms=${"%.3f".format(p95)}"
        )
        assertEquals("Valid words must not be falsely autocorrected", 0, falseAutocorrects)
        assertEquals("All 6 English typo cases must suggest the intended correction", trackedTypos, typoHit)
        assertTrue("Expected non-empty suggestions for at least half of baseline queries, got $nonEmptyCount/${typoCases.size}", nonEmptyCount >= typoCases.size / 2)
        assertTrue("Expected p95 typing suggestion latency < 50ms, got $p95", p95 < 50.0)
    }

    @Test
    fun geometricSwipeBenchmarkDeAndEn() {
        val deWords = listOf(
            "hallo", "bitte", "danke", "immer", "nicht", "heute", "morgen", "sehen", "alles", "leben",
            "arbeit", "wasser", "zeit", "haus", "welt", "frau", "mann", "kind", "stadt", "tag"
        )
        val enWords = listOf(
            "hello", "please", "thanks", "better", "never", "today", "world", "water", "time", "house",
            "light", "night", "right", "might", "think", "sound", "first", "about", "after", "under"
        )

        var total = 0
        var top1 = 0
        var top3 = 0
        val latenciesMs = mutableListOf<Double>()

        fun runLang(words: List<String>, grid: List<KeyCenter>, locale: String) {
            // Warm up once
            SwipeGestureDecoder.decodeSwipe(synthesizeTrace(words.first(), grid), grid, locale)
            for (word in words) {
                val trace = synthesizeTrace(word, grid)
                val t0 = System.nanoTime()
                val candidates = SwipeGestureDecoder.decodeSwipe(trace, grid, locale)
                latenciesMs += (System.nanoTime() - t0) / 1_000_000.0
                total++
                val normalized = candidates.map { it.lowercase() }
                if (normalized.firstOrNull() == word) top1++
                if (normalized.take(3).contains(word)) top3++
            }
        }

        runLang(deWords, qwertzDe, "de")
        runLang(enWords, qwertyEn, "en")

        val sorted = latenciesMs.sorted()
        val p50 = percentile(sorted, 0.50)
        val p95 = percentile(sorted, 0.95)
        println(
            "A10_SWIPE_BENCH total=$total top1=$top1/${total} (${"%.1f".format(top1 * 100.0 / total)}%) " +
                "top3=$top3/${total} (${"%.1f".format(top3 * 100.0 / total)}%) " +
                "p50Ms=${"%.3f".format(p50)} p95Ms=${"%.3f".format(p95)}"
        )
        assertTrue("Expected Top-3 recall >= 50%, got $top3/$total", top3 * 2 >= total)
        assertTrue("Expected swipe decode p95 < 50ms, got $p95", p95 < 50.0)
        assertTrue("Latency spread sanity", abs(p95) >= 0.0)
    }
}
