// SPDX-License-Identifier: GPL-3.0-or-later

package com.tapwing.keyboard.ui.keyboard

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.tapwing.keyboard.ui.theme.TapwingKeyboardColors

@Composable
internal fun SpacebarCursorOverlayPill(
    visibleProvider: () -> Boolean,
    dirXProvider: () -> Int,
    kbColors: TapwingKeyboardColors,
    modifier: Modifier = Modifier
) {
    AnimatedVisibility(
        visible = visibleProvider(),
        enter = fadeIn(tween(100)) + scaleIn(
            initialScale = 0.92f,
            animationSpec = spring(dampingRatio = 0.74f, stiffness = 700f)
        ),
        exit = fadeOut(tween(90)),
        modifier = modifier
    ) {
        val dirX = dirXProvider()
        Surface(
            shape = CircleShape,
            color = kbColors.cardAltSurface.copy(alpha = 0.96f),
            shadowElevation = 8.dp
        ) {
            Row(
                modifier = Modifier.padding(horizontal = 18.dp, vertical = 9.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Text(
                    text = "←",
                    color = if (dirX < 0) kbColors.actionSurface else kbColors.keyHintText,
                    fontSize = if (dirX < 0) 16.sp else 14.sp,
                    fontWeight = if (dirX < 0) FontWeight.Bold else FontWeight.Medium
                )
                Text(
                    text = "Cursor",
                    color = kbColors.keyText,
                    fontSize = 13.sp,
                    fontWeight = FontWeight.Medium
                )
                Text(
                    text = "→",
                    color = if (dirX > 0) kbColors.actionSurface else kbColors.keyHintText,
                    fontSize = if (dirX > 0) 16.sp else 14.sp,
                    fontWeight = if (dirX > 0) FontWeight.Bold else FontWeight.Medium
                )
            }
        }
    }
}

internal fun keyboardRowIdentity(rowIndex: Int, totalRows: Int): String =
    "ROW_FROM_BOTTOM_${totalRows - 1 - rowIndex}"

internal fun keyboardKeyIdentity(
    effectiveLayoutPage: KeyboardLayoutPage,
    rowIndex: Int,
    totalRows: Int,
    halfIdx: Int,
    keyIdx: Int,
    keySpec: KeySpec
): String = if (keySpec.type == KeyActionType.SYMBOLS_TOGGLE) {
    "KEY_SYMBOLS_TOGGLE_${totalRows - 1 - rowIndex}_${halfIdx}_${keyIdx}"
} else {
    "${effectiveLayoutPage.name}_${rowIndex}_${halfIdx}_${keyIdx}_${keySpec.type.name}_${keySpec.label}"
}
