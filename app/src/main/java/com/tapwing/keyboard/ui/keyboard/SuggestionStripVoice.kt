// SPDX-License-Identifier: MIT

package com.tapwing.keyboard.ui.keyboard

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.CloudUpload
import androidx.compose.material.icons.rounded.KeyboardArrowDown
import androidx.compose.material.icons.rounded.KeyboardArrowUp
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material.icons.rounded.Mic
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Stop
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.ripple
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.tapwing.keyboard.R
import com.tapwing.keyboard.data.KeyboardLocales
import com.tapwing.keyboard.data.TapwingPrefs
import com.tapwing.keyboard.settings.springPressScale
import com.tapwing.keyboard.stt.AppStyleProfile
import com.tapwing.keyboard.ui.theme.LocalTapwingKeyboardColors
import com.tapwing.keyboard.ui.theme.TapwingMotion
import com.tapwing.keyboard.voice.VoiceUiState
import kotlinx.coroutines.flow.StateFlow

internal fun compactVoiceBadgeLabel(
    rawLabel: String?,
    isCloud: Boolean,
    activeCloudLabel: String?,
    localFallback: String
): String {
    val source = when {
        !activeCloudLabel.isNullOrBlank() && isCloud -> activeCloudLabel
        !rawLabel.isNullOrBlank() -> rawLabel
        isCloud -> "Cloud"
        else -> localFallback
    }.trim()
    return when {
        source.contains("Parakeet", ignoreCase = true) && source.contains("Ultra", ignoreCase = true) -> "Ultra"
        source.contains("FastConformer", ignoreCase = true) -> "Fast"
        source.contains("Qwen", ignoreCase = true) -> "Qwen"
        source.contains("Groq", ignoreCase = true) -> "Groq"
        source.contains("Gemini", ignoreCase = true) -> "Gemini"
        source.length > 10 -> source.take(9) + "…"
        else -> source
    }
}

@Composable
internal fun VoiceToolbarRow(
    prefs: TapwingPrefs,
    voiceState: VoiceUiState,
    voiceStateFlow: StateFlow<VoiceUiState>,
    activeCloudLabel: String? = null,
    allowWaveAnimation: Boolean,
    allowDonePulse: Boolean,
    onFinishVoice: () -> Unit,
    onCancelVoice: () -> Unit,
    onToggleMinimize: () -> Unit,
    onTogglePause: () -> Unit = {},
    onToggleMultilingual: () -> Unit = {},
    activeStyleProfile: AppStyleProfile? = null,
    onCycleStyleProfile: (() -> Unit)? = null
) {
    val kbColors = LocalTapwingKeyboardColors.current
    val view = LocalView.current
    // Only draw/layout lambdas read rawVoiceStateState.value.rmsDb so 20 Hz
    // rms emissions never recompose VoiceToolbarRow; structural callers above
    // collect structuralVoiceState and never invalidate on rms changes.
    val rawVoiceStateState = voiceStateFlow.collectAsState()
    val rmsDbProvider: () -> Float = remember(rawVoiceStateState, voiceState.isPaused) {
        { if (voiceState.isPaused) 0f else rawVoiceStateState.value.rmsDb }
    }
    val pulseBgState = animateColorAsState(
        targetValue = if (voiceState.isListening && !voiceState.isPaused) kbColors.actionSurface else kbColors.modifierSurface,
        animationSpec = TapwingMotion.default(reduceAnimations = !allowWaveAnimation),
        label = "voicePulseBg"
    )
    val doneBreathState = if (allowDonePulse) {
        val pulseTransition = rememberInfiniteTransition(label = "voiceDonePulse")
        pulseTransition.animateFloat(
            initialValue = 1.0f,
            targetValue = 1.045f,
            animationSpec = infiniteRepeatable(
                animation = tween(900, easing = FastOutSlowInEasing),
                repeatMode = RepeatMode.Reverse
            ),
            label = "voiceDoneBreath"
        )
    } else {
        null
    }
    val cancelInteraction = remember { MutableInteractionSource() }
    val pauseInteraction = remember { MutableInteractionSource() }
    val minInteraction = remember { MutableInteractionSource() }
    val doneInteraction = remember { MutableInteractionSource() }
    val previewScroll = rememberScrollState()
    val rawBadgeText = voiceState.engineLabel?.takeIf { it.isNotBlank() }
        ?: if (voiceState.isCloud) "Cloud" else stringResource(R.string.voice_badge_local)
    val compactBadge = compactVoiceBadgeLabel(
        rawLabel = rawBadgeText,
        isCloud = voiceState.isCloud,
        activeCloudLabel = activeCloudLabel,
        localFallback = stringResource(R.string.voice_badge_local)
    )

    val timerText = if (voiceState.isListening) {
        val m = voiceState.elapsedSeconds / 60
        val s = voiceState.elapsedSeconds % 60
        "%02d:%02d".format(m, s)
    } else {
        ""
    }
    val statusText = when {
        voiceState.isPaused -> stringResource(R.string.voice_paused)
        !voiceState.processingLabel.isNullOrBlank() -> voiceState.processingLabel
        voiceState.partialText.isNotBlank() -> voiceState.partialText
        voiceState.isProcessing && voiceState.isLocalWhisper -> stringResource(R.string.voice_processing_local)
        voiceState.isProcessing -> stringResource(R.string.voice_tidying_up)
        else -> timerText.ifEmpty { stringResource(R.string.voice_hint_finish) }
    }

    LaunchedEffect(statusText, voiceState.partialText) {
        if (voiceState.partialText.isNotBlank()) {
            previewScroll.animateScrollTo(previewScroll.maxValue)
        }
    }

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .height(44.dp)
            .padding(horizontal = 6.dp, vertical = 3.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(6.dp)
    ) {
        Box(
            modifier = Modifier
                .size(34.dp)
                .springPressScale(cancelInteraction, pressedScale = 0.92f)
                .clip(CircleShape)
                .background(kbColors.keySurface)
                .clickable(interactionSource = cancelInteraction, indication = ripple()) {
                    view.tapHaptic(prefs.hapticFeedback)
                    onCancelVoice()
                },
            contentAlignment = Alignment.Center
        ) {
            Icon(
                imageVector = Icons.Rounded.Close,
                contentDescription = stringResource(R.string.cd_voice_cancel),
                tint = kbColors.keyText,
                modifier = Modifier.size(18.dp)
            )
        }

        if (prefs.voiceMinimizeButton) {
            Box(
                modifier = Modifier
                    .size(34.dp)
                    .springPressScale(minInteraction, pressedScale = 0.92f)
                    .clip(CircleShape)
                    .background(kbColors.keySurface)
                    .clickable(interactionSource = minInteraction, indication = ripple()) {
                        view.tapHaptic(prefs.hapticFeedback)
                        onToggleMinimize()
                    },
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    imageVector = if (voiceState.isMinimized) {
                        Icons.Rounded.KeyboardArrowUp
                    } else {
                        Icons.Rounded.KeyboardArrowDown
                    },
                    contentDescription = stringResource(R.string.cd_voice_minimize),
                    tint = kbColors.keyText,
                    modifier = Modifier.size(19.dp)
                )
            }
        }

        VoiceWaveform(
            rmsDbProvider = rmsDbProvider,
            isListening = voiceState.isListening && !voiceState.isPaused,
            allowAnimation = allowWaveAnimation
        )

        val showBadge = voiceState.partialText.isBlank() && !voiceState.isProcessing &&
            (voiceState.isLocalWhisper || voiceState.isCloud || voiceState.isAndroidOffline ||
                !voiceState.engineLabel.isNullOrBlank() || !activeCloudLabel.isNullOrBlank())
        val usesCloudTransport = voiceState.isCloud || voiceState.isSystemCloudFallback || !activeCloudLabel.isNullOrBlank()
        if (showBadge) {
            Surface(
                shape = RoundedCornerShape(10.dp),
                color = if (voiceState.isSystemCloudFallback) {
                    MaterialTheme.colorScheme.tertiaryContainer
                } else {
                    kbColors.actionSurface.copy(alpha = 0.22f)
                }
            ) {
                Row(
                    modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(3.dp)
                ) {
                    Icon(
                        imageVector = if (usesCloudTransport) Icons.Rounded.CloudUpload else Icons.Rounded.Lock,
                        contentDescription = null,
                        tint = if (voiceState.isSystemCloudFallback) MaterialTheme.colorScheme.onTertiaryContainer else kbColors.keyText,
                        modifier = Modifier.size(11.dp)
                    )
                    Text(
                        text = if (usesCloudTransport) compactBadge else stringResource(R.string.voice_badge_local),
                        color = if (voiceState.isSystemCloudFallback) MaterialTheme.colorScheme.onTertiaryContainer else kbColors.keyText,
                        fontSize = 10.sp,
                        fontWeight = FontWeight.Bold,
                        maxLines = 1
                    )
                }
            }
        } else if (usesCloudTransport && voiceState.partialText.isNotBlank()) {
            Icon(
                imageVector = Icons.Rounded.CloudUpload,
                contentDescription = compactBadge,
                tint = kbColors.keyText,
                modifier = Modifier.size(13.dp)
            )
        }

        val showLangPill = voiceState.partialText.isBlank() && !voiceState.isProcessing
        val langPillText = if (prefs.voiceMultilingualCodeSwitching) {
            voiceState.multilingualLabel?.takeIf { it.isNotBlank() } ?: "DE+EN"
        } else {
            KeyboardLocales.baseLang(prefs.activeLocale).uppercase()
        }
        val langPillLabel = if (prefs.voiceMultilingualCodeSwitching) {
            stringResource(R.string.voice_lang_multilingual_on, langPillText)
        } else {
            stringResource(R.string.voice_lang_single, langPillText)
        }
        if (showLangPill) {
            Surface(
                shape = RoundedCornerShape(10.dp),
                color = if (prefs.voiceMultilingualCodeSwitching) {
                    kbColors.actionSurface.copy(alpha = 0.30f)
                } else {
                    kbColors.modifierSurface.copy(alpha = 0.65f)
                },
                modifier = Modifier
                    .clip(RoundedCornerShape(10.dp))
                    .clickable(role = Role.Button, onClickLabel = langPillLabel) {
                        view.tapHaptic(prefs.hapticFeedback)
                        onToggleMultilingual()
                    }
            ) {
                Text(
                    text = langPillText,
                    color = kbColors.keyText,
                    fontSize = 10.sp,
                    fontWeight = FontWeight.Bold,
                    maxLines = 1,
                    modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp)
                )
            }
        }

        if (showLangPill && activeStyleProfile != null && activeStyleProfile != AppStyleProfile.DEFAULT && onCycleStyleProfile != null) {
            val styleEmoji = when (activeStyleProfile) {
                AppStyleProfile.CASUAL_CHAT -> "💬"
                AppStyleProfile.FORMAL_EMAIL -> "✉️"
                AppStyleProfile.NOTES_STRUCTURED -> "📝"
                AppStyleProfile.CODE_TECHNICAL -> "💻"
                AppStyleProfile.DEFAULT -> ""
            }
            val styleCd = stringResource(R.string.cd_voice_style_pill)
            Surface(
                shape = RoundedCornerShape(10.dp),
                color = kbColors.modifierSurface.copy(alpha = 0.72f),
                modifier = Modifier
                    .clip(RoundedCornerShape(10.dp))
                    .clickable(role = Role.Button, onClickLabel = styleCd) {
                        view.tapHaptic(prefs.hapticFeedback)
                        onCycleStyleProfile()
                    }
            ) {
                Text(
                    text = styleEmoji,
                    fontSize = 11.sp,
                    maxLines = 1,
                    modifier = Modifier.padding(horizontal = 5.dp, vertical = 2.dp)
                )
            }
        }

        if (voiceState.partialText.isNotBlank() && !voiceState.isPaused) {
            Box(
                modifier = Modifier
                    .weight(1f)
                    .horizontalScroll(previewScroll),
                contentAlignment = Alignment.CenterStart
            ) {
                Text(
                    text = statusText,
                    color = kbColors.keyText,
                    style = MaterialTheme.typography.bodyMedium,
                    fontWeight = FontWeight.Medium,
                    maxLines = 1,
                    softWrap = false
                )
            }
        } else {
            Text(
                text = statusText,
                color = kbColors.keyText,
                style = MaterialTheme.typography.bodyMedium,
                fontWeight = FontWeight.Medium,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f)
            )
        }

        if (voiceState.canPause && voiceState.isListening) {
            Box(
                modifier = Modifier
                    .size(32.dp)
                    .springPressScale(pauseInteraction, pressedScale = 0.92f)
                    .clip(CircleShape)
                    .background(if (voiceState.isPaused) kbColors.actionSurface.copy(alpha = 0.32f) else kbColors.modifierSurface)
                    .clickable(interactionSource = pauseInteraction, indication = ripple()) {
                        view.tapHaptic(prefs.hapticFeedback)
                        onTogglePause()
                    },
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    imageVector = if (voiceState.isPaused) Icons.Rounded.PlayArrow else Icons.Rounded.Pause,
                    contentDescription = stringResource(
                        if (voiceState.isPaused) R.string.cd_voice_resume else R.string.cd_voice_pause
                    ),
                    tint = kbColors.modifierText,
                    modifier = Modifier.size(18.dp)
                )
            }
        }

        // Luminous glowing active voice pill (matching M3 Expressive glowing mic/finish pill)
        val isActiveListening = voiceState.isListening && !voiceState.isPaused
        val auraColor = kbColors.actionSurface
        Box(
            modifier = Modifier
                .drawBehind {
                    if (isActiveListening) {
                        val glowPulse = ((doneBreathState?.value ?: 1.0f) - 1.0f) / 0.045f
                        val rmsBoost = (rawVoiceStateState.value.rmsDb / 14f).coerceIn(0f, 0.45f)
                        val auraAlpha = (0.32f + 0.16f * glowPulse + rmsBoost * 0.25f)
                            .coerceIn(0.20f, 0.65f)
                        if (auraAlpha > 0.01f) {
                            val center = Offset(size.width * 0.5f, size.height * 0.5f)
                            val radius = size.width * (0.78f + 0.12f * glowPulse + rmsBoost * 0.14f)
                            drawCircle(
                                brush = Brush.radialGradient(
                                    colors = listOf(
                                        auraColor.copy(alpha = auraAlpha),
                                        auraColor.copy(alpha = auraAlpha * 0.42f),
                                        Color.Transparent
                                    ),
                                    center = center,
                                    radius = radius
                                ),
                                radius = radius,
                                center = center
                            )
                        }
                    }
                }
                .size(width = 48.dp, height = 34.dp)
                .graphicsLayer {
                    val scale = doneBreathState?.value ?: 1.0f
                    scaleX = scale
                    scaleY = scale
                }
                .springPressScale(doneInteraction, pressedScale = 0.92f)
                .clip(RoundedCornerShape(percent = 50))
                .drawBehind {
                    drawRect(pulseBgState.value)
                }
                .clickable(interactionSource = doneInteraction, indication = ripple()) {
                    view.confirmHaptic(prefs.hapticFeedback)
                    onFinishVoice()
                },
            contentAlignment = Alignment.Center
        ) {
            Icon(
                imageVector = if (voiceState.isListening && !voiceState.isPaused) {
                    Icons.Rounded.Stop
                } else {
                    Icons.Rounded.Check
                },
                contentDescription = stringResource(R.string.cd_voice_done),
                tint = kbColors.actionText,
                modifier = Modifier.size(20.dp)
            )
        }
    }
}
