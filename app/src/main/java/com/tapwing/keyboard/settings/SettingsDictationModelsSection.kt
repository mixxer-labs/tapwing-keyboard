// SPDX-License-Identifier: GPL-3.0-or-later

package com.tapwing.keyboard.settings

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.platform.LocalLocale
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.tapwing.keyboard.R
import com.tapwing.keyboard.ai.LocalModelCatalog
import com.tapwing.keyboard.ai.LocalModelSpec
import com.tapwing.keyboard.ai.ModelInstallState

/**
 * Curated offline speech model chooser exposing only the 2 supported Sherpa-ONNX models
 * (Parakeet TDT 0.6B Ultra default, FastConformer DE compact) plus an optional cleanup
 * action when retired model files from older versions remain on disk.
 */
@Composable
internal fun DictationLocalModelsSection(
    activeLocale: String,
    selectedSpeechModelId: String,
    bestInstalledSpeechModel: LocalModelSpec?,
    installedSpeechModels: List<LocalModelSpec>,
    modelStates: Map<String, ModelInstallState>,
    legacyRemovedBytes: Long = 0L,
    onCleanupLegacyModels: () -> Unit = {},
    onSelectModelId: (String) -> Unit,
    onDownloadModel: (LocalModelSpec, selectImmediately: Boolean) -> Unit,
    onCancelDownload: (String) -> Unit,
    onDeleteModel: (String) -> Unit,
    onImportModel: (LocalModelSpec) -> Unit,
    onOpenUrl: (String) -> Unit
) {
    val curatedModels = remember(activeLocale) {
        LocalModelCatalog.curatedPrimarySpeechModels(activeLocale)
    }
    val activeSelectedId = bestInstalledSpeechModel?.id ?: selectedSpeechModelId

    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        if (installedSpeechModels.size >= 2) {
            AppleGroupedSurface {
                MinimalDropdownRow(
                    title = stringResource(R.string.voice_active_speech_model),
                    selectedValue = activeSelectedId,
                    options = installedSpeechModels.map { spec ->
                        DropdownOption(
                            value = spec.id,
                            label = spec.displayName.substringBefore(" ("),
                            subtitle = spec.localizedSpeedBadge()
                        )
                    },
                    onSelect = onSelectModelId
                )
            }
        }

        LocalModelCatalogSection(
            title = stringResource(R.string.voice_sherpa_title),
            recommendationNote = stringResource(R.string.voice_sherpa_curated_note),
            models = curatedModels,
            selectedModelId = activeSelectedId,
            states = modelStates,
            onSelectModel = { spec -> onSelectModelId(spec.id) },
            onDownloadModel = { spec -> onDownloadModel(spec, true) },
            onCancelDownload = { spec -> onCancelDownload(spec.id) },
            onDeleteModel = { spec -> onDeleteModel(spec.id) },
            onImportModel = onImportModel,
            onOpenUrl = onOpenUrl,
            showTechnicalDetails = false
        )

        if (legacyRemovedBytes > 0L) {
            val freedMb = (legacyRemovedBytes / 1_048_576L).coerceAtLeast(1L)
            val isGerman = LocalLocale.current.platformLocale.language.equals("de", ignoreCase = true)
            val label = if (isGerman) {
                "Alte Modelle entfernen ($freedMb MB frei)"
            } else {
                "Remove legacy models (free $freedMb MB)"
            }
            AppleGroupedSurface {
                MinimalActionRow(
                    title = label,
                    textColor = androidx.compose.material3.MaterialTheme.colorScheme.primary,
                    onClick = onCleanupLegacyModels
                )
            }
        }
    }
}
