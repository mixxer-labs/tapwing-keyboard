// SPDX-License-Identifier: MIT

package com.tapwing.keyboard.settings

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.widget.Toast
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.KeyboardArrowRight
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.ExpandMore
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.rounded.Info
import androidx.compose.material.icons.rounded.UnfoldMore
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.material3.TextButton
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import com.tapwing.keyboard.R
import com.tapwing.keyboard.ai.AiModelCatalog
import com.tapwing.keyboard.ai.CloudProviderDisclosure
import com.tapwing.keyboard.ai.LocalModelSpec
import com.tapwing.keyboard.ai.ModelInstallState
import com.tapwing.keyboard.data.AiProviderType
import com.tapwing.keyboard.ui.keyboard.icon
import com.tapwing.keyboard.ui.keyboard.title
import com.tapwing.keyboard.ui.theme.TapwingMotion
import java.io.File
import kotlin.math.roundToInt

@Composable
internal fun AiProviderType.localizedLabel(): String = when (this) {
    AiProviderType.LOCAL_RULES -> stringResource(R.string.provider_local_rules)
    AiProviderType.LOCAL_LLM -> stringResource(R.string.provider_local_llm)
    AiProviderType.GEMINI_NANO -> "Gemini Nano (AICore)"
    AiProviderType.GEMINI_API -> "Google Gemini"
    AiProviderType.GROQ_API -> "Groq (LPU)"
}

@Composable
internal fun AiProviderType.localizedFreeTierSummary(): String = when (this) {
    AiProviderType.GEMINI_API -> stringResource(R.string.freetier_gemini)
    AiProviderType.GROQ_API -> stringResource(R.string.freetier_groq)
    else -> ""
}

@Composable
internal fun CloudProviderDisclosure.localizedSummary(): String = when (provider) {
    AiProviderType.GEMINI_API -> stringResource(R.string.cloud_disc_gemini)
    AiProviderType.GROQ_API -> stringResource(R.string.cloud_disc_groq)
    else -> summaryEn
}

@Composable
internal fun LocalModelSpec.localizedSummary(): String = when (id) {
    "sherpa-fastconformer-de-pc-int8" -> stringResource(R.string.model_sum_fastconformer_de)
    "sherpa-parakeet-ultra-0.6b-int8" -> stringResource(R.string.model_sum_parakeet_ultra)
    "sherpa-streaming-kroko-de-2025" -> stringResource(R.string.model_sum_kroko_de)
    "sherpa-qwen3-asr-0.6b-int8" -> stringResource(R.string.model_sum_qwen3_asr)
    "gemma-4-e2b-it-litertlm" -> stringResource(R.string.model_sum_gemma4_e2b)
    else -> summaryEn
}

@Composable
internal fun LocalModelSpec.localizedSpeedBadge(): String = when (id) {
    "sherpa-fastconformer-de-pc-int8" -> stringResource(R.string.model_spd_025s)
    "sherpa-parakeet-ultra-0.6b-int8" -> stringResource(R.string.model_spd_035s)
    "sherpa-streaming-kroko-de-2025" -> stringResource(R.string.model_spd_live_stream)
    "sherpa-qwen3-asr-0.6b-int8" -> stringResource(R.string.model_spd_qwen3_8gb)
    "gemma-4-e2b-it-litertlm" -> stringResource(R.string.model_spd_audio_llm_6gb)
    else -> speedBadgeEn
}

@Composable
internal fun LocalModelSpec.localizedHighlightTag(): String = when (id) {
    "sherpa-fastconformer-de-pc-int8" -> stringResource(R.string.model_tag_fast_de)
    "sherpa-parakeet-ultra-0.6b-int8" -> stringResource(R.string.model_tag_top_25langs)
    "sherpa-streaming-kroko-de-2025" -> stringResource(R.string.model_tag_live_de)
    "sherpa-qwen3-asr-0.6b-int8" -> stringResource(R.string.model_tag_qwen3_mix)
    "gemma-4-e2b-it-litertlm" -> stringResource(R.string.model_tag_rec_audio_llm)
    else -> highlightTagEn
}

internal fun Context.openSettingsLink(url: String) {
    if (runCatching { startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url))) }.isFailure) {
        Toast.makeText(this, R.string.settings_link_unavailable, Toast.LENGTH_SHORT).show()
    }
}
@Composable
internal fun LocalModelCatalogSection(
    title: String,
    recommendationNote: String,
    models: List<LocalModelSpec>,
    selectedModelId: String,
    states: Map<String, ModelInstallState>,
    onSelectModel: (LocalModelSpec) -> Unit,
    onDownloadModel: (LocalModelSpec) -> Unit,
    onCancelDownload: (LocalModelSpec) -> Unit,
    onDeleteModel: (LocalModelSpec) -> Unit,
    onImportModel: (LocalModelSpec) -> Unit,
    onOpenUrl: (String) -> Unit,
    showTechnicalDetails: Boolean = true
) {
    Column {
        AppleSectionHeader(title)
        AppleGroupedSurface {
            Text(
                text = recommendationNote,
                fontSize = 13.sp,
                color = MaterialTheme.colorScheme.primary,
                fontWeight = FontWeight.Medium,
                modifier = Modifier.padding(horizontal = 16.dp, vertical = 12.dp)
            )
            AppleHairlineDivider(startIndent = 16.dp)
            LocalModelCatalogListContent(
                models = models,
                selectedModelId = selectedModelId,
                states = states,
                onSelectModel = onSelectModel,
                onDownloadModel = onDownloadModel,
                onCancelDownload = onCancelDownload,
                onDeleteModel = onDeleteModel,
                onImportModel = onImportModel,
                onOpenUrl = onOpenUrl,
                showTechnicalDetails = showTechnicalDetails
            )
        }
    }
}
@Composable
internal fun LocalModelCatalogListContent(
    models: List<LocalModelSpec>,
    selectedModelId: String,
    states: Map<String, ModelInstallState>,
    onSelectModel: (LocalModelSpec) -> Unit,
    onDownloadModel: (LocalModelSpec) -> Unit,
    onCancelDownload: (LocalModelSpec) -> Unit,
    onDeleteModel: (LocalModelSpec) -> Unit,
    onImportModel: (LocalModelSpec) -> Unit,
    onOpenUrl: (String) -> Unit,
    showTechnicalDetails: Boolean = true
) {
    var pendingDelete by remember { mutableStateOf<Pair<LocalModelSpec, Long>?>(null) }

    pendingDelete?.let { (spec, sizeMb) ->
        ModelDeleteConfirmationDialog(
            spec = spec,
            sizeMb = sizeMb,
            onConfirm = {
                pendingDelete = null
                onDeleteModel(spec)
            },
            onDismiss = { pendingDelete = null }
        )
    }

    models.forEachIndexed { idx, spec ->
        if (idx > 0) AppleHairlineDivider(startIndent = 16.dp)
        val state = states[spec.id] ?: ModelInstallState.NotInstalled
        val isSelected = selectedModelId == spec.id
        val interaction = remember { MutableInteractionSource() }
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .springPressScale(interaction, enabled = state is ModelInstallState.Installed, pressedScale = 0.986f)
                .clickable(
                    interactionSource = interaction,
                    indication = androidx.compose.material3.ripple(),
                    enabled = state is ModelInstallState.Installed
                ) { onSelectModel(spec) }
                .padding(horizontal = 16.dp, vertical = 12.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Text(
                        text = if (showTechnicalDetails) spec.displayName else spec.displayName.substringBefore(" ("),
                        fontSize = 15.sp,
                        fontWeight = FontWeight.SemiBold,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis
                    )
                    val tag = spec.localizedHighlightTag()
                    if (tag.isNotEmpty()) {
                        Surface(
                            shape = RoundedCornerShape(8.dp),
                            color = if (spec.isRecommended) {
                                MaterialTheme.colorScheme.primary.copy(alpha = 0.14f)
                            } else {
                                MaterialTheme.colorScheme.secondaryContainer.copy(alpha = 0.7f)
                            }
                        ) {
                            Text(
                                text = tag,
                                color = if (spec.isRecommended) MaterialTheme.colorScheme.primary
                                else MaterialTheme.colorScheme.onSecondaryContainer,
                                fontSize = 10.sp,
                                fontWeight = FontWeight.SemiBold,
                                maxLines = 1,
                                modifier = Modifier.padding(horizontal = 7.dp, vertical = 2.dp)
                            )
                        }
                    }
                    val speedBadge = spec.localizedSpeedBadge()
                    val ramToken = "${spec.minRamGb}+ GB RAM"
                    val showRamToken = showTechnicalDetails &&
                        !speedBadge.contains("GB RAM", ignoreCase = true)
                    val showLicenseToken = showTechnicalDetails &&
                        spec.licenseName.isNotEmpty() &&
                        !tag.contains(spec.licenseName.replace('-', ' '), ignoreCase = true) &&
                        !tag.contains(spec.licenseName, ignoreCase = true)
                    val sizeLabel = if (state is ModelInstallState.Installed) {
                        "~${spec.approxSizeMb} MB Download"
                    } else {
                        "~${spec.approxSizeMb} MB"
                    }
                    val metaText = listOfNotNull(
                        speedBadge.takeIf { it.isNotEmpty() },
                        sizeLabel,
                        ramToken.takeIf { showRamToken },
                        spec.licenseName.takeIf { showLicenseToken }
                    ).joinToString(" · ")
                    Text(
                        text = metaText,
                        fontSize = 12.sp,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    if (showTechnicalDetails && (spec.attributionNotice.isNotEmpty() || spec.licenseUrl.isNotEmpty())) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            if (spec.attributionNotice.isNotEmpty()) {
                                Text(
                                    text = spec.attributionNotice,
                                    fontSize = 11.sp,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                    modifier = Modifier.weight(1f, fill = false)
                                )
                            }
                            if (spec.licenseUrl.isNotEmpty()) {
                                Text(
                                    text = stringResource(R.string.model_license_link),
                                    fontSize = 11.sp,
                                    color = MaterialTheme.colorScheme.primary,
                                    modifier = Modifier.clickable { onOpenUrl(spec.licenseUrl) }
                                )
                            }
                        }
                    }
                }
                AnimatedVisibility(
                    visible = isSelected && state is ModelInstallState.Installed,
                    enter = scaleIn(animationSpec = TapwingMotion.fastSpatial()) +
                        fadeIn(animationSpec = TapwingMotion.fastEffects()),
                    exit = scaleOut(animationSpec = TapwingMotion.fastSpatial()) +
                        fadeOut(animationSpec = TapwingMotion.fastEffects())
                ) {
                    Box(
                        modifier = Modifier
                            .size(24.dp)
                            .clip(CircleShape)
                            .background(MaterialTheme.colorScheme.primary.copy(alpha = 0.14f)),
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Check,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.size(16.dp)
                        )
                    }
                }
            }

            if (showTechnicalDetails) {
                Text(
                    text = spec.localizedSummary(),
                    fontSize = 12.sp,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    lineHeight = 16.sp
                )
            }

            when (state) {
                is ModelInstallState.Downloading -> {
                    val animatedProgress by animateFloatAsState(
                        targetValue = state.progress,
                        animationSpec = spring(stiffness = Spring.StiffnessLow),
                        label = "modelDlProgress"
                    )
                    val pct = (state.progress * 100f).roundToInt()
                    val dlMb = state.downloadedBytes / 1_000_000L
                    val totMb = (state.totalBytes / 1_000_000L).coerceAtLeast(1L)
                    LinearProgressIndicator(
                        progress = { animatedProgress },
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(6.dp),
                        strokeCap = StrokeCap.Round,
                        gapSize = 4.dp
                    )
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text("$pct% ($dlMb / $totMb MB)", fontSize = 12.sp)
                        TextButton(onClick = { onCancelDownload(spec) }) {
                            Text(stringResource(R.string.btn_cancel), fontSize = 12.sp)
                        }
                    }
                }
                is ModelInstallState.Extracting -> {
                    val animatedProgress by animateFloatAsState(
                        targetValue = state.progress,
                        animationSpec = spring(stiffness = Spring.StiffnessLow),
                        label = "modelExtractProgress"
                    )
                    LinearProgressIndicator(
                        progress = { animatedProgress },
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(6.dp),
                        strokeCap = StrokeCap.Round,
                        gapSize = 4.dp
                    )
                    Text(
                        text = stringResource(R.string.model_extracting_onnx),
                        fontSize = 12.sp,
                        color = MaterialTheme.colorScheme.primary
                    )
                }
                is ModelInstallState.Installed -> {
                    val mb = (state.sizeBytes / 1_000_000L).coerceAtLeast(1L)
                    val displayMb = if (state.sizeBytes > 0L) mb else spec.approxSizeMb.toLong()
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        if (isSelected && !showTechnicalDetails) {
                            Text(
                                text = stringResource(R.string.model_active_mb, displayMb),
                                fontSize = 12.sp,
                                fontWeight = FontWeight.Medium,
                                color = MaterialTheme.colorScheme.primary,
                                modifier = Modifier.weight(1f)
                            )
                        } else {
                            FilledTonalButton(
                                onClick = { onSelectModel(spec) },
                                shape = CircleShape,
                                modifier = Modifier.weight(1f)
                            ) {
                                Text(
                                    text = if (isSelected) stringResource(R.string.model_active)
                                    else stringResource(R.string.model_use_mb, displayMb),
                                    fontSize = 12.sp
                                )
                            }
                        }
                        IconButton(onClick = { pendingDelete = spec to displayMb }) {
                            Icon(
                                imageVector = Icons.Rounded.DeleteOutline,
                                contentDescription = stringResource(R.string.cd_delete),
                                tint = MaterialTheme.colorScheme.error
                            )
                        }
                    }
                }
                is ModelInstallState.Error -> {
                    Text(
                        text = state.message,
                        fontSize = 12.sp,
                        color = MaterialTheme.colorScheme.error
                    )
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Button(
                            onClick = { onDownloadModel(spec) },
                            shape = CircleShape,
                            modifier = Modifier.weight(1f)
                        ) {
                            Text(stringResource(R.string.model_retry), fontSize = 12.sp)
                        }
                        if (showTechnicalDetails) TextButton(onClick = { onOpenUrl(spec.repoUrl) }) {
                            Text("Repo", fontSize = 12.sp)
                        }
                    }
                }
                ModelInstallState.NotInstalled -> {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Button(
                            onClick = { onDownloadModel(spec) },
                            shape = CircleShape,
                            modifier = Modifier.weight(1f)
                        ) {
                            Icon(Icons.Rounded.Download, contentDescription = null, modifier = Modifier.size(16.dp))
                            Spacer(Modifier.width(4.dp))
                            Text(stringResource(R.string.model_download), fontSize = 12.sp)
                        }
                        if (showTechnicalDetails) FilledTonalButton(
                            onClick = { onImportModel(spec) },
                            shape = CircleShape
                        ) {
                            Text(stringResource(R.string.model_file), fontSize = 12.sp)
                        }
                        if (showTechnicalDetails) TextButton(onClick = { onOpenUrl(spec.repoUrl) }) {
                            Text("Info", fontSize = 12.sp)
                        }
                    }
                }
            }
        }
    }
}
