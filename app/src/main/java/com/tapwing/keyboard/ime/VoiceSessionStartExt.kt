// SPDX-License-Identifier: GPL-3.0-or-later

package com.tapwing.keyboard.ime

import android.content.Context
import android.view.inputmethod.InputConnection
import com.tapwing.keyboard.ai.AiModelCatalog
import com.tapwing.keyboard.ai.CleanupPromptBuilder
import com.tapwing.keyboard.ai.CloudConsent
import com.tapwing.keyboard.ai.CloudProviderPolicy
import com.tapwing.keyboard.ai.GeminiNanoClient
import com.tapwing.keyboard.ai.LocalLlmEngine
import com.tapwing.keyboard.ai.LocalModelManager
import com.tapwing.keyboard.ai.NanoAvailability
import com.tapwing.keyboard.ai.ConnectionPreWarmer
import com.tapwing.keyboard.ai.WritingAction
import com.tapwing.keyboard.ai.WritingToolsEngine
import com.tapwing.keyboard.data.AiProviderType
import com.tapwing.keyboard.data.KeyboardLocales
import com.tapwing.keyboard.data.SecureKeyStorage
import com.tapwing.keyboard.data.TapwingPreferencesRepository
import com.tapwing.keyboard.data.TapwingPrefs
import com.tapwing.keyboard.data.TypingStatsStore
import com.tapwing.keyboard.data.VoiceDictationMode
import com.tapwing.keyboard.data.VoiceEngineMode
import com.tapwing.keyboard.data.VoiceEngineTierPreference
import com.tapwing.keyboard.data.VoiceProcessingMode
import com.tapwing.keyboard.dictionary.AdaptiveDictionaryStore
import com.tapwing.keyboard.dictionary.BavarianVocabulary
import com.tapwing.keyboard.stt.AppStyleProfiles
import com.tapwing.keyboard.stt.SttAction
import com.tapwing.keyboard.stt.SttAudioPreparer
import com.tapwing.keyboard.stt.SttGesture
import com.tapwing.keyboard.stt.SttPipelineMode
import com.tapwing.keyboard.stt.SttVocabularySelector
import com.tapwing.keyboard.ui.keyboard.KeyboardPanelMode
import com.tapwing.keyboard.undo.UndoReason
import com.tapwing.keyboard.voice.AtomicVoiceCommitFormatter
import com.tapwing.keyboard.voice.CloudDictation
import com.tapwing.keyboard.voice.CloudSpeechProvider
import com.tapwing.keyboard.voice.DictationContextPolicy
import com.tapwing.keyboard.voice.DictationFidelityGuard
import com.tapwing.keyboard.voice.GeminiLiveConfig
import com.tapwing.keyboard.voice.NaturalVoiceCleaner
import com.tapwing.keyboard.voice.ResolvedVoiceTier
import com.tapwing.keyboard.voice.TapwingVoiceController
import com.tapwing.keyboard.voice.VoiceCleanupEngine
import com.tapwing.keyboard.voice.VoiceCommandResult
import com.tapwing.keyboard.voice.VoiceEditExecutor
import com.tapwing.keyboard.voice.VoiceEditOp
import com.tapwing.keyboard.voice.VoiceEditScope
import com.tapwing.keyboard.voice.VoiceEngineTierSelector
import com.tapwing.keyboard.voice.VoicePipelinePolicy
import com.tapwing.keyboard.voice.VoicePlan
import com.tapwing.keyboard.voice.VoicePolicyInput
import com.tapwing.keyboard.voice.VoiceSessionPlan
import com.tapwing.keyboard.util.runCatchingCancellable
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File


internal fun VoiceSessionCoordinator.startVoiceImpl(gesture: SttGesture, detached: Boolean) {
    val snapshot = editorSnapshotProvider()
    if (!VoiceCoordinatorCore.canStartVoice(snapshot.privateEditor, snapshot.interactiveTypingAllowed)) return
    val prefs = prefsProvider()
    val needsKeyWarm = prefs.sttPipelineMode != SttPipelineMode.LOCAL_ONLY &&
        !snapshot.privateEditor &&
        !prefs.incognitoMode &&
        prefs.consentedCloudProviders.isNotEmpty() &&
        !secureKeyStorage.isCacheWarmed() &&
        TapwingPreferencesRepository.isUserUnlocked(context)
    if (needsKeyWarm) {
        val expectedGen = snapshot.generation
        pendingWarmStartJob?.cancel()
        pendingWarmStartJob = scope.launch {
            withContext(Dispatchers.IO) {
                secureKeyStorage.warmCache()
            }
            pendingWarmStartJob = null
            val latest = editorSnapshotProvider()
            if (latest.generation == expectedGen &&
                VoiceCoordinatorCore.canStartVoice(latest.privateEditor, latest.interactiveTypingAllowed) &&
                (detached || inputViewActiveProvider())
            ) {
                startVoiceInternal(gesture, detached)
            }
        }
        return
    }
    startVoiceInternal(gesture, detached)
}

private fun VoiceSessionCoordinator.startVoiceInternal(gesture: SttGesture, detached: Boolean) {
    val snapshot = editorSnapshotProvider()
    if (!VoiceCoordinatorCore.canStartVoice(snapshot.privateEditor, snapshot.interactiveTypingAllowed)) return
    val prefs = prefsProvider()
    voicePrefs = prefs
    val sttMode = prefs.sttPipelineMode
    val de = KeyboardLocales.baseLang(prefs.activeLocale) == "de"

    val (multilingualTags, multilingualBadge) = resolveMultilingualLanguages(prefs)
    val isMultilingual = prefs.voiceMultilingualCodeSwitching && multilingualTags.size >= 2
    val isSensitiveContextField = DictationContextPolicy.isSensitiveContextField(snapshot)

    fun hasKeyFor(providerType: AiProviderType): Boolean {
        if (!CloudProviderPolicy.isCloudProvider(providerType)) return false
        val speechProv = CloudSpeechProvider.from(providerType, prefs.aiCustomEndpoint) ?: return false
        val mainKey = secureKeyStorage.readKeyIfCached(providerType).orEmpty()
        val dictKey = secureKeyStorage.readDictationKeyIfCached(speechProv.name).orEmpty()
        return SecureKeyStorage.isValidApiKey(mainKey) || SecureKeyStorage.isValidApiKey(dictKey)
    }

    val effectivePrimaryCloudProvider = when (sttMode) {
        SttPipelineMode.RAMBLER_DIRECT_AUDIO -> AiProviderType.GEMINI_API
        SttPipelineMode.CUSTOM_BYOK -> AiProviderType.OPENAI_COMPATIBLE
        else -> prefs.dictationProvider
    }
    val effectivePrimaryCloudModel = when (sttMode) {
        SttPipelineMode.RAMBLER_DIRECT_AUDIO -> prefs.dictationModel.trim()
            .takeIf { it.startsWith("gemini-", ignoreCase = true) }
            ?: AiModelCatalog.defaultAudioModelFor(AiProviderType.GEMINI_API)
        else -> prefs.dictationModel
    }

    val sessionPlan = VoicePipelinePolicy.createPlan(
        VoicePolicyInput(
            processingMode = VoiceCoordinatorCore.resolveEffectiveProcessingMode(sttMode, prefs.voiceProcessingMode),
            writingMode = prefs.voiceMode,
            sttPipelineMode = sttMode,
            legacyEngineMode = prefs.voiceEngine,
            activeLocale = prefs.activeLocale,
            multilingualCodeSwitching = isMultilingual,
            isPrivateEditor = snapshot.privateEditor,
            isIncognitoMode = prefs.incognitoMode,
            isSensitiveContextField = isSensitiveContextField,
            languageToolsAllowed = snapshot.languageToolsAllowed,
            voiceCloudSendContext = prefs.voiceCloudSendContext,
            voiceAiPolish = prefs.voiceAiPolish,
            silenceAutoStopMs = prefs.voiceSilenceAutoStop.timeoutMs,
            hasValidatedNetwork = VoicePipelinePolicy.hasValidatedNetwork(context),
            isPowerSaveMode = VoicePipelinePolicy.queryPowerSaveMode(context),
            thermalState = VoicePipelinePolicy.queryThermalState(context),
            totalRamGb = VoicePipelinePolicy.queryTotalRamGb(context),
            installedModels = VoicePipelinePolicy.resolveInstalledVoiceModels(modelManager, prefs),
            androidOnDeviceAvailable = TapwingVoiceController.isOnDeviceSpeechAvailable(context),
            androidSystemSpeechAvailable = android.speech.SpeechRecognizer.isRecognitionAvailable(context),
            allowSystemSpeechFallbackConsent = prefs.voiceAllowSystemSpeechFallback,
            geminiNanoAvailable = cachedNanoPromptAvailable,
            consentedCloudProviders = prefs.consentedCloudProviders,
            primaryCloudAudioProvider = effectivePrimaryCloudProvider,
            primaryCloudAudioModel = effectivePrimaryCloudModel,
            hasPrimaryCloudAudioKey = hasKeyFor(effectivePrimaryCloudProvider),
            fallbackCloudAudioProvider = prefs.dictationFallbackProvider,
            fallbackCloudAudioModel = prefs.dictationFallbackModel,
            hasFallbackCloudAudioKey = hasKeyFor(prefs.dictationFallbackProvider),
            hasGeminiApiKey = hasKeyFor(AiProviderType.GEMINI_API),
            cleanupProvider = prefs.cleanupProvider,
            cleanupModel = prefs.cleanupModel,
            hasCleanupCloudKey = hasKeyFor(prefs.cleanupProvider),
            sessionEngineFailures = voiceController.engineFailureSnapshot()
        )
    )
    activeSessionPlan = sessionPlan

    val natural = prefs.voiceMode != VoiceDictationMode.VERBATIM
    val appPkg = if (prefs.perAppLearningEnabled) snapshot.packageName else null
    val customVocab = if (sessionPlan.privacyPolicy.customVocabularyAllowed) {
        VoiceSessionCoordinator.buildCustomVoiceVocabulary(
            prefs = prefs,
            privateEditor = snapshot.privateEditor,
            dictionaryStore = dictionaryStoreProvider(),
            appPackage = appPkg
        )
    } else {
        emptySet()
    }
    val surroundingSnapshot = if (!detached && !snapshot.privateEditor && !prefs.incognitoMode && snapshot.languageToolsAllowed) {
        connectionProvider()?.safeGetSurroundingSnapshot(beforeChars = 240, afterChars = 0)
    } else {
        null
    }
    val rawBeforeCursor = if (!detached && sessionPlan.privacyPolicy.localCursorContextAllowed) {
        surroundingSnapshot?.before.orEmpty()
    } else {
        ""
    }
    val cloudCursorContextAllowed = !detached && sessionPlan.privacyPolicy.cloudCursorContextAllowed
    val capturedSelection = surroundingSnapshot?.selected.orEmpty()
    val selectedTextForCloud = VoiceCoordinatorCore.resolveCloudCursorSelection(cloudCursorContextAllowed, capturedSelection)
    activeDirectAudioContext = if (detached) {
        null
    } else {
        DirectAudioSessionContext(
            editorGeneration = snapshot.generation,
            capturedSelection = capturedSelection,
            cloudContextAllowed = cloudCursorContextAllowed
        )
    }
    val contextBundle = DictationContextPolicy.buildContextBundle(
        snapshot = snapshot,
        prefs = prefs,
        rawSurroundingBefore = rawBeforeCursor,
        customVocabulary = customVocab
    )
    val cloudCursorBefore = if (cloudCursorContextAllowed) contextBundle.surroundingBeforeForCloud else ""
    activeCustomVocabForSession = contextBundle.customVocabulary
    // Top-N relevant terms only (cursor-context hits first): bounds the
    // Whisper prompt / LLM token budget per spec §2.5.
    val selectedVocabTerms = SttVocabularySelector.selectRelevant(
        terms = contextBundle.customVocabulary,
        contextText = rawBeforeCursor
    )
    val vocabHint = selectedVocabTerms
        .joinToString(", ")
        .takeIf { it.isNotEmpty() }
    val collectedCloudVocab = CloudDictation.collectCustomVocabularyTerms(
        customVocabulary = contextBundle.customVocabularyForCloud,
        dialectProfile = prefs.dialectProfile
    )
    val selectedCloudVocabTerms = SttVocabularySelector.selectRelevant(
        terms = contextBundle.customVocabularyForCloud,
        contextText = contextBundle.surroundingBeforeForCloud
    )
    val conciseMode = prefs.voiceMode == VoiceDictationMode.CONCISE

    fun buildCloudDictation(
        providerType: AiProviderType,
        modelId: String,
        directAudio: Boolean = false
    ): CloudDictation? {
        val consent = CloudProviderPolicy.consentOrNull(prefs.consentedCloudProviders, providerType) ?: return null
        val speechProv = CloudSpeechProvider.from(providerType, prefs.aiCustomEndpoint) ?: return null
        val key = secureKeyStorage.readKeyIfCached(providerType).orEmpty().ifBlank {
            secureKeyStorage.readDictationKeyIfCached(speechProv.name).orEmpty()
        }
        if (key.isBlank()) return null
        val effectiveModel = modelId.trim().ifEmpty { AiModelCatalog.defaultAudioModelFor(providerType) }
        val customAudioUrl = VoiceCoordinatorCore.resolveCustomAudioUrl(providerType, prefs.aiCustomEndpoint)
        val uploadWorkDir = File(context.cacheDir, "stt_upload")
        return CloudDictation(
            provider = speechProv,
            apiKey = key,
            natural = natural,
            removeFillers = prefs.voiceRemoveFillers,
            autoPunctuate = prefs.voiceAutoPunctuate,
            customVocabulary = selectedCloudVocabTerms.toSet(),
            model = effectiveModel,
            multilingualLanguages = if (isMultilingual) multilingualTags else emptyList(),
            autoBulletLists = prefs.voiceAutoBulletLists,
            consent = consent,
            dialectProfile = prefs.dialectProfile,
            concise = conciseMode,
            compressForUpload = sttMode != SttPipelineMode.LOCAL_ONLY,
            audioPreparer = { input ->
                SttAudioPreparer.prepare(input, uploadWorkDir, compress = true)
            },
            directAudioEnabled = directAudio,
            customAudioUrl = customAudioUrl,
            cursorContextForCloud = cloudCursorBefore,
            selectedTextForCloud = selectedTextForCloud,
            styleProfile = AppStyleProfiles.fromCategory(contextBundle.fieldCategory.name)
        )
    }

    val cloud = VoiceCoordinatorCore.resolveCloudUploadTarget(sessionPlan)
        ?.let { (prov, model, direct) -> buildCloudDictation(prov, model, directAudio = direct) }

    val geminiConsent = CloudProviderPolicy.consentOrNull(prefs.consentedCloudProviders, AiProviderType.GEMINI_API)
    val allowLiveInit = VoiceCoordinatorCore.resolveAllowLiveInit(sessionPlan, sttMode)
    val geminiKey = if (allowLiveInit && geminiConsent != null) {
        secureKeyStorage.readKeyIfCached(AiProviderType.GEMINI_API).orEmpty()
            .ifBlank { secureKeyStorage.readDictationKeyIfCached(CloudSpeechProvider.GEMINI.name).orEmpty() }
            .takeIf(SecureKeyStorage::isValidApiKey)
    } else null
    val live = if (geminiKey != null && geminiConsent != null) {
        GeminiLiveConfig(
            apiKey = geminiKey,
            smartFormatting = natural && prefs.voiceRemoveFillers && prefs.voiceAutoPunctuate,
            languageCode = KeyboardLocales.specFor(prefs.activeLocale).bcp47Tag.takeIf {
                prefs.voiceStrictLanguageLock && !isMultilingual
            },
            languageCodes = if (isMultilingual) multilingualTags else emptyList(),
            consent = geminiConsent,
            dialectProfile = prefs.dialectProfile,
            customVocabulary = collectedCloudVocab
        )
    } else null
    val explicitFallbackCloud = if (sttMode != SttPipelineMode.LOCAL_ONLY &&
        sessionPlan.privacyPolicy.cloudAudioAllowed
    ) {
        buildCloudDictation(prefs.dictationFallbackProvider, prefs.dictationFallbackModel)
    } else null
    val fallbackCloud = explicitFallbackCloud ?: if (live != null && geminiKey != null && geminiConsent != null) {
        val fallbackWorkDir = File(context.cacheDir, "stt_upload")
        CloudDictation(
            provider = CloudSpeechProvider.GEMINI,
            apiKey = geminiKey,
            natural = natural,
            removeFillers = prefs.voiceRemoveFillers,
            autoPunctuate = prefs.voiceAutoPunctuate,
            customVocabulary = selectedCloudVocabTerms.toSet(),
            model = prefs.dictationModel.trim().takeIf {
                prefs.dictationProvider == AiProviderType.GEMINI_API && it.isNotEmpty()
            } ?: CloudDictation.GEMINI_MODEL,
            multilingualLanguages = if (isMultilingual) multilingualTags else emptyList(),
            autoBulletLists = prefs.voiceAutoBulletLists,
            consent = geminiConsent,
            dialectProfile = prefs.dialectProfile,
            concise = conciseMode,
            compressForUpload = true,
            audioPreparer = { input ->
                SttAudioPreparer.prepare(input, fallbackWorkDir, compress = true)
            },
            cursorContextForCloud = contextBundle.surroundingBeforeForCloud,
            styleProfile = AppStyleProfiles.fromCategory(contextBundle.fieldCategory.name)
        )
    } else null

    // Warm the TLS connection to the primary cloud host now that the
    // user actually started dictating (never on keyboard open).
    VoiceCoordinatorCore.resolveCloudPreWarmProvider(
        sessionPlan = sessionPlan,
        effectivePrimaryCloudProvider = effectivePrimaryCloudProvider,
        hasCloud = cloud != null,
        hasFallbackCloud = fallbackCloud != null,
        dictationFallbackProvider = prefs.dictationFallbackProvider
    )?.let { provider ->
        ConnectionPreWarmer.warmForProvider(provider = provider, customEndpoint = prefs.aiCustomEndpoint)
    }

    val caps = VoiceEngineTierSelector.queryCapabilities(
        context = context,
        prefs = prefs,
        modelManager = modelManager,
        hasConsentedCloudKey = (cloud != null || live != null || fallbackCloud != null),
        isPrivateOrIncognito = snapshot.privateEditor || prefs.incognitoMode,
        hasGeminiNanoPrompt = cachedNanoPromptAvailable
    )
    val tierChain = VoiceEngineTierSelector.resolveFallbackChain(
        preference = prefs.voiceEngineTier,
        caps = caps,
        preferCloudWhenAuto = VoiceEngineTierSelector.shouldUseCloudAuto(prefs.voiceEngine)
    )
    voiceTierChain = tierChain
    val selectedAudioLlm = VoiceCoordinatorCore.resolveSelectedAudioLlmId(sessionPlan)
        ?.let { modelManager.bestInstalledAudioLlmModel(it) }
    if (VoiceCoordinatorCore.shouldWarmGeminiNano(
            tier = prefs.voiceEngineTier,
            privateEditor = snapshot.privateEditor,
            incognitoMode = prefs.incognitoMode,
            isPowerSaveMode = caps.isPowerSaveMode
        )
    ) {
        scope.launch {
            val available = GeminiNanoClient.checkPromptAvailability() == NanoAvailability.AVAILABLE
            cachedNanoPromptAvailable = available
            if (available) {
                GeminiNanoClient.warmupPrompt()
            }
        }
    }
    onCloudBadgeChange(
        VoiceCoordinatorCore.resolveStartCloudBadge(
            sessionPlan = sessionPlan,
            hasLive = live != null
        )
    )
    val recommendedStt = com.tapwing.keyboard.voice.DictationSetupAdvisor.recommendedLocalStt(
        locale = prefs.activeLocale,
        multilingual = isMultilingual,
        totalRamGb = VoicePipelinePolicy.queryTotalRamGb(context)
    )
    val hasInstalledSpeech = modelManager.bestInstalledSpeechModel(
        preferredId = prefs.selectedWhisperModelId,
        locale = prefs.activeLocale,
        preferMultilingual = isMultilingual
    ) != null
    val hasInstalledLocalModel = hasInstalledSpeech ||
        selectedAudioLlm != null ||
        modelManager.bestInstalledAudioLlmModel(prefs.selectedAudioLlmModelId) != null
    val honestyStatus = com.tapwing.keyboard.voice.DictationHonestyPolicy.evaluate(
        isLocalModelActive = false,
        isAndroidOffline = false,
        isExplicitCloud = cloud != null || live != null,
        isSystemSpeechFallback = true,
        prefs = prefs,
        recommendedModel = recommendedStt,
        hasInstalledLocalModel = hasInstalledLocalModel
    )
    voiceController.startListening(
        locale = prefs.activeLocale,
        strictLanguageLock = prefs.voiceStrictLanguageLock && !isMultilingual,
        engineMode = prefs.voiceEngine,
        offlineOnly = VoiceCoordinatorCore.resolveOfflineOnlyFlag(prefs.incognitoMode, prefs.voiceProcessingMode, sttMode),
        whisperModelId = prefs.selectedWhisperModelId,
        formatText = natural && prefs.voiceAutoPunctuate,
        cloud = cloud,
        live = live,
        fallbackCloud = fallbackCloud,
        vocabularyHint = vocabHint,
        multilingual = isMultilingual,
        multilingualLabel = multilingualBadge,
        audioLlmModel = selectedAudioLlm,
        voiceMode = prefs.voiceMode,
        dialectProfile = prefs.dialectProfile,
        customVocabulary = contextBundle.customVocabulary,
        cursorContextForLocal = contextBundle.surroundingBeforeForLocal,
        sessionPlan = sessionPlan,
        missingModelNotice = honestyStatus.missingModelNotice,
        gesture = gesture,
        allowSystemSpeechFallbackConsent = prefs.voiceAllowSystemSpeechFallback,
        allowRetryArtifact = !detached && VoiceCoordinatorCore.resolveAllowRetryArtifact(
            privateEditor = snapshot.privateEditor,
            incognitoMode = prefs.incognitoMode,
            isSensitiveContextField = isSensitiveContextField
        )
    )
    activeSessionId = voiceController.currentSessionId()
}
