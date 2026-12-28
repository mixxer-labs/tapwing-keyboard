// SPDX-License-Identifier: GPL-3.0-or-later

package com.tapwing.keyboard.ime

import android.view.MotionEvent
import android.view.inputmethod.InputConnection
import java.io.Closeable


/**
 * Pure JVM coordinate sample captured during a stylus handwriting stroke.
 */
data class StylusPoint(
    val x: Float,
    val y: Float,
    val eventTimeMs: Long = 0L,
    val pressure: Float = 1f
)

/**
 * Pure JVM axis-aligned bounding rectangle for stroke geometry and gesture areas.
 */
data class StylusRect(
    val left: Float,
    val top: Float,
    val right: Float,
    val bottom: Float
) {
    val width: Float get() = (right - left).coerceAtLeast(0f)
    val height: Float get() = (bottom - top).coerceAtLeast(0f)
    val centerX: Float get() = (left + right) * 0.5f
    val centerY: Float get() = (top + bottom) * 0.5f

    fun expandedVerticallyToMinHeight(minHeight: Float): StylusRect {
        if (height >= minHeight) return this
        val half = minHeight * 0.5f
        return copy(top = centerY - half, bottom = centerY + half)
    }
}

/**
 * Immutable sequence of stylus samples for a single pen-down to pen-up stroke.
 */
data class StylusStroke(val points: List<StylusPoint>) {
    val isEmpty: Boolean get() = points.isEmpty()

    fun startPoint(): StylusPoint? = points.firstOrNull()

    fun endPoint(): StylusPoint? = points.lastOrNull()

    fun durationMs(): Long {
        val first = points.firstOrNull() ?: return 0L
        val last = points.lastOrNull() ?: return 0L
        return (last.eventTimeMs - first.eventTimeMs).coerceAtLeast(0L)
    }

    fun bounds(): StylusRect? {
        if (points.isEmpty()) return null
        var minX = points[0].x
        var maxX = points[0].x
        var minY = points[0].y
        var maxY = points[0].y
        for (i in 1 until points.size) {
            val p = points[i]
            if (p.x < minX) minX = p.x
            if (p.x > maxX) maxX = p.x
            if (p.y < minY) minY = p.y
            if (p.y > maxY) maxY = p.y
        }
        return StylusRect(left = minX, top = minY, right = maxX, bottom = maxY)
    }

    fun pathLength(): Float = segmentPathLength(points, 0, points.lastIndex)
}

/**
 * Recognized stylus editing gesture from stroke geometry.
 */
sealed interface StylusGesture {
    data class Delete(val area: StylusRect) : StylusGesture
    data class Select(val area: StylusRect) : StylusGesture
    data class Insert(val insertionPoint: StylusPoint) : StylusGesture
    data object None : StylusGesture
}

/**
 * Normalized stylus pointer actions decoupled from Android [MotionEvent].
 */
enum class StylusMotionAction {
    DOWN,
    MOVE,
    UP,
    CANCEL
}

/**
 * Outcome of dispatching a classified [StylusGesture] to an editor connection.
 */
enum class StylusGestureResult {
    DISPATCHED,
    NO_GESTURE,
    UNSUPPORTED_API,
    NO_CONNECTION,
    REJECTED
}

/**
 * Density-configurable geometric thresholds for stylus gesture classification.
 * Defaults are expressed in logical dp (1f == 1px at mdpi).
 */
data class StylusGestureConfig(
    val minStrikeWidthPx: Float = 48f,
    val maxStrikeHeightPx: Float = 44f,
    val maxStrikeAspectRatio: Float = 0.25f,
    val minStrikeNetDxRatio: Float = 0.80f,
    val maxStrikeTortuosity: Float = 1.25f,
    val maxStrikePerpDeviationRatio: Float = 0.16f,
    val minDeleteAreaHeightPx: Float = 24f,
    val minPointsForStrike: Int = 2,
    val minCircleDiameterPx: Float = 36f,
    val minCircleAspectRatio: Float = 0.25f,
    val maxCircleClosureRatio: Float = 0.42f,
    val minCirclePerimeterRatio: Float = 1.25f,
    val minCircleWindingRadians: Float = (1.55 * Math.PI).toFloat(),
    val minCircleWindingConsistency: Float = 0.72f,
    val minPointsForCircle: Int = 8,
    val minCaretWidthPx: Float = 16f,
    val maxCaretWidthPx: Float = 140f,
    val minCaretHeightPx: Float = 18f,
    val maxCaretHeightPx: Float = 140f,
    val minCaretAspectRatio: Float = 0.35f,
    val maxCaretAspectRatio: Float = 2.2f,
    val minCaretLegHeightRatio: Float = 0.55f,
    val minCaretLegBalance: Float = 0.45f,
    val maxCaretEndpointYOffsetRatio: Float = 0.40f,
    val maxCaretLegTortuosity: Float = 1.15f,
    val maxCaretLegDeviationRatio: Float = 0.14f,
    val minCaretApexAngleDeg: Float = 25f,
    val maxCaretApexAngleDeg: Float = 115f,
    val minPointsForCaret: Int = 3
) {
    companion object {
        fun fromDensity(density: Float): StylusGestureConfig {
            val scale = density.coerceAtLeast(1f)
            return StylusGestureConfig(
                minStrikeWidthPx = 48f * scale,
                maxStrikeHeightPx = 44f * scale,
                minDeleteAreaHeightPx = 24f * scale,
                minCircleDiameterPx = 36f * scale,
                minCaretWidthPx = 16f * scale,
                maxCaretWidthPx = 140f * scale,
                minCaretHeightPx = 18f * scale,
                maxCaretHeightPx = 140f * scale
            )
        }
    }
}

/**
 * Availability state of a local on-device stylus ink recognition model.
 */
enum class StylusInkAvailability {
    AVAILABLE,
    DOWNLOADABLE,
    UNSUPPORTED,
    FAILED
}

/**
 * Pure JVM outcome of recognizing one or more captured stylus ink strokes locally.
 */
sealed interface StylusInkRecognitionResult {
    data class Recognized(
        val text: String,
        val candidates: List<String> = if (text.isNotEmpty()) listOf(text) else emptyList()
    ) : StylusInkRecognitionResult
    data object Empty : StylusInkRecognitionResult
    data object Unavailable : StylusInkRecognitionResult
    data object Unsupported : StylusInkRecognitionResult
    data class Error(val message: String) : StylusInkRecognitionResult
}

/**
 * Flavor-safe contract for on-device stylus ink recognition.
 *
 * Implementations must:
 * - Run recognition strictly on-device with zero network/telemetry during typing.
 * - Never auto-download models without explicit user action.
 * - Avoid initializing heavy runtimes or native models during construction.
 */
interface StylusInkRecognizer : Closeable {
    suspend fun checkAvailability(languageTag: String): StylusInkAvailability
    suspend fun recognize(strokes: List<StylusStroke>, languageTag: String): StylusInkRecognitionResult
    override fun close() {}
}

/**
 * Graceful no-op recognizer used on the `foss` flavor and when ink recognition is disabled.
 */
object NoOpStylusInkRecognizer : StylusInkRecognizer {
    override suspend fun checkAvailability(languageTag: String): StylusInkAvailability =
        StylusInkAvailability.UNSUPPORTED

    override suspend fun recognize(
        strokes: List<StylusStroke>,
        languageTag: String
    ): StylusInkRecognitionResult = StylusInkRecognitionResult.Unsupported
}

/**
 * Pure abstraction for committing recognized handwriting text into the active editor.
 */
interface StylusTextCommitter {
    fun commitText(text: String): Boolean
}

/**
 * Pure abstraction over Android's `InputConnection.performHandwritingGesture` API.
 */
interface HandwritingGestureDispatcher {
    fun performDelete(area: StylusRect): Boolean
    fun performSelect(area: StylusRect): Boolean
    fun performInsert(point: StylusPoint): Boolean
}

/**
 * Pure, JVM-testable geometry classifier for stylus editing gestures:
 * strike-through delete, circle/lasso select, and caret insert.
 */
