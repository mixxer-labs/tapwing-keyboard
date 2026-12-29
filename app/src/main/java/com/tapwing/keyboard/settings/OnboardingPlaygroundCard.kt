// SPDX-License-Identifier: GPL-3.0-or-later

package com.tapwing.keyboard.settings

import android.app.ActivityManager
import android.content.Context
import androidx.compose.animation.AnimatedContent
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.CloudOff
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.rounded.Info
import androidx.compose.material.icons.rounded.Keyboard
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material.icons.rounded.Mic
import androidx.compose.material.icons.rounded.PhoneAndroid
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Swipe
import androidx.compose.material.icons.rounded.Timer
import androidx.compose.material.icons.rounded.VerifiedUser
import androidx.compose.material.icons.rounded.VisibilityOff
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import java.util.Locale
import kotlinx.coroutines.delay
import com.tapwing.keyboard.R
import com.tapwing.keyboard.ai.LocalModelCatalog
import com.tapwing.keyboard.ai.LocalModelManager
import com.tapwing.keyboard.ai.LocalModelSpec
import com.tapwing.keyboard.ai.ModelInstallState
import com.tapwing.keyboard.data.KeyboardLocales
import com.tapwing.keyboard.data.TapwingPreferencesRepository
import com.tapwing.keyboard.data.TapwingPrefs
import com.tapwing.keyboard.data.VoiceProcessingMode
import com.tapwing.keyboard.ui.theme.pixelCanvasColor

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun GuidedPlaygroundCard(
    state: PlaygroundState,
    monotonicClockMs: () -> Long,
    onStateChange: (PlaygroundState) -> Unit
) {
    val latestState by rememberUpdatedState(state)
    val latestOnStateChange by rememberUpdatedState(onStateChange)

    LaunchedEffect(state.status, state.startedAtMs) {
        if (state.status != PlaygroundStatus.RUNNING) return@LaunchedEffect
        while (true) {
            val current = latestState
            val ticked = OnboardingPlayground.tick(current, monotonicClockMs())
            if (ticked != current) {
                latestOnStateChange(ticked)
            }
            if (ticked.status != PlaygroundStatus.RUNNING) break
            delay(250L)
        }
    }

    val isCompleted = state.status == PlaygroundStatus.COMPLETED
    val timerContentDesc = if (isCompleted) {
        stringResource(R.string.onboarding_playground_done_badge)
    } else {
        pluralStringResource(
            R.plurals.onboarding_playground_timer_cd,
            state.remainingSeconds,
            state.remainingSeconds
        )
    }

    Surface(
        shape = RoundedCornerShape(24.dp),
        color = MaterialTheme.colorScheme.surfaceContainerLow,
        tonalElevation = 0.dp,
        shadowElevation = 0.dp,
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(
            modifier = Modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            val density = LocalDensity.current
            val screenWidthDp = LocalConfiguration.current.screenWidthDp.toFloat()
            val stackControls = OnboardingLayoutPolicy.shouldStackOnboardingControls(
                fontScale = density.fontScale,
                availableWidthDp = screenWidthDp
            )

            FlowRow(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalArrangement = Arrangement.spacedBy(8.dp, Alignment.CenterVertically)
            ) {
                Row(
                    modifier = Modifier
                        .semantics { heading() }
                        .align(Alignment.CenterVertically),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Icon(
                        imageVector = if (isCompleted) Icons.Rounded.CheckCircle else Icons.Rounded.Timer,
                        contentDescription = null,
                        tint = if (isCompleted) MaterialTheme.colorScheme.tertiary else MaterialTheme.colorScheme.primary,
                        modifier = Modifier.size(20.dp)
                    )
                    Text(
                        text = stringResource(R.string.onboarding_playground_title),
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.SemiBold,
                        color = MaterialTheme.colorScheme.onSurface
                    )
                }
                Surface(
                    shape = RoundedCornerShape(999.dp),
                    color = if (isCompleted) {
                        MaterialTheme.colorScheme.tertiaryContainer
                    } else {
                        MaterialTheme.colorScheme.primaryContainer
                    },
                    modifier = Modifier.semantics { contentDescription = timerContentDesc }
                ) {
                    Text(
                        text = if (isCompleted) {
                            stringResource(R.string.onboarding_playground_done_badge)
                        } else {
                            stringResource(R.string.onboarding_playground_timer_fmt, state.remainingSeconds)
                        },
                        style = MaterialTheme.typography.labelMedium,
                        fontWeight = FontWeight.SemiBold,
                        color = if (isCompleted) {
                            MaterialTheme.colorScheme.onTertiaryContainer
                        } else {
                            MaterialTheme.colorScheme.onPrimaryContainer
                        },
                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp)
                    )
                }
            }

            Text(
                text = if (isCompleted) {
                    stringResource(R.string.onboarding_playground_done_subtitle)
                } else {
                    stringResource(R.string.onboarding_playground_subtitle)
                },
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )

            LinearProgressIndicator(
                progress = { OnboardingPlayground.elapsedProgress(state) },
                modifier = Modifier
                    .fillMaxWidth()
                    .height(6.dp),
                strokeCap = StrokeCap.Round
            )

            if (stackControls) {
                Column(
                    modifier = Modifier.fillMaxWidth(),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    PlaygroundPromptChip(
                        label = stringResource(R.string.onboarding_playground_prompt1_tab),
                        icon = Icons.Rounded.Swipe,
                        isSelected = state.activePrompt == PlaygroundPrompt.SWIPE_OR_TYPE,
                        isDone = PlaygroundPrompt.SWIPE_OR_TYPE in state.completedPrompts,
                        onClick = {
                            onStateChange(
                                OnboardingPlayground.selectPrompt(
                                    state = state,
                                    prompt = PlaygroundPrompt.SWIPE_OR_TYPE,
                                    nowMs = monotonicClockMs()
                                )
                            )
                        },
                        modifier = Modifier.fillMaxWidth()
                    )
                    PlaygroundPromptChip(
                        label = stringResource(R.string.onboarding_playground_prompt2_tab),
                        icon = Icons.Rounded.Mic,
                        isSelected = state.activePrompt == PlaygroundPrompt.DICTATE_SELF_CORRECTION,
                        isDone = PlaygroundPrompt.DICTATE_SELF_CORRECTION in state.completedPrompts,
                        onClick = {
                            onStateChange(
                                OnboardingPlayground.selectPrompt(
                                    state = state,
                                    prompt = PlaygroundPrompt.DICTATE_SELF_CORRECTION,
                                    nowMs = monotonicClockMs()
                                )
                            )
                        },
                        modifier = Modifier.fillMaxWidth()
                    )
                }
            } else {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    PlaygroundPromptChip(
                        label = stringResource(R.string.onboarding_playground_prompt1_tab),
                        icon = Icons.Rounded.Swipe,
                        isSelected = state.activePrompt == PlaygroundPrompt.SWIPE_OR_TYPE,
                        isDone = PlaygroundPrompt.SWIPE_OR_TYPE in state.completedPrompts,
                        onClick = {
                            onStateChange(
                                OnboardingPlayground.selectPrompt(
                                    state = state,
                                    prompt = PlaygroundPrompt.SWIPE_OR_TYPE,
                                    nowMs = monotonicClockMs()
                                )
                            )
                        },
                        modifier = Modifier.weight(1f)
                    )
                    PlaygroundPromptChip(
                        label = stringResource(R.string.onboarding_playground_prompt2_tab),
                        icon = Icons.Rounded.Mic,
                        isSelected = state.activePrompt == PlaygroundPrompt.DICTATE_SELF_CORRECTION,
                        isDone = PlaygroundPrompt.DICTATE_SELF_CORRECTION in state.completedPrompts,
                        onClick = {
                            onStateChange(
                                OnboardingPlayground.selectPrompt(
                                    state = state,
                                    prompt = PlaygroundPrompt.DICTATE_SELF_CORRECTION,
                                    nowMs = monotonicClockMs()
                                )
                            )
                        },
                        modifier = Modifier.weight(1f)
                    )
                }
            }

            val isSwipePrompt = state.activePrompt == PlaygroundPrompt.SWIPE_OR_TYPE
            Surface(
                shape = RoundedCornerShape(16.dp),
                color = MaterialTheme.colorScheme.secondaryContainer.copy(alpha = 0.65f),
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(
                    modifier = Modifier.padding(12.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    Text(
                        text = if (isSwipePrompt) {
                            stringResource(R.string.onboarding_playground_prompt1_title)
                        } else {
                            stringResource(R.string.onboarding_playground_prompt2_title)
                        },
                        style = MaterialTheme.typography.labelLarge,
                        fontWeight = FontWeight.SemiBold,
                        color = MaterialTheme.colorScheme.onSecondaryContainer
                    )
                    Text(
                        text = if (isSwipePrompt) {
                            stringResource(R.string.onboarding_playground_prompt1_body)
                        } else {
                            stringResource(R.string.onboarding_playground_prompt2_body)
                        },
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSecondaryContainer
                    )
                    Surface(
                        shape = RoundedCornerShape(12.dp),
                        color = MaterialTheme.colorScheme.surface,
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Text(
                            text = if (isSwipePrompt) {
                                stringResource(R.string.onboarding_playground_prompt1_sample)
                            } else {
                                stringResource(R.string.onboarding_playground_prompt2_sample)
                            },
                            style = MaterialTheme.typography.bodyMedium,
                            fontWeight = FontWeight.Medium,
                            color = MaterialTheme.colorScheme.onSurface,
                            modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp)
                        )
                    }
                }
            }

            OutlinedTextField(
                value = state.draftFor(state.activePrompt),
                onValueChange = { updated ->
                    onStateChange(
                        OnboardingPlayground.updateDraft(
                            state = state,
                            prompt = state.activePrompt,
                            text = updated,
                            nowMs = monotonicClockMs()
                        )
                    )
                },
                modifier = Modifier.fillMaxWidth(),
                label = { Text(stringResource(R.string.onboarding_test_field_label)) },
                placeholder = {
                    Text(
                        if (isSwipePrompt) {
                            stringResource(R.string.onboarding_playground_prompt1_hint)
                        } else {
                            stringResource(R.string.onboarding_playground_prompt2_hint)
                        }
                    )
                },
                shape = RoundedCornerShape(16.dp)
            )

            if (isCompleted) {
                Surface(
                    shape = RoundedCornerShape(16.dp),
                    color = MaterialTheme.colorScheme.tertiaryContainer,
                    modifier = Modifier
                        .fillMaxWidth()
                        .semantics { liveRegion = LiveRegionMode.Polite }
                ) {
                    Row(
                        modifier = Modifier.padding(12.dp),
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.CheckCircle,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.onTertiaryContainer,
                            modifier = Modifier.size(20.dp)
                        )
                        Column(
                            modifier = Modifier.weight(1f),
                            verticalArrangement = Arrangement.spacedBy(2.dp)
                        ) {
                            Text(
                                text = stringResource(R.string.onboarding_playground_completed_title),
                                style = MaterialTheme.typography.labelLarge,
                                fontWeight = FontWeight.SemiBold,
                                color = MaterialTheme.colorScheme.onTertiaryContainer
                            )
                            Text(
                                text = stringResource(R.string.onboarding_playground_completed_body),
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onTertiaryContainer
                            )
                        }
                    }
                }
            }

            FlowRow(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalArrangement = Arrangement.spacedBy(8.dp, Alignment.CenterVertically)
            ) {
                when (state.status) {
                    PlaygroundStatus.IDLE -> TextButton(
                        onClick = {
                            onStateChange(OnboardingPlayground.start(state, monotonicClockMs()))
                        },
                        modifier = Modifier.heightIn(min = OnboardingLayoutPolicy.MIN_TOUCH_TARGET_DP.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.PlayArrow,
                            contentDescription = null,
                            modifier = Modifier.size(18.dp)
                        )
                        Spacer(Modifier.size(4.dp))
                        Text(stringResource(R.string.onboarding_playground_start))
                    }
                    PlaygroundStatus.RUNNING, PlaygroundStatus.COMPLETED -> TextButton(
                        onClick = {
                            onStateChange(OnboardingPlayground.reset())
                        },
                        modifier = Modifier.heightIn(min = OnboardingLayoutPolicy.MIN_TOUCH_TARGET_DP.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Refresh,
                            contentDescription = null,
                            modifier = Modifier.size(18.dp)
                        )
                        Spacer(Modifier.size(4.dp))
                        Text(stringResource(R.string.onboarding_playground_restart))
                    }
                }

                if (!isCompleted) {
                    FilledTonalButton(
                        onClick = {
                            onStateChange(
                                OnboardingPlayground.completePrompt(
                                    state = state,
                                    prompt = state.activePrompt,
                                    nowMs = monotonicClockMs()
                                )
                            )
                        },
                        shape = RoundedCornerShape(999.dp),
                        modifier = Modifier.heightIn(min = OnboardingLayoutPolicy.MIN_TOUCH_TARGET_DP.dp)
                    ) {
                        Text(
                            if (isSwipePrompt) {
                                stringResource(R.string.onboarding_playground_prompt1_next)
                            } else {
                                stringResource(R.string.onboarding_playground_prompt2_done)
                            }
                        )
                    }
                }
            }
        }
    }
}

@Composable
internal fun PlaygroundPromptChip(
    label: String,
    icon: ImageVector,
    isSelected: Boolean,
    isDone: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    Surface(
        shape = RoundedCornerShape(14.dp),
        color = when {
            isSelected -> MaterialTheme.colorScheme.primaryContainer
            isDone -> MaterialTheme.colorScheme.tertiaryContainer.copy(alpha = 0.7f)
            else -> MaterialTheme.colorScheme.surface
        },
        border = if (isSelected) {
            BorderStroke(1.dp, MaterialTheme.colorScheme.primary)
        } else {
            BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)
        },
        modifier = modifier
            .heightIn(min = OnboardingLayoutPolicy.MIN_TOUCH_TARGET_DP.dp)
            .semantics {
                role = Role.Tab
                selected = isSelected
            }
            .clickable(onClick = onClick)
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 10.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            Icon(
                imageVector = if (isDone) Icons.Rounded.CheckCircle else icon,
                contentDescription = null,
                tint = when {
                    isSelected -> MaterialTheme.colorScheme.onPrimaryContainer
                    isDone -> MaterialTheme.colorScheme.onTertiaryContainer
                    else -> MaterialTheme.colorScheme.onSurfaceVariant
                },
                modifier = Modifier.size(16.dp)
            )
            Text(
                text = label,
                style = MaterialTheme.typography.labelMedium,
                fontWeight = if (isSelected) FontWeight.SemiBold else FontWeight.Medium,
                color = when {
                    isSelected -> MaterialTheme.colorScheme.onPrimaryContainer
                    isDone -> MaterialTheme.colorScheme.onTertiaryContainer
                    else -> MaterialTheme.colorScheme.onSurface
                },
                maxLines = 2,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}
