// SPDX-License-Identifier: MIT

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
import androidx.compose.foundation.layout.PaddingValues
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
import androidx.compose.ui.text.style.TextAlign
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

@Composable
internal fun WizardHeaderBlock(
    icon: ImageVector,
    title: String,
    subtitle: String
) {
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Surface(
            shape = RoundedCornerShape(16.dp),
            color = MaterialTheme.colorScheme.primaryContainer,
            modifier = Modifier.size(48.dp)
        ) {
            Icon(
                imageVector = icon,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.onPrimaryContainer,
                modifier = Modifier.padding(12.dp)
            )
        }
        Text(
            text = title,
            style = MaterialTheme.typography.headlineSmall,
            fontWeight = FontWeight.Bold
        )
        Text(
            text = subtitle,
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
    }
}

@Composable
internal fun WizardEnableKeyboardStep(
    imeEnabled: Boolean,
    showPrivacyExplainer: Boolean,
    onEnableClick: () -> Unit,
    onConfirmPrivacyExplainer: () -> Unit,
    onDismissPrivacyExplainer: () -> Unit
) {
    WizardHeaderBlock(
        icon = Icons.Rounded.Keyboard,
        title = stringResource(R.string.onboarding_step1_title),
        subtitle = stringResource(R.string.onboarding_step1_desc)
    )
    PreWarningPrivacyExplainerCard()
    AppleGroupedSurface {
        MinimalActionRow(
            title = if (imeEnabled) {
                stringResource(R.string.onboarding_ime_enabled_done)
            } else {
                stringResource(R.string.setup_enable_tapwing)
            },
            textColor = if (imeEnabled) MaterialTheme.colorScheme.tertiary else MaterialTheme.colorScheme.primary,
            onClick = onEnableClick
        )
    }

    if (showPrivacyExplainer) {
        PreWarningPrivacyExplainerDialog(
            onConfirm = onConfirmPrivacyExplainer,
            onDismiss = onDismissPrivacyExplainer
        )
    }
}

@Composable
internal fun WizardSelectKeyboardStep(
    imeSelected: Boolean,
    onShowImePicker: () -> Unit
) {
    WizardHeaderBlock(
        icon = Icons.Rounded.Keyboard,
        title = stringResource(R.string.onboarding_select_title),
        subtitle = stringResource(R.string.setup_select_tapwing)
    )
    AppleGroupedSurface {
        MinimalActionRow(
            title = if (imeSelected) {
                stringResource(R.string.onboarding_ime_selected_done)
            } else {
                stringResource(R.string.setup_select_tapwing)
            },
            textColor = if (imeSelected) MaterialTheme.colorScheme.tertiary else MaterialTheme.colorScheme.primary,
            onClick = onShowImePicker
        )
    }
    AppleSectionFooter(stringResource(R.string.onboarding_step4_no_cloud_default))
}

internal fun queryDeviceTotalRamGb(context: Context): Int {
    val am = context.getSystemService(ActivityManager::class.java) ?: return OnboardingFlow.DEFAULT_ASSUMED_RAM_GB
    val memInfo = ActivityManager.MemoryInfo()
    am.getMemoryInfo(memInfo)
    if (memInfo.totalMem <= 0L) return OnboardingFlow.DEFAULT_ASSUMED_RAM_GB
    return ((memInfo.totalMem + 512L * 1024L * 1024L) / (1024L * 1024L * 1024L))
        .toInt()
        .coerceAtLeast(1)
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun WizardReadyStep(
    prefs: TapwingPrefs,
    modelStates: Map<String, ModelInstallState>,
    modelManager: LocalModelManager,
    playgroundState: PlaygroundState,
    monotonicClockMs: () -> Long,
    onPlaygroundStateChange: (PlaygroundState) -> Unit,
    onUpdatePrefs: ((TapwingPrefs) -> TapwingPrefs) -> Unit,
    onOpenDictionaryImport: () -> Unit = {}
) {
    val context = LocalContext.current
    val totalRamGb = remember(context) { queryDeviceTotalRamGb(context) }
    val recommended = remember(prefs.activeLocale, totalRamGb) {
        OnboardingFlow.selectRecommendedSpeechModel(
            models = LocalModelCatalog.speechModels,
            totalRamGb = totalRamGb,
            languageCode = prefs.activeLocale
        )
    }
    val isDe = KeyboardLocales.baseLang(prefs.appUiLocale.takeUnless { it == "system" } ?: prefs.activeLocale) == "de"

    WizardHeaderBlock(
        icon = Icons.Rounded.Mic,
        title = stringResource(R.string.onboarding_ready_title),
        subtitle = stringResource(R.string.onboarding_step3_desc)
    )

    if (recommended != null) {
        val modelState = modelStates[recommended.id] ?: ModelInstallState.NotInstalled
        val langTag = KeyboardLocales.baseLang(prefs.activeLocale).uppercase(Locale.ROOT)
        val highlightTag = if (isDe) recommended.highlightTagDe else recommended.highlightTagEn
        val reasonLabel = "$langTag · $totalRamGb GB RAM · ~${recommended.approxSizeMb} MB"

        fun startOfflinePackDownload() {
            onUpdatePrefs { current ->
                TapwingPreferencesRepository.applyConsumerProcessingMode(
                    current.copy(selectedWhisperModelId = recommended.id),
                    VoiceProcessingMode.OFFLINE_ONLY
                )
            }
            modelManager.startDownload(recommended)
        }

        Surface(
            shape = RoundedCornerShape(18.dp),
            color = MaterialTheme.colorScheme.surfaceContainerLow,
            border = BorderStroke(1.5.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.45f)),
            modifier = Modifier.fillMaxWidth()
        ) {
            Column(
                modifier = Modifier.padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                FlowRow(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(4.dp, Alignment.CenterVertically)
                ) {
                    Surface(
                        shape = RoundedCornerShape(999.dp),
                        color = MaterialTheme.colorScheme.primaryContainer
                    ) {
                        Text(
                            text = stringResource(R.string.voice_profile_recommended_tag),
                            style = MaterialTheme.typography.labelSmall,
                            fontWeight = FontWeight.SemiBold,
                            color = MaterialTheme.colorScheme.onPrimaryContainer,
                            modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp)
                        )
                    }
                    Text(
                        text = reasonLabel,
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.align(Alignment.CenterVertically)
                    )
                }
                Text(
                    text = stringResource(
                        if (recommended.supportsMultilingualCodeSwitching) R.string.onboarding_voice_pack_multi_title
                        else R.string.onboarding_voice_pack_compact_title
                    ),
                    fontWeight = FontWeight.SemiBold,
                    fontSize = 16.sp,
                    modifier = Modifier.semantics { heading() }
                )
                if (highlightTag.isNotBlank()) {
                    Text(
                        text = highlightTag,
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.primary
                    )
                }
                Text(
                    text = if (isDe) recommended.summaryDe else recommended.summaryEn,
                    fontSize = 13.sp,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                when (modelState) {
                    is ModelInstallState.Installed -> {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.CheckCircle,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.primary
                            )
                            Text(
                                text = stringResource(R.string.onboarding_model_installed),
                                fontWeight = FontWeight.Medium,
                                color = MaterialTheme.colorScheme.primary
                            )
                        }
                    }
                    is ModelInstallState.Downloading -> {
                        LinearProgressIndicator(
                            progress = { modelState.progress.coerceIn(0f, 1f) },
                            modifier = Modifier.fillMaxWidth(),
                            strokeCap = StrokeCap.Round
                        )
                        OutlinedButton(
                            onClick = { modelManager.cancelDownload(recommended.id) },
                            shape = RoundedCornerShape(999.dp)
                        ) {
                            Text(stringResource(R.string.btn_cancel))
                        }
                    }
                    is ModelInstallState.Extracting -> {
                        LinearProgressIndicator(
                            progress = { modelState.progress.coerceIn(0f, 1f) },
                            modifier = Modifier.fillMaxWidth(),
                            strokeCap = StrokeCap.Round
                        )
                        Text(
                            text = stringResource(R.string.onboarding_model_extracting),
                            fontSize = 12.sp,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    is ModelInstallState.Error -> {
                        Text(
                            text = modelState.message,
                            fontSize = 12.sp,
                            color = MaterialTheme.colorScheme.error
                        )
                        Button(
                            onClick = ::startOfflinePackDownload,
                            shape = RoundedCornerShape(999.dp)
                        ) {
                            Icon(Icons.Rounded.Download, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(Modifier.size(6.dp))
                            Text(stringResource(R.string.onboarding_model_download_fmt, recommended.approxSizeMb))
                        }
                    }
                    ModelInstallState.NotInstalled -> {
                        Button(
                            onClick = ::startOfflinePackDownload,
                            shape = RoundedCornerShape(999.dp)
                        ) {
                            Icon(Icons.Rounded.Download, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(Modifier.size(6.dp))
                            Text(stringResource(R.string.onboarding_model_download_fmt, recommended.approxSizeMb))
                        }
                    }
                }
            }
        }
    }

    // Compact switching helper inside step 3 (keeps TOTAL_STEPS == 3: Import, Sprachen, Testfeld).
    val density = LocalDensity.current
    val screenWidthDp = LocalConfiguration.current.screenWidthDp.toFloat()
    val langColumns = OnboardingLayoutPolicy.resolveLanguagePillColumns(
        fontScale = density.fontScale,
        availableWidthDp = screenWidthDp
    )
    val quickLocales = listOf("de" to "DE", "en" to "EN", "es" to "ES", "fr" to "FR")
    Surface(
        shape = RoundedCornerShape(18.dp),
        color = MaterialTheme.colorScheme.surfaceContainerLow,
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(
            modifier = Modifier.padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            quickLocales.chunked(langColumns).forEach { rowLocales ->
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    rowLocales.forEach { (code, label) ->
                        val active = KeyboardLocales.baseLang(prefs.activeLocale) == code
                        val pillPadding = PaddingValues(horizontal = 6.dp, vertical = 8.dp)
                        if (active) {
                            Button(
                                onClick = { onUpdatePrefs { it.copy(activeLocale = code) } },
                                shape = RoundedCornerShape(999.dp),
                                contentPadding = pillPadding,
                                modifier = Modifier
                                    .weight(1f)
                                    .heightIn(min = OnboardingLayoutPolicy.MIN_TOUCH_TARGET_DP.dp)
                            ) { Text(label, maxLines = 1) }
                        } else {
                            OutlinedButton(
                                onClick = {
                                    onUpdatePrefs { p ->
                                        val nextEnabled = if (code in p.enabledLocales) p.enabledLocales else p.enabledLocales + code
                                        p.copy(activeLocale = code, enabledLocales = nextEnabled)
                                    }
                                },
                                shape = RoundedCornerShape(999.dp),
                                contentPadding = pillPadding,
                                modifier = Modifier
                                    .weight(1f)
                                    .heightIn(min = OnboardingLayoutPolicy.MIN_TOUCH_TARGET_DP.dp)
                            ) { Text(label, maxLines = 1) }
                        }
                    }
                }
            }
            OutlinedButton(
                onClick = onOpenDictionaryImport,
                shape = RoundedCornerShape(24.dp),
                contentPadding = PaddingValues(horizontal = 16.dp, vertical = 10.dp),
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(min = OnboardingLayoutPolicy.MIN_TOUCH_TARGET_DP.dp)
            ) {
                Column(
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(2.dp)
                ) {
                    Text(
                        text = stringResource(R.string.onboarding_import_dict_btn),
                        fontWeight = FontWeight.SemiBold,
                        textAlign = TextAlign.Center
                    )
                    Text(
                        text = stringResource(R.string.onboarding_import_dict_desc),
                        fontSize = 11.sp,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        textAlign = TextAlign.Center
                    )
                }
            }
        }
    }

    GuidedPlaygroundCard(
        state = playgroundState,
        monotonicClockMs = monotonicClockMs,
        onStateChange = onPlaygroundStateChange
    )

    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        Icon(
            imageVector = Icons.Rounded.CloudOff,
            contentDescription = null,
            tint = MaterialTheme.colorScheme.primary,
            modifier = Modifier.size(18.dp)
        )
        Text(
            text = stringResource(R.string.onboarding_step4_no_cloud_default),
            fontSize = 12.sp,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
    }
}
