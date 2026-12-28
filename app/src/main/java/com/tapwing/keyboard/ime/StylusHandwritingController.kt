// SPDX-License-Identifier: GPL-3.0-or-later

package com.tapwing.keyboard.ime

import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Path
import android.graphics.PointF
import android.graphics.RectF
import android.os.Build
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import android.view.Window
import android.view.inputmethod.DeleteGesture
import android.view.inputmethod.HandwritingGesture
import android.view.inputmethod.InputConnection
import android.view.inputmethod.InsertGesture
import android.view.inputmethod.SelectGesture
import androidx.annotation.RequiresApi
import com.tapwing.keyboard.util.runCatchingCancellable
import java.io.Closeable

class StylusHandwritingController(
    private val config: StylusGestureConfig = StylusGestureConfig(),
    private val inkRecognizer: StylusInkRecognizer = MlKitDigitalInkRecognizer.create(),
    private val defaultLanguageTag: String = DEFAULT_INK_LANGUAGE_TAG
) : Closeable {
    private val activePoints = ArrayList<StylusPoint>(INITIAL_STROKE_CAPACITY)
    private val sessionStrokes = ArrayList<StylusStroke>()
    private var inkOverlay: StylusInkOverlayView? = null

    var isSessionActive: Boolean = false
        private set

    var lastRecognizedGesture: StylusGesture = StylusGesture.None
        private set

    var lastDispatchResult: StylusGestureResult = StylusGestureResult.NO_GESTURE
        private set

    var lastInkRecognitionResult: StylusInkRecognitionResult = StylusInkRecognitionResult.Empty
        private set

    fun startSession() {
        isSessionActive = true
        activePoints.clear()
        sessionStrokes.clear()
        lastRecognizedGesture = StylusGesture.None
        lastDispatchResult = StylusGestureResult.NO_GESTURE
        lastInkRecognitionResult = StylusInkRecognitionResult.Empty
        inkOverlay?.clear()
    }

    fun finishSession() {
        isSessionActive = false
        activePoints.clear()
        sessionStrokes.clear()
        detachOverlay()
    }

    override fun close() {
        finishSession()
        inkRecognizer.close()
    }

    fun activeStrokePoints(): List<StylusPoint> = activePoints.toList()

    fun pendingInkStrokes(): List<StylusStroke> = sessionStrokes.toList()

    /**
     * Checks local ink-model availability without triggering any download or warmup.
     */
    suspend fun checkInkAvailability(
        languageTag: String = defaultLanguageTag
    ): StylusInkAvailability = runCatchingCancellable {
        inkRecognizer.checkAvailability(languageTag)
    }.getOrDefault(StylusInkAvailability.FAILED)

    /**
     * Recognizes the non-gesture strokes buffered in this session using the configured
     * local [inkRecognizer] and commits recognized text through [committer] when present.
     */
    suspend fun recognizePendingInk(
        languageTag: String = defaultLanguageTag,
        committer: StylusTextCommitter? = null
    ): StylusInkRecognitionResult {
        if (sessionStrokes.isEmpty()) {
            lastInkRecognitionResult = StylusInkRecognitionResult.Empty
            return StylusInkRecognitionResult.Empty
        }
        val snapshot = sessionStrokes.toList()
        sessionStrokes.clear()
        val result = runCatchingCancellable {
            inkRecognizer.recognize(snapshot, languageTag)
        }.getOrElse { error ->
            StylusInkRecognitionResult.Error(
                error.message?.takeIf { it.isNotBlank() } ?: error::class.simpleName.orEmpty()
            )
        }
        lastInkRecognitionResult = result
        if (result is StylusInkRecognitionResult.Recognized && result.text.isNotBlank()) {
            committer?.commitText(result.text)
        }
        return result
    }

    /**
     * Convenience overload that commits recognized handwriting text directly into an
     * Android [InputConnection] when available.
     */
    suspend fun recognizePendingInk(
        inputConnection: InputConnection?,
        languageTag: String = defaultLanguageTag
    ): StylusInkRecognitionResult = recognizePendingInk(
        languageTag = languageTag,
        committer = inputConnection?.let(::InputConnectionTextCommitter)
    )

    fun onPointerEvent(
        action: StylusMotionAction,
        point: StylusPoint,
        dispatcher: HandwritingGestureDispatcher? = null
    ): StylusGesture {
        if (!isSessionActive) return StylusGesture.None
        return when (action) {
            StylusMotionAction.DOWN -> {
                activePoints.clear()
                activePoints.add(point)
                StylusGesture.None
            }
            StylusMotionAction.MOVE -> {
                if (activePoints.size < MAX_STROKE_POINTS) {
                    activePoints.add(point)
                }
                StylusGesture.None
            }
            StylusMotionAction.UP -> {
                if (activePoints.size < MAX_STROKE_POINTS) {
                    activePoints.add(point)
                }
                val stroke = StylusStroke(activePoints.toList())
                val gesture = StylusGestureRecognizer.classify(stroke, config)
                lastRecognizedGesture = gesture
                lastDispatchResult = when {
                    gesture is StylusGesture.None -> {
                        if (!stroke.isEmpty && sessionStrokes.size < MAX_SESSION_STROKES) {
                            sessionStrokes.add(stroke)
                        }
                        StylusGestureResult.NO_GESTURE
                    }
                    dispatcher == null -> StylusGestureResult.NO_CONNECTION
                    else -> dispatchGesture(gesture, dispatcher)
                }
                activePoints.clear()
                gesture
            }
            StylusMotionAction.CANCEL -> {
                activePoints.clear()
                lastRecognizedGesture = StylusGesture.None
                lastDispatchResult = StylusGestureResult.NO_GESTURE
                StylusGesture.None
            }
        }
    }

    fun dispatchGesture(
        gesture: StylusGesture,
        dispatcher: HandwritingGestureDispatcher
    ): StylusGestureResult = when (gesture) {
        is StylusGesture.Delete -> {
            if (dispatcher.performDelete(gesture.area)) StylusGestureResult.DISPATCHED
            else StylusGestureResult.REJECTED
        }
        is StylusGesture.Select -> {
            if (dispatcher.performSelect(gesture.area)) StylusGestureResult.DISPATCHED
            else StylusGestureResult.REJECTED
        }
        is StylusGesture.Insert -> {
            if (dispatcher.performInsert(gesture.insertionPoint)) StylusGestureResult.DISPATCHED
            else StylusGestureResult.REJECTED
        }
        StylusGesture.None -> StylusGestureResult.NO_GESTURE
    }

    fun attachOverlay(context: Context, window: Window?) {
        if (window == null) return
        val existing = inkOverlay
        if (existing != null) {
            existing.clear()
            return
        }
        val view = StylusInkOverlayView(context)
        val params = ViewGroup.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT,
            ViewGroup.LayoutParams.MATCH_PARENT
        )
        val attached = runCatching {
            window.setContentView(view, params)
        }.isSuccess
        if (attached) {
            inkOverlay = view
        }
    }

    fun detachOverlay() {
        inkOverlay?.clear()
        inkOverlay = null
    }

    /**
     * Handles an Android stylus handwriting [MotionEvent].
     * Returns `true` when the stroke ended (`ACTION_UP` or `ACTION_CANCEL`) so
     * the hosting `InputMethodService` can finish the handwriting session.
     */
    fun onMotionEvent(event: MotionEvent, inputConnection: InputConnection?): Boolean {
        if (!isSessionActive) return false
        val offsetX = event.rawX - event.x
        val offsetY = event.rawY - event.y

        return when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                inkOverlay?.moveTo(event.x, event.y)
                onPointerEvent(
                    StylusMotionAction.DOWN,
                    StylusPoint(event.rawX, event.rawY, event.eventTime, event.pressure)
                )
                false
            }
            MotionEvent.ACTION_MOVE -> {
                val historySize = event.historySize
                for (i in 0 until historySize) {
                    val hx = event.getHistoricalX(i)
                    val hy = event.getHistoricalY(i)
                    inkOverlay?.lineTo(hx, hy)
                    onPointerEvent(
                        StylusMotionAction.MOVE,
                        StylusPoint(
                            x = hx + offsetX,
                            y = hy + offsetY,
                            eventTimeMs = event.getHistoricalEventTime(i),
                            pressure = event.getHistoricalPressure(i)
                        )
                    )
                }
                inkOverlay?.lineTo(event.x, event.y)
                onPointerEvent(
                    StylusMotionAction.MOVE,
                    StylusPoint(event.rawX, event.rawY, event.eventTime, event.pressure)
                )
                false
            }
            MotionEvent.ACTION_UP -> {
                inkOverlay?.lineTo(event.x, event.y)
                val dispatcher = createDispatcher(inputConnection)
                val gesture = onPointerEvent(
                    StylusMotionAction.UP,
                    StylusPoint(event.rawX, event.rawY, event.eventTime, event.pressure),
                    dispatcher = dispatcher
                )
                if (gesture !is StylusGesture.None && dispatcher == null && inputConnection != null) {
                    lastDispatchResult = StylusGestureResult.UNSUPPORTED_API
                }
                inkOverlay?.clear()
                true
            }
            MotionEvent.ACTION_CANCEL -> {
                onPointerEvent(
                    StylusMotionAction.CANCEL,
                    StylusPoint(event.rawX, event.rawY, event.eventTime, event.pressure)
                )
                inkOverlay?.clear()
                true
            }
            else -> false
        }
    }

    private fun createDispatcher(inputConnection: InputConnection?): HandwritingGestureDispatcher? {
        if (inputConnection == null) return null
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
            Api34HandwritingGestureDispatcher(inputConnection)
        } else {
            null
        }
    }

    companion object {
        const val DEFAULT_INK_LANGUAGE_TAG = "en-US"
        private const val INITIAL_STROKE_CAPACITY = 64
        private const val MAX_STROKE_POINTS = 4096
        private const val MAX_SESSION_STROKES = 64
    }
}

private class InputConnectionTextCommitter(
    private val inputConnection: InputConnection
) : StylusTextCommitter {
    override fun commitText(text: String): Boolean = runCatching {
        inputConnection.commitText(text, 1)
    }.getOrDefault(false)
}

@RequiresApi(Build.VERSION_CODES.UPSIDE_DOWN_CAKE)
internal class Api34HandwritingGestureDispatcher(
    private val inputConnection: InputConnection
) : HandwritingGestureDispatcher {

    override fun performDelete(area: StylusRect): Boolean = runCatching {
        val gesture = DeleteGesture.Builder()
            .setGranularity(HandwritingGesture.GRANULARITY_WORD)
            .setDeletionArea(RectF(area.left, area.top, area.right, area.bottom))
            .build()
        inputConnection.performHandwritingGesture(gesture, null, null)
    }.isSuccess

    override fun performSelect(area: StylusRect): Boolean = runCatching {
        val gesture = SelectGesture.Builder()
            .setGranularity(HandwritingGesture.GRANULARITY_WORD)
            .setSelectionArea(RectF(area.left, area.top, area.right, area.bottom))
            .build()
        inputConnection.performHandwritingGesture(gesture, null, null)
    }.isSuccess

    override fun performInsert(point: StylusPoint): Boolean = runCatching {
        val gesture = InsertGesture.Builder()
            .setInsertionPoint(PointF(point.x, point.y))
            .setTextToInsert(" ")
            .build()
        inputConnection.performHandwritingGesture(gesture, null, null)
    }.isSuccess
}

/**
 * Lightweight, low-latency ink overlay rendered inside `InputMethodService.getStylusHandwritingWindow()`.
 */
private class StylusInkOverlayView(context: Context) : View(context) {
    private val inkPath = Path()
    private val inkPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeCap = Paint.Cap.ROUND
        strokeJoin = Paint.Join.ROUND
        strokeWidth = INK_STROKE_WIDTH_DP * context.resources.displayMetrics.density.coerceAtLeast(1f)
        color = INK_COLOR
    }

    fun moveTo(x: Float, y: Float) {
        inkPath.reset()
        inkPath.moveTo(x, y)
        invalidate()
    }

    fun lineTo(x: Float, y: Float) {
        inkPath.lineTo(x, y)
        invalidate()
    }

    fun clear() {
        if (!inkPath.isEmpty) {
            inkPath.reset()
            invalidate()
        }
    }

    override fun onDraw(canvas: Canvas) {
        if (!inkPath.isEmpty) {
            canvas.drawPath(inkPath, inkPaint)
        }
    }

    companion object {
        private const val INK_STROKE_WIDTH_DP = 2.5f
        private const val INK_COLOR = 0xCC3B82F6.toInt()
    }
}
