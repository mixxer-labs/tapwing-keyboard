// SPDX-License-Identifier: MIT

package com.tapwing.keyboard.ui.keyboard

import androidx.compose.material3.ripple
import androidx.compose.material.icons.rounded.KeyboardArrowDown
import androidx.compose.material.icons.rounded.Language
import androidx.compose.foundation.interaction.MutableInteractionSource
import android.view.HapticFeedbackConstants
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.OpenWith
import androidx.compose.material.icons.rounded.Remove
import androidx.compose.material.icons.rounded.VerticalAlignBottom
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.res.stringResource
import com.tapwing.keyboard.R
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.window.layout.FoldingFeature
import androidx.window.layout.WindowLayoutInfo
import com.tapwing.keyboard.ui.theme.LocalTapwingKeyboardColors
import kotlinx.coroutines.flow.map

@Composable
internal fun FloatingDragHandleBar(
    widthPercent: Int,
    hapticFeedback: Boolean,
    screenWidthDp: Float,
    screenHeightDp: Float,
    keyboardHeightDp: Float,
    currentOffsetXDpProvider: () -> Float,
    currentOffsetYDpProvider: () -> Float,
    maxOffsetXDp: Float,
    maxOffsetYDp: Float,
    onDragPreview: (Float, Float) -> Unit,
    onDragCommit: (Float, Float) -> Unit,
    onAdjustWidth: (Int) -> Unit,
    onDock: () -> Unit
) {
    val kbColors = LocalTapwingKeyboardColors.current
    val view = LocalView.current
    val density = LocalDensity.current
    val latestScreenW by rememberUpdatedState(screenWidthDp)
    val latestScreenH by rememberUpdatedState(screenHeightDp)
    val latestKbH by rememberUpdatedState(keyboardHeightDp)
    val latestWidthPercent by rememberUpdatedState(widthPercent)
    val latestOffsetXProvider by rememberUpdatedState(currentOffsetXDpProvider)
    val latestOffsetYProvider by rememberUpdatedState(currentOffsetYDpProvider)
    val latestMaxOffsetX by rememberUpdatedState(maxOffsetXDp)
    val latestMaxOffsetY by rememberUpdatedState(maxOffsetYDp)
    val latestOnPreview by rememberUpdatedState(onDragPreview)
    val latestOnCommit by rememberUpdatedState(onDragCommit)
    val latestDensity by rememberUpdatedState(density)

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .height(FLOATING_HANDLE_HEIGHT_DP.dp)
            .padding(horizontal = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(4.dp)
    ) {
        Box(
            modifier = Modifier
                .size(26.dp)
                .clip(CircleShape)
                .clickable(enabled = widthPercent > FLOATING_WIDTH_MIN_PERCENT) {
                    if (hapticFeedback) view.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK)
                    onAdjustWidth(-FLOATING_WIDTH_STEP_PERCENT)
                },
            contentAlignment = Alignment.Center
        ) {
            Icon(
                imageVector = Icons.Rounded.Remove,
                contentDescription = "Narrower",
                tint = if (widthPercent > FLOATING_WIDTH_MIN_PERCENT) {
                    kbColors.keyHintText
                } else {
                    kbColors.keyHintText.copy(alpha = 0.35f)
                },
                modifier = Modifier.size(16.dp)
            )
        }

        Box(
            modifier = Modifier
                .weight(1f)
                .height(FLOATING_HANDLE_HEIGHT_DP.dp)
                .pointerInput(Unit) {
                    var dragX = 0f
                    var dragY = 0f
                    detectDragGestures(
                        onDragStart = {
                            dragX = latestOffsetXProvider().coerceIn(-latestMaxOffsetX, latestMaxOffsetX)
                            dragY = latestOffsetYProvider().coerceIn(0f, latestMaxOffsetY)
                        },
                        onDragEnd = {
                            latestOnCommit(dragX, dragY)
                        },
                        onDragCancel = {
                            latestOnCommit(dragX, dragY)
                        },
                        onDrag = { change, dragAmount ->
                            change.consume()
                            val pxToDp = latestDensity.density.coerceAtLeast(0.5f)
                            val bounds = applyFloatingDragDelta(
                                currentOffsetXDp = dragX,
                                currentOffsetYDp = dragY,
                                dragDeltaXDp = dragAmount.x / pxToDp,
                                dragDeltaYDp = dragAmount.y / pxToDp,
                                screenWidthDp = latestScreenW,
                                screenHeightDp = latestScreenH,
                                keyboardHeightDp = latestKbH,
                                widthPercent = latestWidthPercent
                            )
                            dragX = bounds.offsetXDp
                            dragY = bounds.offsetYDp
                            latestOnPreview(dragX, dragY)
                        }
                    )
                },
            contentAlignment = Alignment.Center
        ) {
            Box(
                modifier = Modifier
                    .width(44.dp)
                    .height(4.dp)
                    .clip(CircleShape)
                    .background(kbColors.keyHintText.copy(alpha = 0.55f))
            )
        }

        Box(
            modifier = Modifier
                .size(26.dp)
                .clip(CircleShape)
                .clickable(enabled = widthPercent < FLOATING_WIDTH_MAX_PERCENT) {
                    if (hapticFeedback) view.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK)
                    onAdjustWidth(FLOATING_WIDTH_STEP_PERCENT)
                },
            contentAlignment = Alignment.Center
        ) {
            Icon(
                imageVector = Icons.Rounded.Add,
                contentDescription = "Wider",
                tint = if (widthPercent < FLOATING_WIDTH_MAX_PERCENT) {
                    kbColors.keyHintText
                } else {
                    kbColors.keyHintText.copy(alpha = 0.35f)
                },
                modifier = Modifier.size(16.dp)
            )
        }

        Box(
            modifier = Modifier
                .size(26.dp)
                .clip(CircleShape)
                .clickable {
                    if (hapticFeedback) view.performHapticFeedback(HapticFeedbackConstants.KEYBOARD_TAP)
                    onDock()
                },
            contentAlignment = Alignment.Center
        ) {
            Icon(
                imageVector = Icons.Rounded.VerticalAlignBottom,
                contentDescription = "Dock",
                tint = kbColors.keyHintText,
                modifier = Modifier.size(16.dp)
            )
        }
    }
}

@Composable
internal fun FloatingModeToggleStrip(
    isFloating: Boolean,
    hapticFeedback: Boolean,
    onToggle: () -> Unit
) {
    val kbColors = LocalTapwingKeyboardColors.current
    val view = LocalView.current
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 10.dp, vertical = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.Start
    ) {
        FilterChip(
            selected = isFloating,
            onClick = {
                if (hapticFeedback) view.performHapticFeedback(HapticFeedbackConstants.KEYBOARD_TAP)
                onToggle()
            },
            leadingIcon = {
                Icon(
                    imageVector = Icons.Rounded.OpenWith,
                    contentDescription = null,
                    modifier = Modifier.size(16.dp)
                )
            },
            label = {
                Text(
                    text = stringResource(if (isFloating) R.string.tools_floating_on else R.string.tools_floating),
                    fontSize = 12.sp,
                    fontWeight = FontWeight.Medium,
                    color = if (isFloating) kbColors.actionSurface else kbColors.keyText
                )
            }
        )
    }
}

@Composable
internal fun FloatingResizeControlsStrip(
    isFloating: Boolean,
    widthPercent: Int,
    hapticFeedback: Boolean,
    onToggleFloating: () -> Unit,
    onAdjustWidth: (Int) -> Unit,
    onCenterReset: () -> Unit
) {
    val kbColors = LocalTapwingKeyboardColors.current
    val view = LocalView.current
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 8.dp, vertical = 2.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(6.dp)
    ) {
        FilterChip(
            selected = isFloating,
            onClick = {
                if (hapticFeedback) view.performHapticFeedback(HapticFeedbackConstants.KEYBOARD_TAP)
                onToggleFloating()
            },
            leadingIcon = {
                Icon(
                    imageVector = Icons.Rounded.OpenWith,
                    contentDescription = null,
                    modifier = Modifier.size(16.dp)
                )
            },
            label = {
                Text(
                    text = stringResource(if (isFloating) R.string.tools_floating_on else R.string.tools_floating),
                    fontSize = 12.sp
                )
            }
        )
        if (isFloating) {
            Spacer(modifier = Modifier.weight(1f))
            Surface(
                shape = CircleShape,
                color = kbColors.cardSurface,
                modifier = Modifier
                    .size(28.dp)
                    .clip(CircleShape)
                    .clickable(enabled = widthPercent > FLOATING_WIDTH_MIN_PERCENT) {
                        if (hapticFeedback) view.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK)
                        onAdjustWidth(-FLOATING_WIDTH_STEP_PERCENT)
                    }
            ) {
                Box(contentAlignment = Alignment.Center) {
                    Icon(
                        imageVector = Icons.Rounded.Remove,
                        contentDescription = "Narrower",
                        tint = kbColors.keyText,
                        modifier = Modifier.size(16.dp)
                    )
                }
            }
            Text(
                text = "$widthPercent%",
                fontSize = 12.sp,
                color = kbColors.keyHintText,
                fontWeight = FontWeight.Medium
            )
            Surface(
                shape = CircleShape,
                color = kbColors.cardSurface,
                modifier = Modifier
                    .size(28.dp)
                    .clip(CircleShape)
                    .clickable(enabled = widthPercent < FLOATING_WIDTH_MAX_PERCENT) {
                        if (hapticFeedback) view.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK)
                        onAdjustWidth(FLOATING_WIDTH_STEP_PERCENT)
                    }
            ) {
                Box(contentAlignment = Alignment.Center) {
                    Icon(
                        imageVector = Icons.Rounded.Add,
                        contentDescription = "Wider",
                        tint = kbColors.keyText,
                        modifier = Modifier.size(16.dp)
                    )
                }
            }
            Text(
                text = "Center",
                fontSize = 12.sp,
                color = kbColors.actionSurface,
                fontWeight = FontWeight.Medium,
                modifier = Modifier
                    .clip(CircleShape)
                    .clickable {
                        if (hapticFeedback) view.performHapticFeedback(HapticFeedbackConstants.KEYBOARD_TAP)
                        onCenterReset()
                    }
                    .padding(horizontal = 8.dp, vertical = 4.dp)
            )
        }
    }
}

internal const val KEYBOARD_FOOTER_HEIGHT_DP: Float = 44f

internal fun computeKeyboardFooterTotalHeightDp(
    navBarBottomDp: Float,
    footerRowDp: Float = KEYBOARD_FOOTER_HEIGHT_DP,
    showBottomNavBar: Boolean = true
): Float = navBarBottomDp.coerceAtLeast(0f) + if (showBottomNavBar) footerRowDp else 0f

/**
 * Bottom clearance reserved beneath non-key sub-panels (Emoji, Clipboard, Translate, etc.)
 * so Android's system IME-switcher globe does not overlap panel buttons like `ABC`.
 */
internal fun computeSubPanelFooterSpacerDp(
    showBottomNavBar: Boolean,
    isFloating: Boolean,
    footerRowDp: Float = KEYBOARD_FOOTER_HEIGHT_DP
): Float = if (showBottomNavBar && !isFloating) footerRowDp.coerceAtLeast(0f) else 0f

internal fun extractFoldPosture(layoutInfo: WindowLayoutInfo): FoldPosture {
    val snapshots = layoutInfo.displayFeatures
        .filterIsInstance<FoldingFeature>()
        .map { feature ->
            FoldFeatureSnapshot(
                orientation = when (feature.orientation) {
                    FoldingFeature.Orientation.VERTICAL -> FoldHingeOrientation.VERTICAL
                    else -> FoldHingeOrientation.HORIZONTAL
                },
                state = when (feature.state) {
                    FoldingFeature.State.HALF_OPENED -> FoldHingeState.HALF_OPENED
                    else -> FoldHingeState.FLAT
                },
                isSeparating = feature.isSeparating
            )
        }
    return classifyFoldPosture(snapshots)
}


@Composable
internal fun KeyboardBottomNavBar(
    hapticEnabled: Boolean,
    footerHeight: androidx.compose.ui.unit.Dp,
    onSwitchLanguage: () -> Unit,
    onHideKeyboard: () -> Unit = {}
) {
    val kbColors = LocalTapwingKeyboardColors.current
    val view = LocalView.current
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .height(footerHeight)
            .padding(horizontal = 8.dp)
    ) {
        Box(
            modifier = Modifier
                .align(Alignment.Center)
                .width(56.dp)
                .height(38.dp)
                .clickable(
                    interactionSource = remember { MutableInteractionSource() },
                    indication = ripple(bounded = false, radius = 24.dp),
                    onClick = {
                        if (hapticEnabled) {
                            view.performHapticFeedback(HapticFeedbackConstants.KEYBOARD_TAP)
                        }
                        onSwitchLanguage()
                    }
                ),
            contentAlignment = Alignment.Center
        ) {
            Icon(
                imageVector = Icons.Rounded.Language,
                contentDescription = stringResource(R.string.cd_switch_language),
                tint = kbColors.keyHintText,
                modifier = Modifier.size(21.dp)
            )
        }
        Box(
            modifier = Modifier
                .align(Alignment.CenterEnd)
                .width(56.dp)
                .height(38.dp)
                .clickable(
                    interactionSource = remember { MutableInteractionSource() },
                    indication = ripple(bounded = false, radius = 24.dp),
                    onClick = {
                        if (hapticEnabled) {
                            view.performHapticFeedback(HapticFeedbackConstants.KEYBOARD_TAP)
                        }
                        onHideKeyboard()
                    }
                ),
            contentAlignment = Alignment.Center
        ) {
            Icon(
                imageVector = Icons.Rounded.KeyboardArrowDown,
                contentDescription = stringResource(R.string.cd_hide_keyboard),
                tint = kbColors.keyHintText,
                modifier = Modifier.size(22.dp)
            )
        }
    }
}
