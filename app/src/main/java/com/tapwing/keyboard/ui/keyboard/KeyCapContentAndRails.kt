// SPDX-License-Identifier: GPL-3.0-or-later

package com.tapwing.keyboard.ui.keyboard

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.AnimationVector1D
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.spring
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.Backspace
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.automirrored.rounded.ArrowForward
import androidx.compose.material.icons.automirrored.rounded.KeyboardReturn
import androidx.compose.material.icons.automirrored.rounded.Send
import androidx.compose.material.icons.outlined.SentimentSatisfied
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.OpenInFull
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.SwapHoriz
import androidx.compose.material3.Icon
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.tapwing.keyboard.ui.theme.LocalTapwingKeyboardColors
import com.tapwing.keyboard.ui.theme.TapwingMotion
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch


enum class KeyActionLabel {
    ENTER,
    SEARCH,
    SEND,
    DONE,
    NEXT,
    PREVIOUS,
    GO
}

internal val MODIFIER_KEY_TYPES = setOf(
    KeyActionType.SHIFT,
    KeyActionType.BACKSPACE,
    KeyActionType.SYMBOLS_TOGGLE,
    KeyActionType.SYMBOLS_EXT_TOGGLE,
    KeyActionType.COMMA,
    KeyActionType.PERIOD
)

internal class KeyBounds(
    var leftRoot: Float = 0f,
    var topRoot: Float = 0f,
    var widthPx: Float = 0f,
    var heightPx: Float = 0f
)

/**
 * Holds lazily allocated press/release animation state for one key identity.
 * Reads happen strictly in Layout/Draw lambdas (`graphicsLayer {}`, `drawBehind {}`),
 * so tapping or animating a key never recomposes `ExpressiveKeyCap` (Issue #360).
 * Resting keys never allocate `Animatable` instances until their first press (Issue #235).
 */
internal class KeyPressAnimState(
    private val scope: CoroutineScope
) {
    val pressed = androidx.compose.runtime.mutableStateOf(false)
    private var morphProgressAnim: Animatable<Float, AnimationVector1D>? = null
    private var bgProgressAnim: Animatable<Float, AnimationVector1D>? = null
    private var animJob: Job? = null

    fun onPressedChanged(isPressed: Boolean, reduceAnimations: Boolean) {
        if (pressed.value == isPressed) return
        // Allocate Animatables BEFORE flipping pressed so Draw/Layer scopes that only
        // subscribed to `pressed` on resting keys immediately observe the Animatables
        // on the very first press (Issue #235 + Issue #360).
        val morphAnim = morphProgressAnim ?: Animatable(0f).also { morphProgressAnim = it }
        val bgAnim = bgProgressAnim ?: Animatable(0f).also { bgProgressAnim = it }
        pressed.value = isPressed
        val target = if (isPressed) 1f else 0f
        animJob?.cancel()
        animJob = scope.launch {
            if (reduceAnimations) {
                morphAnim.snapTo(target)
                bgAnim.snapTo(target)
            } else {
                val morphSpec = TapwingMotion.keyPress<Float>()
                val bgSpec = spring<Float>(
                    dampingRatio = Spring.DampingRatioNoBouncy,
                    stiffness = Spring.StiffnessHigh
                )
                launch { morphAnim.animateTo(target, morphSpec) }
                launch { bgAnim.animateTo(target, bgSpec) }
            }
        }
    }

    /** Draw/Layer-phase read only. Always reads `pressed` so the first press subscribes. */
    fun readMorphProgress(): Float {
        pressed.value
        return morphProgressAnim?.value ?: 0f
    }

    /** Draw-phase read only. Always reads `pressed` so the first press subscribes. */
    fun readBgProgress(): Float {
        pressed.value
        return bgProgressAnim?.value ?: 0f
    }

    fun cancel() {
        animJob?.cancel()
        animJob = null
    }
}

internal const val MAX_KEYCAP_FONT_SCALE: Float = 1.35f

/**
 * Computes an sp value for in-keycap glyphs so keys scale up legibly with system font
 * size (up to [MAX_KEYCAP_FONT_SCALE]) without overflowing fixed-height keycap pills
 * at 200% system font scale.
 */
internal fun computeClampedKeyFontSizeSp(
    baseSp: Float,
    systemFontScale: Float,
    maxEffectiveScale: Float = MAX_KEYCAP_FONT_SCALE
): Float {
    val safeScale = systemFontScale.coerceAtLeast(0.01f)
    val effectiveScale = safeScale.coerceAtMost(maxEffectiveScale)
    return baseSp * (effectiveScale / safeScale)
}

@Composable
internal fun OneHandedSideRail(
    onSwapSide: () -> Unit,
    onExpand: () -> Unit
) {
    val kbColors = LocalTapwingKeyboardColors.current
    Column(
        modifier = Modifier
            .width(76.dp)
            .padding(horizontal = 8.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        Surface(
            shape = CircleShape,
            color = kbColors.modifierSurface,
            modifier = Modifier
                .size(48.dp)
                .clickable(role = Role.Button, onClick = onExpand)
        ) {
            Box(contentAlignment = Alignment.Center) {
                Icon(
                    Icons.Rounded.OpenInFull,
                    contentDescription = "Vollbild-Tastatur / Full-width keyboard",
                    tint = kbColors.modifierText,
                    modifier = Modifier.size(20.dp)
                )
            }
        }
        Surface(
            shape = CircleShape,
            color = kbColors.modifierSurface,
            modifier = Modifier
                .size(48.dp)
                .clickable(role = Role.Button, onClick = onSwapSide)
        ) {
            Box(contentAlignment = Alignment.Center) {
                Icon(
                    Icons.Rounded.SwapHoriz,
                    contentDescription = "Einhandmodus Seite wechseln / Switch one-handed side",
                    tint = kbColors.modifierText,
                    modifier = Modifier.size(22.dp)
                )
            }
        }
    }
}

@Composable
internal fun ShiftArrowGlyph(
    shiftState: ShiftState,
    tint: Color,
    size: Dp
) {
    val visual = resolveShiftGlyphVisual(shiftState)
    val filled = visual.filled
    val capsLock = visual.showCapsLockBar
    Canvas(modifier = Modifier.size(size)) {
        val w = this.size.width
        val h = this.size.height
        val arrowBottom = if (capsLock) h * 0.72f else h * 0.84f
        val arrowTop = if (capsLock) h * 0.08f else h * 0.14f
        val wingY = arrowTop + (arrowBottom - arrowTop) * 0.54f
        val stemHalf = w * 0.19f
        val cx = w * 0.5f

        val path = Path().apply {
            moveTo(cx, arrowTop)
            lineTo(w * 0.88f, wingY)
            lineTo(cx + stemHalf, wingY)
            lineTo(cx + stemHalf, arrowBottom)
            lineTo(cx - stemHalf, arrowBottom)
            lineTo(cx - stemHalf, wingY)
            lineTo(w * 0.12f, wingY)
            close()
        }
        if (filled) {
            drawPath(path = path, color = tint)
        } else {
            drawPath(
                path = path,
                color = tint,
                style = Stroke(
                    width = 1.85.dp.toPx(),
                    cap = StrokeCap.Round,
                    join = StrokeJoin.Round
                )
            )
        }
        if (capsLock) {
            val barY = h * 0.90f
            drawLine(
                color = tint,
                start = Offset(w * 0.24f, barY),
                end = Offset(w * 0.76f, barY),
                strokeWidth = 2.dp.toPx(),
                cap = StrokeCap.Round
            )
        }
    }
}


@Composable
internal fun KeyCapContent(
    key: KeySpec,
    displayText: String,
    shiftState: ShiftState,
    imeActionLabel: KeyActionLabel,
    fgColor: Color,
    hintTextColor: Color,
    showSpacebarLanguageLabel: Boolean,
    isNumpadKey: Boolean,
    isNumberRowKey: Boolean,
    largeLabels: Boolean,
    iconSize: Dp
) {
    val systemFontScale = LocalDensity.current.fontScale
    when (key.type) {
        KeyActionType.SHIFT -> ShiftArrowGlyph(
            shiftState = shiftState,
            tint = fgColor,
            size = if (largeLabels) 22.dp else 19.dp
        )
        KeyActionType.BACKSPACE -> Icon(
            imageVector = Icons.AutoMirrored.Outlined.Backspace,
            contentDescription = null,
            tint = fgColor,
            modifier = Modifier.size(iconSize)
        )
        KeyActionType.EMOJI_PANEL -> Icon(
            imageVector = Icons.Outlined.SentimentSatisfied,
            contentDescription = null,
            tint = fgColor,
            modifier = Modifier.size(if (largeLabels) 23.dp else 21.dp)
        )
        KeyActionType.ENTER -> {
            val icon = when (imeActionLabel) {
                KeyActionLabel.SEARCH -> Icons.Rounded.Search
                KeyActionLabel.SEND -> Icons.AutoMirrored.Rounded.Send
                KeyActionLabel.DONE -> Icons.Rounded.Check
                KeyActionLabel.NEXT, KeyActionLabel.GO -> Icons.AutoMirrored.Rounded.ArrowForward
                KeyActionLabel.PREVIOUS -> Icons.AutoMirrored.Rounded.ArrowBack
                KeyActionLabel.ENTER -> Icons.AutoMirrored.Rounded.KeyboardReturn
            }
            Icon(
                imageVector = icon,
                contentDescription = null,
                tint = fgColor,
                modifier = Modifier.size(if (largeLabels) 24.dp else 21.dp)
            )
        }
        KeyActionType.SPACE -> {
            if (showSpacebarLanguageLabel || key.label == "␣") {
                Text(
                    text = displayText,
                    color = hintTextColor,
                    fontSize = computeClampedKeyFontSizeSp(if (largeLabels) 13.5f else 12f, systemFontScale).sp,
                    fontWeight = FontWeight.Medium
                )
            } else {
                Spacer(Modifier.size(1.dp))
            }
        }
        KeyActionType.SYMBOLS_TOGGLE, KeyActionType.SYMBOLS_EXT_TOGGLE -> Text(
            text = displayText,
            color = fgColor,
            fontSize = computeClampedKeyFontSizeSp(if (largeLabels) 14.5f else 13.5f, systemFontScale).sp,
            fontWeight = FontWeight.Medium
        )
        KeyActionType.NUMPAD_TOGGLE -> {
            val numpadToggleSp = computeClampedKeyFontSizeSp(if (largeLabels) 11f else 10f, systemFontScale).sp
            Column(
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.Center
            ) {
                Text(
                    text = "12",
                    color = fgColor,
                    fontSize = numpadToggleSp,
                    lineHeight = numpadToggleSp,
                    fontWeight = FontWeight.SemiBold
                )
                Text(
                    text = "34",
                    color = fgColor,
                    fontSize = numpadToggleSp,
                    lineHeight = numpadToggleSp,
                    fontWeight = FontWeight.SemiBold
                )
            }
        }
        else -> {
            val baseSp = when {
                isNumpadKey && largeLabels -> 27f
                isNumpadKey -> 24f
                isNumberRowKey && largeLabels -> 22f
                isNumberRowKey -> 20f
                largeLabels -> 24f
                else -> 22f
            }
            Text(
                text = displayText,
                color = fgColor,
                fontSize = computeClampedKeyFontSizeSp(baseSp, systemFontScale).sp,
                fontWeight = if (isNumpadKey || largeLabels) FontWeight.Medium else FontWeight.Normal,
                modifier = Modifier.padding(
                    top = if (key.hint != null && key.type == KeyActionType.CHAR) 7.dp else 0.dp
                )
            )
        }
    }
}

internal fun resolveKeyAccessibilityLabel(
    key: KeySpec,
    displayText: String,
    imeActionLabel: KeyActionLabel,
    isDeLocale: Boolean
): String = when (key.type) {
    KeyActionType.SPACE -> if (isDeLocale) "Leertaste" else "Space"
    KeyActionType.SHIFT -> if (isDeLocale) "Umschalttaste" else "Shift"
    KeyActionType.BACKSPACE -> if (isDeLocale) "Löschen" else "Backspace"
    KeyActionType.EMOJI_PANEL -> "Emoji"
    KeyActionType.SYMBOLS_TOGGLE, KeyActionType.SYMBOLS_EXT_TOGGLE ->
        if (isDeLocale) "Symbole $displayText" else "Symbols $displayText"
    KeyActionType.NUMPAD_TOGGLE -> if (isDeLocale) "Ziffernblock" else "Number pad"
    KeyActionType.ENTER -> when (imeActionLabel) {
        KeyActionLabel.SEARCH -> if (isDeLocale) "Suchen" else "Search"
        KeyActionLabel.SEND -> if (isDeLocale) "Senden" else "Send"
        KeyActionLabel.DONE -> if (isDeLocale) "Fertig" else "Done"
        KeyActionLabel.NEXT -> if (isDeLocale) "Weiter" else "Next"
        KeyActionLabel.PREVIOUS -> if (isDeLocale) "Zurück" else "Previous"
        KeyActionLabel.GO -> if (isDeLocale) "Los" else "Go"
        KeyActionLabel.ENTER -> if (isDeLocale) "Eingabe" else "Enter"
    }
    KeyActionType.COMMA -> if (isDeLocale) "Komma" else "Comma"
    KeyActionType.PERIOD -> if (isDeLocale) "Punkt" else "Period"
    else -> displayText
}
