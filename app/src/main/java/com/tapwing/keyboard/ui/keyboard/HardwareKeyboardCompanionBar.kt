// SPDX-License-Identifier: GPL-3.0-or-later

package com.tapwing.keyboard.ui.keyboard

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.ContentPaste
import androidx.compose.material.icons.rounded.EmojiEmotions
import androidx.compose.material.icons.rounded.Key
import androidx.compose.material.icons.rounded.Keyboard
import androidx.compose.material.icons.rounded.Mic
import androidx.compose.material.icons.rounded.VisibilityOff
import androidx.compose.material3.Button
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.tapwing.keyboard.R
import com.tapwing.keyboard.data.HardwareKeyboardCompactState
import com.tapwing.keyboard.data.QuickBarAction
import com.tapwing.keyboard.data.TapwingPrefs
import com.tapwing.keyboard.dictionary.SuggestionChip
import com.tapwing.keyboard.ime.InlineAutofillStripState
import com.tapwing.keyboard.ui.theme.LocalTapwingKeyboardColors
import com.tapwing.keyboard.voice.VoiceUiState
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn

/**
 * Slim 44 dp companion bar rendered when a hardware keyboard is active, exposing
 * suggestions, clipboard/autofill chips, emoji picker, and voice microphone without
 * occupying screen height with soft keys.
 */
@Composable
fun HardwareKeyboardCompanionBar(
    prefs: TapwingPrefs,
    suggestions: List<SuggestionChip>,
    clipboardPreview: String?,
    clipboardTimestamp: Long?,
    clipboardVerificationCode: Boolean,
    clipboardSensitive: Boolean,
    showClipboardAction: Boolean,
    inlineAutofillState: InlineAutofillStripState,
    voiceStateFlow: StateFlow<VoiceUiState>,
    onSelectSuggestion: (SuggestionChip) -> Unit,
    onPasteClipboard: (Long) -> Unit,
    onDismissClipboard: (Long) -> Unit,
    onOpenClipboard: () -> Unit,
    onOpenEmoji: () -> Unit,
    onExpandSoftKeys: () -> Unit = {},
    onStartVoice: () -> Unit,
    onHoldStartVoice: () -> Boolean,
    onHoldReleaseVoice: () -> Unit,
    onFinishVoice: () -> Unit,
    onCancelVoice: () -> Unit,
    modifier: Modifier = Modifier
) {
    val kbColors = LocalTapwingKeyboardColors.current
    val view = LocalView.current
    val structuralScope = rememberCoroutineScope()
    val structuralVoiceFlow = remember(voiceStateFlow, structuralScope) {
        voiceStateFlow.map { structuralVoiceState(it) }
            .distinctUntilChanged()
            .stateIn(structuralScope, SharingStarted.WhileSubscribed(), VoiceUiState())
    }
    val voiceState by structuralVoiceFlow.collectAsState()
    val voiceActive = voiceState.isListening || voiceState.isProcessing
    val showAutofill = !inlineAutofillState.isEmpty && !voiceActive
    val showClipboardChip = !voiceActive && !showAutofill &&
        !clipboardPreview.isNullOrBlank() && clipboardTimestamp != null

    Box(
        modifier = modifier
            .fillMaxWidth()
            .height(HardwareKeyboardCompactState.COMPANION_BAR_HEIGHT_DP.dp)
            .background(kbColors.boardBackground)
    ) {
        HorizontalDivider(
            thickness = 1.dp,
            color = kbColors.keyHintText.copy(alpha = 0.16f),
            modifier = Modifier.align(Alignment.TopCenter)
        )
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .fillMaxHeight()
        ) {
            if (!voiceActive) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .fillMaxHeight()
                        .padding(start = 6.dp, end = 44.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    Box(
                        modifier = Modifier
                            .weight(1f)
                            .fillMaxHeight(),
                        contentAlignment = Alignment.CenterStart
                    ) {
                        if (showAutofill) {
                            // Single stable call site so remote password-manager SurfaceViews keep exact bounds.
                            InlineAutofillStripHost(
                                stripState = inlineAutofillState,
                                suppressSurfaces = false,
                                modifier = Modifier.fillMaxHeight()
                            )
                        } else {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .fillMaxHeight()
                                    .horizontalScroll(rememberScrollState()),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(6.dp)
                            ) {
                                if (showClipboardChip && clipboardPreview != null && clipboardTimestamp != null) {
                                    CompanionClipboardChip(
                                        preview = clipboardPreview,
                                        isOtp = clipboardVerificationCode,
                                        isSensitive = clipboardSensitive,
                                        hapticEnabled = prefs.hapticFeedback,
                                        onPaste = { onPasteClipboard(clipboardTimestamp) },
                                        onDismiss = { onDismissClipboard(clipboardTimestamp) }
                                    )
                                }
                                suggestions.forEach { chip ->
                                    Surface(
                                        shape = RoundedCornerShape(16.dp),
                                        color = if (chip.isCorrection || chip.isGrammarFix || chip.isSmartFill) {
                                            kbColors.stripChipSurface
                                        } else {
                                            kbColors.cardSurface
                                        },
                                        modifier = Modifier
                                            .clip(RoundedCornerShape(16.dp))
                                            .clickable(role = Role.Button) {
                                                view.tapHaptic(prefs.hapticFeedback)
                                                onSelectSuggestion(chip)
                                            }
                                    ) {
                                        Text(
                                            text = chip.text,
                                            color = if (chip.isCorrection || chip.isGrammarFix || chip.isSmartFill) {
                                                kbColors.stripChipText
                                            } else {
                                                kbColors.keyText
                                            },
                                            fontSize = 13.sp,
                                            fontWeight = if (chip.isCorrection || chip.isGrammarFix || chip.isSmartFill) {
                                                FontWeight.SemiBold
                                            } else {
                                                FontWeight.Medium
                                            },
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis,
                                            modifier = Modifier
                                                .widthIn(max = 180.dp)
                                                .padding(horizontal = 10.dp, vertical = 6.dp)
                                        )
                                    }
                                }
                            }
                        }
                    }

                    QuickBarAction.COMPANION_BAR_ACTIONS.forEach { action ->
                        when (action) {
                            QuickBarAction.CLIPBOARD -> if (showClipboardAction) {
                                CompanionIconButton(
                                    icon = Icons.Rounded.ContentPaste,
                                    contentDescription = stringResource(R.string.cd_clipboard),
                                    hapticEnabled = prefs.hapticFeedback,
                                    onClick = onOpenClipboard
                                )
                            }
                            QuickBarAction.EMOJI -> {
                                CompanionIconButton(
                                    icon = Icons.Rounded.EmojiEmotions,
                                    contentDescription = stringResource(R.string.qb_title_emoji),
                                    hapticEnabled = prefs.hapticFeedback,
                                    onClick = onOpenEmoji
                                )
                            }
                            else -> Unit
                        }
                    }
                    CompanionIconButton(
                        icon = Icons.Rounded.Keyboard,
                        contentDescription = stringResource(R.string.voice_ime_switch_keyboard),
                        hapticEnabled = prefs.hapticFeedback,
                        onClick = onExpandSoftKeys
                    )
                }
            }

            // Permanently mounted beneath CompanionVoiceActiveRow so an in-flight
            // push-to-talk hold survives voiceActive flipping true.
            VoiceMicStripButton(
                contentDescription = stringResource(R.string.cd_voice_mic),
                hapticEnabled = prefs.hapticFeedback,
                onTap = onStartVoice,
                onHoldStart = onHoldStartVoice,
                onHoldRelease = onHoldReleaseVoice,
                visible = !voiceActive,
                isVoiceActive = voiceActive,
                modifier = Modifier
                    .align(Alignment.CenterEnd)
                    .padding(end = 2.dp)
            )

            if (voiceActive) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .fillMaxHeight()
                        .padding(horizontal = 8.dp),
                    contentAlignment = Alignment.Center
                ) {
                    CompanionVoiceActiveRow(
                        voiceState = voiceState,
                        hapticEnabled = prefs.hapticFeedback,
                        onCancel = onCancelVoice,
                        onFinish = onFinishVoice
                    )
                }
            }
        }
    }
}

@Composable
private fun CompanionClipboardChip(
    preview: String,
    isOtp: Boolean,
    isSensitive: Boolean,
    hapticEnabled: Boolean,
    onPaste: () -> Unit,
    onDismiss: () -> Unit
) {
    val kbColors = LocalTapwingKeyboardColors.current
    val view = LocalView.current
    val icon = when {
        isOtp -> Icons.Rounded.Key
        isSensitive -> Icons.Rounded.VisibilityOff
        else -> Icons.Rounded.ContentPaste
    }
    Surface(
        shape = RoundedCornerShape(16.dp),
        color = if (isOtp || isSensitive) kbColors.actionSurface.copy(alpha = 0.30f) else kbColors.stripChipSurface,
        modifier = Modifier
            .clip(RoundedCornerShape(16.dp))
            .clickable(
                role = Role.Button,
                onClickLabel = stringResource(R.string.clipboard_paste_suggestion)
            ) {
                view.tapHaptic(hapticEnabled)
                onPaste()
            }
    ) {
        Row(
            modifier = Modifier.padding(start = 8.dp, end = 6.dp, top = 5.dp, bottom = 5.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(5.dp)
        ) {
            Icon(
                imageVector = icon,
                contentDescription = null,
                tint = kbColors.keyText,
                modifier = Modifier.size(14.dp)
            )
            Text(
                text = preview,
                color = kbColors.keyText,
                fontSize = 12.5.sp,
                fontWeight = FontWeight.Medium,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.widthIn(max = 160.dp)
            )
            Icon(
                imageVector = Icons.Rounded.Close,
                contentDescription = null,
                tint = kbColors.keyHintText,
                modifier = Modifier
                    .size(14.dp)
                    .clickable(role = Role.Button) {
                        view.tapHaptic(hapticEnabled)
                        onDismiss()
                    }
            )
        }
    }
}

@Composable
private fun CompanionVoiceActiveRow(
    voiceState: VoiceUiState,
    hapticEnabled: Boolean,
    onCancel: () -> Unit,
    onFinish: () -> Unit
) {
    val kbColors = LocalTapwingKeyboardColors.current
    val statusText = when {
        voiceState.isPaused -> stringResource(R.string.voice_paused)
        voiceState.isProcessing && voiceState.isLocalWhisper -> stringResource(R.string.voice_processing_local)
        voiceState.isProcessing -> stringResource(R.string.voice_tidying_up)
        else -> {
            val mins = voiceState.elapsedSeconds / 60
            val secs = voiceState.elapsedSeconds % 60
            "${mins}:${secs.toString().padStart(2, '0')}${stringResource(R.string.voice_hint_finish)}"
        }
    }
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(6.dp)
    ) {
        Icon(
            imageVector = Icons.Rounded.Mic,
            contentDescription = null,
            tint = kbColors.actionSurface,
            modifier = Modifier.size(18.dp)
        )
        Text(
            text = statusText,
            color = kbColors.keyText,
            fontSize = 12.5.sp,
            fontWeight = FontWeight.Medium,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f)
        )
        CompanionIconButton(
            icon = Icons.Rounded.Close,
            contentDescription = stringResource(R.string.cd_voice_cancel),
            hapticEnabled = hapticEnabled,
            onClick = onCancel
        )
        CompanionIconButton(
            icon = Icons.Rounded.Check,
            contentDescription = stringResource(R.string.cd_voice_done),
            hapticEnabled = hapticEnabled,
            onClick = onFinish
        )
    }
}

@Composable
private fun CompanionIconButton(
    icon: ImageVector,
    contentDescription: String,
    hapticEnabled: Boolean,
    onClick: () -> Unit
) {
    val kbColors = LocalTapwingKeyboardColors.current
    val view = LocalView.current
    Box(
        modifier = Modifier
            .size(36.dp)
            .clip(CircleShape)
            .clickable(role = Role.Button) {
                view.tapHaptic(hapticEnabled)
                onClick()
            },
        contentAlignment = Alignment.Center
    ) {
        Icon(
            imageVector = icon,
            contentDescription = contentDescription,
            tint = kbColors.keyText,
            modifier = Modifier.size(20.dp)
        )
    }
}
