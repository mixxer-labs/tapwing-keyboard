// SPDX-License-Identifier: GPL-3.0-or-later

package com.tapwing.keyboard

import android.security.keystore.KeyPermanentlyInvalidatedException
import android.text.InputType
import android.view.inputmethod.ExtractedText
import android.view.inputmethod.InputConnection
import com.sun.net.httpserver.HttpServer
import com.tapwing.keyboard.ai.AiModelCatalog
import com.tapwing.keyboard.ai.CleanupPromptBuilder
import com.tapwing.keyboard.ai.CloudAiClient
import com.tapwing.keyboard.ai.CloudAiResult
import com.tapwing.keyboard.ai.CloudPromptParts
import com.tapwing.keyboard.ai.DistributionCapabilities
import com.tapwing.keyboard.stt.CloudRateLimitTracker
import com.tapwing.keyboard.ai.ConnectionPreWarmer
import com.tapwing.keyboard.ai.LocalModelCatalog
import com.tapwing.keyboard.ai.LocalModelKind
import com.tapwing.keyboard.ai.LocalModelManager
import com.tapwing.keyboard.ai.LocalWritingAssistant
import com.tapwing.keyboard.ai.NativeEngineSlotController
import com.tapwing.keyboard.ai.NativeModelMemoryGuard
import com.tapwing.keyboard.ai.NativeModelSlot
import com.tapwing.keyboard.ai.CloudConsent
import com.tapwing.keyboard.ai.WritingAction
import com.tapwing.keyboard.ai.WritingToolsEngine
import com.tapwing.keyboard.ai.WritingToolsOutput
import com.tapwing.keyboard.data.SecureKeyStorage
import com.tapwing.keyboard.dictionary.AdaptiveDictionaryStore
import com.tapwing.keyboard.ime.EditorSessionSnapshot
import com.tapwing.keyboard.ime.TextInputCoordinator
import com.tapwing.keyboard.ime.WritingToolsCoordinator
import com.tapwing.keyboard.ui.keyboard.KeyboardPanelMode
import com.tapwing.keyboard.undo.UndoManager
import com.tapwing.keyboard.undo.UndoReason
import com.tapwing.keyboard.data.AiProviderType
import com.tapwing.keyboard.data.AndroidKeyStoreFileCodec
import com.tapwing.keyboard.data.CloudTransparencyLog
import com.tapwing.keyboard.data.DialectProfile
import com.tapwing.keyboard.data.EncryptedFileStore
import com.tapwing.keyboard.data.LocalDataWiper
import com.tapwing.keyboard.data.PersonalProfile
import com.tapwing.keyboard.data.PersonalProfileStorage
import com.tapwing.keyboard.data.PlaintextPassThroughCodec
import com.tapwing.keyboard.data.QuickBarAction
import com.tapwing.keyboard.data.SettingsBackupCodec
import com.tapwing.keyboard.data.SmartFieldType
import com.tapwing.keyboard.data.TapwingPrefs
import com.tapwing.keyboard.data.TextEncryptionCodec
import com.tapwing.keyboard.data.TypingStats
import com.tapwing.keyboard.data.TypingStatsStore
import com.tapwing.keyboard.data.VoiceDictationMode
import com.tapwing.keyboard.data.ZeroPiiDiagnosticInput
import com.tapwing.keyboard.data.ZeroPiiDiagnosticReport
import com.tapwing.keyboard.ime.EditorSessionController
import com.tapwing.keyboard.ime.InputConnectionTextTarget
import com.tapwing.keyboard.ime.SmartFieldDetector
import com.tapwing.keyboard.ime.WritingTarget
import com.tapwing.keyboard.ime.firstGraphemeClusterLength
import com.tapwing.keyboard.ime.lastGraphemeClusterLength
import com.tapwing.keyboard.ime.lastGraphemeCodePointCount
import com.tapwing.keyboard.ime.readLastBlockTarget
import com.tapwing.keyboard.ime.readUndoAnchor
import com.tapwing.keyboard.ime.readWritingTarget
import com.tapwing.keyboard.ime.replaceEditorText
import com.tapwing.keyboard.ime.safeBatchEdit
import com.tapwing.keyboard.ime.safeCommitText
import com.tapwing.keyboard.ime.safeDeleteBeforeText
import com.tapwing.keyboard.ime.safeDeleteLastGrapheme
import com.tapwing.keyboard.ime.safeDeleteSurroundingCodePoints
import com.tapwing.keyboard.ime.safeFinishComposingText
import com.tapwing.keyboard.ime.safeGetSelectedText
import com.tapwing.keyboard.ime.safeGetSurroundingSnapshot
import com.tapwing.keyboard.ime.safeGetTextAfterCursor
import com.tapwing.keyboard.ime.safeGetTextBeforeCursor
import com.tapwing.keyboard.ime.safePerformContextMenuAction
import com.tapwing.keyboard.ime.safePerformEditorAction
import com.tapwing.keyboard.ime.safeSetSelection
import com.tapwing.keyboard.ime.trimLeadingPartialGrapheme
import com.tapwing.keyboard.stt.AppStyleProfile
import com.tapwing.keyboard.stt.AsrRequest
import com.tapwing.keyboard.stt.AsrResult
import com.tapwing.keyboard.stt.AudioInput
import com.tapwing.keyboard.stt.DirectAudioProtocol
import com.tapwing.keyboard.stt.DirectTranscription
import com.tapwing.keyboard.stt.SttAction
import com.tapwing.keyboard.stt.TextProcessRequest
import com.tapwing.keyboard.stt.TextProcessResult
import com.tapwing.keyboard.ui.keyboard.KeyboardFieldContext
import com.tapwing.keyboard.voice.DictationFieldCategory
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File
import java.lang.reflect.Proxy
import java.net.InetSocketAddress
import java.nio.charset.StandardCharsets
import java.util.Locale
import java.util.concurrent.atomic.AtomicInteger


@OptIn(ExperimentalCoroutinesApi::class)
class ImeEditorAndWritingEdgesTest {

    @get:Rule
    val tempFolder = TemporaryFolder()

    // =========================================================================
    // ime/EditorSessionController.kt, SmartFieldDetector.kt, EditorEdits.kt, TextTarget.kt
    // =========================================================================

    @Test
    fun editorSessionController_andSmartFieldDetector_coverFieldDetectionAndPrivacy() {
        val controller = EditorSessionController()
        assertFalse(controller.snapshot.hasSmartField)
        assertEquals(KeyboardFieldContext.DEFAULT, controller.snapshot.fieldContext)

        controller.updateFromRaw(
            packageName = "com.example.mail",
            inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_EMAIL_ADDRESS,
            imeOptions = 0,
            hintText = "E-Mail",
            enterKeyAlwaysNewline = false,
            incrementGeneration = true
        )
        assertEquals(KeyboardFieldContext.EMAIL, controller.snapshot.fieldContext)
        assertTrue(controller.snapshot.hasSmartField)
        val gen1 = controller.snapshot.generation

        controller.refreshImeAction(enterKeyAlwaysNewline = true)
        assertEquals(gen1, controller.snapshot.generation)

        controller.updateFromRaw(
            packageName = "com.example.browser",
            inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_URI,
            imeOptions = 0,
            incrementGeneration = false
        )
        assertEquals(KeyboardFieldContext.URL, controller.snapshot.fieldContext)
        assertEquals(gen1, controller.snapshot.generation)

        controller.reset()
        assertEquals(gen1 + 1, controller.snapshot.generation)
        assertTrue(controller.snapshot.privateEditor)

        assertEquals(SmartFieldType.NONE, SmartFieldDetector.detectField(InputType.TYPE_NULL))
        assertEquals(
            SmartFieldType.NONE,
            SmartFieldDetector.detectField(InputType.TYPE_CLASS_NUMBER or InputType.TYPE_NUMBER_VARIATION_PASSWORD)
        )
        assertEquals(
            SmartFieldType.FIRST_NAME,
            SmartFieldDetector.detectField(InputType.TYPE_CLASS_TEXT, autofillHints = arrayOf("personGivenName"))
        )
        assertEquals(
            SmartFieldType.LAST_NAME,
            SmartFieldDetector.detectField(InputType.TYPE_CLASS_TEXT, autofillHints = arrayOf("personFamilyName"))
        )
        assertEquals(
            SmartFieldType.POSTAL_CODE,
            SmartFieldDetector.detectField(InputType.TYPE_CLASS_TEXT, autofillHints = arrayOf("postalCode"))
        )
        assertEquals(
            SmartFieldType.CITY,
            SmartFieldDetector.detectField(InputType.TYPE_CLASS_TEXT, autofillHints = arrayOf("city"))
        )
        assertEquals(
            SmartFieldType.COUNTRY,
            SmartFieldDetector.detectField(InputType.TYPE_CLASS_TEXT, autofillHints = arrayOf("country"))
        )
        assertEquals(
            SmartFieldType.STREET_ADDRESS,
            SmartFieldDetector.detectField(InputType.TYPE_CLASS_TEXT, autofillHints = arrayOf("streetAddress"))
        )
        assertEquals(
            SmartFieldType.BIRTHDATE,
            SmartFieldDetector.detectField(InputType.TYPE_CLASS_TEXT, autofillHints = arrayOf("birthDate"))
        )
        assertEquals(
            SmartFieldType.NONE,
            SmartFieldDetector.detectField(InputType.TYPE_CLASS_TEXT, autofillHints = arrayOf("oneTimePassword"))
        )
        assertEquals(
            SmartFieldType.PHONE,
            SmartFieldDetector.detectField(InputType.TYPE_CLASS_PHONE)
        )
        assertEquals(
            SmartFieldType.NONE,
            SmartFieldDetector.detectField(InputType.TYPE_CLASS_TEXT, hint = "Please write a long email message to the entire team")
        )
        assertEquals(SmartFieldType.EMAIL to "max@example.com", SmartFieldDetector.detectInlineEntity("(max@example.com),"))
        assertEquals(SmartFieldType.PHONE to "+436641234567", SmartFieldDetector.detectInlineEntity("+436641234567."))
        assertNull(SmartFieldDetector.detectInlineEntity("hi"))
    }

    @Test
    fun editorEdits_andInputConnectionTextTarget_coverGraphemesAndSafeProxyCalls() {
        // Grapheme clusters: CRLF, regional flags, ZWJ emoji, combining marks, skin tone, keycap
        assertEquals(0, lastGraphemeClusterLength(""))
        assertEquals(2, lastGraphemeClusterLength("a\r\n"))
        assertEquals(4, lastGraphemeClusterLength("hi\uD83C\uDDE9\uD83C\uDDEA")) // 🇩🇪
        val family = "\uD83D\uDC68\u200D\uD83D\uDC69\u200D\uD83D\uDC67" // 👨‍👩‍👧
        assertEquals(family.length, lastGraphemeClusterLength("x$family"))
        assertEquals(5, lastGraphemeCodePointCount("x$family"))
        assertEquals(0, lastGraphemeCodePointCount(""))

        assertEquals(0, firstGraphemeClusterLength(""))
        assertEquals(2, firstGraphemeClusterLength("\r\nab"))
        assertEquals(4, firstGraphemeClusterLength("\uD83C\uDDE9\uD83C\uDDEAhi"))
        assertEquals(family.length, firstGraphemeClusterLength("${family}x"))
        assertEquals("e\u0301".length, firstGraphemeClusterLength("e\u0301x"))

        assertEquals("ab", trimLeadingPartialGrapheme("\uDC00\u0301\u200Dab"))
        assertEquals("ab", trimLeadingPartialGrapheme("ab"))

        // Proxy-backed InputConnection for pure-JVM verification of EditorEdits + InputConnectionTextTarget
        val fake = FakeInputConnectionState(before = "Hello ", after = "world", selected = "")
        val ic = fake.asProxy()

        assertEquals("Hello ", ic.safeGetTextBeforeCursor(20))
        assertEquals("world", ic.safeGetTextAfterCursor(20))
        assertEquals("", ic.safeGetSelectedText())
        val snap = ic.safeGetSurroundingSnapshot(10, 10)
        assertEquals("Hello ", snap.before)
        assertEquals("world", snap.after)

        assertTrue(ic.safeCommitText("Tapwing ", 1))
        assertTrue(ic.safeFinishComposingText())
        assertTrue(ic.safePerformEditorAction(1))
        assertTrue(ic.safePerformContextMenuAction(2))
        assertTrue(ic.safeSetSelection(0, 5))
        var batched = false
        ic.safeBatchEdit { batched = true }
        assertTrue(batched)

        assertTrue(ic.safeDeleteSurroundingCodePoints(0, 0))
        assertTrue(ic.safeDeleteBeforeText(""))
        assertTrue(ic.safeDeleteBeforeText(" "))
        assertTrue(ic.safeDeleteLastGrapheme())

        val anchor = ic.readUndoAnchor()
        assertNotNull(anchor)
        val target = ic.readWritingTarget()
        assertNotNull(target)
        assertTrue(target is WritingTarget)
        assertTrue(target!!.replace(ic, "Replaced!"))
        assertEquals("Replaced!", fake.before + fake.after)

        val blockTarget = ic.readLastBlockTarget("Replaced!")
        assertNotNull(blockTarget)
        assertNull(ic.readLastBlockTarget("Mismatch"))

        // Test rollback when commitText fails after delete
        fake.before = "abc"
        fake.after = "def"
        fake.failCommitOnce = true
        assertFalse(ic.replaceEditorText(3, 3, "abcdef", "new"))
        assertEquals("abcdef", fake.before + fake.after)

        // InputConnectionTextTarget wrapper delegates cleanly
        val tt = InputConnectionTextTarget(ic)
        assertTrue(tt.commitText("!", 1))
        assertTrue(tt.setComposingText("c", 1))
        assertTrue(tt.setComposingRegion(0, 1))
        assertTrue(tt.finishComposingText())
        assertTrue(tt.deleteSurroundingTextInCodePoints(1, 0))
        assertEquals(fake.before, tt.getTextBeforeCursor(50))
        assertEquals(fake.after, tt.getTextAfterCursor(50))
        assertEquals("", tt.getSelectedText())
        assertEquals(fake.before, tt.getSurroundingSnapshot().before)
        assertEquals(0, tt.getCursorCapsMode(0))
        assertNull(tt.getSelectionStart())
        assertTrue(tt.setSelection(0, 0))
        assertTrue(tt.deleteLastGrapheme())
        assertTrue(tt.deleteBeforeText(""))
        assertNotNull(tt.readUndoAnchor())
        assertFalse(tt.sendDownUpKeyEvents(0))
        assertTrue(tt.performEditorAction(0))
        assertFalse(tt.sendDefaultEditorAction(true))
        assertTrue(tt.performContextMenuAction(0))
        var ttBatched = false
        tt.batchEdit { ttBatched = true }
        assertTrue(ttBatched)
        assertNotEquals(0, fake.batchStarts)
    }

    private class FakeInputConnectionState(
        var before: String = "",
        var after: String = "",
        var selected: String = "",
        var failCommitOnce: Boolean = false
    ) {
        var batchStarts = 0

        fun asProxy(): InputConnection = Proxy.newProxyInstance(
            InputConnection::class.java.classLoader,
            arrayOf(InputConnection::class.java)
        ) { _, method, args ->
            when (method.name) {
                "getTextBeforeCursor" -> {
                    val n = (args?.get(0) as? Int) ?: 0
                    before.takeLast(n)
                }
                "getTextAfterCursor" -> {
                    val n = (args?.get(0) as? Int) ?: 0
                    after.take(n)
                }
                "getSelectedText" -> selected.takeIf { it.isNotEmpty() }
                "getExtractedText" -> ExtractedText().apply {
                    startOffset = 0
                    text = before + selected + after
                }
                "commitText" -> {
                    if (failCommitOnce) {
                        failCommitOnce = false
                        false
                    } else {
                        val txt = args?.get(0)?.toString().orEmpty()
                        val pos = (args?.get(1) as? Int) ?: 1
                        selected = ""
                        if (pos > 0) before += txt else after = txt + after
                        true
                    }
                }
                "setComposingText", "setComposingRegion", "finishComposingText",
                "performEditorAction", "performContextMenuAction", "setSelection",
                "sendKeyEvent" -> true
                "beginBatchEdit" -> {
                    batchStarts++
                    true
                }
                "endBatchEdit" -> true
                "deleteSurroundingTextInCodePoints" -> {
                    val b = (args?.get(0) as? Int) ?: 0
                    val a = (args?.get(1) as? Int) ?: 0
                    if (b > 0) before = before.dropLast(b.coerceAtMost(before.length))
                    if (a > 0) after = after.drop(a.coerceAtMost(after.length))
                    true
                }
                "deleteSurroundingText" -> {
                    val b = (args?.get(0) as? Int) ?: 0
                    val a = (args?.get(1) as? Int) ?: 0
                    before = before.dropLast(b.coerceAtMost(before.length))
                    after = after.drop(a.coerceAtMost(after.length))
                    true
                }
                "getCursorCapsMode" -> 0
                "getSurroundingText" -> null
                else -> when (method.returnType) {
                    Boolean::class.javaPrimitiveType -> false
                    Int::class.javaPrimitiveType -> 0
                    else -> null
                }
            }
        } as InputConnection
    }

    @Test
    fun writingToolsEngine_coversRunActionCleanupFallbackAndShouldSkip() = runTest {
        val (keys, _) = fakeSecureKeyStorage()
        val dict = AdaptiveDictionaryStore(storageFile = null, synchronousPersistence = true)
        val engine = WritingToolsEngine(secureKeyStorage = keys, dictionaryStore = dict)

        // Blank source short-circuits
        assertEquals("", engine.runAction("   ", WritingAction.PROOFREAD, TapwingPrefs()).rewrittenText)

        // LOCAL_RULES proofread
        val localOut = engine.runAction(
            sourceText = "hello  world",
            action = WritingAction.PROOFREAD,
            prefs = TapwingPrefs(activeLocale = "en", aiProvider = AiProviderType.LOCAL_RULES)
        )
        assertEquals("Hello world.", localOut.rewrittenText)
        assertEquals(AiProviderType.LOCAL_RULES, localOut.usedProvider)

        // TRANSLATE falls back with localized reason (EN & DE)
        val trEn = engine.runAction(
            sourceText = "Hallo",
            action = WritingAction.TRANSLATE,
            prefs = TapwingPrefs(activeLocale = "en", aiProvider = AiProviderType.GROQ_API)
        )
        assertEquals("", trEn.rewrittenText)
        assertNotNull(trEn.fallbackNote)

        val trDe = engine.runAction(
            sourceText = "Hello",
            action = WritingAction.TRANSLATE,
            prefs = TapwingPrefs(activeLocale = "de", aiProvider = AiProviderType.LOCAL_RULES)
        )
        assertEquals("", trDe.rewrittenText)
        assertTrue(trDe.fallbackNote?.contains("Übersetzung") == true)

        // Cloud primary missing key falls back to local rules with badge
        val cloudFallback = engine.runAction(
            sourceText = "this is a sample",
            action = WritingAction.PROOFREAD,
            prefs = TapwingPrefs(
                activeLocale = "en",
                aiProvider = AiProviderType.GROQ_API,
                aiFallbackProvider = AiProviderType.GEMINI_API,
                consentedCloudProviders = setOf("GROQ_API", "GEMINI_API")
            )
        )
        assertEquals("On-Device (Fallback)", cloudFallback.badge)
        assertEquals("This is a sample.", cloudFallback.rewrittenText)

        // cleanupVoiceTranscript paths
        assertEquals("", engine.cleanupVoiceTranscript("   ", TapwingPrefs(), "").rewrittenText)
        val polishOff = engine.cleanupVoiceTranscript(
            "Hallo das ist ein etwas längerer Satz.",
            TapwingPrefs(voiceAiPolish = false),
            "Hallo, das ist ein etwas längerer Satz."
        )
        assertEquals("On-Device Rules", polishOff.badge)

        val localCleanup = engine.cleanupVoiceTranscript(
            "Hallo das ist ein deutlich längerer Satz für den Test.",
            TapwingPrefs(voiceAiPolish = true, cleanupProvider = AiProviderType.LOCAL_RULES, cleanupFallbackProvider = AiProviderType.LOCAL_RULES),
            "Hallo, das ist ein deutlich längerer Satz für den Test."
        )
        assertEquals("On-Device Rules", localCleanup.badge)

        val cloudMissingKeyCleanup = engine.cleanupVoiceTranscript(
            "Hallo das ist ein deutlich längerer Satz für die Bereinigung.",
            TapwingPrefs(
                activeLocale = "de",
                voiceAiPolish = true,
                cleanupProvider = AiProviderType.GROQ_API,
                cleanupFallbackProvider = AiProviderType.LOCAL_RULES,
                consentedCloudProviders = setOf("GROQ_API")
            ),
            "Hallo, das ist ein deutlich längerer Satz für die Bereinigung."
        )
        assertTrue(cloudMissingKeyCleanup.rewrittenText.isNotBlank())

        // shouldSkipCloudPolish edge cases
        assertTrue(WritingToolsEngine.shouldSkipCloudPolish("", "x"))
        assertTrue(WritingToolsEngine.shouldSkipCloudPolish("hello", ""))
        assertTrue(WritingToolsEngine.shouldSkipCloudPolish("hello world", "Hello world."))
        assertFalse(WritingToolsEngine.shouldSkipCloudPolish("hello world", "Hello world.", dialectProfile = DialectProfile.BAVARIAN))
        assertFalse(WritingToolsEngine.shouldSkipCloudPolish("hello world", "Hello world.", voiceMode = VoiceDictationMode.CONCISE))
        assertFalse(WritingToolsEngine.shouldSkipCloudPolish("ähm hello world", "Hello world."))
        assertFalse(WritingToolsEngine.shouldSkipCloudPolish("one two three four five", "One two three four five."))
    }

    @Test
    fun writingToolsCoordinator_coversSessionActionsApplyAndPrivacySanitization() = runTest {
        val (keys, _) = fakeSecureKeyStorage()
        val dict = AdaptiveDictionaryStore(storageFile = null, synchronousPersistence = true)
        val engine = WritingToolsEngine(secureKeyStorage = keys, dictionaryStore = dict)
        val coord = WritingToolsCoordinator()

        val fake = FakeInputConnectionState(before = "hello world", after = "")
        val ic = fake.asProxy()
        var lastPanel: KeyboardPanelMode? = null
        var syncs = 0

        // Disabled / onboarding / ready transitions
        coord.openWritingTools(
            prefs = TapwingPrefs(aiWritingToolsEnabled = false),
            languageToolsAllowed = true,
            connectionProvider = { ic },
            onPanelChange = { lastPanel = it },
            onStateSync = { syncs++ }
        )
        assertNull(lastPanel)

        coord.openWritingTools(
            prefs = TapwingPrefs(aiWritingToolsEnabled = true, aiOnboardingSeen = false),
            languageToolsAllowed = true,
            connectionProvider = { ic },
            onPanelChange = { lastPanel = it },
            onStateSync = { syncs++ }
        )
        assertEquals(KeyboardPanelMode.WRITING_ONBOARDING, lastPanel)

        coord.openWritingTools(
            prefs = TapwingPrefs(aiWritingToolsEnabled = true, aiOnboardingSeen = true),
            languageToolsAllowed = true,
            connectionProvider = { ic },
            onPanelChange = { lastPanel = it },
            onStateSync = { syncs++ }
        )
        assertEquals(KeyboardPanelMode.WRITING_TOOLS, lastPanel)
        assertEquals("hello world", coord.state.sourceText)

        // Generation guards for badge / complete / fail
        val g1 = coord.startAction(WritingAction.PROOFREAD, cloudLabel = "Cloud · Groq")
        assertTrue(coord.state.isLoading)
        coord.updateCloudBadge(g1 + 99, "ignored")
        assertEquals("Cloud · Groq", coord.state.activeCloudLabel)
        coord.updateCloudBadge(g1, "Cloud · Gemini")
        assertEquals("Cloud · Gemini", coord.state.activeCloudLabel)
        assertFalse(coord.completeAction(g1 - 1, WritingToolsOutput("stale", "x")))
        assertFalse(coord.failAction(g1 - 1))
        assertTrue(coord.failAction(g1))
        assertFalse(coord.state.isLoading)

        // Run action through coordinator and apply result
        val editorSnap = EditorSessionSnapshot(
            generation = 1L,
            packageName = "com.example.chat",
            privateEditor = false,
            languageToolsAllowed = true
        )
        coord.runWritingAction(
            action = WritingAction.PROOFREAD,
            prefs = TapwingPrefs(activeLocale = "en", aiProvider = AiProviderType.LOCAL_RULES, perAppLearningEnabled = true),
            editorSnapshot = editorSnap,
            scope = this,
            writingToolsEngine = engine,
            dictionaryStore = dict,
            connectionProvider = { ic },
            editorGenerationProvider = { 1L },
            onStateSync = { syncs++ }
        )
        runCurrent()
        assertEquals("Hello world.", coord.state.output?.rewrittenText)

        var recordedUndo = false
        var refreshed = false
        coord.applyResult(
            rewritten = "Hello world.",
            prefs = TapwingPrefs(activeLocale = "en"),
            languageToolsAllowed = true,
            connectionProvider = { ic },
            onRecordUndo = { _, _, reason, _ -> recordedUndo = reason == UndoReason.AI_REWRITE },
            onPanelChange = { lastPanel = it },
            onStateSync = { syncs++ },
            onRefreshContext = { refreshed = true }
        )
        assertTrue(recordedUndo)
        assertTrue(refreshed)
        assertEquals("Hello world.", fake.before)
        assertEquals(KeyboardPanelMode.KEYS, lastPanel)

        // Privacy sanitization
        assertEquals(
            AiProviderType.LOCAL_RULES,
            WritingToolsCoordinator.sanitizeProviderForPrivacy(
                AiProviderType.GROQ_API,
                TapwingPrefs(incognitoMode = true, consentedCloudProviders = setOf("GROQ_API")),
                privateEditor = false
            )
        )
        assertEquals(
            AiProviderType.LOCAL_RULES,
            WritingToolsCoordinator.sanitizeProviderForPrivacy(
                AiProviderType.GEMINI_API,
                TapwingPrefs(consentedCloudProviders = emptySet()),
                privateEditor = false
            )
        )
        assertEquals(
            AiProviderType.GEMINI_API,
            WritingToolsCoordinator.sanitizeProviderForPrivacy(
                AiProviderType.GEMINI_API,
                TapwingPrefs(consentedCloudProviders = setOf("GEMINI_API")),
                privateEditor = false
            )
        )
    }

    @Test
    fun cloudAiClient_coversRewriteGuardsAndTransientRetry() = runTest {
        val localRes = CloudAiClient.rewrite(
            text = "hello world",
            action = WritingAction.PROOFREAD,
            locale = "en",
            provider = AiProviderType.LOCAL_RULES,
            apiKey = "",
            model = "",
            customEndpoint = ""
        )
        assertEquals(CloudAiResult.Success("Hello world.", "On-Device"), localRes)

        val testConnLocal = CloudAiClient.testConnection(
            provider = AiProviderType.LOCAL_RULES,
            apiKey = "",
            model = "",
            customEndpoint = "",
            locale = "de"
        )
        assertTrue(testConnLocal is CloudAiResult.Success)

        val noConsent = CloudAiClient.rewrite(
            text = "hello",
            action = WritingAction.PROOFREAD,
            locale = "en",
            provider = AiProviderType.GROQ_API,
            apiKey = "sk-x",
            model = "",
            customEndpoint = "",
            consent = null
        )
        assertTrue(noConsent is CloudAiResult.Failure)

        val noKey = CloudAiClient.rewrite(
            text = "hello",
            action = WritingAction.PROOFREAD,
            locale = "en",
            provider = AiProviderType.GROQ_API,
            apiKey = "   ",
            model = "",
            customEndpoint = "",
            consent = CloudConsent.issue(AiProviderType.GROQ_API)
        )
        assertTrue(noKey is CloudAiResult.Failure)

        CloudRateLimitTracker.shared.recordRateLimited(AiProviderType.GROQ_API.name, 60_000L)
        try {
            val rateLimited = CloudAiClient.rewrite(
                text = "hello",
                action = WritingAction.PROOFREAD,
                locale = "en",
                provider = AiProviderType.GROQ_API,
                apiKey = "sk-x",
                model = "",
                customEndpoint = "",
                consent = CloudConsent.issue(AiProviderType.GROQ_API)
            )
            assertTrue(rateLimited is CloudAiResult.Failure)
            val expectedFragment = if (DistributionCapabilities.CLOUD_ENABLED) {
                "rate-limited"
            } else {
                "not part of this build"
            }
            assertTrue((rateLimited as CloudAiResult.Failure).message.contains(expectedFragment))
        } finally {
            CloudRateLimitTracker.shared.recordSuccess(AiProviderType.GROQ_API.name)
        }

        // Loopback transient 500 -> 200 retry and empty response paths
        val attempts = AtomicInteger(0)
        val server = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0)
        val port = server.address.port
        server.createContext("/retry") { ex ->
            val n = attempts.incrementAndGet()
            val (code, body) = if (n == 1) {
                500 to """{"error":"temp"}"""
            } else {
                200 to """{"candidates":[{"content":{"parts":[{"text":"Recovered!"}]}}]}"""
            }
            val bytes = body.toByteArray(StandardCharsets.UTF_8)
            ex.sendResponseHeaders(code, bytes.size.toLong())
            ex.responseBody.use { it.write(bytes) }
        }
        server.createContext("/empty-openai") { ex ->
            val bytes = """{"choices":[{"message":{"content":"   "}}]}""".toByteArray(StandardCharsets.UTF_8)
            ex.sendResponseHeaders(200, bytes.size.toLong())
            ex.responseBody.use { it.write(bytes) }
        }
        server.createContext("/empty-gemini") { ex ->
            val bytes = """{"candidates":[]}""".toByteArray(StandardCharsets.UTF_8)
            ex.sendResponseHeaders(200, bytes.size.toLong())
            ex.responseBody.use { it.write(bytes) }
        }
        server.start()
        try {
            val parts = CloudPromptParts("sys", "user")
            val (retryCode, retryRes) = CloudAiClient.callGeminiSingleModel(
                apiKey = "k",
                cleanModel = "gemini-3.8-flash",
                parts = parts,
                fastMode = false,
                geminiEndpointOverride = "http://127.0.0.1:$port/retry"
            )
            assertEquals(200, retryCode)
            assertEquals(CloudAiResult.Success("Recovered!", "Gemini (gemini-3.8-flash)"), retryRes)
            assertEquals(2, attempts.get())

            val (_, emptyO) = CloudAiClient.callOpenAiCompatibleWithStatus(
                apiKey = "k",
                model = "gpt-5.4-mini",
                endpoint = "http://127.0.0.1:$port/empty-openai",
                parts = parts,
                fastMode = false,
                label = "Test"
            )
            assertTrue(emptyO is CloudAiResult.Failure)

            val (_, emptyG) = CloudAiClient.callGeminiSingleModel(
                apiKey = "k",
                cleanModel = "gemini-3.8-flash",
                parts = parts,
                fastMode = false,
                geminiEndpointOverride = "http://127.0.0.1:$port/empty-gemini"
            )
            assertTrue(emptyG is CloudAiResult.Failure)
        } finally {
            server.stop(0)
            CloudRateLimitTracker.shared.recordSuccess(AiProviderType.GEMINI_API.name)
        }
    }

    @Test
    fun textInputCoordinator_coversBackspaceWordDeleteAndSpaceHelpers() {
        var now = 100L
        val coord = TextInputCoordinator(undoManager = UndoManager(), uptimeMsProvider = { now })

        // findWordDeleteSlice edge cases
        assertNull(coord.findWordDeleteSlice(""))
        assertEquals("\r\n", coord.findWordDeleteSlice("hello\r\n"))
        assertEquals("\n", coord.findWordDeleteSlice("hello\n"))
        assertEquals(" world", coord.findWordDeleteSlice("hello world"))
        assertEquals("   ", coord.findWordDeleteSlice("   "))

        val fake = FakeInputConnectionState(before = "hello world", after = "", selected = "world")
        val tt = InputConnectionTextTarget(fake.asProxy())

        // Backspace clears selection and records undo when not private
        assertTrue(coord.handleBackspace(tt, smartBackspaceUndo = true, privateEditor = false))
        assertEquals("", fake.selected)

        // word delete step
        fake.before = "hello world"
        assertEquals(" world", coord.deletePreviousWordStep(tt))
        assertEquals("hello", fake.before)
        assertNull(coord.deletePreviousWordStep(FakeInputConnectionState(selected = "sel").let { InputConnectionTextTarget(it.asProxy()) }))
    }
}
