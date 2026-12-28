// SPDX-License-Identifier: GPL-3.0-or-later

package com.tapwing.keyboard.ui.keyboard

import android.view.HapticFeedbackConstants
import androidx.compose.animation.animateColorAsState
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.KeyboardArrowLeft
import androidx.compose.material.icons.automirrored.rounded.KeyboardArrowRight
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Mic
import androidx.compose.material3.Icon
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.ripple
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.tapwing.keyboard.R
import com.tapwing.keyboard.data.QuickBarAction
import com.tapwing.keyboard.data.TapwingPrefs
import com.tapwing.keyboard.settings.springPressScale
import com.tapwing.keyboard.ui.theme.LocalTapwingKeyboardColors
import com.tapwing.keyboard.ui.theme.TapwingMotion

/**
 * Material 3 Expressive Quick-Bar customizer:
 * - Top bar: Primary circular checkmark (`✓`) button, dashed oval drop slots for pinned actions, Mic icon.
 * - Centered helper caption + compact reorder/reset controls when a slot is selected.
 * - Rounded outlined tray housing a 2-column stadium-pill grid of all available actions.
 */
@Composable
fun QuickBarCustomizePanel(
    prefs: TapwingPrefs,
    onUpdateQuickBar: (List<QuickBarAction>) -> Unit,
    onResetQuickBar: () -> Unit,
    onDone: () -> Unit
) {
    val kbColors = LocalTapwingKeyboardColors.current
    val view = LocalView.current
    val density = LocalDensity.current
    val swapStepPx = remember(density) { with(density) { 42.dp.toPx() } }

    val actions = prefs.quickBarActions
    val currentActions by rememberUpdatedState(actions)
    var selectedAction by remember { mutableStateOf<QuickBarAction?>(null) }

    LaunchedEffect(actions) {
        if (selectedAction != null && selectedAction !in actions) {
            selectedAction = actions.firstOrNull()
        }
    }

    val activeSelected = selectedAction?.takeIf { it in actions }
    val selectedIdx = activeSelected?.let { actions.indexOf(it) } ?: -1

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .fillMaxHeight()
            .padding(horizontal = 8.dp, vertical = 4.dp),
        verticalArrangement = Arrangement.spacedBy(6.dp)
    ) {
        // Top bar: primary checkmark button | dashed oval slots | muted mic
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .height(44.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            val doneInteraction = remember { MutableInteractionSource() }
            Surface(
                shape = CircleShape,
                color = kbColors.actionSurface,
                modifier = Modifier
                    .size(38.dp)
                    .springPressScale(doneInteraction, pressedScale = 0.90f)
                    .clip(CircleShape)
                    .clickable(
                        interactionSource = doneInteraction,
                        indication = ripple()
                    ) {
                        if (prefs.hapticFeedback) view.performHapticFeedback(HapticFeedbackConstants.KEYBOARD_TAP)
                        onDone()
                    }
            ) {
                Box(contentAlignment = Alignment.Center) {
                    Icon(
                        imageVector = Icons.Rounded.Check,
                        contentDescription = stringResource(R.string.btn_done),
                        tint = kbColors.actionText,
                        modifier = Modifier.size(20.dp)
                    )
                }
            }

            // 5 dashed oval drop slots across the strip
            val slotCount = QuickBarAction.MAX_PINNED_ACTIONS.coerceAtLeast(4).coerceAtMost(5)
            Row(
                modifier = Modifier.weight(1f),
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                for (slotIdx in 0 until slotCount) {
                    val slotAction = actions.getOrNull(slotIdx)
                    val isSelected = slotAction != null && slotAction == activeSelected
                    DashedSlotPill(
                        modifier = Modifier
                            .weight(1f)
                            .height(34.dp),
                        borderColor = if (isSelected) kbColors.actionSurface else kbColors.keyHintText.copy(alpha = 0.45f),
                        fillColor = when {
                            isSelected -> kbColors.actionSurface.copy(alpha = 0.26f)
                            slotAction != null -> kbColors.cardSurface
                            else -> Color.Transparent
                        },
                        action = slotAction,
                        iconTint = if (isSelected) kbColors.actionSurface else kbColors.keyText,
                        onTap = {
                            if (slotAction != null) {
                                selectedAction = if (isSelected) null else slotAction
                                if (prefs.hapticFeedback) view.performHapticFeedback(HapticFeedbackConstants.KEYBOARD_TAP)
                            }
                        },
                        onDragStep = { deltaDir ->
                            if (slotAction != null) {
                                val list = currentActions
                                val curIdx = list.indexOf(slotAction)
                                val nextIdx = curIdx + deltaDir
                                if (curIdx >= 0 && nextIdx in list.indices) {
                                    onUpdateQuickBar(QuickBarAction.move(list, curIdx, nextIdx))
                                    if (prefs.hapticFeedback) view.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK)
                                }
                            }
                        },
                        swapStepPx = swapStepPx
                    )
                }
            }

            Box(
                modifier = Modifier.size(34.dp),
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    imageVector = Icons.Rounded.Mic,
                    contentDescription = null,
                    tint = kbColors.keyHintText.copy(alpha = 0.55f),
                    modifier = Modifier.size(20.dp)
                )
            }
        }

        // Helper caption or compact reorder toolbar for the selected slot
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .height(28.dp)
                .padding(horizontal = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            if (activeSelected != null && selectedIdx >= 0) {
                Text(
                    text = "${selectedIdx + 1}. ${activeSelected.shortLabel(prefs)}",
                    color = kbColors.keyText,
                    fontSize = 12.sp,
                    fontWeight = FontWeight.Medium,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f)
                )
                Surface(
                    shape = CircleShape,
                    color = kbColors.keySurface,
                    modifier = Modifier
                        .size(26.dp)
                        .clip(CircleShape)
                        .clickable(enabled = selectedIdx > 0) {
                            onUpdateQuickBar(QuickBarAction.move(actions, selectedIdx, selectedIdx - 1))
                            if (prefs.hapticFeedback) view.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK)
                        }
                ) {
                    Box(contentAlignment = Alignment.Center) {
                        Icon(
                            imageVector = Icons.AutoMirrored.Rounded.KeyboardArrowLeft,
                            contentDescription = stringResource(R.string.cd_move_left),
                            tint = if (selectedIdx > 0) kbColors.keyText else kbColors.keyHintText.copy(alpha = 0.35f),
                            modifier = Modifier.size(16.dp)
                        )
                    }
                }
                Surface(
                    shape = CircleShape,
                    color = kbColors.keySurface,
                    modifier = Modifier
                        .size(26.dp)
                        .clip(CircleShape)
                        .clickable(enabled = selectedIdx < actions.lastIndex) {
                            onUpdateQuickBar(QuickBarAction.move(actions, selectedIdx, selectedIdx + 1))
                            if (prefs.hapticFeedback) view.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK)
                        }
                ) {
                    Box(contentAlignment = Alignment.Center) {
                        Icon(
                            imageVector = Icons.AutoMirrored.Rounded.KeyboardArrowRight,
                            contentDescription = stringResource(R.string.cd_move_right),
                            tint = if (selectedIdx < actions.lastIndex) kbColors.keyText else kbColors.keyHintText.copy(alpha = 0.35f),
                            modifier = Modifier.size(16.dp)
                        )
                    }
                }
                Surface(
                    shape = CircleShape,
                    color = kbColors.modifierSurface,
                    modifier = Modifier
                        .size(26.dp)
                        .clip(CircleShape)
                        .clickable {
                            val next = QuickBarAction.remove(actions, activeSelected)
                            selectedAction = null
                            onUpdateQuickBar(next)
                        }
                ) {
                    Box(contentAlignment = Alignment.Center) {
                        Icon(
                            imageVector = Icons.Rounded.Close,
                            contentDescription = stringResource(R.string.cd_remove),
                            tint = kbColors.modifierText,
                            modifier = Modifier.size(15.dp)
                        )
                    }
                }
            } else {
                Text(
                    text = stringResource(R.string.tools_hold_drag_customize),
                    color = kbColors.keyHintText,
                    fontSize = 12.sp,
                    textAlign = TextAlign.Center,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f)
                )
                TextButton(
                    onClick = onResetQuickBar,
                    contentPadding = PaddingValues(horizontal = 8.dp, vertical = 0.dp),
                    modifier = Modifier.height(26.dp)
                ) {
                    Text(
                        text = stringResource(R.string.basics_reset),
                        fontSize = 11.5.sp,
                        color = kbColors.actionSurface
                    )
                }
            }
        }

        // Rounded outlined tray with 2-column stadium-pill actions
        Surface(
            shape = RoundedCornerShape(24.dp),
            color = Color.Transparent,
            border = BorderStroke(1.dp, kbColors.keyHintText.copy(alpha = 0.28f)),
            modifier = Modifier
                .fillMaxWidth()
                .weight(1f)
        ) {
            LazyVerticalGrid(
                columns = GridCells.Fixed(2),
                contentPadding = PaddingValues(10.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                modifier = Modifier.fillMaxSize()
            ) {
                items(QuickBarAction.entries) { action ->
                    val pinnedIdx = actions.indexOf(action)
                    val isPinned = pinnedIdx >= 0
                    val isSelected = action == activeSelected
                    val canAddMore = isPinned || actions.size < QuickBarAction.MAX_PINNED_ACTIONS
                    val interaction = remember { MutableInteractionSource() }
                    val pillBg by animateColorAsState(
                        targetValue = when {
                            isSelected -> kbColors.actionSurface.copy(alpha = 0.28f)
                            isPinned -> kbColors.modifierSurface
                            else -> kbColors.keySurface
                        },
                        animationSpec = TapwingMotion.fastEffects(),
                        label = "customPillBg"
                    )
                    Surface(
                        shape = RoundedCornerShape(percent = 50),
                        color = pillBg,
                        border = if (isPinned) BorderStroke(1.dp, kbColors.actionSurface.copy(alpha = 0.65f)) else null,
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(44.dp)
                            .springPressScale(interaction, pressedScale = 0.96f)
                            .clip(RoundedCornerShape(percent = 50))
                            .clickable(
                                enabled = canAddMore,
                                interactionSource = interaction,
                                indication = ripple()
                            ) {
                                if (prefs.hapticFeedback) view.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK)
                                if (isPinned) {
                                    if (isSelected) {
                                        onUpdateQuickBar(QuickBarAction.remove(actions, action))
                                        selectedAction = null
                                    } else {
                                        selectedAction = action
                                    }
                                } else {
                                    onUpdateQuickBar(QuickBarAction.add(actions, action))
                                    selectedAction = action
                                }
                            }
                    ) {
                        Row(
                            modifier = Modifier
                                .fillMaxSize()
                                .padding(horizontal = 12.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Icon(
                                imageVector = action.icon(),
                                contentDescription = null,
                                tint = if (isPinned) kbColors.actionSurface else kbColors.keyText,
                                modifier = Modifier.size(18.dp)
                            )
                            Text(
                                text = action.shortLabel(prefs),
                                color = if (canAddMore) kbColors.keyText else kbColors.keyHintText.copy(alpha = 0.5f),
                                fontSize = 12.5.sp,
                                fontWeight = FontWeight.Medium,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.weight(1f)
                            )
                            if (isPinned) {
                                Text(
                                    text = "${pinnedIdx + 1}",
                                    color = kbColors.actionSurface,
                                    fontSize = 11.sp,
                                    fontWeight = FontWeight.Bold
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun DashedSlotPill(
    modifier: Modifier,
    borderColor: Color,
    fillColor: Color,
    action: QuickBarAction?,
    iconTint: Color,
    onTap: () -> Unit,
    onDragStep: (Int) -> Unit,
    swapStepPx: Float
) {
    val currentOnDragStep by rememberUpdatedState(onDragStep)
    Box(
        modifier = modifier
            .clip(RoundedCornerShape(percent = 50))
            .background(fillColor)
            .clickable(enabled = action != null, onClick = onTap)
            .pointerInput(action, swapStepPx) {
                if (action == null) return@pointerInput
                var dragAccum = 0f
                detectHorizontalDragGestures(
                    onDragStart = { dragAccum = 0f },
                    onHorizontalDrag = { _, dragAmount ->
                        dragAccum += dragAmount
                        if (dragAccum >= swapStepPx) {
                            currentOnDragStep(1)
                            dragAccum -= swapStepPx
                        } else if (dragAccum <= -swapStepPx) {
                            currentOnDragStep(-1)
                            dragAccum += swapStepPx
                        }
                    }
                )
            },
        contentAlignment = Alignment.Center
    ) {
        Canvas(modifier = Modifier.fillMaxSize()) {
            val strokePx = 1.25.dp.toPx()
            val inset = strokePx / 2f
            val corner = size.height / 2f
            drawRoundRect(
                color = borderColor,
                topLeft = Offset(inset, inset),
                size = Size(size.width - strokePx, size.height - strokePx),
                cornerRadius = CornerRadius(corner, corner),
                style = Stroke(
                    width = strokePx,
                    pathEffect = PathEffect.dashPathEffect(floatArrayOf(10f, 8f), 0f)
                )
            )
        }
        if (action != null) {
            Icon(
                imageVector = action.icon(),
                contentDescription = action.title(),
                tint = iconTint,
                modifier = Modifier.size(18.dp)
            )
        }
    }
}
