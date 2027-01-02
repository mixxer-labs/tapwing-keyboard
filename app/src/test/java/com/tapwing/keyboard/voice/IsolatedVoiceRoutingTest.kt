// SPDX-License-Identifier: MIT

package com.tapwing.keyboard.voice

import com.tapwing.keyboard.ai.IAiInferenceService
import com.tapwing.keyboard.ai.IsolatedAiBinderCallbacks
import com.tapwing.keyboard.ai.IsolatedAiClient
import com.tapwing.keyboard.ai.IsolatedAiServiceConnector
import com.tapwing.keyboard.ai.LocalModelCatalog
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

@OptIn(ExperimentalCoroutinesApi::class)
class IsolatedVoiceRoutingTest {

    private class FakeAiService(
        private val warmResult: Boolean = true,
        private val warmError: String? = null,
        private val transcribeResult: String = "Hallo Welt",
        private val transcribeError: String? = null
    ) : IAiInferenceService.Stub() {
        var warmCalls = 0
        var transcribeCalls = 0

        override fun ping(): Boolean = true

        override fun warmModel(
            modelId: String?,
            modelPath: String?,
            languageCode: String?,
            hotwords: Array<String>?
        ): Boolean {
            warmCalls++
            warmError?.let { throw IllegalStateException(it) }
            return warmResult
        }

        override fun transcribeWav(
            wavPath: String?,
            modelId: String?,
            modelPath: String?,
            languageCode: String?,
            initialPrompt: String?,
            translateToEnglish: Boolean,
            hotwords: Array<String>?
        ): String {
            transcribeCalls++
            transcribeError?.let { throw IllegalStateException(it) }
            return transcribeResult
        }

        override fun transcribeAudioLlm(
            wavPath: String?,
            modelId: String?,
            modelPath: String?,
            voiceModeName: String?,
            languageCode: String?,
            multilingualLanguages: Array<String>?,
            customVocabulary: Array<String>?,
            dialectProfileName: String?,
            cursorContext: String?
        ): String = transcribeResult

        override fun processText(
            text: String?,
            actionName: String?,
            locale: String?,
            modelId: String?,
            modelPath: String?,
            customCleanupPrompt: String?,
            useSystemLanguageForCleanup: Boolean,
            customVocabulary: Array<String>?,
            autoBulletLists: Boolean,
            dialectProfileName: String?,
            voiceModeName: String?,
            fieldCategoryName: String?
        ): String = text.orEmpty()

        override fun startOnlineStream(sessionId: Long, modelId: String?, modelPath: String?): Boolean = true
        override fun feedOnlineAudio(sessionId: Long, pcm16Bytes: ByteArray?, lengthBytes: Int): String = ""
        override fun finishOnlineStream(sessionId: Long): String = ""
        override fun cancelOnlineStream(sessionId: Long) = Unit
        override fun unloadModel(modelPathOrId: String?) = Unit
        override fun unloadAll() = Unit
    }

    private fun connectedClient(
        scope: TestScope,
        service: FakeAiService
    ): IsolatedAiClient {
        val connector = object : IsolatedAiServiceConnector {
            override fun bind(callbacks: IsolatedAiBinderCallbacks): Boolean {
                callbacks.onConnected(service)
                return true
            }

            override fun unbind() = Unit
        }
        return IsolatedAiClient(
            connector = connector,
            scope = scope,
            bindTimeoutMs = 1_000L,
            ioDispatcher = StandardTestDispatcher(scope.testScheduler),
            onDiagnostic = {}
        )
    }

    @Test
    fun warmSpeechModelRouted_usesIsolatedServiceAndNeverFallsBackOnError() = runTest {
        val spec = LocalModelCatalog.allModels.first { it.kind.isSpeechModel }
        val fakeModel = File("/tmp/nonexistent-parakeet-model")

        val okService = FakeAiService()
        val okClient = connectedClient(this, okService)
        val ok = VoiceCaptureTranscriber.warmSpeechModelRouted(
            spec = spec,
            modelPath = fakeModel,
            languageCode = "de",
            hotwords = setOf("Tapwing"),
            preferredClient = okClient
        )
        assertTrue(ok.isSuccess)
        assertEquals(1, okService.warmCalls)
        okClient.close()

        val failingService = FakeAiService(warmError = "remote boom")
        val failingClient = connectedClient(this, failingService)
        val failed = VoiceCaptureTranscriber.warmSpeechModelRouted(
            spec = spec,
            modelPath = fakeModel,
            languageCode = "de",
            preferredClient = failingClient
        )
        assertTrue(failed.isFailure)
        assertEquals(1, failingService.warmCalls)
        assertTrue(failed.exceptionOrNull()?.message?.contains("remote boom") == true)
        failingClient.close()
    }

    @Test
    fun transcribeWavRouted_usesIsolatedServiceAndNeverFallsBackOnError() = runTest {
        val spec = LocalModelCatalog.allModels.first { it.kind.isSpeechModel }
        val fakeModel = File("/tmp/nonexistent-parakeet-model")
        val fakeWav = File("/tmp/nonexistent-audio.wav")

        val okService = FakeAiService(transcribeResult = "Servus aus dem AI-Prozess")
        val okClient = connectedClient(this, okService)
        val ok = VoiceCaptureTranscriber.transcribeWavRouted(
            wavFile = fakeWav,
            spec = spec,
            modelPath = fakeModel,
            languageCode = "de",
            preferredClient = okClient
        )
        assertEquals("Servus aus dem AI-Prozess", ok.getOrNull())
        assertEquals(1, okService.transcribeCalls)
        okClient.close()

        val failingService = FakeAiService(transcribeError = "decode failed")
        val failingClient = connectedClient(this, failingService)
        val failed = VoiceCaptureTranscriber.transcribeWavRouted(
            wavFile = fakeWav,
            spec = spec,
            modelPath = fakeModel,
            languageCode = "de",
            preferredClient = failingClient
        )
        assertTrue(failed.isFailure)
        assertEquals(1, failingService.transcribeCalls)
        assertTrue(failed.exceptionOrNull()?.message?.contains("decode failed") == true)
        failingClient.close()
    }
}
