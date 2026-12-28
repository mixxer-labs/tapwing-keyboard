// SPDX-License-Identifier: GPL-3.0-or-later

package com.tapwing.keyboard.settings

import android.content.ClipData
import android.content.ClipboardManager
import android.os.Build
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.OpenInNew
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.rounded.Key
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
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
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.res.stringResource
import com.tapwing.keyboard.R
import com.tapwing.keyboard.ui.theme.TapwingMotion
import com.tapwing.keyboard.ai.AiModelCatalog
import com.tapwing.keyboard.ai.CloudProviderPolicy
import com.tapwing.keyboard.ai.GeminiNanoClient
import com.tapwing.keyboard.ai.LocalModelCatalog
import com.tapwing.keyboard.ai.LocalModelManager
import com.tapwing.keyboard.ai.LocalModelSpec
import com.tapwing.keyboard.ai.ModelInstallState
import com.tapwing.keyboard.ai.NanoAvailability
import com.tapwing.keyboard.data.AiProviderType
import com.tapwing.keyboard.data.SecureKeyStorage
import com.tapwing.keyboard.data.TapwingPrefs
import java.io.File
import com.tapwing.keyboard.ui.keyboard.icon
import com.tapwing.keyboard.ui.keyboard.title
import kotlinx.coroutines.launch

internal enum class WritingAidMode {
    RULES,
    LOCAL_LLM,
    CLOUD
}

@Composable
internal fun WritingAidAdvancedCard(
    prefs: TapwingPrefs,
    activeMode: WritingAidMode,
    cloudProviders: List<AiProviderType>,
    secureKeyStorage: SecureKeyStorage,
    bestInstalledLlm: Pair<LocalModelSpec, File>?,
    advancedExpanded: Boolean,
    onToggleExpanded: () -> Unit,
    onUpdatePrefs: ((TapwingPrefs) -> TapwingPrefs) -> Unit,
    onRequestConsent: (AiProviderType, () -> Unit) -> Unit
) {
    AppleGroupedSurface {
        SettingsDisclosure(stringResource(R.string.wa_advanced), advancedExpanded) {
            onToggleExpanded()
        }
        AnimatedVisibility(
            visible = advancedExpanded,
            enter = expandVertically(TapwingMotion.defaultSpatial()) +
                fadeIn(TapwingMotion.fastEffects()),
            exit = shrinkVertically(TapwingMotion.fastSpatial()) +
                fadeOut(TapwingMotion.fastEffects())
        ) {
            Column {
                AppleHairlineDivider(startIndent = 16.dp)
                val fallbackOptions = listOf(
                    DropdownOption(AiProviderType.LOCAL_RULES, stringResource(R.string.wa_mode_instant)),
                    DropdownOption(AiProviderType.LOCAL_LLM, stringResource(R.string.wa_mode_local_ai))
                ) + cloudProviders.filter { secureKeyStorage.hasKey(it) || it == prefs.aiFallbackProvider }.map {
                    DropdownOption(it, it.localizedLabel())
                }
                MinimalDropdownRow(
                    title = stringResource(R.string.settings_fallback_provider),
                    selectedValue = prefs.aiFallbackProvider,
                    options = fallbackOptions.distinctBy { it.value },
                    onSelect = { prov ->
                        val defFallbackModel = if (prov == AiProviderType.LOCAL_LLM) {
                            bestInstalledLlm?.first?.id ?: prefs.selectedLlmModelId
                        } else if (CloudProviderPolicy.isCloudProvider(prov)) {
                            AiModelCatalog.defaultTextModelFor(prov)
                        } else {
                            ""
                        }
                        val applyFallback = {
                            onUpdatePrefs {
                                val updatedConsent = if (CloudProviderPolicy.isCloudProvider(prov)) {
                                    it.consentedCloudProviders + prov.name
                                } else {
                                    it.consentedCloudProviders
                                }
                                it.copy(
                                    aiFallbackProvider = prov,
                                    aiFallbackModel = defFallbackModel,
                                    consentedCloudProviders = updatedConsent
                                )
                            }
                        }
                        if (!CloudProviderPolicy.isCloudProvider(prov) ||
                            CloudProviderPolicy.hasConsent(prefs.consentedCloudProviders, prov)
                        ) {
                            applyFallback()
                        } else {
                            onRequestConsent(prov, applyFallback)
                        }
                    }
                )
                if (activeMode == WritingAidMode.CLOUD) {
                    AppleHairlineDivider(startIndent = 16.dp)
                    var customModelDraft by remember(prefs.aiModel) { mutableStateOf(prefs.aiModel) }
                    var customModelSaved by remember { mutableStateOf(false) }
                    val modelValidation = SettingsInputValidator.validateCustomModelId(customModelDraft)
                    Column(
                        modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        Text(
                            text = stringResource(R.string.wa_custom_model_id),
                            fontSize = 12.sp,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        AppleInlineField(
                            value = customModelDraft,
                            onValueChange = {
                                customModelDraft = it
                                customModelSaved = false
                            },
                            placeholder = AiModelCatalog.defaultTextModelFor(prefs.aiProvider)
                        )
                        if (modelValidation is ValidationResult.Error) {
                            Text(
                                text = modelValidation.reason.localizedMessage(),
                                fontSize = 12.sp,
                                color = MaterialTheme.colorScheme.error
                            )
                        } else if (customModelSaved) {
                            Text(
                                text = stringResource(R.string.settings_saved_short),
                                fontSize = 12.sp,
                                color = MaterialTheme.colorScheme.primary
                            )
                        }
                        Button(
                            onClick = {
                                val resolved = customModelDraft.trim()
                                    .ifBlank { AiModelCatalog.defaultTextModelFor(prefs.aiProvider) }
                                onUpdatePrefs { it.copy(aiModel = resolved) }
                                customModelSaved = true
                            },
                            enabled = modelValidation.isValid && customModelDraft.trim() != prefs.aiModel,
                            shape = RoundedCornerShape(10.dp),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Text(stringResource(R.string.btn_save), fontSize = 13.sp)
                        }
                    }
                }
            }
        }
    }
}

@Composable
internal fun AiModelReference(provider: AiProviderType, model: String = "") {
    val url = AiModelCatalog.modelsUrl(provider) ?: return
    val context = LocalContext.current
    Row(modifier = Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        TextButton(onClick = { context.openSettingsLink(url) }, modifier = Modifier.weight(1f, fill = false)) {
            Icon(Icons.AutoMirrored.Rounded.OpenInNew, contentDescription = null, modifier = Modifier.size(16.dp))
            Spacer(Modifier.width(6.dp))
            Text(stringResource(R.string.ai_model_catalog))
        }
        if (model.isNotBlank()) {
            IconButton(onClick = {
                context.getSystemService(ClipboardManager::class.java)
                    ?.setPrimaryClip(ClipData.newPlainText("Model ID", model.trim()))
                if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) {
                    Toast.makeText(context, R.string.ai_model_copied, Toast.LENGTH_SHORT).show()
                }
            }) {
                Icon(Icons.Rounded.ContentCopy, contentDescription = stringResource(R.string.ai_model_copy))
            }
        }
    }
}
