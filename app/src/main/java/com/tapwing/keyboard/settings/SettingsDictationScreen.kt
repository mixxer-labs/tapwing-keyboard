// SPDX-License-Identifier: MIT

package com.tapwing.keyboard.settings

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

internal data class DictationPrivacyNotice(
    val isCloud: Boolean,
    val providerLabel: String?
)

internal fun resolveDictationPrivacyFooter(
    cloudActive: Boolean,
    providerLabel: String?
): DictationPrivacyNotice = DictationPrivacyNotice(
    isCloud = cloudActive,
    providerLabel = if (cloudActive) providerLabel?.trim()?.takeIf { it.isNotEmpty() } else null
)

@Composable
internal fun VoiceSettingsScreen(
    prefs: TapwingPrefs,
    modelManager: LocalModelManager,
    secureKeyStorage: SecureKeyStorage,
    onOpenWritingTools: () -> Unit,
    onOpenApiKeys: () -> Unit,
    onOpenLanguages: () -> Unit = {},
    onOpenDictionary: () -> Unit = {},
    onUpdatePrefs: ((TapwingPrefs) -> TapwingPrefs) -> Unit
) {
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    val scope = rememberCoroutineScope()
    val modelStates by modelManager.states.collectAsState()
    var pendingImportSpec by remember { mutableStateOf<LocalModelSpec?>(null) }

    var micGranted by remember {
        mutableStateOf(
            ContextCompat.checkSelfPermission(context, Manifest.permission.RECORD_AUDIO) ==
                PackageManager.PERMISSION_GRANTED
        )
    }
    var hasGroqKey by remember { mutableStateOf(secureKeyStorage.hasKey(AiProviderType.GROQ_API)) }
    var hasGeminiKey by remember { mutableStateOf(secureKeyStorage.hasKey(AiProviderType.GEMINI_API)) }

    DisposableEffect(lifecycleOwner, context, secureKeyStorage) {
        fun refreshPermissionAndKeys() {
            micGranted = ContextCompat.checkSelfPermission(context, Manifest.permission.RECORD_AUDIO) ==
                PackageManager.PERMISSION_GRANTED
            hasGroqKey = secureKeyStorage.hasKey(AiProviderType.GROQ_API)
            hasGeminiKey = secureKeyStorage.hasKey(AiProviderType.GEMINI_API)
        }
        refreshPermissionAndKeys()
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) refreshPermissionAndKeys()
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    val micLauncher = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) {
        micGranted = it
    }
    val importModelLauncher = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        val targetSpec = pendingImportSpec
        pendingImportSpec = null
        if (uri != null && targetSpec != null) {
            scope.launch {
                val ok = modelManager.importModelFromUri(targetSpec, uri)
                if (ok) onUpdatePrefs { it.copy(selectedWhisperModelId = targetSpec.id) }
            }
        }
    }

    var advanced by rememberSaveable { mutableStateOf(false) }
    var pendingCloudVoiceConsent by remember { mutableStateOf<Pair<AiProviderType, VoiceEngineMode>?>(null) }
    var pendingCleanupCloudConsent by remember { mutableStateOf<Pair<AiProviderType, String>?>(null) }
    var pendingPipelineConsent by remember { mutableStateOf<Pair<AiProviderType, SttPipelineMode>?>(null) }
    var pendingFallbackCloudConsent by remember { mutableStateOf<Pair<AiProviderType, (AiProviderType) -> Unit>?>(null) }

    val totalRamGb = remember(context) {
        val am = context.getSystemService(ActivityManager::class.java)
        val memInfo = ActivityManager.MemoryInfo()
        if (am != null) {
            am.getMemoryInfo(memInfo)
            ((memInfo.totalMem + 512L * 1024L * 1024L) / (1024L * 1024L * 1024L)).toInt().coerceAtLeast(1)
        } else {
            4
        }
    }
    val bestLocalLlmInstalled = remember(modelStates, prefs.selectedLlmModelId) {
        modelManager.bestInstalledLlmModel(prefs.selectedLlmModelId)
    }
    val bestAudioLlmInstalled = remember(modelStates, prefs.selectedAudioLlmModelId) {
        modelManager.bestInstalledAudioLlmModel(prefs.selectedAudioLlmModelId)
    }
    val setupRecommendation = remember(
        totalRamGb, prefs.activeLocale, prefs.voiceMultilingualCodeSwitching,
        hasGroqKey, hasGeminiKey, bestLocalLlmInstalled, bestAudioLlmInstalled
    ) {
        DictationSetupAdvisor.recommend(
            totalRamGb = totalRamGb,
            locale = prefs.activeLocale,
            multilingual = prefs.voiceMultilingualCodeSwitching,
            hasGroqKey = hasGroqKey,
            hasGeminiKey = hasGeminiKey,
            hasInstalledLocalLlm = bestLocalLlmInstalled != null,
            hasInstalledAudioLlm = bestAudioLlmInstalled != null
        )
    }
    val localAndroidAvailable = remember(context) { TapwingVoiceController.isOnDeviceSpeechAvailable(context) }

    VoiceConsentDialogs(
        pendingCloudVoiceConsent = pendingCloudVoiceConsent,
        pendingFallbackCloudConsent = pendingFallbackCloudConsent,
        pendingCleanupCloudConsent = pendingCleanupCloudConsent,
        pendingPipelineConsent = pendingPipelineConsent,
        localAndroidAvailable = localAndroidAvailable,
        onDismissCloudVoice = { pendingCloudVoiceConsent = null },
        onDismissFallbackCloud = { pendingFallbackCloudConsent = null },
        onDismissCleanupCloud = { pendingCleanupCloudConsent = null },
        onDismissPipeline = { pendingPipelineConsent = null },
        onOpenUrl = { url -> context.openSettingsLink(url) },
        onUpdatePrefs = onUpdatePrefs
    )

    val useLiveCloud = prefs.voiceEngine == VoiceEngineMode.GEMINI_LIVE
    val activeDictProviderType = if (useLiveCloud) AiProviderType.GEMINI_API else prefs.dictationProvider
    val dictationProvider = CloudSpeechProvider.from(activeDictProviderType, prefs.aiCustomEndpoint)
    val keySaved = remember(activeDictProviderType) {
        secureKeyStorage.hasKey(activeDictProviderType) ||
            (dictationProvider != null && secureKeyStorage.readDictationKey(dictationProvider.name).isNotBlank())
    }
    val bestInstalled = remember(modelStates, prefs.selectedWhisperModelId, prefs.activeLocale, prefs.voiceMultilingualCodeSwitching) {
        modelManager.bestInstalledSpeechModel(
            preferredId = prefs.selectedWhisperModelId,
            locale = prefs.activeLocale,
            preferMultilingual = prefs.voiceMultilingualCodeSwitching
        )
    }
    val recommendedForLocale = remember(prefs.activeLocale, prefs.voiceMultilingualCodeSwitching, totalRamGb) {
        DictationSetupAdvisor.recommendedLocalStt(
            locale = prefs.activeLocale,
            multilingual = prefs.voiceMultilingualCodeSwitching,
            totalRamGb = totalRamGb
        )
    }
    val cloudNeedsKey = prefs.voiceEngine.usesCloudAudio && (dictationProvider == null || !keySaved)
    val offlineReady = bestInstalled != null || localAndroidAvailable ||
        (!prefs.voiceEngine.usesCloudAudio && android.speech.SpeechRecognizer.isRecognitionAvailable(context))
    val dictationReady = micGranted && !cloudNeedsKey && (prefs.voiceEngine.usesCloudAudio || offlineReady)

    val simpleVoiceMode = DictationModeMapping.voiceModeFor(prefs)
    val isHybridCloudCleanup = DictationModeMapping.isHybridCloudCleanup(prefs)
    val simpleSttMode = DictationModeMapping.sttModeFor(prefs)
    val simpleCleanupMode = DictationModeMapping.cleanupModeFor(prefs)
    val installedSpeechModels = remember(modelStates) {
        LocalModelCatalog.speechModels.filter { modelStates[it.id] is ModelInstallState.Installed }
    }
    val installedLlmModels = remember(modelStates) {
        LocalModelCatalog.audioLlmModels.filter { modelStates[it.id] is ModelInstallState.Installed }
    }
    var previousInstalledAudioLlmIds by remember { mutableStateOf<Set<String>>(emptySet()) }
    LaunchedEffect(modelStates, prefs.selectedAudioLlmModelId) {
        val currentInstalledAudioIds = LocalModelCatalog.audioLlmModels
            .filter { modelStates[it.id] is ModelInstallState.Installed }
            .map { it.id }
            .toSet()
        val activeId = prefs.selectedAudioLlmModelId
        if (activeId.isNotEmpty() && activeId in previousInstalledAudioLlmIds && activeId !in currentInstalledAudioIds) {
            val fallbackId = LocalModelCatalog.audioLlmModels
                .firstOrNull { it.id in currentInstalledAudioIds }
                ?.id.orEmpty()
            onUpdatePrefs { it.copy(selectedAudioLlmModelId = fallbackId) }
        }
        previousInstalledAudioLlmIds = currentInstalledAudioIds
    }
    val cleanupCloudProviders = remember {
        listOf(
            AiProviderType.GEMINI_API,
            AiProviderType.GROQ_API
        )
    }

    fun selectSimpleVoiceMode(mode: SimpleVoiceMode) {
        if (mode == simpleVoiceMode) return
        when (mode) {
            SimpleVoiceMode.FAST_OFFLINE -> onUpdatePrefs { current ->
                DictationModeMapping.applyVoiceMode(current, SimpleVoiceMode.FAST_OFFLINE)
            }
            SimpleVoiceMode.SMART_OFFLINE_AI -> onUpdatePrefs { current ->
                DictationModeMapping.applyVoiceMode(
                    prefs = current,
                    mode = SimpleVoiceMode.SMART_OFFLINE_AI,
                    localLlmModelId = bestLocalLlmInstalled?.first?.id ?: current.selectedLlmModelId,
                    hasInstalledAudioLlm = bestAudioLlmInstalled != null
                )
            }
            SimpleVoiceMode.CUSTOM_CLOUD_KEY -> {
                val targetProv = DictationModeMapping.preferredCloudProviderFor(
                    prefs = prefs,
                    fallbackProvider = setupRecommendation.recommendedCloudProvider
                )
                val targetModel = if (targetProv == prefs.cleanupProvider && prefs.cleanupModel.isNotBlank()) {
                    prefs.cleanupModel
                } else {
                    AiModelCatalog.defaultTextModelFor(targetProv)
                }
                if (CloudProviderPolicy.isCloudProvider(targetProv) &&
                    !CloudProviderPolicy.hasConsent(prefs.consentedCloudProviders, targetProv)
                ) {
                    pendingCloudVoiceConsent = targetProv to VoiceEngineMode.CLOUD
                } else {
                    onUpdatePrefs { current ->
                        DictationModeMapping.applyVoiceMode(
                            prefs = current,
                            mode = SimpleVoiceMode.CUSTOM_CLOUD_KEY,
                            cloudProvider = targetProv,
                            cloudModel = targetModel
                        )
                    }
                }
            }
        }
    }

    fun selectSimpleCleanup(mode: SimpleCleanupMode) {
        if (mode == simpleCleanupMode) return
        when (mode) {
            SimpleCleanupMode.OFF -> onUpdatePrefs { current ->
                DictationModeMapping.applyCleanupMode(current, mode)
            }
            SimpleCleanupMode.LOCAL -> onUpdatePrefs { current ->
                DictationModeMapping.applyCleanupMode(
                    prefs = current,
                    mode = mode,
                    localLlmModelId = bestLocalLlmInstalled?.first?.id ?: current.selectedLlmModelId
                )
            }
            SimpleCleanupMode.CLOUD -> {
                val targetProv = when {
                    CloudProviderPolicy.isCloudProvider(prefs.cleanupProvider) -> prefs.cleanupProvider
                    hasGeminiKey -> AiProviderType.GEMINI_API
                    CloudProviderPolicy.isCloudProvider(prefs.dictationProvider) -> prefs.dictationProvider
                    else -> setupRecommendation.recommendedCloudProvider
                }
                val targetModel = if (targetProv == prefs.cleanupProvider && prefs.cleanupModel.isNotBlank()) {
                    prefs.cleanupModel
                } else {
                    AiModelCatalog.defaultTextModelFor(targetProv)
                }
                if (!CloudProviderPolicy.hasConsent(prefs.consentedCloudProviders, targetProv)) {
                    pendingCleanupCloudConsent = targetProv to targetModel
                } else {
                    onUpdatePrefs { current ->
                        DictationModeMapping.applyCleanupMode(
                            prefs = current,
                            mode = mode,
                            cloudProvider = targetProv,
                            cloudModel = targetModel
                        )
                    }
                }
            }
        }
    }

    fun selectCleanupCloudProvider(provider: AiProviderType) {
        val defModel = if (provider == prefs.cleanupProvider && prefs.cleanupModel.isNotBlank()) {
            prefs.cleanupModel
        } else {
            AiModelCatalog.defaultTextModelFor(provider)
        }
        if (CloudProviderPolicy.hasConsent(prefs.consentedCloudProviders, provider)) {
            onUpdatePrefs { current ->
                DictationModeMapping.applyCleanupMode(
                    prefs = current,
                    mode = SimpleCleanupMode.CLOUD,
                    cloudProvider = provider,
                    cloudModel = defModel
                )
            }
        } else {
            pendingCleanupCloudConsent = provider to defModel
        }
    }

    fun selectSttPipelineVariant(variant: SttPipelineMode) {
        val requiredConsent = when (variant) {
            SttPipelineMode.RAMBLER_DIRECT_AUDIO -> AiProviderType.GEMINI_API
            else -> null
        }
        if (requiredConsent != null && !CloudProviderPolicy.hasConsent(prefs.consentedCloudProviders, requiredConsent)) {
            pendingPipelineConsent = requiredConsent to variant
        } else {
            onUpdatePrefs { current ->
                DictationModeMapping.applyExpertEngine(
                    prefs = current,
                    engine = if (current.voiceEngine.usesCloudAudio) current.voiceEngine else VoiceEngineMode.CLOUD,
                    pipelineMode = variant
                )
            }
        }
    }

    LazyColumn(
        modifier = Modifier.fillMaxSize().padding(horizontal = 16.dp),
        contentPadding = PaddingValues(top = 8.dp, bottom = 32.dp),
        verticalArrangement = Arrangement.spacedBy(18.dp)
    ) {
        item {
            VoiceReadinessCard(
                dictationReady = dictationReady,
                micGranted = micGranted,
                cloudNeedsKey = cloudNeedsKey,
                usesCloudAudio = prefs.voiceEngine.usesCloudAudio,
                bestInstalledSpec = bestInstalled?.first,
                recommendedForLocale = recommendedForLocale,
                recommendedModelState = modelStates[recommendedForLocale.id] ?: ModelInstallState.NotInstalled,
                onAllowMic = { micLauncher.launch(Manifest.permission.RECORD_AUDIO) },
                onDownloadRecommended = {
                    onUpdatePrefs { it.copy(selectedWhisperModelId = recommendedForLocale.id) }
                    modelManager.startDownload(recommendedForLocale)
                }
            )
        }

        item {
            CreatorRecommendationCard()
        }

        item {
            Column {
                AppleSectionHeader(stringResource(R.string.voice_profiles_header))
                AppleGroupedSurface {
                    val fastOfflineSubtitle = when {
                        simpleSttMode == SimpleSttMode.ANDROID -> stringResource(R.string.voice_eng_system_title)
                        bestInstalled != null -> {
                            val name = bestInstalled.first.displayName.substringBefore(" (")
                            val speed = bestInstalled.first.localizedSpeedBadge()
                            if (speed.isNotEmpty()) "$name · $speed" else name
                        }
                        else -> stringResource(R.string.voice_profile_no_ai_desc)
                    }
                    SimpleModeRow(
                        title = stringResource(R.string.voice_profile_no_ai_title),
                        subtitle = fastOfflineSubtitle,
                        selected = simpleVoiceMode == SimpleVoiceMode.FAST_OFFLINE,
                        onClick = { selectSimpleVoiceMode(SimpleVoiceMode.FAST_OFFLINE) }
                    )
                    AppleHairlineDivider(startIndent = 16.dp)
                    val smartOfflineSubtitle = when {
                        bestAudioLlmInstalled != null && prefs.voiceEngineTier == com.tapwing.keyboard.data.VoiceEngineTierPreference.LOCAL_AUDIO_LLM ->
                            bestAudioLlmInstalled.first.shortEngineLabel
                        bestLocalLlmInstalled != null -> bestLocalLlmInstalled.first.shortEngineLabel
                        else -> stringResource(R.string.voice_profile_local_ai_desc)
                    }
                    SimpleModeRow(
                        title = stringResource(R.string.voice_profile_local_ai_title),
                        subtitle = smartOfflineSubtitle,
                        selected = simpleVoiceMode == SimpleVoiceMode.SMART_OFFLINE_AI,
                        onClick = { selectSimpleVoiceMode(SimpleVoiceMode.SMART_OFFLINE_AI) }
                    )
                    AppleHairlineDivider(startIndent = 16.dp)
                    val cloudSubtitle = when {
                        isHybridCloudCleanup -> "${prefs.cleanupProvider.localizedLabel()} · ${stringResource(R.string.voice_cleanup_cloud_desc)}"
                        useLiveCloud -> "Gemini Live"
                        simpleSttMode == SimpleSttMode.CLOUD -> prefs.dictationProvider.localizedLabel()
                        else -> stringResource(R.string.voice_tier_cloud_desc)
                    }
                    SimpleModeRow(
                        title = stringResource(R.string.voice_tier_cloud_title),
                        subtitle = cloudSubtitle,
                        selected = simpleVoiceMode == SimpleVoiceMode.CUSTOM_CLOUD_KEY,
                        onClick = { selectSimpleVoiceMode(SimpleVoiceMode.CUSTOM_CLOUD_KEY) }
                    )
                }
                val privacyNotice = resolveDictationPrivacyFooter(
                    cloudActive = simpleVoiceMode == SimpleVoiceMode.CUSTOM_CLOUD_KEY,
                    providerLabel = when {
                        isHybridCloudCleanup -> prefs.cleanupProvider.localizedLabel()
                        useLiveCloud -> "Gemini Live"
                        simpleSttMode == SimpleSttMode.CLOUD -> prefs.dictationProvider.localizedLabel()
                        else -> null
                    }
                )
                AppleSectionFooter(
                    if (privacyNotice.isCloud) {
                        stringResource(
                            R.string.voice_stt_cloud_footer_fmt,
                            privacyNotice.providerLabel ?: "Cloud"
                        )
                    } else {
                        stringResource(R.string.voice_stt_local_footer)
                    }
                )
            }
        }

        if (simpleSttMode != SimpleSttMode.CLOUD) {
            item {
                DictationLocalModelsSection(
                    activeLocale = prefs.activeLocale,
                    selectedSpeechModelId = prefs.selectedWhisperModelId,
                    bestInstalledSpeechModel = bestInstalled?.first,
                    installedSpeechModels = installedSpeechModels,
                    modelStates = modelStates,
                    legacyRemovedBytes = remember(modelStates) { modelManager.scanLegacyRemovedModelBytes() },
                    onCleanupLegacyModels = {
                        modelManager.cleanupLegacyRemovedModels(requireSuccessorInstalled = false)
                        modelManager.refreshStatesAsync()
                    },
                    onSelectModelId = { id -> onUpdatePrefs { it.copy(selectedWhisperModelId = id) } },
                    onDownloadModel = { spec, selectNow ->
                        if (selectNow) onUpdatePrefs { it.copy(selectedWhisperModelId = spec.id) }
                        modelManager.startDownload(spec)
                    },
                    onCancelDownload = { id -> modelManager.cancelDownload(id) },
                    onDeleteModel = { id ->
                        modelManager.deleteModel(id)
                        if (prefs.selectedWhisperModelId == id || bestInstalled?.first?.id == id) {
                            val fallbackId = installedSpeechModels.firstOrNull { it.id != id }?.id.orEmpty()
                            onUpdatePrefs { it.copy(selectedWhisperModelId = fallbackId) }
                        }
                    },
                    onImportModel = { spec ->
                        pendingImportSpec = spec
                        importModelLauncher.launch(arrayOf("application/octet-stream", "application/x-bzip2", "*/*"))
                    },
                    onOpenUrl = { url -> context.openSettingsLink(url) }
                )
            }
        }

        if (simpleVoiceMode == SimpleVoiceMode.SMART_OFFLINE_AI &&
            bestLocalLlmInstalled == null &&
            bestAudioLlmInstalled == null
        ) {
            item {
                val recLlm = setupRecommendation.recommendedLocalLlm
                AppleGroupedSurface {
                    MinimalActionRow(
                        title = stringResource(
                            R.string.voice_profile_download_llm_fmt,
                            recLlm.shortEngineLabel,
                            recLlm.approxSizeMb
                        ),
                        textColor = MaterialTheme.colorScheme.primary
                    ) {
                        onUpdatePrefs { current ->
                            DictationModeMapping.applyVoiceMode(
                                prefs = current,
                                mode = SimpleVoiceMode.SMART_OFFLINE_AI,
                                localLlmModelId = recLlm.id
                            )
                        }
                        modelManager.startDownload(recLlm)
                    }
                    AppleHairlineDivider(startIndent = 16.dp)
                    MinimalActionRow(
                        stringResource(R.string.voice_choose_models),
                        MaterialTheme.colorScheme.primary,
                        onClick = onOpenWritingTools
                    )
                }
            }
        }

        if (simpleSttMode == SimpleSttMode.CLOUD) {
            item {
                VoiceCloudSetupCard(
                    prefs = prefs,
                    useLiveCloud = useLiveCloud,
                    activeDictProviderType = activeDictProviderType,
                    dictationProvider = dictationProvider,
                    keySaved = keySaved,
                    onSelectPipelineVariant = ::selectSttPipelineVariant,
                    onOpenApiKeys = onOpenApiKeys,
                    onOpenWritingTools = onOpenWritingTools
                )
            }
        } else if (isHybridCloudCleanup) {
            item {
                AppleGroupedSurface {
                    MinimalActionRow(
                        stringResource(R.string.voice_choose_models),
                        MaterialTheme.colorScheme.primary,
                        onClick = onOpenWritingTools
                    )
                }
            }
        }

        voiceLangAndSilenceSections(
            prefs = prefs,
            onUpdatePrefs = onUpdatePrefs,
            onOpenLanguages = onOpenLanguages,
            onOpenDictionary = onOpenDictionary
        )

        item {
            AppleGroupedSurface {
                SettingsDisclosure(stringResource(R.string.voice_advanced_settings), advanced) {
                    advanced = !advanced
                }
                AnimatedVisibility(
                    visible = advanced,
                    enter = fadeIn(TapwingMotion.fastEffects()) + expandVertically(TapwingMotion.defaultSpatial()),
                    exit = fadeOut(TapwingMotion.fastEffects()) + shrinkVertically(TapwingMotion.fastSpatial())
                ) {
                    SettingsDictationAdvancedSection(
                        prefs = prefs,
                        modelManager = modelManager,
                        modelStates = modelStates,
                        secureKeyStorage = secureKeyStorage,
                        micGranted = micGranted,
                        localAndroidAvailable = localAndroidAvailable,
                        bestInstalledSpeech = bestInstalled,
                        bestLocalLlmInstalled = bestLocalLlmInstalled,
                        bestAudioLlmInstalled = bestAudioLlmInstalled,
                        installedLlmModels = installedLlmModels,
                        cleanupCloudProviders = cleanupCloudProviders,
                        setupRecommendation = setupRecommendation,
                        simpleCleanupMode = simpleCleanupMode,
                        onSelectSimpleCleanup = ::selectSimpleCleanup,
                        onSelectCleanupCloudProvider = ::selectCleanupCloudProvider,
                        onRequestMicPermission = { micLauncher.launch(Manifest.permission.RECORD_AUDIO) },
                        onRequestCloudVoiceConsent = { prov, mode -> pendingCloudVoiceConsent = prov to mode },
                        onRequestFallbackCloudConsent = { prov, cb -> pendingFallbackCloudConsent = prov to cb },
                        onImportModel = { spec ->
                            pendingImportSpec = spec
                            importModelLauncher.launch(arrayOf("application/octet-stream", "*/*"))
                        },
                        onOpenWritingTools = onOpenWritingTools,
                        onOpenApiKeys = onOpenApiKeys,
                        onUpdatePrefs = onUpdatePrefs
                    )
                }
            }
        }
    }
}
