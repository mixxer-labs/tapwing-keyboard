// SPDX-License-Identifier: GPL-3.0-or-later

package com.tapwing.keyboard

import android.text.InputType
import android.view.inputmethod.EditorInfo
import android.view.inputmethod.InputConnection
import com.tapwing.keyboard.ai.WritingAction
import com.tapwing.keyboard.ai.WritingToolsEngine
import com.tapwing.keyboard.clipboard.ClipboardStore
import com.tapwing.keyboard.data.AiProviderType
import com.tapwing.keyboard.data.TapwingPrefs
import com.tapwing.keyboard.data.TypingStatsStore
import com.tapwing.keyboard.data.VoiceDictationMode
import com.tapwing.keyboard.data.VoiceProcessingMode
import com.tapwing.keyboard.dictionary.AdaptiveDictionaryStore
import com.tapwing.keyboard.ime.ClipboardSessionController
import com.tapwing.keyboard.ime.EditorSessionController
import com.tapwing.keyboard.ime.EditorSessionSnapshot
import com.tapwing.keyboard.ime.SpeechTranslationBlockReason
import com.tapwing.keyboard.ime.SpeechTranslationRoute
import com.tapwing.keyboard.ime.SpeechTranslationRouter
import com.tapwing.keyboard.ime.SpeechTranslationRoutingInput
import com.tapwing.keyboard.ime.VoiceCoordinatorCore
import com.tapwing.keyboard.ime.WritingToolsCoordinator
import com.tapwing.keyboard.voice.DictationContextPolicy
import com.tapwing.keyboard.voice.VoicePipelinePolicy
import com.tapwing.keyboard.voice.VoicePolicyInput
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File
import java.lang.reflect.Proxy
import java.util.concurrent.atomic.AtomicInteger

/**
 * End-to-end JVM privacy tests covering password, OTP, `privateEditor`, `incognitoMode`,
 * and `IME_FLAG_NO_PERSONALIZED_LEARNING` across all 5 guarantees:
 * 1. No surrounding text read or exposed
 * 2. No local learning or typing statistics recorded
 * 3. No cloud network send (even with explicit per-provider consent)
 * 4. No clipboard history persistence
 * 5. No voice draft retention
 */
@OptIn(ExperimentalCoroutinesApi::class)
class SensitiveEditorEndToEndPrivacyTest {

    @get:Rule
    val tempFolder = TemporaryFolder()

    private fun sensitiveSnapshots(): List<Pair<String, EditorSessionSnapshot>> {
        val controller = EditorSessionController()
        val cases = listOf(
            "password" to {
                controller.updateFromRaw(
                    packageName = "com.example.bank",
                    inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_PASSWORD,
                    imeOptions = 0
                )
            },
            "visiblePassword" to {
                controller.updateFromRaw(
                    packageName = "com.example.bank",
                    inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_VISIBLE_PASSWORD,
                    imeOptions = 0
                )
            },
            "webPassword" to {
                controller.updateFromRaw(
                    packageName = "com.android.chrome",
                    inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_WEB_PASSWORD,
                    imeOptions = 0
                )
            },
            "numberPassword" to {
                controller.updateFromRaw(
                    packageName = "com.example.bank",
                    inputType = InputType.TYPE_CLASS_NUMBER or InputType.TYPE_NUMBER_VARIATION_PASSWORD,
                    imeOptions = 0
                )
            },
            "otpAutofillHint" to {
                controller.updateFromRaw(
                    packageName = "com.example.auth",
                    inputType = InputType.TYPE_CLASS_TEXT,
                    imeOptions = 0,
                    autofillHints = arrayOf("oneTimeCode")
                )
            },
            "otpFieldName" to {
                controller.updateFromRaw(
                    packageName = "com.example.auth",
                    inputType = InputType.TYPE_CLASS_NUMBER,
                    imeOptions = 0,
                    fieldName = "smsOtpCode",
                    hintText = "Einmalpasswort / TAN"
                )
            },
            "noPersonalizedLearning" to {
                controller.updateFromRaw(
                    packageName = "org.mozilla.firefox",
                    inputType = InputType.TYPE_CLASS_TEXT,
                    imeOptions = EditorInfo.IME_FLAG_NO_PERSONALIZED_LEARNING
                )
            }
        )
        return cases.map { (name, setup) ->
            val updated = setup()
            assertTrue("$name setup should advance editor generation", updated)
            name to controller.snapshot
        }
    }

    @Test
    fun sensitiveEditorsBlockSurroundingTextVocabSmartFillAndLiveComposing() {
        val permissiveCloudPrefs = TapwingPrefs(
            incognitoMode = false,
            voiceCloudSendContext = true,
            voiceCloudSendVocabulary = true,
            consentedCloudProviders = setOf(AiProviderType.GROQ_API.name, AiProviderType.GEMINI_API.name)
        )
        val vocab = setOf("SecretName", "TapwingPrivate")

        for ((label, snap) in sensitiveSnapshots()) {
            assertTrue("$label must set privateEditor=true", snap.privateEditor)
            assertFalse("$label must disable languageToolsAllowed", snap.languageToolsAllowed)
            assertFalse("$label must disable SmartFill", snap.hasSmartField)

            val bundle = DictationContextPolicy.buildContextBundle(
                snapshot = snap,
                prefs = permissiveCloudPrefs,
                rawSurroundingBefore = "Top secret surrounding text ",
                customVocabulary = vocab
            )
            assertEquals("$label: no local surrounding text", "", bundle.surroundingBeforeForLocal)
            assertEquals("$label: no cloud surrounding text", "", bundle.surroundingBeforeForCloud)
            assertTrue("$label: no local vocab", bundle.customVocabulary.isEmpty())
            assertTrue("$label: no cloud vocab", bundle.customVocabularyForCloud.isEmpty())

            assertFalse(
                "$label: live composing must be blocked",
                VoiceCoordinatorCore.shouldUpdateLiveComposingText(
                    hasConnection = true,
                    inputViewActive = true,
                    privateEditor = snap.privateEditor,
                    incognitoMode = false,
                    interactiveTypingAllowed = snap.interactiveTypingAllowed,
                    isSensitiveContextField = DictationContextPolicy.isSensitiveContextField(snap)
                )
            )
        }
    }

    @Test
    fun incognitoModeBlocksSurroundingTextVocabLearningStatsAndCloudInNormalEditor() {
        val controller = EditorSessionController()
        controller.updateFromRaw(
            packageName = "com.example.notes",
            inputType = InputType.TYPE_CLASS_TEXT,
            imeOptions = 0,
            hintText = "Notiz"
        )
        val normalSnap = controller.snapshot
        assertFalse(normalSnap.privateEditor)
        assertTrue(normalSnap.languageToolsAllowed)

        val incognitoPrefs = TapwingPrefs(
            incognitoMode = true,
            learningEnabled = true,
            voiceCloudSendContext = true,
            voiceCloudSendVocabulary = true,
            consentedCloudProviders = setOf(AiProviderType.GROQ_API.name, AiProviderType.OPENAI_COMPATIBLE.name)
        )

        val bundle = DictationContextPolicy.buildContextBundle(
            snapshot = normalSnap,
            prefs = incognitoPrefs,
            rawSurroundingBefore = "Sensitive incognito note ",
            customVocabulary = setOf("PrivateWord")
        )
        assertEquals("", bundle.surroundingBeforeForLocal)
        assertEquals("", bundle.surroundingBeforeForCloud)
        assertTrue(bundle.customVocabulary.isEmpty())
        assertTrue(bundle.customVocabularyForCloud.isEmpty())

        // No learning or stats persisted in incognito
        val dictStore = AdaptiveDictionaryStore(File(tempFolder.root, "incognito_dict.json"), synchronousPersistence = true)
        dictStore.recordTypedWord("IncognitoWord", "Prev", learningEnabled = true, incognito = true)
        dictStore.recordChosenCorrection("incog", "IncognitoWord", learningEnabled = true, incognito = true)
        dictStore.recordVoiceCorrection("heard", "IncognitoWord", learningEnabled = true, incognito = true)
        assertEquals(0, dictStore.stats().learnedWordCount)

        val statsStore = TypingStatsStore(File(tempFolder.root, "incognito_stats.json"), synchronousPersistence = true)
        statsStore.recordKeystroke(20, incognito = true)
        statsStore.recordWordCompleted(incognito = true)
        statsStore.recordVoiceDictation(15, incognito = true)
        assertEquals(0L, statsStore.stats.value.charactersTyped)
        assertEquals(0L, statsStore.stats.value.wordsTyped)
    }

    @Test
    fun writingToolsNeverReadInputConnectionOrUseCloudInSensitiveOrIncognitoMode() = runTest {
        val icReadCalls = AtomicInteger(0)
        val spyIc = Proxy.newProxyInstance(
            InputConnection::class.java.classLoader,
            arrayOf(InputConnection::class.java)
        ) { _, method, _ ->
            if (method.name.startsWith("getText") || method.name == "getSelectedText" || method.name == "getExtractedText") {
                icReadCalls.incrementAndGet()
            }
            when (method.returnType) {
                Boolean::class.javaPrimitiveType -> false
                Int::class.javaPrimitiveType -> 0
                else -> null
            }
        } as InputConnection

        val allCloudProviders = WritingToolsEngine.CLOUD_PROVIDERS
        val allConsentedPrefs = TapwingPrefs(
            incognitoMode = false,
            aiWritingToolsEnabled = true,
            aiOnboardingSeen = true,
            consentedCloudProviders = allCloudProviders.map { it.name }.toSet()
        )
        val incognitoConsentedPrefs = allConsentedPrefs.copy(incognitoMode = true)

        // Every cloud provider is downgraded to LOCAL_RULES in privateEditor or incognitoMode
        for (provider in allCloudProviders) {
            assertEquals(
                "privateEditor must downgrade $provider to LOCAL_RULES",
                AiProviderType.LOCAL_RULES,
                WritingToolsCoordinator.sanitizeProviderForPrivacy(provider, allConsentedPrefs, privateEditor = true)
            )
            assertEquals(
                "incognitoMode must downgrade $provider to LOCAL_RULES",
                AiProviderType.LOCAL_RULES,
                WritingToolsCoordinator.sanitizeProviderForPrivacy(provider, incognitoConsentedPrefs, privateEditor = false)
            )
        }

        // Opening or running writing tools in any sensitive editor must never read InputConnection
        val coordinator = WritingToolsCoordinator()
        val dictStore = AdaptiveDictionaryStore(File(tempFolder.root, "wt_dict.json"), synchronousPersistence = true)
        val (fakeKeys, _) = fakeSecureKeyStorage()
        val engine = WritingToolsEngine(secureKeyStorage = fakeKeys, dictionaryStore = dictStore)
        for ((label, snap) in sensitiveSnapshots()) {
            var panelChanged = false
            coordinator.openWritingTools(
                prefs = allConsentedPrefs,
                languageToolsAllowed = snap.languageToolsAllowed,
                connectionProvider = { spyIc },
                onPanelChange = { panelChanged = true },
                onStateSync = {}
            )
            assertFalse("$label must not open Writing Tools panel", panelChanged)

            coordinator.runWritingAction(
                action = WritingAction.PROOFREAD,
                prefs = allConsentedPrefs,
                editorSnapshot = snap,
                scope = this,
                writingToolsEngine = engine,
                dictionaryStore = dictStore,
                connectionProvider = { spyIc },
                editorGenerationProvider = { snap.generation },
                onStateSync = {}
            )
        }
        assertEquals("InputConnection must never be read in sensitive editors", 0, icReadCalls.get())
    }

    @Test
    fun speechTranslationRefusesPrivacyForSensitiveIncognitoAndNoPersonalizedLearning() {
        val baseInput = SpeechTranslationRoutingInput(
            sourceLanguage = "de",
            targetLanguage = "en",
            isPrivateEditor = false,
            isIncognitoMode = false,
            interactiveTypingAllowed = true,
            languageToolsAllowed = true,
            isSensitiveContextField = false,
            hasValidatedNetwork = true,
            cloudProvider = AiProviderType.GROQ_API,
            consentedCloudProviders = setOf(AiProviderType.GROQ_API.name),
            hasCloudApiKey = true,
            allowSurroundingContext = true
        )

        val hardRefusalCases = listOf(
            baseInput.copy(isPrivateEditor = true) to SpeechTranslationBlockReason.PRIVATE_EDITOR,
            baseInput.copy(isIncognitoMode = true) to SpeechTranslationBlockReason.INCOGNITO_MODE
        )
        for ((input, expectedReason) in hardRefusalCases) {
            val plan = SpeechTranslationRouter.resolvePlan(input)
            assertEquals(SpeechTranslationRoute.REFUSED_PRIVACY, plan.route)
            assertEquals(expectedReason, plan.blockReason)
            assertFalse(plan.allowCloudNetwork)
            assertFalse(plan.allowSurroundingContext)
            assertFalse(plan.allowCustomVocabulary)
        }

        // NO_PERSONALIZED_LEARNING and SENSITIVE_FIELD block all cloud egress, surrounding context,
        // and custom vocabulary even with valid consent, API key, and network.
        val cloudAndContextBlockCases = listOf(
            baseInput.copy(languageToolsAllowed = false) to SpeechTranslationBlockReason.NO_PERSONALIZED_LEARNING,
            baseInput.copy(isSensitiveContextField = true) to SpeechTranslationBlockReason.SENSITIVE_FIELD
        )
        for ((input, expectedReason) in cloudAndContextBlockCases) {
            val plan = SpeechTranslationRouter.resolvePlan(input)
            assertEquals(SpeechTranslationRoute.UNAVAILABLE, plan.route)
            assertEquals(expectedReason, plan.blockReason)
            assertFalse(plan.allowCloudNetwork)
            assertFalse(plan.allowSurroundingContext)
            assertFalse(plan.allowCustomVocabulary)
        }
    }

    @Test
    fun clipboardAndVoiceDraftRetentionAreBlockedInPrivateEditorAndIncognito() {
        val normalPrefs = TapwingPrefs(clipboardEnabled = true, incognitoMode = false)
        val incognitoPrefs = TapwingPrefs(clipboardEnabled = true, incognitoMode = true)
        val clipController = ClipboardSessionController()
        clipController.attachStore(
            store = ClipboardStore(File(tempFolder.root, "clip_e2e.json"), synchronousPersistence = true),
            prefsLoaded = true,
            prefs = normalPrefs
        )

        assertTrue(clipController.isAllowed(prefsLoaded = true, prefs = normalPrefs, privateEditor = false))
        assertFalse(clipController.isAllowed(prefsLoaded = true, prefs = normalPrefs, privateEditor = true))
        assertFalse(clipController.isAllowed(prefsLoaded = true, prefs = incognitoPrefs, privateEditor = false))
        assertFalse(clipController.isAllowed(prefsLoaded = true, prefs = incognitoPrefs, privateEditor = true))

        // Voice draft recovery must be blocked in both privateEditor and incognitoMode
        val normalPlan = VoicePipelinePolicy.createPlan(
            VoicePolicyInput(
                processingMode = VoiceProcessingMode.OFFLINE_ONLY,
                writingMode = VoiceDictationMode.NATURAL_CLEANUP,
                isPrivateEditor = false,
                isIncognitoMode = false,
                isSensitiveContextField = false
            )
        )
        val privatePlan = VoicePipelinePolicy.createPlan(
            VoicePolicyInput(
                processingMode = VoiceProcessingMode.OFFLINE_ONLY,
                writingMode = VoiceDictationMode.NATURAL_CLEANUP,
                isPrivateEditor = true,
                isIncognitoMode = false,
                isSensitiveContextField = true
            )
        )
        val incognitoPlan = VoicePipelinePolicy.createPlan(
            VoicePolicyInput(
                processingMode = VoiceProcessingMode.OFFLINE_ONLY,
                writingMode = VoiceDictationMode.NATURAL_CLEANUP,
                isPrivateEditor = false,
                isIncognitoMode = true,
                isSensitiveContextField = false
            )
        )

        assertTrue(VoiceCoordinatorCore.resolveRecoverableDraftAllowed(normalPlan, privateEditor = false, incognitoMode = false))
        assertFalse(VoiceCoordinatorCore.resolveRecoverableDraftAllowed(privatePlan, privateEditor = true, incognitoMode = false))
        assertFalse(VoiceCoordinatorCore.resolveRecoverableDraftAllowed(incognitoPlan, privateEditor = false, incognitoMode = true))
        assertFalse(VoiceCoordinatorCore.resolveRecoverableDraftAllowed(plan = null, privateEditor = true, incognitoMode = false))
        assertFalse(VoiceCoordinatorCore.resolveRecoverableDraftAllowed(plan = null, privateEditor = false, incognitoMode = true))
    }
}
