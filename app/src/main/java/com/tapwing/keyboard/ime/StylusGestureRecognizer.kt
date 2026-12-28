// SPDX-License-Identifier: GPL-3.0-or-later

package com.tapwing.keyboard.ime

import android.view.inputmethod.HandwritingGesture
import android.view.inputmethod.InputConnection
import kotlin.math.abs
import kotlin.math.acos
import kotlin.math.atan2
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min

object StylusGestureRecognizer {

    fun classify(
        stroke: StylusStroke,
        config: StylusGestureConfig = StylusGestureConfig()
    ): StylusGesture {
        val bounds = stroke.bounds() ?: return StylusGesture.None
        val pathLength = stroke.pathLength()

        classifySelect(stroke, bounds, pathLength, config)?.let { return it }
        classifyDelete(stroke, bounds, pathLength, config)?.let { return it }
        classifyInsert(stroke, bounds, config)?.let { return it }
        return StylusGesture.None
    }

    private fun classifySelect(
        stroke: StylusStroke,
        bounds: StylusRect,
        pathLength: Float,
        config: StylusGestureConfig
    ): StylusGesture.Select? {
        val pts = stroke.points
        if (pts.size < config.minPointsForCircle) return null
        val width = bounds.width
        val height = bounds.height
        if (width < config.minCircleDiameterPx || height < config.minCircleDiameterPx) return null

        val maxDim = max(width, height)
        val minDim = min(width, height)
        if (minDim / maxDim < config.minCircleAspectRatio) return null

        val start = pts.first()
        val end = pts.last()
        val closureDist = pointDistance(start, end)
        if (closureDist > config.maxCircleClosureRatio * maxDim) return null

        if (pathLength < config.minCirclePerimeterRatio * (width + height)) return null

        var sumX = 0f
        var sumY = 0f
        for (p in pts) {
            sumX += p.x
            sumY += p.y
        }
        val cx = sumX / pts.size
        val cy = sumY / pts.size

        val (signedWinding, absWinding) = computeWinding(pts, cx, cy)
        if (absWinding <= 0f) return null
        if (abs(signedWinding) < config.minCircleWindingRadians) return null
        if (abs(signedWinding) / absWinding < config.minCircleWindingConsistency) return null

        return StylusGesture.Select(area = bounds)
    }

    private fun classifyDelete(
        stroke: StylusStroke,
        bounds: StylusRect,
        pathLength: Float,
        config: StylusGestureConfig
    ): StylusGesture.Delete? {
        val pts = stroke.points
        if (pts.size < config.minPointsForStrike) return null
        val width = bounds.width
        val height = bounds.height
        if (width < config.minStrikeWidthPx || height > config.maxStrikeHeightPx) return null
        if (height / width > config.maxStrikeAspectRatio) return null

        val start = pts.first()
        val end = pts.last()
        val netDx = abs(end.x - start.x)
        if (netDx / width < config.minStrikeNetDxRatio) return null

        val chord = pointDistance(start, end)
        if (chord <= 0f) return null
        if (pathLength / chord > config.maxStrikeTortuosity) return null

        val maxAllowedDeviation = config.maxStrikePerpDeviationRatio * width
        for (i in 1 until pts.lastIndex) {
            val dev = perpendicularDistanceToSegment(pts[i], start, end)
            if (dev > maxAllowedDeviation) return null
        }

        val expandedArea = bounds.expandedVerticallyToMinHeight(config.minDeleteAreaHeightPx)
        return StylusGesture.Delete(area = expandedArea)
    }

    private fun classifyInsert(
        stroke: StylusStroke,
        bounds: StylusRect,
        config: StylusGestureConfig
    ): StylusGesture.Insert? {
        val pts = stroke.points
        if (pts.size < config.minPointsForCaret) return null
        val width = bounds.width
        val height = bounds.height
        if (width < config.minCaretWidthPx || width > config.maxCaretWidthPx) return null
        if (height < config.minCaretHeightPx || height > config.maxCaretHeightPx) return null

        val aspect = width / height
        if (aspect < config.minCaretAspectRatio || aspect > config.maxCaretAspectRatio) return null

        val minYIdx = pts.indices.minBy { pts[it].y }
        val maxYIdx = pts.indices.maxBy { pts[it].y }

        return evaluateCaretCandidate(pts, minYIdx, height, config)
            ?: evaluateCaretCandidate(pts, maxYIdx, height, config)
    }

    private fun evaluateCaretCandidate(
        pts: List<StylusPoint>,
        apexIdx: Int,
        height: Float,
        config: StylusGestureConfig
    ): StylusGesture.Insert? {
        if (apexIdx <= 0 || apexIdx >= pts.lastIndex) return null
        val start = pts.first()
        val apex = pts[apexIdx]
        val end = pts.last()

        // Start and end must lie on opposite horizontal sides of the apex.
        if ((apex.x - start.x) * (end.x - apex.x) <= 0f) return null

        // Endpoints should sit at roughly the same vertical baseline.
        if (abs(start.y - end.y) > config.maxCaretEndpointYOffsetRatio * height) return null

        val leg1Height = abs(apex.y - start.y)
        val leg2Height = abs(apex.y - end.y)
        val minLegHeight = config.minCaretLegHeightRatio * height
        if (leg1Height < minLegHeight || leg2Height < minLegHeight) return null

        val leg1Chord = pointDistance(start, apex)
        val leg2Chord = pointDistance(apex, end)
        val maxLeg = max(leg1Chord, leg2Chord)
        if (maxLeg <= 0f) return null
        if (min(leg1Chord, leg2Chord) / maxLeg < config.minCaretLegBalance) return null

        val leg1Length = segmentPathLength(pts, 0, apexIdx)
        val leg2Length = segmentPathLength(pts, apexIdx, pts.lastIndex)
        if (leg1Length / leg1Chord > config.maxCaretLegTortuosity) return null
        if (leg2Length / leg2Chord > config.maxCaretLegTortuosity) return null

        val maxDev1 = config.maxCaretLegDeviationRatio * leg1Chord
        for (i in 1 until apexIdx) {
            if (perpendicularDistanceToSegment(pts[i], start, apex) > maxDev1) return null
        }
        val maxDev2 = config.maxCaretLegDeviationRatio * leg2Chord
        for (i in apexIdx + 1 until pts.lastIndex) {
            if (perpendicularDistanceToSegment(pts[i], apex, end) > maxDev2) return null
        }

        val angleDeg = angleBetweenDeg(
            ax = start.x - apex.x,
            ay = start.y - apex.y,
            bx = end.x - apex.x,
            by = end.y - apex.y
        )
        if (angleDeg < config.minCaretApexAngleDeg || angleDeg > config.maxCaretApexAngleDeg) return null

        return StylusGesture.Insert(insertionPoint = apex)
    }

    private fun computeWinding(pts: List<StylusPoint>, cx: Float, cy: Float): Pair<Float, Float> {
        var signedTotal = 0f
        var absTotal = 0f
        var prevAngle = atan2(pts[0].y - cy, pts[0].x - cx)
        for (i in 1 until pts.size) {
            val angle = atan2(pts[i].y - cy, pts[i].x - cx)
            var delta = angle - prevAngle
            while (delta > Math.PI.toFloat()) delta -= TWO_PI
            while (delta < -Math.PI.toFloat()) delta += TWO_PI
            signedTotal += delta
            absTotal += abs(delta)
            prevAngle = angle
        }
        return signedTotal to absTotal
    }

    private fun angleBetweenDeg(ax: Float, ay: Float, bx: Float, by: Float): Float {
        val normA = hypot(ax.toDouble(), ay.toDouble())
        val normB = hypot(bx.toDouble(), by.toDouble())
        if (normA == 0.0 || normB == 0.0) return 0f
        val cos = ((ax * bx + ay * by) / (normA * normB)).coerceIn(-1.0, 1.0)
        return Math.toDegrees(acos(cos)).toFloat()
    }

    private const val TWO_PI = (2.0 * Math.PI).toFloat()
}

internal fun pointDistance(a: StylusPoint, b: StylusPoint): Float =
    hypot((b.x - a.x).toDouble(), (b.y - a.y).toDouble()).toFloat()

internal fun segmentPathLength(points: List<StylusPoint>, startIdx: Int, endIdx: Int): Float {
    if (endIdx <= startIdx) return 0f
    var total = 0f
    for (i in startIdx until endIdx) {
        total += pointDistance(points[i], points[i + 1])
    }
    return total
}

internal fun perpendicularDistanceToSegment(
    p: StylusPoint,
    a: StylusPoint,
    b: StylusPoint
): Float {
    val dx = b.x - a.x
    val dy = b.y - a.y
    val lenSq = dx * dx + dy * dy
    if (lenSq <= 0f) return pointDistance(p, a)
    val t = (((p.x - a.x) * dx + (p.y - a.y) * dy) / lenSq).coerceIn(0f, 1f)
    val projX = a.x + t * dx
    val projY = a.y + t * dy
    return hypot((p.x - projX).toDouble(), (p.y - projY).toDouble()).toFloat()
}

/**
 * Coordinates stylus handwriting ink capture, gesture recognition, and API 34+
 * `HandwritingGesture` dispatch. Geometry and state transitions are pure and
 * JVM-testable; Android overlay rendering and `InputConnection` dispatch are
 * isolated to thin adapters.
 */
