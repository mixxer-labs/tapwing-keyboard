// SPDX-License-Identifier: MIT

package com.tapwing.keyboard.ui.keyboard

import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.Undo
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.CloudUpload
import androidx.compose.material.icons.rounded.ContentPaste
import androidx.compose.material.icons.rounded.Email
import androidx.compose.material.icons.rounded.Key
import androidx.compose.material.icons.rounded.Link
import androidx.compose.material.icons.rounded.LocationOn
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material.icons.rounded.Mic
import androidx.compose.material.icons.rounded.Phone
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.WarningAmber
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.ripple
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.tapwing.keyboard.R
import com.tapwing.keyboard.ai.WritingAction
import com.tapwing.keyboard.clipboard.ClipboardCategory
import com.tapwing.keyboard.clipboard.RecentScreenshot
import com.tapwing.keyboard.data.TapwingPrefs
import com.tapwing.keyboard.settings.springPressScale
import com.tapwing.keyboard.ui.theme.LocalTapwingKeyboardColors
import com.tapwing.keyboard.undo.UndoReason
import com.tapwing.keyboard.undo.UndoSnapshot
import com.tapwing.keyboard.voice.VoiceUiState


@Composable
internal fun InlineTranslateStripRow(
    prefs: TapwingPrefs,
    inlineTranslateTargetLocale: String,
    inlineTranslatePreview: String,
    inlineTranslateLoading: Boolean,
    onApplyInlineTranslation: () -> Unit,
    onTriggerInlineTranslate: () -> Unit,
    onCloseInlineTranslate: () -> Unit
) {
    val kbColors = LocalTapwingKeyboardColors.current
    val view = LocalView.current
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(6.dp)
    ) {
        Surface(
            shape = RoundedCornerShape(14.dp),
            color = kbColors.actionSurface.copy(alpha = 0.24f)
        ) {
            Text(
                text = "→ ${inlineTranslateTargetLocale.uppercase()}",
                color = kbColors.keyText,
                fontSize = 11.sp,
                fontWeight = FontWeight.Bold,
                modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp)
            )
        }
        Surface(
            shape = RoundedCornerShape(16.dp),
            color = kbColors.cardSurface,
            modifier = Modifier
                .weight(1f)
                .clip(RoundedCornerShape(16.dp))
                .clickable(enabled = !inlineTranslateLoading, role = Role.Button) {
                    view.tapHaptic(prefs.hapticFeedback)
                    if (inlineTranslatePreview.isNotBlank()) {
                        onApplyInlineTranslation()
                    } else {
                        onTriggerInlineTranslate()
                    }
                }
        ) {
            Text(
                text = when {
                    inlineTranslateLoading -> stringResource(R.string.translate_inline_loading)
                    inlineTranslatePreview.isNotBlank() -> inlineTranslatePreview
                    else -> stringResource(R.string.translate_inline_tap_hint)
                },
                color = if (inlineTranslatePreview.isNotBlank()) kbColors.keyText else kbColors.keyHintText,
                fontSize = 12.5.sp,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp)
            )
        }
        FlatStripButton(
            icon = Icons.Rounded.Close,
            contentDescription = stringResource(R.string.cd_close),
            hapticEnabled = prefs.hapticFeedback,
            onClick = onCloseInlineTranslate
        )
    }
}

@Composable
internal fun ClipboardStripChipRow(
    prefs: TapwingPrefs,
    clipboardPreview: String?,
    clipboardTimestamp: Long?,
    clipboardSensitive: Boolean,
    clipboardVerificationCode: Boolean,
    clipboardCategory: ClipboardCategory,
    onPasteClipboard: (Long) -> Unit,
    onDismissClipboard: (Long) -> Unit
) {
    val kbColors = LocalTapwingKeyboardColors.current
    val view = LocalView.current
    if (clipboardPreview != null && clipboardTimestamp != null) {
        val isProtectedChip = clipboardSensitive || clipboardVerificationCode
        val chipIcon = when {
            clipboardSensitive -> Icons.Rounded.Lock
            clipboardVerificationCode -> Icons.Rounded.Key
            clipboardCategory == ClipboardCategory.URL -> Icons.Rounded.Link
            clipboardCategory == ClipboardCategory.EMAIL -> Icons.Rounded.Email
            clipboardCategory == ClipboardCategory.PHONE -> Icons.Rounded.Phone
            clipboardCategory == ClipboardCategory.ADDRESS -> Icons.Rounded.LocationOn
            clipboardCategory == ClipboardCategory.CODE -> Icons.Rounded.Key
            else -> Icons.Rounded.ContentPaste
        }
        val chipLabel = when {
            clipboardSensitive -> stringResource(R.string.clipboard_sensitive_masked_chip, clipboardPreview)
            clipboardVerificationCode -> stringResource(R.string.clipboard_verification_code, clipboardPreview)
            else -> clipboardPreview
        }
        Row(verticalAlignment = Alignment.CenterVertically) {
            Surface(
                color = kbColors.actionSurface.copy(alpha = if (isProtectedChip) 0.32f else 0.24f),
                shape = RoundedCornerShape(18.dp),
                modifier = Modifier.weight(1f).clickable(
                    role = Role.Button,
                    onClickLabel = stringResource(R.string.clipboard_paste_suggestion),
                    onClick = {
                        view.tapHaptic(prefs.hapticFeedback)
                        onPasteClipboard(clipboardTimestamp)
                    }
                )
            ) {
                Row(
                    modifier = Modifier.padding(horizontal = 12.dp).heightIn(min = 36.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Icon(
                        imageVector = chipIcon,
                        contentDescription = null,
                        tint = kbColors.keyText,
                        modifier = Modifier.size(16.dp)
                    )
                    Text(
                        text = chipLabel,
                        color = kbColors.keyText,
                        fontSize = 13.5.sp,
                        fontWeight = if (isProtectedChip) FontWeight.SemiBold else FontWeight.Normal,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }
            FlatStripButton(
                icon = Icons.Rounded.Close,
                contentDescription = stringResource(R.string.clipboard_dismiss_suggestion),
                hapticEnabled = prefs.hapticFeedback,
                onClick = { onDismissClipboard(clipboardTimestamp) }
            )
        }
    }
}

@Composable
internal fun VoiceStatusAndUndoStripRow(
    prefs: TapwingPrefs,
    voiceState: VoiceUiState,
    activeCloudLabel: String?,
    showCloudStatus: Boolean,
    showVoiceError: Boolean,
    showVoiceDraft: Boolean,
    showPasswordFallback: Boolean,
    showUndo: Boolean,
    showShot: Boolean,
    pendingVoiceDraft: String?,
    proactiveUndo: UndoSnapshot?,
    recentScreenshot: RecentScreenshot?,
    pendingVoiceVocabOffer: Pair<String, String>?,
    onRetryVoice: () -> Unit,
    onDismissVoiceError: () -> Unit,
    onRestoreVoiceDraft: () -> Unit,
    onDismissVoiceDraft: () -> Unit,
    onOpenPasswordManager: (() -> Unit)?,
    onTriggerUndo: () -> Unit,
    onDismissUndo: () -> Unit,
    onQuickVoicePolish: (WritingAction) -> Unit,
    onShowRawTranscript: () -> Unit,
    onTapScreenshotChip: (RecentScreenshot) -> Unit,
    onTapScreenshotOcr: (RecentScreenshot) -> Unit,
    onDismissScreenshotChip: () -> Unit,
    onAcceptVoiceVocabOffer: (String, String) -> Unit,
    onDismissVoiceVocabOffer: () -> Unit
) {
    val kbColors = LocalTapwingKeyboardColors.current
    val view = LocalView.current
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .horizontalScroll(rememberScrollState())
            .padding(end = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(6.dp)
    ) {
        if (showCloudStatus && !activeCloudLabel.isNullOrBlank()) {
            Surface(
                shape = RoundedCornerShape(18.dp),
                color = kbColors.actionSurface.copy(alpha = 0.28f)
            ) {
                Row(
                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(5.dp)
                ) {
                    Icon(
                        imageVector = Icons.Rounded.CloudUpload,
                        contentDescription = null,
                        tint = kbColors.keyText,
                        modifier = Modifier.size(15.dp)
                    )
                    Text(
                        text = activeCloudLabel,
                        color = kbColors.keyText,
                        fontSize = 11.5.sp,
                        fontWeight = FontWeight.SemiBold,
                        maxLines = 1
                    )
                }
            }
        }
        if (showVoiceError && !voiceState.errorMessage.isNullOrBlank()) {
            val errorText = voiceState.errorMessage.orEmpty()
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                Surface(
                    shape = RoundedCornerShape(18.dp),
                    color = MaterialTheme.colorScheme.errorContainer,
                    modifier = Modifier.clickable {
                        view.tapHaptic(prefs.hapticFeedback)
                        onDismissVoiceError()
                    }
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.WarningAmber,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.onErrorContainer,
                            modifier = Modifier.size(16.dp)
                        )
                        Text(
                            text = errorText,
                            color = MaterialTheme.colorScheme.onErrorContainer,
                            fontSize = 12.sp,
                            fontWeight = FontWeight.Medium,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        Icon(
                            imageVector = Icons.Rounded.Close,
                            contentDescription = stringResource(R.string.cd_dismiss_message),
                            tint = MaterialTheme.colorScheme.onErrorContainer,
                            modifier = Modifier.size(14.dp)
                        )
                    }
                }
                if (voiceState.canRetry) {
                    Surface(
                        shape = RoundedCornerShape(18.dp),
                        color = kbColors.actionSurface.copy(alpha = 0.24f),
                        modifier = Modifier.clickable(role = Role.Button) {
                            view.tapHaptic(prefs.hapticFeedback)
                            onRetryVoice()
                        }
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(4.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.Refresh,
                                contentDescription = stringResource(R.string.btn_retry),
                                tint = kbColors.keyText,
                                modifier = Modifier.size(15.dp)
                            )
                            Text(
                                text = stringResource(R.string.btn_retry),
                                color = kbColors.keyText,
                                fontSize = 12.sp,
                                fontWeight = FontWeight.SemiBold,
                                maxLines = 1
                            )
                        }
                    }
                }
            }
        }
        if (showVoiceDraft && !pendingVoiceDraft.isNullOrBlank()) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                Surface(
                    shape = RoundedCornerShape(18.dp),
                    color = kbColors.actionSurface.copy(alpha = 0.28f),
                    modifier = Modifier.clickable(role = Role.Button) {
                        view.tapHaptic(prefs.hapticFeedback)
                        onRestoreVoiceDraft()
                    }
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Mic,
                            contentDescription = null,
                            tint = kbColors.keyText,
                            modifier = Modifier.size(15.dp)
                        )
                        Text(
                            text = stringResource(R.string.voice_draft_restore_fmt, pendingVoiceDraft.take(36)),
                            color = kbColors.keyText,
                            fontSize = 12.5.sp,
                            fontWeight = FontWeight.Medium,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }
                FlatStripButton(
                    icon = Icons.Rounded.Close,
                    contentDescription = stringResource(R.string.voice_draft_dismiss_cd),
                    hapticEnabled = prefs.hapticFeedback,
                    onClick = onDismissVoiceDraft
                )
            }
        }
        if (showPasswordFallback && onOpenPasswordManager != null) {
            Surface(
                shape = RoundedCornerShape(18.dp),
                color = kbColors.actionSurface.copy(alpha = 0.24f),
                modifier = Modifier.clickable(
                    role = Role.Button,
                    onClickLabel = stringResource(R.string.autofill_open_password_manager_cd)
                ) {
                    view.tapHaptic(prefs.hapticFeedback)
                    onOpenPasswordManager()
                }
            ) {
                Row(
                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 7.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Key,
                        contentDescription = null,
                        tint = kbColors.keyText,
                        modifier = Modifier.size(16.dp)
                    )
                    Text(
                        text = stringResource(R.string.autofill_open_password_manager),
                        color = kbColors.keyText,
                        fontSize = 13.sp,
                        fontWeight = FontWeight.Medium,
                        maxLines = 1
                    )
                }
            }
        }
        if (proactiveUndo != null && showUndo) {
            val undoInteraction = remember { MutableInteractionSource() }
            Surface(
                shape = CircleShape,
                color = kbColors.cardAltSurface,
                modifier = Modifier
                    .springPressScale(undoInteraction, pressedScale = 0.95f)
                    .clip(CircleShape)
                    .clickable(
                        interactionSource = undoInteraction,
                        indication = ripple(),
                        role = Role.Button
                    ) {
                        view.tapHaptic(prefs.hapticFeedback)
                        onTriggerUndo()
                    }
            ) {
                Row(
                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 7.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    Icon(
                        imageVector = Icons.AutoMirrored.Rounded.Undo,
                        contentDescription = stringResource(R.string.btn_undo),
                        tint = kbColors.keyText,
                        modifier = Modifier.size(16.dp)
                    )
                    Text(
                        text = proactiveUndo.label,
                        color = kbColors.keyText,
                        fontSize = 13.sp,
                        fontWeight = FontWeight.Medium,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    Icon(
                        imageVector = Icons.Rounded.Close,
                        contentDescription = stringResource(R.string.cd_dismiss_undo),
                        tint = kbColors.keyHintText,
                        modifier = Modifier
                            .size(15.dp)
                            .clickable(role = Role.Button) {
                                view.tapHaptic(prefs.hapticFeedback)
                                onDismissUndo()
                            }
                    )
                }
            }
            if (proactiveUndo.reason == UndoReason.VOICE_INSERT && prefs.aiWritingToolsEnabled) {
                val quickActions = listOf(
                    WritingAction.BULLET_LIST to stringResource(R.string.voice_quick_bullets),
                    WritingAction.CONCISE to stringResource(R.string.voice_quick_shorter),
                    WritingAction.PROFESSIONAL to stringResource(R.string.voice_quick_formal)
                )
                quickActions.forEach { (action, label) ->
                    Surface(
                        shape = RoundedCornerShape(18.dp),
                        color = kbColors.stripChipSurface,
                        modifier = Modifier.clickable(role = Role.Button) {
                            view.tapHaptic(prefs.hapticFeedback)
                            onQuickVoicePolish(action)
                        }
                    ) {
                        Text(
                            text = label,
                            color = kbColors.stripChipText,
                            fontSize = 11.5.sp,
                            fontWeight = FontWeight.SemiBold,
                            maxLines = 1,
                            modifier = Modifier.padding(horizontal = 9.dp, vertical = 6.dp)
                        )
                    }
                }
            }
            if (proactiveUndo.reason == UndoReason.VOICE_INSERT &&
                proactiveUndo.rawTranscript.isNotBlank() &&
                (proactiveUndo.rawTranscript != proactiveUndo.afterText || proactiveUndo.showingRawTranscript)
            ) {
                Surface(
                    shape = RoundedCornerShape(18.dp),
                    color = kbColors.stripChipSurface,
                    modifier = Modifier.clickable(role = Role.Button) {
                        view.tapHaptic(prefs.hapticFeedback)
                        onShowRawTranscript()
                    }
                ) {
                    Text(
                        text = stringResource(
                            if (proactiveUndo.showingRawTranscript) R.string.btn_cleaned_transcript
                            else R.string.btn_raw_transcript
                        ),
                        color = kbColors.stripChipText,
                        fontSize = 11.5.sp,
                        fontWeight = FontWeight.SemiBold,
                        maxLines = 1,
                        modifier = Modifier.padding(horizontal = 9.dp, vertical = 6.dp)
                    )
                }
            }
        } else if (recentScreenshot != null && showShot) {
            ScreenshotPreviewStripChip(
                shot = recentScreenshot,
                hapticEnabled = prefs.hapticFeedback,
                onPasteImage = { onTapScreenshotChip(recentScreenshot) },
                onPasteOcr = { onTapScreenshotOcr(recentScreenshot) },
                onDismiss = onDismissScreenshotChip
            )
        }
        if (pendingVoiceVocabOffer != null && !prefs.incognitoMode) {
            val (heardWord, correctedWord) = pendingVoiceVocabOffer
            Surface(
                shape = RoundedCornerShape(18.dp),
                color = kbColors.stripChipSurface,
                modifier = Modifier.clickable(role = Role.Button) {
                    view.tapHaptic(prefs.hapticFeedback)
                    onAcceptVoiceVocabOffer(heardWord, correctedWord)
                }
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(4.dp),
                    modifier = Modifier.padding(horizontal = 9.dp, vertical = 6.dp)
                ) {
                    Text(
                        text = stringResource(R.string.voice_vocab_offer_fmt, correctedWord),
                        color = kbColors.stripChipText,
                        fontSize = 11.5.sp,
                        fontWeight = FontWeight.SemiBold,
                        maxLines = 1
                    )
                    Icon(
                        imageVector = Icons.Rounded.Close,
                        contentDescription = stringResource(R.string.cd_dismiss_undo),
                        tint = kbColors.keyHintText,
                        modifier = Modifier
                            .size(13.dp)
                            .clickable(role = Role.Button) {
                                view.tapHaptic(prefs.hapticFeedback)
                                onDismissVoiceVocabOffer()
                            }
                    )
                }
            }
        }
    }
}
