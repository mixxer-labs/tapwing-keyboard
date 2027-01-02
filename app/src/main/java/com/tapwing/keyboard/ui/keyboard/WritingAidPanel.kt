// SPDX-License-Identifier: MIT

package com.tapwing.keyboard.ui.keyboard

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.automirrored.rounded.Send
import androidx.compose.material.icons.rounded.AutoFixHigh
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.CloudUpload
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.tapwing.keyboard.R
import com.tapwing.keyboard.ai.DiffOp
import com.tapwing.keyboard.ai.WritingAction
import com.tapwing.keyboard.ai.WritingDiffHighlighter
import com.tapwing.keyboard.ai.WritingToolsOutput
import com.tapwing.keyboard.data.TapwingPrefs
import com.tapwing.keyboard.ui.theme.LocalTapwingKeyboardColors

@Composable
fun WritingToolsPanel(
    prefs: TapwingPrefs,
    sourceText: String,
    output: WritingToolsOutput?,
    isLoading: Boolean,
    selectedAction: WritingAction?,
    activeCloudLabel: String? = null,
    onBack: () -> Unit,
    onRunAction: (WritingAction) -> Unit,
    onApplyResult: (String) -> Unit,
    onUndoApplied: () -> Unit,
    onRunCustomInstruction: ((String) -> Unit)? = null
) {
    val kbColors = LocalTapwingKeyboardColors.current
    var customInstruction by remember { mutableStateOf("") }

    val actions = listOf(
        WritingAction.PROOFREAD to stringResource(R.string.action_proofread),
        WritingAction.BULLET_LIST to stringResource(R.string.action_bullet_list),
        WritingAction.PROFESSIONAL to stringResource(R.string.action_professional),
        WritingAction.CASUAL to stringResource(R.string.action_casual),
        WritingAction.CONCISE to stringResource(R.string.action_concise),
        WritingAction.EMOTIVE to stringResource(R.string.action_emotive),
        WritingAction.REPHRASE to stringResource(R.string.action_rephrase),
        WritingAction.SUMMARIZE to stringResource(R.string.action_summarize),
        WritingAction.TRANSLATE to stringResource(R.string.action_translate)
    )

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 12.dp, vertical = 6.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically
        ) {
            IconButton(onClick = onBack, modifier = Modifier.size(34.dp)) {
                Icon(Icons.AutoMirrored.Rounded.ArrowBack, contentDescription = stringResource(R.string.cd_back), tint = kbColors.keyText)
            }
            Text(
                text = stringResource(R.string.writing_tools_title),
                color = kbColors.keyText,
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.SemiBold,
                modifier = Modifier.weight(1f)
            )
            val usesCloud = !activeCloudLabel.isNullOrBlank()
            Surface(
                shape = RoundedCornerShape(12.dp),
                color = if (usesCloud) kbColors.actionSurface.copy(alpha = 0.28f) else kbColors.cardAltSurface,
                modifier = Modifier.padding(end = if (output != null) 6.dp else 0.dp)
            ) {
                Row(
                    modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    Icon(
                        imageVector = if (usesCloud) Icons.Rounded.CloudUpload else Icons.Rounded.Lock,
                        contentDescription = null,
                        tint = kbColors.keyText,
                        modifier = Modifier.size(12.dp)
                    )
                    Text(
                        text = if (usesCloud) activeCloudLabel.orEmpty() else stringResource(R.string.voice_badge_local),
                        color = kbColors.keyText,
                        fontSize = 11.sp,
                        fontWeight = FontWeight.SemiBold,
                        maxLines = 1
                    )
                }
            }
            if (output != null) {
                Surface(shape = RoundedCornerShape(12.dp), color = kbColors.cardAltSurface) {
                    Text(
                        text = output.badge,
                        color = kbColors.keyText,
                        fontSize = 11.sp,
                        fontWeight = FontWeight.SemiBold,
                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp)
                    )
                }
            }
        }

        Surface(
            shape = RoundedCornerShape(20.dp),
            color = kbColors.keySurface,
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(min = 96.dp, max = 188.dp)
        ) {
            if (sourceText.isBlank()) {
                Column(
                    modifier = Modifier.padding(20.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.Center
                ) {
                    Box(
                        modifier = Modifier
                            .size(48.dp)
                            .clip(CircleShape)
                            .background(kbColors.modifierSurface),
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.AutoFixHigh,
                            contentDescription = null,
                            tint = kbColors.actionSurface,
                            modifier = Modifier.size(24.dp)
                        )
                    }
                    Spacer(Modifier.height(10.dp))
                    Text(
                        text = stringResource(R.string.writing_tools_empty_title),
                        color = kbColors.keyText,
                        fontWeight = FontWeight.SemiBold,
                        fontSize = 15.5.sp,
                        textAlign = TextAlign.Center
                    )
                    Spacer(Modifier.height(4.dp))
                    Text(
                        text = stringResource(R.string.writing_tools_empty_desc),
                        color = kbColors.keyHintText,
                        fontSize = 12.5.sp,
                        textAlign = TextAlign.Center
                    )
                }
            } else {
                Column(
                    modifier = Modifier.padding(12.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    if (isLoading) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            CircularProgressIndicator(
                                modifier = Modifier.size(20.dp),
                                strokeWidth = 2.5.dp,
                                strokeCap = StrokeCap.Round
                            )
                            Text(
                                text = stringResource(R.string.btn_rewriting),
                                color = kbColors.keyHintText,
                                fontSize = 13.sp
                            )
                        }
                    } else {
                        val previewText = output?.rewrittenText?.takeIf { it.isNotBlank() } ?: sourceText
                        val showDiff = output != null && output.rewrittenText.isNotBlank() && output.rewrittenText != sourceText
                        val diffSegments = remember(sourceText, previewText, showDiff) {
                            if (showDiff) WritingDiffHighlighter.diffTokens(sourceText, previewText) else emptyList()
                        }
                        Column(
                            modifier = Modifier
                                .heightIn(max = 120.dp)
                                .verticalScroll(rememberScrollState())
                        ) {
                            if (showDiff && diffSegments.isNotEmpty()) {
                                val annotated = remember(diffSegments, kbColors.keyText) {
                                    buildAnnotatedString {
                                        diffSegments.forEachIndexed { idx, seg ->
                                            if (idx > 0) append(' ')
                                            when (seg.op) {
                                                DiffOp.UNCHANGED -> append(seg.text)
                                                DiffOp.ADDED -> withStyle(
                                                    SpanStyle(
                                                        background = Color(0x332E7D32),
                                                        color = kbColors.keyText,
                                                        fontWeight = FontWeight.SemiBold
                                                    )
                                                ) { append(seg.text) }
                                                DiffOp.REMOVED -> withStyle(
                                                    SpanStyle(
                                                        background = Color(0x2EC62828),
                                                        color = kbColors.keyText.copy(alpha = 0.65f),
                                                        textDecoration = TextDecoration.LineThrough
                                                    )
                                                ) { append(seg.text) }
                                            }
                                        }
                                    }
                                }
                                Text(text = annotated, fontSize = 13.5.sp, lineHeight = 19.sp)
                            } else {
                                Text(
                                    text = previewText,
                                    color = kbColors.keyText,
                                    fontSize = 14.sp
                                )
                            }
                        }
                        if (output?.fallbackNote != null) {
                            Text(
                                text = output.fallbackNote,
                                color = kbColors.keyHintText,
                                fontSize = 11.sp,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    }
                    if (output != null && output.rewrittenText.isNotBlank() && !isLoading) {
                        var hasApplied by remember(output) { mutableStateOf(false) }
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            if (hasApplied) {
                                OutlinedButton(
                                    onClick = {
                                        onUndoApplied()
                                        hasApplied = false
                                    },
                                    modifier = Modifier.weight(1f),
                                    contentPadding = PaddingValues(vertical = 4.dp)
                                ) {
                                    Text(stringResource(R.string.btn_undo), fontSize = 13.sp)
                                }
                            }
                            Button(
                                onClick = {
                                    onApplyResult(output.rewrittenText)
                                    hasApplied = true
                                },
                                modifier = Modifier.weight(1f),
                                contentPadding = PaddingValues(vertical = 4.dp)
                            ) {
                                Icon(Icons.Rounded.Check, contentDescription = null, modifier = Modifier.size(16.dp))
                                Spacer(Modifier.width(4.dp))
                                Text(stringResource(R.string.btn_apply), fontSize = 13.sp)
                            }
                        }
                    }
                }
            }
        }

        if (onRunCustomInstruction != null && sourceText.isNotBlank()) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                OutlinedTextField(
                    value = customInstruction,
                    onValueChange = { customInstruction = it },
                    placeholder = { Text(stringResource(R.string.writing_custom_instruction_hint), fontSize = 12.sp) },
                    singleLine = true,
                    shape = RoundedCornerShape(18.dp),
                    modifier = Modifier.weight(1f)
                )
                IconButton(
                    enabled = customInstruction.isNotBlank() && !isLoading,
                    onClick = {
                        val trimmed = customInstruction.trim()
                        if (trimmed.isNotEmpty()) {
                            onRunCustomInstruction(trimmed)
                        }
                    }
                ) {
                    Icon(
                        imageVector = Icons.AutoMirrored.Rounded.Send,
                        contentDescription = stringResource(R.string.writing_custom_instruction_action),
                        tint = kbColors.actionSurface
                    )
                }
            }
        }

        Box(modifier = Modifier.fillMaxWidth()) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState())
                    .padding(end = 20.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                actions.forEach { (action, label) ->
                    val isSelected = selectedAction == action
                    Surface(
                        shape = RoundedCornerShape(20.dp),
                        color = if (isSelected) kbColors.actionSurface else kbColors.modifierSurface,
                        border = if (isSelected) BorderStroke(1.dp, kbColors.actionSurface) else null,
                        modifier = Modifier
                            .height(36.dp)
                            .clip(RoundedCornerShape(20.dp))
                            .clickable(role = Role.Button) { onRunAction(action) }
                    ) {
                        Box(
                            modifier = Modifier.padding(horizontal = 14.dp),
                            contentAlignment = Alignment.Center
                        ) {
                            Text(
                                text = label,
                                color = if (isSelected) kbColors.actionText else kbColors.modifierText,
                                fontSize = 12.5.sp,
                                fontWeight = if (isSelected) FontWeight.SemiBold else FontWeight.Medium,
                                maxLines = 1
                            )
                        }
                    }
                }
            }
            Box(
                modifier = Modifier
                    .align(Alignment.CenterEnd)
                    .width(24.dp)
                    .height(36.dp)
                    .background(
                        Brush.horizontalGradient(
                            colors = listOf(Color.Transparent, kbColors.boardBackground)
                        )
                    )
            )
        }
    }
}

@Composable
fun WritingToolsOnboardingCard(
    onContinue: () -> Unit,
    onDismiss: () -> Unit
) {
    val kbColors = LocalTapwingKeyboardColors.current
    Surface(
        shape = RoundedCornerShape(topStart = 26.dp, topEnd = 26.dp),
        color = kbColors.cardSurface,
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(
            modifier = Modifier
                .verticalScroll(rememberScrollState())
                .padding(18.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.Start) {
                IconButton(onClick = onDismiss, modifier = Modifier.size(32.dp)) {
                    Icon(
                        Icons.Rounded.Close,
                        contentDescription = stringResource(R.string.cd_close),
                        tint = kbColors.keyHintText
                    )
                }
            }
            Text(
                text = stringResource(R.string.writing_tools_onboarding_title),
                color = kbColors.keyText,
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.SemiBold,
                textAlign = TextAlign.Center
            )
            Text(
                text = stringResource(R.string.writing_tools_onboarding_desc),
                color = kbColors.keyHintText,
                style = MaterialTheme.typography.bodySmall,
                textAlign = TextAlign.Center
            )
            Button(
                onClick = onContinue,
                shape = RoundedCornerShape(24.dp),
                modifier = Modifier.fillMaxWidth()
            ) {
                Text(stringResource(R.string.btn_continue))
            }
        }
    }
}
