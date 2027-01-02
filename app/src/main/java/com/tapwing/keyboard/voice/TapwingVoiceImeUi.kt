// SPDX-License-Identifier: MIT

package com.tapwing.keyboard.voice

import android.text.InputType
import android.view.inputmethod.EditorInfo
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.Backspace
import androidx.compose.material.icons.automirrored.rounded.KeyboardReturn
import androidx.compose.material.icons.automirrored.rounded.Send
import androidx.compose.material.icons.automirrored.rounded.Undo
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.CloudUpload
import androidx.compose.material.icons.rounded.Keyboard
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material.icons.rounded.Mic
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material.icons.rounded.Stop
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilledTonalIconButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.tapwing.keyboard.R
import com.tapwing.keyboard.data.KeyboardLocales
import com.tapwing.keyboard.data.TapwingPrefs
import com.tapwing.keyboard.data.VoiceDictationMode
import com.tapwing.keyboard.ui.keyboard.VoiceWaveform
import com.tapwing.keyboard.ui.theme.TapwingTheme
import java.util.Locale

internal enum class VoiceImePhase {
    IDLE,
    LISTENING,
    PROCESSING,
    ERROR
}

internal enum class VoiceEditorActionKind {
    SEND,
    SEARCH,
    RETURN
}

internal data class VoiceImeUiState(
    val isListening: Boolean = false,
    val phase: VoiceImePhase = if (isListening) VoiceImePhase.LISTENING else VoiceImePhase.IDLE,
    val status: String = "",
    val level: Int = 10,
    val rmsDb: Float = 0f,
    val elapsedSeconds: Int = 0,
    val isCloud: Boolean = false,
    val providerLabel: String? = null,
    val canUndo: Boolean = false,
    val editorActionKind: VoiceEditorActionKind = VoiceEditorActionKind.RETURN
) {
    val levelFraction: Float = level.coerceIn(0, 100) / 100f
    val isProcessing: Boolean get() = phase == VoiceImePhase.PROCESSING
}

/**
 * Adaptive ambient noise floor tracker for RMS-dB callbacks so noisy rooms
 * don't prevent silence auto-stop and quiet voices aren't prematurely ignored.
 */
internal class VoiceSilenceTracker(
    initialFloorDb: Float = INITIAL_FLOOR_DB
) {
    var noiseFloorDb: Float = initialFloorDb.coerceIn(MIN_FLOOR_DB, MAX_FLOOR_DB)
        private set

    var speechDetected: Boolean = false
        private set

    var lastSpeechTimestampMs: Long = 0L
        private set

    fun reset(nowMs: Long = 0L) {
        noiseFloorDb = INITIAL_FLOOR_DB
        speechDetected = false
        lastSpeechTimestampMs = nowMs
    }

    /**
     * Observes one RMS-dB sample and returns `true` if the frame counts as active speech.
     */
    fun observe(rmsDb: Float, nowMs: Long): Boolean {
        if (!rmsDb.isFinite()) return false
        val threshold = maxOf(noiseFloorDb + SPEECH_MARGIN_DB, MIN_SPEECH_DB)
        val isSpeech = rmsDb > threshold
        if (isSpeech) {
            speechDetected = true
            lastSpeechTimestampMs = nowMs
            // Move floor upward very slowly during speech so sustained voice doesn't raise threshold.
            noiseFloorDb = (noiseFloorDb * 0.995f + rmsDb * 0.005f).coerceIn(MIN_FLOOR_DB, MAX_FLOOR_DB)
        } else {
            val alpha = if (rmsDb < noiseFloorDb) 0.25f else 0.06f
            noiseFloorDb = (noiseFloorDb * (1f - alpha) + rmsDb * alpha).coerceIn(MIN_FLOOR_DB, MAX_FLOOR_DB)
        }
        return isSpeech
    }

    fun shouldAutoStop(nowMs: Long, timeoutMs: Long): Boolean =
        timeoutMs > 0L && speechDetected && (nowMs - lastSpeechTimestampMs) >= timeoutMs

    companion object {
        const val INITIAL_FLOOR_DB: Float = -2.0f
        const val MIN_FLOOR_DB: Float = -10.0f
        const val MAX_FLOOR_DB: Float = 8.0f
        const val SPEECH_MARGIN_DB: Float = 4.5f
        const val MIN_SPEECH_DB: Float = 2.0f
    }
}

internal fun voiceImeMicLabelRes(isListening: Boolean): Int =
    if (isListening) R.string.voice_ime_stop_btn else R.string.voice_ime_start_btn

internal fun scaledVoiceLevel(db: Float): Int =
    (((db + 2f) / 14f) * 100f).toInt().coerceIn(8, 100)

internal fun formatVoiceElapsed(elapsedSeconds: Int): String {
    val clamped = elapsedSeconds.coerceAtLeast(0)
    return "%02d:%02d".format(clamped / 60, clamped % 60)
}

internal fun voiceCommitText(text: String?): String? =
    if (text.isNullOrBlank()) null else "$text "

internal fun resolveVoiceLanguageBadge(prefs: TapwingPrefs): String {
    val activeBase = KeyboardLocales.baseLang(prefs.activeLocale).uppercase(Locale.ROOT)
    if (!prefs.voiceMultilingualCodeSwitching) return activeBase
    val distinctBases = prefs.enabledLocales
        .map { KeyboardLocales.baseLang(it).uppercase(Locale.ROOT) }
        .filter { it.isNotBlank() }
        .distinct()
    val ordered = buildList {
        if (activeBase.isNotBlank()) add(activeBase)
        distinctBases.forEach { if (it !in this) add(it) }
    }
    return when {
        ordered.size >= 2 -> "${ordered[0]}+${ordered[1]}"
        ordered.isNotEmpty() -> ordered[0]
        else -> "DE+EN"
    }
}

internal fun resolveVoiceEditorActionKind(imeOptions: Int): VoiceEditorActionKind =
    when (imeOptions and EditorInfo.IME_MASK_ACTION) {
        EditorInfo.IME_ACTION_SEND -> VoiceEditorActionKind.SEND
        EditorInfo.IME_ACTION_SEARCH,
        EditorInfo.IME_ACTION_GO -> VoiceEditorActionKind.SEARCH
        else -> VoiceEditorActionKind.RETURN
    }

internal fun canUndoCommittedDictation(
    lastCommitted: String?,
    textBeforeCursor: CharSequence?
): Boolean {
    if (lastCommitted.isNullOrEmpty() || textBeforeCursor.isNullOrEmpty()) return false
    return textBeforeCursor.toString().endsWith(lastCommitted)
}

internal fun smartVoiceCommitText(
    text: String?,
    editorInfo: EditorInfo? = null,
    textBeforeCursor: CharSequence? = null
): String? {
    val trimmed = text?.trim().orEmpty()
    if (trimmed.isEmpty()) return null
    val imeAction = (editorInfo?.imeOptions ?: 0) and EditorInfo.IME_MASK_ACTION
    val inputTypeClass = (editorInfo?.inputType ?: 0) and InputType.TYPE_MASK_CLASS
    val inputVariation = (editorInfo?.inputType ?: 0) and InputType.TYPE_MASK_VARIATION
    val isSearchOrUri = imeAction == EditorInfo.IME_ACTION_SEARCH ||
        imeAction == EditorInfo.IME_ACTION_GO ||
        inputVariation == InputType.TYPE_TEXT_VARIATION_URI ||
        inputVariation == InputType.TYPE_TEXT_VARIATION_EMAIL_ADDRESS ||
        inputTypeClass == InputType.TYPE_CLASS_NUMBER
    val needsLeadingSpace = !textBeforeCursor.isNullOrEmpty() &&
        !textBeforeCursor.last().isWhitespace() &&
        !trimmed.first().let { it == '.' || it == ',' || it == '!' || it == '?' || it == ':' || it == ';' }
    val prefix = if (needsLeadingSpace) " " else ""
    val suffix = if (isSearchOrUri || trimmed.last().let { it.isWhitespace() }) "" else " "
    return "$prefix$trimmed$suffix"
}

internal fun nextVoiceDictationMode(current: VoiceDictationMode): VoiceDictationMode =
    when (current) {
        VoiceDictationMode.NATURAL_CLEANUP -> VoiceDictationMode.VERBATIM
        VoiceDictationMode.VERBATIM -> VoiceDictationMode.CONCISE
        VoiceDictationMode.CONCISE -> VoiceDictationMode.NATURAL_CLEANUP
    }

internal fun resolveVoiceStyleChipResId(mode: VoiceDictationMode): Int =
    when (mode) {
        VoiceDictationMode.NATURAL_CLEANUP -> R.string.voice_style_chip_natural
        VoiceDictationMode.VERBATIM -> R.string.voice_style_chip_verbatim
        VoiceDictationMode.CONCISE -> R.string.voice_style_chip_concise
    }

@Composable
internal fun VoiceImeContent(
    state: VoiceImeUiState,
    prefs: TapwingPrefs,
    onToggleCapture: () -> Unit,
    onCancelCapture: () -> Unit,
    onToggleMultilingual: () -> Unit,
    onCycleVoiceStyle: () -> Unit,
    onSwitchKeyboard: () -> Unit,
    onInsertQuickToken: (String) -> Unit,
    onUndoLastDictation: () -> Unit,
    onPerformEditorAction: () -> Unit,
    onBackspace: () -> Unit,
    onOpenSettings: () -> Unit
) {
    TapwingTheme(
        themeMode = prefs.themeMode,
        darkModePreference = prefs.darkMode,
        appleModeEnabled = prefs.appleModeEnabled,
        highContrast = prefs.highContrastKeys
    ) {
        val navBarBottom = WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding()
        val langLabel = resolveVoiceLanguageBadge(prefs)
        Surface(color = MaterialTheme.colorScheme.background) {
            Column(modifier = Modifier.fillMaxWidth()) {
                HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.55f))
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(start = 16.dp, top = 12.dp, end = 16.dp, bottom = 18.dp + navBarBottom)
                ) {
                    Surface(
                        shape = RoundedCornerShape(24.dp),
                        color = MaterialTheme.colorScheme.surfaceContainerHigh,
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Column(
                            modifier = Modifier.padding(horizontal = 16.dp, vertical = 14.dp),
                            verticalArrangement = Arrangement.spacedBy(12.dp)
                        ) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Surface(
                                    shape = RoundedCornerShape(999.dp),
                                    color = MaterialTheme.colorScheme.secondaryContainer.copy(alpha = 0.85f),
                                    modifier = Modifier.clickable(onClick = onToggleMultilingual)
                                ) {
                                    Row(
                                        modifier = Modifier.padding(horizontal = 9.dp, vertical = 4.dp),
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(4.dp)
                                    ) {
                                        Icon(
                                            imageVector = if (state.isCloud) Icons.Rounded.CloudUpload else Icons.Rounded.Lock,
                                            contentDescription = null,
                                            tint = MaterialTheme.colorScheme.onSecondaryContainer,
                                            modifier = Modifier.size(12.dp)
                                        )
                                        val badgePrefix = if (state.isCloud) {
                                            state.providerLabel ?: "Cloud"
                                        } else {
                                            stringResource(R.string.voice_badge_local)
                                        }
                                        Text(
                                            text = "$badgePrefix · $langLabel",
                                            fontSize = 11.sp,
                                            fontWeight = FontWeight.SemiBold,
                                            color = MaterialTheme.colorScheme.onSecondaryContainer,
                                            maxLines = 1
                                        )
                                    }
                                }
                                Surface(
                                    shape = RoundedCornerShape(999.dp),
                                    color = MaterialTheme.colorScheme.surfaceContainerHighest,
                                    modifier = Modifier.clickable(role = Role.Button, onClick = onCycleVoiceStyle)
                                ) {
                                    Text(
                                        text = stringResource(resolveVoiceStyleChipResId(prefs.voiceMode)),
                                        fontSize = 11.sp,
                                        fontWeight = FontWeight.SemiBold,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        maxLines = 1,
                                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp)
                                    )
                                }
                                if (state.phase == VoiceImePhase.LISTENING || state.phase == VoiceImePhase.PROCESSING) {
                                    Text(
                                        text = formatVoiceElapsed(state.elapsedSeconds),
                                        style = MaterialTheme.typography.labelLarge,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }
                                Spacer(modifier = Modifier.weight(1f))
                                TextButton(onClick = onSwitchKeyboard) {
                                    Icon(
                                        imageVector = Icons.Rounded.Keyboard,
                                        contentDescription = null,
                                        modifier = Modifier.size(16.dp)
                                    )
                                    Spacer(modifier = Modifier.width(6.dp))
                                    Text(stringResource(R.string.voice_ime_switch_keyboard))
                                }
                            }

                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(12.dp),
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                VoiceWaveform(
                                    rmsDb = state.rmsDb,
                                    isListening = state.phase == VoiceImePhase.LISTENING,
                                    allowAnimation = !prefs.incognitoMode || state.phase == VoiceImePhase.LISTENING
                                )
                                Text(
                                    text = state.status,
                                    style = MaterialTheme.typography.bodyMedium,
                                    fontWeight = FontWeight.Medium,
                                    color = if (state.phase == VoiceImePhase.ERROR) {
                                        MaterialTheme.colorScheme.error
                                    } else {
                                        MaterialTheme.colorScheme.onSurface
                                    },
                                    maxLines = 3,
                                    overflow = TextOverflow.Ellipsis,
                                    modifier = Modifier.weight(1f)
                                )
                            }

                            if (state.phase == VoiceImePhase.IDLE) {
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    listOf(
                                        "," to ", ",
                                        "." to ". ",
                                        "?" to "? ",
                                        "!" to "! ",
                                        "↵" to "\n"
                                    ).forEach { (label, commit) ->
                                        Surface(
                                            shape = RoundedCornerShape(12.dp),
                                            color = MaterialTheme.colorScheme.surfaceContainerHighest,
                                            modifier = Modifier
                                                .weight(1f)
                                                .height(34.dp)
                                                .clickable(role = Role.Button) { onInsertQuickToken(commit) }
                                        ) {
                                            Row(
                                                horizontalArrangement = Arrangement.Center,
                                                verticalAlignment = Alignment.CenterVertically
                                            ) {
                                                Text(
                                                    text = label,
                                                    fontSize = 14.sp,
                                                    fontWeight = FontWeight.SemiBold,
                                                    color = MaterialTheme.colorScheme.onSurface
                                                )
                                            }
                                        }
                                    }
                                }
                            }

                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(6.dp),
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                if (state.phase == VoiceImePhase.LISTENING || state.phase == VoiceImePhase.PROCESSING) {
                                    FilledTonalIconButton(
                                        onClick = onCancelCapture,
                                        shape = CircleShape,
                                        modifier = Modifier.size(46.dp)
                                    ) {
                                        Icon(
                                            imageVector = Icons.Rounded.Close,
                                            contentDescription = stringResource(R.string.btn_cancel)
                                        )
                                    }
                                } else if (state.canUndo) {
                                    FilledTonalIconButton(
                                        onClick = onUndoLastDictation,
                                        shape = CircleShape,
                                        modifier = Modifier.size(46.dp)
                                    ) {
                                        Icon(
                                            imageVector = Icons.AutoMirrored.Rounded.Undo,
                                            contentDescription = stringResource(R.string.btn_undo)
                                        )
                                    }
                                }
                                Button(
                                    onClick = onToggleCapture,
                                    enabled = !state.isProcessing,
                                    shape = RoundedCornerShape(999.dp),
                                    modifier = Modifier
                                        .weight(1f)
                                        .height(46.dp)
                                ) {
                                    when (state.phase) {
                                        VoiceImePhase.PROCESSING -> {
                                            CircularProgressIndicator(
                                                modifier = Modifier.size(18.dp),
                                                strokeWidth = 2.dp,
                                                color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.7f)
                                            )
                                            Spacer(modifier = Modifier.width(8.dp))
                                            Text(stringResource(R.string.voice_service_processing), maxLines = 1)
                                        }
                                        VoiceImePhase.LISTENING -> {
                                            Icon(
                                                imageVector = Icons.Rounded.Stop,
                                                contentDescription = null,
                                                modifier = Modifier.size(18.dp)
                                            )
                                            Spacer(modifier = Modifier.width(6.dp))
                                            Text(stringResource(voiceImeMicLabelRes(true)), maxLines = 1)
                                        }
                                        else -> {
                                            Icon(
                                                imageVector = Icons.Rounded.Mic,
                                                contentDescription = null,
                                                modifier = Modifier.size(18.dp)
                                            )
                                            Spacer(modifier = Modifier.width(6.dp))
                                            Text(stringResource(voiceImeMicLabelRes(false)), maxLines = 1)
                                        }
                                    }
                                }
                                IconButton(onClick = onBackspace, modifier = Modifier.size(40.dp)) {
                                    Icon(
                                        imageVector = Icons.AutoMirrored.Rounded.Backspace,
                                        contentDescription = stringResource(R.string.cd_delete),
                                        tint = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }
                                val actionIcon = when (state.editorActionKind) {
                                    VoiceEditorActionKind.SEND -> Icons.AutoMirrored.Rounded.Send
                                    VoiceEditorActionKind.SEARCH -> Icons.Rounded.Search
                                    VoiceEditorActionKind.RETURN -> Icons.AutoMirrored.Rounded.KeyboardReturn
                                }
                                FilledTonalIconButton(
                                    onClick = onPerformEditorAction,
                                    shape = CircleShape,
                                    modifier = Modifier.size(42.dp)
                                ) {
                                    Icon(
                                        imageVector = actionIcon,
                                        contentDescription = stringResource(R.string.cd_enter)
                                    )
                                }
                                IconButton(onClick = onOpenSettings, modifier = Modifier.size(38.dp)) {
                                    Icon(
                                        imageVector = Icons.Rounded.Settings,
                                        contentDescription = stringResource(R.string.settings_title),
                                        tint = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}
