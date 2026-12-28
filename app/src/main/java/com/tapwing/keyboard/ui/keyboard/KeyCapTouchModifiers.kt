// SPDX-License-Identifier: GPL-3.0-or-later

package com.tapwing.keyboard.ui.keyboard

import android.view.View
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.runtime.State
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.pointer.PointerId
import androidx.compose.ui.input.pointer.pointerInput
import com.tapwing.keyboard.data.TapwingPrefs
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlin.math.abs

internal fun Modifier.spacebarTouchModifier(
    keyIdentity: String,
    cursorStepXPx: Float,
    cursorStepYPx: Float,
    cursorSlopPx: Float,
    view: View,
    touchCoordinator: BoardTouchCoordinator,
    currentPrefs: State<TapwingPrefs>,
    currentOnCoordinatorActions: State<(List<BoardTouchAction>) -> Unit>,
    currentOnKeySound: State<() -> Unit>,
    currentOnCursorMove: State<(Int, Int) -> Unit>,
    currentOnTrackpadModeChanged: State<(Boolean) -> Unit>,
    currentOnPress: State<(String) -> Unit>,
    onPressedChanged: (Boolean) -> Unit
): Modifier = pointerInput(keyIdentity) {
    awaitEachGesture {
        val down = awaitFirstDown(requireUnconsumed = false)
        val pid: PointerId = down.id
        onPressedChanged(true)
        currentOnCoordinatorActions.value(touchCoordinator.flushPendingRollover(markExternalChord = true))
        RichHapticsPlayer.play(view, RichHapticsEngine.Kind.CONFIRM, currentPrefs.value)
        currentOnKeySound.value()
        val tracker = SpacebarTrackpadTracker(
            horizontalStepPx = cursorStepXPx,
            verticalStepPx = cursorStepYPx,
            activationSlopPx = cursorSlopPx,
            requireHorizontalDominance = true
        )
        var lastX = down.position.x
        var lastY = down.position.y
        var lastTimeMs = down.uptimeMillis
        var announcedCursorMode = false
        var cancelled = false

        // Holding the spacebar never switches language (that only happens in Settings / via
        // the globe key). Sliding left/right moves the cursor; a plain tap inserts a space.
        try {
            while (true) {
                val event = awaitPointerEvent()
                val change = event.changes.firstOrNull { it.id == pid }
                if (change == null) {
                    cancelled = true
                    break
                }
                if (change.isConsumed && !tracker.isQuickHorizontalSwiping) {
                    cancelled = true
                    break
                }
                if (!change.pressed) break
                val dx = change.position.x - lastX
                val dy = change.position.y - lastY
                val dtMs = (change.uptimeMillis - lastTimeMs).coerceAtLeast(1L)
                lastX = change.position.x
                lastY = change.position.y
                lastTimeMs = change.uptimeMillis

                if (!tracker.isQuickHorizontalSwiping && abs(change.position.y - down.position.y) > cursorStepYPx * 2.5f) {
                    cancelled = true
                    break
                }

                val step = tracker.onDragDelta(dx, dy, dtMs = dtMs)
                if (tracker.isQuickHorizontalSwiping && !announcedCursorMode) {
                    announcedCursorMode = true
                    currentOnTrackpadModeChanged.value(true)
                }
                if (step.hasMovement) {
                    currentOnCursorMove.value(step.dx, 0)
                    RichHapticsPlayer.play(view, RichHapticsEngine.Kind.TRACKPAD_TICK, currentPrefs.value)
                }
                if (tracker.isQuickHorizontalSwiping) {
                    change.consume()
                }
            }
            if (!cancelled && !tracker.isQuickHorizontalSwiping) {
                currentOnPress.value(" ")
            }
        } finally {
            if (announcedCursorMode) {
                currentOnTrackpadModeChanged.value(false)
            }
            tracker.reset()
            onPressedChanged(false)
        }
    }
}

internal fun Modifier.backspaceTouchModifier(
    keyIdentity: String,
    scope: CoroutineScope,
    backspaceSwipeStartPx: Float,
    backspaceSwipeWordPx: Float,
    view: View,
    touchCoordinator: BoardTouchCoordinator,
    currentPrefs: State<TapwingPrefs>,
    currentOnCoordinatorActions: State<(List<BoardTouchAction>) -> Unit>,
    currentOnKeySound: State<() -> Unit>,
    currentOnPress: State<(String) -> Unit>,
    currentOnSwipeBackspaceWord: State<() -> Unit>,
    currentOnSwipeBackspaceEnd: State<() -> Unit>,
    currentOnSwipeBackspaceSelectDelta: State<((Int) -> Unit)?>,
    currentOnSwipeBackspaceCommit: State<(() -> Unit)?>,
    currentOnSwipeBackspaceCancel: State<(() -> Unit)?>,
    currentOnHoldBackspaceChar: State<(() -> Boolean)?>,
    onPressedChanged: (Boolean) -> Unit
): Modifier = pointerInput(keyIdentity) {
    awaitEachGesture {
        val down = awaitFirstDown(requireUnconsumed = false)
        val pid: PointerId = down.id
        onPressedChanged(true)
        currentOnCoordinatorActions.value(touchCoordinator.flushPendingRollover(markExternalChord = true))
        RichHapticsPlayer.play(view, RichHapticsEngine.Kind.SOFT, currentPrefs.value)
        currentOnKeySound.value()
        var triggeredRepeatOrSwipe = false
        var isHoldRepeating = false
        var usedWordSwipe = false
        var usedSelectionSwipe = false
        var completedCleanly = false
        val startX = down.position.x
        val startY = down.position.y
        var anchorX = down.position.x
        val holdJob: Job = scope.launch {
            delay(320L)
            triggeredRepeatOrSwipe = true
            isHoldRepeating = true
            var repeats = 0
            while (true) {
                if (repeats >= 15) {
                    usedWordSwipe = true
                    currentOnSwipeBackspaceWord.value()
                } else {
                    val holdHandler = currentOnHoldBackspaceChar.value
                    if (holdHandler != null) {
                        val progressed = holdHandler()
                        if (!progressed) break
                        usedWordSwipe = true
                    } else {
                        currentOnPress.value("")
                    }
                }
                RichHapticsPlayer.play(view, RichHapticsEngine.Kind.TRACKPAD_TICK, currentPrefs.value)
                repeats++
                delay(if (repeats >= 15) 95L else if (repeats > 10) 34L else 55L)
            }
        }
        try {
            while (true) {
                val event = awaitPointerEvent()
                val change = event.changes.firstOrNull { it.id == pid } ?: break
                if (change.isConsumed && !usedWordSwipe && !usedSelectionSwipe) break
                if (!change.pressed) {
                    completedCleanly = true
                    break
                }
                if (currentPrefs.value.swipeBackspaceDeleteWord && !isHoldRepeating) {
                    val selectDeltaCb = currentOnSwipeBackspaceSelectDelta.value
                    if (!usedWordSwipe && !usedSelectionSwipe) {
                        val totalDx = change.position.x - startX
                        val totalDy = change.position.y - startY
                        if (totalDx <= -backspaceSwipeStartPx && abs(totalDx) >= abs(totalDy) * 1.4f) {
                            holdJob.cancel()
                            triggeredRepeatOrSwipe = true
                            anchorX = change.position.x
                            RichHapticsPlayer.play(view, RichHapticsEngine.Kind.TRACKPAD_TICK, currentPrefs.value)
                            if (selectDeltaCb != null) {
                                usedSelectionSwipe = true
                                selectDeltaCb(-1)
                            } else {
                                usedWordSwipe = true
                                currentOnSwipeBackspaceWord.value()
                            }
                            change.consume()
                        }
                    } else if (usedSelectionSwipe && selectDeltaCb != null) {
                        val dx = change.position.x - anchorX
                        if (dx <= -backspaceSwipeWordPx) {
                            anchorX = change.position.x
                            RichHapticsPlayer.play(view, RichHapticsEngine.Kind.TRACKPAD_TICK, currentPrefs.value)
                            selectDeltaCb(-1)
                            change.consume()
                        } else if (dx >= backspaceSwipeWordPx) {
                            anchorX = change.position.x
                            RichHapticsPlayer.play(view, RichHapticsEngine.Kind.TRACKPAD_TICK, currentPrefs.value)
                            selectDeltaCb(+1)
                            change.consume()
                        }
                    } else if (usedWordSwipe) {
                        val dx = change.position.x - anchorX
                        if (dx <= -backspaceSwipeWordPx) {
                            anchorX = change.position.x
                            RichHapticsPlayer.play(view, RichHapticsEngine.Kind.TRACKPAD_TICK, currentPrefs.value)
                            currentOnSwipeBackspaceWord.value()
                            change.consume()
                        }
                    }
                }
            }
            if (completedCleanly && !triggeredRepeatOrSwipe) {
                currentOnPress.value("")
            }
        } finally {
            holdJob.cancel()
            if (usedSelectionSwipe) {
                if (completedCleanly) {
                    currentOnSwipeBackspaceCommit.value?.invoke()
                } else {
                    currentOnSwipeBackspaceCancel.value?.invoke()
                }
            } else if (usedWordSwipe) {
                currentOnSwipeBackspaceEnd.value()
            }
            onPressedChanged(false)
        }
    }
}
