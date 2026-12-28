// SPDX-License-Identifier: GPL-3.0-or-later

package com.tapwing.keyboard.settings

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.animateContentSize
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.composed
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.tapwing.keyboard.ui.theme.LocalTapwingIsDark
import com.tapwing.keyboard.ui.theme.TapwingMotion
import com.tapwing.keyboard.ui.theme.pixelCanvasColor
import com.tapwing.keyboard.ui.theme.pixelCardColor

/**
 * Applies a silky Material 3 Expressive spring scale feedback on press.
 */
fun Modifier.springPressScale(
    interactionSource: MutableInteractionSource,
    enabled: Boolean = true,
    pressedScale: Float = 0.982f
): Modifier = composed {
    val pressed by interactionSource.collectIsPressedAsState()
    val scale by animateFloatAsState(
        targetValue = if (enabled && pressed) pressedScale else 1f,
        animationSpec = TapwingMotion.fastSpatial(),
        label = "springPressScale"
    )
    graphicsLayer {
        scaleX = scale
        scaleY = scale
    }
}

/**
 * Material 3 Expressive segmented list item shape (Android 16 / Pixel Settings).
 * Outer corners use a generous 24dp radius while adjacent inner corners use 4dp so
 * grouped items read as a cohesive Pixel-style cluster with crisp tonal separation.
 */
fun expressiveItemShape(index: Int, count: Int): RoundedCornerShape {
    val outer = 24.dp
    val inner = 4.dp
    return when {
        count <= 1 -> RoundedCornerShape(outer)
        index == 0 -> RoundedCornerShape(topStart = outer, topEnd = outer, bottomStart = inner, bottomEnd = inner)
        index == count - 1 -> RoundedCornerShape(topStart = inner, topEnd = inner, bottomStart = outer, bottomEnd = outer)
        else -> RoundedCornerShape(inner)
    }
}

/**
 * Material 3 Expressive toggle switch (Pixel / Android 16 style):
 * pill track, press-expanding spring thumb, and smoothly animated checkmark icon.
 */
@Composable
fun AppleSwitch(
    checked: Boolean,
    pressed: Boolean = false
) {
    val scheme = MaterialTheme.colorScheme
    val effectsSpec = TapwingMotion.fastEffects<Color>()
    val spatialDpSpec = TapwingMotion.fastSpatial<Dp>()
    val spatialFloatSpec = TapwingMotion.fastSpatial<Float>()

    val isDark = LocalTapwingIsDark.current
    val trackColor by animateColorAsState(
        // Pixel-style: off track stays transparent in dark mode (outline only).
        targetValue = if (checked) scheme.primary else if (isDark) Color.Transparent else scheme.surfaceContainerHighest,
        animationSpec = effectsSpec,
        label = "m3eSwitchTrack"
    )
    val borderColor by animateColorAsState(
        targetValue = if (checked) scheme.primary else scheme.outline,
        animationSpec = effectsSpec,
        label = "m3eSwitchBorder"
    )
    val thumbColor by animateColorAsState(
        targetValue = if (checked) scheme.onPrimary else scheme.outline,
        animationSpec = effectsSpec,
        label = "m3eSwitchThumbColor"
    )
    val thumbSize by animateDpAsState(
        targetValue = when {
            pressed -> 28.dp
            checked -> 24.dp
            else -> 16.dp
        },
        animationSpec = spatialDpSpec,
        label = "m3eSwitchThumbSize"
    )
    val thumbOffset by animateDpAsState(
        targetValue = when {
            pressed && checked -> 22.dp
            pressed -> 2.dp
            checked -> 24.dp
            else -> 7.dp
        },
        animationSpec = spatialDpSpec,
        label = "m3eSwitchThumbOffset"
    )
    val checkProgress by animateFloatAsState(
        targetValue = if (checked) 1f else 0f,
        animationSpec = spatialFloatSpec,
        label = "m3eSwitchCheck"
    )

    Box(
        modifier = Modifier
            .width(52.dp)
            .height(32.dp)
            .clip(CircleShape)
            .background(trackColor)
            .border(width = if (checked) 0.dp else 1.5.dp, color = borderColor, shape = CircleShape),
        contentAlignment = Alignment.CenterStart
    ) {
        Box(
            modifier = Modifier
                .offset(x = thumbOffset)
                .size(thumbSize)
                .clip(CircleShape)
                .background(thumbColor),
            contentAlignment = Alignment.Center
        ) {
            if (checkProgress > 0.05f) {
                Icon(
                    imageVector = Icons.Rounded.Check,
                    contentDescription = null,
                    // White check on the dark thumb in dark mode (Pixel-style);
                    // primary blue on the white thumb in light mode.
                    tint = if (isDark) Color(0xFFF2F4FC) else scheme.primary,
                    modifier = Modifier
                        .size(16.dp)
                        .graphicsLayer {
                            val clamped = checkProgress.coerceIn(0f, 1.25f)
                            scaleX = clamped
                            scaleY = clamped
                            alpha = checkProgress.coerceIn(0f, 1f)
                        }
                )
            }
            if (checkProgress < 0.95f) {
                Icon(
                    imageVector = Icons.Rounded.Close,
                    contentDescription = null,
                    tint = if (isDark) Color(0xFF23262F) else Color(0xFFF8F9FC),
                    modifier = Modifier
                        .size(14.dp)
                        .graphicsLayer {
                            val p = (1f - checkProgress).coerceIn(0f, 1.25f)
                            scaleX = p
                            scaleY = p
                            alpha = (1f - checkProgress).coerceIn(0f, 1f)
                        }
                )
            }
        }
    }
}

/**
 * Tapwing's signature circular tonal icon medallion:
 * inspired by Pixel Android 16 Settings' soft circular icons while keeping Tapwing's crisp brand feel.
 */
@Composable
fun AppleIconBadge(
    icon: ImageVector,
    tintColor: Color
) {
    Box(
        modifier = Modifier
            .size(40.dp)
            .clip(CircleShape)
            .background(tintColor.copy(alpha = 0.14f)),
        contentAlignment = Alignment.Center
    ) {
        Icon(
            imageVector = icon,
            contentDescription = null,
            tint = tintColor,
            modifier = Modifier.size(21.dp)
        )
    }
}

/**
 * Pixel / Gboard Material 3 section header: sentence-case, tinted with primary accent.
 */
@Composable
fun AppleSectionHeader(
    text: String,
    trailingActionText: String? = null,
    onTrailingAction: (() -> Unit)? = null
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(start = 16.dp, end = 12.dp, bottom = 8.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(
            text = text,
            color = MaterialTheme.colorScheme.primary,
            style = MaterialTheme.typography.labelLarge,
            fontWeight = FontWeight.SemiBold,
            modifier = Modifier.weight(1f)
        )
        if (trailingActionText != null && onTrailingAction != null) {
            Text(
                text = trailingActionText,
                color = MaterialTheme.colorScheme.primary,
                style = MaterialTheme.typography.labelLarge,
                fontWeight = FontWeight.SemiBold,
                modifier = Modifier
                    .clip(CircleShape)
                    .clickable(onClick = onTrailingAction)
                    .padding(horizontal = 10.dp, vertical = 4.dp)
            )
        }
    }
}

@Composable
fun AppleSectionFooter(text: String) {
    Text(
        text = text,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        style = MaterialTheme.typography.bodySmall,
        lineHeight = 17.sp,
        modifier = Modifier.padding(start = 16.dp, end = 16.dp, top = 8.dp)
    )
}

/**
 * Material 3 Expressive rounded container surface for grouped settings controls.
 * Uses pure Pixel tonal separation instead of heavy outlines.
 */
@Composable
fun AppleGroupedSurface(
    @Suppress("UNUSED_PARAMETER") appleMode: Boolean = true,
    content: @Composable ColumnScope.() -> Unit
) {
    Surface(
        shape = RoundedCornerShape(24.dp),
        color = pixelCardColor(),
        tonalElevation = 0.dp,
        shadowElevation = 0.dp,
        modifier = Modifier
            .fillMaxWidth()
            .animateContentSize(
                animationSpec = TapwingMotion.defaultSpatial()
            )
    ) {
        Column(content = content)
    }
}

/**
 * Material 3 Expressive segmented-list gap (Android 16 / Pixel Settings):
 * cuts cleanly across grouped cards using the outer canvas tone for crisp 2dp item separation.
 */
@Composable
fun AppleHairlineDivider(@Suppress("UNUSED_PARAMETER") startIndent: Dp = 68.dp) {
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .height(2.dp)
            .background(pixelCanvasColor())
    )
}

/**
 * Pixel / Gboard style pill-shaped Search Bar with smooth spring clear affordance.
 */
@Composable
fun AppleSearchPill(
    query: String,
    onQueryChange: (String) -> Unit,
    placeholder: String,
    modifier: Modifier = Modifier
) {
    val isDark = LocalTapwingIsDark.current
    val pillColor = if (isDark) {
        MaterialTheme.colorScheme.surfaceContainerHigh
    } else {
        MaterialTheme.colorScheme.surfaceContainerLowest
    }
    Surface(
        shape = CircleShape,
        color = pillColor,
        tonalElevation = 0.dp,
        modifier = modifier
            .fillMaxWidth()
            .height(56.dp)
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 18.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Icon(
                imageVector = Icons.Rounded.Search,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.size(22.dp)
            )
            Box(
                modifier = Modifier.weight(1f),
                contentAlignment = Alignment.CenterStart
            ) {
                if (query.isEmpty()) {
                    Text(
                        text = placeholder,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        style = MaterialTheme.typography.bodyLarge,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
                BasicTextField(
                    value = query,
                    onValueChange = onQueryChange,
                    singleLine = true,
                    textStyle = TextStyle(
                        color = MaterialTheme.colorScheme.onSurface,
                        fontSize = 16.sp
                    ),
                    cursorBrush = SolidColor(MaterialTheme.colorScheme.primary),
                    modifier = Modifier.fillMaxWidth()
                )
            }
            AnimatedVisibility(
                visible = query.isNotEmpty(),
                enter = scaleIn(
                    animationSpec = TapwingMotion.fastSpatial()
                ) + fadeIn(animationSpec = TapwingMotion.fastEffects()),
                exit = scaleOut(
                    animationSpec = TapwingMotion.fastSpatial()
                ) + fadeOut(animationSpec = TapwingMotion.fastEffects())
            ) {
                Box(
                    modifier = Modifier
                        .size(28.dp)
                        .clip(CircleShape)
                        .background(MaterialTheme.colorScheme.surfaceContainerHighest)
                        .clickable { onQueryChange("") },
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Close,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.size(16.dp)
                    )
                }
            }
        }
    }
}
