// SPDX-License-Identifier: GPL-3.0-or-later

package com.tapwing.keyboard.dictionary

import kotlin.math.abs

/**
 * Splits a continuous glide trace into separate word traces when the user pauses
 * (dwells) on the spacebar between words.
 *
 * Pure, JVM-testable helper:
 * - Dwell shorter than [DEFAULT_SPACEBAR_DWELL_MS] never splits (quick pass-through).
 * - Dwell outside the spacebar hitbox never splits.
 * - Trailing/leading spacebar touches never produce empty segments.
 */
object MultiWordSwipeSplitter {

    const val DEFAULT_SPACEBAR_DWELL_MS: Long = 140L
    const val MIN_SEGMENT_POINTS: Int = 2

    /**
     * Infers the spacebar hitbox from [keyCenters]. Prefers an explicit `' '` entry
     * if present; otherwise derives the bottom center row below the lowest letter keys.
     */
    internal fun resolveSpacebarBounds(keyCenters: List<KeyCenter>): SpacebarBounds? {
        if (keyCenters.isEmpty()) return null
        val explicitSpace = keyCenters.firstOrNull { it.char == ' ' }
        val minX = keyCenters.minOf { it.x }
        val maxX = keyCenters.maxOf { it.x }
        val width = (maxX - minX).coerceAtLeast(1f)
        val letterYs = keyCenters.filter { it.char.isLetter() }.map { it.y }
        val maxLetterY = letterYs.maxOrNull() ?: keyCenters.maxOf { it.y }
        val minLetterY = letterYs.minOrNull() ?: keyCenters.minOf { it.y }
        val rowHeight = if (letterYs.size >= 2) {
            val distinctYs = letterYs.distinct().sorted()
            val diffs = distinctYs.zipWithNext { a, b -> abs(b - a) }.filter { it > 4f }
            diffs.minOrNull() ?: ((maxLetterY - minLetterY) / 2f).coerceAtLeast(24f)
        } else {
            48f
        }
        return if (explicitSpace != null) {
            SpacebarBounds(
                minX = explicitSpace.x - width * 0.25f,
                maxX = explicitSpace.x + width * 0.25f,
                minY = explicitSpace.y - rowHeight * 0.55f,
                maxY = explicitSpace.y + rowHeight * 0.85f
            )
        } else {
            SpacebarBounds(
                minX = minX + width * 0.20f,
                maxX = maxX - width * 0.20f,
                minY = maxLetterY + rowHeight * 0.45f,
                maxY = maxLetterY + rowHeight * 1.95f
            )
        }
    }

    internal data class SpacebarBounds(
        val minX: Float,
        val maxX: Float,
        val minY: Float,
        val maxY: Float
    ) {
        fun contains(x: Float, y: Float): Boolean =
            x in minX..maxX && y in minY..maxY
    }

    /**
     * Returns one or more word point lists. When no qualifying spacebar dwell is
     * detected, returns a single-element list containing the original [points].
     */
    fun splitBySpacebarDwell(
        points: List<SwipePoint>,
        keyCenters: List<KeyCenter>,
        dwellMs: Long = DEFAULT_SPACEBAR_DWELL_MS
    ): List<List<SwipePoint>> {
        if (points.size < MIN_SEGMENT_POINTS * 2) return listOf(points)
        val bounds = resolveSpacebarBounds(keyCenters) ?: return listOf(points)
        val thresholdMs = dwellMs.coerceAtLeast(40L)

        val segments = mutableListOf<List<SwipePoint>>()
        val current = ArrayList<SwipePoint>(points.size)
        var spaceEnterTs: Long? = null
        var spaceRunStartIdx = -1
        var splitCommittedForRun = false

        for (i in points.indices) {
            val pt = points[i]
            val insideSpace = bounds.contains(pt.x, pt.y)
            if (insideSpace) {
                if (spaceEnterTs == null) {
                    spaceEnterTs = pt.timestampMs
                    spaceRunStartIdx = current.size
                    splitCommittedForRun = false
                }
                val dwell = pt.timestampMs - spaceEnterTs
                if (!splitCommittedForRun && dwell >= thresholdMs && spaceRunStartIdx >= MIN_SEGMENT_POINTS) {
                    val wordTrace = current.subList(0, spaceRunStartIdx).toList()
                    segments.add(wordTrace)
                    current.clear()
                    splitCommittedForRun = true
                }
                if (!splitCommittedForRun) {
                    current.add(pt)
                }
            } else {
                spaceEnterTs = null
                spaceRunStartIdx = -1
                splitCommittedForRun = false
                current.add(pt)
            }
        }

        if (current.size >= MIN_SEGMENT_POINTS) {
            segments.add(current)
        }

        return if (segments.isEmpty()) listOf(points) else segments
    }
}
