// SPDX-License-Identifier: MIT

package com.tapwing.keyboard.ui.keyboard

import android.view.HapticFeedbackConstants
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Business
import androidx.compose.material.icons.rounded.Cake
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Email
import androidx.compose.material.icons.rounded.Language
import androidx.compose.material.icons.rounded.LocationOn
import androidx.compose.material.icons.rounded.Person
import androidx.compose.material.icons.rounded.Phone
import androidx.compose.material.icons.rounded.Tune
import androidx.compose.material3.Icon
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.ripple
import androidx.compose.runtime.Composable
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.tapwing.keyboard.R
import com.tapwing.keyboard.data.QuickBarAction
import com.tapwing.keyboard.data.SmartFillKind
import com.tapwing.keyboard.data.TapwingPrefs
import com.tapwing.keyboard.dictionary.SuggestionChip
import com.tapwing.keyboard.settings.springPressScale
import com.tapwing.keyboard.ui.theme.LocalTapwingKeyboardColors


@Composable
internal fun FlatStripButton(
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    contentDescription: String,
    hapticEnabled: Boolean,
    filled: Boolean = false,
    onClick: () -> Unit
) {
    val kbColors = LocalTapwingKeyboardColors.current
    val view = LocalView.current
    val interactionSource = remember { MutableInteractionSource() }
    Box(
        modifier = Modifier
            .size(38.dp)
            .springPressScale(interactionSource, pressedScale = 0.90f)
            .clip(CircleShape)
            .then(
                if (filled) Modifier.background(kbColors.modifierSurface) else Modifier
            )
            .clickable(
                interactionSource = interactionSource,
                indication = ripple(bounded = true),
                role = Role.Button,
                onClick = {
                    view.tapHaptic(hapticEnabled)
                    onClick()
                }
            ),
        contentAlignment = Alignment.Center
    ) {
        Icon(
            imageVector = icon,
            contentDescription = contentDescription,
            tint = kbColors.keyText,
            modifier = Modifier.size(22.dp)
        )
    }
}

internal fun SmartFillKind.icon() = when (this) {
    SmartFillKind.NAME -> Icons.Rounded.Person
    SmartFillKind.EMAIL -> Icons.Rounded.Email
    SmartFillKind.PHONE -> Icons.Rounded.Phone
    SmartFillKind.ADDRESS -> Icons.Rounded.LocationOn
    SmartFillKind.BIRTHDATE, SmartFillKind.AGE -> Icons.Rounded.Cake
    SmartFillKind.COMPANY -> Icons.Rounded.Business
    SmartFillKind.WEBSITE -> Icons.Rounded.Language
}

/** Suggestion strip cells with subtle vertical dividers, Smart-Fill badges, and long-press forget. */
@OptIn(ExperimentalFoundationApi::class)
@Composable
internal fun SuggestionCells(
    suggestions: List<SuggestionChip>,
    hapticEnabled: Boolean,
    isGerman: Boolean = false,
    autoCorrectActive: Boolean = false,
    onSelect: (SuggestionChip) -> Unit,
    onLongPress: (SuggestionChip) -> Unit = {},
    onForget: (SuggestionChip) -> Unit = {}
) {
    val kbColors = LocalTapwingKeyboardColors.current
    val view = LocalView.current
    var actionTarget by remember(suggestions) { mutableStateOf<SuggestionChip?>(null) }
    var explanationText by remember(suggestions) { mutableStateOf<String?>(null) }

    val activeChip = actionTarget
    if (activeChip != null) {
        val explain = explanationText
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .height(44.dp)
                .padding(horizontal = 4.dp, vertical = 4.dp)
                .horizontalScroll(rememberScrollState()),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            if (explain != null) {
                Text(
                    text = explain,
                    color = kbColors.keyText,
                    fontSize = 12.sp,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.padding(horizontal = 6.dp)
                )
            } else {
                Surface(
                    shape = RoundedCornerShape(16.dp),
                    color = kbColors.stripChipSurface,
                    modifier = Modifier.clickable(role = Role.Button) {
                        view.tapHaptic(hapticEnabled)
                        onLongPress(activeChip)
                        actionTarget = null
                    }
                ) {
                    Text(
                        text = stringResource(R.string.suggestion_action_never),
                        color = kbColors.stripChipText,
                        fontSize = 12.sp,
                        fontWeight = FontWeight.SemiBold,
                        maxLines = 1,
                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp)
                    )
                }
                Surface(
                    shape = RoundedCornerShape(16.dp),
                    color = kbColors.stripChipSurface,
                    modifier = Modifier.clickable(role = Role.Button) {
                        view.tapHaptic(hapticEnabled)
                        onForget(activeChip)
                        actionTarget = null
                    }
                ) {
                    Text(
                        text = stringResource(R.string.suggestion_action_forget),
                        color = kbColors.stripChipText,
                        fontSize = 12.sp,
                        fontWeight = FontWeight.SemiBold,
                        maxLines = 1,
                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp)
                    )
                }
                Surface(
                    shape = RoundedCornerShape(16.dp),
                    color = kbColors.stripChipSurface,
                    modifier = Modifier.clickable(role = Role.Button) {
                        view.tapHaptic(hapticEnabled)
                        explanationText = com.tapwing.keyboard.dictionary.explainSuggestionPlainText(activeChip, isGerman)
                    }
                ) {
                    Text(
                        text = stringResource(R.string.suggestion_action_why),
                        color = kbColors.stripChipText,
                        fontSize = 12.sp,
                        fontWeight = FontWeight.SemiBold,
                        maxLines = 1,
                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp)
                    )
                }
            }
            FlatStripButton(
                icon = Icons.Rounded.Close,
                contentDescription = stringResource(R.string.cd_dismiss_undo),
                hapticEnabled = hapticEnabled,
                onClick = {
                    explanationText = null
                    actionTarget = null
                }
            )
        }
        return
    }

    val slots = remember(suggestions, autoCorrectActive) {
        arrangeSuggestionSlots(suggestions, autoCorrectActive)
    }
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .height(44.dp)
            .padding(vertical = 4.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        slots.forEachIndexed { index, slot ->
            val chip = slot.chip
            if (index > 0) {
                Box(
                    modifier = Modifier
                        .width(1.dp)
                        .height(18.dp)
                        .background(kbColors.keyHintText.copy(alpha = 0.22f))
                )
            }
            val isSpecialPill = chip.isSmartFill || chip.isShortcut || chip.isMath
            val isStrongCandidate = slot.isPrimaryCenter || chip.isCorrection || chip.isGrammarFix || isSpecialPill
            val label = when {
                chip.isShortcut -> "⚡ ${chip.text}"
                chip.isMath -> "🧮 ${chip.text}"
                else -> chip.text
            }
            val fillIcon = chip.smartFillKind?.icon()
            Box(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxHeight()
                    .padding(horizontal = 2.dp)
                    .clip(RoundedCornerShape(if (isSpecialPill) 18.dp else 12.dp))
                    .background(
                        when {
                            chip.isSmartFill -> kbColors.actionSurface.copy(alpha = 0.26f)
                            isSpecialPill -> kbColors.stripChipSurface
                            else -> Color.Transparent
                        }
                    )
                    .combinedClickable(
                        role = Role.Button,
                        onClick = {
                            view.tapHaptic(hapticEnabled)
                            onSelect(chip)
                        },
                        onLongClick = {
                            if (!chip.isSmartFill && !chip.isMath && !chip.isEmoji && !chip.isShortcut) {
                                if (hapticEnabled) view.performHapticFeedback(HapticFeedbackConstants.LONG_PRESS)
                                explanationText = null
                                actionTarget = chip
                            }
                        }
                    ),
                contentAlignment = Alignment.Center
            ) {
                Row(
                    modifier = Modifier.padding(horizontal = 6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    if (fillIcon != null) {
                        Icon(
                            imageVector = fillIcon,
                            contentDescription = null,
                            tint = kbColors.stripChipText.copy(alpha = 0.85f),
                            modifier = Modifier.size(14.dp)
                        )
                    }
                    Text(
                        text = label,
                        color = if (isStrongCandidate) kbColors.keyText else kbColors.stripChipText.copy(alpha = 0.88f),
                        fontSize = if (chip.isSmartFill && label.length > 18) 13.5.sp else 15.sp,
                        fontWeight = if (isStrongCandidate) FontWeight.SemiBold else FontWeight.Normal,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
                if (slot.showAutoCommitIndicator) {
                    Box(
                        modifier = Modifier
                            .align(Alignment.BottomCenter)
                            .padding(bottom = 2.dp)
                            .width(22.dp)
                            .height(2.dp)
                            .clip(RoundedCornerShape(1.dp))
                            .background(kbColors.actionSurface.copy(alpha = 0.88f))
                    )
                }
            }
        }
    }
}

@Composable
internal fun QuickBarRow(
    prefs: TapwingPrefs,
    onQuickAction: (QuickBarAction) -> Unit,
    onLongPressQuickBar: () -> Unit,
    onHaptic: () -> Unit
) {
    val kbColors = LocalTapwingKeyboardColors.current
    val pinned = prefs.quickBarActions
    if (pinned.isEmpty()) {
        Box(
            modifier = Modifier.fillMaxWidth().fillMaxHeight(),
            contentAlignment = Alignment.Center
        ) {
            Surface(
                shape = RoundedCornerShape(18.dp),
                color = kbColors.modifierSurface.copy(alpha = 0.45f),
                modifier = Modifier.clickable(role = Role.Button, onClick = onLongPressQuickBar)
            ) {
                Row(
                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Tune,
                        contentDescription = null,
                        tint = kbColors.modifierText,
                        modifier = Modifier.size(16.dp)
                    )
                    Spacer(Modifier.width(6.dp))
                    Text(
                        text = stringResource(R.string.strip_customize_bar),
                        color = kbColors.modifierText,
                        fontSize = 12.sp,
                        fontWeight = FontWeight.Medium
                    )
                }
            }
        }
        return
    }
    val rowModifier = if (pinned.size <= 5) {
        Modifier.fillMaxWidth()
    } else {
        Modifier.fillMaxWidth().horizontalScroll(rememberScrollState())
    }
    Row(
        modifier = rowModifier,
        horizontalArrangement = if (pinned.size <= 5) Arrangement.SpaceEvenly else Arrangement.spacedBy(10.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        pinned.forEach { action ->
            QuickIconPill(
                icon = action.icon(),
                contentDescription = action.title(),
                highlighted = action.isHighlighted(prefs),
                onClick = { onQuickAction(action) },
                onLongClick = {
                    onHaptic()
                    onLongPressQuickBar()
                }
            )
        }
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
internal fun QuickIconPill(
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    contentDescription: String,
    highlighted: Boolean,
    onClick: () -> Unit,
    onLongClick: (() -> Unit)? = null
) {
    val kbColors = LocalTapwingKeyboardColors.current
    val interactionSource = remember { MutableInteractionSource() }
    Box(
        modifier = Modifier
            .size(38.dp)
            .springPressScale(interactionSource, pressedScale = 0.94f)
            .clip(CircleShape)
            .background(
                if (highlighted) kbColors.actionSurface.copy(alpha = 0.24f)
                else Color.Transparent
            )
            .semantics {
                if (highlighted) {
                    selected = true
                }
            }
            .combinedClickable(
                interactionSource = interactionSource,
                indication = ripple(bounded = true),
                role = Role.Button,
                onClick = onClick,
                onLongClick = onLongClick
            ),
        contentAlignment = Alignment.Center
    ) {
        Icon(
            imageVector = icon,
            contentDescription = contentDescription,
            tint = if (highlighted) kbColors.actionSurface else kbColors.keyText,
            modifier = Modifier.size(22.dp)
        )
    }
}
