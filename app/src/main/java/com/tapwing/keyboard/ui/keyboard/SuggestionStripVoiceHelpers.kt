// SPDX-License-Identifier: GPL-3.0-or-later

package com.tapwing.keyboard.ui.keyboard

import android.view.HapticFeedbackConstants
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Mic
import androidx.compose.material3.Icon
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.PointerId
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import com.tapwing.keyboard.ui.theme.LocalTapwingKeyboardColors
import com.tapwing.keyboard.ui.theme.TapwingMotion
import com.tapwing.keyboard.voice.VoiceUiState
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.collectLatest


internal val VOICE_WAVEFORM_BAR_MULTIPLIERS = floatArrayOf(0.45f, 0.72f, 0.96f, 0.68f, 1.0f, 0.76f, 0.48f)

/**
 * Voice state without the 20 Hz `rmsDb` level. Callers project the voice
 * flow through this function into a `stateIn(..., distinctUntilChanged())`
 * StateFlow, so rms-only emissions never invalidate them (or KeyboardGrid).
 * Only the waveform / glow leaf reads the raw rmsDb.
 */
internal fun structuralVoiceState(state: VoiceUiState): VoiceUiState = state.copy(rmsDb = 0f)

internal const val HOLD_TO_TALK_THRESHOLD_MS = 260L

internal enum class InitialMicPressOutcome {
    QUICK_TAP,
    HOLD_TRIGGERED,
    CANCELLED
}

private suspend fun androidx.compose.ui.input.pointer.AwaitPointerEventScope.awaitInitialPressOutcome(
    pointerId: PointerId,
    buttonSize: IntSize,
    timeoutMs: Long = HOLD_TO_TALK_THRESHOLD_MS
): InitialMicPressOutcome {
    val result = withTimeoutOrNull<InitialMicPressOutcome>(timeoutMs) {
        while (true) {
            val event = awaitPointerEvent(PointerEventPass.Main)
            val change = event.changes.firstOrNull { it.id == pointerId }
                ?: return@withTimeoutOrNull InitialMicPressOutcome.CANCELLED
            if (!change.pressed) {
                return@withTimeoutOrNull if (change.isConsumed) {
                    InitialMicPressOutcome.CANCELLED
                } else {
                    change.consume()
                    InitialMicPressOutcome.QUICK_TAP
                }
            }
            if (change.isConsumed) {
                return@withTimeoutOrNull InitialMicPressOutcome.CANCELLED
            }
            val pos = change.position
            val outOfBounds = pos.x < 0f || pos.y < 0f ||
                pos.x > buttonSize.width.toFloat() || pos.y > buttonSize.height.toFloat()
            if (outOfBounds) {
                return@withTimeoutOrNull InitialMicPressOutcome.CANCELLED
            }
        }
        InitialMicPressOutcome.CANCELLED
    }
    return result ?: InitialMicPressOutcome.HOLD_TRIGGERED
}

private suspend fun androidx.compose.ui.input.pointer.AwaitPointerEventScope.awaitPointerRelease(
    pointerId: PointerId
): Boolean {
    while (true) {
        val event = awaitPointerEvent(PointerEventPass.Main)
        val change = event.changes.firstOrNull { it.id == pointerId } ?: return false
        if (!change.pressed) {
            change.consume()
            return true
        }
    }
}

@Composable
internal fun VoiceMicStripButton(
    contentDescription: String,
    hapticEnabled: Boolean,
    onTap: () -> Unit,
    onHoldStart: () -> Boolean,
    onHoldRelease: () -> Unit,
    visible: Boolean = true,
    isVoiceActive: Boolean = false,
    modifier: Modifier = Modifier
) {
    val kbColors = LocalTapwingKeyboardColors.current
    val view = LocalView.current
    val currentHapticEnabled by rememberUpdatedState(hapticEnabled)
    val currentVoiceActive by rememberUpdatedState(isVoiceActive)
    val currentOnTap by rememberUpdatedState(onTap)
    val currentOnHoldStart by rememberUpdatedState(onHoldStart)
    val currentOnHoldRelease by rememberUpdatedState(onHoldRelease)

    val containerModifier = modifier
        .size(40.dp)
        .clip(CircleShape)
        .then(if (visible) Modifier.background(kbColors.keySurface) else Modifier)
        .testTag("voice_mic_button")
        .pointerInput(Unit) {
            awaitEachGesture {
                val down = awaitFirstDown(requireUnconsumed = false)
                if (currentVoiceActive) return@awaitEachGesture
                val outcome = awaitInitialPressOutcome(
                    pointerId = down.id,
                    buttonSize = size,
                    timeoutMs = HOLD_TO_TALK_THRESHOLD_MS
                )
                when (outcome) {
                    InitialMicPressOutcome.QUICK_TAP -> {
                        view.tapHaptic(currentHapticEnabled)
                        currentOnTap()
                    }
                    InitialMicPressOutcome.CANCELLED -> Unit
                    InitialMicPressOutcome.HOLD_TRIGGERED -> {
                        if (currentHapticEnabled) {
                            view.performHapticFeedback(HapticFeedbackConstants.LONG_PRESS)
                        }
                        val started = currentOnHoldStart()
                        val released = awaitPointerRelease(down.id)
                        if (started) {
                            if (released) {
                                view.confirmHaptic(currentHapticEnabled)
                            }
                            currentOnHoldRelease()
                        }
                    }
                }
            }
        }

    Box(
        modifier = containerModifier,
        contentAlignment = Alignment.Center
    ) {
        if (visible) {
            Box(contentAlignment = Alignment.Center) {
                Icon(
                    imageVector = Icons.Rounded.Mic,
                    contentDescription = contentDescription,
                    tint = kbColors.keyText,
                    modifier = Modifier.size(21.dp)
                )
                // Subtle 4-point sparkle accent beside the mic icon (M3 Expressive voice indicator)
                val sparkleColorState = rememberUpdatedState(kbColors.modifierText)
                Spacer(
                    modifier = Modifier
                        .align(Alignment.TopEnd)
                        .size(9.dp)
                        .drawWithCache {
                            val cx = size.width * 0.62f
                            val cy = size.height * 0.36f
                            val r = size.minDimension * 0.44f
                            val inner = r * 0.32f
                            val star = Path().apply {
                                moveTo(cx, cy - r)
                                lineTo(cx + inner, cy - inner)
                                lineTo(cx + r, cy)
                                lineTo(cx + inner, cy + inner)
                                lineTo(cx, cy + r)
                                lineTo(cx - inner, cy + inner)
                                lineTo(cx - r, cy)
                                lineTo(cx - inner, cy - inner)
                                close()
                            }
                            onDrawBehind {
                                drawPath(path = star, color = sparkleColorState.value.copy(alpha = 0.85f))
                            }
                        }
                )
            }
        }
    }
}

@Composable
internal fun VoiceWaveform(
    rmsDb: Float,
    isListening: Boolean,
    allowAnimation: Boolean
) {
    val latestRmsDb by rememberUpdatedState(rmsDb)
    VoiceWaveform(
        rmsDbProvider = { latestRmsDb },
        isListening = isListening,
        allowAnimation = allowAnimation
    )
}

@Composable
internal fun VoiceWaveform(
    rmsDbProvider: () -> Float,
    isListening: Boolean,
    allowAnimation: Boolean
) {
    val smoothedNormalizedAnim = remember { Animatable(0.08f) }
    val currentAllowAnimation by rememberUpdatedState(allowAnimation)
    LaunchedEffect(rmsDbProvider) {
        snapshotFlow { (rmsDbProvider() / 12f).coerceIn(0.08f, 1f) }
            .collectLatest { target ->
                smoothedNormalizedAnim.animateTo(
                    targetValue = target,
                    animationSpec = TapwingMotion.default(reduceAnimations = !currentAllowAnimation)
                )
            }
    }
    val shimmerState = if (allowAnimation) {
        val transition = rememberInfiniteTransition(label = "voiceWave")
        transition.animateFloat(
            initialValue = 0f,
            targetValue = 1f,
            animationSpec = infiniteRepeatable(
                animation = tween(durationMillis = 900, easing = FastOutSlowInEasing),
                repeatMode = RepeatMode.Reverse
            ),
            label = "wavePulse"
        )
    } else {
        null
    }
    val waveBrush = remember {
        Brush.verticalGradient(
            listOf(Color(0xFF4285F4), Color(0xFF9B72CB), Color(0xFFD96570))
        )
    }

    val barCount = VOICE_WAVEFORM_BAR_MULTIPLIERS.size
    val totalWidthDp = remember { (3f * barCount + 2.5f * (barCount - 1)).dp }

    Spacer(
        modifier = Modifier
            .width(totalWidthDp)
            .height(22.dp)
            .drawWithCache {
                val barWidthPx = 3.dp.toPx()
                val gapPx = 2.5.dp.toPx()
                val cornerPx = 1.5.dp.toPx()
                val cornerRadius = CornerRadius(cornerPx, cornerPx)
                val maxHeightPx = size.height
                onDrawBehind {
                    val shimmer = shimmerState?.value ?: 0.5f
                    val normalized = smoothedNormalizedAnim.value

                    for (idx in VOICE_WAVEFORM_BAR_MULTIPLIERS.indices) {
                        val mult = VOICE_WAVEFORM_BAR_MULTIPLIERS[idx]
                        val phase = if (idx % 2 == 0) shimmer else 1f - shimmer
                        val fraction = if (isListening) {
                            (0.22f + normalized * mult * (0.65f + 0.35f * phase)).coerceIn(0.2f, 1f)
                        } else {
                            (0.28f + 0.42f * phase).coerceIn(0.22f, 0.8f)
                        }
                        val barHeightPx = maxHeightPx * fraction
                        val leftPx = idx * (barWidthPx + gapPx)
                        val topPx = (maxHeightPx - barHeightPx) * 0.5f
                        drawRoundRect(
                            brush = waveBrush,
                            topLeft = Offset(leftPx, topPx),
                            size = Size(barWidthPx, barHeightPx),
                            cornerRadius = cornerRadius
                        )
                    }
                }
            }
    )
}
