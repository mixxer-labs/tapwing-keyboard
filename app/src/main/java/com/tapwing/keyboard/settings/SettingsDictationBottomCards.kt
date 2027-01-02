// SPDX-License-Identifier: MIT

package com.tapwing.keyboard.settings

import androidx.compose.foundation.lazy.LazyListScope

import android.Manifest
import android.app.ActivityManager
import android.content.pm.PackageManager
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.Star
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.tapwing.keyboard.R
import com.tapwing.keyboard.ai.AiModelCatalog
import com.tapwing.keyboard.ai.CloudProviderPolicy
import com.tapwing.keyboard.ai.DistributionCapabilities
import com.tapwing.keyboard.ai.LocalModelCatalog
import com.tapwing.keyboard.ai.LocalModelManager
import com.tapwing.keyboard.ai.LocalModelSpec
import com.tapwing.keyboard.ai.ModelInstallState
import com.tapwing.keyboard.data.AiProviderType
import com.tapwing.keyboard.data.SilenceAutoStop
import com.tapwing.keyboard.data.SecureKeyStorage
import com.tapwing.keyboard.data.TapwingPrefs
import com.tapwing.keyboard.data.VoiceEngineMode
import com.tapwing.keyboard.stt.SttPipelineMode
import com.tapwing.keyboard.ui.theme.TapwingMotion
import com.tapwing.keyboard.voice.CloudSpeechProvider
import com.tapwing.keyboard.voice.DictationSetupAdvisor
import com.tapwing.keyboard.voice.TapwingVoiceController
import kotlinx.coroutines.launch

/** One selectable row of the simple speech-recognition / cleanup choosers. */
@Composable
internal fun SimpleModeRow(
    title: String,
    subtitle: String,
    selected: Boolean,
    onClick: () -> Unit
) {
    Row(
        modifier = Modifier.fillMaxWidth().clickable(onClick = onClick).padding(horizontal = 16.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(
                text = title,
                fontSize = 15.sp,
                fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Medium,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            Text(text = subtitle, fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        if (selected) {
            Icon(
                imageVector = Icons.Rounded.Check,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.primary,
                modifier = Modifier.size(20.dp)
            )
        }
    }
}

@Composable
internal fun CreatorRecommendationCard() {
    Column {
        AppleSectionHeader(stringResource(R.string.voice_creator_pick_title))
        AppleGroupedSurface {
            Column(
                modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 12.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Star,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.size(18.dp)
                    )
                    Text(
                        text = stringResource(R.string.voice_creator_pick_offline),
                        fontSize = 13.sp,
                        color = MaterialTheme.colorScheme.onSurface
                    )
                }
                Text(
                    text = stringResource(R.string.voice_creator_pick_cleanup),
                    fontSize = 12.sp,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Text(
                    text = stringResource(R.string.voice_creator_pick_dict),
                    fontSize = 12.sp,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }
    }
}

internal fun LazyListScope.voiceLangAndSilenceSections(
    prefs: TapwingPrefs,
    onUpdatePrefs: ((TapwingPrefs) -> TapwingPrefs) -> Unit,
    onOpenLanguages: () -> Unit,
    onOpenDictionary: () -> Unit
) {
    item {
        Column {
            AppleSectionHeader(stringResource(R.string.voice_consumer_lang_dict_header))
            AppleGroupedSurface {
                MinimalToggleRow(
                    stringResource(R.string.voice_multilingual_dictation),
                    prefs.voiceMultilingualCodeSwitching
                ) { enabled ->
                    onUpdatePrefs {
                        it.copy(
                            voiceMultilingualCodeSwitching = enabled,
                            voiceStrictLanguageLock = if (enabled) false else it.voiceStrictLanguageLock
                        )
                    }
                }
                AppleHairlineDivider(startIndent = 16.dp)
                MinimalActionRow(stringResource(R.string.nav_languages_short), MaterialTheme.colorScheme.primary, onClick = onOpenLanguages)
                AppleHairlineDivider(startIndent = 16.dp)
                MinimalActionRow(stringResource(R.string.nav_dictionary_short), MaterialTheme.colorScheme.primary, onClick = onOpenDictionary)
            }
            AppleSectionFooter(stringResource(R.string.voice_dialect_text_only_note))
        }
    }

    item {
        Column {
            AppleSectionHeader(stringResource(R.string.voice_silence_autostop))
            val silenceOptions = listOf(
                SilenceAutoStop.OFF to R.string.voice_silence_short_off,
                SilenceAutoStop.SECONDS_3 to R.string.voice_silence_short_3s,
                SilenceAutoStop.SECONDS_6 to R.string.voice_silence_short_6s,
                SilenceAutoStop.SECONDS_10 to R.string.voice_silence_short_10s
            )
            SingleChoiceSegmentedButtonRow(
                modifier = Modifier.fillMaxWidth()
            ) {
                silenceOptions.forEachIndexed { index, (option, labelRes) ->
                    val selected = prefs.voiceSilenceAutoStop == option
                    SegmentedButton(
                        selected = selected,
                        onClick = { onUpdatePrefs { it.copy(voiceSilenceAutoStop = option) } },
                        shape = SegmentedButtonDefaults.itemShape(index = index, count = silenceOptions.size),
                        colors = SegmentedButtonDefaults.colors(
                            activeContainerColor = MaterialTheme.colorScheme.primaryContainer,
                            activeContentColor = MaterialTheme.colorScheme.onPrimaryContainer
                        ),
                        contentPadding = PaddingValues(horizontal = 4.dp, vertical = 0.dp)
                    ) {
                        Text(
                            text = stringResource(labelRes),
                            fontSize = 13.sp,
                            fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Medium,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }
            }
            AppleSectionFooter(stringResource(R.string.voice_silence_autostop_desc))
        }
    }

    item {
        val context = androidx.compose.ui.platform.LocalContext.current
        Column {
            AppleSectionHeader(stringResource(R.string.voice_system_integration_header))
            AppleGroupedSurface {
                MinimalActionRow(
                    title = stringResource(R.string.voice_system_ime_title),
                    textColor = MaterialTheme.colorScheme.primary
                ) {
                    try {
                        context.startActivity(
                            android.content.Intent(android.provider.Settings.ACTION_INPUT_METHOD_SETTINGS)
                                .addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK)
                        )
                    } catch (_: Exception) {
                        // Ignore when the host ROM exposes no input method settings screen.
                    }
                }
                AppleHairlineDivider(startIndent = 16.dp)
                MinimalActionRow(
                    title = stringResource(R.string.voice_system_recog_title),
                    textColor = MaterialTheme.colorScheme.primary
                ) {
                    try {
                        context.startActivity(
                            android.content.Intent(android.provider.Settings.ACTION_VOICE_INPUT_SETTINGS)
                                .addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK)
                        )
                    } catch (_: Exception) {
                        // Ignore when the host ROM exposes no voice input settings screen.
                    }
                }
            }
            AppleSectionFooter(stringResource(R.string.voice_system_integration_footer))
        }
    }
}
