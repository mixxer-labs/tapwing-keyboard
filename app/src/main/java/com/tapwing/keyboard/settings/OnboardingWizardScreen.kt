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
import androidx.compose.ui.platform.LocalContext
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
internal fun OnboardingWizardScreen(
    prefs: TapwingPrefs,
    imeEnabled: Boolean,
    imeSelected: Boolean,
    modelManager: LocalModelManager,
    onOpenImeSystemSettings: () -> Unit,
    onShowImePicker: () -> Unit,
    onUpdatePrefs: ((TapwingPrefs) -> TapwingPrefs) -> Unit,
    onOpenDictionaryImport: () -> Unit = {},
    onFinish: () -> Unit
) {
    var step by rememberSaveable {
        mutableIntStateOf(OnboardingFlow.resolveInitialStep(imeEnabled, imeSelected).ordinal)
    }
    var privacyExplainerOrdinal by rememberSaveable {
        mutableIntStateOf(EnableKeyboardExplainerState.NOT_SHOWN.ordinal)
    }
    val privacyExplainerState = EnableKeyboardExplainerState.entries.getOrElse(privacyExplainerOrdinal) {
        EnableKeyboardExplainerState.NOT_SHOWN
    }
    var playgroundState by remember { mutableStateOf(PlaygroundState()) }
    val modelStates by modelManager.states.collectAsState()
    val monotonicClockMs = remember { { System.nanoTime() / 1_000_000L } }

    LaunchedEffect(imeEnabled, imeSelected) {
        val currentStep = OnboardingStep.entries.getOrElse(step) { OnboardingStep.ENABLE_KEYBOARD }
        val next = OnboardingFlow.resolveAutoAdvanceStep(currentStep, imeEnabled, imeSelected)
        if (next.ordinal != step) {
            step = next.ordinal
        }
    }

    Surface(
        modifier = Modifier.fillMaxSize(),
        color = pixelCanvasColor()
    ) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .statusBarsPadding()
                .navigationBarsPadding()
                .padding(horizontal = 20.dp, vertical = 12.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            FlowRow(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalArrangement = Arrangement.spacedBy(4.dp, Alignment.CenterVertically)
            ) {
                Text(
                    text = stringResource(R.string.onboarding_step_fmt, step + 1, OnboardingFlow.TOTAL_STEPS),
                    style = MaterialTheme.typography.labelLarge,
                    color = MaterialTheme.colorScheme.primary,
                    fontWeight = FontWeight.SemiBold,
                    modifier = Modifier.align(Alignment.CenterVertically)
                )
                TextButton(
                    onClick = onFinish,
                    modifier = Modifier.heightIn(min = OnboardingLayoutPolicy.MIN_TOUCH_TARGET_DP.dp)
                ) {
                    Text(stringResource(R.string.onboarding_skip_all))
                }
            }

            LinearProgressIndicator(
                progress = { (step + 1) / OnboardingFlow.TOTAL_STEPS.toFloat() },
                modifier = Modifier
                    .fillMaxWidth()
                    .height(6.dp),
                strokeCap = StrokeCap.Round
            )

            AnimatedContent(
                targetState = step,
                modifier = Modifier.weight(1f),
                label = "onboardingStep"
            ) { currentIdx ->
                val currentStep = OnboardingStep.entries.getOrElse(currentIdx) { OnboardingStep.ENABLE_KEYBOARD }
                Column(
                    modifier = Modifier
                        .fillMaxSize()
                        .verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(14.dp)
                ) {
                    when (currentStep) {
                        OnboardingStep.ENABLE_KEYBOARD -> WizardEnableKeyboardStep(
                            imeEnabled = imeEnabled,
                            showPrivacyExplainer = !imeEnabled &&
                                privacyExplainerState == EnableKeyboardExplainerState.VISIBLE,
                            onEnableClick = {
                                val (nextState, action) = OnboardingFlow.onEnableKeyboardClick(
                                    imeEnabled = imeEnabled,
                                    explainerState = privacyExplainerState
                                )
                                privacyExplainerOrdinal = nextState.ordinal
                                if (action == EnableKeyboardAction.OPEN_SYSTEM_SETTINGS) {
                                    onOpenImeSystemSettings()
                                }
                            },
                            onConfirmPrivacyExplainer = {
                                val (nextState, action) = OnboardingFlow.onConfirmPrivacyExplainer(
                                    privacyExplainerState
                                )
                                privacyExplainerOrdinal = nextState.ordinal
                                if (action == EnableKeyboardAction.OPEN_SYSTEM_SETTINGS) {
                                    onOpenImeSystemSettings()
                                }
                            },
                            onDismissPrivacyExplainer = {
                                privacyExplainerOrdinal = OnboardingFlow.onDismissPrivacyExplainer().ordinal
                            }
                        )
                        OnboardingStep.SELECT_KEYBOARD -> WizardSelectKeyboardStep(
                            imeSelected = imeSelected,
                            onShowImePicker = onShowImePicker
                        )
                        OnboardingStep.READY -> WizardReadyStep(
                            prefs = prefs,
                            modelStates = modelStates,
                            modelManager = modelManager,
                            playgroundState = playgroundState,
                            monotonicClockMs = monotonicClockMs,
                            onPlaygroundStateChange = { playgroundState = it },
                            onUpdatePrefs = onUpdatePrefs,
                            onOpenDictionaryImport = onOpenDictionaryImport
                        )
                    }
                }
            }

            FlowRow(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp, Alignment.End),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                if (step > 0) {
                    OutlinedButton(
                        onClick = { step-- },
                        shape = RoundedCornerShape(999.dp),
                        modifier = Modifier.heightIn(min = OnboardingLayoutPolicy.MIN_TOUCH_TARGET_DP.dp)
                    ) {
                        Text(stringResource(R.string.onboarding_back))
                    }
                }
                if (step < OnboardingFlow.TOTAL_STEPS - 1) {
                    val stepSatisfied = (step == 0 && imeEnabled) || (step == 1 && imeSelected)
                    if (!stepSatisfied) {
                        TextButton(
                            onClick = { step++ },
                            modifier = Modifier.heightIn(min = OnboardingLayoutPolicy.MIN_TOUCH_TARGET_DP.dp)
                        ) {
                            Text(stringResource(R.string.onboarding_skip_step))
                        }
                    }
                    Button(
                        onClick = { step++ },
                        shape = RoundedCornerShape(999.dp),
                        modifier = Modifier.heightIn(min = OnboardingLayoutPolicy.MIN_TOUCH_TARGET_DP.dp)
                    ) {
                        Text(stringResource(R.string.onboarding_next))
                    }
                } else {
                    Button(
                        onClick = onFinish,
                        shape = RoundedCornerShape(999.dp),
                        modifier = Modifier.heightIn(min = OnboardingLayoutPolicy.MIN_TOUCH_TARGET_DP.dp)
                    ) {
                        Text(stringResource(R.string.onboarding_finish))
                    }
                }
            }
        }
    }
}
